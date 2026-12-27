# -*- coding: utf-8 -*-
# Shared, synthetic-testable Windows Cubism inventory and managed-launch helpers.
# Cubism roots are read-only unless the user explicitly enables the separately
# tracked, hash-guarded official-BAT integration.

$script:CubismStateFormat = "turboism.cubism.installation-state"
$script:CubismStateSchemaVersion = 1
$script:CubismMaxRoots = 256
$script:CubismMaxStateBytes = 65536
$script:CubismMaxStateEntries = 256
$script:CubismMaxShortcutEntries = 512
$script:CubismMaxStateFieldLength = 4096
$script:CubismMaxJdkOptionText = 16384
$script:CubismMaxJdkOptionTokens = 256
$script:CubismMaxJdkOptionLength = 4096
$script:CubismMaxLaunchArguments = 64
$script:CubismAgentStartupOptions = 'timeoutSeconds=120'
$script:CubismAgentLaunchTokenOption = ';launchToken='
$script:CubismAgentSafeModeOption = ';safeMode=true'
$script:CubismStartupMarkerRelativePath = 'state\runtime\startup-in-progress.json'
$script:CubismBatSkipLabel = 'TURBOISM_MANAGED_SKIP'
$script:CubismScriptRoot = $PSScriptRoot
$script:CubismArtifactVersionResolver = $null
$script:CubismProbeSchemaVersion = 2
$script:CubismArtifactProbeTimeoutMilliseconds = 20000
$script:CubismMaxScanResults = 256
$script:CubismMaxScanEntries = 4096
$script:CubismMaxScanDrives = 26
$script:CubismLauncherPreferencesFileName = "launcher-preferences.json"
$script:CubismLauncherPreferencesFormat = "turboism.cubism.launcher-preferences"
$script:CubismLauncherPreferencesSchemaVersion = 1
$script:CubismLauncherPreferencesMaxBytes = 16384
$script:CubismLauncherSupportedVariants = @("normal", "d3d")
$script:CubismProjectPinsFileName = "project-version-pins.json"
$script:CubismProjectPinsFormat = "turboism.cubism.project-version-pins"
$script:CubismProjectPinsSchemaVersion = 1
$script:CubismProjectPinsMaxBytes = 65536
$script:CubismProjectPinsMaxEntries = 256
$script:CubismProjectSupportedExtensions = @(".cmo3", ".can3")
$script:CubismProjectPinSupportedScopes = @("file", "directory")
$script:CubismConfiguratorScriptName = "configure_turboism.ps1"
$script:CubismBatSyncTimeoutMilliseconds = 120000
$script:CubismRejectedCacheRelativePath = "state\runtime\discovery-rejected-cache.json"
$script:CubismRejectedCacheMaxBytes = 32768
$script:UnversionedOptimizationDefaultsVersion = 0
$script:V1OptimizationDefaultsVersion = 1
$script:CurrentOptimizationDefaultsVersion = 2
$script:MesaGlThreadField = "mesaGlThread"
$script:CubismRootOptimizationFields = @(
    "meshTriangulationHashFix", "atlasTileBbox", "atlasCacheReuse", "meshTriangulationEdgeIndex",
    "atlasLoading", "atlasInteractiveRender", "triangulationSpatialIndex",
    "modelOpenAcceleration", "runtimeExportAcceleration", "meshEditAcceleration", "memoryLeakMitigation", "psdPassThroughBlend", "clipMaskPicker", "animationBaking"
)
$script:CubismLauncherOptimizationFields = @(
    "modelUpdateSkip", "incrementalUpdate", "incrementalUpdateAffecters", "uniformLocationCache",
    "uploadElision", "meshSetupElision", "inputPathElision", "mesaGlThread", "asyncReadback",
    "meshInterpolation", "shaderUniform", "matrixScratch", "imageArchiveReuse",
    "floatArrayParseCache", "textureUploadPreparation", "warpPositionProjection",
    "reinitPairElision", "clipMaskDeduplication", "clipMaskScissorClear",
    "extendedInterpolationIncrementalSetup", "modelInstanceCoalesce", "inspectorPropertyBypass",
    "extendedInterpolationSiblingElision", "warpGridInterpolation", "warpNormalPointElision",
    "cameraMatrixCache", "renderPassTraversal", "meshHitTest", "sceneHandlerCache",
    "cursorValidationElision", "parameterRowRepaint", "warpDeformEditAcceleration"
)
$script:CubismLegacyPromotedDefaultOffFields = @(
    "mesaGlThread", "meshInterpolation", "shaderUniform", "matrixScratch",
    "modelInstanceCoalesce", "extendedInterpolationSiblingElision", "warpGridInterpolation",
    "warpNormalPointElision", "cameraMatrixCache", "renderPassTraversal",
    "meshHitTest", "sceneHandlerCache", "cursorValidationElision", "parameterRowRepaint"
)

function ConvertTo-CubismCanonicalRoot {
    param([string]$Root)
    if ([string]::IsNullOrWhiteSpace($Root)) { return $null }
    try {
        $full = [System.IO.Path]::GetFullPath($Root.Trim())
        if (Test-Path -LiteralPath $full -PathType Container) {
            $full = (Get-Item -LiteralPath $full -Force -ErrorAction Stop).FullName
        }
        return $full.TrimEnd('\', '/')
    }
    catch { return $null }
}

function Get-CubismRootKey {
    param([string]$Root)
    $canonical = ConvertTo-CubismCanonicalRoot $Root
    if ($null -eq $canonical) { return $null }
    return $canonical.ToUpperInvariant()
}

function Test-CubismFixedDrive {
    param([string]$Root)
    try {
        $pathRoot = [System.IO.Path]::GetPathRoot($Root)
        if ([string]::IsNullOrWhiteSpace($pathRoot) -or $pathRoot.StartsWith('\\')) { return $false }
        return ([System.IO.DriveInfo]::new($pathRoot).DriveType -eq [System.IO.DriveType]::Fixed)
    }
    catch { return $false }
}

function ConvertFrom-CubismHostProbeResult {
    param([string]$JsonText, [int]$ExitCode)
    # Exit 1 also includes a coherent identity without the base runtime capabilities.
    if ($ExitCode -notin @(0, 1)) { return $null }
    try {
        $verdict = $JsonText | ConvertFrom-Json -ErrorAction Stop
        if ($verdict -isnot [pscustomobject] -or
            ($verdict.schemaVersion -isnot [int] -and $verdict.schemaVersion -isnot [long]) -or
            $verdict.schemaVersion -ne $script:CubismProbeSchemaVersion -or
            $verdict.identity -isnot [pscustomobject] -or $verdict.reason -isnot [string] -or
            $verdict.runtimeAdmitted -isnot [bool] -or
            $verdict.status -notin @("VERIFIED", "COMPATIBLE", "REJECTED")) { return $null }
        $declaredVersion = ""
        $versionProperty = $verdict.identity.PSObject.Properties['version']
        if ($null -ne $versionProperty -and $versionProperty.Value -is [string] -and
            $versionProperty.Value -match '^[0-9]+\.[0-9]+\.[0-9]+$') {
            $declaredVersion = [string]$versionProperty.Value
        }
        if ($ExitCode -eq 1 -or -not $verdict.runtimeAdmitted -or $verdict.status -eq "REJECTED") {
            return [pscustomobject]@{
                Version = $declaredVersion; CompatStatus = "REJECTED"; Reason = [string]$verdict.reason
            }
        }
        if ([string]::IsNullOrWhiteSpace($declaredVersion)) { return $null }
        return [pscustomobject]@{
            Version = $declaredVersion
            CompatStatus = [string]$verdict.status
            Reason = [string]$verdict.reason
        }
    }
    catch { return $null }
}

function Get-CubismVersionFromArtifact {
    param(
        [string]$Java,
        [string]$ApplicationJar,
        [string]$TurboismHome = ""
    )
    if ($null -ne $script:CubismArtifactVersionResolver) {
        # Test seam: a bare string is identity-only (compat status DECLARED);
        # a PSCustomObject carries the full Version/CompatStatus/Reason verdict.
        $resolved = & $script:CubismArtifactVersionResolver $Java $ApplicationJar $TurboismHome
        if ($resolved -is [string]) {
            return $(if ([string]::IsNullOrWhiteSpace($resolved)) { $null }
                else { [pscustomobject]@{ Version = $resolved; CompatStatus = "DECLARED"; Reason = "declared identity probe" } })
        }
        return $resolved
    }
    if ([string]::IsNullOrWhiteSpace($Java) -or
        [string]::IsNullOrWhiteSpace($ApplicationJar)) { return $null }
    $effectiveHome = if ([string]::IsNullOrWhiteSpace($TurboismHome)) { $script:CubismScriptRoot } else { $TurboismHome }
    $agent = Join-Path $effectiveHome "turboism-agent.jar"
    if (-not (Test-CubismNormalFile $Java) -or
        -not (Test-CubismNormalFile $ApplicationJar) -or
        -not (Test-CubismNormalFile $agent)) { return $null }
    $process = $null
    try {
        $info = [System.Diagnostics.ProcessStartInfo]::new()
        $info.FileName = $Java
        $info.Arguments = '-cp "{0}" dev.turboism.mapping.verification.CubismHostProbeCli "{1}"' -f $agent, $ApplicationJar
        $info.UseShellExecute = $false
        $info.CreateNoWindow = $true
        $info.RedirectStandardOutput = $true
        $info.RedirectStandardError = $true
        foreach ($name in @("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS")) {
            [void]$info.EnvironmentVariables.Remove($name)
        }
        $process = [System.Diagnostics.Process]::new()
        $process.StartInfo = $info
        if (-not $process.Start()) { return $null }
        $stdout = $process.StandardOutput.ReadToEndAsync()
        $stderr = $process.StandardError.ReadToEndAsync()
        if (-not $process.WaitForExit($script:CubismArtifactProbeTimeoutMilliseconds)) {
            try { $process.Kill() } catch { }
            try { $process.WaitForExit() } catch { }
            return $null
        }
        [void][System.Threading.Tasks.Task]::WaitAll(@($stdout, $stderr), 5000)
        return ConvertFrom-CubismHostProbeResult -JsonText $stdout.Result -ExitCode $process.ExitCode
    }
    catch { return $null }
    finally {
        if ($null -ne $process) { $process.Dispose() }
    }
}

function Test-CubismPlausiblePath {
    param([string]$Root)
    return Test-CubismRequiredFileLayout $Root
}

function Test-CubismRequiredFileLayout {
    param([string]$Root)
    if ([string]::IsNullOrWhiteSpace($Root)) { return $false }
    return (Test-Path -LiteralPath (Join-Path $Root "CubismEditor5.bat") -PathType Leaf) -and
        (Test-Path -LiteralPath (Join-Path $Root "app\jre\bin\java.exe") -PathType Leaf) -and
        (Test-Path -LiteralPath (Join-Path $Root "app\lib\Live2D_Cubism.jar") -PathType Leaf)
}

function Test-CubismRequiredFileShape {
    param([string]$Root)
    if ($null -eq $Root -or -not (Test-CubismFixedDrive $Root)) { return $false }
    return Test-CubismRequiredFileLayout $Root
}

function Test-CubismAutoCandidatePath {
    param([string]$Root)
    if ([string]::IsNullOrWhiteSpace($Root) -or -not (Test-CubismFixedDrive $Root)) { return $false }
    return Test-CubismPlausiblePath $Root
}

function Get-CubismD3DBat {
    param([string]$Root)
    if (-not (Test-Path -LiteralPath $Root -PathType Container)) { return $null }
    try {
        $batMatches = @(
            Get-ChildItem -LiteralPath $Root -File -Force -ErrorAction SilentlyContinue |
                Where-Object { $_.Name -match '(?i)^CubismEditor5[-_]?D3D\.bat$' } |
                Sort-Object Name
        )
        if ($batMatches.Count -eq 0) { return $null }
        return $batMatches[0].FullName
    }
    catch { return $null }
}

function New-CubismInstallationCandidate {
    param(
        [string]$Root,
        [string]$Source = "discovery",
        [string]$TurboismHome = ""
    )

    $canonical = ConvertTo-CubismCanonicalRoot $Root
    if ($null -eq $canonical) {
        return [pscustomobject]@{
            Root = $Root; CanonicalRoot = $Root; Key = $Root; Version = ""; Source = $Source
            Status = "Invalid"; Reason = "The path is not valid."; Selectable = $false
            OfficialBat = $null; D3DBat = $null; Java = $null; ApplicationJar = $null; Selected = $false
        }
    }

    $officialBat = Join-Path $canonical "CubismEditor5.bat"
    $java = Join-Path $canonical "app\jre\bin\java.exe"
    $applicationJar = Join-Path $canonical "app\lib\Live2D_Cubism.jar"
    $version = $null
    $probe = $null
    $compatStatus = ""
    $probeReason = ""
    $applicationStamp = ""
    $javaStamp = ""
    $missing = @()
    if (-not (Test-CubismFixedDrive $canonical)) { $missing += "fixed local drive" }
    if (-not (Test-Path -LiteralPath $canonical -PathType Container)) { $missing += "root directory" }
    else {
        try {
            $rootItem = Get-Item -LiteralPath $canonical -Force -ErrorAction Stop
            if (($rootItem.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
                $missing += "reparse-point root"
            }
        }
        catch { $missing += "root directory" }
    }
    if (-not (Test-Path -LiteralPath $officialBat -PathType Leaf)) { $missing += "CubismEditor5.bat" }
    if (-not (Test-Path -LiteralPath $java -PathType Leaf)) { $missing += "bundled Java launcher" }
    if (-not (Test-Path -LiteralPath $applicationJar -PathType Leaf)) { $missing += "Cubism application JAR" }
    if ($missing.Count -eq 0) {
        # Bind the version probe to stable file metadata without hashing ~45 MB binaries.
        try {
            $applicationStamp = Get-CubismFileStamp $applicationJar
            $javaStamp = Get-CubismFileStamp $java
            $probe = Get-CubismVersionFromArtifact -Java $java -ApplicationJar $applicationJar -TurboismHome $TurboismHome
            if ((Get-CubismFileStamp $applicationJar) -cne $applicationStamp -or (Get-CubismFileStamp $java) -cne $javaStamp) {
                $probe = $null
            }
        }
        catch { $probe = $null }
    }
    if ($null -ne $probe) { $version = $probe.Version; $compatStatus = $probe.CompatStatus; $probeReason = $probe.Reason }

    if ($missing.Count -gt 0) {
        $status = "Invalid"
        $reason = "Missing: " + ($missing -join ", ") + "."
    }
    elseif ($null -eq $probe -or $compatStatus -eq "REJECTED" -or [string]::IsNullOrWhiteSpace($version)) {
        $status = "Unsupported"
        $reason = $(if ($null -ne $probe -and -not [string]::IsNullOrWhiteSpace($probeReason)) {
            $probeReason
        } else {
            "Only Cubism application artifacts are selectable, and only when they declare a coherent release identity."
        })
    }
    elseif ($compatStatus -eq "VERIFIED") {
        $status = "Ready"
        $reason = "Reviewed artifact; individual features are checked at startup."
    }
    elseif ($compatStatus -eq "COMPATIBLE") {
        $status = "Compatible"
        $reason = "Compatibility check passed; individual features are checked at startup."
    }
    else {
        # DECLARED or anything else: identity established only. Selectable, but
        # shown distinctly so a bare declaration never reads as verified.
        $status = "Declared"
        $reason = $(if ([string]::IsNullOrWhiteSpace($probeReason)) {
            "Host declared a coherent identity; compatibility verdict was not determined."
        } else { $probeReason })
    }

    return [pscustomobject]@{
        Root = $canonical; CanonicalRoot = $canonical; Key = (Get-CubismRootKey $canonical)
        Version = $(if ($null -eq $version) { "" } else { $version }); Source = $Source
        Status = $status; Reason = $reason; Selectable = ($status -in @("Ready", "Compatible", "Declared"))
        OfficialBat = $officialBat; D3DBat = (Get-CubismD3DBat $canonical)
        Java = $java; ApplicationJar = $applicationJar; Selected = $false
        ApplicationStamp = $applicationStamp; JavaStamp = $javaStamp
    }
}

function Test-CubismScanContainer {
    param([string]$Name)
    return [regex]::IsMatch($Name, '(?i)^(?:Program Files(?: \(x86\))?|ProgramData|Users|Applications?|Apps?|Software|Games|Programs|L2D|Live2D(?:\s+Cubism.*)?|Cubism.*)$')
}

function Get-CubismDirectories {
    param(
        [string]$Parent,
        [int]$MaxEntries = $script:CubismMaxScanEntries,
        [int]$MaxResults = $script:CubismMaxScanResults
    )
    if ($MaxEntries -lt 1 -or $MaxResults -lt 1) { return @() }
    try {
        $items = [System.Collections.Generic.List[object]]::new()
        $inspected = 0
        foreach ($item in Get-ChildItem -LiteralPath $Parent -Directory -Force -ErrorAction SilentlyContinue) {
            $inspected++
            if ($inspected -gt $MaxEntries) { break }
            if (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0 -or
                -not (Test-CubismScanContainer $item.Name)) { continue }
            [void]$items.Add($item)
            if ($items.Count -ge $MaxResults) { break }
        }
        return @($items | Sort-Object FullName)
    }
    catch { return @() }
}

function Get-CubismShallowDiscoveryRoots {
    param(
        [string[]]$DriveRoots = @(),
        [int]$MaxRoots = $script:CubismMaxRoots
    )
    $rootLimit = [Math]::Min([Math]::Max(1, $MaxRoots), $script:CubismMaxRoots)
    $roots = New-Object System.Collections.Generic.List[string]
    $keys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    $add = {
        param([string]$Root)
        if ($roots.Count -ge $rootLimit -or [string]::IsNullOrWhiteSpace($Root)) { return }
        $canonical = ConvertTo-CubismCanonicalRoot $Root
        if ($null -eq $canonical -or -not (Test-CubismPlausiblePath $canonical)) { return }
        if ($keys.Add($canonical)) { [void]$roots.Add($canonical) }
    }
    foreach ($driveRoot in @($DriveRoots | Select-Object -First $script:CubismMaxScanDrives)) {
        if (-not (Test-CubismFixedDrive $driveRoot)) { continue }
        try {
            $driveItem = Get-Item -LiteralPath $driveRoot -Force -ErrorAction Stop
            if (-not $driveItem.PSIsContainer -or
                ($driveItem.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) { continue }
        }
        catch { continue }
        foreach ($top in Get-CubismDirectories $driveRoot) {
            & $add $top.FullName
            if ($roots.Count -ge $rootLimit) { break }
            foreach ($one in Get-CubismDirectories $top.FullName) {
                & $add $one.FullName
                if ($roots.Count -ge $rootLimit) { break }
                foreach ($two in Get-CubismDirectories $one.FullName) {
                    & $add $two.FullName
                    if ($roots.Count -ge $rootLimit) { break }
                }
                if ($roots.Count -ge $rootLimit) { break }
            }
            if ($roots.Count -ge $rootLimit) { break }
        }
        if ($roots.Count -ge $rootLimit) { break }
    }
    return @($roots)
}

function Get-CubismRegistryEntries {
    # Explicit views avoid depending on whether NSIS started 32- or 64-bit PowerShell.
    $fields = @('DisplayName', 'Publisher', 'InstallLocation', 'InstallDir', 'Install_Dir', 'Location', 'UninstallString', 'QuietUninstallString', 'DisplayIcon')
    foreach ($hive in @([Microsoft.Win32.RegistryHive]::CurrentUser, [Microsoft.Win32.RegistryHive]::LocalMachine)) {
        foreach ($view in @([Microsoft.Win32.RegistryView]::Registry64, [Microsoft.Win32.RegistryView]::Registry32)) {
            $baseKey = $null; $uninstallKey = $null
            try {
                $baseKey = [Microsoft.Win32.RegistryKey]::OpenBaseKey($hive, $view)
                # Official Cubism 5.3.04 writes Install_Dir, not InstallLocation.
                $vendorKey = $null
                try {
                    $vendorKey = $baseKey.OpenSubKey('Software\Live2D\Live2D Cubism')
                    if ($null -ne $vendorKey) {
                        $installDir = $vendorKey.GetValue('Install_Dir', $null, [Microsoft.Win32.RegistryValueOptions]::DoNotExpandEnvironmentNames)
                        if ($installDir -is [string]) { [pscustomobject]@{ DisplayName='Live2D Cubism'; Install_Dir=$installDir } }
                    }
                }
                catch { }
                finally { if ($null -ne $vendorKey) { $vendorKey.Dispose() } }
                $uninstallKey = $baseKey.OpenSubKey('Software\Microsoft\Windows\CurrentVersion\Uninstall')
                if ($null -eq $uninstallKey) { continue }
                foreach ($name in @($uninstallKey.GetSubKeyNames() | Sort-Object | Select-Object -First $script:CubismMaxScanEntries)) {
                    $entryKey = $null
                    try {
                        $entryKey = $uninstallKey.OpenSubKey($name)
                        if ($null -eq $entryKey) { continue }
                        $entry = [ordered]@{ KeyName = $name }
                        foreach ($field in $fields) {
                            $entry[$field] = $entryKey.GetValue($field, $null, [Microsoft.Win32.RegistryValueOptions]::DoNotExpandEnvironmentNames)
                        }
                        [pscustomobject]$entry
                    }
                    catch { } # An unreadable record must not hide later installations.
                    finally { if ($null -ne $entryKey) { $entryKey.Dispose() } }
                }
            }
            catch { } # Missing/inaccessible hives and unsupported views are independent.
            finally {
                if ($null -ne $uninstallKey) { $uninstallKey.Dispose() }
                if ($null -ne $baseKey) { $baseKey.Dispose() }
            }
        }
    }
}

function Get-CubismRootsFromRegisteredPath {
    param([string]$Path)
    if ([string]::IsNullOrWhiteSpace($Path)) { return }
    try {
        $expanded = [Environment]::ExpandEnvironmentVariables($Path.Trim().Trim('"'))
        if (-not [IO.Path]::IsPathRooted($expanded)) { return }
        $candidate = [IO.Path]::GetFullPath($expanded)
        # Includes uninstall/ and icon subdirectories without traversing the disk.
        for ($level = 0; $level -le 3; $level++) {
            if (Test-CubismAutoCandidatePath $candidate) {
                ConvertTo-CubismCanonicalRoot $candidate
                return
            }
            $parent = Split-Path -Parent $candidate
            if ([string]::IsNullOrWhiteSpace($parent) -or $parent -eq $candidate) { break }
            $candidate = $parent
        }
    }
    catch { }
}

function Get-CubismRegistryDiscoveryRoots {
    foreach ($entry in @(Get-CubismRegistryEntries)) {
        $identity = @('DisplayName', 'Publisher', 'KeyName', 'InstallLocation', 'InstallDir', 'Install_Dir', 'Location' | ForEach-Object {
            $property = $entry.PSObject.Properties[$_]
            if ($null -ne $property -and $property.Value -is [string]) { $property.Value }
        }) -join ' '
        if ($identity -notmatch '(?i)Live2D|Cubism') { continue }
        foreach ($field in @('InstallLocation', 'InstallDir', 'Install_Dir', 'Location', 'UninstallString', 'QuietUninstallString', 'DisplayIcon')) {
            $property = $entry.PSObject.Properties[$field]
            if ($null -eq $property -or $property.Value -isnot [string]) { continue }
            $value = [Environment]::ExpandEnvironmentVariables($property.Value.Trim())
            if ([string]::IsNullOrWhiteSpace($value)) { continue }
            if ($field -in @('UninstallString', 'QuietUninstallString')) {
                # Read executable paths only. Never execute or evaluate a registry command.
                if ($value -notmatch '^(?:"(?<path>[^"]+\.exe)"|(?<path>[^"\r\n]+?\.exe)(?=\s|$))') { continue }
                $value = $Matches['path']
            }
            elseif ($field -eq 'DisplayIcon') {
                if ($value -notmatch '^(?:"(?<path>[^"]+)"|(?<path>[^"\r\n]+?))(?:,\s*-?\d+)?$') { continue }
                $value = $Matches['path']
            }
            Get-CubismRootsFromRegisteredPath -Path $value
        }
    }
}

function Get-CubismShortcutDiscoveryRoots {
    # Read both personal and all-users links. Discovery never rewrites shortcuts.
    $shortcutRoots = @(
        Get-CubismCurrentUserShortcutRoots
        foreach ($folder in @('CommonPrograms', 'CommonDesktopDirectory')) {
            $path = [Environment]::GetFolderPath($folder)
            if (-not [string]::IsNullOrWhiteSpace($path)) { $path }
        }
    ) | Sort-Object -Unique
    foreach ($shortcut in @(Get-CubismShortcutFiles -Roots $shortcutRoots)) {
        try {
            $target = Get-CubismShortcutTarget -Path $shortcut
            if ([string]::IsNullOrWhiteSpace($target) -or [IO.Path]::GetExtension($target) -notin @('.bat', '.exe')) { continue }
            Get-CubismRootsFromRegisteredPath -Path $target
        }
        catch { } # A broken link must not hide the remaining links.
    }
}

function Get-CubismDiscoveryRoots {
    param(
        [string[]]$SavedRoots = @(),
        [string[]]$ManualRoots = @(),
        [switch]$IncludeMetadata
    )
    $roots = New-Object System.Collections.Generic.List[string]
    $keys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    $automaticKeys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    $add = {
        param([string]$Root, [bool]$Explicit)
        if ($roots.Count -ge $script:CubismMaxRoots -or [string]::IsNullOrWhiteSpace($Root)) { return }
        $canonical = ConvertTo-CubismCanonicalRoot $Root
        if ($null -eq $canonical) { return }
        if (-not $Explicit) {
            if (-not (Test-CubismAutoCandidatePath $canonical)) { return }
            $automaticKey = Get-CubismRootKey $canonical
            if ($null -eq $automaticKey) { return }
            [void]$automaticKeys.Add($automaticKey)
        }
        if ($keys.Add($canonical)) { [void]$roots.Add($canonical) }
    }

    # Explicit/saved roots are retained even when currently invalid so the UI can
    # report them. Automatic sources are admitted only as plausible candidates.
    foreach ($root in @($SavedRoots)) { & $add $root $true }
    if (-not [string]::IsNullOrWhiteSpace($env:CUBISM_ROOT)) { & $add $env:CUBISM_ROOT $true }
    foreach ($root in @($ManualRoots)) { & $add $root $true }

    foreach ($root in @(Get-CubismRegistryDiscoveryRoots)) { & $add $root $false }
    foreach ($root in @(Get-CubismShortcutDiscoveryRoots)) { & $add $root $false }

    $knownBases = @($env:ProgramFiles, ${env:ProgramFiles(x86)}, $env:ProgramW6432, $env:LOCALAPPDATA) |
        Where-Object { -not [string]::IsNullOrWhiteSpace($_) } | Sort-Object -Unique
    foreach ($base in $knownBases) {
        foreach ($child in Get-CubismDirectories $base) {
            & $add $child.FullName $false
            foreach ($grandchild in Get-CubismDirectories $child.FullName) {
                & $add $grandchild.FullName $false
            }
        }
    }

    try {
        $driveRoots = @([System.IO.DriveInfo]::GetDrives() |
            Where-Object { $_.DriveType -eq [System.IO.DriveType]::Fixed } |
            Sort-Object Name |
            Select-Object -First $script:CubismMaxScanDrives |
            ForEach-Object { $_.RootDirectory.FullName })
        foreach ($candidateRoot in Get-CubismShallowDiscoveryRoots -DriveRoots $driveRoots) {
            & $add $candidateRoot $false
            if ($roots.Count -ge $script:CubismMaxRoots) { break }
        }
    }
    catch { }

    if ($IncludeMetadata) {
        return [pscustomobject]@{
            Roots = @($roots)
            AutomaticRootKeys = @($automaticKeys | ForEach-Object { [string]$_ })
        }
    }
    return @($roots)
}

function Get-CubismInstallations {
    param(
        [string[]]$Roots = @(),
        [string]$TurboismHome = ""
    )
    $seen = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    $items = @()
    foreach ($root in @($Roots | Select-Object -First $script:CubismMaxRoots)) {
        $candidate = New-CubismInstallationCandidate -Root $root -TurboismHome $TurboismHome
        if ($null -ne $candidate.Key -and $seen.Add($candidate.Key)) { $items += $candidate }
    }
    return @($items | Sort-Object @{Expression={ if ($_.Version) { [version]$_.Version } else { [version]"0.0.0" } }}, @{Expression={ $_.CanonicalRoot.ToUpperInvariant() }})
}

function ConvertTo-CubismDiscoveryField {
    param(
        [string]$Value,
        [int]$MaximumLength = 900
    )
    $safe = $(if ($null -eq $Value) { "" } else { [string]$Value })
    $safe = ($safe -replace '[\r\n|]+', ' ').Trim()
    if ($safe.Length -gt $MaximumLength) { return $safe.Substring(0, $MaximumLength - 1) + "…" }
    return $safe
}

function Write-CubismInstallerSnapshot {
    param([string]$TurboismHome, [string]$SnapshotPath, [object[]]$Candidates = @())
    # The report publishes this file's digest only after the snapshot is complete.
    # No installation state or user selection is mutated during discovery.
    $agent = Join-Path $TurboismHome "turboism-agent.jar"
    if (-not (Test-CubismNormalFile $agent)) { throw "installer verifier payload is missing" }
    if (Test-Path -LiteralPath $SnapshotPath) { throw "installer snapshot already exists" }
    $entries = @(
        foreach ($candidate in @($Candidates | Where-Object { $_.Selectable })) {
            if ([string]::IsNullOrWhiteSpace($candidate.ApplicationStamp) -or
                [string]::IsNullOrWhiteSpace($candidate.JavaStamp) -or
                (Get-CubismFileStamp $candidate.ApplicationJar) -cne $candidate.ApplicationStamp -or
                (Get-CubismFileStamp $candidate.Java) -cne $candidate.JavaStamp) {
                throw "Cubism changed before the discovery snapshot was published"
            }
            $d3dName = if ([string]::IsNullOrWhiteSpace($candidate.D3DBat)) { "" } else { [System.IO.Path]::GetFileName($candidate.D3DBat) }
            [ordered]@{
                root = $candidate.CanonicalRoot
                version = $candidate.Version
                status = $candidate.Status
                d3dName = $d3dName
            }
        }
    )
    if ($entries.Count -gt $script:CubismMaxStateEntries) { throw "installer snapshot entry cap exceeded" }
    $document = [ordered]@{
        format = "turboism.cubism.discovery-snapshot"
        schemaVersion = 2
        installations = $entries
    }
    $utf8 = [System.Text.UTF8Encoding]::new($false, $true)
    $bytes = $utf8.GetBytes(($document | ConvertTo-Json -Depth 5 -Compress))
    if ($bytes.Length -gt $script:CubismMaxStateBytes) { throw "installer snapshot byte cap exceeded" }
    $temporary = $SnapshotPath + "." + [guid]::NewGuid().ToString("N") + ".tmp"
    try {
        [System.IO.File]::WriteAllBytes($temporary, $bytes)
        [System.IO.File]::Move($temporary, $SnapshotPath)
    }
    finally {
        if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary -Force }
    }
    return (Get-CubismBytesSha256 $bytes)
}

function Read-CubismInstallerSnapshot {
    param([string]$TurboismHome, [string]$SnapshotPath, [string]$ExpectedSha256 = '')
    if (-not (Test-CubismNormalFile $SnapshotPath)) {
        throw "installer discovery snapshot or digest is missing"
    }
    if ($PSBoundParameters.ContainsKey('ExpectedSha256') -and $ExpectedSha256 -notmatch '^[0-9a-fA-F]{64}$') {
        throw "installer discovery snapshot or digest is missing"
    }
    $text = Read-CubismStateBytes $SnapshotPath
    if (-not [string]::IsNullOrEmpty($ExpectedSha256) -and (Get-CubismTextSha256 $text) -ine $ExpectedSha256) {
        throw "installer discovery snapshot digest mismatch"
    }
    try { $document = $text | ConvertFrom-Json -ErrorAction Stop }
    catch { throw "installer discovery snapshot is invalid JSON" }
    if ($null -eq $document) { throw "installer discovery snapshot schema is invalid" }
    # verifierSha256 is a retired field. Snapshots already written by a released installer still
    # carry it, so it is tolerated and ignored instead of being hashed or compared again.
    $fields = @($document.PSObject.Properties.Name | Where-Object { $_ -cne 'verifierSha256' } | Sort-Object) -join ','
    if ($fields -cne 'format,installations,schemaVersion' -or
        $document.format -cne 'turboism.cubism.discovery-snapshot' -or
        ($document.schemaVersion -isnot [int] -and $document.schemaVersion -isnot [long]) -or
        $document.schemaVersion -ne 2 -or $document.installations -isnot [array] -or
        $document.installations.Count -gt $script:CubismMaxStateEntries) {
        throw "installer discovery snapshot schema is invalid"
    }
    $agent = Join-Path $TurboismHome "turboism-agent.jar"
    if (-not (Test-CubismNormalFile $agent)) {
        throw "installer verifier disappeared after discovery"
    }
    $seen = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::OrdinalIgnoreCase)
    $items = [System.Collections.Generic.List[object]]::new()
    foreach ($entry in $document.installations) {
        if ($null -eq $entry) {
            throw "installer discovery candidate is invalid"
        }
        # applicationSha256 and javaSha256 are retired fields; ignore them to avoid re-hashing ~45 MB binaries.
        $entryFields = @($entry.PSObject.Properties.Name | Where-Object { $_ -cnotin @('applicationSha256', 'javaSha256') } | Sort-Object) -join ','
        if ($entryFields -cne 'd3dName,root,status,version' -or
            $entry.root -isnot [string] -or [string]::IsNullOrWhiteSpace($entry.root) -or
            $entry.root.Length -gt $script:CubismMaxStateFieldLength -or
            $entry.version -isnot [string] -or $entry.version -notmatch '^[0-9]+\.[0-9]+\.[0-9]+$' -or
            $entry.status -isnot [string] -or $entry.status -notin @('Ready', 'Compatible', 'Declared') -or
            $entry.d3dName -isnot [string] -or ($entry.d3dName -ne '' -and $entry.d3dName -notmatch '(?i)^CubismEditor5[-_]?D3D\.bat$')) {
            throw "installer discovery candidate is invalid"
        }
        $root = ConvertTo-CubismCanonicalRoot $entry.root
        if ($null -eq $root -or $root -ine $entry.root -or -not (Test-CubismFixedDrive $root) -or -not $seen.Add($root)) {
            throw "installer discovery root is invalid or duplicated"
        }
        foreach ($relative in @('', 'app', 'app/lib', 'app/jre', 'app/jre/bin')) {
            $directory = if ($relative -eq '') { $root } else { Join-Path $root $relative }
            if (-not (Test-CubismNormalDirectory $directory)) { throw "Cubism directory changed after discovery: $directory" }
        }
        $official = Join-Path $root 'CubismEditor5.bat'
        $java = Join-Path $root 'app/jre/bin/java.exe'
        $application = Join-Path $root 'app/lib/Live2D_Cubism.jar'
        $d3d = if ($entry.d3dName -eq '') { $null } else { Join-Path $root $entry.d3dName }
        foreach ($path in @($official, $java, $application, $d3d)) {
            if ($null -ne $path -and -not (Test-CubismNormalFile $path)) { throw "Cubism file changed after discovery: $path" }
        }
        [void]$items.Add([pscustomobject]@{
            Root=$root; CanonicalRoot=$root; Key=(Get-CubismRootKey $root); Version=$entry.version
            Source='installer-snapshot'; Status=$entry.status; Reason='Verified installer discovery snapshot.'
            Selectable=$true; Selected=$false; OfficialBat=$official; D3DBat=$d3d; Java=$java; ApplicationJar=$application
            ApplicationStamp=(Get-CubismFileStamp $application); JavaStamp=(Get-CubismFileStamp $java)
        })
    }
    return $items.ToArray()
}

function Write-CubismInstallerImportReport {
    param(
        [string]$TurboismHome,
        [string]$OutputPath,
        [string]$Root,
        [string]$PreviousSnapshot = '',
        [string]$PreviousSnapshotSha256 = ''
    )
    # Installation recognition uses required names and layout, never an artifact
    # digest allowlist. Snapshot digests only protect the scan-to-install handoff.
    if (-not (Test-CubismRequiredFileShape $Root)) {
        return Write-CubismInstallerDiscoveryReport -TurboismHome $TurboismHome -OutputPath $OutputPath -FailureCode 'InvalidCubismRoot'
    }
    foreach ($relative in @('', 'app', 'app/lib', 'app/jre', 'app/jre/bin')) {
        $directory = if ($relative -eq '') { $Root } else { Join-Path $Root $relative }
        if (-not (Test-CubismNormalDirectory $directory)) {
            return Write-CubismInstallerDiscoveryReport -TurboismHome $TurboismHome -OutputPath $OutputPath -FailureCode 'InvalidCubismRoot'
        }
    }
    foreach ($relative in @('CubismEditor5.bat', 'app/jre/bin/java.exe', 'app/lib/Live2D_Cubism.jar')) {
        if (-not (Test-CubismNormalFile (Join-Path $Root $relative))) {
            return Write-CubismInstallerDiscoveryReport -TurboismHome $TurboismHome -OutputPath $OutputPath -FailureCode 'InvalidCubismRoot'
        }
    }
    $candidate = New-CubismInstallationCandidate -Root $Root -Source 'manual' -TurboismHome $TurboismHome
    if ($candidate.Status -eq 'Invalid') {
        return Write-CubismInstallerDiscoveryReport -TurboismHome $TurboismHome -OutputPath $OutputPath -FailureCode 'InvalidCubismRoot'
    }
    $existing = @()
    $extraDisplays = @()
    if (-not [string]::IsNullOrWhiteSpace($PreviousSnapshot)) {
        $existing = @(Read-CubismInstallerSnapshot -TurboismHome $TurboismHome -SnapshotPath $PreviousSnapshot -ExpectedSha256 $PreviousSnapshotSha256)
        # Keep informational unsupported rows as well as selectable snapshot entries.
        $previousReport = $PreviousSnapshot.Substring(0, $PreviousSnapshot.Length - '.json'.Length)
        $known = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
        foreach ($item in $existing) { [void]$known.Add($item.Key) }
        [void]$known.Add($candidate.Key)
        if ((Test-CubismNormalFile $previousReport) -and (Get-Item -LiteralPath $previousReport).Length -le 524288) {
            foreach ($line in [IO.File]::ReadAllLines($previousReport, [Text.Encoding]::Unicode)) {
                if ($line -match '^DISPLAY\|\[[^\]]+\] (.+)$') {
                    $key = Get-CubismRootKey $Matches[1]
                    if ($null -ne $key -and $known.Add($key)) { $extraDisplays += $line }
                }
                if ($extraDisplays.Count -ge $script:CubismMaxRoots) { break }
            }
        }
    }
    $merged = @($existing | Where-Object { $_.Key -ine $candidate.Key }) + @($candidate)
    if ($merged.Count + $extraDisplays.Count -gt $script:CubismMaxRoots) {
        return Write-CubismInstallerDiscoveryReport -TurboismHome $TurboismHome -OutputPath $OutputPath -FailureCode 'TooManyInstallations'
    }
    return Write-CubismInstallerDiscoveryReport -TurboismHome $TurboismHome -OutputPath $OutputPath -VerifiedCandidates $merged -ExtraDisplayRecords $extraDisplays
}


function Get-CubismInstalledTurboismInfo {
    param([object]$Candidate)
    $none = [pscustomobject]@{ Installed = $false; Home = ''; Version = '' }
    if ($null -eq $Candidate) { return $none }
    foreach ($batPath in @($Candidate.OfficialBat, $Candidate.D3DBat)) {
        if ([string]::IsNullOrWhiteSpace($batPath) -or -not (Test-CubismNormalFile $batPath)) { continue }
        try {
            $item = Get-Item -LiteralPath $batPath -ErrorAction Stop
            if ($item.Length -le 0 -or $item.Length -gt 262144) { continue }
            $content = [System.IO.File]::ReadAllText($batPath, [System.Text.Encoding]::Default)
        }
        catch {
            continue
        }
        $homeMatch = [regex]::Match($content, '\Arem TURBOISM MANAGED BEGIN\r?\nset "TURBOISM_HOME=(?<home>[^"\r\n]+)"\r?\n')
        if (-not $homeMatch.Success) { continue }
        $boundHome = $homeMatch.Groups['home'].Value.Trim()
        $version = ''
        if (-not [string]::IsNullOrWhiteSpace($boundHome) -and $boundHome -notmatch '[\r\n"%]') {
            $buildFile = Join-Path $boundHome 'installed-build.json'
            if (Test-CubismNormalFile $buildFile) {
                try {
                    $buildItem = Get-Item -LiteralPath $buildFile -ErrorAction Stop
                    if ($buildItem.Length -gt 0 -and $buildItem.Length -le 65536) {
                        $buildDoc = [System.IO.File]::ReadAllText($buildFile, [System.Text.Encoding]::UTF8) | ConvertFrom-Json -ErrorAction Stop
                        if ($null -ne $buildDoc -and $buildDoc.PSObject.Properties['version'] -and
                            $buildDoc.version -is [string] -and $buildDoc.version -match '^[0-9A-Za-z._+-]{1,64}$') {
                            $version = $buildDoc.version
                        }
                    }
                }
                catch {
                }
            }
        }
        return [pscustomobject]@{ Installed = $true; Home = $boundHome; Version = $version }
    }
    return $none
}

function Write-CubismInstallerDiscoveryReport {
    param(
        [string]$TurboismHome,
        [string]$OutputPath,
        [AllowNull()][string[]]$Roots = $null,
        [string]$FailureCode = "",
        [object[]]$VerifiedCandidates = $null,
        [string[]]$ExtraDisplayRecords = @()
    )
    $canonicalHome = ConvertTo-CubismCanonicalRoot $TurboismHome
    if ($null -eq $canonicalHome -or -not (Test-CubismNormalDirectory $canonicalHome)) {
        throw "installer discovery home is invalid"
    }
    if ([string]::IsNullOrWhiteSpace($OutputPath)) { throw "installer discovery output is missing" }
    $output = [System.IO.Path]::GetFullPath($OutputPath)
    $parent = Split-Path -Parent $output
    $homePrefix = $canonicalHome + [System.IO.Path]::DirectorySeparatorChar
    if (-not $output.StartsWith($homePrefix, [System.StringComparison]::OrdinalIgnoreCase) -or
        -not (Test-CubismNormalDirectory $parent) -or
        (Test-Path -LiteralPath $output)) {
        throw "installer discovery output is not a new normal file below Turboism home"
    }

    $temporary = Join-Path $parent ("." + [System.IO.Path]::GetFileName($output) + "." + [guid]::NewGuid().ToString("N") + ".tmp")
    $unicode = [System.Text.UnicodeEncoding]::new($false, $true, $true)
    $publish = $false
    try {
        try {
            if (-not [string]::IsNullOrWhiteSpace($FailureCode)) {
                $diagnostic = ConvertTo-CubismDiscoveryField $FailureCode -MaximumLength 80
                [System.IO.File]::WriteAllLines(
                    $temporary,
                    @("TURBOISM_CUBISM_SCAN_V1", "RESULT|ERROR|0|0|$diagnostic", "END"),
                    $unicode
                )
                $publish = $true
                return $output
            }
            $candidates = @(if ($PSBoundParameters.ContainsKey('VerifiedCandidates')) { @($VerifiedCandidates) } else {
                $scanRoots = if ($null -eq $Roots) { @(Get-CubismDiscoveryRoots) } else { @($Roots) }
                @(Get-CubismInstallations -Roots $scanRoots -TurboismHome $canonicalHome)
            })
            $snapshotSha256 = Write-CubismInstallerSnapshot -TurboismHome $canonicalHome -SnapshotPath ($output + '.json') -Candidates $candidates
            $supported = @($candidates | Where-Object { $_.Selectable }).Count
            $other = $candidates.Count - $supported + $ExtraDisplayRecords.Count
            $language = [System.Threading.Thread]::CurrentThread.CurrentUICulture.TwoLetterISOLanguageName
            $labels = switch ($language) {
                "zh" { @{ Installed = "已安装"; NotInstalled = "未安装"; Unsupported = "不支持" } }
                "ja" { @{ Installed = "導入済み"; NotInstalled = "未導入"; Unsupported = "未対応" } }
                "ko" { @{ Installed = "설치됨"; NotInstalled = "미설치"; Unsupported = "미지원" } }
                default { @{ Installed = "Installed"; NotInstalled = "Not installed"; Unsupported = "Unsupported" } }
            }
            $lines = [System.Collections.Generic.List[string]]::new()
            [void]$lines.Add("TURBOISM_CUBISM_SCAN_V1")
            [void]$lines.Add("RESULT|OK|$supported|$other")
            [void]$lines.Add("SNAPSHOT|$snapshotSha256")
            $orderedCandidates = @($candidates | Where-Object { $_.Selectable }) + @($candidates | Where-Object { -not $_.Selectable })
            foreach ($candidate in $orderedCandidates) {
                if ($candidate.Selectable) {
                    $turboismInfo = Get-CubismInstalledTurboismInfo -Candidate $candidate
                    if ($turboismInfo.Installed) {
                        if (-not [string]::IsNullOrWhiteSpace($turboismInfo.Version)) {
                            $label = "$($labels.Installed) | Turboism $($turboismInfo.Version)"
                        }
                        else {
                            $label = "$($labels.Installed) | Turboism"
                        }
                    }
                    else {
                        $label = $labels.NotInstalled
                    }
                }
                else {
                    $label = $labels.Unsupported
                }
                $root = ConvertTo-CubismDiscoveryField $candidate.CanonicalRoot -MaximumLength 520
                [void]$lines.Add("DISPLAY|[$label] $root")
            }
            foreach ($record in $ExtraDisplayRecords) { [void]$lines.Add($record) }
            [void]$lines.Add("END")
            [System.IO.File]::WriteAllLines($temporary, $lines, $unicode)
            $publish = $true
        }
        catch {
            $failure = $_
            Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue
            $diagnostic = ConvertTo-CubismDiscoveryField $failure.Exception.GetType().Name -MaximumLength 80
            [System.IO.File]::WriteAllLines(
                $temporary,
                @("TURBOISM_CUBISM_SCAN_V1", "RESULT|ERROR|0|0|$diagnostic", "END"),
                $unicode
            )
            $publish = $true
            throw $failure
        }
        finally {
            if ($publish -and (Test-CubismNormalFile $temporary)) {
                [System.IO.File]::Move($temporary, $output)
            }
        }
    }
    finally {
        if (Test-Path -LiteralPath $temporary -PathType Leaf) {
            Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue
        }
    }
    return $output
}

function Merge-CubismSelection {
    param(
        [object[]]$Candidates = @(),
        [object[]]$SavedInstallations = @()
    )
    $saved = @{}
    foreach ($entry in @($SavedInstallations)) {
        $key = Get-CubismRootKey $entry.Root
        if ($null -ne $key -and -not $saved.ContainsKey($key)) { $saved[$key] = [bool]$entry.Selected }
    }
    foreach ($candidate in @($Candidates)) {
        if ($saved.ContainsKey($candidate.Key)) { $candidate.Selected = $saved[$candidate.Key] }
        else { $candidate.Selected = [bool]$candidate.Selectable }
    }
    return @($Candidates)
}

function Read-CubismInstallerSelectedIndices {
    param([string]$Path)
    if (-not (Test-CubismNormalFile $Path)) {
        throw "installer Cubism selection file is missing: $Path"
    }
    $indices = [System.Collections.Generic.HashSet[int]]::new()
    foreach ($rawLine in [System.IO.File]::ReadAllLines($Path)) {
        $trimmed = $rawLine.Trim()
        if ([string]::IsNullOrEmpty($trimmed)) { continue }
        if ($trimmed -notmatch '^[0-9]+$') {
            throw "installer Cubism selection file contains an invalid index: $trimmed"
        }
        [void]$indices.Add([int]$trimmed)
    }
    return ,$indices
}

function Set-CubismInstallerSelectedIndices {
    param(
        [object[]]$Candidates = @(),
        [string]$SelectionFilePath
    )
    $selectedIndices = Read-CubismInstallerSelectedIndices -Path $SelectionFilePath
    for ($index = 0; $index -lt $Candidates.Count; $index++) {
        if ($Candidates[$index].Selectable) {
            $Candidates[$index].Selected = $selectedIndices.Contains($index)
        }
        else {
            $Candidates[$index].Selected = $false
        }
    }
    return @($Candidates)
}

function Remove-CubismCandidateEntries {
    param(
        [object[]]$Candidates = @(),
        [string[]]$RemoveKeys = @(),
        [object[]]$StateInstallations = @(),
        [string[]]$ManualRoots = @(),
        [string[]]$AutomaticRootKeys = @()
    )
    $removeSet = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    foreach ($key in @($RemoveKeys)) { if (-not [string]::IsNullOrWhiteSpace($key)) { [void]$removeSet.Add($key) } }
    $automaticSet = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    foreach ($key in @($AutomaticRootKeys)) { if (-not [string]::IsNullOrWhiteSpace($key)) { [void]$automaticSet.Add($key) } }

    $remaining = [System.Collections.Generic.List[object]]::new()
    foreach ($candidate in @($Candidates)) {
        if ($removeSet.Contains($candidate.Key)) {
            if ($automaticSet.Contains($candidate.Key) -and $candidate.Selectable) {
                $candidate.Selected = $false
            }
            else { continue }
        }
        [void]$remaining.Add($candidate)
    }

    $state = @($StateInstallations | Where-Object { -not $removeSet.Contains((Get-CubismRootKey $_.Root)) })
    foreach ($candidate in @($remaining)) {
        $existing = @($state | Where-Object { (Get-CubismRootKey $_.Root) -eq $candidate.Key })
        if ($existing.Count -gt 0) { $existing[0].Selected = [bool]$candidate.Selected }
        elseif ($candidate.Selectable) {
            $state += [pscustomobject]@{
                Root = $candidate.CanonicalRoot; Version = $candidate.Version; Selected = [bool]$candidate.Selected
            }
        }
    }
    return [pscustomobject]@{
        Candidates = @($remaining)
        StateInstallations = @($state)
        ManualRoots = @($ManualRoots | Where-Object { -not $removeSet.Contains((Get-CubismRootKey $_)) })
    }
}

function Read-CubismStateBytes {
    param([string]$StatePath)
    $stream = [System.IO.File]::Open($StatePath, [System.IO.FileMode]::Open, [System.IO.FileAccess]::Read, [System.IO.FileShare]::Read)
    try {
        $buffer = New-Object byte[] ($script:CubismMaxStateBytes + 1)
        $count = 0
        while ($count -lt $buffer.Length) {
            $read = $stream.Read($buffer, $count, $buffer.Length - $count)
            if ($read -eq 0) { break }
            $count += $read
        }
        if ($count -gt $script:CubismMaxStateBytes) { throw "state file is too large" }
        $utf8 = New-Object System.Text.UTF8Encoding($false, $true)
        return $utf8.GetString($buffer, 0, $count)
    }
    finally { $stream.Dispose() }
}
function Get-CubismInstallationHome {
    param([string]$StatePath)
    $parent = Split-Path -Parent $StatePath
    if ((Split-Path -Leaf $parent) -ieq "config") { return (Split-Path -Parent $parent) }
    return $parent
}

function Get-CubismShortcutDirectory {
    param([string]$Override = "")
    if (-not [string]::IsNullOrWhiteSpace($Override)) {
        return [System.IO.Path]::GetFullPath($Override).TrimEnd('\', '/')
    }
    $programs = [Environment]::GetFolderPath("Programs")
    if ([string]::IsNullOrWhiteSpace($programs)) {
        throw "Cannot resolve the current-user Start Menu Programs directory"
    }
    return [System.IO.Path]::GetFullPath((Join-Path $programs "Turboism")).TrimEnd('\', '/')
}

function Test-CubismManagedShortcutPath {
    param([string]$Path, [string]$Directory = "")
    if ([string]::IsNullOrWhiteSpace($Path)) { return $false }
    try {
        $directoryPath = [System.IO.Path]::GetFullPath((Get-CubismShortcutDirectory -Override $Directory)).TrimEnd('\', '/')
        $full = [System.IO.Path]::GetFullPath($Path)
        $prefix = $directoryPath + [System.IO.Path]::DirectorySeparatorChar
        $name = [System.IO.Path]::GetFileName($full)
        $nameOk = $name -match '(?i)^Turboism_Cubism_5\.[0-9]+(?:\.[0-9]+)*_[\p{L}\p{Nd}._-]{1,48}-[0-9A-F]{12}(?:-D3D)?\.lnk$' -or
            $name -match '(?i)^Turboism Cubism 5\.[0-9]+(?:\.[0-9]+)* \[[\p{L}\p{Nd}._ \-]{1,48}-[0-9A-F]{12}\](?: - D3D)?\.lnk$'
        return $full.StartsWith($prefix, [System.StringComparison]::OrdinalIgnoreCase) -and
            [System.IO.Path]::GetDirectoryName($full).TrimEnd('\', '/') -ieq $directoryPath -and $nameOk
    }
    catch { return $false }
}

function Read-CubismInstallationState {
    param([string]$StatePath)
    $empty = [pscustomobject]@{
        Exists = $false; Valid = $true; Installations = @(); ManagedShortcuts = @()
        ManagedShortcutHashes = @(); ShortcutTakeovers = @(); BatIntegrations = @()
        LaunchMode = "independent"; Error = ""
    }
    try { $item = Get-Item -LiteralPath $StatePath -Force -ErrorAction Stop }
    catch [System.Management.Automation.ItemNotFoundException] { return $empty }
    catch {
        $empty.Exists = $true; $empty.Valid = $false; $empty.Error = $_.Exception.Message; return $empty
    }
    $empty.Exists = $true
    try {
        if (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) { throw "state file is a reparse point" }
        if ($item.PSIsContainer -or -not [System.IO.File]::Exists($StatePath)) { throw "state file is not regular" }
        $doc = Read-CubismStateBytes $StatePath | ConvertFrom-Json -ErrorAction Stop
        if ($null -eq $doc) { throw "state JSON is empty" }
        $stateKeys = @($doc.PSObject.Properties.Name)
        $requiredKeys = @("format", "schemaVersion", "installations", "managedShortcuts")
        $allowedKeys = @($requiredKeys + "launchMode" + "shortcutTakeovers" + "managedShortcutHashes" + "batIntegrations")
        if (@($requiredKeys | Where-Object { $stateKeys -notcontains $_ }).Count -gt 0 -or
            @($stateKeys | Where-Object { $allowedKeys -notcontains $_ }).Count -gt 0) {
            throw "unknown or missing state fields"
        }
        if ($doc.format -ne $script:CubismStateFormat) { throw "unsupported state format" }
        if (($doc.schemaVersion -isnot [int]) -and ($doc.schemaVersion -isnot [long])) { throw "unsupported state schema" }
        if ([int64]$doc.schemaVersion -ne $script:CubismStateSchemaVersion) { throw "unsupported state schema" }
        $mode = "independent"
        if ($stateKeys -contains "launchMode") {
            if ($doc.launchMode -isnot [string] -or @("independent", "takeover") -notcontains $doc.launchMode) { throw "invalid launch mode" }
            $mode = [string]$doc.launchMode
        }
        if ($doc.installations -isnot [array] -or $doc.installations.Count -gt $script:CubismMaxStateEntries) { throw "invalid installation entries" }
        if ($doc.managedShortcuts -isnot [array] -or $doc.managedShortcuts.Count -gt $script:CubismMaxShortcutEntries) { throw "invalid shortcut entries" }

        $installations = @()
        $rootKeys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
        foreach ($entry in @($doc.installations)) {
            $entryKeys = if ($null -eq $entry) { @() } else { @($entry.PSObject.Properties.Name) }
            $requiredEntryKeys = @("root", "version", "selected")
            if ($null -eq $entry -or $entryKeys.Count -ne $requiredEntryKeys.Count -or
                @($requiredEntryKeys | Where-Object { $entryKeys -notcontains $_ }).Count -gt 0 -or
                $entry.root -isnot [string] -or $entry.version -isnot [string] -or $entry.selected -isnot [bool]) {
                throw "invalid installation entry shape"
            }
            if ($entry.root.Length -eq 0 -or $entry.root.Length -gt $script:CubismMaxStateFieldLength -or $entry.version.Length -gt 16) {
                throw "invalid installation entry bounds"
            }
            $canonical = ConvertTo-CubismCanonicalRoot $entry.root
            $key = Get-CubismRootKey $canonical
            if ($null -eq $key -or -not $rootKeys.Add($key)) { throw "duplicate installation root" }
            $installations += [pscustomobject]@{ Root = $canonical; Version = $entry.version; Selected = [bool]$entry.selected }
        }

        $shortcuts = @()
        $shortcutKeys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
        foreach ($shortcut in @($doc.managedShortcuts)) {
            if ($shortcut -isnot [string] -or $shortcut.Length -eq 0 -or $shortcut.Length -gt $script:CubismMaxStateFieldLength -or
                -not (Test-CubismManagedShortcutPath $shortcut)) { throw "invalid managed shortcut path" }
            $key = [System.IO.Path]::GetFullPath($shortcut).ToUpperInvariant()
            if (-not $shortcutKeys.Add($key)) { throw "duplicate managed shortcut path" }
            $shortcuts += $shortcut
        }

        $hashes = @()
        if ($stateKeys -contains "managedShortcutHashes") {
            if ($null -eq $doc.managedShortcutHashes -or @($doc.managedShortcutHashes).Count -gt $script:CubismMaxShortcutEntries) { throw "invalid managed shortcut hashes" }
            foreach ($record in @($doc.managedShortcutHashes)) {
                $recordKeys = if ($null -eq $record) { @() } else { @($record.PSObject.Properties.Name) }
                if ($null -eq $record -or $recordKeys.Count -ne 2 -or $recordKeys -notcontains "path" -or $recordKeys -notcontains "sha256" -or
                    $record.path -isnot [string] -or $record.sha256 -isnot [string] -or $record.path.Length -eq 0 -or
                    $record.path.Length -gt $script:CubismMaxStateFieldLength -or $record.sha256 -notmatch '^[0-9A-Fa-f]{64}$' -or
                    -not (Test-CubismManagedShortcutPath $record.path)) { throw "invalid managed shortcut hash" }
                $key = [System.IO.Path]::GetFullPath($record.path).ToUpperInvariant()
                if (-not $shortcutKeys.Contains($key)) { throw "managed shortcut hash has no owned path" }
                $hashes += [pscustomobject]@{ Path = $record.path; Sha256 = $record.sha256.ToUpperInvariant() }
            }
        }

        $takeovers = @()
        if ($stateKeys -contains "shortcutTakeovers") {
            if ($null -eq $doc.shortcutTakeovers -or @($doc.shortcutTakeovers).Count -gt 128) { throw "invalid shortcut takeovers" }
            foreach ($record in @($doc.shortcutTakeovers)) {
                $recordKeys = if ($null -eq $record) { @() } else { @($record.PSObject.Properties.Name) }
                $expected = @("shortcutPath", "backupPath", "originalSha256", "managedSha256", "root", "variant", "status")
                if ($null -eq $record -or $recordKeys.Count -ne $expected.Count -or
                    @($expected | Where-Object { $recordKeys -notcontains $_ }).Count -gt 0 -or
                    $record.shortcutPath -isnot [string] -or $record.backupPath -isnot [string] -or
                    $record.originalSha256 -isnot [string] -or $record.managedSha256 -isnot [string] -or
                    $record.root -isnot [string] -or $record.variant -isnot [string] -or $record.status -isnot [string]) {
                    throw "invalid shortcut takeover record"
                }
                if ($record.shortcutPath.Length -eq 0 -or $record.shortcutPath.Length -gt $script:CubismMaxStateFieldLength -or
                    $record.backupPath.Length -eq 0 -or $record.backupPath.Length -gt $script:CubismMaxStateFieldLength -or
                    $record.root.Length -eq 0 -or $record.root.Length -gt $script:CubismMaxStateFieldLength -or
                    @("normal", "d3d") -notcontains $record.variant -or @("pending", "active", "conflict") -notcontains $record.status -or
                    $record.originalSha256 -notmatch '^[0-9A-Fa-f]{64}$' -or
                    ($record.status -eq "active" -and $record.managedSha256 -notmatch '^[0-9A-Fa-f]{64}$') -or
                    ($record.status -ne "active" -and $record.managedSha256.Length -gt 0 -and $record.managedSha256 -notmatch '^[0-9A-Fa-f]{64}$')) {
                    throw "invalid shortcut takeover record bounds"
                }
                $stateHome = Get-CubismInstallationHome $StatePath
                if (-not (Test-CubismTakeoverShortcutPath $record.shortcutPath) -or
                    -not (Test-CubismConfinedBackupPath -TurboismHome $stateHome -RelativePath $record.backupPath)) {
                    throw "shortcut takeover path is outside an allowed boundary"
                }
                $takeovers += [pscustomobject]@{
                    ShortcutPath = [System.IO.Path]::GetFullPath($record.shortcutPath)
                    BackupPath = $record.backupPath
                    OriginalSha256 = $record.originalSha256.ToUpperInvariant()
                    ManagedSha256 = $record.managedSha256.ToUpperInvariant()
                    Root = $record.root; Variant = $record.variant; Status = $record.status
                }
            }
        }
        $batIntegrations = @()
        if ($stateKeys -contains "batIntegrations") {
            if ($null -eq $doc.batIntegrations -or @($doc.batIntegrations).Count -gt $script:CubismMaxStateEntries) { throw "invalid BAT integrations" }
            foreach ($record in @($doc.batIntegrations)) {
                $keys = if ($null -eq $record) { @() } else { @($record.PSObject.Properties.Name) }
                $expected = @("path", "backupPath", "originalSha256", "managedSha256")
                if ($null -eq $record -or $keys.Count -ne $expected.Count -or
                    @($expected | Where-Object { $keys -notcontains $_ }).Count -gt 0 -or
                    $record.path -isnot [string] -or $record.backupPath -isnot [string] -or
                    $record.originalSha256 -isnot [string] -or $record.managedSha256 -isnot [string] -or
                    $record.originalSha256 -notmatch '^[0-9A-Fa-f]{64}$' -or
                    $record.managedSha256 -notmatch '^[0-9A-Fa-f]{64}$') { throw "invalid BAT integration record" }
                $path = [System.IO.Path]::GetFullPath($record.path)
                $backup = [System.IO.Path]::GetFullPath($record.backupPath)
                if ([System.IO.Path]::GetFileName($path) -notmatch '(?i)^CubismEditor5(?:[-_]?D3D)?\.bat$' -or
                    $backup -ine ($path + ".turboism-original.bak")) { throw "BAT integration path is invalid" }
                $batIntegrations += [pscustomobject]@{
                    Path = $path; BackupPath = $backup
                    OriginalSha256 = $record.originalSha256.ToUpperInvariant()
                    ManagedSha256 = $record.managedSha256.ToUpperInvariant()
                }
            }
        }
        $empty.Installations = @($installations); $empty.ManagedShortcuts = @($shortcuts)
        $empty.ManagedShortcutHashes = @($hashes); $empty.ShortcutTakeovers = @($takeovers)
        $empty.BatIntegrations = @($batIntegrations); $empty.LaunchMode = $mode
        return $empty
    }
    catch {
        $empty.Valid = $false; $empty.Installations = @(); $empty.ManagedShortcuts = @()
        $empty.ManagedShortcutHashes = @(); $empty.ShortcutTakeovers = @(); $empty.BatIntegrations = @()
        $empty.Error = $_.Exception.Message
        return $empty
    }
}

function Write-CubismInstallationState {
    param(
        [string]$StatePath,
        [object[]]$Candidates,
        [string[]]$ManagedShortcuts = @(),
        [object[]]$ManagedShortcutHashes = @(),
        [object[]]$ShortcutTakeovers = @(),
        [object[]]$BatIntegrations = @(),
        [string]$LaunchMode = "independent"
    )
    if (@("independent", "takeover") -notcontains $LaunchMode) { throw "invalid launch mode" }
    $parent = Split-Path -Parent $StatePath
    $installationHome = Get-CubismInstallationHome $StatePath
    if (-not (Test-CubismNormalDirectory $parent)) { throw "Turboism home does not exist: $parent" }
    if (@($Candidates).Count -gt $script:CubismMaxStateEntries) { throw "too many installation entries" }
    $rootKeys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    $entries = @($Candidates | ForEach-Object {
        if ([string]::IsNullOrWhiteSpace($_.CanonicalRoot) -or $_.CanonicalRoot.Length -gt $script:CubismMaxStateFieldLength) { throw "invalid installation root" }
        $rootKey = Get-CubismRootKey $_.CanonicalRoot
        if ($null -eq $rootKey -or -not $rootKeys.Add($rootKey)) { throw "duplicate installation root" }
        if ([string]$_.Version -and $_.Version.Length -gt 16) { throw "invalid installation version" }
        [ordered]@{ root = $_.CanonicalRoot; version = [string]$_.Version; selected = [bool]$_.Selected }
    })
    $owned = @($ManagedShortcuts)
    if ($owned.Count -gt $script:CubismMaxShortcutEntries) { throw "too many managed shortcuts" }
    $shortcutKeys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    foreach ($shortcut in $owned) {
        if ([string]::IsNullOrWhiteSpace($shortcut) -or $shortcut.Length -gt $script:CubismMaxStateFieldLength -or
            -not (Test-CubismManagedShortcutPath $shortcut)) { throw "invalid managed shortcut path" }
        if (-not $shortcutKeys.Add([System.IO.Path]::GetFullPath($shortcut).ToUpperInvariant())) { throw "duplicate managed shortcut" }
    }
    $hashEntries = @()
    foreach ($record in @($ManagedShortcutHashes)) {
        if ($null -eq $record -or $record.Path -isnot [string] -or $record.Sha256 -isnot [string] -or
            -not $shortcutKeys.Contains([System.IO.Path]::GetFullPath($record.Path).ToUpperInvariant()) -or
            $record.Sha256 -notmatch '^[0-9A-Fa-f]{64}$') { throw "invalid managed shortcut hash" }
        $hashEntries += [ordered]@{ path = $record.Path; sha256 = $record.Sha256.ToUpperInvariant() }
    }
    if ($hashEntries.Count -gt $script:CubismMaxShortcutEntries) { throw "too many managed shortcut hashes" }
    if (@($ShortcutTakeovers).Count -gt 128) { throw "too many shortcut takeovers" }
    $takeoverEntries = @()
    foreach ($record in @($ShortcutTakeovers)) {
        if ($null -eq $record -or $record.ShortcutPath -isnot [string] -or $record.BackupPath -isnot [string] -or
            $record.OriginalSha256 -isnot [string] -or $record.ManagedSha256 -isnot [string] -or $record.Root -isnot [string] -or
            $record.Variant -isnot [string] -or $record.Status -isnot [string] -or
            -not (Test-CubismTakeoverShortcutPath $record.ShortcutPath) -or
            -not (Test-CubismConfinedBackupPath -TurboismHome $installationHome -RelativePath $record.BackupPath) -or
            $record.OriginalSha256 -notmatch '^[0-9A-Fa-f]{64}$' -or
            ($record.Status -eq "active" -and $record.ManagedSha256 -notmatch '^[0-9A-Fa-f]{64}$') -or
            ($record.Status -ne "active" -and $record.ManagedSha256.Length -gt 0 -and $record.ManagedSha256 -notmatch '^[0-9A-Fa-f]{64}$') -or
            @("normal", "d3d") -notcontains $record.Variant -or @("pending", "active", "conflict") -notcontains $record.Status) {
            throw "invalid shortcut takeover record"
        }
        $takeoverEntries += [ordered]@{
            shortcutPath = $record.ShortcutPath; backupPath = $record.BackupPath; originalSha256 = $record.OriginalSha256.ToUpperInvariant()
            managedSha256 = $record.ManagedSha256.ToUpperInvariant(); root = $record.Root; variant = $record.Variant; status = $record.Status
        }
    }
    $batEntries = @()
    foreach ($record in @($BatIntegrations)) {
        if ($null -eq $record -or $record.Path -isnot [string] -or $record.BackupPath -isnot [string] -or
            $record.OriginalSha256 -isnot [string] -or $record.ManagedSha256 -isnot [string] -or
            $record.OriginalSha256 -notmatch '^[0-9A-Fa-f]{64}$' -or $record.ManagedSha256 -notmatch '^[0-9A-Fa-f]{64}$') {
            throw "invalid BAT integration record"
        }
        $path = [System.IO.Path]::GetFullPath($record.Path)
        $backup = [System.IO.Path]::GetFullPath($record.BackupPath)
        if ([System.IO.Path]::GetFileName($path) -notmatch '(?i)^CubismEditor5(?:[-_]?D3D)?\.bat$' -or
            $backup -ine ($path + ".turboism-original.bak")) { throw "invalid BAT integration path" }
        $batEntries += [ordered]@{
            path = $path; backupPath = $backup
            originalSha256 = $record.OriginalSha256.ToUpperInvariant()
            managedSha256 = $record.ManagedSha256.ToUpperInvariant()
        }
    }
    if ($batEntries.Count -gt $script:CubismMaxStateEntries) { throw "too many BAT integrations" }
    $doc = [ordered]@{
        format = $script:CubismStateFormat; schemaVersion = $script:CubismStateSchemaVersion
        installations = $entries; managedShortcuts = @($owned); launchMode = $LaunchMode
    }
    if ($takeoverEntries.Count -gt 0) { $doc.shortcutTakeovers = $takeoverEntries }
    if ($hashEntries.Count -gt 0) { $doc.managedShortcutHashes = $hashEntries }
    if ($batEntries.Count -gt 0) { $doc.batIntegrations = $batEntries }
    $text = $doc | ConvertTo-Json -Depth 8 -Compress
    $encoding = New-Object System.Text.UTF8Encoding($false)
    if ($encoding.GetByteCount($text) -gt $script:CubismMaxStateBytes) { throw "state JSON exceeds $($script:CubismMaxStateBytes) bytes" }
    $temporary = "$StatePath.$PID.$([guid]::NewGuid().ToString('N')).tmp"
    try {
        [System.IO.File]::WriteAllText($temporary, $text, $encoding)
        if (Test-Path -LiteralPath $StatePath -PathType Leaf) {
            $target = Get-Item -LiteralPath $StatePath -Force -ErrorAction Stop
            if (($target.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) { throw "state file is a reparse point" }
            Invoke-CubismAtomicFileReplace -Source $temporary -Destination $StatePath
        }
        else { [System.IO.File]::Move($temporary, $StatePath) }
    }
    finally {
        if (Test-Path -LiteralPath $temporary -PathType Leaf) { Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue }
    }
}

function Invoke-CubismAtomicFileReplace {
    param([string]$Source, [string]$Destination)
    # Same-volume atomic replacement with an explicit replacement-backup path,
    # required on PowerShell hosts where a $null backup is rejected.
    $directory = Split-Path -Parent $Destination
    $backupName = [System.IO.Path]::GetFileName($Destination) + ".$PID." + [guid]::NewGuid().ToString('N') + ".replacement-backup"
    $backup = Join-Path $directory $backupName
    $succeeded = $false
    try {
        [System.IO.File]::Replace($Source, $Destination, $backup, $true)
        $succeeded = $true
    }
    finally {
        # The backup is deleted only after a successful replace; a thrown or
        # incomplete replace leaves any created backup as recovery bytes.
        if ($succeeded -and (Test-Path -LiteralPath $backup -PathType Leaf)) {
            Remove-Item -LiteralPath $backup -Force -ErrorAction SilentlyContinue
        }
    }
}

# The SHA-256 helpers below bind identity: they pin a discovered file or snapshot
# so a later launch can detect that it changed between check and use (TOCTOU) and
# derive stable names. They are not a tamper defense; the hashes are stored beside
# the files they describe.
function Get-CubismFileStamp {
    param([string]$Path)
    if (-not (Test-CubismNormalFile $Path)) { throw "file is not a normal file: $Path" }
    $item = Get-Item -LiteralPath $Path -Force -ErrorAction Stop
    return "$($item.Length):$($item.LastWriteTimeUtc.Ticks)"
}

function Get-CubismBytesSha256 {
    param([byte[]]$Bytes)
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try { return ([System.BitConverter]::ToString($sha.ComputeHash($Bytes))).Replace("-", "").ToUpperInvariant() }
    finally { $sha.Dispose() }
}

function Get-CubismSha256 {
    param([string]$Path)
    if (-not (Test-CubismNormalFile $Path)) { throw "file is not a normal file: $Path" }
    $sha = [System.Security.Cryptography.SHA256]::Create()
    $stream = [System.IO.File]::Open($Path, [System.IO.FileMode]::Open, [System.IO.FileAccess]::Read, [System.IO.FileShare]::Read)
    try { return ([System.BitConverter]::ToString($sha.ComputeHash($stream))).Replace("-", "").ToUpperInvariant() }
    finally { $stream.Dispose(); $sha.Dispose() }
}

function Get-CubismTextSha256 {
    param([string]$Text)
    return Get-CubismBytesSha256 ([System.Text.Encoding]::UTF8.GetBytes($Text))
}

function Test-CubismNormalFile {
    param([string]$Path)
    try {
        $item = Get-Item -LiteralPath $Path -Force -ErrorAction Stop
        return (-not $item.PSIsContainer -and ($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -eq 0 -and [System.IO.File]::Exists($item.FullName))
    }
    catch { return $false }
}

function Test-CubismNormalDirectory {
    param([string]$Path)
    try {
        $item = Get-Item -LiteralPath $Path -Force -ErrorAction Stop
        return ($item.PSIsContainer -and ($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -eq 0)
    }
    catch { return $false }
}

function Get-CubismCurrentUserShortcutRoots {
    $roots = New-Object System.Collections.Generic.List[string]
    $keys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    foreach ($value in @([Environment]::GetFolderPath("Desktop"), [Environment]::GetFolderPath("Programs"))) {
        if ([string]::IsNullOrWhiteSpace($value)) { continue }
        $canonical = ConvertTo-CubismCanonicalRoot $value
        if ($null -ne $canonical -and (Test-CubismNormalDirectory $canonical) -and $keys.Add($canonical)) { [void]$roots.Add($canonical) }
    }
    if ($roots.Count -eq 0 -and -not [string]::IsNullOrWhiteSpace($env:APPDATA)) {
        $fallback = Join-Path $env:APPDATA "Microsoft\Windows\Start Menu\Programs"
        $canonical = ConvertTo-CubismCanonicalRoot $fallback
        if ($null -ne $canonical -and (Test-CubismNormalDirectory $canonical) -and $keys.Add($canonical)) { [void]$roots.Add($canonical) }
    }
    return @($roots)
}

function Test-CubismPathUnderRoots {
    param([string]$Path, [string[]]$Roots)
    try {
        $full = [System.IO.Path]::GetFullPath($Path)
        foreach ($root in @($Roots)) {
            $canonical = ConvertTo-CubismCanonicalRoot $root
            if ($null -eq $canonical) { continue }
            $prefix = $canonical.TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
            if (-not $full.StartsWith($prefix, [System.StringComparison]::OrdinalIgnoreCase)) { continue }
            $cursor = [System.IO.Path]::GetDirectoryName($full)
            $valid = $true
            while ($null -ne $cursor -and $cursor.Length -ge $canonical.Length) {
                if (-not (Test-CubismNormalDirectory $cursor)) { $valid = $false; break }
                if ($cursor.TrimEnd('\', '/') -ieq $canonical.TrimEnd('\', '/')) { break }
                $cursor = [System.IO.Path]::GetDirectoryName($cursor)
            }
            if ($valid) { return $true }
        }
    }
    catch { }
    return $false
}

function Test-CubismTakeoverShortcutPath {
    param([string]$Path, [string[]]$Roots = @())
    if ([string]::IsNullOrWhiteSpace($Path) -or [System.IO.Path]::GetExtension($Path) -ine ".lnk") { return $false }
    if ($Roots.Count -eq 0) { $Roots = @(Get-CubismCurrentUserShortcutRoots) }
    return Test-CubismPathUnderRoots -Path $Path -Roots $Roots
}

function Get-CubismShortcutFiles {
    param(
        [string[]]$Roots = @(),
        [int]$MaxEntries = $script:CubismMaxScanEntries,
        [int]$MaxResults = $script:CubismMaxScanResults
    )
    $queue = New-Object System.Collections.Generic.Queue[object]
    $seen = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    $result = New-Object System.Collections.Generic.List[string]
    foreach ($root in @($Roots)) {
        $canonical = ConvertTo-CubismCanonicalRoot $root
        if ($null -ne $canonical -and (Test-CubismNormalDirectory $canonical) -and $seen.Add($canonical)) { $queue.Enqueue([pscustomobject]@{ Path = $canonical; Depth = 0 }) }
    }
    $inspected = 0
    while ($queue.Count -gt 0 -and $inspected -lt $MaxEntries -and $result.Count -lt $MaxResults) {
        $node = $queue.Dequeue()
        foreach ($item in @(Get-ChildItem -LiteralPath $node.Path -Force -ErrorAction SilentlyContinue)) {
            $inspected++
            if ($inspected -gt $MaxEntries) { break }
            if (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) { continue }
            if ($item.PSIsContainer) {
                if ($node.Depth -lt 8 -and $seen.Add($item.FullName)) { $queue.Enqueue([pscustomobject]@{ Path = $item.FullName; Depth = $node.Depth + 1 }) }
            }
            elseif ($item.Extension -ieq ".lnk" -and (Test-CubismNormalFile $item.FullName)) { [void]$result.Add($item.FullName) }
            if ($result.Count -ge $MaxResults) { break }
        }
    }
    return @($result)
}

function Get-CubismShortcutTarget {
    param([string]$Path)
    if (-not (Test-CubismNormalFile $Path)) { throw "shortcut is not a normal file" }
    $shell = $null; $shortcut = $null
    try {
        $shell = New-Object -ComObject WScript.Shell
        $shortcut = $shell.CreateShortcut($Path)
        if ([string]::IsNullOrWhiteSpace($shortcut.TargetPath)) { return $null }
        return [System.IO.Path]::GetFullPath($shortcut.TargetPath)
    }
    finally {
        if ($null -ne $shortcut) { [void][Runtime.InteropServices.Marshal]::ReleaseComObject($shortcut) }
        if ($null -ne $shell) { [void][Runtime.InteropServices.Marshal]::ReleaseComObject($shell) }
    }
}

function Test-CubismConfinedBackupPath {
    param([string]$TurboismHome, [string]$RelativePath)
    # R12: only the exact relative name installer/shortcut-backups/<64-hex>.lnk
    # (either normal slash spelling) is admitted. Absolute paths, traversal,
    # nesting, alternate names, and alternate locations below home are rejected.
    if ([string]::IsNullOrWhiteSpace($TurboismHome) -or [string]::IsNullOrWhiteSpace($RelativePath)) { return $false }
    try {
        if ([System.IO.Path]::IsPathRooted($RelativePath)) { return $false }
        $parts = $RelativePath.Replace('/', '\').Split([char]'\')
        if ($parts.Count -ne 3) { return $false }
        if ($parts[0] -ine "installer" -or $parts[1] -ine "shortcut-backups") { return $false }
        if ($parts[2] -notmatch '^[0-9A-Fa-f]{64}\.lnk$') { return $false }
        $canonicalHomeFull = [System.IO.Path]::GetFullPath($TurboismHome).TrimEnd('\', '/')
        $full = [System.IO.Path]::GetFullPath([System.IO.Path]::Combine($canonicalHomeFull, $parts[0], $parts[1], $parts[2]))
        $prefix = $canonicalHomeFull + [System.IO.Path]::DirectorySeparatorChar
        return $full.StartsWith($prefix, [System.StringComparison]::OrdinalIgnoreCase)
    }
    catch { return $false }
}

function Test-CubismBackupChain {
    param([string]$TurboismHome)
    # R12: the real Home -> installer -> shortcut-backups directory chain must be
    # normal non-reparse directories immediately before any backup use.
    try {
        $canonicalHomeFull = [System.IO.Path]::GetFullPath($TurboismHome)
        foreach ($path in @(
            $canonicalHomeFull,
            [System.IO.Path]::Combine($canonicalHomeFull, "installer"),
            [System.IO.Path]::Combine($canonicalHomeFull, "installer", "shortcut-backups")
        )) {
            if (-not (Test-CubismNormalDirectory $path)) { return $false }
        }
        return $true
    }
    catch { return $false }
}

function Get-CubismResolvedBackupPath {
    param([string]$TurboismHome, [string]$RelativePath)
    # R12: exact-name confinement plus the normal non-reparse directory chain
    # are revalidated immediately before a backup read/restore/delete.
    if (-not (Test-CubismConfinedBackupPath -TurboismHome $TurboismHome -RelativePath $RelativePath)) { throw "shortcut backup path is outside the confined backup directory: $RelativePath" }
    if (-not (Test-CubismBackupChain $TurboismHome)) { throw "shortcut backup directory chain is not a normal directory chain: $TurboismHome" }
    $canonicalHomeFull = [System.IO.Path]::GetFullPath($TurboismHome)
    $parts = $RelativePath.Replace('/', '\').Split([char]'\')
    return [System.IO.Path]::Combine($canonicalHomeFull, $parts[0], $parts[1], $parts[2])
}

function Get-CubismBackupDirectory {
    param([string]$TurboismHome)
    if (-not (Test-CubismNormalDirectory $TurboismHome)) { throw "Turboism home is not a normal directory" }
    $installer = Join-Path $TurboismHome "installer"
    $directory = Join-Path $installer "shortcut-backups"
    foreach ($path in @($installer, $directory)) {
        if (Test-Path -LiteralPath $path) {
            if (-not (Test-CubismNormalDirectory $path)) { throw "shortcut backup directory is not a normal directory" }
        }
        else { New-Item -ItemType Directory -Path $path -Force | Out-Null }
    }
    return $directory
}

function Get-CubismBackupPathForShortcut {
    param([string]$TurboismHome, [string]$ShortcutPath)
    $name = (Get-CubismTextSha256 ([System.IO.Path]::GetFullPath($ShortcutPath))) + ".lnk"
    return [pscustomobject]@{ Relative = "installer\shortcut-backups\$name"; Full = (Join-Path (Get-CubismBackupDirectory $TurboismHome) $name) }
}

function Get-CubismBackupBytes {
    param([string]$TurboismHome)
    if (-not (Test-CubismBackupChain $TurboismHome)) { throw "shortcut backup directory chain is not a normal directory chain: $TurboismHome" }
    $directory = Join-Path (Join-Path $TurboismHome "installer") "shortcut-backups"
    $bytes = 0L
    foreach ($item in @(Get-ChildItem -LiteralPath $directory -Filter *.lnk -File -Force -ErrorAction SilentlyContinue)) {
        if (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) { throw "shortcut backup is a reparse point" }
        $bytes += [int64]$item.Length
    }
    return $bytes
}

function New-CubismManagedShortcutStaged {
    param([string]$TurboismHome, [object]$Candidate, [string]$Variant, [string]$Path)
    $directory = Split-Path -Parent $Path
    if (-not (Test-CubismNormalDirectory $directory)) { throw "shortcut directory is not a normal directory" }
    $existing = $null
    try { $existing = Get-Item -LiteralPath $Path -Force -ErrorAction Stop } catch [System.Management.Automation.ItemNotFoundException] { }
    if ($null -ne $existing -and (($existing.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0 -or $existing.PSIsContainer)) { throw "shortcut path is not a regular file" }
    $powershell = Join-Path $env:WINDIR "System32\WindowsPowerShell\v1.0\powershell.exe"
    $scriptPath = Join-Path $script:CubismScriptRoot "launch-cubism-turboism.ps1"
    if (-not (Test-CubismNormalFile $scriptPath)) { throw "managed launcher is missing" }
    $quote = { param([string]$value) '"' + $value.Replace('"', '\"') + '"' }
    $arguments = "-NoProfile -ExecutionPolicy Bypass -File $(& $quote $scriptPath) -Home $(& $quote $TurboismHome) -CubismRoot $(& $quote $Candidate.CanonicalRoot)"
    if ($Variant -eq "d3d") { $arguments += " -Variant d3d" } else { $arguments += " -Variant normal" }
    $temporary = Join-Path $directory (".turboism-" + [guid]::NewGuid().ToString("N") + ".lnk")
    $shell = $null; $shortcut = $null
    try {
        $shell = New-Object -ComObject WScript.Shell
        $shortcut = $shell.CreateShortcut($temporary)
        $shortcut.TargetPath = $powershell; $shortcut.Arguments = $arguments; $shortcut.WorkingDirectory = $TurboismHome
        $shortcut.Description = "Turboism managed Cubism $($Candidate.Version) launch"
        $iconPath = Join-Path $TurboismHome "turboism.ico"
        if (Test-CubismNormalFile $iconPath) { $shortcut.IconLocation = "$iconPath,0" }
        $shortcut.Save()
        if (-not (Test-CubismNormalFile $temporary)) { throw "managed shortcut publication did not create a regular file" }
        return [pscustomobject]@{ Temporary = $temporary; Hash = (Get-CubismSha256 $temporary) }
    }
    finally {
        if ($null -ne $shortcut) { [void][Runtime.InteropServices.Marshal]::ReleaseComObject($shortcut) }
        if ($null -ne $shell) { [void][Runtime.InteropServices.Marshal]::ReleaseComObject($shell) }
    }
}

function Publish-CubismStagedShortcut {
    param([string]$Temporary, [string]$Path)
    if (-not (Test-CubismNormalFile $Temporary)) { throw "staged shortcut is not a normal file" }
    if (Test-Path -LiteralPath $Path) {
        if (-not (Test-CubismNormalFile $Path)) { throw "shortcut destination is not a normal file" }
        Invoke-CubismAtomicFileReplace -Source $Temporary -Destination $Path
    }
    else { [System.IO.File]::Move($Temporary, $Path) }
    if (-not (Test-CubismNormalFile $Path)) { throw "shortcut publication failed" }
    return (Get-CubismSha256 $Path)
}

function Get-CubismShortcutName {
    param([object]$Candidate, [string]$Variant = "normal")
    $hash = (Get-CubismTextSha256 $Candidate.CanonicalRoot.ToUpperInvariant()).Substring(0, 12)
    $identity = $Candidate.CanonicalRoot -replace '[:\\/]+', '_' -replace '[^\p{L}\p{Nd}._-]', '_' -replace '_+', '_'
    $identity = $identity.Trim('_', '-')
    if ($identity.Length -gt 48) { $identity = $identity.Substring($identity.Length - 48).TrimStart('_', '-') }
    $suffix = if ($Variant -eq "d3d") { "-D3D" } else { "" }
    return "Turboism_Cubism_$($Candidate.Version)_$identity-$hash$suffix.lnk"
}

function Get-CubismShortcutPath {
    param([object]$Candidate, [string]$Variant = "normal", [string]$Directory = "")
    return Join-Path (Get-CubismShortcutDirectory -Override $Directory) (Get-CubismShortcutName $Candidate $Variant)
}

function New-CubismManagedShortcut {
    param(
        [string]$TurboismHome, [object]$Candidate, [string]$Variant = "normal", [string]$ShortcutDirectory = ""
    )
    $directory = Get-CubismShortcutDirectory -Override $ShortcutDirectory
    if (Test-Path -LiteralPath $directory) {
        if (-not (Test-CubismNormalDirectory $directory)) { throw "shortcut directory is not a normal directory" }
    }
    else { New-Item -ItemType Directory -Path $directory -Force | Out-Null }
    $path = Get-CubismShortcutPath -Candidate $Candidate -Variant $Variant -Directory $directory
    $staged = $null
    try {
        $staged = New-CubismManagedShortcutStaged -TurboismHome $TurboismHome -Candidate $Candidate -Variant $Variant -Path $path
        [void](Publish-CubismStagedShortcut -Temporary $staged.Temporary -Path $path)
        return $path
    }
    finally {
        if ($null -ne $staged -and (Test-Path -LiteralPath $staged.Temporary -PathType Leaf)) { Remove-Item -LiteralPath $staged.Temporary -Force -ErrorAction SilentlyContinue }
    }
}

function Remove-CubismManagedShortcuts {
    param(
        [string[]]$Paths = @(), [string]$Directory = "", [object[]]$HashRecords = @()
    )
    $failed = New-Object System.Collections.Generic.List[string]
    $hashes = @{}
    foreach ($record in @($HashRecords)) { if ($null -ne $record -and $record.Path) { $hashes[[System.IO.Path]::GetFullPath($record.Path).ToUpperInvariant()] = [string]$record.Sha256 } }
    foreach ($path in @($Paths)) {
        try {
            if (-not (Test-CubismManagedShortcutPath $path -Directory $Directory)) { [void]$failed.Add($path); continue }
            $full = [System.IO.Path]::GetFullPath($path)
            if (Test-Path -LiteralPath $full) {
                if (-not (Test-CubismNormalFile $full)) { [void]$failed.Add($path); continue }
                $key = $full.ToUpperInvariant()
                if ($hashes.ContainsKey($key) -and (Get-CubismSha256 $full) -ine $hashes[$key]) { [void]$failed.Add($path); continue }
                Remove-Item -LiteralPath $full -Force -ErrorAction Stop
                if (Test-Path -LiteralPath $full) { [void]$failed.Add($path) }
            }
        }
        catch { [void]$failed.Add($path) }
    }
    return @($failed)
}

function Get-CubismTakeoverMatches {
    param([object[]]$Candidates = @(), [string[]]$ShortcutRoots = @())
    if ($ShortcutRoots.Count -eq 0) { $ShortcutRoots = @(Get-CubismCurrentUserShortcutRoots) }
    $targets = @{}
    foreach ($candidate in @($Candidates | Where-Object { $_.Selected -and $_.Selectable })) {
        if (Test-CubismNormalFile $candidate.OfficialBat) { $targets[[System.IO.Path]::GetFullPath($candidate.OfficialBat).ToUpperInvariant()] = [pscustomobject]@{ Candidate = $candidate; Variant = "normal" } }
        if (-not [string]::IsNullOrWhiteSpace($candidate.D3DBat) -and (Test-CubismNormalFile $candidate.D3DBat)) { $targets[[System.IO.Path]::GetFullPath($candidate.D3DBat).ToUpperInvariant()] = [pscustomobject]@{ Candidate = $candidate; Variant = "d3d" } }
    }
    $matches = [System.Collections.Generic.List[object]]::new()
    foreach ($shortcut in @(Get-CubismShortcutFiles -Roots $ShortcutRoots)) {
        try {
            $target = Get-CubismShortcutTarget $shortcut
            if ([string]::IsNullOrWhiteSpace($target)) { continue }
            $key = [System.IO.Path]::GetFullPath($target).ToUpperInvariant()
            if ($targets.ContainsKey($key)) {
                $match = $targets[$key]
                [void]$matches.Add([pscustomobject]@{ ShortcutPath = $shortcut; Candidate = $match.Candidate; Variant = $match.Variant; Target = $target })
            }
        }
        catch { }
    }
    return @($matches)
}

function Get-CubismTakeoverPreview {
    param([object[]]$Candidates = @(), [object]$State = $null, [string[]]$ShortcutRoots = @())
    $matches = @(Get-CubismTakeoverMatches -Candidates $Candidates -ShortcutRoots $ShortcutRoots)
    $variants = [System.Collections.Generic.List[object]]::new()
    foreach ($candidate in @($Candidates | Where-Object { $_.Selected -and $_.Selectable })) {
        [void]$variants.Add([pscustomobject]@{ Candidate = $candidate; Variant = "normal" })
        if (-not [string]::IsNullOrWhiteSpace($candidate.D3DBat)) { [void]$variants.Add([pscustomobject]@{ Candidate = $candidate; Variant = "d3d" }) }
    }
    $unmatched = @($variants | Where-Object { $v = $_; @($matches | Where-Object { $_.Candidate.Key -eq $v.Candidate.Key -and $_.Variant -eq $v.Variant }).Count -eq 0 })
    $conflicts = [System.Collections.Generic.List[object]]::new()
    if ($null -ne $State -and $State.Valid) {
        foreach ($record in @($State.ShortcutTakeovers)) {
            try {
                if (-not (Test-CubismNormalFile $record.ShortcutPath)) { continue }
                $hash = Get-CubismSha256 $record.ShortcutPath
                if ($hash -ine $record.ManagedSha256 -and $hash -ine $record.OriginalSha256) { [void]$conflicts.Add($record) }
            }
            catch { [void]$conflicts.Add($record) }
        }
    }
    return [pscustomobject]@{ Eligible = @($matches); Unmatched = @($unmatched); Conflicted = @($conflicts) }
}

function Restore-CubismTakeoverRecords {
    param([string]$TurboismHome, [object[]]$Records = @())
    $plans = [System.Collections.Generic.List[object]]::new()
    foreach ($record in @($Records)) {
        $backup = Get-CubismResolvedBackupPath -TurboismHome $TurboismHome -RelativePath $record.BackupPath
        $currentExists = Test-Path -LiteralPath $record.ShortcutPath
        if ($currentExists -and -not (Test-CubismNormalFile $record.ShortcutPath)) { throw "shortcut takeover target is not a normal file: $($record.ShortcutPath)" }
        $currentHash = if ($currentExists) { Get-CubismSha256 $record.ShortcutPath } else { $null }
        if ($null -eq $currentHash -or $currentHash -eq $record.ManagedSha256) {
            if (-not (Test-CubismNormalFile $backup)) { throw "shortcut takeover backup is missing: $backup" }
            if ((Get-CubismSha256 $backup) -ine $record.OriginalSha256) { throw "shortcut takeover backup hash conflict: $backup" }
            [void]$plans.Add([pscustomobject]@{ Record = $record; Restore = $true })
        }
        elseif ($currentHash -eq $record.OriginalSha256) {
            if ((Test-Path -LiteralPath $backup -PathType Leaf) -and ((Get-CubismSha256 $backup) -ine $record.OriginalSha256)) { throw "shortcut takeover backup hash conflict: $backup" }
            [void]$plans.Add([pscustomobject]@{ Record = $record; Restore = $false })
        }
        else { throw "shortcut takeover conflict: $($record.ShortcutPath)" }
    }
    foreach ($plan in @($plans | Where-Object { $_.Restore })) {
        # R12: recompute the backup from the record identity and require a normal
        # file with the original hash immediately before copy/publish; the cached
        # preflight path is never copied.
        $backup = Get-CubismResolvedBackupPath -TurboismHome $TurboismHome -RelativePath $plan.Record.BackupPath
        if (-not (Test-CubismNormalFile $backup)) { throw "shortcut takeover backup is not a normal file: $backup" }
        if ((Get-CubismSha256 $backup) -ine $plan.Record.OriginalSha256) { throw "shortcut takeover backup hash conflict: $backup" }
        $directory = Split-Path -Parent $plan.Record.ShortcutPath
        if (-not (Test-CubismNormalDirectory $directory)) { throw "shortcut takeover parent is not a normal directory" }
        $temporary = Join-Path $directory (".turboism-restore-" + [guid]::NewGuid().ToString("N") + ".lnk")
        try {
            [System.IO.File]::Copy($backup, $temporary, $false)
            [void](Publish-CubismStagedShortcut -Temporary $temporary -Path $plan.Record.ShortcutPath)
            if ((Get-CubismSha256 $plan.Record.ShortcutPath) -ine $plan.Record.OriginalSha256) { throw "shortcut restoration hash mismatch" }
        }
        finally { if (Test-Path -LiteralPath $temporary -PathType Leaf) { Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue } }
    }
    return @($Records)
}

function Remove-CubismEmptyBackupDirectories {
    param([string]$TurboismHome)
    # Remove only the fixed, empty backup directory chain. Unknown files keep
    # either directory non-empty and are preserved; links/non-directories fail
    # the normal-directory check and are never removed.
    $installer = Join-Path $TurboismHome "installer"
    $backups = Join-Path $installer "shortcut-backups"
    foreach ($directory in @($backups, $installer)) {
        if (-not (Test-CubismNormalDirectory $directory)) { continue }
        $entries = @(Get-ChildItem -LiteralPath $directory -Force -ErrorAction Stop)
        if ($entries.Count -eq 0) {
            Remove-Item -LiteralPath $directory -Force -ErrorAction Stop
        }
    }
}

function Remove-CubismTakeoverBackups {
    param([string]$TurboismHome, [object[]]$Records = @())
    foreach ($record in @($Records)) {
        $backup = Get-CubismResolvedBackupPath -TurboismHome $TurboismHome -RelativePath $record.BackupPath
        if (Test-Path -LiteralPath $backup) {
            if (-not (Test-CubismNormalFile $backup)) { throw "shortcut backup is not a normal file" }
            if ((Get-CubismSha256 $backup) -ine $record.OriginalSha256) { throw "shortcut backup hash conflict: $backup" }
            Remove-Item -LiteralPath $backup -Force -ErrorAction Stop
        }
    }
    Remove-CubismEmptyBackupDirectories -TurboismHome $TurboismHome
}

function Disable-CubismShortcutIntegration {
    param(
        [string]$TurboismHome, [string]$StatePath, [object[]]$Candidates,
        [object]$ExistingState = $null, [string]$ShortcutDirectory = ""
    )
    if ($null -eq $ExistingState) { $ExistingState = Read-CubismInstallationState $StatePath }
    if ($ExistingState.Exists -and -not $ExistingState.Valid) { throw "managed Cubism state is invalid: $($ExistingState.Error)" }
    if ($ExistingState.ShortcutTakeovers.Count -gt 0) {
        [void](Restore-CubismTakeoverRecords -TurboismHome $TurboismHome -Records $ExistingState.ShortcutTakeovers)
        Remove-CubismTakeoverBackups -TurboismHome $TurboismHome -Records $ExistingState.ShortcutTakeovers
    }
    $failed = @(Remove-CubismManagedShortcuts -Paths $ExistingState.ManagedShortcuts -Directory $ShortcutDirectory -HashRecords $ExistingState.ManagedShortcutHashes)
    if ($failed.Count -gt 0) { throw "managed shortcut cleanup is incomplete: $($failed -join ', ')" }
    Write-CubismInstallationState -StatePath $StatePath -Candidates $Candidates -BatIntegrations $ExistingState.BatIntegrations -LaunchMode "independent"
}

function Invoke-CubismLaunchConfiguration {
    param(
        [string]$TurboismHome, [string]$StatePath, [object[]]$Candidates, [string]$LaunchMode = "independent",
        [object]$ExistingState = $null, [string]$ShortcutDirectory = ""
    )
    if (@("independent", "takeover") -notcontains $LaunchMode) { throw "invalid launch mode" }
    if ($null -eq $ExistingState) { $ExistingState = Read-CubismInstallationState $StatePath }
    if ($ExistingState.Exists -and -not $ExistingState.Valid) { throw "managed Cubism state is invalid: $($ExistingState.Error)" }
    $oldRecords = @()
    $oldShortcuts = @()
    $oldHashes = @()
    $oldBatIntegrations = @()
    if ($ExistingState.Valid) {
        $oldRecords = @($ExistingState.ShortcutTakeovers)
        $oldShortcuts = @($ExistingState.ManagedShortcuts)
        $oldHashes = @($ExistingState.ManagedShortcutHashes)
        $oldBatIntegrations = @($ExistingState.BatIntegrations)
    }
    $selected = @($Candidates | Where-Object { $_.Selected -and $_.Selectable })
    # Generated shortcuts are installer-owned outputs in a dedicated namespace.
    # Upgrades may change their launch definition or lack older ownership records;
    # do not compare old contents against the new generator to authorize refresh.
    # Admit only exact selected destinations, then persist hashes before cleanup.
    $refreshState = $false
    foreach ($candidate in $selected) {
        foreach ($variant in @("normal", "d3d")) {
            if ($variant -eq "d3d" -and [string]::IsNullOrWhiteSpace($candidate.D3DBat)) { continue }
            $path = Get-CubismShortcutPath $candidate $variant $ShortcutDirectory
            if (-not (Test-Path -LiteralPath $path)) { continue }
            if (-not (Test-CubismManagedShortcutPath $path -Directory $ShortcutDirectory) -or
                -not (Test-CubismNormalFile $path)) {
                throw "managed shortcut destination is not a regular generated file: $path"
            }
            if ($oldShortcuts -notcontains $path) { $oldShortcuts += $path }
            $oldHashes = @($oldHashes | Where-Object { $_.Path -ine $path })
            $oldHashes += [pscustomobject]@{ Path = $path; Sha256 = Get-CubismSha256 $path }
            $refreshState = $true
        }
    }
    if ($refreshState) {
        Write-CubismInstallationState -StatePath $StatePath -Candidates $Candidates -ManagedShortcuts $oldShortcuts -ManagedShortcutHashes $oldHashes -ShortcutTakeovers $oldRecords -BatIntegrations $oldBatIntegrations -LaunchMode $ExistingState.LaunchMode
    }
    $newShortcuts = New-Object System.Collections.Generic.List[string]
    $newHashes = [System.Collections.Generic.List[object]]::new()
    $created = New-Object System.Collections.Generic.List[string]
    try {
        if ($oldRecords.Count -gt 0) {
            [void](Restore-CubismTakeoverRecords -TurboismHome $TurboismHome -Records $oldRecords)
            Remove-CubismTakeoverBackups -TurboismHome $TurboismHome -Records $oldRecords
        }
        $failed = @(Remove-CubismManagedShortcuts -Paths $oldShortcuts -Directory $ShortcutDirectory -HashRecords $oldHashes)
        if ($failed.Count -gt 0) { throw "managed shortcut cleanup is incomplete: $($failed -join ', ')" }
        if ($LaunchMode -eq "independent") {
            foreach ($candidate in $selected) {
                foreach ($variant in @("normal", "d3d")) {
                    if ($variant -eq "d3d" -and [string]::IsNullOrWhiteSpace($candidate.D3DBat)) { continue }
                    $path = Get-CubismShortcutPath $candidate $variant $ShortcutDirectory
                    if ((Test-Path -LiteralPath $path) -and ($oldShortcuts -notcontains $path)) { throw "refusing to overwrite an unowned managed shortcut: $path" }
                    $createdPath = New-CubismManagedShortcut -TurboismHome $TurboismHome -Candidate $candidate -Variant $variant -ShortcutDirectory $ShortcutDirectory
                    [void]$newShortcuts.Add($createdPath); [void]$created.Add($createdPath)
                    [void]$newHashes.Add([pscustomobject]@{ Path = $createdPath; Sha256 = Get-CubismSha256 $createdPath })
                }
            }
            Write-CubismInstallationState -StatePath $StatePath -Candidates $Candidates -ManagedShortcuts @($newShortcuts) -ManagedShortcutHashes @($newHashes) -BatIntegrations $oldBatIntegrations -LaunchMode "independent"
            return [pscustomobject]@{ ManagedShortcuts = @($newShortcuts); ManagedShortcutHashes = @($newHashes); ShortcutTakeovers = @(); Eligible = @(); Unmatched = @(); Conflicted = @() }
        }

        $matches = @(Get-CubismTakeoverMatches -Candidates $Candidates)
        if ($matches.Count -gt 128) { throw "shortcut takeover record cap exceeded" }
        $records = [System.Collections.Generic.List[object]]::new()
        foreach ($match in $matches) {
            $original = $match.ShortcutPath
            if (-not (Test-CubismTakeoverShortcutPath $original)) { throw "shortcut takeover path is outside current-user roots" }
            $originalFile = Get-Item -LiteralPath $original -Force -ErrorAction Stop
            if ($originalFile.PSIsContainer -or
                ($originalFile.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0 -or
                [System.IO.Path]::GetExtension($originalFile.FullName) -ine ".lnk") {
                throw "shortcut takeover source is not a normal .lnk file"
            }
            $originalLength = [int64]$originalFile.Length
            $originalHash = Get-CubismSha256 $original
            $backupInfo = Get-CubismBackupPathForShortcut -TurboismHome $TurboismHome -ShortcutPath $original
            $backup = $backupInfo.Full
            $newBackup = $false
            $pendingPublished = $false
            try {
                $backupBytes = Get-CubismBackupBytes -TurboismHome $TurboismHome
                if ($backupBytes -gt 8MB) { throw "shortcut backup byte cap exceeded" }
                if (Test-Path -LiteralPath $backup) {
                    $backupFile = Get-Item -LiteralPath $backup -Force -ErrorAction Stop
                    if (-not (Test-CubismNormalFile $backup) -or
                        [int64]$backupFile.Length -ne $originalLength -or
                        (Get-CubismSha256 $backup) -ine $originalHash) { throw "shortcut backup conflict: $backup" }
                }
                else {
                    if ($backupBytes + $originalLength -gt 8MB) { throw "shortcut backup byte cap exceeded" }
                    $newBackup = $true
                    [System.IO.File]::Copy($original, $backup, $false)
                    $backupFile = Get-Item -LiteralPath $backup -Force -ErrorAction Stop
                    if (-not (Test-CubismNormalFile $backup) -or
                        [int64]$backupFile.Length -ne $originalLength -or
                        (Get-CubismSha256 $backup) -ine $originalHash) { throw "shortcut backup verification failed: $backup" }
                }
                if ((Get-CubismBackupBytes -TurboismHome $TurboismHome) -gt 8MB) { throw "shortcut backup byte cap exceeded" }
                $path = Get-CubismShortcutPath $match.Candidate $match.Variant
                $staged = New-CubismManagedShortcutStaged -TurboismHome $TurboismHome -Candidate $match.Candidate -Variant $match.Variant -Path $original
                $pending = [pscustomobject]@{ ShortcutPath = $original; BackupPath = $backupInfo.Relative; OriginalSha256 = $originalHash; ManagedSha256 = $staged.Hash; Root = $match.Candidate.CanonicalRoot; Variant = $match.Variant; Status = "pending" }
                [void]$records.Add($pending)
                Write-CubismInstallationState -StatePath $StatePath -Candidates $Candidates -ManagedShortcuts @($newShortcuts) -ManagedShortcutHashes @($newHashes) -ShortcutTakeovers @($records) -BatIntegrations $oldBatIntegrations -LaunchMode "takeover"
                $pendingPublished = $true
                try { [void](Publish-CubismStagedShortcut -Temporary $staged.Temporary -Path $original) }
                finally { if (Test-Path -LiteralPath $staged.Temporary -PathType Leaf) { Remove-Item -LiteralPath $staged.Temporary -Force -ErrorAction SilentlyContinue } }
                $pending.Status = "active"
                $pending.ManagedSha256 = Get-CubismSha256 $original
                Write-CubismInstallationState -StatePath $StatePath -Candidates $Candidates -ManagedShortcuts @($newShortcuts) -ManagedShortcutHashes @($newHashes) -ShortcutTakeovers @($records) -BatIntegrations $oldBatIntegrations -LaunchMode "takeover"
            }
            catch {
                # A newly-created backup is removable only before the pending
                # record has been published; afterwards the evidence must survive.
                if ($newBackup -and -not $pendingPublished -and (Test-Path -LiteralPath $backup -PathType Leaf)) { Remove-Item -LiteralPath $backup -Force -ErrorAction SilentlyContinue }
                throw
            }
        }
        $variants = [System.Collections.Generic.List[object]]::new()
        foreach ($candidate in $selected) {
            [void]$variants.Add([pscustomobject]@{ Candidate = $candidate; Variant = "normal" })
            if (-not [string]::IsNullOrWhiteSpace($candidate.D3DBat)) { [void]$variants.Add([pscustomobject]@{ Candidate = $candidate; Variant = "d3d" }) }
        }
        foreach ($variant in @($variants | Where-Object { $v = $_; @($matches | Where-Object { $_.Candidate.Key -eq $v.Candidate.Key -and $_.Variant -eq $v.Variant }).Count -eq 0 })) {
            $ownedPath = Get-CubismShortcutPath $variant.Candidate $variant.Variant $ShortcutDirectory
            if ((Test-Path -LiteralPath $ownedPath) -and ($oldShortcuts -notcontains $ownedPath)) { throw "refusing to overwrite an unowned managed shortcut: $ownedPath"
            }
            $path = New-CubismManagedShortcut -TurboismHome $TurboismHome -Candidate $variant.Candidate -Variant $variant.Variant -ShortcutDirectory $ShortcutDirectory
            [void]$newShortcuts.Add($path); [void]$created.Add($path)
            [void]$newHashes.Add([pscustomobject]@{ Path = $path; Sha256 = Get-CubismSha256 $path })
        }
        Write-CubismInstallationState -StatePath $StatePath -Candidates $Candidates -ManagedShortcuts @($newShortcuts) -ManagedShortcutHashes @($newHashes) -ShortcutTakeovers @($records) -BatIntegrations $oldBatIntegrations -LaunchMode "takeover"
        $preview = Get-CubismTakeoverPreview -Candidates $Candidates
        return [pscustomobject]@{ ManagedShortcuts = @($newShortcuts); ManagedShortcutHashes = @($newHashes); ShortcutTakeovers = @($records); Eligible = @($matches); Unmatched = @($preview.Unmatched); Conflicted = @() }
    }
    catch {
        if ($created.Count -gt 0) { [void](Remove-CubismManagedShortcuts -Paths @($created) -Directory $ShortcutDirectory -HashRecords @($newHashes)) }
        throw
    }
}

function Get-CubismBatIntegrationText {
    param([string]$OriginalText, [string]$TurboismHome, [ValidateSet("normal", "d3d")][string]$Variant = "normal")
    if ($TurboismHome -match '[\r\n"%]') { throw "Turboism home contains unsupported BAT characters" }
    $legacy = '(?ims)^rem\s+TURBOISM(?:\s+(?:MANAGED\s+)?BEGIN)?\s*$.*?^rem\s+TURBOISM(?:\s+(?:MANAGED\s+)?END)?\s*$\r?\n?'
    $clean = [regex]::Replace($OriginalText, $legacy, '')
    # Delegate on every launch so JVM selection, GC, memory and optimization
    # preferences reflect config.json rather than the installation-time snapshot.
    # The managed launcher strips this block from its ephemeral BAT, avoiding recursion.
    # The existence guards keep Cubism launchable after the user deletes or moves this
    # installation without uninstalling: the preserved body below then runs instead.
    $launcher = $TurboismHome + '\launch-cubism-turboism.ps1'
    $agent = $TurboismHome + '\turboism-agent.jar'
    $managed = @(
        'rem TURBOISM MANAGED BEGIN',
        ('set "TURBOISM_HOME=' + $TurboismHome + '"'),
        ('if not exist "' + $launcher + '" goto ' + $script:CubismBatSkipLabel),
        ('if not exist "' + $agent + '" goto ' + $script:CubismBatSkipLabel),
        ('powershell.exe -NoProfile -ExecutionPolicy Bypass -File "' + $launcher + '" -HomePath "' + $TurboismHome + '" -CubismRoot "%~dp0." -Variant ' + $Variant + ' %*'),
        'exit /b %errorlevel%',
        (':' + $script:CubismBatSkipLabel),
        'rem TURBOISM MANAGED END',
        ''
    ) -join "`r`n"
    return $managed + $clean.TrimStart("`r", "`n")
}

function Get-CubismLegacyManagedBatOriginalText {
    param([string]$Text, [string]$TurboismHome)
    $candidates = New-Object System.Collections.Generic.List[string]
    if (-not [string]::IsNullOrWhiteSpace($TurboismHome) -and $TurboismHome -notmatch '[\r\n"%]') { [void]$candidates.Add($TurboismHome) }
    # A moved installation keeps the generated block with its earlier home. The block
    # itself names that home, so the same strict generator check still applies and a
    # hand-written block is still rejected.
    $homeMatch = [regex]::Match($Text, '\Arem TURBOISM MANAGED BEGIN\r?\nset "TURBOISM_HOME=(?<home>[^"\r\n]+)"\r?\n')
    if ($homeMatch.Success) {
        $declared = $homeMatch.Groups['home'].Value
        if ($declared -notmatch '[\r\n"%]' -and -not $candidates.Contains($declared)) { [void]$candidates.Add($declared) }
    }
    foreach ($candidateHome in $candidates) {
        $agent = Join-Path $candidateHome 'turboism-agent.jar'
        $fixedOptions = (ConvertTo-JdkOptionToken "-Dturboism.home=$candidateHome") + ' ' + (ConvertTo-JdkOptionToken "-javaagent:$agent=home=$candidateHome;timeoutSeconds=120")
        # Match only options emitted by the old generator, in its original order.
        # Do not accept arbitrary commands merely because they sit inside markers.
        $optionsPattern = [regex]::Escape($fixedOptions + ' -Djava.locale.providers=CLDR,SPI') +
            '(?: -XX:\+UseZGC)?(?: -XX:\+DisableAttachMechanism)?' +
            '(?: -Xmx4g(?: -XX:SoftRefLRUPolicyMSPerMB=100)?)?' +
            '(?: -Dturboism\.optimization\.modelUpdateSkip=false)?' +
            '(?: -Dturboism\.optimization\.incrementalUpdate=true)?' +
            '(?: -Dturboism\.optimization\.uniformLocationCache=false)?' +
            '(?: -Dturboism\.optimization\.uploadElision=false)?' +
            '(?: -Dturboism\.optimization\.meshSetupElision=false)?' +
            '(?: -Dturboism\.optimization\.inputPathElision=false)?' +
            '(?: -Dturboism\.optimization\.mesaGlThread=false)?'
        $pattern = '\Arem TURBOISM MANAGED BEGIN\r?\n' +
            [regex]::Escape('set "TURBOISM_HOME=' + $candidateHome + '"') + '\r?\n' +
            'set "JAVA_TOOL_OPTIONS=' + $optionsPattern + ' %JAVA_TOOL_OPTIONS%"\r?\n' +
            'rem TURBOISM MANAGED END\r?\n(?<original>[\s\S]+)\z'
        $match = [regex]::Match($Text, $pattern)
        if (-not $match.Success) { continue }
        $original = $match.Groups['original'].Value
        if ($original -match '(?im)^rem\s+TURBOISM' -or $original -match '(?i)-javaagent:.*turboism-agent\.jar') { return $null }
        return $original
    }
    return $null
}

function Get-CubismManagedBatParts {
    param(
        [string]$Text,
        [string]$TurboismHome = "",
        [ValidateSet("normal", "d3d")][string]$Variant = "normal"
    )
    # The managed BAT is a generated prefix followed by the user's launch body.
    # Recognizing the prefix proves ownership, so integration and restore touch
    # only those bytes and third-party edits below them survive unchanged.
    $result = [pscustomobject]@{ Kind = "unmanaged"; Body = $Text }
    if ($null -eq $Text -or $Text.Length -eq 0) { $result.Kind = "empty"; return $result }
    $trustedHome = -not [string]::IsNullOrWhiteSpace($TurboismHome) -and $TurboismHome -notmatch '[\r\n"%]'
    if ($trustedHome) {
        $current = Get-CubismBatIntegrationText -OriginalText '' -TurboismHome $TurboismHome -Variant $Variant
        if ($Text.StartsWith($current, [System.StringComparison]::Ordinal)) {
            $result.Kind = "managed"; $result.Body = $Text.Substring($current.Length); return $result
        }
    }
    # Earlier releases emitted the same delegation without existence guards, and a
    # different home means this installation moved. Both stay owned because every
    # line between the markers is generated by Turboism.
    $delegation = '\Arem TURBOISM MANAGED BEGIN\r?\n' +
        'set "TURBOISM_HOME=[^"\r\n]+"\r?\n' +
        '(?:if not exist "[^"\r\n]*\\launch-cubism-turboism\.ps1" goto [A-Za-z0-9_]+\r?\n)?' +
        '(?:if not exist "[^"\r\n]*\\turboism-agent\.jar" goto [A-Za-z0-9_]+\r?\n)?' +
        'powershell\.exe -NoProfile -ExecutionPolicy Bypass -File "[^"\r\n]*\\launch-cubism-turboism\.ps1" -HomePath "[^"\r\n]*" -CubismRoot "%~dp0\." -Variant (?:normal|d3d) %\*\r?\n' +
        'exit /b %errorlevel%\r?\n' +
        '(?::[A-Za-z0-9_]+\r?\n)?' +
        'rem TURBOISM MANAGED END\r?\n'
    $match = [regex]::Match($Text, $delegation)
    if ($match.Success) { $result.Kind = "managed"; $result.Body = $Text.Substring($match.Length); return $result }
    if ($trustedHome) {
        $legacyBody = Get-CubismLegacyManagedBatOriginalText -Text $Text -TurboismHome $TurboismHome
        if ($null -ne $legacyBody) { $result.Kind = "managed"; $result.Body = $legacyBody; return $result }
    }
    # Oldest release form: a bare TURBOISM BEGIN/END marker pair, or the bare marker
    # pair that predates both generators. The enclosed lines are dead once stripped,
    # exactly as earlier releases migrated them.
    foreach ($oldMarkers in @(
        '(?ims)\Arem\s+TURBOISM\s+BEGIN\s*\r?\n.*?^rem\s+TURBOISM\s+END\s*\r?\n?',
        '(?ims)\Arem\s+TURBOISM\s*\r?\n.*?^rem\s+TURBOISM\s*\r?\n?'
    )) {
        $oldMatch = [regex]::Match($Text, $oldMarkers)
        if (-not $oldMatch.Success) { continue }
        $oldBody = $Text.Substring($oldMatch.Length)
        if ($oldBody -notmatch '(?im)^\s*rem\s+TURBOISM' -and $oldBody -notmatch '(?i)-javaagent:.*turboism-agent\.jar') {
            $result.Kind = "managed"; $result.Body = $oldBody; return $result
        }
    }
    if ($Text -match '(?im)^\s*rem\s+TURBOISM') {
        # Markers that match no generator. The enclosed region is ours by convention,
        # so drop every marker block and keep the rest; the caller archives the file
        # before it rewrites anything.
        $body = [regex]::Replace($Text, '(?ims)^rem\s+TURBOISM.*?^rem\s+TURBOISM[^\r\n]*\r?\n?', '')
        $body = [regex]::Replace($body, '(?im)^.*rem\s+TURBOISM.*(?:\r?\n|$)', '')
        $result.Kind = "tampered"; $result.Body = $body
        return $result
    }
    return $result
}

function Test-CubismBatOriginalText {
    param([string]$Text, [string]$Path)
    # An adopted baseline is restored verbatim, so it must never carry its own
    # Turboism injection.
    if ($Text -match '(?im)^\s*rem\s+TURBOISM' -or $Text -match '(?i)-javaagent:.*turboism-agent\.jar') {
        throw "Cubism BAT body contains an existing Turboism integration: $Path"
    }
}

function Write-CubismBatText {
    param([string]$Path, [string]$Text)
    $encoding = [System.Text.Encoding]::Default
    $temporary = $Path + ".$PID.$([guid]::NewGuid().ToString('N')).tmp"
    try {
        [System.IO.File]::WriteAllText($temporary, $Text, $encoding)
        if (Test-Path -LiteralPath $Path) { Invoke-CubismAtomicFileReplace -Source $temporary -Destination $Path }
        else { [System.IO.File]::Move($temporary, $Path) }
        if ([System.IO.File]::ReadAllText($Path, $encoding) -cne $Text) { throw "Cubism BAT write verification failed: $Path" }
    }
    finally { if (Test-Path -LiteralPath $temporary -PathType Leaf) { Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue } }
}

function Write-CubismBatOriginalBackup {
    param([string]$Path, [string]$Text, [switch]$Rotate)
    if ($Rotate -and (Test-CubismNormalFile $Path)) {
        # A third-party rewrite supersedes the baseline. Keep the previous bytes
        # beside the file instead of discarding the only recovery copy.
        $previous = Get-CubismSha256 $Path
        $archive = $Path + '.' + $previous.Substring(0, 8) + '.previous'
        $next = Get-CubismBytesSha256 ([System.Text.Encoding]::Default.GetBytes($Text))
        if ($previous -ine $next -and -not (Test-Path -LiteralPath $archive)) { [System.IO.File]::Copy($Path, $archive, $false) }
    }
    Write-CubismBatText -Path $Path -Text $Text
}

function Backup-CubismBatFile {
    param([string]$Path)
    # Never lose bytes we are about to rewrite: keep a hash-named copy beside the file.
    if (-not (Test-CubismNormalFile $Path)) { return }
    $archive = $Path + '.' + (Get-CubismSha256 $Path).Substring(0, 8) + '.previous'
    if (-not (Test-Path -LiteralPath $archive)) { [System.IO.File]::Copy($Path, $archive, $false) }
}

function Get-CubismBatIssueCode {
    param([string]$Message)
    if ($Message -match '^Cubism BAT is not a normal file') { return "NotRegularFile" }
    if ($Message -match 'unsupported BAT characters') { return "UnsupportedHome" }
    if ($Message -match 'contains an existing Turboism integration') { return "ForeignInjection" }
    if ($Message -match 'backup') { return "BackupUnavailable" }
    return "WriteFailed"
}

function Get-CubismBatIssueHint {
    param([string]$Code)
    # Guidance for the installer log so a single failed file never needs guesswork.
    switch ($Code) {
        "NotRegularFile" { return "CubismEditor5.bat is a link or not a regular file. Start Cubism from a Turboism shortcut, or let the Cubism installer restore the file, then rerun BAT integration. If the file still cannot be integrated, uninstall Turboism and install it again." }
        "UnsupportedHome" { return "The Turboism folder path contains characters a BAT file cannot carry. Move Turboism to a path without percent signs or double quotes, then rerun BAT integration. If the file still cannot be integrated, uninstall Turboism and install it again." }
        "ForeignInjection" { return "The Cubism launch body still references turboism-agent.jar. Remove that javaagent option from the BAT, then rerun BAT integration. If the file still cannot be integrated, uninstall Turboism and install it again." }
        "BackupUnavailable" { return "The retained original backup is unusable. Close Cubism, delete the .turboism-original.bak file next to the BAT, then rerun BAT integration. If the file still cannot be integrated, uninstall Turboism and install it again." }
        default { return "Close Cubism, check that the BAT file is writable and not locked by antivirus, then rerun BAT integration from Turboism_Configurator. If the file still cannot be integrated, uninstall Turboism and install it again." }
    }
}

function Test-CubismBatFileAlreadyCurrent {
    param(
        [string]$TurboismHome,
        [string]$Path,
        [string]$D3DPath,
        [object]$ExistingRecord = $null
    )
    try {
        if ([string]::IsNullOrWhiteSpace($Path)) { return $true }
        $bat = [System.IO.Path]::GetFullPath($Path)
        $backup = $bat + ".turboism-original.bak"
        if (-not (Test-CubismNormalFile $bat) -or -not (Test-CubismNormalFile $backup)) { return $false }
        $variant = if ($Path -ieq $D3DPath) { "d3d" } else { "normal" }
        $currentHash = Get-CubismSha256 $bat
        $backupHash = Get-CubismSha256 $backup
        if ($null -ne $ExistingRecord) {
            if ($backupHash -ine $ExistingRecord.OriginalSha256 -or $currentHash -ine $ExistingRecord.ManagedSha256) {
                return $false
            }
            $originalText = [System.IO.File]::ReadAllText($backup, [System.Text.Encoding]::Default)
        }
        else {
            $text = [System.IO.File]::ReadAllText($bat, [System.Text.Encoding]::Default)
            $parts = Get-CubismManagedBatParts -Text $text -TurboismHome $TurboismHome -Variant $variant
            if ($parts.Kind -ne "managed") { return $false }
            $originalText = $parts.Body
            Test-CubismBatOriginalText -Text $originalText -Path $bat
            $backupText = [System.IO.File]::ReadAllText($backup, [System.Text.Encoding]::Default)
            if ($backupText -cne $originalText) { return $false }
        }
        $managedText = Get-CubismBatIntegrationText -OriginalText $originalText -TurboismHome $TurboismHome -Variant $variant
        $expectedHash = Get-CubismBytesSha256 ([System.Text.Encoding]::Default.GetBytes($managedText))
        return ($expectedHash -ieq $currentHash)
    }
    catch {
        return $false
    }
}

function Invoke-CubismBatFileIntegration {
    param(
        [string]$TurboismHome,
        [string]$Path,
        [string]$D3DPath,
        [object]$ExistingRecord = $null,
        [System.Collections.Generic.List[string]]$AdoptedBackupPaths
    )
    $bat = [System.IO.Path]::GetFullPath($Path); $backup = $bat + ".turboism-original.bak"
    if (-not (Test-CubismNormalFile $bat)) { throw "Cubism BAT is not a normal file: $bat" }
    $variant = if ($Path -ieq $D3DPath) { "d3d" } else { "normal" }
    $record = $ExistingRecord
    $currentHash = Get-CubismSha256 $bat
    # A record whose backup vanished while the BAT is byte-identical to the recorded
    # original is stale (for example Cubism restored its own BAT). Nothing of ours
    # remains to protect, so integrate again from scratch.
    if ($null -ne $record -and -not (Test-Path -LiteralPath $backup) -and $currentHash -ieq $record.OriginalSha256) { $record = $null }
    if ($null -ne $record) {
        if (-not (Test-CubismNormalFile $backup) -or (Get-CubismSha256 $backup) -ine $record.OriginalSha256) {
            # The retained original vanished or changed while the managed block is
            # still intact. Rebuild the baseline instead of failing the upgrade.
            if ($currentHash -ine $record.ManagedSha256) { throw "Cubism BAT backup conflict: $backup" }
            $recovered = Get-CubismManagedBatParts -Text ([System.IO.File]::ReadAllText($bat, [System.Text.Encoding]::Default)) -TurboismHome $TurboismHome -Variant $variant
            if ($recovered.Kind -ne "managed") { throw "Cubism BAT backup conflict: $backup" }
            Test-CubismBatOriginalText -Text $recovered.Body -Path $bat
            Write-CubismBatOriginalBackup -Path $backup -Text $recovered.Body -Rotate
            $record = [pscustomobject]@{ Path = $bat; BackupPath = $backup; OriginalSha256 = (Get-CubismSha256 $backup); ManagedSha256 = $currentHash }
            Write-Warning "The retained Cubism BAT original was missing or changed; it was rebuilt from the managed block: $backup"
        }
        if ($currentHash -ieq $record.ManagedSha256) {
            $originalText = [System.IO.File]::ReadAllText($backup, [System.Text.Encoding]::Default)
        }
        else {
            $adopted = Get-CubismManagedBatParts -Text ([System.IO.File]::ReadAllText($bat, [System.Text.Encoding]::Default)) -TurboismHome $TurboismHome -Variant $variant
            if ($adopted.Kind -eq "empty") {
                # A crashed third-party rewrite truncated the file; recover the
                # retained original instead of integrating an empty launcher.
                $originalText = [System.IO.File]::ReadAllText($backup, [System.Text.Encoding]::Default)
                Write-CubismBatText -Path $bat -Text (Get-CubismBatIntegrationText -OriginalText $originalText -TurboismHome $TurboismHome -Variant $variant)
                $currentHash = Get-CubismSha256 $bat
                Write-Warning "The official BAT was truncated after integration; the retained original was restored: $bat"
            }
            elseif ($adopted.Kind -eq "tampered") {
                # The marker region was hand-edited. Archive the file, adopt what is
                # left outside the markers, and keep the launch available.
                Backup-CubismBatFile $bat
                Test-CubismBatOriginalText -Text $adopted.Body -Path $bat
                Write-CubismBatOriginalBackup -Path $backup -Text $adopted.Body -Rotate
                $originalText = $adopted.Body
                if ($null -ne $AdoptedBackupPaths) { $AdoptedBackupPaths.Add($bat) }
                Write-Warning "A hand-edited Turboism block was archived and replaced: $bat"
            }
            else {
                # Another tool rewrote the body below our block, for example by
                # swapping class-path JAR names, or replaced the file wholesale.
                Test-CubismBatOriginalText -Text $adopted.Body -Path $bat
                Write-CubismBatOriginalBackup -Path $backup -Text $adopted.Body -Rotate
                $originalText = $adopted.Body
                if ($null -ne $AdoptedBackupPaths) { $AdoptedBackupPaths.Add($bat) }
                Write-Warning "Third-party edits were adopted into the preserved Cubism BAT body: $bat"
            }
            $record = $null
        }
    }
    else {
        $text = [System.IO.File]::ReadAllText($bat, [System.Text.Encoding]::Default)
        $parts = Get-CubismManagedBatParts -Text $text -TurboismHome $TurboismHome -Variant $variant
        if ((Test-Path -LiteralPath $backup) -and -not (Test-CubismNormalFile $backup)) { throw "Cubism BAT backup is not a normal file: $backup" }
        if ($parts.Kind -eq "tampered") { Backup-CubismBatFile $bat }
        if ($parts.Kind -eq "managed" -or $parts.Kind -eq "tampered") {
            # Our block, or its hand-edited remainder, survived without state: a
            # reinstall, a deleted state file, or an upgrade from a release that
            # tracked no BAT record.
            $originalText = $parts.Body
            Test-CubismBatOriginalText -Text $originalText -Path $bat
            if (Test-Path -LiteralPath $backup) {
                $backupText = [System.IO.File]::ReadAllText($backup, [System.Text.Encoding]::Default)
                $backupUsable = $true
                try { [void](Test-CubismBatOriginalText -Text $backupText -Path $backup) }
                catch { $backupUsable = $false }
                if (-not $backupUsable -or $backupText -cne $originalText) {
                    # The body changed after the earlier integration wrote this backup,
                    # or the backup itself is unusable. Adopt the body and rotate the
                    # stale baseline instead of skipping the installation.
                    Write-CubismBatOriginalBackup -Path $backup -Text $originalText -Rotate
                    if ($null -ne $AdoptedBackupPaths) { $AdoptedBackupPaths.Add($bat) }
                    Write-Warning "Third-party edits were adopted into the preserved Cubism BAT body: $bat"
                }
            }
            else { Write-CubismBatOriginalBackup -Path $backup -Text $originalText }
        }
        else {
            # No Turboism block remains: Cubism, the user, or another tool replaced
            # the file, so its current bytes become the baseline.
            $originalText = $text
            if (Test-Path -LiteralPath $backup) {
                $backupText = [System.IO.File]::ReadAllText($backup, [System.Text.Encoding]::Default)
                $backupUsable = $true
                try { [void](Test-CubismBatOriginalText -Text $backupText -Path $backup) }
                catch { $backupUsable = $false }
                if (-not $backupUsable -or $backupText -cne $originalText) {
                    # An unattributable backup is archived, never overwritten, and the
                    # integration still applies to the current file.
                    Write-CubismBatOriginalBackup -Path $backup -Text $originalText -Rotate
                    if ($null -ne $AdoptedBackupPaths) { $AdoptedBackupPaths.Add($bat) }
                    Write-Warning "An unattributable Cubism BAT backup was archived and the current file became the baseline: $bat"
                }
            }
            else {
                [System.IO.File]::Copy($bat, $backup, $false)
                if (-not (Test-CubismNormalFile $backup) -or (Get-CubismSha256 $backup) -ine $currentHash) {
                    throw "Cubism BAT backup verification failed: $backup"
                }
            }
        }
    }
    $originalHash = Get-CubismSha256 $backup
    $managedText = Get-CubismBatIntegrationText -OriginalText $originalText -TurboismHome $TurboismHome -Variant $variant
    $expectedHash = Get-CubismBytesSha256 ([System.Text.Encoding]::Default.GetBytes($managedText))
    # Skip temporary file creation and replacement when the BAT already matches the exact managed bytes.
    if ($expectedHash -ieq $currentHash -or ($null -ne $record -and $expectedHash -ieq $record.ManagedSha256)) {
        return [pscustomobject]@{ Path = $bat; BackupPath = $backup; OriginalSha256 = $originalHash; ManagedSha256 = $currentHash }
    }
    $temporary = $bat + ".$PID.$([guid]::NewGuid().ToString('N')).tmp"
    try {
        [System.IO.File]::WriteAllText($temporary, $managedText, [System.Text.Encoding]::Default)
        Invoke-CubismAtomicFileReplace -Source $temporary -Destination $bat
    }
    finally { if (Test-Path -LiteralPath $temporary -PathType Leaf) { Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue } }
    return [pscustomobject]@{ Path = $bat; BackupPath = $backup; OriginalSha256 = $originalHash; ManagedSha256 = (Get-CubismSha256 $bat) }
}

function Invoke-CubismBatIntegration {
    param(
        [string]$TurboismHome,
        [object[]]$Candidates,
        [object[]]$ExistingRecords = @(),
        [System.Collections.Generic.List[string]]$AdoptedBackupPaths,
        [System.Collections.Generic.List[object]]$Issues
    )
    $existing = @{}
    foreach ($record in @($ExistingRecords)) { $existing[[System.IO.Path]::GetFullPath($record.Path).ToUpperInvariant()] = $record }
    $records = [System.Collections.Generic.List[object]]::new()
    foreach ($candidate in @($Candidates | Where-Object { $_.Selected -and $_.Selectable })) {
        foreach ($path in @($candidate.OfficialBat, $candidate.D3DBat)) {
            if ([string]::IsNullOrWhiteSpace($path)) { continue }
            $existingRecord = $null
            try {
                $key = [System.IO.Path]::GetFullPath($path).ToUpperInvariant()
                if ($existing.ContainsKey($key)) { $existingRecord = $existing[$key] }
                $result = Invoke-CubismBatFileIntegration -TurboismHome $TurboismHome -Path $path -D3DPath $candidate.D3DBat -ExistingRecord $existingRecord -AdoptedBackupPaths $AdoptedBackupPaths
                if ($null -ne $result) { [void]$records.Add($result) }
            }
            catch {
                # One unusable BAT must never stop the installation. Collect the reason
                # so the installer can print concrete repair steps for that file.
                $issuePath = [string]$path
                try { $issuePath = [System.IO.Path]::GetFullPath($path) } catch { }
                $code = Get-CubismBatIssueCode -Message $_.Exception.Message
                if ($null -ne $Issues) {
                    [void]$Issues.Add([pscustomobject]@{ Path = $issuePath; Code = $code; Message = $_.Exception.Message })
                }
                Write-Warning ("Cubism BAT needs attention: {0} ({1})" -f $issuePath, $_.Exception.Message)
            }
        }
    }
    return @($records)
}

function Restore-CubismBatIntegrations {
    param([object[]]$Records = @(), [string]$TurboismHome = "")
    # A third-party tool may rewrite the body after integration, and an uninstall
    # must never be blocked by that. Remove only the generated block, keep every
    # user byte, and preserve both files when ownership cannot be proven.
    foreach ($record in @($Records)) {
        if (-not (Test-CubismNormalFile $record.Path)) {
            if (Test-Path -LiteralPath $record.BackupPath) { Write-Warning "Cubism BAT is missing; the retained original backup was kept: $($record.BackupPath)" }
            continue
        }
        $currentHash = Get-CubismSha256 $record.Path
        $backupValid = (Test-CubismNormalFile $record.BackupPath) -and ((Get-CubismSha256 $record.BackupPath) -ieq $record.OriginalSha256)
        if ($currentHash -ieq $record.ManagedSha256) {
            if (-not $backupValid) {
                Write-Warning "Cubism BAT backup is missing or changed; the managed BAT was preserved: $($record.Path)"
                continue
            }
            $temporary = $record.Path + ".$PID.$([guid]::NewGuid().ToString('N')).restore"
            try { [System.IO.File]::Copy($record.BackupPath, $temporary, $false); Invoke-CubismAtomicFileReplace -Source $temporary -Destination $record.Path }
            finally { if (Test-Path -LiteralPath $temporary -PathType Leaf) { Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue } }
            Remove-Item -LiteralPath $record.BackupPath -Force -ErrorAction Stop
            continue
        }
        $variant = if ([System.IO.Path]::GetFileName($record.Path) -match '(?i)D3D') { "d3d" } else { "normal" }
        $text = [System.IO.File]::ReadAllText($record.Path, [System.Text.Encoding]::Default)
        $parts = Get-CubismManagedBatParts -Text $text -TurboismHome $TurboismHome -Variant $variant
        if ($parts.Kind -eq "managed" -or $parts.Kind -eq "tampered") {
            if ($parts.Kind -eq "tampered") { Backup-CubismBatFile $record.Path }
            $temporary = $record.Path + ".$PID.$([guid]::NewGuid().ToString('N')).restore"
            try { [System.IO.File]::WriteAllText($temporary, $parts.Body, [System.Text.Encoding]::Default); Invoke-CubismAtomicFileReplace -Source $temporary -Destination $record.Path }
            finally { if (Test-Path -LiteralPath $temporary -PathType Leaf) { Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue } }
            if ($backupValid) { Remove-Item -LiteralPath $record.BackupPath -Force -ErrorAction SilentlyContinue }
            Write-Warning "Cubism BAT was edited after integration; only the Turboism block was removed: $($record.Path)"
            continue
        }
        # No Turboism block remains: Cubism, the user, or another tool replaced it.
        if (-not $backupValid) { continue }
        if ([string]::IsNullOrWhiteSpace($text)) {
            $temporary = $record.Path + ".$PID.$([guid]::NewGuid().ToString('N')).restore"
            try { [System.IO.File]::Copy($record.BackupPath, $temporary, $false); Invoke-CubismAtomicFileReplace -Source $temporary -Destination $record.Path }
            finally { if (Test-Path -LiteralPath $temporary -PathType Leaf) { Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue } }
            Remove-Item -LiteralPath $record.BackupPath -Force -ErrorAction SilentlyContinue
            Write-Warning "The official BAT was truncated outside Turboism; the retained original was restored: $($record.Path)"
            continue
        }
        $backupText = [System.IO.File]::ReadAllText($record.BackupPath, [System.Text.Encoding]::Default)
        if ($backupText -ceq $text) { Remove-Item -LiteralPath $record.BackupPath -Force -ErrorAction SilentlyContinue; continue }
        # The BAT was replaced by another launcher. Keep the retained original beside
        # it so the canonical backup name never blocks a later integration.
        $archive = $record.BackupPath + '.' + $record.OriginalSha256.Substring(0, 8) + '.previous'
        if (-not (Test-Path -LiteralPath $archive)) { [System.IO.File]::Move($record.BackupPath, $archive) }
        else { Remove-Item -LiteralPath $record.BackupPath -Force -ErrorAction SilentlyContinue }
        Write-Warning "Cubism BAT no longer carries a Turboism block; the retained original was kept at $archive"
    }
}

function Remove-CubismUnrecordedBatIntegrations {
    param(
        [string]$TurboismHome,
        [object[]]$Candidates = @(),
        [string[]]$RecordedPaths = @()
    )
    # Releases before BAT ownership tracking left a generated block behind. Strip it
    # only when ownership is provable, so a later uninstall never leaves a launcher
    # reference that points at a removed Turboism directory.
    $recorded = New-Object System.Collections.Generic.HashSet[string] ([System.StringComparer]::OrdinalIgnoreCase)
    foreach ($path in @($RecordedPaths)) {
        if (-not [string]::IsNullOrWhiteSpace($path)) { [void]$recorded.Add([System.IO.Path]::GetFullPath($path)) }
    }
    foreach ($candidate in @($Candidates)) {
        foreach ($path in @($candidate.OfficialBat, $candidate.D3DBat)) {
            if ([string]::IsNullOrWhiteSpace($path)) { continue }
            $bat = [System.IO.Path]::GetFullPath($path)
            if ($recorded.Contains($bat) -or -not (Test-CubismNormalFile $bat)) { continue }
            $variant = if ($path -ieq $candidate.D3DBat) { "d3d" } else { "normal" }
            $parts = Get-CubismManagedBatParts -Text ([System.IO.File]::ReadAllText($bat, [System.Text.Encoding]::Default)) -TurboismHome $TurboismHome -Variant $variant
            if ($parts.Kind -eq "tampered") { Backup-CubismBatFile $bat }
            elseif ($parts.Kind -ne "managed") { continue }
            $backup = $bat + ".turboism-original.bak"
            if ((Test-CubismNormalFile $backup) -and ([System.IO.File]::ReadAllText($backup, [System.Text.Encoding]::Default) -ceq $parts.Body)) {
                $temporary = $bat + ".$PID.$([guid]::NewGuid().ToString('N')).restore"
                try { [System.IO.File]::Copy($backup, $temporary, $false); Invoke-CubismAtomicFileReplace -Source $temporary -Destination $bat }
                finally { if (Test-Path -LiteralPath $temporary -PathType Leaf) { Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue } }
                Remove-Item -LiteralPath $backup -Force -ErrorAction SilentlyContinue
            }
            else { Write-CubismBatText -Path $bat -Text $parts.Body }
            Write-Warning "An unrecorded Cubism BAT integration was removed: $bat"
        }
    }
}

function Read-CubismInstallationStateSalvage {
    param([string]$StatePath)
    # Lenient recovery for cleanup: a damaged state file must never block an
    # uninstall. Only paths that naming rules or recorded roots still prove are
    # returned, and the call never throws.
    $result = [pscustomobject]@{ Roots = @(); ManagedShortcuts = @(); Error = "" }
    try {
        $doc = Read-CubismStateBytes $StatePath | ConvertFrom-Json -ErrorAction Stop
        if ($null -ne $doc) {
            foreach ($entry in @($doc.installations)) {
                if ($null -eq $entry -or $entry.root -isnot [string]) { continue }
                $canonical = ConvertTo-CubismCanonicalRoot $entry.root
                if ($null -ne $canonical -and $result.Roots -notcontains $canonical) { $result.Roots += $canonical }
            }
            foreach ($shortcut in @($doc.managedShortcuts)) {
                if ($shortcut -isnot [string] -or -not (Test-CubismManagedShortcutPath $shortcut)) { continue }
                if ($result.ManagedShortcuts -notcontains $shortcut) { $result.ManagedShortcuts += $shortcut }
            }
        }
    }
    catch { $result.Error = $_.Exception.Message }
    return $result
}

function Get-CubismBatIntegrationCandidates {
    param([string[]]$Roots = @())
    return @($Roots | Where-Object { -not [string]::IsNullOrWhiteSpace($_) } | ForEach-Object {
        [pscustomobject]@{ OfficialBat = (Join-Path $_ 'CubismEditor5.bat'); D3DBat = (Get-CubismD3DBat $_) }
    })
}

function Test-CubismBatIntegrationPending {
    param([string]$TurboismHome, [object[]]$Candidates = @())
    # A recognized block still needs one write, which needs elevation when the Cubism
    # directory is protected.
    foreach ($candidate in @($Candidates)) {
        foreach ($path in @($candidate.OfficialBat, $candidate.D3DBat)) {
            if ([string]::IsNullOrWhiteSpace($path) -or -not (Test-CubismNormalFile $path)) { continue }
            $variant = if ($path -ieq $candidate.D3DBat) { "d3d" } else { "normal" }
            $parts = Get-CubismManagedBatParts -Text ([System.IO.File]::ReadAllText($path, [System.Text.Encoding]::Default)) -TurboismHome $TurboismHome -Variant $variant
            if ($parts.Kind -eq "managed" -or $parts.Kind -eq "tampered") { return $true }
        }
    }
    return $false
}

function Invoke-CubismManagedCleanup {
    param([string]$TurboismHome, [string]$StatePath, [string]$ShortcutDirectory = "")
    # Uninstall must always be able to finish. Restorable ownership is restored,
    # provable leftovers are removed, and anything else is reported and left alone.
    $state = Read-CubismInstallationState -StatePath $StatePath
    if ($state.Valid) {
        $batRecords = @($state.BatIntegrations)
        $takeovers = @($state.ShortcutTakeovers)
        $hashes = @($state.ManagedShortcutHashes)
        $shortcuts = @($state.ManagedShortcuts)
        $roots = @($state.Installations | Where-Object { $_.Selected } | ForEach-Object { $_.Root })
    }
    else {
        $salvaged = Read-CubismInstallationStateSalvage -StatePath $StatePath
        $batRecords = @(); $takeovers = @(); $hashes = @()
        $shortcuts = @($salvaged.ManagedShortcuts)
        $roots = @($salvaged.Roots)
        Write-Warning ("Managed installation state is damaged and was salvaged for cleanup: {0}" -f $state.Error)
    }
    if ($batRecords.Count -gt 0) { Restore-CubismBatIntegrations -Records $batRecords -TurboismHome $TurboismHome }
    $candidates = @(Get-CubismBatIntegrationCandidates -Roots $roots)
    Remove-CubismUnrecordedBatIntegrations -TurboismHome $TurboismHome -Candidates $candidates -RecordedPaths @($batRecords | ForEach-Object { $_.Path })
    if ($takeovers.Count -gt 0) {
        try { [void](Restore-CubismTakeoverRecords -TurboismHome $TurboismHome -Records $takeovers) }
        catch { Write-Warning ("A taken-over shortcut could not be restored and was left in place: {0}" -f $_.Exception.Message) }
    }
    foreach ($path in @(Remove-CubismManagedShortcuts -Paths $shortcuts -Directory $ShortcutDirectory -HashRecords $hashes)) {
        Write-Warning "A Turboism shortcut could not be removed; delete it manually: $path"
    }
    if ($takeovers.Count -gt 0) {
        try { Remove-CubismTakeoverBackups -TurboismHome $TurboismHome -Records $takeovers }
        catch { Write-Warning ("Turboism shortcut backups could not be removed: {0}" -f $_.Exception.Message) }
    }
    if (Test-Path -LiteralPath $StatePath) { Remove-Item -LiteralPath $StatePath -Force -ErrorAction Stop }
}

function Read-TurboismRetiredPluginId {
    param([string]$JarPath)
    if (-not (Test-CubismNormalFile $JarPath)) { return $null }
    $zip = $null
    $entryStream = $null
    $memory = $null
    try {
        Add-Type -AssemblyName System.IO.Compression -ErrorAction Stop
        Add-Type -AssemblyName System.IO.Compression.FileSystem -ErrorAction Stop
        $zip = [System.IO.Compression.ZipFile]::OpenRead($JarPath)
        $entry = $zip.GetEntry("META-INF/turboism/plugin.json")
        if ($null -eq $entry -or $entry.Length -lt 0 -or $entry.Length -gt 65536) { return $null }
        $entryStream = $entry.Open()
        $memory = New-Object System.IO.MemoryStream
        $buffer = New-Object byte[] 4096
        $total = 0
        while (($read = $entryStream.Read($buffer, 0, $buffer.Length)) -gt 0) {
            $total += $read
            if ($total -gt 65536) { return $null }
            $memory.Write($buffer, 0, $read)
        }
        $utf8 = New-Object System.Text.UTF8Encoding($false, $true)
        $document = $utf8.GetString($memory.ToArray()) | ConvertFrom-Json -ErrorAction Stop
        if ($null -eq $document -or $document.id -isnot [string] -or
            [string]::IsNullOrWhiteSpace([string]$document.id)) { return $null }
        return [string]$document.id
    }
    catch { return $null }
    finally {
        if ($null -ne $memory) { $memory.Dispose() }
        if ($null -ne $entryStream) { $entryStream.Dispose() }
        if ($null -ne $zip) { $zip.Dispose() }
    }
}

function Read-TurboismRetiredPluginManifest {
    param([string]$Path)
    $ids = New-Object 'System.Collections.Generic.List[string]'
    $seen = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)
    foreach ($line in [System.IO.File]::ReadAllLines($Path)) {
        if ($line -notmatch '^dev\.turboism\.plugin\.[a-z0-9-]+$') {
            throw "retired plugin manifest contains an invalid entry."
        }
        if (-not $seen.Add($line)) {
            throw "retired plugin manifest contains a duplicate entry."
        }
        $ids.Add($line)
    }
    if ($ids.Count -eq 0) { throw "retired plugin manifest is empty." }
    $sorted = @($ids.ToArray() | Sort-Object -CaseSensitive)
    for ($i = 0; $i -lt $ids.Count; $i++) {
        if ($ids[$i] -cne $sorted[$i]) {
            throw "retired plugin manifest is not ASCII-sorted."
        }
    }
    return $ids.ToArray()
}

function Get-TurboismRetiredPluginIds {
    # Single authority: packaging/retired-plugins.txt, shipped beside the
    # installer scripts (install root, temp staging dirs). In-repo runs fall
    # back to the packaging/ parent directory. A missing or malformed manifest
    # fails closed: retirement and config pruning cannot guess the id list.
    foreach ($candidate in @(
        (Join-Path $script:CubismScriptRoot "retired-plugins.txt"),
        (Join-Path (Split-Path -Parent $script:CubismScriptRoot) "retired-plugins.txt"))) {
        if (Test-Path -LiteralPath $candidate -PathType Leaf) {
            return @(Read-TurboismRetiredPluginManifest -Path $candidate)
        }
    }
    throw "retired-plugins.txt is missing next to $script:CubismScriptRoot"
}

function Remove-TurboismRetiredPlugins {
    param([string]$TurboismHome)
    $plugins = Join-Path $TurboismHome "plugins"
    if (-not (Test-Path -LiteralPath $plugins)) { return }
    if (-not (Test-CubismNormalDirectory $plugins)) {
        Write-Host "Turboism: preserved plugin directory $plugins (not a normal directory)"
        return
    }
    $entries = @(Get-ChildItem -LiteralPath $plugins -File -Force -ErrorAction Stop)
    if ($entries.Count -gt 4096) { throw "plugin directory entry cap exceeded" }
    # dev.turboism.plugin.backup is superseded by dev.turboism.plugin.webdav
    # (webdav-backup rename): the stale backup.jar must not survive an upgrade.
    $retired = @(Get-TurboismRetiredPluginIds)
    foreach ($entry in $entries) {
        if ($entry.Extension -ine ".jar") { continue }
        $id = Read-TurboismRetiredPluginId -JarPath $entry.FullName
        if ($null -eq $id -or @($retired | Where-Object { $_ -ceq $id }).Count -eq 0) {
            continue
        }
        Remove-Item -LiteralPath $entry.FullName -Force -ErrorAction Stop
        Write-Host "Turboism: removed retired plugin $($entry.FullName) (id=$id)"
    }
}

function Get-JdkOptionTokens {
    param([string]$Text)
    if ([string]::IsNullOrWhiteSpace($Text)) { return @() }
    if ($Text.Length -gt $script:CubismMaxJdkOptionText) { throw "JVM option text exceeds bound" }
    $tokens = New-Object System.Collections.Generic.List[string]
    $builder = New-Object System.Text.StringBuilder
    $quoted = $false
    for ($i = 0; $i -lt $Text.Length; $i++) {
        $c = $Text[$i]
        if ($c -eq '"') {
            $quoted = -not $quoted
            [void]$builder.Append($c)
        }
        elseif ([char]::IsWhiteSpace($c) -and -not $quoted) {
            if ($builder.Length -gt 0) {
                if ($builder.Length -gt $script:CubismMaxJdkOptionLength) { throw "JVM option exceeds bound" }
                [void]$tokens.Add($builder.ToString())
                [void]$builder.Clear()
            }
        }
        else { [void]$builder.Append($c) }
    }
    if ($quoted) { throw "unsupported unmatched quote in JVM options" }
    if ($builder.Length -gt 0) {
        if ($builder.Length -gt $script:CubismMaxJdkOptionLength) { throw "JVM option exceeds bound" }
        [void]$tokens.Add($builder.ToString())
    }
    if ($tokens.Count -gt $script:CubismMaxJdkOptionTokens) { throw "too many JVM options" }
    return @($tokens)
}

function Remove-TurboismJdkOptions {
    param([string]$Text)
    $kept = New-Object System.Collections.Generic.List[string]
    foreach ($token in @(Get-JdkOptionTokens $Text)) {
        $value = $token.Trim()
        if ($value.StartsWith('"') -and $value.EndsWith('"') -and $value.Length -ge 2) { $value = $value.Substring(1, $value.Length - 2) }
        $probe = $value.Replace('"', '')
        if ($probe -match '(?i)^-Dturboism\.home=' -or
            $probe -match '(?i)^-Dturboism\.optimization\.(?:modelUpdateSkip|incrementalUpdate|incrementalUpdateAffecters|uniformLocationCache|uploadElision|meshSetupElision|inputPathElision|mesaGlThread|asyncReadback|meshInterpolation|shaderUniform|matrixScratch|imageArchiveReuse|floatArrayParseCache|textureUploadPreparation|warpPositionProjection|reinitPairElision|clipMaskDeduplication|clipMaskScissorClear|extendedInterpolationIncrementalSetup|modelInstanceCoalesce|inspectorPropertyBypass|extendedInterpolationSiblingElision|warpGridInterpolation|warpNormalPointElision|cameraMatrixCache|renderPassTraversal|meshHitTest|sceneHandlerCache|cursorValidationElision|parameterRowRepaint|warpDeformEditAcceleration)=' -or
            $probe -match '(?i)^-Dturboism\.graal\.(?:enabled|java|classpath|mainClass|startupTimeoutMillis)=' -or
            $probe -match '(?i)^-javaagent:.*turboism-agent\.jar(?:[=].*)?$' -or
            $probe -match '(?i)^--add-exports=java\.base[./]jdk\.internal\.org\.objectweb\.asm(?:[.]commons)?=ALL-UNNAMED$') { continue }
        [void]$kept.Add($token)
    }
    return ($kept -join " ").Trim()
}

# Managed-option polarity, declared for the packaging cross-check in
# bootstrap/src/test/java/dev/turboism/bootstrap/PackagingOptimizationDeclarationTest.java.
# Every launcher.<name> optimization field the agent persists appears in exactly
# one of the four machine-readable lines below, and the cross-check also verifies
# each name against the emission code that follows these lines.
# optimization-emit-false: modelUpdateSkip, uploadElision, meshSetupElision, mesaGlThread, reinitPairElision, clipMaskDeduplication, clipMaskScissorClear, extendedInterpolationIncrementalSetup
# optimization-emit-true: incrementalUpdate, incrementalUpdateAffecters
# optimization-explicit-false: uniformLocationCache, inputPathElision, inspectorPropertyBypass
# optimization-not-emitted: asyncReadback, meshInterpolation, shaderUniform, matrixScratch, imageArchiveReuse, floatArrayParseCache, textureUploadPreparation, warpPositionProjection, modelInstanceCoalesce, extendedInterpolationSiblingElision, warpGridInterpolation, warpNormalPointElision, cameraMatrixCache, renderPassTraversal, meshHitTest, sceneHandlerCache, cursorValidationElision, parameterRowRepaint, warpDeformEditAcceleration

$script:CubismZgcUncommitDelaySeconds = 15
$script:CubismZgcCollectionIntervalSeconds = 30
$script:CubismZgcSoftMaxHeapPercent = 20
$script:CubismZgcSoftMaxHeapMinMiB = 512
$script:CubismZgcSoftMaxHeapMaxMiB = 4096
$script:CubismZgcSoftMaxHeapStepMiB = 256
$script:CubismBytesPerMiB = 1048576.0
$script:CubismCachedTotalPhysicalMemoryBytes = $null

function Get-CubismTotalPhysicalMemoryBytes {
    # Cache physical RAM once per launcher process to avoid repeated CIM queries.
    if ($null -ne $script:CubismCachedTotalPhysicalMemoryBytes) {
        return [int64]$script:CubismCachedTotalPhysicalMemoryBytes
    }
    $bytes = [int64]0
    try {
        if ($null -ne ([System.GC].GetMethod('GetGCMemoryInfo'))) {
            $bytes = [int64]([System.GC]::GetGCMemoryInfo().TotalAvailableMemoryBytes)
        }
    }
    catch { $bytes = [int64]0 }
    if ($bytes -le 0) {
        try {
            $cs = Get-CimInstance -ClassName Win32_ComputerSystem -Property TotalPhysicalMemory -ErrorAction Stop
            if ($null -ne $cs -and $null -ne $cs.TotalPhysicalMemory) {
                $bytes = [int64]$cs.TotalPhysicalMemory
            }
        }
        catch { $bytes = [int64]0 }
    }
    $script:CubismCachedTotalPhysicalMemoryBytes = $bytes
    return $bytes
}

function Get-CubismZgcSoftMaxHeapOption {
    param([int64]$TotalMemoryBytes = -1)
    # Keep SoftMaxHeapSize below HotSpot's 25% default MaxHeapSize so JVM startup
    # never fails even without -XX:MaxRAMPercentage=100, while keeping MaxHeapSize uncapped.
    $bytes = if ($TotalMemoryBytes -ge 0) { $TotalMemoryBytes } else { Get-CubismTotalPhysicalMemoryBytes }
    if ($bytes -le 0) { return $null }
    $rawMiB = [math]::Floor(($bytes / $script:CubismBytesPerMiB) * ($script:CubismZgcSoftMaxHeapPercent / 100.0))
    $steppedMiB = [int]([math]::Floor($rawMiB / $script:CubismZgcSoftMaxHeapStepMiB) * $script:CubismZgcSoftMaxHeapStepMiB)
    if ($steppedMiB -lt $script:CubismZgcSoftMaxHeapMinMiB) { return $null }
    $clampedMiB = [math]::Min($steppedMiB, $script:CubismZgcSoftMaxHeapMaxMiB)
    return ("-XX:SoftMaxHeapSize=" + $clampedMiB + "m")
}

function Test-CubismEnvExplicitHeapLimit {
    foreach ($name in @("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS")) {
        $inherited = [Environment]::GetEnvironmentVariable($name, "Process")
        if (-not [string]::IsNullOrWhiteSpace($inherited) -and
            ($inherited -match '(?i)(^|\s)-Xmx' -or
             $inherited -match '(?i)-XX:MaxHeapSize=' -or
             $inherited -match '(?i)-XX:SoftMaxHeapSize=')) {
            return $true
        }
    }
    return $false
}

function Get-CubismManagedJdkOptionTokens {
    param([string]$TurboismHome = "")
    # CLDR replaces the locale data removed with the legacy COMPAT provider.
    # Keep SPI available for Cubism or plugin service-provider extensions.
    $tokens = @("-Djava.locale.providers=CLDR,SPI")
    $gcMode = Read-CubismGcPreference -TurboismHome $TurboismHome
    $memoryProfile = Read-CubismMemoryProfile -TurboismHome $TurboismHome
    switch ($gcMode) {
        "zgc" {
            $tokens += "-XX:+UseZGC"
            # Return freed pages promptly after allocation bursts (such as physics baking)
            # and run periodic concurrent collections when idle so closed documents release RAM.
            $tokens += ("-XX:ZUncommitDelay=" + $script:CubismZgcUncommitDelaySeconds)
            $tokens += ("-XX:ZCollectionInterval=" + $script:CubismZgcCollectionIntervalSeconds)
            if ($memoryProfile -eq "system" -and -not (Test-CubismEnvExplicitHeapLimit)) {
                $softMaxOption = Get-CubismZgcSoftMaxHeapOption
                if (-not [string]::IsNullOrWhiteSpace($softMaxOption)) {
                    $tokens += $softMaxOption
                }
            }
        }
        "shenandoah" {
            $tokens += "-XX:+UseShenandoahGC"
            if ($memoryProfile -eq "system" -and -not (Test-CubismEnvExplicitHeapLimit)) {
                $softMaxOption = Get-CubismZgcSoftMaxHeapOption
                if (-not [string]::IsNullOrWhiteSpace($softMaxOption)) {
                    $tokens += $softMaxOption
                }
            }
        }
    }
    # Lazy edge materialization requires sole-premain definition ownership.
    # The saved edge-index setting owns this startup requirement; turning it
    # off restores the VM's normal dynamic-attach behavior on managed restart.
    if (Read-CubismMeshTriangulationEdgeIndexPreference -TurboismHome $TurboismHome) {
        $tokens += "-XX:+DisableAttachMechanism"
    }
    # Memory-profile tiers are opt-in: "system" emits no hard heap cap, so the official
    # BAT's -XX:MaxRAMPercentage=100 remains authoritative and MaxHeapSize stays uncapped.
    # The capped tiers set an explicit MaxHeapSize, which HotSpot honors ahead of the
    # BAT's percentage, and they compose with -XX:+UseZGC. An explicit -Xmx already present
    # in the launch command still wins over the profile (see New-CubismManagedOptionsBat, and
    # JAVA_TOOL_OPTIONS ordering in Get-CubismBatIntegrationText).
    switch ($memoryProfile) {
        "balanced4g" { $tokens += "-Xmx4g" }
        "balanced4gFastSoft" {
            $tokens += "-Xmx4g"
            $tokens += "-XX:SoftRefLRUPolicyMSPerMB=100"
        }
    }
    if (-not (Read-CubismOptimizationPreference -TurboismHome $TurboismHome -Name "modelUpdateSkip")) {
        $tokens += "-Dturboism.optimization.modelUpdateSkip=false"
    }
    if (Read-CubismOptimizationPreference -TurboismHome $TurboismHome -Name "incrementalUpdate") {
        $tokens += "-Dturboism.optimization.incrementalUpdate=true"
    }
    if (Read-CubismOptimizationPreference -TurboismHome $TurboismHome -Name "incrementalUpdateAffecters") {
        $tokens += "-Dturboism.optimization.incrementalUpdateAffecters=true"
    }
    if (Read-CubismExplicitFalse -TurboismHome $TurboismHome -Name "uniformLocationCache") {
        $tokens += "-Dturboism.optimization.uniformLocationCache=false"
    }
    if (-not (Read-CubismOptimizationPreference -TurboismHome $TurboismHome -Name "uploadElision")) {
        $tokens += "-Dturboism.optimization.uploadElision=false"
    }
    if (-not (Read-CubismOptimizationPreference -TurboismHome $TurboismHome -Name "meshSetupElision")) {
        $tokens += "-Dturboism.optimization.meshSetupElision=false"
    }
    if (-not (Read-CubismOptimizationPreference -TurboismHome $TurboismHome -Name "reinitPairElision")) {
        $tokens += "-Dturboism.optimization.reinitPairElision=false"
    }
    if (-not (Read-CubismOptimizationPreference -TurboismHome $TurboismHome -Name "clipMaskDeduplication")) {
        $tokens += "-Dturboism.optimization.clipMaskDeduplication=false"
    }
    if (-not (Read-CubismOptimizationPreference -TurboismHome $TurboismHome -Name "clipMaskScissorClear")) {
        $tokens += "-Dturboism.optimization.clipMaskScissorClear=false"
    }
    if (-not (Read-CubismOptimizationPreference -TurboismHome $TurboismHome -Name "extendedInterpolationIncrementalSetup")) {
        $tokens += "-Dturboism.optimization.extendedInterpolationIncrementalSetup=false"
    }
    if (Read-CubismExplicitFalse -TurboismHome $TurboismHome -Name "inspectorPropertyBypass") {
        $tokens += "-Dturboism.optimization.inspectorPropertyBypass=false"
    }
    # Deferred GL error checks are default-on everywhere including native
    # Windows (standalone mode eliminates synchronous glGetError driver
    # flushes); emit =false only when opted out. Never export mesa_glthread.
    if (-not (Read-CubismOptimizationPreference -TurboismHome $TurboismHome -Name "mesaGlThread")) {
        $tokens += "-Dturboism.optimization.mesaGlThread=false"
    }
    # inputPathElision is Proton-scoped: the Linux launcher is the only emitter
    # of its =true flag. This native-Windows path never emits =true, but an
    # explicit false still passes through.
    if (Read-CubismExplicitFalse -TurboismHome $TurboismHome -Name "inputPathElision") {
        $tokens += "-Dturboism.optimization.inputPathElision=false"
    }
    return $tokens
}

function Read-CubismMeshTriangulationEdgeIndexPreference {
    param([string]$TurboismHome)
    # This is a root-level runtime preference, not launcher.*. Match the
    # settings page and the agent: missing config or key means on, claiming
    # premain attach ownership unless explicitly disabled.
    if ([string]::IsNullOrWhiteSpace($TurboismHome)) { return $true }
    $path = Join-Path $TurboismHome "config.json"
    if (-not (Test-Path -LiteralPath $path)) { return $true }
    if (-not (Test-CubismNormalFile $path)) { throw "Turboism config is not a normal file" }
    try { $document = Read-CubismStateBytes $path | ConvertFrom-Json -ErrorAction Stop }
    catch { throw "Turboism config is invalid or exceeds bound" }
    if ($document -isnot [System.Management.Automation.PSCustomObject]) {
        throw "Turboism config must be an object"
    }
    $setting = $document.PSObject.Properties["meshTriangulationEdgeIndex"]
    if ($null -eq $setting) { return $true }
    if ($setting.Value -isnot [bool]) { throw "Turboism meshTriangulationEdgeIndex setting is invalid" }
    return [bool]$setting.Value
}

function Test-CubismConfigIntegerToken {
    param([object]$Value)

    return $Value -is [byte] -or $Value -is [sbyte] `
        -or $Value -is [int16] -or $Value -is [uint16] `
        -or $Value -is [int32] -or $Value -is [uint32] `
        -or $Value -is [int64] -or $Value -is [uint64]
}

function Get-CubismOptimizationDefaultsVersion {
    param([pscustomobject]$Document)

    $property = $Document.PSObject.Properties["optimizationDefaultsVersion"]
    if ($null -eq $property) { return $script:UnversionedOptimizationDefaultsVersion }
    $parsed = 0L
    if ($null -eq $property.Value `
        -or -not (Test-CubismConfigIntegerToken $property.Value) `
        -or -not [long]::TryParse([string]$property.Value, [ref]$parsed) `
        -or $parsed -lt $script:V1OptimizationDefaultsVersion) {
        throw "Turboism optimizationDefaultsVersion setting is invalid"
    }
    return $parsed
}

function Test-CubismHasEnabledOptimization {
    param([pscustomobject]$Document)

    foreach ($field in $script:CubismRootOptimizationFields) {
        $property = $Document.PSObject.Properties[$field]
        if ($null -ne $property -and $property.Value -is [bool] -and $property.Value) {
            return $true
        }
    }
    $launcherProperty = $Document.PSObject.Properties["launcher"]
    if ($null -ne $launcherProperty -and $launcherProperty.Value -is [System.Management.Automation.PSCustomObject]) {
        foreach ($field in $script:CubismLauncherOptimizationFields) {
            $property = $launcherProperty.Value.PSObject.Properties[$field]
            if ($null -ne $property -and $property.Value -is [bool] -and $property.Value) {
                return $true
            }
        }
    }
    return $false
}

function Test-CubismExplicitOffPreset {
    param([pscustomobject]$Document)

    if (Test-CubismHasEnabledOptimization -Document $Document) { return $false }
    $atlasLoading = $Document.PSObject.Properties["atlasLoading"]
    if ($null -eq $atlasLoading -or $atlasLoading.Value -isnot [bool] -or $atlasLoading.Value) {
        return $false
    }
    $launcherProperty = $Document.PSObject.Properties["launcher"]
    if ($null -eq $launcherProperty -or $launcherProperty.Value -isnot [System.Management.Automation.PSCustomObject]) {
        return $false
    }
    $modelUpdateSkip = $launcherProperty.Value.PSObject.Properties["modelUpdateSkip"]
    return ($null -ne $modelUpdateSkip -and $modelUpdateSkip.Value -is [bool] -and -not $modelUpdateSkip.Value)
}

function Read-CubismOptimizationPreference {
    param([string]$TurboismHome, [string]$Name)
    # Verified optimizations default on; opt-in, conflicting, workload trade-off, and
    # Proton-scoped options default off on this native-Windows path.
    # inputPathElision defaults on only under Wine/Proton, which
    # the Linux launcher resolves — this script never runs there.
    $defaultValue = @(
        "incrementalUpdate",
        "incrementalUpdateAffecters",
        "uniformLocationCache",
        "inputPathElision",
        "asyncReadback",
        "imageArchiveReuse",
        "floatArrayParseCache",
        "textureUploadPreparation",
        "warpPositionProjection",
        "reinitPairElision",
        "inspectorPropertyBypass"
    ) -cnotcontains $Name
    if ([string]::IsNullOrWhiteSpace($TurboismHome)) { return $defaultValue }
    $path = Join-Path $TurboismHome "config.json"
    if (-not (Test-Path -LiteralPath $path)) { return $defaultValue }
    if (-not (Test-CubismNormalFile $path)) { throw "Turboism config is not a normal file" }
    try { $document = Read-CubismStateBytes $path | ConvertFrom-Json -ErrorAction Stop }
    catch { throw "Turboism config is invalid or exceeds bound" }
    if ($null -eq $document -or $document -isnot [System.Management.Automation.PSCustomObject]) {
        throw "Turboism config must be an object"
    }
    $defaultsVersion = Get-CubismOptimizationDefaultsVersion -Document $document
    $launcherProperty = $document.PSObject.Properties["launcher"]
    $setting = $null
    if ($null -ne $launcherProperty -and $null -ne $launcherProperty.Value) {
        $setting = $launcherProperty.Value.PSObject.Properties[$Name]
        if ($null -ne $setting -and $setting.Value -isnot [bool]) {
            throw "Turboism launcher.$Name setting is invalid"
        }
    }
    $persistedValue = if ($null -eq $setting) { $defaultValue } else { [bool]$setting.Value }
    if ($defaultsVersion -ge $script:CurrentOptimizationDefaultsVersion) {
        return $persistedValue
    }
    $explicitOff = Test-CubismExplicitOffPreset -Document $document
    if ($explicitOff) {
        return $(if ($null -eq $setting) { $false } else { [bool]$setting.Value })
    }
    if ($defaultsVersion -eq $script:V1OptimizationDefaultsVersion) {
        if ($Name -ceq $script:MesaGlThreadField -and $null -ne $setting -and -not [bool]$setting.Value) {
            return $true
        }
        return $persistedValue
    }
    if ((Test-CubismHasEnabledOptimization -Document $document) `
        -and ($script:CubismLegacyPromotedDefaultOffFields -ccontains $Name) `
        -and $null -ne $setting -and -not [bool]$setting.Value) {
        return $true
    }
    return $persistedValue
}

function Read-CubismExplicitFalse {
    param([string]$TurboismHome, [string]$Name)
    # True only when launcher.$Name is explicitly persisted as false —
    # platform defaults are resolved by the caller-aware readers, not here.
    if ([string]::IsNullOrWhiteSpace($TurboismHome)) { return $false }
    $path = Join-Path $TurboismHome "config.json"
    if (-not (Test-Path -LiteralPath $path)) { return $false }
    if (-not (Test-CubismNormalFile $path)) { throw "Turboism config is not a normal file" }
    try { $document = Read-CubismStateBytes $path | ConvertFrom-Json -ErrorAction Stop }
    catch { throw "Turboism config is invalid or exceeds bound" }
    $launcherProperty = $document.PSObject.Properties["launcher"]
    if ($null -eq $launcherProperty -or $null -eq $launcherProperty.Value) { return $false }
    $setting = $launcherProperty.Value.PSObject.Properties[$Name]
    if ($null -eq $setting) { return $false }
    if ($setting.Value -isnot [bool]) { throw "Turboism launcher.$Name setting is invalid" }
    return (-not [bool]$setting.Value)
}

function Read-CubismGcPreference {
    param([string]$TurboismHome)
    # "g1" is the default: the managed option block emits no GC flag so HotSpot
    # uses its default G1GC. When launcher.gc is absent, legacy launcher.zgc=true
    # resolves to "zgc". A malformed launcher.gc warns and falls back to "g1".
    if ([string]::IsNullOrWhiteSpace($TurboismHome)) { return "g1" }
    $path = Join-Path $TurboismHome "config.json"
    if (-not (Test-Path -LiteralPath $path)) { return "g1" }
    if (-not (Test-CubismNormalFile $path)) { throw "Turboism config is not a normal file" }
    try { $document = Read-CubismStateBytes $path | ConvertFrom-Json -ErrorAction Stop }
    catch { throw "Turboism config is invalid or exceeds bound" }
    $launcherProperty = $document.PSObject.Properties["launcher"]
    if ($null -eq $launcherProperty -or $null -eq $launcherProperty.Value) { return "g1" }
    $gcProperty = $launcherProperty.Value.PSObject.Properties["gc"]
    if ($null -ne $gcProperty -and $null -ne $gcProperty.Value) {
        $value = $gcProperty.Value
        if ($value -isnot [string] -or
            @("g1", "zgc", "shenandoah") -cnotcontains [string]$value) {
            Write-Warning "Turboism launcher.gc setting is invalid; falling back to g1"
            return "g1"
        }
        return [string]$value
    }
    $zgcProperty = $launcherProperty.Value.PSObject.Properties["zgc"]
    if ($null -eq $zgcProperty -or $null -eq $zgcProperty.Value) { return "g1" }
    if ($zgcProperty.Value -isnot [bool]) { throw "Turboism launcher.zgc setting is invalid" }
    if ([bool]$zgcProperty.Value) { return "zgc" }
    return "g1"
}

function Read-CubismZgcPreference {
    param([string]$TurboismHome)
    return ((Read-CubismGcPreference -TurboismHome $TurboismHome) -eq "zgc")
}

function Read-CubismMemoryProfile {
    param([string]$TurboismHome)
    # "system" is the default: the official BAT's -XX:MaxRAMPercentage=100
    # stands untouched and the managed option block emits no heap flags. An
    # absent home/config/field resolves to system. A malformed value also
    # resolves to system (fail-closed, with a warning for diagnostics) rather
    # than aborting the launch — matching the runtime's read-time tolerance
    # that drops an unsupported launcher.memoryProfile with
    # RUNTIME_CONFIG_BAD_MEMORY_PROFILE.
    if ([string]::IsNullOrWhiteSpace($TurboismHome)) { return "system" }
    $path = Join-Path $TurboismHome "config.json"
    if (-not (Test-Path -LiteralPath $path)) { return "system" }
    if (-not (Test-CubismNormalFile $path)) { throw "Turboism config is not a normal file" }
    try { $document = Read-CubismStateBytes $path | ConvertFrom-Json -ErrorAction Stop }
    catch { throw "Turboism config is invalid or exceeds bound" }
    $launcherProperty = $document.PSObject.Properties["launcher"]
    if ($null -eq $launcherProperty -or $null -eq $launcherProperty.Value) { return "system" }
    $profileProperty = $launcherProperty.Value.PSObject.Properties["memoryProfile"]
    if ($null -eq $profileProperty -or $null -eq $profileProperty.Value) { return "system" }
    $value = $profileProperty.Value
    if ($value -isnot [string] -or
        @("system", "balanced4g", "balanced4gFastSoft") -notcontains [string]$value) {
        Write-Warning "Turboism launcher.memoryProfile setting is invalid; falling back to system"
        return "system"
    }
    return [string]$value
}

function ConvertTo-JdkOptionToken {
    param([string]$Option)
    if ([string]::IsNullOrWhiteSpace($Option) -or $Option.Length -gt $script:CubismMaxJdkOptionLength -or $Option -match '[\r\n]') { throw "invalid managed JVM option" }
    if ($Option -match '[\s"]') { return '"' + $Option.Replace('"', '\"') + '"' }
    return $Option
}

function Read-CubismJvmPreference {
    param([string]$TurboismHome)
    # An absent file or field means no choice was recorded, so the launch keeps the bundled Java
    # instead of warning about a GraalVM runtime this installation never provisioned.
    $path = Join-Path $TurboismHome "config.json"
    if (-not (Test-Path -LiteralPath $path)) { return "bundled" }
    if (-not (Test-CubismNormalFile $path)) { throw "Turboism config is not a normal file" }
    try { $document = Read-CubismStateBytes $path | ConvertFrom-Json -ErrorAction Stop }
    catch { throw "Turboism config is invalid or exceeds bound" }
    $launcherProperty = $document.PSObject.Properties["launcher"]
    if ($null -eq $launcherProperty -or $null -eq $launcherProperty.Value) { return "bundled" }
    $jvmProperty = $launcherProperty.Value.PSObject.Properties["cubismJvm"]
    if ($null -eq $jvmProperty -or $null -eq $jvmProperty.Value) { return "bundled" }
    if ($jvmProperty.Value -isnot [string] -or
        @("graalvm", "bundled") -notcontains [string]$jvmProperty.Value) {
        throw "Turboism Cubism JVM setting is invalid"
    }
    return [string]$jvmProperty.Value
}

function Read-CubismGraalVmPath {
    param([string]$TurboismHome)
    $path = Join-Path $TurboismHome "config.json"
    if (-not (Test-Path -LiteralPath $path)) { return "" }
    if (-not (Test-CubismNormalFile $path)) { throw "Turboism config is not a normal file" }
    try { $document = Read-CubismStateBytes $path | ConvertFrom-Json -ErrorAction Stop }
    catch { throw "Turboism config is invalid or exceeds bound" }
    $launcherProperty = $document.PSObject.Properties["launcher"]
    if ($null -eq $launcherProperty -or $null -eq $launcherProperty.Value) { return "" }
    $pathProperty = $launcherProperty.Value.PSObject.Properties["graalVmPath"]
    if ($null -eq $pathProperty -or $null -eq $pathProperty.Value) { return "" }
    $value = $pathProperty.Value
    if ($value -isnot [string] -or [string]::IsNullOrWhiteSpace($value) -or
        $value.Length -gt $script:CubismMaxStateFieldLength -or $value -match '[\x00-\x1F]') {
        throw "Turboism custom GraalVM path is invalid"
    }
    return $value.Trim()
}

function Test-CubismLocalJavaExecutable {
    param([string]$JavaPath)
    if ([string]::IsNullOrWhiteSpace($JavaPath)) { return $false }
    if ($JavaPath.Trim() -match '^[\\/]{2}') { return $false }
    if (-not (Test-CubismNormalFile $JavaPath)) { return $false }
    try {
        $fullPath = [System.IO.Path]::GetFullPath($JavaPath)
        if ($fullPath -notmatch '^[A-Za-z]:\\') { return $false }
        $leaf = Split-Path -Leaf $fullPath
        if ($leaf -ine "java.exe" -and $leaf -ine "javaw.exe") { return $false }
        $bin = Split-Path -Parent $fullPath
        if ([string]::IsNullOrWhiteSpace($bin) -or (Split-Path -Leaf $bin) -ine "bin") { return $false }
        $javaHome = Split-Path -Parent $bin
        if ([string]::IsNullOrWhiteSpace($javaHome)) { return $false }
        $release = Join-Path $javaHome "release"
        if (-not (Test-CubismNormalFile $release)) { return $false }
        $item = Get-Item -LiteralPath $release -Force -ErrorAction Stop
        if ($item.Length -gt 65536) { return $false }
        $metadata = Get-Content -LiteralPath $release -Raw -Encoding UTF8 -ErrorAction Stop
        return $metadata -match '(?m)^JAVA_VERSION="[^"\r\n]+"\s*$'
    }
    catch { return $false }
}

function Test-CubismCompatibleGraalJava {
    param([string]$JavaPath)
    if (-not (Test-CubismLocalJavaExecutable $JavaPath)) { return $false }
    try {
        $bin = Split-Path -Parent ([System.IO.Path]::GetFullPath($JavaPath))
        $graalHome = Split-Path -Parent $bin
        $release = Join-Path $graalHome "release"
        if (-not (Test-CubismNormalFile $release)) { return $false }
        $item = Get-Item -LiteralPath $release -Force -ErrorAction Stop
        if ($item.Length -gt 65536) { return $false }
        $metadata = Get-Content -LiteralPath $release -Raw -Encoding UTF8 -ErrorAction Stop
        return $metadata -match '(?m)^GRAALVM_VERSION="[^"\r\n]+"\s*$' -and
            $metadata -match '(?m)^JAVA_VERSION="[^"\r\n]+"\s*$'
    }
    catch { return $false }
}

function Find-CubismGraalJava {
    param([string]$TurboismHome, [string]$ExplicitJava = "")
    if (-not [string]::IsNullOrWhiteSpace($ExplicitJava)) {
        $explicit = $ExplicitJava.Trim()
        if ($explicit -match '^[\\/]{2}') { return "" }
        if (Test-Path -LiteralPath $explicit -PathType Container) {
            $explicit = if ((Split-Path -Leaf $explicit) -ieq "bin") {
                Join-Path $explicit "java.exe"
            } else {
                Join-Path $explicit "bin\java.exe"
            }
        }
        if (-not (Test-CubismNormalFile $explicit)) { return "" }
        if (-not (Test-CubismCompatibleGraalJava $explicit) -and -not (Test-CubismLocalJavaExecutable $explicit)) { return "" }
        return [System.IO.Path]::GetFullPath($explicit)
    }
    $candidates = @()
    if (-not [string]::IsNullOrWhiteSpace($env:TURBOISM_CUBISM_JAVA)) { $candidates += $env:TURBOISM_CUBISM_JAVA }
    $candidates += (Join-Path $TurboismHome "graalvm\bin\java.exe")
    $candidates += (Join-Path $TurboismHome "graal\runtime\bin\java.exe")
    if (-not [string]::IsNullOrWhiteSpace($env:TURBOISM_GRAALVM_HOME)) {
        $candidates += (Join-Path $env:TURBOISM_GRAALVM_HOME "bin\java.exe")
    }
    if (-not [string]::IsNullOrWhiteSpace($env:GRAALVM_HOME)) {
        $candidates += (Join-Path $env:GRAALVM_HOME "bin\java.exe")
    }
    $configured = Read-CubismGraalVmPath -TurboismHome $TurboismHome
    if (-not [string]::IsNullOrWhiteSpace($configured)) { $candidates += $configured }
    foreach ($candidate in $candidates) {
        if ([string]::IsNullOrWhiteSpace($candidate)) { continue }
        $path = $candidate
        if (Test-Path -LiteralPath $path -PathType Container) {
            $path = if ((Split-Path -Leaf $path) -ieq "bin") {
                Join-Path $path "java.exe"
            } else {
                Join-Path $path "bin\java.exe"
            }
        }
        if (-not (Test-CubismCompatibleGraalJava $path)) { continue }
        return [System.IO.Path]::GetFullPath($path)
    }
    return ""
}

function Resolve-CubismGraalJava {
    param([string]$TurboismHome, [string]$ExplicitJava = "")
    $resolved = Find-CubismGraalJava -TurboismHome $TurboismHome -ExplicitJava $ExplicitJava
    if ([string]::IsNullOrWhiteSpace($resolved)) {
        throw "GraalVM is selected for Cubism, but no GraalVM java.exe is available"
    }
    return $resolved
}

function Get-CubismStagedBatEncoding {
    # cmd.exe parses a batch file with the *active console output code page*, not with the system ANSI
    # code page and not with the console input code page. Proven by a control experiment: the same
    # one-argument BAT written as cp936 versus UTF-8 flips argv correctness together with
    # GetConsoleOutputCP, while GetConsoleCP stays at the ANSI value.
    # Consequence: a staged managed BAT written as ANSI 936 is misread on a UTF-8 console, and the
    # child receives replacement characters instead of the Chinese home path, corrupting
    # -Dturboism.home / -javaagent. Write the staged copy in exactly the code page cmd will use, and
    # decode inline cmd output (markers) with the same one.
    # [Console]::OutputEncoding is cached from process start and can be stale after a chcp, so the
    # fresh value is read from the native API. 65001 must be emitted without a BOM: a BOM would
    # become part of the first batch line. Without any usable value the ANSI default is kept.
    $codePage = 0
    try {
        if (-not ('Turboism.ConsoleCodePage' -as [type])) {
            Add-Type -Namespace Turboism -Name ConsoleCodePage -MemberDefinition @'
[DllImport("kernel32.dll")] public static extern uint GetConsoleOutputCP();
'@ -ErrorAction Stop
        }
        $codePage = [int][Turboism.ConsoleCodePage]::GetConsoleOutputCP()
    }
    catch { $codePage = 0 }
    if ($codePage -le 0) {
        # No console or no compiler: fall back to the (possibly cached) managed view, then ANSI.
        try { $codePage = [int][Console]::OutputEncoding.CodePage } catch { $codePage = 0 }
    }
    try {
        if ($codePage -eq 65001) { return New-Object System.Text.UTF8Encoding($false) }
        if ($codePage -gt 0) { return [System.Text.Encoding]::GetEncoding($codePage) }
    }
    catch { }
    return [System.Text.Encoding]::Default
}

function Get-CubismLaunchStageDirectory {
    param([string]$TurboismHome)
    if (-not (Test-CubismNormalDirectory $TurboismHome)) { throw "Turboism home is not a normal directory" }
    $state = Join-Path $TurboismHome "state"
    $directory = Join-Path $state "managed-launch"
    foreach ($path in @($state, $directory)) {
        if (Test-Path -LiteralPath $path) {
            if (-not (Test-CubismNormalDirectory $path)) { throw "managed launch staging directory is not a normal directory" }
        }
        else { New-Item -ItemType Directory -Path $path -Force | Out-Null }
    }
    return $directory
}

function New-CubismJavaOverrideBat {
    param(
        [string]$OfficialBat,
        [string]$CubismRoot,
        [string]$TurboismHome,
        [string]$JavaExecutable
    )
    $root = ConvertTo-CubismCanonicalRoot $CubismRoot
    $official = [System.IO.Path]::GetFullPath($OfficialBat)
    $java = [System.IO.Path]::GetFullPath($JavaExecutable)
    if ($null -eq $root -or -not (Test-CubismNormalFile $official) -or -not (Test-CubismNormalFile $java)) {
        throw "Cubism JVM override input is invalid"
    }
    $rootPrefix = $root.TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
    if (-not $official.StartsWith($rootPrefix, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "official Cubism BAT is outside the selected root"
    }
    if ($root -match '[\r\n&|<>^%!`"]' -or $java -match '[\r\n&|<>^%!`"]') {
        throw "Cubism JVM override path contains an unsupported command character"
    }
    $directory = Get-CubismLaunchStageDirectory -TurboismHome $TurboismHome
    $name = ".turboism-java-$PID-$([guid]::NewGuid().ToString('N')).bat"
    $temporary = Join-Path $directory $name
    # Read the ANSI-authored official BAT as before, but stage the copy in the code page cmd parses with.
    $encoding = [System.Text.Encoding]::Default
    $text = [System.IO.File]::ReadAllText($official, $encoding)
    $stagedEncoding = Get-CubismStagedBatEncoding
    $rootPattern = '(?im)^cd\s+/d\s+"%~dp0"\s*(?:\r?\n)'
    $rootMatches = [regex]::Matches($text, $rootPattern)
    if ($rootMatches.Count -ne 1) { throw "official Cubism BAT must contain exactly one root-relative working-directory assignment" }
    $javaPattern = '(?im)^set[ \t]+"?JAVA_EXE=[^\r\n]*(?:\r?\n|$)'
    $javaMatches = [regex]::Matches($text, $javaPattern)
    if ($javaMatches.Count -ne 1) { throw "official Cubism BAT must contain exactly one JAVA_EXE assignment" }
    $workingDirectory = 'cd /d "' + $root + '"' + "`r`n"
    $replacement = 'set "JAVA_EXE=' + $java + '"' + "`r`n"
    $staged = [regex]::Replace($text, $rootPattern, { param($match) $workingDirectory }, 1)
    $staged = [regex]::Replace($staged, $javaPattern, { param($match) $replacement }, 1)
    # The official BAT launches through the unquoted %JAVA_EXE% variable. The override points at an
    # absolute path that may contain spaces (a Turboism home, a GraalVM directory, or a Chinese path),
    # and cmd would split it and fail with "command not found" (9009). Quote the invocation sites;
    # the `set JAVA_EXE=` assignment carries no percent signs and is left untouched.
    $javaUsePattern = '(?im)^([ 	]*)(?!"%JAVA_EXE%")%JAVA_EXE%'
    $staged = [regex]::Replace($staged, $javaUsePattern, { param($match) $match.Groups[1].Value + '"%JAVA_EXE%"' })
    try {
        [System.IO.File]::WriteAllText($temporary, $staged, $stagedEncoding)
        if (-not (Test-CubismNormalFile $temporary)) { throw "Cubism JVM override BAT was not created" }
        return $temporary
    }
    catch {
        if (Test-Path -LiteralPath $temporary -PathType Leaf) {
            Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue
        }
        throw
    }
}

function Test-CubismBatExplicitHeapLimit {
    param([string]$Text)
    # An explicit -Xmx/-XX:MaxHeapSize already on the official command line
    # (e.g. an un-remmed "set MAXMEMORY=-Xmx..." line) must stay authoritative:
    # managed option lines are inserted after the BAT's own options and
    # HotSpot honors the last heap flag it parses. Comment lines are skipped
    # so the stock "rem set MAXMEMORY=-Xmx%MAX_MEMORY%m" hint does not count.
    foreach ($line in ($Text -split "`r?`n")) {
        $probe = $line.TrimStart()
        if ($probe -match '(?i)^(rem\b|::)') { continue }
        if ($probe -match '(?i)-Xmx[^\s^]*' -or $probe -match '(?i)-XX:MaxHeapSize=') { return $true }
    }
    return $false
}

function Get-CubismManagedBatJvmOptionTokens {
    param(
        [string]$CubismRoot,
        [string]$TurboismHome,
        [string]$Agent,
        [string]$LaunchToken = "",
        [switch]$SafeMode
    )
    # One token list feeds both injection paths: direct BAT arguments, and the JVM
    # option environment used when the official BAT shape is unknown.
    $root = ConvertTo-CubismCanonicalRoot $CubismRoot
    $canonicalHome = ConvertTo-CubismCanonicalRoot $TurboismHome
    if ($null -eq $root -or $null -eq $canonicalHome -or -not (Test-CubismNormalFile $Agent)) {
        throw "managed Cubism launch input is invalid"
    }
    # Keep agent options ASCII because Windows JVMs can truncate options that contain Unicode.
    $agentOptions = $script:CubismAgentStartupOptions
    if (-not [string]::IsNullOrWhiteSpace($LaunchToken)) {
        $agentOptions += $script:CubismAgentLaunchTokenOption + $LaunchToken
    }
    if ($SafeMode) {
        $agentOptions += $script:CubismAgentSafeModeOption
    }
    $managedOptions = @(
        "-Duser.dir=$root",
        "-Dturboism.home=$canonicalHome",
        "-javaagent:$Agent=$agentOptions"
    )
    $managedOptions += @(Get-CubismManagedJdkOptionTokens -TurboismHome $canonicalHome)
    if (@($managedOptions | Where-Object { $_ -match '[\r\n"&|<>^%!`]' }).Count -gt 0) {
        throw "managed Cubism JVM option contains an unsupported BAT character"
    }
    return @($managedOptions)
}

function New-CubismManagedOptionsBat {
    param(
        [string]$OfficialBat,
        [string]$CubismRoot,
        [string]$TurboismHome,
        [string]$Agent,
        [string]$LaunchToken = "",
        [System.Text.Encoding]$SourceEncoding = $null,
        [switch]$SafeMode
    )
    $root = ConvertTo-CubismCanonicalRoot $CubismRoot
    $source = [System.IO.Path]::GetFullPath($OfficialBat)
    $canonicalHome = ConvertTo-CubismCanonicalRoot $TurboismHome
    if ($null -eq $root -or $null -eq $canonicalHome -or
        -not (Test-CubismNormalFile $source) -or -not (Test-CubismNormalFile $Agent)) {
        throw "managed Cubism launch input is invalid"
    }
    $managedOptions = @(Get-CubismManagedBatJvmOptionTokens -CubismRoot $root -TurboismHome $canonicalHome -Agent $Agent -LaunchToken $LaunchToken -SafeMode:$SafeMode)

    $directory = Get-CubismLaunchStageDirectory -TurboismHome $canonicalHome
    $temporary = Join-Path $directory (".turboism-options-$PID-$([guid]::NewGuid().ToString('N')).bat")
    # Two different sources exist and must not share one encoding assumption:
    #   * the official Cubism BAT (ANSI-authored, read as ANSI exactly as before);
    #   * our own intermediate staged BAT (for example the GraalVM Java override), which we wrote
    #     with the active console code page and therefore must read back with that same code page.
    # The caller passes the encoding explicitly (Invoke-CubismOfficialBat derives it from the already
    # admitted entry kind); guessing from the file name is deliberately not used here.
    # The staged copy itself is always written in the code page cmd parses with, otherwise a UTF-8
    # console corrupts non-ASCII managed arguments.
    $encoding = if ($null -eq $SourceEncoding) { [System.Text.Encoding]::Default } else { $SourceEncoding }
    $stagedEncoding = Get-CubismStagedBatEncoding
    $text = [System.IO.File]::ReadAllText($source, $encoding)
    $legacy = '(?ims)^rem\s+TURBOISM(?:\s+(?:MANAGED\s+)?BEGIN)?\s*$.*?^rem\s+TURBOISM(?:\s+(?:MANAGED\s+)?END)?\s*$\r?\n?'
    $text = [regex]::Replace($text, $legacy, '')

    # The copy lives under Turboism, but dp0 must retain the official BAT's directory
    # (including the PATH entry for dependent DLLs), not the managed staging directory.
    $officialRootPrefix = $root.TrimEnd('\', '/') + '\'
    $text = [regex]::Replace($text, '(?i)%~dp0', { param($match) $officialRootPrefix })
    # Preserve the official proxy setup even when NoDefaultCurrentDirectoryInExePath
    # disables bare-name lookup. Do not weaken that environment security setting.
    $proxyPath = Join-Path $root 'ProxyConfig.bat'
    $proxyPattern = '(?im)^if[ \t]+exist[ \t]+ProxyConfig\.bat[ \t]+call[ \t]+ProxyConfig\.bat[ \t]*(?:\r?\n|$)'
    $proxyCall = 'if exist "' + $proxyPath + '" call "' + $proxyPath + '"' + "`r`n"
    $text = [regex]::Replace($text, $proxyPattern, { param($match) $proxyCall })

    if (Test-CubismBatExplicitHeapLimit -Text $text) {
        # The BAT already carries an explicit heap limit; keep it authoritative
        # over managed -Xmx and SoftMaxHeapSize (soft-reference tuning still applies).
        $managedOptions = @($managedOptions | Where-Object {
            $_ -notmatch '(?i)^-Xmx' -and
            $_ -notmatch '(?i)^-XX:MaxHeapSize=' -and
            $_ -notmatch '(?i)^-XX:SoftMaxHeapSize='
        })
    }

    $workingDirectoryPattern = '(?im)^cd[ \t]+/d[ \t]+"[^"\r\n]+"[ \t]*(?:\r?\n|$)'
    if ([regex]::Matches($text, $workingDirectoryPattern).Count -ne 1) {
        throw "official Cubism BAT must contain exactly one working-directory assignment"
    }
    $workingDirectory = 'cd /d "' + $root + '"' + "`r`n"
    $text = [regex]::Replace($text, $workingDirectoryPattern, { param($match) $workingDirectory }, 1)

    $mainClassPattern = '(?im)^[ \t]*com\.live2d\.cubism\.CECubismEditorApp[ \t]*\^[ \t]*(?:\r?\n|$)'
    if ([regex]::Matches($text, $mainClassPattern).Count -ne 1) {
        throw "official Cubism BAT must contain exactly one Editor main-class invocation"
    }
    $optionLines = @($managedOptions | ForEach-Object { '  "' + $_ + '" ^' }) -join "`r`n"
    $text = [regex]::Replace(
        $text,
        $mainClassPattern,
        { param($match) $optionLines + "`r`n" + $match.Value },
        1
    )
    try {
        [System.IO.File]::WriteAllText($temporary, $text, $stagedEncoding)
        if (-not (Test-CubismNormalFile $temporary)) { throw "managed Cubism launch BAT was not created" }
        return $temporary
    }
    catch {
        if (Test-Path -LiteralPath $temporary -PathType Leaf) {
            Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue
        }
        throw
    }
}

function New-CubismPassthroughBat {
    param(
        [string]$OfficialBat,
        [string]$CubismRoot,
        [string]$TurboismHome,
        [System.Text.Encoding]$SourceEncoding = $null
    )
    # Fallback staging for an unreviewed BAT shape: strip any Turboism block and
    # keep the user's launch body, so Cubism still starts when option insertion
    # is impossible.
    $root = ConvertTo-CubismCanonicalRoot $CubismRoot
    $source = [System.IO.Path]::GetFullPath($OfficialBat)
    $canonicalHome = ConvertTo-CubismCanonicalRoot $TurboismHome
    if ($null -eq $root -or $null -eq $canonicalHome -or -not (Test-CubismNormalFile $source)) {
        throw "managed Cubism launch input is invalid"
    }
    $directory = Get-CubismLaunchStageDirectory -TurboismHome $canonicalHome
    $temporary = Join-Path $directory (".turboism-passthrough-$PID-$([guid]::NewGuid().ToString('N')).bat")
    $encoding = if ($null -eq $SourceEncoding) { [System.Text.Encoding]::Default } else { $SourceEncoding }
    $stagedEncoding = Get-CubismStagedBatEncoding
    $text = [System.IO.File]::ReadAllText($source, $encoding)
    $legacy = '(?ims)^rem\s+TURBOISM(?:\s+(?:MANAGED\s+)?BEGIN)?\s*$.*?^rem\s+TURBOISM(?:\s+(?:MANAGED\s+)?END)?\s*$\r?\n?'
    $text = [regex]::Replace($text, $legacy, '')
    # The copy lives under Turboism, but dp0 must retain the official BAT directory.
    $officialRootPrefix = $root.TrimEnd('\', '/') + '\'
    $text = [regex]::Replace($text, '(?i)%~dp0', { param($match) $officialRootPrefix })
    $proxyPath = Join-Path $root 'ProxyConfig.bat'
    $proxyPattern = '(?im)^if[ \t]+exist[ \t]+ProxyConfig\.bat[ \t]+call[ \t]+ProxyConfig\.bat[ \t]*(?:\r?\n|$)'
    $proxyCall = 'if exist "' + $proxyPath + '" call "' + $proxyPath + '"' + "`r`n"
    $text = [regex]::Replace($text, $proxyPattern, { param($match) $proxyCall })
    try {
        [System.IO.File]::WriteAllText($temporary, $text, $stagedEncoding)
        if (-not (Test-CubismNormalFile $temporary)) { throw "managed Cubism launch BAT was not created" }
        return $temporary
    }
    catch {
        if (Test-Path -LiteralPath $temporary -PathType Leaf) { Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue }
        throw
    }
}

function Get-CubismRetainedJvmOptionVariable {
    param([string]$Name, [string]$Value)
    # Third-party agents arrive through these variables. Drop only Turboism tokens so
    # a user-installed agent keeps working, and never forward malformed text that
    # would abort the JVM before Cubism starts.
    if ([string]::IsNullOrWhiteSpace($Value)) { return "" }
    try { return Remove-TurboismJdkOptions $Value }
    catch {
        Write-Warning ("Inherited {0} is malformed and was dropped: {1}" -f $Name, $_.Exception.Message)
        return ""
    }
}

function Invoke-CubismOfficialBat {
    param(
        [string]$OfficialBat,
        [string]$CubismRoot,
        [string]$TurboismHome,
        [string]$Agent,
        [string]$LaunchToken = "",
        [string[]]$Arguments = @(),
        [switch]$SafeMode
    )
    if ([string]::IsNullOrWhiteSpace($TurboismHome) -or [string]::IsNullOrWhiteSpace($Agent) -or
        $TurboismHome.Length -gt $script:CubismMaxStateFieldLength -or $Agent.Length -gt $script:CubismMaxStateFieldLength) { throw "launch path exceeds bound" }
    if (@($Arguments).Count -gt $script:CubismMaxLaunchArguments -or @($Arguments | Where-Object { $_.Length -gt $script:CubismMaxStateFieldLength }).Count -gt 0) { throw "launch arguments exceed bound" }
    $root = ConvertTo-CubismCanonicalRoot $CubismRoot
    $official = $null
    $canonicalHome = ConvertTo-CubismCanonicalRoot $TurboismHome
    if ($null -eq $canonicalHome -or -not (Test-CubismNormalDirectory $canonicalHome) -or -not (Test-CubismNormalFile $Agent)) {
        throw "Turboism launch home or agent is invalid"
    }
    try { $official = [System.IO.Path]::GetFullPath($OfficialBat) } catch { }
    $officialDirectory = if ($null -eq $official) { "" } else { [System.IO.Path]::GetDirectoryName($official).TrimEnd('\', '/') }
    $officialName = if ($null -eq $official) { "" } else { [System.IO.Path]::GetFileName($official) }
    $rootEntry = $officialDirectory -ieq $root -and $officialName -match '(?i)^CubismEditor5(?:[-_]?D3D)?\.bat$'
    $stagedEntry = $false
    if ($null -ne $canonicalHome -and $officialName -match '(?i)^\.turboism-java-[0-9]+-[0-9a-f]{32}\.bat$') {
        $stage = Join-Path (Join-Path $canonicalHome "state") "managed-launch"
        $stagedEntry = $officialDirectory -ieq $stage.TrimEnd('\', '/')
    }
    if ($null -eq $root -or $null -eq $official -or (-not $rootEntry -and -not $stagedEntry) -or
        -not (Test-CubismNormalFile $official)) { throw "Cubism BAT is not an admitted managed launch entry" }

    $savedEnvironment = @{}
    foreach ($name in @("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS")) {
        $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, "Process")
    }
    $managedBat = ""
    $exitCode = 1
    $script:CubismManagedLaunchChildStarted = $false
    try {
        # Pass Turboism options as quoted arguments in an ephemeral copy of the
        # reviewed Cubism BAT. Inherited Java option variables keep third-party
        # tokens, which never reach cmd.exe as standalone commands.
        # An admitted official BAT is ANSI-authored; an admitted staged intermediate (the GraalVM Java
        # override we just wrote) is in the active console code page. Passing this explicitly keeps the
        # two-stage chain byte-correct without guessing from path spelling.
        $sourceEncoding = if ($stagedEntry) { Get-CubismStagedBatEncoding } else { [System.Text.Encoding]::Default }
        # Third-party JVM agents arrive through these variables. Turboism tokens from
        # an earlier integration must never reach the child a second time.
        foreach ($name in $savedEnvironment.Keys) {
            $retained = Get-CubismRetainedJvmOptionVariable -Name $name -Value ([string]$savedEnvironment[$name])
            if ([string]::IsNullOrWhiteSpace($retained)) { [Environment]::SetEnvironmentVariable($name, $null, "Process") }
            else { [Environment]::SetEnvironmentVariable($name, $retained, "Process") }
        }
        try {
            $managedBat = New-CubismManagedOptionsBat `
                -OfficialBat $official `
                -CubismRoot $root `
                -TurboismHome $canonicalHome `
                -Agent $Agent `
                -LaunchToken $LaunchToken `
                -SourceEncoding $sourceEncoding `
                -SafeMode:$SafeMode
        }
        catch {
            # An unrecognized BAT shape must not stop the editor. Run the user's own
            # body and let the JVM read the agent from its option environment.
            $stagingError = $_.Exception.Message
            $fallbackOptions = @(Get-CubismManagedBatJvmOptionTokens -CubismRoot $root -TurboismHome $canonicalHome -Agent $Agent -LaunchToken $LaunchToken -SafeMode:$SafeMode)
            $fallbackText = [System.IO.File]::ReadAllText($official, $sourceEncoding)
            if (Test-CubismBatExplicitHeapLimit -Text $fallbackText) {
                $fallbackOptions = @($fallbackOptions | Where-Object {
                    $_ -notmatch '(?i)^-Xmx' -and
                    $_ -notmatch '(?i)^-XX:MaxHeapSize=' -and
                    $_ -notmatch '(?i)^-XX:SoftMaxHeapSize='
                })
            }
            $quoted = @($fallbackOptions | ForEach-Object { ConvertTo-JdkOptionToken $_ })
            $inherited = [Environment]::GetEnvironmentVariable("JAVA_TOOL_OPTIONS", "Process")
            $merged = @(@($inherited) + @($quoted)) | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
            [Environment]::SetEnvironmentVariable("JAVA_TOOL_OPTIONS", ($merged -join ' '), "Process")
            $managedBat = New-CubismPassthroughBat `
                -OfficialBat $official `
                -CubismRoot $root `
                -TurboismHome $canonicalHome `
                -SourceEncoding $sourceEncoding
            Write-Warning ("Cubism BAT is not the reviewed shape; Turboism options were injected through JAVA_TOOL_OPTIONS. " + $stagingError)
        }
        Push-Location -LiteralPath $root
        try {
            $script:CubismManagedLaunchChildStarted = $true
            # Stream the child's stdout to the host immediately and keep only its exit verdict.
            # Buffering an editor-lifetime log inside the launcher would hide live diagnostics and
            # retain output for the whole session, so the pipeline is drained line by line here.
            # stderr is deliberately not merged: under $ErrorActionPreference='Stop' a merged native
            # stderr record would abort the launch after the child already started. Native stderr
            # already streams straight to the console on its own.
            & $managedBat @Arguments | ForEach-Object { Write-Host ([string]$_) }
            $exitCode = $LASTEXITCODE
        }
        finally { Pop-Location }
    }
    finally {
        foreach ($name in $savedEnvironment.Keys) {
            [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], "Process")
        }
        if (-not [string]::IsNullOrWhiteSpace($managedBat) -and
            (Test-Path -LiteralPath $managedBat -PathType Leaf)) {
            Remove-Item -LiteralPath $managedBat -Force -ErrorAction SilentlyContinue
        }
    }
    return $exitCode
}

function Get-TurboismStartupMarkerPath {
    param([string]$TurboismHome)
    $canonicalHome = ConvertTo-CubismCanonicalRoot $TurboismHome
    if ($null -eq $canonicalHome) { return $null }
    return (Join-Path $canonicalHome $script:CubismStartupMarkerRelativePath)
}

function Test-TurboismStartupMarker {
    param([string]$TurboismHome)
    $markerPath = Get-TurboismStartupMarkerPath -TurboismHome $TurboismHome
    if ([string]::IsNullOrWhiteSpace($markerPath)) { return $false }
    return (Test-CubismNormalFile $markerPath)
}

function Write-TurboismStartupMarker {
    param(
        [string]$TurboismHome,
        [switch]$SafeMode
    )
    $canonicalHome = ConvertTo-CubismCanonicalRoot $TurboismHome
    if ($null -eq $canonicalHome -or -not (Test-CubismNormalDirectory $canonicalHome)) { return $false }
    $stateDir = Join-Path $canonicalHome 'state'
    $runtimeDir = Join-Path $stateDir 'runtime'
    foreach ($dir in @($stateDir, $runtimeDir)) {
        if (-not (Test-Path -LiteralPath $dir)) {
            [void](New-Item -ItemType Directory -Path $dir -Force)
        }
        if (-not (Test-CubismNormalDirectory $dir)) { return $false }
    }
    $markerPath = Join-Path $runtimeDir 'startup-in-progress.json'
    if ((Test-Path -LiteralPath $markerPath) -and -not (Test-CubismNormalFile $markerPath)) {
        return $false
    }
    $temporary = Join-Path $runtimeDir (".startup-in-progress.$PID.$([guid]::NewGuid().ToString('N')).tmp")
    $utf8 = New-Object System.Text.UTF8Encoding($false, $true)
    $payload = (@{
        schemaVersion = 1
        startedAt = [DateTimeOffset]::UtcNow.ToString('o')
        pid = $PID
        safeMode = [bool]$SafeMode
    } | ConvertTo-Json -Compress)
    try {
        [System.IO.File]::WriteAllText($temporary, $payload, $utf8)
        if (Test-Path -LiteralPath $markerPath) {
            Remove-Item -LiteralPath $markerPath -Force -ErrorAction SilentlyContinue
        }
        [System.IO.File]::Move($temporary, $markerPath)
        return $true
    }
    catch {
        if (Test-Path -LiteralPath $temporary -PathType Leaf) {
            Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue
        }
        return $false
    }
}

function Clear-TurboismStartupMarker {
    param([string]$TurboismHome)
    $markerPath = Get-TurboismStartupMarkerPath -TurboismHome $TurboismHome
    if ([string]::IsNullOrWhiteSpace($markerPath)) { return }
    if (Test-CubismNormalFile $markerPath) {
        Remove-Item -LiteralPath $markerPath -Force -ErrorAction SilentlyContinue
    }
}

function Test-TurboismPathPermissionDenied {
    param([System.Management.Automation.ErrorRecord]$ErrorRecord)
    if ($null -eq $ErrorRecord) { return $false }
    $current = $ErrorRecord.Exception
    while ($null -ne $current) {
        if ($current -is [System.UnauthorizedAccessException]) { return $true }
        $current = $current.InnerException
    }
    if ($ErrorRecord.CategoryInfo -and $ErrorRecord.CategoryInfo.Category -eq [System.Management.Automation.ErrorCategory]::PermissionDenied) {
        return $true
    }
    return $false
}

function Assert-TurboismStateDirectoryAccessible {
    param(
        [string]$TurboismHome,
        [string]$MessageTemplate = ""
    )
    if ([string]::IsNullOrWhiteSpace($TurboismHome)) { return }
    $stateDir = Join-Path $TurboismHome 'state'
    $probePaths = @(
        $stateDir,
        (Join-Path $stateDir 'runtime'),
        (Join-Path $stateDir 'runtime\update'),
        (Join-Path $stateDir 'runtime\update\installed-receipt.json')
    )
    foreach ($probePath in $probePaths) {
        try {
            $exists = Test-Path -LiteralPath $probePath -ErrorAction Stop
            if ($exists -and ($probePath -ne $probePaths[$probePaths.Count - 1])) {
                [void](Get-ChildItem -LiteralPath $probePath -Force -ErrorAction Stop | Select-Object -First 1)
            }
        }
        catch {
            if (Test-TurboismPathPermissionDenied $_) {
                $takeownCmd = 'takeown /F "{0}" /R /D Y' -f $TurboismHome
                $icaclsCmd = 'icacls "{0}" /grant "%USERNAME%:(OI)(CI)F" /T' -f $stateDir
                if ([string]::IsNullOrWhiteSpace($MessageTemplate)) {
                    $MessageTemplate = "Access denied to Turboism state path: {0}. This usually happens when Turboism was installed with administrator privileges so the state folder is owned by Administrators. Run these commands once in an Administrator Command Prompt, then launch normally without administrator privileges:`r`n  {1}`r`n  {2}"
                }
                throw ($MessageTemplate -f $probePath, $takeownCmd, $icaclsCmd)
            }
            throw
        }
    }
}

function Test-TurboismProcessElevated {
    try {
        $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
        if ($null -eq $identity) { return $false }
        $principal = New-Object Security.Principal.WindowsPrincipal($identity)
        return $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
    }
    catch {
        return $false
    }
}

function Find-TurboismLockedConfigPath {
    param([string]$ConfigDir)
    if ([string]::IsNullOrWhiteSpace($ConfigDir)) { return "" }
    if (!(Test-Path -LiteralPath $ConfigDir)) { return "" }
    try {
        $rootItem = Get-Item -LiteralPath $ConfigDir -Force -ErrorAction Stop
        if ($rootItem.Attributes -band [System.IO.FileAttributes]::ReparsePoint) { return "" }
    }
    catch {
        if (Test-TurboismPathPermissionDenied $_) { return $ConfigDir }
        return ""
    }
    $queue = New-Object System.Collections.Generic.Queue[string]
    $queue.Enqueue($ConfigDir)
    while ($queue.Count -gt 0) {
        $dir = $queue.Dequeue()
        try {
            [void](Get-Acl -LiteralPath $dir -ErrorAction Stop)
            $entries = [System.IO.Directory]::GetFileSystemEntries($dir)
        }
        catch {
            if (Test-TurboismPathPermissionDenied $_) { return $dir }
            continue
        }
        foreach ($entry in $entries) {
            try {
                $attr = [System.IO.File]::GetAttributes($entry)
                if ($attr -band [System.IO.FileAttributes]::ReparsePoint) { continue }
                if ($attr -band [System.IO.FileAttributes]::Directory) {
                    $queue.Enqueue($entry)
                }
                else {
                    [void](Get-Acl -LiteralPath $entry -ErrorAction Stop)
                    $stream = [System.IO.File]::OpenRead($entry)
                    $stream.Dispose()
                }
            }
            catch {
                if (Test-TurboismPathPermissionDenied $_) { return $entry }
            }
        }
    }
    return ""
}

function Invoke-TurboismNativeBestEffort {
    param(
        [string]$FilePath,
        [string[]]$ArgumentList = @()
    )
    # Prevent Windows PowerShell 5.1 from converting native stderr into a terminating error.
    $previousErrorActionPreference = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $FilePath @ArgumentList 2>&1 | Out-Null
    }
    catch {
    }
    finally {
        $ErrorActionPreference = $previousErrorActionPreference
        $global:LASTEXITCODE = 0
    }
}

function Repair-TurboismConfigDirectoryPermissions {
    param(
        [string]$TurboismHome,
        [switch]$AllowElevation,
        [scriptblock]$ElevatedRunner = $null
    )
    $result = [PSCustomObject]@{
        Locked = $false
        Repaired = $false
        NeedsElevation = $false
        LockedPath = ""
    }
    if ([string]::IsNullOrWhiteSpace($TurboismHome)) { return $result }
    $configDir = Join-Path $TurboismHome 'config'
    $lockedPath = Find-TurboismLockedConfigPath -ConfigDir $configDir
    if ([string]::IsNullOrWhiteSpace($lockedPath)) { return $result }

    $result.Locked = $true
    $result.LockedPath = $lockedPath

    $userSid = ""
    try {
        $userSid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    }
    catch {
        $userSid = ""
    }
    if ($userSid -notmatch '^S-1-\d+(-\d+)+$') { return $result }
    if ($configDir.IndexOf('"') -ge 0 -or $configDir.IndexOf("`r") -ge 0 -or $configDir.IndexOf("`n") -ge 0) {
        return $result
    }

    $grantArg = "*${userSid}:(OI)(CI)F"
    if (Test-TurboismProcessElevated) {
        Invoke-TurboismNativeBestEffort -FilePath 'takeown.exe' -ArgumentList @('/F', $configDir, '/R', '/D', 'Y')
        Invoke-TurboismNativeBestEffort -FilePath 'icacls.exe' -ArgumentList @($configDir, '/reset', '/T', '/C')
        Invoke-TurboismNativeBestEffort -FilePath 'icacls.exe' -ArgumentList @($configDir, '/grant', $grantArg, '/T', '/C')
    }
    else {
        # Owner-owned files with stripped DACLs can be repaired without UAC.
        Invoke-TurboismNativeBestEffort -FilePath 'icacls.exe' -ArgumentList @($configDir, '/reset', '/T', '/C')
        Invoke-TurboismNativeBestEffort -FilePath 'icacls.exe' -ArgumentList @($configDir, '/grant', $grantArg, '/T', '/C')
    }

    $remaining = Find-TurboismLockedConfigPath -ConfigDir $configDir
    if ([string]::IsNullOrWhiteSpace($remaining)) {
        $result.Locked = $false
        $result.Repaired = $true
        return $result
    }

    $result.LockedPath = $remaining
    $result.NeedsElevation = $true
    if (-not $AllowElevation) { return $result }

    $repairCmd = 'takeown /F "{0}" /R /D Y & icacls "{0}" /reset /T /C & icacls "{0}" /grant "{1}" /T /C' -f $configDir, $grantArg
    try {
        if ($null -ne $ElevatedRunner) {
            & $ElevatedRunner $configDir $userSid $repairCmd
        }
        else {
            $cmdExe = Join-Path $env:SystemRoot 'System32\cmd.exe'
            Start-Process -FilePath $cmdExe -ArgumentList @('/d', '/c', $repairCmd) -Verb RunAs -WindowStyle Hidden -Wait | Out-Null
        }
    }
    catch {
        # User cancelled UAC or elevation is unavailable; keep non-fatal.
        return $result
    }

    $afterElevation = Find-TurboismLockedConfigPath -ConfigDir $configDir
    if ([string]::IsNullOrWhiteSpace($afterElevation)) {
        $result.Locked = $false
        $result.Repaired = $true
        $result.NeedsElevation = $false
    }
    else {
        $result.LockedPath = $afterElevation
    }
    return $result
}

function Invoke-TurboismBootstrapReceiptInitialization {
    param(
        [string]$TurboismHome,
        [string]$UpdateJournal,
        [string]$UpdateJava
    )
    # First conventional full-install / standard-ZIP launch: initialize the immutable update receipt
    # only from the package's dedicated signed documents that ship beside the launcher.
    # Every guard fails closed without touching framework bytes; receipt loading keeps self-update
    # unavailable rather than breaking Cubism:
    #   * a pending recovery journal owns the update state, so it must not be re-bootstrapped;
    #   * an existing installation receipt means this is an upgrade, never a first launch;
    #   * missing/incomplete package documents mean a legacy or thin package.
    # Returns $true when the bootstrap script ran, $false when a guard skipped it.
    if ([string]::IsNullOrWhiteSpace($TurboismHome)) { throw 'Turboism home is required for receipt initialization' }
    $receiptIndex = Join-Path $TurboismHome 'state\runtime\update\installed-receipt.json'
    $bootstrapScript = Join-Path $TurboismHome 'bootstrap-receipt.ps1'
    $bootstrapDocuments = Join-Path $TurboismHome 'bootstrap'
    Assert-TurboismStateDirectoryAccessible -TurboismHome $TurboismHome
    if ((Test-Path -LiteralPath $UpdateJournal) -or (Test-Path -LiteralPath $receiptIndex) -or
        -not (Test-Path -LiteralPath $bootstrapScript -PathType Leaf) -or
        -not (Test-Path -LiteralPath (Join-Path $bootstrapDocuments 'manifest.json') -PathType Leaf) -or
        -not (Test-Path -LiteralPath (Join-Path $bootstrapDocuments 'manifest.json.sig') -PathType Leaf)) {
        return $false
    }
    try {
        # Only the last object the bootstrap script emits is its verdict; any diagnostic output must
        # not turn that verdict into an array.
        $receiptOutput = @(& $bootstrapScript -HomePath $TurboismHome -StagePath $bootstrapDocuments `
            -JavaPath $UpdateJava -PassThru)
        $receiptResult = if ($receiptOutput.Count -eq 0) { $null } else { $receiptOutput[$receiptOutput.Count - 1] }
        $successProperty = if ($null -eq $receiptResult) { $null } else { $receiptResult.PSObject.Properties['Success'] }
        if ($null -eq $successProperty -or $successProperty.Value -ne $true) {
            $exitText = ''
            $exitProperty = if ($null -eq $receiptResult) { $null } else { $receiptResult.PSObject.Properties['ExitCode'] }
            if ($null -ne $exitProperty -and $null -ne $exitProperty.Value) { $exitText = " (exit $($exitProperty.Value))" }
            Write-Warning "Framework receipt initialization failed$exitText; self-update remains unavailable."
        }
    }
    catch {
        Write-Warning "Framework receipt initialization was skipped: $($_.Exception.Message)"
    }
    return $true
}

function New-TurboismLaunchToken {
    # 256-bit random launch-lease token as 64 lowercase hex characters.
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) }
    finally { $rng.Dispose() }
    return -join ($bytes | ForEach-Object { $_.ToString('x2') })
}

function Resolve-TurboismLaunchHelper {
    param(
        [string]$TurboismHome,
        [string]$Agent,
        [string]$UpdateJournal,
        [string]$UpdatePending
    )
    # Recovery/apply (journal or pending present) must run from the trusted retained helper, never
    # from the installed agent that a rollback/apply may replace. A missing retained helper is fatal;
    # there is no silent legacy fallback. An old retained helper without --launch-token support will
    # exit with a usage/reject code and the launcher fails closed (no automatic migration is claimed).
    if ((Test-Path -LiteralPath $UpdateJournal -PathType Leaf) -or
        (Test-Path -LiteralPath $UpdatePending -PathType Leaf)) {
        $retained = Join-Path $TurboismHome 'state\runtime\update\helper-runner.jar'
        if (-not (Test-CubismNormalFile $retained)) {
            throw 'Update recovery helper is missing; installation was not launched. Use the full package to recover.'
        }
        return [pscustomobject]@{ Jar = $retained; Temporary = $false }
    }
    # Ordinary launch: an independent, uniquely-named copy of the installed agent. Never reuse or
    # overwrite helper-runner.jar so a concurrently running helper is never copied over.
    if (-not (Test-CubismNormalFile $Agent)) {
        throw 'Turboism agent is missing; cannot prepare the launch.'
    }
    $directory = Get-CubismLaunchStageDirectory -TurboismHome $TurboismHome
    $copy = Join-Path $directory (".turboism-helper-$PID-$([guid]::NewGuid().ToString('N')).jar")
    Copy-Item -LiteralPath $Agent -Destination $copy -Force
    if (-not (Test-CubismNormalFile $copy)) { throw 'Temporary launch helper copy was not created.' }
    return [pscustomobject]@{ Jar = $copy; Temporary = $true }
}

function Invoke-TurboismLaunchHelperVerb {
    param(
        [string]$Java,
        [string]$Jar,
        [string]$TurboismHome,
        [string]$UpdateWork,
        [string]$Verb,
        [string]$LaunchToken
    )
    # The helper prints diagnostics (for example NOTHING: ... / LAUNCH_RELEASED) on its own stdout.
    # Every byte of that output is routed to the host stream here, so the function returns exactly one
    # integer: a diagnostic line must never turn the launch/exit code into an array.
    $helperOutput = @()
    $exitCode = $null
    $previousErrorPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        # Fail closed: a native helper that never actually starts (missing or unexecutable java) must
        # not inherit a previous launch's allowed exit code such as 10 from $LASTEXITCODE.
        $global:LASTEXITCODE = $null
        $helperOutput = & $Java '-cp' $Jar 'dev.turboism.update.FrameworkUpdateHelper' `
            '--root' $TurboismHome '--work' $UpdateWork $Verb "$PID" '--launch-token' $LaunchToken 2>&1
        $exitCode = $global:LASTEXITCODE
    }
    catch {
        # The helper process never started at all: report it and use a non-launchable code.
        $helperOutput = @('helper launch failed: ' + $_.Exception.Message)
        $exitCode = 127
    }
    finally { $ErrorActionPreference = $previousErrorPreference }
    foreach ($line in @($helperOutput)) {
        if ($null -ne $line) { Write-Host ("[turboism-helper] " + [string]$line) }
    }
    # No native exit code means the helper never reported a verdict: fail closed instead of
    # letting a null value collapse into the accepted code 0.
    if ($null -eq $exitCode) { $exitCode = 1 }
    try { $exitCode = [int]$exitCode } catch { $exitCode = 1 }
    $global:LASTEXITCODE = $exitCode
    return $exitCode
}

function Invoke-TurboismLaunchPrepare {
    param(
        [string]$Java,
        [string]$Agent,
        [string]$TurboismHome,
        [string]$UpdateWork,
        [string]$UpdateJournal,
        [string]$UpdatePending,
        [string]$LaunchToken
    )
    $helper = Resolve-TurboismLaunchHelper `
        -TurboismHome $TurboismHome -Agent $Agent -UpdateJournal $UpdateJournal -UpdatePending $UpdatePending
    try {
        return Invoke-TurboismLaunchHelperVerb `
            -Java $Java -Jar $helper.Jar -TurboismHome $TurboismHome -UpdateWork $UpdateWork `
            -Verb '--prepare-launch' -LaunchToken $LaunchToken
    }
    finally {
        # Only the per-launch temporary copy is removed never a retained helper that may still be running.
        if ($helper.Temporary -and (Test-CubismNormalFile $helper.Jar)) {
            Remove-Item -LiteralPath $helper.Jar -Force -ErrorAction SilentlyContinue
        }
    }
}

function Invoke-TurboismLaunchRelease {
    param(
        [string]$Java,
        [string]$Agent,
        [string]$TurboismHome,
        [string]$UpdateWork,
        [string]$UpdateJournal,
        [string]$UpdatePending,
        [string]$LaunchToken
    )
    # Release uses its own independent helper copy (retained when recovery is still pending); it never
    # overwrites a running helper-runner.
    $helper = Resolve-TurboismLaunchHelper `
        -TurboismHome $TurboismHome -Agent $Agent -UpdateJournal $UpdateJournal -UpdatePending $UpdatePending
    try {
        return Invoke-TurboismLaunchHelperVerb `
            -Java $Java -Jar $helper.Jar -TurboismHome $TurboismHome -UpdateWork $UpdateWork `
            -Verb '--release-launch' -LaunchToken $LaunchToken
    }
    finally {
        if ($helper.Temporary -and (Test-CubismNormalFile $helper.Jar)) {
            Remove-Item -LiteralPath $helper.Jar -Force -ErrorAction SilentlyContinue
        }
    }
}

function Invoke-TurboismManagedLaunch {
    param(
        [string]$Java,
        [string]$Agent,
        [string]$TurboismHome,
        [string]$UpdateWork,
        [string]$UpdateJournal,
        [string]$UpdatePending,
        [bool]$LaunchPrepared,
        [string]$LaunchToken,
        [scriptblock]$LaunchAction
    )
    # Shared launch/release orchestration so tests can drive the real control flow with mock callbacks.
    # The LaunchAction performs Graal resolution, ProbeOnly exit, and the real BAT invocation; the
    # child-started flag is reset here for THIS launch (never a stale value from a prior invocation).
    if ($null -eq $LaunchAction) { throw 'Invoke-TurboismManagedLaunch requires -LaunchAction' }
    # Reset for THIS launch before the action can resolve Graal or touch a BAT, so a stale value from a
    # previous launch can never be misread as "a child of this launch may still be alive".
    $script:CubismManagedLaunchChildStarted = $false
    $childMayBeAlive = $false
    $exitCode = 1
    try {
        $actionOutput = @(& $LaunchAction)
        # Only the action's exit verdict matters; any stray pipeline output must not corrupt it.
        $exitCode = if ($actionOutput.Count -eq 0) { 0 } else { [int]$actionOutput[$actionOutput.Count - 1] }
    }
    catch {
        # Keep our LAUNCHING lease when a child may still be alive; release only when we provably never started one.
        $childMayBeAlive = $script:CubismManagedLaunchChildStarted
        throw
    }
    finally {
        if ($LaunchPrepared -and -not $childMayBeAlive) {
            # A failed release must never replace the caller's original exception/exit verdict; the entry
            # then stays LAUNCHING and recovery handles it conservatively.
            try {
                $releaseExit = Invoke-TurboismLaunchRelease `
                    -Java $Java -Agent $Agent -TurboismHome $TurboismHome -UpdateWork $UpdateWork `
                    -UpdateJournal $UpdateJournal -UpdatePending $UpdatePending -LaunchToken $LaunchToken
                if ($releaseExit -ne 10 -and $releaseExit -ne 0) {
                    Write-Warning "Launch lease release was not completed (exit $releaseExit); the entry will be recovered conservatively."
                }
            }
            catch {
                Write-Warning ("Launch lease release failed: " + $_.Exception.Message +
                    ". The entry will be recovered conservatively.")
            }
        }
    }
    return $exitCode
}

$script:TurboismBootstrapDirectoryName = "bootstrap"
$script:TurboismStateDirectoryName = "state"
$script:TurboismRuntimeStateDirectoryName = "runtime"
$script:TurboismUpdateStateDirectoryName = "update"

function Remove-TurboismDirectoryTreeSafely {
    param([Parameter(Mandatory = $true)][string]$Path)
    # Walks directories explicitly to refuse deleting or traversing Windows junctions.
    $rootItem = Get-Item -LiteralPath $Path -Force -ErrorAction SilentlyContinue
    if ($null -eq $rootItem) { return }
    if (-not $rootItem.PSIsContainer -or (($rootItem.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0)) {
        throw "Refusing to remove non-directory or reparse point: $Path"
    }
    foreach ($entry in @(Get-ChildItem -LiteralPath $Path -Force)) {
        if (($entry.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
            throw "Refusing to traverse or remove reparse point: $($entry.FullName)"
        }
        if ($entry.PSIsContainer) {
            Remove-TurboismDirectoryTreeSafely -Path $entry.FullName
        }
        else {
            if (($entry.Attributes -band [System.IO.FileAttributes]::ReadOnly) -ne 0) {
                $entry.Attributes = $entry.Attributes -band (-bnot [System.IO.FileAttributes]::ReadOnly)
            }
            [System.IO.File]::Delete($entry.FullName)
        }
    }
    if (($rootItem.Attributes -band [System.IO.FileAttributes]::ReadOnly) -ne 0) {
        $rootItem.Attributes = $rootItem.Attributes -band (-bnot [System.IO.FileAttributes]::ReadOnly)
    }
    [System.IO.Directory]::Delete($Path, $false)
}

function Clear-TurboismFrameworkUpdateState {
    param([Parameter(Mandatory = $true)][string]$TurboismHome)
    # Purges obsolete bootstrap documents and update journals after full-payload replacement.
    if (-not (Test-CubismNormalDirectory $TurboismHome)) {
        throw "Turboism home is not a normal directory: $TurboismHome"
    }
    $bootstrapDir = Join-Path $TurboismHome $script:TurboismBootstrapDirectoryName
    Remove-TurboismDirectoryTreeSafely -Path $bootstrapDir

    $stateDir = Join-Path $TurboismHome $script:TurboismStateDirectoryName
    $stateItem = Get-Item -LiteralPath $stateDir -Force -ErrorAction SilentlyContinue
    if ($null -eq $stateItem) { return }
    if (-not (Test-CubismNormalDirectory $stateDir)) {
        throw "Turboism state path is not a normal directory: $stateDir"
    }
    $runtimeDir = Join-Path $stateDir $script:TurboismRuntimeStateDirectoryName
    $runtimeItem = Get-Item -LiteralPath $runtimeDir -Force -ErrorAction SilentlyContinue
    if ($null -eq $runtimeItem) { return }
    if (-not (Test-CubismNormalDirectory $runtimeDir)) {
        throw "Turboism runtime state path is not a normal directory: $runtimeDir"
    }
    $updateDir = Join-Path $runtimeDir $script:TurboismUpdateStateDirectoryName
    Remove-TurboismDirectoryTreeSafely -Path $updateDir
}

function Get-CubismLauncherPreferencesPath {
    param([Parameter(Mandatory = $true)][string]$TurboismHome)
    return Join-Path $TurboismHome $script:CubismLauncherPreferencesFileName
}

function Read-CubismLauncherPreferences {
    param([Parameter(Mandatory = $true)][string]$TurboismHome)
    # Loads persisted launcher UI preferences; invalid files degrade to safe defaults.
    $result = [pscustomobject]@{
        Exists = $false
        Valid = $true
        RememberSelection = $true
        SkipUi = $false
        SelectedRoot = ""
        Variant = "normal"
        Error = ""
    }
    $prefPath = Get-CubismLauncherPreferencesPath -TurboismHome $TurboismHome
    try { $item = Get-Item -LiteralPath $prefPath -Force -ErrorAction Stop }
    catch [System.Management.Automation.ItemNotFoundException] { return $result }
    catch {
        $result.Exists = $true; $result.Valid = $false; $result.Error = $_.Exception.Message; return $result
    }
    $result.Exists = $true
    try {
        if (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) { throw "preferences file is a reparse point" }
        if ($item.PSIsContainer -or -not [System.IO.File]::Exists($prefPath)) { throw "preferences file is not regular" }
        if ([int64]$item.Length -gt $script:CubismLauncherPreferencesMaxBytes) { throw "preferences file exceeds size limit" }
        $bytes = [System.IO.File]::ReadAllBytes($prefPath)
        if ($bytes.Length -gt $script:CubismLauncherPreferencesMaxBytes) { throw "preferences file exceeds size limit" }
        $doc = [System.Text.Encoding]::UTF8.GetString($bytes) | ConvertFrom-Json -ErrorAction Stop
        if ($null -eq $doc -or $doc -isnot [pscustomobject]) { throw "preferences JSON is empty" }
        $keys = @($doc.PSObject.Properties.Name)
        $required = @("format", "schemaVersion", "rememberSelection", "skipUi", "selectedRoot")
        $allowed = @($required + "variant")
        if (@($required | Where-Object { $keys -notcontains $_ }).Count -gt 0 -or
            @($keys | Where-Object { $allowed -notcontains $_ }).Count -gt 0) {
            throw "unknown or missing preferences fields"
        }
        if ($doc.format -ne $script:CubismLauncherPreferencesFormat) { throw "unsupported preferences format" }
        if (($doc.schemaVersion -isnot [int]) -and ($doc.schemaVersion -isnot [long])) { throw "unsupported preferences schema" }
        if ([int64]$doc.schemaVersion -ne $script:CubismLauncherPreferencesSchemaVersion) { throw "unsupported preferences schema" }
        if ($doc.rememberSelection -isnot [bool] -or $doc.skipUi -isnot [bool] -or $doc.selectedRoot -isnot [string]) {
            throw "invalid preferences value types"
        }
        if ($doc.selectedRoot.Length -gt $script:CubismMaxStateFieldLength) { throw "selectedRoot exceeds length limit" }
        $selectedRoot = ""
        if (-not [string]::IsNullOrWhiteSpace($doc.selectedRoot)) {
            $canonical = ConvertTo-CubismCanonicalRoot $doc.selectedRoot
            if ($null -eq $canonical) { throw "selectedRoot is invalid" }
            $selectedRoot = $canonical
        }
        $variant = "normal"
        if ($keys -contains "variant") {
            if ($doc.variant -isnot [string] -or $script:CubismLauncherSupportedVariants -notcontains $doc.variant) {
                throw "invalid launcher variant"
            }
            $variant = [string]$doc.variant
        }
        $remember = [bool]$doc.rememberSelection
        $skipUi = if ($remember -and -not [string]::IsNullOrWhiteSpace($selectedRoot)) { [bool]$doc.skipUi } else { $false }
        $result.RememberSelection = $remember
        $result.SkipUi = $skipUi
        $result.SelectedRoot = if ($remember) { $selectedRoot } else { "" }
        $result.Variant = $variant
        return $result
    }
    catch {
        $result.Valid = $false
        $result.Error = $_.Exception.Message
        return $result
    }
}

function Write-CubismLauncherPreferences {
    param(
        [Parameter(Mandatory = $true)][string]$TurboismHome,
        [string]$SelectedRoot = "",
        [bool]$RememberSelection = $true,
        [bool]$SkipUi = $false,
        [string]$Variant = "normal"
    )
    # Persists launcher UI preferences atomically beside cubism-installations.json.
    if (-not (Test-CubismNormalDirectory $TurboismHome)) {
        throw "Turboism home does not exist: $TurboismHome"
    }
    if ($script:CubismLauncherSupportedVariants -notcontains $Variant) {
        throw "invalid launcher variant: $Variant"
    }
    $canonicalRoot = ""
    if ($RememberSelection -and -not [string]::IsNullOrWhiteSpace($SelectedRoot)) {
        $canonicalRoot = ConvertTo-CubismCanonicalRoot $SelectedRoot
        if ($null -eq $canonicalRoot -or $canonicalRoot.Length -gt $script:CubismMaxStateFieldLength) {
            throw "invalid selectedRoot"
        }
    }
    $effectiveSkipUi = [bool]($RememberSelection -and $SkipUi -and -not [string]::IsNullOrWhiteSpace($canonicalRoot))
    $doc = [ordered]@{
        format = $script:CubismLauncherPreferencesFormat
        schemaVersion = $script:CubismLauncherPreferencesSchemaVersion
        rememberSelection = [bool]$RememberSelection
        skipUi = $effectiveSkipUi
        selectedRoot = $canonicalRoot
        variant = $Variant
    }
    $text = $doc | ConvertTo-Json -Depth 4 -Compress
    $encoding = New-Object System.Text.UTF8Encoding($false)
    if ($encoding.GetByteCount($text) -gt $script:CubismLauncherPreferencesMaxBytes) {
        throw "preferences JSON exceeds $($script:CubismLauncherPreferencesMaxBytes) bytes"
    }
    $prefPath = Get-CubismLauncherPreferencesPath -TurboismHome $TurboismHome
    $temporary = "$prefPath.$PID.$([guid]::NewGuid().ToString('N')).tmp"
    try {
        [System.IO.File]::WriteAllText($temporary, $text, $encoding)
        if (Test-Path -LiteralPath $prefPath -PathType Leaf) {
            $target = Get-Item -LiteralPath $prefPath -Force -ErrorAction Stop
            if (($target.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
                throw "preferences file is a reparse point"
            }
            Invoke-CubismAtomicFileReplace -Source $temporary -Destination $prefPath
        }
        else {
            [System.IO.File]::Move($temporary, $prefPath)
        }
    }
    finally {
        if (Test-Path -LiteralPath $temporary -PathType Leaf) {
            Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue
        }
    }
}

function Resolve-CubismRememberedCandidate {
    param(
        [object[]]$Candidates = @(),
        [object]$Preferences = $null
    )
    if ($null -eq $Preferences -or -not $Preferences.Valid -or -not $Preferences.RememberSelection) { return $null }
    if ([string]::IsNullOrWhiteSpace($Preferences.SelectedRoot)) { return $null }
    $targetKey = Get-CubismRootKey $Preferences.SelectedRoot
    if ($null -eq $targetKey) { return $null }
    foreach ($candidate in @($Candidates)) {
        if ($null -ne $candidate -and $candidate.Key -eq $targetKey) { return $candidate }
    }
    return $null
}

function Get-CubismProjectVersionPinsPath {
    param([Parameter(Mandatory = $true)][string]$TurboismHome)
    return Join-Path (Join-Path (Join-Path $TurboismHome "state") "runtime") $script:CubismProjectPinsFileName
}

function ConvertTo-CubismCanonicalProjectPath {
    param([string]$Path)
    if ([string]::IsNullOrWhiteSpace($Path)) { return $null }
    $trimmed = $Path.Trim()
    if ($trimmed.Length -ge 2 -and $trimmed.StartsWith('"') -and $trimmed.EndsWith('"')) {
        $trimmed = $trimmed.Substring(1, $trimmed.Length - 2).Trim()
    }
    if ([string]::IsNullOrWhiteSpace($trimmed)) { return $null }
    try {
        $full = [System.IO.Path]::GetFullPath($trimmed)
        if (Test-Path -LiteralPath $full) {
            $full = (Get-Item -LiteralPath $full -Force -ErrorAction Stop).FullName
        }
        $pathRoot = [System.IO.Path]::GetPathRoot($full)
        if (-not [string]::IsNullOrWhiteSpace($pathRoot) -and $full.Length -gt $pathRoot.Length) {
            $full = $full.TrimEnd('\', '/')
        }
        return $full
    }
    catch { return $null }
}

function Get-CubismPathKey {
    param([string]$Path)
    $canonical = ConvertTo-CubismCanonicalProjectPath $Path
    if ($null -eq $canonical) { return $null }
    return $canonical.ToUpperInvariant()
}

function Test-CubismProjectFileExtension {
    param([string]$Path)
    if ([string]::IsNullOrWhiteSpace($Path)) { return $false }
    try {
        $ext = [System.IO.Path]::GetExtension($Path)
        if ([string]::IsNullOrWhiteSpace($ext)) { return $false }
        return ($script:CubismProjectSupportedExtensions -contains $ext.ToLowerInvariant())
    }
    catch { return $false }
}

function Resolve-CubismTargetProjectPath {
    param(
        [string]$ProjectPath = "",
        [string[]]$CubismArguments = @()
    )
    # Extracts and canonicalizes the first valid existing .cmo3 or .can3 file path.
    $candidates = New-Object System.Collections.Generic.List[string]
    if (-not [string]::IsNullOrWhiteSpace($ProjectPath)) {
        [void]$candidates.Add($ProjectPath)
    }
    foreach ($arg in @($CubismArguments)) {
        if ([string]::IsNullOrWhiteSpace($arg)) { continue }
        $trimmed = $arg.Trim()
        if ($trimmed.StartsWith('-') -or $trimmed.StartsWith('/')) { continue }
        [void]$candidates.Add($trimmed)
    }
    foreach ($raw in $candidates) {
        $cleaned = $raw.Trim()
        if ($cleaned.Length -ge 2 -and $cleaned.StartsWith('"') -and $cleaned.EndsWith('"')) {
            $cleaned = $cleaned.Substring(1, $cleaned.Length - 2).Trim()
        }
        if (-not (Test-CubismProjectFileExtension $cleaned)) { continue }
        if (-not (Test-Path -LiteralPath $cleaned -PathType Leaf)) { continue }
        $canonical = ConvertTo-CubismCanonicalProjectPath $cleaned
        if (-not [string]::IsNullOrWhiteSpace($canonical)) {
            return $canonical
        }
    }
    return $null
}

function ConvertTo-CubismNormalizedVersion {
    param([string]$VersionText)
    if ([string]::IsNullOrWhiteSpace($VersionText)) { return $null }
    $match = [regex]::Match($VersionText.Trim(), '^([0-9]+(?:\.[0-9]+){1,3})')
    if (-not $match.Success) { return $null }
    $parts = @($match.Groups[1].Value.Split('.') | ForEach-Object { [int]$_ })
    while ($parts.Count -lt 4) { $parts += 0 }
    try { return [version]::new($parts[0], $parts[1], $parts[2], $parts[3]) }
    catch { return $null }
}

function Compare-CubismVersion {
    param(
        [string]$Left,
        [string]$Right
    )
    $leftVer = ConvertTo-CubismNormalizedVersion $Left
    $rightVer = ConvertTo-CubismNormalizedVersion $Right
    if ($null -eq $leftVer -or $null -eq $rightVer) { return $null }
    return $leftVer.CompareTo($rightVer)
}

function Read-CubismProjectVersionPins {
    param([Parameter(Mandatory = $true)][string]$TurboismHome)
    # Loads persisted local project/directory version pins; invalid files degrade safely.
    $result = [pscustomobject]@{
        Exists = $false
        Valid = $true
        Entries = @()
        Error = ""
    }
    $pinsPath = Get-CubismProjectVersionPinsPath -TurboismHome $TurboismHome
    $stateDir = Join-Path $TurboismHome "state"
    $runtimeDir = Join-Path $stateDir "runtime"
    try {
        if ((Test-Path -LiteralPath $stateDir) -and -not (Test-CubismNormalDirectory $stateDir)) {
            throw "state directory is not a normal directory"
        }
        if ((Test-Path -LiteralPath $runtimeDir) -and -not (Test-CubismNormalDirectory $runtimeDir)) {
            throw "runtime state directory is not a normal directory"
        }
        $item = Get-Item -LiteralPath $pinsPath -Force -ErrorAction Stop
    }
    catch [System.Management.Automation.ItemNotFoundException] {
        return $result
    }
    catch {
        $result.Exists = $true
        $result.Valid = $false
        $result.Error = $_.Exception.Message
        return $result
    }
    $result.Exists = $true
    try {
        if (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) { throw "project pins file is a reparse point" }
        if ($item.PSIsContainer -or -not [System.IO.File]::Exists($pinsPath)) { throw "project pins file is not regular" }
        if ([int64]$item.Length -gt $script:CubismProjectPinsMaxBytes) { throw "project pins file exceeds size limit" }
        $bytes = [System.IO.File]::ReadAllBytes($pinsPath)
        if ($bytes.Length -gt $script:CubismProjectPinsMaxBytes) { throw "project pins file exceeds size limit" }
        $doc = [System.Text.Encoding]::UTF8.GetString($bytes) | ConvertFrom-Json -ErrorAction Stop
        if ($null -eq $doc -or $doc -isnot [pscustomobject]) { throw "project pins JSON is empty" }
        $keys = @($doc.PSObject.Properties.Name)
        $required = @("format", "schemaVersion", "entries")
        if (@($required | Where-Object { $keys -notcontains $_ }).Count -gt 0 -or
            @($keys | Where-Object { $required -notcontains $_ }).Count -gt 0) {
            throw "unknown or missing project pins fields"
        }
        if ($doc.format -ne $script:CubismProjectPinsFormat) { throw "unsupported project pins format" }
        if (($doc.schemaVersion -isnot [int]) -and ($doc.schemaVersion -isnot [long])) { throw "unsupported project pins schema" }
        if ([int64]$doc.schemaVersion -ne $script:CubismProjectPinsSchemaVersion) { throw "unsupported project pins schema" }

        $entryAllowed = @("path", "scope", "cubismRoot", "cubismVersion", "lastUsedUtc")
        $entryRequired = @("path", "scope", "cubismRoot")
        $byCompositeKey = @{}
        foreach ($rawEntry in @($doc.entries)) {
            if ($null -eq $rawEntry) { continue }
            if ($rawEntry -isnot [pscustomobject]) { throw "project pin entry is not an object" }
            $entryKeys = @($rawEntry.PSObject.Properties.Name)
            if (@($entryRequired | Where-Object { $entryKeys -notcontains $_ }).Count -gt 0 -or
                @($entryKeys | Where-Object { $entryAllowed -notcontains $_ }).Count -gt 0) {
                throw "unknown or missing project pin entry fields"
            }
            if ($rawEntry.path -isnot [string] -or $rawEntry.scope -isnot [string] -or $rawEntry.cubismRoot -isnot [string]) {
                throw "invalid project pin entry value types"
            }
            if ($rawEntry.path.Length -gt $script:CubismMaxStateFieldLength -or
                $rawEntry.cubismRoot.Length -gt $script:CubismMaxStateFieldLength) {
                throw "project pin entry field exceeds length limit"
            }
            if ($script:CubismProjectPinSupportedScopes -notcontains $rawEntry.scope) {
                throw "unsupported project pin scope"
            }
            $canonicalPath = ConvertTo-CubismCanonicalProjectPath $rawEntry.path
            $canonicalRoot = ConvertTo-CubismCanonicalRoot $rawEntry.cubismRoot
            if ([string]::IsNullOrWhiteSpace($canonicalPath) -or [string]::IsNullOrWhiteSpace($canonicalRoot)) {
                throw "invalid project pin path or cubismRoot"
            }
            $cubismVersion = ""
            if ($entryKeys -contains "cubismVersion") {
                if ($rawEntry.cubismVersion -isnot [string] -or $rawEntry.cubismVersion.Length -gt 64) {
                    throw "invalid project pin cubismVersion"
                }
                $cubismVersion = $rawEntry.cubismVersion.Trim()
            }
            $lastUsedUtc = ""
            if ($entryKeys -contains "lastUsedUtc") {
                if ($rawEntry.lastUsedUtc -is [datetime]) {
                    $lastUsedUtc = ([datetime]$rawEntry.lastUsedUtc).ToUniversalTime().ToString("o")
                }
                elseif ($rawEntry.lastUsedUtc -is [string] -and $rawEntry.lastUsedUtc.Length -le 64) {
                    $lastUsedUtc = $rawEntry.lastUsedUtc.Trim()
                }
                else {
                    throw "invalid project pin lastUsedUtc"
                }
            }
            $parsedEntry = [pscustomobject]@{
                Path = $canonicalPath
                PathKey = $canonicalPath.ToUpperInvariant()
                Scope = [string]$rawEntry.scope
                CubismRoot = $canonicalRoot
                CubismRootKey = $canonicalRoot.ToUpperInvariant()
                CubismVersion = $cubismVersion
                LastUsedUtc = $lastUsedUtc
            }
            $compositeKey = "$($parsedEntry.Scope)|$($parsedEntry.PathKey)"
            if (-not $byCompositeKey.ContainsKey($compositeKey) -or
                [string]::CompareOrdinal($parsedEntry.LastUsedUtc, $byCompositeKey[$compositeKey].LastUsedUtc) -ge 0) {
                $byCompositeKey[$compositeKey] = $parsedEntry
            }
        }
        $ordered = @($byCompositeKey.Values | Sort-Object -Descending @{Expression={ $_.LastUsedUtc }}, @{Expression={ $_.PathKey }} | Select-Object -First $script:CubismProjectPinsMaxEntries)
        $result.Entries = $ordered
        return $result
    }
    catch {
        $result.Valid = $false
        $result.Entries = @()
        $result.Error = $_.Exception.Message
        return $result
    }
}

function Write-CubismProjectVersionPins {
    param(
        [Parameter(Mandatory = $true)][string]$TurboismHome,
        [object[]]$Entries = @()
    )
    # Persists local project version pins atomically under state/runtime with LRU eviction.
    if (-not (Test-CubismNormalDirectory $TurboismHome)) {
        throw "Turboism home does not exist: $TurboismHome"
    }
    $stateDir = Join-Path $TurboismHome "state"
    $runtimeDir = Join-Path $stateDir "runtime"
    if (-not (Test-Path -LiteralPath $stateDir -PathType Container)) {
        New-Item -ItemType Directory -Path $stateDir -Force | Out-Null
    }
    if (-not (Test-CubismNormalDirectory $stateDir)) {
        throw "Turboism state path is not a normal directory: $stateDir"
    }
    if (-not (Test-Path -LiteralPath $runtimeDir -PathType Container)) {
        New-Item -ItemType Directory -Path $runtimeDir -Force | Out-Null
    }
    if (-not (Test-CubismNormalDirectory $runtimeDir)) {
        throw "Turboism runtime state path is not a normal directory: $runtimeDir"
    }

    $dedup = @{}
    foreach ($entry in @($Entries)) {
        if ($null -eq $entry) { continue }
        $scope = [string]$entry.Scope
        if ($script:CubismProjectPinSupportedScopes -notcontains $scope) {
            throw "unsupported project pin scope: $scope"
        }
        $canonicalPath = ConvertTo-CubismCanonicalProjectPath ([string]$entry.Path)
        $canonicalRoot = ConvertTo-CubismCanonicalRoot ([string]$entry.CubismRoot)
        if ([string]::IsNullOrWhiteSpace($canonicalPath) -or $canonicalPath.Length -gt $script:CubismMaxStateFieldLength) {
            throw "invalid project pin path"
        }
        if ([string]::IsNullOrWhiteSpace($canonicalRoot) -or $canonicalRoot.Length -gt $script:CubismMaxStateFieldLength) {
            throw "invalid project pin cubismRoot"
        }
        $cubismVersion = if ($null -ne $entry.CubismVersion) { ([string]$entry.CubismVersion).Trim() } else { "" }
        if ($cubismVersion.Length -gt 64) { $cubismVersion = $cubismVersion.Substring(0, 64) }
        $lastUsedUtc = if ($null -ne $entry.LastUsedUtc -and -not [string]::IsNullOrWhiteSpace([string]$entry.LastUsedUtc)) {
            ([string]$entry.LastUsedUtc).Trim()
        }
        else {
            [DateTime]::UtcNow.ToString("o")
        }
        $compositeKey = "$scope|$($canonicalPath.ToUpperInvariant())"
        $record = [ordered]@{
            path = $canonicalPath
            scope = $scope
            cubismRoot = $canonicalRoot
            cubismVersion = $cubismVersion
            lastUsedUtc = $lastUsedUtc
        }
        if (-not $dedup.ContainsKey($compositeKey) -or
            [string]::CompareOrdinal($record.lastUsedUtc, $dedup[$compositeKey].lastUsedUtc) -ge 0) {
            $dedup[$compositeKey] = $record
        }
    }

    $sortedList = New-Object System.Collections.Generic.List[object]
    foreach ($rec in @($dedup.Values | Sort-Object -Descending @{Expression={ $_.lastUsedUtc }}, @{Expression={ $_.path.ToUpperInvariant() }} | Select-Object -First $script:CubismProjectPinsMaxEntries)) {
        [void]$sortedList.Add($rec)
    }

    $encoding = New-Object System.Text.UTF8Encoding($false)
    $text = ""
    while ($true) {
        $doc = [ordered]@{
            format = $script:CubismProjectPinsFormat
            schemaVersion = $script:CubismProjectPinsSchemaVersion
            entries = @($sortedList.ToArray())
        }
        $text = $doc | ConvertTo-Json -Depth 4 -Compress
        if ($encoding.GetByteCount($text) -le $script:CubismProjectPinsMaxBytes) { break }
        if ($sortedList.Count -le 1) {
            throw "project pins JSON exceeds $($script:CubismProjectPinsMaxBytes) bytes"
        }
        $sortedList.RemoveAt($sortedList.Count - 1)
    }

    $pinsPath = Get-CubismProjectVersionPinsPath -TurboismHome $TurboismHome
    $temporary = "$pinsPath.$PID.$([guid]::NewGuid().ToString('N')).tmp"
    try {
        [System.IO.File]::WriteAllText($temporary, $text, $encoding)
        if (Test-Path -LiteralPath $pinsPath -PathType Leaf) {
            $target = Get-Item -LiteralPath $pinsPath -Force -ErrorAction Stop
            if (($target.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
                throw "project pins file is a reparse point"
            }
            Invoke-CubismAtomicFileReplace -Source $temporary -Destination $pinsPath
        }
        else {
            [System.IO.File]::Move($temporary, $pinsPath)
        }
    }
    finally {
        if (Test-Path -LiteralPath $temporary -PathType Leaf) {
            Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue
        }
    }
}

function Set-CubismProjectVersionPin {
    param(
        [Parameter(Mandatory = $true)][string]$TurboismHome,
        [Parameter(Mandatory = $true)][string]$TargetPath,
        [ValidateSet("file", "directory")]
        [string]$Scope = "file",
        [Parameter(Mandatory = $true)][string]$CubismRoot,
        [string]$CubismVersion = "",
        [string]$LastUsedUtc = ""
    )
    $existing = Read-CubismProjectVersionPins -TurboismHome $TurboismHome
    $entries = New-Object System.Collections.Generic.List[object]
    if ($existing.Valid) {
        foreach ($entry in @($existing.Entries)) {
            [void]$entries.Add($entry)
        }
    }
    $resolvedTarget = $TargetPath
    if ($Scope -eq "directory" -and (Test-Path -LiteralPath $resolvedTarget -PathType Leaf)) {
        $resolvedTarget = Split-Path -Parent $resolvedTarget
    }
    $canonicalTarget = ConvertTo-CubismCanonicalProjectPath $resolvedTarget
    $canonicalRoot = ConvertTo-CubismCanonicalRoot $CubismRoot
    if ([string]::IsNullOrWhiteSpace($canonicalTarget)) { throw "invalid project pin target path: $TargetPath" }
    if ([string]::IsNullOrWhiteSpace($canonicalRoot)) { throw "invalid project pin cubismRoot: $CubismRoot" }
    $timestamp = if (-not [string]::IsNullOrWhiteSpace($LastUsedUtc)) { $LastUsedUtc } else { [DateTime]::UtcNow.ToString("o") }

    $targetKey = $canonicalTarget.ToUpperInvariant()
    $filtered = @($entries | Where-Object { -not ($_.Scope -eq $Scope -and $_.PathKey -eq $targetKey) })
    $updated = New-Object System.Collections.Generic.List[object]
    foreach ($item in $filtered) { [void]$updated.Add($item) }
    [void]$updated.Add([pscustomobject]@{
        Path = $canonicalTarget
        PathKey = $targetKey
        Scope = $Scope
        CubismRoot = $canonicalRoot
        CubismRootKey = $canonicalRoot.ToUpperInvariant()
        CubismVersion = $CubismVersion
        LastUsedUtc = $timestamp
    })
    Write-CubismProjectVersionPins -TurboismHome $TurboismHome -Entries $updated.ToArray()
}

function Resolve-CubismProjectVersionPin {
    param(
        [string]$ProjectPath = "",
        [object]$Pins = $null,
        [object[]]$Candidates = @()
    )
    # Resolves file-level pin first, then nearest ancestor directory pin.
    if ([string]::IsNullOrWhiteSpace($ProjectPath)) { return $null }
    if ($null -eq $Pins -or -not $Pins.Valid -or @($Pins.Entries).Count -eq 0) { return $null }
    $canonicalProject = ConvertTo-CubismCanonicalProjectPath $ProjectPath
    if ([string]::IsNullOrWhiteSpace($canonicalProject)) { return $null }
    $fileKey = $canonicalProject.ToUpperInvariant()

    $matchedEntry = $null
    foreach ($entry in @($Pins.Entries)) {
        if ($entry.Scope -eq "file" -and $entry.PathKey -eq $fileKey) {
            $matchedEntry = $entry
            break
        }
    }
    if ($null -eq $matchedEntry) {
        $dirLookup = @{}
        foreach ($entry in @($Pins.Entries)) {
            if ($entry.Scope -eq "directory" -and -not $dirLookup.ContainsKey($entry.PathKey)) {
                $dirLookup[$entry.PathKey] = $entry
            }
        }
        if ($dirLookup.Count -gt 0) {
            $currentDir = Split-Path -Parent $canonicalProject
            $previousDir = ""
            while (-not [string]::IsNullOrWhiteSpace($currentDir) -and $currentDir -ne $previousDir) {
                $dirKey = Get-CubismPathKey $currentDir
                if (-not [string]::IsNullOrWhiteSpace($dirKey) -and $dirLookup.ContainsKey($dirKey)) {
                    $matchedEntry = $dirLookup[$dirKey]
                    break
                }
                $previousDir = $currentDir
                $currentDir = Split-Path -Parent $currentDir
            }
        }
    }
    if ($null -eq $matchedEntry) { return $null }

    $matchedCandidate = $null
    $targetRootKey = Get-CubismRootKey $matchedEntry.CubismRoot
    if (-not [string]::IsNullOrWhiteSpace($targetRootKey)) {
        foreach ($candidate in @($Candidates)) {
            if ($null -ne $candidate -and $candidate.Key -eq $targetRootKey) {
                $matchedCandidate = $candidate
                break
            }
        }
    }
    $pinnedVersion = if ($null -ne $matchedCandidate -and -not [string]::IsNullOrWhiteSpace($matchedCandidate.Version)) {
        [string]$matchedCandidate.Version
    }
    else {
        [string]$matchedEntry.CubismVersion
    }
    return [pscustomobject]@{
        Matched = $true
        Entry = $matchedEntry
        Scope = $matchedEntry.Scope
        MatchedPath = $matchedEntry.Path
        Candidate = $matchedCandidate
        IsMissing = ($null -eq $matchedCandidate)
        PinnedVersion = $pinnedVersion
    }
}

function Test-CubismVersionUpgrade {
    param(
        [object]$TargetCandidate = $null,
        [object]$PinResolution = $null
    )
    if ($null -eq $TargetCandidate -or $null -eq $PinResolution -or -not $PinResolution.Matched) { return $false }
    if ([string]::IsNullOrWhiteSpace($TargetCandidate.Version) -or [string]::IsNullOrWhiteSpace($PinResolution.PinnedVersion)) {
        return $false
    }
    $comparison = Compare-CubismVersion -Left $TargetCandidate.Version -Right $PinResolution.PinnedVersion
    return ($null -ne $comparison -and $comparison -gt 0)
}

function Test-CubismBatPathsWritable {
    param([string[]]$Paths = @())
    # Probes write access on existing target BAT files and directories to avoid unnecessary UAC prompts.
    foreach ($batPath in @($Paths)) {
        if ([string]::IsNullOrWhiteSpace($batPath)) { continue }
        $parentDir = Split-Path -Parent $batPath
        if (-not (Test-Path -LiteralPath $batPath)) { continue }
        if (-not (Test-CubismNormalDirectory $parentDir) -or -not (Test-CubismNormalFile $batPath)) {
            continue
        }
        $probeFile = Join-Path $parentDir (".turboism-access-probe.$PID." + [guid]::NewGuid().ToString("N") + ".tmp")
        $batStream = $null
        try {
            $batStream = [System.IO.File]::Open($batPath, [System.IO.FileMode]::Open, [System.IO.FileAccess]::ReadWrite, [System.IO.FileShare]::Read)
            $batStream.Dispose()
            $batStream = $null
            [System.IO.File]::WriteAllBytes($probeFile, [byte[]]@())
            [System.IO.File]::Delete($probeFile)
        }
        catch {
            return $false
        }
        finally {
            if ($null -ne $batStream) { $batStream.Dispose() }
            if (Test-Path -LiteralPath $probeFile -PathType Leaf) {
                Remove-Item -LiteralPath $probeFile -Force -ErrorAction SilentlyContinue
            }
        }
    }
    return $true
}

function Read-CubismRejectedDiscoveryCache {
    param([Parameter(Mandatory = $true)][string]$TurboismHome)
    # Caches rejected discovery stamps under state/runtime to avoid re-spawning JVM probes on every launch.
    $entries = @{}
    $cachePath = Join-Path $TurboismHome $script:CubismRejectedCacheRelativePath
    if (-not (Test-CubismNormalFile $cachePath)) { return $entries }
    try {
        $item = Get-Item -LiteralPath $cachePath -Force -ErrorAction Stop
        if ([int64]$item.Length -gt $script:CubismRejectedCacheMaxBytes) { return $entries }
        $doc = [System.IO.File]::ReadAllText($cachePath, [System.Text.Encoding]::UTF8) | ConvertFrom-Json -ErrorAction Stop
        if ($null -eq $doc -or $null -eq $doc.entries) { return $entries }
        foreach ($entry in @($doc.entries)) {
            if ($null -ne $entry -and $entry.key -is [string] -and $entry.agentStamp -is [string] -and
                $entry.appStamp -is [string] -and $entry.javaStamp -is [string]) {
                $entries[$entry.key] = $entry
            }
        }
    }
    catch { }
    return $entries
}

function Write-CubismRejectedDiscoveryCache {
    param(
        [Parameter(Mandatory = $true)][string]$TurboismHome,
        [hashtable]$Entries
    )
    $cachePath = Join-Path $TurboismHome $script:CubismRejectedCacheRelativePath
    $parentDir = Split-Path -Parent $cachePath
    try {
        if (-not (Test-Path -LiteralPath $parentDir -PathType Container)) {
            New-Item -ItemType Directory -Path $parentDir -Force | Out-Null
        }
        if (-not (Test-CubismNormalDirectory $parentDir)) { return }
        $list = @($Entries.Values | Select-Object -First $script:CubismMaxRoots | ForEach-Object {
            [ordered]@{
                key = [string]$_.key
                agentStamp = [string]$_.agentStamp
                appStamp = [string]$_.appStamp
                javaStamp = [string]$_.javaStamp
            }
        })
        $text = ([ordered]@{ schemaVersion = 1; entries = $list }) | ConvertTo-Json -Depth 4 -Compress
        $encoding = New-Object System.Text.UTF8Encoding($false)
        if ($encoding.GetByteCount($text) -gt $script:CubismRejectedCacheMaxBytes) { return }
        $temporary = "$cachePath.$PID.$([guid]::NewGuid().ToString('N')).tmp"
        try {
            [System.IO.File]::WriteAllText($temporary, $text, $encoding)
            if (Test-Path -LiteralPath $cachePath -PathType Leaf) {
                Invoke-CubismAtomicFileReplace -Source $temporary -Destination $cachePath
            }
            else {
                [System.IO.File]::Move($temporary, $cachePath)
            }
        }
        finally {
            if (Test-Path -LiteralPath $temporary -PathType Leaf) {
                Remove-Item -LiteralPath $temporary -Force -ErrorAction SilentlyContinue
            }
        }
    }
    catch { }
}

function Sync-CubismDiscoveredInstallations {
    param(
        [Parameter(Mandatory = $true)][string]$TurboismHome,
        [Parameter(Mandatory = $true)][string]$StatePath,
        [object]$State = $null,
        [long]$OwnerHwnd = 0,
        [scriptblock]$DiscoveryRootsResolver = $null,
        [scriptblock]$BatWritableChecker = $null,
        [scriptblock]$BatIntegrator = $null,
        [scriptblock]$ShortcutSyncer = $null
    )
    # Discovers newly installed supported Cubism roots and syncs active integrations.
    if ($null -eq $State) { $State = Read-CubismInstallationState -StatePath $StatePath }
    $result = [pscustomobject]@{
        State = $State
        AddedCandidates = @()
        BatSyncAttempted = $false
        BatSyncElevated = $false
        BatSyncExitCode = 0
        ShortcutSynced = $false
        SyncError = ""
    }
    if ($State.Exists -and -not $State.Valid) { return $result }

    $knownKeys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    $savedRoots = New-Object System.Collections.Generic.List[string]
    foreach ($entry in @($State.Installations)) {
        $key = Get-CubismRootKey $entry.Root
        if ($null -ne $key -and $knownKeys.Add($key)) { [void]$savedRoots.Add($entry.Root) }
    }

    $discoveredRoots = if ($null -ne $DiscoveryRootsResolver) {
        @(& $DiscoveryRootsResolver @($savedRoots))
    } else {
        @(Get-CubismDiscoveryRoots -SavedRoots @($savedRoots))
    }

    $agentPath = Join-Path $TurboismHome "turboism-agent.jar"
    $agentStamp = ""
    if (Test-CubismNormalFile $agentPath) {
        try { $agentStamp = Get-CubismFileStamp $agentPath } catch { $agentStamp = "" }
    }
    $rejectedCache = Read-CubismRejectedDiscoveryCache -TurboismHome $TurboismHome
    $rejectedCacheDirty = $false

    $newSupported = [System.Collections.Generic.List[object]]::new()
    $seenNewKeys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
    foreach ($root in $discoveredRoots) {
        if ([string]::IsNullOrWhiteSpace($root)) { continue }
        $key = Get-CubismRootKey $root
        if ($null -eq $key -or $knownKeys.Contains($key) -or -not $seenNewKeys.Add($key)) { continue }
        $canonicalRoot = ConvertTo-CubismCanonicalRoot $root
        $appStamp = ""
        $javaStamp = ""
        if (-not [string]::IsNullOrWhiteSpace($canonicalRoot) -and -not [string]::IsNullOrWhiteSpace($agentStamp) -and $null -eq $script:CubismArtifactVersionResolver) {
            $appJar = Join-Path $canonicalRoot "app\lib\Live2D_Cubism.jar"
            $javaExe = Join-Path $canonicalRoot "app\jre\bin\java.exe"
            if ((Test-CubismNormalFile $appJar) -and (Test-CubismNormalFile $javaExe)) {
                try {
                    $appStamp = Get-CubismFileStamp $appJar
                    $javaStamp = Get-CubismFileStamp $javaExe
                    if ($rejectedCache.ContainsKey($key)) {
                        $cached = $rejectedCache[$key]
                        if ($cached.agentStamp -ceq $agentStamp -and $cached.appStamp -ceq $appStamp -and $cached.javaStamp -ceq $javaStamp) {
                            continue
                        }
                    }
                }
                catch { }
            }
        }
        $candidate = New-CubismInstallationCandidate -Root $root -Source "discovery" -TurboismHome $TurboismHome
        if ($candidate.Selectable -and -not [string]::IsNullOrWhiteSpace($candidate.Version)) {
            $candidate.Selected = $true
            [void]$newSupported.Add($candidate)
            if ($rejectedCache.ContainsKey($key)) {
                $rejectedCache.Remove($key)
                $rejectedCacheDirty = $true
            }
        }
        elseif (-not [string]::IsNullOrWhiteSpace($agentStamp) -and -not [string]::IsNullOrWhiteSpace($appStamp) -and -not [string]::IsNullOrWhiteSpace($javaStamp) -and $null -eq $script:CubismArtifactVersionResolver) {
            $rejectedCache[$key] = [pscustomobject]@{
                key = $key; agentStamp = $agentStamp; appStamp = $appStamp; javaStamp = $javaStamp
            }
            $rejectedCacheDirty = $true
        }
    }

    if ($rejectedCacheDirty) {
        Write-CubismRejectedDiscoveryCache -TurboismHome $TurboismHome -Entries $rejectedCache
    }

    if ($newSupported.Count -eq 0) { return $result }

    $mergedCandidates = [System.Collections.Generic.List[object]]::new()
    foreach ($entry in @($State.Installations)) {
        [void]$mergedCandidates.Add([pscustomobject]@{
            CanonicalRoot = $entry.Root
            Version = [string]$entry.Version
            Selected = [bool]$entry.Selected
        })
    }
    foreach ($added in $newSupported) {
        [void]$mergedCandidates.Add($added)
    }

    try {
        Write-CubismInstallationState `
            -StatePath $StatePath `
            -Candidates @($mergedCandidates) `
            -ManagedShortcuts @($State.ManagedShortcuts) `
            -ManagedShortcutHashes @($State.ManagedShortcutHashes) `
            -ShortcutTakeovers @($State.ShortcutTakeovers) `
            -BatIntegrations @($State.BatIntegrations) `
            -LaunchMode $State.LaunchMode
    }
    catch {
        $result.SyncError = $_.Exception.Message
        return $result
    }

    $result.AddedCandidates = @($newSupported)
    $refreshed = Read-CubismInstallationState -StatePath $StatePath
    if ($refreshed.Valid) { $result.State = $refreshed }

    $hasShortcutIntegration = ($State.ManagedShortcuts.Count -gt 0 -or $State.ShortcutTakeovers.Count -gt 0)
    if ($hasShortcutIntegration) {
        try {
            if ($null -ne $ShortcutSyncer) {
                & $ShortcutSyncer $TurboismHome $StatePath $result.State @($newSupported)
            }
            else {
                $evaluated = [System.Collections.Generic.List[object]]::new()
                foreach ($entry in @($result.State.Installations)) {
                    $c = New-CubismInstallationCandidate -Root $entry.Root -Source "managed" -TurboismHome $TurboismHome
                    $c.Selected = [bool]$entry.Selected
                    [void]$evaluated.Add($c)
                }
                [void](Invoke-CubismLaunchConfiguration `
                    -TurboismHome $TurboismHome `
                    -StatePath $StatePath `
                    -Candidates @($evaluated) `
                    -LaunchMode $result.State.LaunchMode `
                    -ExistingState $result.State)
            }
            $result.ShortcutSynced = $true
        }
        catch {
            $result.SyncError = $_.Exception.Message
        }
    }

    $hasBatIntegration = ($State.BatIntegrations.Count -gt 0)
    if ($hasBatIntegration) {
        $integratedPaths = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
        foreach ($record in @($State.BatIntegrations)) {
            if (-not [string]::IsNullOrWhiteSpace($record.Path)) {
                [void]$integratedPaths.Add([System.IO.Path]::GetFullPath($record.Path))
            }
        }
        $pendingBatPaths = [System.Collections.Generic.List[string]]::new()
        foreach ($added in $newSupported) {
            foreach ($batPath in @($added.OfficialBat, $added.D3DBat)) {
                if (-not [string]::IsNullOrWhiteSpace($batPath) -and -not $integratedPaths.Contains([System.IO.Path]::GetFullPath($batPath))) {
                    [void]$pendingBatPaths.Add($batPath)
                }
            }
        }
        if ($pendingBatPaths.Count -gt 0) {
            $result.BatSyncAttempted = $true
            $canWriteDirectly = if ($null -ne $BatWritableChecker) {
                [bool](& $BatWritableChecker @($pendingBatPaths))
            } else {
                Test-CubismBatPathsWritable -Paths @($pendingBatPaths)
            }
            if ($canWriteDirectly) {
                try {
                    $adoptedBackupPaths = [System.Collections.Generic.List[string]]::new()
                    $batIssues = [System.Collections.Generic.List[object]]::new()
                    $newBatRecords = @(Invoke-CubismBatIntegration `
                        -TurboismHome $TurboismHome `
                        -Candidates @($newSupported) `
                        -ExistingRecords @($result.State.BatIntegrations) `
                        -AdoptedBackupPaths $adoptedBackupPaths `
                        -Issues $batIssues)
                    $combinedRecords = [System.Collections.Generic.List[object]]::new()
                    $recordedKeys = New-Object System.Collections.Generic.HashSet[string]([System.StringComparer]::OrdinalIgnoreCase)
                    foreach ($rec in @($result.State.BatIntegrations)) {
                        if ($null -ne $rec -and -not [string]::IsNullOrWhiteSpace($rec.Path) -and $recordedKeys.Add([System.IO.Path]::GetFullPath($rec.Path))) {
                            [void]$combinedRecords.Add($rec)
                        }
                    }
                    foreach ($rec in $newBatRecords) {
                        if ($null -ne $rec -and -not [string]::IsNullOrWhiteSpace($rec.Path) -and $recordedKeys.Add([System.IO.Path]::GetFullPath($rec.Path))) {
                            [void]$combinedRecords.Add($rec)
                        }
                    }
                    $stateEntriesForWrite = @($result.State.Installations | ForEach-Object {
                        [pscustomobject]@{ CanonicalRoot = $_.Root; Version = [string]$_.Version; Selected = [bool]$_.Selected }
                    })
                    Write-CubismInstallationState `
                        -StatePath $StatePath `
                        -Candidates $stateEntriesForWrite `
                        -ManagedShortcuts @($result.State.ManagedShortcuts) `
                        -ManagedShortcutHashes @($result.State.ManagedShortcutHashes) `
                        -ShortcutTakeovers @($result.State.ShortcutTakeovers) `
                        -BatIntegrations @($combinedRecords) `
                        -LaunchMode $result.State.LaunchMode
                    $result.BatSyncExitCode = if ($batIssues.Count -gt 0) { 6 } else { 0 }
                }
                catch {
                    $result.BatSyncExitCode = 1
                    if ([string]::IsNullOrWhiteSpace($result.SyncError)) { $result.SyncError = $_.Exception.Message }
                }
            }
            else {
                $result.BatSyncElevated = $true
                try {
                    if ($null -ne $BatIntegrator) {
                        $result.BatSyncExitCode = [int](& $BatIntegrator $TurboismHome $OwnerHwnd @($newSupported))
                    }
                    else {
                        $configuratorPath = Join-Path $TurboismHome $script:CubismConfiguratorScriptName
                        if (-not (Test-CubismNormalFile $configuratorPath)) {
                            $configuratorPath = Join-Path $script:CubismScriptRoot $script:CubismConfiguratorScriptName
                        }
                        if (Test-CubismNormalFile $configuratorPath) {
                            $powershell = Join-Path $env:WINDIR "System32\WindowsPowerShell\v1.0\powershell.exe"
                            if (-not (Test-Path -LiteralPath $powershell -PathType Leaf)) { $powershell = (Get-Process -Id $PID).Path }
                            $quotedScript = '"' + $configuratorPath.Replace('"', '\"') + '"'
                            $quotedHome = '"' + $TurboismHome.Replace('"', '\"') + '"'
                            $arguments = "-NoProfile -NonInteractive -ExecutionPolicy Bypass -File $quotedScript -Home $quotedHome -IntegrateBat"
                            if ($OwnerHwnd -ne 0) { $arguments += " -OwnerHwnd $OwnerHwnd" }
                            $process = Start-Process -FilePath $powershell -ArgumentList $arguments -WindowStyle Hidden -PassThru
                            try {
                                if ($process.WaitForExit($script:CubismBatSyncTimeoutMilliseconds)) {
                                    $result.BatSyncExitCode = [int]$process.ExitCode
                                }
                                else {
                                    $result.BatSyncExitCode = 7
                                }
                            }
                            finally { $process.Dispose() }
                        }
                    }
                }
                catch {
                    $result.BatSyncExitCode = 1
                    if ([string]::IsNullOrWhiteSpace($result.SyncError)) { $result.SyncError = $_.Exception.Message }
                }
            }
        }
    }

    $finalState = Read-CubismInstallationState -StatePath $StatePath
    if ($finalState.Valid) { $result.State = $finalState }
    return $result
}

function Get-TurboismProtocolIntakePath {
    param([Parameter(Mandatory = $true)][string]$TurboismHome)
    return (Join-Path (Join-Path (Join-Path $TurboismHome "state") "runtime") "protocol-intake.json")
}

function Get-TurboismPendingProtocolPluginPath {
    param([Parameter(Mandatory = $true)][string]$TurboismHome)
    return (Join-Path (Join-Path (Join-Path $TurboismHome "state") "runtime") "pending-protocol-plugin.txt")
}

function Resolve-TurboismProtocolPluginId {
    param([string]$ProtocolUri)
    if ([string]::IsNullOrWhiteSpace($ProtocolUri)) { return $null }
    $trimmed = $ProtocolUri.Trim()
    # Strictly accept only turboism://plugin/<id> with optional single trailing slash.
    if ($trimmed -notmatch '^(?i)turboism://plugin/([a-zA-Z0-9._-]{1,128})/?$') {
        return $null
    }
    $pluginId = $Matches[1]
    if ($pluginId -eq "." -or $pluginId -eq ".." -or $pluginId.Contains("..")) {
        return $null
    }
    return $pluginId
}

function Send-TurboismProtocolPluginToRunningInstance {
    param(
        [Parameter(Mandatory = $true)][string]$TurboismHome,
        [Parameter(Mandatory = $true)][string]$PluginId,
        [int]$TimeoutMilliseconds = 2000
    )
    if ([string]::IsNullOrWhiteSpace($PluginId) -or $PluginId -notmatch '^[a-zA-Z0-9._-]{1,128}$' -or $PluginId.Contains("..")) {
        return $false
    }
    $intakePath = Get-TurboismProtocolIntakePath -TurboismHome $TurboismHome
    if (-not (Test-Path -LiteralPath $intakePath -PathType Leaf)) {
        return $false
    }
    try {
        $raw = Get-Content -LiteralPath $intakePath -Raw -Encoding UTF8 -ErrorAction Stop
        $meta = $raw | ConvertFrom-Json -ErrorAction Stop
        if ($null -eq $meta -or $null -eq $meta.port -or [string]::IsNullOrWhiteSpace([string]$meta.token)) {
            return $false
        }
        $port = [int]$meta.port
        if ($port -lt 1 -or $port -gt 65535) { return $false }
        $token = [string]$meta.token
        if ($token -notmatch '^[0-9a-fA-F]{32,128}$') { return $false }

        $client = New-Object System.Net.Sockets.TcpClient
        try {
            $connectTask = $client.ConnectAsync([System.Net.IPAddress]::Loopback, $port)
            if (-not $connectTask.Wait($TimeoutMilliseconds) -or -not $client.Connected) {
                return $false
            }
            $stream = $client.GetStream()
            $stream.ReadTimeout = $TimeoutMilliseconds
            $stream.WriteTimeout = $TimeoutMilliseconds
            $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
            $writer = New-Object System.IO.StreamWriter($stream, $utf8NoBom, 512, $true)
            $reader = New-Object System.IO.StreamReader($stream, $utf8NoBom, $false, 512, $true)
            try {
                $writer.NewLine = "`n"
                $writer.WriteLine(("{0} {1}" -f $token, $PluginId))
                $writer.Flush()
                $response = $reader.ReadLine()
                return ($null -ne $response -and $response.Trim() -eq "OK")
            }
            finally {
                $writer.Dispose()
                $reader.Dispose()
            }
        }
        finally {
            $client.Dispose()
        }
    }
    catch {
        return $false
    }
}

function Write-TurboismPendingProtocolPlugin {
    param(
        [Parameter(Mandatory = $true)][string]$TurboismHome,
        [Parameter(Mandatory = $true)][string]$PluginId
    )
    if ([string]::IsNullOrWhiteSpace($PluginId) -or $PluginId -notmatch '^[a-zA-Z0-9._-]{1,128}$' -or $PluginId.Contains("..")) {
        throw "Invalid plugin identifier for protocol handoff."
    }
    $pendingPath = Get-TurboismPendingProtocolPluginPath -TurboismHome $TurboismHome
    $parentDir = Split-Path -Parent $pendingPath
    if (-not (Test-Path -LiteralPath $parentDir -PathType Container)) {
        New-Item -ItemType Directory -Path $parentDir -Force | Out-Null
    }
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    $tempPath = "{0}.{1}.tmp" -f $pendingPath, ([guid]::NewGuid().ToString("N"))
    [System.IO.File]::WriteAllText($tempPath, $PluginId + "`n", $utf8NoBom)
    Move-Item -LiteralPath $tempPath -Destination $pendingPath -Force
    return $pendingPath
}
