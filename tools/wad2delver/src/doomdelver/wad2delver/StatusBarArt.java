package doomdelver.wad2delver;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Doom's status bar pictures, taken from a Doom game's WAD the player owns and written into the My Maps mod
 * as one sheet ({@value #PNG}) with a list of where each picture is ({@value #INDEX}). Doom Delver's code half
 * (java-src, doomdelver.statusbar) draws the bar from them; without them, or without the code mod loader,
 * the game keeps its own health bar. None of these pictures ship with the mod.
 *
 * The list has a line a picture: name, x, y, width, height, and Doom's own offsets (left, top).
 */
final class StatusBarArt {
    static final String PNG = "hud/doom-status-bar.png";
    static final String INDEX = "hud/doom-status-bar.txt";
    private static final int SHEET_WIDTH = 512;

    /** Every picture the bar uses; a WAD without the first one has no status bar. */
    static List<String> lumps() {
        List<String> names = new ArrayList<>();
        names.add("STBAR");
        names.add("STARMS");
        for (int i = 0; i < 10; i++) {
            names.add("STTNUM" + i);
            names.add("STYSNUM" + i);
            names.add("STGNUM" + i);
        }
        names.add("STTPRCNT");
        names.add("STTMINUS");
        for (int i = 0; i < 6; i++) names.add("STKEYS" + i);
        for (int pain = 0; pain < 5; pain++) {
            for (int look = 0; look < 3; look++) names.add("STFST" + pain + look);
            names.add("STFTR" + pain + "0");
            names.add("STFTL" + pain + "0");
            names.add("STFOUCH" + pain);
            names.add("STFEVL" + pain);
            names.add("STFKILL" + pain);
        }
        names.add("STFGOD0");
        names.add("STFDEAD0");
        return names;
    }

    /**
     * Writes the sheet from the first of these WADs that has Doom's status bar (nulls are skipped), with the
     * colours of the first that has them. Returns how many pictures were written, 0 if none of them has one
     * (the sheet already there is then left as it is).
     */
    static int write(File myMapsDir, Wad... wads) throws IOException {
        Wad source = null;
        for (Wad w : wads) if (w != null && last(w, "STBAR") >= 0) { source = w; break; }
        if (source == null) return 0;
        int[] palette = null;
        List<Wad> order = new ArrayList<>();
        order.add(source);
        for (Wad w : wads) if (w != null && w != source) order.add(w);
        for (Wad w : order) {
            int at = last(w, "PLAYPAL");
            if (at >= 0 && w.lumps.get(at).size >= 768) {
                ByteBuffer b = w.lumpData(at);
                palette = new int[256];
                for (int i = 0; i < 256; i++) {
                    palette[i] = 0xff000000 | ((b.get(i * 3) & 0xff) << 16) | ((b.get(i * 3 + 1) & 0xff) << 8) | (b.get(i * 3 + 2) & 0xff);
                }
                break;
            }
        }
        if (palette == null) return 0;

        Map<String, Picture> pictures = new LinkedHashMap<>();
        for (String name : lumps()) {
            Picture p = null;
            for (Wad w : order) {
                int at = last(w, name);
                if (at >= 0) {
                    p = picture(w.lumpData(at), palette);
                    if (p != null) break;
                }
            }
            if (p != null) pictures.put(name, p);
        }
        if (!pictures.containsKey("STBAR")) return 0;
        // The frame around a bar narrower than the screen: Doom II's rock, else the first episode's floor.
        for (String flat : new String[] {"GRNROCK", "FLOOR7_2"}) {
            Picture p = null;
            for (Wad w : order) {
                int at = last(w, flat);
                if (at >= 0 && w.lumps.get(at).size == 4096) {
                    p = flat(w.lumpData(at), palette);
                    break;
                }
            }
            if (p != null) {
                pictures.put("BORDER", p);
                break;
            }
        }

        // Shelves, in the order above.
        int x = 0, y = 0, shelf = 0;
        Map<String, int[]> at = new LinkedHashMap<>();
        for (Map.Entry<String, Picture> e : pictures.entrySet()) {
            Picture p = e.getValue();
            if (x + p.width > SHEET_WIDTH) {
                x = 0;
                y += shelf + 1;
                shelf = 0;
            }
            at.put(e.getKey(), new int[] {x, y});
            x += p.width + 1;
            shelf = Math.max(shelf, p.height);
        }
        int height = 1;
        while (height < y + shelf) height *= 2;
        BufferedImage sheet = new BufferedImage(SHEET_WIDTH, height, BufferedImage.TYPE_INT_ARGB);
        StringBuilder index = new StringBuilder("# Doom's status bar, from a Doom game's WAD (see StatusBarArt): name x y width height left top\n");
        for (Map.Entry<String, Picture> e : pictures.entrySet()) {
            Picture p = e.getValue();
            int[] place = at.get(e.getKey());
            sheet.setRGB(place[0], place[1], p.width, p.height, p.argb, 0, p.width);
            index.append(e.getKey()).append(' ').append(place[0]).append(' ').append(place[1]).append(' ')
                    .append(p.width).append(' ').append(p.height).append(' ').append(p.left).append(' ').append(p.top).append('\n');
        }
        File png = new File(myMapsDir, PNG), list = new File(myMapsDir, INDEX);
        Files.createDirectories(png.getParentFile().toPath());
        ImageIO.write(sheet, "png", png);
        Files.write(list.toPath(), index.toString().getBytes(StandardCharsets.UTF_8));
        return pictures.size();
    }

    static boolean present(File myMapsDir) {
        return new File(myMapsDir, PNG).isFile() && new File(myMapsDir, INDEX).isFile();
    }

    /** Takes the pictures away, so the game keeps its own health bar. */
    static void remove(File myMapsDir) throws IOException {
        Files.deleteIfExists(new File(myMapsDir, PNG).toPath());
        Files.deleteIfExists(new File(myMapsDir, INDEX).toPath());
        File folder = new File(myMapsDir, "hud");
        String[] left = folder.list();
        if (left != null && left.length == 0) Files.delete(folder.toPath());
    }

    private static final class Picture {
        int width, height, left, top;
        int[] argb;
    }

    /** A picture lump (Doom's patch format), transparent where no post reaches. Null if it isn't one. */
    private static Picture picture(ByteBuffer b, int[] palette) {
        if (b.limit() < 8) return null;
        Picture p = new Picture();
        p.width = b.getShort(0) & 0xffff;
        p.height = b.getShort(2) & 0xffff;
        p.left = b.getShort(4);
        p.top = b.getShort(6);
        if (p.width == 0 || p.height == 0 || p.width > 1024 || p.height > 1024 || 8 + p.width * 4 > b.limit()) return null;
        p.argb = new int[p.width * p.height];
        for (int col = 0; col < p.width; col++) {
            int at = b.getInt(8 + col * 4);
            // A column is a run of posts: where it starts, how long, a spare byte, the pixels, a spare byte.
            while (at >= 0 && at < b.limit()) {
                int top = b.get(at) & 0xff;
                if (top == 0xff || at + 3 >= b.limit()) break;
                int length = b.get(at + 1) & 0xff;
                for (int i = 0; i < length && at + 3 + i < b.limit(); i++) {
                    int y = top + i;
                    if (y < p.height) p.argb[col + y * p.width] = palette[b.get(at + 3 + i) & 0xff];
                }
                at += length + 4;
            }
        }
        return p;
    }

    private static Picture flat(ByteBuffer b, int[] palette) {
        Picture p = new Picture();
        p.width = 64;
        p.height = 64;
        p.argb = new int[4096];
        for (int i = 0; i < 4096; i++) p.argb[i] = palette[b.get(i) & 0xff];
        return p;
    }

    private static int last(Wad wad, String name) {
        int at = -1;
        for (int i = 0; i < wad.lumps.size(); i++) if (wad.lumps.get(i).name.equals(name)) at = i;
        return at;
    }
}
