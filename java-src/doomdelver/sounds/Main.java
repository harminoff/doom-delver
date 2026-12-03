package doomdelver.sounds;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Sound;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.ObjectMap;
import com.interrupt.dungeoneer.Audio;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Item;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Gun;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.managers.EntityManager;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

/**
 * The Doom sounds the importer can't give a map by itself. With "Doom sounds" on, the things of a map the
 * player imported are a second set that names Doom's sounds (the importer's Sounds), but three sounds are
 * not a thing's to name:
 *
 * - the player's death and the teleporter are names written in the game's code ("sfx_death.mp3",
 *   "trap_tele.mp3"). The game keeps every sound it has loaded under the name it was asked for, so Doom's
 *   are put there under those names;
 * - the player has no sound for being hurt at all, so Doom's is played when their health drops;
 * - the pistol the player starts with comes from the mod's own data/player.dat, not from the map. A gun in
 *   the pack that the second set has under the same name is given that one's sounds.
 *
 * All of it only in a map the player imported, and only where the importer has put Doom's sounds: in the
 * mod's own maps and without them the sounds are Delver's, as before. Like the mod's other code this runs
 * only where a code mod loader is installed. If it fails a few times it switches itself off.
 */
public final class Main implements Runnable {
    private static final String STARTED = "doomdelver.sounds.started";
    /** The game's name for a sound, and Doom's sound that takes its place (as the importer names it). */
    private static final String[][] SWAPS = {{"sfx_death.mp3", "doomdelver/dspldeth.wav"}, {"trap_tele.mp3", "doomdelver/dstelept.wav"}};
    private static final String PAIN = "doomdelver/dsplpain.wav";
    /** The set of things that names Doom's sounds: there when the importer's "Doom sounds" is on. */
    private static final String CATEGORY = "Doom Delver SFX";
    /** Seconds between two sounds of pain: a shotgun's pellets land in one frame, a floor hurts twice a second. */
    private static final float PAIN_GAP = 0.3f;

    /** For the dev game's tools. */
    private static volatile String state = "not in a game";

    private ObjectMap<String, Sound> loaded;
    private final Map<String, Boolean> there = new HashMap<String, Boolean>();
    private String thereFor;
    private Player hurtPlayer;
    private int lastHp;
    private float sincePain = PAIN_GAP;
    private int pains, guns;
    private int failures;

    public static String state() {
        return state;
    }

    @Override
    public void run() {
        // Doom Delver in the mods folder and from the Workshop, both switched on, would both start: only the first does.
        if (System.getProperty(STARTED) != null) return;
        System.setProperty(STARTED, "yes");
        Thread waiter = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    while (Gdx.app == null) Thread.sleep(50);
                    Gdx.app.postRunnable(new Runnable() {
                        @Override
                        public void run() {
                            if (everyFrame()) Gdx.app.postRunnable(this);
                        }
                    });
                } catch (InterruptedException stopped) {
                    // The game is closing.
                }
            }
        }, "Doom Delver sounds");
        waiter.setDaemon(true);
        waiter.start();
        System.out.println("[Doom Delver] Doom's sounds for the player and the teleporter: code started");
    }

    /** False once it has given up. */
    private boolean everyFrame() {
        try {
            GameApplication app = GameApplication.instance;
            if (app == null || Game.inEditor) return true;
            Game game = Game.instance;
            boolean running = app.getScreen() == app.mainScreen && game != null && game.player != null && game.level != null
                    && !game.player.isDead && (OverlayManager.instance == null || !OverlayManager.instance.shouldPauseGame());
            if (!running) {
                if (game == null || game.player == null || game.level == null) state = "not in a game";
                return true;
            }
            String file = game.level.levelFileName;
            boolean mine = file != null && file.startsWith("levels/mymaps-");
            boolean doom = mine && EntityManager.instance != null && EntityManager.instance.getEntityTemplate(CATEGORY, "Pistol") != null;
            if (thereFor == null || !thereFor.equals(file)) {
                // Looked for again in each level: the importer may have run while the game was open.
                there.clear();
                thereFor = file;
            }
            int swapped = swap(doom);
            Player player = game.player;
            if (doom) {
                guns += guns(player);
                pain(player, Math.min(Gdx.graphics.getDeltaTime(), 0.1f));
            }
            hurtPlayer = player;
            lastHp = player.hp;
            state = !mine ? "Delver's sounds: not a map the player imported"
                    : !doom ? "Delver's sounds: the map was imported without Doom's"
                    : "Doom's sounds: " + swapped + " of " + SWAPS.length + " of the game's own replaced (death, teleporter), "
                            + guns + " gun(s) given Doom's, " + pains + " sound(s) of pain";
            return true;
        } catch (Throwable problem) {
            System.out.println("[Doom Delver] sounds: " + problem);
            if (++failures < 3) return true;
            state = "off";
            System.out.println("[Doom Delver] Doom's sounds for the player and the teleporter are off until the game restarts");
            return false;
        }
    }

    /**
     * Puts Doom's sounds under the game's names, or takes them out again so that the game loads its own the
     * next time it plays them. Returns how many of the game's names hold Doom's sound now.
     *
     * The game empties its sounds when a game starts or ends (Audio.disposeAudio), which takes these out
     * with the rest, so this looks every frame. A sound kept under two names is closed twice there, which
     * the game's sound library allows.
     */
    private int swap(boolean doom) throws Exception {
        if (loaded == null) {
            Field field = Audio.class.getDeclaredField("loadedSounds");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            ObjectMap<String, Sound> map = (ObjectMap<String, Sound>) field.get(null);
            loaded = map;
        }
        int swapped = 0;
        for (String[] swap : SWAPS) {
            Sound now = loaded.get(swap[0]);
            Sound doomSound = loaded.get(swap[1]);
            if (!doom) {
                if (now != null && now == doomSound) loaded.remove(swap[0]);
                continue;
            }
            if (doomSound == null) {
                if (!there(swap[1])) continue;
                doomSound = Audio.loadSound(swap[1]);
                if (doomSound == null) {
                    there.put(swap[1], Boolean.FALSE); // it is there but can't be read: not asked for every frame
                    continue;
                }
            }
            if (now != doomSound) loaded.put(swap[0], doomSound);
            swapped++;
        }
        return swapped;
    }

    /** True if a mod has this sound (a name as the game's things write it, under audio). */
    private boolean there(String sound) {
        Boolean known = there.get(sound);
        if (known == null) {
            FileHandle file = Game.modManager == null ? null : Game.modManager.findFile("audio/" + sound);
            known = file != null && file.exists();
            there.put(sound, known);
        }
        return known;
    }

    /**
     * Gives the guns in the pack Doom's sounds: those the map's own set of things has under the same name
     * (the pistol the player starts with, and any gun carried in from one of the mod's maps). Returns how
     * many were changed.
     */
    private int guns(Player player) {
        int changed = 0;
        if (player.inventory == null) return 0;
        for (int i = 0; i < player.inventory.size; i++) {
            Item item = player.inventory.get(i);
            if (!(item instanceof Gun) || item.name == null) continue;
            Entity template = EntityManager.instance.getEntityTemplate(CATEGORY, item.name);
            if (!(template instanceof Gun)) continue;
            Gun gun = (Gun) item, doom = (Gun) template;
            if (same(gun.fireSound, doom.fireSound) && same(gun.pickupSound, doom.pickupSound)) continue;
            gun.fireSound = doom.fireSound;
            gun.pickupSound = doom.pickupSound;
            changed++;
        }
        return changed;
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /** Doom's sound of pain when the player's health has dropped and they live. */
    private void pain(Player player, float delta) {
        sincePain += delta;
        if (player != hurtPlayer || player.hp >= lastHp || player.hp <= 0 || sincePain < PAIN_GAP) return;
        if (!there(PAIN)) return;
        sincePain = 0;
        pains++;
        Audio.playSound(PAIN, 0.7f);
    }
}
