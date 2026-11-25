package doomdelver.wad2delver;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A map's own name ("Hangar", not "E1M1"): from the WAD if it says (a MAPINFO-style lump), or, for the
 * Doom games' own WADs, from the names those games give their maps.
 */
final class MapNames {
    private static final String[][] DOOM = {
            {"Hangar", "Nuclear Plant", "Toxin Refinery", "Command Control", "Phobos Lab", "Central Processing", "Computer Station", "Phobos Anomaly", "Military Base"},
            {"Deimos Anomaly", "Containment Area", "Refinery", "Deimos Lab", "Command Center", "Halls of the Damned", "Spawning Vats", "Tower of Babel", "Fortress of Mystery"},
            {"Hell Keep", "Slough of Despair", "Pandemonium", "House of Pain", "Unholy Cathedral", "Mt. Erebus", "Limbo", "Dis", "Warrens"},
            {"Hell Beneath", "Perfect Hatred", "Sever the Wicked", "Unruly Evil", "They Will Repent", "Against Thee Wickedly", "And Hell Followed", "Unto the Cruel", "Fear"}};
    private static final String[] DOOM2 = {"Entryway", "Underhalls", "The Gantlet", "The Focus", "The Waste Tunnels", "The Crusher", "Dead Simple",
            "Tricks and Traps", "The Pit", "Refueling Base", "'O' of Destruction!", "The Factory", "Downtown", "The Inmost Dens", "Industrial Zone",
            "Suburbs", "Tenements", "The Courtyard", "The Citadel", "Gotcha!", "Nirvana", "The Catacombs", "Barrels o' Fun", "The Chasm", "Bloodfalls",
            "The Abandoned Mines", "Monster Condo", "The Spirit World", "The Living End", "Icon of Sin", "Wolfenstein", "Grosse"};
    /** Games whose own WADs use Doom's map numbers for other maps. */
    private static final String[] OTHER_GAMES = {"tnt", "plutonia", "freedoom", "freedm", "heretic", "hexen", "strife", "chex", "hacx"};

    private MapNames() {
    }

    /** The map's name, or null if it isn't known. */
    static String of(Wad wad, String fileName, String map) {
        String m = map.toUpperCase(Locale.ROOT);
        for (String lump : new String[] {"UMAPINFO", "ZMAPINFO", "MAPINFO"}) {
            int at = wad.indexOf(lump, 0);
            if (at < 0) continue;
            ByteBuffer b = wad.lumpData(at);
            byte[] raw = new byte[b.remaining()];
            b.get(raw);
            String text = new String(raw, StandardCharsets.ISO_8859_1);
            // map MAP01 "Name"   (but not: map MAP01 lookup "HUSTR_1")
            Matcher old = Pattern.compile("(?im)^\\s*map\\s+" + Pattern.quote(m) + "\\s+\"([^\"]+)\"").matcher(text);
            if (old.find() && !old.group(1).trim().isEmpty()) return old.group(1).trim();
            // MAP MAP01 { levelname = "Name" ... }
            Matcher block = Pattern.compile("(?is)\\bmap\\s+" + Pattern.quote(m) + "\\s*\\{([^}]*)\\}").matcher(text);
            if (block.find()) {
                Matcher name = Pattern.compile("(?i)levelname\\s*=\\s*\"([^\"]+)\"").matcher(block.group(1));
                if (name.find() && !name.group(1).trim().isEmpty()) return name.group(1).trim();
            }
        }
        // A game's own WAD says so in its header. Some copies say otherwise, so one that holds a whole game
        // (its colours, its textures, its status bar, well over a thousand lumps) counts as well.
        boolean game = wad.isIwad() || (wad.lumps.size() >= 1000 && wad.indexOf("PLAYPAL", 0) >= 0
                && wad.indexOf("TEXTURE1", 0) >= 0 && wad.indexOf("STBAR", 0) >= 0);
        if (!game) return null;
        String file = fileName.toLowerCase(Locale.ROOT);
        for (String other : OTHER_GAMES) if (file.contains(other)) return null;
        if (m.matches("E[1-4]M[1-9]")) return DOOM[m.charAt(1) - '1'][m.charAt(3) - '1'];
        if (m.matches("MAP\\d\\d")) {
            int n = Integer.parseInt(m.substring(3));
            if (n >= 1 && n <= DOOM2.length) return DOOM2[n - 1];
        }
        return null;
    }
}
