package doomdelver.wad2delver;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes an original test WAD that exercises the converter. Its map has a hall with a free-standing pillar
 * and a platform that a trigger line lowers, a staircase corridor, an octagonal room (45-degree walls), a
 * closed door, a room with a lift, a hurting nukage pool and an exit switch, a narrow 48-unit corridor off
 * the 64-unit grid, and an open-air room with a teleporter pad that sends the player to the octagon.
 *
 * South of the hall, behind a blue-key door, is an annex for the things a tile grid can't show: a column
 * thinner than a tile, a window (a sill too thin for a tile) onto a yard, two more windows in a thin wall
 * that runs along the tile grid (east of the open-air room), an alcove behind an impassable
 * barred line, and a door to the yard that only a switch opens. Off on its own is a sealed closet whose
 * two imps have a teleport line to the octagon. The middle of the octagon is a crusher, started by
 * walking in from the stairs and stopped by a switch on the octagon's south wall, and the annex has a
 * platform that goes up and down by itself.
 *
 * The same map is written in each map format the converter reads, and they should all convert alike:
 * MAP01 vanilla Doom, MAP02 a copy (multi-map conversion), MAP03 UDMF with ZDoom (Hexen-style) specials,
 * MAP04 the Hexen binary format, MAP05 UDMF with Doom specials. MAP03 and MAP04 also have a script line,
 * which has no Doom counterpart and should be reported.
 *
 * Sectors are given as clockwise loops (interior on the right). A loop edge that reverses an existing
 * edge becomes the back side of that line, which is how two-sided lines are formed.
 */
public final class TestMap {
    private final List<int[]> vertices = new ArrayList<>();
    private final Map<String, Integer> vertexIds = new HashMap<>();
    private final List<int[]> lines = new ArrayList<>(); // v1, v2, flags, special, tag, front, back
    private final Map<String, Integer> lineByEdge = new HashMap<>();
    private final List<int[]> sides = new ArrayList<>(); // sector
    private final List<int[]> sectors = new ArrayList<>(); // floor, ceiling, light, special (Doom), tag
    private final List<String[]> flats = new ArrayList<>(); // floor, ceiling
    /** Per line: the Hexen-style special {special, arg0..arg4, use (1) or cross (0), repeatable (1)}. */
    private final Map<Integer, int[]> hexen = new LinkedHashMap<>();
    /** Lines that only the Hexen-style formats get (a script). */
    private final Map<Integer, int[]> hexenOnly = new LinkedHashMap<>();
    private int liftSector;
    /** Sides that show a middle texture (bars) on a two-sided line. */
    private final java.util.Set<Integer> barSides = new java.util.HashSet<>();

    public static void main(String[] args) throws IOException {
        Path out = java.nio.file.Paths.get(args.length > 0 ? args[0] : "testmap.wad");
        new TestMap().build().write(out);
        System.out.println("wrote " + out);
    }

    TestMap build() {
        // Hall: outer wall, a free-standing pillar (hole), and the outline of a raised platform.
        int hall = sector(0, 128, 160, "FLOOR4_8", "CEIL3_5");
        loop(hall, 0, 0, 0, 512, 88, 512, 136, 512, 512, 512, 512, 320, 512, 256, 512, 0, 128, 0, 64, 0);
        loop(hall, 192, 320, 256, 320, 256, 384, 192, 384);       // pillar: counter-clockwise, hall on the right
        loop(hall, 320, 64, 448, 64, 448, 192, 320, 192);          // platform outline, seen from the hall

        int platform = sector(48, 128, 192, "FLAT14", "CEIL3_5");
        sectors.get(platform)[4] = 11;
        loop(platform, 320, 64, 320, 192, 448, 192, 448, 64);

        // Staircase corridor east of the hall: four 16-unit steps up to the octagon.
        int[] stepX = {512, 576, 640, 704, 768};
        for (int i = 0; i < 4; i++) {
            int step = sector(16 * (i + 1), 176, 160, "STEP1", "CEIL3_5");
            loop(step, stepX[i], 256, stepX[i], 320, stepX[i + 1], 320, stepX[i + 1], 256);
        }

        // Octagon with 45-degree corners: the teleporter's destination (tag 10, destination thing ID 5).
        int octagon = sector(64, 224, 176, "FLOOR7_1", "CEIL5_1");
        sectors.get(octagon)[4] = 10;
        loop(octagon, 768, 192, 768, 256, 768, 320, 768, 384, 896, 512, 1088, 512,
                1216, 384, 1216, 320, 1216, 256, 1216, 192, 1088, 64, 896, 64);
        loop(octagon, 896, 256, 1024, 256, 1024, 384, 896, 384);   // the crusher's outline, seen from the octagon
        int crusher = sector(64, 224, 176, "FLOOR7_1", "FLAT20");
        sectors.get(crusher)[4] = 13;
        loop(crusher, 896, 256, 896, 384, 1024, 384, 1024, 256);

        // Room beyond a door on the octagon's east side, with a lift (tag 7) and a nukage pool that hurts.
        int roomC = sector(64, 192, 160, "FLOOR0_1", "CEIL5_1");
        loop(roomC, 1280, 128, 1280, 256, 1280, 320, 1280, 448, 1536, 448, 1536, 128);
        loop(roomC, 1344, 320, 1408, 320, 1408, 384, 1344, 384);
        loop(roomC, 1440, 192, 1504, 192, 1504, 256, 1440, 256);
        liftSector = sector(128, 192, 160, "STEP2", "CEIL5_1");
        sectors.get(liftSector)[4] = 7;
        loop(liftSector, 1344, 320, 1344, 384, 1408, 384, 1408, 320);
        int pool = sector(48, 192, 160, "NUKAGE1", "CEIL5_1");
        sectors.get(pool)[3] = 7; // 5% damage
        loop(pool, 1440, 192, 1440, 256, 1504, 256, 1504, 192);

        // Narrow corridor north of the hall: 48 units wide, off the 64 grid.
        int corridor = sector(0, 96, 128, "FLAT5_4", "CEIL3_5");
        sectors.get(corridor)[3] = 5; // 10% damage on a floor that isn't a liquid
        loop(corridor, 88, 512, 88, 768, 136, 768, 136, 512);

        // Open-air room with a teleporter pad.
        int roomD = sector(0, 128, 160, "GRASS1", "F_SKY1");
        loop(roomD, 0, 768, 0, 1024, 256, 1024, 256, 960, 256, 896, 256, 832, 256, 768, 136, 768, 88, 768);
        loop(roomD, 160, 864, 224, 864, 224, 928, 160, 928);
        int pad = sector(0, 128, 200, "GATE1", "F_SKY1");
        loop(pad, 160, 864, 160, 928, 224, 928, 224, 864);

        // A sealed room east of the open-air room, behind a wall half a tile thick that runs along the tile
        // grid, so no tile has the wall across it. The wall has two windows (a sill and a lintel each) with
        // a pillar between them: the wall, the pillar and both windows must each keep their tiles.
        int roomE = sector(0, 128, 160, "FLOOR4_8", "CEIL3_5");
        loop(roomE, 288, 768, 288, 832, 288, 896, 288, 960, 288, 1024, 480, 1024, 480, 768);
        for (int y : new int[] {768, 896}) {
            int pane = sector(24, 112, 160, "FLAT20", "FLAT20");
            loop(pane, 256, y, 256, y + 64, 288, y + 64, 288, y);
        }

        // Annex south of the hall, behind a blue-key door.
        int annex = sector(0, 128, 160, "FLOOR4_8", "CEIL3_5");
        loop(annex, 0, -320, 0, -192, 0, -64, 64, -64, 128, -64, 384, -64, 384, -320, 320, -320, 256, -320, 120, -320, 96, -320);
        loop(annex, 200, -200, 224, -200, 224, -176, 200, -176);   // a 24-unit column (a hole), thinner than a tile
        loop(annex, 256, -256, 320, -256, 320, -192, 256, -192);   // a platform that never stops (tag 14)
        int perpetual = sector(48, 128, 160, "STEP2", "CEIL3_5");
        sectors.get(perpetual)[4] = 14;
        loop(perpetual, 256, -256, 256, -192, 320, -192, 320, -256);
        // An alcove behind bars: the line between it and the annex is impassable and has a middle texture.
        int alcove = sector(0, 128, 160, "FLAT14", "CEIL3_5");
        loop(alcove, 384, -320, 384, -64, 512, -64, 512, -320);
        int bars = line(384, -64, 384, -320);
        lines.get(bars)[2] |= 1;
        barSides.add(lines.get(bars)[5]);
        barSides.add(lines.get(bars)[6]);
        // A yard south of the annex, seen through a window and reached through a door only a switch opens.
        int yard = sector(0, 160, 192, "GRASS1", "F_SKY1");
        sectors.get(yard)[3] = 9; // a secret
        loop(yard, 0, -640, 0, -384, 96, -384, 120, -384, 256, -384, 320, -384, 384, -384, 384, -640);
        int sill = sector(40, 104, 160, "FLAT20", "FLAT20");       // 24 units wide: too thin to win a tile
        loop(sill, 96, -384, 96, -320, 120, -320, 120, -384);
        // A sealed closet, connected to nothing, with a teleport line to the octagon across its middle.
        int closetA = sector(0, 128, 128, "FLOOR7_1", "CEIL5_1");
        loop(closetA, 576, -256, 576, -128, 640, -128, 640, -256);
        int closetB = sector(0, 128, 128, "FLOOR7_1", "CEIL5_1");
        loop(closetB, 640, -256, 640, -128, 704, -128, 704, -256);

        // The door sectors go last so their neighbours own the front sides; they are shut (floor == ceiling).
        int door = sector(64, 64, 160, "FLAT20", "FLAT20");
        loop(door, 1216, 256, 1216, 320, 1280, 320, 1280, 256);
        int keyDoor = sector(0, 0, 160, "FLAT20", "FLAT20");
        loop(keyDoor, 64, -64, 64, 0, 128, 0, 128, -64);
        int switchDoor = sector(0, 0, 160, "FLAT20", "FLAT20");
        sectors.get(switchDoor)[4] = 12;
        loop(switchDoor, 256, -384, 256, -320, 320, -320, 320, -384);

        // Mechanisms, in Doom form (special, tag) and Hexen form.
        for (int i = 0; i < lines.size(); i++) {
            int[] l = lines.get(i);
            if (l[6] >= 0 && sides.get(l[6])[0] == door) mechanism(i, 1, 0, 12, 0, 16, 150, 0, 0, true, true);   // DR door
            if (l[6] >= 0 && sides.get(l[6])[0] == liftSector) mechanism(i, 88, 7, 62, 7, 32, 105, 0, 0, false, true); // WR lift
            if (l[6] >= 0 && sides.get(l[6])[0] == pad) mechanism(i, 97, 10, 70, 5, 0, 0, 0, 0, false, true);    // WR teleport
            if (l[6] >= 0 && sides.get(l[6])[0] == keyDoor) mechanism(i, 26, 0, 13, 0, 16, 150, 2, 0, true, true); // DR blue-key door
        }
        mechanism(line(0, -320, 0, -192), 103, 12, 11, 12, 16, 0, 0, 0, true, false);   // S1 switch: open the yard door
        mechanism(line(640, -128, 640, -256), 97, 10, 70, 5, 0, 0, 0, 0, false, true);  // the closet's way out
        mechanism(line(512, 320, 512, 256), 38, 11, 21, 11, 8, 0, 0, 0, false, false);  // W1 lower platform to lowest
        mechanism(line(1536, 448, 1536, 128), 11, 0, 243, 0, 0, 0, 0, 0, true, false);  // S1 exit switch
        mechanism(line(768, 256, 768, 320), 25, 13, 42, 13, 8, 10, 0, 0, false, false); // W1 start the crusher
        mechanism(line(1088, 64, 896, 64), 168, 13, 44, 13, 0, 0, 0, 0, true, false);   // S1 stop the crusher (Boom)
        mechanism(line(256, -256, 256, -192), 87, 14, 60, 14, 8, 105, 0, 0, false, true); // WR perpetual platform
        hexenOnly.put(line(0, 1024, 256, 1024), new int[] {80, 1, 0, 0, 0, 0, 1, 0});   // ACS_Execute: no Doom counterpart
        return this;
    }

    private void mechanism(int line, int doomSpecial, int tag, int special, int a0, int a1, int a2, int a3, int a4, boolean use, boolean repeat) {
        lines.get(line)[3] = doomSpecial;
        lines.get(line)[4] = tag;
        hexen.put(line, new int[] {special, a0, a1, a2, a3, a4, use ? 1 : 0, repeat ? 1 : 0});
    }

    private int sector(int floor, int ceiling, int light, String floorFlat, String ceilingFlat) {
        sectors.add(new int[] {floor, ceiling, light, 0, 0});
        flats.add(new String[] {floorFlat, ceilingFlat});
        return sectors.size() - 1;
    }

    private void loop(int sector, int... xy) {
        int count = xy.length / 2;
        for (int i = 0; i < count; i++) {
            int a = vertex(xy[2 * i], xy[2 * i + 1]);
            int b = vertex(xy[2 * ((i + 1) % count)], xy[2 * ((i + 1) % count) + 1]);
            Integer reverse = lineByEdge.get(b + ">" + a);
            if (reverse != null) {
                int[] l = lines.get(reverse);
                if (l[6] >= 0) throw new IllegalStateException("edge already two-sided");
                l[6] = side(sector);
                l[2] = 4; // two-sided
            } else {
                if (lineByEdge.containsKey(a + ">" + b)) throw new IllegalStateException("duplicate edge");
                lines.add(new int[] {a, b, 1, 0, 0, side(sector), -1}); // impassable until a back side appears
                lineByEdge.put(a + ">" + b, lines.size() - 1);
            }
        }
    }

    /** The line between two points, in either direction. */
    private int line(int x1, int y1, int x2, int y2) {
        Integer a = vertexIds.get(x1 + "," + y1), b = vertexIds.get(x2 + "," + y2);
        Integer l = a == null || b == null ? null : lineByEdge.get(a + ">" + b);
        if (l == null && a != null && b != null) l = lineByEdge.get(b + ">" + a);
        if (l == null) throw new IllegalStateException("no line " + x1 + "," + y1 + " - " + x2 + "," + y2);
        return l;
    }

    private int vertex(int x, int y) {
        return vertexIds.computeIfAbsent(x + "," + y, k -> {
            vertices.add(new int[] {x, y});
            return vertices.size() - 1;
        });
    }

    private int side(int sector) {
        sides.add(new int[] {sector});
        return sides.size() - 1;
    }

    // x, y, angle, type, flags (1/2/4 = easy/medium/hard, 16 = multiplayer only), thing ID.
    private static final int[][] THINGS = {
            {128, 256, 0, 1, 7, 0},        // player 1 start
            {400, 420, 180, 3001, 7, 0},   // imp in the hall
            {96, 96, 0, 2001, 7, 0},       // shotgun
            {140, 96, 0, 2008, 7, 0},      // shells
            {992, 288, 0, 2011, 7, 0},     // stimpack in the octagon
            {1100, 300, 90, 3003, 4, 0},   // baron: hard skill only
            {1000, 200, 0, 3004, 23, 0},   // zombieman: multiplayer only
            {60, 460, 0, 2028, 7, 0},      // floor lamp: a set piece
            {200, 450, 0, 5, 7, 0},        // blue key card, for the annex door
            {160, -128, 0, 2014, 7, 0},    // health bonus in the annex
            {320, 320, 0, 63, 7, 0},       // a hanging body in the hall: hangs from the ceiling
            {448, -192, 0, 2049, 7, 0},    // box of shells behind the bars
            {608, -192, 0, 3001, 7, 0},    // two imps shut in the closet
            {672, -192, 180, 3001, 7, 0},
            {992, 420, 90, 14, 7, 5},      // teleport destination (thing ID 5) in the octagon
            {300, 300, 0, 9001, 7, 0},     // ZDoom map spot: editor-only, places nothing
    };

    /** MAP01-MAP05: the map in each format (see the class comment). */
    void write(Path out) throws IOException {
        List<String> names = new ArrayList<>();
        List<byte[]> lumps = new ArrayList<>();
        for (String marker : new String[] {"MAP01", "MAP02"}) {
            names.add(marker);
            lumps.add(new byte[0]);
            doomLumps(names, lumps);
        }
        names.add("MAP03");
        lumps.add(new byte[0]);
        names.add("TEXTMAP");
        lumps.add(udmf(true).getBytes(StandardCharsets.UTF_8));
        names.add("ENDMAP");
        lumps.add(new byte[0]);
        names.add("MAP04");
        lumps.add(new byte[0]);
        hexenLumps(names, lumps);
        names.add("MAP05");
        lumps.add(new byte[0]);
        names.add("TEXTMAP");
        lumps.add(udmf(false).getBytes(StandardCharsets.UTF_8));
        names.add("ENDMAP");
        lumps.add(new byte[0]);
        writeWad(out, names, lumps);
    }

    private boolean twoSided(int side) {
        for (int[] l : lines) if ((l[5] == side || l[6] == side) && l[6] >= 0) return true;
        return false;
    }

    private String[] sideTextures(int side) {
        if (barSides.contains(side)) return new String[] {"BROWN1", "BROWN1", "MIDBARS3"};
        return twoSided(side) ? new String[] {"BROWN1", "BROWN1", "-"} : new String[] {"-", "-", "STARTAN3"};
    }

    /** The lumps of one map (everything after its marker), in vanilla Doom order. */
    private void doomLumps(List<String> names, List<byte[]> lumps) {
        ByteBuffer things = le(10 * THINGS.length);
        for (int[] t : THINGS) things.putShort((short) t[0]).putShort((short) t[1]).putShort((short) t[2]).putShort((short) t[3]).putShort((short) t[4]);
        names.add("THINGS");
        lumps.add(things.array());

        ByteBuffer lb = le(14 * lines.size());
        for (int[] l : lines) {
            lb.putShort((short) l[0]).putShort((short) l[1]).putShort((short) l[2]).putShort((short) l[3])
              .putShort((short) l[4]).putShort((short) l[5]).putShort((short) (l[6] < 0 ? 0xFFFF : l[6]));
        }
        names.add("LINEDEFS");
        lumps.add(lb.array());
        sharedLumps(names, lumps, false);
    }

    /** The Hexen binary format: things with IDs, lines with parameterised specials, and a BEHAVIOR lump. */
    private void hexenLumps(List<String> names, List<byte[]> lumps) {
        ByteBuffer things = le(20 * THINGS.length);
        for (int[] t : THINGS) {
            int flags = t[4] & 0xF;
            if ((t[4] & 16) == 0) flags |= 0x100; // single player
            flags |= 0x200 | 0x400;                // co-op, deathmatch
            things.putShort((short) t[5]).putShort((short) t[0]).putShort((short) t[1]).putShort((short) 0)
                  .putShort((short) t[2]).putShort((short) t[3]).putShort((short) flags).put((byte) 0).put(new byte[5]);
        }
        names.add("THINGS");
        lumps.add(things.array());

        ByteBuffer lb = le(16 * lines.size());
        for (int i = 0; i < lines.size(); i++) {
            int[] l = lines.get(i);
            int[] h = hexenSpecial(i, true);
            int flags = l[2];
            if (h != null) flags |= (h[6] == 1 ? 1 : 0) << 10 | (h[7] == 1 ? 0x200 : 0);
            lb.putShort((short) l[0]).putShort((short) l[1]).putShort((short) flags).put((byte) (h == null ? 0 : h[0]));
            for (int k = 1; k <= 5; k++) lb.put((byte) (h == null ? 0 : h[k]));
            lb.putShort((short) l[5]).putShort((short) (l[6] < 0 ? 0xFFFF : l[6]));
        }
        names.add("LINEDEFS");
        lumps.add(lb.array());
        sharedLumps(names, lumps, true);
        names.add("BEHAVIOR");
        lumps.add(le(12).put("ACS".getBytes(StandardCharsets.US_ASCII)).put((byte) 0).putInt(8).putInt(0).array());
    }

    /** The Hexen-style special of a line; in the Hexen binary format the lift uses tag 0 (the sector behind). */
    private int[] hexenSpecial(int line, boolean binary) {
        int[] h = hexen.containsKey(line) ? hexen.get(line).clone() : hexenOnly.containsKey(line) ? hexenOnly.get(line).clone() : null;
        if (h != null && binary && h[0] == 62) h[1] = 0;
        return h;
    }

    private void sharedLumps(List<String> names, List<byte[]> lumps, boolean hexenFormat) {
        ByteBuffer sb = le(30 * sides.size());
        for (int i = 0; i < sides.size(); i++) {
            String[] tex = sideTextures(i);
            sb.putShort((short) 0).putShort((short) 0).put(name8(tex[0])).put(name8(tex[1])).put(name8(tex[2]));
            sb.putShort((short) sides.get(i)[0]);
        }
        names.add("SIDEDEFS");
        lumps.add(sb.array());

        ByteBuffer vb = le(4 * vertices.size());
        for (int[] v : vertices) vb.putShort((short) v[0]).putShort((short) v[1]);
        names.add("VERTEXES");
        lumps.add(vb.array());

        for (String empty : new String[] {"SEGS", "SSECTORS", "NODES"}) {
            names.add(empty);
            lumps.add(new byte[0]);
        }

        ByteBuffer secb = le(26 * sectors.size());
        for (int i = 0; i < sectors.size(); i++) {
            int[] s = sectors.get(i);
            int special = hexenFormat && s[3] != 0 ? s[3] + 64 : s[3]; // ZDoom's Doom-compatible sector types
            int tag = hexenFormat && i == liftSector ? 0 : s[4];       // the Hexen lift finds its sector as the one behind
            secb.putShort((short) s[0]).putShort((short) s[1]).put(name8(flats.get(i)[0])).put(name8(flats.get(i)[1]))
                .putShort((short) s[2]).putShort((short) special).putShort((short) tag);
        }
        names.add("SECTORS");
        lumps.add(secb.array());

        for (String empty : new String[] {"REJECT", "BLOCKMAP"}) {
            names.add(empty);
            lumps.add(new byte[0]);
        }
    }

    /** The map as a UDMF TEXTMAP, with ZDoom (Hexen-style) specials or Doom ones. */
    private String udmf(boolean zdoom) {
        StringBuilder b = new StringBuilder("// Doom Delver test map\nnamespace = \"" + (zdoom ? "zdoom" : "doom") + "\";\n\n");
        for (int[] t : THINGS) {
            b.append("thing\n{\n  x = ").append(t[0]).append(".0;\n  y = ").append(t[1]).append(".0;\n  angle = ").append(t[2])
             .append(";\n  type = ").append(t[3]).append(";\n");
            if (t[5] != 0) b.append("  id = ").append(t[5]).append(";\n");
            if ((t[4] & 1) != 0) b.append("  skill1 = true;\n  skill2 = true;\n");
            if ((t[4] & 2) != 0) b.append("  skill3 = true;\n");
            if ((t[4] & 4) != 0) b.append("  skill4 = true;\n  skill5 = true;\n");
            if ((t[4] & 16) == 0) b.append("  single = true;\n");
            b.append("  coop = true;\n  dm = true;\n}\n\n");
        }
        for (int[] v : vertices) b.append("vertex { x = ").append(v[0]).append(".000; y = ").append(v[1]).append(".000; }\n");
        b.append('\n');
        for (int i = 0; i < lines.size(); i++) {
            int[] l = lines.get(i);
            b.append("linedef /* ").append(i).append(" */\n{\n  v1 = ").append(l[0]).append(";\n  v2 = ").append(l[1])
             .append(";\n  sidefront = ").append(l[5]).append(";\n");
            if (l[6] >= 0) b.append("  sideback = ").append(l[6]).append(";\n  twosided = true;\n");
            if (l[6] < 0 || (l[2] & 1) != 0) b.append("  blocking = true;\n");
            if (zdoom) {
                int[] h = hexenSpecial(i, false);
                if (h != null) {
                    b.append("  special = ").append(h[0]).append(";\n");
                    for (int k = 1; k <= 5; k++) if (h[k] != 0) b.append("  arg").append(k - 1).append(" = ").append(h[k]).append(";\n");
                    b.append(h[6] == 1 ? "  playeruse = true;\n" : "  playercross = true;\n");
                    if (h[7] == 1) b.append("  repeatspecial = true;\n");
                }
            } else if (l[3] != 0) {
                b.append("  special = ").append(l[3]).append(";\n");
                if (l[4] != 0) b.append("  arg0 = ").append(l[4]).append(";\n");
            }
            b.append("}\n\n");
        }
        for (int i = 0; i < sides.size(); i++) {
            String[] tex = sideTextures(i);
            b.append("sidedef { sector = ").append(sides.get(i)[0]).append(";");
            if (!tex[0].equals("-")) b.append(" texturetop = \"").append(tex[0]).append("\";");
            if (!tex[1].equals("-")) b.append(" texturebottom = \"").append(tex[1]).append("\";");
            if (!tex[2].equals("-")) b.append(" texturemiddle = \"").append(tex[2]).append("\";");
            b.append(" }\n");
        }
        b.append('\n');
        for (int i = 0; i < sectors.size(); i++) {
            int[] s = sectors.get(i);
            b.append("sector\n{\n  heightfloor = ").append(s[0]).append(";\n  heightceiling = ").append(s[1])
             .append(";\n  texturefloor = \"").append(flats.get(i)[0]).append("\";\n  textureceiling = \"").append(flats.get(i)[1])
             .append("\";\n  lightlevel = ").append(s[2]).append(";\n");
            if (s[3] != 0) b.append("  special = ").append(zdoom ? s[3] + 64 : s[3]).append(";\n");
            if (s[4] != 0) b.append("  id = ").append(s[4]).append(";\n");
            b.append("}\n\n");
        }
        return b.toString();
    }

    private static void writeWad(Path out, List<String> names, List<byte[]> lumps) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        int[] offsets = new int[lumps.size()];
        for (int i = 0; i < lumps.size(); i++) {
            offsets[i] = 12 + body.size();
            body.write(lumps.get(i));
        }
        ByteBuffer header = le(12);
        header.put("PWAD".getBytes(StandardCharsets.US_ASCII)).putInt(lumps.size()).putInt(12 + body.size());
        ByteBuffer dir = le(16 * lumps.size());
        for (int i = 0; i < lumps.size(); i++) dir.putInt(offsets[i]).putInt(lumps.get(i).length).put(name8(names.get(i)));

        ByteArrayOutputStream file = new ByteArrayOutputStream();
        file.write(header.array());
        file.write(body.toByteArray());
        file.write(dir.array());
        Path parent = out.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.write(out, file.toByteArray());
    }

    private static ByteBuffer le(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static byte[] name8(String s) {
        byte[] b = new byte[8];
        byte[] src = s.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(src, 0, b, 0, Math.min(8, src.length));
        return b;
    }
}
