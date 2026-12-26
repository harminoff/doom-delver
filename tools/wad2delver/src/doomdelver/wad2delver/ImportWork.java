package doomdelver.wad2delver;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * What the windows under Mod Tools (java-src, doomdelver.tools) have done: importing maps, and everything else that
 * changes the My Maps mod ({@link MyMaps}). Each piece of work is a run of this class, in a process of its own on
 * Delver's own Java, because the converter uses the game's classes with stand-ins ({@link Offline}) that must not get
 * into the running game. It says how it goes in Mod Tools' own lines on its output (@progress, @done, @failed);
 * any other line goes to modtools-log.txt.
 *
 * usage: ImportWork MY_MAPS_FOLDER SETTINGS_FILE WORK...
 *   look FILE FOLDER    writes what is in a WAD (or the .zip or .pk3 holding one) into FOLDER: look.properties, a
 *                       picture of each map from above, and the text file that came with it
 *   import WAD MAP...   imports these maps, or all of them if none is named
 *   folder FOLDER       imports every map of every WAD, .zip and .pk3 in a folder
 *   level FILE NAME     adds a level made in DelvEdit
 *   update [SLOT...]    converts these maps again from their WADs, or all of them
 *   rename SLOT NAME
 *   order SLOT...       hangs the maps in this order
 *   remove SLOT...
 *   settings            does what the settings change in maps that are here already
 *   tidy                puts right what a run that was stopped left behind
 */
public final class ImportWork {
    /** What the settings file is asked for; the windows write it (doomdelver.tools.Settings). */
    private final Properties settings = new Properties();
    private final MyMaps myMaps;
    private final MyMaps.Log log = System.out::println;

    private ImportWork(File dir, File settingsFile) throws IOException {
        myMaps = new MyMaps(dir);
        if (settingsFile.isFile()) {
            try (InputStream in = Files.newInputStream(settingsFile.toPath())) {
                settings.load(in);
            }
        }
        myMaps.useSounds = on("sounds", false);
        myMaps.useMusic = on("music", false);
        myMaps.useTextures = on("textures", false);
        myMaps.useThinWalls = on("thinWalls", false);
        myMaps.useSprites = on("sprites", false);
        myMaps.useMonsterSprites = on("monsters", false);
        myMaps.useStatusBar = on("statusBar", false);
        myMaps.useNames = on("names", true);
        String game = settings.getProperty("gameWad", "");
        myMaps.musicWad = !game.isEmpty() && new File(game).isFile() ? Paths.get(game) : null;
        myMaps.steps = ImportWork::progress;
    }

    private boolean on(String key, boolean otherwise) {
        return Boolean.parseBoolean(settings.getProperty(key, String.valueOf(otherwise)));
    }

    private Converter.Options options() {
        Converter.Options o = new Converter.Options();
        o.lighting = settings.getProperty("lighting", "pools");
        return o;
    }

    private static void progress(double part, String doing) {
        System.out.println(String.format(Locale.ROOT, "@progress %.3f %s", part, line(doing)));
    }

    private static String line(String text) {
        return text == null ? "" : text.replaceAll("\\s+", " ").trim();
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        List<String> rest = Arrays.asList(args).subList(3, args.length);
        progress(-1, "Starting");
        try {
            // A look at a plain WAD writes nothing to My Maps, and makes no folder for it.
            if (args[2].equals("look") && rest.get(0).toLowerCase(Locale.ROOT).endsWith(".wad")) {
                System.out.println("@done " + line(new ImportWork(dir, new File(args[1])).run(args[2], rest)));
                return;
            }
            // Two pieces of work never write to My Maps at once: the later one waits.
            dir.mkdirs();
            try (RandomAccessFile file = new RandomAccessFile(new File(dir, "mymaps.lock"), "rw"); FileLock lock = lock(file)) {
                System.out.println("@done " + line(new ImportWork(dir, new File(args[1])).run(args[2], rest)));
            }
        } catch (IOException ex) {
            ex.printStackTrace(System.out);
            System.out.println("@failed " + line(sentence(why(ex))));
        }
    }

    private static FileLock lock(RandomAccessFile file) throws IOException, InterruptedException {
        for (;;) {
            FileLock lock = file.getChannel().tryLock();
            if (lock != null) return lock;
            progress(-1, "Waiting for the work before this one");
            Thread.sleep(500);
        }
    }

    private static String why(IOException ex) {
        String said = ex.getMessage() == null ? "" : ex.getMessage();
        if (ex instanceof java.nio.file.NoSuchFileException) return "There is no file " + said;
        if (ex instanceof java.nio.file.AccessDeniedException) return "Something else has this file open, or it may not be written to: " + said;
        if (said.isEmpty()) return "It could not be done (" + ex.getClass().getSimpleName() + ")";
        return said;
    }

    private static String sentence(String text) {
        String t = text.isEmpty() || text.split(" ")[0].contains(".") ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
        return t.endsWith(".") ? t : t + ".";
    }

    private String run(String work, List<String> args) throws IOException {
        if (work.equals("look")) return look(new File(args.get(0)), new File(args.get(1)));
        myMaps.ready();
        Set<Integer> slots = new TreeSet<>();
        switch (work) {
            case "import":
                soundsFirst();
                myMaps.importWad(myMaps.wadFrom(Paths.get(args.get(0))), args.subList(1, args.size()), options(), log);
                return myMaps.lastSummary;
            case "folder":
                soundsFirst();
                return folder(new File(args.get(0)));
            case "level":
                myMaps.importDelverLevel(Paths.get(args.get(0)), args.get(1), log);
                return "\"" + args.get(1) + "\" is in My Maps.";
            case "update":
                for (String n : args) slots.add(Integer.parseInt(n));
                soundsFirst();
                myMaps.update(slots.isEmpty() ? null : slots, options(), log);
                return myMaps.lastSummary;
            case "rename":
                myMaps.rename(Integer.parseInt(args.get(0)), args.get(1));
                return "It is called \"" + args.get(1) + "\" now.";
            case "order":
                List<Integer> order = new ArrayList<>();
                for (String n : args) order.add(Integer.parseInt(n));
                myMaps.order(order);
                return "The maps are in their new order.";
            case "remove":
                for (String n : args) slots.add(Integer.parseInt(n));
                int nth = 0;
                for (int slot : slots) {
                    progress(nth++ / (double) slots.size(), "Removing");
                    myMaps.remove(slot);
                }
                return slots.size() == 1 ? "The map is removed." : slots.size() + " maps are removed.";
            case "settings":
                return settings();
            case "tidy":
                return "My Maps is in order.";
            default:
                throw new IllegalArgumentException("unknown work " + work);
        }
    }

    /** With Doom sounds on and none here yet, they are taken from the Doom game's WAD. */
    private void soundsFirst() throws IOException {
        if (myMaps.useSounds && myMaps.musicWad != null && myMaps.soundCount() == 0) {
            log.line(myMaps.addSounds(myMaps.musicWad) + " Doom sounds taken from " + myMaps.musicWad.getFileName() + ".");
        }
    }

    private String folder(File folder) throws IOException {
        File[] files = folder.listFiles(f -> f.isFile() && f.getName().toLowerCase(Locale.ROOT).matches(".*\\.(wad|zip|pk3)"));
        if (files == null || files.length == 0) throw new IOException("there is no WAD, .zip or .pk3 in " + folder);
        Arrays.sort(files);
        int maps = 0, nth = 0;
        List<String> not = new ArrayList<>();
        for (File file : files) {
            double from = nth++ / (double) files.length;
            myMaps.steps = (part, doing) -> progress(from + part / files.length, file.getName() + ": " + doing);
            try {
                Path wad = myMaps.wadFrom(file.toPath());
                if (Wad.read(wad).mapNames().isEmpty()) throw new IOException("it has no maps");
                maps += myMaps.importWad(wad, new ArrayList<>(), options(), log);
                log.line(myMaps.lastSummary);
            } catch (IOException ex) {
                log.line(file.getName() + ": " + why(ex));
                not.add(file.getName());
            }
        }
        return maps + (maps == 1 ? " map" : " maps") + " from " + (files.length - not.size()) + " of " + files.length + " files."
                + (not.isEmpty() ? "" : " Nothing came of " + String.join(", ", not) + ": modtools-log.txt, in Delver's folder, says why.");
    }

    /**
     * What a setting changes at once, without converting a map again: the sprites, the sounds and the status bar are
     * the mod's own files, which every map uses. Says what the Doom game's WAD has.
     */
    private String settings() throws IOException {
        Path game = myMaps.musicWad;
        if (game == null) {
            myMaps.statusBar(null, null, log);
            myMaps.rewrite();
            return "The settings are kept.";
        }
        progress(0.1, "Reading " + game.getFileName());
        Wad wad = Wad.read(game);
        List<String> has = new ArrayList<>(), lacks = new ArrayList<>();
        boolean colours = wad.indexOf("PLAYPAL", 0) >= 0;
        (colours && wad.indexOf("TEXTURE1", 0) >= 0 ? has : lacks).add("textures");
        (colours && wad.indexOf("CLIPA0", 0) >= 0 ? has : lacks).add("sprites");
        (wad.indexOf("DSPISTOL", 0) >= 0 ? has : lacks).add("sounds");
        (wad.lumps.stream().anyMatch(l -> l.name.startsWith("D_")) ? has : lacks).add("music");
        (colours && wad.indexOf(StatusBarArt.FIRST, 0) >= 0 ? has : lacks).add("the status bar's face");
        if (has.isEmpty()) throw new IOException(game.getFileName() + " has none of Doom's textures, sprites or sounds: choose a Doom game's own WAD");
        progress(0.2, "Taking what the settings use from " + game.getFileName());
        if (myMaps.useSounds) log.line(myMaps.addSounds(game, true) + " Doom sounds taken from " + game.getFileName() + ".");
        if (myMaps.useSprites || myMaps.useMonsterSprites) log.line(myMaps.addSprites(game) + " sprites held.");
        progress(0.8, "Writing the maps' things");
        myMaps.statusBar(wad, null, log);
        myMaps.rewrite();
        return lacks.isEmpty() ? "The settings are kept. " + game.getFileName() + " has all they can use."
                : "The settings are kept. " + game.getFileName() + " has no " + String.join(" and no ", lacks) + ".";
    }

    // ---------------------------------------------------------------- a look into a WAD

    private String look(File chosen, File out) throws IOException {
        progress(-1, "Reading " + chosen.getName());
        out.mkdirs();
        File[] old = out.listFiles(File::isFile);
        if (old != null) for (File f : old) Files.deleteIfExists(f.toPath());
        Path path = myMaps.wadFrom(chosen.toPath());
        Wad wad = Wad.read(path);
        List<String> maps = wad.mapNames();
        if (maps.isEmpty()) throw new IOException(chosen.getName() + " has no maps");
        Properties look = new Properties();
        look.setProperty("wad", path.toAbsolutePath().toString());
        look.setProperty("game", String.valueOf(wad.isGame() && wad.indexOf("PLAYPAL", 0) >= 0));
        String title = Main.titleFromTextFile(path);
        if (title != null) look.setProperty("title", line(title));
        look.setProperty("maps", String.join("\n", maps));
        byte[] text = textFile(path);
        if (text != null) Files.write(new File(out, "text.txt").toPath(), new String(text, StandardCharsets.ISO_8859_1).getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < maps.size(); i++) {
            progress(i / (double) maps.size(), "Reading " + maps.get(i));
            String name = MapNames.of(wad, path.getFileName().toString(), maps.get(i));
            if (name != null) look.setProperty("name." + i, line(name));
            try {
                picture(DoomMap.read(wad, maps.get(i)), new File(out, "map-" + i + ".png"));
            } catch (IOException | RuntimeException unreadable) {
                log.line(maps.get(i) + ": no picture (" + unreadable + ")");
            }
        }
        try (OutputStream to = Files.newOutputStream(new File(out, "look.properties").toPath())) {
            look.store(to, null);
        }
        return maps.size() == 1 ? "It has 1 map." : "It has " + maps.size() + " maps.";
    }

    /** The idgames-style text file next to the WAD (same name, .txt), or null. */
    private static byte[] textFile(Path wadPath) {
        String name = wadPath.getFileName().toString().replaceFirst("(?i)\\.wad$", "") + ".txt";
        try (Stream<Path> files = Files.list(wadPath.toAbsolutePath().getParent())) {
            Path txt = files.filter(x -> x.getFileName().toString().equalsIgnoreCase(name)).findFirst().orElse(null);
            return txt == null ? null : Files.readAllBytes(txt);
        } catch (IOException none) {
            return null;
        }
    }

    /** A map from above, drawn from its own lines as Doom's automap draws them, north at the top: no converting. */
    private static void picture(DoomMap map, File out) throws IOException {
        int w = 192, h = 256, margin = 8;
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(0x14141a));
        g.fillRect(0, 0, w, h);
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (DoomMap.Line l : map.lines) {
            for (int v : new int[] {l.v1, l.v2}) {
                minX = Math.min(minX, map.vx[v]);
                maxX = Math.max(maxX, map.vx[v]);
                minY = Math.min(minY, map.vy[v]);
                maxY = Math.max(maxY, map.vy[v]);
            }
        }
        double s = Math.min((w - 2 * margin) / Math.max(1, maxX - minX), (h - 2 * margin) / Math.max(1, maxY - minY));
        double ox = (w - s * (maxX - minX)) / 2 - s * minX, oy = (h + s * (maxY - minY)) / 2 + s * minY;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(1.4f));
        // Walls last, over the steps and the changes of ceiling.
        for (int walls = 0; walls < 2; walls++) {
            for (DoomMap.Line l : map.lines) {
                boolean wall = l.front == DoomMap.NO_SIDE || l.back == DoomMap.NO_SIDE;
                if (wall != (walls == 1)) continue;
                Color colour = new Color(0xd8574a);
                if (!wall) {
                    DoomMap.Sector a = map.sectors[map.sides[l.front].sector], b = map.sectors[map.sides[l.back].sector];
                    if (l.special != 0) colour = new Color(0xe0a63c);
                    else if (a.floor != b.floor) colour = new Color(0x8a6a4a);
                    else if (a.ceiling != b.ceiling) colour = new Color(0x6f6f52);
                    else continue;
                }
                g.setColor(colour);
                g.draw(new java.awt.geom.Line2D.Double(ox + s * map.vx[l.v1], oy - s * map.vy[l.v1], ox + s * map.vx[l.v2], oy - s * map.vy[l.v2]));
            }
        }
        for (DoomMap.Thing t : map.things) {
            if (t.type != 1) continue;
            g.setColor(new Color(0x58e05c));
            g.fillOval((int) (ox + s * t.x) - 3, (int) (oy - s * t.y) - 3, 7, 7);
        }
        g.dispose();
        javax.imageio.ImageIO.write(image, "png", out);
    }
}
