<#
.SYNOPSIS
Set up .venv and install the standalone turboism_sdk wheel with SHA-256 verification.
#>
[CmdletBinding()]
param(
    [ValidateSet("beta", "stable")]
    [string]$Channel = "beta",
    [string]$Version = "",
    [string]$Wheel = "",
    [string]$Repo = "turboism/Turboism",
    [string]$Python = "python"
)

$ErrorActionPreference = "Stop"

& $Python -c "import sys; assert sys.version_info >= (3, 10), f'Python 3.10+ required, found {sys.version}'"
if ($LASTEXITCODE -ne 0) {
    throw "Python 3.10+ is required."
}

$Root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$VenvDir = Join-Path $Root ".venv"
$TempDir = Join-Path ([System.IO.Path]::GetTempPath()) ("turboism-py-setup-" + [System.Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $TempDir -Force | Out-Null

try {
    if ($Wheel -ne "") {
        if (-not (Test-Path -LiteralPath $Wheel -PathType Leaf)) {
            throw "Wheel file not found: $Wheel"
        }
        $ResolvedWheel = (Resolve-Path -LiteralPath $Wheel).Path
    } else {
        $Headers = @{
            "Accept" = "application/vnd.github+json"
            "User-Agent" = "turboism-python-plugin-template"
        }
        if ($Version -ne "") {
            $Tag = if ($Version.StartsWith("v")) { $Version } else { "v$Version" }
            $Release = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases/tags/$Tag" -Headers $Headers
        } elseif ($Channel -eq "stable") {
            $Release = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases/latest" -Headers $Headers
        } else {
            $Releases = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases?per_page=50" -Headers $Headers
            $Release = $Releases | Where-Object {
                (-not $_.draft) -and
                ($_.tag_name -match '^v\d+\.\d+\.\d+(?:-(?:alpha|beta|rc)\.\d+)?$') -and
                ($_.assets | Where-Object { $_.name -like 'turboism_sdk-*-py3-none-any.whl' })
            } | Select-Object -First 1
            if (-not $Release) {
                throw "No published Turboism release with a turboism_sdk wheel asset was found."
            }
        }

        $WheelAsset = $Release.assets | Where-Object { $_.name -like 'turboism_sdk-*-py3-none-any.whl' } | Select-Object -First 1
        if (-not $WheelAsset) {
            throw "Release $($Release.tag_name) does not contain a turboism_sdk wheel asset."
        }
        $ShaAsset = $Release.assets | Where-Object { $_.name -eq "$($WheelAsset.name).sha256" } | Select-Object -First 1
        if (-not $ShaAsset) {
            throw "Release $($Release.tag_name) is missing $($WheelAsset.name).sha256."
        }

        $ResolvedWheel = Join-Path $TempDir $WheelAsset.name
        $ShaFile = Join-Path $TempDir $ShaAsset.name
        Invoke-WebRequest -Uri $WheelAsset.browser_download_url -Headers $Headers -OutFile $ResolvedWheel
        Invoke-WebRequest -Uri $ShaAsset.browser_download_url -Headers $Headers -OutFile $ShaFile

        $ExpectedSha = ((Get-Content -LiteralPath $ShaFile -Raw).Trim() -split '\s+')[0].ToLowerInvariant()
        $ActualSha = (Get-FileHash -LiteralPath $ResolvedWheel -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($ActualSha -ne $ExpectedSha) {
            throw "SHA-256 mismatch for $($WheelAsset.name): expected $ExpectedSha, got $ActualSha"
        }
    }

    if (-not (Test-Path -LiteralPath $VenvDir)) {
        & $Python -m venv $VenvDir
    }

    $VenvPython = Join-Path $VenvDir "Scripts\python.exe"
    & $VenvPython -m pip install --no-deps --force-reinstall $ResolvedWheel
    if ($LASTEXITCODE -ne 0) {
        throw "pip install failed for $ResolvedWheel"
    }

    Write-Host "Installed turboism_sdk into $VenvDir"
    Write-Host "Select $VenvPython as your editor interpreter for Pylance/PyCharm completion."
} finally {
    if (Test-Path -LiteralPath $TempDir) {
        Remove-Item -LiteralPath $TempDir -Recurse -Force
    }
}
