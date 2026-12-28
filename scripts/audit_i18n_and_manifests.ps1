#Requires -Version 5.1
<#
.SYNOPSIS
    Suite-wide i18n EN/RU parity, format specifier, resource reference,
    manifest permission, and leftover brand/AI word audit for all 13 modules.

.DESCRIPTION
    Audits EN (values) vs RU (values-ru) strings.xml and plurals.xml,
    validates R.string.* / R.plurals.* references in src/main Kotlin/Java code,
    enforces zero INTERNET and USE_EXACT_ALARM in all src/main/AndroidManifest.xml
    files (and zero MANAGE_EXTERNAL_STORAGE outside app-files), lists permissions in src/standard/AndroidManifest.xml, and scans
    res/values*/strings.xml for leftover brand/AI terms (report-only).

    Uses pure ASCII script source and explicit UTF-8 file I/O so it works
    safely under Windows PowerShell 5.1 on repos with Cyrillic paths.
#>

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# Ensure readable UTF-8 console output for Cyrillic resource keys/snippets
try {
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
} catch {
    # Ignore when redirected in hosts that disallow changing OutputEncoding
}

$RepoRoot = Split-Path -Parent $PSScriptRoot

$Modules = @(
    'app-contacts',
    'app-dialer',
    'app-messages',
    'app-calendar',
    'app-notes',
    'app-clock',
    'app-files',
    'app-suite',
    'core/common',
    'core/design',
    'core/crypto',
    'core/sync',
    'core/interop'
)

$CoreModules = @(
    'core/common',
    'core/design',
    'core/crypto',
    'core/sync',
    'core/interop'
)

$ForbiddenMainPermissions = @(
    'android.permission.INTERNET',
    'android.permission.USE_EXACT_ALARM',
    'android.permission.MANAGE_EXTERNAL_STORAGE'
)
$FilesForbiddenMainPermissions = @(
    'android.permission.INTERNET',
    'android.permission.USE_EXACT_ALARM'
)

$BrandWordsPattern = '(?i)\b(claude|anthropic|codex|openai|chatgpt|gemini|atelier)\b'
$FormatSpecifierRegex = [regex]'%%|%([1-9]\d*\$)?[-#+ 0,(]*\d*(?:\.\d+)?[bBhHsScCdoxXeEfgGaAtT]'
$ResourceRefRegex = [regex]'((?:[A-Za-z_][A-Za-z0-9_]*\.)*)R\.(string|plurals)\.([A-Za-z_][A-Za-z0-9_]*)'
$AndroidNs = 'http://schemas.android.com/apk/res/android'

# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------

function Read-XmlDocumentUtf8 {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Path
    )
    $content = [System.IO.File]::ReadAllText($Path, [System.Text.Encoding]::UTF8)
    $xml = New-Object System.Xml.XmlDocument
    $xml.PreserveWhitespace = $false
    $xml.LoadXml($content)
    return $xml
}

function Get-FormatSpecifiers {
    param(
        [AllowEmptyString()]
        [string]$Text
    )
    if ([string]::IsNullOrEmpty($Text)) {
        return @()
    }
    $specs = New-Object System.Collections.Generic.List[string]
    foreach ($m in $FormatSpecifierRegex.Matches($Text)) {
        if ($m.Value -eq '%%') {
            continue
        }
        $specs.Add($m.Value)
    }
    $arr = $specs.ToArray()
    [Array]::Sort($arr, [System.StringComparer]::Ordinal)
    return $arr
}

function Get-SpecSignature {
    param(
        [string[]]$Specs
    )
    if ($null -eq $Specs -or $Specs.Length -eq 0) {
        return '<none>'
    }
    return ($Specs -join ', ')
}

function Parse-StringsXml {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Path
    )
    $result = @{
        Exists     = $false
        Entries    = @{}
        Duplicates = New-Object System.Collections.Generic.List[string]
        Error      = $null
    }
    if (-not (Test-Path -LiteralPath $Path)) {
        return $result
    }
    $result.Exists = $true
    try {
        $xml = Read-XmlDocumentUtf8 -Path $Path
    } catch {
        $result.Error = $_.Exception.Message
        return $result
    }

    $seen = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    $nodes = $xml.SelectNodes('/resources/string')
    if ($null -ne $nodes) {
        foreach ($node in $nodes) {
            $nameAttr = $node.Attributes['name']
            if ($null -eq $nameAttr) {
                continue
            }
            $key = $nameAttr.Value
            if (-not $seen.Add($key)) {
                $result.Duplicates.Add($key)
                continue
            }
            $translatableAttr = $node.Attributes['translatable']
            $isTranslatable = $true
            if ($null -ne $translatableAttr -and $translatableAttr.Value -eq 'false') {
                $isTranslatable = $false
            }
            $text = $node.InnerText
            $result.Entries[$key] = @{
                Key          = $key
                Text         = $text
                Translatable = $isTranslatable
                Specs        = @(Get-FormatSpecifiers -Text $text)
            }
        }
    }
    return $result
}

function Parse-PluralsXml {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Path
    )
    $result = @{
        Exists     = $false
        Entries    = @{}
        Duplicates = New-Object System.Collections.Generic.List[string]
        Error      = $null
    }
    if (-not (Test-Path -LiteralPath $Path)) {
        return $result
    }
    $result.Exists = $true
    try {
        $xml = Read-XmlDocumentUtf8 -Path $Path
    } catch {
        $result.Error = $_.Exception.Message
        return $result
    }

    $seen = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    $nodes = $xml.SelectNodes('/resources/plurals')
    if ($null -ne $nodes) {
        foreach ($node in $nodes) {
            $nameAttr = $node.Attributes['name']
            if ($null -eq $nameAttr) {
                continue
            }
            $key = $nameAttr.Value
            if (-not $seen.Add($key)) {
                $result.Duplicates.Add($key)
                continue
            }
            $translatableAttr = $node.Attributes['translatable']
            $isTranslatable = $true
            if ($null -ne $translatableAttr -and $translatableAttr.Value -eq 'false') {
                $isTranslatable = $false
            }
            $items = @{}
            $itemNodes = $node.SelectNodes('item')
            if ($null -ne $itemNodes) {
                foreach ($item in $itemNodes) {
                    $qAttr = $item.Attributes['quantity']
                    if ($null -eq $qAttr) {
                        continue
                    }
                    $q = $qAttr.Value
                    $itemText = $item.InnerText
                    $items[$q] = @{
                        Quantity = $q
                        Text     = $itemText
                        Specs    = @(Get-FormatSpecifiers -Text $itemText)
                    }
                }
            }
            $result.Entries[$key] = @{
                Key          = $key
                Items        = $items
                Translatable = $isTranslatable
            }
        }
    }
    return $result
}

function Strip-CommentsPreserveLines {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Source
    )
    # Single-pass lexer-style stripper: keeps string literals intact, strips /*...*/ and //... comments
    $sb = New-Object System.Text.StringBuilder ($Source.Length)
    $len = $Source.Length
    $i = 0
    while ($i -lt $len) {
        $c = $Source[$i]
        $next = if (($i + 1) -lt $len) { $Source[$i + 1] } else { [char]0 }
        $next2 = if (($i + 2) -lt $len) { $Source[$i + 2] } else { [char]0 }

        # Triple-quoted raw string literal
        if ($c -eq '"' -and $next -eq '"' -and $next2 -eq '"') {
            [void]$sb.Append('"""')
            $i += 3
            while ($i -lt $len) {
                if ($Source[$i] -eq '"' -and ($i + 1) -lt $len -and $Source[$i + 1] -eq '"' -and ($i + 2) -lt $len -and $Source[$i + 2] -eq '"') {
                    [void]$sb.Append('"""')
                    $i += 3
                    break
                }
                [void]$sb.Append($Source[$i])
                $i++
            }
            continue
        }

        # Double-quoted string literal
        if ($c -eq '"') {
            [void]$sb.Append($c)
            $i++
            while ($i -lt $len) {
                $sc = $Source[$i]
                [void]$sb.Append($sc)
                $i++
                if ($sc -eq '\' -and $i -lt $len) {
                    [void]$sb.Append($Source[$i])
                    $i++
                    continue
                }
                if ($sc -eq '"') {
                    break
                }
            }
            continue
        }

        # Single-line comment
        if ($c -eq '/' -and $next -eq '/') {
            $i += 2
            while ($i -lt $len -and $Source[$i] -ne "`n") {
                $i++
            }
            continue
        }

        # Block comment (preserve newlines for accurate line numbers)
        if ($c -eq '/' -and $next -eq '*') {
            $i += 2
            while ($i -lt $len) {
                if ($Source[$i] -eq '*' -and ($i + 1) -lt $len -and $Source[$i + 1] -eq '/') {
                    $i += 2
                    break
                }
                if ($Source[$i] -eq "`n") {
                    [void]$sb.Append("`n")
                }
                $i++
            }
            continue
        }

        [void]$sb.Append($c)
        $i++
    }
    return $sb.ToString()
}

function Get-ManifestPermissions {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Path
    )
    $result = @{
        Exists      = $false
        Permissions = New-Object System.Collections.Generic.List[string]
        Error       = $null
    }
    if (-not (Test-Path -LiteralPath $Path)) {
        return $result
    }
    $result.Exists = $true
    try {
        $xml = Read-XmlDocumentUtf8 -Path $Path
    } catch {
        $result.Error = $_.Exception.Message
        return $result
    }

    $nsMgr = New-Object System.Xml.XmlNamespaceManager ($xml.NameTable)
    $nsMgr.AddNamespace('android', $AndroidNs)

    $permNodes = $xml.SelectNodes('//uses-permission | //uses-permission-sdk-23')
    if ($null -ne $permNodes) {
        foreach ($node in $permNodes) {
            $nameAttr = $node.GetAttribute('name', $AndroidNs)
            if (-not [string]::IsNullOrEmpty($nameAttr)) {
                $result.Permissions.Add($nameAttr)
            }
        }
    }
    return $result
}

function Get-RelativePath {
    param(
        [Parameter(Mandatory = $true)]
        [string]$FullPath
    )
    if ($FullPath.StartsWith($RepoRoot, [System.StringComparison]::OrdinalIgnoreCase)) {
        return $FullPath.Substring($RepoRoot.Length).TrimStart('\', '/')
    }
    return $FullPath
}

# ---------------------------------------------------------------------------
# Phase 1: Parse all resources across all 13 modules
# ---------------------------------------------------------------------------

$ModuleData = @{}
$CoreStringKeys = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
$CorePluralKeys = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)

foreach ($mod in $Modules) {
    $modPath = Join-Path $RepoRoot $mod
    $enStringsPath = Join-Path $modPath 'src\main\res\values\strings.xml'
    $ruStringsPath = Join-Path $modPath 'src\main\res\values-ru\strings.xml'
    $enPluralsPath = Join-Path $modPath 'src\main\res\values\plurals.xml'
    $ruPluralsPath = Join-Path $modPath 'src\main\res\values-ru\plurals.xml'

    $enStrings = Parse-StringsXml -Path $enStringsPath
    $ruStrings = Parse-StringsXml -Path $ruStringsPath
    $enPlurals = Parse-PluralsXml -Path $enPluralsPath
    $ruPlurals = Parse-PluralsXml -Path $ruPluralsPath

    if ($CoreModules -contains $mod) {
        foreach ($k in $enStrings.Entries.Keys) { [void]$CoreStringKeys.Add($k) }
        foreach ($k in $ruStrings.Entries.Keys) { [void]$CoreStringKeys.Add($k) }
        foreach ($k in $enPlurals.Entries.Keys) { [void]$CorePluralKeys.Add($k) }
        foreach ($k in $ruPlurals.Entries.Keys) { [void]$CorePluralKeys.Add($k) }
    }

    $ModuleData[$mod] = @{
        Name         = $mod
        Path         = $modPath
        EnStrings    = $enStrings
        RuStrings    = $ruStrings
        EnPlurals    = $enPlurals
        RuPlurals    = $ruPlurals
        MissingRu    = New-Object System.Collections.Generic.List[string]
        ExtraRu      = New-Object System.Collections.Generic.List[string]
        Duplicates   = New-Object System.Collections.Generic.List[string]
        FormatDiffs  = New-Object System.Collections.Generic.List[string]
        Unresolved   = New-Object System.Collections.Generic.List[string]
        ManifestBad  = New-Object System.Collections.Generic.List[string]
        StdPerms     = New-Object System.Collections.Generic.List[string]
        ParseErrors  = New-Object System.Collections.Generic.List[string]
        BrandHits    = New-Object System.Collections.Generic.List[string]
    }
}

# ---------------------------------------------------------------------------
# Phase 2: Parity, duplicates, format specifiers, refs, manifests, brand scan
# ---------------------------------------------------------------------------

$TotalFailures = 0
$TotalBrandHits = 0

foreach ($mod in $Modules) {
    $d = $ModuleData[$mod]

    # Collect XML parse errors
    foreach ($pair in @(
        @('values/strings.xml', $d.EnStrings),
        @('values-ru/strings.xml', $d.RuStrings),
        @('values/plurals.xml', $d.EnPlurals),
        @('values-ru/plurals.xml', $d.RuPlurals)
    )) {
        if ($null -ne $pair[1].Error) {
            $d.ParseErrors.Add("$($pair[0]): $($pair[1].Error)")
        }
        foreach ($dup in $pair[1].Duplicates) {
            $d.Duplicates.Add("$($pair[0]): $dup")
        }
    }

    # --- strings.xml EN vs RU parity & format specifiers ---
    $enStrKeys = @($d.EnStrings.Entries.Keys | Sort-Object)
    $ruStrKeys = @($d.RuStrings.Entries.Keys | Sort-Object)
    foreach ($k in $enStrKeys) {
        $enEntry = $d.EnStrings.Entries[$k]
        if (-not $enEntry.Translatable) {
            continue
        }
        if (-not $d.RuStrings.Entries.ContainsKey($k)) {
            $d.MissingRu.Add("string:$k")
            continue
        }
        $ruEntry = $d.RuStrings.Entries[$k]
        $enSig = Get-SpecSignature -Specs $enEntry.Specs
        $ruSig = Get-SpecSignature -Specs $ruEntry.Specs
        if ($enSig -ne $ruSig) {
            $d.FormatDiffs.Add("string:$k (EN=[$enSig] vs RU=[$ruSig])")
        }
    }
    foreach ($k in $ruStrKeys) {
        if (-not $d.EnStrings.Entries.ContainsKey($k)) {
            $d.ExtraRu.Add("string:$k")
        } elseif (-not $d.EnStrings.Entries[$k].Translatable) {
            $d.ExtraRu.Add("string:$k (translatable=false in EN)")
        }
    }

    # --- plurals.xml EN vs RU parity & format specifiers ---
    $enPluKeys = @($d.EnPlurals.Entries.Keys | Sort-Object)
    $ruPluKeys = @($d.RuPlurals.Entries.Keys | Sort-Object)
    foreach ($k in $enPluKeys) {
        $enEntry = $d.EnPlurals.Entries[$k]
        if (-not $enEntry.Translatable) {
            continue
        }
        if (-not $d.RuPlurals.Entries.ContainsKey($k)) {
            $d.MissingRu.Add("plurals:$k")
            continue
        }
        $ruEntry = $d.RuPlurals.Entries[$k]
        # Determine reference specifiers from EN 'other' (fallback to first item)
        $enRefSpecs = @()
        if ($enEntry.Items.ContainsKey('other')) {
            $enRefSpecs = @($enEntry.Items['other'].Specs)
        } elseif ($enEntry.Items.Count -gt 0) {
            $firstKey = @($enEntry.Items.Keys | Sort-Object)[0]
            $enRefSpecs = @($enEntry.Items[$firstKey].Specs)
        }
        $enUnionSet = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
        foreach ($q in $enEntry.Items.Keys) {
            foreach ($s in $enEntry.Items[$q].Specs) {
                [void]$enUnionSet.Add($s)
            }
        }
        $enRefSig = Get-SpecSignature -Specs $enRefSpecs
        foreach ($q in ($ruEntry.Items.Keys | Sort-Object)) {
            $ruSpecs = @($ruEntry.Items[$q].Specs)
            $ruSig = Get-SpecSignature -Specs $ruSpecs
            if ($ruSig -ne $enRefSig) {
                # Allow RU 'one' to omit specifier only if EN 'one' also omits it
                $allowedMatch = $false
                if ($q -eq 'one' -and $enEntry.Items.ContainsKey('one')) {
                    $enOneSig = Get-SpecSignature -Specs @($enEntry.Items['one'].Specs)
                    if ($ruSig -eq $enOneSig) {
                        $allowedMatch = $true
                    }
                }
                if (-not $allowedMatch) {
                    $d.FormatDiffs.Add("plurals:$k[$q] (EN[other]=[$enRefSig] vs RU[$q]=[$ruSig])")
                }
            }
        }
    }
    foreach ($k in $ruPluKeys) {
        if (-not $d.EnPlurals.Entries.ContainsKey($k)) {
            $d.ExtraRu.Add("plurals:$k")
        } elseif (-not $d.EnPlurals.Entries[$k].Translatable) {
            $d.ExtraRu.Add("plurals:$k (translatable=false in EN)")
        }
    }

    # --- Unresolved R.string.* / R.plurals.* references in src/main/**/*.kt ---
    $availStrings = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    $availPlurals = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    foreach ($k in $CoreStringKeys) { [void]$availStrings.Add($k) }
    foreach ($k in $CorePluralKeys) { [void]$availPlurals.Add($k) }
    foreach ($k in $d.EnStrings.Entries.Keys) { [void]$availStrings.Add($k) }
    foreach ($k in $d.RuStrings.Entries.Keys) { [void]$availStrings.Add($k) }
    foreach ($k in $d.EnPlurals.Entries.Keys) { [void]$availPlurals.Add($k) }
    foreach ($k in $d.RuPlurals.Entries.Keys) { [void]$availPlurals.Add($k) }

    $srcMainPath = Join-Path $d.Path 'src\main'
    if (Test-Path -LiteralPath $srcMainPath) {
        $ktFiles = Get-ChildItem -LiteralPath $srcMainPath -Recurse -File -Filter '*.kt' -ErrorAction SilentlyContinue
        foreach ($f in $ktFiles) {
            $raw = [System.IO.File]::ReadAllText($f.FullName, [System.Text.Encoding]::UTF8)
            $clean = Strip-CommentsPreserveLines -Source $raw
            $lines = $clean -split "`r?`n"
            for ($li = 0; $li -lt $lines.Length; $li++) {
                $line = $lines[$li]
                if ($line.IndexOf('R.string.') -lt 0 -and $line.IndexOf('R.plurals.') -lt 0) {
                    continue
                }
                foreach ($m in $ResourceRefRegex.Matches($line)) {
                    $prefix = $m.Groups[1].Value
                    $kind = $m.Groups[2].Value
                    $resName = $m.Groups[3].Value

                    # Skip android.R.* and androidx.*.R.*
                    if ($prefix -eq 'android.' -or $prefix.StartsWith('android.') -or $prefix.StartsWith('androidx.')) {
                        continue
                    }

                    $resolved = if ($kind -eq 'string') {
                        $availStrings.Contains($resName)
                    } else {
                        $availPlurals.Contains($resName)
                    }

                    if (-not $resolved) {
                        $rel = Get-RelativePath -FullPath $f.FullName
                        $d.Unresolved.Add("${rel}:$($li + 1) -> R.$kind.$resName")
                    }
                }
            }
        }
    }

    # --- Manifest permission audit ---
    $mainManifestPath = Join-Path $d.Path 'src\main\AndroidManifest.xml'
    $mainManifest = Get-ManifestPermissions -Path $mainManifestPath
    if ($null -ne $mainManifest.Error) {
        $d.ParseErrors.Add("src/main/AndroidManifest.xml: $($mainManifest.Error)")
    }
    $effectiveForbidden = if ($mod -eq 'app-files') {
        $FilesForbiddenMainPermissions
    } else {
        $ForbiddenMainPermissions
    }
    foreach ($perm in $mainManifest.Permissions) {
        if ($effectiveForbidden -contains $perm) {
            $d.ManifestBad.Add("src/main/AndroidManifest.xml: FORBIDDEN $perm")
        }
    }

    $stdManifestPath = Join-Path $d.Path 'src\standard\AndroidManifest.xml'
    $stdManifest = Get-ManifestPermissions -Path $stdManifestPath
    if ($null -ne $stdManifest.Error) {
        $d.ParseErrors.Add("src/standard/AndroidManifest.xml: $($stdManifest.Error)")
    }
    foreach ($perm in $stdManifest.Permissions) {
        $d.StdPerms.Add($perm)
    }

    # --- Brand/AI word scan (report-only) across res/values*/strings.xml ---
    $resRoot = Join-Path $d.Path 'src\main\res'
    if (Test-Path -LiteralPath $resRoot) {
        $valDirs = Get-ChildItem -LiteralPath $resRoot -Directory -Filter 'values*' -ErrorAction SilentlyContinue
        foreach ($vdir in $valDirs) {
            $sFile = Join-Path $vdir.FullName 'strings.xml'
            if (-not (Test-Path -LiteralPath $sFile)) {
                continue
            }
            $sParsed = Parse-StringsXml -Path $sFile
            foreach ($k in ($sParsed.Entries.Keys | Sort-Object)) {
                $val = $sParsed.Entries[$k].Text
                if ($val -match $BrandWordsPattern) {
                    $hits = New-Object System.Collections.Generic.List[string]
                    foreach ($bm in ([regex]::Matches($val, $BrandWordsPattern))) {
                        $w = $bm.Value.ToLowerInvariant()
                        if (-not $hits.Contains($w)) {
                            $hits.Add($w)
                        }
                    }
                    $hitList = ($hits -join ',')
                    $d.BrandHits.Add("$($vdir.Name)/strings.xml:$k [$hitList] => `"$val`"")
                }
            }
        }
    }

    $modFailCount = (
        $d.ParseErrors.Count +
        $d.Duplicates.Count +
        $d.MissingRu.Count +
        $d.ExtraRu.Count +
        $d.FormatDiffs.Count +
        $d.Unresolved.Count +
        $d.ManifestBad.Count
    )
    $TotalFailures += $modFailCount
    $TotalBrandHits += $d.BrandHits.Count
}

# ---------------------------------------------------------------------------
# Phase 3: Emit summary table and detailed findings
# ---------------------------------------------------------------------------

Write-Output '=== Suite-wide i18n, Resource Reference & Manifest Audit ==='
Write-Output ("Root: {0}" -f $RepoRoot)
Write-Output ''
Write-Output ("{0,-15} {1,6} {2,6} {3,5} {4,5} {5,5} {6,5} {7,5} {8,5} {9,5}" -f `
    'Module', 'EN_Str', 'RU_Str', 'Dup', 'Miss', 'Extra', 'Fmt', 'Unres', 'Manif', 'Brand')
Write-Output ('-' * 82)

foreach ($mod in $Modules) {
    $d = $ModuleData[$mod]
    Write-Output ("{0,-15} {1,6} {2,6} {3,5} {4,5} {5,5} {6,5} {7,5} {8,5} {9,5}" -f `
        $mod,
        $d.EnStrings.Entries.Count,
        $d.RuStrings.Entries.Count,
        $d.Duplicates.Count,
        $d.MissingRu.Count,
        $d.ExtraRu.Count,
        $d.FormatDiffs.Count,
        $d.Unresolved.Count,
        $d.ManifestBad.Count,
        $d.BrandHits.Count)
}

Write-Output ''
Write-Output '--- src/standard/AndroidManifest.xml Permissions (visibility) ---'
foreach ($mod in $Modules) {
    $d = $ModuleData[$mod]
    $stdPath = Join-Path $d.Path 'src\standard\AndroidManifest.xml'
    if (-not (Test-Path -LiteralPath $stdPath)) {
        continue
    }
    if ($d.StdPerms.Count -eq 0) {
        Write-Output "  $mod : (none)"
    } else {
        Write-Output "  $mod : $($d.StdPerms -join ', ')"
    }
}

Write-Output ''
Write-Output '--- Detailed Issues (blocking) ---'
$anyBlocking = $false
foreach ($mod in $Modules) {
    $d = $ModuleData[$mod]
    $sections = @(
        @('XML Parse Errors', $d.ParseErrors),
        @('Duplicate Keys', $d.Duplicates),
        @('Missing in RU', $d.MissingRu),
        @('Extra in RU', $d.ExtraRu),
        @('Format Specifier Mismatches', $d.FormatDiffs),
        @('Unresolved R.string/R.plurals Refs', $d.Unresolved),
        @('Forbidden src/main Manifest Permissions', $d.ManifestBad)
    )
    $modHasAny = $false
    foreach ($sec in $sections) {
        if ($sec[1].Count -gt 0) {
            $modHasAny = $true
            $anyBlocking = $true
            break
        }
    }
    if (-not $modHasAny) {
        continue
    }
    Write-Output "[$mod]"
    foreach ($sec in $sections) {
        if ($sec[1].Count -gt 0) {
            Write-Output "  $($sec[0]) ($($sec[1].Count)):"
            foreach ($item in $sec[1]) {
                Write-Output "    - $item"
            }
        }
    }
}
if (-not $anyBlocking) {
    Write-Output '  (none)'
}

Write-Output ''
Write-Output '--- Brand / AI Words Scan (report-only) ---'
if ($TotalBrandHits -eq 0) {
    Write-Output '  (none)'
} else {
    foreach ($mod in $Modules) {
        $d = $ModuleData[$mod]
        if ($d.BrandHits.Count -eq 0) {
            continue
        }
        Write-Output "[$mod] ($($d.BrandHits.Count)):"
        foreach ($hit in $d.BrandHits) {
            Write-Output "  - $hit"
        }
    }
}

Write-Output ''
if ($TotalFailures -gt 0) {
    Write-Output "AUDIT FAILED: $TotalFailures blocking issue(s), $TotalBrandHits report-only brand hit(s)."
    exit 1
} else {
    Write-Output "AUDIT PASSED: 0 blocking issues, $TotalBrandHits report-only brand hit(s)."
    exit 0
}
