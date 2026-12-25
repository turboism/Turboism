# Runtime/bootstrap host mapping inventory

Scope: reviewed runtime/bootstrap host-mapping surfaces (continuously checked by
`scripts/check_reviewed_releases.py`).
This is a maintenance inventory, not a report of incorrect mappings or new host
verification. Owners below are code-owning surfaces, not individual maintainers.
Searches of runtime/bootstrap Java for version branches, reviewed-version helpers,
Target/HostProfile classes and host owner strings were followed by inspection of
consumers and verification authoring. Search hit counts are not defect counts.
Plugins are outside this inventory.

## Version-dependent declaration inventory

Paths in this table are relative to `runtime/src/main/java/dev/turboism/` unless
prefixed with `bootstrap:` (relative to `bootstrap/src/main/java/dev/turboism/bootstrap/`).
Every row is verified by `check_reviewed_releases.py` (`r3_check_host_mapping_inventory`)
to point to an existing source file and not carry a stale `Candidate` classification.

| Owner / declaration location | Declarative source | Consumer | Existing verification | Classification |
| --- | --- | --- | --- | --- |
| `adapter/cubism/optimization/modelupdate/ModelUpdateSkipTarget` | `model-update-targets.json` → `ModelUpdateTargetTable` + `target-classes/model-update-skip.json` | skip bridge/transformer; bootstrap VerifiedModelUpdateSkipInstaller | Target/Bridge/Transformer/Artifact tests; installer tests; independent class pins | **Migrated** |
| `adapter/cubism/optimization/modelupdate/incremental/IncrementalUpdateTarget` | `model-update-targets.json` → `ModelUpdateTargetTable` + `target-classes/incremental-update.json` | incremental bridge/transformer; bootstrap VerifiedIncrementalUpdateInstaller | Bridge/Transformer/Artifact tests; installer tests; independent class pins | **Migrated** |
| `adapter/cubism/profile/ParameterPointContextMenuHostProfile` | `target-classes/parameter-point-context-menu.json` (`TargetClassTable`) | ObjectContextMenuHookContributor / parameter-point context menu transformer | parameter-point context-menu profile/transformer and installer tests; parameter-points records | **Migrated (TargetClassTable)** |
| `adapter/cubism/profile/ObjectContextMenuHostProfile` | `target-classes/object-context-menu.json` (`TargetClassTable`) | VerifiedObjectContextMenuHookInstaller | installer/profile/transformer tests; object-context-menu records | **Migrated (TargetClassTable)** |
| `adapter/cubism/filechooser/FileChooserHistoryHostProfile` | `verification-src/file-chooser-history.json` → `FileChooserHistoryVerificationManifest` + `target-classes/file-chooser-history.json` | file chooser hook/service | `VERIFIED_STATIC` records across all 21 Cubism JARs (`5.0.00`–`5.3.05`); FileChooserHistory profile/service tests | **Migrated (VERIFIED_STATIC + TargetClassTable)** |
| `exportsettings/ExportSettingsHostProfile` | `target-classes/export-settings.json` (`TargetClassTable`) | export-settings hook / operations | export-settings records; profile/installer tests | **Migrated (TargetClassTable)** |
| `adapter/cubism/mesh/MeshMirrorHostProfile` | `target-classes/mesh-mirror.json` (`TargetClassTable`) | mesh mirror admission and bridge | mesh-mirror records, ClassPinTable, hook/profile/installer tests | **Migrated (TargetClassTable)** |
| `adapter/cubism/warpalt/WarpAltMirrorHostProfile` | `target-classes/warp-alt-mirror.json` (`TargetClassTable`) | warp-alt admission and bridge | warp-alt-mirror records, ClassPinTable, profile/transformer tests | **Migrated (TargetClassTable)** |
| `adapter/cubism/performance/PerformanceProbeTargets` | `target-classes/performance-probe.json` (`TargetClassTable`) | VerifiedPerformanceProbeInstaller / FPS installer | performance records, PerformanceProbeMethodTransformerTest and bootstrap profile tests | **Migrated (TargetClassTable)** |
| `adapter/cubism/optimization/atlas/image/AtlasTileBboxTarget` | `target-classes/atlas-tile-bbox.json` (`TargetClassTable`) | AtlasTileBboxPatcher/Transformer | patcher/transformer tests and exact class-byte checks | **Migrated (TargetClassTable)** |
| `adapter/cubism/optimization/atlas/cache/AtlasCacheReuseTarget` | single stable `CTextureAtlas` constant shared across all reviewed builds | AtlasCacheReusePatcher/Transformer | patcher/transformer/delegate tests | **Stable constant** |
| `adapter/cubism/optimization/glerror/GlGetErrorElisionTarget` | `target-classes/gl-get-error-elision.json` (`TargetClassTable`) | GL error bridge/transformer | target/transformer/admission tests; ClassPinTable | **Migrated (TargetClassTable)** |
| `adapter/cubism/optimization/uploadelision/SkippedFrameUploadElisionTarget` | `target-classes/skipped-frame-upload-elision.json` (`TargetClassTable`) | upload-elision transformer/installer | transformer/admission tests; ClassPinTable | **Migrated (TargetClassTable)** |
| `adapter/cubism/optimization/uniform/UniformLocationLifecycleTransformer.Role` | `target-classes/uniform-location-lifecycle.json` (`TargetClassTable`) | uniform location installer | call-site/lifecycle transformer and installer tests; pins | **Migrated (TargetClassTable)** |
| `adapter/cubism/optimization/startup/StartupSuppressionProfile` | `target-classes/startup-suppression.json` (`TargetClassTable`) + `StartupSuppressionVerificationManifest` | startup suppression installer/transformer | startup-suppression records, class pins, profile/transformer tests | **Migrated (TargetClassTable)** |
| `adapter/ui/OffCanvasBackgroundHostAccess` | `CubismVersionAdapter` (`VersionFacts` JSON tables) | off-canvas background service | OffCanvasBackgroundHostAccessTest; exact artifact and reflective shape checks | **Migrated (CubismVersionAdapter)** |
| `ui/filter/DeformerNodeSourceProfile` | `VerifiedMemberResolver` (`cubism.ui-control-appearance.part.node-source`) | deformer tree filter | ui-control-appearance records and filter/accessor tests | **Migrated (VerifiedMemberResolver)** |

## Generated and stable counterexamples

| Owner / surface | Authority and consumers | Verification / classification |
| --- | --- | --- |
| ReviewedHostArtifacts, ReviewedReleaseTable, ReviewedVersions helpers | `reviewed-releases.json` → `generate_reviewed_releases.py` (including `isReviewedJogl` / `reviewedJoglArtifacts`); runtime/bootstrap admission and version queries | **Already generated**; `checkReviewedReleases`. Set-based JOGL admission replaces hardcoded JOGL constant checks |
| `mapping/verification/*VerificationManifest`, `selector/*Contract`, `ProtectedExportCapabilities`, `ValidationLanesVerificationManifest` | `verification-src` → materialized records + `verification-sources/families/*.json`; `VerifiedMemberResolver`, `VerifiedProtectedExportHostOperations`, `EditorModelRuntimeScope`, and adapter consumers | **Already generated**; `checkVerificationSources`, record hash/alias/capability validation |
| ClassPinTable users (including both model-update Targets) | existing `adapter/cubism/class-pins/*.json`; `generate_class_pins.py` consumes reviewed JARs | **Resource-backed** class summaries; not Java symbol tables. Existing generators reused unchanged |
| Core public API catalog / selector contract | core-api observed inventories and policies; CorePublicApiProviderFactory | **Already generated**; core API policy/inventory/member and selector checks |
| ModelingToolHostProfile / MeshToolSessionHostProfile | generated selector contracts and verified resolver selectors | **Already record-backed**, not hand-written per-version host maps |
| ProjectLifecycleHostProfile / PhysicsEditorHostProfile / SceneTableHostProfile | Java common selectors with reviewed guard | **Stable selector constants**; lifecycle/physics/scene-table profile and installer tests. No per-version owner table found |
| InputPathElisionTarget / CanvasCompositeElisionTarget / DeferredGlErrorCheckTarget | stable Java symbol tuples; reviewed artifact enumeration derived | **Stable constants**; transformer/admission tests and existing pins. Do not migrate just because strings mention host classes |
| RedundantStateElisionTarget, AsyncReadbackTarget, TextureUploadPreparationTarget | fixed JOGL contracts and `ReviewedHostArtifacts.isReviewedJogl(...)` set-based admission | **Stable constants / generated JOGL set**; state-elision, readback, and texture-upload tests |
| NativeLabelColorTarget | palette + object identity | **Not a host symbol mapping** |
| EditorModelStatisticsAccess, VerifiedProtectedExportHostOperations | capability/feature gates backed by `ProtectedExportCapabilities` and verified aliases | **Declarative capability gates**, generated from `protected-export.json` and reviewed records |
| CoreRuntimeMetadata / OwnedMocRuntime / CubismEditorReleaseDetector | Core/runtime identity and version parsing or admission policy | **Identity / policy**, not an obfuscated hook mapping candidate |

Other stable host strings in bridge implementations and generated contracts do
not imply a version declaration to migrate. This inventory does not claim that
all runtime reflection strings have become record-backed.

## Model-update authoring and schema

The explicit extension is `scripts/verification-sources/model-update-targets.json`
(format `turboism.model-update-targets/v1`), consumed by the existing
`generate_verification_sources.py` invocation. It emits only
`dev.turboism.mapping.verification.ModelUpdateTargetTable`, a typed data table
consumed by both adapters; the family-template package restriction remains intact.
No additional generator task, version registry or class-pin pipeline is introduced.
The existing verification records contain no corresponding model-update selector
rows; this schema fills that gap rather than copying another record's fields.

- `targets`: exact `{version, profile}` references, exactly one for every
  full-runtime reviewed release. No ranges, automatic propagation or neighboring
  obfuscated-name inference. Output order comes from reviewed-releases.json;
  artifact digest constants are referenced, never copied.
- `profiles`: named objects with exactly `updater`, `updateContext`, `contextParam`
  (JVM internal class names), `developSetting`, `appearanceSetting` (binary class
  names), and the boolean fields `conflictPolygonFlag`, `extendedUpdateContext`,
  `appearanceAuxSettings`. Each shared updater/context is authoritative here for
  both slices. The descriptor uses the same context references; each slice still
  loads its own ClassPinTable and verifies its own bytecode/dependency contracts.
- `entryDescriptor`: common JVM method shape with exactly one placeholder each
  for `${updateContext}`, `${contextParam}`, `${conflictPolygonFlag}`. The last
  becomes `Z` or empty. Expanded descriptors must be valid JVM method descriptors.
- Unknown fields/references/versions, absent/duplicate/conflicting target entries,
  duplicate JSON keys, invalid class names/descriptors/flags, unused profiles, and
  references absent from the existing per-slice class pins fail generation.

Java retains dependency construction, version-dependent dependency/descriptor
behavior, class pins, VERIFIED/COMPATIBLE admission, shape checks and fail-closed
installers. Shared declaration data is not shared evidence of authorization.
The generator also rejects reintroduced version constants, obfuscated declaration
literals or constructors bypassing generated rows in the migrated adapters; its
ordinary generated-source gate rejects a checked-in shadow ModelUpdateTargetTable.
All authoring, release registry, pin resources and imported loader scripts are
Gradle inputs for generation/checking; output is deterministic and cacheable.

## Adding a reviewed release

1. Review the exact artifact, update reviewed-releases.json and run
   `python3 scripts/generate_reviewed_releases.py` as usual.
2. Update the existing model-update-skip and incremental-update pins through
   `scripts/generate_class_pins.py` using that artifact. Review each feature's
   bytecode shape and dependencies independently; do not declare support from a
   matching version number or a neighboring owner's spelling.
3. Add one exact target reference in model-update-targets.json. Reuse a profile
   only after verifying all fields; otherwise add a reviewed profile. Unchanged
   shared symbols need no edits to either adapter. If existing dependency behavior
   is insufficient, review the Java behavior explicitly instead of expanding schema
   into a behavior template.
4. Run `./gradlew checkReviewedReleases checkVerificationSources`,
   `python3 scripts/test/test_ci_coverage.py`, and the model-update/runtime and
   bootstrap installer tests. The normal runtime compile generates the table.
   Run the CONTRIBUTING gates appropriate to final acceptance.
5. Keep the old baseline immutable. For genuinely added support, add separately
   reviewed expected output and tests; do not regenerate expectations from the new
   generator. Run configured artifact tests and report executed and skipped versions
   separately, then select real-host checks according to CONTRIBUTING.

## Target invariant verification

`ModelUpdateSkipTargetTest.incrementalTargetsExposeWellFormedDescriptorsAndLineScopedSignatures`
and `ModelUpdateSkipTargetTest.generatedQueriesPreserveOrderIdentityAndUnknownVersionRejection`
verify that every reviewed release in `ReviewedHostArtifacts.all()` exposes
well-formed descriptors, line-scoped signatures, distinct dependencies, and
ordered lookups in `ModelUpdateSkipTarget` and `IncrementalUpdateTarget`. The
historical pre-migration text snapshot was retired after migration equivalence
was established.
