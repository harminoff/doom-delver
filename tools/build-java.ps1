# Builds Doom Delver's code half: java-src\ compiled into mod\DoomDelver\java\ as Java 8 bytecode, with
# main.txt (the classes a code mod loader starts) and source.sha256 (a fingerprint of java-src that
# .\tools\wad2delver.ps1 -Check compares with the source, as it does for the importer).
#
# Delver ships its own Java 8 with no compiler, so the classes are committed with the mod. The game runs them
# only where a code mod loader is installed (Harminoff's Mod Loader puts one in); otherwise the folder is ignored.
# The build is repeatable: unchanged source gives the same files.
#
# The windows (doomdelver.tools) are made with Mod Tools, which comes with Harminoff's Mod Loader. tools\lib\modtools.jar
# is a copy of its classes to compile against, made by that repository's tools\build.ps1 -ApiTo; it never ships.
param(
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver",
    [string]$ModName = "DoomDelver"
)
$ErrorActionPreference = 'Stop'

$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$src = Join-Path $root 'java-src'
$out = Join-Path $root "mod\$ModName\java"
$jar = Join-Path $GameDir 'delver.jar'
# Compiled against the game's own jar where a loader has kept it (a loader's jar only adds classes anyway).
$original = Join-Path $GameDir 'delver.jar.original'
if (Test-Path -LiteralPath $original) { $jar = $original }
if (-not (Test-Path -LiteralPath $jar)) { throw "delver.jar not found in $GameDir (pass -GameDir)" }

$modTools = Join-Path $PSScriptRoot 'lib\modtools.jar'
if (-not (Test-Path -LiteralPath $modTools)) { throw "$modTools is missing: make it with the Mod Loader repository's tools\build.ps1 -ApiTo" }

$files = @(Get-ChildItem $src -Recurse -Filter *.java -ErrorAction SilentlyContinue | Sort-Object FullName | ForEach-Object { $_.FullName })
if ($files.Count -eq 0) { throw "No .java files under $src" }

if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory -Force $out | Out-Null
& javac -Xlint:-options --release 8 -encoding UTF-8 -cp "$jar;$modTools" -d $out @files
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }

$main = "# Classes a code mod loader starts when the game loads this mod, one a line (see java-src).`ndoomdelver.statusbar.Main`ndoomdelver.lives.Main`ndoomdelver.monsters.Main`ndoomdelver.items.Main`ndoomdelver.automap.Main`ndoomdelver.sounds.Main`ndoomdelver.tools.Main`n"
[IO.File]::WriteAllText((Join-Path $out 'main.txt'), $main, (New-Object Text.UTF8Encoding $false))

# The fingerprint, worked out by the importer's own ImporterStamp (the importer jar is committed).
$importer = Join-Path $root "mod\$ModName\importer\DoomDelverImporter.jar"
& java -cp $importer doomdelver.wad2delver.ImporterStamp $src (Join-Path $out 'source.sha256')
if ($LASTEXITCODE -ne 0) { throw "ImporterStamp failed with exit code $LASTEXITCODE" }
"Compiled $($files.Count) file(s) into $out"
