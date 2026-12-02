package doomdelver.monsters;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

/**
 * Reads and sets the game's private fields. A monster's timers, its sounds and the gun's cycle are private to
 * the game, and the code here works beside the game's classes, not inside them. A field the game hasn't got
 * (another version of it) reads as the value given and is never set.
 */
final class Peek {
    private static final Map<String, Field> fields = new HashMap<String, Field>();
    private static final Field MISSING;

    static {
        Field none = null;
        try {
            none = Peek.class.getDeclaredField("MISSING");
        } catch (NoSuchFieldException impossible) {
            // It is this class's own field.
        }
        MISSING = none;
    }

    private Peek() {
    }

    private static Field field(Class<?> owner, String name) {
        String key = owner.getName() + '#' + name;
        Field f = fields.get(key);
        if (f == null) {
            try {
                f = owner.getDeclaredField(name);
                f.setAccessible(true);
            } catch (Throwable absent) {
                System.out.println("[Doom Delver] monsters: the game has no " + owner.getSimpleName() + "." + name);
                f = MISSING;
            }
            fields.put(key, f);
        }
        return f == MISSING ? null : f;
    }

    static boolean has(Class<?> owner, String name) {
        return field(owner, name) != null;
    }

    static float number(Object of, Class<?> owner, String name, float otherwise) {
        Field f = field(owner, name);
        if (f == null) return otherwise;
        try {
            return f.getFloat(of);
        } catch (Throwable unreadable) {
            return otherwise;
        }
    }

    static void set(Object of, Class<?> owner, String name, float value) {
        Field f = field(owner, name);
        if (f == null) return;
        try {
            f.setFloat(of, value);
        } catch (Throwable unwritable) {
            // Left as it was.
        }
    }

    static Object thing(Object of, Class<?> owner, String name) {
        Field f = field(owner, name);
        if (f == null) return null;
        try {
            return f.get(of);
        } catch (Throwable unreadable) {
            return null;
        }
    }

    static void thing(Object of, Class<?> owner, String name, Object value) {
        Field f = field(owner, name);
        if (f == null) return;
        try {
            f.set(of, value);
        } catch (Throwable unwritable) {
            // Left as it was.
        }
    }
}
