package archipelago.ui;

import archipelago.game.*;
import archipelago.net.ApClient.*;
import arc.*;
import arc.struct.*;
import arc.scene.ui.*;
import arc.scene.ui.layout.*;
import mindustry.gen.*;
import mindustry.ui.*;
import mindustry.ui.dialogs.*;

import static mindustry.Vars.*;

/** Connection settings, status and the Archipelago message log. */
public class ApDialog extends BaseDialog{
    public static final String keyAddress = "archipelago-address", keySlot = "archipelago-slot", keyPassword = "archipelago-password";
    /** Show the Energy Link pool on the HUD (default on). */
    public static final String keyEnergyHud = "archipelago-energylink-hud";

    private final ApGame game;
    private final Table logTable = new Table();
    private ScrollPane logPane;
    private boolean dirty = true;

    public ApDialog(ApGame game){
        super("@archipelago.title");
        this.game = game;
        game.onChange = () -> dirty = true;
        game.newSeedPrompt = (seed, hasCampaign, answer) -> {
            String text = Core.bundle.format("archipelago.newseed", seed) +
                (hasCampaign ? "\n\n[scarlet]" + Core.bundle.get("archipelago.newseed.campaign") : "");
            BaseDialog confirm = new BaseDialog("@archipelago.title");
            confirm.cont.add(text).width(Math.min(Core.graphics.getWidth() / Scl.scl(1f) - 80f, 640f)).wrap().left();
            confirm.buttons.defaults().size(220f, 54f).pad(4f);
            confirm.buttons.button("@cancel", Icon.cancel, () -> {
                confirm.hide();
                answer.get(false);
            });
            confirm.buttons.button("@archipelago.newseed.start", Icon.ok, () -> {
                confirm.hide();
                answer.get(true);
            });
            confirm.closeOnBack(() -> answer.get(false));
            confirm.show();
        };

        addCloseButton();
        shown(this::rebuild);
        update(() -> {
            if(dirty && isShown()){
                dirty = false;
                rebuildLog();
            }
        });
    }

    private void rebuild(){
        cont.clear();
        float width = Math.min(Core.graphics.getWidth() / Scl.scl(1f) - 40f, 760f);

        cont.table(Tex.button, form -> {
            form.defaults().pad(4f).left();
            TextField address = field(form, "@archipelago.address", Core.settings.getString(keyAddress, "archipelago.gg:38281"), false);
            TextField slot = field(form, "@archipelago.slot", Core.settings.getString(keySlot, ""), false);
            TextField password = field(form, "@archipelago.password", Core.settings.getString(keyPassword, ""), true);

            form.table(buttons -> {
                buttons.defaults().size(200f, 50f).pad(4f);
                buttons.button("@archipelago.connect", Icon.play, () -> {
                    Core.settings.put(keyAddress, address.getText().trim());
                    Core.settings.put(keySlot, slot.getText().trim());
                    Core.settings.put(keyPassword, password.getText());
                    game.connect(address.getText().trim(), slot.getText().trim(), password.getText());
                }).disabled(b -> game.client.status() != Status.disconnected || slot.getText().trim().isEmpty());
                buttons.button("@archipelago.disconnect", Icon.cancel, game::disconnect)
                    .disabled(b -> game.client.status() == Status.disconnected);
            }).colspan(2).center();
        }).width(width).row();

        cont.label(() -> "[accent]" + game.statusText + "[]" +
            (game.apMode() ? "\n" + Core.bundle.format("archipelago.goal", game.goalName()) : "") +
            (game.apMode() && !buffText().isEmpty() ? "\n" + buffText() : "") +
            (game.energyLink.enabled() ? "\n" + game.energyLink.describe() : ""))
            .width(width).wrap().left().pad(6f).row();

        cont.table(launch -> {
            launch.defaults().height(46f).pad(2f).growX();
            for(mindustry.type.Planet planet : game.freeLaunchPlanets()){
                launch.button(Core.bundle.format("archipelago.freelaunch", planet.localizedName), Icon.upload, Styles.flatt,
                    () -> showFreeLaunch(planet)).disabled(b -> !state.isMenu());
            }
        }).width(width).row();

        logPane = cont.pane(logTable).width(width).height(Math.min(Core.graphics.getHeight() / Scl.scl(1f) * 0.4f, 360f)).get();
        logPane.setScrollingDisabled(true, false);
        logPane.setFadeScrollBars(false);
        cont.row();

        cont.table(hints -> {
            hints.defaults().height(46f).pad(2f).growX();
            hints.button("@archipelago.hint.points", Icon.info, Styles.flatt, () -> game.client.say("!hint"))
                .disabled(b -> game.client.status() != Status.connected);
            hints.button("@archipelago.hint.item", Icon.zoom, Styles.flatt, this::showHintPicker)
                .disabled(b -> game.client.status() != Status.connected || !game.apMode());
        }).width(width).row();

        cont.table(chat -> {
            TextField input = chat.field("", t -> {}).growX().get();
            input.setMessageText(Core.bundle.get("archipelago.chat"));
            Runnable send = () -> {
                String text = input.getText().trim();
                if(text.startsWith("/")) command(text);
                else game.client.say(text);
                input.setText("");
            };
            input.keyDown(arc.input.KeyCode.enter, send);
            chat.button(Icon.right, Styles.cleari, send).size(50f)
                .disabled(b -> game.client.status() != Status.connected && !input.getText().trim().startsWith("/"));
        }).width(width).row();

        rebuildLog();
    }

    private String buffText(){
        int construction = game.effects.constructionBuffs(), discount = game.effects.discount();
        if(construction == 0 && discount == 0) return "";
        return Core.bundle.format("archipelago.buffs", Math.round((game.effects.constructionMultiplier() - 1f) * 100), discount);
    }

    /** The tutorial skip's free launch: pick a sector you have on that planet. */
    private void showFreeLaunch(mindustry.type.Planet planet){
        BaseDialog picker = new BaseDialog(Core.bundle.format("archipelago.freelaunch", planet.localizedName));
        picker.addCloseButton();
        Table list = new Table();
        for(mindustry.type.Sector sector : game.freeLaunchTargets(planet)){
            list.button(sector.name(), Styles.flatt, () -> {
                picker.hide();
                hide();
                game.freeLaunch(sector);
            }).width(420f).height(44f).left().row();
        }
        if(list.getChildren().isEmpty()) list.add("@archipelago.freelaunch.none").pad(10f);
        picker.cont.add("@archipelago.freelaunch.info").width(440f).wrap().padBottom(8f).row();
        picker.cont.pane(list).width(440f).maxHeight(Math.min(Core.graphics.getHeight() / Scl.scl(1f) * 0.6f, 520f));
        picker.show();
    }

    /** Client commands typed in the chat field: /help lists them. */
    public void command(String text){
        String[] args = text.substring(1).trim().split("\\s+");
        String name = args.length == 0 ? "" : args[0].toLowerCase(java.util.Locale.ROOT);
        switch(name){
            case "connect" -> {
                if(args.length < 3){
                    game.addLog("[scarlet]Usage: /connect host:port slot [password]");
                    return;
                }
                String password = args.length > 3 ? String.join(" ", java.util.Arrays.copyOfRange(args, 3, args.length)) : "";
                Core.settings.put(keyAddress, args[1]);
                Core.settings.put(keySlot, args[2]);
                Core.settings.put(keyPassword, password);
                game.connect(args[1], args[2], password);
            }
            case "disconnect" -> game.disconnect();
            case "status" -> {
                game.addLog("[accent]" + game.statusText);
                if(game.apMode()) game.addLog(Core.bundle.format("archipelago.goal", game.goalName()));
                String buffs = buffText();
                if(!buffs.isEmpty()) game.addLog(buffs);
            }
            case "options" -> {
                if(!game.apMode()){
                    game.addLog("[lightgray]Not in Archipelago mode.");
                    return;
                }
                for(String line : game.optionsSummary()) game.addLog(line);
            }
            case "buffs" -> {
                String buffs = buffText();
                game.addLog(buffs.isEmpty() ? "[lightgray]No buffs received yet." : buffs);
            }
            case "clear" -> {
                game.log.clear();
                dirty = true;
            }
            default -> {
                game.addLog("[accent]Client commands:[] /connect host:port slot [password], /disconnect, /status, /options, /buffs, /clear, /help");
                game.addLog("[lightgray]Server commands start with ! (for example !hint, !missing, !help).");
            }
        }
    }

    /** Pick one of your missing unlocks and ask the server for a hint about it (costs hint points). */
    public void showHintPicker(){
        BaseDialog picker = new BaseDialog("@archipelago.hint.item");
        picker.addCloseButton();
        Seq<GameData.Item> missing = game.missingUnlocks();
        TextField search = picker.cont.field("", t -> {}).width(420f).padBottom(6f).get();
        search.setMessageText(Core.bundle.get("archipelago.hint.search"));
        picker.cont.row();
        Table list = new Table();
        Runnable fill = () -> {
            list.clear();
            list.top().left();
            String query = search.getText().trim().toLowerCase(java.util.Locale.ROOT);
            int shown = 0;
            for(GameData.Item item : missing){
                if(!query.isEmpty() && !item.name.toLowerCase(java.util.Locale.ROOT).contains(query)) continue;
                list.button(item.name, Styles.flatt, () -> {
                    game.client.say("!hint " + item.name);
                    picker.hide();
                }).width(420f).height(44f).left().row();
                shown++;
            }
            if(shown == 0) list.add("@archipelago.hint.none").pad(10f);
        };
        search.changed(fill);
        fill.run();
        picker.cont.pane(list).width(440f).maxHeight(Math.min(Core.graphics.getHeight() / Scl.scl(1f) * 0.6f, 520f));
        picker.shown(() -> Core.scene.setKeyboardFocus(search));
        picker.show();
    }

    private TextField field(Table form, String label, String value, boolean secret){
        form.add(label).padRight(8f);
        TextField field = form.field(value, t -> {}).width(360f).get();
        field.setPasswordMode(secret);
        if(secret) field.setPasswordCharacter('*');
        form.row();
        return field;
    }

    private void rebuildLog(){
        logTable.clear();
        logTable.top().left();
        for(String line : game.log){
            logTable.add(line).left().growX().wrap().padBottom(2f).row();
        }
        if(logPane != null){
            logPane.layout();
            logPane.setScrollYForce(logPane.getMaxY());
            //wrapped lines only get their height after the next layout; scroll again once it has run
            ScrollPane pane = logPane;
            Core.app.post(() -> {
                pane.layout();
                pane.setScrollYForce(pane.getMaxY());
            });
        }
    }

    /** The Archipelago page in Settings: open the dialog, or leave Archipelago mode. */
    /** Opens this window in game: a key (rebindable under Controls) and a button in the pause menu. */
    public void addInGameAccess(){
        arc.input.KeyBind key = arc.input.KeyBind.add("archipelago-open", arc.input.KeyCode.y, "archipelago");
        key.load();
        Events.run(mindustry.game.EventType.Trigger.update, () -> {
            if(state.isGame() && !isShown() && Core.scene.getKeyboardFocus() == null && !Core.scene.hasDialog() &&
                !ui.chatfrag.shown() && !ui.consolefrag.shown() && Core.input.keyTap(key)){
                show();
            }
        });
        ui.paused.shown(() -> Core.app.post(() -> {
            if(!ui.paused.isShown()) return;
            ui.paused.cont.row();
            var button = ui.paused.cont.button("@archipelago.title", Icon.link, () -> {
                ui.paused.hide();
                show();
            });
            //same size as the menu's other buttons
            button.colspan(2).center();
            if(Core.graphics.isPortrait() || mobile) button.size(130f * 2f + 10f, 60f);
            else button.size(220f, 55f);
        }));
    }

    /** A line at the top of the HUD with the Energy Link pool, while it matters. */
    public void addHud(){
        ui.hudGroup.fill(t -> {
            t.top().visible(() -> ui.hudfrag.shown && Core.settings.getBool(keyEnergyHud, true) && game.energyLink.showable());
            t.table(mindustry.gen.Tex.pane, p -> p.label(() -> "[accent]" + Iconc.power + "[] " + game.energyLink.shortText()).pad(2f, 8f, 2f, 8f))
                .padTop(Core.app.isMobile() ? 120f : 60f);
        });
    }

    public void addSettingsCategory(){
        ui.settings.addCategory(Core.bundle.get("archipelago.title"), Icon.link, table -> {
            table.pref(new SettingsMenuDialog.SettingsTable.Setting("archipelago-open"){
                @Override
                public void add(SettingsMenuDialog.SettingsTable t){
                    t.button("@archipelago.open", Icon.link, () -> show()).size(320f, 54f).pad(6f).row();
                    t.button("@archipelago.leave", Icon.undo, () -> ui.showConfirm("@archipelago.title", "@archipelago.leave.confirm", () -> {
                        game.leaveApMode();
                        ui.showInfo("@archipelago.leave.done");
                    })).size(320f, 54f).pad(6f).disabled(b -> !game.apMode()).row();
                    t.button("@archipelago.verify", Icon.ok, () -> {
                        if(game.client.status() != Status.connected) ui.showInfo("@archipelago.verify.offline");
                        else ui.showInfo(game.verifyGoal() ? "@archipelago.verify.sent" : "@archipelago.verify.notmet");
                    }).size(320f, 54f).pad(6f).disabled(b -> !game.apMode()).row();
                    t.check("@setting.archipelago-energylink-hud.name", Core.settings.getBool(keyEnergyHud, true), v -> Core.settings.put(keyEnergyHud, v))
                        .left().pad(6f).row();
                    t.check("@setting.archipelago-deathlink-off.name", Core.settings.getBool(DeathLink.keyForceOff, false), v -> {
                        Core.settings.put(DeathLink.keyForceOff, v);
                        game.deathLink.updateTags();
                    }).left().pad(6f).row();
                    t.check("@setting.archipelago-deathlink-protect.name", Core.settings.getBool(DeathLink.keyProtectCaptured, false),
                        v -> Core.settings.put(DeathLink.keyProtectCaptured, v)).left().pad(6f).row();
                    t.check("@setting.archipelago-chat-hide.name", Core.settings.getBool(ApGame.keyHideChat, false),
                        v -> Core.settings.put(ApGame.keyHideChat, v)).left().pad(6f).row();
                    t.check("@setting.archipelago-chat-own-items.name", Core.settings.getBool(ApGame.keyOwnItemsOnly, false),
                        v -> Core.settings.put(ApGame.keyOwnItemsOnly, v)).left().pad(6f).row();
                    t.add(Core.bundle.format("archipelago.version", game.data.gameBuild)).color(mindustry.graphics.Pal.lightishGray).pad(6f).row();
                }
            });
        });
    }
}
