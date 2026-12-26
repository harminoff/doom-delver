package doomdelver.tools;

import harminoff.modtools.ModTools;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.prefs.Preferences;

/**
 * How imported maps look and sound, as the player has chosen: {@value #FILE} in Delver's folder, which the work
 * (doomdelver.wad2delver.ImportWork) reads too. The first time, what was chosen in the importer that had a window of
 * its own is taken over from where that kept it.
 */
final class Settings {
    static final String FILE = "doomdelver-settings.txt";
    /** The ones that are on or off, all off to begin with but the names. */
    static final String[] SWITCHES = {"textures", "thinWalls", "sprites", "monsters", "sounds", "music", "statusBar", "names"};
    private static Properties held;

    private Settings() {
    }

    static File file() {
        return new File(FILE).getAbsoluteFile();
    }

    private static Properties all() {
        if (held != null) return held;
        held = new Properties();
        if (file().isFile()) {
            try (InputStream in = Files.newInputStream(file().toPath())) {
                held.load(in);
            } catch (Exception unreadable) {
                ModTools.log("Doom Delver's settings could not be read", unreadable);
            }
        } else {
            fromOldImporter();
        }
        return held;
    }

    private static void fromOldImporter() {
        try {
            if (!Preferences.userRoot().nodeExists("doomdelver/importer")) return;
            Preferences old = Preferences.userRoot().node("doomdelver/importer");
            for (String key : SWITCHES) if (old.get(key, null) != null) held.setProperty(key, old.get(key, null));
            for (String key : new String[] {"lighting", "gameWad"}) if (old.get(key, null) != null) held.setProperty(key, old.get(key, null));
        } catch (Exception none) {
            // Then they start as for anybody.
        }
    }

    static String get(String key, String otherwise) {
        return all().getProperty(key, otherwise);
    }

    static boolean on(String key) {
        return Boolean.parseBoolean(get(key, String.valueOf(key.equals("names"))));
    }

    static void set(String key, String value) {
        all().setProperty(key, value);
        write();
    }

    /** Also before a piece of work is started, so that there is a file for it to read. */
    static void write() {
        File file = file(), whole = new File(file.getPath() + ".new");
        try {
            try (OutputStream out = Files.newOutputStream(whole.toPath())) {
                all().store(out, "How Doom Delver's imported maps look and sound (Mod Tools, on Delver's main menu)");
            }
            Files.move(whole.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException problem) {
            ModTools.log("Doom Delver's settings could not be kept", problem);
        }
    }

    /** The Doom game's WAD the player chose, or null if none is, or it has gone. */
    static File gameWad() {
        String path = get("gameWad", "");
        return !path.isEmpty() && new File(path).isFile() ? new File(path) : null;
    }

    /** Whether something is on that comes out of a Doom game's WAD. */
    static boolean wantsGameWad() {
        for (String key : SWITCHES) if (!key.equals("names") && !key.equals("thinWalls") && on(key)) return true;
        return false;
    }
}
