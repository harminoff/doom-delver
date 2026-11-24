# Makes the folder to upload to the Steam Workshop: a clean copy of mod\DoomDelver as it is committed.
#
#   .\tools\package-workshop.ps1                  # writes dist\DoomDelver and checks it
#   .\tools\package-workshop.ps1 -OutDir D:\up    # somewhere else
#
# Why not upload mod\DoomDelver itself: a working copy can hold things that must not ship (levels converted
# from a commercial game's WAD, a local dungeons.dat). This copy has only what git has.
#
# Upload it from DelvEdit: File > Upload Mod to Workshop, pick this folder, and choose its modPreview.png.
# The first upload writes modInfo.json here with the Workshop id. Copy that file into mod\DoomDelver and
# commit it: later uploads then update the same Workshop item (this script carries it over until you do).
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

    # The Workshop id from an earlier upload, if it hasn't been committed yet.
    $kept = $null
    $old = Join-Path $OutDir 'modInfo.json'
    if (Test-Path -LiteralPath $old) { $kept = Get-Content -LiteralPath $old -Raw }

    if (Test-Path -LiteralPath $OutDir) { Remove-Item -LiteralPath $OutDir -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
    $zip = Join-Path ([IO.Path]::GetTempPath()) ("doomdelver-" + [Guid]::NewGuid().ToString('N') + ".zip")
    git archive --format=zip -o $zip HEAD:mod/DoomDelver
    if ($LASTEXITCODE -ne 0) { throw "git archive failed" }
    Expand-Archive -LiteralPath $zip -DestinationPath $OutDir -Force
    Remove-Item -LiteralPath $zip
    # Shell launchers must have Unix line endings, whatever git's line-ending setting made of them here.
    Get-ChildItem -LiteralPath $OutDir -Recurse -File | Where-Object { $_.Extension -in '.sh', '.command' } | ForEach-Object {
        $text = [IO.File]::ReadAllText($_.FullName) -replace "`r`n", "`n"
        [IO.File]::WriteAllText($_.FullName, $text, (New-Object Text.UTF8Encoding $false))
    }

    $info = Join-Path $OutDir 'modInfo.json'
    if (-not (Test-Path -LiteralPath $info) -and $kept) {
        Set-Content -LiteralPath $info -Value $kept -NoNewline -Encoding ascii
        Write-Host "Kept modInfo.json from the last upload. Copy it to mod\DoomDelver and commit it."
    }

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
        Write-Host "No modInfo.json yet: uploading this creates a NEW Workshop item."
    }
    Write-Host "Next: DelvEdit > File > Upload Mod to Workshop, pick the folder above. See workshop\UPLOAD.md."
} finally {
    Pop-Location
}
