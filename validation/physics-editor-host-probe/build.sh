#!/usr/bin/env bash
set -euo pipefail

# Builds the task-local Physics Editor host-validation exerciser jar against the
# already-built SDK jar. Validation tooling only; never part of the product build.
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/../shared/probe-build.sh"

probe_build_plugin_jar validation/physics-editor-host-probe \
  build/physics-editor-host-validation-probe.jar \
  validation/shared/src/dev/turboism/validation/ActiveModelGate.java \
  validation/shared/src/dev/turboism/validation/SessionGate.java \
  validation/shared/src/dev/turboism/validation/shared/verdict/ProbeTerminal.java \
  validation/shared/src/dev/turboism/validation/shared/verdict/ProbeAssertions.java \
  validation/physics-editor-host-probe/src/dev/turboism/validation/physicseditor/PhysicsEditorHostValidationPlugin.java
