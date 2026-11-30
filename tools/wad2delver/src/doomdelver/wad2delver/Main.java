package doomdelver.wad2delver;

import com.badlogic.gdx.files.FileHandle;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.serializers.KryoSerializer;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * wad2delver: converts maps from a Doom WAD (IWAD or PWAD) into Delver levels inside a mod.
 *
 * usage: wad2delver <file.wad> [MAP ...] [--mod DIR] [--preview-dir DIR] [--no-dungeons] [--no-hub] [--no-return]
 *                   [--skill easy|medium|hard] [--no-things] [--no-textures] [--units N] [--samples N] [--threshold F] [--lights N]
 *        wad2delver <file.wad> --list
 *        wad2delver --hub-only [--mod DIR]
 *
 * With no MAP names, every map in the WAD is converted. Each map is written to
 * <mod>/levels/<wad>-<map>.bin and, unless --no-dungeons is given, added to <mod>/data/dungeons.dat.
 * The map selector hub (levels/map-select.bin, first in dungeons.dat) is then rebuilt unless --no-hub.
 */
public final class Main {
    public static void main(String[] args) throws Exception {
        if (args.length >= 1 && args[0].equals("--hub-only")) {
            File mod = new File(args.length >= 3 && args[1].equals("--mod") ? args[2] : "mod/DoomDelver");
            int doors = HubBuilder.rebuild(mod);
            System.out.println("Map selector rebuilt: " + new File(mod, HubBuilder.HUB_FILE) + " with " + doors + " map(s) in its gallery");
            return;
        }
        if (args.length < 1) {
            System.err.println("usage: wad2delver <file.wad> [MAP ...] [--mod DIR] [--preview-dir DIR] [--no-dungeons]");
            System.err.println("                  [--skill easy|medium|hard] [--no-things] [--no-textures] [--no-fixtures] [--units N] [--samples N] [--threshold F] [--lights N]");
            System.err.println("       wad2delver <file.wad> --list");
            System.exit(2);
        }

        Path path = Paths.get(args[0]);
        if (!Files.isRegularFile(path)) {
            System.err.println("WAD file not found: " + path.toAbsolutePath());
            System.exit(2);
        }
        Wad wad = Wad.read(path);

        Converter.Options options = new Converter.Options();
        File modDir = new File("mod/DoomDelver");
        File previewDir = null;
        boolean updateDungeons = true, buildHub = true;
        List<String> requested = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--list": System.out.println(wad.mapNames()); return;
                case "--mod": modDir = new File(args[++i]); break;
                case "--preview-dir": previewDir = new File(args[++i]); break;
                case "--no-dungeons": updateDungeons = false; break;
                case "--no-hub": buildHub = false; break;
                case "--no-return": options.returnPortal = false; break;
                case "--units": options.unitsPerTile = Integer.parseInt(args[++i]); break;
                case "--samples": options.samples = Integer.parseInt(args[++i]); break;
                case "--threshold": options.openThreshold = Double.parseDouble(args[++i]); break;
                case "--lights": options.lightSpacing = Integer.parseInt(args[++i]); break;
                case "--lighting": options.lighting = args[++i].toLowerCase(java.util.Locale.ROOT); break;
                case "--skill": options.skill = parseSkill(args[++i]); break;
                case "--no-things": options.things = false; break;
                case "--no-textures": options.textures = false; break;
                case "--no-fixtures": options.doors = false; options.columns = false; break;
                case "--no-thin": options.thinGeometry = false; break;
                case "--no-locks": options.doorLocks = false; break;
                case "--no-barriers": options.barriers = false; break;
                case "--no-ambushes": options.ambushes = false; break;
                case "--no-live-floors": options.liveFloors = false; break;
                case "--no-step-fit": options.fitSteps = false; break;
                default:
                    if (args[i].startsWith("--")) throw new IllegalArgumentException("unknown option " + args[i]);
                    requested.add(args[i].toUpperCase(Locale.ROOT));
            }
        }

        List<String> maps = requested.isEmpty() ? wad.mapNames() : requested;
        if (maps.isEmpty()) {
            System.err.println("No maps found in " + path);
            System.exit(1);
        }

        String wadBase = slug(path.getFileName().toString().replaceFirst("(?i)\\.wad$", ""));
        String title = titleFromTextFile(path); // from the WAD's idgames text file, if there is one
        boolean singleMap = wad.mapNames().size() == 1;
        File levelsDir = new File(modDir, "levels");
        levelsDir.mkdirs();
        if (previewDir != null) previewDir.mkdirs();
        DungeonList dungeons = updateDungeons ? new DungeonList(new File(modDir, "data/dungeons.dat")) : null;

        System.out.println("Converting " + maps.size() + " map(s) from " + path.getFileName() + ": " + maps);
        int converted = 0;
        List<String> failed = new ArrayList<>();
        for (String mapName : maps) {
            System.out.println();
            try {
                DoomMap map = DoomMap.read(wad, mapName);
                Converter.Result r = Converter.convert(map, options);

                String fileName = wadBase + "-" + slug(mapName) + ".bin";
                Gallery.pointReturnsAt(r.level, Gallery.frameMarker(fileName)); // back in front of its own picture
                File out = new File(levelsDir, fileName);
                KryoSerializer.saveLevel(new FileHandle(out), r.level);
                int errorsBefore = Offline.errors;
                Level check = LevelDump.load(out); // read back with the game's own loader
                if (Offline.errors > errorsBefore || check.entities.size != r.level.entities.size) {
                    throw new IllegalStateException("level did not read back cleanly: " + check.entities.size + " of "
                            + r.level.entities.size + " entities");
                }
                String problem = LevelDump.startProblem(check);
                if (problem != null) throw new IllegalStateException("the game would crash starting this level: " + problem);
                report(map, r, out, check);

                if (previewDir != null) {
                    File png = new File(previewDir, wadBase + "-" + slug(mapName) + ".png");
                    Preview.write(map, r, png);
                    System.out.println("  preview: " + png);
                    if (options.textures) {
                        File textured = new File(previewDir, wadBase + "-" + slug(mapName) + "-textures.png");
                        Preview.writeTextured(r, java.util.Collections.singletonList(modDir), textured);
                        System.out.println("  textured preview: " + textured);
                    }
                }
                if (dungeons != null) {
                    String levelFile = "levels/" + fileName;
                    String name = title == null
                            ? path.getFileName().toString().replaceFirst("(?i)\\.wad$", "") + " " + mapName
                            : (singleMap ? title : title + " " + mapName);
                    boolean added = dungeons.addIfMissing(name, levelFile);
                    System.out.println("  dungeons.dat: " + (added ? "added " : "already lists ") + levelFile);
                }
                converted++;
            } catch (Exception ex) {
                failed.add(mapName);
                boolean expected = ex instanceof java.io.IOException; // e.g. unsupported map format
                System.out.println(mapName + ": FAILED - " + (expected ? ex.getMessage() : ex.toString()));
                if (!expected) {
                    StackTraceElement[] st = ex.getStackTrace();
                    for (int k = 0; k < Math.min(6, st.length); k++) System.out.println("      at " + st[k]);
                }
            }
        }

        if (dungeons != null) {
            dungeons.save();
            System.out.println();
            if (buildHub) {
                int doors = HubBuilder.rebuild(modDir);
                System.out.println("Map selector rebuilt with " + doors + " map(s) in its gallery: " + new File(modDir, HubBuilder.HUB_FILE));
            }
            System.out.println("dungeons.dat now lists " + new DungeonList(new File(modDir, "data/dungeons.dat")).size() + " level(s)");
        }
        System.out.println("Converted " + converted + " of " + maps.size() + " map(s)" + (failed.isEmpty() ? "" : "; failed: " + failed));
        if (converted == 0) System.exit(1);
    }

    private static void report(DoomMap map, Converter.Result r, File out, Level check) {
        System.out.printf("%s%s: %d sectors, %d lines -> %d x %d tiles (%d open, %d diagonal, %d sloped), %d door(s) opened, %d lights (%d animated, %d at a source)%n",
                map.name, map.format.equals("Doom") ? "" : " (" + map.format + " format)", map.sectors.length, map.lines.length, r.width, r.height, r.openTiles, r.diagonalTiles,
                r.slopedTiles, r.doorSectorsOpened, r.lights, r.animatedLights, r.sourceLights);
        System.out.printf("  mechanisms: %d teleporter(s) on %d tile(s), %d lift(s) on %d tile(s), %d exit(s)%n",
                r.teleporters, r.teleportTiles, r.lifts, r.liftTiles, r.exits);
        System.out.printf("  fixtures: %d door(s) as %d sliding panel(s) (%d tile(s) in front of one given the room's heights), %d of them secret (a wall that opens), %d diagonal (a wall that opens), %d door(s) left open %s, %d column(s), %d column(s) in the way%n",
                r.doors, r.doorPanels, r.doorFrontTiles, r.secretDoors, r.diagonalDoors, r.doorsLeftOpen, java.util.Arrays.toString(r.doorsWhy), r.columns, r.columnsInTheWay);
        System.out.printf("  locks: %d key door(s) with %d key(s) placed, %d left unlocked (no reachable key); %d switch or walk-over door(s) with %d trigger(s), %d left openable by hand; %d door(s) shut again%n",
                r.lockedDoors, r.keysPlaced, r.doorsUnlockedNoKey, r.remoteDoors, r.doorTriggers, r.remoteDoorsByHand, r.closingDoors);
        System.out.printf("  sectors: %d secret(s) on %d tile(s), %d tile(s) that end the level; %d thing(s) hung from the ceiling, %d left out (sky or low ceiling)%n",
                r.secrets, r.secretTiles, r.deathExitTiles, r.hangingThings, r.hangingSkipped);
        System.out.printf("  crushers: %d on %d tile(s), %d left out (sky, or no tile of their own); %d platform(s) that never stop; %d line(s) that stop them%n",
                r.crushers, r.crusherTiles, r.crushersLeftOut, r.perpetualPlatforms, r.stopLines);
        System.out.printf("  barriers: %d impassable line(s) blocked with %d piece(s), %d of them barred panel(s); %d monster(s) set to teleport in%n",
                r.barrierLines, r.barrierPieces, r.barPanels, r.monstersTeleportIn);
        System.out.printf("  floor moves: %d happen in play on %d tile(s), %d already in their finished state%n",
                r.liveFloorMoves, r.liveFloorTiles, r.floorMovesPreApplied);
        for (String boss : r.bossNote.split("\n")) if (!boss.isEmpty()) System.out.println("  boss: " + boss);
        if (r.closers + r.doorClosers + r.closersLeftOut > 0) {
            System.out.printf("  closers: %d sector(s) shut on %d tile(s), %d door(s) shut by a line if open, %d left out%n",
                    r.closers, r.closerTiles, r.doorClosers, r.closersLeftOut);
        }
        System.out.printf("  thin geometry: %d thin-wall tile(s)%s, %d window tile(s), %d frame tile(s), %d taken by walls and windows along the grid (%d of them standable, %d more left alone), %d small platform(s) or pit(s), %d sky tile(s)%n",
                r.thinWallTiles, r.thinWallsDropped ? " left out (they cut off too much of the map)" : "", r.windowTiles, r.frameTiles, r.claimedTiles, r.claimedStandable, r.claimsRefused, r.islandTiles, r.skyTiles);
        if (r.stairRunsDropped) System.out.println("  stairs: the older stair rule was used, as it leaves more of the map reachable");
        if (!r.floorChangesApplied.isEmpty()) System.out.println("  floor moves kept: " + r.floorChangesApplied);
        if (!r.floorChangesSkipped.isEmpty()) System.out.println("  floor moves left as-is (no reachability gain): " + r.floorChangesSkipped);
        if (r.startTileX >= 0) {
            System.out.printf("  reachable from the start: %d of %d open tiles (%.0f%%)%n",
                    r.reachableTiles, r.openTiles, 100.0 * r.reachableTiles / Math.max(1, r.openTiles));
            System.out.printf("  playable vs Doom: %d of %d tiles a Doom player can reach are reachable here (%.0f%%)%n",
                    r.keptReachableTiles, r.doomReachableTiles, 100.0 * r.keptReachableTiles / Math.max(1, r.doomReachableTiles));
        }
        if (!r.blockers.isEmpty()) System.out.println("  where the reachable area stops (reason=edges): " + r.blockers);
        if (!r.lostSectors.isEmpty()) System.out.println("  " + r.lostSectors.size() + " sector(s) too small to get a tile");
        if (!r.unhandledSpecials.isEmpty()) System.out.println("  line specials not handled yet (special=count): " + r.unhandledSpecials);
        if (!map.untranslated.isEmpty()) System.out.println("  parameterised specials not handled yet (special=lines): " + map.untranslated);
        if (map.thingsForOtherGames > 0) System.out.println("  " + map.thingsForOtherGames + " thing(s) left out: the map is for another game, whose thing numbers differ");
        if (!r.thingCounts.isEmpty() || !r.unmappedThings.isEmpty()) {
            StringBuilder kinds = new StringBuilder();
            for (java.util.Map.Entry<Things.Kind, Integer> e : r.kindCounts.entrySet()) {
                kinds.append(kinds.length() == 0 ? "" : ", ").append(e.getValue()).append(' ').append(e.getKey().name().toLowerCase(Locale.ROOT));
            }
            System.out.println("  things placed: " + (kinds.length() == 0 ? "none" : kinds) + " (Doom name=count: " + r.thingCounts + ")");
            StringBuilder left = new StringBuilder();
            if (r.thingsOtherSkill > 0) left.append(", ").append(r.thingsOtherSkill).append(" for other skills");
            if (r.thingsMultiplayer > 0) left.append(", ").append(r.thingsMultiplayer).append(" multiplayer-only");
            if (r.keysSkipped > 0) left.append(", ").append(r.keysSkipped).append(" key(s) with no door to open");
            if (r.bonusesSkipped > 0) left.append(", ").append(r.bonusesSkipped).append(" health/armor bonus(es)");
            int unmapped = 0;
            for (int n : r.unmappedThings.values()) unmapped += n;
            if (unmapped > 0) left.append(", ").append(unmapped).append(" with no Delver counterpart (type=count: ").append(r.unmappedThings).append(')');
            if (r.thingsLost > 0) left.append(", ").append(r.thingsLost).append(" with no open tile nearby");
            if (r.decorationsInTheWay > 0) left.append(", ").append(r.decorationsInTheWay).append(" solid set piece(s) that would block a path");
            if (left.length() > 0) System.out.println("  things left out: " + left.substring(2));
            if (r.decorationsNarrowed > 0) System.out.println("  set pieces swapped for a slimmer one in tight spots: " + r.decorationsNarrowed);
            if (r.monstersUnreachable > 0 || r.itemsUnreachable > 0) {
                System.out.printf("  outside the reachable area: %d monster(s), %d item(s)%n", r.monstersUnreachable, r.itemsUnreachable);
            }
        }
        if (!r.floorMaterials.isEmpty()) {
            System.out.println("  floor tiles: " + byCount(r.floorMaterials) + (r.liquidTiles > 0
                    ? " (" + r.liquidTiles + " liquid tile(s), " + r.hurtingTiles + " that hurt)" : ""));
            System.out.println("  ceiling tiles: " + byCount(r.ceilingMaterials) + (r.skyCeilingsRaised > 0
                    ? " (" + r.skyCeilingsRaised + " sky tile(s) raised to their sky area's height)" : ""));
            System.out.println("  wall faces: " + byCount(r.wallMaterials) + (r.wallFacesByFallback > 0
                    ? " (" + r.wallFacesByFallback + " found no Doom wall and took their sector's usual one)" : ""));
            if (!r.unknownTextures.isEmpty()) System.out.println("  Doom textures not in the table, drawn as stone (name=uses): " + r.unknownTextures);
            if (r.poisonFloorTiles > 0) System.out.println("  damaging Doom floors that aren't a hurting liquid, poisonous here: " + r.poisonFloorTiles + " tile(s)");
        }
        if (!r.notes.isEmpty()) System.out.print("  " + r.notes.trim().replace("\n", "\n  ") + "\n");
        System.out.println("  wrote " + out + " (reloads as " + check.width + " x " + check.height + ")");
    }

    /** "a 12, b 7, c 1": entries by count, largest first. */
    static String byCount(java.util.Map<String, Integer> counts) {
        List<java.util.Map.Entry<String, Integer>> list = new ArrayList<>(counts.entrySet());
        list.sort((a, b) -> b.getValue() - a.getValue() != 0 ? b.getValue() - a.getValue() : a.getKey().compareTo(b.getKey()));
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> e : list) {
            sb.append(sb.length() == 0 ? "" : ", ").append(e.getKey()).append(' ').append(e.getValue());
        }
        return sb.toString();
    }

    /** The "Title :" line of the text file next to the WAD (same name, .txt), as idgames uploads have. */
    static String titleFromTextFile(Path wadPath) {
        String base = wadPath.getFileName().toString().replaceFirst("(?i)\\.wad$", "");
        Path dir = wadPath.toAbsolutePath().getParent();
        if (dir == null) return null;
        try (java.util.stream.Stream<Path> files = Files.list(dir)) {
            Path txt = files.filter(p -> p.getFileName().toString().equalsIgnoreCase(base + ".txt")).findFirst().orElse(null);
            if (txt == null) return null;
            for (String line : new String(Files.readAllBytes(txt), java.nio.charset.StandardCharsets.ISO_8859_1).split("\\r?\\n")) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*Title\\s*:\\s*(.+?)\\s*$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(line);
                if (m.matches() && !m.group(1).isEmpty()) return m.group(1);
            }
        } catch (java.io.IOException ignored) {
            // no title; fall back to the file name
        }
        return null;
    }

    /** easy / medium / hard (or 1 / 2 / 3): which Doom skill flags decide the things placed. */
    static int parseSkill(String s) {
        switch (s.toLowerCase(Locale.ROOT)) {
            case "easy": case "1": return 1;
            case "medium": case "2": return 2;
            case "hard": case "3": return 3;
            default: throw new IllegalArgumentException("--skill must be easy, medium or hard, not " + s);
        }
    }

    /** Lower-case file-name-safe version of a WAD or map name. */
    static String slug(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]+", "_");
    }

    private Main() {}
}
