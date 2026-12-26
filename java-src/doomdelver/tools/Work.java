package doomdelver.tools;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.managers.TileManager;
import harminoff.modtools.Job;
import harminoff.modtools.ModTools;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Starts the work the windows ask for, and tells the running game what came of it.
 *
 * The work is doomdelver.wad2delver.ImportWork, in the mod's importer/DoomDelverImporter.jar, run as a job: a process
 * of its own, as the converter puts stand-ins where the game has its own.
 *
 * New maps can be played without starting Delver again. The game reads its data files (monsters, things, sprite and
 * texture sets), its pictures and its sounds afresh whenever a game is started or continued: the loading screen
 * empties its pictures (Art.KillCache) and reads the sets again, each Game loads its managers, and the game's screen
 * empties the sounds. The map menu reads the list of maps each time it opens. That leaves two things, which are read once
 * when Delver starts and are read again here ({@link #tellTheGame}): the list of mods, in which a My Maps folder just
 * made is not yet, and what the tiles do (tiles.dat: which floors are liquids).
 */
final class Work {
    private static final String JOB = "Doom Delver's maps", MAIN = "doomdelver.wad2delver.ImportWork";
    static final String MY_MAPS = "mods/DoomDelver-MyMaps";
    /** Goes up each time a piece of work has ended: what a window read before that is out of date. */
    static int ended;
    private static Job brief;

    private Work() {
    }

    /** This mod's own folder: the one that holds the java folder this class is in. */
    static File mod() {
        try {
            return new File(Work.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getAbsoluteFile().getParentFile();
        } catch (Exception problem) {
            throw new IllegalStateException("Doom Delver's own folder was not found", problem);
        }
    }

    static File myMaps() {
        return new File(MY_MAPS).getAbsoluteFile();
    }

    /** The work that is going on, or null. */
    static Job running() {
        Job last = Job.find(JOB);
        return last != null && last.isRunning() ? last : null;
    }

    /** Work of a moment: nothing but its last words is of interest once it is done. */
    static boolean brief(Job job) {
        return job == brief;
    }

    /** @param done done on the game's thread if it went well; may be null */
    static Job start(final Runnable done, final String... what) {
        Settings.write();
        Job job = new Job(JOB, MAIN).classPath(new File(mod(), "importer/DoomDelverImporter.jar")).memory(1536)
                .args(myMaps().getPath(), Settings.file().getPath()).args(what);
        if (!what[0].equals("import") && !what[0].equals("folder") && !what[0].equals("update") && !what[0].equals("level")) brief = job;
        job.then(now -> {
            ended++;
            boolean well = now.state() == Job.State.DONE;
            if (what[0].equals("look")) {
                if (well && done != null) done.run();
                return;
            }
            tellTheGame();
            if (well && done != null) done.run();
            // Stopped in the middle, or failed: what it left half done is put right.
            if (!well && !what[0].equals("tidy") && running() == null) start(null, "tidy");
        });
        return job.start();
    }

    /** What the game read when it started and will not read again by itself. */
    static void tellTheGame() {
        try {
            if (Game.modManager == null) return;
            Game.modManager.refresh();
            TileManager tiles = Game.modManager.loadTileManager();
            if (tiles != null) {
                Method init = TileManager.class.getDeclaredMethod("init");
                init.setAccessible(true);
                init.invoke(tiles);
                TileManager.instance = tiles;
            }
        } catch (Exception problem) {
            ModTools.log("Doom Delver: the game could not be told of the new maps; start Delver again to see them", problem);
        }
    }

    /** One of the player's maps, as the list of them has it. */
    static final class Slot {
        int number;
        String name, source;
        boolean fromWad;

        /** Its picture in the gallery; the first ones only have one. */
        File picture() {
            return new File(myMaps(), String.format("textures/gallery-mymaps-%02d.png", number));
        }
    }

    static List<Slot> slots() {
        List<Slot> slots = new ArrayList<Slot>();
        File list = new File(myMaps(), "data/mymaps-list.json");
        if (!list.isFile()) return slots;
        try {
            for (JsonValue v : new JsonReader().parse(new FileHandle(list))) {
                Slot slot = new Slot();
                slot.number = v.getInt("slot");
                slot.name = v.getString("name");
                slot.source = v.getString("source", "");
                slot.fromWad = !v.getString("path", "").isEmpty();
                slots.add(slot);
            }
        } catch (Exception unreadable) {
            ModTools.log("Doom Delver: the list of My Maps could not be read", unreadable);
        }
        return slots;
    }
}
