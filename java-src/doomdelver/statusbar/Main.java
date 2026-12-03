package doomdelver.statusbar;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.interrupt.dungeoneer.game.Game;

/**
 * Doom Delver's code half: a status bar laid out as Doom's, in Delver's own style, along the bottom of the
 * screen in place of Delver's health bar.
 *
 * It runs only where a code mod loader is installed (the Doom Delver importer offers one, and Delver HD's
 * app installs the same); the loader starts the classes named in this mod's java/main.txt. The pictures
 * of Doom's face come from a Doom game's WAD the player owns, which the importer writes into the My Maps mod
 * (hud/doom-status-bar.png). Without them, or without the loader, the game keeps its own health bar.
 *
 * The bar is an actor at the back of the game's interface stage (Game.ui), so the game draws it with its
 * own interface: after its health bar (which it covers), under the hotbar, the inventory and the menus,
 * and not when the interface is hidden. The stage is emptied when a game starts, so once a frame the bar
 * puts itself back if it has gone. If anything here fails a few times it switches itself off and the game
 * carries on as before.
 */
public final class Main implements Runnable {
    private static final String STARTED = "doomdelver.statusbar.started";

    private final StatusBar bar = new StatusBar();
    private int failures;

    /**
     * How tall the bar is on screen, in the measure of the game's interface stage; 0 while it isn't drawn.
     * The mod's automap, which is drawn behind the bar and before it, keeps clear of it by this.
     */
    public static float shownHeight() {
        return Gdx.graphics != null && Gdx.graphics.getFrameId() - StatusBar.drawnFrame <= 1 ? StatusBar.drawnHeight : 0f;
    }

    @Override
    public void run() {
        // Doom Delver in the mods folder and from the Workshop, both switched on, would both start: only the first does.
        if (System.getProperty(STARTED) != null) return;
        System.setProperty(STARTED, "yes");
        Thread waiter = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // Mods are loaded before or just as the game's window opens; wait until there is one.
                    while (Gdx.app == null) Thread.sleep(50);
                    Gdx.app.postRunnable(new Runnable() {
                        @Override
                        public void run() {
                            if (everyFrame()) Gdx.app.postRunnable(this);
                        }
                    });
                } catch (InterruptedException stopped) {
                    // The game is closing.
                }
            }
        }, "Doom Delver status bar");
        waiter.setDaemon(true);
        waiter.start();
        System.out.println("[Doom Delver] status bar code started");
    }

    /** False once it has given up. */
    private boolean everyFrame() {
        try {
            bar.putHandsBack();
            Stage ui = Game.ui;
            if (ui != null && bar.getStage() != ui) {
                bar.remove();
                ui.getRoot().addActorAt(0, bar);
            }
            bar.hotbar();
            if (bar.failed()) {
                bar.putHandsBack();
                bar.remove();
                StatusBar.hotbarBack();
                System.out.println("[Doom Delver] the status bar failed and is off until the game restarts: " + bar.problem());
                return false;
            }
            return true;
        } catch (Throwable problem) {
            System.out.println("[Doom Delver] status bar: " + problem);
            if (++failures < 3) return true;
            bar.remove();
            try {
                StatusBar.hotbarBack();
            } catch (Throwable ignored) {
                // Nothing more to put back.
            }
            System.out.println("[Doom Delver] the status bar is off until the game restarts");
            return false;
        }
    }
}
