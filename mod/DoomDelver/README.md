## Doom Delver

A mod for Delver that brings community-made Doom maps into the game, using Delver's own art, monsters and items. Work in progress.

**Requires** these Steam Workshop mods, subscribed and switched on in Manage Mods:
- **Guns!** (Workshop 892124048): gun and ammo art, and the gun firing animation.
- **Enemy Pack Mod** (Workshop 2806440139): a few of the monsters.

Optional:
- **Weapon Expansion Pack** (Workshop 884334031) adds more melee weapons to the drops.

Don't use it with:
- **Delver +**, which replaces the starting kit and brings back the tutorial.

Playing:
- A new game starts in the map selector, and its menu opens by itself: click a map to play it. To bring the menu back, press Use (E or the right mouse button) on the map board.
- Each map has a "BACK TO MAP SELECT" portal next to its start.
- You start with a pistol and bullets as well as Delver's usual kit. Shotguns, a chaingun, a rocket launcher, a plasma gun and a storm cannon, with ammo for each, are found in the maps.
- **Your own maps:** run `importer/Import Maps.bat` to add maps from any Doom WAD you own (your own maps, community-made ones, or a Doom game's own) to a MY MAPS board in the map selector. See `importer/README.txt`.
- The maps are dressed with Delver set pieces where the original had decorations: braziers, columns, trees, rocks and bones.
- Walls, floors and ceilings use Delver textures matched to the original's materials: metal, brick, rock, wood, grass and so on. Outdoor areas have a sky.
- Nukage, slime and blood are wadeable liquids. Where the original map made them hurt, they hurt here too. Lava always burns, as in Delver.

Files:
- `levels/`: the converted maps and the map selector.
- `data/map-select.json`: the map selector's menu (an Ink story for Delver's dialogue window).
- `data/dungeons.dat`: the level list.
- `data/monsters.dat`: the mod's monsters, which are Delver monsters with retuned stats.
- `data/entities.dat`: the guns and ammo.
- `data/player.dat`: the starting kit.
- `data/spritesheets.dat` and `doomdelver-items.png`: the rocket and cell icons.
- `data/walltextures.dat`, `data/tiles.dat` and `doomdelver-textures.png`: the slime and blood liquids.
- `importer/`: the map importer for players (Windows).

Map credits are in `CREDITS.md`, with the authors' original text files in `credits/`.
