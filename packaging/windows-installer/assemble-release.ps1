# -*- coding: utf-8 -*-
<#
.SYNOPSIS
    Assemble the Turboism Windows installer and release artifacts natively on Windows.
.DESCRIPTION
    Mirrors packaging/windows-installer/assemble-release.sh without requiring bash or WSL.
    Reuses the embedded Python payload generators from assemble-release.sh as the single source of truth.
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [string]$Version = "",
    [switch]$SkipGradle,
    [switch]$SkipNsis,
    [switch]$InstallerOnly,
    [switch]$WithInventory,
    [string]$BootstrapReceiptDir = $env:TURBOISM_BOOTSTRAP_RECEIPT_DIR,
    [string]$MakensisPath = "",
    [switch]$Launch
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

Set-Variable -Name SCRIPT_DIR -Option Constant -Value $PSScriptRoot
Set-Variable -Name REPO_ROOT -Option Constant -Value (Resolve-Path (Join-Path $SCRIPT_DIR "..\..")).Path
Set-Variable -Name ASSEMBLE_SH_PATH -Option Constant -Value (Join-Path $SCRIPT_DIR "assemble-release.sh")
Set-Variable -Name STAGE_DIR -Option Constant -Value (Join-Path $REPO_ROOT "build\windows-installer\staging")
Set-Variable -Name DIST_DIR -Option Constant -Value (Join-Path $REPO_ROOT "build\windows-installer\dist")
Set-Variable -Name GENERATED_DIR -Option Constant -Value (Join-Path $REPO_ROOT "build\windows-installer\generated")
Set-Variable -Name RELEASE_PLUGINS_PATH -Option Constant -Value (Join-Path $REPO_ROOT "packaging\release-plugins.txt")
Set-Variable -Name FORBIDDEN_JARS_PATH -Option Constant -Value (Join-Path $REPO_ROOT "packaging\forbidden-cubism-jars.txt")
Set-Variable -Name PLUGIN_SECTIONS_PATH -Option Constant -Value (Join-Path $SCRIPT_DIR "plugin-sections.nsh")
Set-Variable -Name LICENSE_PATH -Option Constant -Value (Join-Path $REPO_ROOT "LICENSE")
Set-Variable -Name EULA_SOURCE_DIR -Option Constant -Value (Join-Path $REPO_ROOT "packaging\eula")
Set-Variable -Name ICON_PATH -Option Constant -Value (Join-Path $SCRIPT_DIR "assets\turboism.ico")
Set-Variable -Name EULA_LOCALES -Option Constant -Value @("en", "zh-Hans", "ja", "ko")
Set-Variable -Name GRADLEW_BAT -Option Constant -Value (Join-Path $REPO_ROOT "gradlew.bat")
Set-Variable -Name COMMON_JAVA_GRADLE_PATH -Option Constant -Value (Join-Path $REPO_ROOT "gradle\common-java.gradle.kts")
Set-Variable -Name FRAMEWORK_VERSION_PATTERN -Option Constant -Value 'turboismFrameworkVersion"\]\s*=\s*"([^"]+)"'
Set-Variable -Name UTF8_BOM_BYTES -Option Constant -Value ([byte[]]@(0xEF, 0xBB, 0xBF))
Set-Variable -Name VERSION_NUMERIC_PATTERN -Option Constant -Value '^([0-9]+)\.([0-9]+)\.([0-9]+)(?:\.([0-9]+))?$'
Set-Variable -Name VERSION_PRERELEASE_PATTERN -Option Constant -Value '^([0-9]+)\.([0-9]+)\.([0-9]+)-(?:0\.nightly\.[1-9][0-9]*|(?:alpha|beta|rc)\.(?:0|[1-9][0-9]*))$'
Set-Variable -Name PYTHON_BLOCK_DELIMITER -Option Constant -Value "<<'PYEOF'"
Set-Variable -Name PYTHON_BLOCK_TERMINATOR -Option Constant -Value "PYEOF"
Set-Variable -Name EXPECTED_PYTHON_BLOCK_COUNT -Option Constant -Value 2
Set-Variable -Name MAKENSIS_EXE_NAME -Option Constant -Value "makensis.exe"

# Locate a native Windows makensis.exe from explicit configuration or common install directories.
function Resolve-MakensisExecutable {
    param([string]$ExplicitPath)

    if (-not [string]::IsNullOrWhiteSpace($ExplicitPath)) {
        if (-not (Test-Path -LiteralPath $ExplicitPath -PathType Leaf)) {
            throw "Specified makensis executable does not exist: $ExplicitPath"
        }
        return (Resolve-Path -LiteralPath $ExplicitPath).Path
    }

    if (-not [string]::IsNullOrWhiteSpace($env:MAKENSIS) -and (Test-Path -LiteralPath $env:MAKENSIS -PathType Leaf)) {
        return (Resolve-Path -LiteralPath $env:MAKENSIS).Path
    }

    $command = Get-Command $MAKENSIS_EXE_NAME -ErrorAction SilentlyContinue
    if ($null -ne $command -and (Test-Path -LiteralPath $command.Source -PathType Leaf)) {
        return $command.Source
    }

    $staticCandidates = [System.Collections.Generic.List[string]]::new()
    if (-not [string]::IsNullOrWhiteSpace($env:NSIS_HOME)) {
        [void]$staticCandidates.Add((Join-Path $env:NSIS_HOME $MAKENSIS_EXE_NAME))
    }
    foreach ($specialFolder in @("ProgramFilesX86", "ProgramFiles")) {
        $folderPath = [Environment]::GetFolderPath($specialFolder)
        if (-not [string]::IsNullOrWhiteSpace($folderPath)) {
            [void]$staticCandidates.Add((Join-Path $folderPath "NSIS\$MAKENSIS_EXE_NAME"))
        }
    }
    if (-not [string]::IsNullOrWhiteSpace($env:LOCALAPPDATA)) {
        [void]$staticCandidates.Add((Join-Path $env:LOCALAPPDATA "Programs\NSIS\$MAKENSIS_EXE_NAME"))
    }
    foreach ($candidate in $staticCandidates) {
        if (-not [string]::IsNullOrWhiteSpace($candidate) -and (Test-Path -LiteralPath $candidate -PathType Leaf)) {
            return (Resolve-Path -LiteralPath $candidate).Path
        }
    }

    throw "makensis.exe not found. Add NSIS to PATH, set MAKENSIS or NSIS_HOME, or pass -MakensisPath <path>."
}

# Locate Python 3 executable on Windows for running the canonical release payload generators.
function Resolve-PythonCommand {
    foreach ($name in @("python.exe", "python3.exe")) {
        $cmd = Get-Command $name -ErrorAction SilentlyContinue
        if ($null -ne $cmd -and (Test-Path -LiteralPath $cmd.Source -PathType Leaf)) {
            return @{ FilePath = $cmd.Source; PrefixArgs = @() }
        }
    }
    $pyLauncher = Get-Command "py.exe" -ErrorAction SilentlyContinue
    if ($null -ne $pyLauncher -and (Test-Path -LiteralPath $pyLauncher.Source -PathType Leaf)) {
        return @{ FilePath = $pyLauncher.Source; PrefixArgs = @("-3") }
    }
    throw "Python 3 executable not found on PATH."
}

# Extract the canonical plugin-section generator and ZIP builder from assemble-release.sh.
function Get-ReleaseScriptPythonBlocks {
    param([string]$ShellScriptPath)

    $text = [System.IO.File]::ReadAllText($ShellScriptPath, [System.Text.Encoding]::UTF8).Replace("`r`n", "`n")
    $marker = "$PYTHON_BLOCK_DELIMITER`n"
    $parts = $text -split [regex]::Escape($marker)
    $blocks = [System.Collections.Generic.List[string]]::new()
    for ($index = 1; $index -lt $parts.Length; $index++) {
        $terminatorIndex = $parts[$index].IndexOf("`n$PYTHON_BLOCK_TERMINATOR")
        if ($terminatorIndex -lt 0) {
            throw "Malformed Python heredoc block in $ShellScriptPath"
        }
        [void]$blocks.Add($parts[$index].Substring(0, $terminatorIndex))
    }
    if ($blocks.Count -ne $EXPECTED_PYTHON_BLOCK_COUNT) {
        throw "Expected $EXPECTED_PYTHON_BLOCK_COUNT Python blocks in $ShellScriptPath, found $($blocks.Count)"
    }
    return ,$blocks.ToArray()
}

# Invoke a Python source block via temporary UTF-8 file to avoid Windows stdin encoding issues.
function Invoke-PythonScriptBlock {
    param(
        [hashtable]$Python,
        [string]$Source,
        [string[]]$Arguments
    )

    $tempScript = Join-Path $GENERATED_DIR ("assemble-" + [guid]::NewGuid().ToString("N") + ".py")
    try {
        [System.IO.File]::WriteAllText($tempScript, $Source, [System.Text.UTF8Encoding]::new($false))
        $allArgs = @($Python.PrefixArgs) + @($tempScript) + @($Arguments)
        & $Python.FilePath @allArgs
        if ($LASTEXITCODE -ne 0) {
            throw "Python generator exited with code $LASTEXITCODE"
        }
    }
    finally {
        if (Test-Path -LiteralPath $tempScript) {
            Remove-Item -LiteralPath $tempScript -Force -ErrorAction SilentlyContinue
        }
    }
}

# Derive the four-part numeric Windows VIProductVersion from the release string.
function ConvertTo-NsisNumericVersion {
    param([string]$ReleaseVersion)

    if ($ReleaseVersion -match $VERSION_NUMERIC_PATTERN) {
        $fourth = if ($Matches[4]) { $Matches[4] } else { "0" }
        return "$($Matches[1]).$($Matches[2]).$($Matches[3]).$fourth"
    }
    if ($ReleaseVersion -match $VERSION_PRERELEASE_PATTERN) {
        return "$($Matches[1]).$($Matches[2]).$($Matches[3]).0"
    }
    throw "Unsupported installer version format: $ReleaseVersion"
}

# Write a lowercase sha256sum-compatible sidecar referencing only the bare file name.
function Write-Sha256Sidecar {
    param([string]$ArtifactPath)

    $hash = (Get-FileHash -LiteralPath $ArtifactPath -Algorithm SHA256).Hash.ToLowerInvariant()
    $name = [System.IO.Path]::GetFileName($ArtifactPath)
    $sidecarPath = "$ArtifactPath.sha256"
    [System.IO.File]::WriteAllText($sidecarPath, "$hash  $name`n", [System.Text.UTF8Encoding]::new($false))
}

# Validate and copy signed bootstrap receipt documents into the generated staging folder.
function Resolve-BootstrapReceiptBundle {
    param(
        [string]$SourceDir,
        [string]$ReleaseVersion
    )

    if ([string]::IsNullOrWhiteSpace($SourceDir)) { return "" }
    if (-not (Test-Path -LiteralPath $SourceDir -PathType Container)) {
        throw "Bootstrap receipt directory does not exist: $SourceDir"
    }
    $bundleDir = Join-Path $GENERATED_DIR "bootstrap-receipt"
    [void][System.IO.Directory]::CreateDirectory($bundleDir)
    $plainManifest = Join-Path $SourceDir "manifest.json"
    $plainSig = Join-Path $SourceDir "manifest.json.sig"
    $versionedManifest = Join-Path $SourceDir "turboism-$ReleaseVersion-manifest.json"
    $versionedSig = Join-Path $SourceDir "turboism-$ReleaseVersion-manifest.json.sig"
    if ((Test-Path -LiteralPath $plainManifest -PathType Leaf) -and (Test-Path -LiteralPath $plainSig -PathType Leaf)) {
        Copy-Item -LiteralPath $plainManifest -Destination (Join-Path $bundleDir "manifest.json") -Force
        Copy-Item -LiteralPath $plainSig -Destination (Join-Path $bundleDir "manifest.json.sig") -Force
    }
    elseif ((Test-Path -LiteralPath $versionedManifest -PathType Leaf) -and (Test-Path -LiteralPath $versionedSig -PathType Leaf)) {
        Copy-Item -LiteralPath $versionedManifest -Destination (Join-Path $bundleDir "manifest.json") -Force
        Copy-Item -LiteralPath $versionedSig -Destination (Join-Path $bundleDir "manifest.json.sig") -Force
    }
    else {
        throw "Bootstrap receipt directory is missing manifest.json and manifest.json.sig: $SourceDir"
    }
    return $bundleDir
}

# Build a BOM-prefixed copy of each EULA text so NSIS LicenseLangString decodes UTF-8 reliably.
function Write-BomEulaCopies {
    param([string]$TargetDir)

    [void][System.IO.Directory]::CreateDirectory($TargetDir)
    foreach ($locale in $EULA_LOCALES) {
        $src = Join-Path $EULA_SOURCE_DIR "EULA.$locale.txt"
        $dst = Join-Path $TargetDir "EULA.$locale.txt"
        $rawBytes = [System.IO.File]::ReadAllBytes($src)
        $combined = New-Object byte[] ($UTF8_BOM_BYTES.Length + $rawBytes.Length)
        [System.Buffer]::BlockCopy($UTF8_BOM_BYTES, 0, $combined, 0, $UTF8_BOM_BYTES.Length)
        [System.Buffer]::BlockCopy($rawBytes, 0, $combined, $UTF8_BOM_BYTES.Length, $rawBytes.Length)
        [System.IO.File]::WriteAllBytes($dst, $combined)
    }
}

# Derive default installer version from gradle/common-java.gradle.kts when -Version is omitted.
function Resolve-DefaultInstallerVersion {
    if (-not (Test-Path -LiteralPath $COMMON_JAVA_GRADLE_PATH -PathType Leaf)) {
        throw "Version parameter is required because $COMMON_JAVA_GRADLE_PATH was not found."
    }
    $content = [System.IO.File]::ReadAllText($COMMON_JAVA_GRADLE_PATH, [System.Text.Encoding]::UTF8)
    $match = [regex]::Match($content, $FRAMEWORK_VERSION_PATTERN)
    if (-not $match.Success) {
        throw "Could not parse turboismFrameworkVersion from $COMMON_JAVA_GRADLE_PATH; pass -Version explicitly."
    }
    return $match.Groups[1].Value
}

if ([string]::IsNullOrWhiteSpace($Version)) {
    $Version = Resolve-DefaultInstallerVersion
    Write-Host "[assemble] Using default framework version: $Version"
}

$python = Resolve-PythonCommand
$makensisExe = if (-not $SkipNsis) { Resolve-MakensisExecutable -ExplicitPath $MakensisPath } else { "" }
$verNumeric = if (-not $SkipNsis) { ConvertTo-NsisNumericVersion -ReleaseVersion $Version } else { "" }

Push-Location $REPO_ROOT
try {
    if ($SkipGradle) {
        Write-Host "[assemble] -SkipGradle: reusing existing staging payload"
    }
    else {
        $gradleTasks = [System.Collections.Generic.List[string]]::new()
        [void]$gradleTasks.Add("stageInstallerPayload")
        if (-not $InstallerOnly) {
            [void]$gradleTasks.Add(":event-processor:jar")
        }
        if ($WithInventory) {
            [void]$gradleTasks.Add("writeFrameworkPayloadInventory")
        }
        $gradleArgs = @($gradleTasks) + @("-PinstallerVersion=$Version", "-PturboismRelease=true", "--console=plain")
        if ([string]::IsNullOrWhiteSpace($env:TURBOISM_BUILD_VERSION)) {
            $gradleArgs += "-PturboismVersion=$Version"
        }
        Write-Host ("[assemble] gradle: " + ($gradleTasks -join " "))
        & $GRADLEW_BAT @gradleArgs
        if ($LASTEXITCODE -ne 0) {
            throw "Gradle staging failed with exit code $LASTEXITCODE"
        }
    }

    if (-not (Test-Path -LiteralPath (Join-Path $STAGE_DIR "turboism-agent.jar") -PathType Leaf) -or
        -not (Test-Path -LiteralPath (Join-Path $STAGE_DIR "plugins") -PathType Container)) {
        throw "Staged payload is incomplete at $STAGE_DIR"
    }

    [void][System.IO.Directory]::CreateDirectory($DIST_DIR)
    [void][System.IO.Directory]::CreateDirectory($GENERATED_DIR)

    foreach ($oldArtifact in @(Get-ChildItem -LiteralPath $DIST_DIR -File -ErrorAction SilentlyContinue)) {
        Remove-Item -LiteralPath $oldArtifact.FullName -Force
    }

    $pythonBlocks = Get-ReleaseScriptPythonBlocks -ShellScriptPath $ASSEMBLE_SH_PATH
    Invoke-PythonScriptBlock -Python $python -Source $pythonBlocks[0] -Arguments @(
        $STAGE_DIR,
        $PLUGIN_SECTIONS_PATH,
        $RELEASE_PLUGINS_PATH,
        $GENERATED_DIR
    )

    $bootstrapBundleDir = Resolve-BootstrapReceiptBundle -SourceDir $BootstrapReceiptDir -ReleaseVersion $Version

    if (-not $InstallerOnly) {
        $zipPath = Join-Path $DIST_DIR "turboism-$Version.zip"
        Invoke-PythonScriptBlock -Python $python -Source $pythonBlocks[1] -Arguments @(
            $STAGE_DIR,
            $zipPath,
            $Version,
            $bootstrapBundleDir,
            $FORBIDDEN_JARS_PATH
        )
        Write-Sha256Sidecar -ArtifactPath $zipPath

        $sdkJars = @(Get-ChildItem -LiteralPath (Join-Path $STAGE_DIR "graal\lib") -Filter "sdk-*.jar" -File -ErrorAction SilentlyContinue)
        if ($sdkJars.Count -ne 1 -or $sdkJars[0].Name -cne "sdk-$Version.jar") {
            throw "Expected single staged SDK JAR sdk-$Version.jar under $STAGE_DIR\graal\lib"
        }
        $sdkDest = Join-Path $DIST_DIR "turboism-sdk-$Version.jar"
        Copy-Item -LiteralPath $sdkJars[0].FullName -Destination $sdkDest -Force
        Write-Sha256Sidecar -ArtifactPath $sdkDest
    }

    $installerExe = Join-Path $DIST_DIR "TurboismInstaller-$Version.exe"
    if ($SkipNsis) {
        Write-Host "[assemble] -SkipNsis: skipping makensis"
    }
    else {
        $eulaGeneratedDir = Join-Path $GENERATED_DIR "eula"
        Write-BomEulaCopies -TargetDir $eulaGeneratedDir
        $nsisArgs = [System.Collections.Generic.List[string]]::new()
        foreach ($arg in @(
            "-WX",
            "-DVER=$Version",
            "-DVER_NUMERIC=$verNumeric",
            "-DSTAGING_DIR=$STAGE_DIR",
            "-DGENERATED_DIR=$GENERATED_DIR",
            "-DOUT_DIR=$DIST_DIR",
            "-DLICENSE_FILE=$LICENSE_PATH",
            "-DEULA_DIR=$eulaGeneratedDir",
            "-DICON_FILE=$ICON_PATH"
        )) {
            [void]$nsisArgs.Add($arg)
        }
        if (-not [string]::IsNullOrWhiteSpace($bootstrapBundleDir)) {
            [void]$nsisArgs.Add("-DBOOTSTRAP_RECEIPT_DIR=$bootstrapBundleDir")
        }
        [void]$nsisArgs.Add((Join-Path $GENERATED_DIR "installer.nsi"))
        Write-Host "[assemble] makensis: $makensisExe (VIProductVersion=$verNumeric)"
        & $makensisExe @nsisArgs
        if ($LASTEXITCODE -ne 0) {
            throw "makensis failed with exit code $LASTEXITCODE"
        }
        Write-Sha256Sidecar -ArtifactPath $installerExe
    }

    Write-Host ""
    Write-Host "[assemble] Artifacts:"
    foreach ($artifact in @(Get-ChildItem -LiteralPath $DIST_DIR -File | Sort-Object Name)) {
        Write-Host ("  {0} ({1} bytes)" -f $artifact.Name, $artifact.Length)
    }
    Write-Host "[assemble] staging: $STAGE_DIR"

    if ($Launch) {
        if (-not (Test-Path -LiteralPath $installerExe -PathType Leaf)) {
            throw "Installer executable not found to launch: $installerExe"
        }
        Write-Host "[assemble] Launching installer: $installerExe"
        Start-Process -FilePath $installerExe
    }
}
finally {
    Pop-Location
}
