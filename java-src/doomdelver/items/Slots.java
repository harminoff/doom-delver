package doomdelver.items;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Gun;
import com.interrupt.dungeoneer.entities.items.Sword;
import com.interrupt.dungeoneer.game.Game;

import java.util.IdentityHashMap;
import java.util.Locale;

/**
 * Doom's weapon numbers: 1 the blade, 2 the pistol, 3 the shotguns, 4 the chaingun, 5 the rocket launcher,
 * 6 the plasma gun, 7 the storm cannon (the mod's BFG).
 *
 * Delver's number keys choose the quick slots, whatever is in them, and a gun picked up lands in the first
 * empty place. So the numbers are made true by putting the guns where the keys look: a gun new to the pack
 * changes places with whatever is in the quick slot of its number, and comes to hand, as a new gun does in
 * Doom. That is done once, as the gun arrives; where the player moves things afterwards is theirs. The keys
 * themselves stay the game's.
 *
 * Two things the quick slots can't do are done here, a frame after the key (the game has had the key by
 * then, and did nothing with it or put the gun away):
 *
 * A number past the last quick slot (Delver starts with five) chooses the gun of that number from wherever
 * it is in the pack.
 *
 * Both shotguns are number 3. The one picked up last has the slot; 3 pressed with it in hand changes it for
 * the other, as Doom II's 3 does.
 */
final class Slots {
    /** Frames a new gun goes on trying to come to hand: the game won't change guns in the middle of a shot. */
    private static final int TRIES = 90;

    private Player player;
    private final IdentityHashMap<Item, Boolean> known = new IdentityHashMap<Item, Boolean>();
    private Item coming;
    private int tries;
    /** What was in hand, and where, before the game last ran: to see what a key did. */
    private Integer heldAt;

    /** For the dev game's tools: a number key pressed, since a tool can't press one. */
    private static volatile int pressed;
    String last = "no gun placed yet";

    static void press(int number) {
        pressed = number;
    }

    /** Doom's number for a thing in the pack: 0 for one that has none. */
    static int number(Item item) {
        if (item instanceof Sword) return 1;
        if (!(item instanceof Gun) || item.name == null) return 0;
        String n = item.name.toLowerCase(Locale.ROOT);
        if (n.contains("pistol")) return 2;
        if (n.contains("shotgun")) return 3;
        if (n.contains("chaingun")) return 4;
        if (n.contains("rocket")) return 5;
        if (n.contains("plasma")) return 6;
        if (n.contains("storm cannon") || n.contains("bfg")) return 7;
        return 0;
    }

    /** Once a frame while the game runs. */
    void frame(Game game) {
        Player p = game.player;
        Array<Item> pack = p.inventory;
        if (p != player) {
            // A new game, a loaded one, or the starting kit dealt again: what is in the pack is where it is.
            player = p;
            known.clear();
            coming = null;
            for (int i = 0; i < pack.size; i++) {
                if (pack.get(i) != null) known.put(pack.get(i), Boolean.TRUE);
            }
            asDealt(p);
            heldAt = p.heldItem;
            return;
        }

        keys(p);

        for (int i = 0; i < pack.size; i++) {
            Item item = pack.get(i);
            if (item == null || known.containsKey(item)) continue;
            known.put(item, Boolean.TRUE);
            int number = number(item);
            if (number == 0) continue;
            boolean second = false; // another of the very same gun: nothing to place, nothing to draw
            for (int j = 0; j < pack.size; j++) {
                Item other = pack.get(j);
                if (other != null && other != item && other.name != null && other.name.equalsIgnoreCase(item.name) && number(other) == number) second = true;
            }
            if (second) continue;
            int at = place(p, item, number);
            if (item instanceof Gun) {
                coming = item;
                tries = TRIES;
            }
            last = item.name + " to " + (at == number - 1 ? "slot " + number : "place " + (at + 1) + " in the pack (no quick slot " + number + ")");
        }

        if (coming != null) {
            int at = pack.indexOf(coming, true);
            if (at < 0 || --tries < 0 || p.GetHeldItem() == coming) {
                coming = null;
            } else {
                p.ChangeHeldItem(at, true); // does nothing while the hand is busy with a shot
                if (p.GetHeldItem() == coming) coming = null;
            }
        }
        heldAt = p.heldItem;
    }

    /**
     * A game starts with the pistol in the first quick slot, as the game deals the kit, and the blade after
     * it. Doom has the blade on 1 and the pistol on 2. Only that one arrangement is touched: a pack whose
     * first slot holds anything else has been arranged by the player.
     */
    private void asDealt(Player p) {
        Array<Item> pack = p.inventory;
        if (pack.size < 2 || p.hotbarSize < 2 || number(pack.get(0)) != 2) return;
        Item pistol = pack.get(0);
        int blade = -1;
        for (int i = 1; i < pack.size && blade < 0; i++) {
            if (pack.get(i) instanceof Sword) blade = i;
        }
        if (blade < 0) return;
        swap(p, 0, blade);
        place(p, pistol, 2);
        last = "the kit as dealt: blade to slot 1, pistol to slot 2";
    }

    /** Puts a thing in the quick slot of its number, if there is one. Where it is afterwards. */
    private static int place(Player p, Item item, int number) {
        Array<Item> pack = p.inventory;
        int from = pack.indexOf(item, true), to = number - 1;
        if (from < 0 || from == to || to >= p.hotbarSize || to >= pack.size) return from;
        if (number == 1 && pack.get(to) instanceof Sword) return from; // one blade has the slot already
        swap(p, from, to);
        return to;
    }

    private static void swap(Player p, int a, int b) {
        Array<Item> pack = p.inventory;
        Item first = pack.get(a);
        pack.set(a, pack.get(b));
        pack.set(b, first);
        p.heldItem = moved(p.heldItem, a, b);
        p.selectedBarItem = moved(p.selectedBarItem, a, b);
        Game.RefreshUI();
    }

    private static Integer moved(Integer at, int a, int b) {
        if (at == null) return null;
        return at == a ? Integer.valueOf(b) : at == b ? Integer.valueOf(a) : at;
    }

    /** The number keys the game's quick slots don't answer as Doom would. */
    private void keys(Player p) {
        int key = pressed;
        pressed = 0;
        for (int n = 1; key == 0 && n <= 9; n++) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.NUM_0 + n)) key = n;
        }
        if (key == 0) return;
        Array<Item> pack = p.inventory;

        if (key > p.hotbarSize) {
            // The game has no slot for this number and did nothing: the gun of that number, wherever it is.
            for (int i = 0; i < pack.size; i++) {
                if (pack.get(i) instanceof Gun && number(pack.get(i)) == key) {
                    if (p.GetHeldItem() != pack.get(i)) p.ChangeHeldItem(i, true);
                    last = "key " + key + ": " + pack.get(i).name + " from the pack";
                    return;
                }
            }
            return;
        }

        // The gun in the slot was in hand, and the game has put it away: with another gun of the number in the
        // pack that is Doom II's change of shotgun.
        int slot = key - 1;
        if (slot >= pack.size || !(pack.get(slot) instanceof Gun) || number(pack.get(slot)) != key) return;
        if (heldAt == null || heldAt != slot || p.heldItem != null) return;
        for (int i = 0; i < pack.size; i++) {
            if (i == slot || !(pack.get(i) instanceof Gun) || number(pack.get(i)) != key) continue;
            swap(p, i, slot);
            p.ChangeHeldItem(slot, true);
            last = "key " + key + ": changed to " + pack.get(slot).name;
            return;
        }
    }
}
