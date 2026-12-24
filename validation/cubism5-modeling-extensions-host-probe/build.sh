#!/usr/bin/env bash
set -euo pipefail

# Builds the task-local Cubism 5 modeling extensions (Rotate3D, ParameterControllers,
# AutoFace) host-validation exerciser jar against the already-built SDK jar.
# Validation tooling only.
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/../shared/probe-build.sh"

probe_build_plugin_jar validation/cubism5-modeling-extensions-host-probe \
  build/cubism5-modeling-extensions-host-validation-probe.jar \
  validation/shared/src/dev/turboism/validation/ActiveModelGate.java \
  validation/shared/src/dev/turboism/validation/SessionGate.java \
  validation/shared/src/dev/turboism/validation/shared/verdict/ProbeTerminal.java \
  validation/shared/src/dev/turboism/validation/shared/verdict/ProbeAssertions.java \
  validation/cubism5-modeling-extensions-host-probe/src/dev/turboism/validation/cubism5modelingextensions/Cubism5ModelingExtensionsHostValidationPlugin.java
