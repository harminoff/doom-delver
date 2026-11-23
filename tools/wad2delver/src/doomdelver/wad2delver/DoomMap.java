package doomdelver.wad2delver;

import java.io.IOException;
import java.nio.ByteBuffer;

/** One map in the original (vanilla) Doom binary format: VERTEXES, LINEDEFS, SIDEDEFS, SECTORS, THINGS. */
public final class DoomMap {
    public static final int NO_SIDE = 0xFFFF;

    public static final class Line {
        public int v1, v2, flags, special, tag, front, back;
    }

    public static final class Side {
        public int xOffset, yOffset, sector;
        public String upper, lower, middle;
    }

    public static final class Sector {
        public int floor, ceiling, light, special, tag;
        public String floorFlat, ceilingFlat;
    }

    public static final class Thing {
        public int x, y, angle, type, flags;
    }

    public final String name;
    public final int[] vx, vy;
    public final Line[] lines;
    public final Side[] sides;
    public final Sector[] sectors;
    public final Thing[] things;

    private DoomMap(String name, int[] vx, int[] vy, Line[] lines, Side[] sides, Sector[] sectors, Thing[] things) {
        this.name = name;
        this.vx = vx;
        this.vy = vy;
        this.lines = lines;
        this.sides = sides;
        this.sectors = sectors;
        this.things = things;
    }

    public static DoomMap read(Wad wad, String mapName) throws IOException {
        int marker = wad.indexOf(mapName, 0);
        if (marker < 0) throw new IOException("Map " + mapName + " not found. Maps in this WAD: " + wad.mapNames());

        int textmap = lumpAfter(wad, marker, "TEXTMAP");
        if (textmap >= 0) throw new IOException(mapName + " uses the UDMF text format, which this prototype does not read yet.");
        if (lumpAfter(wad, marker, "BEHAVIOR") >= 0) throw new IOException(mapName + " uses the Hexen map format, which this prototype does not read yet.");

        ByteBuffer vb = wad.lumpData(require(wad, marker, "VERTEXES"));
        int vcount = vb.capacity() / 4;
        int[] vx = new int[vcount], vy = new int[vcount];
        for (int i = 0; i < vcount; i++) {
            vx[i] = vb.getShort(i * 4);
            vy[i] = vb.getShort(i * 4 + 2);
        }

        ByteBuffer sb = wad.lumpData(require(wad, marker, "SECTORS"));
        Sector[] sectors = new Sector[sb.capacity() / 26];
        for (int i = 0; i < sectors.length; i++) {
            int at = i * 26;
            Sector s = new Sector();
            s.floor = sb.getShort(at);
            s.ceiling = sb.getShort(at + 2);
            s.floorFlat = Wad.name(sb, at + 4);
            s.ceilingFlat = Wad.name(sb, at + 12);
            s.light = sb.getShort(at + 20);
            s.special = sb.getShort(at + 22);
            s.tag = sb.getShort(at + 24);
            sectors[i] = s;
        }

        ByteBuffer db = wad.lumpData(require(wad, marker, "SIDEDEFS"));
        Side[] sides = new Side[db.capacity() / 30];
        for (int i = 0; i < sides.length; i++) {
            int at = i * 30;
            Side s = new Side();
            s.xOffset = db.getShort(at);
            s.yOffset = db.getShort(at + 2);
            s.upper = Wad.name(db, at + 4);
            s.lower = Wad.name(db, at + 12);
            s.middle = Wad.name(db, at + 20);
            s.sector = db.getShort(at + 28) & 0xFFFF;
            if (s.sector >= sectors.length) throw new IOException("Sidedef " + i + " points at missing sector " + s.sector);
            sides[i] = s;
        }

        ByteBuffer lb = wad.lumpData(require(wad, marker, "LINEDEFS"));
        Line[] lines = new Line[lb.capacity() / 14];
        for (int i = 0; i < lines.length; i++) {
            int at = i * 14;
            Line l = new Line();
            l.v1 = lb.getShort(at) & 0xFFFF;
            l.v2 = lb.getShort(at + 2) & 0xFFFF;
            l.flags = lb.getShort(at + 4) & 0xFFFF;
            l.special = lb.getShort(at + 6) & 0xFFFF;
            l.tag = lb.getShort(at + 8) & 0xFFFF;
            l.front = lb.getShort(at + 10) & 0xFFFF;
            l.back = lb.getShort(at + 12) & 0xFFFF;
            if (l.v1 >= vcount || l.v2 >= vcount) throw new IOException("Linedef " + i + " points at a missing vertex");
            if (l.front != NO_SIDE && l.front >= sides.length) l.front = NO_SIDE;
            if (l.back != NO_SIDE && l.back >= sides.length) l.back = NO_SIDE;
            lines[i] = l;
        }

        ByteBuffer tb = wad.lumpData(require(wad, marker, "THINGS"));
        Thing[] things = new Thing[tb.capacity() / 10];
        for (int i = 0; i < things.length; i++) {
            int at = i * 10;
            Thing t = new Thing();
            t.x = tb.getShort(at);
            t.y = tb.getShort(at + 2);
            t.angle = tb.getShort(at + 4);
            t.type = tb.getShort(at + 6) & 0xFFFF;
            t.flags = tb.getShort(at + 8) & 0xFFFF;
            things[i] = t;
        }

        return new DoomMap(mapName.toUpperCase(), vx, vy, lines, sides, sectors, things);
    }

    /** Sector on the given side of a line, or -1 if that side has no sidedef. */
    public int sectorOf(int sideIndex) {
        return sideIndex == NO_SIDE ? -1 : sides[sideIndex].sector;
    }

    private static final java.util.Set<String> MAP_LUMPS = new java.util.HashSet<>(java.util.Arrays.asList(
            "THINGS", "LINEDEFS", "SIDEDEFS", "VERTEXES", "SEGS", "SSECTORS", "NODES", "SECTORS", "REJECT",
            "BLOCKMAP", "BEHAVIOR", "SCRIPTS", "TEXTMAP", "ZNODES", "DIALOGUE", "ENDMAP"));

    private static int lumpAfter(Wad wad, int marker, String name) {
        // A map's lumps sit directly after its marker; stop at the first lump that isn't a map lump.
        for (int i = marker + 1; i < wad.lumps.size(); i++) {
            String n = wad.lumps.get(i).name;
            if (!MAP_LUMPS.contains(n)) break;
            if (n.equals(name)) return i;
            if (n.equals("ENDMAP")) break;
        }
        return -1;
    }

    private static int require(Wad wad, int marker, String name) throws IOException {
        int i = lumpAfter(wad, marker, name);
        if (i < 0) throw new IOException("Map lump " + name + " is missing");
        return i;
    }
}
