#!/usr/bin/env bash
# Parameterized physics-family adapter for the generic exact-host runner.
#
# Exercises PreviewFrameService.subscribeFocusChanges, PhysicsEditorService,
# and host UI surface services with a target split physics plugin loaded on a
# real Cubism host.
set -euo pipefail

# Machine-specific fixture paths come from the ignored repository `.env`.
# shellcheck source=host-validation-env.sh
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/host-validation-env.sh"

if [ "$#" -lt 2 ]; then
  echo "usage: run-physics-editor-host-validation.sh <physics-plugin-dir> <version> [run-label] [runner-options...]" >&2
  exit 2
fi
plugin_dir="$1"
version="$2"
shift 2

case "$plugin_dir" in
physics-editor-group-batch | physics-gif-recorder | physics-runtime-parameter-monitor | physics-step-response-diagnostics) ;;
*)
  echo "error: unsupported physics plugin directory: $plugin_dir (expected physics-editor-group-batch, physics-gif-recorder, physics-runtime-parameter-monitor, or physics-step-response-diagnostics)" >&2
  exit 2
  ;;
esac

turboism_require_task_version "$plugin_dir" "$version" || exit 2
run_label="r1"
if [ "$#" -gt 0 ] && [[ "$1" != --* ]]; then
  run_label="$1"
  shift
fi
fixture_tsv="$(turboism_select_fixture_tsv "$version")" || exit 2
IFS=$'\t' read -r fixture_src fixture_sha256 <<<"$fixture_tsv"

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
worktree_id="$(TURBOISM_WORKTREE_ID="${TURBOISM_WORKTREE_ID:-}" "$repo_root/scripts/dev/worktree-id.sh")"
descriptor="$repo_root/plugins/$plugin_dir/src/main/resources/META-INF/turboism/plugin.json"
if [ ! -f "$descriptor" ]; then
  echo "error: plugin descriptor not found: $descriptor" >&2
  exit 1
fi

plugin_id="$(
  python3 - "$descriptor" <<'PY'
import json, sys
print(json.loads(open(sys.argv[1], encoding="utf-8").read())["id"])
PY
)"
if [ -z "$plugin_id" ]; then
  echo "error: could not read plugin id from $descriptor" >&2
  exit 1
fi

bundle_root="$repo_root/build/manual-test/$worktree_id/windows-${plugin_dir}-validation"
probe_jar="$repo_root/build/physics-editor-host-validation-probe.jar"
plugin_jar="$(find "$repo_root/build/worktree/$worktree_id/$plugin_dir/libs" -maxdepth 1 -name "${plugin_dir}-*.jar" -type f 2>/dev/null | head -1 || true)"
agent_jar="$repo_root/build/preview/$worktree_id/turboism-agent.jar"
if [ ! -f "$agent_jar" ]; then
  agent_jar="$bundle_root/turboism-agent.jar"
fi
runner="$repo_root/scripts/preview/run-cubism-host-validation.sh"

if [ ! -f "$probe_jar" ]; then
  echo "error: probe jar not found at $probe_jar; run ./gradlew :sdk:jar && validation/physics-editor-host-probe/build.sh first" >&2
  exit 1
fi
if [ -z "$plugin_jar" ] || [ ! -f "$plugin_jar" ]; then
  echo "error: production plugin jar not found under build/worktree/$worktree_id/$plugin_dir/libs/; build :plugins:$plugin_dir:jar first" >&2
  exit 1
fi

exec bash "$runner" \
  --name "$plugin_dir" \
  --version "$version" \
  --run-label "$run_label" \
  --bundle-root "$bundle_root" \
  --agent "$agent_jar" \
  --plugin "$plugin_jar:${plugin_dir}.jar" \
  --plugin "$probe_jar:physics-editor-host-validation-probe.jar" \
  --fixture-remote "$fixture_src" \
  --fixture-sha256 "$fixture_sha256" \
  --require-fixture-unchanged \
  --jvm-option '-Dturboism.validation.exitOnComplete=true' \
  --jvm-option "-Dturboism.validation.hostVersion=$version" \
  --jvm-option '-Dturboism.validation.runId={TASK_ID}' \
  --jvm-option '-Dturboism.validation.fixturePath={FIXTURE}' \
  --jvm-option "-Dturboism.validation.physics.pluginDir=$plugin_dir" \
  --jvm-option "-Dturboism.validation.physics.pluginId=$plugin_id" \
  --ready-marker 'PHYSICS_EDITOR_PROBE_READY' \
  --ready-marker "[$plugin_id] Plugin lifecycle: load succeeded" \
  --ready-marker 'Plugin load complete' \
  --trigger 'state/dev.turboism.validation.physics-editor/exerciser.flag' \
  --result-file 'state/dev.turboism.validation.physics-editor/result.properties' \
  --result-pass-line 'status=PASS' \
  --result-fail-line 'status=FAIL' \
  --result-fail-line 'status=BLOCKED' \
  --result-fail-line 'status=SKIPPED' \
  --require-assertions \
  --failure-marker 'PHYSICS_EDITOR_PROBE_TERMINAL status=FAIL' \
  --failure-marker 'PHYSICS_EDITOR_PROBE_TERMINAL status=BLOCKED' \
  --failure-marker 'PHYSICS_EDITOR_PROBE_TERMINAL status=SKIPPED' \
  "$@"
