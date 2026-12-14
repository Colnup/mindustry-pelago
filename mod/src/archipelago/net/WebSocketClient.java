package archipelago.net;

import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/**
 * Minimal RFC 6455 WebSocket client (text messages only) that needs nothing beyond java.base,
 * because the Java runtime shipped with Mindustry has no java.net.http module.
 * TLS connections verify the server certificate and host name.
 */
public class WebSocketClient{
    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int MAX_MESSAGE = 64 * 1024 * 1024;

    public interface Handler{
        /** Called on the reader thread for every complete text message. */
        void onMessage(String text);
        /** Called once on the reader thread when the connection ends for any reason. */
        void onClose(String reason);
    }

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final SecureRandom random = new SecureRandom();
    private volatile boolean closed;
    /** permessage-deflate (RFC 7692) state: we accept compressed messages but always send uncompressed ones, which the RFC allows. */
    private boolean deflate, serverNoContextTakeover;
    private Inflater inflater;

    private WebSocketClient(Socket socket) throws IOException{
        this.socket = socket;
        this.in = new BufferedInputStream(socket.getInputStream());
        this.out = new BufferedOutputStream(socket.getOutputStream());
    }

    /** Opens the connection and performs the handshake. Blocks; call off the main thread. */
    public static WebSocketClient connect(String host, int port, boolean secure, String path, int timeoutMs) throws IOException{
        Socket raw = new Socket();
        raw.connect(new InetSocketAddress(host, port), timeoutMs);
        Socket socket = raw;
        try{
            if(secure){
                SSLSocket ssl = (SSLSocket)((SSLSocketFactory)SSLSocketFactory.getDefault()).createSocket(raw, host, port, true);
                SSLParameters params = ssl.getSSLParameters();
                params.setEndpointIdentificationAlgorithm("HTTPS");
                ssl.setSSLParameters(params);
                ssl.setSoTimeout(timeoutMs);
                ssl.startHandshake();
                socket = ssl;
            }
            socket.setSoTimeout(timeoutMs);
            socket.setTcpNoDelay(true);
            WebSocketClient client = new WebSocketClient(socket);
            client.handshake(host, port, secure, path);
            socket.setSoTimeout(0);
            return client;
        }catch(IOException | RuntimeException e){
            try{ socket.close(); }catch(IOException ignored){}
            throw e;
        }
    }

    private void handshake(String host, int port, boolean secure, String path) throws IOException{
        byte[] keyBytes = new byte[16];
        random.nextBytes(keyBytes);
        String key = Base64.getEncoder().encodeToString(keyBytes);
        boolean defaultPort = (secure && port == 443) || (!secure && port == 80);
        String hostHeader = (host.contains(":") ? "[" + host + "]" : host) + (defaultPort ? "" : ":" + port);

        String request = "GET " + path + " HTTP/1.1\r\n" +
            "Host: " + hostHeader + "\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Key: " + key + "\r\n" +
            "Sec-WebSocket-Version: 13\r\n" +
            "Sec-WebSocket-Extensions: permessage-deflate; client_no_context_takeover\r\n" +
            "User-Agent: Mindustry-Archipelago\r\n\r\n";
        out.write(request.getBytes(StandardCharsets.ISO_8859_1));
        out.flush();

        String status = readLine();
        if(status == null || !status.matches("HTTP/1\\.[01] 101.*")){
            throw new IOException("Server did not accept the WebSocket connection: " + status);
        }
        Map<String, String> headers = new HashMap<>();
        String line;
        while((line = readLine()) != null && !line.isEmpty()){
            int colon = line.indexOf(':');
            if(colon > 0) headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
        }
        if(line == null) throw new EOFException("Connection closed during handshake");

        String expected;
        try{
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            expected = Base64.getEncoder().encodeToString(sha1.digest((key + GUID).getBytes(StandardCharsets.ISO_8859_1)));
        }catch(NoSuchAlgorithmException e){
            throw new IOException(e);
        }
        if(!expected.equals(headers.get("sec-websocket-accept"))){
            throw new IOException("Invalid WebSocket handshake response");
        }
        if(!"websocket".equalsIgnoreCase(headers.get("upgrade"))){
            throw new IOException("Invalid WebSocket upgrade header");
        }
        String extensions = headers.get("sec-websocket-extensions");
        if(extensions != null){
            for(String extension : extensions.split(",")){
                String[] params = extension.trim().split(";");
                if(!params[0].trim().equalsIgnoreCase("permessage-deflate")) throw new IOException("Unsupported WebSocket extension: " + extension);
                deflate = true;
                for(int i = 1; i < params.length; i++){
                    if(params[i].trim().toLowerCase(Locale.ROOT).startsWith("server_no_context_takeover")) serverNoContextTakeover = true;
                }
            }
            if(deflate) inflater = new Inflater(true);
        }
    }

    private String readLine() throws IOException{
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while((b = in.read()) != -1){
            if(b == '\n') break;
            if(b != '\r') line.write(b);
            if(line.size() > 16384) throw new IOException("Header line too long");
        }
        if(b == -1 && line.size() == 0) return null;
        return line.toString(StandardCharsets.ISO_8859_1);
    }

    /** Starts a daemon thread that reads messages until the connection closes. */
    public void startReading(Handler handler){
        Thread thread = new Thread(() -> {
            String reason = "Connection closed";
            try{
                readLoop(handler);
            }catch(IOException e){
                if(!closed) reason = e.getMessage() == null ? e.toString() : e.getMessage();
            }catch(RuntimeException e){
                reason = e.toString();
            }finally{
                closeQuietly();
                handler.onClose(reason);
            }
        }, "Archipelago-WebSocket");
        thread.setDaemon(true);
        thread.start();
    }

    private void readLoop(Handler handler) throws IOException{
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        boolean inText = false, compressed = false;
        while(!closed){
            int b0 = in.read();
            if(b0 == -1) throw new EOFException("Server closed the connection");
            int b1 = readByte();
            boolean fin = (b0 & 0x80) != 0;
            boolean rsv1 = (b0 & 0x40) != 0;
            if((b0 & 0x30) != 0 || (rsv1 && !deflate)) throw new IOException("Unexpected WebSocket frame flags");
            int opcode = b0 & 0x0F;
            boolean masked = (b1 & 0x80) != 0;
            long length = b1 & 0x7F;
            if(length == 126){
                length = (readByte() << 8) | readByte();
            }else if(length == 127){
                length = 0;
                for(int i = 0; i < 8; i++) length = (length << 8) | readByte();
            }
            if(length < 0 || length > MAX_MESSAGE) throw new IOException("Frame too large");
            byte[] mask = masked ? readFully(4) : null;
            byte[] payload = readFully((int)length);
            if(mask != null) for(int i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];

            switch(opcode){
                case 0x0 -> { //continuation
                    if(!inText) break; //continuation of an ignored binary message
                    message.write(payload);
                    if(message.size() > MAX_MESSAGE) throw new IOException("Message too large");
                    if(fin){
                        handler.onMessage(decode(message.toByteArray(), compressed));
                        message.reset();
                        inText = false;
                    }
                }
                case 0x1 -> { //text
                    message.reset();
                    message.write(payload);
                    compressed = rsv1;
                    if(fin){
                        handler.onMessage(decode(message.toByteArray(), compressed));
                        message.reset();
                    }else{
                        inText = true;
                    }
                }
                case 0x2 -> inText = false; //binary: not used by Archipelago, ignore
                case 0x8 -> { //close
                    String reason = payload.length > 2 ? new String(payload, 2, payload.length - 2, StandardCharsets.UTF_8) : "";
                    try{ sendFrame(0x8, payload.length >= 2 ? Arrays.copyOf(payload, 2) : new byte[0]); }catch(IOException ignored){}
                    throw new IOException(reason.isEmpty() ? "Server closed the connection" : reason);
                }
                case 0x9 -> sendFrame(0xA, payload); //ping -> pong
                case 0xA -> {} //pong
                default -> throw new IOException("Unknown WebSocket opcode " + opcode);
            }
        }
    }

    private String decode(byte[] data, boolean compressed) throws IOException{
        if(!compressed) return new String(data, StandardCharsets.UTF_8);
        //RFC 7692 7.2.2: append the empty stored block that was stripped from the end
        byte[] input = Arrays.copyOf(data, data.length + 4);
        input[data.length + 2] = (byte)0xFF;
        input[data.length + 3] = (byte)0xFF;
        if(serverNoContextTakeover) inflater.reset();
        inflater.setInput(input);
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, data.length * 4));
        byte[] buffer = new byte[16384];
        try{
            while(true){
                int n = inflater.inflate(buffer);
                if(n > 0){
                    out.write(buffer, 0, n);
                    if(out.size() > MAX_MESSAGE) throw new IOException("Message too large");
                }else if(inflater.needsInput() || inflater.finished()){
                    break;
                }else if(inflater.needsDictionary()){
                    throw new IOException("Unexpected deflate dictionary");
                }
            }
        }catch(DataFormatException e){
            throw new IOException("Invalid compressed message", e);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private int readByte() throws IOException{
        int b = in.read();
        if(b == -1) throw new EOFException("Unexpected end of stream");
        return b;
    }

    private byte[] readFully(int length) throws IOException{
        byte[] data = new byte[length];
        int read = 0;
        while(read < length){
            int r = in.read(data, read, length - read);
            if(r == -1) throw new EOFException("Unexpected end of stream");
            read += r;
        }
        return data;
    }

    /** Sends one text message. Thread safe. */
    public void send(String text) throws IOException{
        sendFrame(0x1, text.getBytes(StandardCharsets.UTF_8));
    }

    private synchronized void sendFrame(int opcode, byte[] payload) throws IOException{
        if(closed && opcode != 0x8) throw new IOException("Connection is closed");
        ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 14);
        frame.write(0x80 | opcode);
        if(payload.length < 126){
            frame.write(0x80 | payload.length);
        }else if(payload.length <= 0xFFFF){
            frame.write(0x80 | 126);
            frame.write(payload.length >>> 8);
            frame.write(payload.length & 0xFF);
        }else{
            frame.write(0x80 | 127);
            long len = payload.length;
            for(int i = 7; i >= 0; i--) frame.write((int)(len >>> (8 * i)) & 0xFF);
        }
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        frame.write(mask, 0, 4);
        for(int i = 0; i < payload.length; i++) frame.write(payload[i] ^ mask[i & 3]);
        out.write(frame.toByteArray());
        out.flush();
    }

    /** Closes the connection; the reader thread then reports onClose. */
    public void close(){
        if(closed) return;
        try{ sendFrame(0x8, new byte[]{0x03, (byte)0xE8}); }catch(IOException ignored){}
        closeQuietly();
    }

    private void closeQuietly(){
        closed = true;
        try{ socket.close(); }catch(IOException ignored){}
    }

    public boolean isOpen(){
        return !closed && !socket.isClosed();
    }
}
