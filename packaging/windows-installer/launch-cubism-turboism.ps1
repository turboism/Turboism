# -*- coding: utf-8 -*-
[CmdletBinding(PositionalBinding = $false)]
param(
    [Alias("Home")]
    [string]$HomePath = "",
    [string]$CubismRoot = "",
    [string]$CubismJava = "",
    [string]$ProjectPath = "",
    [string]$ProtocolUri = "",
    [ValidateSet("normal", "d3d")]
    [string]$Variant = "normal",
    [switch]$ProbeOnly,
    [switch]$Gui,
    [switch]$NoGui,
    [switch]$ShowLauncher,
    [switch]$SafeMode,
    [switch]$SkipAutoDiscovery,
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
        LauncherTitle = "Turboism - Launch Cubism"
        SelectVersionLabel = "Cubism version:"
        RememberSelection = "Remember this selection"
        SkipUiNextTime = "Skip this window and launch directly next time"
        ShowUiHint = "Tip: Hold Shift while launching to show this window again."
        LaunchButton = "Launch"
        ConfigureButton = "Settings..."
        CancelButton = "Cancel"
        AutoDiscoveredNotice = "Detected {0} new supported Cubism installation(s)."
        BatSyncCanceledNotice = "BAT integration for new Cubism versions was skipped (elevation canceled)."
        SafeModeOption = "Launch in Safe Mode (disable third-party plugins for this session)"
        CrashRecoveryNotice = "The previous startup did not finish cleanly. Safe Mode has been pre-selected to help recover."
        LaunchCanceled = "Launch canceled."
        ProtocolUriInvalid = "Invalid Turboism protocol link: {0}. Expected turboism://plugin/<plugin-id>."
        ProtocolForwarded = "Opened plugin '{0}' in the running Turboism instance."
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
        LauncherTitle = "Turboism - 启动 Cubism"
        SelectVersionLabel = "选择 Cubism 版本："
        RememberSelection = "记住此选择"
        SkipUiNextTime = "下次跳过此窗口直接启动"
        ShowUiHint = "提示：下次按住 Shift 启动可重新打开此窗口。"
        LaunchButton = "启动"
        ConfigureButton = "设置..."
        CancelButton = "取消"
        AutoDiscoveredNotice = "已自动发现并接入 {0} 个受支持的新 Cubism 版本。"
        BatSyncCanceledNotice = "已跳过新版本的原生 BAT 接入（提权已取消）。"
        SafeModeOption = "以安全模式启动（本次会话禁用第三方插件）"
        CrashRecoveryNotice = "上次启动未能正常完成，已为您预先勾选安全模式以便排查恢复。"
        LaunchCanceled = "已取消启动。"
        ProtocolUriInvalid = "无效的 Turboism 协议链接：{0}。格式应为 turboism://plugin/<plugin-id>。"
        ProtocolForwarded = "已在运行中的 Turboism 实例中打开插件“{0}”。"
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
        LauncherTitle = "Turboism - Cubism を起動"
        SelectVersionLabel = "Cubism バージョン："
        RememberSelection = "この選択を記憶する"
        SkipUiNextTime = "次回はこのウィンドウを表示せず直接起動する"
        ShowUiHint = "ヒント：Shift キーを押しながら起動すると再度このウィンドウを開けます。"
        LaunchButton = "起動"
        ConfigureButton = "設定..."
        CancelButton = "キャンセル"
        AutoDiscoveredNotice = "対応する新しい Cubism を {0} 件検出し、登録しました。"
        BatSyncCanceledNotice = "新しい Cubism の公式 BAT 連携はスキップされました（権限昇格がキャンセルされました）。"
        SafeModeOption = "セーフモードで起動（このセッションではサードパーティプラグインを無効化）"
        CrashRecoveryNotice = "前回の起動が正常に完了しませんでした。復旧のためセーフモードをあらかじめ選択しています。"
        LaunchCanceled = "起動をキャンセルしました。"
        ProtocolUriInvalid = "無効な Turboism プロトコルリンクです：{0}。turboism://plugin/<plugin-id> 形式で指定してください。"
        ProtocolForwarded = "実行中の Turboism インスタンスでプラグイン「{0}」を開きました。"
    }
    ko = @{
        HomeMissing = "Turboism 홈이 존재하지 않습니다: {0}"
        AgentMissing = "Turboism 에이전트가 없습니다: {0}"
        StateMissing = "선택된 관리형 Cubism 설치가 없습니다. 먼저 configure_turboism.ps1을 실행하거나 -CubismRoot를 지정하세요."
        StatePath = "읽은 상태 파일: {0} (TURBOISM_HOME 또는 시작 스크립트 폴더로 결정됨)"
        StateInvalid = "관리형 Cubism 상태가 잘못되었습니다: {0}. configure_turboism.ps1을 다시 실행하세요."
        RootInvalid = "선택한 Cubism 루트가 잘못되었거나 지원되지 않습니다: {0}"
        Multiple = "여러 Cubism 설치가 선택되어 있습니다. 하나를 선택하거나 -CubismRoot를 지정하세요."
        Choice = "Cubism 설치를 선택하세요 (1-{0})"
        ChoiceInvalid = "유효하지 않은 선택입니다."
        D3DMissing = "선택한 Cubism 설치에 공식 D3D BAT가 없습니다: {0}"
        ProjectMissing = "프로젝트 또는 파일이 존재하지 않습니다: {0}"
        Ready = "관리형 Cubism 시작: {0} ({1})"
        Jvm = "Cubism JVM: {0}"
        GraalFallback = "GraalVM을 찾을 수 없어 Cubism 내장 Java로 시작합니다. https://www.graalvm.org/downloads/에서 GraalVM을 설치한 뒤 Turboism 설정에서 다시 선택하세요."
        ErrorTitle = "Turboism 시작 오류"
        ActiveCubismRunning = "다른 Cubism 프로세스가 이 Turboism 설치를 사용 중입니다. 모든 Cubism 창을 닫은 뒤 다시 시도하세요."
        PrepareBusy = "다른 Cubism 인스턴스 또는 직전 시작이 아직 활성 상태라 시작 전 업데이트를 실행할 수 없습니다 (종료 코드 {0}). 모든 Cubism 창을 닫고 잠시 후 다시 시도하세요."
        PrepareFailed = "시작 전 업데이트 준비에 실패했습니다 (종료 코드 {0}). Cubism 프로세스를 시작하지 않았습니다."
        StatePermissionDenied = "Turboism 상태 경로에 접근할 수 없습니다: {0}. 관리자 권한으로 설치해 폴더 소유자가 Administrators로 설정되었을 수 있습니다. 관리자 명령 프롬프트에서 다음 두 명령을 실행한 뒤 일반 권한으로 다시 시작하세요:`r`n  {1}`r`n  {2}"
        Probe = "관리형 시작 프로브를 통과했습니다."
        LauncherTitle = "Turboism - Cubism 시작"
        SelectVersionLabel = "Cubism 버전:"
        RememberSelection = "이 선택 기억하기"
        SkipUiNextTime = "다음부터 이 창을 건너뛰고 바로 시작"
        ShowUiHint = "팁: Shift 키를 누른 채 시작하면 이 창을 다시 열 수 있습니다."
        LaunchButton = "시작"
        ConfigureButton = "설정..."
        CancelButton = "취소"
        AutoDiscoveredNotice = "지원되는 새 Cubism 설치 {0}개를 자동으로 감지했습니다."
        BatSyncCanceledNotice = "새 Cubism의 공식 BAT 연동이 건너뛰어졌습니다 (권한 상승 취소됨)."
        SafeModeOption = "안전 모드로 시작(이 세션에서 서드파티 플러그인 비활성화)"
        CrashRecoveryNotice = "이전 시작이 정상적으로 완료되지 않았습니다. 복구를 돕기 위해 안전 모드가 미리 선택되었습니다."
        LaunchCanceled = "시작이 취소되었습니다."
        ProtocolUriInvalid = "유효하지 않은 Turboism 프로토콜 링크입니다: {0}. turboism://plugin/<plugin-id> 형식이어야 합니다."
        ProtocolForwarded = "실행 중인 Turboism 인스턴스에서 '{0}' 플러그인을 열었습니다."
    }
}
if (-not $messages.ContainsKey($uiLang)) { $uiLang = "en" }
$M = $messages[$uiLang]

function Show-TurboismLauncherError {
    param([string]$Title, [string]$Message)
    if ($ProbeOnly -or $NoGui) { return }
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

$protocolPluginId = $null
if (-not [string]::IsNullOrWhiteSpace($ProtocolUri)) {
    $protocolPluginId = Resolve-TurboismProtocolPluginId -ProtocolUri $ProtocolUri
    if ([string]::IsNullOrWhiteSpace($protocolPluginId)) {
        throw ($M.ProtocolUriInvalid -f $ProtocolUri)
    }
    if (Send-TurboismProtocolPluginToRunningInstance -TurboismHome $turboismHome -PluginId $protocolPluginId) {
        Write-Host ($M.ProtocolForwarded -f $protocolPluginId)
        exit 0
    }
    if (-not $ProbeOnly) {
        Write-TurboismPendingProtocolPlugin -TurboismHome $turboismHome -PluginId $protocolPluginId | Out-Null
    }
}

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

$script:LauncherDialogWidth = 540
$script:LauncherDialogHeight = 290
$script:LauncherCancelExitCode = 0
$script:ElevationCanceledExitCode = 5
$script:AutoDiscoveryResult = $null
$script:EffectiveSafeMode = [bool]$SafeMode
$script:PreviousStartupIncomplete = (-not $ProbeOnly) -and (Test-TurboismStartupMarker -TurboismHome $turboismHome)

function Test-TurboismInteractiveSession {
    if ($ProbeOnly) { return $false }
    if (-not [string]::IsNullOrWhiteSpace($env:CI) -or -not [string]::IsNullOrWhiteSpace($env:TURBOISM_NONINTERACTIVE)) { return $false }
    try { return [Environment]::UserInteractive }
    catch { return $false }
}

function Test-TurboismGuiAvailable {
    if ($NoGui -or -not (Test-TurboismInteractiveSession)) { return $false }
    if (-not $Gui) {
        try {
            if ([Console]::IsInputRedirected -or [Console]::IsOutputRedirected) { return $false }
        }
        catch { return $false }
    }
    try {
        Add-Type -AssemblyName System.Windows.Forms -ErrorAction Stop
        Add-Type -AssemblyName System.Drawing -ErrorAction Stop
        return $true
    }
    catch { return $false }
}

function Test-TurboismShiftKeyHeld {
    try {
        return (([System.Windows.Forms.Control]::ModifierKeys -band [System.Windows.Forms.Keys]::Shift) -ne 0)
    }
    catch { return $false }
}

function Show-TurboismLauncherDialog {
    param(
        [object[]]$Candidates,
        [object]$Preferences,
        [object]$SyncResult = $null,
        [bool]$InitialSafeMode = $false,
        [bool]$CrashRecovery = $false
    )
    # Presents a minimal WinForms version selector with remember and skip-UI controls.
    [System.Windows.Forms.Application]::EnableVisualStyles()
    $form = New-Object System.Windows.Forms.Form
    $formIcon = $null
    try {
        $form.Text = $M.LauncherTitle
        $form.ClientSize = New-Object System.Drawing.Size($script:LauncherDialogWidth, $script:LauncherDialogHeight)
        $form.FormBorderStyle = [System.Windows.Forms.FormBorderStyle]::FixedDialog
        $form.StartPosition = [System.Windows.Forms.FormStartPosition]::CenterScreen
        $form.MaximizeBox = $false
        $form.MinimizeBox = $true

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
            catch { }
        }

        $versionLabel = New-Object System.Windows.Forms.Label
        $versionLabel.Text = $M.SelectVersionLabel
        $versionLabel.Location = New-Object System.Drawing.Point(16, 18)
        $versionLabel.AutoSize = $true
        $form.Controls.Add($versionLabel)

        $combo = New-Object System.Windows.Forms.ComboBox
        $combo.DropDownStyle = [System.Windows.Forms.ComboBoxStyle]::DropDownList
        $combo.Location = New-Object System.Drawing.Point(16, 42)
        $combo.Size = New-Object System.Drawing.Size(($script:LauncherDialogWidth - 32), 28)
        foreach ($candidate in $Candidates) {
            [void]$combo.Items.Add(("Cubism {0}  ({1})" -f $candidate.Version, $candidate.CanonicalRoot))
        }
        $initialIndex = 0
        $remembered = Resolve-CubismRememberedCandidate -Candidates $Candidates -Preferences $Preferences
        if ($null -ne $remembered) {
            for ($i = 0; $i -lt $Candidates.Count; $i++) {
                if ($Candidates[$i].Key -eq $remembered.Key) { $initialIndex = $i; break }
            }
        }
        if ($combo.Items.Count -gt 0) { $combo.SelectedIndex = $initialIndex }
        $form.Controls.Add($combo)

        $rememberCheck = New-Object System.Windows.Forms.CheckBox
        $rememberCheck.Text = $M.RememberSelection
        $rememberCheck.Location = New-Object System.Drawing.Point(16, 82)
        $rememberCheck.AutoSize = $true
        $rememberCheck.Checked = if ($null -ne $Preferences -and $Preferences.Valid) { [bool]$Preferences.RememberSelection } else { $true }
        $form.Controls.Add($rememberCheck)

        $skipCheck = New-Object System.Windows.Forms.CheckBox
        $skipCheck.Text = $M.SkipUiNextTime
        $skipCheck.Location = New-Object System.Drawing.Point(16, 108)
        $skipCheck.AutoSize = $true
        $skipCheck.Checked = if ($null -ne $Preferences -and $Preferences.Valid -and $rememberCheck.Checked) { [bool]$Preferences.SkipUi } else { $false }
        $skipCheck.Enabled = $rememberCheck.Checked
        $form.Controls.Add($skipCheck)

        $rememberCheck.Add_CheckedChanged({
            if (-not $rememberCheck.Checked) {
                $skipCheck.Checked = $false
                $skipCheck.Enabled = $false
            }
            else {
                $skipCheck.Enabled = $true
            }
        })

        $safeModeCheck = New-Object System.Windows.Forms.CheckBox
        $safeModeCheck.Text = $M.SafeModeOption
        $safeModeCheck.Location = New-Object System.Drawing.Point(16, 134)
        $safeModeCheck.AutoSize = $true
        $safeModeCheck.Checked = ($InitialSafeMode -or $CrashRecovery)
        $form.Controls.Add($safeModeCheck)

        $hintLabel = New-Object System.Windows.Forms.Label
        $hintLabel.Text = $M.ShowUiHint
        $hintLabel.Location = New-Object System.Drawing.Point(16, 162)
        $hintLabel.Size = New-Object System.Drawing.Size(($script:LauncherDialogWidth - 32), 20)
        $hintLabel.ForeColor = [System.Drawing.SystemColors]::GrayText
        $form.Controls.Add($hintLabel)

        $noticeText = ""
        $noticeColor = [System.Drawing.Color]::DarkGreen
        if ($CrashRecovery) {
            $noticeText = $M.CrashRecoveryNotice
            $noticeColor = [System.Drawing.Color]::DarkRed
        }
        if ($null -ne $SyncResult -and @($SyncResult.AddedCandidates).Count -gt 0) {
            $autoNotice = $M.AutoDiscoveredNotice -f @($SyncResult.AddedCandidates).Count
            if ($SyncResult.BatSyncAttempted -and $SyncResult.BatSyncExitCode -eq $script:ElevationCanceledExitCode) {
                $autoNotice += " " + $M.BatSyncCanceledNotice
            }
            $noticeText = if ([string]::IsNullOrWhiteSpace($noticeText)) { $autoNotice } else { $noticeText + " " + $autoNotice }
        }
        if (-not [string]::IsNullOrWhiteSpace($noticeText)) {
            $noticeLabel = New-Object System.Windows.Forms.Label
            $noticeLabel.Text = $noticeText
            $noticeLabel.Location = New-Object System.Drawing.Point(16, 186)
            $noticeLabel.Size = New-Object System.Drawing.Size(($script:LauncherDialogWidth - 32), 46)
            $noticeLabel.ForeColor = $noticeColor
            $form.Controls.Add($noticeLabel)
        }

        $buttonY = $script:LauncherDialogHeight - 44
        $configuratorPath = Join-Path $turboismHome $script:CubismConfiguratorScriptName
        if (-not (Test-CubismNormalFile $configuratorPath)) {
            $configuratorPath = Join-Path $scriptDir $script:CubismConfiguratorScriptName
        }
        if (Test-CubismNormalFile $configuratorPath) {
            $configButton = New-Object System.Windows.Forms.Button
            $configButton.Text = $M.ConfigureButton
            $configButton.Location = New-Object System.Drawing.Point(16, $buttonY)
            $configButton.Size = New-Object System.Drawing.Size(104, 28)
            $configButton.Add_Click({
                $powershell = Join-Path $env:WINDIR "System32\WindowsPowerShell\v1.0\powershell.exe"
                if (-not (Test-Path -LiteralPath $powershell -PathType Leaf)) { $powershell = (Get-Process -Id $PID).Path }
                $quotedConfig = '"' + $configuratorPath.Replace('"', '\"') + '"'
                $quotedHome = '"' + $turboismHome.Replace('"', '\"') + '"'
                Start-Process -FilePath $powershell -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File $quotedConfig -Home $quotedHome" | Out-Null
            })
            $form.Controls.Add($configButton)
        }

        $cancelButton = New-Object System.Windows.Forms.Button
        $cancelButton.Text = $M.CancelButton
        $cancelButton.Location = New-Object System.Drawing.Point(($script:LauncherDialogWidth - 108), $buttonY)
        $cancelButton.Size = New-Object System.Drawing.Size(92, 28)
        $cancelButton.DialogResult = [System.Windows.Forms.DialogResult]::Cancel
        $form.Controls.Add($cancelButton)

        $launchButton = New-Object System.Windows.Forms.Button
        $launchButton.Text = $M.LaunchButton
        $launchButton.Location = New-Object System.Drawing.Point(($script:LauncherDialogWidth - 208), $buttonY)
        $launchButton.Size = New-Object System.Drawing.Size(92, 28)
        $launchButton.DialogResult = [System.Windows.Forms.DialogResult]::OK
        $form.Controls.Add($launchButton)

        $form.AcceptButton = $launchButton
        $form.CancelButton = $cancelButton

        $dialogResult = $form.ShowDialog()
        if ($dialogResult -ne [System.Windows.Forms.DialogResult]::OK -or $combo.SelectedIndex -lt 0) {
            return $null
        }
        return [pscustomobject]@{
            Candidate = $Candidates[$combo.SelectedIndex]
            RememberSelection = [bool]$rememberCheck.Checked
            SkipUi = [bool]$skipCheck.Checked
            SafeMode = [bool]$safeModeCheck.Checked
        }
    }
    finally {
        $form.Dispose()
        if ($null -ne $formIcon) { $formIcon.Dispose() }
    }
}

Write-TurboismLauncherBanner

if (-not $SkipAutoDiscovery -and (Test-TurboismInteractiveSession)) {
    try {
        $script:AutoDiscoveryResult = Sync-CubismDiscoveredInstallations -TurboismHome $turboismHome -StatePath $statePath
        if ($null -ne $script:AutoDiscoveryResult -and @($script:AutoDiscoveryResult.AddedCandidates).Count -gt 0) {
            Write-Host ($M.AutoDiscoveredNotice -f @($script:AutoDiscoveryResult.AddedCandidates).Count)
            if ($script:AutoDiscoveryResult.BatSyncAttempted -and $script:AutoDiscoveryResult.BatSyncExitCode -eq $script:ElevationCanceledExitCode) {
                Write-Warning $M.BatSyncCanceledNotice
            }
        }
    }
    catch { }
}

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

    $ordered = @($selected | Sort-Object -Descending @{Expression={ if ($_.Version) { [version]$_.Version } else { [version]"0.0.0" } }}, @{Expression={ $_.CanonicalRoot.ToUpperInvariant() }})
    $preferences = Read-CubismLauncherPreferences -TurboismHome $turboismHome
    $remembered = Resolve-CubismRememberedCandidate -Candidates $ordered -Preferences $preferences

    $guiAvailable = Test-TurboismGuiAvailable
    $forceShowUi = [bool]$ShowLauncher -or $script:PreviousStartupIncomplete -or ($guiAvailable -and (Test-TurboismShiftKeyHeld))
    if ($null -ne $remembered -and $preferences.SkipUi -and -not $forceShowUi) {
        return $remembered
    }

    if ($guiAvailable) {
        $dialogOutcome = Show-TurboismLauncherDialog `
            -Candidates $ordered `
            -Preferences $preferences `
            -SyncResult $script:AutoDiscoveryResult `
            -InitialSafeMode:$script:EffectiveSafeMode `
            -CrashRecovery:$script:PreviousStartupIncomplete
        if ($null -eq $dialogOutcome) {
            Write-Host $M.LaunchCanceled
            return $null
        }
        $script:EffectiveSafeMode = [bool]$dialogOutcome.SafeMode
        try {
            Write-CubismLauncherPreferences `
                -TurboismHome $turboismHome `
                -SelectedRoot $dialogOutcome.Candidate.CanonicalRoot `
                -RememberSelection $dialogOutcome.RememberSelection `
                -SkipUi $dialogOutcome.SkipUi `
                -Variant $Variant
        }
        catch { }
        return $dialogOutcome.Candidate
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
if ($null -eq $cubism) { exit $script:LauncherCancelExitCode }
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
    $allowConfigAclElevation = (!$NoGui) -and [Environment]::UserInteractive -and ($env:TURBOISM_NO_UAC_REPAIR -ne '1')
    $configRepair = Repair-TurboismConfigDirectoryPermissions -TurboismHome $turboismHome -AllowElevation:$allowConfigAclElevation
    if ($configRepair.Repaired) {
        Write-Host ("Repaired Turboism config directory permissions: {0}" -f $configRepair.LockedPath)
    }
    elseif ($configRepair.Locked) {
        Write-Warning ("Turboism config path is not accessible: {0}" -f $configRepair.LockedPath)
    }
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
            [void](Write-TurboismStartupMarker -TurboismHome $turboismHome -SafeMode:$script:EffectiveSafeMode)
            return Invoke-CubismOfficialBat `
                -OfficialBat $launchBat `
                -CubismRoot $cubism.CanonicalRoot `
                -TurboismHome $turboismHome `
                -Agent $agent `
                -LaunchToken $launchToken `
                -Arguments $batArguments `
                -SafeMode:$script:EffectiveSafeMode
        }
        finally {
            if (-not [string]::IsNullOrWhiteSpace($temporaryBat) -and (Test-Path -LiteralPath $temporaryBat -PathType Leaf)) {
                Remove-Item -LiteralPath $temporaryBat -Force -ErrorAction SilentlyContinue
            }
        }
    }
if (-not $ProbeOnly -and $exitCode -eq 0) {
    Clear-TurboismStartupMarker -TurboismHome $turboismHome
}
exit $exitCode
}
catch {
    Show-TurboismLauncherError -Title $M.ErrorTitle -Message $_.Exception.Message
    throw
}
