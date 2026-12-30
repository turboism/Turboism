#!/usr/bin/env bash
# Narrow feature wrapper; all host identity, isolation and cleanup belong to the generic runner.
set -euo pipefail
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
source "$repo_root/scripts/preview/host-validation-env.sh"
version="$TURBOISM_HOST_VALIDATION_DEFAULT_VERSION"
if [[ $# -gt 0 && "$1" =~ ^[0-9]{4}$ ]]; then
  version="$1"
  shift
fi
turboism_require_task_version image-archive "$version" || exit 2
run_label=r1
if [[ $# -gt 0 && "$1" != --* ]]; then
  run_label="$1"
  shift
fi
fixture_guard=(--require-fixture-unchanged)
workflow_options=()
# Explicit save/Undo workflow may change only the runner-created fixture copy.
# The original source hash is still checked by the generic runner.
if [[ ${1:-} == --workflow ]]; then
  shift
  fixture_guard=()
  workflow_options=(--jvm-option '-Dturboism.validation.imageArchive.atlasWorkflow=true')
fi
turboism_select_fixture "$version" || exit 2
worktree_id="$(bash "$repo_root/scripts/dev/worktree-id.sh")"
bundle="$repo_root/build/preview/$worktree_id"
exec bash "$repo_root/scripts/preview/run-cubism-host-validation.sh" \
  --name image-archive-reuse \
  --version "$version" \
  --run-label "$run_label" \
  --bundle-root "$bundle" \
  --agent "$bundle/turboism-agent.jar" \
  --home-config "$repo_root/testing/host-validation/image-archive/config.json" \
  --aux-agent "$repo_root/build/image-archive-host-validation-exerciser.jar" \
  --fixture-remote "$fixture_src" \
  --fixture-sha256 "$fixture_sha256" \
  "${fixture_guard[@]}" \
  --ready-marker 'Turboism Developer Preview started' \
  --ready-marker 'TURBOISM_IMAGE_ARCHIVE_REUSE installation=COMPLETE' \
  --failure-marker 'TURBOISM_IMAGE_ARCHIVE_REUSE installation=FAILED' \
  --trigger 'state/image-archive/start.flag' \
  --result-file 'state/image-archive/result.properties' \
  --jvm-option '-Dturboism.optimization.imageArchiveReuse=true' \
  --jvm-option '-Dturboism.validation.imageArchive.home={HOME}' \
  --jvm-option '-Dturboism.validation.imageArchive.fixtureName={FIXTURE_NAME}' \
  --jvm-option '-Dturboism.validation.imageArchive.fixture={FIXTURE}' \
  "${workflow_options[@]}" \
  --ready-timeout 180 \
  --result-timeout 180 \
  --exit-timeout 60 \
  "$@"
