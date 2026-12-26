# Starts a copy of Delver for checking Doom Delver in 3D, driven over 127.0.0.1 (see tools\delver-mcp).
#
# It runs on Delver's own Java with the game's classes on the class path; nothing in Delver's folder is
# changed. Its working folder is one of its own (default %LOCALAPPDATA%\DoomDelverDev), so it has its own
# saves, options and mods list: the player's are never read or written. Its mods folder holds links to
# this checkout's mod\DoomDelver (and, if asked, the player's My Maps and Delver HD). No Steam, so no
# Workshop mods and no achievements.
#
#   .\tools\devgame.ps1                 # build, start, wait until it answers
#   .\tools\devgame.ps1 -WithMyMaps     # also the maps the player imported
#   .\tools\devgame.ps1 -MyMapsDir D    # a My Maps folder of your own instead (made with MyMaps --dir D)
#   .\tools\devgame.ps1 -WithHD         # also Delver HD (its shaders, and its code through the code mod loader)
#   .\tools\devgame.ps1 -CodeMods       # code mods on (Doom Delver's status bar) through the code mod loader, without Delver HD
#   .\tools\devgame.ps1 -Stop           # close it
#
# The code mod loader is the one this PC's Delver has: in delver.jar (the older setups), or Harminoff's Mod Loader,
# which delver.l4j.ini names as a Java agent.
param(
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver",
    [string]$Folder = (Join-Path $env:LOCALAPPDATA 'DoomDelverDev'),
    [int]$Port = 47812,
    [int]$Width = 1280,
    [int]$Height = 720,
    [switch]$WithMyMaps,
    [string]$MyMapsDir,
    [switch]$WithHD,
    [switch]$CodeMods,
    [string]$HDDir,
    [switch]$Stop
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$base = "http://127.0.0.1:$Port"

function Test-Answer {
    try { Invoke-RestMethod -Uri "$base/status" -TimeoutSec 3 } catch { $null }
}

if ($Stop) {
    try { Invoke-RestMethod -Uri "$base/quit" -TimeoutSec 5 | Out-Null; Write-Host "Asked the dev game to close." }
    catch { Write-Host "No dev game answered on port $Port." }
    exit 0
}
if (Test-Answer) { Write-Host "A dev game already answers on port $Port. Use -Stop first to start a fresh one."; exit 0 }

$jar = Join-Path $GameDir 'delver.jar'
$java = Join-Path $GameDir 'jre-x64-windows\bin\java.exe'
if (-not (Test-Path -LiteralPath $jar)) { throw "delver.jar not found in $GameDir (pass -GameDir)" }
if (-not (Test-Path -LiteralPath $java)) { throw "Delver's own Java not found at $java" }

# Build.
$src = Join-Path $PSScriptRoot 'devgame\src'
$classes = Join-Path $PSScriptRoot 'devgame\build'
if (Test-Path $classes) { Remove-Item -Recurse -Force $classes }
New-Item -ItemType Directory -Force $classes | Out-Null
$files = @(Get-ChildItem $src -Recurse -Filter *.java | ForEach-Object { $_.FullName })
& javac -Xlint:-options --release 8 -encoding UTF-8 -cp $jar -d $classes @files
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }

# The dev game's own folder. Links in its mods folder are taken out with rmdir, which removes the link
# and never what it points at.
New-Item -ItemType Directory -Force $Folder, (Join-Path $Folder 'mods'), (Join-Path $Folder 'save') | Out-Null
Set-Content -LiteralPath (Join-Path $Folder 'devgame-folder.txt') -Value "The Doom Delver dev game's own folder (tools\devgame.ps1). Safe to delete." -Encoding ASCII
foreach ($old in Get-ChildItem -LiteralPath (Join-Path $Folder 'mods') -Force) {
    if ($old.Attributes -band [IO.FileAttributes]::ReparsePoint) { cmd /c rmdir "$($old.FullName)" | Out-Null }
    else { throw "Unexpected folder in the dev game's mods folder (not a link): $($old.FullName)" }
}
function Add-Link([string]$name, [string]$target) {
    if (-not (Test-Path -LiteralPath $target)) { throw "Not found: $target" }
    cmd /c mklink /J "$(Join-Path $Folder "mods\$name")" "$target" | Out-Null
    Write-Host "  mods\$name -> $target"
}
Write-Host "Dev game folder: $Folder"
Add-Link 'DoomDelver' (Join-Path $root 'mod\DoomDelver')
if ($MyMapsDir) { Add-Link 'DoomDelver-MyMaps' (Resolve-Path -LiteralPath $MyMapsDir).Path }
elseif ($WithMyMaps) { Add-Link 'DoomDelver-MyMaps' (Join-Path $GameDir 'mods\DoomDelver-MyMaps') }
# The Workshop mods Doom Delver needs (RequiredMods.java), if this PC is subscribed to them. Named so they
# load after Doom Delver, as the Workshop's own copies do.
$workshop = Join-Path $GameDir '..\..\workshop\content\249630'
foreach ($id in @('892124048', '2806440139')) {
    $item = Join-Path $workshop $id
    if (Test-Path -LiteralPath $item) { Add-Link "Workshop-$id" (Resolve-Path -LiteralPath $item).Path }
    else { Write-Host "  (Workshop item $id isn't on this PC: its monsters or guns will be missing)" }
}
if ($HDDir) { $WithHD = $true }
if ($HDDir) {
    if (-not (Test-Path (Join-Path $HDDir 'java\hddelver\Main.class'))) { throw "No built Delver HD in $HDDir (java\hddelver\Main.class)" }
    Add-Link 'HDDelver' (Resolve-Path -LiteralPath $HDDir).Path
} elseif ($WithHD) {
    $hd = Get-ChildItem (Join-Path $GameDir '..\..\workshop\content\249630') -Directory -ErrorAction SilentlyContinue |
        Where-Object { Test-Path (Join-Path $_.FullName 'java\hddelver\Main.class') } | Select-Object -First 1
    if (-not $hd) { $hd = Get-Item -LiteralPath (Join-Path $GameDir 'mods\HDDelver') -ErrorAction SilentlyContinue }
    if (-not $hd) { throw "Delver HD not found (Workshop or mods\HDDelver)" }
    Add-Link 'HDDelver' $hd.FullName
}
# Without Delver HD its filter can't be found and the game draws magenta: post processing off.
$options = Join-Path $Folder 'save\options.txt'
if (-not $WithHD -and (Test-Path -LiteralPath $options)) {
    $text = Get-Content -LiteralPath $options -Raw
    if ($text -match '"postProcessFilter":\s*"post_filter_HD"') {
        $text = $text -replace '"enablePostProcessing":\s*true', '"enablePostProcessing": false'
        [IO.File]::WriteAllText($options, $text, (New-Object Text.UTF8Encoding $false))
        Write-Host "  (post processing off: the options name Delver HD's filter, and Delver HD isn't on)"
    }
}
# Every mod in the folder on, in a fresh list.
Remove-Item -LiteralPath (Join-Path $Folder 'save\modslist.dat') -ErrorAction SilentlyContinue

# The jar that has the loader's class: delver.jar itself, or the one a -javaagent: line of delver.l4j.ini names.
function Test-Loader([string]$file) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($file)
    try { return $null -ne $zip.GetEntry('delvermods/loader/Loader.class') } finally { $zip.Dispose() }
}
function Find-Loader {
    if (Test-Loader $jar) { return $jar }
    $ini = Join-Path $GameDir 'delver.l4j.ini'
    if (-not (Test-Path -LiteralPath $ini)) { return $null }
    foreach ($line in Get-Content -LiteralPath $ini) {
        $line = $line.Trim([char]0xFEFF, ' ', "`t").Replace('"', '')
        if (-not $line.StartsWith('-javaagent:')) { continue }
        $agent = $line.Substring(11).Replace('%EXEDIR%', $GameDir)
        $options = $agent.IndexOf('.jar=', [StringComparison]::OrdinalIgnoreCase)
        if ($options -ge 0) { $agent = $agent.Substring(0, $options + 4) }
        if (-not [IO.Path]::IsPathRooted($agent)) { $agent = Join-Path $GameDir $agent }
        if ((Test-Path -LiteralPath $agent -PathType Leaf) -and (Test-Loader $agent)) { return $agent }
    }
    return $null
}
$cp = "$jar;$classes"
if ($WithHD -or $CodeMods) {
    $loader = Find-Loader
    if (-not $loader) { throw "This PC's Delver has no code mod loader: set up Harminoff's Mod Loader (workshop\loader-id.txt has its Workshop id)" }
    if ($loader -ne $jar) { $cp += ";$loader" }
    Write-Host "  code mods on, with the loader in $loader"
}
$hdOn = if ($WithHD -or $CodeMods) { 'true' } else { 'false' }
$arguments = "-Ddoomdelver.port=$Port -Ddoomdelver.width=$Width -Ddoomdelver.height=$Height -Ddoomdelver.withHD=$hdOn -cp `"$cp`" doomdelver.devgame.Launch"
# java.exe with its console hidden: the game's own window still shows. Its output goes to devgame-log.txt.
$proc = Start-Process -FilePath $java -ArgumentList $arguments -WorkingDirectory $Folder -WindowStyle Hidden -PassThru
Write-Host "Started (process $($proc.Id)); waiting for it to answer on port $Port..."
for ($i = 0; $i -lt 90; $i++) {
    Start-Sleep -Seconds 1
    if ($proc.HasExited) { throw "The dev game closed (exit $($proc.ExitCode)); see $(Join-Path $Folder 'devgame-log.txt')" }
    $s = Test-Answer
    if ($s) { Write-Host "Ready: $($s | ConvertTo-Json -Compress)"; exit 0 }
}
throw "No answer after 90 seconds; see $(Join-Path $Folder 'devgame-log.txt')"
