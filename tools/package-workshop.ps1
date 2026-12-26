# Makes the folder to upload to the Steam Workshop: a clean copy of mod\DoomDelver as it is committed.
#
#   .\tools\package-workshop.ps1                  # writes dist\DoomDelver and checks it
#   .\tools\package-workshop.ps1 -OutDir D:\up    # somewhere else
#
# Why not upload mod\DoomDelver itself: a working copy can hold things that must not ship (levels converted
# from a commercial game's WAD, a local dungeons.dat). This copy has only what git has.
#
# {LOADER_ID} in the mod's own texts is filled in with the Workshop id of Harminoff's Mod Loader, from
# workshop\loader-id.txt: while that is empty the folder is made, for trying, but won't be uploaded.
#
# tools\upload-workshop.ps1 makes this folder itself and uploads it. modInfo.json in it names the Workshop item it updates.
param(
    [string]$OutDir,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver"
)
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
if (-not $OutDir) { $OutDir = Join-Path $repo 'dist\DoomDelver' }

Push-Location $repo
try {
    $dirty = git status --porcelain -- mod/DoomDelver
    if ($dirty) {
        Write-Host "Note: mod\DoomDelver has changes that are not committed. They are NOT in the upload folder:"
        $dirty | ForEach-Object { Write-Host "   $_" }
    }

    if (Test-Path -LiteralPath $OutDir) { Remove-Item -LiteralPath $OutDir -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
    $zip = Join-Path ([IO.Path]::GetTempPath()) ("doomdelver-" + [Guid]::NewGuid().ToString('N') + ".zip")
    git archive --format=zip -o $zip HEAD:mod/DoomDelver
    if ($LASTEXITCODE -ne 0) { throw "git archive failed" }
    Expand-Archive -LiteralPath $zip -DestinationPath $OutDir -Force
    Remove-Item -LiteralPath $zip
    $loaderId = & (Join-Path $PSScriptRoot 'workshop\loader-id.ps1')
    if (-not $loaderId) { Write-Warning "workshop\loader-id.txt is empty: {LOADER_ID} stays in the texts, and this folder can't be uploaded" }
    Get-ChildItem -LiteralPath $OutDir -Recurse -File | Where-Object { $_.Extension -in '.txt', '.md', '.bat' } | ForEach-Object {
        $text = [IO.File]::ReadAllText($_.FullName)
        if ($loaderId -and $text.Contains('{LOADER_ID}')) {
            [IO.File]::WriteAllText($_.FullName, $text.Replace('{LOADER_ID}', $loaderId), (New-Object Text.UTF8Encoding $false))
        }
    }
    $info = Join-Path $OutDir 'modInfo.json'

    $files = Get-ChildItem -LiteralPath $OutDir -Recurse -File
    $size = ($files | Measure-Object Length -Sum).Sum
    Write-Host ("Upload folder: {0} ({1} files, {2:N1} MB)" -f $OutDir, $files.Count, ($size / 1MB))
    $bad = $files | Where-Object { $_.Name -match '^doom1-' -or $_.Name -match '(?i)\.wad$' }
    if ($bad) { throw "These must not ship: $($bad.Name -join ', ')" }

    & (Join-Path $PSScriptRoot 'wad2delver.ps1') -Check -ModDir $OutDir -GameDir $GameDir | Select-Object -Last 3
    if ($LASTEXITCODE -ne 0) { throw "The upload folder failed the mod check; run tools\wad2delver.ps1 -Check -ModDir `"$OutDir`" to see why." }

    if (Test-Path -LiteralPath $info) {
        Write-Host "This updates the existing Workshop item: $(Get-Content -LiteralPath $info -Raw)"
    } else {
        throw "modInfo.json is missing from mod\DoomDelver: it names the Workshop item to update"
    }
    Write-Host "Next: tools\upload-workshop.ps1 (-Plan or -Check first). See workshop\UPLOAD.md."
} finally {
    Pop-Location
}
