package doomdelver.devgame;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ScreenUtils;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.GameManager;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.game.Options;
import com.interrupt.dungeoneer.gfx.drawables.DrawableMesh;
import com.interrupt.dungeoneer.gfx.drawables.DrawableSprite;
import com.interrupt.dungeoneer.overlays.Overlay;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.screens.GameScreen;
import com.interrupt.dungeoneer.screens.LoadingScreen;
import com.interrupt.dungeoneer.tiles.Tile;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Lets a helper look at and drive the dev copy of the game over HTTP on 127.0.0.1 (tools\delver-mcp
 * wraps it as MCP tools). Each request becomes a job done on the game's own thread at the start of a
 * frame, over as many frames as it needs, so it never races the game. Pictures are of the last frame
 * shown. Modelled on Delver HD's dev tools.
 *
 * Paths: /status /log /shot /look /tiles /entities /maps /newgame /title /continue /gameover /warp /god /hurt /lives /menu /kill /trigger /use
 * /resume /hud /quit. Query parameters are listed with each one below and in tools\delver-mcp\server.py.
 */
final class DevServer {
    private static final ArrayDeque<String> messages = new ArrayDeque<String>();
    private static final ConcurrentLinkedQueue<Job> jobs = new ConcurrentLinkedQueue<Job>();
    private static Job current;

    private DevServer() {
    }

    // ---- The game's messages ----------------------------------------------------------------------

    /** Keeps the last few hundred lines the game prints, and writes them all to devgame-log.txt. */
    static void keepMessages() {
        OutputStream file;
        try {
            file = new FileOutputStream("devgame-log.txt", false);
        } catch (Exception problem) {
            file = null;
        }
        final OutputStream log = file;
        System.setOut(new PrintStream(new Kept(System.out, log), true));
        System.setErr(new PrintStream(new Kept(System.err, log), true));
    }

    private static final class Kept extends OutputStream {
        private final OutputStream on, log;
        private final StringBuilder line = new StringBuilder();

        Kept(OutputStream on, OutputStream log) {
            this.on = on;
            this.log = log;
        }

        @Override
        public void write(int b) throws java.io.IOException {
            on.write(b);
            synchronized (messages) {
                if (log != null) log.write(b);
                if (b == '\n') {
                    messages.addLast(line.toString());
                    line.setLength(0);
                    while (messages.size() > 500) messages.removeFirst();
                } else if (b != '\r') {
                    line.append((char) b);
                }
            }
        }

        @Override
        public void flush() throws java.io.IOException {
            on.flush();
            synchronized (messages) {
                if (log != null) log.flush();
            }
        }
    }

    // ---- Server and frame loop ----------------------------------------------------------------------

    static void start(int port) {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
            server.createContext("/", DevServer::answer);
            server.start();
            System.out.println("[devgame] dev tools listening on 127.0.0.1:" + port);
        } catch (Throwable problem) {
            System.out.println("[devgame] dev tools could not start: " + problem);
            return;
        }
        Thread waiter = new Thread(() -> {
            try {
                while (Gdx.app == null) Thread.sleep(50);
                Gdx.app.postRunnable(DevServer::everyFrame);
            } catch (InterruptedException closing) {
                // The game is closing.
            }
        }, "devgame");
        waiter.setDaemon(true);
        waiter.start();
    }

    /** God mode as /god last set it: kept on the player through level changes and new games. */
    private static volatile Boolean god;

    /** At the start of every frame, before the game runs and draws it. */
    private static void everyFrame() {
        try {
            Player p = god == null ? null : player();
            if (p != null) p.godMode = god;
            if (current == null) current = jobs.poll();
            if (current != null) {
                Job job = current;
                boolean finished;
                try {
                    finished = job.step();
                    job.frame++;
                } catch (Throwable problem) {
                    job.fail(String.valueOf(problem));
                    problem.printStackTrace(System.out);
                    finished = true;
                }
                if (finished) {
                    current = null;
                    job.done.countDown();
                }
            }
        } finally {
            Gdx.app.postRunnable(DevServer::everyFrame);
        }
    }

    private static void answer(HttpExchange exchange) {
        try {
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/log")) {
                StringBuilder out = new StringBuilder();
                synchronized (messages) {
                    int skip = Math.max(0, messages.size() - 200);
                    for (String m : messages) if (skip-- <= 0) out.append(m).append('\n');
                }
                send(exchange, 200, "text/plain; charset=utf-8", out.toString().getBytes("UTF-8"));
                return;
            }
            Job job = jobFor(path, query(exchange.getRequestURI().getRawQuery()));
            if (job == null) {
                send(exchange, 404, "application/json", ("{\"error\":\"unknown: " + path + "\"}").getBytes("UTF-8"));
                return;
            }
            jobs.add(job);
            if (!job.done.await(60, TimeUnit.SECONDS)) {
                send(exchange, 504, "application/json", "{\"error\":\"the game did not answer in time (loading, or stuck?)\"}".getBytes("UTF-8"));
                return;
            }
            send(exchange, job.status, job.type, job.body == null ? "{}".getBytes("UTF-8") : job.body);
        } catch (Throwable problem) {
            try {
                send(exchange, 500, "application/json", ("{\"error\":" + quote(String.valueOf(problem)) + "}").getBytes("UTF-8"));
            } catch (Throwable ignored) {
                // The asker went away.
            }
        }
    }

    private static void send(HttpExchange exchange, int status, String type, byte[] body) throws Exception {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, body.length);
        OutputStream out = exchange.getResponseBody();
        out.write(body);
        out.close();
    }

    private static Map<String, String> query(String raw) throws Exception {
        Map<String, String> ask = new HashMap<String, String>();
        if (raw == null) return ask;
        for (String part : raw.split("&")) {
            int eq = part.indexOf('=');
            if (eq < 0) ask.put(URLDecoder.decode(part, "UTF-8"), "");
            else ask.put(URLDecoder.decode(part.substring(0, eq), "UTF-8"), URLDecoder.decode(part.substring(eq + 1), "UTF-8"));
        }
        return ask;
    }

    // ---- Jobs -------------------------------------------------------------------------------------

    private abstract static class Job {
        final Map<String, String> ask;
        final CountDownLatch done = new CountDownLatch(1);
        int frame;
        float lift = Float.NaN;
        byte[] body;
        String type = "application/json";
        int status = 200;

        Job(Map<String, String> ask) {
            this.ask = ask;
        }

        /** Called once a frame until it returns true. */
        abstract boolean step() throws Exception;

        boolean json(String text) {
            body = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return true;
        }

        boolean fail(String why) {
            status = 400;
            return json("{\"error\":" + quote(why) + "}");
        }

        float f(String name, float otherwise) {
            String v = ask.get(name);
            return v == null || v.isEmpty() ? otherwise : Float.parseFloat(v);
        }

        boolean has(String name) {
            return ask.get(name) != null && !ask.get(name).isEmpty();
        }

        String s(String name) {
            return ask.get(name);
        }
    }

    private interface Step {
        boolean step(Job job) throws Exception;
    }

    private static Job job(Map<String, String> ask, Step step) {
        return new Job(ask) {
            boolean step() throws Exception {
                return step.step(this);
            }
        };
    }

    private static Job jobFor(String path, Map<String, String> ask) {
        switch (path) {
            case "/status":
                return job(ask, j -> j.json(status()));
            case "/shot":
                // x y z lx ly lh rot yrot: where to stand and look (all optional); scale (0.1..1, default 0.5);
                // frames to wait before the picture (default 4 if moved, else 2); hud=0 hides the game's HUD.
                return job(ask, j -> {
                    if (j.frame == 0 && j.has("hud")) Options.instance.hideUI = "0".equals(j.s("hud"));
                    boolean moved = place(j);
                    if (j.frame < (int) j.f("frames", moved ? 4 : 2)) return false;
                    j.body = picture(j.f("scale", 0.5f));
                    j.type = "image/png";
                    return true;
                });
            case "/look":
                return job(ask, j -> {
                    place(j);
                    return j.frame >= (int) j.f("frames", 3) && j.json(status());
                });
            case "/tiles":
                return job(ask, j -> j.json(tiles((int) j.f("x", -1), (int) j.f("y", -1), (int) j.f("r", 10))));
            case "/entities":
                return job(ask, j -> j.json(entities(j.f("radius", 6f), j.s("class"))));
            case "/maps":
                return job(ask, j -> j.json(maps()));
            case "/newgame":
                // slot (0..2, default 2): starts a new game there, from the title screen only. The dev copy's
                // own save in that slot is deleted first.
                return job(ask, j -> j.json(newGame((int) j.f("slot", 2))));
            case "/title":
                // Quits to the title screen as the pause menu does, which saves the game where the player stands.
                return job(ask, j -> {
                    if (!playing()) return j.fail("not in a game");
                    OverlayManager.instance.clear();
                    GameApplication.ShowMainMenuScreen();
                    return j.json("{\"title\":true}");
                });
            case "/continue":
                // slot (0..2, default 2): loads the dev copy's save in that slot, from the title screen, as Play does.
                return job(ask, j -> {
                    int slot = (int) j.f("slot", 2);
                    if (playing()) return j.fail("a game is being played: /title first");
                    if (!new File("save/" + slot + "/player.dat").isFile()) return j.fail("no save in slot " + slot);
                    GameApplication.instance.mainScreen.didStart = false;
                    GameApplication.SetScreen(new LoadingScreen("LOADING", slot));
                    return j.json("{\"loading\":" + slot + "}");
                });
            case "/gameover":
                // The game's own game over, as when the player has died and nothing holds it off: the save is deleted.
                return job(ask, j -> {
                    if (!playing()) return j.fail("not in a game");
                    Game.instance.OnGameOver();
                    return j.json("{\"gameover\":true}");
                });
            case "/warp":
                // level: part of a level file or name from /maps. Uses the warp in this level that goes there.
                return job(ask, j -> j.json(warp(j.s("level"))));
            case "/spot":
                // save: a player.dat from the player's own game (written when they quit to the title or change
                // level). Goes to the level it names ("My map 2" is mymaps-02-<skill>, skill=medium by default)
                // and stands where the player stood, facing their way. The dev game must have their My Maps.
                return job(ask, j -> spot(j));
            case "/god":
                // on=1 (default) or 0. Kept through level changes and new games, so it can be set before one.
                return job(ask, j -> {
                    god = !"0".equals(j.s("on"));
                    Player p = player();
                    if (p != null) {
                        p.godMode = god;
                        p.hp = p.getMaxHp();
                    }
                    return j.json("{\"god\":" + god + "}");
                });
            case "/hurt":
                // hp (default 0): sets the player's health, with god mode off. At 0 the player dies as the game has it.
                return job(ask, j -> {
                    Player p = player();
                    if (p == null || !playing()) return j.fail("not in a game");
                    god = null;
                    p.godMode = false;
                    p.hp = (int) j.f("hp", 0f);
                    return j.json("{\"hp\":" + p.hp + "}");
                });
            case "/lives":
                // What the mod's map restarts are doing (doomdelver.lives, code mods on); press=1 presses the key
                // that starts the map over while the player lies dead. do=save and do=load are the quicksave keys
                // (F6, F9; load also while dead), do=restart the in-map menu's Restart map. "tally" is the running
                // count for the screen between maps.
                return job(ask, j -> {
                    try {
                        Class<?> lives = Class.forName("doomdelver.lives.Main");
                        if (j.frame == 0) {
                            if ("1".equals(j.s("press"))) lives.getMethod("press").invoke(null);
                            if (j.has("do")) lives.getMethod("ask", String.class).invoke(null, j.s("do"));
                        }
                        if (j.frame < 3) return false;
                        Player p = player();
                        Object tally = Class.forName("doomdelver.menu.Tally").getMethod("state").invoke(null);
                        return j.json("{\"lives\":" + quote(String.valueOf(lives.getMethod("state").invoke(null)))
                                + ",\"dead\":" + (p != null && p.isDead) + ",\"tally\":" + quote(String.valueOf(tally)) + "}");
                    } catch (ClassNotFoundException off) {
                        return j.fail("the mod's code isn't loaded: start with -CodeMods");
                    }
                });
            case "/menu":
                // The mod's map menu (doomdelver.menu, code mods on): its page and lines, or "closed". In the map
                // selector it is the campaign menu, inside a map the short one (save, load, restart). open=1 opens
                // it as F1 does; choose=text presses the first line with that text in it. The screen between maps
                // answers here too: what it says, and any choose goes on from it.
                return job(ask, j -> {
                    try {
                        Class<?> menu = Class.forName("doomdelver.menu.Menu");
                        if (j.frame == 0) {
                            if ("1".equals(j.s("open"))) menu.getMethod("open").invoke(null);
                            if (j.has("choose")) menu.getMethod("choose", String.class).invoke(null, j.s("choose"));
                        }
                        // A few frames, so what was asked has been done before the answer says where the menu is.
                        if (j.frame < 4) return false;
                        return j.json("{\"menu\":" + quote(String.valueOf(menu.getMethod("state").invoke(null))) + "}");
                    } catch (ClassNotFoundException off) {
                        return j.fail("the mod's code isn't loaded: start with -CodeMods");
                    }
                });
            case "/items":
                // The mod's walk-over pickups and weapon numbers (doomdelver.items, code mods on): what was picked
                // up last, where the last gun was put, and the quick slots with what is in hand. key=N presses
                // number key N: the game's own quick-slot action, and the mod's code told of the key. drop=N
                // drops what is in place N of the pack (1 the first quick slot) at the player's feet.
                return job(ask, j -> {
                    try {
                        Class<?> items = Class.forName("doomdelver.items.Main");
                        Player p = player();
                        if (p == null || !playing()) return j.fail("not in a game");
                        if (j.frame == 0 && j.has("key")) {
                            int key = (int) j.f("key", 0f);
                            p.DoHotbarAction(key);
                            items.getMethod("press", int.class).invoke(null, key);
                        }
                        if (j.frame == 0 && j.has("drop")) p.dropItem(Integer.valueOf((int) j.f("drop", 0f) - 1), level(), 0f);
                        if (j.frame < 4) return false;
                        StringBuilder out = new StringBuilder("{\"items\":" + quote(String.valueOf(items.getMethod("state").invoke(null)))
                                + ",\"hp\":" + p.hp + ",\"quickSlots\":" + p.hotbarSize + ",\"held\":"
                                + (p.GetHeldItem() == null ? "null" : quote(p.GetHeldItem().name)) + ",\"pack\":[");
                        for (int i = 0; i < p.inventory.size; i++) {
                            com.interrupt.dungeoneer.entities.Item item = p.inventory.get(i);
                            String name = item == null ? null : item instanceof com.interrupt.dungeoneer.entities.items.ItemStack
                                    ? item.name + " x" + ((com.interrupt.dungeoneer.entities.items.ItemStack) item).count : item.name;
                            out.append(i == 0 ? "" : ",").append(name == null ? "null" : quote(name));
                        }
                        out.append("],\"worn\":[");
                        boolean first = true;
                        for (Map.Entry<String, com.interrupt.dungeoneer.entities.Item> worn : p.equippedItems.entrySet()) {
                            if (worn.getValue() == null) continue;
                            out.append(first ? "" : ",").append(quote(worn.getKey() + ": " + worn.getValue().name));
                            first = false;
                        }
                        return j.json(out.append("]}").toString());
                    } catch (ClassNotFoundException off) {
                        return j.fail("the mod's code isn't loaded: start with -CodeMods");
                    }
                });
            case "/powerups":
                // The mod's power-ups (doomdelver.items, code mods on): which the player has and for how long, and
                // the game's effects on the player by name. give=NAME puts one of the mod's power-up things at
                // the player's feet, to be walked onto as in a map (Invulnerability, RadiationSuit, LightGoggles,
                // ComputerMap, PartialInvisibility); ahead=N puts it N tiles in front of them instead, to be looked at.
                return job(ask, j -> {
                    try {
                        Class<?> items = Class.forName("doomdelver.items.Main");
                        Player p = player();
                        if (p == null || !playing()) return j.fail("not in a game");
                        if (j.frame == 0 && j.has("give")) {
                            String gave = String.valueOf(items.getMethod("give", String.class, float.class).invoke(null, j.s("give"), j.f("ahead", 0f)));
                            if (!gave.contains("put at")) return j.fail(gave);
                        }
                        if (j.frame < 6) return false;
                        StringBuilder out = new StringBuilder("{\"items\":" + quote(String.valueOf(items.getMethod("state").invoke(null)))
                                + ",\"hp\":" + p.hp + ",\"lighting\":" + com.interrupt.dungeoneer.GameManager.renderer.enableLighting
                                + ",\"flash\":" + quote(Game.flashTimer > 0f ? Game.flashColor + " at " + Game.flashTimer / Game.flashLength : "none")
                                + ",\"effects\":[");
                        for (int i = 0; p.statusEffects != null && i < p.statusEffects.size; i++) {
                            com.interrupt.dungeoneer.statuseffects.StatusEffect e = p.statusEffects.get(i);
                            out.append(i == 0 ? "" : ",").append(quote(e.name + " " + Math.round(e.timer / 60f) + " s (" + e.getClass().getSimpleName()
                                    + ", damage x" + e.damageMod + ", magic x" + e.magicDamageMod + ")"));
                        }
                        return j.json(out.append("]}").toString());
                    } catch (ClassNotFoundException off) {
                        return j.fail("the mod's code isn't loaded: start with -CodeMods");
                    }
                });
            case "/sounds":
                // The mod's Doom sounds for the player (doomdelver.sounds, code mods on): whether the level has
                // Doom's or Delver's, what was replaced, and the guns in the pack with the sound each fires with.
                // Drop the player's health with /hurt to hear (and count) Doom's sound of pain.
                return job(ask, j -> {
                    try {
                        Class<?> sounds = Class.forName("doomdelver.sounds.Main");
                        Player p = player();
                        if (p == null || !playing()) return j.fail("not in a game");
                        if (j.frame < 4) return false;
                        StringBuilder out = new StringBuilder("{\"sounds\":" + quote(String.valueOf(sounds.getMethod("state").invoke(null)))
                                + ",\"hp\":" + p.hp + ",\"guns\":[");
                        boolean first = true;
                        for (int i = 0; i < p.inventory.size; i++) {
                            com.interrupt.dungeoneer.entities.Item item = p.inventory.get(i);
                            if (!(item instanceof com.interrupt.dungeoneer.entities.items.Gun)) continue;
                            com.interrupt.dungeoneer.entities.items.Gun gun = (com.interrupt.dungeoneer.entities.items.Gun) item;
                            out.append(first ? "" : ",").append(quote(gun.name + ": fires " + gun.fireSound + ", picked up " + gun.pickupSound));
                            first = false;
                        }
                        return j.json(out.append("]}").toString());
                    } catch (ClassNotFoundException off) {
                        return j.fail("the mod's code isn't loaded: start with -CodeMods");
                    }
                });
            case "/automap":
                // The mod's automap (doomdelver.automap, code mods on): whether it is up, its zoom, how much of
                // the level is seen and how many lines that makes. open=1 or 0 opens or shuts it; key=1 presses
                // the game's map key instead, which opens the game's own map screen for the code to replace;
                // tiles=N sets the zoom to N tiles from the top of the map to its bottom.
                return job(ask, j -> {
                    try {
                        Class<?> automap = Class.forName("doomdelver.automap.Main");
                        if (player() == null || !playing()) return j.fail("not in a game");
                        if (j.frame == 0 && j.has("open")) automap.getMethod("open", boolean.class).invoke(null, !"0".equals(j.s("open")));
                        if (j.frame == 0 && j.has("tiles")) automap.getMethod("tilesHigh", float.class).invoke(null, j.f("tiles", 30f));
                        if (j.frame == 0 && j.has("key") && com.interrupt.dungeoneer.overlays.OverlayManager.instance.current() == null) {
                            com.interrupt.dungeoneer.overlays.OverlayManager.instance.push(new com.interrupt.dungeoneer.overlays.MapOverlay());
                        }
                        if (j.frame < 14) return false; // past the next reading of the level
                        com.interrupt.dungeoneer.overlays.Overlay top = com.interrupt.dungeoneer.overlays.OverlayManager.instance.current();
                        return j.json("{\"automap\":" + quote(String.valueOf(automap.getMethod("state").invoke(null)))
                                + ",\"overlay\":" + (top == null ? "null" : quote(top.getClass().getSimpleName())) + "}");
                    } catch (ClassNotFoundException off) {
                        return j.fail("the mod's code isn't loaded: start with -CodeMods");
                    }
                });
            case "/monsters":
                // The mod's monsters (doomdelver.monsters, code mods on): what the last shot woke and who is
                // fighting whom. noise=1 makes a shot's noise at the player; fire=1 fires the gun in their hand, as
                // the attack key does; sleep=1 first puts every monster in the level back to sleep; set=NAME&on=NAME
                // turns the nearest monster of the first kind on the nearest of the second, as if hit by it.
                return job(ask, j -> {
                    try {
                        Class<?> monsters = Class.forName("doomdelver.monsters.Main");
                        Player p = player();
                        Level level = level();
                        if (p == null || level == null || !playing()) return j.fail("not in a game");
                        if (j.frame == 0) {
                            if ("1".equals(j.s("sleep"))) {
                                for (int i = 0; i < level.entities.size; i++) {
                                    Entity e = level.entities.get(i);
                                    if (e instanceof Monster) ((Monster) e).alerted = false;
                                }
                            }
                            if ("1".equals(j.s("noise"))) monsters.getMethod("noise").invoke(null);
                            if ("1".equals(j.s("fire"))) {
                                com.interrupt.dungeoneer.entities.Item held = p.GetHeldItem();
                                if (!(held instanceof com.interrupt.dungeoneer.entities.items.Gun)) return j.fail("the player holds no gun");
                                ((com.interrupt.dungeoneer.entities.items.Gun) held).doAttack(p, level, 1f);
                            }
                            if (j.has("set") && j.has("on")) {
                                monsters.getMethod("provoke", String.class, String.class).invoke(null, j.s("set"), j.s("on"));
                            }
                        }
                        if (j.frame < 4) return false;
                        int awake = 0, asleep = 0;
                        for (int i = 0; i < level.entities.size; i++) {
                            Entity e = level.entities.get(i);
                            if (!(e instanceof Monster) || !e.isActive || !((Monster) e).isAlive()) continue;
                            if (((Monster) e).alerted) awake++;
                            else asleep++;
                        }
                        return j.json("{\"monsters\":" + quote(String.valueOf(monsters.getMethod("state").invoke(null)))
                                + (j.has("set") ? ",\"set\":" + quote(String.valueOf(monsters.getMethod("answer").invoke(null))) : "")
                                + ",\"awake\":" + awake + ",\"asleep\":" + asleep + "}");
                    } catch (ClassNotFoundException off) {
                        return j.fail("the mod's code isn't loaded: start with -CodeMods");
                    }
                });
            case "/kill":
                // name: part of a monster's name (or "all"); radius: only within this many tiles of the player.
                return job(ask, j -> j.json(kill(j.s("name"), j.f("radius", 9999f))));
            case "/trigger":
                return job(ask, j -> {
                    Level level = Game.GetLevel();
                    if (level == null) return j.fail("no level");
                    level.trigger(player(), j.s("id"), j.has("value") ? j.s("value") : "");
                    return j.json("{\"triggered\":" + quote(j.s("id")) + "}");
                });
            case "/use":
                // Presses use, as the use key does, at what the player faces (after placing them, if asked).
                return job(ask, j -> {
                    boolean moved = place(j);
                    if (j.frame < (moved ? 3 : 0)) return false;
                    Player p = player();
                    if (p == null) return j.fail("no player");
                    p.Use(Game.GetLevel());
                    return j.json("{\"used\":true}");
                });
            case "/wait":
                return job(ask, j -> j.frame >= (int) j.f("frames", 60) && j.json(status()));
            case "/inventory":
                // Opens or closes the inventory, as its key does.
                return job(ask, j -> {
                    if (Game.instance == null || Game.instance.player == null) return j.fail("no game");
                    Game.instance.toggleInventory();
                    return j.json("{\"inventory\":" + Game.instance.getShowingMenu() + "}");
                });
            case "/resume":
                return job(ask, j -> {
                    OverlayManager overlays = OverlayManager.instance;
                    Overlay over = overlays != null ? overlays.current() : null;
                    if (over == null) return j.json("{\"closed\":null}");
                    overlays.remove(over);
                    return j.json("{\"closed\":" + quote(over.getClass().getSimpleName()) + "}");
                });
            case "/pack":
                // What the player carries, with their level and health. take=part of an item's name first puts the
                // nearest such item lying in the level into the pack, as picking it up does.
                return job(ask, j -> {
                    Player p = player();
                    Level level = level();
                    if (p == null || level == null) return j.fail("no game");
                    String taken = null;
                    if (j.has("take")) {
                        com.interrupt.dungeoneer.entities.Item best = null;
                        for (int i = 0; i < level.entities.size; i++) {
                            Entity e = level.entities.get(i);
                            if (!(e instanceof com.interrupt.dungeoneer.entities.Item) || !e.isActive) continue;
                            String name = nameOf(e);
                            if (name == null || !name.toLowerCase(Locale.ROOT).contains(j.s("take").toLowerCase(Locale.ROOT))) continue;
                            if (best == null || Math.hypot(e.x - p.x, e.y - p.y) < Math.hypot(best.x - p.x, best.y - p.y)) {
                                best = (com.interrupt.dungeoneer.entities.Item) e;
                            }
                        }
                        if (best == null) return j.fail("no item with that name lies in this level");
                        if (!p.addToInventory(best)) return j.fail("the pack is full");
                        level.entities.removeValue(best, true);
                        taken = nameOf(best);
                    }
                    StringBuilder out = new StringBuilder("{\"level\":" + p.level + ",\"hp\":" + p.hp + ",\"maxHp\":" + p.getMaxHp()
                            + (taken == null ? "" : ",\"took\":" + quote(taken)) + ",\"carries\":[");
                    boolean first = true;
                    for (com.interrupt.dungeoneer.entities.Item i : p.inventory) {
                        if (i == null) continue;
                        out.append(first ? "" : ",").append(quote(i.name + " (" + i.getClass().getSimpleName() + ")"));
                        first = false;
                    }
                    return j.json(out.append("]}").toString());
                });
            case "/loot":
                // n (default 300): rolls the game's random item sources n times each with the loaded item
                // pool and counts what comes out by name. Also the item files game.dat names, and the player's
                // inventory. Read-only except that potions get shuffled once, as the first potion of a game does.
                return job(ask, j -> j.json(loot((int) j.f("n", 300))));
            case "/quit":
                return job(ask, j -> {
                    Gdx.app.exit();
                    return j.json("{\"quitting\":true}");
                });
            default:
                return null;
        }
    }

    // ---- What the jobs do -------------------------------------------------------------------------

    private static Player player() {
        return Game.instance != null ? Game.instance.player : null;
    }

    private static Level level() {
        return GameManager.renderer != null ? GameManager.renderer.loadedLevel : null;
    }

    private static boolean playing() {
        return GameApplication.instance != null && GameApplication.instance.getScreen() instanceof GameScreen;
    }

    /** Puts the player where asked and keeps them there, each frame of the job. */
    private static boolean place(Job job) {
        Player player = player();
        if (player == null) return false;
        if (!(job.has("x") || job.has("y") || job.has("rot") || job.has("lx"))) return false;
        if (Float.isNaN(job.lift)) job.lift = player.z - floorAt(player.x, player.y, player.z);
        if (job.has("x")) player.x = job.f("x", player.x);
        if (job.has("y")) player.y = job.f("y", player.y);
        if (job.has("z")) player.z = job.f("z", player.z);
        else if (job.has("x") || job.has("y")) player.z = floorAt(player.x, player.y, player.z - job.lift) + job.lift;
        player.xa = 0f;
        player.ya = 0f;
        player.za = 0f;
        if (job.has("rot")) player.rot = job.f("rot", player.rot);
        if (job.has("yrot")) player.yrot = job.f("yrot", player.yrot);
        if (job.has("lx")) {
            PerspectiveCamera camera = GameManager.renderer != null ? GameManager.renderer.camera : null;
            float eye = camera != null ? camera.position.y : player.z + 0.5f;
            float dx = job.f("lx", player.x) - player.x, dy = job.f("ly", player.y) - player.y;
            float dh = job.f("lh", eye) - eye;
            player.rot = (float) Math.atan2(-dx, -dy) - 3.14f;
            player.yrot = (float) Math.atan2(dh, Math.sqrt(dx * dx + dy * dy));
        }
        return true;
    }

    private static float floorAt(float x, float y, float otherwise) {
        Level level = level();
        if (level == null) return otherwise;
        Tile tile = level.getTileOrNull((int) Math.floor(x), (int) Math.floor(y));
        return tile != null ? tile.getFloorHeight(x, y) : otherwise;
    }

    private static byte[] picture(float scale) throws Exception {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_FRONT);
        Pixmap shot = ScreenUtils.getFrameBufferPixmap(0, 0, w, h);
        org.lwjgl.opengl.GL11.glReadBuffer(org.lwjgl.opengl.GL11.GL_BACK);
        scale = Math.max(0.1f, Math.min(scale, 1f));
        int ow = Math.max(1, Math.round(w * scale)), oh = Math.max(1, Math.round(h * scale));
        Pixmap upright = new Pixmap(w, h, Pixmap.Format.RGB888);
        for (int y = 0; y < h; y++) upright.drawPixmap(shot, 0, y, 0, h - 1 - y, w, 1);
        Pixmap out = new Pixmap(ow, oh, Pixmap.Format.RGB888);
        out.setFilter(Pixmap.Filter.BiLinear);
        out.drawPixmap(upright, 0, 0, w, h, 0, 0, ow, oh);
        File file = File.createTempFile("devgame-shot", ".png");
        PixmapIO.writePNG(new FileHandle(file), out);
        shot.dispose();
        upright.dispose();
        out.dispose();
        byte[] bytes = Files.readAllBytes(file.toPath());
        file.delete();
        return bytes;
    }

    private static String status() {
        StringBuilder out = new StringBuilder("{");
        out.append("\"fps\":").append(Gdx.graphics.getFramesPerSecond());
        Object screen = GameApplication.instance != null ? GameApplication.instance.getScreen() : null;
        out.append(",\"screen\":").append(quote(screen == null ? null : screen.getClass().getSimpleName()));
        OverlayManager overlays = OverlayManager.instance;
        Overlay over = overlays != null ? overlays.current() : null;
        out.append(",\"overlay\":").append(quote(over == null ? null : over.getClass().getSimpleName()));
        Level level = level();
        if (level != null) {
            out.append(",\"level\":{\"name\":").append(quote(level.levelName)).append(",\"file\":").append(quote(level.levelFileName))
                    .append(",\"size\":[").append(level.width).append(',').append(level.height).append("]}");
        }
        Player player = player();
        if (player != null && playing()) {
            out.append(",\"player\":{\"x\":").append(num(player.x)).append(",\"y\":").append(num(player.y)).append(",\"z\":").append(num(player.z))
                    .append(",\"rot\":").append(num(player.rot)).append(",\"yrot\":").append(num(player.yrot))
                    .append(",\"hp\":").append(player.hp).append(",\"god\":").append(player.godMode).append(",\"seen\":").append(num(player.visiblityMod))
                    .append(",\"floor\":").append(num(floorAt(player.x, player.y, Float.NaN))).append('}');
        }
        return out.append('}').toString();
    }

    /** The level round a place, a row a line: '#' solid, '~' water, '^' lava, '.' open, '@' the player; and heights. */
    private static String tiles(int cx, int cy, int r) {
        Level level = level();
        if (level == null) return "{\"error\":\"no level\"}";
        Player player = player();
        if (cx < 0) cx = player != null ? (int) player.x : level.width / 2;
        if (cy < 0) cy = player != null ? (int) player.y : level.height / 2;
        StringBuilder rows = new StringBuilder(), heights = new StringBuilder();
        for (int y = cy - r; y <= cy + r; y++) {
            if (rows.length() > 0) {
                rows.append(',');
                heights.append(',');
            }
            rows.append('"');
            heights.append('[');
            for (int x = cx - r; x <= cx + r; x++) {
                Tile t = level.getTileOrNull(x, y);
                char c = t == null || t.renderSolid ? '#' : t.data != null && t.data.isLava ? '^' : t.data != null && t.data.isWater ? '~' : '.';
                if (c != '#' && player != null && (int) player.x == x && (int) player.y == y) c = '@';
                rows.append(c);
                if (x > cx - r) heights.append(',');
                heights.append(c == '#' ? "null" : "[" + num(t.floorHeight) + "," + num(t.ceilHeight) + shape(t) + "]");
            }
            rows.append('"');
            heights.append(']');
        }
        return "{\"x0\":" + (cx - r) + ",\"y0\":" + (cy - r) + ",\"rows\":[" + rows + "],\"heights\":[" + heights + "]}";
    }

    /** A tile that isn't a plain box: its shape and the floor's corner offsets (NE, NW, SE, SW), as a third item. */
    private static String shape(Tile t) {
        boolean sloped = t.slopeNE != 0 || t.slopeNW != 0 || t.slopeSE != 0 || t.slopeSW != 0;
        if (t.tileSpaceType == Tile.TileSpaceType.EMPTY && !sloped) return "";
        return ",\"" + t.tileSpaceType + (sloped ? " " + num(t.slopeNE) + " " + num(t.slopeNW) + " " + num(t.slopeSE) + " " + num(t.slopeSW) : "") + "\"";
    }

    private static String entities(float radius, String only) {
        Level level = level();
        if (level == null) return "[]";
        Player player = player();
        float px = player != null ? player.x : 0f, py = player != null ? player.y : 0f;
        StringBuilder out = new StringBuilder("[");
        Array<?>[] lists = {level.entities, level.non_collidable_entities, level.static_entities};
        for (Array<?> list : lists) {
            if (list == null) continue;
            for (int i = 0; i < list.size; i++) {
                Entity e = (Entity) list.get(i);
                if (e == null || e == player) continue;
                float d = (float) Math.hypot(e.x - px, e.y - py);
                if (d > radius) continue;
                String kind = e.getClass().getSimpleName();
                if (only != null && !only.isEmpty() && !kind.toLowerCase(Locale.ROOT).contains(only.toLowerCase(Locale.ROOT))) continue;
                if (out.length() > 1) out.append(',');
                out.append("{\"class\":").append(quote(kind)).append(",\"id\":").append(quote(e.id))
                        .append(",\"name\":").append(quote(nameOf(e)))
                        .append(",\"x\":").append(num(e.x)).append(",\"y\":").append(num(e.y)).append(",\"z\":").append(num(e.z))
                        .append(",\"distance\":").append(num(d)).append(",\"active\":").append(e.isActive).append(",\"solid\":").append(e.isSolid);
                if (e instanceof Monster) {
                    Monster m = (Monster) e;
                    out.append(",\"hp\":").append(m.hp).append(",\"onDeath\":").append(quote(field(e, "triggersOnDeath")))
                            .append(",\"alerted\":").append(m.alerted).append(",\"fleeing\":").append(m.fleeing)
                            .append(",\"moving\":").append(num((float) Math.hypot(m.xa, m.ya)))
                            .append(",\"target\":[").append(num(m.targetx)).append(',').append(num(m.targety)).append(']');
                    // The game's count of steps from the player at the place the monster stands (32767: none), which
                    // an awake monster walks down. The mod's code carries it on past the game's sixteen.
                    com.interrupt.dungeoneer.entities.PathNode node = Game.pathfinding == null ? null : Game.pathfinding.GetNodeAt(m.x, m.y, m.z);
                    out.append(",\"steps\":").append(node == null ? "null" : String.valueOf(node.playerSmell));
                }
                // Triggers, and anything else that fires ids (buttons, doors), by their fields.
                String fires = field(e, "triggersId");
                if (fires != null) out.append(",\"triggers\":").append(quote(fires));
                if (e instanceof com.interrupt.dungeoneer.entities.triggers.Trigger) {
                    com.interrupt.dungeoneer.entities.triggers.Trigger t = (com.interrupt.dungeoneer.entities.triggers.Trigger) e;
                    out.append(",\"value\":").append(quote(t.triggerValue)).append(",\"status\":").append(quote(field(t, "triggerStatus")));
                }
                if (e instanceof com.interrupt.dungeoneer.entities.Door) out.append(",\"door\":").append(quote(String.valueOf(((com.interrupt.dungeoneer.entities.Door) e).doorState)));
                if (e.drawable instanceof DrawableSprite) {
                    DrawableSprite s = (DrawableSprite) e.drawable;
                    out.append(",\"tex\":").append(s.tex).append(",\"sheet\":").append(quote(s.atlas != null ? s.atlas.name : e.spriteAtlas));
                } else if (e.drawable instanceof DrawableMesh) {
                    out.append(",\"mesh\":").append(quote(((DrawableMesh) e.drawable).meshFile));
                }
                out.append('}');
            }
        }
        return out.append(']').toString();
    }

    private static String nameOf(Entity e) {
        try {
            Field f = findField(e.getClass(), "name");
            Object v = f == null ? null : f.get(e);
            return v == null ? null : String.valueOf(v);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String field(Object o, String name) {
        try {
            Field f = findField(o.getClass(), name);
            Object v = f == null ? null : f.get(o);
            return v == null ? null : String.valueOf(v);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Field findField(Class<?> c, String name) {
        for (; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException further) {
                // up
            }
        }
        return null;
    }

    /** The warps in this level (in the map selector: one a map), with where they go. */
    private static String maps() {
        Level level = level();
        if (level == null) return "{\"error\":\"no level\"}";
        StringBuilder out = new StringBuilder("[");
        for (TriggeredWarp w : warps(level)) {
            if (out.length() > 1) out.append(',');
            out.append("{\"level\":").append(quote(w.levelToLoad)).append(",\"name\":").append(quote(w.levelName))
                    .append(",\"id\":").append(quote(w.id)).append(",\"x\":").append(num(w.x)).append(",\"y\":").append(num(w.y)).append('}');
        }
        return out.append(']').toString();
    }

    private static Array<TriggeredWarp> warps(Level level) {
        Array<TriggeredWarp> found = new Array<TriggeredWarp>();
        Array<?>[] lists = {level.entities, level.non_collidable_entities, level.static_entities};
        for (Array<?> list : lists) {
            if (list == null) continue;
            for (int i = 0; i < list.size; i++) if (list.get(i) instanceof TriggeredWarp) found.add((TriggeredWarp) list.get(i));
        }
        return found;
    }

    private static String warp(String which) {
        Level level = level();
        if (level == null || !playing()) return "{\"error\":\"not in a game\"}";
        if (which == null || which.isEmpty()) return "{\"error\":\"warp needs level=\"}";
        String want = which.toLowerCase(Locale.ROOT);
        for (TriggeredWarp w : warps(level)) {
            String file = w.levelToLoad == null ? "" : w.levelToLoad.toLowerCase(Locale.ROOT);
            String name = w.levelName == null ? "" : w.levelName.toLowerCase(Locale.ROOT);
            if (file.contains(want) || name.contains(want)) {
                Game.instance.warpToLevel(w.travelPath, w);
                return "{\"warping\":" + quote(w.levelToLoad) + ",\"name\":" + quote(w.levelName) + "}";
            }
        }
        // Not from here: straight to the level file, if one of that name is in the mods.
        String file = which.startsWith("levels/") ? which : "levels/" + which;
        if (!file.endsWith(".bin")) file += ".bin";
        if (Game.findInternalFileInMods(file).exists()) {
            TriggeredWarp w = new TriggeredWarp();
            w.levelToLoad = file;
            w.levelName = which.toUpperCase(Locale.ROOT);
            // A path of its own, as the hub's warps have: with none the game takes it for the way back to level 0.
            w.travelPath = java.util.UUID.randomUUID().toString();
            Game.instance.warpToLevel(w.travelPath, w);
            return "{\"warping\":" + quote(file) + ",\"direct\":true}";
        }
        return "{\"error\":" + quote("no warp here goes to " + which + ", and there is no " + file + "; /maps lists the warps") + "}";
    }

    /** The /spot job: read the save, warp if needed, wait for the level, then stand where the player stood. */
    private static boolean spot(Job j) throws Exception {
        Map<String, String> a = j.ask;
        if (!a.containsKey("_stage")) {
            if (!playing()) return j.fail("not in a game: /newgame first");
            String path = a.get("save");
            if (path == null || !new File(path).isFile()) return j.fail("save= must name a player.dat");
            com.badlogic.gdx.utils.JsonValue saved = new com.badlogic.gdx.utils.JsonReader().parse(new FileHandle(new File(path)));
            String name = saved.getString("levelName", null);
            a.put("x", String.valueOf(saved.getFloat("x")));
            a.put("y", String.valueOf(saved.getFloat("y")));
            a.put("rot", String.valueOf(saved.getFloat("rot", 0f)));
            a.put("yrot", String.valueOf(saved.getFloat("yrot", 0f)));
            a.put("_name", name == null ? "" : name);
            Level here = level();
            boolean same = here != null && name != null && name.equalsIgnoreCase(here.levelName);
            if (!same && name != null) {
                java.util.regex.Matcher mine = java.util.regex.Pattern.compile("(?i)my map (\\d+)").matcher(name);
                String target = mine.matches()
                        ? String.format(Locale.ROOT, "mymaps-%02d-%s", Integer.parseInt(mine.group(1)), a.getOrDefault("skill", "medium"))
                        : name;
                String said = warp(target);
                if (said.contains("\"error\"")) return j.fail("can't go to " + name + ": " + said);
                a.put("_from", String.valueOf(System.identityHashCode(here)));
                a.put("_stage", "warping");
                a.put("_at", String.valueOf(j.frame));
                return false;
            }
            a.put("_stage", "placing");
            a.put("_at", String.valueOf(j.frame));
            return false;
        }
        if (a.get("_stage").equals("warping")) {
            Level now = level();
            boolean moved = now != null && !String.valueOf(System.identityHashCode(now)).equals(a.get("_from"));
            if (!(moved && playing())) return j.frame > 1800 && j.fail("the level didn't load");
            a.put("_stage", "settling");
            a.put("_at", String.valueOf(j.frame));
            return false;
        }
        if (a.get("_stage").equals("settling")) {
            if (j.frame - Integer.parseInt(a.get("_at")) < 30) return false;
            a.put("_stage", "placing");
            a.put("_at", String.valueOf(j.frame));
            return false;
        }
        place(j);
        if (j.frame - Integer.parseInt(a.get("_at")) < 6) return false;
        return j.json("{\"spot\":" + quote(a.get("_name")) + ",\"status\":" + status() + "}");
    }

    private static String newGame(int slot) {
        if (playing()) return "{\"error\":\"a game is being played: quit to the title first (or /quit and start again)\"}";
        if (slot < 0 || slot > 2) return "{\"error\":\"slot is 0, 1 or 2\"}";
        // Only ever this dev copy's own folder: the working folder tools\devgame.ps1 made.
        if (!new File("devgame-folder.txt").isFile()) return "{\"error\":\"not running in the dev game's own folder\"}";
        new FileHandle(new File("save/" + slot)).deleteDirectory();
        new File("save/game_" + slot + ".dat").delete();
        // From the game-over screen the game screen still thinks the dead game is running, and would bring it
        // back on meshes the loading screen has just freed. Clicking through game over clears this; do the same.
        GameApplication.instance.mainScreen.didStart = false;
        GameApplication.SetScreen(new LoadingScreen("NEW GAME", slot));
        return "{\"starting\":" + slot + "}";
    }

    private static String kill(String which, float radius) {
        Level level = Game.GetLevel();
        Player player = player();
        if (level == null || player == null) return "{\"error\":\"no level\"}";
        if (which == null || which.isEmpty()) return "{\"error\":\"kill needs name= (part of a monster's name, or all)\"}";
        String want = which.toLowerCase(Locale.ROOT);
        Array<Monster> chosen = new Array<Monster>();
        for (int i = 0; i < level.entities.size; i++) {
            Entity e = level.entities.get(i);
            if (!(e instanceof Monster) || !e.isActive) continue;
            String name = String.valueOf(((Monster) e).name).toLowerCase(Locale.ROOT);
            if (!want.equals("all") && !name.contains(want)) continue;
            if (Math.hypot(e.x - player.x, e.y - player.y) > radius) continue;
            chosen.add((Monster) e);
        }
        StringBuilder names = new StringBuilder();
        for (Monster m : chosen) {
            m.hp = 0;
            m.die(level);
            if (names.length() > 0) names.append(',');
            names.append(quote(m.name));
        }
        return "{\"killed\":" + chosen.size + ",\"names\":[" + names + "]}";
    }

    static String num(float v) {
        return Float.isNaN(v) ? "null" : String.format(Locale.ROOT, "%.3f", v);
    }

    /**
     * What each random source hands out, as the game calls ItemManager: monster and chest drops (GetLevelLoot,
     * which GetMonsterLoot falls back to after gold and the rare unique), a generated level's stair and secret
     * rolls, each ItemSpawner type, and the shop slots. Uniques are listed, not rolled, since rolling one marks
     * it as handed out.
     */
    private static String loot(int n) {
        com.interrupt.managers.ItemManager items = Game.instance == null ? null : Game.instance.itemManager;
        if (items == null || player() == null) return "{\"error\":\"start a game first\"}";
        int level = Math.max(1, player().level);
        StringBuilder out = new StringBuilder("{\"itemDataFiles\":[");
        String[] files = Game.gameData == null ? new String[0] : Game.gameData.itemDataFiles;
        for (int i = 0; i < files.length; i++) out.append(i == 0 ? "" : ",").append(quote(files[i]));
        out.append("],\"playerLevel\":").append(level).append(",\"inventory\":[");
        boolean first = true;
        for (com.interrupt.dungeoneer.entities.Item i : player().inventory) {
            if (i == null) continue;
            out.append(first ? "" : ",").append(quote(i.name + " (" + i.getClass().getSimpleName() + ")"));
            first = false;
        }
        out.append("],\"unspawnedUniques\":[");
        first = true;
        for (com.interrupt.dungeoneer.entities.Item i : items.GetAllUnspawnedUniques(Game.instance.progression)) {
            out.append(first ? "" : ",").append(quote(i.name + " (" + i.getClass().getSimpleName() + ")"));
            first = false;
        }
        out.append("]");
        java.util.LinkedHashMap<String, java.util.function.IntFunction<com.interrupt.dungeoneer.entities.Item>> sources = new java.util.LinkedHashMap<>();
        for (int l : new int[] {1, 4, 8}) {
            final int at = l;
            sources.put("drops at level " + l + " (GetLevelLoot)", k -> items.GetLevelLoot(at));
        }
        sources.put("melee (GetRandomWeapon)", k -> items.GetRandomWeapon(level));
        sources.put("ranged (GetRandomRangedWeapon)", k -> items.GetRandomRangedWeapon(level));
        sources.put("ranged at level 7, as shops roll", k -> items.GetRandomRangedWeapon(7));
        sources.put("wands (GetRandomWand)", k -> items.GetRandomWand());
        sources.put("armor (GetRandomArmor)", k -> items.GetRandomArmor(level));
        sources.put("potions", k -> items.GetRandomPotion());
        sources.put("scrolls", k -> items.GetRandomScroll());
        sources.put("food", k -> items.GetRandomFood());
        sources.put("junk", k -> items.GetRandomJunk());
        for (Map.Entry<String, java.util.function.IntFunction<com.interrupt.dungeoneer.entities.Item>> s : sources.entrySet()) {
            java.util.TreeMap<String, Integer> counts = new java.util.TreeMap<>();
            for (int k = 0; k < n; k++) {
                com.interrupt.dungeoneer.entities.Item i = s.getValue().apply(k);
                String name = i == null ? "(nothing)" : i.name + " (" + i.getClass().getSimpleName() + ")";
                counts.merge(name, 1, Integer::sum);
            }
            out.append(",").append(quote(s.getKey())).append(":{");
            first = true;
            for (Map.Entry<String, Integer> c : counts.entrySet()) {
                out.append(first ? "" : ",").append(quote(c.getKey())).append(":").append(c.getValue());
                first = false;
            }
            out.append("}");
        }
        return out.append("}").toString();
    }

    static String quote(String s) {
        if (s == null) return "null";
        StringBuilder out = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        return out.append('"').toString();
    }
}
