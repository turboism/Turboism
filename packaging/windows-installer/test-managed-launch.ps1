# Synthetic production-seam gate for the Windows managed launcher.
# It creates only temporary Cubism-shaped fixtures; it never discovers or starts
# an installed Cubism host. Subprocess fixtures use a test-only probe/argument-echo executable;
# real application-artifact admission is covered separately by Java/host validation.
[CmdletBinding()]
param([switch]$JdkParserOnly)
$ErrorActionPreference = "Stop"
$env:TURBOISM_NONINTERACTIVE = "1"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
. (Join-Path $scriptDir "cubism-launch-common.ps1")
Set-StrictMode -Version 3.0
$script:ManagedLaunchAssertions = 0

function Assert-ManagedLaunch {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) { throw "FAIL: $Message" }
    $script:ManagedLaunchAssertions++
    Write-Host "ok: $Message"
}

function Get-ManagedLaunchMarkerText {
    param([string]$Path)
    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) { return "" }
    # cmd writes the marker with the active console output code page, which is exactly the code page
    # Get-CubismStagedBatEncoding models for the staged BAT. Decoding with the ANSI default instead
    # would report a phantom failure on a UTF-8 console (and hide one on an ANSI console).
    return [System.IO.File]::ReadAllText($Path, (Get-CubismStagedBatEncoding))
}

function Test-CubismJdk17Runnable {
    param([string]$Java)
    if ([string]::IsNullOrWhiteSpace($Java)) { return $false }
    $previousErrorPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = "Continue"
        $output = & $Java -version 2>&1
        $exitCode = $LASTEXITCODE
        if ($exitCode -ne 0) { return $false }
        $text = ($output | ForEach-Object { [string]$_ }) -join [Environment]::NewLine
        return $text -match 'version "17\.'
    }
    catch { return $false }
    finally { $ErrorActionPreference = $previousErrorPreference }
}

function Find-CubismRunnableJdk17 {
    param([string]$BundledJava)
    # Preferred source is the selected candidate's bundled JRE; JAVA_HOME and
    # PATH java are fallbacks so the synthetic fixture can still run a real
    # JDK 17 parser regression on hosts that have a Java 17 installed.
    $candidates = New-Object System.Collections.Generic.List[string]
    if (-not [string]::IsNullOrWhiteSpace($BundledJava)) { [void]$candidates.Add($BundledJava) }
    if (-not [string]::IsNullOrWhiteSpace($env:JAVA_HOME)) {
        foreach ($name in @("java.exe", "java")) {
            $path = Join-Path (Join-Path $env:JAVA_HOME "bin") $name
            if (Test-Path -LiteralPath $path -PathType Leaf) { [void]$candidates.Add($path); break }
        }
    }
    $pathJava = Get-Command java -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($null -ne $pathJava -and -not [string]::IsNullOrWhiteSpace($pathJava.Source)) { [void]$candidates.Add($pathJava.Source) }
    foreach ($java in $candidates) {
        if (Test-CubismJdk17Runnable $java) { return $java }
    }
    return $null
}

function Invoke-CubismJdkOptionRegression {
    param([string]$Java, [string]$TurboismHome = "")
    # Real-JVM proof that the managed locale-provider option remains valid on
    # the supported Java 17 baseline while obsolete internal ASM exports stay absent.
    $managed = @(Get-CubismManagedJdkOptionTokens -TurboismHome $TurboismHome) -join ' '
    $previous = $env:JDK_JAVA_OPTIONS
    $previousErrorPreference = $ErrorActionPreference
    $exitCode = -1
    $run = @()
    try {
        $ErrorActionPreference = "Continue"
        $env:JDK_JAVA_OPTIONS = $managed
        $run = @(& $Java -XX:+PrintFlagsFinal -version 2>&1)
        $exitCode = $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $previousErrorPreference
        if ($null -eq $previous) { Remove-Item Env:JDK_JAVA_OPTIONS -ErrorAction SilentlyContinue }
        else { $env:JDK_JAVA_OPTIONS = $previous }
    }
    return [pscustomobject]@{
        ExitCode = [int]$exitCode
        Options = $managed
        Output = ($run | ForEach-Object { [string]$_ }) -join [Environment]::NewLine
    }
}

if ($JdkParserOnly) {
    # Focused cross-platform gate: real JDK 17 option proof only. No BAT/COM
    # fixtures are constructed or executed; the process exits 0 on success.
    $cleanupProbe = Remove-TurboismJdkOptions '--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED --add-exports=java.base/jdk.internal.org.objectweb.asm.commons=ALL-UNNAMED --add-exports=java.base.jdk.internal.org.objectweb.asm=ALL-UNNAMED --add-exports=java.base.jdk.internal.org.objectweb.asm.commons=ALL-UNNAMED -Dturboism.graal.enabled=true -Dturboism.graal.java=old-java -Dturboism.graal.classpath=old-classpath -Xmx256m -Dcustom=1'
    Assert-ManagedLaunch (([regex]::Matches($cleanupProbe, 'add-exports=')).Count -eq 0) "cleanup removes both valid slash and legacy malformed dot export forms"
    Assert-ManagedLaunch ($cleanupProbe -notmatch 'turboism\.graal\.') "cleanup removes stale Graal child-host JVM properties"
    Assert-ManagedLaunch ($cleanupProbe -eq '-Xmx256m -Dcustom=1') "cleanup preserves unrelated JVM options"
    $jdk17 = Find-CubismRunnableJdk17
    if ($null -eq $jdk17) { throw "JDK 17 parser regression cannot run: no runnable Java 17 (JAVA_HOME, PATH)" }
    Write-Host "ok: JDK 17 parser regression uses runnable Java 17 at $jdk17"
    $expectedDefaultOptions = (@('-Djava.locale.providers=CLDR,SPI', '-XX:+DisableAttachMechanism', '-Dturboism.optimization.reinitPairElision=false')) -join ' '
    $regression = Invoke-CubismJdkOptionRegression -Java $jdk17
    Assert-ManagedLaunch ($regression.Options -eq $expectedDefaultOptions) "managed defaults use CLDR/SPI and edge ownership without enabling ZGC or experimental geometry reuse"
    Assert-ManagedLaunch ($regression.Options -notmatch 'add-exports=') "managed options omit obsolete internal ASM exports"
    Assert-ManagedLaunch ($regression.ExitCode -eq 0) "real Java 17 accepts the managed JVM options (exit $($regression.ExitCode))"
    Assert-ManagedLaunch ($regression.Output -match 'version "17\.') "managed option run proves a real Java 17 JVM executed"
    Assert-ManagedLaunch ($regression.Output -match 'DisableAttachMechanism\s+=\s+true') "an absent edge-index key claims premain attach ownership by default"
    $zgcHome = Join-Path ([System.IO.Path]::GetTempPath()) ("turboism-zgc-" + [guid]::NewGuid().ToString("N"))
    try {
        New-Item -ItemType Directory -Path $zgcHome -Force | Out-Null
        $defaultTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch ($defaultTokens -notcontains '-XX:+UseZGC') "managed options omit ZGC by default when launcher.zgc is unset"
        Assert-ManagedLaunch ($defaultTokens -notcontains '-XX:ZUncommitDelay=15') "default options omit ZGC uncommit delay when ZGC is off"
        Assert-ManagedLaunch ($defaultTokens -notcontains '-XX:ZCollectionInterval=30') "default options omit ZGC collection interval when ZGC is off"
        Assert-ManagedLaunch (@($defaultTokens | Where-Object { $_ -like '-XX:SoftMaxHeapSize=*' }).Count -eq 0) "default options omit ZGC SoftMaxHeapSize when ZGC is off"
        Assert-ManagedLaunch ((Get-CubismZgcSoftMaxHeapOption -TotalMemoryBytes (2L * 1024 * 1024 * 1024)) -eq $null) "sub-4GB RAM omits SoftMaxHeapSize safely"
        Assert-ManagedLaunch ((Get-CubismZgcSoftMaxHeapOption -TotalMemoryBytes (4L * 1024 * 1024 * 1024)) -eq '-XX:SoftMaxHeapSize=768m') "4GB RAM scales SoftMaxHeapSize to 768m"
        Assert-ManagedLaunch ((Get-CubismZgcSoftMaxHeapOption -TotalMemoryBytes (8L * 1024 * 1024 * 1024)) -eq '-XX:SoftMaxHeapSize=1536m') "8GB RAM scales SoftMaxHeapSize to 1536m"
        Assert-ManagedLaunch ((Get-CubismZgcSoftMaxHeapOption -TotalMemoryBytes (16L * 1024 * 1024 * 1024)) -eq '-XX:SoftMaxHeapSize=3072m') "16GB RAM scales SoftMaxHeapSize to 3072m"
        Assert-ManagedLaunch ((Get-CubismZgcSoftMaxHeapOption -TotalMemoryBytes (32L * 1024 * 1024 * 1024)) -eq '-XX:SoftMaxHeapSize=4096m') "32GB RAM caps SoftMaxHeapSize at 4096m while MaxHeapSize remains uncapped"
        Assert-ManagedLaunch ($defaultTokens -contains '-XX:+DisableAttachMechanism') "missing config enables edge-index ownership protocol on restart"
        foreach ($edgeValue in @($true, $false)) {
            $edgeJson = if ($edgeValue) { 'true' } else { 'false' }
            [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), ('{"meshTriangulationEdgeIndex":' + $edgeJson + '}'))
            $edgeTokens = @(Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome)
            Assert-ManagedLaunch (($edgeTokens -contains '-XX:+DisableAttachMechanism') -eq $edgeValue) "saved root-level edge-index $edgeJson selects the actual attach startup option"
            Assert-ManagedLaunch (@($edgeTokens | Where-Object { $_ -eq '-XX:+DisableAttachMechanism' }).Count -le 1) "edge ownership option is emitted at most once"
            $edgeVm = Invoke-CubismJdkOptionRegression -Java $jdk17 -TurboismHome $zgcHome
            Assert-ManagedLaunch ($edgeVm.ExitCode -eq 0 -and $edgeVm.Output -match ('DisableAttachMechanism\s+=\s+' + $edgeJson)) "actual Java 17 attach state follows the saved edge-index $edgeJson"
        }
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"meshTriangulationEdgeIndex":false}}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -contains '-XX:+DisableAttachMechanism') "a launcher-nested key does not override the root-level default"
        foreach ($invalidEdge in @('"false"', 'null', '0', '[]', '{}')) {
            [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), ('{"meshTriangulationEdgeIndex":' + $invalidEdge + '}'))
            $edgeInvalid = $false
            try { Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome } catch { $edgeInvalid = $true }
            Assert-ManagedLaunch $edgeInvalid "non-boolean root-level edge-index fails closed"
        }
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), 'null')
        $rootInvalid = $false
        try { Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome } catch { $rootInvalid = $true }
        Assert-ManagedLaunch $rootInvalid "a non-object config cannot silently enable edge ownership"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"gc":"g1"}}')
        $g1Tokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch ($g1Tokens -notcontains '-XX:+UseZGC' -and $g1Tokens -notcontains '-XX:+UseShenandoahGC') "launcher.gc=g1 emits no alternate GC flags"
        Assert-ManagedLaunch (@($g1Tokens | Where-Object { $_ -like '-XX:SoftMaxHeapSize=*' }).Count -eq 0) "launcher.gc=g1 omits SoftMaxHeapSize"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"gc":"zgc"}}')
        $gcZgcTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch ($gcZgcTokens -contains '-XX:+UseZGC' -and $gcZgcTokens -contains '-XX:ZUncommitDelay=15' -and $gcZgcTokens -contains '-XX:ZCollectionInterval=30') "launcher.gc=zgc emits ZGC and tuning flags"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"gc":"shenandoah"}}')
        $shenandoahTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch ($shenandoahTokens -contains '-XX:+UseShenandoahGC') "launcher.gc=shenandoah emits -XX:+UseShenandoahGC"
        Assert-ManagedLaunch ($shenandoahTokens -notcontains '-XX:+UseZGC' -and $shenandoahTokens -notcontains '-XX:ZUncommitDelay=15' -and $shenandoahTokens -notcontains '-XX:ZCollectionInterval=30') "launcher.gc=shenandoah omits ZGC-only flags"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"gc":"serial"}}')
        $badGcTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome 3>$null
        Assert-ManagedLaunch ($badGcTokens -notcontains '-XX:+UseZGC' -and $badGcTokens -notcontains '-XX:+UseShenandoahGC') "malformed launcher.gc falls back to g1"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"zgc":true}}')
        $zgcTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch ($zgcTokens -contains '-XX:+UseZGC') "managed options append -XX:+UseZGC when launcher.zgc is true"
        Assert-ManagedLaunch ($zgcTokens -contains '-XX:ZUncommitDelay=15') "enabled ZGC returns uncommitted heap 15 seconds after activity stops"
        Assert-ManagedLaunch ([array]::IndexOf($zgcTokens, '-XX:ZUncommitDelay=15') -eq ([array]::IndexOf($zgcTokens, '-XX:+UseZGC') + 1)) "the uncommit delay follows -XX:+UseZGC so it reads as its companion flag"
        Assert-ManagedLaunch ($zgcTokens -contains '-XX:ZCollectionInterval=30') "enabled ZGC schedules periodic idle collections"
        $zgcVm = Invoke-CubismJdkOptionRegression -Java $jdk17 -TurboismHome $zgcHome
        Assert-ManagedLaunch ($zgcVm.ExitCode -eq 0 -and $zgcVm.Output -match 'ZUncommitDelay\s+=\s+15\s' -and $zgcVm.Output -match 'ZCollectionInterval\s+=\s+30\.000000\s') "actual VM applies ZGC uncommit delay and collection interval when launcher.zgc is true"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"zgc":false}}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -notcontains '-XX:+UseZGC') "managed options omit ZGC when launcher.zgc is false"
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -notcontains '-XX:ZUncommitDelay=15') "the ZGC-only uncommit delay is never emitted without ZGC"
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -notcontains '-XX:ZCollectionInterval=30') "the ZGC-only collection interval is never emitted without ZGC"
        Assert-ManagedLaunch (@((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) | Where-Object { $_ -like '-XX:SoftMaxHeapSize=*' }).Count -eq 0) "ZGC SoftMaxHeapSize is never emitted without ZGC"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"zgc":"yes"}}')
        $zgcInvalid = $false
        try { Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome } catch { $zgcInvalid = $true }
        Assert-ManagedLaunch $zgcInvalid "non-boolean launcher.zgc fails closed"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"cubismJvm":"graalvm","graalVmPath":"x"}}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -notcontains '-XX:+UseZGC') "launcher without zgc defaults to ZGC off under strict mode"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"worktreeId":"turboism-runtime"}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -notcontains '-XX:+UseZGC') "config without launcher defaults to ZGC off under strict mode"
        Assert-ManagedLaunch ((Read-CubismJvmPreference -TurboismHome $zgcHome) -eq "bundled") "config without launcher defaults the Cubism JVM preference to bundled Java"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"zgc":false}}')
        Assert-ManagedLaunch ((Read-CubismJvmPreference -TurboismHome $zgcHome) -eq "bundled") "launcher without cubismJvm defaults the preference to bundled Java"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"zgc":true}}')
        $optTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch ($optTokens -notcontains '-Dturboism.optimization.modelUpdateSkip=false' -and $optTokens -contains '-Dturboism.optimization.incrementalUpdate=true' -and $optTokens -contains '-Dturboism.optimization.incrementalUpdateAffecters=true' -and $optTokens -notcontains '-Dturboism.optimization.incrementalUpdate=false') "absent preferences enable reviewed frame reuse and default-on incremental geometry"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"optimizationDefaultsVersion":3,"launcher":{"modelUpdateSkip":false,"incrementalUpdate":false}}')
        $optTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch ($optTokens -contains '-Dturboism.optimization.modelUpdateSkip=false' -and $optTokens -notcontains '-Dturboism.optimization.incrementalUpdate=true') "explicit false disables frame reuse and incremental geometry at v3"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"optimizationDefaultsVersion":3,"launcher":{"modelUpdateSkip":true,"incrementalUpdate":false,"incrementalUpdateAffecters":false}}')
        $optTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch ($optTokens -notcontains '-Dturboism.optimization.modelUpdateSkip=false' -and $optTokens -notcontains '-Dturboism.optimization.incrementalUpdate=true' -and $optTokens -notcontains '-Dturboism.optimization.incrementalUpdateAffecters=true') "explicit v3 opt-out disables incremental geometry and affecters"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"incrementalUpdate":true}}')
        $optTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch ($optTokens -contains '-Dturboism.optimization.incrementalUpdate=true' -and $optTokens -notcontains '-Dturboism.optimization.incrementalUpdate=false') "explicit incremental opt-in is emitted on restart"
        Assert-ManagedLaunch ($optTokens -notcontains '-Dturboism.optimization.uniformLocationCache=false') "experimental opt-in leaves the independent uniform preference unchanged"
        Assert-ManagedLaunch ($optTokens -contains '-Dturboism.optimization.incrementalUpdateAffecters=true') "glue admission defaults on when absent"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"incrementalUpdate":true,"incrementalUpdateAffecters":true}}')
        $optTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch ($optTokens -contains '-Dturboism.optimization.incrementalUpdate=true' -and $optTokens -contains '-Dturboism.optimization.incrementalUpdateAffecters=true') "explicit glue admission is emitted next to the incremental opt-in"
        foreach ($invalidAffecters in @('"yes"', 'null', '1')) {
            [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), ('{"launcher":{"incrementalUpdateAffecters":' + $invalidAffecters + '}}'))
            $affectersInvalid = $false
            try { Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome } catch { $affectersInvalid = $true }
            Assert-ManagedLaunch $affectersInvalid "non-boolean glue admission fails closed"
        }
        foreach ($invalidIncremental in @('"yes"', 'null', '1')) {
            [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), ('{"launcher":{"incrementalUpdate":' + $invalidIncremental + '}}'))
            $incrementalInvalid = $false
            try { Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome } catch { $incrementalInvalid = $true }
            Assert-ManagedLaunch $incrementalInvalid "non-boolean incremental opt-in fails closed"
        }
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{}')
        Assert-ManagedLaunch (Read-CubismOptimizationPreference -TurboismHome $zgcHome -Name "incrementalUpdate") "missing launcher defaults incremental geometry on"
        Assert-ManagedLaunch (Read-CubismOptimizationPreference -Name "incrementalUpdate") "missing home defaults incremental geometry on"
        $incrementalCleanup = Remove-TurboismJdkOptions '-Dturboism.optimization.incrementalUpdate=true -Xmx2g -Dturboism.optimization.incrementalUpdate=false -Dturboism.optimization.incrementalUpdateAffecters=true -Dapp.test=kept'
        Assert-ManagedLaunch ($incrementalCleanup -eq '-Xmx2g -Dapp.test=kept') "stale incremental choices cannot override current preferences"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"modelUpdateSkip":"no"}}')
        $optInvalid = $false
        try { Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome } catch { $optInvalid = $true }
        Assert-ManagedLaunch $optInvalid "non-boolean launcher optimization field fails closed"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"uniformLocationCache":false}}')
        $uniformTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch ($uniformTokens -contains '-Dturboism.optimization.uniformLocationCache=false') "uniform opt-out persists to managed launch"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"uniformLocationCache":true}}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -notcontains '-Dturboism.optimization.uniformLocationCache=false') "explicit uniform enable uses default-on runtime"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -notcontains '-Dturboism.optimization.uniformLocationCache=false') "absent uniform preference defaults on"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"uniformLocationCache":"false"}}')
        $uniformInvalid = $false
        try { Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome } catch { $uniformInvalid = $true }
        Assert-ManagedLaunch $uniformInvalid "non-boolean uniform preference fails closed"
        $reconciled = Remove-TurboismJdkOptions '-Xmx2g -Dturboism.optimization.uniformLocationCache=true -Dapp.test=kept -Dturboism.optimization.uniformLocationCache=false'
        Assert-ManagedLaunch ($reconciled -eq '-Xmx2g -Dapp.test=kept') "stale uniform options removed without losing unrelated JVM options"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"uploadElision":false}}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -contains '-Dturboism.optimization.uploadElision=false') "explicit uploadElision opt-out is emitted on Windows"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -notcontains '-Dturboism.optimization.uploadElision=false') "absent uploadElision preference defaults on"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"inputPathElision":false}}')
        $protonScopedTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch ($protonScopedTokens -contains '-Dturboism.optimization.inputPathElision=false') "explicit inputPathElision false still passes through on Windows"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"inputPathElision":true}}')
        $protonScopedTokens = @(Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome)
        Assert-ManagedLaunch (@($protonScopedTokens | Where-Object { $_ -match 'inputPathElision' }).Count -eq 0) "Proton-scoped inputPathElision never emits =true on native Windows"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"mesaGlThread":true}}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -notcontains '-Dturboism.optimization.mesaGlThread=false') "explicit mesaGlThread true uses default-on deferred GL checks on Windows"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"mesaGlThread":false}}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -contains '-Dturboism.optimization.mesaGlThread=false') "explicit mesaGlThread false emits =false on Windows"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{}')
        Assert-ManagedLaunch (@((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) | Where-Object { $_ -match 'inputPathElision|mesaGlThread' }).Count -eq 0) "absent inputPathElision and default-on mesaGlThread emit nothing on native Windows"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"optimizationDefaultsVersion":1,"launcher":{"modelUpdateSkip":true,"mesaGlThread":false,"uploadElision":false}}')
        $v1Tokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch (($v1Tokens -notcontains '-Dturboism.optimization.mesaGlThread=false') -and ($v1Tokens -contains '-Dturboism.optimization.uploadElision=false')) "v1 config promotes mesaGlThread while preserving other explicit opt-outs"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"optimizationDefaultsVersion":1,"launcher":{"mesaGlThread":false}}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -notcontains '-Dturboism.optimization.mesaGlThread=false') "minimal v1 config promotes mesaGlThread to default-on"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"optimizationDefaultsVersion":1,"atlasLoading":false,"launcher":{"modelUpdateSkip":false,"mesaGlThread":false}}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -contains '-Dturboism.optimization.mesaGlThread=false') "v1 OFF preset keeps mesaGlThread disabled"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"optimizationDefaultsVersion":2,"launcher":{"mesaGlThread":false,"incrementalUpdate":false,"incrementalUpdateAffecters":false}}')
        $v2Tokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch (($v2Tokens -contains '-Dturboism.optimization.mesaGlThread=false') -and ($v2Tokens -contains '-Dturboism.optimization.incrementalUpdate=true') -and ($v2Tokens -contains '-Dturboism.optimization.incrementalUpdateAffecters=true')) "v2 config keeps mesaGlThread opt-out while promoting incrementalUpdate and affecters"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"optimizationDefaultsVersion":3,"launcher":{"mesaGlThread":false,"incrementalUpdate":false,"incrementalUpdateAffecters":false}}')
        $v3Tokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch (($v3Tokens -contains '-Dturboism.optimization.mesaGlThread=false') -and ($v3Tokens -notcontains '-Dturboism.optimization.incrementalUpdate=true') -and ($v3Tokens -notcontains '-Dturboism.optimization.incrementalUpdateAffecters=true')) "v3 explicit opt-outs stay disabled"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"atlasLoading":true,"launcher":{"modelUpdateSkip":true,"mesaGlThread":false,"uploadElision":false}}')
        $legacyTokens = Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome
        Assert-ManagedLaunch (($legacyTokens -notcontains '-Dturboism.optimization.mesaGlThread=false') -and ($legacyTokens -contains '-Dturboism.optimization.uploadElision=false')) "unversioned enabled config promotes mesaGlThread while keeping other opt-outs"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"atlasLoading":false,"launcher":{"modelUpdateSkip":false,"mesaGlThread":false}}')
        Assert-ManagedLaunch ((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) -contains '-Dturboism.optimization.mesaGlThread=false') "unversioned OFF preset keeps mesaGlThread disabled"
        foreach ($badDefaultsVer in @('0', '-1', '"1"', 'true', 'null')) {
            [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), ('{"optimizationDefaultsVersion":' + $badDefaultsVer + '}'))
            $defaultsVerInvalid = $false
            try { Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome } catch { $defaultsVerInvalid = $true }
            Assert-ManagedLaunch $defaultsVerInvalid "invalid optimizationDefaultsVersion $badDefaultsVer fails closed"
        }
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{}')
        Assert-ManagedLaunch ((Read-CubismMemoryProfile -TurboismHome $zgcHome) -eq "system") "absent launcher.memoryProfile defaults to system"
        Assert-ManagedLaunch ((Read-CubismMemoryProfile -TurboismHome "") -eq "system") "missing home resolves the memory profile to system"
        Assert-ManagedLaunch ((Read-CubismMemoryProfile) -eq "system") "absent argument resolves the memory profile to system"
        $systemTokens = @(Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome)
        Assert-ManagedLaunch (@($systemTokens | Where-Object { $_ -match '(?i)^-Xmx|SoftRefLRUPolicy' }).Count -eq 0) "system memory profile emits no heap or soft-reference option"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"memoryProfile":"system"}}')
        Assert-ManagedLaunch (@((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) | Where-Object { $_ -match '(?i)^-Xmx|SoftRefLRUPolicy' }).Count -eq 0) "explicit system profile still emits no heap option so the official BAT sizing stands"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"memoryProfile":"balanced4g"}}')
        $balancedTokens = @(Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome)
        Assert-ManagedLaunch (($balancedTokens -contains '-Xmx4g') -and ($balancedTokens -notcontains '-XX:SoftRefLRUPolicyMSPerMB=100') -and (@($balancedTokens | Where-Object { $_ -like '-XX:SoftMaxHeapSize=*' }).Count -eq 0)) "balanced4g emits -Xmx4g without soft-reference tuning or SoftMaxHeapSize"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"memoryProfile":"balanced4gFastSoft","zgc":true}}')
        $fastSoftTokens = @(Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome)
        Assert-ManagedLaunch (($fastSoftTokens -contains '-Xmx4g') -and ($fastSoftTokens -contains '-XX:SoftRefLRUPolicyMSPerMB=100') -and ($fastSoftTokens -contains '-XX:+UseZGC')) "balanced4gFastSoft composes with ZGC and adds soft-reference tuning"
        foreach ($brokenProfile in @('"extreme16g"', '42', 'null')) {
            [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), ('{"launcher":{"memoryProfile":' + $brokenProfile + '}}'))
            $brokenTokens = @(Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome)
            Assert-ManagedLaunch (@($brokenTokens | Where-Object { $_ -match '(?i)^-Xmx|SoftRefLRUPolicy' }).Count -eq 0) "malformed memory profile fails closed to system"
        }
        Assert-ManagedLaunch (Test-CubismBatExplicitHeapLimit -Text ("set MAXMEMORY=-Xmx6000m`r`n%JAVA_EXE% -showversion")) "an un-remmed BAT -Xmx is detected as an explicit heap limit"
        Assert-ManagedLaunch (Test-CubismBatExplicitHeapLimit -Text ("%JAVA_EXE% -XX:MaxHeapSize=6g -showversion")) "an explicit MaxHeapSize flag is detected"
        Assert-ManagedLaunch (-not (Test-CubismBatExplicitHeapLimit -Text ("rem set MAXMEMORY=-Xmx%MAX_MEMORY%m`r`nset MAXMEMORY=-XX:MaxRAMPercentage=100`r`n:: -Xmx8g"))) "the stock remmed -Xmx hint does not suppress the managed profile"
        [System.IO.File]::WriteAllText((Join-Path $zgcHome "config.json"), '{"launcher":{"memoryProfile":"balanced4g"}}')
        Assert-ManagedLaunch (@((Get-CubismManagedJdkOptionTokens -TurboismHome $zgcHome) | Where-Object { $_ -match 'add-exports=' }).Count -eq 0) "memory profile does not reintroduce obsolete ASM exports"
    }
    finally { Remove-Item -LiteralPath $zgcHome -Recurse -Force -ErrorAction SilentlyContinue }
    Write-Host "MANAGED_LAUNCH_PARSER_ONLY=PASS"
    exit 0
}

$temp = Join-Path ([System.IO.Path]::GetTempPath()) ("turboism-managed-launch-" + [guid]::NewGuid().ToString("N"))
$turboismHome = Join-Path $temp "Turboism home 空间"
$fixtureBase = Join-Path $temp "fixtures"
$marker = Join-Path $temp "official bat marker.txt"
$fixtureShortcutRoot = ""
$fixtureShortcutRootOwned = $false
$fixtureManagedShortcutDir = ""
$fixtureManagedShortcutDirOwned = $false
$fixtureShortcutDirectoryStubInstalled = $false
$savedShortcutDirectoryResolver = $null
New-Item -ItemType Directory -Path $turboismHome, $fixtureBase -Force | Out-Null

function New-TestPluginJar {
    param([string]$Path, [string]$Id)
    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $parent = Split-Path -Parent $Path
    New-Item -ItemType Directory -Path $parent -Force | Out-Null
    $zip = [System.IO.Compression.ZipFile]::Open($Path, [System.IO.Compression.ZipArchiveMode]::Create)
    try {
        $entry = $zip.CreateEntry("META-INF/turboism/plugin.json")
        $writer = New-Object System.IO.StreamWriter($entry.Open(), (New-Object System.Text.UTF8Encoding($false)))
        try { $writer.Write('{"id":"' + $Id + '","name":"fixture"}') }
        finally { $writer.Dispose() }
    }
    finally { $zip.Dispose() }
}

function New-SyntheticCubism {
    param(
        [string]$Name,
        [string]$Version,
        [bool]$D3D = $false,
        [string]$Parent = "",
        [string]$LeafName = ""
    )
    $base = if ([string]::IsNullOrWhiteSpace($Parent)) { $fixtureBase } else { $Parent }
    $leaf = if ([string]::IsNullOrWhiteSpace($LeafName)) { "$Name Cubism $Version" } else { $LeafName }
    $root = Join-Path $base $leaf
    New-Item -ItemType Directory -Path (Join-Path $root "app\jre\bin"), (Join-Path $root "app\lib") -Force | Out-Null
    Set-Content -LiteralPath (Join-Path $root "CubismEditor5.bat") -Encoding ASCII -Value @(
        "@echo off",
        'cd /d "%~dp0"',
        'set JAVA_EXE=app\jre\bin\java.cmd',
        '>>"%TURBOISM_TEST_OUTPUT%" echo NORMAL=1',
        '>>"%TURBOISM_TEST_OUTPUT%" echo SCRIPT=%~f0',
        '>>"%TURBOISM_TEST_OUTPUT%" echo CWD=%CD%',
        '>>"%TURBOISM_TEST_OUTPUT%" echo JAVA=%JAVA_EXE%',
        '>>"%TURBOISM_TEST_OUTPUT%" echo JDK=%JDK_JAVA_OPTIONS%',
        '>>"%TURBOISM_TEST_OUTPUT%" echo TOOL=%JAVA_TOOL_OPTIONS%',
        '>>"%TURBOISM_TEST_OUTPUT%" echo LEGACY=%_JAVA_OPTIONS%',
        '>>"%TURBOISM_TEST_OUTPUT%" echo ARG1=%~1',
        '%JAVA_EXE% ^',
        '  -showversion ^',
        '  com.live2d.cubism.CECubismEditorApp ^',
        '  "%~f1"',
        'exit /b %ERRORLEVEL%'
    )
    Set-Content -LiteralPath (Join-Path $root "app\jre\bin\java.cmd") -Encoding ASCII -Value @(
        "@echo off",
        '>>"%TURBOISM_TEST_OUTPUT%" echo JAVA_ARGS=%*',
        'exit /b 23'
    )
    Copy-Item -LiteralPath $fixtureProbeJava -Destination (Join-Path $root "app\jre\bin\java.exe")
    $applicationJar = Join-Path $root "app\lib\Live2D_Cubism.jar"
    [System.IO.File]::WriteAllBytes($applicationJar, [byte[]](5, 6, 7, 8))
    $admitted = $Version -in @("5.2.03", "5.3.02", "5.3.03")
    $probeResult = [ordered]@{
        schemaVersion = 2
        identity = @{ version = $Version }
        runtimeAdmitted = $admitted
        status = $(if ($admitted) { "COMPATIBLE" } else { "REJECTED" })
        reason = "Synthetic subprocess probe fixture; not actual artifact verification."
    }
    [System.IO.File]::WriteAllText($applicationJar + ".fixture-probe.json",
        ($probeResult | ConvertTo-Json -Depth 4 -Compress), (New-Object System.Text.UTF8Encoding($false)))
    if ($D3D) {
        # D3D follows the same admitted BAT structure as the real official entry.
        $d3dText = [System.IO.File]::ReadAllText((Join-Path $root "CubismEditor5.bat"))
        Set-Content -LiteralPath (Join-Path $root "CubismEditor5_D3D.bat") -Encoding ASCII -Value $d3dText.Replace('echo NORMAL=1', 'echo D3D=1')
    }
    return $root
}

try {
    # The parent resolver scriptblock cannot cross a PowerShell process boundary.
    # This executable models probe transport/envelope and argument echo only;
    # it never loads placeholder JARs or changes production admission code.
    $fixtureProbeJava = Join-Path $temp "synthetic-probe.exe"
    Add-Type -Language CSharp -OutputType ConsoleApplication -OutputAssembly $fixtureProbeJava -TypeDefinition @'
using System;
using System.IO;
public static class SyntheticCubismProbe {
    public static int Main(string[] args) {
        if (args.Length == 4 && args[0] == "-cp" &&
            args[2] == "dev.turboism.mapping.verification.compat.CubismHostProbeCli") {
            string result = args[3] + ".fixture-probe.json";
            if (!File.Exists(result)) return 2;
            Console.Write(File.ReadAllText(result));
            return 0;
        }
        if (Array.IndexOf(args, "dev.turboism.update.FrameworkUpdateHelper") >= 0) {
            // Synthetic launch-lease helper: echo its arguments and return a configurable exit code.
            // This is a mock, not a real Java helper, and it never loads placeholder JARs.
            string marker = Environment.GetEnvironmentVariable("TURBOISM_TEST_OUTPUT");
            if (String.IsNullOrEmpty(marker)) return 64;
            File.AppendAllText(marker, "HELPER_ARGS=" + String.Join(" ", args) + Environment.NewLine,
                System.Text.Encoding.Default);
            string exitEnv = Environment.GetEnvironmentVariable("TURBOISM_TEST_HELPER_EXIT");
            int exitCode = 10;
            if (!String.IsNullOrEmpty(exitEnv)) int.TryParse(exitEnv, out exitCode);
            return exitCode;
        }
        if (Array.IndexOf(args, "com.live2d.cubism.CECubismEditorApp") >= 0) {
            string marker = Environment.GetEnvironmentVariable("TURBOISM_TEST_OUTPUT");
            if (String.IsNullOrEmpty(marker)) return 64;
            File.AppendAllText(marker, "JAVA_ARGS=" + String.Join(" ", args) + Environment.NewLine,
                System.Text.Encoding.Default);
            return 23;
        }
        // Never masquerade as a real JVM in the separate Java-17 parser regression.
        return 64;
    }
}
'@
    [System.IO.File]::WriteAllBytes((Join-Path $turboismHome "turboism-agent.jar"), [byte[]](9, 8, 7, 6))
    $defaultConfig = [ordered]@{
        format = "turboism.runtime.config"
        schemaVersion = 1
        worktreeId = "turboism-runtime"
        pluginDirs = @("plugins")
        launcher = [ordered]@{ cubismJvm = "graalvm" }
    }
    [System.IO.File]::WriteAllText(
        (Join-Path $turboismHome "config.json"),
        ($defaultConfig | ConvertTo-Json -Depth 4 -Compress),
        (New-Object System.Text.UTF8Encoding($false))
    )
    $root52 = New-SyntheticCubism -Name "Live2D" -Version "5.2.03"
    $root53 = New-SyntheticCubism -Name "Live2D" -Version "5.3.02" -D3D $true
    # Same version, deliberately different root: otherwise the dedupe fixture aliases $root53 itself.
    $root53DuplicateVersion = New-SyntheticCubism -Name "Live2D" -Version "5.3.02" -Parent (Join-Path $fixtureBase "second-install")
    $hyphenD3DRoot = New-SyntheticCubism -Name "Live2D" -Version "5.3.03" -D3D $true
    Move-Item -LiteralPath (Join-Path $hyphenD3DRoot "CubismEditor5_D3D.bat") `
        -Destination (Join-Path $hyphenD3DRoot "CubismEditor5-D3D.bat")
    $unsupportedPatch = New-SyntheticCubism -Name "Live2D" -Version "5.3.01"
    $unsupported = New-SyntheticCubism -Name "fixture unsupported" -Version "5.4.00"
    $patchless53 = New-SyntheticCubism -Name "placeholder" -Version "5.3.02" -LeafName "Cubism 5.3"
    $resolvedVersions = @{}
    $resolvedVersions[(Join-Path $root52 "app\lib\Live2D_Cubism.jar").ToUpperInvariant()] = "5.2.03"
    $resolvedVersions[(Join-Path $root53 "app\lib\Live2D_Cubism.jar").ToUpperInvariant()] = "5.3.02"
    $resolvedVersions[(Join-Path $root53DuplicateVersion "app\lib\Live2D_Cubism.jar").ToUpperInvariant()] = "5.3.02"
    $resolvedVersions[(Join-Path $hyphenD3DRoot "app\lib\Live2D_Cubism.jar").ToUpperInvariant()] = "5.3.03"
    $resolvedVersions[(Join-Path $patchless53 "app\lib\Live2D_Cubism.jar").ToUpperInvariant()] = "5.3.02"
    $script:CubismArtifactVersionResolver = {
        param([string]$Java, [string]$ApplicationJar, [string]$TurboismHome)
        $key = [System.IO.Path]::GetFullPath($ApplicationJar).ToUpperInvariant()
        if ($resolvedVersions.ContainsKey($key)) { return $resolvedVersions[$key] }
        return $null
    }

    $scanDrive = Join-Path $temp "D-shaped-drive"
    $scanProgramFiles = Join-Path $scanDrive "Program Files"
    New-Item -ItemType Directory -Path $scanProgramFiles, (Join-Path $scanProgramFiles "Live2D") -Force | Out-Null
    foreach ($index in 1..96) {
        New-Item -ItemType Directory -Path (Join-Path $scanProgramFiles ("unrelated-{0:D3}" -f $index)) -Force | Out-Null
    }
    $directScanRoot = New-SyntheticCubism -Name "Live2D" -Version "5.3.02" -Parent $scanProgramFiles
    $nestedScanRoot = New-SyntheticCubism -Name "placeholder" -Version "5.2.03" -Parent (Join-Path $scanProgramFiles "Live2D") -LeafName "Cubism 5.2.03"
    $shallowRoots = @(Get-CubismShallowDiscoveryRoots -DriveRoots @($scanDrive))
    Assert-ManagedLaunch (@($shallowRoots | Where-Object { $_ -ieq (ConvertTo-CubismCanonicalRoot $directScanRoot) }).Count -eq 1) "fixed-drive traversal finds direct Live2D Cubism 5.3 in a synthetic drive-shaped tree"
    Assert-ManagedLaunch (@($shallowRoots | Where-Object { $_ -ieq (ConvertTo-CubismCanonicalRoot $nestedScanRoot) }).Count -eq 1) "fixed-drive traversal finds nested Live2D/Cubism 5.2.03"
    Assert-ManagedLaunch (@($shallowRoots | Where-Object { $_ -match '(?i)unrelated-' }).Count -eq 0) "unrelated directory names do not consume candidate results"
    $reparseScanRoot = Join-Path $scanProgramFiles "Live2D Cubism 5.2.03"
    $reparseCreated = $false
    try {
        New-Item -ItemType SymbolicLink -Path $reparseScanRoot -Target $nestedScanRoot -ErrorAction Stop | Out-Null
        $reparseCreated = $true
        $reparseRoots = @(Get-CubismShallowDiscoveryRoots -DriveRoots @($scanDrive))
        Assert-ManagedLaunch (@($reparseRoots | Where-Object { $_ -ieq (ConvertTo-CubismCanonicalRoot $reparseScanRoot) }).Count -eq 0) "reparse-point discovery entries are ignored"
    }
    catch { Write-Host "ok: reparse-point fixture unavailable on this Windows host" }
    finally {
        if ($reparseCreated) {
            try {
                [System.IO.Directory]::Delete($reparseScanRoot)
            }
            catch { Write-Host "ok: reparse-point fixture cleanup deferred to temporary-root cleanup" }
        }
    }

    # Keep the fixture hermetic: candidate inventory receives only synthetic roots.
    $roots = @($root53, $root52, $root53.ToUpperInvariant(), $root53DuplicateVersion)
    $candidates = Get-CubismInstallations -Roots $roots
    Assert-ManagedLaunch (@($candidates).Count -eq 3) "case-insensitive root dedupe keeps two exact 5.3.02 installs"
    Assert-ManagedLaunch (@($candidates | Where-Object { $_.Selectable }).Count -eq 3) "exact reviewed 5.2.03 and 5.3.02 artifacts pass admission"
    Assert-ManagedLaunch ($candidates[0].Version -eq "5.2.03" -and $candidates[1].Version -eq "5.3.02") "inventory order retains exact artifact version then canonical path"
    $patchlessCandidate = New-CubismInstallationCandidate -Root $patchless53
    Assert-ManagedLaunch ($patchlessCandidate.Selectable -and $patchlessCandidate.Version -eq "5.3.02") "patchless Cubism 5.3 directory resolves the exact version from its application artifact"
    Assert-ManagedLaunch (@($candidates | Where-Object { $_.D3DBat }).Count -eq 1) "D3D BAT is an optional separately named entry"
    $hyphenD3DCandidate = New-CubismInstallationCandidate -Root $hyphenD3DRoot
    Assert-ManagedLaunch ($hyphenD3DCandidate.D3DBat -like '*CubismEditor5-D3D.bat') "hyphenated official D3D BAT is discovered"
    $env:TURBOISM_TEST_OUTPUT = $marker
    $hyphenD3DExit = Invoke-CubismOfficialBat `
        -OfficialBat $hyphenD3DCandidate.D3DBat `
        -CubismRoot $hyphenD3DRoot `
        -TurboismHome $turboismHome `
        -Agent (Join-Path $turboismHome "turboism-agent.jar")
    Assert-ManagedLaunch ($hyphenD3DExit -eq 23) "hyphenated official D3D BAT is admitted for launch"
    Remove-Item Env:TURBOISM_TEST_OUTPUT -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $marker -Force -ErrorAction SilentlyContinue

    $discoveryHome = Join-Path $temp "installer discovery home"
    New-Item -ItemType Directory -Path $discoveryHome -Force | Out-Null
    $discoveryReport = Join-Path $discoveryHome "cubism-scan.result"
    Copy-Item -LiteralPath (Join-Path $turboismHome "turboism-agent.jar") -Destination (Join-Path $discoveryHome "turboism-agent.jar")
    Write-CubismInstallerDiscoveryReport `
        -TurboismHome $discoveryHome `
        -OutputPath $discoveryReport `
        -Roots @($root52, $root53, $hyphenD3DRoot, $unsupportedPatch, $unsupported) | Out-Null
    $discoveryLines = @([System.IO.File]::ReadAllLines($discoveryReport, [System.Text.Encoding]::Unicode))
    Assert-ManagedLaunch ($discoveryLines[0] -eq "TURBOISM_CUBISM_SCAN_V1" -and $discoveryLines[-1] -eq "END") "installer discovery report has a complete versioned envelope"
    Assert-ManagedLaunch (@($discoveryLines | Where-Object { $_ -eq "RESULT|OK|3|2" }).Count -eq 1) "installer discovery report counts exact supported and unsupported artifacts"
    Assert-ManagedLaunch (@($discoveryLines | Where-Object { $_ -like "DISPLAY|*5.2.03*" }).Count -eq 1) "installer discovery report displays exact Cubism 5.2.03"
    Assert-ManagedLaunch (@($discoveryLines | Where-Object { $_ -like "DISPLAY|*5.3.02*" }).Count -eq 1) "installer discovery report displays exact Cubism 5.3.02"
    Assert-ManagedLaunch (@($discoveryLines | Where-Object { $_ -like "DISPLAY|*5.3.03*" }).Count -eq 1) "installer discovery report displays exact Cubism 5.3.03"
    Assert-ManagedLaunch (@($discoveryLines | Where-Object { $_ -like "DISPLAY|*unsupported*" -or $_ -like "DISPLAY|*Unsupported*" -or $_ -like "DISPLAY|*不支持*" -or $_ -like "DISPLAY|*未対応*" }).Count -eq 2) "installer discovery report keeps unreviewed artifacts visible and unsupported"
    Assert-ManagedLaunch (@($discoveryLines | Where-Object { $_ -like "DISPLAY|* — *" }).Count -eq 0) "installer discovery display records omit per-path explanations"
    $discoveryFiles = @(Get-ChildItem -LiteralPath $discoveryHome -File -Force)
    Assert-ManagedLaunch ($discoveryFiles.Count -eq 3 -and
        (Test-Path -LiteralPath ($discoveryReport + '.json')) -and
        @($discoveryFiles | Where-Object { $_.Name -like '*.tmp' }).Count -eq 0) "installer discovery publishes its atomic report and snapshot beside the verifier"
    $snapshotRecords = @($discoveryLines | Where-Object { $_ -match '^SNAPSHOT\|[0-9a-fA-F]{64}$' })
    Assert-ManagedLaunch ($snapshotRecords.Count -eq 1 -and $snapshotRecords[0].Substring(9) -ieq (Get-CubismSha256 ($discoveryReport + '.json'))) "discovery report binds the structured snapshot bytes"
    Assert-ManagedLaunch (-not (Test-Path -LiteralPath (Join-Path $discoveryHome "cubism-installations.json"))) "installer discovery creates no managed installation state"

    $initial = Merge-CubismSelection -Candidates $candidates -SavedInstallations @()
    Assert-ManagedLaunch (@($initial | Where-Object { -not $_.Selected }).Count -eq 0) "initial supported inventory is all-selected"
    $initial[1].Selected = $false
    Write-CubismInstallationState -StatePath (Join-Path $turboismHome "cubism-installations.json") -Candidates $initial
    $statePath = Join-Path $turboismHome "cubism-installations.json"
    $saved = Read-CubismInstallationState -StatePath $statePath
    Assert-ManagedLaunch ($saved.Valid -and @($saved.Installations).Count -eq 3) "bounded state round-trips three installation entries"
    Assert-ManagedLaunch (@($saved.Installations | Where-Object { $_.Root -eq (ConvertTo-CubismCanonicalRoot $root53) }).Count -eq 1) "family installation root round-trips through state"
    Set-Content -LiteralPath $statePath -Value '{"format":"turboism.cubism.installation-state","schemaVersion":1,"installations":[]' -Encoding ASCII
    $malformedState = Read-CubismInstallationState -StatePath $statePath
    Assert-ManagedLaunch (-not $malformedState.Valid -and @($malformedState.ManagedShortcuts).Count -eq 0) "malformed state fails closed without shortcut authority"
    [System.IO.File]::WriteAllBytes($statePath, [byte[]](New-Object byte[] 65537))
    $oversizedState = Read-CubismInstallationState -StatePath $statePath
    Assert-ManagedLaunch (-not $oversizedState.Valid) "oversized state is rejected before parsing"
    Write-CubismInstallationState -StatePath $statePath -Candidates $initial
    $beforeWriteCap = (Get-FileHash -LiteralPath $statePath -Algorithm SHA256).Hash
    $writeCapCandidates = @(0..255 | ForEach-Object {
        [pscustomobject]@{ CanonicalRoot = "C:\Turboism-write-cap-$($_)-$('x' * 220)"; Version = "5.3.02"; Selected = $true }
    })
    $writeCapThrew = $false
    try { Write-CubismInstallationState -StatePath $statePath -Candidates $writeCapCandidates } catch { $writeCapThrew = $true }
    Assert-ManagedLaunch ($writeCapThrew) "state writer rejects the UTF-8 byte cap"
    Assert-ManagedLaunch ((Get-FileHash -LiteralPath $statePath -Algorithm SHA256).Hash -eq $beforeWriteCap) "failed state write preserves prior ownership state"
    $saved = Read-CubismInstallationState -StatePath $statePath
    $savedRoots = @($saved.Installations | ForEach-Object { $_.Root })
    $withNewRoots = @($savedRoots + $root52 + $root53 + $root53DuplicateVersion + $hyphenD3DRoot + $unsupportedPatch + $unsupported)
    $withNew = Get-CubismInstallations -Roots $withNewRoots
    $merged = Merge-CubismSelection -Candidates $withNew -SavedInstallations $saved.Installations
    Assert-ManagedLaunch (@($merged | Where-Object { $_.CanonicalRoot -eq (ConvertTo-CubismCanonicalRoot $root53) -and $_.Selected }).Count -eq 0) "saved deselection is preserved"
    Assert-ManagedLaunch (@($merged | Where-Object { $_.CanonicalRoot -eq (ConvertTo-CubismCanonicalRoot $hyphenD3DRoot) -and $_.Selected }).Count -eq 1) "truly new exact supported candidate defaults selected"
    Assert-ManagedLaunch (@($merged | Where-Object { $_.CanonicalRoot -eq (ConvertTo-CubismCanonicalRoot $unsupportedPatch) -and $_.Selected }).Count -eq 0) "unsupported 5.3.01 patch is never selected"
    Assert-ManagedLaunch (@($merged | Where-Object { $_.CanonicalRoot -eq (ConvertTo-CubismCanonicalRoot $unsupported) -and $_.Selected }).Count -eq 0) "unsupported family candidate is never selected"

    $badPatchCandidate = New-CubismInstallationCandidate -Root $unsupportedPatch
    Assert-ManagedLaunch (-not $badPatchCandidate.Selectable -and $badPatchCandidate.Status -eq "Unsupported") "unsupported patch candidate fails closed"
    $badCandidate = New-CubismInstallationCandidate -Root $unsupported
    Assert-ManagedLaunch (-not $badCandidate.Selectable -and $badCandidate.Status -eq "Unsupported") "unsupported family candidate fails closed"
    $currentPowerShell = (Get-Process -Id $PID).Path
    if ([string]::IsNullOrWhiteSpace($currentPowerShell)) { throw "cannot resolve the current PowerShell executable" }
    $oneSelected = @($initial | ForEach-Object {
        [pscustomobject]@{
            CanonicalRoot = $_.CanonicalRoot
            Version = $_.Version
            Selected = $_.CanonicalRoot -eq (ConvertTo-CubismCanonicalRoot $root53)
        }
    })
    Write-CubismInstallationState -StatePath $statePath -Candidates $oneSelected
    $explicitProbeConfig = [ordered]@{
        format = "turboism.runtime.config"
        schemaVersion = 1
        worktreeId = "turboism-runtime"
        pluginDirs = @("plugins")
        launcher = [ordered]@{ cubismJvm = "bundled" }
    }
    [System.IO.File]::WriteAllText(
        (Join-Path $turboismHome "config.json"),
        ($explicitProbeConfig | ConvertTo-Json -Depth 4 -Compress),
        (New-Object System.Text.UTF8Encoding($false))
    )
    $explicitProbeJava = Join-Path $temp "explicit graalvm\bin\java.exe"
    New-Item -ItemType Directory -Path (Split-Path -Parent $explicitProbeJava) -Force | Out-Null
    [System.IO.File]::WriteAllBytes($explicitProbeJava, [byte[]](31, 32, 33, 34))
    [System.IO.File]::WriteAllText(
        (Join-Path $temp "explicit graalvm\release"),
        "IMPLEMENTOR=`"GraalVM Community`"`r`nJAVA_VERSION=`"25.0.4`"`r`nGRAALVM_VERSION=`"25.2.4`"`r`n",
        (New-Object System.Text.UTF8Encoding($false))
    )
    $oneGenericArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -CubismJava "{2}" -ProbeOnly' -f (Join-Path $scriptDir "launch-cubism-turboism.ps1"), $turboismHome, $explicitProbeJava
    $oneGenericProcess = Start-Process -FilePath $currentPowerShell -ArgumentList $oneGenericArgs -Wait -PassThru -NoNewWindow
    Assert-ManagedLaunch ($oneGenericProcess.ExitCode -eq 0) "explicit compatible GraalVM overrides the persisted bundled recovery choice"
    $explicitGenericJava = Join-Path $temp "explicit generic jdk\bin\java.exe"
    New-Item -ItemType Directory -Path (Split-Path -Parent $explicitGenericJava) -Force | Out-Null
    [System.IO.File]::WriteAllBytes($explicitGenericJava, [byte[]](35, 36, 37, 38))
    [System.IO.File]::WriteAllText(
        (Join-Path $temp "explicit generic jdk\release"),
        "IMPLEMENTOR=`"Eclipse Adoptium`"`r`nJAVA_VERSION=`"17.0.14`"`r`n",
        (New-Object System.Text.UTF8Encoding($false))
    )
    $explicitGenericArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -CubismJava "{2}" -ProbeOnly' -f (Join-Path $scriptDir "launch-cubism-turboism.ps1"), $turboismHome, $explicitGenericJava
    $explicitGenericProcess = Start-Process -FilePath $currentPowerShell -ArgumentList $explicitGenericArgs -Wait -PassThru -NoNewWindow
    Assert-ManagedLaunch ($explicitGenericProcess.ExitCode -eq 0) "explicit generic Cubism Java remains an advanced one-launch override"
    $nonJavaExplicitArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -CubismJava "{2}" -ProbeOnly' -f (Join-Path $scriptDir "launch-cubism-turboism.ps1"), $turboismHome, (Get-Process -Id $PID).Path
    $nonJavaExplicitProcess = Start-Process -FilePath $currentPowerShell -ArgumentList $nonJavaExplicitArgs -Wait -PassThru -NoNewWindow
    Assert-ManagedLaunch ($nonJavaExplicitProcess.ExitCode -ne 0) "explicit non-Java executable is rejected instead of being invoked as a JVM"
    $missingExplicitArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -CubismJava "{2}" -ProbeOnly' -f (Join-Path $scriptDir "launch-cubism-turboism.ps1"), $turboismHome, (Join-Path $temp "missing-java.exe")
    $missingExplicitProcess = Start-Process -FilePath $currentPowerShell -ArgumentList $missingExplicitArgs -Wait -PassThru -NoNewWindow
    Assert-ManagedLaunch ($missingExplicitProcess.ExitCode -ne 0) "explicit missing Cubism Java fails instead of being silently replaced"
    [System.IO.File]::WriteAllText(
        (Join-Path $turboismHome "config.json"),
        ($defaultConfig | ConvertTo-Json -Depth 4 -Compress),
        (New-Object System.Text.UTF8Encoding($false))
    )
    $aliasProbeHome = Join-Path $temp "configurator alias probe"
    New-Item -ItemType Directory -Path $aliasProbeHome -Force | Out-Null
    $aliasProbeArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -Cleanup' -f (Join-Path $scriptDir "configure_turboism.ps1"), $aliasProbeHome
    $aliasProbeProcess = Start-Process -FilePath $currentPowerShell -ArgumentList $aliasProbeArgs -Wait -PassThru -NoNewWindow
    Assert-ManagedLaunch ($aliasProbeProcess.ExitCode -eq 0) "configurator public -Home alias binds and cleanup succeeds"

    $retirementHome = Join-Path $temp "retirement helper home"
    $retirementPlugins = Join-Path $retirementHome "plugins"
    $retiredJar = Join-Path $retirementPlugins "renamed-retired.jar"
    $foreignJar = Join-Path $retirementPlugins "log-filter.jar"
    New-TestPluginJar -Path $retiredJar -Id "dev.turboism.plugin.logfilter"
    New-TestPluginJar -Path $foreignJar -Id "dev.turboism.plugin.foreign"
    $retireArgs = '-NoProfile -NonInteractive -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -RetirePlugins' -f (Join-Path $scriptDir "configure_turboism.ps1"), $retirementHome
    $retireProcess = Start-Process -FilePath $currentPowerShell -ArgumentList $retireArgs -Wait -PassThru -NoNewWindow
    Assert-ManagedLaunch ($retireProcess.ExitCode -eq 0) "configurator retirement mode succeeds"
    Assert-ManagedLaunch (-not (Test-Path -LiteralPath $retiredJar)) "retirement uses embedded id even when the JAR is renamed"
    Assert-ManagedLaunch (Test-Path -LiteralPath $foreignJar) "retirement preserves a historical filename carrying a foreign id"

    $invalidState = [ordered]@{
        format = "turboism.cubism.installation-state"
        schemaVersion = 1
        installations = @(
            [ordered]@{ root = $root53; version = "5.3.02"; selected = $true }
            [ordered]@{ root = $unsupported; version = "5.4"; selected = $true }
        )
        managedShortcuts = @()
    }
    [System.IO.File]::WriteAllText($statePath, ($invalidState | ConvertTo-Json -Depth 5 -Compress), (New-Object System.Text.UTF8Encoding($false)))
    Remove-Item -LiteralPath $marker -Force -ErrorAction SilentlyContinue
    $stateLauncher = Join-Path $scriptDir "launch-cubism-turboism.ps1"
    $invalidStateArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}"' -f $stateLauncher, $turboismHome
    $invalidStateProcess = Start-Process -FilePath $currentPowerShell -ArgumentList $invalidStateArgs -Wait -PassThru -NoNewWindow
    Assert-ManagedLaunch ($invalidStateProcess.ExitCode -ne 0) "valid plus stale selected state fails closed"
    Assert-ManagedLaunch (-not (Test-Path -LiteralPath $marker)) "invalid selected state fails before official BAT invocation"
    [System.IO.File]::WriteAllText($statePath, '{"format":"turboism.cubism.installation-state","schemaVersion":1,"installations":[]', (New-Object System.Text.UTF8Encoding($false)))
    Remove-Item -LiteralPath $marker -Force -ErrorAction SilentlyContinue
    $malformedStateArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -ProbeOnly' -f $stateLauncher, $turboismHome
    $malformedInfo = New-Object System.Diagnostics.ProcessStartInfo
    $malformedInfo.FileName = $currentPowerShell
    $malformedInfo.Arguments = $malformedStateArgs
    $malformedInfo.UseShellExecute = $false
    $malformedInfo.RedirectStandardOutput = $true
    $malformedInfo.RedirectStandardError = $true
    $malformedProcess = New-Object System.Diagnostics.Process
    $malformedProcess.StartInfo = $malformedInfo
    [void]$malformedProcess.Start()
    $malformedOutput = $malformedProcess.StandardOutput.ReadToEnd() + $malformedProcess.StandardError.ReadToEnd()
    $malformedProcess.WaitForExit()
    Assert-ManagedLaunch ($malformedProcess.ExitCode -ne 0 -and $malformedOutput -match 'Managed Cubism state is invalid|托管 Cubism 状态无效|管理対象 Cubism の状態が不正') "malformed state fails as localized StateInvalid"
    Assert-ManagedLaunch (-not (Test-Path -LiteralPath $marker)) "malformed state fails before official BAT invocation"
    Write-CubismInstallationState -StatePath $statePath -Candidates $initial

    $manualPolicyRoot = Join-Path $temp "saved-only Live2D Cubism 5.2.03"
    $autoPolicyRoot = Join-Path $temp "automatic Live2D Cubism 5.3.02"
    $manualPolicy = [pscustomobject]@{
        Root = $manualPolicyRoot; CanonicalRoot = (ConvertTo-CubismCanonicalRoot $manualPolicyRoot); Key = (Get-CubismRootKey $manualPolicyRoot)
        Version = "5.2.03"; Selectable = $true; Selected = $true
    }
    $autoPolicy = [pscustomobject]@{
        Root = $autoPolicyRoot; CanonicalRoot = (ConvertTo-CubismCanonicalRoot $autoPolicyRoot); Key = (Get-CubismRootKey $autoPolicyRoot)
        Version = "5.3.02"; Selectable = $true; Selected = $true
    }
    $policyState = @(
        [pscustomobject]@{ Root = $manualPolicyRoot; Version = "5.2.03"; Selected = $true }
        [pscustomobject]@{ Root = $autoPolicyRoot; Version = "5.3.02"; Selected = $true }
    )
    $policyResult = Remove-CubismCandidateEntries -Candidates @($manualPolicy, $autoPolicy) `
        -RemoveKeys @($manualPolicy.Key, $autoPolicy.Key) -StateInstallations $policyState `
        -AutomaticRootKeys @($autoPolicy.Key)
    Assert-ManagedLaunch (@($policyResult.Candidates | Where-Object { $_.Key -eq $manualPolicy.Key }).Count -eq 0) "saved-only valid manual root is forgotten"
    Assert-ManagedLaunch (@($policyResult.Candidates | Where-Object { $_.Key -eq $autoPolicy.Key -and -not $_.Selected }).Count -eq 1) "automatic valid root remains visible deselected"
    Assert-ManagedLaunch (@($policyResult.StateInstallations | Where-Object { $_.Root -eq $autoPolicyRoot -and -not $_.Selected }).Count -eq 1) "automatic deselection is persisted for rescan prevention"
    Assert-ManagedLaunch (@($policyResult.StateInstallations | Where-Object { $_.Root -eq $manualPolicyRoot }).Count -eq 0) "forgotten manual root is removed from saved state"

    $shortcutDir = Join-Path $temp "Start Menu\Turboism"
    $resolvedOverride = Get-CubismShortcutDirectory -Override ($shortcutDir + [System.IO.Path]::DirectorySeparatorChar)
    Assert-ManagedLaunch ($resolvedOverride -eq [System.IO.Path]::GetFullPath($shortcutDir).TrimEnd('\', '/')) "explicit shortcut directory override is normalized to an absolute path"
    $programsDirectory = [Environment]::GetFolderPath("Programs")
    if (-not [string]::IsNullOrWhiteSpace($programsDirectory)) {
        Assert-ManagedLaunch ((Get-CubismShortcutDirectory) -eq [System.IO.Path]::GetFullPath((Join-Path $programsDirectory "Turboism")).TrimEnd('\', '/')) "default shortcut directory is current-user Programs/Turboism"
    }
    $managedShortcutName = Get-CubismShortcutName $candidates[0]
    $managedShortcut = Join-Path $shortcutDir $managedShortcutName
    Assert-ManagedLaunch ($managedShortcutName -notmatch '\s') "managed shortcut filenames contain no whitespace"
    Assert-ManagedLaunch ((Get-CubismShortcutName $candidates[1]) -ne (Get-CubismShortcutName $candidates[2])) "duplicate installations get distinct shortcut identities"
    $unrelatedShortcut = Join-Path $shortcutDir "Turboism Configurator.lnk"
    $outsideShortcut = Join-Path $temp "outside.lnk"
    New-Item -ItemType Directory -Path $shortcutDir -Force | Out-Null
    Set-Content -LiteralPath $managedShortcut -Value "managed" -Encoding ASCII
    Set-Content -LiteralPath $unrelatedShortcut -Value "configure" -Encoding ASCII
    Set-Content -LiteralPath $outsideShortcut -Value "outside" -Encoding ASCII
    $ownedShortcutCleanup = @(Remove-CubismManagedShortcuts -Paths @($managedShortcut) -Directory $shortcutDir)
    Assert-ManagedLaunch ($ownedShortcutCleanup.Count -eq 0) "owned shortcut cleanup reports no failure"
    Assert-ManagedLaunch (-not (Test-Path -LiteralPath $managedShortcut)) "stale managed shortcut is removed"
    $unownedShortcutCleanup = @(Remove-CubismManagedShortcuts -Paths @($unrelatedShortcut, $outsideShortcut) -Directory $shortcutDir)
    Assert-ManagedLaunch ($unownedShortcutCleanup.Count -eq 2) "unowned shortcut cleanup reports every rejected path"
    Assert-ManagedLaunch ((Test-Path -LiteralPath $unrelatedShortcut) -and (Test-Path -LiteralPath $outsideShortcut)) "shortcut cleanup is confined to owned entries"

    $comShortcut = $null
    try {
        $comShortcut = New-CubismManagedShortcut -TurboismHome $turboismHome -Candidate $candidates[0] -Variant "normal" -ShortcutDirectory $shortcutDir
        Assert-ManagedLaunch (Test-Path -LiteralPath $comShortcut -PathType Leaf) "COM creates a real managed .lnk in the bounded directory"
        Assert-ManagedLaunch (@(Remove-CubismManagedShortcuts -Paths @($comShortcut) -Directory $shortcutDir).Count -eq 0) "COM-created shortcut is removed through the same ownership guard"
    }
    catch {
        if ($env:OS -eq "Windows_NT") { throw }
        Write-Host "ok: COM shortcut workflow not available on this host"
    }

    $bat = Join-Path $root53 "CubismEditor5.bat"
    $d3dBat = Join-Path $root53 "CubismEditor5_D3D.bat"
    $agent = Join-Path $turboismHome "turboism-agent.jar"
    $beforeBat = (Get-FileHash -LiteralPath $bat -Algorithm SHA256).Hash
    $beforeD3D = (Get-FileHash -LiteralPath $d3dBat -Algorithm SHA256).Hash
    $beforeAgent = (Get-FileHash -LiteralPath $agent -Algorithm SHA256).Hash
    $applicationJar = Join-Path $root53 "app\lib\Live2D_Cubism.jar"
    $beforeApplicationJar = (Get-FileHash -LiteralPath $applicationJar -Algorithm SHA256).Hash
    $emptyPreferenceHome = Join-Path $temp "empty preference home"
    New-Item -ItemType Directory -Path $emptyPreferenceHome -Force | Out-Null
    Assert-ManagedLaunch ((Read-CubismJvmPreference -TurboismHome $emptyPreferenceHome) -eq "bundled") "missing config defaults Cubism to bundled Java"
    $legacyConfig = [ordered]@{ launcher = [ordered]@{ cubismJvm = "graalvm" } }
    [System.IO.File]::WriteAllText(
        (Join-Path $emptyPreferenceHome "config.json"),
        ($legacyConfig | ConvertTo-Json -Depth 3 -Compress),
        (New-Object System.Text.UTF8Encoding($false))
    )
    Assert-ManagedLaunch ((Read-CubismGraalVmPath -TurboismHome $emptyPreferenceHome) -eq "") "config without optional custom GraalVM path remains compatible under strict mode"
    $oldCubismJavaEnvironment = $env:TURBOISM_CUBISM_JAVA
    $oldTurboismGraalHome = $env:TURBOISM_GRAALVM_HOME
    $oldGraalHome = $env:GRAALVM_HOME
    try {
        Remove-Item Env:TURBOISM_CUBISM_JAVA -ErrorAction SilentlyContinue
        Remove-Item Env:TURBOISM_GRAALVM_HOME -ErrorAction SilentlyContinue
        Remove-Item Env:GRAALVM_HOME -ErrorAction SilentlyContinue
        $incompatibleHome = Join-Path $temp "incompatible graal home"
        $incompatibleJava = Join-Path $incompatibleHome "bin\java.exe"
        New-Item -ItemType Directory -Path (Split-Path -Parent $incompatibleJava) -Force | Out-Null
        [System.IO.File]::WriteAllBytes($incompatibleJava, [byte[]](41, 42, 43, 44))
        [System.IO.File]::WriteAllText(
            (Join-Path $incompatibleHome "release"),
            "IMPLEMENTOR=`"Other VM`"`r`nJAVA_VERSION=`"25.0.4`"`r`n",
            (New-Object System.Text.UTF8Encoding($false))
        )
        $env:GRAALVM_HOME = $incompatibleHome
        $fallbackProbeHome = Join-Path $temp "fallback probe home"
        New-Item -ItemType Directory -Path $fallbackProbeHome -Force | Out-Null
        [System.IO.File]::Copy((Join-Path $turboismHome "turboism-agent.jar"), (Join-Path $fallbackProbeHome "turboism-agent.jar"))
        $fallbackConfig = [ordered]@{
            format = "turboism.runtime.config"; schemaVersion = 1
            worktreeId = "turboism-runtime"; pluginDirs = @("plugins")
            launcher = [ordered]@{
                cubismJvm = "graalvm"
                graalVmPath = (Join-Path $fallbackProbeHome "missing custom graalvm")
            }
        }
        [System.IO.File]::WriteAllText(
            (Join-Path $fallbackProbeHome "config.json"),
            ($fallbackConfig | ConvertTo-Json -Depth 4 -Compress),
            (New-Object System.Text.UTF8Encoding($false))
        )
        $fallbackStateCandidates = @($initial | ForEach-Object {
            [pscustomobject]@{
                CanonicalRoot = $_.CanonicalRoot; Version = $_.Version
                Selected = $_.CanonicalRoot -eq (ConvertTo-CubismCanonicalRoot $root53)
            }
        })
        Write-CubismInstallationState -StatePath (Join-Path $fallbackProbeHome "cubism-installations.json") -Candidates $fallbackStateCandidates
        $fallbackArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -ProbeOnly' -f (Join-Path $scriptDir "launch-cubism-turboism.ps1"), $fallbackProbeHome
        $fallbackInfo = New-Object System.Diagnostics.ProcessStartInfo
        $fallbackInfo.FileName = $currentPowerShell
        $fallbackInfo.Arguments = $fallbackArgs
        $fallbackInfo.UseShellExecute = $false
        $fallbackInfo.RedirectStandardOutput = $true
        $fallbackInfo.RedirectStandardError = $true
        $fallbackProcess = New-Object System.Diagnostics.Process
        $fallbackProcess.StartInfo = $fallbackInfo
        [void]$fallbackProcess.Start()
        $fallbackOutput = $fallbackProcess.StandardOutput.ReadToEnd() + $fallbackProcess.StandardError.ReadToEnd()
        $fallbackProcess.WaitForExit()
        Assert-ManagedLaunch ($fallbackProcess.ExitCode -eq 0) "missing or incompatible GraalVM falls back to Cubism bundled Java"
        Assert-ManagedLaunch ($fallbackOutput -match [regex]::Escape((Join-Path $root53 "app\jre\bin\java.exe"))) "fallback reports Cubism bundled Java"
        Assert-ManagedLaunch ($fallbackOutput -match 'graalvm.org/downloads') "fallback warning includes the official GraalVM download URL"
    }
    finally {
        if ($null -eq $oldCubismJavaEnvironment) { Remove-Item Env:TURBOISM_CUBISM_JAVA -ErrorAction SilentlyContinue } else { $env:TURBOISM_CUBISM_JAVA = $oldCubismJavaEnvironment }
        if ($null -eq $oldTurboismGraalHome) { Remove-Item Env:TURBOISM_GRAALVM_HOME -ErrorAction SilentlyContinue } else { $env:TURBOISM_GRAALVM_HOME = $oldTurboismGraalHome }
        if ($null -eq $oldGraalHome) { Remove-Item Env:GRAALVM_HOME -ErrorAction SilentlyContinue } else { $env:GRAALVM_HOME = $oldGraalHome }
    }
    # Keep the BAT-literal Java path ASCII so this fixture tests launcher
    # substitution rather than the runner's unrelated legacy ANSI code page.
    $javaOverride = Join-Path $temp "graalvm\bin\java.exe"
    New-Item -ItemType Directory -Path (Split-Path -Parent $javaOverride) -Force | Out-Null
    Copy-Item -LiteralPath $fixtureProbeJava -Destination $javaOverride
    [System.IO.File]::WriteAllText(
        (Join-Path $temp "graalvm\release"),
        "IMPLEMENTOR=`"Oracle Corporation`"`r`nJAVA_VERSION=`"25.0.4+7`"`r`nGRAALVM_VERSION=`"25.0.4+7.1`"`r`n",
        (New-Object System.Text.UTF8Encoding($false))
    )
    $automaticGraalHome = Join-Path $turboismHome "graalvm"
    $automaticGraalJava = Join-Path $automaticGraalHome "bin\java.exe"
    New-Item -ItemType Directory -Path (Split-Path -Parent $automaticGraalJava) -Force | Out-Null
    [System.IO.File]::WriteAllBytes($automaticGraalJava, [byte[]](51, 52, 53, 54))
    [System.IO.File]::WriteAllText(
        (Join-Path $automaticGraalHome "release"),
        "IMPLEMENTOR=`"GraalVM Community`"`r`nJAVA_VERSION=`"25.0.4`"`r`nGRAALVM_VERSION=`"25.2.4`"`r`n",
        (New-Object System.Text.UTF8Encoding($false))
    )
    $customPathConfig = [ordered]@{
        format = "turboism.runtime.config"
        schemaVersion = 1
        worktreeId = "turboism-runtime"
        pluginDirs = @("plugins")
        launcher = [ordered]@{ cubismJvm = "graalvm"; graalVmPath = (Join-Path $temp "graalvm\bin") }
    }
    [System.IO.File]::WriteAllText(
        (Join-Path $turboismHome "config.json"),
        ($customPathConfig | ConvertTo-Json -Depth 4 -Compress),
        (New-Object System.Text.UTF8Encoding($false))
    )
    Assert-ManagedLaunch ((Read-CubismGraalVmPath -TurboismHome $turboismHome) -eq (Join-Path $temp "graalvm\bin")) "custom GraalVM bin path round-trips from config"
    Assert-ManagedLaunch ((Find-CubismGraalJava -TurboismHome $turboismHome) -eq [System.IO.Path]::GetFullPath($automaticGraalJava)) "automatic GraalVM discovery precedes the custom path"
    Remove-Item -LiteralPath $automaticGraalHome -Recurse -Force
    Assert-ManagedLaunch ((Find-CubismGraalJava -TurboismHome $turboismHome) -eq [System.IO.Path]::GetFullPath($javaOverride)) "custom GraalVM path is used after automatic discovery is exhausted"
    $graalLibraryRoot = Join-Path $turboismHome "graal\lib"
    New-Item -ItemType Directory -Path $graalLibraryRoot -Force | Out-Null
    [System.IO.File]::WriteAllBytes((Join-Path $graalLibraryRoot "sdk-fixture.jar"), [byte[]](21, 22, 23))
    Assert-ManagedLaunch ((Read-CubismJvmPreference -TurboismHome $turboismHome) -eq "graalvm") "persisted default selects GraalVM for Cubism"
    $bundledConfig = [ordered]@{
        format = "turboism.runtime.config"
        schemaVersion = 1
        worktreeId = "turboism-runtime"
        pluginDirs = @("plugins")
        launcher = [ordered]@{ cubismJvm = "bundled" }
    }
    [System.IO.File]::WriteAllText(
        (Join-Path $turboismHome "config.json"),
        ($bundledConfig | ConvertTo-Json -Depth 4 -Compress),
        (New-Object System.Text.UTF8Encoding($false))
    )
    Assert-ManagedLaunch ((Read-CubismJvmPreference -TurboismHome $turboismHome) -eq "bundled") "persisted recovery choice selects Cubism bundled Java"
    $invalidConfig = [ordered]@{
        format = "turboism.runtime.config"
        schemaVersion = 1
        worktreeId = "turboism-runtime"
        pluginDirs = @("plugins")
        launcher = [ordered]@{ cubismJvm = "other" }
    }
    [System.IO.File]::WriteAllText(
        (Join-Path $turboismHome "config.json"),
        ($invalidConfig | ConvertTo-Json -Depth 4 -Compress),
        (New-Object System.Text.UTF8Encoding($false))
    )
    $invalidPreferenceThrew = $false
    try { [void](Read-CubismJvmPreference -TurboismHome $turboismHome) }
    catch { $invalidPreferenceThrew = $true }
    Assert-ManagedLaunch $invalidPreferenceThrew "invalid Cubism JVM preference fails closed"
    [System.IO.File]::WriteAllText(
        (Join-Path $turboismHome "config.json"),
        ($defaultConfig | ConvertTo-Json -Depth 4 -Compress),
        (New-Object System.Text.UTF8Encoding($false))
    )
    $rootEntriesBeforeOverride = @(
        Get-ChildItem -LiteralPath $root53 -Force | ForEach-Object { $_.Name } | Sort-Object
    )
    $env:TURBOISM_TEST_OUTPUT = $marker
    $oldJdk = $env:JDK_JAVA_OPTIONS
    $oldTool = $env:JAVA_TOOL_OPTIONS
    $oldLegacy = $env:_JAVA_OPTIONS
    $tokenizerOutput = @(Get-JdkOptionTokens 'alpha beta')
    Assert-ManagedLaunch ($tokenizerOutput.Count -eq 2 -and @($tokenizerOutput | Where-Object { $_ -isnot [string] }).Count -eq 0 -and $tokenizerOutput[0] -eq 'alpha' -and $tokenizerOutput[1] -eq 'beta') "tokenizer emits exactly two string tokens and no non-string pipeline object"
    $cleanupProbe = Remove-TurboismJdkOptions '--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED --add-exports=java.base/jdk.internal.org.objectweb.asm.commons=ALL-UNNAMED --add-exports=java.base.jdk.internal.org.objectweb.asm=ALL-UNNAMED --add-exports=java.base.jdk.internal.org.objectweb.asm.commons=ALL-UNNAMED -Dturboism.graal.enabled=true -Dturboism.graal.java=old-java -Dturboism.graal.classpath=old-classpath -Xmx256m -Dcustom=1'
    Assert-ManagedLaunch (([regex]::Matches($cleanupProbe, 'add-exports=')).Count -eq 0) "cleanup removes both valid slash and legacy malformed dot export forms"
    Assert-ManagedLaunch ($cleanupProbe -notmatch 'turboism\.graal\.') "cleanup removes stale Graal child-host JVM properties"
    Assert-ManagedLaunch ($cleanupProbe -eq '-Xmx256m -Dcustom=1') "cleanup preserves unrelated JVM options"
    $jdk17 = Find-CubismRunnableJdk17 -BundledJava (Join-Path $root53 "app\jre\bin\java.exe")
    if ($null -eq $jdk17) {
        if ($env:OS -eq "Windows_NT") { throw "JDK 17 parser regression cannot run: no runnable Java 17 (bundled JRE, JAVA_HOME, PATH)" }
        Write-Host "ok: JDK 17 parser regression skipped on this non-Windows host (no runnable Java 17 found)"
    }
    else {
        Write-Host "ok: JDK 17 parser regression uses runnable Java 17 at $jdk17"
        $expectedDefaultOptions = (@('-Djava.locale.providers=CLDR,SPI', '-XX:+DisableAttachMechanism', '-Dturboism.optimization.reinitPairElision=false')) -join ' '
        $regression = Invoke-CubismJdkOptionRegression -Java $jdk17
        Assert-ManagedLaunch ($regression.Options -eq $expectedDefaultOptions) "managed defaults use CLDR/SPI and edge ownership without enabling ZGC or experimental geometry reuse"
        Assert-ManagedLaunch ($regression.Options -notmatch 'add-exports=') "managed options omit obsolete internal ASM exports"
        Assert-ManagedLaunch ($regression.ExitCode -eq 0) "real Java 17 accepts the managed JVM options (exit $($regression.ExitCode))"
        Assert-ManagedLaunch ($regression.Output -match 'version "17\.') "managed option run proves a real Java 17 JVM executed"
        Assert-ManagedLaunch ($regression.Output -match 'DisableAttachMechanism\s+=\s+true') "an absent edge-index key claims premain attach ownership by default"
    }
    $env:JDK_JAVA_OPTIONS = '-Xmx192m -javaagent:old-turboism-agent.jar -Dturboism.home=old-home -Dturboism.graal.enabled=true -Dturboism.graal.java=old-java -Dturboism.graal.classpath=old-classpath --add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED --add-exports=java.base/jdk.internal.org.objectweb.asm.commons=ALL-UNNAMED --add-exports=java.base.jdk.internal.org.objectweb.asm=ALL-UNNAMED --add-exports=java.base.jdk.internal.org.objectweb.asm.commons=ALL-UNNAMED'
    $env:JAVA_TOOL_OPTIONS = '-Dfile.encoding=UTF-8 -Xmx192m -javaagent:old-turboism-agent.jar -Dturboism.home=old-home -Dturboism.graal.enabled=true -Dturboism.graal.java=old-java -Dturboism.graal.classpath=old-classpath --add-exports=java.base.jdk.internal.org.objectweb.asm=ALL-UNNAMED --add-exports=java.base/jdk.internal.org.objectweb.asm.commons=ALL-UNNAMED'
    $env:_JAVA_OPTIONS = '-Dlegacy.parent.option=true'
    try {
        $exitCode = Invoke-CubismOfficialBat `
            -OfficialBat $bat `
            -CubismRoot $root53 `
            -TurboismHome $turboismHome `
            -Agent $agent `
            -Arguments @("fixture argument")
        Assert-ManagedLaunch ($exitCode -eq 23) "official normal BAT exit code is propagated"
        Assert-ManagedLaunch ((Get-ManagedLaunchMarkerText $marker) -match 'NORMAL=1') "normal launch invokes the official BAT"
        $markerText = Get-ManagedLaunchMarkerText $marker
        Assert-ManagedLaunch ($markerText -match '(?m)^JDK=\s*-Xmx192m\s*$') "official BAT keeps a user JDK_JAVA_OPTIONS entry and drops Turboism tokens"
        Assert-ManagedLaunch ($markerText -match '(?m)^TOOL=\s*-Dfile\.encoding=UTF-8 -Xmx192m\s*$') "official BAT keeps a user-installed agent variable minus Turboism tokens"
        Assert-ManagedLaunch ($markerText -match '(?m)^LEGACY=\s*-Dlegacy\.parent\.option=true\s*$') "official BAT keeps a user _JAVA_OPTIONS entry"
        Assert-ManagedLaunch (([regex]::Matches($markerText, '-javaagent:')).Count -eq 1) "Turboism agent is attached exactly once"
        Assert-ManagedLaunch ($markerText -match 'JAVA_ARGS=.*-javaagent:.*turboism-agent\.jar') "current Turboism agent is a direct quoted BAT argument"
        Assert-ManagedLaunch ($markerText -notmatch 'old-turboism-agent\.jar') "stale Turboism agent tokens do not enter the managed child"
        Assert-ManagedLaunch ($markerText -match 'legacy\.parent\.option=true') "a user-installed JVM option survives the managed launch"
        Assert-ManagedLaunch (([regex]::Matches($markerText, 'add-exports=')).Count -eq 0) "obsolete internal ASM exports are not emitted"
        Assert-ManagedLaunch (([regex]::Matches($markerText, '-Djava\.locale\.providers=CLDR,SPI')).Count -eq 1) "supported locale providers are attached exactly once"
        Assert-ManagedLaunch ($markerText -notmatch 'java\.locale\.providers=COMPAT') "removed COMPAT locale provider is not emitted"
        Assert-ManagedLaunch ($markerText -notmatch 'old-home') "stale Turboism home option is removed"
        Assert-ManagedLaunch ($markerText -notmatch 'old-java|old-classpath|turboism\.graal\.') "stale Graal child-host options are removed"
        Assert-ManagedLaunch ($markerText -match [regex]::Escape("-Dturboism.home=$turboismHome")) "space-containing Turboism home remains one direct JVM argument"
        Assert-ManagedLaunch ($markerText -match [regex]::Escape("-Duser.dir=$(ConvertTo-CubismCanonicalRoot $root53)")) "Cubism user.dir is pinned to the selected installation root"
        Assert-ManagedLaunch ((Get-ManagedLaunchMarkerText $marker) -match 'ARG1=fixture argument') "arguments with spaces reach the official BAT"
        $env:JAVA_TOOL_OPTIONS = '-Xmx1 "unmatched'
        $malformedExit = Invoke-CubismOfficialBat -OfficialBat $bat -CubismRoot $root53 -TurboismHome $turboismHome -Agent $agent
        Assert-ManagedLaunch ($malformedExit -eq 23) "malformed inherited JVM options cannot break the managed child"
        Assert-ManagedLaunch ($env:JAVA_TOOL_OPTIONS -eq '-Xmx1 "unmatched') "managed launch restores malformed parent options verbatim"
    }
    finally {
        if ($null -eq $oldJdk) { Remove-Item Env:JDK_JAVA_OPTIONS -ErrorAction SilentlyContinue } else { $env:JDK_JAVA_OPTIONS = $oldJdk }
        if ($null -eq $oldTool) { Remove-Item Env:JAVA_TOOL_OPTIONS -ErrorAction SilentlyContinue } else { $env:JAVA_TOOL_OPTIONS = $oldTool }
        if ($null -eq $oldLegacy) { Remove-Item Env:_JAVA_OPTIONS -ErrorAction SilentlyContinue } else { $env:_JAVA_OPTIONS = $oldLegacy }
    }
    Assert-ManagedLaunch ((($null -eq $oldJdk) -and -not (Test-Path Env:JDK_JAVA_OPTIONS)) -or (($null -ne $oldJdk) -and $env:JDK_JAVA_OPTIONS -eq $oldJdk)) "parent JDK options are restored"
    Assert-ManagedLaunch ((($null -eq $oldTool) -and -not (Test-Path Env:JAVA_TOOL_OPTIONS)) -or (($null -ne $oldTool) -and $env:JAVA_TOOL_OPTIONS -eq $oldTool)) "parent tool options are restored"
    Assert-ManagedLaunch ((($null -eq $oldLegacy) -and -not (Test-Path Env:_JAVA_OPTIONS)) -or (($null -ne $oldLegacy) -and $env:_JAVA_OPTIONS -eq $oldLegacy)) "parent legacy Java options are restored"

    # A BAT shape we cannot rewrite must still launch the editor: the body runs
    # unchanged and the agent arrives through the JVM option environment.
    $fallbackRoot = New-SyntheticCubism -Name "BAT fallback" -Version "5.3.04"
    $fallbackBat = Join-Path $fallbackRoot "CubismEditor5.bat"
    $fallbackLines = @(Get-Content -LiteralPath $fallbackBat) | Where-Object { $_ -notmatch '^cd /d' }
    Set-Content -LiteralPath $fallbackBat -Encoding ASCII -Value $fallbackLines
    $fallbackMarker = Join-Path $temp ("fallback-marker-" + [guid]::NewGuid().ToString("N"))
    $savedFallbackOutput = $env:TURBOISM_TEST_OUTPUT
    $env:TURBOISM_TEST_OUTPUT = $fallbackMarker
    try {
        $fallbackExit = Invoke-CubismOfficialBat -OfficialBat $fallbackBat -CubismRoot $fallbackRoot -TurboismHome $turboismHome -Agent $agent -Arguments @("fallback argument")
        $fallbackText = Get-ManagedLaunchMarkerText $fallbackMarker
        Assert-ManagedLaunch ($fallbackExit -eq 23) "an unrecognized BAT shape still launches the editor"
        Assert-ManagedLaunch ($fallbackText -match 'NORMAL=1') "the fallback executes the user's BAT body"
        Assert-ManagedLaunch ($fallbackText -notmatch 'JAVA_ARGS=.*-javaagent:') "the fallback adds no direct BAT arguments"
        Assert-ManagedLaunch ($fallbackText -match 'TOOL=.*-javaagent:.*turboism-agent\.jar') "the fallback injects the agent through JAVA_TOOL_OPTIONS"
        Assert-ManagedLaunch ($fallbackText -match 'ARG1=fallback argument') "the fallback forwards file arguments"
    }
    finally {
        # Restore the shared marker path; later blocks still write to it.
        if ($null -eq $savedFallbackOutput) { Remove-Item Env:TURBOISM_TEST_OUTPUT -ErrorAction SilentlyContinue }
        else { $env:TURBOISM_TEST_OUTPUT = $savedFallbackOutput }
    }

    Assert-ManagedLaunch ((Get-FileHash -LiteralPath $bat -Algorithm SHA256).Hash -eq $beforeBat) "normal official BAT is unchanged"
    Assert-ManagedLaunch ((Get-FileHash -LiteralPath $d3dBat -Algorithm SHA256).Hash -eq $beforeD3D) "D3D official BAT is unchanged"
    Assert-ManagedLaunch ((Get-FileHash -LiteralPath $agent -Algorithm SHA256).Hash -eq $beforeAgent) "Turboism agent is unchanged"
    Assert-ManagedLaunch ((Get-FileHash -LiteralPath $applicationJar -Algorithm SHA256).Hash -eq $beforeApplicationJar) "synthetic Cubism application JAR is unchanged"

    Remove-Item -LiteralPath $marker -Force -ErrorAction SilentlyContinue
    $stagedOverride = New-CubismJavaOverrideBat `
        -OfficialBat $bat `
        -CubismRoot $root53 `
        -TurboismHome $turboismHome `
        -JavaExecutable $javaOverride
    try {
        Assert-ManagedLaunch (-not $stagedOverride.StartsWith(
            (ConvertTo-CubismCanonicalRoot $root53) + [System.IO.Path]::DirectorySeparatorChar,
            [System.StringComparison]::OrdinalIgnoreCase
        )) "GraalVM override BAT is staged outside the Cubism root"
        Assert-ManagedLaunch ($stagedOverride.StartsWith(
            (ConvertTo-CubismCanonicalRoot $turboismHome) + [System.IO.Path]::DirectorySeparatorChar,
            [System.StringComparison]::OrdinalIgnoreCase
        )) "GraalVM override BAT is confined below Turboism home"
        $overrideExit = Invoke-CubismOfficialBat `
            -OfficialBat $stagedOverride `
            -CubismRoot $root53 `
            -TurboismHome $turboismHome `
            -Agent $agent
        Assert-ManagedLaunch ($overrideExit -eq 23) "staged GraalVM override propagates the official BAT exit code"
        $overrideMarker = Get-ManagedLaunchMarkerText $marker
        Assert-ManagedLaunch ($overrideMarker -match 'NORMAL=1') "staged GraalVM override preserves official BAT behavior"
        Assert-ManagedLaunch ($overrideMarker -match ('JAVA=' + [regex]::Escape($javaOverride))) "staged GraalVM override replaces only the Cubism Java executable"
        Assert-ManagedLaunch ($overrideMarker -match ('CWD=' + [regex]::Escape((ConvertTo-CubismCanonicalRoot $root53)))) "staged GraalVM override preserves the Cubism working directory"
        $ownedOptionsRoot = Join-Path $turboismHome "state\managed-launch"
        Assert-ManagedLaunch ($overrideMarker -match ('(?im)^SCRIPT=' + [regex]::Escape($ownedOptionsRoot) + '[\\/]\.turboism-options-[0-9]+-[0-9a-f]{32}\.bat\s*$')) "staged GraalVM override executes the home-bound Turboism options wrapper"
    }
    finally {
        if (Test-Path -LiteralPath $stagedOverride -PathType Leaf) {
            Remove-Item -LiteralPath $stagedOverride -Force
        }
    }
    Assert-ManagedLaunch (-not (Test-Path -LiteralPath $stagedOverride)) "staged GraalVM override is removable after launch"
    $rootEntriesAfterOverride = @(
        Get-ChildItem -LiteralPath $root53 -Force | ForEach-Object { $_.Name } | Sort-Object
    )
    Assert-ManagedLaunch (@(Compare-Object $rootEntriesBeforeOverride $rootEntriesAfterOverride).Count -eq 0) "GraalVM override creates no Cubism-root entries"
    Assert-ManagedLaunch ((Get-FileHash -LiteralPath $bat -Algorithm SHA256).Hash -eq $beforeBat) "GraalVM override leaves the official BAT byte-identical"

    $profileConfig = [ordered]@{
        format = "turboism.runtime.config"
        schemaVersion = 1
        worktreeId = "turboism-runtime"
        pluginDirs = @("plugins")
        launcher = [ordered]@{ cubismJvm = "graalvm"; memoryProfile = "balanced4gFastSoft"; zgc = $true }
    }
    [System.IO.File]::WriteAllText(
        (Join-Path $turboismHome "config.json"),
        ($profileConfig | ConvertTo-Json -Depth 4 -Compress),
        (New-Object System.Text.UTF8Encoding($false))
    )
    try {
        $profileBat = New-CubismManagedOptionsBat `
            -OfficialBat $bat `
            -CubismRoot $root53 `
            -TurboismHome $turboismHome `
            -Agent $agent
        try {
            $profileText = [System.IO.File]::ReadAllText($profileBat)
            Assert-ManagedLaunch ($profileText -match '"-Xmx4g"') "managed BAT carries the balanced4gFastSoft heap limit"
            Assert-ManagedLaunch ($profileText -match '"-XX:SoftRefLRUPolicyMSPerMB=100"') "managed BAT carries the soft-reference policy"
            Assert-ManagedLaunch ($profileText -match '"-XX:\+UseZGC"') "the memory profile composes with ZGC"
        }
        finally {
            if (Test-Path -LiteralPath $profileBat -PathType Leaf) { Remove-Item -LiteralPath $profileBat -Force -ErrorAction SilentlyContinue }
        }
        $explicitBat = Join-Path $temp "explicit-heap.bat"
        Set-Content -LiteralPath $explicitBat -Encoding ASCII -Value @(
            "@echo off",
            'cd /d "%~dp0"',
            'set JAVA_EXE=app\jre\bin\java.cmd',
            'set MAXMEMORY=-Xmx6000m',
            '%JAVA_EXE% ^',
            '  -showversion ^',
            '  %MAXMEMORY% ^',
            '  com.live2d.cubism.CECubismEditorApp ^',
            '  "%~f1"',
            'exit /b %ERRORLEVEL%'
        )
        $explicitManaged = New-CubismManagedOptionsBat `
            -OfficialBat $explicitBat `
            -CubismRoot $root53 `
            -TurboismHome $turboismHome `
            -Agent $agent
        try {
            $explicitText = [System.IO.File]::ReadAllText($explicitManaged)
            Assert-ManagedLaunch ($explicitText -notmatch '"-Xmx4g"') "an explicit BAT -Xmx stays authoritative over the managed profile"
            Assert-ManagedLaunch ($explicitText -match '-Xmx6000m') "the BAT's own heap limit is preserved"
            Assert-ManagedLaunch ($explicitText -match '"-XX:SoftRefLRUPolicyMSPerMB=100"') "soft-reference tuning still applies beside an explicit -Xmx"
        }
        finally {
            if (Test-Path -LiteralPath $explicitManaged -PathType Leaf) { Remove-Item -LiteralPath $explicitManaged -Force -ErrorAction SilentlyContinue }
        }
    }
    finally {
        [System.IO.File]::WriteAllText(
            (Join-Path $turboismHome "config.json"),
            ($defaultConfig | ConvertTo-Json -Depth 4 -Compress),
            (New-Object System.Text.UTF8Encoding($false))
        )
    }

    $ps = $currentPowerShell
    Remove-Item -LiteralPath $statePath -Force -ErrorAction SilentlyContinue
    Assert-ManagedLaunch (-not (Test-Path -LiteralPath $statePath)) "explicit root remains independent of missing state"
    $launcher = Join-Path $scriptDir "launch-cubism-turboism.ps1"
    $launchArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -CubismRoot "{2}" -Variant d3d' -f $launcher, $turboismHome, $root53
    $process = Start-Process -FilePath $ps -ArgumentList $launchArgs -Wait -PassThru -NoNewWindow
    Assert-ManagedLaunch ($process.ExitCode -eq 23) "launcher selects and invokes the explicit D3D BAT"
    Assert-ManagedLaunch ((Get-ManagedLaunchMarkerText $marker) -match 'D3D=1') "D3D launcher entry is distinct"
    $leaseMarkerText = Get-ManagedLaunchMarkerText $marker
    $firstHelperToken = $null
    if ($leaseMarkerText -match '(?m)^HELPER_ARGS=.*--launch-token ([0-9a-f]{64})') { $firstHelperToken = $Matches[1] }
    Assert-ManagedLaunch ($leaseMarkerText -match '(?m)^HELPER_ARGS=.*--prepare-launch ') "every non-Probe launch prepares the helper (no pending required)"
    Assert-ManagedLaunch ($null -ne $firstHelperToken) "launcher passes a 64-hex launch token to the helper"
    Assert-ManagedLaunch ($leaseMarkerText -match [regex]::Escape('launchToken=' + $firstHelperToken)) "the same launch token reaches the javaagent option"
    Assert-ManagedLaunch (([regex]::Matches($leaseMarkerText, [regex]::Escape('launchToken=' + $firstHelperToken))).Count -eq 1) "the javaagent carries exactly one launch token"
    Write-CubismInstallationState -StatePath $statePath -Candidates $initial
    # Ordinary multi-instance: a second non-Probe launch issues a distinct token and prepares again.
    $secondLaunchArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -CubismRoot "{2}"' -f $launcher, $turboismHome, $root53
    $secondProcess = Start-Process -FilePath $ps -ArgumentList $secondLaunchArgs -Wait -PassThru -NoNewWindow
    Assert-ManagedLaunch ($secondProcess.ExitCode -eq 23) "a second ordinary launch also invokes the official BAT"
    $secondLeaseMarker = Get-ManagedLaunchMarkerText $marker
    $secondHelperToken = $null
    if ($secondLeaseMarker -match '(?ms)HELPER_ARGS=.*--launch-token ([0-9a-f]{64})(?![\s\S]*HELPER_ARGS=)' -or
        (($secondLeaseMarker -split "`r?`n" | Where-Object { $_ -like 'HELPER_ARGS=*' } | Select-Object -Last 1) -match '--launch-token ([0-9a-f]{64})')) {
        $secondHelperToken = $Matches[1]
    }
    Assert-ManagedLaunch ($null -ne $secondHelperToken -and $secondHelperToken -ne $firstHelperToken) "each ordinary launch issues a distinct launch token"

    $genericArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -ProbeOnly' -f $launcher, $turboismHome
    $genericInfo = New-Object System.Diagnostics.ProcessStartInfo
    $genericInfo.FileName = $ps
    $genericInfo.Arguments = $genericArgs
    $genericInfo.UseShellExecute = $false
    $genericInfo.RedirectStandardInput = $true
    $genericInfo.RedirectStandardOutput = $true
    $genericInfo.RedirectStandardError = $true
    $generic = New-Object System.Diagnostics.Process
    $generic.StartInfo = $genericInfo
    [void]$generic.Start()
    $generic.StandardInput.WriteLine("2")
    $generic.StandardInput.Close()
    $genericOutput = $generic.StandardOutput.ReadToEnd()
    [void]$generic.StandardError.ReadToEnd()
    $generic.WaitForExit()
    Assert-ManagedLaunch ($generic.ExitCode -eq 0 -and $genericOutput -match [regex]::Escape((ConvertTo-CubismCanonicalRoot $root53DuplicateVersion))) "multiple-selected generic launch requires an explicit choice"

    $badArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -CubismRoot "{2}" -ProbeOnly' -f $launcher, $turboismHome, $unsupported
    $badProcess = Start-Process -FilePath $ps -ArgumentList $badArgs -Wait -PassThru -NoNewWindow
    Assert-ManagedLaunch ($badProcess.ExitCode -ne 0) "explicit unsupported root is rejected before launch"

    # R12: backup confinement is exact-name (relative installer/shortcut-backups/<64-hex>.lnk).
    $relocatedHome = Join-Path $temp "confined backup home"
    New-Item -ItemType Directory -Path $relocatedHome -Force | Out-Null
    $hex64 = ('a' * 64)
    Assert-ManagedLaunch (Test-CubismConfinedBackupPath -TurboismHome $relocatedHome -RelativePath "installer\shortcut-backups\$hex64.lnk") "canonical backslash backup spelling is confined"
    Assert-ManagedLaunch (Test-CubismConfinedBackupPath -TurboismHome $relocatedHome -RelativePath "installer/shortcut-backups/$hex64.lnk") "canonical forward-slash backup spelling is confined"
    Assert-ManagedLaunch (-not (Test-CubismConfinedBackupPath -TurboismHome $relocatedHome -RelativePath "installer\other\$hex64.lnk")) "home-confined relocated backup path is rejected"
    Assert-ManagedLaunch (-not (Test-CubismConfinedBackupPath -TurboismHome $relocatedHome -RelativePath "installer\shortcut-backups\$hex64.lnk\extra")) "nested backup path is rejected"
    Assert-ManagedLaunch (-not (Test-CubismConfinedBackupPath -TurboismHome $relocatedHome -RelativePath "installer\shortcut-backups\$hex64")) "alternate backup file name is rejected"
    Assert-ManagedLaunch (-not (Test-CubismConfinedBackupPath -TurboismHome $relocatedHome -RelativePath "installer\shortcut-backups\..\$hex64.lnk")) "backup traversal is rejected"
    Assert-ManagedLaunch (-not (Test-CubismConfinedBackupPath -TurboismHome $relocatedHome -RelativePath "$relocatedHome\installer\shortcut-backups\$hex64.lnk")) "absolute backup path is rejected"
    $relocatedRecord = [pscustomobject]@{
        ShortcutPath = (Join-Path $temp "fake.lnk"); BackupPath = "installer\other\$hex64.lnk"
        OriginalSha256 = ('B' * 64); ManagedSha256 = ('C' * 64); Root = $root53; Variant = "normal"; Status = "active"
    }
    $relocatedWriteThrew = $false
    try { Write-CubismInstallationState -StatePath (Join-Path $relocatedHome "cubism-installations.json") -Candidates @() -ShortcutTakeovers @($relocatedRecord) } catch { $relocatedWriteThrew = $true }
    Assert-ManagedLaunch $relocatedWriteThrew "state writer rejects a relocated backup record below home"

    # R12: a linked backup directory fails closed at use time (restore and delete).
    $linkedHome = Join-Path $temp "linked backup home"
    $linkedTarget = Join-Path $temp "linked backup escape"
    $linkedShortcut = Join-Path $temp "linked-target.lnk"
    New-Item -ItemType Directory -Path (Join-Path $linkedHome "installer\shortcut-backups"), $linkedTarget -Force | Out-Null
    $linkedBackupName = $hex64 + ".lnk"
    $linkedBackup = Join-Path (Join-Path $linkedHome "installer") (Join-Path "shortcut-backups" $linkedBackupName)
    $linkedOriginal = "original-shortcut-bytes"
    $linkedManaged = "managed-shortcut-bytes"
    $linkedRecord = [pscustomobject]@{
        ShortcutPath = $linkedShortcut; BackupPath = "installer/shortcut-backups/$linkedBackupName"
        OriginalSha256 = (Get-CubismTextSha256 $linkedOriginal); ManagedSha256 = (Get-CubismTextSha256 $linkedManaged)
        Root = $root53; Variant = "normal"; Status = "active"
    }
    try {
        [System.IO.File]::WriteAllText($linkedShortcut, $linkedManaged)
        [System.IO.File]::WriteAllText($linkedBackup, $linkedOriginal)
        [void](Restore-CubismTakeoverRecords -TurboismHome $linkedHome -Records @($linkedRecord))
        Assert-ManagedLaunch ((Get-Content -LiteralPath $linkedShortcut -Raw) -eq $linkedOriginal) "normal backup chain restores exact bytes"
        [System.IO.File]::WriteAllText($linkedShortcut, $linkedManaged)
        Remove-Item -LiteralPath $linkedBackup -Force
        Remove-Item -LiteralPath (Join-Path $linkedHome "installer\shortcut-backups") -Force
        $linkedFixtureAvailable = $false
        try {
            New-Item -ItemType SymbolicLink -Path (Join-Path $linkedHome "installer\shortcut-backups") -Target $linkedTarget -ErrorAction Stop | Out-Null
            $linkedFixtureAvailable = $true
        }
        catch { Write-Host "ok: linked backup directory fixture unavailable on this host" }
        if ($linkedFixtureAvailable) {
            $restoreLinkedThrew = $false
            try { [void](Restore-CubismTakeoverRecords -TurboismHome $linkedHome -Records @($linkedRecord)) } catch { $restoreLinkedThrew = $true }
            Assert-ManagedLaunch $restoreLinkedThrew "restore fails closed when the backup directory is a reparse link"
            Assert-ManagedLaunch ((Get-Content -LiteralPath $linkedShortcut -Raw) -eq $linkedManaged) "linked backup directory never mutates the current shortcut"
            $deleteLinkedThrew = $false
            try { [void](Remove-CubismTakeoverBackups -TurboismHome $linkedHome -Records @($linkedRecord)) } catch { $deleteLinkedThrew = $true }
            Assert-ManagedLaunch $deleteLinkedThrew "backup deletion fails closed when the backup directory is a reparse link"
            Assert-ManagedLaunch (Test-Path -LiteralPath $linkedTarget) "linked backup directory target is never deleted"
        }
    }
    finally {
        Remove-Item -LiteralPath (Join-Path $linkedHome "installer\shortcut-backups") -Force -ErrorAction SilentlyContinue
        Remove-Item -LiteralPath $linkedHome, $linkedTarget, $linkedShortcut -Recurse -Force -ErrorAction SilentlyContinue
    }

    # R5 dual-mode fixture: takeover source .lnk files stay in a unique GUID
    # fixture directory below a current-user root, while managed shortcuts are
    # published into the production current-user managed shortcut directory
    # resolved by the managed launcher. No Cubism host is launched; every
    # directory the fixture creates is removed in the outer finally when owned.
    if ($env:OS -eq "Windows_NT") {
        function New-TestShortcut {
            param([string]$Path, [string]$Target, [string]$Arguments = "")
            $shell = $null; $shortcut = $null
            try {
                $shell = New-Object -ComObject WScript.Shell
                $shortcut = $shell.CreateShortcut($Path)
                $shortcut.TargetPath = $Target
                $shortcut.Arguments = $Arguments
                $shortcut.WorkingDirectory = Split-Path -Parent $Target
                $shortcut.Save()
            }
            finally {
                if ($null -ne $shortcut) { [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($shortcut) }
                if ($null -ne $shell) { [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($shell) }
            }
        }
        $userRoots = @(Get-CubismCurrentUserShortcutRoots)
        Assert-ManagedLaunch ($userRoots.Count -gt 0) "current-user Desktop or Start Menu root is available"
        # The real production default managed-shortcut directory (Programs\Turboism) is asserted against
        # the untouched resolver at the top of this suite. This fixture must never create, modify or
        # delete a pre-existing user directory, so within this process only the no-Override decision of
        # Get-CubismShortcutDirectory is rebound to a managed directory inside this run's temp root.
        # Explicit -Override calls still delegate to the production implementation, and the real
        # filename regex, directory-prefix and reparse checks are unchanged: only the boundary root
        # moves to the isolated fixture root. Nothing in this block starts a subprocess that reads the
        # state file, so an in-process binding cannot be lost. The production resolver is reinstated at
        # the end of this block and again as a safety net in the outer finally.
        $fixtureManagedShortcutDir = Join-Path $temp "isolated managed shortcuts\Turboism"
        $savedShortcutDirectoryResolver = (Get-Item -LiteralPath Function:Get-CubismShortcutDirectory).ScriptBlock
        $isolatedShortcutDirectoryResolver = {
            param([string]$Override = "")
            if (-not [string]::IsNullOrWhiteSpace($Override)) {
                return (& $savedShortcutDirectoryResolver -Override $Override)
            }
            return $fixtureManagedShortcutDir
        }.GetNewClosure()
        Set-Item -Path Function:Get-CubismShortcutDirectory -Value $isolatedShortcutDirectoryResolver
        $fixtureShortcutDirectoryStubInstalled = $true
        if (Test-Path -LiteralPath $fixtureManagedShortcutDir) {
            throw "isolated managed shortcut directory unexpectedly exists: $fixtureManagedShortcutDir"
        }
        New-Item -ItemType Directory -Path $fixtureManagedShortcutDir -Force | Out-Null
        $fixtureManagedShortcutDirOwned = $true
        $fixtureShortcutRoot = Join-Path $userRoots[0] ("Turboism dual-mode fixture " + [guid]::NewGuid().ToString("N"))
        New-Item -ItemType Directory -Path $fixtureShortcutRoot | Out-Null
        $fixtureShortcutRootOwned = $true
        $normalShortcut = Join-Path $fixtureShortcutRoot "Cubism Normal.lnk"
        $d3dShortcut = Join-Path $fixtureShortcutRoot "Cubism D3D.lnk"
        $wrongShortcut = Join-Path $fixtureShortcutRoot "Cubism Wrong Target.lnk"
        New-TestShortcut -Path $normalShortcut -Target $bat
        New-TestShortcut -Path $d3dShortcut -Target $d3dBat
        New-TestShortcut -Path $wrongShortcut -Target (Join-Path $root52 "CubismEditor5.bat")
        $beforeNormal = (Get-FileHash -LiteralPath $normalShortcut -Algorithm SHA256).Hash
        $beforeD3D = (Get-FileHash -LiteralPath $d3dShortcut -Algorithm SHA256).Hash
        $takeoverCandidates = @($candidates | ForEach-Object {
            $_.Selected = $_.CanonicalRoot -eq (ConvertTo-CubismCanonicalRoot $root53)
            $_
        })
        $matches = @(Get-CubismTakeoverMatches -Candidates $takeoverCandidates -ShortcutRoots @($fixtureShortcutRoot))
        Assert-ManagedLaunch ($matches.Count -eq 2) "takeover discovery matches exact normal and D3D targets"
        Assert-ManagedLaunch (@($matches | Where-Object { $_.Variant -eq "normal" }).Count -eq 1) "normal target is classified separately"
        Assert-ManagedLaunch (@($matches | Where-Object { $_.Variant -eq "d3d" }).Count -eq 1) "D3D target is classified separately"
        Assert-ManagedLaunch (@($matches | Where-Object { $_.ShortcutPath -eq $wrongShortcut }).Count -eq 0) "wrong-target shortcut is ignored"
        Assert-ManagedLaunch (-not (Test-CubismTakeoverShortcutPath -Path (Join-Path $temp "not-user.lnk"))) "takeover path cannot escape current-user roots"

        $takeoverResult = Invoke-CubismLaunchConfiguration -TurboismHome $turboismHome -StatePath $statePath -Candidates $takeoverCandidates -LaunchMode "takeover" -ExistingState (Read-CubismInstallationState -StatePath $statePath) -ShortcutDirectory $fixtureManagedShortcutDir
        $takeoverState = Read-CubismInstallationState -StatePath $statePath
        Assert-ManagedLaunch ($takeoverState.Valid -and @($takeoverState.ShortcutTakeovers).Count -eq 2) "takeover mode persists one bounded record per eligible shortcut"
        Assert-ManagedLaunch ((Get-FileHash -LiteralPath $normalShortcut -Algorithm SHA256).Hash -ne $beforeNormal) "normal shortcut is replaced"
        Assert-ManagedLaunch ((Get-FileHash -LiteralPath $d3dShortcut -Algorithm SHA256).Hash -ne $beforeD3D) "D3D shortcut is replaced"
        $shell = New-Object -ComObject WScript.Shell
        $normalProperties = $null; $d3dProperties = $null
        try {
            $normalProperties = $shell.CreateShortcut($normalShortcut)
            $d3dProperties = $shell.CreateShortcut($d3dShortcut)
            Assert-ManagedLaunch ($normalProperties.Arguments -match '(?i)-Home .* -CubismRoot .* -Variant normal') "normal takeover has explicit launcher arguments"
            Assert-ManagedLaunch ($d3dProperties.Arguments -match '(?i)-Home .* -CubismRoot .* -Variant d3d') "D3D takeover has explicit launcher arguments"
        }
        finally {
            if ($null -ne $normalProperties) { [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($normalProperties) }
            if ($null -ne $d3dProperties) { [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($d3dProperties) }
            [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($shell)
        }
        $takeoverAgain = Invoke-CubismLaunchConfiguration -TurboismHome $turboismHome -StatePath $statePath -Candidates $takeoverCandidates -LaunchMode "takeover" -ExistingState $takeoverState -ShortcutDirectory $fixtureManagedShortcutDir
        $takeoverAgainState = Read-CubismInstallationState -StatePath $statePath
        Assert-ManagedLaunch (@($takeoverAgainState.ShortcutTakeovers).Count -eq 2) "reapplying takeover is idempotent and does not duplicate records"
        Assert-ManagedLaunch ($takeoverAgainState.ShortcutTakeovers[0].BackupPath -ne "") "takeover backup path remains bounded and recorded"

        $preFallbackResult = Invoke-CubismLaunchConfiguration -TurboismHome $turboismHome -StatePath $statePath -Candidates $takeoverCandidates -LaunchMode "independent" -ExistingState $takeoverAgainState -ShortcutDirectory $fixtureManagedShortcutDir
        $preFallbackState = Read-CubismInstallationState -StatePath $statePath
        Remove-Item -LiteralPath $d3dShortcut -Force
        $fallbackResult = Invoke-CubismLaunchConfiguration -TurboismHome $turboismHome -StatePath $statePath -Candidates $takeoverCandidates -LaunchMode "takeover" -ExistingState $preFallbackState -ShortcutDirectory $fixtureManagedShortcutDir
        $fallbackState = Read-CubismInstallationState -StatePath $statePath
        Assert-ManagedLaunch (@($fallbackState.ShortcutTakeovers).Count -eq 1) "unmatched D3D variant remains out of takeover records"
        Assert-ManagedLaunch (@($fallbackState.ManagedShortcuts).Count -eq 1) "unmatched variant receives an independent fallback shortcut"
        Assert-ManagedLaunch (@($fallbackState.ManagedShortcutHashes).Count -eq 1) "fallback shortcut records its managed hash"

        $independentResult = Invoke-CubismLaunchConfiguration -TurboismHome $turboismHome -StatePath $statePath -Candidates $takeoverCandidates -LaunchMode "independent" -ExistingState $fallbackState -ShortcutDirectory $fixtureManagedShortcutDir
        $independentState = Read-CubismInstallationState -StatePath $statePath
        Assert-ManagedLaunch (@($independentState.ShortcutTakeovers).Count -eq 0) "switching to independent mode restores all takeovers"
        Assert-ManagedLaunch ((Get-FileHash -LiteralPath $normalShortcut -Algorithm SHA256).Hash -eq $beforeNormal) "mode switch restores exact normal bytes"
        Assert-ManagedLaunch (-not (Test-Path -LiteralPath $d3dShortcut)) "mode switch does not recreate unmatched D3D original"
        Assert-ManagedLaunch (-not (Test-Path -LiteralPath (Join-Path $turboismHome "installer\shortcut-backups"))) "mode switch removes the empty takeover backup directory"
        Assert-ManagedLaunch (-not (Test-Path -LiteralPath (Join-Path $turboismHome "installer"))) "mode switch removes the empty installer directory"

        $conflictResult = Invoke-CubismLaunchConfiguration -TurboismHome $turboismHome -StatePath $statePath -Candidates $takeoverCandidates -LaunchMode "takeover" -ExistingState $independentState -ShortcutDirectory $fixtureManagedShortcutDir
        $conflictState = Read-CubismInstallationState -StatePath $statePath
        New-TestShortcut -Path $normalShortcut -Target (Join-Path $root52 "CubismEditor5.bat") -Arguments "user-edit"
        $conflictThrew = $false
        try { [void](Invoke-CubismLaunchConfiguration -TurboismHome $turboismHome -StatePath $statePath -Candidates $takeoverCandidates -LaunchMode "takeover" -ExistingState $conflictState -ShortcutDirectory $fixtureManagedShortcutDir) } catch { $conflictThrew = $true }
        Assert-ManagedLaunch $conflictThrew "user-edited takeover shortcut fails closed"
        Assert-ManagedLaunch ((Get-FileHash -LiteralPath $normalShortcut -Algorithm SHA256).Hash -ne $conflictState.ShortcutTakeovers[0].ManagedSha256) "conflicting shortcut bytes are preserved"
        Assert-ManagedLaunch (Test-Path -LiteralPath $statePath) "conflict preserves managed state for retry"
        Assert-ManagedLaunch (@(Get-ChildItem -LiteralPath (Join-Path $turboismHome "installer\shortcut-backups") -Filter *.lnk -File).Count -gt 0) "conflict preserves original shortcut backup"

        $tooMany = @(0..128 | ForEach-Object { [pscustomobject]@{ ShortcutPath = $normalShortcut; BackupPath = "installer/shortcut-backups/$_.lnk"; OriginalSha256 = ('A' * 64); ManagedSha256 = ('B' * 64); Root = $root53; Variant = "normal"; Status = "active" } })
        $capThrew = $false
        try { Write-CubismInstallationState -StatePath $statePath -Candidates $takeoverCandidates -ShortcutTakeovers $tooMany } catch { $capThrew = $true }
        Assert-ManagedLaunch $capThrew "takeover record cap rejects the 129th record"

        # R12: a home-confined relocated backup record is rejected by the state
        # writer and reader (a valid current-user shortcut path is required).
        $r12Hex = ('a' * 64)
        $r12RelocatedRecord = [pscustomobject]@{
            ShortcutPath = $normalShortcut; BackupPath = "installer\other\$r12Hex.lnk"
            OriginalSha256 = ('B' * 64); ManagedSha256 = ('C' * 64); Root = $root53; Variant = "normal"; Status = "active"
        }
        $r12RelocatedWriteThrew = $false
        try { Write-CubismInstallationState -StatePath $statePath -Candidates $takeoverCandidates -ShortcutTakeovers @($r12RelocatedRecord) } catch { $r12RelocatedWriteThrew = $true }
        Assert-ManagedLaunch $r12RelocatedWriteThrew "state writer rejects a home-confined relocated backup record"
        [System.IO.File]::WriteAllText($statePath, ([ordered]@{
            format = "turboism.cubism.installation-state"; schemaVersion = 1; installations = @(); managedShortcuts = @()
            launchMode = "takeover"
            shortcutTakeovers = @([ordered]@{
                shortcutPath = $normalShortcut; backupPath = "installer\other\$r12Hex.lnk"
                originalSha256 = ('B' * 64); managedSha256 = ('C' * 64); root = $root53; variant = "normal"; status = "active"
            })
        } | ConvertTo-Json -Depth 8 -Compress), (New-Object System.Text.UTF8Encoding($false)))
        $r12RelocatedRead = Read-CubismInstallationState -StatePath $statePath
        Assert-ManagedLaunch (-not $r12RelocatedRead.Valid -and $r12RelocatedRead.Error -match 'outside an allowed boundary') "state reader rejects a home-confined relocated backup record"

        # R12: a forced publication failure after the pending takeover record is
        # durable must preserve state, backup, and the current shortcut. The
        # Publish-CubismStagedShortcut override is captured, installed via
        # Set-Item Function:, and restored in the finally path below.
        $r12Home = Join-Path $temp "r12 failure home"
        $r12State = Join-Path $r12Home "cubism-installations.json"
        New-Item -ItemType Directory -Path $r12Home -Force | Out-Null
        $r12ShortcutRoot = Join-Path $userRoots[0] ("Turboism r12 fixture " + [guid]::NewGuid().ToString("N"))
        New-Item -ItemType Directory -Path $r12ShortcutRoot -Force | Out-Null
        $r12Shortcut = Join-Path $r12ShortcutRoot "Cubism Normal.lnk"
        New-TestShortcut -Path $r12Shortcut -Target $bat
        $r12OriginalHash = (Get-FileHash -LiteralPath $r12Shortcut -Algorithm SHA256).Hash
        $r12Candidates = @($candidates | ForEach-Object {
            [pscustomobject]@{
                CanonicalRoot = $_.CanonicalRoot; Version = $_.Version
                Selected = $_.CanonicalRoot -eq (ConvertTo-CubismCanonicalRoot $root53); Selectable = $_.Selectable
                OfficialBat = $_.OfficialBat; D3DBat = $_.D3DBat
            }
        })
        Write-CubismInstallationState -StatePath $r12State -Candidates $r12Candidates
        $r12SavedPublish = (Get-Item Function:Publish-CubismStagedShortcut).ScriptBlock
        $r12PublishThrew = $false
        try {
            Set-Item Function:Publish-CubismStagedShortcut -Value { throw "forced publication failure after pending state" }
            try { [void](Invoke-CubismLaunchConfiguration -TurboismHome $r12Home -StatePath $r12State -Candidates $r12Candidates -LaunchMode "takeover" -ShortcutDirectory $r12ShortcutRoot) } catch { $r12PublishThrew = $true }
            Assert-ManagedLaunch $r12PublishThrew "publication failure after durable pending state fails closed"
            $r12StateAfter = Read-CubismInstallationState -StatePath $r12State
            Assert-ManagedLaunch ($r12StateAfter.Valid -and @($r12StateAfter.ShortcutTakeovers).Count -eq 1 -and $r12StateAfter.ShortcutTakeovers[0].Status -eq "pending") "pending takeover record survives the publication failure"
            Assert-ManagedLaunch ($r12StateAfter.ShortcutTakeovers[0].BackupPath -match '^installer[\\/]shortcut-backups[\\/][0-9A-Fa-f]{64}\.lnk$') "pending record keeps a confined backup path"
            $r12BackupDir = Join-Path $r12Home "installer\shortcut-backups"
            $r12Backups = @(Get-ChildItem -LiteralPath $r12BackupDir -Filter *.lnk -File -ErrorAction SilentlyContinue)
            Assert-ManagedLaunch ($r12Backups.Count -eq 1) "newly-created backup survives the publication failure"
            Assert-ManagedLaunch ((Get-FileHash -LiteralPath $r12Shortcut -Algorithm SHA256).Hash -eq $r12OriginalHash) "original shortcut survives the publication failure"
            Assert-ManagedLaunch ($r12Backups.Count -eq 1 -and (Get-CubismSha256 $r12Backups[0].FullName) -eq $r12OriginalHash) "surviving backup holds the exact original bytes"
            Assert-ManagedLaunch (@(Get-ChildItem -LiteralPath $r12ShortcutRoot -Force -Filter ".turboism-*").Count -eq 0) "staged temporary shortcut is removed after the forced failure"
        }
        finally {
            Set-Item Function:Publish-CubismStagedShortcut -Value $r12SavedPublish
            Remove-Item -LiteralPath $r12ShortcutRoot -Recurse -Force -ErrorAction SilentlyContinue
            Remove-Item -LiteralPath $r12Home -Recurse -Force -ErrorAction SilentlyContinue
        }
        Assert-ManagedLaunch ((Get-Item Function:Publish-CubismStagedShortcut).ScriptBlock.ToString() -eq $r12SavedPublish.ToString()) "production publication helper is restored"
        Assert-ManagedLaunch ((-not (Test-Path -LiteralPath $r12ShortcutRoot)) -and (-not (Test-Path -LiteralPath $r12Home))) "R12 fixture and override cleanup is deterministic"

        # Reinstate the production resolver and prove it resolves the real default again.
        Set-Item -Path Function:Get-CubismShortcutDirectory -Value $savedShortcutDirectoryResolver
        $fixtureShortcutDirectoryStubInstalled = $false
        Assert-ManagedLaunch ((Get-Item Function:Get-CubismShortcutDirectory).ScriptBlock.ToString() -eq $savedShortcutDirectoryResolver.ToString()) "production shortcut directory resolver is restored"
        if (-not [string]::IsNullOrWhiteSpace($programsDirectory)) {
            Assert-ManagedLaunch ((Get-CubismShortcutDirectory) -eq [System.IO.Path]::GetFullPath((Join-Path $programsDirectory "Turboism")).TrimEnd('\', '/')) "restored resolver maps the real current-user Programs\Turboism again"
        }
    }

    # Official-BAT integration: exact backup, owned marker, idempotent update,
    # legacy marker upgrade, conflict guard, and cleanup restoration.
    $batHome = Join-Path $temp "bat integration home"
    New-Item -ItemType Directory -Path $batHome -Force | Out-Null
    [System.IO.File]::WriteAllBytes((Join-Path $batHome "turboism-agent.jar"), [byte[]](1, 2, 3))
    $batRoot = New-SyntheticCubism -Name "BAT" -Version "5.3.03" -D3D $false
    $resolvedVersions[(Join-Path $batRoot "app\lib\Live2D_Cubism.jar").ToUpperInvariant()] = "5.3.03"
    $batCandidate = New-CubismInstallationCandidate -Root $batRoot -Source "manual"
    $batCandidate.Selected = $true
    $batFixtureText = "@echo off`r`nset CUBISM_TEST=flower`r`n"
    $batFixtureBytes = [byte[]](@(0xEF, 0xBB, 0xBF) + @(
        [System.Text.UTF8Encoding]::new($false).GetBytes($batFixtureText)
    ))
    [System.IO.File]::WriteAllBytes($batCandidate.OfficialBat, $batFixtureBytes)
    $batOriginal = [System.IO.File]::ReadAllBytes($batCandidate.OfficialBat)
    $batRecords = @(Invoke-CubismBatIntegration -TurboismHome $batHome -Candidates @($batCandidate))
    Assert-ManagedLaunch ($batRecords.Count -eq 1) "official BAT integration records one selected BAT"
    $batBackup = $batCandidate.OfficialBat + ".turboism-original.bak"
    Assert-ManagedLaunch (Test-Path -LiteralPath $batBackup) "official BAT backup is created"
    Assert-ManagedLaunch ([System.Linq.Enumerable]::SequenceEqual([byte[]]$batOriginal, [byte[]][System.IO.File]::ReadAllBytes($batBackup))) "fresh official BAT backup preserves exact original bytes"
    $batManaged = [System.IO.File]::ReadAllText($batCandidate.OfficialBat, [System.Text.Encoding]::Default)
    Assert-ManagedLaunch ($batManaged -match '(?m)^rem TURBOISM MANAGED BEGIN\r?$' -and $batManaged -match 'launch-cubism-turboism\.ps1') "official BAT delegates to the current managed launcher"
    Assert-ManagedLaunch ($batManaged -notmatch 'JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|-javaagent:') "official BAT carries no frozen JVM options"
    Assert-ManagedLaunch ($batManaged.Contains('-CubismRoot "%~dp0." -Variant normal %*')) "official BAT forwards root, variant and file arguments"
    $batHash = Get-CubismSha256 $batCandidate.OfficialBat
    $batRecords2 = @(Invoke-CubismBatIntegration -TurboismHome $batHome -Candidates @($batCandidate) -ExistingRecords $batRecords)
    Assert-ManagedLaunch ((Get-CubismSha256 $batCandidate.OfficialBat) -eq $batHash -and $batRecords2[0].ManagedSha256 -eq $batHash) "current update skips unnecessary BAT rewrite"
    Add-Content -LiteralPath $batCandidate.OfficialBat -Encoding ASCII -Value "rem user edit"
    $batDrift = @(Invoke-CubismBatIntegration -TurboismHome $batHome -Candidates @($batCandidate) -ExistingRecords $batRecords2)
    Assert-ManagedLaunch ($batDrift.Count -eq 1 -and [System.IO.File]::ReadAllText($batCandidate.OfficialBat, [System.Text.Encoding]::Default) -match 'rem user edit') "post-integration body edits are adopted, not rejected"
    # Restore the pre-drift state so cleanup still proves exact byte restoration.
    [System.IO.File]::WriteAllText($batCandidate.OfficialBat, $batManaged, [System.Text.Encoding]::Default)
    [System.IO.File]::WriteAllBytes($batCandidate.OfficialBat + ".turboism-original.bak", [byte[]]$batOriginal)
    Restore-CubismBatIntegrations -Records $batRecords2
    Assert-ManagedLaunch ([System.Linq.Enumerable]::SequenceEqual([byte[]]$batOriginal, [byte[]][System.IO.File]::ReadAllBytes($batCandidate.OfficialBat))) "cleanup restores exact original BAT bytes"
    Assert-ManagedLaunch (-not (Test-Path -LiteralPath ($batCandidate.OfficialBat + ".turboism-original.bak"))) "cleanup removes owned BAT backup"

    $legacyText = "rem TURBOISM BEGIN`r`nset JDK_JAVA_OPTIONS=-javaagent:old\turboism-agent.jar`r`nrem TURBOISM END`r`n" + [System.IO.File]::ReadAllText($batCandidate.OfficialBat, [System.Text.Encoding]::Default)
    [System.IO.File]::WriteAllText($batCandidate.OfficialBat, $legacyText, [System.Text.Encoding]::Default)
    $legacyRecords = @(Invoke-CubismBatIntegration -TurboismHome $batHome -Candidates @($batCandidate))
    $legacyManaged = [System.IO.File]::ReadAllText($batCandidate.OfficialBat, [System.Text.Encoding]::Default)
    Assert-ManagedLaunch ($legacyManaged -match '(?m)^rem TURBOISM MANAGED BEGIN\r?$' -and $legacyManaged -notmatch 'old\\turboism-agent') "recognized legacy BAT integration upgrades to current form"
    Restore-CubismBatIntegrations -Records $legacyRecords

    # Auto-discovery support-list gating, integration sync, and launcher UI preferences.
    $autoSyncHome = Join-Path $temp "auto-sync-home"
    New-Item -ItemType Directory -Path $autoSyncHome -Force | Out-Null
    Copy-Item -LiteralPath (Join-Path $turboismHome "turboism-agent.jar") -Destination (Join-Path $autoSyncHome "turboism-agent.jar") -Force
    $autoStatePath = Join-Path $autoSyncHome "cubism-installations.json"

    $defaultPrefs = Read-CubismLauncherPreferences -TurboismHome $autoSyncHome
    Assert-ManagedLaunch ($defaultPrefs.Valid -and -not $defaultPrefs.Exists -and $defaultPrefs.RememberSelection -and -not $defaultPrefs.SkipUi) "missing launcher preferences default to remember-on and skip-UI-off"

    Write-CubismLauncherPreferences -TurboismHome $autoSyncHome -SelectedRoot $root53 -RememberSelection $true -SkipUi $true -Variant "normal"
    $savedPrefs = Read-CubismLauncherPreferences -TurboismHome $autoSyncHome
    Assert-ManagedLaunch ($savedPrefs.Valid -and $savedPrefs.Exists -and $savedPrefs.RememberSelection -and $savedPrefs.SkipUi -and $savedPrefs.SelectedRoot -eq (ConvertTo-CubismCanonicalRoot $root53)) "launcher preferences round-trip remembered root and skip-UI flag"

    Write-CubismLauncherPreferences -TurboismHome $autoSyncHome -SelectedRoot $root53 -RememberSelection $false -SkipUi $true
    $unrememberedPrefs = Read-CubismLauncherPreferences -TurboismHome $autoSyncHome
    Assert-ManagedLaunch ($unrememberedPrefs.Valid -and -not $unrememberedPrefs.RememberSelection -and -not $unrememberedPrefs.SkipUi -and [string]::IsNullOrWhiteSpace($unrememberedPrefs.SelectedRoot)) "disabling remember-selection clears remembered root and disables skip-UI"

    [System.IO.File]::WriteAllText((Get-CubismLauncherPreferencesPath -TurboismHome $autoSyncHome), "{broken", (New-Object System.Text.UTF8Encoding($false)))
    $corruptPrefs = Read-CubismLauncherPreferences -TurboismHome $autoSyncHome
    Assert-ManagedLaunch ($corruptPrefs.Exists -and -not $corruptPrefs.Valid) "corrupt launcher preferences report invalid without throwing"

    $seedCandidate = New-CubismInstallationCandidate -Root $root52 -Source "managed" -TurboismHome $autoSyncHome
    $seedCandidate.Selected = $true
    $seedBatRecords = @(Invoke-CubismBatIntegration -TurboismHome $autoSyncHome -Candidates @($seedCandidate))
    Write-CubismInstallationState -StatePath $autoStatePath -Candidates @($seedCandidate) -BatIntegrations $seedBatRecords
    try {
        # Writable Cubism root integrates BAT in-process without triggering UAC elevation.
        $writableElevCapture = @{ Calls = 0 }
        $syncResult = Sync-CubismDiscoveredInstallations `
            -TurboismHome $autoSyncHome `
            -StatePath $autoStatePath `
            -DiscoveryRootsResolver { param($saved) @($root52, $root53, $unsupported) } `
            -BatIntegrator {
                param($syncHome, $ownerHwnd, $added)
                $writableElevCapture.Calls++
                return 0
            }
        Assert-ManagedLaunch (@($syncResult.AddedCandidates).Count -eq 1 -and $syncResult.AddedCandidates[0].CanonicalRoot -eq (ConvertTo-CubismCanonicalRoot $root53)) "auto-discovery admits only supported new Cubism versions and ignores unsupported ones"
        $syncedState = Read-CubismInstallationState -StatePath $autoStatePath
        $syncedRoots = @($syncedState.Installations | ForEach-Object { $_.Root })
        Assert-ManagedLaunch ($syncedRoots -contains (ConvertTo-CubismCanonicalRoot $root53) -and $syncedRoots -notcontains (ConvertTo-CubismCanonicalRoot $unsupported)) "auto-discovery writes only supported versions to cubism-installations.json"
        Assert-ManagedLaunch ($syncResult.BatSyncAttempted -and -not $syncResult.BatSyncElevated -and $writableElevCapture.Calls -eq 0 -and $syncResult.BatSyncExitCode -eq 0) "writable Cubism root integrates BAT directly without UAC elevation"
        $syncedBatPaths = @($syncedState.BatIntegrations | ForEach-Object { [System.IO.Path]::GetFullPath($_.Path) })
        Assert-ManagedLaunch ($syncedBatPaths -contains [System.IO.Path]::GetFullPath((Join-Path $root53 "CubismEditor5.bat"))) "in-process BAT sync records the newly integrated official BAT"

        # Protected Cubism root (not writable by normal user) triggers elevated BAT integration.
        $protectedElevCapture = @{ Calls = 0; Roots = @() }
        $protectedSync = Sync-CubismDiscoveredInstallations `
            -TurboismHome $autoSyncHome `
            -StatePath $autoStatePath `
            -DiscoveryRootsResolver { param($saved) @($root52, $root53, $batRoot, $unsupported) } `
            -BatWritableChecker { param($paths) $false } `
            -BatIntegrator {
                param($syncHome, $ownerHwnd, $added)
                $protectedElevCapture.Calls++
                $protectedElevCapture.Roots = @($added | ForEach-Object { $_.CanonicalRoot })
                return 0
            }
        Assert-ManagedLaunch ($protectedSync.BatSyncAttempted -and $protectedSync.BatSyncElevated -and $protectedElevCapture.Calls -eq 1 -and $protectedElevCapture.Roots -contains (ConvertTo-CubismCanonicalRoot $batRoot)) "non-writable Cubism root triggers elevated BAT integration"

        $secondBatCapture = @{ Calls = 0 }
        $secondSync = Sync-CubismDiscoveredInstallations `
            -TurboismHome $autoSyncHome `
            -StatePath $autoStatePath `
            -DiscoveryRootsResolver { param($saved) @($root52, $root53, $batRoot, $unsupported) } `
            -BatIntegrator { param($syncHome, $ownerHwnd, $added) $secondBatCapture.Calls++; return 0 }
        Assert-ManagedLaunch (@($secondSync.AddedCandidates).Count -eq 0 -and -not $secondSync.BatSyncAttempted -and $secondBatCapture.Calls -eq 0) "repeat auto-discovery is a no-op when no new supported Cubism exists"
    }
    finally {
        $cleanupAutoState = Read-CubismInstallationState -StatePath $autoStatePath
        if ($cleanupAutoState.Valid -and $cleanupAutoState.BatIntegrations.Count -gt 0) {
            Restore-CubismBatIntegrations -Records $cleanupAutoState.BatIntegrations -TurboismHome $autoSyncHome
        }
        else {
            Restore-CubismBatIntegrations -Records $seedBatRecords
        }
    }

    # Direct launch honors remembered selection with SkipUi even when multiple versions are selected.
    Write-CubismLauncherPreferences -TurboismHome $autoSyncHome -SelectedRoot $root53 -RememberSelection $true -SkipUi $true
    $directProbeArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -ProbeOnly -NoGui' -f (Join-Path $scriptDir "launch-cubism-turboism.ps1"), $autoSyncHome
    $directProbeInfo = New-Object System.Diagnostics.ProcessStartInfo
    $directProbeInfo.FileName = $currentPowerShell
    $directProbeInfo.Arguments = $directProbeArgs
    $directProbeInfo.UseShellExecute = $false
    $directProbeInfo.RedirectStandardOutput = $true
    $directProbeInfo.RedirectStandardError = $true
    $directProbeProc = New-Object System.Diagnostics.Process
    $directProbeProc.StartInfo = $directProbeInfo
    [void]$directProbeProc.Start()
    $directProbeOutput = $directProbeProc.StandardOutput.ReadToEnd() + $directProbeProc.StandardError.ReadToEnd()
    $directProbeProc.WaitForExit()
    Assert-ManagedLaunch ($directProbeProc.ExitCode -eq 0 -and $directProbeOutput -match [regex]::Escape((ConvertTo-CubismCanonicalRoot $root53))) "launcher direct-launch selects remembered Cubism version without prompting"

    # Local project version pins: storage, priority, LRU eviction, zero project-dir intrusion,
    # SkipUi routing, cross-version upgrade interception, and missing pinned version blocking.
    $pinWorkspace = Join-Path $temp "project-pins-workspace"
    $pinParentDir = Join-Path $pinWorkspace "client-a"
    $pinChildDir = Join-Path $pinParentDir "nested"
    New-Item -ItemType Directory -Path $pinChildDir -Force | Out-Null
    $pinnedModel = Join-Path $pinChildDir "character.cmo3"
    $siblingAnim = Join-Path $pinChildDir "idle.can3"
    $unpinnedModel = Join-Path $pinWorkspace "unpinned.cmo3"
    $ignoredNote = Join-Path $pinChildDir "notes.txt"
    [System.IO.File]::WriteAllText($pinnedModel, "cmo3-placeholder", (New-Object System.Text.UTF8Encoding($false)))
    [System.IO.File]::WriteAllText($siblingAnim, "can3-placeholder", (New-Object System.Text.UTF8Encoding($false)))
    [System.IO.File]::WriteAllText($unpinnedModel, "cmo3-unpinned", (New-Object System.Text.UTF8Encoding($false)))
    [System.IO.File]::WriteAllText($ignoredNote, "notes", (New-Object System.Text.UTF8Encoding($false)))

    Assert-ManagedLaunch ((Resolve-CubismTargetProjectPath -ProjectPath $pinnedModel) -eq (ConvertTo-CubismCanonicalProjectPath $pinnedModel)) "target project resolver extracts .cmo3 from -ProjectPath"
    Assert-ManagedLaunch ((Resolve-CubismTargetProjectPath -CubismArguments @("--flag", $ignoredNote, $siblingAnim)) -eq (ConvertTo-CubismCanonicalProjectPath $siblingAnim)) "target project resolver extracts first valid .can3 from remaining arguments"
    Assert-ManagedLaunch ($null -eq (Resolve-CubismTargetProjectPath -CubismArguments @("--flag", $ignoredNote))) "target project resolver ignores non-project files and options"

    $emptyPins = Read-CubismProjectVersionPins -TurboismHome $autoSyncHome
    Assert-ManagedLaunch ($emptyPins.Valid -and -not $emptyPins.Exists -and @($emptyPins.Entries).Count -eq 0) "missing project-version-pins.json defaults to valid empty list"

    $cand52 = New-CubismInstallationCandidate -Root $root52 -Source "managed" -TurboismHome $autoSyncHome
    $cand53 = New-CubismInstallationCandidate -Root $root53 -Source "managed" -TurboismHome $autoSyncHome
    $managedPair = @($cand53, $cand52)

    # Parent directory pinned to 5.3, nested directory pinned to 5.2, exact file pinned to 5.2 (then overridden to verify file > dir > grandparent).
    Set-CubismProjectVersionPin -TurboismHome $autoSyncHome -TargetPath $pinParentDir -Scope "directory" -CubismRoot $root53 -CubismVersion "5.3.02"
    Set-CubismProjectVersionPin -TurboismHome $autoSyncHome -TargetPath $pinChildDir -Scope "directory" -CubismRoot $root52 -CubismVersion "5.2.03"
    $pinsAfterDirs = Read-CubismProjectVersionPins -TurboismHome $autoSyncHome
    Assert-ManagedLaunch ($pinsAfterDirs.Valid -and $pinsAfterDirs.Exists -and @($pinsAfterDirs.Entries).Count -eq 2) "project version pins round-trip under state/runtime/project-version-pins.json"

    $dirPinResolved = Resolve-CubismProjectVersionPin -ProjectPath $siblingAnim -Pins $pinsAfterDirs -Candidates $managedPair
    Assert-ManagedLaunch ($null -ne $dirPinResolved -and $dirPinResolved.Matched -and -not $dirPinResolved.IsMissing -and $dirPinResolved.Scope -eq "directory" -and $dirPinResolved.Candidate.Key -eq $cand52.Key) "nearest parent directory pin wins over ancestor directory pin"

    Set-CubismProjectVersionPin -TurboismHome $autoSyncHome -TargetPath $pinnedModel -Scope "file" -CubismRoot $root53 -CubismVersion "5.3.02"
    $pinsWithFile = Read-CubismProjectVersionPins -TurboismHome $autoSyncHome
    $filePinResolved = Resolve-CubismProjectVersionPin -ProjectPath $pinnedModel -Pins $pinsWithFile -Candidates $managedPair
    Assert-ManagedLaunch ($null -ne $filePinResolved -and $filePinResolved.Matched -and $filePinResolved.Scope -eq "file" -and $filePinResolved.Candidate.Key -eq $cand53.Key) "exact file pin takes precedence over containing directory pin"

    # Re-pin file to 5.2.03 for SkipUi and upgrade interception tests.
    Set-CubismProjectVersionPin -TurboismHome $autoSyncHome -TargetPath $pinnedModel -Scope "file" -CubismRoot $root52 -CubismVersion "5.2.03"
    $pinsForLaunch = Read-CubismProjectVersionPins -TurboismHome $autoSyncHome
    $filePin52 = Resolve-CubismProjectVersionPin -ProjectPath $pinnedModel -Pins $pinsForLaunch -Candidates $managedPair
    Assert-ManagedLaunch ((Test-CubismVersionUpgrade -TargetCandidate $cand53 -PinResolution $filePin52) -and -not (Test-CubismVersionUpgrade -TargetCandidate $cand52 -PinResolution $filePin52)) "version upgrade check flags strictly higher target version only"

    # Corrupt project-version-pins.json degrades safely without throwing.
    $corruptPinHome = Join-Path $temp "corrupt-pin-home"
    New-Item -ItemType Directory -Path (Join-Path $corruptPinHome "state\runtime") -Force | Out-Null
    [System.IO.File]::WriteAllText((Get-CubismProjectVersionPinsPath -TurboismHome $corruptPinHome), "{not-json", (New-Object System.Text.UTF8Encoding($false)))
    $corruptPins = Read-CubismProjectVersionPins -TurboismHome $corruptPinHome
    Assert-ManagedLaunch ($corruptPins.Exists -and -not $corruptPins.Valid -and @($corruptPins.Entries).Count -eq 0) "corrupt project-version-pins.json degrades safely without throwing"

    # LRU eviction caps entries at CubismProjectPinsMaxEntries.
    $lruPinHome = Join-Path $temp "lru-pin-home"
    New-Item -ItemType Directory -Path $lruPinHome -Force | Out-Null
    $lruEntries = @()
    $baseTime = [DateTime]::SpecifyKind([DateTime]::new(2026, 1, 1, 0, 0, 0), [DateTimeKind]::Utc)
    for ($i = 0; $i -lt ($script:CubismProjectPinsMaxEntries + 5); $i++) {
        $lruEntries += [pscustomobject]@{
            Path = (Join-Path $pinWorkspace ("model_{0:D4}.cmo3" -f $i))
            Scope = "file"
            CubismRoot = $root52
            CubismVersion = "5.2.03"
            LastUsedUtc = $baseTime.AddMinutes($i).ToString("o")
        }
    }
    Write-CubismProjectVersionPins -TurboismHome $lruPinHome -Entries $lruEntries
    $lruRead = Read-CubismProjectVersionPins -TurboismHome $lruPinHome
    Assert-ManagedLaunch ($lruRead.Valid -and @($lruRead.Entries).Count -eq $script:CubismProjectPinsMaxEntries) "project version pins enforce maximum entry cap via LRU eviction"
    $lruPaths = @($lruRead.Entries | ForEach-Object { [System.IO.Path]::GetFileName($_.Path) })
    Assert-ManagedLaunch (($lruPaths -notcontains "model_0000.cmo3") -and ($lruPaths -contains ("model_{0:D4}.cmo3" -f ($script:CubismProjectPinsMaxEntries + 4)))) "LRU eviction drops oldest entries and retains most recent entries"

    # End-to-end launcher probe with SkipUi=true and global preference=5.3:
    # 1) Pinned .cmo3 via -ProjectPath routes directly to 5.2 without mutating global launcher-preferences.json.
    Write-CubismLauncherPreferences -TurboismHome $autoSyncHome -SelectedRoot $root53 -RememberSelection $true -SkipUi $true
    $pinProbeArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -ProjectPath "{2}" -ProbeOnly -NoGui' -f (Join-Path $scriptDir "launch-cubism-turboism.ps1"), $autoSyncHome, $pinnedModel
    $pinProbeInfo = New-Object System.Diagnostics.ProcessStartInfo
    $pinProbeInfo.FileName = $currentPowerShell
    $pinProbeInfo.Arguments = $pinProbeArgs
    $pinProbeInfo.UseShellExecute = $false
    $pinProbeInfo.RedirectStandardOutput = $true
    $pinProbeInfo.RedirectStandardError = $true
    $pinProbeProc = New-Object System.Diagnostics.Process
    $pinProbeProc.StartInfo = $pinProbeInfo
    [void]$pinProbeProc.Start()
    $pinProbeOutput = $pinProbeProc.StandardOutput.ReadToEnd() + $pinProbeProc.StandardError.ReadToEnd()
    $pinProbeProc.WaitForExit()
    Assert-ManagedLaunch ($pinProbeProc.ExitCode -eq 0 -and $pinProbeOutput -match [regex]::Escape((ConvertTo-CubismCanonicalRoot $root52))) "SkipUi routes pinned .cmo3 directly to pinned Cubism 5.2"
    $prefsAfterPinLaunch = Read-CubismLauncherPreferences -TurboismHome $autoSyncHome
    Assert-ManagedLaunch ($prefsAfterPinLaunch.Valid -and $prefsAfterPinLaunch.SelectedRoot -eq (ConvertTo-CubismCanonicalRoot $root53)) "pinned project launch preserves global remembered Cubism 5.3 preference"

    # 2) Directory-pinned .can3 passed as trailing argument routes directly to 5.2.
    $dirArgProbeArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -ProbeOnly -NoGui "{2}"' -f (Join-Path $scriptDir "launch-cubism-turboism.ps1"), $autoSyncHome, $siblingAnim
    $dirArgProbeInfo = New-Object System.Diagnostics.ProcessStartInfo
    $dirArgProbeInfo.FileName = $currentPowerShell
    $dirArgProbeInfo.Arguments = $dirArgProbeArgs
    $dirArgProbeInfo.UseShellExecute = $false
    $dirArgProbeInfo.RedirectStandardOutput = $true
    $dirArgProbeInfo.RedirectStandardError = $true
    $dirArgProbeProc = New-Object System.Diagnostics.Process
    $dirArgProbeProc.StartInfo = $dirArgProbeInfo
    [void]$dirArgProbeProc.Start()
    $dirArgProbeOutput = $dirArgProbeProc.StandardOutput.ReadToEnd() + $dirArgProbeProc.StandardError.ReadToEnd()
    $dirArgProbeProc.WaitForExit()
    Assert-ManagedLaunch ($dirArgProbeProc.ExitCode -eq 0 -and $dirArgProbeOutput -match [regex]::Escape((ConvertTo-CubismCanonicalRoot $root52))) "SkipUi routes directory-pinned .can3 from remaining arguments to pinned Cubism 5.2"

    # 3) Explicit higher -CubismRoot (official BAT delegation path) intercepts cross-version upgrade in non-interactive mode.
    $upgradeProbeArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -CubismRoot "{2}" -ProbeOnly -NoGui "{3}"' -f (Join-Path $scriptDir "launch-cubism-turboism.ps1"), $autoSyncHome, $root53, $pinnedModel
    $upgradeProbeInfo = New-Object System.Diagnostics.ProcessStartInfo
    $upgradeProbeInfo.FileName = $currentPowerShell
    $upgradeProbeInfo.Arguments = $upgradeProbeArgs
    $upgradeProbeInfo.UseShellExecute = $false
    $upgradeProbeInfo.RedirectStandardOutput = $true
    $upgradeProbeInfo.RedirectStandardError = $true
    $upgradeProbeProc = New-Object System.Diagnostics.Process
    $upgradeProbeProc.StartInfo = $upgradeProbeInfo
    [void]$upgradeProbeProc.Start()
    $upgradeProbeOutput = $upgradeProbeProc.StandardOutput.ReadToEnd() + $upgradeProbeProc.StandardError.ReadToEnd()
    $upgradeProbeProc.WaitForExit()
    Assert-ManagedLaunch ($upgradeProbeProc.ExitCode -ne 0 -and $upgradeProbeOutput -notmatch 'Managed launch probe passed') "higher explicit -CubismRoot intercepts upgrade of pinned older project"

    # 4) Missing pinned version blocks SkipUi silent fallback to higher global version.
    $missingPinnedRoot = Join-Path $temp "Live2D_Cubism_5.0_Uninstalled"
    $missingPinModel = Join-Path $pinWorkspace "legacy-50.cmo3"
    [System.IO.File]::WriteAllText($missingPinModel, "cmo3-legacy", (New-Object System.Text.UTF8Encoding($false)))
    Set-CubismProjectVersionPin -TurboismHome $autoSyncHome -TargetPath $missingPinModel -Scope "file" -CubismRoot $missingPinnedRoot -CubismVersion "5.0.00"
    $missingProbeArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -ProjectPath "{2}" -ProbeOnly -NoGui' -f (Join-Path $scriptDir "launch-cubism-turboism.ps1"), $autoSyncHome, $missingPinModel
    $missingProbeInfo = New-Object System.Diagnostics.ProcessStartInfo
    $missingProbeInfo.FileName = $currentPowerShell
    $missingProbeInfo.Arguments = $missingProbeArgs
    $missingProbeInfo.UseShellExecute = $false
    $missingProbeInfo.RedirectStandardOutput = $true
    $missingProbeInfo.RedirectStandardError = $true
    $missingProbeProc = New-Object System.Diagnostics.Process
    $missingProbeProc.StartInfo = $missingProbeInfo
    [void]$missingProbeProc.Start()
    $missingProbeOutput = $missingProbeProc.StandardOutput.ReadToEnd() + $missingProbeProc.StandardError.ReadToEnd()
    $missingProbeProc.WaitForExit()
    Assert-ManagedLaunch ($missingProbeProc.ExitCode -ne 0 -and $missingProbeOutput -notmatch 'Managed launch probe passed') "missing pinned version blocks SkipUi silent fallback to higher version"

    # 5) Unpinned project still uses global SkipUi remembered version (5.3) and zero extra files are created in user project folders.
    $unpinnedProbeArgs = '-NoProfile -ExecutionPolicy Bypass -File "{0}" -Home "{1}" -ProjectPath "{2}" -ProbeOnly -NoGui' -f (Join-Path $scriptDir "launch-cubism-turboism.ps1"), $autoSyncHome, $unpinnedModel
    $unpinnedProbeInfo = New-Object System.Diagnostics.ProcessStartInfo
    $unpinnedProbeInfo.FileName = $currentPowerShell
    $unpinnedProbeInfo.Arguments = $unpinnedProbeArgs
    $unpinnedProbeInfo.UseShellExecute = $false
    $unpinnedProbeInfo.RedirectStandardOutput = $true
    $unpinnedProbeInfo.RedirectStandardError = $true
    $unpinnedProbeProc = New-Object System.Diagnostics.Process
    $unpinnedProbeProc.StartInfo = $unpinnedProbeInfo
    [void]$unpinnedProbeProc.Start()
    $unpinnedProbeOutput = $unpinnedProbeProc.StandardOutput.ReadToEnd() + $unpinnedProbeProc.StandardError.ReadToEnd()
    $unpinnedProbeProc.WaitForExit()
    Assert-ManagedLaunch ($unpinnedProbeProc.ExitCode -eq 0 -and $unpinnedProbeOutput -match [regex]::Escape((ConvertTo-CubismCanonicalRoot $root53))) "unpinned project falls back to global remembered Cubism 5.3 with SkipUi"
    $childDirEntries = @(Get-ChildItem -LiteralPath $pinChildDir -Force | ForEach-Object { $_.Name } | Sort-Object)
    Assert-ManagedLaunch (($childDirEntries -join ",") -eq "character.cmo3,idle.can3,notes.txt") "project version pinning writes zero extra files into user project directories"

    # Expected native child failures above are asserted explicitly; do not let
    # their retained process status fail the completed PowerShell test script.
    $global:LASTEXITCODE = 0
    Write-Host "MANAGED_LAUNCH_ASSERTIONS=$script:ManagedLaunchAssertions"
    Write-Host "MANAGED_LAUNCH_TEST=PASS"
}
finally {
    if ($fixtureShortcutDirectoryStubInstalled -and $null -ne $savedShortcutDirectoryResolver) {
        Set-Item -Path Function:Get-CubismShortcutDirectory -Value $savedShortcutDirectoryResolver
        $fixtureShortcutDirectoryStubInstalled = $false
    }
    if ($fixtureShortcutRootOwned -and -not [string]::IsNullOrWhiteSpace($fixtureShortcutRoot) -and (Test-Path -LiteralPath $fixtureShortcutRoot)) {
        Remove-Item -LiteralPath $fixtureShortcutRoot -Recurse -Force -ErrorAction SilentlyContinue
    }
    if ($fixtureManagedShortcutDirOwned -and -not [string]::IsNullOrWhiteSpace($fixtureManagedShortcutDir) -and (Test-Path -LiteralPath $fixtureManagedShortcutDir)) {
        Remove-Item -LiteralPath $fixtureManagedShortcutDir -Recurse -Force -ErrorAction SilentlyContinue
    }
    Remove-Item -LiteralPath $temp -Recurse -Force -ErrorAction SilentlyContinue
    Remove-Item Env:TURBOISM_TEST_OUTPUT -ErrorAction SilentlyContinue
    $script:CubismArtifactVersionResolver = $null
}
