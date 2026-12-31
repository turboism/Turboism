#!/usr/bin/env bash
# Argument defaults and CLI parsing for run-cubism-host-validation.sh (sourced).

# Shared runner state variables inherited from the sourcing scope.
declare runner_script_dir

name=''
version=''
bundle_root=''
agent=''
home_config=''
plugins=()
aux_agents=()
aux_agents_before_main=()
home_files=()
home_dirs=()
remote_pre_launch=''
remote_post_launch=''
remote_pre_cleanup=''
remote_pre_launch_background=0
remote_pre_launch_args_only=0
remote_pre_launch_args=()
deferred_check_state='not-evaluated'
fixture_host=''
fixture_local=''
fixture_sha256=''
fixture_name=''
fixture_name_suffix=''
fixture_name_explicit=0
require_fixture_unchanged=0
ready_markers=()
failure_markers=()
result_marker=''
result_file=''
result_pass_line='status=PASS'
result_fail_lines=('status=FAIL')
result_fail_line_explicit=0
require_assertions=0
trigger_path=''
client_script=''
client_script_remote_name=''
client_python=''
focus_editor_window=0
editor_window_niri=''
editor_window_python=''
jvm_options=()
windows_environment=()
linux_environment=()
cubism_java=''
cubism_java_console_marker=''
run_label='r1'
agent_timeout=180
agent_host_class="com.live2d.cubism.CEAppCtrl"
ready_timeout=240
result_timeout=300
exit_timeout=120
poll_seconds=3
golden_prefix="$TURBOISM_HOST_VALIDATION_GOLDEN_PREFIX"
host_root="${TURBOISM_HOST_VALIDATION_HOST_ROOT:-${TURBOISM_HOST_VALIDATION_REMOTE_ROOT:-}}"
local_evidence_dir=''
display=':0'
proton_wrapper="${TURBOISM_HOST_VALIDATION_PROTON_WRAPPER:-shorin-proton-wrapper}"
proton_runner="$TURBOISM_HOST_VALIDATION_PROTON_RUNNER"
graphics_device='inherit'
prepare_dir=''
transport="${TURBOISM_HOST_VALIDATION_TRANSPORT:-local}"
dry_run=0
keep_prefix=0

while [ "$#" -gt 0 ]; do
  case "$1" in
  --name)
    require_value "$@"
    name="$2"
    shift 2
    ;;
  --version)
    require_value "$@"
    version="$2"
    shift 2
    ;;
  --bundle-root)
    require_value "$@"
    bundle_root="$2"
    shift 2
    ;;
  --agent)
    require_value "$@"
    agent="$2"
    shift 2
    ;;
  --home-config)
    require_value "$@"
    home_config="$2"
    shift 2
    ;;
  --plugin)
    require_value "$@"
    plugins+=("$2")
    shift 2
    ;;
  --aux-agent)
    require_value "$@"
    aux_agents+=("$2")
    shift 2
    ;;
  --aux-agent-before-main)
    require_value "$@"
    aux_agents_before_main+=("$2")
    shift 2
    ;;
  --home-file)
    require_value "$@"
    home_files+=("$2")
    shift 2
    ;;
  --home-dir)
    require_value "$@"
    home_dirs+=("$2")
    shift 2
    ;;
  --remote-pre-launch)
    require_value "$@"
    remote_pre_launch="$2"
    shift 2
    ;;
  --remote-post-launch)
    require_value "$@"
    remote_post_launch="$2"
    shift 2
    ;;
  --remote-pre-cleanup)
    require_value "$@"
    remote_pre_cleanup="$2"
    shift 2
    ;;
  --remote-pre-launch-background)
    remote_pre_launch_background=1
    shift
    ;;
  --remote-pre-launch-args-only)
    remote_pre_launch_args_only=1
    shift
    ;;
  --remote-pre-launch-arg)
    require_value "$@"
    remote_pre_launch_args+=("$2")
    shift 2
    ;;
  --fixture-host | --fixture-remote)
    require_value "$@"
    fixture_host="$2"
    shift 2
    ;;
  --fixture-local)
    require_value "$@"
    fixture_local="$2"
    shift 2
    ;;
  --fixture-sha256)
    require_value "$@"
    fixture_sha256="$2"
    shift 2
    ;;
  --fixture-name)
    require_value "$@"
    fixture_name="$2"
    fixture_name_explicit=1
    shift 2
    ;;
  --require-fixture-unchanged)
    require_fixture_unchanged=1
    shift
    ;;
  --ready-marker)
    require_value "$@"
    ready_markers+=("$2")
    shift 2
    ;;
  --failure-marker)
    require_value "$@"
    failure_markers+=("$2")
    shift 2
    ;;
  --result-marker)
    require_value "$@"
    result_marker="$2"
    shift 2
    ;;
  --result-file)
    require_value "$@"
    result_file="$2"
    shift 2
    ;;
  --result-pass-line)
    require_value "$@"
    result_pass_line="$2"
    shift 2
    ;;
  --require-assertions)
    require_assertions=1
    shift
    ;;
  --result-fail-line)
    require_value "$@"
    # The first explicit line replaces the default; further lines add fail-closed
    # terminal states such as BLOCKED and SKIPPED.
    if [ "$result_fail_line_explicit" = 0 ]; then
      result_fail_lines=()
      result_fail_line_explicit=1
    fi
    result_fail_lines+=("$2")
    shift 2
    ;;
  --trigger)
    require_value "$@"
    trigger_path="$2"
    shift 2
    ;;
  --client-script)
    require_value "$@"
    client_script="$2"
    shift 2
    ;;
  --client-python)
    require_value "$@"
    client_python="$2"
    shift 2
    ;;
  --focus-editor-window)
    focus_editor_window=1
    shift
    ;;
  --editor-window-niri)
    require_value "$@"
    editor_window_niri="$2"
    shift 2
    ;;
  --editor-window-python)
    require_value "$@"
    editor_window_python="$2"
    shift 2
    ;;
  --jvm-option)
    require_value "$@"
    jvm_options+=("$2")
    shift 2
    ;;
  --windows-env)
    require_value "$@"
    windows_environment+=("$2")
    shift 2
    ;;
  --linux-env)
    require_value "$@"
    linux_environment+=("$2")
    shift 2
    ;;
  --cubism-java)
    require_value "$@"
    cubism_java="$2"
    shift 2
    ;;
  --cubism-java-console-marker)
    require_value "$@"
    cubism_java_console_marker="$2"
    shift 2
    ;;
  --run-label)
    require_value "$@"
    run_label="$2"
    shift 2
    ;;
  --agent-timeout)
    require_value "$@"
    agent_timeout="$2"
    shift 2
    ;;
  --agent-host-class)
    require_value "$@"
    agent_host_class="$2"
    shift 2
    ;;
  --ready-timeout)
    require_value "$@"
    ready_timeout="$2"
    shift 2
    ;;
  --result-timeout)
    require_value "$@"
    result_timeout="$2"
    shift 2
    ;;
  --exit-timeout)
    require_value "$@"
    exit_timeout="$2"
    shift 2
    ;;
  --execution-mode)
    require_value "$@"
    [ "$2" = local ] || fail "execution mode is local-only"
    shift 2
    ;;
  --poll-seconds)
    require_value "$@"
    poll_seconds="$2"
    shift 2
    ;;
  --transport)
    require_value "$@"
    transport="$2"
    shift 2
    ;;
  --ssh-host | --ssh-key)
    fail "$1 is no longer supported in the local-only Runner; remove SSH/SCP options and use --host-root/--fixture-host"
    ;;
  --golden-prefix)
    require_value "$@"
    golden_prefix="$2"
    shift 2
    ;;
  --host-root | --remote-root)
    require_value "$@"
    host_root="$2"
    shift 2
    ;;
  --local-evidence-dir)
    require_value "$@"
    local_evidence_dir="$2"
    shift 2
    ;;
  --display)
    require_value "$@"
    display="$2"
    shift 2
    ;;
  --proton-wrapper)
    require_value "$@"
    proton_wrapper="$2"
    shift 2
    ;;
  --proton-runner)
    require_value "$@"
    proton_runner="$2"
    shift 2
    ;;
  --graphics-device)
    require_value "$@"
    graphics_device="$2"
    shift 2
    ;;
  --prepare-dir)
    require_value "$@"
    prepare_dir="$2"
    shift 2
    ;;
  --keep-prefix)
    keep_prefix=1
    shift
    ;;
  --dry-run)
    dry_run=1
    shift
    ;;
  -h | --help)
    usage
    exit 0
    ;;
  *) fail "unknown argument: $1" ;;
  esac
done

case "$graphics_device" in
inherit | nvidia) ;;
*) fail "--graphics-device must be inherit or nvidia" ;;
esac
[ -n "$name" ] || fail "--name is required"
[ -n "$version" ] || fail "--version is required"
[ -n "$bundle_root" ] || fail "--bundle-root is required"
case "$transport" in
local | '') ;;
remote | ssh) fail "remote/SSH transport is no longer supported; this Runner is local-only" ;;
*) fail "unsupported transport: $transport (expected local)" ;;
esac
[ -n "$golden_prefix" ] || fail "golden Proton prefix is required; set --golden-prefix or TURBOISM_HOST_VALIDATION_GOLDEN_PREFIX in .env"
[ -n "$host_root" ] || fail "local validation root is required; set --host-root or TURBOISM_HOST_VALIDATION_HOST_ROOT in .env"
[ -n "$proton_runner" ] || fail "Proton runner is required; set --proton-runner or TURBOISM_HOST_VALIDATION_PROTON_RUNNER in .env"
name="$(safe_label "$name")"
run_label="$(safe_label "$run_label")"
[ -n "$name" ] || fail "validation name becomes empty after sanitization"
[ -n "$run_label" ] || fail "run label becomes empty after sanitization"

# Reviewed jar identities are declared once, in reviewed-releases.json; an unreviewed
# version fails closed here before any path or seam decision is made.
reviewed_artifacts_tool="$runner_script_dir/reviewed_host_artifacts.py"
[[ "$version" =~ ^5[0-9]{3}$ ]] || fail "--version must be a compact reviewed Cubism build code such as 5303"
reviewed_jar_sha256="$(python3 "$reviewed_artifacts_tool" sha256 "$version")" ||
  fail "--version must be a reviewed Cubism build: $(python3 "$reviewed_artifacts_tool" versions)"

# Shared runner state variables consumed by the sourcing scope.
: "${agent-}" "${agent_host_class-}" "${agent_timeout-}" "${client_python-}" "${client_script-}"
: "${client_script_remote_name-}" "${cubism_java-}" "${cubism_java_console_marker-}"
: "${deferred_check_state-}" "${display-}" "${dry_run-}" "${editor_window_niri-}"
: "${editor_window_python-}" "${exit_timeout-}" "${fixture_host-}" "${fixture_local-}"
: "${fixture_name-}" "${fixture_name_explicit-}" "${fixture_name_suffix-}" "${fixture_sha256-}"
: "${focus_editor_window-}" "${home_config-}" "${keep_prefix-}" "${local_evidence_dir-}"
: "${poll_seconds-}" "${prepare_dir-}" "${proton_wrapper-}" "${ready_timeout-}"
: "${remote_post_launch-}" "${remote_pre_cleanup-}" "${remote_pre_launch-}"
: "${remote_pre_launch_args_only-}" "${remote_pre_launch_background-}" "${require_assertions-}"
: "${require_fixture_unchanged-}" "${result_file-}" "${result_marker-}" "${result_pass_line-}"
: "${result_timeout-}" "${reviewed_jar_sha256-}" "${trigger_path-}"
