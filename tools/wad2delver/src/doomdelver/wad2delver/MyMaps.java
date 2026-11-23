package doomdelver.wad2delver;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.interrupt.dungeoneer.editor.EditorMarker;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.generator.GenInfo;
import com.interrupt.dungeoneer.serializers.KryoSerializer;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * A player's "My Maps" mod: a separate local mod (normally {@code <Delver>/mods/DoomDelver-MyMaps}) holding maps
 * the player imported, either converted from a PWAD (their own or community-made) or made in DelvEdit.
 *
 * Doom Delver's hub reserves {@link HubBuilder#MY_MAPS_SLOTS} slots: hidden warps to levels/mymaps-NN.bin, and a
 * placeholder for a "MY MAPS" board (entity {@value HubBuilder#MY_MAPS_CATEGORY}/{@value HubBuilder#MY_MAPS_BOARD}).
 * This class fills them: it writes the slot levels, the board (data/entities.dat, which the game merges across
 * mods), its menu (data/mymaps.json, an Ink story whose choices fire the slots' warps) and a list of what is
 * in each slot (data/mymaps-list.json). None of these names exist in Doom Delver itself, so the Workshop copy
 * of Doom Delver loading later can't replace them.
 *
 * Game data files (IWADs) are refused, as everywhere in wad2delver.
 */
public final class MyMaps {
    public static final String FOLDER = "DoomDelver-MyMaps";
    static final String MENU_FILE = "mymaps.json";
    static final String LIST_FILE = "data/mymaps-list.json";

    /** What one slot holds. */
    public static final class Slot {
        public final int number;
        public final String name, source;

        Slot(int number, String name, String source) {
            this.number = number;
            this.name = name;
            this.source = source;
        }

        @Override
        public String toString() {
            return String.format("%02d  %s   (%s)", number, name, source);
        }
    }

    /** Where log lines go (the importer window, or the console). */
    public interface Log {
        void line(String s);
    }

    public final File dir;
    private final List<Slot> slots = new ArrayList<>();

    public MyMaps(File dir) {
        this.dir = dir;
        Offline.init();
        load();
    }

    /** The My Maps folder of a Delver install. */
    public static File inGame(File gameDir) {
        return new File(new File(gameDir, "mods"), FOLDER);
    }

    public List<Slot> slots() {
        return new ArrayList<>(slots);
    }

    public int freeSlots() {
        return HubBuilder.MY_MAPS_SLOTS - slots.size();
    }

    // ---------------------------------------------------------------- importing

    /**
     * Converts maps from a PWAD into free slots (all its maps if {@code mapNames} is empty).
     * Returns how many were imported; failures are logged and skipped.
     */
    public int importWad(Path wadPath, List<String> mapNames, Converter.Options options, Log log) throws IOException {
        if (Wad.peekType(wadPath).equals("IWAD")) {
            throw new IOException(wadPath.getFileName() + " is an IWAD, a game's own data file. Only community-made "
                    + "maps and your own (PWADs) can be imported.");
        }
        Wad wad = Wad.read(wadPath);
        List<String> maps = mapNames.isEmpty() ? wad.mapNames() : mapNames;
        String title = Main.titleFromTextFile(wadPath);
        String wadName = wadPath.getFileName().toString();
        boolean single = wad.mapNames().size() == 1;
        int imported = 0;
        for (String mapName : maps) {
            int slot = nextFreeSlot();
            if (slot < 0) {
                log.line("No free slots left (" + HubBuilder.MY_MAPS_SLOTS + " maps). Remove some to import more.");
                break;
            }
            try {
                DoomMap map = DoomMap.read(wad, mapName);
                Converter.Result r = Converter.convert(map, options);
                saveChecked(r.level, slot);
                String name = title == null ? wadName.replaceFirst("(?i)\\.wad$", "") + " " + mapName
                        : single ? title : title + " " + mapName;
                slots.add(new Slot(slot, name, wadName + " " + mapName));
                imported++;
                log.line(String.format("%s: imported as \"%s\" (slot %02d). Playable vs Doom: %.0f%%; %d monsters, %d other things.",
                        mapName, name, slot, 100.0 * r.keptReachableTiles / Math.max(1, r.doomReachableTiles),
                        count(r, Things.Kind.MONSTER), r.things.size() - count(r, Things.Kind.MONSTER)));
            } catch (Exception ex) {
                log.line(mapName + ": not imported - " + (ex instanceof IOException ? ex.getMessage() : ex.toString()));
            }
        }
        save();
        return imported;
    }

    /**
     * Adds a level made in DelvEdit (.bin, or .dat/.json) to a free slot, with a "BACK TO MAP SELECT" portal
     * next to its player start.
     */
    public void importDelverLevel(Path levelPath, String name, Log log) throws IOException {
        int slot = nextFreeSlot();
        if (slot < 0) throw new IOException("No free slots left. Remove some maps first.");
        int errorsBefore = Offline.errors;
        Level level = LevelDump.load(levelPath.toFile());
        if (level == null || Offline.errors > errorsBefore) throw new IOException("the game could not read " + levelPath.getFileName());
        EditorMarker start = null;
        if (level.editorMarkers != null) {
            for (EditorMarker m : level.editorMarkers) if (m.type == GenInfo.Markers.playerStart) start = m;
        }
        if (start == null) throw new IOException(levelPath.getFileName() + " has no player start; add one in DelvEdit.");
        Converter.Result r = new Converter.Result();
        Converter.addReturnPortal(level, level.tiles, new boolean[level.width * level.height], level.width, level.height,
                start.x, start.y, Math.floorMod(90 - (int) start.rot, 360), r);
        if (r.returnPortalX < 0) log.line("Note: no open tile next to the start for a return portal.");
        saveChecked(level, slot);
        slots.add(new Slot(slot, name, levelPath.getFileName().toString()));
        save();
        log.line(String.format("%s: added as \"%s\" (slot %02d).", levelPath.getFileName(), name, slot));
    }

    /** Empties a slot: deletes its level and takes it off the menu. */
    public void remove(int slot) throws IOException {
        slots.removeIf(s -> s.number == slot);
        Files.deleteIfExists(new File(dir, HubBuilder.slotFile(slot)).toPath());
        save();
    }

    private void saveChecked(Level level, int slot) throws IOException {
        File out = new File(dir, HubBuilder.slotFile(slot));
        out.getParentFile().mkdirs();
        KryoSerializer.saveLevel(new FileHandle(out), level);
        int errorsBefore = Offline.errors;
        Level check = LevelDump.load(out); // read back with the game's own loader
        if (Offline.errors > errorsBefore || check.entities.size != level.entities.size) {
            Files.deleteIfExists(out.toPath());
            throw new IOException("the level did not read back cleanly (" + check.entities.size + " of " + level.entities.size + " entities)");
        }
    }

    private int nextFreeSlot() {
        for (int n = 1; n <= HubBuilder.MY_MAPS_SLOTS; n++) {
            final int k = n;
            if (slots.stream().noneMatch(s -> s.number == k)) return n;
        }
        return -1;
    }

    private static int count(Converter.Result r, Things.Kind kind) {
        Integer n = r.kindCounts.get(kind);
        return n == null ? 0 : n;
    }

    // ---------------------------------------------------------------- the mod's files

    private void load() {
        File list = new File(dir, LIST_FILE);
        if (!list.exists()) return;
        for (JsonValue v : new JsonReader().parse(new FileHandle(list))) {
            slots.add(new Slot(v.getInt("slot"), v.getString("name"), v.getString("source", "")));
        }
        slots.sort((a, b) -> Integer.compare(a.number, b.number));
    }

    /** Writes the slot list, the menu, the board and the readme. */
    private void save() throws IOException {
        slots.sort((a, b) -> Integer.compare(a.number, b.number));
        new File(dir, "data").mkdirs();

        StringBuilder list = new StringBuilder("[\n");
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            list.append(String.format(Locale.ROOT, "  {\"slot\": %d, \"name\": %s, \"source\": %s}%s%n",
                    s.number, MenuStory.str(s.name), MenuStory.str(s.source), i + 1 < slots.size() ? "," : ""));
        }
        write(LIST_FILE, list.append("]\n").toString());

        List<MenuStory.Item> items = new ArrayList<>();
        for (Slot s : slots) items.add(new MenuStory.Item(s.name, HubBuilder.slotTrigger(s.number)));
        write("data/" + MENU_FILE, MenuStory.build("MY MAPS", items));

        write("data/entities.dat", board());
        write("README.txt", "My Maps for Doom Delver\r\n\r\n"
                + "Maps you imported with the Doom Delver importer. In the game's map selector, use the MY MAPS\r\n"
                + "board on the west wall to play them. Doom Delver itself (and its required mods) must be on.\r\n\r\n"
                + "Run the importer again to add or remove maps. Don't rename the files here: Doom Delver looks\r\n"
                + "for levels/mymaps-01.bin to levels/mymaps-" + HubBuilder.MY_MAPS_SLOTS + ".bin by name.\r\n\r\n"
                + "If you share maps converted from someone else's WAD, check the terms in its text file first.\r\n");
    }

    /** The MY MAPS board: a Use-able menu trigger, a sign and a light, as one group (positions relative to the hub's placeholder). */
    private static String board() {
        String dialogue = "{\"class\":\"com.interrupt.dungeoneer.entities.triggers.TriggeredDialogue\","
                + "\"messageFile\":\"" + MENU_FILE + "\",\"triggerType\":\"USE\",\"useVerb\":\"MY MAPS\","
                + "\"isSolid\":true,\"ignorePlayerCollision\":true,\"pausesGame\":true,"
                + "\"collision\":{\"x\":0.3,\"y\":0.4,\"z\":1.2}}";
        String sign = "{\"class\":\"com.interrupt.dungeoneer.entities.Text\",\"text\":\"MY MAPS\\\\nPress Use\","
                + "\"x\":-0.29,\"z\":1.0,\"rotation\":{\"x\":0,\"y\":0,\"z\":90},"
                + "\"textColor\":{\"r\":0.55,\"g\":0.85,\"b\":1,\"a\":1},\"scale\":0.9,\"fullbrite\":true}";
        String light = "{\"class\":\"com.interrupt.dungeoneer.entities.Light\",\"x\":0.4,\"z\":0.6,\"isDynamic\":false,"
                + "\"lightColor\":{\"r\":0.4,\"g\":0.75,\"b\":1,\"a\":1},\"range\":1.6}";
        return "{\n  \"entities\": {\n    " + MenuStory.str(HubBuilder.MY_MAPS_CATEGORY) + ": {\n      "
                + MenuStory.str(HubBuilder.MY_MAPS_BOARD) + ": {\"class\":\"com.interrupt.dungeoneer.entities.Group\",\"entities\":[\n        "
                + dialogue + ",\n        " + sign + ",\n        " + light + "\n      ]}\n    }\n  }\n}\n";
    }

    private void write(String rel, String content) throws IOException {
        Files.write(new File(dir, rel).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    // ---------------------------------------------------------------- command line (for scripts and tests)

    /**
     * usage: MyMaps --dir DIR --list
     *        MyMaps --dir DIR --wad FILE [--maps MAP01,MAP02] [--skill easy|medium|hard] [--no-things]
     *        MyMaps --dir DIR --delver-level FILE --name NAME
     *        MyMaps --dir DIR --remove N
     * (--game DIR uses DIR/mods/DoomDelver-MyMaps instead of --dir.)
     */
    public static void main(String[] args) throws Exception {
        File dir = null;
        String wad = null, delverLevel = null, name = null;
        List<String> maps = new ArrayList<>();
        int remove = -1;
        Converter.Options o = new Converter.Options();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--dir": dir = new File(args[++i]); break;
                case "--game": dir = inGame(new File(args[++i])); break;
                case "--wad": wad = args[++i]; break;
                case "--maps": maps.addAll(Arrays.asList(args[++i].toUpperCase(Locale.ROOT).split(","))); break;
                case "--skill": o.skill = Main.parseSkill(args[++i]); break;
                case "--no-things": o.things = false; break;
                case "--delver-level": delverLevel = args[++i]; break;
                case "--name": name = args[++i]; break;
                case "--remove": remove = Integer.parseInt(args[++i]); break;
                case "--list": break;
                default: throw new IllegalArgumentException("unknown option " + args[i]);
            }
        }
        if (dir == null) throw new IllegalArgumentException("pass --dir or --game");
        MyMaps mm = new MyMaps(dir);
        Log log = System.out::println;
        if (wad != null) mm.importWad(Paths.get(wad), maps, o, log);
        if (delverLevel != null) mm.importDelverLevel(Paths.get(delverLevel), name != null ? name : Paths.get(delverLevel).getFileName().toString(), log);
        if (remove > 0) mm.remove(remove);
        System.out.println(mm.dir + ": " + mm.slots.size() + " map(s), " + mm.freeSlots() + " free slot(s)");
        for (Slot s : mm.slots) System.out.println("  " + s);
    }
}
