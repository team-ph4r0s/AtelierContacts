#Requires -Version 5.1
<#
.SYNOPSIS
    Forensic zero-AI-trace and security verification script for Pharos Suite.

.DESCRIPTION
    Inspects all Git-tracked files and commit history (all refs) to verify:
      [BLOCKING 1] Zero AI-tool traces in tracked text files.
      [BLOCKING 2] Zero tracked sensitive files (signing/, local.properties, .env*, keys).
      [BLOCKING 3] Zero credential/secret patterns in tracked text files.
      [BLOCKING 4] Zero forbidden permissions in src/main/AndroidManifest.xml files.
      [BLOCKING 5] Zero AI-tool or Co-Authored-By traces in git log --all.
      [BLOCKING 6] Zero local path leaks (.gemini, antigravity/brain, hardcoded Windows user paths).
      [REPORT-ONLY] Occurrences of "atelier" outside github.com/team-ph4r0s/AtelierContacts, github.com/team-ph4r0s/PharosSuite, and ATEL01.

    Uses pure ASCII script source and explicit UTF-8 I/O so it runs cleanly on
    Windows PowerShell 5.1 even when the repository path contains non-ASCII characters.

.PARAMETER RepoRoot
    Optional path to the repository root. Defaults to the parent directory of this script.

.EXITCODES
    0  All blocking checks passed.
    1  One or more blocking checks failed, or a fatal error occurred.
#>

[CmdletBinding()]
param(
    [Parameter(Mandatory = $false)]
    [string]$RepoRoot = ''
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    $RepoRoot = Split-Path -Parent $PSScriptRoot
}

try {
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
} catch {
    # Ignore hosts that disallow changing OutputEncoding when redirected.
}

# ---------------------------------------------------------------------------
# Constants and compiled patterns (pure ASCII)
# ---------------------------------------------------------------------------

$BinaryExtensions = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::OrdinalIgnoreCase)
@(
    '.png', '.jpg', '.jpeg', '.webp', '.gif', '.bmp', '.ico',
    '.jar', '.so', '.ttf', '.otf', '.woff', '.woff2',
    '.zip', '.apk', '.aab', '.aar', '.class', '.dex',
    '.pdf', '.bin', '.db', '.sqlite',
    '.jks', '.keystore', '.p12', '.pem', '.key', '.der'
) | ForEach-Object { [void]$BinaryExtensions.Add($_) }

$SelfRelativePath = 'scripts/audit_zero_ai_and_security.ps1'

# Note: \u043d\u0435\u0439\u0440\u043e\u0441\u043b\u043e\u043f is Cyrillic "neiroslop".
$AiTracePattern = 'claude|anthropic|codex|openai|chatgpt|gemini|copilot|antigravity|ai-generated|co-authored-by|\bllm\b|\u043d\u0435\u0439\u0440\u043e\u0441\u043b\u043e\u043f'
$AiTraceRegex = [regex]::new($AiTracePattern, [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)

$LocalPathLeakPattern = '\.gemini(?=[/\\]|\b)|antigravity[/\\]+brain|\b[A-Za-z]:[/\\]+Users[/\\]+(?!(?:username|user|example|your[_-]?user|public|default)(?:[/\\]|\s|$|[''",;)\]]))([A-Za-z0-9._-]+)'
$LocalPathLeakRegex = [regex]::new($LocalPathLeakPattern, [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)

$SensitiveFilePattern = '(^|/)(signing/|local\.properties$|\.env($|\.)|.*\.(jks|keystore|p12|pem|key)$)'
$SensitiveFileRegex = [regex]::new($SensitiveFilePattern, [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)

$SecretRules = @(
    [pscustomobject]@{
        Label = 'PRIVATE_KEY_BLOCK'
        Regex = [regex]::new('BEGIN (RSA|EC|OPENSSH) PRIVATE KEY', [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
    },
    [pscustomobject]@{
        Label = 'GITHUB_CLASSIC_TOKEN'
        Regex = [regex]::new('ghp_[A-Za-z0-9_]+', [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
    },
    [pscustomobject]@{
        Label = 'GITHUB_FINE_GRAINED_TOKEN'
        Regex = [regex]::new('github_pat_[A-Za-z0-9_]+', [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
    },
    [pscustomobject]@{
        Label = 'AWS_ACCESS_KEY_ID'
        Regex = [regex]::new('AKIA[0-9A-Z]{16}', [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
    }
)

$ExpectedAppModules = @(
    'app-contacts',
    'app-dialer',
    'app-messages',
    'app-calendar',
    'app-notes',
    'app-clock',
    'app-files',
    'app-suite'
)

$MainManifestRegex = [regex]::new('(^|/)src/main/AndroidManifest\.xml$', [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
$ForbiddenPermRegex = [regex]::new('android\.permission\.INTERNET|USE_EXACT_ALARM|MANAGE_EXTERNAL_STORAGE', [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)

$AtelierRegex = [regex]::new('atelier', [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
$AllowedAtelierRegex = [regex]::new('(?:github\.com/)?team-ph4r0s/(?:AtelierContacts|PharosSuite)|ATEL01', [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)

$Utf8Strict = New-Object System.Text.UTF8Encoding($false, $false)

# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------

function ConvertTo-GitArgument {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Value
    )
    if ($Value -notmatch '[\s"]') {
        return $Value
    }
    $escaped = $Value -replace '(\\*)"', '$1$1\"'
    $escaped = $escaped -replace '(\\+)$', '$1$1'
    return '"' + $escaped + '"'
}

function Invoke-GitUtf8 {
    param(
        [Parameter(Mandatory = $true)]
        [string]$WorkingDirectory,
        [Parameter(Mandatory = $true)]
        [string[]]$Arguments
    )

    $safeDir = ($WorkingDirectory -replace '\\', '/').TrimEnd('/')
    $fullArgs = @('-c', "safe.directory=$safeDir", '-c', 'core.quotepath=false') + $Arguments
    $argString = ($fullArgs | ForEach-Object { ConvertTo-GitArgument -Value $_ }) -join ' '

    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = 'git'
    $psi.Arguments = $argString
    $psi.WorkingDirectory = $WorkingDirectory
    $psi.UseShellExecute = $false
    $psi.CreateNoWindow = $true
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.StandardOutputEncoding = $Utf8Strict
    $psi.StandardErrorEncoding = $Utf8Strict

    $proc = New-Object System.Diagnostics.Process
    $proc.StartInfo = $psi

    try {
        [void]$proc.Start()
        $stdoutTask = $proc.StandardOutput.ReadToEndAsync()
        $stderrTask = $proc.StandardError.ReadToEndAsync()
        $proc.WaitForExit()
        $stdout = $stdoutTask.Result
        $stderr = $stderrTask.Result
        $exitCode = $proc.ExitCode
    } finally {
        $proc.Dispose()
    }

    return [pscustomobject]@{
        ExitCode = $exitCode
        StdOut   = $stdout
        StdErr   = $stderr
    }
}

function Test-BinaryBytes {
    param(
        [Parameter(Mandatory = $true)]
        [byte[]]$Bytes
    )
    $limit = [Math]::Min($Bytes.Length, 8192)
    for ($i = 0; $i -lt $limit; $i++) {
        if ($Bytes[$i] -eq 0) {
            return $true
        }
    }
    return $false
}

function Get-TextLinesUtf8 {
    param(
        [Parameter(Mandatory = $true)]
        [string]$FullPath
    )
    if (-not [System.IO.File]::Exists($FullPath)) {
        return $null
    }
    $bytes = [System.IO.File]::ReadAllBytes($FullPath)
    if (Test-BinaryBytes -Bytes $bytes) {
        return $null
    }
    $text = $Utf8Strict.GetString($bytes)
    if ($text.Length -gt 0 -and $text[0] -eq [char]0xFEFF) {
        $text = $text.Substring(1)
    }
    return ($text -split "\r?\n")
}

function Get-TruncatedSnippet {
    param(
        [AllowEmptyString()]
        [string]$Text,
        [int]$MaxLength = 120
    )
    $trimmed = $Text.Trim()
    if ($trimmed.Length -le $MaxLength) {
        return $trimmed
    }
    return $trimmed.Substring(0, $MaxLength) + '...'
}

function Write-CheckSummary {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Name,
        [Parameter(Mandatory = $true)]
        [int]$HitCount,
        [Parameter(Mandatory = $false)]
        [switch]$ReportOnly
    )
    if ($ReportOnly) {
        Write-Host ("[REPORT] {0}: {1} hit(s)" -f $Name, $HitCount)
    } elseif ($HitCount -eq 0) {
        Write-Host ("[PASS]   {0}: 0 hit(s)" -f $Name)
    } else {
        Write-Host ("[FAIL]   {0}: {1} hit(s)" -f $Name, $HitCount)
    }
}

# ---------------------------------------------------------------------------
# Main audit
# ---------------------------------------------------------------------------

function Invoke-Audit {
    param(
        [Parameter(Mandatory = $true)]
        [string]$RootPath
    )

    $resolvedRoot = [System.IO.Path]::GetFullPath($RootPath)
    if (-not (Test-Path -LiteralPath $resolvedRoot -PathType Container)) {
        Write-Host "[ERROR] Repository root does not exist: $resolvedRoot"
        return 1
    }

    Write-Host '=== Pharos Suite Zero-AI-Trace & Security Audit ==='
    Write-Host "RepoRoot: $resolvedRoot"
    Write-Host ''

    $lsResult = Invoke-GitUtf8 -WorkingDirectory $resolvedRoot -Arguments @('ls-files', '-z')
    if ($lsResult.ExitCode -ne 0) {
        Write-Host ("[ERROR] git ls-files failed (exit {0}): {1}" -f $lsResult.ExitCode, $lsResult.StdErr.Trim())
        return 1
    }

    $trackedFiles = @()
    if ($lsResult.StdOut.Length -gt 0) {
        $trackedFiles = @(
            $lsResult.StdOut.Split([char]0) |
                Where-Object { -not [string]::IsNullOrEmpty($_) } |
                ForEach-Object { $_ -replace '\\', '/' }
        )
    }

    Write-Host ("Tracked files: {0}" -f $trackedFiles.Count)
    Write-Host ''

    $aiHits = New-Object System.Collections.Generic.List[string]
    $localPathHits = New-Object System.Collections.Generic.List[string]
    $sensitiveHits = New-Object System.Collections.Generic.List[string]
    $secretHits = New-Object System.Collections.Generic.List[string]
    $manifestHits = New-Object System.Collections.Generic.List[string]
    $gitLogHits = New-Object System.Collections.Generic.List[string]
    $atelierReportHits = New-Object System.Collections.Generic.List[string]

    $scannedTextCount = 0
    $skippedBinaryCount = 0
    $scannedManifestCount = 0
    $coveredAppManifests = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::OrdinalIgnoreCase)

    foreach ($relPath in $trackedFiles) {
        # Check 2: Tracked sensitive files (applies to every tracked path)
        if ($SensitiveFileRegex.IsMatch($relPath)) {
            $sensitiveHits.Add($relPath)
        }

        # Skip self from content regex scans so embedded pattern literals do not self-match.
        if ([string]::Equals($relPath, $SelfRelativePath, [System.StringComparison]::OrdinalIgnoreCase)) {
            continue
        }
        $skipPatternLiteralChecks = [string]::Equals($relPath, 'scripts/audit_i18n_and_manifests.ps1', [System.StringComparison]::OrdinalIgnoreCase)

        $ext = [System.IO.Path]::GetExtension($relPath)
        if ($BinaryExtensions.Contains($ext)) {
            $skippedBinaryCount++
            continue
        }

        $fullPath = Join-Path -Path $resolvedRoot -ChildPath ($relPath -replace '/', '\')
        $lines = Get-TextLinesUtf8 -FullPath $fullPath
        if ($null -eq $lines) {
            $skippedBinaryCount++
            continue
        }

        $scannedTextCount++
        $isMainManifest = $MainManifestRegex.IsMatch($relPath)
        if ($isMainManifest) {
            $scannedManifestCount++
            foreach ($appMod in $ExpectedAppModules) {
                $expectedRel = "$appMod/src/main/AndroidManifest.xml"
                if ([string]::Equals($relPath, $expectedRel, [System.StringComparison]::OrdinalIgnoreCase)) {
                    [void]$coveredAppManifests.Add($appMod)
                }
            }
        }

        for ($i = 0; $i -lt $lines.Length; $i++) {
            $lineNo = $i + 1
            $line = $lines[$i]

            # Check 6: Local path / agent-dir leaks (applies to all tracked text files except self)
            $leakMatch = $LocalPathLeakRegex.Match($line)
            if ($leakMatch.Success) {
                $localPathHits.Add(("{0}:{1} [{2}] {3}" -f $relPath, $lineNo, $leakMatch.Value, (Get-TruncatedSnippet -Text $line)))
            }

            if ($skipPatternLiteralChecks) {
                continue
            }

            # Check 1: AI-tool traces
            $aiMatch = $AiTraceRegex.Match($line)
            if ($aiMatch.Success) {
                $aiHits.Add(("{0}:{1} [{2}] {3}" -f $relPath, $lineNo, $aiMatch.Value, (Get-TruncatedSnippet -Text $line)))
            }

            # Check 3: Credential/secret patterns (never print the matched value)
            foreach ($rule in $SecretRules) {
                if ($rule.Regex.IsMatch($line)) {
                    $secretHits.Add(("{0}:{1} [{2}] [REDACTED]" -f $relPath, $lineNo, $rule.Label))
                }
            }

            # Check 4: Forbidden permissions in src/main/AndroidManifest.xml
            if ($isMainManifest) {
                $permMatch = $ForbiddenPermRegex.Match($line)
                if ($permMatch.Success) {
                    $manifestHits.Add(("{0}:{1} [{2}]" -f $relPath, $lineNo, $permMatch.Value))
                }
            }

            # Report-only: "atelier" outside allowed repo URL and ATEL01
            if ($AtelierRegex.IsMatch($line)) {
                $scrubbed = $AllowedAtelierRegex.Replace($line, '')
                if ($AtelierRegex.IsMatch($scrubbed)) {
                    $atelierReportHits.Add(("{0}:{1} {2}" -f $relPath, $lineNo, (Get-TruncatedSnippet -Text $line)))
                }
            }
        }
    }

    # Check 5: git log --all scan for AI-tool traces and Co-Authored-By
    $logResult = Invoke-GitUtf8 -WorkingDirectory $resolvedRoot -Arguments @('log', '--all', '--format=%H|%an|%ae|%s|%b%x00')
    $commitCount = 0
    if ($logResult.ExitCode -ne 0) {
        Write-Host ("[ERROR] git log failed (exit {0}): {1}" -f $logResult.ExitCode, $logResult.StdErr.Trim())
        return 1
    }

    $logRecords = @()
    if ($logResult.StdOut.Length -gt 0) {
        $logRecords = @(
            $logResult.StdOut.Split([char]0) |
                Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
        )
    }

    foreach ($record in $logRecords) {
        $commitCount++
        $trimmedRecord = $record.TrimStart("`r", "`n")
        $match = $AiTraceRegex.Match($trimmedRecord)
        if ($match.Success) {
            $parts = $trimmedRecord.Split('|', 5)
            $hash = if ($parts.Length -ge 1) { $parts[0] } else { '<unknown>' }
            $shortHash = if ($hash.Length -ge 10) { $hash.Substring(0, 10) } else { $hash }
            $subject = if ($parts.Length -ge 4) { ($parts[3] -split "\r?\n")[0] } else { '' }
            $gitLogHits.Add(("{0} [{1}] {2}" -f $shortHash, $match.Value, (Get-TruncatedSnippet -Text $subject -MaxLength 90)))
        }
    }

    $missingAppManifests = @($ExpectedAppModules | Where-Object { -not $coveredAppManifests.Contains($_) })

    Write-Host ("Scanned text files: {0} (skipped binary/unreadable: {1})" -f $scannedTextCount, $skippedBinaryCount)
    Write-Host ("Scanned src/main/AndroidManifest.xml: {0}" -f $scannedManifestCount)
    Write-Host ("App manifest coverage: {0}/{1}" -f $coveredAppManifests.Count, $ExpectedAppModules.Count)
    if ($missingAppManifests.Count -gt 0) {
        Write-Host ("[REPORT] Expected app manifests not in tracked files: {0}" -f ($missingAppManifests -join ', '))
    }
    Write-Host ("Scanned commits (git log --all): {0}" -f $commitCount)
    Write-Host ''

    # Summaries
    Write-CheckSummary -Name 'AI-tool traces (tracked files)' -HitCount $aiHits.Count
    foreach ($hit in $aiHits) { Write-Host "  - $hit" }

    Write-CheckSummary -Name 'Local path leaks (tracked files)' -HitCount $localPathHits.Count
    foreach ($hit in $localPathHits) { Write-Host "  - $hit" }

    Write-CheckSummary -Name 'Sensitive tracked files' -HitCount $sensitiveHits.Count
    foreach ($hit in $sensitiveHits) { Write-Host "  - $hit" }

    Write-CheckSummary -Name 'Credential/secret patterns' -HitCount $secretHits.Count
    foreach ($hit in $secretHits) { Write-Host "  - $hit" }

    Write-CheckSummary -Name 'Forbidden src/main manifest permissions' -HitCount $manifestHits.Count
    foreach ($hit in $manifestHits) { Write-Host "  - $hit" }

    Write-CheckSummary -Name 'AI/Co-Authored-By traces (git log --all)' -HitCount $gitLogHits.Count
    foreach ($hit in $gitLogHits) { Write-Host "  - $hit" }

    Write-Host ''
    Write-CheckSummary -Name 'atelier outside repo URL/ATEL01' -HitCount $atelierReportHits.Count -ReportOnly
    foreach ($hit in $atelierReportHits) { Write-Host "  * $hit" }

    Write-Host ''
    $blockingTotal = $aiHits.Count + $localPathHits.Count + $sensitiveHits.Count + $secretHits.Count + $manifestHits.Count + $gitLogHits.Count
    if ($blockingTotal -eq 0) {
        Write-Host 'RESULT: PASS (0 blocking hits)'
        return 0
    }

    Write-Host ("RESULT: FAIL ({0} blocking hit(s))" -f $blockingTotal)
    return 1
}

$exitCode = Invoke-Audit -RootPath $RepoRoot
exit $exitCode
