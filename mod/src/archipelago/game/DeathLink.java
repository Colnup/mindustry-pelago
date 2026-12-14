package archipelago.game;

import archipelago.net.*;
import archipelago.net.ApClient.*;
import arc.*;
import arc.math.*;
import arc.struct.*;
import arc.util.*;
import arc.util.serialization.*;
import mindustry.*;
import mindustry.game.EventType.*;
import mindustry.gen.*;
import mindustry.world.blocks.storage.CoreBlock.*;

/**
 * Death Link: deaths are shared with every Death Link client of the multiworld.
 * unit: your core unit dying sends a death; a received one kills it.
 * core: losing a sector sends a death; a received one destroys your cores.
 * core_russian_roulette: like core, but a received death only destroys your cores with a chance of 1 in the chambers
 * left; each miss removes a chamber, a hit reloads them all.
 */
public class DeathLink{
    public static final String tag = "DeathLink";
    /** Client settings: never take part, and spare sectors that were captured before. */
    public static final String keyForceOff = "archipelago-deathlink-off", keyProtectCaptured = "archipelago-deathlink-protect";
    private static final String keyChambers = "archipelago-deathlink-chambers";

    private final ApGame game;
    /** Set while a received death is being applied, so that it does not send one back. */
    private boolean dying;
    /** Time (seconds) of the last death sent; its echo is ignored. */
    private double lastSent = -1;

    public DeathLink(ApGame game){
        this.game = game;
        Events.on(UnitDestroyEvent.class, e -> {
            if(mode().equals("unit") && e.unit == Vars.player.unit() && inGame()){
                if(dying) dying = false;
                else send(game.client.slotName() + "'s " + e.unit.type.localizedName + " was destroyed.");
            }
        });
        Events.on(GameOverEvent.class, e -> {
            if(!mode().startsWith("core") || !inGame() || e.winner == Vars.state.rules.defaultTeam) return;
            if(dying) dying = false;
            else send(game.client.slotName() + " lost " + Vars.state.rules.sector.name() + ".");
        });
    }

    public boolean enabled(){
        return game.option("death_link") && !Core.settings.getBool(keyForceOff, false);
    }

    public String mode(){
        return game.slot().getString("death_link_mode", "unit");
    }

    /** Update the client tags to match the options (on login and when the client setting changes). */
    public void updateTags(){
        game.client.setTags(enabled() ? Seq.with(tag) : new Seq<>());
    }

    private boolean inGame(){
        return game.apMode() && Vars.state.isCampaign() && Vars.state.rules.sector != null &&
            game.campaign().contains(Vars.state.rules.sector.planet.name) && !Vars.net.client();
    }

    private void send(String cause){
        if(!enabled() || game.client.status() != Status.connected) return;
        if(mode().equals("core_russian_roulette")) Core.settings.put(keyChambers, chambers());
        lastSent = Time.millis() / 1000.0;
        Jval data = Jval.newObject();
        data.put("time", lastSent);
        data.put("source", game.client.slotName());
        data.put("cause", cause);
        game.client.bounce(Seq.with(tag), data);
        game.addLog("[scarlet]Death Link sent: " + ApClient.escape(cause));
    }

    private int chambers(){
        return game.slot().getInt("core_russian_roulette_chambers", 6);
    }

    /** A Bounced packet arrived. */
    public void onBounced(Jval packet){
        Jval tags = packet.get("tags");
        if(tags == null || !tags.isArray() || !tags.asArray().contains(t -> tag.equals(t.asString())) || !enabled()) return;
        Jval data = packet.get("data");
        if(data == null) return;
        double time = data.getDouble("time", 0);
        if(Math.abs(time - lastSent) < 0.001) return; //our own death coming back
        String source = data.getString("source", "?"), cause = data.getString("cause", "");
        game.addLog("[scarlet]Death Link from " + ApClient.escape(source) + (cause.isEmpty() ? "" : ": " + ApClient.escape(cause)));
        if(!inGame()) return;
        switch(mode()){
            case "unit" -> killUnit();
            case "core" -> destroyCores();
            case "core_russian_roulette" -> {
                int left = Math.max(1, Core.settings.getInt(keyChambers, chambers()));
                if(Mathf.chance(1.0 / left)){
                    game.addLog("[scarlet]Bang. The Death Link gun fired.");
                    Core.settings.put(keyChambers, chambers());
                    destroyCores();
                }else{
                    Core.settings.put(keyChambers, Math.max(1, left - 1));
                    game.addLog("[accent]Click. " + (left - 1) + " chambers left.");
                }
            }
        }
    }

    private void killUnit(){
        Unit unit = Vars.player.unit();
        if(unit == null || unit.dead || !unit.isValid()) return;
        dying = true;
        unit.kill();
    }

    private void destroyCores(){
        var sector = Vars.state.rules.sector;
        if(Core.settings.getBool(keyProtectCaptured, false) && sector != null && sector.info.wasCaptured){
            game.addLog("[accent]This sector is protected from Death Link.");
            return;
        }
        Seq<CoreBuild> cores = Vars.state.rules.defaultTeam.cores().copy();
        if(cores.isEmpty()) return;
        dying = true;
        for(CoreBuild core : cores) core.kill();
    }
}
