# Where a sister repository is, or nothing. Looks beside this repository's main checkout (so it works from a git worktree
# too) for the names given: the GitHub name, or the folder name some of us use.
param([Parameter(Mandatory = $true)][string[]]$Names)
$main = Split-Path $PSScriptRoot
$git = & git -C $main rev-parse --path-format=absolute --git-common-dir
if ($LASTEXITCODE -eq 0 -and $git) { $main = Split-Path $git }
foreach ($name in $Names) {
    $there = Join-Path (Split-Path $main) $name
    if (Test-Path -LiteralPath $there) { return $there }
}
