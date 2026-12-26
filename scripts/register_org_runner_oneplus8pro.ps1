#Requires -Version 5.1
<#
.SYNOPSIS
    Registers a self-hosted GitHub Actions organization runner for oneplus8pro.

.DESCRIPTION
    Verifies that the GitHub CLI (gh) is installed and authorized with the
    admin:org scope, requests a short-lived organization runner registration
    token strictly in memory (never printed, logged, or written to disk),
    configures the runner via config.cmd, clears the token variable immediately
    after configuration, and prints commands to run interactively or install
    as a Windows service.

    Pure ASCII source for safe execution under Windows PowerShell 5.1.

.PARAMETER RunnerDir
    Directory containing the extracted GitHub Actions Windows x64 runner.
    Defaults to %USERPROFILE%\actions-runner-oneplus8pro.

.PARAMETER Org
    GitHub organization login. Defaults to team-ph4r0s.

.PARAMETER RunnerName
    Name assigned to the registered runner. Defaults to oneplus8pro-primary.

.PARAMETER Labels
    Comma-separated custom runner labels. Defaults to oneplus8pro,android-device.
#>

[CmdletBinding()]
param(
    [string]$RunnerDir = '',
    [string]$Org = 'team-ph4r0s',
    [string]$RunnerName = 'oneplus8pro-primary',
    [string]$Labels = 'oneplus8pro,android-device'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($RunnerDir)) {
    $RunnerDir = Join-Path $env:USERPROFILE 'actions-runner-oneplus8pro'
}

function Invoke-GhCapture {
    param(
        [Parameter(Mandatory = $true)]
        [string[]]$Arguments
    )

    $prevPreference = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $rawOutput = & gh @Arguments 2>&1
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPreference
    }

    $lines = New-Object System.Collections.Generic.List[string]
    foreach ($item in $rawOutput) {
        $lines.Add([string]$item)
    }

    return [PSCustomObject]@{
        ExitCode = $exitCode
        Text     = ($lines -join "`n").Trim()
    }
}

# 1. Validate inputs.
if ([string]::IsNullOrWhiteSpace($RunnerDir)) {
    Write-Error 'RunnerDir cannot be empty.'
    exit 1
}
if ($Org -notmatch '^[A-Za-z0-9][A-Za-z0-9\-]*$') {
    Write-Error "Invalid organization name: '$Org'."
    exit 1
}
if ($RunnerName -notmatch '^[A-Za-z0-9][A-Za-z0-9._\-]*$') {
    Write-Error "Invalid runner name: '$RunnerName'."
    exit 1
}
if ($Labels -notmatch '^[A-Za-z0-9._\-]+(,[A-Za-z0-9._\-]+)*$') {
    Write-Error "Invalid labels format: '$Labels'. Expected comma-separated labels."
    exit 1
}

# 2. Verify gh CLI exists.
$ghCommand = Get-Command gh -ErrorAction SilentlyContinue
if ($null -eq $ghCommand) {
    Write-Error 'GitHub CLI (gh) was not found in PATH. Install it from https://cli.github.com/ and authenticate first.'
    exit 1
}

# 3. Verify runner directory and config.cmd exist.
$configCmd = Join-Path $RunnerDir 'config.cmd'
if (-not (Test-Path -LiteralPath $configCmd -PathType Leaf)) {
    Write-Error "Runner config script not found at '$configCmd'. Download and extract the official GitHub Actions Windows x64 runner package into '$RunnerDir' first."
    exit 1
}

# 4. Check admin:org scope by listing organization runners.
Write-Host "Checking GitHub CLI access to organization '$Org' runners..."
$checkResult = Invoke-GhCapture -Arguments @('api', "/orgs/$Org/actions/runners")
if ($checkResult.ExitCode -ne 0) {
    if ($checkResult.Text -match '403|Resource not accessible|admin:org|must have admin rights|Not Found') {
        Write-Host ''
        Write-Host 'Missing required GitHub organization scope (admin:org) or org admin access.' -ForegroundColor Red
        Write-Host 'Run the following command to refresh your GitHub CLI token scope, then retry:'
        Write-Host ''
        Write-Host '    gh auth refresh -h github.com -s admin:org' -ForegroundColor Yellow
        Write-Host ''
        exit 1
    }

    Write-Error "Failed to query /orgs/$Org/actions/runners (exit $($checkResult.ExitCode)). Verify 'gh auth status' and network connectivity."
    exit 1
}

# 5. Request a short-lived registration token strictly in memory.
Write-Host "Requesting short-lived registration token for organization '$Org'..."
$token = $null
$configExitCode = 1

try {
    $tokenResult = Invoke-GhCapture -Arguments @('api', '-X', 'POST', "/orgs/$Org/actions/runners/registration-token", '--jq', '.token')
    if ($tokenResult.ExitCode -ne 0) {
        Write-Error "Failed to obtain runner registration token (exit $($tokenResult.ExitCode))."
        exit 1
    }

    $token = $tokenResult.Text
    $tokenResult = $null

    if ([string]::IsNullOrWhiteSpace($token) -or ($token -match '\s')) {
        Write-Error 'Received an empty or malformed registration token from GitHub API.'
        exit 1
    }

    # 6. Configure the runner unattended using the in-memory token.
    Write-Host "Configuring runner '$RunnerName' with labels '$Labels' in '$RunnerDir'..."
    Push-Location -LiteralPath $RunnerDir
    try {
        & $configCmd `
            --url "https://github.com/$Org" `
            --token $token `
            --name $RunnerName `
            --labels $Labels `
            --unattended `
            --replace
        $configExitCode = $LASTEXITCODE
    } finally {
        Pop-Location
    }
} finally {
    # Clear token from memory immediately on success or failure.
    $token = $null
    [System.GC]::Collect()
}

if ($configExitCode -ne 0) {
    Write-Error "config.cmd failed with exit code $configExitCode."
    exit $configExitCode
}

Write-Host ''
Write-Host "Runner '$RunnerName' is registered for organization '$Org'." -ForegroundColor Green
Write-Host ''
Write-Host 'To start the runner interactively:'
Write-Host "    Set-Location '$RunnerDir'; .\run.cmd"
Write-Host ''
Write-Host 'To install and start the runner as a Windows service (run in an elevated PowerShell):'
Write-Host "    Set-Location '$RunnerDir'; .\svc.cmd install; .\svc.cmd start"
Write-Host ''
Write-Host 'Optional instant (<10s) offline failover secret:'
Write-Host '  Create a read-only fine-grained token with Organization permission'
Write-Host '  "Self-hosted runners: Read-only", then store it as an org secret:'
Write-Host "    gh secret set RUNNER_STATUS_TOKEN --org $Org --visibility all"
Write-Host '  When unset or if the runner is offline, workflows fall back to ubuntu-latest.'
Write-Host ''
