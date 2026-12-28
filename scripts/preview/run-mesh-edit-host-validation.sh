#!/usr/bin/env bash
# Exact-host wrapper for the direct mesh edit validation probe.
set -euo pipefail

# Machine-specific fixture paths come from the ignored repository `.env`.
# shellcheck source=host-validation-env.sh
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/host-validation-env.sh"

if [ "$#" -lt 1 ]; then
  echo "usage: run-mesh-edit-host-validation.sh <matrix|persistence [VERSION]|selection-brush $(turboism_task_versions_usage selection-brush)> [run-label] [runner-options...]" >&2
  exit 2
fi
mode="$1"
shift
version="$TURBOISM_HOST_VALIDATION_DEFAULT_FIXTURE_VERSION"
case "$mode" in
  matrix|persistence)
    if [ "$#" -gt 0 ] && [[ "$1" =~ ^[0-9]{4}$ ]]; then
      version="$1"
      shift
    fi
    turboism_require_task_version mesh-edit "$version" || exit 2
    ;;
  selection-brush)
    version="${1:-}"
    turboism_require_task_version selection-brush "$version" || exit 2
    shift
    ;;
  *) echo "error: unsupported mode: $mode" >&2; exit 2 ;;
esac
run_label='r1'
if [ "$#" -gt 0 ] && [[ "$1" != --* ]]; then
  run_label="$1"
  shift
fi

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
worktree_id="$(TURBOISM_WORKTREE_ID="${TURBOISM_WORKTREE_ID:-}" "$repo_root/scripts/dev/worktree-id.sh")"
bundle="$repo_root/build/manual-test/$worktree_id/mesh-edit-validation"
runner="$repo_root/scripts/preview/run-cubism-host-validation.sh"
fixture_tsv="$(turboism_select_fixture_tsv "$version")" || exit 2
IFS=$'\t' read -r fixture_src fixture_sha256 <<< "$fixture_tsv"
fixture="$fixture_src"

for required in \
  "$bundle/turboism-agent.jar" \
  "$bundle/home-config.json" \
  "$bundle/plugins/mesh-edit-mirror-axis-enhance.jar" \
  "$bundle/plugins/mesh-edit-validation-probe.jar"; do
  [ -f "$required" ] || { echo "bundle artifact missing: $required" >&2; exit 1; }
done

plugin_args=()
fixture_args=()
if [ "$mode" = selection-brush ]; then
  [ -f "$bundle/plugins/selection-brush.jar" ] || { echo "Selection Brush plugin missing: $bundle" >&2; exit 1; }
  plugin_args=(--plugin "$bundle/plugins/selection-brush.jar:selection-brush.jar")
fi
if [ "$mode" = matrix ]; then
  fixture_args=(--require-fixture-unchanged)
fi

exec bash "$runner" \
  --name mesh-edit \
  --version "$version" \
  --run-label "$run_label-$mode-$version" \
  --bundle-root "$bundle" \
  --agent "$bundle/turboism-agent.jar" \
  --home-config "$bundle/home-config.json" \
  --plugin "$bundle/plugins/mesh-edit-mirror-axis-enhance.jar:mesh-edit-mirror-axis-enhance.jar" \
  --plugin "$bundle/plugins/mesh-edit-validation-probe.jar:mesh-edit-validation-probe.jar" \
  "${plugin_args[@]}" \
  --focus-editor-window \
  --fixture-remote "$fixture" \
  --fixture-sha256 "$fixture_sha256" \
  "${fixture_args[@]}" \
  --jvm-option "-Dturboism.validation.cubismVersion=$version" \
  --jvm-option "-Dturboism.meshEditValidation.mode=$mode" \
  --jvm-option '-Dturboism.validation.fixture={FIXTURE}' \
  --jvm-option '-Dturboism.validation.exitOnComplete=true' \
  --ready-marker 'Windows mesh edit validation probe initialized' \
  --ready-marker 'Plugin load complete' \
  --result-file 'state/dev.turboism.validation.mesh-edit/mesh-edit-host-validation.properties' \
  --result-pass-line 'status=PASS' \
  --result-fail-line 'status=FAIL' \
  --failure-marker 'MESH_EDIT_HOST_VALIDATION_RESULT status=FAIL' \
  --ready-timeout 300 \
  --result-timeout 900 \
  --exit-timeout 120 \
  "$@"
