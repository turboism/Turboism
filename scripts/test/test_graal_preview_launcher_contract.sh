#!/usr/bin/env bash
# Static, offline contract for the Windows preview launcher's ProbeOnly behavior.
set -euo pipefail

script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"
repo_root="$(cd -- "$script_dir/../.." && pwd -P)"
launcher="$repo_root/scripts/preview/launch-cubism-turboism.ps1"

fail() {
  printf 'FAIL: %s\n' "$1" >&2
  exit 1
}
require() { grep -Fq -- "$1" "$launcher" || fail "missing launcher token: $1"; }

require 'function Read-CubismGraalVmPath'
require 'function Test-CompatibleGraalJava'
require 'GRAALVM_VERSION="[^"\r\n]+"'
require 'function Test-PreviewSdkLibrary'
require 'sdk-*.jar'
require 'Test-PreviewSdkLibrary -PreviewRoot $previewRoot'
require 'Packaged SDK library: valid.'
require 'Probe passed: launcher prerequisites only; Cubism host readiness was not checked.'
require 'this launch will use Cubism bundled Java'
require 'https://www.graalvm.org/downloads/'
require '$configured = Read-CubismGraalVmPath -TurboismHome $previewRoot'
require '$launcherProperty.Value.PSObject.Properties["graalVmPath"]'
require '(Split-Path -Leaf $candidate) -ieq "bin"'
require 'Join-Path $candidate "java.exe"'
require '-Djava.locale.providers=CLDR,SPI'
require 'function Read-PreviewZgcPreference'
require 'Read-PreviewZgcPreference -TurboismHome $previewRoot'
require '"-XX:+UseZGC"'
require '"-XX:+UseShenandoahGC"'
require '"-XX:ZUncommitDelay=15"'
require '"-XX:ZCollectionInterval=30"'
require '"-XX:SoftMaxHeapSize="'
require 'Turboism launcher.gc setting is invalid; falling back to g1'
require 'Turboism launcher.zgc setting is invalid'
require 'function Read-PreviewMemoryProfile'
require 'Read-PreviewMemoryProfile -TurboismHome $previewRoot'
require '"-XX:MaxRAMPercentage=100"'
require '"-Xmx4g"'
require '"-XX:SoftRefLRUPolicyMSPerMB=100"'
require '"balanced4gFastSoft"'
require 'Turboism launcher.memoryProfile setting is invalid; falling back to system'

grep -Fq -- 'jdk.internal.org.objectweb.asm' "$launcher" && fail 'preview launcher still exports JDK-internal ASM packages'
grep -Fq -- 'java.locale.providers=COMPAT' "$launcher" && fail 'preview launcher still selects the removed COMPAT locale provider'

resolve_block="$(
  python3 - "$launcher" <<'PY'
import sys
text = open(sys.argv[1], encoding='utf-8').read()
start = text.index('function Resolve-GraalJava')
end = text.index('function Read-OfficialClassPath', start)
print(text[start:end])
PY
)"
python3 - "$resolve_block" <<'PY'
import sys
text = sys.argv[1]
automatic = text.index('$candidates += (Join-Path $previewRoot "graal\\runtime\\bin\\java.exe")')
configured = text.index('$configured = Read-CubismGraalVmPath -TurboismHome $previewRoot')
if configured <= automatic:
    raise SystemExit('FAIL: custom GraalVM path precedes automatic discovery')
PY

selection_block="$(
  python3 - "$launcher" <<'PY'
import sys
path = sys.argv[1]
text = open(path, encoding='utf-8').read()
start = text.index('$java = if (')
end = text.index('$hostJar = ', start)
print(text[start:end])
PY
)"
printf '%s\n' "$selection_block" | grep -Fq 'Resolve-GraalJava -Requested ""' || fail 'persisted GraalVM selection does not attempt discovery'
printf '%s\n' "$selection_block" | grep -Fq '$cubismJvm = "bundled"' || fail 'missing GraalVM does not select bundled recovery mode'
printf '%s\n' "$selection_block" | grep -Fq '(Resolve-Path -LiteralPath $defaultCubismJava).Path' || fail 'missing GraalVM does not resolve Cubism bundled Java'
printf '%s\n' "$selection_block" | grep -Fq 'Write-Warning' || fail 'missing GraalVM fallback is silent'

probe_block="$(
  python3 - "$launcher" <<'PY'
import sys
path = sys.argv[1]
text = open(path, encoding='utf-8').read()
start = text.index('if ($ProbeOnly) {')
end = text.index('if ($ProbeAgent) {', start)
print(text[start:end])
PY
)"
printf '%s\n' "$probe_block" | grep -Fq 'Test-PreviewSdkLibrary' || fail 'ProbeOnly does not validate packaged SDK library'
printf '%s\n' "$probe_block" | grep -Fq 'host readiness was not checked' || fail 'ProbeOnly still implies host readiness'

param_launcher="$repo_root/scripts/preview/launch-cubism-parameter-validation.ps1"
probe_main_source="$repo_root/bootstrap/src/main/java/dev/turboism/bootstrap/KernelAgentProbeMain.java"
[ -f "$probe_main_source" ] || fail "missing probe main source: $probe_main_source"
for ps_launcher in "$launcher" "$param_launcher"; do
  grep -Fq -- 'dev.turboism.bootstrap.KernelAgentProbeMain' "$ps_launcher" || fail "launcher missing KernelAgentProbeMain: $ps_launcher"
  grep -Fq -- 'PreviewAgentProbeMain' "$ps_launcher" && fail "launcher still references deleted PreviewAgentProbeMain: $ps_launcher"
done

echo 'PASS: Graal preview launcher contract'
