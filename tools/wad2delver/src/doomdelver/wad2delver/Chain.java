package doomdelver.wad2delver;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which map a map's exits lead to, by Doom's rules: MAPxx runs to MAP30 with secret maps 31 and 32 off
 * MAP15, and ExMy runs to ExM8 with the secret map ExM9. Maps named any other way follow the order they
 * have in the WAD. Null where the game would end.
 */
final class Chain {
    private static final Pattern MAP = Pattern.compile("MAP(\\d\\d)");
    private static final Pattern EPISODE = Pattern.compile("E(\\d)M(\\d)");
    /** The map each episode's secret map returns to, by episode number. */
    private static final int[] AFTER_SECRET = {0, 4, 6, 7, 3};

    private Chain() {
    }

    /** The map after {@code name} by its normal exit, or null. */
    static String next(String name, List<String> inWad) {
        String n = name.toUpperCase(Locale.ROOT);
        Matcher m = MAP.matcher(n);
        if (m.matches()) {
            int k = Integer.parseInt(m.group(1));
            if (k == 31 || k == 32) return "MAP16";
            return k >= 30 ? null : String.format("MAP%02d", k + 1);
        }
        m = EPISODE.matcher(n);
        if (m.matches()) {
            int e = Integer.parseInt(m.group(1)), k = Integer.parseInt(m.group(2));
            if (k == 9) return e < AFTER_SECRET.length ? "E" + e + "M" + AFTER_SECRET[e] : null;
            return k >= 8 ? null : "E" + e + "M" + (k + 1);
        }
        for (int i = 0; i + 1 < inWad.size(); i++) {
            if (inWad.get(i).equalsIgnoreCase(name)) return inWad.get(i + 1);
        }
        return null;
    }

    /** The map after {@code name} by its secret exit; the normal one where Doom has no secret map there. */
    static String secret(String name, List<String> inWad) {
        String n = name.toUpperCase(Locale.ROOT);
        if (n.equals("MAP15")) return "MAP31";
        if (n.equals("MAP31")) return "MAP32";
        Matcher m = EPISODE.matcher(n);
        if (m.matches() && !m.group(2).equals("9")) return "E" + m.group(1) + "M9";
        return next(name, inWad);
    }
}
