package doomdelver.wad2delver;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Minimal reader for the WAD container format: a header, then a directory of named lumps. */
public final class Wad {
    public static final class Lump {
        public final String name;
        public final int offset;
        public final int size;

        Lump(String name, int offset, int size) {
            this.name = name;
            this.offset = offset;
            this.size = size;
        }
    }

    public final String type; // "IWAD" or "PWAD"
    public final List<Lump> lumps;
    private final byte[] data;

    private Wad(String type, List<Lump> lumps, byte[] data) {
        this.type = type;
        this.lumps = Collections.unmodifiableList(lumps);
        this.data = data;
    }

    /** Reads just the 4-byte header type ("IWAD", "PWAD", or whatever else the file starts with). */
    public static String peekType(Path path) throws IOException {
        byte[] head = new byte[4];
        try (java.io.InputStream in = Files.newInputStream(path)) {
            int n = in.read(head);
            if (n < 4) throw new IOException("Not a WAD file (too small): " + path);
        }
        return new String(head, StandardCharsets.US_ASCII);
    }

    public static Wad read(Path path) throws IOException {
        byte[] data = Files.readAllBytes(path);
        if (data.length < 12) throw new IOException("Not a WAD file (too small): " + path);
        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        String type = new String(data, 0, 4, StandardCharsets.US_ASCII);
        if (!type.equals("IWAD") && !type.equals("PWAD")) throw new IOException("Not a WAD file (bad header '" + type + "'): " + path);
        int count = buf.getInt(4);
        int dirOffset = buf.getInt(8);
        if (count < 0 || dirOffset < 0 || (long) dirOffset + 16L * count > data.length) throw new IOException("Corrupt WAD directory: " + path);

        List<Lump> lumps = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int at = dirOffset + i * 16;
            int offset = buf.getInt(at);
            int size = buf.getInt(at + 4);
            if (size < 0 || offset < 0 || (long) offset + size > data.length) throw new IOException("Corrupt lump #" + i + " in " + path);
            lumps.add(new Lump(name(data, at + 8), offset, size));
        }
        return new Wad(type, lumps, data);
    }

    public boolean isIwad() {
        return type.equals("IWAD");
    }

    public int indexOf(String name, int from) {
        for (int i = from; i < lumps.size(); i++) {
            if (lumps.get(i).name.equalsIgnoreCase(name)) return i;
        }
        return -1;
    }

    public ByteBuffer lumpData(int index) {
        Lump l = lumps.get(index);
        return ByteBuffer.wrap(data, l.offset, l.size).slice().order(ByteOrder.LITTLE_ENDIAN);
    }

    /** Map marker lumps (E1M1, MAP01, or any name) directly followed by a THINGS or TEXTMAP lump. */
    public List<String> mapNames() {
        List<String> maps = new ArrayList<>();
        for (int i = 0; i + 1 < lumps.size(); i++) {
            String next = lumps.get(i + 1).name;
            if (next.equals("THINGS") || next.equals("TEXTMAP")) maps.add(lumps.get(i).name);
        }
        return maps;
    }

    /** Reads an 8-byte, NUL-padded lump or texture name. */
    static String name(byte[] data, int at) {
        int len = 0;
        while (len < 8 && data[at + len] != 0) len++;
        return new String(data, at, len, StandardCharsets.US_ASCII).toUpperCase();
    }

    static String name(ByteBuffer buf, int at) {
        byte[] raw = new byte[8];
        for (int i = 0; i < 8; i++) raw[i] = buf.get(at + i);
        return name(raw, 0);
    }
}
