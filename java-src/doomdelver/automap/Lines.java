package doomdelver.automap;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.FloatArray;
import com.interrupt.dungeoneer.entities.Door;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.triggers.TriggeredInventoryCheck;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.managers.TileManager;

/**
 * What the automap draws, read off a Delver level's tiles: the floor the player has seen, and the lines
 * round it.
 *
 * Doom draws its map's own lines and nothing else, and they read well because a Doom map has few of them:
 * one per wall, one per step. A Delver level has tiles and no lines, and a line for every edge between two
 * tiles of different heights is a thicket. So the floor is filled in, which Doom doesn't do: a room is a
 * shape, lighter the higher it stands, with liquids in the game's own map colours, and the way out of the
 * level, once seen, is a tile that glows.
 * The lines are then only what stops the player or slows them:
 *
 * a wall, red, as Doom's one-sided lines are; a ledge, brown, where the floor steps by more than the player
 * can climb; and a faint line for a step they can. Ceilings are left out. A corner tile gives its slanted
 * wall. An edge is drawn once the open tile on either side of it has been seen, and edges in a row are
 * joined into one line.
 *
 * Doors are drawn as themselves, a bar across the doorway: orange, or the colour of the key it wants, found
 * by the touch box the converter puts round such a door. An open door is drawn faint.
 */
final class Lines {
    static final int WALL = 0, LEDGE = 1, STEP = 2, KINDS = 3;
    /** A step smaller than this is no line: a ramp's tiles meet at their edges. */
    private static final float SMALLEST = 0.03f;
    /** The player climbs a step of up to 0.35 (Player.stepHeight); a little over, for the game's own slack. */
    private static final float CLIMB = 0.38f;
    private static final String[] KEYS = {"Blue key", "Yellow key", "Red key"};
    /** How many shades the floor's height is told in. */
    private static final int SHADES = 12;

    /** x1, y1, x2, y2 in tiles, for each kind. */
    final FloatArray[] of = {new FloatArray(), new FloatArray(), new FloatArray()};
    /** Rows of seen floor: x1, y, x2 in tiles, then red, green, blue. */
    final FloatArray floors = new FloatArray();
    /** Seen corner tiles: x, y, which half is open (0 SW, 1 SE, 2 NW, 3 NE), then red, green, blue. */
    final FloatArray corners = new FloatArray();
    /** x, y of each tile seen that a way out of the level stands on. */
    final FloatArray exits = new FloatArray();
    /** x1, y1, x2, y2, the key (-1 none, 0 blue, 1 yellow, 2 red) and whether it is open (1) of each door seen. */
    final FloatArray doors = new FloatArray();
    int seen, openTiles;

    private final Array<TriggeredInventoryCheck> checks = new Array<TriggeredInventoryCheck>();
    private boolean[] exit = new boolean[0];
    private final Color colour = new Color();

    /** A tile there is room to stand or look in. */
    static boolean open(Tile t) {
        return t != null && !t.IsSolid() && !t.hide && !t.floorAndCeilingAreSameHeight();
    }

    /** The converter's barred windows are doors that never open, with a mesh of bars. */
    static boolean bars(Door d) {
        return d.doorMesh != null && d.doorMesh.contains("bars");
    }

    void build(Level level) {
        for (FloatArray lines : of) lines.clear();
        floors.clear();
        corners.clear();
        doors.clear();
        exits.clear();
        seen = 0;
        openTiles = 0;
        int w = level.width, h = level.height;

        // Edges between a tile and the one west of it, column by column, then north of it, row by row.
        for (int x = 0; x <= w; x++) {
            int run = -1, from = 0;
            for (int y = 0; y <= h; y++) {
                int kind = y == h ? -1 : edge(level.getTileOrNull(x - 1, y), level.getTileOrNull(x, y), true);
                if (kind == run) continue;
                if (run >= 0) of[run].addAll(x, from, x, y);
                run = kind;
                from = y;
            }
        }
        for (int y = 0; y <= h; y++) {
            int run = -1, from = 0;
            for (int x = 0; x <= w; x++) {
                int kind = x == w ? -1 : edge(level.getTileOrNull(x, y - 1), level.getTileOrNull(x, y), false);
                if (kind == run) continue;
                if (run >= 0) of[run].addAll(from, y, x, y);
                run = kind;
                from = x;
            }
        }

        // How high the level's floors go, for the shading: over every open tile, so a shade doesn't change
        // as more of the level is seen.
        float lowest = Float.MAX_VALUE, highest = -Float.MAX_VALUE;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                Tile t = level.getTileOrNull(x, y);
                if (!open(t)) continue;
                openTiles++;
                lowest = Math.min(lowest, t.floorHeight);
                highest = Math.max(highest, t.floorHeight);
            }
        }
        exits(level, w, h);

        // The floor, row by row, and the corner tiles with the wall across them. North is the smaller y.
        for (int y = 0; y < h; y++) {
            int run = Integer.MIN_VALUE, from = 0;
            for (int x = 0; x <= w; x++) {
                Tile t = x == w ? null : level.getTileOrNull(x, y);
                boolean shown = open(t) && t.seen;
                int shade = Integer.MIN_VALUE;
                if (shown) {
                    seen++;
                    if (exit[x + y * w]) exits.addAll(x, y);
                    shade = shade(t, lowest, highest);
                    if (t.tileSpaceType != Tile.TileSpaceType.EMPTY) {
                        int half = t.tileSpaceType == Tile.TileSpaceType.OPEN_SW ? 0 : t.tileSpaceType == Tile.TileSpaceType.OPEN_SE ? 1
                                : t.tileSpaceType == Tile.TileSpaceType.OPEN_NW ? 2 : 3;
                        paint(t, shade);
                        corners.addAll(x, y, half, colour.r, colour.g, colour.b);
                        if (half == 0 || half == 3) of[WALL].addAll(x, y, x + 1, y + 1);
                        else of[WALL].addAll(x + 1, y, x, y + 1);
                        shade = Integer.MIN_VALUE; // not part of a row
                    }
                }
                if (shade == run) continue;
                if (run != Integer.MIN_VALUE) {
                    paint(level.getTileOrNull(from, y), run);
                    floors.addAll(from, y, x, colour.r, colour.g, colour.b);
                }
                run = shade;
                from = x;
            }
        }

        doors(level);
    }

    /** A number for how a tile's floor is painted: its height's shade, or below 0 for a liquid. */
    private static int shade(Tile t, float lowest, float highest) {
        Color liquid = liquid(t);
        if (liquid != null) return -2 - (Color.rgb888(liquid) & 0xffffff);
        float span = highest - lowest;
        return span < 0.01f ? SHADES / 2 : Math.round((t.floorHeight - lowest) / span * (SHADES - 1));
    }

    /** Sets {@link #colour} for a tile with that number. */
    private void paint(Tile t, int shade) {
        if (shade < 0) {
            Color liquid = t == null ? null : liquid(t);
            if (liquid == null) colour.set(0.1f, 0.2f, 0.4f, 1f);
            else colour.set(liquid.r * 0.5f, liquid.g * 0.5f, liquid.b * 0.5f, 1f);
        } else {
            float k = shade / (float) (SHADES - 1);
            colour.set(0.13f + 0.2f * k, 0.14f + 0.2f * k, 0.18f + 0.22f * k, 1f);
        }
    }

    /** The game's own map colour for a tile of liquid, as its small map paints water and lava; null for dry floor. */
    private static Color liquid(Tile t) {
        Color named = null;
        try {
            named = TileManager.instance == null ? null : TileManager.instance.getMapColor(t);
        } catch (RuntimeException none) {
            // A tile the game has no data for: dry floor.
        }
        if (named != null) return named;
        if (t.data == null) return null;
        return t.data.isLava ? Color.ORANGE : t.data.isWater ? Color.ROYAL : null;
    }

    /** The line on the edge between two tiles, a to the west or north of b: a kind, or -1 for none. */
    private static int edge(Tile a, Tile b, boolean westEast) {
        boolean aOpen = open(a), bOpen = open(b);
        boolean aSeen = aOpen && a.seen, bSeen = bOpen && b.seen;
        if (!aSeen && !bSeen) return -1;
        // Whether each tile is open up to this edge: a corner tile is wall along two of its sides.
        boolean aTo = aOpen && !(westEast ? a.isEastSolid() : a.isSouthSolid());
        boolean bTo = bOpen && !(westEast ? b.isWestSolid() : b.isNorthSolid());
        if (aTo != bTo) return (aTo ? aSeen : bSeen) ? WALL : -1;
        if (!aTo) return -1;
        float f1, f2;
        if (westEast) {
            f1 = a.getNEFloorHeight() - b.getNWFloorHeight();
            f2 = a.getSEFloorHeight() - b.getSWFloorHeight();
        } else {
            f1 = a.getSWFloorHeight() - b.getNWFloorHeight();
            f2 = a.getSEFloorHeight() - b.getNEFloorHeight();
        }
        float step = Math.max(Math.abs(f1), Math.abs(f2));
        return step > CLIMB ? LEDGE : step > SMALLEST ? STEP : -1;
    }

    /** The tiles a way out of the level stands on: the converter's exits say "EXIT TO". */
    private void exits(Level level, int w, int h) {
        if (exit.length != w * h) exit = new boolean[w * h];
        else java.util.Arrays.fill(exit, false);
        exits(level.entities, w, h);
        exits(level.non_collidable_entities, w, h);
        exits(level.static_entities, w, h);
    }

    private void exits(Array<Entity> in, int w, int h) {
        if (in == null) return;
        for (int i = 0; i < in.size; i++) {
            Entity e = in.get(i);
            if (!(e instanceof TriggeredWarp) || !e.isActive || !"EXIT TO".equals(((TriggeredWarp) e).useVerb)) continue;
            int x = (int) Math.floor(e.x), y = (int) Math.floor(e.y);
            if (x >= 0 && y >= 0 && x < w && y < h) exit[x + y * w] = true;
        }
    }

    private void doors(Level level) {
        checks.clear();
        // The level keeps what nothing bumps into (a touch box is one) apart from what things do.
        checks(level.entities);
        checks(level.non_collidable_entities);
        checks(level.static_entities);
        Array<Entity> all = level.entities;
        if (all == null) return;
        for (int i = 0; i < all.size; i++) {
            Entity e = all.get(i);
            if (!(e instanceof Door) || !e.isActive || bars((Door) e)) continue;
            Door d = (Door) e;
            boolean acrossX = d.collision.x >= d.collision.y;
            float half = Math.max(d.collision.x, d.collision.y);
            // Seen from either side of it.
            boolean shown = false;
            for (int side = -1; side <= 1 && !shown; side++) {
                Tile t = level.getTileOrNull((int) Math.floor(d.x + (acrossX ? 0f : side * 0.6f)), (int) Math.floor(d.y + (acrossX ? side * 0.6f : 0f)));
                shown = open(t) && t.seen;
            }
            if (!shown) continue;
            int key = -1;
            for (int c = 0; c < checks.size && key < 0; c++) {
                TriggeredInventoryCheck check = checks.get(c);
                if (Math.abs(d.x - check.x) <= check.collision.x + 0.3f && Math.abs(d.y - check.y) <= check.collision.y + 0.3f) key = key(check.itemName);
            }
            if (acrossX) doors.addAll(d.x - half, d.y, d.x + half, d.y);
            else doors.addAll(d.x, d.y - half, d.x, d.y + half);
            doors.addAll(key, d.doorState == Door.DoorState.OPEN || d.doorState == Door.DoorState.OPENING ? 1f : 0f);
        }
    }

    private void checks(Array<Entity> in) {
        if (in == null) return;
        for (int i = 0; i < in.size; i++) {
            Entity e = in.get(i);
            if (e instanceof TriggeredInventoryCheck && key(((TriggeredInventoryCheck) e).itemName) >= 0) checks.add((TriggeredInventoryCheck) e);
        }
    }

    private static int key(String name) {
        if (name == null) return -1;
        for (int k = 0; k < KEYS.length; k++) {
            if (KEYS[k].equals(name)) return k;
        }
        return -1;
    }
}
