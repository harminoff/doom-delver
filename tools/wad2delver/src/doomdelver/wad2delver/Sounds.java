package doomdelver.wad2delver;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter;
import com.interrupt.dungeoneer.entities.Door;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.MonsterSpawner;
import com.interrupt.dungeoneer.entities.Prefab;
import com.interrupt.dungeoneer.entities.triggers.TriggeredElevator;
import com.interrupt.dungeoneer.game.Level;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * A player's own Doom sound effects, taken from a WAD they own and used by the maps they import.
 *
 * Nothing of Doom's ships with the mod. The importer copies the sound lumps (DSPISTOL, DSPOSIT1, ...) of a
 * WAD the player has into their My Maps mod as WAV files ({@value #DIR}), and writes there a second set of
 * the mod's monsters (theme {@value #THEME}) and guns (category {@value #CATEGORY}) that play them. Maps
 * converted with sounds on name that set instead of the mod's own.
 *
 * Why a second set and not replacement files: the game takes a file from the last mod that has it, and
 * Workshop mods load after the ones in the game's mods folder, so nothing in My Maps can replace a file or
 * a definition of Doom Delver itself. New names always work.
 */
final class Sounds {
    /** Where the WAV files go, relative to a My Maps mod; sound names in data are relative to "audio". */
    static final String DIR = "audio/doomdelver";
    static final String THEME = Things.MONSTER_THEME + " SFX";
    static final String CATEGORY = Things.CATEGORY + " SFX";

    /** Sound fields of a monster, in the order of the table below. */
    private static final String[] MONSTER_FIELDS = {"alertSound", "attackSound", "hurtSound", "dieSound", "idleSound"};
    /** Monster name: alert, melee attack, pain, death, idle, then the ranged attack's sound and its impact. */
    private static final Map<String, String[]> MONSTERS = new HashMap<>();
    /** Gun name: firing, the cast sound of a gun that shoots a spell, and its impact. */
    private static final Map<String, String[]> GUNS = new HashMap<>();

    static {
        MONSTERS.put("ZOMBIEMAN", new String[] {"dsposit1,dsposit2,dsposit3", "dspistol", "dspopain", "dspodth1,dspodth2,dspodth3", "dsposact", "dspistol", null});
        MONSTERS.put("SHOTGUN GUY", new String[] {"dsposit1,dsposit2,dsposit3", "dsshotgn", "dspopain", "dspodth1,dspodth2,dspodth3", "dsposact", "dsshotgn", null});
        MONSTERS.put("CHAINGUNNER", new String[] {"dsposit1,dsposit2,dsposit3", "dsshotgn", "dspopain", "dspodth1,dspodth2,dspodth3", "dsposact", "dsshotgn", null});
        MONSTERS.put("SS SOLDIER", new String[] {"dssssit", "dsshotgn", "dspopain", "dsssdth", "dsposact", "dsshotgn", null});
        MONSTERS.put("IMP", new String[] {"dsbgsit1,dsbgsit2", "dsclaw", "dspopain", "dsbgdth1,dsbgdth2", "dsbgact", "dsfirsht", "dsfirxpl"});
        MONSTERS.put("LOST SOUL", new String[] {"dssklatk", "dssklatk", "dsdmpain", "dsfirxpl", "dsdmact", null, null});
        MONSTERS.put("DEMON", new String[] {"dssgtsit", "dssgtatk", "dsdmpain", "dssgtdth", "dsdmact", null, null});
        MONSTERS.put("CACODEMON", new String[] {"dscacsit", "dsclaw", "dsdmpain", "dscacdth", "dsdmact", "dsfirsht", "dsfirxpl"});
        MONSTERS.put("PAIN ELEMENTAL", new String[] {"dspesit", "dssklatk", "dspepain", "dspedth", "dsdmact", "dssklatk", "dsfirxpl"});
        MONSTERS.put("BARON", new String[] {"dsbrssit", "dsclaw", "dsdmpain", "dsbrsdth", "dsdmact", "dsfirsht", "dsfirxpl"});
        MONSTERS.put("REVENANT", new String[] {"dsskesit", "dsskepch", "dspopain", "dsskedth", "dsskeact", "dsskeatk", "dsbarexp"});
        MONSTERS.put("ARACHNOTRON", new String[] {"dsbspsit", "dsplasma", "dsdmpain", "dsbspdth", "dsbspact", "dsplasma", "dsfirxpl"});
        MONSTERS.put("ARCH-VILE", new String[] {"dsvilsit", "dsvilatk", "dsvipain", "dsvildth", "dsvilact", "dsvilatk", "dsbarexp"});
        MONSTERS.put("CYBERDEMON", new String[] {"dscybsit", "dsrlaunc", "dsdmpain", "dscybdth", "dsdmact", "dsrlaunc", "dsbarexp"});
        MONSTERS.put("SPIDER MASTERMIND", new String[] {"dsspisit", "dsshotgn", "dsdmpain", "dsspidth", "dsdmact", "dsshotgn", null});

        GUNS.put("Pistol", new String[] {"dspistol", null, null});
        GUNS.put("Shotgun", new String[] {"dsshotgn", null, null});
        GUNS.put("Double Shotgun", new String[] {"dsdshtgn", null, null});
        GUNS.put("Chaingun", new String[] {"dspistol", null, null});
        GUNS.put("Rocket Launcher", new String[] {"dsrlaunc", "dsrlaunc", "dsbarexp"});
        GUNS.put("Plasma Gun", new String[] {"dsplasma", "dsplasma", "dsfirxpl"});
        GUNS.put("Storm Cannon", new String[] {"dsbfg", "dsbfg", "dsrxplod"});
    }

    // ---------------------------------------------------------------- taking sounds out of a WAD

    /**
     * Writes every Doom-format sound lump of a WAD (names starting DS) as a 16-bit WAV file. Returns how
     * many were written; 0 for a WAD with no sounds, which is most community maps.
     */
    static int extract(Wad wad, File myMapsDir) throws IOException {
        File out = new File(myMapsDir, DIR);
        Set<String> written = new TreeSet<>(); // a WAD may hold a lump twice; the later one counts
        for (int i = 0; i < wad.lumps.size(); i++) {
            Wad.Lump lump = wad.lumps.get(i);
            if (!lump.name.startsWith("DS") || lump.size < 9 || !lump.name.matches("[A-Z0-9_]+")) continue;
            ByteBuffer b = wad.lumpData(i);
            int format = b.getShort(0) & 0xffff, rate = b.getShort(2) & 0xffff;
            long count = b.getInt(4) & 0xffffffffL;
            if (format != 3 || rate < 4000 || rate > 48000 || count <= 0 || 8 + count > lump.size) continue;
            // The samples are padded with 16 bytes at each end, which are not sound.
            int from = 8, n = (int) count;
            if (n > 32) {
                from += 16;
                n -= 32;
            }
            ByteArrayOutputStream wav = new ByteArrayOutputStream(44 + n * 2);
            ByteBuffer head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            head.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + n * 2).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII));
            head.putInt(16).putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
            head.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(n * 2);
            wav.write(head.array());
            for (int s = 0; s < n; s++) {
                int v = ((b.get(from + s) & 0xff) - 128) << 8; // unsigned 8-bit to signed 16-bit
                wav.write(v & 0xff);
                wav.write((v >> 8) & 0xff);
            }
            out.mkdirs();
            Files.write(new File(out, lump.name.toLowerCase(Locale.ROOT) + ".wav").toPath(), wav.toByteArray());
            written.add(lump.name);
        }
        return written.size();
    }

    /** The sounds a My Maps mod has, by lump name in lower case ("dspistol"). */
    static Set<String> library(File myMapsDir) {
        Set<String> names = new TreeSet<>();
        File[] files = new File(myMapsDir, DIR).listFiles();
        if (files != null) {
            for (File f : files) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (n.endsWith(".wav")) names.add(n.substring(0, n.length() - 4));
            }
        }
        return names;
    }

    /** The value of a sound field: the lumps of a list that the library has, or null if it has none of them. */
    private static String field(String lumps, Set<String> library) {
        if (lumps == null) return null;
        List<String> have = new ArrayList<>();
        for (String l : lumps.split(",")) if (library.contains(l)) have.add("doomdelver/" + l + ".wav");
        return have.isEmpty() ? null : String.join(",", have);
    }

    // ---------------------------------------------------------------- the definitions that play them

    /**
     * Doom Delver's folder, for its monsters.dat and entities.dat: the parent of the folder the importer
     * runs from, or the folder named by the system property doomdelver.mod. Null if neither has them.
     */
    static File modDir() {
        List<File> candidates = new ArrayList<>();
        String named = System.getProperty("doomdelver.mod");
        if (named != null) candidates.add(new File(named));
        try {
            File jar = new File(Sounds.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (jar.isFile()) candidates.add(jar.getParentFile().getParentFile());
        } catch (Exception ex) {
            // not started from a jar
        }
        for (File c : candidates) {
            if (c != null && new File(c, "data/monsters.dat").isFile() && new File(c, "data/entities.dat").isFile()) return c;
        }
        return null;
    }

    /**
     * monsters.dat for a My Maps mod: Doom Delver's own monsters again under {@value #THEME}, with the
     * sounds the library has. Copied afresh each time, so a tuning change in the mod carries over.
     */
    static String monstersJson(File modDir, Set<String> library) {
        JsonValue root = new JsonReader().parse(new FileHandle(new File(modDir, "data/monsters.dat")));
        JsonValue ours = root.get("monsters").get(Things.MONSTER_THEME);
        for (JsonValue m = ours.child; m != null; m = m.next) {
            String[] s = MONSTERS.get(m.getString("name", ""));
            if (s == null) continue;
            for (int i = 0; i < MONSTER_FIELDS.length; i++) put(m, MONSTER_FIELDS[i], field(s[i], library));
            spellSounds(m, field(s[5], library), field(s[6], library));
        }
        return "{\n\"monsters\": {\n" + JsonWriter.OutputType.json.quoteName(THEME) + ": " + ours.prettyPrint(JsonWriter.OutputType.json, 120) + "\n}\n}\n";
    }

    /**
     * The body of the {@value #CATEGORY} entity category: the mod's guns, ammo and bonuses again, with the
     * library's firing and pickup sounds.
     */
    static String entitiesJson(File modDir, Set<String> library) {
        JsonValue root = new JsonReader().parse(new FileHandle(new File(modDir, "data/entities.dat")));
        JsonValue ours = root.get("entities").get(Things.CATEGORY);
        String weaponUp = field("dswpnup", library), itemUp = field("dsitemup", library);
        for (JsonValue e = ours.child; e != null; e = e.next) {
            String[] s = GUNS.get(e.name);
            boolean gun = e.getString("class", "").endsWith(".Gun");
            if (e.has("pickupSound")) put(e, "pickupSound", gun ? weaponUp : itemUp);
            if (e.getString("class", "").endsWith(".Food")) put(e, "consumeSound", itemUp);
            // The barrel's explosion is an entity it leaves behind when it breaks.
            if (e.has("spawns")) for (JsonValue sp = e.get("spawns").child; sp != null; sp = sp.next) {
                if (sp.getString("class", "").endsWith(".Explosion")) put(sp, "explodeSound", field("dsbarexp", library));
            }
            if (s == null) continue;
            put(e, "fireSound", field(s[0], library));
            spellSounds(e, field(s[1], library), field(s[2], library));
        }
        return ours.prettyPrint(JsonWriter.OutputType.json, 120);
    }

    /** Names of the entities {@link #entitiesJson} writes. */
    static Set<String> entityNames(File modDir) {
        Set<String> names = new TreeSet<>();
        JsonValue root = new JsonReader().parse(new FileHandle(new File(modDir, "data/entities.dat")));
        for (JsonValue e = root.get("entities").get(Things.CATEGORY).child; e != null; e = e.next) names.add(e.name);
        return names;
    }

    private static void put(JsonValue object, String name, String value) {
        if (value == null) return;
        JsonValue v = object.get(name);
        if (v != null) v.set(value);
        else object.addChild(name, new JsonValue(value));
    }

    /** Sets the cast and impact sounds of every spell inside a definition. */
    private static void spellSounds(JsonValue v, String cast, String hit) {
        if (v.isObject() && v.getString("class", "").contains(".spells.")) {
            put(v, "castSound", cast);
            put(v, "hitSound", hit);
        }
        if (v.isObject() || v.isArray()) {
            for (JsonValue c = v.child; c != null; c = c.next) spellSounds(c, cast, hit);
        }
    }

    // ---------------------------------------------------------------- in a converted level

    /** Points a placed thing at the sound set, if it is one of the mod's monsters, guns or pickups. */
    static void use(Entity e, Set<String> entityNames) {
        if (e instanceof MonsterSpawner && Things.MONSTER_THEME.equals(((MonsterSpawner) e).monsterTheme)
                && MONSTERS.containsKey(((MonsterSpawner) e).monsterName)) {
            ((MonsterSpawner) e).monsterTheme = THEME;
        } else if (e instanceof Prefab && Things.CATEGORY.equals(((Prefab) e).category)) {
            // A prefab may name several entities to pick from ("Box of Bullets,Box of Shells").
            for (String name : ((Prefab) e).name.split(",")) if (!entityNames.contains(name)) return;
            ((Prefab) e).category = CATEGORY;
        }
    }

    /**
     * Doom's sounds on a level's mechanisms: doors, lifts, floors that rise or sink, crushers and switches.
     *
     * A sector that moves is many entities here, one a tile or more. The grinding of a slow floor or a
     * crusher is a sound that loops for as long as its entity moves, so only the first entity of each
     * mechanism gets it: one loop, not one a tile.
     */
    static void applyToFixtures(Level level, Set<String> library) {
        String open = field("dsdoropn", library), close = field("dsdorcls", library);
        String liftStart = field("dspstart", library), liftStop = field("dspstop", library);
        String grind = field("dsstnmov", library), press = field("dsswtchn", library), exit = field("dsswtchx", library);
        Set<String> grinding = new java.util.HashSet<>();
        String fastOpen = field("dsbdopn", library), fastClose = field("dsbdcls", library);
        for (com.badlogic.gdx.utils.Array<Entity> list : java.util.Arrays.asList(level.entities, level.non_collidable_entities, level.static_entities)) {
            if (list == null) continue;
            for (Entity e : list) {
                if (e instanceof Door) {
                    boolean fast = Fixtures.isFast((Door) e);
                    String o = fast && fastOpen != null ? fastOpen : open, c = fast && fastClose != null ? fastClose : close;
                    if (o != null) ((Door) e).openSound = o;
                    if (c != null) ((Door) e).closingSound = c;
                } else if (e instanceof TriggeredElevator) {
                    // A ceiling that moves is a door here; a floor that moves is a lift.
                    boolean door = ((TriggeredElevator) e).elevatorType == TriggeredElevator.ElevatorType.CEILING;
                    // Doom's floors that rise or sink for good grind as they go, and stop with a lift's thud.
                    boolean slow = !door && e.id != null && e.id.startsWith("floor-");
                    if (!slow) {
                        setPrivate(e, "startSound", door ? open : liftStart);
                        setPrivate(e, "returnStartSound", door ? close : liftStart);
                    } else if (grind != null && grinding.add("floor " + e.id)) {
                        setPrivate(e, "movingSound", grind);
                    }
                    if (!door) {
                        setPrivate(e, "endSound", liftStop);
                        setPrivate(e, "returnEndSound", liftStop);
                    }
                } else if (e instanceof com.interrupt.dungeoneer.entities.Mover && e.id != null) {
                    // The blocks of a crusher grind all the way; those of a platform that never stops are a lift.
                    if (!grinding.add("blocks " + e.id)) continue;
                    if (e.id.startsWith("crusher-")) {
                        setPrivate(e, "movingSound", grind);
                    } else {
                        setPrivate(e, "startSound", liftStart);
                        setPrivate(e, "returnStartSound", liftStart);
                        setPrivate(e, "endSound", liftStop);
                        setPrivate(e, "returnEndSound", liftStop);
                    }
                } else if (e instanceof com.interrupt.dungeoneer.entities.triggers.ButtonModel) {
                    if (press != null) ((com.interrupt.dungeoneer.entities.triggers.ButtonModel) e).triggerSound = press;
                } else if (e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredWarp) {
                    // The switch that ends the map has a sound of its own. Not the portal back by the start.
                    com.interrupt.dungeoneer.entities.triggers.TriggeredWarp warp = (com.interrupt.dungeoneer.entities.triggers.TriggeredWarp) e;
                    if (exit != null && warp.isExit && "EXIT TO".equals(warp.useVerb)
                            && warp.triggerType == com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.USE) warp.triggerSound = exit;
                }
            }
        }
    }

    private static void setPrivate(Object o, String field, String value) {
        if (value == null) return;
        try {
            java.lang.reflect.Field f = (o instanceof TriggeredElevator ? TriggeredElevator.class : com.interrupt.dungeoneer.entities.Mover.class).getDeclaredField(field);
            f.setAccessible(true);
            f.set(o, value);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private Sounds() {}
}
