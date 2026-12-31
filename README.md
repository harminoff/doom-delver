# Doom Delver

Doom maps, converted and played in [Delver](https://store.steampowered.com/app/249630/Delver/) 1.08, with Delver's own art, monsters and
items, or with Doom's look from a Doom game you own.
[On the Steam Workshop](https://steamcommunity.com/sharedfiles/filedetails/?id=3845461548).

It holds four converted community maps ([credits](mod/DoomDelver/CREDITS.md)), an importer for any Doom WAD you own, and code that makes
Delver play more like Doom: a map menu, restarts and quick saves, an automap, walk-over pickups, power-ups, a status bar, and monsters
that hear you and fight each other. **No Doom game's content is in here**, and none may be added.

## Playing it

1. Subscribe to [Doom Delver](https://steamcommunity.com/sharedfiles/filedetails/?id=3845461548) and to
   [Harminoff's Mod Loader](https://steamcommunity.com/sharedfiles/filedetails/?id=3863781492) on the Steam Workshop.
   It also needs [Guns!](https://steamcommunity.com/sharedfiles/filedetails/?id=892124048) and
   [Enemy Pack Mod](https://steamcommunity.com/sharedfiles/filedetails/?id=2806440139).
2. Once, on Windows: in Steam, right-click Delver > Manage > Browse local files. Click `steamapps` in the address bar, open
   `workshop > content > 249630 > 3863781492` and double-click `Install.cmd`.
   Once, on a Steam Deck (made for it, not tried on one yet): the steps are on the loader's page.
3. Press Play in Steam. No launch options are needed.

Start a new game to choose a map. To add your own, press **Mod Tools > Import Doom maps** on the main menu.
[The importer's guide](mod/DoomDelver/importer/README.txt) also says how to make maps that convert well.

## Building it

You need Windows, Delver 1.08 and a JDK of 9 or later on the path (22 or later to upload). Scripts look for Delver in `C:\Program Files (x86)\Steam\steamapps\common\Delver`, and take `-GameDir` for anywhere else.

```powershell
.\tools\setup-reference.ps1              # Delver's assets and decompiled code to read, in reference\ (git-ignored; never commit it)
.\tools\build-java.ps1                   # compiles java-src into mod\DoomDelver\java
.\tools\build-importer.ps1               # builds the importer's jar from tools\wad2delver
.\tools\wad2delver.ps1 some.wad          # converts a WAD's maps into the mod (-List, -PreviewDir and more)
.\tools\wad2delver.ps1 -Check            # checks the mod
.\tools\link-mod.ps1                     # links mod\DoomDelver into Delver's mods folder, to play it
.\tools\test-tools.ps1 import            # plays tests\import.txt in a throwaway copy of the game; needs a doom1.wad (-Wads <folder>)
```

## Where to read on

| | |
|---|---|
| [AGENTS.md](AGENTS.md) | For whoever changes this code, person or AI agent: the parts, the tools, the rules |
| [mod/DoomDelver/README.md](mod/DoomDelver/README.md) | What the mod does, for players |
| [docs/HOW-IT-WORKS.md](docs/HOW-IT-WORKS.md) | How Delver loads mods, how maps are converted, and each part of the code, with what was tested |
| [workshop/UPLOAD.md](workshop/UPLOAD.md) | Putting a new version on the Workshop |

## The other Delver mods

| Repository | What it is |
|---|---|
| [delver-mod-loader](https://github.com/harminoff/delver-mod-loader) | Runs code mods, and puts their tools in the game. All the others need it. |
| [delver-texture-mods](https://github.com/harminoff/delver-texture-mods) | Delver HD: light, water, lava and solid things; Minecraft packs made into Delver ones. |
| [delver-multiplayer](https://github.com/harminoff/delver-multiplayer) | Co-op. |
| [DelverDiorama](https://github.com/harminoff/DelverDiorama) | Delver seen from above, in 2.5D. |
| [delver-floors](https://github.com/harminoff/delver-floors) | Delver: Expeditions: an outdoor adventure, and dungeons of stacked floors. |

## Licence

[MIT](LICENSE): use it, change it and share it, and keep the notice.

The licence covers what was made for this mod, not what is other people's:

- Delver, its art and its data are Priority Interrupt's, also where they show in pictures and in the entries of
  `mod/DoomDelver/data` that began as its own.
- The four maps (`mod/DoomDelver/levels`) are their authors' work, used by the terms in `mod/DoomDelver/credits`: keep those files
  beside them.

This is an unofficial fan mod, and needs your own copy of the game. No game code is in here.
