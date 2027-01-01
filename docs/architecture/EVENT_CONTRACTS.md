# Event Contracts and Stratification

This document defines the architectural contracts, delivery semantics, permission rules, and tier stratification for all events in the Turboism SDK (`dev.turboism.sdk.*`).

## 1. Two-Tier Event Stratification

Every `*Event` type in the SDK belongs explicitly to one of two tiers (in addition to the core event markers `TurboismEvent`, `CancellableEvent`, and `SubscribeEvent`):

### Tier 1: Three-Phase Lifecycle / Operation Events (`Before` / `On` / `After`)

Lifecycle and state-mutation events that bracket an operation or state transition expose nested `Before`, `On`, and `After` phases and implement `TurboismEvent`.

- **`Before`**: Always dispatched **synchronously on the triggering thread** before the target operation or host state transition runs.
<<<<<<< HEAD
  - **Cancellable / transformable `Before` (`DeliveryMode.SYNCHRONOUS_INTERCEPT`, 49 types)**: the 13 mutable object-state `Before` transform states (`ParameterValueEvent.Before`, `PartOpacityEvent.Before`, `PartNameEvent.Before`, `DrawableVisibilityEvent.Before`, `DrawableLockEvent.Before`, `DrawableOpacityEvent.Before`, `DrawableGeometryEvent.Before`, `DeformerVisibilityEvent.Before`, `DeformerLockEvent.Before`, `DeformerOpacityEvent.Before`, `RotationDeformerBaseAngleEvent.Before`, `RotationDeformerFormEvent.Before`, `WarpDeformerGridEvent.Before`), `PluginConfigChangedEvent.Before`, and the 35 pre-veto states (`ActionInvocationEvent.BeforeVeto`, `AnimationParameterBookmarkLifecycleEvent.BeforeVeto`, `AnimationParameterGroupLifecycleEvent.BeforeVeto`, `AnimationResourceLifecycleEvent.BeforeVeto`, `ArtMeshMirrorLifecycleEvent.BeforeVeto`, `AuthoringTransactionLifecycleEvent.BeforeVeto`, `BackupLifecycleEvent.BeforeVeto`, `BlendShapeLifecycleEvent.BeforeVeto`, `DeformBrushLifecycleEvent.BeforeVeto`, `DeformPathLifecycleEvent.BeforeVeto`, `DocumentArchiveLifecycleEvent.BeforeVeto`, `EditSessionLifecycleEvent.BeforeVeto`, `EditorClipboardLifecycleEvent.BeforeVeto`, `EditorExitEvent.BeforeVeto`, `ExportLifecycleEvent.BeforeVeto`, `ExternalAppLinkLifecycleEvent.BeforeVeto`, `HistoryLifecycleEvent.BeforeVeto`, `MeshEditLifecycleEvent.BeforeVeto`, `MirrorRelationLifecycleEvent.BeforeVeto`, `ModelExtensionLifecycleEvent.BeforeVeto`, `ModelObjectLifecycleEvent.BeforeVeto`, `ModelTemplateLifecycleEvent.BeforeVeto`, `ModelingGuideLifecycleEvent.BeforeVeto`, `ModelingSoloLifecycleEvent.BeforeVeto`, `ModelingTempSnapshotLifecycleEvent.BeforeVeto`, `OwViewerLifecycleEvent.BeforeVeto`, `ParameterStructureLifecycleEvent.BeforeVeto`, `PhysicsBakeLifecycleEvent.BeforeVeto`, `PhysicsSettingsLifecycleEvent.BeforeVeto`, `ProjectFileLifecycleEvent.BeforeVeto`, `PsdTextureReplaceLifecycleEvent.BeforeVeto`, `ShapeCopyPasteLifecycleEvent.BeforeVeto`, `TemporaryDeformLifecycleEvent.BeforeVeto`, `TextureAtlasLifecycleEvent.BeforeVeto`, `WorkspaceLifecycleEvent.BeforeVeto`). Dispatched via `RuntimeEventBroker.publishRuntimeCancelable` or `RuntimeEventBroker.publishRuntimeCancellableTransform`, requiring the corresponding intercept/write permission.
  - **Synchronous lifecycle barrier phases (`DeliveryMode.SYNCHRONOUS_LIFECYCLE_BARRIER`, 6 types)**: `EditorExitEvent.{Before,On,After}` and `ProjectFileLifecycleEvent.{Before,On,After}`. Dispatched via `RuntimeEventBroker.publishRuntimeSync` so both Java and Python subscribers complete before the host exit or file operation finishes.
  - **Observational `Before` (`DeliveryMode.SYNCHRONOUS_OBSERVATION`, 39 types)**: `ActionInvocationEvent.Before`, `AnimationParameterBookmarkLifecycleEvent.Before`, `AnimationParameterGroupLifecycleEvent.Before`, `AnimationResourceLifecycleEvent.Before`, `AppearanceChangedEvent.Before`, `ArtMeshMirrorLifecycleEvent.Before`, `AuthoringTransactionLifecycleEvent.Before`, `BackupLifecycleEvent.Before`, `BlendShapeLifecycleEvent.Before`, `CubismOperationLifecycleEvent.Before`, `DeformBrushLifecycleEvent.Before`, `DeformPathLifecycleEvent.Before`, `DocumentArchiveLifecycleEvent.Before`, `EditSessionLifecycleEvent.Before`, `EditorClipboardLifecycleEvent.Before`, `EditorStartupEvent.Before`, `ExportLifecycleEvent.Before`, `ExternalAppLinkLifecycleEvent.Before`, `HistoryLifecycleEvent.Before`, `MeshEditLifecycleEvent.Before`, `MirrorRelationLifecycleEvent.Before`, `ModelExtensionLifecycleEvent.Before`, `ModelObjectLifecycleEvent.Before`, `ModelTemplateLifecycleEvent.Before`, `ModelUpdateEvent.Before`, `ModelingGuideLifecycleEvent.Before`, `ModelingSoloLifecycleEvent.Before`, `ModelingTempSnapshotLifecycleEvent.Before`, `OwViewerLifecycleEvent.Before`, `ParameterStructureLifecycleEvent.Before`, `PhysicsBakeLifecycleEvent.Before`, `PhysicsSettingsLifecycleEvent.Before`, `PluginLifecycleEvent.Before`, `ProjectDocumentLifecycleEvent.Before`, `PsdTextureReplaceLifecycleEvent.Before`, `ShapeCopyPasteLifecycleEvent.Before`, `TemporaryDeformLifecycleEvent.Before`, `TextureAtlasLifecycleEvent.Before`, and `WorkspaceLifecycleEvent.Before`. Dispatched via `RuntimeEventBroker.publishRuntimeSync` for Java subscribers and delivered one-way asynchronously with slow-delivery telemetry for Python subscribers.
=======
  - **Cancellable / transformable `Before` (`DeliveryMode.SYNCHRONOUS_INTERCEPT`, 47 types)**: the 13 mutable object-state `Before` transform states (`ParameterValueEvent.Before`, `PartOpacityEvent.Before`, `PartNameEvent.Before`, `DrawableVisibilityEvent.Before`, `DrawableLockEvent.Before`, `DrawableOpacityEvent.Before`, `DrawableGeometryEvent.Before`, `DeformerVisibilityEvent.Before`, `DeformerLockEvent.Before`, `DeformerOpacityEvent.Before`, `RotationDeformerBaseAngleEvent.Before`, `RotationDeformerFormEvent.Before`, `WarpDeformerGridEvent.Before`), `PluginConfigChangedEvent.Before`, and the 33 pre-veto states (`ActionInvocationEvent.BeforeVeto`, `AnimationParameterBookmarkLifecycleEvent.BeforeVeto`, `AnimationParameterGroupLifecycleEvent.BeforeVeto`, `AnimationResourceLifecycleEvent.BeforeVeto`, `ArtMeshMirrorLifecycleEvent.BeforeVeto`, `AuthoringTransactionLifecycleEvent.BeforeVeto`, `BackupLifecycleEvent.BeforeVeto`, `DeformBrushLifecycleEvent.BeforeVeto`, `DocumentArchiveLifecycleEvent.BeforeVeto`, `EditSessionLifecycleEvent.BeforeVeto`, `EditorClipboardLifecycleEvent.BeforeVeto`, `EditorExitEvent.BeforeVeto`, `ExportLifecycleEvent.BeforeVeto`, `ExternalAppLinkLifecycleEvent.BeforeVeto`, `HistoryLifecycleEvent.BeforeVeto`, `ImportLifecycleEvent.BeforeVeto`, `MeshEditLifecycleEvent.BeforeVeto`, `MirrorRelationLifecycleEvent.BeforeVeto`, `ModelObjectLifecycleEvent.BeforeVeto`, `ModelTemplateLifecycleEvent.BeforeVeto`, `ModelingGuideLifecycleEvent.BeforeVeto`, `ModelingSoloLifecycleEvent.BeforeVeto`, `ModelingTempSnapshotLifecycleEvent.BeforeVeto`, `OwViewerLifecycleEvent.BeforeVeto`, `ParameterStructureLifecycleEvent.BeforeVeto`, `PhysicsBakeLifecycleEvent.BeforeVeto`, `PhysicsSettingsLifecycleEvent.BeforeVeto`, `ProjectFileLifecycleEvent.BeforeVeto`, `PsdTextureReplaceLifecycleEvent.BeforeVeto`, `ShapeCopyPasteLifecycleEvent.BeforeVeto`, `TemporaryDeformLifecycleEvent.BeforeVeto`, `TextureAtlasLifecycleEvent.BeforeVeto`, `WorkspaceLifecycleEvent.BeforeVeto`). Dispatched via `RuntimeEventBroker.publishRuntimeCancelable` or `RuntimeEventBroker.publishRuntimeCancellableTransform`, requiring the corresponding intercept/write permission.
  - **Synchronous lifecycle barrier phases (`DeliveryMode.SYNCHRONOUS_LIFECYCLE_BARRIER`, 6 types)**: `EditorExitEvent.{Before,On,After}` and `ProjectFileLifecycleEvent.{Before,On,After}`. Dispatched via `RuntimeEventBroker.publishRuntimeSync` so both Java and Python subscribers complete before the host exit or file operation finishes.
  - **Observational `Before` (`DeliveryMode.SYNCHRONOUS_OBSERVATION`, 37 types)**: `ActionInvocationEvent.Before`, `AnimationParameterBookmarkLifecycleEvent.Before`, `AnimationParameterGroupLifecycleEvent.Before`, `AnimationResourceLifecycleEvent.Before`, `AppearanceChangedEvent.Before`, `ArtMeshMirrorLifecycleEvent.Before`, `AuthoringTransactionLifecycleEvent.Before`, `BackupLifecycleEvent.Before`, `CubismOperationLifecycleEvent.Before`, `DeformBrushLifecycleEvent.Before`, `DocumentArchiveLifecycleEvent.Before`, `EditSessionLifecycleEvent.Before`, `EditorClipboardLifecycleEvent.Before`, `EditorStartupEvent.Before`, `ExportLifecycleEvent.Before`, `ExternalAppLinkLifecycleEvent.Before`, `HistoryLifecycleEvent.Before`, `ImportLifecycleEvent.Before`, `MeshEditLifecycleEvent.Before`, `MirrorRelationLifecycleEvent.Before`, `ModelObjectLifecycleEvent.Before`, `ModelTemplateLifecycleEvent.Before`, `ModelUpdateEvent.Before`, `ModelingGuideLifecycleEvent.Before`, `ModelingSoloLifecycleEvent.Before`, `ModelingTempSnapshotLifecycleEvent.Before`, `OwViewerLifecycleEvent.Before`, `ParameterStructureLifecycleEvent.Before`, `PhysicsBakeLifecycleEvent.Before`, `PhysicsSettingsLifecycleEvent.Before`, `PluginLifecycleEvent.Before`, `ProjectDocumentLifecycleEvent.Before`, `PsdTextureReplaceLifecycleEvent.Before`, `ShapeCopyPasteLifecycleEvent.Before`, `TemporaryDeformLifecycleEvent.Before`, `TextureAtlasLifecycleEvent.Before`, and `WorkspaceLifecycleEvent.Before`. Dispatched via `RuntimeEventBroker.publishRuntimeSync` for Java subscribers and delivered one-way asynchronously with slow-delivery telemetry for Python subscribers.
>>>>>>> origin/main
- **`On`**: Dispatched when the operation is underway / applied (`ASYNC` except for `EditorExitEvent.On` and `ProjectFileLifecycleEvent.On`, which are `SYNCHRONOUS_LIFECYCLE_BARRIER`).
- **`After`**: Dispatched once the operation has settled, carrying final outcome or error metadata (`ASYNC` except for `EditorExitEvent.After` and `ProjectFileLifecycleEvent.After`, which are `SYNCHRONOUS_LIFECYCLE_BARRIER`).

#### Declarative Delivery Contract (`@TurboismEvent.Delivery`)

Every concrete SDK `TurboismEvent` class declares an explicit `@TurboismEvent.Delivery(TurboismEvent.DeliveryMode)` annotation as the single source of truth for:

- Compile-time annotation processing (`SubscribeEventProcessor`)
- Runtime subscription validation (`RuntimeEventContractCatalog`, `RuntimeEventBroker`, `PluginEventBus`, `EntrypointSubscriberCatalog`, `GeneratedSubscriberCatalogLoader`, `GatewayPermissionPolicy`)
- Runtime event bus publication path checks (`RuntimeEventBroker.publishRuntime*`)
- Python SDK dispatch metadata (`_dispatch_table.py`'s `EVENT_DELIVERY_MODES`) and 3-tier Python gateway routing (`PythonSdkGatewaySession`)

#### Synchronous veto short-circuit

Every `CancellableEvent` `Before` / `BeforeVeto` state shares one cancelled-path contract: `cancel(reason)` is terminal for that invocation. The runtime then publishes **no phase of any family** for it — no `Before`, no `On`, and no `After`, including derived `ProjectDocumentLifecycleEvent` and `CubismOperationLifecycleEvent` phases — and runs no legacy plugin hook. This covers all fifty synchronous veto/transform paths: the thirteen Layer 1 object transform `Before` states, `PluginConfigChangedEvent.Before`, and the thirty-six pre-veto states (`ProjectFileLifecycleEvent.BeforeVeto`, `EditorExitEvent.BeforeVeto`, `ActionInvocationEvent.BeforeVeto`, `BackupLifecycleEvent.BeforeVeto`, `DocumentArchiveLifecycleEvent.BeforeVeto`, `ExportLifecycleEvent.BeforeVeto`, `ImportLifecycleEvent.BeforeVeto`, `ExternalAppLinkLifecycleEvent.BeforeVeto`, `HistoryLifecycleEvent.BeforeVeto`, `EditorClipboardLifecycleEvent.BeforeVeto`, `TextureAtlasLifecycleEvent.BeforeVeto`, `EditSessionLifecycleEvent.BeforeVeto`, `TemporaryDeformLifecycleEvent.BeforeVeto`, `ModelObjectLifecycleEvent.BeforeVeto`, `AuthoringTransactionLifecycleEvent.BeforeVeto`, `PhysicsSettingsLifecycleEvent.BeforeVeto`, `PhysicsBakeLifecycleEvent.BeforeVeto`, `ModelTemplateLifecycleEvent.BeforeVeto`, `MeshEditLifecycleEvent.BeforeVeto`, `PsdTextureReplaceLifecycleEvent.BeforeVeto`, `AnimationResourceLifecycleEvent.BeforeVeto`, `ParameterStructureLifecycleEvent.BeforeVeto`, `ShapeCopyPasteLifecycleEvent.BeforeVeto`, `AnimationParameterBookmarkLifecycleEvent.BeforeVeto`, `AnimationParameterGroupLifecycleEvent.BeforeVeto`, `OwViewerLifecycleEvent.BeforeVeto`, `MirrorRelationLifecycleEvent.BeforeVeto`, `DeformBrushLifecycleEvent.BeforeVeto`, `ModelingGuideLifecycleEvent.BeforeVeto`, `ArtMeshMirrorLifecycleEvent.BeforeVeto`, `ModelingTempSnapshotLifecycleEvent.BeforeVeto`, `ModelingSoloLifecycleEvent.BeforeVeto`, `DeformPathLifecycleEvent.BeforeVeto`, `ModelExtensionLifecycleEvent.BeforeVeto`, `BlendShapeLifecycleEvent.BeforeVeto`, `WorkspaceLifecycleEvent.BeforeVeto`).

An `After` therefore always has its matching `Before`, which is why subscribers that react to `After` must still check `succeeded()` or `confirmed()`: an operation the host rejects or fails *after* the `Before` phase is published as a paired `After` with `succeeded=false` or `confirmed=false`, and that outcome means the document surface did not change. For `BackupLifecycleEvent`, whose `After(BackupCompletedEvent)` contract requires a non-null completion for backward compatibility, a non-fatal failure after `Before` closes the lifecycle with a paired `BackupLifecycleEvent.Failed` terminal event (carrying a sanitized, bounded `failureSummary`) instead of `On`, `After`, or `BackupCompletedEvent`.

#### Post-hoc (`HOST_UI`) observation exception boundary

Some producers only witness a transition the host has already performed. They have no pre-operation interception point, so they publish **`On` and `After` only** — never a fabricated `Before`, and never a new pre-operation bytecode hook. A subscriber treats that pair as a settled snapshot observation, not as a three-phase lifecycle:

- `SelectionObservationPublisher` — a host selection change reported by the woven parameter-row gate publishes `SelectionChangedEvent` plus `CubismOperationLifecycleEvent` `On`/`After` for `CHANGE_SELECTION`, and `RELOAD_DOCUMENT` / `REINITIALIZE_MODEL` on document reload and model reinitialization.
- `RuntimeProjectWorkTimeService` — `ProjectWorkTimeChangedEvent` and the `ProjectWorkTimeService` baseline snapshot the host work timer.
- `TextureAtlasLifecycleEvents.reinitializeTextureAtlas` — a host-observed atlas reinitialization publishes `CubismOperationLifecycleEvent` `On`/`After` with `HOST_UI`.
- `ProjectDocumentLifecycleEvents.switchedDocument` — an observed active-document identity change publishes `ProjectDocumentLifecycleEvent` `On`/`After` plus the semantic `SWITCH_DOCUMENT` `On`/`After`.
- `NativeEditIngress` — `observeRecordedEntry()` publishes post-commit `HistoryLifecycleEvent` `On`/`After`; the separately verified edit-begin hook is what publishes the pre-commit `Before`.

This boundary is an exception, not a gap. Every event family that brackets a controllable operation — `AppearanceChangedEvent`, `CubismOperationLifecycleEvent` for runtime-owned document and model operations, `EditorClipboardLifecycleEvent`, `ProjectDocumentLifecycleEvent`, `ProjectFileLifecycleEvent`, and `TextureAtlasLifecycleEvent` — publishes a synchronous `Before` before the runtime-owned operation runs, while a post-hoc observation cannot precede or veto the host transition it reports. `sdk/event-coverage.md` documents the same split for native origins.

#### Complete Tier 1 Inventory (54 families)

| Event Family | Package | `Before` Dispatch Mode |
| --- | --- | --- |
| `ActionInvocationEvent` | `dev.turboism.sdk.action` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `AppearanceChangedEvent` | `dev.turboism.sdk.appearance` | Synchronous observation (`publishRuntimeSync`) |
| `PluginConfigChangedEvent` | `dev.turboism.sdk.config` | Synchronous cancellable (`publishRuntimeCancelable`) |
| `DocumentArchiveLifecycleEvent` | `dev.turboism.sdk.cubism.archive` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `BackupLifecycleEvent` | `dev.turboism.sdk.cubism.backup` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `ExportLifecycleEvent` | `dev.turboism.sdk.cubism.export` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `AnimationParameterBookmarkLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `AnimationParameterGroupLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `AnimationResourceLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `ArtMeshMirrorLifecycleEvent` | `dev.turboism.sdk.cubism.modeling` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `AuthoringTransactionLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `BlendShapeLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `CubismOperationLifecycleEvent` | `dev.turboism.sdk.cubism.event` | Synchronous observation (`publishRuntimeSync`) |
| `DeformBrushLifecycleEvent` | `dev.turboism.sdk.cubism.modeling` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `DeformPathLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `DeformerLockEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `DeformerOpacityEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `DeformerVisibilityEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `DrawableGeometryEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `DrawableLockEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `DrawableOpacityEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `DrawableVisibilityEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `EditSessionLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `EditorClipboardLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `EditorExitEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_LIFECYCLE_BARRIER` (`publishRuntimeSync` for all 3 phases; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `EditorStartupEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSyncRetained` for `Before`, retained `On`/`After`) |
| `ExternalAppLinkLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `HistoryLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `ImportLifecycleEvent` | `dev.turboism.sdk.cubism.export` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `MeshEditLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `MirrorRelationLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `ModelExtensionLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `ModelObjectLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `ModelTemplateLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `ModelUpdateEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`) |
| `ModelingGuideLifecycleEvent` | `dev.turboism.sdk.cubism.modeling` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `ModelingSoloLifecycleEvent` | `dev.turboism.sdk.cubism.modeling` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `ModelingTempSnapshotLifecycleEvent` | `dev.turboism.sdk.cubism.modeling` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `OwViewerLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `ParameterStructureLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `ParameterValueEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_INTERCEPT` (`publishRuntimeCancellableTransform`) |
| `PartNameEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_INTERCEPT` (`publishRuntimeCancellableTransform`) |
| `PartOpacityEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_INTERCEPT` (`publishRuntimeCancellableTransform`) |
| `PhysicsBakeLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `PhysicsSettingsLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `ProjectDocumentLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`) |
| `ProjectFileLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_LIFECYCLE_BARRIER` (`publishRuntimeSync` for all 3 phases; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `PsdTextureReplaceLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `RotationDeformerBaseAngleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_INTERCEPT` (`publishRuntimeCancellableTransform`) |
| `RotationDeformerFormEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_INTERCEPT` (`publishRuntimeCancellableTransform`) |
| `ShapeCopyPasteLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `TemporaryDeformLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `TextureAtlasLifecycleEvent` | `dev.turboism.sdk.cubism.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |
| `WarpDeformerGridEvent` | `dev.turboism.sdk.cubism.event` | Synchronous transform (`publishRuntimeCancellableTransform`) |
| `PluginLifecycleEvent` | `dev.turboism.sdk.runtime` | Synchronous observation (`publishRuntimeSync`) |
| `WorkspaceLifecycleEvent` | `dev.turboism.sdk.ui.workspace.event` | `SYNCHRONOUS_OBSERVATION` (`publishRuntimeSync`; `BeforeVeto` is `SYNCHRONOUS_INTERCEPT`) |

### Tier 2: Single-Point Fact / Telemetry / Carrier Events

Single-point events report immutable facts, telemetry samples, state snapshots, or value/input payloads. They intentionally do **not** declare artificial `Before` / `On` / `After` wrappers.

#### EventBus-Deliverable Single-Point Events (`implements TurboismEvent`, 19 types)

- **State / Snapshot / Domain Facts**:
  - `BackupCompletedEvent` (`dev.turboism.sdk.cubism.backup`)
  - `CubismActivityChangedEvent` (`dev.turboism.sdk.cubism.event`)
  - `ExternalAppLinkStateChangedEvent` (`dev.turboism.sdk.cubism.event`)
  - `SelectionChangedEvent` (`dev.turboism.sdk.cubism.event`)
  - `MirrorConflictEvent` (`dev.turboism.sdk.cubism.mirror`) — published on `EventBus` and bridged asynchronously to `MirrorRelationListener`
  - `MirrorParametersAutoMappedEvent` (`dev.turboism.sdk.cubism.mirror`) — published on `EventBus` and bridged asynchronously to `MirrorRelationListener`
  - `MirrorRelationHealthEvent` (`dev.turboism.sdk.cubism.mirror`) — published on `EventBus` and bridged asynchronously to `MirrorRelationListener`
  - `PreviewFocusEvent` (`dev.turboism.sdk.cubism.preview`) — retained on `EventBus` alongside `RuntimePreviewFrameService.subscribeFocusChanges`
  - `RecentPreviewCapturedEvent` (`dev.turboism.sdk.cubism.recentpreview`)
  - `RecentPreviewDeletedEvent` (`dev.turboism.sdk.cubism.recentpreview`)
  - `ProjectWorkTimeChangedEvent` (`dev.turboism.sdk.cubism.worktime`)
  - `HostPanelSurfaceEvent` (`dev.turboism.sdk.ui.surface`) — retained on `EventBus` alongside `PhysicsEditorCoordinator.subscribeSurfaces`
  - `HostTableEvent` (`dev.turboism.sdk.ui.table`) — retained on `EventBus` alongside `PhysicsEditorCoordinator.subscribeTables`
  - `SceneTableHeaderClickEvent` (`dev.turboism.sdk.ui.table`)
  - `SceneTableItemOrderEvent` (`dev.turboism.sdk.ui.table`)
  - `SceneTableSnapshotEvent` (`dev.turboism.sdk.ui.table`) — retained on `EventBus`
- **Telemetry / Diagnostics / Plugin-Defined**:
  - `PerformanceSampleEvent` (`dev.turboism.sdk.performance`)
  - `CubismLogBatchEvent` (`dev.turboism.sdk.runtime`)
  - `PluginCustomEvent` (`dev.turboism.sdk.event`) — contracted cross-plugin envelope event; declarative Java subscriptions must specify both non-blank `providerId` and `eventId` via `@SubscribeEvent(providerId = "...", eventId = "...")` (or subscribe imperatively via `EventBus.subscribeCustom(providerId, eventId, ...)`). Bare `@SubscribeEvent` subscriptions on `PluginCustomEvent`, partial/blank topic attributes, and topic attributes on non-`PluginCustomEvent` parameters are rejected at compile time by `SubscribeEventProcessor` and at runtime by `GeneratedSubscriberCatalogLoader` and `EntrypointSubscriberCatalog`.

#### Value / Input Payload Carriers (Non-`EventBus`, 3 types)

These types are callback/payload carriers rather than `EventBus` events:

- `UiActionEvent` (`dev.turboism.sdk.action`) — action execution payload passed to `ActionHandler`
- `CubismOperationEvent` (`dev.turboism.sdk.cubism.event`) — operation snapshot carried inside `CubismOperationLifecycleEvent`
- `TemporaryDeformPointerEvent` (`dev.turboism.sdk.cubism.temporarydeform`) — pointer callback payload for `TemporaryDeformSession`

## 2. Delivery Guarantees and Lifecycle Semantics

1. **Synchronous `Before` Dispatch (`publishRuntimeSync`)**:
   - Executes directly on the caller's thread using `EventOwnerMailbox.beginSynchronousDeliverySnapshot` and `EventDeliveryPipeline.mayDeliver` so unload barriers and lifecycle state checks are honored.
   - Exceptions thrown by any subscriber are isolated (`SUBSCRIBER_FAILED` diagnostic) and never prevent subsequent subscribers or the host operation from running.
   - Slow subscribers exceeding the broker's slow-delivery threshold emit a deduplicated `SUBSCRIBER_SLOW` diagnostic via `EventDeliveryDiagnostics` without interrupting the subscriber.
2. **Synchronous Lifecycle Barriers (`EditorExitEvent` & `ProjectFileLifecycleEvent`)**:
   - `EditorExitEvent.{Before,On,After}` and `ProjectFileLifecycleEvent.{Before,On,After}` declare `DeliveryMode.SYNCHRONOUS_LIFECYCLE_BARRIER` and are dispatched synchronously via `publishRuntimeSync` so both Java and Python plugins complete before the JVM exits or the file operation settles.
   - Before publishing `EditorExitEvent.BeforeVeto`, `EditorLifecycleCoordinator.beginExit` drains earlier asynchronous deliveries via `RuntimeEventBroker.awaitPendingDeliveries`. When invoked on the Swing EDT, `awaitPendingDeliveries` (and owner `awaitQuiescence`) cooperatively claims and executes ready `EventThreadAffinity.UI` hand-offs inline with idempotent single-execution protection, reentrancy guards, and a shared bounded deadline while event-driven waiting for background `EventThreadAffinity.ASYNC` worker drains to settle or hand off further UI deliveries. This prevents EDT self-deadlock while preserving exception isolation, delivery-time authorization, and fair draining across healthy mailboxes even when an unrelated mailbox is blocked.
   - Python synchronous barrier calls enforce bounded timeouts and immediately abort if the gateway session or companion worker closes during shutdown or plugin unload, preventing shutdown deadlocks.
3. **Thread Affinity (`EventThreadAffinity.UI`)**:
   - `EventThreadAffinity.UI` is strictly rejected at compile time (`SubscribeEventProcessor`) and across all runtime subscription entrypoints for every synchronous event (`isSynchronous() == true`) and for every supertype or sealed family root containing synchronous subtypes (`TurboismEvent`, `EventBus.TurboismEvent`, `CancellableEvent`, and Tier 1 sealed family roots). There is no silent fallback to asynchronous delivery.
   - Hand-offs from background event workers to `SwingUtilities.invokeLater` are tracked by managed idempotent handles so each UI delivery executes at most once on the EDT whether dispatched by Swing's event queue or claimed inline during an EDT lifecycle barrier or quiescence wait.
4. **Tiered Python Plugin Delivery (`PythonSdkGatewaySession`)**:
   - **Tier 1 (`SYNCHRONOUS_INTERCEPT`)**: synchronous blocking so vetoes and candidate mutations propagate to `RuntimeEventBroker`.
   - **Tier 2 (`SYNCHRONOUS_LIFECYCLE_BARRIER`)**: synchronous barrier for `EditorExitEvent.{Before,On,After}` and `ProjectFileLifecycleEvent.{Before,On,After}` with bounded timeouts and shutdown/unload abort protection.
   - **Tier 3 (`SYNCHRONOUS_OBSERVATION` and `ASYNC`)**: one-way asynchronous delivery with slow-delivery and failure telemetry, avoiding EDT blocking on high-frequency observational events.
5. **Retained Late-Subscriber Replay (`publishRuntimeRetained` / `publishRuntimeSyncRetained`)**:
   - `EditorStartupEvent.Before` (via `publishRuntimeSyncRetained`), `EditorStartupEvent.On`, `EditorStartupEvent.After`, `SceneTableSnapshotEvent`, `PreviewFocusEvent`, `HostTableEvent`, and `HostPanelSurfaceEvent` are retained in `RuntimeEventBroker` so plugins enabled after initial startup, scene-table snapshot publication, or surface discovery still observe the current state once upon activation.
6. **Permission Alignment**:
   - Observational `Before` events (including `CubismOperationLifecycleEvent.Before` and `ModelUpdateEvent.Before`) require only the corresponding read/observe permission (`turboism.cubism.model.observe`), never an intercept permission.
   - All runtime-owned events (including the 6 bridged domain events) are registered in `RuntimeEventContractCatalog` so plugins cannot forge them via `EventBus.publish`.
7. **Declarative Custom Envelope Subscriptions (`PluginCustomEvent`)**:
   - Java plugins declare custom topic subscriptions with `@SubscribeEvent(providerId = "...", eventId = "...")` on a `PluginCustomEvent` parameter, matching Python's `@subscribe_event(provider_id=..., event_id=...)`.
   - `SubscribeEventProcessor` enforces at compile time that `providerId` and `eventId` are provided as a non-blank pair exclusively on `PluginCustomEvent` parameters, rejects bare `@SubscribeEvent` on `PluginCustomEvent`, and emits `EventSubscriberRegistrar.registerCustom(...)` in generated subscriber catalogs.
   - Both `GeneratedSubscriberCatalogLoader` and the reflection fallback `EntrypointSubscriberCatalog` enforce the same rules before descriptor construction, and `RuntimeEventBroker.registerAnnotated` authorizes every custom descriptor through `PublicEventRouteCatalog.requireCustomSubscription`.

## 3. Rules for Adding New SDK Events

1. Decide whether the new event represents a **Tier 1** lifecycle/operation transition (must implement `TurboismEvent` and declare `Before`, `On`, `After`, with `Before` dispatched synchronously) or a **Tier 2** single-point fact/telemetry/carrier event.
2. Annotate every concrete `TurboismEvent` class with an explicit `@TurboismEvent.Delivery(TurboismEvent.DeliveryMode)` matching its runtime publication path.
3. Register the new event class in `SdkEventStratificationContractTest` and update this document.
4. If the event is runtime-owned (`implements TurboismEvent`), register it in both `RuntimeEventContractCatalog` and `EventSubscriptionPermissionCatalog`.
