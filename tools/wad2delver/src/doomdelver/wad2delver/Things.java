package doomdelver.wad2delver;

import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.ItemSpawner;
import com.interrupt.dungeoneer.entities.MonsterSpawner;
import com.interrupt.dungeoneer.entities.Prefab;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What each Doom thing becomes in Delver, using Delver's own content plus the Workshop mods listed in
 * {@link RequiredMods}:
 * <ul>
 *   <li>monsters become a {@link MonsterSpawner}. Most name one of the mod's monsters (theme {@value #MONSTER_THEME}
 *       in mod/DoomDelver/data/monsters.dat: copies of Delver monsters with stats retuned for a level-1 player,
 *       since Delver's own sewer, undead and boss monsters start at levels 3, 5 and 7). A few name a monster
 *       from the Enemy Pack Mod that fits better;</li>
 *   <li>weapons and ammo become a {@link Prefab} of the mod's guns and ammo stacks (category {@value #CATEGORY}
 *       in mod/DoomDelver/data/entities.dat, built on Delver's Gun item and drawn with the Guns! mod's art);</li>
 *   <li>health, armor and power-ups become an {@link ItemSpawner} for a Delver item;</li>
 *   <li>decorations become a {@link Prefab} of a Delver set piece (rocks, braziers, trees, columns, bones).</li>
 * </ul>
 * Spawners and prefabs create the real entity when the level starts, so monsters and random items are
 * scaled to the player's level by the game itself, and tuning monsters.dat or entities.dat needs no reconversion.
 */
final class Things {
    /** Entity category of the mod's guns and ammo in data/entities.dat. */
    static final String CATEGORY = "Doom Delver";
    /** Monster theme of the mod's monsters in data/monsters.dat. */
    static final String MONSTER_THEME = "DOOMDELVER";
    /**
     * Monster theme, in a My Maps mod's data/monsters.dat, of numbered copies of the boss monsters ("BARON 1",
     * "BARON 2", ...): each leaves a marker of its own as it dies, which is how a map knows they are all dead
     * (see {@link BossCopies}).
     */
    static final String BOSS_THEME = "DOOMDELVER BOSS";
    static final String MANCUBUS = "MANCUBUS";
    /** How many numbered copies of each boss there are: a map with more of one kind counts them as before. */
    static final int MAX_BOSS_COPIES = 24;

    /** The monster a Doom boss type is, by the name its copies are made from; null if it isn't one. */
    static String bossBase(int type) {
        switch (type) {
            case 3003: return "BARON";
            case 16: return "CYBERDEMON";
            case 7: return "SPIDER MASTERMIND";
            case 68: return "ARACHNOTRON";
            case 67: return MANCUBUS;
            default: return null;
        }
    }

    static String bossCopy(String base, int n) {
        return base + " " + n;
    }

    /** The n-th boss of a type in its map, as the n-th copy of its monster (see {@link #BOSS_THEME}). */
    static Entity boss(int type, int n, float x, float y, float z) {
        MonsterSpawner s = new MonsterSpawner();
        s.monsterTheme = BOSS_THEME;
        s.monsterName = bossCopy(bossBase(type), n);
        s.placeOnFloor = true;
        s.spawnRadius = 0.2f;
        s.x = x;
        s.y = y;
        s.z = z;
        return s;
    }

    enum Kind { MONSTER, WEAPON, AMMO, HEALTH, ARMOR, POWERUP, OBSTACLE, DECORATION }

    static final class Mapping {
        final int type;
        final String doomName;
        final Kind kind;
        final String delver; // short description of the Delver side, for reports and docs
        private final Factory factory;
        /** Blocks movement in Delver (set pieces and barrels that stand on the floor). */
        boolean solid;
        /**
         * Too wide for a one-tile corridor: placed only where all eight neighbouring tiles are open, else
         * {@link #tight} is used instead (or nothing, if that is null).
         */
        boolean bulky;
        Mapping tight;
        /** Hangs from the ceiling: placed at ceiling height, and left out under a sky or a low ceiling. */
        boolean hangs;

        Mapping(int type, String doomName, Kind kind, String delver, Factory factory) {
            this.type = type;
            this.doomName = doomName;
            this.kind = kind;
            this.delver = delver;
            this.factory = factory;
        }

        Entity make(float x, float y, float z) {
            Entity e = factory.make();
            e.x = x;
            e.y = y;
            e.z = z;
            return e;
        }
    }

    interface Factory {
        Entity make();
    }

    static {
        Offline.init(); // entity constructors may touch the game's string table
    }

    private static final Map<Integer, Mapping> TABLE = new HashMap<>();

    /** Thing types handled elsewhere (player starts, teleport destinations) or meaningless in single player. */
    static final Set<Integer> MARKERS = new HashSet<>();
    /**
     * Editor-only things of ZDoom-based ports, common in UDMF and Hexen-format maps: map spots and teleport
     * destinations, sound and sector effects, polyobject anchors, slope and camera things. They place
     * nothing in the world.
     */
    static boolean editorOnly(int type) {
        return (type >= 9000 && type <= 9049) || (type >= 9071 && type <= 9999) || (type >= 1400 && type <= 1411)
                || (type >= 14001 && type <= 14999) || type == 32000;
    }

    /** Key cards and skulls: locked doors are converted as open doors, so keys are not needed. */
    static final Set<Integer> KEYS = new HashSet<>();
    /** Things skipped as too small to matter. Empty now: health and armor bonuses are small pickups of their own. */
    static final Set<Integer> BONUSES = new HashSet<>();

    static {
        for (int t : new int[] {1, 2, 3, 4, 11, 14, 87, 88, 89}) MARKERS.add(t);
        for (int t : new int[] {5, 6, 13, 38, 39, 40}) KEYS.add(t);

        // Monsters: the mod's own set in data/monsters.dat (theme DOOMDELVER). Each is a copy of a Delver
        // monster (the one named here) with stats retuned for a level-1 player; see that file to rebalance.
        monster(3004, "zombieman", "ZOMBIEMAN", "zombie");
        monster(9, "shotgun guy", "SHOTGUN GUY", "mage");
        monster(65, "chaingunner", "CHAINGUNNER", "skeleton mage");
        monster(84, "SS soldier", "SS SOLDIER", "thief");
        monster(3001, "imp", "IMP", "goblin");
        monster(3006, "lost soul", "LOST SOUL", "animated skull");
        monster(3002, "demon", "DEMON", "spider");
        monster(3005, "cacodemon", "CACODEMON", "eye");
        monster(71, "pain elemental", "PAIN ELEMENTAL", "eye");
        monster(3003, "baron of hell", "BARON", "goblin warrior");
        monster(66, "revenant", "REVENANT", "skeleton");
        monster(68, "arachnotron", "ARACHNOTRON", "spider");
        // From the Enemy Pack Mod (a required mod), used as they are: level-1 monsters with their own stats.
        workshopMonster(69, "hell knight", "DUNGEON", "ARMORED KNIGHT");
        workshopMonster(58, "spectre", "CAVE", "GHOSTLY ZOMBIE THUG");  // see-through, like Doom's spectre
        workshopMonster(67, "mancubus", "DUNGEON", "ZOMBIE THUG");
        monster(64, "arch-vile", "ARCH-VILE", "skeleton mage");
        monster(16, "cyberdemon", "CYBERDEMON", "lich");
        monster(7, "spider mastermind", "SPIDER MASTERMIND", "lich");

        // Weapons and ammo: the mod's guns (entities.dat, category "Doom Delver").
        prefab(2001, "shotgun", Kind.WEAPON, "Shotgun");
        prefab(82, "super shotgun", Kind.WEAPON, "Double Shotgun");
        prefab(2002, "chaingun", Kind.WEAPON, "Chaingun");
        prefab(2003, "rocket launcher", Kind.WEAPON, "Rocket Launcher");
        prefab(2004, "plasma rifle", Kind.WEAPON, "Plasma Gun");
        prefab(2006, "BFG", Kind.WEAPON, "Storm Cannon");
        prefab(2007, "clip", Kind.AMMO, "Bullets");
        prefab(2048, "box of bullets", Kind.AMMO, "Box of Bullets");
        prefab(2008, "shells", Kind.AMMO, "Shells");
        prefab(2049, "box of shells", Kind.AMMO, "Box of Shells");
        prefab(2010, "rocket", Kind.AMMO, "Rocket");
        prefab(2046, "box of rockets", Kind.AMMO, "Box of Rockets");
        prefab(2047, "cell", Kind.AMMO, "Cell");
        prefab(17, "cell pack", Kind.AMMO, "Cell Pack");
        prefab(8, "backpack", Kind.AMMO, "Box of Bullets,Box of Shells"); // a Prefab name list picks one at random
        // The mod has no chainsaw, and its item pool (data/doomdelver-items.dat) has only guns: a random one of them.
        item(2005, "chainsaw", Kind.WEAPON, ItemSpawner.ItemType.ranged, null, Item.ItemCondition.normal);

        // Health, armor and power-ups: Delver items. Food heals over time; scrolls of health heal at once.
        item(2011, "stimpack", Kind.HEALTH, ItemSpawner.ItemType.food, null, Item.ItemCondition.normal);
        item(2012, "medikit", Kind.HEALTH, ItemSpawner.ItemType.food, "Steak", Item.ItemCondition.normal);
        item(2013, "soulsphere", Kind.HEALTH, ItemSpawner.ItemType.scrolls, "Scroll of Greater Health", Item.ItemCondition.normal);
        item(83, "megasphere", Kind.HEALTH, ItemSpawner.ItemType.scrolls, "Scroll of Greater Health", Item.ItemCondition.normal);
        // Doom scatters these by the dozen. They are the mod's own small food items (data/entities.dat):
        // press Use on one and it is eaten on the spot, for a little health. Delver has no armour points,
        // so the armor bonus does the same. They used to be single gold coins, which did nothing here.
        prefab(2014, "health bonus", Kind.HEALTH, "Health Bonus");
        prefab(2015, "armor bonus", Kind.ARMOR, "Armor Bonus");
        item(2018, "green armor", Kind.ARMOR, ItemSpawner.ItemType.armor, null, Item.ItemCondition.normal);
        item(2019, "blue armor", Kind.ARMOR, ItemSpawner.ItemType.armor, null, Item.ItemCondition.excellent);
        // Doom's berserk heals; its punch has no counterpart here (the pool has no melee weapons).
        item(2023, "berserk", Kind.POWERUP, ItemSpawner.ItemType.scrolls, "Scroll of Health", Item.ItemCondition.normal);
        // The other power-ups are the mod's own scrolls (data/entities.dat), each named for what it is in Doom
        // and carrying one of the game's timed effects, so they work as mod data alone: read one and nothing
        // hurts for half a minute, or the whole map is known. With the mod's code they are used as they are
        // walked onto, the suit protects from floors only and the goggles light the level (see the README's
        // "Power-ups"). Without it the suit stops every physical hurt and the goggles do nothing.
        prefab(2022, "invulnerability", Kind.POWERUP, "Invulnerability");
        prefab(2024, "partial invisibility", Kind.POWERUP, "Partial Invisibility");
        prefab(2025, "radiation suit", Kind.POWERUP, "Radiation Suit");
        prefab(2026, "computer map", Kind.POWERUP, "Computer Map");
        prefab(2045, "light goggles", Kind.POWERUP, "Light Goggles");

        // Obstacles.
        // Doom's barrel explodes. The mod's own (data/entities.dat) is the game's barrel, which leaves an explosion when it breaks.
        Mapping barrel = new Mapping(2035, "barrel", Kind.OBSTACLE, CATEGORY + "/Explosive Barrel", () -> new Prefab(CATEGORY, "Explosive Barrel"));
        barrel.solid = true;
        put(barrel);

        // Decorations: Delver set pieces. Solid in Doom (lamps, columns, trees, rocks) stays solid here.
        for (int t : new int[] {85, 86, 2028, 35, 44, 45, 46, 55, 56, 57, 70}) {
            // Lamps and torches: a lit brazier (0.75 tiles wide), or a glowing crystal (0.4) where space is tight.
            Mapping m = decoration(t, lightName(t), "Generator", "Temple Brazier", true);
            m.bulky = true;
            m.tight = new Mapping(t, lightName(t), Kind.DECORATION, "Lights/Crystal", () -> new Prefab("Lights", "Crystal"));
            m.tight.solid = true;
        }
        decoration(34, "candle", "Clutter", "Candle_1", false);
        for (int t : new int[] {30, 32, 48}) decoration(t, pillarName(t), "Architecture Meshes", "Large Column", true);
        for (int t : new int[] {31, 33, 36, 37}) decoration(t, pillarName(t), "Architecture Meshes", "Small Column", true);
        decoration(54, "big tree", "Misc Meshes", "Tree", true);
        decoration(43, "burnt tree", "Misc Meshes", "Tree_Pine", true);
        decoration(47, "stalagmite", "Misc Meshes", "Rock Debris", true).bulky = true; // a tile wide: open areas only
        for (int t : new int[] {25, 26, 27, 28, 41, 42}) decoration(t, "skull pole or totem", "Misc Meshes", "Obelisk", true);
        for (int t : new int[] {10, 12, 15, 18, 19, 20, 21, 22, 23}) decoration(t, "corpse", "Clutter", "Skeleton", false);
        for (int t : new int[] {24, 79, 80, 81}) decoration(t, "pool of blood", "Clutter", "Bones_1,Bones_2", false);
        decoration(29, "pile of skulls", "Clutter", "Skull", false);
        // Doom's hanging bodies and limbs: the game's hanging chains (their meshes hang down from their origin).
        for (int t : new int[] {49, 50, 51, 52, 53, 59, 60, 61, 62, 63, 73, 74, 75, 76, 77, 78}) {
            decoration(t, "hanging body", "Decorations", "Hanging_Chain_1,Hanging_Chain_2,Hanging_Chain_3,Hanging_Chain_4", false).hangs = true;
        }
    }

    private static String lightName(int type) {
        switch (type) {
            case 85: return "tall tech lamp";
            case 86: return "short tech lamp";
            case 2028: return "floor lamp";
            case 35: return "candelabra";
            case 44: case 45: case 46: return "tall torch";
            case 55: case 56: case 57: return "short torch";
            default: return "burning barrel";
        }
    }

    private static String pillarName(int type) {
        switch (type) {
            case 48: return "tech column";
            case 30: case 32: return "tall pillar";
            default: return "short pillar";
        }
    }

    /** Doom's sprite for a decoration that stands on the floor, by thing type. */
    static final Map<Integer, String> DECOR_SPRITES = new HashMap<>();
    /** Doom's sprite for one that hangs from the ceiling (see Art.hanging); without it, the game's chains. */
    static final Map<Integer, String> HANGING_SPRITES = new HashMap<>();
    /** Decorations that give light, and its colour. */
    private static final Map<Integer, float[]> LAMPS = new HashMap<>();

    static {
        Object[] pairs = {2028, "COLUA0", 85, "TLMPA0", 86, "TLP2A0", 34, "CANDA0", 35, "CBRAA0", 44, "TBLUA0", 45, "TGRNA0", 46, "TREDA0",
                55, "SMBTA0", 56, "SMGTA0", 57, "SMRTA0", 70, "FCANA0", 48, "ELECA0", 30, "COL1A0", 31, "COL2A0", 32, "COL3A0", 33, "COL4A0",
                36, "COL5A0", 37, "COL6A0", 54, "TRE2A0", 43, "TRE1A0", 47, "SMITA0", 25, "POL1A0", 26, "POL6A0", 27, "POL4A0", 28, "POL2A0",
                29, "POL3A0", 41, "CEYEA0", 42, "FSKUA0", 10, "PLAYW0", 12, "PLAYW0", 15, "PLAYN0", 18, "POSSL0", 19, "SPOSL0", 20, "TROOM0",
                21, "SARGN0", 22, "HEADL0", 24, "POL5A0", 79, "POB1A0", 80, "POB2A0", 81, "BRS1A0"};
        for (int i = 0; i < pairs.length; i += 2) DECOR_SPRITES.put((Integer) pairs[i], (String) pairs[i + 1]);
        Object[] hanging = {49, "GOR1A0", 50, "GOR2A0", 51, "GOR3A0", 52, "GOR4A0", 53, "GOR5A0", 59, "GOR2A0", 60, "GOR4A0",
                61, "GOR3A0", 62, "GOR5A0", 63, "GOR1A0", 73, "HDB1A0", 74, "HDB2A0", 75, "HDB3A0", 76, "HDB4A0", 77, "HDB5A0", 78, "HDB6A0"};
        for (int i = 0; i < hanging.length; i += 2) HANGING_SPRITES.put((Integer) hanging[i], (String) hanging[i + 1]);
        float[] white = {1f, 1f, 0.9f}, warm = {1f, 0.75f, 0.45f}, blue = {0.35f, 0.5f, 1f}, green = {0.35f, 1f, 0.4f}, red = {1f, 0.3f, 0.25f};
        for (int t : new int[] {2028, 85, 86}) LAMPS.put(t, white);
        for (int t : new int[] {34, 35, 70}) LAMPS.put(t, warm);
        for (int t : new int[] {44, 55}) LAMPS.put(t, blue);
        for (int t : new int[] {45, 56}) LAMPS.put(t, green);
        for (int t : new int[] {46, 57}) LAMPS.put(t, red);
    }

    /** A decoration as Doom's own sprite, standing on the floor. */
    static Entity sprite(Textures.Tex cell, int type, boolean solid, float x, float y, float z) {
        com.interrupt.dungeoneer.entities.Sprite s = new com.interrupt.dungeoneer.entities.Sprite();
        s.x = x;
        s.y = y;
        s.z = z;
        s.tex = cell.index;
        s.spriteAtlas = cell.atlas;
        s.artType = Entity.ArtType.sprite;
        s.isSolid = solid;
        s.collision.set(0.2f, 0.2f, 0.8f);
        s.fullbrite = LAMPS.containsKey(type);
        return s;
    }

    /**
     * The id every lamp's light is given (see lampLight). Delver makes nothing of it (no trigger uses it); it
     * tells Delver HD, which lights Doom's lamps itself, which lights stand for a lamp.
     */
    static final String LAMP_ID = "hd-lamp";

    /**
     * The light of a lamp or torch drawn as a sprite (a set piece brings its own), or null if the thing gives none,
     * at the given strength (1 is the lamp's full colour).
     */
    static Entity lampLight(int type, float x, float y, float z, float strength) {
        float[] c = LAMPS.get(type);
        if (c == null) return null;
        com.interrupt.dungeoneer.entities.Light l = new com.interrupt.dungeoneer.entities.Light();
        l.x = x;
        l.y = y;
        l.z = z + 0.6f;
        l.isDynamic = false;
        l.id = LAMP_ID;
        l.lightColor = new com.badlogic.gdx.graphics.Color(c[0] * strength, c[1] * strength, c[2] * strength, 1f);
        l.range = type == 34 ? 2f : 3.5f;
        return l;
    }

    static Mapping get(int type) {
        return TABLE.get(type);
    }

    /** Doom's boss monsters, which stay themselves in a roguelike map. */
    private static final Set<Integer> BOSSES = new HashSet<>(java.util.Arrays.asList(16, 7));
    /** Doom's weakest monsters, its heaviest, and (everything else) the ones between. */
    private static final Set<Integer> WEAK = new HashSet<>(java.util.Arrays.asList(3004, 9, 3001, 3006, 84));
    private static final Set<Integer> HEAVY = new HashSet<>(java.util.Arrays.asList(3003, 69, 67, 71, 64, 66));
    /** Ammo for the pistol the player starts with: kept, since it is the one gun a roguelike map is sure to have. */
    private static final Set<Integer> BULLETS = new HashSet<>(java.util.Arrays.asList(2007, 2048));

    /**
     * What a thing becomes in a roguelike map, or null if it stays as {@link Mapping#make} has it.
     *
     * A monster becomes a spawner for a random monster of one of Delver's own dungeon themes: the easy
     * dungeon's for Doom's weak monsters, the caves' or sewers' for the middle ones, the undead for the
     * heavy ones, so a map keeps its shape of difficulty. Weapons become a random gun of the mod's item pool;
     * ammo other than bullets, health, armor and power-ups become random loot of a fitting kind. The game
     * rolls the monster or item itself, each time the level is first entered. Keys, bullets, the small
     * bonuses, barrels and decorations are left alone.
     */
    static Entity roguelike(Mapping m, java.util.Random roll, float x, float y, float z) {
        Entity e;
        switch (m.kind) {
            case MONSTER: {
                if (BOSSES.contains(m.type)) return null;
                MonsterSpawner s = new MonsterSpawner();
                s.monsterTheme = WEAK.contains(m.type) ? "DUNGEON" : HEAVY.contains(m.type) ? "UNDEAD" : roll.nextBoolean() ? "CAVE" : "SEWER";
                s.monsterName = ""; // the game then picks any monster of the theme
                s.placeOnFloor = true;
                s.spawnRadius = 0.2f;
                e = s;
                break;
            }
            case WEAPON:
                e = loot(roll, ItemSpawner.ItemType.ranged); // the pool's guns and their ammo (no melee weapons or wands)
                break;
            case AMMO:
                if (BULLETS.contains(m.type)) return null;
                e = loot(roll, ItemSpawner.ItemType.potions, ItemSpawner.ItemType.food, ItemSpawner.ItemType.scrolls, ItemSpawner.ItemType.junk);
                break;
            case HEALTH:
                if (m.type == 2014) return null;
                e = loot(roll, ItemSpawner.ItemType.food, ItemSpawner.ItemType.food, ItemSpawner.ItemType.potions);
                break;
            case ARMOR:
                if (m.type == 2015) return null;
                e = loot(roll, ItemSpawner.ItemType.armor);
                break;
            case POWERUP:
                e = loot(roll, ItemSpawner.ItemType.potions, ItemSpawner.ItemType.scrolls);
                break;
            default:
                return null;
        }
        e.x = x;
        e.y = y;
        e.z = z;
        return e;
    }

    private static ItemSpawner loot(java.util.Random roll, ItemSpawner.ItemType... kinds) {
        ItemSpawner s = new ItemSpawner();
        s.itemType = kinds[roll.nextInt(kinds.length)];
        s.itemName = null;
        return s;
    }

    static Iterable<Mapping> all() {
        return TABLE.values();
    }

    private static void monster(int type, String doomName, String name, String looksLike) {
        put(new Mapping(type, doomName, Kind.MONSTER, MONSTER_THEME + "/" + name + " (a Delver " + looksLike + ")", () -> {
            MonsterSpawner s = new MonsterSpawner();
            s.monsterTheme = MONSTER_THEME;
            s.monsterName = name;
            s.placeOnFloor = true;
            // A few placement attempts within this radius, so monsters packed closer than Delver allows still spawn.
            s.spawnRadius = 0.2f;
            return s;
        }));
    }

    private static void workshopMonster(int type, String doomName, String theme, String name) {
        put(new Mapping(type, doomName, Kind.MONSTER, theme + "/" + name + " (Enemy Pack Mod)", () -> {
            MonsterSpawner s = new MonsterSpawner();
            s.monsterTheme = theme;
            s.monsterName = name;
            s.placeOnFloor = true;
            s.spawnRadius = 0.2f;
            return s;
        }));
    }

    private static Mapping decoration(int type, String doomName, String category, String name, boolean solid) {
        Mapping m = new Mapping(type, doomName, Kind.DECORATION, category + "/" + name, () -> new Prefab(category, name));
        m.solid = solid;
        put(m);
        return m;
    }

    private static void prefab(int type, String doomName, Kind kind, String name) {
        put(new Mapping(type, doomName, kind, CATEGORY + "/" + name, () -> new Prefab(CATEGORY, name)));
    }

    private static void item(int type, String doomName, Kind kind, ItemSpawner.ItemType itemType, String itemName,
                             Item.ItemCondition condition) {
        String desc = (itemName != null ? itemName : "random " + itemType)
                + (condition != Item.ItemCondition.normal ? " (" + condition + ")" : "");
        put(new Mapping(type, doomName, kind, desc, () -> {
            ItemSpawner s = new ItemSpawner();
            s.itemType = itemType; // also the fallback if itemName is not found
            s.itemName = itemName;
            s.itemCondition = condition;
            return s;
        }));
    }

    private static void put(Mapping m) {
        if (TABLE.put(m.type, m) != null) throw new IllegalStateException("thing type mapped twice: " + m.type);
    }

    private Things() {}
}
