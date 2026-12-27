[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$CandidateDir,

    [Parameter(Mandatory = $true)]
    [string]$Version,

    [Parameter(Mandatory = $true)]
    [ValidateSet("stable", "beta", "nightly")]
    [string]$Channel,

    [string]$PreviousInstallerPath = "",

    [Parameter(Mandatory = $true)]
    [string]$JavaPath,

    [Parameter(Mandatory = $true)]
    [string]$ReleasePluginsPath,

    [Parameter(Mandatory = $true)]
    [string]$WorkRoot
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$INSTALLER_SILENT_FLAG = "/S"
$HELPER_MAIN_CLASS = "dev.turboism.update.FrameworkUpdateHelper"
$PENDING_TASK_FORMAT = "turboism-framework-pending-v1"
$PENDING_TASK_FILE = "pending.json"
$RECEIPT_RELATIVE_PATH = "state\runtime\update\installed-receipt.json"
$HELPER_WORK_RELATIVE_PATH = "state\runtime\update\helper"

function Get-FileSha256 {
    param([Parameter(Mandatory = $true)][string]$Path)

    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $stream = [System.IO.File]::OpenRead($Path)
        try {
            $bytes = $sha.ComputeHash($stream)
            return ([System.BitConverter]::ToString($bytes) -replace '-', '').ToLowerInvariant()
        }
        finally {
            $stream.Dispose()
        }
    }
    finally {
        $sha.Dispose()
    }
}

function Assert-Condition {
    param(
        [Parameter(Mandatory = $true)][bool]$Condition,
        [Parameter(Mandatory = $true)][string]$Message
    )

    if (-not $Condition) {
        throw "RELEASE_GATE_FAILED: $Message"
    }
}

function Invoke-SilentInstaller {
    param(
        [Parameter(Mandatory = $true)][string]$InstallerPath,
        [Parameter(Mandatory = $true)][string]$InstallDir
    )

    Assert-Condition (Test-Path -LiteralPath $InstallerPath -PathType Leaf) "Installer not found: $InstallerPath"
    $fullInstallDir = [System.IO.Path]::GetFullPath($InstallDir)
    # NSIS requires /D=<dir> to be the last unquoted argument.
    $process = Start-Process -FilePath $InstallerPath -ArgumentList "$INSTALLER_SILENT_FLAG /D=$fullInstallDir" -Wait -PassThru
    Assert-Condition ($process.ExitCode -eq 0) "Installer '$InstallerPath' exited with code $($process.ExitCode) for target '$fullInstallDir'."
}

function Read-ReleasePluginModules {
    param([Parameter(Mandatory = $true)][string]$Path)

    Assert-Condition (Test-Path -LiteralPath $Path -PathType Leaf) "Release plugins manifest not found: $Path"
    $modules = @()
    foreach ($rawLine in Get-Content -LiteralPath $Path -Encoding UTF8) {
        $line = $rawLine.Trim()
        if ([string]::IsNullOrWhiteSpace($line) -or $line.StartsWith("#")) {
            continue
        }
        $modules += $line.Split(@(':', '/'))[-1]
    }
    Assert-Condition ($modules.Count -gt 0) "Release plugins manifest is empty: $Path"
    return $modules
}

function Verify-InstalledPayload {
    param(
        [Parameter(Mandatory = $true)][string]$InstallDir,
        [Parameter(Mandatory = $true)][string]$StagingDir,
        [Parameter(Mandatory = $true)][string]$ExpectedVersion,
        [Parameter(Mandatory = $true)][string]$ExpectedChannel,
        [Parameter(Mandatory = $true)][string[]]$PluginModules
    )

    $buildFile = Join-Path $InstallDir "installed-build.json"
    Assert-Condition (Test-Path -LiteralPath $buildFile -PathType Leaf) "Missing installed-build.json in $InstallDir"
    $buildInfo = Get-Content -LiteralPath $buildFile -Raw -Encoding UTF8 | ConvertFrom-Json
    Assert-Condition ($buildInfo.version -eq $ExpectedVersion) "Expected version '$ExpectedVersion', got '$($buildInfo.version)' in $buildFile"
    Assert-Condition ($buildInfo.variant -eq "full") "Expected variant 'full', got '$($buildInfo.variant)' in $buildFile"

    $bootstrapManifest = Join-Path $InstallDir "bootstrap\manifest.json"
    if (Test-Path -LiteralPath $bootstrapManifest -PathType Leaf) {
        $manifestInfo = Get-Content -LiteralPath $bootstrapManifest -Raw -Encoding UTF8 | ConvertFrom-Json
        Assert-Condition ($manifestInfo.channel -eq $ExpectedChannel) "Expected channel '$ExpectedChannel', got '$($manifestInfo.channel)' in $bootstrapManifest"
        Assert-Condition ($manifestInfo.version -eq $ExpectedVersion) "Expected version '$ExpectedVersion', got '$($manifestInfo.version)' in $bootstrapManifest"
    }

    $expectedAgentHash = Get-FileSha256 (Join-Path $StagingDir "turboism-agent.jar")
    $installedAgent = Join-Path $InstallDir "turboism-agent.jar"
    Assert-Condition (Test-Path -LiteralPath $installedAgent -PathType Leaf) "Missing turboism-agent.jar in $InstallDir"
    $actualAgentHash = Get-FileSha256 $installedAgent
    Assert-Condition ($actualAgentHash -eq $expectedAgentHash) "Agent JAR SHA-256 mismatch in $InstallDir"

    foreach ($module in $PluginModules) {
        $stagedPlugin = Join-Path $StagingDir ("plugins\$module.jar")
        $installedPlugin = Join-Path $InstallDir ("plugins\$module.jar")
        Assert-Condition (Test-Path -LiteralPath $installedPlugin -PathType Leaf) "Missing bundled plugin '$module.jar' in $InstallDir"
        Assert-Condition ((Get-FileSha256 $installedPlugin) -eq (Get-FileSha256 $stagedPlugin)) "Plugin '$module.jar' SHA-256 mismatch in $InstallDir"
    }
}

function Initialize-InstallationReceipt {
    param(
        [Parameter(Mandatory = $true)][string]$InstallDir,
        [Parameter(Mandatory = $true)][string]$JavaExecutable
    )

    $bootstrapManifest = Join-Path $InstallDir "bootstrap\manifest.json"
    Assert-Condition (Test-Path -LiteralPath $bootstrapManifest -PathType Leaf) "Missing signed bootstrap manifest in $InstallDir"
    $bootstrapScript = Join-Path $InstallDir "bootstrap-receipt.ps1"
    Assert-Condition (Test-Path -LiteralPath $bootstrapScript -PathType Leaf) "Missing bootstrap-receipt.ps1 in $InstallDir"
    & $bootstrapScript -Home $InstallDir -JavaPath $JavaExecutable -Strict
    Assert-Condition ($LASTEXITCODE -eq 0) "bootstrap-receipt.ps1 failed for $InstallDir with exit code $LASTEXITCODE"
    $receiptPath = Join-Path $InstallDir $RECEIPT_RELATIVE_PATH
    Assert-Condition (Test-Path -LiteralPath $receiptPath -PathType Leaf) "Receipt was not initialized at $receiptPath"
}

$candidateRoot = [System.IO.Path]::GetFullPath($CandidateDir)
$stagingDir = Join-Path $candidateRoot "windows-installer\staging"
$distDir = Join-Path $candidateRoot "windows-installer\dist"
$candidateInstaller = Join-Path $distDir ("TurboismInstaller-$Version.exe")
$frameworkUpdateDir = Join-Path $candidateRoot "release-orchestrator\framework-update"
$workBase = [System.IO.Path]::GetFullPath($WorkRoot)
New-Item -ItemType Directory -Path $workBase -Force | Out-Null

Assert-Condition (Test-Path -LiteralPath $JavaPath -PathType Leaf) "Java executable not found: $JavaPath"
$pluginModules = Read-ReleasePluginModules -Path $ReleasePluginsPath

# 1. Verify clean full installation of the new release candidate installer.
Write-Host "[verify-release] 1/3 Clean full install: $candidateInstaller"
$cleanDir = Join-Path $workBase "clean-install"
Invoke-SilentInstaller -InstallerPath $candidateInstaller -InstallDir $cleanDir
Verify-InstalledPayload -InstallDir $cleanDir -StagingDir $stagingDir -ExpectedVersion $Version -ExpectedChannel $Channel -PluginModules $pluginModules
if (Test-Path -LiteralPath (Join-Path $cleanDir "bootstrap\manifest.json") -PathType Leaf) {
    Initialize-InstallationReceipt -InstallDir $cleanDir -JavaExecutable $JavaPath
}
Write-Host "[verify-release] PASS: clean full install verified ($($pluginModules.Count) bundled plugins)."

if ([string]::IsNullOrWhiteSpace($PreviousInstallerPath)) {
    Write-Host "[verify-release] No previous installer supplied; skipping upgrade and self-update gates."
    exit 0
}

$previousInstaller = [System.IO.Path]::GetFullPath($PreviousInstallerPath)
Assert-Condition (Test-Path -LiteralPath $previousInstaller -PathType Leaf) "Previous installer not found: $previousInstaller"

# 2. Verify full installer upgrade from the previous published release to the new candidate.
Write-Host "[verify-release] 2/3 Upgrade install: $previousInstaller -> $candidateInstaller"
$upgradeDir = Join-Path $workBase "upgrade-install"
Invoke-SilentInstaller -InstallerPath $previousInstaller -InstallDir $upgradeDir
Assert-Condition (Test-Path -LiteralPath (Join-Path $upgradeDir "installed-build.json") -PathType Leaf) "Previous release did not install cleanly into $upgradeDir"
Invoke-SilentInstaller -InstallerPath $candidateInstaller -InstallDir $upgradeDir
Verify-InstalledPayload -InstallDir $upgradeDir -StagingDir $stagingDir -ExpectedVersion $Version -ExpectedChannel $Channel -PluginModules $pluginModules
Write-Host "[verify-release] PASS: installer upgrade from previous release verified."

# 3. Verify real self-update from the previous published release using its own FrameworkUpdateHelper.
$signedManifest = Join-Path $cleanDir "bootstrap\manifest.json"
$signedManifestSig = Join-Path $cleanDir "bootstrap\manifest.json.sig"
Assert-Condition (Test-Path -LiteralPath $signedManifest -PathType Leaf) "Missing signed candidate manifest: $signedManifest"
Assert-Condition (Test-Path -LiteralPath $signedManifestSig -PathType Leaf) "Missing signed candidate manifest signature: $signedManifestSig"

Write-Host "[verify-release] 3/3 Self-update from previous release -> $Version"
$selfUpdateDir = Join-Path $workBase "self-update-install"
Invoke-SilentInstaller -InstallerPath $previousInstaller -InstallDir $selfUpdateDir
if ($Channel -eq "nightly" -and -not (Test-Path -LiteralPath (Join-Path $selfUpdateDir "bootstrap\manifest.json") -PathType Leaf)) {
    Write-Host "::warning::Previous Nightly installer predates signed self-update documents; skipping step 3/3 for this transition."
    exit 0
}
Initialize-InstallationReceipt -InstallDir $selfUpdateDir -JavaExecutable $JavaPath

$stageDir = Join-Path $workBase "self-update-stage"
$stageFilesDir = Join-Path $stageDir "files"
New-Item -ItemType Directory -Path $stageFilesDir -Force | Out-Null
Copy-Item -LiteralPath $signedManifest -Destination (Join-Path $stageDir "manifest.json") -Force
Copy-Item -LiteralPath $signedManifestSig -Destination (Join-Path $stageDir "manifest.json.sig") -Force

$manifestJson = Get-Content -LiteralPath $signedManifest -Raw -Encoding UTF8 | ConvertFrom-Json
foreach ($entry in $manifestJson.entries) {
    $relativeWin = $entry.relativePath -replace '/', '\'
    $sourceFile = Join-Path $stagingDir $relativeWin
    if (-not (Test-Path -LiteralPath $sourceFile -PathType Leaf)) {
        $sourceFile = Join-Path $cleanDir $relativeWin
    }
    $stagedFile = Join-Path $stageFilesDir $relativeWin
    Assert-Condition (Test-Path -LiteralPath $sourceFile -PathType Leaf) "Staged candidate file missing for manifest entry '$($entry.relativePath)'"
    New-Item -ItemType Directory -Path (Split-Path -Parent $stagedFile) -Force | Out-Null
    Copy-Item -LiteralPath $sourceFile -Destination $stagedFile -Force
    Assert-Condition ((Get-FileSha256 $stagedFile) -eq $entry.sha256) "Staged file SHA-256 mismatch for '$($entry.relativePath)'"
}

$helperWorkDir = Join-Path $selfUpdateDir $HELPER_WORK_RELATIVE_PATH
New-Item -ItemType Directory -Path $helperWorkDir -Force | Out-Null
$pendingPayload = [ordered]@{
    format = $PENDING_TASK_FORMAT
    root = $selfUpdateDir
    stage = $stageDir
    version = $Version
    created = [DateTimeOffset]::UtcNow.ToString("O")
} | ConvertTo-Json -Depth 4
[System.IO.File]::WriteAllText(
    (Join-Path $helperWorkDir $PENDING_TASK_FILE),
    $pendingPayload + "`n",
    [System.Text.UTF8Encoding]::new($false)
)

$previousAgentJar = Join-Path $selfUpdateDir "turboism-agent.jar"
$retainedHelperJar = Join-Path $workBase "previous-helper-agent.jar"
Copy-Item -LiteralPath $previousAgentJar -Destination $retainedHelperJar -Force
$helperArgs = @(
    "-cp", $retainedHelperJar,
    $HELPER_MAIN_CLASS,
    "--root", $selfUpdateDir,
    "--work", $helperWorkDir,
    "--prepare-launch", "$PID"
)
$helperOutput = & $JavaPath @helperArgs 2>&1
$helperExit = $LASTEXITCODE
if ($helperOutput) {
    $helperOutput | ForEach-Object { Write-Host "[helper] $_" }
}
Assert-Condition ($helperExit -eq 0) "Previous release FrameworkUpdateHelper failed with exit code $helperExit"

foreach ($entry in $manifestJson.entries) {
    $relativeWin = $entry.relativePath -replace '/', '\'
    $appliedFile = Join-Path $selfUpdateDir $relativeWin
    Assert-Condition (Test-Path -LiteralPath $appliedFile -PathType Leaf) "Self-update did not write '$($entry.relativePath)'"
    $actualHash = Get-FileSha256 $appliedFile
    Assert-Condition ($actualHash -eq $entry.sha256) "Self-update SHA-256 mismatch for '$($entry.relativePath)': expected $($entry.sha256), got $actualHash"
}
Assert-Condition (-not (Test-Path -LiteralPath (Join-Path $helperWorkDir $PENDING_TASK_FILE))) "Pending self-update task was not consumed after apply."
Write-Host "[verify-release] PASS: self-update from previous release verified ($($manifestJson.entries.Count) manifest entries applied)."
