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
import java.util.List;
import java.util.Map;

/**
 * Writes an original test map (PWAD, vanilla Doom format) that exercises the converter:
 * a hall with a free-standing pillar and a raised platform, a staircase corridor, an octagonal room
 * (45-degree walls), a closed door, and a narrow 48-unit corridor that is off the 64-unit grid.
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
    private final List<int[]> sectors = new ArrayList<>(); // floor, ceiling, light, special, tag

    public static void main(String[] args) throws IOException {
        Path out = java.nio.file.Paths.get(args.length > 0 ? args[0] : "testmap.wad");
        new TestMap().build().write(out);
        System.out.println("wrote " + out);
    }

    TestMap build() {
        // Hall: outer wall, a free-standing pillar (hole), and the outline of a raised platform.
        int hall = sector(0, 128, 160);
        loop(hall, 0, 0, 0, 512, 88, 512, 136, 512, 512, 512, 512, 320, 512, 256, 512, 0);
        loop(hall, 192, 320, 256, 320, 256, 384, 192, 384);       // pillar: counter-clockwise, hall on the right
        loop(hall, 320, 64, 448, 64, 448, 192, 320, 192);          // platform outline, seen from the hall

        int platform = sector(48, 128, 192);
        loop(platform, 320, 64, 320, 192, 448, 192, 448, 64);

        // Staircase corridor east of the hall: four 16-unit steps up to the octagon.
        int[] stepX = {512, 576, 640, 704, 768};
        for (int i = 0; i < 4; i++) {
            int step = sector(16 * (i + 1), 176, 160);
            loop(step, stepX[i], 256, stepX[i], 320, stepX[i + 1], 320, stepX[i + 1], 256);
        }

        // Octagon with 45-degree corners.
        int octagon = sector(64, 224, 176);
        loop(octagon, 768, 192, 768, 256, 768, 320, 768, 384, 896, 512, 1088, 512,
                1216, 384, 1216, 320, 1216, 256, 1216, 192, 1088, 64, 896, 64);

        // Room beyond a door on the octagon's east side.
        int roomC = sector(64, 192, 160);
        loop(roomC, 1280, 128, 1280, 256, 1280, 320, 1280, 448, 1536, 448, 1536, 128);

        // Narrow corridor north of the hall: 48 units wide, off the 64 grid.
        int corridor = sector(0, 96, 128);
        loop(corridor, 88, 512, 88, 768, 136, 768, 136, 512);

        int roomD = sector(0, 128, 160);
        loop(roomD, 0, 768, 0, 1024, 256, 1024, 256, 768, 136, 768, 88, 768);

        // The door sector goes last so its neighbours own the front sides; it is shut (floor == ceiling).
        int door = sector(64, 64, 160);
        loop(door, 1216, 256, 1216, 320, 1280, 320, 1280, 256);
        for (int[] l : lines) {
            if (l[6] >= 0 && sides.get(l[6])[0] == door) l[3] = 1; // DR door: opened from either side
        }
        return this;
    }

    private int sector(int floor, int ceiling, int light) {
        sectors.add(new int[] {floor, ceiling, light, 0, 0});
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

    /**
     * Writes MAP01 (the test map), MAP02 (an identical copy, to exercise multi-map conversion) and
     * MAP03 (a stub in the UDMF text format, which the converter should report as unsupported).
     */
    void write(Path out) throws IOException {
        List<String> mapNames = new ArrayList<>();
        List<byte[]> mapLumps = new ArrayList<>();
        mapLumps(mapNames, mapLumps);

        List<String> names = new ArrayList<>();
        List<byte[]> lumps = new ArrayList<>();
        for (String marker : new String[] {"MAP01", "MAP02"}) {
            names.add(marker);
            lumps.add(new byte[0]);
            names.addAll(mapNames);
            lumps.addAll(mapLumps);
        }
        names.add("MAP03");
        lumps.add(new byte[0]);
        names.add("TEXTMAP");
        lumps.add("namespace = \"doom\";\n".getBytes(StandardCharsets.US_ASCII));
        names.add("ENDMAP");
        lumps.add(new byte[0]);
        writeWad(out, names, lumps);
    }

    /** The lumps of one map (everything after its marker), in vanilla Doom order. */
    private void mapLumps(List<String> names, List<byte[]> lumps) {
        // x, y, angle, type, flags (1/2/4 = easy/medium/hard, 16 = multiplayer only).
        int[][] list = {
                {128, 256, 0, 1, 7},        // player 1 start
                {400, 420, 180, 3001, 7},   // imp in the hall
                {96, 96, 0, 2001, 7},       // shotgun
                {140, 96, 0, 2008, 7},      // shells
                {992, 288, 0, 2011, 7},     // stimpack in the octagon
                {1100, 300, 90, 3003, 4},   // baron: hard skill only
                {1000, 200, 0, 3004, 23},   // zombieman: multiplayer only
                {60, 460, 0, 2028, 7},      // floor lamp: decoration, not converted
                {200, 450, 0, 5, 7},        // blue key card: doors are open, not needed
        };
        ByteBuffer things = le(10 * list.length);
        for (int[] t : list) {
            for (int v : t) things.putShort((short) v);
        }
        names.add("THINGS");
        lumps.add(things.array());

        ByteBuffer lb = le(14 * lines.size());
        for (int[] l : lines) {
            lb.putShort((short) l[0]).putShort((short) l[1]).putShort((short) l[2]).putShort((short) l[3])
              .putShort((short) l[4]).putShort((short) l[5]).putShort((short) (l[6] < 0 ? 0xFFFF : l[6]));
        }
        names.add("LINEDEFS");
        lumps.add(lb.array());

        ByteBuffer sb = le(30 * sides.size());
        for (int i = 0; i < sides.size(); i++) {
            boolean twoSided = false;
            for (int[] l : lines) if ((l[5] == i || l[6] == i) && l[6] >= 0) twoSided = true;
            sb.putShort((short) 0).putShort((short) 0);
            sb.put(name8(twoSided ? "WALL" : "-")).put(name8(twoSided ? "WALL" : "-")).put(name8(twoSided ? "-" : "WALL"));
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
        for (int[] s : sectors) {
            secb.putShort((short) s[0]).putShort((short) s[1]).put(name8("FLOOR")).put(name8("CEILING"))
                .putShort((short) s[2]).putShort((short) s[3]).putShort((short) s[4]);
        }
        names.add("SECTORS");
        lumps.add(secb.array());

        for (String empty : new String[] {"REJECT", "BLOCKMAP"}) {
            names.add(empty);
            lumps.add(new byte[0]);
        }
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
        Files.createDirectories(out.toAbsolutePath().getParent());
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
