package doomdelver.menu;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Group;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The maps the player can go to from the map selector, grouped into campaigns.
 *
 * A map is one of the warps the map selector's level already has: the same warps its pictures fire, so
 * going in from the menu is going in by the picture (music, the way back, exits that lead on, the autosave).
 * A warp to a My Maps slot counts only if that slot's level is there. The names and the WAD each map came
 * from are in the My Maps mod's data/mymaps-list.json; maps of one WAD make a campaign, and a Doom game's
 * episodes a campaign each. The mod's own maps are a campaign of their own.
 *
 * The map selector has warps for thirty My Maps slots, and a My Maps mod may hold any number. For a slot
 * past them the warp is made here ({@link #made}), with the same fields; {@link #onward} stands in for the
 * markers that send the player on from an exit, and {@link #madeFor} finds the warp again for a restart.
 */
public final class MapList {
    public static final String[] SKILLS = {"easy", "medium", "hard", "roguelike"};
    public static final String[] SKILL_NAMES = {"Easy", "Medium", "Hard", "Roguelike"};
    private static final Pattern SLOT = Pattern.compile("levels/mymaps-(\\d+)(?:-(easy|medium|hard|roguelike))?\\.bin");
    /** The marker an exit arrives on to be sent on to a slot (HubBuilder.slotMarker). */
    private static final Pattern ONWARD = Pattern.compile("mymap-next-(\\d+)(?:-(easy|medium|hard|roguelike))?");
    /** The travel path of a warp made here: this, the slot's number and its skill. */
    private static final String MADE_PATH = "doomdelver-mymaps-";
    private static final Pattern MADE = Pattern.compile(MADE_PATH + "(\\d+)(?:-(easy|medium|hard|roguelike))?");
    private static final Pattern EPISODE =Pattern.compile("(?i)E(\\d)M\\d");
    private static final String LIST_FILE = "data/mymaps-list.json";
    private static final String[] DOOM_EPISODES = {"Knee-Deep in the Dead", "The Shores of Hell", "Inferno", "Thy Flesh Consumed"};

    /** A map: the warp into it, or one for each skill it was imported at. */
    public static final class Entry {
        public String name;
        public TriggeredWarp single;
        public final TriggeredWarp[] skill = new TriggeredWarp[SKILLS.length];

        public boolean hasSkills() {
            for (TriggeredWarp w : skill) if (w != null) return true;
            return false;
        }
    }

    public static final class Campaign {
        public final String name;
        public final List<Entry> maps = new ArrayList<Entry>();

        Campaign(String name) {
            this.name = name;
        }
    }

    private MapList() {
    }

    /** The campaigns the map selector leads to: the player's own first, in the order of their slots, then the mod's. */
    public static List<Campaign> read(Level hub) {
        Map<Integer, String[]> listed = listed();
        TreeMap<Integer, Entry> slots = new TreeMap<Integer, Entry>();
        Map<String, Entry> own = new LinkedHashMap<String, Entry>();
        for (TriggeredWarp warp : warps(hub)) {
            if (warp.isExit || warp.levelToLoad == null || !exists(warp.levelToLoad)) continue;
            Matcher m = SLOT.matcher(warp.levelToLoad);
            if (!m.matches()) {
                if (own.containsKey(warp.levelToLoad)) continue;
                Entry e = new Entry();
                e.name = warp.levelName;
                e.single = warp;
                own.put(warp.levelToLoad, e);
                continue;
            }
            int n = Integer.parseInt(m.group(1));
            Entry e = slots.get(n);
            if (e == null) slots.put(n, e = new Entry());
            if (m.group(2) == null) {
                // A slot with one level has the picture's own warp and the selector's hidden one; either will do.
                if (e.single == null || warp.id != null) e.single = warp;
            } else {
                int skill = java.util.Arrays.asList(SKILLS).indexOf(m.group(2));
                if (e.skill[skill] == null) e.skill[skill] = warp;
            }
        }
        // Slots the map selector has no warp for (it has thirty): their warps are made here.
        for (Map.Entry<Integer, String[]> slot : listed.entrySet()) {
            int n = slot.getKey();
            if (slots.containsKey(n)) continue;
            Entry e = new Entry();
            for (int k = 0; k < SKILLS.length; k++) {
                if (exists(slotFile(n, k))) e.skill[k] = made(n, k, slot.getValue()[0]);
            }
            if (!e.hasSkills() && exists(slotFile(n, -1))) e.single = made(n, -1, slot.getValue()[0]);
            if (e.hasSkills() || e.single != null) slots.put(n, e);
        }
        Map<String, Campaign> campaigns = new LinkedHashMap<String, Campaign>();
        for (Map.Entry<Integer, Entry> slot : slots.entrySet()) {
            String[] about = listed.get(slot.getKey());
            Entry e = slot.getValue();
            e.name = about != null && !about[0].isEmpty() ? about[0] : "My map " + slot.getKey();
            String in = campaignOf(about == null ? "" : about[1]);
            Campaign c = campaigns.get(in);
            if (c == null) campaigns.put(in, c = new Campaign(in));
            c.maps.add(e);
        }
        List<Campaign> out = new ArrayList<Campaign>(campaigns.values());
        if (!own.isEmpty()) {
            Campaign c = new Campaign("Doom Delver's maps");
            c.maps.addAll(own.values());
            out.add(c);
        }
        return out;
    }

    /** The level file of a My Maps slot, as the importer names it; skill -1 for a slot with one level. */
    private static String slotFile(int n, int skill) {
        return String.format(Locale.ROOT, "levels/mymaps-%02d%s.bin", n, skill < 0 ? "" : "-" + SKILLS[skill]);
    }

    /**
     * A warp into a My Maps slot the map selector has none for, as its own hidden warps are (HubBuilder).
     * It is in no level: the game takes what it needs from its fields. Its travel path is the same every
     * time, so the game finds the level's save again, and so does a restart in a later session.
     */
    private static TriggeredWarp made(int n, int skill, String name) {
        TriggeredWarp warp = new TriggeredWarp();
        warp.levelToLoad = slotFile(n, skill);
        warp.levelName = name == null || name.isEmpty() ? "My map " + n : name.toUpperCase(Locale.ROOT);
        warp.levelTheme = "DUNGEON";
        warp.fogStart = 4;
        warp.fogEnd = 30;
        warp.fogColor = new Color(0f, 0f, 0f, 1f);
        warp.spawnMonsters = false;
        warp.music = String.format(Locale.ROOT, "doomdelver/mymaps-%02d.wav", n); // there only if the importer made it
        warp.travelPath = String.format(Locale.ROOT, MADE_PATH + "%02d%s", n, skill < 0 ? "" : "-" + SKILLS[skill]);
        return warp;
    }

    /** The warp made for a slot and skill named as a marker or a travel path names them, if its level is there. */
    private static TriggeredWarp made(Matcher m) {
        if (!m.matches()) return null;
        int n = Integer.parseInt(m.group(1));
        int skill = m.group(2) == null ? -1 : java.util.Arrays.asList(SKILLS).indexOf(m.group(2));
        if (!exists(slotFile(n, skill))) return null;
        String[] about = listed().get(n);
        return made(n, skill, about == null ? null : about[0]);
    }

    /** The warp made here that has this travel path, for going back into its map; null if it isn't one of them. */
    public static TriggeredWarp madeFor(String travelPath) {
        return travelPath == null ? null : made(MADE.matcher(travelPath));
    }

    /**
     * Where an exit that leads on to a next map goes, when the map selector can't send the player on itself.
     * Such an exit leaves for the map selector and arrives on a marker whose trigger fires the next slot's warp
     * (HubBuilder). The map selector has those markers for its thirty slots; for a slot past them the player
     * arrives where they left, and this is the warp to take them on with. Null if the exit doesn't lead on,
     * or the map selector handles it.
     */
    public static TriggeredWarp onward(Level hub, TriggeredWarp exit) {
        if (exit == null || !exit.isExit || exit.toWarpMarkerId == null) return null;
        Matcher m = ONWARD.matcher(exit.toWarpMarkerId);
        if (!m.matches() || hub.getEntitiesById(exit.toWarpMarkerId).size > 0) return null;
        return made(m);
    }

    /** The name of the map an exit leads on to, for the screen between maps; null if it only goes back. */
    static String nextName(TriggeredWarp exit) {
        if (exit == null || exit.toWarpMarkerId == null) return null;
        Matcher m = ONWARD.matcher(exit.toWarpMarkerId);
        if (!m.matches()) return null;
        String[] about = listed().get(Integer.parseInt(m.group(1)));
        return about != null && !about[0].isEmpty() ? about[0] : exit.levelName;
    }

    /** The name the player knows a level by: a My Maps slot's own name, else what the game calls the level. */
    public static String nameOf(String levelFile, String otherwise) {
        Matcher m = levelFile == null ? null : SLOT.matcher(levelFile);
        if (m == null || !m.matches()) return otherwise;
        String[] about = listed().get(Integer.parseInt(m.group(1)));
        return about != null && !about[0].isEmpty() ? about[0] : otherwise;
    }

    /** The skill a level file is for, as an index into {@link #SKILLS}, or -1. */
    public static int skillOf(String levelFile) {
        Matcher m = levelFile == null ? null : SLOT.matcher(levelFile);
        return m != null && m.matches() && m.group(2) != null ? java.util.Arrays.asList(SKILLS).indexOf(m.group(2)) : -1;
    }

    /** Slot number to {name, source} from the My Maps list. Empty if there is no list or it can't be read. */
    private static Map<Integer, String[]> listed() {
        Map<Integer, String[]> out = new HashMap<Integer, String[]>();
        try {
            FileHandle file = find(LIST_FILE);
            if (file == null) return out;
            JsonValue list = new JsonReader().parse(file);
            for (JsonValue v = list.child; v != null; v = v.next) {
                out.put(v.getInt("slot"), new String[] {v.getString("name", ""), v.getString("source", "")});
            }
        } catch (Throwable unreadable) {
            // The maps are still there, by their slot numbers.
        }
        return out;
    }

    /**
     * The campaign a map belongs to, from where it came ("doom.wad E1M3", "scythe.wad MAP07", or nothing for
     * a level made in DelvEdit).
     */
    static String campaignOf(String source) {
        int space = source.lastIndexOf(' ');
        if (source.isEmpty() || space <= 0) return source.isEmpty() ? "Other maps" : source;
        String wad = source.substring(0, space), map = source.substring(space + 1);
        String base = wad.toLowerCase(Locale.ROOT).replaceAll("\\.[a-z0-9]+$", "");
        boolean doom = base.equals("doom") || base.equals("doom1") || base.equals("doomu");
        String title = doom ? "Doom" : base.equals("doom2") ? "Doom II" : base.equals("tnt") ? "TNT: Evilution"
                : base.equals("plutonia") ? "The Plutonia Experiment" : base.equals("heretic") ? "Heretic"
                : base.equals("freedoom1") ? "Freedoom: Phase 1" : base.equals("freedoom2") ? "Freedoom: Phase 2"
                : wad.replaceAll("(?i)\\.wad$", "");
        Matcher m = EPISODE.matcher(map);
        if (!m.matches()) return title;
        int episode = m.group(1).charAt(0) - '0';
        if (doom && episode >= 1 && episode <= DOOM_EPISODES.length) return title + ": " + DOOM_EPISODES[episode - 1];
        return title + ", episode " + episode;
    }

    /** Every warp in the level, those inside groups too. */
    public static List<TriggeredWarp> warps(Level level) {
        List<TriggeredWarp> out = new ArrayList<TriggeredWarp>();
        collect(level.entities, out);
        collect(level.non_collidable_entities, out);
        collect(level.static_entities, out);
        return out;
    }

    private static void collect(Array<Entity> entities, List<TriggeredWarp> out) {
        if (entities == null) return;
        for (int i = 0; i < entities.size; i++) {
            Entity e = entities.get(i);
            if (e instanceof TriggeredWarp && !out.contains(e)) out.add((TriggeredWarp) e);
            if (e instanceof Group) collect(((Group) e).entities, out);
        }
    }

    private static boolean exists(String file) {
        return find(file) != null;
    }

    /** The file in the last mod that has it, as the game would take it, without the game's complaint when none has. */
    private static FileHandle find(String file) {
        FileHandle found = null;
        if (Game.modManager == null) return null;
        Array<String> mods = Game.modManager.modsFound;
        for (int i = 0; i < mods.size; i++) {
            if (Game.modManager.pathIsExcluded(mods.get(i) + "/" + file)) continue;
            FileHandle h = Game.getInternal(mods.get(i) + "/" + file);
            if (h.exists()) found = h;
        }
        return found;
    }
}
