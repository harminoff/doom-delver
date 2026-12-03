"""MCP server for checking Doom Delver in 3D: drives the dev copy of the game started by tools/devgame.ps1.

The dev game (tools/devgame/src) answers only on this computer (127.0.0.1, port DOOMDELVER_DEV_PORT,
default 47812) and runs in a folder of its own, so nothing here touches the player's saves or mods.
This script speaks MCP over stdin/stdout and needs nothing beyond Python's own library.
"""
import base64
import json
import os
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request

PORT = int(os.environ.get("DOOMDELVER_DEV_PORT", "47812"))
BASE = "http://127.0.0.1:%d" % PORT
REPO = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))

PLACE = {
    "x": {"type": "number", "description": "Where to stand, across, in tiles"},
    "y": {"type": "number", "description": "Where to stand, along, in tiles"},
    "z": {"type": "number", "description": "The player's height (if left out, kept as high above the floor as now)"},
    "lx": {"type": "number", "description": "Look at this point: across"},
    "ly": {"type": "number", "description": "Look at this point: along"},
    "lh": {"type": "number", "description": "Look at this point: height (eye height if left out)"},
    "rot": {"type": "number", "description": "Turn, as the game keeps it (radians); instead of lx/ly"},
    "yrot": {"type": "number", "description": "Tilt up/down, as the game keeps it (radians)"},
}
PICTURE = {
    "scale": {"type": "number", "description": "Picture size as a part of the window, 0.1 to 1 (default 0.5)"},
    "frames": {"type": "integer", "description": "Frames to wait before the picture (default 4 if moved, else 2)"},
    "hud": {"type": "boolean", "description": "Show the game's HUD (default: as it is)"},
}


def obj(props=None, required=None):
    schema = {"type": "object", "properties": props or {}}
    if required:
        schema["required"] = required
    return schema


TOOLS = [
    {"name": "start", "description": "Build and start the dev game (tools/devgame.ps1) and wait until it answers. "
                                     "Its own folder, saves and mods list; this checkout's mod/DoomDelver.",
     "inputSchema": obj({"with_my_maps": {"type": "boolean", "description": "Also the player's imported My Maps"},
                         "my_maps_dir": {"type": "string", "description": "A My Maps folder of your own instead"},
                         "with_hd": {"type": "boolean", "description": "Also Delver HD (shaders and its code)"},
                         "code_mods": {"type": "boolean", "description": "The mod's own code on (status bar, map restarts on death), without Delver HD"}})},
    {"name": "stop", "description": "Close the dev game.", "inputSchema": obj()},
    {"name": "status", "description": "Screen, level, player place/turn/hp, frame rate.", "inputSchema": obj()},
    {"name": "new_game", "description": "From the title screen: a new game in a dev save slot (deleted first). "
                                        "Doom Delver starts it in the map selector.",
     "inputSchema": obj({"slot": {"type": "integer", "description": "0, 1 or 2 (default 2)"}})},
    {"name": "maps", "description": "The warps in this level (in the map selector, one per map).", "inputSchema": obj()},
    {"name": "warp", "description": "Go to a map: through the warp in this level that leads there, or else straight "
                                    "to the level file of that name (e.g. mymaps-04-medium).",
     "inputSchema": obj({"level": {"type": "string", "description": "Part of a level file or name from maps, or a level file"}}, ["level"])},
    {"name": "screenshot", "description": "A picture of the game, optionally after moving the view first.",
     "inputSchema": obj({**PLACE, **PICTURE})},
    {"name": "look", "description": "Move the player/view and hold it a few frames (no picture). Returns status.",
     "inputSchema": obj(PLACE)},
    {"name": "walk", "description": "Pictures at evenly spaced steps from one place to another, looking at a fixed point.",
     "inputSchema": obj({"x0": {"type": "number"}, "y0": {"type": "number"}, "x1": {"type": "number"}, "y1": {"type": "number"},
                         "steps": {"type": "integer", "description": "How many pictures (default 4)"},
                         "lx": PLACE["lx"], "ly": PLACE["ly"], "lh": PLACE["lh"], **PICTURE}, ["x0", "y0", "x1", "y1", "lx", "ly"])},
    {"name": "tiles", "description": "The level round a place: '#' solid, '~' water, '^' lava, '.' open, '@' you; floor and ceiling heights, and for a tile that isn't a plain box its shape and floor corner offsets (NE NW SE SW).",
     "inputSchema": obj({"x": {"type": "integer"}, "y": {"type": "integer"}, "r": {"type": "integer", "description": "Radius (default 10)"}})},
    {"name": "entities", "description": "Things near the player: class, id, name, place, hp and on-death trigger of monsters, how drawn.",
     "inputSchema": obj({"radius": {"type": "number", "description": "Tiles (default 6)"},
                         "class": {"type": "string", "description": "Only classes whose name contains this (Monster, Door, Mover...)"}})},
    {"name": "god", "description": "God mode on or off (and full health).",
     "inputSchema": obj({"on": {"type": "boolean"}})},
    {"name": "hurt", "description": "Set the player's health, with god mode off. At 0 (the default) the player dies as the game has it.",
     "inputSchema": obj({"hp": {"type": "integer", "description": "Health to set (default 0)"}})},
    {"name": "lives", "description": "What the mod's map restarts on death are doing (needs the dev game started with code mods). "
                                      "press=true presses the key that starts the map over while the player lies dead. "
                                      "do='save' or 'load' is the quicksave key (F6, F9; load also while dead), do='restart' "
                                      "the in-map menu's Restart map. Also gives the running tally for the screen between maps.",
     "inputSchema": obj({"press": {"type": "boolean"}, "do": {"type": "string", "enum": ["save", "load", "restart"]}})},
    {"name": "menu", "description": "The mod's map menu (needs code mods): its page and lines, or 'closed'. In the map selector "
                                     "it is the campaign menu, inside a map the short one (save, load, restart). "
                                     "open=true opens it as F1 does; choose presses the first line with that text in it. "
                                     "The screen between maps answers here too, and any choose goes on from it.",
     "inputSchema": obj({"open": {"type": "boolean"}, "choose": {"type": "string", "description": "Part of a line's text"}})},
    {"name": "pack", "description": "What the player carries, with their level and health. take puts the nearest item lying "
                                    "in the level whose name has that text into the pack first, as picking it up does.",
     "inputSchema": obj({"take": {"type": "string", "description": "Part of an item's name"}})},
    {"name": "items", "description": "The mod's walk-over pickups and weapon numbers (needs the dev game started with code mods): "
                                     "what was picked up last, where the last gun was put, the quick slots, the pack and what "
                                     "is in hand. To walk onto a thing, place the player on it with look. key presses a number "
                                     "key: the game's own quick-slot action, with the mod's code told of the key. drop drops what is "
                                     "in that place of the pack at the player's feet.",
     "inputSchema": obj({"key": {"type": "integer", "description": "Number key to press (1 to 9)"},
                         "drop": {"type": "integer", "description": "Place in the pack to drop from (1 is the first quick slot)"}})},
    {"name": "powerups", "description": "The mod's power-ups (needs the dev game started with code mods): which the player has "
                                        "and for how long, the game's effects on the player, whether the level is drawn "
                                        "lit and the screen's tint. give puts one of the mod's power-up things at the "
                                        "player's feet, to be walked onto as in a map.",
     "inputSchema": obj({"give": {"type": "string", "description": "Invulnerability, RadiationSuit, LightGoggles, ComputerMap or "
                                                                   "PartialInvisibility"},
                         "ahead": {"type": "number", "description": "Tiles in front of the player to put it, in place of at their feet"}})},
    {"name": "sounds", "description": "The mod's Doom sounds for the player (needs the dev game started with code mods): "
                                      "whether the level has Doom's or Delver's, how many of the game's own sounds were "
                                      "replaced (death, teleporter), how many sounds of pain were played (use hurt to "
                                      "drop the player's health), and the guns in the pack with the sound each fires with.",
     "inputSchema": obj({})},
    {"name": "automap", "description": "The mod's automap (needs the dev game started with code mods): whether it is up, its "
                                       "zoom, how much of the level has been seen and how many lines that makes. open opens or "
                                       "shuts it. key=true presses the game's map key instead, which opens the game's own map "
                                       "screen for the mod's code to replace. tiles sets the zoom, in tiles from the top of the "
                                       "map to its bottom. Take a screenshot to see it.",
     "inputSchema": obj({"open": {"type": "boolean", "description": "Open (true) or shut (false) the automap"},
                         "key": {"type": "boolean", "description": "Press the game's map key"},
                         "tiles": {"type": "number", "description": "Tiles from the top of the map to its bottom"}})},
    {"name": "monsters", "description": "The mod's monsters that hear and fight each other (needs the dev game started with code "
                                        "mods): what the last shot woke, who is fighting whom, and how many are awake. "
                                        "noise=true makes a shot's noise at the player; fire=true fires the gun in their hand; "
                                        "sleep=true first puts every monster back to sleep; set with on turns the nearest "
                                        "monster of one kind on the nearest of another, as if hit by it.",
     "inputSchema": obj({"noise": {"type": "boolean"}, "fire": {"type": "boolean"}, "sleep": {"type": "boolean"},
                         "set": {"type": "string", "description": "Part of the name of the monster that turns"},
                         "on": {"type": "string", "description": "Part of the name of the monster it turns on"}})},
    {"name": "kill", "description": "Kill monsters as the game does (their on-death triggers fire). The experience can "
                                    "bring up the level-up screen, which pauses the game: use resume after.",
     "inputSchema": obj({"name": {"type": "string", "description": "Part of a monster's name, or 'all'"},
                         "radius": {"type": "number", "description": "Only this near the player"}}, ["name"])},
    {"name": "trigger", "description": "Fire the entities with this id, as a trigger would.",
     "inputSchema": obj({"id": {"type": "string"}, "value": {"type": "string"}}, ["id"])},
    {"name": "use", "description": "Press use at what the player faces (after placing them, if asked).",
     "inputSchema": obj(PLACE)},
    {"name": "wait", "description": "Let the game run some frames, then return status.",
     "inputSchema": obj({"frames": {"type": "integer", "description": "Default 60 (a second)"}})},
    {"name": "resume", "description": "Close the menu or message over the game.", "inputSchema": obj()},
    {"name": "go_to_save", "description": "Stand where the player stood in their own game, facing their way, and take a picture: "
                                         "reads their save's player.dat (the slot saved last, or the one asked for; the game "
                                         "writes it when they quit to the title or change level), goes to its level (\"My map N\" "
                                         "is that My Maps slot) and places the view. Start the dev game with their My Maps "
                                         "(start with_my_maps) and a new game first.",
     "inputSchema": obj({"slot": {"type": "integer", "description": "Save slot 0, 1 or 2 (default: the one saved last)"},
                         "skill": {"type": "string", "description": "My Maps skill to load: easy, medium (default), hard or roguelike"},
                         "game_dir": {"type": "string", "description": "Delver's folder (default the Steam one)"},
                         "scale": PICTURE["scale"]})},
    {"name": "log", "description": "The game's recent messages.",
     "inputSchema": obj({"lines": {"type": "integer", "description": "How many (default 40)"},
                         "contains": {"type": "string", "description": "Only lines containing this"}})},
]


def ask(path, params=None, timeout=70):
    query = urllib.parse.urlencode({k: v for k, v in (params or {}).items() if v is not None})
    url = BASE + path + ("?" + query if query else "")
    try:
        with urllib.request.urlopen(url, timeout=timeout) as answer:
            return answer.headers.get("Content-Type", ""), answer.read()
    except urllib.error.HTTPError as problem:
        raise RuntimeError(problem.read().decode("utf-8", "replace"))
    except (urllib.error.URLError, ConnectionError, TimeoutError) as problem:
        raise RuntimeError("The dev game is not reachable (%s). Start it with the start tool "
                           "(or .\\tools\\devgame.ps1)." % problem)


def asked(path, params=None):
    return json.loads(ask(path, params)[1])


def text(value):
    return {"type": "text", "text": value if isinstance(value, str) else json.dumps(value, indent=1)}


def image(png):
    return {"type": "image", "data": base64.b64encode(png).decode("ascii"), "mimeType": "image/png"}


def picked(args, keys):
    out = {k: args[k] for k in keys if args.get(k) is not None}
    if isinstance(out.get("hud"), bool):
        out["hud"] = "1" if out["hud"] else "0"
    return out


def shot(params):
    kind, body = ask("/shot", params)
    if not kind.startswith("image/"):
        raise RuntimeError(body.decode("utf-8", "replace"))
    return body


def start(args):
    command = ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", os.path.join(REPO, "tools", "devgame.ps1"),
               "-Port", str(PORT)]
    if args.get("my_maps_dir"):
        command += ["-MyMapsDir", args["my_maps_dir"]]
    elif args.get("with_my_maps"):
        command.append("-WithMyMaps")
    if args.get("with_hd"):
        command.append("-WithHD")
    if args.get("code_mods"):
        command.append("-CodeMods")
    done = subprocess.run(command, capture_output=True, text=True, timeout=240)
    out = (done.stdout + done.stderr).strip()
    if done.returncode != 0:
        raise RuntimeError(out)
    return out


def call(name, args):
    if name == "start":
        return [text(start(args))]
    if name == "stop":
        return [text(asked("/quit"))]
    if name in ("status", "maps", "resume"):
        return [text(asked("/" + name))]
    if name == "new_game":
        return [text(asked("/newgame", picked(args, ["slot"])))]
    if name == "warp":
        return [text(asked("/warp", {"level": args["level"]}))]
    if name == "screenshot":
        return [image(shot(picked(args, list(PLACE) + list(PICTURE))))]
    if name == "look":
        return [text(asked("/look", picked(args, list(PLACE))))]
    if name == "walk":
        steps = max(2, int(args.get("steps", 4)))
        out = []
        for i in range(steps):
            t = i / (steps - 1)
            p = picked(args, ["lx", "ly", "lh"] + list(PICTURE))
            p["x"] = args["x0"] + (args["x1"] - args["x0"]) * t
            p["y"] = args["y0"] + (args["y1"] - args["y0"]) * t
            out.append(text("step %d: x=%.2f y=%.2f" % (i + 1, p["x"], p["y"])))
            out.append(image(shot(p)))
        return out
    if name == "tiles":
        return [text(asked("/tiles", picked(args, ["x", "y", "r"])))]
    if name == "entities":
        return [text(asked("/entities", picked(args, ["radius", "class"])))]
    if name == "god":
        return [text(asked("/god", {"on": "0" if args.get("on") is False else "1"}))]
    if name == "hurt":
        return [text(asked("/hurt", picked(args, ["hp"])))]
    if name == "lives":
        return [text(asked("/lives", {"press": "1" if args.get("press") else None, "do": args.get("do")}))]
    if name == "menu":
        return [text(asked("/menu", {"open": "1" if args.get("open") else None, "choose": args.get("choose")}))]
    if name == "pack":
        return [text(asked("/pack", picked(args, ["take"])))]
    if name == "items":
        return [text(asked("/items", picked(args, ["key", "drop"])))]
    if name == "powerups":
        return [text(asked("/powerups", picked(args, ["give", "ahead"])))]
    if name == "sounds":
        return [text(asked("/sounds", {}))]
    if name == "automap":
        return [text(asked("/automap", {"open": None if args.get("open") is None else ("1" if args.get("open") else "0"),
                                        "key": "1" if args.get("key") else None, "tiles": args.get("tiles")}))]
    if name == "monsters":
        return [text(asked("/monsters", {"noise": "1" if args.get("noise") else None, "fire": "1" if args.get("fire") else None,
                                         "sleep": "1" if args.get("sleep") else None, "set": args.get("set"), "on": args.get("on")}))]
    if name == "kill":
        return [text(asked("/kill", picked(args, ["name", "radius"])))]
    if name == "trigger":
        return [text(asked("/trigger", picked(args, ["id", "value"])))]
    if name == "use":
        return [text(asked("/use", picked(args, list(PLACE))))]
    if name == "wait":
        return [text(asked("/wait", picked(args, ["frames"])))]
    if name == "go_to_save":
        save = newest_save(args.get("game_dir") or GAME_DIR, args.get("slot"))
        got = asked("/spot", {"save": save, "skill": args.get("skill")})
        return [text({"save": save, **got}), image(shot({"scale": args.get("scale", 0.6), "hud": "0"}))]
    if name == "log":
        lines = ask("/log")[1].decode("utf-8", "replace").splitlines()
        if args.get("contains"):
            lines = [l for l in lines if args["contains"] in l]
        return [text("\n".join(lines[-int(args.get("lines", 40)):]))]
    raise RuntimeError("Unknown tool " + name)


GAME_DIR = os.environ.get("DOOMDELVER_GAME_DIR", r"C:\Program Files (x86)\Steam\steamapps\common\Delver")


def newest_save(game_dir, slot=None):
    """The player.dat of the player's own game: of the slot asked for, or the one saved last."""
    saves = os.path.join(game_dir, "save")
    if slot is not None:
        path = os.path.join(saves, str(slot), "player.dat")
        if not os.path.isfile(path):
            raise RuntimeError("No save in slot %s (%s)." % (slot, path))
        return path
    found = [os.path.join(saves, d, "player.dat") for d in ("0", "1", "2")]
    found = [p for p in found if os.path.isfile(p)]
    if not found:
        raise RuntimeError("No saved game in " + saves)
    return max(found, key=os.path.getmtime)


def reply(id_, result=None, error=None):
    message = {"jsonrpc": "2.0", "id": id_}
    if error is not None:
        message["error"] = error
    else:
        message["result"] = result
    sys.stdout.write(json.dumps(message) + "\n")
    sys.stdout.flush()


def main():
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            message = json.loads(line)
        except ValueError:
            continue
        method, id_ = message.get("method"), message.get("id")
        if id_ is None:
            continue   # a notification
        if method == "initialize":
            version = message.get("params", {}).get("protocolVersion", "2024-11-05")
            reply(id_, {"protocolVersion": version, "capabilities": {"tools": {}},
                        "serverInfo": {"name": "doomdelver-dev", "version": "1.0"}})
        elif method == "tools/list":
            reply(id_, {"tools": TOOLS})
        elif method == "tools/call":
            params = message.get("params", {})
            try:
                reply(id_, {"content": call(params.get("name"), params.get("arguments") or {})})
            except Exception as problem:
                reply(id_, {"content": [text(str(problem))], "isError": True})
        elif method == "ping":
            reply(id_, {})
        else:
            reply(id_, error={"code": -32601, "message": "Unknown method " + str(method)})


if __name__ == "__main__":
    main()
