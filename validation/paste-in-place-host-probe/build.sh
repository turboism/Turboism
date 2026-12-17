#!/usr/bin/env bash
set -euo pipefail

# Builds the task-local Paste in Place host-validation exerciser jar against the
# already-built SDK jar. Validation tooling only; never part of the product build.
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/../shared/probe-build.sh"

probe_build_plugin_jar validation/paste-in-place-host-probe \
  build/paste-in-place-host-validation-probe.jar \
  validation/paste-in-place-host-probe/src/dev/turboism/validation/pasteinplace/PasteInPlaceHostValidationPlugin.java
