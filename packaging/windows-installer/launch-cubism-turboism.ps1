# -*- coding: utf-8 -*-
[CmdletBinding(PositionalBinding = $false)]
param(
    [Alias("Home")]
    [string]$HomePath = "",
    [string]$CubismRoot = "",
    [string]$CubismJava = "",
    [string]$ProjectPath = "",
    [ValidateSet("normal", "d3d")]
    [string]$Variant = "normal",
    [switch]$ProbeOnly,
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$CubismArguments = @()
)

# Managed launcher: state/selection decides the root; the selected root's
# official CubismEditor5.bat remains the only Cubism entry point.
$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
. (Join-Path $scriptDir "cubism-launch-common.ps1")
Set-StrictMode -Version 3.0

$uiLang = [System.Threading.Thread]::CurrentThread.CurrentUICulture.TwoLetterISOLanguageName
$messages = @{
    en = @{
        HomeMissing = "Turboism home does not exist: {0}"
        AgentMissing = "Turboism agent is missing: {0}"
        StateMissing = "No managed Cubism installation is selected. Run configure_turboism.ps1 first or pass -CubismRoot."
        StatePath = "State file read: {0} (TURBOISM_HOME and the launcher folder decide this path)"
        StateInvalid = "Managed Cubism state is invalid: {0}. Run configure_turboism.ps1 again."
        RootInvalid = "The selected Cubism root is invalid or unsupported: {0}"
        Multiple = "Multiple Cubism installations are selected. Choose one or pass -CubismRoot."
        Choice = "Choose a Cubism installation (1-{0})"
        ChoiceInvalid = "The selection is not valid."
        D3DMissing = "The selected Cubism installation has no official D3D BAT: {0}"
        ProjectMissing = "Project or file does not exist: {0}"
        Ready = "Managed Cubism launch: {0} ({1})"
        Jvm = "Cubism JVM: {0}"
        GraalFallback = "GraalVM is unavailable. This launch will use Cubism bundled Java instead. Install GraalVM from https://www.graalvm.org/downloads/ and select it again in Turboism Settings."
        ErrorTitle = "Turboism Launch Error"
        ActiveCubismRunning = "Cubism is still using this Turboism installation. Close all Cubism windows before startup update or recovery, then try again."
        PrepareBusy = "Startup update or recovery could not run because another Cubism instance or recent launch is still active (exit {0}). Close all Cubism windows and try again in a moment."
        PrepareFailed = "Update startup preparation failed (exit {0}); no Cubism process was started. If an older Turboism install left a retained update helper behind, that helper predates the launch-lease protocol and is not migrated automatically: reinstall from the full package."
        StatePermissionDenied = "Access denied to Turboism state path: {0}. This usually happens when Turboism was installed with administrator privileges so the state folder is owned by Administrators. Run these commands once in an Administrator Command Prompt, then launch normally without administrator privileges:`r`n  {1}`r`n  {2}"
        Probe = "Managed launch probe passed."
    }
    zh = @{
        HomeMissing = "Turboism home 不存在：{0}"
        AgentMissing = "缺少 Turboism agent：{0}"
        StateMissing = "没有选中的托管 Cubism 安装。请先运行 configure_turboism.ps1，或传入 -CubismRoot。"
        StatePath = "读取的状态文件：{0}（由 TURBOISM_HOME 或启动器所在目录决定）"
        StateInvalid = "托管 Cubism 状态无效：{0}。请重新运行 configure_turboism.ps1。"
        RootInvalid = "所选 Cubism 根目录无效或不支持：{0}"
        Multiple = "选中了多个 Cubism 安装。请选择一个，或传入 -CubismRoot。"
        Choice = "请选择 Cubism 安装（1-{0}）"
        ChoiceInvalid = "选择无效。"
        D3DMissing = "所选 Cubism 安装没有官方 D3D BAT：{0}"
        ProjectMissing = "项目或文件不存在：{0}"
        Ready = "托管 Cubism 启动：{0}（{1}）"
        Jvm = "Cubism JVM：{0}"
        GraalFallback = "未检测到 GraalVM，本次启动将改用 Cubism 内置 Java。请从 https://www.graalvm.org/downloads/ 安装 GraalVM，然后在 Turboism 设置中重新选择。"
        ErrorTitle = "Turboism 启动失败"
        ActiveCubismRunning = "仍有 Cubism 进程正在使用当前 Turboism 安装。请先关闭所有 Cubism 窗口以完成启动前更新或恢复，然后再重试。"
        PrepareBusy = "启动前更新或恢复被跳过，因为另一个 Cubism 实例或刚结束的启动仍处于保护窗口内（退出码 {0}）。请关闭所有 Cubism 窗口并在片刻后重试。"
        PrepareFailed = "启动前更新准备失败（退出码 {0}），本次没有启动任何 Cubism 进程。若安装目录中残留旧版 Turboism 的更新 helper，它不支持启动租约协议，当前不做自动迁移：请用完整安装包重新安装。"
        StatePermissionDenied = "无权访问 Turboism 状态路径：{0}。这通常是因为安装时使用了管理员权限，导致 state 目录所有者变为 Administrators。请以管理员身份打开命令提示符执行以下两条命令，之后即可用普通权限正常启动（并恢复拖入文件）：`r`n  {1}`r`n  {2}"
        Probe = "托管启动探针通过。"
    }
    ja = @{
        HomeMissing = "Turboism home が存在しません：{0}"
        AgentMissing = "Turboism agent がありません：{0}"
        StateMissing = "管理対象の Cubism インストールが選択されていません。先に configure_turboism.ps1 を実行するか、-CubismRoot を指定してください。"
        StatePath = "読み込んだ状態ファイル：{0}（TURBOISM_HOME または起動スクリプトのフォルダで決まります）"
        StateInvalid = "管理対象 Cubism の状態が不正です：{0}。configure_turboism.ps1 を再実行してください。"
        RootInvalid = "選択した Cubism ルートが不正または未対応です：{0}"
        Multiple = "複数の Cubism インストールが選択されています。1 つ選ぶか、-CubismRoot を指定してください。"
        Choice = "Cubism インストールを選択してください（1-{0}）"
        ChoiceInvalid = "選択が不正です。"
        D3DMissing = "選択した Cubism インストールに公式 D3D BAT がありません：{0}"
        ProjectMissing = "プロジェクトまたはファイルがありません：{0}"
        Ready = "管理対象 Cubism を起動：{0}（{1}）"
        Jvm = "Cubism JVM：{0}"
        GraalFallback = "GraalVM が見つからないため、今回は Cubism 同梱 Java を使用します。https://www.graalvm.org/downloads/ から GraalVM をインストールし、Turboism 設定で再度選択してください。"
        ErrorTitle = "Turboism 起動エラー"
        ActiveCubismRunning = "別の Cubism プロセスがこの Turboism インストールを使用中です。起動前の更新または復旧を行うため、すべての Cubism ウィンドウを閉じてから再試行してください。"
        PrepareBusy = "別の Cubism インスタンスまたは直前の起動がまだ保護期間中のため、起動前の更新または復旧を実行できませんでした（終了コード {0}）。すべての Cubism ウィンドウを閉じてから少し待って再試行してください。"
        PrepareFailed = "起動前の更新準備に失敗しました（終了コード {0}）。Cubism プロセスは起動していません。旧バージョンの Turboism が更新ヘルパーを残している場合、そのヘルパーは起動リース契約に対応しておらず、自動移行は行いません。完全なパッケージで再インストールしてください。"
        StatePermissionDenied = "Turboism の状態パスにアクセスできません：{0}。管理者権限でインストールしたため、state フォルダの所有者が Administrators になっている可能性があります。管理者権限のコマンド プロンプトで次の 2 つのコマンドを実行した後、通常権限で起動してください：`r`n  {1}`r`n  {2}"
        Probe = "管理起動プローブに成功しました。"
    }
}
if (-not $messages.ContainsKey($uiLang)) { $uiLang = "en" }
$M = $messages[$uiLang]

function Show-TurboismLauncherError {
    param([string]$Title, [string]$Message)
    if ($ProbeOnly) { return }
    if (-not [string]::IsNullOrWhiteSpace($env:CI) -or -not [string]::IsNullOrWhiteSpace($env:TURBOISM_NONINTERACTIVE)) { return }
    try {
        if (-not [Environment]::UserInteractive) { return }
        if ([Console]::IsOutputRedirected -or [Console]::IsErrorRedirected) { return }
        Add-Type -AssemblyName System.Windows.Forms -ErrorAction Stop
        [void][System.Windows.Forms.MessageBox]::Show(
            $Message,
            $Title,
            [System.Windows.Forms.MessageBoxButtons]::OK,
            [System.Windows.Forms.MessageBoxIcon]::Error)
    }
    catch { }
}

try {
if (-not [string]::IsNullOrWhiteSpace($HomePath)) { $turboismHome = $HomePath.TrimEnd('\', '/') }
elseif (-not [string]::IsNullOrWhiteSpace($env:TURBOISM_HOME)) { $turboismHome = $env:TURBOISM_HOME.TrimEnd('\', '/') }
else { $turboismHome = $scriptDir }
if (-not (Test-Path -LiteralPath $turboismHome -PathType Container)) { throw ($M.HomeMissing -f $turboismHome) }
$agent = Join-Path $turboismHome "turboism-agent.jar"
if (-not (Test-Path -LiteralPath $agent -PathType Leaf)) { throw ($M.AgentMissing -f $agent) }
$statePath = Join-Path $turboismHome "cubism-installations.json"

function Get-TurboismLauncherVersion {
    $readme = Join-Path $turboismHome "README.txt"
    if (-not (Test-Path -LiteralPath $readme -PathType Leaf)) { return "unknown" }
    try {
        if ((Get-Item -LiteralPath $readme -Force -ErrorAction Stop).Length -gt 65536) {
            return "unknown"
        }
        $firstLine = Get-Content -LiteralPath $readme -Encoding UTF8 -TotalCount 1 -ErrorAction Stop
        if ([string]$firstLine -match '^Turboism\s+([0-9]+\.[0-9]+\.[0-9]+)\b') {
            return $Matches[1]
        }
    }
    catch { }
    return "unknown"
}

function Write-TurboismLauncherBanner {
    Write-Host ""
    Write-Host " _____ _   _ ____  ____   ___ ___ ____  __  __"
    Write-Host "|_   _| | | |  _ \| __ ) / _ \_ _/ ___||  \/  |"
    Write-Host "  | | | | | | |_) |  _ \| | | | |\___ \| |\/| |"
    Write-Host "  | | | |_| |  _ <| |_) | |_| | | ___) | |  | |"
    Write-Host "  |_|  \___/|_| \_\____/ \___/___|____/|_|  |_|"
    Write-Host ""
    Write-Host "                  For you, a bouquet."
    Write-Host ""
    Write-Host "  Cubism Extensibility Framework"
    Write-Host "  ------------------------------------------------"
    Write-Host (("  Version   : {0}" -f (Get-TurboismLauncherVersion)))
    Write-Host ""
}

Write-TurboismLauncherBanner

function Resolve-SelectedCandidate {
    if (-not [string]::IsNullOrWhiteSpace($CubismRoot)) {
        $requested = $CubismRoot.Trim()
        if ([System.IO.Path]::GetExtension($requested) -ieq ".bat") { $requested = Split-Path -Parent $requested }
        $candidate = New-CubismInstallationCandidate -Root $requested -Source "explicit" -TurboismHome $turboismHome
        if (-not $candidate.Selectable) { throw ($M.RootInvalid -f $requested) }
        return $candidate
    }
    $state = Read-CubismInstallationState -StatePath $statePath
    if (-not $state.Valid) { throw (($M.StateInvalid -f $state.Error) + " " + ($M.StatePath -f $statePath)) }

    $selectedEntries = @($state.Installations | Where-Object { $_.Selected })
    if ($selectedEntries.Count -eq 0) { throw ($M.StateMissing + " " + ($M.StatePath -f $statePath)) }
    $selected = @()
    foreach ($entry in $selectedEntries) {
        $candidate = New-CubismInstallationCandidate -Root $entry.Root -Source "managed" -TurboismHome $turboismHome
        if (-not $candidate.Selectable) {
            throw ($M.RootInvalid -f "$($entry.Root): $($candidate.Reason)")
        }
        $selected += $candidate
    }
    if ($selected.Count -eq 1) { return $selected[0] }

    Write-Host $M.Multiple
    for ($index = 0; $index -lt $selected.Count; $index++) {
        Write-Host (("  {0}. {1}  {2}" -f ($index + 1), $selected[$index].Version, $selected[$index].CanonicalRoot))
    }
    $answer = Read-Host ($M.Choice -f $selected.Count)
    $number = 0
    if (-not [int]::TryParse($answer, [ref]$number) -or $number -lt 1 -or $number -gt $selected.Count) {
        throw $M.ChoiceInvalid
    }
    return $selected[$number - 1]
}

$cubism = Resolve-SelectedCandidate
if ($Variant -eq "d3d") {
    if ([string]::IsNullOrWhiteSpace($cubism.D3DBat)) { throw ($M.D3DMissing -f $cubism.CanonicalRoot) }
    $officialBat = $cubism.D3DBat
}
else { $officialBat = $cubism.OfficialBat }

$batArguments = @()
if (-not [string]::IsNullOrWhiteSpace($ProjectPath)) {
    if (-not (Test-Path -LiteralPath $ProjectPath)) { throw ($M.ProjectMissing -f $ProjectPath) }
    $batArguments += (Resolve-Path -LiteralPath $ProjectPath).Path
}
$batArguments += @($CubismArguments)
Write-Host ($M.Ready -f $cubism.Version, $cubism.CanonicalRoot)

$cubismJvm = Read-CubismJvmPreference -TurboismHome $turboismHome
$javaOverride = ""
if (-not [string]::IsNullOrWhiteSpace($CubismJava)) {
    $javaOverride = Resolve-CubismGraalJava -TurboismHome $turboismHome -ExplicitJava $CubismJava
    $cubismJvm = "graalvm"
}
elseif ($cubismJvm -eq "bundled") {
    # The persisted recovery choice is authoritative. Environment discovery
    # must not silently turn bundled mode back into GraalVM.
    $javaOverride = ""
}
else {
    $javaOverride = Find-CubismGraalJava -TurboismHome $turboismHome
    if ([string]::IsNullOrWhiteSpace($javaOverride)) {
        $cubismJvm = "bundled"
        Write-Warning $M.GraalFallback
    }
}
Write-Host ($M.Jvm -f $(if ($cubismJvm -eq "graalvm") { $javaOverride } else { $cubism.Java }))
# Launch-lease state; only non-Probe launches register a token and prepare.
$launchToken = ""
$launchPrepared = $false
# Update and recovery execute from the retained helper copy, never from a possibly broken/locked new agent.
# ProbeOnly remains read-only. The PowerShell launcher stays alive while Invoke-CubismOfficialBat waits.
$updateWork = Join-Path $turboismHome 'state\runtime\update\helper'
$updateJournal = Join-Path $updateWork 'journal.json'
$updatePending = Join-Path $updateWork 'pending.json'
$updateJava = if ($javaOverride) { $javaOverride } else { $cubism.Java }
if (!$ProbeOnly) {
    Assert-TurboismStateDirectoryAccessible -TurboismHome $turboismHome -MessageTemplate $M.StatePermissionDenied
    # First standard-ZIP launch: initialize the receipt only from the package's dedicated signed
    # documents; the shared orchestration function owns every skip guard (pending recovery journal,
    # existing receipt, legacy/thin package documents). Failure leaves the full framework untouched
    # and keeps self-update unavailable without blocking Cubism itself.
    Invoke-TurboismBootstrapReceiptInitialization `
        -TurboismHome $turboismHome `
        -UpdateJournal $updateJournal `
        -UpdateJava $updateJava | Out-Null
    if ((Test-Path -LiteralPath $updateJournal) -or (Test-Path -LiteralPath $updatePending)) {
        # A launcher may have died while its Cubism child survived. Never restore loaded bytes in that case.
        $activeAgentUsers = @(Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" -ErrorAction Stop |
            Where-Object { $_.CommandLine -and $_.CommandLine.IndexOf($agent, [StringComparison]::OrdinalIgnoreCase) -ge 0 } |
            Where-Object { !(Get-Process -Id $_.ProcessId -ErrorAction Stop).HasExited })
        if ($activeAgentUsers.Count -gt 0) {
            throw $M.ActiveCubismRunning
        }
    }
    # Every non-Probe managed launch (including ordinary no-pending multi-instance launches) registers a
    # fresh 256-bit token and prepares through an independent helper copy under the transaction lock.
    $launchToken = New-TurboismLaunchToken
    $prepareExit = Invoke-TurboismLaunchPrepare `
        -Java $updateJava `
        -Agent $agent `
        -TurboismHome $turboismHome `
        -UpdateWork $updateWork `
        -UpdateJournal $updateJournal `
        -UpdatePending $updatePending `
        -LaunchToken $launchToken
    if ($prepareExit -eq 75) {
        throw ($M.PrepareBusy -f $prepareExit)
    }
    if ($prepareExit -notin @(0, 10, 20, 30)) {
        throw ($M.PrepareFailed -f $prepareExit)
    }
    $launchPrepared = $true
}

$exitCode = Invoke-TurboismManagedLaunch `
    -Java $updateJava `
    -Agent $agent `
    -TurboismHome $turboismHome `
    -UpdateWork $updateWork `
    -UpdateJournal $updateJournal `
    -UpdatePending $updatePending `
    -LaunchPrepared $launchPrepared `
    -LaunchToken $launchToken `
    -LaunchAction {
        $graalHost = Resolve-TurboismGraalHost `
            -TurboismHome $turboismHome `
            -PreferredJava $(if ($cubismJvm -eq "graalvm") { $javaOverride } else { "" })

        if ($ProbeOnly) {
            Write-Host $M.Probe
            exit 0
        }

        $launchBat = $officialBat
        $temporaryBat = ""
        try {
            if ($cubismJvm -eq "graalvm") {
                $temporaryBat = New-CubismJavaOverrideBat `
                    -OfficialBat $officialBat `
                    -CubismRoot $cubism.CanonicalRoot `
                    -TurboismHome $turboismHome `
                    -JavaExecutable $javaOverride
                $launchBat = $temporaryBat
            }
            return Invoke-CubismOfficialBat `
                -OfficialBat $launchBat `
                -CubismRoot $cubism.CanonicalRoot `
                -TurboismHome $turboismHome `
                -Agent $agent `
                -LaunchToken $launchToken `
                -GraalHost $graalHost `
                -Arguments $batArguments
        }
        finally {
            if (-not [string]::IsNullOrWhiteSpace($temporaryBat) -and (Test-Path -LiteralPath $temporaryBat -PathType Leaf)) {
                Remove-Item -LiteralPath $temporaryBat -Force -ErrorAction SilentlyContinue
            }
        }
    }
exit $exitCode
}
catch {
    Show-TurboismLauncherError -Title $M.ErrorTitle -Message $_.Exception.Message
    throw
}
