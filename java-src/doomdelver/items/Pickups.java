package doomdelver.items;

import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Armor;
import com.interrupt.dungeoneer.entities.items.Decoration;
import com.interrupt.dungeoneer.entities.items.Food;
import com.interrupt.dungeoneer.entities.items.FusedBomb;
import com.interrupt.dungeoneer.entities.items.Gun;
import com.interrupt.dungeoneer.entities.items.ItemStack;
import com.interrupt.dungeoneer.entities.items.Note;
import com.interrupt.dungeoneer.entities.items.Scroll;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.managers.EntityManager;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * Walking over a thing picks it up, as in Doom, and a line says what it was.
 *
 * In Delver an item is picked up by looking at it and pressing Use, which is a stop in front of every clip
 * in a Doom map. Here an item the player walks onto is picked up with the game's own pickup, so everything
 * the game does with it still happens: ammo joins its pile, a full pack says so. Doom's habits on top of
 * that:
 *
 * What heals is used on the spot (food is eaten, a scroll of health read) and is left lying while the player
 * is at full health, to come back for; the two small bonuses are always taken. Doom's power-ups, the mod's own
 * things ({@link Powerups}), are used on the spot too, as Doom's are. Everything else goes into the
 * pack: other scrolls and potions are not used for the player. A gun the player already carries is taken for
 * its ammo, two of that ammo's small pickups (one for a pistol), in place of a second gun in the pack. Armour
 * better than what is worn is put on, and armour that is no better is left lying.
 *
 * What the player has carried and put down again is never picked up this way, or nothing could be dropped:
 * Use still picks it up. The game's own walk-over things (gold, its keys) are the game's still, and its
 * clutter that is only there to throw (bones, bombs) is left alone.
 */
final class Pickups {
    /** How near a thing has to be, in tiles: about Doom's player and a pickup touching. */
    private static final float REACH = 0.55f;
    /** How far above or below the player's feet it may lie: a step, not a ledge. */
    private static final float STEP = 0.8f;
    /** The player has left a thing behind when they are this far from it. */
    private static final float AWAY = 1.3f;
    /** Seconds the line stays up. */
    private static final float SHOWN = 2.5f;
    /** A gun's ammo, and the small pickup of it in the mod's things, which says how much a spare gun is worth. */
    private static final String[][] SMALL = {{"BULLET", "Bullets"}, {"SHELL", "Shells"}, {"ROCKET", "Rocket"}, {"CELL", "Cell"}};
    /** Where the mod's things are defined: its own set, and the copy My Maps makes with Doom's sounds and sprites. */
    private static final String[] SETS = {"Doom Delver", "Doom Delver SFX"};

    private Level level;
    private Player player;
    /** Everything the player has had in the pack or worn since coming into this level: never walked onto again. */
    private final IdentityHashMap<Item, Boolean> carried = new IdentityHashMap<Item, Boolean>();
    /** Things the pack had no room for, until the player has walked away from them: said once, not every frame. */
    private final IdentityHashMap<Item, Boolean> refused = new IdentityHashMap<Item, Boolean>();

    /** For the dev game's tools. */
    String last = "nothing picked up yet";
    int taken;

    /** Once a frame while the game runs. */
    void frame(Game game) {
        Level now = game.level;
        Player p = game.player;
        if (now != level || p != player) {
            level = now;
            player = p;
            carried.clear();
            refused.clear();
        }
        remember(p);
        for (Iterator<Map.Entry<Item, Boolean>> all = refused.entrySet().iterator(); all.hasNext(); ) {
            Item item = all.next().getKey();
            if (!item.isActive || Math.hypot(item.x - p.x, item.y - p.y) > AWAY) all.remove();
        }

        Array<Entity> things = now.entities;
        for (int i = 0; i < things.size; i++) {
            Entity e = things.get(i);
            if (!(e instanceof Item) || !e.isActive) continue;
            if (Math.abs(e.x - p.x) > REACH || Math.abs(e.y - p.y) > REACH || Math.abs(e.z - p.z) > STEP) continue;
            Item item = (Item) e;
            if (item.isPickup || carried.containsKey(item) || refused.containsKey(item)) continue;
            if (item instanceof Decoration || item instanceof FusedBomb || item instanceof Note) continue;
            if (Math.hypot(e.x - p.x, e.y - p.y) > REACH) continue;
            // Still in the air (thrown, dropped by a dying monster): the game's pickup won't have it either.
            if (Math.abs(e.xa) >= 0.01f || Math.abs(e.ya) >= 0.01f || Math.abs(e.za) >= 0.01f) continue;
            if (!now.canSee(p.x, p.y, e.x, e.y)) continue;
            int before = things.size;
            take(p, item);
            if (things.size < before) i--; // the game took it out of the level as it went into the pack
        }
        remember(p);
    }

    private void remember(Player p) {
        for (int i = 0; i < p.inventory.size; i++) {
            Item item = p.inventory.get(i);
            if (item != null) carried.put(item, Boolean.TRUE);
        }
        if (p.equippedItems != null) {
            for (Item worn : p.equippedItems.values()) {
                if (worn != null) carried.put(worn, Boolean.TRUE);
            }
        }
    }

    private void take(Player p, Item item) {
        String name = item.name == null ? "" : item.name.trim();
        String lower = name.toLowerCase(Locale.ROOT);
        // What heals is used where it lies, as Doom's health is: food, and the scrolls that stand for the spheres.
        boolean heals = item instanceof Food || (item instanceof Scroll && lower.contains("health"));
        if (heals && !lower.contains("bonus") && p.hp >= p.getMaxHp()) return;
        boolean power = Powerups.is(item);

        if (item instanceof Gun && has(p, name) && spare(p, (Gun) item)) return;

        if (item instanceof Armor && !wanted(p, (Armor) item)) return;

        // The game has two pickups. Its walk-over one (doPickup) eats, reads or drinks the thing on the spot;
        // the one Use ends in puts it in the pack. A potion nobody has tasted is not drunk for the player.
        if (heals || power) useUp(p, item);
        else item.use(p, 0f, 0f);
        boolean got = !item.isActive || p.inventory.contains(item, true);
        if (!got) {
            refused.put(item, Boolean.TRUE); // the game has said there is no room
            return;
        }
        if (item instanceof Armor) wear(p, (Armor) item);
        said(power ? Powerups.line(name) : item instanceof Weapon ? "You got the " + lower + "!" : "Picked up " + a(name) + ".");
    }

    /**
     * The game's walk-over pickup puts the thing in the pack and uses it from there. With no room in the pack
     * it uses the thing all the same, leaves it lying to be used again, and then fails looking for it in the
     * pack. So with a full pack the last place in it is lent for the moment the thing is there.
     */
    private static void useUp(Player p, Item item) {
        Array<Item> pack = p.inventory;
        int lent = -1;
        Item kept = null;
        if (pack.size >= p.inventorySize && !pack.contains(null, true)) {
            lent = Math.min(pack.size, p.inventorySize) - 1;
            kept = pack.get(lent);
            pack.set(lent, null);
        }
        try {
            item.doPickup(p);
        } finally {
            if (lent >= 0) {
                pack.set(lent, kept);
                Game.RefreshUI();
            }
        }
    }

    /** Whether the player carries a gun of this name already. */
    private static boolean has(Player p, String name) {
        for (int i = 0; i < p.inventory.size; i++) {
            Item item = p.inventory.get(i);
            if (item instanceof Gun && item.name != null && item.name.trim().equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    /**
     * A second gun of a kind the player carries is taken for its ammo. False if it can't be (not one of the
     * mod's ammo kinds, no room for a new pile): the gun is then picked up as it is.
     */
    private boolean spare(Player p, Gun gun) {
        String small = null;
        for (String[] kind : SMALL) {
            if (kind[0].equalsIgnoreCase(gun.ammoType)) small = kind[1];
        }
        if (small == null || EntityManager.instance == null) return false;
        Entity model = null;
        String from = null;
        for (int s = 0; s < SETS.length && model == null; s++) {
            model = EntityManager.instance.getEntityTemplate(SETS[s], small);
            from = SETS[s];
        }
        if (!(model instanceof ItemStack)) return false;
        // Doom's guns come with two clips' worth; a pistol, which Doom's zombies drop as one clip, with one.
        int rounds = ((ItemStack) model).count * (Slots.number(gun) == 2 ? 1 : 2);

        ItemStack pile = null;
        for (int i = 0; i < p.inventory.size && pile == null; i++) {
            Item item = p.inventory.get(i);
            if (item instanceof ItemStack && gun.ammoType.equalsIgnoreCase(((ItemStack) item).stackType)) pile = (ItemStack) item;
        }
        if (pile != null) {
            pile.count += rounds;
        } else {
            Entity made = EntityManager.instance.getEntity(from, small);
            if (!(made instanceof ItemStack)) return false;
            ((ItemStack) made).count = rounds;
            if (!p.addToInventory((ItemStack) made)) return false;
        }
        gun.isActive = false; // the level drops it, as it drops a thing picked up
        com.interrupt.dungeoneer.Audio.playSound(gun.pickupSound, 0.3f, 1f);
        Game.RefreshUI();
        String ammo = ((ItemStack) model).name == null ? small : ((ItemStack) model).name.trim();
        String what = ammo.toLowerCase(Locale.ROOT);
        if (!what.endsWith("s")) what += "s";
        said("Took " + rounds + " " + what + " from a spare " + gun.name.trim().toLowerCase(Locale.ROOT) + ".");
        return true;
    }

    /**
     * Armour no better than what is worn is left lying, as Doom leaves armour the player has no use for.
     * A piece that protects nothing (a ring, an amulet) is for what else it does, and is always taken.
     */
    private static boolean wanted(Player p, Armor piece) {
        Item worn = p.equippedItems == null || piece.equipLoc == null ? null : p.equippedItems.get(piece.equipLoc);
        return !(worn instanceof Armor) || piece.armor <= 0 || ((Armor) worn).armor < piece.armor;
    }

    /** Armour goes on if nothing is worn there, or what is worn is weaker. The piece taken off stays in the pack. */
    private static void wear(Player p, Armor piece) {
        if (piece.equipLoc == null || !p.inventory.contains(piece, true)) return;
        Item worn = p.equippedItems == null ? null : p.equippedItems.get(piece.equipLoc);
        if (worn == null || (worn instanceof Armor && ((Armor) worn).armor < piece.armor)) p.equipArmor(piece, true);
    }

    private void said(String line) {
        taken++;
        last = line;
        Game.ShowMessage(line, SHOWN);
    }

    /** "a clip", "an armor bonus", "bullets": the thing's own name as it reads in a sentence. */
    static String a(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.isEmpty()) return "something";
        // Bullets, shells, leather boots: no "a". A bonus, a cuirass and a chassis are one thing each.
        if (n.endsWith("s") && !n.endsWith("ss") && !n.endsWith("us") && !n.endsWith("is")) return n;
        return ("aeiou".indexOf(n.charAt(0)) >= 0 ? "an " : "a ") + n;
    }
}
