package doomdelver.lives;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.serializers.KryoSerializer;
import com.interrupt.utils.JsonUtil;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

/**
 * A save made in the middle of a map, as Doom's quicksave: one for each of Delver's save slots.
 *
 * Delver saves a game where the player stands when they quit to the title, and loads it from there. A
 * quicksave is that same save, written while the game goes on, and then copied to
 * save/doomdelver-quicksave-N/slot as {@link Autosave} copies a slot. Loading it puts the copy back and loads
 * the slot as the title screen does.
 *
 * The game's own saving ends the level as it writes it: it stops its sounds and throws away what is not kept
 * (flames, sparks, shots in the air). That is right when the level is being left and wrong when it is
 * not, so the level is written here instead, the same file by the same serializer, with the things that are
 * not kept taken out of its lists for just as long as the writing takes.
 *
 * A quicksave belongs to the game it was made in: the save slot's progress file (game_N.dat), which the
 * game deletes with the slot, carries an id and the quicksave carries the same. So a slot that was erased
 * and started again does not load the game before it.
 */
final class Quicksave {
    private static final String ID = "doomdelver.id";

    private Quicksave() {
    }

    private static File folder(int slot) {
        return Game.getFile("save/doomdelver-quicksave-" + slot).file();
    }

    /** Saves the game as it stands and keeps a copy. False, with any older quicksave kept, if it can't. */
    static boolean take(Game game, String name) {
        int slot = game.getSaveSlot();
        File to = folder(slot), fresh = new File(to.getPath() + ".new");
        try {
            String id = game.progression.progressionTriggers.get(ID);
            if (id == null) game.progression.progressionTriggers.put(ID, id = UUID.randomUUID().toString());
            write(game);
            Autosave.delete(fresh);
            Autosave.copy(Game.getFile("save/" + slot).file(), new File(fresh, "slot"));
            Properties about = new Properties();
            about.setProperty("id", id);
            about.setProperty("name", name == null ? "" : name);
            OutputStream out = new FileOutputStream(new File(fresh, "quicksave.txt"));
            try {
                about.store(out, "Doom Delver: a quicksave of this save slot");
            } finally {
                out.close();
            }
            Autosave.delete(to);
            Files.move(fresh.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (Throwable problem) {
            System.out.println("[Doom Delver] no quicksave: " + problem);
            return false;
        }
    }

    /** The name of the map this game's quicksave was made in ("" if it has none), or null: no quicksave. */
    static String read(Game game) {
        File dir = folder(game.getSaveSlot());
        File about = new File(dir, "quicksave.txt");
        if (!about.isFile() || !new File(dir, "slot/player.dat").isFile()) return null;
        try {
            Properties p = new Properties();
            InputStream in = new FileInputStream(about);
            try {
                p.load(in);
            } finally {
                in.close();
            }
            String id = game.progression == null ? null : game.progression.progressionTriggers.get(ID);
            return id != null && id.equals(p.getProperty("id")) ? p.getProperty("name", "") : null;
        } catch (IOException problem) {
            return null;
        }
    }

    /** Puts the quicksave back as the slot. False, with the slot untouched, if there is no whole copy. */
    static boolean restore(int slot) {
        File from = new File(folder(slot), "slot"), to = Game.getFile("save/" + slot).file(), fresh = new File(to.getPath() + ".restoring");
        if (!new File(from, "player.dat").isFile()) return false;
        try {
            Autosave.delete(fresh);
            Autosave.copy(from, fresh);
            Autosave.delete(to);
            Files.move(fresh.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException problem) {
            System.out.println("[Doom Delver] the quicksave couldn't be put back: " + problem);
            return false;
        }
    }

    /** Writes the slot as the game's own save() does (Game.save), but leaves the running level as it is. */
    private static void write(Game game) throws IOException {
        int slot = game.getSaveSlot();
        String saveDir = "save/" + slot + "/";
        String key = game.player.getCurrentTravelKey();
        String levelDir = saveDir + "levels/" + (key != null ? key + "/" : "");
        FileHandle dir = Game.getFile(levelDir);
        if (!dir.exists()) dir.mkdirs();

        Level level = game.level;
        if (level.needsSaving) {
            int num = levelNum(game);
            File file = Game.getFile(levelDir + num + ".bin").file(), fresh = new File(file.getPath() + ".new");
            // What the game would not keep comes out of the level's lists while it is written, and goes back in.
            List<Array<Entity>> lists = new ArrayList<Array<Entity>>();
            List<Entity> taken = new ArrayList<Entity>();
            List<Array<Entity>> takenFrom = new ArrayList<Array<Entity>>();
            if (level.entities != null) lists.add(level.entities);
            if (level.non_collidable_entities != null) lists.add(level.non_collidable_entities);
            if (level.static_entities != null) lists.add(level.static_entities);
            for (Array<Entity> list : lists) {
                for (int i = list.size - 1; i >= 0; i--) {
                    Entity e = list.get(i);
                    if (e.persists && e.isActive) continue;
                    list.removeIndex(i);
                    taken.add(e);
                    takenFrom.add(list);
                }
            }
            try {
                for (int i = 0; i < level.tiles.length; i++) {
                    level.tileMaterials[i] = level.tiles[i] == null ? null : level.tiles[i].materials;
                }
                Files.deleteIfExists(fresh.toPath());
                KryoSerializer.saveLevel(new FileHandle(fresh), level);
            } finally {
                for (int i = taken.size() - 1; i >= 0; i--) takenFrom.get(i).add(taken.get(i));
            }
            if (!fresh.isFile() || fresh.length() == 0) throw new IOException("the level wasn't written");
            Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            // The game clears older kinds of level file from the folder as it saves; so here.
            Files.deleteIfExists(Game.getFile(levelDir + num + ".lvl").file().toPath());
            Files.deleteIfExists(Game.getFile(levelDir + num + ".dat").file().toPath());
        }
        JsonUtil.toJson(game.player, Game.getFile(saveDir + "player.dat"));
        Game.saveProgression(game.progression, slot);
    }

    /** The number the game files the level under: its own field, which it keeps to itself. */
    private static int levelNum(Game game) {
        try {
            Field f = Game.class.getDeclaredField("levelNum");
            f.setAccessible(true);
            return f.getInt(game);
        } catch (Throwable hidden) {
            return game.player.levelNum;
        }
    }
}
