#Requires -Version 5.1
<#
.SYNOPSIS
    Verifies all 12 Pharos release APKs, audits offline APK permissions,
    and writes dist/SHA256SUMS.txt.

.DESCRIPTION
    Locates all 12 release APKs across app-{contacts,dialer,calendar,notes,clock,files}
    for both standard and offline flavors (matching *-release.apk or
    *-release-unsigned.apk). Fails if any app/flavor APK is missing, duplicated,
    or if the total count is not 12.

    Finds the latest aapt2.exe in Android SDK build-tools and runs
    'aapt2 dump permissions' on all 6 offline release APKs, asserting zero
    occurrences of:
      - android.permission.INTERNET
      - android.permission.ACCESS_NETWORK_STATE
      - android.permission.USE_EXACT_ALARM
      - android.permission.MANAGE_EXTERNAL_STORAGE

    Prints a summary table (filename, flavor, size in MB, SHA-256) and total
    suite sizes for offline and standard flavors. When all checks pass, writes
    sorted "<lowercase-sha256>  <filename>" lines (UTF-8 without BOM, LF line
    endings) to <OutDir>\SHA256SUMS.txt.

    Pure ASCII source for safe execution under Windows PowerShell 5.1 on
    repositories with non-ASCII paths.

.PARAMETER RepoRoot
    Optional repository root path. Defaults to the parent directory of this
    script's directory.

.PARAMETER OutDir
    Optional output directory for SHA256SUMS.txt. Defaults to <RepoRoot>\dist.
#>

[CmdletBinding()]
param(
    [string]$RepoRoot = '',
    [string]$OutDir = ''
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$Apps = @(
    'app-contacts',
    'app-dialer',
    'app-calendar',
    'app-notes',
    'app-clock',
    'app-files'
)

$Flavors = @(
    'standard',
    'offline'
)

$ExpectedApkCount = $Apps.Count * $Flavors.Count

$ForbiddenOfflinePermissions = @(
    'android.permission.INTERNET',
    'android.permission.ACCESS_NETWORK_STATE',
    'android.permission.USE_EXACT_ALARM',
    'android.permission.MANAGE_EXTERNAL_STORAGE'
)

$ChecksumFileName = 'SHA256SUMS.txt'
$InvariantCulture = [System.Globalization.CultureInfo]::InvariantCulture

function Resolve-FullPath {
    param(
        [Parameter(Mandatory = $true)]
        [string]$PathValue
    )

    if ([System.IO.Path]::IsPathRooted($PathValue)) {
        return [System.IO.Path]::GetFullPath($PathValue)
    }

    $cwd = (Get-Location).ProviderPath
    return [System.IO.Path]::GetFullPath((Join-Path $cwd $PathValue))
}

function ConvertTo-BuildToolsSortKey {
    param(
        [Parameter(Mandatory = $true)]
        [string]$FolderName
    )

    $major = 0
    $minor = 0
    $patch = 0
    $build = 0
    $isRelease = 1

    if ($FolderName -match '^(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:\.(\d+))?(.*)$') {
        $major = [int]$Matches[1]
        if (-not [string]::IsNullOrEmpty($Matches[2])) { $minor = [int]$Matches[2] }
        if (-not [string]::IsNullOrEmpty($Matches[3])) { $patch = [int]$Matches[3] }
        if (-not [string]::IsNullOrEmpty($Matches[4])) { $build = [int]$Matches[4] }
        if (-not [string]::IsNullOrWhiteSpace($Matches[5])) { $isRelease = 0 }
    }

    return [PSCustomObject]@{
        Major     = $major
        Minor     = $minor
        Patch     = $patch
        Build     = $build
        IsRelease = $isRelease
        Name      = $FolderName
    }
}

function Find-LatestAapt2 {
    $sdkBuildToolsRoots = New-Object System.Collections.Generic.List[string]

    if (-not [string]::IsNullOrWhiteSpace($env:LOCALAPPDATA)) {
        $sdkBuildToolsRoots.Add((Join-Path $env:LOCALAPPDATA 'Android\Sdk\build-tools'))
    }
    if (-not [string]::IsNullOrWhiteSpace($env:ANDROID_HOME)) {
        $sdkBuildToolsRoots.Add((Join-Path $env:ANDROID_HOME 'build-tools'))
    }
    if (-not [string]::IsNullOrWhiteSpace($env:ANDROID_SDK_ROOT)) {
        $sdkBuildToolsRoots.Add((Join-Path $env:ANDROID_SDK_ROOT 'build-tools'))
    }

    $seenPaths = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::OrdinalIgnoreCase)
    $candidates = New-Object System.Collections.Generic.List[object]

    foreach ($root in $sdkBuildToolsRoots) {
        if (-not (Test-Path -LiteralPath $root -PathType Container)) {
            continue
        }

        $versionDirs = @(Get-ChildItem -LiteralPath $root -Directory -ErrorAction Stop)
        foreach ($dir in $versionDirs) {
            $exePath = Join-Path $dir.FullName 'aapt2.exe'
            if (-not (Test-Path -LiteralPath $exePath -PathType Leaf)) {
                continue
            }

            $fullExePath = [System.IO.Path]::GetFullPath($exePath)
            if ($seenPaths.Add($fullExePath)) {
                $key = ConvertTo-BuildToolsSortKey -FolderName $dir.Name
                $candidates.Add([PSCustomObject]@{
                    Path      = $fullExePath
                    Version   = $dir.Name
                    Major     = $key.Major
                    Minor     = $key.Minor
                    Patch     = $key.Patch
                    Build     = $key.Build
                    IsRelease = $key.IsRelease
                    Name      = $key.Name
                })
            }
        }
    }

    if ($candidates.Count -eq 0) {
        throw 'Could not locate aapt2.exe under LOCALAPPDATA\Android\Sdk\build-tools, ANDROID_HOME, or ANDROID_SDK_ROOT.'
    }

    $latest = @(
        $candidates | Sort-Object `
            @{ Expression = 'Major'; Descending = $true },
            @{ Expression = 'Minor'; Descending = $true },
            @{ Expression = 'Patch'; Descending = $true },
            @{ Expression = 'Build'; Descending = $true },
            @{ Expression = 'IsRelease'; Descending = $true },
            @{ Expression = 'Name'; Descending = $true }
    )[0]

    return $latest
}

function Get-ReleaseApks {
    param(
        [Parameter(Mandatory = $true)]
        [string]$RootPath
    )

    $found = New-Object System.Collections.Generic.List[object]
    $missing = New-Object System.Collections.Generic.List[string]
    $duplicates = New-Object System.Collections.Generic.List[string]

    foreach ($app in $Apps) {
        foreach ($flavor in $Flavors) {
            $releaseDir = Join-Path $RootPath (Join-Path $app "build\outputs\apk\$flavor\release")
            if (-not (Test-Path -LiteralPath $releaseDir -PathType Container)) {
                $missing.Add("$app ($flavor): directory not found -> $releaseDir")
                continue
            }

            $apks = @(
                Get-ChildItem -LiteralPath $releaseDir -File -ErrorAction Stop |
                    Where-Object { $_.Name -like '*-release.apk' -or $_.Name -like '*-release-unsigned.apk' } |
                    Sort-Object -Property Name
            )

            if ($apks.Count -eq 0) {
                $missing.Add("$app ($flavor): no *-release.apk or *-release-unsigned.apk in $releaseDir")
                continue
            }

            if ($apks.Count -gt 1) {
                $names = ($apks | ForEach-Object { $_.Name }) -join ', '
                $duplicates.Add("$app ($flavor): expected 1 APK but found $($apks.Count) [$names]")
                continue
            }

            $apkFile = $apks[0]
            $hashHex = (Get-FileHash -LiteralPath $apkFile.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
            $sizeMb = ($apkFile.Length / 1MB).ToString('F2', $InvariantCulture)

            $found.Add([PSCustomObject]@{
                App       = $app
                Flavor    = $flavor
                FileName  = $apkFile.Name
                FullPath  = $apkFile.FullName
                SizeBytes = [int64]$apkFile.Length
                SizeMB    = $sizeMb
                SHA256    = $hashHex
            })
        }
    }

    if ($missing.Count -gt 0 -or $duplicates.Count -gt 0 -or $found.Count -ne $ExpectedApkCount) {
        $errorLines = New-Object System.Collections.Generic.List[string]
        $errorLines.Add("Release APK verification failed: found $($found.Count) of $ExpectedApkCount expected APKs.")
        foreach ($entry in $missing) {
            $errorLines.Add("  MISSING: $entry")
        }
        foreach ($entry in $duplicates) {
            $errorLines.Add("  DUPLICATE: $entry")
        }
        throw ($errorLines -join [Environment]::NewLine)
    }

    return $found.ToArray()
}

function Invoke-Aapt2DumpPermissions {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Aapt2Path,
        [Parameter(Mandatory = $true)]
        [string]$ApkPath
    )

    $prevPref = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $rawOutput = @(& $Aapt2Path dump permissions $ApkPath 2>&1)
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPref
    }

    $lines = @($rawOutput | ForEach-Object { [string]$_ })
    if ($exitCode -ne 0) {
        $detail = $lines -join [Environment]::NewLine
        throw "aapt2 dump permissions failed (exit $exitCode) for '$ApkPath': $detail"
    }

    return $lines
}

function Test-OfflineApkPermissions {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Aapt2Path,
        [Parameter(Mandatory = $true)]
        [object[]]$OfflineApks
    )

    $violations = New-Object System.Collections.Generic.List[string]

    Write-Host ''
    Write-Host "Offline APK permission audit (using $Aapt2Path):"

    foreach ($apk in $OfflineApks) {
        $permLines = @(Invoke-Aapt2DumpPermissions -Aapt2Path $Aapt2Path -ApkPath $apk.FullPath)
        $apkHits = New-Object System.Collections.Generic.List[string]

        foreach ($forbidden in $ForbiddenOfflinePermissions) {
            $pattern = '(?<![A-Za-z0-9_.])' + [regex]::Escape($forbidden) + '(?![A-Za-z0-9_.])'
            foreach ($line in $permLines) {
                if ($line -match $pattern) {
                    $apkHits.Add("$forbidden [$($line.Trim())]")
                }
            }
        }

        if ($apkHits.Count -eq 0) {
            Write-Host "  PASS: $($apk.FileName) (0 forbidden permissions)"
        } else {
            Write-Host "  FAIL: $($apk.FileName) ($($apkHits.Count) forbidden permission hit(s))"
            foreach ($hit in $apkHits) {
                Write-Host "        - $hit"
                $violations.Add("$($apk.FileName): $hit")
            }
        }
    }

    return $violations.ToArray()
}

function Write-ChecksumManifest {
    param(
        [Parameter(Mandatory = $true)]
        [string]$OutputDirectory,
        [Parameter(Mandatory = $true)]
        [object[]]$ApkRecords
    )

    if (-not (Test-Path -LiteralPath $OutputDirectory -PathType Container)) {
        New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
    }

    $lines = New-Object System.Collections.Generic.List[string]
    foreach ($record in $ApkRecords) {
        $lines.Add("$($record.SHA256)  $($record.FileName)")
    }

    $sortedLines = $lines.ToArray()
    [System.Array]::Sort($sortedLines, [System.StringComparer]::Ordinal)

    $checksumPath = Join-Path $OutputDirectory $ChecksumFileName
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    $content = ($sortedLines -join "`n") + "`n"
    [System.IO.File]::WriteAllText($checksumPath, $content, $utf8NoBom)

    return $checksumPath
}

function Invoke-Main {
    $resolvedRepoRoot = if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
        Split-Path -Parent $PSScriptRoot
    } else {
        Resolve-FullPath -PathValue $RepoRoot
    }

    if (-not (Test-Path -LiteralPath $resolvedRepoRoot -PathType Container)) {
        throw "Repository root does not exist: $resolvedRepoRoot"
    }

    $resolvedOutDir = if ([string]::IsNullOrWhiteSpace($OutDir)) {
        Join-Path $resolvedRepoRoot 'dist'
    } else {
        Resolve-FullPath -PathValue $OutDir
    }

    $aapt2 = Find-LatestAapt2
    $apkRecords = @(Get-ReleaseApks -RootPath $resolvedRepoRoot)

    $displayRows = @(
        $apkRecords |
            Sort-Object -Property Flavor, FileName |
            Select-Object FileName, Flavor, SizeMB, SHA256
    )

    Write-Host ''
    Write-Host "Found $($apkRecords.Count) release APKs under ${resolvedRepoRoot}:"
    $displayRows | Format-Table -AutoSize | Out-String | Write-Host

    $offlineApks = @($apkRecords | Where-Object { $_.Flavor -eq 'offline' } | Sort-Object -Property FileName)
    $standardApks = @($apkRecords | Where-Object { $_.Flavor -eq 'standard' } | Sort-Object -Property FileName)

    $offlineTotalBytes = [int64]0
    foreach ($apk in $offlineApks) { $offlineTotalBytes += $apk.SizeBytes }
    $standardTotalBytes = [int64]0
    foreach ($apk in $standardApks) { $standardTotalBytes += $apk.SizeBytes }

    $offlineTotalMb = ($offlineTotalBytes / 1MB).ToString('F2', $InvariantCulture)
    $standardTotalMb = ($standardTotalBytes / 1MB).ToString('F2', $InvariantCulture)

    Write-Host 'Total suite sizes:'
    Write-Host "  offline  ($($offlineApks.Count) APKs): $offlineTotalMb MB"
    Write-Host "  standard ($($standardApks.Count) APKs): $standardTotalMb MB"

    $violations = @(Test-OfflineApkPermissions -Aapt2Path $aapt2.Path -OfflineApks $offlineApks)
    if ($violations.Count -gt 0) {
        Write-Host ''
        Write-Host "ERROR: Offline permission audit failed with $($violations.Count) violation(s). $ChecksumFileName was not written."
        exit 1
    }

    $checksumPath = Write-ChecksumManifest -OutputDirectory $resolvedOutDir -ApkRecords $apkRecords
    Write-Host ''
    Write-Host "PASS: All $($apkRecords.Count) release APKs verified and $($offlineApks.Count) offline APKs have 0 forbidden permissions."
    Write-Host "Wrote checksums: $checksumPath"
    exit 0
}

try {
    Invoke-Main
} catch {
    [Console]::Error.WriteLine("ERROR: $($_.Exception.Message)")
    exit 1
}
