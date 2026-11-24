package doomdelver.wad2delver;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.interrupt.dungeoneer.editor.EditorMarker;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A player's "My Maps" mod: a separate local mod (normally {@code <Delver>/mods/DoomDelver-MyMaps}) holding maps
 * the player imported, either converted from a WAD they own (a game's own, community-made, or theirs) or made in DelvEdit.
 *
 * Doom Delver's hub reserves {@link HubBuilder#MY_MAPS_SLOTS} slots: a spot on its gallery wall for each, with a
 * prefab placeholder (entity {@value HubBuilder#MY_MAPS_CATEGORY}/"Frame NN"), and a hidden warp to
 * levels/mymaps-NN.bin. This class fills them: it writes the slot levels, each slot's picture
 * (textures/gallery-mymaps-NN.png), the framed pictures themselves (data/entities.dat, which the game merges
 * across mods; walking into one enters its level) and a list of what is in each slot (data/mymaps-list.json).
 * None of these names exist in Doom Delver itself, so the Workshop copy of Doom Delver loading later can't
 * replace them.
 */
public final class MyMaps {
    public static final String FOLDER = "DoomDelver-MyMaps";
    /** The menu the map selector used to have: removed when the mod is next saved. */
    private static final String OLD_MENU_FILE = "data/mymaps.json";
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
        try {
            upgrade();
        } catch (IOException ex) {
            // left as it was; the next import or removal saves everything again
        }
    }

    /**
     * Brings a My Maps mod made for the old menu up to the gallery: every slot gets its picture and frame,
     * and its ways back to the map selector arrive in front of that picture.
     */
    private void upgrade() throws IOException {
        boolean old = false;
        for (Slot s : slots) old |= !new File(dir, Gallery.pictureFile(HubBuilder.slotFile(s.number))).exists();
        if (old) refresh();
    }

    /** Writes every picture and frame again, and points every slot's ways back at its own picture. */
    public void refresh() throws IOException {
        for (Slot s : slots) {
            File file = new File(dir, HubBuilder.slotFile(s.number));
            Level level = file.exists() ? LevelDump.load(file) : null;
            if (level == null) continue;
            if (Gallery.pointReturnsAt(level, Gallery.frameMarker(HubBuilder.slotFile(s.number)))) {
                KryoSerializer.saveLevel(new FileHandle(file), level);
            }
            Files.deleteIfExists(new File(dir, Gallery.pictureFile(HubBuilder.slotFile(s.number))).toPath());
        }
        save();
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
     * Converts maps from a WAD (an IWAD or a PWAD) into free slots (all its maps if {@code mapNames} is empty).
     * Returns how many were imported; failures are logged and skipped.
     *
     * A map's exit leads to the next map of the same WAD (see {@link Chain}) when that map is imported in
     * the same go or is already here; otherwise back to the map selector.
     */
    public int importWad(Path wadPath, List<String> mapNames, Converter.Options options, Log log) throws IOException {
        Wad wad = Wad.read(wadPath);
        List<String> maps = mapNames.isEmpty() ? wad.mapNames() : mapNames;
        String title = Main.titleFromTextFile(wadPath);
        String wadName = wadPath.getFileName().toString();
        boolean single = wad.mapNames().size() == 1;
        String base = title == null ? wadName.replaceFirst("(?i)\\.wad$", "") : title;
        // Slots are handed out first, so a map can point at the slot of the one after it.
        Map<String, Integer> planned = new LinkedHashMap<>();
        for (int n = 1; n <= HubBuilder.MY_MAPS_SLOTS && planned.size() < maps.size(); n++) {
            final int k = n;
            if (slots.stream().noneMatch(s -> s.number == k)) planned.put(maps.get(planned.size()).toUpperCase(Locale.ROOT), n);
        }
        int imported = 0;
        List<Integer> failed = new ArrayList<>();
        for (String mapName : maps) {
            Integer slot = planned.get(mapName.toUpperCase(Locale.ROOT));
            if (slot == null) {
                log.line("No free slots left (" + HubBuilder.MY_MAPS_SLOTS + " maps). Remove some to import more.");
                break;
            }
            try {
                DoomMap map = DoomMap.read(wad, mapName);
                String next = Chain.next(mapName, wad.mapNames()), secret = Chain.secret(mapName, wad.mapNames());
                Integer nextSlot = slotOf(wadName, next, planned), secretSlot = slotOf(wadName, secret, planned);
                options.nextMarker = nextSlot == null ? null : HubBuilder.slotMarker(nextSlot);
                options.nextName = (base + " " + next).toUpperCase(Locale.ROOT);
                options.secretMarker = secretSlot == null ? null : HubBuilder.slotMarker(secretSlot);
                options.secretName = (base + " " + secret).toUpperCase(Locale.ROOT);
                Converter.Result r = Converter.convert(map, options);
                saveChecked(r.level, slot);
                String name = single && title != null ? title : base + " " + mapName;
                slots.add(new Slot(slot, name, wadName + " " + mapName));
                imported++;
                log.line(String.format("%s: imported as \"%s\" (slot %02d). Playable vs Doom: %.0f%%; %d monsters, %d other things, %d door(s), %d column(s).%s",
                        mapName, name, slot, 100.0 * r.keptReachableTiles / Math.max(1, r.doomReachableTiles),
                        count(r, Things.Kind.MONSTER), r.things.size() - count(r, Things.Kind.MONSTER), r.doors, r.columns,
                        r.exitsToNextMap > 0 && nextSlot != null ? " Its exit leads to " + next + "." : ""));
            } catch (Exception ex) {
                failed.add(slot);
                log.line(mapName + ": not imported - " + (ex instanceof IOException ? ex.getMessage() : ex.toString()));
            }
        }
        options.nextMarker = options.nextName = options.secretMarker = options.secretName = null;
        for (int slot : failed) unlink(slot); // nothing may lead to a slot that stayed empty
        save();
        return imported;
    }

    /** The slot holding (or about to hold) a map of this WAD, or null. */
    private Integer slotOf(String wadName, String mapName, Map<String, Integer> planned) {
        if (mapName == null) return null;
        Integer slot = planned.get(mapName.toUpperCase(Locale.ROOT));
        if (slot != null) return slot;
        for (Slot s : slots) if (s.source.equalsIgnoreCase(wadName + " " + mapName)) return s.number;
        return null;
    }

    /** Turns every exit that leads on to this slot into a plain exit to the map selector. */
    private void unlink(int slot) throws IOException {
        String marker = HubBuilder.slotMarker(slot);
        for (Slot s : slots) {
            File file = new File(dir, HubBuilder.slotFile(s.number));
            if (s.number == slot || !file.exists()) continue;
            Level level = LevelDump.load(file);
            if (level == null) continue;
            boolean changed = false;
            for (com.badlogic.gdx.utils.Array<Entity> list : Arrays.asList(level.entities, level.non_collidable_entities, level.static_entities)) {
                if (list == null) continue;
                for (Entity e : list) {
                    if (e instanceof TriggeredWarp && marker.equals(((TriggeredWarp) e).toWarpMarkerId)) {
                        ((TriggeredWarp) e).toWarpMarkerId = Gallery.frameMarker(HubBuilder.slotFile(s.number));
                        ((TriggeredWarp) e).levelName = "MAP SELECT";
                        changed = true;
                    }
                }
            }
            if (changed) KryoSerializer.saveLevel(new FileHandle(file), level);
        }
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

    /** Empties a slot: deletes its level and its picture, and takes it off the wall. */
    public void remove(int slot) throws IOException {
        unlink(slot);
        slots.removeIf(s -> s.number == slot);
        Files.deleteIfExists(new File(dir, HubBuilder.slotFile(slot)).toPath());
        Files.deleteIfExists(new File(dir, Gallery.pictureFile(HubBuilder.slotFile(slot))).toPath());
        save();
    }

    private void saveChecked(Level level, int slot) throws IOException {
        File out = new File(dir, HubBuilder.slotFile(slot));
        out.getParentFile().mkdirs();
        Gallery.pointReturnsAt(level, Gallery.frameMarker(HubBuilder.slotFile(slot))); // back in front of its own picture
        Files.deleteIfExists(new File(dir, Gallery.pictureFile(HubBuilder.slotFile(slot))).toPath());
        KryoSerializer.saveLevel(new FileHandle(out), level);
        int errorsBefore = Offline.errors;
        Level check = LevelDump.load(out); // read back with the game's own loader
        if (Offline.errors > errorsBefore || check.entities.size != level.entities.size) {
            Files.deleteIfExists(out.toPath());
            throw new IOException("the level did not read back cleanly (" + check.entities.size + " of " + level.entities.size + " entities)");
        }
        String problem = LevelDump.startProblem(check);
        if (problem != null) {
            Files.deleteIfExists(out.toPath());
            throw new IOException("the game would crash starting this level: " + problem);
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

    /** Writes the slot list, each slot's picture, the framed pictures and the readme. */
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

        // A picture per slot (kept while its level stays the same), and the frame that shows it.
        StringBuilder frames = new StringBuilder("{\n  \"entities\": {\n    " + MenuStory.str(HubBuilder.MY_MAPS_CATEGORY) + ": {");
        boolean first = true;
        for (Slot s : slots) {
            String levelFile = HubBuilder.slotFile(s.number), picture = Gallery.pictureFile(levelFile);
            File level = new File(dir, levelFile), png = new File(dir, picture);
            if (!level.exists()) continue;
            if (!png.exists()) {
                Level loaded = LevelDump.load(level);
                if (loaded == null) continue;
                Gallery.writePicture(loaded, png);
            }
            frames.append(first ? "\n      " : ",\n      ").append(MenuStory.str(Gallery.slotEntity(s.number))).append(": ")
                    .append(Gallery.slotGroupJson(s.number, s.name, levelFile, picture));
            first = false;
        }
        write("data/entities.dat", frames.append("\n    }\n  }\n}\n").toString());
        Files.deleteIfExists(new File(dir, OLD_MENU_FILE).toPath());

        write("README.txt", "My Maps for Doom Delver\r\n\r\n"
                + "Maps you imported with the Doom Delver importer. In the game's map selector, your maps hang as\r\n"
                + "pictures east of where you start: walk into one to play it. Doom Delver itself (and its required\r\n"
                + "mods) must be on.\r\n\r\n"
                + "Run the importer again to add or remove maps. Don't rename the files here: Doom Delver looks\r\n"
                + "for levels/mymaps-01.bin to levels/mymaps-" + HubBuilder.MY_MAPS_SLOTS + ".bin by name.\r\n\r\n"
                + "If you share maps converted from someone else's WAD, check the terms in its text file first.\r\n");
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
     *        MyMaps --dir DIR --refresh      (write every picture and frame again)
     * (--game DIR uses DIR/mods/DoomDelver-MyMaps instead of --dir.)
     */
    public static void main(String[] args) throws Exception {
        File dir = null;
        String wad = null, delverLevel = null, name = null;
        List<String> maps = new ArrayList<>();
        int remove = -1;
        boolean refresh = false;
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
                case "--refresh": refresh = true; break;
                default: throw new IllegalArgumentException("unknown option " + args[i]);
            }
        }
        if (dir == null) throw new IllegalArgumentException("pass --dir or --game");
        MyMaps mm = new MyMaps(dir);
        Log log = System.out::println;
        if (wad != null) mm.importWad(Paths.get(wad), maps, o, log);
        if (delverLevel != null) mm.importDelverLevel(Paths.get(delverLevel), name != null ? name : Paths.get(delverLevel).getFileName().toString(), log);
        if (remove > 0) mm.remove(remove);
        if (refresh) mm.refresh();
        System.out.println(mm.dir + ": " + mm.slots.size() + " map(s), " + mm.freeSlots() + " free slot(s)");
        for (Slot s : mm.slots) System.out.println("  " + s);
    }
}
