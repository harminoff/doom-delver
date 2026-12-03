package doomdelver.items;

import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Scroll;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.gfx.GlRenderer;
import com.interrupt.dungeoneer.gfx.WorldChunk;
import com.interrupt.dungeoneer.statuseffects.PoisonEffect;
import com.interrupt.dungeoneer.statuseffects.StatusEffect;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.dungeoneer.tiles.TileData;
import com.interrupt.managers.EntityManager;

import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Doom's power-ups, as far as mod data can't make them.
 *
 * The things themselves are the mod's own scrolls (data/entities.dat), each carrying one of the game's timed
 * effects under a name of its own, so the game times them, shows the time left, saves them and takes the
 * invulnerable player's damage away, all without this code. What the game has no effect for is done here,
 * each frame, for as long as the player has the effect by that name:
 *
 * The radiation suit: floors don't hurt. Without this code the suit's effect stops every physical hurt, a
 * floor's among them, which is the nearest mod data comes; with it, that is put back to nothing and the
 * level's hurting floors are switched off instead (a floor hurts by its kind of tile, and the kinds are
 * shared, so they are off for the monsters too), and the poison a damaging floor that isn't a liquid gives is
 * taken off again.
 *
 * The light goggles: the level is drawn fully lit. Without this code they do nothing.
 *
 * Doom's colours: the screen is washed pale while the player is invulnerable and green in the suit, and
 * blinks in the last four seconds, as Doom's does. The invulnerable player's floors are switched off too.
 *
 * And as in Doom the three end when the player leaves the map.
 */
final class Powerups {
    static final String INVULNERABLE = "INVULNERABLE", SUIT = "RADIATION SUIT", GOGGLES = "LIGHT GOGGLES";
    /** The mod's power-ups, by the names of its things: used as they are walked onto. */
    private static final String[] THINGS = {"Invulnerability", "Radiation Suit", "Light Goggles", "Computer Map", "Partial Invisibility"};
    /** Where the mod's things are defined: its own set, and the copy My Maps makes with Doom's sounds and sprites. */
    private static final String[] SETS = {"Doom Delver", "Doom Delver SFX"};

    /** An effect's timer counts sixty to the second. */
    private static final float SECOND = 60f;
    /** The screen blinks for this long before an effect ends, changing this often. */
    private static final float WARNING = 4f * SECOND, BLINK = 14f;
    /** The length given to the game's screen flash while it is this code's: how the next frame knows it. */
    private static final float OURS = 977.5f;

    /** The kinds of floor switched off for the suit, and what each took. */
    private final IdentityHashMap<TileData, Integer> hurting = new IdentityHashMap<TileData, Integer>();
    private Level safe;
    private boolean lit;
    /** The game and the map the player was last seen in, the map by its file. */
    private Game played;
    private String map;

    /** For the dev game's tools. */
    String last = "no power-up";

    /** Whether a thing lying about is one of the mod's power-ups. */
    static boolean is(Item item) {
        if (!(item instanceof Scroll) || item.name == null) return false;
        String name = item.name.trim();
        for (String thing : THINGS) {
            if (thing.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    /** What is said as one is picked up. */
    static String line(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith("y")) return name.substring(0, 1).toUpperCase(Locale.ROOT) + lower.substring(1) + "!";
        return "Picked up " + Pickups.a(name) + ".";
    }

    /** Once a frame while the game runs. */
    void frame(Game game) {
        Player p = game.player;
        Level now = game.level;
        // Another map in the same game: the player has travelled. A game loaded is another game. (The game
        // makes the player anew on the way and shows another screen, so neither is a test of it.)
        String here = now.levelFileName;
        if (game == played && map != null && here != null && !here.equals(map)) {
            end(p, INVULNERABLE);
            end(p, SUIT);
            end(p, GOGGLES);
        }
        played = game;
        if (here != null) map = here;

        StatusEffect invulnerable = on(p, INVULNERABLE), suit = on(p, SUIT), goggles = on(p, GOGGLES);
        floors(now, p, suit, invulnerable != null);
        light(goggles != null);
        tint(invulnerable, suit);

        StringBuilder state = new StringBuilder();
        say(state, "invulnerable", invulnerable);
        say(state, "radiation suit", suit);
        say(state, "light goggles", goggles);
        if (state.length() == 0) state.append("no power-up");
        last = state + "; " + hurting.size() + " kinds of floor made safe, level " + (lit ? "fully lit" : "lit as it is");
    }

    /** The game has been left: everything this code changed outside the player is put back. */
    void off() {
        restore();
        if (lit) lighting(true);
        if (Game.flashLength == OURS) Game.flashTimer = 0f;
    }

    /** For the dev game's tools: one of the mod's power-ups at the player's feet, or so many tiles ahead of them. */
    static String give(Game game, String name, float ahead) {
        if (EntityManager.instance == null) return "no entities yet";
        String wanted = null;
        for (String thing : THINGS) {
            if (thing.replace(" ", "").equalsIgnoreCase(name.replace(" ", ""))) wanted = thing;
        }
        if (wanted == null) return "no power-up called " + name;
        Entity made = null;
        for (int s = 0; s < SETS.length && made == null; s++) made = EntityManager.instance.getEntity(SETS[s], wanted);
        if (made == null) return wanted + " isn't among the mod's things";
        made.x = game.player.x + (float) Math.sin(game.player.rot) * ahead;
        made.y = game.player.y + (float) Math.cos(game.player.rot) * ahead;
        made.z = game.player.z;
        game.level.SpawnEntity(made);
        return wanted + " put at the player's feet" + (ahead != 0f ? ", " + ahead + " ahead" : "");
    }

    private static void say(StringBuilder state, String what, StatusEffect effect) {
        if (effect == null) return;
        if (state.length() > 0) state.append(", ");
        state.append(what).append(' ').append(Math.round(effect.timer / SECOND)).append(" s");
    }

    private static StatusEffect on(Player p, String name) {
        Array<StatusEffect> all = p.statusEffects;
        if (all == null) return null;
        for (int i = 0; i < all.size; i++) {
            StatusEffect e = all.get(i);
            if (e != null && e.active && e.timer > 0f && name.equals(e.name)) return e;
        }
        return null;
    }

    private static void end(Player p, String name) {
        StatusEffect e = on(p, name);
        if (e != null) e.timer = 0f; // the game takes it off on its next turn
    }

    /**
     * Floors are switched off for the invulnerable player as well: the game would take nothing from them, but
     * it flashes the screen red at every hurt it works out, and a floor hurts twice a second.
     */
    private void floors(Level now, Player p, StatusEffect suit, boolean invulnerable) {
        if (suit == null && !invulnerable) {
            restore();
            return;
        }
        if (suit != null) suit.damageMod = 1f;
        if (safe != now) {
            restore();
            Tile[] tiles = now.tiles;
            if (tiles != null) {
                for (Tile t : tiles) {
                    if (t == null || t.data == null || t.data.hurts <= 0) continue;
                    hurting.put(t.data, t.data.hurts);
                    t.data.hurts = 0;
                }
            }
            safe = now;
        }
        Array<StatusEffect> all = p.statusEffects;
        for (int i = 0; all != null && i < all.size; i++) {
            StatusEffect e = all.get(i);
            if (suit != null && e instanceof PoisonEffect && e.active) e.timer = 0f;
        }
    }

    private void restore() {
        for (Map.Entry<TileData, Integer> kind : hurting.entrySet()) kind.getKey().hurts = kind.getValue();
        hurting.clear();
        safe = null;
    }

    private void light(boolean goggles) {
        GlRenderer renderer = GameManager.renderer;
        if (renderer == null) return;
        if (goggles && renderer.enableLighting) lighting(false);
        else if (!goggles && lit) lighting(true);
    }

    /**
     * The game works its lighting into the level's surfaces as it builds them, so turning lighting off or on
     * means building them again: a moment's pause as the goggles go on and as they wear off.
     */
    private void lighting(boolean on) {
        GlRenderer renderer = GameManager.renderer;
        lit = !on;
        if (renderer == null) return;
        renderer.enableLighting = on;
        Array<WorldChunk> chunks = renderer.chunks;
        for (int i = 0; chunks != null && i < chunks.size; i++) {
            WorldChunk chunk = chunks.get(i);
            if (chunk != null) chunk.refresh();
        }
    }

    /**
     * The game's own screen flash, held at one strength for as long as the effect lasts. In the suit a flash
     * of the game's (a hit, a trap) is let run to its end first. The invulnerable player's isn't: the game
     * flashes red at a hit that takes nothing, and that is cut to the one frame it can't be kept from.
     */
    private static void tint(StatusEffect invulnerable, StatusEffect suit) {
        StatusEffect shown = invulnerable != null ? invulnerable : suit;
        boolean ours = Game.flashLength == OURS;
        if (shown != null && shown.timer < WARNING && ((int) (shown.timer / BLINK) & 1) == 1) shown = null;
        if (shown == null) {
            if (ours && Game.flashTimer > 0f) Game.flashTimer = 0f;
            return;
        }
        if (Game.flashTimer > 0f && !ours && shown != invulnerable) return;
        float strength;
        if (shown == invulnerable) {
            Game.flashColor.set(0.92f, 0.92f, 0.84f, 1f);
            strength = 0.3f;
        } else {
            Game.flashColor.set(0.1f, 0.85f, 0.15f, 1f);
            strength = 0.16f;
        }
        Game.flashLength = OURS;
        Game.flashTimer = strength * OURS;
    }
}
