package doomdelver.wad2delver;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * What Doom's wall textures and flats become in Delver.
 *
 * Doom names are used only to sort a surface into a material (metal panels, brick, rock, wood, water, ...);
 * each material is drawn with one of Delver's own textures, or with the mod's liquid textures
 * ({@value #MOD_ATLAS} atlas: original art in mod/DoomDelver/doomdelver-textures.png, with its liquid
 * behaviour in data/tiles.dat). No Doom art is used. Names that match no rule fall back to stone and are
 * reported, so the table can grow.
 */
final class Textures {
    /** The mod's own texture atlas (data/walltextures.dat). */
    static final String MOD_ATLAS = "doomdelver";

    /** One Delver texture: an atlas from walltextures.dat and an index in it. */
    static final class Tex {
        final String material, atlas;
        final byte index;

        Tex(String material, String atlas, int index) {
            this.material = material;
            this.atlas = atlas;
            this.index = (byte) index;
        }

        @Override
        public String toString() {
            return material + " (" + atlas + " " + index + ")";
        }
    }

    enum Liquid { NONE, WATER, LAVA, SLIME, BLOOD }

    // ---------------------------------------------------------------- wall materials

    static final Tex METAL = new Tex("metal panels", "dungeon", 4);
    static final Tex TRIM = new Tex("metal trim", "dungeon", 18);
    static final Tex COMPUTER = new Tex("computer panels", "dungeon", 11);
    static final Tex DOOR = new Tex("doors", "dungeon", 5);
    static final Tex STONE = new Tex("grey stone", "t1", 0);
    static final Tex GREEN_STONE = new Tex("green stone", "sewer", 0);
    static final Tex VINES = new Tex("stone with vines", "sewer", 3);
    static final Tex MARBLE = new Tex("marble", "t1", 30);
    static final Tex BRICK = new Tex("brick", "dungeon", 8);
    static final Tex BIG_BRICK = new Tex("large brick", "dungeon", 15);
    static final Tex BROWN = new Tex("brown stone", "sewer", 14);
    static final Tex RUST = new Tex("rusted metal", "temple", 11);
    static final Tex GREEN_PANEL = new Tex("green stone panels", "sewer", 1);
    static final Tex WOOD = new Tex("wood", "room", 8);
    static final Tex WOOD_PANEL = new Tex("wood panelling", "room", 12);
    static final Tex BOOKS = new Tex("bookshelves", "room", 0);
    static final Tex CRATE = new Tex("crates", "room", 11);
    static final Tex ROCK = new Tex("grey rock", "cave", 0);
    static final Tex RED_ROCK = new Tex("red rock", "cave", 8);
    static final Tex HELLFIRE = new Tex("burning rock", "temple", 13);
    static final Tex FLESH = new Tex("dark stone (flesh)", "temple", 8);
    static final Tex BLUE_STONE = new Tex("blue stone", "cold", 2);
    static final Tex WATERFALL = new Tex("waterfall", "t1", 26);
    static final Tex SLIMEFALL = new Tex("slime fall", MOD_ATLAS, 2);
    static final Tex BLOODFALL = new Tex("blood fall", MOD_ATLAS, 6);

    // ---------------------------------------------------------------- flat materials

    static final Tex METAL_FLOOR = new Tex("metal plates", "cold", 12);
    static final Tex TILE_FLOOR = new Tex("tiles", "t1", 22);
    static final Tex TECH_CEILING = new Tex("dark metal", "cold", 15);
    static final Tex GATE = new Tex("teleporter pad", "temple", 5);
    static final Tex STONE_FLOOR = new Tex("stone slabs", "t1", 17);
    static final Tex DIRT = new Tex("dirt", "t1", 1);
    static final Tex RED_ROCK_FLOOR = new Tex("red rock", "cave", 8);
    static final Tex ROCK_FLOOR = new Tex("grey rock", "cave", 0);
    static final Tex WOOD_FLOOR = new Tex("wood planks", "t1", 13);
    static final Tex CARPET = new Tex("carpet", "t1", 21);
    static final Tex BLUE_CARPET = new Tex("blue carpet", "cold", 7);
    static final Tex LIGHT_PANEL = new Tex("light panel", "cold", 13);
    static final Tex DARK_CEILING = new Tex("dark panels", "temple", 8);
    static final Tex MARBLE_FLOOR = new Tex("marble", "t1", 30);
    static final Tex GRASS = new Tex("grass", "t1", 27);
    static final Tex CRATE_TOP = new Tex("crate tops", "room", 10);
    /** Delver's sky texture: a ceiling with it isn't drawn, so the level's sky shows. */
    static final Tex SKY = new Tex("sky", "t1", 36);

    static final Tex WATER = new Tex("water", "t1", 3);
    static final Tex LAVA = new Tex("lava (hurts)", "t1", 24);
    static final Tex SLIME_HURTS = new Tex("slime (hurts)", MOD_ATLAS, 0);
    static final Tex SLIME = new Tex("slime", MOD_ATLAS, 1);
    static final Tex BLOOD_HURTS = new Tex("blood (hurts)", MOD_ATLAS, 4);
    static final Tex BLOOD = new Tex("blood", MOD_ATLAS, 5);

    private static final class Rule {
        final Pattern pattern;
        final Tex tex;

        Rule(String regex, Tex tex) {
            this.pattern = Pattern.compile(regex);
            this.tex = tex;
        }
    }

    // First match wins. Patterns are matched against the start of the name.
    private static final List<Rule> WALL_RULES = new ArrayList<>();
    private static final List<Rule> FLAT_RULES = new ArrayList<>();

    private static void wall(String regex, Tex tex) {
        WALL_RULES.add(new Rule(regex, tex));
    }

    private static void flat(String regex, Tex tex) {
        FLAT_RULES.add(new Rule(regex, tex));
    }

    static {
        // OTEX, the texture pack many modern maps use: O + category for walls, 0 (zero) + category for flats.
        wall("OBLOD|OFALLB", BLOODFALL);
        wall("OFALLL|OLAVA|OHELL", HELLFIRE);
        wall("OFALLN|OFALLS|ONUKE|OSLIM", SLIMEFALL);
        wall("OFALL|OWATR", WATERFALL);
        wall("OBRCK", BRICK);
        wall("OWOOD", WOOD);
        wall("OMRBL", MARBLE);
        wall("OBONE|OSKIN", FLESH);
        wall("OBOOK", BOOKS);
        wall("OCRAT", CRATE);
        wall("ODOOR", DOOR);
        wall("OSWTCH|OFENC|OPIPE|OKEYS", TRIM);
        wall("OBKMT|OMETL|OTECH", METAL);
        wall("OROCK", ROCK);
        wall("OSTON|OCONC", STONE);
        flat("0BLOD", BLOOD);
        flat("0LAVA", LAVA);
        flat("0NUKE|0SLIM", SLIME);
        flat("0WATR", WATER);
        flat("0HELL", RED_ROCK_FLOOR);
        flat("0BRCK", BRICK);
        flat("0WOOD", WOOD_FLOOR);
        flat("0MRBL", MARBLE_FLOOR);
        flat("0BONE|0SKIN", FLESH);
        flat("0DMND|0METL|0TECH", METAL_FLOOR);
        flat("0GRSS", GRASS);
        flat("0DIRT", DIRT);
        flat("0ROCK", ROCK_FLOOR);
        flat("0TILE", TILE_FLOOR);
        flat("0STON|0CONC", STONE_FLOOR);

        // Names whose colour matters more than the family their first letters put them in.
        wall("BROWNGRN", GREEN_STONE);              // dark green-brown, not brown
        wall("TEKGREN", GREEN_PANEL);               // green tech panels
        wall("COMPBLUE|LITEBLU", BLUE_STONE);
        wall("NUKE24", SLIMEFALL);                  // the glowing strip along a nukage bank
        wall("METAL|BRONZE", RUST);                 // Doom's METAL walls are rust brown, as is bronze
        wall("GRAY|ICKWALL", STONE);                // grey concrete
        wall("TEKWALL", COMPUTER);                  // dark circuitry
        wall("REDWALL", FLESH);                     // plain hell red
        wall("NUKESLAD|NUKEPOIS", BROWN);           // brown slats with slime
        wall("CEMPOIS", STONE);
        wall("AASTINKY", METAL);
        wall("BLUE", BLUE_STONE);                   // the blue switch, once its SW1/SW2 is off
        wall("WFALL", WATERFALL);
        wall("SFALL", SLIMEFALL);
        wall("BFALL", BLOODFALL);
        wall("FIRE|SP_HOT|HOT|CRACKLE|LAVA", HELLFIRE);
        wall("SKIN|SKSNAKE|SKSPINE|SLOPPY|SP_FACE|SP_DUDE|SKULWAL|ZZZFACE|BLODGR|BLODRIP|GSTFONT", FLESH);
        wall("ZZWOLF|ZDOOR|ZELDOOR", BLUE_STONE);
        wall("CRAT", CRATE);
        wall("PANBOOK|BOOK", BOOKS);
        wall("PAN|WOODMET|WOODVERT", WOOD_PANEL);
        wall("WOOD|WD", WOOD);
        wall("DOORTRAK|DOORSTOP", TRIM);
        wall("DOOR|BIGDOOR|SPCDOOR|EXITDOOR", DOOR);
        wall("COM|PLANET|SPACEW", COMPUTER);
        wall("SUPPORT|PIPE|LITE|STEP|PLAT|NUKEDGE|MIDGRATE|MIDBARS|EXIT|TEKLITE", TRIM);
        wall(".*VINE", VINES);
        wall("MET|SHAWN|SILVER|STAR|STRTN|TEK|ICK", METAL);
        wall("GST|GARG|LION|SATYR", GREEN_STONE);
        wall("MARB|DEM", MARBLE);
        wall("BIGBRIK", BIG_BRICK);
        wall("BRICK|BRIK|BRCOM", BRICK);
        wall("BROWN|BRN|STUCCO|SLAD|DIRT", BROWN);
        wall("TANROCK|ROCKRED|SP_ROCK|RROCK", RED_ROCK);
        wall("ROCK|ASHWALL|ASH|ZIMMER|ZIM|AASHITTY|MOSS", ROCK);
        wall("STON|STONE|CEMENT|CMT|BSTONE|MODWALL|MOD", STONE);

        flat("F_SKY", SKY);
        flat("FWATER|SWATER|WATER", WATER);
        flat("LAVA", LAVA);
        flat("NUKAGE|SLIME0[1-8]", SLIME);
        flat("BLOOD", BLOOD);
        flat("GATE", GATE);
        flat("CRATOP", CRATE_TOP);
        flat("GRASS", GRASS);
        flat("FLAT14$", BLUE_CARPET);
        flat("FLOOR5", DIRT);                        // brown plates, where FLOOR4 is grey ones
        flat("TLITE|GRNLITE|FLAT2$|FLAT17|FLAT22", LIGHT_PANEL); // lights set in a ceiling or floor
        flat("CEIL5|CEIL1_1", DARK_CEILING);         // dark brown ceilings
        flat("FLAT5_[125]$|FLAT5$", WOOD_FLOOR);
        flat("FLAT5_3$", CARPET);
        flat("FLOOR7_2$|DEM1", MARBLE_FLOOR);
        flat("RROCK|SLIME09|SLIME1[0-2]", RED_ROCK_FLOOR);
        flat("GRNROCK|MFLR8_3|SLIME13", ROCK_FLOOR);
        flat("FLOOR7_1$|FLOOR3_3$|FLAT10$|MFLR8_[24]$|FLAT5_6$|FLOOR6_2$", DIRT);
        flat("FLAT5_[478]$|MFLR8_1$|FLOOR6_1$", STONE_FLOOR);
        flat("CEIL|FLAT23", TECH_CEILING);
        flat("FLOOR4|FLAT20|FLAT9$|FLAT4$|FLAT18|FLAT19|STEP|SFLR|PLAT|SLIME1[4-6]", METAL_FLOOR);
        flat("FLOOR0|FLOOR1|FLAT1|FLAT3$|FLAT8$|COMP|CONS", TILE_FLOOR);
    }

    /** True when the name matches no rule and gets the default. */
    static boolean known(String name, boolean isFlat) {
        return lookup(name, isFlat) != null;
    }

    /**
     * A name looked up as a wall texture or a flat, then in the other table: GZDoom maps may put wall
     * textures on floors and flats on walls. Null if neither knows it.
     */
    private static Tex lookup(String name, boolean isFlat) {
        Tex t = match(isFlat ? FLAT_RULES : WALL_RULES, strip(name, isFlat));
        return t != null ? t : match(isFlat ? WALL_RULES : FLAT_RULES, strip(name, !isFlat));
    }

    /** Delver texture for a Doom wall texture name (a switch counts as the wall it is set in). */
    static Tex wall(String name) {
        Tex t = lookup(name, false);
        return t != null ? t : STONE;
    }

    /**
     * Delver texture for a Doom flat. Liquids that hurt in Doom (the sector has a damage special) use the
     * mod's hurting variant; Delver's water never hurts and its lava always does.
     */
    static Tex flat(String name, boolean hurts) {
        Tex t = lookup(name, true);
        if (t == null) return STONE_FLOOR;
        if (t == SLIME && hurts) return SLIME_HURTS;
        if (t == BLOOD && hurts) return BLOOD_HURTS;
        return t;
    }

    static Liquid liquid(String flat) {
        Tex t = lookup(flat, true);
        if (t == WATER) return Liquid.WATER;
        if (t == LAVA) return Liquid.LAVA;
        if (t == SLIME) return Liquid.SLIME;
        if (t == BLOOD) return Liquid.BLOOD;
        return Liquid.NONE;
    }

    static boolean isSky(String flat) {
        return flat != null && flat.startsWith("F_SKY");
    }

    /** Doom sector specials that damage a player standing on the floor. */
    static boolean damaging(int sectorSpecial) {
        int s = sectorSpecial & 0x1F; // Boom keeps the vanilla special in the low bits
        return s == 4 || s == 5 || s == 7 || s == 11 || s == 16 || ((sectorSpecial >> 5) & 3) != 0; // or Boom's damage bits
    }

    /** A secret sector: Doom's special 9, or Boom's secret bit. */
    static boolean secret(int sectorSpecial) {
        return (sectorSpecial & 0x1F) == 9 || (sectorSpecial & 0x80) != 0;
    }

    /** Doom's special 11: a damaging floor that ends the level when the player is nearly dead. */
    static boolean endsLevel(int sectorSpecial) {
        return (sectorSpecial & 0x1F) == 11;
    }

    /** No texture on that part of a sidedef. */
    static boolean empty(String name) {
        return name == null || name.isEmpty() || name.equals("-");
    }

    private static String strip(String name, boolean isFlat) {
        String n = name == null ? "" : name.toUpperCase(java.util.Locale.ROOT);
        // Switches are named SW1<wall>/SW2<wall>: sort them by the wall they're set in.
        if (!isFlat && (n.startsWith("SW1") || n.startsWith("SW2"))) n = n.substring(3);
        return n;
    }

    private static Tex match(List<Rule> rules, String name) {
        for (Rule r : rules) if (r.pattern.matcher(name).lookingAt()) return r.tex;
        return null;
    }

    private Textures() {}
}
