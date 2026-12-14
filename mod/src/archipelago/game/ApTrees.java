package archipelago.game;

import arc.struct.*;
import mindustry.content.*;
import mindustry.content.TechTree.*;
import mindustry.type.*;

/** The Archipelago trees of every supported planet; only the planets of the current multiworld are active. */
public class ApTrees{
    public final ApTree serpulo, erekir;
    public final Seq<ApTree> all;
    /** Every check of every planet, and every node, active or not. */
    public final Seq<CheckContent> checks = new Seq<>();
    public final Seq<TechNode> nodes = new Seq<>();
    public final LongMap<CheckContent> checkByLocation = new LongMap<>();

    /** Must run during content loading. */
    public ApTrees(GameData data){
        serpulo = new ApTree(data, Planets.serpulo);
        erekir = new ApTree(data, Planets.erekir);
        all = Seq.with(serpulo, erekir);
        for(ApTree tree : all){
            checks.addAll(tree.checks);
            nodes.addAll(tree.nodes);
            for(var entry : tree.checkByLocation) checkByLocation.put(entry.key, entry.value);
        }
    }

    public ApTree get(String planet){
        return all.find(t -> t.planet.name.equals(planet));
    }

    public ApTree get(Planet planet){
        return all.find(t -> t.planet == planet);
    }

    public boolean active(){
        return all.contains(ApTree::active);
    }

    /** Activate exactly the trees of these planets. */
    public void activate(Seq<String> planets){
        for(ApTree tree : all){
            if(planets.contains(tree.planet.name)) tree.activate();
            else tree.deactivate();
        }
    }

    public void deactivate(){
        for(ApTree tree : all) tree.deactivate();
    }

    /** Checks of the active trees. */
    public Seq<CheckContent> activeChecks(){
        Seq<CheckContent> out = new Seq<>();
        for(ApTree tree : all) if(tree.active()) out.addAll(tree.checks);
        return out;
    }

    public void setSectorChecks(boolean on){
        for(ApTree tree : all) tree.setSectorChecks(on);
    }

    public void setCostPercent(float percent){
        for(ApTree tree : all) tree.setCostPercent(percent);
    }

    public void refreshIcons(){
        for(ApTree tree : all) tree.refreshIcons();
    }
}
