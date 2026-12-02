package doomdelver.lives;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Group;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.triggers.Trigger;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.screens.LoadingScreen;
import doomdelver.menu.MapList;
import doomdelver.menu.Menu;
import doomdelver.menu.Tally;

import java.lang.reflect.Field;
import java.util.List;

/**
 * Dying starts the map over, as in Doom, in place of Delver's one life.
 *
 * Delver deletes the save slot when the player dies and starts a new game. Here the slot is copied as the
 * player goes into a map ({@link Autosave}); when they die, the game's own game over is held off, and a key
 * puts the copy back, loads it and takes the warp into the map again. So the map starts afresh and the
 * player has what they carried in. Everything is done with the game's own saving, loading and warps.
 *
 * A map can also be saved in the middle and loaded again, as Doom's quicksave ({@link Quicksave}): F6 saves,
 * F9 loads, and a player who lies dead can load in place of starting the map over.
 *
 * Like the status bar this runs only where a code mod loader is installed; without it the game is as it
 * was. Dying somewhere with no map to restart (the map selector) is Delver's own game over still. If
 * anything here fails a few times it switches itself off.
 */
public final class Main implements Runnable {
    private static final String STARTED = "doomdelver.lives.started";
    /** Seconds the player lies dead before a key starts the map over, so a key held in the fight doesn't. */
    private static final float WAIT = 1f;

    /** For the dev game's tools: what this is doing, and a key press it can't make itself. */
    private static volatile String state = "nothing to restart";
    private static volatile boolean pressed;

    private Game seenGame;
    private Level seenLevel;
    private int seenDepth;
    /** Where dying goes back to; null: nowhere, and the game's own game over follows. */
    private Autosave restart;
    /** Put back and loading: as soon as the loaded game is up, its warp is taken. */
    private Autosave pending;
    /** A quicksave has been put back and is loading. */
    private boolean quickLoading;
    /** The game that was running when a copy was put back. */
    private Game left;
    /** While the player lies dead: the map their quicksave is in, null if they have none, and whether that was looked up. */
    private String quickName;
    private boolean quickChecked;
    /** For the dev game's tools: "save", "load" or "restart", as the keys and the menu inside a map ask. */
    private static volatile String asked;
    private float dead;
    private boolean released;
    private int failures;
    private int menuFailures;
    private Field travelPath;
    private boolean noTravelPath;

    public static String state() {
        return state;
    }

    public static void press() {
        pressed = true;
    }

    /** For the dev game's tools: "save" and "load" as F6 and F9, "restart" as the menu's Restart map. */
    public static void ask(String what) {
        asked = what;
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
                    // At the start of each frame, before the game runs it: so a death is seen before the game acts on it.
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
        }, "Doom Delver lives");
        waiter.setDaemon(true);
        waiter.start();
        System.out.println("[Doom Delver] map restarts on death: code started");
    }

    /** False once it has given up. */
    private boolean everyFrame() {
        try {
            GameApplication app = GameApplication.instance;
            if (app == null || Game.inEditor) return true;
            Screen screen = app.getScreen();
            Game game = Game.instance;
            if (screen == app.mainScreen && game != null && game.player != null && game.level != null) {
                if (pending != null) {
                    if (game != left) goBackIn(game);
                } else if (quickLoading) {
                    if (game != left) {
                        // The quicksave is up. It is a game loaded like any other, which track() sees next frame.
                        quickLoading = false;
                        left = null;
                        seenGame = null;
                        state = "loaded a quicksave";
                        Game.ShowMessage("Game loaded", 2f);
                    }
                } else {
                    track(app, game);
                    String want = Menu.takeRequest();
                    if (want == null) {
                        want = asked;
                        asked = null;
                    }
                    keys(app, game, want);
                    death(app, game, want);
                    menu(game);
                }
            } else if (pending == null && !quickLoading && restart != null && game != null && screen == app.gameoverScreen && app.gameoverScreen.gameOver) {
                // The game got to its own game over first, and has deleted the slot. The copy is still there.
                startOver(app, game);
            }
            return true;
        } catch (Throwable problem) {
            System.out.println("[Doom Delver] lives: " + problem);
            if (++failures < 3) return true;
            restart = null;
            pending = null;
            quickLoading = false;
            state = "off";
            System.out.println("[Doom Delver] map restarts on death are off until the game restarts");
            return false;
        }
    }

    /** Notices a new game, a loaded one and each change of level, and copies the slot on going into a map. */
    private void track(GameApplication app, Game game) {
        int slot = game.getSaveSlot();
        int depth = depth(game.player);
        String key = game.player.getCurrentTravelKey();
        if (game != seenGame) {
            seenGame = game;
            seenLevel = game.level;
            seenDepth = depth;
            dead = 0f;
            if (key == null) {
                // A new game, or one loaded outside any map: nothing to restart, and any copy is of an older game.
                Autosave.clear(slot);
                set(null);
            } else {
                // A game loaded inside a map. The copy made on going in is this map's if its warp is the one that
                // led here; failing that, the slot as it was loaded is the best there is.
                Autosave kept = Autosave.read(slot);
                set(kept != null && key.equals(kept.key) ? kept : Autosave.take(slot, null, name(game), null, false));
            }
            return;
        }
        if (game.level == seenLevel) return;
        if (depth > seenDepth) {
            // In through a warp, which saved the slot as it took the player: the level left, and the player before it.
            TriggeredWarp warp = app.levelChangeScreen != null ? app.levelChangeScreen.triggeredWarp : null;
            if (warp == null || key == null || !key.equals(warp.travelPath)) warp = null;
            set(Autosave.take(slot, key, name(game), warp, seenDepth == 0 && entered(game)));
        } else if (depth == 0) {
            set(null); // back out in the map selector
            onward(app, game, seenLevel);
        } else {
            set(Autosave.take(slot, null, name(game), null, false)); // back out into a level that was itself warped to
        }
        seenLevel = game.level;
        seenDepth = depth;
    }

    /**
     * The player has come out of a map into the map selector. If they left by an exit that leads on to a map
     * the map selector has no warp for (a My Maps slot past its thirty), takes them on, before the map
     * selector runs a frame. Like the menu, a failure here is not one of the restarts'.
     */
    private void onward(GameApplication app, Game game, Level left) {
        if (menuFailures >= 3 || left == null) return;
        try {
            TriggeredWarp exit = null;
            List<TriggeredWarp> warps = MapList.warps(left);
            // An exit taken through the loading screen is the one it holds. One taken without it (the map selector
            // was still in memory) has fired and is no longer waiting, which no other exit of the level is.
            TriggeredWarp shown = app.levelChangeScreen != null ? app.levelChangeScreen.triggeredWarp : null;
            if (shown != null && shown.isExit && warps.contains(shown)) exit = shown;
            for (int i = 0; exit == null && i < warps.size(); i++) {
                TriggeredWarp w = warps.get(i);
                if (w.isExit && w.getTriggerStatus() != Trigger.TriggerStatus.WAITING) exit = w;
            }
            TriggeredWarp on = MapList.onward(game.level, exit);
            // An exit that finished the map shows Doom's screen between maps first, which then takes the warp.
            if (!Menu.finished(game.level, left, exit, on) && on != null) GameApplication.ShowLevelChangeScreen(on);
        } catch (Throwable problem) {
            System.out.println("[Doom Delver] the way on to the next map: " + problem);
            menuFailures++;
        }
    }

    /**
     * Tells the menu the player has gone into a map from the map selector: it remembers the map, and hands
     * out the starting kit if the map was started with the pistol. True if it was.
     */
    private boolean entered(Game game) {
        try {
            return Menu.entered(game, game.level.levelFileName);
        } catch (Throwable problem) {
            System.out.println("[Doom Delver] map menu: " + problem);
            menuFailures++;
            return false;
        }
    }

    /** The map menu, and the count of what the player does in a map. Their failures switch them off, not the restarts. */
    private void menu(Game game) {
        if (menuFailures >= 3) return;
        try {
            if (seenDepth > 0 && !game.player.isDead && OverlayManager.instance != null && !OverlayManager.instance.shouldPauseGame()) {
                Tally.frame(game.level, Gdx.graphics.getDeltaTime());
            }
            Menu.frame(game, seenDepth);
        } catch (Throwable problem) {
            System.out.println("[Doom Delver] map menu: " + problem);
            if (++menuFailures >= 3) System.out.println("[Doom Delver] the map menu is off until the game restarts");
        }
    }

    /** The level's name as the player knows it: a My Maps slot's own name, not the "My map 3" its warp gives it. */
    private static String name(Game game) {
        return MapList.nameOf(game.level.levelFileName, game.level.levelName);
    }

    private void set(Autosave to) {
        restart = to;
        state = to == null ? "nothing to restart" : to.key == null ? "would go back to the last save in " + to.name : "would restart " + to.name;
    }

    /** F6 saves and F9 loads, while the player is alive and no window is up; so do the menu inside a map and the dev tools. */
    private void keys(GameApplication app, Game game, String want) {
        if (game.player.isDead) return;
        boolean free = OverlayManager.instance == null || OverlayManager.instance.current() == null;
        if ("save".equals(want) || (free && Gdx.input.isKeyJustPressed(Input.Keys.F6))) {
            boolean saved = Quicksave.take(game, name(game));
            Game.ShowMessage(saved ? "Game saved" : "The game couldn't be saved", 2f);
        } else if ("load".equals(want) || (free && Gdx.input.isKeyJustPressed(Input.Keys.F9))) {
            if (Quicksave.read(game) == null) Game.ShowMessage("No saved game to load: F6 saves", 3f);
            else quickLoad(app, game);
        } else if ("restart".equals(want)) {
            if (restart == null) Game.ShowMessage("There is no map to restart here", 3f);
            else startOver(app, game);
        }
    }

    /** Puts the quicksave back as the slot and loads it. */
    private void quickLoad(GameApplication app, Game game) {
        int slot = game.getSaveSlot();
        if (!Quicksave.restore(slot)) {
            Game.ShowMessage("The saved game couldn't be loaded", 3f);
            return;
        }
        quickLoading = true;
        left = game;
        dead = 0f;
        state = "loading a quicksave";
        Game.message.clear();
        app.mainScreen.saveOnPause = false; // the game being left must not be saved over the slot just put back
        app.mainScreen.didStart = false;
        GameApplication.SetScreen(new LoadingScreen("LOADING", slot));
    }

    /**
     * While the player lies dead with a map to restart or a quicksave to load: holds the game's game over off
     * and waits for a key.
     */
    private void death(GameApplication app, Game game, String want) {
        Player player = game.player;
        if (!player.isDead) {
            dead = 0f;
            pressed = false;
            quickChecked = false;
            quickName = null;
            return;
        }
        if (!quickChecked) {
            quickChecked = true;
            quickName = Quicksave.read(game);
        }
        if (restart == null && quickName == null) {
            dead = 0f;
            pressed = false;
            return;
        }
        // The game ends itself once the dying animation has played out, which it checks before running the frame.
        // Kept "playing", the animation stays on its last frame and the world goes on round the body, as Doom's does.
        if (player.dyingAnimation == null) return;
        if (!player.dyingAnimation.playing) player.dyingAnimation.playing = true;

        dead += Gdx.graphics.getDeltaTime();
        if (dead < WAIT) {
            released = false;
            return;
        }
        if (restart == null) {
            state = "dead: a key loads the quicksave";
            Game.ShowMessage("YOU DIED\nPress any key to load your saved game", 2f, 1f);
        } else {
            state = "dead: a key " + (restart.key == null ? "goes back to the last save in " : "restarts ") + restart.name
                    + (quickName == null ? "" : ", F9 loads the quicksave");
            String what = restart.key == null ? "go back to your last save"
                    : "restart " + (restart.name == null || restart.name.isEmpty() ? "the map" : restart.name);
            Game.ShowMessage("YOU DIED\nPress any key to " + what + (quickName == null ? "" : "\nF9 loads your saved game"), 2f, 1f);
        }

        boolean load = quickName != null && (restart == null || "load".equals(want) || Gdx.input.isKeyPressed(Input.Keys.F9));
        boolean down = Gdx.input.isKeyPressed(Input.Keys.ANY_KEY) || Gdx.input.isTouched();
        boolean pad = Game.gamepadManager != null && Game.gamepadManager.controllerState != null
                && Game.gamepadManager.controllerState.buttonEvents.size > 0;
        if (pressed || (quickName != null && "load".equals(want)) || (released && (down || pad))) {
            pressed = false;
            if (load) quickLoad(app, game);
            else startOver(app, game);
        } else if (!down) {
            released = true;
        }
    }

    /** Puts the copy back as the slot and loads it, as the game loads a slot from its title screen. */
    private void startOver(GameApplication app, Game game) {
        int slot = game.getSaveSlot();
        Autosave back = restart;
        restart = null;
        dead = 0f;
        if (!Autosave.restore(slot)) {
            state = "nothing to restart";
            return; // nothing to go back to after all: the game's own game over follows
        }
        pending = back;
        left = game;
        state = "loading, to " + (back.key == null ? "go back into " : "restart ") + back.name;
        Game.message.clear();
        app.mainScreen.saveOnPause = false; // the dead game must not be saved over the slot just put back
        app.mainScreen.didStart = false;
        GameApplication.SetScreen(new LoadingScreen("LOADING", slot));
    }

    /** The slot is loaded and the player stands before the warp again: takes it. */
    private void goBackIn(Game game) {
        Autosave back = pending;
        pending = null;
        left = null;
        seenGame = game;
        seenLevel = game.level;
        seenDepth = depth(game.player);
        dead = 0f;
        if (back.key == null) {
            set(back); // the copy was of a game saved inside the map: the player is where it left them
            return;
        }
        set(null);
        TriggeredWarp warp = find(game.level, back.key);
        if (warp == null) warp = back.warp;
        // A slot past the map selector's thirty has no warp in its level: the menu's code made it, and makes it again.
        if (warp == null) warp = MapList.madeFor(back.key);
        if (warp == null) {
            Game.ShowMessage("The way back into " + back.name + " wasn't found", 5f);
            return;
        }
        if (back.pistol) Menu.pistolAgain(warp.levelToLoad); // the starting kit again, as the first time
        // Arriving through it is a change of level like any other, so track() copies the slot again.
        GameApplication.ShowLevelChangeScreen(warp);
    }

    /** The warp in this level with this travel path. */
    private static TriggeredWarp find(Level level, String key) {
        TriggeredWarp found = find(level.entities, key);
        if (found == null) found = find(level.non_collidable_entities, key);
        if (found == null) found = find(level.static_entities, key);
        return found;
    }

    private static TriggeredWarp find(Array<Entity> entities, String key) {
        if (entities == null) return null;
        for (int i = 0; i < entities.size; i++) {
            Entity e = entities.get(i);
            if (e instanceof TriggeredWarp && key.equals(((TriggeredWarp) e).travelPath) && !((TriggeredWarp) e).isExit) return (TriggeredWarp) e;
            if (e instanceof Group) {
                TriggeredWarp inside = find(((Group) e).entities, key);
                if (inside != null) return inside;
            }
        }
        return null;
    }

    /** How many warps deep the player is: 0 in the map selector, 1 in a map entered from it. */
    private int depth(Player player) {
        if (!noTravelPath) {
            try {
                if (travelPath == null) {
                    travelPath = Player.class.getDeclaredField("travelPath");
                    travelPath.setAccessible(true);
                }
                Object path = travelPath.get(player);
                if (path instanceof Array) return ((Array<?>) path).size;
            } catch (Throwable hidden) {
                // Fall through to what the game does say.
            }
            noTravelPath = true;
        }
        return player.getCurrentTravelKey() == null ? 0 : 1;
    }
}
