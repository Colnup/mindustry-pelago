package archipelago.game;

import arc.*;
import arc.math.*;
import arc.struct.*;
import mindustry.*;
import mindustry.content.*;
import mindustry.game.EventType.*;
import mindustry.gen.*;
import mindustry.world.blocks.storage.CoreBlock.*;

/**
 * Effect items: Construction Speed and Research Discount buffs (counted over every copy received), and the Factory
 * Malfunction and Launch Wave traps (applied when they arrive, in a campaign sector of the multiworld).
 */
public class Effects{
    public static final float constructionStep = 0.1f;
    public static final int discountStep = 5, maxDiscount = 99;

    private final ApGame game;
    private final long constructionId, discountId;

    public Effects(ApGame game){
        this.game = game;
        constructionId = idOf("construction_speed");
        discountId = idOf("research_discount");
        game.onEffect = this::onEffect;
        Events.on(WorldLoadEvent.class, e -> applyConstruction());
    }

    private long idOf(String effect){
        for(GameData.Item item : game.data.items.values()){
            if(item.kind.equals("effect") && item.content.equals(effect)) return item.id;
        }
        throw new IllegalStateException("No " + effect + " item in the game data");
    }

    public int constructionBuffs(){
        return game.apMode() ? game.receivedCount(constructionId) : 0;
    }

    /** Research discount in percent, 0 to 99. */
    public int discount(){
        return game.apMode() ? Math.min(maxDiscount, game.receivedCount(discountId) * discountStep) : 0;
    }

    public float constructionMultiplier(){
        return 1f + constructionBuffs() * constructionStep;
    }

    /** Apply both buffs: research cost and, in a campaign sector of the multiworld, construction speed. */
    public void apply(){
        game.applyCost();
        applyConstruction();
    }

    private void applyConstruction(){
        if(!Vars.state.isCampaign() || Vars.state.rules.sector == null) return;
        boolean ours = game.apMode() && game.campaign().contains(Vars.state.rules.sector.planet.name);
        Vars.state.rules.teams.get(Vars.state.rules.defaultTeam).buildSpeedMultiplier = ours ? constructionMultiplier() : 1f;
    }

    private void onEffect(GameData.Item item){
        switch(item.content){
            case "construction_speed", "research_discount" -> apply();
            case "factory_malfunction" -> {
                if(!inGame()){
                    game.addLog("[lightgray]" + item.name + " fizzled: you are not playing a sector of the multiworld.");
                    return;
                }
                int destroyed = factoryMalfunction();
                game.addLog("[scarlet]" + item.name + ": " + destroyed + " buildings exploded!");
            }
            case "launch_wave" -> {
                if(!inGame() || Vars.state.rules.sector.planet != Planets.serpulo || !Vars.state.rules.waves){
                    game.addLog("[lightgray]" + item.name + " fizzled: no waves here.");
                    return;
                }
                Vars.logic.runWave();
                game.addLog("[scarlet]" + item.name + ": the next wave is here!");
            }
            default -> {}
        }
    }

    private boolean inGame(){
        return game.apMode() && Vars.state.isCampaign() && Vars.state.isPlaying() && Vars.state.rules.sector != null &&
            game.campaign().contains(Vars.state.rules.sector.planet.name) && !Vars.net.client();
    }

    /** About one building in 95 explodes (at least one); cores are spared. */
    private int factoryMalfunction(){
        Seq<Building> candidates = Vars.state.rules.defaultTeam.data().buildings.select(b -> !(b instanceof CoreBuild));
        int count = Math.max(1, Vars.state.rules.defaultTeam.data().buildings.size / 95);
        int destroyed = 0;
        for(int i = 0; i < count && !candidates.isEmpty(); i++){
            Building building = candidates.remove(Mathf.random(candidates.size - 1));
            if(building.isValid()){
                building.kill();
                destroyed++;
            }
        }
        return destroyed;
    }
}
