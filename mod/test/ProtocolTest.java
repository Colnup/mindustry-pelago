import archipelago.net.*;
import archipelago.net.ApClient.*;
import arc.struct.*;
import arc.util.serialization.*;

import java.util.*;
import java.util.concurrent.*;

/**
 * Talks to a running Archipelago server with the mod's network code, without the game.
 * Usage: java -cp desktop.jar:classes:. ProtocolTest host:port slotName [locationId]
 */
public class ProtocolTest{
    static final BlockingQueue<Runnable> mainThread = new LinkedBlockingQueue<>();
    static final List<String> failures = new ArrayList<>();

    static Status status = Status.disconnected;
    static Jval slotData;
    static LongSeq connectedChecked;
    static final List<NetItem> items = new ArrayList<>();
    static final Set<Long> roomChecked = new HashSet<>();
    static final List<String> messages = new ArrayList<>();
    static String refused;
    static final List<Jval> storage = new ArrayList<>();
    static final List<Jval> bounced = new ArrayList<>();

    public static void main(String[] args) throws Exception{
        String address = args[0], slot = args[1];
        long location = args.length > 2 ? Long.parseLong(args[2]) : -1;

        ApClient client = new ApClient(new Listener(){
            public void onStatus(Status s, String message){ status = s; System.out.println("status: " + s + " " + message); }
            public void onConnected(String seed, int team, int slot, Jval data, LongSeq checked){ slotData = data; connectedChecked = checked; }
            public void onRefused(String reason){ refused = reason; }
            public void onItems(int index, List<NetItem> list){ System.out.println("items index=" + index + " count=" + list.size()); items.addAll(list); }
            public void onCheckedLocations(LongSeq checked){ for(int i = 0; i < checked.size; i++) roomChecked.add(checked.get(i)); }
            public void onMessage(String markup, boolean concerns){ messages.add(markup); System.out.println("msg: " + markup); }
            public void onBounced(Jval packet){ bounced.add(packet); System.out.println("bounced: " + packet.toString(Jval.Jformat.plain)); }
            public void onDataStorage(String key, Jval value, Jval packet){ storage.add(packet); System.out.println("storage: " + key + " = " + value + " (" + packet.getString("cmd", "") + ")"); }
        }, mainThread::add);

        // 1. wrong slot name is refused
        client.connect(address, "NoSuchSlot", "", "test-uuid");
        pump(() -> refused != null, 15000);
        expect(refused != null && refused.contains("no slot"), "refused for unknown slot: " + refused);
        pump(() -> status == Status.disconnected, 5000);

        // 2. real login
        client.connect(address, slot, "", "test-uuid");
        pump(() -> slotData != null && !items.isEmpty(), 15000);
        expect(status == Status.connected, "connected");
        expect(slotData != null && slotData.getInt("data_version", -1) == archipelago.game.GameData.load().dataVersion, "slot data version");
        System.out.println("slot data: " + (slotData == null ? null : slotData.toString(Jval.Jformat.plain)));
        expect(items.size() >= 3, "starting items received (" + items.size() + ")");
        long mechanicalDrill = 0x6D696E0000L + 24;

        // 3. send a check, expect the server to confirm it in a RoomUpdate
        if(location >= 0){
            LongSeq one = new LongSeq();
            one.add(location);
            client.sendLocations(one);
            pump(() -> roomChecked.contains(location), 10000);
            expect(roomChecked.contains(location), "server confirmed location " + location);
        }

        // 4. chat round trip
        client.say("hello from the protocol test");
        pump(() -> messages.stream().anyMatch(m -> m.contains("hello from the protocol test")), 10000);
        expect(messages.stream().anyMatch(m -> m.contains("hello from the protocol test")), "chat echoed");

        // 5. reconnect: full item list again from index 0, and checked locations reported
        int before = items.size();
        items.clear();
        connectedChecked = null;
        client.connect(address, slot, "", "test-uuid");
        pump(() -> connectedChecked != null && items.size() >= before, 15000);
        expect(items.size() == before, "same items after reconnect (" + items.size() + " vs " + before + ")");
        if(location >= 0) expect(connectedChecked != null && connectedChecked.contains(location), "checked location reported on login");

        // 6. Energy Link, with the exact operations the mod uses
        expect(slotData.has("energy_link"), "energy_link in slot data");
        String key = "EnergyLink0";
        client.setNotify(key);
        client.get(key);
        pump(() -> storage.stream().anyMatch(p -> p.getString("cmd", "").equals("Retrieved")), 10000);
        expect(storage.stream().anyMatch(p -> p.getString("cmd", "").equals("Retrieved")), "pool read");
        Jval deposit = Jval.newArray();
        deposit.add(ApClient.operation("add", Jval.valueOf(750000L)));
        client.set(key, Jval.valueOf(0), deposit, false, null);
        pump(() -> storage.stream().anyMatch(p -> p.getString("cmd", "").equals("SetReply") && p.get("value").asDouble() >= 750000), 10000);
        expect(storage.stream().anyMatch(p -> p.getString("cmd", "").equals("SetReply") && p.get("value").asDouble() >= 750000), "deposit notified");
        Jval withdraw = Jval.newArray();
        withdraw.add(ApClient.operation("add", Jval.valueOf(-5000000L)));
        withdraw.add(ApClient.operation("max", Jval.valueOf(0)));
        Jval extra = Jval.newObject();
        extra.put("mindustry_energy_tag", "test-tag");
        client.set(key, Jval.valueOf(0), withdraw, true, extra);
        pump(() -> storage.stream().anyMatch(p -> "test-tag".equals(p.getString("mindustry_energy_tag", null))), 10000);
        Jval reply = storage.stream().filter(p -> "test-tag".equals(p.getString("mindustry_energy_tag", null))).findFirst().orElse(null);
        expect(reply != null, "tagged withdraw reply");
        if(reply != null){
            double gained = reply.get("original_value").asDouble() - reply.get("value").asDouble();
            expect(reply.get("value").asDouble() == 0 && gained >= 750000, "withdraw clamped at 0, gained " + gained);
        }

        // 7. options in slot data, and Death Link: a bounce with the DeathLink tag comes back to us
        for(String option : new String[]{"goal_type", "progressive", "sectors_as_locations", "death_link_mode", "seed"}){
            expect(slotData.has(option), option + " in slot data");
        }
        client.setTags(arc.struct.Seq.with("DeathLink"));
        pump(() -> false, 500);
        Jval death = Jval.newObject();
        death.put("time", 12345.5);
        death.put("source", slot);
        death.put("cause", "protocol test");
        client.bounce(arc.struct.Seq.with("DeathLink"), death);
        pump(() -> !bounced.isEmpty(), 10000);
        expect(!bounced.isEmpty() && bounced.get(0).get("data").getString("cause", "").equals("protocol test"), "Death Link bounce received");
        client.setTags(new arc.struct.Seq<>());

        // 8. goal
        client.sendGoal();
        String statusKey = "_read_client_status_0_" + client.slot();
        pump(() -> false, 1000);
        client.get(statusKey);
        pump(() -> storage.stream().anyMatch(p -> p.get("keys") != null && p.get("keys").has(statusKey)), 10000);
        expect(storage.stream().anyMatch(p -> p.get("keys") != null && p.get("keys").has(statusKey) && p.get("keys").getInt(statusKey, 0) == 30), "server has goal status 30");

        client.disconnect();
        pump(() -> false, 500);
        System.out.println(failures.isEmpty() ? "PROTOCOL TEST PASS" : "PROTOCOL TEST FAIL " + failures);
        System.exit(failures.isEmpty() ? 0 : 1);
    }

    interface Cond{ boolean ok(); }

    static void pump(Cond until, long timeoutMs) throws InterruptedException{
        long end = System.currentTimeMillis() + timeoutMs;
        while(!until.ok() && System.currentTimeMillis() < end){
            Runnable r = mainThread.poll(50, TimeUnit.MILLISECONDS);
            if(r != null) r.run();
        }
    }

    static void expect(boolean ok, String what){
        System.out.println((ok ? "ok: " : "FAILED: ") + what);
        if(!ok) failures.add(what);
    }
}
