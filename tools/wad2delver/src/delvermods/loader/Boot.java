package delvermods.loader;

import com.interrupt.dungeoneer.DesktopStarter;
import com.interrupt.dungeoneer.game.ModManager;

/**
 * The game's new starting point. Delver 1.08 still has the hook its own (switched off) script loader
 * used; this fills it in and then starts the game as usual. No class of the game is changed.
 */
public final class Boot {
    public static void main(String[] args) {
        try {
            ModManager.setScriptingApi(new Loader());
        } catch (Throwable problem) {
            Loader.log("Could not switch code mods on; the game starts without them.", problem);
        }
        DesktopStarter.main(args);
    }
}
