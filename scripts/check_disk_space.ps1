#Requires -Version 5.1
<#
.SYNOPSIS
    Enforces minimum free disk space on C: for Pharos Suite builds.

.DESCRIPTION
    Checks free space on drive C:. If free space is below -PruneBelowGB (default 6.0 GB),
    removes temporary staging folders in %TEMP%\pharos-stage-* and build/intermediates +
    build/tmp inside completed app-* modules (preserving build/outputs/apk/*/release/*.apk).
    Fails with exit code 1 if free space remains below -MinFreeGB (default 5.0 GB).
#>
[CmdletBinding()]
param(
    [double]$MinFreeGB = 5.0,
    [double]$PruneBelowGB = 6.0,
    [switch]$ForcePrune
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$RepoRoot = Split-Path -Parent $PSScriptRoot

function Get-CFreeGB {
    $drive = Get-PSDrive -Name C -ErrorAction Stop
    return [math]::Round($drive.Free / 1GB, 2)
}

$freeBefore = Get-CFreeGB
Write-Host ("Disk check (before): C: free = {0:N2} GB (min={1:N2} GB, pruneBelow={2:N2} GB)" -f $freeBefore, $MinFreeGB, $PruneBelowGB)

if ($ForcePrune -or $freeBefore -lt $PruneBelowGB) {
    Write-Host "Pruning temporary staging folders and app-*/build/{intermediates,tmp}..."
    $stageDirs = Get-ChildItem -Path $env:TEMP -Directory -Filter "pharos-stage-*" -ErrorAction SilentlyContinue
    foreach ($dir in $stageDirs) {
        try {
            Remove-Item -LiteralPath $dir.FullName -Recurse -Force -ErrorAction Stop
            Write-Host ("  removed temp: {0}" -f $dir.FullName)
        } catch {
            Write-Warning ("  could not remove {0}: {1}" -f $dir.FullName, $_.Exception.Message)
        }
    }

    $appDirs = Get-ChildItem -Path $RepoRoot -Directory -Filter "app-*" -ErrorAction SilentlyContinue
    foreach ($appDir in $appDirs) {
        foreach ($sub in @("build\intermediates", "build\tmp", "build\generated\ksp")) {
            $target = Join-Path $appDir.FullName $sub
            if (Test-Path -LiteralPath $target) {
                try {
                    Remove-Item -LiteralPath $target -Recurse -Force -ErrorAction Stop
                    Write-Host ("  pruned: {0}" -f $target)
                } catch {
                    Write-Warning ("  could not prune {0}: {1}" -f $target, $_.Exception.Message)
                }
            }
        }
    }
}

$freeAfter = Get-CFreeGB
Write-Host ("Disk check (after):  C: free = {0:N2} GB" -f $freeAfter)

if ($freeAfter -lt $MinFreeGB) {
    Write-Error ("CRITICAL: C: free space ({0:N2} GB) is below required minimum ({1:N2} GB)." -f $freeAfter, $MinFreeGB)
    exit 1
}

exit 0
