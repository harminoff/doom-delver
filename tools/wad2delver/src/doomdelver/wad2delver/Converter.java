package doomdelver.wad2delver;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.editor.EditorMarker;
import com.interrupt.dungeoneer.entities.Light;
import com.interrupt.dungeoneer.entities.WarpMarker;
import com.interrupt.dungeoneer.entities.areas.TeleportArea;
import com.interrupt.dungeoneer.entities.triggers.Trigger;
import com.interrupt.dungeoneer.entities.triggers.TriggeredElevator;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.generator.GenInfo;
import com.interrupt.dungeoneer.tiles.Tile;
import com.interrupt.dungeoneer.tiles.TileMaterials;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Converts a Doom map into a Delver level.
 *
 * Layout: each Delver tile is sampled on an n x n grid; every sample asks "which sector is this point in?".
 * Mechanisms: teleporters become TeleportAreas + WarpMarkers, lifts become TriggeredElevators with touch
 * triggers, exits become return warps, and one-time floor moves (lowering floors, built stairs, ...) are
 * applied in their final state when that makes more of the map reachable.
 */
public final class Converter {
    public static final class Options {
        /** Doom map units per Delver tile, horizontally and vertically. */
        public int unitsPerTile = 64;
        /** Samples per tile edge (n x n samples per tile). */
        public int samples = 4;
        /** Fraction of a tile's samples that must be open for it to become an open tile. */
        public double openThreshold = 0.3;
        /** Place a static light every N tiles, coloured by the Doom sector's light level. 0 = no lights. */
        public int lightSpacing = 2;
        /** How the level is lit: "pools", "sectors" or "even" (see addLights). */
        public String lighting = "pools";
        /** Doom's own textures from a WAD the player owns (see {@link Art}), or null for Delver's. */
        public Art art;
        /** The same, used only for the sizes of textures (floors that rise by a texture's height); null if no WAD has them. */
        public Art heights;
        /** Doom's own sprites for keys (see {@link Art#sprite}), or null for the mod's. */
        public Art sprites;
        /** True if the player's second set of the mod's monsters is drawn with Doom's sprites, so monsters must name that set. */
        public boolean monsterSprites;
        /** Draw walls and window frames thinner than a tile at their own thickness, as meshes (see {@link ThinWalls}). Needs {@link #art}. */
        public boolean thinMeshes;
        /**
         * The bosses (by {@link Things#bossBase} name) that the My Maps mod has numbered copies of, theme
         * {@value Things#BOSS_THEME}: each leaves a marker as it dies, so their deaths are told apart (two
         * dying at once both count). Without them the mod's own bosses are counted by a trigger, which
         * misses deaths that come together, and the mancubus (the Enemy Pack's) can't act at all.
         */
        public Set<String> bossCopies = new HashSet<>();
        /** Put a "BACK TO MAP SELECT" exit portal next to the player start. */
        public boolean returnPortal = true;
        /** Which Doom skill's things to place: 1 = easy (skills 1-2), 2 = medium (3), 3 = hard (4-5). */
        public int skill = 2;
        /** Place monsters and items (see {@link Things}). */
        public boolean things = true;
        /** Texture walls, floors and ceilings (see {@link Surfaces}); off = Delver's default textures. */
        public boolean textures = true;
        /** Put sliding doors in door sectors and pillars where thin columns were lost (see {@link Fixtures}). */
        public boolean doors = true, columns = true;
        /**
         * Keep geometry thinner than a tile: a wall that crosses a tile becomes a solid tile, a thin raised or
         * low strip in a wall (a window sill) becomes a window tile, and a small platform or pit that no tile
         * shows takes the tile at its centre.
         */
        public boolean thinGeometry = true;
        /**
         * Staircases as Doom draws them: a tile's stair is the run of walkable steps around its own floor, and
         * ramps beside a much higher or lower stair don't share corners with it. On by default; a map where
         * the older rule leaves more of it reachable is converted with that one (see convert).
         */
        public boolean stairRuns = true;
        /**
         * Squeeze heights a little so Doom's tallest step (24 units) is one Delver's player can climb
         * (0.35 of a tile, which is 22 units at 64 units per tile). Off = heights use the same scale as the plan.
         */
        public boolean fitSteps = true;
        /** Lock key doors and place keys; make doors that open from a switch or a walk-over line open that way only. */
        public boolean doorLocks = true;
        /** Block the lines Doom marks impassable (railings, bars, grates) with solid pieces. */
        public boolean barriers = true;
        /** Monsters shut in a closet with a teleport line appear at its destination when the player comes near. */
        public boolean ambushes = true;
        /**
         * Floor moves happen in play, when their switch is pressed or their line crossed, where the map allows.
         * Off = every applied floor move is already in its finished state when the level starts.
         */
        public boolean liveFloors = true;
        /**
         * Where the exits lead: a warp marker in the map selector that sends the player on to the next map
         * (see {@link HubBuilder#slotMarker}), and that map's name for the exit's label. Null: back to the
         * map selector. The secret exit has its own.
         */
        public String nextMarker, nextName, secretMarker, secretName;
        /**
         * Roguelike: the map keeps its layout, doors, keys and bosses, but Delver fills it. Every other
         * monster becomes a random one of Delver's own, and weapons, health, armor and power-ups become
         * random Delver loot, rolled by the game each time the level is started (see {@link Things#roguelike}).
         */
        public boolean roguelike;
        /**
         * The Doom sounds the player's My Maps mod has, by lump name (see {@link Sounds}), and the names of
         * the entities its sound set defines. Null = Delver's own sounds.
         */
        public java.util.Set<String> sounds, soundEntities;
    }

    public static final class Result {
        public Level level;
        public int width, height;
        /** Doom coordinates of the grid's top-left corner (inside the one-tile border), and the chosen grid offset. */
        public int minX, maxY, unitsPerTile, gridOffsetX, gridOffsetY;
        /** Doom units per tile of height (more than unitsPerTile when heights are squeezed to fit steps). */
        public double heightUnitsPerTile;
        /** Sector chosen for each tile, or -1 for solid. Indexed x + y * width. */
        public int[] tileSector;
        public int openTiles, diagonalTiles, slopedTiles, doorSectorsOpened, lights;
        /** How many of the lights blink, strobe, glow or flicker as their Doom sector does. */
        public int animatedLights;
        /** Lights placed at a source: under a ceiling light, over a liquid, under the sky. */
        public int sourceLights;
        public int teleporters, teleportTiles, lifts, liftTiles, exits;
        /** Doors that open and shut at four times the speed, as Doom's fast doors do. */
        public int fastDoors;
        /** Tiles whose thin wall or window frame is drawn as meshes of its own thickness. */
        public int thinMeshTiles;
        /** Open sectors that a line, a switch or a timer shuts like a door, and ones left open because they wouldn't fit. */
        public int closers, closerTiles, closersLeftOut;
        /** Doors with panels that a "close door" line shuts if they are open. */
        public int doorClosers;
        /** Doors given Delver doors, the one-tile panels they use, and doors left as open gaps (diagonal, too wide, ...). */
        public int doors, doorPanels, doorsLeftOpen;
        /** Tiles of a deep door's sector in front of its panels, given the heights of the room beyond (see Fixtures). */
        public int doorFrontTiles;
        /** Doors Doom marks secret, built as a piece of wall that opens. */
        public int secretDoors, diagonalDoors;
        /** The Doom thing types whose last death acts in this map, and the ids of the floor moves they set off (by special). */
        public Set<Integer> bossTypes = new HashSet<>();
        public Map<Integer, String> bossTargets = new HashMap<>();
        /** The specials of boss floor moves that a death sets off here (Specials.BOSS, BOSS_667). */
        Set<Integer> bossFloorSpecials = new HashSet<>();
        /** Boss types placed as numbered copies that leave markers as they die (see Options.bossCopies). */
        Set<Integer> bossMarkers = new HashSet<>();
        /** What each boss's death does here, or why it does nothing; a line each. */
        public String bossNote = "";
        /** Why doors were left open: no faces, diagonal, no free tile, too wide, no wall at an end. */
        public int[] doorsWhy = new int[5];
        List<Integer> secretDoorTiles = new ArrayList<>();
        /** Doors that need a key, keys placed for them, doors that open from a switch or walk-over line, and their triggers. */
        public int lockedDoors, keysPlaced, remoteDoors, doorTriggers;
        /** Key doors left unlocked because their key couldn't be placed where the player can get it. */
        public int doorsUnlockedNoKey;
        public int closingDoors;
        /** Crushers and platforms that never stop, and the lines that stop them. */
        public int crushers, crusherTiles, crushersLeftOut, perpetualPlatforms, stopLines;
        public int exitsToNextMap;
        /** Switch or walk-over doors left openable by hand because none of their triggers is reachable. */
        public int remoteDoorsByHand;
        /** Doom key things that became Delver keys. */
        public Set<DoomMap.Thing> keyThingsUsed = new HashSet<>();
        /** Pillars placed for thin columns, and ones left out because they would block a start, lift, teleporter or exit. */
        public int columns, columnsInTheWay;
        /** Tiles made solid for a thin wall crossing them, window tiles opened in walls, and small platforms or pits kept. */
        public int thinWallTiles, windowTiles, islandTiles;
        /** Tiles of unreachable sectors given to a thin wall or frame that runs across them. */
        public int claimedTiles;
        /** How many of those were tiles the player could have stood on. */
        public int claimedStandable;
        /** Such tiles left to the player after all, because taking them cut something off. */
        public int claimsRefused;
        /** Tiles given to a thin frame sector (a window's sill and lintel, a beam) that a neighbouring room would have won. */
        public int frameTiles;
        /** Thin walls were left out because keeping them cut off too much of the map. */
        public boolean thinWallsDropped;
        /** The older stair rule was used: it left more of the map reachable (see Options.stairRuns). */
        public boolean stairRunsDropped;
        public List<String> floorChangesApplied = new ArrayList<>();
        public List<String> floorChangesSkipped = new ArrayList<>();
        public List<Integer> lostSectors = new ArrayList<>();
        public int startTileX = -1, startTileY = -1;
        public int returnPortalX = -1, returnPortalY = -1;
        /** Open tiles the player can reach from the start (walking, lifts and teleporters). */
        public int reachableTiles;
        /** Per tile: reachable from the start. Indexed x + y * width; null if there is no start. */
        public boolean[] reachableMask;
        /** Open tiles in sectors a Doom player could reach, and how many of those are reachable in Delver. */
        public int doomReachableTiles, keptReachableTiles;
        /** Per tile: in a sector a Doom player could reach. */
        public boolean[] doomReachableMask;
        /** Why the reachable area stops: reason -> number of tile edges blocked for that reason. */
        public TreeMap<String, Integer> blockers = new TreeMap<>();
        /** Line special number -> count, for specials this converter does not act on. */
        public TreeMap<Integer, Integer> unhandledSpecials = new TreeMap<>();
        /** Placed monsters and items: {x, y, Things.Kind ordinal} in level coordinates. */
        public List<float[]> things = new ArrayList<>();
        /** Placed things by Doom name, and by kind. */
        public TreeMap<String, Integer> thingCounts = new TreeMap<>();
        public TreeMap<Things.Kind, Integer> kindCounts = new TreeMap<>();
        public int thingsOtherSkill, thingsMultiplayer, keysSkipped, bonusesSkipped, thingsLost;
        /** Solid set pieces left out because they would block a path or a mechanism, or swapped for a slimmer one. */
        public int decorationsInTheWay, decorationsNarrowed;
        public int monstersUnreachable, itemsUnreachable;
        /** Monsters in teleport closets, set to appear at the closet teleporter's destination. */
        public int monstersTeleportIn;
        /** Impassable lines blocked, the solid pieces used, and the barred panels among them. */
        public int barrierLines, barrierPieces, barPanels;
        /** Floor moves that happen in play, the tiles they move, and applied moves left in their finished state. */
        public int liveFloorMoves, liveFloorTiles, floorMovesPreApplied;
        /** Thing types with no Delver counterpart (decorations, mostly): type -> count. */
        public TreeMap<Integer, Integer> unmappedThings = new TreeMap<>();
        /** Textures used, by material: tiles for floors and ceilings, faces for walls. */
        public TreeMap<String, Integer> floorMaterials = new TreeMap<>(), ceilingMaterials = new TreeMap<>(), wallMaterials = new TreeMap<>();
        /** Doom texture and flat names that match no rule in {@link Textures} (drawn as stone): name -> uses. */
        public TreeMap<String, Integer> unknownTextures = new TreeMap<>();
        public int skyTiles, skyCeilingsRaised, liquidTiles, hurtingTiles, solidTiles;
        /** Floors in damaging Doom sectors that aren't a hurting liquid: they poison instead. */
        public int poisonFloorTiles;
        public int secrets, secretTiles, deathExitTiles, hangingThings, hangingSkipped;
        /** Wall faces whose ray found no Doom wall, textured with their sector's usual wall instead. */
        public int wallFacesByFallback;
        public String notes = "";
    }

    // Vanilla door specials: manual doors (the door sector is the line's back side)...
    private static final Set<Integer> MANUAL_DOORS = set(1, 26, 27, 28, 31, 32, 33, 34, 117, 118);
    // ...and remote doors (the door sector is found by tag).
    private static final Set<Integer> REMOTE_DOORS = set(2, 4, 29, 46, 61, 63, 86, 90, 99, 103, 105, 106, 108, 109,
            111, 112, 114, 115, 133, 134, 135, 136, 137);

    static final double BASE_HEIGHT = -0.5; // Doom height 0 lands on Delver's default floor height
    // Delver player limits (Player.stepHeight and Player collision height).
    private static final float STEP_UP = 0.35f;
    private static final float PLAYER_HEIGHT = 0.65f;
    /** Tallest step a Doom player can climb, in map units. */
    static final int DOOM_STEP = 24;

    /** Grid placement: which Doom area each tile covers. */
    static final class Grid {
        int u, n, w, h, minX, maxY;
        /** Doom units per tile of height. */
        double v;
    }

    /** The tile layout for one set of sector heights. */
    static final class Raster {
        Tile[] tiles;
        int[] tileSector;
        int openTiles, diagonalTiles, slopedTiles;
        int thinWallTiles, windowTiles, islandTiles, frameTiles, claimedTiles;
        /** Tiles a thin wall or frame took from a sector the player can stand in (see rasterize). */
        List<Integer> standable = new ArrayList<>();
        boolean[] sectorSeen;
        int[] sectorTiles;
    }

    /** Ways to move between tiles other than walking: lifts and teleporters. */
    static final class Links {
        float[] liftLow;      // per tile: the lift's lowered floor height, or NaN
        int[] teleportTo;     // per tile: destination tile, or -1
        Map<Integer, List<Integer>> liftTiles = new LinkedHashMap<>();         // tag -> tiles
        Map<Integer, List<Integer>> teleportSources = new LinkedHashMap<>();   // tag -> tiles
        Map<Integer, int[]> teleportDest = new LinkedHashMap<>();              // tag -> {tile, doom angle}
    }

    public static Result convert(DoomMap map, Options o) {
        boolean stairRuns = o.stairRuns;
        try {
            return convertOnce(map, o);
        } finally {
            o.stairRuns = stairRuns; // convertOnce may turn it off for this map only
        }
    }

    private static Result convertOnce(DoomMap map, Options o) {
        Result r = new Result();
        r.unitsPerTile = o.unitsPerTile;

        // 1. Base sector heights. Closed doors are opened so the layout is walkable.
        int[] floor = new int[map.sectors.length], ceil = new int[map.sectors.length];
        for (int i = 0; i < map.sectors.length; i++) {
            floor[i] = map.sectors[i].floor;
            ceil[i] = map.sectors[i].ceiling;
        }
        for (int door : doorSectors(map)) {
            if (ceil[door] > floor[door]) continue;
            int lowest = Integer.MAX_VALUE;
            for (DoomMap.Line l : map.lines) {
                int a = map.sectorOf(l.front), b = map.sectorOf(l.back);
                if (a == door && b >= 0 && b != door) lowest = Math.min(lowest, map.sectors[b].ceiling);
                if (b == door && a >= 0 && a != door) lowest = Math.min(lowest, map.sectors[a].ceiling);
            }
            if (lowest != Integer.MAX_VALUE && lowest - 4 > floor[door]) {
                ceil[door] = lowest - 4;
                r.doorSectorsOpened++;
            }
        }

        // 2. Grid placement.
        Grid g = grid(map, o, r);
        Specials sp = new Specials(map);
        sp.heights = o.heights;
        // A boss's death can only act where the boss is placed, and fires a trigger: the mancubus only does
        // as a copy the importer makes (Options.mancubusCopy). One that can't act leaves its floors as they
        // end up in Doom, from the start.
        for (java.util.Iterator<Specials.BossAction> it = sp.bossActions.iterator(); it.hasNext();) {
            Specials.BossAction a = it.next();
            String why = null;
            if (!o.things) why = "things aren't placed";
            else if (countThings(map, a.type, o) == 0) why = "no " + a.doomName + " is placed at this skill";
            else if (a.type == 67 && (!o.bossCopies.contains(Things.MANCUBUS) || countThings(map, a.type, o) > Things.MAX_BOSS_COPIES)) {
                why = "the mancubus is the Enemy Pack's, and only the numbered copies the importer makes (" + Things.MAX_BOSS_COPIES + " at most) can say they have died";
            }
            if (why == null) {
                if (o.bossCopies.contains(Things.bossBase(a.type)) && countThings(map, a.type, o) <= Things.MAX_BOSS_COPIES) r.bossMarkers.add(a.type);
                continue;
            }
            r.bossNote += "the " + a.doomName + "'s death can't act (" + why + ")" + (a.floor != null ? ", so the floors tagged " + a.floor.tag + " start as it would leave them" : "") + "\n";
            it.remove();
        }
        r.bossTypes = sp.bossTypes();
        for (Specials.BossAction a : sp.bossActions) if (a.floor != null) r.bossFloorSpecials.add(a.floor.special);
        // A line that raises a ceiling to let the player through (special 40): ceilings don't move here, so
        // it is raised from the start. Left low it could shut the way for good.
        for (DoomMap.Line l : map.lines) {
            if (l.special != 40 || l.tag == 0) continue;
            for (int s : sp.sectorsWithTag(l.tag)) {
                for (int nb : sp.neighbours[s]) ceil[s] = Math.max(ceil[s], ceil[nb]);
            }
        }
        DoomMap.Thing start = null;
        for (DoomMap.Thing t : map.things) {
            if (t.type == 1) { start = t; break; }
        }

        // 3. Try each one-time floor move in its final state; keep it if more of the map becomes reachable
        //    (lowering floors and built stairs are also kept on a tie). Repeat while anything changes.
        int[] baseFloor = floor;
        // Thin walls are kept as solid tiles unless that cuts off a large part of the map (a corridor that
        // shares its tiles with a wall): then they are left out.
        boolean thinWalls = o.thinGeometry;
        Raster ras = rasterize(map, g, floor, ceil, o, sp.liftLowFloors(floor), thinWalls);
        int best = reachCount(map, g, ras, sp, floor, start);
        // The stair rule that keeps more of the map: drawing stairs faithfully can lose a way the older rule
        // found by accident (E4M3's spiral stair, which a tile-sized ramp bridges across its centre pillar).
        if (o.stairRuns) {
            o.stairRuns = false;
            Raster older = rasterize(map, g, floor, ceil, o, sp.liftLowFloors(floor), thinWalls);
            int olderCount = reachCount(map, g, older, sp, floor, start);
            if (olderCount > best) {
                ras = older;
                best = olderCount;
                r.stairRunsDropped = true;
            } else {
                o.stairRuns = true;
            }
        }
        if (thinWalls && ras.thinWallTiles > 0) {
            Raster plain = rasterize(map, g, floor, ceil, o, sp.liftLowFloors(floor), false);
            int plainCount = reachCount(map, g, plain, sp, floor, start);
            if (best < 0.9 * plainCount) {
                thinWalls = false;
                ras = plain;
                best = plainCount;
                r.thinWallsDropped = true;
            }
        }
        Set<Specials.FloorChange> applied = new HashSet<>();
        Map<Integer, Specials.FloorChange> movedBy = new LinkedHashMap<>(); // sector -> the first move that changed it
        for (int pass = 0; pass < 3; pass++) {
            boolean changed = false;
            for (Specials.FloorChange fc : sp.floorChanges) {
                if (applied.contains(fc)) continue;
                int[] tryFloor = sp.apply(fc, floor, ceil);
                if (tryFloor == null) continue;
                Raster tryRas = rasterize(map, g, tryFloor, ceil, o, sp.liftLowFloors(tryFloor), thinWalls);
                int count = reachCount(map, g, tryRas, sp, tryFloor, start);
                // A boss's floor always moves: in play when the boss dies, or from the start if it can't.
                if (count > best || (count == best && fc.kind.keepOnTie) || Specials.isBoss(fc.special)) {
                    for (int s = 0; s < floor.length; s++) if (tryFloor[s] != floor[s]) movedBy.putIfAbsent(s, fc);
                    floor = tryFloor;
                    ras = tryRas;
                    best = count;
                    applied.add(fc);
                    r.floorChangesApplied.add(fc.toString());
                    changed = true;
                }
            }
            if (!changed) break;
        }
        for (Specials.FloorChange fc : sp.floorChanges) if (!applied.contains(fc)) r.floorChangesSkipped.add(fc.toString());

        // Thin walls and window frames may take tiles from sectors the player can't reach anyway (see rasterize).
        if (o.thinGeometry) {
            // "Can't reach" is Doom's answer, as built or with any floor move: here the missing wall is
            // just what lets the player into the strip behind it.
            boolean[] claimable = doomReachableSectors(map, sp, floor, ceil, sp.liftLowFloors(floor), start);
            for (int[] f : new int[][] {baseFloor, sp.applyAll(baseFloor, ceil)}) {
                boolean[] more = doomReachableSectors(map, sp, f, ceil, sp.liftLowFloors(f), start);
                for (int s = 0; s < more.length; s++) claimable[s] |= more[s];
            }
            for (int s = 0; s < claimable.length; s++) claimable[s] = !claimable[s];
            // Between two places the player can stand, a wall or window costs one of them a tile. Each such
            // tile is taken on its own, and kept only if the player loses nothing but that tile by it: a
            // corridor that shares its tiles with a wall stays open, at the price of a gap in that wall.
            Raster base = rasterize(map, g, floor, ceil, o, sp.liftLowFloors(floor), thinWalls, claimable, 0);
            Raster all = rasterize(map, g, floor, ceil, o, sp.liftLowFloors(floor), thinWalls, claimable, 2);
            ras = base;
            r.claimedTiles = base.claimedTiles;
            int now = reachCount(map, g, ras, sp, floor, start);
            for (int idx : all.standable) {
                Tile oldTile = ras.tiles[idx];
                int oldSector = ras.tileSector[idx];
                ras.tiles[idx] = all.tiles[idx];
                ras.tileSector[idx] = all.tiles[idx] == null ? -1 : all.tileSector[idx];
                int count = reachCount(map, g, ras, sp, floor, start);
                if (count >= now - 1) {
                    now = count;
                    if (oldSector >= 0) ras.sectorTiles[oldSector]--;
                    if (ras.tileSector[idx] >= 0) ras.sectorTiles[ras.tileSector[idx]]++;
                    if (ras.tiles[idx] == null) {
                        ras.openTiles--;
                        ras.thinWallTiles++;
                    } else {
                        ras.frameTiles++;
                    }
                    r.claimedTiles++;
                    r.claimedStandable++;
                } else {
                    ras.tiles[idx] = oldTile;
                    ras.tileSector[idx] = oldSector;
                    r.claimsRefused++;
                }
            }
        }

        // 4. Build the Delver level from the final layout.
        int w = g.w, h = g.h;
        Tile[] tiles = ras.tiles;
        r.tileSector = ras.tileSector;
        r.openTiles = ras.openTiles;
        r.diagonalTiles = ras.diagonalTiles;
        r.slopedTiles = ras.slopedTiles;
        r.thinWallTiles = ras.thinWallTiles;
        r.windowTiles = ras.windowTiles;
        r.frameTiles = ras.frameTiles;
        r.islandTiles = ras.islandTiles;
        for (int s = 0; s < map.sectors.length; s++) {
            if (ras.sectorSeen[s] && ras.sectorTiles[s] == 0) r.lostSectors.add(s);
        }

        Level level = new Level();
        level.width = w;
        level.height = h;
        level.tiles = tiles;
        level.tileMaterials = new TileMaterials[w * h];
        level.entities = new Array<>();
        level.non_collidable_entities = new Array<>();
        level.static_entities = new Array<>();
        level.editorMarkers = new Array<>();

        int[] startTile = startTile(map, g, ras, start);
        Links links = links(map, g, ras, sp, floor, startTile);
        boolean[] reserved = new boolean[w * h]; // tiles used by mechanisms; the return portal avoids them
        addLights(map, ras, level, o, r, w, h);
        addTeleporters(level, g, ras, links, reserved, r);
        addLifts(map, level, g, ras, sp, links, reserved, r);
        addExits(map, level, g, ras, sp, reserved, r, o);
        List<Fixtures.DoorSet> doorSets = o.doors ? Fixtures.addDoors(map, g, ras, level, reserved, r, o.art) : new ArrayList<>();

        if (startTile != null) {
            EditorMarker m = new EditorMarker(GenInfo.Markers.playerStart, startTile[0], startTile[1]);
            m.rot = Math.floorMod(90 - start.angle, 360);
            level.editorMarkers.add(m);
            r.startTileX = startTile[0];
            r.startTileY = startTile[1];
            if (o.returnPortal) addReturnPortal(level, tiles, reserved, w, h, startTile[0], startTile[1], start.angle, r);

            r.reachableMask = reachable(tiles, w, h, startTile[0], startTile[1], links);
            for (boolean b : r.reachableMask) if (b) r.reachableTiles++;
            classifyBlockers(r, tiles, w, h, links);

            // Compare with what a Doom player could reach in the original map: as built, with the floor moves
            // applied here, or with every floor move triggered.
            boolean[] doomSectors = doomReachableSectors(map, sp, floor, ceil, sp.liftLowFloors(floor), start);
            for (int[] f : new int[][] {baseFloor, sp.applyAll(baseFloor, ceil)}) {
                boolean[] more = doomReachableSectors(map, sp, f, ceil, sp.liftLowFloors(f), start);
                for (int s = 0; s < more.length; s++) doomSectors[s] |= more[s];
            }
            // A sector can have parts the player never gets to: a monster closet whose floor is the arena's own
            // sector (Scythe MAP26's cells, whose monsters teleport out). Only the parts that join the start in
            // Doom's own space count (see doomTiles).
            r.doomReachableMask = doomTiles(map, g, tiles, ras.tileSector, doomSectors, sp, start);
            for (int i = 0; i < w * h; i++) {
                if (!r.doomReachableMask[i]) continue;
                r.doomReachableTiles++;
                if (r.reachableMask[i]) r.keptReachableTiles++;
            }
        } else {
            r.notes += "No player 1 start (thing type 1) in this map.\n";
        }
        if (o.liveFloors && startTile != null) {
            Fixtures.addFloorMoves(map, g, ras, level, reserved, r, movedBy, baseFloor, floor, links, startTile);
        } else {
            r.floorMovesPreApplied = applied.size();
        }
        if (o.doorLocks) Fixtures.addLocksAndSwitches(map, g, ras, level, o, reserved, r, doorSets);
        if (o.columns) Fixtures.addColumns(map, g, ras, level, reserved, r, o.art);
        if (o.barriers) Fixtures.addBarriers(map, g, ras, level, reserved, r);
        Fixtures.addSectorEffects(map, g, ras, level, o, r);
        Fixtures.addCrushersAndPlatforms(map, g, ras, level, sp, floor, ceil, reserved, r);
        Fixtures.addClosers(map, g, ras, level, reserved, r, startTile, doorSets);
        if (o.things) addThings(map, g, ras, level, o, r, reserved, startTile == null ? null : links);
        if (!sp.bossActions.isEmpty() && startTile != null) addBossDeaths(map, sp, g, ras, level, reserved, startTile, doorSets, o, r);

        for (DoomMap.Line l : map.lines) {
            if (l.special != 0 && !MANUAL_DOORS.contains(l.special) && !REMOTE_DOORS.contains(l.special) && !Specials.handled(l.special)) {
                r.unhandledSpecials.merge(l.special, 1, Integer::sum);
            }
        }
        // Last, because it adds solid tiles (which other steps would take for open ones) and raises sky ceilings.
        Fixtures.closeSecretDoors(ras, r);
        if (o.thinMeshes && o.art != null) r.thinMeshTiles = ThinWalls.apply(map, g, tiles, ras.tileSector, floor, ceil, level, reserved, o.art);
        if (o.textures) Surfaces.apply(map, g, tiles, ras.tileSector, floor, ceil, level, r, o.art);
        if (o.sounds != null && !o.sounds.isEmpty()) Sounds.applyToFixtures(level, o.sounds);
        // The game keeps what a tile's faces are offset by in a list of the level's own, beside the tiles, and
        // gives each tile its entry back as the level loads: an offset left only on the tile would be lost.
        for (int i = 0; i < level.tiles.length; i++) level.tileMaterials[i] = level.tiles[i] == null ? null : level.tiles[i].materials;
        r.level = level;
        return r;
    }

    // ---------------------------------------------------------------- grid and rasterization

    private static Grid grid(DoomMap map, Options o, Result r) {
        Grid g = new Grid();
        g.u = o.unitsPerTile;
        g.v = o.fitSteps ? Math.max(g.u, DOOM_STEP / (STEP_UP - 0.01)) : g.u;
        r.heightUnitsPerTile = g.v;
        g.n = o.samples;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (DoomMap.Line l : map.lines) {
            for (int v : new int[] {l.v1, l.v2}) {
                minX = Math.min(minX, map.vx[v]);
                maxX = Math.max(maxX, map.vx[v]);
                minY = Math.min(minY, map.vy[v]);
                maxY = Math.max(maxY, map.vy[v]);
            }
        }
        // Slide the grid so tile edges line up with as many straight walls as possible.
        int[] offset = bestGridOffset(map, g.u);
        minX = minX - Math.floorMod(minX - offset[0], g.u);
        maxY = maxY + Math.floorMod(offset[1] - maxY, g.u);
        g.w = (int) Math.ceil((maxX - minX) / (double) g.u) + 2;
        g.h = (int) Math.ceil((maxY - minY) / (double) g.u) + 2;
        g.minX = minX;
        g.maxY = maxY;
        r.gridOffsetX = offset[0];
        r.gridOffsetY = offset[1];
        r.width = g.w;
        r.height = g.h;
        r.minX = minX;
        r.maxY = maxY;
        return g;
    }

    /** Tile containing a Doom map point. */
    static int[] tileOf(Grid g, double x, double y) {
        return new int[] {(int) Math.floor((x - g.minX) / g.u) + 1, (int) Math.floor((g.maxY - y) / g.u) + 1};
    }

    static Raster rasterize(DoomMap map, Grid g, int[] floor, int[] ceil, Options o) {
        return rasterize(map, g, floor, ceil, o, null);
    }

    /**
     * @param openFloor per sector, the lowest floor it can reach (lifts) for deciding whether it is open;
     *                  tiles still get their resting floor height. Null = use floor.
     */
    static Raster rasterize(DoomMap map, Grid g, int[] floor, int[] ceil, Options o, int[] openFloor) {
        return rasterize(map, g, floor, ceil, o, openFloor, o.thinGeometry);
    }

    /**
     * Which samples belong to something thin (see rasterize): {@code max} is the longest run that counts.
     */
    static boolean[] thinSamples(int[] samples, int gw, int gh, int max) {
        boolean[] thin = new boolean[gw * gh];
        for (int pass = 0; pass < 2; pass++) {
            int lines = pass == 0 ? gh : gw, length = pass == 0 ? gw : gh, step = pass == 0 ? 1 : gw;
            for (int line = 0; line < lines; line++) {
                int base = pass == 0 ? line * gw : line;
                int a = 0;
                while (a < length) {
                    int v = samples[base + a * step], b = a;
                    while (b < length && samples[base + b * step] == v) b++;
                    boolean bounded = a > 0 && b < length
                            && (v >= 0 || (samples[base + (a - 1) * step] >= 0 && samples[base + b * step] >= 0));
                    if (bounded && b - a <= max) for (int k = a; k < b; k++) thin[base + k * step] = true;
                    a = b;
                }
            }
        }
        return thin;
    }

    /**
     * Frame sectors: ones set into a wall between spaces, with a floor no lower and a ceiling no higher than
     * any open neighbour's and at least one of the two different by 8 units or more. A window's sill and
     * lintel, a beam across a doorway. A stair step is not one: it has a higher neighbour.
     */
    static boolean[] frames(DoomMap map, int[] floor, int[] ceil) {
        int ns = map.sectors.length;
        int[] highFloor = new int[ns], lowCeil = new int[ns];
        Arrays.fill(highFloor, Integer.MIN_VALUE);
        Arrays.fill(lowCeil, Integer.MAX_VALUE);
        for (DoomMap.Line l : map.lines) {
            int a = map.sectorOf(l.front), b = map.sectorOf(l.back);
            if (a < 0 || b < 0 || a == b) continue;
            for (int k = 0; k < 2; k++) {
                int s = k == 0 ? a : b, other = k == 0 ? b : a;
                if (ceil[other] <= floor[other]) continue;
                highFloor[s] = Math.max(highFloor[s], floor[other]);
                lowCeil[s] = Math.min(lowCeil[s], ceil[other]);
            }
        }
        boolean[] frame = new boolean[ns];
        for (int s = 0; s < ns; s++) {
            frame[s] = highFloor[s] != Integer.MIN_VALUE && ceil[s] > floor[s] && floor[s] >= highFloor[s] && ceil[s] <= lowCeil[s]
                    && (floor[s] - highFloor[s] >= 8 || lowCeil[s] - ceil[s] >= 8);
        }
        return frame;
    }

    static Raster rasterize(DoomMap map, Grid g, int[] floor, int[] ceil, Options o, int[] openFloor, boolean thinWalls) {
        return rasterize(map, g, floor, ceil, o, openFloor, thinWalls, null, 0);
    }

    /**
     * @param claimable per sector, whether a thin wall or frame may take its tiles on sight (see below):
     *                  sectors the player can never stand in. Null = none.
     * @param anywhere  what may also take a tile of a sector the player can stand in: 0 nothing, 1 a frame,
     *                  2 a frame or a wall. The caller checks what that costs.
     */
    static Raster rasterize(DoomMap map, Grid g, int[] floor, int[] ceil, Options o, int[] openFloor, boolean thinWalls,
                            boolean[] claimable, int anywhere) {
        int u = g.u, n = g.n, w = g.w, h = g.h, minX = g.minX, maxY = g.maxY;
        double v = g.v;
        if (openFloor == null) openFloor = floor;
        // Per sector: one that can't be walked onto from any neighbour (a sill or ledge), or is too low to stand in.
        int[] lowestRise = new int[map.sectors.length];
        Arrays.fill(lowestRise, Integer.MAX_VALUE);
        for (DoomMap.Line l : map.lines) {
            int a = map.sectorOf(l.front), b = map.sectorOf(l.back);
            if (a < 0 || b < 0 || a == b) continue;
            if (ceil[b] > floor[b]) lowestRise[a] = Math.min(lowestRise[a], floor[a] - floor[b]);
            if (ceil[a] > floor[a]) lowestRise[b] = Math.min(lowestRise[b], floor[b] - floor[a]);
        }
        boolean[] barrier = new boolean[map.sectors.length];
        for (int s = 0; s < barrier.length; s++) {
            barrier[s] = o.thinGeometry && ceil[s] > floor[s] && lowestRise[s] != Integer.MAX_VALUE
                    && (lowestRise[s] > DOOM_STEP || ceil[s] - floor[s] < 56);
        }
        Map<Integer, Map<Integer, Integer>> barrierSamples = new java.util.HashMap<>();
        Raster ras = new Raster();
        Tile[] tiles = new Tile[w * h];
        int[] tileSector = new int[w * h];
        Arrays.fill(tileSector, -1);
        ras.sectorTiles = new int[map.sectors.length];
        ras.sectorSeen = new boolean[map.sectors.length];
        boolean[] stairLike = new boolean[w * h];
        int[] tileMinFloor = new int[w * h], tileMaxFloor = new int[w * h];

        int[][] grid = new int[n][n]; // [sx][sy] sector index, -1 = solid/outside
        int[] counts = new int[map.sectors.length];
        // Lift sectors: tile -> sample count, so lifts too thin for a tile of their own can claim one.
        Map<Integer, Map<Integer, Integer>> liftSamples = new java.util.HashMap<>();
        // Every sample of the map first: the open sector there, or -1 for solid.
        int gw = w * n, gh = h * n;
        int[] samples = new int[gw * gh];
        for (int ty = 0; ty < h; ty++) {
            double[][] rowCross = new double[n][];
            int[][] rowLines = new int[n][];
            for (int sy = 0; sy < n; sy++) {
                double py = maxY - (ty - 1) * (double) u - (sy + 0.5) * u / n - 0.0173;
                scanline(map, py, sy, rowCross, rowLines);
            }
            for (int tx = 0; tx < w; tx++) {
                for (int sx = 0; sx < n; sx++) {
                    double px = minX + (tx - 1) * (double) u + (sx + 0.5) * u / n + 0.0131;
                    for (int sy = 0; sy < n; sy++) {
                        int s = sectorAt(map, px, 0, rowCross[sy], rowLines[sy], maxY - (ty - 1) * (double) u - (sy + 0.5) * u / n - 0.0173);
                        samples[tx * n + sx + (ty * n + sy) * gw] = s >= 0 && ceil[s] > Math.min(floor[s], openFloor[s]) ? s : -1;
                    }
                }
            }
        }
        // Thin things, which a tile's majority would lose: a sample is thin when the run of its own kind
        // through it, across or down, is no longer than three quarters of a tile and ends on both sides
        // inside the map (for solid: with open space on both sides, so a wall between two spaces).
        boolean[] thin = o.thinGeometry ? thinSamples(samples, gw, gh, Math.max(1, (int) Math.floor(0.75 * n))) : new boolean[gw * gh];
        boolean[] frame = frames(map, floor, ceil);
        int[] allCounts = new int[map.sectors.length], rowThin = new int[n], colThin = new int[n];
        int[] rowWall = new int[n], colWall = new int[n], rowFrame = new int[n], colFrame = new int[n];

        for (int ty = 0; ty < h; ty++) {
            for (int tx = 0; tx < w; tx++) {
                int open = 0, thinSolid = 0;
                Arrays.fill(counts, 0);
                Arrays.fill(allCounts, 0);
                Arrays.fill(rowThin, 0);
                Arrays.fill(colThin, 0);
                Arrays.fill(rowWall, 0);
                Arrays.fill(colWall, 0);
                Arrays.fill(rowFrame, 0);
                Arrays.fill(colFrame, 0);
                int frameBest = -1, majority = -1;
                for (int sx = 0; sx < n; sx++) {
                    for (int sy = 0; sy < n; sy++) {
                        int at = tx * n + sx + (ty * n + sy) * gw;
                        int s = samples[at];
                        grid[sx][sy] = s;
                        if (s >= 0) {
                            ras.sectorSeen[s] = true;
                            open++;
                            if (openFloor[s] < floor[s]) liftSamples.computeIfAbsent(s, k -> new java.util.HashMap<>()).merge(tx + ty * w, 1, Integer::sum);
                            if (barrier[s]) barrierSamples.computeIfAbsent(s, k -> new java.util.HashMap<>()).merge(tx + ty * w, 1, Integer::sum);
                            if (++allCounts[s] > (majority < 0 ? 0 : allCounts[majority])) majority = s;
                            if (thin[at] && frame[s]) {
                                if (++counts[s] > (frameBest < 0 ? 0 : counts[frameBest])) frameBest = s;
                                rowThin[sy]++;
                                colThin[sx]++;
                                rowFrame[sy]++;
                                colFrame[sx]++;
                            }
                        } else {
                            rowWall[sy]++;
                            colWall[sx]++;
                            if (thin[at]) {
                                thinSolid++;
                                rowThin[sy]++;
                                colThin[sx]++;
                            }
                        }
                    }
                }
                if (open == 0) continue;

                double frac = open / (double) (n * n);
                Tile.TileSpaceType diag = frac <= 0.8 ? diagonal(grid, n) : null;
                // A thin wall, or a thin frame in one (a window's sill and lintel, a beam across a doorway),
                // that covers two fifths of the tile takes it, though a neighbouring room covers more: the
                // frame's sector if that is the larger part, else solid wall. A wall that happens to run
                // along tile edges, with no tile it crosses, would otherwise vanish, and its windows with it.
                int frameCount = frameBest < 0 ? 0 : counts[frameBest];
                int force = -1; // -1 no, -2 solid, else the frame sector
                if (diag == null && (thinWalls ? thinSolid : 0) + frameCount >= 0.4 * n * n) {
                    force = frameCount > 0 && (!thinWalls || frameCount >= thinSolid) ? frameBest : -2;
                } else if (diag == null && frameCount >= 0.4 * n * n) {
                    force = frameBest;
                }
                // Thinner still (a 16-unit window wall is a quarter of a tile): a band of thin wall and frame
                // that runs right across the tile takes it if the tile would otherwise go to a sector the
                // player can never stand in, such as the strip of sky behind a window. Nothing playable is lost.
                // Elsewhere it costs the player a tile to stand on, which the caller weighs (see convert).
                if (diag == null && force == -1 && claimable != null && majority >= 0) {
                    boolean across = false;
                    // Right across: every sample of a row or column is thin wall, thin frame or wall of any
                    // thickness, and at least one is thin. So the end of a window that meets a thick wall is
                    // part of the band, and not a gap beside it.
                    for (int k = 0; k < n; k++) {
                        across |= rowThin[k] > 0 && rowWall[k] + rowFrame[k] == n;
                        across |= colThin[k] > 0 && colWall[k] + colFrame[k] == n;
                    }
                    int want = frameCount > 0 && frameCount >= thinSolid ? frameBest : -2;
                    boolean free = claimable[majority];
                    if (across && want != majority && (free || anywhere >= (want >= 0 ? 1 : 2))) {
                        force = want;
                        ras.claimedTiles++;
                        if (!free) ras.standable.add(tx + ty * w);
                    }
                }
                if (force == -2) {
                    ras.thinWallTiles++;
                    continue;
                }
                if (diag == null && force < 0 && frac < o.openThreshold) continue;
                // A wall thinner than a tile that crosses this one from edge to edge: in Delver that is a solid tile.
                if (thinWalls && diag == null && force < 0 && crossed(grid, n)) {
                    ras.thinWallTiles++;
                    continue;
                }

                // The tile takes the most common open sector among its samples, or the frame that claimed it.
                Arrays.fill(counts, 0);
                int best = -1;
                for (int sx = 0; sx < n; sx++) {
                    for (int sy = 0; sy < n; sy++) {
                        int s = grid[sx][sy];
                        if (s >= 0 && ++counts[s] > (best < 0 ? 0 : counts[best])) best = s;
                    }
                }
                if (force >= 0) {
                    best = force;
                    ras.frameTiles++;
                }

                // Tiles covering a staircase can become ramps: the floor heights of the tile's open samples,
                // from its own floor up and down, must climb in Doom-walkable steps (narrow steps put several
                // in one tile), at most two tiles of rise in total. Partly open tiles count too (a staircase between walls off the grid).
                if (diag == null) {
                    java.util.TreeSet<Integer> heights = new java.util.TreeSet<>();
                    boolean gentle = true;
                    for (int sx = 0; sx < n; sx++) {
                        for (int sy = 0; sy < n; sy++) {
                            if (grid[sx][sy] < 0) continue;
                            heights.add(floor[grid[sx][sy]]);
                            // A pool is flat, and so is the walkway beside it: the step between them is a
                            // bank, not a stair. Sloping it tilts the liquid's surface.
                            if (Textures.liquid(map.sectors[grid[sx][sy]].floorFlat) != Textures.Liquid.NONE) gentle = false;
                        }
                    }
                    // The steps that count are the run, without a gap taller than a Doom step, that holds the
                    // tile's own floor. A strip of a higher or lower floor beside it (the room a winding stair
                    // climbs out of, the far side of a channel wall) is not part of the stair: it would
                    // otherwise keep the tile flat, a step too tall in the middle of the stair.
                    int own = floor[best], fMin = own, fMax = own;
                    if (o.stairRuns) {
                        for (Integer f = heights.lower(own); f != null && fMin - f <= DOOM_STEP; f = heights.lower(f)) fMin = f;
                        for (Integer f = heights.higher(own); f != null && f - fMax <= DOOM_STEP; f = heights.higher(f)) fMax = f;
                        // A tile that is mostly level floor beside a stair, holding only a strip of the stair's
                        // side (a stair narrower than the tiles it crosses: E1M2's ramp into its central building),
                        // stays level: as a ramp it rises from the floor around it into a slanting wing beside the
                        // stair. Beside, not at its foot: the strip runs along an edge of the tile and climbs
                        // along that edge, where the first step at a stair's foot runs across it at one height.
                        int ownCount = 0, seenHere = 0;
                        for (int sx = 0; sx < n; sx++) {
                            for (int sy = 0; sy < n; sy++) {
                                if (grid[sx][sy] < 0) continue;
                                seenHere++;
                                if (floor[grid[sx][sy]] == own) ownCount++;
                            }
                        }
                        if ((own == fMin || own == fMax) && ownCount * 2 >= seenHere - n) {
                            if (besideStair(grid, floor, n, own, fMin, fMax)) gentle = false;
                        }
                    } else {
                        // The older rule: every height in the tile, which must all climb in walkable steps.
                        Integer prev = null;
                        for (int f : heights) {
                            if (prev != null && f - prev > DOOM_STEP) gentle = false;
                            prev = f;
                        }
                        fMin = heights.first();
                        fMax = heights.last();
                    }
                    int idx = tx + ty * w;
                    stairLike[idx] = gentle && fMax > fMin && fMax - fMin <= 2 * u;
                    tileMinFloor[idx] = fMin;
                    tileMaxFloor[idx] = fMax;
                }

                Tile t = new Tile();
                t.renderSolid = false;
                t.tileSpaceType = diag != null ? diag : Tile.TileSpaceType.EMPTY;
                t.floorHeight = (float) (floor[best] / v + BASE_HEIGHT);
                t.ceilHeight = (float) (ceil[best] / v + BASE_HEIGHT);
                // A lift resting against its ceiling blocks until it lowers (TriggeredElevator recomputes this).
                t.blockMotion = t.ceilHeight - t.floorHeight <= 0f;
                tiles[tx + ty * w] = t;
                tileSector[tx + ty * w] = best;
                ras.sectorTiles[best]++;
                ras.openTiles++;
                if (diag != null) ras.diagonalTiles++;
            }
        }

        // Lifts too thin to win a tile (Doom "lift strips" a player stands half on) claim the tiles they
        // cover most, so there is always a tile that rises and falls with the lift.
        for (Map.Entry<Integer, Map<Integer, Integer>> e : liftSamples.entrySet()) {
            int s = e.getKey();
            if (ras.sectorTiles[s] > 0) continue;
            int max = 0;
            for (int c : e.getValue().values()) max = Math.max(max, c);
            for (Map.Entry<Integer, Integer> tc : e.getValue().entrySet()) {
                if (tc.getValue() * 2 < max) continue;
                int idx = tc.getKey();
                if (tiles[idx] == null) ras.openTiles++;
                else {
                    if (tileSector[idx] >= 0) ras.sectorTiles[tileSector[idx]]--;
                    if (tiles[idx].tileSpaceType != Tile.TileSpaceType.EMPTY) ras.diagonalTiles--;
                }
                Tile t = new Tile();
                t.renderSolid = false;
                t.tileSpaceType = Tile.TileSpaceType.EMPTY;
                t.floorHeight = (float) (floor[s] / v + BASE_HEIGHT);
                t.ceilHeight = (float) (ceil[s] / v + BASE_HEIGHT);
                t.blockMotion = t.ceilHeight - t.floorHeight <= 0f;
                tiles[idx] = t;
                tileSector[idx] = s;
                stairLike[idx] = false;
                ras.sectorTiles[s]++;
            }
        }

        // Sills and ledges too thin for a tile of their own, set in a wall: the wall tiles they cover most
        // become window tiles (their raised floor and lowered ceiling leave an opening in the wall).
        for (Map.Entry<Integer, Map<Integer, Integer>> e : barrierSamples.entrySet()) {
            int s = e.getKey();
            if (ras.sectorTiles[s] > 0) continue;
            int max = 0;
            for (int c : e.getValue().values()) max = Math.max(max, c);
            for (Map.Entry<Integer, Integer> tc : e.getValue().entrySet()) {
                int idx = tc.getKey();
                if (tc.getValue() * 2 < max || tiles[idx] != null) continue;
                Tile t = new Tile();
                t.renderSolid = false;
                t.tileSpaceType = Tile.TileSpaceType.EMPTY;
                t.floorHeight = (float) (floor[s] / v + BASE_HEIGHT);
                t.ceilHeight = (float) (ceil[s] / v + BASE_HEIGHT);
                t.blockMotion = t.ceilHeight - t.floorHeight <= 0f;
                tiles[idx] = t;
                tileSector[idx] = s;
                ras.sectorTiles[s]++;
                ras.openTiles++;
                ras.windowTiles++;
            }
        }

        // Small platforms and pits standing inside one other sector (a pedestal, a pool) that no tile shows
        // take the tile at their centre.
        if (o.thinGeometry) {
            int ns = map.sectors.length;
            int[] around = new int[ns]; // the one sector all round; -1 = none yet, -2 = several, or a solid wall
            Arrays.fill(around, -1);
            int[][] box = new int[ns][];
            for (DoomMap.Line l : map.lines) {
                int a = map.sectorOf(l.front), b = map.sectorOf(l.back);
                for (int k = 0; k < 2; k++) {
                    int s = k == 0 ? a : b, other = k == 0 ? b : a;
                    if (s < 0 || s == other) continue;
                    if (other < 0 || (around[s] != -1 && around[s] != other)) around[s] = -2;
                    else around[s] = other;
                    if (box[s] == null) box[s] = new int[] {Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE};
                    for (int vi : new int[] {l.v1, l.v2}) {
                        box[s][0] = Math.min(box[s][0], map.vx[vi]);
                        box[s][1] = Math.max(box[s][1], map.vx[vi]);
                        box[s][2] = Math.min(box[s][2], map.vy[vi]);
                        box[s][3] = Math.max(box[s][3], map.vy[vi]);
                    }
                }
            }
            for (int s = 0; s < ns; s++) {
                if (ras.sectorTiles[s] > 0 || !ras.sectorSeen[s] || around[s] < 0 || box[s] == null) continue;
                int outer = around[s];
                int bw = box[s][1] - box[s][0], bh = box[s][3] - box[s][2];
                if (Math.min(bw, bh) < 0.35 * u || Math.max(bw, bh) > 1.5 * u || Math.abs(floor[s] - floor[outer]) < 8) continue;
                int[] at = tileOf(g, (box[s][0] + box[s][1]) / 2.0, (box[s][2] + box[s][3]) / 2.0);
                if (at[0] < 0 || at[1] < 0 || at[0] >= w || at[1] >= h) continue;
                int idx = at[0] + at[1] * w;
                Tile t = tiles[idx];
                if (t == null || tileSector[idx] != outer || t.tileSpaceType != Tile.TileSpaceType.EMPTY) continue;
                t.floorHeight = (float) (floor[s] / v + BASE_HEIGHT);
                t.ceilHeight = (float) (ceil[s] / v + BASE_HEIGHT);
                t.blockMotion = t.ceilHeight - t.floorHeight <= 0f;
                ras.sectorTiles[outer]--;
                ras.sectorTiles[s]++;
                tileSector[idx] = s;
                stairLike[idx] = false;
                ras.islandTiles++;
            }
        }

        // Staircases into ramps: each grid corner takes the average floor of the four samples around it,
        // so neighbouring tiles share corner heights and ramps join without seams.
        // A sample in a window sill (a thin sector set into a wall beside the ramp, a closed door's too) counts only where
        // nothing else is there: else the corner is lifted towards the sill and the ramp gets a raised point,
        // a thin wedge across its edge.
        double d = u / (2.0 * n);
        int[][] cornerFloors = new int[(w + 1) * (h + 1)][];
        // Sills: frames no more than half a tile thick (a step at the top of a stair can be a frame too).
        boolean[] sill = new boolean[map.sectors.length];
        {
            double[][] box = new double[map.sectors.length][];
            for (DoomMap.Line l : map.lines) {
                for (int side : new int[] {l.front, l.back}) {
                    int s = map.sectorOf(side);
                    if (s < 0) continue;
                    if (box[s] == null) box[s] = new double[] {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
                    for (int vtx : new int[] {l.v1, l.v2}) {
                        box[s][0] = Math.min(box[s][0], map.vx[vtx]);
                        box[s][1] = Math.max(box[s][1], map.vx[vtx]);
                        box[s][2] = Math.min(box[s][2], map.vy[vtx]);
                        box[s][3] = Math.max(box[s][3], map.vy[vtx]);
                    }
                }
            }
            for (int s = 0; s < sill.length; s++) {
                sill[s] = frame[s] && box[s] != null && Math.min(box[s][1] - box[s][0], box[s][3] - box[s][2]) <= u / 2.0;
            }
        }
        for (int cy = 0; cy <= h; cy++) {
            double yC = maxY - (cy - 1) * (double) u;
            double[][] cross = new double[2][];
            int[][] ids = new int[2][];
            double yN = yC + d - 0.0173, yS = yC - d - 0.0173;
            scanline(map, yN, 0, cross, ids);
            scanline(map, yS, 1, cross, ids);
            for (int cx = 0; cx <= w; cx++) {
                double xC = minX + (cx - 1) * (double) u;
                int[] f = new int[8]; // four samples, then the same four if they are in a sill
                Arrays.fill(f, Integer.MIN_VALUE);
                int k = 0;
                for (int row = 0; row < 2; row++) {
                    for (double dx : new double[] {-d, d}) {
                        int s = sectorAt(map, xC + dx + 0.0131, 0, cross[row], ids[row], row == 0 ? yN : yS);
                        if (s >= 0 && ceil[s] > floor[s]) f[(sill[s] ? 4 : 0) + k] = floor[s];
                        k++;
                    }
                }
                cornerFloors[cx + cy * (w + 1)] = f;
            }
        }
        // Per ramp tile, its four corner heights (Doom units), in the order of the grid corners
        // (tx,ty), (tx+1,ty), (tx,ty+1), (tx+1,ty+1) = what Tile calls NE, NW, SE, SW (see Tile.getFloorHeight).
        Map<Integer, double[]> ramp = new LinkedHashMap<>();
        for (int ty = 0; ty < h; ty++) {
            for (int tx = 0; tx < w; tx++) {
                int idx = tx + ty * w;
                if (!stairLike[idx]) continue;
                int lo = tileMinFloor[idx] - DOOM_STEP, hi = tileMaxFloor[idx] + DOOM_STEP;
                int fallback = floor[tileSector[idx]];
                double[] c = {
                        cornerFloor(cornerFloors[tx + ty * (w + 1)], lo, hi, fallback),
                        cornerFloor(cornerFloors[tx + 1 + ty * (w + 1)], lo, hi, fallback),
                        cornerFloor(cornerFloors[tx + (ty + 1) * (w + 1)], lo, hi, fallback),
                        cornerFloor(cornerFloors[tx + 1 + (ty + 1) * (w + 1)], lo, hi, fallback)};
                double top = Math.max(Math.max(c[0], c[1]), Math.max(c[2], c[3]));
                if (ceil[tileSector[idx]] - top < PLAYER_HEIGHT * v) continue; // no headroom at the top of the ramp
                ramp.put(idx, c);
            }
        }
        // A ramp that slopes sideways off a stair: the tile it slopes toward (or away from) is a step of a stair
        // that climbs across that direction, with a lower floor on one side and a higher one on the other. It is
        // the edge of a stair narrower than its tiles, not part of its climb (E1M2's ramp into its central
        // building), and as a ramp it is a slanting flap beside the stair; level, it is a step at most.
        if (o.stairRuns) {
            List<Integer> sideways = new ArrayList<>();
            for (Map.Entry<Integer, double[]> e : ramp.entrySet()) {
                int idx = e.getKey(), x = idx % w, y = idx / w;
                double[] c = e.getValue();
                double gx = (c[1] + c[3] - c[0] - c[2]) / 2, gy = (c[2] + c[3] - c[0] - c[1]) / 2;
                if (Math.abs(gx) < 0.5 && Math.abs(gy) < 0.5) continue;
                boolean alongX = Math.abs(gx) >= Math.abs(gy);
                // The neighbour the slope runs into, uphill or down, whichever is a stair step.
                for (int sgn = -1; sgn <= 1; sgn += 2) {
                    int nx = x + (alongX ? sgn : 0), ny = y + (alongX ? 0 : sgn);
                    if (!climbsAcross(tiles, w, h, nx, ny, alongX)) continue;
                    if (Math.abs(tiles[nx + ny * w].floorHeight - tiles[idx].floorHeight) > DOOM_STEP / v + 1e-3) continue;
                    // Only at the edge of a stair: no other ramp beside it (inside a winding stair every tile
                    // is next to a step climbing some other way, and needs its slope to join the next).
                    boolean alone = true;
                    for (int[] dd : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        int j = (x + dd[0]) + (y + dd[1]) * w;
                        if (x + dd[0] == nx && y + dd[1] == ny) continue;
                        if (ramp.containsKey(j)) alone = false;
                    }
                    if (!alone) continue;
                    sideways.add(idx);
                    break;
                }
            }
            for (int idx : sideways) ramp.remove(idx);
        }
        // Make every grid corner a single height so neighbouring tiles join without seams: ramp tiles that
        // meet at a corner share the average of their values, and a ramp corner next to flat tiles of one
        // height snaps to it when within a Doom step. Ramps whose stairs are more than a Doom step apart (a
        // stair beside a ledge or below a balcony) don't pull each other: there is a wall between them.
        int[][] cornerOffsets = {{0, 0}, {1, 0}, {0, 1}, {1, 1}};
        Map<Integer, List<double[]>> cornerValues = new java.util.HashMap<>(); // corner -> {value, tile} per ramp
        for (Map.Entry<Integer, double[]> e : ramp.entrySet()) {
            int tx = e.getKey() % w, ty = e.getKey() / w;
            for (int k = 0; k < 4; k++) {
                int corner = tx + cornerOffsets[k][0] + (ty + cornerOffsets[k][1]) * (w + 1);
                cornerValues.computeIfAbsent(corner, x -> new ArrayList<>()).add(new double[] {e.getValue()[k], e.getKey()});
            }
        }
        for (Map.Entry<Integer, double[]> e : ramp.entrySet()) {
            int idx = e.getKey(), tx = idx % w, ty = idx / w;
            double[] c = e.getValue();
            for (int k = 0; k < 4; k++) {
                int cx = tx + cornerOffsets[k][0], cy = ty + cornerOffsets[k][1];
                double sum = 0;
                int count = 0;
                for (double[] value : cornerValues.get(cx + cy * (w + 1))) {
                    int j = (int) value[1];
                    int gap = Math.max(tileMinFloor[idx], tileMinFloor[j]) - Math.min(tileMaxFloor[idx], tileMaxFloor[j]);
                    if (o.stairRuns && gap > DOOM_STEP) continue;
                    sum += value[0];
                    count++;
                }
                c[k] = sum / count;
                // Flat open tiles around this corner (the up-to-4 tiles that share it).
                Double flat = null;
                boolean agree = true;
                for (int[] off : cornerOffsets) {
                    int nx = cx - off[0], ny = cy - off[1];
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    int j = nx + ny * w;
                    if (tiles[j] == null || ramp.containsKey(j) || tiles[j].blockMotion) continue;
                    double fh = (tiles[j].floorHeight - BASE_HEIGHT) * v;
                    if (flat == null) flat = fh;
                    else if (Math.abs(flat - fh) > 0.5) agree = false;
                }
                if (flat != null && agree && Math.abs(flat - c[k]) <= DOOM_STEP) c[k] = flat;
            }
            // All four corners level: not a staircase but a low platform among flat floor. It keeps its own height.
            if (Math.max(Math.max(c[0], c[1]), Math.max(c[2], c[3])) - Math.min(Math.min(c[0], c[1]), Math.min(c[2], c[3])) < 0.5) continue;
            Tile t = tiles[idx];
            float base = t.floorHeight;
            t.slopeNE = (float) (c[0] / v + BASE_HEIGHT - base);
            t.slopeNW = (float) (c[1] / v + BASE_HEIGHT - base);
            t.slopeSE = (float) (c[2] / v + BASE_HEIGHT - base);
            t.slopeSW = (float) (c[3] / v + BASE_HEIGHT - base);
            ras.slopedTiles++;
        }
        ras.tiles = tiles;
        ras.tileSector = tileSector;
        return ras;
    }

    /**
     * Picks the x and y grid offsets (multiples of 8, modulo the tile size) that put the most wall length
     * on tile edges. Vertical lines vote for x offsets, horizontal lines for y offsets, weighted by length;
     * 45-degree lines vote for both through their endpoints.
     */
    private static int[] bestGridOffset(DoomMap map, int u) {
        int step = Math.max(1, Math.min(8, u / 8));
        double[] xVotes = new double[u], yVotes = new double[u];
        for (DoomMap.Line l : map.lines) {
            int x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
            int dx = Math.abs(x2 - x1), dy = Math.abs(y2 - y1);
            if (dx == 0) xVotes[Math.floorMod(x1, u)] += dy;
            else if (dy == 0) yVotes[Math.floorMod(y1, u)] += dx;
            else if (dx == dy) {
                xVotes[Math.floorMod(x1, u)] += dx * 0.5;
                xVotes[Math.floorMod(x2, u)] += dx * 0.5;
                yVotes[Math.floorMod(y1, u)] += dy * 0.5;
                yVotes[Math.floorMod(y2, u)] += dy * 0.5;
            }
        }
        return new int[] {bestVote(xVotes, step), bestVote(yVotes, step)};
    }

    private static int bestVote(double[] votes, int step) {
        int best = 0;
        double bestScore = -1;
        for (int o = 0; o < votes.length; o += step) {
            double score = 0;
            for (int d = 0; d < step && o + d < votes.length; d++) score += votes[o + d]; // lines within the step snap to it
            if (score > bestScore) {
                bestScore = score;
                best = o;
            }
        }
        return best;
    }

    /** Collects, for one sample row, the x positions where map lines cross that row (sorted). */
    private static void scanline(DoomMap map, double py, int row, double[][] crossOut, int[][] linesOut) {
        int count = 0;
        double[] xs = new double[map.lines.length];
        int[] ids = new int[map.lines.length];
        for (int i = 0; i < map.lines.length; i++) {
            DoomMap.Line l = map.lines[i];
            double y1 = map.vy[l.v1], y2 = map.vy[l.v2];
            if ((y1 > py) == (y2 > py)) continue;
            double x1 = map.vx[l.v1], x2 = map.vx[l.v2];
            xs[count] = x1 + (py - y1) * (x2 - x1) / (y2 - y1);
            ids[count] = i;
            count++;
        }
        Integer[] order = new Integer[count];
        for (int i = 0; i < count; i++) order[i] = i;
        final double[] keys = xs;
        Arrays.sort(order, (a, b) -> Double.compare(keys[a], keys[b]));
        crossOut[row] = new double[count];
        linesOut[row] = new int[count];
        for (int i = 0; i < count; i++) {
            crossOut[row][i] = xs[order[i]];
            linesOut[row][i] = ids[order[i]];
        }
    }

    /** Sector containing (px, py): the first line crossed going east, and which side of it we are on. */
    private static int sectorAt(DoomMap map, double px, int unused, double[] cross, int[] lines, double py) {
        int lo = 0, hi = cross.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (cross[mid] <= px) lo = mid + 1; else hi = mid;
        }
        if (lo >= cross.length) return -1;
        DoomMap.Line l = map.lines[lines[lo]];
        double x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
        double side = (x2 - x1) * (py - y1) - (y2 - y1) * (px - x1);
        // Negative = right of v1->v2 = the line's front side.
        return side < 0 ? map.sectorOf(l.front) : map.sectorOf(l.back);
    }

    /** Sector containing one Doom map point (builds a one-off scanline). */
    static int sectorAtPoint(DoomMap map, double x, double y) {
        double[][] cross = new double[1][];
        int[][] ids = new int[1][];
        double py = y - 0.0173;
        scanline(map, py, 0, cross, ids);
        return sectorAt(map, x + 0.0131, 0, cross[0], ids[0], py);
    }

    /** If the open samples fill one half of the tile split along a diagonal, returns that open half. */
    private static Tile.TileSpaceType diagonal(int[][] grid, int n) {
        int nw = 0, nwOpen = 0, se = 0, seOpen = 0, ne = 0, neOpen = 0, sw = 0, swOpen = 0;
        for (int sx = 0; sx < n; sx++) {
            for (int sy = 0; sy < n; sy++) {
                boolean open = grid[sx][sy] >= 0;
                if (sx + sy < n - 1) { nw++; if (open) nwOpen++; }
                if (sx + sy > n - 1) { se++; if (open) seOpen++; }
                if (sx > sy) { ne++; if (open) neOpen++; }
                if (sx < sy) { sw++; if (open) swOpen++; }
            }
        }
        if (filled(seOpen, se) && empty(nwOpen, nw)) return Tile.TileSpaceType.OPEN_SE;
        if (filled(nwOpen, nw) && empty(seOpen, se)) return Tile.TileSpaceType.OPEN_NW;
        if (filled(neOpen, ne) && empty(swOpen, sw)) return Tile.TileSpaceType.OPEN_NE;
        if (filled(swOpen, sw) && empty(neOpen, ne)) return Tile.TileSpaceType.OPEN_SW;
        return null;
    }

    /**
     * A row or column of samples that is all wall, with open samples on both sides of it: a wall crossing
     * the tile from edge to edge.
     */
    private static boolean crossed(int[][] grid, int n) {
        for (int axis = 0; axis < 2; axis++) {
            boolean[] wall = new boolean[n], any = new boolean[n];
            for (int k = 0; k < n; k++) {
                wall[k] = true;
                for (int j = 0; j < n; j++) {
                    boolean open = (axis == 0 ? grid[k][j] : grid[j][k]) >= 0;
                    if (open) { wall[k] = false; any[k] = true; }
                }
            }
            for (int k = 1; k < n - 1; k++) {
                if (!wall[k]) continue;
                boolean before = false, after = false;
                for (int j = 0; j < k; j++) before |= any[j];
                for (int j = k + 1; j < n; j++) after |= any[j];
                if (before && after) return true;
            }
        }
        return false;
    }

    private static boolean filled(int open, int total) {
        return total > 0 && open >= total * 0.85;
    }

    private static boolean empty(int open, int total) {
        return total > 0 && open <= total * 0.15;
    }

    /**
     * Whether a tile's stair samples (the other floors of its run) are a strip along one edge, at most half the
     * tile deep, whose height changes along the edge: the side of a stair running past the tile.
     */
    private static boolean besideStair(int[][] grid, int[] floor, int n, int own, int fMin, int fMax) {
        for (int axis = 0; axis < 2; axis++) {
            for (int side = 0; side < 2; side++) {
                boolean inStrip = true, varies = false, any = false;
                // Per position along the edge: the height seen there (any sample across the strip).
                Integer[] along = new Integer[n];
                for (int a = 0; a < n && inStrip; a++) {
                    for (int b = 0; b < n; b++) {
                        int sx = axis == 0 ? b : a, sy = axis == 0 ? a : b; // axis 0: strip of columns (b across), 1: rows
                        int s = grid[sx][sy];
                        if (s < 0) continue;
                        int f = floor[s];
                        if (f == own || f < fMin || f > fMax) continue;
                        any = true;
                        int depth = side == 0 ? b : n - 1 - b;
                        if (depth >= n / 2) {
                            inStrip = false;
                            break;
                        }
                        if (along[a] == null) along[a] = f;
                    }
                }
                if (!inStrip || !any) continue;
                Integer first = null;
                for (Integer f : along) {
                    if (f == null) continue;
                    if (first == null) first = f;
                    else if (!f.equals(first)) varies = true;
                }
                if (varies) return true;
            }
        }
        return false;
    }

    /**
     * Whether the open tile at (x, y) is a step of a stair that climbs across the given axis: of its two
     * neighbours across it (north and south when {@code alongX}, else east and west), one is lower and one
     * higher, each by at most a Doom step.
     */
    private static boolean climbsAcross(Tile[] tiles, int w, int h, int x, int y, boolean alongX) {
        if (x < 1 || y < 1 || x >= w - 1 || y >= h - 1) return false;
        Tile s = tiles[x + y * w];
        if (s == null || s.blockMotion) return false;
        Tile a = alongX ? tiles[x + (y - 1) * w] : tiles[x - 1 + y * w], b = alongX ? tiles[x + (y + 1) * w] : tiles[x + 1 + y * w];
        if (a == null || b == null || a.blockMotion || b.blockMotion) return false;
        float da = a.floorHeight - s.floorHeight, db = b.floorHeight - s.floorHeight;
        return da * db < 0 && Math.abs(da) > 1e-3 && Math.abs(db) > 1e-3 && Math.max(Math.abs(da), Math.abs(db)) <= 0.5f;
    }

    /** The average of a corner's samples in range: those not in a sill, or failing them, those that are. */
    private static double cornerFloor(int[] samples, int lo, int hi, int fallback) {
        for (int part = 0; part < samples.length; part += 4) {
            double sum = 0;
            int count = 0;
            for (int i = part; i < part + 4; i++) {
                int f = samples[i];
                if (f == Integer.MIN_VALUE || f < lo || f > hi) continue;
                sum += f;
                count++;
            }
            if (count > 0) return sum / count;
        }
        return fallback;
    }

    // ---------------------------------------------------------------- mechanisms

    private static int[] startTile(DoomMap map, Grid g, Raster ras, DoomMap.Thing start) {
        if (start == null) return null;
        int[] t = tileOf(g, start.x, start.y);
        return nearestOpen(ras.tiles, g.w, g.h, t[0], t[1], null);
    }

    /** Lift tiles (with their lowered height) and teleporter sources/destinations for one layout. */
    static Links links(DoomMap map, Grid g, Raster ras, Specials sp, int[] floor, int[] startTile) {
        int w = g.w, h = g.h, u = g.u;
        Links L = new Links();
        L.liftLow = new float[w * h];
        Arrays.fill(L.liftLow, Float.NaN);
        L.teleportTo = new int[w * h];
        Arrays.fill(L.teleportTo, -1);

        for (int tag : sp.lifts.keySet()) {
            List<Integer> tilesOfLift = new ArrayList<>();
            for (int s : sp.sectorsWithTag(tag)) {
                int low = sp.lowestFloorAround(s, floor, true);
                if (low >= floor[s]) continue;
                float lowH = (float) (low / g.v + BASE_HEIGHT);
                for (int i = 0; i < w * h; i++) {
                    if (ras.tileSector[i] == s && ras.tiles[i].tileSpaceType == Tile.TileSpaceType.EMPTY) {
                        L.liftLow[i] = lowH;
                        tilesOfLift.add(i);
                    }
                }
            }
            if (!tilesOfLift.isEmpty()) L.liftTiles.put(tag, tilesOfLift);
        }

        Set<Integer> allSources = new HashSet<>();
        for (Map.Entry<Integer, List<Integer>> e : sp.teleports.entrySet()) {
            int tag = e.getKey();
            DoomMap.Thing dest = teleportDest(map, tag);
            if (dest == null) continue;
            int[] dt = tileOf(g, dest.x, dest.y);
            int[] destTile = nearestOpen(ras.tiles, w, h, dt[0], dt[1], null);
            if (destTile == null) continue;

            Set<Integer> sources = new HashSet<>();
            for (int li : e.getValue()) {
                DoomMap.Line l = map.lines[li];
                double x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
                double len = Math.hypot(x2 - x1, y2 - y1);
                if (len == 0) continue;
                double bx = -(y2 - y1) / len, by = (x2 - x1) / len; // unit normal toward the back (left) side
                int steps = Math.max(1, (int) (len / (u / 8.0)));
                for (int k = 0; k <= steps; k++) {
                    double px = x1 + (x2 - x1) * k / steps + bx * u * 0.3;
                    double py = y1 + (y2 - y1) * k / steps + by * u * 0.3;
                    int[] t = tileOf(g, px, py);
                    if (t[0] < 0 || t[1] < 0 || t[0] >= w || t[1] >= h) continue;
                    if (ras.tiles[t[0] + t[1] * w] != null) sources.add(t[0] + t[1] * w);
                }
                // A small pad behind the line becomes a teleporter as a whole.
                int pad = map.sectorOf(l.back);
                if (pad >= 0 && ras.sectorTiles[pad] > 0 && ras.sectorTiles[pad] <= 6) {
                    for (int i = 0; i < w * h; i++) if (ras.tileSector[i] == pad) sources.add(i);
                }
            }
            if (startTile != null) sources.remove(startTile[0] + startTile[1] * w);
            if (sources.isEmpty()) continue;
            L.teleportSources.put(tag, new ArrayList<>(sources));
            L.teleportDest.put(tag, new int[] {destTile[0] + destTile[1] * w, dest.angle});
            allSources.addAll(sources);
        }
        // Destinations must not sit on a teleporter tile, or the player would bounce straight back.
        for (Map.Entry<Integer, int[]> e : L.teleportDest.entrySet()) {
            int d = e.getValue()[0];
            if (allSources.contains(d)) {
                int[] moved = nearestOpen(ras.tiles, w, h, d % w, d / w, allSources);
                if (moved != null) e.getValue()[0] = moved[0] + moved[1] * w;
            }
        }
        for (Map.Entry<Integer, List<Integer>> e : L.teleportSources.entrySet()) {
            int dest = L.teleportDest.get(e.getKey())[0];
            for (int i : e.getValue()) L.teleportTo[i] = dest;
        }
        return L;
    }

    /**
     * Where teleport lines with this tag send the player: the thing the line names by ID (maps translated from
     * Hexen-style specials), or as in Doom the first destination thing standing in a sector with the tag.
     */
    static DoomMap.Thing teleportDest(DoomMap map, int tag) {
        DoomMap.Thing byId = map.teleportDests.get(tag);
        if (byId != null) return byId;
        for (DoomMap.Thing t : map.things) {
            if (!HexenSpecials.TELEPORT_DEST_TYPES.contains(t.type) || t.type == 9001 || t.type == 9013) continue;
            int s = sectorAtPoint(map, t.x, t.y);
            if (s >= 0 && map.sectors[s].tag == tag) return t;
        }
        return null;
    }

    private static int reachCount(DoomMap map, Grid g, Raster ras, Specials sp, int[] floor, DoomMap.Thing start) {
        int[] st = startTile(map, g, ras, start);
        if (st == null) return 0;
        Links L = links(map, g, ras, sp, floor, st);
        int c = 0;
        for (boolean b : reachable(ras.tiles, g.w, g.h, st[0], st[1], L)) if (b) c++;
        return c;
    }

    /**
     * How bright a Doom light level (0 to 255) is here, 0 to 1. Doom's levels are far from even steps: 128
     * is a dark room and 192 an ordinary one, so the curve is steep.
     */
    static float brightness(int doomLight) {
        return (float) Math.pow(Math.max(0, Math.min(255, doomLight)) / 255.0, 1.7);
    }

    /**
     * Lights the level. {@code Options.lighting} picks how:
     *
     * "pools" (the default) is light with a source, as Delver's own levels have it, steered by Doom's
     * sector light levels:
     * - a dim warm fill, a light on every fourth tile at about half its sector's brightness, so a dark
     *   sector is dark and a bright one brighter, but nothing is evenly lit; the brightest sectors are
     *   softened (see {@link #poolsBrightness}), and under light panels the fill is halved and takes the
     *   panels' colour, as their light is theirs;
     * - a bright light under every ceiling that is a light in Doom (its flat is a light panel), so those
     *   throw pools of light with shadow between them, in the panel's own colour where Doom's pictures are
     *   drawn (see {@link Art#lightColour}), else white; every strip of panels gets one, and under a high
     *   ceiling it reaches further, so its pool reaches the floor;
     * - a glow in its own colour over liquids: green over slime, orange over lava, red over blood, blue
     *   over water;
     * - a cool light under open sky.
     * Lamps' own lights (see Things.lampLight) are dimmed in pools too.
     * "sectors" is Doom's light levels alone, a light on every second tile summing to its sector's
     * brightness: faithful, and flat. "even" is that at full brightness everywhere.
     *
     * The game adds lights up, so each light gets a share of what its spot should receive (see the
     * numbers below). A sector whose light blinks, strobes, glows or flickers in Doom gets the game's
     * animated light for its fill (a DynamicLight; worked out every frame, so only those sectors have them).
     */
    /**
     * The id every fill light is given: light standing in for Doom's sector brightness, with no source of
     * its own. Delver makes nothing of it (no trigger uses it); Delver HD, if it is there, casts no shadows
     * from these and keeps its shadows and relief for the lights that come from somewhere (light panels,
     * lamps, torches, liquids).
     */
    static final String FILL_ID = "hd-fill";

    /** The light under a white light panel, its brightest channel 1 (see {@link Art#lightColour}). */
    private static final float[] PANEL_WHITE = {1f, 0.95f, 0.85f};

    /**
     * How strong a lamp's or torch's light is in pools (see Things.lampLight); 1 in the others. A little under
     * full, as Delver's own torches are: six at full washed E1M1's exit room out. Delver HD, if it is there,
     * lights Doom's lamps its own way and takes these lights over (it finds them by LAMP_ID), so they never
     * add to its own: Doom Delver is whole by itself, and Delver HD builds on it.
     */
    static final float LAMP_POOLS = 0.6f;

    /**
     * The id of the light over lava, which Delver HD (lighting lava its own way, pulsing with its cracks)
     * takes over as it does lamps' lights. Delver makes nothing of it.
     */
    static final String LAVA_ID = "hd-lava";

    /**
     * In pools, the share of the fill a sector under a light panel keeps, in the panel's colour: its light
     * comes from the panels, so the fill only keeps the shadow between them from going black.
     */
    private static final float PANEL_FILL = 0.5f;

    /**
     * In pools, a sector's brightness with its top half softened (half and below are kept, full is 0.8),
     * so Doom's brightest rooms stay moody and a dark sector is as dark as ever.
     */
    static float poolsBrightness(float b) {
        return b <= 0.5f ? b : 0.5f + (b - 0.5f) * 0.6f;
    }

    private static void addLights(DoomMap map, Raster ras, Level level, Options o, Result r, int w, int h) {
        if (o.lightSpacing <= 0) return;
        boolean pools = "pools".equals(o.lighting), even = "even".equals(o.lighting);
        // Fill: spacing and range, and the share each light gets. About 1.45 lights' worth reaches every
        // point with pools' spacing of 4 and range of 4.5 tiles, and 1.7 with the others' 2 and 2.4.
        int sp = pools ? Math.max(o.lightSpacing, 4) : o.lightSpacing;
        float range = pools ? sp * 1.125f : sp * 1.2f;
        float share = pools ? 0.55f / 1.45f : 0.6f;
        for (int ty = sp / 2; ty < h; ty += sp) {
            for (int tx = sp / 2; tx < w; tx += sp) {
                Tile t = ras.tiles[tx + ty * w];
                int s = ras.tileSector[tx + ty * w];
                if (t == null || s < 0 || t.tileSpaceType != Tile.TileSpaceType.EMPTY) continue;
                DoomMap.Sector sec = map.sectors[s];
                float b = even ? 1f : brightness(sec.light);
                float k = (pools ? poolsBrightness(b) : b) * share;
                float red = pools ? 1f : 0.85f, green = pools ? 0.9f : 0.8f, blue = pools ? 0.76f : 0.75f;
                if (pools && isPanel(sec)) {
                    float[] c = panelColour(sec, o);
                    k *= PANEL_FILL;
                    red = c[0];
                    green = c[1];
                    blue = c[2];
                }
                if (k <= 0.02f) continue;
                // Entity z is world height + 0.5 (the game places the player at floorHeight + 0.5).
                float x = tx + 0.5f, y = ty + 0.5f, z = Math.min(t.floorHeight + 1.2f, t.ceilHeight + 0.4f);
                com.interrupt.dungeoneer.entities.DynamicLight.LightType effect = lightEffect(sec.special);
                if (effect != null) {
                    com.interrupt.dungeoneer.entities.DynamicLight d = new com.interrupt.dungeoneer.entities.DynamicLight(
                            x, y, z, range, new com.badlogic.gdx.math.Vector3(red * k, green * k, blue * k));
                    d.lightType = effect;
                    level.entities.add(d);
                    r.animatedLights++;
                } else {
                    Light fill = HubBuilder.light(x, y, z, new Color(red * k, green * k, blue * k, 1f), range);
                    fill.id = FILL_ID;
                    level.entities.add(fill);
                }
                r.lights++;
            }
        }
        if (!pools) return;

        // Light panels: one on every second tile each way, and one on any panel tile with none beside it, so
        // a strip of panels one tile wide on an odd row or column (E1M1's computer room) is lit too.
        boolean[] panelLight = new boolean[w * h];
        for (int pass = 0; pass < 2; pass++) {
            for (int ty = 0; ty < h; ty++) {
                for (int tx = 0; tx < w; tx++) {
                    Tile t = ras.tiles[tx + ty * w];
                    int s = ras.tileSector[tx + ty * w];
                    if (t == null || s < 0 || t.blockMotion || !isPanel(map.sectors[s])) continue;
                    if (pass == 0) {
                        panelLight[tx + ty * w] = tx % 2 == 0 && ty % 2 == 0;
                        continue;
                    }
                    boolean near = false;
                    for (int dy = -1; dy <= 1 && !near; dy++) {
                        for (int dx = -1; dx <= 1 && !near; dx++) {
                            int nx = tx + dx, ny = ty + dy;
                            near = nx >= 0 && ny >= 0 && nx < w && ny < h && panelLight[nx + ny * w];
                        }
                    }
                    if (!near) panelLight[tx + ty * w] = true;
                }
            }
        }

        // Sources: one per tile on a coarser grid of their own, each placed where its light comes from.
        for (int ty = 0; ty < h; ty++) {
            for (int tx = 0; tx < w; tx++) {
                Tile t = ras.tiles[tx + ty * w];
                int s = ras.tileSector[tx + ty * w];
                if (t == null || s < 0 || t.blockMotion) continue;
                DoomMap.Sector sec = map.sectors[s];
                float x = tx + 0.5f, y = ty + 0.5f;
                Textures.Liquid liquid = Textures.liquid(sec.floorFlat);
                boolean sky = Textures.isSky(sec.ceilingFlat);
                if (panelLight[tx + ty * w]) {
                    float k = 0.45f + 0.45f * brightness(sec.light);
                    float[] c = panelColour(sec, o);
                    // Under a high ceiling the light reaches further, so its pool still reaches the floor.
                    float reach = Math.max(3.2f, t.ceilHeight - t.floorHeight + 1.8f);
                    level.entities.add(HubBuilder.light(x, y, t.ceilHeight + 0.5f - 0.25f, new Color(c[0] * k, c[1] * k, c[2] * k, 1f), reach));
                    r.lights++;
                    r.sourceLights++;
                } else if (liquid != Textures.Liquid.NONE && tx % 3 == 1 && ty % 3 == 1) {
                    Color c = liquid == Textures.Liquid.SLIME ? new Color(0.16f, 0.5f, 0.1f, 1f)
                            : liquid == Textures.Liquid.LAVA ? new Color(0.75f, 0.32f, 0.06f, 1f)
                            : liquid == Textures.Liquid.BLOOD ? new Color(0.4f, 0.05f, 0.05f, 1f)
                            : new Color(0.1f, 0.22f, 0.5f, 1f);
                    com.interrupt.dungeoneer.entities.Entity glow = HubBuilder.light(x, y, t.floorHeight + 0.5f + 0.35f, c, 2.8f);
                    if (liquid == Textures.Liquid.LAVA) glow.id = LAVA_ID;
                    level.entities.add(glow);
                    r.lights++;
                    r.sourceLights++;
                } else if (sky && tx % 4 == 2 && ty % 4 == 2) {
                    level.entities.add(HubBuilder.light(x, y, t.floorHeight + 0.5f + 2.2f, new Color(0.26f, 0.3f, 0.46f, 1f), 5f));
                    r.lights++;
                    r.sourceLights++;
                }
            }
        }
    }

    /** Whether a sector's ceiling is a light in Doom: one of its light panels, not open sky. */
    private static boolean isPanel(DoomMap.Sector sec) {
        return !Textures.isSky(sec.ceilingFlat) && Textures.flat(sec.ceilingFlat, false) == Textures.LIGHT_PANEL;
    }

    /**
     * The colour of a light panel's light: its own where Doom's pictures are drawn (TLITE6_5's red bulbs
     * light red), otherwise, and for white panels, white.
     */
    private static float[] panelColour(DoomMap.Sector sec, Options o) {
        float[] c = o.art == null ? null : o.art.lightColour(sec.ceilingFlat);
        return c == null ? PANEL_WHITE : c;
    }

    /**
     * The game's animated light for a Doom sector special, or null: a random blink or flicker (1, 17) is a
     * torch's flicker, a strobe (2, 3, 4, 12, 13) a fast pulse, and a glow (8) a slow one. Boom's
     * generalised sector types carry the same numbers in their low five bits.
     */
    private static com.interrupt.dungeoneer.entities.DynamicLight.LightType lightEffect(int special) {
        switch (special & 31) {
            case 1: case 17: return com.interrupt.dungeoneer.entities.DynamicLight.LightType.torch;
            case 2: case 3: case 4: case 12: case 13: return com.interrupt.dungeoneer.entities.DynamicLight.LightType.sin_fast;
            case 8: return com.interrupt.dungeoneer.entities.DynamicLight.LightType.sin_slow;
            default: return null;
        }
    }

    private static void addTeleporters(Level level, Grid g, Raster ras, Links L, boolean[] reserved, Result r) {
        int w = g.w;
        for (Map.Entry<Integer, List<Integer>> e : L.teleportSources.entrySet()) {
            int tag = e.getKey();
            int[] dest = L.teleportDest.get(tag);
            String id = "tele_" + tag;
            Tile dt = ras.tiles[dest[0]];
            WarpMarker marker = new WarpMarker();
            marker.id = id;
            marker.x = dest[0] % w + 0.5f;
            marker.y = dest[0] / w + 0.5f;
            marker.z = dt.floorHeight + 0.5f;
            marker.rotation.z = dest[1]; // the player faces rotation.z + 90 in Delver's frame, Doom's angle here
            level.entities.add(marker);
            for (int i : e.getValue()) {
                Tile t = ras.tiles[i];
                TeleportArea area = new TeleportArea();
                area.x = i % w + 0.5f;
                area.y = i / w + 0.5f;
                area.z = t.floorHeight + 0.3f;
                area.collision.set(0.3f, 0.3f, 1.5f);
                area.toWarpMarkerId = id;
                area.preserveOffset = false;
                area.doTeleportEffect = true;
                level.entities.add(area);
                reserved[i] = true;
                r.teleportTiles++;
            }
            r.teleporters++;
        }
    }

    private static void addLifts(DoomMap map, Level level, Grid g, Raster ras, Specials sp, Links L, boolean[] reserved, Result r) {
        int w = g.w, h = g.h;
        for (Map.Entry<Integer, List<Integer>> e : L.liftTiles.entrySet()) {
            int tag = e.getKey();
            boolean fast = Boolean.TRUE.equals(sp.lifts.get(tag));
            String id = "lift_" + tag;
            // A perpetual platform that starts at the top: reached and started like a lift, but its floor is
            // a column of blocks over a tile that stays at the bottom (see Fixtures.addBlocks).
            boolean perpetual = sp.perpetual.contains(tag);
            // Doom lifts move 140 units/s (280 when blazing).
            float speed = fast ? 0.7f : 0.35f;
            int firstTile = e.getValue().get(0);
            float maxTravel = 0, lowest = Float.MAX_VALUE, highest = -Float.MAX_VALUE;
            Set<Integer> liftSet = new HashSet<>(e.getValue());
            for (int i : e.getValue()) {
                Tile t = ras.tiles[i];
                float low = L.liftLow[i];
                maxTravel = Math.max(maxTravel, t.floorHeight - low);
                lowest = Math.min(lowest, low);
                highest = Math.max(highest, t.floorHeight);
                reserved[i] = true;
                if (perpetual) {
                    Fixtures.addBlocks(level, id, i % w + 0.5f, i / w + 0.5f, t.floorHeight, false,
                            -(t.floorHeight - low - Fixtures.BLOCK_REST), Fixtures.CRUSH_SPEED, 3f, 1);
                    t.floorHeight = low;
                    continue;
                }
                TriggeredElevator lift = new TriggeredElevator();
                lift.id = id;
                lift.x = i % w + 0.5f;
                lift.y = i / w + 0.5f;
                lift.z = t.floorHeight + 0.5f;
                lift.collision.set(0.45f, 0.45f, 0.6f);
                lift.moveAmount = low - t.floorHeight;
                lift.moveSpeed = speed;
                lift.endWaitTime = 180f; // Doom lifts wait 3 seconds at the bottom
                lift.returnType = TriggeredElevator.ReturnType.AUTO;
                lift.elevatorType = TriggeredElevator.ElevatorType.FLOOR;
                level.entities.add(lift);
            }
            // Touch triggers on the lift and the tiles around it start every tile of the lift together.
            float frames = maxTravel / (speed * 0.1f);
            float cycle = 2 * frames + 180f;
            Set<Integer> touch = new HashSet<>(liftSet);
            for (int i : e.getValue()) {
                int x = i % w, y = i / w;
                int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int[] d : dirs) {
                    int nx = x + d[0], ny = y + d[1];
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    if (ras.tiles[nx + ny * w] != null) touch.add(nx + ny * w);
                }
            }
            for (int i : touch) {
                Trigger t = new Trigger();
                t.x = i % w + 0.5f;
                t.y = i / w + 0.5f;
                t.z = lowest + 0.3f;
                t.collision.set(0.45f, 0.45f, (highest - lowest) + 1.5f);
                t.triggerType = Trigger.TriggerType.PLAYER_TOUCHED;
                t.triggersId = id;
                t.triggerResets = !perpetual; // a perpetual platform is started once and never needs it again
                t.triggerResetTime = cycle + 150f;
                level.entities.add(t);
            }
            if (perpetual) {
                r.stopLines += Fixtures.addStop(map, g, ras, level, tag, Specials.PERPETUAL_STOP, id,
                        firstTile % w + 0.5f, firstTile / w + 0.5f, lowest);
                r.perpetualPlatforms++;
            }
            r.lifts++;
            r.liftTiles += e.getValue().size();
        }
    }

    private static void addExits(DoomMap map, Level level, Grid g, Raster ras, Specials sp, boolean[] reserved, Result r, Options o) {
        int w = g.w, h = g.h, u = g.u;
        Set<Integer> placed = new HashSet<>();
        for (int li : sp.exitSwitches) {
            // A switch: put a "use" box on the tile in front of the switch line.
            DoomMap.Line l = map.lines[li];
            double x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
            double len = Math.hypot(x2 - x1, y2 - y1);
            if (len == 0) continue;
            double fx = (y2 - y1) / len, fy = -(x2 - x1) / len; // unit normal toward the front (right) side
            int[] t = tileOf(g, (x1 + x2) / 2 + fx * u * 0.35, (y1 + y2) / 2 + fy * u * 0.35);
            int[] at = nearestOpen(ras.tiles, w, h, t[0], t[1], null);
            if (at == null || !placed.add(at[0] + at[1] * w)) continue;
            level.entities.add(exitWarp(at[0], at[1], ras.tiles[at[0] + at[1] * w].floorHeight, Trigger.TriggerType.USE, l.special, o, r));
            reserved[at[0] + at[1] * w] = true;
            r.exits++;
        }
        for (int li : sp.exitLines) {
            // A walk-over exit: touch boxes on every tile the line crosses.
            DoomMap.Line l = map.lines[li];
            double x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
            int steps = Math.max(1, (int) (Math.hypot(x2 - x1, y2 - y1) / (u / 8.0)));
            for (int k = 0; k <= steps; k++) {
                int[] t = tileOf(g, x1 + (x2 - x1) * k / steps, y1 + (y2 - y1) * k / steps);
                if (t[0] < 0 || t[1] < 0 || t[0] >= w || t[1] >= h) continue;
                int i = t[0] + t[1] * w;
                if (ras.tiles[i] == null || !placed.add(i)) continue;
                level.entities.add(exitWarp(t[0], t[1], ras.tiles[i].floorHeight, Trigger.TriggerType.PLAYER_TOUCHED, l.special, o, r));
                reserved[i] = true;
            }
            r.exits++;
        }
    }

    /**
     * An exit. It always leaves for the map selector, the level this one was entered from; an exit with a
     * next map arrives there on a marker that sends the player straight on (see {@link HubBuilder}).
     * Warping from map to map instead would stack the levels, and every "back" would lead to the map before.
     */
    static TriggeredWarp exitWarp(int x, int y, float floorHeight, Trigger.TriggerType type, int special, Options o, Result r) {
        TriggeredWarp warp = HubBuilder.returnWarp(x + 0.5f, y + 0.5f, floorHeight);
        warp.useVerb = "EXIT TO";
        boolean secret = special == 51 || special == 124;
        String marker = secret ? o.secretMarker : o.nextMarker;
        if (marker != null) {
            warp.toWarpMarkerId = marker;
            warp.levelName = secret ? o.secretName : o.nextName;
            r.exitsToNextMap++;
        }
        warp.triggerType = type;
        if (type != Trigger.TriggerType.USE) {
            // Touch triggers need no crosshair pick, so they stay non-solid.
            warp.isSolid = false;
            warp.ignorePlayerCollision = false;
            warp.z = floorHeight + 0.3f;
            warp.collision.set(0.35f, 0.35f, 1.5f);
        }
        return warp;
    }

    /**
     * Puts a "BACK TO MAP SELECT" exit warp and sign on an open tile next to the start, preferring the
     * tile behind the direction the player faces. The sign is turned to be read from the start tile.
     */
    static void addReturnPortal(Level level, Tile[] tiles, boolean[] reserved, int w, int h, int sx, int sy, int doomAngle, Result r) {
        Tile startTile = tiles[sx + sy * w];
        double a = Math.toRadians(doomAngle);
        double fx = Math.cos(a), fy = -Math.sin(a); // facing, in tile coordinates (y grows southward)
        int bestX = -1, bestY = -1;
        double bestScore = -Double.MAX_VALUE;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dy == 0) continue;
                int x = sx + dx, y = sy + dy;
                if (x < 0 || y < 0 || x >= w || y >= h) continue;
                Tile t = tiles[x + y * w];
                if (t == null || t.tileSpaceType != Tile.TileSpaceType.EMPTY || reserved[x + y * w]) continue;
                if (Math.abs(t.floorHeight - startTile.floorHeight) > STEP_UP) continue;
                if (t.ceilHeight - t.floorHeight < 0.8f) continue; // room for the player and the sign
                double score = -(dx * fx + dy * fy) - (dx != 0 && dy != 0 ? 0.3 : 0); // behind, and prefer straight neighbours
                if (score > bestScore) {
                    bestScore = score;
                    bestX = x;
                    bestY = y;
                }
            }
        }
        if (bestX < 0) {
            r.notes += "No room next to the start for a return portal.\n";
            return;
        }
        Tile t = tiles[bestX + bestY * w];
        level.entities.add(HubBuilder.returnWarp(bestX + 0.5f, bestY + 0.5f, t.floorHeight));
        int ddx = sx - bestX, ddy = sy - bestY; // direction from the sign toward the start tile
        int rot = Math.abs(ddx) > Math.abs(ddy) ? (ddx > 0 ? 90 : 270) : (ddy > 0 ? 0 : 180);
        // The sign hangs above head height, or just under a low ceiling.
        float signUp = Math.min(1.15f, t.ceilHeight - t.floorHeight - 0.1f);
        level.entities.add(HubBuilder.sign("BACK TO\\nMAP SELECT", bestX + 0.5f, bestY + 0.5f, t.floorHeight + signUp, rot,
                new Color(1f, 0.9f, 0.5f, 1f), 0.7f));
        level.entities.add(HubBuilder.light(bestX + 0.5f, bestY + 0.5f, t.floorHeight + signUp - 0.05f, new Color(1f, 0.85f, 0.5f, 1f), 1.6f));
        reserved[bestX + bestY * w] = true;
        r.returnPortalX = bestX;
        r.returnPortalY = bestY;
    }

    // ---------------------------------------------------------------- reachability

    /** Floor height at the middle of one tile edge (dx/dy = direction of the neighbour), slopes included. */
    private static float edgeHeight(Tile t, int dx, int dy) {
        float ne = t.slopeNE, nw = t.slopeNW, se = t.slopeSE, sw = t.slopeSW; // local (0,0), (1,0), (0,1), (1,1)
        float s;
        if (dx == 1) s = (nw + sw) / 2;
        else if (dx == -1) s = (ne + se) / 2;
        else if (dy == 1) s = (se + sw) / 2;
        else s = (ne + nw) / 2;
        return t.floorHeight + s;
    }

    private static boolean canStep(Tile a, Tile b, float from, float to) {
        if (to - from > STEP_UP) return false;
        if (b.ceilHeight - to < PLAYER_HEIGHT) return false;
        return Math.min(a.ceilHeight, b.ceilHeight) - Math.max(from, to) >= PLAYER_HEIGHT;
    }

    /** Flood fill from the start: walking (drops allowed), riding lifts both ways, and teleporting. */
    /**
     * The tiles a Doom player can reach: tiles of Doom-reachable sectors whose own part of the sector joins the
     * start in Doom. Doom's space is walked on a grid of points a quarter of a tile apart, from the start and on
     * from each teleporter whose line has a reached point in front of it, through points inside Doom-reachable
     * sectors at any height (doomReachableSectors has decided the heights). So a part of a sector walled off
     * from the rest (a monster closet whose floor is the arena's sector) doesn't count, but a way the tile grid
     * loses still does.
     */
    static boolean[] doomTiles(DoomMap map, Grid g, Tile[] tiles, int[] tileSector, boolean[] doomSectors, Specials sp,
                               DoomMap.Thing start) {
        int k = 4, w = g.w, h = g.h, sw = w * k, sh = h * k;
        double step = g.u / (double) k;
        int[] at = new int[sw * sh];
        double[][] cross = new double[1][];
        int[][] ids = new int[1][];
        for (int sy = 0; sy < sh; sy++) {
            double py = g.maxY - ((sy + 0.5) / k - 1) * g.u - 0.0173;
            scanline(map, py, 0, cross, ids);
            for (int sx = 0; sx < sw; sx++) {
                double px = g.minX + ((sx + 0.5) / k - 1) * g.u + 0.0131;
                int s = sectorAt(map, px, 0, cross[0], ids[0], py);
                at[sx + sy * sw] = s >= 0 && doomSectors[s] ? s : -1;
            }
        }
        boolean[] seen = new boolean[sw * sh];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        java.util.function.BiConsumer<Double, Double> seed = (x, y) -> {
            int sx = (int) Math.floor((x - g.minX) / step) + k, sy = (int) Math.floor((g.maxY - y) / step) + k;
            if (sx < 0 || sy < 0 || sx >= sw || sy >= sh) return;
            int i = sx + sy * sw;
            if (at[i] < 0 || seen[i]) return;
            seen[i] = true;
            queue.add(i);
        };
        seed.accept((double) start.x, (double) start.y);
        Set<Integer> usedTags = new HashSet<>();
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            while (!queue.isEmpty()) {
                int i = queue.poll();
                int x = i % sw, y = i / sw;
                for (int[] d : dirs) {
                    int nx = x + d[0], ny = y + d[1];
                    if (nx < 0 || ny < 0 || nx >= sw || ny >= sh) continue;
                    int j = nx + ny * sw;
                    if (seen[j] || at[j] < 0) continue;
                    seen[j] = true;
                    queue.add(j);
                }
            }
            // Teleporters whose line has a reached point just in front of it send the player on.
            for (Map.Entry<Integer, List<Integer>> e : sp.teleports.entrySet()) {
                if (usedTags.contains(e.getKey())) continue;
                DoomMap.Thing dest = teleportDest(map, e.getKey());
                if (dest == null) continue;
                for (int li : e.getValue()) {
                    DoomMap.Line l = map.lines[li];
                    double x1 = map.vx[l.v1], y1 = map.vy[l.v1], x2 = map.vx[l.v2], y2 = map.vy[l.v2];
                    double len = Math.hypot(x2 - x1, y2 - y1);
                    if (len == 0) continue;
                    double fx = (y2 - y1) / len, fy = -(x2 - x1) / len; // toward the front (right) side
                    boolean hit = false;
                    for (int t = 0; t <= 8 && !hit; t++) {
                        double px = x1 + (x2 - x1) * t / 8 + fx * step, py = y1 + (y2 - y1) * t / 8 + fy * step;
                        int sx = (int) Math.floor((px - g.minX) / step) + k, sy = (int) Math.floor((g.maxY - py) / step) + k;
                        hit = sx >= 0 && sy >= 0 && sx < sw && sy < sh && seen[sx + sy * sw];
                    }
                    if (!hit) continue;
                    usedTags.add(e.getKey());
                    seed.accept((double) dest.x, (double) dest.y);
                    break;
                }
            }
        }
        boolean[] mask = new boolean[w * h];
        for (int sy = 0; sy < sh; sy++) {
            for (int sx = 0; sx < sw; sx++) {
                if (!seen[sx + sy * sw]) continue;
                int i = sx / k + (sy / k) * w;
                if (tiles[i] != null && tileSector[i] >= 0 && doomSectors[tileSector[i]]) mask[i] = true;
            }
        }
        return mask;
    }

    static boolean[] reachable(Tile[] tiles, int w, int h, int sx, int sy, Links L) {
        boolean[] seen = new boolean[w * h];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        seen[sx + sy * w] = true;
        queue.add(sx + sy * w);
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            int i = queue.poll();
            Tile a = tiles[i];
            if (L != null && L.teleportTo[i] >= 0 && !seen[L.teleportTo[i]]) {
                seen[L.teleportTo[i]] = true;
                queue.add(L.teleportTo[i]);
            }
            int x = i % w, y = i / w;
            for (int[] d : dirs) {
                int nx = x + d[0], ny = y + d[1];
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                int j = nx + ny * w;
                Tile b = tiles[j];
                if (seen[j] || b == null) continue;
                float fromEdge = edgeHeight(a, d[0], d[1]), toEdge = edgeHeight(b, -d[0], -d[1]);
                boolean ok = canStep(a, b, fromEdge, toEdge);
                if (!ok && L != null) {
                    float aLow = L.liftLow[i], bLow = L.liftLow[j];
                    if (!Float.isNaN(aLow)) ok = canStep(a, b, aLow, toEdge) || (!Float.isNaN(bLow) && canStep(a, b, aLow, bLow));
                    if (!ok && !Float.isNaN(bLow)) ok = canStep(a, b, fromEdge, bLow);
                }
                if (!ok) continue;
                seen[j] = true;
                queue.add(j);
            }
        }
        return seen;
    }

    /**
     * Sectors a Doom player could reach from the start sector: 24-unit steps, a 56-unit-tall player,
     * impassable lines block, lifts at both heights, and teleport lines crossed from their front side.
     */
    private static boolean[] doomReachableSectors(DoomMap map, Specials sp, int[] floor, int[] ceil, int[] liftLow, DoomMap.Thing start) {
        int n = map.sectors.length;
        boolean[] seen = new boolean[n];
        if (start == null) return seen;
        int s0 = sectorAtPoint(map, start.x, start.y);
        if (s0 < 0) return seen;
        Map<Integer, Integer> teleDest = new java.util.HashMap<>();
        for (int tag : sp.teleports.keySet()) {
            DoomMap.Thing t = teleportDest(map, tag);
            int s = t == null ? -1 : sectorAtPoint(map, t.x, t.y);
            if (s >= 0) teleDest.put(tag, s);
        }
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        seen[s0] = true;
        queue.add(s0);
        while (!queue.isEmpty()) {
            int s = queue.poll();
            for (int li : sp.sectorLines[s]) {
                DoomMap.Line l = map.lines[li];
                int front = map.sectorOf(l.front), back = map.sectorOf(l.back);
                if (Specials.TELEPORT.contains(l.special) && front == s && teleDest.containsKey(l.tag)) {
                    int d = teleDest.get(l.tag);
                    if (!seen[d]) { seen[d] = true; queue.add(d); }
                }
                if (front < 0 || back < 0 || (l.flags & 1) != 0) continue; // one-sided or impassable
                int other = front == s ? back : front;
                if (seen[other] || !doomCanStep(s, other, floor, ceil, liftLow)) continue;
                seen[other] = true;
                queue.add(other);
            }
        }
        return seen;
    }

    private static boolean doomCanStep(int a, int b, int[] floor, int[] ceil, int[] liftLow) {
        int[] fa = liftLow[a] < floor[a] ? new int[] {floor[a], liftLow[a]} : new int[] {floor[a]};
        int[] fb = liftLow[b] < floor[b] ? new int[] {floor[b], liftLow[b]} : new int[] {floor[b]};
        for (int x : fa) {
            for (int y : fb) {
                if (y - x <= DOOM_STEP && ceil[b] - y >= 56 && Math.min(ceil[a], ceil[b]) - Math.max(x, y) >= 56) return true;
            }
        }
        return false;
    }

    /** Classifies every edge from a reachable tile into an unreachable open tile. */
    private static void classifyBlockers(Result r, Tile[] tiles, int w, int h, Links L) {
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int i = 0; i < w * h; i++) {
            if (!r.reachableMask[i]) continue;
            int x = i % w, y = i / w;
            for (int[] dd : dirs) {
                int nx = x + dd[0], ny = y + dd[1];
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                int j = nx + ny * w;
                if (tiles[j] == null || r.reachableMask[j]) continue;
                float rise = edgeHeight(tiles[j], -dd[0], -dd[1]) - edgeHeight(tiles[i], dd[0], dd[1]);
                String why;
                if (tiles[j].ceilHeight - tiles[j].floorHeight < PLAYER_HEIGHT) why = "too low to stand in";
                else if (rise > STEP_UP) why = String.format("step up %3d units", Math.round(rise * r.heightUnitsPerTile / 8f) * 8);
                else why = "low headroom at edge";
                r.blockers.merge(why, 1, Integer::sum);
            }
        }
    }

    /**
     * Doom's boss deaths ({@link Specials.BossAction}): a counter per kind of boss sets off its floors, the
     * level's end or its doors once as many of them have died as were placed. Floors that couldn't be made
     * to move already stand where the death would leave them; doors that couldn't be built leave the way open.
     */
    private static void addBossDeaths(DoomMap map, Specials sp, Grid g, Raster ras, Level level, boolean[] reserved, int[] startTile,
                                      List<Fixtures.DoorSet> doorSets, Options o, Result r) {
        Tile[] tiles = ras.tiles;
        int w = g.w;
        float floorZ = tiles[startTile[0] + startTile[1] * w].floorHeight;
        float sx = startTile[0] + 0.5f, sy = startTile[1] + 0.5f, sz = floorZ + 0.5f;
        TriggeredWarp exit = null;
        for (Specials.BossAction a : sp.bossActions) {
            Integer placed = r.thingCounts.get(a.doomName);
            int count = placed == null ? 0 : placed;
            String target = null, why = null;
            if (a.floor != null) {
                target = r.bossTargets.get(a.floor.special);
                if (target == null) {
                    why = !r.floorChangesApplied.contains(a.floor.toString())
                            ? "its floors wouldn't move (a rise by texture needs the WAD with the textures' sizes)"
                            : "its floors can't move here (diagonal or sloped tiles, or another mechanism), so they start as it would leave them";
                }
            }
            if (count == 0) {
                why = "no " + a.doomName + " could be placed";
            } else if (a.exit) {
                if (exit == null) {
                    // The level ends: a way out that nothing but the counter can use.
                    exit = exitWarp(startTile[0], startTile[1], floorZ, Trigger.TriggerType.USE, 11, o, r);
                    exit.id = "boss-exit";
                    exit.isSolid = false;
                    level.entities.add(exit);
                }
                target = exit.id;
            } else if (a.doorTag != 0) {
                target = Fixtures.lockBossDoors(map, doorSets, a.doorTag);
                if (target == null) target = Fixtures.bossWall(map, g, ras, level, reserved, r, a.doorTag);
                if (target == null) why = "the doors tagged " + a.doorTag + " couldn't be built here, so the way is open";
            }
            if (why != null) {
                // A floor move made to wait for this death would never happen: it happens as the level starts.
                if (target != null && a.floor != null) Fixtures.fireAtStart(level, target, sx, sy, sz);
                r.bossNote += "the " + a.doomName + "'s death can't act: " + why + "\n";
                continue;
            }
            if (r.bossMarkers.contains(a.type)) {
                Fixtures.addBossMarkers(level, a.trigger, count, target, sx, sy, sz);
            } else {
                Fixtures.addBossDeath(level, a.trigger, count, target, sx, sy, sz);
            }
            r.bossNote += "when all " + count + " " + a.doomName + "(s) are dead: " + a.does()
                    + (r.bossMarkers.contains(a.type) ? "" : " (counted by a trigger: deaths that come together count once)") + "\n";
        }
    }

    /** The things of a Doom type that a conversion at this skill places (before any are lost to walls). */
    static int countThings(DoomMap map, int type, Options o) {
        int skillBit = o.skill <= 1 ? 1 : o.skill >= 3 ? 4 : 2, n = 0;
        for (DoomMap.Thing t : map.things) if (t.type == type && (t.flags & 16) == 0 && (t.flags & skillBit) != 0) n++;
        return n;
    }

    // ---------------------------------------------------------------- helpers

    static Set<Integer> doorSectors(DoomMap map) {
        Set<Integer> tags = new HashSet<>();
        Set<Integer> doors = new HashSet<>();
        for (DoomMap.Line l : map.lines) {
            if (MANUAL_DOORS.contains(l.special) && map.sectorOf(l.back) >= 0) doors.add(map.sectorOf(l.back));
            if (REMOTE_DOORS.contains(l.special) && l.tag != 0) tags.add(l.tag);
        }
        int bossDoor = Specials.bossDoorTag(map);
        if (bossDoor != 0) tags.add(bossDoor);
        for (int s = 0; s < map.sectors.length; s++) {
            if (tags.contains(map.sectors[s].tag)) doors.add(s);
        }
        return doors;
    }

    // ---------------------------------------------------------------- things

    /**
     * Monsters, weapons, ammo, health, armor, power-ups and barrels (see {@link Things}), for one Doom skill.
     * A thing keeps its exact position unless its tile is a wall or diagonal; then it moves to an open
     * neighbour, or is dropped if there is none. Positions are kept off walls and ledges so the game's
     * spawn checks (which test the monster's whole collision box) succeed.
     */
    private static void addThings(DoomMap map, Grid g, Raster ras, Level level, Options o, Result r, boolean[] reserved, Links links) {
        int w = g.w, h = g.h;
        Map<Integer, int[]> closetExits = new java.util.HashMap<>();
        Set<String> ambushTriggers = new HashSet<>();
        int skillBit = o.skill <= 1 ? 1 : o.skill >= 3 ? 4 : 2;
        // The same map always gets the same kinds of loot; what each spot holds is rolled in game.
        java.util.Random roll = new java.util.Random(w * 7919L + h * 31L + map.sectors.length);
        Map<Integer, Integer> bossNumbers = new HashMap<>();
        for (DoomMap.Thing t : map.things) {
            if (Things.MARKERS.contains(t.type) || Things.editorOnly(t.type)) continue;
            if (Things.KEYS.contains(t.type)) { // placed with the locked doors (see Fixtures), or not needed
                if (!r.keyThingsUsed.contains(t)) r.keysSkipped++;
                continue;
            }
            if (Things.BONUSES.contains(t.type)) { r.bonusesSkipped++; continue; }
            Things.Mapping m = Things.get(t.type);
            if (m == null) {
                r.unmappedThings.merge(t.type, 1, Integer::sum);
                continue;
            }
            if ((t.flags & 16) != 0) { r.thingsMultiplayer++; continue; }
            if ((t.flags & skillBit) == 0) { r.thingsOtherSkill++; continue; }

            double px = (t.x - g.minX) / (double) g.u + 1, py = (g.maxY - t.y) / (double) g.u + 1;
            int tx = (int) Math.floor(px), ty = (int) Math.floor(py);
            if (!standable(ras.tiles, w, h, tx, ty)) {
                int[] near = nearestOpen(ras.tiles, w, h, tx, ty, null);
                if (near == null || Math.max(Math.abs(near[0] - tx), Math.abs(near[1] - ty)) > 1) {
                    r.thingsLost++;
                    continue;
                }
                tx = near[0];
                ty = near[1];
                px = tx + 0.5;
                py = ty + 0.5;
            }
            Tile tile = ras.tiles[tx + ty * w];
            // Doom's own sprite for a decoration, if the player has it: thin, so it fits where a set piece wouldn't.
            Textures.Tex decor = o.sprites == null || m.kind != Things.Kind.DECORATION ? null
                    : m.hangs ? o.sprites.hanging(Things.HANGING_SPRITES.get(t.type)) : o.sprites.big(Things.DECOR_SPRITES.get(t.type));
            if (m.solid) {
                // Solid set pieces never go where the player starts or on a lift, teleporter or exit tile.
                if ((tx == r.startTileX && ty == r.startTileY) || reserved[tx + ty * w]
                        || (tx == r.returnPortalX && ty == r.returnPortalY)) {
                    r.decorationsInTheWay++;
                    continue;
                }
                // Wide ones need open space all round, or they would plug a one-tile corridor.
                if (m.bulky && decor == null && !roomy(ras.tiles, w, h, tx, ty)) {
                    if (m.tight == null) {
                        r.decorationsInTheWay++;
                        continue;
                    }
                    m = m.tight;
                    r.decorationsNarrowed++;
                }
            }
            // A monster shut in a closet whose way out is a teleport line appears at the destination instead.
            String ambush = null;
            if (o.ambushes && links != null && m.kind == Things.Kind.MONSTER && r.reachableMask != null && !r.reachableMask[tx + ty * w]) {
                int[] exit = Fixtures.closetExit(map, g, ras, links, r, tx, ty, closetExits);
                if (exit != null) {
                    tx = exit[0];
                    ty = exit[1];
                    px = tx + 0.5;
                    py = ty + 0.5;
                    tile = ras.tiles[tx + ty * w];
                    ambush = "ambush-" + (tx + ty * w);
                }
            }
            px = keepOffWalls(ras.tiles, w, h, tx, ty, px, true);
            py = keepOffWalls(ras.tiles, w, h, tx, ty, py, false);
            float z = tile.getFloorHeight((float) px, (float) py) + 0.5f;
            if (m.hangs) {
                // From the ceiling, where there is one and the room is tall enough to walk under it.
                DoomMap.Sector over = map.sectors[ras.tileSector[tx + ty * w]];
                if (Textures.isSky(over.ceilingFlat) || tile.ceilHeight - tile.floorHeight < 1.3f) {
                    r.hangingSkipped++;
                    continue;
                }
                z = tile.ceilHeight + 0.5f;
                r.hangingThings++;
            }
            com.interrupt.dungeoneer.entities.Entity made = null;
            // A boss whose death acts in this map stays itself, or the map could not be finished.
            if (o.roguelike && !r.bossTypes.contains(t.type)) made = Things.roguelike(m, roll, (float) px, (float) py, z);
            if (r.bossMarkers.contains(t.type)) made = Things.boss(t.type, bossNumbers.merge(t.type, 1, Integer::sum), (float) px, (float) py, z);
            if (made == null && decor != null) {
                made = Things.sprite(decor, t.type, m.solid, (float) px, (float) py, z);
                com.interrupt.dungeoneer.entities.Entity light = Things.lampLight(t.type, (float) px, (float) py, z,
                        "pools".equals(o.lighting) ? LAMP_POOLS : 1f);
                if (light != null) level.entities.add(light);
            }
            if (made == null) made = m.make((float) px, (float) py, z);
            if (o.soundEntities != null) Sounds.use(made, o.soundEntities, (o.sounds != null && !o.sounds.isEmpty()) || o.monsterSprites);
            if (ambush != null) Fixtures.makeAmbush(level, made, ambush, tx, ty, tile, ambushTriggers, r);
            level.entities.add(made);

            r.things.add(new float[] {(float) px, (float) py, m.kind.ordinal()});
            r.thingCounts.merge(m.doomName, 1, Integer::sum);
            r.kindCounts.merge(m.kind, 1, Integer::sum);
            if (r.reachableMask != null && !r.reachableMask[tx + ty * w]) {
                if (m.kind == Things.Kind.MONSTER) r.monstersUnreachable++;
                else r.itemsUnreachable++;
            }
        }
    }

    /** All eight neighbours can be walked onto from this tile. */
    static boolean roomy(Tile[] tiles, int w, int h, int x, int y) {
        Tile here = tiles[x + y * w];
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if ((dx != 0 || dy != 0) && !walkable(here, tiles, w, h, x + dx, y + dy)) return false;
            }
        }
        return true;
    }

    static boolean standable(Tile[] tiles, int w, int h, int x, int y) {
        if (x < 0 || y < 0 || x >= w || y >= h) return false;
        Tile t = tiles[x + y * w];
        return t != null && !t.blockMotion && t.tileSpaceType == Tile.TileSpaceType.EMPTY;
    }

    /** Clamps one coordinate inside its tile, away from a side that is a wall or a step too tall to walk. */
    private static double keepOffWalls(Tile[] tiles, int w, int h, int tx, int ty, double p, boolean xAxis) {
        final double margin = 0.3, edge = 0.05;
        Tile here = tiles[tx + ty * w];
        int base = xAxis ? tx : ty;
        boolean wallBefore = !walkable(here, tiles, w, h, xAxis ? tx - 1 : tx, xAxis ? ty : ty - 1);
        boolean wallAfter = !walkable(here, tiles, w, h, xAxis ? tx + 1 : tx, xAxis ? ty : ty + 1);
        double lo = base + (wallBefore ? margin : edge), hi = base + 1 - (wallAfter ? margin : edge);
        return Math.max(lo, Math.min(hi, p));
    }

    private static boolean walkable(Tile from, Tile[] tiles, int w, int h, int x, int y) {
        if (!standable(tiles, w, h, x, y)) return false;
        return Math.abs(tiles[x + y * w].floorHeight - from.floorHeight) <= STEP_UP;
    }

    /** Nearest open, non-diagonal tile to (x, y), skipping tiles in {@code avoid}. */
    static int[] nearestOpen(Tile[] tiles, int w, int h, int x, int y, Set<Integer> avoid) {
        for (int radius = 0; radius < Math.max(w, h); radius++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != radius) continue;
                    int cx = x + dx, cy = y + dy;
                    if (cx < 0 || cy < 0 || cx >= w || cy >= h) continue;
                    Tile t = tiles[cx + cy * w];
                    if (t != null && !t.blockMotion && t.tileSpaceType == Tile.TileSpaceType.EMPTY && (avoid == null || !avoid.contains(cx + cy * w))) {
                        return new int[] {cx, cy};
                    }
                }
            }
        }
        return null;
    }

    private static Set<Integer> set(Integer... values) {
        return new HashSet<>(Arrays.asList(values));
    }

    private Converter() {}
}
