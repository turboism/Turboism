# Executable regression: no Cubism, registry, shortcuts, elevation or Java required.
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'cubism-launch-common.ps1')

$script:Assertions = 0
function Assert-BatRegression {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) { throw "BAT regression failed: $Message" }
    $script:Assertions++
    Write-Output "PASS $Message"
}
function Assert-BatThrows {
    param([scriptblock]$Action, [string]$Message)
    $rejected = $false
    try { & $Action | Out-Null } catch { $rejected = $true }
    Assert-BatRegression $rejected $Message
}

$fixture = Join-Path ([System.IO.Path]::GetTempPath()) ('turboism-bat-regression-' + [guid]::NewGuid().ToString('N'))
[void][System.IO.Directory]::CreateDirectory($fixture)
try {
    # Exercise the launcher's actual parameter binder without launching Cubism.
    $launcherPath = Join-Path $PSScriptRoot 'launch-cubism-turboism.ps1'
    $tokens = $null
    $parseErrors = $null
    $launcherAst = [System.Management.Automation.Language.Parser]::ParseFile($launcherPath, [ref]$tokens, [ref]$parseErrors)
    Assert-BatRegression ($parseErrors.Count -eq 0) 'managed launcher parses'
    $attributes = [string]::Join("`n", @($launcherAst.ParamBlock.Attributes | ForEach-Object { $_.Extent.Text }))
    $binder = [scriptblock]::Create($attributes + "`n" + $launcherAst.ParamBlock.Extent.Text + @'

[pscustomobject]@{ HomePath = $HomePath; CubismRoot = $CubismRoot; CubismJava = $CubismJava; ProjectPath = $ProjectPath; Files = @($CubismArguments) }
'@)
    $model = 'C:\Models\中文 model.cmo3'
    $bound = & $binder -HomePath 'C:\Turboism' -CubismRoot 'C:\Cubism' -Variant normal $model
    Assert-BatRegression ($bound.CubismJava -eq '' -and $bound.ProjectPath -eq '' -and $bound.Files.Count -eq 1 -and $bound.Files[0] -eq $model) 'official BAT forwards a bare model path as a file, not a Java override'
    $bound = & $binder $model
    Assert-BatRegression ($bound.HomePath -eq '' -and $bound.Files.Count -eq 1 -and $bound.Files[0] -eq $model) 'generic launcher preserves a bare model path'
    $bound = & $binder -ProjectPath $model -CubismJava 'C:\Graal\bin\java.exe'
    Assert-BatRegression ($bound.ProjectPath -eq $model -and $bound.CubismJava -eq 'C:\Graal\bin\java.exe' -and $bound.Files.Count -eq 0) 'explicit project and Java options still bind by name'

    $original = "@echo off`r`nrem synthetic fixture, never executed`r`nexit /b 0`r`n"
    $syntheticRoot = Join-Path $fixture 'synthetic options host'
    [void][System.IO.Directory]::CreateDirectory($syntheticRoot)
    $syntheticBat = Join-Path $syntheticRoot 'CubismEditor5.bat'
    $syntheticBody = "@echo off`r`ncd /d `"$syntheticRoot`"`r`n%JAVA_EXE% -showversion ^`r`n  com.live2d.cubism.CECubismEditorApp ^`r`n  %*`r`n"
    [System.IO.File]::WriteAllText($syntheticBat, $syntheticBody)
    $syntheticHash = Get-CubismSha256 $syntheticBat
    foreach ($name in @('plain', 'with spaces', '中文 home')) {
        $homePath = Join-Path $fixture $name
        [void][System.IO.Directory]::CreateDirectory($homePath)
        $syntheticAgent = Join-Path $homePath 'turboism-agent.jar'
        [System.IO.File]::WriteAllText($syntheticAgent, 'synthetic normal file; never executed')
        $managedBat = New-CubismManagedOptionsBat -OfficialBat $syntheticBat -CubismRoot $syntheticRoot -TurboismHome $homePath -Agent $syntheticAgent
        $managedText = [System.IO.File]::ReadAllText($managedBat)
        Assert-BatRegression (([regex]::Matches($managedText, '-XX:\+DisableAttachMechanism')).Count -eq 1) "ephemeral managed BAT emits ownership once when the key is absent: $name"
        Assert-BatRegression ((Get-CubismSha256 $syntheticBat) -eq $syntheticHash) "managed staging preserves synthetic official BAT bytes: $name"
        $text = Get-CubismBatIntegrationText -OriginalText $original -TurboismHome $homePath
        $lines = @($text -split '\r?\n')
        $expectedHome = 'set "TURBOISM_HOME=' + $homePath + '"'
        Assert-BatRegression (@($lines | Where-Object { $_ -ceq $expectedHome }).Count -eq 1) "one complete HOME assignment: $name"
        Assert-BatRegression ($text.Contains('powershell.exe -NoProfile -ExecutionPolicy Bypass -File "' + $homePath + '\launch-cubism-turboism.ps1"')) "official entry delegates to the managed launcher: $name"
        Assert-BatRegression ($text.Contains('-CubismRoot "%~dp0." -Variant normal %*')) "official entry preserves host root and file arguments: $name"
        Assert-BatRegression ($text.Contains('exit /b %errorlevel%')) "official entry stops before the preserved original body: $name"
        Assert-BatRegression ($text.Contains('if not exist "' + $homePath + '\launch-cubism-turboism.ps1" goto TURBOISM_MANAGED_SKIP')) "official entry skips delegation when the launcher is missing: $name"
        Assert-BatRegression ($text.Contains('if not exist "' + $homePath + '\turboism-agent.jar" goto TURBOISM_MANAGED_SKIP')) "official entry skips delegation when the agent is missing: $name"
        Assert-BatRegression ($text.Contains("`r`n:TURBOISM_MANAGED_SKIP`r`n")) "official entry defines the fall-through label: $name"
        Assert-BatRegression ($text -notmatch 'JAVA_TOOL_OPTIONS|DisableAttachMechanism|UseZGC|optimization\.') "integration contains no frozen JVM preferences: $name"
        Assert-BatRegression ($text.EndsWith($original)) "original BAT body preserved: $name"
        Assert-BatRegression ((Get-CubismBatIntegrationText -OriginalText $text -TurboismHome $homePath) -ceq $text) "managed text idempotent: $name"
        $d3dText = Get-CubismBatIntegrationText -OriginalText $original -TurboismHome $homePath -Variant d3d
        Assert-BatRegression ($d3dText.Contains('-Variant d3d %*')) "D3D entry preserves renderer selection: $name"
        [System.IO.File]::WriteAllText((Join-Path $homePath 'config.json'), '{"meshTriangulationEdgeIndex":false}')
        $offText = Get-CubismBatIntegrationText -OriginalText $text -TurboismHome $homePath
        Assert-BatRegression ($offText -ceq $text) "settings edits need no regenerated integration: $name"
        Assert-BatRegression ($offText.EndsWith($original)) "off integration preserves the original BAT body: $name"
        $offBat = New-CubismManagedOptionsBat -OfficialBat $syntheticBat -CubismRoot $syntheticRoot -TurboismHome $homePath -Agent $syntheticAgent
        Assert-BatRegression ([System.IO.File]::ReadAllText($offBat) -notmatch 'DisableAttachMechanism') "managed restart reads the saved off preference: $name"
    }

    # Replay an unchanged integrated entry across config edits. The launcher's
    # real staging path must remove delegation and consume the latest preferences.
    [System.IO.File]::WriteAllText($syntheticBat, (Get-CubismBatIntegrationText -OriginalText $syntheticBody -TurboismHome $homePath))
    foreach ($enabled in @($false, $true, $false)) {
        $config = @{
            meshTriangulationEdgeIndex = $enabled
            launcher = @{ zgc = $enabled; uniformLocationCache = $enabled; modelUpdateSkip = $enabled; uploadElision = $enabled; incrementalUpdate = $enabled; memoryProfile = $(if ($enabled) { 'balanced4g' } else { 'system' }) }
        } | ConvertTo-Json -Depth 4
        [System.IO.File]::WriteAllText((Join-Path $homePath 'config.json'), $config)
        $nextBat = New-CubismManagedOptionsBat -OfficialBat $syntheticBat -CubismRoot $syntheticRoot -TurboismHome $homePath -Agent $syntheticAgent
        $nextText = [System.IO.File]::ReadAllText($nextBat)
        Assert-BatRegression ($nextText -notmatch 'launch-cubism-turboism\.ps1|TURBOISM MANAGED BEGIN') "staging removes delegation without recursion: $enabled"
        foreach ($token in @('-XX:+DisableAttachMechanism', '-XX:+UseZGC', '-XX:ZUncommitDelay=15', '-XX:ZCollectionInterval=30', '-Xmx4g', '-Dturboism.optimization.incrementalUpdate=true')) {
            Assert-BatRegression ($nextText.Contains($token) -eq $enabled) "next launch reads current preference $token : $enabled"
        }
        foreach ($name in @('uniformLocationCache', 'modelUpdateSkip', 'uploadElision')) {
            Assert-BatRegression ($nextText.Contains("-Dturboism.optimization.$name=false") -ne $enabled) "next launch reads current $name : $enabled"
        }
    }

    $homePath = Join-Path $fixture 'upgrade home'
    [void][System.IO.Directory]::CreateDirectory($homePath)
    $root = Join-Path $fixture 'synthetic-host'
    [void][System.IO.Directory]::CreateDirectory($root)
    $bat = Join-Path $root 'CubismEditor5.bat'
    $encoding = [System.Text.Encoding]::Default
    [System.IO.File]::WriteAllText($bat, $original, $encoding)
    $originalHash = Get-CubismSha256 $bat
    $candidate = [pscustomobject]@{ Selected = $true; Selectable = $true; OfficialBat = $bat; D3DBat = $null }
    $records = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    Assert-BatRegression ($records.Count -eq 1) 'fresh integration records exactly one BAT'
    Assert-BatRegression ((Get-CubismSha256 $records[0].BackupPath) -eq $originalHash) 'backup preserves exact original bytes'
    $managedHash = Get-CubismSha256 $bat
    $again = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate) -ExistingRecords $records)
    Assert-BatRegression ((Get-CubismSha256 $bat) -eq $managedHash -and $again[0].ManagedSha256 -eq $managedHash) 'reinstall does not rewrite the current BAT'

    # State can be absent after a reinstall even though BAT + backup survived.
    $recovered = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    Assert-BatRegression ($recovered.Count -eq 1 -and $recovered[0].OriginalSha256 -eq $originalHash -and $recovered[0].ManagedSha256 -eq $managedHash) 'lost state is recovered only from an exact known managed BAT and its backup'
    Assert-BatRegression ((Get-CubismSha256 $bat) -eq $managedHash -and (Get-CubismSha256 $records[0].BackupPath) -eq $originalHash) 'state recovery preserves both existing files'
    # An upgrade from a release that tracked no BAT record adopts later body edits
    # instead of discarding them or failing the installation.
    [System.IO.File]::AppendAllText($bat, "rem edit after state loss`r`n", $encoding)
    $lostStateEdit = "rem edit after state loss`r`n"
    $recoveredDrift = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    Assert-BatRegression ($recoveredDrift.Count -eq 1 -and [System.IO.File]::ReadAllText($bat, $encoding).EndsWith($lostStateEdit)) 'lost state adopts later edits without discarding them'
    Assert-BatRegression ([System.IO.File]::ReadAllText($recoveredDrift[0].BackupPath, $encoding).EndsWith($lostStateEdit)) 'lost state rebaselines the backup to the edited body'
    [System.IO.File]::WriteAllText($bat, (Get-CubismBatIntegrationText -OriginalText $original -TurboismHome $homePath), $encoding)
    Write-CubismBatOriginalBackup -Path $recoveredDrift[0].BackupPath -Text $original

    # An unattributable backup is archived and the current file becomes the baseline,
    # so an upgrade never skips a BAT.
    $secondBat = Join-Path $syntheticRoot 'CubismEditor5.bat'
    $secondBackup = $secondBat + '.turboism-original.bak'
    [System.IO.File]::WriteAllText($secondBat, $original, $encoding)
    [System.IO.File]::WriteAllText($secondBackup, 'rem foreign backup fixture', $encoding)
    $secondCandidate = [pscustomobject]@{ Selected = $true; Selectable = $true; OfficialBat = $secondBat; D3DBat = $null }
    $adoptedStray = [System.Collections.Generic.List[string]]::new()
    $mixed = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate, $secondCandidate) -AdoptedBackupPaths $adoptedStray)
    Assert-BatRegression ($mixed.Count -eq 2 -and $adoptedStray.Count -eq 1 -and $adoptedStray[0] -eq $secondBat) 'an unattributable backup is archived instead of skipping its BAT'
    Assert-BatRegression ([System.IO.File]::ReadAllText($secondBackup, $encoding) -ceq $original) 'the current bytes become the new baseline'
    $strayArchive = @(Get-ChildItem -LiteralPath $syntheticRoot -Filter '*.previous' -File -Force | Where-Object { [System.IO.File]::ReadAllText($_.FullName, $encoding) -ceq 'rem foreign backup fixture' })
    Assert-BatRegression ($strayArchive.Count -eq 1) 'the unattributable backup is archived beside the BAT'
    Assert-BatRegression ([System.IO.File]::ReadAllText($secondBat, $encoding).EndsWith($original)) 'the BAT is integrated over the archived backup'
    Restore-CubismBatIntegrations -Records @($mixed | Where-Object { $_.Path -eq $secondBat }) -TurboismHome $homePath
    Assert-BatRegression ([System.IO.File]::ReadAllText($secondBat, $encoding) -ceq $original) 'the archived baseline still restores exactly'
    Remove-Item -LiteralPath $secondBat -Force

    # Previous releases froze these options in the official BAT. State may
    # contain only installations/managedShortcuts, as in the reported upgrade.
    $legacyOptions = (ConvertTo-JdkOptionToken "-Dturboism.home=$homePath") + ' ' + (ConvertTo-JdkOptionToken "-javaagent:$(Join-Path $homePath 'turboism-agent.jar')=home=$homePath;timeoutSeconds=120") + ' -Djava.locale.providers=CLDR,SPI -XX:+UseZGC'
    $legacyManaged = "rem TURBOISM MANAGED BEGIN`r`nset `"TURBOISM_HOME=$homePath`"`r`nset `"JAVA_TOOL_OPTIONS=$legacyOptions %JAVA_TOOL_OPTIONS%`"`r`nrem TURBOISM MANAGED END`r`n" + $original
    [System.IO.File]::WriteAllText($bat, $legacyManaged, $encoding)
    $legacyRecovered = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    Assert-BatRegression ($legacyRecovered.Count -eq 1 -and $legacyRecovered[0].OriginalSha256 -eq $originalHash) 'old JAVA_TOOL_OPTIONS integration with missing state reuses original backup'
    Assert-BatRegression ([IO.File]::ReadAllText($bat, $encoding) -ceq (Get-CubismBatIntegrationText -OriginalText $original -TurboismHome $homePath)) 'legacy integration upgrades to current launcher delegation'
    [IO.File]::WriteAllText($bat, $legacyManaged.Replace('-XX:+UseZGC', '-XX:+UseZGC & echo unexpected'), $encoding)
    $tamperedLegacy = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    $tamperedLegacyText = [IO.File]::ReadAllText($bat, $encoding)
    Assert-BatRegression ($tamperedLegacyText.EndsWith($original) -and $tamperedLegacyText -notmatch 'echo unexpected') 'a hand-edited legacy block is stripped and adopted'
    Assert-BatRegression (@(Get-ChildItem -LiteralPath (Split-Path -Parent $bat) -Filter '*.previous' -File -Force | Where-Object { [IO.File]::ReadAllText($_.FullName, $encoding) -match 'echo unexpected' }).Count -ge 1) 'the hand-edited block is archived before the rewrite'
    Restore-CubismBatIntegrations -Records $tamperedLegacy -TurboismHome $homePath
    [IO.File]::WriteAllText($bat, $legacyManaged + 'rem unknown change', $encoding)
    $legacyDrift = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    Assert-BatRegression ([IO.File]::ReadAllText($bat, $encoding).EndsWith($original + 'rem unknown change')) 'an edited legacy body is adopted without losing the edit'
    Assert-BatRegression ([IO.File]::ReadAllText($legacyDrift[0].BackupPath, $encoding).EndsWith('rem unknown change')) 'the edited legacy body becomes the new baseline'
    [IO.File]::WriteAllText($bat, $legacyManaged, $encoding)
    [IO.File]::Delete($records[0].BackupPath)
    $legacyRecovered = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    Assert-BatRegression ((Get-CubismSha256 $legacyRecovered[0].BackupPath) -eq $originalHash) 'recognized legacy integration without a backup preserves the original body before migration'

    # A moved installation still carries the legacy block with the previous home;
    # the upgrade recognizes it and regenerates the block for the current home.
    $movedHome = Join-Path $fixture 'moved home'
    [void][System.IO.Directory]::CreateDirectory($movedHome)
    $movedOptions = (ConvertTo-JdkOptionToken "-Dturboism.home=$movedHome") + ' ' + (ConvertTo-JdkOptionToken "-javaagent:$(Join-Path $movedHome 'turboism-agent.jar')=home=$movedHome;timeoutSeconds=120") + ' -Djava.locale.providers=CLDR,SPI'
    $movedBlock = "rem TURBOISM MANAGED BEGIN`r`nset `"TURBOISM_HOME=$movedHome`"`r`nset `"JAVA_TOOL_OPTIONS=$movedOptions %JAVA_TOOL_OPTIONS%`"`r`nrem TURBOISM MANAGED END`r`n"
    [IO.File]::WriteAllText($bat, $movedBlock + $original, $encoding)
    $movedRecords = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    $movedText = [IO.File]::ReadAllText($bat, $encoding)
    Assert-BatRegression ($movedText.Contains($homePath) -and $movedText -notmatch [regex]::Escape($movedHome) -and $movedText.EndsWith($original)) 'a moved legacy installation regenerates the block for the current home'
    Assert-BatRegression ([IO.File]::ReadAllText($movedRecords[0].BackupPath, $encoding) -ceq $original) 'the moved legacy block keeps the stripped original as baseline'
    Restore-CubismBatIntegrations -Records $movedRecords -TurboismHome $homePath

    # A backup that itself carries a Turboism injection is archived, never trusted.
    [IO.File]::WriteAllText($bat, (Get-CubismBatIntegrationText -OriginalText $original -TurboismHome $homePath), $encoding)
    [IO.File]::WriteAllText($bat + '.turboism-original.bak', "rem TURBOISM MANAGED BEGIN`r`nrem TURBOISM MANAGED END`r`n" + $original, $encoding)
    $unusableBackup = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    Assert-BatRegression ([IO.File]::ReadAllText($unusableBackup[0].BackupPath, $encoding) -ceq $original) 'an unusable retained backup is replaced by the managed body'
    $archivedBackups = @(Get-ChildItem -LiteralPath (Split-Path -Parent $bat) -Filter '*.previous' -File -Force | Where-Object { [IO.File]::ReadAllText($_.FullName, $encoding) -match 'TURBOISM' })
    Assert-BatRegression ($archivedBackups.Count -ge 1) 'the unusable backup is archived, not discarded'
    Restore-CubismBatIntegrations -Records $unusableBackup -TurboismHome $homePath
    Write-CubismBatOriginalBackup -Path $records[0].BackupPath -Text $original

    # Reproduce the old generator output with a valid ownership record and backup.
    $broken = "rem TURBOISM MANAGED BEGIN`r`nset `"TURBOISM_HOME=`r`n$homePath`r`n`"`r`nset `"JAVA_TOOL_OPTIONS=`r`n-javaagent:broken`r`n`"`r`nrem TURBOISM MANAGED END`r`n" + $original
    [System.IO.File]::WriteAllText($bat, $broken, $encoding)
    $oldRecord = [pscustomobject]@{
        Path = $bat; BackupPath = $records[0].BackupPath
        OriginalSha256 = $originalHash; ManagedSha256 = (Get-CubismSha256 $bat)
    }
    $repaired = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate) -ExistingRecords @($oldRecord))
    $actual = [System.IO.File]::ReadAllText($bat, $encoding)
    Assert-BatRegression ($actual -ceq (Get-CubismBatIntegrationText -OriginalText $original -TurboismHome $homePath)) 'tracked malformed old BAT is repaired from original backup'
    Restore-CubismBatIntegrations -Records $repaired
    Assert-BatRegression ((Get-CubismSha256 $bat) -eq $originalHash) 'uninstall restores exact original BAT bytes'
    Assert-BatRegression (-not (Test-Path -LiteralPath ($bat + '.turboism-original.bak'))) 'successful restoration removes only its backup'

    $records = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    # A third-party mod rewrites the body after integration (jar swap, extra JVM
    # options). The generated block stays byte-identical, so the remainder is
    # adopted as the new original instead of discarding the user's launch.
    $managedNow = [System.IO.File]::ReadAllText($bat, $encoding)
    $moddedBody = $original.Replace('synthetic fixture', 'synthetic fixture with mod')
    [System.IO.File]::WriteAllText($bat, $managedNow.Replace($original, $moddedBody), $encoding)
    $adoptedPaths = [System.Collections.Generic.List[string]]::new()
    $adopted = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate) -ExistingRecords $records -AdoptedBackupPaths $adoptedPaths)
    Assert-BatRegression ($adoptedPaths.Count -eq 1 -and $adoptedPaths[0] -eq $bat) 'adoption is reported for installer logging'
    Assert-BatRegression ($adopted.Count -eq 1 -and [System.IO.File]::ReadAllText($bat, $encoding).EndsWith($moddedBody)) 'third-party BAT edits are adopted and the body is preserved'
    Assert-BatRegression ([System.IO.File]::ReadAllText($adopted[0].BackupPath, $encoding) -ceq $moddedBody) 'adoption rebaselines the backup to the third-party body'
    $rotatedOriginal = @(Get-ChildItem -LiteralPath (Split-Path -Parent $bat) -Filter '*.previous' -File -Force | Where-Object { [System.IO.File]::ReadAllText($_.FullName, $encoding) -ceq $original })
    Assert-BatRegression ($rotatedOriginal.Count -ge 1) 'adoption rotates the superseded backup beside the BAT'

    # A further external edit is removed by dropping only the generated block,
    # never by restoring an older backup over the user's launch file.
    [System.IO.File]::AppendAllText($bat, "rem later third-party edit`r`n", $encoding)
    Restore-CubismBatIntegrations -Records $adopted -TurboismHome $homePath
    Assert-BatRegression ([System.IO.File]::ReadAllText($bat, $encoding) -ceq ($moddedBody + "rem later third-party edit`r`n")) 'restore removes only the Turboism block and keeps later edits'
    Assert-BatRegression (-not (Test-Path -LiteralPath $adopted[0].BackupPath)) 'restore drops the backup once the edited body is authoritative'

    # A tool that replaces the BAT wholesale leaves no block behind. A tracked
    # record still adopts the replacement instead of failing the installation.
    $tracked = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    [System.IO.File]::WriteAllText($bat, $moddedBody, $encoding)
    $readopted = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate) -ExistingRecords $tracked)
    Assert-BatRegression ($readopted.Count -eq 1 -and [System.IO.File]::ReadAllText($bat, $encoding).EndsWith($moddedBody)) 'a tracked BAT without a Turboism block is integrated from its current bytes'
    Assert-BatRegression ([System.IO.File]::ReadAllText($readopted[0].BackupPath, $encoding) -ceq $moddedBody) 'block-less adoption backs up the current bytes'
    Restore-CubismBatIntegrations -Records $readopted -TurboismHome $homePath
    Assert-BatRegression ([System.IO.File]::ReadAllText($bat, $encoding) -ceq $moddedBody) 'restore leaves a block-less BAT untouched'

    # A second launcher replaces the BAT entirely; the retained original must
    # survive under an archive name instead of blocking later integrations.
    $trackedAgain = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    $foreignBody = "@echo off`r`nrem foreign launcher`r`nexit /b 0`r`n"
    [System.IO.File]::WriteAllText($bat, $foreignBody, $encoding)
    Restore-CubismBatIntegrations -Records $trackedAgain -TurboismHome $homePath
    Assert-BatRegression ([System.IO.File]::ReadAllText($bat, $encoding) -ceq $foreignBody) 'restore preserves a BAT that another launcher replaced'
    Assert-BatRegression (-not (Test-Path -LiteralPath $trackedAgain[0].BackupPath)) 'the canonical backup no longer blocks a later integration'
    $archives = @(Get-ChildItem -LiteralPath (Split-Path -Parent $bat) -Filter '*.previous' -File -Force)
    Assert-BatRegression (@($archives | Where-Object { [System.IO.File]::ReadAllText($_.FullName, $encoding) -ceq $moddedBody }).Count -eq 1) 'the retained original is archived beside the BAT'

    # A block whose inside was hand-edited is archived, stripped, and replaced.
    $unknown = "rem TURBOISM MANAGED BEGIN`r`nset `"TURBOISM_HOME=$homePath`"`r`ndel /q `"C:\important`"`r`nrem TURBOISM MANAGED END`r`n" + $original
    [System.IO.File]::WriteAllText($bat, $unknown, $encoding)
    $tamperedRecords = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    $tamperedBody = [System.IO.File]::ReadAllText($bat, $encoding)
    Assert-BatRegression ($tamperedBody.EndsWith($original) -and $tamperedBody -notmatch 'del /q') 'a hand-edited block is stripped and adopted'
    Assert-BatRegression (@(Get-ChildItem -LiteralPath (Split-Path -Parent $bat) -Filter '*.previous' -File -Force | Where-Object { [System.IO.File]::ReadAllText($_.FullName, $encoding) -match 'del /q' }).Count -ge 1) 'the hand-edited block is archived before the rewrite'
    Restore-CubismBatIntegrations -Records $tamperedRecords -TurboismHome $homePath
    Assert-BatRegression ([System.IO.File]::ReadAllText($bat, $encoding) -ceq $original) 'restoration keeps the stripped body'

    # One unusable BAT is reported with repair guidance while the others integrate.
    [void][System.IO.Directory]::CreateDirectory((Join-Path $fixture 'issue host\CubismEditor5.bat'))
    $issueCandidate = [pscustomobject]@{ Selected = $true; Selectable = $true; OfficialBat = (Join-Path $fixture 'issue host\CubismEditor5.bat'); D3DBat = $null }
    $healthyRoot = Join-Path $fixture 'healthy host'
    [void][System.IO.Directory]::CreateDirectory($healthyRoot)
    $healthyBat = Join-Path $healthyRoot 'CubismEditor5.bat'
    [System.IO.File]::WriteAllText($healthyBat, $original, $encoding)
    $healthyCandidate = [pscustomobject]@{ Selected = $true; Selectable = $true; OfficialBat = $healthyBat; D3DBat = $null }
    $issueList = [System.Collections.Generic.List[object]]::new()
    $issueRecords = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($issueCandidate, $healthyCandidate) -Issues $issueList)
    Assert-BatRegression ($issueList.Count -eq 1 -and $issueList[0].Code -eq 'NotRegularFile' -and $issueRecords.Count -eq 1 -and $issueRecords[0].Path -eq $healthyBat) 'one unusable BAT is reported while the other is integrated'
    Assert-BatRegression ((Get-CubismBatIssueHint $issueList[0].Code) -match 'Cubism installer') 'each issue code maps to repair guidance'
    $hintedCodes = @('NotRegularFile', 'UnsupportedHome', 'ForeignInjection', 'BackupUnavailable', 'WriteFailed') | Where-Object { (Get-CubismBatIssueHint $_).Length -gt 40 }
    Assert-BatRegression (@($hintedCodes).Count -eq 5) 'every issue code carries repair guidance'
    Restore-CubismBatIntegrations -Records $issueRecords -TurboismHome $homePath

    # Earlier releases emitted the delegation without the existence guards.
    $previousBlock = "rem TURBOISM MANAGED BEGIN`r`nset `"TURBOISM_HOME=$homePath`"`r`npowershell.exe -NoProfile -ExecutionPolicy Bypass -File `"$homePath\launch-cubism-turboism.ps1`" -HomePath `"$homePath`" -CubismRoot `"%~dp0.`" -Variant normal %*`r`nexit /b %errorlevel%`r`nrem TURBOISM MANAGED END`r`n"
    [System.IO.File]::WriteAllText($bat, $previousBlock + $original, $encoding)
    $guarded = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    $guardedText = [System.IO.File]::ReadAllText($bat, $encoding)
    Assert-BatRegression ($guardedText -match 'if not exist' -and $guardedText.EndsWith($original)) 'a pre-guard delegation block upgrades without losing the body'
    Restore-CubismBatIntegrations -Records $guarded -TurboismHome $homePath
    Assert-BatRegression ([System.IO.File]::ReadAllText($bat, $encoding) -ceq $original) 'the upgrade path restores the exact original bytes'

    # A recorded pre-guard block upgrades in place and keeps its baseline.
    [System.IO.File]::WriteAllText($bat, $previousBlock + $original, $encoding)
    $v1Record = [pscustomobject]@{ Path = $bat; BackupPath = ($bat + '.turboism-original.bak'); OriginalSha256 = $originalHash; ManagedSha256 = (Get-CubismSha256 $bat) }
    Write-CubismBatOriginalBackup -Path $v1Record.BackupPath -Text $original
    $v1Upgraded = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate) -ExistingRecords @($v1Record))
    Assert-BatRegression ($v1Upgraded[0].OriginalSha256 -eq $originalHash -and [System.IO.File]::ReadAllText($bat, $encoding) -match 'if not exist') 'a recorded pre-guard block upgrades and keeps its baseline'
    Restore-CubismBatIntegrations -Records $v1Upgraded -TurboismHome $homePath
    Assert-BatRegression ([System.IO.File]::ReadAllText($bat, $encoding) -ceq $original) 'the recorded upgrade still restores the exact original'

    # Oldest released form: bare TURBOISM markers carrying JDK_JAVA_OPTIONS.
    [System.IO.File]::WriteAllText($bat, "rem TURBOISM BEGIN`r`nset JDK_JAVA_OPTIONS=-javaagent:old\turboism-agent.jar`r`nrem TURBOISM END`r`n" + $original, $encoding)
    $oldestRecords = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    $oldestText = [System.IO.File]::ReadAllText($bat, $encoding)
    Assert-BatRegression ($oldestText -match 'TURBOISM MANAGED BEGIN' -and $oldestText -notmatch 'old\\turboism-agent\.jar' -and $oldestText.EndsWith($original)) 'the oldest BAT injection form upgrades to the guarded delegation'
    Assert-BatRegression ([System.IO.File]::ReadAllText($oldestRecords[0].BackupPath, $encoding) -ceq $original) 'the oldest form backs up the stripped original'

    # An upgrade whose retained backup vanished rebuilds the baseline from the block.
    Remove-Item -LiteralPath $oldestRecords[0].BackupPath -Force
    $rebuilt = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate) -ExistingRecords $oldestRecords)
    Assert-BatRegression ($rebuilt.Count -eq 1 -and [System.IO.File]::ReadAllText($rebuilt[0].BackupPath, $encoding) -ceq $original) 'a missing retained backup is rebuilt from the managed block'
    Restore-CubismBatIntegrations -Records $rebuilt -TurboismHome $homePath
    Assert-BatRegression ([System.IO.File]::ReadAllText($bat, $encoding) -ceq $original) 'the rebuilt baseline restores the exact original bytes'

    # The bare marker pair from early previews is still recognized.
    [System.IO.File]::WriteAllText($bat, "rem TURBOISM`r`nset JAVA_TOOL_OPTIONS=-javaagent:old\turboism-agent.jar`r`nrem TURBOISM`r`n" + $original, $encoding)
    $bareRecords = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))
    Assert-BatRegression ([System.IO.File]::ReadAllText($bat, $encoding).EndsWith($original) -and [System.IO.File]::ReadAllText($bareRecords[0].BackupPath, $encoding) -ceq $original) 'the bare marker pair migrates with its original body'
    Restore-CubismBatIntegrations -Records $bareRecords -TurboismHome $homePath
    Assert-BatRegression ([System.IO.File]::ReadAllText($bat, $encoding) -ceq $original) 'the bare marker pair restores the exact original bytes'

    # Leave a live integration for the stale-record case below.
    $records = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate))

    # Fallback staging keeps the user's body when option insertion is impossible.
    $passthrough = New-CubismPassthroughBat -OfficialBat $bat -CubismRoot $root -TurboismHome $homePath
    $passthroughText = [System.IO.File]::ReadAllText($passthrough)
    Assert-BatRegression ($passthroughText -notmatch 'TURBOISM' -and $passthroughText.EndsWith($original)) 'passthrough staging removes the delegation and keeps the body'
    Assert-BatRegression ($passthrough.StartsWith((Join-Path $homePath 'state'))) 'passthrough staging lives under the Turboism state directory'
    Remove-Item -LiteralPath $passthrough -Force

    # Cubism restored its own BAT and the backup vanished: the record is stale.
    $staleRecords = $records
    [System.IO.File]::WriteAllText($bat, $original, $encoding)
    Remove-Item -LiteralPath $staleRecords[0].BackupPath -Force
    $healed = @(Invoke-CubismBatIntegration -TurboismHome $homePath -Candidates @($candidate) -ExistingRecords $staleRecords)
    Assert-BatRegression ($healed.Count -eq 1 -and $healed[0].OriginalSha256 -eq $originalHash -and (Test-Path -LiteralPath $healed[0].BackupPath)) 'stale record with restored BAT and missing backup re-integrates'
    Restore-CubismBatIntegrations -Records $healed
    [System.IO.File]::WriteAllText($bat, $original, $encoding)
    Restore-CubismBatIntegrations -Records $staleRecords
    Assert-BatRegression ((Get-CubismSha256 $bat) -eq $originalHash) 'stale record restoration is a no-op that does not throw'
    Assert-BatThrows { Get-CubismBatIntegrationText -OriginalText $original -TurboismHome ($homePath + '%bad') } 'percent sign in the home is rejected'
    $ampersandHome = $homePath + '&bad'
    Assert-BatRegression ((Get-CubismBatIntegrationText -OriginalText $original -TurboismHome $ampersandHome).Contains('set "TURBOISM_HOME=' + $ampersandHome + '"')) 'an ampersand home stays inside the quoted assignment'
    # A user-installed agent must survive the managed launch, and stale Turboism
    # tokens must never reach the child a second time.
    $retainedOptions = Get-CubismRetainedJvmOptionVariable -Name 'JAVA_TOOL_OPTIONS' -Value '-Dfile.encoding=UTF-8 -javaagent:C:\\mod\\agent.jar -javaagent:C:\\Turboism\\turboism-agent.jar=home=C:\\Turboism -Dturboism.home=C:\\Turboism'
    Assert-BatRegression ($retainedOptions -eq '-Dfile.encoding=UTF-8 -javaagent:C:\\mod\\agent.jar') 'user JVM agents are retained and Turboism tokens are dropped'
    Assert-BatRegression ((Get-CubismRetainedJvmOptionVariable -Name 'JAVA_TOOL_OPTIONS' -Value '-Xmx1 "unmatched') -eq '') 'malformed inherited JVM options are never forwarded'
    Assert-BatRegression ((Get-CubismRetainedJvmOptionVariable -Name 'JDK_JAVA_OPTIONS' -Value '') -eq '') 'absent inherited JVM options stay empty'

    # End-to-end upgrade from an older installation: the shipped configurator must
    # migrate a released legacy block while the state carries no BAT record.
    $upgradeHome = Join-Path $fixture 'e2e upgrade home'
    [void][System.IO.Directory]::CreateDirectory($upgradeHome)
    [System.IO.File]::WriteAllBytes((Join-Path $upgradeHome 'turboism-agent.jar'), [byte[]](1, 2, 3))
    $upgradeRoot = Join-Path $fixture 'Cubism 5.3.99'
    foreach ($relative in @('app', 'app/lib', 'app/jre', 'app/jre/bin')) {
        [void][System.IO.Directory]::CreateDirectory((Join-Path $upgradeRoot $relative))
    }
    [System.IO.File]::WriteAllBytes((Join-Path $upgradeRoot 'app/jre/bin/java.exe'), [byte[]](0x4D, 0x5A))
    [System.IO.File]::WriteAllBytes((Join-Path $upgradeRoot 'app/lib/Live2D_Cubism.jar'), [byte[]](0x50, 0x4B, 3, 4))
    $upgradeBat = Join-Path $upgradeRoot 'CubismEditor5.bat'
    $upgradeOptions = (ConvertTo-JdkOptionToken "-Dturboism.home=$upgradeHome") + ' ' + (ConvertTo-JdkOptionToken "-javaagent:$(Join-Path $upgradeHome 'turboism-agent.jar')=home=$upgradeHome;timeoutSeconds=120") + ' -Djava.locale.providers=CLDR,SPI'
    [System.IO.File]::WriteAllText($upgradeBat, "rem TURBOISM MANAGED BEGIN`r`nset `"TURBOISM_HOME=$upgradeHome`"`r`nset `"JAVA_TOOL_OPTIONS=$upgradeOptions %JAVA_TOOL_OPTIONS%`"`r`nrem TURBOISM MANAGED END`r`n" + $original, $encoding)
    [System.IO.File]::WriteAllText($upgradeBat + '.turboism-original.bak', $original, $encoding)
    $upgradeUtf8 = New-Object System.Text.UTF8Encoding($false)
    $snapshotPath = Join-Path $fixture 'upgrade-snapshot.json'
    $snapshotJson = [ordered]@{
        format = 'turboism.cubism.discovery-snapshot'
        schemaVersion = 2
        installations = @([ordered]@{ root = $upgradeRoot; version = '5.3.99'; status = 'Declared'; d3dName = '' })
    } | ConvertTo-Json -Depth 5 -Compress
    [System.IO.File]::WriteAllText($snapshotPath, $snapshotJson, $upgradeUtf8)
    $snapshotHash = Get-CubismSha256 $snapshotPath
    $upgradeStatePath = Join-Path $upgradeHome 'cubism-installations.json'
    $upgradeStateJson = [ordered]@{
        format = 'turboism.cubism.installation-state'
        schemaVersion = 1
        installations = @([ordered]@{ root = $upgradeRoot; version = '5.3.99'; selected = $true })
        managedShortcuts = @()
    } | ConvertTo-Json -Depth 5 -Compress
    [System.IO.File]::WriteAllText($upgradeStatePath, $upgradeStateJson, $upgradeUtf8)
    $configuratorPath = Join-Path $PSScriptRoot 'configure_turboism.ps1'
    $powerShellExe = (Get-Process -Id $PID).Path
    & $powerShellExe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $configuratorPath -Home $upgradeHome -IntegrateBat -Elevated -InstallerDiscoverySnapshot $snapshotPath -InstallerDiscoverySnapshotSha256 $snapshotHash 2>&1 | Out-Null
    Assert-BatRegression ($LASTEXITCODE -eq 0) 'the shipped configurator upgrades an old installation without error'
    $upgradedState = Read-CubismInstallationState -StatePath $upgradeStatePath
    Assert-BatRegression ($upgradedState.Valid -and $upgradedState.BatIntegrations.Count -eq 1) 'the upgrade records the migrated BAT'
    $upgradedBat = [System.IO.File]::ReadAllText($upgradeBat, $encoding)
    Assert-BatRegression ($upgradedBat -match 'if not exist' -and $upgradedBat.EndsWith($original)) 'the upgrade writes the guarded block and keeps the original body'
    Assert-BatRegression ([System.IO.File]::ReadAllText($upgradeBat + '.turboism-original.bak', $encoding) -ceq $original) 'the upgrade keeps the exact original backup'

    # Blocks left by releases without ownership records are removed on cleanup, so a
    # later uninstall cannot leave a reference to a removed Turboism directory.
    [System.IO.File]::WriteAllText($bat, $movedBlock + $original, $encoding)
    Write-CubismBatOriginalBackup -Path ($bat + '.turboism-original.bak') -Text $original
    Remove-CubismUnrecordedBatIntegrations -TurboismHome $homePath -Candidates @($candidate) -RecordedPaths @()
    Assert-BatRegression ([System.IO.File]::ReadAllText($bat, $encoding) -ceq $original) 'an unrecorded owned block is restored from its matching backup'
    [System.IO.File]::WriteAllText($bat, (Get-CubismBatIntegrationText -OriginalText $original -TurboismHome $homePath), $encoding)
    [System.IO.File]::WriteAllText($bat + '.turboism-original.bak', 'rem stale backup fixture', $encoding)
    Remove-CubismUnrecordedBatIntegrations -TurboismHome $homePath -Candidates @($candidate) -RecordedPaths @()
    Assert-BatRegression ([System.IO.File]::ReadAllText($bat, $encoding) -ceq $original) 'an unrecorded block without a matching backup is stripped to its body'
    Remove-Item -LiteralPath ($bat + '.turboism-original.bak') -Force
    [System.IO.File]::WriteAllText($bat, (Get-CubismBatIntegrationText -OriginalText $original -TurboismHome $homePath), $encoding)
    Remove-CubismUnrecordedBatIntegrations -TurboismHome $homePath -Candidates @($candidate) -RecordedPaths @($bat)
    Assert-BatRegression ([System.IO.File]::ReadAllText($bat, $encoding) -match 'TURBOISM MANAGED BEGIN') 'recorded integrations are left to the restore path'

    # Unchecking BAT integration during an upgrade from a release without ownership
    # records removes the old block instead of leaving it in place.
    $disableHome = Join-Path $fixture 'e2e disable home'
    [void][System.IO.Directory]::CreateDirectory($disableHome)
    [System.IO.File]::WriteAllBytes((Join-Path $disableHome 'turboism-agent.jar'), [byte[]](1, 2, 3))
    $disableOptions = (ConvertTo-JdkOptionToken "-Dturboism.home=$disableHome") + ' ' + (ConvertTo-JdkOptionToken "-javaagent:$(Join-Path $disableHome 'turboism-agent.jar')=home=$disableHome;timeoutSeconds=120") + ' -Djava.locale.providers=CLDR,SPI'
    [System.IO.File]::WriteAllText($upgradeBat, "rem TURBOISM MANAGED BEGIN`r`nset `"TURBOISM_HOME=$disableHome`"`r`nset `"JAVA_TOOL_OPTIONS=$disableOptions %JAVA_TOOL_OPTIONS%`"`r`nrem TURBOISM MANAGED END`r`n" + $original, $encoding)
    Write-CubismBatOriginalBackup -Path ($upgradeBat + '.turboism-original.bak') -Text $original
    $disableStatePath = Join-Path $disableHome 'cubism-installations.json'
    $disableStateJson = [ordered]@{
        format = 'turboism.cubism.installation-state'
        schemaVersion = 1
        installations = @([ordered]@{ root = $upgradeRoot; version = '5.3.99'; selected = $true })
        managedShortcuts = @()
    } | ConvertTo-Json -Depth 5 -Compress
    [System.IO.File]::WriteAllText($disableStatePath, $disableStateJson, $upgradeUtf8)
    & $powerShellExe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $configuratorPath -Home $disableHome -DisableBat -Elevated -InstallerDiscoverySnapshot $snapshotPath -InstallerDiscoverySnapshotSha256 $snapshotHash 2>&1 | Out-Null
    Assert-BatRegression ($LASTEXITCODE -eq 0) 'disabling BAT integration on an old installation exits cleanly'
    Assert-BatRegression ([System.IO.File]::ReadAllText($upgradeBat, $encoding) -ceq $original) 'disabling removes the unrecorded legacy block'
    $disabledState = Read-CubismInstallationState -StatePath $disableStatePath
    Assert-BatRegression ($disabledState.Valid -and $disabledState.BatIntegrations.Count -eq 0) 'disabling records no BAT ownership'

    # A BAT that cannot be written reports attention (exit code 6) instead of failing
    # the installation, and the log carries the repair steps.
    $attentionHome = Join-Path $fixture 'e2e attention home'
    [void][System.IO.Directory]::CreateDirectory($attentionHome)
    [System.IO.File]::WriteAllBytes((Join-Path $attentionHome 'turboism-agent.jar'), [byte[]](1, 2, 3))
    Remove-Item -LiteralPath ($upgradeBat + '.turboism-original.bak') -Force -Recurse -ErrorAction SilentlyContinue
    [System.IO.File]::WriteAllText($upgradeBat, $original, $encoding)
    [void][System.IO.Directory]::CreateDirectory($upgradeBat + '.turboism-original.bak')
    $attentionStatePath = Join-Path $attentionHome 'cubism-installations.json'
    $attentionStateJson = [ordered]@{
        format = 'turboism.cubism.installation-state'
        schemaVersion = 1
        installations = @([ordered]@{ root = $upgradeRoot; version = '5.3.99'; selected = $true })
        managedShortcuts = @()
    } | ConvertTo-Json -Depth 5 -Compress
    [System.IO.File]::WriteAllText($attentionStatePath, $attentionStateJson, $upgradeUtf8)
    & $powerShellExe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $configuratorPath -Home $attentionHome -IntegrateBat -Elevated -InstallerDiscoverySnapshot $snapshotPath -InstallerDiscoverySnapshotSha256 $snapshotHash 2>&1 | Out-Null
    Assert-BatRegression ($LASTEXITCODE -eq 6) 'an unusable BAT reports attention instead of failing the install'
    $attentionLog = [System.IO.File]::ReadAllText((Join-Path $attentionHome 'logs/installer/configure-turboism.log'))
    Assert-BatRegression ($attentionLog -match 'BAT_INTEGRATION_ISSUE code=\w+' -and $attentionLog -match 'BAT_INTEGRATION_HINT code=\w+') 'the log carries the issue and its repair steps'
    Assert-BatRegression ([System.IO.File]::ReadAllText($upgradeBat, $encoding) -ceq $original) 'the unusable BAT is left untouched'
    Remove-Item -LiteralPath ($upgradeBat + '.turboism-original.bak') -Force -Recurse -ErrorAction SilentlyContinue

    # Non-elevated installer configurator skips UAC when every target Cubism BAT is already writable.
    $noUacHome = Join-Path $fixture 'e2e no-uac home'
    [void][System.IO.Directory]::CreateDirectory($noUacHome)
    [System.IO.File]::WriteAllBytes((Join-Path $noUacHome 'turboism-agent.jar'), [byte[]](1, 2, 3))
    [System.IO.File]::WriteAllText($upgradeBat, $original, $encoding)
    $noUacStatePath = Join-Path $noUacHome 'cubism-installations.json'
    $noUacStateJson = [ordered]@{
        format = 'turboism.cubism.installation-state'
        schemaVersion = 1
        installations = @([ordered]@{ root = $upgradeRoot; version = '5.3.99'; selected = $true })
        managedShortcuts = @()
    } | ConvertTo-Json -Depth 5 -Compress
    [System.IO.File]::WriteAllText($noUacStatePath, $noUacStateJson, $upgradeUtf8)
    & $powerShellExe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $configuratorPath -Home $noUacHome -IntegrateBat -InstallerDiscoverySnapshot $snapshotPath -InstallerDiscoverySnapshotSha256 $snapshotHash 2>&1 | Out-Null
    Assert-BatRegression ($LASTEXITCODE -eq 0) 'writable IntegrateBat succeeds without UAC elevation'
    $noUacLog = [System.IO.File]::ReadAllText((Join-Path $noUacHome 'logs/installer/configure-turboism.log'))
    Assert-BatRegression ($noUacLog -match 'ELEVATION_SKIPPED mode=IntegrateBat' -and $noUacLog -notmatch 'ELEVATION_REQUEST') 'writable IntegrateBat logs elevation skip and never requests UAC'
    Assert-BatRegression ([System.IO.File]::ReadAllText($upgradeBat, $encoding) -match 'rem TURBOISM MANAGED BEGIN') 'writable IntegrateBat patches the official BAT in-process'

    # Re-running IntegrateBat when the BAT is already current skips UAC even when the Cubism directory is read-only.
    $roDirInfo = New-Object System.IO.DirectoryInfo($upgradeRoot)
    $originalRoAcl = $roDirInfo.GetAccessControl()
    $currentUserSid = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $denyWriteRule = New-Object System.Security.AccessControl.FileSystemAccessRule(
        $currentUserSid,
        ([System.Security.AccessControl.FileSystemRights]::WriteData -bor [System.Security.AccessControl.FileSystemRights]::CreateFiles),
        [System.Security.AccessControl.AccessControlType]::Deny
    )
    try {
        $lockedRoAcl = $roDirInfo.GetAccessControl()
        $lockedRoAcl.AddAccessRule($denyWriteRule)
        $roDirInfo.SetAccessControl($lockedRoAcl)
        & $powerShellExe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $configuratorPath -Home $noUacHome -IntegrateBat -InstallerDiscoverySnapshot $snapshotPath -InstallerDiscoverySnapshotSha256 $snapshotHash 2>&1 | Out-Null
        Assert-BatRegression ($LASTEXITCODE -eq 0) 'already-current BAT under read-only directory succeeds without UAC'
        $noUacLog = [System.IO.File]::ReadAllText((Join-Path $noUacHome 'logs/installer/configure-turboism.log'))
        Assert-BatRegression ($noUacLog -match 'ELEVATION_SKIPPED mode=IntegrateBat paths=0' -and $noUacLog -notmatch 'ELEVATION_REQUEST') 'already-current BAT under read-only directory logs zero mutating paths and never requests UAC'
    }
    finally {
        try {
            $restoredAcl = $roDirInfo.GetAccessControl()
            [void]$restoredAcl.RemoveAccessRule($denyWriteRule)
            $roDirInfo.SetAccessControl($restoredAcl)
        } catch {
            try { $roDirInfo.SetAccessControl($originalRoAcl) } catch { }
        }
    }
    & $powerShellExe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $configuratorPath -Home $noUacHome -DisableBat -InstallerDiscoverySnapshot $snapshotPath -InstallerDiscoverySnapshotSha256 $snapshotHash 2>&1 | Out-Null
    Assert-BatRegression ($LASTEXITCODE -eq 0) 'writable DisableBat succeeds without UAC elevation'
    $noUacLog = [System.IO.File]::ReadAllText((Join-Path $noUacHome 'logs/installer/configure-turboism.log'))
    Assert-BatRegression ($noUacLog -match 'ELEVATION_SKIPPED mode=DisableBat' -and $noUacLog -notmatch 'ELEVATION_REQUEST') 'writable DisableBat logs elevation skip and never requests UAC'
    Assert-BatRegression ([System.IO.File]::ReadAllText($upgradeBat, $encoding) -ceq $original) 'writable DisableBat restores exact original BAT bytes'
    & $powerShellExe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $configuratorPath -Home $noUacHome -IntegrateBat -InstallerDiscoverySnapshot $snapshotPath -InstallerDiscoverySnapshotSha256 $snapshotHash 2>&1 | Out-Null
    & $powerShellExe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $configuratorPath -Home $noUacHome -Cleanup 2>&1 | Out-Null
    Assert-BatRegression ($LASTEXITCODE -eq 0) 'writable Cleanup succeeds without UAC elevation'
    $noUacLog = [System.IO.File]::ReadAllText((Join-Path $noUacHome 'logs/installer/configure-turboism.log'))
    Assert-BatRegression ($noUacLog -notmatch 'ELEVATION_REQUEST') 'writable Cleanup never requests UAC'
    Assert-BatRegression ([System.IO.File]::ReadAllText($upgradeBat, $encoding) -ceq $original -and -not (Test-Path -LiteralPath $noUacStatePath)) 'writable Cleanup restores BAT and deletes managed state'

    # Uninstall cleanup removes an unrecorded block for a selected installation and
    # still deletes the managed state.
    $cleanupHome = Join-Path $fixture 'cleanup home'
    [void][System.IO.Directory]::CreateDirectory($cleanupHome)
    $cleanupRoot = Join-Path $fixture 'Cubism 5.3.98'
    foreach ($relative in @('app', 'app/lib', 'app/jre', 'app/jre/bin')) {
        [void][System.IO.Directory]::CreateDirectory((Join-Path $cleanupRoot $relative))
    }
    [System.IO.File]::WriteAllBytes((Join-Path $cleanupRoot 'app/jre/bin/java.exe'), [byte[]](0x4D, 0x5A))
    [System.IO.File]::WriteAllBytes((Join-Path $cleanupRoot 'app/lib/Live2D_Cubism.jar'), [byte[]](0x50, 0x4B, 3, 4))
    $cleanupBat = Join-Path $cleanupRoot 'CubismEditor5.bat'
    [System.IO.File]::WriteAllText($cleanupBat, (Get-CubismBatIntegrationText -OriginalText $original -TurboismHome $cleanupHome), $encoding)
    $cleanupStatePath = Join-Path $cleanupHome 'cubism-installations.json'
    $cleanupStateJson = [ordered]@{
        format = 'turboism.cubism.installation-state'
        schemaVersion = 1
        installations = @([ordered]@{ root = $cleanupRoot; version = '5.3.98'; selected = $true })
        managedShortcuts = @()
    } | ConvertTo-Json -Depth 5 -Compress
    [System.IO.File]::WriteAllText($cleanupStatePath, $cleanupStateJson, $upgradeUtf8)
    Invoke-CubismManagedCleanup -TurboismHome $cleanupHome -StatePath $cleanupStatePath
    Assert-BatRegression ([System.IO.File]::ReadAllText($cleanupBat, $encoding) -ceq $original) 'uninstall cleanup removes an unrecorded block'
    Assert-BatRegression (-not (Test-Path -LiteralPath $cleanupStatePath)) 'uninstall cleanup deletes the managed state'

    # A damaged state file must not block uninstall: roots are salvaged and the
    # recognized block is still removed.
    [System.IO.File]::WriteAllText($cleanupBat, (Get-CubismBatIntegrationText -OriginalText $original -TurboismHome $cleanupHome), $encoding)
    $damagedStateJson = [ordered]@{
        format = 'turboism.cubism.installation-state'
        schemaVersion = 1
        installations = @([ordered]@{ root = $cleanupRoot; version = '5.3.98'; selected = $true })
        managedShortcuts = @()
        unexpectedField = 'damaged'
    } | ConvertTo-Json -Depth 5 -Compress
    [System.IO.File]::WriteAllText($cleanupStatePath, $damagedStateJson, $upgradeUtf8)
    Invoke-CubismManagedCleanup -TurboismHome $cleanupHome -StatePath $cleanupStatePath
    Assert-BatRegression ([System.IO.File]::ReadAllText($cleanupBat, $encoding) -ceq $original) 'a damaged state file is salvaged and the block is still removed'
    Assert-BatRegression (-not (Test-Path -LiteralPath $cleanupStatePath)) 'a damaged state file is deleted so the uninstaller proceeds'

    # Cleanup strips a hand-edited block and archives it first.
    [System.IO.File]::WriteAllText($cleanupBat, "rem TURBOISM MANAGED BEGIN`r`nset `"TURBOISM_HOME=$cleanupHome`"`r`ndel /q x`r`nrem TURBOISM MANAGED END`r`n" + $original, $encoding)
    $cleanupStateJson = [ordered]@{
        format = 'turboism.cubism.installation-state'
        schemaVersion = 1
        installations = @([ordered]@{ root = $cleanupRoot; version = '5.3.98'; selected = $true })
        managedShortcuts = @()
    } | ConvertTo-Json -Depth 5 -Compress
    [System.IO.File]::WriteAllText($cleanupStatePath, $cleanupStateJson, $upgradeUtf8)
    Invoke-CubismManagedCleanup -TurboismHome $cleanupHome -StatePath $cleanupStatePath
    Assert-BatRegression ([System.IO.File]::ReadAllText($cleanupBat, $encoding) -ceq $original) 'cleanup strips a hand-edited block'
    Assert-BatRegression (@(Get-ChildItem -LiteralPath (Split-Path -Parent $cleanupBat) -Filter '*.previous' -File -Force | Where-Object { [System.IO.File]::ReadAllText($_.FullName, $encoding) -match 'del /q x' }).Count -ge 1) 'cleanup archives the hand-edited block first'
    Write-Output "BAT_INTEGRATION_REGRESSION_PASS assertions=$script:Assertions PowerShell=$($PSVersionTable.PSVersion)"
    # The unusable-BAT case exits 6 on purpose; the parent step must not inherit it.
    $global:LASTEXITCODE = 0
}
finally {
    if (Test-Path -LiteralPath $fixture) { Remove-Item -LiteralPath $fixture -Recurse -Force }
}
