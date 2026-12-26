package doomdelver.tools;

import com.badlogic.gdx.Gdx;

import java.io.File;
import java.io.PrintWriter;

/**
 * Says once why there are no tools, where there are none. Importing maps, and all else Doom Delver has a window for, is
 * under Mod Tools on Delver's main menu, which comes from another Workshop item, Harminoff's Mod Loader. Someone who
 * subscribed to Doom Delver before that item was there may not have it: the mod plays as before, and this says what is
 * missing, in Delver's output and in {@value #LOG} in Delver's folder.
 *
 * The windows of this package name Mod Tools' classes, so nothing here may name them: this class is started with the
 * mod (java/main.txt), before anybody knows whether Mod Tools is there.
 */
public final class Main implements Runnable {
    private static final String STARTED = "doomdelver.tools.started", LOG = "doomdelver-log.txt";

    @Override
    public void run() {
        if (System.getProperty(STARTED) != null) return;
        System.setProperty(STARTED, "yes");
        Thread waiter = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    while (Gdx.app == null) Thread.sleep(50);
                    // On the first frame: by then every mod has been loaded, whatever their order.
                    Gdx.app.postRunnable(new Runnable() {
                        @Override
                        public void run() {
                            look();
                        }
                    });
                } catch (InterruptedException stopped) {
                    // The game is closing.
                }
            }
        }, "Doom Delver tools");
        waiter.setDaemon(true);
        waiter.start();
    }

    private static void look() {
        File log = new File(LOG);
        try {
            Class.forName("harminoff.modtools.ModTools", false, Main.class.getClassLoader());
            log.delete();
        } catch (ClassNotFoundException none) {
            String why = "Harminoff's Mod Loader is not among the mods that are switched on, so Doom Delver's tools (importing maps, "
                    + "My Maps, its settings) are left out. Subscribe to it on the Steam Workshop; they are then under Mod Tools on "
                    + "the main menu. The game plays as before.";
            System.out.println("[Doom Delver] " + why);
            try (PrintWriter to = new PrintWriter(log, "UTF-8")) {
                to.println(why);
            } catch (Exception unwritable) {
                // It has been said once already.
            }
        }
    }
}
