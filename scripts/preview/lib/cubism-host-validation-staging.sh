#!/usr/bin/env bash
# Host identity preflight, CoW prefix cloning, and artifact/launch staging for run-cubism-host-validation.sh (sourced).

# Shared runner state variables inherited from the sourcing scope.
declare agent client_script_remote_name cubism_rel cubism_win evidence_dir exit_diagnostic
declare fixture_host fixture_local fixture_path focus_editor_window golden_cubism golden_prefix
declare home_dir local_tmp prefix_dir remote_pre_launch repo_root reviewed_artifacts_tool
declare reviewed_jar_sha256 run_id task_dir task_id
declare -a aux_agents_before_main jvm_options linux_environment linux_environment_names
declare -a resolved_aux_agents resolved_home_dirs resolved_home_files resolved_plugins
declare -a windows_environment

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
    client_pkg_dir="$(dirname "$client_script")/mcp_host_validation"
    if [ -d "$client_pkg_dir" ]; then
      local_prepare_directory "$task_dir/mcp_host_validation"
      local_copy_dir_contents_to "$client_pkg_dir" "$task_dir/mcp_host_validation"
    fi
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

# Shared runner state variables consumed by the sourcing scope.
: "${cmd_unix-}" "${identity_status-}" "${win_launch-}"
