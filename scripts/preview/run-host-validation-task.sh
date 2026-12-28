#!/usr/bin/env bash
# Unified declarative dispatcher for standard Cubism host validation wrappers.
# Usage: bash scripts/preview/run-host-validation-task.sh <task-id> [wrapper-args...]
set -euo pipefail

if [ "$#" -lt 1 ]; then
  echo "usage: run-host-validation-task.sh <task-id> [wrapper-args...]" >&2
  exit 2
fi

task_id="$1"
shift

preview_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$preview_dir/../.." && pwd)"

source "$preview_dir/host-validation-env.sh"

manifest_path="$(turboism_manifest_path)" || {
  printf 'error: host validation manifest not found under %s\n' "$preview_dir" >&2
  exit 2
}

worktree_id="$(TURBOISM_WORKTREE_ID="${TURBOISM_WORKTREE_ID:-}" bash "$repo_root/scripts/dev/worktree-id.sh")"

runner_args=()
dispatch_out="$(mktemp "${TMPDIR:-/tmp}/turboism-dispatch.XXXXXX")"
trap 'rm -f "$dispatch_out"' EXIT

dispatch_rc=0
python3 -B "$preview_dir/host_validation_dispatch.py" \
  --manifest "$manifest_path" \
  --repo-root "$repo_root" \
  --worktree-id "$worktree_id" \
  --preview-dir "$preview_dir" \
  --task "$task_id" \
  -- "$@" >"$dispatch_out" || dispatch_rc=$?

if [ "$dispatch_rc" -ne 0 ]; then
  exit "$dispatch_rc"
fi

while IFS= read -r -d '' arg; do
  runner_args+=("$arg")
done <"$dispatch_out"
rm -f "$dispatch_out"
trap - EXIT

exec bash "$repo_root/scripts/preview/run-cubism-host-validation.sh" "${runner_args[@]}"
