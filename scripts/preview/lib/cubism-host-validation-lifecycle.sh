#!/usr/bin/env bash
# Process tracking, containment, evidence collection, and lifecycle reporting for run-cubism-host-validation.sh (sourced).

# Shared runner state variables inherited from the sourcing scope.
declare agent cloned_cubism deferred_check_state evidence_dir fixture_after_sha256
declare fixture_before_sha256 fixture_path fixture_unchanged golden_cubism golden_unchanged home_dir
declare identity_actual_sha256 identity_expected_sha256 identity_status keep_prefix launched
declare local_evidence_dir local_tmp mesa_gl_thread normal_exit prefix_dir queue_admission_json
declare remote_pre_cleanup remote_pre_launch remote_pre_launch_args_only
declare remote_pre_launch_background source_after_sha256 source_before_sha256 success
declare supervisor_cleanup task_dir version wrapper_exit
declare -a remote_pre_launch_args resolved_aux_agents resolved_home_dirs resolved_home_files
declare -a resolved_plugins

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

# Shared runner state variables consumed by the sourcing scope.
: "${process_cleanup_status-}"
