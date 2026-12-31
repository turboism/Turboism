#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$root"
id="$(bash scripts/dev/worktree-id.sh)"
shopt -s nullglob
if [[ -n ${EXTERNAL_PSD_SDK_JAR:-} ]]; then
  sdk=("$EXTERNAL_PSD_SDK_JAR")
else
  sdk=("$root/build/worktree/$id/sdk/libs/"sdk-*.jar)
fi
[[ ${#sdk[@]} -eq 1 ]] || {
  echo 'Build :sdk:jar first' >&2
  exit 1
}
src="$root/validation/external-psd-edit-host-probe/src"
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
javac --release 17 -Xlint:all -cp "${sdk[0]}" -d "$out" \
  "$root/validation/shared/src/dev/turboism/validation/shared/mapping/ProbeHostMappingResolver.java" \
  "$root/validation/shared/src/dev/turboism/validation/shared/reflect/ProbeReflect.java" \
  "$src/dev/turboism/validation/externalpsd/PsdValidationContent.java" \
  "$src/dev/turboism/validation/externalpsd/PsdStructuralState.java" \
  "$src/dev/turboism/validation/externalpsd/PsdStructuralControl.java" \
  "$src/dev/turboism/validation/externalpsd/ExactHostRowTarget.java" \
  "$src/dev/turboism/validation/externalpsd/OfficialPsdFixturePreparation.java" \
  "$src/dev/turboism/validation/externalpsd/ExternalPsdPerformanceSampler.java" \
  "$src/dev/turboism/validation/externalpsd/ExportProfileRecorder.java" \
  "$src/dev/turboism/validation/externalpsd/OfficialPsdReplacementBaseline.java" \
  "$src/dev/turboism/validation/externalpsd/OfficialSecondDocumentOpen.java" \
  "$src/dev/turboism/validation/externalpsd/WindowsPsdHandleObservation.java" \
  "$src/dev/turboism/validation/externalpsd/AtomicReplaceFileControl.java" \
  "$src/dev/turboism/validation/externalpsd/DiagnosticObservationRecorder.java" \
  "$src/dev/turboism/validation/externalpsd/ExactHostRowDispatch.java" \
  "$src/dev/turboism/validation/externalpsd/GuiRowDispatch.java" \
  "$src/dev/turboism/validation/externalpsd/GuiReadinessDiagnostics.java" \
  "$src/dev/turboism/validation/externalpsd/HostCloseCoordinator.java" \
  "$src/dev/turboism/validation/externalpsd/PerformanceEvidence.java" \
  "$src/dev/turboism/validation/externalpsd/PersistSaveChecks.java" \
  "$src/dev/turboism/validation/externalpsd/PsdStructureInspection.java" \
  "$src/dev/turboism/validation/externalpsd/RawExportCoordination.java" \
  "$src/dev/turboism/validation/externalpsd/SessionFileReadiness.java" \
  "$src/dev/turboism/validation/externalpsd/TargetResolution.java" \
  "$src/dev/turboism/validation/externalpsd/TempExportTracker.java" \
  "$src/dev/turboism/validation/externalpsd/ExternalPsdEditHostProbe.java"
cp -R "$src/META-INF" "$out/"
mkdir -p "$out/dev/turboism/validation/shared"
cp "$root/validation/shared/probe-host-mappings.json" \
  "$out/dev/turboism/validation/shared/probe-host-mappings.json"
[[ $# -eq 0 ]] || {
  echo 'Usage: build.sh' >&2
  exit 2
}
jar cf "$root/build/external-psd-edit-host-probe.jar" -C "$out" .
jar tf "$root/build/external-psd-edit-host-probe.jar" |
  grep -Fx 'META-INF/turboism/i18n/messages.properties' >/dev/null
if jar tf "$root/build/external-psd-edit-host-probe.jar" |
  grep -E '^com/live2d/ui/treeTable/j\.class$' >/dev/null; then
  echo 'Probe JAR must not contain the test-only host fixture' >&2
  exit 1
fi
sha256sum "$root/build/external-psd-edit-host-probe.jar"
