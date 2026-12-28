#Requires -Version 5.1
<#
.SYNOPSIS
    Forensic zero-AI-trace and security verification script for Pharos Suite.

.DESCRIPTION
    Inspects all Git-tracked files and commit history (all refs) to verify:
      [BLOCKING 1] Zero AI-tool traces in tracked text files.
      [BLOCKING 2] Zero tracked sensitive files (signing/, local.properties, .env*, keys).
      [BLOCKING 3] Zero credential/secret patterns in tracked text files.
      [BLOCKING 4] Zero forbidden permissions in src/main/AndroidManifest.xml files (MANAGE_EXTERNAL_STORAGE permitted exclusively in app-files).
      [BLOCKING 5] Zero AI-tool or Co-Authored-By traces in git log --all.
      [BLOCKING 6] Zero local path leaks (.gemini, antigravity/brain, hardcoded Windows user paths).
      [BLOCKING 7] android:allowBackup="false" in every app's src/main/AndroidManifest.xml.
      [BLOCKING 8] data_extraction_rules.xml contains <device-transfer> exclusions in every app.
      [BLOCKING 9] No <root-path or <files-path...path="." in any file_paths.xml.
      [BLOCKING 10] No MODE_WORLD_READABLE / MODE_WORLD_WRITEABLE in any Kotlin/Java source.
      [BLOCKING 11] No Log.[vdiwe] containing obvious secret identifiers in any Kotlin/Java source.
      [BLOCKING 12] android:usesCleartextTraffic="false" in every app's src/main/AndroidManifest.xml.
      [BLOCKING 13] app-messages GuestAttachmentSandboxService has isolatedProcess="true" and exported="false".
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
$FilesForbiddenPermRegex = [regex]::new('android\.permission\.INTERNET|USE_EXACT_ALARM', [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
$AllowBackupFalseRegex = [regex]::new('android:allowBackup\s*=\s*"false"', [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
$AllowBackupAttrRegex = [regex]::new('android:allowBackup\s*=\s*"([^"]*)"', [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
$UsesCleartextFalseRegex = [regex]::new('android:usesCleartextTraffic\s*=\s*"false"', [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
$UsesCleartextAttrRegex = [regex]::new('android:usesCleartextTraffic\s*=\s*"([^"]*)"', [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)

$FilePathsXmlRegex = [regex]::new('(^|/)file_paths\.xml$', [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
$UnsafeFilePathRegex = [regex]::new('<root-path\b|<files-path\b[^>]*\bpath\s*=\s*"\."', [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)

$JvmSourceRegex = [regex]::new('\.(kt|java)$', [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
$WorldModeRegex = [regex]::new('\bMODE_WORLD_(?:READABLE|WRITEABLE)\b', [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
$LogSecretRegex = [regex]::new('\bLog\.[vdiwe]\s*\([^;\r\n]*\b(?:password|passphrase|token|secret|privateKey|apiKey|authorization)\b', [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)

$DataExtractionRulesRegex = [regex]::new('(^|/)src/main/res/xml/data_extraction_rules\.xml$', [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
$DeviceTransferBlockRegex = [regex]::new('<device-transfer\b[^>]*>(.*?)</device-transfer>', [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::Singleline -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
$XmlExcludeRegex = [regex]::new('<exclude\b', [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)

$AtelierRegex = [regex]::new('atelier', [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
$AllowedAtelierRegex = [regex]::new('(?:github\.com/)?team-ph4r0s/(?:AtelierContacts|PharosSuite)|ATEL01', [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)

$AndroidXmlNamespace = 'http://schemas.android.com/apk/res/android'
$MessagesManifestRelPath = 'app-messages/src/main/AndroidManifest.xml'
$FilesManifestRelPath = 'app-files/src/main/AndroidManifest.xml'
$MessagesDefaultPackage = 'team.pharos.messages'
$SandboxServiceFqcn = 'team.pharos.messages.sandbox.GuestAttachmentSandboxService'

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

function Test-SandboxServiceManifest {
    param(
        [Parameter(Mandatory = $true)]
        [string]$XmlContent,
        [Parameter(Mandatory = $true)]
        [string]$RelPath
    )

    $issues = New-Object System.Collections.Generic.List[string]
    $xmlDoc = New-Object System.Xml.XmlDocument
    $xmlDoc.XmlResolver = $null

    $settings = New-Object System.Xml.XmlReaderSettings
    $settings.DtdProcessing = [System.Xml.DtdProcessing]::Prohibit
    $settings.XmlResolver = $null

    $stringReader = $null
    $xmlReader = $null
    try {
        $stringReader = New-Object System.IO.StringReader($XmlContent)
        $xmlReader = [System.Xml.XmlReader]::Create($stringReader, $settings)
        $xmlDoc.Load($xmlReader)
    } catch {
        $issues.Add(("{0} [invalid XML: {1}]" -f $RelPath, $_.Exception.Message))
        return $issues.ToArray()
    } finally {
        if ($null -ne $xmlReader) { $xmlReader.Dispose() }
        if ($null -ne $stringReader) { $stringReader.Dispose() }
    }

    $manifestEl = $xmlDoc.DocumentElement
    if ($null -eq $manifestEl -or -not [string]::Equals($manifestEl.LocalName, 'manifest', [System.StringComparison]::Ordinal)) {
        $issues.Add(("{0} [missing root <manifest> element]" -f $RelPath))
        return $issues.ToArray()
    }

    $manifestPkg = $manifestEl.GetAttribute('package')
    $basePkg = if ([string]::IsNullOrWhiteSpace($manifestPkg)) { $MessagesDefaultPackage } else { $manifestPkg.Trim() }

    $serviceNodes = $xmlDoc.SelectNodes('//*[local-name()="application"]/*[local-name()="service"]')
    $matchedCount = 0
    if ($null -ne $serviceNodes) {
        foreach ($node in $serviceNodes) {
            if ($node -isnot [System.Xml.XmlElement]) {
                continue
            }
            $rawName = $node.GetAttribute('name', $AndroidXmlNamespace)
            if ([string]::IsNullOrWhiteSpace($rawName)) {
                continue
            }
            $trimmedName = $rawName.Trim()
            if ($trimmedName.StartsWith('.')) {
                $resolvedName = $basePkg + $trimmedName
            } elseif ($trimmedName.IndexOf('.') -lt 0) {
                $resolvedName = "$basePkg.$trimmedName"
            } else {
                $resolvedName = $trimmedName
            }

            if (-not [string]::Equals($resolvedName, $SandboxServiceFqcn, [System.StringComparison]::Ordinal)) {
                continue
            }

            $matchedCount++
            $isolatedAttr = $node.GetAttribute('isolatedProcess', $AndroidXmlNamespace)
            $exportedAttr = $node.GetAttribute('exported', $AndroidXmlNamespace)

            if (-not [string]::Equals($isolatedAttr, 'true', [System.StringComparison]::Ordinal)) {
                if ([string]::IsNullOrEmpty($isolatedAttr)) {
                    $issues.Add(("{0} [GuestAttachmentSandboxService missing android:isolatedProcess=`"true`"]" -f $RelPath))
                } else {
                    $issues.Add(("{0} [GuestAttachmentSandboxService android:isolatedProcess=`"{1}`", expected `"true`"]" -f $RelPath, $isolatedAttr))
                }
            }
            if (-not [string]::Equals($exportedAttr, 'false', [System.StringComparison]::Ordinal)) {
                if ([string]::IsNullOrEmpty($exportedAttr)) {
                    $issues.Add(("{0} [GuestAttachmentSandboxService missing android:exported=`"false`"]" -f $RelPath))
                } else {
                    $issues.Add(("{0} [GuestAttachmentSandboxService android:exported=`"{1}`", expected `"false`"]" -f $RelPath, $exportedAttr))
                }
            }
        }
    }

    if ($matchedCount -eq 0) {
        $issues.Add(("{0} [missing GuestAttachmentSandboxService <service> declaration]" -f $RelPath))
    }

    return $issues.ToArray()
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
    $allowBackupHits = New-Object System.Collections.Generic.List[string]
    $usesCleartextHits = New-Object System.Collections.Generic.List[string]
    $sandboxServiceHits = New-Object System.Collections.Generic.List[string]
    $dataExtractionHits = New-Object System.Collections.Generic.List[string]
    $filePathsHits = New-Object System.Collections.Generic.List[string]
    $worldModeHits = New-Object System.Collections.Generic.List[string]
    $logSecretHits = New-Object System.Collections.Generic.List[string]
    $gitLogHits = New-Object System.Collections.Generic.List[string]
    $atelierReportHits = New-Object System.Collections.Generic.List[string]

    $scannedTextCount = 0
    $skippedBinaryCount = 0
    $scannedManifestCount = 0
    $scannedFilePathsCount = 0
    $scannedJvmSourceCount = 0
    $coveredAppManifests = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::OrdinalIgnoreCase)
    $coveredAllowBackupApps = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::OrdinalIgnoreCase)
    $coveredUsesCleartextApps = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::OrdinalIgnoreCase)
    $checkedSandboxManifest = $false
    $coveredDataExtractionApps = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::OrdinalIgnoreCase)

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
        $fullText = $lines -join "`n"
        $isMainManifest = $MainManifestRegex.IsMatch($relPath)
        $isFilesMainManifest = [string]::Equals($relPath, $FilesManifestRelPath, [System.StringComparison]::OrdinalIgnoreCase)
        $isFilePathsXml = $FilePathsXmlRegex.IsMatch($relPath)
        $isJvmSource = $JvmSourceRegex.IsMatch($relPath)
        $isDataExtractionRules = $DataExtractionRulesRegex.IsMatch($relPath)

        if ($isMainManifest) {
            $scannedManifestCount++
            # Check 13: GuestAttachmentSandboxService must declare isolatedProcess="true" and exported="false" (XML-parsed).
            if ([string]::Equals($relPath, $MessagesManifestRelPath, [System.StringComparison]::OrdinalIgnoreCase)) {
                $checkedSandboxManifest = $true
                $sandboxIssues = @(Test-SandboxServiceManifest -XmlContent $fullText -RelPath $relPath)
                foreach ($issue in $sandboxIssues) {
                    $sandboxServiceHits.Add($issue)
                }
            }

            foreach ($appMod in $ExpectedAppModules) {
                $expectedRel = "$appMod/src/main/AndroidManifest.xml"
                if ([string]::Equals($relPath, $expectedRel, [System.StringComparison]::OrdinalIgnoreCase)) {
                    [void]$coveredAppManifests.Add($appMod)
                    # Check 7: android:allowBackup="false" required in every app's src/main/AndroidManifest.xml
                    if ($AllowBackupFalseRegex.IsMatch($fullText)) {
                        [void]$coveredAllowBackupApps.Add($appMod)
                    } else {
                        $attrMatch = $AllowBackupAttrRegex.Match($fullText)
                        if ($attrMatch.Success) {
                            $allowBackupHits.Add(("{0} [android:allowBackup=`"{1}`"]" -f $relPath, $attrMatch.Groups[1].Value))
                        } else {
                            $allowBackupHits.Add(("{0} [missing android:allowBackup=`"false`"]" -f $relPath))
                        }
                    }
                    # Check 12: android:usesCleartextTraffic="false" required in every app's src/main/AndroidManifest.xml
                    if ($UsesCleartextFalseRegex.IsMatch($fullText)) {
                        [void]$coveredUsesCleartextApps.Add($appMod)
                    } else {
                        $ctAttrMatch = $UsesCleartextAttrRegex.Match($fullText)
                        if ($ctAttrMatch.Success) {
                            $usesCleartextHits.Add(("{0} [android:usesCleartextTraffic=`"{1}`"]" -f $relPath, $ctAttrMatch.Groups[1].Value))
                        } else {
                            $usesCleartextHits.Add(("{0} [missing android:usesCleartextTraffic=`"false`"]" -f $relPath))
                        }
                    }
                }
            }
        }

        # Check 8: data_extraction_rules.xml must contain <device-transfer> exclusions in every app
        if ($isDataExtractionRules) {
            foreach ($appMod in $ExpectedAppModules) {
                $expectedRulesRel = "$appMod/src/main/res/xml/data_extraction_rules.xml"
                if ([string]::Equals($relPath, $expectedRulesRel, [System.StringComparison]::OrdinalIgnoreCase)) {
                    $dtMatch = $DeviceTransferBlockRegex.Match($fullText)
                    if ($dtMatch.Success -and $XmlExcludeRegex.IsMatch($dtMatch.Groups[1].Value)) {
                        [void]$coveredDataExtractionApps.Add($appMod)
                    } elseif (-not $dtMatch.Success) {
                        $dataExtractionHits.Add(("{0} [missing <device-transfer> section]" -f $relPath))
                    } else {
                        $dataExtractionHits.Add(("{0} [<device-transfer> missing <exclude> rule]" -f $relPath))
                    }
                }
            }
        }

        if ($isFilePathsXml) {
            $scannedFilePathsCount++
        }
        if ($isJvmSource) {
            $scannedJvmSourceCount++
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
            # MANAGE_EXTERNAL_STORAGE is permitted exclusively in app-files/src/main/AndroidManifest.xml.
            if ($isMainManifest) {
                $effectivePermRegex = if ($isFilesMainManifest) { $FilesForbiddenPermRegex } else { $ForbiddenPermRegex }
                $permMatch = $effectivePermRegex.Match($line)
                if ($permMatch.Success) {
                    $manifestHits.Add(("{0}:{1} [{2}]" -f $relPath, $lineNo, $permMatch.Value))
                }
            }

            # Check 9: Unsafe file_paths.xml entries
            if ($isFilePathsXml) {
                $fpMatch = $UnsafeFilePathRegex.Match($line)
                if ($fpMatch.Success) {
                    $filePathsHits.Add(("{0}:{1} [{2}] {3}" -f $relPath, $lineNo, $fpMatch.Value, (Get-TruncatedSnippet -Text $line)))
                }
            }

            # Check 10 & 11: World-readable/writeable modes and Log.[vdiwe] secret leaks in Kotlin/Java
            if ($isJvmSource) {
                $wmMatch = $WorldModeRegex.Match($line)
                if ($wmMatch.Success) {
                    $worldModeHits.Add(("{0}:{1} [{2}] {3}" -f $relPath, $lineNo, $wmMatch.Value, (Get-TruncatedSnippet -Text $line)))
                }

                $lsMatch = $LogSecretRegex.Match($line)
                if ($lsMatch.Success) {
                    $logSecretHits.Add(("{0}:{1} [LOG_SECRET_ID] [REDACTED]" -f $relPath, $lineNo))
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
    foreach ($appMod in $missingAppManifests) {
        $allowBackupHits.Add(("{0}/src/main/AndroidManifest.xml [missing manifest]" -f $appMod))
        $usesCleartextHits.Add(("{0}/src/main/AndroidManifest.xml [missing manifest]" -f $appMod))
    }
    if (-not $checkedSandboxManifest) {
        $sandboxServiceHits.Add(("{0} [missing manifest]" -f $MessagesManifestRelPath))
    }
    $missingDataExtractionApps = @($ExpectedAppModules | Where-Object {
        $mod = $_
        (-not $coveredDataExtractionApps.Contains($mod)) -and
        (-not (@($dataExtractionHits | Where-Object { $_ -like "$mod/src/main/res/xml/data_extraction_rules.xml *" }).Count -gt 0))
    })
    foreach ($appMod in $missingDataExtractionApps) {
        $dataExtractionHits.Add(("{0}/src/main/res/xml/data_extraction_rules.xml [missing file]" -f $appMod))
    }

    Write-Host ("Scanned text files: {0} (skipped binary/unreadable: {1})" -f $scannedTextCount, $skippedBinaryCount)
    Write-Host ("Scanned src/main/AndroidManifest.xml: {0}" -f $scannedManifestCount)
    Write-Host ("App manifest coverage: {0}/{1}" -f $coveredAppManifests.Count, $ExpectedAppModules.Count)
    Write-Host ("App allowBackup=false coverage: {0}/{1}" -f $coveredAllowBackupApps.Count, $ExpectedAppModules.Count)
    Write-Host ("App usesCleartextTraffic=false coverage: {0}/{1}" -f $coveredUsesCleartextApps.Count, $ExpectedAppModules.Count)
    Write-Host ("App data_extraction_rules <device-transfer> coverage: {0}/{1}" -f $coveredDataExtractionApps.Count, $ExpectedAppModules.Count)
    Write-Host ("Scanned file_paths.xml: {0}" -f $scannedFilePathsCount)
    Write-Host ("Scanned Kotlin/Java files: {0}" -f $scannedJvmSourceCount)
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

    Write-CheckSummary -Name 'App android:allowBackup="false"' -HitCount $allowBackupHits.Count
    foreach ($hit in $allowBackupHits) { Write-Host "  - $hit" }

    Write-CheckSummary -Name 'App android:usesCleartextTraffic="false"' -HitCount $usesCleartextHits.Count
    foreach ($hit in $usesCleartextHits) { Write-Host "  - $hit" }

    Write-CheckSummary -Name 'GuestAttachmentSandboxService isolatedProcess="true" & exported="false"' -HitCount $sandboxServiceHits.Count
    foreach ($hit in $sandboxServiceHits) { Write-Host "  - $hit" }

    Write-CheckSummary -Name 'App data_extraction_rules <device-transfer> exclusions' -HitCount $dataExtractionHits.Count
    foreach ($hit in $dataExtractionHits) { Write-Host "  - $hit" }

    Write-CheckSummary -Name 'Unsafe file_paths.xml entries' -HitCount $filePathsHits.Count
    foreach ($hit in $filePathsHits) { Write-Host "  - $hit" }

    Write-CheckSummary -Name 'MODE_WORLD_READABLE/WRITEABLE in Kotlin/Java' -HitCount $worldModeHits.Count
    foreach ($hit in $worldModeHits) { Write-Host "  - $hit" }

    Write-CheckSummary -Name 'Log.[vdiwe] with secret identifiers in Kotlin/Java' -HitCount $logSecretHits.Count
    foreach ($hit in $logSecretHits) { Write-Host "  - $hit" }

    Write-CheckSummary -Name 'AI/Co-Authored-By traces (git log --all)' -HitCount $gitLogHits.Count
    foreach ($hit in $gitLogHits) { Write-Host "  - $hit" }

    Write-Host ''
    Write-CheckSummary -Name 'atelier outside repo URL/ATEL01' -HitCount $atelierReportHits.Count -ReportOnly
    foreach ($hit in $atelierReportHits) { Write-Host "  * $hit" }

    Write-Host ''
    $blockingTotal = $aiHits.Count + $localPathHits.Count + $sensitiveHits.Count + $secretHits.Count + $manifestHits.Count + $allowBackupHits.Count + $usesCleartextHits.Count + $sandboxServiceHits.Count + $dataExtractionHits.Count + $filePathsHits.Count + $worldModeHits.Count + $logSecretHits.Count + $gitLogHits.Count
    if ($blockingTotal -eq 0) {
        Write-Host 'RESULT: PASS (0 blocking hits)'
        return 0
    }

    Write-Host ("RESULT: FAIL ({0} blocking hit(s))" -f $blockingTotal)
    return 1
}

$exitCode = Invoke-Audit -RootPath $RepoRoot
exit $exitCode
