package delvermods.loader;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.game.ModManager;
import com.interrupt.dungeoneer.scripting.ScriptingApi;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;

/**
 * Loads compiled Java from enabled mods.
 *
 * A mod's "java" folder is put on the game's own class path, so its classes can be named anywhere the
 * game takes a class name (entities.dat and so on) and are found when a save is read back. If the
 * folder has a main.txt, each class named in it (one a line) is created once and, if it is a Runnable,
 * run. Nothing is sandboxed: a code mod can do whatever the game can.
 */
public final class Loader implements ScriptingApi {
    private static final String FOLDER = "java";
    private static final Set<String> added = new HashSet<String>();
    private static boolean logStarted;

    @Override
    public void loadScripts(ModManager mods) {
        Array<FileHandle> folders = mods.getFileInAllMods(FOLDER);
        if (!logStarted) log("Code mods are on; " + folders.size + " enabled mod(s) have a java folder.", null);
        for (FileHandle folder : folders) {
            File directory = folder.file().getAbsoluteFile();
            if (!directory.isDirectory()) continue;
            String key = directory.getPath();
            // The game makes its list of mods more than once; each folder is loaded the first time only.
            if (!added.add(key)) continue;
            try {
                addToClassPath(directory);
                log("Loaded code from " + key, null);
            } catch (Throwable problem) {
                log("Could not load code from " + key, problem);
                continue;
            }
            runMains(directory);
        }
    }

    private static void addToClassPath(File directory) throws Exception {
        ClassLoader system = ClassLoader.getSystemClassLoader();
        if (!(system instanceof URLClassLoader)) {
            throw new IllegalStateException("this Java can't take new folders on its class path (Delver's own Java 8 can)");
        }
        Method addUrl = URLClassLoader.class.getDeclaredMethod("addURL", URL.class);
        addUrl.setAccessible(true);
        addUrl.invoke(system, directory.toURI().toURL());
    }

    private static void runMains(File directory) {
        File list = new File(directory, "main.txt");
        if (!list.isFile()) return;
        String[] lines;
        try {
            lines = new String(java.nio.file.Files.readAllBytes(list.toPath()), "UTF-8").split("\\r?\\n");
        } catch (Throwable problem) {
            log("Could not read " + list, problem);
            return;
        }
        for (String line : lines) {
            String name = line.trim();
            if (name.isEmpty() || name.startsWith("#")) continue;
            try {
                Object main = Class.forName(name).newInstance();
                if (main instanceof Runnable) ((Runnable) main).run();
                log("Started " + name, null);
            } catch (Throwable problem) {
                log("Could not start " + name, problem);
            }
        }
    }

    /** Written to the console and to modloader-log.txt beside the game, which starts afresh each run. */
    public static synchronized void log(String message, Throwable problem) {
        System.out.println("[modloader] " + message + (problem == null ? "" : ": " + problem));
        try {
            PrintWriter out = new PrintWriter(new FileWriter("modloader-log.txt", logStarted));
            try {
                if (!logStarted) out.println("Delver code mod loader, " + new Date());
                out.println(message);
                if (problem != null) problem.printStackTrace(out);
            } finally {
                out.close();
            }
            logStarted = true;
        } catch (Throwable ignored) {
            // The game's folder may not be writable; the console line above is enough.
        }
    }
}
