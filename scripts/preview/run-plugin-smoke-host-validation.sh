#!/usr/bin/env bash
# Shared lifecycle/service/UI smoke adapter for the generic exact-host runner.
#
# Loads any first-party plugin JAR alongside the shared plugin-smoke-host-probe
# and verifies lifecycle load, service registration, diagnostics hygiene, and
# clean UI activation on a real Cubism Editor host.
set -euo pipefail

# Machine-specific fixture paths come from the ignored repository `.env`.
# shellcheck source=host-validation-env.sh
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/host-validation-env.sh"

if [ "$#" -lt 2 ]; then
  echo "usage: run-plugin-smoke-host-validation.sh <plugin-dir> <version> [run-label] [runner-options...]" >&2
  exit 2
fi
plugin_dir="$1"
version="$2"
shift 2

if [[ ! "$plugin_dir" =~ ^[a-z0-9-]+$ ]]; then
  echo "error: invalid plugin directory name: $plugin_dir" >&2
  exit 2
fi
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

readarray -t plugin_meta < <(
  python3 - "$descriptor" <<'PY'
import json, sys
meta = json.loads(open(sys.argv[1], encoding="utf-8").read())
print(meta["id"])
print((meta.get("environment") or {}).get("ui") or "none")
PY
)
plugin_id="${plugin_meta[0]:-}"
plugin_ui_mode="${plugin_meta[1]:-none}"
if [ -z "$plugin_id" ]; then
  echo "error: could not read plugin id from $descriptor" >&2
  exit 1
fi

bundle_root="$repo_root/build/manual-test/$worktree_id/windows-plugin-smoke-$plugin_dir"
probe_jar="$repo_root/build/plugin-smoke-host-validation-probe.jar"
plugin_jar="$(find "$repo_root/build/worktree/$worktree_id/$plugin_dir/libs" -maxdepth 1 -name "${plugin_dir}-*.jar" -type f 2>/dev/null | head -1 || true)"
agent_jar="$repo_root/build/preview/$worktree_id/turboism-agent.jar"
if [ ! -f "$agent_jar" ]; then
  agent_jar="$bundle_root/turboism-agent.jar"
fi
runner="$repo_root/scripts/preview/run-cubism-host-validation.sh"

if [ ! -f "$probe_jar" ]; then
  echo "error: probe jar not found at $probe_jar; run ./gradlew :sdk:jar && validation/plugin-smoke-host-probe/build.sh first" >&2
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
  --plugin "$probe_jar:plugin-smoke-host-validation-probe.jar" \
  --fixture-remote "$fixture_src" \
  --fixture-sha256 "$fixture_sha256" \
  --require-fixture-unchanged \
  --jvm-option '-Dturboism.validation.exitOnComplete=true' \
  --jvm-option "-Dturboism.validation.hostVersion=$version" \
  --jvm-option '-Dturboism.validation.runId={TASK_ID}' \
  --jvm-option '-Dturboism.validation.fixturePath={FIXTURE}' \
  --jvm-option "-Dturboism.validation.smoke.pluginDir=$plugin_dir" \
  --jvm-option "-Dturboism.validation.smoke.pluginId=$plugin_id" \
  --jvm-option "-Dturboism.validation.smoke.uiMode=$plugin_ui_mode" \
  --ready-marker 'PLUGIN_SMOKE_PROBE_READY' \
  --ready-marker "[$plugin_id] Plugin lifecycle: load succeeded" \
  --ready-marker 'Plugin load complete' \
  --trigger 'state/dev.turboism.validation.plugin-smoke/exerciser.flag' \
  --result-file 'state/dev.turboism.validation.plugin-smoke/result.properties' \
  --result-pass-line 'status=PASS' \
  --result-fail-line 'status=FAIL' \
  --result-fail-line 'status=BLOCKED' \
  --result-fail-line 'status=SKIPPED' \
  --require-assertions \
  --failure-marker 'PLUGIN_SMOKE_PROBE_TERMINAL status=FAIL' \
  --failure-marker 'PLUGIN_SMOKE_PROBE_TERMINAL status=BLOCKED' \
  --failure-marker 'PLUGIN_SMOKE_PROBE_TERMINAL status=SKIPPED' \
  "$@"
