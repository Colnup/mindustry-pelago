package archipelago.game;

import archipelago.net.*;
import archipelago.net.ApClient.*;
import arc.*;
import arc.math.*;
import arc.struct.*;
import arc.util.*;
import arc.util.serialization.*;
import mindustry.*;
import mindustry.content.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.type.*;
import mindustry.ui.*;
import mindustry.world.blocks.power.*;
import mindustry.world.meta.*;

import java.util.*;

import static mindustry.type.ItemStack.with;

/**
 * Archipelago Energy Link: a power pool shared by the whole team through the data storage key
 * EnergyLink{team}, in Factorio joules. Energy Link Bridges work like batteries. Each power grid is
 * handled on its own and its bridges share its charge evenly: when they are nearly full the grid
 * sends its surplus to the pool, when they are nearly empty it draws from it.
 * As in Factorio, a quarter of the energy sent is lost in the transfer.
 */
public class EnergyLink{
    /** One Mindustry power unit is worth this many Energy Link joules. */
    public static final double JOULES_PER_UNIT = 1000.0;
    /** Share of deposited energy that reaches the pool. */
    public static final double DEPOSIT_EFFICIENCY = 0.75;
    public static final float BRIDGE_CAPACITY = 10000f;
    private static final float LOW = 0.25f, HIGH = 0.75f, TARGET = 0.5f;
    private static final float INTERVAL = 60f, WITHDRAW_TIMEOUT_MS = 10000f;
    private static final String TAG_FIELD = "mindustry_energy_tag";

    /** Serpulo bridge (built from copper and lead) and Erekir bridge (built from beryllium). */
    public static Battery bridge, erekirBridge;
    public static Seq<Battery> bridges = new Seq<>();

    private final ApClient client;
    /** Planets of the current campaign; bridges only work there. */
    private final arc.func.Prov<Seq<String>> campaign;
    private boolean enabled;
    private float timer;
    private @Nullable String pendingTag;
    private long pendingSince;
    /** No withdrawals before this time (the pool was empty last time). */
    private long quietUntil;
    /** Last pool value seen, in joules; NaN while unknown. */
    public double poolJoules = Double.NaN;

    /** Must run during content loading. */
    public static void loadContent(){
        bridge = new Bridge("energy-link-bridge"){{
            requirements(Category.power, BuildVisibility.campaignOnly, with(Items.copper, 200, Items.lead, 300, Items.silicon, 150, Items.graphite, 100));
            size = 2;
            consumePowerBuffered(BRIDGE_CAPACITY);
            baseExplosiveness = 2f;
        }};
        erekirBridge = new Bridge("energy-link-bridge-erekir"){{
            requirements(Category.power, BuildVisibility.campaignOnly, with(Items.beryllium, 300, Items.graphite, 100, Items.silicon, 150));
            size = 2;
            consumePowerBuffered(BRIDGE_CAPACITY);
            baseExplosiveness = 2f;
        }};
        bridges = Seq.with(bridge, erekirBridge);
    }

    public EnergyLink(ApClient client, arc.func.Prov<Seq<String>> campaign){
        this.client = client;
        this.campaign = campaign;
        instance = this;
    }

    /** The game's Energy Link, for the bridges' info bar. */
    static @Nullable EnergyLink instance;

    /** A battery with an extra bar showing the shared pool. */
    static class Bridge extends Battery{
        Bridge(String name){
            super(name);
        }

        @Override
        public void setBars(){
            super.setBars();
            addBar("archipelago-energylink", b -> new Bar(
                () -> instance == null ? "" : instance.shortText(),
                () -> Pal.powerBar,
                () -> instance != null && instance.enabled && instance.poolJoules > 0 ? 1f : 0f));
        }
    }

    /** Whether the pool belongs on screen: on, connected and playing a sector of the multiworld. */
    public boolean showable(){
        return enabled && client.status() == Status.connected && Vars.state.isGame() && Vars.state.isCampaign() &&
            Vars.state.rules.sector != null && campaign.get().contains(Vars.state.rules.sector.planet.name);
    }

    /** "Energy Link: 6.75 MJ", or a note that it is off. */
    public String shortText(){
        if(!enabled) return Core.bundle.get("archipelago.energylink.short.off");
        return Core.bundle.format("archipelago.energylink.short", Double.isNaN(poolJoules) ? "?" : formatJoules(poolJoules));
    }

    public String key(){
        return "EnergyLink" + client.team();
    }

    public boolean enabled(){
        return enabled;
    }

    /** Turn the feature on or off for the current multiworld; the bridge can only be built while on. */
    public void setEnabled(boolean on){
        enabled = on;
        pendingTag = null;
        poolJoules = Double.NaN;
        if(on){
            for(Battery b : bridges) b.quietUnlock();
            client.setNotify(key());
            client.get(key());
        }else{
            for(Battery b : bridges) b.clearUnlock();
        }
    }

    public void update(){
        if(!enabled || client.status() != Status.connected) return;
        timer += Time.delta;
        if(timer < INTERVAL) return;
        timer = 0f;

        if(!Vars.state.isCampaign() || Vars.state.rules.sector == null || !campaign.get().contains(Vars.state.rules.sector.planet.name) || Vars.net.client()) return;
        Seq<Building> bridges = placedBridges();
        if(bridges.isEmpty()) return;
        if(pendingTag != null && Time.timeSinceMillis(pendingSince) >= WITHDRAW_TIMEOUT_MS){
            pendingTag = null; //no answer; try again
        }

        //each power grid is balanced on its own: bridges on one grid share its charge evenly,
        //a full grid sends its surplus and an empty grid draws, whatever the other grids hold
        float surplus = 0f, deficit = 0f;
        for(Seq<Building> grid : grids(bridges)){
            float capacity = grid.size * BRIDGE_CAPACITY;
            float stored = stored(grid);
            if(stored > capacity * HIGH){
                surplus += stored - capacity * TARGET;
                stored = capacity * TARGET;
            }else if(stored < capacity * LOW){
                deficit += capacity * TARGET - stored;
            }
            setFill(grid, stored / capacity);
        }
        if(surplus > 0f) deposit(surplus);

        if(deficit > 0f && pendingTag == null && Time.millis() >= quietUntil){
            long joules = (long)(deficit * JOULES_PER_UNIT);
            if(joules <= 0) return;
            pendingTag = UUID.randomUUID().toString();
            pendingSince = Time.millis();
            Jval ops = Jval.newArray();
            ops.add(ApClient.operation("add", Jval.valueOf(-joules)));
            ops.add(ApClient.operation("max", Jval.valueOf(0)));
            Jval extra = Jval.newObject();
            extra.put(TAG_FIELD, pendingTag);
            client.set(key(), Jval.valueOf(0), ops, true, extra);
        }
    }

    private void deposit(float units){
        long joules = (long)(units * JOULES_PER_UNIT * DEPOSIT_EFFICIENCY);
        if(joules <= 0) return;
        Jval ops = Jval.newArray();
        ops.add(ApClient.operation("add", Jval.valueOf(joules)));
        client.set(key(), Jval.valueOf(0), ops, false, null);
    }

    /** SetReply/Retrieved for our key. */
    public void onDataStorage(String key, Jval value, Jval packet){
        if(!enabled || !key.equals(key())) return;
        if(value == null || value.isNull()) poolJoules = 0; //never used yet
        else if(value.isNumber()) poolJoules = value.asDouble();

        String tag = packet.getString(TAG_FIELD, null);
        if(tag == null || !tag.equals(pendingTag)) return;
        pendingTag = null;
        Jval original = packet.get("original_value");
        if(original == null || !original.isNumber() || value == null || !value.isNumber()) return;
        double gained = original.asDouble() - value.asDouble();
        if(gained <= 0){
            quietUntil = Time.millis() + 10000;
            return;
        }

        float units = (float)(gained / JOULES_PER_UNIT);
        float leftover = units;
        if(Vars.state.isCampaign()){
            leftover = give(placedBridges(), units);
        }
        //energy that no longer fits (bridges destroyed or sector left) goes back without loss
        if(leftover > 0.001f){
            Jval ops = Jval.newArray();
            ops.add(ApClient.operation("add", Jval.valueOf((long)(leftover * JOULES_PER_UNIT))));
            client.set(key(), Jval.valueOf(0), ops, false, null);
        }
    }

    private static Seq<Building> placedBridges(){
        Seq<Building> out = new Seq<>();
        for(Battery b : bridges) out.addAll(Vars.state.rules.defaultTeam.data().getBuildings(b));
        return out;
    }

    /** Placed bridges grouped by power grid. */
    static Seq<Seq<Building>> grids(Seq<Building> bridges){
        ObjectMap<Object, Seq<Building>> byGraph = new ObjectMap<>();
        Seq<Seq<Building>> out = new Seq<>();
        for(Building b : bridges){
            Object graph = b.power.graph != null ? b.power.graph : b;
            Seq<Building> grid = byGraph.get(graph);
            if(grid == null){
                grid = new Seq<>();
                byGraph.put(graph, grid);
                out.add(grid);
            }
            grid.add(b);
        }
        return out;
    }

    private static float stored(Seq<Building> grid){
        float stored = 0f;
        for(Building b : grid) stored += Mathf.clamp(b.power.status) * BRIDGE_CAPACITY;
        return stored;
    }

    private static void setFill(Seq<Building> grid, float fill){
        fill = Mathf.clamp(fill);
        for(Building b : grid) b.power.status = fill;
    }

    /**
     * Shares withdrawn energy between the grids, emptiest first in proportion to what each needs to
     * reach half, then any rest in proportion to free space.
     * @return what did not fit
     */
    static float give(Seq<Building> bridges, float units){
        Seq<Seq<Building>> grids = grids(bridges);
        for(int pass = 0; pass < 2 && units > 0.0001f; pass++){
            float target = pass == 0 ? TARGET : 1f;
            float need = 0f;
            for(Seq<Building> grid : grids) need += Math.max(grid.size * BRIDGE_CAPACITY * target - stored(grid), 0f);
            if(need <= 0f) continue;
            float share = Math.min(units / need, 1f), given = 0f;
            for(Seq<Building> grid : grids){
                float capacity = grid.size * BRIDGE_CAPACITY, stored = stored(grid);
                float add = Math.max(capacity * target - stored, 0f) * share;
                setFill(grid, (stored + add) / capacity);
                given += add;
            }
            units -= given;
        }
        return Math.max(units, 0f);
    }

    public String describe(){
        if(!enabled) return Core.bundle.get("archipelago.energylink.off");
        if(Double.isNaN(poolJoules)) return Core.bundle.format("archipelago.energylink.pool", "?");
        return Core.bundle.format("archipelago.energylink.pool", formatJoules(poolJoules));
    }

    public static String formatJoules(double joules){
        String[] prefixes = {"", "k", "M", "G", "T", "P", "E", "Z", "Y"};
        int i = 0;
        while(Math.abs(joules) >= 1000 && i < prefixes.length - 1){
            joules /= 1000;
            i++;
        }
        return Strings.autoFixed((float)joules, 2) + " " + prefixes[i] + "J";
    }
}
