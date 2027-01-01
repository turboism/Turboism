#!/usr/bin/env bash
# Starts an isolated Xvfb display with Openbox window manager and registers an EXIT
# cleanup trap. Intended to be sourced by CI workflow steps before invoking Gradle:
#   . scripts/ci/start-xvfb-wm.sh

_turboism_xvfb_dir="$(mktemp -d "${TMPDIR:-/tmp}/turboism-xvfb-wm.XXXXXX")"
_turboism_xvfb_pid=""
_turboism_wm_pid=""

_turboism_cleanup_xvfb_wm() {
  local exit_code=$?
  if [[ -n "${_turboism_wm_pid}" ]]; then
    kill "${_turboism_wm_pid}" 2>/dev/null || true
    wait "${_turboism_wm_pid}" 2>/dev/null || true
  fi
  if [[ -n "${_turboism_xvfb_pid}" ]]; then
    kill "${_turboism_xvfb_pid}" 2>/dev/null || true
    wait "${_turboism_xvfb_pid}" 2>/dev/null || true
  fi
  if [[ -n "${_turboism_xvfb_dir}" && -d "${_turboism_xvfb_dir}" ]]; then
    rm -rf "${_turboism_xvfb_dir}"
  fi
  return "${exit_code}"
}

trap '_turboism_cleanup_xvfb_wm' EXIT

_turboism_display_fifo="${_turboism_xvfb_dir}/display.fifo"
mkfifo "${_turboism_display_fifo}"
exec 3<>"${_turboism_display_fifo}"

Xvfb -displayfd 3 -screen 0 1920x1080x24 -nolisten tcp >/dev/null 2>&1 &
_turboism_xvfb_pid=$!

if ! IFS= read -r -t 15 _turboism_display_num <&3 || [[ -z "${_turboism_display_num}" ]]; then
  exec 3>&-
  echo "::error::Timed out waiting for Xvfb to allocate a display." >&2
  exit 1
fi
exec 3>&-

export DISPLAY=":${_turboism_display_num}"
unset WAYLAND_DISPLAY
unset XDG_SESSION_TYPE

_turboism_wm_fifo="${_turboism_xvfb_dir}/wm-ready.fifo"
mkfifo "${_turboism_wm_fifo}"
exec 4<>"${_turboism_wm_fifo}"

_turboism_wm_ready_cmd="${_turboism_xvfb_dir}/wm-ready.sh"
cat >"${_turboism_wm_ready_cmd}" <<EOF
#!/usr/bin/env sh
printf 'ready\n' > '${_turboism_wm_fifo}'
EOF
chmod +x "${_turboism_wm_ready_cmd}"

openbox --sm-disable --startup "${_turboism_wm_ready_cmd}" >/dev/null 2>&1 &
_turboism_wm_pid=$!

if ! IFS= read -r -t 15 _turboism_wm_ready <&4 || [[ "${_turboism_wm_ready}" != "ready" ]]; then
  exec 4>&-
  echo "::error::Timed out waiting for Openbox window manager on ${DISPLAY}." >&2
  exit 1
fi
exec 4>&-

echo "Started isolated Xvfb display ${DISPLAY} with Openbox window manager (Xvfb PID ${_turboism_xvfb_pid}, Openbox PID ${_turboism_wm_pid})."
