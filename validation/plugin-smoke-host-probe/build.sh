#!/usr/bin/env bash
set -euo pipefail

# Builds the shared plugin host-smoke validation probe JAR against the
# already-built SDK jar. Validation tooling only; never part of the product build.
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/../shared/probe-build.sh"

probe_build_plugin_jar validation/plugin-smoke-host-probe \
  build/plugin-smoke-host-validation-probe.jar \
  validation/shared/src/dev/turboism/validation/SessionGate.java \
  validation/shared/src/dev/turboism/validation/shared/verdict/ProbeTerminal.java \
  validation/shared/src/dev/turboism/validation/shared/verdict/ProbeAssertions.java \
  validation/plugin-smoke-host-probe/src/dev/turboism/validation/pluginsmoke/PluginSmokeHostValidationPlugin.java
