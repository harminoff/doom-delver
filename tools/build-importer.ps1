# Builds the importer the mod ships: mod\DoomDelver\importer\DoomDelverImporter.jar.
# It holds the wad2delver classes, compiled for Java 8 against delver.jar. The windows under Mod Tools (java-src,
# doomdelver.tools) run it in a process of its own on Delver's own Java; delver.jar is never copied into it.
#
# The jar is committed, so the mod (and its Workshop upload) always has a working importer. Rebuild it
# after changing the converter: it carries a fingerprint of the source it was built from, and
# .\tools\wad2delver.ps1 -Check fails while that doesn't match the current source.
# The build is repeatable: unchanged source gives a byte-identical jar, so rebuilding adds no git noise.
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

$files = @(Get-ChildItem $src -Recurse -Filter *.java | Sort-Object FullName | ForEach-Object { $_.FullName })
if (Test-Path $classes) { Remove-Item -Recurse -Force $classes }
New-Item -ItemType Directory -Force $classes, $outDir | Out-Null
& javac -Xlint:-options --release 8 -encoding UTF-8 -cp $jar -d $classes @files
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }

# Fingerprint of the source, read back by ModCheck.
& java -cp $classes doomdelver.wad2delver.ImporterStamp $src (Join-Path $classes 'doomdelver\wad2delver\importer-source.sha256')
if ($LASTEXITCODE -ne 0) { throw "ImporterStamp failed with exit code $LASTEXITCODE" }

# A fixed date on every entry makes the jar repeatable (jar 19 or later).
if (Test-Path $out) { Remove-Item -Force $out }
& jar --create --file $out --date=2026-01-01T00:00:00Z --main-class doomdelver.wad2delver.MyMaps -C $classes .
if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE" }
Write-Host "Built $((Resolve-Path $out).Path)"
