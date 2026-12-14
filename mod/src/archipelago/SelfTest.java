package archipelago;

import archipelago.game.*;
import archipelago.net.ApClient.*;
import arc.*;
import arc.files.*;
import arc.struct.*;
import arc.util.*;
import mindustry.content.*;
import mindustry.ctype.*;
import mindustry.type.*;

/**
 * End-to-end check against a running Archipelago server, for development only. Enabled with
 * -Darchipelago.selftest=host:port/slot -Darchipelago.selftest.out=result.txt; quits the game when done.
 * Never use it on a data folder you care about: it starts an Archipelago run there.
 */
class SelfTest{
    static void startIfRequested(ApGame game){
        String spec = System.getProperty("archipelago.selftest");
        if(spec == null) return;
        String out = System.getProperty("archipelago.selftest.out", "archipelago-selftest.txt");
        String address = spec.substring(0, spec.lastIndexOf('/'));
        String slot = spec.substring(spec.lastIndexOf('/') + 1);
        StringBuilder report = new StringBuilder();
        Runnable[] step = new Runnable[1];
        long start = Time.millis();
        Seq<String> failures = new Seq<>();

        game.newSeedPrompt = (seed, hasCampaign, answer) -> answer.get(true);
        game.connect(address, slot, "");

        CheckContent[] target = {null};
        mindustry.gen.Building[] placed = {null, null, null};
        int[] logSize = {0};
        String[] hinted = {null};
        double[] poolBefore = {0};
        long[] phaseStart = {0};
        int[] phase = {0};
        Timer.schedule(() -> Core.app.post(() -> {
            if(phase[0] < 0) return;
            if(Time.timeSinceMillis(start) > 120000){
                failures.add("timed out in phase " + phase[0] + " (" + game.statusText + ")");
                phase[0] = 99;
            }
            switch(phase[0]){
                case 0 -> {
                    if(game.ready() && !game.receivedIds.isEmpty()){
                        report.append("connected, items received: ").append(game.receivedIds.size()).append('\n');
                        report.append("campaign: ").append(game.campaign()).append(", goals: ").append(game.goals()).append('\n');
                        expect(failures, game.tree.active(), "tree active");
                        for(ApTree t : game.tree.all){
                            boolean in = game.campaign().contains(t.planet.name);
                            expect(failures, t.active() == in, t.planet.name + " tree active only in its campaign");
                            expect(failures, (t.planet.techTree == t.root) == in, t.planet.name + " shows the right tree");
                            expect(failures, TechTree.all.contains(t.vanillaNodes.first(), true) != in, t.planet.name + " vanilla nodes swapped");
                        }
                        int mismatches = 0;
                        ObjectSet<UnlockableContent> owned = game.ownedContent();
                        for(GameData.Item item : game.data.unlockItems){
                            if(!game.campaign().contains(item.planet)) continue;
                            if(item.kind.equals("sector") && !game.sectorItems()) continue;
                            UnlockableContent content = item.kind.equals("block") ? Vars().block(item.content) :
                                item.kind.equals("unit") ? Vars().unit(item.content) : Vars().sector(item.content);
                            //progressive items unlock their tiers; Erekir factories also wait for one of their units
                            boolean expected = owned.contains(content);
                            if(expected && content instanceof mindustry.world.Block block && game.tweaks.gateUnits(block) != null){
                                expected = game.tweaks.gateUnits(block).contains(u -> !u.locked());
                            }
                            if(content.unlocked() != expected){
                                mismatches++;
                                report.append("mismatch: ").append(item.name).append(" unlocked=").append(content.unlocked()).append('\n');
                            }
                        }
                        expect(failures, mismatches == 0, "unlocks match received items");
                        for(String planet : game.campaign()){
                            for(String first : game.data.startingContent.get(planet)){
                                expect(failures, Vars().block(first).unlocked(), "starting item " + first + " unlocked");
                            }
                        }
                        SectorPreset gated = game.campaign().contains("serpulo") ? SectorPresets.frozenForest : SectorPresets.aegis;
                        expect(failures, gated.techNode.objectives.first() instanceof ApTree.ArchipelagoItemObjective, "sector gated by item");
                        if(!game.campaign().contains("erekir")){
                            expect(failures, !(SectorPresets.aegis.techNode.objectives.first() instanceof ApTree.ArchipelagoItemObjective), "Erekir left vanilla");
                        }
                        for(CheckContent check : game.tree.activeChecks()){
                            //locally a check can be ahead of the server (auto-unlocked "Produce" checks are still in flight)
                            if(game.serverChecked.contains(check.location)) expect(failures, check.unlocked(), "server-checked location researched: " + check.name);
                        }
                        for(CheckContent check : game.tree.activeChecks()){
                            if(check.techNode.requirements.length == 0 || check.original.techNode == null || check.original.techNode.requirements.length == 0) continue;
                            int base = check.original.techNode.requirements[0].amount;
                            float percent = game.costPercent() * (100 - game.effects.discount()) / 100f;
                            expect(failures, check.techNode.requirements[0].amount == Math.max(1, Math.round(base * percent / 100f)), "cost percent and discount applied to " + check.name);
                            break;
                        }
                        //options of the multiworld
                        report.append("options:\n");
                        for(String line : game.optionsSummary()) report.append("  ").append(Strings.stripColors(line)).append('\n');
                        if(game.option("disable_invasions")){
                            for(String planet : game.campaign()) expect(failures, !Vars().planet(planet).campaignRules.sectorInvasion, planet + " invasions off");
                        }
                        if(game.option("randomize_core_units_weapon")){
                            expect(failures, game.coreUnits.picks.size == 3 * game.campaign().size, "core units randomized: " + game.coreUnits.picks);
                        }
                        if(game.option("faster_conveyor") && game.campaign().contains("serpulo")){
                            expect(failures, ((mindustry.world.blocks.distribution.Conveyor)Blocks.conveyor).speed > 0.05f, "conveyors faster");
                        }
                        expect(failures, game.deathLink.enabled() == game.option("death_link"), "death link follows the option");
                        if(!game.activeProgressive().isEmpty()){
                            expect(failures, game.missingUnlocks().contains(i -> i.kind.equals("progressive")) || game.activeProgressive().allMatch(n -> {
                                GameData.Item item = game.data.itemByName.get(n);
                                return game.receivedCount(item.id) >= item.tiers.size;
                            }), "progressive items can be hinted");
                        }
                        target[0] = game.tree.activeChecks().find(c -> c.locked() && c.techNode.requirements.length > 0 && game.sendable(c));
                        expect(failures, EnergyLink.bridge.unlocked() == game.energyLink.enabled() && EnergyLink.erekirBridge.unlocked() == game.energyLink.enabled(), "energy link bridge availability");
                        ArchipelagoMod.dialog.show();
                        ArchipelagoMod.dialog.hide();
                        if(target[0] == null){
                            report.append("every location is already checked on the server; skipping research\n");
                            phase[0] = 99;
                            return;
                        }
                        report.append("researching ").append(target[0].name).append('\n');
                        target[0].unlock();
                        phase[0] = 1;
                    }
                }
                case 1 -> {
                    boolean revealWanted = Core.settings.getBool("archipelago-reveal", false);
                    if(game.serverChecked.contains(target[0].location) && (!revealWanted || game.tree.activeChecks().allMatch(CheckContent::revealed))){
                        report.append("server confirmed location ").append(target[0].location).append('\n');
                        if(revealWanted){
                            CheckContent foreign = game.tree.activeChecks().find(c -> c.localizedName.contains(" for "));
                            CheckContent own = game.tree.activeChecks().find(c -> !c.localizedName.contains(" for "));
                            if(foreign != null){
                                report.append("revealed foreign: ").append(foreign.original.name).append(" -> ").append(foreign.localizedName).append('\n');
                                expect(failures, foreign.uiIcon == Core.atlas.find("archipelago-logo") && Core.atlas.has("archipelago-logo"), "foreign item uses Archipelago logo");
                            }
                            if(own != null){
                                report.append("revealed own: ").append(own.original.name).append(" -> ").append(own.localizedName).append('\n');
                                expect(failures, own.uiIcon != Core.atlas.find("archipelago-logo") && own.uiIcon.found(), "own item uses its own icon");
                            }
                        }else{
                            expect(failures, game.tree.activeChecks().allMatch(c -> !c.revealed()), "nothing revealed when the option is off");
                        }
                        if(game.energyLink.enabled()){
                            mindustry.Vars.control.playSector(firstSector(game).sector);
                            phase[0] = 2;
                        }else{
                            phase[0] = 99;
                        }
                    }
                }
                case 2 -> {
                    var core = mindustry.Vars.state.isGame() ? mindustry.Vars.state.rules.defaultTeam.core() : null;
                    if(core != null && mindustry.Vars.state.rules.sector == firstSector(game).sector){
                        report.append("landed on ").append(firstSector(game).name).append('\n');
                        ApTree here = game.tree.get(firstSector(game).planet);
                        mindustry.Vars.ui.research.show();
                        expect(failures, mindustry.Vars.ui.research.root.node == here.root, "research dialog shows the Archipelago tree");
                        mindustry.Vars.ui.research.hide();
                        var bridgeBlock = here.planet == Planets.serpulo ? EnergyLink.bridge : EnergyLink.erekirBridge;
                        expect(failures, bridgeBlock.unlockedNow() && bridgeBlock.isOnPlanet(here.planet), "bridge buildable");
                        //three bridges far enough apart to be on separate power grids
                        for(int i = 0; i < placed.length; i++){
                            for(int r = 4; r < 40 && placed[i] == null; r++){
                                for(int dx = -r; dx <= r && placed[i] == null; dx++){
                                    for(int dy = -r; dy <= r && placed[i] == null; dy++){
                                        int x = core.tileX() + dx, y = core.tileY() + dy;
                                        boolean apart = true;
                                        for(int j = 0; j < i; j++) apart &= Math.max(Math.abs(placed[j].tileX() - x), Math.abs(placed[j].tileY() - y)) > 4;
                                        if(apart && mindustry.world.Build.validPlace(bridgeBlock, core.team, x, y, 0)){
                                            mindustry.Vars.world.tile(x, y).setBlock(bridgeBlock, core.team, 0);
                                            placed[i] = mindustry.Vars.world.tile(x, y).build;
                                        }
                                    }
                                }
                            }
                        }
                        boolean all = placed[0] != null && placed[1] != null && placed[2] != null;
                        expect(failures, all, "bridges placed");
                        if(!all){ phase[0] = 99; return; }
                        expect(failures, placed[0].power.graph != placed[1].power.graph && placed[1].power.graph != placed[2].power.graph && placed[0].power.graph != placed[2].power.graph, "bridges on separate grids");
                        poolBefore[0] = Double.isNaN(game.energyLink.poolJoules) ? 0 : game.energyLink.poolJoules;
                        //two full grids deposit; the third, at half, is left alone
                        placed[0].power.status = 0.95f;
                        placed[1].power.status = 0.95f;
                        placed[2].power.status = 0.5f;
                        phaseStart[0] = Time.millis();
                        phase[0] = 3;
                    }
                }
                case 3 -> {
                    if(game.energyLink.poolJoules > poolBefore[0]){
                        report.append("deposited: pool ").append(poolBefore[0]).append(" -> ").append(game.energyLink.poolJoules)
                            .append(", bridges now ").append(placed[0].power.status).append(' ').append(placed[1].power.status).append(' ').append(placed[2].power.status).append('\n');
                        double expected = poolBefore[0] + 2 * 0.45 * EnergyLink.BRIDGE_CAPACITY * EnergyLink.JOULES_PER_UNIT * EnergyLink.DEPOSIT_EFFICIENCY;
                        expect(failures, Math.abs(game.energyLink.poolJoules - expected) < 1000, "both full grids deposited (" + game.energyLink.poolJoules + " vs " + expected + ")");
                        for(var b : placed) expect(failures, Math.abs(b.power.status - 0.5f) < 0.01f, "bridge at half after deposit");
                        //the pool is on screen and on the bridges
                        expect(failures, game.energyLink.showable() && game.energyLink.shortText().contains("MJ"), "pool shown on the HUD: " + game.energyLink.shortText());
                        int bars = 0, vanilla = 0;
                        for(var ignored : placed[0].block.listBars()) bars++;
                        for(var ignored : Blocks.battery.listBars()) vanilla++;
                        expect(failures, bars == vanilla + 1, "bridge has the pool bar");
                        screenshot("hud");
                        //shipments of items this planet uses are delivered; the others wait for their planet
                        var usable = firstSector(game).planet == Planets.erekir ? Items.erekirItems : Items.serpuloItems;
                        var waiting = arc.util.serialization.Jval.read(Core.settings.getString("archipelago-shipments", "{}"));
                        boolean onlyOthers = true;
                        for(var entry : waiting.asObject()) onlyOthers &= !usable.contains(mindustry.Vars.content.item(entry.key));
                        expect(failures, onlyOthers, "pending shipments for this planet delivered (waiting: " + waiting + ")");
                        if(!waiting.asObject().isEmpty()) report.append("shipments waiting for their planet: ").append(waiting).append('\n');
                        //one empty grid draws even though another is still in the dead band
                        placed[0].power.status = 0.05f;
                        placed[1].power.status = 0.6f;
                        placed[2].power.status = 0.05f;
                        phase[0] = 4;
                    }
                }
                case 4 -> {
                    if(placed[0].power.status > 0.3f && placed[2].power.status > 0.3f){
                        report.append("withdrew: bridges now ").append(placed[0].power.status).append(' ').append(placed[1].power.status).append(' ').append(placed[2].power.status)
                            .append(", pool ").append(game.energyLink.poolJoules).append('\n');
                        expect(failures, Math.abs(placed[1].power.status - 0.6f) < 0.01f, "grid in the dead band untouched");
                        expect(failures, Math.abs(placed[0].power.status - placed[2].power.status) < 0.01f, "withdrawal shared between the empty grids");
                        phase[0] = 5;
                    }
                }
                case 5 -> {
                    //the Archipelago window from inside a game: pause menu button, hints
                    mindustry.Vars.ui.paused.show();
                    phaseStart[0] = Time.millis();
                    phase[0] = 6;
                }
                case 6 -> {
                    if(Time.timeSinceMillis(phaseStart[0]) < 1500) return;
                    boolean found = false;
                    for(var child : mindustry.Vars.ui.paused.cont.getChildren()){
                        if(child instanceof arc.scene.ui.TextButton b && b.getText().toString().equals(Core.bundle.get("archipelago.title"))) found = true;
                    }
                    expect(failures, found, "pause menu has the Archipelago button");
                    screenshot("paused");
                    phase[0] = 7;
                    phaseStart[0] = Time.millis();
                }
                case 7 -> {
                    if(Time.timeSinceMillis(phaseStart[0]) < 1000) return;
                    mindustry.Vars.ui.paused.hide();
                    ArchipelagoMod.dialog.show();
                    logSize[0] = game.log.size;
                    game.client.say("!hint");
                    phaseStart[0] = Time.millis();
                    phase[0] = 8;
                }
                case 8 -> {
                    if(game.log.size > logSize[0] && game.log.toString().toLowerCase().contains("point")){
                        report.append("!hint answered: ").append(game.log.peek()).append('\n');
                        var missing = game.missingUnlocks();
                        expect(failures, missing.size > 0, "missing items to hint");
                        ArchipelagoMod.dialog.showHintPicker();
                        hinted[0] = missing.first().name;
                        logSize[0] = game.log.size;
                        phaseStart[0] = Time.millis();
                        phase[0] = 9;
                    }else if(Time.timeSinceMillis(phaseStart[0]) > 15000){
                        expect(failures, false, "!hint answered");
                        phase[0] = 99;
                    }
                }
                case 9 -> {
                    if(Time.timeSinceMillis(phaseStart[0]) < 1500) return;
                    screenshot("hintpicker");
                    Core.scene.getDialog().hide();
                    game.client.say("!hint " + hinted[0]);
                    phaseStart[0] = Time.millis();
                    phase[0] = 10;
                }
                case 10 -> {
                    boolean answered = false;
                    for(int i = logSize[0]; i < game.log.size; i++) if(game.log.get(i).contains(hinted[0])) answered = true;
                    if(answered){
                        report.append("hint for ").append(hinted[0]).append(": ").append(game.log.peek()).append('\n');
                        phaseStart[0] = Time.millis();
                        phase[0] = 11;
                    }else if(Time.timeSinceMillis(phaseStart[0]) > 15000){
                        expect(failures, false, "hint for an item answered");
                        phase[0] = 99;
                    }
                }
                case 11 -> {
                    if(Time.timeSinceMillis(phaseStart[0]) < 1500) return;
                    screenshot("dialog");
                    ArchipelagoMod.dialog.hide();
                    phase[0] = 99;
                }
                case 99 -> {
                    phase[0] = -1;
                    if(Boolean.getBoolean("archipelago.selftest.leave")){
                        game.leaveApMode();
                        expect(failures, !game.apMode() && !game.tree.active(), "left Archipelago mode");
                        for(ApTree t : game.tree.all){
                            expect(failures, t.planet.techTree == t.vanillaRoot, t.planet.name + " vanilla tree restored");
                            expect(failures, TechTree.all.contains(t.vanillaRoot, true) && !TechTree.all.contains(t.root, true), t.planet.name + " vanilla nodes back");
                        }
                        expect(failures, SectorPresets.frozenForest.techNode.objectives.size > 1 && SectorPresets.aegis.techNode.objectives.size > 1, "sector objectives restored");
                        //this data folder was fresh, so the backup had nothing unlocked
                        expect(failures, Blocks.junction.locked() && Blocks.conveyor.locked() && Blocks.ductRouter.locked() && Blocks.duct.locked(), "vanilla unlocks restored");
                        report.append("left Archipelago mode\n");
                    }
                    report.append(failures.isEmpty() ? "SELFTEST PASS\n" : "SELFTEST FAIL\n");
                    for(String f : failures) report.append("failed: ").append(f).append('\n');
                    for(String line : game.log) report.append("log: ").append(Strings.stripColors(line)).append('\n');
                    new Fi(out).writeString(report.toString());
                    game.disconnect();
                    Core.app.exit();
                }
            }
        }), 0.5f, 0.5f);
    }

    static mindustry.core.ContentLoader Vars(){
        return mindustry.Vars.content;
    }

    static SectorPreset firstSector(ApGame game){
        return game.campaign().contains("serpulo") ? SectorPresets.groundZero : SectorPresets.onset;
    }

    static void expect(Seq<String> failures, boolean ok, String what){
        if(!ok) failures.add(what);
    }

    /** Saves the next frame to <archipelago.selftest.screenshot>-name.png, if that property is set. */
    static void screenshot(String name){
        String base = System.getProperty("archipelago.selftest.screenshot");
        if(base == null) return;
        boolean[] taken = {false};
        Events.run(mindustry.game.EventType.Trigger.uiDrawEnd, () -> {
            if(taken[0]) return;
            taken[0] = true;
            var pix = ScreenUtils.getFrameBufferPixmap(0, 0, Core.graphics.getWidth(), Core.graphics.getHeight(), true);
            arc.graphics.PixmapIO.writePng(new Fi(base + "-" + name + ".png"), pix);
            pix.dispose();
        });
    }
}
