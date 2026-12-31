# Doom Delver: notes for whoever works on it

A mod for **Delver 1.08** (Java 8, libGDX, Steam app 249630) that converts Doom maps into Delver levels. Workshop item 3845461548, public.
Read `README.md` first, then the section of `docs/HOW-IT-WORKS.md` on the part you are changing (it is long: go by its headings).

## The parts

| | |
|---|---|
| `mod/DoomDelver/` | The mod as the game loads it and as it is uploaded. |
| `java-src/doomdelver/` | Its code, a package to a part: `automap`, `items`, `lives` (restarts and saving), `menu`, `monsters`, `sounds`, `statusbar`, `tools` (the windows under Mod Tools). |
| `tools/wad2delver/` | The converter, which is also the importer players use (`Converter`, `Fixtures` for doors, lifts and the like, `Things`, `MyMaps`). |
| `tools/devgame/`, `tools/delver-mcp/server.py` | The dev game: a private Delver driven over `127.0.0.1:47812`, and an MCP server over it (`doomdelver-dev` in `.mcp.json`). |
| `tools/doom-mcp/server.py` | An MCP server that compares a map with a real Doom engine (`doomdelver-doom`). Paths of your own go in `tools/doom-mcp/local.json`, git-ignored. |
| `tests/` | Scripts that press through the windows in a throwaway copy of the game (`tools/test-tools.ps1`). |
| `reference/` | Git-ignored, made by `tools/setup-reference.ps1`. `delver-decompiled/` is the source of truth for the game's code; `delverengine/` is newer than the shipped game. The sister repositories read it here too. |

## Two built things are committed

- `mod/DoomDelver/java/`: after a change to `java-src`, run `tools\build-java.ps1`. `-Check` says whether it is current.
- `mod/DoomDelver/importer/DoomDelverImporter.jar`: after a change to `tools/wad2delver`, even to a comment, run
  `tools\build-importer.ps1`. `-Check` as above.

Commit them with their source.

## Testing

There are no unit tests.

- `.\tools\wad2delver.ps1 -Check` checks the mod's data and levels offline.
- `.\tools\wad2delver.ps1 -WriteTestWad testmap.wad` writes an original test WAD of our own.
- `.\tools\devgame.ps1` starts the dev game: warp to a map, walk, look, take pictures. `-Stop` closes it.
- `.\tools\test-tools.ps1 import`, then `maps -Keep` and `controller -Keep`, for the windows.

Look at the pictures. What was seen in the game and what was only worked out are kept apart in the docs: keep doing so.

## Rules

- **Never commit a WAD, or anything taken from one of a commercial game**: levels, textures, sounds, music, or pictures that show them.
  Converting one of your own adds its maps to `mod/DoomDelver/data/dungeons.dat`: leave that change out of every commit.
- A community map goes in only if its author's terms allow it, with their text file in `mod/DoomDelver/credits` and a line in `CREDITS.md`.
- Nothing from `reference/` is committed.
- Compile for Java 8 (`--release 8`). A mod's folder name must not contain `java`.
- Without a code mod loader the mod must still play, from the gallery. Without the loader's Workshop item, only the windows are missing.
- Never change a player's real game, its saves or the Workshop folders. Stop only games you started.
- Upload to the Workshop only when the maintainer asks (`-Plan` and `-Check` send nothing).
- Plain words and British spelling for what players read.
