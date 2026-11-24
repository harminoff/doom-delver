# wad2delver: converts maps from a Doom WAD into Delver levels inside the mod.
#
#   .\tools\wad2delver.ps1 some.wad                      # every map in the WAD
#   .\tools\wad2delver.ps1 some.wad MAP01 MAP03          # just these maps
#   .\tools\wad2delver.ps1 some.wad -List                # list the maps
#   .\tools\wad2delver.ps1 some.wad -PreviewDir previews # also write a top-down PNG per map
#   .\tools\wad2delver.ps1 -WriteTestWad testmap.wad     # write our original test map
#   .\tools\wad2delver.ps1 -HubOnly                      # rebuild the map selector after editing dungeons.dat
#   .\tools\wad2delver.ps1 -Check                        # check the mod (levels, references, required mods)
#
# Each map becomes <ModDir>\levels\<wad>-<map>.bin and is appended to <ModDir>\data\dungeons.dat
# (entries already listed are left alone; -NoDungeons skips this). The in-game map selector
# (levels\map-select.bin, first in dungeons.dat) is then rebuilt (-NoHub skips this), and each
# converted map gets a "BACK TO MAP SELECT" portal next to its start (-NoReturn skips this).
# Monsters and items for one Doom skill are placed as Delver spawners (-Skill easy|medium|hard,
# default medium; -NoThings leaves them out). Walls, floors and ceilings get Delver textures chosen from
# the Doom texture names (-NoTextures leaves Delver's defaults).
#
# Any WAD is accepted, IWAD or PWAD. Never commit or publish maps converted from a commercial game's
# IWAD, and check each PWAD's text file for the author's reuse terms before publishing anything
# converted from it.
param(
    [Parameter(Position = 0)][string]$Wad,
    [Parameter(Position = 1, ValueFromRemainingArguments = $true)][string[]]$Maps,
    [switch]$List,
    [string]$ModDir,           # defaults to this repo's mod\DoomDelver
    [string]$PreviewDir,       # optional folder for top-down PNGs
    [switch]$NoDungeons,       # don't touch data\dungeons.dat
    [switch]$NoHub,            # don't rebuild the map selector
    [switch]$NoReturn,         # no return portal in converted maps
    [switch]$HubOnly,          # only rebuild the map selector from dungeons.dat
    [switch]$Check,            # only check the mod: levels, references, required Workshop mods
    [string[]]$With,           # with -Check: other local mods to check alongside (e.g. a My Maps folder)
    [int]$Units = 64,          # Doom map units per Delver tile
    [int]$Samples = 4,         # samples per tile edge
    [double]$Threshold = 0.3,  # open fraction needed for a tile to be open
    [int]$Lights = 2,          # a light every N tiles (0 = none)
    [ValidateSet('pools', 'sectors', 'even')][string]$Lighting = 'pools', # pools of light at sources; Doom's sector levels alone; or evenly bright
    [ValidateSet('easy', 'medium', 'hard')][string]$Skill = 'medium', # which Doom skill's monsters and items
    [switch]$NoThings,         # no monsters or items
    [switch]$NoTextures,       # Delver's default textures everywhere
    [switch]$NoFixtures,       # no sliding doors or pillars: doors stay open gaps, thin columns are lost
    [string]$WriteTestWad,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver"
)
$ErrorActionPreference = 'Stop'
# $PSScriptRoot is empty inside param() defaults on Windows PowerShell 5.1, so default here.
if (-not $ModDir) { $ModDir = Join-Path $PSScriptRoot '..\mod\DoomDelver' }

$src = Join-Path $PSScriptRoot 'wad2delver\src'
$build = Join-Path $PSScriptRoot 'wad2delver\build'
$jar = Join-Path $GameDir 'delver.jar'
$java = Join-Path $GameDir 'jre-x64-windows\bin\java.exe'   # the game's own Java 8 runtime

# Rebuild every run (a few seconds) so source edits are always picked up.
$files = @(Get-ChildItem $src -Recurse -Filter *.java | ForEach-Object { $_.FullName })
if (Test-Path $build) { Remove-Item -Recurse -Force $build }
New-Item -ItemType Directory -Force $build | Out-Null
& javac -Xlint:-options --release 8 -encoding UTF-8 -cp $jar -d $build @files
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }

$cp = "$build;$jar"
if ($WriteTestWad) {
    & $java -cp $cp doomdelver.wad2delver.TestMap $WriteTestWad
    exit $LASTEXITCODE
}
function Resolve-FullPath([string]$p) { $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($p) }

if ($Check) {
    $checkArgs = @(Resolve-FullPath $ModDir)
    foreach ($w in @($With | Where-Object { $_ })) { $checkArgs += @('--with', (Resolve-FullPath $w)) }
    & $java -cp $cp doomdelver.wad2delver.ModCheck @checkArgs
    exit $LASTEXITCODE
}
if ($HubOnly) {
    & $java -cp $cp doomdelver.wad2delver.Main --hub-only --mod (Resolve-FullPath $ModDir)
    exit $LASTEXITCODE
}
if (-not $Wad) { throw "Pass a .wad file, or -WriteTestWad <path>, or -HubOnly." }
if (-not (Test-Path -LiteralPath $Wad -PathType Leaf)) {
    Write-Host "WAD file not found: $Wad" -ForegroundColor Red
    exit 2
}
if ($List) {
    & $java -cp $cp doomdelver.wad2delver.Main $Wad --list
    exit $LASTEXITCODE
}

$inv = [Globalization.CultureInfo]::InvariantCulture
$argsList = @(Resolve-FullPath $Wad) + @($Maps | Where-Object { $_ }) + @(
    '--mod', (Resolve-FullPath $ModDir),
    '--units', $Units, '--samples', $Samples,
    '--threshold', $Threshold.ToString($inv), '--lights', $Lights, '--lighting', $Lighting, '--skill', $Skill)
if ($NoThings) { $argsList += '--no-things' }
if ($NoTextures) { $argsList += '--no-textures' }
if ($NoFixtures) { $argsList += '--no-fixtures' }
if ($PreviewDir) { $argsList += @('--preview-dir', (Resolve-FullPath $PreviewDir)) }
if ($NoDungeons) { $argsList += '--no-dungeons' }
if ($NoHub) { $argsList += '--no-hub' }
if ($NoReturn) { $argsList += '--no-return' }
& $java -cp $cp doomdelver.wad2delver.Main @argsList
exit $LASTEXITCODE
