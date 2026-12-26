Importing Doom maps
===================

Adds Doom maps to Doom Delver: maps you made yourself, community-made maps, or the maps of a
Doom game you own. They go into your own "My Maps" mod, so updates to Doom Delver never touch them.

It is done inside Delver, under Mod Tools on the main menu. This folder holds only what does the
work ("DoomDelverImporter.jar"); there is nothing in it to start.


Setting it up, once
-------------------
Mod Tools comes with Harminoff's Mod Loader, a Steam Workshop item:
https://steamcommunity.com/sharedfiles/filedetails/?id={LOADER_ID}

- New to it: subscribe to it, and do the few steps on its page.
- You had Doom Delver's status bar or map menu already, or Delver HD's or another of our mods' setup:
  subscribe to it, and start Delver again. There is nothing else to do.


Using it
--------
1. On Delver's main menu press "Mod Tools". A mouse, the keyboard or a controller works all of it.
2. "Import Doom maps", then "Choose a file": a .wad, or a .zip or .pk3 with a WAD inside. (Or
   "Import a whole folder" for every one in it.) The window lists its maps, with a picture of each
   from above, and shows the text file that came with it.
3. Press the maps to leave out, then "Import". Each map is imported at all three Doom skills, and
   once more as a roguelike. You can go on playing meanwhile, but don't close Delver. If you stop it,
   the maps that were finished stay.
4. Start a NEW game. There is no need to start Delver again. In the map selector your maps hang as
   pictures on the walls east of where you start: walk into one and pick easy, medium, hard or
   roguelike. In a game you had already, press F1 in the map selector for the map menu.

"The mods Doom Delver needs" says whether Guns!, the Enemy Pack Mod and your My Maps are on, and
switches them on. If another copy of Doom Delver is on as well, or Delver HD's screen filter is on
without Delver HD (the screen is magenta), it offers to put that right.

Roguelike is the same map filled by Delver instead of Doom: its monsters are Delver's own, picked
at random, and its weapons, health and armour are random Delver loot, different every new game.
Doors, keys, switches and bosses stay as they are, and you keep your pistol and find bullets for it.


How maps look and sound
-----------------------
These settings choose between Doom's look and sound and Delver's. How maps play is Doom's either
way. They shape maps imported from then on: press "Update all my maps" there for the ones you have.

Doom's own look and sound come from a Doom game's WAD you own (doom.wad, doom2.wad, or Freedoom's),
which you choose at the top. What your maps use is copied from it into your My Maps folder, stays on
your computer, and is not part of Doom Delver.

- Lighting: "Moody" has pools of light and shadow, "As in Doom" lights each room as brightly as Doom
  does, "Bright" lights everything fully.
- Doom textures: floors, ceilings and walls use Doom's own textures, not Delver's nearest look-alike,
  placed as Doom places them. They come from the map's own WAD when it has some, otherwise from the
  Doom game's. Outdoor areas get Doom's sky. Nukage, water, lava and blood are drawn with Doom's
  textures too, and hurt (or don't) as before.
- Thin walls (new, needs Doom textures): a wall or window frame thinner than a tile is drawn at its
  own thickness, not as a whole tile. Supports between windows become posts and windows stop being
  tunnels. Expect odd spots, and turn it off if a map looks wrong.
- Doom item sprites: ammo, the small health and armour bonuses, the power-ups (invulnerability,
  radiation suit, light goggles, computer map, partial invisibility), keys, barrels and the
  decorations that stand on the floor (lamps, torches, pillars, trees, corpses) are drawn with
  Doom's own sprites. Guns keep their look (a gun's picture is also how it looks in your hand), and
  health and armour stay the Delver items they become.
- Doom monster sprites: the mod's monsters are drawn with Doom's own sprites, seen from the front.
  They move, fight and sound as before. A monster your WAD doesn't have (Doom II's, with a Doom WAD)
  keeps its Delver look. With Doom item sprites on, hanging bodies are Doom's too.
- Doom status bar: a status bar along the bottom of the screen in place of Delver's health bar,
  laid out as Doom's and drawn in Delver's own style: ammo, health, level, Doom's face, armour, keys
  and gold. It shows from the next game you start or go on with, with nothing to update. With it on,
  Delver's hotbar along the top is hidden while you play (the number keys still choose its items) and
  shows while the inventory is open.
- Doom map names (on to begin with): a map is called by its own name where that is known, "Hangar"
  and not "doom1 E1M1". A map you renamed yourself keeps your name.
- Doom sounds: monsters, guns, doors (fast ones too), lifts, switches and crushers use Doom's sound
  effects, and so do your own death and pain, the teleporter and the pistol you start with, in the
  maps you imported.
- Doom music: each map plays its Doom music, looping. A map's own WAD is used when it has music (MUS
  or MIDI), otherwise the Doom game's. Doom's music is a score, not a recording, so it is played once
  with your computer's own MIDI instruments and the result is kept in your My Maps folder, about
  2.5 MB per minute of music. It sounds like General MIDI, not like Doom's original sound card.
  Delver's own music volume setting applies. Off, your maps play Delver's own dungeon music.


My Maps
-------
"My Maps" under Mod Tools lists the maps you have imported. Press one to rename it, move it, convert
it again or remove it. "Update all" converts every map again from its WAD: do that after Doom Delver
has been updated, to get its improvements. "Remove several" takes away a few at once. Importing a WAD
you already imported replaces its maps where they are.

"Add a level made in DelvEdit" adds a level from Delver's own editor. It gets a "BACK TO MAP SELECT"
portal next to its player start.

The maps live in <Delver>\mods\DoomDelver-MyMaps. Change them in the game, not by deleting files.

You can import as many maps as you like. The gallery has room for 30 pictures: the first 30 in the
list hang there. Every map, those 30 and any past them, is also in Doom Delver's map menu, which opens
when you arrive in the map selector and again on F1. It lists your maps by the WAD they came from (a
Doom game's episodes each get a list of their own), then asks for the difficulty. "New game" starts a
map from the beginning, "Continue" goes back into the last one as you left it, and with "Pistol start"
on every new map starts with the starting kit. In a map, F6 saves your game and F9 loads it (also
after dying, in place of starting the map over), and F1 has both with "Restart map". When you finish a
map you see your kills, items, secrets and time before the next one.

Any WAD you own works, including a game's own data file (an IWAD, such as DOOM.WAD or DOOM2.WAD).
Imported maps stay on your computer. Before sharing maps converted from someone else's WAD, check
the terms in its text file; a commercial game's maps are not yours to share.


If something goes wrong
-----------------------
"modtools-log.txt" and "modloader-log.txt" in Delver's folder say what happened. If Mod Tools is not
on the main menu, see that Harminoff's Mod Loader is switched on under Mods there.

Made for Windows. On a Steam Deck it is meant to run through Proton, which has not been tried yet. It
does not run on the Linux Delver.


Making your own maps
--------------------
Use any Doom map editor and save as a PWAD. Classic Doom format ("Doom 2 in Doom format") and the
GZDoom formats (UDMF, and "Doom in Hexen format") all work. In the GZDoom formats, doors, lifts,
teleports, exits and floor movers are converted; scripts (ACS), 3D floors, slopes and polyobjects
are not, so keep the route through your map free of them.

- Scale: 64 map units = 1 Delver tile. Make corridors at least 64 units wide.
  Details smaller than about 24 units are lost.
- Walls at 0, 45 or 90 degrees convert cleanly. Other angles become a staircase of tiles.
- Steps: steps up to 24 units can be climbed, as in Doom. Taller stairs still work when each step is
  narrower than 64 units, because they are turned into ramps.
- Needed: a player 1 start.
- Converted:
  - doors: closed doors become doors that slide up when you press Use. A door that can't be fitted
    wall to wall on the tile grid, or isn't at 0 or 90 degrees, is left as an open gap;
  - columns thinner than a tile, as a column set piece;
  - windows (sill, lintel and the pillars between them), thin walls and small platforms, each
    rounded to a whole tile;
  - lifts (line specials 10, 21, 62, 88, 120-123);
  - teleporters (39 and 97, each with a teleport destination thing);
  - exits (11, 51, 52, 124).
- One-time floor moves happen when you press their switch (a button) or cross their line.
  Self-raising stairs are already built when you arrive.
- Monsters, weapons, ammo, health, armour, power-ups, barrels and most decorations become their
  Delver counterparts.
- Walls, floors and ceilings get Delver textures chosen by the standard Doom texture names
  (metal, brick, rock, wood, grass, water, slime, lava and so on), and sky ceilings show a sky.
  Names from the OTEX texture pack are recognised too. Other custom textures inside your WAD are
  not used; give walls a standard Doom or OTEX texture of the same kind and they will get the
  matching Delver texture.
- Nukage, slime and blood hurt only where the sector has a damaging special, as in Doom.
- Keys and locked doors work in Doom's three colours. A key stays with you; walk up to a door of its
  colour and it opens. A light of the key's colour marks a locked door. Doors worked by a switch or
  by walking over a line open that way: the switch is a button you press.
- Doors that shut by themselves in Doom shut here too, after a few seconds.
- Import several maps of one WAD together and each map's exit leads on to the next one, with secret
  exits going to the secret map. An exit with no next map returns to the map selector.
- Lines marked impassable (railings, bars, grates) block you here too. Monsters in a closet with a
  teleport line appear at its destination when you come near.
- Secret areas say so when you find them. Damaging floors that are not a liquid poison you while
  you stand on them. Things that hang from the ceiling in Doom become hanging chains.
- Crushers work, and hurt. Platforms that go up and down by themselves do too. Both are stone
  blocks, not the room's own ceiling or floor. A switch that stops one stops it for good.
- Not converted yet: Boom's generalised specials, and ZDoom scripts, 3D floors and polyobjects.
