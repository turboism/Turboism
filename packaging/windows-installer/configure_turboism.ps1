# -*- coding: utf-8 -*-
[CmdletBinding()]
param(
    [Alias("Home")]
    [string]$HomePath = "",
    [string]$InstalledHome = "",
    [switch]$Cleanup,
    [switch]$RetirePlugins,
    [switch]$IntegrateBat,
    [switch]$DisableBat,
    [switch]$EnableShortcuts,
    [switch]$DisableShortcuts,
    [switch]$InitializeSelection,
    [switch]$RefreshReceipt,
    [switch]$SkipReceipt,
    [switch]$ResetUpdateState,
    [switch]$MigrateConfig,
    [switch]$ApplyInstallerSelection,
    [switch]$InitializeReceipt,
    [string]$ReceiptStage = "",
    [string]$ReceiptJava = "",
    [string]$BundledPluginIds = "",
    [string]$DisabledPluginIds = "",
    [string]$BundledPluginIdsFile = "",
    [string]$DisabledPluginIdsFile = "",
    [string]$Variant = "full",
    [switch]$Elevated,
    [long]$OwnerHwnd = 0,
    [string]$InstallerDiscoveryOutput = "",
    [string]$InstallerImportRequest = "",
    [int]$InstallerLanguage = 0,
    [switch]$InstallerDiscoveryWorker,
    [string]$InstallerDiscoverySnapshot = "",
    [string]$InstallerDiscoverySnapshotSha256 = "",
    [string]$InstallerSelectedIndicesFile = ""
)

# Turboism WinForms configurator: plugin selection, bounded Cubism selection,
# and explicit shortcut/BAT launch integration. Official BAT files are edited
# only through the separately selected, hash-guarded integration mode.
$ErrorActionPreference = "Stop"
$scriptPath = $MyInvocation.MyCommand.Path
$scriptDir = Split-Path -Parent $scriptPath
. (Join-Path $scriptDir "cubism-launch-common.ps1")

if (-not [string]::IsNullOrWhiteSpace($HomePath)) { $turboismHome = $HomePath.TrimEnd('\', '/') }
elseif (-not [string]::IsNullOrWhiteSpace($env:TURBOISM_HOME)) { $turboismHome = $env:TURBOISM_HOME.TrimEnd('\', '/') }
else { $turboismHome = $scriptDir }
if (-not (Test-CubismNormalDirectory $turboismHome)) { throw "Turboism home does not exist: $turboismHome" }
if ($InstallerLanguage -gt 0) {
    [Threading.Thread]::CurrentThread.CurrentUICulture = [Globalization.CultureInfo]::GetCultureInfo($InstallerLanguage)
}
if (-not [string]::IsNullOrWhiteSpace($InstallerDiscoveryOutput)) {
    $installedTurboismHome = if (-not [string]::IsNullOrWhiteSpace($InstalledHome)) { $InstalledHome.TrimEnd('\', '/') } else { $turboismHome }
    if ($InstallerDiscoveryWorker) {
        try {
            if (-not [string]::IsNullOrWhiteSpace($InstallerImportRequest)) {
                if (-not (Test-CubismNormalFile $InstallerImportRequest) -or (Get-Item -LiteralPath $InstallerImportRequest).Length -gt 8192) {
                    throw "invalid installer import request"
                }
                $importRoot = [IO.File]::ReadAllText($InstallerImportRequest, [Text.Encoding]::Unicode)
                Write-CubismInstallerImportReport -TurboismHome $turboismHome -InstalledTurboismHome $installedTurboismHome -OutputPath $InstallerDiscoveryOutput -Root $importRoot -PreviousSnapshot $InstallerDiscoverySnapshot -PreviousSnapshotSha256 $InstallerDiscoverySnapshotSha256 | Out-Null
            }
            else {
                Write-CubismInstallerDiscoveryReport `
                    -TurboismHome $turboismHome `
                    -InstalledTurboismHome $installedTurboismHome `
                    -OutputPath $InstallerDiscoveryOutput | Out-Null
            }
            exit 0
        }
        catch {
            Write-Error $_.Exception.Message
            exit 1
        }
    }

    $discoveryProcess = $null
    try {
        $powershell = Join-Path $PSHOME "powershell.exe"
        if (-not (Test-CubismNormalFile $powershell)) { $powershell = (Get-Process -Id $PID).Path }
        $info = [System.Diagnostics.ProcessStartInfo]::new()
        $info.FileName = $powershell
        $info.Arguments = '-NoProfile -NonInteractive -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -InstallerDiscoveryOutput "{2}" -InstallerDiscoveryWorker' -f $scriptPath, $turboismHome, $InstallerDiscoveryOutput
        if (-not [string]::IsNullOrWhiteSpace($installedTurboismHome)) {
            $info.Arguments += ' -InstalledHome "{0}"' -f $installedTurboismHome
        }
        $info.Arguments += ' -InstallerLanguage {0}' -f $InstallerLanguage
        if (-not [string]::IsNullOrWhiteSpace($InstallerImportRequest)) {
            $info.Arguments += ' -InstallerImportRequest "{0}"' -f $InstallerImportRequest
            if (-not [string]::IsNullOrWhiteSpace($InstallerDiscoverySnapshot)) {
                $info.Arguments += ' -InstallerDiscoverySnapshot "{0}" -InstallerDiscoverySnapshotSha256 "{1}"' -f $InstallerDiscoverySnapshot, $InstallerDiscoverySnapshotSha256
            }
        }
        $info.UseShellExecute = $false
        $info.CreateNoWindow = $true
        $discoveryProcess = [System.Diagnostics.Process]::new()
        $discoveryProcess.StartInfo = $info
        if (-not $discoveryProcess.Start()) { throw "Cannot start the Cubism discovery worker" }
        if (-not $discoveryProcess.WaitForExit(105000)) {
            try { $discoveryProcess.Kill() } catch { }
            try { $discoveryProcess.WaitForExit() } catch { }
            if (-not (Test-Path -LiteralPath $InstallerDiscoveryOutput)) {
                Write-CubismInstallerDiscoveryReport `
                    -TurboismHome $turboismHome `
                    -OutputPath $InstallerDiscoveryOutput `
                    -FailureCode "TimeoutException" | Out-Null
            }
            exit 1
        }
        if (-not (Test-CubismNormalFile $InstallerDiscoveryOutput)) {
            Write-CubismInstallerDiscoveryReport `
                -TurboismHome $turboismHome `
                -OutputPath $InstallerDiscoveryOutput `
                -FailureCode "MissingResult" | Out-Null
            exit 1
        }
        exit $discoveryProcess.ExitCode
    }
    catch {
        if (-not (Test-Path -LiteralPath $InstallerDiscoveryOutput)) {
            try {
                Write-CubismInstallerDiscoveryReport `
                    -TurboismHome $turboismHome `
                    -OutputPath $InstallerDiscoveryOutput `
                    -FailureCode $_.Exception.GetType().Name | Out-Null
            }
            catch { }
        }
        Write-Error $_.Exception.Message
        exit 1
    }
    finally {
        if ($null -ne $discoveryProcess) { $discoveryProcess.Dispose() }
    }
}
$statePath = Join-Path $turboismHome "cubism-installations.json"
$configPath = Join-Path $turboismHome "config.json"
$pluginDir = Join-Path $turboismHome "plugins"
$installerLogDir = Join-Path $turboismHome "logs\installer"
$installerLogPath = Join-Path $installerLogDir "configure-turboism.log"
function Write-InstallerLog {
    param([string]$Event, [string]$Message = "")
    try {
        $safe = ($Message -replace '[\r\n]+', ' ').Trim()
        Add-Content -LiteralPath $installerLogPath -Encoding UTF8 -Value ("{0:o} {1} {2}" -f [DateTime]::UtcNow, $Event, $safe)
    }
    catch { }
}

function Write-ConfiguratorFailure {
    param([System.Management.Automation.ErrorRecord]$Failure)
    $mode = if ($IntegrateBat) { "IntegrateBat" } elseif ($DisableBat) { "DisableBat" } elseif ($Cleanup) { "Cleanup" } elseif ($RetirePlugins) { "RetirePlugins" } elseif ($ResetUpdateState) { "ResetUpdateState" } elseif ($InitializeSelection) { "InitializeSelection" } elseif ($EnableShortcuts) { "EnableShortcuts" } else { "DisableShortcuts" }
    Write-InstallerLog "CONFIGURATOR_FAILED" ("mode={0} elevated={1} pid={2} type={3} error={4} file={5} line={6} stack={7}" -f
        $mode, [bool]$Elevated, $PID, $Failure.Exception.GetType().FullName,
        $Failure.Exception.Message, $Failure.InvocationInfo.ScriptName,
        $Failure.InvocationInfo.ScriptLineNumber, $Failure.ScriptStackTrace)
    Write-Error ("{0} (Log: {1})" -f $Failure.Exception.Message, $installerLogPath) -ErrorAction Continue
}

function Test-RuntimeConfigIntegerToken {
    param([object]$Value)

    return $Value -is [byte] -or $Value -is [sbyte] `
        -or $Value -is [int16] -or $Value -is [uint16] `
        -or $Value -is [int32] -or $Value -is [uint32] `
        -or $Value -is [int64] -or $Value -is [uint64]
}

function Get-RuntimeConfigSchemaVersion {
    param([object]$Document)

    $property = $Document.PSObject.Properties["schemaVersion"]
    if ($null -eq $property) { return 0L }
    if ($null -eq $property.Value -or -not (Test-RuntimeConfigIntegerToken $property.Value)) {
        throw "config.json schemaVersion must be an integer token"
    }
    try {
        $number = [uint64]$property.Value
        if ($number -gt [long]::MaxValue) { throw "schemaVersion is out of range" }
        return [long]$number
    }
    catch { throw "config.json schemaVersion is invalid" }
}

function Read-RuntimeConfigForMigration {
    if (-not (Test-CubismNormalFile $configPath)) { throw "config.json is not a normal file" }
    $bytes = [System.IO.File]::ReadAllBytes($configPath)
    if ($bytes.Length -gt 65536) { throw "config.json exceeds 64 KiB" }
    try {
        $utf8 = New-Object System.Text.UTF8Encoding($false, $true)
        $text = $utf8.GetString($bytes)
        if ($text.Length -gt 0 -and $text[0] -eq [char]0xFEFF) {
            $text = $text.Substring(1)
        }
        if ($text.Length -gt 0 -and $text[0] -eq [char]0xFEFF) {
            throw "config.json contains more than one UTF-8 BOM"
        }
        $document = $text | ConvertFrom-Json -ErrorAction Stop
    }
    catch { throw "config.json is not valid UTF-8 JSON" }
    if ($null -eq $document -or $document -isnot [pscustomobject]) {
        throw "config.json root must be an object"
    }
    return $document
}

function Assert-RuntimeAllowedProperties {
    param(
        [object]$Document,
        [string[]]$Allowed,
        [string]$Path
    )

    if ($null -eq $Document -or $Document -isnot [pscustomobject]) {
        throw "$Path must be an object"
    }
    $allowedSet = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    foreach ($name in $Allowed) { [void]$allowedSet.Add($name) }
    foreach ($property in $Document.PSObject.Properties) {
        if (-not $allowedSet.Contains($property.Name)) {
            throw "$Path contains an unsupported field: $($property.Name)"
        }
    }
}

function Assert-RuntimeStringArray {
    param(
        [object]$Value,
        [string]$Path
    )

    if ($Value -is [string] -or $Value -isnot [System.Collections.IList]) {
        throw "$Path must be an array of strings"
    }
    foreach ($item in @($Value)) {
        if ($item -isnot [string]) { throw "$Path must be an array of strings" }
    }
}

function Test-RuntimeStringArrayValue {
    param([object]$Value)

    if ($Value -is [string] -or $Value -isnot [System.Collections.IList]) { return $false }
    foreach ($item in @($Value)) {
        if ($item -isnot [string]) { return $false }
    }
    return $true
}

function Assert-RuntimeConfigV1 {
    param([object]$Document)

    Assert-RuntimeAllowedProperties $Document @(
        "format", "schemaVersion", "optimizationDefaultsVersion", "worktreeId", "pluginDirs", "disabledPlugins",
        "logLevel", "maxLogStorageMiB", "locale", "safeMode", "useTextIcon", "diagnostics",
        "hooks", "guide", "launcher", "textureAtlas", "reduceAutoBackup",
        "meshTriangulationHashFix", "atlasTileBbox", "atlasCacheReuse", "meshTriangulationEdgeIndex",
        "atlasLoading", "atlasInteractiveRender", "triangulationSpatialIndex",
        "modelOpenAcceleration", "runtimeExportAcceleration", "meshEditAcceleration", "memoryLeakMitigation", "psdPassThroughBlend", "clipMaskPicker", "animationBaking"
    ) "config.json"

    $format = $Document.PSObject.Properties["format"]
    if ($null -eq $format -or $format.Value -isnot [string] `
        -or $format.Value -cne "turboism.runtime.config") {
        throw "config.json format does not match schemaVersion 1"
    }
    if ((Get-RuntimeConfigSchemaVersion $Document) -ne 1) {
        throw "config.json schemaVersion must be 1"
    }
    $defaultsVersion = $Document.PSObject.Properties["optimizationDefaultsVersion"]
    if ($null -ne $defaultsVersion) {
        if (-not (Test-RuntimeConfigIntegerToken $defaultsVersion.Value)) {
            throw "config.json optimizationDefaultsVersion must be a positive integer"
        }
        $parsedDefaultsVersion = 0L
        if (-not [long]::TryParse([string]$defaultsVersion.Value, [ref]$parsedDefaultsVersion) `
            -or $parsedDefaultsVersion -lt 1) {
            throw "config.json optimizationDefaultsVersion must be a positive integer"
        }
    }

    $worktree = $Document.PSObject.Properties["worktreeId"]
    if ($null -eq $worktree -or $worktree.Value -isnot [string] `
        -or $worktree.Value -cnotmatch '^[a-z][a-z0-9-]{2,63}$') {
        throw "config.json worktreeId is invalid"
    }

    $pluginDirs = $Document.PSObject.Properties["pluginDirs"]
    if ($null -ne $pluginDirs) {
        Assert-RuntimeStringArray $pluginDirs.Value "pluginDirs"
        foreach ($path in @($pluginDirs.Value)) {
            if ($path.StartsWith("/") -or $path.StartsWith("\\") -or $path.Contains("..")) {
                throw "pluginDirs contains an unsafe path"
            }
        }
    }
    $disabled = $Document.PSObject.Properties["disabledPlugins"]
    if ($null -ne $disabled) {
        Assert-RuntimeStringArray $disabled.Value "disabledPlugins"
    }

    $logLevel = $Document.PSObject.Properties["logLevel"]
    if ($null -ne $logLevel -and $null -ne $logLevel.Value) {
        if ($logLevel.Value -isnot [string] -or @(
            "TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL"
        ) -cnotcontains $logLevel.Value) {
            throw "config.json logLevel is invalid"
        }
    }
    $maxLogStorage = $Document.PSObject.Properties["maxLogStorageMiB"]
    if ($null -ne $maxLogStorage) {
        if (-not (Test-RuntimeConfigIntegerToken $maxLogStorage.Value)) {
            throw "config.json maxLogStorageMiB must be an integer"
        }
        try { $limit = [int64]$maxLogStorage.Value }
        catch { throw "config.json maxLogStorageMiB is out of range" }
        if ($limit -lt 1 -or $limit -gt 4096) {
            throw "config.json maxLogStorageMiB is out of range"
        }
    }
    $locale = $Document.PSObject.Properties["locale"]
    if ($null -ne $locale) {
        if ($locale.Value -isnot [string] -or @(
            "system", "en", "ja", "ko", "zh-Hans", "zh-Hant"
        ) -cnotcontains $locale.Value) {
            throw "config.json locale is invalid"
        }
    }
    $safeMode = $Document.PSObject.Properties["safeMode"]
    if ($null -ne $safeMode -and $safeMode.Value -isnot [bool]) {
        throw "config.json safeMode must be a boolean"
    }
    $useTextIcon = $Document.PSObject.Properties["useTextIcon"]
    if ($null -ne $useTextIcon -and $useTextIcon.Value -isnot [bool]) {
        throw "config.json useTextIcon must be a boolean"
    }
    foreach ($name in @(
        "reduceAutoBackup", "meshTriangulationHashFix", "atlasTileBbox", "atlasCacheReuse",
        "meshTriangulationEdgeIndex", "atlasLoading", "atlasInteractiveRender", "triangulationSpatialIndex",
        "modelOpenAcceleration", "runtimeExportAcceleration", "meshEditAcceleration", "memoryLeakMitigation", "psdPassThroughBlend", "clipMaskPicker", "animationBaking"
    )) {
        $property = $Document.PSObject.Properties[$name]
        if ($null -ne $property -and $property.Value -isnot [bool]) {
            throw "config.json $name must be a boolean"
        }
    }

    $hooksProperty = $Document.PSObject.Properties["hooks"]
    if ($null -ne $hooksProperty) {
        $hooks = $hooksProperty.Value
        Assert-RuntimeAllowedProperties $hooks @(
            "disabledIds", "denylistedClasses", "startup"
        ) "hooks"
        foreach ($name in @("disabledIds", "denylistedClasses")) {
            $property = $hooks.PSObject.Properties[$name]
            if ($null -ne $property) {
                Assert-RuntimeStringArray $property.Value ("hooks." + $name)
            }
        }
        $startupProperty = $hooks.PSObject.Properties["startup"]
        if ($null -ne $startupProperty) {
            $startup = $startupProperty.Value
            Assert-RuntimeAllowedProperties $startup @(
                "skipUpdateCheck", "skipSplash", "skipInformation",
                "separateExportSaveDirectory"
            ) "hooks.startup"
            foreach ($property in $startup.PSObject.Properties) {
                if ($property.Value -isnot [bool]) {
                    throw "hooks.startup.$($property.Name) must be a boolean"
                }
            }
        }
    }

    $launcherProperty = $Document.PSObject.Properties["launcher"]
    if ($null -ne $launcherProperty) {
        $launcher = $launcherProperty.Value
        Assert-RuntimeAllowedProperties $launcher @(
            "cubismJvm", "graalVmPath", "gc", "zgc", "memoryProfile", "modelUpdateSkip", "incrementalUpdate", "incrementalUpdateAffecters", "uniformLocationCache", "uploadElision", "meshSetupElision", "inputPathElision", "mesaGlThread", "asyncReadback", "meshInterpolation", "shaderUniform", "matrixScratch", "imageArchiveReuse", "floatArrayParseCache", "textureUploadPreparation", "warpPositionProjection", "reinitPairElision", "clipMaskDeduplication", "clipMaskScissorClear", "extendedInterpolationIncrementalSetup", "modelInstanceCoalesce", "inspectorPropertyBypass", "extendedInterpolationSiblingElision", "warpGridInterpolation", "warpNormalPointElision", "cameraMatrixCache", "renderPassTraversal", "meshHitTest", "sceneHandlerCache", "cursorValidationElision", "parameterRowRepaint", "warpDeformEditAcceleration"
        ) "launcher"
        $cubismJvm = $launcher.PSObject.Properties["cubismJvm"]
        if ($null -ne $cubismJvm -and ($cubismJvm.Value -isnot [string] `
            -or @("graalvm", "bundled") -cnotcontains $cubismJvm.Value)) {
            throw "launcher.cubismJvm is invalid"
        }
        $gc = $launcher.PSObject.Properties["gc"]
        if ($null -ne $gc -and ($gc.Value -isnot [string] `
            -or @("g1", "zgc", "shenandoah") -cnotcontains $gc.Value)) {
            throw "launcher.gc is invalid"
        }
        $memoryProfile = $launcher.PSObject.Properties["memoryProfile"]
        if ($null -ne $memoryProfile -and ($memoryProfile.Value -isnot [string] `
            -or @("system", "balanced4g", "balanced4gFastSoft") -cnotcontains $memoryProfile.Value)) {
            throw "launcher.memoryProfile is invalid"
        }
        foreach ($name in @("zgc", "modelUpdateSkip", "incrementalUpdate", "incrementalUpdateAffecters", "uniformLocationCache", "uploadElision", "meshSetupElision", "inputPathElision", "mesaGlThread", "asyncReadback", "meshInterpolation", "shaderUniform", "matrixScratch", "imageArchiveReuse", "floatArrayParseCache", "textureUploadPreparation", "warpPositionProjection", "reinitPairElision", "clipMaskDeduplication", "clipMaskScissorClear", "extendedInterpolationIncrementalSetup", "modelInstanceCoalesce", "inspectorPropertyBypass", "extendedInterpolationSiblingElision", "warpGridInterpolation", "warpNormalPointElision", "cameraMatrixCache", "renderPassTraversal", "meshHitTest", "sceneHandlerCache", "cursorValidationElision", "parameterRowRepaint", "warpDeformEditAcceleration")) {
            $property = $launcher.PSObject.Properties[$name]
            if ($null -ne $property -and $property.Value -isnot [bool]) {
                throw "launcher.$name must be a boolean"
            }
        }
        $graalVmPath = $launcher.PSObject.Properties["graalVmPath"]
        if ($null -ne $graalVmPath) {
            $path = $graalVmPath.Value
            if ($path -isnot [string] -or [string]::IsNullOrWhiteSpace($path) `
                -or $path.Length -gt 4096 -or [regex]::IsMatch($path, '[\x00-\x1f]')) {
                throw "launcher.graalVmPath is invalid"
            }
        }
    }

    $textureAtlasProperty = $Document.PSObject.Properties["textureAtlas"]
    if ($null -ne $textureAtlasProperty) {
        $textureAtlas = $textureAtlasProperty.Value
        Assert-RuntimeAllowedProperties $textureAtlas @(
            "algorithmId", "parallel"
        ) "textureAtlas"
        $algorithm = $textureAtlas.PSObject.Properties["algorithmId"]
        if ($null -ne $algorithm -and $null -ne $algorithm.Value `
            -and ($algorithm.Value -isnot [string] -or [string]::IsNullOrWhiteSpace($algorithm.Value))) {
            throw "textureAtlas.algorithmId is invalid"
        }
        $parallel = $textureAtlas.PSObject.Properties["parallel"]
        if ($null -ne $parallel -and $parallel.Value -isnot [bool]) {
            throw "textureAtlas.parallel must be a boolean"
        }
    }

    $guideProperty = $Document.PSObject.Properties["guide"]
    if ($null -ne $guideProperty) {
        $guide = $guideProperty.Value
        Assert-RuntimeAllowedProperties $guide @(
            "showOnStartup"
        ) "guide"
        $showOnStartup = $guide.PSObject.Properties["showOnStartup"]
        if ($null -ne $showOnStartup -and $showOnStartup.Value -isnot [bool]) {
            throw "config.json guide.showOnStartup must be a boolean"
        }
    }
}

function Test-RuntimeConfigGraalVmPathValue {
    param([object]$Value)

    return $Value -is [string] -and -not [string]::IsNullOrWhiteSpace($Value) `
        -and $Value.Length -le 4096 -and -not [regex]::IsMatch($Value, '[\x00-\x1f]')
}

# Compatible normalization: a parseable document of this product, under any older or newer
# schema, is promoted to the current v1. A known field carries over only with a legal value, an
# unknown field and an illegal value are dropped rather than refused, and the result must still
# pass the complete v1 validation. The step fails closed only when format names another product,
# because that document is not ours and must never be rewritten.
function Convert-RuntimeConfigToV1 {
    param([object]$Document)

    if ($null -eq $Document -or $Document -isnot [pscustomobject]) {
        throw "config.json root must be an object"
    }
    $format = $Document.PSObject.Properties["format"]
    if ($null -ne $format -and $format.Value -is [string] `
        -and $format.Value -cne "turboism.runtime.config") {
        throw "config.json declares an unsupported format: $($format.Value)"
    }

    $dropped = New-Object 'System.Collections.Generic.List[string]'
    $normalized = [ordered]@{
        format = "turboism.runtime.config"
        schemaVersion = 1
        worktreeId = "turboism-runtime"
        pluginDirs = @("plugins")
    }

    $known = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    foreach ($name in @(
        "format", "schemaVersion", "optimizationDefaultsVersion", "worktreeId", "pluginDirs", "disabledPlugins",
        "logLevel", "maxLogStorageMiB", "locale", "safeMode", "useTextIcon", "diagnostics",
        "hooks", "guide", "launcher", "textureAtlas", "reduceAutoBackup",
        "meshTriangulationHashFix", "atlasTileBbox", "atlasCacheReuse", "meshTriangulationEdgeIndex",
        "atlasLoading", "atlasInteractiveRender", "triangulationSpatialIndex",
        "modelOpenAcceleration", "runtimeExportAcceleration", "meshEditAcceleration", "memoryLeakMitigation", "psdPassThroughBlend", "clipMaskPicker", "animationBaking",
        "cubismJvm", "graalVmPath"
    )) { [void]$known.Add($name) }
    foreach ($property in $Document.PSObject.Properties) {
        if (-not $known.Contains($property.Name)) { [void]$dropped.Add($property.Name) }
    }

    $defaultsVersion = $Document.PSObject.Properties["optimizationDefaultsVersion"]
    if ($null -ne $defaultsVersion) {
        $parsedDefaultsVersion = 0L
        if ((Test-RuntimeConfigIntegerToken $defaultsVersion.Value) `
            -and [long]::TryParse([string]$defaultsVersion.Value, [ref]$parsedDefaultsVersion) `
            -and $parsedDefaultsVersion -ge 1) {
            $normalized["optimizationDefaultsVersion"] = $parsedDefaultsVersion
        }
        else { [void]$dropped.Add("optimizationDefaultsVersion") }
    }

    $worktree = $Document.PSObject.Properties["worktreeId"]
    if ($null -ne $worktree -and $worktree.Value -is [string] `
        -and $worktree.Value -cmatch '^[a-z][a-z0-9-]{2,63}$') {
        $normalized["worktreeId"] = $worktree.Value
    }
    elseif ($null -ne $worktree) { [void]$dropped.Add("worktreeId") }

    $pluginDirs = $Document.PSObject.Properties["pluginDirs"]
    if ($null -ne $pluginDirs) {
        if (Test-RuntimeStringArrayValue $pluginDirs.Value) {
            $normalized["pluginDirs"] = @($pluginDirs.Value | Where-Object {
                -not $_.StartsWith("/") -and -not $_.StartsWith("\\") -and -not $_.Contains("..")
            })
        }
        else { [void]$dropped.Add("pluginDirs") }
    }

    $disabledPlugins = $Document.PSObject.Properties["disabledPlugins"]
    if ($null -ne $disabledPlugins) {
        if (Test-RuntimeStringArrayValue $disabledPlugins.Value) {
            # An empty id means nothing to the plugin selection merge, so it is dropped and a
            # damaged entry cannot interrupt the installation again at the later merge stage.
            $normalized["disabledPlugins"] = @($disabledPlugins.Value | Where-Object { $_ -ne "" })
        }
        else { [void]$dropped.Add("disabledPlugins") }
    }

    $logLevel = $Document.PSObject.Properties["logLevel"]
    if ($null -ne $logLevel) {
        if ($logLevel.Value -is [string] -and @(
            "TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL"
        ) -ccontains $logLevel.Value) {
            $normalized["logLevel"] = $logLevel.Value
        }
        else { [void]$dropped.Add("logLevel") }
    }

    $maxLogStorage = $Document.PSObject.Properties["maxLogStorageMiB"]
    if ($null -ne $maxLogStorage) {
        $limit = 0L
        if ((Test-RuntimeConfigIntegerToken $maxLogStorage.Value) `
            -and [long]::TryParse([string]$maxLogStorage.Value, [ref]$limit) `
            -and $limit -ge 1 -and $limit -le 4096) {
            $normalized["maxLogStorageMiB"] = $limit
        }
        else { [void]$dropped.Add("maxLogStorageMiB") }
    }

    $locale = $Document.PSObject.Properties["locale"]
    if ($null -ne $locale) {
        if ($locale.Value -is [string] -and @(
            "system", "en", "ja", "ko", "zh-Hans", "zh-Hant"
        ) -ccontains $locale.Value) {
            $normalized["locale"] = $locale.Value
        }
        else { [void]$dropped.Add("locale") }
    }

    foreach ($name in @(
        "safeMode", "useTextIcon", "reduceAutoBackup",
        "meshTriangulationHashFix", "atlasTileBbox", "atlasCacheReuse",
            "meshTriangulationEdgeIndex", "atlasLoading", "atlasInteractiveRender", "triangulationSpatialIndex",
            "modelOpenAcceleration", "runtimeExportAcceleration", "meshEditAcceleration", "memoryLeakMitigation", "psdPassThroughBlend", "clipMaskPicker", "animationBaking"
    )) {
        $property = $Document.PSObject.Properties[$name]
        if ($null -ne $property) {
            if ($property.Value -is [bool]) { $normalized[$name] = $property.Value }
            else { [void]$dropped.Add($name) }
        }
    }

    $diagnostics = $Document.PSObject.Properties["diagnostics"]
    if ($null -ne $diagnostics) {
        $normalized["diagnostics"] = $diagnostics.Value
    }

    $hooksProperty = $Document.PSObject.Properties["hooks"]
    if ($null -ne $hooksProperty) {
        if ($hooksProperty.Value -is [pscustomobject]) {
            $hooks = [ordered]@{}
            foreach ($property in $hooksProperty.Value.PSObject.Properties) {
                if (@("disabledIds", "denylistedClasses", "startup") -cnotcontains $property.Name) {
                    [void]$dropped.Add("hooks." + $property.Name)
                }
            }
            foreach ($name in @("disabledIds", "denylistedClasses")) {
                $property = $hooksProperty.Value.PSObject.Properties[$name]
                if ($null -ne $property) {
                    if (Test-RuntimeStringArrayValue $property.Value) {
                        $hooks[$name] = @($property.Value)
                    }
                    else { [void]$dropped.Add("hooks." + $name) }
                }
            }
            $startupProperty = $hooksProperty.Value.PSObject.Properties["startup"]
            if ($null -ne $startupProperty) {
                if ($startupProperty.Value -is [pscustomobject]) {
                    $startup = [ordered]@{}
                    foreach ($property in $startupProperty.Value.PSObject.Properties) {
                        if (@("skipUpdateCheck", "skipSplash", "skipInformation",
                              "separateExportSaveDirectory") -cnotcontains $property.Name) {
                            [void]$dropped.Add("hooks.startup." + $property.Name)
                        }
                        elseif ($property.Value -is [bool]) {
                            $startup[$property.Name] = $property.Value
                        }
                        else { [void]$dropped.Add("hooks.startup." + $property.Name) }
                    }
                    $hooks["startup"] = [pscustomobject]$startup
                }
                else { [void]$dropped.Add("hooks.startup") }
            }
            $normalized["hooks"] = [pscustomobject]$hooks
        }
        else { [void]$dropped.Add("hooks") }
    }

    $textureAtlasProperty = $Document.PSObject.Properties["textureAtlas"]
    if ($null -ne $textureAtlasProperty) {
        if ($textureAtlasProperty.Value -is [pscustomobject]) {
            $textureAtlas = [ordered]@{}
            $algorithm = $textureAtlasProperty.Value.PSObject.Properties["algorithmId"]
            if ($null -ne $algorithm) {
                if ($null -eq $algorithm.Value -or ($algorithm.Value -is [string] `
                    -and -not [string]::IsNullOrWhiteSpace($algorithm.Value))) {
                    $textureAtlas["algorithmId"] = $algorithm.Value
                }
                else { [void]$dropped.Add("textureAtlas.algorithmId") }
            }
            $parallel = $textureAtlasProperty.Value.PSObject.Properties["parallel"]
            if ($null -ne $parallel) {
                if ($parallel.Value -is [bool]) { $textureAtlas["parallel"] = $parallel.Value }
                else { [void]$dropped.Add("textureAtlas.parallel") }
            }
            $normalized["textureAtlas"] = [pscustomobject]$textureAtlas
        }
        else { [void]$dropped.Add("textureAtlas") }
    }

    $guideProperty = $Document.PSObject.Properties["guide"]
    if ($null -ne $guideProperty) {
        if ($guideProperty.Value -is [pscustomobject]) {
            $guide = [ordered]@{}
            foreach ($property in $guideProperty.Value.PSObject.Properties) {
                if ($property.Name -cne "showOnStartup") {
                    [void]$dropped.Add("guide." + $property.Name)
                }
                elseif ($property.Value -is [bool]) {
                    $guide["showOnStartup"] = $property.Value
                }
                else { [void]$dropped.Add("guide.showOnStartup") }
            }
            if ($guide.Count -gt 0) {
                $normalized["guide"] = [pscustomobject]$guide
            }
        }
        else { [void]$dropped.Add("guide") }
    }

    $launcher = [ordered]@{}
    $launcherProperty = $Document.PSObject.Properties["launcher"]
    if ($null -ne $launcherProperty -and $launcherProperty.Value -is [pscustomobject]) {
        $source = $launcherProperty.Value
        $cubismJvm = $source.PSObject.Properties["cubismJvm"]
        if ($null -ne $cubismJvm) {
            if ($cubismJvm.Value -is [string] -and @("graalvm", "bundled") -ccontains $cubismJvm.Value) {
                $launcher["cubismJvm"] = $cubismJvm.Value
            }
            else { [void]$dropped.Add("launcher.cubismJvm") }
        }
        $graalVmPath = $source.PSObject.Properties["graalVmPath"]
        if ($null -ne $graalVmPath) {
            if (Test-RuntimeConfigGraalVmPathValue $graalVmPath.Value) {
                $launcher["graalVmPath"] = $graalVmPath.Value
            }
            else { [void]$dropped.Add("launcher.graalVmPath") }
        }
        $gc = $source.PSObject.Properties["gc"]
        if ($null -ne $gc) {
            if ($gc.Value -is [string] -and @(
                "g1", "zgc", "shenandoah"
            ) -ccontains $gc.Value) {
                $launcher["gc"] = $gc.Value
            }
            else { [void]$dropped.Add("launcher.gc") }
        }
        $memoryProfile = $source.PSObject.Properties["memoryProfile"]
        if ($null -ne $memoryProfile) {
            if ($memoryProfile.Value -is [string] -and @(
                "system", "balanced4g", "balanced4gFastSoft"
            ) -ccontains $memoryProfile.Value) {
                $launcher["memoryProfile"] = $memoryProfile.Value
            }
            else { [void]$dropped.Add("launcher.memoryProfile") }
        }
        foreach ($name in @("zgc", "modelUpdateSkip", "incrementalUpdate", "incrementalUpdateAffecters",
            "uniformLocationCache", "uploadElision", "meshSetupElision", "inputPathElision", "mesaGlThread", "asyncReadback", "meshInterpolation", "shaderUniform", "matrixScratch", "imageArchiveReuse", "floatArrayParseCache", "textureUploadPreparation", "warpPositionProjection", "reinitPairElision", "clipMaskDeduplication", "clipMaskScissorClear", "extendedInterpolationIncrementalSetup", "modelInstanceCoalesce", "inspectorPropertyBypass", "extendedInterpolationSiblingElision", "warpGridInterpolation", "warpNormalPointElision", "cameraMatrixCache", "renderPassTraversal", "meshHitTest", "sceneHandlerCache", "cursorValidationElision", "parameterRowRepaint", "warpDeformEditAcceleration")) {
            $property = $source.PSObject.Properties[$name]
            if ($null -ne $property) {
                if ($property.Value -is [bool]) { $launcher[$name] = $property.Value }
                else { [void]$dropped.Add("launcher." + $name) }
            }
        }
        foreach ($property in $source.PSObject.Properties) {
            if (@("cubismJvm", "graalVmPath", "gc", "zgc", "memoryProfile",
                "modelUpdateSkip", "incrementalUpdate", "incrementalUpdateAffecters", "uniformLocationCache",
                "uploadElision", "meshSetupElision", "inputPathElision", "mesaGlThread", "asyncReadback", "meshInterpolation", "shaderUniform", "matrixScratch", "imageArchiveReuse", "floatArrayParseCache", "textureUploadPreparation", "warpPositionProjection", "reinitPairElision", "clipMaskDeduplication", "clipMaskScissorClear", "extendedInterpolationIncrementalSetup", "modelInstanceCoalesce", "inspectorPropertyBypass", "extendedInterpolationSiblingElision", "warpGridInterpolation", "warpNormalPointElision", "cameraMatrixCache", "renderPassTraversal", "meshHitTest", "sceneHandlerCache", "cursorValidationElision", "parameterRowRepaint", "warpDeformEditAcceleration") -cnotcontains $property.Name) {
                [void]$dropped.Add("launcher." + $property.Name)
            }
        }
    }
    elseif ($null -ne $launcherProperty) { [void]$dropped.Add("launcher") }

    # A legacy root-level JVM field is promoted into launcher, and an existing launcher setting of the same name wins.
    foreach ($name in @("cubismJvm", "graalVmPath")) {
        $legacy = $Document.PSObject.Properties[$name]
        if ($null -ne $legacy -and -not $launcher.Contains($name)) {
            $valid = if ($name -eq "cubismJvm") {
                $legacy.Value -is [string] -and @("graalvm", "bundled") -ccontains $legacy.Value
            }
            else { Test-RuntimeConfigGraalVmPathValue $legacy.Value }
            if ($valid) { $launcher[$name] = $legacy.Value }
            else { [void]$dropped.Add($name) }
        }
        elseif ($null -ne $legacy -and $launcher.Contains($name)) {
            [void]$dropped.Add($name)
        }
    }
    if ($launcher.Count -gt 0) {
        $normalized["launcher"] = [pscustomobject]$launcher
    }

    if ($dropped.Count -gt 0) {
        Write-Host ("TURBOISM_CONFIG normalized dropped=" + ($dropped -join ","))
    }
    $result = [pscustomobject]$normalized
    Assert-RuntimeConfigV1 $result
    return $result
}

function Write-RuntimeConfigAtomic {
    param([object]$Document)

    $json = $Document | ConvertTo-Json -Depth 16
    # PowerShell serializes a single-element array as a scalar, which breaks the next read of a
    # string-array field, so a known array field is wrapped back into a JSON array before the write.
    $json = $json -replace '"(pluginDirs|disabledPlugins|disabledIds|denylistedClasses)":\s*"([^"]+)"', '"$1": ["$2"]'
    $encoding = New-Object System.Text.UTF8Encoding($false)
    $bytes = $encoding.GetBytes($json + "`r`n")
    if ($bytes.Length -gt 65536) { throw "updated config.json exceeds 64 KiB" }
    $nonce = "{0}-{1}" -f $PID, [guid]::NewGuid().ToString("N")
    $temporary = Join-Path $turboismHome (".config-update-{0}.tmp" -f $nonce)
    $backup = Join-Path $turboismHome (".config-update-{0}.bak" -f $nonce)
    $published = $false
    try {
        [System.IO.File]::WriteAllBytes($temporary, $bytes)
        if (-not (Test-CubismNormalFile $temporary)) { throw "temporary updated config was not created" }
        if (Test-Path -LiteralPath $configPath) {
            if (-not (Test-CubismNormalFile $configPath)) { throw "config.json is not a normal file" }
            [System.IO.File]::Replace($temporary, $configPath, $backup, $true)
        }
        else {
            [System.IO.File]::Move($temporary, $configPath)
        }
        if (-not (Test-CubismNormalFile $configPath)) { throw "updated config.json was not published" }
        $published = $true
    }
    finally {
        if (Test-Path -LiteralPath $temporary -PathType Leaf) {
            Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue
        }
        if ($published -and (Test-Path -LiteralPath $backup -PathType Leaf)) {
            Remove-Item -LiteralPath $backup -Force -ErrorAction SilentlyContinue
        }
    }
}

# N1: normalization drops an unknown field and an illegal value, so one pre-normalization mirror
# config.json.corrupt.bak is kept before the rewrite, through a temporary file and a same-directory
# atomic replace with a retention of exactly 1. A target that is a symbolic link, a reparse point,
# or a directory is neither followed nor overwritten, and a failed backup prints a diagnostic
# without blocking the installation.
function Save-RuntimeConfigPreNormalizeBackup {
    if (-not (Test-CubismNormalFile $configPath)) { return }
    $backup = Join-Path $turboismHome "config.json.corrupt.bak"
    # GetAttributes also covers a dangling symbolic link, because Test-Path returns false for one.
    $backupExists = $false
    try {
        [void][System.IO.File]::GetAttributes($backup)
        $backupExists = $true
    }
    catch { $backupExists = $false }
    if ($backupExists -and -not (Test-CubismNormalFile $backup)) {
        Write-Host "TURBOISM_CONFIG skipped pre-normalize backup: config.json.corrupt.bak is not a normal file"
        return
    }
    $nonce = "{0}-{1}" -f $PID, [guid]::NewGuid().ToString("N")
    $temporary = Join-Path $turboismHome (".config-corrupt-{0}.tmp" -f $nonce)
    try {
        [System.IO.File]::Copy($configPath, $temporary, $false)
        if (-not (Test-CubismNormalFile $temporary)) { throw "temporary pre-normalize backup was not created" }
        if ($backupExists) {
            [System.IO.File]::Replace($temporary, $backup, $null, $true)
        }
        else {
            [System.IO.File]::Move($temporary, $backup)
        }
        Write-Host "TURBOISM_CONFIG pre-normalize backup=config.json.corrupt.bak"
    }
    catch {
        Write-Host ("TURBOISM_CONFIG pre-normalize backup failed: " + $_.Exception.Message)
    }
    finally {
        if (Test-Path -LiteralPath $temporary -PathType Leaf) {
            Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue
        }
    }
}

function Get-OptimizationDefaultsVersion {
    param([pscustomobject]$Document)

    if ($null -eq $Document) { return $script:UnversionedOptimizationDefaultsVersion }
    $property = $Document.PSObject.Properties["optimizationDefaultsVersion"]
    if ($null -eq $property -or $null -eq $property.Value) { return $script:UnversionedOptimizationDefaultsVersion }
    $parsed = 0L
    if ((Test-RuntimeConfigIntegerToken $property.Value) `
        -and [long]::TryParse([string]$property.Value, [ref]$parsed) `
        -and $parsed -ge $script:V1OptimizationDefaultsVersion) {
        return $parsed
    }
    return $script:UnversionedOptimizationDefaultsVersion
}

function Invoke-OptimizationDefaultsMigration {
    param([pscustomobject]$Document)

    if ($null -eq $Document) {
        return $false
    }
    $defaultsVersion = Get-OptimizationDefaultsVersion $Document
    if ($defaultsVersion -ge $script:CurrentOptimizationDefaultsVersion) {
        return $false
    }
    $rootOptimizationFields = @(
        "meshTriangulationHashFix", "atlasTileBbox", "atlasCacheReuse", "meshTriangulationEdgeIndex",
        "atlasLoading", "atlasInteractiveRender", "triangulationSpatialIndex",
        "modelOpenAcceleration", "runtimeExportAcceleration", "meshEditAcceleration", "memoryLeakMitigation", "psdPassThroughBlend", "clipMaskPicker", "animationBaking"
    )
    $modelUpdateSkipKey = "modelUpdateSkip"
    $remainingLauncherOptimizationFields = @(
        "incrementalUpdate", "incrementalUpdateAffecters", "uniformLocationCache",
        "uploadElision", "meshSetupElision", "inputPathElision", "mesaGlThread", "asyncReadback",
        "meshInterpolation", "shaderUniform", "matrixScratch", "imageArchiveReuse",
        "floatArrayParseCache", "textureUploadPreparation", "warpPositionProjection",
        "reinitPairElision", "clipMaskDeduplication", "clipMaskScissorClear",
        "extendedInterpolationIncrementalSetup", "modelInstanceCoalesce", "inspectorPropertyBypass",
        "extendedInterpolationSiblingElision", "warpGridInterpolation", "warpNormalPointElision",
        "cameraMatrixCache", "renderPassTraversal", "meshHitTest", "sceneHandlerCache",
        "cursorValidationElision", "parameterRowRepaint", "warpDeformEditAcceleration"
    )
    $launcherOptimizationFields = @($modelUpdateSkipKey) + $remainingLauncherOptimizationFields
    $promotedLauncherFields = @(
        "incrementalUpdate", "incrementalUpdateAffecters",
        "mesaGlThread", "meshInterpolation", "shaderUniform", "matrixScratch",
        "modelInstanceCoalesce", "extendedInterpolationSiblingElision", "warpGridInterpolation",
        "warpNormalPointElision", "cameraMatrixCache", "renderPassTraversal",
        "meshHitTest", "sceneHandlerCache", "cursorValidationElision", "parameterRowRepaint"
    )

    $launcherProp = $Document.PSObject.Properties["launcher"]
    $launcherObj = if ($null -ne $launcherProp -and $launcherProp.Value -is [pscustomobject]) {
        $launcherProp.Value
    } else { $null }

    $hasEnabled = $false
    foreach ($name in $rootOptimizationFields) {
        $p = $Document.PSObject.Properties[$name]
        if ($null -ne $p -and $p.Value -is [bool] -and $p.Value) { $hasEnabled = $true; break }
    }
    if (-not $hasEnabled -and $null -ne $launcherObj) {
        foreach ($name in $launcherOptimizationFields) {
            $p = $launcherObj.PSObject.Properties[$name]
            if ($null -ne $p -and $p.Value -is [bool] -and $p.Value) { $hasEnabled = $true; break }
        }
    }

    $atlasLoadingProp = $Document.PSObject.Properties["atlasLoading"]
    $modelUpdateSkipProp = if ($null -ne $launcherObj) { $launcherObj.PSObject.Properties[$modelUpdateSkipKey] } else { $null }
    $explicitOff = (-not $hasEnabled) `
        -and ($null -ne $atlasLoadingProp -and $atlasLoadingProp.Value -is [bool] -and -not $atlasLoadingProp.Value) `
        -and ($null -ne $modelUpdateSkipProp -and $modelUpdateSkipProp.Value -is [bool] -and -not $modelUpdateSkipProp.Value)

    if ($defaultsVersion -lt $script:V1OptimizationDefaultsVersion -and -not $explicitOff -and -not $hasEnabled) {
        return $false
    }

    if ($explicitOff) {
        if ($null -eq $launcherObj) {
            $launcherObj = [pscustomobject][ordered]@{}
            $Document | Add-Member -NotePropertyName "launcher" -NotePropertyValue $launcherObj -Force
        }
        foreach ($name in $rootOptimizationFields) {
            $p = $Document.PSObject.Properties[$name]
            if ($null -eq $p -or $p.Value -isnot [bool]) {
                $Document | Add-Member -NotePropertyName $name -NotePropertyValue $false -Force
            }
        }
        foreach ($name in $launcherOptimizationFields) {
            $p = $launcherObj.PSObject.Properties[$name]
            if ($null -eq $p -or $p.Value -isnot [bool]) {
                $launcherObj | Add-Member -NotePropertyName $name -NotePropertyValue $false -Force
            }
        }
    }
    elseif ($defaultsVersion -eq $script:V1OptimizationDefaultsVersion) {
        if ($null -ne $launcherObj) {
            foreach ($name in (@($script:MesaGlThreadField) + $script:V2PromotedDefaultOffFields)) {
                $p = $launcherObj.PSObject.Properties[$name]
                if ($null -ne $p -and $p.Value -is [bool] -and -not $p.Value) {
                    $p.Value = $true
                }
            }
        }
    }
    elseif ($defaultsVersion -eq $script:V2OptimizationDefaultsVersion) {
        if ($null -ne $launcherObj) {
            foreach ($name in $script:V2PromotedDefaultOffFields) {
                $p = $launcherObj.PSObject.Properties[$name]
                if ($null -ne $p -and $p.Value -is [bool] -and -not $p.Value) {
                    $p.Value = $true
                }
            }
        }
    }
    elseif ($null -ne $launcherObj) {
        foreach ($name in $promotedLauncherFields) {
            $p = $launcherObj.PSObject.Properties[$name]
            if ($null -ne $p -and $p.Value -is [bool] -and -not $p.Value) {
                $p.Value = $true
            }
        }
    }

    $Document | Add-Member -NotePropertyName "optimizationDefaultsVersion" -NotePropertyValue $script:CurrentOptimizationDefaultsVersion -Force
    return $true
}

function Invoke-RuntimeConfigMigration {
    if (-not (Test-Path -LiteralPath $configPath)) {
        Write-Host "TURBOISM_CONFIG absent"
        return
    }
    $document = Read-RuntimeConfigForMigration
    $schema = $null
    try { $schema = Get-RuntimeConfigSchemaVersion $document } catch { }
    $wasValid = $false
    try {
        Assert-RuntimeConfigV1 $document
        $wasValid = $true
    }
    catch { }
    if ($wasValid) {
        if (-not (Invoke-OptimizationDefaultsMigration $document)) {
            Write-Host "TURBOISM_CONFIG unchanged schemaVersion=1"
            return
        }
        $migrated = $document
        Assert-RuntimeConfigV1 $migrated
    }
    else {
        $migrated = Convert-RuntimeConfigToV1 $document
        [void](Invoke-OptimizationDefaultsMigration $migrated)
        Assert-RuntimeConfigV1 $migrated
        Save-RuntimeConfigPreNormalizeBackup
    }
    Write-RuntimeConfigAtomic $migrated
    if ($wasValid) {
        Write-Host ("TURBOISM_CONFIG migrated-defaults optimizationDefaultsVersion={0}" -f $script:CurrentOptimizationDefaultsVersion)
    }
    else {
        Write-Host ("TURBOISM_CONFIG migrated from={0} to=1" -f $(if ($null -ne $schema) { $schema } else { "unknown" }))
    }
}

$script:InstallerPluginIdPattern = '^[a-z][a-z0-9-]*(\.[a-z][a-z0-9-]*)+$'
$script:MaxInstallerPluginIdFileBytes = 65536

function Convert-InstallerPluginIdList {
    param(
        [string]$Text,
        [string]$Name
    )

    if ([string]::IsNullOrWhiteSpace($Text)) { return @() }
    $seen = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    $result = New-Object 'System.Collections.Generic.List[string]'
    foreach ($raw in $Text.Split(';')) {
        $id = $raw.Trim()
        if ([string]::IsNullOrWhiteSpace($id) `
            -or $id -cnotmatch $script:InstallerPluginIdPattern) {
            throw "$Name contains an invalid plugin id"
        }
        if ($seen.Add($id)) { [void]$result.Add($id) }
    }
    return $result.ToArray()
}

# Reads a newline-delimited plugin id list from an installer-staged temp file to avoid NSIS string limits.
function Read-InstallerPluginIdListFile {
    param(
        [string]$Path,
        [string]$Name
    )

    if (-not (Test-CubismNormalFile $Path)) {
        throw "$Name file is missing or not a normal file"
    }
    $bytes = [System.IO.File]::ReadAllBytes($Path)
    if ($bytes.Length -gt $script:MaxInstallerPluginIdFileBytes) {
        throw "$Name file exceeds 64 KiB"
    }
    try {
        $utf8 = New-Object System.Text.UTF8Encoding($false, $true)
        $text = $utf8.GetString($bytes)
        if ($text.Length -gt 0 -and $text[0] -eq [char]0xFEFF) {
            $text = $text.Substring(1)
        }
    }
    catch {
        throw "$Name file is not valid UTF-8"
    }
    $seen = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    $result = New-Object 'System.Collections.Generic.List[string]'
    foreach ($raw in ($text -split "`r?`n")) {
        $id = $raw.Trim()
        if ([string]::IsNullOrEmpty($id)) { continue }
        if ($id -cnotmatch $script:InstallerPluginIdPattern) {
            throw "$Name contains an invalid plugin id"
        }
        if ($seen.Add($id)) { [void]$result.Add($id) }
    }
    return $result.ToArray()
}

function Resolve-InstallerPluginIdList {
    param(
        [string]$InlineText,
        [string]$FilePath,
        [string]$Name
    )

    $hasInline = -not [string]::IsNullOrWhiteSpace($InlineText)
    $hasFile = -not [string]::IsNullOrWhiteSpace($FilePath)
    if ($hasInline -and $hasFile) {
        throw "$Name cannot specify both inline ids and a file"
    }
    if ($hasFile) {
        return @(Read-InstallerPluginIdListFile $FilePath $Name)
    }
    return @(Convert-InstallerPluginIdList $InlineText $Name)
}

function Test-RuntimeStringSetEquals {
    param(
        [string[]]$First,
        [string[]]$Second
    )

    $left = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    $right = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    foreach ($value in @($First)) { [void]$left.Add($value) }
    foreach ($value in @($Second)) { [void]$right.Add($value) }
    return $left.SetEquals($right)
}

# When config.json survives an uninstall and the user reinstalls, launcher.graalVmPath may still
# point at the deleted installation. The field is removed when the target java.exe is absent, so the
# runtime falls back to the default detection. The function returns whether it removed the field.
function Remove-StaleGraalVmPath {
    param([object]$Document)
    $launcher = $Document.PSObject.Properties["launcher"]
    if ($null -eq $launcher -or $launcher.Value -isnot [pscustomobject]) { return $false }
    $pathProperty = $launcher.Value.PSObject.Properties["graalVmPath"]
    if ($null -eq $pathProperty -or $pathProperty.Value -isnot [string]) { return $false }
    $value = $pathProperty.Value.Trim()
    if ($value.Length -eq 0) { return $false }
    try {
        $java = $value
        if (Test-Path -LiteralPath $value -PathType Container) {
            $java = if ((Split-Path -Leaf $value) -ieq "bin") { Join-Path $value "java.exe" } else { Join-Path $value "bin\java.exe" }
        }
        if (Test-Path -LiteralPath $java -PathType Leaf) { return $false }
    }
    catch { return $false }
    $launcher.Value.PSObject.Properties.Remove("graalVmPath")
    Write-Host "TURBOISM_CONFIG dropped stale launcher.graalVmPath"
    return $true
}

function Remove-StaleGraalVmPreference {
    # A saved GraalVM preference without a runtime warns and falls back on every launch, so the
    # installer moves it back to bundled Java exactly like a stale custom path. The caller runs
    # Remove-StaleGraalVmPath first, so a remaining custom path already pointed at a real java.exe.
    param([object]$Document)
    $launcher = $Document.PSObject.Properties["launcher"]
    if ($null -eq $launcher -or $launcher.Value -isnot [pscustomobject]) { return $false }
    $jvmProperty = $launcher.Value.PSObject.Properties["cubismJvm"]
    if ($null -eq $jvmProperty -or $jvmProperty.Value -isnot [string]) { return $false }
    if ($jvmProperty.Value -cne "graalvm") { return $false }
    foreach ($candidate in @(
            (Join-Path $turboismHome "graal\runtime\bin\java.exe"),
            (Join-Path $turboismHome "graalvm\bin\java.exe"))) {
        if (Test-Path -LiteralPath $candidate -PathType Leaf) { return $false }
    }
    $pathProperty = $launcher.Value.PSObject.Properties["graalVmPath"]
    if ($null -ne $pathProperty -and $pathProperty.Value -is [string] -and
        $pathProperty.Value.Trim().Length -gt 0) { return $false }
    $jvmProperty.Value = "bundled"
    Write-Host "TURBOISM_CONFIG moved stale launcher.cubismJvm to bundled"
    return $true
}

function Invoke-InstallerPluginSelection {
    if ($Variant -ieq "thin") {
        # Thin installer: zero bundled first-party plugins.
        # Leaves existing plugins/ untouched and preserves existing disabledPlugins (minus retired).
        $hadConfig = Test-Path -LiteralPath $configPath
        $wasValid = $false
        if ($hadConfig) {
            $document = Read-RuntimeConfigForMigration
            try {
                Assert-RuntimeConfigV1 $document
                $wasValid = $true
            }
            catch {
                $document = Convert-RuntimeConfigToV1 $document
            }
        }
        else {
            $document = [pscustomobject][ordered]@{
                format = "turboism.runtime.config"
                schemaVersion = 1
                optimizationDefaultsVersion = $script:CurrentOptimizationDefaultsVersion
                worktreeId = "turboism-runtime"
                pluginDirs = @("plugins")
                useTextIcon = $false
                launcher = [pscustomobject][ordered]@{ cubismJvm = "bundled" }
            }
            Assert-RuntimeConfigV1 $document
        }

        $defaultsMigrated = Invoke-OptimizationDefaultsMigration $document
        $staleGraal = Remove-StaleGraalVmPath $document
        $staleJvm = Remove-StaleGraalVmPreference $document
        $existing = @()
        $existingProperty = $document.PSObject.Properties["disabledPlugins"]
        if ($null -ne $existingProperty) {
            Assert-RuntimeStringArray $existingProperty.Value "disabledPlugins"
            $existing = @($existingProperty.Value)
        }

        $retired = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
        foreach ($id in Get-TurboismRetiredPluginIds) { [void]$retired.Add($id) }
        $desiredSet = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
        foreach ($id in $existing) {
            if (-not $retired.Contains($id)) {
                [void]$desiredSet.Add($id)
            }
        }
        $desiredList = New-Object 'System.Collections.Generic.List[string]'
        foreach ($id in $desiredSet) { [void]$desiredList.Add($id) }
        $desiredList.Sort([System.StringComparer]::Ordinal)
        $desired = [string[]]$desiredList.ToArray()

        if ($hadConfig -and $wasValid -and -not $staleGraal -and -not $staleJvm -and -not $defaultsMigrated `
            -and (Test-RuntimeStringSetEquals ([string[]]$existing) $desired)) {
            Write-Host "TURBOISM_CONFIG unchanged schemaVersion=1 selection=current"
            return
        }

        if ($desired.Count -eq 0) {
            if ($null -ne $existingProperty) {
                $document.PSObject.Properties.Remove("disabledPlugins")
            }
        }
        elseif ($null -ne $existingProperty) {
            $existingProperty.Value = $desired
        }
        else {
            $document | Add-Member -NotePropertyName "disabledPlugins" -NotePropertyValue $desired
        }
        Assert-RuntimeConfigV1 $document
        if ($hadConfig -and -not $wasValid) { Save-RuntimeConfigPreNormalizeBackup }
        Write-RuntimeConfigAtomic $document
        Write-Host "TURBOISM_CONFIG updated selection=thin"
        return
    }

    $bundled = @(Resolve-InstallerPluginIdList $BundledPluginIds $BundledPluginIdsFile "BundledPluginIds")
    $requestedDisabled = @(Resolve-InstallerPluginIdList $DisabledPluginIds $DisabledPluginIdsFile "DisabledPluginIds")
    if ($bundled.Count -eq 0) { throw "BundledPluginIds is empty" }

    $bundledSet = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    foreach ($id in $bundled) { [void]$bundledSet.Add($id) }
    foreach ($id in $requestedDisabled) {
        if (-not $bundledSet.Contains($id)) {
            throw "DisabledPluginIds contains a plugin that is not bundled: $id"
        }
    }

    $hadConfig = Test-Path -LiteralPath $configPath
    $wasValid = $false
    if ($hadConfig) {
        $document = Read-RuntimeConfigForMigration
        try {
            Assert-RuntimeConfigV1 $document
            $wasValid = $true
        }
        catch {
            # Compatible path: an older or newer schema, an unknown field, and an illegal value all
            # normalize to v1 instead of aborting the installation before the payload write.
            $document = Convert-RuntimeConfigToV1 $document
        }
    }
    else {
        $document = [pscustomobject][ordered]@{
            format = "turboism.runtime.config"
            schemaVersion = 1
            optimizationDefaultsVersion = $script:CurrentOptimizationDefaultsVersion
            worktreeId = "turboism-runtime"
            pluginDirs = @("plugins")
            useTextIcon = $false
            launcher = [pscustomobject][ordered]@{ cubismJvm = "bundled" }
        }
        Assert-RuntimeConfigV1 $document
    }

    $defaultsMigrated = Invoke-OptimizationDefaultsMigration $document
    $staleGraal = Remove-StaleGraalVmPath $document
    $staleJvm = Remove-StaleGraalVmPreference $document
    $existing = @()
    $existingProperty = $document.PSObject.Properties["disabledPlugins"]
    if ($null -ne $existingProperty) {
        Assert-RuntimeStringArray $existingProperty.Value "disabledPlugins"
        $existing = @($existingProperty.Value)
    }

    $retired = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    foreach ($id in Get-TurboismRetiredPluginIds) { [void]$retired.Add($id) }
    $desiredSet = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    # A full install applies the current checkbox selection: a checked bundled plugin is
    # enabled, an unchecked one is disabled, and ids outside the bundle keep their state.
    foreach ($id in $existing) {
        if (-not $retired.Contains($id) -and -not $bundledSet.Contains($id)) {
            [void]$desiredSet.Add($id)
        }
    }
    foreach ($id in $requestedDisabled) { [void]$desiredSet.Add($id) }
    $desiredList = New-Object 'System.Collections.Generic.List[string]'
    foreach ($id in $desiredSet) { [void]$desiredList.Add($id) }
    $desiredList.Sort([System.StringComparer]::Ordinal)
    $desired = [string[]]$desiredList.ToArray()

    if ($hadConfig -and $wasValid -and -not $staleGraal -and -not $staleJvm -and -not $defaultsMigrated `
        -and (Test-RuntimeStringSetEquals ([string[]]$existing) $desired)) {
        Write-Host "TURBOISM_CONFIG unchanged schemaVersion=1 selection=current"
        return
    }

    if ($desired.Count -eq 0) {
        if ($null -ne $existingProperty) {
            $document.PSObject.Properties.Remove("disabledPlugins")
        }
    }
    elseif ($null -ne $existingProperty) {
        $existingProperty.Value = $desired
    }
    else {
        Add-Member -InputObject $document -MemberType NoteProperty `
            -Name "disabledPlugins" -Value $desired
    }

    Assert-RuntimeConfigV1 $document
    if ($hadConfig -and -not $wasValid) { Save-RuntimeConfigPreNormalizeBackup }
    Write-RuntimeConfigAtomic $document
    Write-Host "TURBOISM_CONFIG selection-applied disabled=$($desired.Count)"
}

function Test-CurrentProcessElevated {
    try {
        $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
        $principal = New-Object Security.Principal.WindowsPrincipal($identity)
        return $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
    }
    catch { return $false }
}

# Distinct exit codes let the installer tell a declined/unanswered UAC prompt
# apart from a failed BAT integration (exit code 1).
$script:ElevationCanceledExitCode = 3
$script:ElevationTimeoutExitCode = 4
# Completed, but at least one BAT needs a user decision; the install itself succeeded.
$script:BatIntegrationAttentionExitCode = 6

# An unanswered elevation prompt must never block the caller indefinitely. The
# installer shows the matching localized timeout notice, which states one minute.
$script:ElevationTimeoutMilliseconds = 60000

function Test-ElevationCancelledException {
    param([System.Exception]$Exception)
    $localizedCancel = ""
    try {
        $localizedCancel = ([System.ComponentModel.Win32Exception]::new(1223).Message).TrimEnd('.', [char]0x3002, ' ')
    }
    catch {
        $localizedCancel = ""
    }
    $cursor = $Exception
    while ($null -ne $cursor) {
        if ($cursor -is [System.ComponentModel.Win32Exception] -and $cursor.NativeErrorCode -eq 1223) {
            return $true
        }
        # Windows PowerShell 5.1 Start-Process wraps ERROR_CANCELLED in InvalidOperationException
        # without forwarding Win32Exception as InnerException; match the OS-localized message text.
        if ($cursor -is [System.InvalidOperationException] `
            -and -not [string]::IsNullOrWhiteSpace($localizedCancel) `
            -and -not [string]::IsNullOrWhiteSpace($cursor.Message) `
            -and $cursor.Message.Contains($localizedCancel)) {
            return $true
        }
        $cursor = $cursor.InnerException
    }
    return $false
}

function Invoke-OwnedElevatedProcess {
    param(
        [string]$FilePath,
        [string]$Arguments,
        [long]$OwnerHandle,
        [uint32]$TimeoutMs
    )
    if (-not ('Turboism.ElevatedShell' -as [type])) {
        Add-Type -Language CSharp -TypeDefinition @'
using System;
using System.ComponentModel;
using System.Runtime.InteropServices;

namespace Turboism {
    public static class ElevatedShell {
        private const uint SEE_MASK_NOCLOSEPROCESS = 0x00000040;
        // ShellExecuteExW runs its own work on a worker thread unless the caller asks for
        // synchronous completion. This helper waits on the returned handle, so the launch
        // must finish before the wait begins.
        private const uint SEE_MASK_NOASYNC = 0x00000100;
        private const uint WAIT_OBJECT_0 = 0x00000000;
        private const uint WAIT_TIMEOUT = 0x00000102;
        private const int SW_HIDE = 0;

        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
        private struct SHELLEXECUTEINFOW {
            public int cbSize;
            public uint fMask;
            public IntPtr hwnd;
            [MarshalAs(UnmanagedType.LPWStr)] public string lpVerb;
            [MarshalAs(UnmanagedType.LPWStr)] public string lpFile;
            [MarshalAs(UnmanagedType.LPWStr)] public string lpParameters;
            [MarshalAs(UnmanagedType.LPWStr)] public string lpDirectory;
            public int nShow;
            public IntPtr hInstApp;
            public IntPtr lpIDList;
            [MarshalAs(UnmanagedType.LPWStr)] public string lpClass;
            public IntPtr hkeyClass;
            public uint dwHotKey;
            public IntPtr hIconOrMonitor;
            public IntPtr hProcess;
        }

        [DllImport("shell32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        private static extern bool ShellExecuteExW(ref SHELLEXECUTEINFOW lpExecInfo);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern uint WaitForSingleObject(IntPtr hHandle, uint dwMilliseconds);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool GetExitCodeProcess(IntPtr hProcess, out uint lpExitCode);

        [DllImport("kernel32.dll", SetLastError = true)]
        private static extern bool CloseHandle(IntPtr hObject);

        [DllImport("kernel32.dll")]
        private static extern uint GetProcessId(IntPtr hProcess);

        public sealed class Outcome {
            public bool TimedOut { get; set; }
            public int ExitCode { get; set; }
            public uint ProcessId { get; set; }
        }

        public static Outcome Run(string file, string arguments, long ownerHwnd, uint timeoutMs) {
            var sei = new SHELLEXECUTEINFOW();
            sei.cbSize = Marshal.SizeOf(typeof(SHELLEXECUTEINFOW));
            sei.fMask = SEE_MASK_NOCLOSEPROCESS | SEE_MASK_NOASYNC;
            sei.hwnd = ownerHwnd != 0 ? new IntPtr(ownerHwnd) : IntPtr.Zero;
            sei.lpVerb = "runas";
            sei.lpFile = file;
            sei.lpParameters = arguments;
            sei.nShow = SW_HIDE;
            if (!ShellExecuteExW(ref sei)) {
                throw new Win32Exception(Marshal.GetLastWin32Error());
            }
            if (sei.hProcess == IntPtr.Zero) {
                throw new InvalidOperationException("ShellExecuteExW succeeded without returning a process handle");
            }
            try {
                uint pid = GetProcessId(sei.hProcess);
                uint wait = WaitForSingleObject(sei.hProcess, timeoutMs);
                if (wait == WAIT_TIMEOUT) {
                    return new Outcome { TimedOut = true, ProcessId = pid };
                }
                if (wait != WAIT_OBJECT_0) {
                    throw new Win32Exception(Marshal.GetLastWin32Error());
                }
                uint code;
                if (!GetExitCodeProcess(sei.hProcess, out code)) {
                    throw new Win32Exception(Marshal.GetLastWin32Error());
                }
                return new Outcome { TimedOut = false, ExitCode = unchecked((int)code), ProcessId = pid };
            } finally {
                CloseHandle(sei.hProcess);
            }
        }
    }
}
'@ -ErrorAction Stop
    }
    return [Turboism.ElevatedShell]::Run($FilePath, $Arguments, $OwnerHandle, $TimeoutMs)
}

function Invoke-ElevatedConfiguratorMode {
    param(
        [string]$Mode,
        [long]$OwnerHandle = $OwnerHwnd
    )
    if (@("IntegrateBat", "DisableBat", "Cleanup") -notcontains $Mode) { throw "invalid elevated mode" }
    $powershell = Join-Path $PSHOME "powershell.exe"
    if (-not (Test-Path -LiteralPath $powershell -PathType Leaf)) { $powershell = (Get-Process -Id $PID).Path }
    $quotedScript = '"' + $scriptPath.Replace('"', '\"') + '"'
    $quotedHome = '"' + $turboismHome.Replace('"', '\"') + '"'
    $arguments = '-NoProfile -NonInteractive -ExecutionPolicy Bypass -File {0} -Home {1} -{2} -Elevated' -f $quotedScript, $quotedHome, $Mode
    if (-not [string]::IsNullOrWhiteSpace($InstallerDiscoverySnapshot)) {
        if ($InstallerDiscoverySnapshot -match '["\r\n]' -or $InstallerDiscoverySnapshotSha256 -notmatch '^[0-9a-fA-F]{64}$') {
            throw "invalid installer discovery handoff"
        }
        $arguments += ' -InstallerDiscoverySnapshot "{0}" -InstallerDiscoverySnapshotSha256 {1}' -f $InstallerDiscoverySnapshot, $InstallerDiscoverySnapshotSha256
    }
    Write-InstallerLog "ELEVATION_REQUEST" ("mode={0} pid={1} ownerHwnd={2} snapshot={3}" -f $Mode, $PID, $OwnerHandle, $InstallerDiscoverySnapshot)
    try {
        if ($OwnerHandle -ne 0) {
            # Attach UAC to the foreground installer/configurator HWND so Windows presents
            # the prompt visibly instead of burying it behind a windowless console child.
            $outcome = Invoke-OwnedElevatedProcess -FilePath $powershell -Arguments $arguments -OwnerHandle $OwnerHandle -TimeoutMs $script:ElevationTimeoutMilliseconds
            if ($outcome.TimedOut) {
                Write-InstallerLog "ELEVATION_TIMEOUT" ("mode={0} childPid={1}" -f $Mode, $outcome.ProcessId)
                return $script:ElevationTimeoutExitCode
            }
            Write-InstallerLog "ELEVATION_EXIT" ("mode={0} childPid={1} exitCode={2}" -f $Mode, $outcome.ProcessId, $outcome.ExitCode)
            if ($outcome.ExitCode -ne 0) {
                Write-Error ("Elevated configurator {0} failed with exit code {1}. Log: {2}" -f $Mode, $outcome.ExitCode, $installerLogPath) -ErrorAction Continue
            }
            return [int]$outcome.ExitCode
        }
        # This is a headless worker; keep UAC visible without opening a console.
        $process = Start-Process -FilePath $powershell -ArgumentList $arguments -Verb RunAs -WindowStyle Hidden -PassThru
        try {
            # An unanswered or hidden UAC prompt must not block the caller forever.
            if (-not $process.WaitForExit($script:ElevationTimeoutMilliseconds)) {
                Write-InstallerLog "ELEVATION_TIMEOUT" ("mode={0} childPid={1}" -f $Mode, $process.Id)
                return $script:ElevationTimeoutExitCode
            }
            $exitCode = $process.ExitCode
            if ($null -eq $exitCode) { throw "Elevated configurator returned no exit code" }
            Write-InstallerLog "ELEVATION_EXIT" ("mode={0} childPid={1} exitCode={2}" -f $Mode, $process.Id, $exitCode)
            if ($exitCode -ne 0) {
                Write-Error ("Elevated configurator {0} failed with exit code {1}. Log: {2}" -f $Mode, $exitCode, $installerLogPath) -ErrorAction Continue
            }
            return [int]$exitCode
        }
        finally { $process.Dispose() }
    }
    catch {
        if (Test-ElevationCancelledException $_.Exception) {
            Write-InstallerLog "ELEVATION_CANCELED" ("mode={0}" -f $Mode)
            return $script:ElevationCanceledExitCode
        }
        Write-InstallerLog "ELEVATION_FAILED" ("mode={0} type={1} error={2}" -f $Mode, $_.Exception.GetType().FullName, $_.Exception.Message)
        throw
    }
}

function Get-ConfiguratorBatPathsRequiringMutation {
    param(
        [object]$State,
        [object[]]$Candidates = @()
    )
    # Exclude BAT files whose managed block and original backup already match, avoiding unnecessary UAC prompts.
    $existing = @{}
    foreach ($record in @($State.BatIntegrations)) {
        if (-not [string]::IsNullOrWhiteSpace($record.Path)) {
            $existing[[System.IO.Path]::GetFullPath($record.Path)] = $record
        }
    }
    $selectedKeys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    $mutatingPaths = [System.Collections.Generic.List[string]]::new()
    foreach ($candidate in @($Candidates | Where-Object { $_.Selected -and $_.Selectable })) {
        foreach ($path in @($candidate.OfficialBat, $candidate.D3DBat)) {
            if ([string]::IsNullOrWhiteSpace($path)) { continue }
            $fullPath = [System.IO.Path]::GetFullPath($path)
            [void]$selectedKeys.Add($fullPath)
            $existingRecord = if ($existing.ContainsKey($fullPath)) { $existing[$fullPath] } else { $null }
            if (-not (Test-CubismBatFileAlreadyCurrent -TurboismHome $turboismHome -Path $path -D3DPath $candidate.D3DBat -ExistingRecord $existingRecord)) {
                [void]$mutatingPaths.Add($path)
            }
        }
    }
    foreach ($record in @($State.BatIntegrations)) {
        if ([string]::IsNullOrWhiteSpace($record.Path)) { continue }
        $fullPath = [System.IO.Path]::GetFullPath($record.Path)
        if (-not $selectedKeys.Contains($fullPath)) {
            [void]$mutatingPaths.Add($record.Path)
        }
    }
    return @($mutatingPaths)
}

function Test-ConfiguratorBatPathsRequireElevation {
    param([string[]]$Paths = @())
    # Skips UAC elevation when the current user can already modify every target BAT directly.
    if (Test-CurrentProcessElevated) { return $false }
    $targets = @($Paths | Where-Object { -not [string]::IsNullOrWhiteSpace($_) } | Sort-Object -Unique)
    if ($targets.Count -eq 0) { return $false }
    return -not (Test-CubismBatPathsWritable -Paths $targets)
}

function Invoke-ConfiguratorBatIntegrationInProcess {
    param(
        [object]$State,
        [object[]]$Candidates
    )
    # Applies or updates BAT integrations in-process and writes updated state atomically.
    $selectedBatKeys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    foreach ($candidate in @($Candidates | Where-Object { $_.Selected -and $_.Selectable })) {
        foreach ($path in @($candidate.OfficialBat, $candidate.D3DBat)) {
            if (-not [string]::IsNullOrWhiteSpace($path)) { [void]$selectedBatKeys.Add([System.IO.Path]::GetFullPath($path)) }
        }
    }
    $retainedRecords = @($State.BatIntegrations | Where-Object { $selectedBatKeys.Contains([System.IO.Path]::GetFullPath($_.Path)) })
    $removedRecords = @($State.BatIntegrations | Where-Object { -not $selectedBatKeys.Contains([System.IO.Path]::GetFullPath($_.Path)) })
    if ($removedRecords.Count -gt 0) { Restore-CubismBatIntegrations -Records $removedRecords -TurboismHome $turboismHome }
    $adoptedBackupPaths = [System.Collections.Generic.List[string]]::new()
    $batIssues = [System.Collections.Generic.List[object]]::new()
    $records = @(Invoke-CubismBatIntegration -TurboismHome $turboismHome -Candidates $Candidates -ExistingRecords $retainedRecords -AdoptedBackupPaths $adoptedBackupPaths -Issues $batIssues)
    foreach ($path in $adoptedBackupPaths) { Write-InstallerLog "BAT_THIRD_PARTY_ADOPTED" $path }
    foreach ($issue in $batIssues) {
        Write-InstallerLog "BAT_INTEGRATION_ISSUE" ("code={0} path={1} detail={2}" -f $issue.Code, $issue.Path, $issue.Message)
        Write-InstallerLog "BAT_INTEGRATION_HINT" ("code={0} hint={1}" -f $issue.Code, (Get-CubismBatIssueHint $issue.Code))
        # Keep ownership of an untouched file so later cleanup can still restore it.
        foreach ($retained in @($retainedRecords | Where-Object { [System.IO.Path]::GetFullPath($_.Path) -ieq $issue.Path })) {
            if (@($records | Where-Object { [System.IO.Path]::GetFullPath($_.Path) -ieq $issue.Path }).Count -eq 0) { $records += $retained }
        }
    }
    Write-CubismInstallationState -StatePath $statePath -Candidates $Candidates -ManagedShortcuts $State.ManagedShortcuts -ManagedShortcutHashes $State.ManagedShortcutHashes -ShortcutTakeovers $State.ShortcutTakeovers -BatIntegrations $records -LaunchMode $State.LaunchMode
    Write-InstallerLog "BAT_INTEGRATION_OK" ("applied={0} restored={1} adopted={2} attention={3}" -f $records.Count, $removedRecords.Count, $adoptedBackupPaths.Count, $batIssues.Count)
    Write-Host "TURBOISM_BAT_INTEGRATION applied=$($records.Count) restored=$($removedRecords.Count) attention=$($batIssues.Count)"
    if ($batIssues.Count -gt 0) { return $script:BatIntegrationAttentionExitCode }
    return 0
}

function Get-ConfiguratorCandidates {
    param([object]$State, [switch]$DiscoverIfMissing)
    if (-not [string]::IsNullOrWhiteSpace($InstallerDiscoverySnapshot)) {
        $candidates = @(Read-CubismInstallerSnapshot -TurboismHome $turboismHome -SnapshotPath $InstallerDiscoverySnapshot -ExpectedSha256 $InstallerDiscoverySnapshotSha256)
        Write-InstallerLog "DISCOVERY_SNAPSHOT_REUSED" "candidates=$($candidates.Count)"
    }
    else {
        $roots = @($State.Installations | ForEach-Object { $_.Root })
        if ($DiscoverIfMissing) { $roots = @(Get-CubismDiscoveryRoots -SavedRoots $roots) }
        # Standalone headless operations validate only already saved roots.
        # Broad discovery belongs to explicit initialization or the GUI rescan.
        $candidates = @(Get-CubismInstallations -Roots $roots -TurboismHome $turboismHome)
    }
    return @(Merge-CubismSelection -Candidates $candidates -SavedInstallations $State.Installations)
}

$hasInstallerSnapshot = -not [string]::IsNullOrWhiteSpace($InstallerDiscoverySnapshot)
$hasInstallerSnapshotHash = -not [string]::IsNullOrWhiteSpace($InstallerDiscoverySnapshotSha256)
if ($hasInstallerSnapshot -ne $hasInstallerSnapshotHash -or
    ($hasInstallerSnapshot -and -not ($InitializeSelection -or $IntegrateBat -or $DisableBat -or $EnableShortcuts -or $DisableShortcuts -or $InitializeReceipt))) {
    throw "installer discovery snapshot and digest require an initialization or launch-configuration operation"
}

if (@(@(
    $Cleanup, $RetirePlugins, $ResetUpdateState, $IntegrateBat, $DisableBat, $EnableShortcuts,
    $DisableShortcuts, $InitializeSelection, $MigrateConfig, $ApplyInstallerSelection, $InitializeReceipt
) | Where-Object { $_ }).Count -gt 1) {
    Write-Error "Configurator operation switches are mutually exclusive"
    exit 1
}
if ($RefreshReceipt -and -not $InitializeSelection) {
    Write-Error "RefreshReceipt requires InitializeSelection"
    exit 1
}
if ($SkipReceipt -and -not $InitializeSelection) {
    Write-Error "SkipReceipt requires InitializeSelection"
    exit 1
}
if (-not [string]::IsNullOrWhiteSpace($InstallerSelectedIndicesFile) -and -not $InitializeSelection) {
    Write-Error "InstallerSelectedIndicesFile requires InitializeSelection"
    exit 1
}
if ($RefreshReceipt -and $SkipReceipt) {
    Write-Error "RefreshReceipt and SkipReceipt are mutually exclusive"
    exit 1
}
if (-not $ApplyInstallerSelection -and (
    -not [string]::IsNullOrWhiteSpace($BundledPluginIds) `
    -or -not [string]::IsNullOrWhiteSpace($DisabledPluginIds) `
    -or -not [string]::IsNullOrWhiteSpace($BundledPluginIdsFile) `
    -or -not [string]::IsNullOrWhiteSpace($DisabledPluginIdsFile)
)) {
    Write-Error "Installer plugin id arguments require ApplyInstallerSelection"
    exit 1
}
if ($MigrateConfig) {
    try {
        Invoke-RuntimeConfigMigration
        exit 0
    }
    catch {
        Write-Error ("CONFIG_MIGRATION_FAILED " + $_.Exception.Message)
        exit 1
    }
}
if ($ApplyInstallerSelection) {
    try {
        Invoke-InstallerPluginSelection
        exit 0
    }
    catch {
        Write-Error ("CONFIG_SELECTION_FAILED " + $_.Exception.Message)
        exit 1
    }
}

try { New-Item -ItemType Directory -Path $installerLogDir -Force | Out-Null } catch { }
Write-InstallerLog "CONFIGURATOR_START" ("pid={0} elevated={1} integrateBat={2} disableBat={3} cleanup={4}" -f $PID, [bool]$Elevated, [bool]$IntegrateBat, [bool]$DisableBat, [bool]$Cleanup)

if ($Cleanup) {
    try {
        if (Test-Path -LiteralPath $statePath) {
            # A damaged state file must never block an uninstall. Elevate only when a
            # recognized BAT block still needs one write.
            $cleanupState = Read-CubismInstallationState -StatePath $statePath
            $cleanupRoots = if ($cleanupState.Valid) {
                @($cleanupState.Installations | Where-Object { $_.Selected } | ForEach-Object { $_.Root })
            } else { @((Read-CubismInstallationStateSalvage -StatePath $statePath).Roots) }
            $needsElevation = if ($cleanupState.Valid) {
                $cleanupBatPaths = @($cleanupState.BatIntegrations | ForEach-Object { $_.Path })
                ($cleanupState.BatIntegrations.Count -gt 0) -and (Test-ConfiguratorBatPathsRequireElevation -Paths $cleanupBatPaths)
            } else {
                $salvageCandidates = @(Get-CubismBatIntegrationCandidates -Roots $cleanupRoots)
                $salvagePending = Test-CubismBatIntegrationPending -TurboismHome $turboismHome -Candidates $salvageCandidates
                $salvageBatPaths = @($salvageCandidates | ForEach-Object { @($_.OfficialBat, $_.D3DBat) } | Where-Object { -not [string]::IsNullOrWhiteSpace($_) })
                $salvagePending -and (Test-ConfiguratorBatPathsRequireElevation -Paths $salvageBatPaths)
            }
            if (-not $Elevated -and $needsElevation) {
                exit (Invoke-ElevatedConfiguratorMode -Mode "Cleanup")
            }
            Invoke-CubismManagedCleanup -TurboismHome $turboismHome -StatePath $statePath
        }
        else {
            Remove-CubismEmptyBackupDirectories -TurboismHome $turboismHome
        }
        exit 0
    }
    catch {
        Write-ConfiguratorFailure $_
        exit 1
    }
}
if ($RetirePlugins) {
    try {
        Remove-TurboismRetiredPlugins -TurboismHome $turboismHome
        exit 0
    }
    catch {
        Write-ConfiguratorFailure $_
        exit 1
    }
}
if ($ResetUpdateState) {
    try {
        Clear-TurboismFrameworkUpdateState -TurboismHome $turboismHome
        Write-InstallerLog "UPDATE_STATE_RESET"
        exit 0
    }
    catch {
        Write-ConfiguratorFailure $_
        exit 1
    }
}
if ($InitializeReceipt) {
    try {
        $bootstrapScript = Join-Path $scriptDir "bootstrap-receipt.ps1"
        if (-not (Test-Path -LiteralPath $bootstrapScript -PathType Leaf)) {
            $bootstrapScript = Join-Path $turboismHome "bootstrap-receipt.ps1"
        }
        if (-not (Test-Path -LiteralPath $bootstrapScript -PathType Leaf)) {
            throw "bootstrap-receipt.ps1 not found in $scriptDir or $turboismHome"
        }
        $bArgs = @{
            HomePath = $turboismHome
        }
        if (-not [string]::IsNullOrWhiteSpace($ReceiptStage)) { $bArgs["StagePath"] = $ReceiptStage }
        if (-not [string]::IsNullOrWhiteSpace($ReceiptJava)) { $bArgs["JavaPath"] = $ReceiptJava }
        if (-not [string]::IsNullOrWhiteSpace($InstallerDiscoverySnapshot)) {
            $bArgs["DiscoverySnapshot"] = $InstallerDiscoverySnapshot
        }
        if (-not [string]::IsNullOrWhiteSpace($InstallerDiscoverySnapshotSha256)) {
            $bArgs["DiscoverySnapshotSha256"] = $InstallerDiscoverySnapshotSha256
        }
        & $bootstrapScript @bArgs
        exit $LASTEXITCODE
    }
    catch {
        Write-ConfiguratorFailure $_
        exit 1
    }
}
if ($InitializeSelection) {
    try {
        $state = Read-CubismInstallationState -StatePath $statePath
        if (-not $state.Valid) { throw "Managed installation state is invalid: $($state.Error)" }
        $candidates = @(Get-ConfiguratorCandidates -State $state -DiscoverIfMissing)
        if (-not [string]::IsNullOrWhiteSpace($InstallerSelectedIndicesFile)) {
            $candidates = @(Set-CubismInstallerSelectedIndices -Candidates $candidates -SelectionFilePath $InstallerSelectedIndicesFile)
            Write-InstallerLog "INSTALLER_SELECTION_APPLIED" ("selected={0} total={1}" -f @($candidates | Where-Object { $_.Selected -and $_.Selectable }).Count, @($candidates | Where-Object { $_.Selectable }).Count)
        }
        Write-CubismInstallationState -StatePath $statePath -Candidates $candidates -ManagedShortcuts $state.ManagedShortcuts -ManagedShortcutHashes $state.ManagedShortcutHashes -ShortcutTakeovers $state.ShortcutTakeovers -BatIntegrations $state.BatIntegrations -LaunchMode $state.LaunchMode
        Write-Host "TURBOISM_CUBISM_SELECTION selected=$(@($candidates | Where-Object { $_.Selected -and $_.Selectable }).Count)"

        # Initialize receipt when signed bootstrap documents belong to this package.
        if (-not $SkipReceipt) {
            $bootstrapScript = Join-Path $scriptDir "bootstrap-receipt.ps1"
            if (-not (Test-Path -LiteralPath $bootstrapScript -PathType Leaf)) {
                $bootstrapScript = Join-Path $turboismHome "bootstrap-receipt.ps1"
            }
            if (Test-Path -LiteralPath $bootstrapScript -PathType Leaf) {
                $bArgs = @{
                    HomePath = $turboismHome
                    PassThru = $true
                }
                if (-not [string]::IsNullOrWhiteSpace($InstallerDiscoverySnapshot)) {
                    $bArgs["DiscoverySnapshot"] = $InstallerDiscoverySnapshot
                }
                if (-not [string]::IsNullOrWhiteSpace($InstallerDiscoverySnapshotSha256)) {
                    $bArgs["DiscoverySnapshotSha256"] = $InstallerDiscoverySnapshotSha256
                }
                if ($RefreshReceipt) {
                    $bArgs["RefreshExisting"] = $true
                }
                $receiptOutput = @(& $bootstrapScript @bArgs)
                $receiptResult = if ($receiptOutput.Count -eq 0) { $null } else { $receiptOutput[$receiptOutput.Count - 1] }
                $receiptSuccess = $null -ne $receiptResult -and [bool]$receiptResult.Success
                if (-not $receiptSuccess) {
                    $receiptExitCode = if ($null -ne $receiptResult -and $null -ne $receiptResult.ExitCode) { [int]$receiptResult.ExitCode } elseif ($LASTEXITCODE -ne 0) { [int]$LASTEXITCODE } else { 1 }
                    $receiptDetail = if ($null -ne $receiptResult -and -not [string]::IsNullOrWhiteSpace($receiptResult.Output)) { ($receiptResult.Output -replace '[\r\n]+', ' ').Trim() } else { "" }
                    Write-InstallerLog "BOOTSTRAP_RECEIPT_FAILED" ("exitCode={0} detail={1}" -f $receiptExitCode, $receiptDetail)
                    $errorDetail = if ([string]::IsNullOrWhiteSpace($receiptDetail)) { "" } else { ": $receiptDetail" }
                    Write-Error "Bootstrap receipt initialization failed with exit code $receiptExitCode$errorDetail"
                    exit $receiptExitCode
                }
            }
        }
        $allowConfigAclElevation = [Environment]::UserInteractive -and ($env:TURBOISM_NO_UAC_REPAIR -ne '1')
        $configRepair = Repair-TurboismConfigDirectoryPermissions -TurboismHome $turboismHome -AllowElevation:$allowConfigAclElevation
        if ($configRepair.Repaired) {
            Write-InstallerLog "CONFIG_ACL_REPAIRED" ("path={0}" -f $configRepair.LockedPath)
        }
        elseif ($configRepair.Locked) {
            Write-InstallerLog "CONFIG_ACL_LOCKED" ("path={0} needsElevation={1}" -f $configRepair.LockedPath, $configRepair.NeedsElevation)
        }
        exit 0
    }
    catch {
        Write-ConfiguratorFailure $_
        exit 1
    }
}
if ($DisableBat -and -not $Elevated) {
    try {
        $disableBatState = Read-CubismInstallationState -StatePath $statePath
        if (-not $disableBatState.Valid) { throw "Managed installation state is invalid: $($disableBatState.Error)" }
        if ($disableBatState.BatIntegrations.Count -eq 0) { exit 0 }
        $disableBatPaths = @($disableBatState.BatIntegrations | ForEach-Object { $_.Path })
        if (Test-ConfiguratorBatPathsRequireElevation -Paths $disableBatPaths) {
            exit (Invoke-ElevatedConfiguratorMode -Mode "DisableBat")
        }
        Write-InstallerLog "ELEVATION_SKIPPED" ("mode=DisableBat paths={0}" -f $disableBatPaths.Count)
    }
    catch { Write-ConfiguratorFailure $_; exit 1 }
}
if ($IntegrateBat -and -not $Elevated) {
    try {
        $integrateState = Read-CubismInstallationState -StatePath $statePath
        if (-not $integrateState.Valid) { throw "Managed installation state is invalid: $($integrateState.Error)" }
        $integrateCandidates = @(Get-ConfiguratorCandidates -State $integrateState)
        $integrateBatPaths = @(Get-ConfiguratorBatPathsRequiringMutation -State $integrateState -Candidates $integrateCandidates)
        if (Test-ConfiguratorBatPathsRequireElevation -Paths $integrateBatPaths) {
            exit (Invoke-ElevatedConfiguratorMode -Mode "IntegrateBat")
        }
        Write-InstallerLog "ELEVATION_SKIPPED" ("mode=IntegrateBat paths={0}" -f $integrateBatPaths.Count)
    }
    catch { Write-ConfiguratorFailure $_; exit 1 }
}
if ($IntegrateBat -or $DisableBat -or $EnableShortcuts -or $DisableShortcuts) {
    try {
        $state = Read-CubismInstallationState -StatePath $statePath
        if (-not $state.Valid) { throw "Managed installation state is invalid: $($state.Error)" }
        $candidates = @(Get-ConfiguratorCandidates -State $state)
        if ($IntegrateBat) {
            $batExitCode = Invoke-ConfiguratorBatIntegrationInProcess -State $state -Candidates $candidates
            if ($batExitCode -ne 0) { exit $batExitCode }
        }
        elseif ($DisableBat) {
            if ($state.BatIntegrations.Count -gt 0) { Restore-CubismBatIntegrations -Records $state.BatIntegrations -TurboismHome $turboismHome }
            Remove-CubismUnrecordedBatIntegrations -TurboismHome $turboismHome -Candidates $candidates -RecordedPaths @($state.BatIntegrations | ForEach-Object { $_.Path })
            Write-CubismInstallationState -StatePath $statePath -Candidates $candidates -ManagedShortcuts $state.ManagedShortcuts -ManagedShortcutHashes $state.ManagedShortcutHashes -ShortcutTakeovers $state.ShortcutTakeovers -LaunchMode $state.LaunchMode
            Write-InstallerLog "BAT_INTEGRATION_RESTORED" ("restored={0}" -f $state.BatIntegrations.Count)
            Write-Host "TURBOISM_BAT_INTEGRATION restored=$($state.BatIntegrations.Count)"
        }
        elseif ($EnableShortcuts) {
            $launch = Invoke-CubismLaunchConfiguration -TurboismHome $turboismHome -StatePath $statePath -Candidates $candidates -LaunchMode "independent" -ExistingState $state
            Write-Host "TURBOISM_SHORTCUT_INTEGRATION enabled=$($launch.ManagedShortcuts.Count)"
        }
        else {
            Disable-CubismShortcutIntegration -TurboismHome $turboismHome -StatePath $statePath -Candidates $candidates -ExistingState $state
            Write-Host "TURBOISM_SHORTCUT_INTEGRATION disabled"
        }
        exit 0
    }
    catch {
        Write-ConfiguratorFailure $_
        exit 1
    }
}

Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$uiLang = [System.Threading.Thread]::CurrentThread.CurrentUICulture.TwoLetterISOLanguageName
$uiStrings = @{
    en = @{
        FormTitle = "Turboism Configuration - {0}"; PluginsTab = "Plugins"; CubismTab = "Cubism installations"
        PluginPrompt = "Check the plugins to enable (unchecked ids are written to config.json):"
        CubismPrompt = "Select supported Cubism installations to manage and launch:"; Version = "Version"
        Ready = "Ready"; Compatible = "Compatible"; Detected = "Detected"; Invalid = "Invalid"; Unsupported = "Unsupported"; Selected = "selected"
        Rescan = "Rescan"; Add = "Add folder"; Remove = "Remove"; Save = "Save"; Cancel = "Cancel"
        LaunchMode = "Launch mode"; Independent = "Independent shortcuts (recommended)"; Takeover = "Take over existing Cubism shortcuts"
        ShortcutIntegration = "Create or update Turboism launch shortcuts for selected Cubism installations"
        BatIntegration = "Modify selected official Cubism BAT files (backed up and reversible)"
        NoActivation = "No activation path is selected. Turboism will not load from shortcuts or official BAT files. Continue?"
        IndependentHelp = "Creates new Turboism-owned .lnk shortcuts. Existing Cubism shortcuts and official BAT files remain byte-identical."
        TakeoverHelp = "Replaces only existing .lnk shortcuts whose target exactly matches a selected official Cubism BAT. Originals are backed up and restored on cleanup; the official BAT files themselves are never edited."
        StatusNoPlugins = "No valid plugin jars found under plugins/."; StatusSaved = "Saved configuration ({0} Cubism installation(s))."
        StatusNoCubism = "No supported Cubism installation was found. Turboism remains usable; add one later."
        StateWarning = "Managed installation state is invalid; repair it before saving: {0}"
        AddTitle = "Select a Cubism installation folder"; RemovePrompt = "Select an installation to remove first."
        Saved = "Configuration saved."; SaveError = "Could not save configuration: {0}"
        TakeoverSummary = "Eligible: {0}; unmatched fallback: {1}; conflicts: {2}"
        TakeoverUnavailable = "Takeover preview unavailable; save will fail closed: {0}"
        IndependentSummary = "Independent mode: existing Cubism shortcuts are untouched."
        BatAttention = "Configuration saved, but some Cubism launch BAT files need your attention. The installation and the Turboism shortcuts still work. Follow the BAT_INTEGRATION_HINT lines in the log, then save again."
    }
    zh = @{
        FormTitle = "Turboism 配置 - {0}"; PluginsTab = "插件"; CubismTab = "Cubism 安装"
        PluginPrompt = "勾选要启用的插件（未勾选 id 将写入 config.json）："
        CubismPrompt = "选择要管理和启动的受支持 Cubism 安装："; Version = "版本"
        Ready = "就绪"; Compatible = "兼容"; Detected = "已识别"; Invalid = "无效"; Unsupported = "不支持"; Selected = "已选择"
        Rescan = "重新扫描"; Add = "添加文件夹"; Remove = "移除"; Save = "保存"; Cancel = "取消"
        LaunchMode = "启动模式"; Independent = "独立快捷方式（推荐）"; Takeover = "接管现有 Cubism 快捷方式"
        ShortcutIntegration = "为所选 Cubism 安装创建或更新 Turboism 启动快捷方式"
        BatIntegration = "修改所选 Cubism 官方 BAT（自动备份且可恢复）"
        NoActivation = "没有选择任何激活路径。Turboism 将无法通过快捷方式或官方 BAT 加载。仍要继续吗？"
        IndependentHelp = "新建由 Turboism 管理的 .lnk 快捷方式；现有 Cubism 快捷方式和官方 BAT 文件保持字节不变。"
        TakeoverHelp = "仅替换目标精确匹配所选官方 Cubism BAT 的现有 .lnk 快捷方式；原快捷方式会备份并在清理时恢复，官方 BAT 文件本身始终不会被改写。"
        StatusNoPlugins = "plugins/ 下没有有效插件 jar。"; StatusSaved = "配置已保存（{0} 个 Cubism 安装）。"
        StatusNoCubism = "未找到受支持的 Cubism 安装。Turboism 仍可使用；稍后可添加。"
        StateWarning = "托管安装状态无效；修复后才能保存：{0}"; AddTitle = "选择 Cubism 安装文件夹"
        RemovePrompt = "请先选择要移除的安装。"; Saved = "配置已保存。"; SaveError = "无法保存配置：{0}"
        TakeoverSummary = "可接管：{0}；未匹配回退：{1}；冲突：{2}"; TakeoverUnavailable = "无法预览接管；保存将安全失败：{0}"
        IndependentSummary = "独立模式：不修改现有 Cubism 快捷方式。"
        BatAttention = "配置已保存，但部分 Cubism 启动 BAT 需要你处理。安装与 Turboism 快捷方式仍可正常使用。请按日志中 BAT_INTEGRATION_HINT 行的步骤处理后重新保存。"
    }
    ja = @{
        FormTitle = "Turboism 設定 - {0}"; PluginsTab = "プラグイン"; CubismTab = "Cubism インストール"
        PluginPrompt = "有効にするプラグインを選択してください（未選択 id は config.json に書き込みます）："
        CubismPrompt = "管理して起動する対応 Cubism インストールを選択してください："; Version = "バージョン"
        Ready = "準備完了"; Compatible = "互換"; Detected = "検出"; Invalid = "不正"; Unsupported = "未対応"; Selected = "選択済み"
        Rescan = "再スキャン"; Add = "フォルダーを追加"; Remove = "削除"; Save = "保存"; Cancel = "キャンセル"
        LaunchMode = "起動モード"; Independent = "独立ショートカット（推奨）"; Takeover = "既存 Cubism ショートカットを引き継ぐ"
        ShortcutIntegration = "選択した Cubism 用の Turboism 起動ショートカットを作成または更新"
        BatIntegration = "選択した Cubism 公式 BAT を変更（バックアップして復元可能）"
        NoActivation = "有効化経路が選択されていません。ショートカットまたは公式 BAT から Turboism は読み込まれません。続行しますか？"
        IndependentHelp = "Turboism 所有の新しい .lnk だけを作成し、既存 Cubism ショートカットと公式 BAT のバイト列は変更しません。"
        TakeoverHelp = "選択した公式 Cubism BAT を正確に指す既存 .lnk だけを置換し、元のショートカットをバックアップして復元します。公式 BAT 自体は編集しません。"
        StatusNoPlugins = "plugins/ に有効な plugin jar がありません。"; StatusSaved = "設定を保存しました（Cubism {0} 件）。"
        StatusNoCubism = "対応する Cubism インストールが見つかりません。Turboism は利用でき、後で追加できます。"
        StateWarning = "管理対象インストール状態が不正です。修復するまで保存できません：{0}"; AddTitle = "Cubism インストールフォルダーを選択"
        RemovePrompt = "先に削除するインストールを選択してください。"; Saved = "設定を保存しました。"; SaveError = "設定を保存できません：{0}"
        TakeoverSummary = "対象：{0}；未一致の回退：{1}；競合：{2}"; TakeoverUnavailable = "引き継ぎプレビューを取得できません。保存は失敗します：{0}"
        IndependentSummary = "独立モード：既存の Cubism ショートカットは変更しません。"
        BatAttention = "設定は保存しましたが、一部の Cubism 起動 BAT は対応が必要です。インストールと Turboism のショートカットはそのまま利用できます。ログの BAT_INTEGRATION_HINT 行の手順を実行してから再度保存してください。"
    }
    ko = @{
        FormTitle = "Turboism 설정 - {0}"; PluginsTab = "플러그인"; CubismTab = "Cubism 설치"
        PluginPrompt = "사용할 플러그인을 선택하세요(선택하지 않은 id는 config.json에 기록됩니다):"
        CubismPrompt = "관리하고 시작할 지원되는 Cubism 설치를 선택하세요:"; Version = "버전"
        Ready = "준비됨"; Compatible = "호환"; Detected = "감지됨"; Invalid = "잘못됨"; Unsupported = "지원 안 함"; Selected = "선택됨"
        Rescan = "다시 검색"; Add = "폴더 추가"; Remove = "제거"; Save = "저장"; Cancel = "취소"
        LaunchMode = "시작 모드"; Independent = "독립 바로 가기(권장)"; Takeover = "기존 Cubism 바로 가기 인계"
        ShortcutIntegration = "선택한 Cubism 설치용 Turboism 시작 바로 가기 만들기 또는 업데이트"
        BatIntegration = "선택한 Cubism 공식 BAT 수정(바로 가기 생성 전에 백업하고 복원 가능)"
        NoActivation = "활성화 경로가 선택되지 않았습니다. Turboism은 바로 가기나 공식 BAT에서 로드되지 않습니다. 계속하시겠습니까?"
        IndependentHelp = "Turboism이 소유한 새 .lnk 바로 가기를 만듭니다. 기존 Cubism 바로 가기와 공식 BAT 파일은 바이트 단위로 그대로 유지됩니다."
        TakeoverHelp = "선택한 공식 Cubism BAT를 정확히 가리키는 기존 .lnk 바로 가기만 교체합니다. 원본은 백업되고 정리 시 복원되며, 공식 BAT 파일 자체는 수정하지 않습니다."
        StatusNoPlugins = "plugins/ 아래에 유효한 플러그인 jar가 없습니다."; StatusSaved = "설정을 저장했습니다(Cubism 설치 {0}개)."
        StatusNoCubism = "지원되는 Cubism 설치를 찾지 못했습니다. Turboism은 계속 사용할 수 있으며 나중에 추가할 수 있습니다."
        StateWarning = "관리형 설치 상태가 잘못되었습니다. 저장하기 전에 복구하세요: {0}"; AddTitle = "Cubism 설치 폴더 선택"
        RemovePrompt = "먼저 제거할 설치를 선택하세요."; Saved = "설정을 저장했습니다."; SaveError = "설정을 저장할 수 없습니다: {0}"
        TakeoverSummary = "인계 가능: {0}; 일치하지 않는 대체: {1}; 충돌: {2}"; TakeoverUnavailable = "인계 미리보기를 사용할 수 없습니다. 저장은 안전하게 실패합니다: {0}"
        IndependentSummary = "독립 모드: 기존 Cubism 바로 가기는 변경되지 않습니다."
        BatAttention = "설정은 저장했지만 일부 Cubism 시작 BAT에 처리할 항목이 있습니다. 설치와 Turboism 바로 가기는 그대로 사용할 수 있습니다. 로그의 BAT_INTEGRATION_HINT 줄에 있는 절차를 따른 뒤 다시 저장하세요."
    }
}
if (-not $uiStrings.ContainsKey($uiLang)) { $uiLang = "en" }
$S = $uiStrings[$uiLang]

function Read-PluginMeta {
    param([string]$JarPath)
    try {
        $zip = [System.IO.Compression.ZipFile]::OpenRead($JarPath)
        try {
            $entry = $zip.GetEntry("META-INF/turboism/plugin.json")
            if ($null -eq $entry) { return $null }
            $reader = New-Object System.IO.StreamReader($entry.Open(), [System.Text.Encoding]::UTF8)
            try { return (($reader.ReadToEnd()) | ConvertFrom-Json) }
            finally { $reader.Dispose() }
        }
        finally { $zip.Dispose() }
    }
    catch { return $null }
}

$plugins = @()
if (Test-CubismNormalDirectory $pluginDir) {
    Get-ChildItem -LiteralPath $pluginDir -Filter *.jar -File | Sort-Object Name | ForEach-Object {
        $meta = Read-PluginMeta $_.FullName
        if ($null -ne $meta -and $meta.id) { $plugins += [pscustomobject]@{ Id = [string]$meta.id; Name = [string]$meta.name; Version = [string]$meta.version; Jar = $_.Name } }
    }
}
$existingConfig = $null
if (Test-CubismNormalFile $configPath) {
    try { $existingConfig = Get-Content -LiteralPath $configPath -Raw -Encoding UTF8 | ConvertFrom-Json } catch { $existingConfig = $null }
}
$existingDisabled = @()
if ($null -ne $existingConfig -and $null -ne $existingConfig.disabledPlugins) { $existingDisabled = @($existingConfig.disabledPlugins) }

$state = Read-CubismInstallationState -StatePath $statePath
$stateInstallations = @($state.Installations)
$manualRoots = @()
$script:automaticRootKeys = @()
function Refresh-CubismCandidates {
    $savedRoots = @($stateInstallations | ForEach-Object { $_.Root })
    $discovery = Get-CubismDiscoveryRoots -SavedRoots $savedRoots -ManualRoots $manualRoots -IncludeMetadata
    $script:automaticRootKeys = @($discovery.AutomaticRootKeys)
    return @(Merge-CubismSelection -Candidates (Get-CubismInstallations -Roots $discovery.Roots -TurboismHome $turboismHome) -SavedInstallations $stateInstallations)
}
$candidates = Refresh-CubismCandidates

[System.Windows.Forms.Application]::EnableVisualStyles()
$form = New-Object System.Windows.Forms.Form
$formIcon = $null
$form.Text = $S.FormTitle -f $turboismHome
$form.ClientSize = New-Object System.Drawing.Size(1080, 900)
$form.MinimumSize = New-Object System.Drawing.Size(900, 720)
$form.StartPosition = "CenterScreen"; $form.MinimizeBox = $true; $form.MaximizeBox = $true
$iconPath = Join-Path $turboismHome "turboism.ico"
if (Test-CubismNormalFile $iconPath) {
    try {
        $iconStream = [System.IO.File]::Open($iconPath, [System.IO.FileMode]::Open, [System.IO.FileAccess]::Read, [System.IO.FileShare]::Read)
        try {
            $loadedIcon = New-Object System.Drawing.Icon($iconStream)
            try { $formIcon = $loadedIcon.Clone(); $form.Icon = $formIcon }
            finally { $loadedIcon.Dispose() }
        }
        finally { $iconStream.Dispose() }
    }
    catch { Write-InstallerLog "CONFIGURATOR_ICON_FAILED" $_.Exception.Message }
}
$tabs = New-Object System.Windows.Forms.TabControl
$tabs.Location = New-Object System.Drawing.Point(8, 8); $tabs.Size = New-Object System.Drawing.Size(1064, 800); $tabs.Anchor = 'Top, Bottom, Left, Right'
$pluginPage = New-Object System.Windows.Forms.TabPage; $pluginPage.Text = $S.PluginsTab
$cubismPage = New-Object System.Windows.Forms.TabPage; $cubismPage.Text = $S.CubismTab
[void]$tabs.TabPages.Add($pluginPage); [void]$tabs.TabPages.Add($cubismPage); $form.Controls.Add($tabs)

$pluginLabel = New-Object System.Windows.Forms.Label; $pluginLabel.Text = $S.PluginPrompt
$pluginLabel.Location = New-Object System.Drawing.Point(12, 12); $pluginLabel.AutoSize = $true; $pluginPage.Controls.Add($pluginLabel)
$pluginList = New-Object System.Windows.Forms.CheckedListBox
$pluginList.Location = New-Object System.Drawing.Point(12, 38); $pluginList.Size = New-Object System.Drawing.Size(1025, 700); $pluginList.CheckOnClick = $true; $pluginList.Anchor = 'Top, Bottom, Left, Right'
foreach ($plugin in $plugins) {
    $text = "{0}  [{1}]  v{2}" -f $plugin.Name, $plugin.Id, $plugin.Version
    [void]$pluginList.Items.Add($text, ($existingDisabled -notcontains $plugin.Id))
}
$pluginPage.Controls.Add($pluginList)

$cubismLabel = New-Object System.Windows.Forms.Label; $cubismLabel.Text = $S.CubismPrompt
$cubismLabel.Location = New-Object System.Drawing.Point(12, 12); $cubismLabel.AutoSize = $true; $cubismPage.Controls.Add($cubismLabel)
$cubismList = New-Object System.Windows.Forms.CheckedListBox
$cubismList.Location = New-Object System.Drawing.Point(12, 38); $cubismList.Size = New-Object System.Drawing.Size(1025, 555); $cubismList.CheckOnClick = $true; $cubismList.HorizontalScrollbar = $true; $cubismList.Anchor = 'Top, Bottom, Left, Right'
$cubismPage.Controls.Add($cubismList)
$shortcutCheck = New-Object System.Windows.Forms.CheckBox; $shortcutCheck.Text = $S.ShortcutIntegration; $shortcutCheck.Location = New-Object System.Drawing.Point(12, 600); $shortcutCheck.Size = New-Object System.Drawing.Size(1025, 24); $shortcutCheck.Anchor = 'Bottom, Left, Right'; $shortcutCheck.Checked = [bool]$InitialShortcuts -or @($state.ManagedShortcuts).Count -gt 0 -or @($state.ShortcutTakeovers).Count -gt 0; $cubismPage.Controls.Add($shortcutCheck)
$modeLabel = New-Object System.Windows.Forms.Label; $modeLabel.Text = $S.LaunchMode; $modeLabel.Location = New-Object System.Drawing.Point(32, 632); $modeLabel.AutoSize = $true; $modeLabel.Anchor = 'Bottom, Left'; $cubismPage.Controls.Add($modeLabel)
$modeBox = New-Object System.Windows.Forms.ComboBox; $modeBox.DropDownStyle = "DropDownList"; $modeBox.Location = New-Object System.Drawing.Point(135, 628); $modeBox.Size = New-Object System.Drawing.Size(902, 24); $modeBox.Anchor = 'Bottom, Left, Right'
[void]$modeBox.Items.Add($S.Independent); [void]$modeBox.Items.Add($S.Takeover); $modeBox.SelectedIndex = if ($state.LaunchMode -eq "takeover") { 1 } else { 0 }; $cubismPage.Controls.Add($modeBox)
$modeHelp = New-Object System.Windows.Forms.Label; $modeHelp.Location = New-Object System.Drawing.Point(32, 658); $modeHelp.Size = New-Object System.Drawing.Size(1005, 42); $modeHelp.Anchor = 'Bottom, Left, Right'; $cubismPage.Controls.Add($modeHelp)
$batCheck = New-Object System.Windows.Forms.CheckBox; $batCheck.Text = $S.BatIntegration; $batCheck.Location = New-Object System.Drawing.Point(12, 704); $batCheck.Size = New-Object System.Drawing.Size(1025, 24); $batCheck.Anchor = 'Bottom, Left, Right'; $batCheck.Checked = [bool]$InitialBat -or @($state.BatIntegrations).Count -gt 0; $cubismPage.Controls.Add($batCheck)
$cubismStatus = New-Object System.Windows.Forms.Label; $cubismStatus.Location = New-Object System.Drawing.Point(12, 730); $cubismStatus.AutoSize = $true; $cubismStatus.Anchor = 'Bottom, Left'; $cubismPage.Controls.Add($cubismStatus)
$rescanButton = New-Object System.Windows.Forms.Button; $rescanButton.Text = $S.Rescan; $rescanButton.Location = New-Object System.Drawing.Point(12, 752); $rescanButton.Size = New-Object System.Drawing.Size(90, 30); $rescanButton.Anchor = 'Bottom, Left'; $cubismPage.Controls.Add($rescanButton)
$addButton = New-Object System.Windows.Forms.Button; $addButton.Text = $S.Add; $addButton.Location = New-Object System.Drawing.Point(110, 752); $addButton.Size = New-Object System.Drawing.Size(110, 30); $addButton.Anchor = 'Bottom, Left'; $cubismPage.Controls.Add($addButton)
$removeButton = New-Object System.Windows.Forms.Button; $removeButton.Text = $S.Remove; $removeButton.Location = New-Object System.Drawing.Point(228, 752); $removeButton.Size = New-Object System.Drawing.Size(90, 30); $removeButton.Anchor = 'Bottom, Left'; $cubismPage.Controls.Add($removeButton)
$statusLabel = New-Object System.Windows.Forms.Label; $statusLabel.Location = New-Object System.Drawing.Point(12, 830); $statusLabel.AutoSize = $true; $statusLabel.Anchor = 'Bottom, Left'; $form.Controls.Add($statusLabel)
$saveButton = New-Object System.Windows.Forms.Button; $saveButton.Text = $S.Save; $saveButton.Location = New-Object System.Drawing.Point(880, 850); $saveButton.Size = New-Object System.Drawing.Size(90, 30); $saveButton.Anchor = 'Bottom, Right'; $form.Controls.Add($saveButton)
$cancelButton = New-Object System.Windows.Forms.Button; $cancelButton.Text = $S.Cancel; $cancelButton.Location = New-Object System.Drawing.Point(980, 850); $cancelButton.Size = New-Object System.Drawing.Size(90, 30); $cancelButton.Anchor = 'Bottom, Right'; $cancelButton.Add_Click({ $form.Close() }); $form.Controls.Add($cancelButton)

function Update-LaunchModeSummary {
    if ($modeBox.SelectedIndex -eq 0) { $modeHelp.Text = $S.IndependentHelp; $cubismStatus.Text = $S.IndependentSummary; return }
    $modeHelp.Text = $S.TakeoverHelp
    try {
        $preview = Get-CubismTakeoverPreview -Candidates $candidates -State $state
        $cubismStatus.Text = $S.TakeoverSummary -f $preview.Eligible.Count, $preview.Unmatched.Count, $preview.Conflicted.Count
    }
    catch { $cubismStatus.Text = $S.TakeoverUnavailable -f $_.Exception.Message }
}
function Render-CubismCandidates {
    $cubismList.Items.Clear()
    foreach ($candidate in @($candidates)) {
        $stateText = if ($candidate.Status -eq "Ready") { $S.Ready }
            elseif ($candidate.Status -eq "Compatible") { $S.Compatible }
            elseif ($candidate.Status -eq "Declared") { $S.Detected }
            elseif ($candidate.Status -eq "Unsupported") { $S.Unsupported } else { $S.Invalid }
        $text = "{0}  |  {1}  |  {2}  |  {3}" -f $(if ($candidate.Version) { $candidate.Version } else { "?" }), $stateText, $candidate.CanonicalRoot, $candidate.Reason
        [void]$cubismList.Items.Add($text, ([bool]$candidate.Selected -and [bool]$candidate.Selectable))
    }
    $selected = @($candidates | Where-Object { $_.Selectable -and $_.Selected }).Count
    if ($modeBox.SelectedIndex -eq 0) { $cubismStatus.Text = "$selected $($S.Selected)" }
    if ($selected -eq 0 -and @($candidates | Where-Object { $_.Selectable }).Count -eq 0) { $statusLabel.Text = $S.StatusNoCubism }
    Update-LaunchModeSummary
}
Render-CubismCandidates
if (-not $state.Valid) { $statusLabel.Text = $S.StateWarning -f $state.Error }
if ($plugins.Count -eq 0) { $statusLabel.Text = $S.StatusNoPlugins }
$modeBox.Enabled = [bool]$shortcutCheck.Checked
$modeHelp.Enabled = [bool]$shortcutCheck.Checked
$shortcutCheck.Add_CheckedChanged({
    $modeBox.Enabled = [bool]$shortcutCheck.Checked
    $modeHelp.Enabled = [bool]$shortcutCheck.Checked
})
$modeBox.Add_SelectedIndexChanged({ Update-LaunchModeSummary })
$rescanButton.Add_Click({
    for ($i = 0; $i -lt $candidates.Count; $i++) { $candidates[$i].Selected = $cubismList.GetItemChecked($i) }
    $stateInstallations = @($candidates | ForEach-Object { [pscustomobject]@{ Root = $_.CanonicalRoot; Version = $_.Version; Selected = $_.Selected } })
    $candidates = Refresh-CubismCandidates; Render-CubismCandidates
})
$addButton.Add_Click({
    $dialog = New-Object System.Windows.Forms.FolderBrowserDialog; $dialog.Description = $S.AddTitle
    if ($dialog.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) {
        $candidate = New-CubismInstallationCandidate -Root $dialog.SelectedPath -Source "manual" -TurboismHome $turboismHome
        if ($null -ne $candidate.Key -and @($candidates | Where-Object { $_.Key -eq $candidate.Key }).Count -eq 0) {
            $manualRoots += $candidate.CanonicalRoot; $candidate.Selected = [bool]$candidate.Selectable; $candidates += $candidate
            $candidates = @($candidates | Sort-Object @{Expression={ if ($_.Version) { [version]$_.Version } else { [version]"0.0.0" } }}, @{Expression={ $_.CanonicalRoot.ToUpperInvariant() }})
            Render-CubismCandidates
        }
    }
    $dialog.Dispose()
})
$removeButton.Add_Click({
    if ($cubismList.SelectedIndices.Count -eq 0) { $statusLabel.Text = $S.RemovePrompt; return }
    $removeKeys = @($cubismList.SelectedIndices | ForEach-Object { $candidates[$_].Key })
    $removed = Remove-CubismCandidateEntries -Candidates $candidates -RemoveKeys $removeKeys -StateInstallations $stateInstallations -ManualRoots $manualRoots -AutomaticRootKeys $script:automaticRootKeys
    $candidates = @($removed.Candidates); $stateInstallations = @($removed.StateInstallations); $manualRoots = @($removed.ManualRoots); Render-CubismCandidates
})

$saveButton.Add_Click({
    try {
        for ($i = 0; $i -lt $candidates.Count; $i++) { $candidates[$i].Selected = [bool]$cubismList.GetItemChecked($i) -and [bool]$candidates[$i].Selectable }
        $unchecked = @()
        for ($i = 0; $i -lt $plugins.Count; $i++) { if (-not $pluginList.GetItemChecked($i)) { $unchecked += $plugins[$i].Id } }
        $known = @($plugins | ForEach-Object { $_.Id })
        foreach ($id in $existingDisabled) { if (($known -notcontains $id) -and ($unchecked -notcontains $id)) { $unchecked += $id } }
        $unchecked = @($unchecked | Sort-Object -Unique)
        $mode = if ($modeBox.SelectedIndex -eq 1) { "takeover" } else { "independent" }
        $selectedCount = @($candidates | Where-Object { $_.Selected -and $_.Selectable }).Count
        if (-not $shortcutCheck.Checked -and -not $batCheck.Checked) {
            $choice = [System.Windows.Forms.MessageBox]::Show($S.NoActivation, $form.Text, [System.Windows.Forms.MessageBoxButtons]::YesNo, [System.Windows.Forms.MessageBoxIcon]::Warning)
            if ($choice -ne [System.Windows.Forms.DialogResult]::Yes) { return }
        }
        Write-InstallerLog "SELECTION_SAVE" ("selected={0} shortcuts={1} mode={2} bat={3}" -f $selectedCount, [bool]$shortcutCheck.Checked, $mode, [bool]$batCheck.Checked)
        if ($shortcutCheck.Checked) {
            $launch = Invoke-CubismLaunchConfiguration -TurboismHome $turboismHome -StatePath $statePath -Candidates $candidates -LaunchMode $mode -ExistingState $state
        }
        else {
            Disable-CubismShortcutIntegration -TurboismHome $turboismHome -StatePath $statePath -Candidates $candidates -ExistingState $state
            $launch = [pscustomobject]@{ Eligible = @(); Unmatched = @(); Conflicted = @() }
        }
        $postLaunchState = Read-CubismInstallationState -StatePath $statePath
        if (-not $postLaunchState.Valid) { throw "Managed installation state is invalid after shortcut configuration: $($postLaunchState.Error)" }
        $batAttention = $false
        if ($batCheck.Checked) {
            $guiBatPaths = @(Get-ConfiguratorBatPathsRequiringMutation -State $postLaunchState -Candidates $candidates)
            if (Test-ConfiguratorBatPathsRequireElevation -Paths $guiBatPaths) {
                $batExit = Invoke-ElevatedConfiguratorMode -Mode "IntegrateBat" -OwnerHandle ($form.Handle.ToInt64())
            }
            else {
                Write-InstallerLog "ELEVATION_SKIPPED" ("mode=IntegrateBat paths={0}" -f $guiBatPaths.Count)
                $batExit = Invoke-ConfiguratorBatIntegrationInProcess -State $postLaunchState -Candidates $candidates
            }
            $batAttention = $batExit -eq $script:BatIntegrationAttentionExitCode
            if ($batExit -ne 0 -and -not $batAttention) { throw "Elevated Cubism BAT integration failed with exit code $batExit." }
            $postLaunchState = Read-CubismInstallationState -StatePath $statePath
        }
        elseif ($postLaunchState.BatIntegrations.Count -gt 0) {
            $guiDisablePaths = @($postLaunchState.BatIntegrations | ForEach-Object { $_.Path })
            if (Test-ConfiguratorBatPathsRequireElevation -Paths $guiDisablePaths) {
                $batExit = Invoke-ElevatedConfiguratorMode -Mode "DisableBat" -OwnerHandle ($form.Handle.ToInt64())
                if ($batExit -ne 0) { throw "Elevated Cubism BAT restoration failed with exit code $batExit." }
            }
            else {
                Write-InstallerLog "ELEVATION_SKIPPED" ("mode=DisableBat paths={0}" -f $guiDisablePaths.Count)
                Restore-CubismBatIntegrations -Records $postLaunchState.BatIntegrations -TurboismHome $turboismHome
                Remove-CubismUnrecordedBatIntegrations -TurboismHome $turboismHome -Candidates $candidates -RecordedPaths @($postLaunchState.BatIntegrations | ForEach-Object { $_.Path })
                Write-CubismInstallationState -StatePath $statePath -Candidates $candidates -ManagedShortcuts $postLaunchState.ManagedShortcuts -ManagedShortcutHashes $postLaunchState.ManagedShortcutHashes -ShortcutTakeovers $postLaunchState.ShortcutTakeovers -LaunchMode $postLaunchState.LaunchMode
            }
            $postLaunchState = Read-CubismInstallationState -StatePath $statePath
            Write-InstallerLog "BAT_INTEGRATION_RESTORED"
        }

        $config = [ordered]@{ format = "turboism.runtime.config"; schemaVersion = 1; optimizationDefaultsVersion = $script:CurrentOptimizationDefaultsVersion; worktreeId = "turboism-runtime"; pluginDirs = @("plugins") }
        if ($null -ne $existingConfig) {
            $config.Remove("optimizationDefaultsVersion")
            foreach ($property in $existingConfig.PSObject.Properties) {
                if (@("format", "schemaVersion", "worktreeId", "pluginDirs", "disabledPlugins") -notcontains $property.Name) { $config[$property.Name] = $property.Value }
            }
            $configObject = [pscustomobject]$config
            if (Invoke-OptimizationDefaultsMigration $configObject) {
                $config = [ordered]@{}
                foreach ($property in $configObject.PSObject.Properties) { $config[$property.Name] = $property.Value }
            }
        }
        if ($unchecked.Count -gt 0) { $config.disabledPlugins = $unchecked } else { $config.Remove("disabledPlugins") }
        $json = $config | ConvertTo-Json -Depth 8
        $json = $json -replace '"disabledPlugins":\s*"([^"]+)"', '"disabledPlugins": ["$1"]'
        # Writes UTF-8 without a BOM, and the read path tolerates one BOM for an old PowerShell 5.1
        # file only. UTF8Encoding(false) keeps the canonical byte form that the later Java and
        # PowerShell reads expect.
        [System.IO.File]::WriteAllText($configPath, $json, [System.Text.UTF8Encoding]::new($false))
        $state = Read-CubismInstallationState -StatePath $statePath
        Write-InstallerLog "CONFIGURATION_SAVED" ("selected={0} shortcuts={1} mode={2} bat={3}" -f $selectedCount, [bool]$shortcutCheck.Checked, $mode, [bool]$batCheck.Checked)
        if ($mode -eq "takeover") {
            $statusLabel.Text = $S.StatusSaved -f $selectedCount
            $cubismStatus.Text = $S.TakeoverSummary -f $launch.Eligible.Count, $launch.Unmatched.Count, $launch.Conflicted.Count
        }
        else { $statusLabel.Text = $S.StatusSaved -f $selectedCount }
        if ($batAttention) {
            $message = $S.BatAttention + "`r`n`r`n" + $installerLogPath
            [System.Windows.Forms.MessageBox]::Show($message, $form.Text, [System.Windows.Forms.MessageBoxButtons]::OK, [System.Windows.Forms.MessageBoxIcon]::Warning) | Out-Null
        }
        else {
            [System.Windows.Forms.MessageBox]::Show($S.Saved, $form.Text, [System.Windows.Forms.MessageBoxButtons]::OK, [System.Windows.Forms.MessageBoxIcon]::Information) | Out-Null
        }
        $form.Close()
    }
    catch {
        Write-InstallerLog "CONFIGURATION_FAILED" $_.Exception.Message
        $message = (($S.SaveError -f $_.Exception.Message) + "`r`n`r`nLog: " + $installerLogPath)
        [System.Windows.Forms.MessageBox]::Show($message, $form.Text, [System.Windows.Forms.MessageBoxButtons]::OK, [System.Windows.Forms.MessageBoxIcon]::Error) | Out-Null
    }
})
try { [void]$form.ShowDialog() }
finally {
    if ($null -ne $formIcon) { $formIcon.Dispose() }
    $form.Dispose()
}
