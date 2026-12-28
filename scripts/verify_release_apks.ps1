#Requires -Version 5.1
<#
.SYNOPSIS
    Verifies all 15 Pharos release APKs, audits offline APK permissions and
    library isolation, checks versionCode/versionName and dependenciesInfo,
    optionally verifies APK signatures, and writes dist/SHA256SUMS.txt.

.DESCRIPTION
    Locates all 15 release APKs across
    app-{contacts,dialer,messages,calendar,notes,clock,files} for both standard
    and offline flavors (14 APKs) plus app-suite for standard flavor only
    (1 hub APK), matching *-release.apk or *-release-unsigned.apk.
    Fails if any app/flavor APK is missing, duplicated, or if the total count
    is not 15.

    Finds the latest aapt2.exe in Android SDK build-tools and verifies:
      1. All 15 APKs have expected versionCode (default: 3) and versionName
         (default: 2.1.0) via 'aapt2 dump badging'.
      2. All 7 offline APKs have zero occurrences of forbidden permissions via
         'aapt2 dump permissions':
           - android.permission.INTERNET
           - android.permission.ACCESS_NETWORK_STATE
           - android.permission.USE_EXACT_ALARM
           - android.permission.MANAGE_EXTERNAL_STORAGE (except app-files)
      3. The app-files offline APK contains zero entries or DEX references for
         jsch, smbj, bcprov, org.bouncycastle, com.jcraft.jsch, or
         com.hierynomus.smbj.
      4. All 15 APKs have dependenciesInfo disabled (no APK Signing Block ID
         0x504B4453 and no embedded dependencies.pb metadata entry).
      5. When -VerifySignature or -ExpectedCertSha256 is specified, runs
         'apksigner.bat verify --print-certs' against all 15 APKs and verifies
         the signer certificate SHA-256 digest when supplied.

    Prints a summary table (filename, flavor, version, size in MB, SHA-256) and
    total suite sizes for offline, standard, and hub APKs. When all checks pass,
    writes sorted "<lowercase-sha256>  <filename>" lines (UTF-8 without BOM,
    LF line endings) to <OutDir>\SHA256SUMS.txt.

    Pure ASCII source for safe execution under Windows PowerShell 5.1 on
    repositories with non-ASCII paths.

.PARAMETER RepoRoot
    Optional repository root path. Defaults to the parent directory of this
    script's directory.

.PARAMETER OutDir
    Optional output directory for SHA256SUMS.txt. Defaults to <RepoRoot>\dist.

.PARAMETER ExpectedVersionCode
    Expected Android versionCode for all release APKs (default: 3).

.PARAMETER ExpectedVersionName
    Expected Android versionName for all release APKs (default: '2.1.0').

.PARAMETER VerifySignature
    When set, verifies every release APK signature with apksigner.bat.

.PARAMETER ExpectedCertSha256
    Optional expected signer certificate SHA-256 digest (hex, colons allowed).
    Setting this parameter automatically enables signature verification.
#>

[CmdletBinding()]
param(
    [string]$RepoRoot = '',
    [string]$OutDir = '',
    [int]$ExpectedVersionCode = 3,
    [string]$ExpectedVersionName = '2.1.0',
    [switch]$VerifySignature,
    [string]$ExpectedCertSha256 = ''
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

Add-Type -AssemblyName System.IO.Compression.FileSystem

$Apps = @(
    'app-contacts',
    'app-dialer',
    'app-messages',
    'app-calendar',
    'app-notes',
    'app-clock',
    'app-files'
)

$Flavors = @(
    'standard',
    'offline'
)

$SuiteOnlyApps = @(
    @{
        Module  = 'app-suite'
        Flavors = @('standard')
    }
)

$ExpectedApkCount = $Apps.Count * $Flavors.Count
foreach ($suiteApp in $SuiteOnlyApps) {
    $ExpectedApkCount += $suiteApp.Flavors.Count
}

$ForbiddenOfflinePermissions = @(
    'android.permission.INTERNET',
    'android.permission.ACCESS_NETWORK_STATE',
    'android.permission.USE_EXACT_ALARM',
    'android.permission.MANAGE_EXTERNAL_STORAGE'
)
$FilesForbiddenOfflinePermissions = @(
    'android.permission.INTERNET',
    'android.permission.ACCESS_NETWORK_STATE',
    'android.permission.USE_EXACT_ALARM'
)

$ForbiddenFilesOfflineEntryPattern = '(?i)(?:jsch|smbj|bcprov|org[./]bouncycastle|com[./]jcraft[./]jsch|com[./]hierynomus[./]smbj)'
$ForbiddenFilesOfflineDexPattern = '(?i)(?:com[./]jcraft[./]jsch|com[./]hierynomus[./]smbj|org[./]bouncycastle|bcprov|(?<![A-Za-z0-9_])jsch(?![A-Za-z0-9_])|(?<![A-Za-z0-9_])smbj(?![A-Za-z0-9_]))'

$DependencyInfoBlockId = [uint32]0x504B4453
$ApkSigBlockMagic = [System.Text.Encoding]::ASCII.GetBytes('APK Sig Block 42')
$ZipEocdSignature = [uint32]0x06054B50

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

function Normalize-CertSha256 {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Value
    )

    $cleaned = ($Value -replace '[:\s-]', '').ToLowerInvariant()
    if ($cleaned -notmatch '^[0-9a-f]{64}$') {
        throw "Invalid -ExpectedCertSha256 value '$Value': expected 64 hexadecimal characters."
    }
    return $cleaned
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

function Find-LatestBuildTool {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ToolFileName
    )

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
            $exePath = Join-Path $dir.FullName $ToolFileName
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
        throw "Could not locate $ToolFileName under LOCALAPPDATA\Android\Sdk\build-tools, ANDROID_HOME, or ANDROID_SDK_ROOT."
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

    $targets = New-Object System.Collections.Generic.List[object]
    foreach ($app in $Apps) {
        foreach ($flavor in $Flavors) {
            $targets.Add([PSCustomObject]@{
                App    = $app
                Flavor = $flavor
            })
        }
    }
    foreach ($suiteApp in $SuiteOnlyApps) {
        foreach ($flavor in $suiteApp.Flavors) {
            $targets.Add([PSCustomObject]@{
                App    = $suiteApp.Module
                Flavor = $flavor
            })
        }
    }

    foreach ($target in $targets) {
        $app = $target.App
        $flavor = $target.Flavor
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
            App         = $app
            Flavor      = $flavor
            FileName    = $apkFile.Name
            FullPath    = $apkFile.FullName
            SizeBytes   = [int64]$apkFile.Length
            SizeMB      = $sizeMb
            SHA256      = $hashHex
            PackageName = ''
            VersionCode = ''
            VersionName = ''
        })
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

function Invoke-NativeTool {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ExecutablePath,
        [Parameter(Mandatory = $true)]
        [string[]]$Arguments
    )

    $prevPref = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $rawOutput = @(& $ExecutablePath @Arguments 2>&1)
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPref
    }

    $lines = @($rawOutput | ForEach-Object { [string]$_ })
    return [PSCustomObject]@{
        ExitCode = $exitCode
        Lines    = $lines
        Text     = ($lines -join [Environment]::NewLine)
    }
}

function Invoke-Aapt2DumpBadging {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Aapt2Path,
        [Parameter(Mandatory = $true)]
        [string]$ApkPath
    )

    $res = Invoke-NativeTool -ExecutablePath $Aapt2Path -Arguments @('dump', 'badging', $ApkPath)
    if ($res.ExitCode -ne 0) {
        throw "aapt2 dump badging failed (exit $($res.ExitCode)) for '$ApkPath': $($res.Text)"
    }
    return $res.Lines
}

function Invoke-Aapt2DumpPermissions {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Aapt2Path,
        [Parameter(Mandatory = $true)]
        [string]$ApkPath
    )

    $res = Invoke-NativeTool -ExecutablePath $Aapt2Path -Arguments @('dump', 'permissions', $ApkPath)
    if ($res.ExitCode -ne 0) {
        throw "aapt2 dump permissions failed (exit $($res.ExitCode)) for '$ApkPath': $($res.Text)"
    }
    return $res.Lines
}

function Test-ApkVersions {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Aapt2Path,
        [Parameter(Mandatory = $true)]
        [object[]]$ApkRecords,
        [Parameter(Mandatory = $true)]
        [int]$VersionCodeExpected,
        [Parameter(Mandatory = $true)]
        [string]$VersionNameExpected
    )

    $violations = New-Object System.Collections.Generic.List[string]
    $expectedCodeStr = [string]$VersionCodeExpected

    Write-Host ''
    Write-Host "APK version audit (expected versionCode=$expectedCodeStr, versionName='$VersionNameExpected'):"

    foreach ($apk in ($ApkRecords | Sort-Object -Property Flavor, FileName)) {
        $badgingLines = @(Invoke-Aapt2DumpBadging -Aapt2Path $Aapt2Path -ApkPath $apk.FullPath)
        $pkgLine = $badgingLines | Where-Object { $_ -like 'package:*' } | Select-Object -First 1

        if ([string]::IsNullOrWhiteSpace($pkgLine)) {
            $msg = "$($apk.FileName): missing package header in aapt2 dump badging"
            Write-Host "  FAIL: $msg"
            $violations.Add($msg)
            continue
        }

        $pkgName = ''
        $verCode = ''
        $verName = ''
        if ($pkgLine -match "name='([^']*)'") { $pkgName = $Matches[1] }
        if ($pkgLine -match "versionCode='([^']*)'") { $verCode = $Matches[1] }
        if ($pkgLine -match "versionName='([^']*)'") { $verName = $Matches[1] }

        $apk.PackageName = $pkgName
        $apk.VersionCode = $verCode
        $apk.VersionName = $verName

        if ($verCode -ne $expectedCodeStr -or $verName -ne $VersionNameExpected) {
            $msg = "$($apk.FileName): expected versionCode=$expectedCodeStr versionName='$VersionNameExpected', got versionCode=$verCode versionName='$verName'"
            Write-Host "  FAIL: $msg"
            $violations.Add($msg)
        } else {
            Write-Host "  PASS: $($apk.FileName) ($pkgName v$verName / code $verCode)"
        }
    }

    return $violations.ToArray()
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
        $effectiveForbidden = if ($apk.App -eq 'app-files') {
            $FilesForbiddenOfflinePermissions
        } else {
            $ForbiddenOfflinePermissions
        }

        foreach ($forbidden in $effectiveForbidden) {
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

function Test-FilesOfflineNoNetworkLibs {
    param(
        [Parameter(Mandatory = $true)]
        [object[]]$OfflineApks
    )

    $violations = New-Object System.Collections.Generic.List[string]
    $filesOffline = $OfflineApks | Where-Object { $_.App -eq 'app-files' } | Select-Object -First 1

    Write-Host ''
    Write-Host 'app-files offline library isolation audit (jsch/smbj/bcprov/bouncycastle):'

    if ($null -eq $filesOffline) {
        $msg = 'app-files offline APK not found for library isolation audit'
        Write-Host "  FAIL: $msg"
        $violations.Add($msg)
        return $violations.ToArray()
    }

    $zip = $null
    $entryRegex = [regex]::new($ForbiddenFilesOfflineEntryPattern, [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
    $dexRegex = [regex]::new($ForbiddenFilesOfflineDexPattern, [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
    $dexCount = 0
    $hits = New-Object System.Collections.Generic.List[string]

    try {
        $zip = [System.IO.Compression.ZipFile]::OpenRead($filesOffline.FullPath)
        foreach ($entry in $zip.Entries) {
            if ($entryRegex.IsMatch($entry.FullName)) {
                $hits.Add("zip entry: $($entry.FullName)")
            }

            if ($entry.FullName -match '^classes\d*\.dex$') {
                $dexCount++
                $entryStream = $null
                $memStream = $null
                try {
                    $entryStream = $entry.Open()
                    $memStream = New-Object System.IO.MemoryStream
                    $entryStream.CopyTo($memStream)
                    $dexText = [System.Text.Encoding]::ASCII.GetString($memStream.ToArray())
                    $dexMatches = $dexRegex.Matches($dexText)
                    $seen = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::OrdinalIgnoreCase)
                    foreach ($m in $dexMatches) {
                        if ($seen.Add($m.Value)) {
                            $hits.Add("$($entry.FullName): matched '$($m.Value)'")
                        }
                    }
                } finally {
                    if ($null -ne $memStream) { $memStream.Dispose() }
                    if ($null -ne $entryStream) { $entryStream.Dispose() }
                }
            }
        }
    } finally {
        if ($null -ne $zip) { $zip.Dispose() }
    }

    if ($dexCount -eq 0) {
        $hits.Add('no classes*.dex entries found in APK')
    }

    if ($hits.Count -eq 0) {
        Write-Host "  PASS: $($filesOffline.FileName) (0 forbidden entries/references across $dexCount dex file(s))"
    } else {
        Write-Host "  FAIL: $($filesOffline.FileName) ($($hits.Count) hit(s))"
        foreach ($hit in $hits) {
            Write-Host "        - $hit"
            $violations.Add("$($filesOffline.FileName): $hit")
        }
    }

    return $violations.ToArray()
}

function Test-ByteArrayEqual {
    param(
        [Parameter(Mandatory = $true)]
        [byte[]]$Left,
        [Parameter(Mandatory = $true)]
        [byte[]]$Right
    )

    if ($Left.Length -ne $Right.Length) {
        return $false
    }
    for ($i = 0; $i -lt $Left.Length; $i++) {
        if ($Left[$i] -ne $Right[$i]) {
            return $false
        }
    }
    return $true
}

function Get-ApkSigningBlockIds {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ApkPath
    )

    $result = [PSCustomObject]@{
        HasSigningBlock = $false
        BlockIds        = New-Object System.Collections.Generic.List[uint32]
    }

    $fs = $null
    $br = $null
    try {
        $fs = [System.IO.File]::Open($ApkPath, [System.IO.FileMode]::Open, [System.IO.FileAccess]::Read, [System.IO.FileShare]::Read)
        $fileLen = $fs.Length
        if ($fileLen -lt 22) {
            throw "File too small to be a valid APK/ZIP: $ApkPath"
        }

        $maxSearch = [int][Math]::Min($fileLen, [int64](65535 + 22))
        $tailStart = $fileLen - $maxSearch
        $tailBytes = New-Object byte[] $maxSearch
        [void]$fs.Seek($tailStart, [System.IO.SeekOrigin]::Begin)
        $bytesRead = $fs.Read($tailBytes, 0, $maxSearch)
        if ($bytesRead -lt 22) {
            throw "Failed to read ZIP EOCD region from: $ApkPath"
        }

        $eocdRelOffset = -1
        for ($i = $bytesRead - 22; $i -ge 0; $i--) {
            $sig = [BitConverter]::ToUInt32($tailBytes, $i)
            if ($sig -eq $ZipEocdSignature) {
                $commentLen = [int][BitConverter]::ToUInt16($tailBytes, $i + 20)
                if (($i + 22 + $commentLen) -eq $bytesRead) {
                    $eocdRelOffset = $i
                    break
                }
            }
        }

        if ($eocdRelOffset -lt 0) {
            throw "ZIP End of Central Directory record not found in: $ApkPath"
        }

        $cdOffset = [int64][BitConverter]::ToUInt32($tailBytes, $eocdRelOffset + 16)
        if ($cdOffset -lt 32 -or $cdOffset -gt $fileLen) {
            return $result
        }

        [void]$fs.Seek($cdOffset - 16, [System.IO.SeekOrigin]::Begin)
        $magic = New-Object byte[] 16
        if ($fs.Read($magic, 0, 16) -ne 16) {
            return $result
        }
        if (-not (Test-ByteArrayEqual -Left $magic -Right $ApkSigBlockMagic)) {
            return $result
        }

        $br = New-Object System.IO.BinaryReader($fs)
        [void]$fs.Seek($cdOffset - 24, [System.IO.SeekOrigin]::Begin)
        $sizeOfBlockEnd = $br.ReadUInt64()
        if ($sizeOfBlockEnd -lt 24 -or $sizeOfBlockEnd -gt [uint64]($cdOffset - 8)) {
            throw "Malformed APK Signing Block size ($sizeOfBlockEnd) in: $ApkPath"
        }

        $blockStart = $cdOffset - [int64]$sizeOfBlockEnd - 8
        if ($blockStart -lt 0) {
            throw "Malformed APK Signing Block start offset in: $ApkPath"
        }

        [void]$fs.Seek($blockStart, [System.IO.SeekOrigin]::Begin)
        $sizeOfBlockStart = $br.ReadUInt64()
        if ($sizeOfBlockStart -ne $sizeOfBlockEnd) {
            throw "APK Signing Block size mismatch in: $ApkPath"
        }

        $result.HasSigningBlock = $true
        $pairsEnd = $cdOffset - 24
        while ($fs.Position -lt $pairsEnd) {
            if (($pairsEnd - $fs.Position) -lt 12) {
                throw "Truncated APK Signing Block pair header in: $ApkPath"
            }
            $pairLen = $br.ReadUInt64()
            if ($pairLen -lt 4 -or ([int64]$pairLen -gt ($pairsEnd - $fs.Position))) {
                throw "Malformed APK Signing Block pair length ($pairLen) in: $ApkPath"
            }
            $blockId = $br.ReadUInt32()
            $result.BlockIds.Add($blockId)
            $remainingValueBytes = [int64]$pairLen - 4
            if ($remainingValueBytes -gt 0) {
                [void]$fs.Seek($remainingValueBytes, [System.IO.SeekOrigin]::Current)
            }
        }
    } finally {
        if ($null -ne $br) { $br.Dispose() }
        if ($null -ne $fs) { $fs.Dispose() }
    }

    return $result
}

function Test-DependenciesInfoDisabled {
    param(
        [Parameter(Mandatory = $true)]
        [object[]]$ApkRecords
    )

    $violations = New-Object System.Collections.Generic.List[string]

    Write-Host ''
    Write-Host 'APK dependenciesInfo audit (block ID 0x504B4453 and dependencies.pb):'

    foreach ($apk in ($ApkRecords | Sort-Object -Property Flavor, FileName)) {
        $sigInfo = Get-ApkSigningBlockIds -ApkPath $apk.FullPath
        $apkIssues = New-Object System.Collections.Generic.List[string]

        if ($sigInfo.BlockIds.Contains($DependencyInfoBlockId)) {
            $apkIssues.Add('APK Signing Block contains dependenciesInfo block 0x504B4453')
        }

        $zip = $null
        try {
            $zip = [System.IO.Compression.ZipFile]::OpenRead($apk.FullPath)
            foreach ($entry in $zip.Entries) {
                if ($entry.FullName -match '(?i)(?:^|/)dependencies\.pb$' -or
                    $entry.FullName -match '(?i)BUNDLE-METADATA/com\.android\.tools\.build\.libraries/') {
                    $apkIssues.Add("zip contains dependency metadata entry: $($entry.FullName)")
                }
            }
        } finally {
            if ($null -ne $zip) { $zip.Dispose() }
        }

        if ($apkIssues.Count -eq 0) {
            $note = if ($sigInfo.HasSigningBlock) { 'signing block checked, absent' } else { 'no signing block, absent' }
            Write-Host "  PASS: $($apk.FileName) ($note)"
        } else {
            Write-Host "  FAIL: $($apk.FileName) ($($apkIssues.Count) issue(s))"
            foreach ($issue in $apkIssues) {
                Write-Host "        - $issue"
                $violations.Add("$($apk.FileName): $issue")
            }
        }
    }

    return $violations.ToArray()
}

function Test-ApkSignatures {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ApksignerPath,
        [Parameter(Mandatory = $true)]
        [object[]]$ApkRecords,
        [string]$ExpectedDigestHex = ''
    )

    $violations = New-Object System.Collections.Generic.List[string]

    Write-Host ''
    Write-Host "APK signature verification (using $ApksignerPath):"

    foreach ($apk in ($ApkRecords | Sort-Object -Property Flavor, FileName)) {
        $res = Invoke-NativeTool -ExecutablePath $ApksignerPath -Arguments @('verify', '--print-certs', $apk.FullPath)
        if ($res.ExitCode -ne 0) {
            $detail = ($res.Lines | Select-Object -First 3) -join ' | '
            $msg = "$($apk.FileName): apksigner verify failed (exit $($res.ExitCode)): $detail"
            Write-Host "  FAIL: $msg"
            $violations.Add($msg)
            continue
        }

        $digests = New-Object System.Collections.Generic.List[string]
        foreach ($line in $res.Lines) {
            if ($line -match 'certificate SHA-256 digest:\s*([0-9a-fA-F:]+)') {
                $digests.Add(($Matches[1] -replace ':', '').ToLowerInvariant())
            }
        }

        if ($digests.Count -eq 0) {
            $msg = "$($apk.FileName): apksigner succeeded but no certificate SHA-256 digest was found"
            Write-Host "  FAIL: $msg"
            $violations.Add($msg)
            continue
        }

        if (-not [string]::IsNullOrEmpty($ExpectedDigestHex)) {
            if (-not $digests.Contains($ExpectedDigestHex)) {
                $actual = $digests -join ', '
                $msg = "$($apk.FileName): signer cert SHA-256 mismatch (expected $ExpectedDigestHex, got $actual)"
                Write-Host "  FAIL: $msg"
                $violations.Add($msg)
                continue
            }
        }

        Write-Host "  PASS: $($apk.FileName) (cert SHA-256: $($digests[0]))"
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

    $shouldVerifySig = [bool]$VerifySignature -or (-not [string]::IsNullOrWhiteSpace($ExpectedCertSha256))
    $normalizedExpectedCert = ''
    if (-not [string]::IsNullOrWhiteSpace($ExpectedCertSha256)) {
        $normalizedExpectedCert = Normalize-CertSha256 -Value $ExpectedCertSha256
    }

    $aapt2 = Find-LatestBuildTool -ToolFileName 'aapt2.exe'
    $apksigner = $null
    if ($shouldVerifySig) {
        $apksigner = Find-LatestBuildTool -ToolFileName 'apksigner.bat'
    }

    $apkRecords = @(Get-ReleaseApks -RootPath $resolvedRepoRoot)
    $versionViolations = @(Test-ApkVersions -Aapt2Path $aapt2.Path -ApkRecords $apkRecords -VersionCodeExpected $ExpectedVersionCode -VersionNameExpected $ExpectedVersionName)

    $displayRows = @(
        $apkRecords |
            Sort-Object -Property Flavor, FileName |
            Select-Object FileName, Flavor, VersionName, VersionCode, SizeMB, SHA256
    )

    Write-Host ''
    Write-Host "Found $($apkRecords.Count) release APKs under ${resolvedRepoRoot}:"
    $displayRows | Format-Table -AutoSize | Out-String | Write-Host

    $hubModules = @($SuiteOnlyApps | ForEach-Object { $_.Module })
    $offlineApks = @($apkRecords | Where-Object { $_.Flavor -eq 'offline' } | Sort-Object -Property FileName)
    $standardApks = @($apkRecords | Where-Object { $_.Flavor -eq 'standard' -and ($hubModules -notcontains $_.App) } | Sort-Object -Property FileName)
    $hubApks = @($apkRecords | Where-Object { $hubModules -contains $_.App } | Sort-Object -Property FileName)

    $offlineTotalBytes = [int64]0
    foreach ($apk in $offlineApks) { $offlineTotalBytes += $apk.SizeBytes }
    $standardTotalBytes = [int64]0
    foreach ($apk in $standardApks) { $standardTotalBytes += $apk.SizeBytes }
    $hubTotalBytes = [int64]0
    foreach ($apk in $hubApks) { $hubTotalBytes += $apk.SizeBytes }

    $offlineTotalMb = ($offlineTotalBytes / 1MB).ToString('F2', $InvariantCulture)
    $standardTotalMb = ($standardTotalBytes / 1MB).ToString('F2', $InvariantCulture)
    $hubTotalMb = ($hubTotalBytes / 1MB).ToString('F2', $InvariantCulture)

    $hubLabel = if ($hubApks.Count -eq 1) { "1 APK: $($hubApks[0].FileName)" } else { "$($hubApks.Count) APKs" }
    Write-Host 'Total suite sizes:'
    Write-Host "  offline  ($($offlineApks.Count) APKs): $offlineTotalMb MB"
    Write-Host "  standard ($($standardApks.Count) APKs): $standardTotalMb MB"
    Write-Host "  hub      ($hubLabel): $hubTotalMb MB"

    $permViolations = @(Test-OfflineApkPermissions -Aapt2Path $aapt2.Path -OfflineApks $offlineApks)
    $libViolations = @(Test-FilesOfflineNoNetworkLibs -OfflineApks $offlineApks)
    $depInfoViolations = @(Test-DependenciesInfoDisabled -ApkRecords $apkRecords)

    $sigViolations = @()
    if ($shouldVerifySig) {
        $sigViolations = @(Test-ApkSignatures -ApksignerPath $apksigner.Path -ApkRecords $apkRecords -ExpectedDigestHex $normalizedExpectedCert)
    }

    $totalViolations = (
        $versionViolations.Count +
        $permViolations.Count +
        $libViolations.Count +
        $depInfoViolations.Count +
        $sigViolations.Count
    )

    if ($totalViolations -gt 0) {
        Write-Host ''
        Write-Host "ERROR: Release APK verification failed with $totalViolations violation(s) (version=$($versionViolations.Count), perms=$($permViolations.Count), filesLibs=$($libViolations.Count), depInfo=$($depInfoViolations.Count), sig=$($sigViolations.Count)). $ChecksumFileName was not written."
        exit 1
    }

    $checksumPath = Write-ChecksumManifest -OutputDirectory $resolvedOutDir -ApkRecords $apkRecords
    Write-Host ''
    $sigNote = if ($shouldVerifySig) { ', signatures verified' } else { '' }
    Write-Host "PASS: All $($apkRecords.Count) release APKs verified (v$ExpectedVersionName/$ExpectedVersionCode, $($offlineApks.Count) offline APKs clean, app-files offline isolated, dependenciesInfo absent$sigNote)."
    Write-Host "Wrote checksums: $checksumPath"
    exit 0
}

try {
    Invoke-Main
} catch {
    [Console]::Error.WriteLine("ERROR: $($_.Exception.Message)")
    exit 1
}
