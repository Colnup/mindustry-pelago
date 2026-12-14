package archipelago.game;

import arc.*;
import arc.struct.*;
import arc.util.*;
import arc.util.serialization.*;
import mindustry.*;
import mindustry.content.*;
import mindustry.ctype.*;
import mindustry.game.EventType.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.distribution.*;
import mindustry.world.blocks.payloads.*;
import mindustry.world.blocks.production.*;
import mindustry.world.blocks.storage.*;
import mindustry.world.blocks.units.*;

import java.lang.reflect.*;
import java.util.*;

/**
 * Game changes made by the multiworld's options while Archipelago mode is on: no invasions, faster production, unit
 * production and conveyors, the Erekir fabricator gate, and cores that keep every resource (resources goal).
 * Every changed value is remembered and put back when the option is off or Archipelago mode ends.
 */
public class Tweaks{
    private static final String keyInvasionBackup = "archipelago-invasion-backup";

    private final ApGame game;
    /** Original value of every changed field: object -> field name -> value. */
    private final IdentityHashMap<Object, HashMap<String, Number>> originals = new IdentityHashMap<>();
    /** Erekir fabricators and the units that make them useful: the block stays locked until one of them arrives. */
    private final ObjectMap<Block, Seq<UnitType>> fabricatorUnits = new ObjectMap<>();

    public Tweaks(ApGame game){
        this.game = game;
        gate(Blocks.tankFabricator, UnitTypes.stell);
        gate(Blocks.mechFabricator, UnitTypes.merui);
        gate(Blocks.shipFabricator, UnitTypes.elude);
        gate(Blocks.tankRefabricator, UnitTypes.locus);
        gate(Blocks.mechRefabricator, UnitTypes.cleroi);
        gate(Blocks.shipRefabricator, UnitTypes.avert);
        gate(Blocks.primeRefabricator, UnitTypes.precept, UnitTypes.anthicus, UnitTypes.obviate);
        gate(Blocks.tankAssembler, UnitTypes.vanquish);
        gate(Blocks.mechAssembler, UnitTypes.tecta);
        gate(Blocks.shipAssembler, UnitTypes.quell);
        gate(Blocks.basicAssemblerModule, UnitTypes.conquer, UnitTypes.collaris, UnitTypes.disrupt);

        Events.on(WorldLoadEvent.class, e -> apply());
        Events.on(UnlockEvent.class, e -> {
            if(e.content instanceof UnitType) refreshGates();
        });
    }

    private void gate(Block block, UnitType... units){
        fabricatorUnits.put(block, Seq.with(units));
    }

    /** Apply the current options (or undo them outside Archipelago mode). */
    public void apply(){
        boolean serpulo = game.apMode() && game.campaign().contains("serpulo");
        boolean erekir = game.apMode() && game.campaign().contains("erekir");
        applyInvasions();
        applyFasterProduction(serpulo && game.option("faster_production"), erekir && game.option("faster_production"));
        applyFasterUnits(serpulo && game.option("faster_unit_production"), erekir && game.option("faster_unit_production"));
        applyFasterConveyor(serpulo && game.option("faster_conveyor"), erekir && game.option("faster_conveyor"));
        boolean keepAll = game.apMode() && game.goalType().equals("resources");
        for(Block block : Vars.content.blocks()){
            if(block instanceof CoreBlock core) set(core, "incinerateNonBuildable", keepAll ? 0 : null);
        }
        refreshGates();
    }

    // region invasions

    private void applyInvasions(){
        boolean disable = game.option("disable_invasions");
        Jval backup = Jval.read(Core.settings.getString(keyInvasionBackup, "{}"));
        for(Planet planet : Vars.content.planets()){
            if(planet.campaignRules == null) continue;
            boolean controlled = disable && game.campaign().contains(planet.name);
            if(controlled){
                if(backup.get(planet.name) == null) backup.put(planet.name, planet.campaignRules.sectorInvasion);
                planet.campaignRules.sectorInvasion = false;
            }else if(backup.get(planet.name) != null){
                planet.campaignRules.sectorInvasion = backup.getBool(planet.name, true);
                backup.remove(planet.name);
            }
        }
        if(backup.asObject().isEmpty()) Core.settings.remove(keyInvasionBackup);
        else Core.settings.put(keyInvasionBackup, backup.toString(Jval.Jformat.plain));
    }

    // endregion
    // region faster production, units and conveyors

    private void applyFasterProduction(boolean serpulo, boolean erekir){
        for(Block block : Seq.with(Blocks.graphitePress, Blocks.multiPress, Blocks.siliconSmelter, Blocks.siliconCrucible,
            Blocks.kiln, Blocks.plastaniumCompressor, Blocks.phaseWeaver, Blocks.surgeSmelter, Blocks.cryofluidMixer,
            Blocks.pyratiteMixer, Blocks.blastMixer, Blocks.melter, Blocks.sporePress, Blocks.pulverizer,
            Blocks.coalCentrifuge, Blocks.cultivator, Blocks.separator, Blocks.disassembler, Blocks.mechanicalPump,
            Blocks.rotaryPump, Blocks.impulsePump, Blocks.waterExtractor, Blocks.oilExtractor, Blocks.mechanicalDrill,
            Blocks.pneumaticDrill, Blocks.laserDrill, Blocks.blastDrill)){
            faster(block, serpulo);
        }
        for(Block block : Seq.with(Blocks.siliconArcFurnace, Blocks.electrolyzer, Blocks.atmosphericConcentrator,
            Blocks.oxidationChamber, Blocks.carbideCrucible, Blocks.surgeCrucible, Blocks.cyanogenSynthesizer,
            Blocks.phaseSynthesizer, Blocks.cliffCrusher, Blocks.plasmaBore, Blocks.largePlasmaBore, Blocks.impactDrill,
            Blocks.eruptionDrill, Blocks.reinforcedPump)){
            faster(block, erekir);
        }
    }

    /** Twice the output of a factory, or twice the speed of a drill or pump. */
    private void faster(Block block, boolean on){
        Float factor = on ? 2f : null;
        Float divide = on ? 0.5f : null;
        if(block instanceof GenericCrafter crafter){
            if(crafter.outputItems != null) for(ItemStack stack : crafter.outputItems) set(stack, "amount", factor);
            if(crafter.outputLiquids != null) for(LiquidStack stack : crafter.outputLiquids) set(stack, "amount", factor);
        }else if(block instanceof Separator separator){
            for(ItemStack stack : separator.results) set(stack, "amount", factor);
        }else if(block instanceof Pump){
            set(block, "pumpAmount", factor);
        }else if(block instanceof Drill || block instanceof BeamDrill || block instanceof WallCrafter){
            set(block, "drillTime", divide);
        }
    }

    private void applyFasterUnits(boolean serpulo, boolean erekir){
        for(Block block : Seq.with(Blocks.groundFactory, Blocks.airFactory, Blocks.navalFactory, Blocks.additiveReconstructor,
            Blocks.multiplicativeReconstructor, Blocks.exponentialReconstructor, Blocks.tetrativeReconstructor)){
            fasterUnits(block, serpulo);
        }
        for(Block block : Seq.with(Blocks.tankFabricator, Blocks.shipFabricator, Blocks.mechFabricator, Blocks.tankRefabricator,
            Blocks.mechRefabricator, Blocks.shipRefabricator, Blocks.primeRefabricator, Blocks.tankAssembler,
            Blocks.shipAssembler, Blocks.mechAssembler)){
            fasterUnits(block, erekir);
        }
    }

    private void fasterUnits(Block block, boolean on){
        Float half = on ? 0.5f : null;
        if(block instanceof UnitFactory factory){
            for(UnitFactory.UnitPlan plan : factory.plans) set(plan, "time", half);
        }else if(block instanceof Reconstructor){
            set(block, "constructTime", half);
        }else if(block instanceof UnitAssembler assembler){
            for(UnitAssembler.AssemblerUnitPlan plan : assembler.plans) set(plan, "time", half);
        }
    }

    private void applyFasterConveyor(boolean serpulo, boolean erekir){
        Float twice = serpulo ? 2f : null, half = serpulo ? 0.5f : null;
        for(Block block : Seq.with(Blocks.conveyor, Blocks.titaniumConveyor, Blocks.armoredConveyor)){
            set(block, "speed", twice);
            set(block, "displayedSpeed", twice);
        }
        set(Blocks.plastaniumConveyor, "speed", twice);
        set(Blocks.plastaniumConveyor, "baseEfficiency", twice);
        set(Blocks.phaseConveyor, "transportTime", half);
        set(Blocks.itemBridge, "transportTime", half);
        set(Blocks.itemBridge, "speed", half);
        set(Blocks.itemBridge, "bufferCapacity", twice);
        set(Blocks.junction, "speed", half);
        set(Blocks.massDriver, "reload", half);
        set(Blocks.unloader, "speed", half);

        twice = erekir ? 2f : null;
        half = erekir ? 0.5f : null;
        for(Block block : Seq.with(Blocks.duct, Blocks.armoredDuct, Blocks.ductRouter, Blocks.overflowDuct, Blocks.underflowDuct,
            Blocks.ductBridge, Blocks.ductUnloader)){
            set(block, "speed", half);
        }
        set(Blocks.surgeConveyor, "speed", twice);
        set(Blocks.surgeConveyor, "baseEfficiency", twice);
        set(Blocks.surgeRouter, "baseEfficiency", twice);
        for(Block block : Seq.with(Blocks.payloadMassDriver, Blocks.largePayloadMassDriver)){
            set(block, "reload", half);
            set(block, "chargeTime", half);
        }
    }

    // endregion
    // region fabricator gate

    /**
     * On Erekir a fabricator, refabricator or assembler only counts as unlocked once one of the units it makes has
     * arrived too, so that every factory you can place has something to build.
     */
    public void refreshGates(){
        boolean on = game.apMode() && game.campaign().contains("erekir");
        ObjectSet<UnlockableContent> owned = on ? game.ownedContent() : null;
        for(var entry : fabricatorUnits){
            Block block = entry.key;
            if(!on || !owned.contains(block)) continue;
            boolean usable = entry.value.contains(u -> !u.locked());
            if(usable && block.locked()) block.unlock();
            else if(!usable && block.unlocked()) block.clearUnlock();
        }
    }

    /** Units one of which must arrive before this block unlocks, or null. */
    public Seq<UnitType> gateUnits(Block block){
        return game.apMode() && game.campaign().contains("erekir") ? fabricatorUnits.get(block) : null;
    }

    // endregion
    // region field changes

    /**
     * Set a numeric field to its original value times factor; factor null puts the original back. For boolean
     * fields, factor 0 sets false and null restores.
     */
    private void set(Object target, String name, Number factor){
        Field field = field(target.getClass(), name);
        if(field == null){
            Log.warn("[Archipelago] No field @ on @", name, target);
            return;
        }
        try{
            HashMap<String, Number> saved = originals.get(target);
            if(factor == null){
                if(saved == null || !saved.containsKey(name)) return;
                write(target, field, saved.remove(name), 1f);
                if(saved.isEmpty()) originals.remove(target);
                return;
            }
            if(saved == null) originals.put(target, saved = new HashMap<>());
            if(!saved.containsKey(name)) saved.put(name, read(target, field));
            write(target, field, saved.get(name), factor.floatValue());
        }catch(IllegalAccessException e){
            Log.err(e);
        }
    }

    private static Field field(Class<?> type, String name){
        for(Class<?> c = type; c != null; c = c.getSuperclass()){
            try{
                Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            }catch(NoSuchFieldException ignored){
            }
        }
        return null;
    }

    private static Number read(Object target, Field field) throws IllegalAccessException{
        Class<?> type = field.getType();
        if(type == boolean.class) return field.getBoolean(target) ? 1 : 0;
        if(type == int.class) return field.getInt(target);
        return field.getFloat(target);
    }

    private static void write(Object target, Field field, Number original, float factor) throws IllegalAccessException{
        Class<?> type = field.getType();
        if(type == boolean.class) field.setBoolean(target, original.intValue() != 0 && factor != 0f);
        else if(type == int.class) field.setInt(target, Math.max(1, Math.round(original.intValue() * factor)));
        else field.setFloat(target, original.floatValue() * factor);
    }

    // endregion
}
