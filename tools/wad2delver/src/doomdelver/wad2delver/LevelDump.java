package doomdelver.wad2delver;

import com.badlogic.gdx.files.FileHandle;
import com.interrupt.dungeoneer.editor.EditorMarker;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.serializers.KryoSerializer;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.utils.JsonUtil;

import java.io.File;
import java.util.Map;
import java.util.TreeMap;

/** Loads a Delver level (.bin, or .dat/.json) with the game's own code and prints a summary. */
public final class LevelDump {
    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("usage: LevelDump <level.bin|level.dat|level.json> [--tile-json]");
            System.exit(2);
        }
        Level level = load(new File(args[0]));
        boolean tileJson = args.length > 1 && args[1].equals("--tile-json");
        System.out.print(summarize(level, tileJson));
        if (args.length > 2 && args[1].equals("--png")) {
            try {
                writePng(level, new File(args[2]));
                System.out.println("wrote " + args[2]);
            } catch (java.io.IOException ex) {
                System.err.println("could not write " + args[2] + ": " + ex.getMessage());
            }
        }
    }

    /** Top-down render of a saved level: tiles by floor height, warps magenta, signs white, lights yellow, start red. */
    /**
     * Things the game's loader accepts but the game then crashes on when it starts the level, which reading
     * a level back can't show. Returns what is wrong, or null.
     */
    static String startProblem(Level level) {
        for (com.badlogic.gdx.utils.Array<Entity> list : java.util.Arrays.asList(level.entities, level.non_collidable_entities, level.static_entities)) {
            if (list == null) continue;
            for (Entity e : list) {
                if (e instanceof com.interrupt.dungeoneer.entities.Model && ((com.interrupt.dungeoneer.entities.Model) e).meshFile == null) {
                    return "a " + e.getClass().getSimpleName() + " at " + e.x + ", " + e.y + " has no mesh file";
                }
            }
        }
        return null;
    }

    static void writePng(Level level, File out) throws java.io.IOException {
        int s = Math.max(6, Math.min(40, 900 / Math.max(level.width, level.height)));
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(level.width * s, level.height * s, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setColor(new java.awt.Color(24, 24, 28));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        for (int y = 0; y < level.height; y++) {
            for (int x = 0; x < level.width; x++) {
                Tile t = level.tiles[x + y * level.width];
                if (t == null || t.renderSolid) continue;
                float k = Math.max(0f, Math.min(1f, (t.floorHeight + 0.5f) / 2f));
                g.setColor(java.awt.Color.getHSBColor(0.62f - 0.5f * k, 0.5f, 0.6f + 0.25f * (t.ceilHeight - t.floorHeight > 1.5f ? 1 : 0)));
                g.fillRect(x * s, y * s, s, s);
            }
        }
        for (Entity e : level.entities) {
            int px = (int) (e.x * s), py = (int) (e.y * s);
            if (e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredWarp) {
                g.setColor(((com.interrupt.dungeoneer.entities.triggers.TriggeredWarp) e).isExit ? java.awt.Color.ORANGE : java.awt.Color.MAGENTA);
                g.fillRect(px - s / 3, py - s / 3, 2 * s / 3, 2 * s / 3);
            } else if (e instanceof com.interrupt.dungeoneer.entities.Text) {
                g.setColor(java.awt.Color.WHITE);
                g.fillRect(px - 2, py - 2, 5, 5);
                g.drawString(((com.interrupt.dungeoneer.entities.Text) e).text.replace("\\n", " "), px + 4, py + 4);
            } else if (e instanceof com.interrupt.dungeoneer.entities.Light) {
                g.setColor(java.awt.Color.YELLOW);
                g.drawOval(px - 3, py - 3, 6, 6);
            }
        }
        if (level.editorMarkers != null) {
            for (EditorMarker m : level.editorMarkers) {
                g.setColor(java.awt.Color.RED);
                g.fillOval(m.x * s + s / 4, m.y * s + s / 4, s / 2, s / 2);
            }
        }
        g.dispose();
        javax.imageio.ImageIO.write(img, "png", out);
    }

    public static Level load(File file) {
        Offline.init();
        FileHandle fh = new FileHandle(file);
        String name = file.getName().toLowerCase();
        if (name.endsWith(".dat") || name.endsWith(".json")) {
            return JsonUtil.fromJson(Level.class, fh);
        }
        return KryoSerializer.loadLevel(fh);
    }

    public static String summarize(Level level, boolean tileJson) {
        StringBuilder out = new StringBuilder();
        out.append("size: ").append(level.width).append(" x ").append(level.height).append('\n');

        int open = 0;
        float minFloor = Float.MAX_VALUE, maxFloor = -Float.MAX_VALUE, minCeil = Float.MAX_VALUE, maxCeil = -Float.MAX_VALUE;
        Map<String, Integer> spaceTypes = new TreeMap<>();
        Map<String, Integer> textures = new TreeMap<>();
        Tile firstOpen = null;
        for (Tile t : level.tiles) {
            if (t == null) continue;
            spaceTypes.merge(String.valueOf(t.tileSpaceType), 1, Integer::sum);
            if (t.blockMotion || t.renderSolid) continue;
            open++;
            if (firstOpen == null) firstOpen = t;
            minFloor = Math.min(minFloor, t.floorHeight);
            maxFloor = Math.max(maxFloor, t.floorHeight);
            minCeil = Math.min(minCeil, t.ceilHeight);
            maxCeil = Math.max(maxCeil, t.ceilHeight);
            textures.merge("wall " + t.wallTex + "@" + t.wallTexAtlas + " floor " + t.floorTex + "@" + t.floorTexAtlas
                    + " ceil " + t.ceilTex + "@" + t.ceilTexAtlas, 1, Integer::sum);
        }
        out.append("open tiles: ").append(open).append('\n');
        if (open > 0) {
            out.append(String.format("floor %.2f..%.2f  ceil %.2f..%.2f%n", minFloor, maxFloor, minCeil, maxCeil));
        }
        out.append("tileSpaceType: ").append(spaceTypes).append('\n');
        out.append("texture combos (top 8):\n");
        textures.entrySet().stream()
                .sorted((a, b) -> b.getValue() - a.getValue())
                .limit(8)
                .forEach(e -> out.append("  ").append(e.getValue()).append("  ").append(e.getKey()).append('\n'));

        if (level.editorMarkers != null) {
            Map<String, Integer> markers = new TreeMap<>();
            for (EditorMarker m : level.editorMarkers) markers.merge(String.valueOf(m.type), 1, Integer::sum);
            out.append("markers: ").append(markers).append('\n');
            for (EditorMarker m : level.editorMarkers) {
                if (String.valueOf(m.type).equals("playerStart")) {
                    out.append("  playerStart at ").append(m.x).append(',').append(m.y).append(" rot ").append(m.rot).append('\n');
                }
            }
        }
        if (level.entities != null) {
            Map<String, Integer> classes = new TreeMap<>();
            for (Entity e : level.entities) classes.merge(e.getClass().getSimpleName(), 1, Integer::sum);
            out.append("entities: ").append(classes).append('\n');
        }
        if (tileJson && firstOpen != null) {
            out.append("first open tile as JSON:\n").append(JsonUtil.toJson(firstOpen)).append('\n');
        }
        return out.toString();
    }

    private LevelDump() {}
}
