package doomdelver.wad2delver;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * A fingerprint of the converter's source, stored in the player importer (DoomDelverImporter.jar, which is
 * committed so the mod always ships a working importer). ModCheck compares it with the source, so a jar
 * built from older source can't go out unnoticed.
 *
 * The fingerprint is SHA-256 over every source file's path and text, in path order, with line endings
 * normalised, so it doesn't change with a checkout's line-ending settings.
 *
 * usage: ImporterStamp SRC_DIR OUT_FILE   (called by tools/build-importer.ps1)
 */
final class ImporterStamp {
    /** Where the stamp lives inside the jar. */
    static final String ENTRY = "doomdelver/wad2delver/importer-source.sha256";

    public static void main(String[] args) throws IOException {
        Path out = new File(args[1]).toPath();
        Files.createDirectories(out.toAbsolutePath().getParent());
        Files.write(out, (of(new File(args[0])) + "\n").getBytes(StandardCharsets.US_ASCII));
    }

    static String of(File srcDir) throws IOException {
        Path root = srcDir.toPath();
        List<String> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile).forEach(p -> files.add(root.relativize(p).toString().replace('\\', '/')));
        }
        files.sort(null);
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        for (String f : files) {
            String text = new String(Files.readAllBytes(root.resolve(f)), StandardCharsets.UTF_8).replace("\r\n", "\n");
            md.update((f + "\n").getBytes(StandardCharsets.UTF_8));
            md.update(text.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    /** The stamp inside a built importer jar, or null if it has none. */
    static String inJar(File jar) throws IOException {
        try (ZipFile z = new ZipFile(jar)) {
            ZipEntry e = z.getEntry(ENTRY);
            if (e == null) return null;
            try (InputStream in = z.getInputStream(e)) {
                byte[] b = new byte[(int) e.getSize()];
                int n = 0;
                for (int r; n < b.length && (r = in.read(b, n, b.length - n)) > 0; ) n += r;
                return new String(b, 0, n, StandardCharsets.US_ASCII).trim();
            }
        }
    }

    private ImporterStamp() {}
}
