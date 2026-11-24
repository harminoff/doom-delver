package doomdelver.wad2delver;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reads a map in UDMF, the text map format (a TEXTMAP lump), into a {@link DoomMap}.
 *
 * The Doom-format namespaces (doom, heretic, strife, zdoomtranslated) use Doom's line specials, with the
 * tag in arg0. The others (zdoom, hexen, eternity, ...) use parameterised Hexen-style specials, translated
 * by {@link HexenSpecials}. Maps for Heretic, Hexen or Strife keep their layout but not their things,
 * whose numbers mean something else there. Slopes, 3D floors and other port extensions are ignored.
 */
final class Udmf {
    private static final Set<String> DOOM_SPECIALS = new HashSet<>(Arrays.asList("doom", "heretic", "strife", "zdoomtranslated"));
    private static final Set<String> OTHER_GAMES = new HashSet<>(Arrays.asList("heretic", "hexen", "strife"));
    /** Things kept from other games' maps: player starts and teleport destinations mean the same. */
    private static final Set<Integer> KEPT_FROM_OTHER_GAMES = new HashSet<>(Arrays.asList(1, 2, 3, 4, 11, 14));

    static DoomMap read(String mapName, String text) throws IOException {
        Parser p = new Parser(text);
        String namespace = "";
        List<Map<String, Object>> vertices = new ArrayList<>(), lines = new ArrayList<>(), sides = new ArrayList<>(),
                sectors = new ArrayList<>(), things = new ArrayList<>();
        while (true) {
            p.skip();
            if (p.eof()) break;
            String id = p.ident().toLowerCase(Locale.ROOT);
            p.skip();
            if (p.peek() == '{') {
                p.pos++;
                Map<String, Object> block = new HashMap<>();
                while (true) {
                    p.skip();
                    if (p.peek() == '}') {
                        p.pos++;
                        break;
                    }
                    String key = p.ident().toLowerCase(Locale.ROOT);
                    p.expect('=');
                    block.put(key, p.value());
                    p.expect(';');
                }
                switch (id) {
                    case "vertex": vertices.add(block); break;
                    case "linedef": lines.add(block); break;
                    case "sidedef": sides.add(block); break;
                    case "sector": sectors.add(block); break;
                    case "thing": things.add(block); break;
                    default: break; // other blocks (port extensions) aren't needed
                }
            } else {
                p.expect('=');
                Object v = p.value();
                p.expect(';');
                if (id.equals("namespace")) namespace = String.valueOf(v).toLowerCase(Locale.ROOT);
            }
        }

        int[] vx = new int[vertices.size()], vy = new int[vertices.size()];
        for (int i = 0; i < vertices.size(); i++) {
            vx[i] = (int) Math.round(num(vertices.get(i), "x", Double.NaN, "vertex " + i));
            vy[i] = (int) Math.round(num(vertices.get(i), "y", Double.NaN, "vertex " + i));
        }

        boolean doomSpecials = DOOM_SPECIALS.contains(namespace);
        DoomMap.Sector[] sec = new DoomMap.Sector[sectors.size()];
        for (int i = 0; i < sec.length; i++) {
            Map<String, Object> b = sectors.get(i);
            DoomMap.Sector s = new DoomMap.Sector();
            s.floor = (int) Math.round(num(b, "heightfloor", 0, null));
            s.ceiling = (int) Math.round(num(b, "heightceiling", 0, null));
            s.floorFlat = str(b, "texturefloor", "-");
            s.ceilingFlat = str(b, "textureceiling", "-");
            s.light = (int) num(b, "lightlevel", 160, null);
            int special = (int) num(b, "special", 0, null);
            s.special = doomSpecials ? special : HexenSpecials.doomSectorSpecial(special);
            if (num(b, "damageamount", 0, null) > 0) s.special |= 2 << 5; // ZDoom's damage amount: a damaging floor
            if (bool(b, "secret")) s.special |= 0x80;
            s.tag = Math.max(0, (int) num(b, "id", 0, null));
            sec[i] = s;
        }

        DoomMap.Side[] sd = new DoomMap.Side[sides.size()];
        for (int i = 0; i < sd.length; i++) {
            Map<String, Object> b = sides.get(i);
            DoomMap.Side s = new DoomMap.Side();
            s.sector = (int) num(b, "sector", Double.NaN, "sidedef " + i);
            if (s.sector < 0 || s.sector >= sec.length) throw new IOException("Sidedef " + i + " points at missing sector " + s.sector);
            s.xOffset = (int) num(b, "offsetx", 0, null);
            s.yOffset = (int) num(b, "offsety", 0, null);
            s.upper = str(b, "texturetop", "-");
            s.lower = str(b, "texturebottom", "-");
            s.middle = str(b, "texturemiddle", "-");
            sd[i] = s;
        }

        DoomMap.Line[] ld = new DoomMap.Line[lines.size()];
        int[][] args = new int[ld.length][];
        boolean[] use = new boolean[ld.length], player = new boolean[ld.length];
        int[] specials = new int[ld.length];
        for (int i = 0; i < ld.length; i++) {
            Map<String, Object> b = lines.get(i);
            DoomMap.Line l = new DoomMap.Line();
            l.v1 = (int) num(b, "v1", Double.NaN, "linedef " + i);
            l.v2 = (int) num(b, "v2", Double.NaN, "linedef " + i);
            if (l.v1 < 0 || l.v2 < 0 || l.v1 >= vx.length || l.v2 >= vx.length) throw new IOException("Linedef " + i + " points at a missing vertex");
            int front = (int) num(b, "sidefront", Double.NaN, "linedef " + i), back = (int) num(b, "sideback", -1, null);
            l.front = front < 0 || front >= sd.length ? DoomMap.NO_SIDE : front;
            l.back = back < 0 || back >= sd.length ? DoomMap.NO_SIDE : back;
            if (bool(b, "blocking")) l.flags |= 1;
            if (bool(b, "blockmonsters")) l.flags |= 2;
            if (bool(b, "twosided")) l.flags |= 4;
            specials[i] = (int) num(b, "special", 0, null);
            args[i] = new int[5];
            for (int k = 0; k < 5; k++) args[i][k] = (int) num(b, "arg" + k, 0, null);
            use[i] = bool(b, "playeruse") || bool(b, "playeruseback");
            player[i] = use[i] || bool(b, "playercross") || bool(b, "playerpush") || bool(b, "anycross") || bool(b, "impact");
            if (doomSpecials) {
                l.special = specials[i];
                int lineId = (int) num(b, "id", -1, null);
                l.tag = args[i][0] != 0 ? args[i][0] : Math.max(0, lineId); // Doom namespaces keep the tag in arg0
            }
            ld[i] = l;
        }

        boolean otherGame = OTHER_GAMES.contains(namespace);
        List<DoomMap.Thing> th = new ArrayList<>();
        int dropped = 0;
        for (int i = 0; i < things.size(); i++) {
            Map<String, Object> b = things.get(i);
            DoomMap.Thing t = new DoomMap.Thing();
            t.x = (int) Math.round(num(b, "x", Double.NaN, "thing " + i));
            t.y = (int) Math.round(num(b, "y", Double.NaN, "thing " + i));
            t.angle = (int) num(b, "angle", 0, null);
            t.type = (int) num(b, "type", Double.NaN, "thing " + i);
            t.tid = (int) num(b, "id", 0, null);
            int f = 0;
            if (bool(b, "skill1") || bool(b, "skill2")) f |= 1;
            if (bool(b, "skill3")) f |= 2;
            if (bool(b, "skill4") || bool(b, "skill5")) f |= 4;
            if (bool(b, "ambush")) f |= 8;
            if (!bool(b, "single")) f |= 16;
            t.flags = f;
            if (otherGame && !KEPT_FROM_OTHER_GAMES.contains(t.type)) {
                dropped++;
                continue;
            }
            th.add(t);
        }

        DoomMap map = new DoomMap(mapName, vx, vy, ld, sd, sec, th.toArray(new DoomMap.Thing[0]));
        map.format = "UDMF (" + (namespace.isEmpty() ? "no namespace" : namespace) + ")";
        map.thingsForOtherGames = dropped;
        if (!doomSpecials) {
            HexenSpecials hs = new HexenSpecials(map);
            for (int i = 0; i < ld.length; i++) hs.translate(i, specials[i], args[i], use[i], player[i]);
        }
        return map;
    }

    private static double num(Map<String, Object> b, String key, double def, String required) throws IOException {
        Object v = b.get(key);
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof Boolean) return (Boolean) v ? 1 : 0;
        if (v != null) {
            try {
                return Double.parseDouble(v.toString());
            } catch (NumberFormatException ignored) {
                // fall through to the default
            }
        }
        if (required != null && Double.isNaN(def)) throw new IOException(required + " has no " + key);
        return def;
    }

    private static String str(Map<String, Object> b, String key, String def) {
        Object v = b.get(key);
        return v == null ? def : v.toString().toUpperCase(Locale.ROOT);
    }

    private static boolean bool(Map<String, Object> b, String key) {
        Object v = b.get(key);
        return v instanceof Boolean ? (Boolean) v : v instanceof Number && ((Number) v).doubleValue() != 0;
    }

    /** Tokens of the UDMF grammar: identifiers, '=', ';', '{', '}', numbers, quoted strings, true/false. */
    private static final class Parser {
        final String s;
        int pos;

        Parser(String s) {
            this.s = s;
        }

        boolean eof() {
            return pos >= s.length();
        }

        char peek() {
            return pos < s.length() ? s.charAt(pos) : '\0';
        }

        /** Skips whitespace and // and block comments. */
        void skip() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (Character.isWhitespace(c)) {
                    pos++;
                } else if (c == '/' && pos + 1 < s.length() && s.charAt(pos + 1) == '/') {
                    while (pos < s.length() && s.charAt(pos) != '\n') pos++;
                } else if (c == '/' && pos + 1 < s.length() && s.charAt(pos + 1) == '*') {
                    int end = s.indexOf("*/", pos + 2);
                    pos = end < 0 ? s.length() : end + 2;
                } else {
                    return;
                }
            }
        }

        String ident() throws IOException {
            skip();
            int start = pos;
            while (pos < s.length() && (Character.isLetterOrDigit(s.charAt(pos)) || s.charAt(pos) == '_')) pos++;
            if (start == pos) throw error("a name");
            return s.substring(start, pos);
        }

        void expect(char c) throws IOException {
            skip();
            if (peek() != c) throw error("'" + c + "'");
            pos++;
        }

        Object value() throws IOException {
            skip();
            char c = peek();
            if (c == '"') {
                StringBuilder b = new StringBuilder();
                pos++;
                while (pos < s.length() && s.charAt(pos) != '"') {
                    char ch = s.charAt(pos++);
                    if (ch == '\\' && pos < s.length()) ch = s.charAt(pos++);
                    b.append(ch);
                }
                if (pos >= s.length()) throw error("the end of a string");
                pos++;
                return b.toString();
            }
            int start = pos;
            while (pos < s.length() && ";\n\r\t }".indexOf(s.charAt(pos)) < 0) pos++;
            String word = s.substring(start, pos).trim();
            if (word.isEmpty()) throw error("a value");
            if (word.equalsIgnoreCase("true")) return Boolean.TRUE;
            if (word.equalsIgnoreCase("false")) return Boolean.FALSE;
            try {
                String w = word.startsWith("+") ? word.substring(1) : word;
                if (w.startsWith("0x") || w.startsWith("0X")) return (double) Long.parseLong(w.substring(2), 16);
                if (w.startsWith("-0x") || w.startsWith("-0X")) return (double) -Long.parseLong(w.substring(3), 16);
                return Double.parseDouble(w);
            } catch (NumberFormatException ex) {
                return word; // a bare word: keep it as text
            }
        }

        private IOException error(String expected) {
            int line = 1;
            for (int i = 0; i < Math.min(pos, s.length()); i++) if (s.charAt(i) == '\n') line++;
            return new IOException("TEXTMAP line " + line + ": expected " + expected);
        }
    }

    private Udmf() {}
}
