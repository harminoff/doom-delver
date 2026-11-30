package doomdelver.wad2delver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The vanilla Doom line specials the converter acts on, grouped by what they do to the map,
 * plus the floor-height rules (lowest/highest neighbour, stair building) they use. Maps in other formats
 * arrive with their specials already translated to these (see {@link HexenSpecials}).
 */
final class Specials {
    // Player teleports (the destination is a type-14 thing in a sector with the line's tag).
    static final Set<Integer> TELEPORT = set(39, 97);
    // Lifts: the tagged sector lowers to its lowest neighbour floor, waits, and returns.
    static final Set<Integer> LIFT = set(10, 21, 62, 88, 120, 121, 122, 123);
    static final Set<Integer> FAST_LIFT = set(120, 121, 122, 123);
    // Level exits.
    static final Set<Integer> EXIT_SWITCH = set(11, 51);
    static final Set<Integer> EXIT_WALK = set(52, 124);
    // Crushers: the tagged sector's ceiling comes down to 8 units above its floor and goes back up, for ever.
    static final Set<Integer> CRUSHER = set(6, 25, 49, 73, 77, 141, 150, 164, 165, 183, 184, 185);
    static final Set<Integer> FAST_CRUSHER = set(6, 77, 164, 183);
    static final Set<Integer> CRUSHER_STOP = set(57, 74, 168, 188);
    // Perpetual platforms: the tagged sector's floor goes between its lowest and highest neighbour, for ever.
    static final Set<Integer> PERPETUAL = set(53, 87, 181, 182);
    static final Set<Integer> PERPETUAL_STOP = set(54, 89, 162, 163);
    /** Of the crusher and platform specials, the ones set off by using the line; the rest by walking over it. */
    static final Set<Integer> USED = set(49, 164, 165, 183, 184, 185, 168, 188, 181, 182, 162, 163);
    // Lines that shut an open sector like a door: for good, or for 30 seconds (see Fixtures.addClosers).
    static final Set<Integer> CLOSE = set(3, 42, 50, 75, 107, 110, 113, 116);
    static final Set<Integer> CLOSE_30 = set(16, 76);
    /** Of those, the ones set off by using the line, the fast ones, and the ones that work more than once. */
    static final Set<Integer> CLOSE_USED = set(42, 50, 113, 116);
    static final Set<Integer> CLOSE_FAST = set(107, 110, 113, 116);
    static final Set<Integer> CLOSE_AGAIN = set(42, 75, 76, 107, 116);
    // Specials that need no conversion: monster-only teleports and light changes.
    static final Set<Integer> IGNORED = set(125, 126, 12, 13, 17, 35, 79, 80, 81, 104, 138, 139);

    // Floor moves only parameterised (Hexen-style) specials have. The numbers are ours, above any Doom
    // special; the line's amount holds the height or stair step (see HexenSpecials).
    static final int X_LOWER_BY = 100001, X_RAISE_BY = 100002, X_LOWER_TO_NEAREST = 100003,
            X_RAISE_TO_HIGHEST = 100004, X_STAIRS = 100005, X_MOVE_TO = 100006;

    enum Kind {
        LOWER_TO_LOWEST(true), LOWER_TO_HIGHEST(true), LOWER_TO_8_ABOVE_HIGHEST(true),
        RAISE_TO_LOWEST_CEILING(false), RAISE_TO_NEXT_HIGHER(false), RAISE_24(false), RAISE_512(false),
        STAIRS_8(true), STAIRS_16(true),
        LOWER_BY(true), RAISE_BY(false), LOWER_TO_NEAREST(true), RAISE_TO_HIGHEST(false), STAIRS(true),
        MOVE_TO(false),
        /** Doom's crushing floor: up to 8 units under the lowest ceiling around. */
        RAISE_TO_8_BELOW_CEILING(false),
        /** Doom's "donut": a pillar sinks and the ring round it rises, both to the floor outside the ring. */
        DONUT(true),
        /**
         * Up by the height of the shortest lower texture on the sector's lines. Needs the textures' sizes.
         * Kept on a tie: Doom's maps use it to raise a walkway out of a pool or a bridge across one
         * (E2M2, E3M2, E4M7), which adds nothing here, where liquids can be waded, but shouldn't vanish.
         */
        RAISE_BY_TEXTURE(true);

        /**
         * Keep this move even when it doesn't add reachable area: lowering floors open passages and built
         * stairs are the designed route. Raising floors can seal passages, so they must earn their place
         * (a tie means nothing was sealed, but most raises that only tie are traps or decoration).
         */
        final boolean keepOnTie;

        Kind(boolean keepOnTie) {
            this.keepOnTie = keepOnTie;
        }
    }

    /** Every floor move applied in its final state, in map order (a Doom player who triggered everything). */
    int[] applyAll(int[] floor, int[] ceil) {
        int[] f = floor;
        for (FloorChange fc : floorChanges) {
            int[] next = apply(fc, f, ceil);
            if (next != null) f = next;
        }
        return f;
    }

    static final Map<Integer, Kind> FLOOR = new java.util.HashMap<>();

    static {
        for (int s : new int[] {23, 37, 38, 60, 82, 84}) FLOOR.put(s, Kind.LOWER_TO_LOWEST);
        for (int s : new int[] {19, 45, 83, 102}) FLOOR.put(s, Kind.LOWER_TO_HIGHEST);
        for (int s : new int[] {36, 70, 71, 98}) FLOOR.put(s, Kind.LOWER_TO_8_ABOVE_HIGHEST);
        for (int s : new int[] {5, 24, 64, 91, 101}) FLOOR.put(s, Kind.RAISE_TO_LOWEST_CEILING);
        for (int s : new int[] {18, 20, 22, 47, 68, 69, 95, 119, 128, 129, 130, 131, 132}) FLOOR.put(s, Kind.RAISE_TO_NEXT_HIGHER);
        for (int s : new int[] {55, 56, 65, 94}) FLOOR.put(s, Kind.RAISE_TO_8_BELOW_CEILING);
        FLOOR.put(9, Kind.DONUT);
        for (int s : new int[] {30, 96}) FLOOR.put(s, Kind.RAISE_BY_TEXTURE);
        for (int s : new int[] {58, 59, 92, 93, 15, 66}) FLOOR.put(s, Kind.RAISE_24);
        for (int s : new int[] {14, 67}) FLOOR.put(s, Kind.RAISE_BY); // by 32, see the constructor
        FLOOR.put(140, Kind.RAISE_512);
        for (int s : new int[] {7, 8}) FLOOR.put(s, Kind.STAIRS_8);
        for (int s : new int[] {100, 127}) FLOOR.put(s, Kind.STAIRS_16);
        FLOOR.put(X_LOWER_BY, Kind.LOWER_BY);
        FLOOR.put(X_RAISE_BY, Kind.RAISE_BY);
        FLOOR.put(X_LOWER_TO_NEAREST, Kind.LOWER_TO_NEAREST);
        FLOOR.put(X_RAISE_TO_HIGHEST, Kind.RAISE_TO_HIGHEST);
        FLOOR.put(X_STAIRS, Kind.STAIRS);
        FLOOR.put(X_MOVE_TO, Kind.MOVE_TO);
    }

    /** Floor lines that move at four times the usual speed: Doom's "turbo" lowering and raising. */
    static final Set<Integer> TURBO_FLOOR = set(36, 70, 71, 98, 129, 130, 131, 132);

    static boolean handled(int special) {
        return TELEPORT.contains(special) || LIFT.contains(special) || EXIT_SWITCH.contains(special)
                || EXIT_WALK.contains(special) || IGNORED.contains(special) || FLOOR.containsKey(special)
                || CRUSHER.contains(special) || CRUSHER_STOP.contains(special)
                || PERPETUAL.contains(special) || PERPETUAL_STOP.contains(special)
                || CLOSE.contains(special) || CLOSE_30.contains(special);
    }

    /** One tagged floor move (e.g. "lower tag 5 to lowest neighbour"), tried in its final state. */
    static final class FloorChange {
        final Kind kind;
        final int tag;
        final int special;
        /** Height (LOWER_BY, RAISE_BY) or stair step (STAIRS). */
        final int amount;
        /** The original parameterised special, for maps not in Doom format. */
        final String label;

        FloorChange(Kind kind, int tag, int special, int amount, String label) {
            this.kind = kind;
            this.tag = tag;
            this.special = special;
            this.amount = amount;
            this.label = label;
        }

        @Override
        public String toString() {
            String what = kind.name().toLowerCase().replace('_', ' ');
            if (kind == Kind.LOWER_BY || kind == Kind.RAISE_BY || kind == Kind.STAIRS || kind == Kind.MOVE_TO) what += " " + amount;
            return what + " (tag " + tag + ", " + (label != null ? label : "special " + special) + ")";
        }
    }

    final DoomMap map;
    /** Where texture sizes come from (a WAD's TEXTURE1), or null if no WAD with them is at hand. */
    Art heights;
    /** Neighbouring sectors (sharing a two-sided line), per sector. */
    final int[][] neighbours;
    /** Lines touching each sector, in map order (for stair building). */
    final int[][] sectorLines;
    final List<FloorChange> floorChanges = new ArrayList<>();
    /** tag -> teleport lines with that tag. */
    final Map<Integer, List<Integer>> teleports = new LinkedHashMap<>();
    /** tag -> whether any lift line with that tag is a fast (blazing) lift. */
    final Map<Integer, Boolean> lifts = new LinkedHashMap<>();
    /** tag -> whether any crusher line with that tag is a fast crusher. */
    final Map<Integer, Boolean> crushers = new LinkedHashMap<>();
    /** Tags of perpetual platforms. Where one starts above its lowest neighbour it is also in {@link #lifts}. */
    final Set<Integer> perpetual = new java.util.LinkedHashSet<>();
    final List<Integer> exitSwitches = new ArrayList<>();
    final List<Integer> exitLines = new ArrayList<>();

    Specials(DoomMap map) {
        this.map = map;
        int n = map.sectors.length;
        List<Set<Integer>> nb = new ArrayList<>();
        List<List<Integer>> sl = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            nb.add(new HashSet<>());
            sl.add(new ArrayList<>());
        }
        for (int i = 0; i < map.lines.length; i++) {
            DoomMap.Line l = map.lines[i];
            int a = map.sectorOf(l.front), b = map.sectorOf(l.back);
            if (a >= 0) sl.get(a).add(i);
            if (b >= 0 && b != a) sl.get(b).add(i);
            if (a >= 0 && b >= 0 && a != b) {
                nb.get(a).add(b);
                nb.get(b).add(a);
            }
        }
        neighbours = new int[n][];
        sectorLines = new int[n][];
        for (int i = 0; i < n; i++) {
            neighbours[i] = nb.get(i).stream().mapToInt(Integer::intValue).toArray();
            sectorLines[i] = sl.get(i).stream().mapToInt(Integer::intValue).toArray();
        }

        Set<String> seen = new HashSet<>();
        for (int i = 0; i < map.lines.length; i++) {
            DoomMap.Line l = map.lines[i];
            int s = l.special;
            if (TELEPORT.contains(s) && l.tag != 0) teleports.computeIfAbsent(l.tag, k -> new ArrayList<>()).add(i);
            if (LIFT.contains(s) && l.tag != 0) lifts.merge(l.tag, FAST_LIFT.contains(s), (x, y) -> x || y);
            if (CRUSHER.contains(s) && l.tag != 0) crushers.merge(l.tag, FAST_CRUSHER.contains(s), (x, y) -> x || y);
            if (PERPETUAL.contains(s) && l.tag != 0) {
                perpetual.add(l.tag);
                lifts.merge(l.tag, false, (x, y) -> x || y);
            }
            if (EXIT_SWITCH.contains(s)) exitSwitches.add(i);
            if (EXIT_WALK.contains(s)) exitLines.add(i);
            Kind k = FLOOR.get(s);
            // Doom's "raise 32" platforms carry no height of their own.
            int amount = s == 14 || s == 67 ? 32 : l.amount;
            if (k != null && l.tag != 0 && seen.add(k + ":" + l.tag + ":" + amount)) {
                floorChanges.add(new FloorChange(k, l.tag, s, amount, l.label));
            }
        }

        // What Doom does when the last of a map's bosses dies (its A_BossDeath). The rule goes by the map's
        // name, as in Doom's own code. The monsters fire a trigger as they die (data/monsters.dat; the
        // mancubus is the Enemy Pack's, so a copy of it that does is made where the converter can).
        String name = map.name == null ? "" : map.name.toUpperCase(java.util.Locale.ROOT);
        switch (name) {
            case "E1M8": bossFloor(3003, "baron of hell", "doom-boss-baron", Kind.LOWER_TO_LOWEST, 666, BOSS); break;
            case "E4M8": bossFloor(7, "spider mastermind", "doom-boss-spider", Kind.LOWER_TO_LOWEST, 666, BOSS); break;
            case "E2M8": bossActions.add(new BossAction(16, "cyberdemon", "doom-boss-cyberdemon", null, true, 0)); break;
            case "E3M8": bossActions.add(new BossAction(7, "spider mastermind", "doom-boss-spider", null, true, 0)); break;
            case "E4M6":
                if (!sectorsWithTag(666).isEmpty()) bossActions.add(new BossAction(16, "cyberdemon", "doom-boss-cyberdemon", null, false, 666));
                break;
            case "MAP07":
                bossFloor(67, "mancubus", "doom-boss-mancubus", Kind.LOWER_TO_LOWEST, 666, BOSS);
                bossFloor(68, "arachnotron", "doom-boss-arachnotron", Kind.RAISE_BY_TEXTURE, 667, BOSS_667);
                break;
            default: break;
        }
    }

    private void bossFloor(int type, String doomName, String trigger, Kind kind, int tag, int special) {
        if (sectorsWithTag(tag).isEmpty()) return;
        FloorChange fc = new FloorChange(kind, tag, special, 0, "when the last " + doomName + " dies");
        floorChanges.add(fc);
        bossActions.add(new BossAction(type, doomName, trigger, fc, false, 0));
    }

    /** The "specials" of the floor moves a boss's death sets off (see the constructor): tags 666 and 667. */
    static final int BOSS = 90666, BOSS_667 = 90667;

    static boolean isBoss(int special) {
        return special == BOSS || special == BOSS_667;
    }

    /** What happens in a map when the last monster of one Doom type dies there. */
    static final class BossAction {
        final int type;
        final String doomName;
        /** The id the monster's death fires (its triggersOnDeath in monsters.dat). */
        final String trigger;
        /** The floor move it sets off, or null. */
        final FloorChange floor;
        /** It ends the level. */
        final boolean exit;
        /** The tag of the doors it opens (fast, for good), or 0. */
        final int doorTag;

        BossAction(int type, String doomName, String trigger, FloorChange floor, boolean exit, int doorTag) {
            this.type = type;
            this.doomName = doomName;
            this.trigger = trigger;
            this.floor = floor;
            this.exit = exit;
            this.doorTag = doorTag;
        }

        String does() {
            return floor != null ? "the floors tagged " + floor.tag + (floor.kind == Kind.RAISE_BY_TEXTURE ? " rise" : " lower")
                    : exit ? "the level ends" : "the doors tagged " + doorTag + " open";
        }
    }

    /** What the deaths of this map's bosses do, in Doom's order. */
    final List<BossAction> bossActions = new ArrayList<>();

    /** The Doom thing types whose deaths act in this map. */
    Set<Integer> bossTypes() {
        Set<Integer> out = new HashSet<>();
        for (BossAction a : bossActions) out.add(a.type);
        return out;
    }

    /** The tag of sectors that are doors only because a boss's death opens them (E4M6), or 0. */
    static int bossDoorTag(DoomMap map) {
        return map.name != null && map.name.equalsIgnoreCase("E4M6") ? 666 : 0;
    }

    /** Per sector: the floor a lift lowers to, or Integer.MAX_VALUE for sectors that aren't lifts. */
    int[] liftLowFloors(int[] floor) {
        int[] low = new int[map.sectors.length];
        Arrays.fill(low, Integer.MAX_VALUE);
        for (int tag : lifts.keySet()) {
            for (int s : sectorsWithTag(tag)) {
                int l = lowestFloorAround(s, floor, true);
                if (l < floor[s]) low[s] = l;
            }
        }
        return low;
    }

    List<Integer> sectorsWithTag(int tag) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < map.sectors.length; i++) if (map.sectors[i].tag == tag) out.add(i);
        return out;
    }

    int lowestFloorAround(int s, int[] floor, boolean includeSelf) {
        int v = includeSelf ? floor[s] : Integer.MAX_VALUE;
        for (int x : neighbours[s]) v = Math.min(v, floor[x]);
        return v == Integer.MAX_VALUE ? floor[s] : v;
    }

    int highestFloorAround(int s, int[] floor) {
        int v = Integer.MIN_VALUE;
        for (int x : neighbours[s]) v = Math.max(v, floor[x]);
        return v == Integer.MIN_VALUE ? floor[s] : v;
    }

    /** Applies a floor change in its final state, returning new floor heights (or null if nothing changes). */
    int[] apply(FloorChange fc, int[] floor, int[] ceil) {
        int[] out = Arrays.copyOf(floor, floor.length);
        if (fc.kind == Kind.STAIRS_8 || fc.kind == Kind.STAIRS_16 || fc.kind == Kind.STAIRS) {
            buildStairs(fc.tag, fc.kind == Kind.STAIRS_8 ? 8 : fc.kind == Kind.STAIRS_16 ? 16 : fc.amount, out);
        } else if (fc.kind == Kind.DONUT) {
            // Vanilla EV_DoDonut: the ring is what lies across the pillar's first two-sided line, and the
            // height comes from the first sector beyond the ring that isn't the pillar.
            for (int pillar : sectorsWithTag(fc.tag)) {
                int ring = -1;
                for (int li : sectorLines[pillar]) {
                    DoomMap.Line l = map.lines[li];
                    int a = map.sectorOf(l.front), b = map.sectorOf(l.back);
                    if (a < 0 || b < 0 || a == b) continue;
                    ring = a == pillar ? b : a;
                    break;
                }
                if (ring < 0) continue;
                for (int li : sectorLines[ring]) {
                    DoomMap.Line l = map.lines[li];
                    int a = map.sectorOf(l.front), b = map.sectorOf(l.back);
                    if (a < 0 || b < 0 || a == b) continue;
                    int outer = a == ring ? b : a;
                    if (outer == pillar) continue;
                    out[ring] = Math.min(floor[outer], ceil[ring]);
                    out[pillar] = Math.min(floor[outer], ceil[pillar]);
                    break;
                }
            }
        } else {
            for (int s : sectorsWithTag(fc.tag)) {
                int t;
                switch (fc.kind) {
                    case LOWER_TO_LOWEST: t = lowestFloorAround(s, floor, true); break;
                    case LOWER_TO_HIGHEST: t = highestFloorAround(s, floor); break;
                    case LOWER_TO_8_ABOVE_HIGHEST: {
                        int hi = highestFloorAround(s, floor);
                        t = hi != floor[s] ? hi + 8 : floor[s];
                        break;
                    }
                    case RAISE_TO_LOWEST_CEILING: {
                        int lo = Integer.MAX_VALUE;
                        for (int x : neighbours[s]) lo = Math.min(lo, ceil[x]);
                        t = Math.min(lo == Integer.MAX_VALUE ? ceil[s] : lo, ceil[s]);
                        break;
                    }
                    case RAISE_TO_NEXT_HIGHER: {
                        int next = Integer.MAX_VALUE;
                        for (int x : neighbours[s]) if (floor[x] > floor[s]) next = Math.min(next, floor[x]);
                        t = next == Integer.MAX_VALUE ? floor[s] : next;
                        break;
                    }
                    case RAISE_24: t = floor[s] + 24; break;
                    case LOWER_BY: t = floor[s] - fc.amount; break;
                    case RAISE_BY: t = floor[s] + fc.amount; break;
                    case MOVE_TO: t = fc.amount; break;
                    case LOWER_TO_NEAREST: {
                        int next = Integer.MIN_VALUE;
                        for (int x : neighbours[s]) if (floor[x] < floor[s]) next = Math.max(next, floor[x]);
                        t = next == Integer.MIN_VALUE ? floor[s] : next;
                        break;
                    }
                    case RAISE_TO_HIGHEST: t = Math.max(floor[s], highestFloorAround(s, floor)); break;
                    case RAISE_512: t = floor[s] + 512; break;
                    case RAISE_BY_TEXTURE: {
                        // Vanilla raiseToTexture: the shortest lower texture on either side of the sector's two-sided lines.
                        int min = Integer.MAX_VALUE;
                        if (heights != null) for (int li : sectorLines[s]) {
                            DoomMap.Line l = map.lines[li];
                            if (l.front == DoomMap.NO_SIDE || l.back == DoomMap.NO_SIDE) continue;
                            for (int side : new int[] {l.front, l.back}) {
                                int tall = heights.height(map.sides[side].lower);
                                if (tall > 0) min = Math.min(min, tall);
                            }
                        }
                        t = min == Integer.MAX_VALUE ? floor[s] : floor[s] + min;
                        break;
                    }
                    case RAISE_TO_8_BELOW_CEILING: {
                        int lo = ceil[s];
                        for (int x : neighbours[s]) lo = Math.min(lo, ceil[x]);
                        t = Math.max(floor[s], lo - 8);
                        break;
                    }
                    default: t = floor[s];
                }
                out[s] = Math.min(t, ceil[s]); // a floor never passes its own ceiling
            }
        }
        return Arrays.equals(out, floor) ? null : out;
    }

    /** Vanilla EV_BuildStairs, run to completion. */
    private void buildStairs(int tag, int step, int[] floor) {
        Set<Integer> built = new HashSet<>();
        for (int start : sectorsWithTag(tag)) {
            if (built.contains(start)) continue;
            int sec = start;
            String texture = map.sectors[sec].floorFlat;
            int height = floor[sec] + step;
            floor[sec] = height;
            built.add(sec);
            boolean ok;
            do {
                ok = false;
                for (int li : sectorLines[sec]) {
                    DoomMap.Line l = map.lines[li];
                    if (l.back == DoomMap.NO_SIDE || l.front == DoomMap.NO_SIDE) continue;
                    if (map.sectorOf(l.front) != sec) continue;
                    int next = map.sectorOf(l.back);
                    if (!map.sectors[next].floorFlat.equals(texture)) continue;
                    height += step;
                    if (built.contains(next)) continue;
                    floor[next] = height;
                    built.add(next);
                    sec = next;
                    ok = true;
                    break;
                }
            } while (ok);
        }
    }

    private static Set<Integer> set(Integer... v) {
        return new HashSet<>(Arrays.asList(v));
    }
}
