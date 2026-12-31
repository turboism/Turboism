#!/usr/bin/env bash
# Argument validation, normalization, dry-run, and task setup for run-cubism-host-validation.sh (sourced).

# Shared runner state variables inherited from the sourcing scope.
declare agent_timeout cubism_rel display dry_run exit_timeout fixture_name_explicit
declare focus_editor_window golden_prefix host_root keep_prefix name poll_seconds proton_runner
declare ready_timeout remote_pre_launch_args_only remote_pre_launch_background require_assertions
declare require_fixture_unchanged result_pass_line result_timeout reviewed_jar_sha256 run_label
declare runner_script_dir transport version
declare -a aux_agents aux_agents_before_main failure_markers home_dirs home_files plugins
declare -a ready_markers remote_pre_launch_args result_fail_lines windows_environment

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

repo_root="$(cd "$runner_script_dir/../.." && pwd)"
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

# Shared runner state variables consumed by the sourcing scope.
: "${background_hook_started-}" "${cleanup_status-}" "${evidence_collected-}" "${exit_diagnostic-}"
: "${fixture_after_sha256-}" "${fixture_before_sha256-}" "${fixture_unchanged-}"
: "${golden_unchanged-}" "${identity_actual_sha256-}" "${identity_expected_sha256-}"
: "${identity_status-}" "${launched-}" "${local_tmp-}" "${normal_exit-}" "${pre_cleanup_hook_done-}"
: "${process_cleanup_done-}" "${process_cleanup_status-}" "${source_after_sha256-}"
: "${source_before_sha256-}" "${success-}" "${supervisor_cleanup-}" "${wrapper_cleanup_done-}"
: "${wrapper_exit-}"
