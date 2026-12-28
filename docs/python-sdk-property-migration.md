# Python SDK Interface Property Migration Guide

Starting in the next release after `0.70.19`, zero-argument instance accessors on Python SDK interfaces that collide with `@dataclass(frozen=True)` `SdkRecord` fields are unified as read-only `@property` attributes across the entire inheritance hierarchy.

## Why This Changed

Previously, Java sealed/event/snapshot interfaces exposed zero-argument accessors as Python methods (for example, `event.kind()`), while their `@dataclass(frozen=True)` `SdkRecord` implementations (such as `Before`, `On`, and `After`) exposed the same members as read-only dataclass fields (`event.kind`). Non-record proxy implementations (such as `BeforeVeto` and vetoable `Before` events) still exposed them as methods (`event.kind()`).

This created an unsound polymorphic contract:

- Calling `event.kind()` on a record variant raised `TypeError: '...' object is not callable` at runtime.

- Reading `event.kind` on a `BeforeVeto` proxy returned a bound method object instead of the value.

- Static type checkers required `# pyright: ignore[reportIncompatibleMethodOverride]` suppressions on generated record classes.

With this change:

- Every affected interface, non-record proxy implementation (`BeforeVeto`, `Before`), and record subtype exposes the unified member as a read-only attribute / `@property`.

- Non-record proxy `@property` getters continue dispatching directly to the host over the existing event-driven RPC bridge on every read (no caching, no polling).

- Parameterized methods, `@staticmethod` factory methods (such as `PanelView.series(...)`, `PanelView.centered(...)`, and `HostPanelItem.text(...)`), side-effect methods (such as `veto(...)` and `cancel(...)`), and non-colliding zero-argument methods remain regular methods.

- Java SDK contracts, JVM bytecode, and the bridge wire protocol are unchanged.

## Before and After

```python
# Before (broken when handling both BeforeVeto proxies and On/After records)
def on_edit_session(event: EditSessionLifecycleEvent) -> None:
    kind = event.kind() if callable(event.kind) else event.kind
    doc = event.document() if callable(event.document) else event.document

def on_before_veto(event: EditSessionLifecycleEvent.BeforeVeto) -> None:
    if event.kind() == EditSessionLifecycleEvent.Kind.BEGIN:
        event.veto("blocked")
```

```python
# After (uniform attribute access across interfaces, proxies, and records)
def on_edit_session(event: EditSessionLifecycleEvent) -> None:
    kind = event.kind
    doc = event.document

def on_before_veto(event: EditSessionLifecycleEvent.BeforeVeto) -> None:
    if event.kind == EditSessionLifecycleEvent.Kind.BEGIN:
        event.veto("blocked")  # side-effect methods remain methods
```

## Affected Interface Families (50 Interfaces, 113 Properties)

| Python Module | Interface | Promoted `@property` Members |
| --- | --- | --- |
| `turboism.action` | `ActionRegistry.Action` | `handler`, `id`, `label` |
| `turboism.config` | `ConfigSchemaEditor.Field` | `index`, `key`, `label` |
| `turboism.config` | `PluginConfigChangedEvent` | `plugin_id` |
| `turboism.cubism` | `ModelObjectSnapshot` | `id`, `name` |
| `turboism.cubism.event` | `AnimationResourceLifecycleEvent` | `entry_guid`, `operation`, `target_group_guid`, `target_name` |
| `turboism.cubism.event` | `AuthoringTransactionLifecycleEvent` | `kind`, `label`, `plugin_id` |
| `turboism.cubism.event` | `CubismOperationLifecycleEvent` | `operation` |
| `turboism.cubism.event` | `DeformerLockEvent` | `deformer` |
| `turboism.cubism.event` | `DeformerOpacityEvent` | `deformer` |
| `turboism.cubism.event` | `DeformerVisibilityEvent` | `deformer` |
| `turboism.cubism.event` | `DrawableGeometryEvent` | `drawable` |
| `turboism.cubism.event` | `DrawableLockEvent` | `drawable` |
| `turboism.cubism.event` | `DrawableOpacityEvent` | `drawable` |
| `turboism.cubism.event` | `DrawableVisibilityEvent` | `drawable` |
| `turboism.cubism.event` | `EditSessionLifecycleEvent` | `document`, `kind`, `plugin_id` |
| `turboism.cubism.event` | `EditorClipboardLifecycleEvent` | `operation` |
| `turboism.cubism.event` | `EditorExitEvent` | `editor` |
| `turboism.cubism.event` | `EditorStartupEvent` | `editor` |
| `turboism.cubism.event` | `ExternalAppLinkLifecycleEvent` | `descriptor` |
| `turboism.cubism.event` | `HistoryLifecycleEvent` | `kind` |
| `turboism.cubism.event` | `MeshEditLifecycleEvent` | `operation`, `requested_count` |
| `turboism.cubism.event` | `ModelObjectLifecycleEvent` | `delete_policy`, `kind`, `operation`, `parent`, `target` |
| `turboism.cubism.event` | `ModelTemplateLifecycleEvent` | `operation`, `template_id` |
| `turboism.cubism.event` | `ModelUpdateEvent` | `operation` |
| `turboism.cubism.event` | `ParameterStructureLifecycleEvent` | `group_id`, `group_name`, `model_identity`, `operation`, `parameter_ids` |
| `turboism.cubism.event` | `ParameterValueEvent` | `parameter` |
| `turboism.cubism.event` | `PartNameEvent` | `part` |
| `turboism.cubism.event` | `PartOpacityEvent` | `part` |
| `turboism.cubism.event` | `PhysicsBakeLifecycleEvent` | `mode`, `model_identity`, `target_scene` |
| `turboism.cubism.event` | `PhysicsSettingsLifecycleEvent` | `group_count`, `model_identity`, `operation`, `setting_fps` |
| `turboism.cubism.event` | `ProjectDocumentLifecycleEvent` | `operation` |
| `turboism.cubism.event` | `ProjectFileLifecycleEvent` | `operation` |
| `turboism.cubism.event` | `PsdTextureReplaceLifecycleEvent` | `model_identity`, `operation`, `source_file_name`, `target_raw_image` |
| `turboism.cubism.event` | `RotationDeformerBaseAngleEvent` | `deformer` |
| `turboism.cubism.event` | `RotationDeformerFormEvent` | `deformer` |
| `turboism.cubism.event` | `TemporaryDeformLifecycleEvent` | `kind`, `plugin_id`, `qualified_id`, `tool_id` |
| `turboism.cubism.event` | `TextureAtlasLifecycleEvent` | `operation` |
| `turboism.cubism.event` | `WarpDeformerGridEvent` | `deformer` |
| `turboism.cubism.export` | `ExportLifecycleEvent` | `descriptor` |
| `turboism.cubism.mesh.automesh` | `AlgorithmParameterDescriptor` | `description`, `id`, `label` |
| `turboism.cubism.model` | `AnimationKeyframeBatchOperation` | `attribute_guid` |
| `turboism.cubism.model` | `AutoYureConfig` | `is_flip`, `left`, `right`, `root_direction`, `sync_left_right` |
| `turboism.cubism.model` | `Canvas` | `height_pixels`, `origin_x_pixels`, `origin_y_pixels`, `pixels_per_unit`, `width_pixels` |
| `turboism.cubism.model` | `ModelObjectCreateRequest` | `name`, `parent` |
| `turboism.cubism.model` | `MotionSyncSettings.MappingDetail` | `audio_id` |
| `turboism.cubism.model` | `Rotate3DConfig` | `camera_x`, `camera_y`, `center_x`, `center_y`, `depth_estimation_enabled`, `keyform_scope`, `perspective`, `rotation_method`, `rotation_range_x`, `rotation_range_y`, `symmetry_x`, `symmetry_y`, `z_offset` |
| `turboism.cubism.model` | `YureDeformConfig` | `decay_level`, `expand_scale`, `scale_percent_x`, `scale_percent_y` |
| `turboism.cubism.temporarydeform` | `TemporaryDeformOption` | `id`, `label` |
| `turboism.menu` | `MenuRegistry.MenuContribution` | `action_id`, `menu_path`, `order` |
| `turboism.ui.settings` | `SettingsControl` | `id`, `label` |

## Affected Non-Record Proxy Implementations (32 Classes, 60 Properties)

Update call sites on these proxy types from method calls (`event.prop()`) to property reads (`event.prop`).

| Python Module | Proxy Class | Promoted `@property` Members |
| --- | --- | --- |
| `turboism.config` | `PluginConfigChangedEvent.Before` | `plugin_id` |
| `turboism.cubism.event` | `AnimationResourceLifecycleEvent.BeforeVeto` | `entry_guid`, `operation`, `target_group_guid`, `target_name` |
| `turboism.cubism.event` | `AuthoringTransactionLifecycleEvent.BeforeVeto` | `kind`, `label`, `plugin_id` |
| `turboism.cubism.event` | `DeformerLockEvent.Before` | `deformer` |
| `turboism.cubism.event` | `DeformerOpacityEvent.Before` | `deformer` |
| `turboism.cubism.event` | `DeformerVisibilityEvent.Before` | `deformer` |
| `turboism.cubism.event` | `DrawableGeometryEvent.Before` | `drawable` |
| `turboism.cubism.event` | `DrawableLockEvent.Before` | `drawable` |
| `turboism.cubism.event` | `DrawableOpacityEvent.Before` | `drawable` |
| `turboism.cubism.event` | `DrawableVisibilityEvent.Before` | `drawable` |
| `turboism.cubism.event` | `EditSessionLifecycleEvent.BeforeVeto` | `document`, `kind`, `plugin_id` |
| `turboism.cubism.event` | `EditorClipboardLifecycleEvent.BeforeVeto` | `operation` |
| `turboism.cubism.event` | `EditorExitEvent.BeforeVeto` | `editor` |
| `turboism.cubism.event` | `ExternalAppLinkLifecycleEvent.BeforeVeto` | `descriptor` |
| `turboism.cubism.event` | `HistoryLifecycleEvent.BeforeVeto` | `kind` |
| `turboism.cubism.event` | `MeshEditLifecycleEvent.BeforeVeto` | `operation`, `requested_count` |
| `turboism.cubism.event` | `ModelObjectLifecycleEvent.BeforeVeto` | `delete_policy`, `kind`, `operation`, `parent`, `target` |
| `turboism.cubism.event` | `ModelTemplateLifecycleEvent.BeforeVeto` | `operation`, `template_id` |
| `turboism.cubism.event` | `ParameterStructureLifecycleEvent.BeforeVeto` | `group_id`, `group_name`, `model_identity`, `operation`, `parameter_ids` |
| `turboism.cubism.event` | `ParameterValueEvent.Before` | `parameter` |
| `turboism.cubism.event` | `PartNameEvent.Before` | `part` |
| `turboism.cubism.event` | `PartOpacityEvent.Before` | `part` |
| `turboism.cubism.event` | `PhysicsBakeLifecycleEvent.BeforeVeto` | `mode`, `model_identity`, `target_scene` |
| `turboism.cubism.event` | `PhysicsSettingsLifecycleEvent.BeforeVeto` | `group_count`, `model_identity`, `operation`, `setting_fps` |
| `turboism.cubism.event` | `ProjectFileLifecycleEvent.BeforeVeto` | `operation` |
| `turboism.cubism.event` | `PsdTextureReplaceLifecycleEvent.BeforeVeto` | `model_identity`, `operation`, `source_file_name`, `target_raw_image` |
| `turboism.cubism.event` | `RotationDeformerBaseAngleEvent.Before` | `deformer` |
| `turboism.cubism.event` | `RotationDeformerFormEvent.Before` | `deformer` |
| `turboism.cubism.event` | `TemporaryDeformLifecycleEvent.BeforeVeto` | `kind`, `plugin_id`, `qualified_id`, `tool_id` |
| `turboism.cubism.event` | `TextureAtlasLifecycleEvent.BeforeVeto` | `operation` |
| `turboism.cubism.event` | `WarpDeformerGridEvent.Before` | `deformer` |
| `turboism.cubism.export` | `ExportLifecycleEvent.BeforeVeto` | `descriptor` |

## Affected Record Non-Component Overrides (3 Classes, 3 Properties)

These record classes declare a zero-argument Java method overriding a promoted ancestor interface accessor rather than a record component of the same name. They now expose `@property` so they remain type- and runtime-compatible with their supertype.

| Python Module | Record Class | Promoted `@property` Members |
| --- | --- | --- |
| `turboism.cubism.event` | `EditorExitEvent.After` | `editor` |
| `turboism.cubism.event` | `ProjectFileLifecycleEvent.After` | `operation` |
| `turboism.cubism.model` | `ModelObjectCreateRequest.Glue` | `parent` |
