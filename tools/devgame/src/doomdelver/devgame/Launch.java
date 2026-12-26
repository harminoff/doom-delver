package doomdelver.devgame;

import com.badlogic.gdx.Files.FileType;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl.LwjglApplication;
import com.badlogic.gdx.backends.lwjgl.LwjglApplicationConfiguration;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.ModManager;
import com.interrupt.dungeoneer.game.Options;

/**
 * Starts Delver for checking Doom Delver, not for playing: tools\devgame.ps1 runs it with Delver's own
 * Java, the game's untouched classes on the class path, and a folder of its own as the working folder.
 * So it has its own saves, options and list of mods, and none of the player's are read or written.
 *
 * It starts the game as Delver's own starting class does, except that it never talks to Steam (no
 * Workshop mods, no achievements), always opens a window of a fixed size, and runs {@link DevServer},
 * which answers on 127.0.0.1 only. With -Ddoomdelver.withHD=true the code mod loader on the
 * class path (delver.jar's own, or Harminoff's Mod Loader) is switched on, so the mods' code runs too.
 */
public final class Launch {
    public static void main(String[] args) {
        DevServer.keepMessages();
        int width = Integer.getInteger("doomdelver.width", 1280), height = Integer.getInteger("doomdelver.height", 720);
        if (Boolean.getBoolean("doomdelver.withHD")) {
            try {
                Object loader = Class.forName("delvermods.loader.Loader").newInstance();
                ModManager.setScriptingApi((com.interrupt.dungeoneer.scripting.ScriptingApi) loader);
                System.out.println("[devgame] code mods are on");
            } catch (Throwable problem) {
                System.out.println("[devgame] no code mod loader on the class path: " + problem);
            }
        }
        Options.loadOptions();
        Options.instance.fullScreen = false;
        LwjglApplicationConfiguration config = new LwjglApplicationConfiguration();
        config.title = "Delver (Doom Delver dev)";
        config.fullscreen = false;
        config.width = width;
        config.height = height;
        config.vSyncEnabled = true;
        config.samples = Options.instance.antiAliasingSamples;
        config.stencil = 8;
        config.foregroundFPS = 60;
        config.backgroundFPS = 60;   // keeps running when another window has the focus
        config.audioDeviceBufferCount *= 2;
        config.audioDeviceSimultaneousSources *= 2;
        config.addIcon("icon-128.png", FileType.Internal);
        config.addIcon("icon-32.png", FileType.Internal);
        config.addIcon("icon-16.png", FileType.Internal);
        new LwjglApplication(new GameApplication(), config);
        // Delver's own starter sets up Steam here; this leaves the game's stand-in that does nothing.
        DevServer.start(Integer.getInteger("doomdelver.port", 47812));
        if (Gdx.app == null) System.out.println("[devgame] the game didn't start");
        if (Game.VERSION != null) System.out.println("[devgame] Delver " + Game.VERSION);
    }
}
