# Builds the player-facing importer: mod\DoomDelver\importer\DoomDelverImporter.jar.
# It holds the wad2delver classes, compiled for Java 8 against delver.jar, and runs on Delver's own Java
# through "Import Maps.bat" (delver.jar is put on the class path there, never copied).
# Run this before uploading the mod to the Workshop; the jar is a build output and isn't committed.
param(
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver"
)
$ErrorActionPreference = 'Stop'
$src = Join-Path $PSScriptRoot 'wad2delver\src'
$classes = Join-Path $PSScriptRoot 'wad2delver\build-importer'
$outDir = Join-Path $PSScriptRoot '..\mod\DoomDelver\importer'
$out = Join-Path $outDir 'DoomDelverImporter.jar'
$jar = Join-Path $GameDir 'delver.jar'
if (-not (Test-Path -LiteralPath $jar)) { throw "delver.jar not found in $GameDir (pass -GameDir)" }

$files = @(Get-ChildItem $src -Recurse -Filter *.java | ForEach-Object { $_.FullName })
if (Test-Path $classes) { Remove-Item -Recurse -Force $classes }
New-Item -ItemType Directory -Force $classes, $outDir | Out-Null
& javac -Xlint:-options --release 8 -encoding UTF-8 -cp $jar -d $classes @files
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
if (Test-Path $out) { Remove-Item -Force $out }
& jar --create --file $out --main-class doomdelver.wad2delver.Importer -C $classes .
if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE" }
Write-Host "Built $((Resolve-Path $out).Path)"
