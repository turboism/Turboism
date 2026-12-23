#!/usr/bin/env bash
set -euo pipefail

# Builds the task-local Mirror Relation host-validation exerciser jar against the
# already-built SDK jar. Validation tooling only; never part of the product build.
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/../shared/probe-build.sh"

probe_build_plugin_jar validation/mirror-relation-host-probe \
  build/mirror-relation-host-validation-probe.jar \
  validation/shared/src/dev/turboism/validation/SessionGate.java \
  validation/shared/src/dev/turboism/validation/shared/verdict/ProbeTerminal.java \
  validation/shared/src/dev/turboism/validation/shared/verdict/ProbeAssertions.java \
  validation/mirror-relation-host-probe/src/dev/turboism/validation/mirrorrelation/MirrorRelationHostValidationPlugin.java
