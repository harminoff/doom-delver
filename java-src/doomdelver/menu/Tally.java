package doomdelver.menu;

import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Group;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Decoration;
import com.interrupt.dungeoneer.entities.projectiles.Missile;
import com.interrupt.dungeoneer.entities.triggers.Trigger;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;

import java.util.IdentityHashMap;

/**
 * What Doom counts up when a map is finished: kills, items, secrets and time.
 *
 * The level itself says how many monsters are alive in it, how many items lie in it and how many secrets are
 * still to find. What it had to begin with, and how long the player has been in it, are kept in the level
 * too, so they go wherever it goes: into its save when the player leaves or quicksaves, and back out with a
 * quickload or a game continued later. They are held by a trigger nothing fires ({@value #ID}), one of the
 * game's own, so a level saved with it loads without this code: the three counts in its value, the seconds
 * in its reset time. A level that starts afresh has no such trigger and gets a new one, a few frames in.
 *
 * The items are the ones the map began with. What comes to lie in it later (a dead monster's drop, a thing
 * the player puts down) would be counted as not yet picked up, and with monsters dropping things a map
 * ended at none of its items found. So each thing that turns up after the count, and each thing the player
 * has carried, is given an id ({@value #DROP}), which is saved with it, and such things aren't counted.
 */
public final class Tally {
    static final String ID = "doomdelver-tally";
    static final String DROP = "doomdelver-drop";

    /** The counts for a finished map. A total of 0 means the map had none of them. */
    public static final class Result {
        public int monsters, kills, items, picked, secrets, found;
        public float seconds;

        public static int percent(int done, int of) {
            return of <= 0 ? 100 : Math.max(0, Math.min(100, Math.round(done * 100f / of)));
        }

        public String time() {
            int s = Math.max(0, (int) seconds);
            return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
        }
    }

    /**
     * Frames a level runs before it is counted. Its monsters are put in by spawners as it starts to run, not
     * as it loads, so the first frame has none of them.
     */
    private static final int SETTLE = 10;

    private static Level seen;
    private static Trigger marker;
    private static int waited;
    private static float early;
    /** The things lying in the level as last looked at; null until it has been looked at. */
    private static IdentityHashMap<Entity, Boolean> lying;

    private Tally() {
    }

    /** Once a frame while the player is alive in a map and the game is running, with the frame's seconds. */
    public static void frame(Level level, float seconds) {
        if (level != seen) {
            seen = level;
            marker = find(level);
            waited = 0;
            early = 0f;
            lying = null;
        }
        if (marker == null) {
            early += seconds;
            if (++waited < SETTLE) return;
            int[] now = count(level);
            marker = new Trigger();
            marker.id = ID;
            marker.triggerType = Trigger.TriggerType.USE; // fired by id only, and nothing has its id
            marker.isSolid = false;
            marker.x = 0.5f;
            marker.y = 0.5f;
            marker.z = -50f;
            marker.triggerValue = now[0] + "," + now[1] + "," + now[2];
            marker.triggerResetTime = early;
            level.entities.add(marker);
            return;
        }
        marker.triggerResetTime += seconds;
        drops(level);
    }

    /** Marks what has come to lie in the level since it was last looked at, and what the player carries. */
    private static void drops(Level level) {
        boolean first = lying == null;
        if (first) lying = new IdentityHashMap<Entity, Boolean>();
        Array<Entity> all = level.entities;
        for (int i = 0; all != null && i < all.size; i++) {
            Entity e = all.get(i);
            if (!(e instanceof Item) || e instanceof Decoration || e instanceof Missile) continue;
            if (lying.put(e, Boolean.TRUE) == null && !first) mark(e);
        }
        Player p = Game.instance == null ? null : Game.instance.player;
        if (p == null || p.inventory == null) return;
        for (int i = 0; i < p.inventory.size; i++) {
            Item carried = p.inventory.get(i);
            if (carried != null) mark(carried);
        }
    }

    private static void mark(Entity e) {
        if (e.id == null || e.id.isEmpty()) e.id = DROP;
    }

    /** The counts for a level the player has just left; null if it was never counted. */
    public static Result of(Level level) {
        Trigger kept = level == seen ? marker : find(level);
        if (kept == null) return null;
        Result r = new Result();
        try {
            String[] start = kept.triggerValue.split(",");
            r.monsters = Integer.parseInt(start[0]);
            r.items = Integer.parseInt(start[1]);
            r.secrets = Integer.parseInt(start[2]);
        } catch (RuntimeException unreadable) {
            return null;
        }
        int[] now = count(level);
        r.kills = Math.max(0, r.monsters - now[0]);
        r.picked = Math.max(0, r.items - now[1]);
        r.found = Math.max(0, r.secrets - now[2]);
        r.seconds = kept.triggerResetTime;
        return r;
    }

    /** For the dev game's tools: the running count of the level the player is in. */
    public static String state() {
        Level level = seen;
        Result r = level == null ? null : of(level);
        return r == null ? "not counting" : "kills " + r.kills + "/" + r.monsters + ", items " + r.picked + "/" + r.items
                + ", secrets " + r.found + "/" + r.secrets + ", time " + r.time();
    }

    private static Trigger find(Level level) {
        if (level.entities == null) return null;
        for (int i = 0; i < level.entities.size; i++) {
            Entity e = level.entities.get(i);
            if (e instanceof Trigger && ID.equals(e.id)) return (Trigger) e;
        }
        return null;
    }

    /** Monsters alive, items lying about and secrets not yet found. */
    private static int[] count(Level level) {
        int[] n = new int[3];
        count(level.entities, n);
        count(level.non_collidable_entities, n);
        count(level.static_entities, n);
        return n;
    }

    private static void count(Array<Entity> entities, int[] n) {
        if (entities == null) return;
        for (int i = 0; i < entities.size; i++) {
            Entity e = entities.get(i);
            if (e == null || !e.isActive) continue;
            if (e instanceof Monster) {
                if (((Monster) e).isAlive()) n[0]++;
            } else if (e instanceof Item) {
                // Things to pick up. Decorations (corpses, lamps) are items to the game too, and so are shots in the air.
                if (!(e instanceof Decoration) && !(e instanceof Missile) && !DROP.equals(e.id)) n[1]++;
            } else if (e instanceof Trigger) {
                if (((Trigger) e).isSecret) n[2]++;
            } else if (e instanceof Group) {
                count(((Group) e).entities, n);
            }
        }
    }
}
