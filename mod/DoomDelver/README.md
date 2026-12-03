## Doom Delver

A mod for Delver that brings community-made Doom maps into the game, using Delver's own art, monsters and items. Work in progress.

**Requires** these Steam Workshop mods, subscribed and switched on in Manage Mods:
- **Guns!** (Workshop 892124048): gun and ammo art, and the gun firing animation.
- **Enemy Pack Mod** (Workshop 2806440139): a few of the monsters.

Don't use it with:
- **Delver +**, which replaces the starting kit and brings back the tutorial.

Adds nothing here:
- **Weapon Expansion Pack** (Workshop 884334031). With Doom Delver on, Doom's guns and their ammo are the only weapons that drop.

Works with:
- **Delver HD**. The importer's Mods list switches it, with its extras and screen filter, on or off for Doom Delver. With it, guns in hand are solid, nukage glows and bubbles, blood looks like blood, and shadows fall from the maps' light panels, lamps and liquids rather than from the even fill light. Maps imported before this version get the shadows after "Update all" in the importer.

The importer's **Play Doom Delver** button switches on the mods Doom Delver needs (closing Delver first if it is running) and starts the game.

Playing:
- A new game starts in the map selector, a gallery with a framed picture of each map: walk into a picture to play its map.
- Each map has a "BACK TO MAP SELECT" portal next to its start, which brings you back in front of its picture.

With code mods switched on (below), it plays more like Doom:
- **The map menu.** The map selector opens on a menu: Continue, New game, then a campaign, a map and a difficulty. The maps of one WAD are a campaign, and a Doom game's episodes are a campaign each. F1 opens it again, and the gallery is still there behind it. New game starts a map from the beginning; Continue goes back into the last one as you left it.
- **Dying restarts the map.** Delver deletes your save when you die. Here any key starts the map over with what you carried in.
- **Saving in a map.** F6 saves your game and F9 loads it, also after dying. F1 inside a map has both, with Restart map.
- **The screen between maps.** Finishing a map shows your kills, items, secrets and time, and the map that comes next.
- **Pistol start**, a line on the menu's first page: every new map starts at level 1 with the starting kit.
- **Monsters hear you and fight each other.** A gunshot wakes the monsters that hear it, round corners but not through shut doors, and they come looking for you. A monster hit by another monster's shot turns on it.
- **Walk over things to pick them up.** Ammo, guns, keys, armour and the rest are picked up by walking onto them, and a line says what you got. Health is left lying while you are at full health. Use still picks things up, and what you drop stays dropped.
- **Doom's weapon numbers.** 1 is the blade, 2 the pistol, 3 the shotguns (press it again for the other one), 4 the chaingun, 5 the rocket launcher, 6 the plasma gun, 7 the storm cannon. A new gun comes to hand as you pick it up.
- **Doom's power-ups.** Invulnerability, the radiation suit, light goggles, the computer map and partial invisibility are things of their own and work as Doom's do: used as you walk onto them, the screen pale or green while they last and blinking before they end, and gone when you leave the map. Without code mods they are scrolls to read: the suit then stops every physical hurt and the goggles do nothing.
- **Doom's automap.** The map key (M) or Tab puts Doom's map over the view while the game goes on: the floor you have seen filled in, red walls, brown ledges, doors as orange bars or in the colour of their key, the exit glowing, and you as the white arrow. = and - zoom. It maps what you have had in view, much further than Delver's own map reaches.
- **Doom's sounds for you.** In maps you imported with **Doom sounds** on, your death, your grunt when hurt, the teleporter and the pistol you start with use Doom's sounds as well.
- **Doom status bar**, a setting in the importer: a status bar along the bottom of the screen in place of Delver's health bar.

Code mods: these are code, in the mod's `java` folder, and Delver only runs a mod's code with a "code mod loader" in its `delver.jar` (the same one the Delver HD app installs). The importer puts it in when you tick **Doom status bar**, or when it offers on your 31st map, and says what it changes first. See `importer/README.txt`. Without it the mod plays from the gallery's pictures, with Delver's one life.

More about playing:
- You start with a pistol and bullets as well as Delver's usual kit. Shotguns, a chaingun, a rocket launcher, a plasma gun and a storm cannon, with ammo for each, are found in the maps.
- **Your own maps:** run `importer/Import Maps.bat` to add maps from any Doom or Doom II WAD you own (your own maps, community-made ones, or a Doom game's own), as many as you like. The first 30 hang in the gallery east of where you start; every map, those and any past them, is in the map menu. Optional settings give them Doom's own textures, sprites, sounds and music, copied from a Doom WAD you own. See `importer/README.txt`.
- The maps are dressed with Delver set pieces where the original had decorations: braziers, columns, trees, rocks and bones.
- Walls, floors and ceilings use Delver textures matched to the original's materials: metal, brick, rock, wood, grass and so on. Outdoor areas have a sky.
- Nukage, slime and blood are wadeable liquids. Where the original map made them hurt, they hurt here too. Lava always burns, as in Delver.

Files:
- `levels/`: the converted maps and the map selector.
- `textures/gallery-*.png`: the pictures in the map selector, one per map.
- `data/dungeons.dat`: the level list.
- `data/monsters.dat`: the mod's monsters, which are Delver monsters with retuned stats.
- `data/entities.dat`: the guns and ammo.
- `data/doomdelver-items.dat`: the items that drop, the only item file the game reads with the mod on.
- `data/player.dat`: the starting kit.
- `data/spritesheets.dat` and `doomdelver-items.png`: the rocket and cell icons.
- `data/walltextures.dat`, `data/tiles.dat` and `doomdelver-textures.png`: the slime and blood liquids.
- `importer/`: the map importer for players (Windows).
- `java/`: the mod's code (the status bar, map restarts, saving, the map menu, monsters that hear and fight each other, walk-over pickups and weapon numbers, power-ups, the automap, Doom's sounds for the player), run only with a code mod loader.

Map credits are in `CREDITS.md`, with the authors' original text files in `credits/`.
