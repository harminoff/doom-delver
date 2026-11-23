package doomdelver.wad2delver;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Delver's wall, floor and ceiling texture atlases as the game builds them: the base game's
 * data/walltextures.dat (from delver.jar on the classpath), then each mod's, merged by atlas name.
 * Used for the textured previews and for checking that levels only use textures that exist.
 */
final class WallAtlases {
    static final class Atlas {
        final String name, filename, source;
        final int columns, size, count;
        final BufferedImage image;

        Atlas(String name, String filename, String source, int columns, BufferedImage image) {
            this.name = name;
            this.filename = filename;
            this.source = source;
            this.columns = columns;
            this.image = image;
            this.size = image == null ? 0 : image.getWidth() / columns;
            this.count = image == null || size == 0 ? 0 : columns * (image.getHeight() / size);
        }
    }

    final Map<String, Atlas> byName = new LinkedHashMap<>();
    /** Problems found while loading (missing image files). */
    final java.util.List<String> problems = new java.util.ArrayList<>();

    static WallAtlases load(List<File> mods) {
        WallAtlases w = new WallAtlases();
        JsonReader reader = new JsonReader();
        try (InputStream in = WallAtlases.class.getClassLoader().getResourceAsStream("data/walltextures.dat")) {
            for (JsonValue a : reader.parse(in)) {
                String file = a.getString("filename");
                w.put(a, file, "base game", readClasspath(file));
            }
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        for (File mod : mods) {
            File list = new File(mod, "data/walltextures.dat");
            if (!list.isFile()) continue;
            for (JsonValue a : reader.parse(new FileHandle(list))) {
                String file = a.getString("filename");
                File img = new File(mod, file);
                BufferedImage image = null;
                if (img.isFile()) {
                    try {
                        image = ImageIO.read(img);
                    } catch (IOException ex) {
                        w.problems.add(img + ": " + ex.getMessage());
                    }
                } else {
                    // The game also finds the file in the base game or an earlier mod.
                    image = readClasspath(file);
                    if (image == null) w.problems.add(list + ": image missing: " + file);
                }
                w.put(a, file, mod.getName(), image);
            }
        }
        return w;
    }

    private void put(JsonValue a, String file, String source, BufferedImage image) {
        String name = a.getString("name");
        byName.put(name, new Atlas(name, file, source, a.getInt("columns", 4), image));
    }

    private static BufferedImage readClasspath(String file) {
        try (InputStream in = WallAtlases.class.getClassLoader().getResourceAsStream(file)) {
            return in == null ? null : ImageIO.read(in);
        } catch (IOException ex) {
            return null;
        }
    }

    /** The atlas a tile uses: its named one, or the first loaded (the game's default) when the name is null. */
    Atlas get(String name) {
        if (name == null) return byName.isEmpty() ? null : byName.values().iterator().next();
        return byName.get(name);
    }

    /** One texture, or null if the atlas or index doesn't exist. */
    BufferedImage texture(String atlas, int index) {
        Atlas a = get(atlas);
        if (a == null || a.image == null || index < 0 || index >= a.count) return null;
        return a.image.getSubimage((index % a.columns) * a.size, (index / a.columns) * a.size, a.size, a.size);
    }
}
