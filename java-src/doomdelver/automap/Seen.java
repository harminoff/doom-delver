package doomdelver.automap;

import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Door;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.tiles.Tile;

/**
 * What the player has seen of the map, as far as they can see.
 *
 * Delver marks a tile seen when it is within five tiles of the player with no wall between, whichever way
 * they face: enough for its small map of a dungeon's corridors, and a pinhole in a Doom map's halls. Doom maps
 * what the player has had in view. So each frame a fan of rays goes out from the player the way they face,
 * and the tiles a ray crosses before something hides the rest are marked seen, in the game's own mark
 * ({@code Tile.seen}): it is saved with the level, and the game's own small map fills in from it too.
 *
 * A ray stops at a wall and at a shut door. Over open ground it keeps a horizon, as a look across a height
 * map does: a floor that drops away behind an edge isn't seen until the ray is far enough out to look down on
 * it, and a step up shows its face.
 */
final class Seen {
    /** How far the player sees, in tiles. */
    private static final float RANGE = 24f;
    private static final float STEP = 0.25f;
    /** Rays a frame, across the fan. Each frame's fan is turned a quarter of the gap on from the last. */
    private static final int RAYS = 48;
    /** Half the fan: a little more than the view, for the turn of a head. */
    private static final float HALF_FAN = (float) Math.toRadians(62);
    /** Frames between looks at which doors are shut. */
    private static final int DOORS_EVERY = 8;

    private Level level;
    private boolean[] shutDoor = new boolean[0];
    private int width, height;
    private int doorsIn;
    private int turn;

    /** For the dev game's tools: tiles this code has marked in this level. */
    int marked;

    /** Once a frame while the game runs. */
    void frame(Level now, Player p) {
        if (now != level || now.width != width || now.height != height) {
            level = now;
            width = now.width;
            height = now.height;
            shutDoor = new boolean[Math.max(0, width * height)];
            doorsIn = 0;
            marked = 0;
        }
        if (--doorsIn <= 0) {
            doors(now);
            doorsIn = DOORS_EVERY;
        }
        float eye = p.z + p.eyeHeight;
        // The player faces (sin rot, cos rot) in the level, as the game's own Use looks.
        float facing = (float) Math.atan2(Math.cos(p.rot), Math.sin(p.rot));
        float gap = 2f * HALF_FAN / RAYS;
        float first = facing - HALF_FAN + (turn++ & 3) * gap / 4f;
        for (int i = 0; i < RAYS; i++) ray(now, p.x, p.y, eye, first + i * gap);
    }

    private void doors(Level now) {
        java.util.Arrays.fill(shutDoor, false);
        Array<Entity> all = now.entities;
        if (all == null) return;
        for (int i = 0; i < all.size; i++) {
            Entity e = all.get(i);
            if (!(e instanceof Door) || !e.isActive) continue;
            Door d = (Door) e;
            if (d.doorState != Door.DoorState.CLOSED && d.doorState != Door.DoorState.STUCK) continue;
            if (Lines.bars(d)) continue; // a barred window is looked through
            int x0 = (int) Math.floor(d.x - Math.max(0f, d.collision.x - 0.05f)), x1 = (int) Math.floor(d.x + Math.max(0f, d.collision.x - 0.05f));
            int y0 = (int) Math.floor(d.y - Math.max(0f, d.collision.y - 0.05f)), y1 = (int) Math.floor(d.y + Math.max(0f, d.collision.y - 0.05f));
            for (int x = Math.max(0, x0); x <= Math.min(width - 1, x1); x++) {
                for (int y = Math.max(0, y0); y <= Math.min(height - 1, y1); y++) shutDoor[x + y * width] = true;
            }
        }
    }

    private void ray(Level now, float px, float py, float eye, float angle) {
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        int lastX = Integer.MIN_VALUE, lastY = Integer.MIN_VALUE;
        // The slopes, from the eye, of the highest floor and the lowest ceiling met so far.
        float low = Float.NEGATIVE_INFINITY, high = Float.POSITIVE_INFINITY;
        for (float d = 0f; d <= RANGE; d += STEP) {
            float x = px + cos * d, y = py + sin * d;
            int tx = (int) Math.floor(x), ty = (int) Math.floor(y);
            Tile t = now.getTileOrNull(tx, ty);
            if (!Lines.open(t)) return;
            if (t.tileSpaceType != Tile.TileSpaceType.EMPTY && t.pointBehindAngle(x, y)) return;
            if (tx == lastX && ty == lastY) continue;
            lastX = tx;
            lastY = ty;
            if (d < STEP) { // where the player stands
                mark(now, t, tx, ty);
                continue;
            }
            if (shutDoor[tx + ty * width]) {
                mark(now, t, tx, ty); // the door itself is seen, and nothing past it
                return;
            }
            float floor = t.getFloorHeight(x, y) - eye, ceiling = t.getCeilHeight(x, y) - eye;
            // A floor below the eye shows most at its far end; one above it shows only the face of its step.
            float floorAt = floor < 0f ? floor / (d + 1f) : floor / d;
            float ceilingAt = ceiling > 0f ? ceiling / (d + 1f) : ceiling / d;
            if (floorAt > low - 0.005f || ceilingAt < high + 0.005f) mark(now, t, tx, ty);
            if (floorAt > low) low = floorAt;
            if (ceilingAt < high) high = ceilingAt;
            if (low >= high) return; // floor and ceiling have closed on each other
        }
    }

    private void mark(Level now, Tile t, int tx, int ty) {
        if (t.seen) return;
        t.seen = true;
        marked++;
        // As the game does when it marks one: the walls round it are seen with it, and its small map is told.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                Tile near = now.getTileOrNull(tx + dx, ty + dy);
                if (near != null && near != Tile.solidWall && !near.seen && (near.IsSolid() || near.floorAndCeilingAreSameHeight())) near.seen = true;
            }
        }
        if (now.dirtyMapTiles != null) now.dirtyMapTiles.add(new Vector2(tx, ty));
    }
}
