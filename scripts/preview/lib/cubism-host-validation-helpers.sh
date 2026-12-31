#!/usr/bin/env bash
# Helper functions for run-cubism-host-validation.sh (sourced).

# Shared runner state variables inherited from the sourcing scope.
declare runner_script_dir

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
source "$runner_script_dir/host-validation-transport.sh"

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
