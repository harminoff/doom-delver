# Puts Doom Delver on the Steam Workshop: makes the upload folder (tools\package-workshop.ps1, with its checks) and
# uploads it, with workshop\changelog.txt as the change notes and workshop\description.txt as the description. It does
# what Delver's editor does from File > Upload Mod to Workshop, and the pasting on the item's page as well. From the
# Delver Floors project's upload script, itself from Delver HD's.
#
#   .\tools\upload-workshop.ps1 -Plan                # uploads nothing, asks Steam nothing: says what would be sent
#   .\tools\upload-workshop.ps1 -Check               # uploads nothing: says what would be sent and what Steam has now
#   .\tools\upload-workshop.ps1                      # uploads: item 3845461548, from mod\DoomDelver\modInfo.json. PUBLIC!
#   .\tools\upload-workshop.ps1 -NoDescription       # leaves the description on Steam as it is
#   .\tools\upload-workshop.ps1 -Visibility public   # and shows it to everyone (or friends, or private); without it, it stays as it is
#
# The pictures on the item's page are left as they are, as long as there is no folder workshop\screenshots. With one, its
# screenshot-*.png and .jpg take the place of those an earlier upload of this script put there.
#
# Nothing is uploaded while workshop\loader-id.txt is empty: the page and the mod's own texts tell players to run the
# installer of Harminoff's Mod Loader, and need its Workshop id ({LOADER_ID}).
#
# -NoPackage uploads the folder as it is. -Check and -Plan look at the upload folder as it is (run tools\package-workshop.ps1 first); an upload makes it afresh,
# from what is committed. Commit first.
#
# Steam must be running and signed in (not for -Plan): Steam itself is who uploads, with the account signed in there. No
# name or password is asked for. Close Delver first: the uploader uses the Steam library in the editor's jar
# (DelvEdit.jar), which can't reach Steam while the game has it open. It needs a JDK of version 22 or newer on the path
# (java and javac). See workshop\UPLOAD.md.
param(
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver",
    [string]$Folder,
    [string]$Title = 'Doom Delver',
    [string]$Notes,
    [string]$Description,
    [string]$Screenshots,
    [ValidateSet('', 'public', 'friends', 'private')][string]$Visibility = '',
    [switch]$Check,
    [switch]$Plan,
    [switch]$NoPackage,
    [switch]$NoDescription
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
if (-not $Folder) { $Folder = Join-Path $root 'dist\DoomDelver' }
if (-not $Notes) { $Notes = Join-Path $root 'workshop\changelog.txt' }
if (-not $Description) { $Description = Join-Path $root 'workshop\description.txt' }
if (-not $Screenshots) { $Screenshots = Join-Path $root 'workshop\screenshots' }
if ($Check -and $Plan) { throw "-Check or -Plan, not both" }

$editor = Join-Path $GameDir 'DelvEdit.jar'
if (-not (Test-Path -LiteralPath $editor)) { throw "$editor not found (pass -GameDir)" }

$loaderId = & (Join-Path $PSScriptRoot 'workshop\loader-id.ps1')
if (-not $loaderId -and -not $Check -and -not $Plan) { throw "workshop\loader-id.txt is empty: put the Workshop id of Harminoff's Mod Loader in it first (the page tells players to run its installer)" }

# A check looks at the folder as it is; an upload makes it afresh.
if (-not $Check -and -not $Plan -and -not $NoPackage) {
    & (Join-Path $PSScriptRoot 'package-workshop.ps1') -OutDir $Folder -GameDir $GameDir
    if ($LASTEXITCODE -ne 0) { throw "The upload folder did not pass its checks" }
}
if (-not (Test-Path -LiteralPath $Folder)) { throw "$Folder is not there yet: run tools\package-workshop.ps1" }
# This item and no other: the folder is refused if it would make a new one, or change another.
$item = 3845461548
$info = Join-Path $Folder 'modInfo.json'
if (-not (Test-Path -LiteralPath $info) -or (Get-Content -LiteralPath $info -Raw) -notmatch "workshopId`"?\s*:\s*`"?$item\b") { throw "$info does not name Doom Delver's Workshop item, $item" }

$work = Join-Path $root 'tools\workshop\build'
$classes = Join-Path $work 'classes'
$run = Join-Path $work 'run'
foreach ($dir in $classes, $run, (Join-Path $work 'tmp')) { New-Item -ItemType Directory -Force $dir | Out-Null }
& javac -Xlint:-options -Xlint:-deprecation -encoding UTF-8 -cp $editor -d $classes (Join-Path $PSScriptRoot 'workshop\WorkshopUpload.java')
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
# Steam's library looks for the game's id in the folder it is started from. Not written for -Plan, which never
# reaches Steam.
$appId = Join-Path $run 'steam_appid.txt'
if ($Plan) { if (Test-Path -LiteralPath $appId) { Remove-Item -LiteralPath $appId } }
else { [IO.File]::WriteAllText($appId, '249630') }

$arguments = @('--folder', $Folder, '--title', $Title, '--notes', $Notes)
if (-not $NoDescription) { $arguments += @('--description', $Description) }
if ($loaderId) { $arguments += @('--loader-id', $loaderId) }
if ($Visibility) { $arguments += @('--visibility', $Visibility) }
if ($Screenshots -and (Test-Path -LiteralPath $Screenshots)) { $arguments += @('--screenshots', $Screenshots) }
if ($Check) { $arguments += '--check' }
if ($Plan) { $arguments += '--plan' }

Push-Location $run
try {
    # Its own temporary folder: Steam's library is unpacked there, and the game or the editor may have theirs open.
    & java --enable-native-access=ALL-UNNAMED "-Djava.io.tmpdir=$(Join-Path $work 'tmp')" -cp "$classes;$editor" WorkshopUpload @arguments
    $code = $LASTEXITCODE
} finally {
    Pop-Location
}

if ($code -ne 0) { throw "The upload did not go through (exit code $code)" }
