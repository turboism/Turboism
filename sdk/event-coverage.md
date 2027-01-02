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
  transitions with the entry count and cursor position; the observation phases
  require `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.history.intercept`.
- `sdk.cubism.event.EditorClipboardLifecycleEvent` — native Copy/Cut/Paste
  command, shortcut and button actions; text-field edits are filtered out. The
  observation phases require `turboism.cubism.model.observe` and the synchronous
  `BeforeVeto` state requires `turboism.cubism.clipboard.intercept`.
- `sdk.cubism.event.EditSessionLifecycleEvent` — external edit-session open,
  commit, cancel, and force-cancel transitions; the observation phases require
  `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.edit-session.intercept`.
- `sdk.cubism.event.TemporaryDeformLifecycleEvent` — custom temporary deform
  tool register, unregister, activate, deactivate, host unbind, and host switch
  to native transitions; the observation phases require
  `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.temporary-deform.intercept`.
- `sdk.cubism.event.ModelObjectLifecycleEvent` — programmatic model-object
  `CREATE`, `DELETE`, `DELETE_AND_REFLECT_TO_CHILDREN`, `RENAME`, `REPARENT`,
  `SET_ID`, `REPLACE_CLIP_MASKS`, and `SHIFT_DRAW_ORDERS` operations across
  both `ModelObjectService` and direct `CubismModel` write boundaries
  (`Drawables`, `Parts`, `Deformers`, `Glues`, `ArtPaths`, `Aliases`,
  `renameDeformers`, `renameObjects`, `replaceArtMeshClipMasks`,
  `shiftDrawOrders`, and their individual object handles, with thread-local
  re-entrancy guards preventing double publication); the observation phases
  require `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.model-object.intercept`.
- `sdk.cubism.event.AuthoringTransactionLifecycleEvent` — root authoring
  transaction `EXECUTE` and `DRY_RUN` lifecycles (`COMMITTED`, `NO_CHANGE`,
  `ROLLED_BACK`, `RECOVERY_FAILED`); the observation phases require
  `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.authoring-transaction.intercept`.
- `sdk.cubism.event.PhysicsSettingsLifecycleEvent` — physics-settings document
  replacement and simulator configuration writes (`REPLACE`, `APPLY_PRESET`,
  `ADJUST_OUTPUT_SCALE`, `IMPORT_JSON`, `RESET_CALCULATION_FPS`,
  `CLEAN_INVALID_PARAMETERS`, `SIMULATE_TRANSIENT`, `SIMULATE` when
  `applyToLiveOutputs == true`); the observation phases require
  `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.physics-settings.intercept`.
- `sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent` — physics simulator preset
  store, cursor tracking, parameter reset, scene-blending playlist, random-pose,
  and window lifecycle mutations (`CREATE_PRESET`, `UPDATE_PRESET`,
  `RENAME_PRESET`, `DELETE_PRESET`, `IMPORT_PRESETS_XML`, `RESET_PRESETS`,
  `REPLACE_CURSOR_TRACKING_SETTINGS`, `RESET_PARAMETERS_TO_DEFAULT`,
  `MANAGE_PLAYLISTS`, `UPDATE_RANDOM_POSE_CONFIG`, `EXECUTE_RANDOM_POSE`,
  `OPEN_WINDOW`, `CLOSE_WINDOW`, `CONFIGURE_WINDOW`); the observation phases
  require `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.physics-simulator.intercept`.
- `sdk.cubism.event.PhysicsBakeLifecycleEvent` — synchronous (`SYNC`) and
  event-driven asynchronous (`ASYNC`) physics baking into animation timelines;
  the observation phases require `turboism.cubism.model.observe` and the
  synchronous `BeforeVeto` state requires
  `turboism.cubism.physics-bake.intercept`.
- `sdk.cubism.event.ModelTemplateLifecycleEvent` — model template `CREATE`,
  `IMPORT`, `DELETE`, `APPLY`, and `APPLY_FILE` operations; the observation phases require
  `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.model-template.intercept`.
- `sdk.cubism.event.MeshEditLifecycleEvent` — direct mesh-edit mutations
  (`ADD_POINTS`, `DELETE_POINTS`, `MOVE_POINTS`, `ADD_EDGES`, `DELETE_EDGES`)
  plus direct `Drawable` and modeling mesh-command mutations
  (`RESIZE_WITH_SCALE`, `FIT_CONTOUR`, `AUTO_CONNECT`, `RESET_MESH`,
  `GENERATE_MESH`); the observation phases require `turboism.cubism.model.observe`
  and the synchronous `BeforeVeto` state requires `turboism.cubism.mesh-edit.intercept`.
- `sdk.cubism.event.PsdTextureReplaceLifecycleEvent` — staged PSD raw-image
  replacement (`REPLACE_WITH_STAGED_PSD`) and direct PSD re-import raw-image
  replacement (`REIMPORT_PSD_REPLACE_RAW_IMAGES`); the observation phases require
  `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.psd-replace.intercept`.
- `sdk.cubism.event.AnimationResourceLifecycleEvent` — animation model
  replacement and resource-tree edits (`REPLACE_MODEL`,
  `REPLACE_MODEL_RESOURCE`, `RENAME_RESOURCE`, `RELINK_RESOURCE`,
  `CREATE_GROUP`, `RENAME_GROUP`, `MOVE_ENTRY`, `REMOVE_GROUP`); the
  observation phases require `turboism.cubism.model.observe` and the
  synchronous `BeforeVeto` state requires
  `turboism.cubism.animation-resource.intercept`.
- `sdk.cubism.animation.AnimationTimelineLifecycleEvent` — animation timeline
  write operations across document, scene, track, attribute, and form-animation
  scopes (`CREATE_SCENE`, `DUPLICATE_SCENE`, `REORDER_SCENE`, `DELETE_SCENE`,
  `SET_DOCUMENT_SETTINGS`, `SEEK_PLAYHEAD`, `ACTIVATE_SCENE`, `RENAME_SCENE`,
  `SET_SCENE_PROPERTY`, `SET_MARKER`, `REMOVE_MARKER`, `ADD_TRACK`,
  `REMOVE_TRACK`, `REORDER_TRACK`, `APPLY_TEMPLATE`, `APPLY_KEYFRAME_BATCH`,
  `RETIME_SELECTION`, `PASTE_KEYS_WITH_CURVES`, `APPLY_CYCLIC_PHASE_OFFSET`,
  `SET_TRACK_PROPERTY`, `SHIFT_TRACK`, `ADD_CHILD_TRACK`, `MOVE_CHILD_TRACK`,
  `REMOVE_CHILD_TRACK`, `BIND_TRACK_ASSET`, `SET_TEXT_STYLE`,
  `SET_USER_DATA_EVENT`, `REMOVE_USER_DATA_EVENT`, `SET_PARAMETER_KEYFRAMES`,
  `SET_TRACK_EFFECT`, `SET_SCENE_TRACK_SETTING`, `UPDATE_TEMP_MOTION_SYNC`,
  `SET_ATTRIBUTE_PROPERTY`, `SET_KEYFRAME`, `SET_KEYFRAMES_BATCH`,
  `REMOVE_KEYFRAME`, `OFFSET_KEYFRAMES`, `SCALE_KEYFRAME_TIMES`,
  `QUANTIZE_KEYFRAMES`, `COPY_KEYFRAMES`, `APPLY_CURVE_TYPE`,
  `SET_BEZIER_HANDLES`, `SET_POINT_CORNER`, `SET_FADE_MILLIS`,
  `BAKE_EVALUATED_KEYFRAMES`, `CREATE_FORM_KEYFRAME`, `UPDATE_FORM_KEYFRAME`,
  `REMOVE_FORM_KEYFRAME`, `RESET_FORM_KEYFRAME`); the observation phases
  require `turboism.cubism.model.observe` and the synchronous `BeforeVeto`
  state requires `turboism.cubism.animation-timeline.intercept`.
- `sdk.cubism.animation.AnimationBakeLifecycleEvent` — animation effect and
  MotionSync baking (`LIP_SYNC_KEYFRAMES`, `LIP_SYNC_TO_PARAMETERS`,
  `EYE_BLINK_TO_PARAMETERS`, `MOTION_SYNC_MODEL_BAKE`,
  `MOTION_SYNC_TRACK_BAKE`, `EFFECT_PARAMETER_GROUPS_REPLACE`,
  `MOTION_SYNC_SETTINGS_REPLACE`, `CREATE_SCENE_FROM_SOUNDS`) in `SYNC` and
  `ASYNC` modes; the observation phases require `turboism.cubism.model.observe`
  and the synchronous `BeforeVeto` state requires
  `turboism.cubism.animation-bake.intercept`.
- `sdk.cubism.event.AnimationParameterGroupLifecycleEvent` — animation parameter
  group property edits (`SET_SHY_MODE`, `SET_FREEZE_MODE`, `SET_EXPANDED`),
  parameter-group native non-destructive frame-step edits
  (`CREATE_FRAME_STEP_ATTRIBUTE`, `SET_FRAME_STEP_ATTRIBUTE`,
  `DELETE_FRAME_STEP_ATTRIBUTE`), visual-default track frame-step edits
  (`SET_VISUAL_FRAME_STEP_ATTRIBUTE`), and host undo/redo callbacks
  (`UNDO_REDO_STATE_CHANGED`); the observation phases require
  `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.model.intercept`.
- `sdk.cubism.event.OwViewerLifecycleEvent` — Cubism Viewer (OW) and MotionSync
  preset write operations across Expression/Pose, MotionSync presets/OW audio,
  OW hit areas, OW motions, OW user data, OW model settings (`applyPhysicsToModel`,
  `updateModelSettings`, `updateTextureSettings`), and OW project persistence/dirty
  state; the observation phases require `turboism.cubism.model.observe` and the
  synchronous `BeforeVeto` state requires `turboism.cubism.ow-viewer.intercept`.
  Transient view-only viewport controls on `OwPreviewService` (`setCameraScale`,
  `showFullModel`, `centerCamera`, `clearMouseMotion`, `setBackgroundColor`,
  `setTranslucentBackgroundColor`, `setTranslucent`, `setFps`) are intentionally
  excluded because they do not mutate OW document/preset state (camera scale
  changes are observable via `OwPreviewService.onCameraScaleChanged`), whereas
  Expression/Pose window open/close and expression/pose/motion preview operations
  are included for session-lifecycle consistency.
- `sdk.cubism.event.ParameterControllerLifecycleEvent` — parameter controller
  point, controller, conversion, split, direction-reversal, and calculation-order
  mutations (`UPSERT_POINT`, `MOVE_POINT`, `REMOVE_POINT`, `UPSERT_CONTROLLER`,
  `REMOVE_CONTROLLER`, `CONVERT_TO_LINE_CONTROLLER`, `SPLIT_LINE_CONTROLLER`,
  `REVERSE_LINE_CONTROLLER_DIRECTION`, `SET_CALCULATION_ORDER`, `IMPORT_JSON`)
  across `MODEL`, `ANIMATION_TRACK`, and `ANIMATION_SCENE` scopes; the
  observation phases require `turboism.cubism.model.observe` and the synchronous
  `BeforeVeto` state requires `turboism.cubism.parameter-controller.intercept`.
- `sdk.cubism.event.ParameterStructureLifecycleEvent` — parameter and
  parameter-group structure edits (`CREATE_PARAMETER`,
  `CREATE_PARAMETERS_BATCH`, `COPY_PARAMETER`, `REMOVE_PARAMETER`,
  `REMOVE_PARAMETERS_BATCH`, `CREATE_GROUP`, `REMOVE_GROUP`, `RENAME_GROUP`,
  `MOVE_PARAMETER`, `RENAME_PARAMETER`); the observation phases require
  `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.parameter-structure.intercept`.
- `sdk.cubism.event.ShapeCopyPasteLifecycleEvent` — verified shape copy/paste
  writes (`BLEND_PASTE`, `MAPPED_PASTE`, `CONSTRAINT_PASTE`,
  `UPDATE_BLEND_SETTINGS`); the observation phases require
  `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.shape-copy-paste.intercept`.
- `sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent` — animation
  parameter bookmark mutations (`CREATE_LABEL`, `RENAME_LABEL`,
  `UPDATE_LABEL_PARAMETERS`, `UPDATE_LABEL_POSITION`, `DELETE_LABEL`,
  `MOVE_LABEL`, `MOVE_CARRIER_TRACK`, `COPY_LABELS`); the observation
  phases require `turboism.cubism.model.observe` and the synchronous
  `BeforeVeto` state requires
  `turboism.cubism.animation-parameter-bookmark.intercept`.
- `sdk.cubism.event.MirrorRelationLifecycleEvent` — object mirror relation
  mutations (`DUPLICATE_MIRRORED`, `SYNC_NOW`, `ACTIVATE_RELATION`,
  `UPDATE_RELATION`, `SELECT_TARGETS`); the observation phases require
  `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.mirror-relation.intercept`.
- `sdk.cubism.modeling.DeformBrushLifecycleEvent` — deform brush writes
  (`UPDATE_SETTINGS`, `SET_SHAPE`, `SET_ROTATION`); the observation phases
  require `turboism.cubism.model.observe` and the synchronous `BeforeVeto`
  state requires `turboism.cubism.deform-brush.intercept`.
- `sdk.cubism.modeling.ModelingGuideLifecycleEvent` — modeling guide writes
  (`SET_ANGLE`, `RESET_ANGLES`, `SET_DIRECTION_CONSTRAINT`); the observation
  phases require `turboism.cubism.model.observe` and the synchronous
  `BeforeVeto` state requires `turboism.cubism.modeling-guide.intercept`.
- `sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent` — ArtMesh symmetry mirror
  writes (`SET_ENABLED`, `RESET_AXIS`); the observation phases require
  `turboism.cubism.model.observe` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.art-mesh-mirror.intercept`.
- `sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent` — modeling-view
  temporary snapshot writes (`SAVE`, `SHOW`, `TOGGLE`, `HIDE`); the observation
  phases require `turboism.cubism.model.observe` and the synchronous
  `BeforeVeto` state requires `turboism.cubism.temp-snapshot.intercept`.
- `sdk.cubism.modeling.ModelingCommandLifecycleEvent` — programmatic whole-model
  transforms (`MODEL_SETTING`, `RESIZE_MODEL_DOCUMENT`, `MODELING_REFLECTION`),
  batch keyform commands (`AUTO_BLEND_4_CORNER`, `EDIT_EXTENSION_INTERPOLATION`,
  `INVERSION_OF_MOVEMENT`, `EDIT_REVERSE_ALL_KEYS`, `EDIT_MULTIKEY`,
  `EDIT_MULTIKEY_FOR_ARTPATH`), and parameter/viewer configuration writes
  (`SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG`, `DISPLAY_MULTI_PASTE_SHAPE_DIALOG`,
  `OPEN_PARAMETER_BOOKMARK_SETTING`, `REORGANIZE_VIEWER_TRACK_CURSOR_SETTINGS`);
  the observation phases require `turboism.cubism.model.observe` and the
  synchronous `BeforeVeto` state requires
  `turboism.cubism.modeling-command.intercept`.
- `sdk.cubism.modeling.ModelingSoloLifecycleEvent` — programmatic modeling-view
  solo mode writes (`UPDATE`, `SET_ACTIVE`, `SET_TARGET_OBJECTS`,
  `SET_MASK_COLOR`, `SET_APPLY_OPACITY`, `SET_APPLY_COLOR`); the observation
  phases require `turboism.cubism.model.observe` and the synchronous
  `BeforeVeto` state requires `turboism.cubism.modeling-solo.intercept`. Native
  Cubism menu/shortcut solo changes remain post-hoc observations via
  `ModelingSoloStateChangedEvent`.
- `sdk.cubism.event.TextureAtlasLifecycleEvent` — texture-atlas editor open,
  automatic layout, layout apply, data-model capture, texture input mode and
  preview reduction ratio writes (`SET_TEXTURE_INPUT_MODE`,
  `SET_PREVIEW_REDUCTION_RATIO`), headless raw-image restoration from texture
  atlas (`GENERATE_RAW_IMAGES_FROM_ATLAS`), and texture atlas library/append/rebind
  mutations (`ADD_TEXTURE_ATLAS`, `REMOVE_TEXTURE_ATLAS`, `RESIZE_TEXTURE_ATLAS`,
  `APPEND_TEXTURE_ATLAS_PAGES`, `REBIND_TEXTURE_ATLAS_REGION`); the observation
  phases require `turboism.cubism.model.observe` and the synchronous `BeforeVeto`
  state requires `turboism.cubism.texture-atlas.intercept`. Scope is limited to
  atlas-layout, atlas-page, mode/preview-ratio, atlas-restore, and atlas-region
  rebind mutations; model-image/raw-image membership and model-image binding/input
  writes (`addModelImageGroup`, `removeModelImage`, `removeRawImage`,
  `withImageGroup`, `registerImageAndBind`, `registerImageAndRebind`,
  `bindModelImage`, `rebindModelImage`, and model-image input writes such as
  `EditorTextureModelImageInputAccess`) are intentionally outside atlas-layout
  scope and are covered by `ModelImageLifecycleEvent`.
- `sdk.cubism.modeling.ModelImageLifecycleEvent` — model-image and raw-image
  library membership, image-group scoping, ArtMesh binding/rebind, and
  model-image input/memo mutations (`ADD_MODEL_IMAGE_GROUP`,
  `REMOVE_MODEL_IMAGE`, `REMOVE_RAW_IMAGE`, `WITH_IMAGE_GROUP`,
  `REGISTER_IMAGE_AND_BIND`, `REGISTER_IMAGE_AND_REBIND`, `BIND_MODEL_IMAGE`,
  `REBIND_MODEL_IMAGE`, `SWITCH_MODEL_IMAGE_RAW_SOURCE`,
  `UPDATE_MODEL_IMAGE_LAYER_INPUTS`, `SET_MODEL_IMAGE_MEMO`); the observation
  phases require `turboism.cubism.model.observe` and the synchronous
  `BeforeVeto` state requires `turboism.cubism.model-image.intercept`.
- `sdk.cubism.event.ExternalAppLinkLifecycleEvent` — write operations on the
  Cubism Editor external-application WebSocket link service (`BeforeVeto`,
  `Before`, `On`, `After`, with redacted-only descriptors); the observation
  phases require `turboism.network.fetch` and the synchronous `BeforeVeto` state
  requires `turboism.cubism.external-app-link.intercept`.
- `sdk.cubism.event.ExternalAppLinkStateChangedEvent` — external-application
  WebSocket link connection state and active session snapshots; requires
  `turboism.network.fetch`.
- `sdk.cubism.event.SelectionChangedEvent` — selection transitions.
- `sdk.cubism.modeling.ModelingSoloStateChangedEvent` — modeling-view solo mode
  state transitions (`active`, target object IDs, mask RGBA color, and Cubism
  5.3.00+ opacity/color display controls) dispatched asynchronously when the
  effective solo state changes; requires `turboism.cubism.model.observe`.
- `sdk.cubism.event.CubismActivityChangedEvent` — process foreground-state and
  active-project transitions; requires `turboism.cubism.project.read`.
- `sdk.cubism.worktime.ProjectWorkTimeChangedEvent` — active-project work-time
  transitions; requires `turboism.cubism.project.read`.
- `sdk.cubism.mirror.MirrorConflictEvent`,
  `sdk.cubism.mirror.MirrorRelationHealthEvent`, and
  `sdk.cubism.mirror.MirrorParametersAutoMappedEvent` — mirror relation
  conflict, health, and auto-mapped parameter observations; requires
  `turboism.cubism.model.observe`.
- `sdk.cubism.preview.PreviewFocusEvent` — retained preview viewport focus
  changes; requires `turboism.ui.viewport.read`.
- `sdk.cubism.backup.BackupCompletedEvent` — backup completion.
- `sdk.cubism.backup.BackupLifecycleEvent` — one auto-backup pass (`BeforeVeto`,
  `Before`, `On`, `After`, and `Failed`): pre-backup veto, pass start,
  discovered artifacts, settled completion, or failure terminal state carrying a
  sanitized, bounded failure summary without host filesystem paths; requires
  `turboism.cubism.backup.observe` (`BeforeVeto` requires
  `turboism.cubism.backup.intercept`).
- `sdk.cubism.archive.DocumentArchiveLifecycleEvent` — four-phase lifecycle for
  document archive extension operations (`BeforeVeto`, `Before`, `On`, `After`)
  covering `WRITE`, `REMOVE`, `LOAD`, `PERSIST`, `EXPORT`, and
  `APPLY_SETTINGS`; requires `turboism.cubism.archive.read` (`BeforeVeto`
  requires `turboism.cubism.archive.intercept`).
- `sdk.cubism.archive.DocumentArchiveSettingsChangedEvent` — immediate
  notification when document archive extension settings (`writeConfigToProjectFile`,
  `useStandaloneFormat`) change; requires `turboism.cubism.archive.read`.
- `sdk.cubism.export.ExportLifecycleEvent` — unified export lifecycle across
  native Export Settings confirmation, protected export orchestration, and
  programmatic SDK export commands (`BeforeVeto`, `Before`, `On`, `After`);
  requires `turboism.cubism.export.observe` (`BeforeVeto` requires
  `turboism.cubism.export.intercept`).
- `sdk.cubism.modeling.ImportLifecycleEvent` — unified import lifecycle
  across all document-mutating SDK import commands (`CSV_IMPORT_MODEL_IDS`,
  `CSV_IMPORT_MODEL_IDS_PARAMETER`, `IMPORT_MODEL_PART_PACKAGE`,
  `IMPORT_SCENE_FROM_ANIMATION`, `IMPORT_MOTION`) and
  `PartPackageService.importParts` (`BeforeVeto`, `Before`, `On`, `After`);
  requires `turboism.cubism.import.observe` (`BeforeVeto` requires
  `turboism.cubism.import.intercept`).
- `sdk.appearance.AppearanceChangedEvent` — host appearance changes.
- `sdk.action.ActionInvocationEvent` — action invocation lifecycle.
- `sdk.config.PluginConfigChangedEvent` — plugin configuration writes; the
  `Before` state is a synchronous veto scope, `On`/`After` are observations.
- `sdk.ui.surface.HostInputActivityEvent` — asynchronous host interactive input
  activity transitions (`active=true` while any mouse button or key is held in
  the host Editor, `active=false` once all held inputs are released or window
  focus is lost); requires `turboism.ui.viewport.read`.
- `sdk.ui.surface.HostPanelSurfaceEvent` — retained host panel surface lifecycle
  observations; requires `turboism.cubism.model.observe`.
- `sdk.ui.table.HostTableEvent` — retained host table lifecycle observations;
  requires `turboism.cubism.model.observe`.
- `sdk.ui.table` scene-table events (`SceneTableHeaderClickEvent`,
  `SceneTableItemOrderEvent`, `SceneTableSnapshotEvent`) — header clicks, item
  order, snapshots; requires `turboism.ui.scene-table.observe`.
- `sdk.ui.workspace.event.WorkspaceLifecycleEvent` — four-phase lifecycle for
  `WorkspaceService` write operations (`SWITCH`, `UPDATE_DEFAULT`,
  `RESET_DEFAULT`) with synchronous pre-mutation `BeforeVeto`, synchronous
  read-only `Before`, and asynchronous `On`/`After` phases carrying the
  pre-operation `WorkspaceStatus` snapshot, final `WorkspaceOperationResult`,
  and wall-clock duration; the observation phases require
  `turboism.ui.workspace.observe` and the synchronous `BeforeVeto` state
  requires `turboism.ui.workspace.intercept`.
- `sdk.runtime.CubismLogBatchEvent` — batched host log lines.
- `sdk.runtime.PluginLifecycleEvent` — plugin load/enable/disable/unload verdicts.
- `sdk.performance.PerformanceSampleEvent` — periodic performance samples.

## Synchronous delivery contracts vs asynchronous observations

Every concrete SDK `TurboismEvent` declares its authoritative delivery mode via
`@TurboismEvent.Delivery(TurboismEvent.DeliveryMode)` (72 synchronous types and
110 asynchronous types). `EventThreadAffinity.UI` is strictly rejected — at
compile time and across all runtime subscription entrypoints — for every
synchronous event and for any supertype or sealed family root containing
synchronous subtypes.

- **Synchronous intercept (`SYNCHRONOUS_INTERCEPT`, 38 types)**:
  The thirteen object-state `Before` families (`ParameterValueEvent`,
  `PartOpacityEvent`, `PartNameEvent`, `DrawableOpacityEvent`,
  `DrawableVisibilityEvent`, `DrawableLockEvent`, `DrawableGeometryEvent`,
  `DeformerOpacityEvent`, `DeformerVisibilityEvent`, `DeformerLockEvent`,
  `WarpDeformerGridEvent`, `RotationDeformerBaseAngleEvent`, and
  `RotationDeformerFormEvent`), `PluginConfigChangedEvent.Before`, and the
  twenty-five pre-veto states (`ProjectFileLifecycleEvent.BeforeVeto`,
  `EditorExitEvent.BeforeVeto`, `ActionInvocationEvent.BeforeVeto`,
  `BackupLifecycleEvent.BeforeVeto`, `DocumentArchiveLifecycleEvent.BeforeVeto`,
  `ExportLifecycleEvent.BeforeVeto`,
  `ImportLifecycleEvent.BeforeVeto`,
  `ExternalAppLinkLifecycleEvent.BeforeVeto`,
  `HistoryLifecycleEvent.BeforeVeto`,
  `EditorClipboardLifecycleEvent.BeforeVeto`,
  `TextureAtlasLifecycleEvent.BeforeVeto`,
  `ModelImageLifecycleEvent.BeforeVeto`,
  `EditSessionLifecycleEvent.BeforeVeto`,
  `TemporaryDeformLifecycleEvent.BeforeVeto`,
  `ModelObjectLifecycleEvent.BeforeVeto`,
  `AuthoringTransactionLifecycleEvent.BeforeVeto`,
  `PhysicsSettingsLifecycleEvent.BeforeVeto`,
  `PhysicsSimulatorLifecycleEvent.BeforeVeto`,
  `PhysicsBakeLifecycleEvent.BeforeVeto`,
  `ModelTemplateLifecycleEvent.BeforeVeto`,
  `MeshEditLifecycleEvent.BeforeVeto`,
  `PsdTextureReplaceLifecycleEvent.BeforeVeto`,
  `AnimationResourceLifecycleEvent.BeforeVeto`,
  `AnimationTimelineLifecycleEvent.BeforeVeto`,
  `AnimationBakeLifecycleEvent.BeforeVeto`,
  `ParameterControllerLifecycleEvent.BeforeVeto`,
  `ParameterStructureLifecycleEvent.BeforeVeto`,
  `ShapeCopyPasteLifecycleEvent.BeforeVeto`,
  `AnimationParameterBookmarkLifecycleEvent.BeforeVeto`,
  `AnimationParameterGroupLifecycleEvent.BeforeVeto`,
  `OwViewerLifecycleEvent.BeforeVeto`,
  `MirrorRelationLifecycleEvent.BeforeVeto`,
  `DeformBrushLifecycleEvent.BeforeVeto`,
  `ModelingGuideLifecycleEvent.BeforeVeto`,
  `ArtMeshMirrorLifecycleEvent.BeforeVeto`,
  `ModelingTempSnapshotLifecycleEvent.BeforeVeto`,
  `ModelingSoloLifecycleEvent.BeforeVeto`,
  `ModelingCommandLifecycleEvent.BeforeVeto`, and
  `WorkspaceLifecycleEvent.BeforeVeto`) implement `CancellableEvent`. Each
  subscriber receives a callback-scoped event synchronously on the calling
  thread (blocking for both Java and Python plugins). Receiving the thirteen
  object-state `Before` transforms requires `turboism.cubism.model.intercept`,
  including delivery through either wildcard root.
- **Synchronous lifecycle barriers (`SYNCHRONOUS_LIFECYCLE_BARRIER`, 6 types)**:
  `EditorExitEvent.{Before,On,After}` and
  `ProjectFileLifecycleEvent.{Before,On,After}` are dispatched synchronously
  via `publishRuntimeSync` so both Java and Python subscribers complete before
  editor exit or file operations settle, with bounded timeout and
  shutdown/unload deadlock protection for Python callbacks.
- **Synchronous read-only observations (`SYNCHRONOUS_OBSERVATION`, 30 types)**:
  Immutable observational `Before` records — `ActionInvocationEvent.Before`,
  `AnimationBakeLifecycleEvent.Before`,
  `AnimationParameterBookmarkLifecycleEvent.Before`,
  `AnimationResourceLifecycleEvent.Before`,
  `AnimationTimelineLifecycleEvent.Before`,
  `AppearanceChangedEvent.Before`, `ArtMeshMirrorLifecycleEvent.Before`,
  `AuthoringTransactionLifecycleEvent.Before`,
  `BackupLifecycleEvent.Before`, `CubismOperationLifecycleEvent.Before`,
  `DeformBrushLifecycleEvent.Before`,
  `DocumentArchiveLifecycleEvent.Before`,
  `EditSessionLifecycleEvent.Before`, `EditorClipboardLifecycleEvent.Before`,
  `EditorStartupEvent.Before`, `ExportLifecycleEvent.Before`,
  `ExternalAppLinkLifecycleEvent.Before`, `HistoryLifecycleEvent.Before`,
  `ImportLifecycleEvent.Before`,
  `MeshEditLifecycleEvent.Before`, `MirrorRelationLifecycleEvent.Before`,
  `ModelImageLifecycleEvent.Before`,
  `ModelObjectLifecycleEvent.Before`,
  `ModelTemplateLifecycleEvent.Before`, `ModelUpdateEvent.Before`,
  `ModelingCommandLifecycleEvent.Before`,
  `ModelingGuideLifecycleEvent.Before`,
  `ModelingSoloLifecycleEvent.Before`,
  `ModelingTempSnapshotLifecycleEvent.Before`,
  `OwViewerLifecycleEvent.Before`, `ParameterControllerLifecycleEvent.Before`,
  `ParameterStructureLifecycleEvent.Before`,
  `PhysicsBakeLifecycleEvent.Before`, `PhysicsSettingsLifecycleEvent.Before`,
  `PhysicsSimulatorLifecycleEvent.Before`,
  `PluginLifecycleEvent.Before`, `ProjectDocumentLifecycleEvent.Before`,
  `PsdTextureReplaceLifecycleEvent.Before`,
  `ShapeCopyPasteLifecycleEvent.Before`,
  `TemporaryDeformLifecycleEvent.Before`,
  `TextureAtlasLifecycleEvent.Before`, and
  `WorkspaceLifecycleEvent.Before` — are dispatched synchronously on the
  triggering thread via `publishRuntimeSync` for Java subscribers, and
  delivered one-way asynchronously with slow-delivery telemetry for Python
  subscribers to avoid blocking the host UI. Subscribers cannot veto or mutate
  the operation through them.
- **Asynchronous observations (`ASYNC`, 108 types)**:
  All remaining `On`, `After`, `Failed`, and single-point fact/telemetry events are
  queued through the per-owner asynchronous mailbox. Java plugins support both
  `EventThreadAffinity.ASYNC` and `EventThreadAffinity.UI`, whereas
  out-of-process Python subscribers support only `EventThreadAffinity.ASYNC` —
  requesting `EventThreadAffinity.UI` is rejected fail-fast by the gateway
  (`PythonSdkGatewaySession.requirePythonThreadAffinity` throws
  `UnsupportedOperationException`); marshal UI or authoring work via
  `UiScheduler.runOnUiThread` or `AuthoringTransactionService`.

- For the twenty-three `BeforeVeto` states: `HistoryLifecycleEvent.BeforeVeto` covers the
  programmatic history move and every verified `CUndoManager` entry (`addEdit`,
  `undo`, `redo`, `clear`, `revert`, `undoRedoTo`);
  `EditorClipboardLifecycleEvent.BeforeVeto` covers the programmatic
  `EditorCommand`, the `Ctrl/Cmd + C/X/V` shortcut, and the `CMD_COPY`,
  `CMD_CUT` and `CMD_PASTE` toolbar and menu buttons, while `JTextComponent`
  focus stays filtered out; `TextureAtlasLifecycleEvent.BeforeVeto` covers the
  native automatic-layout entry, the plugin `AUTO_LAYOUT` and `APPLY_LAYOUT`
  paths, texture input mode and preview reduction ratio writes
  (`SET_TEXTURE_INPUT_MODE`, `SET_PREVIEW_REDUCTION_RATIO`), headless
  raw-image restoration from atlas (`GENERATE_RAW_IMAGES_FROM_ATLAS`), and
  texture atlas library/append/rebind mutations (`ADD_TEXTURE_ATLAS`,
  `REMOVE_TEXTURE_ATLAS`, `RESIZE_TEXTURE_ATLAS`, `APPEND_TEXTURE_ATLAS_PAGES`,
  `REBIND_TEXTURE_ATLAS_REGION`);
  `ModelImageLifecycleEvent.BeforeVeto` covers model-image and raw-image
  membership, image-group scoping, ArtMesh binding/rebind, and model-image
  input/memo mutations (`ADD_MODEL_IMAGE_GROUP`, `REMOVE_MODEL_IMAGE`,
  `REMOVE_RAW_IMAGE`, `WITH_IMAGE_GROUP`, `REGISTER_IMAGE_AND_BIND`,
  `REGISTER_IMAGE_AND_REBIND`, `BIND_MODEL_IMAGE`, `REBIND_MODEL_IMAGE`,
  `SWITCH_MODEL_IMAGE_RAW_SOURCE`, `UPDATE_MODEL_IMAGE_LAYER_INPUTS`,
  `SET_MODEL_IMAGE_MEMO`);
  `EditSessionLifecycleEvent.BeforeVeto` covers `OPEN` and
  plugin-initiated `COMMIT` and `CANCEL` transitions (while `FORCE_CANCEL` and
  user/host teardown are never vetoable);
  `TemporaryDeformLifecycleEvent.BeforeVeto` covers `ACTIVATE` (while
  unregistration, deactivation, and host unbind/switch are never vetoable);
  `ModelObjectLifecycleEvent.BeforeVeto` covers `CREATE`, `DELETE`,
  `DELETE_AND_REFLECT_TO_CHILDREN`, `RENAME`, `REPARENT`, `SET_ID`,
  `REPLACE_CLIP_MASKS`, and `SHIFT_DRAW_ORDERS` via
  `ModelObjectService` and direct `CubismModel` write boundaries; `AuthoringTransactionLifecycleEvent.BeforeVeto` covers
  root `EXECUTE` and `DRY_RUN` admission before acquiring `editScopeGate`
  (rollback and recovery are never vetoable);
  `PhysicsSettingsLifecycleEvent.BeforeVeto` covers `REPLACE`, `APPLY_PRESET`,
  `ADJUST_OUTPUT_SCALE`, `IMPORT_JSON`, `RESET_CALCULATION_FPS`,
  `CLEAN_INVALID_PARAMETERS`, `SIMULATE_TRANSIENT`, and `SIMULATE` (when
  `applyToLiveOutputs == true`); `PhysicsSimulatorLifecycleEvent.BeforeVeto`
  covers `CREATE_PRESET`, `UPDATE_PRESET`, `RENAME_PRESET`, `DELETE_PRESET`,
  `IMPORT_PRESETS_XML`, `RESET_PRESETS`, `REPLACE_CURSOR_TRACKING_SETTINGS`,
  `RESET_PARAMETERS_TO_DEFAULT`, `MANAGE_PLAYLISTS`,
  `UPDATE_RANDOM_POSE_CONFIG`, `EXECUTE_RANDOM_POSE`, `OPEN_WINDOW`,
  `CLOSE_WINDOW`, and `CONFIGURE_WINDOW`; `PhysicsBakeLifecycleEvent.BeforeVeto` covers `SYNC` and `ASYNC`
  physics bake start (cleanup and failure recovery are never vetoable);
  `ModelTemplateLifecycleEvent.BeforeVeto` covers `CREATE`, `IMPORT`, `DELETE`,
  `APPLY`, and `APPLY_FILE`; `MeshEditLifecycleEvent.BeforeVeto` covers `ADD_POINTS`,
  `DELETE_POINTS`, `MOVE_POINTS`, `ADD_EDGES`, `DELETE_EDGES`,
  `RESIZE_WITH_SCALE`, `FIT_CONTOUR`, `AUTO_CONNECT`, `RESET_MESH`, and
  `GENERATE_MESH`;
  `PsdTextureReplaceLifecycleEvent.BeforeVeto` covers `REPLACE_WITH_STAGED_PSD`
  and `REIMPORT_PSD_REPLACE_RAW_IMAGES`;
  `AnimationResourceLifecycleEvent.BeforeVeto` covers `REPLACE_MODEL`,
  `REPLACE_MODEL_RESOURCE`, `RENAME_RESOURCE`, `RELINK_RESOURCE`,
  `CREATE_GROUP`, `RENAME_GROUP`, `MOVE_ENTRY`, and `REMOVE_GROUP`;
  `AnimationTimelineLifecycleEvent.BeforeVeto` covers document, scene, track,
  attribute, and form-animation timeline write operations;
  `AnimationBakeLifecycleEvent.BeforeVeto` covers LipSync/EyeBlink/MotionSync
  bakes, Effect/MotionSync settings replacement, and
  `CREATE_SCENE_FROM_SOUNDS`;
  `ParameterControllerLifecycleEvent.BeforeVeto` covers `UPSERT_POINT`,
  `MOVE_POINT`, `REMOVE_POINT`, `UPSERT_CONTROLLER`, `REMOVE_CONTROLLER`,
  `CONVERT_TO_LINE_CONTROLLER`, `SPLIT_LINE_CONTROLLER`,
  `REVERSE_LINE_CONTROLLER_DIRECTION`, `SET_CALCULATION_ORDER`, and
  `IMPORT_JSON` across `MODEL`, `ANIMATION_TRACK`, and `ANIMATION_SCENE` scopes;
  `ParameterStructureLifecycleEvent.BeforeVeto` covers `CREATE_PARAMETER`,
  `CREATE_PARAMETERS_BATCH`, `COPY_PARAMETER`, `REMOVE_PARAMETER`,
  `REMOVE_PARAMETERS_BATCH`, `CREATE_GROUP`, `REMOVE_GROUP`, `RENAME_GROUP`,
  `MOVE_PARAMETER`, and `RENAME_PARAMETER`; `ShapeCopyPasteLifecycleEvent.BeforeVeto` covers
  `BLEND_PASTE`, `MAPPED_PASTE`, `CONSTRAINT_PASTE`, and
  `UPDATE_BLEND_SETTINGS`;
  `AnimationParameterBookmarkLifecycleEvent.BeforeVeto` covers `CREATE_LABEL`,
  `RENAME_LABEL`, `UPDATE_LABEL_PARAMETERS`, `UPDATE_LABEL_POSITION`,
  `DELETE_LABEL`, `MOVE_LABEL`, `MOVE_CARRIER_TRACK`, and `COPY_LABELS`;
  `OwViewerLifecycleEvent.BeforeVeto` covers all OW viewer and MotionSync
  preset write operations across Expression/Pose, MotionSync presets/OW audio,
  OW hit areas, OW motions, OW user data, OW model settings, and OW project
  persistence/dirty state (excluding view-only `OwPreviewService`
  camera/background/FPS controls); and
  `MirrorRelationLifecycleEvent.BeforeVeto` covers `DUPLICATE_MIRRORED`,
  `SYNC_NOW`, `ACTIVATE_RELATION`, `UPDATE_RELATION`, and `SELECT_TARGETS`;
  `DeformBrushLifecycleEvent.BeforeVeto` covers `UPDATE_SETTINGS`, `SET_SHAPE`,
  and `SET_ROTATION`;
  `ModelingGuideLifecycleEvent.BeforeVeto` covers `SET_ANGLE`, `RESET_ANGLES`,
  and `SET_DIRECTION_CONSTRAINT`;
  `ArtMeshMirrorLifecycleEvent.BeforeVeto` covers `SET_ENABLED` and
  `RESET_AXIS`;
  `ModelingTempSnapshotLifecycleEvent.BeforeVeto` covers `SAVE`, `SHOW`,
  `TOGGLE`, and `HIDE`;
  `ModelingSoloLifecycleEvent.BeforeVeto` covers `UPDATE`, `SET_ACTIVE`,
  `SET_TARGET_OBJECTS`, `SET_MASK_COLOR`, `SET_APPLY_OPACITY`, and
  `SET_APPLY_COLOR`;
  `ModelingCommandLifecycleEvent.BeforeVeto` covers `MODEL_SETTING`,
  `RESIZE_MODEL_DOCUMENT`, `MODELING_REFLECTION`, `AUTO_BLEND_4_CORNER`,
  `EDIT_EXTENSION_INTERPOLATION`, `INVERSION_OF_MOVEMENT`,
  `EDIT_REVERSE_ALL_KEYS`, `EDIT_MULTIKEY`, `EDIT_MULTIKEY_FOR_ARTPATH`,
  `SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG`, `DISPLAY_MULTI_PASTE_SHAPE_DIALOG`,
  `OPEN_PARAMETER_BOOKMARK_SETTING`, and
  `REORGANIZE_VIEWER_TRACK_CURSOR_SETTINGS`; and
  `WorkspaceLifecycleEvent.BeforeVeto` covers `SWITCH`, `UPDATE_DEFAULT`, and
  `RESET_DEFAULT` via `WorkspaceService`.
  Each requires its own interception permission
  (`turboism.cubism.history.intercept`, `turboism.cubism.clipboard.intercept`,
  `turboism.cubism.texture-atlas.intercept`,
  `turboism.cubism.edit-session.intercept`,
  `turboism.cubism.temporary-deform.intercept`,
  `turboism.cubism.model-object.intercept`,
  `turboism.cubism.authoring-transaction.intercept`,
  `turboism.cubism.physics-settings.intercept`,
  `turboism.cubism.physics-simulator.intercept`,
  `turboism.cubism.physics-bake.intercept`,
  `turboism.cubism.model-template.intercept`,
  `turboism.cubism.mesh-edit.intercept`,
  `turboism.cubism.psd-replace.intercept`,
  `turboism.cubism.animation-resource.intercept`,
  `turboism.cubism.animation-timeline.intercept`,
  `turboism.cubism.animation-bake.intercept`,
  `turboism.cubism.parameter-structure.intercept`,
  `turboism.cubism.shape-copy-paste.intercept`,
  `turboism.cubism.animation-parameter-bookmark.intercept`,
  `turboism.cubism.ow-viewer.intercept`,
  `turboism.cubism.mirror-relation.intercept`,
  `turboism.cubism.deform-brush.intercept`,
  `turboism.cubism.modeling-guide.intercept`,
  `turboism.cubism.art-mesh-mirror.intercept`,
  `turboism.cubism.temp-snapshot.intercept`,
  `turboism.cubism.modeling-solo.intercept`,
  `turboism.cubism.modeling-command.intercept`,
  `turboism.ui.workspace.intercept`) and is never delivered to a
  subscriber that only holds the matching observe permission. The retained reason is the first one
  supplied; later calls are ignored and remaining subscribers are
  short-circuited. A cancelled state is terminal for that invocation: the
  runtime publishes no further phase of any family for it — no `Before`, no
  `On`, and no `After`, including derived `ProjectDocumentLifecycleEvent` and
  `CubismOperationLifecycleEvent` phases — and runs no legacy plugin hook. An
  `After` therefore always has its matching `Before`; a host rejection or
  failure after the `Before` phase is published as a paired `After` carrying
  `succeeded=false`. The remaining event families state a lifecycle fact and are
  never vetoable.

## Correlation payloads are not events

`CubismOperationEvent` is an immutable correlation **payload**: sequence,
operation, origin, and optional subject identity shared by all phases of one
semantic operation. It intentionally carries no `TurboismEvent` marker, so it
cannot be subscribed to or forged onto the bus. It is delivered only as the
payload of `CubismOperationLifecycleEvent` phases. Its absence from the event
contract catalog is by design, not missing coverage.

## Plugin lifecycle events

`PluginLifecycleEvent` reports `LOAD`, `ENABLE`, `DISABLE` and `UNLOAD` phases
with `SUCCEEDED`, `FAILED`, `TIMED_OUT`, or `CRASHED` outcomes, carrying only the stable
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

Four first-party plugins react to these events instead of polling the host:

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
path, and an active-document identity change also publishes
`ProjectDocumentLifecycleEvent.On`/`After` plus the semantic
`CubismOperation.SWITCH_DOCUMENT`. The object-selection list itself is only as
live as the host bridge that supplies it; a connection whose reviewed surface
reports no object selection honestly reports an empty selection rather than a
fabricated one.

## Native origins and remaining gaps

`TURBOISM_API` producers describe runtime-owned API operations. The native
history ingress also publishes confirmed host edits with `HOST_UI`, `UNDO`
and `REDO` origins. Committed native entries are decoded structurally across
all admitted `SemanticHistoryOperationCatalog` target/property pairs —
splitting `ART_MESH` `opacity` (`SET_DRAWABLE_OPACITY`), `drawOrder`
(`SET_DRAWABLE_KEYFORM_DRAW_ORDER`), and `multiplyColor`/`screenColor`
(`SET_DRAWABLE_COLOR`), as well as visibility, lock, name, parameter value,
parameter-group label colour, mesh geometry/vertex positions, warp grid,
rotation deformer angle/form, whole-object moves, hierarchy parent changes, and
document selection — for both single-target leaves and uniform groups, with
`subjectId` populated whenever a single subject is proven. Unclassified or
mixed-operation entries fall back to `EXECUTE_EDITOR_COMMAND`. Turboism-authored
entries are suppressed by object provenance, avoiding duplicate publication.
These observations publish `On` and `After`, since the host already performed
the edit. The separately verified native edit-begin hook publishes pre-commit
`HistoryLifecycleEvent.Before` (`RECORD`) and generic `CubismOperationLifecycleEvent.Before`
with `HOST_UI`; `NativeEditIngress.observeRecordedEntry()` only publishes
post-commit `HistoryLifecycleEvent.On`/`After`. `HOST_INTERNAL` still has no
producer.

Decoded native history entries also publish post-commit `On` (when before and
after differ) and `After` object-state observation events for supported
drawable (`opacity`, `visible`, `locked`), deformer (`opacity`, `visible`,
`locked`, `baseAngle`), and part (`opacity`, `name`) mutations using detached
read-only snapshots. **Synchronous `Before` transforms (`*Before` interceptor
hooks and mutable `Before` event callbacks) remain strictly scoped to SDK
calls**: native UI edits are never intercepted synchronously and no new
bytecode hooks are installed for object mutation methods. Exact host admission
and available native evidence determine what can be observed; a catalog enum by
itself does not enable a producer.

The project/document, command, and model-maintenance operation values
`OPEN_DOCUMENT`, `SAVE_DOCUMENT`, `SAVE_DOCUMENT_AS`, `CLOSE_DOCUMENT`,
`SWITCH_DOCUMENT`, `RELOAD_DOCUMENT`, `OPEN_PROJECT`, `CLOSE_PROJECT`,
`IMPORT_PROJECT`, `EXPORT_PROJECT`, `IMPORT_MODEL_IDS`,
`IMPORT_PARAMETER_VALUES`, `EXPORT_PARAMETER_VALUES`, `REINITIALIZE_MODEL`,
`REINITIALIZE_TEXTURE_ATLAS`, `CHANGE_SELECTION`, `OPEN_CONTEXT_MENU`, and
`SET_PARAMETER_GROUP_LABEL_COLOR` now have runtime producers:

- `OPEN_DOCUMENT`, `SAVE_DOCUMENT`, `CLOSE_DOCUMENT`: published by the
  project-file coordinator when it settles a model or animation file operation,
  and `OPEN_DOCUMENT` / `SAVE_DOCUMENT` are also published by
  `RuntimeEditorCommandService` (`TURBOISM_API`, `Before`/`On`/`After`,
  subject = command ID) when executing `EditorCommand.NEW_MODEL` and
  `EditorCommand.SAVE`. While an SDK `SAVE_DOCUMENT_AS`, `SAVE_DOCUMENT`, or
  `OPEN_DOCUMENT` operation is active on the same thread, the project-file
  coordinator suppresses its duplicate semantic event while still publishing
  `ProjectDocumentLifecycleEvent`.
- `SAVE_DOCUMENT_AS`: published by `RuntimeEditorCommandService`
  (`TURBOISM_API`, `Before`/`On`/`After`, subject = command ID) when executing
  `EditorFileCommand.SAVE_AS`.
- `RELOAD_DOCUMENT`: published by `RuntimeEditorCommandService` (`TURBOISM_API`,
  `Before`/`On`/`After`, subject = command ID) when executing
  `EditorCommand.RELOAD_MODEL`, and observed post-facto by
  `SelectionObservationPublisher` (`HOST_UI`, `On`/`After`, subject = document
  ID) when an active document reloads (same `contentId` with a new document ID,
  or the same document ID returning after a transient absence).
- `UNDO`, `REDO`, and `EXECUTE_EDITOR_COMMAND`: published by
  `RuntimeEditorCommandService` (`TURBOISM_API`, `Before`/`On`/`After`,
  subject = command ID) for `EditorCommand.UNDO`, `EditorCommand.REDO`, and all
  remaining parameterless `EditorCommand` values (falling back to
  `EXECUTE_EDITOR_COMMAND` with `subjectId = command.id()`, matching
  parameterized commands). Same-thread native history callbacks in
  `NativeEditIngress` suppress duplicate semantic publication while the
  corresponding operation or `EXECUTE_EDITOR_COMMAND` is active on the calling
  thread.
- `IMPORT_PROJECT`: published by `RuntimeEditorCommandService` (`TURBOISM_API`,
  `Before`/`On`/`After`, subject = command ID) when executing
  `EditorFileCommand.OPEN` on `.psd` files, `IMPORT_SCENE_FROM_ANIMATION`,
  `IMPORT_MOTION`, `MODELING_TEMPLATE`, `REIMPORT_PSD`, or
  `IMPORT_MODEL_PART_PACKAGE`.
- `EXPORT_PROJECT`: published by `RuntimeEditorCommandService` (`TURBOISM_API`,
  `Before`/`On`/`After`, subject = command ID) when executing
  `EXPORT_EMBEDDED_MODEL`, `EXPORT_AS_TEMPLATE`, `EXPORT_MOTION`,
  `EXPORT_PHYSICS_SETTINGS`, `EXPORT_VIDEO`, `EXPORT_ANIMATED_GIF`,
  `EXPORT_PNG_SEQUENCE`, `EXPORT_COLLECTED_ANIMATION`,
  `EXPORT_MODEL_PART_PACKAGE`, or `CSV_EXPORT_MODEL_IDS`.
- `IMPORT_MODEL_IDS`: published by `RuntimeEditorCommandService`
  (`TURBOISM_API`, `Before`/`On`/`After`, subject = command ID) when executing
  `CSV_IMPORT_MODEL_IDS`.
- `IMPORT_PARAMETER_VALUES` and `EXPORT_PARAMETER_VALUES`: published by
  `RuntimeEditorCommandService` (`TURBOISM_API`, `Before`/`On`/`After`,
  subject = command ID) when executing `CSV_IMPORT_MODEL_IDS_PARAMETER` and
  `CSV_EXPORT_MODEL_IDS_PARAMETER`.
- `REINITIALIZE_MODEL`: observed post-facto by `SelectionObservationPublisher`
  (`HOST_UI`, `On`/`After`, subject = model ID) when the active model identity
  resets within the same document.
- `REINITIALIZE_TEXTURE_ATLAS`: observed post-facto by
  `TextureAtlasLayoutCoordinator` (`HOST_UI`, `On`/`After`, subject = atlas ID
  when known) when the texture-atlas provider reconnects after initial
  attachment or when the observed atlas identity or revision resets for the
  same document and model.
- `SWITCH_DOCUMENT` and `CHANGE_SELECTION`: published by the selection observer
  (`SelectionObservationPublisher`) on active-document and selection
  transitions (and `CHANGE_SELECTION` is also classified from native selection
  undo entries).
- `OPEN_PROJECT` and `CLOSE_PROJECT`: published by `RuntimeProjectWorkTimeService`
  when observed active-project identity transitions between projects or none.
- `OPEN_CONTEXT_MENU`: published when the verified native object context-menu
  bridge opens a menu (`HOST_UI`, subject = menu location).
- `SET_PARAMETER_GROUP_LABEL_COLOR`: classified structurally from decoded
  native `PropertyUndo` entries targeting a parameter group's `labelColor`.

### Expanded `TURBOISM_API` wrapper coverage

All write methods across the `PermissionChecked*` model and animation wrappers
now emit `CubismOperationLifecycleEvent` (`Before`/`On`/`After`) with
`CubismOperationOrigin.TURBOISM_API` and the target entity ID as `subjectId`,
using `SemanticOperationLifecycleCoordinator.runWithOutcome` so observer
exceptions never alter return values or side effects and `On` is emitted only
when the operation confirms state change:

- **Reused operations now also emitted by `TURBOISM_API` wrappers**:
  `SET_DRAWABLE_COLOR` (`PermissionCheckedDrawable.setMultiplyColor`/`setScreenColor`),
  `SET_HIERARCHY_PARENT` (`setParent`/`setTargetDeformer` on `PermissionCheckedPart`,
  `PermissionCheckedDrawable`, `PermissionCheckedDeformer`, and `PermissionCheckedArtPath`),
  `UPDATE_PHYSICS_SETTINGS` (`PermissionCheckedModel.replacePhysicsSettings`),
  `CHANGE_SELECTION` (`PermissionCheckedModel.drawables().select`), and
  `REPLACE_WARP_DEFORMER_GRID` (`PermissionCheckedWarpDeformer.replaceBezierGrid`).
- **Model settings, clip masks, and textures**:
  `UPDATE_MODEL_SETTINGS` (`PermissionCheckedModel` metadata/version/edit-level setters),
  `REPLACE_CLIP_MASKS` (`PermissionCheckedModel.replaceArtMeshClipMasks` and `PermissionCheckedDrawable.setClippingMaskIds`), and
  `UPDATE_MODEL_TEXTURES` (`PermissionCheckedModel.textures()` atlas, image group, raw-image, and PSD replacement writes).
- **Parameters, parameter groups, and interpolation**:
  `MANAGE_PARAMETERS` (`PermissionCheckedModel.parameters()` create/copy/remove/reorder),
  `MANAGE_PARAMETER_GROUPS` (`PermissionCheckedModel.parameterGroups()` add/remove/move),
  `RENAME_PARAMETER_GROUP` (`PermissionCheckedParameterGroup.rename`), and
  `SET_PARAMETER_INTERPOLATION` (`PermissionCheckedModel.parameterBindings(...).setInterpolation` and `parameterBindingBatch().setInterpolations`).
- **Parameter controllers**:
  `MANAGE_PARAMETER_CONTROLLERS` (`PermissionCheckedParameterControllers` point/controller/line/import/calculation-order/preview-cache writes and `PermissionCheckedAnimationScene` `setParameterControllerCalculationOrder`/`refreshParameterControllerPreviewCache`/`clearParameterControllerPreviewCache`), and
  `BAKE_PARAMETER_CONTROLLERS` (`PermissionCheckedParameterControllers` `bake`/`previewBake` and `PermissionCheckedAnimationScene` `bakeParameterControllers`/`previewBakeParameterControllers`).
- **Parts, drawables, deformers, glues, and art paths**:
  `MANAGE_PARTS` (`PermissionCheckedModel.parts()` create/remove),
  `UPDATE_PART_PROPERTIES` (`PermissionCheckedPart` visibility/lock/shortName/editColor/sketch/defaultOrder/id),
  `UPDATE_PART_COMPOSITING` (`PermissionCheckedPart` masks, alpha composition, offscreen, invert clipping mask, draw-order group, multiply/screen color),
  `MANAGE_DRAWABLES` (`PermissionCheckedModel.drawables()` create/remove),
  `UPDATE_DRAWABLE_PROPERTIES` (`PermissionCheckedDrawable` name/id/culling/blendMode/invertMask/defaultOrder/editColor/sketch/mesh),
  `AUTO_GENERATE_DRAWABLE_MESH` (`PermissionCheckedDrawable.autoGenerateMesh`, confirming `On` only when the delegate returns `true`),
  `MANAGE_DEFORMERS` (`PermissionCheckedModel.deformers()` create/remove and `renameDeformers`),
  `UPDATE_DEFORMER_PROPERTIES` (`PermissionCheckedDeformer` and `PermissionCheckedWarpDeformer` property and global Bezier edit type setters),
  `MANAGE_GLUES` (`PermissionCheckedModel.glues()` create/remove),
  `UPDATE_GLUE_PROPERTIES` (`PermissionCheckedGlue` property and vertex-binding setters),
  `CREATE_ART_PATH` / `DELETE_ART_PATH` (`PermissionCheckedModel.artPaths()` create/remove), and
  `SET_ART_PATH_*` (`PermissionCheckedArtPath` property, geometry, and clipping-mask setters).
- **Cubism 5 feature domains**:
  `UPDATE_BLEND_SHAPE_BINDING` (`BlendShapeOperations` bind/unbind/deleteKey/moveKey),
  `UPDATE_BLEND_SHAPE_KEYFORM` (`BlendShapeOperations` geometry/opacity/drawOrder/color writes),
  `REPLACE_EFFECT_PARAMETER_GROUPS` (`PermissionCheckedModel.replaceEffectParameterGroups`),
  `REPLACE_MOTION_SYNC_SETTINGS` (`PermissionCheckedModel.replaceMotionSyncSettings`),
  `BAKE_MOTION_SYNC` (`PermissionCheckedModel.bakeMotionSync`), and
  `UPDATE_AUTO_YURE_BINDING` (`PermissionCheckedModel.autoYure()` applyBinding/removeBinding).
- **Animation documents, scenes, tracks, and attributes**:
  `MANAGE_ANIMATION_SCENES` (`PermissionCheckedAnimationDocument` create/duplicate/reorder/delete),
  `UPDATE_ANIMATION_SCENE` (`PermissionCheckedAnimationScene` metadata/timeline/marker/track writes),
  `UPDATE_ANIMATION_TRACK` (`PermissionCheckedAnimationTrack` visibility/lock/solo/expand/name/attribute writes), and
  `UPDATE_ANIMATION_ATTRIBUTE` (`PermissionCheckedAnimationAttribute` active/editable/keyframe/handle writes, confirming `On` on count-returning batch methods only when count > 0).

Remaining `HOST_UI` gaps: host-UI native menu exports (`EXPORT_PROJECT`),
native menu imports (`IMPORT_PROJECT`), Save As (`SAVE_DOCUMENT_AS`), and CSV
transfers (`IMPORT_MODEL_IDS`, `IMPORT_PARAMETER_VALUES`,
`EXPORT_PARAMETER_VALUES`)
leave no observable session-snapshot diff and remain unsupported for `HOST_UI`
origin under Turboism's non-bytecode observation policy (they are emitted for
`TURBOISM_API` invocations only).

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
