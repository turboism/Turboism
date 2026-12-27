# Event Contracts and Stratification

This document defines the architectural contracts, delivery semantics, permission rules, and tier stratification for all events in the Turboism SDK (`dev.turboism.sdk.*`).

## 1. Two-Tier Event Stratification

Every `*Event` type in the SDK belongs explicitly to one of two tiers (in addition to the core event markers `TurboismEvent`, `CancellableEvent`, and `SubscribeEvent`):

### Tier 1: Three-Phase Lifecycle / Operation Events (`Before` / `On` / `After`)

Lifecycle and state-mutation events that bracket an operation or state transition expose nested `Before`, `On`, and `After` phases and implement `TurboismEvent`.

- **`Before`**: Always dispatched **synchronously on the triggering thread** before the target operation or host state transition runs.
  - **Cancellable / transformable `Before`** (e.g., `PluginConfigChangedEvent.Before`, `ParameterValueEvent.Before`, `PartOpacityEvent.Before`, `PartNameEvent.Before`, `DrawableVisibilityEvent.Before`, `DrawableLockEvent.Before`, `DrawableOpacityEvent.Before`, `DrawableGeometryEvent.Before`, `DeformerVisibilityEvent.Before`, `DeformerLockEvent.Before`, `DeformerOpacityEvent.Before`, `RotationDeformerBaseAngleEvent.Before`, `RotationDeformerFormEvent.Before`, `WarpDeformerGridEvent.Before`): dispatched via `RuntimeEventBroker.publishRuntimeCancelable` or `RuntimeEventBroker.publishRuntimeCancellableTransform`, requiring the corresponding intercept/write permission.
  - **Observational `Before`** (e.g., `ActionInvocationEvent.Before`, `AppearanceChangedEvent.Before`, `BackupLifecycleEvent.Before`, `CubismOperationLifecycleEvent.Before`, `EditSessionLifecycleEvent.Before`, `EditorClipboardLifecycleEvent.Before`, `EditorExitEvent.Before`, `EditorStartupEvent.Before`, `ExportLifecycleEvent.Before`, `HistoryLifecycleEvent.Before`, `ModelUpdateEvent.Before`, `PluginLifecycleEvent.Before`, `ProjectDocumentLifecycleEvent.Before`, `ProjectFileLifecycleEvent.Before`, `TemporaryDeformLifecycleEvent.Before`, `TextureAtlasLifecycleEvent.Before`): dispatched via `RuntimeEventBroker.publishRuntimeSync`, requiring only the corresponding read/observe permission (never an intercept permission).
- **`On`**: Dispatched when the operation is underway / applied.
- **`After`**: Dispatched once the operation has settled (carrying final outcome or error metadata).

#### Synchronous veto short-circuit

Every `CancellableEvent` `Before` state shares one cancelled-path contract: `cancel(reason)` is terminal for that invocation. The runtime then publishes **no phase of any family** for it — no `Before`, no `On`, and no `After`, including derived `ProjectDocumentLifecycleEvent` and `CubismOperationLifecycleEvent` phases — and runs no legacy plugin hook. This covers all twenty-three synchronous veto paths: the thirteen Layer 1 object transform `Before` states, the two project/exit pre-veto states (`ProjectFileLifecycleEvent.BeforeVeto`, `EditorExitEvent.BeforeVeto`), the three action/backup/export pre-veto states (`ActionInvocationEvent.BeforeVeto`, `BackupLifecycleEvent.BeforeVeto`, `ExportLifecycleEvent.BeforeVeto`), the three hook-family pre-veto states (`HistoryLifecycleEvent.BeforeVeto`, `EditorClipboardLifecycleEvent.BeforeVeto`, `TextureAtlasLifecycleEvent.BeforeVeto`), and the two session-lifecycle pre-veto states (`EditSessionLifecycleEvent.BeforeVeto`, `TemporaryDeformLifecycleEvent.BeforeVeto`).

An `After` therefore always has its matching `Before`, which is why subscribers that react to `After` must still check `succeeded()` or `confirmed()`: an operation the host rejects or fails *after* the `Before` phase is published as a paired `After` with `succeeded=false` or `confirmed=false`, and that outcome means the document surface did not change.

#### Post-hoc (`HOST_UI`) observation exception boundary

Some producers only witness a transition the host has already performed. They have no pre-operation interception point, so they publish **`On` and `After` only** — never a fabricated `Before`, and never a new pre-operation bytecode hook. A subscriber treats that pair as a settled snapshot observation, not as a three-phase lifecycle:

- `SelectionObservationPublisher` — a host selection change reported by the woven parameter-row gate publishes `SelectionChangedEvent` plus `CubismOperationLifecycleEvent` `On`/`After` for `CHANGE_SELECTION`, and `RELOAD_DOCUMENT` / `REINITIALIZE_MODEL` on document reload and model reinitialization.
- `RuntimeProjectWorkTimeService` — `ProjectWorkTimeChangedEvent` and the `ProjectWorkTimeService` baseline snapshot the host work timer.
- `TextureAtlasLifecycleEvents.reinitializeTextureAtlas` — a host-observed atlas reinitialization publishes `CubismOperationLifecycleEvent` `On`/`After` with `HOST_UI`.
- `ProjectDocumentLifecycleEvents.switchedDocument` — an observed active-document identity change publishes `ProjectDocumentLifecycleEvent` `On`/`After` plus the semantic `SWITCH_DOCUMENT` `On`/`After`.
- `NativeEditIngress` — `observeRecordedEntry()` publishes post-commit `HistoryLifecycleEvent` `On`/`After`; the separately verified edit-begin hook is what publishes the pre-commit `Before`.

This boundary is an exception, not a gap. Every event family that brackets a controllable operation — `AppearanceChangedEvent`, `CubismOperationLifecycleEvent` for runtime-owned document and model operations, `EditorClipboardLifecycleEvent`, `ProjectDocumentLifecycleEvent`, `ProjectFileLifecycleEvent`, and `TextureAtlasLifecycleEvent` — publishes a synchronous `Before` before the runtime-owned operation runs, while a post-hoc observation cannot precede or veto the host transition it reports. `sdk/event-coverage.md` documents the same split for native origins.

#### Complete Tier 1 Inventory (30 families)

| Event Family | Package | `Before` Dispatch Mode |
| --- | --- | --- |
| `ActionInvocationEvent` | `dev.turboism.sdk.action` | Synchronous observation (`publishRuntimeSync`) |
| `AppearanceChangedEvent` | `dev.turboism.sdk.appearance` | Synchronous observation (`publishRuntimeSync`) |
| `PluginConfigChangedEvent` | `dev.turboism.sdk.config` | Synchronous cancellable (`publishRuntimeCancelable`) |
| `BackupLifecycleEvent` | `dev.turboism.sdk.cubism.backup` | Synchronous observation (`publishRuntimeSync`) |
| `ExportLifecycleEvent` | `dev.turboism.sdk.cubism.export` | Synchronous observation (`publishRuntimeSync`) |
| `CubismOperationLifecycleEvent` | `dev.turboism.sdk.cubism.event` | Synchronous observation (`publishRuntimeSync`) |
| `DeformerLockEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `DeformerOpacityEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `DeformerVisibilityEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `DrawableGeometryEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `DrawableLockEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `DrawableOpacityEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `DrawableVisibilityEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `EditSessionLifecycleEvent` | `dev.turboism.sdk.cubism.event` | Synchronous observation (`publishRuntimeSync`) |
| `EditorClipboardLifecycleEvent` | `dev.turboism.sdk.cubism.event` | Synchronous observation (`publishRuntimeSync`) |
| `EditorExitEvent` | `dev.turboism.sdk.cubism.event` | Synchronous observation (`publishRuntimeSync` for all 3 phases) |
| `EditorStartupEvent` | `dev.turboism.sdk.cubism.event` | Synchronous observation (`publishRuntimeSync` for `Before`, retained `After`) |
| `HistoryLifecycleEvent` | `dev.turboism.sdk.cubism.event` | Synchronous observation (`publishRuntimeSync`) |
| `ModelUpdateEvent` | `dev.turboism.sdk.cubism.event` | Synchronous observation (`publishRuntimeSync`) |
| `ParameterValueEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `PartNameEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `PartOpacityEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `ProjectDocumentLifecycleEvent` | `dev.turboism.sdk.cubism.event` | Synchronous observation (`publishRuntimeSync`) |
| `ProjectFileLifecycleEvent` | `dev.turboism.sdk.cubism.event` | Synchronous observation (`publishRuntimeSync`) |
| `RotationDeformerBaseAngleEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `RotationDeformerFormEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `TemporaryDeformLifecycleEvent` | `dev.turboism.sdk.cubism.event` | Synchronous observation (`publishRuntimeSync`) |
| `TextureAtlasLifecycleEvent` | `dev.turboism.sdk.cubism.event` | Synchronous observation (`publishRuntimeSync`) |
| `WarpDeformerGridEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `PluginLifecycleEvent` | `dev.turboism.sdk.runtime` | Synchronous observation (`publishRuntimeSync`) |

### Tier 2: Single-Point Fact / Telemetry / Carrier Events

Single-point events report immutable facts, telemetry samples, state snapshots, or value/input payloads. They intentionally do **not** declare artificial `Before` / `On` / `After` wrappers.

#### EventBus-Deliverable Single-Point Events (`implements TurboismEvent`, 17 types)

- **State / Snapshot / Domain Facts**:
  - `BackupCompletedEvent` (`dev.turboism.sdk.cubism.backup`)
  - `CubismActivityChangedEvent` (`dev.turboism.sdk.cubism.event`)
  - `ExternalAppLinkStateChangedEvent` (`dev.turboism.sdk.cubism.event`)
  - `SelectionChangedEvent` (`dev.turboism.sdk.cubism.event`)
  - `MirrorConflictEvent` (`dev.turboism.sdk.cubism.mirror`) — dual-published alongside `MirrorRelationListener`
  - `MirrorRelationHealthEvent` (`dev.turboism.sdk.cubism.mirror`) — dual-published alongside `MirrorRelationListener`
  - `PreviewFocusEvent` (`dev.turboism.sdk.cubism.preview`) — retained on `EventBus` alongside `RuntimePreviewFrameService.subscribeFocusChanges`
  - `RecentPreviewCapturedEvent` (`dev.turboism.sdk.cubism.recentpreview`)
  - `RecentPreviewDeletedEvent` (`dev.turboism.sdk.cubism.recentpreview`)
  - `ProjectWorkTimeChangedEvent` (`dev.turboism.sdk.cubism.worktime`)
  - `HostPanelSurfaceEvent` (`dev.turboism.sdk.ui.surface`) — retained on `EventBus` alongside `PhysicsEditorCoordinator.subscribeSurfaces`
  - `HostTableEvent` (`dev.turboism.sdk.ui.table`) — retained on `EventBus` alongside `PhysicsEditorCoordinator.subscribeTables`
  - `SceneTableHeaderClickEvent` (`dev.turboism.sdk.ui.table`)
  - `SceneTableItemOrderEvent` (`dev.turboism.sdk.ui.table`)
  - `SceneTableSnapshotEvent` (`dev.turboism.sdk.ui.table`)
- **Telemetry / Diagnostics / Plugin-Defined**:
  - `PerformanceSampleEvent` (`dev.turboism.sdk.performance`)
  - `CubismLogBatchEvent` (`dev.turboism.sdk.runtime`)
  - `PluginCustomEvent` (`dev.turboism.sdk.event`)

#### Value / Input Payload Carriers (Non-`EventBus`, 3 types)

These types are callback/payload carriers rather than `EventBus` events:

- `UiActionEvent` (`dev.turboism.sdk.action`) — action execution payload passed to `ActionHandler`
- `CubismOperationEvent` (`dev.turboism.sdk.cubism.event`) — operation snapshot carried inside `CubismOperationLifecycleEvent`
- `TemporaryDeformPointerEvent` (`dev.turboism.sdk.cubism.temporarydeform`) — pointer callback payload for `TemporaryDeformSession`

## 2. Delivery Guarantees and Lifecycle Semantics

1. **Synchronous `Before` Dispatch (`publishRuntimeSync`)**:
   - Executes directly on the caller's thread using `EventOwnerGenerations.OwnerMailbox.beginSynchronousDeliverySnapshot` and `EventDeliveryPipeline.mayDeliver` so unload barriers and lifecycle state checks are honored.
   - Exceptions thrown by any subscriber are isolated (`SUBSCRIBER_FAILED` diagnostic) and never prevent subsequent subscribers or the host operation from running.
   - Slow subscribers exceeding the broker's slow-delivery threshold emit a deduplicated `SUBSCRIBER_SLOW` diagnostic via `EventDeliveryDiagnostics` without interrupting the subscriber.
2. **Synchronous Editor Exit (`EditorExitEvent`)**:
   - `EditorExitEvent.Before`, `EditorExitEvent.On`, and `EditorExitEvent.After` are all dispatched synchronously via `publishRuntimeSync` so plugins always receive exit notifications before the JVM shuts down.
3. **Retained Late-Subscriber Replay (`publishRuntimeRetained`)**:
   - `EditorStartupEvent.After`, `PreviewFocusEvent`, `HostTableEvent`, and `HostPanelSurfaceEvent` are retained in `RuntimeEventBroker` so plugins enabled after initial startup or surface discovery still observe the current state once upon activation.
4. **Permission Alignment**:
   - Observational `Before` events (including `CubismOperationLifecycleEvent.Before` and `ModelUpdateEvent.Before`) require only the corresponding read/observe permission (`turboism.cubism.model.observe`), never an intercept permission.
   - All runtime-owned events (including the 5 bridged domain events) are registered in `RuntimeEventContractCatalog` so plugins cannot forge them via `EventBus.publish`.

## 3. Rules for Adding New SDK Events

1. Decide whether the new event represents a **Tier 1** lifecycle/operation transition (must implement `TurboismEvent` and declare `Before`, `On`, `After`, with `Before` dispatched synchronously) or a **Tier 2** single-point fact/telemetry/carrier event.
2. Register the new event class in `SdkEventStratificationContractTest` and update this document.
3. If the event is runtime-owned (`implements TurboismEvent`), register it in both `RuntimeEventContractCatalog` and `EventSubscriptionPermissionCatalog`.
