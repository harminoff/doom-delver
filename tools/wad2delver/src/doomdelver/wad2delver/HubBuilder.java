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
import com.interrupt.dungeoneer.entities.triggers.TriggeredDialogue;
import com.interrupt.dungeoneer.entities.triggers.TriggeredTeleportPlayer;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.generator.GenInfo;
import com.interrupt.dungeoneer.serializers.KryoSerializer;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.dungeoneer.tiles.TileMaterials;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the map selector: a small room where a menu (Delver's dialogue window, see {@link MenuStory})
 * lists every level in dungeons.dat. The hub is saved as levels/map-select.bin with its menu in
 * data/map-select.json, and made the first entry of dungeons.dat, so a new game starts in it.
 *
 * Room (tile y grows southward): open tiles x 1..5, y 1..4. The map board is on the north wall at x 3;
 * the arrival pad is tile (3, 3).
 * - Standing on the pad opens the menu (a touch trigger that re-arms after a second).
 * - Whenever the menu closes, the player is moved off the pad to stand facing the board, so it doesn't
 *   reopen straight away. Use on the board opens it again.
 * - Choosing a map fires a hidden TriggeredWarp ({@link MenuStory#mapTrigger}) when the window closes.
 * - Return portals in converted maps put the player back on the pad ({@link #ARRIVAL_MARKER}), so the
 *   menu opens again on return.
 *
 * A closed passage south of the room (y 7, one tile per My Maps slot) is where an exit that leads to a
 * next map arrives: standing there fires that slot's warp at once, so the player goes from map to map with
 * the hub only passed through. Each map is still entered from the hub, so its return portal comes back here.
 *
 * Text signs read correctly from the side given by their rotation: 0 = from the south,
 * 90 = from the east, 180 = from the north, 270 = from the west.
 */
public final class HubBuilder {
    public static final String HUB_FILE = "levels/map-select.bin";
    public static final String HUB_NAME = "Map Select";
    /** The menu story, relative to the mod's data folder (TriggeredDialogue reads data/ + messageFile). */
    public static final String MENU_FILE = "map-select.json";
    /** Warp marker on the arrival pad; return portals in converted maps send the player here. */
    public static final String ARRIVAL_MARKER = "hub-arrival";
    private static final String BOARD_MARKER = "hub-board";
    private static final String STEP_BACK = "hub-step-back";

    /**
     * My Maps: room for players' own imports, kept in a separate local mod (see {@link MyMaps}) so the Workshop
     * copy of this mod stays untouched. The hub reserves {@link #MY_MAPS_SLOTS} hidden warps to fixed file names
     * this mod never ships, and a prefab placeholder for the "MY MAPS" board. The board's entity is defined
     * only by a My Maps mod (entity data merges across mods), so without one nothing appears.
     */
    public static final int MY_MAPS_SLOTS = 30;
    public static final String MY_MAPS_CATEGORY = "Doom Delver My Maps";
    public static final String MY_MAPS_BOARD = "Board";
    /** Row of the closed passage that leads on to the slots. */
    private static final int PASSAGE_Y = 7;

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

    static {
        Offline.init(); // Trigger's constructor needs the game's string table (see Offline)
    }

    /** Rebuilds the hub and its menu from the mod's dungeons.dat and saves all three. Returns the number of maps. */
    public static int rebuild(File modDir) throws IOException {
        DungeonList dungeons = new DungeonList(new File(modDir, "data/dungeons.dat"));
        List<DungeonList.Entry> maps = new ArrayList<>();
        for (DungeonList.Entry e : dungeons.entries()) {
            if (!e.levelFileName.equalsIgnoreCase(HUB_FILE)) maps.add(e);
        }

        Level hub = build(maps);
        File out = new File(modDir, HUB_FILE);
        out.getAbsoluteFile().getParentFile().mkdirs();
        KryoSerializer.saveLevel(new FileHandle(out), hub);
        File menu = new File(modDir, "data/" + MENU_FILE);
        menu.getAbsoluteFile().getParentFile().mkdirs();
        Files.write(menu.toPath(), MenuStory.build(maps).getBytes(StandardCharsets.UTF_8));

        dungeons.ensureFirst(HUB_NAME, HUB_FILE);
        dungeons.save();
        return maps.size();
    }

    static Level build(List<DungeonList.Entry> maps) {
        int w = MY_MAPS_SLOTS + 2, h = 9;
        Tile[] tiles = new Tile[w * h];
        for (int y = 1; y <= 4; y++) {
            for (int x = 1; x <= 5; x++) tiles[x + y * w] = open(-0.5f, 1.0f);
        }
        for (int n = 1; n <= MY_MAPS_SLOTS; n++) tiles[n + PASSAGE_Y * w] = open(-0.5f, 1.0f);

        Level level = new Level();
        level.width = w;
        level.height = h;
        level.tiles = tiles;
        level.tileMaterials = new TileMaterials[w * h];
        level.entities = new Array<>();
        level.non_collidable_entities = new Array<>();
        level.static_entities = new Array<>();
        level.editorMarkers = new Array<>();

        // Start on the pad, facing the board (north).
        EditorMarker start = new EditorMarker(GenInfo.Markers.playerStart, 3, 3);
        start.rot = 0;
        level.editorMarkers.add(start);
        level.entities.add(marker(ARRIVAL_MARKER, 3.5f, 3.5f));
        level.entities.add(marker(BOARD_MARKER, 3.5f, 2.1f));

        // The menu opens on the pad...
        TriggeredDialogue pad = menu();
        pad.x = 3.5f;
        pad.y = 3.5f;
        pad.z = 0.3f;
        pad.collision.set(0.25f, 0.25f, 1.5f);
        pad.triggerType = Trigger.TriggerType.PLAYER_TOUCHED;
        pad.isSolid = false;
        pad.triggerResets = true;
        pad.triggerResetTime = 60; // a second; the step-back below moves the player off first
        pad.triggerDelay = 30;     // half a second after arriving, so the game has finished starting up
        level.entities.add(pad);
        level.entities.add(light(3.5f, 3.5f, 0.3f, new Color(1f, 0.75f, 0.3f, 1f), 1.2f)); // marks the pad

        // ...and from the board, with Use.
        TriggeredDialogue board = menu();
        board.x = 3.5f;
        board.y = 1.3f;
        board.z = 0f;
        board.collision.set(0.4f, 0.3f, 1.2f);
        board.triggerType = Trigger.TriggerType.USE;
        board.useVerb = "CHOOSE A MAP";
        makeUsable(board);
        level.entities.add(board);
        level.entities.add(sign("MAP SELECT\\nPress Use", 3.5f, 1.06f, 1.0f, 0, Color.WHITE, 0.9f));

        // When the menu closes, stand the player in front of the board, off the pad.
        TriggeredTeleportPlayer stepBack = new TriggeredTeleportPlayer();
        stepBack.id = STEP_BACK;
        stepBack.toWarpMarkerId = BOARD_MARKER;
        stepBack.x = 1.5f;
        stepBack.y = 4.5f;
        stepBack.z = 0f;
        stepBack.triggerType = Trigger.TriggerType.USE; // never used directly: not solid, so it can't be picked
        stepBack.isSolid = false;
        stepBack.triggerResets = true;
        stepBack.triggerResetTime = 0;
        level.entities.add(stepBack);

        // One hidden warp per map, fired by the menu.
        for (int i = 0; i < maps.size(); i++) {
            DungeonList.Entry m = maps.get(i);
            TriggeredWarp warp = new TriggeredWarp();
            warp.id = MenuStory.mapTrigger(i);
            warp.x = 5.5f;
            warp.y = 4.5f;
            warp.z = 0f;
            warp.triggerType = Trigger.TriggerType.USE; // fired by id only: not solid, so it can't be picked
            warp.isSolid = false;
            warp.levelToLoad = m.levelFileName;
            warp.levelName = m.levelName;
            warp.levelTheme = m.theme;
            warp.fogStart = m.fogStart;
            warp.fogEnd = m.fogEnd;
            warp.fogColor = new Color(m.fogR, m.fogG, m.fogB, 1f);
            warp.spawnMonsters = false;
            level.entities.add(warp);
        }

        // My Maps: one hidden warp per slot, and the board's placeholder on the west wall (filled in by a My Maps mod).
        for (int n = 1; n <= MY_MAPS_SLOTS; n++) {
            TriggeredWarp warp = new TriggeredWarp();
            warp.id = slotTrigger(n);
            warp.x = 5.5f;
            warp.y = 4.5f;
            warp.z = 0f;
            warp.triggerType = Trigger.TriggerType.USE; // fired by id only
            warp.isSolid = false;
            warp.levelToLoad = slotFile(n);
            warp.levelName = "My map " + n;
            warp.levelTheme = "DUNGEON";
            warp.fogStart = 4;
            warp.fogEnd = 30;
            warp.fogColor = new Color(0f, 0f, 0f, 1f);
            warp.spawnMonsters = false;
            level.entities.add(warp);
        }
        level.entities.add(prefab(MY_MAPS_CATEGORY, MY_MAPS_BOARD, 1.35f, 2.7f));

        // The way on to each slot, for exits that lead to a next map.
        for (int n = 1; n <= MY_MAPS_SLOTS; n++) {
            level.entities.add(marker(slotMarker(n), n + 0.5f, PASSAGE_Y + 0.5f));
            Trigger on = new Trigger();
            on.x = n + 0.5f;
            on.y = PASSAGE_Y + 0.5f;
            on.z = 0.3f;
            on.collision.set(0.25f, 0.25f, 1.5f);
            on.triggerType = Trigger.TriggerType.PLAYER_TOUCHED;
            on.isSolid = false;
            on.triggersId = slotTrigger(n);
            on.triggerResets = true;
            on.triggerResetTime = 60;
            on.triggerDelay = 10; // let the hub finish coming back first
            level.entities.add(on);
        }

        // Set dressing: lit braziers either side of the board, and an overhead light.
        level.entities.add(prefab("Generator", "Temple Brazier", 1.6f, 1.6f));
        level.entities.add(prefab("Generator", "Temple Brazier", 5.4f, 1.6f));
        level.entities.add(light(3.5f, 2.5f, 0.9f, new Color(0.7f, 0.7f, 0.75f, 1f), 4f));
        return level;
    }

    private static Prefab prefab(String category, String name, float x, float y) {
        Prefab p = new Prefab(category, name);
        p.x = x;
        p.y = y;
        p.z = 0f; // floor -0.5, plus 0.5
        return p;
    }

    private static TriggeredDialogue menu() {
        TriggeredDialogue d = new TriggeredDialogue();
        d.messageFile = MENU_FILE;
        d.triggerIdAfter = STEP_BACK;
        d.pausesGame = true;
        return d;
    }

    private static WarpMarker marker(String id, float x, float y) {
        WarpMarker m = new WarpMarker();
        m.id = id;
        m.x = x;
        m.y = y;
        m.z = 0f; // floor -0.5, plus 0.5
        m.rotation.z = 90; // Doom-style angle: the player faces north, toward the board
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
