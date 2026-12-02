package doomdelver.menu;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.overlays.Overlay;
import com.interrupt.dungeoneer.overlays.OverlayManager;

import java.util.List;

/**
 * Opens the map menu ({@link MapMenu}) in the map selector, and remembers the map played last.
 *
 * The menu opens by itself a moment after the player arrives in the map selector (a new game, a game
 * continued there, coming back out of a map) and again on F1. The moment is there because an exit that
 * leads on to a next map also arrives in the map selector, on a marker that sends the player on at once.
 * The gallery is still there behind it: closing the menu leaves the player in the hall.
 *
 * The map played last is kept with the save slot's progress (game_N.dat), which the game keeps through a
 * death and deletes with the slot.
 */
public final class Menu {
    static final String HUB = "levels/map-select.bin";
    private static final String LAST = "doomdelver.last";
    /** Frames in the map selector before the menu opens by itself. */
    private static final int WAIT = 20;

    private static Level seen;
    private static int frames;
    private static boolean opened;
    private static volatile boolean asked;
    private static volatile String choice;
    private static volatile String state = "closed";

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
        state = "closed";
        if (overlays == null || over != null || depth != 0 || game.player.isDead || !HUB.equals(level.levelFileName)) return;
        frames++;
        boolean key = Gdx.input.isKeyJustPressed(Input.Keys.F1) || asked;
        asked = false;
        if (!key && (opened || frames < WAIT)) return;
        opened = true;
        List<MapList.Campaign> campaigns = MapList.read(level);
        if (campaigns.isEmpty()) return;
        overlays.push(new MapMenu(campaigns, lastPlayed(game)));
    }

    /** The player has gone into this level from the map selector. */
    public static void entered(Game game, String levelFile) {
        if (levelFile == null || game.progression == null || levelFile.equals(lastPlayed(game))) return;
        game.progression.progressionTriggers.put(LAST, levelFile);
        Game.saveProgression(game.progression, game.getSaveSlot());
    }

    private static String lastPlayed(Game game) {
        return game.progression == null ? null : game.progression.progressionTriggers.get(LAST);
    }

    /** For the dev game's tools: the menu's page and lines, or "closed". */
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
