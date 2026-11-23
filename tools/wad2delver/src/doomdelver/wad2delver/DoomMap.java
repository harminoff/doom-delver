package doomdelver.wad2delver;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * One map: VERTEXES, LINEDEFS, SIDEDEFS, SECTORS, THINGS. Read from the original (vanilla) Doom binary
 * format, the Hexen binary format, or UDMF (TEXTMAP).
 *
 * The rest of the converter works in Doom terms, so the other formats are translated on reading (see
 * {@link Udmf} and {@link HexenSpecials}): parameterised Hexen-style line specials become the Doom special
 * that does the same, with its tag; Hexen and ZDoom sector types become Doom ones; thing flags become Doom
 * thing flags.
 */
public final class DoomMap {
    /** No sidedef on that side of a line. */
    public static final int NO_SIDE = -1;

    public static final class Line {
        public int v1, v2, flags, special, tag, front = NO_SIDE, back = NO_SIDE;
        /** Height for floor moves that go by a set amount, or the step of built stairs (translated specials only). */
        public int amount;
        /** The original special, for reports, when it was translated from a Hexen-style one. */
        public String label;
    }

    public static final class Side {
        public int xOffset, yOffset, sector;
        public String upper = "-", lower = "-", middle = "-";
    }

    public static final class Sector {
        public int floor, ceiling, light = 160, special, tag;
        public String floorFlat = "", ceilingFlat = "";
    }

    public static final class Thing {
        /** Thing ID (Hexen format and UDMF), 0 if none. */
        public int x, y, angle, type, flags, tid;
    }

    public final String name;
    public final int[] vx, vy;
    public final Line[] lines;
    public final Side[] sides;
    public final Sector[] sectors;
    public final Thing[] things;

    /** "Doom", "Hexen" or "UDMF (namespace)". */
    public String format = "Doom";
    /** Teleport destinations found by thing ID: the tag given to the translated teleport lines -> the thing. */
    public final Map<Integer, Thing> teleportDests = new HashMap<>();
    /** Parameterised specials with no Doom counterpart here: "number Name" -> lines. */
    public final TreeMap<String, Integer> untranslated = new TreeMap<>();
    /** Things left out because the map is for another game (Heretic, Hexen, Strife). */
    public int thingsForOtherGames;

    DoomMap(String name, int[] vx, int[] vy, Line[] lines, Side[] sides, Sector[] sectors, Thing[] things) {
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
        if (textmap >= 0) {
            ByteBuffer b = wad.lumpData(textmap);
            byte[] text = new byte[b.capacity()];
            for (int i = 0; i < text.length; i++) text[i] = b.get(i);
            return Udmf.read(mapName.toUpperCase(), new String(text, StandardCharsets.UTF_8));
        }
        boolean hexen = lumpAfter(wad, marker, "BEHAVIOR") >= 0;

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
            s.special = sb.getShort(at + 22) & 0xFFFF;
            s.tag = sb.getShort(at + 24) & 0xFFFF;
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

        // Doom: v1 v2 flags special tag front back (14 bytes).
        // Hexen: v1 v2 flags special(byte) args[5] front back (16 bytes).
        int lineSize = hexen ? 16 : 14;
        ByteBuffer lb = wad.lumpData(require(wad, marker, "LINEDEFS"));
        Line[] lines = new Line[lb.capacity() / lineSize];
        int[][] hexenArgs = hexen ? new int[lines.length][] : null;
        for (int i = 0; i < lines.length; i++) {
            int at = i * lineSize;
            Line l = new Line();
            l.v1 = lb.getShort(at) & 0xFFFF;
            l.v2 = lb.getShort(at + 2) & 0xFFFF;
            l.flags = lb.getShort(at + 4) & 0xFFFF;
            int front, back;
            if (hexen) {
                int[] a = new int[6];
                a[0] = lb.get(at + 6) & 0xFF; // the special
                for (int k = 0; k < 5; k++) a[k + 1] = lb.get(at + 7 + k) & 0xFF;
                hexenArgs[i] = a;
                front = lb.getShort(at + 12) & 0xFFFF;
                back = lb.getShort(at + 14) & 0xFFFF;
            } else {
                l.special = lb.getShort(at + 6) & 0xFFFF;
                l.tag = lb.getShort(at + 8) & 0xFFFF;
                front = lb.getShort(at + 10) & 0xFFFF;
                back = lb.getShort(at + 12) & 0xFFFF;
            }
            if (l.v1 >= vcount || l.v2 >= vcount) throw new IOException("Linedef " + i + " points at a missing vertex");
            l.front = front == 0xFFFF || front >= sides.length ? NO_SIDE : front;
            l.back = back == 0xFFFF || back >= sides.length ? NO_SIDE : back;
            lines[i] = l;
        }

        // Doom: x y angle type flags (10 bytes). Hexen: tid x y z angle type flags special args[5] (20 bytes).
        int thingSize = hexen ? 20 : 10;
        ByteBuffer tb = wad.lumpData(require(wad, marker, "THINGS"));
        Thing[] things = new Thing[tb.capacity() / thingSize];
        for (int i = 0; i < things.length; i++) {
            int at = i * thingSize;
            Thing t = new Thing();
            if (hexen) {
                t.tid = tb.getShort(at) & 0xFFFF;
                t.x = tb.getShort(at + 2);
                t.y = tb.getShort(at + 4);
                t.angle = tb.getShort(at + 8);
                t.type = tb.getShort(at + 10) & 0xFFFF;
                t.flags = HexenSpecials.doomThingFlags(tb.getShort(at + 12) & 0xFFFF);
            } else {
                t.x = tb.getShort(at);
                t.y = tb.getShort(at + 2);
                t.angle = tb.getShort(at + 4);
                t.type = tb.getShort(at + 6) & 0xFFFF;
                t.flags = tb.getShort(at + 8) & 0xFFFF;
            }
            things[i] = t;
        }

        DoomMap map = new DoomMap(mapName.toUpperCase(), vx, vy, lines, sides, sectors, things);
        if (hexen) {
            map.format = "Hexen";
            for (Sector s : sectors) s.special = HexenSpecials.doomSectorSpecial(s.special);
            HexenSpecials hs = new HexenSpecials(map);
            for (int i = 0; i < lines.length; i++) {
                int[] a = hexenArgs[i];
                // Activation: 0 player crosses, 1 uses, 2 monster crosses, 3 shot, 4 pushed, 5 projectile crosses.
                int spac = (lines[i].flags >> 10) & 7;
                hs.translate(i, a[0], new int[] {a[1], a[2], a[3], a[4], a[5]}, spac == 1, spac != 2 && spac != 5);
            }
        }
        return map;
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
