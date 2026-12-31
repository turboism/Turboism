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
runner_script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
source "$runner_script_dir/lib/cubism-host-validation-helpers.sh"
source "$runner_script_dir/lib/cubism-host-validation-args.sh"

# Shared runner state variables inherited from the sourcing scope.
declare background_hook_started client_script_remote_name cloned_bat_before cloned_cubism cmd_unix
declare display editor_window_niri editor_window_python evidence_dir exit_timeout
declare fixture_before_sha256 fixture_path fixture_source focus_editor_window golden_bat_before
declare golden_cubism graphics_device home_dir input_path_elision linux_environment_exports
declare linux_environment_unsets local_evidence_dir local_tmp mesa_gl_thread poll_seconds prefix_dir
declare process_cleanup_done process_cleanup_status proton_runner proton_wrapper ready_timeout
declare remote_post_launch remote_pre_cleanup require_assertions require_fixture_unchanged
declare result_file result_pass_line result_timeout reviewed_jar_sha256 source_before_sha256
declare supervisor_cleanup task_dir task_id version win_launch
declare -a failure_markers jvm_options linux_environment ready_markers resolved_aux_agents
declare -a result_fail_lines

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

source "$runner_script_dir/lib/cubism-host-validation-config.sh"
source "$runner_script_dir/lib/cubism-host-validation-lifecycle.sh"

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

source "$runner_script_dir/lib/cubism-host-validation-staging.sh"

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

# Shared runner state variables consumed by the sourcing scope.
: "${cleanup_status-}" "${cubism_rel-}" "${cubism_win-}" "${fixture_unchanged-}"
: "${golden_unchanged-}" "${normal_exit-}" "${uniform_seam_reviewed-}"
