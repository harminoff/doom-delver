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
import java.util.HashSet;
import java.util.Set;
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
 *
 * There is no limit on how many maps the mod holds. Slots past the hub's have no spot on the wall, so they
 * get no picture: the map menu (the mod's code, java-src/doomdelver/menu) lists them from the slot list and
 * makes their warps itself, which takes a code mod loader.
 *
 * It is worked from inside the game, by {@link ImportWork} in a process of its own, which can end at any moment:
 * the player presses Stop, or closes Delver. So a file is written under another name and renamed when it is whole,
 * a map is in the list as soon as its levels are there, and what was broken off is put right by {@link #ready}.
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
        /** True if the slot holds the map at all three Doom skills (a level each), false if it has one level. */
        public final boolean skills;
        /** Where the WAD it came from is, so it can be converted again; empty if not known. */
        public String path = "";
        /** True once the player has given it a name of their own, which a new import keeps. */
        public boolean renamed;
        /** Which music its track was made from (see {@link Music.Found#stamp}); empty if it has none. */
        public String music = "";

        Slot(int number, String name, String source) {
            this(number, name, source, false);
        }

        Slot(int number, String name, String source, boolean skills) {
            this.number = number;
            this.name = name;
            this.source = source;
            this.skills = skills;
        }

        /** The slot's level files, relative to the mod folder. */
        List<String> files() {
            List<String> files = new ArrayList<>();
            if (skills) for (int k = 0; k < HubBuilder.SKILLS.length; k++) files.add(HubBuilder.slotFile(number, k));
            else files.add(HubBuilder.slotFile(number));
            return files;
        }

        @Override
        public String toString() {
            return String.format("%02d  %s   (%s)", number, name, source);
        }
    }

    /** Where log lines go. */
    public interface Log {
        void line(String s);
    }

    /** Told how far an import is: 0 to 1, and what it is doing. */
    public interface Steps {
        void at(double part, String doing);
    }

    public Steps steps = (part, doing) -> { };

    public final File dir;
    private final List<Slot> slots = new ArrayList<>();
    /**
     * Give imported maps the Doom sounds this mod holds (see {@link Sounds}): taken from every WAD imported
     * while this is on, or with {@link #addSounds}. Maps converted while it is off use Delver's sounds.
     */
    public boolean useSounds;

    /** How many Doom sounds this mod holds. */
    public int soundCount() {
        return Sounds.library(dir).size();
    }

    /** Takes the sounds of a WAD (a Doom game's own, usually) without importing its maps. Returns how many. */
    public int addSounds(Path wadPath) throws IOException {
        return addSounds(wadPath, false);
    }

    /** The same; {@code missing}: only those not held yet, so that the ones a map pack brought stay. */
    public int addSounds(Path wadPath, boolean missing) throws IOException {
        int n = Sounds.extract(Wad.read(wadPath), dir, missing);
        if (n > 0) save();
        return n;
    }

    /** Sets up the options for sounds, and says why if they can't be used. */
    private void prepareSounds(Wad wad, Converter.Options options, Log log) throws IOException {
        options.sounds = options.soundEntities = null;
        if (!useSounds) return;
        int taken = Sounds.extract(wad, dir);
        if (taken > 0) log.line(taken + " Doom sound(s) taken from this WAD.");
        Set<String> library = Sounds.library(dir);
        File mod = Sounds.modDir();
        if (library.isEmpty()) {
            log.line("Doom sounds are on, but there are none yet: this WAD has no sounds of its own. Import or add a Doom game's WAD (doom.wad, doom2.wad, Freedoom) once. Using Delver's sounds for now.");
        } else if (mod == null) {
            log.line("Doom sounds are on, but Doom Delver's data folder was not found. Using Delver's sounds.");
        } else {
            options.sounds = library;
            options.soundEntities = Sounds.entityNames(mod);
        }
    }

    /**
     * Give imported maps Doom's music (see {@link Music}): a map's own WAD's if it has some, else that of
     * {@link #musicWad}, the WAD of the Doom game it was made for. Maps converted while it is off lose theirs.
     */
    public boolean useMusic;
    public Path musicWad;
    /**
     * Give imported maps Doom's own floor, ceiling and wall textures (see {@link Art}): the map's own WAD's
     * where it has them, else those of {@link #musicWad}, the Doom game's WAD. Maps converted while it is
     * off use Delver's textures.
     */
    public boolean useTextures;
    /** Call a map by its own name ("Hangar") where that is known (see {@link MapNames}), not by its number. */
    public boolean useNames = true;
    /**
     * Draw ammo, the small bonuses, keys and barrels with Doom's own sprites (see {@link Art#sprite}). They
     * are part of this mod's second set of the mod's things, so the setting counts for every map that uses
     * that set, as soon as the mod is next saved.
     */
    public boolean useSprites;
    /**
     * Draw the mod's monsters with Doom's own sprites (see {@link Sounds#FRAMES}). Like the item sprites,
     * it counts for every map that uses this mod's second set of monsters.
     */
    public boolean useMonsterSprites;
    /**
     * The Doom-style status bar in place of the game's health bar (see {@link StatusBarArt}): Doom's face is taken
     * from the Doom game's WAD (or a map's own WAD when that is a game's) at each import; off takes them away.
     * The bar itself is drawn by Doom Delver's code half, which needs a code mod loader.
     */
    public boolean useStatusBar;
    /** Draw thin walls and window frames at their own thickness (see {@link ThinWalls}). An experiment; needs {@link #useTextures}. */
    public boolean useThinWalls;

    /**
     * Writes the status bar's face pictures from the game's WAD (or the map's, when that is a game's own), or takes
     * them away when {@link #useStatusBar} is off. Either WAD may be null.
     */
    public void statusBar(Wad gameWad, Wad mapWad, Log log) throws IOException {
        if (!useStatusBar) {
            StatusBarArt.remove(dir);
            return;
        }
        int bar = StatusBarArt.write(dir, gameWad, mapWad != null && mapWad.isIwad() ? mapWad : null);
        if (bar == 0 && !StatusBarArt.present(dir) && log != null) {
            log.line("No Doom game's WAD with Doom's status bar face is set, so the game keeps its own health bar.");
        }
    }

    /** Takes Doom's sprites from a WAD (a Doom game's own) without importing its maps. Returns how many it now holds. */
    public int addSprites(Path wadPath) throws IOException {
        Art art = Art.open(dir, Wad.read(wadPath), null);
        for (String lump : Sounds.SPRITES.values()) art.sprite(lump);
        for (String key : new String[] {"BKEYA0", "YKEYA0", "RKEYA0", "BSKUA0", "YSKUA0", "RSKUA0"}) art.sprite(key);
        if (useMonsterSprites) for (String monster : Sounds.FRAMES.keySet()) art.block(Sounds.owner(monster), Sounds.frameLumps(monster));
        art.save();
        save();
        return Art.spriteCells(dir).size() + Art.runs(dir).size();
    }

    /**
     * Gives a slot its music: Doom's with {@link #useMusic} on, one of Delver's own dungeon tracks with it off
     * (or when the map has no Doom music to be found). Returns the stamp of the track it now has, empty for none.
     */
    private String music(Wad wad, Wad gameWad, String mapName, int slot, Slot before, Log log) throws IOException {
        File out = new File(dir, Music.file(slot));
        if (!useMusic) return delverMusic(mapName, slot, before, out, log);
        Music.Found found = Music.find(wad, gameWad, mapName);
        if (found == null) {
            log.line(mapName + ": no music found for it" + (gameWad == null ? " in its WAD, and no Doom game's WAD is set to take it from" : "")
                    + ", so it plays Delver's.");
            return delverMusic(mapName, slot, before, out, log);
        }
        String stamp = found.stamp();
        if (before != null && stamp.equals(before.music) && out.exists()) return stamp; // made already
        try {
            // Beside the old track, which may be another name for one of Delver's that other slots play too.
            File whole = new File(out.getPath() + NEW);
            whole.getParentFile().mkdirs();
            double seconds = Music.render(found.data, whole);
            replace(whole.toPath(), out.toPath());
            log.line(String.format(Locale.ROOT, "%s: music %s%s, %d:%02d.", mapName, found.lump,
                    found.fromGame ? " from " + musicWad.getFileName() : "", (int) seconds / 60, (int) seconds % 60));
            return stamp;
        } catch (IOException ex) {
            Files.deleteIfExists(out.toPath());
            log.line(mapName + ": its music (" + found.lump + ") was not converted: " + ex.getMessage() + ".");
            return "";
        }
    }

    /**
     * Gives a slot one of Delver's own dungeon tracks. The track is kept once in the mod, and each slot that
     * plays it is another name for that one file (a hard link), or a copy where the disk has no such thing.
     */
    private String delverMusic(String mapName, int slot, Slot before, File out, Log log) throws IOException {
        String track = Music.delverTrack(slot);
        String stamp = Music.delverStamp(track);
        if (before != null && stamp.equals(before.music) && out.exists()) return stamp; // made already
        File shared = new File(dir, Music.delverFile(track));
        try {
            if (!shared.isFile()) {
                File whole = new File(shared.getPath() + NEW);
                whole.getParentFile().mkdirs();
                double seconds = Music.delver(track, whole);
                replace(whole.toPath(), shared.toPath());
                log.line(String.format(Locale.ROOT, "Delver's music %s, %d:%02d, for the maps without Doom music.", track, (int) seconds / 60, (int) seconds % 60));
            }
            Files.deleteIfExists(out.toPath());
            try {
                Files.createLink(out.toPath(), shared.toPath());
            } catch (IOException | UnsupportedOperationException | SecurityException noLinks) {
                Files.copy(shared.toPath(), out.toPath());
            }
            return stamp;
        } catch (IOException ex) {
            Files.deleteIfExists(out.toPath());
            log.line(mapName + ": Delver's music (" + track + ") was not made for it: " + ex.getMessage() + ".");
            return "";
        }
    }

    /** Takes away the copies of Delver's tracks that no slot plays any more. */
    private void tidyDelverMusic() throws IOException {
        java.util.Set<String> played = new java.util.HashSet<>();
        for (Slot s : slots) played.add(s.music);
        for (String track : Music.delverTracks()) {
            if (!played.contains(Music.delverStamp(track))) Files.deleteIfExists(new File(dir, Music.delverFile(track)).toPath());
        }
    }

    public MyMaps(File dir) {
        this.dir = dir;
        Offline.init();
        load();
    }

    /** Lists the slots an import still has to fill, while it runs: there only if one was broken off. */
    private static final String UNFINISHED = "data/mymaps-unfinished.txt";

    /**
     * Puts right what an earlier run left half done, and brings an old My Maps mod up to date. Called before anything
     * is changed, once the use... settings are set: it may write the mod's files.
     */
    public void ready() throws IOException {
        boolean mended = finishRearranging();
        if (mended) {
            slots.clear();
            load();
        }
        // Files that were being written when the last run ended.
        for (String folder : new String[] {"levels", "data", "textures", "hud", "audio/music/doomdelver"}) {
            File[] files = new File(dir, folder).listFiles();
            if (files != null) for (File f : files) if (f.getName().endsWith(NEW) || f.getName().endsWith(MOVING)) Files.deleteIfExists(f.toPath());
        }
        File unfinished = new File(dir, UNFINISHED);
        if (unfinished.isFile()) {
            for (String line : Files.readAllLines(unfinished.toPath(), StandardCharsets.UTF_8)) {
                if (!line.trim().matches("\\d+")) continue;
                int slot = Integer.parseInt(line.trim());
                if (slots.stream().anyMatch(s -> s.number == slot)) continue;
                unlink(slot);
                for (String rel : filesOf(slot)) Files.deleteIfExists(new File(dir, rel).toPath());
            }
            mended = true;
        }
        if (mended) save();
        Files.deleteIfExists(unfinished.toPath());
        upgrade();
    }

    /** Every file a slot can have. */
    private static List<String> filesOf(int slot) {
        List<String> files = new ArrayList<>();
        files.add(HubBuilder.slotFile(slot));
        for (int k = 0; k < HubBuilder.SKILLS.length; k++) files.add(HubBuilder.slotFile(slot, k));
        files.add(Gallery.pictureFile(HubBuilder.slotFile(slot)));
        files.add("data/" + storyFile(slot));
        files.add(Music.file(slot));
        return files;
    }

    /** The ending of a file that is still being written, and of one that waits for {@link #rearrange} to take its place. */
    private static final String NEW = ".new", MOVING = ".moving";

    /** Renames a whole file over the one it replaces. The game or a virus scanner may hold that for a moment. */
    private static void replace(Path from, Path to) throws IOException {
        for (int tries = 0; ; tries++) {
            try {
                Files.move(from, to, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (IOException held) {
                if (tries >= 20) throw held;
                try {
                    Thread.sleep(100);
                } catch (InterruptedException stopped) {
                    throw held;
                }
            }
        }
    }

    private static void saveLevel(File file, Level level) throws IOException {
        File whole = new File(file.getPath() + NEW);
        KryoSerializer.saveLevel(new FileHandle(whole), level);
        replace(whole.toPath(), file.toPath());
    }

    /**
     * Brings a My Maps mod made for the old menu up to the gallery: every slot gets its picture and frame,
     * and its ways back to the map selector arrive in front of that picture.
     */
    private void upgrade() throws IOException {
        boolean old = false;
        for (Slot s : slots) old |= hangs(s.number) && !new File(dir, Gallery.pictureFile(HubBuilder.slotFile(s.number))).exists();
        if (old) refresh();
    }

    /** Writes every picture and frame again, and points every slot's ways back at its own picture. */
    public void refresh() throws IOException {
        for (Slot s : slots) {
            for (String rel : s.files()) {
                File file = new File(dir, rel);
                Level level = file.exists() ? LevelDump.load(file) : null;
                if (level == null) continue;
                if (Gallery.pointReturnsAt(level, Gallery.frameMarker(HubBuilder.slotFile(s.number)))) {
                    saveLevel(file, level);
                }
            }
            Files.deleteIfExists(new File(dir, Gallery.pictureFile(HubBuilder.slotFile(s.number))).toPath());
        }
        save();
    }

    /** Writes the mod's data files again, as the use... settings now have them. */
    public void rewrite() throws IOException {
        save();
    }

    /** The My Maps folder of a Delver install. */
    public static File inGame(File gameDir) {
        return new File(new File(gameDir, "mods"), FOLDER);
    }

    public List<Slot> slots() {
        return new ArrayList<>(slots);
    }

    /** True if the hub has a spot on its wall for this slot's picture. */
    static boolean hangs(int slot) {
        return slot <= HubBuilder.MY_MAPS_SLOTS;
    }

    /** How many maps have no picture in the gallery, and are reached only from the map menu. */
    public int pastGallery() {
        int n = 0;
        for (Slot s : slots) if (!hangs(s.number)) n++;
        return n;
    }

    /** What is said about maps the gallery has no room for. */
    public static final String PAST_GALLERY = "The gallery has room for " + HubBuilder.MY_MAPS_SLOTS
            + " pictures. Maps past that are in the map menu (F1 in the map selector).";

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
        prepareSounds(wad, options, log);
        Wad gameWad = null;
        if (musicWad != null) {
            try {
                gameWad = Wad.read(musicWad);
            } catch (IOException ex) {
                log.line("Can't read " + musicWad.getFileName() + ", so only music and textures in the map's own WAD are used.");
            }
        }
        // The WADs' pictures: always opened for the sizes of textures, used for looks only if asked.
        Art pictures = Art.open(dir, wad, gameWad);
        if ((useTextures || useSprites || useMonsterSprites) && !pictures.usable()) {
            log.line("Doom textures or sprites are on, but neither this WAD nor a Doom game's WAD has Doom's colours (PLAYPAL). Using Delver's.");
        }
        Art art = useTextures && pictures.usable() ? pictures : null;
        options.heights = pictures;
        options.art = art;
        options.thinMeshes = useThinWalls && art != null;
        // The data files carry numbered copies of these bosses (see BossCopies).
        options.bossCopies = BossCopies.available(dir);
        options.sprites = useSprites && pictures.usable() ? pictures : null;
        if (options.sprites != null) {
            for (String lump : Sounds.SPRITES.values()) pictures.sprite(lump);
            // Pickups are drawn with them through the second set of the mod's things, which maps must then name.
            if (options.soundEntities == null && Sounds.modDir() != null) options.soundEntities = Sounds.entityNames(Sounds.modDir());
        }
        statusBar(gameWad, wad, log);
        options.monsterSprites = false;
        if (useMonsterSprites && pictures.usable() && Sounds.modDir() != null) {
            for (String monster : Sounds.FRAMES.keySet()) {
                options.monsterSprites |= pictures.block(Sounds.owner(monster), Sounds.frameLumps(monster)) != null;
            }
            if (options.monsterSprites && options.soundEntities == null) options.soundEntities = Sounds.entityNames(Sounds.modDir());
        }
        List<String> maps = mapNames.isEmpty() ? wad.mapNames() : mapNames;
        String title = Main.titleFromTextFile(wadPath);
        String wadName = wadPath.getFileName().toString();
        boolean single = wad.mapNames().size() == 1;
        String base = title == null ? wadName.replaceFirst("(?i)\\.wad$", "") : title;
        // Slots are handed out first, so a map can point at the slot of the one after it. A map that is
        // already here keeps its slot and is replaced; the others take the free slots in order.
        Map<String, Integer> planned = new LinkedHashMap<>();
        Map<Integer, Slot> replaced = new LinkedHashMap<>();
        for (String mapName : maps) {
            String key = mapName.toUpperCase(Locale.ROOT);
            Slot here = null;
            for (Slot s : slots) if (s.source.equalsIgnoreCase(wadName + " " + mapName)) here = s;
            if (here != null) {
                planned.put(key, here.number);
                replaced.put(here.number, here);
                continue;
            }
            for (int n = 1; ; n++) {
                final int k = n;
                if (slots.stream().noneMatch(s -> s.number == k) && !planned.containsValue(n)) {
                    planned.put(key, n);
                    break;
                }
            }
        }
        int pastBefore = pastGallery();
        // What the maps will name (sounds, sprites, second sets of things) is written before the first of them.
        pictures.save();
        save();
        StringBuilder toFill = new StringBuilder();
        for (int n : planned.values()) toFill.append(n).append('\n');
        write(UNFINISHED, toFill.toString());
        int nth = 0;
        int imported = 0, failures = 0, doorsOpen = 0, worst = 100;
        List<Integer> failed = new ArrayList<>();
        for (String mapName : maps) {
            Integer slot = planned.get(mapName.toUpperCase(Locale.ROOT));
            if (slot == null) continue;
            Slot before = replaced.get(slot);
            String doing = mapName + " (" + (nth + 1) + " of " + maps.size() + ")";
            double from = nth++ / (double) maps.size(), part = 1.0 / maps.size();
            steps.at(from, doing);
            try {
                DoomMap map = DoomMap.read(wad, mapName);
                String next = Chain.next(mapName, wad.mapNames()), secret = Chain.secret(mapName, wad.mapNames());
                Integer nextSlot = slotOf(wadName, next, planned), secretSlot = slotOf(wadName, secret, planned);
                // The map is converted once per Doom skill; which one is played is chosen in game. An exit
                // that leads on goes to the next map at the same skill, if that map has the skills too.
                Converter.Result r = null;
                Map<File, File> whole = new LinkedHashMap<>();
                for (int skill = 0; skill < HubBuilder.SKILLS.length; skill++) {
                    options.roguelike = skill == HubBuilder.ROGUELIKE;
                    options.skill = options.roguelike ? 2 : skill + 1;
                    options.nextMarker = nextSlot == null ? null : onward(nextSlot, skill, planned);
                    options.nextName = (base + " " + next).toUpperCase(Locale.ROOT);
                    options.secretMarker = secretSlot == null ? null : onward(secretSlot, skill, planned);
                    options.secretName = (base + " " + secret).toUpperCase(Locale.ROOT);
                    Converter.Result one = Converter.convert(map, options);
                    File file = new File(dir, HubBuilder.slotFile(slot, skill));
                    whole.put(saveChecked(one.level, slot, file), file);
                    if (skill == 1) r = one;
                    steps.at(from + part * (skill + 1) / (HubBuilder.SKILLS.length + 1), doing);
                }
                String music = music(wad, gameWad, mapName, slot, before, log);
                // The pictures the levels are drawn with first, then the levels, then the list that names them.
                pictures.save();
                Files.deleteIfExists(new File(dir, Gallery.pictureFile(HubBuilder.slotFile(slot))).toPath());
                for (Map.Entry<File, File> level : whole.entrySet()) replace(level.getKey().toPath(), level.getValue().toPath());
                String own = useNames ? MapNames.of(wad, wadName, mapName) : null;
                String name = own != null ? own : single && title != null ? title : base + " " + mapName;
                if (before != null) {
                    // It had one level before skills were chosen in game: that file is no longer its level.
                    if (!before.skills) Files.deleteIfExists(new File(dir, HubBuilder.slotFile(slot)).toPath());
                    slots.removeIf(s -> s.number == slot);
                }
                Slot made = new Slot(slot, before != null && before.renamed ? before.name : name, wadName + " " + mapName, true);
                made.renamed = before != null && before.renamed;
                made.path = wadPath.toAbsolutePath().toString();
                made.music = music;
                slots.add(made);
                save();
                imported++;
                int playable = (int) Math.floor(100.0 * r.keptReachableTiles / Math.max(1, r.doomReachableTiles));
                worst = Math.min(worst, playable);
                doorsOpen += r.doorsLeftOpen;
                log.line(String.format("%s: %s as \"%s\" (slot %02d), at all three skills and as a roguelike. Playable vs Doom: %d%%; on medium %d monsters, %d other things, %d door(s), %d column(s).%s",
                        mapName, before != null ? "replaced" : "imported", made.name, slot, playable,
                        count(r, Things.Kind.MONSTER), r.things.size() - count(r, Things.Kind.MONSTER), r.doors, r.columns,
                        r.exitsToNextMap > 0 && nextSlot != null ? " Its exit leads to " + next + "." : ""));
            } catch (Exception ex) {
                failures++;
                for (int skill = 0; skill < HubBuilder.SKILLS.length; skill++) {
                    Files.deleteIfExists(new File(dir, HubBuilder.slotFile(slot, skill) + NEW).toPath());
                }
                log.line(mapName + ": not imported - " + (ex instanceof IOException ? ex.getMessage() : ex.toString()));
                if (before != null && before.skills) continue; // it stays as it was
                failed.add(slot);
                for (int skill = 0; skill < HubBuilder.SKILLS.length; skill++) {
                    Files.deleteIfExists(new File(dir, HubBuilder.slotFile(slot, skill)).toPath());
                }
                if (before == null) Files.deleteIfExists(new File(dir, Music.file(slot)).toPath());
            }
        }
        options.nextMarker = options.nextName = options.secretMarker = options.secretName = null;
        options.roguelike = false;
        options.art = options.heights = options.sprites = null;
        options.monsterSprites = false;
        pictures.save();
        steps.at(1, "Finishing");
        for (int slot : failed) unlink(slot); // nothing may lead to a slot that stayed empty
        save();
        Files.deleteIfExists(new File(dir, UNFINISHED).toPath());
        if (pastGallery() > pastBefore) log.line(PAST_GALLERY);
        lastSummary = (imported == maps.size() ? imported == 1 ? "1 map" : imported + " maps" : imported + " of " + maps.size() + " maps")
                + " from " + wadName + " " + (replaced.isEmpty() ? "imported." : "imported or replaced.")
                + (failures > 0 ? " " + failures + " could not be converted: modtools-log.txt, in Delver's folder, says why." : "")
                + (doorsOpen > 0 ? " " + (doorsOpen == 1 ? "1 door" : doorsOpen + " doors") + " couldn't be fitted and " + (doorsOpen == 1 ? "stays" : "stay") + " open." : "")
                + (imported > 0 && worst < 100 ? imported == 1 ? " It is " + worst + "% playable against Doom." : " The least complete is " + worst + "% playable against Doom." : "");
        return imported;
    }

    /** What the last import did, in a sentence or two for the player. */
    public String lastSummary = "";

    /**
     * Converts every map again from the WAD it came from, with the converter as it is now. Maps keep their
     * slots and names. Returns how many were converted; ones whose WAD isn't known or has gone are named in
     * the log.
     */
    public int updateAll(Converter.Options options, Log log) throws IOException {
        return update(null, options, log);
    }

    /** The same for the maps in these slots only; null for all. */
    public int update(Set<Integer> only, Converter.Options options, Log log) throws IOException {
        Map<String, List<String>> byWad = new LinkedHashMap<>();
        String why = "";
        int skipped = 0, all = 0;
        for (Slot s : new ArrayList<>(slots)) {
            if (only != null && !only.contains(s.number)) continue;
            String map = s.source.contains(" ") ? s.source.substring(s.source.lastIndexOf(' ') + 1) : "";
            if (s.path.isEmpty() || map.isEmpty() || !new File(s.path).exists()) {
                why = "\"" + s.name + "\" can't be updated: " + (s.path.isEmpty()
                        ? s.skills ? "it was added before the importer kept track of where its WAD is. Import that WAD once more." : "it was made in DelvEdit, not from a WAD."
                        : "its WAD is no longer at " + s.path + ".");
                log.line(why);
                skipped++;
                continue;
            }
            byWad.computeIfAbsent(s.path, k -> new ArrayList<>()).add(map);
            all++;
        }
        int done = 0, before = 0;
        Steps whole = steps;
        for (Map.Entry<String, List<String>> e : byWad.entrySet()) {
            double from = before / (double) all, part = e.getValue().size() / (double) all;
            steps = (at, doing) -> whole.at(from + part * at, doing);
            try {
                done += importWad(Paths.get(e.getKey()), e.getValue(), options, log);
            } finally {
                steps = whole;
            }
            before += e.getValue().size();
        }
        lastSummary = done + (done == 1 ? " map" : " maps") + " converted again."
                + (all > done ? " " + (all - done) + " could not be converted." : "")
                + (skipped == 1 ? " " + why : skipped > 0 ? " " + skipped + " were left as they were: no WAD to be found for them." : "");
        return done;
    }

    /** Gives a map a name of the player's own: on its sign in the gallery and in its difficulty menu. */
    public void rename(int slot, String name) throws IOException {
        for (Slot s : new ArrayList<>(slots)) {
            if (s.number != slot) continue;
            Slot renamed = new Slot(s.number, name, s.source, s.skills);
            renamed.path = s.path;
            renamed.music = s.music;
            renamed.renamed = true;
            slots.remove(s);
            slots.add(renamed);
        }
        save();
    }

    /**
     * Moves a map one place along the gallery: it swaps slots with the one before ({@code up}) or after it,
     * which may be empty. Returns the slot it ends up in. The last map can go on down to the gallery's last spot
     * and no further.
     */
    public int move(int slot, boolean up) throws IOException {
        int other = up ? slot - 1 : slot + 1;
        int last = HubBuilder.MY_MAPS_SLOTS;
        for (Slot s : slots) last = Math.max(last, s.number);
        if (other < 1 || other > last) return slot;
        Map<Integer, Integer> to = new LinkedHashMap<>();
        for (Slot s : slots) if (s.number == slot || s.number == other) to.put(s.number, s.number == slot ? other : slot);
        rearrange(to);
        return other;
    }

    /**
     * Hangs the maps in this order (their slots now, the first first), from the first spot on with no gaps. Maps that
     * are not named come after the others.
     */
    public void order(List<Integer> order) throws IOException {
        Set<Integer> wanted = new java.util.LinkedHashSet<>(order);
        for (Slot s : slots) wanted.add(s.number);
        Map<Integer, Integer> to = new LinkedHashMap<>();
        int n = 0;
        for (int slot : wanted) if (slots.stream().anyMatch(s -> s.number == slot)) to.put(slot, ++n);
        rearrange(to);
    }

    /** What {@link #rearrange} has made ready and must now carry through: "put FILE" and "gone FILE", a line each. */
    private static final String JOURNAL = "data/mymaps-moving.txt";

    /**
     * Gives maps other slots ({@code to}: slot now, slot then). Every level's ways back and ways on are pointed at
     * the new slots. All of it is made ready beside the old files first; then a journal is written, and from there
     * on it is carried through, by the next run if this one is ended.
     */
    private void rearrange(Map<Integer, Integer> to) throws IOException {
        to.entrySet().removeIf(e -> e.getKey().equals(e.getValue()));
        if (to.isEmpty()) return;
        Map<String, String> swap = new java.util.HashMap<>();
        for (Map.Entry<Integer, Integer> e : to.entrySet()) {
            int a = e.getKey(), b = e.getValue();
            swap.put(HubBuilder.slotMarker(a), HubBuilder.slotMarker(b));
            for (int k = 0; k < HubBuilder.SKILLS.length; k++) swap.put(HubBuilder.slotMarker(a, k), HubBuilder.slotMarker(b, k));
            swap.put(Gallery.frameMarker(HubBuilder.slotFile(a)), Gallery.frameMarker(HubBuilder.slotFile(b)));
        }
        Set<String> put = new java.util.LinkedHashSet<>(), gone = new java.util.LinkedHashSet<>();
        List<Slot> moved = new ArrayList<>();
        int nth = 0;
        for (Slot s : slots) {
            steps.at(nth++ / (double) slots.size(), "Putting the maps in their new order");
            int n = to.getOrDefault(s.number, s.number);
            Slot t = new Slot(n, s.name, s.source, s.skills);
            t.path = s.path;
            t.renamed = s.renamed;
            t.music = s.music;
            moved.add(t);
            List<String> from = filesOf(s.number), into = filesOf(n);
            for (int i = 0; i < from.size(); i++) {
                File file = new File(dir, from.get(i)), ready = new File(dir, into.get(i) + MOVING);
                if (!file.isFile()) continue;
                Level level = s.files().contains(from.get(i)) ? LevelDump.load(file) : null;
                boolean changed = level != null && follow(level, swap);
                if (n == s.number && !changed) continue;
                if (changed) KryoSerializer.saveLevel(new FileHandle(ready), level);
                else copy(file.toPath(), ready.toPath());
                put.add(into.get(i));
                if (n != s.number) gone.add(from.get(i));
            }
        }
        gone.removeAll(put);
        moved.sort((a, b) -> Integer.compare(a.number, b.number));
        Files.write(new File(dir, LIST_FILE + MOVING).toPath(), listJson(moved).getBytes(StandardCharsets.UTF_8));
        put.add(LIST_FILE);
        StringBuilder journal = new StringBuilder();
        for (String f : put) journal.append("put ").append(f).append('\n');
        for (String f : gone) journal.append("gone ").append(f).append('\n');
        write(JOURNAL, journal.toString());
        finishRearranging();
        slots.clear();
        slots.addAll(moved);
        save();
    }

    /** Carries through what the journal says, if there is one. It may have been begun: what is done is passed over. */
    private boolean finishRearranging() throws IOException {
        File journal = new File(dir, JOURNAL);
        if (!journal.isFile()) return false;
        for (String line : Files.readAllLines(journal.toPath(), StandardCharsets.UTF_8)) {
            if (line.startsWith("put ")) {
                File file = new File(dir, line.substring(4)), ready = new File(dir, line.substring(4) + MOVING);
                if (ready.isFile()) replace(ready.toPath(), file.toPath());
            } else if (line.startsWith("gone ")) {
                Files.deleteIfExists(new File(dir, line.substring(5)).toPath());
            }
        }
        Files.deleteIfExists(journal.toPath());
        return true;
    }

    /** Points a level's ways to a slot at the slot that map has now: its own way back, and its ways on. */
    private static boolean follow(Level level, Map<String, String> swap) {
        boolean changed = false;
        for (com.badlogic.gdx.utils.Array<Entity> list : Arrays.asList(level.entities, level.non_collidable_entities, level.static_entities)) {
            if (list == null) continue;
            for (Entity e : list) {
                if (!(e instanceof TriggeredWarp)) continue;
                String to = swap.get(((TriggeredWarp) e).toWarpMarkerId);
                if (to == null) continue;
                ((TriggeredWarp) e).toWarpMarkerId = to;
                changed = true;
            }
        }
        return changed;
    }

    /** Another name for the same file where the disk has such a thing, else a copy. */
    private static void copy(Path file, Path to) throws IOException {
        Files.deleteIfExists(to);
        try {
            Files.createLink(to, file);
        } catch (IOException | UnsupportedOperationException | SecurityException noLinks) {
            Files.copy(file, to);
        }
    }

    /**
     * The WAD to import for a file the player chose: the file itself, or for a .zip or .pk3 the first WAD
     * inside it that has maps, unpacked (with any text file beside it) into this mod's "wads" folder, where
     * it stays so the maps can be converted again later.
     */
    public Path wadFrom(Path chosen) throws IOException {
        String lower = chosen.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".zip") && !lower.endsWith(".pk3")) return chosen;
        File out = new File(new File(dir, "wads"), chosen.getFileName().toString().replaceFirst("\\.[^.]*$", ""));
        out.mkdirs();
        Path found = null;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(chosen.toFile())) {
            for (java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zip.entries(); en.hasMoreElements();) {
                java.util.zip.ZipEntry e = en.nextElement();
                String name = new File(e.getName()).getName();
                String n = name.toLowerCase(Locale.ROOT);
                if (e.isDirectory() || !(n.endsWith(".wad") || n.endsWith(".txt"))) continue;
                Path to = new File(out, name).toPath();
                try (java.io.InputStream in = zip.getInputStream(e)) {
                    Files.copy(in, to, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                if (n.endsWith(".wad") && found == null) {
                    try {
                        if (!Wad.read(to).mapNames().isEmpty()) found = to;
                    } catch (IOException notAWad) {
                        // keep looking
                    }
                }
            }
        }
        if (found == null) throw new IOException(chosen.getFileName() + " has no WAD with maps in it");
        return found;
    }

    /** The marker that leads on to a slot at this skill: its skill's own, or the plain one if it has one level. */
    private String onward(int slot, int skill, Map<String, Integer> planned) {
        boolean skills = planned.containsValue(slot);
        for (Slot s : slots) if (s.number == slot) skills = s.skills;
        // A map imported before the roguelike level existed, and not being imported again now, has none.
        if (skill == HubBuilder.ROGUELIKE && !planned.containsValue(slot) && !new File(dir, HubBuilder.slotFile(slot, skill)).exists()) skill = 1;
        return skills ? HubBuilder.slotMarker(slot, skill) : HubBuilder.slotMarker(slot);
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
        Set<String> markers = new HashSet<>();
        markers.add(HubBuilder.slotMarker(slot));
        for (int k = 0; k < HubBuilder.SKILLS.length; k++) markers.add(HubBuilder.slotMarker(slot, k));
        for (Slot s : slots) {
            if (s.number == slot) continue;
            for (String rel : s.files()) {
                File file = new File(dir, rel);
                if (!file.exists()) continue;
                Level level = LevelDump.load(file);
                if (level == null) continue;
                boolean changed = false;
                for (com.badlogic.gdx.utils.Array<Entity> list : Arrays.asList(level.entities, level.non_collidable_entities, level.static_entities)) {
                    if (list == null) continue;
                    for (Entity e : list) {
                        if (e instanceof TriggeredWarp && markers.contains(((TriggeredWarp) e).toWarpMarkerId)) {
                            ((TriggeredWarp) e).toWarpMarkerId = Gallery.frameMarker(HubBuilder.slotFile(s.number));
                            ((TriggeredWarp) e).levelName = "MAP SELECT";
                            changed = true;
                        }
                    }
                }
                if (changed) saveLevel(file, level);
            }
        }
    }

    /**
     * Adds a level made in DelvEdit (.bin, or .dat/.json) to a free slot, with a "BACK TO MAP SELECT" portal
     * next to its player start.
     */
    public void importDelverLevel(Path levelPath, String name, Log log) throws IOException {
        int slot = nextFreeSlot();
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
        File file = new File(dir, HubBuilder.slotFile(slot));
        replace(saveChecked(level, slot, file).toPath(), file.toPath());
        slots.add(new Slot(slot, name, levelPath.getFileName().toString()));
        save();
        log.line(String.format("%s: added as \"%s\" (slot %02d).", levelPath.getFileName(), name, slot));
        if (!hangs(slot)) log.line(PAST_GALLERY);
    }

    /** Empties a slot: deletes its level and its picture, and takes it off the wall. */
    public void remove(int slot) throws IOException {
        unlink(slot);
        slots.removeIf(s -> s.number == slot);
        save(); // off the list first: a list may not name levels that have gone
        for (String rel : filesOf(slot)) Files.deleteIfExists(new File(dir, rel).toPath());
    }

    /** The story that asks for the skill of slot n, relative to the mod's data folder. */
    private static String storyFile(int n) {
        return String.format("mymaps-skill-%02d.json", n);
    }

    /** Writes a level beside the file it is for, and reads it back. Returns what it wrote, to be renamed. */
    private File saveChecked(Level level, int slot, File file) throws IOException {
        File out = new File(file.getPath() + NEW);
        out.getParentFile().mkdirs();
        Gallery.pointReturnsAt(level, Gallery.frameMarker(HubBuilder.slotFile(slot))); // back in front of its own picture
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
        return out;
    }

    private int nextFreeSlot() {
        for (int n = 1; ; n++) {
            final int k = n;
            if (slots.stream().noneMatch(s -> s.number == k)) return n;
        }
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
            Slot slot = new Slot(v.getInt("slot"), v.getString("name"), v.getString("source", ""), v.getBoolean("skills", false));
            slot.path = v.getString("path", "");
            slot.renamed = v.getBoolean("renamed", false);
            slot.music = v.getString("music", "");
            slots.add(slot);
        }
        slots.sort((a, b) -> Integer.compare(a.number, b.number));
    }

    private static String listJson(List<Slot> slots) {
        StringBuilder list = new StringBuilder("[\n");
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            list.append(String.format(Locale.ROOT, "  {\"slot\": %d, \"name\": %s, \"source\": %s, \"skills\": %s, \"path\": %s, \"renamed\": %s, \"music\": %s}%s%n",
                    s.number, MenuStory.str(s.name), MenuStory.str(s.source), s.skills, MenuStory.str(s.path), s.renamed, MenuStory.str(s.music), i + 1 < slots.size() ? "," : ""));
        }
        return list.append("]\n").toString();
    }

    /** Writes the slot list, each slot's picture, the framed pictures and the readme. */
    private void save() throws IOException {
        slots.sort((a, b) -> Integer.compare(a.number, b.number));
        new File(dir, "data").mkdirs();
        tidyDelverMusic();

        write(LIST_FILE, listJson(slots));

        // A picture per slot (kept while its level stays the same), and the frame that shows it.
        StringBuilder frames = new StringBuilder("{\n  \"entities\": {\n    " + MenuStory.str(HubBuilder.MY_MAPS_CATEGORY) + ": {");
        boolean first = true;
        for (Slot s : slots) {
            String levelFile = HubBuilder.slotFile(s.number), picture = Gallery.pictureFile(levelFile);
            // The picture is of the medium skill's level; the layout is the same at all three.
            File level = new File(dir, s.skills ? HubBuilder.slotFile(s.number, 1) : levelFile), png = new File(dir, picture);
            if (!hangs(s.number)) {
                // No spot on the wall: no picture, no frame, and no skill menu, which its picture would open.
                Files.deleteIfExists(png.toPath());
                Files.deleteIfExists(new File(dir, "data/" + storyFile(s.number)).toPath());
                continue;
            }
            if (!level.exists()) continue;
            String story = null;
            if (s.skills) {
                story = storyFile(s.number);
                List<MenuStory.Item> items = new ArrayList<>();
                String[] labels = {"Easy (I'm too young to die, Hey, not too rough)", "Medium (Hurt me plenty)", "Hard (Ultra-Violence, Nightmare)",
                        "Roguelike (Delver's monsters and loot, different every game)"};
                for (int k = 0; k < HubBuilder.SKILLS.length; k++) {
                    if (new File(dir, HubBuilder.slotFile(s.number, k)).exists()) items.add(new MenuStory.Item(labels[k], HubBuilder.slotTrigger(s.number, k)));
                }
                write("data/" + story, MenuStory.build(s.name.toUpperCase(Locale.ROOT), items).replace("click a map with the mouse.", "click a difficulty with the mouse."));
            }
            if (!png.exists()) {
                Level loaded = LevelDump.load(level);
                if (loaded == null) continue;
                Gallery.writePicture(loaded, png);
            }
            frames.append(first ? "\n      " : ",\n      ").append(MenuStory.str(Gallery.slotEntity(s.number))).append(": ")
                    .append(Gallery.slotGroupJson(s.number, s.name, levelFile, picture, story));
            first = false;
        }
        // The monsters and guns that play the player's Doom sounds, if they have any (see Sounds).
        Set<String> library = Sounds.library(dir);
        File mod = Sounds.modDir();
        frames.append("\n    }");
        // Written once there are sounds or sprites and from then on, sprites on or off: maps name this set.
        Map<String, Textures.Tex> sprites = Art.spriteCells(dir);
        if ((!library.isEmpty() || !sprites.isEmpty()) && mod != null) {
            frames.append(",\n    ").append(MenuStory.str(Sounds.CATEGORY)).append(": ")
                    .append(Sounds.entitiesJson(mod, library, useSprites ? sprites : null));
        }
        // The second set of monsters likewise: for their sounds, their sprites, or both.
        Map<String, Textures.Tex> runs = Art.runs(dir);
        boolean monsterRuns = false;
        for (String monster : Sounds.FRAMES.keySet()) monsterRuns |= runs.containsKey(Sounds.owner(monster));
        StringBuilder themes = new StringBuilder();
        com.badlogic.gdx.utils.JsonValue own = BossCopies.modMonsters();
        if ((!library.isEmpty() || monsterRuns) && mod != null) {
            String sfx = Sounds.monsterTheme(mod, library, useMonsterSprites ? runs : null);
            themes.append(com.badlogic.gdx.utils.JsonWriter.OutputType.json.quoteName(Sounds.THEME)).append(": ").append(sfx);
            own = new com.badlogic.gdx.utils.JsonReader().parse(sfx);
        }
        // Numbered copies of the bosses, whose deaths Doom's boss maps wait for (see BossCopies).
        String bosses = BossCopies.theme(dir, own);
        if (bosses != null) {
            if (themes.length() > 0) themes.append(",\n");
            themes.append(com.badlogic.gdx.utils.JsonWriter.OutputType.json.quoteName(Things.BOSS_THEME)).append(": ").append(bosses);
        }
        if (themes.length() > 0) write("data/monsters.dat", "{\n\"monsters\": {\n" + themes + "\n}\n}\n");
        String spriteSets = Art.spriteSetsJson(dir);
        if (spriteSets != null) write("data/spritesheets.dat", spriteSets);
        write("data/entities.dat", frames.append("\n  }\n}\n").toString());
        // The sets of Doom textures the player's maps use, if they have any (see Art).
        String sets = Art.setsJson(dir);
        if (sets != null) write("data/walltextures.dat", sets);
        // What the liquids among them do: a tile is water, or hurts, by its cell in a set.
        String liquids = Art.tilesJson(dir);
        if (liquids != null) write("data/tiles.dat", liquids);
        else Files.deleteIfExists(new File(dir, "data/tiles.dat").toPath());
        Files.deleteIfExists(new File(dir, OLD_MENU_FILE).toPath());

        write("README.txt", "My Maps for Doom Delver\r\n\r\n"
                + "Maps you imported in Delver, from Mod Tools on its main menu. In the game's map selector, your maps\r\n"
                + "hang as pictures east of where you start: walk into one and pick a difficulty to play it. Doom\r\n"
                + "Delver itself (and its required mods) must be on.\r\n\r\n"
                + "The gallery has room for " + HubBuilder.MY_MAPS_SLOTS + " pictures. You can import more maps than that: the\r\n"
                + "rest are in Doom Delver's map menu (F1 in the map selector).\r\n\r\n"
                + "To add, rename, move or remove maps: Mod Tools, then Import Doom maps or My Maps. Don't rename the\r\n"
                + "files here: Doom Delver looks for its levels by name (levels/mymaps-01-easy.bin and so on).\r\n\r\n"
                + "If you turned on Doom sounds, audio/doomdelver holds the sound effects of a WAD you own, for your\r\n"
                + "own use. If you turned on Doom music, audio/music/doomdelver holds each map's music, played from a\r\n"
                + "WAD you own. If you turned on Doom textures, the doomdelver-flats and doomdelver-walls pictures hold\r\n"
                + "the textures your maps use, from a WAD you own. None of these is part of Doom Delver: don't share them.\r\n\r\n"
                + "If you share maps converted from someone else's WAD, check the terms in its text file first.\r\n");
    }

    private void write(String rel, String content) throws IOException {
        File file = new File(dir, rel), whole = new File(dir, rel + NEW);
        file.getParentFile().mkdirs();
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (file.isFile() && Arrays.equals(Files.readAllBytes(file.toPath()), bytes)) return;
        Files.write(whole.toPath(), bytes);
        replace(whole.toPath(), file.toPath());
    }

    // ---------------------------------------------------------------- command line (for scripts and tests)

    /**
     * usage: MyMaps --dir DIR --list
     *        MyMaps --dir DIR --wad FILE [--maps MAP01,MAP02] [--skill easy|medium|hard] [--no-things]
     *        MyMaps --dir DIR --delver-level FILE --name NAME
     *        MyMaps --dir DIR --remove N
     *        MyMaps --dir DIR --refresh      (write every picture and frame again)
     *        MyMaps --dir DIR --update-all   (convert every map again from its WAD)
     *        MyMaps --dir DIR --rename N NAME
     *        MyMaps --dir DIR --move N up|down
     *        MyMaps --dir DIR --sounds-from FILE   (take a WAD's sounds without importing its maps)
     * With --wad or --update-all: --lighting pools|sectors|even, --sounds to use the Doom sounds held here,
     * and --music to convert each map's music (--music-from FILE names the Doom game's WAD to take it from
     * when the map's own WAD has none), --textures for Doom's own textures (--game-wad FILE names the Doom
     * game's WAD for them and for music), --sprites for Doom's pickup, key and barrel sprites, --no-names to
     * keep map numbers as names, --status-bar for Doom's status bar (from the --game-wad; given alone with
     * --game-wad, it writes the bar's pictures without importing anything).
     * (--game DIR uses DIR/mods/DoomDelver-MyMaps instead of --dir.)
     */
    public static void main(String[] args) throws Exception {
        File dir = null;
        String wad = null, delverLevel = null, name = null, soundsFrom = null;
        boolean sounds = false, music = false, textures = false, names = true, sprites = false, monsterSprites = false, thinWalls = false, statusBar = false;
        String musicFrom = null;
        List<String> maps = new ArrayList<>();
        int remove = -1;
        boolean refresh = false, updateAll = false, moveUp = false;
        int renameSlot = -1, moveSlot = -1;
        Converter.Options o = new Converter.Options();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--dir": dir = new File(args[++i]); break;
                case "--game": dir = inGame(new File(args[++i])); break;
                case "--wad": wad = args[++i]; break;
                case "--maps": maps.addAll(Arrays.asList(args[++i].toUpperCase(Locale.ROOT).split(","))); break;
                case "--skill": o.skill = Main.parseSkill(args[++i]); break;
                case "--no-things": o.things = false; break;
                case "--lighting": o.lighting = args[++i].toLowerCase(Locale.ROOT); break;
                case "--sounds": sounds = true; break;
                case "--sounds-from": soundsFrom = args[++i]; break;
                case "--music": music = true; break;
                case "--music-from": music = true; musicFrom = args[++i]; break;
                case "--game-wad": musicFrom = args[++i]; break;
                case "--textures": textures = true; break;
                case "--sprites": sprites = true; break;
                case "--monster-sprites": monsterSprites = true; break;
                case "--thin-walls": thinWalls = true; break;
                case "--status-bar": statusBar = true; break;
                case "--no-names": names = false; break;
                case "--delver-level": delverLevel = args[++i]; break;
                case "--name": name = args[++i]; break;
                case "--remove": remove = Integer.parseInt(args[++i]); break;
                case "--list": break;
                case "--refresh": refresh = true; break;
                case "--update-all": updateAll = true; break;
                case "--rename": renameSlot = Integer.parseInt(args[++i]); name = args[++i]; break;
                case "--move": moveSlot = Integer.parseInt(args[++i]); moveUp = args[++i].equalsIgnoreCase("up"); break;
                default: throw new IllegalArgumentException("unknown option " + args[i]);
            }
        }
        if (dir == null) throw new IllegalArgumentException("pass --dir or --game");
        MyMaps mm = new MyMaps(dir);
        mm.useSounds = sounds;
        mm.useMusic = music;
        mm.musicWad = musicFrom == null ? null : Paths.get(musicFrom);
        mm.useTextures = textures;
        mm.useNames = names;
        mm.useSprites = sprites;
        mm.useMonsterSprites = monsterSprites;
        mm.useThinWalls = thinWalls;
        mm.useStatusBar = statusBar;
        mm.ready();
        if (statusBar && musicFrom != null && wad == null && !updateAll) {
            mm.statusBar(Wad.read(Paths.get(musicFrom)), null, System.out::println);
            System.out.println(StatusBarArt.present(dir) ? "Doom's status bar written" : "no status bar in " + musicFrom);
        }
        if ((sprites || monsterSprites) && musicFrom != null) System.out.println(mm.addSprites(Paths.get(musicFrom)) + " sprite(s) held");
        Log log = System.out::println;
        if (soundsFrom != null) System.out.println(mm.addSounds(Paths.get(soundsFrom)) + " sound(s) taken from " + soundsFrom);
        if (wad != null) { mm.importWad(mm.wadFrom(Paths.get(wad)), maps, o, log); System.out.println(mm.lastSummary); }
        if (delverLevel != null) mm.importDelverLevel(Paths.get(delverLevel), name != null ? name : Paths.get(delverLevel).getFileName().toString(), log);
        if (remove > 0) mm.remove(remove);
        if (refresh) mm.refresh();
        if (updateAll) { mm.updateAll(o, System.out::println); System.out.println(mm.lastSummary); }
        if (renameSlot > 0) mm.rename(renameSlot, name);
        if (moveSlot > 0) mm.move(moveSlot, moveUp);
        System.out.println(mm.dir + ": " + mm.slots.size() + " map(s), " + mm.pastGallery() + " of them past the gallery's " + HubBuilder.MY_MAPS_SLOTS);
        for (Slot s : mm.slots) System.out.println("  " + s);
    }
}
