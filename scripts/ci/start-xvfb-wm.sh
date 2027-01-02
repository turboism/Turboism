#!/usr/bin/env bash
# Each Gradle step needs its own X11 display and an active window manager.
set -euo pipefail

readonly display_ready_flag=--with-display
readonly screen_options='-screen 0 1920x1080x24'
readonly startup_timeout_seconds=15
readonly ready_message=ready

if [[ "$1" != "$display_ready_flag" ]]; then
  exec env -u WAYLAND_DISPLAY XDG_SESSION_TYPE=x11 \
    xvfb-run -a -s "$screen_options" bash "$0" "$display_ready_flag" "$1"
fi

readonly step_script="$2"
session_dir="$(mktemp -d)"
readonly session_dir
readonly ready_pipe="$session_dir/ready"
readonly startup_script="$session_dir/notify"
wm_pid=""

# Keep cleanup separate from the Gradle step's timing trap.
cleanup_window_manager() {
  if [[ -n "$wm_pid" ]]; then
    kill "$wm_pid" 2>/dev/null || true
    wait "$wm_pid" 2>/dev/null || true
  fi
  rm -f -- "$startup_script" "$ready_pipe"
  rmdir -- "$session_dir"
}
trap cleanup_window_manager EXIT

mkfifo "$ready_pipe"
exec 4<>"$ready_pipe"
printf '#!/bin/sh\necho %s > "%s"\n' "$ready_message" "$ready_pipe" >"$startup_script"
chmod +x "$startup_script"
openbox --sm-disable --startup "$startup_script" &
wm_pid=$!
if ! IFS= read -r -t "$startup_timeout_seconds" message <&4 || [[ "$message" != "$ready_message" ]]; then
  echo "::error::Openbox did not start on $DISPLAY." >&2
  exit 1
fi
exec 4>&-
bash -euo pipefail "$step_script"
