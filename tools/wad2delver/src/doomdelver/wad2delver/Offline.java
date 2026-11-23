package doomdelver.wad2delver;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.interrupt.managers.StringManager;

import java.lang.reflect.Proxy;
import java.util.HashMap;

/**
 * Minimal stand-ins for game services that exist only while Delver runs, so the game's own classes
 * can be constructed, saved and loaded from these offline tools.
 *
 * - StringManager: Trigger's constructor looks up its default use verb in the game's string table.
 *   An empty table makes lookups return the key (every warp we build overwrites useVerb anyway).
 * - Gdx.app: the level loader reports per-entity read errors through Gdx.app.error and then drops
 *   that entity and every one after it. We print those errors and count them so checks can fail.
 */
final class Offline {
    static int errors;

    /**
     * libGDX's native library (bundled in delver.jar). Needed to read the base game's entities.dat,
     * which contains a camera entity whose constructor does native matrix maths.
     */
    static synchronized void loadNatives() {
        com.badlogic.gdx.utils.GdxNativesLoader.load();
    }

    static synchronized void init() {
        if (StringManager.localizedStrings == null) StringManager.localizedStrings = new HashMap<>();
        if (Gdx.app == null) {
            Gdx.app = (Application) Proxy.newProxyInstance(Offline.class.getClassLoader(), new Class<?>[] {Application.class},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        if (name.equals("error") && args != null && args.length >= 2) {
                            errors++;
                            System.out.println("  [game error] " + args[0] + ": " + args[1]);
                        }
                        Class<?> r = method.getReturnType();
                        if (r == boolean.class) return false;
                        if (r == int.class) return 0;
                        if (r == long.class) return 0L;
                        if (r == float.class) return 0f;
                        return null;
                    });
        }
    }

    private Offline() {}
}
