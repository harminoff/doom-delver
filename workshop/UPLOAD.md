# Putting Doom Delver on the Steam Workshop

Uploading is done with your own Steam account by `tools\upload-workshop.ps1`. Steam must be running and signed in; the script asks for no name or password. Close Delver first: the uploader uses the Steam library in DelvEdit.jar, which can't reach Steam while the game has it open. It needs Java 22 or later on the path.

Doom Delver is item 3845461548: https://steamcommunity.com/sharedfiles/filedetails/?id=3845461548. It is **public**, and people are subscribed to it: an upload goes to them at once. `mod\DoomDelver\modInfo.json` holds the id, and the script refuses a folder that names any other item.

## Harminoff's Mod Loader

The page, the change notes and the mod's own texts (`importer\README.txt`, `importer\Import Maps.bat`, `README.md`) send players to the loader, by its Workshop id. The number is kept only in `workshop\loader-id.txt`; the scripts put it in place of `{LOADER_ID}`. While that file is empty the package can be made for trying (it warns), and `upload-workshop.ps1` refuses to upload.

After the first upload with the loader in it, add the loader to the item's required items, beside Guns! (892124048) and Enemy Pack Mod (2806440139): with `tools\set-required.ps1` of the loader's repository, or by hand on the item's page (**Add/Remove Required Items**).

## Updating

1. Write `workshop\changelog.txt` (Steam takes its BBCode), and `workshop\description.txt` if the page changes. Rebuild what is built: `.\tools\build-importer.ps1`, then `.\tools\build-java.ps1`. **Commit**: only committed files go into the upload folder.
2. `.\tools\package-workshop.ps1` writes `dist\DoomDelver`, a clean copy of `mod\DoomDelver` as committed, refuses to continue if a WAD or a `doom1-*` level got in, and runs the mod check on the copy.
3. `.\tools\upload-workshop.ps1 -Plan` says what would be sent, without Steam. `-Check` also asks Steam what the item has now, and uploads nothing.
4. `.\tools\upload-workshop.ps1` makes the folder afresh and uploads it, with the change notes and the description.

Who can see the item stays as it is, unless `-Visibility public`, `friends` or `private` is given. `-NoDescription` leaves the page's text alone.

## The page

- `description.txt` is Steam's BBCode, and stays under 8000 bytes. Lines starting with `;;` are notes and are not sent.
- The preview picture is `mod\DoomDelver\modPreview.png`.
- The pictures beside it were put there by hand, and an upload leaves them alone. If there is ever a folder `workshop\screenshots`, its `screenshot-*.png` and `.jpg` are uploaded too. Never put anything from a commercial game's WAD in a picture.

## Test it as a subscriber

1. Move your working link out of the way: rename `<Delver>\mods\DoomDelver` (the link, not the repository), so the game only sees the Workshop copy. Leave `mods\DoomDelver-MyMaps` where it is.
2. Subscribe to the item and to the ones it needs, start Delver, and look under **Mod Tools**: **The mods Doom Delver needs** should say that all are on.
3. Import a map there, start a new game, and check the gallery, a bundled map, your imported map, and the way back.
4. Put the link back when you are done.

Before uploading, `tools\test-tools.ps1` tries the windows in a throwaway copy of the game (see `docs\HOW-IT-WORKS.md`, **Trying the windows**).
