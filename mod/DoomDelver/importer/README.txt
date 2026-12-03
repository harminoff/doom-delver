Doom Delver importer
====================

Adds Doom maps to Doom Delver: maps you made yourself, community-made maps, or the maps of a
Doom game you own.
They go into your own "My Maps" mod, so updates to Doom Delver never touch them.

Needs: Windows, and Delver installed through Steam. The importer runs on Delver's own Java;
there's nothing else to install.


Using it
--------
1. Double-click "Import Maps.bat" in this folder. The first time, it offers to put a shortcut on
   your desktop and in the Start menu, so you never have to find this folder again.
   The Steam Workshop copy of this folder is
   <Steam>\steamapps\workshop\content\249630\3845461548\importer
   If Steam is installed in the usual place, press Windows+R and paste this line to start it:
   "%ProgramFiles(x86)%\Steam\steamapps\workshop\content\249630\3845461548\importer\Import Maps.bat"
2. Drop a .wad file on the window, or click "Choose a file...". A .zip or .pk3 with a WAD inside
   works too. The window lists the maps, draws the one you click from above, and shows the text
   file that came with it.
3. Click "Import". Each map is imported at all three Doom skills, and once more as a roguelike.
4. Click "Play Doom Delver". It switches on, in Delver's list of mods, Doom Delver, your My Maps
   and the two Workshop mods Doom Delver needs (Guns! and the Enemy Pack), and switches off any
   other copy of Doom Delver. Then it starts Delver through Steam. If Delver is running it asks to
   close it first: Delver only reads its list of mods as it starts. "Mods..." lists all of
   Delver's mods: the ones Doom Delver needs are ticked and can't be unticked, other copies of
   Doom Delver can't be ticked, and the rest you switch as you like; your choices are made when
   you press Play. Switching Delver HD off also switches off HD-Maps and its screen filter (left
   on, the screen would come up magenta). The line beside the buttons says what Play will
   switch, or what is missing.
5. Start a NEW game in Delver. In the map selector your maps hang as pictures on the walls east
   of where you start. Walk into a picture and pick easy, medium, hard or roguelike to play its map.

Roguelike is the same map filled by Delver instead of Doom: its monsters are Delver's own, picked
at random, and its weapons, health and armor are random Delver loot, different every new game.
Doors, keys, switches and bosses stay as they are, and you keep your pistol and find bullets for it.

Nine settings sit under the Import button. They are remembered, and shape maps imported from then
on; press "Update all" to convert the maps you already have again.
- Lighting: "Moody" has pools of light and shadow, "Doom" lights each room as brightly as Doom
  does, "Bright" lights everything fully.
- Doom sounds: monsters, guns, doors (fast ones too), lifts, switches and crushers use Doom's sound effects. They
  are in a Doom game's own WAD (doom.wad, doom2.wad, or Freedoom's), not in most community maps,
  so the first time you tick the box it asks for one and copies its sounds into your My Maps
  folder. They stay on your computer and are not part of Doom Delver. With code
  mods switched on (see below), your own death and pain, the teleporter and the pistol you start
  with use Doom's sounds too, in the maps you imported; without, those four stay Delver's.
- Doom music: each map plays its Doom music, looping. A map's own WAD is used when it has music
  (MUS or MIDI); most community maps use the music of the Doom game they were made for, so the
  first time you tick the box it asks for that game's WAD. Doom's music is a score, not a
  recording, so the importer plays it with your computer's own MIDI instruments and saves the
  result in your My Maps folder, about 2.5 MB per minute of music. It sounds like General MIDI, not like Doom's
  original sound card. Delver's own music volume setting applies. Unticked, your maps play Delver's
  own dungeon music, which the importer copies out of the game into your My Maps folder.
- Doom textures: floors, ceilings and walls use Doom's own textures, not Delver's nearest look-alike.
  They come from the map's own WAD when it has some, otherwise from the Doom game's WAD, and the ones
  your maps use are copied into your My Maps folder. Outdoor areas get Doom's sky. Nukage, water,
  lava and blood are drawn with Doom's textures too, and hurt (or don't) as before. A texture is placed by the tile, so it won't line up exactly as in Doom.
- Thin walls (experimental, needs Doom textures): a wall or window frame thinner than a tile is drawn
  at its own thickness, not as a whole tile. Supports between windows become posts and windows stop
  being tunnels. It is new: expect odd spots, and turn it off if a map looks wrong.
- Doom item sprites: ammo, the small health and armor bonuses, the power-ups (invulnerability,
  radiation suit, light goggles, computer map, partial invisibility), keys, barrels and the
  decorations that stand on the floor (lamps, torches, pillars, trees, corpses) are drawn with
  Doom's own sprites, copied from the Doom game's WAD. Guns keep their look (a gun's picture is
  also how it looks in your hand), and health and armor stay the Delver items they become.
- Doom monster sprites: the mod's monsters are drawn with Doom's own sprites, seen from the front.
  They move, fight and sound as before. A monster your WAD doesn't have (Doom II's, with a Doom WAD)
  keeps its Delver look. With Doom item sprites on, hanging bodies are Doom's too.
- Doom status bar: a status bar along the bottom of the screen in place of Delver's health bar,
  laid out as Doom's and drawn in Delver's own style: ammo, health, level, Doom's face, armour, keys
  and gold. The face comes from a Doom game's WAD you own. This one applies at once, with no
  "Update all". The first time the importer opens it asks whether you want it.
  The bar is code, and Delver only runs a mod's code with a "code mod loader": two small files
  added to Delver's delver.jar (the same loader the Delver HD app installs). The importer adds it
  when you turn the bar on, keeping the untouched game as delver.jar.original; its window closes
  and opens again while it does that, and Delver must be closed. With the loader in, any mod you
  switch on that has a "java" folder can run code on your PC. A game update or Steam's "verify
  integrity of game files" takes the loader out again; the importer offers to put it back the next
  time it opens. Turning the box off brings Delver's health bar back and leaves the loader in.
  With the bar on, Delver's hotbar along the top is hidden while you play (the number keys still
  choose its items) and shows while the inventory is open. The bar shows from the next time you
  start Delver.
- Doom map names (on to begin with): a map is called by its own name where that is known, "Hangar"
  and not "doom1 E1M1". A map you renamed yourself keeps your name.

You can also add levels made in DelvEdit, Delver's own editor ("Add a DelvEdit level..."). They get
a "BACK TO MAP SELECT" portal next to their player start.

Your maps live in <Delver>\mods\DoomDelver-MyMaps. In the importer you can move them up and
down (they hang in the game in that order), rename them and remove them. Do it there, not by
deleting files.

You can import as many maps as you like. The gallery has room for 30 pictures: the first 30 in
the importer's list hang there. Every map, those 30 and any past them, is also in Doom Delver's
map menu, which opens when you arrive in the map selector and again on F1. It lists your maps by
the WAD they came from (a Doom game's episodes each get a list of their own), then asks for the
difficulty. "New game" starts a map from the beginning, "Continue" goes back into the last one as
you left it, and with "Pistol start" on every new map starts with the starting kit. In a map, F6
saves your game and F9 loads it (also after dying, in place of starting the map over), and F1 has
both with "Restart map". When you finish a map you see your kills, items, secrets and time before
the next one. The menu is code, so it needs code mods switched on in Delver: the importer offers to
do that when you import your 31st map, and ticking "Doom status bar" does it too.

Importing a WAD you already imported replaces its maps where they are. "Update all" converts
every map again from its WAD: do that after Doom Delver updates, to get its improvements.

On Linux or macOS, try "import-maps.sh" or "Import Maps.command" in this folder. They are untested.

Any WAD you own works, including a game's own data file (an IWAD, such as DOOM.WAD or DOOM2.WAD).
Imported maps stay on your computer. Before sharing maps converted from someone else's WAD, check
the terms in its text file; a commercial game's maps are not yours to share.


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
