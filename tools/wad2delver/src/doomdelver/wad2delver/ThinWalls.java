package doomdelver.wad2delver;

import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Model;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.tiles.Tile;

import java.util.ArrayList;
import java.util.List;

/**
 * Walls and window frames thinner than a tile, drawn at their own thickness. An experiment, off unless asked for.
 *
 * A Delver wall is a whole tile. A Doom wall a quarter of a tile thick, with windows in it, comes out as a
 * row of solid tiles and window tiles a tile deep: the supports between windows are fat blocks and each
 * window is a tunnel. This pass changes only how such a tile is shown, after everything else has been
 * worked out with the tile as it was (what the player can reach, where things go):
 * <ul>
 *   <li>the tile is opened, at the heights of the room beside the wall;</li>
 *   <li>the wall itself becomes a box mesh of its real thickness with its texture on it, solid;</li>
 *   <li>a window in it becomes two boxes, the sill below (solid) and the lintel above.</li>
 * </ul>
 * The player still can't cross, as before; they can now stand in the strip of tile beside the wall. The
 * far side of the wall shares the tile's one floor and one ceiling, so where the two sides differ in
 * height a strip of the room's floor and ceiling shows beyond the wall. Only walls that run straight
 * along x or y, right across their tile, are done; the rest stay whole tiles.
 */
final class ThinWalls {
    /** Samples across a tile. */
    private static final int K = 16;
    /** The thickest wall drawn as a mesh, in tiles. */
    private static final double MAX_THICK = 0.65;
    private static final int SOLID = -1;

    private ThinWalls() {
    }

    private static final class Box {
        double x0, x1, y0, y1;   // within the tile, 0..1
        float low, high;         // world heights
        boolean solid;
        int kind;                // 0 wall, 1 sill, 2 lintel
    }

    /** Returns how many tiles were changed. */
    static int apply(DoomMap map, Converter.Grid g, Tile[] tiles, int[] tileSector, int[] floor, int[] ceil, Level level,
                     boolean[] reserved, Art art) {
        int w = g.w, h = g.h, done = 0;
        boolean[] frame = Converter.frames(map, floor, ceil);
        // Decided for every tile first, from the tiles as they are: a tile's neighbours must not have changed under it.
        List<Runnable> changes = new ArrayList<>();
        int[][] s = new int[K][K];
        for (int ty = 1; ty < h - 1; ty++) {
            for (int tx = 1; tx < w - 1; tx++) {
                int i = tx + ty * w;
                Tile t = tiles[i];
                if (reserved[i]) continue;
                int own = t == null ? -1 : tileSector[i];
                if (t != null && (own < 0 || !frame[own] || t.blockMotion || t.tileSpaceType != Tile.TileSpaceType.EMPTY
                        || t.slopeNE != 0 || t.slopeNW != 0 || t.slopeSE != 0 || t.slopeSW != 0)) continue;
                boolean any = false;
                for (int sx = 0; sx < K; sx++) {
                    for (int sy = 0; sy < K; sy++) {
                        double px = g.minX + (tx - 1 + (sx + 0.5) / K) * g.u + 0.013, py = g.maxY - (ty - 1 + (sy + 0.5) / K) * g.u - 0.017;
                        int sec = Converter.sectorAtPoint(map, px, py);
                        s[sx][sy] = sec >= 0 && ceil[sec] > floor[sec] ? sec : SOLID;
                        any |= s[sx][sy] != SOLID;
                    }
                }
                if (!any) continue;
                for (int axis = 0; axis < 2; axis++) {
                    Runnable change = plan(map, g, tiles, tileSector, floor, ceil, level, art, frame, s, tx, ty, axis, t, own);
                    if (change != null) {
                        changes.add(change);
                        done++;
                        break;
                    }
                }
            }
        }
        for (Runnable c : changes) c.run();
        return done;
    }

    /** A sample that is part of the wall: solid, or the frame set in it. */
    private static boolean blocked(int sec, boolean[] frame, int own) {
        return sec == SOLID || (own >= 0 ? sec == own : frame[sec]);
    }

    private static int at(int[][] s, int axis, int across, int along) {
        return axis == 0 ? s[across][along] : s[along][across];
    }

    /** The change for one tile whose wall runs along y (axis 0) or along x (axis 1), or null if it has no such wall. */
    private static Runnable plan(DoomMap map, Converter.Grid g, Tile[] tiles, int[] tileSector, int[] floor, int[] ceil, Level level,
                                 Art art, boolean[] frame, int[][] s, int tx, int ty, int axis, Tile t, int own) {
        int w = g.w;
        // The band: lines of samples (columns for axis 0) that are wall nearly all the way along.
        int c0 = -1, c1 = -1;
        for (int c = 0; c < K; c++) {
            int n = 0;
            for (int j = 0; j < K; j++) if (blocked(at(s, axis, c, j), frame, own)) n++;
            if (n >= 0.85 * K) {
                if (c0 < 0) c0 = c;
                else if (c1 != c - 1) return null; // two bands
                c1 = c;
            } else if (n > 0.25 * K) {
                return null; // a wall that isn't a straight band across the tile
            }
        }
        if (c0 < 0 || (c1 - c0 + 1) / (double) K > MAX_THICK) return null;
        // Open space on both sides: inside the tile, or the tile next door if the band is at the tile's edge.
        int[] side = {axis == 0 ? -1 : -w, axis == 0 ? 1 : w};
        int i = tx + ty * w;
        if (c0 == 0 && (tiles[i + side[0]] == null || tiles[i + side[0]].blockMotion)) return null;
        if (c1 == K - 1 && (tiles[i + side[1]] == null || tiles[i + side[1]].blockMotion)) return null;
        // The room beside the wall: the open sector most of the rest of the tile belongs to; indoors before sky.
        java.util.Map<Integer, Integer> count = new java.util.TreeMap<>();
        for (int c = 0; c < K; c++) {
            if (c >= c0 && c <= c1) continue;
            for (int j = 0; j < K; j++) {
                int sec = at(s, axis, c, j);
                if (sec != SOLID && sec != own && !frame[sec]) count.merge(sec, 1, Integer::sum);
            }
        }
        int room = -1;
        for (java.util.Map.Entry<Integer, Integer> e : count.entrySet()) {
            if (e.getValue() < K) continue; // a sliver
            boolean sky = Textures.isSky(map.sectors[e.getKey()].ceilingFlat);
            boolean roomSky = room >= 0 && Textures.isSky(map.sectors[room].ceilingFlat);
            if (room < 0 || (roomSky && !sky) || (roomSky == sky && e.getValue() > count.get(room))) room = e.getKey();
        }
        if (room < 0) return null;
        float roomFloor = (float) (floor[room] / g.v + Converter.BASE_HEIGHT), roomCeil = (float) (ceil[room] / g.v + Converter.BASE_HEIGHT);
        if (roomCeil - roomFloor < 0.5f) return null;

        // Along the band: what each step is. A run of wall is a box; a run of frame, a sill and a lintel.
        List<Box> boxes = new ArrayList<>();
        boolean solidSeen = false;
        int runStart = 0, runClass = Integer.MIN_VALUE;
        for (int j = 0; j <= K; j++) {
            int cls = Integer.MIN_VALUE;
            if (j < K) {
                java.util.Map<Integer, Integer> votes = new java.util.TreeMap<>();
                for (int c = c0; c <= c1; c++) votes.merge(at(s, axis, c, j), 1, Integer::sum);
                for (java.util.Map.Entry<Integer, Integer> e : votes.entrySet()) if (cls == Integer.MIN_VALUE || e.getValue() > votes.get(cls)) cls = e.getKey();
                // An opening the same height as the room is a gap, not a frame.
                if (cls != SOLID && floor[cls] <= floor[room] && ceil[cls] >= ceil[room]) cls = -2;
            }
            if (cls == runClass) continue;
            if (runClass != Integer.MIN_VALUE && runClass != -2) {
                double a0 = runStart / (double) K, a1 = j / (double) K, b0 = c0 / (double) K, b1 = (c1 + 1) / (double) K;
                if (runClass == SOLID) {
                    solidSeen = true;
                    boxes.add(box(axis, b0, b1, a0, a1, roomFloor, roomCeil, true, 0));
                } else {
                    float sill = (float) (floor[runClass] / g.v + Converter.BASE_HEIGHT), lintel = (float) (ceil[runClass] / g.v + Converter.BASE_HEIGHT);
                    // A frame the player walks through (a beam over a doorway) must stay walkable: no box may stand in it.
                    boolean walkable = floor[runClass] - floor[room] <= Converter.DOOM_STEP && ceil[runClass] - floor[runClass] >= 56;
                    if (walkable && t != null) return null;
                    if (sill > roomFloor + 0.02f && !walkable) boxes.add(box(axis, b0, b1, a0, a1, roomFloor, Math.min(sill, roomCeil), true, 1));
                    if (lintel < roomCeil - 0.02f) boxes.add(box(axis, b0, b1, a0, a1, Math.max(lintel, roomFloor), roomCeil, false, 2));
                }
            }
            runStart = j;
            runClass = cls;
        }
        if (boxes.isEmpty() || (t == null && !solidSeen)) return null;

        // Every box needs its mesh and picture before anything is changed.
        List<Entity> models = new ArrayList<>();
        for (Box b : boxes) {
            double cx = g.minX + (tx - 1 + (b.x0 + b.x1) / 2) * g.u, cy = g.maxY - (ty - 1 + (b.y0 + b.y1) / 2) * g.u;
            String texture = texture(map, cx, cy, b.kind);
            float height = Math.min(b.high - b.low, 6f);
            String[] files = art.pillar(texture, (int) Math.round((b.x1 - b.x0) * Art.SIZE), (int) Math.round((b.y1 - b.y0) * Art.SIZE), height, 0);
            if (files == null) return null;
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
        return () -> {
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
    }

    private static Box box(int axis, double b0, double b1, double a0, double a1, float low, float high, boolean solid, int kind) {
        Box b = new Box();
        b.x0 = axis == 0 ? b0 : a0;
        b.x1 = axis == 0 ? b1 : a1;
        b.y0 = axis == 0 ? a0 : b0;
        b.y1 = axis == 0 ? a1 : b1;
        b.low = low;
        b.high = high;
        b.solid = solid;
        b.kind = kind;
        return b;
    }

    /** The texture of the Doom line nearest a point that has one of the wanted kind: a wall's, a sill's or a lintel's. */
    private static String texture(DoomMap map, double x, double y, int kind) {
        String best = null, fallback = null;
        double bestD = 48 * 48, fallbackD = 64 * 64;
        for (DoomMap.Line l : map.lines) {
            double ax = map.vx[l.v1], ay = map.vy[l.v1], bx = map.vx[l.v2], by = map.vy[l.v2];
            double dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
            double u = len == 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / len));
            double px = ax + u * dx - x, py = ay + u * dy - y, d = px * px + py * py;
            if (d >= fallbackD) continue;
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
