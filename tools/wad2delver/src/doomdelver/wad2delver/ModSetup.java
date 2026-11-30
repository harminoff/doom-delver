package doomdelver.wad2delver;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gets Delver ready to play Doom Delver: switches on the mods it needs in the game's own list of mods and
 * starts the game, as the Delver HD app does for Delver HD. Nothing here shows a window.
 *
 * Delver keeps its list in save/modslist.dat ("modsEnabled": mod -> true/false; a mod with no line is on). A
 * mod in the game's mods folder is named "mods/NAME", a Workshop one by its full folder path. The game reads
 * the list as it starts and writes it back while it runs, so it is only changed while Delver is closed.
 *
 * usage (a dry run, for testing): ModSetup DELVER_FOLDER [LIST_FILE] [--keep-hd] [--apply]
 */
final class ModSetup {
    /** Doom Delver's own Steam Workshop item. */
    static final String WORKSHOP_ID = "3845461548";

    final File gameDir;
    /** The Doom Delver this importer belongs to, or null if it can't be told. */
    final File thisMod;
    private final File list;

    ModSetup(File gameDir, File thisMod) {
        this(gameDir, thisMod, new File(gameDir, "save/modslist.dat"));
    }

    ModSetup(File gameDir, File thisMod, File list) {
        this.gameDir = gameDir;
        this.thisMod = thisMod;
        this.list = list;
    }

    // ---------------------------------------------------------------- the mods there are

    /** A mod Delver can see: how its list names it, where it is, and what it is. */
    static final class Mod {
        final String key;
        final File folder;
        final String title;

        Mod(String key, File folder, String title) {
            this.key = key;
            this.folder = folder;
            this.title = title;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    /** Where Steam keeps this game's Workshop mods, or null if this isn't Steam's copy. */
    File workshop() {
        File apps = gameDir.getAbsoluteFile().getParentFile() == null ? null : gameDir.getAbsoluteFile().getParentFile().getParentFile();
        File id = new File(gameDir, "steam_appid.txt");
        if (apps == null || !apps.getName().equalsIgnoreCase("steamapps")) return null;
        String number = "249630";
        try {
            if (id.isFile()) number = new String(Files.readAllBytes(id.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException ignored) {
            // Delver's number, as on Steam
        }
        File folder = new File(apps, "workshop/content/" + number);
        return folder.isDirectory() ? folder : null;
    }

    /** Every mod in the game's mods folder and the Workshop folder. */
    List<Mod> mods() {
        List<Mod> all = new ArrayList<>();
        File[] local = new File(gameDir, "mods").listFiles(File::isDirectory);
        if (local != null) {
            Arrays.sort(local);
            for (File f : local) all.add(new Mod("mods/" + f.getName(), f, nameOf(f)));
        }
        File shared = workshop();
        File[] items = shared == null ? null : shared.listFiles(File::isDirectory);
        if (items != null) {
            Arrays.sort(items);
            for (File f : items) {
                String name = nameOf(f);
                all.add(new Mod(keyOf(f.getAbsolutePath()), f, name.equals(f.getName()) ? "Workshop item " + name : name));
            }
        }
        return all;
    }

    /** The title in a mod's modInfo.json, or its folder's name. */
    static String nameOf(File folder) {
        File info = new File(folder, "modInfo.json");
        if (info.isFile()) {
            try {
                Matcher title = Pattern.compile("title\\s*:\\s*(?:\"([^\"]*)\"|([^,}\\r\\n]*))").matcher(read(info));
                if (title.find()) {
                    String name = (title.group(1) != null ? title.group(1) : title.group(2)).trim();
                    if (!name.isEmpty()) return name;
                }
            } catch (IOException unreadable) {
                // its folder's name will do
            }
        }
        return folder.getName();
    }

    /** A Workshop folder's key as the list already spells it, or as Delver writes it. */
    private String keyOf(String path) {
        for (String k : switches().keySet()) if (plain(k).equals(plain(path))) return k;
        return path;
    }

    static boolean isDoomDelver(File mod) {
        return new File(mod, "importer/DoomDelverImporter.jar").isFile();
    }

    static boolean isDelverHd(File mod) {
        return new File(mod, "java/hddelver/Main.class").isFile();
    }

    /** The copy of Doom Delver that is this importer's own, as the game sees it (following links). */
    Mod ownCopy(List<Mod> mods) {
        if (thisMod != null) {
            String mine = real(thisMod);
            for (Mod m : mods) if (real(m.folder).equals(mine)) return m;
        }
        // Not run from a copy the game has: the Workshop copy if subscribed, else the first local one.
        Mod fallback = null;
        for (Mod m : mods) {
            if (!isDoomDelver(m.folder)) continue;
            if (m.folder.getName().equals(WORKSHOP_ID)) return m;
            if (fallback == null) fallback = m;
        }
        return fallback;
    }

    private static String real(File f) {
        try {
            return plain(f.toPath().toRealPath().toString());
        } catch (IOException ex) {
            return plain(f.getAbsolutePath());
        }
    }

    // ---------------------------------------------------------------- what to change

    /** One line of the list to set, and why. */
    static final class Change {
        final Mod mod;
        final boolean on;
        final String why;

        Change(Mod mod, boolean on, String why) {
            this.mod = mod;
            this.on = on;
            this.why = why;
        }

        @Override
        public String toString() {
            return (on ? "switch on " : "switch off ") + mod.title + " (" + why + ")";
        }
    }

    /** What playing Doom Delver needs: the changes to make, and the mods it needs that aren't there. */
    static final class Plan {
        final List<Change> changes = new ArrayList<>();
        final List<String> missing = new ArrayList<>();
        Mod doomDelver, hd;
        boolean hdOn;
        /** Post processing is to be switched off: it is set to Delver HD's filter, and Delver HD is going off. */
        boolean hdFilterOff;

        boolean ready() {
            return changes.isEmpty() && missing.isEmpty() && !hdFilterOff;
        }
    }

    /**
     * One mod as the importer's list shows it: whether it will be on, whether the player may change that
     * (locked: always on, or always off, for Doom Delver), and a word on what it is.
     */
    static final class Entry {
        final Mod mod;
        final boolean on;
        /** Null: the player chooses. TRUE: kept on, Doom Delver needs it. FALSE: kept off, it would get in the way. */
        final Boolean locked;
        final String note;

        Entry(Mod mod, boolean on, Boolean locked, String note) {
            this.mod = mod;
            this.on = on;
            this.locked = locked;
            this.note = note;
        }
    }

    /**
     * Every mod, as it will be for Doom Delver: the ones it needs on, other copies of Doom Delver off, and the
     * rest as the player has chosen here ({@code wanted}: key -> on) or else as the game's list has them. Delver
     * HD's own extras (made by its app) follow Delver HD: off without it, since nothing else uses them.
     */
    List<Entry> entries(Map<String, Boolean> wanted) {
        List<Mod> mods = mods();
        Map<String, Boolean> now = switches();
        Mod own = ownCopy(mods);
        Map<String, String> needed = new LinkedHashMap<>();
        if (own != null) needed.put(own.key, "This importer's Doom Delver");
        for (Mod m : mods) if (m.key.equals("mods/" + MyMaps.FOLDER)) needed.put(m.key, "Your imported maps");
        for (RequiredMods.Mod r : RequiredMods.ALL) {
            for (Mod m : mods) {
                if (m.folder.getName().equals(r.workshopId) && !m.key.startsWith("mods/")) needed.put(m.key, "Doom Delver needs it for " + r.usedFor);
            }
        }
        Mod hd = hdIn(mods);
        boolean hdOn = hd != null && choice(wanted, now, hd.key);
        List<Entry> out = new ArrayList<>();
        for (Mod m : mods) {
            String why = needed.get(m.key);
            if (why != null) out.add(new Entry(m, true, Boolean.TRUE, why));
            else if (isDoomDelver(m.folder)) out.add(new Entry(m, false, Boolean.FALSE, "Another copy of Doom Delver: it would replace this one"));
            else if (isDelverHd(m.folder)) {
                boolean used = hd == m;
                out.add(new Entry(m, used ? hdOn : false, used ? null : Boolean.FALSE,
                        used ? "Delver HD: its look and screen filter" : "Another copy of Delver HD, which the game doesn't use"));
            } else if (madeForHd(m.folder)) {
                out.add(new Entry(m, hdOn && choice(wanted, now, m.key), hdOn ? null : Boolean.FALSE,
                        hdOn ? "Made by the Delver HD app; only Delver HD uses it" : "Only Delver HD uses it: off while Delver HD is off"));
            } else {
                out.add(new Entry(m, choice(wanted, now, m.key), null, null));
            }
        }
        return out;
    }

    /** The Delver HD the game uses: a Workshop copy if there is one (the game loads it after its own folder). */
    private static Mod hdIn(List<Mod> mods) {
        Mod hd = null;
        for (Mod m : mods) {
            if (!isDelverHd(m.folder)) continue;
            if (hd == null || !m.key.startsWith("mods/")) hd = m;
        }
        return hd;
    }

    private static boolean choice(Map<String, Boolean> wanted, Map<String, Boolean> now, String key) {
        Boolean w = wanted == null ? null : wanted.get(key);
        return w != null ? w : on(now, key);
    }

    /** What getting Delver ready for Doom Delver changes, with the player's choices ({@code wanted}, may be null). */
    Plan plan(Map<String, Boolean> wanted) {
        Plan p = new Plan();
        List<Mod> mods = mods();
        Map<String, Boolean> now = switches();
        p.doomDelver = ownCopy(mods);
        if (p.doomDelver == null) p.missing.add("Doom Delver itself (subscribe to it on the Steam Workshop)");
        for (RequiredMods.Mod r : RequiredMods.ALL) {
            boolean found = false;
            for (Mod m : mods) found |= m.folder.getName().equals(r.workshopId) && !m.key.startsWith("mods/");
            if (!found) p.missing.add(r.title + " (Steam Workshop item " + r.workshopId + ": subscribe to it)");
        }
        p.hd = hdIn(mods);
        p.hdOn = p.hd != null && on(now, p.hd.key);
        for (Entry e : entries(wanted)) {
            if (on(now, e.mod.key) == e.on) continue;
            String why = e.note != null ? e.note : "you chose it";
            p.changes.add(new Change(e.mod, e.on, why));
        }
        // Delver HD's screen filter: without Delver HD the game can't find it and draws the screen magenta.
        boolean hdWillBeOn = false;
        for (Entry e : entries(wanted)) if (e.mod == p.hd || (p.hd != null && e.mod.key.equals(p.hd.key))) hdWillBeOn = e.on;
        p.hdFilterOff = !hdWillBeOn && hdFilterChosen();
        return p;
    }

    /** A mod the Delver HD app made for Delver HD: its about.txt says so. */
    static boolean madeForHd(File mod) {
        if (isDelverHd(mod)) return false;
        File about = new File(mod, "about.txt");
        try {
            if (!about.isFile()) return false;
            String text = new String(Files.readAllBytes(about.toPath()), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
            return text.contains("delverhd app") || text.contains("hd delver uses");
        } catch (IOException ex) {
            return false;
        }
    }

    /** The game's options, beside its list of mods in its save folder. */
    private File options() {
        return new File(list.getParentFile(), "options.txt");
    }

    /** Post processing is on with Delver HD's filter, which only Delver HD has. */
    boolean hdFilterChosen() {
        try {
            if (!options().isFile()) return false;
            String text = read(options());
            return text.matches("(?s).*\"enablePostProcessing\"\\s*:\\s*true.*")
                    && text.matches("(?is).*\"postProcessFilter\"\\s*:\\s*\"?post_filter_hd\"?.*");
        } catch (IOException ex) {
            return false;
        }
    }

    // ---------------------------------------------------------------- the list itself

    /** The game treats a mod with no line as switched on. */
    private static boolean on(Map<String, Boolean> switches, String key) {
        for (Map.Entry<String, Boolean> e : switches.entrySet()) if (plain(e.getKey()).equals(plain(key))) return e.getValue();
        return true;
    }

    /** Every line of the game's list: the mod as the list names it, and whether it is on. */
    Map<String, Boolean> switches() {
        Map<String, Boolean> switches = new LinkedHashMap<>();
        try {
            if (!list.isFile()) return switches;
            Matcher line = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*(true|false)").matcher(read(list));
            while (line.find()) switches.put(line.group(1).replace("\\\\", "\\"), line.group(2).equals("true"));
        } catch (IOException unreadable) {
            // as if there were no list: everything on
        }
        return switches;
    }

    void apply(Plan p) throws IOException {
        for (Change c : p.changes) setEnabled(c.mod.key, c.on);
        if (p.hdFilterOff) {
            // Delver HD's app sets this on again (with its filter) when Delver HD is switched back on there.
            String text = read(options());
            write(options(), withValue(text, "^\\s*\\{", "\"enablePostProcessing\"", "false", ""));
        }
    }

    void setEnabled(String key, boolean enabled) throws IOException {
        String quoted = "\"" + key.replace("\\", "\\\\") + "\"";
        if (!list.isFile()) {
            if (enabled) return;
            list.getParentFile().mkdirs();
            write(list, "{\n\"modsEnabled\": {\n    " + quoted + ": false\n}\n}");
            return;
        }
        String before = read(list);
        String after = withValue(before, "\"modsEnabled\"\\s*:\\s*\\{", quoted, String.valueOf(enabled), "    ");
        if (!after.equals(before)) write(list, after);
    }

    /**
     * Sets "key": value in the game's own loose JSON: replaces the value where the key is (spelled either way
     * round in its slashes' case), and otherwise adds a line just inside the brace the opening pattern ends with.
     */
    private static String withValue(String text, String opening, String key, String value, String indent) throws IOException {
        Matcher present = Pattern.compile("(" + Pattern.quote(key) + "\\s*:\\s*)(\"[^\"]*\"|[^,\\s}]+)", Pattern.CASE_INSENSITIVE).matcher(text);
        if (present.find()) return text.substring(0, present.start(2)) + value + text.substring(present.end(2));
        Matcher brace = Pattern.compile(opening).matcher(text);
        if (!brace.find()) throw new IOException("Delver's list of mods is not laid out as expected; nothing was changed");
        int at = brace.end();
        boolean empty = text.substring(at).trim().startsWith("}");
        return text.substring(0, at) + "\n" + indent + key + ": " + value + (empty ? "" : ",") + text.substring(at);
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static void write(File f, String text) throws IOException {
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    static String plain(String path) {
        return path == null ? "" : path.replace('\\', '/').toLowerCase(Locale.ROOT).trim();
    }

    // ---------------------------------------------------------------- the game as it runs

    /**
     * The process numbers of Delver running from this folder (Windows; elsewhere none are found). The game
     * runs as Java ("javaw -jar delver.jar"), started by Steam or delver.exe, so it is found by its command line.
     */
    List<Long> running() {
        List<Long> found = new ArrayList<>();
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) return found;
        try {
            String script = "Get-CimInstance Win32_Process -Filter \"Name='javaw.exe' OR Name='java.exe' OR Name='delver.exe'\" | "
                    + "ForEach-Object { '' + $_.ProcessId + '|' + $_.ExecutablePath + '|' + $_.CommandLine }";
            String encoded = java.util.Base64.getEncoder().encodeToString(script.getBytes("UTF-16LE"));
            Process ps = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded)
                    .redirectErrorStream(true).start();
            ps.getOutputStream().close();
            BufferedReader in = new BufferedReader(new InputStreamReader(ps.getInputStream(), StandardCharsets.UTF_8));
            String here = plain(gameDir.getAbsolutePath());
            Pattern game = Pattern.compile("-jar\\s+\"?" + Pattern.quote(here + "/delver.jar") + "\"?(\\s.*)?$");
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                String[] parts = line.split("\\|", 3);
                if (parts.length < 3) continue;
                String exe = plain(parts[1]), command = plain(parts[2]);
                if (!exe.equals(here + "/delver.exe") && !game.matcher(command).find()) continue;
                try {
                    found.add(Long.valueOf(parts[0].trim()));
                } catch (NumberFormatException odd) {
                    // not a line about a process
                }
            }
            ps.waitFor();
        } catch (Exception unknown) {
            // as if it weren't running
        }
        return found;
    }

    /** Asks the game to close, as its window's close button does; forced, it is ended at once. */
    void stop(List<Long> processes, boolean forced) {
        for (Long pid : processes) {
            List<String> command = new ArrayList<>(Arrays.asList("taskkill", "/T", "/PID", String.valueOf(pid)));
            if (forced) command.add(1, "/F");
            try {
                new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.to(new File("NUL"))).start().waitFor();
            } catch (Exception ignored) {
                // it may have closed already
            }
        }
    }

    /** Starts the game: through Steam when this is Steam's copy (so Workshop mods load), else its own way. */
    void launch() throws IOException {
        ProcessBuilder start;
        if (workshop() != null) start = new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", "steam://rungameid/249630");
        else if (new File(gameDir, "delver.exe").isFile()) start = new ProcessBuilder(new File(gameDir, "delver.exe").getPath());
        else {
            File java = new File(gameDir, "jre-x64-windows/bin/javaw.exe");
            start = new ProcessBuilder(java.isFile() ? java.getPath() : "javaw", "-jar", "delver.jar");
        }
        start.directory(gameDir).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.to(new File("NUL"))).start();
    }

    // ---------------------------------------------------------------- a dry run from the command line

    public static void main(String[] args) throws Exception {
        File game = new File(args[0]);
        File listFile = args.length > 1 && !args[1].startsWith("--") ? new File(args[1]) : new File(game, "save/modslist.dat");
        boolean apply = Arrays.asList(args).contains("--apply");
        File mod = new File(game, "mods/DoomDelver-BACKUP");
        ModSetup setup = new ModSetup(game, mod.isDirectory() ? mod : null, listFile);
        Map<String, Boolean> wanted = new LinkedHashMap<>();
        Mod hd = hdIn(setup.mods());
        if (hd != null && Arrays.asList(args).contains("--hd-on")) wanted.put(hd.key, true);
        if (hd != null && Arrays.asList(args).contains("--hd-off")) wanted.put(hd.key, false);
        for (Entry e : setup.entries(wanted)) {
            System.out.printf("  [%s]%s %s%s%n", e.on ? "x" : " ", e.locked == null ? "  " : e.locked ? " +" : " -", e.mod.title,
                    e.note == null ? "" : "  -- " + e.note);
        }
        Plan p = setup.plan(wanted);
        System.out.println("Doom Delver: " + (p.doomDelver == null ? "none" : p.doomDelver.key) + "; filter off: " + p.hdFilterOff);
        for (Change c : p.changes) System.out.println("  " + c);
        for (String m : p.missing) System.out.println("  missing: " + m);
        System.out.println("running: " + setup.running());
        if (apply) {
            setup.apply(p);
            System.out.println("applied; ready now: " + setup.plan(wanted).ready());
        }
    }
}
