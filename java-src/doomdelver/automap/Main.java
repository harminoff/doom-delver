package doomdelver.automap;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.GameInput;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.input.Actions;
import com.interrupt.dungeoneer.overlays.MapOverlay;
import com.interrupt.dungeoneer.overlays.Overlay;
import com.interrupt.dungeoneer.overlays.OverlayManager;

/**
 * Doom Delver's code half: Doom's automap in place of Delver's map screen.
 *
 * Delver's map key stops the game and shows a small paper map. Here the same key (and Tab, Doom's, which
 * Delver leaves unused) puts Doom's automap over the view and the game goes on under it: red walls, brown
 * and yellow steps, the player a white arrow, = and - to zoom. What the map shows is what the player has had
 * in view ({@link Seen}), which reaches much further than Delver's own five tiles.
 *
 * The game reads its map key in its own turn, before this code can, so its paper map does open: for the one
 * frame it takes this code to see it. It fades in from nothing, so nothing of it is seen; it is closed
 * again here, the keys the player was holding are given back to the game (opening a screen makes it forget
 * them), and the automap is opened or closed in its place.
 *
 * It runs only where a code mod loader is installed, as the mod's other code does. If it fails a few times
 * it switches itself off and the map key is Delver's own again.
 */
public final class Main implements Runnable {
    private static final String STARTED = "doomdelver.automap.started";
    /** For the dev game's tools. */
    private static volatile String state = "not in a game";
    private static volatile int ask; // 1 open, 2 close, from a tool
    private static volatile float askTiles;

    private final Automap map = new Automap();
    private final Seen seen = new Seen();
    private Game shownFor;
    private int failures;

    public static String state() {
        return state;
    }

    /** For the dev game's tools: open or close the map, as the keys do. */
    public static void open(boolean open) {
        ask = open ? 1 : 2;
    }

    /** For the dev game's tools: the zoom, in tiles from the top of the map to its bottom. */
    public static void tilesHigh(float tiles) {
        askTiles = tiles;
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
        }, "Doom Delver automap");
        waiter.setDaemon(true);
        waiter.start();
        System.out.println("[Doom Delver] automap: code started");
    }

    /** False once it has given up. */
    private boolean everyFrame() {
        try {
            frame();
            if (map.failures >= 3) throw new IllegalStateException("drawing failed: " + map.problem);
            return true;
        } catch (Throwable problem) {
            System.out.println("[Doom Delver] automap: " + problem);
            if (map.failures < 3 && ++failures < 3) return true;
            map.open = false;
            map.remove();
            map.dispose();
            state = "automap off";
            System.out.println("[Doom Delver] the automap is off until the game restarts");
            return false;
        }
    }

    private void frame() {
        GameApplication app = GameApplication.instance;
        if (app == null || Game.inEditor) return;
        Game game = Game.instance;
        boolean inGame = app.getScreen() == app.mainScreen && game != null && game.player != null && game.level != null;
        if (!inGame) {
            map.open = false;
            state = "not in a game";
            return;
        }
        if (game != shownFor) { // a new game, or one loaded: its map starts shut
            shownFor = game;
            map.open = false;
        }

        // At the back of the game's interface, behind the status bar. The stage is emptied when a game starts.
        Stage ui = Game.ui;
        if (ui != null && map.getStage() != ui) {
            map.remove();
            ui.getRoot().addActorAt(0, map);
        } else if (map.open && map.getParent() != null && map.getZIndex() != 0) {
            map.setZIndex(0);
        }

        // The game's own map screen, opened by its map key a frame ago: shut it and take its place.
        OverlayManager overlays = OverlayManager.instance;
        Overlay top = overlays == null ? null : overlays.current();
        if (top instanceof MapOverlay && top.visible) {
            top.hide();
            keysBack(game.input);
            toggle();
        }

        boolean running = !game.player.isDead && (overlays == null || !overlays.shouldPauseGame());
        if (running) {
            seen.frame(game.level, game.player);
            if (Gdx.input.isKeyJustPressed(Input.Keys.TAB)) toggle();
            if (map.open) {
                float step = 1f + 1.6f * Math.min(Gdx.graphics.getDeltaTime(), 0.1f);
                if (Gdx.input.isKeyPressed(Input.Keys.EQUALS) || Gdx.input.isKeyPressed(Input.Keys.PLUS)) map.zoom(1f / step);
                if (Gdx.input.isKeyPressed(Input.Keys.MINUS)) map.zoom(step);
            }
        }
        int asked = ask;
        ask = 0;
        if (asked != 0 && map.open != (asked == 1)) toggle();
        if (askTiles > 0f) {
            map.tilesHigh = askTiles;
            map.zoom(1f);
            askTiles = 0f;
        }
        state = map.state() + "; " + seen.marked + " marked by looking";
    }

    private void toggle() {
        map.open = !map.open;
        map.stale();
    }

    /**
     * A screen opening makes the game forget every key that is down, and it hears nothing while the screen is
     * up, so a player walking as they pressed the map key would stop. The keys still held are put back as
     * held, not as pressed anew; the map key is left out, or it would count as pressed again.
     */
    private static void keysBack(GameInput input) {
        if (input == null || input.keysDown == null) return;
        Integer mapKey = Actions.keyBindings == null ? null : Actions.keyBindings.get(Actions.Action.MAP);
        for (int key = 1; key < input.keysDown.length && key < 256; key++) {
            if (mapKey != null && key == mapKey) continue;
            input.keysDown[key] = Gdx.input.isKeyPressed(key);
        }
    }
}
