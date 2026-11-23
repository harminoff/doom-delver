package doomdelver.wad2delver;

import java.util.ArrayList;
import java.util.List;

/**
 * Writes a map menu as a compiled Ink story (JSON, ink format version 20, which is what the Ink runtime
 * bundled with Delver reads). Delver's TriggeredDialogue shows it in its dialogue window: one line of text,
 * then clickable choices.
 *
 * Each map is a choice that calls the game's {@code fireTrigger} function with the id of a hidden
 * TriggeredWarp in the hub. The game is paused while the window is open and triggers act on the next
 * level tick, so the warp starts as soon as the window closes. Long lists are split into pages with
 * "More maps" and "Back" choices; every page also has "Close".
 */
final class MenuStory {
    static final int PAGE_SIZE = 8;

    /** One menu line: what it says and the trigger id it fires. */
    static final class Item {
        final String label, triggerId;

        Item(String label, String triggerId) {
            this.label = label;
            this.triggerId = triggerId;
        }
    }

    /** Trigger id fired by choosing map {@code i} of the hub's main menu. */
    static String mapTrigger(int i) {
        return "map-" + i;
    }

    /** The hub's main menu: every level in dungeons.dat. */
    static String build(List<DungeonList.Entry> maps) {
        List<Item> items = new ArrayList<>();
        for (int i = 0; i < maps.size(); i++) items.add(new Item(maps.get(i).levelName, mapTrigger(i)));
        return build("MAP SELECT", items);
    }

    static String build(String title, List<Item> items) {
        int pages = Math.max(1, (items.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        StringBuilder knots = new StringBuilder();
        for (int p = 0; p < pages; p++) {
            if (p > 0) knots.append(',');
            knots.append(str("page" + (p + 1))).append(':').append(page(title, items, p, pages));
        }
        return "{\"inkVersion\":20,\"root\":[[{\"->\":\"page1\"},null],\"done\",{" + knots + "}],\"listDefs\":{}}";
    }

    /** One page: a title line, its choices, then "done" (wait for a choice), with each choice's content named c-N. */
    private static String page(String menuTitle, List<Item> items, int p, int pages) {
        String knot = "page" + (p + 1);
        String title = items.isEmpty() ? menuTitle + ": no maps yet."
                : pages == 1 ? menuTitle + ": click a map with the mouse."
                : menuTitle + ", page " + (p + 1) + " of " + pages + ": click a map with the mouse.";
        StringBuilder flow = new StringBuilder(text(title) + ",\"\\n\"");
        StringBuilder named = new StringBuilder();
        int c = 0;
        int from = p * PAGE_SIZE, to = Math.min(items.size(), from + PAGE_SIZE);
        for (int i = from; i < to; i++, c++) {
            Item item = items.get(i);
            flow.append(',').append(choice(knot, c, item.label));
            named.append(c == 0 ? "" : ",").append(str("c-" + c)).append(":[\"ev\",\"str\",").append(text(item.triggerId))
                    .append(",\"/str\",{\"x()\":\"fireTrigger\",\"exArgs\":1},\"pop\",\"/ev\",")
                    .append(text("Entering " + item.label + "...")).append(",\"\\n\",\"end\",null]");
        }
        if (p + 1 < pages) {
            flow.append(',').append(choice(knot, c, "More maps"));
            named.append(c == 0 ? "" : ",").append(str("c-" + c)).append(":[{\"->\":\"page").append(p + 2).append("\"},null]");
            c++;
        }
        if (p > 0) {
            flow.append(',').append(choice(knot, c, "Back"));
            named.append(c == 0 ? "" : ",").append(str("c-" + c)).append(":[{\"->\":\"page").append(p).append("\"},null]");
            c++;
        }
        flow.append(',').append(choice(knot, c, "Close"));
        named.append(c == 0 ? "" : ",").append(str("c-" + c)).append(":[\"end\",null]");
        return "[" + flow + ",\"done\",{" + named + "}]";
    }

    /** A choice with choice-only text ([text] in Ink): flag 0x4. */
    private static String choice(String knot, int c, String label) {
        return "\"ev\",\"str\"," + text(label) + ",\"/str\",\"/ev\",{\"*\":" + str(knot + ".c-" + c) + ",\"flg\":4}";
    }

    /** Ink text content: a JSON string starting with ^. */
    private static String text(String s) {
        return str("^" + s);
    }

    static String str(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            if (ch == '"' || ch == '\\') b.append('\\').append(ch);
            else if (ch < 0x20) b.append(String.format("\\u%04x", (int) ch));
            else b.append(ch);
        }
        return b.append('"').toString();
    }

    private MenuStory() {}
}
