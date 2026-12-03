package doomdelver.monsters;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.projectiles.Projectile;
import com.interrupt.dungeoneer.entities.spells.Spell;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.animation.AnimationAction;
import com.interrupt.dungeoneer.gfx.animation.SpellCastAction;
import com.interrupt.dungeoneer.gfx.animation.SpriteAnimation;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A monster hit by another monster turns on it, as in Doom.
 *
 * In Delver a monster's shot hurts whatever it hits, another monster too, but a monster only ever fights the
 * player: its thinking (Monster.tick) measures everything from the player. So the fight between two monsters
 * is run from here, a frame at a time, with the game's own moves:
 *
 * Who hit whom. The game tells nobody. A monster's health is compared with the frame before; if it has
 * dropped, the monster whose shot was beside it a frame ago did it, or the monster already fighting it at
 * arm's length. Damage with no monster behind it is the player's, a barrel's or the floor's.
 *
 * The grudge. The monster hit then goes for the one that hit it: it walks at it while it can see it, and
 * when its attack is due it attacks that monster, with its bite (the game's own attack, which takes a target)
 * or with its spell cast at it. The game's attack clock is kept in step with the clock here, so the player
 * isn't attacked in the same breath. Everything else the monster does is still the game's.
 *
 * Doom's rules, as near as they go here: a monster keeps a target for {@value #HOLD} seconds before it will
 * take another; monsters of one kind don't turn on each other, except the former humans; nobody turns on an
 * arch-vile. A grudge ends when either is dead, or when its target has been out of sight for {@value #LOST}
 * seconds, and the monster is the player's again. Delver can't stop a monster's shot hurting its own kind, as
 * Doom does: they are hurt, and don't answer.
 */
final class Infighting {
    /** Seconds a monster keeps a target before it will take a new one (Doom's 100 tics). */
    static final float HOLD = 3f;
    /** Seconds a monster goes on looking for a target it can't see. */
    static final float LOST = 6f;
    /** How near a monster's shot was, a frame ago, to count as what hit a monster: tiles, on top of its width. */
    private static final float BESIDE = 1.2f;
    /** Seconds after a monster swings at its target that the target's hurt is put down to the swing. */
    private static final float SWING = 1f;
    /** The game's ticks in a second: its monsters' timers count in these. */
    private static final float TICKS = 60f;

    private static final class Grudge {
        Monster on;
        float held, unseen, cooldown, swung = 99f;
        /** The spell it has raised its arm to cast, and the ticks until it leaves. */
        Spell loaded;
        float windup;
    }

    private static final class Shot {
        Monster by;
        float x, y;
    }

    private Level level;
    private IdentityHashMap<Monster, Integer> health = new IdentityHashMap<Monster, Integer>();
    private IdentityHashMap<Monster, Integer> spare = new IdentityHashMap<Monster, Integer>();
    private final IdentityHashMap<Monster, Grudge> grudges = new IdentityHashMap<Monster, Grudge>();
    private final List<Shot> shots = new ArrayList<Shot>();
    private final List<Monster> near = new ArrayList<Monster>();
    private final Vector3 aim = new Vector3();

    /** For the dev game's tools. */
    int started;
    private final List<String> news = new ArrayList<String>();

    /** Once a frame while the game runs, with the frame's seconds. */
    void frame(Game game, float seconds) {
        Level now = game.level;
        Player player = game.player;
        if (now != level) {
            level = now;
            health.clear();
            grudges.clear();
            shots.clear();
            news.clear();
            started = 0;
        }

        // The monsters the game is running: those near the player.
        near.clear();
        for (int i = 0; i < now.entities.size; i++) {
            Entity e = now.entities.get(i);
            if (!(e instanceof Monster) || !e.isActive) continue;
            Monster m = (Monster) e;
            if (!m.isAlive()) continue;
            if (Math.abs(m.x - player.x) > Hearing.REACH || Math.abs(m.y - player.y) > Hearing.REACH) continue;
            near.add(m);
        }

        // Who was hurt since the last frame, and by whom.
        spare.clear();
        for (int i = 0; i < near.size(); i++) {
            Monster m = near.get(i);
            Integer before = health.get(m);
            if (before != null && m.hp < before) hurt(m);
            spare.put(m, m.hp);
        }
        IdentityHashMap<Monster, Integer> swap = health;
        health = spare;
        spare = swap;

        // Where the monsters' shots are now, for the next frame's question.
        shots.clear();
        for (int i = 0; i < now.entities.size; i++) {
            Entity e = now.entities.get(i);
            if (!(e instanceof Projectile) || !e.isActive || !(e.owner instanceof Monster)) continue;
            Shot s = new Shot();
            s.by = (Monster) e.owner;
            s.x = e.x;
            s.y = e.y;
            shots.add(s);
        }

        for (Iterator<Map.Entry<Monster, Grudge>> all = grudges.entrySet().iterator(); all.hasNext(); ) {
            Map.Entry<Monster, Grudge> one = all.next();
            if (!fight(now, player, one.getKey(), one.getValue(), seconds)) all.remove();
        }
    }

    /** A monster has lost health: finds the monster behind it, if there is one, and sets the one on the other. */
    private void hurt(Monster victim) {
        Monster by = null;
        float nearest = BESIDE + victim.collision.x;
        for (int i = 0; i < shots.size(); i++) {
            Shot s = shots.get(i);
            if (s.by == victim) continue;
            float d = (float) Math.hypot(s.x - victim.x, s.y - victim.y);
            if (d < nearest) {
                nearest = d;
                by = s.by;
            }
        }
        if (by == null) {
            for (Map.Entry<Monster, Grudge> one : grudges.entrySet()) {
                if (one.getValue().on == victim && one.getValue().swung < SWING) by = one.getKey();
            }
        }
        Grudge has = grudges.get(victim);
        if (by == null) {
            // The player, most likely: a monster that has had its target long enough is the player's again.
            if (has != null && has.held >= HOLD) {
                grudges.remove(victim);
                note(kind(victim) + " left " + kind(has.on) + " (hurt by something else)");
            }
            return;
        }
        provoke(victim, by);
    }

    /** Sets a monster on the monster that hurt it, if Doom's rules let it. True if it now goes for it. */
    boolean provoke(Monster victim, Monster by) {
        if (victim == by || !alive(victim) || !alive(by) || !victim.hostile) return false;
        String mine = kind(victim), theirs = kind(by);
        if (theirs.equals("ARCH-VILE")) return false;
        if (mine.equals(theirs) && !formerHuman(mine)) return false;
        Grudge has = grudges.get(victim);
        if (has != null && has.on == by) {
            has.unseen = 0f;
            return true;
        }
        if (has != null && has.held < HOLD && alive(has.on)) return false;
        Grudge g = new Grudge();
        g.on = by;
        g.cooldown = 15f + Game.rand.nextInt(15); // a moment to turn round in
        grudges.put(victim, g);
        victim.alerted = true;
        started++;
        note(mine + " turned on " + theirs);
        return true;
    }

    /** For the dev game's tools: the last few things that happened. */
    private void note(String what) {
        news.add(what);
        if (news.size() > 4) news.remove(0);
    }

    private static String kind(Monster m) {
        return m.name == null ? "" : m.name.trim().toUpperCase(Locale.ROOT);
    }

    /** Doom's zombies shoot each other and answer for it; every other kind is spared by its own. */
    private static boolean formerHuman(String kind) {
        return kind.equals("ZOMBIEMAN") || kind.equals("SHOTGUN GUY") || kind.equals("CHAINGUNNER") || kind.equals("SS SOLDIER");
    }

    private static boolean alive(Monster m) {
        return m != null && m.isActive && m.isAlive();
    }

    /** One frame of one monster's fight with another. False when it is over. */
    private boolean fight(Level level, Player player, Monster m, Grudge g, float seconds) {
        Monster on = g.on;
        if (!alive(m) || !alive(on)) {
            note(kind(m) + " and " + kind(on) + ": " + (alive(m) ? "the second" : "the first") + " is dead");
            return false;
        }
        if (Math.abs(m.x - player.x) > Hearing.REACH || Math.abs(m.y - player.y) > Hearing.REACH) {
            note(kind(m) + " left " + kind(on) + " (too far from the player)");
            return false;
        }
        g.held += seconds;
        g.swung += seconds;
        float ticks = seconds * TICKS;
        if (g.loaded != null && (g.windup -= ticks) <= 0f) {
            // As the game aims a monster's spell at the player: from where its shots leave it, at the target's feet.
            aim.set(on.x, on.z, on.y).sub(m.x, m.z + m.projectileOffset, m.y).nor();
            g.loaded.cast(m, aim);
            g.loaded = null;
        }
        boolean sees = level.canSee(m.x, m.y, on.x, on.y);
        if (!sees) {
            g.unseen += seconds;
            // Its clock runs down all the same, and the game's own thinking has the monster meanwhile.
            g.cooldown = Math.max(0f, g.cooldown - seconds * TICKS);
            if (g.unseen < LOST) return true;
            note(kind(m) + " lost sight of " + kind(on));
            return false;
        }
        g.unseen = 0f;
        m.alerted = true;
        m.targetx = on.x;
        m.targety = on.y;
        if (m.floating) m.targetz = on.z;

        g.cooldown = Math.max(0f, g.cooldown - ticks);
        float dx = on.x - m.x, dy = on.y - m.y, dz = on.z - m.z;
        float flat = (float) Math.sqrt(dx * dx + dy * dy);
        float apart = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        boolean bite = m.reach > 0f && apart <= m.collision.x + m.reach;
        Spell spell = bite ? null : spell(m, flat);
        if (!bite && spell == null) return true; // nothing it can do from here: it walks on, and the game has its attacks

        boolean stunned = Peek.number(m, Monster.class, "stuntime", 0f) > 0f || m.isParalyzed();
        if (stunned || g.cooldown > ticks * 1.5f) {
            // Not yet. The game's clock is held with this one, or the game would have it attack the player meanwhile.
            Peek.set(m, Monster.class, "attacktimer", Math.max(g.cooldown, ticks * 2f));
            return true;
        }

        Peek.set(m, Monster.class, "attacktimer", 0f);
        if (bite) {
            m.attack(on); // the game's own: the swing, its sounds, and the hit when the swing lands
            g.swung = 0f;
        } else {
            // The arm goes up now and the spell leaves when the game's own would, part of the way through.
            m.setDirection(aim.set(dx, dy, 0f).nor());
            g.loaded = spell;
            g.windup = windup(m);
            Peek.thing(m, Monster.class, "attackTarget", on);
            Object swing = Peek.thing(m, Monster.class, "attackAnimation");
            if (swing instanceof SpriteAnimation) ((SpriteAnimation) swing).play();
            Peek.set(m, Monster.class, "stuntime", 30f); // it stands to shoot, as it does at the player
            Peek.set(m, Monster.class, "attacktimer",
                    Peek.number(m, Monster.class, "projectileAttackTime", 100f) + Game.rand.nextInt(30));
        }
        g.cooldown = Peek.number(m, Monster.class, "attacktimer", 60f);
        if (g.cooldown <= 0f) g.cooldown = 20f; // the attack didn't come off (a dodge): soon again
        return true;
    }

    /** Ticks from a monster raising its arm to its spell leaving: where its casting animation has the cast. */
    private static float windup(Monster m) {
        Object cast = Peek.thing(m, Monster.class, "castAnimation");
        if (!(cast instanceof SpriteAnimation)) return 0f;
        SpriteAnimation a = (SpriteAnimation) cast;
        if (a.actions == null || a.end < a.start) return 0f;
        for (Map.Entry<String, Array<AnimationAction>> at : a.actions.entrySet()) {
            if (at.getValue() == null) continue;
            for (AnimationAction act : at.getValue()) {
                if (!(act instanceof SpellCastAction)) continue;
                try {
                    float part = (Integer.parseInt(at.getKey().trim()) - a.start) / (float) (a.end + 1 - a.start);
                    return Math.max(0f, Math.min(60f, part * a.speed));
                } catch (NumberFormatException odd) {
                    return 0f;
                }
            }
        }
        return 0f;
    }

    /** A spell the monster can cast now at something this far off, or null. */
    private static Spell spell(Monster m, float far) {
        Array<Spell> known = m.spells;
        if (known == null || known.size == 0) return null;
        Spell picked = known.get(Game.rand.nextInt(known.size));
        if (picked == null || m.mp < picked.mpCost) return null;
        return far < picked.maxDistanceToTarget && far > picked.minDistanceToTarget ? picked : null;
    }

    /** For the dev game's tools: who is after whom. */
    String state() {
        if (grudges.isEmpty()) return "no fights (" + started + " so far)" + (news.isEmpty() ? "" : "; lately: " + news);
        StringBuilder out = new StringBuilder();
        for (Map.Entry<Monster, Grudge> one : grudges.entrySet()) {
            if (out.length() > 0) out.append(", ");
            out.append(kind(one.getKey())).append(" on ").append(kind(one.getValue().on));
        }
        return out.append(" (").append(started).append(" so far); lately: ").append(news).toString();
    }

    /** For the dev game's tools: the nearest monster of one kind is set on the nearest of another, as if hit by it. */
    String provoke(Level level, Player player, String victim, String by) {
        Monster a = nearest(level, player, victim, null);
        Monster b = nearest(level, player, by, a);
        if (a == null || b == null) return "no such two monsters near the player";
        Grudge has = grudges.get(a);
        if (has != null) has.held = HOLD;
        return provoke(a, b) ? kind(a) + " is set on " + kind(b) : kind(a) + " won't turn on " + kind(b);
    }

    private static Monster nearest(Level level, Player player, String name, Monster not) {
        Monster best = null;
        for (int i = 0; i < level.entities.size; i++) {
            Entity e = level.entities.get(i);
            if (!(e instanceof Monster) || e == not || !alive((Monster) e)) continue;
            Monster m = (Monster) e;
            if (!kind(m).contains(name.trim().toUpperCase(Locale.ROOT))) continue;
            if (Math.abs(m.x - player.x) > Hearing.REACH || Math.abs(m.y - player.y) > Hearing.REACH) continue;
            if (best == null || Math.hypot(m.x - player.x, m.y - player.y) < Math.hypot(best.x - player.x, best.y - player.y)) best = m;
        }
        return best;
    }
}
