package doomdelver.wad2delver;

import com.interrupt.dungeoneer.entities.Door;
import com.interrupt.dungeoneer.entities.Prefab;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.tiles.Tile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Things the tile grid can't show, added as entities: doors and thin columns.
 *
 * Doors: the layout is built with every door sector open (see {@link Converter}), so a door is only a gap.
 * Here each door sector that starts closed gets Delver {@link Door}s that slide up when used. A Delver door
 * is one tile wide and one tile tall, so a door gets one panel per tile across the passage, linked to open
 * together, and the ceiling over the panels is lowered to door height (a lintel).
 *
 * Columns: a pillar narrower than a tile leaves its tile open and disappears. Each small solid shape
 * (a closed loop of one-sided lines, or a small closed sector) whose tile came out open gets a Delver
 * column set piece at its centre.
 */
final class Fixtures {
    /** Height of a Delver door, in tiles. */
    private static final float DOOR_HEIGHT = 1f;
    /** Doors wider than this many tiles are left as open gaps. */
    private static final int MAX_DOOR_TILES = 8;
    /** How many tiles a row of panels may grow at each end to reach a wall. */
    private static final int SEAL_REACH = 1;
    /** Largest solid shape treated as a column, in tiles: anything bigger fills a tile of its own. */
    private static final double MAX_COLUMN = 0.875;
    private static final double MIN_COLUMN = 0.1;
    private static final String COLUMNS = "Architecture Meshes";

    /** One converted door: its Doom sector and the Delver doors (panels) standing in it. */
    static final class DoorSet {
        int sector;
        String id;
        List<Door> panels = new ArrayList<>();
        /** True if the panels stand in a row along x (the passage runs along y). */
        boolean acrossX;
        /** The middle of the row of panels, and the entity height of its floor. */
        float cx, cy, z;
    }

    // Doom door lines. Manual ones are used on the door itself; the others open the doors with their tag.
    private static final int[] MANUAL_PLAIN = {1, 31, 117, 118};
    // Doom's fast ("blazing") doors move at four times the speed: the ones used by hand, and the ones
    // opened from a line with their tag (walked over, switches, and every switch that needs a key).
    private static final int[] FAST_MANUAL = {117, 118};
    private static final int[] FAST_TAGGED = {105, 106, 108, 109, 111, 112, 114, 115, 99, 133, 134, 135, 136, 137};
    /** How long a fast door takes to open or shut, in the game's frames; its own doors take 60. */
    static final float FAST_DOOR_FRAMES = 15f;

    /** True if any line that works this sector as a door is one of Doom's fast door lines. */
    private static boolean fastDoor(DoomMap map, int s) {
        int tag = map.sectors[s].tag;
        for (DoomMap.Line l : map.lines) {
            if (in(FAST_MANUAL, l.special) && map.sectorOf(l.back) == s) return true;
            if (tag != 0 && l.tag == tag && in(FAST_TAGGED, l.special)) return true;
        }
        return false;
    }

    /** True for a door {@link #addDoors} made fast. */
    static boolean isFast(Door door) {
        try {
            java.lang.reflect.Field f = Door.class.getDeclaredField("speed");
            f.setAccessible(true);
            return f.getFloat(door) < 60f;
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** A door's speed is the time it takes, and is private: its timers start out equal to it (a shut door). */
    private static void makeFast(Door door) {
        try {
            for (String name : new String[] {"speed", "animateSpeed", "animateTime", "lastAnimateTime"}) {
                java.lang.reflect.Field f = Door.class.getDeclaredField(name);
                f.setAccessible(true);
                f.setFloat(door, FAST_DOOR_FRAMES);
            }
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }
    private static final int[][] MANUAL_KEY = {{26, 32}, {27, 34}, {28, 33}};         // blue, yellow, red
    private static final int[][] SWITCH_KEY = {{99, 133}, {136, 137}, {134, 135}};    // blue, yellow, red
    private static final int[] WALK = {2, 4, 86, 90, 105, 106, 108, 109};
    private static final int[] SWITCH = {29, 61, 63, 103, 111, 112, 114, 115, 46};    // 46 is shot, not used
    private static final int[][] KEY_THINGS = {{5, 40}, {6, 39}, {13, 38}};           // card and skull: blue, yellow, red
    private static final String[] COLOURS = {"blue", "yellow", "red"};
    private static final String[] KEY_NAMES = {"Blue key", "Yellow key", "Red key"};
    private static final int KEY_SPRITE = 8; // blue, yellow, red key cards: the second row of doomdelver-items.png
    private static final float[][] KEY_TINTS = {{0.3f, 0.5f, 1f}, {1f, 0.9f, 0.2f}, {1f, 0.25f, 0.2f}};
    // Doors that shut again after a wait. Key doors are left out: once unlocked they stay open.
    private static final int[] MANUAL_CLOSING = {1, 117};
    private static final int[] REMOTE_CLOSING = {4, 29, 63, 90, 105, 108, 111, 114};
    private static final int[] REMOTE_REPEATS = {63, 90, 105, 114};
    /** How long a door stays open before it shuts, in the game's ticks (60 a second). Doom waits 150 of its 35. */
    private static final float DOOR_WAIT = 270f;

    private static boolean in(int[] set, int v) {
        for (int x : set) if (x == v) return true;
        return false;
    }

    /**
     * Key doors and doors worked from elsewhere, as in Doom.
     *
     * A door with a key line needs the key of its colour. Delver's own key opens any lock and is used up,
     * so a Doom key is an item of its own that is kept, named by its colour, and a key door can't be opened
     * by hand at all: walking up to it checks for the key (a touch box round the door) and opens it, or
     * says which key is missing. A coloured light marks each side of the door. Once open it stays open.
     * A colour whose key can't be placed where the player can reach it leaves its doors unlocked.
     *
     * A door with no line of its own to use, only switches or walk-over lines elsewhere, can't be opened by
     * hand: each switch becomes a button on the tile in front of it and each walk-over line a touch trigger
     * on the tiles it crosses. If none of a door's triggers is reachable the door opens by hand after all.
     *
     * A door whose Doom line shuts it again (open, wait, close) does that here: see {@link #addCloser}.
     * Any other door stays open once opened.
     */
    static void addLocksAndSwitches(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, Converter.Options o,
                                    boolean[] reserved, Converter.Result r, List<DoorSet> doors) {
        int w = g.w, h = g.h, u = g.u;
        int skillBit = o.skill <= 1 ? 1 : o.skill >= 3 ? 4 : 2;
        // What each door sector's lines say about it.
        Map<Integer, Integer> colour = new HashMap<>();       // sector -> 0..2
        Set<Integer> byHand = new HashSet<>();
        Set<Integer> closesByHand = new HashSet<>();
        Map<Integer, List<DoomMap.Line>> remote = new HashMap<>(); // sector -> its switch and walk-over lines
        Map<Integer, List<Integer>> byTag = new HashMap<>();
        for (int s = 0; s < map.sectors.length; s++) {
            if (map.sectors[s].tag != 0) byTag.computeIfAbsent(map.sectors[s].tag, k -> new ArrayList<>()).add(s);
        }
        for (DoomMap.Line l : map.lines) {
            int back = map.sectorOf(l.back);
            if (back >= 0 && in(MANUAL_PLAIN, l.special)) byHand.add(back);
            if (back >= 0 && in(MANUAL_CLOSING, l.special)) closesByHand.add(back);
            for (int c = 0; c < 3; c++) {
                if (back >= 0 && in(MANUAL_KEY[c], l.special)) colour.put(back, c);
                if (in(SWITCH_KEY[c], l.special)) for (int s : byTag.getOrDefault(l.tag, new ArrayList<>())) colour.put(s, c);
            }
            if (l.tag != 0 && (in(WALK, l.special) || in(SWITCH, l.special))) {
                for (int s : byTag.getOrDefault(l.tag, new ArrayList<>())) remote.computeIfAbsent(s, k -> new ArrayList<>()).add(l);
            }
        }

        // Keys.
        int[] doorsOf = new int[3];
        for (DoorSet d : doors) if (colour.containsKey(d.sector)) doorsOf[colour.get(d.sector)]++;
        for (int c = 0; c < 3; c++) {
            if (doorsOf[c] == 0) continue;
            List<DoomMap.Thing> keys = new ArrayList<>();
            List<int[]> tilesAt = new ArrayList<>();
            for (DoomMap.Thing t : map.things) {
                if (!in(KEY_THINGS[c], t.type) || (t.flags & 16) != 0 || (t.flags & skillBit) == 0) continue;
                int[] at = Converter.tileOf(g, t.x, t.y);
                if (!Converter.standable(ras.tiles, w, h, at[0], at[1])) {
                    int[] near = Converter.nearestOpen(ras.tiles, w, h, at[0], at[1], null);
                    if (near == null || Math.max(Math.abs(near[0] - at[0]), Math.abs(near[1] - at[1])) > 1) continue;
                    at = near;
                }
                if (r.reachableMask != null && !r.reachableMask[at[0] + at[1] * w]) continue;
                keys.add(t);
                tilesAt.add(at);
            }
            if (keys.isEmpty()) {
                r.doorsUnlockedNoKey += doorsOf[c];
                r.notes += doorsOf[c] + " " + COLOURS[c] + " door(s) left unlocked: no " + COLOURS[c] + " key the player can reach.\n";
                continue;
            }
            for (DoorSet d : doors) {
                if (!Integer.valueOf(c).equals(colour.get(d.sector))) continue;
                for (Door p : d.panels) {
                    p.isLocked = true;
                    p.takesKey = false;
                    p.getsStuckOpen = true;
                }
                addKeyLock(level, d, c);
                r.lockedDoors++;
            }
            level.entities.add(hidden(message("need-" + COLOURS[c] + "-key", "You need the " + COLOURS[c] + " key to open this door."), 0.5f, 0.5f, 0f));
            for (int k = 0; k < keys.size(); k++) {
                int[] at = tilesAt.get(k);
                Tile t = ras.tiles[at[0] + at[1] * w];
                float px = at[0] + 0.5f, py = at[1] + 0.5f;
                // The game's key for its size and sound, but an ordinary item: a real Key is counted, not carried.
                // Its picture is the mod's own key card of that colour (the game doesn't tint a lit sprite).
                com.interrupt.dungeoneer.entities.items.Key look = new com.interrupt.dungeoneer.entities.items.Key(px, py);
                com.interrupt.dungeoneer.entities.Item key = new com.interrupt.dungeoneer.entities.Item();
                key.x = px;
                key.y = py;
                key.z = t.getFloorHeight(px, py) + 0.5f;
                key.tex = KEY_SPRITE + c;
                key.spriteAtlas = "doomdelver_items";
                // Doom's own card or skull, if the player has its sprites.
                Textures.Tex own = o.sprites == null ? null
                        : o.sprites.sprite("BYR".charAt(c) + (keys.get(k).type == KEY_THINGS[c][0] ? "KEYA0" : "SKUA0"));
                if (own != null) {
                    key.tex = own.index;
                    key.spriteAtlas = own.atlas;
                }
                key.artType = look.artType;
                key.collision.set(look.collision);
                key.yOffset = 0f;
                key.shadowType = look.shadowType;
                key.pickupSound = look.pickupSound;
                key.isPickup = look.isPickup;
                key.itemType = com.interrupt.dungeoneer.entities.Item.ItemType.junk;
                key.name = KEY_NAMES[c];
                level.entities.add(key);
                r.keysPlaced++;
                r.keyThingsUsed.add(keys.get(k));
            }
        }

        // Doors worked from a switch or a walk-over line.
        Set<Integer> worked = new HashSet<>();
        for (DoorSet d : doors) {
            List<DoomMap.Line> lines = remote.get(d.sector);
            if (lines == null || byHand.contains(d.sector) || colour.containsKey(d.sector)) continue;
            List<com.interrupt.dungeoneer.entities.Entity> made = new ArrayList<>();
            boolean reachable = false;
            Set<Integer> used = new HashSet<>();
            // It shuts again only if every line that works it says so.
            boolean closes = true;
            for (DoomMap.Line l : lines) closes &= in(REMOTE_CLOSING, l.special);
            String fires = closes ? d.id + "," + d.id + "-shut" : d.id;
            for (DoomMap.Line l : lines) {
                // A line that can be used again re-arms once the door has had time to shut.
                boolean again = closes && in(REMOTE_REPEATS, l.special);
                double x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
                double len = Math.hypot(x2 - x1, y2 - y1);
                if (len == 0) continue;
                if (in(SWITCH, l.special)) {
                    double fx = (y2 - y1) / len, fy = -(x2 - x1) / len; // unit normal toward the front (right) side
                    int[] t = Converter.tileOf(g, (x1 + x2) / 2 + fx * u * 0.35, (y1 + y2) / 2 + fy * u * 0.35);
                    int[] at = Converter.nearestOpen(ras.tiles, w, h, t[0], t[1], null);
                    if (at == null || Math.max(Math.abs(at[0] - t[0]), Math.abs(at[1] - t[1])) > 1 || !used.add(-1 - (at[0] + at[1] * w))) continue;
                    Tile tile = ras.tiles[at[0] + at[1] * w];
                    com.interrupt.dungeoneer.entities.triggers.ButtonModel b = button(fires);
                    b.message = "A door opens.";
                    b.triggerResets = again;
                    b.triggerResetTime = DOOR_WAIT + 120f;
                    mount(b, ras.tiles, w, h, at[0], at[1], -fx, fy);
                    made.add(b);
                    made.add(glow(b, at[0] + 0.5f, at[1] + 0.5f));
                    reachable |= r.reachableMask == null || r.reachableMask[at[0] + at[1] * w];
                } else {
                    int steps = Math.max(1, (int) (len / (u / 8.0)));
                    for (int k = 0; k <= steps; k++) {
                        int[] t = Converter.tileOf(g, x1 + (x2 - x1) * k / steps, y1 + (y2 - y1) * k / steps);
                        if (t[0] < 0 || t[1] < 0 || t[0] >= w || t[1] >= h) continue;
                        int i = t[0] + t[1] * w;
                        Tile tile = ras.tiles[i];
                        if (tile == null || tile.blockMotion || !used.add(i)) continue;
                        com.interrupt.dungeoneer.entities.triggers.Trigger touch = new com.interrupt.dungeoneer.entities.triggers.Trigger();
                        touch.x = t[0] + 0.5f;
                        touch.y = t[1] + 0.5f;
                        touch.z = tile.floorHeight + 0.3f;
                        touch.collision.set(0.45f, 0.45f, 1.5f);
                        touch.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED;
                        touch.triggersId = fires;
                        touch.triggerResets = again;
                        touch.triggerResetTime = DOOR_WAIT + 120f;
                        made.add(touch);
                        reachable |= r.reachableMask == null || r.reachableMask[i];
                    }
                }
            }
            if (made.isEmpty() || !reachable) {
                r.remoteDoorsByHand++;
                continue;
            }
            for (com.interrupt.dungeoneer.entities.Entity e : made) level.entities.add(e);
            for (Door p : d.panels) {
                p.isLocked = true;        // "opens elsewhere" when used
                p.takesKey = false;
                p.getsStuckOpen = !closes; // a second trigger doesn't shut it again
            }
            if (closes) {
                addCloser(level, d);
                r.closingDoors++;
            }
            r.remoteDoors++;
            r.doorTriggers += made.size();
            worked.add(d.sector);
        }

        // Doors opened by hand that shut again.
        for (DoorSet d : doors) {
            if (worked.contains(d.sector) || colour.containsKey(d.sector) || !closesByHand.contains(d.sector)) continue;
            addCloser(level, d);
            r.closingDoors++;
        }
    }

    /**
     * Makes a door shut again a while after it opens. A Delver door has no timer, so two hidden triggers do
     * it: a door opened by hand tells "-used", which passes only the word "open" on to "-shut", and "-shut"
     * waits and then triggers the door, which shuts an open door. A door opened by a switch or a line has
     * that trigger start "-shut" itself. Shutting it by hand first means the timer opens it again once; it
     * then stays open until used. A door with someone standing in it doesn't shut.
     */
    private static void addCloser(Level level, DoorSet d) {
        for (Door p : d.panels) {
            p.getsStuckOpen = false;
            p.triggersId = d.id + "," + d.id + "-used";
        }
        com.interrupt.dungeoneer.entities.triggers.ConditionalTrigger used = new com.interrupt.dungeoneer.entities.triggers.ConditionalTrigger();
        used.id = d.id + "-used";
        used.triggerPropogates = true; // takes the door's "open" or "close" as its value
        used.compareType = com.interrupt.dungeoneer.entities.triggers.ConditionalTrigger.CompareType.EQUAL;
        used.testValue = "open";
        used.triggersId = d.id + "-shut";
        used.triggerResets = true;
        used.triggerResetTime = 0f;
        level.entities.add(hidden(used, d.cx, d.cy, d.z));
        com.interrupt.dungeoneer.entities.triggers.Trigger shut = new com.interrupt.dungeoneer.entities.triggers.Trigger();
        shut.id = d.id + "-shut";
        shut.triggerDelay = DOOR_WAIT;
        shut.triggersId = d.id;
        shut.triggerResets = true;
        shut.triggerResetTime = 1f;
        level.entities.add(hidden(shut, d.cx, d.cy, d.z));
    }

    /** The touch box that opens a key door for a player carrying its key, and the lights that show its colour. */
    private static void addKeyLock(Level level, DoorSet d, int c) {
        // Opened once: a second pass through the box must not start the door opening again.
        com.interrupt.dungeoneer.entities.triggers.Trigger once = new com.interrupt.dungeoneer.entities.triggers.Trigger();
        once.id = d.id + "-unlock";
        once.triggersId = d.id;
        once.triggerResets = false;
        level.entities.add(hidden(once, d.cx, d.cy, d.z));

        com.interrupt.dungeoneer.entities.triggers.TriggeredInventoryCheck check = new com.interrupt.dungeoneer.entities.triggers.TriggeredInventoryCheck();
        check.x = d.cx;
        check.y = d.cy;
        check.z = d.z - 0.2f;
        float across = d.panels.size() * 0.5f, reach = 0.75f;
        check.collision.set(d.acrossX ? across : reach, d.acrossX ? reach : across, 1.5f);
        check.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED;
        check.itemName = KEY_NAMES[c];
        check.compareType = com.interrupt.dungeoneer.entities.triggers.TriggeredInventoryCheck.CompareType.HAS_ITEM;
        check.compareAmount = 1;
        check.removeItems = false;
        check.triggersId = once.id;
        check.triggersOnFail = "need-" + COLOURS[c] + "-key";
        check.triggerResets = true;
        check.triggerResetTime = 150f; // the message again every few seconds, not every tick
        level.entities.add(check);

        for (int side = -1; side <= 1; side += 2) {
            com.interrupt.dungeoneer.entities.Light l = new com.interrupt.dungeoneer.entities.Light();
            l.x = d.cx + (d.acrossX ? 0f : side * 0.6f);
            l.y = d.cy + (d.acrossX ? side * 0.6f : 0f);
            l.z = d.z + 0.85f;
            l.isDynamic = false;
            l.lightColor = new com.badlogic.gdx.graphics.Color(KEY_TINTS[c][0], KEY_TINTS[c][1], KEY_TINTS[c][2], 1f);
            l.range = 1.6f;
            l.haloMode = com.interrupt.dungeoneer.entities.Entity.HaloMode.CORONA_ONLY;
            l.haloSize = 0.25f;
            level.entities.add(l);
        }
    }

    /**
     * What a sector's special says about standing in it, beyond its floor texture.
     *
     * A secret sector tells the player it was found, once, and counts in the game's own tally of secrets:
     * touch boxes on its tiles fire one hidden trigger carrying the game's secret flag.
     *
     * Doom's special 11 hurts and ends the level when the player is nearly dead, and its room has no way
     * out. The floor hurts as any damaging floor does (see {@link Surfaces}); here its tiles also get an
     * exit that goes off a few seconds after the player steps in.
     */
    static void addSectorEffects(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, Converter.Options o,
                                 Converter.Result r) {
        int w = g.w, h = g.h;
        Map<Integer, List<Integer>> secretTiles = new java.util.TreeMap<>();
        for (int i = 0; i < w * h; i++) {
            Tile t = ras.tiles[i];
            int s = ras.tileSector[i];
            if (t == null || t.blockMotion || s < 0 || s >= map.sectors.length) continue;
            if (r.reachableMask != null && !r.reachableMask[i]) continue;
            int special = map.sectors[s].special;
            if (Textures.secret(special)) secretTiles.computeIfAbsent(s, k -> new ArrayList<>()).add(i);
            if (Textures.endsLevel(special)) {
                com.interrupt.dungeoneer.entities.triggers.TriggeredWarp exit = Converter.exitWarp(i % w, i / w, t.floorHeight,
                        com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED, 11, o, r);
                exit.triggerDelay = 240f;
                level.entities.add(exit);
                r.deathExitTiles++;
            }
        }
        int number = 0;
        for (List<Integer> tiles : secretTiles.values()) {
            String id = "secret-" + (++number);
            Tile first = ras.tiles[tiles.get(0)];
            com.interrupt.dungeoneer.entities.triggers.Trigger found = message(id, "You found a secret!");
            found.isSecret = true;
            found.triggerResets = false;
            level.entities.add(hidden(found, tiles.get(0) % w + 0.5f, tiles.get(0) / w + 0.5f, first.floorHeight + 0.5f));
            for (int i : tiles) {
                com.interrupt.dungeoneer.entities.triggers.Trigger touch = new com.interrupt.dungeoneer.entities.triggers.Trigger();
                touch.x = i % w + 0.5f;
                touch.y = i / w + 0.5f;
                touch.z = ras.tiles[i].floorHeight + 0.3f;
                touch.collision.set(0.45f, 0.45f, 1.5f);
                touch.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED;
                touch.triggersId = id;
                touch.triggerResets = false;
                level.entities.add(touch);
                r.secretTiles++;
            }
            r.secrets++;
        }
    }

    /** The game's own crusher block: one tile square and three tiles tall, standing on its entity's height. */
    private static final String BLOCK_MESH = "meshes/Temple/crusher.obj", BLOCK_TEXTURE = "textures/Temple/temple_meshes.png";
    private static final float BLOCK_SCALE = 0.998f, BLOCK_SPAN = 3f * BLOCK_SCALE;
    /** A platform block rests this far above the floor under it, so the two surfaces don't flicker. */
    static final float BLOCK_REST = 0.02f;
    /** A crusher's blocks hang this far below the ceiling at the top of their trip, for the same reason: their underside always shows. */
    private static final float CRUSHER_HANG = 0.06f;
    /** Doom's 35 map units a second for crushers and perpetual platforms, in tiles a second. */
    static final float CRUSH_SPEED = 0.525f;
    /** Doom floors move at a quarter of a lift's speed. */
    static final float FLOOR_SPEED = 0.1f;

    /**
     * A column of blocks on one tile that goes {@code dz} tiles and back for ever once something triggers
     * {@code id}, waiting {@code wait} seconds at each end. It is the game's {@code Mover}, as in its own
     * crusher trap, and not an elevator: an elevator changes the level's tiles, the game rebuilds that part
     * of the level on every tick it moves, and each rebuild leaves collision triangles behind along the
     * edges of the 17-tile chunk, which nothing but leaving the level clears. A mechanism that never stops
     * would slow the game to a crawl within minutes.
     *
     * The column is as many blocks as the trip needs to never show a gap: upward from {@code surface} for
     * a ceiling ({@code ceiling} true, the surface is the blocks' underside), downward for a floor (the
     * surface is their top). A Mover carries what stands on it and hurts what it presses on.
     */
    static void addBlocks(Level level, String id, float x, float y, float surface, boolean ceiling, float dz,
                          float tilesPerSecond, float wait, int damage) {
        int n = Math.max(1, (int) Math.ceil(Math.abs(dz) / BLOCK_SPAN));
        for (int k = 0; k < n; k++) {
            com.interrupt.dungeoneer.entities.Mover m = new com.interrupt.dungeoneer.entities.Mover();
            m.id = id;
            m.x = x;
            m.y = y;
            m.z = (ceiling ? surface + k * BLOCK_SPAN : surface - (k + 1) * BLOCK_SPAN) + 0.5f;
            m.meshFile = BLOCK_MESH;
            m.textureFile = BLOCK_TEXTURE;
            m.scale = BLOCK_SCALE;
            m.isSolid = true;
            m.collision.set(0.5f, 0.5f, BLOCK_SPAN);
            m.moverMode = com.interrupt.dungeoneer.entities.Mover.MoverStartMode.ON_TRIGGER;
            m.moverEndMode = com.interrupt.dungeoneer.entities.Mover.MoverEndMode.LOOPS;
            m.movesBy.set(0f, 0f, dz);
            m.moveTime = Math.abs(dz) / tilesPerSecond;
            m.interpolationMode = com.interrupt.helpers.InterpolationHelper.InterpolationMode.linear;
            m.startWait = wait;
            m.endWait = wait;
            setPrivate(m, "squishDamage", damage);
            level.entities.add(m);
        }
    }

    private static void setPrivate(Object o, String field, int value) {
        try {
            java.lang.reflect.Field f = o.getClass().getDeclaredField(field);
            f.setAccessible(true);
            f.setInt(o, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Doom's lines that stop a crusher or a perpetual platform: they take its moving blocks away. A crusher
     * is then seen at the top of its trip (a block that was there all along, see addCrushersAndPlatforms),
     * and a platform's floor is at the bottom of its trip. Unlike Doom's it can't be started again. Returns how many stop lines got a switch or touch boxes.
     */
    static int addStop(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, int tag, Set<Integer> specials,
                       String id, float x, float y, float height) {
        com.interrupt.dungeoneer.entities.triggers.TriggeredDelete stop = new com.interrupt.dungeoneer.entities.triggers.TriggeredDelete();
        stop.id = id + "-stop";
        stop.deleteId = id;
        stop.triggerResets = false;
        int placed = addStarters(map, g, ras, level, tag, specials, stop.id);
        if (placed > 0) level.entities.add(hidden(stop, x, y, height));
        return placed;
    }

    /**
     * Sets a mechanism off the way its Doom lines do: touch boxes on the tiles a walk-over line crosses,
     * a button on the wall at a switch line. Each works once. Returns how many lines got one.
     */
    private static int addStarters(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, int tag,
                                   Set<Integer> specials, String id) {
        int w = g.w, h = g.h, u = g.u, placed = 0;
        Set<Integer> used = new HashSet<>();
        for (DoomMap.Line l : map.lines) {
            if (l.tag != tag || !specials.contains(l.special)) continue;
            double x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
            double len = Math.hypot(x2 - x1, y2 - y1);
            if (len == 0) continue;
            boolean any = false;
            if (!Specials.USED.contains(l.special)) {
                int steps = Math.max(1, (int) (len / (u / 8.0)));
                for (int k = 0; k <= steps; k++) {
                    int[] t = Converter.tileOf(g, x1 + (x2 - x1) * k / steps, y1 + (y2 - y1) * k / steps);
                    if (t[0] < 0 || t[1] < 0 || t[0] >= w || t[1] >= h) continue;
                    int i = t[0] + t[1] * w;
                    if (ras.tiles[i] == null || ras.tiles[i].blockMotion || !used.add(i)) continue;
                    com.interrupt.dungeoneer.entities.triggers.Trigger touch = new com.interrupt.dungeoneer.entities.triggers.Trigger();
                    touch.x = i % w + 0.5f;
                    touch.y = i / w + 0.5f;
                    touch.z = ras.tiles[i].floorHeight + 0.3f;
                    touch.collision.set(0.45f, 0.45f, 1.5f);
                    touch.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED;
                    touch.triggersId = id;
                    touch.triggerResets = false;
                    level.entities.add(touch);
                    any = true;
                }
            } else {
                double fx = (y2 - y1) / len, fy = -(x2 - x1) / len; // unit normal toward the front (right) side
                int[] t = Converter.tileOf(g, (x1 + x2) / 2 + fx * u * 0.35, (y1 + y2) / 2 + fy * u * 0.35);
                int[] at = Converter.nearestOpen(ras.tiles, w, h, t[0], t[1], null);
                if (at == null || Math.max(Math.abs(at[0] - t[0]), Math.abs(at[1] - t[1])) > 1 || !used.add(-1 - (at[0] + at[1] * w))) continue;
                com.interrupt.dungeoneer.entities.triggers.ButtonModel b = button(id);
                mount(b, ras.tiles, w, h, at[0], at[1], -fx, fy);
                level.entities.add(b);
                level.entities.add(glow(b, at[0] + 0.5f, at[1] + 0.5f));
                any = true;
            }
            if (any) placed++;
        }
        return placed;
    }

    /**
     * Crushers, and the perpetual platforms that start at the bottom (the ones that start at the top are
     * placed with the lifts, see {@code Converter.addLifts}). Both are columns of blocks, see
     * {@link #addBlocks}; the level's own ceiling and floor stay where they are.
     *
     * A crusher's blocks hang from the ceiling of each tile of the sector, come down to 8 Doom units above
     * the floor and go straight back up, for ever once the player has set them off. They hurt whatever they
     * catch and back off after a moment of pressing, where Doom's keeps pressing; a tile that caught
     * something is out of step with the others from then on. A crusher is left out under a sky.
     *
     * A platform that starts at the bottom rises to its highest neighbour, waits three seconds and comes
     * back down, also for ever.
     */
    static void addCrushersAndPlatforms(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, Specials sp,
                                        int[] floor, int[] ceil, boolean[] reserved, Converter.Result r) {
        int w = g.w, h = g.h, number = 0;
        float gap = (float) (8 / g.v);
        for (Map.Entry<Integer, Boolean> e : sp.crushers.entrySet()) {
            int tag = e.getKey();
            float speed = e.getValue() ? CRUSH_SPEED * 2 : CRUSH_SPEED;
            String id = "crusher-" + (++number);
            int first = -1;
            List<Integer> crushed = new ArrayList<>();
            for (int i = 0; i < w * h; i++) {
                Tile t = ras.tiles[i];
                int s = ras.tileSector[i];
                if (t == null || s < 0 || map.sectors[s].tag != tag) continue;
                if (t.blockMotion || t.tileSpaceType != Tile.TileSpaceType.EMPTY || Textures.isSky(map.sectors[s].ceilingFlat)
                        || t.ceilHeight - t.floorHeight < gap + CRUSHER_HANG + 0.3f) continue;
                // 2 points every third of a second: the player has about ten points to lose
                addBlocks(level, id, i % w + 0.5f, i / w + 0.5f, t.ceilHeight - CRUSHER_HANG, true,
                        -(t.ceilHeight - t.floorHeight - gap - CRUSHER_HANG), speed, 0f, 2);
                if (first < 0) first = i;
                crushed.add(i);
                r.crusherTiles++;
            }
            if (first < 0) {
                r.crushersLeftOut++;
                continue;
            }
            addStarters(map, g, ras, level, tag, Specials.CRUSHER, id);
            int stops = addStop(map, g, ras, level, tag, Specials.CRUSHER_STOP, id,
                    first % w + 0.5f, first / w + 0.5f, ras.tiles[first].floorHeight);
            r.stopLines += stops;
            // What a stopped crusher leaves behind: a block that doesn't move, at the top of the trip. It is a
            // touch smaller than the moving one and sits inside it, so it only shows once that one is gone.
            if (stops > 0) {
                for (int i : crushed) {
                    com.interrupt.dungeoneer.entities.Model rest = new com.interrupt.dungeoneer.entities.Model();
                    rest.x = i % w + 0.5f;
                    rest.y = i / w + 0.5f;
                    rest.z = ras.tiles[i].ceilHeight - CRUSHER_HANG + 0.01f + 0.5f;
                    rest.meshFile = BLOCK_MESH;
                    rest.textureFile = BLOCK_TEXTURE;
                    rest.scale = BLOCK_SCALE * 0.99f;
                    rest.isSolid = false;
                    rest.isDynamic = false;
                    level.entities.add(rest);
                }
            }
            r.crushers++;
        }

        number = 0;
        for (int tag : sp.perpetual) {
            String id = "platform-" + (++number);
            int first = -1;
            for (int s : sp.sectorsWithTag(tag)) {
                if (sp.lowestFloorAround(s, floor, true) < floor[s]) continue; // starts at the top: placed with the lifts
                int high = Math.min(sp.highestFloorAround(s, floor), ceil[s]);
                if (high <= floor[s]) continue;
                for (int i = 0; i < w * h; i++) {
                    Tile t = ras.tiles[i];
                    if (t == null || ras.tileSector[i] != s || reserved[i] || t.blockMotion
                            || t.tileSpaceType != Tile.TileSpaceType.EMPTY
                            || t.slopeNE != 0 || t.slopeNW != 0 || t.slopeSE != 0 || t.slopeSW != 0) continue;
                    addBlocks(level, id, i % w + 0.5f, i / w + 0.5f, t.floorHeight + BLOCK_REST, false,
                            (float) ((high - floor[s]) / g.v) - BLOCK_REST, CRUSH_SPEED, 3f, 1);
                    reserved[i] = true;
                    if (first < 0) first = i;
                }
            }
            if (first < 0) continue;
            addStarters(map, g, ras, level, tag, Specials.PERPETUAL, id);
            r.stopLines += addStop(map, g, ras, level, tag, Specials.PERPETUAL_STOP, id,
                    first % w + 0.5f, first / w + 0.5f, ras.tiles[first].floorHeight);
            r.perpetualPlatforms++;
        }
    }

    /** A trigger that only shows a message, fired by id. */
    private static com.interrupt.dungeoneer.entities.triggers.Trigger message(String id, String text) {
        com.interrupt.dungeoneer.entities.triggers.Trigger m = new com.interrupt.dungeoneer.entities.triggers.Trigger();
        m.id = id;
        m.message = text;
        m.messageTime = 3f;
        m.messageSize = 1f;
        m.triggerResets = true;
        m.triggerResetTime = 1f;
        return m;
    }

    /** Places a trigger that is only ever fired by id: a Use trigger that isn't solid can't be picked. */
    private static <X extends com.interrupt.dungeoneer.entities.triggers.Trigger> X hidden(X t, float x, float y, float z) {
        t.x = x;
        t.y = y;
        t.z = z;
        t.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.USE;
        t.isSolid = false;
        return t;
    }

    /**
     * The texture Doom shows on a door: the upper texture of the lines round the door's sector, on the side
     * that faces out (the door is the neighbour's ceiling come down). The commonest one, or null.
     */
    private static String doorFace(DoomMap map, int s) {
        Map<String, Integer> count = new java.util.TreeMap<>();
        for (DoomMap.Line l : map.lines) {
            if (l.front == DoomMap.NO_SIDE || l.back == DoomMap.NO_SIDE) continue;
            int a = map.sectorOf(l.front), b = map.sectorOf(l.back);
            if (a == b || (a != s && b != s)) continue;
            String upper = map.sides[a == s ? l.back : l.front].upper;
            if (!Textures.empty(upper)) count.merge(upper, 1, Integer::sum);
        }
        String best = null;
        for (Map.Entry<String, Integer> e : count.entrySet()) if (best == null || e.getValue() > count.get(best)) best = e.getKey();
        return best;
    }

    static List<DoorSet> addDoors(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, boolean[] reserved,
                                  Converter.Result r, Art art) {
        List<DoorSet> sets = new ArrayList<>();
        int w = g.w, h = g.h;
        int number = 0;
        for (int s : new java.util.TreeSet<>(Converter.doorSectors(map))) {
            if (map.sectors[s].ceiling > map.sectors[s].floor) continue; // starts open: stays a gap
            // The door's faces are its two-sided lines; they run across the passage.
            double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            double alongX = 0, alongY = 0;
            for (DoomMap.Line l : map.lines) {
                int a = map.sectorOf(l.front), b = map.sectorOf(l.back);
                if (a != s && b != s) continue;
                for (int v : new int[] {l.v1, l.v2}) {
                    minX = Math.min(minX, map.vx[v]);
                    maxX = Math.max(maxX, map.vx[v]);
                    minY = Math.min(minY, map.vy[v]);
                    maxY = Math.max(maxY, map.vy[v]);
                }
                if (a >= 0 && b >= 0 && a != b) {
                    alongX += Math.abs(map.vx[l.v2] - map.vx[l.v1]);
                    alongY += Math.abs(map.vy[l.v2] - map.vy[l.v1]);
                }
            }
            if (alongX + alongY == 0) { r.doorsLeftOpen++; r.doorsWhy[0]++; continue; }
            boolean acrossX = alongX >= 3 * alongY; // panels in a row along x, passage along y
            if (!acrossX && alongY < 3 * alongX) {
                // A diagonal door has no row of tiles to stand panels in. It is a piece of wall that opens,
                // along the tiles its middle line crosses, if those reach a wall at both ends.
                List<int[]> across = diagonalDoorTiles(map, g, ras, s, reserved);
                if (across == null) {
                    r.doorsLeftOpen++;
                    r.doorsWhy[1]++;
                } else {
                    wallDoor(level, ras, w, across, "wall-door-" + (++number), reserved, r);
                    r.diagonalDoors++;
                    r.doors++;
                }
                continue;
            }

            // Level coordinates of the door: its extent across the passage, and its middle along it.
            double lo, hi, mid;
            if (acrossX) {
                lo = (minX - g.minX) / g.u + 1;
                hi = (maxX - g.minX) / g.u + 1;
                mid = (g.maxY - (minY + maxY) / 2) / g.u + 1;
            } else {
                lo = (g.maxY - maxY) / g.u + 1;
                hi = (g.maxY - minY) / g.u + 1;
                mid = ((minX + maxX) / 2 - g.minX) / g.u + 1;
            }
            int first = (int) Math.floor(lo + 0.1), last = (int) Math.floor(hi - 0.1);
            int row = (int) Math.floor(mid);

            // The panels must reach a wall at both ends, or the player could walk round the door. Walls beside a
            // Doom door are often thinner than a tile and missing here, so the row may grow a little to find one.
            while (first <= last && !free(ras, w, h, acrossX, first, row, reserved)) first++;
            while (last >= first && !free(ras, w, h, acrossX, last, row, reserved)) last--;
            // One tile further each side to find a wall, or two if one isn't enough.
            int first0 = first, last0 = last;
            for (int reach = SEAL_REACH; reach <= SEAL_REACH + 1; reach++) {
                first = first0;
                last = last0;
                for (int k = 0; k < reach && free(ras, w, h, acrossX, first - 1, row, reserved); k++) first--;
                for (int k = 0; k < reach && free(ras, w, h, acrossX, last + 1, row, reserved); k++) last++;
                if (!free(ras, w, h, acrossX, first - 1, row, reserved) && !free(ras, w, h, acrossX, last + 1, row, reserved)) break;
            }
            // No wall tile at an end: the walls beside the door may be thinner than a tile (a 16-unit front wall,
            // E1M2's hall), so the tiles past the ends are open. The door still seals if, with its own tiles shut,
            // the player can't walk from one side of it to the other (sills and ledges too high to climb).
            if (last >= first && last - first < MAX_DOOR_TILES
                    && (free(ras, w, h, acrossX, first - 1, row, reserved) || free(ras, w, h, acrossX, last + 1, row, reserved))
                    && sealsByItself(ras, w, h, acrossX, first0, last0, row, reserved)) {
                first = first0;
                last = last0;
            } else if (last < first || last - first >= MAX_DOOR_TILES
                    || free(ras, w, h, acrossX, first - 1, row, reserved) || free(ras, w, h, acrossX, last + 1, row, reserved)) {
                r.doorsLeftOpen++;
                r.doorsWhy[last < first ? 2 : last - first >= MAX_DOOR_TILES ? 3 : 4]++;
                continue;
            }
            List<int[]> panels = new ArrayList<>();
            for (int i = first; i <= last; i++) {
                if (free(ras, w, h, acrossX, i, row, reserved)) panels.add(acrossX ? new int[] {i, row} : new int[] {row, i});
            }

            // A door Doom marks secret (its faces are drawn as wall on the map) must not look like a door.
            // It is a piece of wall: the tiles stay shut, floor to floor, and a ceiling elevator lifts them
            // when the player presses Use on that wall. The wall's own texture shows, nothing says "door",
            // and it stays open, as most of Doom's do. Only a plain door opened by hand is built this way:
            // one that needs a key or is worked from a switch keeps its panels, locks and triggers.
            boolean secret = false, byHand = false;
            for (DoomMap.Line l : map.lines) {
                int a = map.sectorOf(l.front), b = map.sectorOf(l.back);
                if ((a == s || b == s) && a >= 0 && b >= 0 && a != b && (l.flags & 32) != 0) secret = true;
                if (b == s && in(MANUAL_PLAIN, l.special)) byHand = true;
            }
            // A tag doesn't stop it (E1M2's hall door, also named by a switch): a door opened by hand is never
            // wired to its switches here (see addLocksAndSwitches). Boss doors keep their panels, which their
            // boss's death unlocks.
            int doorTag = map.sectors[s].tag;
            secret &= byHand && doorTag != 666 && doorTag != 667;
            if (secret) {
                // Tiles that took an outdoor sector get the door's own, or the sky's ceiling is raised over them
                // later and the shut wall stands open.
                for (int[] p : panels) {
                    int at = p[0] + p[1] * w, was = ras.tileSector[at];
                    if (was >= 0 && was != s && Textures.isSky(map.sectors[was].ceilingFlat) && !Textures.isSky(map.sectors[s].ceilingFlat)) {
                        ras.tileSector[at] = s;
                        ras.sectorTiles[was]--;
                        ras.sectorTiles[s]++;
                    }
                }
                // Opened only from where Doom's door lines face: the sides with a line that works the door by hand
                // (E1M2's hall: from outside only; inside it is plain wall).
                Set<String> from = new HashSet<>();
                for (DoomMap.Line l : map.lines) {
                    if (map.sectorOf(l.back) != s || !in(MANUAL_PLAIN, l.special)) continue;
                    double lx = map.vx[l.v2] - map.vx[l.v1], ly = map.vy[l.v2] - map.vy[l.v1];
                    // The front side's normal in Doom (+y north) is (ly, -lx); tiles count y downward.
                    double nx = ly, ny = -lx;
                    if (Math.abs(nx) >= Math.abs(ny)) from.add((nx > 0 ? 1 : -1) + ",0");
                    else from.add("0," + (ny > 0 ? -1 : 1));
                }
                if (art != null) for (int[] p : panels) jambs(map, g, ras, level, art, p[0], p[1]);
                wallDoor(level, ras, w, panels, "secret-door-" + (++number), reserved, r, true, from.isEmpty() ? null : from);
                r.secretDoors++;
                r.doors++;
                continue;
            }

            DoorSet set = new DoorSet();
            set.sector = s;
            set.acrossX = acrossX;
            set.id = "door-" + (++number);
            sets.add(set);
            String id = set.id;
            boolean fast = fastDoor(map, s);
            if (fast) r.fastDoors++;
            String face = art == null ? null : doorFace(map, s);
            int panelNumber = 0;
            double along = Math.max(row + 0.1, Math.min(row + 0.9, mid));
            for (int[] p : panels) {
                Tile t = ras.tiles[p[0] + p[1] * w];
                t.ceilHeight = Math.min(t.ceilHeight, t.floorHeight + DOOR_HEIGHT);
                // A door tile that took an outdoor sector (a door sector thinner than a tile in a wall facing the
                // sky) gets the door's own: under a sky ceiling nothing is drawn above the door, and the sky shows
                // where Doom has the wall over the door.
                int at = p[0] + p[1] * w, was = ras.tileSector[at];
                if (was >= 0 && was != s && Textures.isSky(map.sectors[was].ceilingFlat) && !Textures.isSky(map.sectors[s].ceilingFlat)) {
                    ras.tileSector[at] = s;
                    ras.sectorTiles[was]--;
                    ras.sectorTiles[s]++;
                }
                Door door = new Door();
                door.x = acrossX ? p[0] + 0.5f : (float) along;
                door.y = acrossX ? (float) along : p[1] + 0.5f;
                door.z = t.floorHeight + 0.5f; // entity z is world height + 0.5
                door.doorOpenType = Door.DoorOpenType.SLIDE_UP;
                // NORTH and SOUTH doors span y (thin in x); EAST and WEST doors span x.
                door.doorDirection = acrossX ? Door.DoorDirection.EAST : Door.DoorDirection.NORTH;
                door.collision.set(acrossX ? 0.5f : 0.1f, acrossX ? 0.1f : 0.5f, 0.96f);
                door.breakable = false;
                door.openSound = "door_stone_open.mp3";
                door.closingSound = "door_stone_close.mp3";
                door.closedSound = "door_stone_closed.mp3";
                door.id = id;
                if (fast) makeFast(door);
                // Doom's own door, if the player has its texture: a panel is a tile wide, so a wide door's
                // texture goes across its panels strip by strip.
                String picture = face == null ? null : art.door(face, panelNumber++);
                if (picture != null) door.doorTexture = picture;
                // Using one panel triggers the others (Level.trigger skips the one that fired it).
                if (panels.size() > 1) door.triggersId = id;
                set.panels.add(door);
                set.cx += door.x / panels.size();
                set.cy += door.y / panels.size();
                set.z = door.z;
                level.entities.add(door);
                reserved[p[0] + p[1] * w] = true;
                r.doorPanels++;
            }
            for (int[] p : panels) r.doorFrontTiles += clearDoorFront(ras, w, h, acrossX, p, s, reserved);
            r.doors++;
        }
        return sets;
    }

    /**
     * A Doom door deeper than a tile also covers the tiles in front of its panels. Those would keep the door's
     * low ceiling (and its floor), so a closed door looks like a slab jutting out of the wall with a step
     * under it, where Doom's closed door is flush with the wall. Each such tile next to a panel, along the
     * passage, takes the heights and sector of the tile beyond it instead. Returns how many tiles changed.
     */
    private static int clearDoorFront(Converter.Raster ras, int w, int h, boolean acrossX, int[] p, int s, boolean[] reserved) {
        int changed = 0;
        for (int dir = -1; dir <= 1; dir += 2) {
            int nx = p[0] + (acrossX ? 0 : dir), ny = p[1] + (acrossX ? dir : 0);
            int bx = p[0] + (acrossX ? 0 : 2 * dir), by = p[1] + (acrossX ? 2 * dir : 0);
            if (bx < 0 || by < 0 || bx >= w || by >= h) continue;
            int n = nx + ny * w, b = bx + by * w;
            Tile front = ras.tiles[n], beyond = ras.tiles[b];
            if (front == null || beyond == null || reserved[n] || ras.tileSector[n] != s) continue;
            if (ras.tileSector[b] < 0 || ras.tileSector[b] == s || beyond.blockMotion || !flat(front) || !flat(beyond)) continue;
            front.floorHeight = beyond.floorHeight;
            front.ceilHeight = beyond.ceilHeight;
            ras.sectorTiles[s]--;
            ras.sectorTiles[ras.tileSector[b]]++;
            ras.tileSector[n] = ras.tileSector[b];
            changed++;
        }
        return changed;
    }

    private static boolean flat(Tile t) {
        return t.tileSpaceType == Tile.TileSpaceType.EMPTY && t.slopeNE == 0 && t.slopeNW == 0 && t.slopeSE == 0 && t.slopeSW == 0;
    }

    /**
     * A door that is a piece of wall: its tiles are shut floor to floor (later, see closeSecretDoors), a
     * ceiling elevator lifts each one, and pressing Use on the wall sets them all off. It stays open.
     */
    private static void wallDoor(Level level, Converter.Raster ras, int w, List<int[]> tiles, String id, boolean[] reserved,
                                 Converter.Result r) {
        wallDoor(level, ras, w, tiles, id, reserved, r, true);
    }

    /**
     * Bars or a door too small or odd for {@link #addDoors} that only a boss's death opens (E4M6's four bars,
     * tag 666): the tiles they stand in are shut as a piece of wall that rises when triggered, as a secret
     * door's does, but with nothing to press. Returns its id, or null if no tile could be used.
     */
    static String bossWall(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, boolean[] reserved, Converter.Result r, int tag) {
        int w = g.w, h = g.h;
        List<int[]> tiles = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (int s = 0; s < map.sectors.length; s++) {
            if (map.sectors[s].tag != tag) continue;
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (DoomMap.Line l : map.lines) {
                if (map.sectorOf(l.front) != s && map.sectorOf(l.back) != s) continue;
                for (int v : new int[] {l.v1, l.v2}) {
                    minX = Math.min(minX, map.vx[v]);
                    maxX = Math.max(maxX, map.vx[v]);
                    minY = Math.min(minY, map.vy[v]);
                    maxY = Math.max(maxY, map.vy[v]);
                }
            }
            if (minX > maxX) continue;
            int[] a = Converter.tileOf(g, minX + 1, maxY - 1), b = Converter.tileOf(g, maxX - 1, minY + 1);
            for (int ty = Math.min(a[1], b[1]); ty <= Math.max(a[1], b[1]); ty++) {
                for (int tx = Math.min(a[0], b[0]); tx <= Math.max(a[0], b[0]); tx++) {
                    if (tx < 0 || ty < 0 || tx >= w || ty >= h) continue;
                    int i = tx + ty * w;
                    Tile t = ras.tiles[i];
                    if (t == null || t.blockMotion || reserved[i] || !seen.add(i)) continue;
                    if (t.tileSpaceType != Tile.TileSpaceType.EMPTY || t.slopeNE != 0 || t.slopeNW != 0 || t.slopeSE != 0 || t.slopeSW != 0) continue;
                    tiles.add(new int[] {tx, ty});
                }
            }
        }
        if (tiles.isEmpty()) return null;
        String id = "boss-wall-" + tag;
        wallDoor(level, ras, w, tiles, id, reserved, r, false);
        return id;
    }

    private static void wallDoor(Level level, Converter.Raster ras, int w, List<int[]> tiles, String id, boolean[] reserved,
                                 Converter.Result r, boolean usable) {
        wallDoor(level, ras, w, tiles, id, reserved, r, usable, null);
    }

    /** @param from the sides (tile steps) it can be opened from, as Doom's door lines face; null for any side. */
    private static void wallDoor(Level level, Converter.Raster ras, int w, List<int[]> tiles, String id, boolean[] reserved,
                                 Converter.Result r, boolean usable, Set<String> from) {
        for (int[] p : tiles) {
            int i = p[0] + p[1] * w;
            Tile t = ras.tiles[i];
            float open = Math.min(t.ceilHeight, t.floorHeight + DOOR_HEIGHT) - t.floorHeight;
            // Shut later: until then the tile is open, as a door's is, so that what the player can reach is
            // worked out with the door openable.
            r.secretDoorTiles.add(i);
            com.interrupt.dungeoneer.entities.triggers.TriggeredElevator lift = new com.interrupt.dungeoneer.entities.triggers.TriggeredElevator();
            lift.id = id;
            lift.x = p[0] + 0.5f;
            lift.y = p[1] + 0.5f;
            lift.z = t.floorHeight + 0.5f;
            lift.collision.set(0.45f, 0.45f, 0.6f);
            lift.elevatorType = com.interrupt.dungeoneer.entities.triggers.TriggeredElevator.ElevatorType.CEILING;
            lift.moveAmount = open;
            lift.moveSpeed = 0.35f;
            lift.returnType = com.interrupt.dungeoneer.entities.triggers.TriggeredElevator.ReturnType.WAITS;
            lift.triggerResets = false;
            level.entities.add(lift);

            // Use triggers: a thin one on each face of the tile that looks into open space, just outside the
            // tile. Not inside it: a moving ceiling takes whatever stands in its tile for something it is
            // crushing and undoes its move, so a trigger in there would hold the wall shut for ever.
            int h = ras.tiles.length / w;
            int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] d : usable ? sides : new int[0][]) {
                int nx = p[0] + d[0], ny = p[1] + d[1];
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                Tile n = ras.tiles[nx + ny * w];
                boolean doorToo = false;
                for (int[] q : tiles) doorToo |= q[0] == nx && q[1] == ny;
                if (n == null || n.blockMotion || doorToo) continue;
                if (from != null && !from.contains(d[0] + "," + d[1])) continue;
                com.interrupt.dungeoneer.entities.triggers.Trigger use = new com.interrupt.dungeoneer.entities.triggers.Trigger();
                use.x = p[0] + 0.5f + d[0] * 0.57f;
                use.y = p[1] + 0.5f + d[1] * 0.57f;
                use.z = t.floorHeight + 0.5f;
                use.collision.set(d[0] != 0 ? 0.06f : 0.5f, d[1] != 0 ? 0.06f : 0.5f, 1.2f);
                use.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.USE;
                use.useVerb = "";
                use.triggersId = id;
                use.triggerResets = false;
                HubBuilder.makeUsable(use);
                level.entities.add(use);
            }
            reserved[i] = true;
        }
    }

    /**
     * The tiles a diagonal door's middle line crosses, in order, or null if they can't close the passage:
     * each must be a flat free tile, and the line must run into a wall within a tile of both ends.
     */
    private static List<int[]> diagonalDoorTiles(DoomMap map, Converter.Grid g, Converter.Raster ras, int s, boolean[] reserved) {
        int w = g.w, h = g.h;
        // The door's longest face, moved to the middle of the door.
        DoomMap.Line face = null;
        double best = 0, cx = 0, cy = 0;
        int corners = 0;
        for (DoomMap.Line l : map.lines) {
            int a = map.sectorOf(l.front), b = map.sectorOf(l.back);
            if (a != s && b != s) continue;
            for (int v : new int[] {l.v1, l.v2}) {
                cx += map.vx[v];
                cy += map.vy[v];
                corners++;
            }
            double len = Math.hypot(map.vx[l.v2] - map.vx[l.v1], map.vy[l.v2] - map.vy[l.v1]);
            if (a >= 0 && b >= 0 && a != b && len > best) {
                best = len;
                face = l;
            }
        }
        if (face == null || corners == 0) return null;
        cx /= corners;
        cy /= corners;
        double mx = (map.vx[face.v1] + map.vx[face.v2]) / 2.0, my = (map.vy[face.v1] + map.vy[face.v2]) / 2.0;
        double ox = cx - mx, oy = cy - my;
        double x1 = map.vx[face.v1] + ox, y1 = map.vy[face.v1] + oy, x2 = map.vx[face.v2] + ox, y2 = map.vy[face.v2] + oy;
        double ux = (x2 - x1) / best, uy = (y2 - y1) / best;

        List<int[]> tiles = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        boolean wallBefore = false, wallAfter = false;
        double step = g.u / 10.0, reach = g.u;
        for (double d = -reach; d <= best + reach; d += step) {
            int[] t = Converter.tileOf(g, x1 + ux * d, y1 + uy * d);
            boolean inside = t[0] >= 0 && t[1] >= 0 && t[0] < w && t[1] < h;
            Tile tile = inside ? ras.tiles[t[0] + t[1] * w] : null;
            boolean solid = tile == null || tile.blockMotion;
            if (d < 0) {
                if (solid) { wallBefore = true; tiles.clear(); seen.clear(); continue; }
            } else if (d > best) {
                if (solid) { wallAfter = true; break; }
            } else if (solid) {
                continue; // a wall within the door's own length: nothing to shut there
            }
            int i = t[0] + t[1] * w;
            if (!seen.add(i)) continue;
            // A tile cut off at 45 degrees is fine: a diagonal door stands between diagonal walls, and the
            // whole tile shuts and lifts all the same.
            if (reserved[i] || tile.slopeNE != 0 || tile.slopeNW != 0 || tile.slopeSE != 0 || tile.slopeSW != 0) return null;
            tiles.add(t);
        }
        return wallBefore && wallAfter && !tiles.isEmpty() && tiles.size() <= MAX_DOOR_TILES + 4 ? tiles : null;
    }

    /**
     * When the map's last boss dies (see Specials): a counter that every one of them steps as it dies, and
     * that fires {@code target} on the last. {@code count} is how many were placed.
     */
    static void addBossDeath(Level level, String monsterTrigger, int count, String target, float x, float y, float z) {
        com.interrupt.dungeoneer.entities.triggers.ConditionalTrigger counter = new com.interrupt.dungeoneer.entities.triggers.ConditionalTrigger();
        counter.id = monsterTrigger;
        counter.incrementWhenTriggered = true;
        counter.compareType = com.interrupt.dungeoneer.entities.triggers.ConditionalTrigger.CompareType.EQUAL;
        counter.testValue = Integer.toString(count);
        counter.triggersId = target;
        counter.triggerResets = true;
        counter.triggerResetTime = 0f;
        level.entities.add(hidden(counter, x, y, z));
    }

    /**
     * A boss death told apart from every other: each of the map's {@code count} bosses is a numbered copy of
     * its monster that leaves a marker as it dies (a trigger with id {@code trigger-n}, firing
     * {@code trigger-(n+1)}; see BossCopies). Twice a second a poller fires marker 1; the markers pass it on
     * down the line, and only when all are there does it reach the last link, {@code trigger-(count+1)},
     * which sets off the target once and stops the poller. Nothing is counted, so deaths that come together
     * can't be missed.
     */
    static void addBossMarkers(Level level, String trigger, int count, String target, float x, float y, float z) {
        com.interrupt.dungeoneer.entities.triggers.RepeatingTrigger poll = new com.interrupt.dungeoneer.entities.triggers.RepeatingTrigger();
        poll.id = trigger + "-poll";
        poll.triggersId = trigger + "-1";
        poll.triggerDelay = 30f; // the game's ticks: half a second
        poll.triggerResetTime = 0f;
        level.entities.add(hidden(poll, x, y, z));
        com.interrupt.dungeoneer.entities.triggers.Trigger done = new com.interrupt.dungeoneer.entities.triggers.Trigger();
        done.id = trigger + "-" + (count + 1);
        done.triggersId = target + "," + poll.id;
        done.triggerResets = false;
        level.entities.add(hidden(done, x, y, z));
    }

    /**
     * The doors of the sectors with this tag (E4M6's, which only the cyberdemon's death opens): locked, so
     * nothing but a trigger opens them, fast as Doom's, and open for good once opened. Their ids, joined
     * with commas as a trigger names several, or null if none was built.
     */
    static String lockBossDoors(DoomMap map, List<DoorSet> sets, int tag) {
        StringBuilder ids = new StringBuilder();
        for (DoorSet set : sets) {
            if (map.sectors[set.sector].tag != tag || set.panels.isEmpty()) continue;
            for (Door door : set.panels) {
                door.isLocked = true;
                door.takesKey = false;
                door.getsStuckOpen = true;
                makeFast(door);
            }
            if (ids.length() > 0) ids.append(',');
            ids.append(set.id);
        }
        return ids.length() == 0 ? null : ids.toString();
    }

    /** Sets off what has this id as the player first moves at the start: for a move that has nothing else to wait for. */
    static void fireAtStart(Level level, String id, float x, float y, float z) {
        com.interrupt.dungeoneer.entities.triggers.Trigger start = new com.interrupt.dungeoneer.entities.triggers.Trigger();
        start.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED;
        start.triggersId = id;
        start.triggerResets = false;
        start.collision.set(0.5f, 0.5f, 1.5f);
        level.entities.add(hidden(start, x, y, z));
    }

    /** Shuts the secret doors' tiles, floor to floor: the last thing before the level's surfaces are textured. */
    /** Doom shuts a door at 2 map units a tic, half a lift's speed; and waits 30 seconds before opening one again. */
    private static final float CLOSE_SPEED = 0.175f, CLOSE_30_WAIT = 30 * 60f;
    /** A sector bigger than this isn't shut: a whole room's ceiling coming down is more than a door. */
    private static final int MAX_CLOSER_TILES = 16;

    /**
     * Sectors that start open and shut like a door: Doom's "close door" lines (for good, or for 30 seconds)
     * and its sector type 10, which shuts 30 seconds into the map. They are the traps that seal the way
     * behind the player.
     *
     * Each tile of the sector gets a ceiling elevator that brings the ceiling down to the floor, as a secret
     * door's lifts it. A walk-over line becomes touch triggers on the tiles it crosses, a switch a button,
     * and the timer a trigger on the start tile with a delay. Left open: one under a sky, one that holds
     * another mechanism or the player's start, and one bigger than {@link #MAX_CLOSER_TILES} tiles.
     *
     * A sector that is a door of its own already has its panels: the line shuts them if they are open (see
     * {@link #addDoorCloser}).
     */
    static void addClosers(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, boolean[] reserved,
                           Converter.Result r, int[] startTile, List<DoorSet> doorSets) {
        int w = g.w, h = g.h, u = g.u;
        Set<Integer> doors = Converter.doorSectors(map);
        Map<Integer, DoorSet> setOf = new HashMap<>();
        for (DoorSet d : doorSets) setOf.put(d.sector, d);
        // What shuts each sector: its lines by tag, or "timer".
        Map<Integer, List<DoomMap.Line>> lines = new java.util.TreeMap<>();
        for (DoomMap.Line l : map.lines) {
            if (l.tag != 0 && (Specials.CLOSE.contains(l.special) || Specials.CLOSE_30.contains(l.special))) {
                lines.computeIfAbsent(l.tag, k -> new ArrayList<>()).add(l);
            }
        }
        int number = 0;
        for (int s = 0; s < map.sectors.length; s++) {
            DoomMap.Sector sec = map.sectors[s];
            List<DoomMap.Line> by = sec.tag == 0 ? null : lines.get(sec.tag);
            boolean timer = (sec.special & 0x1F) == 10;
            if (by == null && !timer) continue;
            if (doors.contains(s)) {
                DoorSet d = setOf.get(s);
                if (by != null && d != null && addDoorCloser(map, g, ras, level, d, by)) r.doorClosers++;
                else r.closersLeftOut++;
                continue;
            }
            List<Integer> tiles = new ArrayList<>();
            boolean fits = !doors.contains(s) && sec.ceiling > sec.floor && !Textures.isSky(sec.ceilingFlat);
            for (int i = 0; i < w * h && fits; i++) {
                Tile t = ras.tiles[i];
                if (t == null || ras.tileSector[i] != s || t.blockMotion) continue;
                fits = !reserved[i] && t.tileSpaceType == Tile.TileSpaceType.EMPTY
                        && t.slopeNE == 0 && t.slopeNW == 0 && t.slopeSE == 0 && t.slopeSW == 0
                        && !(startTile != null && i == startTile[0] + startTile[1] * w);
                tiles.add(i);
            }
            if (!fits || tiles.isEmpty() || tiles.size() > MAX_CLOSER_TILES) {
                r.closersLeftOut++;
                continue;
            }
            // It opens again only if nothing shuts it for good.
            boolean reopens = !timer, fast = false;
            if (by != null) for (DoomMap.Line l : by) {
                reopens &= Specials.CLOSE_30.contains(l.special);
                fast |= Specials.CLOSE_FAST.contains(l.special);
            }
            String id = "closer-" + (++number);
            Set<Integer> shut = new HashSet<>(tiles);
            float travel = 0f;
            for (int i : tiles) {
                Tile t = ras.tiles[i];
                com.interrupt.dungeoneer.entities.triggers.TriggeredElevator e = new com.interrupt.dungeoneer.entities.triggers.TriggeredElevator();
                e.id = id;
                e.x = i % w + 0.5f;
                e.y = i / w + 0.5f;
                e.z = t.floorHeight + 0.5f;
                e.collision.set(0.45f, 0.45f, 0.6f);
                e.elevatorType = com.interrupt.dungeoneer.entities.triggers.TriggeredElevator.ElevatorType.CEILING;
                e.moveAmount = -(t.ceilHeight - t.floorHeight);
                e.moveSpeed = fast ? CLOSE_SPEED * 4 : CLOSE_SPEED;
                e.returnType = com.interrupt.dungeoneer.entities.triggers.TriggeredElevator.ReturnType.WAITS;
                e.endWaitTime = reopens ? CLOSE_30_WAIT : 1e18f;
                e.triggerResets = reopens;
                level.entities.add(e);
                reserved[i] = true;
                travel = Math.max(travel, t.ceilHeight - t.floorHeight);
                r.closerTiles++;
            }
            r.closers++;

            if (timer && startTile != null) {
                com.interrupt.dungeoneer.entities.triggers.Trigger clock = new com.interrupt.dungeoneer.entities.triggers.Trigger();
                clock.x = startTile[0] + 0.5f;
                clock.y = startTile[1] + 0.5f;
                clock.z = ras.tiles[startTile[0] + startTile[1] * w].floorHeight + 0.3f;
                clock.collision.set(0.45f, 0.45f, 1.5f);
                clock.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED;
                clock.triggerDelay = CLOSE_30_WAIT;
                clock.triggersId = id;
                clock.triggerResets = false;
                level.entities.add(clock);
            }
            if (by == null) continue;
            Set<Integer> used = new HashSet<>();
            for (DoomMap.Line l : by) {
                double x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
                double len = Math.hypot(x2 - x1, y2 - y1);
                if (len == 0) continue;
                // A line that works again does so once the sector is open again; one that shuts it for good has no need to.
                boolean again = reopens && Specials.CLOSE_AGAIN.contains(l.special);
                float rearm = CLOSE_30_WAIT + 2 * travel / (CLOSE_SPEED * 0.1f) + 60f;
                if (!Specials.CLOSE_USED.contains(l.special)) {
                    int steps = Math.max(1, (int) (len / (u / 8.0)));
                    for (int k = 0; k <= steps; k++) {
                        int[] t = Converter.tileOf(g, x1 + (x2 - x1) * k / steps, y1 + (y2 - y1) * k / steps);
                        if (t[0] < 0 || t[1] < 0 || t[0] >= w || t[1] >= h) continue;
                        int i = t[0] + t[1] * w;
                        // Not on a tile that shuts: the ceiling would take the trigger for something it is crushing.
                        if (ras.tiles[i] == null || ras.tiles[i].blockMotion || shut.contains(i) || !used.add(i)) continue;
                        com.interrupt.dungeoneer.entities.triggers.Trigger touch = new com.interrupt.dungeoneer.entities.triggers.Trigger();
                        touch.x = i % w + 0.5f;
                        touch.y = i / w + 0.5f;
                        touch.z = ras.tiles[i].floorHeight + 0.3f;
                        touch.collision.set(0.45f, 0.45f, 1.5f);
                        touch.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED;
                        touch.triggersId = id;
                        touch.triggerResets = again;
                        touch.triggerResetTime = rearm;
                        level.entities.add(touch);
                    }
                } else {
                    double fx = (y2 - y1) / len, fy = -(x2 - x1) / len; // unit normal toward the front (right) side
                    int[] t = Converter.tileOf(g, (x1 + x2) / 2 + fx * u * 0.35, (y1 + y2) / 2 + fy * u * 0.35);
                    int[] at = Converter.nearestOpen(ras.tiles, w, h, t[0], t[1], null);
                    if (at == null || Math.max(Math.abs(at[0] - t[0]), Math.abs(at[1] - t[1])) > 1
                            || shut.contains(at[0] + at[1] * w) || !used.add(-1 - (at[0] + at[1] * w))) continue;
                    com.interrupt.dungeoneer.entities.triggers.ButtonModel b = button(id);
                    b.triggerResets = again;
                    b.triggerResetTime = rearm;
                    mount(b, ras.tiles, w, h, at[0], at[1], -fx, fy);
                    level.entities.add(b);
                    level.entities.add(glow(b, at[0] + 0.5f, at[1] + 0.5f));
                }
            }
        }
    }

    /**
     * Doom's "close door" lines aimed at a door that has panels here: crossing the line (or pressing its
     * switch) shuts the door if it is open, and with a 30-second line opens it again after that.
     *
     * A Delver door only toggles when triggered, so whether it is open is kept as a value of the game's
     * progression (for this run, until the player dies), under a key of this door's own. A ConditionalTrigger
     * can't hold it: it acts on everything that reaches it, the door's own "open" included. The door's
     * "open" or "close" as it is used goes through {@code -heard} to {@code -now-open} or {@code -now-shut},
     * which set the value; whatever opens it from elsewhere (its switches, lines, key lock) sets it too. The
     * line fires {@code -state}, which checks the value and only while it says "open" shuts the door (and
     * sets "shut"). False if the door can't take part: one that shuts again by itself (it has its own timer)
     * or that no line could be placed for.
     */
    private static boolean addDoorCloser(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, DoorSet d,
                                         List<DoomMap.Line> by) {
        int w = g.w, h = g.h, u = g.u;
        for (Door p : d.panels) if (p.triggersId != null && p.triggersId.contains(d.id + "-used")) return false;
        String state = d.id + "-state", mark = d.id + "-now-shut", markOpen = d.id + "-now-open", reopen = d.id + "-reopen",
                heard = d.id + "-heard";
        // Unique to this conversion of this door: a value left from another map can't be taken for it.
        String key = "doomdelver-door-" + java.util.UUID.randomUUID();
        boolean reopens = true;
        for (DoomMap.Line l : by) reopens &= Specials.CLOSE_30.contains(l.special);

        // The line's own triggers, as for any closer.
        List<com.interrupt.dungeoneer.entities.Entity> made = new ArrayList<>();
        Set<Integer> used = new HashSet<>();
        for (DoomMap.Line l : by) {
            double x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
            double len = Math.hypot(x2 - x1, y2 - y1);
            if (len == 0) continue;
            boolean again = Specials.CLOSE_AGAIN.contains(l.special);
            if (!Specials.CLOSE_USED.contains(l.special)) {
                int steps = Math.max(1, (int) (len / (u / 8.0)));
                for (int k = 0; k <= steps; k++) {
                    int[] t = Converter.tileOf(g, x1 + (x2 - x1) * k / steps, y1 + (y2 - y1) * k / steps);
                    if (t[0] < 0 || t[1] < 0 || t[0] >= w || t[1] >= h) continue;
                    int i = t[0] + t[1] * w;
                    if (ras.tiles[i] == null || ras.tiles[i].blockMotion || !used.add(i)) continue;
                    com.interrupt.dungeoneer.entities.triggers.Trigger touch = new com.interrupt.dungeoneer.entities.triggers.Trigger();
                    touch.x = i % w + 0.5f;
                    touch.y = i / w + 0.5f;
                    touch.z = ras.tiles[i].floorHeight + 0.3f;
                    touch.collision.set(0.45f, 0.45f, 1.5f);
                    touch.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED;
                    touch.triggersId = state;
                    touch.triggerResets = again;
                    touch.triggerResetTime = 60f;
                    made.add(touch);
                }
            } else {
                double fx = (y2 - y1) / len, fy = -(x2 - x1) / len;
                int[] t = Converter.tileOf(g, (x1 + x2) / 2 + fx * u * 0.35, (y1 + y2) / 2 + fy * u * 0.35);
                int[] at = Converter.nearestOpen(ras.tiles, w, h, t[0], t[1], null);
                if (at == null || Math.max(Math.abs(at[0] - t[0]), Math.abs(at[1] - t[1])) > 1 || !used.add(-1 - (at[0] + at[1] * w))) continue;
                com.interrupt.dungeoneer.entities.triggers.ButtonModel b = button(state);
                b.triggerResets = again;
                b.triggerResetTime = 60f;
                mount(b, ras.tiles, w, h, at[0], at[1], -fx, fy);
                made.add(b);
                made.add(glow(b, at[0] + 0.5f, at[1] + 0.5f));
            }
        }
        if (made.isEmpty()) return false;

        // Whatever opens the door from elsewhere (triggers and buttons; not its own panels, which also shut it) says so.
        for (com.interrupt.dungeoneer.entities.Entity e : level.entities) {
            if (e instanceof com.interrupt.dungeoneer.entities.triggers.Trigger) {
                com.interrupt.dungeoneer.entities.triggers.Trigger t = (com.interrupt.dungeoneer.entities.triggers.Trigger) e;
                if (t.triggersId != null && java.util.Arrays.asList(t.triggersId.split(",")).contains(d.id)) t.triggersId += "," + markOpen;
            } else if (e instanceof com.interrupt.dungeoneer.entities.triggers.ButtonModel) {
                com.interrupt.dungeoneer.entities.triggers.ButtonModel t = (com.interrupt.dungeoneer.entities.triggers.ButtonModel) e;
                if (t.triggersId != null && java.util.Arrays.asList(t.triggersId.split(",")).contains(d.id)) t.triggersId += "," + markOpen;
            }
        }
        for (com.interrupt.dungeoneer.entities.Entity e : made) level.entities.add(e);
        for (Door p : d.panels) {
            p.getsStuckOpen = false; // or a trigger could only ever open it
            p.triggersId = (p.triggersId == null || p.triggersId.isEmpty() ? "" : p.triggersId + ",") + heard;
        }

        // The door's own word for what it did, sorted into the two setters.
        com.interrupt.dungeoneer.entities.triggers.ConditionalTrigger sort = new com.interrupt.dungeoneer.entities.triggers.ConditionalTrigger();
        sort.id = heard;
        sort.triggerPropogates = true;
        sort.compareType = com.interrupt.dungeoneer.entities.triggers.ConditionalTrigger.CompareType.EQUAL;
        sort.testValue = "open";
        sort.triggersId = markOpen;
        sort.triggersOnFail = mark;
        sort.triggerResets = true;
        sort.triggerResetTime = 0f;
        level.entities.add(hidden(sort, d.cx, d.cy, d.z));
        String[][] setters = {{mark, "shut"}, {markOpen, "open"}};
        for (String[] s : setters) {
            com.interrupt.dungeoneer.entities.triggers.ProgressionTrigger set = new com.interrupt.dungeoneer.entities.triggers.ProgressionTrigger();
            set.id = s[0];
            set.progressionKey = key;
            set.newProgressionValue = s[1];
            set.progressionType = com.interrupt.dungeoneer.entities.triggers.ProgressionTrigger.ProgressionType.UNLIMITED;
            set.persistance = com.interrupt.dungeoneer.entities.triggers.ProgressionTrigger.ProgressionPersistance.UNTIL_DEATH;
            set.triggersId = "";
            set.triggerResets = true;
            set.triggerResetTime = 0f;
            level.entities.add(hidden(set, d.cx, d.cy, d.z));
        }
        // The line's question: shut the door only if it is open.
        com.interrupt.dungeoneer.entities.triggers.ProgressionTrigger ask = new com.interrupt.dungeoneer.entities.triggers.ProgressionTrigger();
        ask.id = state;
        ask.progressionKey = key + "-asked";
        ask.newProgressionValue = "yes";
        ask.progressionType = com.interrupt.dungeoneer.entities.triggers.ProgressionTrigger.ProgressionType.UNLIMITED;
        ask.persistance = com.interrupt.dungeoneer.entities.triggers.ProgressionTrigger.ProgressionPersistance.UNTIL_DEATH;
        ask.checkProgressionKey = key;
        ask.checkProgressionValue = "open";
        ask.triggersId = d.id + "," + mark + (reopens ? "," + reopen : "");
        ask.triggerResets = true;
        ask.triggerResetTime = 0f;
        level.entities.add(hidden(ask, d.cx, d.cy, d.z));
        if (reopens) {
            com.interrupt.dungeoneer.entities.triggers.Trigger back = new com.interrupt.dungeoneer.entities.triggers.Trigger();
            back.id = reopen;
            back.triggerDelay = CLOSE_30_WAIT;
            back.triggersId = d.id + "," + markOpen;
            back.triggerResets = true;
            back.triggerResetTime = 0f;
            level.entities.add(hidden(back, d.cx, d.cy, d.z));
        }
        return true;
    }

    static void closeSecretDoors(Converter.Raster ras, Converter.Result r) {
        for (int i : r.secretDoorTiles) {
            Tile t = ras.tiles[i];
            t.ceilHeight = t.floorHeight;
            t.blockMotion = true;
        }
    }

    static void addColumns(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, boolean[] reserved,
                           Converter.Result r, Art art) {
        List<double[]> shapes = new ArrayList<>(); // {minX, maxX, minY, maxY} in Doom units
        // The wall texture each shape shows in Doom, for drawing it with that (see Art.pillar).
        Map<double[], String> faces = new java.util.IdentityHashMap<>();
        Map<Integer, String> groupFace = new HashMap<>();
        Map<Integer, Integer> groupOffset = new HashMap<>();
        Map<double[], Integer> offsets = new java.util.IdentityHashMap<>();

        // Closed loops of one-sided lines: group those lines by shared corners.
        Map<Long, Integer> group = new HashMap<>();
        Map<Long, Integer> degree = new HashMap<>();
        List<DoomMap.Line> oneSided = new ArrayList<>();
        for (DoomMap.Line l : map.lines) {
            if (map.sectorOf(l.front) >= 0 && map.sectorOf(l.back) >= 0) continue;
            oneSided.add(l);
            for (int v : new int[] {l.v1, l.v2}) degree.merge(key(map, v), 1, Integer::sum);
        }
        int next = 0;
        boolean merged = true;
        for (DoomMap.Line l : oneSided) {
            group.putIfAbsent(key(map, l.v1), next++);
            group.putIfAbsent(key(map, l.v2), next++);
        }
        while (merged) {
            merged = false;
            for (DoomMap.Line l : oneSided) {
                long a = key(map, l.v1), b = key(map, l.v2);
                int ga = group.get(a), gb = group.get(b);
                if (ga == gb) continue;
                int low = Math.min(ga, gb);
                group.put(a, low);
                group.put(b, low);
                merged = true;
            }
        }
        Map<Integer, double[]> boxes = new HashMap<>();
        Set<Integer> open = new HashSet<>(); // groups with a loose end or a branch: not a simple loop
        for (DoomMap.Line l : oneSided) {
            for (int v : new int[] {l.v1, l.v2}) {
                int gr = group.get(key(map, v));
                if (degree.get(key(map, v)) != 2) open.add(gr);
                grow(boxes.computeIfAbsent(gr, k -> emptyBox()), map.vx[v], map.vy[v]);
                int side = l.front != DoomMap.NO_SIDE ? l.front : l.back;
                if (side != DoomMap.NO_SIDE && !Textures.empty(map.sides[side].middle) && !groupFace.containsKey(gr)) {
                    groupFace.put(gr, map.sides[side].middle);
                    groupOffset.put(gr, map.sides[side].xOffset);
                }
            }
        }
        for (Map.Entry<Integer, double[]> e : boxes.entrySet()) {
            if (!open.contains(e.getKey())) {
                shapes.add(e.getValue());
                faces.put(e.getValue(), groupFace.get(e.getKey()));
                offsets.put(e.getValue(), groupOffset.getOrDefault(e.getKey(), 0));
            }
        }
        Map<Integer, String> sectorFace = new HashMap<>();

        // Small sectors with no height that aren't doors.
        Set<Integer> doors = Converter.doorSectors(map);
        Map<Integer, double[]> sectorBoxes = new HashMap<>();
        for (DoomMap.Line l : map.lines) {
            for (int s : new int[] {map.sectorOf(l.front), map.sectorOf(l.back)}) {
                if (s < 0 || doors.contains(s) || map.sectors[s].ceiling > map.sectors[s].floor) continue;
                double[] box = sectorBoxes.computeIfAbsent(s, k -> emptyBox());
                grow(box, map.vx[l.v1], map.vy[l.v1]);
                grow(box, map.vx[l.v2], map.vy[l.v2]);
                // Seen from the room outside it: that side's lower, upper or middle texture.
                int outside = map.sectorOf(l.front) == s ? l.back : l.front;
                if (outside != DoomMap.NO_SIDE) {
                    DoomMap.Side o = map.sides[outside];
                    for (String name : new String[] {o.lower, o.upper, o.middle}) if (!Textures.empty(name)) sectorFace.putIfAbsent(s, name);
                }
            }
        }
        for (Map.Entry<Integer, double[]> e : sectorBoxes.entrySet()) {
            shapes.add(e.getValue());
            faces.put(e.getValue(), sectorFace.get(e.getKey()));
        }

        int w = g.w, h = g.h;
        Set<Long> placed = new HashSet<>();
        for (double[] box : shapes) {
            double size = Math.max(box[1] - box[0], box[3] - box[2]) / g.u;
            if (size > MAX_COLUMN || size < MIN_COLUMN) continue;
            double cx = (box[0] + box[1]) / 2, cy = (box[2] + box[3]) / 2;
            int inside = Converter.sectorAtPoint(map, cx, cy);
            if (inside >= 0 && map.sectors[inside].ceiling > map.sectors[inside].floor) continue; // open inside: a tiny room
            double px = (cx - g.minX) / g.u + 1, py = (g.maxY - cy) / g.u + 1;
            int tx = (int) Math.floor(px), ty = (int) Math.floor(py);
            if (tx < 0 || ty < 0 || tx >= w || ty >= h) continue;
            Tile t = ras.tiles[tx + ty * w];
            if (t == null || t.blockMotion || t.tileSpaceType != Tile.TileSpaceType.EMPTY) continue; // already solid
            if (!placed.add(Math.round(cx) * 100003L + Math.round(cy))) continue;
            if (reserved[tx + ty * w] || (tx == r.startTileX && ty == r.startTileY)
                    || (tx == r.returnPortalX && ty == r.returnPortalY)) {
                r.columnsInTheWay++;
                continue;
            }
            boolean tall = t.ceilHeight - t.floorHeight >= 1.5f;
            // Wide columns need open space all round, or they would plug a one-tile corridor.
            boolean wide = size > 0.625 && Converter.roomy(ras.tiles, w, h, tx, ty);
            // Doom's own pillar, if the player has its texture: a box of the pillar's own size with that texture on it.
            float height = Math.min(t.ceilHeight - t.floorHeight, 4f);
            String[] own = art == null ? null : art.pillar(faces.get(box), (int) Math.round(box[1] - box[0]), (int) Math.round(box[3] - box[2]), height,
                    offsets.getOrDefault(box, 0));
            if (own != null) {
                com.interrupt.dungeoneer.entities.Model pillar = new com.interrupt.dungeoneer.entities.Model();
                pillar.meshFile = own[0];
                pillar.textureFile = own[1];
                pillar.artType = com.interrupt.dungeoneer.entities.Entity.ArtType.entity;
                pillar.isSolid = true;
                pillar.isDynamic = false;
                pillar.collision.set((float) ((box[1] - box[0]) / g.u / 2), (float) ((box[3] - box[2]) / g.u / 2), height);
                pillar.x = (float) px;
                pillar.y = (float) py;
                pillar.z = t.getFloorHeight((float) px, (float) py) + 0.5f;
                level.entities.add(pillar);
                r.columns++;
                continue;
            }
            String name = wide ? (tall ? "Cold_Column" : "Small Wide Column") : (tall ? "Large Column" : "Small Column");
            Prefab column = new Prefab(COLUMNS, name);
            column.x = (float) px;
            column.y = (float) py;
            column.z = t.getFloorHeight((float) px, (float) py) + 0.5f;
            level.entities.add(column);
            r.columns++;
        }
    }

    /** Doom floor specials set off by walking over the line; the rest are switches (or are shot). */
    private static final int[] WALK_FLOORS = {37, 38, 82, 84, 19, 83, 36, 98, 5, 91, 22, 95, 119, 128, 129, 130, 58, 59, 92, 93, 8, 100, 56, 94, 30, 96};

    /** One floor move made to happen in play. */
    private static final class Move {
        Specials.FloorChange change;
        List<Integer> tiles = new ArrayList<>();
        /** Per trigger: {tile, 1 for a switch or 0 for a walk-over tile}, with the switch wall's direction. */
        List<int[]> triggers = new ArrayList<>();
        List<double[]> facing = new ArrayList<>();
        boolean fired;
    }

    /**
     * Makes the floor moves the converter applied happen in play: the floor starts where the map has it and
     * a {@link com.interrupt.dungeoneer.entities.triggers.TriggeredElevator} per tile takes it to its finished
     * height when the move's switch is pressed or its line is crossed.
     *
     * A move stays in its finished state from the start if any of its tiles is a ramp, a diagonal or already
     * holds a mechanism; if its lines came from a parameterised special (how those are set off isn't known
     * here); or if the player could never set it off. That last test plays the map through: starting with
     * every candidate floor in its original place, a move fires once the player can reach one of its
     * triggers, and whatever never fires is left finished.
     */
    static void addFloorMoves(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, boolean[] reserved,
                              Converter.Result r, Map<Integer, Specials.FloorChange> movedBy, int[] baseFloor, int[] finalFloor,
                              Converter.Links links, int[] startTile) {
        int w = g.w, h = g.h, u = g.u;
        Map<Specials.FloorChange, Move> moves = new java.util.LinkedHashMap<>();
        Set<Specials.FloorChange> unfit = new HashSet<>();
        Set<Specials.FloorChange> all = new HashSet<>(movedBy.values());
        for (int i = 0; i < w * h; i++) {
            Tile t = ras.tiles[i];
            int s = ras.tileSector[i];
            if (t == null || s < 0) continue;
            Specials.FloorChange fc = movedBy.get(s);
            if (fc == null || baseFloor[s] == finalFloor[s]) continue;
            if (t.tileSpaceType != Tile.TileSpaceType.EMPTY || reserved[i]
                    || t.slopeNE != 0 || t.slopeNW != 0 || t.slopeSE != 0 || t.slopeSW != 0) unfit.add(fc);
            moves.computeIfAbsent(fc, k -> new Move()).tiles.add(i);
        }
        for (java.util.Iterator<Map.Entry<Specials.FloorChange, Move>> it = moves.entrySet().iterator(); it.hasNext();) {
            Map.Entry<Specials.FloorChange, Move> e = it.next();
            Specials.FloorChange fc = e.getKey();
            Move mv = e.getValue();
            mv.change = fc;
            if (!unfit.contains(fc) && fc.special < 100000) {
                Set<Integer> used = new HashSet<>();
                for (DoomMap.Line l : map.lines) {
                    if (l.tag != fc.tag || Specials.FLOOR.get(l.special) != fc.kind) continue;
                    double x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
                    double len = Math.hypot(x2 - x1, y2 - y1);
                    if (len == 0) continue;
                    if (in(WALK_FLOORS, l.special)) {
                        int steps = Math.max(1, (int) (len / (u / 8.0)));
                        for (int k = 0; k <= steps; k++) {
                            int[] t = Converter.tileOf(g, x1 + (x2 - x1) * k / steps, y1 + (y2 - y1) * k / steps);
                            if (t[0] < 0 || t[1] < 0 || t[0] >= w || t[1] >= h) continue;
                            int i = t[0] + t[1] * w;
                            if (ras.tiles[i] == null || !used.add(i)) continue;
                            mv.triggers.add(new int[] {i, 0});
                            mv.facing.add(new double[2]);
                        }
                    } else {
                        double fx = (y2 - y1) / len, fy = -(x2 - x1) / len; // unit normal toward the front (right) side
                        int[] t = Converter.tileOf(g, (x1 + x2) / 2 + fx * u * 0.35, (y1 + y2) / 2 + fy * u * 0.35);
                        int[] at = Converter.nearestOpen(ras.tiles, w, h, t[0], t[1], null);
                        if (at == null || Math.max(Math.abs(at[0] - t[0]), Math.abs(at[1] - t[1])) > 1 || !used.add(-1 - (at[0] + at[1] * w))) continue;
                        mv.triggers.add(new int[] {at[0] + at[1] * w, 1});
                        mv.facing.add(new double[] {fx, fy});
                    }
                }
            }
            // A boss's death needs no line or switch: its move stays if its tiles can move.
            boolean boss = Specials.isBoss(fc.special) && r.bossFloorSpecials.contains(fc.special) && !unfit.contains(fc);
            if (mv.triggers.isEmpty() && !boss) it.remove();
        }

        // Play it through from the map's own floor heights.
        for (Move mv : moves.values()) setFloors(mv, ras, g, baseFloor);
        boolean changed = true;
        while (changed) {
            changed = false;
            boolean[] reach = Converter.reachable(ras.tiles, w, h, startTile[0], startTile[1], links);
            for (Move mv : moves.values()) {
                if (mv.fired) continue;
                // A boss's death needs no line or switch: it happens wherever the boss dies.
                if (r.bossFloorSpecials.contains(mv.change.special)) {
                    mv.fired = true;
                    setFloors(mv, ras, g, finalFloor);
                    changed = true;
                    continue;
                }
                for (int[] t : mv.triggers) {
                    if (!reach[t[0]]) continue;
                    mv.fired = true;
                    setFloors(mv, ras, g, finalFloor);
                    changed = true;
                    break;
                }
            }
        }

        int number = 0;
        for (Move mv : moves.values()) {
            if (!mv.fired) {
                setFloors(mv, ras, g, finalFloor);
                continue;
            }
            setFloors(mv, ras, g, baseFloor);
            String id = "floor-" + (++number);
            if (Specials.isBoss(mv.change.special)) r.bossTargets.put(mv.change.special, id);
            for (int i : mv.tiles) {
                Tile t = ras.tiles[i];
                int s = ras.tileSector[i];
                com.interrupt.dungeoneer.entities.triggers.TriggeredElevator e = new com.interrupt.dungeoneer.entities.triggers.TriggeredElevator();
                e.id = id;
                e.x = i % w + 0.5f;
                e.y = i / w + 0.5f;
                e.z = t.floorHeight + 0.5f;
                e.collision.set(0.45f, 0.45f, 0.6f);
                e.moveAmount = (float) ((finalFloor[s] - baseFloor[s]) / g.v);
                e.moveSpeed = Specials.TURBO_FLOOR.contains(mv.change.special) ? FLOOR_SPEED * 4 : FLOOR_SPEED;
                e.returnType = com.interrupt.dungeoneer.entities.triggers.TriggeredElevator.ReturnType.WAITS;
                e.endWaitTime = 1e18f; // never long enough: a second trigger doesn't send it back
                e.elevatorType = com.interrupt.dungeoneer.entities.triggers.TriggeredElevator.ElevatorType.FLOOR;
                level.entities.add(e);
                reserved[i] = true;
                r.liveFloorTiles++;
            }
            for (int k = 0; k < mv.triggers.size(); k++) {
                int i = mv.triggers.get(k)[0];
                Tile tile = ras.tiles[i];
                if (mv.triggers.get(k)[1] == 1) {
                    double[] f = mv.facing.get(k);
                    com.interrupt.dungeoneer.entities.triggers.ButtonModel b = button(id);
                    mount(b, ras.tiles, w, h, i % w, i / w, -f[0], f[1]);
                    level.entities.add(b);
                    level.entities.add(glow(b, i % w + 0.5f, i / w + 0.5f));
                } else {
                    com.interrupt.dungeoneer.entities.triggers.Trigger touch = new com.interrupt.dungeoneer.entities.triggers.Trigger();
                    touch.x = i % w + 0.5f;
                    touch.y = i / w + 0.5f;
                    touch.z = tile.floorHeight + 0.3f;
                    touch.collision.set(0.45f, 0.45f, 1.5f);
                    touch.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED;
                    touch.triggersId = id;
                    touch.triggerResets = false;
                    level.entities.add(touch);
                }
            }
            r.liveFloorMoves++;
        }
        r.floorMovesPreApplied = all.size() - r.liveFloorMoves;
    }

    private static void setFloors(Move mv, Converter.Raster ras, Converter.Grid g, int[] floor) {
        for (int i : mv.tiles) {
            Tile t = ras.tiles[i];
            t.floorHeight = (float) (floor[ras.tileSector[i]] / g.v + Converter.BASE_HEIGHT);
            t.blockMotion = t.ceilHeight - t.floorHeight <= 0f;
        }
    }

    /** How much bigger than the game's own button a switch is, so it can be found. */
    private static final float SWITCH_SCALE = 2f;

    private static boolean solid(Tile[] tiles, int w, int h, int x, int y) {
        return x < 0 || y < 0 || x >= w || y >= h || tiles[x + y * w] == null || tiles[x + y * w].blockMotion;
    }

    /**
     * Puts a switch flat on a wall of its tile, at hand height: the wall in the direction (wx, wy) if that
     * is a wall, else whichever wall the tile has. The game's button mesh is a plate that faces along y,
     * so on a wall across x it is turned a quarter turn. Pressing it pushes it into the wall.
     */
    private static void mount(com.interrupt.dungeoneer.entities.triggers.ButtonModel b, Tile[] tiles, int w, int h,
                              int tx, int ty, double wx, double wy) {
        int sx = wx < 0 ? -1 : 1, sy = wy < 0 ? -1 : 1;
        boolean alongX = Math.abs(wx) >= Math.abs(wy);
        // Walls to try, the wanted one first: {dx, dy}.
        int[][] tries = alongX
                ? new int[][] {{sx, 0}, {0, sy}, {0, -sy}, {-sx, 0}}
                : new int[][] {{0, sy}, {sx, 0}, {-sx, 0}, {0, -sy}};
        int[] wall = tries[0];
        for (int[] t : tries) {
            if (solid(tiles, w, h, tx + t[0], ty + t[1])) {
                wall = t;
                break;
            }
        }
        float out = 0.03f;   // the plate's middle, this far out from the wall
        float press = 0.03f * SWITCH_SCALE;
        b.x = tx + 0.5f + wall[0] * (0.5f - out);
        b.y = ty + 0.5f + wall[1] * (0.5f - out);
        b.z = tiles[tx + ty * w].floorHeight + 0.5f + 0.3f;
        b.rotation.set(0f, 0f, wall[0] != 0 ? 90f : 0f);
        b.triggeredTransformation.set(wall[0] * press, wall[1] * press, 0f);
    }

    /**
     * A red light with a glow beside a switch, a little out from its wall towards the middle of its tile:
     * the game's button is small and the colour of the wall, so a switch is marked the way Doom's lit
     * switch textures mark it.
     */
    private static com.interrupt.dungeoneer.entities.Light glow(com.interrupt.dungeoneer.entities.Entity b, float cx, float cy) {
        com.interrupt.dungeoneer.entities.Light l = new com.interrupt.dungeoneer.entities.Light();
        l.x = b.x + (cx - b.x) * 0.4f;
        l.y = b.y + (cy - b.y) * 0.4f;
        l.z = b.z + 0.05f;
        l.isDynamic = false;
        l.lightColor = new com.badlogic.gdx.graphics.Color(1f, 0.2f, 0.12f, 1f);
        l.range = 1.8f;
        l.haloMode = com.interrupt.dungeoneer.entities.Entity.HaloMode.CORONA_ONLY;
        l.haloSize = 0.3f;
        return l;
    }

    /** A button pressed once, as the game's own "Button" prefab but larger. */
    private static com.interrupt.dungeoneer.entities.triggers.ButtonModel button(String triggersId) {
        com.interrupt.dungeoneer.entities.triggers.ButtonModel b = new com.interrupt.dungeoneer.entities.triggers.ButtonModel();
        b.meshFile = "meshes/button.obj";
        b.textureFile = "door.png";
        b.useVerb = "Press";
        b.scale = SWITCH_SCALE;
        b.triggeredTransformation.set(0f, -0.03f, 0f);
        b.triggeredRotation.set(0f, 0f, 0f);
        b.triggerAnimationTime = 10f;
        b.floating = true;
        b.triggerResets = false;
        b.triggersId = triggersId;
        return b;
    }

    private static final int[] MONSTER_TELEPORTS = {39, 97, 125, 126};

    /**
     * Where the monsters of a sealed closet come out: the destination of a teleport line inside the area
     * they can walk, if the player can reach that destination. Null if there is none.
     */
    static int[] closetExit(DoomMap map, Converter.Grid g, Converter.Raster ras, Converter.Links links, Converter.Result r,
                            int tx, int ty, Map<Integer, int[]> cache) {
        int w = g.w, h = g.h;
        if (cache.containsKey(tx + ty * w)) return cache.get(tx + ty * w);
        // The area the monster can walk, lifts included but not teleporters: those are the way out being looked for.
        Converter.Links walking = new Converter.Links();
        walking.liftLow = links.liftLow;
        walking.teleportTo = new int[w * h];
        java.util.Arrays.fill(walking.teleportTo, -1);
        boolean[] closet = Converter.reachable(ras.tiles, w, h, tx, ty, walking);
        int[] found = null;
        for (DoomMap.Line l : map.lines) {
            if (found != null) break;
            if (l.tag == 0 || !in(MONSTER_TELEPORTS, l.special)) continue;
            double x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
            int steps = Math.max(1, (int) (Math.hypot(x2 - x1, y2 - y1) / (g.u / 8.0)));
            boolean inside = false;
            for (int k = 0; k <= steps && !inside; k++) {
                int[] t = Converter.tileOf(g, x1 + (x2 - x1) * k / steps, y1 + (y2 - y1) * k / steps);
                inside = t[0] >= 0 && t[1] >= 0 && t[0] < w && t[1] < h && closet[t[0] + t[1] * w];
            }
            if (!inside) continue;
            DoomMap.Thing dest = Converter.teleportDest(map, l.tag);
            if (dest == null) continue;
            int[] at = Converter.tileOf(g, dest.x, dest.y);
            if (!Converter.standable(ras.tiles, w, h, at[0], at[1])) {
                int[] near = Converter.nearestOpen(ras.tiles, w, h, at[0], at[1], null);
                if (near == null || Math.max(Math.abs(near[0] - at[0]), Math.abs(near[1] - at[1])) > 1) continue;
                at = near;
            }
            if (r.reachableMask[at[0] + at[1] * w] && !closet[at[0] + at[1] * w]) found = at;
        }
        for (int i = 0; i < w * h; i++) if (closet[i]) cache.put(i, found);
        return found;
    }

    /** How near the player comes to a teleport destination before its monsters appear, in tiles. */
    private static final float AMBUSH_RANGE = 3.5f;

    /** Holds a monster back until the player nears its teleport destination, then spawns it there. */
    static void makeAmbush(Level level, com.interrupt.dungeoneer.entities.Entity made, String id, int tx, int ty, Tile tile,
                           Set<String> triggers, Converter.Result r) {
        if (!(made instanceof com.interrupt.dungeoneer.entities.MonsterSpawner)) return;
        com.interrupt.dungeoneer.entities.MonsterSpawner spawner = (com.interrupt.dungeoneer.entities.MonsterSpawner) made;
        try {
            // Not a public field, but it is the one the editor sets and the level file stores.
            java.lang.reflect.Field wait = com.interrupt.dungeoneer.entities.MonsterSpawner.class.getDeclaredField("waitForTrigger");
            wait.setAccessible(true);
            wait.setBoolean(spawner, true);
        } catch (ReflectiveOperationException ex) {
            return; // this game version has no such field: the monster simply stands at the destination
        }
        spawner.id = id;
        spawner.doTeleportEffect = true;
        spawner.spawnRadius = 1.2f; // several monsters share a destination
        spawner.placeAttempts = 30;
        if (triggers.add(id)) {
            com.interrupt.dungeoneer.entities.triggers.Trigger near = new com.interrupt.dungeoneer.entities.triggers.Trigger();
            near.x = tx + 0.5f;
            near.y = ty + 0.5f;
            near.z = tile.floorHeight - 1f;
            near.collision.set(AMBUSH_RANGE, AMBUSH_RANGE, 3.5f);
            near.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED;
            near.triggersId = id;
            near.triggerResets = false;
            level.entities.add(near);
        }
        r.monstersTeleportIn++;
    }

    /**
     * The lines Doom marks impassable: railings, barred windows, invisible edges. A two-sided line can be
     * walked through unless flagged, and the tile grid knows nothing of the flag, so each flagged line gets
     * solid pieces along it. A line with a middle texture (bars, a grate, a fence) that runs along the grid
     * shows as barred panels; other pieces are invisible.
     */
    static void addBarriers(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, boolean[] reserved,
                            Converter.Result r) {
        int w = g.w, h = g.h;
        for (DoomMap.Line l : map.lines) {
            if ((l.flags & 1) == 0 || l.front < 0 || l.back < 0) continue;
            double x1 = (map.vx[l.v1] - g.minX) / (double) g.u + 1, y1 = (g.maxY - map.vy[l.v1]) / (double) g.u + 1;
            double x2 = (map.vx[l.v2] - g.minX) / (double) g.u + 1, y2 = (g.maxY - map.vy[l.v2]) / (double) g.u + 1;
            double len = Math.hypot(x2 - x1, y2 - y1);
            if (len < 0.05) continue;
            boolean alongX = Math.abs(y2 - y1) < 0.02, alongY = Math.abs(x2 - x1) < 0.02;
            boolean bars = !"-".equals(map.sides[l.front].middle) || !"-".equals(map.sides[l.back].middle);
            int before = r.barrierPieces;
            if (alongX || alongY) {
                // One piece per tile the line runs through, as long as the line is within that tile.
                double a = alongX ? Math.min(x1, x2) : Math.min(y1, y2), b = alongX ? Math.max(x1, x2) : Math.max(y1, y2);
                double across = alongX ? y1 : x1;
                for (int i = (int) Math.floor(a); i <= (int) Math.floor(b - 1e-6); i++) {
                    double lo = Math.max(a, i), hi = Math.min(b, i + 1);
                    if (hi - lo < 0.05) continue;
                    int tx = alongX ? i : (int) Math.floor(across), ty = alongX ? (int) Math.floor(across) : i;
                    Tile t = open(ras, w, h, tx, ty);
                    // A line on a tile edge belongs to either tile: take the open one.
                    if (t == null && Math.abs(across - Math.round(across)) < 0.02) {
                        if (alongX) ty--; else tx--;
                        t = open(ras, w, h, tx, ty);
                    }
                    if (t == null) continue;
                    float mid = (float) ((lo + hi) / 2), half = (float) ((hi - lo) / 2);
                    if (bars && hi - lo > 0.9 && !reserved[tx + ty * w]) {
                        Door panel = new Door();
                        panel.x = alongX ? i + 0.5f : (float) across;
                        panel.y = alongX ? (float) across : i + 0.5f;
                        panel.z = t.floorHeight + 0.5f;
                        panel.doorMesh = "meshes/door_bars.obj";
                        panel.doorDirection = alongX ? Door.DoorDirection.EAST : Door.DoorDirection.NORTH;
                        panel.collision.set(alongX ? 0.5f : 0.06f, alongX ? 0.06f : 0.5f, 0.96f);
                        panel.isLocked = true; // never opens: nothing triggers it and it takes no key
                        panel.takesKey = false;
                        panel.breakable = false;
                        level.entities.add(panel);
                        r.barPanels++;
                    } else {
                        level.entities.add(blocker(alongX ? mid : (float) across, alongX ? (float) across : mid,
                                t.floorHeight, alongX ? half : 0.06f, alongX ? 0.06f : half));
                    }
                    r.barrierPieces++;
                }
            } else {
                // Any other angle: a chain of small pieces.
                int steps = Math.max(1, (int) Math.ceil(len / 0.2));
                for (int k = 0; k <= steps; k++) {
                    double px = x1 + (x2 - x1) * k / steps, py = y1 + (y2 - y1) * k / steps;
                    Tile t = open(ras, w, h, (int) Math.floor(px), (int) Math.floor(py));
                    if (t == null) continue;
                    level.entities.add(blocker((float) px, (float) py, t.floorHeight, 0.11f, 0.11f));
                    r.barrierPieces++;
                }
            }
            if (r.barrierPieces > before) r.barrierLines++;
        }
    }

    private static Tile open(Converter.Raster ras, int w, int h, int tx, int ty) {
        if (tx < 0 || ty < 0 || tx >= w || ty >= h) return null;
        Tile t = ras.tiles[tx + ty * w];
        return t == null || t.blockMotion ? null : t;
    }

    /**
     * An invisible solid box standing on the floor. It is a plain entity, which draws nothing when hidden:
     * a Model with no mesh file crashes the game when its level loads (Model.updateDrawable).
     */
    private static com.interrupt.dungeoneer.entities.Entity blocker(float x, float y, float floorHeight, float halfX, float halfY) {
        com.interrupt.dungeoneer.entities.Entity m = new com.interrupt.dungeoneer.entities.Entity();
        m.x = x;
        m.y = y;
        m.z = floorHeight + 0.5f;
        m.artType = com.interrupt.dungeoneer.entities.Entity.ArtType.hidden;
        m.hidden = true;
        m.isSolid = true;
        m.isDynamic = false;
        m.collision.set(halfX, halfY, 3f);
        return m;
    }

    /** A flat open tile a door panel can stand in: tile {@code i} of the row across the passage. */
    /**
     * The bits of Doom's wall inside a wall-door's tile (a door jamb at the end of the doorway, E1M2's hall), as
     * solid boxes that stay when the tile lifts open, floor to the tile's open ceiling. Without them the jamb
     * lifts with the door and what stands on it (a window post) hangs over a gap.
     */
    private static void jambs(DoomMap map, Converter.Grid g, Converter.Raster ras, Level level, Art art, int tx, int ty) {
        int n = 8, w = g.w;
        Tile t = ras.tiles[tx + ty * w];
        if (t == null) return;
        boolean[][] solid = new boolean[n][n];
        int count = 0;
        for (int sx = 0; sx < n; sx++) {
            for (int sy = 0; sy < n; sy++) {
                double px = g.minX + (tx - 1 + (sx + 0.5) / n) * g.u + 0.013, py = g.maxY - (ty - 1 + (sy + 0.5) / n) * g.u - 0.017;
                if (Converter.sectorAtPoint(map, px, py) < 0) {
                    solid[sx][sy] = true;
                    count++;
                }
            }
        }
        if (count == 0 || count > n * n / 2) return;
        // Up to the highest ceiling beside it: the jamb is seen from the rooms either side, above the door too.
        float low = t.floorHeight, high = t.ceilHeight;
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int nx = tx + d[0], ny = ty + d[1];
            if (nx < 0 || ny < 0 || nx >= w || ny >= g.h) continue;
            Tile o = ras.tiles[nx + ny * w];
            if (o != null && !o.blockMotion) high = Math.max(high, o.ceilHeight);
        }
        boolean[][] used = new boolean[n][n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (!solid[x][y] || used[x][y]) continue;
                int x1 = x;
                while (x1 + 1 < n && solid[x1 + 1][y] && !used[x1 + 1][y]) x1++;
                int y1 = y;
                grow:
                while (y1 + 1 < n) {
                    for (int k = x; k <= x1; k++) if (!solid[k][y1 + 1] || used[k][y1 + 1]) break grow;
                    y1++;
                }
                for (int a = x; a <= x1; a++) for (int b = y; b <= y1; b++) used[a][b] = true;
                double bx0 = x / (double) n, bx1 = (x1 + 1) / (double) n, by0 = y / (double) n, by1 = (y1 + 1) / (double) n;
                double cx = g.minX + (tx - 1 + (bx0 + bx1) / 2) * g.u, cy = g.maxY - (ty - 1 + (by0 + by1) / 2) * g.u;
                double hx = (bx1 - bx0) / 2 * g.u, hy = (by1 - by0) / 2 * g.u;
                String any = ThinWalls.texture(map, cx, cy, 0, 64);
                String alongX = ThinWalls.texture(map, cx, cy + hy, 0, 6), alongY = ThinWalls.texture(map, cx + hx, cy, 0, 6);
                if (alongX == null) alongX = alongY != null ? alongY : any;
                if (alongY == null) alongY = alongX;
                if (alongX == null) continue;
                float height = Math.min(high - low, 6f);
                String[] files = art.pillar(alongX, alongY, (int) Math.round((bx1 - bx0) * Art.SIZE), (int) Math.round((by1 - by0) * Art.SIZE), height, 0);
                if (files == null) continue;
                com.interrupt.dungeoneer.entities.Model m = new com.interrupt.dungeoneer.entities.Model();
                m.meshFile = files[0];
                m.textureFile = files[1];
                m.artType = com.interrupt.dungeoneer.entities.Entity.ArtType.entity;
                m.isSolid = true;
                m.isDynamic = false;
                m.collision.set((float) ((bx1 - bx0) / 2), (float) ((by1 - by0) / 2), height);
                m.x = (float) (tx + (bx0 + bx1) / 2);
                m.y = (float) (ty + (by0 + by1) / 2);
                m.z = low + 0.5f;
                level.entities.add(m);
            }
        }
    }

    /**
     * Whether a row of door tiles first..last cuts the passage by itself: with those tiles shut, the tile on
     * one side of the middle of the row can't be walked to from the tile on the other side.
     */
    private static boolean sealsByItself(Converter.Raster ras, int w, int h, boolean acrossX, int first, int last, int row, boolean[] reserved) {
        if (last < first) return false;
        for (int i = first; i <= last; i++) if (!free(ras, w, h, acrossX, i, row, reserved)) return false;
        int mid = (first + last) / 2;
        int ax = acrossX ? mid : row - 1, ay = acrossX ? row - 1 : mid, bx = acrossX ? mid : row + 1, by = acrossX ? row + 1 : mid;
        if (ax < 0 || ay < 0 || bx >= w || by >= h) return false;
        Tile a = ras.tiles[ax + ay * w], b = ras.tiles[bx + by * w];
        if (a == null || b == null || a.blockMotion || b.blockMotion) return false;
        // Only round the ends of the door, within a few tiles of it (the far side may well be reached the long
        // way), with the door's own tiles left out as if shut.
        int x0 = (acrossX ? first : row) - 3, x1 = (acrossX ? last : row) + 3, y0 = (acrossX ? row : first) - 3, y1 = (acrossX ? row : last) + 3;
        Tile[] near = new Tile[ras.tiles.length];
        for (int y = Math.max(0, y0); y <= Math.min(h - 1, y1); y++) {
            for (int x = Math.max(0, x0); x <= Math.min(w - 1, x1); x++) {
                Tile t = ras.tiles[x + y * w];
                if (t != null && !t.blockMotion) near[x + y * w] = t;
            }
        }
        for (int i = first; i <= last; i++) near[acrossX ? i + row * w : row + i * w] = null;
        boolean[] reach = Converter.reachable(near, w, h, ax, ay, null);
        return !reach[bx + by * w];
    }

    private static boolean free(Converter.Raster ras, int w, int h, boolean acrossX, int i, int row, boolean[] reserved) {
        int tx = acrossX ? i : row, ty = acrossX ? row : i;
        if (tx < 0 || ty < 0 || tx >= w || ty >= h) return false;
        Tile t = ras.tiles[tx + ty * w];
        return t != null && !t.blockMotion && t.tileSpaceType == Tile.TileSpaceType.EMPTY && !reserved[tx + ty * w];
    }

    private static long key(DoomMap map, int v) {
        return ((long) map.vx[v] << 32) ^ (map.vy[v] & 0xffffffffL);
    }

    private static double[] emptyBox() {
        return new double[] {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
    }

    private static void grow(double[] box, double x, double y) {
        box[0] = Math.min(box[0], x);
        box[1] = Math.max(box[1], x);
        box[2] = Math.min(box[2], y);
        box[3] = Math.max(box[3], y);
    }

    private Fixtures() {}
}
