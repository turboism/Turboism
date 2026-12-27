# -*- coding: utf-8 -*-
# Executable regression tests for Windows turboism:// protocol isolation,
# launch-cubism-turboism.ps1 parameter-set separation, and Find-CubismGraalJava
# explicit Java path validation.

$ErrorActionPreference = "Stop"
Set-StrictMode -Version 3.0

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$protocolScript = Join-Path $scriptDir "open-turboism-protocol.ps1"
$launcherScript = Join-Path $scriptDir "launch-cubism-turboism.ps1"
$commonScript = Join-Path $scriptDir "cubism-launch-common.ps1"

$script:PassedCount = 0
function Assert-ProtocolTest {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) {
        throw "PROTOCOL_TEST_FAIL: $Message"
    }
    $script:PassedCount++
    Write-Host "  ok: $Message"
}

function Invoke-PowerShellCommandLine {
    param([string]$ShellPath, [string]$RawArguments)
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $ShellPath
    $psi.Arguments = $RawArguments
    $psi.UseShellExecute = $false
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.CreateNoWindow = $true
    $proc = New-Object System.Diagnostics.Process
    $proc.StartInfo = $psi
    [void]$proc.Start()
    $stdout = $proc.StandardOutput.ReadToEnd()
    $stderr = $proc.StandardError.ReadToEnd()
    $proc.WaitForExit()
    return [pscustomobject]@{
        ExitCode = $proc.ExitCode
        StdOut = $stdout
        StdErr = $stderr
    }
}

$currentPowerShell = (Get-Process -Id $PID).Path
if ([string]::IsNullOrWhiteSpace($currentPowerShell)) {
    throw "cannot resolve current PowerShell executable"
}

# 1. Syntax parse checks
foreach ($file in @($protocolScript, $launcherScript, $commonScript)) {
    $tokens = $null
    $parseErrors = $null
    [void][System.Management.Automation.Language.Parser]::ParseFile($file, [ref]$tokens, [ref]$parseErrors)
    Assert-ProtocolTest ($parseErrors.Count -eq 0) ("parses without syntax errors: " + (Split-Path -Leaf $file))
}

. $commonScript

$temp = Join-Path ([System.IO.Path]::GetTempPath()) ("turboism-protocol-test-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $temp -Force | Out-Null
try {
    # 2. Isolated staging directory with real open-turboism-protocol.ps1 + cubism-launch-common.ps1
    #    and a recording mock launch-cubism-turboism.ps1.
    $mockHome = Join-Path $temp "mock-home"
    New-Item -ItemType Directory -Path $mockHome -Force | Out-Null
    Copy-Item -LiteralPath $protocolScript -Destination (Join-Path $mockHome "open-turboism-protocol.ps1")
    Copy-Item -LiteralPath $commonScript -Destination (Join-Path $mockHome "cubism-launch-common.ps1")
    $recordFile = Join-Path $mockHome "forwarded-args.txt"
    $mockLauncherContent = @'
param(
    [switch]$Gui,
    [string]$ProtocolUri = "",
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$Rest = @()
)
$out = Join-Path (Split-Path -Parent $MyInvocation.MyCommand.Path) "forwarded-args.txt"
$line = "Gui=$Gui|ProtocolUri=$ProtocolUri|RestCount=$($Rest.Count)"
[System.IO.File]::WriteAllText($out, $line, (New-Object System.Text.UTF8Encoding($false)))
exit 0
'@
    [System.IO.File]::WriteAllText(
        (Join-Path $mockHome "launch-cubism-turboism.ps1"),
        $mockLauncherContent,
        (New-Object System.Text.UTF8Encoding($false))
    )

    $stagedProtocol = Join-Path $mockHome "open-turboism-protocol.ps1"

    # 2a. Valid turboism://plugin/<id> forwards canonically
    Remove-Item -LiteralPath $recordFile -Force -ErrorAction SilentlyContinue
    $validResult = Invoke-PowerShellCommandLine -ShellPath $currentPowerShell -RawArguments (
        '-NoProfile -ExecutionPolicy Bypass -File "{0}" "turboism://plugin/dev.turboism.sample-1/"' -f $stagedProtocol
    )
    Assert-ProtocolTest ($validResult.ExitCode -eq 0) "valid turboism://plugin/<id>/ succeeds via open-turboism-protocol.ps1"
    Assert-ProtocolTest (Test-Path -LiteralPath $recordFile -PathType Leaf) "valid protocol URI reaches launch-cubism-turboism.ps1"
    $recorded = [System.IO.File]::ReadAllText($recordFile, [System.Text.Encoding]::UTF8)
    Assert-ProtocolTest ($recorded -eq "Gui=True|ProtocolUri=turboism://plugin/dev.turboism.sample-1|RestCount=0") "protocol entrypoint forwards canonical URI and -Gui only"

    # 2b. Double-quote argument injection payload is rejected by open-turboism-protocol.ps1
    Remove-Item -LiteralPath $recordFile -Force -ErrorAction SilentlyContinue
    $injectedUri = 'turboism://plugin/inert.marker" -NoGui -ProbeOnly -CubismJava "C:\Windows\System32\where.exe'
    $injectedEntryResult = Invoke-PowerShellCommandLine -ShellPath $currentPowerShell -RawArguments (
        '-NoProfile -ExecutionPolicy Bypass -File "{0}" "{1}"' -f $stagedProtocol, $injectedUri
    )
    Assert-ProtocolTest ($injectedEntryResult.ExitCode -ne 0) "double-quote injection payload is rejected by open-turboism-protocol.ps1"
    Assert-ProtocolTest (-not (Test-Path -LiteralPath $recordFile)) "rejected injection payload never invokes launch-cubism-turboism.ps1"

    # 2c. PowerShell common parameter injection via double-quote escape is rejected
    Remove-Item -LiteralPath $recordFile -Force -ErrorAction SilentlyContinue
    $commonParamPayload = 'turboism://plugin/inert.marker" -Verbose -ErrorAction "SilentlyContinue'
    $commonParamResult = Invoke-PowerShellCommandLine -ShellPath $currentPowerShell -RawArguments (
        '-NoProfile -ExecutionPolicy Bypass -File "{0}" "{1}"' -f $stagedProtocol, $commonParamPayload
    )
    Assert-ProtocolTest ($commonParamResult.ExitCode -ne 0) "common parameter injection payload is rejected by open-turboism-protocol.ps1"
    Assert-ProtocolTest (-not (Test-Path -LiteralPath $recordFile)) "rejected common parameter injection never invokes launcher"

    # 2d. Invalid / traversal URIs are rejected
    foreach ($badUri in @("", "http://example.com", "turboism://plugin/..", "turboism://plugin/a..b", "turboism://other/foo")) {
        Remove-Item -LiteralPath $recordFile -Force -ErrorAction SilentlyContinue
        $badResult = Invoke-PowerShellCommandLine -ShellPath $currentPowerShell -RawArguments (
            '-NoProfile -ExecutionPolicy Bypass -File "{0}" "{1}"' -f $stagedProtocol, $badUri
        )
        Assert-ProtocolTest ($badResult.ExitCode -ne 0) ("invalid protocol URI rejected: '{0}'" -f $badUri)
        Assert-ProtocolTest (-not (Test-Path -LiteralPath $recordFile)) ("invalid protocol URI does not invoke launcher: '{0}'" -f $badUri)
    }

    # 3. Direct launch-cubism-turboism.ps1 defense-in-depth (e.g., stale registry entry)
    $directInjectedResult = Invoke-PowerShellCommandLine -ShellPath $currentPowerShell -RawArguments (
        '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Gui -ProtocolUri "{1}"' -f $launcherScript, $injectedUri
    )
    Assert-ProtocolTest ($directInjectedResult.ExitCode -ne 0) "direct launch-cubism-turboism.ps1 rejects -ProtocolUri combined with injected overrides"

    $directHomeInjectResult = Invoke-PowerShellCommandLine -ShellPath $currentPowerShell -RawArguments (
        '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Gui -ProtocolUri "turboism://plugin/inert.marker" -HomePath "{1}"' -f $launcherScript, $mockHome
    )
    Assert-ProtocolTest ($directHomeInjectResult.ExitCode -ne 0) "direct launch-cubism-turboism.ps1 rejects -ProtocolUri combined with -HomePath"

    $directExtraArgResult = Invoke-PowerShellCommandLine -ShellPath $currentPowerShell -RawArguments (
        '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Gui -ProtocolUri "turboism://plugin/inert.marker" "extra-positional"' -f $launcherScript
    )
    Assert-ProtocolTest ($directExtraArgResult.ExitCode -ne 0) "direct launch-cubism-turboism.ps1 rejects -ProtocolUri combined with positional arguments"

    # 4. Find-CubismGraalJava -ExplicitJava validation
    $graalHome = Join-Path $temp "valid-graal"
    $graalJava = Join-Path $graalHome "bin\java.exe"
    $graalJavaw = Join-Path $graalHome "bin\javaw.exe"
    New-Item -ItemType Directory -Path (Split-Path -Parent $graalJava) -Force | Out-Null
    [System.IO.File]::WriteAllBytes($graalJava, [byte[]](1, 2, 3, 4))
    [System.IO.File]::WriteAllBytes($graalJavaw, [byte[]](1, 2, 3, 4))
    [System.IO.File]::WriteAllText(
        (Join-Path $graalHome "release"),
        "JAVA_VERSION=`"25.0.4`"`r`nGRAALVM_VERSION=`"25.2.4`"`r`n",
        (New-Object System.Text.UTF8Encoding($false))
    )
    Assert-ProtocolTest ((Find-CubismGraalJava -TurboismHome $mockHome -ExplicitJava $graalJava) -eq [System.IO.Path]::GetFullPath($graalJava)) "Find-CubismGraalJava accepts valid local GraalVM java.exe"
    Assert-ProtocolTest ((Find-CubismGraalJava -TurboismHome $mockHome -ExplicitJava $graalJavaw) -eq [System.IO.Path]::GetFullPath($graalJavaw)) "Find-CubismGraalJava accepts valid local GraalVM javaw.exe"
    Assert-ProtocolTest ((Find-CubismGraalJava -TurboismHome $mockHome -ExplicitJava $graalHome) -eq [System.IO.Path]::GetFullPath($graalJava)) "Find-CubismGraalJava accepts valid local GraalVM root directory"
    Assert-ProtocolTest ((Find-CubismGraalJava -TurboismHome $mockHome -ExplicitJava (Split-Path -Parent $graalJava)) -eq [System.IO.Path]::GetFullPath($graalJava)) "Find-CubismGraalJava accepts valid local GraalVM bin directory"

    $jdkHome = Join-Path $temp "valid-jdk"
    $jdkJava = Join-Path $jdkHome "bin\java.exe"
    New-Item -ItemType Directory -Path (Split-Path -Parent $jdkJava) -Force | Out-Null
    [System.IO.File]::WriteAllBytes($jdkJava, [byte[]](5, 6, 7, 8))
    [System.IO.File]::WriteAllText(
        (Join-Path $jdkHome "release"),
        "JAVA_VERSION=`"17.0.14`"`r`n",
        (New-Object System.Text.UTF8Encoding($false))
    )
    Assert-ProtocolTest ((Find-CubismGraalJava -TurboismHome $mockHome -ExplicitJava $jdkJava) -eq [System.IO.Path]::GetFullPath($jdkJava)) "Find-CubismGraalJava accepts valid local standard JDK java.exe"

    # Reject arbitrary executables, fake java.exe without release metadata, and UNC paths
    Assert-ProtocolTest ([string]::IsNullOrEmpty((Find-CubismGraalJava -TurboismHome $mockHome -ExplicitJava $currentPowerShell))) "Find-CubismGraalJava rejects PowerShell executable"
    $whereExe = Join-Path $env:WINDIR "System32\where.exe"
    if (Test-Path -LiteralPath $whereExe -PathType Leaf) {
        Assert-ProtocolTest ([string]::IsNullOrEmpty((Find-CubismGraalJava -TurboismHome $mockHome -ExplicitJava $whereExe))) "Find-CubismGraalJava rejects System32 where.exe"
    }
    $fakeJava = Join-Path $temp "fake-dir\bin\java.exe"
    New-Item -ItemType Directory -Path (Split-Path -Parent $fakeJava) -Force | Out-Null
    [System.IO.File]::WriteAllBytes($fakeJava, [byte[]](9, 9, 9, 9))
    Assert-ProtocolTest ([string]::IsNullOrEmpty((Find-CubismGraalJava -TurboismHome $mockHome -ExplicitJava $fakeJava))) "Find-CubismGraalJava rejects java.exe without valid release metadata"
    Assert-ProtocolTest ([string]::IsNullOrEmpty((Find-CubismGraalJava -TurboismHome $mockHome -ExplicitJava '\\attacker.invalid\share\jdk\bin\java.exe'))) "Find-CubismGraalJava rejects UNC Java path"

    Write-Host ("PROTOCOL_HANDLER_TEST_PASS: {0} assertions passed" -f $script:PassedCount)
}
finally {
    if (Test-Path -LiteralPath $temp) {
        Remove-Item -LiteralPath $temp -Recurse -Force -ErrorAction SilentlyContinue
    }
}
