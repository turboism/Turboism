# Module contracts

A contract is written **before** a boundary is enforced or a package is moved. It
answers who owns the code, what it may depend on, what it promises, and how a
regression is caught. Contracts for `:runtime` internals are recorded here; SDK
surface contracts stay in `sdk/api-contracts/` and the SDK ABI gates.

## Template

```markdown
### <boundary name>

- **Owner**: who reviews changes across this boundary.
- **Purpose**: one sentence; what the code is responsible for and is not.
- **Allowed dependencies**: compile, runtime and test edges, by package/module.
- **Forbidden**: directions or imports that must fail review.
- **Public API**: the types other packages may use; everything else is internal.
- **Threading / IO**: which thread owns the state, what blocks, what is async.
- **Tests**: where the behaviour is pinned, including failure paths.
- **Backward compatibility**: on-disk format, plugin lifecycle or ABI obligations.
- **Enforcement**: the gate that fails when the contract is violated.
```

## `:runtime` kernel ↔ kernel report

- **Owner**: kernel runtime maintainers (see `.github/CODEOWNERS`).
- **Purpose**: `dev.turboism.kernel.report` renders neutral documents
  (capability/warning/verification/config reports) from evidence it is given. It
  does not read runtime state, plugin state or the host.
- **Allowed dependencies**: `report` may depend on `adapter.host`, `failure`,
  `i18n`, `mapping.verification` and the SDK. `kernel` may depend on `report`.
- **Forbidden**: `report` importing anything from `dev.turboism.kernel`
  (including nested `LocalPluginRuntime` types), and any `report` type reading
  files or runtime state on its own initiative.
- **Public API**: `KernelReportSnapshotFactory`, `KernelReportType`,
  `KernelReportDocuments`, `KernelReportWriter`, the validators. Consumers pass
  runtime evidence in.
- **Threading / IO**: documents are built on the calling thread; `report` writes
  only through `KernelReportWriter` and never schedules work.
- **Tests**: `runtime/src/test/java/dev/turboism/kernel/report/*` for the
  document contract; `KernelCapabilityCatalogRegistryTest` pins the canonical
  capability closure (65 entries) next to the factory it validates.
- **Backward compatibility**: report documents are a closed set consumed by the
  runtime agent; adding a document type is a reviewed change.
- **Enforcement**: `checkDependencyInventory` (no cycle), the runtime package
  rules, and the `kernel/report/` → `kernel/` `runtimeSubPackageRules` entry in
  `gradle/module-boundaries.gradle.kts`.

**What changed (pilot, #70 step 3a)**: `KernelReportSnapshotFactory` read
`LocalPluginRuntime` state directly, which made `report` depend on `kernel`.
The factory is the bridge between runtime evidence and report documents, so it
moved to `dev.turboism.kernel`; `KernelReportDocuments` gained a public
`json()` accessor so the factory keeps the shared deterministic mapper instead of
the package-private field. `KernelCapabilityCatalogRegistryTest` moved with it,
because it calls the factory's package-private `canonicalCapabilityIds()`.

## `:runtime` adapter ↔ adapter host

- **Owner**: host adapter maintainers (see `.github/CODEOWNERS`).
- **Purpose**: `dev.turboism.adapter` holds the host adapter SPI and the
  composition types (`RuntimeHostAdapters`, `HostVerificationEvidence`).
  `dev.turboism.adapter.host` implements the SPI against a verified host session.
- **Allowed dependencies**: `adapter.host` may depend on `adapter`;
  `adapter` must not depend on `adapter.host`.
- **Forbidden**: any `dev.turboism.adapter` type importing a `adapter.host` type,
  and any adapter type reaching into `shell`, `preview`, `distribution` or
  `bootstrap` (already enforced for the whole `adapter` layer).
- **Public API**: `RuntimeHostAdapters`, `HostVerificationEvidence` (+ nested
  `Slice`), `VerifiedRuntimeHostAdaptersFactory`, `HostSession`.
- **Threading / IO**: adapters are created on the host thread and are not
  thread-safe; verification evidence is immutable and safe to hand across threads.
- **Tests**: `runtime/src/test/java/dev/turboism/adapter/**` — the factory tests
  keep exercising the composition helpers, which stay package-private.
- **Backward compatibility**: the SPI is consumed by first-party plugins through
  `core-contract`; moving or renaming types here is a reviewed change and must
  keep the compiled-class gates green.
- **Enforcement**: `checkDependencyInventory`, the `adapter` rules and the
  `adapter/` (excluding `adapter/host/`) → `adapter/host/` `runtimeSubPackageRules`
  entry in `gradle/module-boundaries.gradle.kts`, and the ASM dependency model.

**What changed (pilot, #70 step 3a)**: `VerifiedRuntimeHostAdaptersFactory` (in
`adapter`) consumed `HostVerificationEvidence` from `adapter.host`, closing the
cycle. The evidence record is shared input between the two packages, so it moved
to `dev.turboism.adapter` — the lower package — and `adapter.host` now imports it
downward. The factory stayed where it is: it composes package-private
`RuntimeHostAdapters` helpers, and widening those to `public` would have been a
larger surface change than moving one data record.

## `:runtime` runtime.log ↔ core

- **Owner**: runtime infrastructure maintainers (see `.github/CODEOWNERS`).
- **Purpose**: `dev.turboism.runtime.log` is infrastructure: diagnostics counters
  and, before this change, the Cubism log-stream host. Infrastructure sits **below**
  the framework core and never depends on it.
- **Allowed dependencies**: `core.*` may depend on `runtime.log`;
  `runtime.log` may depend only on the JDK, `core.reflect` and the SDK.
- **Forbidden**: any import in `dev.turboism.runtime.log` of
  `dev.turboism.core.*` (except `core.reflect`), and any plugin-facing log
  adapter living here.
- **Public API**: `RuntimeDiagnostics`. The Cubism log service is an adapter, not
  infrastructure.
- **Threading / IO**: `RuntimeDiagnostics` is lock-free and safe from any thread;
  it never writes files.
- **Tests**: `runtime/src/test/java/dev/turboism/runtime/log/**` for the counters;
  the adapter's tests live with the adapter.
- **Backward compatibility**: none on disk; the class name was internal.
- **Enforcement**: `checkDependencyInventory` plus the layering rules in
  `gradle/module-boundaries.gradle.kts`.

**What changed (`#70` step 3b)**: `CubismLogServiceHost` — a Cubism host adapter
that reflects into the Log4j2 context and needs the event broker, the scheduler
and the work executor — lived under `runtime.log` and imported four `core.*`
packages. It moved to `dev.turboism.adapter.cubism.service.log`, matching
`CubismClipMaskServiceImpl` and the other `adapter.cubism.service.*` adapters.
`runtime.log` now only exposes `RuntimeDiagnostics` and imports nothing upward.

## `:runtime` scheduler ↔ executors (core.runtime.contract)

- **Owner**: runtime infrastructure maintainers (see `.github/CODEOWNERS`).
- **Purpose**: `dev.turboism.core.runtime.contract` holds the types shared by the
  scheduler and the executor implementations: `PluginTask` (one submitted task)
  and `RuntimeCancellationToken` (the cancellation handle a task runs under). It
  depends on nothing above it — only the JDK and the SDK cancellation API.
- **Allowed dependencies**: `core.runtime` may depend on `contract` and on the
  executor package (`core.runtime.work`); the executors may depend on `contract`;
  `contract` depends on neither.
- **Forbidden**: imports from `contract` into `core.runtime` or `work`; and any
  executor importing `core.runtime` directly.
- **Public API**: `PluginTask`, `RuntimeCancellationToken`.
- **Threading / IO**: `PluginTask` is an immutable record; the token is
  thread-safe and cancellation is observable from any thread.
- **Tests**: `runtime/src/test/java/dev/turboism/core/runtime/**` covers the
  budget policy and cancellation semantics; the executors' tests stay with their
  packages.
- **Backward compatibility**: none on disk; `PluginTask` is internal to
  `:runtime` and reaches plugins only through `core-contract` types.
- **Enforcement**: `checkDependencyInventory`, the `core` rules, and the
  `core/runtime/contract/` and `core/runtime/work/` `runtimeSubPackageRules`
  entries in `gradle/module-boundaries.gradle.kts`.

**What changed (`#70` step 3c)**: `RuntimeScheduler` composes the executor set
while the executors consumed `PluginTask` and `RuntimeCancellationToken` from
`core.runtime`, closing a 3-package cycle. Both types moved into the new
`dev.turboism.core.runtime.contract` package below both sides — 67 files
reference `PluginTask`, so this was an ast-grep codemod over imports, not a
hand-edited move. No production logic changed.

## `:runtime` hostread ↔ adapter.cubism

- **Owner**: host-read and Cubism adapter maintainers (see `.github/CODEOWNERS`).
- **Purpose**: `dev.turboism.hostread` is the **port** side of async host reads:
  request/result types, the async service and the executor lane. It never knows
  which adapter answers. `dev.turboism.adapter.cubism` implements the port.
- **Allowed dependencies**: `adapter.cubism` (and every adapter) may depend on
  `hostread`; `hostread` depends only on the SDK, `permissions`, `failure` and
  `diagnostics.SafeModeDiagnostic`-free primitives.
- **Forbidden**: any `dev.turboism.hostread` import of `dev.turboism.adapter.*`.
- **Public API**: `ProjectWorkspaceHostReadSource`, `ProjectWorkspaceHostReadResult`,
  `RuntimeAsyncHostReadService`; the adapter-side bridge is
  `ProjectWorkspaceReadSources.from(ProjectWorkspaceAdapter)`.
- **Threading / IO**: reads run on the shared host-read lane, never on the caller
  thread; results are immutable.
- **Tests**: `runtime/src/test/java/dev/turboism/hostread/**` for the service and
  lane; `ProjectWorkspaceReadSourcesTest` for the adapter bridge.
- **Backward compatibility**: SDK-facing types live under `sdk.hostread`; the
  runtime port is internal.
- **Enforcement**: `checkDependencyInventory` plus the module-boundary rules.

**What changed (`#70` step 3d)**: `ProjectWorkspaceHostReadSource.from(adapter)`
lived in the port package and imported `ProjectWorkspaceAdapter` and
`SafeModeDiagnostic`, so the port depended on an implementation. The bridge moved
to `adapter.cubism.ProjectWorkspaceReadSources` and its test moved with it.
`CubismReadPermissionGate` moved from `adapter.cubism.service.read` up into
`adapter.cubism`, because the facade used it and the read service implements it —
the remaining direction (composed service → adapter primitives) is the valid one.
`hostread` now imports no adapter package at all.

## `:runtime` editor / edit / editor.history / editor.transaction

- **Owner**: editor adapter maintainers (see `.github/CODEOWNERS`).
- **Purpose**: `adapter.cubism.editor` wraps the Editor-backed accessors,
  `adapter.cubism.edit` owns edit sessions, `adapter.cubism.editor.transaction`
  owns authoring transactions and `adapter.cubism.editor.history` captures undo
  history. `adapter.cubism.editor.host` holds the host-thread primitives all of
  them run on.
- **Layering (low to high)**: `editor.host` → `editor.transaction` →
  `editor.history` → `edit` → `editor`.
- **Allowed dependencies**: `edit` and `editor` may depend on `history` and
  `transaction`; `history` may depend on `transaction`; everything may depend on
  `editor.host`. `transaction` depends on none of the others' implementations.
- **Forbidden**: `transaction` importing `editor`, `edit` or `editor.history`;
  `editor.host` importing anything above it (it depends only on `ui.host` and Swing).
- **Public API**: `EditorHostThread` (host-thread primitives),
  `EditorAuthoringTransactionCoordinator`, `VerifiedEditorAuthoringTransactionHost`,
  `AuthoringHistoryPort` (what a transaction needs from the recorder),
  `EditorHistoryPort` (the recorder side of that port).
- **Threading / IO**: every authoring write asserts it runs on the host thread
  through `EditorHostThread`; the history port is called on that same thread.
- **Tests**: `runtime/src/test/java/dev/turboism/adapter/cubism/{edit,editor}/**`.
- **Backward compatibility**: internal to `:runtime`; plugins never see these
  types.
- **Enforcement**: `checkDependencyInventory`, the `adapter` rules, and the
  `adapter/cubism/editor/host/` and `adapter/cubism/editor/transaction/`
  `runtimeSubPackageRules` entries in `gradle/module-boundaries.gradle.kts`.

**What changed (`#70` step 3e)**: `EditorHostThread` moved from
`adapter.cubism.editor` into the new `adapter.cubism.editor.host` package, so the
transaction package stopped depending on the editor package for it. The history
coupling was inverted instead of moved: `VerifiedEditorAuthoringTransactionHost`
now takes an `AuthoringHistoryPort` and no longer imports
`EditorHistorySnapshotProvider` or `EditorHistoryMetadataRegistry`;
`EditorHistoryPort` in the history package implements that port and is supplied
by the two editor call sites. Leaf-package cycles went from 2 to 1.

## `:runtime` UI surfaces and selector contracts

- **Owner**: UI surface and host-verification maintainers (see `.github/CODEOWNERS`).
- **Purpose**: `ui.host` holds toolkit-level host primitives (EDT dispatch, families,
  snapshots, palette host layout); `ui.contribution` holds the descriptor/authority
  vocabulary every surface shares; `ui.filter`, `ui.mesh`, `ui.palette` and
  `ui.toolbar` are surfaces. `mapping.verification` owns host-artifact verification,
  and `mapping.selector` owns the per-slice selector contracts (ids,
  aliases, supported versions) as a pure leaf.
- **Allowed dependencies**: surfaces may depend on `ui.host`, `ui.contribution` and
  on adapter primitives; adapter packages may depend on `ui.contribution` and
  `mapping.verification*`; `mapping.selector` depends on the SDK and
  `internal.ReviewedVersions` only.
- **Forbidden**: `mapping.selector` importing anything above it
  (notably `VerifiedMemberResolver` — that is why the admission checks live in
  `mapping.verification.SelectorAdmission`); `ui.palette` being reachable from
  `ui.filter`/`ui.toolbar` for a shared record; `adapter.*` importing `ui.mesh`.
- **Public API**: `LogPaletteHostStructure`, `MeshToolbarContributionDescriptor`,
  `MeshToolbarSliderContributionDescriptor`, `SelectorAdmission`, and the selector
  contracts themselves.
- **Threading / IO**: `LogPaletteHostStructure` builds Swing components and is
  host-thread only; the selector contracts are immutable data.
- **Tests**: `runtime/src/test/java/dev/turboism/ui/**`,
  `runtime/src/test/java/dev/turboism/mapping/**`.
- **Backward compatibility**: selector contracts feed the compatibility matrix
  (`build/generated/compatibility/cubism/compatibility-matrix.json`) and the
  verification manifest, both materialized from reviewed sources during the build.
- **Enforcement**: `checkDependencyInventory`, the `mapping`/`adapter`/`ui` rules
  and the `mapping/selector/`, `ui/filter/`, `ui/toolbar/`, and `adapter/` →
  `ui/mesh/` `runtimeSubPackageRules` entries in `gradle/module-boundaries.gradle.kts`
  (both `runtimePackageWaivers` and `runtimeSubPackageWaivers` are empty — zero
  waivers — now that `MeshToolToolbarCoordinator` lives in `ui.contribution`), and
  the compatibility-matrix freshness gate.

**What changed (`#70` step 3f)**: the 8-package cluster was broken by moving shared
vocabulary down instead of inventing new seams — `LogPaletteHostStructure` to
`ui.host`, the two mesh toolbar descriptors to `ui.contribution`, and the mesh/
modeling selector contracts to `mapping.selector`, deleting the last
module-boundary waiver. The contracts' resolver-dependent `authorizes(...)` helpers
became `SelectorAdmission`, because leaving them in the contract classes was the one
edge that made the selector package depend on the resolver. Leaf-package cycles:
1 → **0**.

## `:runtime` core ↔ plugin service wiring (kernel.context)

- **Owner**: runtime kernel maintainers (see `.github/CODEOWNERS`).
- **Purpose**: `dev.turboism.kernel.context` owns the plugin service wiring: it
  assembles one `PluginContext` from adapter, UI and feature services, and it
  selects which capability bundle a descriptor admits. `dev.turboism.core` owns
  the framework contracts those services implement, and it never assembles them.
- **Allowed dependencies**: `kernel.context` may depend on `adapter`, `ui`,
  `hook`, the feature implementations and `core`. `core` may depend only on the
  JDK, the SDK, `runtime`, `internal`, `permissions` and its own sub-packages.
- **Forbidden**: any import in `dev.turboism.core.*` of `dev.turboism.adapter`,
  `dev.turboism.hook`, `dev.turboism.ui`, a feature package (`config`, `task`,
  `psd`, etc.) or a composition layer (`shell`, `kernel`, `distribution`,
  `pluginmanagement`, `bootstrap`).
- **Public API**: `CorePluginContext`, `PluginContextEnvironment`,
  `PluginCapabilityBundle` and `SdkCarrierTraversal` are the wiring surface the
  kernel and the host adapter use; every other type in the package is
  package-private.
- **Threading / IO**: the wiring runs once per plugin generation on the host
  thread; the services it hands out own their own threading contract.
- **Tests**: `runtime/src/test/java/dev/turboism/kernel/context/**` pins the
  composition contracts; `scripts/test/test_module_boundaries.py` pins the
  layering rule itself.
- **Backward compatibility**: none on disk. The package is internal, so the move
  changes no plugin-visible type.
- **Enforcement**: `checkModuleBoundaries` in
  `gradle/module-boundaries.gradle.kts` — the `core` rule now has no source
  exclusion at all.

**What changed (`#192`)**: `dev.turboism.core.plugin.context` held the wiring that
reaches into `adapter`, `ui` and feature services, so the `core` rule needed a
`core/plugin/context/` exemption. The whole package moved to
`dev.turboism.kernel.context` inside the existing kernel composition seam. The
`core` rule now has no exemption, and `runtimePackageWaivers` stays empty.

## `:runtime` core.schema ↔ core.descriptor (one-way)

- **Owner**: plugin metadata maintainers (see `.github/CODEOWNERS`).
- **Purpose**: `dev.turboism.core.schema` owns the JSON schema vocabulary — the
  validator interface, the shared finding record and the per-domain validators.
  `dev.turboism.core.descriptor` owns the manifest reader that produces those
  findings. The reader reports through the vocabulary, so the vocabulary must not
  know the reader.
- **Allowed dependencies**: `core.descriptor` may depend on `core.schema`;
  `core.schema` may depend on the JDK, Jackson and its own sub-packages only.
- **Forbidden**: any import in `dev.turboism.core.schema.*` of
  `dev.turboism.core.descriptor.*`.
- **Public API**: `JsonSchemaValidator`, `SchemaValidationError` and the per-domain
  validators. `PluginMetaValidator` and `PluginMetaValidationCli` are the
  descriptor-side adapters that bind the parser to a schema version.
- **Threading / IO**: validators are stateless and safe from any thread; the CLI
  reads files and exits the process.
- **Tests**: `testing/integration-tests/.../SchemaFixtureValidationTest` pins the
  fixture verdicts; `scripts/test/test_module_boundaries.py` pins the direction.
- **Backward compatibility**: the `validatePluginMeta` Gradle task main class
  changed with the move; nothing on disk and no plugin ABI changed.
- **Enforcement**: the `runtimeSubPackageRules` entry in
  `gradle/module-boundaries.gradle.kts`, which the top-level rules cannot express
  because `core` imports `core` freely.

**What changed (`#192`)**: `PluginMetaValidator` and `PluginMetaValidationCli` lived
in `dev.turboism.core.schema.plugin` and imported `PluginDescriptorParser`, while
`PluginDescriptorParser` and `Findings` imported `SchemaValidationError` — an
unlisted sub-package cycle. Both moved to
`dev.turboism.core.descriptor.validation`, so `core.descriptor -> core.schema` is
strictly one-way.

## `:persistence-core` ↔ `:runtime` typed config

- **Owner**: typed-config and persistence maintainers (see `.github/CODEOWNERS`).
- **Purpose**: `:persistence-core` owns the deterministic typed-config kernel: the
  four frozen value codecs, the canonical persisted-document text format, the
  schema/migration-chain validation, and the in-memory migration walk. It answers
  "what do these bytes mean and is this registration legal" and nothing else. It
  does not open files, schedule work, report failures, check permissions or decide
  how a failure is presented to a plugin.
- **Allowed dependencies**: `:persistence-core` may depend on `:sdk` only
  (`api(project(":sdk"))`): the frozen `dev.turboism.sdk.config.*` records and
  `dev.turboism.sdk.storage.StoragePath`. `:runtime` may depend on it through
  `implementation(project(":persistence-core"))`. No other module declares it; the
  framework shell, plugins and `:core-contract` keep consuming SDK types.
- **Forbidden**: any `:persistence-core` → `:runtime`/`:core-contract`/`:plugins:*`
  edge; any external library, file-system, reflection, Swing/AWT, `com.live2d`,
  scheduler, event-broker or network reference; and any plugin source or bytecode
  reference to `dev.turboism.persistence.*`. `java.io.IOException` is the only
  `java.io` type the kernel may name — it is a checked parse-failure signature, not
  IO.
- **Public API**: `TypedConfigCodecSupport` (encode/decode/validate one value),
  `TypedConfigDocumentCodec` + `StoredDocument` (canonical document bytes),
  `RegisteredKey` + `RegisteredSchema` (snapshot of one legal registration),
  `TypedConfigSchemaPolicy` (schema and migration-chain admission),
  `TypedConfigMigrationPolicy` + `TypedConfigMigrationOutcome` +
  `TypedConfigMigrationStatus` (in-memory migration walk and its classified
  outcome). Everything else is package-private and must stay that way.
- **Threading / IO**: all functions are stateless and pure; there is no executor,
  lock or mutable static state. Callers own the bytes, the thread and the failure
  presentation. A migration supplied by a plugin runs on the typed-config I/O lane
  the `:runtime` facade owns, never inside the kernel.
- **Tests**: `core/persistence/src/test/java/dev/turboism/persistence/config/**`
  pins the codec, document-format, schema-admission and migration outcomes;
  `:runtime` keeps `PersistenceGoldenSnapshotsTest`, `TypedConfigRecoveryPointTest`
  and `RuntimeTypedPluginConfigRegistryTest` as the production read/migrate/recover
  evidence through the real file store.
- **Backward compatibility**: the on-disk format is frozen by
  `testing/fixtures/snapshots/typed-config/**` and `checkGoldenSnapshotManifest`: the
  `turboism-typed-config-v1` header, sorted base64url entries, schema-version and
  revision metadata must stay byte-identical. Migration failure, future-version
  rejection and idempotence semantics are unchanged; no SDK type, plugin lifecycle
  hook or class identity moves.
- **Enforcement**: `checkModuleBoundaries` (declared and resolved Gradle edges,
  the source import allowlist and a compiled-bytecode scan over
  `core/persistence/build/classes/java/main`), the plugin boundary dotted root
  `persistence`, `checkDependencyInventory`, `checkCodeQuality`,
  `checkThrowableContainment` and `checkReviewedReleases`, whose inputs now include
  the module's production sources.

**What changed (`#112`)**: `TypedConfigCodecSupport`, the canonical document
`encode`/`parse` pair and its `StoredDocument`, the `RegisteredSchema`/
`RegisteredKey` snapshots, and the pure `validate(...)` and migration walk moved out
of `dev.turboism.config` into `dev.turboism.persistence.config`. The extraction is
behaviour-preserving: the moved code keeps its exact checks, order and diagnostics,
and the runtime facade now maps the kernel's classified outcome back to the same
`ConfigValueSource`/`ConfigErrorCode` pairs.

**What stayed behind, and why**: `TypedConfigDocumentStore` keeps every file-system
concern — anchored root, owner-only permissions, atomic replace, fsync, recovery
points and the BOM/size guards — and only delegates the text format to the kernel.
`TypedConfigIoExecutor` (the single-threaded I/O lane), `TypedConfigFailureReporter`
(the failure sink), `ConfigSchemaSettingsPublisher` (UI settings), `LoadedDocument`
(the runtime read outcome) and `RuntimeTypedPluginConfigRegistry` (permissions,
lifecycle, revision checks and error presentation) stay because they own threading,
UI, failure reporting or composition, none of which the kernel may see.
`RuntimeConfigRepository` stays for the same reason: it is the global runtime-config
file owner, not a typed-config document. `EarlyThemeAppearanceBootstrap` keeps its
small read-only parser: it runs before the runtime exists, is fail-open by contract
and reports its own bounded diagnostics; unifying it on the kernel is a separate,
reviewable change.

## `:compatibility-policy` ↔ `:runtime` Cubism admission policy

- **Owner**: compatibility, mapping and release-table maintainers (see
  `.github/CODEOWNERS`).
- **Purpose**: `:compatibility-policy` owns the host-independent Cubism admission
  facts and predicates: the exact reviewed release matrix (version, declared build,
  Core runtime tuple and the explicit full-runtime decision), the exact
  reviewed-release predicate, `@CubismEditor` declaration validation and version-range
  expansion/permission, and the selector requirement predicate over exact version,
  capability ids and selector aliases. It answers "does this declared version or
  annotation declare/evidence admit this exact version" without loading Cubism, the
  host JAR, a classloader or any file. It does not decide host identity, read host
  artifacts, verify members, install hooks, run ASM scans or present failures.
- **Allowed dependencies**: `:compatibility-policy` may depend on `:sdk` only
  (`api(project(":sdk"))`): the frozen `dev.turboism.sdk.CubismEditor` annotation
  type it evaluates. `:runtime` depends on it through
  `implementation(project(":compatibility-policy"))`; `:bootstrap` declares it only as
  a `testImplementation` for the repacked-host admission test. No module other than
  those two may declare the edge, and the dependency never points back at `:runtime`.
- **Forbidden**: any `:compatibility-policy` → `:runtime`/`:core-contract`/`:plugins:*`
  edge; any external library, reflection, file-system, network, classloader, Swing/
  AWT, `com.live2d`, ASM, scheduler or concurrent-executor reference; and any SDK or
  plugin source/bytecode reference to `dev.turboism.compatibility.*`. The module must
  not import `java.lang.reflect`, `java.nio.file`, `java.io`, `java.net`,
  `java.awt`, `javax.swing` or `java.util.concurrent`.
- **Public API**: `ReviewedReleaseTable` + `ReviewedReleaseTable.Release` (generated
  exact release facts), `ReviewedCubismReleases` (exact version+build review
  predicate), `CubismEditorAvailabilityPolicy` + `CubismEditorAvailabilityPolicy.Resolution`
  (annotation declaration expansion and version permission), and
  `SelectorAdmissionPolicy` (pure selector admission over version, capability and
  alias evidence). Everything else is private.
- **Threading / IO**: every type is stateless, immutable and pure; there is no
  executor, lock, cache lifecycle or static mutable state. Callers supply annotation
  instances, version strings and evidence sets on their own thread. No method reads a
  file, the host, the environment or a classloader.
- **Tests**: `core/compatibility-policy/src/test/java/dev/turboism/compatibility/policy/**`
  pins the reviewed matrix, unknown-future fail-closed behaviour, annotation range
  expansion/exclusion/intersection and selector evidence admission offline, including
  the deep-adaptation targets 5.2.03 and 5.3.02+.
- **Backward compatibility**: every existing reviewed host/version keeps its exact
  admission and capability outcome. Unknown versions fail closed; no range, build
  drift or partially verified capability evidence is silently admitted. The generated
  `ReviewedReleaseTable` keeps its previous class name and API; only its module and
  package move. `compatibility/cubism/compatibility-matrix.json`, SDK class identity,
  plugin lifecycle, host load order and persisted data are unchanged.
- **Enforcement**: `checkModuleBoundaries` (declared and resolved Gradle edges, the
  source import allowlist and a compiled-bytecode scan over
  `core/compatibility-policy/build/classes/java/main`), the plugin boundary dotted root
  `compatibility`, `checkDependencyInventory`, `checkCodeQuality`,
  `checkThrowableContainment`, `checkReviewedReleases` and `checkCompatibilityMatrix`,
  whose inputs include the module's production sources.

**What changed (`#113`)**: the reviewed release table and its exact review predicate
moved out of `dev.turboism.mapping.verification` into
`dev.turboism.compatibility.policy`; the annotation range/version decision moved out
of the runtime interceptor package into the same module, leaving a small runtime
resolver that only collects SDK declarations by reflection. The selector contract
predicate moved into `SelectorAdmissionPolicy`; the contracts keep their data because
the compatibility matrix pins those exact files and symbols.

**What stayed behind, and why**: `ReviewedHostArtifacts` keeps every host artifact
size/SHA-256 trust root (generated into `:runtime`), `VerifiedMemberResolver`,
`StaticSelectorVerifier`, ASM bytecode scanning, `CubismEditorReleaseDetector`,
`HostArtifactDigest.from(Path)`, host JAR/probe evidence, `PinnedVerifiedResolverWorkflow`,
`SliceContract`/`ReviewedSliceRecord`, `CompatibilityResolution`, plugin activation and
SDK/interceptor adapters stay in `:runtime` because they read host bytes, reflect over
loaded host classes, verify members or own composition/threading. The selector
contracts (`MeshToolSessionSelectorContract`, `ModelingSelectionSelectorContract`)
keep their capability/alias/supported-version data and matrix provenance in
`:runtime`; only their generic admission decision delegates to the policy module.

## `:runtime` top-level acyclic layering (`core`, `config`, `mapping.profile`, `ui`, `automesh`, `adapter`, `psd`)

- **Owner**: runtime architecture maintainers (see `.github/CODEOWNERS`).
- **Purpose**: Keeps the `:runtime` top-level package graph strictly acyclic (`0` top-level cycles and `0` leaf-package cycles) so lower layers never depend upward on adapters, UI surfaces, or feature packages.
- **Allowed dependencies**: `core` → `internal`, `permissions`, `runtime`; `config` → `core`, `home`, `task`, `cleanup`, `failure`, `permissions`, `runtime`, `internal`; `ui` → `core`, `diagnostics`, `i18n`, `internal`, `mapping`, `permissions`, `runtime`; `automesh` → `core`, `internal`, `mapping`, `permissions`, `ui`; `psd` → `core`, `internal`, `permissions`, `runtime`, `task`; `adapter` may depend on `automesh`, `config`, `core`, `diagnostics`, `hostread`, `internal`, `mapping`, `permissions`, `psd`, `runtime`, `task`, and `ui`.
- **Forbidden**: `core` importing any feature package; `config` importing `adapter`, `ui`, or `automesh`; `automesh` importing `adapter`; `ui` importing `adapter` or composition layers.
- **Public API**: `SettingsContributionRegistrar` (`config`), `SafeModeDiagnostic` (`diagnostics`), `BoundedKeyedStore` / `StatusToolbarAdapter` / `UiSurfaceAdapter` (`ui.surface`), `MeshToolToolbarCoordinator` (`ui.contribution`), `CubismAutoMeshUiProfile` / `CubismPaletteHostProfile` / `CubismSceneTableProfile` (`mapping.profile`), and `RuntimePsd*` / `Psd*Host` (`psd`).
- **Threading / IO**: Unchanged; each moved type preserves its existing thread ownership and IO contract.
- **Tests**: `scripts/test/test_module_boundaries.py`, `runtime/src/test/java/dev/turboism/{config,psd,ui,adapter}/**`, and `checkDependencyInventory`.
- **Backward compatibility**: Internal to `:runtime`; SDK ABI and plugin binaries stay unchanged.
- **Enforcement**: `checkModuleBoundaries` (`gradle/module-boundaries.gradle.kts`) and `checkDependencyInventory`.

## `:runtime` multi-version host adaptation and bytecode weaving (`mapping.verification` ↔ `adapter.cubism`)

- **Owner**: compatibility, mapping and host-adapter maintainers (see `.github/CODEOWNERS`).
- **Purpose**: `ReviewedResourceTable` and `CubismVersionAdapter` bind per-generation Cubism host class scopes, obfuscated member names, descriptors and behavioural flags from `turboism.host-table/v2` and `turboism.host-table/v3` host tables (parsed on the boot classpath by `HostTableDocumentParser` and validated at build/test time by `HostTableValidator` and `HostTableIncludeValidator`). `dev/turboism/mapping/host-symbols.json` is a `turboism.host-table/v3` index that composes 17 domain shards under `dev/turboism/mapping/host-symbols/*.json` via `includes`; `dev/turboism/mapping/base-tables/*.json` provides 22 shared base tables reused via `includes`; and `dev/turboism/adapter/cubism/target-classes/*.json` currently mixes `turboism.host-table/v2` and `turboism.host-table/v3` tables (37 of 81 tables use `v3` `includes` composition, 44 remain `v2`). `dev.turboism.adapter.cubism` (including `adapter.cubism.bytecode.*`, `HostClassWriters` and `BytecodePatchRouter`) owns every Cubism host `ClassFileTransformer` and ASM classfile rewrite.
- **Allowed dependencies**: `mapping.verification` sits below `adapter`, `ui`, `automesh`, `exportsettings` and `bootstrap`, so any host-facing profile binds its generation facts through `ReviewedResourceTable` or `CubismVersionAdapter` without importing a sibling surface. `bootstrap` wires `adapter.cubism.bytecode.*` transformers to `WeavePlan` / `VerifiedInstall`.
- **Forbidden**: importing `org.objectweb.asm.*` or `java.lang.instrument.*` from any `:runtime` package outside `dev.turboism.adapter` and `dev.turboism.mapping`; inlining Cubism version prefixes/major numbers, host class literals or obfuscated short member names in feature/UI surfaces instead of reading reviewed tables; duplicating `ClassWriter` hierarchy resolvers outside `HostClassWriters`.
- **Public API**: `CubismVersion` and `ReviewedCubismReleases.isAdmittedMajor` (`:compatibility-policy`), `ReviewedResourceTable`, `HostTableDocumentParser`, `HostTableValidator` (with package-private `HostTableIncludeValidator`), `CubismVersionAdapter` + `CubismVersionAdapter.VersionFacts`, `HostClassWriters`, `BytecodePatchRouter`.
- **Threading / IO**: `ReviewedResourceTable` and `CubismVersionAdapter` parse and cache immutable per-generation bindings once during initialization; `BytecodePatchRouter` and `HostClassWriters` are stateless across JVMTI transformation callbacks.
- **Tests**: `core/compatibility-policy/src/test/java/dev/turboism/compatibility/policy/ReviewedCubismReleasesTest.java`, `runtime/src/test/java/dev/turboism/mapping/verification/CubismVersionAdapterTest.java`, `runtime/src/test/java/dev/turboism/adapter/cubism/optimization/BytecodePatchRouterTest.java`, `scripts/generate_class_pins.py check`, and `scripts/test/test_module_boundaries.py`.
- **Backward compatibility**: internal to `:runtime` and `:compatibility-policy`; SDK ABI, persisted config schemas and plugin descriptors remain unchanged.
- **Enforcement**: `checkModuleBoundaries` (`checkProjectDependencies` including
  explicit `:bootstrap` (`:runtime`, `:sdk`, `:core-contract` only; `:plugins:*`
  forbidden) and `:event-processor` (`:sdk` only) gates,
  `checkRuntimeBytecodeBoundaries`,
  `checkRuntimeOptimizationSubPackageClassification`, `runtimeSubPackageRules`
  enforcing sibling isolation across all 48 classified
  `adapter/cubism/optimization/*` sub-packages plus the strictly one-way
  `adapter/cubism/optimization/` shared root layer, and an empty
  `runtimeSubPackageWaivers` map with zero waivers inside
  `gradle/module-boundaries.gradle.kts`), `checkDependencyInventory`,
  `checkReviewedReleases`, and `checkCompatibilityMatrix`.

## Next boundaries (not yet extracted)

None at package granularity. Both planned pure policies (#112 persistence and #113
Cubism compatibility) now have enforced module boundaries; further extraction needs a
new reviewed contract and must not move host, UI or classloader-bound behavior.
