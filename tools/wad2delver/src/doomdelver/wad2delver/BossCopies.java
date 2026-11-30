package doomdelver.wad2delver;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Numbered copies of the boss monsters, for a My Maps mod's data/monsters.dat (theme {@value Things#BOSS_THEME}).
 *
 * Doom acts when the last of a map's bosses dies (E1M8's barons lower a floor, MAP07's mancubi and
 * arachnotrons another two). A Delver trigger that counts deaths misses ones that come together (it
 * ignores what reaches it while it is still firing), and the Enemy Pack's mancubus says nothing when it
 * dies at all. So each boss in a map is its own copy, "BARON 1", "BARON 2" and so on, and each copy leaves
 * a marker of its own where it dies: a trigger with id {@code doom-boss-baron-1}, passing a poll on to
 * {@code doom-boss-baron-2}. The converter puts a poller and a last link in the map (Fixtures.addBossMarkers).
 *
 * The copies of Doom Delver's own bosses are made from the mod's monsters (with the player's Doom sounds
 * and sprites if the My Maps mod has them); the mancubus from the player's own Enemy Pack, on their PC,
 * never shipped.
 */
final class BossCopies {
    /** Steam's number for the Enemy Pack Mod (see {@link RequiredMods}). */
    static final String ENEMY_PACK = "2806440139";
    private static final String DEFAULT_WORKSHOP = "C:\\Program Files (x86)\\Steam\\steamapps\\workshop\\content\\249630";
    /** Doom Delver's own bosses, by name, and the trigger id their markers are numbered from. */
    private static final String[][] OWN = {{"BARON", "doom-boss-baron"}, {"CYBERDEMON", "doom-boss-cyberdemon"},
            {"SPIDER MASTERMIND", "doom-boss-spider"}, {"ARACHNOTRON", "doom-boss-arachnotron"}};
    static final String MANCUBUS_TRIGGER = "doom-boss-mancubus";

    private BossCopies() {
    }

    /**
     * The Enemy Pack's monsters.dat: through the game folder a My Maps folder sits in (game\mods\DoomDelver-MyMaps;
     * Steam keeps Workshop items beside common\Delver), else where Steam usually keeps them; null if not found.
     */
    static File enemyPack(File myMapsDir) {
        File game = myMapsDir == null ? null : myMapsDir.getAbsoluteFile().getParentFile();
        game = game == null ? null : game.getParentFile();
        File[] places = {
                game == null ? null : new File(game, "../../workshop/content/249630/" + ENEMY_PACK + "/data/monsters.dat"),
                new File(DEFAULT_WORKSHOP, ENEMY_PACK + "/data/monsters.dat")};
        for (File f : places) if (f != null && f.isFile()) return f;
        return null;
    }

    /** The bosses (by {@link Things#bossBase} name) that {@link #theme} makes copies of here. */
    static Set<String> available(File myMapsDir) {
        Set<String> out = new LinkedHashSet<>();
        File mod = Sounds.modDir();
        if (mod != null) for (String[] o : OWN) out.add(o[0]);
        if (mancubus(myMapsDir) != null) out.add(Things.MANCUBUS);
        return out;
    }

    /**
     * The {@value Things#BOSS_THEME} theme's list of monsters as JSON: {@value Things#MAX_BOSS_COPIES} copies of
     * each boss in {@code own} (the mod's monster list as the My Maps mod uses it) and of the Enemy Pack's
     * mancubus; null if there is nothing to copy.
     */
    static String theme(File myMapsDir, JsonValue own) {
        StringBuilder out = new StringBuilder();
        for (String[] o : OWN) {
            JsonValue m = own == null ? null : named(own, o[0]);
            if (m != null) copies(m, o[0], o[1], out);
        }
        JsonValue mancubus = mancubus(myMapsDir);
        if (mancubus != null) copies(mancubus, Things.MANCUBUS, MANCUBUS_TRIGGER, out);
        return out.length() == 0 ? null : "[\n" + out + "\n]";
    }

    /** The mod's own monster list, theme {@value Things#MONSTER_THEME}, as the mod ships it; null if the mod isn't found. */
    static JsonValue modMonsters() {
        File mod = Sounds.modDir();
        if (mod == null) return null;
        return new JsonReader().parse(new FileHandle(new File(mod, "data/monsters.dat"))).get("monsters").get(Things.MONSTER_THEME);
    }

    /** The Enemy Pack's monster Doom Delver uses for the mancubus, or null. */
    private static JsonValue mancubus(File myMapsDir) {
        File pack = enemyPack(myMapsDir);
        if (pack == null) return null;
        try {
            JsonValue monsters = new JsonReader().parse(new FileHandle(pack)).get("monsters");
            return monsters == null || monsters.get("DUNGEON") == null ? null : named(monsters.get("DUNGEON"), "ZOMBIE THUG");
        } catch (RuntimeException unreadable) {
            return null; // a version of the Enemy Pack this doesn't understand: MAP07 does as before
        }
    }

    private static JsonValue named(JsonValue list, String name) {
        for (JsonValue m = list.child; m != null; m = m.next) if (name.equals(m.getString("name", null))) return m;
        return null;
    }

    private static void copies(JsonValue monster, String base, String trigger, StringBuilder out) {
        String source = monster.toJson(JsonWriter.OutputType.json);
        for (int n = 1; n <= Things.MAX_BOSS_COPIES; n++) {
            JsonValue copy = new JsonReader().parse(source);
            copy.get("name").set(Things.bossCopy(base, n));
            // The marker is how its death is known: no counting trigger, and nothing else left behind.
            copy.remove("triggersOnDeath");
            copy.remove("spawns");
            copy.remove("spawnsCount");
            copy.addChild("spawns", new JsonReader().parse("[{\"class\": \"com.interrupt.dungeoneer.entities.triggers.Trigger\", "
                    + "\"id\": \"" + trigger + "-" + n + "\", \"triggersId\": \"" + trigger + "-" + (n + 1) + "\", "
                    + "\"triggerType\": \"USE\", \"isSolid\": false, \"triggerResets\": true, \"triggerResetTime\": 0, "
                    + "\"artType\": \"hidden\", \"hidden\": true}]"));
            if (out.length() > 0) out.append(",\n");
            out.append(copy.toJson(JsonWriter.OutputType.json));
        }
    }
}
