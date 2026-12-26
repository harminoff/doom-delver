package doomdelver.wad2delver;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.utils.JsonUtil;

import java.io.File;

/**
 * Parses a mod's data/dungeons.dat the way the game does and loads every level file it names, then checks
 * everything the levels and data refer to against the game's data as it would be built for this mod.
 *
 * usage: ModCheck [MOD_DIR] [--workshop DIR]
 * The Workshop folder (default: next to the game, steamapps/workshop/content/249630) is where the mods in
 * {@link RequiredMods} are looked for.
 */
public final class ModCheck {
    /** Data files the game merges across mods; any other file in two mods is replaced by the later one. */
    private static final java.util.Set<String> MERGED = new java.util.HashSet<>(java.util.Arrays.asList(
            "data/entities.dat", "data/items.dat", "data/doomdelver-items.dat", "data/monsters.dat", "data/spritesheets.dat", "data/tiles.dat",
            "data/shaders.dat", "data/animations.dat", "data/strings.dat", "data/game.dat", "data/hud.dat",
            "data/walltextures.dat", "modInfo.json", "modPreview.png", "modPreview.jpg", "README.md"));

    public static void main(String[] args) {
        Offline.init();
        File mod = new File("mod/DoomDelver");
        File gameDir = gameDir();
        File workshop = new File(gameDir.getParentFile().getParentFile(), "workshop/content/249630");
        java.util.List<File> extras = new java.util.ArrayList<>(); // other local mods, e.g. a player's My Maps
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--workshop")) workshop = new File(args[++i]);
            else if (args[i].equals("--with")) extras.add(new File(args[++i]));
            else mod = new File(args[i]);
        }
        File dungeons = new File(mod, "data/dungeons.dat");
        @SuppressWarnings("unchecked")
        Array<Level> levels = JsonUtil.fromJson(Array.class, new FileHandle(dungeons));
        if (levels == null) {
            System.out.println("could not parse " + dungeons);
            System.exit(1);
        }
        int failures = 0;

        // Required Workshop mods: installed, and not replacing any of our files (Workshop mods load after ours).
        java.util.List<File> required = new java.util.ArrayList<>();
        for (RequiredMods.Mod r : RequiredMods.ALL) {
            File dir = new File(workshop, r.workshopId);
            if (!dir.isDirectory()) {
                System.out.println("required mod not installed: " + r.title + " (Workshop " + r.workshopId + ", for " + r.usedFor + ")");
                failures++;
                continue;
            }
            required.add(dir);
            java.util.List<String> clashes = overrides(mod, dir);
            Boolean on = enabledInGame(gameDir, dir);
            System.out.println("required mod: " + r.title + " (" + r.workshopId + ")"
                    + (Boolean.FALSE.equals(on) ? " - TURNED OFF in Manage Mods; turn it on to play" : "")
                    + (clashes.isEmpty() ? "" : ", REPLACES OUR FILES " + clashes));
            failures += clashes.size();
        }
        warnAboutEnabledMods(gameDir, workshop, mod);
        failures += checkImporter(mod);
        failures += checkCodeHalf(mod);
        failures += checkTools(mod);

        java.util.List<File> others = new java.util.ArrayList<>(extras); // game order: local mods, then Workshop
        others.addAll(required);
        GameDataSet gameData = GameDataSet.load(mod, others);
        java.util.Map<String, String> hubWarps = new java.util.HashMap<>(); // hub warp id -> level file
        java.util.Set<String> hubIds = new java.util.HashSet<>();
        failures += gameData.checkModEntities(mod);
        failures += gameData.checkPlayerKit(mod);
        failures += gameData.checkItemPool(mod);
        failures += gameData.checkTextureData(mod);
        for (int i = 0; i < levels.size; i++) {
            Level l = levels.get(i);
            String where = l.generated ? "(generated)" : l.levelFileName;
            System.out.printf("%d: %s, theme %s, %s%n", i, l.levelName, l.theme, where);
            if (l.generated) continue;
            File f = new File(mod, l.levelFileName);
            if (!f.exists()) {
                System.out.println("   missing: " + f);
                failures++;
                continue;
            }
            int errorsBefore = Offline.errors;
            Level loaded = LevelDump.load(f);
            System.out.printf("   loaded %d x %d, %d entities, %d markers%n",
                    loaded.width, loaded.height, loaded.entities.size, loaded.editorMarkers.size);
            if (Offline.errors > errorsBefore) {
                System.out.println("   the game's loader reported errors; entities after the failing one would be lost in game");
                failures++;
            }
            int warps = 0, exits = 0;
            java.util.Set<String> ids = new java.util.HashSet<>();
            for (com.interrupt.dungeoneer.entities.Entity e : loaded.entities) if (e.id != null) ids.add(e.id);
            failures += checkDialogues(mod, loaded, ids);
            boolean isHub = l.levelFileName.equalsIgnoreCase(HubBuilder.HUB_FILE);
            if (isHub) hubIds.addAll(ids);
            int teleportAreas = 0, elevators = 0;
            for (com.interrupt.dungeoneer.entities.Entity e : loaded.entities) {
                if (e instanceof com.interrupt.dungeoneer.entities.areas.TeleportArea) {
                    teleportAreas++;
                    String target = ((com.interrupt.dungeoneer.entities.areas.TeleportArea) e).toWarpMarkerId;
                    if (target == null || !ids.contains(target)) {
                        System.out.println("   teleporter points at a missing marker: " + target);
                        failures++;
                    }
                }
                if (e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredElevator) elevators++;
                // Use-triggers must be solid: the crosshair pick only searches solid entities. Warps with an id
                // are fired by another trigger (the map menu) and are meant to be out of the player's reach.
                if (e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredWarp
                        && ((com.interrupt.dungeoneer.entities.triggers.Trigger) e).triggerType == com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.USE
                        && !e.isSolid && (e.id == null || e.id.isEmpty())) {
                    System.out.println("   a Use-portal is not solid, so the player can't select it: " + ((com.interrupt.dungeoneer.entities.triggers.TriggeredWarp) e).levelName);
                    failures++;
                }
                if (e instanceof com.interrupt.dungeoneer.entities.triggers.Trigger
                        && !(e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredElevator)) {
                    String target = ((com.interrupt.dungeoneer.entities.triggers.Trigger) e).triggersId;
                    // The game splits a list on commas (Level.getEntitiesById): each part must exist.
                    String missing = null;
                    if (target != null && !target.isEmpty() && !ids.contains(target)) {
                        for (String part : target.split(",")) if (!part.isEmpty() && !ids.contains(part)) missing = missing == null ? part : missing + ", " + part;
                    }
                    if (missing != null) {
                        System.out.println("   trigger fires a missing id: " + missing + (missing.equals(target) ? "" : " (in " + target + ")"));
                        failures++;
                    }
                }
            }
            failures += gameData.checkSpawns(loaded);
            failures += gameData.checkTextures(loaded);
            if (teleportAreas > 0 || elevators > 0) {
                System.out.printf("   %d teleporter tile(s) (all markers exist unless listed), %d lift tile(s)%n", teleportAreas, elevators);
            }
            int slots = 0, filledSlots = 0;
            for (com.interrupt.dungeoneer.entities.Entity e : loaded.entities) {
                if (!(e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredWarp)) continue;
                com.interrupt.dungeoneer.entities.triggers.TriggeredWarp warp = (com.interrupt.dungeoneer.entities.triggers.TriggeredWarp) e;
                if (warp.isExit) { exits++; continue; }
                if (isHub && warp.id != null) hubWarps.put(warp.id, warp.levelToLoad);
                boolean slot = isHub && warp.id != null && warp.id.startsWith("mymap-");
                boolean found = warp.levelToLoad != null && new File(mod, warp.levelToLoad).exists();
                for (File x : extras) found |= warp.levelToLoad != null && new File(x, warp.levelToLoad).exists();
                if (slot) {
                    // My Maps slots: filled by a player's My Maps mod, empty otherwise.
                    slots++;
                    if (found) filledSlots++;
                    continue;
                }
                warps++;
                if (!found) {
                    System.out.println("   warp '" + warp.levelName + "' points at a missing level: " + warp.levelToLoad);
                    failures++;
                }
            }
            if (slots > 0) System.out.printf("   %d My Maps slot(s), %d filled by the mods checked here%n", slots, filledSlots);
            if (warps > 0 || exits > 0) System.out.printf("   %d warp(s) to other levels (all targets exist unless listed), %d return portal(s)%n", warps, exits);
        }
        for (File x : extras) failures += checkMyMaps(x, hubIds, hubWarps, gameData);
        File gameDat = new File(mod, "data/game.dat");
        if (gameDat.exists()) {
            com.interrupt.dungeoneer.game.GameData data =
                    JsonUtil.fromJson(com.interrupt.dungeoneer.game.GameData.class, new FileHandle(gameDat));
            if (data == null) {
                System.out.println("could not parse " + gameDat);
                failures++;
            } else {
                // GameData.merge copies these two fields from every mod, even when they are empty.
                System.out.println("game.dat: tutorialLevel " + (data.tutorialLevel == null ? "none (tutorial skipped)" : data.tutorialLevel.levelFileName)
                        + ", endingLevel " + (data.endingLevel == null ? "none" : data.endingLevel.levelFileName));
            }
        }
        if (failures > 0) System.exit(1);
    }

    /**
     * Plays every dialogue story in the level (menus) with the Ink runtime bundled in delver.jar, binding
     * {@code fireTrigger} as DialogueOverlay does, and follows every choice. Each trigger a story can fire,
     * and the trigger fired when the window closes, must exist in the level.
     */
    static int checkDialogues(File mod, Level level, java.util.Set<String> ids) {
        int failures = 0;
        java.util.Set<String> storiesDone = new java.util.HashSet<>();
        for (com.interrupt.dungeoneer.entities.Entity e : level.entities) {
            if (!(e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredDialogue)) continue;
            com.interrupt.dungeoneer.entities.triggers.TriggeredDialogue d = (com.interrupt.dungeoneer.entities.triggers.TriggeredDialogue) e;
            if (d.triggerIdAfter != null && !d.triggerIdAfter.isEmpty() && !ids.contains(d.triggerIdAfter)) {
                System.out.println("   dialogue fires a missing id when it closes: " + d.triggerIdAfter);
                failures++;
            }
            if (!storiesDone.add(d.messageFile)) continue;
            File f = new File(mod, "data/" + d.messageFile);
            if (!f.exists()) {
                System.out.println("   dialogue story missing: " + f);
                failures++;
                continue;
            }
            try {
                String json = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
                java.util.Set<String> fired = new java.util.TreeSet<>();
                int[] counts = new int[2]; // pages, choices
                explore(json, null, fired, new java.util.HashSet<>(), counts, 0);
                for (String id : fired) {
                    if (!ids.contains(id)) {
                        System.out.println("   menu " + d.messageFile + " fires a missing id: " + id);
                        failures++;
                    }
                }
                System.out.printf("   menu data/%s: %d page(s), %d choice(s), fires %d trigger(s) (all exist unless listed)%n",
                        d.messageFile, counts[0], counts[1], fired.size());
            } catch (Exception ex) {
                System.out.println("   dialogue story " + d.messageFile + " failed in the game's Ink runtime: " + ex);
                failures++;
            }
        }
        return failures;
    }

    private static void explore(String json, String state, java.util.Set<String> fired, java.util.Set<String> seenPages,
                                int[] counts, int depth) throws Exception {
        com.bladecoder.ink.runtime.Story s = story(json, fired);
        if (state != null) s.getState().loadJson(state);
        StringBuilder text = new StringBuilder();
        while (s.canContinue()) text.append(s.Continue());
        java.util.List<com.bladecoder.ink.runtime.Choice> choices = s.getCurrentChoices();
        if (choices.isEmpty() || depth > 50 || !seenPages.add(text.toString())) return;
        counts[0]++;
        String here = s.getState().toJson();
        for (int i = 0; i < choices.size(); i++) {
            counts[1]++;
            com.bladecoder.ink.runtime.Story t = story(json, fired);
            t.getState().loadJson(here);
            t.chooseChoiceIndex(i);
            explore(json, t.getState().toJson(), fired, seenPages, counts, depth + 1);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static com.bladecoder.ink.runtime.Story story(String json, java.util.Set<String> fired) throws Exception {
        com.bladecoder.ink.runtime.Story s = new com.bladecoder.ink.runtime.Story(json);
        s.bindExternalFunction("fireTrigger", new com.bladecoder.ink.runtime.Story.ExternalFunction() {
            @Override
            public Object call(Object[] args) {
                fired.add(String.valueOf(args[0]));
                return null;
            }
        });
        return s;
    }

    /**
     * A player's My Maps mod (see MyMaps). A slot holds either one level or one per Doom skill. For every slot
     * it has, it must define that slot's framed picture: a group with a painting whose texture is in the mod,
     * and a way in. For a single level that is a warp to it; for three skills it is a dialogue whose story is
     * in the mod, and the hub must have a warp for each skill. Every level must load with the game's loader,
     * have spawns that resolve, and send the player back to a marker the hub has. A frame for a slot with no
     * level is a way into nothing.
     *
     * Slots past the hub's have no spot on its wall: they need no picture and the hub has no warps or markers
     * for them. The map menu's code makes their warps, and takes the player on from an exit that leads to one
     * (java-src/doomdelver/menu/MapList). So their levels are checked, and where their exits lead: to a slot
     * that has a level.
     */
    static int checkMyMaps(File dir, java.util.Set<String> hubIds, java.util.Map<String, String> hubWarps, GameDataSet data) {
        int failures = 0, maps = 0, withSkills = 0, past = 0;
        System.out.println("My Maps mod " + dir + ":");
        int last = HubBuilder.MY_MAPS_SLOTS;
        String[] levels = new File(dir, "levels").list();
        java.util.regex.Pattern slotLevel = java.util.regex.Pattern.compile("mymaps-(\\d+)(-[a-z]+)?\\.bin");
        if (levels != null) {
            for (String name : levels) {
                java.util.regex.Matcher m = slotLevel.matcher(name);
                if (m.matches()) last = Math.max(last, Integer.parseInt(m.group(1)));
            }
        }
        // Where a level may send the player that the hub has no marker for: on to a slot past the hub's that has a
        // level (the code takes them on), and back to the picture such a slot would have (they stay where they left).
        java.util.Set<String> beyond = new java.util.HashSet<>();
        for (int n = HubBuilder.MY_MAPS_SLOTS + 1; n <= last; n++) {
            boolean any = new File(dir, HubBuilder.slotFile(n)).exists();
            if (any) beyond.add(HubBuilder.slotMarker(n));
            for (int k = 0; k < HubBuilder.SKILLS.length; k++) {
                if (!new File(dir, HubBuilder.slotFile(n, k)).exists()) continue;
                beyond.add(HubBuilder.slotMarker(n, k));
                any = true;
            }
            if (any) beyond.add(Gallery.frameMarker(HubBuilder.slotFile(n)));
        }
        for (int n = 1; n <= last; n++) {
            boolean hangs = MyMaps.hangs(n);
            java.util.List<String> files = new java.util.ArrayList<>();
            int skillFiles = 0;
            for (int k = 0; k < HubBuilder.SKILLS.length; k++) if (new File(dir, HubBuilder.slotFile(n, k)).exists()) skillFiles++;
            boolean skills = skillFiles > 0;
            if (skills) {
                // A slot imported before the roguelike level existed has the three skills and no more.
                boolean rogue = new File(dir, HubBuilder.slotFile(n, HubBuilder.ROGUELIKE)).exists();
                if (skillFiles < HubBuilder.SKILLS.length - (rogue ? 0 : 1)) {
                    System.out.println("   slot " + n + " has levels for only " + (skillFiles - (rogue ? 1 : 0)) + " of the three skills");
                    failures++;
                }
                for (int k = 0; k < HubBuilder.SKILLS.length; k++) {
                    if (new File(dir, HubBuilder.slotFile(n, k)).exists()) files.add(HubBuilder.slotFile(n, k));
                    else if (k == HubBuilder.ROGUELIKE) continue;
                    if (hangs && !HubBuilder.slotFile(n, k).equals(hubWarps.get(HubBuilder.slotTrigger(n, k)))) {
                        System.out.println("   the hub has no warp for slot " + n + " at " + HubBuilder.SKILLS[k]);
                        failures++;
                    }
                }
            } else if (new File(dir, HubBuilder.slotFile(n)).exists()) {
                files.add(HubBuilder.slotFile(n));
            }
            com.interrupt.dungeoneer.entities.Entity frame = data.entities.getEntityTemplate(HubBuilder.MY_MAPS_CATEGORY, Gallery.slotEntity(n));
            if (files.isEmpty()) {
                if (frame != null) {
                    System.out.println("   slot " + n + " has a picture but no level: walking into it would load nothing");
                    failures++;
                }
                continue;
            }
            maps++;
            if (skills) withSkills++;
            if (!hangs) past++;
            com.interrupt.dungeoneer.entities.triggers.TriggeredWarp enter = null;
            com.interrupt.dungeoneer.entities.triggers.TriggeredDialogue ask = null;
            com.interrupt.dungeoneer.entities.Model painting = null;
            if (frame instanceof com.interrupt.dungeoneer.entities.Group) {
                for (com.interrupt.dungeoneer.entities.Entity e : ((com.interrupt.dungeoneer.entities.Group) frame).entities) {
                    if (e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredWarp) enter = (com.interrupt.dungeoneer.entities.triggers.TriggeredWarp) e;
                    if (e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredDialogue) ask = (com.interrupt.dungeoneer.entities.triggers.TriggeredDialogue) e;
                    if (e instanceof com.interrupt.dungeoneer.entities.Model) painting = (com.interrupt.dungeoneer.entities.Model) e;
                }
            }
            if (!hangs) {
                // No spot on the wall, so no picture: the map menu is its way in.
            } else if (painting == null || (skills ? ask == null : enter == null)) {
                System.out.println("   slot " + n + " has a level but no framed picture with a way in, so it can't be entered");
                failures++;
            } else {
                if (painting.textureFile == null || !new File(dir, painting.textureFile).exists()) {
                    System.out.println("   slot " + n + "'s picture file is missing: " + painting.textureFile);
                    failures++;
                }
                if (!skills) {
                    if (!HubBuilder.slotFile(n).equals(enter.levelToLoad)) {
                        System.out.println("   slot " + n + "'s picture loads " + enter.levelToLoad + ", not " + HubBuilder.slotFile(n));
                        failures++;
                    }
                    if (enter.triggerType != com.interrupt.dungeoneer.entities.triggers.Trigger.TriggerType.PLAYER_TOUCHED) {
                        System.out.println("   slot " + n + "'s picture can't be walked into");
                        failures++;
                    }
                } else {
                    File story = new File(dir, "data/" + ask.messageFile);
                    java.util.Set<String> fired = new java.util.TreeSet<>();
                    try {
                        explore(new String(java.nio.file.Files.readAllBytes(story.toPath()), java.nio.charset.StandardCharsets.UTF_8),
                                null, fired, new java.util.HashSet<>(), new int[2], 0);
                    } catch (Exception ex) {
                        System.out.println("   slot " + n + "'s difficulty menu failed in the game's Ink runtime: " + ex);
                        failures++;
                    }
                    for (int k = 0; k < HubBuilder.SKILLS.length; k++) {
                        if (!new File(dir, HubBuilder.slotFile(n, k)).exists()) {
                            if (fired.contains(HubBuilder.slotTrigger(n, k))) {
                                System.out.println("   slot " + n + "'s difficulty menu offers " + HubBuilder.SKILLS[k] + ", which has no level");
                                failures++;
                            }
                            continue;
                        }
                        if (!fired.contains(HubBuilder.slotTrigger(n, k))) {
                            System.out.println("   slot " + n + "'s difficulty menu has no choice for " + HubBuilder.SKILLS[k]);
                            failures++;
                        }
                    }
                }
            }
            if (hangs && !skills && !HubBuilder.slotFile(n).equals(hubWarps.get(HubBuilder.slotTrigger(n)))) {
                System.out.println("   the hub has no warp for slot " + n);
                failures++;
            }
            for (String rel : files) {
                File level = new File(dir, rel);
                int errorsBefore = Offline.errors;
                Level loaded = LevelDump.load(level);
                if (Offline.errors > errorsBefore) {
                    System.out.println("   " + level.getName() + ": the game's loader reported errors");
                    failures++;
                }
                int returns = 0, lost = 0;
                for (com.interrupt.dungeoneer.entities.Entity e : loaded.entities) {
                    if (!(e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredWarp)) continue;
                    com.interrupt.dungeoneer.entities.triggers.TriggeredWarp w = (com.interrupt.dungeoneer.entities.triggers.TriggeredWarp) e;
                    if (!w.isExit) continue;
                    returns++;
                    if (w.toWarpMarkerId != null && !hubIds.contains(w.toWarpMarkerId) && !beyond.contains(w.toWarpMarkerId)) lost++;
                }
                System.out.printf("   %s: %d x %d, %d entities, %d way(s) back to the map selector%n",
                        level.getName(), loaded.width, loaded.height, loaded.entities.size, returns);
                if (lost > 0) {
                    System.out.println("   " + lost + " of them arrive at a marker the hub doesn't have");
                    failures++;
                }
                failures += data.checkSpawns(loaded);
                failures += data.checkTextures(loaded);
            }
        }
        System.out.println("   " + maps + " map(s), " + withSkills + " of them at all three skills, each with a framed picture unless listed"
                + (past > 0 ? "; " + past + " past the hub's " + HubBuilder.MY_MAPS_SLOTS + " places, for the map menu" : ""));
        return failures;
    }

    /**
     * The player importer (importer/DoomDelverImporter.jar) is committed with the mod: it must be there, and
     * built from the converter source as it is now (tools/build-importer.ps1 stamps the jar with a
     * fingerprint of that source). Skipped for mods that have no importer folder.
     */
    static int checkImporter(File mod) {
        File dir = new File(mod, "importer");
        if (!dir.isDirectory()) return 0;
        File jar = new File(dir, "DoomDelverImporter.jar");
        if (!jar.isFile()) {
            System.out.println("importer: DoomDelverImporter.jar is missing; build it with tools/build-importer.ps1");
            return 1;
        }
        File src = new File(mod, "../../tools/wad2delver/src");
        if (!src.isDirectory()) {
            System.out.println("importer: DoomDelverImporter.jar present (converter source not found here, so its age isn't checked)");
            return 0;
        }
        try {
            String built = ImporterStamp.inJar(jar), now = ImporterStamp.of(src);
            if (!now.equals(built)) {
                System.out.println("importer: DoomDelverImporter.jar was built from " + (built == null ? "unstamped" : "older")
                        + " converter source; rebuild it with tools/build-importer.ps1");
                return 1;
            }
            System.out.println("importer: DoomDelverImporter.jar matches the converter source");
            return 0;
        } catch (java.io.IOException ex) {
            System.out.println("importer: can't read " + jar + ": " + ex.getMessage());
            return 1;
        }
    }

    /**
     * The code half (java/, the status bar) is committed with the mod, built from java-src by
     * tools/build-java.ps1, which stamps it with a fingerprint of that source. It must have its main.txt and be
     * built from the source as it is now. Skipped where the mod has no java folder.
     */
    static int checkCodeHalf(File mod) {
        File dir = new File(mod, "java");
        if (!dir.isDirectory()) return 0;
        File main = new File(dir, "main.txt"), stamp = new File(dir, "source.sha256");
        if (!main.isFile() || !new File(dir, "doomdelver/statusbar/Main.class").isFile()) {
            System.out.println("code half: java/ has no main.txt or no status bar classes; build it with tools/build-java.ps1");
            return 1;
        }
        File src = new File(mod, "../../java-src");
        if (!src.isDirectory()) {
            System.out.println("code half: java/ present (java-src not found here, so its age isn't checked)");
            return 0;
        }
        try {
            String built = stamp.isFile() ? new String(java.nio.file.Files.readAllBytes(stamp.toPath()), java.nio.charset.StandardCharsets.US_ASCII).trim() : null;
            if (!ImporterStamp.of(src).equals(built)) {
                System.out.println("code half: java/ was built from " + (built == null ? "unstamped" : "older")
                        + " source than java-src; rebuild it with tools/build-java.ps1");
                return 1;
            }
            System.out.println("code half: java/ matches java-src");
            return 0;
        } catch (java.io.IOException ex) {
            System.out.println("code half: can't read " + dir + ": " + ex.getMessage());
            return 1;
        }
    }

    /** The windows tools/modtools.json puts under Mod Tools: each class it names must be in java/. */
    static int checkTools(File mod) {
        File list = new File(mod, "tools/modtools.json");
        if (!list.isFile()) return 0;
        int missing = 0, count = 0;
        try {
            for (com.badlogic.gdx.utils.JsonValue tool : new com.badlogic.gdx.utils.JsonReader().parse(new FileHandle(list)).get("tools")) {
                count++;
                String window = tool.getString("window");
                if (new File(mod, "java/" + window.replace('.', '/') + ".class").isFile()) continue;
                System.out.println("tools: " + window + ", named in tools/modtools.json, is not in java/");
                missing++;
            }
        } catch (RuntimeException ex) {
            System.out.println("tools: can't read " + list + ": " + ex.getMessage());
            return 1;
        }
        if (missing == 0) System.out.println("tools: the " + count + " windows of tools/modtools.json are in java/");
        return missing;
    }

    /** The game folder: where delver.jar (on our classpath) lives. */
    private static File gameDir() {
        try {
            return new File(com.interrupt.dungeoneer.game.Game.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParentFile();
        } catch (java.net.URISyntaxException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Whether the game's mod list (save/modslist.dat) has this mod switched on; null if it isn't listed. */
    private static Boolean enabledInGame(File gameDir, File modDir) {
        File list = new File(gameDir, "save/modslist.dat");
        if (!list.exists()) return null;
        com.badlogic.gdx.utils.JsonValue enabled = new com.badlogic.gdx.utils.JsonReader().parse(new FileHandle(list)).get("modsEnabled");
        if (enabled == null) return null;
        for (com.badlogic.gdx.utils.JsonValue e : enabled) {
            if (new File(e.name).getAbsolutePath().equalsIgnoreCase(modDir.getAbsolutePath())) return e.asBoolean();
        }
        return null;
    }

    /** Files of ours that {@code other} would replace because it loads later (non-merged files at the same path). */
    private static java.util.List<String> overrides(File mod, File other) {
        java.util.List<String> clashes = new java.util.ArrayList<>();
        java.nio.file.Path base = other.toPath();
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(base)) {
            files.filter(java.nio.file.Files::isRegularFile).forEach(p -> {
                String rel = base.relativize(p).toString().replace('\\', '/');
                if (!MERGED.contains(rel) && new File(mod, rel).isFile()) clashes.add(rel);
            });
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
        return clashes;
    }

    /**
     * Other Workshop mods enabled in the game's mod list that would replace our level list, starting kit or
     * levels (they load after ours). These are warnings: the player chooses which mods to run.
     */
    private static void warnAboutEnabledMods(File gameDir, File workshop, File mod) {
        File list = new File(gameDir, "save/modslist.dat");
        if (!list.exists()) return;
        java.util.Set<String> requiredIds = new java.util.HashSet<>();
        for (RequiredMods.Mod r : RequiredMods.ALL) requiredIds.add(r.workshopId);
        com.badlogic.gdx.utils.JsonValue enabled = new com.badlogic.gdx.utils.JsonReader().parse(new FileHandle(list)).get("modsEnabled");
        if (enabled == null) return;
        for (com.badlogic.gdx.utils.JsonValue e : enabled) {
            if (!e.asBoolean()) continue;
            File dir = new File(e.name);
            if (!dir.getParentFile().equals(workshop.getAbsoluteFile()) && !dir.getParentFile().getAbsolutePath().equalsIgnoreCase(workshop.getAbsolutePath())) continue;
            if (requiredIds.contains(dir.getName()) || !dir.isDirectory()) continue;
            java.util.List<String> clashes = overrides(mod, dir);
            if (new File(dir, "data/game.dat").isFile()) clashes.add("data/game.dat (may turn the tutorial back on)");
            if (!clashes.isEmpty()) System.out.println("warning: enabled mod " + dir.getName() + " replaces " + clashes);
        }
    }

    /**
     * The game's entity, monster and item data as the game builds it for this mod: the base files from
     * delver.jar, then the mod's files, then the required Workshop mods' (the game's load order), read with
     * the game's own JSON loader and merge code.
     */
    static final class GameDataSet {
        com.interrupt.managers.EntityManager entities;
        com.interrupt.managers.MonsterManager monsters;
        com.interrupt.managers.ItemManager items;
        /** Wall, floor and ceiling texture atlases: the base game's, then each mod's, as the game merges them. */
        WallAtlases wallAtlases;
        java.util.List<File> mods = new java.util.ArrayList<>();
        /** The item data files the game loads, from game.dat. */
        String[] itemDataFiles;

        /** As ModManager.loadItemManager: the first file read is the base, each later one merged into it. */
        private static com.interrupt.managers.ItemManager merge(com.interrupt.managers.ItemManager into, com.interrupt.managers.ItemManager next) {
            if (into == null) return next;
            if (next != null) into.merge(next);
            return into;
        }

        static GameDataSet load(File mod, java.util.List<File> required) {
            GameDataSet d = new GameDataSet();
            Offline.loadNatives();
            d.entities = read(com.interrupt.managers.EntityManager.class, mod, "data/entities.dat");
            d.monsters = read(com.interrupt.managers.MonsterManager.class, mod, "data/monsters.dat");
            d.mods.add(mod);
            d.mods.addAll(required);
            // The item files are the ones game.dat names (GameData.itemDataFiles, merged across mods); our
            // game.dat names doomdelver-items.dat, so Delver's items.dat and other mods' are not loaded at all.
            com.interrupt.dungeoneer.game.GameData gameData = new com.interrupt.dungeoneer.game.GameData();
            for (File m : d.mods) {
                com.interrupt.dungeoneer.game.GameData modData = readMod(com.interrupt.dungeoneer.game.GameData.class, m, "data/game.dat");
                if (modData != null) gameData.merge(modData);
            }
            d.itemDataFiles = gameData.itemDataFiles;
            for (File m : d.mods) {
                com.interrupt.managers.EntityManager modEntities = readMod(com.interrupt.managers.EntityManager.class, m, "data/entities.dat");
                if (modEntities != null) d.entities.merge(modEntities);
                com.interrupt.managers.MonsterManager modMonsters = readMod(com.interrupt.managers.MonsterManager.class, m, "data/monsters.dat");
                if (modMonsters != null) d.monsters.merge(modMonsters);
            }
            for (String file : d.itemDataFiles) { // each file in the base game, then in each mod
                if (ModCheck.class.getClassLoader().getResource("data/" + file) != null) {
                    d.items = merge(d.items, read(com.interrupt.managers.ItemManager.class, mod, "data/" + file));
                }
                for (File m : d.mods) d.items = merge(d.items, readMod(com.interrupt.managers.ItemManager.class, m, "data/" + file));
            }
            if (d.items == null) throw new IllegalStateException("no item data: none of " + String.join(", ", d.itemDataFiles) + " was found");
            d.wallAtlases = WallAtlases.load(d.mods);
            return d;
        }

        /**
         * The mod's texture atlases load, and its tiles.dat only adds tile data for atlases of its own: the game
         * replaces a whole atlas's tile data with a mod's, so naming one of Delver's atlases there would wipe
         * Delver's water and lava for it.
         */
        int checkTextureData(File mod) {
            int failures = 0;
            for (String p : wallAtlases.problems) {
                System.out.println("textures: " + p);
                failures++;
            }
            WallAtlases base = WallAtlases.load(java.util.Collections.<File>emptyList());
            File tiles = new File(mod, "data/tiles.dat");
            if (tiles.isFile()) {
                com.badlogic.gdx.utils.JsonValue data = new com.badlogic.gdx.utils.JsonReader().parse(new FileHandle(tiles)).get("tileData");
                for (com.badlogic.gdx.utils.JsonValue atlas = data == null ? null : data.child; atlas != null; atlas = atlas.next) {
                    if (base.byName.containsKey(atlas.name)) {
                        System.out.println("tiles.dat: '" + atlas.name + "' is one of Delver's atlases; this would replace all of its tile data");
                        failures++;
                    } else if (!wallAtlases.byName.containsKey(atlas.name)) {
                        System.out.println("tiles.dat: tile data for an atlas no walltextures.dat defines: " + atlas.name);
                        failures++;
                    } else {
                        for (com.badlogic.gdx.utils.JsonValue t = atlas.child; t != null; t = t.next) {
                            int index = Integer.parseInt(t.name);
                            WallAtlases.Atlas a = wallAtlases.get(atlas.name);
                            for (String key : new String[] {"flowTex", "edgeTex", "flowEdgeTex"}) {
                                if (t.has(key) && t.getInt(key) >= a.count) {
                                    System.out.println("tiles.dat: " + atlas.name + " " + index + " " + key + " " + t.getInt(key) + " is outside the atlas");
                                    failures++;
                                }
                            }
                            if (index >= a.count) {
                                System.out.println("tiles.dat: " + atlas.name + " " + index + " is outside the atlas");
                                failures++;
                            }
                        }
                    }
                }
            }
            StringBuilder names = new StringBuilder();
            for (WallAtlases.Atlas a : wallAtlases.byName.values()) {
                if (!a.source.equals("base game")) names.append(names.length() == 0 ? "" : ", ").append(a.name).append(" (").append(a.source).append(", ").append(a.count).append(" textures)");
            }
            if (names.length() > 0) System.out.println("texture atlases from mods: " + names);
            return failures;
        }

        /** Every floor, ceiling and wall texture a level's tiles use exists; sky ceilings come with a sky. */
        int checkTextures(Level level) {
            int bad = 0, used = 0, sky = 0;
            java.util.Set<String> missing = new java.util.TreeSet<>();
            for (com.interrupt.dungeoneer.tiles.Tile t : level.tiles) {
                if (t == null) continue;
                java.util.List<Object[]> refs = new java.util.ArrayList<>();
                if (!t.renderSolid) {
                    refs.add(new Object[] {t.floorTexAtlas, t.floorTex});
                    refs.add(new Object[] {t.ceilTexAtlas, t.ceilTex});
                    if (Textures.SKY.atlas.equals(t.ceilTexAtlas) && t.ceilTex == Textures.SKY.index) sky++;
                }
                for (com.interrupt.helpers.TileEdges dir : new com.interrupt.helpers.TileEdges[] {com.interrupt.helpers.TileEdges.North,
                        com.interrupt.helpers.TileEdges.South, com.interrupt.helpers.TileEdges.East, com.interrupt.helpers.TileEdges.West}) {
                    refs.add(new Object[] {t.getWallTexAtlas(dir), t.getWallTex(dir)});
                    refs.add(new Object[] {t.getWallBottomTexAtlas(dir), t.getWallBottomTex(dir)});
                }
                for (Object[] ref : refs) {
                    used++;
                    String atlas = (String) ref[0];
                    int index = ((Byte) ref[1]) & 0xFF;
                    if (wallAtlases.texture(atlas, index) == null) {
                        bad++;
                        missing.add((atlas == null ? "(default)" : atlas) + " " + index);
                    }
                }
            }
            if (bad > 0) System.out.println("   " + bad + " tile texture reference(s) to textures that don't exist: " + missing);
            else System.out.println("   textures: all " + used + " tile texture references exist" + (sky > 0 ? ", " + sky + " sky tile(s)" : ""));
            if (sky > 0 && level.skybox == null) {
                System.out.println("   sky ceilings but no sky mesh: the sky would be blank");
                bad++;
            }
            return bad;
        }

        private static <T> T read(Class<T> type, File mod, String path) {
            try (java.io.InputStream in = ModCheck.class.getClassLoader().getResourceAsStream(path)) {
                if (in == null) throw new IllegalStateException(path + " not found in delver.jar");
                java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[65536];
                for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
                T value = JsonUtil.fromJson(type, new String(buf.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
                if (value == null) throw new IllegalStateException("could not parse the base game's " + path);
                return value;
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        }

        private static <T> T readMod(Class<T> type, File mod, String path) {
            File f = new File(mod, path);
            if (!f.exists()) return null;
            int errorsBefore = Offline.errors;
            T value = JsonUtil.fromJson(type, new FileHandle(f));
            if (value == null || Offline.errors > errorsBefore) throw new IllegalStateException("could not parse " + f);
            return value;
        }

        /**
         * The mod's own guns and ammo (entities.dat category "Doom Delver") and monsters: each must load as the
         * expected class, and every sprite sheet they use must exist (base game or the mod's spritesheets.dat,
         * whose image files must be in the mod).
         */
        int checkModEntities(File mod) {
            int failures = 0;
            java.util.Set<String> atlases = new java.util.HashSet<>();
            com.badlogic.gdx.utils.JsonReader reader = new com.badlogic.gdx.utils.JsonReader();
            try (java.io.InputStream in = ModCheck.class.getClassLoader().getResourceAsStream("data/spritesheets.dat")) {
                for (com.badlogic.gdx.utils.JsonValue a : reader.parse(in)) atlases.add(a.getString("name"));
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
            for (File m : mods) {
                File sheets = new File(m, "data/spritesheets.dat");
                if (!sheets.exists()) continue;
                for (com.badlogic.gdx.utils.JsonValue a : reader.parse(new FileHandle(sheets))) {
                    atlases.add(a.getString("name"));
                    if (!new File(m, a.getString("filename")).exists()) {
                        System.out.println(sheets + ": image missing: " + a.getString("filename"));
                        failures++;
                    }
                }
            }
            this.atlases = atlases;
            java.util.Set<String> animations = new java.util.HashSet<>();
            try (java.io.InputStream in = ModCheck.class.getClassLoader().getResourceAsStream("data/animations.dat")) {
                for (com.badlogic.gdx.utils.JsonValue a : reader.parse(in).get("animations")) animations.add(a.name);
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
            for (File m : mods) {
                File f = new File(m, "data/animations.dat");
                if (f.exists()) for (com.badlogic.gdx.utils.JsonValue a : reader.parse(new FileHandle(f)).get("animations")) animations.add(a.name);
            }
            this.animations = animations;

            com.badlogic.gdx.utils.OrderedMap<String, com.interrupt.dungeoneer.entities.Entity> ours = entities.entities.get(Things.CATEGORY);
            int guns = 0, stacks = 0, bonuses = 0;
            if (ours != null) {
                for (com.badlogic.gdx.utils.ObjectMap.Entry<String, com.interrupt.dungeoneer.entities.Entity> e : ours.entries()) {
                    if (e.value instanceof com.interrupt.dungeoneer.entities.items.Gun) guns++;
                    else if (e.value instanceof com.interrupt.dungeoneer.entities.items.ItemStack) stacks++;
                    else if (e.value instanceof com.interrupt.dungeoneer.entities.items.Food) bonuses++; // the health and armour bonuses
                    else if (e.value instanceof com.interrupt.dungeoneer.entities.items.Scroll) {
                        // A power-up: a scroll that does nothing would be a power-up that does nothing.
                        if (((com.interrupt.dungeoneer.entities.items.Scroll) e.value).spell == null) {
                            System.out.println("entities.dat: " + e.key + " is a Scroll with no spell");
                            failures++;
                        }
                    }
                    else if (e.value instanceof com.interrupt.dungeoneer.entities.Breakable) {
                        // The exploding barrel: it must leave an explosion that hurts, or it is only a barrel.
                        com.interrupt.dungeoneer.entities.Breakable b = (com.interrupt.dungeoneer.entities.Breakable) e.value;
                        boolean explodes = false;
                        if (b.spawns != null) for (com.interrupt.dungeoneer.entities.Entity s : b.spawns) {
                            explodes |= s instanceof com.interrupt.dungeoneer.entities.Explosion && ((com.interrupt.dungeoneer.entities.Explosion) s).damage > 0;
                        }
                        if (!explodes) {
                            System.out.println("entities.dat: " + e.key + " is a Breakable that leaves no damaging Explosion");
                            failures++;
                        }
                    } else {
                        System.out.println("entities.dat: " + e.key + " is a " + e.value.getClass().getSimpleName() + ", expected a Gun, an ItemStack, a Food or a Scroll");
                        failures++;
                    }
                    failures += checkLooks("entities.dat " + Things.CATEGORY + "/" + e.key, e.value);
                }
            }
            com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.entities.Monster> ourMonsters = monsters.monsters.get(Things.MONSTER_THEME);
            if (ourMonsters != null) {
                for (com.interrupt.dungeoneer.entities.Monster m : ourMonsters) {
                    failures += checkAtlas(atlases, "monsters.dat " + Things.MONSTER_THEME + "/" + m.name, m.spriteAtlas);
                }
            }
            System.out.printf("mod data: %d gun(s) and %d ammo stack(s) in %s, %d monster(s) in %s%n", guns, stacks,
                    Things.CATEGORY, ourMonsters == null ? 0 : ourMonsters.size, Things.MONSTER_THEME);
            return failures;
        }

        private java.util.Set<String> atlases = new java.util.HashSet<>(), animations = new java.util.HashSet<>();

        private static int checkAtlas(java.util.Set<String> atlases, String what, String atlas) {
            if (atlas == null || atlases.contains(atlas)) return 0;
            System.out.println(what + ": unknown sprite sheet " + atlas);
            return 1;
        }

        /** Sprite sheet, and for weapons the hand animations, must exist in the base game or a loaded mod. */
        private int checkLooks(String what, com.interrupt.dungeoneer.entities.Entity e) {
            int failures = checkAtlas(atlases, what, e.spriteAtlas);
            if (e instanceof com.interrupt.dungeoneer.entities.items.Weapon) {
                com.interrupt.dungeoneer.entities.items.Weapon w = (com.interrupt.dungeoneer.entities.items.Weapon) e;
                for (String anim : new String[] {w.attackAnimation, w.attackStrongAnimation, w.chargeAnimation}) {
                    if (anim != null && !animations.contains(anim)) {
                        System.out.println(what + ": unknown animation " + anim);
                        failures++;
                    }
                }
            }
            return failures;
        }

        /** The mod's player.dat: every starting item must load and name things that exist. */
        int checkPlayerKit(File mod) {
            File f = new File(mod, "data/player.dat");
            if (!f.exists()) return 0;
            int errorsBefore = Offline.errors;
            com.interrupt.dungeoneer.entities.Player p =
                    JsonUtil.fromJson(com.interrupt.dungeoneer.entities.Player.class, new FileHandle(f));
            if (p == null || Offline.errors > errorsBefore) {
                System.out.println("player.dat: could not be read by the game's loader");
                return 1;
            }
            int failures = 0;
            StringBuilder kit = new StringBuilder();
            for (com.interrupt.dungeoneer.entities.Entity e : p.startingInventory) {
                String what;
                if (e instanceof com.interrupt.dungeoneer.entities.ItemSpawner) {
                    com.interrupt.dungeoneer.entities.ItemSpawner s = (com.interrupt.dungeoneer.entities.ItemSpawner) e;
                    what = s.itemName != null ? s.itemName : "random " + s.itemType;
                    if (s.itemName != null && items.FindItem(s.itemName, s.itemCondition) == null) {
                        System.out.println("player.dat: starting item not found in the item data: " + s.itemName);
                        failures++;
                    } else if (s.itemName == null && poolIsEmpty(s.itemType)) {
                        System.out.println("player.dat: random " + s.itemType + " gives nothing: the item pool has none");
                        failures++;
                    }
                } else if (e instanceof com.interrupt.dungeoneer.entities.Item) {
                    what = ((com.interrupt.dungeoneer.entities.Item) e).name + " (" + e.getClass().getSimpleName() + ")";
                    failures += checkLooks("player.dat " + what, e);
                } else {
                    what = e.getClass().getSimpleName() + " (ignored by the game)";
                    failures++;
                }
                kit.append(kit.length() == 0 ? "" : ", ").append(what);
            }
            System.out.println("player.dat: starting kit " + kit);
            return failures;
        }

        /** Whether ItemSpawner would get nothing for a random item of this type (ItemSpawner.getItem). */
        boolean poolIsEmpty(com.interrupt.dungeoneer.entities.ItemSpawner.ItemType type) {
            switch (type) {
                case melee: return isEmpty(items.melee);
                case ranged: return isEmpty(items.ranged);
                case armor: return isEmpty(items.armor);
                case wands: return items.wands == null || items.wands.size == 0;
                case potions: return items.potions == null || items.potions.size == 0;
                case scrolls: return items.scrolls == null || items.scrolls.size == 0;
                case decorations: return items.decorations == null || items.decorations.size == 0;
                case junk: return items.junk == null || items.junk.size == 0;
                case food: return items.food == null || items.food.size == 0;
                default: return false; // unique: the game hands out each one once, so running out is normal
            }
        }

        private static boolean isEmpty(java.util.Map<String, ? extends com.badlogic.gdx.utils.Array<?>> buckets) {
            if (buckets == null) return true;
            for (com.badlogic.gdx.utils.Array<?> a : buckets.values()) if (a != null && a.size > 0) return false;
            return true;
        }

        /**
         * The random item pool (data/doomdelver-items.dat, which game.dat makes the only item file): its weapons
         * are the mod's guns and their ammo, as entities.dat defines them, and nothing else. Delver's melee
         * weapons, bows and wands must not be in it, nor its unique weapons. The lists the game reads must still
         * be there, empty: ItemManager.FindItem walks every one of them.
         */
        int checkItemPool(File mod) {
            int failures = 0;
            if (!java.util.Arrays.asList(itemDataFiles).equals(java.util.Collections.singletonList("doomdelver-items.dat"))) {
                System.out.println("item data: the game loads " + String.join(", ", itemDataFiles)
                        + ", not just doomdelver-items.dat (another mod's game.dat names other files?)");
                failures++;
            }
            if (items.melee == null || items.ranged == null || items.armor == null || items.wands == null || items.unique == null
                    || items.potions == null || items.scrolls == null || items.food == null || items.decorations == null || items.junk == null) {
                System.out.println("item data: a list is missing; the game's FindItem would crash on it");
                return failures + 1;
            }
            if (!isEmpty(items.melee)) {
                System.out.println("item data: melee weapons in the pool: " + names(items.melee.values()));
                failures++;
            }
            if (items.wands.size > 0) {
                System.out.println("item data: wands in the pool: " + names(java.util.Collections.singletonList(items.wands)));
                failures++;
            }
            for (com.interrupt.dungeoneer.entities.Item u : items.unique) {
                if (u instanceof com.interrupt.dungeoneer.entities.items.Weapon) {
                    System.out.println("item data: unique weapon in the pool: " + u.name);
                    failures++;
                }
            }
            // Each gun and ammo stack in the pool is the mod's own, defined as in entities.dat (the pool may only
            // add that a gun is never worn, broken or enchanted).
            com.badlogic.gdx.utils.JsonReader reader = new com.badlogic.gdx.utils.JsonReader();
            com.badlogic.gdx.utils.JsonValue ours = reader.parse(new FileHandle(new File(mod, "data/entities.dat"))).get("entities").get(Things.CATEGORY);
            com.badlogic.gdx.utils.JsonValue pool = reader.parse(new FileHandle(new File(mod, "data/doomdelver-items.dat"))).get("ranged");
            java.util.Set<String> guns = new java.util.TreeSet<>(), ammo = new java.util.TreeSet<>();
            for (com.badlogic.gdx.utils.JsonValue bucket : pool) {
                for (com.badlogic.gdx.utils.JsonValue item : bucket) {
                    String name = item.getString("name", null);
                    com.badlogic.gdx.utils.JsonValue def = name == null || ours == null ? null : ours.get(name);
                    String cls = item.getString("class", "");
                    if (def == null || !(cls.endsWith(".Gun") || cls.endsWith(".ItemStack"))) {
                        System.out.println("item data: ranged level " + bucket.name + " has " + name + ", which is not one of the mod's guns or ammo");
                        failures++;
                        continue;
                    }
                    (cls.endsWith(".Gun") ? guns : ammo).add(name);
                    com.badlogic.gdx.utils.JsonValue copy = reader.parse(item.toJson(com.badlogic.gdx.utils.JsonWriter.OutputType.json));
                    copy.remove("randomizeCondition");
                    copy.remove("canSpawnEnchanted");
                    String a = copy.toJson(com.badlogic.gdx.utils.JsonWriter.OutputType.json);
                    String b = def.toJson(com.badlogic.gdx.utils.JsonWriter.OutputType.json);
                    if (!a.equals(b)) {
                        System.out.println("item data: " + name + " (ranged level " + bucket.name + ") differs from entities.dat's " + Things.CATEGORY + "/" + name);
                        failures++;
                    }
                }
            }
            for (com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.entities.Item> bucket : items.ranged.values()) {
                for (com.interrupt.dungeoneer.entities.Item i : bucket) failures += checkLooks("item data " + i.name, i);
            }
            System.out.println("item pool: guns " + guns + ", ammo " + ammo + "; no melee weapons, bows or wands");
            return failures;
        }

        private static String names(java.util.Collection<? extends com.badlogic.gdx.utils.Array<?>> lists) {
            java.util.Set<String> names = new java.util.TreeSet<>();
            for (com.badlogic.gdx.utils.Array<?> a : lists) for (Object o : a) names.add(((com.interrupt.dungeoneer.entities.Item) o).name);
            return String.join(", ", names);
        }

        /** Every monster spawner, item spawner and prefab in the level must name something that exists. */
        int checkSpawns(Level level) {
            int failures = 0, monsterSpawners = 0, itemSpawners = 0, prefabs = 0;
            String startProblem = LevelDump.startProblem(level);
            if (startProblem != null) {
                System.out.println("   the game would crash starting this level: " + startProblem);
                failures++;
            }
            for (com.interrupt.dungeoneer.entities.Entity e : level.entities) {
                if (e instanceof com.interrupt.dungeoneer.entities.MonsterSpawner) {
                    monsterSpawners++;
                    com.interrupt.dungeoneer.entities.MonsterSpawner s = (com.interrupt.dungeoneer.entities.MonsterSpawner) e;
                    if (!hasMonster(s.monsterTheme, s.monsterName)) {
                        System.out.println("   monster not found in monsters.dat: " + s.monsterTheme + "/" + s.monsterName);
                        failures++;
                    }
                } else if (e instanceof com.interrupt.dungeoneer.entities.ItemSpawner) {
                    itemSpawners++;
                    com.interrupt.dungeoneer.entities.ItemSpawner s = (com.interrupt.dungeoneer.entities.ItemSpawner) e;
                    if (s.itemName != null && items.FindItem(s.itemName, s.itemCondition) == null) {
                        System.out.println("   item not found in the item data: " + s.itemName);
                        failures++;
                    } else if (s.itemName == null && poolIsEmpty(s.itemType)) {
                        System.out.println("   a random " + s.itemType + " spawner gives nothing: the item pool has none");
                        failures++;
                    }
                } else if (e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredShop) {
                    // A shop lists what the pool hands it, and its window crashes on an empty slot (ShopOverlay).
                    com.interrupt.dungeoneer.entities.triggers.TriggeredShop shop = (com.interrupt.dungeoneer.entities.triggers.TriggeredShop) e;
                    switch (shop.shopType) {
                        case upgrades: case weapons: case wands:
                            System.out.println("   a " + shop.shopType + " shop would crash: the item pool has no melee weapons or wands");
                            failures++;
                            break;
                        default:
                            break;
                    }
                } else if (e instanceof com.interrupt.dungeoneer.entities.Prefab) {
                    prefabs++;
                    com.interrupt.dungeoneer.entities.Prefab p = (com.interrupt.dungeoneer.entities.Prefab) e;
                    failures += checkPrefab(p.category, p.name, 0);
                }
            }
            if (monsterSpawners + itemSpawners + prefabs > 0) {
                System.out.printf("   %d monster spawner(s), %d item spawner(s), %d prefab(s) (all resolve unless listed)%n",
                        monsterSpawners, itemSpawners, prefabs);
            }
            return failures;
        }

        private boolean hasMonster(String theme, String name) {
            com.badlogic.gdx.utils.Array<com.interrupt.dungeoneer.entities.Monster> list = monsters.monsters.get(theme);
            if (list == null) return false;
            if (name.isEmpty()) return list.size > 0; // any monster of the theme, picked by the game
            for (com.interrupt.dungeoneer.entities.Monster m : list) if (name.equals(m.name)) return true;
            return false;
        }

        /** A prefab name may list several names separated by commas (one is picked at random); check them all. */
        int emptySlots;

        private int checkPrefab(String category, String names, int depth) {
            int failures = 0;
            for (String raw : names.split(",")) {
                String name = raw.trim();
                com.interrupt.dungeoneer.entities.Entity t = entities.getEntityTemplate(category, name);
                if (t == null && category.equals(HubBuilder.MY_MAPS_CATEGORY)) {
                    emptySlots++;
                } else if (t == null) {
                    System.out.println("   prefab not found in entities.dat: " + category + "/" + name);
                    failures++;
                } else if (depth < 4 && t instanceof com.interrupt.dungeoneer.entities.Prefab) {
                    com.interrupt.dungeoneer.entities.Prefab inner = (com.interrupt.dungeoneer.entities.Prefab) t;
                    failures += checkPrefab(inner.category, inner.name, depth + 1);
                }
            }
            return failures;
        }
    }

    private ModCheck() {}
}
