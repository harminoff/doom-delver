# Doom Delver

A mod for [Delver](https://store.steampowered.com/app/249630/Delver/) (Steam app 249630, installed game version v1.08).

## Layout

| Path | What it is |
|---|---|
| `mod/DoomDelver/` | The mod itself. This folder is what the game loads and what gets uploaded to the Workshop. |
| `java-src/` | Source for code-mod experiments (optional). `tools/build-java.ps1` compiles it into `mod/DoomDelver/java/`. Only DelvEdit loads these classes; the game does not. |
| `tools/` | Setup and build scripts. |
| `reference/` | Local reference material, git-ignored. Rebuild it with `tools/setup-reference.ps1`. |
| `reference/base-game/` | Every asset from the installed `delver.jar`: `data/*.dat`, textures, levels, audio, generator rooms. Copy from here to override. |
| `reference/delver-decompiled/` | The installed game's own classes, decompiled. This is the exact v1.08 API, so use it as the source of truth. |
| `reference/delverengine/` | The open-source engine from GitHub. It is newer than the shipped game (some packages have moved), but it has comments, JSON schemas (`jsonschema/`) and the example mods `mods/TechDelver` and `test_mods/scripting_test`. |

## First-time setup

```powershell
.\tools\setup-reference.ps1   # clone the engine, extract the base assets, decompile the game
.\tools\link-mod.ps1          # junction <Delver>\mods\DoomDelver -> mod\DoomDelver
```

Then start Delver. New mods are enabled by default. To turn them on or off, use **Manage Mods** on the main menu.

## How Delver loads mods

The game searches `.` (the base game), then each folder in `<Delver>\mods\`, then the Workshop items you subscribe to. If more than one mod has the same file, the last one wins.

- **Override by path:** put a file at the same relative path as in `reference/base-game/` (for example `textures/...`, `levels/...`, `audio/...`, `generator/...`, `splash/...`).
- **Merged data files:** these files in `data/` are merged with the base game rather than replacing it, so a mod only needs the entries it adds or changes: `entities.dat`, `items.dat`, `monsters.dat`, `spritesheets.dat`, `tiles.dat`, `shaders.dat`, `animations.dat`, `strings.dat`, `game.dat`, `hud.dat`.
- **Removing base files:** list paths in `data/excludes.dat` (a JSON array).
- **Replacing the item data:** `data/game.dat`'s `itemDataFiles` names the item files the game reads, from the base game and every mod (default `items.dat`). Merging can only add or replace items by name, never take one away, so Doom Delver names a file of its own (see **Item pool**).
- **Levels and rooms:** edit them with `DelvEdit.exe` in the game folder.
- **Code: editor only.** The engine can load precompiled `.class` files from `<mod>/java/<package path>/`, but only `DelvEdit.exe` turns that loader on, and only when it is started with the argument `enable-mod-classes=true`. The game itself (`delver.exe`) never does, so players never get Java code mods. Workshop mods have to work with data and assets alone.
- **Workshop metadata:** `modInfo.json` (`{workshopId, title, image}`) and `modPreview.png` sit at the mod root.
- **Uploading:** `tools/package-workshop.ps1` makes `dist/DoomDelver`, a clean copy of the mod as committed, and checks it. That folder is what gets uploaded, from DelvEdit's *File > Upload Mod to Workshop*; a working copy can hold things that must not ship. The steps, the page's description and what to test as a subscriber are in `workshop/UPLOAD.md` and `workshop/description.txt`.

## Converting community maps: `wad2delver` (prototype)

`tools/wad2delver.ps1` converts maps from a Doom WAD (IWAD or PWAD) into Delver levels inside the mod. It builds the converter (`tools/wad2delver/src`) against `delver.jar` and runs it on the game's own Java 8, so levels are saved by the game's own code.

```powershell
.\tools\wad2delver.ps1 some.wad                        # convert every map in the WAD
.\tools\wad2delver.ps1 some.wad MAP01 MAP03            # convert only these maps
.\tools\wad2delver.ps1 some.wad -List                  # list the maps in a WAD
.\tools\wad2delver.ps1 some.wad -PreviewDir previews   # also write a top-down PNG per map
.\tools\wad2delver.ps1 some.wad -Skill easy            # monsters and items for Doom's easy skill (default medium)
.\tools\wad2delver.ps1 some.wad -NoThings              # layout only: no monsters, items or set pieces
.\tools\wad2delver.ps1 some.wad -NoTextures            # Delver's default wall, floor and ceiling everywhere
.\tools\wad2delver.ps1 -Check                         # check the mod (see Checking the mod)
.\tools\wad2delver.ps1 -WriteTestWad testmap.wad       # our own original test WAD: one map in Doom, UDMF and Hexen formats
```

Each map is saved as `mod\DoomDelver\levels\<wad>-<map>.bin` (`-ModDir` picks another mod) and appended to the mod's `data\dungeons.dat`, so the game plays the maps in order:
- Entries already in `dungeons.dat` are left as they are, so hand edits survive, and re-running doesn't add duplicates.
- `-NoDungeons` skips this step.
- A map that fails to convert, such as one in an unsupported format, is reported and the rest still convert.

**In-game map selector:** after converting, the tool rebuilds a hub level and makes it the first entry in `dungeons.dat`, so a new game starts there. The hub is `levels/map-select.bin`, built by `HubBuilder.java` and `Gallery.java`. It is a gallery: one framed picture per map, and walking into a picture enters its map. Nothing opens by itself. (It used to be a pop-up menu in Delver's dialogue window, which opened on arrival and again whenever the player stepped back on its pad.)
- **The hall** runs west to east, three tiles wide, with pictures on both long walls, one to every two tiles. The player starts in the middle, facing east.
  - West of the start hang this mod's maps, in `dungeons.dat` order, the first nearest the start.
  - East of it are 30 spots for the player's own maps (My Maps, below), slot 1 nearest the start. An empty spot is bare wall.
  - Signs at the start say which way is which, and a sign on the south wall explains how to add maps (press Use on it).
- **A picture** is the game's own painting mesh (`meshes/painting_1.obj`), which shows the right three quarters of its texture on the canvas and takes its frame's colours from the left quarter. `Gallery.writePicture` writes one texture per map, `textures/gallery-<level>.png`: a wooden strip, and the level from above with north at the top, floors shaded by height, the start in green and the ways out in orange. The map's name is on a sign under it.
- **Entering:** a thin touch box against the wall in front of the picture is a `TriggeredWarp`. The player has to walk right up to the wall to touch it.
- **Getting back:** each converted map has a "BACK TO MAP SELECT" portal next to its start. It's an exit warp that returns to the hub, to a marker a tile and a half in front of the map's own picture (`frame-<level>`), facing the hall. Maps converted before the gallery come back to the start (`hub-arrival`).
- **Rebuilding:** after editing `dungeons.dat` by hand, run `.\tools\wad2delver.ps1 -HubOnly`. It also writes the pictures.
- **My Maps slots:** for each of the 30 spots the hub has a prefab placeholder on the wall, the marker in front of it, and hidden warps in a closed passage: one to `levels/mymaps-NN.bin` and one per skill to `levels/mymaps-NN-easy.bin`, `-medium.bin` and `-hard.bin`. The passage is also where exits that lead on to a next map arrive. Players fill them with the importer (below).
- **Turning parts off:** `-NoHub` skips the hub, and `-NoReturn` leaves out the return portals.
- **Checked offline, not in game:** which way each painting faces was worked out with the game's own drawing maths, and `-Check` loads the hub and confirms every picture's level exists. How the hall, the pictures and the signs look, and walking into a picture, haven't been seen in game yet.

**Players' own maps: the importer and My Maps.** `mod/DoomDelver/importer/` ships with the mod.
- **Running it:** players double-click `Import Maps.bat`. It finds Delver (next to the mod folder, via the Workshop folder, or Steam's registry path) and runs `DoomDelverImporter.jar` on Delver's own Java with `delver.jar` on the class path, so players install nothing.
- **What it does:** it imports maps from any WAD the player owns (a game's own IWAD, a community PWAD, or their own maps), and levels made in DelvEdit, into a separate local mod, `<Delver>\mods\DoomDelver-MyMaps`.
  - The Workshop copy of Doom Delver is managed by Steam and loads after local mods, so player maps can't live in it.
  - The My Maps mod only uses file names Doom Delver never ships: `levels/mymaps-NN.bin`, `textures/gallery-mymaps-NN.png` (each map's picture) and `data/mymaps-list.json`.
  - Its `data/entities.dat` defines a framed picture for each slot it has filled (`Doom Delver My Maps/Frame NN`: the painting, its name and the way in), which fills the hub's placeholder for that slot (entity data merges across mods, whatever the load order).
  - A My Maps folder made for the old menu is brought up to date the next time the importer opens it: every map gets its picture and frame, and its return portals are pointed at that picture. Logic in `MyMaps.java`; window in `Importer.java`.
  - **Difficulty is chosen in game.** The importer converts each map once per Doom skill (`levels/mymaps-NN-easy.bin`, `-medium`, `-hard`) and no longer asks. Walking into the map's picture opens a three-line menu in the game's dialogue window (`data/mymaps-skill-NN.json`), and each choice fires that skill's hidden warp in the hub. Closing the menu leaves three seconds to step away before it can open again. An exit that leads on to a next map goes to it at the same skill. Slots with one level (a DelvEdit level, or a map imported before this) are entered directly, as before.
  - **Roguelike.** Each map is converted a fourth time as `levels/mymaps-NN-roguelike.bin`, a fourth line in the same menu (the hub has a hidden warp per slot for it, so it needs the hub of this version). It is the medium skill's map filled by Delver (`Converter.Options.roguelike`, `Things.roguelike`): each monster becomes a `MonsterSpawner` with an empty name, for which the game picks any monster of the theme (`DUNGEON` for Doom's weak monsters, `CAVE` or `SEWER` for the middle ones, `UNDEAD` for the heavy ones), and weapons, ammo other than bullets, health, armor and power-ups become `ItemSpawner`s of a fitting kind with no item named (a weapon a random gun or ammo of the mod's item pool). The game rolls both when the level is first entered. Keys, bullets, the small bonuses, the cyberdemon, the spider mastermind and a boss whose death acts in the map stay as they are. A slot imported before this has three levels and a three-line menu until it is imported again.
  - **Fast doors.** A door worked by one of Doom's fast ("blazing") door lines opens and shuts in a quarter of the time (`Fixtures.fastDoor`; `Door.speed` is private and is the time taken, 60 frames by default).
  - **Doom textures** (`Art.java`) are optional and come from a WAD the player owns; none ship with the mod. The game gathers the texture sets of every mod (`data/walltextures.dat`: a picture cut into equal cells, named on a tile by set and number), so the importer draws the textures a map uses into sets of its own in the My Maps mod and the converted tiles name those. A flat is one 64 by 64 cell. A wall texture is composed from its patches (`TEXTURE1`/`TEXTURE2`, `PNAMES`, `PLAYPAL`) and cut into strips 64 wide, each a cell 64 by 128, two tiles high (`rowScale` 2); the strip a wall face gets goes by its tile's place along the wall, so a wide texture runs across several tiles. A tile names its texture with a byte, so a set holds 128 cells and there are as many sets as needed; `data/doomdelver-art.txt` lists every cell, and a cell keeps its place for good because levels already converted name it by number. Textures are looked up in the map's own WAD first, then in the game's. Liquids keep Delver's tiles (a tile is a liquid by its texture). The game's sky is a sheet of cloud pieces on a mesh of its own, not a picture that wraps round, so Doom's sky gets a dome of its own (`Art.sky`: `meshes/doomdelver-sky.obj`, the size of the game's sky mesh, and the sky texture four times over as one picture), named on the level's `SkyboxArea`. Offsets and pegging aren't followed, so textures don't line up as in Doom. A door panel is the game's own door mesh, which takes a picture file and not a cell, so each panel gets a picture of its own made from the door's texture (`Art.door`, the upper texture of the lines round the door's sector), squeezed to the tile a panel is high. A thin column (see **Thin columns**) is likewise a box mesh of the column's own size with its wall texture on it (`Art.pillar`), in place of a Delver column. The sky's rows run from 10 degrees under the horizon to 40 over, as Doom draws them; the dome above takes one colour, the average of the sky's top row, which the upper rows fade into. A tile has no animation frames, so Doom's animated and switch textures are still pictures.
  - **Thin walls** (`ThinWalls.java`, an experiment, off unless asked for, needs Doom textures). A Delver wall is a whole tile, so a Doom wall a quarter of a tile thick with windows in it comes out as fat blocks and tunnels. This pass runs last, after reachability and everything else has been worked out with the tiles as they were, and changes only how such a tile is shown: the tile is opened at the heights of the room beside the wall, the wall becomes a solid box mesh of its real thickness (`Art.pillar`), and a window in it becomes a sill box (solid) and a lintel box. The player still can't cross. The solid part of a tile is cut into boxes along x and y, so corners and wall ends are done; a slanted wall, which would need many boxes, is not. An open tile beside one it changed, holding a sliver of Doom's wall (up to half the tile, in one or two boxes: the post where a window meets a building's corner, E1M2's south hall), gets that sliver as boxes too, so the wall reaches the corner instead of stopping short with the sky in the gap. A window is changed whole or not at all: if one tile of its frame can't be done, none of that frame's tiles are, so a thin piece never stands beside a tile-deep one. A box shows one texture on its sides that run along x and another on those that run along y, each from the Doom line on that face, so a post's end is not its side. The far side of the wall shares the tile's one floor and ceiling, so a strip of the room's floor and ceiling shows beyond it where the two sides differ.
  - **Doom item sprites** (`Art.sprite`) are optional too. The sprites of ammo, the two small bonuses, keys and the barrel are drawn into a sprite set of the My Maps mod (`data/spritesheets.dat`, 64-pixel cells, each sprite at the bottom middle of its cell), and the second set of the mod's things that My Maps already writes for sounds (`Doom Delver SFX`) names them; a barrel becomes a `Breakable` drawn as a sprite. That set is written once there are sounds or sprites and from then on, since maps name it. Guns are left alone because an item's picture is also how it looks in the hand, and health, armour and power-ups are Delver items, not the mod's. Decorations that stand on the floor become `Sprite` entities placed straight into the level (`Things.sprite`, 128-pixel cells two tiles a side, Doom's own size), with a `Light` for the ones that give light. Hanging ones (`Art.hanging`) go in a set of their own whose pictures sit at the top of their cells and which is drawn hanging down from the ceiling (`y_offset` 1.5); without Doom's sprite they keep the game's chains.
  - **Doom monster sprites** (`Sounds.FRAMES`) are optional as well. Each of the mod's monsters gets a run of cells in one sprite set (`Art.block`): Doom's frames for walking, attacking, flinching and dying, seen from the front, as Delver's own monsters always are. The second set of the mod's monsters that My Maps writes for sounds then names that set, with each animation's start and end moved to the run and whatever happens on a frame (the hit, the shot) moved along in proportion. A monster whose frames are too big for a 128-pixel cell (the cyberdemon, the spider mastermind) gets a set of 256-pixel cells, four tiles a side, only as many rows tall as it uses. Sprite lumps that hold two frames (`SPIDA1D1`: frame A, and frame D mirrored) are read both ways. A monster missing from the player's WAD keeps Delver's look.
  - **Floors that rise by a texture's height** (specials 30 and 96, `Specials.Kind.RAISE_BY_TEXTURE`) need the sizes of textures, which are in a WAD's `TEXTURE1`. The importer always opens the map's WAD and the game's for them, whether or not Doom's textures are used for looks; without a WAD that has them the line does nothing, as before. Unlike other rising floors these are kept when they only tie on reachable area (E4M7's, and E3M2's at some skills); E2M2's still cuts off a few tiles and is left out.
  - **Map names** (`MapNames.java`, on by default): a map takes its own name from a `MAPINFO`-style lump in its WAD, or, for a Doom game's own WAD, from the names the game gives its maps.
  - **Lighting** is a setting of the importer (`Converter.Options.lighting`: `pools`, `sectors` or `even`), remembered between runs.
  - **Doom sounds** (`Sounds.java`) are optional and come from a WAD the player owns; none ship with the mod. The importer writes the WAD's `DS*` lumps as 16-bit WAV files into the My Maps mod (`audio/doomdelver`; the game's WAV reader takes 16-bit only), and writes there a second set of the mod's monsters (theme `DOOMDELVER SFX`, in `data/monsters.dat`) and of its guns, ammo and bonuses (category `Doom Delver SFX`, in `data/entities.dat`) that play them. Both are copied from Doom Delver's own data each time, so tuning carries over. Maps converted with sounds on name that set; doors (Doom's fast doors their own pair), lifts, slow floors, crushers, switches and the exit switch get Doom's sounds directly (`Sounds.applyToFixtures`; a grinding loop goes on one entity of a mechanism, not on every tile of it). The player's own sounds and the teleporter's are file names inside the game's code, so they stay Delver's. A second set, because the game takes a file or definition from the last mod that has it and Workshop mods load after the mods folder, so My Maps can't replace anything of Doom Delver's (which is also why the starting pistol, defined in `player.dat`, keeps Delver's sound).
  - **Doom music** (`Music.java`) is optional too, and also from a WAD the player owns. Doom's music is a score (a `MUS` or MIDI lump), and Delver plays recordings, so the importer plays the score itself: `MUS` is turned into a MIDI sequence, and Java's software synthesizer (in the game's own Java 8, reached by name since playing into a stream isn't in its public interface) renders it with the computer's MIDI instruments to a 16-bit, 22 kHz mono WAV in the My Maps mod, `audio/music/doomdelver/mymaps-NN.wav`. The lump is the one Doom itself would play for the map (`D_E1M1`, Doom II's table for `MAPnn`, Heretic's `MUS_E1M1`), from the map's own WAD if it has it, else from the game WAD the player chose. A level's music is named by the warp into it (`TriggeredWarp.music`, copied to `Level.music`), and every way into a slot is one of the hub's hidden warps, so the hub names that fixed file for each slot (it needs the hub of this version) and a slot without the file is silent. Each slot remembers what its track was made from (`music` in `mymaps-list.json`), so an unchanged track isn't rendered again. `MAPINFO` music and lumps in OGG or MP3 aren't handled.
- **The window** (`Importer.java`):
  - **Getting a WAD in:** choose a file, or drop files anywhere on the window or on `Import Maps.bat`. One file opens for a look; several are imported whole. A `.zip` or `.pk3` is opened for the first WAD in it that has maps, which is unpacked with its text file into the My Maps mod's `wads` folder (`MyMaps.wadFrom`). The last folder used is remembered.
  - **Before importing:** every map is selected, and the one clicked is drawn from above, as its picture in the game will show it.
  - **Importing again replaces:** a map already in My Maps keeps its place and any name the player gave it, so a WAD can be imported again without making duplicates. **Update all** does that for every map, from the WAD each came from (the list remembers the path); use it after the mod updates.
  - **My Maps list:** move up and down (maps hang in this order; `MyMaps.move` swaps two slots' files and points every level's ways back and ways on at the new slots), rename, and remove several at once.
  - **What happened:** one line in plain words above the details log (how many were imported, doors that couldn't be fitted, the least complete map), with a progress bar while it works. **Play Doom Delver** gets the game ready and starts it (`ModSetup`, after the Delver HD app): in Delver's list of mods (`save/modslist.dat`) it switches on this importer's own Doom Delver (found by following links, so a junction to a checkout counts), My Maps and the required Workshop mods, and switches off any other copy of Doom Delver; **Mods...** lists every mod Delver can see, as the Delver HD app does: the ones Doom Delver needs are ticked and locked, other copies of Doom Delver are locked off, and the rest are the player's to switch, made in the list when Play is pressed. What the Delver HD app made for Delver HD (HD-Maps, found by its about.txt) follows Delver HD, and with Delver HD off, post processing is switched off too when it is set to Delver HD's filter, which plain Delver can't find and draws as a magenta screen. Delver reads the list only as it starts and writes it back while it runs, so a running Delver is closed first, after asking, as its own close button does. Then it starts the game through Steam. The line beside the button says what Play would switch, or which mod is missing. `ModSetup DELVER_FOLDER [LIST_FILE] [--keep-hd] [--apply]` is a dry run of the same from the command line.
  - **Finding it again:** on first run it offers a desktop and Start menu shortcut (also the **Add a shortcut** button), and it leaves an `Import Maps.bat` in the My Maps folder, which Steam's *Browse local files* for Delver leads to.
  - **Linux and macOS:** `import-maps.sh` and `Import Maps.command` look for Delver and its Java and start the same importer. They have not been run on either system.
- **Player guide:** `importer/README.txt` explains how to use the importer and how to make maps that convert well.
- **Building:** `.\tools\build-importer.ps1` builds the jar. The jar is committed, so the mod folder, and its Workshop upload, always include a working importer.
  - Rebuild it after changing the converter. The jar carries a fingerprint of the source it was built from, and `-Check` fails while that doesn't match the current source.
  - The build is repeatable: unchanged source gives a byte-identical jar, so rebuilding adds no noise to git.
- **Scripted use:** the same logic runs from the command line, as `doomdelver.wad2delver.MyMaps --dir DIR --wad FILE` (also `--delver-level`, `--remove`, `--list`, `--refresh`, `--update-all`, `--rename N NAME`, `--move N up|down`).
- **Checking:** `.\tools\wad2delver.ps1 -Check -With <My Maps folder>` checks a My Maps mod together with this one. It confirms that every slot with a level has a framed picture whose texture exists and which loads that level, that every slot level loads with its spawns resolving, and that its ways back arrive at a marker the hub has.
- **Tested on Windows only.** The Linux and macOS launchers above are untested, and shortcuts and the running-game notice are Windows features.

**Rules.** The converter and the importer accept any WAD, IWAD or PWAD; players may import the maps of any WAD they own for their own use. Publishing is different: maps converted from a commercial game's IWAD are never committed here or shipped with the mod, and before publishing a map converted from a PWAD, check the author's reuse terms in the text file that comes with the WAD, and give credit. Converted levels use Delver's art, plus the mod's own original liquid textures.

**Map formats** (readers in `DoomMap.java` and `Udmf.java`, translation in `HexenSpecials.java`):
- **Doom format**, as vanilla Doom and Boom maps use.
- **UDMF** (a `TEXTMAP` lump), the text format of GZDoom-era maps, in any namespace.
- **Hexen format** (maps with a `BEHAVIOR` lump), as ZDoom maps for Doom in that format use.
- The rest of the converter works in Doom terms, so the other formats are translated as they're read:
  - The ZDoom and Hexen namespaces use parameterised specials, which name their target in their arguments. Each one with a Doom counterpart becomes that Doom special:
    - doors (`Door_Raise`, `Door_Open`, `Door_LockedRaise`, `Generic_Door`) become the matching Doom door: a tagged one keeps whether it is used (a switch) or walked over, and a locked one keeps its key colour;
    - platforms become lifts (`Plat_DownWaitUpStay` and friends, `Generic_Lift`);
    - teleports keep their destination thing, found by its thing ID (`Teleport`, `Teleport_NoFog`). Teleports only monsters can trigger are monster closets and are skipped, like Doom's monster-only teleports;
    - exits become exits (`Exit_Normal`, `Exit_Secret`, `Teleport_NewMap`, `Teleport_EndGame`);
    - floor moves and Doom-style stairs become floor moves tried in their final state (`Floor_LowerToLowest` and the other floor specials, `Floor_MoveToValue`, `Generic_Floor`, `Stairs_BuildUpDoom`).
  - A special with tag 0 acts on the sector behind its line, as in ZDoom.
  - Scripts (ACS), crushers, polyobjects, ceilings and the like have no counterpart here; the report counts them as "parameterised specials not handled yet". Specials with nothing to convert (lights, scrolling, colours, portals, monster alerts) are dropped without comment.
  - The Doom-format namespaces (`doom`, `zdoomtranslated`) keep Doom's specials, with the tag in `arg0`.
  - ZDoom's sector types and damage settings become Doom's, so damaging floors still hurt.
  - Thing skill and game-mode flags become Doom's.
  - ZDoom's editor-only things, such as map spots, sound things and slope things, are skipped.
  - Maps for Heretic, Hexen or Strife keep their layout but lose their things, whose numbers mean something else there.
- Slopes, 3D floors, portals and other source-port extensions are ignored; such maps convert, but those parts come out flat or missing.
- **Tested on a real map:** Malphas Domain by Delisk (idgames, CC BY 4.0), a GZDoom UDMF map with OTEX textures. It converts in about 2 seconds, with 96% playable vs Doom and its 185 monsters placed. Its 23 script (ACS) lines are the only specials not converted. It isn't part of the mod.
- The test WAD (`-WriteTestWad`) has the same map in each format. It is small enough to walk in a minute and has one of each thing the converter handles: a lift, a door, a platform lowered by a line, stairs, 45° walls, a teleporter, sky, a hurting pool, and, in an annex behind a blue-key door, a thin column, a window, a barred alcove, a switch-operated door and a sealed monster closet with a teleport line. They convert alike: the Doom-namespace UDMF map gives a byte-identical level to the Doom-format one, and the ZDoom and Hexen ones differ only in made-up IDs.

**Layout:**
- Each area's floor and ceiling height becomes the heights of its tiles.
- 45° walls become diagonal tiles.
- **Doors** (`Fixtures.java`): the layout is built with every door open, then each door that starts closed gets Delver doors that slide up when used.
  - A Delver door is one tile wide and one tile tall, so a door gets one panel per tile across the passage. Using one panel opens the rest. The ceiling over the panels drops to door height.
  - The row of panels must reach a wall at both ends, and may grow one tile each way to find one. A door that still can't be sealed, a diagonal door, or one more than 8 tiles wide stays an open gap. The converter prints how many.
  - Monsters open unlocked doors if their `canOpenDoors` is on in `monsters.dat` (the game's default), never locked ones.
  - A door sector deeper than a tile also covers the tile in front of its panels. That tile takes the heights of the room beyond (`Fixtures.clearDoorFront`), so a closed door is flush with its wall, as in Doom, not a slab jutting out over a step (E1M1's courtyard).
- **Secret doors:** a door Doom marks secret (its faces are drawn as wall on the automap), opened by hand and with no key or switch, is built as a piece of wall that opens: its tiles stay shut floor to floor in the wall's own texture, and pressing Use on that wall lifts them with a ceiling elevator. Nothing marks it as a door, and it stays open. A tag on the door doesn't stop this (E1M2's hall door, which a switch also names), since a door opened by hand isn't wired to switches anyway; only boss doors (tags 666 and 667) keep their panels. It opens only from the sides Doom's door lines face (E1M2's hall: from outside; inside it is plain wall), and a bit of Doom's wall in one of its tiles (a jamb at the end of the doorway) is a fixed box that stays when the tile lifts. Tiles of the door that took an outdoor sector get the door's own, so the shut wall isn't opened by the sky's raised ceiling. Other secret-flagged doors keep their ordinary panels, locks and triggers.
- **More floor and ceiling lines:** platforms that rise 24 or 32 units and stay (specials 14, 15, 66, 67) are one-time floor moves like the others. A line that raises a ceiling to let the player through (40) has its ceiling raised from the start, since ceilings don't move here. Still not handled: floors that rise to crush (56, 65), a ceiling that lowers and stays (44), a floor that rises by its texture height (30), the donut (9), shot-triggered moves (47) and scrolling walls (48).
- **Diagonal doors:** a door that isn't along the grid has no row of tiles to stand panels in. It is built the same way, as a piece of wall that opens (press Use on it), along the tiles its middle line crosses, when that line runs into a wall within a tile of both ends. Tiles cut off at 45 degrees count. It can't be locked, so a diagonal key door opens by hand.
- **Doors in walls thinner than a tile** (`Fixtures.sealsByItself`): when the walls beside a door are too thin to be tiles, there is no wall tile at its ends, but the door still seals if, with its tiles shut, the player can't walk round its ends within a few tiles (the sills and ledges there too high to climb). Then its panels go in. A door tile that took an outdoor sector gets the door's own sector, so the wall over the door is drawn instead of the sky (E1M2's hall behind its ramp). This fits about a quarter more of the doors that were left open: 107 to 79 in Doom 1, 85 to 67 in Scythe, 138 to 104 in Freedoom. Such a door stands a tile deep, set back from the outer face of its wall.
- **Doors that still stay open gaps:** ones with no wall within two tiles of an end that the player could walk round, ones whose tiles are ramps or already hold a mechanism, and diagonal ones that don't reach a wall. Across the 41 maps tried, 121 of 586 doors.
- **Boss deaths** (`Specials.BossAction`, `Converter.addBossDeaths`): Doom acts when the last boss of certain map slots dies, and the rule goes by the map's name as in Doom's own code. E1M8 (barons) and E4M8 (spider mastermind) lower the floors tagged 666; E2M8 (cyberdemon) and E3M8 (spider mastermind) end the level; E4M6 (cyberdemon) opens the bars tagged 666; MAP07's mancubi lower the floors tagged 666 and its arachnotrons raise those tagged 667 by their lower texture.
  - **In My Maps** (`BossCopies`, `Fixtures.addBossMarkers`) each boss is a numbered copy of its monster ("BARON 1", "BARON 2", ... up to 24, theme `DOOMDELVER BOSS` in the My Maps mod's `monsters.dat`), and each copy leaves a marker as it dies: a trigger `doom-boss-baron-1` that passes a poll on to `doom-boss-baron-2`. A poller in the level fires the first marker twice a second; when every boss is dead the poll runs down the line to the last link, which acts once and stops the poller. Nothing is counted, so two bosses dying at once (a rocket, a barrel) both count. The mancubus copy is made from the player's own Enemy Pack, on their PC.
  - **Elsewhere** (the bundled maps, `wad2delver.ps1`) the mod's baron, cyberdemon, spider mastermind and arachnotron fire a trigger as they die (`triggersOnDeath` in `data/monsters.dat`) and a counter (`ConditionalTrigger` with `incrementWhenTriggered`) acts on the last. A Delver trigger ignores what reaches it while it is still firing, so deaths a frame apart count once; the report says so. The mancubus can't act there at all.
  - E4M6's bars are 16 units wide, too thin for a door: their tiles are shut as a piece of wall that only the cyberdemon's death raises (`Fixtures.bossWall`).
  - A boss floor that can't move here (diagonal or sloped tiles, as in E4M8) or whose boss can't act starts as the death would leave it, so the level can be finished without the fight. The report says which happened. A boss that a map places but the game can't (no room to spawn it) never dies, which leaves its floor or door shut.
- **Impassable lines** (`Fixtures.addBarriers`, off with `--no-barriers`): a two-sided line Doom flags impassable (a railing, a barred window, an invisible edge) gets solid pieces along it, one per tile for lines along the grid and a chain of small ones at other angles. Where such a line has a middle texture and fills a tile's width, the piece is a barred panel (the game's `door_bars` mesh on a door that never opens); the rest are invisible.
- **Teleport ambushes** (`Fixtures.closetExit`, off with `--no-ambushes`): a monster the player can't reach, in an area with a teleport line, is a closet monster. It is placed at that line's destination instead and held back until the player comes within 3.5 tiles, then appears with the teleport effect. Doom wakes these by sound; nearness is the stand-in.
- **Monsters stand still** until they see the player (`"wanders": false` on every monster in the mod's `monsters.dat`), as Doom's do. Delver's default is to wander. See **How monsters behave** below for what wakes them and what they do then.
- **Keys and locked doors** (`Fixtures.addLocksAndSwitches`, off with `--no-locks`): a door with a key line needs the key of its colour.
  - Delver's own key opens any lock and is used up, so a Doom key is an ordinary item instead, named "Blue key", "Yellow key" or "Red key", tinted, and kept once picked up. A card and a skull of one colour count as the same key.
  - A key door can't be opened by hand. A touch box round the door (`TriggeredInventoryCheck`) looks for the key when the player walks up: with it the door opens and stays open, without it a message names the key. A light of the key's colour marks each side of the door.
  - If no key of a colour can be placed where the player can reach it, that colour's doors are left unlocked and the converter says so.
- **Doors that shut again** (`Fixtures.addCloser`): a door whose Doom line is "open, wait, close" (specials 1 and 117 by hand; 4, 29, 63, 90, 105, 108, 111 and 114 from a switch or a line) shuts about four and a half seconds after it opens.
  - A Delver door has no timer, so two hidden triggers do it: the door reports "open" to a `ConditionalTrigger`, which starts a delayed trigger, which triggers the door, and a triggered open door shuts.
  - A door with someone standing in it doesn't shut. Shutting a door by hand before its timer runs out makes the timer open it once more. A switch door that has been opened can be opened by hand from then on.
  - Key doors and "open and stay" doors don't shut.
- **Exits lead to the next map** (`Chain`, My Maps only): when several maps of one WAD are imported together, or the next one is already there, a map's exit goes on to the next map by Doom's order (MAP01 to MAP30 with 31 and 32 as the secret maps, E1M1 to E1M8 with M9 as the secret map, any other names in WAD order). A secret exit goes to the secret map.
  - The game stacks levels as you warp, so going from map to map directly would make each "back" portal lead to the map before. Instead every exit returns to the hub, onto a warp marker in a closed passage (one per slot, `HubBuilder.slotMarker`) where a touch trigger fires that slot's warp at once.
  - Removing a map from My Maps turns the exits that led to it back into exits to the map selector.
  - The mod's own bundled maps are single-map WADs and are not chained.
- **Switch and walk-over doors:** a door with no line of its own to use can't be opened by hand (the game says it opens elsewhere). Each of its switches becomes a button on the tile in front of the switch, and each walk-over line a touch trigger on the tiles it crosses. If none of a door's triggers is reachable, the door opens by hand instead.
- **Step heights** (`Options.fitSteps`, off with `--no-step-fit`): heights use about 71 Doom units per tile, not 64, so Doom's tallest step (24 units) comes out just under the 0.35 tiles Delver's player can climb. Rooms are about 9% lower than they are wide.
- **Thin columns** (`Fixtures.java`): a solid shape narrower than a tile (a closed loop of one-sided lines, or a small sector with no height) whose tile came out open gets a Delver column set piece at its centre, large or small to suit its width and the ceiling height.
- `-NoFixtures` leaves both out.
- **Geometry thinner than a tile** (`Options.thinGeometry`, off with `--no-thin` on the Java command line):
  - **Thin walls:** a wall that crosses a tile from edge to edge, with open space both sides, makes that tile solid. Without this the two sides merged into one room. If keeping thin walls loses more than a tenth of the reachable tiles (a corridor sharing its tiles with a wall), the map is converted without them and the converter says so.
  - **Windows:** a sill or ledge too thin for a tile, sitting in a wall, turns the wall tiles it covers into window tiles: its raised floor and lowered ceiling leave an opening you can see through but not walk through.
  - **Thin walls and frames along the grid** (`thinSamples`, `frames` in `Converter.java`): a wall half a tile thick that runs along tile edges has no tile it crosses, so each tile it shares went to the room beside it and the wall vanished, with any windows in it. Every sample of the map is now marked thin when the run of its own kind through it, across or down, is at most three quarters of a tile and ends inside the map on both sides. Where thin wall and thin frame together cover two fifths of a tile, the tile is theirs: the frame's sector if that is the larger part (ties go to the frame), else solid.
    - A **frame** is a sector whose floor is no lower and whose ceiling is no higher than any open neighbour's, with one of the two different by 8 units or more: a window's sill and lintel, a beam across a doorway. A stair step isn't one.
    - The wall above a lintel and below a sill comes from the tiles themselves, in the wall's own texture, and the pillar between two windows is a solid tile. The wall ends up a tile thick where Doom's was thinner.
    - A window that is out of step with the tile rows shares each of its tiles with wall, and takes them all: the pillars between such windows are lost.
    - The solid tiles count as thin-wall tiles and fall under the same guard as above; frame tiles are always kept.
    - **Thinner still:** a window wall 16 units thick covers a quarter of a tile, too little for the rule above. Such a band of thin wall and frame that runs right across a tile takes the tile when it would otherwise go to a sector a Doom player can never stand in, such as the strip of sky behind a window (`claimable` in `rasterize`; Doom's reachability, since here the missing wall is what lets the player in). Nothing playable is lost.
    - **Between two places the player can stand**, such a wall or window costs one of them a tile. Each of those tiles is taken on its own and kept only if the player loses nothing but that tile by it (`claimsRefused` counts the rest). So a corridor that shares its tiles with a thin wall stays open, at the price of a gap in that wall.
    - **The end of a window:** the band counts as running across a tile when every sample of a row or column is thin wall, thin frame or wall of any thickness, with at least one thin. So where a window meets a thick wall the last tile is part of it, and not a floor-to-ceiling gap beside it.
  - **Small platforms and pits:** a small sector standing inside one other sector (a pedestal, a pool) that won no tile takes the tile at its centre.
  - **Low platforms** a step high are no longer flattened: a tile is only made a ramp if its corners end up at different heights.
- **Sky:** the game ignores a level file's skybox when the level is entered by a warp, so every converted map with sky also gets a `SkyboxArea` covering the level.
- **Lighting** (`addLights` in `Converter.java`, `-Lighting pools|sectors|even`):
  - **`pools`** (the default) is light with a source, as Delver's own levels have it, steered by Doom's sector light levels:
    - a dim warm fill, a light on every fourth tile at about half its sector's brightness, so a dark sector is dark and a bright one brighter, but nothing is evenly lit. Brightness over half is softened (full brightness counts as 0.8), so Doom's brightest rooms stay moody; under light panels the fill is halved and takes the panels' colour, as the light there is theirs;
    - a bright light under every ceiling that is a light in Doom (its flat is a light panel), which throws pools of light with shadow between. With Doom's textures it has the panel's own colour, the average of the flat's bright pixels (`TLITE6_5`'s red bulbs light red, `TLITE6_6` warm orange, a green panel such as Doom II's `GRNLITE1` green); near-white panels, and every panel without Doom's textures, light white. Every strip of panels gets one, even one tile wide, and under a high ceiling it reaches further so its pool still reaches the floor;
    - a glow in its own colour over liquids: green over slime, orange over lava, red over blood, blue over water;
    - a cool light under open sky.
    - Lamps and torches drawn as Doom's sprites give 0.6 of their light (full in `sectors` and `even`), as six at full washed E1M1's exit room white. Their lights carry the id `hd-lamp`, and the light over lava the id `hd-lava`: Delver HD, which lights Doom's lamps and lava its own way, takes these lights over instead of adding to them, so Doom Delver is whole alone and Delver HD builds on it.
  - **`sectors`** is Doom's light levels alone: a light on every second tile, summing to its sector's brightness. It is faithful, and it looks flat, because Doom lights a whole sector evenly and has no light sources.
  - **`even`** is that at full brightness everywhere.
  - Doom's light levels aren't even steps (128 is a dark room, 192 an ordinary one), so brightness is the level over 255 to the power 1.7.
  - The game adds lights up, so each light gets a share of what its spot should receive.
  - A sector whose light blinks or flickers (specials 1, 17), strobes (2, 3, 4, 12, 13) or glows (8) gets the game's animated light for its fill: a torch's flicker, a fast pulse or a slow one. These are worked out every frame, so only those sectors have them.
- The player start carries over.
- The grid slides to line up with as many walls as possible.
- Staircases whose steps are narrower than a tile become ramps (sloped tiles). Neighbouring ramps share corner heights, so they join without seams. A tile is judged by the run of walkable steps around its own floor, so a strip of a much higher or lower floor beside a stair (the room a winding stair climbs out into) doesn't keep it flat (Freedoom MAP15's stair out of its sunken hall), and ramps whose stairs are more than a Doom step apart don't share corner heights (Freedoom MAP28). A stair narrower than the tiles it crosses doesn't spread sideways: a tile of level floor holding only a strip of the stair's side (`besideStair`), or a lone ramp sloping off a step of a stair that climbs across that slope (`climbsAcross`), stays level, so E1M2's ramp into its central building is a step and a narrow ramp, not a ramp between two slanting flaps. Where the older rule leaves more of a map reachable it is used for that map instead, and the converter says so (`Options.stairRuns`): in Doom 1, E1M6 and E4M3, whose spiral stair round a pillar only a tile-sized ramp across the pillar gets up. A corner beside a window sill or a closed door (a frame at most half a tile thick) takes the room's floor, not the sill's, or the ramp gets a raised point there, a thin wedge across its edge (E1M1's start room). A tile that touches a liquid is never a ramp: the step from a walkway down to a pool is a bank, and sloping it tilted the liquid's surface.

**Textures** (table in `Textures.java`, placement in `Surfaces.java`):
- Doom's texture and flat names only decide a material: metal panels, brick, rock, wood, grass, water and so on. Each material is drawn with one of Delver's own textures, so no Doom art is used. Textures that come inside a WAD aren't read; only the standard Doom names are recognised.
- **Colour before family:** a few names are matched ahead of the general rules because their colour matters more than the family their first letters put them in. `BROWNGRN` is green stone, not brown; `TEKGREN` green panels; Doom's `METAL` walls and bronze are rusted brown metal; `GRAY` is stone; `COMPBLUE` and `LITEBLU` blue stone; `NUKE24` a slime fall. On floors, `FLOOR5` is brown where `FLOOR4` is grey, `FLAT14` is blue carpet, ceiling lights (`TLITE`) are a pale panel and `CEIL5` a dark one.
- **Floors and ceilings** take their area's flats.
- **Walls:** Delver draws each wall face with the texture of the tile behind it, set per face.
  - For each face, a short ray from the open tile crosses into the Doom map, and the first Doom wall it meets gives the name, as Doom shows it from that side. That's the middle texture of a solid wall, the lower texture of a step up, or the upper texture where the ceiling drops.
  - Faces into rock get a solid tile to carry their textures.
  - When the ray finds no wall, the face takes its area's most common wall.
  - Switches (`SW1…`, `SW2…`) count as the wall they're set in.
- **Sky:** sky ceilings use Delver's sky texture, and the level gets Delver's sky mesh. Connected sky areas share their highest ceiling, because Delver would draw the walls Doom hides between two sky ceilings.
- **Liquids:**
  - Water becomes Delver's water. Lava becomes Delver's lava, which always burns.
  - Nukage and slime, and blood, use the mod's own liquids: original art in `doomdelver-textures.png`, with their behaviour in `data/tiles.dat`. Each has a hurting and a harmless variant. They hurt only where the Doom area damages the player: 1 damage every half second while standing in them, with no lingering effect.
  - As in Delver's water, the player wades 0.4 units deep in all of them.
  - A tile only hurts in Delver if it is a liquid, so a damaging Doom floor that isn't one of the hurting liquids poisons instead (a `StatusEffectArea` on each tile). The game's poison takes a point every few seconds, never the last one, and wears off a moment after stepping off. It poisons monsters standing on it too, as Delver's lava burns them.
  - Doom's special 11 (damage, and the level ends when the player is nearly dead) also gets an exit on its tiles that goes off four seconds after the player steps in, since its room has no way out.
- **Secrets** (`Fixtures.addSectorEffects`): a secret sector (special 9, Boom's secret bit, ZDoom's secret flag) shows "You found a secret!" once and counts in the game's own tally of secrets. Touch boxes on its tiles fire one hidden trigger that carries the game's secret flag.
- **OTEX**, the texture pack many modern maps use, is in the table too. Its names are `O` + a category for walls and `0` (zero) + a category for flats: brick, wood, marble, bone, skin, blood, lava and the falls, and so on.
- GZDoom lets a wall texture go on a floor and a flat go on a wall, so a name the expected table doesn't know is looked up in the other one.
- **Unknown names** are drawn as grey stone and listed in the report, so the table can grow. The four test maps have none.

  | Doom walls (name starts with) | Delver |
  |---|---|
  | `STARTAN`, `STARG`, `METAL1`–`7`, `TEK`, `GRAY`, `SHAWN`, `SILVER`, `BRONZE` | metal panels |
  | `SUPPORT`, `METAL`, `PIPE`, `LITE`, `STEP`, `DOORTRAK`, `DOORSTOP` | metal trim |
  | `COMP`, `SPACEW`, `PLANET` / `DOOR`, `BIGDOOR`, `SPCDOOR` | computer panels / door panels |
  | `STONE`, `CEMENT`, `BSTONE` / `GSTONE`, gargoyle, lion and satyr walls / vines | grey stone / green stone / stone with vines |
  | `MARBLE`, `MARBFAC` / `BRICK` / `BIGBRIK` / `BROWN`, `STUCCO` | marble / brick / large brick / brown stone |
  | `WOOD` / `PANEL`, `WOODMET` / `PANBOOK` / `CRATE` | wood / wood panelling / bookshelves / crates |
  | `ROCK`, `ASHWALL`, `ZIMMER` / `TANROCK`, `ROCKRED`, `SP_ROCK` | grey rock / red rock |
  | `FIRE`, `SP_HOT`, `CRACKLE` / `SKIN`, `SKSNAKE`, `SLOPPY`, faces / `ZZWOLF` | burning rock / dark stone / blue stone |
  | `WFALL` / `SFALL` / `BFALL` | falling water / slime / blood |

  | Doom flats (name starts with) | Delver |
  |---|---|
  | `FLOOR4`, `FLOOR5`, `FLAT20`, `STEP` / `FLOOR0`, `FLOOR1`, `FLAT1`–`3`, `FLAT14`, `FLAT17` / `CEIL`, `TLITE`, `FLAT23` | metal plates / tiles / dark metal |
  | `GATE` | teleporter pad (a gold glyph) |
  | `FLAT5_4`, `MFLR8_1` / `FLOOR7_1`, `FLAT10`, `MFLR8_2` / `RROCK` / `GRNROCK`, `MFLR8_3` | stone slabs / dirt / red rock / grey rock |
  | `FLAT5_1`, `FLAT5_2` / `FLAT5_3` / `FLOOR7_2`, `DEM1` / `GRASS` / `CRATOP` | wood planks / carpet / marble / grass / crate tops |
  | `FWATER` / `LAVA` / `NUKAGE`, `SLIME01`–`08` / `BLOOD` / `F_SKY` | water / lava / slime / blood / sky |

**Mechanisms** (logic in `Specials.java`):
- **Teleporters** (specials 39, 97): a `TeleportArea` on each tile beside the teleport line (or on a small teleport pad), plus a `WarpMarker` at the Doom destination, facing the Doom angle. A destination that lands on a teleporter tile is moved off it, so the player doesn't bounce straight back.
- **Lifts** (10, 21, 62, 88, 120–123): one `TriggeredElevator` per lift tile, sharing an id. Touch triggers on and around the lift lower it; it waits 3 s and rises, carrying the player. Lifts too thin for a tile of their own (Doom "lift strips") take over the tile they cover most.
- **One-time floor moves** (lower or raise to a neighbour, by 24 or 512 units, self-building stairs 7, 8, 100, 127): each is first tried in its final state. A move is kept only if more of the map becomes reachable; lowering floors and built stairs are also kept on a tie. Raising floors therefore can't seal off the route by accident.
  - **Kept moves happen in play** where they can (`Fixtures.addFloorMoves`, off with `--no-live-floors`): the floor starts where the map has it, and a `TriggeredElevator` on each tile takes it to its finished height when the move's switch (a button) is pressed or its line is crossed. It moves once and stays.
  - A move is left in its finished state from the start if one of its tiles is a ramp, a diagonal or already holds a mechanism (so built stairs stay built), if it came from a parameterised special, or if the player could never set it off. That last test plays the map through from its original floor heights: a move fires once the player can reach one of its triggers, and what never fires is left finished.
  - The converter prints how many moves happen in play and how many are already finished.
- **Crushers** (6, 25, 49, 73, 77, 141, and Boom's 150, 164, 165, 183–185; `Fixtures.addCrushersAndPlatforms`): a column of the game's own crusher blocks on each tile of the sector (`Fixtures.addBlocks`). The blocks hang a little below the ceiling (their underside always shows; flush with the ceiling the two surfaces flicker), come down to 8 Doom units above the floor and go straight back up, at Doom's speed (twice that for a fast crusher). The level's own ceiling stays where it is, so the moving part is a stone block and not the room's ceiling texture.
  - It starts as in Doom, when the player crosses its line or presses its switch, and then never stops by itself (a `Mover` that loops).
  - It hurts whatever it catches, 2 points every third of a second, and backs off after a moment of pressing where Doom's keeps pressing. A tile that caught something is out of step with the others from then on.
  - A crusher under a sky is left out.
- **Perpetual platforms** (53, 87, and Boom's 181, 182): blocks that go between the sector's lowest and highest neighbour for ever, waiting three seconds at each end, over a floor that stays at the bottom. One that starts at the top starts when the player comes near, like a lift. One that starts at the bottom starts at its Doom line. A platform that starts in between only goes down.
- **Why blocks and not elevators:** a `TriggeredElevator` changes the level's tiles, and the game rebuilds that 17×17 chunk of the level on every tick it moves. Each rebuild leaves the chunk's collision triangles along its far edges behind (`TriangleSpatialHash.dropWorldChunk` misses them), and nothing but leaving the level clears them. The game's "what is the player looking at" check then slows down wherever a look crosses a chunk edge. A mechanism that never stops made a small level unplayable within minutes. A `Mover` moves a mesh and rebuilds nothing. Lifts and floors moved by a switch are still elevators and leak a little per use.
- **Stopping them** (57, 74, 168, 188 for crushers; 54, 89, 162, 163 for platforms): the stop line takes the moving blocks away (`TriggeredDelete`). A crusher then jumps to the top of its trip and stays there: a second block that never moves sits inside the moving one and shows once that one is gone. A platform's floor is at the bottom of its trip. Unlike Doom's it can't be started again.
- **Exits** (11, 51 switches; 52, 124 walk-over lines): become "EXIT TO MAP SELECT" warps.
- **Sectors that shut** (`Fixtures.addClosers`): a sector that starts open and is shut by one of Doom's "close door" lines (3, 42, 50, 75, 107, 110, 113, 116; or 16 and 76, which open it again after 30 seconds), or by sector type 10 thirty seconds into the map, gets a ceiling elevator per tile that brings the ceiling down to the floor. These are the traps that seal the way behind the player. Left open: a sector bigger than 16 tiles, one under a sky, and one that already holds a mechanism. A close line aimed at a door with panels (`Fixtures.addDoorCloser`) shuts it if it is open, and with 16 or 76 opens it again 30 seconds later. A Delver door only toggles when triggered, so whether it is open is kept as a progression value of the run (`ProgressionTrigger`, until the player dies) under a key of that door's own: the door's own "open" and "close" set it, as does whatever opens it from elsewhere, and the line's `ProgressionTrigger` passes on to the door only while it says "open". (A `ConditionalTrigger` can't hold the state: it acts on every value that reaches it, so the door's own "open" would shut it at once.) A door that shuts again by itself is left out. Across Doom's first four episodes, 11 doors.
- **More floor lines from the audit of 2026-11-25:** raise to the next floor from a switch that works again or from a shot (68, 47); the crushing floor that rises to 8 units under the lowest ceiling around (55, 56, 65, 94); and the "donut" (9), where a pillar sinks and the ring round it rises, both to the floor outside the ring. Doom's turbo floor lines (36, 70, 71, 98, 129 to 132) move at four times a floor's speed.
- **Ignored as not needed:** monster-only teleporters and light changes.

**Required Workshop mods.** Doom Delver uses content from two other Workshop mods at runtime. Players need both subscribed and switched on in **Manage Mods**, and the Workshop page must list them as required items. Nothing from them is copied into this mod; it refers to their sprite sheets, animation and monsters by name. The list is in `RequiredMods.java`.

| Mod | Workshop ID | Used for |
|---|---|---|
| Guns! | 892124048 | gun and ammo sprites (pickup and first-person views) and the gun firing animation |
| Enemy Pack Mod | 2806440139 | the hell knight, spectre and mancubus |

Other mods:
- **Weapon Expansion Pack** (884334031) adds nothing here: its weapons are in its `items.dat`, which the game doesn't read with Doom Delver on (see **Item pool**). Neither are the Guns! mod's own guns, which keep only their art for ours.
- **Delver +** conflicts: it replaces the starting kit (`player.dat`) and turns the tutorial back on.
- Mods that only add generator rooms or replace Delver's start level change nothing here.

**Monsters and items** (table in `Things.java`; data in the mod):
- Things for one Doom skill are placed (`-Skill easy|medium|hard`, default medium, as Doom's own default); multiplayer-only things are left out.
- Each one becomes a Delver spawner or prefab at the same spot, which creates the real monster or item when the level starts. Things in a wall tile move to an open neighbour, and all are kept clear of walls and ledges so the game's spawn check (which tests the whole collision box) passes.
- **Monsters** mostly come from the mod's own set, `data/monsters.dat` (theme `DOOMDELVER`). Each is a copy of a Delver monster, keeping its sprite, animations, sounds and spells, with new stats. Delver's sewer, undead and boss monsters start at levels 3, 5 and 7, which would overwhelm a fresh character facing a Doom map's numbers, so all of ours start at level 1 and grow with the player. Their traits follow Doom's own tables as far as mod data allows: walking speed in Doom's proportions, by the ground each covers per second (Doom's speed over the tics of its walking frames: a zombieman 0.003, the shotgun guy, imp, baron and most others 0.004, arachnotron and spider mastermind 0.006, demon and revenant 0.0075, cyberdemon 0.008, arch-vile 0.011; the lost soul stays 0.006 for want of its charge), pain chance as Doom's out of 256, and health as half of Doom's to the power 0.6 (3 for a zombieman, 32 for a baron, 73 for a cyberdemon), which keeps the order and softens the gaps for a character with 8 hit points. Every Doom shooter shoots: the zombieman and SS soldier fast weak bullets, the imp a slow fireball, the baron a heavy green bolt, the revenant a slow missile, the arachnotron a quick stream; the imp, baron and revenant still close in to hit. All shots are projectiles that can be dodged, because Delver's monsters have no instant-hit attack. Not possible as mod data: monsters fighting each other, the arch-vile raising the dead, the lost soul's charge (it is just fast) and the revenant's missile homing. Rebalance by editing that file; the bundled maps need no reconversion, while a My Maps folder carries its own copy of the monsters and takes the change at its next **Update all**. Three come from the Enemy Pack Mod with its own stats, which are also level 1.

  | Doom | Delver look | | Doom | Delver look |
  |---|---|---|---|---|
  | zombieman | zombie | | baron | goblin warrior |
  | SS soldier | thief | | hell knight | armoured knight (Enemy Pack) |
  | shotgun guy | mage | | revenant | skeleton |
  | chaingunner, arch-vile | skeleton mage | | mancubus | zombie thug (Enemy Pack) |
  | imp | goblin | | spectre | ghostly zombie thug, see-through (Enemy Pack) |
  | lost soul | animated skull | | demon, arachnotron | spider |
  | cyberdemon, spider mastermind | lich | | cacodemon, pain elemental | eye |

- **How monsters behave** (all set in `data/monsters.dat`, from the fields of Delver's own `Monster`):
  - *Waking.* A Delver monster wakes only on sight, and only within 3 tiles plus 15 times the square of the light where the player stands, so in Doom's dark rooms it saw no further than 3 to 5 tiles and a zombieman across a room stood still. Ours start with `alertValue` 1 (what a Delver monster gets when it is hit), which drops the light test: they wake as soon as they see the player, in any light, up to Delver's 17 tiles (beyond that a Delver monster doesn't run at all). Delver has no hearing, so a shot doesn't wake monsters out of sight; every monster waits as a Doom monster placed *ambush* (deaf) does, until it sees the player or is hit, and Doom's ambush flag needs nothing more.
  - *Chasing.* Every monster comes for the player (`chasetarget`), as all of Doom's do, the cacodemon, pain elemental, chaingunner and arch-vile included, which Delver's originals left drifting at random. None backs off (`keepDistance` false) or runs away hurt (`fleeThreshold` 0). They follow Delver's paths, which reach 16 steps from the player; a monster further off that can't see the player gives up, where Doom's keeps hunting. Delver walks them straight from step to step, so there is no zig-zag; a monster that once found no path while it could see the player keeps mixing random steps into its walk from then on (a Delver trait), which reads as a jittery advance.
  - *Doors.* Every monster opens ordinary doors it walks into (`canOpenDoors`); locked, key, switch-worked and boss doors stay shut, as in Doom.
  - *Shooting.* Shots come about as often as Doom's (`projectileAttackTime`, in 60ths of a second, plus up to 30 at random, from the start of one shot to the next): zombieman and shotgun guy every 1.1 to 1.6 seconds, the imp every 0.8 to 1.3, baron and SS soldier every 0.9 to 1.4, the cacodemon every 0.7 to 1.2, the revenant every 1.2 to 1.7; the chaingunner, arachnotron, cyberdemon and spider mastermind keep their quicker streams. A monster stands still while it shoots, as Doom's do. The zombieman, shotgun guy, chaingunner and SS soldier never punch (`reach` 0): like Doom's, they shoot at any range. A monster's shot can hit another monster.
- **Weapons and ammo** are the mod's guns, `data/entities.dat` (category `Doom Delver`). They're built on Delver's own `Gun` item, which fires hitscan shots, projectiles or a wand's spell and uses ammo stacks. They're drawn with the Guns! mod's art and firing animation, and the stats are ours:
  - pistol (revolver art, bullets), shotgun and double shotgun (shells, 7 and 14 pellets), chaingun (machinegun art, bullets, automatic);
  - rocket launcher (cannon art, rockets; the fire wand's exploding missile), plasma gun (triple-barrel art, cells; the missile wand's bolt), storm cannon for the BFG (a large Delver wand, 40 cells a shot; the storm wand's beam).
  - Ammo pickups are bullets and shells (Guns! art), and rockets and cells (original icons in `doomdelver-items.png`), each small or boxed. A backpack is a random box of bullets or shells. Ammo types match Guns!, so its own guns use the same bullets and shells.
  - The guns don't wear out.
- **Item pool:** the random items the game hands out (monster and crate drops, item spawners, a generated level's loot, shops) come from `data/doomdelver-items.dat`, the only item file the game reads with Doom Delver on (`itemDataFiles` in `data/game.dat`). Delver's own `items.dat` and other mods' (Guns!'s guns, the Weapon Expansion Pack) are not read at all.
  - Its only weapons are the mod's guns and their ammo, copies of their `entities.dat` definitions, by item level: pistol and shotgun from level 1, chaingun 2, double shotgun 3, rocket launcher 4, plasma gun 5, storm cannon 7, with bullets, shells, rockets and cells to match. A pool gun is never worn, broken or enchanted (`randomizeCondition` and `canSpawnEnchanted` off). After changing a gun in `entities.dat`, change its copies here too; `-Check` fails while they differ.
  - It has no melee weapons, bows or wands (the `melee` and `wands` lists are there but empty, since the game's `FindItem` walks every list), and no unique weapons. A roll for one of those gives nothing, and the game then drops nothing.
  - Everything else is Delver's as it was: armour, the unique armour and bag upgrades, potions, scrolls, food, decorations, junk and the enchantments.
  - A shop of Delver's `upgrades`, `weapons` or `wands` kind would crash, since its window can't show an empty slot. Doom Delver's levels have no shops; `-Check` fails on one in a level it checks (a DelvEdit level imported into My Maps, say).
  - Maps imported into My Maps before this still have random melee and wand spawners (chainsaw, berserk, roguelike weapons and power-ups), which now give nothing; **Update all** in the importer converts them again.
- **Starting kit:** the mod's `data/player.dat` is a pistol and 50 bullets, so the pistol is the weapon in hand, then Delver's kit without its wand: a dagger, armour, a potion and food. Delver has no bare-handed attack, so the dagger is what's left when the ammo runs out; it is defined in `player.dat` itself, since it is no longer in the item pool.
- **Health, armour, power-ups:** stimpack becomes random food, medikit a steak (food heals over time), soulsphere and megasphere a Scroll of Greater Health, green armour a random armour piece, blue armour an excellent one, chainsaw a random gun or ammo from the item pool (the mod has no chainsaw), berserk a Scroll of Health (Doom's berserk heals; there is no punch), invulnerability a random potion, partial invisibility a Scroll of Invisibility, radiation suit a Scroll of Levitate. Barrels become Delver barrels.
- **Set pieces:** Doom's decorations become Delver props.

  | Doom | Delver set piece |
  |---|---|
  | lamps, torches, candelabras, burning barrels | lit temple brazier, or a glowing crystal in tight spots |
  | tall pillars, tech columns / short pillars | large / small column |
  | trees | tree, pine |
  | stalagmites | rock debris (open areas only) |
  | skull poles, impaled bodies, evil eye, floating skull | obelisk |
  | corpses / pools of blood / pile of skulls | skeleton / bones / skull |
  | candle | candle |

  Props that are solid in Doom stay solid. A solid prop never goes on the start tile or on a lift, teleporter or exit tile. One too wide for a one-tile corridor goes only where all eight neighbouring tiles are open; elsewhere it's swapped for a slimmer one or left out, so a prop can't block the way.
- **Health and armour bonuses** are the mod's own small pickups (`Health Bonus` and `Armor Bonus` in `data/entities.dat`, original icons in `doomdelver-items.png`): food items that are eaten on the spot when you press Use on them, for a little health. Delver has no armour points, so the armour bonus does the same. They used to be single gold coins, which had no use in these maps.
- **Keys** become blue, yellow and red key cards (original icons in `doomdelver-items.png`) where a locked door needs them (see **Layout**); a key with no door to open is left out. The game only tints full-bright sprites, so each colour has its own picture.
- **Hanging things:** Doom's hanging bodies and limbs become the game's hanging chains, placed at the ceiling (with Doom item sprites on, Doom's own sprite hanging from it). They are left out under a sky or where the room is lower than 1.3 tiles.
- **Barrels** explode: the mod's `Explosive Barrel` (`data/entities.dat`) is the game's barrel with three hit points that leaves an `Explosion` (5 damage within 2 tiles) when it breaks. The explosion is the slime's green (its `color` and `explosionLightStartColor`), matching the glow Delver HD gives the barrel; left unset, the game draws it white.
- **Computer map and light goggles:** Delver has neither a map to reveal nor darkness to see through, so the first is a Scroll of Discern Reality and the second a random scroll.

**Diagnostics:** each run reports:
- how many tiles are reachable from the start, counting lifts and teleporters
- **"playable vs Doom":** of the tiles a Doom player could reach, the share that's reachable in the conversion. The Doom side uses Doom's rules (24-unit steps, 56-unit player height, impassable lines, lifts, teleporters), taking the map as built, with the floor moves applied, and with every floor move triggered. A sector is only counted where its part joins the start in Doom's own space (walked on a grid a quarter of a tile apart, and through teleporters): a monster closet whose floor is the arena's own sector, or that only monster teleport lines leave, doesn't count against the conversion. Before this, Scythe MAP26 and MAP32 read 77% and 51%, all of it closets.
- what stops the reachable area, such as "step up 96 units"
- areas (sectors) too small to get a tile
- line specials not handled yet
- monsters, items and set pieces placed, by Doom name; what was left out and why; and how many sit outside the reachable area
- the floor, ceiling and wall materials used, how many tiles are liquid and how many of those hurt, and any Doom texture names the table doesn't know

Maps are named from the `Title:` line of the WAD's idgames text file when there is one.

The `-PreviewDir` images draw:
- reachable tiles bright, and tiles a Doom player could reach but the conversion can't in red
- areas unreachable in Doom too in dim colours
- teleporters cyan, lifts green, exits orange, and the return portal yellow
- things as dots: monsters magenta, weapons white, ammo pale yellow, health green, armour blue, power-ups violet, barrels brown, set pieces grey

A second image per map, `<wad>-<map>-textures.png`, draws each tile with its Delver floor texture. The wall textures show as bands along the tile edges, thick for walls and thin for steps up, and sky tiles are tinted blue. Magenta marks a texture that doesn't exist.

**Results on the four test maps** ("playable vs Doom"): Revolver 100%, Lakeside 99.5%, DooMgate Training Camp 100%, Blinded by Fear 100%. The map selector and portals have been tried in game; the layouts and mechanisms only partly. The textures have been checked in the textured previews and by `-Check`, but not seen in game yet.

At medium skill the maps get 35 monsters (Revolver), 89 (Lakeside), none (DooMgate Training Camp has no monsters in any skill) and 231 (Blinded by Fear). None of the monsters, guns or items have been tried in game yet.

**Checking the mod:** `.\tools\wad2delver.ps1 -Check` runs `ModCheck`. It exits non-zero on any problem.
- It loads every level in `dungeons.dat` with the game's own loader.
- It builds the game's data the way the game does: base files, then ours, then the required Workshop mods, using the game's own JSON loader and merge code.
- It resolves each spawner, prefab, warp and teleporter target against that data.
- It checks the starting kit and the mod's guns, ammo and monsters, including their sprite sheets and hand animations.
- It loads the item data as the game does (the files `game.dat` names) and checks the item pool: only the mod's guns and ammo, defined as in `entities.dat`, and no melee weapons, wands or unique weapons. A random item spawner whose kind the pool has none of, and a shop that would crash, fail the check.
- It confirms each required mod is installed and doesn't replace any of our files.
- It checks that the player importer (`importer/DoomDelverImporter.jar`) is there and was built from the current converter source.
- It checks that every floor, ceiling and wall texture each level uses exists in the merged texture atlases (Delver's and the mod's), and that levels with sky ceilings have a sky. It also checks that the mod's `tiles.dat` only adds data for the mod's own atlas: a mod's `tiles.dat` replaces all the tile data of any atlas it names, so naming one of Delver's would wipe out its water and lava.
- It warns if a required mod is switched off in the game's mod list, or if another enabled mod replaces our level list, starting kit, levels or `game.dat`.

**Not yet:**
- monsters waking when the player fires out of their sight: Delver's monsters have no hearing (see **How monsters behave**)
- texture detail: each material is one Delver texture, without Doom's alignment or variety, and textures bundled in a WAD aren't used
- game balance: monster stats, gun damage and ammo counts are a first guess that hasn't been played yet
- ceilings that lower once and stay (41, 43, 44, 72)
- found by the audit and still open: close lines aimed at ordinary doors (see above); doors that open after five minutes (sector type 14); MAP07's second floor, raised when the arachnotrons die (tag 667); lines that only block monsters; Doom's light switches (lights here are baked in); the three strengths of damaging floor (one strength here); Commander Keen; scrolling walls
- built stairs and floor moves on ramps stay in their finished state
- seen working in game on the test map (2026-11-23): a lift, a sliding door, the sky, a platform lowered by a walk-over line, a key and its locked door, a thin column, a window tile, barred panels, a wall switch and the door it opens, a teleport ambush and a bonus turned into gold. Not yet seen: invisible barriers (the test map has none) and a switch that moves a floor
- doors opened by shooting a switch (they get a button)
- not yet seen in game: coloured keys and their doors, doors shutting again, exits leading to the next map, secrets, poisonous floors, hanging chains, crushers and platforms that never stop
- locked and switch-operated doors haven't been played: a door could end up shut with its key or switch behind it if the converted layout differs from the original
- the player's speed and head bob (`player.dat`: `stats.SPD`, `headBobSpeed`, `headBobHeight`) are calculated values that haven't been felt in game
- Boom's generalised line specials, and the source-port features listed under **Map formats** (scripts, 3D floors, slopes, polyobjects)

**Scale:** 64 Doom units per tile (`-Units`). Delver's player is 0.65 units tall against Doom's 56, so maps feel about 1.35× larger. The player can step up 0.35 units, so heights are squeezed slightly (about 71 Doom units per tile) to make Doom's 24-unit steps climbable; taller steps block movement. Detail narrower than about a third of a tile is lost, and walls at angles other than 0°, 45° and 90° become staircases.

**Testing in game:** `mod/DoomDelver/data/dungeons.dat` replaces Delver's whole dungeon: a new game starts in the map selector, whose gallery shows the converted community maps (credits in `mod/DoomDelver/CREDITS.md`). The mod's `player.dat` also changes the starting kit for every new game, and makes the player faster with a slower, deeper head bob, to suit maps built for a fast player. Turn the mod off in **Manage Mods** to play normal Delver. The required Workshop mods (Guns!, Enemy Pack Mod) must be on.

Start a **new game** after reconverting or changing the mod's data. A save keeps its own copy of each level it has visited, and the starting kit is only handed out at the start.

The mod's `monsters.dat`, `entities.dat` and `player.dat` contain adapted copies of Delver's own monster, wand-spell and player definitions. Shipping modified base data files is how Delver mods work, but it is still the game's data.

Our `data/game.dat` leaves out `tutorialLevel`, so the tutorial is skipped: `GameData.merge` copies that field from every mod, even when it's empty. Workshop mods load after ours, though. Any of them that ships a `game.dat` (such as "Delver +") turns the tutorial back on and overrides other data, so disable the other mods for a clean test.

## Checking maps in 3D: the dev game

`tools/devgame.ps1` starts a copy of Delver that a helper (or you) can drive and photograph over `127.0.0.1:47812`; `tools/delver-mcp/server.py` (registered in `.mcp.json` as `doomdelver-dev`) wraps that as MCP tools: `start`, `stop`, `status`, `new_game`, `maps`, `warp`, `screenshot`, `look`, `walk`, `tiles`, `entities`, `god`, `kill`, `trigger`, `use`, `wait`, `resume`, `log`, `go_to_save`.

- It runs on Delver's own Java with `delver.jar` on the class path and `tools/devgame/src` (`Launch`, `DevServer`) beside it: **nothing in Delver's folder is changed**, and no code mod loader is needed.
- Its working folder is its own (`%LOCALAPPDATA%\DoomDelverDev`), so it has its own saves, options and mods list; the player's are never read or written. Its `mods` folder holds links to this checkout's `mod/DoomDelver`, the required Workshop mods, and with `-WithMyMaps` (or `-MyMapsDir <folder>`, for a My Maps folder made with `MyMaps --dir`) imported maps. `-WithHD` adds Delver HD, its code too through `delver.jar`'s loader if there is one.
- It never talks to Steam (no Workshop folders, no achievements) and always opens a 1280x720 window.
- `warp` goes through the map selector's warps, or straight to a level file (`mymaps-01-medium`). `kill` kills as the game does, so on-death triggers fire; the experience can bring up the level-up screen, which pauses the game until `resume`.
- `/loot?n=300` (an endpoint, not an MCP tool) rolls each of the game's random item sources `n` times with the item pool the game loaded and counts what comes out: drops at item levels 1, 4 and 8, each spawner kind, a shop's level-7 roll. It also gives the item files `game.dat` named and the player's inventory.
- `go_to_save` (`/spot?save=<player.dat>`) stands where the player stood in their own game, facing their way, and takes a picture: it reads the `player.dat` of the save slot written last (or the one asked for), goes to the level it names ("My map 2" is My Maps slot 2, medium unless another skill is asked for), and places the view. Delver writes `player.dat` when the player quits to the title or changes level, so the player quits at the spot first. This only reads the player's save. Start the dev game with `-WithMyMaps` and a new game first.
- `.\tools\devgame.ps1 -Stop` closes it.

## Gotchas

- The game runs on its own bundled **Java 8** JRE, which has no compiler. Code mods must be compiled with `--release 8` against `delver.jar`, which `tools/build-java.ps1` does. Your system JDK 25 supports this.
- The mod folder name must **not** contain `java`. The game works out each class name from the first `java` in the file path.
- The game writes `errorlog.txt` and `save/` (including `save/modslist.dat`, the list of enabled mods) inside its install folder. It writes its mods list back as it runs, and reads what a new game starts in only at start-up: mods switched in a running game take effect after a full restart (a new game started before that can land in the tutorial).
- Don't commit anything from `reference/`. Base assets and decompiled code belong to Delver's copyright holders. The engine source itself is zlib-licensed.

## Community

- Delver community Discord: https://discord.gg/gyhmH5f
