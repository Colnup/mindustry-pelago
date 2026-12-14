package archipelago.game;

import archipelago.net.*;
import archipelago.net.ApClient.*;
import arc.*;
import arc.struct.*;
import arc.util.*;
import arc.util.serialization.*;
import mindustry.*;
import mindustry.content.*;
import mindustry.content.TechTree.*;
import mindustry.ctype.*;
import mindustry.game.EventType.*;
import mindustry.type.*;
import mindustry.world.blocks.storage.CoreBlock.*;

import java.util.*;

/**
 * Connects the Archipelago client to the campaign: applies received items as unlocks, sends researched
 * checks as locations, delivers shipments and reports the goal.
 *
 * Unlock state in Mindustry is global to the data folder, so Archipelago mode takes over the unlocks of the
 * campaign planets (Serpulo, Erekir or both) in the folder it runs in. A backup of the vanilla state is kept so it
 * can be restored. Planets outside the multiworld's campaign are left alone.
 */
public class ApGame implements ApClient.Listener{
    private static final String
        keyMode = "archipelago-mode",
        keySeed = "archipelago-seed",
        keyProcessed = "archipelago-items-processed",
        keyShipments = "archipelago-shipments",
        keyBackup = "archipelago-vanilla-backup",
        keyGoal = "archipelago-goal",
        keyCampaign = "archipelago-campaign",
        keyCost = "archipelago-cost-percent",
        keyUuid = "archipelago-uuid",
        keyReveal = "archipelago-reveal",
        keyScouts = "archipelago-scouts",
        keySlotData = "archipelago-slot-data",
        keyReceivedCounts = "archipelago-received-counts",
        keyFreeLaunch = "archipelago-free-launch-used-";

    public final GameData data;
    public final ApTrees tree;
    public final ApClient client;
    public final EnergyLink energyLink;
    public final Tweaks tweaks;
    public final Effects effects;
    public final DeathLink deathLink;
    public final CoreUnits coreUnits;
    /** Client settings for messages: hide player chat, and only show item messages that involve this slot. */
    public static final String keyHideChat = "archipelago-chat-hide", keyOwnItemsOnly = "archipelago-chat-own-items";
    public final Seq<String> log = new Seq<>();
    /** Called on the main thread after anything shown in the dialog changes. */
    public Runnable onChange = () -> {};
    /** Called for every newly received effect item (buffs, traps, nothing). */
    public arc.func.Cons<GameData.Item> onEffect = item -> {};
    /** Called on the main thread after a batch of received items has been applied. */
    public Runnable onItemsApplied = () -> {};
    /** Asks the player to confirm starting a new multiworld in this data folder; must call back with the answer. */
    public NewSeedPrompt newSeedPrompt = (seed, hasCampaign, answer) -> answer.get(true);

    public String statusText = "Not connected.";

    /** All Archipelago-controlled content: blocks, units and sector presets, by item id. */
    private final LongMap<UnlockableContent> unlockContent = new LongMap<>();
    /** Tree resources of each planet, whose unlock flags are reset for a new multiworld. */
    private final ObjectMap<String, Seq<UnlockableContent>> treeResources = new ObjectMap<>();
    /** Planet of each unlock and progressive item. */
    private final LongMap<String> itemPlanet = new LongMap<>();
    /** Tiers of each progressive item, in order. */
    private final LongMap<Seq<UnlockableContent>> progressiveTiers = new LongMap<>();
    /** Copies of each item received in the current session (after the full list arrived). */
    private final Map<Long, Integer> receivedCounts = new HashMap<>();
    private Jval slotData;

    /** True between an accepted login and the next disconnect; items are only applied while ready. */
    private boolean ready;
    private int receivedCount;
    /** Item ids received in the current session (after the full list arrived). */
    public final Set<Long> receivedIds = new HashSet<>();
    /** Locations the server reports as checked for this slot. */
    public final Set<Long> serverChecked = new HashSet<>();
    private final Seq<Runnable> pendingPackets = new Seq<>();
    private float shipmentTimer;

    public interface NewSeedPrompt{
        void ask(String seed, boolean hasCampaign, arc.func.Boolc answer);
    }

    public ApGame(GameData data, ApTrees tree){
        this.data = data;
        this.tree = tree;
        this.client = new ApClient(this, Core.app::post);
        this.energyLink = new EnergyLink(client, this::campaign);

        for(GameData.Item item : data.unlockItems){
            UnlockableContent content = switch(item.kind){
                case "block" -> Vars.content.block(item.content);
                case "unit" -> Vars.content.unit(item.content);
                case "sector" -> Vars.content.sector(item.content);
                default -> null;
            };
            if(content == null) throw new IllegalStateException("Unknown " + item.kind + " " + item.content);
            unlockContent.put(item.id, content);
            itemPlanet.put(item.id, item.planet);
        }
        for(GameData.Item item : data.progressiveItems){
            Seq<UnlockableContent> tiers = new Seq<>();
            for(String key : item.tiers){
                GameData.Node node = data.nodeByName.get(key);
                UnlockableContent content = node == null ? null : node.type.equals("unit") ? Vars.content.unit(node.name) : Vars.content.block(node.name);
                if(content == null) throw new IllegalStateException("Unknown tier " + key + " of " + item.name);
                tiers.add(content);
            }
            progressiveTiers.put(item.id, tiers);
            itemPlanet.put(item.id, item.planet);
        }
        for(GameData.Node node : data.nodes){
            UnlockableContent content = node.type.equals("item") ? Vars.content.item(node.name) :
                node.type.equals("liquid") ? Vars.content.liquid(node.name) : null;
            if(content != null) treeResources.get(node.planet, Seq::new).add(content);
        }

        if(!Core.settings.has(keyUuid)) Core.settings.put(keyUuid, UUID.randomUUID().toString());
        tweaks = new Tweaks(this);
        effects = new Effects(this);
        deathLink = new DeathLink(this);
        coreUnits = new CoreUnits(this);

        Events.on(UnlockEvent.class, e -> {
            if(e.content instanceof CheckContent check && check.location >= 0 && tree.activeChecks().contains(check, true)){
                //without sector items, researching a sector's entry unlocks the sector, as in the normal game
                if(check.original instanceof SectorPreset preset && !sectorItems()) preset.unlock();
                if(!sendable(check)) return;
                LongSeq one = new LongSeq();
                one.add(check.location);
                client.sendLocations(one);
            }
        });
        Events.on(SectorCaptureEvent.class, e -> {
            if(e.sector.preset != null && goals().contains(e.sector.preset.name)) checkGoal();
        });
        Events.on(WorldLoadEvent.class, e -> Core.app.post(this::deliverShipments));
        Events.run(Trigger.update, () -> {
            energyLink.update();
            shipmentTimer += Time.delta;
            if(shipmentTimer >= 120f){
                shipmentTimer = 0f;
                deliverShipments();
                if(goalType().equals("resources")) checkGoal();
            }
        });
    }

    /** Called once after content and UI are loaded. */
    public void start(){
        applyCost();
        if(apMode()){
            tree.setSectorChecks(sectorItems());
            tree.activate(campaign());
        }
        applyOptions();
    }

    /** Apply every option of the multiworld to the game (or undo them outside Archipelago mode). */
    public void applyOptions(){
        tweaks.apply();
        effects.apply();
        coreUnits.apply();
        deathLink.updateTags();
    }

    /** Research cost: the multiworld's cost percentage, minus the research discount buffs. */
    public void applyCost(){
        tree.setCostPercent(costPercent() * (100 - effects.discount()) / 100f);
    }

    /** Content this multiworld has given us so far (unlock items and progressive tiers), as last synced. */
    public ObjectSet<UnlockableContent> ownedContent(){
        ObjectSet<UnlockableContent> owned = new ObjectSet<>();
        Jval counts = Jval.read(Core.settings.getString(keyReceivedCounts, "{}"));
        for(var entry : counts.asObject()){
            long id = Long.parseLong(entry.key);
            int copies = entry.value.asInt();
            UnlockableContent content = unlockContent.get(id);
            if(content != null && inCampaign(id)) owned.add(content);
            Seq<UnlockableContent> tiers = progressiveTiers.get(id);
            if(tiers != null && inCampaign(id)) for(int i = 0; i < Math.min(copies, tiers.size); i++) owned.add(tiers.get(i));
        }
        return owned;
    }

    /** Unlock a received block or unit; returns whether it was newly unlocked. */
    private boolean unlockReceived(UnlockableContent content, boolean bulk){
        if(!content.locked()) return false;
        if(content instanceof mindustry.world.Block block){
            Seq<UnitType> units = tweaks.gateUnits(block);
            if(units != null && !units.contains(u -> !u.locked())) return false; //waits for its unit (Tweaks.refreshGates)
        }
        if(bulk) content.quietUnlock();
        else content.unlock();
        return true;
    }

    /** Slot data of the current multiworld, kept so that options apply while offline too. */
    public Jval slot(){
        if(slotData == null) slotData = Jval.read(Core.settings.getString(keySlotData, "{}"));
        return slotData;
    }

    public boolean option(String key){
        return apMode() && slot().getBool(key, false);
    }

    /** Sectors are items and captures are checks (otherwise sectors unlock as in the normal game). */
    public boolean sectorItems(){
        return !apMode() || slot().getBool("sectors_as_locations", true);
    }

    /** Whether researching this check is a location of the multiworld (sector and resource checks can be off). */
    public boolean sendable(CheckContent check){
        if(check.location < 0) return false;
        if(check.original instanceof SectorPreset) return slot().getBool("sectors_as_locations", true);
        if(check.original instanceof Item || check.original instanceof Liquid) return slot().getBool("resources_as_locations", true);
        return true;
    }

    /** Active progressive items of this multiworld, by name. */
    public Seq<String> activeProgressive(){
        Seq<String> out = new Seq<>();
        Jval list = slot().get("progressive");
        if(list != null && list.isArray()) for(Jval name : list.asArray()) out.add(name.asString());
        return out;
    }

    /** How many copies of this item have been received (all sessions, as last synced). */
    public int receivedCount(long id){
        Jval counts = Jval.read(Core.settings.getString(keyReceivedCounts, "{}"));
        return counts.getInt(String.valueOf(id), 0);
    }

    /** Planets of the current multiworld's campaign. */
    public Seq<String> campaign(){
        return Seq.with(Core.settings.getString(keyCampaign, "serpulo").split(","));
    }

    private boolean inCampaign(long itemId){
        String planet = itemPlanet.get(itemId);
        return planet != null && campaign().contains(planet);
    }

    /** Unlock items of this multiworld's planets that have not been received yet, by name (for hints). */
    public Seq<GameData.Item> missingUnlocks(){
        Seq<GameData.Item> out = new Seq<>();
        ObjectSet<String> tierKeys = new ObjectSet<>();
        for(String name : activeProgressive()){
            GameData.Item item = data.itemByName.get(name);
            if(item == null || !inCampaign(item.id)) continue;
            tierKeys.addAll(item.tiers);
            if(receivedCounts.getOrDefault(item.id, 0) < item.tiers.size) out.add(item);
        }
        for(GameData.Item item : data.unlockItems){
            if(item.kind.equals("sector") && !sectorItems()) continue;
            GameData.Node node = data.nodes.find(n -> n.planet.equals(item.planet) && n.name.equals(item.content));
            if(node != null && tierKeys.contains(node.key)) continue;
            if(inCampaign(item.id) && !receivedIds.contains(item.id)) out.add(item);
        }
        out.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return out;
    }

    /** Archipelago-controlled content of the campaign planets (sectors only while they are items). */
    private Seq<UnlockableContent> controlledContent(){
        Seq<UnlockableContent> out = new Seq<>();
        for(var entry : unlockContent){
            if(inCampaign(entry.key) && (sectorItems() || !(entry.value instanceof SectorPreset))) out.add(entry.value);
        }
        return out;
    }

    public int costPercent(){
        return Core.settings.getInt(keyCost, 100);
    }

    public boolean ready(){
        return ready;
    }

    public boolean apMode(){
        return Core.settings.getBool(keyMode, false);
    }

    // region connection

    public void connect(String address, String slot, String password){
        ready = false;
        pendingPackets.clear();
        client.connect(address, slot, password, Core.settings.getString(keyUuid));
    }

    public void disconnect(){
        client.disconnect();
    }

    @Override
    public void onStatus(Status status, String message){
        statusText = message;
        if(status == Status.disconnected){
            ready = false;
            pendingPackets.clear();
        }
        addLog(status == Status.disconnected ? "[lightgray]" + ApClient.escape(message) : "[accent]" + ApClient.escape(message));
    }

    @Override
    public void onRefused(String reason){
        addLog("[scarlet]" + ApClient.escape(reason));
        toast("[scarlet]Archipelago: " + ApClient.escape(reason));
    }

    @Override
    public void onConnected(String seedName, int team, int slot, Jval slotData, LongSeq checked){
        int version = slotData.getInt("data_version", -1);
        if(version != data.dataVersion){
            addLog("[scarlet]This multiworld was generated with Mindustry data version " + version +
                ", but this mod uses version " + data.dataVersion + ". Use matching versions of the mod and the apworld.");
            client.disconnect();
            return;
        }
        String seedKey = seedName + "/" + team + "/" + slot;
        if(apMode() && seedKey.equals(Core.settings.getString(keySeed, ""))){
            begin(slotData, checked);
            return;
        }

        Seq<String> planets = slotCampaign(slotData);
        boolean hasCampaign = planets.contains(p -> {
            Planet planet = Vars.content.planet(p);
            return planet != null && planet.sectors.contains(s -> s.hasBase());
        });
        newSeedPrompt.ask(seedName, hasCampaign, accepted -> {
            if(client.status() != Status.connected) return;
            if(!accepted){
                addLog("[lightgray]Cancelled; nothing was changed.");
                client.disconnect();
                return;
            }
            Core.settings.put(keyCampaign, planets.toString(","));
            Core.settings.put(keySlotData, slotData.toString(Jval.Jformat.plain));
            this.slotData = null;
            startNewSeed(seedKey);
            begin(slotData, checked);
        });
    }

    private static Seq<String> slotCampaign(Jval slotData){
        Seq<String> planets = new Seq<>();
        Jval list = slotData.get("campaign");
        if(list != null && list.isArray()) for(Jval p : list.asArray()) planets.add(p.asString());
        if(planets.isEmpty()) planets.add("serpulo");
        return planets;
    }

    private void begin(Jval slotData, LongSeq checked){
        Core.settings.put(keySlotData, slotData.toString(Jval.Jformat.plain));
        this.slotData = null;
        Core.settings.put(keyCampaign, slotCampaign(slotData).toString(","));
        Seq<String> goals = new Seq<>();
        Jval goalList = slotData.get("goals");
        if(goalList != null && goalList.isArray()) for(Jval g : goalList.asArray()) goals.add(g.asString());
        if(goals.isEmpty()) goals.add(slotData.getString("goal", ""));
        Core.settings.put(keyGoal, goals.toString(","));
        Core.settings.put(keyCost, slotData.getInt("research_cost_percent", 100));
        Core.settings.put(keyReveal, slotData.getBool("reveal_items_in_tree", false));
        applyCost();
        enterApMode();
        tree.setSectorChecks(sectorItems());
        applyOptions();
        energyLink.setEnabled(slotData.getBool("energy_link", false));
        ready = true;
        goalSent = false;
        receivedCount = 0;
        receivedIds.clear();

        //checks the server already has are marked researched here; local ones it lacks are sent
        serverChecked.clear();
        markChecked(checked);
        LongSeq local = new LongSeq();
        for(CheckContent check : tree.activeChecks()){
            if(!check.unlocked()) continue;
            if(sendable(check)) local.add(check.location);
            if(check.original instanceof SectorPreset preset && !sectorItems() && preset.locked()) preset.quietUnlock();
        }
        client.sendLocations(local);
        checkGoal();

        if(Core.settings.getBool(keyReveal, false)){
            LongSeq all = new LongSeq();
            for(CheckContent check : tree.activeChecks()) if(sendable(check)) all.add(check.location);
            client.scout(all);
        }
        applyReveal();

        for(Runnable packet : pendingPackets) packet.run();
        pendingPackets.clear();
        onChange.run();
    }

    // endregion
    // region Archipelago mode

    private void enterApMode(){
        backupVanilla();
        Core.settings.put(keyMode, true);
        tree.activate(campaign());
    }

    /** Leave Archipelago mode: restore the backed up vanilla unlocks and the normal tech tree. */
    public void leaveApMode(){
        client.disconnect();
        if(Core.settings.has(keyBackup)){
            restoreVanilla();
            Core.settings.remove(keyBackup);
        }
        Core.settings.put(keyMode, false);
        Core.settings.remove(keySeed);
        Core.settings.remove(keyScouts);
        energyLink.setEnabled(false);
        applyReveal();
        tree.deactivate();
        Core.settings.remove(keyCampaign);
        Core.settings.remove(keySlotData);
        Core.settings.remove(keyReceivedCounts);
        slotData = null;
        tree.setSectorChecks(true);
        applyOptions();
        addLog("[accent]Left Archipelago mode; the normal tech tree and your previous unlocks are back.");
    }

    /** Wipe progress belonging to a previous multiworld. */
    private void startNewSeed(String seedKey){
        backupVanilla();
        for(String planet : campaign()){
            ApTree planetTree = tree.get(planet);
            if(planetTree == null) continue;
            for(TechNode node : planetTree.nodes){
                node.content.clearUnlock();
                node.reset();
            }
            for(UnlockableContent content : treeResources.get(planet, Seq::new)) content.clearUnlock();
        }
        for(UnlockableContent content : controlledContent()) content.clearUnlock();
        //without sector items the sectors start locked as in a new campaign, except the first one
        for(String planet : campaign()){
            ApTree planetTree = tree.get(planet);
            if(planetTree == null) continue;
            for(SectorPreset preset : planetTree.sectorPresets()) preset.clearUnlock();
        }
        Core.settings.put(keySeed, seedKey);
        for(String planet : data.startingContent.keys()) Core.settings.remove(keyFreeLaunch + planet);
        Core.settings.put(keyProcessed, 0);
        Core.settings.remove(keyReceivedCounts);
        Core.settings.remove(keyShipments);
        Core.settings.remove(keyScouts);
        addLog("[accent]Started a new Archipelago run in this data folder.");
    }

    private Seq<UnlockableContent> backedUpContent(){
        Seq<UnlockableContent> all = new Seq<>();
        for(var entry : unlockContent) if(inCampaign(entry.key)) all.add(entry.value);
        for(String planet : campaign()) all.addAll(treeResources.get(planet, Seq::new));
        return all;
    }

    /** Record the vanilla state of campaign content not backed up yet (a later multiworld may add a planet). */
    private void backupVanilla(){
        Jval backup = Jval.read(Core.settings.getString(keyBackup, "{}"));
        for(UnlockableContent content : backedUpContent()){
            if(backup.get(content.name) == null) backup.put(content.name, content.unlocked());
        }
        Core.settings.put(keyBackup, backup.toString(Jval.Jformat.plain));
    }

    /** Restore everything the backup knows about, and only that. */
    private void restoreVanilla(){
        Jval backup = Jval.read(Core.settings.getString(keyBackup, "{}"));
        Seq<UnlockableContent> all = new Seq<>();
        all.addAll(unlockContent.values().toSeq());
        for(var list : treeResources.values()) all.addAll(list);
        for(UnlockableContent content : all.distinct()){
            Jval value = backup.get(content.name);
            if(value == null) continue;
            if(value.asBool()) content.quietUnlock();
            else content.clearUnlock();
        }
    }

    // endregion
    // region items

    @Override
    public void onItems(int index, List<NetItem> items){
        if(!ready){
            pendingPackets.add(() -> onItems(index, items));
            return;
        }
        if(index == 0){
            //full list: the server sends every item again after logging in
            receivedCount = 0;
            receivedIds.clear();
            receivedCounts.clear();
        }else if(index != receivedCount){
            client.sync();
            return;
        }

        int processed = Core.settings.getInt(keyProcessed, 0);
        boolean bulk = items.size() > 3;
        int newUnlocks = 0;
        Seq<String> newShipments = new Seq<>();
        for(int i = 0; i < items.size(); i++){
            NetItem netItem = items.get(i);
            int position = index + i;
            receivedIds.add(netItem.item);
            int copies = receivedCounts.merge(netItem.item, 1, Integer::sum);
            GameData.Item item = data.items.get(netItem.item);
            if(item == null) continue;

            if(item.kind.equals("filler")){
                if(position >= processed){
                    queueShipment(item);
                    newShipments.add(item.name);
                }
            }else if(item.kind.equals("effect")){
                if(position >= processed) onEffect.get(item);
            }else if(item.kind.equals("progressive")){
                Seq<UnlockableContent> tiers = progressiveTiers.get(item.id);
                if(inCampaign(item.id) && copies <= tiers.size && unlockReceived(tiers.get(copies - 1), bulk)) newUnlocks++;
            }else if(item.kind.equals("sector") && !sectorItems()){
                //not an item in this multiworld
            }else if(inCampaign(item.id)){
                if(unlockReceived(unlockContent.get(item.id), bulk)) newUnlocks++;
            }
            if(position >= processed){
                String from = client.playerName(netItem.player);
                addLog("Received [" + ApClient.itemColor(netItem.flags) + "]" + ApClient.escape(item.name) + "[]" +
                    (netItem.player == client.slot() ? "" : " from [#fafad2]" + ApClient.escape(from) + "[]"));
            }
        }
        receivedCount = index + items.size();

        if(index == 0){
            //anything not in the full list is not ours (yet) in this multiworld
            ObjectSet<UnlockableContent> owned = new ObjectSet<>();
            for(long id : receivedIds){
                UnlockableContent content = unlockContent.get(id);
                if(content != null) owned.add(content);
                Seq<UnlockableContent> tiers = progressiveTiers.get(id);
                if(tiers != null) for(int i = 0; i < Math.min(tiers.size, receivedCounts.get(id)); i++) owned.add(tiers.get(i));
            }
            for(UnlockableContent content : controlledContent()){
                if(!owned.contains(content) && content.unlocked()) content.clearUnlock();
            }
        }
        Jval counts = Jval.newObject();
        for(var entry : receivedCounts.entrySet()) counts.put(String.valueOf(entry.getKey()), entry.getValue());
        Core.settings.put(keyReceivedCounts, counts.toString(Jval.Jformat.plain));
        tweaks.refreshGates();
        effects.apply();
        onItemsApplied.run();
        if(receivedCount > processed) Core.settings.put(keyProcessed, receivedCount);
        if(bulk && newUnlocks > 0) toast("Archipelago: received " + newUnlocks + " unlocks");
        if(!bulk) for(String name : newShipments) toast("Archipelago: " + ApClient.escape(name));
        if(bulk && Vars.control != null) Vars.control.checkAutoUnlocks();
        onChange.run();
    }

    // region revealed items

    @Override
    public void onLocationInfo(List<NetItem> items){
        if(!ready) return;
        //remember what each location holds, so the tree keeps showing it while offline
        Jval scouts = Jval.read(Core.settings.getString(keyScouts, "{}"));
        for(NetItem item : items){
            Jval entry = Jval.newObject();
            entry.put("item", item.item);
            entry.put("player", item.player);
            entry.put("flags", item.flags);
            entry.put("name", client.itemName(item.item, item.player));
            entry.put("owner", client.playerName(item.player));
            entry.put("own", item.player == client.slot());
            scouts.put(String.valueOf(item.location), entry);
        }
        Core.settings.put(keyScouts, scouts.toString(Jval.Jformat.plain));
        applyReveal();
    }

    /** Show what each check holds, if the multiworld allows it; otherwise the original names and icons. */
    public void applyReveal(){
        boolean on = apMode() && Core.settings.getBool(keyReveal, false);
        Jval scouts = on ? Jval.read(Core.settings.getString(keyScouts, "{}")) : null;
        for(CheckContent check : tree.checks){
            if(scouts != null && !tree.activeChecks().contains(check, true)){
                check.unreveal();
                continue;
            }
            Jval entry = scouts == null ? null : scouts.get(String.valueOf(check.location));
            if(entry == null){
                check.unreveal();
                continue;
            }
            int flags = entry.getInt("flags", 0);
            String kind = Core.bundle.get(
                (flags & 0b001) != 0 ? "archipelago.class.progression" :
                (flags & 0b010) != 0 ? "archipelago.class.useful" :
                (flags & 0b100) != 0 ? "archipelago.class.trap" : "archipelago.class.filler");
            GameData.Item own = entry.getBool("own", false) ? data.items.get(entry.getLong("item", -1)) : null;
            if(own != null){
                UnlockableContent content = own.kind.equals("filler") ? Vars.content.item(own.content) :
                    own.kind.equals("progressive") ? progressiveTiers.get(own.id).first() : unlockContent.get(own.id);
                check.reveal(own.name, content == null ? (Core.atlas == null ? null : Core.atlas.find("archipelago-logo")) : content.uiIcon,
                    Core.bundle.format("archipelago.check.own", own.name, kind));
            }else{
                String item = entry.getString("name", "?"), owner = entry.getString("owner", "?");
                check.reveal(Core.bundle.format("archipelago.check.foreign", owner, item),
                    Core.atlas == null ? null : Core.atlas.find("archipelago-logo"),
                    Core.bundle.format("archipelago.check.foreign.description", item, owner, kind));
            }
        }
    }

    // endregion

    @Override
    public void onDataStorage(String key, Jval value, Jval packet){
        energyLink.onDataStorage(key, value, packet);
        onChange.run();
    }

    @Override
    public void onCheckedLocations(LongSeq checked){
        if(ready) markChecked(checked);
    }

    /** Mark checks the server knows about (for example from a co-op partner or !collect) as researched. */
    private void markChecked(LongSeq checked){
        for(int i = 0; i < checked.size; i++){
            serverChecked.add(checked.get(i));
            CheckContent check = tree.checkByLocation.get(checked.get(i));
            if(check != null && check.locked()) check.quietUnlock();
        }
    }

    // endregion
    // region shipments

    private void queueShipment(GameData.Item item){
        Jval pending = Jval.read(Core.settings.getString(keyShipments, "{}"));
        pending.put(item.content, pending.getInt(item.content, 0) + item.amount);
        Core.settings.put(keyShipments, pending.toString(Jval.Jformat.plain));
        deliverShipments();
    }

    /**
     * Shipments go into the core of the campaign sector being played, as soon as there is one. Each resource waits for
     * a sector of a planet that uses it (beryllium for Erekir, copper for Serpulo; graphite fits either).
     */
    public void deliverShipments(){
        if(!Core.settings.has(keyShipments) || !Vars.state.isCampaign() || Vars.state.rules.sector == null ||
            !campaign().contains(Vars.state.rules.sector.planet.name) || Vars.net.client()) return;
        CoreBuild core = Vars.state.rules.defaultTeam.core();
        if(core == null) return;
        Planet planet = Vars.state.rules.sector.planet;

        Jval pending = Jval.read(Core.settings.getString(keyShipments, "{}"));
        Jval waiting = Jval.newObject();
        StringBuilder delivered = new StringBuilder();
        for(var entry : pending.asObject()){
            Item item = Vars.content.item(entry.key);
            int amount = entry.value.asInt();
            if(item == null || amount <= 0) continue;
            Seq<Item> usable = planet == Planets.erekir ? Items.erekirItems : planet == Planets.serpulo ? Items.serpuloItems : null;
            if(usable != null && !usable.contains(item)){
                waiting.put(entry.key, amount);
                continue;
            }
            //the core can only hold so much; the rest is lost, as with any full core
            int accepted = Math.max(0, Math.min(amount, core.storageCapacity - core.items.get(item)));
            core.items.add(item, accepted);
            if(delivered.length() > 0) delivered.append(", ");
            delivered.append(accepted).append(' ').append(item.emoji()).append(item.localizedName);
        }
        if(waiting.asObject().isEmpty()) Core.settings.remove(keyShipments);
        else Core.settings.put(keyShipments, waiting.toString(Jval.Jformat.plain));
        if(delivered.length() > 0) toast("Archipelago shipment delivered: " + delivered);
    }

    // endregion
    // region goal

    /** Goal sector names: one per campaign planet, all of which must be captured. */
    public Seq<String> goals(){
        String value = Core.settings.getString(keyGoal, "");
        return value.isEmpty() ? new Seq<>() : Seq.with(value.split(","));
    }

    /** The multiworld's options, one line each, for /options. */
    public Seq<String> optionsSummary(){
        Jval slot = slot();
        Seq<String> out = new Seq<>();
        out.add("[accent]Campaign:[] " + campaign().toString(", ") + "    [accent]Goal:[] " + goalName());
        out.add("[accent]Research cost:[] " + costPercent() + "%    [accent]Sectors as locations:[] " + onOff(slot.getBool("sectors_as_locations", true)) +
            "    [accent]Resources as locations:[] " + onOff(slot.getBool("resources_as_locations", true)));
        Seq<String> progressive = activeProgressive();
        out.add("[accent]Progressive:[] " + (progressive.isEmpty() ? "none" : progressive.toString(", ")));
        out.add("[accent]Tutorial skip:[] " + onOff(option("tutorial_skip")) + "    [accent]Invasions disabled:[] " + onOff(option("disable_invasions")) +
            "    [accent]Faster production / units / conveyors:[] " + onOff(option("faster_production")) + " / " +
            onOff(option("faster_unit_production")) + " / " + onOff(option("faster_conveyor")));
        out.add("[accent]Death Link:[] " + (deathLink.enabled() ? slot.getString("death_link_mode", "unit").replace('_', ' ') : "off") +
            "    [accent]Energy Link:[] " + onOff(energyLink.enabled()));
        if(option("randomize_core_units_weapon")){
            for(var entry : coreUnits.picks) out.add("[accent]" + entry.key.localizedName + ":[] " + entry.value);
        }
        return out;
    }

    private static String onOff(boolean value){
        return value ? "on" : "off";
    }

    // region free launch (tutorial skip)

    /** Planets of the campaign whose one free launch is still unused. */
    public Seq<Planet> freeLaunchPlanets(){
        Seq<Planet> out = new Seq<>();
        if(!option("tutorial_skip")) return out;
        for(String name : campaign()){
            Planet planet = Vars.content.planet(name);
            if(planet != null && !Core.settings.getBool(keyFreeLaunch + name, false)) out.add(planet);
        }
        return out;
    }

    /** Sectors of a planet you may land on with its free launch: unlocked, preset, not yours yet. */
    public Seq<Sector> freeLaunchTargets(Planet planet){
        return planet.sectors.select(s -> s.preset != null && s.preset.unlocked() && !s.hasBase() &&
            data.nodes.contains(n -> n.planet.equals(planet.name) && n.name.equals(s.preset.name)));
    }

    /** Land on a sector without launching from a captured one; once per planet. Only from the main menu. */
    public void freeLaunch(Sector sector){
        if(!Vars.state.isMenu() || !freeLaunchPlanets().contains(sector.planet)) return;
        Core.settings.put(keyFreeLaunch + sector.planet.name, true);
        addLog("[accent]Free launch to " + sector.name() + ".");
        Vars.control.playSector(sector);
    }

    // endregion

    /** goal_sector (capture the goal sectors), conquest (capture every sector) or resources. */
    public String goalType(){
        return apMode() ? slot().getString("goal_type", "goal_sector") : "goal_sector";
    }

    public int resourcesRequired(){
        return slot().getInt("resources_required", 2000);
    }

    /** Whether the goal is met in this data folder. */
    public boolean goalMet(){
        if(goalType().equals("resources")){
            for(String planet : campaign()){
                Planet p = Vars.content.planet(planet);
                if(p == null) return false;
                ItemSeq total = planetItems(p);
                for(Item item : goalResources(planet)) if(total.get(item) < resourcesRequired()) return false;
            }
            return true;
        }
        Seq<String> goals = goals();
        if(goals.isEmpty()) return false;
        for(String name : goals){
            SectorPreset preset = Vars.content.sector(name);
            if(preset == null || preset.sector == null || !preset.sector.isCaptured()) return false;
        }
        return true;
    }

    /** Resources of the planet's tree, which the resources goal asks for. */
    public Seq<Item> goalResources(String planet){
        Seq<Item> out = new Seq<>();
        for(GameData.Node node : data.nodes(planet)){
            if(node.type.equals("item")){
                Item item = Vars.content.item(node.name);
                if(item != null) out.add(item);
            }
        }
        return out;
    }

    /** Everything in the cores of the planet's sectors, as research counts it. */
    public static ItemSeq planetItems(Planet planet){
        ItemSeq total = new ItemSeq();
        for(Sector sector : planet.sectors){
            if(sector.hasBase()) total.add(sector.items());
        }
        return total;
    }

    /** Report the goal once it is met (on capture, on login for progress made offline, and regularly for resources). */
    public void checkGoal(){
        if(!apMode() || client.status() != Status.connected || goalSent || !goalMet()) return;
        goalSent = true;
        client.sendGoal();
        addLog("[accent]Goal complete: " + ApClient.escape(goalName()) + "!");
    }

    private boolean goalSent;

    /** Send the goal again if it is met (Settings > Archipelago > verify victory). Returns whether it was. */
    public boolean verifyGoal(){
        goalSent = false;
        boolean met = goalMet();
        checkGoal();
        return met;
    }

    public String goalName(){
        switch(goalType()){
            case "resources" -> {
                return Core.bundle.format("archipelago.goal.resources", resourcesRequired());
            }
            case "conquest" -> {
                return Core.bundle.get("archipelago.goal.conquest");
            }
        }
        Seq<String> names = new Seq<>();
        for(String name : goals()){
            SectorPreset preset = Vars.content.sector(name);
            names.add(preset == null ? "?" : preset.localizedName);
        }
        return names.isEmpty() ? "?" : Core.bundle.format("archipelago.goal.capture", names.toString(" + "));
    }

    // endregion
    // region messages

    @Override
    public void onMessage(String markup, boolean concernsUs){
        onMessage(markup, concernsUs, "", concernsUs);
    }

    @Override
    public void onMessage(String markup, boolean concernsUs, String type, boolean involvesUs){
        if(type.equals("Chat") && Core.settings.getBool(keyHideChat, false)) return;
        if((type.equals("ItemSend") || type.equals("ItemCheat")) && !involvesUs && Core.settings.getBool(keyOwnItemsOnly, false)) return;
        addLog(markup);
        if(concernsUs) toast(markup);
    }

    @Override
    public void onBounced(Jval packet){
        deathLink.onBounced(packet);
    }

    public void addLog(String line){
        log.add(line);
        if(log.size > 300) log.remove(0);
        Log.info("[Archipelago] @", Strings.stripColors(line));
        onChange.run();
    }

    private void toast(String text){
        if(Vars.ui != null && Vars.ui.hudfrag != null && Vars.state.isGame()) Vars.ui.hudfrag.showToast(text);
    }

    // endregion
}
