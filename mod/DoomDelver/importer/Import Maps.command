#!/bin/sh
# Doom Delver importer for Linux and macOS: adds Doom maps (from any WAD you own) to your "My Maps" mod.
# NOT TESTED on either system. It looks for Delver next to this mod, then in Steam's usual places, and
# runs the importer on the Java that comes with Delver, or the one on your PATH.
HERE="$(cd "$(dirname "$0")" && pwd)"
GAME=""
for g in "$HERE/../../.." "$HERE/../../../../../common/Delver" \
         "$HOME/.steam/steam/steamapps/common/Delver" "$HOME/.local/share/Steam/steamapps/common/Delver" \
         "$HOME/Library/Application Support/Steam/steamapps/common/Delver" \
         "$HOME/Library/Application Support/Steam/steamapps/common/Delver/Delver.app/Contents/Resources" \
         "$HOME/Library/Application Support/Steam/steamapps/common/Delver/Delver.app/Contents/Java"; do
  if [ -z "$GAME" ] && [ -f "$g/delver.jar" ]; then GAME="$(cd "$g" && pwd)"; fi
done
if [ -z "$GAME" ]; then
  echo "Couldn't find Delver (no delver.jar). Edit this file and set GAME to the folder that holds delver.jar."
  exit 1
fi
JAVA=""
for j in "$GAME"/jre*/bin/java "$GAME"/../jre*/bin/java; do
  if [ -z "$JAVA" ] && [ -x "$j" ]; then JAVA="$j"; fi
done
if [ -z "$JAVA" ]; then JAVA="$(command -v java)"; fi
if [ -z "$JAVA" ]; then
  echo "Couldn't find Java. Install a Java 8 or newer runtime, or point JAVA at the one that came with Delver."
  exit 1
fi
exec "$JAVA" -cp "$HERE/DoomDelverImporter.jar:$GAME/delver.jar" doomdelver.wad2delver.Importer "$GAME" "$@"
