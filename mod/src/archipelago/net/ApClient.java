package archipelago.net;

import arc.struct.*;
import arc.util.serialization.*;
import arc.util.serialization.Jval.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/**
 * Archipelago network protocol client. Socket work happens on background threads; every
 * {@link Listener} callback runs through the dispatcher given to the constructor
 * (the game's main thread in the mod).
 */
public class ApClient{
    public static final String GAME = "Mindustry";
    public static final int DEFAULT_PORT = 38281;
    public static final int CLIENT_GOAL = 30;
    /** Receive items from other worlds, from our own world, and the starting inventory. */
    private static final int ITEMS_HANDLING = 0b111;

    public enum Status{ disconnected, connecting, authenticating, connected }

    public static class NetItem{
        public final long item, location;
        public final int player, flags;

        public NetItem(long item, long location, int player, int flags){
            this.item = item;
            this.location = location;
            this.player = player;
            this.flags = flags;
        }
    }

    public interface Listener{
        void onStatus(Status status, String message);
        /** Login accepted. checked: locations the server already has for this slot. */
        void onConnected(String seedName, int team, int slot, Jval slotData, LongSeq checked);
        void onRefused(String reason);
        /** index: position of the first item in the full list of items received by this slot. */
        void onItems(int index, List<NetItem> items);
        void onCheckedLocations(LongSeq checked);
        /** A message for the log, with Mindustry color markup. */
        void onMessage(String markup, boolean concernsUs);
        /**
         * A message with its PrintJSON type (Chat, ItemSend, Hint...). involvesUs: an item message where this slot sends
         * or receives the item. Defaults to {@link #onMessage(String, boolean)}.
         */
        default void onMessage(String markup, boolean concernsUs, String type, boolean involvesUs){
            onMessage(markup, concernsUs);
        }
        /** A Bounced packet (Death Link and other tagged bounces). */
        default void onBounced(Jval packet){}
        /** Answer to {@link #scout}: what item sits at each location. player is the item's receiver. */
        default void onLocationInfo(List<NetItem> items){}
        /** A data storage value changed (SetReply) or was read (Retrieved). The whole packet is passed. */
        default void onDataStorage(String key, Jval value, Jval packet){}
    }

    private final Listener listener;
    private final Consumer<Runnable> dispatcher;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Archipelago-IO");
        t.setDaemon(true);
        return t;
    });

    private volatile WebSocketClient socket;
    private volatile Status status = Status.disconnected;
    private volatile int generation;

    private String slotName = "", password = "", uuid = "";
    private final Seq<String> tags = new Seq<>();
    private String seedName = "";
    private int team = -1, slot = -1;
    private final IntMap<String> playerAliases = new IntMap<>();
    private final IntMap<String> playerGames = new IntMap<>();
    private final ObjectMap<String, LongMap<String>> itemNames = new ObjectMap<>();
    private final ObjectMap<String, LongMap<String>> locationNames = new ObjectMap<>();

    public ApClient(Listener listener, Consumer<Runnable> dispatcher){
        this.listener = listener;
        this.dispatcher = dispatcher;
    }

    public Status status(){
        return status;
    }

    public int team(){
        return team;
    }

    public int slot(){
        return slot;
    }

    public String slotName(){
        return slotName;
    }

    /** Set the client tags (e.g. DeathLink); sent at login, and right away while connected. */
    public void setTags(Seq<String> newTags){
        if(newTags.equals(tags)) return;
        tags.set(newTags);
        if(status == Status.connected){
            Jval update = packet("ConnectUpdate");
            update.put("tags", tagArray());
            send(update);
        }
    }

    private Jval tagArray(){
        Jval array = Jval.newArray();
        for(String tag : tags) array.add(Jval.valueOf(tag));
        return array;
    }

    /** Send a Bounce to every client with one of these tags. */
    public void bounce(Seq<String> bounceTags, Jval data){
        Jval packet = packet("Bounce");
        Jval array = Jval.newArray();
        for(String tag : bounceTags) array.add(Jval.valueOf(tag));
        packet.put("tags", array);
        packet.put("data", data);
        send(packet);
    }

    /** Connects and logs in. address: host, host:port, ws://host:port or wss://host:port. */
    public void connect(String address, String slotName, String password, String uuid){
        disconnect();
        this.slotName = slotName;
        this.password = password == null ? "" : password;
        this.uuid = uuid;
        int gen = ++generation;
        setStatus(Status.connecting, "Connecting to " + address + "...");

        io.execute(() -> {
            String error = "Could not connect";
            for(Endpoint endpoint : Endpoint.parse(address)){
                try{
                    WebSocketClient ws = WebSocketClient.connect(endpoint.host, endpoint.port, endpoint.secure, "/", 10000);
                    if(gen != generation){
                        ws.close();
                        return;
                    }
                    socket = ws;
                    ws.startReading(new WebSocketClient.Handler(){
                        @Override
                        public void onMessage(String text){
                            Jval packets;
                            try{
                                packets = Jval.read(text);
                            }catch(Exception e){
                                return;
                            }
                            dispatcher.accept(() -> {
                                if(gen != generation) return;
                                for(Jval packet : packets.asArray()){
                                    try{
                                        handle(packet);
                                    }catch(Exception e){
                                        listener.onMessage("[scarlet]Error handling " + escape(packet.getString("cmd", "?")) + ": " + escape(e.toString()), true);
                                    }
                                }
                            });
                        }

                        @Override
                        public void onClose(String reason){
                            dispatcher.accept(() -> {
                                if(gen != generation) return;
                                socket = null;
                                setStatus(Status.disconnected, "Disconnected: " + reason);
                            });
                        }
                    });
                    dispatcher.accept(() -> {
                        if(gen == generation && status == Status.connecting){
                            setStatus(Status.authenticating, "Connected to " + endpoint + ", logging in...");
                        }
                    });
                    return;
                }catch(IOException e){
                    error = endpoint + ": " + (e.getMessage() == null ? e.toString() : e.getMessage());
                }
            }
            String finalError = error;
            dispatcher.accept(() -> {
                if(gen == generation) setStatus(Status.disconnected, "Connection failed. " + finalError);
            });
        });
    }

    public void disconnect(){
        generation++;
        WebSocketClient ws = socket;
        socket = null;
        if(ws != null) io.execute(ws::close);
        if(status != Status.disconnected) setStatus(Status.disconnected, "Disconnected.");
    }

    private void setStatus(Status status, String message){
        this.status = status;
        listener.onStatus(status, message);
    }

    // region sending

    private void send(Jval packet){
        WebSocketClient ws = socket;
        if(ws == null) return;
        Jval array = Jval.newArray();
        array.add(packet);
        String text = array.toString(Jformat.plain);
        io.execute(() -> {
            try{
                ws.send(text);
            }catch(IOException e){
                ws.close();
            }
        });
    }

    private static Jval packet(String cmd){
        Jval packet = Jval.newObject();
        packet.put("cmd", cmd);
        return packet;
    }

    public void sendLocations(LongSeq locations){
        if(status != Status.connected || locations.isEmpty()) return;
        Jval ids = Jval.newArray();
        for(int i = 0; i < locations.size; i++) ids.add(Jval.valueOf(locations.get(i)));
        Jval packet = packet("LocationChecks");
        packet.put("locations", ids);
        send(packet);
    }

    public void sendGoal(){
        if(status != Status.connected) return;
        Jval packet = packet("StatusUpdate");
        packet.put("status", CLIENT_GOAL);
        send(packet);
    }

    public void say(String text){
        if(status != Status.connected || text.trim().isEmpty()) return;
        Jval packet = packet("Say");
        packet.put("text", text);
        send(packet);
    }

    public void sync(){
        if(status == Status.connected) send(packet("Sync"));
    }

    /** Ask which items are at these locations, without creating hints. */
    public void scout(LongSeq locations){
        if(status != Status.connected || locations.isEmpty()) return;
        Jval ids = Jval.newArray();
        for(int i = 0; i < locations.size; i++) ids.add(Jval.valueOf(locations.get(i)));
        Jval packet = packet("LocationScouts");
        packet.put("locations", ids);
        packet.put("create_as_hint", 0);
        send(packet);
    }

    /** Data storage write. extra: additional fields echoed back in the SetReply, may be null. */
    public void set(String key, Jval defaultValue, Jval operations, boolean wantReply, Jval extra){
        if(status != Status.connected) return;
        Jval packet = packet("Set");
        packet.put("key", key);
        packet.put("default", defaultValue);
        packet.put("want_reply", wantReply);
        packet.put("operations", operations);
        if(extra != null) for(var entry : extra.asObject()) packet.put(entry.key, entry.value);
        send(packet);
    }

    public void get(String... keys){
        if(status != Status.connected) return;
        Jval list = Jval.newArray();
        for(String key : keys) list.add(Jval.valueOf(key));
        Jval packet = packet("Get");
        packet.put("keys", list);
        send(packet);
    }

    public void setNotify(String... keys){
        if(status != Status.connected) return;
        Jval list = Jval.newArray();
        for(String key : keys) list.add(Jval.valueOf(key));
        Jval packet = packet("SetNotify");
        packet.put("keys", list);
        send(packet);
    }

    public static Jval operation(String operation, Jval value){
        Jval op = Jval.newObject();
        op.put("operation", operation);
        op.put("value", value);
        return op;
    }

    // endregion
    // region receiving

    private void handle(Jval packet){
        switch(packet.getString("cmd", "")){
            case "RoomInfo" -> {
                seedName = packet.getString("seed_name", "");
                Jval games = packet.get("games");
                if(games != null && games.isArray() && !games.asArray().isEmpty()){
                    Jval request = packet("GetDataPackage");
                    request.put("games", games);
                    send(request);
                }
                Jval connect = packet("Connect");
                connect.put("game", GAME);
                connect.put("name", slotName);
                connect.put("password", password);
                connect.put("uuid", uuid);
                Jval version = Jval.newObject();
                version.put("major", 0);
                version.put("minor", 6);
                version.put("build", 4);
                version.put("class", "Version");
                connect.put("version", version);
                connect.put("items_handling", ITEMS_HANDLING);
                connect.put("tags", tagArray());
                connect.put("slot_data", true);
                send(connect);
            }
            case "DataPackage" -> {
                Jval games = packet.get("data") == null ? null : packet.get("data").get("games");
                if(games == null) return;
                for(var entry : games.asObject()){
                    itemNames.put(entry.key, invert(entry.value.get("item_name_to_id")));
                    locationNames.put(entry.key, invert(entry.value.get("location_name_to_id")));
                }
            }
            case "Connected" -> {
                team = packet.getInt("team", 0);
                slot = packet.getInt("slot", 0);
                readPlayers(packet.get("players"));
                Jval slotInfo = packet.get("slot_info");
                if(slotInfo != null){
                    for(var entry : slotInfo.asObject()){
                        playerGames.put(Integer.parseInt(entry.key), entry.value.getString("game", ""));
                    }
                }
                LongSeq checked = longs(packet.get("checked_locations"));
                Jval slotData = packet.get("slot_data");
                setStatus(Status.connected, "Connected as " + slotName + ".");
                listener.onConnected(seedName, team, slot, slotData == null ? Jval.newObject() : slotData, checked);
            }
            case "ConnectionRefused" -> {
                Jval errors = packet.get("errors");
                String reason = errors == null ? "unknown reason" : errors.toString(Jformat.plain);
                listener.onRefused(describeRefusal(reason));
                disconnect();
            }
            case "ReceivedItems" -> {
                int index = packet.getInt("index", 0);
                List<NetItem> items = new ArrayList<>();
                Jval list = packet.get("items");
                if(list != null){
                    for(Jval item : list.asArray()){
                        items.add(new NetItem(item.getLong("item", 0), item.getLong("location", 0), item.getInt("player", 0), item.getInt("flags", 0)));
                    }
                }
                listener.onItems(index, items);
            }
            case "RoomUpdate" -> {
                readPlayers(packet.get("players"));
                Jval checked = packet.get("checked_locations");
                if(checked != null) listener.onCheckedLocations(longs(checked));
            }
            case "PrintJSON" -> {
                Jval data = packet.get("data");
                if(data == null) return;
                boolean concerns = packet.getInt("receiving", -1) == slot ||
                    (packet.get("item") != null && packet.get("item").getInt("player", -1) == slot);
                //for item messages, "item".player is the sender and "receiving" the receiver
                listener.onMessage(render(data), concerns, packet.getString("type", ""), concerns);
            }
            case "LocationInfo" -> {
                List<NetItem> items = new ArrayList<>();
                Jval list = packet.get("locations");
                if(list != null){
                    for(Jval item : list.asArray()){
                        items.add(new NetItem(item.getLong("item", 0), item.getLong("location", 0), item.getInt("player", 0), item.getInt("flags", 0)));
                    }
                }
                listener.onLocationInfo(items);
            }
            case "Bounced" -> listener.onBounced(packet);
            case "SetReply" -> listener.onDataStorage(packet.getString("key", ""), packet.get("value"), packet);
            case "Retrieved" -> {
                Jval keys = packet.get("keys");
                if(keys != null) for(var entry : keys.asObject()) listener.onDataStorage(entry.key, entry.value, packet);
            }
            default -> {}
        }
    }

    private static String describeRefusal(String errors){
        if(errors.contains("InvalidSlot")) return "There is no slot with that name in this room.";
        if(errors.contains("InvalidGame")) return "That slot is not a Mindustry slot.";
        if(errors.contains("InvalidPassword")) return "Wrong password.";
        if(errors.contains("IncompatibleVersion")) return "The server needs a newer client version.";
        if(errors.contains("InvalidItemsHandling")) return "The server rejected the item handling mode.";
        return "Connection refused: " + errors;
    }

    private void readPlayers(Jval players){
        if(players == null || !players.isArray()) return;
        for(Jval player : players.asArray()){
            if(player.getInt("team", 0) == team){
                playerAliases.put(player.getInt("slot", 0), player.getString("alias", player.getString("name", "?")));
            }
        }
    }

    private static LongSeq longs(Jval array){
        LongSeq out = new LongSeq();
        if(array != null && array.isArray()){
            for(Jval value : array.asArray()) out.add(value.asLong());
        }
        return out;
    }

    private static LongMap<String> invert(Jval nameToId){
        LongMap<String> out = new LongMap<>();
        if(nameToId != null){
            for(var entry : nameToId.asObject()) out.put(entry.value.asLong(), entry.key);
        }
        return out;
    }

    // endregion
    // region names and message rendering

    public String playerName(int player){
        if(player == 0) return "Archipelago";
        return playerAliases.get(player, "Player " + player);
    }

    public String itemName(long id, int player){
        LongMap<String> names = itemNames.get(playerGames.get(player, ""));
        String name = names == null ? null : names.get(id);
        return name == null ? "Item " + id : name;
    }

    public String locationName(long id, int player){
        LongMap<String> names = locationNames.get(playerGames.get(player, ""));
        String name = names == null ? null : names.get(id);
        return name == null ? "Location " + id : name;
    }

    public static String itemColor(int flags){
        if((flags & 0b001) != 0) return "#af99ef";
        if((flags & 0b010) != 0) return "#6d8be8";
        if((flags & 0b100) != 0) return "#fa8072";
        return "#00eeee";
    }

    private String render(Jval parts){
        StringBuilder out = new StringBuilder();
        for(Jval part : parts.asArray()){
            String type = part.getString("type", "text");
            String text = part.getString("text", "");
            switch(type){
                case "player_id" -> {
                    int id = parseInt(text);
                    out.append(id == slot ? "[#ee00ee]" : "[#fafad2]").append(escape(playerName(id))).append("[]");
                }
                case "player_name" -> out.append("[#fafad2]").append(escape(text)).append("[]");
                case "item_id" -> out.append('[').append(itemColor(part.getInt("flags", 0))).append(']')
                    .append(escape(itemName(parseLong(text), part.getInt("player", 0)))).append("[]");
                case "item_name" -> out.append('[').append(itemColor(part.getInt("flags", 0))).append(']').append(escape(text)).append("[]");
                case "location_id" -> out.append("[#00ff7f]").append(escape(locationName(parseLong(text), part.getInt("player", 0)))).append("[]");
                case "location_name" -> out.append("[#00ff7f]").append(escape(text)).append("[]");
                case "entrance_name" -> out.append("[#6495ed]").append(escape(text)).append("[]");
                default -> out.append(escape(text));
            }
        }
        return out.toString();
    }

    private static int parseInt(String text){
        try{ return Integer.parseInt(text.trim()); }catch(NumberFormatException e){ return -1; }
    }

    private static long parseLong(String text){
        try{ return Long.parseLong(text.trim()); }catch(NumberFormatException e){ return -1; }
    }

    /** Escapes Mindustry color markup. */
    public static String escape(String text){
        return text.replace("[", "[[");
    }

    // endregion

    static class Endpoint{
        final String host;
        final int port;
        final boolean secure;

        Endpoint(String host, int port, boolean secure){
            this.host = host;
            this.port = port;
            this.secure = secure;
        }

        @Override
        public String toString(){
            return (secure ? "wss://" : "ws://") + (host.contains(":") ? "[" + host + "]" : host) + ":" + port;
        }

        /** Without a scheme, try a secure connection first and fall back to plain, like the official clients. */
        static List<Endpoint> parse(String address){
            String text = address.trim();
            Boolean secure = null;
            if(text.startsWith("wss://")){
                secure = true;
                text = text.substring(6);
            }else if(text.startsWith("ws://")){
                secure = false;
                text = text.substring(5);
            }
            int slash = text.indexOf('/');
            if(slash >= 0) text = text.substring(0, slash);

            String host = text;
            int port = DEFAULT_PORT;
            if(text.startsWith("[")){
                int close = text.indexOf(']');
                host = text.substring(1, Math.max(close, 1));
                if(close >= 0 && close + 1 < text.length() && text.charAt(close + 1) == ':'){
                    port = parsePort(text.substring(close + 2));
                }
            }else if(text.indexOf(':') >= 0 && text.indexOf(':') == text.lastIndexOf(':')){
                host = text.substring(0, text.indexOf(':'));
                port = parsePort(text.substring(text.indexOf(':') + 1));
            }
            if(host.isEmpty()) host = "localhost";

            List<Endpoint> out = new ArrayList<>();
            if(secure == null || secure) out.add(new Endpoint(host, port, true));
            if(secure == null || !secure) out.add(new Endpoint(host, port, false));
            return out;
        }

        static int parsePort(String text){
            try{
                int port = Integer.parseInt(text.trim());
                return port > 0 && port < 65536 ? port : DEFAULT_PORT;
            }catch(NumberFormatException e){
                return DEFAULT_PORT;
            }
        }
    }
}
