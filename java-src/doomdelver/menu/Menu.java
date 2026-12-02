package doomdelver.menu;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.files.FileHandle;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.overlays.Overlay;
import com.interrupt.dungeoneer.overlays.OverlayManager;

import java.util.List;

/**
 * Opens the map menu ({@link MapMenu}) and the screen between maps ({@link Intermission}), and remembers
 * the map played last and whether maps are started with the pistol.
 *
 * In the map selector the menu opens by itself a moment after the player arrives (a new game, a game
 * continued there, coming back out of a map) and again on F1. The moment is there because an exit that
 * leads on to a next map also arrives in the map selector, on a marker that sends the player on at once.
 * The gallery is still there behind it: closing the menu leaves the player in the hall. Inside a map F1
 * opens a short menu of its own: save, load, restart.
 *
 * The map played last and the pistol start setting are kept with the save slot's progress (game_N.dat),
 * which the game keeps through a death and deletes with the slot.
 */
public final class Menu {
    static final String HUB = "levels/map-select.bin";
    private static final String LAST = "doomdelver.last";
    private static final String PISTOL = "doomdelver.pistol";
    /** The verb of an exit that finishes a map (Converter.exitWarp); a portal back to the map selector has another. */
    private static final String FINISHES = "EXIT TO";
    /** Frames in the map selector before the menu opens by itself. */
    private static final int WAIT = 20;

    private static Level seen;
    private static int frames;
    private static boolean opened;
    private static volatile boolean asked;
    private static volatile String choice;
    /** Frames a choice has waited with no window up to take it. */
    private static int unanswered;
    private static volatile String state = "closed";
    /** What the menu inside a map asked for: "save", "load" or "restart". The restarts' code takes it. */
    private static volatile String request;
    /** The level a map is about to be started over in with the pistol, after a death; null: none. */
    private static String pistolFor;
    /** The warp to take once the screen between maps is gone, and the map selector it is to be taken from. */
    private static TriggeredWarp onward;
    private static Level onwardFrom;

    private Menu() {
    }

    /** Once a frame while a game is being played, with how many warps deep the player is. */
    public static void frame(Game game, int depth) {
        Level level = game.level;
        if (level != seen) {
            seen = level;
            frames = 0;
            opened = false;
        }
        OverlayManager overlays = OverlayManager.instance;
        Overlay over = overlays == null ? null : overlays.current();
        if (over instanceof MapMenu) {
            MapMenu menu = (MapMenu) over;
            String pick = choice;
            choice = null;
            if (pick != null && !menu.choose(pick)) System.out.println("[Doom Delver] the map menu has no line with \"" + pick + "\"");
            state = menu.describe();
            return;
        }
        if (over instanceof Intermission) {
            Intermission between = (Intermission) over;
            String pick = choice;
            choice = null;
            if (pick != null) between.goOn();
            state = between.describe();
            return;
        }
        state = "closed";
        // A choice made for a window that never came up must not press a line of the next one.
        if (choice == null) unanswered = 0;
        else if (++unanswered > 10) choice = null;
        if (overlays == null || over != null || game.player.isDead) return;
        // The screen between maps went some other way than by its button: on to the next map all the same.
        if (onward != null && goOn()) return;
        boolean key = Gdx.input.isKeyJustPressed(Input.Keys.F1) || asked;
        asked = false;
        if (depth > 0) {
            if (key) overlays.push(new MapMenu(MapList.nameOf(level.levelFileName, level.levelName)));
            return;
        }
        if (!HUB.equals(level.levelFileName)) return;
        frames++;
        if (!key && (opened || frames < WAIT)) return;
        opened = true;
        List<MapList.Campaign> campaigns = MapList.read(level);
        if (campaigns.isEmpty()) return;
        overlays.push(new MapMenu(campaigns, lastPlayed(game), pistol(game)));
    }

    /**
     * The player has come out of a map into the map selector by this exit (null: not known). If the exit
     * finished the map, the screen between maps goes up; once it is gone {@code on} is taken, the warp to the
     * next map, if the map selector can't send the player on itself. True if the screen is up and {@code on}
     * will be seen to; false if there is none and the caller must.
     */
    public static boolean finished(Level hub, Level left, TriggeredWarp exit, TriggeredWarp on) {
        if (exit == null || !exit.isExit || !FINISHES.equals(exit.useVerb)) return false;
        OverlayManager overlays = OverlayManager.instance;
        if (overlays == null || overlays.current() != null) return false;
        Tally.Result tally = Tally.of(left);
        if (tally == null) return false;
        overlays.push(new Intermission(MapList.nameOf(left.levelFileName, left.levelName), tally, MapList.nextName(exit)));
        onward = on;
        onwardFrom = hub;
        return true;
    }

    /**
     * The screen between maps has gone: takes the warp to the next map, if the map selector was to be helped
     * to it and the player is still there. True if it was taken.
     */
    static boolean goOn() {
        TriggeredWarp next = onward;
        Game game = Game.instance;
        boolean here = next != null && game != null && game.level == onwardFrom && game.player != null && !game.player.isDead;
        onward = null;
        onwardFrom = null;
        if (here) GameApplication.ShowLevelChangeScreen(next);
        return here;
    }

    /**
     * The player has gone into this level from the map selector: from the menu, through a picture, or sent on
     * by the exit of the map before. True if they went in with the pistol: the starting kit has then replaced
     * what they carried. That happens with "Pistol start" on in every map that starts afresh, and not in one
     * the save slot keeps from an earlier visit, which is gone back into as it was left.
     */
    public static boolean entered(Game game, String levelFile) {
        boolean pistol = levelFile != null && (levelFile.equals(pistolFor) || (pistol(game) && fresh(game)));
        pistolFor = null;
        if (pistol) {
            try {
                PistolStart.apply(game);
            } catch (Throwable problem) {
                System.out.println("[Doom Delver] no pistol start: " + problem);
                pistol = false;
            }
        }
        if (levelFile != null && game.progression != null && !levelFile.equals(lastPlayed(game))) {
            game.progression.progressionTriggers.put(LAST, levelFile);
            Game.saveProgression(game.progression, game.getSaveSlot());
        }
        return pistol;
    }

    /**
     * A map is about to be started from the menu's New game, by this warp: as in Doom it starts afresh, so
     * what the save slot keeps of an earlier visit goes.
     */
    static void startFresh(Game game, TriggeredWarp warp) {
        String path = warp.travelPath;
        if (path != null && path.matches("[A-Za-z0-9-]+")) {
            FileHandle kept = Game.getFile("save/" + game.getSaveSlot() + "/levels/" + path);
            if (kept.exists() && kept.isDirectory()) kept.deleteDirectory();
        }
    }

    /**
     * Whether the level the player has just gone into started afresh: the save slot has no level kept for the
     * way they came. The game looks in the same place to choose between loading a level and starting it, and
     * writes there only when the player leaves or saves.
     */
    private static boolean fresh(Game game) {
        String key = game.player.getCurrentTravelKey();
        if (key == null) return false;
        FileHandle kept = Game.getFile("save/" + game.getSaveSlot() + "/levels/" + key);
        if (!kept.exists() || !kept.isDirectory()) return true;
        for (FileHandle file : kept.list()) {
            if (file.name().endsWith(".bin") || file.name().endsWith(".dat")) return false;
        }
        return true;
    }

    /** The map in this level file is about to be started over after a death, and was started with the pistol. */
    public static void pistolAgain(String levelFile) {
        pistolFor = levelFile;
    }

    static boolean pistol(Game game) {
        return game.progression != null && "1".equals(game.progression.progressionTriggers.get(PISTOL));
    }

    static void setPistol(Game game, boolean on) {
        if (game.progression == null) return;
        if (on) game.progression.progressionTriggers.put(PISTOL, "1");
        else game.progression.progressionTriggers.removeKey(PISTOL);
        Game.saveProgression(game.progression, game.getSaveSlot());
    }

    private static String lastPlayed(Game game) {
        return game.progression == null ? null : game.progression.progressionTriggers.get(LAST);
    }

    /** The menu inside a map asks the restarts' code for "save", "load" or "restart". */
    static void request(String what) {
        request = what;
    }

    /** What the menu inside a map asked for since this was last called, or null. */
    public static String takeRequest() {
        String what = request;
        request = null;
        return what;
    }

    /** For the dev game's tools: the menu's page and lines, what the screen between maps says, or "closed". */
    public static String state() {
        return state;
    }

    /** For the dev game's tools: opens the menu as F1 does. */
    public static void open() {
        asked = true;
    }

    /** For the dev game's tools: presses the first line of the open menu whose text has this in it. */
    public static void choose(String text) {
        choice = text;
    }
}
