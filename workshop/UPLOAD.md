# Putting Doom Delver on the Steam Workshop

Uploading is done by hand, from Delver's editor, with your own Steam account. Nothing here uploads anything.

## Before the first upload

1. Commit everything that should ship. Only committed files go into the upload folder.
2. Make the upload folder:
   ```powershell
   .\tools\package-workshop.ps1
   ```
   It writes `dist\DoomDelver` (a clean copy of `mod\DoomDelver` as committed), refuses to continue if a WAD or a `doom1-*` level got in, and runs the mod check on the copy.
3. Subscribe to the two required mods yourself (Guns!, Enemy Pack Mod) if you haven't.

## Uploading

1. Start **DelvEdit** (`DelvEdit.exe` in Delver's folder) with Steam running.
2. **File > Upload Mod to Workshop**.
3. **Pick Mod Folder**: `dist\DoomDelver`.
4. **Title**: `Doom Delver`.
5. **Preview Image > Choose Image**: `dist\DoomDelver\modPreview.png`.
6. **Create New Mod** the first time, **Update Mod** after that.
7. If it says you need to accept the Steam Workshop agreement, do that on Steam's page and try again.

The editor sets the item's description to "Initial Mod Upload". Everything else is done on the item's Steam page.

## On the item's Steam page

1. **Visibility: Hidden or Friends-only** at first, so you can test it before anyone else sees it.
2. **Description**: paste `workshop\description.txt`, which already has the item's id (3845461548) in it.
3. **Add/Remove Required Items**: add Guns! (892124048) and Enemy Pack Mod (2806440139).
4. Add a few screenshots: the gallery, a map, the importer window.

## The Workshop item

Doom Delver is item 3845461548: https://steamcommunity.com/sharedfiles/filedetails/?id=3845461548

`mod\DoomDelver\modInfo.json` holds that id, so every upload from the packaged folder updates this item. Use **Update Mod** in the editor, never **Create New Mod**.

## Test it as a subscriber

Do this while the item is still hidden.

1. Move your working link out of the way: rename `<Delver>\mods\DoomDelver` (the link, not the repository), so the game only sees the Workshop copy. Leave `mods\DoomDelver-MyMaps` where it is.
2. Subscribe to your own item, start Delver, check all three mods are on in **Manage Mods**, and start a new game.
3. Run `Import Maps.bat` from `steamapps\workshop\content\249630\3845461548\importer` and import a map.
4. Check: the gallery, a bundled map, your imported map, and the way back.
5. Put the link back when you are done.

Things that have only ever been tested from a local `mods` folder, and so are worth a look here: that Steam accepts the `.bat`, `.jar`, `.sh` and `.command` files; that Windows doesn't block the batch file; and that the importer finds the game from the Workshop folder (this was tested with a stand-in folder, not a real subscription).

## Updating later

1. Commit, then `.\tools\package-workshop.ps1`.
2. DelvEdit > Upload Mod to Workshop > pick `dist\DoomDelver` > **Update Mod**.
3. On the item's Steam page, **Change Notes** tab: paste `workshop\changelog.txt` (Steam takes its BBCode) as the notes for this update.
4. If `workshop\description.txt` changed, paste it into the description too (**Edit title & description**).
5. Tell players to press **Update all** in the importer, which converts their own maps again with the new version. The change notes already say so.
