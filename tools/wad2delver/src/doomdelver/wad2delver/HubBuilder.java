package doomdelver.wad2delver;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.editor.EditorMarker;
import com.interrupt.dungeoneer.entities.Light;
import com.interrupt.dungeoneer.entities.Prefab;
import com.interrupt.dungeoneer.entities.Text;
import com.interrupt.dungeoneer.entities.WarpMarker;
import com.interrupt.dungeoneer.entities.triggers.Trigger;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.generator.GenInfo;
import com.interrupt.dungeoneer.serializers.KryoSerializer;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.dungeoneer.tiles.TileMaterials;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the map selector: a gallery with one framed picture per map (see {@link Gallery}). Walking into a
 * picture enters its map. The hub is saved as levels/map-select.bin and made the first entry of
 * dungeons.dat, so a new game starts in it. Nothing opens by itself: there is no menu.
 *
 * The hall runs west to east (tile y grows southward), three tiles wide, with pictures on its north and
 * south walls, one to every two tiles of wall:
 * - west of the start, Doom Delver's own maps, in dungeons.dat order, the first nearest the start;
 * - east of it, the player's own maps: {@link #MY_MAPS_SLOTS} spots that a My Maps mod fills (see
 *   {@link MyMaps}), slot 1 nearest the start. A spot nobody filled is bare wall.
 * The player starts in the middle, facing east, toward their own maps.
 *
 * Each map's return portals bring the player back to a marker in front of its picture
 * ({@link Gallery#frameMarker}), facing the hall. Maps converted before the gallery come back to the start
 * ({@link #ARRIVAL_MARKER}).
 *
 * A closed passage south of the hall (one tile per My Maps slot) is where an exit that leads to a next map
 * arrives: standing there fires that slot's warp at once, so the player goes from map to map with the hub
 * only passed through.
 *
 * Text signs read correctly from the side given by their rotation: 0 = from the south,
 * 90 = from the east, 180 = from the north, 270 = from the west.
 */
public final class HubBuilder {
    public static final String HUB_FILE = "levels/map-select.bin";
    public static final String HUB_NAME = "Map Select";
    /**
     * The old menu's story file: no longer used by the hub, but kept, as a one-line story telling a save from
     * before the gallery to start a new game (a save's own copy of the old hub names it, and the game crashes
     * on a missing story file). Never deleted here.
     */
    private static final String OLD_MENU_FILE = "map-select.json";
    /** Warp marker at the start. Maps converted before the gallery send the player back here. */
    public static final String ARRIVAL_MARKER = "hub-arrival";

    /**
     * My Maps: room for players' own imports, kept in a separate local mod (see {@link MyMaps}) so the Workshop
     * copy of this mod stays untouched. The hub reserves {@link #MY_MAPS_SLOTS} spots on its walls, each a prefab
     * placeholder, and a hidden warp per slot to a fixed file name this mod never ships. A slot's prefab is
     * defined only by a My Maps mod (entity data merges across mods), so without one nothing appears.
     */
    public static final int MY_MAPS_SLOTS = 30;
    public static final String MY_MAPS_CATEGORY = "Doom Delver My Maps";
    /** Rows of the hall, and the row of the closed passage that leads on to the slots. */
    private static final int HALL_TOP = 2, HALL_BOTTOM = 4, PASSAGE_Y = 7;
    /** How much wall one picture gets, in tiles. */
    private static final int BAY = 2;

    /** Trigger id of My Maps slot n (1-based). Not inside a prefab, so the id stays exactly this. */
    public static String slotTrigger(int n) {
        return String.format("mymap-%02d", n);
    }

    /**
     * Warp marker that sends the player on to My Maps slot n: the exit of the map before it leaves for the
     * hub and arrives on this marker, where a touch trigger fires the slot's warp.
     */
    public static String slotMarker(int n) {
        return String.format("mymap-next-%02d", n);
    }

    /** Level file of My Maps slot n (1-based), relative to a mod folder. */
    public static String slotFile(int n) {
        return String.format("levels/mymaps-%02d.bin", n);
    }

    /**
     * The three Doom skills a map is imported at. A slot then has a level per skill and the player picks one
     * on walking into its picture; the names above are for a slot with a single level (one made in DelvEdit,
     * or one imported before skills were chosen in game).
     */
    public static final String[] SKILLS = {"easy", "medium", "hard", "roguelike"};
    /**
     * The last of them is not a Doom skill: it is the map at medium skill, filled by Delver instead of
     * Doom (see {@link Converter.Options#roguelike}). Slots imported before it existed have only the three.
     */
    public static final int ROGUELIKE = 3;

    public static String slotTrigger(int n, int skill) {
        return String.format("mymap-%02d-%s", n, SKILLS[skill]);
    }

    public static String slotMarker(int n, int skill) {
        return String.format("mymap-next-%02d-%s", n, SKILLS[skill]);
    }

    public static String slotFile(int n, int skill) {
        return String.format("levels/mymaps-%02d-%s.bin", n, SKILLS[skill]);
    }

    static {
        Offline.init(); // Trigger's constructor needs the game's string table (see Offline)
    }

    /**
     * Rebuilds the hub from the mod's dungeons.dat and saves it, with a picture for each of the mod's maps.
     * Returns the number of maps.
     */
    public static int rebuild(File modDir) throws IOException {
        DungeonList dungeons = new DungeonList(new File(modDir, "data/dungeons.dat"));
        List<DungeonList.Entry> maps = new ArrayList<>();
        for (DungeonList.Entry e : dungeons.entries()) {
            if (!e.levelFileName.equalsIgnoreCase(HUB_FILE)) maps.add(e);
        }
        for (DungeonList.Entry m : maps) {
            Level level = LevelDump.load(new File(modDir, m.levelFileName));
            if (level == null) throw new IOException("the game could not read " + m.levelFileName);
            Gallery.writePicture(level, new File(modDir, Gallery.pictureFile(m.levelFileName)));
        }

        Level hub = build(maps);
        File out = new File(modDir, HUB_FILE);
        out.getAbsoluteFile().getParentFile().mkdirs();
        KryoSerializer.saveLevel(new FileHandle(out), hub);

        dungeons.ensureFirst(HUB_NAME, HUB_FILE);
        dungeons.save();
        return maps.size();
    }

    /** Tile x of the first column of the middle of the hall, where the player starts: three columns wide. */
    private static int middle(int mapCount) {
        return 1 + BAY * ((mapCount + 1) / 2);
    }

    /** Where picture i of the mod's own maps hangs: {x, north wall?}. They run west from the middle. */
    private static float[] ownSpot(int i, int mapCount) {
        return new float[] {middle(mapCount) - BAY * (i / 2) - BAY / 2f, i % 2 == 0 ? 1 : 0};
    }

    /** Where My Maps slot n hangs: {x, north wall?}. They run east from the middle. */
    private static float[] slotSpot(int n, int mapCount) {
        return new float[] {middle(mapCount) + 3 + BAY * ((n - 1) / 2) + BAY / 2f, Gallery.slotOnNorthWall(n) ? 1 : 0};
    }

    static Level build(List<DungeonList.Entry> maps) {
        int mid = middle(maps.size());
        int east = mid + 3 + BAY * ((MY_MAPS_SLOTS + 1) / 2); // first column past the hall
        int w = Math.max(east, MY_MAPS_SLOTS + 1) + 1, h = PASSAGE_Y + 2 + SKILLS.length;
        Tile[] tiles = new Tile[w * h];
        for (int y = HALL_TOP; y <= HALL_BOTTOM; y++) {
            for (int x = 1; x < east; x++) tiles[x + y * w] = open(Gallery.FLOOR, Gallery.CEIL);
        }
        for (int row = 0; row <= SKILLS.length; row++) {
            for (int n = 1; n <= MY_MAPS_SLOTS; n++) tiles[n + (PASSAGE_Y + row) * w] = open(Gallery.FLOOR, Gallery.CEIL);
        }
        float northWall = HALL_TOP, southWall = HALL_BOTTOM + 1, centreY = (HALL_TOP + HALL_BOTTOM + 1) / 2f;

        Level level = new Level();
        level.width = w;
        level.height = h;
        level.tiles = tiles;
        level.tileMaterials = new TileMaterials[w * h];
        level.entities = new Array<>();
        level.non_collidable_entities = new Array<>();
        level.static_entities = new Array<>();
        level.editorMarkers = new Array<>();

        // Start in the middle, facing east, toward the player's own maps.
        EditorMarker start = new EditorMarker(GenInfo.Markers.playerStart, mid + 1, (HALL_TOP + HALL_BOTTOM) / 2);
        start.rot = 90;
        level.editorMarkers.add(start);
        level.entities.add(marker(ARRIVAL_MARKER, mid + 1.5f, centreY, 0));

        // Which way is which.
        level.entities.add(sign("< DOOM DELVER MAPS          YOUR MAPS >", mid + 1.5f, northWall + 0.04f, Gallery.z(1.55f), 0, Color.WHITE, 0.6f));
        level.entities.add(sign("WALK INTO A PICTURE\\nTO PLAY ITS MAP", mid + 1.5f, northWall + 0.04f, Gallery.z(1.05f), 0,
                new Color(1f, 0.85f, 0.5f, 1f), 0.55f));
        // How to get maps of your own, for a player who has none yet. It stays: the hub can't tell.
        level.entities.add(sign("ADD YOUR OWN DOOM MAPS\\nPress Use", mid + 1.5f, southWall - 0.04f, Gallery.z(1.2f), 180,
                new Color(0.55f, 0.85f, 1f, 1f), 0.55f));
        Trigger help = new Trigger();
        help.x = mid + 1.5f;
        help.y = southWall - 0.3f;
        help.z = Gallery.z(0f);
        help.collision.set(0.6f, 0.3f, 1.6f);
        help.triggerType = Trigger.TriggerType.USE;
        help.useVerb = "READ";
        // About 50 letters a line is all that fits across a 1280 by 800 screen.
        help.message = "Any Doom WAD you own can be added here.\nOn Delver's main menu, press Mod Tools,\nthen Import Doom maps.\n"
                + "No Mod Tools there? Doom Delver's page\non the Steam Workshop says how to get it.";
        help.messageTime = 12f;
        help.messageSize = 1f;
        help.triggerResets = true;
        help.triggerResetTime = 60;
        makeUsable(help);
        level.entities.add(help);

        // Doom Delver's own maps: a picture each, and a marker in front of it for coming back.
        for (int i = 0; i < maps.size(); i++) {
            DungeonList.Entry m = maps.get(i);
            float[] at = ownSpot(i, maps.size());
            boolean north = at[1] > 0;
            TriggeredWarp warp = new TriggeredWarp();
            warp.levelToLoad = m.levelFileName;
            warp.levelName = m.levelName;
            warp.levelTheme = m.theme;
            warp.fogStart = m.fogStart;
            warp.fogEnd = m.fogEnd;
            warp.fogColor = new Color(m.fogR, m.fogG, m.fogB, 1f);
            warp.spawnMonsters = false;
            Gallery.hang(level, at[0], north ? northWall : southWall, north, Gallery.pictureFile(m.levelFileName), m.levelName, warp);
            level.entities.add(marker(Gallery.frameMarker(m.levelFileName), at[0], north ? northWall + Gallery.BACK : southWall - Gallery.BACK,
                    north ? 270 : 90));
        }

        // My Maps: a placeholder per slot for its picture (filled in by a My Maps mod), the marker in front
        // of it, and a hidden warp for exits that lead on to that slot.
        for (int n = 1; n <= MY_MAPS_SLOTS; n++) {
            float[] at = slotSpot(n, maps.size());
            boolean north = at[1] > 0;
            level.entities.add(prefab(MY_MAPS_CATEGORY, Gallery.slotEntity(n), at[0], north ? northWall : southWall));
            level.entities.add(marker(Gallery.frameMarker(slotFile(n)), at[0], north ? northWall + Gallery.BACK : southWall - Gallery.BACK,
                    north ? 270 : 90));

            TriggeredWarp warp = new TriggeredWarp();
            warp.id = slotTrigger(n);
            warp.x = n + 0.5f;
            warp.y = PASSAGE_Y + 0.5f;
            warp.z = Gallery.z(0f) + 2f;
            warp.triggerType = Trigger.TriggerType.USE; // fired by id only: not solid, so it can't be picked
            warp.isSolid = false;
            warp.levelToLoad = slotFile(n);
            warp.levelName = "My map " + n;
            warp.levelTheme = "DUNGEON";
            warp.fogStart = 4;
            warp.fogEnd = 30;
            warp.fogColor = new Color(0f, 0f, 0f, 1f);
            warp.spawnMonsters = false;
            warp.music = Music.track(n); // there only if the player's importer made it; silent otherwise
            level.entities.add(warp);
        }

        // The way on to each slot, for exits that lead to a next map: a row of the passage for slots with a
        // single level, and a row per skill below it, each with its own hidden warp.
        for (int row = 0; row <= SKILLS.length; row++) {
            for (int n = 1; n <= MY_MAPS_SLOTS; n++) {
                String warpId = row == 0 ? slotTrigger(n) : slotTrigger(n, row - 1);
                float px = n + 0.5f, py = PASSAGE_Y + row + 0.5f;
                if (row > 0) {
                    TriggeredWarp warp = new TriggeredWarp();
                    warp.id = warpId;
                    warp.x = px;
                    warp.y = py;
                    warp.z = Gallery.z(0f) + 2f;
                    warp.triggerType = Trigger.TriggerType.USE; // fired by id only: not solid, so it can't be picked
                    warp.isSolid = false;
                    warp.levelToLoad = slotFile(n, row - 1);
                    warp.levelName = "My map " + n;
                    warp.levelTheme = "DUNGEON";
                    warp.fogStart = 4;
                    warp.fogEnd = 30;
                    warp.fogColor = new Color(0f, 0f, 0f, 1f);
                    warp.spawnMonsters = false;
                    warp.music = Music.track(n);
                    level.entities.add(warp);
                }
                level.entities.add(marker(row == 0 ? slotMarker(n) : slotMarker(n, row - 1), px, py, 90));
                Trigger on = new Trigger();
                on.x = px;
                on.y = py;
                on.z = Gallery.z(0.3f);
                on.collision.set(0.25f, 0.25f, 1.5f);
                on.triggerType = Trigger.TriggerType.PLAYER_TOUCHED;
                on.isSolid = false;
                on.triggersId = warpId;
                on.triggerResets = true;
                on.triggerResetTime = 60;
                on.triggerDelay = 10; // let the hub finish coming back first
                level.entities.add(on);
            }
        }

        // Light down the middle of the hall, and braziers where the player starts.
        for (int x = 2; x < east; x += 3) {
            level.entities.add(light(x + 0.5f, centreY, Gallery.z(1.9f), new Color(0.8f, 0.76f, 0.7f, 1f), 4.5f));
        }
        level.entities.add(prefab("Generator", "Temple Brazier", mid + 0.3f, HALL_TOP + 0.3f));
        level.entities.add(prefab("Generator", "Temple Brazier", mid + 2.7f, HALL_TOP + 0.3f));
        return level;
    }

    private static Prefab prefab(String category, String name, float x, float y) {
        Prefab p = new Prefab(category, name);
        p.x = x;
        p.y = y;
        p.z = Gallery.z(0f);
        return p;
    }

    /** A place to arrive, facing a Doom-style angle: 0 east, 90 north, 180 west, 270 south. */
    private static WarpMarker marker(String id, float x, float y, int doomAngle) {
        WarpMarker m = new WarpMarker();
        m.id = id;
        m.x = x;
        m.y = y;
        m.z = Gallery.z(0f);
        m.rotation.z = doomAngle;
        return m;
    }

    /**
     * A "BACK TO MAP SELECT" portal: an exit warp that returns the player to the level they came from,
     * onto the hub's arrival pad (if that level has one; otherwise where they left it).
     */
    static TriggeredWarp returnWarp(float x, float y, float floorHeight) {
        TriggeredWarp warp = new TriggeredWarp();
        warp.x = x;
        warp.y = y;
        warp.z = floorHeight + 0.5f;
        warp.collision.set(0.35f, 0.35f, 1.2f);
        warp.triggerType = Trigger.TriggerType.USE;
        warp.isExit = true;
        warp.useVerb = "BACK TO";
        warp.levelName = "MAP SELECT";
        warp.toWarpMarkerId = ARRIVAL_MARKER;
        makeUsable(warp);
        return warp;
    }

    /**
     * The player can only "use" what the crosshair pick finds, and Player.pickEntity only searches the level's
     * spatial hash, which holds solid entities (Level.updateSpatialHash). So a Use trigger must be solid; with
     * ignorePlayerCollision the player still walks through it.
     */
    static void makeUsable(Trigger t) {
        t.isSolid = true;
        t.ignorePlayerCollision = true;
    }

    static Text sign(String text, float x, float y, float z, int rotation, Color color, float scale) {
        Text t = new Text();
        t.text = text;
        t.x = x;
        t.y = y;
        t.z = z;
        t.rotation.z = rotation;
        t.textColor = new Color(color);
        t.scale = scale;
        t.fullbrite = true;
        return t;
    }

    static Light light(float x, float y, float z, Color color, float range) {
        Light l = new Light();
        l.x = x;
        l.y = y;
        l.z = z;
        l.isDynamic = false;
        l.lightColor = new Color(color);
        l.range = range;
        return l;
    }

    private static Tile open(float floor, float ceil) {
        Tile t = new Tile();
        t.blockMotion = false;
        t.renderSolid = false;
        t.tileSpaceType = Tile.TileSpaceType.EMPTY;
        t.floorHeight = floor;
        t.ceilHeight = ceil;
        return t;
    }

    private HubBuilder() {}
}
