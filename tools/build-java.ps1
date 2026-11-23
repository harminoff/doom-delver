# Compiles code-mod sources in java-src\ into mod\DoomDelver\java\ as Java 8 bytecode.
# Delver ships its own Java 8 JRE with no compiler, so mods must ship precompiled .class files.
# NOTE: only DelvEdit.exe loads mod classes. The game (delver.exe) never does, so this is for editor playtests only.
param(
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver",
    [string]$ModName = "DoomDelver"
)
$ErrorActionPreference = 'Stop'

$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$src = Join-Path $root 'java-src'
$out = Join-Path $root "mod\$ModName\java"

$files = @(Get-ChildItem $src -Recurse -Filter *.java -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })
if ($files.Count -eq 0) {
    "No .java files under $src - nothing to build."
    return
}

if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory -Force $out | Out-Null

& javac -Xlint:-options --release 8 -encoding UTF-8 -cp (Join-Path $GameDir 'delver.jar') -d $out @files
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }

"Compiled $($files.Count) file(s) into $out"
