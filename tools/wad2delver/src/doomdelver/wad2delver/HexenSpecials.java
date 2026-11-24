package doomdelver.wad2delver;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Translates parameterised (Hexen-style) line specials, as used by Hexen-format maps and UDMF maps in the
 * ZDoom namespaces, into the Doom specials the converter acts on.
 *
 * A Hexen-style special names its target in its arguments: usually a sector tag in arg0 (0 = the sector
 * behind the line), and for teleports a thing ID. Doors become manual or remote Doom doors, platforms
 * become lifts, teleports keep their destination thing, exits become exits, and floor moves and Doom-style
 * stairs become floor moves tried in their final state, and crushers and perpetual platforms become Doom's.
 * Anything else is counted in {@link DoomMap#untranslated} (scripts, polyobjects ...), apart from purely visual specials,
 * which need no conversion.
 */
final class HexenSpecials {
    /** Things a teleport can land on: Doom's destination, ZDoom's destinations with height, map spots. */
    static final Set<Integer> TELEPORT_DEST_TYPES = new HashSet<>(Arrays.asList(14, 9044, 9043, 9001, 9013));

    // Visual or sound-only specials, and door closers (doors stay open): nothing to convert.
    private static final Set<Integer> IGNORED = new HashSet<>(Arrays.asList(
            9, 10, 52, 57, 100, 101, 102, 103, 109, 110, 111, 112, 113, 114, 115, 116, 117, 121, 156, 181, 182,
            173, 183, 184, 190, 209, 210, 211, 212, 213, 218, 219, 220, 222, 223, 224, 225, 232, 233, 234, 249));

    private static final Map<Integer, String> NAMES = new HashMap<>();

    static {
        String[] names = {
                "1 Polyobj_StartLine", "2 Polyobj_RotateLeft", "3 Polyobj_RotateRight", "4 Polyobj_Move",
                "5 Polyobj_ExplicitLine", "6 Polyobj_MoveTimes8", "7 Polyobj_DoorSwing", "8 Polyobj_DoorSlide",
                "11 Door_Open", "12 Door_Raise", "13 Door_LockedRaise", "14 Door_Animated", "20 Floor_LowerByValue",
                "21 Floor_LowerToLowest", "22 Floor_LowerToNearest", "23 Floor_RaiseByValue", "24 Floor_RaiseToHighest",
                "25 Floor_RaiseToNearest", "26 Stairs_BuildDown", "27 Stairs_BuildUp", "28 Floor_RaiseAndCrush",
                "29 Pillar_Build", "30 Pillar_Open", "31 Stairs_BuildDownSync", "32 Stairs_BuildUpSync",
                "35 Floor_RaiseByValueTimes8", "36 Floor_LowerByValueTimes8", "37 Floor_MoveToValue", "68 Floor_MoveToValueTimes8", "40 Ceiling_LowerByValue",
                "41 Ceiling_RaiseByValue", "42 Ceiling_CrushAndRaise", "43 Ceiling_LowerAndCrush", "44 Ceiling_CrushStop",
                "45 Ceiling_CrushRaiseAndStay", "46 Floor_CrushStop", "195 Ceiling_CrushRaiseAndStayA", "196 Ceiling_CrushAndRaiseA", "60 Plat_PerpetualRaise", "61 Plat_Stop",
                "62 Plat_DownWaitUpStay", "63 Plat_DownByValue", "64 Plat_UpWaitDownStay", "65 Plat_UpByValue",
                "66 Floor_LowerInstant", "67 Floor_RaiseInstant", "70 Teleport", "71 Teleport_NoFog",
                "72 ThrustThing", "73 DamageThing", "74 Teleport_NewMap", "75 Teleport_EndGame", "76 TeleportOther",
                "77 TeleportGroup", "78 TeleportInSector", "80 ACS_Execute", "81 ACS_Suspend", "82 ACS_Terminate",
                "83 ACS_LockedExecute", "84 ACS_ExecuteWithResult", "85 ACS_LockedExecuteDoor", "95 FloorAndCeiling_LowerByValue",
                "96 FloorAndCeiling_RaiseByValue", "97 Ceiling_LowerAndCrushDist", "99 Floor_RaiseAndCrushDoom",
                "130 Thing_Activate", "131 Thing_Deactivate", "132 Thing_Remove", "133 Thing_Destroy",
                "134 Thing_Projectile", "135 Thing_Spawn", "137 Thing_SpawnNoFog", "139 Thing_SpawnFacing",
                "160 Sector_Set3dFloor", "172 Plat_UpNearestWaitDownStay", "173 NoiseAlert", "176 Thing_ChangeTID", "179 ChangeSkill",
                "199 Ceiling_LowerToFloor", "200 Generic_Floor", "201 Generic_Ceiling", "202 Generic_Door",
                "203 Generic_Lift", "204 Generic_Stairs", "205 Generic_Crusher", "206 Plat_DownWaitUpStayLip",
                "207 Plat_PerpetualRaiseLip", "214 Sector_SetDamage", "215 Teleport_Line", "217 Stairs_BuildUpDoom",
                "226 ACS_ExecuteAlways", "238 Floor_RaiseToLowestCeiling", "242 Floor_LowerToHighest",
                "243 Exit_Normal", "244 Exit_Secret", "245 Elevator_RaiseToNearest", "246 Elevator_MoveToFloor",
                "247 Elevator_LowerToNearest", "250 Floor_Donut", "251 FloorAndCeiling_LowerRaise"};
        for (String n : names) {
            int space = n.indexOf(' ');
            NAMES.put(Integer.parseInt(n.substring(0, space)), n.substring(space + 1));
        }
    }

    static String name(int special) {
        String n = NAMES.get(special);
        return n != null ? n : "special " + special;
    }

    private final DoomMap map;
    private int nextTag;
    /** One made-up tag per teleport destination ("tid:sector tag"), so every line to it is one teleporter. */
    private final Map<String, Integer> teleportTags = new HashMap<>();

    HexenSpecials(DoomMap map) {
        this.map = map;
        int max = 0;
        for (DoomMap.Sector s : map.sectors) max = Math.max(max, s.tag);
        nextTag = Math.max(max + 1, 30000); // tags we make up stay clear of the map's own
    }

    /**
     * Sets line i's Doom special and tag from a parameterised special.
     *
     * @param use whether the player activates it by using the line (rather than crossing it)
     * @param player whether the player can set it off at all; teleports only monsters take are monster
     *               closets, which need no conversion (like Doom's monster-only teleports)
     */
    void translate(int i, int special, int[] args, boolean use, boolean player) {
        DoomMap.Line l = map.lines[i];
        l.special = 0;
        l.tag = 0;
        if (special == 0 || IGNORED.contains(special)) return;
        if ((special == 70 || special == 71) && !player) return;
        l.label = name(special) + " (" + special + ")";
        int tag = args[0];
        switch (special) {
            // A tagged door keeps how it is set off: a switch (used) or a line to walk over.
            case 11: // Door_Open (tag, speed, lighttag)
                doom(l, tag == 0 ? 31 : use ? 103 : 2, tag);
                return;
            case 12: case 14: case 202: // Door_Raise, Door_Animated, Generic_Door
                doom(l, tag == 0 ? 1 : use ? 63 : 90, tag);
                return;
            case 13: { // Door_LockedRaise (tag, speed, delay, lock, lighttag)
                // ZDoom locks 1-3 are the red, blue and yellow cards and 4-6 the skulls; anything else counts as blue.
                int lock = args.length > 3 ? args[3] : 0;
                int colour = lock == 1 || lock == 4 ? 2 : lock == 3 || lock == 6 ? 1 : 0; // 0 blue, 1 yellow, 2 red
                int[] manual = {26, 27, 28}, remote = {133, 137, 135};
                doom(l, tag == 0 ? manual[colour] : remote[colour], tag);
                return;
            }
            case 62: case 63: case 206: case 203: { // Plat_DownWaitUpStay, Plat_DownByValue, ...Lip, Generic_Lift
                int t = tagOrBack(l, tag);
                if (t == 0) break;
                doom(l, args[1] >= 64 ? 120 : 62, t); // speed 64 and up: a fast (turbo) lift
                return;
            }
            case 42: case 196: case 205: // Ceiling_CrushAndRaise, Ceiling_CrushAndRaiseA, Generic_Crusher
                if (tag == 0) break;
                doom(l, use ? 49 : 73, tag);
                return;
            case 44: // Ceiling_CrushStop
                if (tag == 0) break;
                doom(l, use ? 168 : 74, tag);
                return;
            case 60: case 207: { // Plat_PerpetualRaise, Plat_PerpetualRaiseLip
                int t = tagOrBack(l, tag);
                if (t == 0) break;
                doom(l, use ? 181 : 87, t);
                return;
            }
            case 61: // Plat_Stop
                if (tag == 0) break;
                doom(l, use ? 162 : 89, tag);
                return;
            case 70: case 71: { // Teleport (tid, tag, nofog) / Teleport_NoFog (tid, useangle, tag, keepheight)
                int tid = args[0];
                int sectorTag = special == 70 ? args[1] : args[2];
                if (tid != 0) {
                    DoomMap.Thing dest = thingWithTid(tid, sectorTag);
                    if (dest == null) break;
                    Integer t = teleportTags.get(tid + ":" + sectorTag);
                    if (t == null) {
                        t = nextTag++;
                        teleportTags.put(tid + ":" + sectorTag, t);
                        map.teleportDests.put(t, dest);
                    }
                    doom(l, 97, t);
                    return;
                }
                if (sectorTag != 0) {
                    doom(l, 97, sectorTag); // any destination in sectors with that tag, as in Doom
                    return;
                }
                break;
            }
            case 74: case 75: case 243: case 244: // Teleport_NewMap, Teleport_EndGame, Exit_Normal, Exit_Secret
                doom(l, use ? 11 : 52, 0);
                return;
            case 21: floor(l, 38, tag, 0); return;                            // Floor_LowerToLowest
            case 22: floor(l, Specials.X_LOWER_TO_NEAREST, tag, 0); return;   // Floor_LowerToNearest
            case 24: floor(l, Specials.X_RAISE_TO_HIGHEST, tag, 0); return;   // Floor_RaiseToHighest
            case 25: floor(l, 119, tag, 0); return;                           // Floor_RaiseToNearest
            case 238: floor(l, 5, tag, 0); return;                            // Floor_RaiseToLowestCeiling
            case 20: floor(l, Specials.X_LOWER_BY, tag, args[2]); return;     // Floor_LowerByValue
            case 23: floor(l, Specials.X_RAISE_BY, tag, args[2]); return;     // Floor_RaiseByValue
            case 36: case 66: floor(l, Specials.X_LOWER_BY, tag, args[2] * 8); return; // ...Times8, Floor_LowerInstant
            case 35: case 67: floor(l, Specials.X_RAISE_BY, tag, args[2] * 8); return; // ...Times8, Floor_RaiseInstant
            case 242: floor(l, args[2] == 136 ? 36 : 19, tag, 0); return;    // Floor_LowerToHighest (adjust 128 = 0)
            case 37: floor(l, Specials.X_MOVE_TO, tag, args[3] != 0 ? -args[2] : args[2]); return;          // Floor_MoveToValue
            case 68: floor(l, Specials.X_MOVE_TO, tag, (args[3] != 0 ? -args[2] : args[2]) * 8); return;    // ...Times8
            case 217: floor(l, Specials.X_STAIRS, tag, args[2]); return;      // Stairs_BuildUpDoom (tag, speed, height)
            case 200: { // Generic_Floor (tag, speed, height, target, flags): flag 8 = up
                boolean up = (args[4] & 8) != 0;
                switch (args[3]) {
                    case 0: floor(l, up ? Specials.X_RAISE_BY : Specials.X_LOWER_BY, tag, args[2]); return;
                    case 1: floor(l, up ? Specials.X_RAISE_TO_HIGHEST : 19, tag, 0); return;
                    case 2: if (!up) { floor(l, 38, tag, 0); return; } break;
                    case 3: floor(l, up ? 119 : Specials.X_LOWER_TO_NEAREST, tag, 0); return;
                    case 4: if (up) { floor(l, 5, tag, 0); return; } break;
                    default: break;
                }
                break;
            }
            default:
                break;
        }
        // No Doom counterpart: report it.
        l.special = 0;
        l.tag = 0;
        map.untranslated.merge(l.label, 1, Integer::sum);
        l.label = null;
    }

    private static void doom(DoomMap.Line l, int special, int tag) {
        l.special = special;
        l.tag = tag;
    }

    private void floor(DoomMap.Line l, int special, int tag, int amount) {
        int t = tagOrBack(l, tag);
        if (t == 0) {
            map.untranslated.merge(l.label, 1, Integer::sum);
            l.label = null;
            return;
        }
        doom(l, special, t);
        l.amount = amount;
    }

    /** The special's tag, or for tag 0 the sector behind the line (given a tag of its own if it has none). */
    private int tagOrBack(DoomMap.Line l, int tag) {
        if (tag != 0) return tag;
        int back = map.sectorOf(l.back);
        if (back < 0) return 0;
        DoomMap.Sector s = map.sectors[back];
        if (s.tag == 0) s.tag = nextTag++;
        return s.tag;
    }

    /** The teleport destination with this thing ID (in a sector with the given tag, if not 0). */
    private DoomMap.Thing thingWithTid(int tid, int sectorTag) {
        DoomMap.Thing any = null;
        for (DoomMap.Thing t : map.things) {
            if (t.tid != tid) continue;
            if (sectorTag != 0) {
                int s = Converter.sectorAtPoint(map, t.x, t.y);
                if (s < 0 || map.sectors[s].tag != sectorTag) continue;
            }
            if (TELEPORT_DEST_TYPES.contains(t.type)) return t;
            if (any == null) any = t;
        }
        return any;
    }

    /**
     * A Hexen or ZDoom sector type as the Doom sector type the converter understands (only damage matters
     * here): ZDoom's Doom-compatible types are Doom's plus 64, its damage flags sit in bits 8-9 (Boom's in 5-6).
     */
    static int doomSectorSpecial(int s) {
        int low = s & 0xFF, damage = (s >> 8) & 3, doom;
        if (low == 82 || low == 84) doom = 5;        // dDamage_LavaWimpy, dScroll_EastLavaDamage
        else if (low == 83) doom = 16;               // dDamage_LavaHefty
        else if (low == 85) doom = 7;                // hDamage_Sludge
        else if (low >= 65 && low <= 81) doom = low - 64;
        else doom = 0;
        return doom | (damage << 5) | ((s & 1024) != 0 ? 0x80 : 0); // 1024 is ZDoom's secret flag
    }

    /**
     * Hexen thing flags (1/2/4 skills, 0x100 single player, 0x200 co-op, 0x400 deathmatch) as Doom flags
     * (1/2/4 skills, 8 ambush, 16 multiplayer only).
     */
    static int doomThingFlags(int hexenFlags) {
        int f = hexenFlags & 0xF; // skills and ambush are the same bits
        if ((hexenFlags & 0x100) == 0) f |= 16;
        return f;
    }
}
