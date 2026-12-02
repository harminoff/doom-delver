package doomdelver.wad2delver;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.prefs.Preferences;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Switches code mods on in Delver, for Doom Delver's status bar (its java folder, built from java-src).
 *
 * Delver 1.08 only loads data, art and shaders from mods. The code mod loader is two small classes added to
 * delver.jar, one of which becomes the game's starting point: it fills in a hook the game still has, and from
 * then on every switched-on mod's "java" folder is loaded as code. No class of the game is changed, and the
 * untouched jar is kept beside it as delver.jar.original. It is the loader Delver HD's app installs (the
 * source in delvermods/loader is a copy of the Delver Texture Mods repo's tools/modloader/src; keep it the
 * same), done the same way, so the two never fight: a loader already there, from either, is left alone.
 *
 * The importer runs with delver.jar open, so it can't change that file itself. It starts this class as a
 * helper on its own and closes; the helper waits for the jar to be free, adds the loader, and opens the
 * importer again (see {@link #main}).
 */
final class CodeMods {
    static final String LOADER_MAIN = "delvermods.loader.Boot";
    static final String[] LOADER_CLASSES = {"delvermods/loader/Boot.class", "delvermods/loader/Loader.class"};
    /** Where the helper leaves word of how it went, for the importer to show when it opens again. */
    static final String NOTE = "codeModsNote";

    private CodeMods() {}

    static File jar(File game) {
        return new File(game, "delver.jar");
    }

    static File backup(File game) {
        return new File(game, "delver.jar.original");
    }

    /** Whether a code mod loader (this one or Delver HD's) is the game's starting point. */
    static boolean installed(File game) {
        try {
            return LOADER_MAIN.equals(mainClassOf(jar(game)));
        } catch (IOException unreadable) {
            return false;
        }
    }

    private static String mainClassOf(File jar) throws IOException {
        try (JarFile opened = new JarFile(jar)) {
            Manifest manifest = opened.getManifest();
            return manifest == null ? null : manifest.getMainAttributes().getValue(Attributes.Name.MAIN_CLASS);
        }
    }

    /**
     * Adds the loader to delver.jar, keeping the untouched jar as delver.jar.original. Does nothing when a loader
     * is already in. Throws if the jar can't be replaced (the game, or this importer, has it open).
     */
    static void install(File game) throws IOException {
        if (installed(game)) return;
        File jar = jar(game), backup = backup(game);
        if (!jar.isFile()) throw new IOException("delver.jar not found in " + game);
        String gameMain = mainClassOf(jar);
        if (gameMain == null) throw new IOException("delver.jar has no starting point; use Steam's 'verify integrity of game files' and try again");
        // The jar as it is now is the game's own (perhaps newer than an old backup, after an update).
        File work = new File(game, "delver.jar.new");
        try (ZipInputStream in = new ZipInputStream(new FileInputStream(jar));
             ZipOutputStream out = new ZipOutputStream(new FileOutputStream(work))) {
            Manifest manifest = null;
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                String name = entry.getName();
                if (name.equalsIgnoreCase("META-INF/MANIFEST.MF")) {
                    manifest = new Manifest(in);
                    continue;
                }
                if (name.startsWith("delvermods/loader/")) continue;
                out.putNextEntry(new ZipEntry(name));
                copy(in, out);
                out.closeEntry();
            }
            if (manifest == null) manifest = new Manifest();
            manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
            manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, LOADER_MAIN);
            out.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            manifest.write(out);
            out.closeEntry();
            for (String path : LOADER_CLASSES) {
                out.putNextEntry(new ZipEntry(path));
                out.write(bytes(path));
                out.closeEntry();
            }
        } catch (IOException failed) {
            Files.deleteIfExists(work.toPath());
            throw failed;
        }
        // The backup first, then the swap: if the swap fails the game is as it was.
        Files.copy(jar.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
        try {
            Files.move(work.toPath(), jar.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException held) {
            Files.deleteIfExists(work.toPath());
            throw new IOException("delver.jar is in use. Close Delver (and any tool working on the game), then try again.");
        }
    }

    /** The loader's classes, as built into this importer. */
    private static byte[] bytes(String path) throws IOException {
        try (InputStream in = CodeMods.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) throw new IOException("the importer is missing " + path);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            copy(in, bytes);
            return bytes.toByteArray();
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[1 << 16];
        for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
    }

    /**
     * Starts the helper that adds the loader once this importer has closed, and opens the importer again
     * afterwards with the same Java and class path. The caller then closes the importer.
     */
    static void installAfterExit(File game) throws IOException {
        String javaHome = System.getProperty("java.home");
        File javaw = new File(javaHome, "bin" + File.separator + "javaw.exe");
        if (!javaw.isFile()) javaw = new File(javaHome, "bin" + File.separator + "java");
        String classPath = System.getProperty("java.class.path");
        // The helper only needs this importer's own jar (and so leaves delver.jar free).
        String own;
        try {
            own = new File(CodeMods.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
        } catch (Exception ex) {
            throw new IOException("can't find the importer's own jar: " + ex.getMessage());
        }
        List<String> command = new ArrayList<>();
        command.add(javaw.getPath());
        command.add("-cp");
        command.add(own);
        command.add(CodeMods.class.getName());
        command.add(game.getAbsolutePath());
        command.add(classPath);
        new ProcessBuilder(command).start();
    }

    /**
     * usage: CodeMods GAME_DIR CLASS_PATH
     * The helper: waits up to half a minute for delver.jar to be free, adds the loader, leaves word of how it went
     * for the importer, and opens the importer again with CLASS_PATH.
     */
    public static void main(String[] args) throws Exception {
        File game = new File(args[0]);
        String classPath = args[1];
        Preferences prefs = Preferences.userRoot().node("doomdelver/importer");
        String note;
        IOException last = null;
        for (int i = 0; i < 60 && !installed(game); i++) {
            try {
                install(game);
            } catch (IOException held) {
                last = held;
                Thread.sleep(500);
            }
        }
        if (installed(game)) {
            note = "Code mods are on: Doom's status bar shows in place of Delver's health bar from the next time you start Delver. "
                    + "The untouched game is kept as delver.jar.original.";
        } else {
            note = "Couldn't switch code mods on" + (last == null ? "." : ": " + last.getMessage())
                    + " Doom's status bar needs them; tick it again once Delver is closed.";
        }
        prefs.put(NOTE, note);
        prefs.flush();
        String javaHome = System.getProperty("java.home");
        File javaw = new File(javaHome, "bin" + File.separator + "javaw.exe");
        if (!javaw.isFile()) javaw = new File(javaHome, "bin" + File.separator + "java");
        // By name: this helper runs without the game's classes, which the importer needs.
        new ProcessBuilder(javaw.getPath(), "-cp", classPath, "doomdelver.wad2delver.Importer", game.getAbsolutePath()).start();
    }
}
