package doomdelver.statusbar;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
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
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Doom's status bar, laid out as Doom lays it out on its 320 by 200 screen (st_stuff.c), scaled so the bar
 * is as tall a part of the screen as in Doom and centred, with Doom's border flat either side.
 *
 * What it shows, from Delver's player:
 * - AMMO: the held gun's ammo (bullets, shells, rockets or cells in the inventory); blank for anything else.
 * - HEALTH: hit points as a part of the most there can be, so a full 8 of 8 reads 100%.
 * - ARMS: 2 to 7 lit for the mod's guns carried (pistol; shotgun or double shotgun; chaingun; rocket
 *   launcher; plasma gun; storm cannon in the BFG's place).
 * - The face: Doom's, by health, glancing about; it looks toward the nearest monster that is awake when the
 *   player is hurt, winces at a hit of a third of the most health or more, grins at a new gun, grimaces while a gun is fired for long, and
 *   shows the god face in god mode and the dead face at death.
 * - ARMOR: Delver's armour class (it has no armour points, so no % sign).
 * - The key cards carried (the importer's blue, yellow and red keys).
 * - The ammo table: each kind carried, against Doom's own most (Delver has no limit).
 */
final class StatusBar extends Actor {
    private static final String PNG = "hud/doom-status-bar.png";
    private static final String INDEX = "hud/doom-status-bar.txt";
    private static final String[] AMMO = {"BULLET", "SHELL", "CELL", "ROCKET"};   // Doom's order: rows 0, 1, 2, 3
    private static final int[] AMMO_ROW_Y = {173, 179, 191, 185};
    private static final int[] DOOM_MAX = {200, 50, 300, 50};
    private static final String[] KEY_NAMES = {"Blue key", "Yellow key", "Red key"};

    private final Map<String, TextureRegion> pictures = new HashMap<>();
    private final Map<String, int[]> offsets = new HashMap<>();
    private Texture sheet, white;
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

    // The held items, lifted by the bar's height while the world is drawn (see act).
    private final Vector3 hand = new Vector3(), offhand = new Vector3();
    private Player lifted;

    StatusBar() {
        setTouchable(Touchable.disabled);
    }

    boolean failed() {
        return failures >= 3;
    }

    Throwable problem() {
        return problem;
    }

    /**
     * Lifts the held items so they show above the bar, as Doom's weapon sits at the bottom of its smaller view.
     * The game runs this after the level and the player have had their turn (when a change of level saves the
     * player) and before it draws the world; {@link #draw} and the start of each frame (Main) put them back, so
     * a saved game never keeps the lift.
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
                    || Options.instance == null || Options.instance.hideUI || GameManager.renderer == null
                    || GameManager.renderer.camera == null) {
                return;
            }
            float h = getStage().getHeight(), w = getStage().getWidth();
            float part = 32f * Math.min(h / 200f, w / 320f) / h;          // the bar's part of the screen's height
            float half = (float) Math.tan(Math.toRadians(GameManager.renderer.camera.fieldOfView / 2f));
            hand.set(player.handOffset);
            offhand.set(player.offhandOffset);
            lifted = player;
            // Up by the bar's height on the screen, at the distance each item is held.
            player.handOffset.y += part * 2f * half * player.handOffset.z;
            player.offhandOffset.y += part * 2f * half * player.offhandOffset.z;
        } catch (Throwable p) {
            problem = p;
            failures++;
        }
    }

    /** Puts the held items back where the game keeps them. */
    void putHandsBack() {
        if (lifted == null) return;
        lifted.handOffset.set(hand);
        lifted.offhandOffset.set(offhand);
        lifted = null;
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

        // The border flat either side of the bar, then the bar.
        TextureRegion border = pictures.get("BORDER");
        if (left > 0f) {
            if (border != null) {
                TextureRegion strip = new TextureRegion(border, 0, 0, 64, 32);
                for (float x = 0f; x < w; x += 64f * s) batch.draw(strip, x, 0f, 64f * s, 32f * s);
            } else {
                batch.setColor(0f, 0f, 0f, 1f);
                batch.draw(white, 0f, 0f, w, 32f * s);
                batch.setColor(1f, 1f, 1f, 1f);
            }
        }
        put(batch, "STBAR", 0, 168, left, s);
        put(batch, "STARMS", 104, 168, left, s);

        // AMMO
        Item held = player.GetHeldItem();
        if (held instanceof Gun && ((Gun) held).ammoType != null && !((Gun) held).ammoType.isEmpty()) {
            number(batch, ammo(player, ((Gun) held).ammoType), 44, 171, "STTNUM", 3, left, s);
        }
        // HEALTH
        int health = Math.max(0, Math.round(player.hp * 100f / Math.max(1, player.getMaxHp())));
        if (player.isDead) health = 0;
        number(batch, health, 90, 171, "STTNUM", 3, left, s);
        put(batch, "STTPRCNT", 90, 171, left, s);
        // ARMS
        boolean[] owned = guns(player);
        for (int i = 0; i < 6; i++) {
            put(batch, (owned[i] ? "STYSNUM" : "STGNUM") + (i + 2), 111 + (i % 3) * 12, 172 + (i / 3) * 10, left, s);
        }
        // The face
        put(batch, face, 143, 168, left, s);
        // ARMOR
        number(batch, Math.max(0, player.GetArmorClass()), 221, 171, "STTNUM", 3, left, s);
        // Keys
        for (int k = 0; k < 3; k++) {
            if (carries(player, KEY_NAMES[k])) put(batch, "STKEYS" + k, 239, 171 + k * 10, left, s);
        }
        // The ammo table
        for (int a = 0; a < 4; a++) {
            number(batch, ammo(player, AMMO[a]), 288, AMMO_ROW_Y[a], "STYSNUM", 3, left, s);
            number(batch, DOOM_MAX[a], 314, AMMO_ROW_Y[a], "STYSNUM", 3, left, s);
        }
    }

    /** Draws a picture with its corner at (dx, dy) on Doom's screen, less Doom's own offsets, as Doom does. */
    private void put(Batch batch, String name, int dx, int dy, float left, float s) {
        TextureRegion r = pictures.get(name);
        if (r == null) return;
        int[] o = offsets.get(name);
        float x = dx - o[0], y = dy - o[1];
        float pw = r.getRegionWidth(), ph = r.getRegionHeight();
        batch.draw(r, left + x * s, (200f - y - ph) * s, pw * s, ph * s);
    }

    /** A number right-aligned at x, as Doom's STlib_drawNum: digits from the right, at most this many. */
    private void number(Batch batch, int n, int x, int y, String font, int digits, float left, float s) {
        TextureRegion zero = pictures.get(font + "0");
        if (zero == null) return;
        int width = zero.getRegionWidth();
        boolean negative = n < 0;
        n = Math.abs(n);
        int most = 1;
        for (int i = 0; i < digits; i++) most *= 10;
        if (n >= most) n = most - 1;
        if (n == 0) {
            put(batch, font + "0", x - width, y, left, s);
            return;
        }
        while (n > 0 && digits-- > 0) {
            x -= width;
            put(batch, font + (n % 10), x, y, left, s);
            n /= 10;
        }
        if (negative && pictures.containsKey("STTMINUS")) put(batch, "STTMINUS", x - 8, y, left, s);
    }

    private static int ammo(Player player, String type) {
        int count = 0;
        for (int i = 0; i < player.inventory.size; i++) {
            Item item = player.inventory.get(i);
            if (item instanceof ItemStack && type.equals(((ItemStack) item).stackType)) count += ((ItemStack) item).count;
        }
        return count;
    }

    private static boolean carries(Player player, String name) {
        for (int i = 0; i < player.inventory.size; i++) {
            Item item = player.inventory.get(i);
            if (item != null && name.equals(item.name)) return true;
        }
        return false;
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
        } else if (player.godMode) {
            set("STFGOD0", 5, 0.1f);
        } else if (faceTime <= 0f) {
            // Glancing about: a new look every half second.
            set("STFST" + pain + random.nextInt(3), 0, 0.5f);
        }
        // A face of one health keeps its look when health changes: Doom works the pain into it each time.
        if (face.length() == 7 && face.startsWith("STFST")) face = "STFST" + pain + face.charAt(6);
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
        if (!pictures.containsKey("STBAR")) {
            dispose();
            return false;
        }
        Pixmap one = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        one.setColor(1f, 1f, 1f, 1f);
        one.fill();
        white = new Texture(one);
        one.dispose();
        Gdx.app.log("Doom Delver", "status bar pictures from " + png.parent().parent().name());
        return true;
    }

    private void dispose() {
        pictures.clear();
        offsets.clear();
        if (sheet != null) sheet.dispose();
        if (white != null) white.dispose();
        sheet = null;
        white = null;
    }
}
