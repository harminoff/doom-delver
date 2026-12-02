package doomdelver.lives;

import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/**
 * The copy of a save slot kept from the moment the player went into a map, and what is needed to go in again.
 *
 * Delver writes the slot (the level being left, and the player) as a warp takes the player to another level,
 * so right after arriving the slot's folder holds the player as they went in: where they stood before the
 * warp, with what they carried. That folder is copied to save/doomdelver-autosave-N/slot, beside the game's
 * own save/N, with the warp's travel path in restart.txt. Putting the copy back and loading the slot stands
 * the player before the warp again; taking that warp once more starts the map over.
 */
final class Autosave {
    /** The warp into the map, by the travel path the game keys the map's own saved level with; null: none to take. */
    final String key;
    /** The map's name, for messages. */
    final String name;
    /** The warp itself while the game that took it is still running, else null (it is then found by its key). */
    final TriggeredWarp warp;
    /** True if the player went in with the starting kit (the menu's pistol start), and so goes in again with it. */
    final boolean pistol;

    private Autosave(String key, String name, TriggeredWarp warp, boolean pistol) {
        this.key = key;
        this.name = name;
        this.warp = warp;
        this.pistol = pistol;
    }

    private static File folder(int slot) {
        return Game.getFile("save/doomdelver-autosave-" + slot).file();
    }

    private static File slotFolder(int slot) {
        return Game.getFile("save/" + slot).file();
    }

    /** Copies the slot as it is on disk now. Null if there is nothing to copy or it can't be copied. */
    static Autosave take(int slot, String key, String name, TriggeredWarp warp, boolean pistol) {
        File from = slotFolder(slot), to = folder(slot), fresh = new File(to.getPath() + ".new");
        if (!new File(from, "player.dat").isFile()) return null;
        try {
            delete(fresh);
            copy(from, new File(fresh, "slot"));
            Properties about = new Properties();
            if (key != null) about.setProperty("key", key);
            about.setProperty("name", name == null ? "" : name);
            if (pistol) about.setProperty("pistol", "1");
            OutputStream out = new FileOutputStream(new File(fresh, "restart.txt"));
            try {
                about.store(out, "Doom Delver: the save slot as it was on going into this map");
            } finally {
                out.close();
            }
            // Whole or not at all: the old copy goes only once the new one is complete.
            delete(to);
            Files.move(fresh.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE);
            return new Autosave(key, name, warp, pistol);
        } catch (IOException problem) {
            System.out.println("[Doom Delver] no autosave: " + problem);
            return null;
        }
    }

    /** The copy on disk for this slot, or null. */
    static Autosave read(int slot) {
        File dir = folder(slot);
        File about = new File(dir, "restart.txt");
        if (!about.isFile() || !new File(dir, "slot/player.dat").isFile()) return null;
        try {
            Properties p = new Properties();
            InputStream in = new FileInputStream(about);
            try {
                p.load(in);
            } finally {
                in.close();
            }
            return new Autosave(p.getProperty("key"), p.getProperty("name", ""), null, "1".equals(p.getProperty("pistol")));
        } catch (IOException problem) {
            return null;
        }
    }

    /** Puts the copy back as the slot. False, with the slot untouched, if there is no whole copy. */
    static boolean restore(int slot) {
        File from = new File(folder(slot), "slot"), to = slotFolder(slot), fresh = new File(to.getPath() + ".restoring");
        if (!new File(from, "player.dat").isFile()) return false;
        try {
            delete(fresh);
            copy(from, fresh);
            delete(to);
            Files.move(fresh.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException problem) {
            System.out.println("[Doom Delver] the autosave couldn't be put back: " + problem);
            return false;
        }
    }

    /** Forgets the slot's copy: the player is somewhere with nothing to restart. */
    static void clear(int slot) {
        try {
            delete(folder(slot));
        } catch (IOException problem) {
            // A stale copy is never used: its key matches no map the player is in.
        }
    }

    static void copy(File from, File to) throws IOException {
        if (from.isDirectory()) {
            if (!to.isDirectory() && !to.mkdirs()) throw new IOException("can't make " + to);
            File[] inside = from.listFiles();
            if (inside == null) throw new IOException("can't list " + from);
            for (File f : inside) copy(f, new File(to, f.getName()));
        } else {
            Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void delete(File what) throws IOException {
        if (!what.exists()) return;
        if (what.isDirectory()) {
            File[] inside = what.listFiles();
            if (inside != null) for (File f : inside) delete(f);
        }
        Files.delete(what.toPath());
    }
}
