# Tries Doom Delver's windows (Mod Tools, on Delver's main menu) in a throwaway copy of the game, test\game: the game's
# own untouched jar, Harminoff's Mod Loader, this checkout's mod\DoomDelver and the two Workshop mods it needs. The real
# game, its saves and the Workshop folder are only read. The copy has no steam_appid.txt, so Steam stays off.
#
#   .\tools\test-tools.ps1 import            # makes the copy afresh and plays tests\import.txt in it
#   .\tools\test-tools.ps1 import -Keep      # plays it in the copy as the last test left it (its My Maps, its saves)
#   .\tools\test-tools.ps1 none -NoLoaderItem # without the Mod Loader's Workshop item, as an older subscriber has it
#   .\tools\test-tools.ps1 import -OldLoader # with the older loader in delver.jar (this PC's must have it), not as a Java agent
#   .\tools\test-tools.ps1 play -Keep -Port 47912   # leaves the game running, answering as tools\devgame.ps1's does
#
# The scripts are played by the Mod Loader's own test driver; the steps are listed at the top of its
# tests\driver\src\modtoolsdriver\Driver.java. {WADS} in a script is the folder -Wads names. Pictures go in test\shots:
# they may show what a WAD holds, so they stay out of git and off the Workshop page.
param(
    [Parameter(Mandatory = $true)][string]$Name,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver",
    [string]$LoaderRepo,
    [string]$Wads,
    [switch]$Keep,
    [switch]$NoLoaderItem,
    [switch]$OldLoader,
    [int]$Port,
    [int]$Seconds = 240
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
if (-not $LoaderRepo) { $LoaderRepo = & (Join-Path $PSScriptRoot 'find-repo.ps1') 'delver-mod-loader', 'Delver Mod Loader' }
if (-not $LoaderRepo) { $LoaderRepo = 'https://github.com/harminoff/delver-mod-loader.git' }
if (-not $Wads) { $Wads = & (Join-Path $PSScriptRoot 'find-repo.ps1') 'doom-delver', 'Doom Delver' }   # this repository's main checkout, whose WADs are git-ignored
if (-not $Wads) { $Wads = $root }
$test = Join-Path $root 'test'
$copy = Join-Path $test 'game'
$loader = Join-Path $test 'loader'
$gameJar = Join-Path $GameDir 'delver.jar.original'
if (-not (Test-Path -LiteralPath $gameJar)) { $gameJar = Join-Path $GameDir 'delver.jar' }
$script = Join-Path $root "tests\$Name.txt"
if (-not (Test-Path $script)) { throw "There is no tests\$Name.txt" }
New-Item -ItemType Directory -Force (Join-Path $copy 'save'), (Join-Path $copy 'mods'), (Join-Path $test 'shots'), (Join-Path $test 'tmp') | Out-Null

# The Mod Loader is built in a clone of its repository, so that nothing is written in that one.
if (-not (Test-Path $loader)) { & git clone -q $LoaderRepo $loader }
if (-not (Test-Path (Join-Path $loader 'build\modtools.jar'))) { & (Join-Path $loader 'tools\build.ps1') -GameDir $GameDir }

if (-not (Test-Path (Join-Path $copy 'delver.jar'))) {
    Copy-Item -LiteralPath $gameJar (Join-Path $copy 'delver.jar')
    Copy-Item -Recurse -LiteralPath (Join-Path $GameDir 'jre-x64-windows') $copy
}
Copy-Item -Force (Join-Path $loader 'item\HarminoffModLoader.jar') $copy
[IO.File]::WriteAllText((Join-Path $copy 'devgame-folder.txt'), "A throwaway copy: the dev game's server may start new games here.`n")
$mods = Join-Path $copy 'mods'
foreach ($mod in Get-ChildItem -LiteralPath $mods -Directory) {
    if (-not $Keep -or $mod.Name -ne 'DoomDelver-MyMaps') { Remove-Item -Recurse -Force -LiteralPath $mod.FullName }
}
if (-not $Keep) {
    Get-ChildItem -LiteralPath (Join-Path $copy 'save') | Remove-Item -Recurse -Force
    # Settings of its own, or those of this PC's old importer would be taken over.
    [IO.File]::WriteAllText((Join-Path $copy 'doomdelver-settings.txt'), "names=true`n")
    [IO.File]::WriteAllText((Join-Path $copy 'save\options.txt'), "{`n`"fullScreen`": false,`n`"musicVolume`": 0,`n`"sfxVolume`": 0,`n`"fpsLimit`": 60`n}`n")
}
Copy-Item -Recurse (Join-Path $root 'mod\DoomDelver') (Join-Path $mods 'DoomDelver')
foreach ($id in '892124048', '2806440139') { Copy-Item -Recurse (Join-Path $GameDir "..\..\workshop\content\249630\$id") (Join-Path $mods $id) }
if (-not $NoLoaderItem) { Copy-Item -Recurse (Join-Path $loader 'item') (Join-Path $mods 'HarminoffModLoader') }

$driver = Join-Path $loader 'tests\driver\src'
if ($Port) {
    # The driver closes the game after three minutes, also when its script is done: here only while the script goes on.
    $kept = Join-Path $test 'driver'
    New-Item -ItemType Directory -Force $kept | Out-Null
    $source = [IO.File]::ReadAllText((Join-Path $driver 'modtoolsdriver\Driver.java'))
    if (-not $source.Contains('if (clock > 180f)')) { throw 'The driver ends its scripts in another way now: see to it in tools\test-tools.ps1' }
    [IO.File]::WriteAllText((Join-Path $kept 'Driver.java'), $source.Replace('if (clock > 180f)', 'if (clock > 180f && at < script.size())'))
    $driver = $kept
}
$parts = @(@{ name = 'ToolsDriver'; from = @($driver); main = 'modtoolsdriver.Driver' })
if ($Port) { $parts += @{ name = 'ToolsBridge'; from = @((Join-Path $root 'tests\bridge'), (Join-Path $root 'tools\devgame\src')); main = 'doomdelver.devgame.Bridge' } }
foreach ($part in $parts) {
    $java = Join-Path $mods "$($part.name)\java"
    New-Item -ItemType Directory -Force $java | Out-Null
    $sources = @($part.from | ForEach-Object { Get-ChildItem -Recurse -Filter *.java $_ } | ForEach-Object { $_.FullName })
    & javac -Xlint:-options -XDsuppressNotes --release 8 -encoding UTF-8 -cp "$gameJar;$(Join-Path $loader 'build\modtools.jar')" -d $java @sources
    if ($LASTEXITCODE -ne 0) { throw "javac failed on $($part.name)" }
    [IO.File]::WriteAllText((Join-Path $java 'main.txt'), "$($part.main)`n")
}

$played = Join-Path $test "$Name.script.txt"
[IO.File]::WriteAllText($played, [IO.File]::ReadAllText($script).Replace('{WADS}', $Wads.Replace('\', '/')))
# The loader, as an old setup has it or as a new one does.
if ($OldLoader) {
    Copy-Item -Force -LiteralPath (Join-Path $GameDir 'delver.jar') (Join-Path $copy 'delver-old-loader.jar')
    $start = '-jar', 'delver-old-loader.jar'
} else {
    $start = '-javaagent:HarminoffModLoader.jar', '-jar', 'delver.jar'
}
$log = Join-Path $test "$Name.log"
$env:MODTOOLS_SCRIPT = $played
$env:MODTOOLS_SHOTS = Join-Path $test 'shots'
if ($Port) { $env:DOOMDELVER_TEST_PORT = "$Port" }
try {
    $game = Start-Process -FilePath (Join-Path $copy 'jre-x64-windows\bin\java.exe') -WorkingDirectory $copy -PassThru -NoNewWindow `
        -RedirectStandardOutput $log -RedirectStandardError "$log.err" `
        -ArgumentList (@('-Xmx884m', '-Djava.io.tmpdir=../tmp') + $start)
    if ($Port) {
        "The game runs as process $($game.Id) and answers on http://127.0.0.1:$Port (/quit closes it). Its log is $log"
        return
    }
    if (-not $game.WaitForExit($Seconds * 1000)) {
        $game.Kill()   # the one started here, and no other
        "The game was still running after $Seconds seconds and was stopped."
    }
} finally {
    Remove-Item Env:MODTOOLS_SCRIPT, Env:MODTOOLS_SHOTS
    if ($Port) { Remove-Item Env:DOOMDELVER_TEST_PORT }
}
$said = Get-Content $log | Where-Object { $_ -match '^\[(driver|modtools|modloader|Doom Delver)\]' }
$said
if (Test-Path "$log.err") { Get-Content "$log.err" | Select-Object -First 30 }
if (-not ($said -match '\[driver\] PASSED')) { exit 1 }
