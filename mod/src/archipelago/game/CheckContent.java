package archipelago.game;

import arc.*;
import arc.graphics.g2d.*;
import mindustry.ctype.*;

/**
 * One entry of the Archipelago research tree. Researching it sends a location check; it looks like the
 * content it replaces but unlocks nothing by itself.
 */
public class CheckContent extends UnlockableContent{
    public final UnlockableContent original;
    /** Archipelago location id, or -1 for the tree root. */
    public final long location;
    /** Shown instead of the original's name, icon and description when the multiworld reveals what this check holds. */
    private String revealName, revealDescription;
    private TextureRegion revealIcon;

    public CheckContent(String name, UnlockableContent original, long location){
        super(name);
        this.original = original;
        this.location = location;
        hideDatabase = true;
        generateIcons = false;
        inlineDescription = false;
        alwaysUnlocked = location < 0;
    }

    @Override
    public ContentType getContentType(){
        // there is no ContentType for mod-defined content kinds; this slot is unused by the game
        return ContentType.effect_UNUSED;
    }

    @Override
    public void init(){
        super.init();
        refresh();
    }

    @Override
    public void loadIcon(){
        refresh();
    }

    public void reveal(String name, TextureRegion icon, String description){
        revealName = name;
        revealIcon = icon;
        revealDescription = description;
        refresh();
    }

    public void unreveal(){
        revealName = revealDescription = null;
        revealIcon = null;
        refresh();
    }

    public boolean revealed(){
        return revealName != null;
    }

    /** Copy name and icons from the original (or the revealed item); called again once all icons are loaded. */
    public void refresh(){
        localizedName = revealName != null ? revealName : original.localizedName;
        description = revealDescription != null ? revealDescription :
            Core.bundle == null ? null : Core.bundle.get(location < 0 ? "archipelago.check.root" : "archipelago.check.description", null);
        details = null;
        if(revealIcon != null && revealIcon.found()){
            uiIcon = fullIcon = revealIcon;
        }else if(original.uiIcon != null){
            uiIcon = original.uiIcon;
            fullIcon = original.fullIcon != null ? original.fullIcon : original.uiIcon;
        }else if(Core.atlas != null){
            uiIcon = fullIcon = Core.atlas.find("error");
        }
    }

    @Override
    public boolean isHidden(){
        return true;
    }

    @Override
    public boolean logicVisible(){
        return false;
    }
}
