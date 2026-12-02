package doomdelver.menu;

import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.utils.JsonUtil;

/**
 * Doom's pistol start: the player goes into a map as a new game's player would, with the starting kit and
 * nothing else.
 *
 * The game makes a new game's player from the mods' data/player.dat. That file is read again here, and what
 * it says of health, level, skills and what is carried replaces the same on the player in the game. Gold,
 * the size of the pack and the game's own record of the run stay as they are.
 */
final class PistolStart {
    private PistolStart() {
    }

    static void apply(Game game) {
        Player to = game.player;
        Player from = JsonUtil.fromJson(Player.class, Game.findInternalFileInMods("data/" + Game.gameData.playerDataFile));
        if (from == null) throw new IllegalStateException("the starting player couldn't be read");

        to.heldItem = null;
        to.selectedBarItem = null;
        to.hovering = null;
        to.equippedItems.clear();
        to.inventory.clear();
        if (to.statusEffects != null) to.statusEffects.clear();
        to.keys = 0;

        to.maxHp = from.maxHp;
        to.hp = from.hp;
        to.maxMp = from.maxMp;
        to.mp = from.mp;
        to.level = from.level;
        to.exp = from.exp;
        to.ac = from.ac;
        to.atk = from.atk;
        to.STR = from.STR;
        to.DEF = from.DEF;
        to.DEX = from.DEX;
        to.SPD = from.SPD;
        to.INT = from.INT;
        to.stats = from.stats;

        // The game hands the kit out from this list and empties it, as it does for a new game.
        to.startingInventory = from.startingInventory;
        to.makeStartingInventory();
        try {
            Game.RefreshUI();
        } catch (RuntimeException noHud) {
            // The pack is right all the same; its windows catch up when they are next opened.
        }
    }
}
