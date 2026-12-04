package doomdelver.doomprobe;

import com.interrupt.dungeoneer.tiles.Tile;
import doomdelver.wad2delver.Converter;
import doomdelver.wad2delver.DoomMap;
import doomdelver.wad2delver.Wad;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Questions about a Doom map and about what the converter makes of it, answered as JSON for the Doom MCP
 * server (../../../server.py). It reads the map with the converter's own reader and converts it with the
 * converter's own code (the importer jar), so what it says about tiles is what a player's level gets.
 *
 *   Probe maps WAD
 *   Probe info WAD MAP               the map, the grid it is converted on, and how much of Doom's space survives
 *   Probe at WAD MAP X Y [RADIUS]    the Doom sector and the Delver tile at a point, and the lines near it
 *   Probe sector WAD MAP N           one sector: heights, flats, where it is, how many tiles it got
 *   Probe lost WAD MAP [COUNT]       the sectors that lose the most area in the conversion, with a spot to look at
 *
 * Places are in Doom's map units (x east, y north). "tile" is the Delver tile, counted from the level's top
 * left corner, and "delver" the same place as the game and the dev game count it.
 */
public final class Probe {
    private static DoomMap map;
    private static Converter.Result r;
    private static final StringBuilder out = new StringBuilder();

    public static void main(String[] a) throws Exception {
        if (a.length < 2) throw new IllegalArgumentException("Probe maps|info|at|sector|lost WAD [MAP ...]");
        Wad wad = Wad.read(Paths.get(a[1]));
        if (a[0].equals("maps")) {
            StringBuilder s = new StringBuilder("{\"type\":\"" + wad.type + "\",\"maps\":[");
            List<String> names = wad.mapNames();
            for (int i = 0; i < names.size(); i++) s.append(i > 0 ? "," : "").append('"').append(names.get(i)).append('"');
            System.out.println(s + "]}");
            return;
        }
        map = DoomMap.read(wad, a[2]);
        // The converter reports as it works: kept off the answer.
        java.io.PrintStream std = System.out;
        System.setOut(new java.io.PrintStream(new java.io.ByteArrayOutputStream()));
        try {
            Converter.Options o = new Converter.Options();
            o.returnPortal = false;
            r = Converter.convert(map, o);
        } finally {
            System.setOut(std);
        }
        switch (a[0]) {
            case "info": info(); break;
            case "at": at(Double.parseDouble(a[3]), Double.parseDouble(a[4]), a.length > 5 ? Double.parseDouble(a[5]) : 96); break;
            case "sector": sector(Integer.parseInt(a[3])); break;
            case "lost": lost(a.length > 3 ? Integer.parseInt(a[3]) : 15); break;
            default: throw new IllegalArgumentException("unknown question " + a[0]);
        }
        System.out.println(out);
    }

    // ---------------------------------------------------------------- Doom's side

    /** The sector at a point, or -1 in the void: the nearest line east of the point says which side it is on. */
    static int sectorAt(double px, double py) {
        double best = Double.MAX_VALUE;
        int sector = -1;
        for (DoomMap.Line l : map.lines) {
            double x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
            if ((y1 > py) == (y2 > py)) continue;
            double x = x1 + (py - y1) / (y2 - y1) * (x2 - x1);
            if (x <= px || x >= best) continue;
            best = x;
            // The front (right) side of a line that runs north is to its east.
            int side = y2 > y1 ? l.back : l.front;
            sector = side == DoomMap.NO_SIDE ? -1 : map.sides[side].sector;
        }
        return sector;
    }

    static double tileX(double x) {
        return (x - r.minX) / (double) r.unitsPerTile + 1;
    }

    static double tileY(double y) {
        return (r.maxY - y) / (double) r.unitsPerTile + 1;
    }

    static double delverHeight(double doom) {
        return doom / r.heightUnitsPerTile - 0.5;
    }

    static double doomHeight(double delver) {
        return (delver + 0.5) * r.heightUnitsPerTile;
    }

    // ---------------------------------------------------------------- measuring the conversion

    private static final int N = 4; // samples across a tile

    /** Per sector: samples of Doom's, and of those how many lie in a tile that is this sector's or has its heights. */
    private static int[] area, kept, sameHeights, solid, tiles;
    private static long voidOpen, voidSamples;
    private static double[] sumX, sumY, lostX, lostY;

    private static void measure() {
        int n = map.sectors.length;
        area = new int[n];
        kept = new int[n];
        sameHeights = new int[n];
        solid = new int[n];
        tiles = new int[n];
        sumX = new double[n];
        sumY = new double[n];
        lostX = new double[n];
        lostY = new double[n];
        for (int ty = 0; ty < r.height; ty++) {
            for (int tx = 0; tx < r.width; tx++) {
                int ts = r.tileSector[tx + ty * r.width];
                if (ts >= 0) tiles[ts]++;
                for (int sy = 0; sy < N; sy++) {
                    for (int sx = 0; sx < N; sx++) {
                        double x = r.minX + (tx - 1 + (sx + 0.5) / N) * r.unitsPerTile + 0.0131;
                        double y = r.maxY - (ty - 1 + (sy + 0.5) / N) * r.unitsPerTile - 0.0173;
                        int s = sectorAt(x, y);
                        if (s < 0) {
                            voidSamples++;
                            if (ts >= 0) voidOpen++;
                            continue;
                        }
                        area[s]++;
                        sumX[s] += x;
                        sumY[s] += y;
                        DoomMap.Sector d = map.sectors[s];
                        if (ts == s) kept[s]++;
                        else if (ts >= 0 && map.sectors[ts].floor == d.floor && map.sectors[ts].ceiling == d.ceiling) sameHeights[s]++;
                        else {
                            if (ts < 0) solid[s]++;
                            lostX[s] += x;
                            lostY[s] += y;
                        }
                    }
                }
            }
        }
    }

    private static void info() {
        measure();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int oneSided = 0, slanted = 0, offGrid = 0, special = 0;
        for (DoomMap.Line l : map.lines) {
            int x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
            minX = Math.min(minX, Math.min(x1, x2));
            maxX = Math.max(maxX, Math.max(x1, x2));
            minY = Math.min(minY, Math.min(y1, y2));
            maxY = Math.max(maxY, Math.max(y1, y2));
            if (l.back == DoomMap.NO_SIDE) oneSided++;
            if (l.special != 0) special++;
            int dx = Math.abs(x2 - x1), dy = Math.abs(y2 - y1);
            if (dx != 0 && dy != 0 && dx != dy) slanted++;
            else if (dx == 0 && Math.floorMod(x1 - r.minX, r.unitsPerTile) != 0 || dy == 0 && Math.floorMod(r.maxY - y1, r.unitsPerTile) != 0) offGrid++;
        }
        long total = 0, same = 0, heights = 0, lostSolid = 0, lostOther = 0;
        int noTile = 0, small = 0;
        for (int s = 0; s < map.sectors.length; s++) {
            if (map.sectors[s].ceiling <= map.sectors[s].floor) continue; // a shut door or a pillar: no space to keep
            total += area[s];
            same += kept[s];
            heights += sameHeights[s];
            lostSolid += solid[s];
            lostOther += area[s] - kept[s] - sameHeights[s] - solid[s];
            if (area[s] > 0 && tiles[s] == 0) {
                noTile++;
                if (area[s] < N * N) small++;
            }
        }
        obj();
        str("map", map.name);
        str("format", map.format);
        raw("lines", map.lines.length);
        raw("sectors", map.sectors.length);
        raw("things", map.things.length);
        raw("oneSidedLines", oneSided);
        raw("linesWithASpecial", special);
        raw("linesNotAt0_45_90", slanted);
        raw("straightLinesOffTheGrid", offGrid);
        out.append("\"bounds\":[").append(minX).append(',').append(minY).append(',').append(maxX).append(',').append(maxY).append("],");
        for (DoomMap.Thing t : map.things) {
            if (t.type != 1) continue;
            out.append("\"start\":{\"x\":").append(t.x).append(",\"y\":").append(t.y).append(",\"angle\":").append(t.angle).append("},");
            break;
        }
        out.append("\"grid\":{\"minX\":").append(r.minX).append(",\"maxY\":").append(r.maxY).append(",\"unitsPerTile\":").append(r.unitsPerTile)
                .append(",\"heightUnitsPerTile\":").append(f(r.heightUnitsPerTile)).append(",\"width\":").append(r.width).append(",\"height\":").append(r.height)
                .append(",\"rule\":\"tile x = (X - minX) / unitsPerTile + 1, tile y = (maxY - Y) / unitsPerTile + 1, Delver height = Z / heightUnitsPerTile - 0.5\"},");
        out.append("\"converted\":{\"openTiles\":").append(r.openTiles).append(",\"diagonalTiles\":").append(r.diagonalTiles).append(",\"slopedTiles\":").append(r.slopedTiles)
                .append(",\"doors\":").append(r.doors).append(",\"doorsLeftOpen\":").append(r.doorsLeftOpen).append(",\"lifts\":").append(r.lifts)
                .append(",\"teleporters\":").append(r.teleporters).append(",\"thinWallTiles\":").append(r.thinWallTiles).append(",\"windowTiles\":").append(r.windowTiles).append("},");
        out.append("\"space\":{\"note\":\"Doom's open floor area, sampled ").append(N).append(" by ").append(N).append(" to a tile: where each sample ended up\",");
        out.append("\"inItsOwnSectorsTile\":\"").append(pct(same, total)).append("\",\"inATileWithTheSameHeights\":\"").append(pct(heights, total))
                .append("\",\"inATileOfOtherHeights\":\"").append(pct(lostOther, total)).append("\",\"inASolidTile\":\"").append(pct(lostSolid, total))
                .append("\",\"solidInDoomButOpenHere\":\"").append(pct(voidOpen, voidOpen + total)).append(" of the open tiles' area\",")
                .append("\"sectorsWithNoTile\":").append(noTile).append(",\"ofThoseSmallerThanATile\":").append(small).append("}");
        out.append('}');
    }

    private static void lost(int count) {
        measure();
        List<Integer> order = new ArrayList<>();
        for (int s = 0; s < map.sectors.length; s++) {
            if (map.sectors[s].ceiling > map.sectors[s].floor && area[s] - kept[s] - sameHeights[s] > 0) order.add(s);
        }
        order.sort((p, q) -> (area[q] - kept[q] - sameHeights[q]) - (area[p] - kept[p] - sameHeights[p]));
        out.append("{\"note\":\"sectors by the area that ended up in a tile of other heights or a solid one, in tiles; 'look' is the middle of the lost part\",\"sectors\":[");
        for (int i = 0; i < Math.min(count, order.size()); i++) {
            int s = order.get(i), gone = area[s] - kept[s] - sameHeights[s];
            DoomMap.Sector d = map.sectors[s];
            if (i > 0) out.append(',');
            out.append("{\"sector\":").append(s).append(",\"areaTiles\":").append(f(area[s] / (double) (N * N))).append(",\"lostTiles\":").append(f(gone / (double) (N * N)))
                    .append(",\"ofThatSolid\":").append(f(solid[s] / (double) (N * N))).append(",\"tilesItGot\":").append(tiles[s])
                    .append(",\"floor\":").append(d.floor).append(",\"ceiling\":").append(d.ceiling).append(",\"floorFlat\":\"").append(d.floorFlat)
                    .append("\",\"look\":[").append(Math.round(lostX[s] / gone)).append(',').append(Math.round(lostY[s] / gone)).append("]}");
        }
        out.append("]}");
    }

    private static void sector(int s) {
        measure();
        DoomMap.Sector d = map.sectors[s];
        obj();
        raw("sector", s);
        sectorFields(d);
        raw("areaTiles", f(area[s] / (double) (N * N)));
        raw("tilesItGot", tiles[s]);
        raw("lostTiles", f((area[s] - kept[s] - sameHeights[s]) / (double) (N * N)));
        if (area[s] > 0) out.append("\"middle\":[").append(Math.round(sumX[s] / area[s])).append(',').append(Math.round(sumY[s] / area[s])).append("],");
        out.append("\"lines\":[");
        boolean first = true;
        for (int i = 0; i < map.lines.length; i++) {
            DoomMap.Line l = map.lines[i];
            boolean mine = l.front != DoomMap.NO_SIDE && map.sides[l.front].sector == s || l.back != DoomMap.NO_SIDE && map.sides[l.back].sector == s;
            if (!mine) continue;
            if (!first) out.append(',');
            first = false;
            line(i);
        }
        out.append("]}");
    }

    private static void at(double x, double y, double radius) {
        int s = sectorAt(x, y);
        obj();
        out.append("\"doom\":{\"x\":").append(f(x)).append(",\"y\":").append(f(y)).append(",\"sector\":").append(s);
        if (s >= 0) {
            out.append(',');
            sectorFields(map.sectors[s]);
            out.setLength(out.length() - 1);
        }
        out.append("},");
        int tx = (int) Math.floor(tileX(x)), ty = (int) Math.floor(tileY(y));
        out.append("\"delver\":{\"x\":").append(f(tileX(x))).append(",\"y\":").append(f(tileY(y))).append(",\"tile\":[").append(tx).append(',').append(ty).append(']');
        if (tx >= 0 && ty >= 0 && tx < r.width && ty < r.height) {
            int ts = r.tileSector[tx + ty * r.width];
            out.append(",\"tileSector\":").append(ts);
            Tile t = r.level.getTileOrNull(tx, ty);
            if (t == null || t.blockMotion) out.append(",\"solid\":true");
            else {
                out.append(",\"floor\":").append(f(t.floorHeight)).append(",\"ceiling\":").append(f(t.ceilHeight))
                        .append(",\"floorInDoomUnits\":").append(Math.round(doomHeight(t.floorHeight))).append(",\"ceilingInDoomUnits\":").append(Math.round(doomHeight(t.ceilHeight)));
                if (t.slopeNW != 0 || t.slopeNE != 0 || t.slopeSE != 0 || t.slopeSW != 0) out.append(",\"ramp\":true");
            }
            if (s >= 0) out.append(",\"doomFloorHere\":").append(f(delverHeight(map.sectors[s].floor))).append(",\"doomCeilingHere\":").append(f(delverHeight(map.sectors[s].ceiling)));
        }
        out.append("},\"linesNear\":[");
        boolean first = true;
        for (int i = 0; i < map.lines.length; i++) {
            DoomMap.Line l = map.lines[i];
            if (distance(x, y, map.vx[l.v1], map.vy[l.v1], map.vx[l.v2], map.vy[l.v2]) > radius) continue;
            if (!first) out.append(',');
            first = false;
            line(i);
        }
        out.append("]}");
    }

    private static double distance(double px, double py, double x1, double y1, double x2, double y2) {
        double dx = x2 - x1, dy = y2 - y1, len = dx * dx + dy * dy;
        double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - x1) * dx + (py - y1) * dy) / len));
        return Math.hypot(px - (x1 + t * dx), py - (y1 + t * dy));
    }

    // ---------------------------------------------------------------- JSON

    private static void line(int i) {
        DoomMap.Line l = map.lines[i];
        out.append("{\"line\":").append(i).append(",\"from\":[").append(map.vx[l.v1]).append(',').append(map.vy[l.v1]).append("],\"to\":[")
                .append(map.vx[l.v2]).append(',').append(map.vy[l.v2]).append("],\"flags\":").append(l.flags);
        if (l.special != 0) out.append(",\"special\":").append(l.special).append(",\"tag\":").append(l.tag);
        side("front", l.front);
        side("back", l.back);
        out.append('}');
    }

    private static void side(String name, int side) {
        if (side == DoomMap.NO_SIDE) return;
        DoomMap.Side s = map.sides[side];
        out.append(",\"").append(name).append("\":{\"sector\":").append(s.sector).append(",\"upper\":\"").append(s.upper).append("\",\"middle\":\"").append(s.middle)
                .append("\",\"lower\":\"").append(s.lower).append("\",\"offset\":[").append(s.xOffset).append(',').append(s.yOffset).append("]}");
    }

    private static void sectorFields(DoomMap.Sector d) {
        raw("floor", d.floor);
        raw("ceiling", d.ceiling);
        str("floorFlat", d.floorFlat);
        str("ceilingFlat", d.ceilingFlat);
        raw("light", d.light);
        raw("special", d.special);
        raw("tag", d.tag);
    }

    private static void obj() {
        out.append('{');
    }

    private static void str(String k, String v) {
        out.append('"').append(k).append("\":\"").append(v.replace("\\", "\\\\").replace("\"", "\\\"")).append("\",");
    }

    private static void raw(String k, Object v) {
        out.append('"').append(k).append("\":").append(v).append(',');
    }

    private static String f(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static String pct(long part, long whole) {
        return whole == 0 ? "0%" : String.format(Locale.ROOT, "%.1f%%", 100.0 * part / whole);
    }
}
