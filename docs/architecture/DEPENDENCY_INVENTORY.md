# Dependency inventory baseline (`#70`, step 1)

This inventory records what the module graph and the `:runtime` package graph
actually look like, so that a change is reviewed instead of discovered late. It
started as the pre-extraction baseline and now carries the two extracted
modules (`:persistence-core`, `#112`; `:compatibility-policy`, `#113`). It is **not**
a proposal to split `:runtime`, and it does not replace the authoritative boundary gates.

## Authority

| Question | Owner |
| --- | --- |
| Is this dependency direction allowed? | `checkModuleBoundaries`, `checkResolvedBytecodeDependencyGraph`, SDK ABI gates |
| What do the directions look like today? | this inventory |
| Is this Java AST pattern acceptable? | `checkArchitectureRules` (ast-grep) |

The inventory reads package declarations, imports, and inline `dev.turboism.*`
fully qualified references in code (after stripping Java comments, char/string
literals, and text blocks). Reflected names, service wiring, and classloader
sharing are **not** visible here; those stay with the bytecode and
module-boundary gates.
The module half is authoritative because Gradle reports it, including edges that
convention plugins add and that no `build.gradle.kts` scan can see.

`dependencyInventoryRaw` reads declared project dependencies, not resolved artifacts.
The inventory omits modules without outgoing edges, so `:sdk` appears only as a target.
`--report` separates production configurations from test configurations.
See `structuralBaseline` in `design-matrix.json` for current counts.

## Regenerating

```bash
./gradlew dependencyInventoryRaw                      # authoritative module graph
python3 scripts/dev/dependency_inventory.py --report \
    --project-graph build/architecture/dependency-inventory-project-graph.json
python3 scripts/dev/dependency_inventory.py --write \
    --project-graph build/architecture/dependency-inventory-project-graph.json   # reviewed change
```

`checkDependencyInventory` runs the `--check` mode inside `devCheck`: a new
module edge, a new `:runtime` package cycle, or a removed cycle fails the build
until `docs/architecture/dependency-inventory.json` is regenerated in a reviewed
commit. `--report` prints that split plus the fan-in/fan-out analysis, without
writing.

## Recorded baseline

- `:sdk` is the dependency-free sink. `:event-processor` (compile-time
  `@SubscribeEvent` subscriber-catalog generator) depends only on `:sdk`. Deployable
  plugins inherit the convention-supplied `compileOnly :sdk` and
  `annotationProcessor :event-processor` edges.
- Two extracted modules: `:persistence-core` (typed-config codec/schema/migration
  kernel) and `:compatibility-policy` (reviewed release matrix, exact
  reviewed-release predicate, `@CubismEditor` rules and selector admission), both
  with `api :sdk` and consumed by `:runtime implementation`. Neither has a
  dependency back on `:runtime`, and `checkModuleBoundaries` proves both the
  declared/resolved edges and the compiled bytecode. The package-graph sections
  below still describe `:runtime` only; each extracted module is a single package,
  so its cycle surface is the module edge itself. `:bootstrap` declares
  `:compatibility-policy` only as a `testImplementation` for the repacked-host
  admission test.
- `:runtime`: one `dev.turboism.*` package tree with **0 top-level cycles** and
  **0 leaf-package cycles** (6 before the `#70` step 3a pilot; see below for how
  each was removed). `dev.turboism.core` imports no feature, adapter, UI, or
  composition package: plugin service wiring lives in
  `dev.turboism.kernel.context`, PSD services live in `dev.turboism.psd`, and
  `RuntimeConfigValidator` lives in `dev.turboism.config`.
- `:runtime` has no production dependency on `:plugins:*`.
  Deployable plugins can declare `pluginShared` dependencies on `:plugins:shared:*` libraries.
  The plugin convention adds these libraries to the production compile classpath and packages them into the consuming plugin JAR.

## Cycles to break before any extraction

None. Both the leaf-package graph and the top-level package graph of `:runtime`
are **acyclic** (`0` leaf cycles, `0` top-level cycles), so future boundary work
never risks moving a package cycle across a module boundary. `checkDependencyInventory`
and `checkModuleBoundaries` enforce this invariant continuously.

### Resolved

| Cycle | How it was broken | Contract |
| --- | --- | --- |
| `adapter` ↔ `adapter.host` | `HostVerificationEvidence` (shared input) moved down into `dev.turboism.adapter` | `docs/architecture/MODULE_CONTRACTS.md` |
| `kernel` ↔ `kernel.report` | the runtime→document bridge moved up into `dev.turboism.kernel`, leaving `report` a pure formatter | `docs/architecture/MODULE_CONTRACTS.md` |
| `runtime.log` → `core.*` (half of a 5-package cycle) | `CubismLogServiceHost` is a Cubism host adapter, not infrastructure; it moved to `dev.turboism.adapter.cubism.service.log`, leaving `runtime.log` strictly below `core` | `docs/architecture/MODULE_CONTRACTS.md` |
| `core.runtime` ↔ `core.runtime.work` | `PluginTask` and `RuntimeCancellationToken` moved into `dev.turboism.core.runtime.contract`, below both the scheduler and the executors | `docs/architecture/MODULE_CONTRACTS.md` |
| `adapter.cubism.{mesh,modeling,optimization}` ↔ `mapping.verification` ↔ `ui.*` (8 packages) | `LogPaletteHostStructure` moved into `ui.host`, the two mesh toolbar descriptors into `ui.contribution`, the two selector contracts into `mapping.selector` (the planned consolidation), and their resolver-dependent `authorizes(...)` helpers into `mapping.verification.SelectorAdmission` | `docs/architecture/MODULE_CONTRACTS.md` |
| `adapter.cubism.{edit,editor,editor.history,editor.transaction}` | `EditorHostThread` moved into `adapter.cubism.editor.host`, and authoring transactions take an `AuthoringHistoryPort` instead of importing the recorder | `docs/architecture/MODULE_CONTRACTS.md` |
| `adapter.cubism` ↔ `adapter.cubism.service.read` ↔ `hostread` | the adapter→port bridge moved into the adapter layer (`ProjectWorkspaceReadSources`) and `CubismReadPermissionGate` moved up into `adapter.cubism`; `hostread` now imports no adapter package | `docs/architecture/MODULE_CONTRACTS.md` |
| `core.plugin.context` → `adapter` / `ui` (the `core` exemption) | the plugin service wiring moved to `kernel.context`, inside the kernel composition seam, so `dev.turboism.core` imports neither `adapter` nor `ui` and the `core` layering rule needs no exemption | `docs/architecture/MODULE_CONTRACTS.md` |
| `core.descriptor` ↔ `core.schema` | `PluginMetaValidator` and `PluginMetaValidationCli` moved from `core.schema.plugin` to `core.descriptor.validation`, so `core.descriptor -> core.schema` is one-way | `docs/architecture/MODULE_CONTRACTS.md` |
| Top-level 9-package SCC (`adapter`, `automesh`, `config`, `core`, `home`, `hostread`, `mapping`, `task`, `ui`) | Moved `RuntimeConfigValidator` to `config`, `core.runtime.psd` to `psd`, `ConfigTextureAtlasSelectionStore` to `adapter.cubism.textureatlas`, host profiles to `mapping.profile`, `SafeModeDiagnostic` to `diagnostics`, UI surface contracts and `BoundedKeyedStore` to `ui.surface`, and `RuntimeModelAppearanceAccess`/`Composition` to `adapter.host`; inverted `config -> ui`, `ui.mesh -> adapter`, and `ui.resource -> adapter` via narrow functional/port interfaces | `docs/architecture/MODULE_CONTRACTS.md` |
| `adapter.cubism.mesh` ↔ `adapter.cubism.modeling` (inline FQN) | Removed the inline FQN call from `NativeMeshToolSessionBridge` to `NativeModelingToolBridge`; added an owner-leased `EditModeChangeListener` callback on `NativeMeshToolSessionBridge` wired by `ModelingToolHookContributor` in `:bootstrap` | `docs/architecture/MODULE_CONTRACTS.md` |
| `adapter.cubism` ↔ `adapter.cubism.editor` (inline FQN) | Introduced `CubismEditorBridgePort` in `adapter.cubism`, implemented by `NativeCubismEditorBridgePort` in `adapter.cubism.editor`, and injected it into `CubismFacadeImpl` from `DefaultCubismServicesFactory` | `docs/architecture/MODULE_CONTRACTS.md` |
| `bootstrap` ↔ `kernel` ↔ `pluginmanagement` ↔ `shell` (inline FQN) | Moved `RecentPreviewDiagnostics` to `diagnostics`, wired `CoreShell` via `ServiceLoader<ShellAdmission>` (`CoreShellAdmission`), extracted `PluginHotReloadPort` into `core.plugin`, moved `ShellManifest` to `core.descriptor`, and moved `PythonPluginSpec`/`PythonInterpreterPreflight`/`PythonPluginManifestReader` to `script.host` | `docs/architecture/MODULE_CONTRACTS.md` |

Both top-level and leaf-package `:runtime` graphs are now strictly acyclic (`0` cycles at both granularities), and `gradle/module-boundaries.gradle.kts` enforces `core ↛ feature`, `config ↛ adapter/ui/automesh`, `automesh ↛ adapter`, and `ui ↛ adapter` directly.

## Extraction order this inventory supports

1. Pure persistence codec/migration kernel (already covered by the golden
   snapshots) — it has no cycle today, only composition-layer reach-through.
2. Compatibility policy, after the `hostread`/`adapter` direction is inverted.
3. Nothing else until a new contract proves host/UI/classloader behavior is not
   being moved across the boundary.

Every extraction adds one reviewable module contract (owner, allowed compile and
runtime dependencies, public API, forbidden imports, threading/IO semantics,
tests) and must keep this inventory green in the same commit.
