package doomdelver.wad2delver;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * Doom's own floor, ceiling and wall textures for imported maps, from a WAD the player owns. None ships
 * with the mod.
 *
 * The game gathers the texture sets of every mod (data/walltextures.dat: a picture cut into equal cells,
 * each named by set and number on a tile). So the importer draws the textures a map uses into sets of its
 * own in the My Maps mod, and the converted tiles name those:
 * <ul>
 *   <li>a flat is one 64 by 64 cell, a tile's floor or ceiling;</li>
 *   <li>a wall texture is cut into cells 64 by 128, a tile's width and two tiles high (a set's
 *       {@code rowScale}), one for each part of it a wall face shows: the part Doom's offsets bring to that
 *       face (see {@link #wallAt}). Shorter textures are repeated to fill the cell.</li>
 * </ul>
 * A tile names its texture with a byte, so a set holds {@value #CELLS} cells and there are as many sets as
 * needed. {@value #LIST} lists every cell in order; a cell keeps its place for good, since levels already
 * converted name it by number.
 *
 * A texture is looked up in the map's own WAD first (a WAD may carry its own TEXTURE1, patches and
 * flats), then in the Doom game's WAD.
 */
final class Art {
    static final int CELLS = 128, COLUMNS = 8, SIZE = 64, BIG = 128, HUGE = 256;
    static final String LIST = "data/doomdelver-art.txt";

    private final File dir;
    private final Wad[] wads;                       // the map's own first
    private final int[] palette = new int[256];
    private boolean hasPalette;
    /**
     * Every cell, in order: "F name crc", "W name crc pPHASE uUNITS" (older ones "W name crc strip"), "S lump crc" for a small sprite, or
     * "B owner lump crc" for a big one ({@value #BIG} pixels a side: a decoration, or a frame of a monster),
     * "H owner lump crc" for a huge one ({@value #HUGE} a side: a frame of a monster too big for a big cell,
     * the cyberdemon's or the spider mastermind's), "A DECOR lump crc" for one that hangs ({@value #BIG} a
     * side, the picture at the top of its cell).
     */
    private final List<String> cells = new ArrayList<>();
    private final Map<String, Integer> cellAt = new HashMap<>();
    /** Pictures of cells added in this run, by place in {@link #cells}. */
    private final Map<Integer, int[]> added = new HashMap<>();
    private final Map<String, Textures.Tex> flats = new HashMap<>();
    /** Wall cells cut where a face needs them ({@link #wallAt}), and each texture composed once with its checksum. */
    private final Map<String, Textures.Tex> aligned = new HashMap<>();
    private final Map<String, int[]> composed = new HashMap<>();
    private final Map<String, Long> composedCrc = new HashMap<>();
    private final Map<String, Textures.Tex> sprites = new HashMap<>();
    private final Map<String, TextureDef> defs = new HashMap<>();

    /** One wall texture as TEXTURE1 describes it: patches drawn onto a canvas. */
    private static final class TextureDef {
        int width, height;
        Wad wad;
        String[] patch;
        int[] x, y;
    }

    private Art(File dir, Wad[] wads) {
        this.dir = dir;
        this.wads = wads;
    }

    /** The textures of a My Maps mod, to be added to from these WADs (the game's may be null). */
    static Art open(File myMapsDir, Wad mapWad, Wad gameWad) throws IOException {
        Art art = new Art(myMapsDir, gameWad == null || gameWad == mapWad ? new Wad[] {mapWad} : new Wad[] {mapWad, gameWad});
        File list = new File(myMapsDir, LIST);
        if (list.exists()) {
            for (String line : Files.readAllLines(list.toPath(), StandardCharsets.UTF_8)) {
                if (line.trim().isEmpty()) continue;
                art.cellAt.put(line, art.cells.size());
                art.cells.add(line);
            }
        }
        for (Wad wad : art.wads) {
            int at = last(wad, "PLAYPAL");
            if (at >= 0 && wad.lumps.get(at).size >= 768 && !art.hasPalette) {
                ByteBuffer b = wad.lumpData(at);
                for (int i = 0; i < 256; i++) {
                    art.palette[i] = 0xff000000 | ((b.get(i * 3) & 0xff) << 16) | ((b.get(i * 3 + 1) & 0xff) << 8) | (b.get(i * 3 + 2) & 0xff);
                }
                art.hasPalette = true;
            }
        }
        // Texture definitions: the game's first, so the map's own replace them.
        for (int w = art.wads.length - 1; w >= 0; w--) art.readDefs(art.wads[w]);
        return art;
    }

    /** True if these WADs have Doom's colours and so can give any texture at all. */
    boolean usable() {
        return hasPalette;
    }

    private static int last(Wad wad, String name) {
        int at = -1;
        for (int i = 0; i < wad.lumps.size(); i++) if (wad.lumps.get(i).name.equals(name)) at = i;
        return at;
    }

    private void readDefs(Wad wad) {
        int pn = last(wad, "PNAMES");
        if (pn < 0) return;
        ByteBuffer p = wad.lumpData(pn);
        int count = p.getInt(0);
        String[] names = new String[Math.max(0, count)];
        for (int i = 0; i < names.length && 4 + i * 8 + 8 <= p.limit(); i++) names[i] = Wad.name(p, 4 + i * 8);
        for (String lump : new String[] {"TEXTURE1", "TEXTURE2"}) {
            int at = last(wad, lump);
            if (at < 0) continue;
            ByteBuffer b = wad.lumpData(at);
            int n = b.getInt(0);
            for (int i = 0; i < n && 4 + i * 4 + 4 <= b.limit(); i++) {
                int o = b.getInt(4 + i * 4);
                if (o < 0 || o + 22 > b.limit()) continue;
                TextureDef d = new TextureDef();
                d.wad = wad;
                d.width = b.getShort(o + 12) & 0xffff;
                d.height = b.getShort(o + 14) & 0xffff;
                int patches = b.getShort(o + 20) & 0xffff;
                if (d.width == 0 || d.height == 0 || d.width > 4096 || d.height > 1024 || o + 22 + patches * 10 > b.limit()) continue;
                d.patch = new String[patches];
                d.x = new int[patches];
                d.y = new int[patches];
                for (int k = 0; k < patches; k++) {
                    int q = o + 22 + k * 10;
                    d.x[k] = b.getShort(q);
                    d.y[k] = b.getShort(q + 2);
                    int index = b.getShort(q + 4) & 0xffff;
                    d.patch[k] = index < names.length ? names[index] : null;
                }
                defs.put(Wad.name(b, o), d);
            }
        }
    }

    /** How tall a wall texture is in Doom units, or 0 if these WADs don't have it. */
    int height(String texture) {
        TextureDef d = texture == null ? null : defs.get(texture.toUpperCase(Locale.ROOT));
        return d == null ? 0 : d.height;
    }

    // ---------------------------------------------------------------- what the converter asks for

    /** The cell of a flat, or null if these WADs don't have it. */
    Textures.Tex flat(String name) {
        if (name == null || !hasPalette) return null;
        String key = name.toUpperCase(Locale.ROOT);
        if (flats.containsKey(key)) return flats.get(key);
        int[] px = flatPixels(key);
        Textures.Tex tex = px == null ? null : cell("F " + key + " " + crc(px), px, 'F', key);
        flats.put(key, tex);
        return tex;
    }

    private final Map<String, Textures.Tex> liquids = new HashMap<>();

    /**
     * The cell of a liquid's flat, or null if these WADs don't have it. In Delver a tile is a liquid by its
     * texture (what a tile does is kept per cell of a set: see {@link #tilesJson}), so a liquid's flat has cells
     * of its own, apart from the same flat's plain cell and one for each kind of liquid it is used as:
     * "F name~KIND crc", and straight after it "F name~KIND~EDGE crc", the foam where it laps at a wall.
     *
     * @param kind one of {@link #LIQUIDS}' names: what the tile does (hurts or not, and how it sounds)
     */
    Textures.Tex liquid(String name, String kind) {
        if (name == null || !hasPalette || !LIQUIDS.containsKey(kind)) return null;
        String key = name.toUpperCase(Locale.ROOT) + "~" + kind;
        if (liquids.containsKey(key)) return liquids.get(key);
        int[] px = flatPixels(name.toUpperCase(Locale.ROOT));
        Textures.Tex tex = null;
        if (px != null) {
            long crc = crc(px);
            String line = "F " + key + " " + crc;
            if (!cellAt.containsKey(line)) {
                // The game looks the edge up by its number in the tile's own set, so the two share a set.
                int flatCells = 0;
                for (String c : cells) if (c.charAt(0) == 'F') flatCells++;
                if (flatCells % CELLS == CELLS - 1) cell("F ~PAD" + flatCells + " 0", new int[SIZE * SIZE], 'F', "");
            }
            tex = cell(line, px, 'F', key);
            cell("F " + key + "~EDGE " + crc, edgePixels(px), 'F', key);
        }
        liquids.put(key, tex);
        return tex;
    }

    /** The strip of foam along the bottom of an otherwise clear cell, in a liquid's own colours. */
    private static int[] edgePixels(int[] flat) {
        long r = 0, g = 0, b = 0;
        for (int p : flat) {
            r += p >> 16 & 0xff;
            g += p >> 8 & 0xff;
            b += p & 0xff;
        }
        int[] mean = {(int) (r / flat.length), (int) (g / flat.length), (int) (b / flat.length)};
        int[] px = new int[SIZE * SIZE];
        for (int x = 0; x < SIZE; x++) {
            int top = SIZE - 11 + (int) Math.round(1.6 * Math.sin(x * Math.PI / 8) + 0.9 * Math.sin(x * Math.PI / 16 + 1));
            for (int y = top; y < SIZE; y++) {
                float white = y - top < 2 ? 0.6f : y - top < 4 ? 0.3f : -1;
                px[y * SIZE + x] = white < 0 ? flat[y * SIZE + x] : 0xff000000
                        | Math.round(mean[0] + (255 - mean[0]) * white) << 16
                        | Math.round(mean[1] + (255 - mean[1]) * white) << 8
                        | Math.round(mean[2] + (255 - mean[2]) * white);
            }
        }
        return px;
    }

    private static final String WET_STEPS = "\"walkSound\": \"footsteps/feet_water_01.mp3,footsteps/feet_water_02.mp3,footsteps/feet_water_03.mp3,footsteps/feet_water_04.mp3\"";

    /**
     * What each kind of liquid does, as data/tiles.dat says it: the game's own water and lava (data/tiles.dat in
     * delver.jar, "t1" 3 and 24) and Doom Delver's slime and blood (the mod's data/tiles.dat), all but the
     * numbers of their flowing and edge cells.
     */
    static final Map<String, String> LIQUIDS = new java.util.LinkedHashMap<>();
    static {
        LIQUIDS.put("WATER", "\"isWater\": true, \"mapColor\": {\"r\": 0, \"g\": 0.5, \"b\": 1}, \"particleTex\": 28, " + WET_STEPS
                + ", \"ambientSound\": \"ambient/env_waterfall.mp3\", \"ambientSoundVolume\": 0.05, \"flowingSoundVolume\": 0.6, \"ambientSoundRadius\": 8");
        LIQUIDS.put("LAVA", "\"isWater\": true, \"lightColor\": {\"r\": 0.6941, \"g\": 0.1686, \"b\": 0.1372}, \"mapColor\": {\"r\": 1, \"g\": 0, \"b\": 0}, "
                + "\"hurts\": 1, \"damageType\": \"FIRE\", \"particleTex\": 24, \"particleFullbrite\": true, \"particleColor\": {\"r\": 1, \"g\": 0.2, \"b\": 0}, "
                + "\"ambientSound\": \"ambient/env_lava.mp3\", \"ambientSoundRadius\": 9");
        String slime = "\"particleTex\": 28, \"particleColor\": {\"r\": 0.55, \"g\": 1, \"b\": 0.3}, \"mapColor\": {\"r\": 0.3, \"g\": 0.8, \"b\": 0.15}, "
                + WET_STEPS + ", \"flowingSoundVolume\": 0.6, \"lightColor\": {\"r\": 0.12, \"g\": 0.32, \"b\": 0.06}";
        String blood = "\"particleTex\": 28, \"particleColor\": {\"r\": 0.7, \"g\": 0.06, \"b\": 0.05}, \"mapColor\": {\"r\": 0.6, \"g\": 0.05, \"b\": 0.05}, "
                + WET_STEPS + ", \"flowingSoundVolume\": 0.6";
        LIQUIDS.put("SLIME", "\"isWater\": true, " + slime);
        LIQUIDS.put("SLIMEHURTS", "\"isWater\": true, \"hurts\": 1, \"damageType\": \"PHYSICAL\", " + slime);
        LIQUIDS.put("BLOOD", "\"isWater\": true, " + blood);
        LIQUIDS.put("BLOODHURTS", "\"isWater\": true, \"hurts\": 1, \"damageType\": \"PHYSICAL\", " + blood);
    }

    /**
     * data/tiles.dat for a My Maps mod: what its liquid cells do, or null if it has none. A liquid falls with
     * its own picture, and its edge is the cell after it.
     */
    static String tilesJson(File myMapsDir) throws IOException {
        File list = new File(myMapsDir, LIST);
        if (!list.exists()) return null;
        Map<String, StringBuilder> sets = new java.util.TreeMap<>();
        int nth = 0;
        for (String line : Files.readAllLines(list.toPath(), StandardCharsets.UTF_8)) {
            if (!line.startsWith("F ")) continue;
            int n = nth++;
            String[] part = line.split(" ")[1].split("~");
            if (part.length != 2 || !LIQUIDS.containsKey(part[1])) continue;
            int cell = n % CELLS;
            StringBuilder set = sets.computeIfAbsent(setName('F', n / CELLS), k -> new StringBuilder());
            set.append(set.length() > 0 ? ",\n" : "").append("            \"").append(cell)
                    .append("\": {\"class\": \"com.interrupt.dungeoneer.tiles.TileData\", ").append(LIQUIDS.get(part[1]))
                    .append(", \"flowTex\": ").append(cell).append(", \"edgeTex\": ").append(cell + 1).append("}");
        }
        if (sets.isEmpty()) return null;
        StringBuilder out = new StringBuilder("{\n    \"tileData\": {");
        boolean first = true;
        for (Map.Entry<String, StringBuilder> e : sets.entrySet()) {
            out.append(first ? "\n" : ",\n").append("        \"").append(e.getKey()).append("\": {\n").append(e.getValue()).append("\n        }");
            first = false;
        }
        return out.append("\n    }\n}\n").toString();
    }

    /** A flat's 64 by 64 pixels (ARGB) from the first of these WADs that has it, or null. */
    private int[] flatPixels(String key) {
        if (!hasPalette) return null;
        for (Wad wad : wads) {
            int at = -1;
            boolean inside = false;
            for (int i = 0; i < wad.lumps.size(); i++) {
                String n = wad.lumps.get(i).name;
                if (n.equals("F_START") || n.equals("FF_START")) inside = true;
                else if (n.equals("F_END") || n.equals("FF_END")) inside = false;
                else if (inside && n.equals(key) && wad.lumps.get(i).size >= SIZE * SIZE) at = i;
            }
            if (at < 0) continue;
            ByteBuffer b = wad.lumpData(at);
            int[] px = new int[SIZE * SIZE];
            for (int i = 0; i < px.length; i++) px[i] = palette[b.get(i) & 0xff];
            return px;
        }
        return null;
    }

    private final Map<String, float[]> lightColours = new HashMap<>();

    /**
     * The colour of the light a flat gives off, its brightest channel 1: the average of its bright pixels
     * (those at least {@value #LIT} as bright as its brightest), so a red bulb on a dark plate is red.
     * Null if these WADs don't have the flat, or if its light is near white (no channel under
     * {@value #WHITE} of the brightest): the caller keeps its own white for those.
     */
    float[] lightColour(String name) {
        if (name == null) return null;
        String key = name.toUpperCase(Locale.ROOT);
        if (lightColours.containsKey(key)) return lightColours.get(key);
        float[] c = lightColour(flatPixels(key));
        lightColours.put(key, c);
        return c;
    }

    static final float LIT = 0.7f, WHITE = 0.75f;

    static float[] lightColour(int[] px) {
        if (px == null) return null;
        int top = 0;
        for (int p : px) top = Math.max(top, luma(p));
        if (top <= 0) return null;
        double r = 0, g = 0, b = 0;
        for (int p : px) {
            if (luma(p) < LIT * top) continue;
            r += (p >> 16) & 0xff;
            g += (p >> 8) & 0xff;
            b += p & 0xff;
        }
        double max = Math.max(r, Math.max(g, b));
        if (max <= 0 || Math.min(r, Math.min(g, b)) >= WHITE * max) return null;
        return new float[] {(float) (r / max), (float) (g / max), (float) (b / max)};
    }

    private static int luma(int p) {
        return (299 * ((p >> 16) & 0xff) + 587 * ((p >> 8) & 0xff) + 114 * (p & 0xff)) / 1000;
    }

    /**
     * The cell of a wall texture as one tile face shows it: a tile's width of the texture starting
     * {@code phase} units in from its left edge (Doom's offset along the wall), and from its top row down
     * as much as two tiles of height hold. That is {@code cellUnits} Doom units, more than the 128 pixels of
     * a cell when heights are squeezed to fit Doom's steps, so the rows are spread to keep the texture as
     * tall on the wall as Doom draws it. Where on the wall the top row sits is the face's own offset (see
     * Surfaces). Null if these WADs don't have the texture.
     */
    Textures.Tex wallAt(String name, int phase, double cellUnits) {
        if (name == null || !hasPalette) return null;
        String key = name.toUpperCase(Locale.ROOT);
        TextureDef d = defs.get(key);
        if (d == null) return null;
        int p = Math.floorMod(phase, d.width);
        long units = Math.round(cellUnits * 100);
        String id = key + " p" + p + " u" + units;
        Textures.Tex t = aligned.get(id);
        if (t == null && !aligned.containsKey(id)) {
            int[] full = composed.get(key);
            if (full == null && !composed.containsKey(key)) {
                full = compose(d);
                composed.put(key, full);
                if (full != null) composedCrc.put(key, crc(full));
            }
            if (full != null) {
                int[] px = new int[SIZE * SIZE * 2];
                for (int y = 0; y < SIZE * 2; y++) {
                    int row = (int) Math.floor((y + 0.5) * cellUnits / (SIZE * 2)) % d.height;
                    for (int x = 0; x < SIZE; x++) px[x + y * SIZE] = full[(p + x) % d.width + row * d.width];
                }
                t = cell("W " + key + " " + composedCrc.get(key) + " p" + p + " u" + units, px, 'W', key);
            }
            aligned.put(id, t);
        }
        return t;
    }

    /**
     * The cell of a sprite (a pickup, a barrel): drawn at the bottom of its cell, in the middle, so it stands
     * on the floor. Null if these WADs don't have it or it is bigger than a cell.
     */
    Textures.Tex sprite(String lump) {
        if (lump == null || !hasPalette) return null;
        String key = lump.toUpperCase(Locale.ROOT);
        if (sprites.containsKey(key)) return sprites.get(key);
        Textures.Tex tex = null;
        for (Wad wad : wads) {
            int at = last(wad, key);
            if (at < 0 || wad.lumps.get(at).size <= 8) continue;
            ByteBuffer b = wad.lumpData(at);
            int pw = b.getShort(0) & 0xffff, ph = b.getShort(2) & 0xffff;
            if (pw == 0 || ph == 0 || pw > SIZE || ph > SIZE || 8 + pw * 4 > b.limit()) continue;
            int[] px = new int[SIZE * SIZE];
            draw(b, px, SIZE, SIZE, (SIZE - pw) / 2, SIZE - ph);
            tex = cell("S " + key + " " + crc(px), px, 'S', key);
            break;
        }
        sprites.put(key, tex);
        return tex;
    }

    /**
     * A big sprite's picture in a cell {@code size} pixels a side: its feet at the bottom of the cell, and
     * Doom's own middle in the cell's middle. Null if it doesn't fit.
     */
    private int[] bigPicture(String lump, int size) {
        return bigPicture(lump, size, false);
    }

    /** As {@link #bigPicture(String, int)}, or with the picture's top at the top of the cell (a thing that hangs). */
    private int[] bigPicture(String lump, int size, boolean hangs) {
        for (Wad wad : wads) {
            int at = last(wad, lump);
            boolean mirrored = false;
            // A sprite lump can hold two frames, as in SPIDA1D1: the first as it is, the second mirrored.
            if (at < 0 && lump.length() == 6) {
                for (int i = 0; i < wad.lumps.size(); i++) {
                    String n = wad.lumps.get(i).name;
                    if (n.length() != 8 || !n.startsWith(lump.substring(0, 4))) continue;
                    if (n.startsWith(lump)) at = i;
                    else if (n.substring(6).equals(lump.substring(4))) {
                        at = i;
                        mirrored = true;
                    }
                }
            }
            if (at < 0 || wad.lumps.get(at).size <= 8) continue;
            ByteBuffer b = wad.lumpData(at);
            int pw = b.getShort(0) & 0xffff, ph = b.getShort(2) & 0xffff, left = b.getShort(4);
            if (pw == 0 || ph == 0 || pw > size || ph > size || 8 + pw * 4 > b.limit()) return null;
            if (mirrored) left = pw - left;
            int[] px = new int[size * size];
            int ox = Math.max(0, Math.min(size - pw, size / 2 - left));
            draw(b, px, size, size, ox, hangs ? 0 : size - ph);
            if (mirrored) {
                for (int y = 0; y < size; y++) {
                    for (int x = 0; x < pw / 2; x++) {
                        int l = ox + x + y * size, r = ox + pw - 1 - x + y * size;
                        int keep = px[l];
                        px[l] = px[r];
                        px[r] = keep;
                    }
                }
            }
            return px;
        }
        return null;
    }

    /**
     * The cell of a decoration that hangs from the ceiling (a hanging body), its picture at the top of the
     * cell, in a set drawn hanging down from the thing's height; null if these WADs don't have it or it
     * is bigger than a cell.
     */
    Textures.Tex hanging(String lump) {
        if (lump == null || !hasPalette) return null;
        String key = "HANG:" + lump.toUpperCase(Locale.ROOT);
        if (sprites.containsKey(key)) return sprites.get(key);
        int[] px = bigPicture(lump.toUpperCase(Locale.ROOT), BIG, true);
        Textures.Tex tex = px == null ? null : cell("A DECOR " + lump.toUpperCase(Locale.ROOT) + " " + crc(px), px, 'A', "DECOR");
        sprites.put(key, tex);
        return tex;
    }

    /** The cell of a decoration's sprite, or null if these WADs don't have it or it is bigger than a cell. */
    Textures.Tex big(String lump) {
        if (lump == null) return null;
        Textures.Tex[] one = block("DECOR", java.util.Collections.singletonList(lump));
        return one == null ? null : one[0];
    }

    /**
     * Cells for the frames of one monster, one after the other in the same set (an animation is a run of
     * cell numbers). Each name is a list of lumps to try, separated by "|". The frames are big cells, or
     * huge ones if any frame is too big for a big cell. Null if any frame is missing or too big even for a
     * huge cell: a monster with half its frames would be worse than Delver's.
     */
    Textures.Tex[] block(String owner, List<String> frames) {
        if (!hasPalette) return null;
        String memo = owner + frames;
        if (blocks.containsKey(memo)) return blocks.get(memo);
        Textures.Tex[] out = blockOf(owner, frames, 'B');
        if (out == null) out = blockOf(owner, frames, 'H');
        blocks.put(memo, out);
        return out;
    }

    private Textures.Tex[] blockOf(String owner, List<String> frames, char kind) {
        int size = cellWidth(kind);
        Textures.Tex[] out = null;
        List<String> keys = new ArrayList<>();
        List<int[]> pictures = new ArrayList<>();
        for (String frame : frames) {
            int[] px = null;
            String found = null;
            for (String lump : frame.split("\\|")) {
                px = bigPicture(lump.toUpperCase(Locale.ROOT), size);
                if (px != null) {
                    found = lump.toUpperCase(Locale.ROOT);
                    break;
                }
            }
            if (px == null) break;
            keys.add(kind + " " + owner + " " + found + " " + crc(px));
            pictures.add(px);
        }
        if (keys.size() == frames.size()) {
            boolean have = true;
            for (String key : keys) have &= cellAt.containsKey(key);
            if (!have) {
                // New: a run must not straddle two sets, so the rest of this set is left empty if it would.
                int nth = 0;
                for (String c : cells) if (c.charAt(0) == kind) nth++;
                if (keys.size() <= CELLS) {
                    while (nth % CELLS + keys.size() > CELLS) {
                        String pad = kind + " PAD " + nth + " 0";
                        cellAt.put(pad, cells.size());
                        cells.add(pad);
                        added.put(cells.size() - 1, new int[size * size]);
                        nth++;
                    }
                    // Appended together even if one of them is already there from an older run.
                    for (int i = 0; i < keys.size(); i++) {
                        String key = cellAt.containsKey(keys.get(i)) ? keys.get(i) + " again" + cells.size() : keys.get(i);
                        keys.set(i, key);
                        cellAt.put(key, cells.size());
                        cells.add(key);
                        added.put(cells.size() - 1, pictures.get(i));
                    }
                    have = true;
                }
            }
            if (have) {
                out = new Textures.Tex[keys.size()];
                for (int i = 0; i < out.length; i++) out[i] = cell(keys.get(i), pictures.get(i), kind, owner);
            }
        }
        return out;
    }

    private final Map<String, Textures.Tex[]> blocks = new HashMap<>();

    /** Draws a picture lump (a patch or a sprite) onto a canvas with its corner at (ox, oy). */
    private void draw(ByteBuffer b, int[] out, int width, int height, int ox, int oy) {
        int pw = b.getShort(0) & 0xffff;
        for (int col = 0; col < pw; col++) {
            int x = ox + col;
            if (x < 0 || x >= width) continue;
            int at = b.getInt(8 + col * 4);
            // A column is a run of posts: where it starts, how long, a spare byte, the pixels, a spare byte.
            while (at >= 0 && at < b.limit()) {
                int top = b.get(at) & 0xff;
                if (top == 0xff || at + 3 >= b.limit()) break;
                int length = b.get(at + 1) & 0xff;
                for (int i = 0; i < length && at + 3 + i < b.limit(); i++) {
                    int y = oy + top + i;
                    if (y >= 0 && y < height) out[x + y * width] = palette[b.get(at + 3 + i) & 0xff];
                }
                at += length + 4;
            }
        }
    }

    /** Draws a texture's patches. Where no patch reaches (a grating's holes), black. Null if no patch is found. */
    private int[] compose(TextureDef d) {
        int[] out = new int[d.width * d.height];
        java.util.Arrays.fill(out, 0xff000000);
        boolean any = false;
        for (int k = 0; k < d.patch.length; k++) {
            if (d.patch[k] == null) continue;
            ByteBuffer b = null;
            for (Wad wad : wads) {
                int at = last(wad, d.patch[k]);
                if (at >= 0 && wad.lumps.get(at).size > 8) {
                    b = wad.lumpData(at);
                    break;
                }
            }
            if (b == null) continue;
            int pw = b.getShort(0) & 0xffff, ph = b.getShort(2) & 0xffff;
            if (pw == 0 || ph == 0 || pw > 4096 || ph > 4096 || 8 + pw * 4 > b.limit()) continue;
            draw(b, out, d.width, d.height, d.x[k], d.y[k]);
            any = true;
        }
        return any ? out : null;
    }

    private static long crc(int[] px) {
        CRC32 crc = new CRC32();
        ByteBuffer b = ByteBuffer.allocate(px.length * 4);
        for (int p : px) b.putInt(p);
        crc.update(b.array());
        return crc.getValue();
    }

    /** The cell with this key, added at the end of its kind's sets if it is new. */
    private Textures.Tex cell(String key, int[] px, char kind, String material) {
        Integer at = cellAt.get(key);
        if (at == null) {
            at = cells.size();
            cells.add(key);
            cellAt.put(key, at);
            added.put(at, px);
        }
        // A cell's number within its kind: flats, walls and sprites are counted apart, each in sets of CELLS.
        int nth = 0;
        for (int i = 0; i < at; i++) if (cells.get(i).charAt(0) == kind) nth++;
        return new Textures.Tex(material, setName(kind, nth / CELLS), nth % CELLS);
    }

    private static String kindName(char kind) {
        return kind == 'W' ? "walls" : kind == 'S' ? "things" : kind == 'B' ? "sprites" : kind == 'H' ? "huge" : kind == 'A' ? "hanging" : "flats";
    }

    private static int cellWidth(char kind) {
        return kind == 'B' || kind == 'A' ? BIG : kind == 'H' ? HUGE : SIZE;
    }

    private static int cellHeight(char kind) {
        return kind == 'B' || kind == 'A' ? BIG : kind == 'H' ? HUGE : kind == 'W' ? SIZE * 2 : SIZE;
    }

    private static String setName(char kind, int set) {
        return "doomdelver_" + kindName(kind) + "_" + (set + 1);
    }

    private static String setFile(char kind, int set) {
        return "doomdelver-" + kindName(kind) + "-" + (set + 1) + ".png";
    }

    // ---------------------------------------------------------------- the files

    /** Writes the cells added in this run into their sets' pictures, and the list. */
    void save() throws IOException {
        if (added.isEmpty()) return;
        Map<String, BufferedImage> open = new HashMap<>();
        Map<Character, Integer> nth = new HashMap<>();
        Map<Character, Integer> total = new HashMap<>();
        for (String c : cells) total.merge(c.charAt(0), 1, Integer::sum);
        for (int i = 0; i < cells.size(); i++) {
            char kind = cells.get(i).charAt(0);
            int n = nth.merge(kind, 1, Integer::sum) - 1;
            int[] px = added.get(i);
            if (px == null) continue;
            String file = setFile(kind, n / CELLS);
            BufferedImage image = open.get(file);
            int cellHeight = cellHeight(kind), cellWidth = cellWidth(kind);
            if (image == null) {
                File f = new File(dir, file);
                int rows = CELLS / COLUMNS;
                if (kind == 'H') {
                    int inSet = Math.min(CELLS, total.get(kind) - n / CELLS * CELLS);
                    rows = (inSet + COLUMNS - 1) / COLUMNS;
                }
                image = new BufferedImage(COLUMNS * cellWidth, rows * cellHeight, BufferedImage.TYPE_INT_ARGB);
                if (f.exists()) {
                    BufferedImage old = ImageIO.read(f);
                    if (old != null) image.getGraphics().drawImage(old, 0, 0, null);
                }
                open.put(file, image);
            }
            int cell = n % CELLS;
            image.setRGB(cell % COLUMNS * cellWidth, cell / COLUMNS * cellHeight, cellWidth, cellHeight, px, 0, cellWidth);
        }
        for (Map.Entry<String, BufferedImage> e : open.entrySet()) {
            File picture = new File(dir, e.getKey());
            picture.getParentFile().mkdirs(); // a My Maps folder that is being made by this very import
            ImageIO.write(e.getValue(), "png", picture);
        }
        new File(dir, LIST).getParentFile().mkdirs();
        Files.write(new File(dir, LIST).toPath(), (String.join("\n", cells) + "\n").getBytes(StandardCharsets.UTF_8));
        added.clear();
    }

    /**
     * data/walltextures.dat for a My Maps mod: its texture sets, or null if it has none. A wall set's
     * cells are twice as high as wide, which {@code rowScale} tells the game.
     */
    static String setsJson(File myMapsDir) throws IOException {
        File list = new File(myMapsDir, LIST);
        if (!list.exists()) return null;
        int[] count = new int[2];
        for (String line : Files.readAllLines(list.toPath(), StandardCharsets.UTF_8)) {
            if (line.startsWith("F ")) count[0]++;
            else if (line.startsWith("W ")) count[1]++;
        }
        StringBuilder out = new StringBuilder("[");
        for (int kind = 0; kind < 2; kind++) {
            for (int set = 0; set * CELLS < count[kind]; set++) {
                out.append(out.length() > 1 ? "," : "").append("\n    {\"columns\": ").append(COLUMNS)
                        .append(", \"filename\": \"").append(setFile(kind == 1 ? 'W' : 'F', set)).append("\", \"scale\": 1, ")
                        .append(kind == 1 ? "\"rowScale\": 2, " : "").append("\"name\": \"").append(setName(kind == 1 ? 'W' : 'F', set)).append("\"}");
            }
        }
        return out.length() > 1 ? out.append("\n]\n").toString() : null;
    }

    /** How big a sprite cell is drawn, in tiles: a little over Doom's own size, so small pickups can be found. */
    private static final float SPRITE_SCALE = 1.25f;

    /**
     * data/spritesheets.dat for a My Maps mod: its sets of Doom sprites, or null if it has none. A sprite
     * is drawn about its middle, at the height of a thing standing on the floor (half a tile up), and the game
     * takes a set's y_offset away from that height. So a set of cells s tiles high stands on the floor with
     * an offset of 0.5 - s / 2: none for the game's own one-tile monsters, a quarter for its half-tile items,
     * and less than nothing for cells taller than a tile.
     */
    static String spriteSetsJson(File myMapsDir) throws IOException {
        int count = spriteCells(myMapsDir).size(), big = 0, huge = 0, hanging = 0;
        File list = new File(myMapsDir, LIST);
        if (list.exists()) for (String line : Files.readAllLines(list.toPath(), StandardCharsets.UTF_8)) {
            if (line.startsWith("B ")) big++;
            if (line.startsWith("H ")) huge++;
            if (line.startsWith("A ")) hanging++;
        }
        if (count == 0 && big == 0 && huge == 0 && hanging == 0) return null;
        StringBuilder out = new StringBuilder("[");
        for (int set = 0; set * CELLS < count; set++) {
            out.append(out.length() > 1 ? "," : "").append("\n    {\"columns\": ").append(COLUMNS).append(", \"filename\": \"").append(setFile('S', set))
                    .append("\", \"scale\": ").append(SPRITE_SCALE).append(", \"name\": \"").append(setName('S', set))
                    .append("\", \"y_offset\": ").append(0.5f - SPRITE_SCALE / 2).append("}");
        }
        // Big cells are two tiles a side, which is Doom's own size at 64 units a tile.
        for (int set = 0; set * CELLS < big; set++) {
            out.append(out.length() > 1 ? "," : "").append("\n    {\"columns\": ").append(COLUMNS).append(", \"filename\": \"").append(setFile('B', set))
                    .append("\", \"scale\": 2.0, \"name\": \"").append(setName('B', set)).append("\", \"y_offset\": -0.5}");
        }
        // Huge cells are four tiles a side.
        for (int set = 0; set * CELLS < huge; set++) {
            out.append(out.length() > 1 ? "," : "").append("\n    {\"columns\": ").append(COLUMNS).append(", \"filename\": \"").append(setFile('H', set))
                    .append("\", \"scale\": 4.0, \"name\": \"").append(setName('H', set)).append("\", \"y_offset\": -1.5}");
        }
        // Hanging cells are big ones drawn down from the thing's height (the ceiling, half a tile up as things
        // are): the middle of the cell a tile below it, so the cell's top meets the ceiling.
        for (int set = 0; set * CELLS < hanging; set++) {
            out.append(out.length() > 1 ? "," : "").append("\n    {\"columns\": ").append(COLUMNS).append(", \"filename\": \"").append(setFile('A', set))
                    .append("\", \"scale\": 2.0, \"name\": \"").append(setName('A', set)).append("\", \"y_offset\": 1.5}");
        }
        return out.append("\n]\n").toString();
    }

    /** Where each owner's run of big cells starts (a monster's frames): owner to its first cell. */
    static Map<String, Textures.Tex> runs(File myMapsDir) throws IOException {
        Map<String, Textures.Tex> out = new java.util.LinkedHashMap<>();
        File list = new File(myMapsDir, LIST);
        if (!list.exists()) return out;
        Map<Character, Integer> nth = new HashMap<>();
        String last = null;
        for (String line : Files.readAllLines(list.toPath(), StandardCharsets.UTF_8)) {
            char kind = line.isEmpty() ? ' ' : line.charAt(0);
            if (kind != 'B' && kind != 'H') continue;
            String owner = line.split(" ")[1];
            int n = nth.getOrDefault(kind, 0);
            // A later run of the same owner (its frames changed) replaces the earlier one.
            if (!(kind + owner).equals(last)) out.put(owner, new Textures.Tex(owner, setName(kind, n / CELLS), n % CELLS));
            last = kind + owner;
            nth.put(kind, n + 1);
        }
        return out;
    }

    // ---------------------------------------------------------------- doors

    /**
     * A picture for one panel of a door, to use with the game's own door mesh in place of its door.png: the
     * file's name, or null if these WADs don't have the texture. {@code panel} picks the strip of a texture
     * wider than a tile. The mesh shows the top left quarter of its picture on a panel's two faces and bits
     * of the rest on its edges, so the strip, squeezed to a tile's height (a panel is a tile high whatever
     * the Doom door's height), fills all four quarters.
     */
    String door(String texture, int panel) {
        TextureDef d = texture == null ? null : defs.get(texture.toUpperCase(Locale.ROOT));
        int[] full = d == null || !hasPalette ? null : compose(d);
        if (full == null) return null;
        int strips = Math.max(1, d.width / SIZE), strip = Math.floorMod(panel, strips);
        String file = "doomdelver-door-" + texture.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_") + "-" + strip + "-"
                + Long.toHexString(crc(full)) + ".png";
        File out = new File(dir, file);
        if (!out.exists()) {
            BufferedImage image = new BufferedImage(SIZE * 2, SIZE * 2, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < SIZE * 2; y++) {
                for (int x = 0; x < SIZE * 2; x++) {
                    // The mesh runs the picture right to left across a face, so the strip is drawn mirrored to read true.
                    int sx = (strip * SIZE + (SIZE - 1 - x % SIZE)) % d.width, sy = Math.min(d.height - 1, (y % SIZE) * d.height / SIZE);
                    image.setRGB(x, y, full[sx + sy * d.width]);
                }
            }
            try {
                dir.mkdirs();
                ImageIO.write(image, "png", out);
            } catch (IOException ex) {
                return null;
            }
        }
        return file;
    }

    // ---------------------------------------------------------------- the sky

    /** Doom's sky texture for a map: by episode in Doom, by map number in Doom II. */
    static String skyTexture(String mapName) {
        String m = mapName == null ? "" : mapName.toUpperCase(Locale.ROOT);
        if (m.matches("E\\dM\\d")) return "SKY" + m.charAt(1);
        if (m.matches("MAP\\d\\d")) {
            int n = Integer.parseInt(m.substring(3));
            return n <= 11 ? "SKY1" : n <= 20 ? "SKY2" : "SKY3";
        }
        return "SKY1";
    }

    static final String SKY_MESH = "meshes/doomdelver-sky2.obj";
    /** The sky picture: Doom's sky, this many rows high, under a band of one colour for the dome's top. */
    private static final int SKY_ROWS = 128, SKY_BAND = 16;

    /**
     * Doom's sky for a map, as a picture for {@link #SKY_MESH}: the file's name, or null if these WADs
     * don't have the sky. Doom's sky is a strip that goes round the horizon four times; the picture holds
     * it four times over, so the mesh needs the picture only once round. Doom never shows what is above
     * its sky, but here the player can look up: the dome's top takes one colour, the average of the sky's
     * top row, and the sky's upper rows fade into it.
     */
    String sky(String mapName) throws IOException {
        TextureDef d = defs.get(skyTexture(mapName));
        if (d == null) d = defs.get("SKY1");
        int[] full = d == null || !hasPalette ? null : compose(d);
        if (full == null) return null;
        String file = "doomdelver-sky2-" + Long.toHexString(crc(full)) + ".png";
        File out = new File(dir, file);
        if (!out.exists()) {
            dir.mkdirs();
            long r = 0, g = 0, b = 0;
            for (int x = 0; x < d.width; x++) {
                int c = full[x];
                r += (c >> 16) & 0xff;
                g += (c >> 8) & 0xff;
                b += c & 0xff;
            }
            int ar = (int) (r / d.width), ag = (int) (g / d.width), ab = (int) (b / d.width);
            int fade = 40;
            BufferedImage image = new BufferedImage(d.width * 4, SKY_BAND + SKY_ROWS, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < SKY_BAND + SKY_ROWS; y++) {
                for (int x = 0; x < d.width * 4; x++) {
                    int row = y - SKY_BAND;
                    int c = row < 0 ? 0 : full[x % d.width + Math.min(d.height - 1, row * d.height / SKY_ROWS) * d.width];
                    double keep = row < 0 ? 0 : Math.min(1.0, row / (double) fade);
                    int cr = (int) (ar + (((c >> 16) & 0xff) - ar) * keep), cg = (int) (ag + (((c >> 8) & 0xff) - ag) * keep),
                            cb = (int) (ab + ((c & 0xff) - ab) * keep);
                    image.setRGB(x, y, 0xff000000 | (cr << 16) | (cg << 8) | cb);
                }
            }
            ImageIO.write(image, "png", out);
        }
        File mesh = new File(dir, SKY_MESH);
        if (!mesh.exists()) {
            mesh.getParentFile().mkdirs();
            Files.write(mesh.toPath(), skyMesh().getBytes(StandardCharsets.US_ASCII));
        }
        return file;
    }

    /**
     * A dome the size of the game's own sky mesh (radius 1.2, y up), with the picture wrapped once round.
     * Doom draws its sky from a little under the horizon to about 40 degrees up, so the sky's rows go from
     * 10 degrees under to 40 over; above that the dome takes the picture's band of one colour. The game's
     * loader turns a mesh's v upside down, so v 1 is the picture's top. Faces are given both ways round,
     * so the dome shows whichever way the game culls.
     */
    private static String skyMesh() {
        StringBuilder s = new StringBuilder("# Doom Delver: a sky dome for a picture that wraps round\n");
        int around = 32;
        double[] up = {-10, 0, 10, 20, 30, 40, 50, 70, 90};
        double sky = SKY_ROWS / (double) (SKY_BAND + SKY_ROWS), band = 1 - SKY_BAND / 2.0 / (SKY_BAND + SKY_ROWS);
        for (double e : up) {
            for (int i = 0; i <= around; i++) {
                double az = 2 * Math.PI * i / around, el = Math.toRadians(e);
                s.append(String.format(Locale.ROOT, "v %.5f %.5f %.5f\n", 1.2 * Math.cos(el) * Math.cos(az), 1.2 * Math.sin(el), 1.2 * Math.cos(el) * Math.sin(az)));
            }
        }
        for (double e : up) {
            for (int i = 0; i <= around; i++) {
                double v = e > 40 ? band : Math.max(0.005, (e + 10) / 50.0 * sky - 0.002);
                s.append(String.format(Locale.ROOT, "vt %.5f %.5f\n", i / (double) around, v));
            }
        }
        for (int ring = 0; ring + 1 < up.length; ring++) {
            for (int i = 0; i < around; i++) {
                int a = ring * (around + 1) + i + 1, b = a + 1, c = a + around + 1, d = c + 1;
                for (int[] f : new int[][] {{a, b, c}, {b, d, c}, {a, c, b}, {b, c, d}}) {
                    s.append("f ").append(f[0]).append('/').append(f[0]).append(' ').append(f[1]).append('/').append(f[1]).append(' ')
                            .append(f[2]).append('/').append(f[2]).append('\n');
                }
            }
        }
        return s.toString();
    }

    // ---------------------------------------------------------------- thin pillars

    /** A box mesh with one wall texture on all four sides (see the other {@code pillar}). */
    String[] pillar(String texture, int across, int along, float tilesHigh, int offset) {
        return pillar(texture, texture, across, along, tilesHigh, offset);
    }

    /**
     * A box as a mesh with Doom's wall textures on it, for a column or a piece of wall narrower than a
     * tile: the names of its mesh and its picture, or null if these WADs don't have the textures. Sizes are
     * in Doom units across (along x) and along (along y), and in tiles up. The mesh stands on its origin.
     * The two sides that run along x show {@code alongX}, the two that run along y show {@code alongY}:
     * a post between two windows has one texture on its ends and another on its sides. The picture holds
     * the first texture's strip on the left and the second's on the right, each from its texture's top,
     * {@code offset} units in.
     */
    String[] pillar(String alongX, String alongY, int across, int along, float tilesHigh, int offset) {
        TextureDef dx = alongX == null ? null : defs.get(alongX.toUpperCase(Locale.ROOT));
        TextureDef dy = alongY == null ? null : defs.get(alongY.toUpperCase(Locale.ROOT));
        int[] fullX = dx == null || !hasPalette ? null : compose(dx), fullY = dy == null || !hasPalette ? null : compose(dy);
        if (fullX == null || fullY == null || across <= 0 || along <= 0 || tilesHigh <= 0) return null;
        across = Math.min(across, 256);
        along = Math.min(along, 256);
        int wide = across + along, high = Math.min(512, Math.max(8, Math.round(tilesHigh * SIZE)));
        String picture = "doomdelver-box-" + (alongX + "-" + alongY).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_") + "-" + across + "x" + along + "x" + high
                + "-" + Math.floorMod(offset, dx.width) + "-" + Long.toHexString(crc(fullX) ^ (crc(fullY) * 31)) + ".png";
        String mesh = "meshes/doomdelver-box-" + across + "x" + along + "x" + Math.round(tilesHigh * 100) + ".obj";
        try {
            File out = new File(dir, picture);
            if (!out.exists()) {
                dir.mkdirs();
                BufferedImage image = new BufferedImage(wide, high, BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < high; y++) {
                    for (int x = 0; x < across; x++) image.setRGB(x, y, fullX[Math.floorMod(x + offset, dx.width) + (y % dx.height) * dx.width]);
                    for (int x = 0; x < along; x++) image.setRGB(across + x, y, fullY[Math.floorMod(x + offset, dy.width) + (y % dy.height) * dy.width]);
                }
                ImageIO.write(image, "png", out);
            }
            File m = new File(dir, mesh);
            if (!m.exists()) {
                m.getParentFile().mkdirs();
                double hx = across / (double) SIZE / 2, hz = along / (double) SIZE / 2, top = tilesHigh, split = across / (double) wide;
                StringBuilder s = new StringBuilder("# Doom Delver: a box of wall\n");
                // Four corners, bottom then top; then each side as two triangles, both ways round.
                double[][] corner = {{-hx, -hz}, {hx, -hz}, {hx, hz}, {-hx, hz}};
                for (double y : new double[] {0, top}) for (double[] c : corner) s.append(String.format(Locale.ROOT, "v %.5f %.5f %.5f\n", c[0], y, c[1]));
                // vt 1,2: the left edge of the first strip; 3,4: where the strips meet; 5,6: the right edge of the second.
                for (double u : new double[] {0.001, split - 0.001, split + 0.001, 0.999}) {
                    for (double v : new double[] {0.002, 0.998}) s.append(String.format(Locale.ROOT, "vt %.5f %.5f\n", u, v));
                }
                for (int side = 0; side < 4; side++) {
                    int a = side + 1, b = (side + 1) % 4 + 1, c = a + 4, e = b + 4;
                    // Sides 0 and 2 run along x (the first strip: vt 1..4), sides 1 and 3 along y (the second: vt 5..8).
                    int near = side % 2 == 0 ? 1 : 5, far = near + 2;
                    int[][] f = {{a, near, b, far, c, near + 1}, {b, far, e, far + 1, c, near + 1}, {a, near, c, near + 1, b, far}, {b, far, c, near + 1, e, far + 1}};
                    for (int[] t : f) s.append("f ").append(t[0]).append('/').append(t[1]).append(' ').append(t[2]).append('/').append(t[3]).append(' ')
                            .append(t[4]).append('/').append(t[5]).append('\n');
                }
                // The top and the bottom, for a box that stops short of the ceiling or hangs from it.
                s.append("f 5/1 6/3 7/4\nf 5/1 7/4 8/2\nf 5/1 7/4 6/3\nf 5/1 8/2 7/4\n");
                s.append("f 1/1 2/3 3/4\nf 1/1 3/4 4/2\nf 1/1 3/4 2/3\nf 1/1 4/2 3/4\n");
                Files.write(m.toPath(), s.toString().getBytes(StandardCharsets.US_ASCII));
            }
        } catch (IOException ex) {
            return null;
        }
        return new String[] {mesh, picture};
    }

    /** The sprites a My Maps mod holds: lump name to its set and its number in it. */
    static Map<String, Textures.Tex> spriteCells(File myMapsDir) throws IOException {
        Map<String, Textures.Tex> out = new java.util.LinkedHashMap<>();
        File list = new File(myMapsDir, LIST);
        if (!list.exists()) return out;
        int nth = 0;
        for (String line : Files.readAllLines(list.toPath(), StandardCharsets.UTF_8)) {
            if (!line.startsWith("S ")) continue;
            String lump = line.split(" ")[1];
            out.put(lump, new Textures.Tex(lump, setName('S', nth / CELLS), nth % CELLS)); // a later picture of the same lump wins
            nth++;
        }
        return out;
    }

    /** How many textures a My Maps mod holds (strips of a wide wall each count). */
    static int count(File myMapsDir) {
        try {
            File list = new File(myMapsDir, LIST);
            return list.exists() ? Files.readAllLines(list.toPath(), StandardCharsets.UTF_8).size() : 0;
        } catch (IOException ex) {
            return 0;
        }
    }
}
