package archipelago.game;

import arc.*;
import arc.struct.*;
import mindustry.*;
import mindustry.content.*;
import mindustry.entities.abilities.*;
import mindustry.game.EventType.*;
import mindustry.gen.*;
import mindustry.type.*;
import arc.util.*;

import java.util.*;

/**
 * randomize_core_units_weapon: Serpulo core units (Alpha, Beta, Gamma) carry the weapons of another unit, and Erekir core
 * units (Evoke, Incite, Emanate) the ability of another unit and can be hit. The picks come from the multiworld's seed,
 * so they stay the same for the whole run; everything is put back outside Archipelago mode.
 */
public class CoreUnits{
    private static final UnitType[] serpuloCores = {UnitTypes.alpha, UnitTypes.beta, UnitTypes.gamma};
    private static final UnitType[] erekirCores = {UnitTypes.evoke, UnitTypes.incite, UnitTypes.emanate};

    private final ApGame game;
    private final ObjectMap<UnitType, Original> originals = new ObjectMap<>();
    /** What each core unit got, for the options summary. */
    public final ObjectMap<UnitType, String> picks = new ObjectMap<>();

    private static class Original{
        Seq<Weapon> weapons;
        Seq<Ability> abilities;
        boolean targetable, hittable, canAttack, targetAir, targetGround;
        float range, maxRange;
    }

    public CoreUnits(ApGame game){
        this.game = game;
        Events.on(UnitChangeEvent.class, e -> {
            //units made before the change keep their old weapons; refit the player's core unit
            if(e.unit != null && originals.containsKey(e.unit.type)) refit(e.unit);
        });
    }

    public void apply(){
        restore();
        if(!game.option("randomize_core_units_weapon")) return;
        Random random = new Random(game.slot().getLong("seed", 0));
        if(game.campaign().contains("serpulo")) randomizeWeapons(random);
        if(game.campaign().contains("erekir")) randomizeAbilities(random);
        if(Vars.player != null && Vars.player.unit() != null && originals.containsKey(Vars.player.unit().type)) refit(Vars.player.unit());
    }

    private void randomizeWeapons(Random random){
        Seq<UnitType> pool = Seq.with(UnitTypes.dagger, UnitTypes.mace, UnitTypes.fortress, UnitTypes.scepter, UnitTypes.reign,
            UnitTypes.nova, UnitTypes.pulsar, UnitTypes.quasar, UnitTypes.vela, UnitTypes.corvus, UnitTypes.crawler,
            UnitTypes.atrax, UnitTypes.spiroct, UnitTypes.arkyid, UnitTypes.flare, UnitTypes.horizon, UnitTypes.zenith,
            UnitTypes.antumbra, UnitTypes.eclipse, UnitTypes.risso, UnitTypes.minke, UnitTypes.bryde, UnitTypes.sei,
            UnitTypes.omura, UnitTypes.retusa, UnitTypes.oxynoe, UnitTypes.cyerce, UnitTypes.navanax)
            .select(u -> !u.weapons.isEmpty());
        for(UnitType core : serpuloCores){
            UnitType source = pool.remove(random.nextInt(pool.size));
            save(core);
            core.weapons = source.weapons.map(Weapon::copy);
            float range = 0f;
            for(Weapon weapon : core.weapons) range = Math.max(range, weapon.range());
            core.range = core.maxRange = Math.max(range, 1f);
            core.canAttack = true;
            core.targetAir = source.targetAir;
            core.targetGround = source.targetGround;
            picks.put(core, source.localizedName);
        }
    }

    private void randomizeAbilities(Random random){
        //one ability of each kind, from the units that have them
        ObjectMap<Class<?>, Ability> byKind = new ObjectMap<>();
        ObjectMap<Class<?>, UnitType> owner = new ObjectMap<>();
        for(UnitType type : Vars.content.units()){
            //only real units of the research trees (not missiles and other internal units)
            if(Structs.contains(erekirCores, type) || type.internal || !game.data.nodes.contains(n -> n.type.equals("unit") && n.name.equals(type.name))) continue;
            for(Ability ability : type.abilities){
                if(!byKind.containsKey(ability.getClass())){
                    byKind.put(ability.getClass(), ability);
                    owner.put(ability.getClass(), type);
                }
            }
        }
        Seq<Class<?>> kinds = byKind.keys().toSeq();
        kinds.sort(Comparator.comparing(Class::getName));
        for(UnitType core : erekirCores){
            if(kinds.isEmpty()) break;
            Class<?> kind = kinds.remove(random.nextInt(kinds.size));
            save(core);
            Ability ability = byKind.get(kind).copy();
            ability.init(core);
            core.abilities = Seq.with(ability);
            core.targetable = true;
            core.hittable = true;
            String name = ability.localized();
            if(name == null || name.startsWith("???")) name = kind.getSimpleName().replace("Ability", "");
            picks.put(core, Strings.capitalize(name) + " (" + owner.get(kind).localizedName + ")");
        }
    }

    private void save(UnitType type){
        if(originals.containsKey(type)) return;
        Original o = new Original();
        o.weapons = type.weapons;
        o.abilities = type.abilities;
        o.targetable = type.targetable;
        o.hittable = type.hittable;
        o.canAttack = type.canAttack;
        o.targetAir = type.targetAir;
        o.targetGround = type.targetGround;
        o.range = type.range;
        o.maxRange = type.maxRange;
        originals.put(type, o);
    }

    private void restore(){
        for(var entry : originals){
            UnitType type = entry.key;
            Original o = entry.value;
            type.weapons = o.weapons;
            type.abilities = o.abilities;
            type.targetable = o.targetable;
            type.hittable = o.hittable;
            type.canAttack = o.canAttack;
            type.targetAir = o.targetAir;
            type.targetGround = o.targetGround;
            type.range = o.range;
            type.maxRange = o.maxRange;
        }
        Unit unit = Vars.player == null ? null : Vars.player.unit();
        boolean refit = unit != null && originals.containsKey(unit.type);
        originals.clear();
        picks.clear();
        if(refit) refit(unit);
    }

    private static void refit(Unit unit){
        unit.setupWeapons(unit.type);
        Ability[] abilities = new Ability[unit.type.abilities.size];
        for(int i = 0; i < abilities.length; i++) abilities[i] = unit.type.abilities.get(i).copy();
        unit.abilities(abilities);
    }
}
