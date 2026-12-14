import arc.*;
import arc.files.*;
import arc.struct.*;
import mindustry.*;
import mindustry.content.*;
import mindustry.content.TechTree.*;
import mindustry.core.*;
import mindustry.ctype.*;
import mindustry.game.*;
import mindustry.game.Objectives.*;
import mindustry.io.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.environment.*;
import mindustry.world.blocks.heat.*;
import mindustry.world.blocks.power.*;
import mindustry.world.blocks.production.*;
import mindustry.world.consumers.*;
import mindustry.world.meta.*;

import java.io.*;
import java.nio.file.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

/**
 * Headless extractor for the data the Archipelago world and mod are generated from.
 * Loads the game's own content from desktop.jar, then writes as JSON:
 * - the Serpulo tech tree (research costs, objectives, build costs, power use) and the resources on every Serpulo
 *   sector map;
 * - the same for Erekir, plus what its production blocks consume and make, and per-map features (floor and wall
 *   ores, liquids, floor and wall attributes such as steam vents), since Erekir logic is derived from them.
 *
 * Usage: java -cp desktop.jar:. DumpGameData path/to/desktop.jar output.json
 */
public class DumpGameData{
    static final StringBuilder out = new StringBuilder();

    public static void main(String[] args) throws Exception{
        Path jar = Paths.get(args[0]);
        Path work = Files.createTempDirectory("mindustry-dump");

        Vars.headless = true;
        Core.settings = new Settings();
        Core.settings.setDataDirectory(new Fi(work.toFile()));
        Core.app = (Application)java.lang.reflect.Proxy.newProxyInstance(DumpGameData.class.getClassLoader(), new Class[]{Application.class},
            (proxy, method, a) -> {
                if(method.getName().equals("getListeners")) return new Seq<>();
                if(method.getReturnType() == boolean.class) return false;
                if(method.getReturnType() == int.class) return 0;
                if(method.getReturnType() == long.class) return 0L;
                return null;
            });

        Vars.content = new ContentLoader();
        Vars.content.createBaseContent();
        Vars.content.init();

        Vars.state = new GameState();
        Vars.world = new World();
        Vars.logic = new Logic();
        mindustry.gen.Groups.init();
        Vars.customMapDirectory = new Fi(work.toFile()).child("maps");
        Vars.maps = new mindustry.maps.Maps();
        Vars.net = new mindustry.net.Net(null);

        String build = "unknown";
        try(ZipFile zip = new ZipFile(jar.toFile())){
            ZipEntry ver = zip.getEntry("version.properties");
            if(ver != null){
                Properties p = new Properties();
                try(InputStream in = zip.getInputStream(ver)){ p.load(in); }
                build = p.getProperty("build", "unknown");
            }
        }

        out.append("{\"game_build\":").append(q(build)).append(",\n\"nodes\":");
        int count = dumpTree(Planets.serpulo.techTree);
        out.append(",\n\"sector_resources\":{\n");

        boolean first = true;
        try(ZipFile zip = new ZipFile(jar.toFile())){
            for(SectorPreset preset : Vars.content.sectors()){
                if(preset.planet != Planets.serpulo) continue;
                ZipEntry entry = zip.getEntry("maps/serpulo/" + preset.name + ".msav");
                if(entry == null) entry = zip.getEntry("maps/" + preset.name + ".msav");
                if(entry == null){
                    //procedurally generated presets (sector-serpulo-N) have no map file
                    if(preset.techNode != null) System.err.println("No map file for sector " + preset.name);
                    continue;
                }
                Path mapFile = work.resolve(preset.name + ".msav");
                try(InputStream in = zip.getInputStream(entry)){ Files.copy(in, mapFile, StandardCopyOption.REPLACE_EXISTING); }

                Set<String> found = scanMap(new Fi(mapFile.toFile()));
                if(found == null){
                    System.err.println("Failed to read map for sector " + preset.name);
                    continue;
                }
                out.append(first ? "" : ",\n").append(q(preset.name)).append(":[");
                first = false;
                int k = 0;
                for(String r : found) out.append(k++ > 0 ? "," : "").append(q(r));
                out.append(']');
            }
        }
        out.append("\n},\n\"erekir\":{\"nodes\":");
        count += dumpTree(Planets.erekir.techTree);
        dumpErekir(jar, work);
        out.append("},\n\"map_objectives\":{\n");
        dumpMapObjectives(jar, work);
        out.append("\n}}\n");

        Files.writeString(Paths.get(args[1]), out.toString());
        System.err.println("Wrote " + count + " tech nodes for build " + build);
        System.exit(0);
    }

    static int dumpTree(TechNode root){
        List<TechNode> nodes = new ArrayList<>();
        root.each(nodes::add);
        out.append("[\n");
        for(int i = 0; i < nodes.size(); i++){
            TechNode n = nodes.get(i);
            UnlockableContent c = n.content;
            out.append("{\"name\":").append(q(c.name))
                .append(",\"type\":").append(q(c.getContentType().name()))
                .append(",\"always_unlocked\":").append(c.alwaysUnlocked)
                .append(",\"parent\":").append(n.parent == null ? "null" : q(n.parent.content.name))
                .append(",\"research\":").append(stacks(n.requirements))
                .append(",\"objectives\":[");
            for(int j = 0; j < n.objectives.size; j++){
                if(j > 0) out.append(',');
                var o = n.objectives.get(j);
                if(o instanceof Research r){
                    out.append("[\"research\",").append(q(r.content.name)).append(',').append(q(r.content.getContentType().name())).append(']');
                }else if(o instanceof Produce p){
                    out.append("[\"produce\",").append(q(p.content.name)).append(',').append(q(p.content.getContentType().name())).append(']');
                }else if(o instanceof SectorComplete sc){
                    out.append("[\"capture\",").append(q(sc.preset.name)).append(']');
                }else if(o instanceof OnSector os){
                    out.append("[\"on_sector\",").append(q(os.preset.name)).append(']');
                }else if(o instanceof OnPlanet op){
                    out.append("[\"on_planet\",").append(q(op.planet.name)).append(']');
                }else{
                    throw new IllegalStateException("Unknown objective type on " + c.name + ": " + o.getClass().getName());
                }
            }
            out.append(']');
            if(c instanceof Block b){
                out.append(",\"build\":").append(stacks(b.requirements))
                    .append(",\"consumes_power\":").append(b.consPower != null);
            }
            if(c instanceof SectorPreset p){
                out.append(",\"capture_wave\":").append(p.captureWave)
                    .append(",\"difficulty\":").append(p.difficulty);
            }
            out.append(i == nodes.size() - 1 ? "}\n" : "},\n");
        }
        out.append("]");
        return nodes.size();
    }

    /** Erekir production facts and per-map features. Appends to the open "erekir" object. */
    static void dumpErekir(Path jar, Path work) throws IOException{
        out.append(",\n\"hardness\":{");
        boolean first = true;
        for(Item item : Vars.content.items()){
            out.append(first ? "" : ",").append(q(item.name)).append(':').append(item.hardness);
            first = false;
        }
        out.append("},\n\"blocks\":{\n");
        List<TechNode> nodes = new ArrayList<>();
        Planets.erekir.techTree.each(nodes::add);
        first = true;
        for(TechNode n : nodes){
            if(!(n.content instanceof Block b)) continue;
            StringBuilder f = new StringBuilder();
            if(b instanceof BeamDrill d){
                f.append("\"kind\":\"wall_drill\",\"tier\":").append(d.tier).append(",\"blocked\":").append(items(d.blockedItems, d.blockedItem));
            }else if(b instanceof Drill d){
                f.append("\"kind\":\"floor_drill\",\"tier\":").append(d.tier).append(",\"blocked\":").append(items(d.blockedItems, d.blockedItem));
            }else if(b instanceof WallCrafter w){
                f.append("\"kind\":\"wall_crafter\",\"output\":").append(q(w.output.name)).append(",\"attribute\":").append(q(w.attribute.name));
            }else if(b instanceof SolidPump sp){
                f.append("\"kind\":\"solid_pump\",\"output\":").append(q(sp.result.name)).append(",\"attribute\":").append(sp.attribute == null ? "null" : q(sp.attribute.name));
            }else if(b instanceof Pump){
                f.append("\"kind\":\"pump\"");
            }else if(b instanceof ThermalGenerator t){
                f.append("\"kind\":\"thermal\",\"attribute\":").append(q(t.attribute.name))
                    .append(",\"outputs\":[").append(t.outputLiquid == null ? "" : q(t.outputLiquid.liquid.name)).append(']');
            }else if(b instanceof GenericCrafter g){
                f.append("\"kind\":").append(q(b instanceof HeatProducer ? "heat_producer" : "crafter"));
                f.append(",\"outputs\":[");
                int k = 0;
                if(g.outputItems != null) for(ItemStack st : g.outputItems) f.append(k++ > 0 ? "," : "").append(q(st.item.name));
                if(g.outputLiquids != null) for(LiquidStack st : g.outputLiquids) f.append(k++ > 0 ? "," : "").append(q(st.liquid.name));
                f.append(']');
                if(b instanceof HeatCrafter h) f.append(",\"heat\":").append(h.heatRequirement);
                if(b instanceof AttributeCrafter a) f.append(",\"attribute\":").append(q(a.attribute.name)).append(",\"base_efficiency\":").append(a.baseEfficiency);
            }else if(b instanceof PowerGenerator pg){
                f.append("\"kind\":\"generator\",\"outputs\":[");
                if(pg instanceof ConsumeGenerator cg && cg.outputLiquid != null) f.append(q(cg.outputLiquid.liquid.name));
                f.append("],\"heat\":").append(pg instanceof VariableReactor ? 1 : 0);
            }else if(b instanceof PowerNode || b instanceof BeamNode){
                f.append("\"kind\":\"power_node\"");
            }else{
                continue;
            }
            //required inputs: items, liquids, power (boosters and optional consumers are skipped)
            Set<String> in = new TreeSet<>();
            List<String> anyOf = new ArrayList<>();
            for(Consume cons : b.consumers){
                if(cons.optional || cons.booster) continue;
                if(cons instanceof ConsumeItems ci) for(ItemStack st : ci.items) in.add(st.item.name);
                else if(cons instanceof ConsumeLiquid cl) in.add(cl.liquid.name);
                else if(cons instanceof ConsumeLiquids cl) for(LiquidStack st : cl.liquids) in.add(st.liquid.name);
                else if(cons instanceof ConsumeItemFilter cf){
                    for(Item item : Vars.content.items()) if(cf.filter.get(item) && item.isOnPlanet(Planets.erekir)) anyOf.add(item.name);
                }else if(cons instanceof ConsumeLiquidFilter cf){
                    for(Liquid liquid : Vars.content.liquids()) if(cf.filter.get(liquid) && liquid.isOnPlanet(Planets.erekir)) anyOf.add(liquid.name);
                }
            }
            f.append(",\"inputs\":[");
            int k = 0;
            for(String i : in) f.append(k++ > 0 ? "," : "").append(q(i));
            f.append("],\"any_input\":[");
            k = 0;
            for(String i : anyOf) f.append(k++ > 0 ? "," : "").append(q(i));
            f.append("],\"power\":").append(b.consPower != null && !b.consPower.buffered);
            out.append(first ? "" : ",\n").append(q(b.name)).append(":{").append(f).append('}');
            first = false;
        }
        out.append("\n},\n\"sector_loadouts\":{\n");
        //the resources a sector must hold to launch to each preset (PlanetGenerator.findLaunchCandidate)
        first = true;
        try(ZipFile zip = new ZipFile(jar.toFile())){
            for(SectorPreset preset : Vars.content.sectors()){
                if(preset.planet != Planets.erekir || preset.techNode == null) continue;
                ZipEntry entry = zip.getEntry("maps/erekir/" + preset.name + ".msav");
                if(entry == null) entry = zip.getEntry("maps/" + preset.name + ".msav");
                if(entry == null) throw new IllegalStateException("No map file for sector " + preset.name);
                Path mapFile = work.resolve(preset.name + "-meta.msav");
                try(InputStream in = zip.getInputStream(entry)){ Files.copy(in, mapFile, StandardCopyOption.REPLACE_EXISTING); }
                var rules = SaveIO.getMeta(new Fi(mapFile.toFile())).rules;
                out.append(first ? "" : ",\n").append(q(preset.name)).append(":[");
                first = false;
                int k = 0;
                for(ItemStack stack : rules.loadout){
                    if(!stack.item.isOnPlanet(Planets.erekir)) continue;
                    out.append(k++ > 0 ? "," : "").append('[').append(q(stack.item.name)).append(',').append(stack.amount).append(']');
                }
                out.append(']');
            }
        }
        out.append("\n},\n\"sector_features\":{\n");
        first = true;
        try(ZipFile zip = new ZipFile(jar.toFile())){
            for(SectorPreset preset : Vars.content.sectors()){
                if(preset.planet != Planets.erekir) continue;
                ZipEntry entry = zip.getEntry("maps/erekir/" + preset.name + ".msav");
                if(entry == null) entry = zip.getEntry("maps/" + preset.name + ".msav");
                if(entry == null){
                    if(preset.techNode != null) throw new IllegalStateException("No map file for sector " + preset.name);
                    continue;
                }
                Path mapFile = work.resolve(preset.name + ".msav");
                try(InputStream in = zip.getInputStream(entry)){ Files.copy(in, mapFile, StandardCopyOption.REPLACE_EXISTING); }
                Tile[] tiles = loadTiles(new Fi(mapFile.toFile()));
                if(tiles == null) throw new IllegalStateException("Failed to read map for sector " + preset.name);
                Set<String> found = new TreeSet<>();
                for(Tile tile : tiles){
                    if(tile == null) continue;
                    boolean open = tile.block() == Blocks.air;
                    if(open && tile.floor().itemDrop != null) found.add("floor:" + tile.floor().itemDrop.name);
                    if(open && tile.overlay().itemDrop != null) found.add("floor:" + tile.overlay().itemDrop.name);
                    if(tile.wallDrop() != null) found.add("wall:" + tile.wallDrop().name);
                    if(tile.floor().liquidDrop != null) found.add("liquid:" + tile.floor().liquidDrop.name);
                    for(Attribute a : Attribute.all){
                        if(open && tile.floor().attributes.get(a) > 0) found.add("floor_attr:" + a.name);
                        if(!open && tile.block().attributes.get(a) > 0) found.add("wall_attr:" + a.name);
                    }
                }
                out.append(first ? "" : ",\n").append(q(preset.name)).append(":[");
                first = false;
                int k = 0;
                for(String r : found) out.append(k++ > 0 ? "," : "").append(q(r));
                out.append(']');
            }
        }
        out.append("\n}");
    }

    /**
     * The visible content objectives of every preset map in a tech tree (tutorial steps such as "build 6 copper walls"
     * on Ground Zero, which hold back the waves until done). Hidden objectives are optional alternatives (Frontier's
     * secret units) and are left out. Format: sector -> [[kind, content], ...] with kind build, unit, research or item.
     */
    static void dumpMapObjectives(Path jar, Path work) throws IOException{
        boolean first = true;
        try(ZipFile zip = new ZipFile(jar.toFile())){
            for(SectorPreset preset : Vars.content.sectors()){
                if(preset.techNode == null || (preset.planet != Planets.serpulo && preset.planet != Planets.erekir)) continue;
                ZipEntry entry = zip.getEntry("maps/" + preset.planet.name + "/" + preset.name + ".msav");
                if(entry == null) entry = zip.getEntry("maps/" + preset.name + ".msav");
                if(entry == null) throw new IllegalStateException("No map file for sector " + preset.name);
                Path mapFile = work.resolve(preset.name + "-objectives.msav");
                try(InputStream in = zip.getInputStream(entry)){ Files.copy(in, mapFile, StandardCopyOption.REPLACE_EXISTING); }
                var rules = SaveIO.getMeta(new Fi(mapFile.toFile())).rules;
                Set<String> found = new LinkedHashSet<>();
                for(var o : rules.objectives.all){
                    if(o.hidden) continue;
                    if(o instanceof MapObjectives.BuildCountObjective b) found.add("[\"build\"," + q(b.block.name) + "]");
                    else if(o instanceof MapObjectives.UnitCountObjective u) found.add("[\"unit\"," + q(u.unit.name) + "]");
                    else if(o instanceof MapObjectives.ResearchObjective r) found.add("[\"research\"," + q(r.content.name) + "]");
                    else if(o instanceof MapObjectives.ProduceObjective p) found.add("[\"research\"," + q(p.content.name) + "]");
                    else if(o instanceof MapObjectives.ItemObjective i) found.add("[\"item\"," + q(i.item.name) + "]");
                    else if(o instanceof MapObjectives.CoreItemObjective i) found.add("[\"item\"," + q(i.item.name) + "]");
                }
                out.append(first ? "" : ",\n").append(q(preset.name)).append(":[").append(String.join(",", found)).append(']');
                first = false;
            }
        }
    }

    static String items(Seq<Item> list, Item single){
        Set<String> names = new TreeSet<>();
        if(list != null) for(Item i : list) names.add(i.name);
        if(single != null) names.add(single.name);
        StringBuilder s = new StringBuilder("[");
        int k = 0;
        for(String n : names) s.append(k++ > 0 ? "," : "").append(q(n));
        return s.append(']').toString();
    }

    /** Same resource rules as World#loadSector: floor/ore drops on open tiles, wall drops, floor liquids. */
    static Set<String> scanMap(Fi file){
        Tile[] tiles = loadTiles(file);
        if(tiles == null) return null;
        Set<String> found = new TreeSet<>();
        for(Tile tile : tiles){
            if(tile == null) continue;
            if(tile.floor().itemDrop != null && tile.block() == Blocks.air) found.add(tile.floor().itemDrop.name);
            if(tile.overlay().itemDrop != null && tile.block() == Blocks.air) found.add(tile.overlay().itemDrop.name);
            if(tile.wallDrop() != null) found.add(tile.wallDrop().name);
            if(tile.floor().liquidDrop != null) found.add(tile.floor().liquidDrop.name);
        }
        return found;
    }

    static Tile[] loadTiles(Fi file){
        Tile[][] result = new Tile[1][];
        int[] dims = new int[2];
        try{
            SaveIO.load(file, new WorldContext(){
                Tile[] tiles;
                public Tile tile(int index){ return tiles[index]; }
                public void resize(int width, int height){ tiles = new Tile[width * height]; dims[0] = width; dims[1] = height; }
                public Tile create(int x, int y, int floorID, int overlayID, int wallID){
                    Tile t = new Tile(x, y, floorID, overlayID, wallID);
                    tiles[y * dims[0] + x] = t;
                    return t;
                }
                public boolean isGenerating(){ return false; }
                public void begin(){}
                public void end(){ result[0] = tiles; }
            });
        }catch(Throwable t){
            //entity/marker regions need a running game; the tile data has been read by then
            if(result[0] == null){
                t.printStackTrace();
                return null;
            }
        }
        return result[0];
    }

    static String stacks(ItemStack[] stacks){
        StringBuilder s = new StringBuilder("[");
        for(int i = 0; i < stacks.length; i++){
            if(i > 0) s.append(',');
            s.append('[').append(q(stacks[i].item.name)).append(',').append(stacks[i].amount).append(']');
        }
        return s.append(']').toString();
    }

    static String q(String s){
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
