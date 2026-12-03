package doomdelver.monsters;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.Audio;
import com.interrupt.dungeoneer.entities.Door;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.PathNode;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Gun;
import com.interrupt.dungeoneer.entities.items.ItemStack;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.tiles.Tile;

import java.util.Arrays;
import java.util.IdentityHashMap;

/**
 * Monsters hear the player's guns, and once awake keep after the player, as Doom's do.
 *
 * Delver wakes a monster only when it sees the player, and a monster that has lost sight of the player gives
 * up as soon as the way to them is longer than sixteen steps. Two things are done about that here.
 *
 * A shot is heard. The noise spreads from the player's tile through every opening between tiles, round
 * corners and across gaps no one could walk, and stops at walls and at shut doors, as Doom's does at a closed
 * door. Every sleeping monster it reaches wakes. It reaches no further than {@value #REACH} tiles each way,
 * because the game only lets a monster think that near the player. A monster set to wait until it sees the
 * player (the game's ambush mode) is deaf, as Doom's ambush monsters are, and one with no way to walk to the
 * player is left asleep until it sees them.
 *
 * The trail is longer. The game marks each place a monster can stand with its distance from the player, up
 * to sixteen steps, and an awake monster walks down those numbers. Here the same count is carried on past
 * sixteen into every place the game left unmarked, so a monster that heard a shot three rooms away has a way
 * to come. Nothing else about the chase is touched: it is the game's own.
 */
final class Hearing {
    /** Tiles each way from the player inside which the game runs a monster's thinking (Monster.tick). */
    static final int REACH = 17;
    /** Steps the trail is carried on to. A way longer than this inside the box above is a maze. */
    private static final int FAR = 240;
    /** What the game writes in a place it has no distance for (PathNode.reset). */
    private static final short NONE = 32767;
    /** Frames between counts of the trail while the player stands in one place: doors open, lifts move. */
    private static final int AGAIN = 30;
    /** How many of the monsters a shot wakes make their sound. All of them at once is a wall of noise. */
    private static final int VOICES = 3;

    private Level level;
    private Gun gun;
    private float cycle;
    private int ammo;

    private Array<PathNode> nodes;
    private int count;
    private IdentityHashMap<PathNode, Integer> index;
    private short[] far;
    private int[] queue;
    private PathNode from;
    private int since;

    /** For the dev game's tools. */
    String last = "no shot heard yet";
    int shots;

    /** Once a frame while the game runs. {@code noise}: a shot the dev tools ask for. */
    void frame(Game game, boolean noise) {
        Level now = game.level;
        Player player = game.player;
        if (now != level) {
            level = now;
            gun = null;
            index = null;
            from = null;
            last = "no shot heard yet";
            shots = 0;
        }
        boolean shot = fired(player);
        trail(player);
        if (shot || noise) wake(now, player);
    }

    /** For the dev game's tools: how many steps the trail gives from where this monster stands, -1 for none. */
    private int steps(Monster m) {
        if (index == null || far == null) return -1;
        PathNode at = Game.pathfinding.GetNodeAt(m.x, m.y, m.z);
        Integer i = at == null ? null : index.get(at);
        return i == null ? -1 : far[i];
    }

    /**
     * Whether the gun in the player's hand has gone off since the last frame: its cycle has started again
     * and a round is gone. A click on an empty gun starts the cycle too, and is not a shot.
     */
    private boolean fired(Player player) {
        Item held = player.GetHeldItem();
        if (!(held instanceof Gun)) {
            gun = null;
            return false;
        }
        Gun g = (Gun) held;
        float c = Peek.number(g, Gun.class, "cycleTimer", -1f);
        boolean uses = g.ammoType != null && !g.ammoType.isEmpty();
        int rounds = uses ? rounds(player, g.ammoType) : 0;
        boolean cycled = Peek.has(Gun.class, "cycleTimer") ? c > cycle + 0.5f : uses;
        boolean shot = g == gun && cycled && (!uses || rounds < ammo);
        gun = g;
        cycle = c;
        ammo = rounds;
        return shot;
    }

    private static int rounds(Player player, String kind) {
        int n = 0;
        if (player.inventory == null) return 0;
        for (int i = 0; i < player.inventory.size; i++) {
            Item item = player.inventory.get(i);
            if (item instanceof ItemStack && kind.equals(((ItemStack) item).stackType)) n += ((ItemStack) item).count;
        }
        return n;
    }

    /** Spreads the noise of a shot from the player and wakes what hears it. */
    private void wake(Level level, Player player) {
        shots++;
        int side = REACH * 2 + 1;
        int ox = (int) Math.floor(player.x) - REACH, oy = (int) Math.floor(player.y) - REACH;
        boolean[] shut = new boolean[side * side];
        for (int i = 0; i < level.entities.size; i++) {
            Entity e = level.entities.get(i);
            if (!(e instanceof Door) || !e.isActive) continue;
            Door door = (Door) e;
            if (door.doorState != Door.DoorState.CLOSED && door.doorState != Door.DoorState.STUCK) continue;
            int x = (int) Math.floor(e.x) - ox, y = (int) Math.floor(e.y) - oy;
            if (x >= 0 && y >= 0 && x < side && y < side) shut[x + y * side] = true;
        }

        boolean[] heard = new boolean[side * side];
        int[] todo = new int[side * side];
        int head = 0, tail = 0;
        heard[REACH + REACH * side] = true;
        todo[tail++] = REACH + REACH * side;
        while (head < tail) {
            int at = todo[head++];
            int x = at % side, y = at / side;
            Tile here = level.getTileOrNull(x + ox, y + oy);
            if (here == null) continue;
            for (int d = 0; d < 4; d++) {
                int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), ny = y + (d == 2 ? 1 : d == 3 ? -1 : 0);
                if (nx < 0 || ny < 0 || nx >= side || ny >= side) continue;
                int to = nx + ny * side;
                if (heard[to] || shut[to]) continue;
                Tile there = level.getTileOrNull(nx + ox, ny + oy);
                if (there == null || there.blockMotion || there.IsSolid()) continue;
                // An opening between the two: the lower ceiling above the higher floor.
                if (Math.min(here.ceilHeight, there.ceilHeight) - Math.max(here.floorHeight, there.floorHeight) < 0.05f) continue;
                heard[to] = true;
                todo[tail++] = to;
            }
        }

        int woke = 0, deaf = 0, furthest = -1, lost = 0;
        for (int i = 0; i < level.entities.size; i++) {
            Entity e = level.entities.get(i);
            if (!(e instanceof Monster) || !e.isActive) continue;
            Monster m = (Monster) e;
            if (!m.isAlive() || !m.hostile || m.alerted) continue;
            int x = (int) Math.floor(m.x) - ox, y = (int) Math.floor(m.y) - oy;
            if (x < 0 || y < 0 || x >= side || y >= side || !heard[x + y * side]) continue;
            if (m.ambushMode != Monster.AmbushMode.None) {
                deaf++;
                continue;
            }
            // One with no way to the player (up on a ledge, behind bars) the game would put straight back to
            // sleep, having made its noise for nothing. It wakes when it sees the player, as it always did.
            int way = steps(m);
            if (way < 0) {
                lost++;
                continue;
            }
            m.alerted = true;
            // As the game does when a monster wakes by sight: it doesn't attack in the same breath.
            Peek.set(m, Monster.class, "attacktimer", 40 + Game.rand.nextInt(20));
            Peek.set(m, Monster.class, "rangedAttackTimer", 40 + Game.rand.nextInt(20));
            if (woke < VOICES) {
                Object sound = Peek.thing(m, Monster.class, "alertSound");
                if (sound instanceof String) {
                    Audio.playPositionedSound((String) sound, new Vector3(m.x, m.y, m.z),
                            Peek.number(m, Monster.class, "soundVolume", 0.45f), 1f, 12f);
                }
            }
            woke++;
            furthest = Math.max(furthest, way);
        }
        last = "shot " + shots + ": heard over " + tail + " tiles, woke " + woke + (woke == 0 ? "" : " (the furthest " + furthest + " steps off)")
                + (deaf == 0 ? "" : ", " + deaf + " deaf") + (lost == 0 ? "" : ", " + lost + " with no way to the player left asleep");
    }

    /**
     * Carries the game's count of steps from the player on into the places it left unmarked. Counted again
     * when the player has moved to another place and now and then besides; written every frame, since the
     * game wipes its marks each time it counts.
     */
    private void trail(Player player) {
        if (Game.pathfinding == null) return;
        Array<PathNode> all = Game.pathfinding.GetNodes();
        if (all == null || all.size == 0) return;
        if (index == null || all != nodes || all.size != count) {
            nodes = all;
            count = all.size;
            index = new IdentityHashMap<PathNode, Integer>(count * 2);
            for (int i = 0; i < count; i++) index.put(all.get(i), i);
            far = new short[count];
            queue = new int[count];
            from = null;
        }
        PathNode at = Game.pathfinding.GetNodeAt(player.x, player.y, player.z);
        if (at == null || index.get(at) == null) {
            // The player is nowhere a monster could stand (in the air, in a wall): the last count stands.
            if (from == null) return;
        } else if (at != from || ++since > AGAIN) {
            from = at;
            since = 0;
            count(at);
        }
        for (int i = 0; i < count; i++) {
            short steps = far[i];
            if (steps <= 0) continue;
            PathNode n = all.get(i);
            if (n != null && n.playerSmell == NONE) n.playerSmell = steps;
        }
    }

    /** Steps from this place to every place a walker can get to from it, as the game counts them. */
    private void count(PathNode start) {
        Arrays.fill(far, (short) -1);
        int head = 0, tail = 0;
        int first = index.get(start);
        far[first] = 0;
        queue[tail++] = first;
        while (head < tail) {
            int i = queue[head++];
            short steps = far[i];
            if (steps >= FAR) continue;
            Array<PathNode> next = nodes.get(i).getConnections();
            for (int c = 0; c < next.size; c++) {
                PathNode to = next.get(c);
                if (to == null || !to.nodeEnabled) continue;
                Integer j = index.get(to);
                if (j == null || far[j] >= 0) continue;
                far[j] = (short) (steps + 1);
                queue[tail++] = j;
            }
        }
    }
}
