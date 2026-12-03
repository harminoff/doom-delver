package doomdelver.monsters;

import com.badlogic.gdx.Gdx;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.overlays.OverlayManager;

/**
 * Doom's monsters, as far as code beside the game can make Delver's into them: they hear the player's guns
 * and come ({@link Hearing}), and one hit by another turns on it ({@link Infighting}).
 *
 * Like the status bar and the map restarts this runs only where a code mod loader is installed; without it
 * the monsters are Delver's own. It runs at the start of each frame, before the game moves anything, and
 * only while the game itself is running: not in a menu, not while the player lies dead. If anything here
 * fails a few times it switches itself off.
 */
public final class Main implements Runnable {
    private static final String STARTED = "doomdelver.monsters.started";

    /** For the dev game's tools. */
    private static volatile String state = "not in a game";
    private static volatile boolean noise;
    private static volatile String[] provoke;
    private static volatile String answer = "";

    private final Hearing hearing = new Hearing();
    private final Infighting infighting = new Infighting();
    private int failures;

    public static String state() {
        return state;
    }

    /** For the dev game's tools: a noise at the player, as a shot makes. */
    public static void noise() {
        noise = true;
    }

    /** For the dev game's tools: the nearest monster of one kind turns on the nearest of another, as if hit by it. */
    public static void provoke(String victim, String by) {
        answer = "";
        provoke = new String[] {victim, by};
    }

    /** For the dev game's tools: what the last {@link #provoke} came to, "" until it has been done. */
    public static String answer() {
        return answer;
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
        }, "Doom Delver monsters");
        waiter.setDaemon(true);
        waiter.start();
        System.out.println("[Doom Delver] monsters that hear and fight each other: code started");
    }

    /** False once it has given up. */
    private boolean everyFrame() {
        try {
            GameApplication app = GameApplication.instance;
            if (app == null || Game.inEditor) return true;
            Game game = Game.instance;
            boolean running = app.getScreen() == app.mainScreen && game != null && game.player != null && game.level != null
                    && !game.player.isDead && (OverlayManager.instance == null || !OverlayManager.instance.shouldPauseGame());
            if (!running) {
                state = "not in a game";
                return true;
            }
            boolean heard = noise;
            noise = false;
            hearing.frame(game, heard);
            // The game's own step is capped the same way: a frame that took a second is not a second of fighting.
            infighting.frame(game, Math.min(Gdx.graphics.getDeltaTime(), 0.1f));
            String[] set = provoke;
            if (set != null) {
                provoke = null;
                answer = infighting.provoke(game.level, game.player, set[0], set[1]);
            }
            state = hearing.last + "; " + infighting.state();
            return true;
        } catch (Throwable problem) {
            System.out.println("[Doom Delver] monsters: " + problem);
            if (++failures < 3) return true;
            state = "off";
            System.out.println("[Doom Delver] monsters that hear and fight each other are off until the game restarts");
            return false;
        }
    }
}
