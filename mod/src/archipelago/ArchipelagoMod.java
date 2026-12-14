package archipelago;

import archipelago.game.*;
import archipelago.ui.*;
import arc.*;
import arc.util.*;
import mindustry.game.EventType.*;
import mindustry.gen.*;
import mindustry.mod.*;

import static mindustry.Vars.*;

public class ArchipelagoMod extends Mod{
    public static GameData data;
    public static ApTrees tree;
    public static ApGame game;
    public static ApDialog dialog;
    private static String loadError;

    @Override
    public void loadContent(){
        try{
            data = GameData.load();
            EnergyLink.loadContent();
            tree = new ApTrees(data);
        }catch(Throwable e){
            loadError = e.getMessage() == null ? e.toString() : e.getMessage();
            Log.err("[Archipelago] Disabled: @", loadError);
            Log.err(e);
        }
    }

    @Override
    public void init(){
        if(tree == null) return;
        game = new ApGame(data, tree);

        Events.on(ClientLoadEvent.class, e -> {
            tree.refreshIcons();
            game.applyReveal();
            if(headless) return;
            dialog = new ApDialog(game);
            dialog.addSettingsCategory();
            dialog.addHud();
            dialog.addInGameAccess();
            ui.menufrag.addButton(Core.bundle.get("archipelago.title"), Icon.link, dialog::show);
            SelfTest.startIfRequested(game);
            autoConnect();
        });
        game.start();
    }

    /**
     * Development aid: -Darchipelago.connect=host:port/Slot fills in the connect form, opens the Archipelago window
     * and connects (used by the justfile's play recipe). The new-run confirmation is still asked as usual.
     */
    private static void autoConnect(){
        String spec = System.getProperty("archipelago.connect");
        if(spec == null || spec.isEmpty() || System.getProperty("archipelago.selftest") != null) return;
        int slash = spec.lastIndexOf('/');
        if(slash <= 0 || slash == spec.length() - 1){
            Log.err("[Archipelago] archipelago.connect must look like host:port/Slot, got @", spec);
            return;
        }
        String address = spec.substring(0, slash), slot = spec.substring(slash + 1);
        Core.settings.put(ApDialog.keyAddress, address);
        Core.settings.put(ApDialog.keySlot, slot);
        Core.app.post(() -> {
            dialog.show();
            game.connect(address, slot, Core.settings.getString(ApDialog.keyPassword, ""));
        });
    }

    public static String loadError(){
        return loadError;
    }
}
