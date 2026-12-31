package dev.turboism.core.event;

import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.action.ActionInvocationEvent;
import dev.turboism.sdk.appearance.AppearanceChangedEvent;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent;
import dev.turboism.sdk.cubism.backup.BackupCompletedEvent;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent;
import dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismActivityChangedEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.DeformerLockEvent;
import dev.turboism.sdk.cubism.event.DeformerOpacityEvent;
import dev.turboism.sdk.cubism.event.DeformerVisibilityEvent;
import dev.turboism.sdk.cubism.event.DrawableGeometryEvent;
import dev.turboism.sdk.cubism.event.DrawableLockEvent;
import dev.turboism.sdk.cubism.event.DrawableOpacityEvent;
import dev.turboism.sdk.cubism.event.DrawableVisibilityEvent;
import dev.turboism.sdk.cubism.event.EditSessionLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorExitEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerBaseAngleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerFormEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.event.TemporaryDeformLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.event.WarpDeformerGridEvent;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloStateChangedEvent;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.cubism.worktime.ProjectWorkTimeChangedEvent;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.performance.PerformanceSampleEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.runtime.CubismLogBatchEvent;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.SceneTableHeaderClickEvent;
import dev.turboism.sdk.ui.table.SceneTableItemOrderEvent;
import dev.turboism.sdk.ui.table.SceneTableSnapshotEvent;
import dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Domain permissions required by event subscription types. */
public final class EventSubscriptionPermissionCatalog {

    private static final String SUBSCRIBE_OP_PREFIX = "event.subscribe.";
    private static final String DELIVER_OP_PREFIX = "event.deliver.";

    /**
     * Caches per-event-class required permissions and prebuilt operation names using
     * {@link ClassValue} so hot-reloaded plugin event classes remain collectible.
     */
    private static final ReflectCaches.PerClassCache<CachedEventPermissions> CACHE = ReflectCaches.perClass(type -> {
        // Cache is only queried with Class<? extends TurboismEvent> keys.
        @SuppressWarnings("unchecked")
        final Set<String> permissions = computeRequiredPermissions((Class<? extends EventBus.TurboismEvent>) type);
        final String[] array = permissions.toArray(String[]::new);
        return new CachedEventPermissions(
                permissions, array, SUBSCRIBE_OP_PREFIX + type.getName(), DELIVER_OP_PREFIX + type.getName());
    });

    private EventSubscriptionPermissionCatalog() {}

    /**
     * Checks every permission required to subscribe to the requested event type.
     *
     * @param subscriptionType the subscription type
     * @param permissionChecker the permission checker
     */
    public static void check(
            final Class<? extends EventBus.TurboismEvent> subscriptionType, final PermissionChecker permissionChecker) {
        final Class<? extends EventBus.TurboismEvent> type =
                Objects.requireNonNull(subscriptionType, "subscriptionType");
        final PermissionChecker checker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        final CachedEventPermissions cached = CACHE.get(type);
        for (final String permission : cached.permissionArray) {
            checker.check(permission, cached.subscribeOperation);
        }
    }

    /**
     * Non-throwing per-delivery permission probe: evaluates the permissions the
     * <em>concrete</em> event type requires against the owner's checker. A broad
     * (root/supertype) subscription is therefore authorized per delivered event,
     * not per subscription type — it receives exactly the subset its owner is
     * allowed to observe.
     *
     * @return true when every required domain permission is granted
     * @param concreteType the concrete type
     * @param permissionChecker the permission checker
     */
    public static boolean isPermitted(
            final Class<? extends EventBus.TurboismEvent> concreteType, final PermissionChecker permissionChecker) {
        final PermissionChecker checker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        final CachedEventPermissions cached = CACHE.get(Objects.requireNonNull(concreteType, "concreteType"));
        final String[] permissions = cached.permissionArray;
        if (permissions.length == 0) {
            return true;
        }
        final String operation = cached.deliverOperation;
        for (final String permission : permissions) {
            try {
                checker.check(permission, operation);
            } catch (dev.turboism.sdk.permission.CubismPermissionException denied) {
                return false;
            }
        }
        return true;
    }

    /**
     * Validates that a descriptor declares permissions required by its subscribers.
     *
     * @param descriptor the descriptor
     * @param subscribers the subscribers
     */
    public static void requireDeclared(
            final PluginDescriptor descriptor, final List<EventSubscriberDescriptor> subscribers) {
        final PluginDescriptor plugin = Objects.requireNonNull(descriptor, "descriptor");
        final Set<String> declared = plugin.permissions().stream()
                .map(PluginDescriptor.PermissionRef::id)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        for (EventSubscriberDescriptor subscriber : Objects.requireNonNull(subscribers, "subscribers")) {
            for (String permission : CACHE.get(subscriber.eventType()).permissionArray) {
                if (!declared.contains(permission)) {
                    throw new IllegalArgumentException("@SubscribeEvent for "
                            + subscriber.eventType().getName() + " requires " + permission + ": " + plugin.id());
                }
            }
        }
    }

    /**
     * Returns the immutable set of domain or intercept permission IDs required for the given
     * event type. Root supertypes return an empty set because authorization is evaluated per
     * concrete event type at delivery time.
     *
     * @param subscriptionType event class or supertype
     * @return immutable set of required permission IDs
     */
    public static Set<String> requiredPermissions(final Class<? extends EventBus.TurboismEvent> subscriptionType) {
        return CACHE.get(Objects.requireNonNull(subscriptionType, "subscriptionType")).permissions;
    }

    private record CachedEventPermissions(
            Set<String> permissions, String[] permissionArray, String subscribeOperation, String deliverOperation) {}

    private static Set<String> computeRequiredPermissions(
            final Class<? extends EventBus.TurboismEvent> subscriptionType) {
        if (subscriptionType == EventBus.TurboismEvent.class
                || subscriptionType == dev.turboism.sdk.event.TurboismEvent.class
                || subscriptionType == CancellableEvent.class) {
            return Set.of();
        }
        if (subscriptionType == ProjectFileLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_PROJECT_INTERCEPT);
        }
        if (subscriptionType == EditorExitEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_EDITOR_INTERCEPT);
        }
        if (subscriptionType == BackupLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_BACKUP_INTERCEPT);
        }
        if (subscriptionType == ExportLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_EXPORT_INTERCEPT);
        }
        if (subscriptionType == ActionInvocationEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_ACTION_INVOCATION_INTERCEPT);
        }
        if (subscriptionType == HistoryLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_HISTORY_INTERCEPT);
        }
        if (subscriptionType == EditorClipboardLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_CLIPBOARD_INTERCEPT);
        }
        if (subscriptionType == TextureAtlasLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_TEXTURE_ATLAS_INTERCEPT);
        }
        if (subscriptionType == ExternalAppLinkLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_EXTERNAL_APP_LINK_INTERCEPT);
        }
        if (subscriptionType == EditSessionLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_EDIT_SESSION_INTERCEPT);
        }
        if (subscriptionType == TemporaryDeformLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_TEMPORARY_DEFORM_INTERCEPT);
        }
        if (subscriptionType == ModelObjectLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_OBJECT_INTERCEPT);
        }
        if (subscriptionType == AuthoringTransactionLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_AUTHORING_TRANSACTION_INTERCEPT);
        }
        if (subscriptionType == PhysicsSettingsLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_PHYSICS_SETTINGS_INTERCEPT);
        }
        if (subscriptionType == PhysicsBakeLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_PHYSICS_BAKE_INTERCEPT);
        }
        if (subscriptionType == ModelTemplateLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_TEMPLATE_INTERCEPT);
        }
        if (subscriptionType == MeshEditLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_MESH_EDIT_INTERCEPT);
        }
        if (subscriptionType == PsdTextureReplaceLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_PSD_REPLACE_INTERCEPT);
        }
        if (subscriptionType == AnimationResourceLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_ANIMATION_RESOURCE_INTERCEPT);
        }
        if (subscriptionType == ParameterStructureLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_PARAMETER_STRUCTURE_INTERCEPT);
        }
        if (subscriptionType == ShapeCopyPasteLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_SHAPE_COPY_PASTE_INTERCEPT);
        }
        if (subscriptionType == AnimationParameterBookmarkLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_ANIMATION_PARAMETER_BOOKMARK_INTERCEPT);
        }
        if (subscriptionType == AnimationParameterGroupLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT);
        }
        if (subscriptionType == OwViewerLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_OW_VIEWER_INTERCEPT);
        }
        if (subscriptionType == MirrorRelationLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_MIRROR_RELATION_INTERCEPT);
        }
        if (subscriptionType == DeformBrushLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_DEFORM_BRUSH_INTERCEPT);
        }
        if (subscriptionType == ModelingGuideLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_MODELING_GUIDE_INTERCEPT);
        }
        if (subscriptionType == ArtMeshMirrorLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_ART_MESH_MIRROR_INTERCEPT);
        }
        if (subscriptionType == ModelingTempSnapshotLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_TEMP_SNAPSHOT_INTERCEPT);
        }
        if (subscriptionType == ModelingSoloLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_MODELING_SOLO_INTERCEPT);
        }
        if (subscriptionType == DocumentArchiveLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_CUBISM_ARCHIVE_INTERCEPT);
        }
        if (subscriptionType == WorkspaceLifecycleEvent.BeforeVeto.class) {
            return Set.of(PermissionIds.TURBOISM_UI_WORKSPACE_INTERCEPT);
        }
        final Set<String> permissions = new LinkedHashSet<>();
        if (subscriptionType.isAssignableFrom(ParameterValueEvent.Before.class)
                || subscriptionType.isAssignableFrom(PartOpacityEvent.Before.class)
                || subscriptionType.isAssignableFrom(PartNameEvent.Before.class)
                || subscriptionType.isAssignableFrom(DrawableOpacityEvent.Before.class)
                || subscriptionType.isAssignableFrom(DrawableVisibilityEvent.Before.class)
                || subscriptionType.isAssignableFrom(DrawableLockEvent.Before.class)
                || subscriptionType.isAssignableFrom(DrawableGeometryEvent.Before.class)
                || subscriptionType.isAssignableFrom(DeformerOpacityEvent.Before.class)
                || subscriptionType.isAssignableFrom(DeformerVisibilityEvent.Before.class)
                || subscriptionType.isAssignableFrom(DeformerLockEvent.Before.class)
                || subscriptionType.isAssignableFrom(WarpDeformerGridEvent.Before.class)
                || subscriptionType.isAssignableFrom(RotationDeformerBaseAngleEvent.Before.class)
                || subscriptionType.isAssignableFrom(RotationDeformerFormEvent.Before.class)) {
            permissions.add(PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT);
        }
        if (covers(subscriptionType, AppearanceChangedEvent.class)
                || covers(subscriptionType, AppearanceChangedEvent.Family.class)) {
            permissions.add(PermissionIds.TURBOISM_UI_APPEARANCE_OBSERVE);
        }
        if (covers(subscriptionType, WorkspaceLifecycleEvent.class)
                || covers(subscriptionType, WorkspaceLifecycleEvent.Family.class)) {
            permissions.add(PermissionIds.TURBOISM_UI_WORKSPACE_OBSERVE);
        }
        if (covers(subscriptionType, BackupCompletedEvent.class)
                || covers(subscriptionType, BackupLifecycleEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE);
        }
        if (covers(subscriptionType, ExportLifecycleEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_CUBISM_EXPORT_OBSERVE);
        }
        if (covers(subscriptionType, ExternalAppLinkStateChangedEvent.class)
                || covers(subscriptionType, ExternalAppLinkLifecycleEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_NETWORK);
        }
        if (covers(subscriptionType, PluginConfigChangedEvent.On.class)
                || covers(subscriptionType, PluginConfigChangedEvent.After.class)) {
            permissions.add(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ);
        }
        if (covers(subscriptionType, PluginConfigChangedEvent.Before.class)) {
            permissions.add(PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
        }
        if (covers(subscriptionType, ProjectDocumentLifecycleEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
        }
        if (covers(subscriptionType, DocumentArchiveSettingsChangedEvent.class)
                || covers(subscriptionType, DocumentArchiveLifecycleEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_CUBISM_ARCHIVE_READ);
        }
        if (covers(subscriptionType, HistoryLifecycleEvent.class)
                || covers(subscriptionType, EditorClipboardLifecycleEvent.class)
                || covers(subscriptionType, TextureAtlasLifecycleEvent.class)
                || covers(subscriptionType, EditSessionLifecycleEvent.class)
                || covers(subscriptionType, TemporaryDeformLifecycleEvent.class)
                || covers(subscriptionType, ModelObjectLifecycleEvent.class)
                || covers(subscriptionType, AuthoringTransactionLifecycleEvent.class)
                || covers(subscriptionType, PhysicsSettingsLifecycleEvent.class)
                || covers(subscriptionType, PhysicsBakeLifecycleEvent.class)
                || covers(subscriptionType, ModelTemplateLifecycleEvent.class)
                || covers(subscriptionType, MeshEditLifecycleEvent.class)
                || covers(subscriptionType, MirrorRelationLifecycleEvent.class)
                || covers(subscriptionType, DeformBrushLifecycleEvent.class)
                || covers(subscriptionType, ModelingGuideLifecycleEvent.class)
                || covers(subscriptionType, ArtMeshMirrorLifecycleEvent.class)
                || covers(subscriptionType, ModelingTempSnapshotLifecycleEvent.class)
                || covers(subscriptionType, ModelingSoloLifecycleEvent.class)
                || covers(subscriptionType, PsdTextureReplaceLifecycleEvent.class)
                || covers(subscriptionType, AnimationResourceLifecycleEvent.class)
                || covers(subscriptionType, AnimationParameterBookmarkLifecycleEvent.class)
                || covers(subscriptionType, AnimationParameterGroupLifecycleEvent.class)
                || covers(subscriptionType, ShapeCopyPasteLifecycleEvent.class)
                || covers(subscriptionType, ParameterStructureLifecycleEvent.class)
                || covers(subscriptionType, OwViewerLifecycleEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE);
        }
        if (subscriptionType.isAssignableFrom(SelectionChangedEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_CUBISM_SELECTION_OBSERVE);
        }
        if (subscriptionType.isAssignableFrom(CubismActivityChangedEvent.class)
                || subscriptionType.isAssignableFrom(ProjectWorkTimeChangedEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_CUBISM_PROJECT_READ);
        }
        if (subscriptionType.isAssignableFrom(SceneTableHeaderClickEvent.class)
                || subscriptionType.isAssignableFrom(SceneTableSnapshotEvent.class)
                || subscriptionType.isAssignableFrom(SceneTableItemOrderEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_UI_SCENE_TABLE_OBSERVE);
        }
        if (subscriptionType.isAssignableFrom(CubismLogBatchEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_CUBISM_LOG_OBSERVE);
        }
        if (subscriptionType.isAssignableFrom(PerformanceSampleEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_PERFORMANCE_SAMPLE_OBSERVE);
        }
        if (covers(subscriptionType, ActionInvocationEvent.class)
                || covers(subscriptionType, ActionInvocationEvent.Family.class)) {
            permissions.add(PermissionIds.TURBOISM_ACTION_INVOCATION_OBSERVE);
        }
        if (covers(subscriptionType, PluginLifecycleEvent.class)
                || covers(subscriptionType, PluginLifecycleEvent.Family.class)) {
            permissions.add(PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE);
        }
        if (subscriptionType.isAssignableFrom(PreviewFocusEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_UI_VIEWPORT_READ);
        }
        if (subscriptionType.isAssignableFrom(HostTableEvent.class)
                || subscriptionType.isAssignableFrom(HostPanelSurfaceEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE);
        }
        if (subscriptionType.isAssignableFrom(ParameterValueEvent.On.class)
                || subscriptionType.isAssignableFrom(ParameterValueEvent.After.class)
                || subscriptionType.isAssignableFrom(PartOpacityEvent.On.class)
                || subscriptionType.isAssignableFrom(PartOpacityEvent.After.class)
                || subscriptionType.isAssignableFrom(PartNameEvent.On.class)
                || subscriptionType.isAssignableFrom(PartNameEvent.After.class)
                || subscriptionType.isAssignableFrom(DrawableOpacityEvent.On.class)
                || subscriptionType.isAssignableFrom(DrawableOpacityEvent.After.class)
                || subscriptionType.isAssignableFrom(DrawableVisibilityEvent.On.class)
                || subscriptionType.isAssignableFrom(DrawableVisibilityEvent.After.class)
                || subscriptionType.isAssignableFrom(DrawableLockEvent.On.class)
                || subscriptionType.isAssignableFrom(DrawableLockEvent.After.class)
                || subscriptionType.isAssignableFrom(DrawableGeometryEvent.On.class)
                || subscriptionType.isAssignableFrom(DrawableGeometryEvent.After.class)
                || subscriptionType.isAssignableFrom(DeformerOpacityEvent.On.class)
                || subscriptionType.isAssignableFrom(DeformerOpacityEvent.After.class)
                || subscriptionType.isAssignableFrom(DeformerVisibilityEvent.On.class)
                || subscriptionType.isAssignableFrom(DeformerVisibilityEvent.After.class)
                || subscriptionType.isAssignableFrom(DeformerLockEvent.On.class)
                || subscriptionType.isAssignableFrom(DeformerLockEvent.After.class)
                || subscriptionType.isAssignableFrom(WarpDeformerGridEvent.On.class)
                || subscriptionType.isAssignableFrom(WarpDeformerGridEvent.After.class)
                || subscriptionType.isAssignableFrom(RotationDeformerBaseAngleEvent.On.class)
                || subscriptionType.isAssignableFrom(RotationDeformerBaseAngleEvent.After.class)
                || subscriptionType.isAssignableFrom(RotationDeformerFormEvent.On.class)
                || subscriptionType.isAssignableFrom(RotationDeformerFormEvent.After.class)
                || subscriptionType.isAssignableFrom(CubismOperationLifecycleEvent.Before.class)
                || subscriptionType.isAssignableFrom(CubismOperationLifecycleEvent.On.class)
                || subscriptionType.isAssignableFrom(CubismOperationLifecycleEvent.After.class)
                || subscriptionType.isAssignableFrom(ProjectFileLifecycleEvent.Before.class)
                || subscriptionType.isAssignableFrom(ProjectFileLifecycleEvent.On.class)
                || subscriptionType.isAssignableFrom(ProjectFileLifecycleEvent.After.class)
                || subscriptionType.isAssignableFrom(EditorStartupEvent.Before.class)
                || subscriptionType.isAssignableFrom(EditorStartupEvent.On.class)
                || subscriptionType.isAssignableFrom(EditorStartupEvent.After.class)
                || subscriptionType.isAssignableFrom(EditorExitEvent.Before.class)
                || subscriptionType.isAssignableFrom(EditorExitEvent.On.class)
                || subscriptionType.isAssignableFrom(EditorExitEvent.After.class)
                || subscriptionType.isAssignableFrom(ModelUpdateEvent.Before.class)
                || subscriptionType.isAssignableFrom(ModelUpdateEvent.On.class)
                || subscriptionType.isAssignableFrom(ModelUpdateEvent.After.class)
                || subscriptionType.isAssignableFrom(ModelingSoloStateChangedEvent.class)
                || subscriptionType.isAssignableFrom(MirrorConflictEvent.class)
                || subscriptionType.isAssignableFrom(MirrorParametersAutoMappedEvent.class)
                || subscriptionType.isAssignableFrom(MirrorRelationHealthEvent.class)) {
            permissions.add(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE);
        }
        return Set.copyOf(permissions);
    }

    /**
     * Reports whether a subscription on {@code subscriptionType} observes {@code familyOrState}.
     *
     * <p>Two inheritance cases count: the subscription type is a supertype of {@code familyOrState}
     * (covering root/family subscriptions and exact matches), or {@code familyOrState} is a
     * supertype of {@code subscriptionType} (covering member-state subscriptions against a sealed
     * family root).</p>
     */
    private static boolean covers(
            final Class<? extends EventBus.TurboismEvent> subscriptionType,
            final Class<? extends EventBus.TurboismEvent> familyOrState) {
        return subscriptionType.isAssignableFrom(familyOrState) || familyOrState.isAssignableFrom(subscriptionType);
    }
}
