package doomdelver.automap;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.utils.FloatArray;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.ui.UiSkin;

/**
 * Doom's automap, drawn over the view while the game goes on.
 *
 * It is an actor at the back of the game's interface stage, as the status bar is, and behind it: the bar
 * stays, as Doom's does. North is up, the player is Doom's white arrow in the middle, and the map moves under
 * them. The floor and the lines are {@link Lines}'; what has been seen is {@link Seen}'s.
 *
 * The game draws its own health bar, quick slots, small map and messages before the stage, so a black map
 * would hide them. With Doom's status bar on screen the map is on black, as Doom's is, and the game's
 * message is drawn again on top of it. Without the bar the map is laid over the view, dimmed, so Delver's
 * own health bar and quick slots still show through.
 */
final class Automap extends Actor {
    /** Walls in Doom's red, ledges in its brown, and a step the player can climb faint. */
    private static final Color[] KIND = {new Color(1f, 0.12f, 0.1f, 1f), new Color(0.72f, 0.47f, 0.26f, 1f), new Color(0.6f, 0.5f, 0.42f, 0.3f)};
    /** How thick each kind is drawn, against a wall. */
    private static final float[] WEIGHT = {1f, 0.7f, 0.4f};
    private static final Color DOOR = new Color(1f, 0.62f, 0.12f, 1f);
    private static final Color[] KEY = {new Color(0.3f, 0.55f, 1f, 1f), new Color(1f, 0.95f, 0.2f, 1f), new Color(1f, 0.2f, 0.55f, 1f)};
    private static final Color NAME = new Color(1f, 0.38f, 0.32f, 1f);
    /** Frames between readings of the level while the map is up: what is seen changes as the player walks. */
    private static final int READ_EVERY = 10;
    static final float CLOSEST = 8f, DEFAULT = 24f;

    private final Lines lines = new Lines();
    private final GlyphLayout layout = new GlyphLayout();
    private final Color oldColour = new Color();
    private Texture white, corner;
    private Level readFor;
    private String name;
    private int readIn;
    private float glow;

    boolean open;
    /** The zoom: how many tiles fit between the top of the map and its bottom. */
    float tilesHigh = DEFAULT;
    /** The zoom that shows the whole level, as of the last frame drawn. */
    float furthest = 200f;
    int failures;
    Throwable problem;

    /** For the dev game's tools. */
    String state() {
        int keyed = 0;
        for (int i = 4; i < lines.doors.size; i += 6) if (lines.doors.get(i) >= 0f) keyed++;
        return (open ? "open" : "closed") + ", " + Math.round(tilesHigh) + " tiles high, " + lines.seen + " of " + lines.openTiles
                + " tiles seen as last read, lines: " + lines.of[Lines.WALL].size / 4 + " wall, " + lines.of[Lines.LEDGE].size / 4 + " ledge, "
                + lines.of[Lines.STEP].size / 4 + " step; " + lines.floors.size / 6 + " rows of floor, " + lines.doors.size / 6 + " doors ("
                + keyed + " wanting a key), " + lines.exits.size / 2 + " exit tiles";
    }

    void zoom(float by) {
        tilesHigh = Math.max(CLOSEST, Math.min(Math.max(DEFAULT, furthest), tilesHigh * by));
    }

    /** Reads the level again at the next frame drawn. */
    void stale() {
        readIn = 0;
    }

    @Override
    public void draw(Batch batch, float parentAlpha) {
        if (!open || failures >= 3) return;
        try {
            drawMap(batch);
        } catch (Throwable p) {
            problem = p;
            failures++;
            Gdx.app.log("Doom Delver", "automap: " + p);
        } finally {
            batch.setColor(1f, 1f, 1f, 1f);
        }
    }

    private void drawMap(Batch batch) {
        Game game = Game.instance;
        Player p = game == null ? null : game.player;
        Level level = game == null ? null : game.level;
        if (p == null || level == null || getStage() == null) return;
        if (white == null) {
            Pixmap one = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
            one.setColor(Color.WHITE);
            one.fill();
            white = new Texture(one);
            one.dispose();
            // Half a tile, for a corner tile's floor: the half below a line from the top left to the bottom right.
            Pixmap half = new Pixmap(64, 64, Pixmap.Format.RGBA8888);
            half.setColor(0f, 0f, 0f, 0f);
            half.fill();
            half.setColor(Color.WHITE);
            for (int row = 0; row < 64; row++) half.drawLine(0, row, row, row);
            corner = new Texture(half);
            corner.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
            half.dispose();
        }
        if (level != readFor) name = name(p, level);
        if (level != readFor || --readIn <= 0) {
            lines.build(level);
            readFor = level;
            readIn = READ_EVERY;
        }

        float w = getStage().getWidth(), h = getStage().getHeight();
        float bar = barHeight();
        float bottom = Math.min(bar, h * 0.5f), high = h - bottom;
        float cx = w / 2f, cy = bottom + high / 2f;
        furthest = Math.max(level.height, level.width * high / w) * 1.1f;
        tilesHigh = Math.max(CLOSEST, Math.min(Math.max(DEFAULT, furthest), tilesHigh));
        float scale = high / tilesHigh;
        // A screen pixel in the stage's own measure, and a line about half a Doom pixel thick.
        float pixel = h / Math.max(1, Gdx.graphics.getHeight());
        // A wall is about a Doom pixel thick, and never thinner than two of the screen's.
        float thick = Math.max(pixel * 2f, h / 230f);
        // Over the view (no status bar) the floor is see-through too, or the map would be a slab.
        float solid = bar > 0f ? 1f : 0.75f;

        batch.setColor(0f, 0f, 0f, bar > 0f ? 1f : 0.6f);
        batch.draw(white, 0f, bottom, w, high);

        // The floor the player has seen.
        FloatArray rows = lines.floors;
        for (int i = 0; i + 5 < rows.size; i += 6) {
            float x1 = cx + (rows.get(i) - p.x) * scale, x2 = cx + (rows.get(i + 2) - p.x) * scale;
            float top = cy - (rows.get(i + 1) - p.y) * scale, under = cy - (rows.get(i + 1) + 1f - p.y) * scale;
            if (x2 < 0f || x1 > w || top < bottom || under > h) continue;
            x1 = Math.max(x1, 0f);
            x2 = Math.min(x2, w);
            under = Math.max(under, bottom);
            batch.setColor(rows.get(i + 3), rows.get(i + 4), rows.get(i + 5), solid);
            batch.draw(white, x1, under, x2 - x1, top - under);
        }
        FloatArray halves = lines.corners;
        for (int i = 0; i + 5 < halves.size; i += 6) {
            float x1 = cx + (halves.get(i) - p.x) * scale, under = cy - (halves.get(i + 1) + 1f - p.y) * scale;
            if (x1 + scale < 0f || x1 > w || under + scale < bottom || under > h) continue;
            int half = (int) halves.get(i + 2);
            batch.setColor(halves.get(i + 3), halves.get(i + 4), halves.get(i + 5), solid);
            // The picture is the south-west half: turned over for the others.
            batch.draw(corner, x1, under, scale, scale, 0, 0, 64, 64, half == 1 || half == 3, half >= 2);
        }

        // The way out, glowing.
        FloatArray out = lines.exits;
        glow += Math.min(Gdx.graphics.getDeltaTime(), 0.1f) * 4f;
        batch.setColor(0.45f, 1f, 0.6f, 0.65f + 0.3f * (float) Math.sin(glow));
        for (int i = 0; i + 1 < out.size; i += 2) {
            float x1 = cx + (out.get(i) - p.x) * scale, under = cy - (out.get(i + 1) + 1f - p.y) * scale;
            if (x1 + scale < 0f || x1 > w || under + scale < bottom || under > h) continue;
            batch.draw(white, x1, Math.max(under, bottom), scale, under + scale - Math.max(under, bottom));
        }

        // Steps under ledges under walls, so a wall is never broken by what crosses it.
        for (int kind = Lines.KINDS - 1; kind >= 0; kind--) {
            batch.setColor(KIND[kind]);
            float weight = Math.max(pixel, thick * WEIGHT[kind]);
            FloatArray all = lines.of[kind];
            for (int i = 0; i + 3 < all.size; i += 4) {
                line(batch, cx + (all.get(i) - p.x) * scale, cy - (all.get(i + 1) - p.y) * scale,
                        cx + (all.get(i + 2) - p.x) * scale, cy - (all.get(i + 3) - p.y) * scale, weight, w, bottom, h);
            }
        }

        // Doors: a bar across the doorway, as thick as a door at least, in the colour of the key it wants.
        FloatArray doors = lines.doors;
        float across = Math.max(thick * 1.8f, 0.22f * scale);
        for (int i = 0; i + 5 < doors.size; i += 6) {
            int key = (int) doors.get(i + 4);
            Color c = key >= 0 && key < KEY.length ? KEY[key] : DOOR;
            batch.setColor(c.r, c.g, c.b, doors.get(i + 5) > 0f ? 0.35f : 1f);
            butt(batch, cx + (doors.get(i) - p.x) * scale, cy - (doors.get(i + 1) - p.y) * scale,
                    cx + (doors.get(i + 2) - p.x) * scale, cy - (doors.get(i + 3) - p.y) * scale, key >= 0 ? across * 1.3f : across, w, bottom, h);
        }

        // The player: Doom's arrow, pointing the way they face. North (the smaller y) is up. A dark one a
        // little thicker goes under it, so it stands out on a light floor.
        float r = Math.max(0.6f * scale, h / 26f);
        float dx = (float) Math.sin(p.rot), dy = (float) -Math.cos(p.rot);
        batch.setColor(0f, 0f, 0f, 0.8f);
        arrow(batch, cx, cy, dx, dy, r, thick * 2.4f, w, bottom, h);
        batch.setColor(1f, 1f, 1f, 1f);
        arrow(batch, cx, cy, dx, dy, r, thick * 1.2f, w, bottom, h);

        // The level's name, bottom left as Doom has it, and the game's message, which the map would hide.
        // The font's letters stand nearly twice as tall as the capital height it gives.
        float cap = h / 58f, margin = h / 60f;
        // Bottom left as Doom has it, over the bar; without the bar Delver's health bar is there, so top left.
        if (name != null && !name.isEmpty()) text(batch, name, margin, bar > 0f ? bottom + margin + cap * 1.9f : h - margin, cap, NAME, false, w);
        if (bar > 0f && Game.messageTimer > 0f && Game.message != null) {
            float y = h - margin;
            for (int i = 0; i < Game.message.size; i++) {
                String said = Game.message.get(i);
                if (said != null && !said.isEmpty()) text(batch, said, w / 2f, y, cap, Color.WHITE, true, w);
                y -= cap * 2.4f;
            }
        }
    }

    /** The name the player knows the level by: the map menu's for an imported map, else the game's. */
    private static String name(Player p, Level level) {
        String games = level.levelName != null ? level.levelName : p.levelName;
        try {
            return doomdelver.menu.MapList.nameOf(level.levelFileName, games);
        } catch (Throwable none) {
            return games;
        }
    }

    /** The height of Doom Delver's status bar if it is on screen, in the stage's measure; else 0. */
    private static float barHeight() {
        try {
            return doomdelver.statusbar.Main.shownHeight();
        } catch (Throwable none) {
            return 0f;
        }
    }

    private void arrow(Batch batch, float x, float y, float dx, float dy, float r, float thick, float w, float bottom, float top) {
        // Across the way it points.
        float ax = -dy, ay = dx;
        float tipX = x + dx * r, tipY = y + dy * r, tailX = x - dx * r, tailY = y - dy * r;
        line(batch, tailX, tailY, tipX, tipY, thick, w, bottom, top);
        float back = r * 0.5f, out = r * 0.3f;
        line(batch, tipX, tipY, tipX - dx * back + ax * out, tipY - dy * back + ay * out, thick, w, bottom, top);
        line(batch, tipX, tipY, tipX - dx * back - ax * out, tipY - dy * back - ay * out, thick, w, bottom, top);
        float feather = r * 0.35f;
        line(batch, tailX + dx * feather, tailY + dy * feather, tailX + ax * out, tailY + ay * out, thick, w, bottom, top);
        line(batch, tailX + dx * feather, tailY + dy * feather, tailX - ax * out, tailY - ay * out, thick, w, bottom, top);
    }

    /** A line between two points of the stage, left out if no part of it can be on the map. */
    private void line(Batch batch, float x1, float y1, float x2, float y2, float thick, float w, float bottom, float top) {
        if ((x1 < 0f && x2 < 0f) || (x1 > w && x2 > w) || (y1 < bottom && y2 < bottom) || (y1 > top && y2 > top)) return;
        float half = thick / 2f;
        if (y1 == y2) {
            float from = Math.max(-thick, Math.min(x1, x2)), to = Math.min(w + thick, Math.max(x1, x2));
            batch.draw(white, from - half, y1 - half, to - from + thick, thick);
        } else if (x1 == x2) {
            float from = Math.max(bottom - thick, Math.min(y1, y2)), to = Math.min(top + thick, Math.max(y1, y2));
            batch.draw(white, x1 - half, from - half, thick, to - from + thick);
        } else {
            float length = (float) Math.hypot(x2 - x1, y2 - y1);
            float turned = (float) Math.toDegrees(Math.atan2(y2 - y1, x2 - x1));
            batch.draw(white, x1 - half, y1 - half, half, half, length + thick, thick, 1f, 1f, turned, 0, 0, 1, 1, false, false);
        }
    }

    /** A straight bar between two points that are level or plumb with each other, its ends cut square. */
    private void butt(Batch batch, float x1, float y1, float x2, float y2, float thick, float w, float bottom, float top) {
        if ((x1 < 0f && x2 < 0f) || (x1 > w && x2 > w) || (y1 < bottom && y2 < bottom) || (y1 > top && y2 > top)) return;
        float half = thick / 2f;
        if (Math.abs(y1 - y2) <= Math.abs(x1 - x2)) batch.draw(white, Math.min(x1, x2), y1 - half, Math.abs(x2 - x1), thick);
        else batch.draw(white, x1 - half, Math.min(y1, y2), thick, Math.abs(y2 - y1));
    }

    /** Delver's pixel font, its capitals {@code cap} high, its baseline's top at y; from x, or centred on it. */
    private void text(Batch batch, String str, float x, float y, float cap, Color colour, boolean centred, float w) {
        BitmapFont font = UiSkin.getFont();
        if (font == null) return;
        BitmapFont.BitmapFontData data = font.getData();
        float oldX = data.scaleX, oldY = data.scaleY;
        oldColour.set(font.getColor());
        try {
            data.setScale(cap / (data.capHeight / oldY));
            float shadow = Math.max(1f, cap / 8f);
            font.setColor(0f, 0f, 0f, 0.85f);
            layout.setText(font, str);
            float sx = centred ? x - layout.width / 2f : x;
            font.draw(batch, layout, sx + shadow, y - shadow);
            font.setColor(colour);
            layout.setText(font, str);
            font.draw(batch, layout, sx, y);
        } finally {
            data.setScale(oldX, oldY);
            font.setColor(oldColour);
        }
    }

    void dispose() {
        if (white != null) white.dispose();
        if (corner != null) corner.dispose();
        white = null;
        corner = null;
    }
}
