# Event coverage

What the plugin-facing event system actually delivers, how delivery is
filtered, and which host origins remain unsupported. This document describes
implemented behavior, not aspirations; an entry is listed only when a real
runtime producer publishes it.

## Delivery model

- Runtime-published events match by **supertype**: a subscription on a sealed
  family root (for example `ParameterValueEvent`) receives every member state,
  and a subscription on the `TurboismEvent` root receives every runtime-owned
  event the subscriber is permitted to see. Subscribing to a root does not
  require declaring every member permission — filtering happens per concrete
  event at delivery time.
- Plugin-published events are routed by **exact type only**
  (`publishExact`): a `TurboismEvent` root subscription never receives an
  arbitrary plugin-defined type. Custom plugin events are also not
  retained/replayed through the runtime observation channel.
- Each concrete runtime-owned event type is gated by its domain permissions,
  in addition to `turboism.event.subscribe` for the subscription itself.
  Mutable `*Before` transforms require `turboism.cubism.model.intercept`;
  observations use the domain's observe permission. Direct concrete/family
  subscriptions still validate their required permissions at registration.
  A root subscription is admitted with the baseline subscription permission;
  delivery skips unauthorized concrete types and records a
  `DELIVERY_PERMISSION_DENIED` diagnostic.
- Queued delivery is asynchronous and per-generation ordered. The two
  synchronous transform overloads (value transform and checkpointed reference
  transform) apply the same permission filtering on the caller thread.
- Some runtime observations are **retained**: the latest value replays to a
  late subscriber immediately after registration. Others are **live-only** —
  most importantly `PluginLifecycleEvent`, which is never replayed because a
  lifecycle verdict is only meaningful when observed as it happens.

## Runtime-owned event families

The runtime is the sole publisher of these contracts; plugins cannot publish
them (`RuntimeEventContractCatalog` rejects plugin publication):

- `sdk.cubism.event` semantic families: parameter value, part opacity/name,
  drawable opacity/visibility/lock/geometry, deformer opacity/visibility/lock,
  warp-deformer grid, rotation-deformer base angle/form, model update,
  cubism operation lifecycle, editor startup/exit, project file lifecycle.
- `sdk.cubism.event.ProjectDocumentLifecycleEvent` — document create/open/save/
  close and active-document switches; requires `turboism.cubism.project.read`.
- `sdk.cubism.event.HistoryLifecycleEvent` — Undo/Redo/move/record/transaction
  transitions with the entry count and cursor position; requires
  `turboism.cubism.model.observe`.
- `sdk.cubism.event.TextureAtlasLifecycleEvent` — texture-atlas editor open,
  automatic layout, layout apply and data-model capture; requires
  `turboism.cubism.model.observe`.
- `sdk.cubism.event.SelectionChangedEvent` — selection transitions.
- `sdk.cubism.event.CubismActivityChangedEvent` — process foreground-state and
  active-project transitions; requires `turboism.cubism.project.read`.
- `sdk.cubism.backup.BackupCompletedEvent` — backup completion.
- `sdk.cubism.backup.BackupLifecycleEvent` — one auto-backup pass: start,
  discovered artifacts, settled completion; requires
  `turboism.cubism.backup.observe`.
- `sdk.appearance.AppearanceChangedEvent` — host appearance changes.
- `sdk.action.ActionInvocationEvent` — action invocation lifecycle.
- `sdk.config.PluginConfigChangedEvent` — plugin configuration writes; the
  `Before` state is a synchronous veto scope, `On`/`After` are observations.
- `sdk.ui.table` scene-table events — header clicks, item order, snapshots.
- `sdk.runtime.CubismLogBatchEvent` — batched host log lines.
- `sdk.runtime.PluginLifecycleEvent` — plugin load/enable/disable/unload verdicts.
- `sdk.performance.PerformanceSampleEvent` — periodic performance samples.

## Synchronous transforms vs asynchronous observations

Not every `*Before` state is a synchronous interceptor:

- The thirteen object-state `Before` families are **synchronous transforms**:
  `ParameterValueEvent`, `PartOpacityEvent`, `PartNameEvent`,
  `DrawableOpacityEvent`, `DrawableVisibilityEvent`, `DrawableLockEvent`,
  `DrawableGeometryEvent`, `DeformerOpacityEvent`, `DeformerVisibilityEvent`,
  `DeformerLockEvent`, `WarpDeformerGridEvent`,
  `RotationDeformerBaseAngleEvent`, and `RotationDeformerFormEvent`. Each
  subscriber receives a distinct mutable candidate inside a callback scope,
  and the validated result feeds the next subscriber before the host write
  proceeds. Receiving these states requires
  `turboism.cubism.model.intercept`, including delivery through either wildcard
  root. The observe permission alone does not grant them.
- Immutable `Before` records — for example `CubismOperationLifecycleEvent.Before`
  — are **asynchronous observations** of an operation that already started.
  They are delivered through the mailbox like any other event; a subscriber
  cannot veto or mutate the operation through them. Permission names alone
  do not imply interception: the current catalog also requires the intercept
  permission for semantic-operation and model-update `Before` observations.
- `PluginConfigChangedEvent.Before` is the **only cancellable** state. It is a
  `CancellableEvent` delivered synchronously on the writing thread, and a
  `cancel(reason)` call aborts the write before any byte reaches storage. The
  retained reason is the first one supplied; later calls are ignored. The
  remaining event families state a lifecycle fact and are never vetoable.

## Correlation payloads are not events

`CubismOperationEvent` is an immutable correlation **payload**: sequence,
operation, origin, and optional subject identity shared by all phases of one
semantic operation. It intentionally carries no `TurboismEvent` marker, so it
cannot be subscribed to or forged onto the bus. It is delivered only as the
payload of `CubismOperationLifecycleEvent` phases. Its absence from the event
contract catalog is by design, not missing coverage.

## Plugin lifecycle events

`PluginLifecycleEvent` reports `LOAD`, `ENABLE`, `DISABLE` and `UNLOAD` phases
with `SUCCEEDED`, `FAILED`, or `TIMED_OUT` outcomes, carrying only the stable
plugin identity and the admitted generation (`NO_ADMITTED_GENERATION` when
admission never happened). `LOAD` covers the whole construct/init/enable/commit
sequence and `UNLOAD` the whole fenced disable/shutdown/cleanup sequence;
`ENABLE` and `DISABLE` report the entrypoint callbacks alone, so an observer can
separate "the entrypoint enabled" from "the generation committed".

Every phase emits an ordered trio: `Before` when it starts, `On` when it reaches
its success point, and `After` once the verdict settles. A verdict is published
at most once per outcome: a timed-out unload emits `TIMED_OUT`, then exactly one
terminal `SUCCEEDED` or `FAILED` verdict when the retained cleanup actually
settles. A `FAILED` verdict is never followed by a contradicting success.
Subscription requires `turboism.plugin.lifecycle.observe`. The runtime-owned
framework shell is not an admitted plugin and does not emit plugin lifecycle
verdicts.

## First-party consumers and polling

Three first-party plugins react to these events instead of polling the host:

- `plugins/history-panel` refreshes the pane from `HistoryLifecycleEvent` and
  `SelectionChangedEvent`, so the one-second poll is gone.
- `plugins/texture-atlas-stats` refreshes the counter from
  `TextureAtlasLifecycleEvent` and owns no plugin thread.
- `plugins/webdav-backup` uploads the artifacts `BackupLifecycleEvent.On`
  reports, so a runtime-discovered artifact no longer waits for the directory
  scanner.
- `plugins/recent-preview` arms its idle-safe capture from
  `ProjectDocumentLifecycleEvent.After`, so a document switch is captured even
  when no model-file hook fired.

## Selection observation

`SelectionChangedEvent` transitions come from the session host snapshot
source. The query path (`SelectionQueryService`) and the session-bounded
observer share **one source and one version domain**: whichever path reads a
newer snapshot commits the baseline and publishes the transition, so a query
and the observer never double-publish and a stale read can never regress a
newer baseline. The observer runs on the shared bounded host-read lane — no
per-subscription thread — and advances on a subscriber-driven schedule.

The production `KernelPluginServicesFactory` wires the live session snapshot
source into `SelectionObservationPublisher`, and `CorePluginContextComposition`
exposes the same source to plugin queries. Modeling objects and
parameter-palette rows therefore report real host selections through the shared
commit path.

Document and model identity transitions produce events through that same commit
path: an active-document identity change also publishes
`ProjectDocumentLifecycleEvent.On`/`After` plus the semantic
`CubismOperation.SWITCH_DOCUMENT`, and any committed selection transition also
publishes `CubismOperation.CHANGE_SELECTION` (`HOST_UI`). The object-selection
list itself is only as live as the host bridge that supplies it; a connection
whose reviewed surface reports no object selection honestly reports an empty
selection rather than a fabricated one.

## Native origins and remaining gaps

`TURBOISM_API` producers describe runtime-owned API operations. Verified native
bytecode hooks also observe and synchronously intercept host-initiated writes
through the existing lifecycle coordinators (`ParameterLifecycleCoordinator`,
`DrawableLifecycleCoordinator`, `DeformerLifecycleCoordinator`,
`PartLifecycleCoordinator`), publishing `Before` (synchronous transform gated
by `turboism.cubism.model.intercept`), `On`, and `After`:

- **Parameters** (`TURBOISM_PARAMETER_HOOK`): canonical parameter-palette value
  writes (`cubism.editor-model.parameter-operation.set-value`, Cubism 5.0+).
- **Drawables** (`TURBOISM_DRAWABLE_HOOK`): `ACDrawableForm#setOpacity`,
  `ACParameterControllableSource#setVisible`, and
  `ACParameterControllableSource#setLocked` (Cubism 5.0+).
- **Deformers** (`TURBOISM_DEFORMER_HOOK`): `ACDeformerForm#setOpacity`,
  `ACParameterControllableSource#setVisible`,
  `ACParameterControllableSource#setLocked`, and
  `CRotationDeformerSource#setBaseAngle` (Cubism 5.0+).
- **Parts** (`TURBOISM_PART_HOOK`): `ACParameterControllableSource#setLocalName`
  (Cubism 5.0+) and `CPartForm#setOpacity` (Cubism 5.3+, gated on exact
  verified selector presence).

Every native bytecode hook is gated on exact-selector verification before class
retransformation, fails open when model identity or host state is unavailable,
and correlates against thread-local coordinator write guards so SDK-initiated
writes never fire native hooks a second time.

The native history ingress also publishes confirmed host edits with `HOST_UI`,
`UNDO` and `REDO` origins. Committed native entries are decoded structurally
through exact-class allowlisted decoders (including `PropertyUndoDecoder` for
verified property undo nodes) and separated semantic channels (for example,
drawable `opacity` -> `SET_DRAWABLE_OPACITY`, `drawOrder` ->
`SET_DRAWABLE_KEYFORM_DRAW_ORDER`, `multiplyColor`/`screenColor` ->
`SET_DRAWABLE_COLOR`, plus cataloged visibility, lock, geometry, deformer grid/
form, part name/opacity, hierarchy, and selection channels). Genuinely
unclassifiable or mixed multi-fact entries fall back to
`EXECUTE_EDITOR_COMMAND`. Turboism-authored entries are suppressed by object
provenance, avoiding duplicate publication. Confirmed history observations
publish `On` and `After`, since the host already performed the edit. The
separately verified native edit-begin hook (`NativeEditBeginBridge` /
`NativeEditIngressSession`) emits both the generic `CubismOperationLifecycleEvent.Before`
(`HOST_UI`) and `HistoryLifecycleEvent.Before` (`RECORD`) when native
`beginEdit` is entered, rather than post-commit; it is not proof of a completed
edit and is not paired with a later completion by assuming the native
presentation label is identity. `HOST_INTERNAL` still has no producer.

Exact host admission and available native evidence determine what can be
observed; a catalog enum by itself does not enable a producer.

The project/document, selection, and UI operation values `OPEN_DOCUMENT`,
`SAVE_DOCUMENT`, `CLOSE_DOCUMENT`, `SWITCH_DOCUMENT`, `CHANGE_SELECTION`, and
`OPEN_CONTEXT_MENU` all have verified runtime producers: the project-file
coordinator publishes the first three when it settles a model or animation file
operation, the selection observer publishes `SWITCH_DOCUMENT` and
`CHANGE_SELECTION` when document or selection state commits, and `HostSession`
publishes `OPEN_CONTEXT_MENU` (`HOST_UI`) when the verified object context-menu
seam augments a host popup menu.

The remaining eleven `CubismOperation` constants have no verified host selector
contract and therefore remain intentionally unproduced (explicit host
exclusions):

- Project-lifecycle and save-as/reload operations without verified host seams:
  `OPEN_PROJECT`, `CLOSE_PROJECT`, `IMPORT_PROJECT`, `EXPORT_PROJECT`,
  `SAVE_DOCUMENT_AS`, `RELOAD_DOCUMENT`.
- Parameter-group label color without a verified native write seam:
  `SET_PARAMETER_GROUP_LABEL_COLOR`.
- Model-maintenance and parameter-value import/export operations without
  verified host seams: `REINITIALIZE_MODEL`, `REINITIALIZE_TEXTURE_ATLAS`,
  `IMPORT_PARAMETER_VALUES`, `EXPORT_PARAMETER_VALUES`.

## Trusted compatibility paths

Two subscription surfaces exist outside the public SDK contract and are not
permission-filtered the way plugin subscriptions are: legacy adapter
registrations inside the runtime itself, and unbound raw-broker subscribers
(`RuntimeEventBroker.subscribe(pluginId, ...)` without an admitted owner).
Both are explicit compatibility seams for runtime/test code; they are not
reachable from plugin code and are not part of the SDK contract.

## Compatibility note

The five formerly nested legacy event families
(`ActionInvocationEvent`, `AppearanceChangedEvent`, `BackupCompletedEvent`,
`CubismLogBatchEvent`, `PerformanceSampleEvent`) now implement the top-level
`sdk.event.TurboismEvent` marker, which itself extends the legacy nested
`EventBus.TurboismEvent` marker — so existing subscribers keep working. These
families stay runtime-owned and are not plugin-exportable contract types.

The single-record families gained nested phase records rather than becoming
sealed interfaces: `ActionInvocationEvent` keeps its record shape and adds
`Before`/`On`/`After`, `AppearanceChangedEvent` adds
`Before`/`On`/`After`, `PluginLifecycleEvent` adds `ENABLE`/`DISABLE` phases and
`Before`/`On`/`After`. A subscriber on the record still receives the accepted or
settled fact; a subscriber on a nested state receives only that phase.

Their structural ABI digests change because the digest includes the event's
declared interfaces and inheritance surface. The digest algorithm is
unchanged: it records member type signatures but does not recursively hash
the structure of referenced payload types. Referencing one of these SDK
records from a custom payload therefore does not by itself change that
custom event's pin.

Historical SDK release baselines remain unchanged.
