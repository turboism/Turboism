#!/usr/bin/env bash
# Generic exact-host Cubism validation runner.
#
# This script owns only the common host lifecycle:
#   exact identity -> task-scoped CoW prefix -> artifact/fixture staging
#   -> official CubismEditor5.bat launch -> readiness/result polling
#   -> bounded process cleanup -> machine-readable evidence collection.
#
# Feature-specific wrappers provide plugins, JVM properties, markers, triggers,
# and result files. The runner never launches Cubism's Java main class directly.
set -euo pipefail

# The standalone recorder is queue-only and has an exact, separate argv protocol.
# It never enters the Editor/Agent lifecycle below.
if [[ "${1-}" == "--name" && "${2-}" == "official-core" ]]; then
  exec python3 -B "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/host_validation_official_core.py" "$@"
fi

if [[ "${1-}" == "--name" && "${2-}" == "official-viewer" ]]; then
  exec python3 -B "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/host_validation_official_viewer.py" "$@"
fi

# shellcheck source=host-validation-env.sh
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/host-validation-env.sh"
usage() {
  cat <<'EOF'
Usage:
  run-cubism-host-validation.sh \
    --name <validation-name> \
    --version <version-code> \
    --bundle-root <local-directory> \
    --agent <local-agent.jar> \
    --home-config <local-config.json> \
    --plugin <local.jar[:task-name.jar]> [--plugin ...] \
    --aux-agent <local.jar[:task-name.jar]> [--aux-agent ...] \
    [--aux-agent-before-main <task-name.jar> ...] \
    --home-file <local-file:relative-home-path> [--home-file ...] \
    --home-dir <local-directory:relative-home-path> [--home-dir ...] \
    (--fixture-host|--fixture-remote <local-path> | --fixture-local <local-path>) \
    [options]

Result modes (choose one):
  --result-marker <runtime-log PASS marker>
  --result-file <Turboism-home-relative path>
      [--result-pass-line <exact line, default status=PASS>]
      [--result-fail-line <exact line, default status=FAIL>]  repeatable
      [--require-assertions]  require a positive verdict assertion count

Local-only options:
  --host-root <local task root>
  --remote-root <local task root>       compatibility alias for --host-root
  --fixture-host <local fixture>         compatibility alias for --fixture-remote
  --golden-prefix <local Proton prefix>
  --local-evidence-dir <local path>
  --display <X display, default :0>
  --proton-wrapper <local executable, default TURBOISM_HOST_VALIDATION_PROTON_WRAPPER, else shorin-proton-wrapper>
  --proton-runner <local executable>
  --graphics-device <inherit|nvidia>   task-local GPU selection before Proton (default inherit)
  --prepare-dir <path>                  write runner-request.json and exit
  --transport local                     accepted compatibility spelling

Common options:
  --home-file <local-file:relative-home-path>   repeatable
  --home-dir <local-directory:relative-home-path> repeatable
  --remote-pre-launch <local-script>       runs locally before launch
  --remote-post-launch <local-script>      runs locally after Cubism starts
  --remote-pre-cleanup <local-script>      runs locally before cleanup/evidence
  --remote-pre-launch-background           manage a background pre-launch hook
  --remote-pre-launch-args-only            pass only explicit hook args to that hook
  --remote-pre-launch-arg <value>          repeatable hook argument
      Hooks normally receive task, home, evidence, prefix, fixture, run ID, version,
      result timeout, Proton wrapper, Proton runner, and display as positional arguments.
  --fixture-sha256 <expected source hash>
  --fixture-name <task filename suffix>
      The copied project is always prefixed with the generated validation run ID.
  --require-fixture-unchanged
  --ready-marker <runtime-log marker>        repeatable
  --failure-marker <runtime-log marker>      repeatable
  --trigger <Turboism-home-relative path>
  --client-script <local-script[:task-name]>
  --client-python <absolute-interpreter>      run the reviewed Python client with -I
  --focus-editor-window                     opt-in task-local niri focus tracking
  --jvm-option <JVM option>                  repeatable
  --windows-env <NAME=value>                 repeatable task-local launch environment
  --linux-env <NAME=value>                   repeatable job-local Linux launch environment;
      restricted to reviewed Mesa/Proton debug names (mesa_glthread, MESA_*, GALLIUM_HUD*);
      mesa_glthread accepts true/false and resolves together with the deferred-check JVM flag
  --cubism-java <Windows executable path>    override JAVA_EXE in the task-local launch
  --cubism-java-console-marker <exact text>  require this text in Cubism console evidence
  --run-label <label, default r1>
  --agent-timeout <seconds, default 180>
  --agent-host-class <host class to wait for, default com.live2d.cubism.CEAppCtrl>
  --ready-timeout <seconds, default 240>
  --result-timeout <seconds, default 300>
  --exit-timeout <seconds, default 120>
  --poll-seconds <seconds, default 3>
  --keep-prefix
  --dry-run

Migration errors:
  --ssh-host and --ssh-key are rejected; this Runner no longer supports SSH/SCP.

Placeholders in --jvm-option/--windows-env/--remote-pre-launch-arg:
  {TASK_ID}      generated validation run ID
  {HOME}         Windows path to the task-scoped Turboism home
  {FIXTURE}      Windows path to the copied fixture
  {FIXTURE_NAME} copied fixture basename
EOF
}

fail() {
  printf 'host validation: %s\n' "$*" >&2
  exit 1
}

# shellcheck source=host-validation-transport.sh
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/host-validation-transport.sh"

log() {
  printf '[host-validation] %s\n' "$*"
}

require_value() {
  [ "$#" -ge 2 ] || fail "missing value for $1"
}

safe_label() {
  printf '%s' "$1" |
    tr '[:upper:]' '[:lower:]' |
    sed -E 's/[^a-z0-9.-]+/-/g; s/^-+//; s/-+$//; s/-{2,}/-/g'
}

require_relative_path() {
  local value="$1" label="$2"
  [ -n "$value" ] || fail "$label must not be empty"
  # These paths are later used as remote filesystem paths. Keep their grammar
  # deliberately narrower than POSIX: it makes every relative-path interpolation
  # inert even if a future remote operation regresses to shell transport.
  [[ "$value" =~ ^[A-Za-z0-9._-][A-Za-z0-9._/-]*$ ]] ||
    fail "$label must contain only ASCII letters, digits, dot, underscore, dash, and slash: $value"
  case "/$value/" in
  *'//'*) fail "$label must be a normalized relative Unix path: $value" ;;
  esac
  case "$value" in
  . | ./* | */. | */./* | .. | ../* | */.. | */../*) fail "$label must be a normalized relative Unix path: $value" ;;
  esac
}

require_safe_text() {
  local value="$1" label="$2"
  [[ ! "$value" =~ [[:cntrl:]] ]] || fail "$label contains an unsupported control character"
  case "$value" in
  *'"'* | *"'"*) fail "$label contains an unsupported quote" ;;
  esac
}

require_safe_marker() {
  local value="$1" label="$2"
  [[ ! "$value" =~ [[:cntrl:]] ]] || fail "$label contains an unsupported control character"
  [ "${#value}" -le 1024 ] || fail "$label exceeds 1024 characters"
}

require_safe_remote_value() {
  local value="$1" label="$2" forbidden
  require_safe_text "$value" "$label"
  for forbidden in '\\' ';' '|' '&' '$' '`' '(' ')' '<' '>' '!' '#' '*' '?' '[' ']' '{' '}' '~'; do
    [[ "$value" != *"$forbidden"* ]] || fail "$label contains an unsupported shell metacharacter"
  done
}

# Sends untrusted argument values only as a Base64 payload. Remote shell code
# receives no interpolated path or marker values; it decodes the payload into
# positional parameters before using them.
# Execute the reviewed shell payload locally with encoded positional arguments.
# The encoding keeps task paths out of the child command line while preserving
# the old heredoc call shape used by process/evidence helpers.
remote_args_bash() {
  local encoded
  encoded="$(printf '%s\n' "$@" | base64 -w 0)"
  {
    cat <<'LOCAL_ARGS'
remote_args() {
  mapfile -t REMOTE_ARGS < <(printf '%s' "$TURBOISM_ARGS_B64" | base64 -d)
}
remote_args
set -- "${REMOTE_ARGS[@]}"
LOCAL_ARGS
    cat
  } | TURBOISM_ARGS_B64="$encoded" bash -s
}

sha256_file() {
  sha256sum "$1" | cut -d' ' -f1
}

local_path_canonical() {
  realpath -m -- "$1"
}

local_path_is_descendant() {
  local child="$1" parent="$2"
  if [ "$parent" = / ]; then
    [ "$child" != / ] && [[ "$child" == /* ]]
    return
  fi
  [[ "$child" == "$parent"/* ]]
}

local_assert_no_symlink_ancestors() {
  local destination="$1" current=/ part
  local lexical="$destination"
  case "$lexical" in
  /*) ;;
  *) lexical="$PWD/$lexical" ;;
  esac
  IFS=/ read -r -a local_path_parts <<<"${lexical#/}"
  for part in "${local_path_parts[@]}"; do
    case "$part" in
    '' | .) continue ;;
    ..)
      [ "$current" = / ] || current="${current%/*}"
      [ -n "$current" ] || current=/
      ;;
    *)
      if [ "$current" = / ]; then current="/$part"; else current="$current/$part"; fi
      [ ! -L "$current" ] || fail "local destination has a symlink ancestor: $current"
      ;;
    esac
  done
  unset local_path_parts
}

local_assert_destination_safe() {
  local destination="$1" unsafe links
  local_assert_no_symlink_ancestors "$destination"
  [ ! -L "$destination" ] || fail "local destination is a symlink: $destination"
  if [ -f "$destination" ]; then
    links="$(stat -c %h -- "$destination")" || fail "cannot inspect local destination: $destination"
    [[ "$links" =~ ^[0-9]+$ && "$links" -le 1 ]] || fail "local destination is hardlinked: $destination"
    return 0
  fi
  [ -d "$destination" ] || return 0
  unsafe="$(find -P "$destination" -mindepth 1 \( -type l -o \( -type f -links +1 \) \) -print -quit)" ||
    fail "cannot inspect local destination tree: $destination"
  [ -z "$unsafe" ] || fail "local destination tree contains a symlink or hardlink: $unsafe"
}

local_assert_copy_safe() {
  local source="$1" destination="$2" recursive="${3:-0}" source_abs destination_abs
  source_abs="$(local_path_canonical "$source")" || fail "cannot canonicalize local source: $source"
  destination_abs="$(local_path_canonical "$destination")" || fail "cannot canonicalize local destination: $destination"
  [ "$source_abs" != "$destination_abs" ] || fail "local copy source-equals-destination: $source"
  if [ -e "$source" ] && [ -e "$destination" ] && [ "$source" -ef "$destination" ]; then
    fail "local copy source and destination alias: $source"
  fi
  if [ "$recursive" = 1 ]; then
    local_path_is_descendant "$destination_abs" "$source_abs" &&
      fail "local copy destination inside source: $destination"
    local_path_is_descendant "$source_abs" "$destination_abs" &&
      fail "local copy source inside destination: $source"
  fi
  local_assert_destination_safe "$destination"
}

local_prepare_directory() {
  local destination="$1"
  local_assert_destination_safe "$destination"
  mkdir -p -- "$destination"
}

local_copy_to() {
  local recursive=0 source destination
  if [ "${1:-}" = --recursive ]; then
    recursive=1
    shift
  fi
  [ "$#" -eq 2 ] || fail "internal local copy-to argument error"
  source="$1"
  destination="$2"
  local_assert_copy_safe "$source" "$destination" "$recursive"
  if [ "$recursive" = 1 ]; then cp -a -- "$source" "$destination"; else cp -- "$source" "$destination"; fi
}

local_copy_from() {
  local recursive=0 source destination
  if [ "${1:-}" = --recursive ]; then
    recursive=1
    shift
  fi
  [ "$#" -eq 2 ] || fail "internal local copy-from argument error"
  source="$1"
  destination="$2"
  local_assert_copy_safe "$source" "$destination" "$recursive"
  if [ "$recursive" = 1 ]; then cp -a -- "$source" "$destination"; else cp -- "$source" "$destination"; fi
}

local_copy_dir_contents_to() {
  local source="$1" destination="$2"
  local_assert_copy_safe "$source/." "$destination" 1
  cp -a -- "$source/." "$destination/"
}

local_copy_host_file() {
  local source="$1" destination="$2"
  local_assert_copy_safe "$source" "$destination" 0
  cp --reflink=auto -- "$source" "$destination"
}

local_remove_tree() {
  local target="$1"
  local_assert_no_symlink_ancestors "$target"
  [ ! -L "$target" ] || fail "local cleanup target is a symlink: $target"
  rm -rf -- "$target"
}

transport_command() {
  # Command strings are assembled only from validated, runner-owned values.
  bash -c "$1"
}

z_path() {
  local unix_path="$1"
  printf 'Z:%s' "${unix_path//\//\\}"
}

windows_java_tool_option() {
  local option="$1"
  case "$option" in
  *' '* | *'"'*)
    option="${option//\"/\\\"}"
    printf '"%s"' "$option"
    ;;
  *) printf '%s' "$option" ;;
  esac
}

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
reviewed_artifacts_tool="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/reviewed_host_artifacts.py"
[[ "$version" =~ ^5[0-9]{3}$ ]] || fail "--version must be a compact reviewed Cubism build code such as 5303"
reviewed_jar_sha256="$(python3 "$reviewed_artifacts_tool" sha256 "$version")" ||
  fail "--version must be a reviewed Cubism build: $(python3 "$reviewed_artifacts_tool" versions)"

case "$version" in
5303)
  cubism_win='C:\Program Files\Live2D Cubism 5.3.03'
  cubism_rel='pfx/drive_c/Program Files/Live2D Cubism 5.3.03'
  uniform_seam_reviewed=1
  ;;
5302)
  cubism_win='C:\Program Files\Live2D Cubism 5.3'
  cubism_rel='pfx/drive_c/Program Files/Live2D Cubism 5.3'
  uniform_seam_reviewed=1
  ;;
5203)
  cubism_win='C:\Program Files\Live2D Cubism 5.2'
  cubism_rel='pfx/drive_c/Program Files/Live2D Cubism 5.2'
  uniform_seam_reviewed=1
  ;;
*)
  semver="${version:0:1}.${version:1:1}.${version:2:2}"
  cubism_win="C:\\Program Files\\Live2D Cubism $semver"
  cubism_rel="pfx/drive_c/Program Files/Live2D Cubism $semver"
  # The deferred GL error-check seam requires the uniform-location lifecycle
  # bytecode profile, now pinned for every admitted reviewed release.
  # The reviewed-artifact check above rejects all other versions.
  uniform_seam_reviewed=1
  ;;
esac

for numeric in "$agent_timeout" "$ready_timeout" "$result_timeout" "$exit_timeout" "$poll_seconds"; do
  [[ "$numeric" =~ ^[1-9][0-9]*$ ]] || fail "timeouts and poll interval must be positive integers"
done

bundle_root="$(cd "$bundle_root" 2>/dev/null && pwd)" || fail "bundle root does not exist: $bundle_root"
agent="${agent:-$bundle_root/turboism-agent.jar}"
[ -f "$agent" ] || fail "agent does not exist: $agent"
agent="$(cd "$(dirname "$agent")" && pwd -P)/$(basename "$agent")"
[ "${#plugins[@]}" -gt 0 ] || [ "${#aux_agents[@]}" -gt 0 ] ||
  fail "at least one --plugin or --aux-agent is required"

for value in "$golden_prefix" "$host_root" "$display" "$proton_wrapper" "$proton_runner"; do
  [ -z "$value" ] || require_safe_remote_value "$value" "local path or executable"
done
# Runtime locations are fixed now, never resolved against the worker's cwd.
for path_variable in golden_prefix host_root proton_runner; do
  printf -v "$path_variable" '%s' "$(
    python3 - "${!path_variable}" <<'PY'
import os, sys
print(os.path.abspath(sys.argv[1]))
PY
  )"
done
if [ "$dry_run" = 0 ]; then
  if [[ "$proton_wrapper" != */* ]]; then
    proton_wrapper_name="$proton_wrapper"
    proton_wrapper="$(command -v -- "$proton_wrapper")" ||
      fail "Proton wrapper executable not found on PATH: $proton_wrapper_name (set TURBOISM_HOST_VALIDATION_PROTON_WRAPPER in .env or pass --proton-wrapper)"
  fi
  proton_wrapper="$(
    python3 - "$proton_wrapper" <<'PY'
import os, sys
print(os.path.abspath(sys.argv[1]))
PY
  )"
  [ -x "$proton_wrapper" ] ||
    fail "Proton wrapper is not executable: $proton_wrapper (set TURBOISM_HOST_VALIDATION_PROTON_WRAPPER in .env or pass --proton-wrapper)"
fi
if [ -n "$home_config" ]; then
  require_safe_text "$home_config" "home config path"
  [ -f "$home_config" ] || fail "home config does not exist: $home_config"
  home_config="$(cd "$(dirname "$home_config")" && pwd)/$(basename "$home_config")"
fi

if [ -n "$fixture_host" ] && [ -n "$fixture_local" ]; then
  fail "use only one of --fixture-host/--fixture-remote or --fixture-local"
fi
if [ -z "$fixture_host" ] && [ -z "$fixture_local" ]; then
  fail "one of --fixture-host/--fixture-remote or --fixture-local is required"
fi
if [ -n "$fixture_host" ]; then
  require_safe_text "$fixture_host" "fixture host path"
  [ -f "$fixture_host" ] || fail "fixture host path does not exist: $fixture_host"
  fixture_host="$(cd "$(dirname "$fixture_host")" && pwd)/$(basename "$fixture_host")"
fi
if [ -n "$fixture_local" ]; then
  require_safe_text "$fixture_local" "local fixture path"
  [ -f "$fixture_local" ] || fail "local fixture does not exist: $fixture_local"
  fixture_local="$(cd "$(dirname "$fixture_local")" && pwd)/$(basename "$fixture_local")"
fi
if [ -n "$fixture_sha256" ]; then
  [[ "$fixture_sha256" =~ ^[0-9a-fA-F]{64}$ ]] ||
    fail "fixture SHA-256 must contain exactly 64 hexadecimal characters"
  fixture_sha256="${fixture_sha256,,}"
fi
if [ -n "$fixture_name" ]; then
  [[ "$fixture_name" =~ ^[A-Za-z0-9._-]+$ ]] ||
    fail "fixture name must be a simple filename suffix"
  fixture_name_suffix="$fixture_name"
fi

if [ -n "$result_marker" ] && [ -n "$result_file" ]; then
  fail "use only one result mode: --result-marker or --result-file"
fi
if [ -z "$result_marker" ] && [ -z "$result_file" ]; then
  fail "one result mode is required"
fi
if [ "$require_assertions" = 1 ] && [ -z "$result_file" ]; then
  fail "--require-assertions needs --result-file"
fi
[ -z "$result_file" ] || require_relative_path "$result_file" "result file"
[ -z "$trigger_path" ] || require_relative_path "$trigger_path" "trigger path"

if [ -n "$client_python" ]; then
  [ -n "$client_script" ] || fail "--client-python requires --client-script"
  require_safe_text "$client_python" "client Python interpreter"
  [[ "$client_python" == /* ]] && [ -f "$client_python" ] && [ -x "$client_python" ] ||
    fail "client Python interpreter must be an absolute executable file"
fi
if [ -n "$client_script" ]; then
  local_path="$client_script"
  if [[ "$client_script" == *:* ]]; then
    local_path="${client_script%%:*}"
    client_script_remote_name="${client_script#*:}"
  fi
  [ -n "$local_path" ] || fail "client script path must not be empty"
  require_safe_text "$local_path" "client script path"
  [ -f "$local_path" ] || fail "client script does not exist: $local_path"
  local_path="$(cd "$(dirname "$local_path")" && pwd)/$(basename "$local_path")"
  client_script_remote_name="${client_script_remote_name:-$(basename "$local_path")}"
  [[ "$client_script_remote_name" =~ ^[A-Za-z0-9._-]+$ ]] ||
    fail "client script task name must be a simple filename: $client_script_remote_name"
  client_script="$local_path"
fi

for marker in "${ready_markers[@]}" "${failure_markers[@]}" "$result_marker" "$result_pass_line" "${result_fail_lines[@]}" "$cubism_java_console_marker"; do
  [ -z "$marker" ] || require_safe_marker "$marker" "marker"
done
for option in "${jvm_options[@]}" "${remote_pre_launch_args[@]}"; do
  require_safe_text "$option" "JVM or hook option"
done
windows_environment_names=()
exit_diagnostic=0
for assignment in "${windows_environment[@]}"; do
  require_safe_text "$assignment" "Windows environment assignment"
  [[ "$assignment" =~ ^[A-Za-z_][A-Za-z0-9_]*=.+$ ]] ||
    fail "Windows environment assignment must use NAME=value: $assignment"
  environment_name=${assignment%%=*}
  environment_value=${assignment#*=}
  environment_name_normalized=${environment_name^^}
  case "$environment_name_normalized" in
  JAVA_TOOL_OPTIONS | _JAVA_OPTIONS | JDK_JAVA_OPTIONS)
    fail "Windows environment assignment may not override $environment_name"
    ;;
  TURBOISM_MI3D_EXIT_DIAGNOSTIC)
    [ "$environment_value" = "1" ] ||
      fail "Windows environment assignment TURBOISM_MI3D_EXIT_DIAGNOSTIC must be exactly 1"
    exit_diagnostic=1
    ;;
  esac
  for existing_name in "${windows_environment_names[@]}"; do
    [ "$existing_name" != "$environment_name_normalized" ] ||
      fail "duplicate Windows environment name: $environment_name"
  done
  windows_environment_names+=("$environment_name_normalized")
  for forbidden in '%' '!' '^' '&' '|' '<' '>' '`' '$' ';' '"'; do
    [[ "$environment_value" != *"$forbidden"* ]] ||
      fail "Windows environment value contains an unsupported command character: $forbidden"
  done
done

# Job-local Linux-side environment. Only reviewed Mesa/Proton debug names may
# pass; the value charset excludes every shell metacharacter so the generated
# launch script can export them literally without quoting risk. Linux names are
# case-sensitive (mesa_glthread is lowercase); duplicates compare exactly.
linux_environment_names=()
for assignment in "${linux_environment[@]}"; do
  require_safe_text "$assignment" "Linux environment assignment"
  [[ "$assignment" =~ ^([A-Za-z_][A-Za-z0-9_]*)=.+$ ]] ||
    fail "Linux environment assignment must use NAME=value: $assignment"
  environment_name="${BASH_REMATCH[1]}"
  environment_value="${assignment#*=}"
  case "$environment_name" in
  mesa_glthread | GALLIUM_HUD | GALLIUM_HUD_PERIOD) ;;
  *) [[ "$environment_name" =~ ^MESA_[A-Z0-9_]{1,48}$ ]] ||
    fail "Linux environment name is not an admitted Mesa debug variable: $environment_name" ;;
  esac
  [[ "$environment_value" =~ ^[A-Za-z0-9._:,=+/-]{1,200}$ ]] ||
    fail "Linux environment value contains an unsupported character"
  for existing_name in "${linux_environment_names[@]}"; do
    [ "$existing_name" != "$environment_name" ] ||
      fail "duplicate Linux environment name: $environment_name"
  done
  linux_environment_names+=("$environment_name")
done

for hook in "$remote_pre_launch" "$remote_post_launch" "$remote_pre_cleanup"; do
  if [ -n "$hook" ]; then
    require_safe_text "$hook" "local hook path"
    [ -f "$hook" ] || fail "local hook does not exist: $hook"
    hook="$(cd "$(dirname "$hook")" && pwd)/$(basename "$hook")"
  fi
done
if [ "$remote_pre_launch_background" = 1 ] && [ -z "$remote_pre_launch" ]; then
  fail "--remote-pre-launch-background requires --remote-pre-launch"
fi
if [ "$remote_pre_launch_args_only" = 1 ] && [ -z "$remote_pre_launch" ]; then
  fail "--remote-pre-launch-args-only requires --remote-pre-launch"
fi

if [ -n "$cubism_java" ]; then
  require_safe_text "$cubism_java" "Cubism Java path"
  case "$cubism_java" in
  [A-Za-z]:\\*.exe) ;;
  *) fail "Cubism Java path must be an absolute Windows .exe path: $cubism_java" ;;
  esac
  [[ "$cubism_java" != */* ]] || fail "Cubism Java path must use Windows backslashes: $cubism_java"
  for forbidden in '%' '!' '^' '&' '|' '<' '>' '`' '$' ';'; do
    [[ "$cubism_java" != *"$forbidden"* ]] ||
      fail "Cubism Java path contains an unsupported command character: $forbidden"
  done
fi

resolved_plugins=()
remote_plugin_names=()
for spec in "${plugins[@]}"; do
  local_path="$spec"
  remote_name=''
  if [[ "$spec" == *:* ]]; then
    local_path="${spec%%:*}"
    remote_name="${spec#*:}"
  fi
  [ -n "$local_path" ] || fail "plugin path must not be empty"
  require_safe_text "$local_path" "plugin path"
  [ -f "$local_path" ] || fail "plugin does not exist: $local_path"
  local_path="$(cd "$(dirname "$local_path")" && pwd)/$(basename "$local_path")"
  remote_name="${remote_name:-$(basename "$local_path")}"
  [[ "$remote_name" =~ ^[A-Za-z0-9._-]+$ ]] || fail "remote plugin name must be a simple filename: $remote_name"
  for existing_name in "${remote_plugin_names[@]}"; do
    [ "$existing_name" != "$remote_name" ] || fail "duplicate remote plugin name: $remote_name"
  done
  remote_plugin_names+=("$remote_name")
  resolved_plugins+=("$local_path:$remote_name")
done

resolved_home_files=()
resolved_home_dirs=()
for spec in "${home_files[@]}"; do
  [[ "$spec" == *:* ]] || fail "home-file requires local-file:relative-home-path"
  local_path="${spec%%:*}"
  relative_path="${spec#*:}"
  [ -f "$local_path" ] || fail "home-file source does not exist: $local_path"
  require_safe_text "$local_path" "home-file source"
  require_relative_path "$relative_path" "home-file destination"
  local_path="$(cd "$(dirname "$local_path")" && pwd)/$(basename "$local_path")"
  resolved_home_files+=("$local_path:$relative_path")
done
for spec in "${home_dirs[@]}"; do
  [[ "$spec" == *:* ]] || fail "home-dir requires local-directory:relative-home-path"
  local_path="${spec%%:*}"
  relative_path="${spec#*:}"
  [ -d "$local_path" ] || fail "home-dir source does not exist: $local_path"
  require_safe_text "$local_path" "home-dir source"
  require_relative_path "$relative_path" "home-dir destination"
  local_path="$(cd "$local_path" && pwd)"
  resolved_home_dirs+=("$local_path:$relative_path")
done

resolved_aux_agents=()
aux_agent_remote_names=()
for spec in "${aux_agents[@]}"; do
  local_path="$spec"
  remote_name=''
  if [[ "$spec" == *:* ]]; then
    local_path="${spec%%:*}"
    remote_name="${spec#*:}"
    [ -n "$remote_name" ] || fail "aux-agent remote name must not be empty"
  fi
  [ -n "$local_path" ] || fail "aux-agent path must not be empty"
  case "$local_path" in
  *:*) fail "aux-agent path must not contain ':'; use the optional remote name suffix" ;;
  esac
  require_safe_text "$local_path" "aux-agent path"
  [ -f "$local_path" ] || fail "aux-agent does not exist: $local_path"
  local_path="$(cd "$(dirname "$local_path")" && pwd)/$(basename "$local_path")"
  remote_name="${remote_name:-$(basename "$local_path")}"
  [[ "$remote_name" =~ ^[A-Za-z0-9._-]+$ ]] ||
    fail "aux-agent remote name must be a simple filename: $remote_name"
  [ "$remote_name" != "." ] && [ "$remote_name" != ".." ] ||
    fail "aux-agent remote name must not be . or .."
  for existing_name in "${aux_agent_remote_names[@]}"; do
    [ "$existing_name" != "$remote_name" ] ||
      fail "duplicate aux-agent remote name: $remote_name"
  done
  for existing_name in "${remote_plugin_names[@]}"; do
    [ "$existing_name" != "$remote_name" ] ||
      fail "aux-agent remote name conflicts with plugin name: $remote_name"
  done
  aux_agent_remote_names+=("$remote_name")
  resolved_aux_agents+=("$local_path:$remote_name")
done

for before_name in "${aux_agents_before_main[@]}"; do
  before_found=0
  for existing_name in "${aux_agent_remote_names[@]}"; do
    [ "$existing_name" = "$before_name" ] && before_found=1 && break
  done
  [ "$before_found" = 1 ] ||
    fail "--aux-agent-before-main must name a resolved aux-agent remote name: $before_name"
done

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
queue_admission_json=''
supervisor_cleanup=0
if [ "$dry_run" = 0 ] && [ -z "$prepare_dir" ] && {
  [ "${TURBOISM_QUEUE_ADMISSION_FD+x}" = x ] || [ "${TURBOISM_QUEUE_JOB_ID+x}" = x ] ||
    [ "${TURBOISM_QUEUE_ATTEMPT_ID+x}" = x ] || [ "${TURBOISM_QUEUE_RUN_ID+x}" = x ]
}; then
  # Verify inherited lock, durable attempt, live supervisor and ancestry before
  # using the controlled run ID or creating any task/prefix/hook side effects.
  queue_admission_json="$(python3 "$repo_root/scripts/preview/host_validation.py" _admit)" ||
    fail "worker admission rejected"
  supervisor_cleanup="$(
    python3 - "$queue_admission_json" <<'PY'
import json, sys
print(1 if json.loads(sys.argv[1]).get('cleanupOwner') == 'supervisor' else 0)
PY
  )"
fi
timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
if [ "${TURBOISM_QUEUE_RUN_ID+x}" = x ] && [ -n "$TURBOISM_QUEUE_RUN_ID" ]; then
  [[ "$TURBOISM_QUEUE_RUN_ID" =~ ^[A-Za-z0-9._-]{1,128}$ ]] ||
    fail "TURBOISM_QUEUE_RUN_ID must be a safe bounded run ID"
  run_id="$TURBOISM_QUEUE_RUN_ID"
  task_id="$run_id"
elif [ "${TURBOISM_HOST_VALIDATION_RUN_NONCE+x}" = x ]; then
  [[ "$TURBOISM_HOST_VALIDATION_RUN_NONCE" =~ ^[A-Za-z0-9._-]{1,32}$ ]] ||
    fail "TURBOISM_HOST_VALIDATION_RUN_NONCE must be a safe bounded label"
  run_nonce="$TURBOISM_HOST_VALIDATION_RUN_NONCE"
  run_id="$name-$version-$run_label-$timestamp-$run_nonce"
  task_id="$run_id"
else
  run_nonce="$(printf '%06d' "$$")"
  run_id="$name-$version-$run_label-$timestamp-$run_nonce"
  task_id="$run_id"
fi

if [ -n "$fixture_name" ]; then
  fixture_name_suffix="$fixture_name"
else
  source_fixture_name="${fixture_local:+$(basename "$fixture_local")}"
  source_fixture_name="${source_fixture_name:-$(basename "$fixture_host")}"
  case "$source_fixture_name" in
  *.*) fixture_name_suffix=".${source_fixture_name##*.}" ;;
  *) fixture_name_suffix='' ;;
  esac
fi
if [ "$fixture_name_explicit" = 1 ]; then
  fixture_name="$task_id-$fixture_name_suffix"
else
  fixture_name="$task_id$fixture_name_suffix"
fi
[[ "$fixture_name" =~ ^[A-Za-z0-9._-]+$ ]] || fail "fixture name must be a simple filename"

if [ -n "$remote_pre_launch" ]; then
  remote_pre_launch="$(cd "$(dirname "$remote_pre_launch")" && pwd)/$(basename "$remote_pre_launch")"
fi
if [ -n "$remote_post_launch" ]; then
  remote_post_launch="$(cd "$(dirname "$remote_post_launch")" && pwd)/$(basename "$remote_post_launch")"
fi
if [ -n "$remote_pre_cleanup" ]; then
  remote_pre_cleanup="$(cd "$(dirname "$remote_pre_cleanup")" && pwd)/$(basename "$remote_pre_cleanup")"
fi

task_dir="$host_root/$name/$version-$run_label/$task_id"
home_dir="$task_dir/turboism-home"
prefix_dir="$task_dir/prefix"
evidence_dir="$task_dir/evidence"
fixture_path="$task_dir/$fixture_name"
golden_cubism="$golden_prefix/$cubism_rel"
cloned_cubism="$prefix_dir/$cubism_rel"
local_evidence_dir="${local_evidence_dir:-$repo_root/build/host-validation/$name/$version/$task_id}"
if [ "$transport" = local ]; then
  host_validation_transport_assert_destination_tree_safe "$task_dir"
  host_validation_transport_assert_destination_tree_safe "$home_dir"
  host_validation_transport_assert_destination_tree_safe "$evidence_dir"
  host_validation_transport_assert_copy_safe "$golden_prefix" "$prefix_dir" 1
  host_validation_transport_assert_copy_safe "$evidence_dir/." "$local_evidence_dir/" 1
  if [ -n "$fixture_host" ]; then
    host_validation_transport_assert_copy_safe "$fixture_host" "$fixture_path" 0
  else
    host_validation_transport_assert_copy_safe "$fixture_local" "$fixture_path" 0
  fi
fi

normalized_argv=(
  --name "$name" --version "$version" --bundle-root "$bundle_root" --agent "$agent"
  --fixture-sha256 "$fixture_sha256"
  --golden-prefix "$golden_prefix" --host-root "$host_root"
  --local-evidence-dir "$local_evidence_dir" --display "$display"
  --proton-wrapper "$proton_wrapper" --proton-runner "$proton_runner"
  --graphics-device "$graphics_device"
  --run-label "$run_label" --agent-timeout "$agent_timeout"
  --agent-host-class "$agent_host_class" --ready-timeout "$ready_timeout"
  --result-timeout "$result_timeout" --exit-timeout "$exit_timeout"
  --poll-seconds "$poll_seconds"
)
[ "$fixture_name_explicit" = 1 ] && normalized_argv+=(--fixture-name "$fixture_name_suffix")
if [ -n "$home_config" ]; then normalized_argv+=(--home-config "$home_config"); fi
for spec in "${resolved_plugins[@]}"; do normalized_argv+=(--plugin "$spec"); done
for spec in "${resolved_aux_agents[@]}"; do normalized_argv+=(--aux-agent "$spec"); done
for before_name in "${aux_agents_before_main[@]}"; do normalized_argv+=(--aux-agent-before-main "$before_name"); done
for spec in "${resolved_home_files[@]}"; do normalized_argv+=(--home-file "$spec"); done
for spec in "${resolved_home_dirs[@]}"; do normalized_argv+=(--home-dir "$spec"); done
if [ -n "$fixture_host" ]; then normalized_argv+=(--fixture-host "$fixture_host"); else normalized_argv+=(--fixture-local "$fixture_local"); fi
if [ -n "$remote_pre_launch" ]; then normalized_argv+=(--remote-pre-launch "$remote_pre_launch"); fi
if [ -n "$remote_post_launch" ]; then normalized_argv+=(--remote-post-launch "$remote_post_launch"); fi
if [ -n "$remote_pre_cleanup" ]; then normalized_argv+=(--remote-pre-cleanup "$remote_pre_cleanup"); fi
[ "$remote_pre_launch_background" = 1 ] && normalized_argv+=(--remote-pre-launch-background)
[ "$remote_pre_launch_args_only" = 1 ] && normalized_argv+=(--remote-pre-launch-args-only)
for hook_arg in "${remote_pre_launch_args[@]}"; do normalized_argv+=(--remote-pre-launch-arg "$hook_arg"); done
[ "$require_fixture_unchanged" = 1 ] && normalized_argv+=(--require-fixture-unchanged)
for marker in "${ready_markers[@]}"; do normalized_argv+=(--ready-marker "$marker"); done
for marker in "${failure_markers[@]}"; do normalized_argv+=(--failure-marker "$marker"); done
if [ -n "$result_marker" ]; then
  normalized_argv+=(--result-marker "$result_marker")
else
  normalized_argv+=(--result-file "$result_file" --result-pass-line "$result_pass_line")
  for fail_line in "${result_fail_lines[@]}"; do normalized_argv+=(--result-fail-line "$fail_line"); done
  [ "$require_assertions" = 1 ] && normalized_argv+=(--require-assertions)
fi
[ -n "$trigger_path" ] && normalized_argv+=(--trigger "$trigger_path")
[ -n "$client_script" ] && normalized_argv+=(--client-script "$client_script:$client_script_remote_name")
[ -n "$client_python" ] && normalized_argv+=(--client-python "$client_python")
if [ "$focus_editor_window" = 1 ]; then
  [ -n "$editor_window_niri" ] || editor_window_niri="$(command -v niri || true)"
  [ -n "$editor_window_python" ] || editor_window_python="$(command -v python3 || true)"
  [ -x "$editor_window_niri" ] && [ -x "$editor_window_python" ] || fail 'window focus requires niri and Python'
  normalized_argv+=(--focus-editor-window --editor-window-niri "$editor_window_niri" --editor-window-python "$editor_window_python")
elif [ -n "$editor_window_niri$editor_window_python" ]; then
  fail 'window helper dependencies require --focus-editor-window'
fi
for option in "${jvm_options[@]}"; do normalized_argv+=(--jvm-option "$option"); done
for assignment in "${windows_environment[@]}"; do normalized_argv+=(--windows-env "$assignment"); done
for assignment in "${linux_environment[@]}"; do normalized_argv+=(--linux-env "$assignment"); done
[ -n "$cubism_java" ] && normalized_argv+=(--cubism-java "$cubism_java")
[ -n "$cubism_java_console_marker" ] && normalized_argv+=(--cubism-java-console-marker "$cubism_java_console_marker")
[ "$keep_prefix" = 1 ] && normalized_argv+=(--keep-prefix)
normalized_argv+=(--transport local)

write_runner_request() {
  local output="$prepare_dir/runner-request.json" temporary
  local_prepare_directory "$prepare_dir"
  local_assert_destination_safe "$output"
  temporary="$(mktemp "$prepare_dir/.runner-request.json.XXXXXX")"
  python3 - "$temporary" -- "${normalized_argv[@]}" <<'PY'
import json
import os
import sys
from pathlib import Path

target = Path(sys.argv[1])
separator = sys.argv.index("--", 2)
argv = sys.argv[separator + 1:]
payload = {"schemaVersion": 1, "argv": argv, "environment": {}}
target.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
os.replace(target, Path(sys.argv[1]).with_name("runner-request.json"))
PY
}

if [ -n "$prepare_dir" ]; then
  write_runner_request
  printf 'preparedRequest=%s\n' "$prepare_dir/runner-request.json"
  exit 0
fi

# Resolve preferences, final JVM overrides and prerequisites before generating
# either half of the combined Mesa/deferred option. Runtime admission still
# verifies the host bytecode; its ACTIVE marker is checked below.
mesa_gl_thread=0
input_path_elision=0
upload_elision=0
uniform_location_cache=0
model_update_skip=0
incremental_update=0
safe_mode=0
uniform_hook_enabled=1
deferred_hook_enabled=1
config_readable=1
launcher_prefs="$(
  python3 - "$home_config" <<'PY'
import json, sys
try:
    document = {}
    if sys.argv[1]:
        with open(sys.argv[1], 'rb') as stream:
            data = stream.read(65537)
        if len(data) > 65536:
            raise ValueError('oversize config')
        document = json.loads(data)
    if not isinstance(document, dict):
        raise ValueError('config must be an object')
    launcher = document.get('launcher', {})
    hooks = document.get('hooks', {})
    if not isinstance(launcher, dict) or not isinstance(hooks, dict):
        raise ValueError('invalid launcher/hooks')
    safe = document.get('safeMode', False)
    disabled = hooks.get('disabledIds', [])
    if type(safe) is not bool or not isinstance(disabled, list) or any(
            not isinstance(item, str) for item in disabled):
        raise ValueError('invalid startup policy')
    preferences = {}
    for name, default in (
        ('mesaGlThread', False),
        ('inputPathElision', False),
        ('uploadElision', False),
        ('uniformLocationCache', False),
        ('modelUpdateSkip', False),
        ('incrementalUpdate', False),
    ):
        value = launcher.get(name, default)
        if type(value) is not bool:
            raise ValueError('invalid launcher boolean')
        preferences[name] = int(value)
    for name, value in preferences.items():
        print('%s=%s' % (name, value))
    print('safeMode=%d' % safe)
    print('uniformHook=%d' % ('cubism.render.uniform-location-cache' not in disabled))
    print('deferredHook=%d' % ('cubism.render.mesa-gl-thread' not in disabled))
except (OSError, ValueError, TypeError):
    # Do not turn a parse failure into optimization opt-in. The runtime's full
    # schema/host admission can reject further cases and emits an INACTIVE warning.
    print('configReadable=0')
PY
)"
while IFS='=' read -r pref_name pref_value; do
  case "$pref_name" in
  mesaGlThread) mesa_gl_thread="$pref_value" ;;
  inputPathElision) input_path_elision="$pref_value" ;;
  uploadElision) upload_elision="$pref_value" ;;
  uniformLocationCache) uniform_location_cache="$pref_value" ;;
  modelUpdateSkip) model_update_skip="$pref_value" ;;
  incrementalUpdate) incremental_update="$pref_value" ;;
  safeMode) safe_mode="$pref_value" ;;
  uniformHook) uniform_hook_enabled="$pref_value" ;;
  deferredHook) deferred_hook_enabled="$pref_value" ;;
  configReadable) config_readable="$pref_value" ;;
  esac
done <<PREFS
$launcher_prefs
PREFS

# Match Boolean.parseBoolean (including empty/bare properties), with the JVM's
# last-value-wins semantics. Remove the managed tokens and emit one canonical
# value each only after dependency resolution.
mesa_jvm_declared=0
validation_error_elision=0
resolved_jvm_options=()
for option in "${jvm_options[@]}"; do
  property="${option%%=*}"
  value=''
  [[ "$option" != *=* ]] || value="${option#*=}"
  boolean_value=0
  [[ "${value,,}" != true ]] || boolean_value=1
  case "$property" in
  -Dturboism.optimization.mesaGlThread)
    mesa_gl_thread="$boolean_value"
    mesa_jvm_declared=1
    ;;
  -Dturboism.optimization.inputPathElision) input_path_elision="$boolean_value" ;;
  -Dturboism.optimization.uploadElision) upload_elision="$boolean_value" ;;
  -Dturboism.optimization.uniformLocationCache) uniform_location_cache="$boolean_value" ;;
  -Dturboism.optimization.modelUpdateSkip) model_update_skip="$boolean_value" ;;
  -Dturboism.optimization.incrementalUpdate) incremental_update="$boolean_value" ;;
  -Dturboism.validation.glGetErrorElision)
    validation_error_elision="$boolean_value"
    resolved_jvm_options+=("$option")
    ;;
  *) resolved_jvm_options+=("$option") ;;
  esac
done
mesa_declared=0
for assignment in "${linux_environment[@]}"; do
  case "$assignment" in
  mesa_glthread=*)
    mesa_declared=1
    case "${assignment#*=}" in
    true) mesa_pin_resolved=1 ;;
    false) mesa_pin_resolved=0 ;;
    *) fail "mesa_glthread must be true or false" ;;
    esac
    if [ "$mesa_jvm_declared" = 1 ] && [ "$mesa_gl_thread" != "$mesa_pin_resolved" ]; then
      fail "conflicting mesaGlThread overrides: final JVM property and mesa_glthread disagree"
    fi
    mesa_gl_thread="$mesa_pin_resolved"
    ;;
  esac
done
mesa_gl_thread_reason=resolved
if [ "${uniform_seam_reviewed:-0}" = 0 ]; then
  mesa_gl_thread_reason='version-uniform-seam-unreviewed'
elif [ "$config_readable" = 0 ]; then
  mesa_gl_thread_reason=config-unreadable
elif [ "$safe_mode" = 1 ]; then
  mesa_gl_thread_reason=safe-mode
elif [ "$uniform_hook_enabled" = 0 ]; then
  mesa_gl_thread_reason=uniform-hook-disabled
elif [ "$deferred_hook_enabled" = 0 ]; then
  mesa_gl_thread_reason=deferred-hook-disabled
elif [ "$uniform_location_cache" = 0 ]; then
  mesa_gl_thread_reason=uniform-location-cache-disabled
elif [ "$validation_error_elision" = 1 ]; then
  mesa_gl_thread_reason=validation-elision-enabled
fi
if [ "$mesa_gl_thread_reason" != resolved ]; then
  if [ "$mesa_gl_thread" = 1 ]; then
    log "WARNING: disabling mesaGlThread and deferred checking: $mesa_gl_thread_reason"
  fi
  mesa_gl_thread=0
fi

# Both dry-run and the actual JAVA_TOOL_OPTIONS consume this exact resolved list.
for preference in mesaGlThread inputPathElision uploadElision uniformLocationCache modelUpdateSkip incrementalUpdate; do
  case "$preference" in
  mesaGlThread) value="$mesa_gl_thread" ;;
  inputPathElision) value="$input_path_elision" ;;
  uploadElision) value="$upload_elision" ;;
  uniformLocationCache) value="$uniform_location_cache" ;;
  modelUpdateSkip) value="$model_update_skip" ;;
  incrementalUpdate) value="$incremental_update" ;;
  esac
  literal=false
  [ "$value" = 0 ] || literal=true
  resolved_jvm_options+=("-Dturboism.optimization.$preference=$literal")
done
jvm_options=("${resolved_jvm_options[@]}")
mesa_literal=false
[ "$mesa_gl_thread" = 0 ] || mesa_literal=true
if [ "$mesa_declared" = 1 ]; then
  for index in "${!linux_environment[@]}"; do
    case "${linux_environment[$index]}" in
    mesa_glthread=*) linux_environment[$index]="mesa_glthread=$mesa_literal" ;;
    esac
  done
elif [ "$mesa_gl_thread" = 1 ]; then
  linux_environment+=("mesa_glthread=true")
  linux_environment_names+=("mesa_glthread")
fi
# This launch path always runs under Wine/Proton: publish the managed marker
# so the JVM-side Proton-default resolution for the scoped options has an
# authoritative signal instead of relying only on generic Wine markers.
turboism_proton_declared=0
for existing_name in "${linux_environment_names[@]}"; do
  [ "$existing_name" = "TURBOISM_PROTON" ] && turboism_proton_declared=1 && break
done
if [ "$turboism_proton_declared" = 0 ]; then
  linux_environment+=("TURBOISM_PROTON=1")
  linux_environment_names+=("TURBOISM_PROTON")
fi

if [ "$dry_run" = 1 ]; then
  printf '%s\n' \
    "name=$name" \
    "transport=local" \
    "version=$version" \
    "validationHostVersionJvmOption=-Dturboism.validation.hostVersion=$version" \
    "taskId=$task_id" \
    "runId=$run_id" \
    "bundleRoot=$bundle_root" \
    "agent=$agent" \
    "agentStage=$task_dir/turboism-agent.jar" \
    "homeConfigStage=$home_dir/config.json" \
    "fixtureHost=$fixture_host" \
    "fixtureLocal=$fixture_local" \
    "fixtureName=$fixture_name" \
    "fixtureNameSuffix=$fixture_name_suffix" \
    "fixturePath=$fixture_path" \
    "validationFixtureNameJvmOption=-Dturboism.validation.fixtureName=$fixture_name" \
    "taskDir=$task_dir" \
    "hostRoot=$host_root" \
    "remoteRoot=$host_root" \
    "homeDir=$home_dir" \
    "pluginStageDir=$home_dir/plugins" \
    "auxAgentDir=$task_dir/agents" \
    "ordinaryPluginCount=${#resolved_plugins[@]}" \
    "auxAgentCount=${#resolved_aux_agents[@]}" \
    "homeFileCount=${#resolved_home_files[@]}" \
    "homeDirCount=${#resolved_home_dirs[@]}" \
    "remotePreLaunch=$remote_pre_launch" \
    "remotePostLaunch=$remote_post_launch" \
    "remotePreCleanup=$remote_pre_cleanup" \
    "windowsEnvironmentCount=${#windows_environment[@]}" \
    "linuxEnvironmentCount=${#linux_environment[@]}" \
    "graphicsDevice=$graphics_device" \
    "goldenCubism=$golden_cubism" \
    "clonedCubism=$cloned_cubism" \
    "expectedJarSha256=$reviewed_jar_sha256" \
    "resultMarker=$result_marker" \
    "resultFile=$result_file" \
    "trigger=$trigger_path" \
    "cubismJava=$cubism_java" \
    "cubismJavaConsoleMarker=$cubism_java_console_marker" \
    "clientScript=$client_script" \
    "clientScriptTaskName=$client_script_remote_name" \
    "evidenceArchiver=$repo_root/scripts/preview/archive-cubism-host-evidence.sh" \
    "localEvidenceDir=$local_evidence_dir" \
    "mesaGlThread=$mesa_gl_thread" \
    "mesaGlThreadReason=$mesa_gl_thread_reason" \
    "inputPathElision=$input_path_elision" \
    "modelUpdateSkip=$model_update_skip" \
    "incrementalUpdate=$incremental_update"
  for index in "${!resolved_plugins[@]}"; do printf 'plugin.%s=%s\n' "$index" "${resolved_plugins[$index]}"; done
  for index in "${!resolved_home_files[@]}"; do printf 'homeFile.%s=%s\n' "$index" "${resolved_home_files[$index]}"; done
  for index in "${!resolved_home_dirs[@]}"; do printf 'homeDir.%s=%s\n' "$index" "${resolved_home_dirs[$index]}"; done
  if [ -n "$client_script" ]; then
    printf 'clientScript.sha256=%s\n' "$(sha256_file "$client_script")"
    printf 'clientScript.localPath=%s\n' "$client_script"
  fi
  printf 'turboismAgent.javaToolOption=-javaagent:%s=home=%s;timeoutSeconds=%s\n' \
    "$(z_path "$task_dir/turboism-agent.jar")" "$(z_path "$home_dir")" "$agent_timeout"
  for index in "${!resolved_aux_agents[@]}"; do
    local_path="${resolved_aux_agents[$index]%%:*}"
    remote_name="${resolved_aux_agents[$index]#*:}"
    printf 'auxAgent.%s=%s\n' "$index" "${resolved_aux_agents[$index]}"
    printf 'auxAgent.%s.localPath=%s\n' "$index" "$local_path"
    printf 'auxAgent.%s.javaToolOption=-javaagent:%s\n' "$index" "$(z_path "$task_dir/agents/$remote_name")"
  done
  dry_win_home="$(z_path "$home_dir")"
  dry_win_fixture="$(z_path "$fixture_path")"
  for index in "${!windows_environment[@]}"; do
    dry_environment="${windows_environment[$index]}"
    dry_environment="${dry_environment//\{TASK_ID\}/$task_id}"
    dry_environment="${dry_environment//\{HOME\}/$dry_win_home}"
    dry_environment="${dry_environment//\{FIXTURE\}/$dry_win_fixture}"
    dry_environment="${dry_environment//\{FIXTURE_NAME\}/$fixture_name}"
    printf 'windowsEnvironment.%s=%s\n' "$index" "$dry_environment"
  done
  for index in "${!linux_environment[@]}"; do
    printf 'linuxEnvironment.%s=%s\n' "$index" "${linux_environment[$index]}"
  done
  for index in "${!jvm_options[@]}"; do
    dry_option="${jvm_options[$index]}"
    dry_option="${dry_option//\{TASK_ID\}/$task_id}"
    dry_option="${dry_option//\{HOME\}/$dry_win_home}"
    dry_option="${dry_option//\{FIXTURE\}/$dry_win_fixture}"
    dry_option="${dry_option//\{FIXTURE_NAME\}/$fixture_name}"
    printf 'jvmOption.%s=%s\n' "$index" "$dry_option"
    printf 'jvmOption.%s.quoted=%s\n' "$index" "$(windows_java_tool_option "$dry_option")"
  done
  exit 0
fi

if [ -z "$queue_admission_json" ]; then
  # Ordinary direct Runner calls join the same durable queue. Waiting here is
  # only a client concern; its exit never releases or cancels the host slot.
  prepare_dir="$(mktemp -d)"
  trap 'rm -rf -- "$prepare_dir"' EXIT
  write_runner_request
  python3 "$repo_root/scripts/preview/host_validation.py" _enqueue-runner \
    --request "$prepare_dir/runner-request.json"
  exit $?
fi

local_tmp="$(mktemp -d)"
launched=0
evidence_collected=0
success=0
wrapper_cleanup_done=0
pre_cleanup_hook_done=0
background_hook_started=0
process_cleanup_done=0
process_cleanup_status='not-run'
cleanup_status='unknown'
identity_status='UNKNOWN'
identity_expected_sha256="$reviewed_jar_sha256"
identity_actual_sha256=''
fixture_before_sha256=''
fixture_after_sha256=''
source_before_sha256=''
source_after_sha256=''
wrapper_exit=''
normal_exit=0
fixture_unchanged=0
golden_unchanged=0
local_prepare_directory "$task_dir"
local_prepare_directory "$home_dir/plugins"
local_prepare_directory "$home_dir/state"
local_prepare_directory "$home_dir/logs"
local_prepare_directory "$task_dir/agents"
local_prepare_directory "$evidence_dir"
local_assert_copy_safe "$golden_prefix" "$prefix_dir" 1
local_assert_copy_safe "$evidence_dir/." "$local_evidence_dir/" 1

: >"$evidence_dir/owned-pids.tsv"

process_start_time() {
  local pid="$1"
  python3 - "$pid" <<'PY'
from pathlib import Path
import sys

pid = sys.argv[1]
try:
    raw = (Path('/proc') / pid / 'stat').read_bytes()
except (OSError, ValueError):
    raise SystemExit(1)
closing = raw.rfind(b')')
if closing < 0:
    raise SystemExit(1)
fields = raw[closing + 2:].split()
if len(fields) < 20:
    raise SystemExit(1)
print(fields[19].decode('ascii'))
PY
}

record_owned_process_identity() {
  local pid="$1" role="$2" start confirm
  [[ "$pid" =~ ^[1-9][0-9]*$ ]] || return 0
  start="$(process_start_time "$pid" 2>/dev/null || true)"
  if [ -z "$start" ]; then
    printf 'pid=%s role=%s binding=unproven-start-unreadable\n' "$pid" "$role" \
      >>"$evidence_dir/launch-ownership-unproven.txt"
    return 0
  fi
  confirm="$(process_start_time "$pid" 2>/dev/null || true)"
  if [ "$confirm" != "$start" ]; then
    printf 'pid=%s role=%s binding=unproven-start-changed\n' "$pid" "$role" \
      >>"$evidence_dir/launch-ownership-unproven.txt"
    return 0
  fi
  printf '%s\t%s\t%s\n' "$pid" "$start" "$role" >>"$evidence_dir/owned-pids.tsv"
  printf 'pid=%s start=%s role=%s binding=observed-not-atomic\n' \
    "$pid" "$start" "$role" >>"$evidence_dir/launch-ownership-unproven.txt"
}

remote_process_alive() {
  [ ! -s "$evidence_dir/wrapper.exit" ] || return 1
  [ -s "$evidence_dir/wrapper.pid" ] || return 1
  local pid expected actual
  pid="$(cat "$evidence_dir/wrapper.pid" 2>/dev/null || true)"
  expected="$(awk -F '\t' '$3 == "wrapper" { print $2; exit }' "$evidence_dir/owned-pids.tsv" 2>/dev/null || true)"
  [[ "$pid" =~ ^[1-9][0-9]*$ ]] || return 1
  [ -n "$expected" ] || return 1
  actual="$(process_start_time "$pid" 2>/dev/null || true)"
  [ "$actual" = "$expected" ] || return 1
  kill -0 "$pid" 2>/dev/null
}

remote_normal_exit_evidence_seen() {
  if [ -f "$evidence_dir/cubism-console.txt" ] &&
    grep -Eq -- '-- successfully exited pid:[0-9]+ --' "$evidence_dir/cubism-console.txt"; then
    return 0
  fi
  case "$version" in
  50* | 51* | 52*)
    local log_file
    log_file="$(latest_runtime_log)"
    [ -n "$log_file" ] || return 1
    runtime_log_contains "$log_file" 'Stopping Turboism Developer Preview' &&
      runtime_log_contains "$log_file" 'Turboism core shutdown'
    ;;
  *) return 1 ;;
  esac
}

remote_record_wrapper_cleanup() {
  printf 'reason=%s\ncleanupOwner=supervisor\n' "$1" \
    >"$evidence_dir/wrapper.cleanup"
}

remote_stop_process_tree() {
  if [ "$supervisor_cleanup" = 1 ]; then
    # This Runner itself is contained. Only its outside supervisor can prove
    # the whole cgroup empty after we exit; no local process scan may do so.
    process_cleanup_done=1
    process_cleanup_status='deferred'
    cleanup_status='unknown'
    return 0
  fi
  [ "$process_cleanup_done" = 0 ] || return 0
  process_cleanup_done=1
  local candidate pid expected_start comm signal_rc
  local cleanup_uncertain=0 scan_failed=0 selected_identity_uncertain=0
  local observed_task_process=0 wineserver_observed=0
  local processes=()
  local protected_ancestors=()
  declare -A process_start_times=()

  record_uncertain() {
    cleanup_uncertain=1
    printf '%s\n' "$1" >>"$evidence_dir/task-process-cleanup-uncertain.txt"
  }

  is_protected_ancestor() {
    local candidate="$1" ancestor
    [ "$candidate" != "$$" ] || return 0
    for ancestor in "${protected_ancestors[@]}"; do
      [ "$candidate" != "$ancestor" ] || return 0
    done
    return 1
  }

  # shellcheck disable=SC2120 # Optional proc_root argument is passed by host-validation unit tests.
  scan_owned_processes() {
    local proc_root="${1:-/proc}"
    python3 - "$task_dir" "$prefix_dir/pfx" "$proc_root" <<'PY'
from pathlib import Path
import os
import sys

task = sys.argv[1].encode()
prefix = sys.argv[2].encode()
proc_root = Path(sys.argv[3])
self_pid = str(os.getpid())

def fail_scan(message):
    print(f'proc-scan-error: {message}', file=sys.stderr)
    raise SystemExit(2)

def path_token(token, root):
    return token == root or token.startswith(root + b'/')

def start_time(raw):
    closing = raw.rfind(b')')
    if closing < 0:
        return None
    fields = raw[closing + 2:].split()
    return fields[19].decode('ascii') if len(fields) >= 20 else None

try:
    processes = list(proc_root.iterdir())
except OSError as exc:
    fail_scan(f'{proc_root}: {exc}')

for proc in processes:
    if not proc.name.isdigit() or proc.name == self_pid:
        continue
    try:
        raw_cmdline = (proc / 'cmdline').read_bytes()
        raw_environ = (proc / 'environ').read_bytes()
        stat = (proc / 'stat').read_bytes()
        comm = (proc / 'comm').read_bytes().rstrip(b'\n').decode('utf-8', 'replace')
        argv = [token for token in raw_cmdline.split(b'\x00') if token]
        exact_environment = False
        for entry in raw_environ.split(b'\x00'):
            key, separator, value = entry.partition(b'=')
            if not separator:
                continue
            if key == b'TURBOISM_HOST_VALIDATION_TASK_DIR' and value == task:
                exact_environment = True
            if key == b'WINEPREFIX' and value == prefix:
                exact_environment = True
        exact_argument = any(path_token(token, task) or path_token(token, prefix) for token in argv)
        if exact_environment or exact_argument:
            start = start_time(stat)
            if start is None:
                fail_scan(f'{proc}: malformed stat start time')
            print(f'{proc.name}\t{start}\t{comm}')
    except (OSError, UnicodeError, ValueError) as exc:
        fail_scan(f'{proc}: {exc}')
PY
  }

  add_process() {
    local candidate="$1" supplied_start="${2:-}" role="${3:-candidate}" observed_start
    [[ "$candidate" =~ ^[1-9][0-9]*$ ]] || return 0
    if is_protected_ancestor "$candidate"; then
      record_uncertain "protected ancestor candidate pid=$candidate role=$role"
      return 0
    fi
    if [ -z "$supplied_start" ]; then
      record_uncertain "unbound process candidate pid=$candidate role=$role"
      return 0
    fi
    observed_start="$(process_start_time "$candidate" 2>/dev/null || true)"
    if [ -z "$observed_start" ]; then
      if [ -e "/proc/$candidate" ]; then
        record_uncertain "unable to read process identity pid=$candidate role=$role"
      fi
      return 0
    fi
    if [ "$observed_start" != "$supplied_start" ]; then
      printf 'pid-reused pid=%s expectedStart=%s observedStart=%s role=%s\n' \
        "$candidate" "$supplied_start" "$observed_start" "$role" \
        >>"$evidence_dir/task-process-cleanup.pid-reuse"
      selected_identity_uncertain=1
      return 0
    fi
    if [ -n "${process_start_times[$candidate]+x}" ]; then
      if [ "${process_start_times[$candidate]}" != "$observed_start" ]; then
        record_uncertain "pid identity changed pid=$candidate role=$role"
        selected_identity_uncertain=1
      fi
      return 0
    fi
    processes+=("$candidate")
    process_start_times["$candidate"]="$observed_start"
    printf '%s\t%s\t%s\n' "$candidate" "$observed_start" "$role" \
      >>"$evidence_dir/task-process-selected.tsv"
  }

  process_is_same_instance() {
    local candidate="$1" expected="${process_start_times[$1]:-}" observed
    [ -n "$expected" ] || return 1
    [ -e "/proc/$candidate" ] || return 1
    observed="$(process_start_time "$candidate" 2>/dev/null || true)"
    if [ -z "$observed" ]; then
      record_uncertain "unable to re-read process identity pid=$candidate"
      selected_identity_uncertain=1
      return 1
    fi
    if [ "$observed" != "$expected" ]; then
      printf 'pid-reused-before-signal pid=%s expectedStart=%s observedStart=%s\n' \
        "$candidate" "$expected" "$observed" \
        >>"$evidence_dir/task-process-cleanup.pid-reuse"
      selected_identity_uncertain=1
      return 1
    fi
    kill -0 "$candidate" 2>/dev/null
  }

  signal_pidfd() {
    local candidate="$1" expected="$2" signal="$3"
    python3 - "$candidate" "$expected" "$signal" <<'PY'
from pathlib import Path
import os
import signal
import sys

pid = int(sys.argv[1])
expected = sys.argv[2]
signal_name = sys.argv[3]

def start_time(pid_value):
    raw = (Path('/proc') / str(pid_value) / 'stat').read_bytes()
    closing = raw.rfind(b')')
    if closing < 0:
        raise ValueError('malformed stat')
    fields = raw[closing + 2:].split()
    if len(fields) < 20:
        raise ValueError('short stat')
    return fields[19].decode('ascii')

try:
    pidfd_open = getattr(os, 'pidfd_open')
    pidfd_send_signal = getattr(signal, 'pidfd_send_signal')
except AttributeError as exc:
    print(f'pidfd unavailable: {exc}', file=sys.stderr)
    raise SystemExit(10)

try:
    pidfd = pidfd_open(pid)
except OSError as exc:
    print(f'pidfd open failed for {pid}: {exc}', file=sys.stderr)
    raise SystemExit(11)
try:
    observed = start_time(pid)
    if observed != expected:
        print(f'pidfd identity mismatch pid={pid} expected={expected} observed={observed}', file=sys.stderr)
        raise SystemExit(12)
    signal_number = getattr(signal, f'SIG{signal_name}')
    pidfd_send_signal(signal_number, pidfd)
except ProcessLookupError as exc:
    print(f'pidfd target already exited pid={pid}: {exc}', file=sys.stderr)
    raise SystemExit(13)
except OSError as exc:
    print(f'pidfd signal failed for {pid}: {exc}', file=sys.stderr)
    raise SystemExit(14)
finally:
    os.close(pidfd)
PY
  }

  signal_selected() {
    local signal="$1" index candidate expected
    for ((index = ${#processes[@]} - 1; index >= 0; index--)); do
      candidate="${processes[$index]}"
      expected="${process_start_times[$candidate]:-}"
      if process_is_same_instance "$candidate"; then
        if signal_pidfd "$candidate" "$expected" "$signal"; then
          :
        else
          signal_rc=$?
          case "$signal_rc" in
          12)
            selected_identity_uncertain=1
            printf 'pidfd identity mismatch before signal pid=%s signal=%s\n' \
              "$candidate" "$signal" >>"$evidence_dir/task-process-cleanup.pid-reuse"
            ;;
          *)
            record_uncertain "pidfd signal unavailable pid=$candidate signal=$signal status=$signal_rc"
            ;;
          esac
        fi
      elif [ -e "/proc/$candidate" ]; then
        record_uncertain "selected process identity could not be proven pid=$candidate signal=$signal"
      fi
    done
  }

  selected_is_alive() {
    local candidate
    for candidate in "${processes[@]}"; do
      if process_is_same_instance "$candidate"; then
        return 0
      fi
    done
    return 1
  }

  : >"$evidence_dir/task-process-selected.tsv"
  : >"$evidence_dir/task-process-cleanup-uncertain.txt"
  : >"$evidence_dir/task-process-cleanup.pid-reuse"
  : >"$evidence_dir/task-process-survivors.txt"

  # Do not walk children with ps --ppid: its parent PID can be reused between
  # lookup and enumeration. Full /proc attribution below is the only candidate
  # source, and every candidate carries its observed start time.
  local cursor="$$" parent
  while [[ "$cursor" =~ ^[1-9][0-9]*$ ]] && [ "$cursor" -ne 1 ]; do
    parent="$(awk '{print $4}' "/proc/$cursor/stat" 2>/dev/null || true)"
    if ! [[ "$parent" =~ ^[1-9][0-9]*$ ]]; then
      record_uncertain "could not verify protected ancestor chain from pid=$cursor"
      break
    fi
    protected_ancestors+=("$parent")
    cursor="$parent"
  done

  local owned_scan="$local_tmp/owned-processes-before-cleanup.tsv"
  if ! scan_owned_processes >"$owned_scan"; then
    record_uncertain 'owned process scan failed before cleanup'
    scan_failed=1
  fi
  if [ "$scan_failed" = 0 ]; then
    while IFS=$'\t' read -r pid expected_start comm; do
      [ -n "$pid" ] || continue
      observed_task_process=1
      add_process "$pid" "$expected_start" owned-scan
      case "$comm" in
      wineserver | wineserver.*) wineserver_observed=1 ;;
      esac
    done <"$owned_scan"
  fi

  if [ "$scan_failed" = 0 ] && [ "${#processes[@]}" -gt 0 ]; then
    signal_selected TERM
    for _ in $(seq 1 10); do
      selected_is_alive || break
      sleep 1
    done
    if selected_is_alive; then
      signal_selected KILL
      for _ in $(seq 1 10); do
        selected_is_alive || break
        sleep 1
      done
    fi
  fi

  local stable_empty=0 scan_pass=0 current_scan found
  while [ "$scan_pass" -lt 3 ] && [ "$scan_failed" = 0 ]; do
    scan_pass=$((scan_pass + 1))
    current_scan="$local_tmp/owned-processes-after-$scan_pass.tsv"
    if ! scan_owned_processes >"$current_scan"; then
      record_uncertain "owned process scan failed after cleanup pass=$scan_pass"
      scan_failed=1
      break
    fi
    found=0
    while IFS=$'\t' read -r pid expected_start comm; do
      [ -n "$pid" ] || continue
      found=1
      observed_task_process=1
      add_process "$pid" "$expected_start" post-cleanup
    done <"$current_scan"
    if [ "$found" = 0 ]; then
      stable_empty=$((stable_empty + 1))
    else
      stable_empty=0
      signal_selected TERM
      sleep 1
      if selected_is_alive; then
        signal_selected KILL
      fi
    fi
  done

  if [ "$scan_failed" = 0 ] && selected_is_alive; then
    record_uncertain 'selected task process remained alive after final scan'
  fi

  # Stable empty scans are only observations. Without a task supervisor/cgroup
  # proof, a detached or late-born child cannot be excluded, so launched tasks
  # never claim safe cleanup from this Runner alone.
  if [ "$launched" = 1 ] || [ "$background_hook_started" = 1 ]; then
    record_uncertain 'late-born or detached task processes cannot be excluded without supervisor proof'
  fi

  {
    printf 'taskDir=%s\n' "$task_dir"
    printf 'trackedProcesses=%s\n' "${#processes[@]}"
    printf 'postCleanupScanPasses=%s\n' "$scan_pass"
    printf 'stableEmptyScans=%s\n' "$stable_empty"
    printf 'wineserverObservedByExactOwnership=%s\n' "$wineserver_observed"
    printf 'automaticSignalMethod=pidfd\n'
    printf 'lateProcessExclusion=unproven-without-supervisor\n'
    printf 'cleanupUncertain=%s\n' "$cleanup_uncertain"
  } >"$evidence_dir/task-process-cleanup.properties"
  if [ "$stable_empty" -lt 2 ] || [ "$cleanup_uncertain" = 1 ] ||
    [ "$selected_identity_uncertain" = 1 ] || [ "$scan_failed" = 1 ] ||
    [ "$observed_task_process" = 1 ] || [ "$launched" = 1 ] ||
    [ "$background_hook_started" = 1 ]; then
    if [ -f "$current_scan" ]; then
      while IFS=$'\t' read -r pid expected_start comm; do
        [ -n "$pid" ] || continue
        printf '%s\t%s\t%s\n' "$pid" "$expected_start" "$comm" \
          >>"$evidence_dir/task-process-survivors.txt"
      done <"$current_scan"
    fi
    process_cleanup_status='unknown'
    return 1
  fi
  rm -f -- "$evidence_dir/task-process-survivors.txt"
  process_cleanup_status='safe'
}

latest_runtime_log() {
  # Runtime logging may not have created its directory on the first poll.
  [ -d "$home_dir/logs/runtime" ] || return 0
  find "$home_dir/logs/runtime" -type f -name '*.log' -printf '%T@ %p\n' 2>/dev/null |
    sort -nr | head -n 1 | cut -d' ' -f2-
}

runtime_log_contains() {
  local log_file="$1" marker="$2"
  grep -Fq -- "$marker" "$log_file"
}

result_file_contains() {
  local relative="$1" line="$2"
  python3 - "$home_dir/$relative" "$line" <<'PY'
import os
import sys
from pathlib import Path

path = Path(sys.argv[1])
if not path.is_file():
    raise SystemExit(1)
expected = os.fsencode(sys.argv[2])
with path.open('rb') as result:
    for raw in result:
        if raw.removesuffix(b'\n').removesuffix(b'\r') == expected:
            raise SystemExit(0)
raise SystemExit(1)
PY
}

# The decisive verdict assertion count, printed as one decimal number. `assertions.verdict`
# wins over the `assertions` total so INFO-only diagnostics cannot mask a run that decided
# nothing. Exit 1 when the result file publishes no count; a malformed value prints -1.
result_file_assertion_count() {
  local relative="$1"
  python3 - "$home_dir/$relative" <<'PY'
import sys
from pathlib import Path

path = Path(sys.argv[1])
if not path.is_file():
    raise SystemExit(1)
counts = {}
for raw in path.read_bytes().split(b'\n'):
    text = raw.decode('utf-8', 'replace').strip()
    key, separator, value = text.partition('=')
    if not separator or key.strip() not in ('assertions', 'assertions.verdict'):
        continue
    try:
        counts[key.strip()] = int(value.strip())
    except ValueError:
        counts[key.strip()] = -1
for key in ('assertions.verdict', 'assertions'):
    if key in counts:
        print(counts[key])
        raise SystemExit(0)
raise SystemExit(1)
PY
}

# Snapshot the task-bound Java process evidence: Linux thread comm names
# (a Mesa glthread worker appears as "gl0" per util_queue "%s%i" naming) and the
# whitelisted debug variables the process actually inherited. Task binding uses
# the exact TURBOISM_HOST_VALIDATION_TASK_DIR marker first and a normalized
# WINEPREFIX path second, never a comm substring on foreign jobs. The Java
# process is the task-bound process whose comm (or argv0 basename) is a
# java-family name — java.exe or javaw.exe — because the official launcher may
# start either. Every task-bound process and every process carrying a
# WINEPREFIX marker is listed as diagnostics so a zero-match run shows exactly
# which name or path form the field used.
capture_java_gl_evidence() {
  local phase="$1"
  local proc_root="${2:-/proc}"
  if ! python3 - "$phase" "$task_dir" "$prefix_dir" "$evidence_dir" "$proc_root" <<'PY'; then
import os
import re
import sys
from pathlib import Path

phase = sys.argv[1]
task_dir = sys.argv[2]
prefix_arg = sys.argv[3]
evidence = Path(sys.argv[4])
proc_root = Path(sys.argv[5])

task_dir_real = os.path.realpath(task_dir)
prefix_real = {os.path.realpath(prefix_arg),
               os.path.realpath(os.path.join(prefix_arg, "pfx"))}

JAVA_COMMS = {"java.exe", "javaw.exe", "java", "javaw"}

def environ_map(raw):
    entries = {}
    for entry in raw.split(b"\x00"):
        if not entry or b"=" not in entry:
            continue
        name, _, value = entry.partition(b"=")
        entries[name.decode("utf-8", "replace")] = value.decode("utf-8", "replace")
    return entries

def start_time(stat):
    closing = stat.rfind(b")")
    if closing < 0:
        return None
    fields = stat[closing + 2:].split()
    return fields[19].decode("ascii") if len(fields) >= 20 else None

def admitted_env_name(name):
    return name == "mesa_glthread" or name.startswith("MESA_") or name.startswith("GALLIUM_HUD")

def java_match(comm, cmdline):
    if comm.lower() in JAVA_COMMS:
        return "comm"
    argv0 = cmdline.split(b"\x00", 1)[0].replace(b"\\", b"/").rsplit(b"/", 1)[-1].lower()
    if argv0 in {b"java.exe", b"javaw.exe", b"java", b"javaw"}:
        return "cmdline"
    return ""

task_bound = []
prefix_carriers = []
for proc in proc_root.iterdir():
    if not proc.name.isdigit():
        continue
    try:
        comm = (proc / "comm").read_bytes().rstrip(b"\n").decode("utf-8", "replace")
        environ = environ_map((proc / "environ").read_bytes())
        try:
            cmdline = (proc / "cmdline").read_bytes()
        except OSError:
            cmdline = b""
        try:
            start = start_time((proc / "stat").read_bytes())
        except OSError:
            start = None
    except OSError:
        continue
    wineprefix = environ.get("WINEPREFIX")
    marker = environ.get("TURBOISM_HOST_VALIDATION_TASK_DIR")
    if wineprefix is not None or marker is not None:
        prefix_carriers.append((proc.name, comm, wineprefix or "", marker or ""))
    bound_via = ""
    if marker is not None and os.path.realpath(marker) == task_dir_real:
        bound_via = "taskDir"
    elif wineprefix is not None and os.path.realpath(wineprefix) in prefix_real:
        bound_via = "wineprefix"
    if bound_via:
        task_bound.append({
            "pid": int(proc.name), "comm": comm, "environ": environ,
            "cmdline": cmdline, "start": start, "via": bound_via,
        })

matches = []
for proc in task_bound:
    matched = java_match(proc["comm"], proc["cmdline"])
    if matched:
        proc["match"] = matched
        matches.append(proc)

thread_rows = []
gl_thread_count = 0
for proc in matches:
    pid = proc["pid"]
    proc["threadCount"] = 0
    try:
        tasks = sorted((proc_root / str(pid) / "task").iterdir(), key=lambda path: int(path.name))
        for task in tasks:
            try:
                comm = (task / "comm").read_bytes().rstrip(b"\n").decode("utf-8", "replace")
            except OSError:
                continue
            # Wine tags thread comm names with the process image ("java.exe:gl0"),
            # so the Mesa glthread worker matches a gl<index> suffix after an
            # optional "<image>:" prefix — never a bare substring.
            if re.search(r"(^|:)gl[0-9]+$", comm):
                gl_thread_count += 1
            proc["threadCount"] += 1
            thread_rows.append(f"{pid}\t{task.name}\t{comm}")
    except OSError:
        thread_rows.append(f"{pid}\tunreadable\tprocess-vanished")

def clean(text):
    return re.sub(r"[\x00-\x1f\x7f]", "?", text)

with (evidence / f"java-process.{phase}.properties").open("w", encoding="utf-8") as stream:
    stream.write("schemaVersion=2\n")
    stream.write(f"phase={phase}\n")
    stream.write(f"javaProcessCount={len(matches)}\n")
    stream.write(f"glThreadCount={gl_thread_count}\n")
    stream.write(f"taskProcessCount={len(task_bound)}\n")
    stream.write(f"prefixCarrierCount={len(prefix_carriers)}\n")
    for index, proc in enumerate(matches):
        stream.write(f"java.{index}.pid={proc['pid']}\n")
        stream.write(f"java.{index}.start={proc['start'] or 'unknown'}\n")
        stream.write(f"java.{index}.comm={clean(proc['comm'])}\n")
        stream.write(f"java.{index}.match={proc['match']}\n")
        stream.write(f"java.{index}.boundVia={proc['via']}\n")
        stream.write(f"java.{index}.threadCount={proc.get('threadCount', 0)}\n")
    for index, proc in enumerate(task_bound):
        stream.write(f"task.{index}.pid={proc['pid']}\n")
        stream.write(f"task.{index}.comm={clean(proc['comm'])}\n")
        stream.write(f"task.{index}.boundVia={proc['via']}\n")
        stream.write(f"task.{index}.wineprefix={clean(proc['environ'].get('WINEPREFIX', 'ABSENT'))}\n")
    for index, (pid, comm, wineprefix, marker) in enumerate(prefix_carriers):
        stream.write(f"carrier.{index}.pid={pid}\n")
        stream.write(f"carrier.{index}.comm={clean(comm)}\n")
        stream.write(f"carrier.{index}.wineprefix={clean(wineprefix or 'ABSENT')}\n")
        stream.write(f"carrier.{index}.taskDir={clean(marker or 'ABSENT')}\n")

with (evidence / f"java-threads.{phase}.txt").open("w", encoding="utf-8") as stream:
    stream.write("pid\ttid\tcomm\n")
    for row in thread_rows:
        stream.write(row + "\n")

observed_glthread = False
with (evidence / f"java-environ.{phase}.properties").open("w", encoding="utf-8") as stream:
    stream.write("schemaVersion=2\n")
    stream.write(f"phase={phase}\n")
    for proc in matches:
        for name, value in sorted(proc["environ"].items()):
            if not admitted_env_name(name):
                continue
            if re.search(r"[\x00-\x1f\x7f]", value):
                continue
            stream.write(f"java.{proc['pid']}.{name}={value}\n")
            if name == "mesa_glthread":
                observed_glthread = True
        stream.write(f"java.{proc['pid']}.wineprefix={clean(proc['environ'].get('WINEPREFIX', 'ABSENT'))}\n")
        stream.write(f"java.{proc['pid']}.taskDir={clean(proc['environ'].get('TURBOISM_HOST_VALIDATION_TASK_DIR', 'ABSENT'))}\n")
    if not observed_glthread:
        stream.write("mesa_glthread=ABSENT\n")
PY
    printf 'schemaVersion=1\nphase=%s\ncapture=error\n' "$phase" \
      >"$evidence_dir/java-gl-${phase}.properties"
    return 0
  fi
}

verify_staged_artifacts() {
  local phase="$1" actual expected spec local_path remote_name
  expected="$(sha256_file "$agent")"
  actual="$(sha256_file "$task_dir/turboism-agent.jar")"
  [ "$actual" = "$expected" ] || fail "staged agent hash mismatch"
  for spec in "${resolved_plugins[@]}"; do
    local_path="${spec%%:*}"
    remote_name="${spec#*:}"
    expected="$(sha256_file "$local_path")"
    actual="$(sha256_file "$home_dir/plugins/$remote_name")"
    [ "$actual" = "$expected" ] || fail "staged plugin hash mismatch: $remote_name"
  done
  for spec in "${resolved_home_files[@]}"; do
    local_path="${spec%%:*}"
    relative_path="${spec#*:}"
    expected="$(sha256_file "$local_path")"
    actual="$(sha256_file "$home_dir/$relative_path")"
    [ "$actual" = "$expected" ] || fail "staged home-file hash mismatch: $relative_path"
  done
  for spec in "${resolved_home_dirs[@]}"; do
    local_path="${spec%%:*}"
    relative_path="${spec#*:}"
    local_hash="$(tar -C "$local_path" --sort=name --mtime='UTC 1970-01-01' --owner=0 --group=0 --numeric-owner -cf - . | sha256sum | cut -d' ' -f1)"
    staged_hash="$(tar -C "$home_dir/$relative_path" --sort=name --mtime='UTC 1970-01-01' --owner=0 --group=0 --numeric-owner -cf - . | sha256sum | cut -d' ' -f1)"
    [ "$staged_hash" = "$local_hash" ] || fail "staged home-dir hash mismatch: $relative_path"
  done
  if [ "${#resolved_aux_agents[@]}" -gt 0 ]; then
    local aux_hash_file="$local_tmp/aux-agent-hashes-$phase.properties"
    : >"$aux_hash_file"
    for index in "${!resolved_aux_agents[@]}"; do
      local_path="${resolved_aux_agents[$index]%%:*}"
      remote_name="${resolved_aux_agents[$index]#*:}"
      expected="$(sha256_file "$local_path")"
      actual="$(sha256_file "$task_dir/agents/$remote_name")"
      printf 'auxAgent.%s.name=%s\n' "$index" "$remote_name" >>"$aux_hash_file"
      printf 'auxAgent.%s.localSha256=%s\n' "$index" "$expected" >>"$aux_hash_file"
      printf 'auxAgent.%s.stagedSha256=%s\n' "$index" "$actual" >>"$aux_hash_file"
      [ "$actual" = "$expected" ] || fail "staged aux-agent hash mismatch: $remote_name"
    done
  fi
}

collect_launch_diagnostics() {
  # Self-contained launch-side attribution for runs that failed before Java
  # produced a runtime log: the generated launchers, the Proton wrapper's own
  # log (wine/cmd output can end up only there), the wrapper exit state and a
  # summary properties file the triage rules can classify on.
  local wrapper_log='' wrapper_exit_value
  [ ! -f "$task_dir/launch.bat" ] || cp -- "$task_dir/launch.bat" "$evidence_dir/launch.bat" 2>/dev/null || true
  [ ! -f "$task_dir/launch.sh" ] || cp -- "$task_dir/launch.sh" "$evidence_dir/launch.sh" 2>/dev/null || true
  if [ -f "$evidence_dir/launcher.out" ]; then
    wrapper_log="$(sed -n 's/^Log: //p' "$evidence_dir/launcher.out" | head -n 1)"
    if [ -n "$wrapper_log" ] && [ -f "$wrapper_log" ]; then
      cp -- "$wrapper_log" "$evidence_dir/proton-wrapper.log" 2>/dev/null || true
    fi
  fi
  wrapper_exit_value="$(cat "$evidence_dir/wrapper.exit" 2>/dev/null || true)"
  {
    printf 'schemaVersion=1\n'
    printf 'wrapperExit=%s\n' "${wrapper_exit_value:-ABSENT}"
    printf 'launcherOutBytes=%s\n' "$(stat -c %s "$evidence_dir/launcher.out" 2>/dev/null || printf '0')"
    printf 'cubismConsolePresent=%s\n' "$([ -s "$evidence_dir/cubism-console.txt" ] && printf '1' || printf '0')"
    printf 'runtimeLogPresent=%s\n' "$([ -f "$evidence_dir/turboism.log" ] && printf '1' || printf '0')"
    printf 'deferredCheck=%s\n' "$deferred_check_state"
    printf 'mesaGlThreadEffective=%s\n' "$mesa_gl_thread"
    printf 'protonWrapperLog=%s\n' "${wrapper_log:-ABSENT}"
  } >"$evidence_dir/launch-diagnostics.properties"
}

collect_evidence() {
  [ "$evidence_collected" = 0 ] || return 0
  evidence_collected=1
  local runtime_log archive_script
  local_prepare_directory "$evidence_dir"
  runtime_log="$(latest_runtime_log || true)"
  [ -z "$runtime_log" ] || cp -- "$runtime_log" "$evidence_dir/turboism.log" 2>/dev/null || true
  collect_launch_diagnostics
  [ ! -f "$home_dir/state/plugin-load-report.json" ] ||
    cp -- "$home_dir/state/plugin-load-report.json" "$evidence_dir/" || true
  [ ! -f "$home_dir/state/preview-runtime-report.json" ] ||
    cp -- "$home_dir/state/preview-runtime-report.json" "$evidence_dir/" || true
  if [ -n "$result_file" ] && [ -f "$home_dir/$result_file" ]; then
    local_prepare_directory "$evidence_dir/result"
    cp -- "$home_dir/$result_file" "$evidence_dir/result/$(basename "$result_file")" || true
  fi
  archive_script="$task_dir/archive-cubism-host-evidence.sh"
  [ ! -x "$archive_script" ] || "$archive_script" "$home_dir" "$evidence_dir" 2>/dev/null || true
  {
    printf 'fixture_after_sha256=%s\n' "$(sha256sum "$fixture_path" 2>/dev/null | cut -d' ' -f1 || true)"
    if [ -n "$fixture_host" ]; then
      printf 'source_fixture_after_sha256=%s\n' "$(sha256sum "$fixture_host" 2>/dev/null | cut -d' ' -f1 || true)"
    elif [ -n "$fixture_local" ]; then
      printf 'source_fixture_after_sha256=%s\n' "$(sha256sum "$fixture_local" 2>/dev/null | cut -d' ' -f1 || true)"
    fi
    printf 'golden_jar_after_sha256=%s\n' "$(sha256sum "$golden_cubism/app/lib/Live2D_Cubism.jar" 2>/dev/null | cut -d' ' -f1 || true)"
    printf 'golden_bat_after_sha256=%s\n' "$(sha256sum "$golden_cubism/CubismEditor5.bat" 2>/dev/null | cut -d' ' -f1 || true)"
    printf 'cloned_jar_after_sha256=%s\n' "$(sha256sum "$cloned_cubism/app/lib/Live2D_Cubism.jar" 2>/dev/null | cut -d' ' -f1 || true)"
    printf 'cloned_bat_after_sha256=%s\n' "$(sha256sum "$cloned_cubism/CubismEditor5.bat" 2>/dev/null | cut -d' ' -f1 || true)"
    printf 'golden_unchanged=%s\n' "$golden_unchanged"
    printf 'wrapper_exit=%s\n' "$(cat "$evidence_dir/wrapper.exit" 2>/dev/null || true)"
  } >"$evidence_dir/final-hashes.properties"
  local_prepare_directory "$local_evidence_dir"
  local_copy_from --recursive "$evidence_dir/." "$local_evidence_dir/"
}

cleanup_prefix() {
  [ "$supervisor_cleanup" = 0 ] || return 0
  [ "$keep_prefix" = 0 ] || return 0
  local_remove_tree "$prefix_dir"
}

run_remote_hook() {
  local hook="$1"
  [ -n "$hook" ] || return 0
  if [ "$hook" = "$remote_pre_cleanup" ] && [ "$pre_cleanup_hook_done" = 1 ]; then
    return 0
  fi
  local task_hook
  task_hook="$task_dir/$(basename "$hook")"
  (local_copy_to "$hook" "$task_hook") || return $?
  chmod 700 -- "$task_hook" || return $?
  local hook_arg expanded_hook_arg hook_log hook_home_win hook_fixture_win
  hook_home_win="$(z_path "$home_dir")"
  hook_fixture_win="$(z_path "$fixture_path")"
  local hook_context=(
    "$task_dir" "$home_dir" "$evidence_dir" "$prefix_dir" "$fixture_path" "$task_id"
    "$version" "$result_timeout" "$proton_wrapper" "$proton_runner" "$display"
  )
  local expanded_hook_args=()
  for hook_arg in "${remote_pre_launch_args[@]}"; do
    expanded_hook_arg="${hook_arg//\{TASK_ID\}/$task_id}"
    expanded_hook_arg="${expanded_hook_arg//\{HOME\}/$hook_home_win}"
    expanded_hook_arg="${expanded_hook_arg//\{FIXTURE\}/$hook_fixture_win}"
    expanded_hook_arg="${expanded_hook_arg//\{FIXTURE_NAME\}/$fixture_name}"
    expanded_hook_args+=("$expanded_hook_arg")
  done
  hook_log="$(safe_label "$(basename "$hook")")"
  if [ "$hook" = "$remote_pre_launch" ] && [ "$remote_pre_launch_background" = 1 ]; then
    if [ "$remote_pre_launch_args_only" = 1 ]; then
      DISPLAY="$display" TURBOISM_HOST_VALIDATION_TASK_DIR="$task_dir" "$task_hook" "${expanded_hook_args[@]}" \
        >"$evidence_dir/$hook_log.out" 2>"$evidence_dir/$hook_log.err" &
    else
      DISPLAY="$display" TURBOISM_HOST_VALIDATION_TASK_DIR="$task_dir" "$task_hook" "${hook_context[@]}" "${expanded_hook_args[@]}" \
        >"$evidence_dir/$hook_log.out" 2>"$evidence_dir/$hook_log.err" &
    fi
    background_hook_started=1
    printf '%s\n' "$!" >"$evidence_dir/background-hook.pid"
    record_owned_process_identity "$!" background-hook
  elif [ "$remote_pre_launch_args_only" = 1 ] && [ "$hook" = "$remote_pre_launch" ]; then
    DISPLAY="$display" TURBOISM_HOST_VALIDATION_TASK_DIR="$task_dir" "$task_hook" "${expanded_hook_args[@]}"
  else
    DISPLAY="$display" TURBOISM_HOST_VALIDATION_TASK_DIR="$task_dir" "$task_hook" "${hook_context[@]}" "${expanded_hook_args[@]}"
  fi
  if [ "$hook" = "$remote_pre_cleanup" ]; then
    pre_cleanup_hook_done=1
  fi
}

write_lifecycle_result() {
  local rc="$1" cleanup_rc="$2" result_status='FAIL' cleanup_value="$cleanup_status"
  local lifecycle_tmp="$evidence_dir/.lifecycle-result.json.$$"
  if [ "$success" = 1 ] && [ "$rc" -eq 0 ] && [ "$cleanup_rc" -eq 0 ] &&
    [ "$identity_status" = PASS ] && [ "$fixture_unchanged" = 1 ] &&
    [ "$normal_exit" = 1 ] && [ "$cleanup_status" = safe ] &&
    [ "$golden_unchanged" = 1 ]; then
    result_status='PASS'
  fi
  [ -n "$cleanup_value" ] || cleanup_value=unknown
  if [ "$result_status" != PASS ] && {
    [ "$cleanup_value" = unknown ] || [ "$identity_status" = UNKNOWN ] || [ "$normal_exit" = 0 ]
  }; then
    result_status='UNKNOWN'
  fi
  TURBOISM_LOCAL_EVIDENCE_DIR="$local_evidence_dir" \
    python3 - "$lifecycle_tmp" "$task_id" "$result_status" "$rc" "$cleanup_value" \
    "$identity_status" "$fixture_unchanged" "$normal_exit" "$identity_expected_sha256" \
    "$identity_actual_sha256" "$fixture_before_sha256" "$fixture_after_sha256" \
    "$source_before_sha256" "$source_after_sha256" "$golden_unchanged" "$wrapper_exit" \
    "$task_dir" "$evidence_dir" "$keep_prefix" "$queue_admission_json" "$success" \
    "${golden_bat_before:-}" "${cloned_bat_before:-}" <<'PY'
import json
import os
import sys
from pathlib import Path

(
    output, run_id, status, exit_code, cleanup, identity_status, fixture_unchanged,
    normal_exit, expected_jar, actual_jar, fixture_before, fixture_after,
    source_before, source_after, golden_unchanged, wrapper_exit, task_dir, evidence_dir, keep_prefix, admission_json,
    validation_complete, golden_bat_before, cloned_bat_before,
) = sys.argv[1:]
admission = json.loads(admission_json)
if admission.get("schemaVersion") != 1 or admission.get("runId") != run_id:
    raise SystemExit("lifecycle admission identity mismatch")
payload = {
    "schemaVersion": 1,
    "jobId": admission["jobId"],
    "attemptId": admission["attemptId"],
    "runId": run_id,
    "preparedDigest": admission["preparedDigest"],
    "cleanup": cleanup,
    "validationStatus": status,
    "identityVerified": identity_status == "PASS",
    "fixtureUnchanged": fixture_unchanged == "1",
    "normalExit": normal_exit == "1",
    "details": {
        "exitCode": int(exit_code),
        "identityStatus": identity_status,
        "identityExpectedJarSha256": expected_jar,
        "identityActualJarSha256": actual_jar or None,
        "fixtureBeforeSha256": fixture_before or None,
        "fixtureAfterSha256": fixture_after or None,
        "sourceFixtureBeforeSha256": source_before or None,
        "sourceFixtureAfterSha256": source_after or None,
        "goldenUnchanged": golden_unchanged == "1",
        "wrapperExit": int(wrapper_exit) if wrapper_exit.isdigit() else None,
        "taskDir": task_dir,
        "evidenceDir": evidence_dir,
        "prefixRetained": (Path(task_dir) / "prefix").exists(),
        "cleanupOwner": admission.get("cleanupOwner"),
        "validationComplete": validation_complete == "1",
        "goldenBatBeforeSha256": golden_bat_before or None,
        "clonedBatBeforeSha256": cloned_bat_before or None,
        "taskOwnedCleanup": cleanup == "safe",
    },
}
target = Path(output)
with target.open('w', encoding='utf-8') as stream:
    stream.write(json.dumps(payload, ensure_ascii=False, indent=2) + '\n')
    stream.flush()
    os.fsync(stream.fileno())
os.replace(target, Path(evidence_dir) / "lifecycle-result.json")
local_evidence = Path(os.environ["TURBOISM_LOCAL_EVIDENCE_DIR"])
local_evidence.mkdir(parents=True, exist_ok=True)
copy_tmp = local_evidence / f'.lifecycle-result.json.{os.getpid()}'
with copy_tmp.open('xb') as stream:
    stream.write((Path(evidence_dir) / 'lifecycle-result.json').read_bytes())
    stream.flush()
    os.fsync(stream.fileno())
os.replace(copy_tmp, local_evidence / 'lifecycle-result.json')
for directory in (Path(evidence_dir), local_evidence):
    descriptor = os.open(directory, os.O_RDONLY | os.O_DIRECTORY)
    try:
        os.fsync(descriptor)
    finally:
        os.close(descriptor)
PY
}

on_exit() {
  local rc=$? cleanup_rc=0
  set +e
  if [ "$launched" = 1 ] && [ "$success" = 0 ]; then
    (run_remote_hook "$remote_pre_cleanup") || cleanup_rc=1
  fi
  if [ "$launched" = 1 ] && [ "$success" = 0 ] && [ "$wrapper_cleanup_done" = 0 ]; then
    remote_stop_process_tree || cleanup_rc=1
  fi
  if [ "$background_hook_started" = 1 ] && [ "$process_cleanup_done" = 0 ]; then
    remote_stop_process_tree || cleanup_rc=1
  fi
  (collect_evidence) || cleanup_rc=1
  if [ "$success" = 1 ] && [ "$cleanup_rc" -eq 0 ]; then
    (cleanup_prefix) || cleanup_rc=1
  fi
  if [ "$cleanup_rc" -ne 0 ]; then
    cleanup_status='unknown'
    printf 'host validation: TASK CLEANUP FAILED task=%s host=%s evidence=%s\n' \
      "$task_id" "$task_dir" "$local_evidence_dir" >&2
    [ "$rc" -ne 0 ] || rc=1
  elif [ "$process_cleanup_status" = safe ] ||
    { [ "$launched" = 0 ] && [ "$background_hook_started" = 0 ] &&
      [ "$process_cleanup_done" = 0 ]; }; then
    cleanup_status='safe'
  fi
  if [ "$rc" -ne 0 ]; then
    printf 'host validation: FAILED task=%s host=%s evidence=%s\n' \
      "$task_id" "$task_dir" "$local_evidence_dir" >&2
  fi
  write_lifecycle_result "$rc" "$cleanup_rc"
  rm -rf -- "$local_tmp"
  exit "$rc"
}
trap on_exit EXIT

log "preflight exact host identity (transport=local)"
identity_before="$evidence_dir/identity-before.properties"
fixture_source="$fixture_host"
[ -n "$fixture_source" ] || fixture_source="$fixture_local"
source_before_sha256="$(sha256_file "$fixture_source")"
if [ -n "$fixture_sha256" ] && [ "$source_before_sha256" != "$fixture_sha256" ]; then
  fail "fixture hash mismatch: expected $fixture_sha256 got $source_before_sha256"
fi
golden_bat_before=''
cloned_jar_before=''
cloned_bat_before=''
jar="$golden_cubism/app/lib/Live2D_Cubism.jar"
bat="$golden_cubism/CubismEditor5.bat"
[ -f "$jar" ] || fail "exact host identity missing JAR: $jar"
[ -f "$bat" ] || fail "exact host identity missing official BAT: $bat"
identity_actual_sha256="$(sha256_file "$jar")"
[ "$identity_actual_sha256" = "$reviewed_jar_sha256" ] ||
  fail "exact host identity JAR hash mismatch: expected $reviewed_jar_sha256 got $identity_actual_sha256"
if pgrep -af 'CubismEditor5|CECubismEditorApp|wineserver' 2>/dev/null |
  grep -F -- "$golden_prefix" >/dev/null; then
  fail "golden Proton prefix is already in use: $golden_prefix"
fi
golden_bat_before="$(sha256_file "$bat")"
{
  printf 'schemaVersion=1\n'
  printf 'taskId=%s\n' "$task_id"
  printf 'runId=%s\n' "$run_id"
  printf 'goldenPrefix=%s\n' "$golden_prefix"
  printf 'hostJarSize=%s\n' "$(stat -c %s "$jar")"
  printf 'hostJarSha256=%s\n' "$identity_actual_sha256"
  printf 'officialBatSha256=%s\n' "$golden_bat_before"
  printf 'sourceFixtureSha256=%s\n' "$source_before_sha256"
  printf 'identity=PASS\n'
} >"$identity_before"
identity_status='PASS'

log "creating task directory and CoW prefix clone"
cp -a --reflink=always -- "$golden_prefix" "$prefix_dir"
rm -f -- "$prefix_dir/pfx.lock"
[ -d "$prefix_dir/pfx/drive_c/windows" ] || fail "cloned Proton prefix is incomplete"
cloned_cubism="$prefix_dir/$cubism_rel"
cloned_jar_before="$(sha256_file "$cloned_cubism/app/lib/Live2D_Cubism.jar")"
cloned_bat_before="$(sha256_file "$cloned_cubism/CubismEditor5.bat")"
[ "$cloned_jar_before" = "$reviewed_jar_sha256" ] || fail "cloned Cubism JAR hash mismatch"
{
  printf 'clonedJarSha256=%s\n' "$cloned_jar_before"
  printf 'clonedBatSha256=%s\n' "$cloned_bat_before"
} >"$evidence_dir/cloned-identity.properties"
local_copy_to "$repo_root/scripts/preview/archive-cubism-host-evidence.sh" "$task_dir/archive-cubism-host-evidence.sh"
chmod 700 -- "$task_dir/archive-cubism-host-evidence.sh"
local_copy_to "$agent" "$task_dir/turboism-agent.jar"
if [ -n "$home_config" ]; then
  local_copy_to "$home_config" "$home_dir/config.json"
  staged_config_sha="$(sha256_file "$home_dir/config.json")"
  [ -s "$home_dir/config.json" ] || fail "staged home config is empty"
  [ "$staged_config_sha" = "$(sha256_file "$home_config")" ] || fail "staged home config hash mismatch"
  # Prepared inputs are immutable (0400); this isolated runtime copy is editable.
  # Preserve the input snapshot while allowing Windows atomic config replacement.
  chmod u+w -- "$home_dir/config.json"
fi
for spec in "${resolved_plugins[@]}"; do
  local_path="${spec%%:*}"
  remote_name="${spec#*:}"
  local_copy_to "$local_path" "$home_dir/plugins/$remote_name"
done
for spec in "${resolved_home_files[@]}"; do
  local_path="${spec%%:*}"
  relative_path="${spec#*:}"
  local_prepare_directory "$home_dir/$(dirname "$relative_path")"
  local_copy_to "$local_path" "$home_dir/$relative_path"
done
for spec in "${resolved_home_dirs[@]}"; do
  local_path="${spec%%:*}"
  relative_path="${spec#*:}"
  local_prepare_directory "$home_dir/$relative_path"
  local_copy_dir_contents_to "$local_path" "$home_dir/$relative_path"
done

for spec in "${resolved_aux_agents[@]}"; do
  local_path="${spec%%:*}"
  remote_name="${spec#*:}"
  local_copy_to "$local_path" "$task_dir/agents/$remote_name"
done
if [ -n "$client_script" ]; then
  local_copy_to "$client_script" "$task_dir/$client_script_remote_name"
  if [ "$client_script_remote_name" = "mcp-host-validation-client.py" ]; then
    reviewed_table_source="$(python3 "$reviewed_artifacts_tool" source)" ||
      fail "reviewed release table cannot be resolved for the MCP client"
    local_copy_to "$reviewed_table_source" "$task_dir/reviewed-releases.json"
  fi
  client_sha256="$(sha256_file "$client_script")"
  [ "$client_sha256" = "$(sha256_file "$task_dir/$client_script_remote_name")" ] ||
    fail "staged client script hash mismatch"
  chmod 700 -- "$task_dir/$client_script_remote_name"
fi
verify_staged_artifacts before
if [ "${#resolved_aux_agents[@]}" -gt 0 ]; then
  cat "$local_tmp/aux-agent-hashes-before.properties" >>"$identity_before"
  local_copy_to "$local_tmp/aux-agent-hashes-before.properties" \
    "$evidence_dir/aux-agent-hashes-before.properties"
  # identity_before already names the task-local evidence file.
fi
local_copy_host_file "$fixture_source" "$fixture_path"
fixture_before_sha256="$(sha256_file "$fixture_path")"
[ "$fixture_before_sha256" = "$source_before_sha256" ] || fail "copied fixture hash differs from source"
printf 'fixtureBeforeSha256=%s\n' "$fixture_before_sha256" >"$local_tmp/fixture-before.properties"
local_copy_to "$local_tmp/fixture-before.properties" "$evidence_dir/fixture-before.properties"

win_home="$(z_path "$home_dir")"
win_agent="$(z_path "$task_dir/turboism-agent.jar")"
win_fixture="$(z_path "$fixture_path")"
win_console="$(z_path "$evidence_dir/cubism-console.txt")"
win_launch="$(z_path "$task_dir/launch.bat")"
cmd_unix="$prefix_dir/pfx/drive_c/windows/system32/cmd.exe"

if [ -n "$cubism_java" ]; then
  remote_args_bash "$cloned_cubism/CubismEditor5.bat" \
    "$cloned_cubism/CubismEditor5-java-override.bat" "$cubism_java" <<'LOCAL'
set -euo pipefail
remote_args
official="${REMOTE_ARGS[0]}"; override="${REMOTE_ARGS[1]}"; java_exe="${REMOTE_ARGS[2]}"
python3 - "$official" "$override" "$java_exe" <<'PY'
from pathlib import Path
import re
import sys

official = Path(sys.argv[1])
override = Path(sys.argv[2])
java_exe = sys.argv[3]
data = official.read_bytes()
pattern = rb'(?m)^set JAVA_EXE=.*(?:\r?\n)'
replacement = ('set JAVA_EXE=' + java_exe + '\r\n').encode('ascii')
updated, count = re.subn(pattern, lambda _match: replacement, data, count=1)
if count != 1:
    raise SystemExit('official launcher did not contain exactly one JAVA_EXE assignment')
override.write_bytes(updated)
PY
LOCAL
  remote_args_bash "$cloned_cubism/CubismEditor5-java-override.bat" "$cubism_java" \
    "$evidence_dir/cubism-java.properties" <<'LOCAL'
set -euo pipefail
remote_args
launcher="${REMOTE_ARGS[0]}"; java_exe="${REMOTE_ARGS[1]}"; evidence="${REMOTE_ARGS[2]}"
grep -Fq -- "set JAVA_EXE=$java_exe" "$launcher"
{
  printf 'configuredWindowsPath=%s\n' "$java_exe"
  printf 'overrideLauncherSha256=%s\n' "$(sha256_file "$launcher")"
} > "$evidence"
LOCAL
fi

all_jvm_options=(
  '-Djava.locale.providers=CLDR,SPI'
  "-Dturboism.home=$win_home"
  "-Dturboism.validation.runId=$task_id"
  "-Dturboism.validation.hostVersion=$version"
  "-Dturboism.validation.fixtureName=$fixture_name"
)
# Aux agents named via --aux-agent-before-main premain before the production agent, so a
# co-patching instrument (e.g. the T039 shadow weave) sees the class bytes first.
for spec in "${resolved_aux_agents[@]}"; do
  remote_name="${spec#*:}"
  before=0
  for before_name in "${aux_agents_before_main[@]}"; do
    [ "$remote_name" = "$before_name" ] && before=1 && break
  done
  [ "$before" = 1 ] || continue
  win_aux_agent="$(z_path "$task_dir/agents/$remote_name")"
  all_jvm_options+=("-javaagent:$win_aux_agent")
done
all_jvm_options+=("-javaagent:$win_agent=home=$win_home;timeoutSeconds=$agent_timeout;hostClass=$agent_host_class")
for spec in "${resolved_aux_agents[@]}"; do
  remote_name="${spec#*:}"
  before=0
  for before_name in "${aux_agents_before_main[@]}"; do
    [ "$remote_name" = "$before_name" ] && before=1 && break
  done
  [ "$before" = 0 ] || continue
  win_aux_agent="$(z_path "$task_dir/agents/$remote_name")"
  all_jvm_options+=("-javaagent:$win_aux_agent")
done
for option in "${jvm_options[@]}"; do
  option="${option//\{TASK_ID\}/$task_id}"
  option="${option//\{HOME\}/$win_home}"
  option="${option//\{FIXTURE\}/$win_fixture}"
  option="${option//\{FIXTURE_NAME\}/$fixture_name}"
  all_jvm_options+=("$option")
done
# Managed optimization properties were normalized before dry-run; never
# independently resolve or append a second Mesa/deferred value here.
java_tool_options=''
for option in "${all_jvm_options[@]}"; do
  quoted_option="$(windows_java_tool_option "$option")"
  java_tool_options+="${java_tool_options:+ }$quoted_option"
done
[[ ! "$java_tool_options" =~ [[:cntrl:]] ]] ||
  fail "combined JAVA_TOOL_OPTIONS contains an unsupported control character"

cat >"$local_tmp/launch.bat" <<'BAT'
@echo off
setlocal
BAT
for assignment in "${windows_environment[@]}"; do
  assignment="${assignment//\{TASK_ID\}/$task_id}"
  assignment="${assignment//\{HOME\}/$win_home}"
  assignment="${assignment//\{FIXTURE\}/$win_fixture}"
  assignment="${assignment//\{FIXTURE_NAME\}/$fixture_name}"
  printf 'set "%s"\r\n' "$assignment" >>"$local_tmp/launch.bat"
done
printf 'set "JAVA_TOOL_OPTIONS=%s"\r\n' "$java_tool_options" >>"$local_tmp/launch.bat"
if [ -n "$cubism_java" ]; then
  win_task_launcher="$cubism_win\\CubismEditor5-java-override.bat"
  cat >>"$local_tmp/launch.bat" <<BAT
call "$win_task_launcher" "$win_fixture" > "$win_console" 2>&1
BAT
else
  cat >>"$local_tmp/launch.bat" <<BAT
call "$cubism_win\\CubismEditor5.bat" "$win_fixture" > "$win_console" 2>&1
BAT
fi
if [ "$exit_diagnostic" = 1 ]; then
  # Witness only: record the official BAT return code before anything else can
  # overwrite ERRORLEVEL, write it once into task evidence, then return it
  # unchanged. Missing evidence means "not observed"; it never decides the run.
  win_exit_witness="$(z_path "$evidence_dir/editor-exit.properties")"
  cat >>"$local_tmp/launch.bat" <<BAT
set "TURBOISM_MI3D_EDITOR_EXIT_CODE=%ERRORLEVEL%"
if not exist "$win_exit_witness" (
  (echo schemaVersion=1&echo taskId=$task_id&echo editorExitCode=%TURBOISM_MI3D_EDITOR_EXIT_CODE%&echo complete=true)>"$win_exit_witness"
)
exit /b %TURBOISM_MI3D_EDITOR_EXIT_CODE%
BAT
else
  cat >>"$local_tmp/launch.bat" <<'BAT'
exit /b %ERRORLEVEL%
BAT
fi
run_remote_hook "$remote_pre_launch"
local_copy_to "$local_tmp/launch.bat" "$task_dir/launch.bat"
# Whitelist-checked Mesa/Proton debug variables for this job only; every name
# and value was charset-validated, so a literal export line cannot smuggle
# shell syntax into the generated script. The enumerable managed names are
# unset first so an ambient mesa_glthread/GALLIUM_HUD in the worker environment
# cannot leak into a job that did not declare it (OFF legs stay genuinely off).
linux_environment_exports=''
for assignment in "${linux_environment[@]}"; do
  linux_environment_exports+="export ${assignment}"$'\n'
done
linux_environment_unsets=''
for managed_name in mesa_glthread GALLIUM_HUD GALLIUM_HUD_PERIOD; do
  managed_declared=0
  for existing_name in "${linux_environment_names[@]}"; do
    [ "$existing_name" = "$managed_name" ] && managed_declared=1 && break
  done
  [ "$managed_declared" = 1 ] || linux_environment_unsets+="unset ${managed_name}"$'\n'
done
if [ "$focus_editor_window" = 1 ]; then
  local_copy_to "$repo_root/scripts/preview/focus-cubism-validation-window.py" "$task_dir/focus-cubism-validation-window.py"
fi
cat >"$local_tmp/launch.sh" <<SH
#!/bin/sh
set -u
export DISPLAY="$display"
export TURBOISM_HOST_VALIDATION_TASK_DIR="$task_dir"
${linux_environment_unsets}${linux_environment_exports}# Select the GLX vendor before Proton/Wine initializes its Unix graphics stack.
# The fixed enum is validated and snapshotted; inherit makes no environment change.
if [ "$graphics_device" = nvidia ]; then
  export __NV_PRIME_RENDER_OFFLOAD=1
  export __GLX_VENDOR_LIBRARY_NAME=nvidia
fi
cd "$task_dir" || exit 1
focus_pid=''
cleanup_focus() {
  if [ -n "\$focus_pid" ]; then
    kill "\$focus_pid" 2>/dev/null || true
    wait "\$focus_pid" 2>/dev/null || true
  fi
}
trap cleanup_focus EXIT
# Focus tracking is opt-in for Robot workflows, never for ordinary HTTP validation.
# The task-owned helper reports stable compositor bounds before Robot input, and
# captures only this run's editor when the brush probe requests a trail image.
if [ "$focus_editor_window" = 1 ]; then
  "$editor_window_python" -I "$task_dir/focus-cubism-validation-window.py" \
    --task-dir "$task_dir" --run-id "$task_id" --niri "$editor_window_niri" \
    > "$evidence_dir/editor-window-helper.log" 2>&1 &
focus_pid=\$!
fi
"$proton_wrapper" -p "$prefix_dir" --runner "$proton_runner" "$cmd_unix" /c "$win_launch" > "$evidence_dir/launcher.out" 2>&1
rc=\$?
printf '%s\\n' "\$rc" > "$evidence_dir/wrapper.exit"
exit "\$rc"
SH
local_copy_to "$local_tmp/launch.sh" "$task_dir/launch.sh"
chmod 700 -- "$task_dir/launch.sh"

{
  printf 'schemaVersion=1\n'
  printf 'mesaGlThread=%s\n' "$mesa_gl_thread"
  printf 'inputPathElision=%s\n' "$input_path_elision"
  printf 'linuxEnvironmentCount=%s\n' "${#linux_environment[@]}"
  for index in "${!linux_environment[@]}"; do
    printf 'linuxEnvironment.%s=%s\n' "$index" "${linux_environment[$index]}"
  done
  printf 'graphicsDevice=%s\n' "$graphics_device"
} >"$evidence_dir/launch-environment.properties"

# External-host admission is checked by the queue while holding its account lock.
log "launching exact Cubism $version through official BAT"
(
  cd "$task_dir" || exit 1
  nohup ./launch.sh </dev/null >/dev/null 2>&1 &
  printf '%s\n' "$!" >"$evidence_dir/wrapper.pid"
  record_owned_process_identity "$(cat "$evidence_dir/wrapper.pid")" wrapper
)
launched=1
run_remote_hook "$remote_post_launch"

log_file=''
if [ "${#ready_markers[@]}" -gt 0 ]; then
  log "waiting for readiness markers"
  deadline=$((SECONDS + ready_timeout))
  while [ "$SECONDS" -lt "$deadline" ]; do
    log_file="$(latest_runtime_log)"
    if [ -n "$log_file" ]; then
      ready=1
      for marker in "${ready_markers[@]}"; do
        runtime_log_contains "$log_file" "$marker" || {
          ready=0
          break
        }
      done
      [ "$ready" = 0 ] || break
    fi
    remote_process_alive || fail "host exited before readiness"
    sleep "$poll_seconds"
  done
  [ "${ready:-0}" = 1 ] || fail "readiness timeout after ${ready_timeout}s"
fi
capture_java_gl_evidence ready

# When the combined mesaGlThread option is effective on, the deferred GL
# error-check contributor must actually have been admitted — without it the
# run silently becomes glthread-alone, the measured regressive combination.
# The runtime log marker is authoritative: missing/absent markers are written
# to evidence and rejected before any trigger/client/result processing. The
# existing EXIT trap and contained supervisor retain evidence and clean up.
# Tasks without --ready-marker reach this gate milliseconds after launch, so
# the marker is awaited inside the readiness budget instead of being read
# once; once every declared ready marker is visible the bootstrap line the
# gate needs can never appear later and the wait ends early. A wrapper that
# dies first still fails fast with the launch diagnostics the EXIT trap keeps.
if [ "$mesa_gl_thread" = 1 ]; then
  deferred_check_state=unknown
  deadline=$((SECONDS + ready_timeout))
  while [ "$SECONDS" -lt "$deadline" ]; do
    log_file="$(latest_runtime_log || true)"
    if [ -n "$log_file" ]; then
      if runtime_log_contains "$log_file" 'TURBOISM_DEFERRED_GL_ERROR_CHECK deferred=ACTIVE'; then
        deferred_check_state=active
        break
      elif runtime_log_contains "$log_file" 'TURBOISM_DEFERRED_GL_ERROR_CHECK deferred=INACTIVE'; then
        deferred_check_state=inactive
        break
      fi
      if [ "${#ready_markers[@]}" -gt 0 ]; then
        ready_seen=1
        for marker in "${ready_markers[@]}"; do
          runtime_log_contains "$log_file" "$marker" || {
            ready_seen=0
            break
          }
        done
        [ "$ready_seen" = 0 ] || break
      fi
    fi
    remote_process_alive || {
      deferred_check_state=host-exited
      break
    }
    sleep "$poll_seconds"
  done
  printf 'schemaVersion=1\nmesaGlThreadEffective=%s\ndeferredCheck=%s\n' \
    "$mesa_gl_thread" "$deferred_check_state" \
    >"$evidence_dir/deferred-check.properties"
  if [ "$deferred_check_state" != active ]; then
    fail "mesaGlThread effective on but deferred GL error check is $deferred_check_state; refusing validation workload (risk of the T22 glthread-only regression)"
  fi
fi

if [ -n "$trigger_path" ]; then
  log "creating trigger $trigger_path"
  local_prepare_directory "$home_dir/$(dirname "$trigger_path")"
  touch -- "$home_dir/$trigger_path"
fi
if [ -n "$client_script" ]; then
  log "running task-local validation client $client_script_remote_name"
  client_command=("$task_dir/$client_script_remote_name")
  if [ -n "$client_python" ]; then
    client_command=("$client_python" -I "$task_dir/$client_script_remote_name")
  fi
  # This closed test flag must reach both host probe and pinned MCP client.
  # Do not infer read-only intent from a missing file or a run-label substring.
  client_mode_arguments=()
  native_observation=0
  native_editing=0
  for option in "${jvm_options[@]}"; do
    if [ "$option" = '-Dturboism.validation.nativeObservation=true' ]; then native_observation=1; fi
    if [ "$option" = '-Dturboism.validation.nativeEditing=true' ]; then native_editing=1; fi
  done
  if [ "$native_editing" = 1 ]; then
    [ "$version" = 5303 ] && [ "$client_script_remote_name" = mcp-host-validation-client.py ] || fail "native editing requires exact reviewed MCP client"
    [ "$native_observation" = 0 ] || fail "native editing cannot combine observation mode"
    client_mode_arguments+=(--native-edit)
  fi
  if [ "$native_observation" = 1 ]; then
    [ "$version" = 5303 ] && [ "$client_script_remote_name" = mcp-host-validation-client.py ] ||
      fail 'native observation requires the exact reviewed 5303 MCP client'
    client_mode_arguments+=(--native-observe)
  fi
  for option in "${jvm_options[@]}"; do
    if [ "$option" = "-Dturboism.validation.readOnlyInspection=true" ]; then
      [ "$client_script_remote_name" = "mcp-host-validation-client.py" ] ||
        fail "read-only inspection requires the pinned MCP validation client"
      if [ "$native_observation" = 0 ] && [ "$native_editing" = 0 ]; then client_mode_arguments+=(--read-only-inspection); fi
    fi
    if [ "$option" = "-Dturboism.validation.headEditing=true" ]; then
      [ "$client_script_remote_name" = "mcp-host-validation-client.py" ] ||
        fail "head editing requires the pinned MCP validation client"
      client_mode_arguments+=(--head-edit)
    fi
    if [ "$option" = "-Dturboism.validation.headPersistence=true" ]; then
      [ "$client_script_remote_name" = "mcp-host-validation-client.py" ] ||
        fail "head persistence requires the pinned MCP validation client"
      client_mode_arguments+=(--head-save)
    fi
    if [ "$option" = "-Dturboism.validation.headPoseQA=true" ]; then
      [ "$client_script_remote_name" = "mcp-host-validation-client.py" ] ||
        fail "head pose QA requires the pinned MCP validation client"
      client_mode_arguments+=(--head-qa)
    fi
  done
  if ! "${client_command[@]}" "$home_dir" "$task_id" "${client_mode_arguments[@]}" \
    >"$evidence_dir/client.out" 2>"$evidence_dir/client.err"; then
    fail "task-local validation client failed"
  fi
fi

log "waiting for terminal validation result"
deadline=$((SECONDS + result_timeout))
# Re-read the terminal evidence after observing process death: publication may race
# the first result read. Exit/identity/cleanup checks below still apply after PASS.
terminal_result_observed() {
  log_file="${log_file:-$(latest_runtime_log)}"
  if [ -n "$log_file" ]; then
    for marker in "${failure_markers[@]}"; do
      runtime_log_contains "$log_file" "$marker" && fail "failure marker observed: $marker"
    done
  fi
  if [ -n "$result_marker" ]; then
    [ -n "$log_file" ] && runtime_log_contains "$log_file" "$result_marker"
  else
    for fail_line in "${result_fail_lines[@]}"; do
      if result_file_contains "$result_file" "$fail_line"; then
        fail "result file reported failure: $result_file line=$fail_line"
      fi
    done
    result_file_contains "$result_file" "$result_pass_line" || return 1
    require_result_assertions
  fi
}

# A published pass line is not enough: an empty or INFO-only run must not pass the first
# screen either, or a monitor that only watches the Runner exit code is misled. A result
# file without any count passes unchanged unless the call opted into --require-assertions.
require_result_assertions() {
  local count
  if count="$(result_file_assertion_count "$result_file")"; then
    if [ "$count" -le 0 ]; then
      fail "result file publishes no verdict assertion: $result_file count=$count"
    fi
    return 0
  fi
  if [ "$require_assertions" = 0 ]; then
    return 0
  fi
  fail "result file publishes no assertion count: $result_file"
}

terminal_result_or_process_exit() {
  terminal_result_observed && return 0
  if remote_process_alive; then return 1; fi
  terminal_result_observed && return 0
  fail "host exited before terminal result"
}

result_passed=0
while [ "$SECONDS" -lt "$deadline" ]; do
  if terminal_result_or_process_exit; then
    result_passed=1
    break
  fi
  sleep "$poll_seconds"
done
[ "$result_passed" = 1 ] || fail "result timeout after ${result_timeout}s"
capture_java_gl_evidence result

log "terminal PASS observed; waiting for graceful launcher exit"
deadline=$((SECONDS + exit_timeout))
while [ "$SECONDS" -lt "$deadline" ]; do
  if remote_normal_exit_evidence_seen; then
    normal_exit=1
    if remote_process_alive; then
      remote_record_wrapper_cleanup 'native-exit-evidence-observed'
      remote_stop_process_tree
      wrapper_cleanup_done=1
    fi
    break
  fi
  remote_process_alive || break
  sleep "$poll_seconds"
done
if remote_process_alive; then
  log "launcher remained alive after terminal PASS; stopping the task-scoped process tree"
  remote_record_wrapper_cleanup 'launcher-exit-timeout'
  remote_stop_process_tree
  wrapper_cleanup_done=1
fi
wrapper_exit="$(cat "$evidence_dir/wrapper.exit" 2>/dev/null || true)"
if [ "$wrapper_cleanup_done" = 0 ]; then
  [ -n "$wrapper_exit" ] || fail "official launcher exited with code missing"
  [ "$wrapper_exit" = 0 ] || fail "official launcher exited with code $wrapper_exit"
  normal_exit=1
elif [ -n "$wrapper_exit" ] && [ "$wrapper_exit" != 0 ] && [ "$wrapper_exit" != 1 ]; then
  fail "official launcher cleanup exited with unexpected code $wrapper_exit"
fi
if [ -n "$cubism_java_console_marker" ]; then
  grep -Fq -- "$cubism_java_console_marker" "$evidence_dir/cubism-console.txt" ||
    fail "Cubism Java identity marker was not observed: $cubism_java_console_marker"
fi
verify_staged_artifacts after
if [ "${#resolved_aux_agents[@]}" -gt 0 ]; then
  local_copy_to "$local_tmp/aux-agent-hashes-after.properties" \
    "$evidence_dir/aux-agent-hashes-after.properties"
fi
source_after_sha256="$(sha256_file "$fixture_source")"
[ "$source_after_sha256" = "$source_before_sha256" ] || fail "source fixture changed"
fixture_after_sha256="$(sha256_file "$fixture_path")"
if [ "$require_fixture_unchanged" = 1 ] && [ "$fixture_after_sha256" != "$fixture_before_sha256" ]; then
  fail "copied fixture changed despite --require-fixture-unchanged"
fi
[ "$fixture_after_sha256" = "$fixture_before_sha256" ] || fail "copied fixture changed"
fixture_unchanged=1
golden_jar_after="$(sha256_file "$golden_cubism/app/lib/Live2D_Cubism.jar")"
cloned_jar_after="$(sha256_file "$cloned_cubism/app/lib/Live2D_Cubism.jar")"
golden_bat_after="$(sha256_file "$golden_cubism/CubismEditor5.bat")"
cloned_bat_after="$(sha256_file "$cloned_cubism/CubismEditor5.bat")"
[ "$golden_jar_after" = "$reviewed_jar_sha256" ] || fail "golden Cubism JAR changed"
[ "$cloned_jar_after" = "$reviewed_jar_sha256" ] || fail "cloned Cubism JAR changed"
[ "$golden_bat_after" = "$golden_bat_before" ] || fail "golden Cubism launcher changed"
[ "$cloned_bat_after" = "$cloned_bat_before" ] || fail "cloned Cubism launcher changed"
golden_unchanged=1
run_remote_hook "$remote_pre_cleanup"
remote_stop_process_tree || fail "task-owned process cleanup could not be proven safe"
collect_evidence
success=1

if [ "$supervisor_cleanup" = 1 ]; then
  log "validation phase complete task=$task_id; final cleanup verdict pending supervisor"
else
  log "PASS task=$task_id"
fi
log "local task=$task_dir"
log "local evidence=$local_evidence_dir"
