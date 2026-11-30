package doomdelver.wad2delver;

import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Model;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.tiles.Tile;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Walls and window frames thinner than a tile, drawn at their own thickness. An experiment, off unless asked for.
 *
 * A Delver wall is a whole tile. A Doom wall a quarter of a tile thick, with windows in it, comes out as a
 * row of solid tiles and window tiles a tile deep: the supports between windows are fat blocks and each
 * window is a tunnel. This pass changes only how such a tile is shown, after everything else has been
 * worked out with the tile as it was (what the player can reach, where things go):
 * <ul>
 *   <li>the tile is opened, at the heights of the room that takes up most of the rest of it;</li>
 *   <li>the solid part of the tile becomes box meshes of its real shape with the wall's textures, solid;</li>
 *   <li>a window frame in it becomes two boxes, the sill below (solid) and the lintel above.</li>
 * </ul>
 * The player still can't cross, as before; they can now stand in the open part of the tile. A tile has
 * one floor and one ceiling, so where the two sides of a wall differ in height a strip of the room's floor
 * and ceiling shows beyond the wall.
 *
 * A window is changed whole or not at all: if any tile of its frame can't be done (a shape that isn't
 * boxes along x and y, such as a slanted wall), every tile of that frame is left as it was, so a thin
 * piece never stands beside a tile-deep one.
 */
final class ThinWalls {
    /** Samples across a tile. */
    private static final int K = 16;
    /** A tile more solid than this is left alone: it is wall with a nick in it, not a thin wall. */
    private static final double MAX_SOLID = 0.7;
    /** A shape that needs more boxes than this in one tile isn't one made of walls along x and y. */
    private static final int MAX_BOXES = 6;
    private static final int SOLID = -1, GAP = -2;

    /** For looking into what was decided, tile by tile: null unless a test sets it. */
    static StringBuilder trace;

    private ThinWalls() {
    }

    private static final class Box {
        double x0, x1, y0, y1;   // within the tile, 0..1
        float low, high;         // world heights
        boolean solid;
        int kind;                // 0 wall, 1 sill, 2 lintel
    }

    private static final class Plan {
        int tile;
        Set<Integer> frames = new HashSet<>();
        Runnable change;
    }

    /** Returns how many tiles were changed. */
    static int apply(DoomMap map, Converter.Grid g, Tile[] tiles, int[] tileSector, int[] floor, int[] ceil, Level level,
                     boolean[] reserved, Art art) {
        int w = g.w, h = g.h;
        boolean[] frame = Converter.frames(map, floor, ceil);
        // Decided for every tile first, from the tiles as they are; then whole windows are kept or dropped.
        List<Plan> plans = new ArrayList<>();
        Set<Integer> failed = new HashSet<>();
        int[][] s = new int[K][K];
        for (int ty = 1; ty < h - 1; ty++) {
            for (int tx = 1; tx < w - 1; tx++) {
                int i = tx + ty * w;
                Tile t = tiles[i];
                int own = t == null ? -1 : tileSector[i];
                if (t != null && (own < 0 || !frame[own])) continue;
                boolean fits = !reserved[i] && (t == null || (!t.blockMotion && t.tileSpaceType == Tile.TileSpaceType.EMPTY
                        && t.slopeNE == 0 && t.slopeNW == 0 && t.slopeSE == 0 && t.slopeSW == 0));
                Plan plan = null;
                if (fits) {
                    boolean any = false;
                    for (int sx = 0; sx < K; sx++) {
                        for (int sy = 0; sy < K; sy++) {
                            double px = g.minX + (tx - 1 + (sx + 0.5) / K) * g.u + 0.013, py = g.maxY - (ty - 1 + (sy + 0.5) / K) * g.u - 0.017;
                            int sec = Converter.sectorAtPoint(map, px, py);
                            s[sx][sy] = sec >= 0 && ceil[sec] > floor[sec] ? sec : SOLID;
                            any |= s[sx][sy] != SOLID;
                        }
                    }
                    if (!any && t == null) continue; // solid rock
                    plan = plan(map, g, tiles, tileSector, floor, ceil, level, art, frame, s, tx, ty, t, own);
                }
                if (!fits && t != null && trace != null) trace.append(String.format(java.util.Locale.ROOT, "tile %d,%d left: %s%n", tx, ty, reserved[i] ? "reserved" : "not a plain open tile"));
                if (plan != null) plans.add(plan);
                else if (t != null) failed.add(own);
            }
        }
        int done = 0;
        Set<Integer> changed = new HashSet<>();
        for (Plan p : plans) {
            boolean whole = true;
            for (int f : p.frames) whole &= !failed.contains(f);
            if (!whole) {
                if (trace != null) trace.append(String.format(java.util.Locale.ROOT, "tile %d,%d left: its window has a tile that can't be done%n", p.tile % w, p.tile / w));
                continue;
            }
            p.change.run();
            changed.add(p.tile);
            done++;
        }
        // The ends of those walls: an open tile beside one, holding a sliver of Doom's wall (the post where a window
        // meets the corner of a building, E1M2's south hall), gets that sliver as boxes, or the wall stops short
        // of the corner and the sky shows through the gap.
        for (int i : new java.util.ArrayList<>(changed)) {
            int x = i % w, y = i / w;
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = x + d[0], ny = y + d[1];
                if (nx < 1 || ny < 1 || nx >= w - 1 || ny >= h - 1) continue;
                int j = nx + ny * w;
                Tile t = tiles[j];
                if (t == null || t.blockMotion || reserved[j] || changed.contains(j) || t.tileSpaceType != Tile.TileSpaceType.EMPTY) continue;
                if (t.slopeNE != 0 || t.slopeNW != 0 || t.slopeSE != 0 || t.slopeSW != 0) continue;
                if (sliver(map, g, tiles, tileSector, level, art, nx, ny)) {
                    changed.add(j);
                    done++;
                }
            }
        }
        return done;
    }

    /**
     * Boxes for the bits of Doom's wall in an open tile, when there are a few and they make no more than two
     * rectangles along x and y: from the tile's floor to its ceiling. The tile stays as it is.
     */
    private static boolean sliver(DoomMap map, Converter.Grid g, Tile[] tiles, int[] tileSector, Level level, Art art, int tx, int ty) {
        boolean[][] solid = new boolean[K][K];
        int count = 0;
        for (int sx = 0; sx < K; sx++) {
            for (int sy = 0; sy < K; sy++) {
                double px = g.minX + (tx - 1 + (sx + 0.5) / K) * g.u + 0.013, py = g.maxY - (ty - 1 + (sy + 0.5) / K) * g.u - 0.017;
                if (Converter.sectorAtPoint(map, px, py) < 0) {
                    solid[sx][sy] = true;
                    count++;
                }
            }
        }
        if (count < K * K / 16 || count > K * K / 2) return false;
        List<double[]> rects = new ArrayList<>();
        boolean[][] used = new boolean[K][K];
        for (int y = 0; y < K; y++) {
            for (int x = 0; x < K; x++) {
                if (!solid[x][y] || used[x][y]) continue;
                int x1 = x;
                while (x1 + 1 < K && solid[x1 + 1][y] && !used[x1 + 1][y]) x1++;
                int y1 = y;
                grow:
                while (y1 + 1 < K) {
                    for (int k = x; k <= x1; k++) if (!solid[k][y1 + 1] || used[k][y1 + 1]) break grow;
                    y1++;
                }
                for (int a = x; a <= x1; a++) for (int b = y; b <= y1; b++) used[a][b] = true;
                rects.add(new double[] {x / (double) K, (x1 + 1) / (double) K, y / (double) K, (y1 + 1) / (double) K});
                if (rects.size() > 2) return false;
            }
        }
        Tile t = tiles[tx + ty * g.w];
        float low = t.floorHeight, height = Math.min(t.ceilHeight - t.floorHeight, 6f);
        List<Entity> models = new ArrayList<>();
        for (double[] b : rects) {
            double cx = g.minX + (tx - 1 + (b[0] + b[1]) / 2) * g.u, cy = g.maxY - (ty - 1 + (b[2] + b[3]) / 2) * g.u;
            double hx = (b[1] - b[0]) / 2 * g.u, hy = (b[3] - b[2]) / 2 * g.u;
            String alongX = first(texture(map, cx, cy + hy, 0, 6), texture(map, cx, cy - hy, 0, 6));
            String alongY = first(texture(map, cx + hx, cy, 0, 6), texture(map, cx - hx, cy, 0, 6));
            String any = texture(map, cx, cy, 0, 64);
            if (alongX == null) alongX = alongY != null ? alongY : any;
            if (alongY == null) alongY = alongX;
            if (alongX == null) return false;
            String[] files = art.pillar(alongX, alongY, (int) Math.round((b[1] - b[0]) * Art.SIZE), (int) Math.round((b[3] - b[2]) * Art.SIZE), height, 0);
            if (files == null) return false;
            Model m = new Model();
            m.meshFile = files[0];
            m.textureFile = files[1];
            m.artType = Entity.ArtType.entity;
            m.isSolid = true;
            m.isDynamic = false;
            m.collision.set((float) ((b[1] - b[0]) / 2), (float) ((b[3] - b[2]) / 2), height);
            m.x = (float) (tx + (b[0] + b[1]) / 2);
            m.y = (float) (ty + (b[2] + b[3]) / 2);
            m.z = low + 0.5f;
            models.add(m);
        }
        for (Entity m : models) level.entities.add(m);
        if (trace != null) trace.append(String.format(java.util.Locale.ROOT, "tile %d,%d sliver: %d box(es)%n", tx, ty, models.size()));
        return true;
    }

    /** The change for one tile, or null if its wall can't be drawn as boxes. */
    private static Plan plan(DoomMap map, Converter.Grid g, Tile[] tiles, int[] tileSector, int[] floor, int[] ceil, Level level,
                             Art art, boolean[] frame, int[][] s, int tx, int ty, Tile t, int own) {
        int w = g.w, i = tx + ty * w;
        // The room: the open sector, not itself a frame, that most of the tile belongs to; indoors before sky.
        java.util.Map<Integer, Integer> count = new java.util.TreeMap<>();
        int solidCells = 0;
        for (int x = 0; x < K; x++) {
            for (int y = 0; y < K; y++) {
                int sec = s[x][y];
                if (sec == SOLID) solidCells++;
                else if (sec != own && !frame[sec]) count.merge(sec, 1, Integer::sum);
            }
        }
        if (solidCells > MAX_SOLID * K * K) return rejected(tx, ty, "mostly solid");
        int room = -1;
        for (java.util.Map.Entry<Integer, Integer> e : count.entrySet()) {
            if (e.getValue() < K) continue; // a sliver
            boolean sky = Textures.isSky(map.sectors[e.getKey()].ceilingFlat);
            boolean roomSky = room >= 0 && Textures.isSky(map.sectors[room].ceilingFlat);
            if (room < 0 || (roomSky && !sky) || (roomSky == sky && e.getValue() > count.get(room))) room = e.getKey();
        }
        if (room < 0) return rejected(tx, ty, "no room");
        float roomFloor = (float) (floor[room] / g.v + Converter.BASE_HEIGHT), roomCeil = (float) (ceil[room] / g.v + Converter.BASE_HEIGHT);
        if (roomCeil - roomFloor < 0.5f) return rejected(tx, ty, "room too low");

        // What each sample is to the room: wall, a part of the room (nothing to draw), or a sector whose floor
        // is higher or ceiling lower than the room's, which gets a sill and a lintel.
        int[][] cls = new int[K][K];
        Plan plan = new Plan();
        plan.tile = i;
        boolean something = false, solidSeen = false;
        for (int x = 0; x < K; x++) {
            for (int y = 0; y < K; y++) {
                int sec = s[x][y];
                if (sec == SOLID) {
                    cls[x][y] = SOLID;
                    solidSeen = true;
                } else if (sec == room || (floor[sec] <= floor[room] && ceil[sec] >= ceil[room])) {
                    cls[x][y] = GAP;
                } else {
                    cls[x][y] = sec;
                    // A frame the player walks through (a beam over a doorway) must stay walkable: no box may stand in it.
                    boolean walkable = floor[sec] - floor[room] <= Converter.DOOM_STEP && ceil[sec] - floor[sec] >= 56;
                    if (walkable && t != null) return rejected(tx, ty, "walkable frame sector " + sec);
                    if (frame[sec]) plan.frames.add(sec);
                }
                something |= cls[x][y] != GAP;
            }
        }
        if (!something || (t == null && !solidSeen)) return rejected(tx, ty, "nothing to draw");

        // Boxes: each kind of sample cut into rectangles, widest first along x, then as far down as it goes.
        List<Box> boxes = new ArrayList<>();
        boolean[][] used = new boolean[K][K];
        int rects = 0;
        for (int y = 0; y < K; y++) {
            for (int x = 0; x < K; x++) {
                if (used[x][y] || cls[x][y] == GAP) continue;
                int c = cls[x][y], x1 = x;
                while (x1 + 1 < K && !used[x1 + 1][y] && cls[x1 + 1][y] == c) x1++;
                int y1 = y;
                grow:
                while (y1 + 1 < K) {
                    for (int k = x; k <= x1; k++) if (used[k][y1 + 1] || cls[k][y1 + 1] != c) break grow;
                    y1++;
                }
                for (int a = x; a <= x1; a++) for (int b = y; b <= y1; b++) used[a][b] = true;
                if (++rects > MAX_BOXES) return rejected(tx, ty, "too many boxes");
                double bx0 = x / (double) K, bx1 = (x1 + 1) / (double) K, by0 = y / (double) K, by1 = (y1 + 1) / (double) K;
                if (c == SOLID) {
                    boxes.add(box(bx0, bx1, by0, by1, roomFloor, roomCeil, true, 0));
                } else {
                    float sill = (float) (floor[c] / g.v + Converter.BASE_HEIGHT), lintel = (float) (ceil[c] / g.v + Converter.BASE_HEIGHT);
                    boolean walkable = floor[c] - floor[room] <= Converter.DOOM_STEP && ceil[c] - floor[c] >= 56;
                    if (sill > roomFloor + 0.02f && !walkable) boxes.add(box(bx0, bx1, by0, by1, roomFloor, Math.min(sill, roomCeil), true, 1));
                    if (lintel < roomCeil - 0.02f) boxes.add(box(bx0, bx1, by0, by1, Math.max(lintel, roomFloor), roomCeil, false, 2));
                }
            }
        }
        if (boxes.isEmpty()) return null;
        if (trace != null) {
            trace.append(String.format(java.util.Locale.ROOT, "tile %d,%d %s room %d:", tx, ty, t == null ? "solid" : "frame " + own, room));
            for (Box b : boxes) trace.append(String.format(java.util.Locale.ROOT, " [%s x %.2f-%.2f y %.2f-%.2f z %.2f-%.2f]",
                    b.kind == 0 ? "wall" : b.kind == 1 ? "sill" : "lintel", b.x0, b.x1, b.y0, b.y1, b.low, b.high));
            trace.append(System.lineSeparator());
        }

        // Every box needs its mesh and picture before anything is changed.
        List<Entity> models = new ArrayList<>();
        for (Box b : boxes) {
            double cx = g.minX + (tx - 1 + (b.x0 + b.x1) / 2) * g.u, cy = g.maxY - (ty - 1 + (b.y0 + b.y1) / 2) * g.u;
            double hx = (b.x1 - b.x0) / 2 * g.u, hy = (b.y1 - b.y0) / 2 * g.u;
            // The faces that run along x are seen from north and south of the box; the others from east and west.
            // Each pair takes the texture of the Doom line on it, so a post's end is not its side.
            String alongX = first(texture(map, cx, cy + hy, b.kind, 6), texture(map, cx, cy - hy, b.kind, 6));
            String alongY = first(texture(map, cx + hx, cy, b.kind, 6), texture(map, cx - hx, cy, b.kind, 6));
            String any = texture(map, cx, cy, b.kind, 64);
            if (alongX == null) alongX = alongY != null ? alongY : any;
            if (alongY == null) alongY = alongX;
            if (trace != null) trace.append(String.format(java.util.Locale.ROOT, "   box x %.2f-%.2f y %.2f-%.2f: along x %s, along y %s%n",
                    b.x0, b.x1, b.y0, b.y1, alongX, alongY));
            float height = Math.min(b.high - b.low, 6f);
            String[] files = art.pillar(alongX, alongY, (int) Math.round((b.x1 - b.x0) * Art.SIZE), (int) Math.round((b.y1 - b.y0) * Art.SIZE), height, 0);
            if (files == null) return rejected(tx, ty, "no picture");
            Model m = new Model();
            m.meshFile = files[0];
            m.textureFile = files[1];
            m.artType = Entity.ArtType.entity;
            m.isSolid = b.solid;
            m.isDynamic = false;
            m.collision.set((float) ((b.x1 - b.x0) / 2), (float) ((b.y1 - b.y0) / 2), height);
            m.x = (float) (tx + (b.x0 + b.x1) / 2);
            m.y = (float) (ty + (b.y0 + b.y1) / 2);
            m.z = b.low + 0.5f;
            models.add(m);
        }
        final int sector = room;
        plan.change = () -> {
            Tile open = t != null ? t : new Tile();
            open.renderSolid = false;
            open.blockMotion = false;
            open.tileSpaceType = Tile.TileSpaceType.EMPTY;
            open.floorHeight = roomFloor;
            open.ceilHeight = roomCeil;
            tiles[i] = open;
            tileSector[i] = sector;
            for (Entity m : models) level.entities.add(m);
        };
        return plan;
    }

    private static Plan rejected(int tx, int ty, String why) {
        if (trace != null) trace.append(String.format(java.util.Locale.ROOT, "tile %d,%d left: %s%n", tx, ty, why));
        return null;
    }

    private static String first(String a, String b) {
        return a != null ? a : b;
    }

    private static Box box(double x0, double x1, double y0, double y1, float low, float high, boolean solid, int kind) {
        Box b = new Box();
        b.x0 = x0;
        b.x1 = x1;
        b.y0 = y0;
        b.y1 = y1;
        b.low = low;
        b.high = high;
        b.solid = solid;
        b.kind = kind;
        return b;
    }

    /**
     * The texture of the Doom line nearest a point, within {@code reach} units, that has one of the wanted
     * kind: a wall's, a sill's (a lower texture) or a lintel's (an upper one). Failing that, any texture of
     * such a line. Null if no line is that near.
     */
    static String texture(DoomMap map, double x, double y, int kind, double reach) {
        String best = null, fallback = null;
        double bestD = reach * reach, fallbackD = reach * reach;
        for (DoomMap.Line l : map.lines) {
            double ax = map.vx[l.v1], ay = map.vy[l.v1], bx = map.vx[l.v2], by = map.vy[l.v2];
            double dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
            double u = len == 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / len));
            double px = ax + u * dx - x, py = ay + u * dy - y, d = px * px + py * py;
            if (d >= fallbackD && d >= bestD) continue;
            for (int side : new int[] {l.front, l.back}) {
                if (side == DoomMap.NO_SIDE) continue;
                DoomMap.Side sd = map.sides[side];
                String wanted = kind == 1 ? sd.lower : kind == 2 ? sd.upper : sd.middle;
                if (!Textures.empty(wanted) && d < bestD) {
                    best = wanted;
                    bestD = d;
                }
                for (String name : new String[] {sd.middle, sd.lower, sd.upper}) {
                    if (!Textures.empty(name) && d < fallbackD) {
                        fallback = name;
                        fallbackD = d;
                    }
                }
            }
        }
        return best != null ? best : fallback;
    }
}
