package doomdelver.tools;

import harminoff.modtools.ListRow;
import harminoff.modtools.ToolWindow;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** A text file to read: an item of a list for each of its lines, so that the keys and a controller go through it. */
final class TextWindow extends ToolWindow {
    private static final int WIDE = 36, MOST = 1500;
    private final File file;

    TextWindow(String title, File file) {
        super(title);
        this.file = file;
    }

    @Override
    protected void build() {
        String text;
        try {
            text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (Exception unreadable) {
            text("It can't be read.").bad();
            return;
        }
        ListRow list = list(0);
        for (String line : text.split("\\r?\\n")) {
            line = line.replace("\t", "  ").replaceAll("\\s+$", "").replaceAll("[-=*_]{20,}", "--------------------").replaceAll("(\\S)\\s{3,}", "$1  ");
            do {
                int end = line.length();
                if (end > WIDE) {
                    end = line.lastIndexOf(' ', WIDE);
                    if (end < WIDE / 2) end = WIDE;
                }
                if (list.size() < MOST) list.item(line.substring(0, end), null);
                line = line.substring(end).trim();
            } while (!line.isEmpty());
        }
    }
}
