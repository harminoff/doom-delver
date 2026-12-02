package doomdelver.items;

import com.badlogic.gdx.Gdx;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.overlays.OverlayManager;

/**
 * Doom's way with the things lying about a map: walking over one picks it up ({@link Pickups}), and the
 * guns sit on Doom's numbers ({@link Slots}).
 *
 * Like the mod's other code this runs only where a code mod loader is installed; without it things are
 * picked up with Use and the number keys are the quick slots as the player filled them, as in Delver. It
 * runs at the start of each frame, only while the game itself is running: not in a menu, not while the
 * player lies dead. The two halves fail apart: three failures switch one off and leave the other.
 */
public final class Main implements Runnable {
    private static final String STARTED = "doomdelver.items.started";

    /** For the dev game's tools. */
    private static volatile String state = "not in a game";

    private final Pickups pickups = new Pickups();
    private final Slots slots = new Slots();
    private int pickupFailures, slotFailures;

    public static String state() {
        return state;
    }

    /** For the dev game's tools: a number key, as far as this code hears it (the game's own slots don't). */
    public static void press(int number) {
        Slots.press(number);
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
        }, "Doom Delver items");
        waiter.setDaemon(true);
        waiter.start();
        System.out.println("[Doom Delver] walk-over pickups and weapon numbers: code started");
    }

    /** False once both halves have given up. */
    private boolean everyFrame() {
        GameApplication app = GameApplication.instance;
        if (app == null || Game.inEditor) return true;
        Game game = Game.instance;
        boolean running;
        try {
            running = app.getScreen() == app.mainScreen && game != null && game.player != null && game.level != null
                    && !game.player.isDead && (OverlayManager.instance == null || !OverlayManager.instance.shouldPauseGame());
        } catch (Throwable odd) {
            running = false;
        }
        if (!running) {
            state = "not in a game";
            return true;
        }
        if (slotFailures < 3) {
            try {
                // First, so a gun the pickups bring in this frame is placed on the next: by then the game has it settled.
                slots.frame(game);
            } catch (Throwable problem) {
                System.out.println("[Doom Delver] weapon numbers: " + problem);
                if (++slotFailures >= 3) System.out.println("[Doom Delver] weapon numbers are off until the game restarts");
            }
        }
        if (pickupFailures < 3) {
            try {
                pickups.frame(game);
            } catch (Throwable problem) {
                System.out.println("[Doom Delver] walk-over pickups: " + problem);
                if (++pickupFailures >= 3) System.out.println("[Doom Delver] walk-over pickups are off until the game restarts");
            }
        }
        state = (pickupFailures >= 3 ? "pickups off" : pickups.taken + " picked up, last: " + pickups.last)
                + "; " + (slotFailures >= 3 ? "weapon numbers off" : slots.last);
        return pickupFailures < 3 || slotFailures < 3;
    }
}
