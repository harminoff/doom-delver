package doomdelver.wad2delver;

import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.helpers.TileEdges;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Gives a converted level its textures (see {@link Textures} for what each Doom name becomes).
 *
 * <ul>
 *   <li>Floors and ceilings take their sector's flats. Sky ceilings use Delver's sky texture (the ceiling
 *       isn't drawn and the level's sky shows), and the level gets Delver's sky mesh.</li>
 *   <li>Delver draws the wall between two tiles with the texture of the tile on the far side, per face, so
 *       each face is set on that tile. Its texture comes from the Doom wall a short ray crosses going from
 *       the viewing tile into it: the middle texture of a one-sided wall, the lower texture of a step up,
 *       the upper texture where the ceiling drops, as Doom shows them from that side. Faces into solid rock
 *       get a solid tile to carry their textures.</li>
 *   <li>Connected sky areas share one ceiling height (their highest): in Doom the walls between two sky
 *       ceilings aren't drawn, but in Delver they would hang in the sky.</li>
 * </ul>
 */
final class Surfaces {
    private static final int SOLID = 0, LOWER = 1, UPPER = 2;
    private static final float EPS = 0.01f;

    private final DoomMap map;
    private final Converter.Grid g;
    private final Tile[] tiles;
    private final int[] tileSector, floor, ceil;
    private final Converter.Result r;
    private final List<Integer>[] buckets;
    private final String[] mid, lower, upper;
    private final String mapMid;
    private final int[] seen;
    private int ray;

    static void apply(DoomMap map, Converter.Grid g, Tile[] tiles, int[] tileSector, int[] floor, int[] ceil, Level level, Converter.Result r, Art art) {
        Surfaces s = new Surfaces(map, g, tiles, tileSector, floor, ceil, r);
        s.art = art;
        s.run(level);
    }

    /** Doom's own textures, when the player has them (see {@link Art}); null for Delver's stand-ins. */
    private Art art;

    @SuppressWarnings("unchecked")
    private Surfaces(DoomMap map, Converter.Grid g, Tile[] tiles, int[] tileSector, int[] floor, int[] ceil, Converter.Result r) {
        this.map = map;
        this.g = g;
        this.tiles = tiles;
        this.tileSector = tileSector;
        this.floor = floor;
        this.ceil = ceil;
        this.r = r;
        this.seen = new int[map.lines.length];

        // Each sector's most common wall, lower and upper texture: the fallback when a ray finds nothing.
        int n = map.sectors.length;
        Map<String, Integer>[] midCount = new Map[n], lowerCount = new Map[n], upperCount = new Map[n];
        Map<String, Integer> all = new HashMap<>();
        for (DoomMap.Line l : map.lines) {
            boolean twoSided = l.front != DoomMap.NO_SIDE && l.back != DoomMap.NO_SIDE;
            for (int sideIndex : new int[] {l.front, l.back}) {
                if (sideIndex == DoomMap.NO_SIDE) continue;
                DoomMap.Side s = map.sides[sideIndex];
                if (twoSided) {
                    count(lowerCount, s.sector, s.lower);
                    count(upperCount, s.sector, s.upper);
                } else {
                    count(midCount, s.sector, s.middle);
                    if (!Textures.empty(s.middle)) all.merge(s.middle, 1, Integer::sum);
                }
            }
        }
        mid = new String[n];
        lower = new String[n];
        upper = new String[n];
        for (int s = 0; s < n; s++) {
            mid[s] = most(midCount[s]);
            lower[s] = most(lowerCount[s]);
            upper[s] = most(upperCount[s]);
        }
        mapMid = all.isEmpty() ? "STONE" : most(all);

        // Lines by tile, so a ray only tests the lines near it.
        buckets = new List[g.w * g.h];
        for (int i = 0; i < map.lines.length; i++) {
            DoomMap.Line l = map.lines[i];
            int[] a = Converter.tileOf(g, Math.min(map.vx[l.v1], map.vx[l.v2]) - 1, Math.max(map.vy[l.v1], map.vy[l.v2]) + 1);
            int[] b = Converter.tileOf(g, Math.max(map.vx[l.v1], map.vx[l.v2]) + 1, Math.min(map.vy[l.v1], map.vy[l.v2]) - 1);
            for (int y = Math.max(0, a[1]); y <= Math.min(g.h - 1, b[1]); y++) {
                for (int x = Math.max(0, a[0]); x <= Math.min(g.w - 1, b[0]); x++) {
                    int c = x + y * g.w;
                    if (buckets[c] == null) buckets[c] = new ArrayList<>(4);
                    buckets[c].add(i);
                }
            }
        }
    }

    private void run(Level level) {
        int w = g.w, h = g.h;
        // 1. Floors and ceilings.
        for (int i = 0; i < w * h; i++) {
            Tile t = tiles[i];
            if (t == null) continue;
            DoomMap.Sector s = map.sectors[tileSector[i]];
            boolean hurts = Textures.damaging(s.special);
            Textures.Tex f = Textures.flat(s.floorFlat, hurts);
            if (f == Textures.SKY) f = Textures.STONE_FLOOR; // a sky "floor" is a pit; Delver has no sky below
            // Doom's own flat, if the player has it. A tile is a liquid by its texture, so a liquid's flat has
            // a cell of its own that does what the Delver liquid it stands in for does (see Art.liquid).
            Textures.Tex shown = f;
            if (art != null && !Textures.isSky(s.floorFlat)) {
                String kind = f == Textures.WATER ? "WATER" : f == Textures.LAVA ? "LAVA" : f == Textures.SLIME ? "SLIME"
                        : f == Textures.SLIME_HURTS ? "SLIMEHURTS" : f == Textures.BLOOD ? "BLOOD" : f == Textures.BLOOD_HURTS ? "BLOODHURTS" : null;
                Textures.Tex own = kind != null ? art.liquid(s.floorFlat, kind) : art.flat(s.floorFlat);
                if (own != null) shown = own;
            }
            t.floorTex = shown.index;
            t.floorTexAtlas = shown.atlas;
            r.floorMaterials.merge(f.material, 1, Integer::sum);
            if (!Textures.known(s.floorFlat, true)) r.unknownTextures.merge(s.floorFlat, 1, Integer::sum);
            Textures.Liquid liquid = Textures.liquid(s.floorFlat);
            if (liquid != Textures.Liquid.NONE) r.liquidTiles++;
            if (f == Textures.LAVA || f == Textures.SLIME_HURTS || f == Textures.BLOOD_HURTS) r.hurtingTiles++;
            else if (hurts) {
                // A damaging floor that isn't one of the hurting liquids: a tile only hurts in Delver if it is
                // a liquid, so the floor poisons instead. The game's poison takes a point every few seconds
                // and never the last one, and wears off a moment after stepping off.
                com.interrupt.dungeoneer.entities.areas.StatusEffectArea area = new com.interrupt.dungeoneer.entities.areas.StatusEffectArea();
                area.x = i % w + 0.5f;
                area.y = i / w + 0.5f;
                area.z = t.floorHeight + 0.5f;
                area.collision.set(0.5f, 0.5f, 0.4f);
                area.effectType = com.interrupt.dungeoneer.statuseffects.StatusEffect.StatusEffectType.POISON;
                area.statusEffectTime = 200f;
                level.entities.add(area);
                r.poisonFloorTiles++;
            }

            Textures.Tex c = Textures.isSky(s.ceilingFlat) ? Textures.SKY : Textures.flat(s.ceilingFlat, false);
            Textures.Tex above = c;
            if (art != null && c != Textures.SKY) {
                Textures.Tex own = art.flat(s.ceilingFlat);
                if (own != null) above = own;
            }
            t.ceilTex = above.index;
            t.ceilTexAtlas = above.atlas;
            r.ceilingMaterials.merge(c.material, 1, Integer::sum);
            if (!Textures.known(s.ceilingFlat, true)) r.unknownTextures.merge(s.ceilingFlat, 1, Integer::sum);
            if (c == Textures.SKY) r.skyTiles++;
        }

        // 2. Connected sky areas share their highest ceiling, so no wall hangs between two sky ceilings.
        boolean[] done = new boolean[w * h];
        for (int i = 0; i < w * h; i++) {
            if (done[i] || !sky(i)) continue;
            List<Integer> region = new ArrayList<>();
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            queue.add(i);
            done[i] = true;
            float top = -Float.MAX_VALUE;
            while (!queue.isEmpty()) {
                int c = queue.poll();
                region.add(c);
                top = Math.max(top, tiles[c].ceilHeight);
                int cx = c % w, cy = c / w;
                for (int[] d : DIRS) {
                    int nx = cx + d[0], ny = cy + d[1];
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    int n = nx + ny * w;
                    if (!done[n] && sky(n)) {
                        done[n] = true;
                        queue.add(n);
                    }
                }
            }
            for (int c : region) {
                if (tiles[c].ceilHeight < top) {
                    tiles[c].ceilHeight = top;
                    r.skyCeilingsRaised++;
                }
            }
        }
        if (r.skyTiles > 0) {
            DrawableMesh sky = new DrawableMesh();
            sky.meshFile = "meshes/sky.obj";
            sky.textureFile = "sky.png";
            level.skybox = sky;
            // The game doesn't read a level file's skybox when it loads the level through a warp (Level.load
            // copies tiles, entities and fog only), which is how every converted map is entered. A SkyboxArea
            // sets the renderer's sky while the player is inside it, so one covers the whole level.
            com.interrupt.dungeoneer.entities.areas.SkyboxArea area = new com.interrupt.dungeoneer.entities.areas.SkyboxArea();
            area.x = w / 2f;
            area.y = h / 2f;
            area.z = -100f;
            area.collision.set(w / 2f + 1f, h / 2f + 1f, 200f);
            // Doom's own sky, on a dome made for a picture that wraps round (the game's sky mesh isn't one).
            if (art != null) {
                try {
                    String picture = art.sky(map.name);
                    if (picture != null) {
                        area.skyboxMesh = sky.meshFile = Art.SKY_MESH;
                        area.skyboxTexture = sky.textureFile = picture;
                    }
                } catch (java.io.IOException ex) {
                    // Delver's sky then
                }
            }
            level.entities.add(area);
        }

        // 3. Walls: each face on the tile it belongs to, seen from its open neighbour.
        Tile[] solid = new Tile[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = x + y * w;
                Tile a = tiles[i];
                if (a == null) continue;
                int sa = tileSector[i];
                if (a.tileSpaceType != Tile.TileSpaceType.EMPTY) {
                    // A diagonal tile draws its own slanted wall with its default texture.
                    Textures.Tex t = wallTex(diagonalRay(x, y, a.tileSpaceType), SOLID, sa, x + y, x, y, null);
                    a.wallTex = t.index;
                    a.wallTexAtlas = t.atlas;
                }
                for (int[] d : DIRS) {
                    int nx = x + d[0], ny = y + d[1];
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    int n = nx + ny * w;
                    TileEdges face = faceToward(d);
                    // Where this tile is along the wall, counted left to right as the wall is seen from here
                    // (y grows southward): it picks the strip of a texture wider than a tile.
                    int along = d[0] > 0 ? y : d[0] < 0 ? -y : d[1] > 0 ? -x : x;
                    Tile b = tiles[n];
                    if (b == null) {
                        Textures.Tex t = wallTex(cast(x, y, d, SOLID), SOLID, sa, along, x, y, d);
                        Tile s = solid[n];
                        if (s == null) {
                            s = solid[n] = solidTile(t);
                            r.solidTiles++;
                        }
                        s.setWallTexture(face, t.index, t.atlas);
                        offset(s, face, true);
                        continue;
                    }
                    if (b.tileSpaceType != Tile.TileSpaceType.EMPTY) {
                        // The closed half of a diagonal neighbour can face this tile.
                        Textures.Tex t = wallTex(cast(x, y, d, SOLID), SOLID, sa, along, x, y, d);
                        b.setWallTexture(face, t.index, t.atlas);
                        offset(b, face, true);
                    }
                    if (b.getMaxFloorHeight() > a.floorHeight + EPS) {
                        Textures.Tex t = wallTex(cast(x, y, d, LOWER), LOWER, sa, along, x, y, d);
                        b.setBottomWallTexture(face, t.index, t.atlas);
                        offset(b, face, false);
                    }
                    if (b.ceilHeight < a.ceilHeight - EPS) {
                        Textures.Tex t = wallTex(cast(x, y, d, UPPER), UPPER, sa, along, x, y, d);
                        b.setWallTexture(face, t.index, t.atlas);
                        offset(b, face, true);
                    }
                }
            }
        }
        for (int i = 0; i < w * h; i++) if (solid[i] != null) tiles[i] = solid[i];
    }

    private static final int[][] DIRS = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};

    /**
     * The face of the neighbour at offset d that looks back at this tile. Delver's North face is on a tile's
     * -y side, South on +y, East on -x and West on +x (see Tesselator).
     */
    private static TileEdges faceToward(int[] d) {
        if (d[1] == 1) return TileEdges.North;
        if (d[1] == -1) return TileEdges.South;
        if (d[0] == 1) return TileEdges.East;
        return TileEdges.West;
    }

    private boolean sky(int i) {
        Tile t = tiles[i];
        return t != null && Textures.SKY.atlas.equals(t.ceilTexAtlas) && t.ceilTex == Textures.SKY.index;
    }

    private static Tile solidTile(Textures.Tex t) {
        Tile s = new Tile();
        s.blockMotion = true;
        s.renderSolid = true;
        s.tileSpaceType = Tile.TileSpaceType.SOLID;
        s.wallTex = t.index;
        s.wallTexAtlas = t.atlas;
        return s;
    }

    /** Delver texture for a Doom texture name found by a ray, falling back to the sector's usual walls. */
    /**
     * Where the face textured last has the top row of its texture, as the game's offset for that face: the
     * game lays a wall cell from 1.5 tiles up, two tiles to a cell, and the offset moves that.
     */
    private float faceOffset;

    /** Gives a face of a tile the offset of the texture it was just given (its upper part, or its lower). */
    private void offset(Tile t, TileEdges face, boolean top) {
        if (faceOffset == 0 && t.materials == null) return;
        if (t.materials == null) t.materials = new com.interrupt.dungeoneer.tiles.TileMaterials();
        com.interrupt.dungeoneer.tiles.TileSurface s = top ? t.materials.getTopSurface(face) : t.materials.getBottomSurface(face);
        if (s == null) {
            s = new com.interrupt.dungeoneer.tiles.TileSurface();
            if (top) t.materials.setTopSurface(face, s);
            else t.materials.setBottomSurface(face, s);
        }
        s.yOffset = faceOffset;
    }

    /**
     * Doom's own texture for a face, placed as Doom places it. Along the wall: the texture starts at the
     * left end of the Doom line as it is seen, moved by the side's x offset, so the face shows the part its
     * left edge comes to. Up and down, by Doom's pegging: a wall's texture hangs from the ceiling, or stands
     * on the floor if the line is "lower unpegged"; the texture over an opening stands on the opening's top,
     * or hangs from the ceiling if "upper unpegged"; the one under an opening hangs from the step's top, or
     * from the ceiling if "lower unpegged"; all moved by the side's y offset. A face no ray found a line for
     * hangs from its sector's ceiling. {@code d} is which way the face is looked at, null for the slanted
     * wall of a diagonal tile, which the game gives no offset.
     */
    private Textures.Tex ownWall(String name, boolean found, int sector, int along, int x, int y, int[] d) {
        int phase = along * g.u;
        double top = sector >= 0 ? map.sectors[sector].ceiling : 0;
        if (found && hitLine >= 0 && d != null) {
            DoomMap.Line l = map.lines[hitLine];
            int from = hitFront ? l.v1 : l.v2, to = hitFront ? l.v2 : l.v1;
            double ox = map.vx[from], oy = map.vy[from], dx = map.vx[to] - ox, dy = map.vy[to] - oy, len = Math.hypot(dx, dy);
            // The face's left end as it is looked at: west when looking north, east looking south, and so on.
            double px = cx(d[1] < 0 ? x : d[1] > 0 ? x + 1 : d[0] > 0 ? x + 1 : x);
            double py = cy(d[1] < 0 ? y : d[1] > 0 ? y + 1 : d[0] > 0 ? y : y + 1);
            DoomMap.Side side = map.sides[hitFront ? l.front : l.back];
            int otherSide = hitFront ? l.back : l.front;
            double run = len == 0 ? 0 : ((px - ox) * dx + (py - oy) * dy) / len;
            int step = dx == 0 || dy == 0 ? 4 : 16; // a slanted line's faces each meet it somewhere else: fewer cells
            phase = (int) Math.round((run + side.xOffset) / step) * step;
            DoomMap.Sector near = map.sectors[side.sector], far = otherSide == DoomMap.NO_SIDE ? null : map.sectors[map.sides[otherSide].sector];
            int tall = art.height(name) > 0 ? art.height(name) : 128;
            boolean upperUnpegged = (l.flags & 8) != 0, lowerUnpegged = (l.flags & 16) != 0;
            if (hitPart == 'U' && far != null) top = upperUnpegged ? near.ceiling : far.ceiling + tall;
            else if (hitPart == 'L' && far != null) top = lowerUnpegged ? near.ceiling : far.floor;
            else top = lowerUnpegged ? near.floor + tall : near.ceiling;
            top += side.yOffset;
        }
        Textures.Tex own = art.wallAt(name, phase, 2 * g.v);
        if (own != null && d != null) faceOffset = (float) (((top / g.v + Converter.BASE_HEIGHT - 1.5) % 2 + 2) % 2);
        return own;
    }

    private Textures.Tex wallTex(String found, int kind, int sector, int along, int x, int y, int[] d) {
        String name = found;
        if (name == null && kind == LOWER) name = lower[sector];
        if (name == null && kind == UPPER) name = upper[sector];
        if (name == null) name = mid[sector];
        if (name == null) name = mapMid;
        if (found == null) r.wallFacesByFallback++;
        Textures.Tex t = Textures.wall(name);
        faceOffset = 0;
        Textures.Tex own = art == null ? null : ownWall(name, found != null, sector, along, x, y, d);
        if (own != null) {
            r.wallMaterials.merge(t.material, 1, Integer::sum);
            return own;
        }
        r.wallMaterials.merge(t.material, 1, Integer::sum);
        if (!Textures.known(name, false)) r.unknownTextures.merge(name, 1, Integer::sum);
        return t;
    }

    // ---------------------------------------------------------------- rays through the Doom map

    private double cx(double tx) {
        return g.minX + (tx - 1) * g.u;
    }

    private double cy(double ty) {
        return g.maxY - (ty - 1) * g.u;
    }

    /** Per tile: 0 not yet known, 1 its centre is in its own sector, 2 it isn't. */
    private byte[] centreInSector;

    /**
     * Ray from this tile's centre two tiles towards its neighbour at offset d. A tile whose centre lies in
     * another sector than its own (a deep door's sector reaching into the room's tile in front of it) starts
     * its ray further back, inside its own sector where it can, so the ray finds that sector's wall and not
     * one beyond the other sector.
     */
    private String cast(int x, int y, int[] d, int kind) {
        double x0 = cx(x + 0.5), y0 = cy(y + 0.5);
        int i = x + y * g.w, own = tileSector[i];
        if (own >= 0) {
            if (centreInSector == null) centreInSector = new byte[tiles.length];
            if (centreInSector[i] == 0) centreInSector[i] = (byte) (Converter.sectorAtPoint(map, x0, y0) == own ? 1 : 2);
            if (centreInSector[i] == 2) {
                for (int k = 1; k <= 3; k++) {
                    double bx = cx(x + 0.5 - 0.15 * k * d[0]), by = cy(y + 0.5 - 0.15 * k * d[1]);
                    if (Converter.sectorAtPoint(map, bx, by) != own) continue;
                    x0 = bx;
                    y0 = by;
                    break;
                }
            }
        }
        double x1 = cx(x + 0.5 + 2 * d[0]), y1 = cy(y + 0.5 + 2 * d[1]);
        return trace(x0, y0, x1, y1, kind, new int[] {x, y, x + d[0], y + d[1], x + 2 * d[0], y + 2 * d[1]});
    }

    /** Ray from the open corner of a diagonal tile through its closed corner. */
    private String diagonalRay(int x, int y, Tile.TileSpaceType type) {
        // Open corner, in tile steps (see Converter.diagonal: SE = +x +y).
        int ox = type == Tile.TileSpaceType.OPEN_NE || type == Tile.TileSpaceType.OPEN_SE ? 1 : -1;
        int oy = type == Tile.TileSpaceType.OPEN_SW || type == Tile.TileSpaceType.OPEN_SE ? 1 : -1;
        double x0 = cx(x + 0.5 + 0.3 * ox), y0 = cy(y + 0.5 + 0.3 * oy);
        double x1 = cx(x + 0.5 - 1.2 * ox), y1 = cy(y + 0.5 - 1.2 * oy);
        return trace(x0, y0, x1, y1, SOLID, new int[] {x, y, x - ox, y, x, y - oy, x - ox, y - oy});
    }

    /**
     * Walks the Doom lines crossed from (x0,y0) to (x1,y1), nearest first, and returns the texture Doom would
     * show from the start: for SOLID the first wall that closes the way, for LOWER the first step up, for
     * UPPER the first lower ceiling. Null if nothing fits.
     */
    /** The Doom line the last ray took its texture from (-1: none), from which side, and which of its textures (U, M, L). */
    private int hitLine = -1, candLine;
    private boolean hitFront, candFront;
    private char hitPart, candPart;

    private static char part(String name, DoomMap.Side near) {
        return name == near.lower ? 'L' : name == near.upper ? 'U' : 'M';
    }

    private String hit(String name, DoomMap.Side near, int line, boolean front) {
        hitLine = name == null ? -1 : line;
        hitFront = front;
        hitPart = name == null ? 'M' : part(name, near);
        return name;
    }

    private String keep(String name, DoomMap.Side near, int line, boolean front) {
        if (name != null) {
            candLine = line;
            candFront = front;
            candPart = part(name, near);
        }
        return name;
    }

    private String kept(String candidate) {
        hitLine = candidate == null ? -1 : candLine;
        hitFront = candFront;
        hitPart = candPart;
        return candidate;
    }

    private String trace(double x0, double y0, double x1, double y1, int kind, int[] cells) {
        ray++;
        hitLine = candLine = -1;
        List<double[]> hits = new ArrayList<>();
        double rx = x1 - x0, ry = y1 - y0;
        for (int k = 0; k + 1 < cells.length; k += 2) {
            int cxI = cells[k], cyI = cells[k + 1];
            if (cxI < 0 || cyI < 0 || cxI >= g.w || cyI >= g.h) continue;
            List<Integer> bucket = buckets[cxI + cyI * g.w];
            if (bucket == null) continue;
            for (int li : bucket) {
                if (seen[li] == ray) continue;
                seen[li] = ray;
                DoomMap.Line l = map.lines[li];
                double ax = map.vx[l.v1], ay = map.vy[l.v1];
                double sx = map.vx[l.v2] - ax, sy = map.vy[l.v2] - ay;
                double denom = rx * sy - ry * sx;
                if (Math.abs(denom) < 1e-9) continue;
                double t = ((ax - x0) * sy - (ay - y0) * sx) / denom;
                double u = ((ax - x0) * ry - (ay - y0) * rx) / denom;
                if (t <= 1e-6 || t > 1 || u < 0 || u > 1) continue;
                hits.add(new double[] {t, li});
            }
        }
        hits.sort((p, q) -> Double.compare(p[0], q[0]));

        String candidate = null;
        for (double[] hit : hits) {
            int li = (int) hit[1];
            DoomMap.Line l = map.lines[li];
            double ax = map.vx[l.v1], ay = map.vy[l.v1];
            double side = (map.vx[l.v2] - ax) * (y0 - ay) - (map.vy[l.v2] - ay) * (x0 - ax);
            // Negative = the start is on the line's right, its front side.
            int nearIndex = side < 0 ? l.front : l.back, farIndex = side < 0 ? l.back : l.front;
            boolean front = side < 0;
            if (nearIndex == DoomMap.NO_SIDE) break; // behind a one-sided wall: inside the rock
            DoomMap.Side near = map.sides[nearIndex];
            if (farIndex == DoomMap.NO_SIDE) {
                if (Textures.empty(near.middle)) return kept(candidate);
                return kind == SOLID || candidate == null ? hit(near.middle, near, li, front) : kept(candidate);
            }
            int ns = near.sector, fs = map.sides[farIndex].sector;
            if (kind == SOLID) {
                boolean closed = ceil[fs] <= floor[ns] || floor[fs] >= ceil[ns] || ceil[fs] <= floor[fs];
                if (closed) {
                    String found = floor[fs] >= ceil[ns] ? first(near.lower, near.upper, near.middle) : first(near.upper, near.lower, near.middle);
                    return found != null ? hit(found, near, li, front) : kept(candidate);
                }
                if (candidate == null) candidate = keep(first(floor[fs] > floor[ns] ? near.lower : null, ceil[fs] < ceil[ns] ? near.upper : null), near, li, front);
            } else if (kind == LOWER) {
                if (floor[fs] > floor[ns] && !Textures.empty(near.lower)) return hit(near.lower, near, li, front);
                if (candidate == null && !Textures.empty(near.lower)) candidate = keep(near.lower, near, li, front);
            } else {
                if (ceil[fs] < ceil[ns] && !Textures.empty(near.upper)) return hit(near.upper, near, li, front);
                if (candidate == null && !Textures.empty(near.upper)) candidate = keep(near.upper, near, li, front);
            }
        }
        return kept(candidate);
    }

    private static String first(String... names) {
        for (String n : names) if (!Textures.empty(n)) return n;
        return null;
    }

    private static void count(Map<String, Integer>[] counts, int sector, String name) {
        if (Textures.empty(name)) return;
        if (counts[sector] == null) counts[sector] = new HashMap<>();
        counts[sector].merge(name, 1, Integer::sum);
    }

    private static String most(Map<String, Integer> counts) {
        if (counts == null || counts.isEmpty()) return null;
        String best = null;
        int bestCount = -1;
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            // Ties go to the alphabetically first name, so conversions are repeatable.
            if (e.getValue() > bestCount || (e.getValue() == bestCount && e.getKey().compareTo(best) < 0)) {
                best = e.getKey();
                bestCount = e.getValue();
            }
        }
        return best;
    }
}
