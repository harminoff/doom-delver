package doomdelver.wad2delver;

import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.editor.EditorMarker;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.generator.GenInfo;
import com.interrupt.dungeoneer.tiles.Tile;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;

/**
 * The pictures in the map selector's gallery (see {@link HubBuilder}): one framed painting per map, showing
 * the map from above. Walking into a painting enters its map, and leaving the map puts the player back in
 * front of it.
 *
 * A painting is the game's own mesh {@value #MESH}. Its canvas shows the right three quarters of its texture
 * and its frame the left quarter, so each map gets a texture of its own: {@link #writePicture}.
 *
 * Doom Delver's own maps are hung by the hub. A player's maps are hung by their My Maps mod: the hub only
 * places a prefab at each of its {@link HubBuilder#MY_MAPS_SLOTS} spots, and the mod's entities.dat defines the
 * prefab for each slot it has filled ({@link #slotGroupJson}), so an empty slot is bare wall.
 */
final class Gallery {
    static final String MESH = "meshes/painting_1.obj";
    /** The mesh is 0.84 tiles wide and 1.03 tall; this makes it 1.2 by 1.45. */
    static final float SCALE = 1.4f;
    /** Floor and ceiling of the hall, and how far above the floor a painting's lower edge hangs. */
    static final float FLOOR = -0.5f, CEIL = 2.0f, HANG = 0.8f;
    /** A painting's back stands this far out from its wall. */
    private static final float OUT = 0.01f;
    /** The box in front of a painting that enters its map: half its depth, and half its width. */
    private static final float ENTER_DEPTH = 0.07f, ENTER_WIDTH = 0.5f;
    /** Where the player stands after coming back from a map: this far from the painting's wall. */
    static final float BACK = 1.5f;

    private static final int PICTURE = 128, FRAME = PICTURE / 4;

    /** The marker in front of a map's painting, where its return portals bring the player back. */
    static String frameMarker(String levelFile) {
        String name = new File(levelFile).getName().replaceFirst("\\.[A-Za-z]+$", "");
        return "frame-" + name.toLowerCase(Locale.ROOT);
    }

    /** The texture of a map's painting, relative to its mod folder. */
    static String pictureFile(String levelFile) {
        String name = new File(levelFile).getName().replaceFirst("\\.[A-Za-z]+$", "");
        return "textures/gallery-" + name.toLowerCase(Locale.ROOT) + ".png";
    }

    /** The prefab a My Maps mod defines for slot n. */
    static String slotEntity(int n) {
        return String.format("Frame %02d", n);
    }

    /** Odd slots hang on the north wall (and face south), even ones on the south wall. */
    static boolean slotOnNorthWall(int n) {
        return n % 2 == 1;
    }

    /** Entity height (the game's z) for something this far above the hall's floor. */
    static float z(float aboveFloor) {
        return FLOOR + aboveFloor + 0.5f;
    }

    /** A map name on one or two lines, for the sign under its painting. */
    static String label(String name) {
        String s = name.trim().toUpperCase(Locale.ROOT);
        if (s.length() <= 14 || s.indexOf(' ') < 0) return s;
        int best = -1;
        for (int i = s.indexOf(' '); i >= 0; i = s.indexOf(' ', i + 1)) {
            if (best < 0 || Math.abs(i - s.length() / 2) < Math.abs(best - s.length() / 2)) best = i;
        }
        return s.substring(0, best) + "\\n" + s.substring(best + 1);
    }

    /**
     * Makes every way back to the map selector in this level arrive in front of the level's own painting.
     * Exits that lead on to a next map are left alone. Returns whether anything changed.
     */
    static boolean pointReturnsAt(Level level, String marker) {
        boolean changed = false;
        for (Array<Entity> list : Arrays.asList(level.entities, level.non_collidable_entities, level.static_entities)) {
            if (list == null) continue;
            for (Entity e : list) {
                if (!(e instanceof TriggeredWarp)) continue;
                TriggeredWarp w = (TriggeredWarp) e;
                boolean toSelector = w.toWarpMarkerId == null || w.toWarpMarkerId.equals(HubBuilder.ARRIVAL_MARKER)
                        || w.toWarpMarkerId.startsWith("frame-");
                if (w.isExit && toSelector && !marker.equals(w.toWarpMarkerId)) {
                    w.toWarpMarkerId = marker;
                    changed = true;
                }
            }
        }
        return changed;
    }

    /**
     * Writes a map's painting: a wooden frame strip on the left quarter (the mesh's frame takes its colours
     * from there) and the level seen from above on the rest, north at the top. Floors are shaded by height,
     * the start is green and the ways out are orange.
     */
    static void writePicture(Level level, File out) throws IOException {
        BufferedImage img = new BufferedImage(PICTURE, PICTURE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        int[] wood = {0x3a2414, 0x6b4423, 0x9a6a34, 0xc08a48, 0x9a6a34, 0x6b4423, 0x4a2e18, 0x3a2414};
        for (int i = 0; i < wood.length; i++) {
            g.setColor(new java.awt.Color(wood[i]));
            g.fillRect(i * FRAME / wood.length, 0, FRAME / wood.length, PICTURE);
        }
        int cw = PICTURE - FRAME, ch = PICTURE;
        g.setColor(new java.awt.Color(0x14141a));
        g.fillRect(FRAME, 0, cw, ch);

        int minX = level.width, minY = level.height, maxX = -1, maxY = -1;
        float low = Float.MAX_VALUE, high = -Float.MAX_VALUE;
        for (int y = 0; y < level.height; y++) {
            for (int x = 0; x < level.width; x++) {
                Tile t = level.tiles[x + y * level.width];
                if (t == null || t.renderSolid || t.blockMotion) continue;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                low = Math.min(low, t.floorHeight);
                high = Math.max(high, t.floorHeight);
            }
        }
        if (maxX >= 0) {
            int margin = 5;
            double s = Math.min((cw - 2.0 * margin) / (maxX - minX + 1), (ch - 2.0 * margin) / (maxY - minY + 1));
            double ox = FRAME + (cw - s * (maxX - minX + 1)) / 2 - s * minX, oy = (ch - s * (maxY - minY + 1)) / 2 - s * minY;
            for (int y = minY; y <= maxY; y++) {
                for (int x = minX; x <= maxX; x++) {
                    Tile t = level.tiles[x + y * level.width];
                    if (t == null || t.renderSolid || t.blockMotion) continue;
                    float k = high > low ? (t.floorHeight - low) / (high - low) : 0.5f;
                    g.setColor(java.awt.Color.getHSBColor(0.58f - 0.48f * k, 0.45f, 0.55f + 0.35f * k));
                    int x0 = (int) Math.floor(ox + s * x), y0 = (int) Math.floor(oy + s * y);
                    g.fillRect(x0, y0, Math.max(1, (int) Math.floor(ox + s * (x + 1)) - x0), Math.max(1, (int) Math.floor(oy + s * (y + 1)) - y0));
                }
            }
            int dot = Math.max(3, (int) Math.round(s * 1.2));
            for (Entity e : level.entities) {
                // every way out but the "BACK TO MAP SELECT" portal beside the start
                if (e instanceof TriggeredWarp && !"BACK TO".equals(((TriggeredWarp) e).useVerb)) {
                    g.setColor(new java.awt.Color(0xff9a2e));
                    g.fillRect((int) (ox + s * e.x) - dot / 2, (int) (oy + s * e.y) - dot / 2, dot, dot);
                }
            }
            if (level.editorMarkers != null) {
                for (EditorMarker m : level.editorMarkers) {
                    if (m.type != GenInfo.Markers.playerStart) continue;
                    g.setColor(new java.awt.Color(0x58e05c));
                    g.fillRect((int) (ox + s * (m.x + 0.5)) - dot / 2, (int) (oy + s * (m.y + 0.5)) - dot / 2, dot, dot);
                }
            }
        }
        g.dispose();
        out.getAbsoluteFile().getParentFile().mkdirs();
        javax.imageio.ImageIO.write(img, "png", out);
    }

    // ---------------------------------------------------------------- one painting, as the hub places it

    /** What hangs at one spot: the painting, its name, the way in and a light. */
    static void hang(Level hub, float x, float wallY, boolean northWall, String texture, String name, TriggeredWarp enter) {
        int s = northWall ? 1 : -1;
        com.interrupt.dungeoneer.entities.Model painting = new com.interrupt.dungeoneer.entities.Model(MESH, texture);
        painting.x = x;
        painting.y = wallY + s * OUT;
        painting.z = z(HANG);
        painting.rotation.set(0f, 0f, northWall ? 0f : 180f);
        painting.scale = SCALE;
        painting.isSolid = false;
        painting.isDynamic = false;
        painting.collision.set(0.4f, 0.02f, 1f);
        hub.entities.add(painting);

        hub.entities.add(HubBuilder.sign(label(name), x, wallY + s * 0.04f, z(NAME_UP), northWall ? 0 : 180,
                com.badlogic.gdx.graphics.Color.WHITE, NAME_SCALE));

        enter.x = x;
        enter.y = wallY + s * ENTER_DEPTH;
        enter.z = z(0f);
        enter.collision.set(ENTER_WIDTH, ENTER_DEPTH, 1.6f);
        enter.triggerType = com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED;
        enter.isSolid = false;
        enter.triggerResets = true;
        enter.triggerResetTime = 60;
        hub.entities.add(enter);
    }

    private static final float NAME_UP = 0.45f, NAME_SCALE = 0.5f;

    /**
     * The same for a My Maps slot, as the group its mod defines: positions are relative to the hub's
     * placeholder, which stands on the wall at the painting's middle, at floor height.
     */
    static String slotGroupJson(int n, String name, String levelFile, String texture) {
        return slotGroupJson(n, name, levelFile, texture, null);
    }

    /**
     * @param storyFile for a slot imported at all three skills: the story (in the mod's data folder) that asks
     *                  which, in the game's dialogue window. Walking into the picture opens it, and each choice
     *                  fires that skill's hidden warp in the hub. Null for a slot with one level, which is
     *                  entered directly.
     */
    static String slotGroupJson(int n, String name, String levelFile, String texture, String storyFile) {
        boolean north = slotOnNorthWall(n);
        int s = north ? 1 : -1;
        String rot = "\"rotation\":{\"x\":0,\"y\":0,\"z\":" + (north ? 0 : 180) + "}";
        String painting = "{\"class\":\"com.interrupt.dungeoneer.entities.Model\",\"meshFile\":" + MenuStory.str(MESH)
                + ",\"textureFile\":" + MenuStory.str(texture) + ",\"y\":" + f(s * OUT) + ",\"z\":" + f(HANG) + "," + rot
                + ",\"scale\":" + f(SCALE) + ",\"isSolid\":false,\"isDynamic\":false,\"collision\":{\"x\":0.4,\"y\":0.02,\"z\":1}}";
        String sign = "{\"class\":\"com.interrupt.dungeoneer.entities.Text\",\"text\":" + MenuStory.str(label(name))
                + ",\"y\":" + f(s * 0.04f) + ",\"z\":" + f(NAME_UP) + "," + rot
                + ",\"textColor\":{\"r\":1,\"g\":1,\"b\":1,\"a\":1},\"scale\":" + f(NAME_SCALE) + ",\"fullbrite\":true}";
        String enter = "{\"class\":\"com.interrupt.dungeoneer.entities.triggers.TriggeredWarp\",\"triggerType\":\"PLAYER_TOUCHED\""
                + ",\"y\":" + f(s * ENTER_DEPTH) + ",\"z\":0,\"isSolid\":false,\"triggerResets\":true,\"triggerResetTime\":60"
                + ",\"collision\":{\"x\":" + f(ENTER_WIDTH) + ",\"y\":" + f(ENTER_DEPTH) + ",\"z\":1.6}"
                + ",\"levelToLoad\":" + MenuStory.str(levelFile) + ",\"levelName\":" + MenuStory.str(name.toUpperCase(Locale.ROOT))
                + ",\"levelTheme\":\"DUNGEON\",\"fogStart\":4,\"fogEnd\":30,\"fogColor\":{\"r\":0,\"g\":0,\"b\":0,\"a\":1},\"spawnMonsters\":false}";
        if (storyFile != null) {
            // Three seconds before it can open again, so closing it leaves time to step away.
            enter = "{\"class\":\"com.interrupt.dungeoneer.entities.triggers.TriggeredDialogue\",\"messageFile\":" + MenuStory.str(storyFile)
                    + ",\"triggerType\":\"PLAYER_TOUCHED\",\"pausesGame\":true"
                    + ",\"y\":" + f(s * ENTER_DEPTH) + ",\"z\":0,\"isSolid\":false,\"triggerResets\":true,\"triggerResetTime\":180"
                    + ",\"collision\":{\"x\":" + f(ENTER_WIDTH) + ",\"y\":" + f(ENTER_DEPTH) + ",\"z\":1.6}}";
        }
        return "{\"class\":\"com.interrupt.dungeoneer.entities.Group\",\"entities\":[\n        " + painting + ",\n        " + sign
                + ",\n        " + enter + "\n      ]}";
    }

    private static String f(float v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    private Gallery() {}
}
