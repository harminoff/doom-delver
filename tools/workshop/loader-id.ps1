# Gives the Workshop id of Harminoff's Mod Loader, which the page and the mod's own texts send a player to
# ({LOADER_ID} in them), from workshop\loader-id.txt: nothing while that file is empty. The number is kept only there.
$ErrorActionPreference = 'Stop'
$file = Join-Path $PSScriptRoot '..\..\workshop\loader-id.txt'
if (-not (Test-Path -LiteralPath $file)) { throw "workshop\loader-id.txt is missing: it holds the Workshop id of Harminoff's Mod Loader" }
$id = ((Get-Content -LiteralPath $file) -join '').Trim()
if ($id -and $id -notmatch '^\d{6,20}$') { throw "workshop\loader-id.txt should hold a Workshop id and nothing else, not: $id" }
$id
