# -*- coding: utf-8 -*-
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [string]$RawUri = "",
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$ExtraArgs = @()
)

# Minimal, isolated Windows URL protocol entry point for turboism:// links.
# Exposes no launcher override parameters so a crafted URI with embedded quotes
# cannot inject -HomePath, -CubismJava, -CubismRoot, -NoGui, or extra arguments.
Set-StrictMode -Version 3.0
$ErrorActionPreference = "Stop"

if ($null -ne $ExtraArgs -and $ExtraArgs.Count -gt 0) {
    throw "Invalid Turboism protocol invocation: unexpected extra arguments."
}

foreach ($boundKey in $PSBoundParameters.Keys) {
    if ($boundKey -ine "RawUri") {
        throw "Invalid Turboism protocol invocation: unexpected parameter -$boundKey."
    }
}

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$commonPath = Join-Path $scriptDir "cubism-launch-common.ps1"
if (-not (Test-Path -LiteralPath $commonPath -PathType Leaf)) {
    throw "Turboism common launcher library is missing: $commonPath"
}
. $commonPath

$pluginId = Resolve-TurboismProtocolPluginId -ProtocolUri $RawUri
if ([string]::IsNullOrWhiteSpace($pluginId)) {
    throw "Invalid Turboism protocol link: $RawUri. Expected turboism://plugin/<plugin-id>."
}

$launcherPath = Join-Path $scriptDir "launch-cubism-turboism.ps1"
if (-not (Test-CubismNormalFile $launcherPath)) {
    throw "Turboism launcher script is missing or invalid: $launcherPath"
}

$canonicalUri = "turboism://plugin/$pluginId"
$global:LASTEXITCODE = 0
& $launcherPath -Gui -ProtocolUri $canonicalUri
$exitCode = 0
if (Test-Path Variable:LASTEXITCODE) {
    $exitCode = [int]$LASTEXITCODE
}
exit $exitCode
