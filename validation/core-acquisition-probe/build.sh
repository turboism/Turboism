#!/usr/bin/env bash
set -euo pipefail
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$repo_root"
base="validation/core-acquisition-probe"
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
classes="$out/classes"
mkdir -p "$classes"
sources=("validation/shared/src/dev/turboism/validation/NativeFreeStartup.java" "$base/src/dev/turboism/validation/core/CoreAcquisitionProbeAgent.java" "$base/src/dev/turboism/validation/core/CoreAcquisitionProbeSelfCheck.java")
for source in "${sources[@]}"; do [ -f "$source" ] || {
  echo "error: missing source $source" >&2
  exit 1
}; done
javac --release 17 -d "$classes" "${sources[@]}"
java -cp "$classes" dev.turboism.validation.core.CoreAcquisitionProbeSelfCheck
mkdir -p build
jar_path="build/core-acquisition-probe-agent.jar"
manifest="$out/MANIFEST.MF"
printf 'Manifest-Version: 1.0\nPremain-Class: dev.turboism.validation.core.CoreAcquisitionProbeAgent\nCan-Redefine-Classes: false\nCan-Retransform-Classes: false\n\n' >"$manifest"
jar --create --file "$jar_path" --date=1980-01-01T00:00:02Z --manifest "$manifest" -C "$classes" dev
if jar tf "$jar_path" | grep -Eiq '(^|/)(test|tests|fixture|fixtures)/|com/live2d|dev/turboism/sdk|dev/turboism/bootstrap|CoreAcquisitionValidationPlugin'; then
  echo 'error: source/test/host/production leakage policy failed' >&2
  exit 1
fi
printf '[probe] %s\n' "$jar_path"
sha256sum "$jar_path"
