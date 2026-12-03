package doomdelver.statusbar;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.NinePatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Gun;
import com.interrupt.dungeoneer.entities.items.ItemStack;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.Options;
import com.interrupt.dungeoneer.ui.Hotbar;
import com.interrupt.dungeoneer.ui.UiSkin;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * A status bar in Delver's own style, laid out as Doom's: Delver's stone panel, its dark wells, its pixel
 * font and its heart-and-bar health, in the places Doom keeps AMMO, HEALTH, ARMS, the face, ARMOR, the keys
 * and the ammo table, with Doom's face in the middle. It is as tall a part of the screen as Doom's (32 of
 * 200) and runs the width of the screen, its fields centred as on Doom's 320-wide bar.
 *
 * What it shows, from Delver's player:
 * - AMMO: the held gun's ammo (bullets, shells, rockets or cells in the inventory); blank for anything else.
 * - HEALTH: Delver's own health bar and hit points (green when poisoned, the number red when low), as the
 *   game draws them at the bottom left.
 * - LEVEL, in place of ARMS: the player's level and how far it is to the next.
 * - The face: Doom's (the only pictures from Doom's WAD), by health, glancing about; it looks toward the
 *   nearest monster that is awake when the player is hurt, winces at a hit of a third of the most health or
 *   more, grins at a new gun, grimaces while a gun is fired for long, and shows the god face in god mode, while invulnerable and
 *   the dead face at death.
 * - ARMOR: Delver's armour class.
 * - The keys carried (the importer's blue, yellow and red keys), as their inventory pictures.
 * - GOLD, in place of the ammo table.
 */
final class StatusBar extends Actor {
    private static final String PNG = "hud/doom-status-bar.png";
    private static final String INDEX = "hud/doom-status-bar.txt";
    private static final String FIRST = "STFST00";
    /** Doom's big numbers, in a red a little toward Delver's. */
    private static final Color NUMBER = new Color(0.86f, 0.2f, 0.14f, 1f);
    private static final Color LABEL = new Color(0.62f, 0.62f, 0.62f, 1f);
    /** Delver's gold, for the way to the next level. */
    private static final Color XP = new Color(0.93f, 0.79f, 0.19f, 1f);
    private static final Color SHADE = new Color(0f, 0f, 0f, 0.6f);
    private static final Color DARK = new Color(0.13f, 0.13f, 0.15f, 1f);
    private static final String[] KEY_NAMES = {"Blue key", "Yellow key", "Red key"};

    private final Map<String, TextureRegion> pictures = new HashMap<>();
    private final Map<String, int[]> offsets = new HashMap<>();
    private Texture sheet, white;
    /** The frame the bar was last drawn in, and how tall it was in the stage's measure: for the automap behind it. */
    static volatile long drawnFrame = -10;
    static volatile float drawnHeight;
    private NinePatch panel, well;
    private final GlyphLayout layout = new GlyphLayout();
    private final Color oldColour = new Color();
    private final Item[] keys = new Item[3];
    private Object loadedFor;          // the Game the pictures were looked for in
    private float lookAgain;           // seconds until the pictures are looked for again, if there were none
    private int failures;
    private Throwable problem;

    // The face, as Doom works it out (ST_updateFaceWidget), in seconds rather than tics.
    private final Random random = new Random();
    private String face = "STFST01";
    private int facePriority;
    private float faceTime;
    private int lastHp = -1;
    private int lastGuns = -1;
    private float firing;

    /** How much of the game's bob the held items keep as the player walks. */
    private static final float BOB = 0.4f;

    // The held items, their bob softened while the world is drawn (see act).
    private final Vector3 hand = new Vector3(), offhand = new Vector3();
    private Player changed;

    StatusBar() {
        setTouchable(Touchable.disabled);
    }

    boolean failed() {
        return failures >= 3;
    }

    Throwable problem() {
        return problem;
    }

    /** Whether the bar is drawn this frame: a game with a player, the face pictures found, the interface showing. */
    private boolean showing() {
        Game game = Game.instance;
        return !failed() && game != null && game.player != null && !game.gameOver && sheet != null && loadedFor == game
                && Options.instance != null && !Options.instance.hideUI;
    }

    /**
     * The game's hotbar along the top of the screen is hidden while the bar shows, as Doom has nothing there;
     * the number keys still choose its items. It is back while the inventory or character screen is open, so
     * items can still be put in it, and whenever the bar is not shown. Run once a frame, before the game's turn.
     */
    void hotbar() {
        Hotbar slots = Game.hudManager == null ? null : Game.hudManager.quickSlots;
        if (slots == null || Game.ui == null || Game.instance == null || Game.instance.player == null) return;
        boolean visible = !showing() || Game.instance.getShowingMenu();
        // Hidden, it isn't refreshed, which is where it learns how many slots a bag upgrade gave; the number keys
        // go by that.
        if (!slots.visible) slots.columns = Game.instance.player.hotbarSize;
        if (slots.visible == visible) return;
        slots.visible = visible;
        slots.refresh();        // adds or takes away its item buttons
    }

    /** The hotbar back as the game has it, when the bar gives up. */
    static void hotbarBack() {
        Hotbar slots = Game.hudManager == null ? null : Game.hudManager.quickSlots;
        if (slots == null || slots.visible) return;
        slots.visible = true;
        if (Game.ui != null && Game.instance != null && Game.instance.player != null) slots.refresh();
    }

    /**
     * Softens the held items' bob as the player walks to {@link #BOB} of the game's. The items stay where the
     * game holds them, the bar covering their lower part: lifted above the bar, the gun's top was over the
     * crosshair. The game runs this after the level and the player have had their turn (when a change of level
     * saves the player) and before it draws the world; {@link #draw} and the start of each frame (Main) put them
     * back, so a saved game never keeps the change.
     */
    @Override
    public void act(float delta) {
        super.act(delta);
        if (failed()) return;
        try {
            putHandsBack();
            Game game = Game.instance;
            Player player = game == null ? null : game.player;
            if (player == null || game.gameOver || sheet == null || loadedFor != game || getStage() == null
                    || Options.instance == null || Options.instance.hideUI) {
                return;
            }
            hand.set(player.handOffset);
            offhand.set(player.offhandOffset);
            changed = player;
            // The game moves the held item down by 0.55 of the head's bob and the other hand up by 0.35
            // (GlRenderer.drawHeldItem, drawOffhandItem); take back all but BOB of that.
            float back = player.headbob * (1f - BOB);
            player.handOffset.y += back * 0.55f;
            player.offhandOffset.y -= back * 0.35f;
        } catch (Throwable p) {
            problem = p;
            failures++;
        }
    }

    /** Puts the held items back where the game keeps them. */
    void putHandsBack() {
        if (changed == null) return;
        changed.handOffset.set(hand);
        changed.offhandOffset.set(offhand);
        changed = null;
    }

    @Override
    public void draw(Batch batch, float parentAlpha) {
        putHandsBack();
        if (failed()) return;
        try {
            drawBar(batch);
        } catch (Throwable p) {
            problem = p;
            failures++;
            Gdx.app.log("Doom Delver", "status bar: " + p);
        }
    }

    private void drawBar(Batch batch) {
        Game game = Game.instance;
        Player player = game == null ? null : game.player;
        if (player == null || getStage() == null || Options.instance == null || Options.instance.hideUI) return;
        float delta = Math.min(Gdx.graphics.getDeltaTime(), 0.1f);
        if (!load(game, delta)) return;
        think(player, delta);

        float w = getStage().getWidth(), h = getStage().getHeight();
        float s = Math.min(h / 200f, w / 320f);
        float left = (w - 320f * s) / 2f;
        batch.setColor(1f, 1f, 1f, 1f);

        // Delver's stone panel the width of the screen, and a dark well for each field. The panel is
        // see-through, as Delver's inventory is; a solid layer under it keeps the world (and the game's own
        // health bar) from showing through, as nothing shows through Doom's bar.
        batch.setColor(0.09f, 0.08f, 0.08f, 1f);
        batch.draw(white, 0f, 0f, w, 32f * s);
        batch.setColor(1f, 1f, 1f, 1f);
        if (panel != null) {
            float k = s * 0.25f;
            panel.draw(batch, 0f, 0f, 0f, 0f, w / k, 32f * s / k, k, k, 0f);
        } else {
            batch.setColor(0.33f, 0.33f, 0.36f, 1f);
            batch.draw(white, 0f, 0f, w, 32f * s);
        }
        int[][] wells = {{3, 44}, {49, 54}, {105, 36}, {143, 34}, {181, 50}, {233, 18}, {253, 64}};
        for (int[] f : wells) box(batch, f[0], 3, f[1], 26, left, s);

        // AMMO
        Item held = player.GetHeldItem();
        if (held instanceof Gun && ((Gun) held).ammoType != null && !((Gun) held).ammoType.isEmpty()) {
            text(batch, String.valueOf(Math.min(999, ammo(player, ((Gun) held).ammoType))), 25, 7, 11, NUMBER, left, s);
        }
        text(batch, "AMMO", 25, 22, 4, LABEL, left, s);

        // HEALTH: Delver's own bar (healthbar.png is 64 by 16; its fill runs from 4.5 to 62.5 across and 4 to 12 up).
        int max = Math.max(1, player.getMaxHp());
        float bx = 51f, by = 6f, u = 50f / 64f;
        Color fillColour = player.isPoisoned() ? Color.GREEN : Color.RED;
        float part = player.isDead ? 0f : Math.max(0f, Math.min(1f, player.hp / (float) max));
        rect(batch, bx + 4.5f * u, by + 4f * u, 58f * u * part, 8f * u, fillColour, left, s);
        TextureRegion frame = GameManager.renderer.healthBarTextureRegion;
        if (frame != null) {
            batch.setColor(1f, 1f, 1f, 1f);
            batch.draw(frame, left + bx * s, (32f - by - 16f * u) * s, 64f * u * s, 16f * u * s);
        }
        int hp = player.isDead ? 0 : Math.max(0, player.hp);
        text(batch, hp + "/" + max, bx + 37f * u, by + 5f * u, 5f, hp > max / 5 ? Color.WHITE : Color.RED, left, s);
        text(batch, "HEALTH", 76, 22, 4, LABEL, left, s);

        // LEVEL, with the way to the next (Delver's next level is at 8 times the level squared).
        int level = Math.max(1, player.level);
        float from = 8f * (level - 1) * (level - 1), to = Math.max(from + 1f, player.getNextLevel());
        float xp = Math.max(0f, Math.min(1f, (player.exp - from) / (to - from)));
        text(batch, String.valueOf(level), 123, 6, 9, NUMBER, left, s);
        rect(batch, 109, 18.5f, 28, 2, SHADE, left, s);
        rect(batch, 109, 18.5f, 28 * xp, 2, XP, left, s);
        text(batch, "LEVEL", 123, 22, 4, LABEL, left, s);

        // The face
        batch.setColor(1f, 1f, 1f, 1f);
        put(batch, face, 143, 0, left, s);

        // ARMOR
        text(batch, String.valueOf(Math.max(0, player.GetArmorClass())), 206, 7, 11, NUMBER, left, s);
        text(batch, "ARMOR", 206, 22, 4, LABEL, left, s);

        // The keys, as the inventory shows them.
        findKeys(player);
        batch.setColor(1f, 1f, 1f, 1f);
        for (int k = 0; k < 3; k++) {
            if (keys[k] == null) continue;
            TextureRegion icon = keys[k].getInventoryTextureRegion();
            if (icon != null) batch.draw(icon, left + 237f * s, (32f - 5f - k * 8f - 8f) * s, 10f * s, 8f * s);
        }

        // GOLD
        text(batch, String.valueOf(Math.min(99999, Math.max(0, player.gold))), 285, 7, 11, NUMBER, left, s);
        text(batch, "GOLD", 285, 22, 4, LABEL, left, s);
        batch.setColor(1f, 1f, 1f, 1f);
        drawnFrame = Gdx.graphics.getFrameId();
        drawnHeight = 32f * s;
    }

    /** One of Delver's dark wells, at (x, y) down from the top of the bar. */
    private void box(Batch batch, float x, float y, float bw, float bh, float left, float s) {
        if (well == null) {
            rect(batch, x, y, bw, bh, DARK, left, s);
            return;
        }
        float k = s * 0.3f;
        batch.setColor(1f, 1f, 1f, 1f);
        well.draw(batch, left + x * s, (32f - y - bh) * s, 0f, 0f, bw * s / k, bh * s / k, k, k, 0f);
    }

    /** A filled box at (x, y) down from the top of the bar. */
    private void rect(Batch batch, float x, float y, float rw, float rh, Color c, float left, float s) {
        if (rw <= 0f || rh <= 0f) return;
        batch.setColor(c);
        batch.draw(white, left + x * s, (32f - y - rh) * s, rw * s, rh * s);
        batch.setColor(1f, 1f, 1f, 1f);
    }

    /** Delver's pixel font, centred on x, its capitals {@code cap} high with their top at y down from the bar's top. */
    private void text(Batch batch, String str, float x, float y, float cap, Color colour, float left, float s) {
        BitmapFont font = UiSkin.getFont();
        if (font == null) return;
        BitmapFont.BitmapFontData data = font.getData();
        float oldX = data.scaleX, oldY = data.scaleY;
        oldColour.set(font.getColor());
        try {
            data.setScale(cap * s / (data.capHeight / oldY));
            float shadow = Math.max(1f, s * 0.5f);
            // A dark shadow down and right, as Delver's own text has.
            font.setColor(0f, 0f, 0f, 0.8f);
            layout.setText(font, str);
            float sx = left + x * s - layout.width / 2f, sy = (32f - y) * s;
            font.draw(batch, layout, sx + shadow, sy - shadow);
            font.setColor(colour);
            layout.setText(font, str);
            font.draw(batch, layout, sx, sy);
        } finally {
            data.setScale(oldX, oldY);
            font.setColor(oldColour);
        }
    }

    /** Draws one of Doom's pictures with its corner at (dx, dy) down from the top of the bar, less Doom's own offsets. */
    private void put(Batch batch, String name, int dx, int dy, float left, float s) {
        TextureRegion r = pictures.get(name);
        if (r == null) return;
        int[] o = offsets.get(name);
        float x = dx - o[0], y = dy - o[1];
        float pw = r.getRegionWidth(), ph = r.getRegionHeight();
        batch.draw(r, left + x * s, (32f - y - ph) * s, pw * s, ph * s);
    }

    private void findKeys(Player player) {
        for (int k = 0; k < 3; k++) keys[k] = null;
        for (int i = 0; i < player.inventory.size; i++) {
            Item item = player.inventory.get(i);
            if (item == null) continue;
            for (int k = 0; k < 3; k++) if (KEY_NAMES[k].equals(item.name)) keys[k] = item;
        }
    }

    private static int ammo(Player player, String type) {
        int count = 0;
        for (int i = 0; i < player.inventory.size; i++) {
            Item item = player.inventory.get(i);
            if (item instanceof ItemStack && type.equals(((ItemStack) item).stackType)) count += ((ItemStack) item).count;
        }
        return count;
    }

    /** Doom's weapon slots 2 to 7, by the mod's gun names, else by the ammo a gun takes. */
    private static boolean[] guns(Player player) {
        boolean[] owned = new boolean[6];
        for (int i = 0; i < player.inventory.size; i++) {
            Item item = player.inventory.get(i);
            if (!(item instanceof Gun)) continue;
            int slot = slot(item.name, ((Gun) item).ammoType);
            if (slot >= 2) owned[slot - 2] = true;
        }
        return owned;
    }

    private static int slot(String name, String ammo) {
        if ("Pistol".equals(name)) return 2;
        if ("Shotgun".equals(name) || "Double Shotgun".equals(name)) return 3;
        if ("Chaingun".equals(name)) return 4;
        if ("Rocket Launcher".equals(name)) return 5;
        if ("Plasma Gun".equals(name)) return 6;
        if ("Storm Cannon".equals(name)) return 7;
        if ("BULLET".equals(ammo)) return 2;
        if ("SHELL".equals(ammo)) return 3;
        if ("ROCKET".equals(ammo)) return 5;
        if ("CELL".equals(ammo)) return 6;
        return -1;
    }

    // ---------------------------------------------------------------- the face

    private void think(Player player, float delta) {
        int max = Math.max(1, player.getMaxHp());
        int health = Math.min(100, Math.max(0, Math.round(player.hp * 100f / max)));
        int pain = Math.min(4, (100 - health) * 5 / 101);
        faceTime -= delta;
        if (faceTime <= 0f) facePriority = 0;

        boolean[] owned = guns(player);
        int guns = 0;
        for (boolean b : owned) if (b) guns++;
        boolean newGun = lastGuns >= 0 && guns > lastGuns;
        lastGuns = guns;
        int hurt = lastHp < 0 ? 0 : lastHp - player.hp;
        lastHp = player.hp;
        Item held = player.GetHeldItem();
        boolean attacking = Game.instance.input != null && Game.instance.input.isAttackPressed() && held instanceof Gun;
        firing = attacking ? firing + delta : 0f;

        if (player.isDead) {
            set("STFDEAD0", 10, 1f);
        } else if (newGun) {
            set("STFEVL" + pain, 9, 2f);
        } else if (hurt > 0) {
            // Doom winces at 20 of its 100 points; with Delver's few hit points nearly every hit is that much,
            // so here it takes a third of the most there can be, and smaller hits turn the face instead.
            if (hurt * 3 >= max) {
                set("STFOUCH" + pain, 8, 1f);
            } else {
                int side = side(player);
                set(side == 0 ? "STFKILL" + pain : side > 0 ? "STFTR" + pain + "0" : "STFTL" + pain + "0", 8, 1f);
            }
        } else if (firing >= 2f) {
            set("STFKILL" + pain, 6, 0.1f);
        } else if (player.godMode || invulnerable(player)) {
            set("STFGOD0", 5, 0.1f);
        } else if (faceTime <= 0f) {
            // Glancing about: a new look every half second.
            set("STFST" + pain + random.nextInt(3), 0, 0.5f);
        }
        // A face of one health keeps its look when health changes: Doom works the pain into it each time.
        if (face.length() == 7 && face.startsWith("STFST")) face = "STFST" + pain + face.charAt(6);
    }

    /** The mod's invulnerability power-up is the game's shield effect under this name (see the items' Powerups). */
    private static boolean invulnerable(Player player) {
        if (player.statusEffects == null) return false;
        for (int i = 0; i < player.statusEffects.size; i++) {
            com.interrupt.dungeoneer.statuseffects.StatusEffect e = player.statusEffects.get(i);
            if (e != null && e.active && "INVULNERABLE".equals(e.name)) return true;
        }
        return false;
    }

    private void set(String name, int priority, float seconds) {
        if (priority < facePriority && faceTime > 0f) return;
        face = name;
        facePriority = priority;
        faceTime = seconds;
    }

    /**
     * Which way the nearest awake monster is, as Doom turns the face toward its attacker: 0 within 45 degrees
     * of straight ahead (or none), 1 to the right, -1 to the left.
     */
    private static int side(Player player) {
        Level level = Game.GetLevel();
        if (level == null || level.entities == null || GameManager.renderer == null || GameManager.renderer.camera == null) return 0;
        Monster nearest = null;
        float best = Float.MAX_VALUE;
        Array<Entity> entities = level.entities;
        for (int i = 0; i < entities.size; i++) {
            Entity e = entities.get(i);
            if (!(e instanceof Monster) || !((Monster) e).alerted || !e.isActive) continue;
            float d = (e.x - player.x) * (e.x - player.x) + (e.y - player.y) * (e.y - player.y);
            if (d < best) {
                best = d;
                nearest = (Monster) e;
            }
        }
        if (nearest == null) return 0;
        // The camera's x and z are the level's x and y.
        Vector3 look = GameManager.renderer.camera.direction;
        float fx = look.x, fy = look.z, ox = nearest.x - player.x, oy = nearest.y - player.y;
        float along = fx * ox + fy * oy, across = fx * oy - fy * ox;
        if (along > 0f && Math.abs(across) < along) return 0;
        return across > 0f ? 1 : -1;
    }

    // ---------------------------------------------------------------- the pictures

    /** Finds the pictures once a game, and again now and then while there are none. True when there are. */
    private boolean load(Game game, float delta) {
        if (loadedFor == game && sheet != null) return true;
        if (loadedFor == game) {
            lookAgain -= delta;
            if (lookAgain > 0f) return false;
        }
        loadedFor = game;
        lookAgain = 5f;
        if (Game.modManager == null) return false;
        // The last mod that has them, as the game takes any file.
        Array<FileHandle> pngs = Game.modManager.getFileInAllMods(PNG), lists = Game.modManager.getFileInAllMods(INDEX);
        if (pngs.size == 0 || lists.size == 0) {
            dispose();
            return false;
        }
        FileHandle png = pngs.peek(), list = lists.peek();
        dispose();
        sheet = new Texture(png);
        sheet.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        for (String line : list.readString("UTF-8").split("\\r?\\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\\s+");
            if (f.length < 7) continue;
            int x = Integer.parseInt(f[1]), y = Integer.parseInt(f[2]), pw = Integer.parseInt(f[3]), ph = Integer.parseInt(f[4]);
            pictures.put(f[0], new TextureRegion(sheet, x, y, pw, ph));
            offsets.put(f[0], new int[] {Integer.parseInt(f[5]), Integer.parseInt(f[6])});
        }
        if (!pictures.containsKey(FIRST)) {
            dispose();
            return false;
        }
        Pixmap one = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        one.setColor(1f, 1f, 1f, 1f);
        one.fill();
        white = new Texture(one);
        one.dispose();
        // Delver's own panels, as its inventory and windows have them.
        try {
            panel = new NinePatch(UiSkin.getSkin().getRegion("inventory-window"), 16, 16, 16, 16);
            well = new NinePatch(UiSkin.getSkin().getRegion("window"), 11, 11, 11, 11);
        } catch (RuntimeException none) {
            panel = null;
            well = null;
        }
        Gdx.app.log("Doom Delver", "status bar face from " + png.parent().parent().name());
        return true;
    }

    private void dispose() {
        pictures.clear();
        offsets.clear();
        if (sheet != null) sheet.dispose();
        if (white != null) white.dispose();
        sheet = null;
        white = null;
        panel = null;
        well = null;
    }
}
