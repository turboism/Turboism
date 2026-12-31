#!/usr/bin/env bash
# Shared helper functions for run-atlas-image-shadow-host-validation.sh (sourced).

# Shared wrapper state variables inherited from the sourcing scope.
declare atlas_off_config atlas_off_config_sha256 atlas_pref_off atlas_reuse_off_config_sha256
declare atlas_reuse_pref_off bundle_root close_poll_seconds driver driver_timeout_seconds dry_run
declare editor_reopen editor_settle_seconds exit_timeout_seconds export_after_editor export_probe
declare fixture fixture_name fixture_sha256 heavy_fixture_name jfr_enabled layout_dialog_seconds
declare layout_mode layout_scale_percent menu_dump mesh_hash_agent mesh_hash_agent_sha256
declare mesh_hash_mode mesh_off_config mesh_off_config_sha256 mesh_pref_off official_jar_sha256
declare prepare_dir production_agent resource_observation result_timeout_seconds reuse_off_config
declare run_label startup_seconds t039_agent t039_before_main tilepatch_agent
declare tilepatch_agent_sha256 tilepatch_mode timing_agent timing_agent_sha256 tlindex_off_config
declare tlindex_off_config_sha256 tlindex_pref_off tri_dweave_leg tri_dweave_mode
declare tri_fresh_guard_metadata tri_identity_probe tri_single_agent_flag
declare tri_single_agent_startup_probe tri_tlindex_leg tri_tlindex_mode tri_tlprod_home_config
declare tri_tlprod_home_config_sha256 tri_tlprod_leg tri_weave_agent tri_weave_agent_sha256
declare tri_weave_leg tri_weave_mode version
declare -A values
declare -a runner_args

fail() {
  printf 'atlas-image-shadow host validation: %s\n' "$*" >&2
  exit 1
}

# Admit a staged home config by the explicit preference fields the production premain gate
# reads. A stored digest restated host build identity that the whole-JAR pin already decides,
# and it broke on every reviewed regeneration of these files.
require_config_booleans() {
  local path="$1" label="$2"
  shift 2
  python3 - "$path" "$label" "$@" <<'PYCONFIG' || fail "$label does not carry the reviewed preference fields"
import json, sys
from pathlib import Path

def unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError('duplicate config key')
        result[key] = value
    return result

path, label = sys.argv[1], sys.argv[2]
config = json.loads(Path(path).read_text(encoding='utf-8'), object_pairs_hook=unique_object)
if not isinstance(config, dict):
    raise SystemExit(label + ' is not a JSON object')
for spec in sys.argv[3:]:
    key, _, expected = spec.partition('=')
    value = config.get(key)
    if type(value) is not bool or str(value).lower() != expected:
        raise SystemExit(label + ' field ' + key + ' must be ' + expected)
PYCONFIG
}

usage() {
  cat >&2 <<'EOF'
Usage:
  run-atlas-image-shadow-host-validation.sh <5303|5302|5203> <run-label>
    [--tri-identity-probe <path-to-pinned-tri-identity-probe.jar>]
    [--tri-weave-ab <dump-only|dump+weave>]
    [--tri-dweave <dm-dump-only|dm-dump+weave>]
    [--tri-tlindex <tl-dump-only|tl-dump+weave>]
    [--tri-tlindex-home-config <absolute path to leg-matching UI config>]
    [--tri-fresh-edge-guard-metadata]
    [--tri-single-agent-startup-probe <settings-page-host-probe.jar>]
    [--tri-weave-agent <absolute path to tri-weave-agent.jar>]
    [--bundle-manifest <published manifest>]
    [--prepare-dir <directory> | --dry-run]

T029-TLPROD labels (t029-tlprod-<off|on><N>-<heavy|std>-nolayout[-jfr]) run the
production edge-index transformer under the pinned tl-dump-only capture agent:
-off stages a reviewed home config carrying meshTriangulationEdgeIndex=false,
-on runs the explicit opt-in preference. -off expects pristine class bytes; -on
expects the production-patched bytes the transformer emits. The family admits
5303, 5302, and 5203; every other label family keeps its existing version gates.
The 5302 profile is admitted only for t029-tlprod-* labels.
A captured settings UI config may be staged with --tri-tlindex-home-config;
its explicit edge-index Boolean must match the leg and its SHA is recorded by prepare.
--tri-fresh-edge-guard-metadata emits cold guard decisions only for a production
on leg with tl-dump-only; it is a diagnostic, not a performance measurement.
--tri-single-agent-startup-probe admits only 5203/5302 production capture legs.
It stages capture/driver sidecars as home files for the validation companion and
uses the real read-only startup plugin; no auxiliary premain Agent is installed.

The T040 manifest is intentionally runnable=false until manager admission. This
wrapper does not build, launch, prepare in this offline checkout, install hooks,
or run a client/collector. The 5203 profile runs the same UI scene without the
5303-only T039 shadow agent; its bundle manifest omits every t039* key.
EOF
  exit 2
}

require_artifact() {
  local path="$1" expected="$2" basename_expected="$3" label="$4"
  [[ -f "$path" && ! -L "$path" ]] || fail "$label is not a regular non-symlink file"
  local actual
  actual="$(realpath -e -- "$path")"
  [[ "$actual" == "$bundle_root"/* ]] || fail "$label is outside bundle root"
  [[ "$(basename -- "$actual")" == "$basename_expected" ]] || fail "$label basename mismatch"
  [[ "$(sha256sum "$actual" | cut -d' ' -f1)" == "$expected" ]] || fail "$label SHA-256 mismatch"
  printf '%s' "$actual"
}

atlas_shadow_build_runner_args() {
  runner_args=(
    --name atlas-image-shadow
    --version "$version"
    --run-label "$run_label"
    --bundle-root "$bundle_root"
    --agent "$production_agent"
  )
  # These comparison legs explicitly request the optimized side; product defaults stay off.
  if [[ "$mesh_pref_off" == 0 ]]; then
    runner_args+=(--jvm-option '-Dturboism.optimization.meshTriangulationHashFix=true')
  fi
  if [[ "$atlas_pref_off" == 0 ]]; then
    runner_args+=(--jvm-option '-Dturboism.optimization.atlasTileBbox=true')
    if [[ "$atlas_reuse_pref_off" == 0 ]]; then
      runner_args+=(--jvm-option '-Dturboism.optimization.atlasCacheReuse=true')
    fi
  fi
  if [[ "$tri_tlprod_leg" == on* && -z "$tri_tlprod_home_config" ]]; then
    runner_args+=(--jvm-option '-Dturboism.optimization.meshTriangulationEdgeIndex=true')
  fi
  # Keep the 5303 agent order identical to the reviewed profile: T039 before the driver.
  if [[ "$version" == 5303 && "$tri_single_agent_flag" == 0 ]]; then
    runner_args+=(--aux-agent "$t039_agent:t039-shadow-agent.jar")
  fi
  # T029-IDENTITY: probe premains after production and before the scene driver.
  if [[ -n "$tri_identity_probe" ]]; then
    runner_args+=(--aux-agent "$tri_identity_probe:tri-identity-probe.jar")
  fi
  # T029-TRIAB / T029-DWEAVE: the dump+weave aux agent premains after production and
  # T039 and before the scene driver — the same physical jar serves both namespaces.
  if [[ "$tri_single_agent_flag" == 0 && (-n "$tri_weave_mode" || -n "$tri_dweave_mode" || -n "$tri_tlindex_mode") ]]; then
    runner_args+=(--aux-agent "$tri_weave_agent:tri-weave-agent.jar")
  fi
  runner_args+=(
    --fixture-local "$fixture"
    --fixture-sha256 "$fixture_sha256"
    --fixture-name "$fixture_name"
    --require-fixture-unchanged
    --agent-host-class com.live2d.cubism.CEAppCtrl
    --agent-timeout 180
    --result-file state/atlas-image-shadow/result.txt
    --result-pass-line 'collectionStatus=COMPLETE'
    --result-fail-line 'collectionStatus=FAILED'
    --result-timeout "$result_timeout_seconds"
    --exit-timeout "$exit_timeout_seconds"
    --jvm-option '-Dturboism.validation.atlasImageShadow.home={HOME}'
    --jvm-option '-Dturboism.validation.atlasImageShadow.taskId={TASK_ID}'
    --jvm-option '-Dturboism.validation.atlasImageShadow.fixture={FIXTURE}'
    --jvm-option '-Dturboism.validation.atlasImageShadow.fixtureName={FIXTURE_NAME}'
    --jvm-option "-Dturboism.validation.atlasImageShadow.fixtureSha256=$fixture_sha256"
    --jvm-option "-Dturboism.validation.atlasImageShadow.version=$version"
    --jvm-option '-Dturboism.validation.atlasImageShadow.outputRelative=state/atlas-image-shadow'
    --jvm-option "-Dturboism.validation.atlasImageShadow.timeoutSeconds=$driver_timeout_seconds"
    --jvm-option "-Dturboism.validation.atlasImageShadow.startupSeconds=$startup_seconds"
    --jvm-option "-Dturboism.validation.atlasImageShadow.closePollSeconds=$close_poll_seconds"
    --jvm-option "-Dturboism.validation.atlasImageShadow.layoutDialogSeconds=$layout_dialog_seconds"
    --jvm-option "-Dturboism.validation.atlasImageShadow.layoutScalePercent=${layout_scale_percent}"
    --jvm-option "-Dturboism.validation.atlasImageShadow.layoutMode=${layout_mode}"
    --jvm-option "-Dturboism.validation.atlasImageShadow.editorSettleSeconds=${editor_settle_seconds}"
    --jvm-option "-Dturboism.validation.atlasImageShadow.menuDump=${menu_dump}"
    --jvm-option "-Dturboism.validation.atlasImageShadow.exportProbe=${export_probe}"
    --jvm-option "-Dturboism.validation.atlasImageShadow.exportProbeAfterEditor=${export_after_editor}"
    --jvm-option "-Dturboism.validation.atlasImageShadow.editorReopen=${editor_reopen}"
  )

  if [[ "$tri_single_agent_flag" == 1 ]]; then
    startup_expected_edge=false
    [[ "$tri_tlprod_leg" == on* ]] && startup_expected_edge=true
    runner_args+=(
      --plugin "$tri_single_agent_startup_probe:settings-page-host-probe.jar"
      --home-file "$tri_weave_agent:validation/tri-weave-agent.jar"
      --home-file "$driver:validation/atlas-image-shadow-scene-driver.jar"
      --jvm-option '-XX:+DisableAttachMechanism'
      --jvm-option '-Dturboism.validation.triSingleAgent.optIn=T050_SINGLE_AGENT_TLPROD_V1'
      --jvm-option '-Dturboism.validation.triSingleAgent.mode=scene'
      --jvm-option '-Dturboism.validation.triSingleAgent.probePath={HOME}/validation/tri-weave-agent.jar'
      --jvm-option "-Dturboism.validation.triSingleAgent.probeSha256=$tri_weave_agent_sha256"
      --jvm-option '-Dturboism.validation.triSingleAgent.scenePath={HOME}/validation/atlas-image-shadow-scene-driver.jar'
      --jvm-option "-Dturboism.validation.triSingleAgent.sceneSha256=${values[driverSha256]}"
      --jvm-option '-Dturboism.validation.settingsEdgeIndex=true'
      --jvm-option '-Dturboism.validation.settingsStartupReadOnly=true'
      --jvm-option "-Dturboism.validation.settingsStartupExpectedEdgeIndex=$startup_expected_edge"
      --jvm-option "-Dturboism.validation.hostVersion=$version"
    )
    if [[ "$version" == 5303 ]]; then
      runner_args+=(
        --home-file "$t039_agent:validation/t039-shadow-agent.jar"
        --jvm-option '-Dturboism.validation.triSingleAgent.shadowPath={HOME}/validation/t039-shadow-agent.jar'
        --jvm-option "-Dturboism.validation.triSingleAgent.shadowSha256=${values[t039AgentSha256]}"
        --jvm-option '-Dturboism.validation.t039.ownerColdRemovalOptIn=T039_OWNED_COLD_REMOVAL_V1'
      )
    fi
  else
    runner_args+=(--aux-agent "$driver:atlas-image-shadow-scene-driver.jar")
  fi

  if [[ "$resource_observation" == true ]]; then
    [[ -n "$tri_tlprod_leg" && "$fixture_name" == "$heavy_fixture_name" &&
      "$layout_mode" == preserve && "$export_probe" == false ]] ||
      fail 'resource observation requires explicit heavy TLPROD without layout/export'
    # Separate resource protocol: three open/OK operations, 30-second baseline and
    # post-operation windows. The fixed capture agent still covers only its first four calls.
    runner_args+=(--jvm-option '-Dturboism.validation.atlasImageShadow.resourceObservation=true')
  fi

  # The Runner's deferred GL gate samples the runtime log once right after launch when no
  # ready marker is configured; the JVM is then typically still inside Proton startup, so an
  # empty marker set turns admission into a race. Wait on the gate's own literal marker: the
  # ready loop only exits once that line exists in the same runtime log the gate reads.
  # This is not a new capability channel and weakens nothing — an INACTIVE or absent marker
  # still fails closed through the bounded ready timeout, and the final gate check is
  # unchanged. Should a future label ever stage a config that legitimately disables
  # mesaGlThread (safeMode/hooks.disabledIds/launcher prefs), this unconditional wait would
  # need review; none of the pinned configs do that today.
  runner_args+=(--jvm-option '-Dturboism.optimization.mesaGlThread=true'
    --jvm-option '-Dturboism.optimization.uniformLocationCache=true'
    --linux-env 'mesa_glthread=true'
    --ready-marker 'TURBOISM_DEFERRED_GL_ERROR_CHECK deferred=ACTIVE')

  # Only the production label/flag contract above admits heavy on 5203. The real
  # scene driver uses the same explicit token and fixed name/hash pair; no generic
  # fixture override is permitted on an ordinary 5203 scene.
  if [[ -n "$tri_tlprod_leg" ]]; then
    runner_args+=(--jvm-option '-Dturboism.validation.atlasImageShadow.tlprodOptIn=TLPROD_EXPLICIT_OPT_IN')
  fi
  if [[ "$tri_fresh_guard_metadata" == 1 ]]; then
    runner_args+=(--jvm-option '-Dturboism.validation.triangulationEdgeGuard=FRESH_EDGE_GUARD_METADATA_V1')
  fi

  atlas_shadow_append_t029_args
  atlas_shadow_append_extra_agent_args
}

atlas_shadow_append_t029_args() {
  # T029-IDENTITY probe admission contract: exactly seven fixed properties — no fixture hash,
  # no test knobs, no generic passthrough. runId is a bounded literal because the task id
  # exceeds the probe's 32-char runId cap. expectCodeSource doubles % so the launch.bat
  # `set` line leaves %20 for the JVM; this value is a first-leg safe-reject candidate —
  # a gate reject or missing files means missing evidence, never a retry.
  if [[ -n "$tri_identity_probe" ]]; then
    runner_args+=(
      --jvm-option '-Dturboism.validation.triIdentity.enabled=true'
      --jvm-option '-Dturboism.validation.triIdentity.phase=t029-identity-01'
      --jvm-option '-Dturboism.validation.triIdentity.runId=t029-id-01'
      --jvm-option '-Dturboism.validation.triIdentity.outputDir={HOME}/tri-identity'
      --jvm-option '-Dturboism.validation.triIdentity.expectClassSha256=87835641dbc03a7a25ff302dd4f7c74eb9c1ac95b1e1f3a1bc987b9cf833fe29'
      --jvm-option '-Dturboism.validation.triIdentity.expectLoader=jdk.internal.loader.ClassLoaders$AppClassLoader'
      --jvm-option '-Dturboism.validation.triIdentity.expectCodeSource=file:/C:/Program%%20Files/Live2D%%20Cubism%%205.3.03/app/lib/Live2D_Cubism.jar'
    )
  fi

  # T029-TRIAB leg contract: nine fixed properties — no fixture hash, no test knobs, no
  # generic passthrough. runId is a bounded literal derived from the leg token (the task id
  # exceeds the 32-char runId cap). expectCodeSource doubles % so the launch.bat `set` line
  # leaves %20 for the JVM — same %%20 contract as the identity probe; the launch chain
  # reduced %% to % on the first leg (verified in the T029-IDENTITY host evidence). mode is
  # the leg token the label declared; captureN pinned to the 4-record bound.
  if [[ -n "$tri_weave_mode" ]]; then
    runner_args+=(
      --jvm-option '-Dturboism.validation.triWeave.enabled=true'
      --jvm-option "-Dturboism.validation.triWeave.mode=$tri_weave_mode"
      --jvm-option '-Dturboism.validation.triWeave.phase=t029-triab'
      --jvm-option "-Dturboism.validation.triWeave.runId=triab-$tri_weave_leg"
      --jvm-option '-Dturboism.validation.triWeave.outputDir={HOME}/tri-weave'
      --jvm-option '-Dturboism.validation.triWeave.expectClassSha256=87835641dbc03a7a25ff302dd4f7c74eb9c1ac95b1e1f3a1bc987b9cf833fe29'
      --jvm-option '-Dturboism.validation.triWeave.expectLoader=jdk.internal.loader.ClassLoaders$AppClassLoader'
      --jvm-option '-Dturboism.validation.triWeave.expectCodeSource=file:/C:/Program%%20Files/Live2D%%20Cubism%%205.3.03/app/lib/Live2D_Cubism.jar'
      --jvm-option '-Dturboism.validation.triWeave.captureN=4'
    )
  fi

  # T029-DWEAVE leg contract: eleven fixed properties in the dmWeave namespace — the
  # candidate weave is pinned on h.c()V (class sha 5aa7031e…, double shape pin inside
  # the agent) while the equivalence witness stays the TriangleList.b() capture with
  # its own independent digest (expectCaptureClassSha256=87835641…). profile is pinned
  # explicitly to dm-official so admission cannot drift into a fixture profile.
  if [[ -n "$tri_dweave_mode" ]]; then
    runner_args+=(
      --jvm-option '-Dturboism.validation.dmWeave.enabled=true'
      --jvm-option "-Dturboism.validation.dmWeave.mode=$tri_dweave_mode"
      --jvm-option '-Dturboism.validation.dmWeave.profile=dm-official'
      --jvm-option '-Dturboism.validation.dmWeave.phase=t029-dweave'
      --jvm-option "-Dturboism.validation.dmWeave.runId=dweave-$tri_dweave_leg"
      --jvm-option '-Dturboism.validation.dmWeave.outputDir={HOME}/dm-weave'
      --jvm-option '-Dturboism.validation.dmWeave.expectClassSha256=5aa7031e3726355fde25d6d4412f0a295a3725cb8e510a3076007f3270445f0d'
      --jvm-option '-Dturboism.validation.dmWeave.expectCaptureClassSha256=87835641dbc03a7a25ff302dd4f7c74eb9c1ac95b1e1f3a1bc987b9cf833fe29'
      --jvm-option '-Dturboism.validation.dmWeave.expectLoader=jdk.internal.loader.ClassLoaders$AppClassLoader'
      --jvm-option '-Dturboism.validation.dmWeave.expectCodeSource=file:/C:/Program%%20Files/Live2D%%20Cubism%%205.3.03/app/lib/Live2D_Cubism.jar'
      --jvm-option '-Dturboism.validation.dmWeave.captureN=4'
    )
  fi

  # T029-TLINDEX leg contract: twelve fixed properties in the tlWeave namespace —
  # the candidate weave is the four-method TriangleList rewrite (class sha
  # 87835641…, the SAME class the b()Lk; capture observes, so expectClassSha256
  # and expectCaptureClassSha256 carry the identical digest). profile is pinned
  # to tl-official; the Bridge helper ships inside the agent jar.
  #
  # T029-TLPROD shares the namespace but inverts the roles: the production
  # transformer weaves first, the aux agent only captures. expectClassSha256
  # therefore tracks what the aux observes at transform time — pristine bytes on
  # -off legs, the deterministic production-patched bytes on -on legs — and the
  # expectCodeSource value follows the per-version install dir.
  #
  # These digests stay because they are the frozen input contract of the external
  # tri-weave-agent.jar: its source is deleted from this repository (see
  # validation/triangulation-tlindex/DESIGN.md), so the wrapper cannot replace its
  # admission gate with a structural check. The whole-JAR pin on that agent remains
  # the outer trust boundary for every leg below.
  tl_expect_class_sha=''
  tl_expect_codesource='file:/C:/Program%%20Files/Live2D%%20Cubism%%205.3.03/app/lib/Live2D_Cubism.jar'
  tl_run_id=''
  if [[ -n "$tri_tlindex_leg" ]]; then
    tl_expect_class_sha=87835641dbc03a7a25ff302dd4f7c74eb9c1ac95b1e1f3a1bc987b9cf833fe29
    tl_run_id="tlindex-$tri_tlindex_leg"
  elif [[ -n "$tri_tlprod_leg" ]]; then
    case "$version" in
    5303)
      tl_pristine_sha=87835641dbc03a7a25ff302dd4f7c74eb9c1ac95b1e1f3a1bc987b9cf833fe29
      tl_patched_sha=f3427cec0e5c0c7d93c8a2cf72351a82a39b635b15682afc291eb3a62dc888f5
      ;;
    5302)
      tl_pristine_sha=87835641dbc03a7a25ff302dd4f7c74eb9c1ac95b1e1f3a1bc987b9cf833fe29
      tl_patched_sha=f3427cec0e5c0c7d93c8a2cf72351a82a39b635b15682afc291eb3a62dc888f5
      tl_expect_codesource='file:/C:/Program%%20Files/Live2D%%20Cubism%%205.3/app/lib/Live2D_Cubism.jar'
      ;;
    5203)
      tl_pristine_sha=b0a11ffc8969e5a8d1266ca01db85dacb75ca4de64e14b9f282ba4c32169d920
      tl_patched_sha=33bea8bc8bf437df71915b17a704a2283946424458b54848cdb8cdea35010cb4
      tl_expect_codesource='file:/C:/Program%%20Files/Live2D%%20Cubism%%205.2/app/lib/Live2D_Cubism.jar'
      ;;
    esac
    tl_expect_class_sha="$tl_pristine_sha"
    [[ "$tri_tlprod_leg" == on* ]] && tl_expect_class_sha="$tl_patched_sha"
    tl_run_id="tlprod-$tri_tlprod_leg"
  fi
  if [[ -n "$tri_tlindex_mode" ]]; then
    runner_args+=(
      --jvm-option '-Dturboism.validation.tlWeave.enabled=true'
      --jvm-option "-Dturboism.validation.tlWeave.mode=$tri_tlindex_mode"
      --jvm-option '-Dturboism.validation.tlWeave.profile=tl-official'
      --jvm-option '-Dturboism.validation.tlWeave.phase=t029-tlindex'
      --jvm-option "-Dturboism.validation.tlWeave.runId=$tl_run_id"
      --jvm-option '-Dturboism.validation.tlWeave.outputDir={HOME}/tl-weave'
      --jvm-option "-Dturboism.validation.tlWeave.expectClassSha256=$tl_expect_class_sha"
      --jvm-option "-Dturboism.validation.tlWeave.expectCaptureClassSha256=$tl_expect_class_sha"
      --jvm-option '-Dturboism.validation.tlWeave.expectLoader=jdk.internal.loader.ClassLoaders$AppClassLoader'
      --jvm-option "-Dturboism.validation.tlWeave.expectCodeSource=$tl_expect_codesource"
      --jvm-option '-Dturboism.validation.tlWeave.captureN=4'
    )
  fi
}

atlas_shadow_append_extra_agent_args() {
  # The 5303 profile pins the whole T039 property contract; the 5203 profile must carry
  # none of it (the driver fails closed if any t039.* leaks through).
  if [[ "$version" == 5303 ]]; then
    runner_args+=(
      --jvm-option '-Dturboism.validation.t039.profile=5303'
      --jvm-option '-Dturboism.validation.t039.runId={TASK_ID}'
      --jvm-option "-Dturboism.validation.t039.sourceBinding=${values[t039SourceBinding]}"
      --jvm-option "-Dturboism.validation.t039.trustedSourcePaths=${values[t039TrustedSourcePath]}"
      --jvm-option "-Dturboism.validation.t039.jarSha256=$official_jar_sha256"
      --jvm-option "-Dturboism.validation.t039.classSha256=${values[t039ClassSha256]}"
      --jvm-option "-Dturboism.validation.t039.shapeSha256=${values[t039ShapeSha256]}"
      --jvm-option "-Dturboism.validation.t039.loaderClass=${values[t039LoaderClass]}"
      --jvm-option "-Dturboism.validation.t039.helperSha256=${values[t039HelperSha256]}"
      --jvm-option "-Dturboism.validation.t039.t038HelperSha256=${values[t039T038HelperSha256]}"
      --jvm-option '-Dturboism.validation.t039.maxEvents=64'
      --jvm-option '-Dturboism.validation.t039.shadowMode=shadow-ready'
      --jvm-option '-Dturboism.validation.t039.shadowOptIn=T039_SHADOW_EXPLICIT_OPT_IN'
    )
  fi

  if [[ -n "$mesh_hash_mode" ]]; then
    runner_args+=(--aux-agent "$mesh_hash_agent:mesh-hash-agent.jar")
    runner_args+=(--jvm-option "-Dturboism.validation.meshHash.mode=$mesh_hash_mode")
    runner_args+=(--jvm-option '-Dturboism.validation.meshHash.optIn=MESH_HASH_EXPLICIT_OPT_IN')
    # No expected class digest is passed: the agent admits the corner-triple class by its
    # reviewed shape, and the whole-JAR pin already decides the artifact identity.
    runner_args+=(--jvm-option '-Dturboism.validation.meshHash.output={HOME}\mesh-hash-evidence.properties')
  fi

  if [[ "$mesh_pref_off" == 1 ]]; then
    runner_args+=(--home-config "$mesh_off_config")
  fi
  if [[ "$atlas_pref_off" == 1 ]]; then
    runner_args+=(--home-config "$atlas_off_config")
  elif [[ "$atlas_reuse_pref_off" == 1 ]]; then
    runner_args+=(--home-config "$reuse_off_config")
  elif [[ -n "$tri_tlprod_home_config" ]]; then
    runner_args+=(--home-config "$tri_tlprod_home_config")
  elif [[ "$tlindex_pref_off" == 1 ]]; then
    runner_args+=(--home-config "$tlindex_off_config")
  fi
  if [[ "$t039_before_main" == 1 ]]; then
    runner_args+=(--aux-agent-before-main t039-shadow-agent.jar)
  fi

  if [[ -n "$timing_agent" ]]; then
    runner_args+=(--aux-agent "$timing_agent:atlas-timing-agent.jar")
    runner_args+=(--jvm-option '-Dturboism.validation.atlasTiming.optIn=ATLAS_TIMING_EXPLICIT_OPT_IN')
    runner_args+=(--jvm-option '-Dturboism.validation.atlasTiming.output={HOME}\atlas-timing')
    # Cache-reuse verdicts are swallowed on the host's late-session stderr; mirror them
    # to a task-home evidence file so sig-skip hits are durable proof.
    runner_args+=(--jvm-option '-Dturboism.atlasCacheReuse.evidenceFile={HOME}\atlas-cache-reuse-verdicts.txt')
  fi
  if [[ -n "$tilepatch_agent" ]]; then
    runner_args+=(--aux-agent "$tilepatch_agent:tile-patch-agent.jar")
    runner_args+=(--jvm-option '-Dturboism.validation.tilePatch.optIn=TILE_PATCH_EXPLICIT_OPT_IN')
    runner_args+=(--jvm-option "-Dturboism.validation.tilePatch.mode=$tilepatch_mode")
    runner_args+=(--jvm-option '-Dturboism.validation.tilePatch.output={HOME}\tile-patch')
  fi

  if [[ "$jfr_enabled" == 1 ]]; then
    runner_args+=(--jvm-option
      "-XX:StartFlightRecording=filename={HOME}\\atlas-profiling.jfr,settings=profile,stackdepth=256,maxsize=512m,dumponexit=true")
  fi
  if [[ -n "$prepare_dir" ]]; then
    runner_args+=(--prepare-dir "$prepare_dir")
  elif [[ "$dry_run" == 1 ]]; then
    runner_args+=(--dry-run)
  fi
}

atlas_shadow_emit_diagnostics() {
  if [[ -n "$mesh_hash_mode" ]]; then
    printf 'meshHashMode=%s\nmeshHashAgentSha256=%s\n' \
      "$mesh_hash_mode" "$mesh_hash_agent_sha256" >&2
  fi
  if [[ "$mesh_pref_off" == 1 ]]; then
    printf 'meshPreference=off\nmeshOffConfigSha256=%s\n' "$mesh_off_config_sha256" >&2
  fi
  if [[ "$atlas_pref_off" == 1 ]]; then
    printf 'atlasPreference=off\natlasOffConfigSha256=%s\n' "$atlas_off_config_sha256" >&2
  elif [[ "$atlas_reuse_pref_off" == 1 ]]; then
    printf 'atlasPreference=tile-bbox-only\natlasReuseOffConfigSha256=%s\n' \
      "$atlas_reuse_off_config_sha256" >&2
  elif [[ -n "$timing_agent" || "$tilepatch_mode" == hashOnly ]]; then
    # Self-describing evidence: a timing/digest run without -atlasoff measured the
    # production-patched kernel (the comparison explicitly opts in). The reviewed shape
    # gate admits the composed body, so no digest override is passed.
    if [[ "$t039_before_main" == 1 ]]; then
      printf 'atlasPreference=explicit-on\nt039BeforeMain=1\n' >&2
    else
      printf 'atlasPreference=explicit-on\n' >&2
    fi
  fi
  if [[ -n "$timing_agent" ]]; then
    printf 'atlasTimingAgentSha256=%s\n' "$timing_agent_sha256" >&2
  fi
  if [[ -n "$tilepatch_agent" ]]; then
    printf 'tilePatchAgentSha256=%s\n' "$tilepatch_agent_sha256" >&2
    printf 'tilePatchMode=%s\n' "$tilepatch_mode" >&2
  fi
  if [[ -n "$tri_weave_mode" ]]; then
    printf 'triWeaveMode=%s\ntriWeaveAgentSha256=%s\ntriWeaveLeg=%s\n' \
      "$tri_weave_mode" "$tri_weave_agent_sha256" "$tri_weave_leg" >&2
  fi
  if [[ -n "$tri_dweave_mode" ]]; then
    printf 'dmWeaveMode=%s\ndmWeaveAgentSha256=%s\ndmWeaveLeg=%s\n' \
      "$tri_dweave_mode" "$tri_weave_agent_sha256" "$tri_dweave_leg" >&2
  fi
  if [[ -n "$tri_tlindex_mode" ]]; then
    printf 'tlWeaveMode=%s\ntlWeaveAgentSha256=%s\ntlWeaveLeg=%s\n' \
      "$tri_tlindex_mode" "$tri_weave_agent_sha256" "${tri_tlindex_leg:-$tri_tlprod_leg}" >&2
    printf 'tlWeaveExpectClassSha256=%s\ntlWeaveExpectCodeSource=%s\n' \
      "$tl_expect_class_sha" "$tl_expect_codesource" >&2
  fi
  if [[ -n "$tri_tlprod_home_config" ]]; then
    printf 'tlindexPreference=explicit-ui\ntlindexHomeConfigSha256=%s\n' "$tri_tlprod_home_config_sha256" >&2
  elif [[ "$tlindex_pref_off" == 1 ]]; then
    printf 'tlindexPreference=off\ntlindexOffConfigSha256=%s\n' "$tlindex_off_config_sha256" >&2
  elif [[ -n "$tri_tlprod_leg" ]]; then
    printf 'tlindexPreference=explicit-on\n' >&2
  fi
}
