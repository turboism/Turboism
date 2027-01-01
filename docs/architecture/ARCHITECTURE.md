# Turboism Architecture

## 1. Product boundary

Turboism is a runtime enhancement tool and plugin framework for Live2D Cubism Editor.
It does not modify or redistribute Cubism, replace its licensing, or authorize access to private Cubism source, resources, binaries, or security mechanisms.

The architecture is organized around one dependency direction:

```text
Plugin -> SDK -> Runtime policy -> versioned Adapter/Provider -> Cubism/Editor
```

Plugins describe user workflows. Runtime owns host access, lifecycle, safety, threading, transactions, diagnostics, and compatibility.

## 2. Modules

The authoritative project list is `settings.gradle.kts`.

```text
:bootstrap
  Java Agent entrypoint, launch artifact, and the install-time hook layer. It
  holds the verified bytecode-weaving hooks, their reviewed contract tables, and
  the shared admission protocol (`VerifiedInstall`). It depends one-way on
  `:runtime` (`implementation` scope) because hooks consume the runtime's
  reviewed contracts, bytecode transformers, and host bridges.
  The shipped fat JAR relocates private implementation libraries (Jackson, ASM,
  Resilience4j, SLF4J) under `dev.turboism.agent.shaded.*` so its
  `Boot-Class-Path` entry does not expose them to host or plugin classloaders.
  `dev.turboism.*` framework types remain unrelocated so bootstrap-injected
  bridges and the shared SDK type identity stay intact. This is not a sandbox
  for untrusted plugins.

:sdk
  The only public dependency for first-party and third-party plugins.

:core-contract
  Internal management and composition contracts (dev.turboism.internal.core.*)
  shared by the runtime and framework shell: plugin management, updates, JVM
  and feature settings, ShellServices, and ShellAdmission/ShellHandle. Depends
  only on :sdk. These are not plugin-facing APIs; ordinary plugins cannot
  compile against them and their classloaders refuse dev.turboism.internal.*.

:persistence-core
  Pure typed-config codec, schema-admission, and in-memory migration kernel
  (`dev.turboism.persistence.config.*`): the four frozen value codecs, the
  canonical `turboism-typed-config-v1` document format, registration validation,
  and the migration walk. Depends only on `:sdk`; no file IO, reflection,
  scheduler, UI, or Cubism host access. `:runtime` owns the file store, IO lane,
  failure reporting, and host-facing facade on top of it, and ordinary
  plugins/SDK consumers never see this module.

:compatibility-policy
  Pure Cubism compatibility admission policy (`dev.turboism.compatibility.policy.*`):
  the generated exact reviewed release matrix (version, declared build, Core
  runtime tuple, explicit full-runtime decision), the exact reviewed-release
  predicate, `@CubismEditor` declaration validation/range expansion/version
  permission, and the selector requirement predicate over version, capability,
  and alias evidence. Depends only on `:sdk` and never loads Cubism, reflects
  over host classes, reads host artifacts, or touches files/UI/classloaders.
  `:runtime` keeps host artifact digests, verified-member resolution, ASM
  probes, host identity detection, and plugin activation on top of it.

:event-processor
  Compile-time annotation processor (`dev.turboism.eventprocessor.*`) for
  `@SubscribeEvent`: it emits a deterministic generated subscriber catalog for
  the compiling module. It runs only from the annotation-processor
  configuration and depends only on :sdk.

:runtime
  Plugin runtime, policies, Cubism/Editor adapters, providers, mapping,
  hook infrastructure, transactions, diagnostics, shared services, and the
  framework shell (`dev.turboism.shell`): the built-in Turboism menu,
  main-toolbar home entry, embedded panel, settings, logs, About, plugin
  management, update hints, the one-time product guide, and post-update release notes. The shell is runtime-owned framework code,
  not a plugin; it consumes the same PluginContext surfaces plugins use
  under the reserved `turboism.core` identity, which external packages
  remain forbidden from declaring. Runtime production dependencies never include
  :plugins:*. Explicit null shell admission runs headless; the boundary gate
  removes dev/turboism/shell/** from a real runtime JAR before loading and
  closing an independently compiled external plugin.

:plugins:*
  First-party plugins. They are treated like external consumers and depend
  on :sdk with compileOnly scope.

:testing:test-support
  Fake hosts, fixtures, and reusable test support.

:testing:integration-tests
  Cross-module and packaged integration tests.
```

The platform uses coarse Gradle modules and package-level internal organization. A new conceptual area does not automatically justify a new Gradle module.

Package ownership is intentionally non-overlapping:

```text
dev.turboism.sdk.cubism.hook
  Override-based plugin lifecycle hooks; no registration bus.

dev.turboism.sdk.cubism.event
  Cubism and Editor semantic event families, including per-object lifecycle
  payloads, selection transitions and the CubismOperationEvent correlation
  payload. Runtime-owned domain families also live in sdk.action,
  sdk.appearance, sdk.cubism.backup, sdk.performance, sdk.runtime and
  sdk.ui.table; delivery permissions and supported origins are documented
  in sdk/event-coverage.md.

dev.turboism.sdk.event
  Generic event transport, EventBus contracts, and the top-level TurboismEvent
  marker that every shipped event family implements.

dev.turboism.sdk.cubism.id
  Shared identities used across reads, queries, events and transactions.

dev.turboism.core.runtime
  Scheduling policy, timers and cancellation context.

dev.turboism.core.runtime.work
  Per-plugin bounded execution, admission, backpressure, timeout and circuit breaking.
```

Deprecated package shapes such as `sdk.event.cubism`, `sdk.cubism.callback`, feature-local
`DocumentId`, callback-named plugin work executors, the `dev.turboism.protocol.json`
codec (superseded by `dev.turboism.sdk.json`), and the retired queued-write path —
the `sdk.cubism.write` package and the `sdk.cubism.transaction` queue types
(`TransactionManager`, `ModelTransaction`, queue exceptions; `AuthoringTransaction*`
stays) — are not compatibility surfaces and must not be reintroduced.

The `b1/` migration-wave package tree has fully graduated: former `b1/domain`
and `b1/application` code now lives in stable plugin-owned `domain/` and
`application/` packages. `b1` was never a host-adaptation or compatibility
surface and must not be reintroduced; plugin code keeps the same purity rule
under its stable name — only the JDK, `dev.turboism.sdk.*`, and same-plugin
classes, never runtime/core/hook/mapping/adapter/preview packages,
`com.live2d.*`, or host I/O.

## 3. Public API model

SDK APIs use Turboism-owned types only. They must not expose:

- `com.live2d.*` classes;
- host UI widgets;
- native handles;
- host ClassLoaders;
- unrestricted filesystem paths;
- runtime implementation types;
- mutable arrays whose ownership belongs to Cubism.

Sole documented exception to the no-native-handle surface rule: `OwnedMoc.nativeHandle()`
and `OwnedModel.nativeHandle()` return the opaque Cubism Core handle of the owned instance
as a `long`. The value is Core identity used for diagnostics and for telling owned instances
apart; Java code cannot dereference it, no Turboism API accepts it back as a host object, and
it authorizes no Core or Editor operation. The exception is closed, not a precedent: no other
SDK type may expose a native handle, neither method may gain overloads or companion accessors,
and the shape stays frozen in the published API baselines.

Turboism publishes one public SDK tier. Before the first formal release, maintainers review the generated public classfile surface without treating a pre-release snapshot as a compatibility promise. The first released SDK artifact establishes the compatibility baseline for later releases. Cubism Editor version restrictions are declared separately with `@CubismEditor` and exact-version catalogs. The full version-adaptation contract — coverage targets, evidence requirements, derivation tooling, and the `devCheck` gates that enforce it — lives in `.github/CONTRIBUTING.md` under "Cubism version adaptation".

Exact API baselines accumulated one per reviewed SDK revision while the SDK was pre-release; that directory (`sdk/api-contracts/baselines/`) no longer exists. The reviewed surface is now the single snapshot `sdk/api-contracts/current.txt`, and `compatibility/sdk-api-since.json` records the first framework API that shipped each class and member. `checkSdkApiCurrent` compares the generated surface against `current.txt` byte for byte, so a change is a reviewed diff rather than a new baseline file. Once a stable (1.x) SDK baseline exists, a published release baseline is maintained separately without rewriting its anchors.

Public SDK changes show up as a diff in `sdk/api-contracts/current.txt`.
`checkCompletedCommit` runs `checkSdkApiCurrent` against the generated surface
(and checks the plugin-consumer guard in `sdk/api-contracts/no-plugin-consumer.txt`);
refresh `current.txt` with `./gradlew updateSdkApiCurrent` and review the diff.
`python3 scripts/sdk_api_since.py --write` refreshes `compatibility/sdk-api-since.json`
from the release tags, which is what `checkPluginApiFloors` reads to verify that each
plugin's `turboismApi` lower bound covers every SDK member the plugin links.

Only `dev.turboism.sdk.ui.window` may expose JDK UI types for plugin-owned Swing windows.
`TurboismWindowFactory`, `TurboismCardPageView` and `TurboismCardWindow` support these windows.
`TurboismProgressDialog` accepts UI parameters only in `show(Window)` and `showModal(Window, JButton)`.
The `UiHostCapabilityService` host contract excludes these types.

Ordinary additive SDK APIs do not require a dedicated capability row, permission, schema, ADR, migration report, promotion step, or pre-release baseline re-issue. Those mechanisms remain required only when the underlying security, persistence, compatibility, or migration boundary actually changes.

## 4. Unified Cubism object API

Turboism should cover the useful public Cubism object model without mirroring its ownership hazards.

Representative shape:

```java
CubismModel model = context.cubism().model().active();
CubismParameter parameter = model.parameters().find(ParameterId.of("ParamAngleX"));

float value = parameter.getValue();
parameter.setValue(value + 1.0f);
```

The public surface is object-oriented and unified. Read and write operations are not split into multiple user-visible planes merely to reflect internal implementation layers.

Internally, the runtime distinguishes ownership and execution paths:

```text
read/evaluation result
  -> Core-backed or Editor-backed provider

Editor-attached authoring write
  -> Editor transaction
  -> validation and stale checks
  -> Undo / dirty-state integration
  -> version-specific provider
  -> resulting Core evaluation

Turboism-owned detached model
  -> owned-model provider and lifecycle
```

For an Editor-attached model, Editor authoring state is the only write source of truth. Turboism does not maintain bidirectional synchronization between a separate Core mutation state and Editor state.

Core remains responsible for evaluation, rendering-facing state, and result reads.
Editor `CModel` and Core `CubismModel` are distinct objects: `EditorBackedCubismModelAccess`
joins borrowed Core evaluated snapshots through `CoreEvaluatedJoin`
(`BorrowedCoreModelSource`), keyed by Editor binding identity and pinned to the
Core generation. When a profile lacks verified Core selectors or Core
publication is refused, Core-only evaluated properties fail closed cleanly
without blocking Editor authoring writes or inventing evaluated values. A natural
`setValue` call routes through the Editor authoring path whenever the object
belongs to an Editor document.

## 5. Reference lifecycle

Model objects and child references are bound to a session/document generation.
They must fail closed after events such as:

- project close;
- document switch;
- model reload;
- object deletion;
- plugin disable;
- provider replacement;
- unsupported host-version transition.

Stale failures are typed and diagnostic. The runtime must not guess a replacement host object from an old reference.

The per-generation plugin fence (`PluginGenerationGuard`) denies new SDK admission once a
generation is fenced. Two call classes stay reachable by design: diagnostic context
accessors, and terminal release operations — the exact verbs `close`, `cancel`, `dispose`,
`release`, `unregister` invoked with zero arguments on a wrapped `dev.turboism.sdk.*`
interface. Terminal bypass is name + zero-arity by design: the SDK terminal surface spans
many interfaces with heterogeneous return types, so a signature allowlist could silently
miss a release and leak resources; a missed terminal call is a worse failure than
over-admitting a coincidental same-named no-arg call. The surface must never widen — a
verb taking any argument stays fenced, except the one documented exemption below.

One documented exception to the zero-arity rule: `UiScheduler.runUiTeardown(cleanup, timeout)`
takes arguments and still passes the fence. `disable()`, `shutdown()` and scope closers always
run after fencing, and this verb exists so they can release windows and other UI resources. It
is matched by exact declaring type and method name, so no other method can ride on it. The
exemption releases UI resources only: a plugin must not use it to run other host operations
after fencing, and no second argument-taking verb may be added to the exemption.

Closed exception to the `plugin -> sdk -> runtime` dependency direction:
`EarlyThemeAppearanceBootstrap` may read `ui-theme`'s selection document
(`config/dev.turboism.plugin.uitheme/ui-theme/selection.cfg`) before plugins load.
The document is restricted to typed-config schema version 1, selection key
`selected-theme`, and native sentinel `__native__`; the bootstrap reader may
also read color data for the selected theme package under
`data/dev.turboism.plugin.uitheme/themes/`. Because Cubism caches its
off-canvas background color on first GL scene access, color injection must run
before plugin loading and SDK service initialization. Because this is the only
pre-startup consumer, the dedicated reader stays without introducing a new
public SDK contract. The reader is read-only, validates the full document
structure, and emits at most one bounded diagnostic on invalid format. No other
runtime reader or plugin-private document falls under this exception.
`ThemeSelectionConfigTest` and `EarlyThemeAppearanceBootstrapTest` pin the
shared constants independently in their respective modules, and runtime tests
do not read plugin source files.

## 6. Invocation and event lifecycle

Wrapped operations use one consistent lifecycle:

```text
before -> invoke -> on state change -> after completion
```

Semantics:

```text
before
  Runs before the operation. For value-setting hooks, each override returns the
  value passed to the next hook and the final value is sent to the native call.
  The initial API does not expose a generic cancellation or context/result type.

on
  Runs only when observable state actually changed.
  It is a notification and does not rewrite the completed result.

after
  Runs after normal invocation completion, including no-change completion where
  the operation contract permits it. It performs post-processing and observation,
  not a second mutation of the completed call.
```

Representative naming:

```text
beforeSetParameterValue(parameter, value)
onParameterValueChanged(parameter, oldValue, newValue)
afterSetParameterValue(parameter, value)
```

The same naming grammar should be applied across parts, drawables, deformers, project operations, selection, UI contributions, and semantic Editor commands.

## 7. Host-semantic operations

Some operations cannot be represented safely as ordinary property access. Examples include:

- grouped parameter changes;
- mesh or deformer transformations;
- PSD binding repair;
- ordered clip-mask replacement;
- project import/export;
- selection navigation;
- theme application and restoration;
- semantic host UI operations.

These remain typed operations owned by runtime adapters. They share the same object API, transaction, event, permission, and diagnostic model; they are not free-form string commands.

## 8. Permissions and capabilities

Permissions describe risk boundaries rather than individual methods. The canonical catalog is `dev.turboism.sdk.permission.PermissionIds`; manifests declare ids through the `turboism.permission` schema. Representative ids:

```text
turboism.cubism.model.read / turboism.cubism.model.write
turboism.file.read / turboism.file.write
turboism.network.fetch
turboism.process.run
turboism.host.unsafe
```

Permission ids are declared at the granularity a reviewer must approve and the runtime must be able to revoke. Surfaces that attach a plugin to shared host UI therefore carry their own contribution permissions — `turboism.ui.menu.contribute`, `turboism.ui.toolbar.main.contribute`, `turboism.ui.panel.contribute`, `turboism.ui.context-menu.contribute`, `turboism.ui.dialog.contribute`, `turboism.ui.canvas.hint`, and so on — rather than riding on a blanket UI grant. First-party manifests declare them exactly the way third-party plugins do; the fine granularity exists so each contribution can be audited and revoked independently.

Rewriting host UI through a runtime service is governed by that service's own capability and
permission contract. It is not a `ui.*` contribution and neither requires nor implies one, and
it is not a blanket UI grant. Two shipped instances: `physics-editor-group-batch` (one of the
four standalone plugins split out of the retired `physics-editor`, alongside
`physics-gif-recorder`, `physics-runtime-parameter-monitor`, and
`physics-step-response-diagnostics`) rewrites the native Physics Settings surface through
`PhysicsEditorService` holding only `turboism.cubism.model.write`, and `protected-export`
drives the native Export Settings dialog through `ExportSettingsContributionService` holding
only `turboism.cubism.model.read`. Each such service owns the admission, host-identity,
generation, lifecycle and audit rules for the surface it rewrites, and a plugin that attaches
its own host UI still declares the matching `ui.*` contribution permission.

Runtime enforcement is driven by a single declarative policy source of truth:
`runtime/src/main/resources/dev/turboism/permissions/sdk-permission-policy.json`
(`turboism.sdk-permission-policy/v1`). `SdkPermissionPolicyContract` parses and validates this
contract at initialization—failing fast on missing resources, unknown classes, duplicate entries,
or unknown permission ids—and feeds `ServiceGateInstaller`, gateway service discovery and
per-method permission rules, capability write fallbacks, and
`EventSubscriptionPermissionCatalog`. To prevent hand-written permission wrappers from regrowing
outside the declarative contract, `PermissionConvergenceRatchetEvaluator` enforces the
`permissionConvergence` limits in `gradle/boundaries/ratchets.json`, capping both the legacy
`PermissionChecked*.java` decorator footprint and explicit domain branches in
`GatewayPermissionPrimitives.ExplicitDomain`.

Ownership, namespace, quota, lifecycle, and cleanup then bound what a granted plugin may do at runtime; they complement a declared permission rather than replace it. Plugin-private facilities that cannot cross a risk boundary — localization, the plugin logger and paths, bounded task scheduling, the disposable scope — carry no dedicated permission id.

The terms are independent:

```text
permission  authorization to cross a risk boundary
capability  provider and host-version support for a feature family
operation   a concrete invocation and diagnostic identity
```

No one-to-one mapping is required.

## 9. Hook policy

Hooks are connection mechanisms, not the default implementation model.
A hook is introduced only when explicit reads, refresh, bounded polling, or an adapter callback cannot satisfy the required behavior.

Every production hook requires:

- a demonstrated consumer and necessity;
- exact version/mapping selection;
- bounded callback work;
- coalescing or backpressure where events can burst;
- kill switch and safe mode;
- plugin-disable and document-close cleanup;
- diagnostics;
- manual performance evidence for critical paths.

Plugins never register bytecode transformers directly.

### Install-time verification and bytecode weaving

`:bootstrap` is the only module that registers transformers. It runs as a Java Agent before the
host loads, so its weave must be proven against the artifact it actually sees rather than assumed
from a version string. The flow is one protocol, `VerifiedInstall`, shared by every hook:

```text
admit      request, JVM predicate, startup policy, then the hook's own reviewed-target expression
attest     load each target without initialization; attest loader and CodeSource against the artifact
bind       build the hook's slot bridge before any transformer is registered
register   add every transformer in WeavePlan order, then one retransformClasses call
prove      per-target match count, recorded failure, and the plan's post-check must all hold
close      remove registrations, withdraw side effects, retransform every rewritten class
```

Two ordering rules are load-bearing. The bridge is installed before any transformer, because a woven
site calling an unpublished slot is the one ordering that can fault inside the host. Registration
follows `WeavePlan` order, because retransformation replays the chain on original bytes in that
order; two hooks that touch one owner therefore declare their sequence in the manifest instead of
relying on class-load timing.

Admission is a value, not an exception: a refused host returns a refusal code and the contributor
reports `installation=NOT_ADMITTED`, while a failed proof throws and reports
`installation=FAILED`. A hook that fails either way leaves no transformer registered and cannot stop
official startup. The close proof is the reason a hook may claim restoration: a class that does not
hash back to the bytes the transformer observed before the rewrite keeps the handle open for a retry
instead of reporting a settled weave.

### Declarative hook entries over `HookManifest` and `WeavePlan`

The install-time hook list lives in `META-INF/turboism/hooks`, and one line is one hook. A line is
either a fully-qualified `HookContributor` class name or a `@` token that names a `DeclarativeHooks`
entry. Both forms coexist on purpose: an unmigrated family keeps its contributor class, and a family
that only restated three facts per install declares them as data instead.

A `DeclarativeHook` carries exactly what a hand-written contributor added over its installer:

```text
reportId    the protocol id the outcome is recorded and logged under; the @ token derives from it
hookId      the id hooks.disabledIds matches, read from the installer's own HOOK_ID constant
preference  the persisted-preference gate, read from the launch plan and never from config.json
installer   the installer factory, called once per start attempt
```

The installer keeps its reviewed contract table, its `Admission` row, its `WeaveSpec` and its static
`admitted(...)` gate, so the admission truth table stays where `AdmissionParityTest` and
`WeaveSpecTest` pin it. `DeclarativeHookContributor` extends the same base class the class-declared
family used, so reporting, refusal codes and failure containment cannot drift between the two forms.
Adding a declarative hook is one registry entry, one manifest token and the installer; `TurboismAgent`
and the manifest reader stay unchanged.

Manifest loading is fail-closed in both forms. A missing manifest, a malformed line, an unknown or
malformed token, a duplicate entry, an unloadable class, a class that does not implement
`HookContributor`, or two entries that report under one hook identity rejects the whole manifest and
no hook installs. The identity rule exists because two contributors with one report id would silently
overwrite each other's installation outcome.

Both entry styles remain supported: `@`-prefixed tokens cover hooks whose
contributor only differs by report label, preference gate, and installer
factory, while class-named `HookContributor` entries remain for hooks with
custom installation logic.

## 10. Transactions and writes

Editor authoring writes must provide:

- host-thread dispatch;
- validation before mutation;
- single or grouped Undo;
- atomic commit where the operation claims atomicity;
- rollback or explicit partial-failure semantics;
- stale-target rejection;
- cleanup on project close, model reload, and plugin disable;
- structured results and diagnostics.

A write permission grants access to the write boundary; it does not bypass operation-specific validation.

## 11. Verification model

Verification is layered by cost and risk:

```text
focused verification
  The smallest affected compile or test selection during implementation.

devCheck
  Production compilation plus inexpensive permanent structural boundaries after
  a meaningful implementation slice, plus the focused offline admission
  unit-test suites (`:runtime:admissionUnitTests`, `:sdk:test`,
  `:bootstrap:test`, `:testing:integration-tests:admissionUnitTests`).

checkIntegration
  Packaged runtime, plugin, bundle, and affected cross-module behavior.

checkCompletedCommit
  The full automated repository gate after a coherent change is ready: ordinary
  tests, integration, Javadoc/metadata, API-tool and boundary selftests, and hygiene.

checkRelease
  Completed-commit verification plus supply-chain, historical, Java-installer, and
  other release-artifact checks; requires an explicit installer version.

host validation
  Explicit exact-version Cubism execution for the affected feature; never a default gate.
```

A bare multi-project `check` is not the daily workflow because Gradle expands every subproject's same-named task. Broad suites are run only when their affected surface justifies them.

Host version admission is two-tiered. `VERIFIED` admission requires a byte-identical reviewed artifact whose declared version/build agrees with the reviewed release. `COMPATIBLE` admission covers coherent declarations with other artifact bytes. Each capability needs its complete selector dependency set, including applicable inheritance, transaction and lifecycle dependencies; capabilities without a smaller explicit contract require the complete slice record. An optional member failure or conflicting capability binding disables that capability while preserving independent verified features. Shared adapter groups bind one common candidate generation and never mix aliases from different records. A whole-package hash never decides the product version or global startup eligibility; it remains sample evidence, same-origin integrity data (not a tamper defense), and the exact-admission check. Compatibility admission is structural evidence only and never relabels a declared version or substitutes for real-host validation. SDK restrictions always evaluate the actual declared version.

Hook eligibility in the static probe is separate from runtime readiness. Bytecode hooks prove their actual targets using reviewed class bytes or complete transformation contracts. Runtime-dependent hooks install before plugin initialization; premain hooks that require enabled consumer plugins bind after plugin loading and before startup publication. Their dependent capabilities remain unavailable while binding is pending and are permanently withdrawn if installation or binding fails. See `compatibility/cubism/index.md` for the admission contract and `compatibility/cubism/version-onboarding.md` for reviewed-release onboarding.

### Local host-validation admission

`scripts/preview/host_validation.py` separates immutable preparation and durable
submission from a separately supervised `serve` worker. Managed worktrees share
one current-UID queue root and host-admission lock. Version-isolated execution
slots (default 8 slots) serialize tasks targeting the same Cubism version while
allowing different versions to run concurrently (`performance-host` and
`interactive-desktop` remain globally exclusive).

Workers consume immutable input snapshots, pass admission ownership to the
common Runner, and require matching structured lifecycle and cleanup evidence
before releasing the host; expired heartbeats or raw exit codes never release a
host alone, and unknown cleanup state quarantines the host for inspection. On
Linux, each run binds a fresh delegated systemd user cgroup so late children
cannot outlive the run, and finalization verifies cleanup before archiving
evidence. Unrecovered cross-boot orphan attempts may be recorded administratively
as `abandoned` without ever counting as passing or proving cleanup. See
`scripts/preview/README-host-validation-scheduling.md` for CLI, service
lifecycle, and recovery details.

Real-host verification is automation-first. Test-only plugins call the public SDK and emit structured assertions. Host scripts launch the official Editor, poll readiness and terminal result markers, batch compatible assertions in one session, and collect hashes, values, Undo/Redo, persistence, cleanup, and timing evidence. Every run copies the selected host project into an isolated task directory and prefix while keeping golden prefixes and source projects immutable. UI automation is reserved for entry points that cannot yet be reached through a semantic SDK operation. Screenshots are last-resort evidence for visual-only facts or failure diagnosis.

Fake providers, static selector records, classfile inspection, and document consistency never promote a provider to real-host readiness.

## 12. Specification-Driven Development

Turboism uses short-form SDD rather than mandatory project-wide TDD. Before implementation, freeze the goal, non-goals, affected boundary, risk lane, observable acceptance conditions, forbidden shortcuts, and final verification batch.

- Lane A covers plugin-private or internal pure logic using existing boundaries: short spec, focused verification, diff review.
- Lane B covers additive shared SDK/runtime seams without host-sensitive behavior: one design checkpoint, focused plus affected integration verification, final review.
- Lane C covers host mappings/reflection, Editor writes and Undo, hooks, host UI attachment, security/supply-chain boundaries, released compatibility contracts, and real-host readiness claims: exact identity, isolation, fail-closed behavior, and automated real-host evidence remain required.

TDD may be used locally for pure algorithms, parsers, and reproducible bug fixes. It is not a requirement to produce one test or contract per method, and broad suites are not rerun after every edit.

M1–M16, M13/M14-style stages, migration boards, capability/readiness ledgers, and closure reports do not define current work or completion. Tracked authority is this architecture, `docs/ROADMAP.md`, the current task specification, executable tests, and exact-host results. A local ignored `AGENTS.md` may describe operator workflow but is not a repository contract.
