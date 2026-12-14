package archipelago.game;

import arc.*;
import arc.struct.*;
import arc.util.*;
import mindustry.*;
import mindustry.content.*;
import mindustry.content.TechTree.*;
import mindustry.ctype.*;
import mindustry.game.Objectives.*;
import mindustry.type.*;

/**
 * Builds the Archipelago research tree of one planet: a copy of its tree in which every node is a
 * {@link CheckContent} with the original's research cost and objectives. Also swaps it with the
 * vanilla tree when Archipelago mode is turned on or off.
 */
public class ApTree{
    public final GameData data;
    public final Planet planet;
    public final TechNode vanillaRoot;
    public final Seq<TechNode> vanillaNodes = new Seq<>();
    public TechNode root;
    public final Seq<TechNode> nodes = new Seq<>();
    public final Seq<CheckContent> checks = new Seq<>();
    public final LongMap<CheckContent> checkByLocation = new LongMap<>();
    /** Vanilla research cost of each check node, before the cost percentage is applied. */
    private final ObjectMap<TechNode, ItemStack[]> baseCosts = new ObjectMap<>();
    /** AP-controlled sector presets and their vanilla objectives. */
    private final ObjectMap<SectorPreset, Seq<Objective>> presetObjectives = new ObjectMap<>();
    /** The "capture this sector" objective of each sector check. */
    private final ObjectMap<TechNode, Objective> captureObjectives = new ObjectMap<>();
    private boolean active, sectorChecks = true;

    /** Must run during content loading. Throws if the game's tree does not match the data file. */
    public ApTree(GameData data, Planet planet){
        this.data = data;
        this.planet = planet;
        Seq<GameData.Node> expectedNodes = data.nodes(planet.name);
        String title = Strings.capitalize(planet.name);
        vanillaRoot = planet.techTree;
        if(vanillaRoot == null) throw new IllegalStateException(title + " has no tech tree");
        vanillaRoot.each(vanillaNodes::add);

        //the data file lists the tree in the same depth-first order
        if(vanillaNodes.size != expectedNodes.size){
            throw new IllegalStateException(title + " tech tree has " + vanillaNodes.size + " nodes, the Archipelago data has " + expectedNodes.size +
                ". This mod is made for Mindustry build " + data.gameBuild + ".");
        }
        for(int i = 0; i < vanillaNodes.size; i++){
            TechNode node = vanillaNodes.get(i);
            GameData.Node expected = expectedNodes.get(i);
            String parent = node.parent == null ? null : node.parent.content.name;
            if(!node.content.name.equals(expected.name) || !java.util.Objects.equals(parent, expected.parent)){
                throw new IllegalStateException(title + " tech tree does not match the Archipelago data at " + node.content.name +
                    ". This mod is made for Mindustry build " + data.gameBuild + ".");
            }
        }

        //content names must be unique: Serpulo keeps the plain names, other planets are prefixed
        String prefix = planet == Planets.serpulo ? "check-" : "check-" + planet.name + "-";
        ObjectMap<TechNode, TechNode> copies = new ObjectMap<>();
        for(int i = 0; i < vanillaNodes.size; i++){
            TechNode original = vanillaNodes.get(i);
            GameData.Node info = expectedNodes.get(i);
            CheckContent check = new CheckContent(prefix + original.content.name, original.content, original.parent == null ? -1 : info.location);
            TechNode copy = new TechNode(original.parent == null ? null : copies.get(original.parent), check, ItemStack.copy(original.requirements));
            if(original.parent == null){
                copy.name = planet == Planets.serpulo ? "archipelago" : "archipelago-" + planet.name;
                copy.planet = planet;
                copy.icon = original.icon;
                root = copy;
            }
            copy.objectives.addAll(original.objectives);
            if(original.content instanceof SectorPreset preset){
                SectorComplete capture = new SectorComplete(preset);
                copy.objectives.add(capture);
                captureObjectives.put(copy, capture);
            }
            copies.put(original, copy);
            nodes.add(copy);
            baseCosts.put(copy, ItemStack.copy(original.requirements));
            if(check.location >= 0){
                checks.add(check);
                checkByLocation.put(check.location, check);
            }
        }

        for(GameData.Item item : data.unlockItems){
            if(item.kind.equals("sector") && planet.name.equals(item.planet)){
                SectorPreset preset = Vars.content.sector(item.content);
                if(preset == null || preset.techNode == null) throw new IllegalStateException("Unknown sector " + item.content);
                presetObjectives.put(preset, new Seq<>(preset.techNode.objectives));
            }
        }

        //TechNode registers itself globally; keep the copy hidden until Archipelago mode starts
        TechTree.all.removeAll(nodes, true);
        TechTree.roots.remove(root, true);
    }

    public boolean active(){
        return active;
    }

    /** Show the Archipelago tree in place of the planet's tree and gate sectors behind their items. */
    public void activate(){
        if(active) return;
        active = true;
        TechTree.all.removeAll(vanillaNodes, true);
        TechTree.all.addAll(nodes);
        int index = TechTree.roots.indexOf(vanillaRoot, true);
        if(index >= 0) TechTree.roots.set(index, root);
        else TechTree.roots.insert(0, root);
        planet.techTree = root;
        applySectorObjectives();
        if(Vars.ui != null && Vars.ui.research != null && Vars.ui.research.lastNode == vanillaRoot) Vars.ui.research.switchTree(root);
    }

    /** Restore the vanilla tree. */
    public void deactivate(){
        if(!active) return;
        active = false;
        TechTree.all.removeAll(nodes, true);
        TechTree.all.addAll(vanillaNodes);
        int index = TechTree.roots.indexOf(root, true);
        if(index >= 0) TechTree.roots.set(index, vanillaRoot);
        planet.techTree = vanillaRoot;
        for(var entry : presetObjectives){
            entry.key.techNode.objectives.set(entry.value);
        }
        if(Vars.ui != null && Vars.ui.research != null && Vars.ui.research.lastNode == root) Vars.ui.research.switchTree(vanillaRoot);
    }

    /** Sector presets of this planet's tree. */
    public Seq<SectorPreset> sectorPresets(){
        Seq<SectorPreset> out = new Seq<>();
        for(TechNode node : vanillaNodes) if(node.content instanceof SectorPreset preset) out.add(preset);
        return out;
    }

    /**
     * on: sectors are items and their checks need the sector captured (the default).
     * off: sectors are unlocked by researching their entry, as in the normal game.
     */
    public void setSectorChecks(boolean on){
        sectorChecks = on;
        for(var entry : captureObjectives){
            entry.key.objectives.remove(entry.value, true);
            if(on) entry.key.objectives.add(entry.value);
        }
        if(active) applySectorObjectives();
    }

    private void applySectorObjectives(){
        for(var entry : presetObjectives){
            SectorPreset preset = entry.key;
            if(sectorChecks){
                preset.techNode.objectives.clear();
                preset.techNode.objectives.add(new ArchipelagoItemObjective(preset));
            }else{
                preset.techNode.objectives.set(entry.value);
            }
        }
    }

    /** Scale every check's research cost; amounts never drop below 1 so nothing becomes free. */
    public void setCostPercent(float percent){
        for(TechNode node : nodes){
            ItemStack[] base = baseCosts.get(node);
            if(base == null || base.length == 0) continue;
            ItemStack[] scaled = new ItemStack[base.length];
            for(int i = 0; i < base.length; i++){
                scaled[i] = new ItemStack(base[i].item, Math.max(1, Math.round(base[i].amount * percent / 100f)));
            }
            node.setupRequirements(scaled);
        }
    }

    public void refreshIcons(){
        for(TechNode node : nodes) ((CheckContent)node.content).refresh();
    }

    /** Sector presets stay locked until their Archipelago item arrives; this says so in the planet view. */
    public static class ArchipelagoItemObjective implements Objective{
        public final SectorPreset preset;

        public ArchipelagoItemObjective(SectorPreset preset){
            this.preset = preset;
        }

        @Override
        public boolean complete(){
            return preset.unlocked();
        }

        @Override
        public String display(){
            return Core.bundle.format("archipelago.objective.sector", preset.localizedName);
        }
    }
}
