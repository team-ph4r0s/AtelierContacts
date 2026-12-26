#Requires -Version 5.1
<#
.SYNOPSIS
    Repeatable USB ADB smoke and stress test for all 7 Pharos suite apps.

.DESCRIPTION
    Verifies a connected Android device, clears logcat, then for each of the
    7 Pharos apps (contacts, dialer, messages, calendar, notes, clock, files):
      1. Force-stops and cold-starts team.pharos.<app>/.MainActivity (am start -W)
         and records TotalTime.
      2. Fires valid unified (pharos://<app>/...) and app-scheme
         (pharos-<app>://...) ACTION_VIEW intents matching PharosDeepLink.kt.
      3. Captures optional screenshots for dialer and notes when -ShotDir is set.
      4. Fires a negative malformed deep-link intent asserting no crash.
      5. Rapidly taps all 4 bottom navigation tabs with a brief settle delay.
      6. Force-stops cleanly.

    After the loop, dumps logcat and inspects multi-line blocks for:
      - FATAL EXCEPTION mentioning team.pharos.
      - ANR in team.pharos.
      - StrictMode policy violation mentioning team.pharos.

    Pure ASCII source for safe execution under Windows PowerShell 5.1.

.PARAMETER Serial
    ADB device serial (default: a2c3282b).

.PARAMETER ShotDir
    Optional directory to store screenshots and captured logcat dump.

.PARAMETER AdbPath
    Optional explicit path to adb.exe. Auto-detects
    %LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe or adb in PATH.

.PARAMETER StrictModeFatal
    When set, exit non-zero if any StrictMode violation for team.pharos. is found.

.PARAMETER TabDelayMs
    Settle delay in milliseconds between bottom navigation tab taps (default: 350).
#>

[CmdletBinding()]
param(
    [string]$Serial = 'a2c3282b',
    [string]$ShotDir = '',
    [string]$AdbPath = '',
    [switch]$StrictModeFatal,
    [ValidateRange(50, 5000)]
    [int]$TabDelayMs = 350
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$PackagePrefix = 'team.pharos.'
$MainActivitySuffix = '/.MainActivity'
$RemoteShotPath = '/data/local/tmp/pharos_smoke_shot.png'
$DeepLinkSettleMs = 600
$ScreenshotSettleMs = 900
$NegativeSettleMs = 450
$BlockLookaheadLines = 15

$BottomNavTabs = @(
    @{ Name = 'tab1'; X = 135; Y = 2115 },
    @{ Name = 'tab2'; X = 405; Y = 2115 },
    @{ Name = 'tab3'; X = 675; Y = 2115 },
    @{ Name = 'tab4'; X = 945; Y = 2115 }
)

# Deep-link routes match core/interop/src/main/java/team/pharos/interop/PharosDeepLink.kt
# and PharosSuiteApps.kt (unified scheme: pharos://<id>/<path>, app scheme: pharos-<id>://<path>).
$AppSpecs = @(
    @{
        App = 'contacts'
        UnifiedUri = 'pharos://contacts/open?id=smoke-test'
        AppUri = 'pharos-contacts://new?phone=%2B79001234567&name=Smoke'
        NegativeUri = 'pharos://contacts/invalid?x=%00'
        ScreenshotName = ''
    },
    @{
        App = 'dialer'
        UnifiedUri = 'pharos://dialer/dial?phone=%2B79001234567'
        AppUri = 'pharos-dialer://recordings?phone=%2B79001234567'
        NegativeUri = 'pharos://dialer/dial'
        ScreenshotName = 'dialer_deeplink.png'
    },
    @{
        App = 'messages'
        UnifiedUri = 'pharos://messages/thread?target=%2B79001234567'
        AppUri = 'pharos-messages://compose?phone=%2B79001234567&body=Smoke'
        NegativeUri = 'pharos://messages/invalid?x=%00'
        ScreenshotName = ''
    },
    @{
        App = 'calendar'
        UnifiedUri = 'pharos://calendar/date?day=20448'
        AppUri = 'pharos-calendar://new?title=Smoke&day=20448'
        NegativeUri = 'pharos://calendar/date?day=not-a-number'
        ScreenshotName = ''
    },
    @{
        App = 'notes'
        UnifiedUri = 'pharos://notes/new?title=SmokeNote&body=DeepLinkCheck'
        AppUri = 'pharos-notes://open?title=SmokeNote'
        NegativeUri = 'pharos://notes/invalid?x=%00'
        ScreenshotName = 'notes_deeplink.png'
    },
    @{
        App = 'clock'
        UnifiedUri = 'pharos://clock/tab?name=timers'
        AppUri = 'pharos-clock://tab?name=stopwatch'
        NegativeUri = 'pharos://clock/invalid?x=%00'
        ScreenshotName = ''
    },
    @{
        App = 'files'
        UnifiedUri = 'pharos://files/browse?path=Documents'
        AppUri = 'pharos-files://browse'
        NegativeUri = 'pharos://files/browse?path=..%2F..%2Fetc%2Fpasswd'
        ScreenshotName = ''
    }
)

function Resolve-AdbExecutable {
    param([string]$ExplicitPath)

    if (-not [string]::IsNullOrWhiteSpace($ExplicitPath)) {
        if (-not (Test-Path -LiteralPath $ExplicitPath -PathType Leaf)) {
            throw "Provided -AdbPath does not exist: $ExplicitPath"
        }
        return (Resolve-Path -LiteralPath $ExplicitPath).Path
    }

    if (-not [string]::IsNullOrWhiteSpace($env:LOCALAPPDATA)) {
        $sdkAdb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
        if (Test-Path -LiteralPath $sdkAdb -PathType Leaf) {
            return $sdkAdb
        }
    }

    $cmd = Get-Command -Name 'adb' -CommandType Application -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($null -ne $cmd -and -not [string]::IsNullOrWhiteSpace($cmd.Source)) {
        return $cmd.Source
    }

    throw 'Could not locate adb. Pass -AdbPath or install Android SDK platform-tools.'
}

function Invoke-Adb {
    param(
        [string]$Executable,
        [string[]]$Arguments
    )

    $prevPref = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $rawOutput = & $Executable @Arguments 2>&1
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPref
    }

    $lines = @()
    foreach ($item in $rawOutput) {
        $lines += [string]$item
    }

    return [PSCustomObject]@{
        ExitCode = $exitCode
        Lines = $lines
        Text = ($lines -join "`n")
    }
}

function Assert-DeviceReady {
    param(
        [string]$Executable,
        [string]$DeviceSerial
    )

    $res = Invoke-Adb -Executable $Executable -Arguments @('devices')
    if ($res.ExitCode -ne 0) {
        throw "adb devices failed (exit $($res.ExitCode)): $($res.Text)"
    }

    $foundState = ''
    foreach ($line in $res.Lines) {
        $trimmed = $line.Trim()
        if ($trimmed -match "^$([regex]::Escape($DeviceSerial))\s+(\S+)") {
            $foundState = $Matches[1]
            break
        }
    }

    if ([string]::IsNullOrEmpty($foundState)) {
        throw "Device '$DeviceSerial' not found in 'adb devices' output.`n$($res.Text)"
    }
    if ($foundState -ne 'device') {
        throw "Device '$DeviceSerial' is in state '$foundState' (expected 'device')."
    }
}

function Assert-SafeUri {
    param([string]$Uri)

    if ($Uri.Contains("'") -or $Uri.Contains("`n") -or $Uri.Contains("`r")) {
        throw "Unsafe character in deep-link URI: $Uri"
    }
}

function Start-ViewIntent {
    param(
        [string]$Executable,
        [string]$DeviceSerial,
        [string]$Component,
        [string]$Uri
    )

    Assert-SafeUri -Uri $Uri
    $remoteCmd = "am start -W -a android.intent.action.VIEW -d '$Uri' -n $Component"
    $res = Invoke-Adb -Executable $Executable -Arguments @('-s', $DeviceSerial, 'shell', $remoteCmd)
    $hasError = ($res.ExitCode -ne 0) -or ($res.Text -match '(?m)^(Error:|Exception)')
    return [PSCustomObject]@{
        Ok = (-not $hasError)
        Text = $res.Text
        ExitCode = $res.ExitCode
    }
}

function Get-TotalTimeMs {
    param([string]$AmStartOutput)

    if ($AmStartOutput -match 'TotalTime:\s*(\d+)') {
        return [int]$Matches[1]
    }
    return -1
}

function Save-DeviceScreenshot {
    param(
        [string]$Executable,
        [string]$DeviceSerial,
        [string]$DestinationDir,
        [string]$FileName
    )

    $localPath = Join-Path $DestinationDir $FileName
    $cap = Invoke-Adb -Executable $Executable -Arguments @(
        '-s', $DeviceSerial, 'shell', 'screencap', '-p', $RemoteShotPath
    )
    if ($cap.ExitCode -ne 0) {
        Write-Warning "screencap failed for ${FileName}: $($cap.Text)"
        return ''
    }

    $pull = Invoke-Adb -Executable $Executable -Arguments @(
        '-s', $DeviceSerial, 'pull', $RemoteShotPath, $localPath
    )
    $null = Invoke-Adb -Executable $Executable -Arguments @(
        '-s', $DeviceSerial, 'shell', 'rm', '-f', $RemoteShotPath
    )
    if ($pull.ExitCode -ne 0 -or -not (Test-Path -LiteralPath $localPath)) {
        Write-Warning "adb pull failed for ${FileName}: $($pull.Text)"
        return ''
    }

    return $localPath
}

function Test-ProcessAlive {
    param(
        [string]$Executable,
        [string]$DeviceSerial,
        [string]$PackageName
    )

    $res = Invoke-Adb -Executable $Executable -Arguments @(
        '-s', $DeviceSerial, 'shell', 'pidof', $PackageName
    )
    return ($res.ExitCode -eq 0 -and $res.Text.Trim() -match '^\d+')
}

function Find-LogcatBlocks {
    param(
        [string[]]$Lines,
        [string]$HeaderPattern,
        [string]$TargetPattern,
        [int]$Lookahead
    )

    $matchesFound = @()
    $lineCount = $Lines.Count
    for ($i = 0; $i -lt $lineCount; $i++) {
        if ($Lines[$i] -match $HeaderPattern) {
            $endIdx = [Math]::Min($lineCount - 1, $i + $Lookahead)
            $block = $Lines[$i..$endIdx] -join "`n"
            if ($block -match $TargetPattern) {
                $previewEnd = [Math]::Min($lineCount - 1, $i + 5)
                $matchesFound += ($Lines[$i..$previewEnd] -join "`n")
                $i = $endIdx
            }
        }
    }
    return $matchesFound
}

function Invoke-AppSmoke {
    param(
        [string]$Executable,
        [string]$DeviceSerial,
        [hashtable]$Spec,
        [string]$ResolvedShotDir
    )

    $app = $Spec.App
    $pkg = "$PackagePrefix$app"
    $component = "$pkg$MainActivitySuffix"

    Write-Host "`n=== Testing $pkg ===" -ForegroundColor Cyan

    $null = Invoke-Adb -Executable $Executable -Arguments @(
        '-s', $DeviceSerial, 'shell', 'am', 'force-stop', $pkg
    )

    $launch = Invoke-Adb -Executable $Executable -Arguments @(
        '-s', $DeviceSerial, 'shell', 'am', 'start', '-W', '-n', $component
    )
    $totalTime = Get-TotalTimeMs -AmStartOutput $launch.Text
    $launchOk = ($launch.ExitCode -eq 0) -and ($launch.Text -notmatch '(?m)^(Error:|Exception)') -and ($totalTime -ge 0)
    Write-Host "  Cold start: ok=$launchOk TotalTime=${totalTime}ms"
    if (-not $launchOk) {
        Write-Warning "  Launch output: $($launch.Text)"
    }
    Start-Sleep -Milliseconds $DeepLinkSettleMs

    $unified = Start-ViewIntent -Executable $Executable -DeviceSerial $DeviceSerial -Component $component -Uri $Spec.UnifiedUri
    Write-Host "  Unified URI ($($Spec.UnifiedUri)): ok=$($unified.Ok)"
    if (-not $unified.Ok) {
        Write-Warning "  Unified output: $($unified.Text)"
    }

    $shotSaved = ''
    if (-not [string]::IsNullOrWhiteSpace($ResolvedShotDir) -and -not [string]::IsNullOrWhiteSpace($Spec.ScreenshotName)) {
        Start-Sleep -Milliseconds $ScreenshotSettleMs
        $shotSaved = Save-DeviceScreenshot -Executable $Executable -DeviceSerial $DeviceSerial -DestinationDir $ResolvedShotDir -FileName $Spec.ScreenshotName
        if (-not [string]::IsNullOrWhiteSpace($shotSaved)) {
            Write-Host "  Screenshot: $shotSaved"
        }
    } else {
        Start-Sleep -Milliseconds $DeepLinkSettleMs
    }

    $appLink = Start-ViewIntent -Executable $Executable -DeviceSerial $DeviceSerial -Component $component -Uri $Spec.AppUri
    Write-Host "  App-scheme URI ($($Spec.AppUri)): ok=$($appLink.Ok)"
    if (-not $appLink.Ok) {
        Write-Warning "  App-scheme output: $($appLink.Text)"
    }
    Start-Sleep -Milliseconds $DeepLinkSettleMs

    $neg = Start-ViewIntent -Executable $Executable -DeviceSerial $DeviceSerial -Component $component -Uri $Spec.NegativeUri
    Start-Sleep -Milliseconds $NegativeSettleMs
    $aliveAfterNeg = Test-ProcessAlive -Executable $Executable -DeviceSerial $DeviceSerial -PackageName $pkg
    Write-Host "  Negative URI ($($Spec.NegativeUri)): intentOk=$($neg.Ok) processAlive=$aliveAfterNeg"
    if (-not $neg.Ok) {
        Write-Warning "  Negative output: $($neg.Text)"
    }

    $tapsOk = $true
    foreach ($tab in $BottomNavTabs) {
        $tap = Invoke-Adb -Executable $Executable -Arguments @(
            '-s', $DeviceSerial, 'shell', 'input', 'tap', [string]$tab.X, [string]$tab.Y
        )
        if ($tap.ExitCode -ne 0) {
            $tapsOk = $false
            Write-Warning "  Tap $($tab.Name) failed: $($tap.Text)"
        }
        Start-Sleep -Milliseconds $TabDelayMs
    }
    $aliveAfterTabs = Test-ProcessAlive -Executable $Executable -DeviceSerial $DeviceSerial -PackageName $pkg
    Write-Host "  Bottom nav tabs (4 taps): ok=$tapsOk processAlive=$aliveAfterTabs"

    $null = Invoke-Adb -Executable $Executable -Arguments @(
        '-s', $DeviceSerial, 'shell', 'am', 'force-stop', $pkg
    )

    return [PSCustomObject]@{
        App = $app
        Package = $pkg
        LaunchOk = $launchOk
        TotalTimeMs = $totalTime
        UnifiedOk = $unified.Ok
        AppSchemeOk = $appLink.Ok
        NegativeOk = ($neg.Ok -and $aliveAfterNeg)
        TabsOk = ($tapsOk -and $aliveAfterTabs)
        Screenshot = $shotSaved
    }
}

function Write-SmokeSummary {
    param(
        [object[]]$Results,
        [string[]]$FatalBlocks,
        [string[]]$AnrLines,
        [string[]]$StrictModeBlocks,
        [string]$LogcatPath
    )

    Write-Host "`n==================== SUMMARY ====================" -ForegroundColor Cyan
    $Results | Format-Table -AutoSize App, LaunchOk, TotalTimeMs, UnifiedOk, AppSchemeOk, NegativeOk, TabsOk | Out-Host

    $shots = @($Results | Where-Object { -not [string]::IsNullOrWhiteSpace($_.Screenshot) } | ForEach-Object { $_.Screenshot })
    if ($shots.Count -gt 0) {
        Write-Host 'Screenshots saved:'
        foreach ($s in $shots) {
            Write-Host "  - $s"
        }
    }
    if (-not [string]::IsNullOrWhiteSpace($LogcatPath)) {
        Write-Host "Logcat dump: $LogcatPath"
    }

    Write-Host ("FATAL EXCEPTION (team.pharos.): {0}" -f $FatalBlocks.Count)
    foreach ($block in $FatalBlocks) {
        Write-Host "--- FATAL ---" -ForegroundColor Red
        Write-Host $block -ForegroundColor Red
    }

    Write-Host ("ANR (team.pharos.):             {0}" -f $AnrLines.Count)
    foreach ($line in $AnrLines) {
        Write-Host "  ANR: $line" -ForegroundColor Red
    }

    Write-Host ("StrictMode (team.pharos.):      {0}" -f $StrictModeBlocks.Count)
    foreach ($block in $StrictModeBlocks) {
        Write-Host "--- StrictMode ---" -ForegroundColor Yellow
        Write-Host $block -ForegroundColor Yellow
    }
}

# --- Main ---
$adb = Resolve-AdbExecutable -ExplicitPath $AdbPath
Write-Host "Using ADB: $adb"
Write-Host "Target device serial: $Serial"

Assert-DeviceReady -Executable $adb -DeviceSerial $Serial

$resolvedShotDir = ''
if (-not [string]::IsNullOrWhiteSpace($ShotDir)) {
    if (-not (Test-Path -LiteralPath $ShotDir -PathType Container)) {
        $null = New-Item -ItemType Directory -Path $ShotDir -Force
    }
    $resolvedShotDir = (Resolve-Path -LiteralPath $ShotDir).Path
    Write-Host "Artifact directory: $resolvedShotDir"
}

$clearRes = Invoke-Adb -Executable $adb -Arguments @('-s', $Serial, 'logcat', '-c')
if ($clearRes.ExitCode -ne 0) {
    throw "Failed to clear logcat: $($clearRes.Text)"
}
Write-Host 'Cleared device logcat.'

$results = @()
foreach ($spec in $AppSpecs) {
    $results += Invoke-AppSmoke -Executable $adb -DeviceSerial $Serial -Spec $spec -ResolvedShotDir $resolvedShotDir
}

$logcatRes = Invoke-Adb -Executable $adb -Arguments @('-s', $Serial, 'logcat', '-d', '-v', 'time')
if ($logcatRes.ExitCode -ne 0) {
    throw "Failed to dump logcat: $($logcatRes.Text)"
}

$logcatSavedPath = ''
if (-not [string]::IsNullOrWhiteSpace($resolvedShotDir)) {
    $logcatSavedPath = Join-Path $resolvedShotDir 'logcat_smoke.txt'
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($logcatSavedPath, $logcatRes.Text, $utf8NoBom)
}

$fatalBlocks = @(Find-LogcatBlocks -Lines $logcatRes.Lines -HeaderPattern 'FATAL EXCEPTION' -TargetPattern 'team\.pharos\.' -Lookahead $BlockLookaheadLines)
$anrLines = @($logcatRes.Lines | Where-Object { $_ -match 'ANR in\s+team\.pharos\.' })
$strictModeBlocks = @(Find-LogcatBlocks -Lines $logcatRes.Lines -HeaderPattern 'StrictMode policy violation' -TargetPattern 'team\.pharos\.' -Lookahead $BlockLookaheadLines)

Write-SmokeSummary -Results $results -FatalBlocks $fatalBlocks -AnrLines $anrLines -StrictModeBlocks $strictModeBlocks -LogcatPath $logcatSavedPath

$failedApps = @($results | Where-Object {
    -not ($_.LaunchOk -and $_.UnifiedOk -and $_.AppSchemeOk -and $_.NegativeOk -and $_.TabsOk)
})

$exitCode = 0
if ($fatalBlocks.Count -gt 0 -or $anrLines.Count -gt 0 -or $failedApps.Count -gt 0) {
    $exitCode = 1
}
if ($StrictModeFatal -and $strictModeBlocks.Count -gt 0) {
    $exitCode = 1
}

if ($exitCode -eq 0) {
    Write-Host "`nRESULT: PASS" -ForegroundColor Green
} else {
    Write-Host "`nRESULT: FAIL (exit $exitCode)" -ForegroundColor Red
}

exit $exitCode
