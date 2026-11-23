package doomdelver.wad2delver;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Adds converted levels to a mod's data/dungeons.dat (the ordered list of levels the game plays).
 * The file is edited as a JSON tree, so existing entries and any hand-written fields are kept as they are.
 */
public final class DungeonList {
    private final File file;
    private final JsonValue root;

    public DungeonList(File file) throws IOException {
        this.file = file;
        if (file.exists()) {
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            JsonValue parsed = new JsonReader().parse(text);
            if (parsed == null || !parsed.isArray()) throw new IOException(file + " is not a JSON array of levels");
            root = parsed;
        } else {
            root = new JsonValue(JsonValue.ValueType.array);
        }
    }

    /** The parts of one dungeons.dat entry the map selector needs. */
    public static final class Entry {
        public String levelName, levelFileName, theme;
        public float fogStart, fogEnd, fogR, fogG, fogB;
    }

    public java.util.List<Entry> entries() {
        java.util.List<Entry> list = new java.util.ArrayList<>();
        for (JsonValue e = root.child; e != null; e = e.next) {
            Entry x = new Entry();
            x.levelFileName = e.getString("levelFileName", null);
            if (x.levelFileName == null || e.getBoolean("generated", false)) continue;
            x.levelName = e.getString("levelName", x.levelFileName);
            x.theme = e.getString("theme", "DUNGEON");
            x.fogStart = e.getFloat("fogStart", 4f);
            x.fogEnd = e.getFloat("fogEnd", 30f);
            JsonValue c = e.get("fogColor");
            if (c != null) {
                x.fogR = c.getFloat("r", 0f);
                x.fogG = c.getFloat("g", 0f);
                x.fogB = c.getFloat("b", 0f);
            }
            list.add(x);
        }
        return list;
    }

    /** Makes the given level the first entry (the level a new game starts in), adding it if needed. */
    public void ensureFirst(String levelName, String levelFileName) {
        JsonValue found = null;
        for (JsonValue e = root.child; e != null; e = e.next) {
            if (levelFileName.equalsIgnoreCase(e.getString("levelFileName", ""))) { found = e; break; }
        }
        if (found == null) {
            found = new JsonReader().parse("{"
                    + "\"class\":\"com.interrupt.dungeoneer.game.Level\","
                    + "\"dungeonLevel\":0,"
                    + "\"levelName\":" + quote(levelName) + ","
                    + "\"theme\":\"DUNGEON\","
                    + "\"generated\":false,"
                    + "\"levelFileName\":" + quote(levelFileName) + ","
                    + "\"fogStart\":6,\"fogEnd\":40,"
                    + "\"fogColor\":{\"r\":0,\"g\":0,\"b\":0},"
                    + "\"viewDistance\":40.0,"
                    + "\"spawnMonsters\":false"
                    + "}");
        } else if (found == root.child) {
            return;
        } else {
            // Unlink it from its current position.
            if (found.prev != null) found.prev.next = found.next;
            if (found.next != null) found.next.prev = found.prev;
        }
        found.parent = root;
        found.prev = null;
        found.next = root.child;
        if (root.child != null) root.child.prev = found;
        root.child = found;
    }

    public boolean contains(String levelFileName) {
        for (JsonValue e = root.child; e != null; e = e.next) {
            if (levelFileName.equalsIgnoreCase(e.getString("levelFileName", ""))) return true;
        }
        return false;
    }

    /** Appends a hand-built (non-generated) level unless one with the same file is already listed. */
    public boolean addIfMissing(String levelName, String levelFileName) {
        if (contains(levelFileName)) return false;
        int dungeonLevel = size() + 1;
        String entry = "{"
                + "\"class\":\"com.interrupt.dungeoneer.game.Level\","
                + "\"dungeonLevel\":" + dungeonLevel + ","
                + "\"levelName\":" + quote(levelName) + ","
                + "\"theme\":\"DUNGEON\","
                + "\"generated\":false,"
                + "\"levelFileName\":" + quote(levelFileName) + ","
                + "\"fogStart\":4,\"fogEnd\":30,"
                + "\"fogColor\":{\"r\":0,\"g\":0,\"b\":0},"
                + "\"viewDistance\":30.0,"
                + "\"spawnMonsters\":false"
                + "}";
        root.addChild(new JsonReader().parse(entry));
        return true;
    }

    /** Counts entries by walking the children; JsonValue.addChild in this libGDX version doesn't update size. */
    public int size() {
        int n = 0;
        for (JsonValue e = root.child; e != null; e = e.next) n++;
        return n;
    }

    public void save() throws IOException {
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null) parent.mkdirs();
        String text = root.prettyPrint(JsonWriter.OutputType.json, 0) + System.lineSeparator();
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
