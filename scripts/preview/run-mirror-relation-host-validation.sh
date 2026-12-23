#!/usr/bin/env bash
# Mirror-relation-specific adapter for the generic exact-host runner.
#
# Exercises ProjectDocumentLifecycleEvent, active model discovery, and mirror relation
# services with the production mirror-relation plugin loaded on a real Cubism host.
set -euo pipefail

# Machine-specific fixture paths come from the ignored repository `.env`.
# shellcheck source=host-validation-env.sh
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/host-validation-env.sh"

if [ "$#" -lt 1 ]; then
  echo "usage: run-mirror-relation-host-validation.sh $(turboism_task_versions_usage mirror-relation) [run-label] [runner-options...]" >&2
  exit 2
fi
version="$1"
shift
turboism_require_task_version mirror-relation "$version" || exit 2
run_label="r1"
if [ "$#" -gt 0 ] && [[ "$1" != --* ]]; then
  run_label="$1"
  shift
fi
turboism_select_fixture "$version" || exit 2

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
worktree_id="$(TURBOISM_WORKTREE_ID="${TURBOISM_WORKTREE_ID:-}" "$repo_root/scripts/dev/worktree-id.sh")"
bundle_root="$repo_root/build/manual-test/$worktree_id/windows-mirror-relation-validation"
probe_jar="$repo_root/build/mirror-relation-host-validation-probe.jar"
plugin_jar="$(find "$repo_root/build/worktree/$worktree_id/mirror-relation/libs" -maxdepth 1 -name 'mirror-relation-*.jar' -type f 2>/dev/null | head -1 || true)"
runner="$repo_root/scripts/preview/run-cubism-host-validation.sh"

if [ ! -f "$probe_jar" ]; then
  echo "error: probe jar not found at $probe_jar; run ./gradlew :sdk:jar && validation/mirror-relation-host-probe/build.sh first" >&2
  exit 1
fi
if [ -z "$plugin_jar" ] || [ ! -f "$plugin_jar" ]; then
  echo "error: production plugin jar not found under build/worktree/$worktree_id/mirror-relation/libs/; build :plugins:mirror-relation:jar first" >&2
  exit 1
fi

exec bash "$runner" \
  --name mirror-relation \
  --version "$version" \
  --run-label "$run_label" \
  --bundle-root "$bundle_root" \
  --agent "$bundle_root/turboism-agent.jar" \
  --plugin "$plugin_jar:mirror-relation.jar" \
  --plugin "$probe_jar:mirror-relation-host-validation-probe.jar" \
  --fixture-remote "$fixture_src" \
  --fixture-sha256 "$fixture_sha256" \
  --require-fixture-unchanged \
  --jvm-option '-Dturboism.validation.exitOnComplete=true' \
  --jvm-option "-Dturboism.validation.hostVersion=$version" \
  --jvm-option '-Dturboism.validation.runId={TASK_ID}' \
  --jvm-option '-Dturboism.validation.fixturePath={FIXTURE}' \
  --ready-marker 'MIRROR_RELATION_PROBE_READY' \
  --ready-marker '[dev.turboism.plugin.mirror-relation] Plugin lifecycle: load succeeded' \
  --ready-marker 'Plugin load complete' \
  --trigger 'state/dev.turboism.validation.mirror-relation/exerciser.flag' \
  --result-file 'state/dev.turboism.validation.mirror-relation/result.properties' \
  --result-pass-line 'status=PASS' \
  --result-fail-line 'status=FAIL' \
  --result-fail-line 'status=BLOCKED' \
  --result-fail-line 'status=SKIPPED' \
  --require-assertions \
  --failure-marker 'MIRROR_RELATION_PROBE_TERMINAL status=FAIL' \
  --failure-marker 'MIRROR_RELATION_PROBE_TERMINAL status=BLOCKED' \
  --failure-marker 'MIRROR_RELATION_PROBE_TERMINAL status=SKIPPED' \
  "$@"
