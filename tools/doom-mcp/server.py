"""MCP server, and command-line client, for looking at a Doom map as Doom has it, beside its conversion.

Two halves:
- map data and measurements, from the converter's own reader and code (src/doomdelver/doomprobe/Probe.java,
  run on Delver's Java with the importer jar): the sector and the Delver tile at a point, the lines near it,
  how much of Doom's space each sector keeps in the conversion;
- pictures from a real Doom engine (UZDoom or GZDoom, which the user installs; none ships here): the engine
  is started with camera/ loaded, stands where it is told, takes its pictures and quits. `compare` takes the
  same view in the dev game (tools/devgame.ps1, already running in that level) and puts the two side by side.

As an MCP server it speaks over stdin/stdout (registered in .mcp.json as doomdelver-doom). As a client:
    python tools/doom-mcp/server.py info map=E1M1
    python tools/doom-mcp/server.py shot map=E1M1 x=1056 y=-3616 angle=90 out=shots
Every tool takes the same arguments either way; pictures are written to `out` (default: the folder you are in).

Where things are: tools/doom-mcp/local.json (not committed), or the environment:
    {"engine": "C:/.../uzdoom.exe", "wad": "C:/.../doom.wad", "game_dir": "C:/.../Delver"}
    DOOMDELVER_DOOM_ENGINE, DOOMDELVER_WAD, DOOMDELVER_GAME_DIR
"""
import base64
import glob
import io
import json
import math
import os
import shutil
import subprocess
import sys
import tempfile
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, "..", ".."))
PORT = int(os.environ.get("DOOMDELVER_DEV_PORT", "47812"))
WORK = os.path.join(os.environ.get("LOCALAPPDATA") or tempfile.gettempdir(), "DoomDelverDev", "doom")


def local():
    path = os.path.join(HERE, "local.json")
    if os.path.isfile(path):
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    return {}


def setting(name, env, default=None):
    return os.environ.get(env) or local().get(name) or default


def game_dir():
    return setting("game_dir", "DOOMDELVER_GAME_DIR", r"C:\Program Files (x86)\Steam\steamapps\common\Delver")


def wad_of(args):
    wad = args.get("wad") or setting("wad", "DOOMDELVER_WAD")
    if not wad:
        for near in (REPO, os.path.abspath(os.path.join(REPO, "..", "..", ".."))):   # a worktree sits three folders down
            for name in ("doom.wad", "doom1.wad", "doom2.wad", "freedoom1.wad", "freedoom2.wad"):
                if os.path.isfile(os.path.join(near, name)):
                    return os.path.join(near, name)
        raise RuntimeError("No WAD: pass wad=..., or name one in tools/doom-mcp/local.json (\"wad\") or DOOMDELVER_WAD.")
    if not os.path.isfile(wad):
        raise RuntimeError("No such WAD: " + wad)
    return os.path.abspath(wad)


def engine():
    path = setting("engine", "DOOMDELVER_DOOM_ENGINE")
    if not path:
        for name in ("uzdoom", "gzdoom", "vkdoom", "lzdoom"):
            path = shutil.which(name)
            if path:
                break
    if not path or not os.path.isfile(path):
        raise RuntimeError("No Doom engine found. Install UZDoom or GZDoom and name its exe in tools/doom-mcp/local.json "
                           "(\"engine\") or DOOMDELVER_DOOM_ENGINE. The map data tools work without one.")
    return path


# ---------------------------------------------------------------- the probe (map data, measurements)

def probe(*words):
    java = os.path.join(game_dir(), "jre-x64-windows", "bin", "java.exe")
    jars = [os.path.join(REPO, "mod", "DoomDelver", "importer", "DoomDelverImporter.jar"), os.path.join(game_dir(), "delver.jar")]
    for needed in [java] + jars:
        if not os.path.isfile(needed):
            raise RuntimeError("Not found: " + needed)
    source = os.path.join(HERE, "src", "doomdelver", "doomprobe", "Probe.java")
    build = os.path.join(HERE, "build")
    built = os.path.join(build, "doomdelver", "doomprobe", "Probe.class")
    newest = max(os.path.getmtime(p) for p in [source] + jars)
    if not os.path.isfile(built) or os.path.getmtime(built) < newest:
        os.makedirs(build, exist_ok=True)
        done = subprocess.run(["javac", "-Xlint:-options", "--release", "8", "-encoding", "UTF-8", "-cp", os.pathsep.join(jars),
                               "-d", build, source], capture_output=True, text=True)
        if done.returncode != 0:
            raise RuntimeError("javac: " + done.stdout + done.stderr)
    done = subprocess.run([java, "-cp", os.pathsep.join([build] + jars), "doomdelver.doomprobe.Probe"] + [str(w) for w in words],
                          capture_output=True, text=True, timeout=300)
    if done.returncode != 0:
        raise RuntimeError((done.stderr or done.stdout).strip().splitlines()[-1] if (done.stderr or done.stdout).strip() else "the probe failed")
    return json.loads(done.stdout.strip().splitlines()[-1])


# ---------------------------------------------------------------- pictures from the Doom engine

def views_of(args):
    """The views asked for: one from x/y/angle, or several from views=[{x, y, angle, z, pitch}, ...]."""
    views = args.get("views")
    if isinstance(views, str):
        views = json.loads(views)
    if not views:
        views = [{k: args[k] for k in ("x", "y", "z", "angle", "pitch") if args.get(k) is not None}]
    for v in views:
        if "x" not in v or "y" not in v:
            raise RuntimeError("A view needs x and y (Doom map units).")
    return views


def dev_fov():
    """The dev game's field of view (up and down, degrees), as its options have it."""
    try:
        with open(os.path.join(os.path.dirname(WORK), "save", "options.txt"), encoding="utf-8") as f:
            return float(json.load(f).get("fieldOfView", 67))
    except (OSError, ValueError):
        return 67.0


def doom_shots(args, views):
    """Starts the engine, takes one picture per view, quits. Returns the pictures' PNG bytes."""
    exe, wad = engine(), wad_of(args)
    os.makedirs(WORK, exist_ok=True)
    ini = os.path.join(WORK, "engine.ini")
    if not os.path.isfile(ini):
        with open(ini, "w", encoding="utf-8") as f:
            f.write("[GlobalSettings]\nwin_w=1280\nwin_h=720\nwin_maximized=false\nvid_fullscreen=false\nqueryiwad=false\n")
    # The engine's field of view is across a 4:3 screen; Delver's is up and down.
    fov = float(args.get("fov") or math.degrees(2 * math.atan(math.tan(math.radians(dev_fov()) / 2) * 4 / 3)))
    files, script = [], ["wait %d" % int(args.get("settle", 40))]
    for i, v in enumerate(views):
        png = os.path.join(WORK, "shot-%d.png" % i).replace("\\", "/")
        if os.path.isfile(png):
            os.remove(png)
        files.append(png)
        z = v.get("z")
        script += ["netevent ddlook:%s:%s:%s:%s:%s" % (float(v["x"]), float(v["y"]), "f" if z is None else float(z),
                                                         float(v.get("angle", 0)), float(v.get("pitch", 0))),
                   "wait 6", "screenshot \"%s\"" % png, "wait 3"]
    cfg = os.path.join(WORK, "shots.cfg")
    with open(cfg, "w", encoding="utf-8") as f:
        f.write("; ".join(script + ["quit"]) + "\n")   # one line: the engine's waits only hold back the rest of their own line
    command = [exe]
    iwad = args.get("iwad") or setting("iwad", "DOOMDELVER_IWAD")
    if iwad and os.path.abspath(iwad) != wad:
        command += ["-iwad", iwad, "-file", wad, os.path.join(HERE, "camera")]
    else:
        command += ["-iwad", wad, "-file", os.path.join(HERE, "camera")]
    command += ["-config", ini, "-nosound", "-skill", str(int(args.get("skill", 3)))]
    if not args.get("monsters"):
        command.append("-nomonsters")
    command += ["+vid_fullscreen", "0", "+screenblocks", "12", "+crosshair", "0", "+r_drawplayersprites", "0", "+show_messages", "0",
                "+con_notifytime", "0", "+fov", "%.1f" % fov, "+map", args["map"], "+exec", cfg.replace("\\", "/")]
    try:
        subprocess.run(command, capture_output=True, timeout=int(args.get("timeout", 90)))
    except subprocess.TimeoutExpired:
        raise RuntimeError("The Doom engine did not finish in time (is the map name right, and the WAD one it can play?).")
    out = []
    for png in files:
        if not os.path.isfile(png):
            raise RuntimeError("The Doom engine took no picture (map %s of %s)." % (args["map"], wad))
        with open(png, "rb") as f:
            out.append(f.read())
    return out


def dev(path, params=None, timeout=60):
    url = "http://127.0.0.1:%d%s" % (PORT, path)
    if params:
        url += "?" + urllib.parse.urlencode({k: v for k, v in params.items() if v is not None})
    try:
        with urllib.request.urlopen(url, timeout=timeout) as answer:
            return answer.read()
    except OSError as problem:
        raise RuntimeError("The dev game doesn't answer (%s). Start it with tools/devgame.ps1 and go to the map's level first." % problem)


def delver_shot(grid, v, args):
    """The same view in the dev game: the place in tiles, looking at a point one tile ahead."""
    u = grid["unitsPerTile"]
    x, y = (float(v["x"]) - grid["minX"]) / u + 1, (grid["maxY"] - float(v["y"])) / u + 1
    a, pitch = math.radians(float(v.get("angle", 0))), math.radians(float(v.get("pitch", 0)))
    params = {"x": "%.3f" % x, "y": "%.3f" % y, "lx": "%.3f" % (x + math.cos(a)), "ly": "%.3f" % (y - math.sin(a)),
              "scale": args.get("scale", 1), "hud": "0", "frames": 6}
    if v.get("z") is not None:
        params["z"] = "%.3f" % (float(v["z"]) / grid["heightUnitsPerTile"] - 0.5)
    place = json.loads(dev("/look", {k: params[k] for k in params if k in ("x", "y", "z", "lx", "ly")}).decode("utf-8"))
    if pitch:
        return dev("/shot", {"yrot": "%.3f" % pitch, "scale": params["scale"], "hud": "0", "frames": 4}), place
    return dev("/shot", {"scale": params["scale"], "hud": "0", "frames": 4}), place


def side_by_side(left, right, labels):
    """Two pictures at one height next to each other, with a strip naming them. Needs Pillow; without it, None."""
    try:
        from PIL import Image, ImageDraw
    except ImportError:
        return None
    a, b = Image.open(io.BytesIO(left)).convert("RGB"), Image.open(io.BytesIO(right)).convert("RGB")
    h = 540
    a = a.resize((max(1, a.width * h // a.height), h))
    b = b.resize((max(1, b.width * h // b.height), h))
    sheet = Image.new("RGB", (a.width + b.width + 6, h + 18), (20, 20, 20))
    sheet.paste(a, (0, 18))
    sheet.paste(b, (a.width + 6, 18))
    draw = ImageDraw.Draw(sheet)
    draw.text((4, 3), labels[0], fill=(255, 220, 120))
    draw.text((a.width + 10, 3), labels[1], fill=(140, 220, 255))
    out = io.BytesIO()
    sheet.save(out, "PNG")
    return out.getvalue()


# ---------------------------------------------------------------- tools

def obj(props=None, required=None):
    schema = {"type": "object", "properties": props or {}}
    if required:
        schema["required"] = required
    return schema


WAD = {"wad": {"type": "string", "description": "The WAD file (default: the one in local.json, or a Doom WAD in the repository folder)"}}
MAP = {**WAD, "map": {"type": "string", "description": "The map's name in the WAD, e.g. E1M1 or MAP01"}}
VIEW = {
    "x": {"type": "number", "description": "Where to stand: Doom map units, east"},
    "y": {"type": "number", "description": "Where to stand: Doom map units, north"},
    "angle": {"type": "number", "description": "Which way to face, in degrees as Doom counts them: 0 east, 90 north (default 0)"},
    "z": {"type": "number", "description": "Height of the feet in Doom units (default: on the floor there)"},
    "pitch": {"type": "number", "description": "Look up (positive) or down, in degrees (default 0)"},
    "views": {"type": "array", "description": "Several views in one go instead: [{x, y, angle, z, pitch}, ...]", "items": {"type": "object"}},
    "monsters": {"type": "boolean", "description": "Leave Doom's monsters in (default: none, so nothing moves or attacks)"},
    "skill": {"type": "integer", "description": "Doom's skill, 1 to 5 (default 3)"},
    "fov": {"type": "number", "description": "The engine's field of view (default: what matches the dev game's)"},
    "iwad": {"type": "string", "description": "The game's own WAD, when `wad` is a community map that needs one"},
}

TOOLS = [
    {"name": "maps", "description": "The maps in a WAD.", "inputSchema": obj(WAD)},
    {"name": "info", "description": "A Doom map in numbers, the grid the converter puts it on (how a Doom place becomes a Delver "
                                    "tile), and how much of Doom's open space ends up in a tile of its own sector, of the same "
                                    "heights, of other heights, or solid.",
     "inputSchema": obj(MAP, ["map"])},
    {"name": "at", "description": "A point of a Doom map: its sector (heights, flats, light, special, tag), the Delver tile it "
                                  "becomes with that tile's heights, and the Doom lines near it with their textures and specials.",
     "inputSchema": obj({**MAP, "x": VIEW["x"], "y": VIEW["y"], "radius": {"type": "number", "description": "Lines within this many units (default 96)"}},
                        ["map", "x", "y"])},
    {"name": "sector", "description": "One sector of a Doom map: heights, flats, its lines, its middle, how many tiles it got.",
     "inputSchema": obj({**MAP, "sector": {"type": "integer", "description": "The sector's number"}}, ["map", "sector"])},
    {"name": "lost", "description": "The sectors of a Doom map that lose the most area in the conversion (their space ends up in "
                                    "a tile of other heights or a solid one), each with a spot to look at.",
     "inputSchema": obj({**MAP, "count": {"type": "integer", "description": "How many (default 15)"}}, ["map"])},
    {"name": "shot", "description": "Pictures of a Doom map from a real Doom engine (UZDoom or GZDoom), standing where told.",
     "inputSchema": obj({**MAP, **VIEW}, ["map"])},
    {"name": "compare", "description": "The same view in Doom and in the conversion, side by side: the Doom engine's picture and "
                                       "the dev game's. The dev game must be running in that map's level (doomdelver-dev: start, "
                                       "warp); places are given in Doom's units and turned into tiles.",
     "inputSchema": obj({**MAP, **VIEW}, ["map"])},
]


def text(value):
    return {"type": "text", "text": value if isinstance(value, str) else json.dumps(value, indent=1)}


def image(png):
    return {"type": "image", "data": base64.b64encode(png).decode("ascii"), "mimeType": "image/png"}


def call(name, args):
    if name == "maps":
        return [text(probe("maps", wad_of(args)))]
    if name == "info":
        return [text(probe("info", wad_of(args), args["map"]))]
    if name == "at":
        return [text(probe("at", wad_of(args), args["map"], args["x"], args["y"], args.get("radius", 96)))]
    if name == "sector":
        return [text(probe("sector", wad_of(args), args["map"], int(args["sector"])))]
    if name == "lost":
        return [text(probe("lost", wad_of(args), args["map"], int(args.get("count", 15))))]
    if name == "shot":
        views = views_of(args)
        out = []
        for v, png in zip(views, doom_shots(args, views)):
            out += [text("Doom, %s at %s, %s facing %s" % (args["map"], v["x"], v["y"], v.get("angle", 0))), image(png)]
        return out
    if name == "compare":
        views = views_of(args)
        grid = probe("info", wad_of(args), args["map"])["grid"]
        level = json.loads(dev("/status").decode("utf-8")).get("level") or {}
        out = [text("The dev game is in %s (%s)." % (level.get("name"), level.get("file")))]
        for v, doom in zip(views, doom_shots(args, views)):
            delver, place = delver_shot(grid, v, args)
            label = "%s at %s, %s facing %s" % (args["map"], v["x"], v["y"], v.get("angle", 0))
            both = side_by_side(doom, delver, ["Doom: " + label, "Doom Delver: tile %.2f, %.2f" % (
                (float(v["x"]) - grid["minX"]) / grid["unitsPerTile"] + 1, (grid["maxY"] - float(v["y"])) / grid["unitsPerTile"] + 1)])
            out.append(text(label))
            out += [image(both)] if both else [image(doom), image(delver)]
        return out
    raise RuntimeError("Unknown tool " + str(name))


# ---------------------------------------------------------------- MCP over stdin/stdout, or the command line

def reply(id_, result=None, error=None):
    message = {"jsonrpc": "2.0", "id": id_}
    if error is not None:
        message["error"] = error
    else:
        message["result"] = result
    sys.stdout.write(json.dumps(message) + "\n")
    sys.stdout.flush()


def serve():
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
                        "serverInfo": {"name": "doomdelver-doom", "version": "1.0"}})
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


def client(words):
    """tool key=value ...: runs one tool, prints its text and writes its pictures to out= (default: here)."""
    args = {}
    for word in words[1:]:
        key, _, value = word.partition("=")
        try:
            args[key] = json.loads(value)
        except ValueError:
            args[key] = value
    out_dir, name = str(args.pop("out", ".")), str(args.pop("name", words[0]))
    pictures = 0
    for part in call(words[0], args):
        if part["type"] == "text":
            print(part["text"])
        else:
            os.makedirs(out_dir, exist_ok=True)
            pictures += 1
            path = os.path.abspath(os.path.join(out_dir, "%s-%s-%d.png" % (name, args.get("map", "map"), pictures)))
            with open(path, "wb") as f:
                f.write(base64.b64decode(part["data"]))
            print("picture: " + path)


if __name__ == "__main__":
    if len(sys.argv) > 1:
        try:
            client(sys.argv[1:])
        except Exception as problem:
            sys.exit("doom: " + str(problem))
    else:
        serve()
