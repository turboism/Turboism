# Runtime/bootstrap host mapping inventory

Scope: reviewed source synchronized with `compatibility/cubism/reviewed-releases.json`
and verified continuously by `scripts/check_reviewed_releases.py` (`inventory_check`).
This is a maintenance inventory, not a report of incorrect mappings or new host
verification. Owners below are code-owning surfaces, not individual maintainers.
Searches of runtime/bootstrap Java for version branches, reviewed-version helpers,
Target/HostProfile classes and host owner strings were followed by inspection of
consumers and verification authoring. Search hit counts are not defect counts.
Plugins are outside this inventory.

## Version-dependent host mapping surfaces

Paths in this table are relative to `runtime/src/main/java/dev/turboism/` unless
prefixed with `bootstrap:` (relative to `bootstrap/src/main/java/dev/turboism/bootstrap/`).
All 17 historical version-dependent surfaces have been migrated out of hand-written
Java version switches into declarative tables, verified manifests, or shape-checked
contracts.

| Owner / declaration location | Current authoritative source | Consumer | Existing verification | Classification |
| --- | --- | --- | --- | --- |
| `adapter/cubism/optimization/modelupdate/ModelUpdateSkipTarget` | `scripts/verification-sources/model-update-targets.json` → `ModelUpdateTargetTable` + `TargetClassTable` | skip bridge/transformer; bootstrap VerifiedModelUpdateSkipInstaller | Target/Bridge/Transformer/Artifact tests; installer tests; independent class pins | **Migrated** (`ModelUpdateTargetTable`) |
| `adapter/cubism/optimization/modelupdate/incremental/IncrementalUpdateTarget` | `scripts/verification-sources/model-update-targets.json` → `ModelUpdateTargetTable` + `TargetClassTable` | incremental bridge/transformer; bootstrap VerifiedIncrementalUpdateInstaller | Bridge/Transformer/Artifact tests; installer tests; independent class pins | **Migrated** (`ModelUpdateTargetTable`) |
| `adapter/cubism/profile/ParameterPointContextMenuHostProfile` | `target-classes/parameter-point-context-menu.json` via `TargetClassTable` (relocated from `bootstrap:`) | ObjectContextMenuHookContributor / parameter-point context menu transformer | parameter-point context-menu profile/transformer and installer tests; parameter-points records | **Migrated** (`TargetClassTable`) |
| `adapter/cubism/profile/ObjectContextMenuHostProfile` | `target-classes/object-context-menu.json` via `TargetClassTable` + `host-symbols.json` (`turboism.host-table/v3` index composing `host-symbols/*.json` domain shards) (relocated from `bootstrap:`) | VerifiedObjectContextMenuHookInstaller | installer/profile/transformer tests; object-context-menu records | **Migrated** (`TargetClassTable`) |
| `adapter/cubism/filechooser/FileChooserHistoryHostProfile` | `FileChooserHistoryVerificationManifest` (`VERIFIED_STATIC`, 21 releases) + `target-classes/file-chooser-history.json` | file chooser hook/service | FileChooserHistory profile/service tests; `file-chooser-history` verified records across 5.0.00–5.3.05 | **Migrated** (`FileChooserHistoryVerificationManifest` + `TargetClassTable`) |
| `exportsettings/host/ExportSettingsHostProfile` | `target-classes/export-settings.json` via `TargetClassTable` + `host-symbols.json` (`turboism.host-table/v3` index composing `host-symbols/*.json` domain shards) | export-settings hook / operations | export-settings records; profile/installer tests | **Migrated** (`TargetClassTable`) |
| `adapter/cubism/mesh/MeshMirrorHostProfile` | `target-classes/mesh-mirror.json` (`turboism.host-table/v3`, reusing `base-tables/*.json` via `includes`) via `TargetClassTable` + `host-symbols.json` (`host-symbols/*.json` shards) | mesh mirror admission and bridge | mesh-mirror records, ClassPinTable, hook/profile/installer tests | **Migrated** (`TargetClassTable`) |
| `adapter/cubism/warpalt/WarpAltMirrorHostProfile` | `target-classes/warp-alt-mirror.json` (`turboism.host-table/v3`, reusing `base-tables/*.json` via `includes`) via `TargetClassTable` + `host-symbols.json` (`host-symbols/*.json` shards) | warp-alt admission and bridge | warp-alt-mirror records, ClassPinTable, profile/transformer tests | **Migrated** (`TargetClassTable`) |
| `adapter/cubism/performance/PerformanceProbeTargets` | `target-classes/performance-probe.json` via `TargetClassTable` | VerifiedPerformanceProbeInstaller / FPS installer | performance records, PerformanceProbeMethodTransformerTest and bootstrap profile tests | **Migrated** (`TargetClassTable`) |
| `adapter/cubism/optimization/atlas/image/AtlasTileBboxTarget` | `target-classes/atlas-tile-bbox.json` via `TargetClassTable` | AtlasTileBboxPatcher/Transformer | patcher/transformer tests and exact class-byte checks | **Migrated** (`TargetClassTable`) |
| `adapter/cubism/optimization/atlas/cache/AtlasCacheReuseTarget` | single shared atlas class contract across all reviewed builds | AtlasCacheReusePatcher/Transformer | patcher/transformer/delegate tests | **Stable** (no per-version table) |
| `adapter/cubism/optimization/glerror/GlGetErrorElisionTarget` | `target-classes/gl-error-elision.json` via `TargetClassTable` | GL error bridge/transformer | target/transformer/admission tests; ClassPinTable | **Migrated** (`TargetClassTable`) |
| `adapter/cubism/optimization/uploadelision/SkippedFrameUploadElisionTarget` | `target-classes/skipped-frame-upload-elision.json` via `TargetClassTable` | upload-elision transformer/installer | transformer/admission tests; ClassPinTable | **Migrated** (`TargetClassTable`) |
| `adapter/cubism/optimization/uniform/UniformLocationLifecycleTransformer.Role` | `target-classes/uniform-location-lifecycle.json` via `TargetClassTable` | uniform location installer | call-site/lifecycle transformer and installer tests; pins | **Migrated** (`TargetClassTable`) |
| `adapter/cubism/optimization/startup/StartupSuppressionProfile` | `target-classes/startup-suppression.json` via `TargetClassTable` + `StartupSuppressionVerificationManifest` | startup suppression installer/transformer | startup-suppression records, class pins, profile/transformer tests | **Migrated** (`TargetClassTable`) |
| `adapter/ui/OffCanvasBackgroundHostAccess` | reflective shape inspection on live appearance class | off-canvas background service | OffCanvasBackgroundHostAccessTest; exact artifact and reflective shape checks | **Stable** (reflective shape check, no version map) |
| `ui/filter/DeformerNodeSourceProfile` | `ui-control-appearance` verified records | deformer tree filter | ui-control-appearance records and filter/accessor tests | **Migrated** (record-backed) |

## Generated and stable counterexamples

| Owner / surface | Authority and consumers | Verification / classification |
| --- | --- | --- |
| ReviewedHostArtifacts, ReviewedReleaseTable, ReviewedVersions helpers | `reviewed-releases.json` → generate_reviewed_releases.py (including `isReviewedJogl` / `reviewedJoglArtifacts`); runtime/bootstrap admission and version queries | **Already generated**; checkReviewedReleases |
| `mapping/verification/*VerificationManifest`, `selector/*Contract` | verification-src → materialized records + verification-source families/templates (including `FileChooserHistoryVerificationManifest` and `ValidationLaneVerificationManifest`); VerifiedMemberResolver and adapter consumers | **Already generated**; checkVerificationSources, record hash/alias/capability validation |
| ClassPinTable users (including both model-update Targets) | existing `adapter/cubism/class-pins/*.json`; generate_class_pins.py consumes reviewed JARs | **Resource-backed** class summaries; not Java symbol tables. Existing generators reused unchanged |
| Core public API catalog / selector contract | core-api observed inventories and policies; CorePublicApiProviderFactory | **Already generated**; core API policy/inventory/member and selector checks |
| ModelingToolHostProfile / MeshToolSessionHostProfile | generated selector contracts and verified resolver selectors | **Already record-backed**, not hand-written per-version host maps |
| ProjectLifecycleHostProfile / PhysicsEditorHostProfile / SceneTableHostProfile | Java common selectors with reviewed guard | **Stable selector constants**; lifecycle/physics/scene-table profile and installer tests. No per-version owner table found |
| InputPathElisionTarget / CanvasCompositeElisionTarget / DeferredGlErrorCheckTarget | stable Java symbol tuples; reviewed artifact enumeration derived | **Stable constants**; transformer/admission tests and existing pins. Do not migrate just because strings mention host classes |
| RedundantStateElisionTarget, AsyncReadbackTarget, TextureUploadPreparationTarget | fixed JOGL contracts and set-based `ReviewedHostArtifacts.isReviewedJogl` admission | **Stable constants / generated JOGL set**; state-elision, readback, and texture-upload tests |
| NativeLabelColorTarget | palette + object identity | **Not a host symbol mapping** |
| EditorModelStatisticsAccess, VerifiedProtectedExportHostOperations | capability/alias-derived feature decisions using `ProtectedExportVerificationManifest` and verified aliases (zero hardcoded `CUBISM_5_*` gates) | **Behavior / capability gates**, dynamically derived from verified alias rosters |
| EditorModelRuntimeScope | `ValidationLaneVerificationManifest.admitsRuntimeScope` derived from `scripts/verification-sources/families/validation-lanes.json` | **Declarative validation scope**, not a hardcoded version check |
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

## Host-table v3 composition (`host-symbols/` and `base-tables/`)

`runtime/src/main/resources/dev/turboism/mapping/host-symbols.json` is a thin
`turboism.host-table/v3` index that composes 17 domain shards under
`dev/turboism/mapping/host-symbols/*.json` via `includes`. Shared target-class
foundations live in `dev/turboism/mapping/base-tables/*.json` (22 shared base
tables) and are composed into `dev/turboism/adapter/cubism/target-classes/*.json`
via `includes` (currently 37 of 81 target-class tables use `turboism.host-table/v3`,
while the remaining 44 stay on `turboism.host-table/v2`). Both formats are parsed
by `HostTableDocumentParser` and validated by `HostTableValidator` /
`HostTableIncludeValidator`.

When adding or updating Cubism version mappings, edit the owning
`dev/turboism/mapping/host-symbols/*.json` domain shard or
`dev/turboism/mapping/base-tables/*.json` shared base table rather than writing
symbols back into the top-level `host-symbols.json` index.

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
