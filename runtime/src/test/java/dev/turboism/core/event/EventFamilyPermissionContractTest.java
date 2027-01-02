package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.action.ActionInvocationEvent;
import dev.turboism.sdk.appearance.AppearanceBase;
import dev.turboism.sdk.appearance.AppearanceChangedEvent;
import dev.turboism.sdk.appearance.AppearanceStatus;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent;
import dev.turboism.sdk.cubism.backup.BackupCompletedEvent;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.EditSessionLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorExitEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent;
import dev.turboism.sdk.cubism.event.TemporaryDeformLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkStatus;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.workspace.WorkspaceOperationResult;
import dev.turboism.sdk.ui.workspace.WorkspaceStatus;
import dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pins the domain permission each newly added event family requires.
 *
 * <p>The permission catalog decides which subscribers may observe a runtime-owned event, so a
 * missing entry would silently widen a permission boundary. Each case names the exact permission
 * set the family root and its mutable members require.</p>
 */
class EventFamilyPermissionContractTest {

    @Test
    void actionInvocationPhasesRequireTheInvocationObservePermission() {
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.class));
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.Family.class));
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.Before.class));
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.On.class));
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.After.class));
    }

    @Test
    void appearancePhasesRequireTheAppearanceObservePermission() {
        assertEquals(Set.of(PermissionIds.APPEARANCE), requiredPermissions(AppearanceChangedEvent.class));
        assertEquals(Set.of(PermissionIds.APPEARANCE), requiredPermissions(AppearanceChangedEvent.Family.class));
        assertEquals(Set.of(PermissionIds.APPEARANCE), requiredPermissions(AppearanceChangedEvent.Before.class));
        assertEquals(Set.of(PermissionIds.APPEARANCE), requiredPermissions(AppearanceChangedEvent.On.class));
        assertEquals(Set.of(PermissionIds.APPEARANCE), requiredPermissions(AppearanceChangedEvent.After.class));
    }

    @Test
    void pluginLifecyclePhasesRequireTheLifecycleObservePermission() {
        assertEquals(Set.of(PermissionIds.PLUGIN_LIFECYCLE), requiredPermissions(PluginLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.PLUGIN_LIFECYCLE), requiredPermissions(PluginLifecycleEvent.Family.class));
        assertEquals(Set.of(PermissionIds.PLUGIN_LIFECYCLE), requiredPermissions(PluginLifecycleEvent.Before.class));
        assertEquals(Set.of(PermissionIds.PLUGIN_LIFECYCLE), requiredPermissions(PluginLifecycleEvent.On.class));
        assertEquals(Set.of(PermissionIds.PLUGIN_LIFECYCLE), requiredPermissions(PluginLifecycleEvent.After.class));
    }

    @Test
    void backupLifecycleRequiresTheBackupObservePermission() {
        assertEquals(Set.of(PermissionIds.BACKUP), requiredPermissions(BackupLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.BACKUP), requiredPermissions(BackupLifecycleEvent.Before.class));
        assertEquals(Set.of(PermissionIds.BACKUP), requiredPermissions(BackupLifecycleEvent.On.class));
        assertEquals(Set.of(PermissionIds.BACKUP), requiredPermissions(BackupLifecycleEvent.After.class));
        assertEquals(Set.of(PermissionIds.BACKUP), requiredPermissions(BackupLifecycleEvent.Failed.class));
    }

    @Test
    void pluginConfigChangeRequiresReadForObservationsAndWriteForTheVetoScope() {
        assertEquals(Set.of(PermissionIds.CONFIG_READ), requiredPermissions(PluginConfigChangedEvent.On.class));
        assertEquals(Set.of(PermissionIds.CONFIG_READ), requiredPermissions(PluginConfigChangedEvent.After.class));
        assertEquals(Set.of(PermissionIds.CONFIG_WRITE), requiredPermissions(PluginConfigChangedEvent.Before.class));
        assertEquals(Set.of(), requiredPermissions(CancellableEvent.class));
    }

    @Test
    void beforeVetoEventsRequireTheirDedicatedDomainInterceptPermissions() {
        assertEquals(
                Set.of(PermissionIds.PROJECT_INTERCEPT),
                requiredPermissions(ProjectFileLifecycleEvent.BeforeVeto.class));
        assertEquals(Set.of(PermissionIds.EDITOR_INTERCEPT), requiredPermissions(EditorExitEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.ACTION_INTERCEPT), requiredPermissions(ActionInvocationEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.BACKUP_INTERCEPT), requiredPermissions(BackupLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.EXPORT_INTERCEPT), requiredPermissions(ExportLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.IMPORT_INTERCEPT), requiredPermissions(ImportLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.ARCHIVE_INTERCEPT),
                requiredPermissions(DocumentArchiveLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.HISTORY_INTERCEPT), requiredPermissions(HistoryLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.CLIPBOARD_INTERCEPT),
                requiredPermissions(EditorClipboardLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.TEXTURE_ATLAS_INTERCEPT),
                requiredPermissions(TextureAtlasLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.EXTERNAL_APP_LINK_INTERCEPT),
                requiredPermissions(ExternalAppLinkLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.EDIT_SESSION_INTERCEPT),
                requiredPermissions(EditSessionLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.TEMPORARY_DEFORM_INTERCEPT),
                requiredPermissions(TemporaryDeformLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.MODEL_OBJECT_INTERCEPT),
                requiredPermissions(ModelObjectLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.ART_PATH_INTERCEPT),
                requiredPermissions(dev.turboism.sdk.cubism.modeling.ArtPathLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.ALIAS_INTERCEPT),
                requiredPermissions(dev.turboism.sdk.cubism.modeling.AliasLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.GLUE_INTERCEPT),
                requiredPermissions(dev.turboism.sdk.cubism.modeling.GlueLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.AUTHORING_TRANSACTION_INTERCEPT),
                requiredPermissions(AuthoringTransactionLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.PHYSICS_SETTINGS_INTERCEPT),
                requiredPermissions(PhysicsSettingsLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.PHYSICS_SIMULATOR_INTERCEPT),
                requiredPermissions(PhysicsSimulatorLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.PHYSICS_BAKE_INTERCEPT),
                requiredPermissions(PhysicsBakeLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.MODEL_TEMPLATE_INTERCEPT),
                requiredPermissions(ModelTemplateLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.MESH_EDIT_INTERCEPT),
                requiredPermissions(MeshEditLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.PSD_REPLACE_INTERCEPT),
                requiredPermissions(PsdTextureReplaceLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.MODEL_IMAGE_INTERCEPT),
                requiredPermissions(ModelImageLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.ANIMATION_RESOURCE_INTERCEPT),
                requiredPermissions(dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.PARAMETER_CONTROLLER_INTERCEPT),
                requiredPermissions(dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.PARAMETER_STRUCTURE_INTERCEPT),
                requiredPermissions(dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.OW_VIEWER_INTERCEPT),
                requiredPermissions(dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.DEFORM_BRUSH_INTERCEPT),
                requiredPermissions(dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.MODELING_GUIDE_INTERCEPT),
                requiredPermissions(dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.ART_MESH_MIRROR_INTERCEPT),
                requiredPermissions(dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.TEMP_SNAPSHOT_INTERCEPT),
                requiredPermissions(
                        dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.MODELING_SOLO_INTERCEPT),
                requiredPermissions(dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.MODELING_COMMAND_INTERCEPT),
                requiredPermissions(dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.WORKSPACE_INTERCEPT),
                requiredPermissions(WorkspaceLifecycleEvent.BeforeVeto.class));

        // The observe permission alone never grants a hook-family or session-family veto.
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(HistoryLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(TextureAtlasLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(EditSessionLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(EditSessionLifecycleEvent.Before.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(EditSessionLifecycleEvent.On.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(EditSessionLifecycleEvent.After.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(TemporaryDeformLifecycleEvent.class));
        assertEquals(
                Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(TemporaryDeformLifecycleEvent.Before.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(TemporaryDeformLifecycleEvent.On.class));
        assertEquals(
                Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(TemporaryDeformLifecycleEvent.After.class));
        for (final Class<? extends TurboismEvent> observeEvent : List.of(
                ModelObjectLifecycleEvent.class,
                ModelObjectLifecycleEvent.Before.class,
                ModelObjectLifecycleEvent.On.class,
                ModelObjectLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.modeling.ArtPathLifecycleEvent.class,
                dev.turboism.sdk.cubism.modeling.ArtPathLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.ArtPathLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.modeling.ArtPathLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.modeling.AliasLifecycleEvent.class,
                dev.turboism.sdk.cubism.modeling.AliasLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.AliasLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.modeling.AliasLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.modeling.GlueLifecycleEvent.class,
                dev.turboism.sdk.cubism.modeling.GlueLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.GlueLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.modeling.GlueLifecycleEvent.After.class,
                AuthoringTransactionLifecycleEvent.class,
                AuthoringTransactionLifecycleEvent.Before.class,
                AuthoringTransactionLifecycleEvent.On.class,
                AuthoringTransactionLifecycleEvent.After.class,
                PhysicsSettingsLifecycleEvent.class,
                PhysicsSettingsLifecycleEvent.Before.class,
                PhysicsSettingsLifecycleEvent.On.class,
                PhysicsSettingsLifecycleEvent.After.class,
                PhysicsSimulatorLifecycleEvent.class,
                PhysicsSimulatorLifecycleEvent.Before.class,
                PhysicsSimulatorLifecycleEvent.On.class,
                PhysicsSimulatorLifecycleEvent.After.class,
                PhysicsBakeLifecycleEvent.class,
                PhysicsBakeLifecycleEvent.Before.class,
                PhysicsBakeLifecycleEvent.On.class,
                PhysicsBakeLifecycleEvent.After.class,
                ModelTemplateLifecycleEvent.class,
                ModelTemplateLifecycleEvent.Before.class,
                ModelTemplateLifecycleEvent.On.class,
                ModelTemplateLifecycleEvent.After.class,
                MeshEditLifecycleEvent.class,
                MeshEditLifecycleEvent.Before.class,
                MeshEditLifecycleEvent.On.class,
                MeshEditLifecycleEvent.After.class,
                PsdTextureReplaceLifecycleEvent.class,
                PsdTextureReplaceLifecycleEvent.Before.class,
                PsdTextureReplaceLifecycleEvent.On.class,
                PsdTextureReplaceLifecycleEvent.After.class,
                ModelImageLifecycleEvent.class,
                ModelImageLifecycleEvent.Before.class,
                ModelImageLifecycleEvent.On.class,
                ModelImageLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent.class,
                dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.class,
                dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.class,
                dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.class,
                dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.class,
                dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.class,
                dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.class,
                dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.class,
                dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.class,
                dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.After.class,
                dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.class,
                dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.On.class,
                dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.After.class)) {
            assertEquals(
                    Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(observeEvent), observeEvent.getName());
        }

        // Family roots and observation phases remain unwidened.
        assertEquals(Set.of(PermissionIds.BACKUP), requiredPermissions(BackupLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.class));
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.Family.class));
        assertEquals(Set.of(PermissionIds.EXPORT_OBSERVE), requiredPermissions(ExportLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.EXPORT_OBSERVE), requiredPermissions(ExportLifecycleEvent.Before.class));
        assertEquals(Set.of(PermissionIds.EXPORT_OBSERVE), requiredPermissions(ExportLifecycleEvent.On.class));
        assertEquals(Set.of(PermissionIds.EXPORT_OBSERVE), requiredPermissions(ExportLifecycleEvent.After.class));
        assertEquals(Set.of(PermissionIds.IMPORT_OBSERVE), requiredPermissions(ImportLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.IMPORT_OBSERVE), requiredPermissions(ImportLifecycleEvent.Before.class));
        assertEquals(Set.of(PermissionIds.IMPORT_OBSERVE), requiredPermissions(ImportLifecycleEvent.On.class));
        assertEquals(Set.of(PermissionIds.IMPORT_OBSERVE), requiredPermissions(ImportLifecycleEvent.After.class));
        assertEquals(Set.of(PermissionIds.ARCHIVE_READ), requiredPermissions(DocumentArchiveLifecycleEvent.class));
        assertEquals(
                Set.of(PermissionIds.ARCHIVE_READ), requiredPermissions(DocumentArchiveLifecycleEvent.Before.class));
        assertEquals(Set.of(PermissionIds.ARCHIVE_READ), requiredPermissions(DocumentArchiveLifecycleEvent.On.class));
        assertEquals(
                Set.of(PermissionIds.ARCHIVE_READ), requiredPermissions(DocumentArchiveLifecycleEvent.After.class));
        assertEquals(Set.of(PermissionIds.WORKSPACE_OBSERVE), requiredPermissions(WorkspaceLifecycleEvent.class));
        assertEquals(
                Set.of(PermissionIds.WORKSPACE_OBSERVE), requiredPermissions(WorkspaceLifecycleEvent.Family.class));
        assertEquals(
                Set.of(PermissionIds.WORKSPACE_OBSERVE), requiredPermissions(WorkspaceLifecycleEvent.Before.class));
        assertEquals(Set.of(PermissionIds.WORKSPACE_OBSERVE), requiredPermissions(WorkspaceLifecycleEvent.On.class));
        assertEquals(Set.of(PermissionIds.WORKSPACE_OBSERVE), requiredPermissions(WorkspaceLifecycleEvent.After.class));

        // BeforeVeto events belong to their sealed family roots and are covered by runtimeOwnedFamilies().
        assertTrue(ActionInvocationEvent.Family.class.isAssignableFrom(ActionInvocationEvent.BeforeVeto.class));
        assertTrue(ProjectFileLifecycleEvent.class.isAssignableFrom(ProjectFileLifecycleEvent.BeforeVeto.class));
        assertTrue(EditorExitEvent.class.isAssignableFrom(EditorExitEvent.BeforeVeto.class));
        assertTrue(BackupLifecycleEvent.class.isAssignableFrom(BackupLifecycleEvent.BeforeVeto.class));
        assertTrue(ExportLifecycleEvent.class.isAssignableFrom(ExportLifecycleEvent.BeforeVeto.class));
        assertTrue(ImportLifecycleEvent.class.isAssignableFrom(ImportLifecycleEvent.BeforeVeto.class));
        assertTrue(
                DocumentArchiveLifecycleEvent.class.isAssignableFrom(DocumentArchiveLifecycleEvent.BeforeVeto.class));
        assertTrue(
                ExternalAppLinkLifecycleEvent.class.isAssignableFrom(ExternalAppLinkLifecycleEvent.BeforeVeto.class));
        assertTrue(WorkspaceLifecycleEvent.Family.class.isAssignableFrom(WorkspaceLifecycleEvent.BeforeVeto.class));
        for (final Class<?> beforeVeto : List.of(
                ProjectFileLifecycleEvent.BeforeVeto.class,
                EditorExitEvent.BeforeVeto.class,
                BackupLifecycleEvent.BeforeVeto.class,
                ActionInvocationEvent.BeforeVeto.class,
                ExportLifecycleEvent.BeforeVeto.class,
                ImportLifecycleEvent.BeforeVeto.class,
                DocumentArchiveLifecycleEvent.BeforeVeto.class,
                ExternalAppLinkLifecycleEvent.BeforeVeto.class,
                EditSessionLifecycleEvent.BeforeVeto.class,
                TemporaryDeformLifecycleEvent.BeforeVeto.class,
                ModelObjectLifecycleEvent.BeforeVeto.class,
                AuthoringTransactionLifecycleEvent.BeforeVeto.class,
                PhysicsSettingsLifecycleEvent.BeforeVeto.class,
                PhysicsSimulatorLifecycleEvent.BeforeVeto.class,
                PhysicsBakeLifecycleEvent.BeforeVeto.class,
                ModelTemplateLifecycleEvent.BeforeVeto.class,
                MeshEditLifecycleEvent.BeforeVeto.class,
                PsdTextureReplaceLifecycleEvent.BeforeVeto.class,
                ModelImageLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.BeforeVeto.class,
                WorkspaceLifecycleEvent.BeforeVeto.class)) {
            assertTrue(
                    RuntimeEventContractCatalog.runtimeOwnedFamilies().stream()
                            .anyMatch(family -> family.isAssignableFrom(beforeVeto)),
                    "Expected runtimeOwnedFamilies() to cover " + beforeVeto.getName());
            assertTrue(
                    RuntimeEventContractCatalog.isRuntimeOwned(beforeVeto),
                    "Expected isRuntimeOwned to cover " + beforeVeto.getName());
        }
    }

    @Test
    void historyAndTextureAtlasLifecycleRequireTheModelObservePermission() {
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(HistoryLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(HistoryLifecycleEvent.After.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(TextureAtlasLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(TextureAtlasLifecycleEvent.On.class));
    }

    @Test
    void projectDocumentLifecycleRequiresTheProjectReadPermission() {
        assertEquals(Set.of(PermissionIds.PROJECT_READ), requiredPermissions(ProjectDocumentLifecycleEvent.class));
        assertEquals(
                Set.of(PermissionIds.PROJECT_READ), requiredPermissions(ProjectDocumentLifecycleEvent.After.class));
    }

    @Test
    void everyNewFamilyIsRuntimeOwnedSoPluginsCannotForgeIt() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("event.forgery");
            owner.activate();

            for (final dev.turboism.sdk.event.TurboismEvent event : List.of(
                    new BackupLifecycleEvent.Before("backupNow"),
                    new HistoryLifecycleEvent.On(HistoryLifecycleEvent.Kind.UNDO, 1, 0),
                    new EditSessionLifecycleEvent.On(
                            EditSessionLifecycleEvent.Kind.OPEN,
                            new DocumentId("doc-1"),
                            "dev.example.plugin",
                            Optional.empty()),
                    new TemporaryDeformLifecycleEvent.On(
                            TemporaryDeformLifecycleEvent.Kind.ACTIVATE,
                            "dev.example.plugin",
                            "tool-1",
                            "dev.example.plugin#1:tool-1"),
                    new ModelObjectLifecycleEvent.On(
                            ModelObjectLifecycleEvent.Operation.CREATE,
                            ModelObjectKind.PART,
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty()),
                    new AuthoringTransactionLifecycleEvent.On(
                            AuthoringTransactionLifecycleEvent.Kind.EXECUTE,
                            "dev.example.plugin",
                            "tx-1",
                            "tx-id-1",
                            AuthoringTransactionOutcome.COMMITTED),
                    new PhysicsSettingsLifecycleEvent.On(
                            PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 1, 60),
                    new PhysicsSimulatorLifecycleEvent.On(
                            PhysicsSimulatorLifecycleEvent.Operation.CREATE_PRESET, Optional.of("PresetA")),
                    new PhysicsBakeLifecycleEvent.On(
                            PhysicsBakeLifecycleEvent.Mode.SYNC, "model-1", Optional.empty(), 1, 10),
                    new ModelTemplateLifecycleEvent.On(ModelTemplateLifecycleEvent.Operation.APPLY, "tpl-1"),
                    new MeshEditLifecycleEvent.On(MeshEditLifecycleEvent.Operation.ADD_POINTS, 2, false),
                    new PsdTextureReplaceLifecycleEvent.On(
                            PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                            "model-1",
                            new RawImageId("raw-1"),
                            "source.psd",
                            Optional.of(new RawImageId("raw-1"))),
                    new ModelImageLifecycleEvent.On(
                            ModelImageLifecycleEvent.Operation.ADD_MODEL_IMAGE_GROUP,
                            "model-1",
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.of("Head"),
                            Optional.empty(),
                            Optional.empty()),
                    new dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent.On(
                            dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent.Operation.RENAME_RESOURCE,
                            Optional.of("res-guid-1"),
                            Optional.empty(),
                            Optional.of("Hero.cmo3")),
                    new dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.On(
                            dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.Operation.UPSERT_CONTROLLER,
                            "model-1",
                            dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.ScopeKind.MODEL,
                            "model-1",
                            List.of("ctrl-1"),
                            Optional.empty(),
                            Optional.empty()),
                    new dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.On(
                            dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                            "model-1",
                            List.of(new dev.turboism.sdk.cubism.id.ParameterId("ParamNew")),
                            Optional.empty(),
                            Optional.empty()),
                    new dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.On(
                            dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT,
                            Optional.of("model.model3.json")),
                    new dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.On(
                            dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.Operation.UPDATE_SETTINGS,
                            dev.turboism.sdk.cubism.deformbrush.DeformBrushKind.DEFORM,
                            Optional.empty()),
                    new dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.On(
                            dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.Operation.SET_ANGLE,
                            Optional.of(dev.turboism.sdk.cubism.guide.GuideId.of("guide-1")),
                            Optional.of(15.0f),
                            Optional.empty(),
                            Optional.empty()),
                    new dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.On(
                            dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.Operation.SET_ENABLED,
                            Optional.of(true),
                            Optional.empty()),
                    new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT),
                    new ProjectDocumentLifecycleEvent.On(
                            ProjectDocumentLifecycleEvent.Operation.OPEN, Optional.empty(), Optional.empty()),
                    new PluginConfigChangedEvent.On("plugin", "a/b.cfg", Optional.empty()),
                    new ExportLifecycleEvent.Before(new ExportLifecycleEvent.Descriptor(
                            ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                            ExportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty())),
                    new ImportLifecycleEvent.Before(new ImportLifecycleEvent.Descriptor(
                            ImportLifecycleEvent.Kind.MODEL_PART_PACKAGE,
                            ImportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            false)),
                    new CubismOperationLifecycleEvent.On(cubismOperation()))) {
                assertFalse(
                        RuntimeEventContractCatalogAllows.publish(owner, event),
                        event.getClass().getName());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void cubismOperationAndModelUpdateBeforeRequireOnlyModelObservePermission() {
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(CubismOperationLifecycleEvent.class));
        assertEquals(
                Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(CubismOperationLifecycleEvent.Before.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(CubismOperationLifecycleEvent.On.class));
        assertEquals(
                Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(CubismOperationLifecycleEvent.After.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(ModelUpdateEvent.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(ModelUpdateEvent.Before.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(ModelUpdateEvent.On.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(ModelUpdateEvent.After.class));

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final PluginEventBus observeOnlyBus = new PluginEventBus(
                    broker, broker.pluginOwner("dev.example.observe-only"), (permissionId, operation) -> {
                        if (dev.turboism.sdk.permission.PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId)
                                || PermissionIds.MODEL_OBSERVE.equals(permissionId)) {
                            return;
                        }
                        throw new CubismPermissionException("missing " + permissionId);
                    });
            observeOnlyBus.subscribe(CubismOperationLifecycleEvent.Before.class, ignored -> {});
            observeOnlyBus.subscribe(ModelUpdateEvent.Before.class, ignored -> {});
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void bridgedDomainEventsRequireDomainPermissionsAndRejectPluginForgery() {
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(MirrorConflictEvent.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(MirrorRelationHealthEvent.class));
        assertEquals(Set.of(PermissionIds.VIEWPORT_READ), requiredPermissions(PreviewFocusEvent.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(HostPanelSurfaceEvent.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(HostTableEvent.class));

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("event.bridged-forgery");
            owner.activate();

            for (final dev.turboism.sdk.event.TurboismEvent event : List.of(
                    new MirrorConflictEvent("rel-1", "model-1", "L", "R", "conflict"),
                    new MirrorRelationHealthEvent("rel-1", "model-1", MirrorRelationHealthStatus.HEALTHY, "healthy"),
                    PreviewFocusEvent.cleared())) {
                assertFalse(
                        RuntimeEventContractCatalogAllows.publish(owner, event),
                        event.getClass().getName());
            }
            assertFalse(RuntimeEventContractCatalogAllows.publish(
                    owner,
                    new HostPanelSurfaceEvent(
                            HostPanelSurfaceEvent.Kind.OPENED,
                            (dev.turboism.sdk.ui.surface.HostPanelSurface) java.lang.reflect.Proxy.newProxyInstance(
                                    HostPanelSurfaceEvent.class.getClassLoader(),
                                    new Class<?>[] {dev.turboism.sdk.ui.surface.HostPanelSurface.class},
                                    (proxy, method, args) -> null))));
            assertFalse(RuntimeEventContractCatalogAllows.publish(
                    owner, new HostTableEvent(HostTableEvent.Kind.OPENED, (dev.turboism.sdk.ui.table.HostTableSurface)
                            java.lang.reflect.Proxy.newProxyInstance(
                                    HostTableEvent.class.getClassLoader(),
                                    new Class<?>[] {dev.turboism.sdk.ui.table.HostTableSurface.class},
                                    (proxy, method, args) -> null))));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void actionAppearanceAndLifecycleOuterAndPhaseRecordsAreAllBlockedFromPluginPublication() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("event.forgery.phases");
            owner.activate();

            final ActionInvocationEvent invocation =
                    new ActionInvocationEvent("plugin.target", "action.id", Optional.empty(), false, false);
            final AppearanceStatus status = new AppearanceStatus(
                    AppearanceStatus.Availability.AVAILABLE,
                    AppearanceStatus.Source.NATIVE,
                    Optional.of("native.dark"),
                    AppearanceBase.DARK,
                    1L,
                    Optional.empty());
            final AppearanceChangedEvent appearance = new AppearanceChangedEvent(status, status, "plugin.target");
            final PluginLifecycleEvent lifecycle = new PluginLifecycleEvent(
                    "plugin.target", 1L, PluginLifecycleEvent.Phase.LOAD, PluginLifecycleEvent.Outcome.SUCCEEDED);

            final List<dev.turboism.sdk.event.TurboismEvent> forgedEvents = List.of(
                    invocation,
                    new ActionInvocationEvent.BeforeVeto(invocation),
                    new ActionInvocationEvent.Before(invocation),
                    new ActionInvocationEvent.On(invocation),
                    new ActionInvocationEvent.After(invocation, true, 0L, Optional.empty()),
                    appearance,
                    new AppearanceChangedEvent.Before(status, status),
                    new AppearanceChangedEvent.On(status),
                    new AppearanceChangedEvent.After(appearance),
                    lifecycle,
                    new PluginLifecycleEvent.Before("plugin.target", 1L, PluginLifecycleEvent.Phase.LOAD),
                    new PluginLifecycleEvent.On("plugin.target", 1L, PluginLifecycleEvent.Phase.ENABLE),
                    new PluginLifecycleEvent.After(lifecycle));

            assertEquals(13, forgedEvents.size());
            for (final dev.turboism.sdk.event.TurboismEvent event : forgedEvents) {
                assertFalse(
                        RuntimeEventContractCatalogAllows.publish(owner, event),
                        "Expected RuntimeEventContractCatalog to block plugin publication of "
                                + event.getClass().getName());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void everyNestedTurboismEventInsideRuntimeOwnedFamiliesIsCoveredByGuard() {
        final List<Class<? extends dev.turboism.sdk.event.EventBus.TurboismEvent>> families =
                RuntimeEventContractCatalog.runtimeOwnedFamilies();
        for (final Class<? extends dev.turboism.sdk.event.EventBus.TurboismEvent> family : families) {
            for (final Class<?> nested : family.getDeclaredClasses()) {
                if (dev.turboism.sdk.event.EventBus.TurboismEvent.class.isAssignableFrom(nested)) {
                    assertTrue(
                            RuntimeEventContractCatalog.isRuntimeOwned(nested),
                            "Nested runtime-owned event type is not guarded by RuntimeEventContractCatalog: "
                                    + nested.getName());
                }
            }
        }
    }

    @Test
    void everyRuntimeOwnedFamilyAndNestedEventHasExplicitRequiredPermissions() {
        final List<Class<? extends dev.turboism.sdk.event.EventBus.TurboismEvent>> families =
                RuntimeEventContractCatalog.runtimeOwnedFamilies();
        assertFalse(families.isEmpty());
        for (final Class<? extends dev.turboism.sdk.event.EventBus.TurboismEvent> family : families) {
            assertFalse(
                    EventSubscriptionPermissionCatalog.requiredPermissions(family)
                            .isEmpty(),
                    "Runtime-owned event family has no required permission binding: " + family.getName());
            for (final Class<?> nested : family.getDeclaredClasses()) {
                if (dev.turboism.sdk.event.EventBus.TurboismEvent.class.isAssignableFrom(nested)) {
                    @SuppressWarnings("unchecked")
                    final Class<? extends dev.turboism.sdk.event.EventBus.TurboismEvent> nestedEvent =
                            (Class<? extends dev.turboism.sdk.event.EventBus.TurboismEvent>) nested;
                    assertFalse(
                            EventSubscriptionPermissionCatalog.requiredPermissions(nestedEvent)
                                    .isEmpty(),
                            "Nested runtime-owned event subtype has no required permission binding: "
                                    + nested.getName());
                }
            }
        }
    }

    @Test
    void externalAppLinkEventsRequireNetworkOrInterceptPermissionsAndBlockUnauthorizedSubscribersAndForgery()
            throws Exception {
        assertEquals(Set.of(PermissionIds.NETWORK), requiredPermissions(ExternalAppLinkStateChangedEvent.class));
        assertEquals(Set.of(PermissionIds.NETWORK), requiredPermissions(ExternalAppLinkLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.NETWORK), requiredPermissions(ExternalAppLinkLifecycleEvent.Before.class));
        assertEquals(Set.of(PermissionIds.NETWORK), requiredPermissions(ExternalAppLinkLifecycleEvent.On.class));
        assertEquals(Set.of(PermissionIds.NETWORK), requiredPermissions(ExternalAppLinkLifecycleEvent.After.class));
        assertEquals(
                Set.of(PermissionIds.EXTERNAL_APP_LINK_INTERCEPT),
                requiredPermissions(ExternalAppLinkLifecycleEvent.BeforeVeto.class));

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);

            final RuntimeEventBroker.Owner noNetworkOwner = broker.admit("dev.example.no-network");
            noNetworkOwner.activate();
            final PluginEventBus noNetworkBus = new PluginEventBus(broker, noNetworkOwner.key(), (permissionId, op) -> {
                if (dev.turboism.sdk.permission.PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId)) {
                    return;
                }
                throw new CubismPermissionException("missing " + permissionId);
            });
            assertThrows(
                    CubismPermissionException.class,
                    () -> noNetworkBus.subscribe(ExternalAppLinkStateChangedEvent.class, ignored -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> noNetworkBus.subscribe(ExternalAppLinkLifecycleEvent.Before.class, ignored -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> noNetworkBus.subscribe(ExternalAppLinkLifecycleEvent.BeforeVeto.class, ignored -> {}));

            final List<TurboismEvent> noNetworkRootReceived = new java.util.concurrent.CopyOnWriteArrayList<>();
            noNetworkBus.subscribe(TurboismEvent.class, noNetworkRootReceived::add);

            final RuntimeEventBroker.Owner networkOnlyOwner = broker.admit("dev.example.network-only");
            networkOnlyOwner.activate();
            final PluginEventBus networkOnlyBus =
                    new PluginEventBus(broker, networkOnlyOwner.key(), (permissionId, op) -> {
                        if (dev.turboism.sdk.permission.PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permissionId)
                                || PermissionIds.NETWORK.equals(permissionId)) {
                            return;
                        }
                        throw new CubismPermissionException("missing " + permissionId);
                    });
            final List<TurboismEvent> networkOnlyReceived = new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.CountDownLatch receivedLatch = new java.util.concurrent.CountDownLatch(4);
            final java.util.function.Consumer<TurboismEvent> recordReceived = event -> {
                networkOnlyReceived.add(event);
                receivedLatch.countDown();
            };
            networkOnlyBus.subscribe(ExternalAppLinkStateChangedEvent.class, recordReceived::accept);
            networkOnlyBus.subscribe(ExternalAppLinkLifecycleEvent.Before.class, recordReceived::accept);
            networkOnlyBus.subscribe(ExternalAppLinkLifecycleEvent.On.class, recordReceived::accept);
            networkOnlyBus.subscribe(ExternalAppLinkLifecycleEvent.After.class, recordReceived::accept);
            assertThrows(
                    CubismPermissionException.class,
                    () -> networkOnlyBus.subscribe(ExternalAppLinkLifecycleEvent.BeforeVeto.class, ignored -> {}));

            final ExternalAppLinkStatus snapshot = ExternalAppLinkStatus.unavailable();
            final ExternalAppLinkStateChangedEvent stateChanged =
                    new ExternalAppLinkStateChangedEvent(snapshot, List.of(), Instant.EPOCH);
            final ExternalAppLinkLifecycleEvent.Descriptor descriptor =
                    ExternalAppLinkLifecycleEvent.Descriptor.simple(ExternalAppLinkLifecycleEvent.Operation.SAVE_AUTH);
            final ExternalAppLinkLifecycleEvent.Before before =
                    new ExternalAppLinkLifecycleEvent.Before(descriptor, snapshot);
            final ExternalAppLinkLifecycleEvent.On on = new ExternalAppLinkLifecycleEvent.On(descriptor, snapshot);
            final ExternalAppLinkLifecycleEvent.After after = new ExternalAppLinkLifecycleEvent.After(
                    descriptor,
                    snapshot,
                    new ExternalAppOperationResult(ExternalAppOperationResult.Status.OK, "saved", snapshot));

            broker.publishRuntime(stateChanged);
            broker.publishRuntimeSync(before);
            broker.publishRuntime(on);
            broker.publishRuntime(after);

            assertTrue(
                    receivedLatch.await(5, java.util.concurrent.TimeUnit.SECONDS),
                    "Timed out waiting for authorized TURBOISM_NETWORK subscriber to receive all 4 events");
            assertTrue(
                    noNetworkRootReceived.isEmpty(),
                    "Root TurboismEvent subscriber without TURBOISM_NETWORK must not receive external-app events");
            assertEquals(4, networkOnlyReceived.size(), "Authorized TURBOISM_NETWORK subscriber should receive events");

            // Plugins cannot forge any ExternalAppLink event or lifecycle phase.
            try (ExternalAppLinkLifecycleEvent.BeforeVeto.Callback cb =
                    ExternalAppLinkLifecycleEvent.BeforeVeto.openCallback(descriptor, snapshot)) {
                for (final TurboismEvent forged : List.of(stateChanged, cb.event(), before, on, after)) {
                    assertFalse(
                            RuntimeEventContractCatalogAllows.publish(networkOnlyOwner, forged),
                            "Expected RuntimeEventContractCatalog to block plugin forgery of "
                                    + forged.getClass().getName());
                }
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void workspaceLifecyclePhasesEnforceObserveAndInterceptPermissionsAndBlockPluginForgery() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64);
            final RuntimeEventBroker.Owner noPermOwner = broker.admit("test.workspace.none");
            noPermOwner.activate();
            final PluginEventBus noPermBus = new PluginEventBus(broker, noPermOwner.key(), (permission, operation) -> {
                throw new CubismPermissionException("denied: " + permission);
            });
            assertThrows(
                    CubismPermissionException.class,
                    () -> noPermBus.subscribe(WorkspaceLifecycleEvent.Before.class, ignored -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> noPermBus.subscribe(WorkspaceLifecycleEvent.BeforeVeto.class, ignored -> {}));

            final RuntimeEventBroker.Owner observeOnlyOwner = broker.admit("test.workspace.observe");
            observeOnlyOwner.activate();
            final PluginEventBus observeOnlyBus =
                    new PluginEventBus(broker, observeOnlyOwner.key(), (permission, operation) -> {
                        if (!dev.turboism.sdk.permission.PermissionIds.TURBOISM_EVENT_SUBSCRIBE.equals(permission)
                                && !PermissionIds.WORKSPACE_OBSERVE.equals(permission)) {
                            throw new CubismPermissionException("denied: " + permission);
                        }
                    });
            observeOnlyBus.subscribe(WorkspaceLifecycleEvent.Before.class, ignored -> {});
            observeOnlyBus.subscribe(WorkspaceLifecycleEvent.On.class, ignored -> {});
            observeOnlyBus.subscribe(WorkspaceLifecycleEvent.After.class, ignored -> {});
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeOnlyBus.subscribe(WorkspaceLifecycleEvent.BeforeVeto.class, ignored -> {}));

            final WorkspaceStatus status = new WorkspaceStatus(
                    WorkspaceStatus.Availability.UNAVAILABLE, Optional.empty(), List.of(), Optional.empty());
            final WorkspaceLifecycleEvent transition = new WorkspaceLifecycleEvent(
                    WorkspaceLifecycleEvent.Operation.UPDATE_DEFAULT, Optional.empty(), status);
            final WorkspaceLifecycleEvent.Before before = new WorkspaceLifecycleEvent.Before(transition);
            final WorkspaceLifecycleEvent.On on = new WorkspaceLifecycleEvent.On(transition);
            final WorkspaceLifecycleEvent.After after = new WorkspaceLifecycleEvent.After(
                    transition,
                    new WorkspaceOperationResult(WorkspaceOperationResult.Outcome.CHANGED, status, Optional.empty()),
                    1L);
            try (WorkspaceLifecycleEvent.BeforeVeto.Callback cb =
                    WorkspaceLifecycleEvent.BeforeVeto.openCallback(transition)) {
                for (final TurboismEvent forged : List.of(transition, cb.event(), before, on, after)) {
                    assertFalse(
                            RuntimeEventContractCatalogAllows.publish(observeOnlyOwner, forged),
                            "Expected RuntimeEventContractCatalog to block plugin forgery of "
                                    + forged.getClass().getName());
                }
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void backupLifecycleAfterCarriesTheSettledCompletion() {
        final BackupCompletedEvent completion = new BackupCompletedEvent(1L, List.of(), List.of());
        final BackupLifecycleEvent.After after = new BackupLifecycleEvent.After(completion);
        assertEquals(completion, after.completion());
        assertTrue(new BackupLifecycleEvent.On(List.of()).discoveredArtifacts().isEmpty());
    }

    private static CubismOperationEvent cubismOperation() {
        return new CubismOperationEvent(
                1L, CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
    }

    private static Set<String> requiredPermissions(final Class<? extends dev.turboism.sdk.event.TurboismEvent> type) {
        return EventSubscriptionPermissionCatalog.requiredPermissions(type);
    }

    /** Permission ids this test names, mapped from the SDK vocabulary. */
    private static final class PermissionIds {
        private static final String APPEARANCE =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_UI_APPEARANCE_OBSERVE;
        private static final String ACTION_INVOCATION =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_ACTION_INVOCATION_OBSERVE;
        private static final String PLUGIN_LIFECYCLE =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE;
        private static final String BACKUP = dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE;
        private static final String CONFIG_READ = dev.turboism.sdk.permission.PermissionIds.TURBOISM_CONFIG_PLUGIN_READ;
        private static final String CONFIG_WRITE =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE;
        private static final String MODEL_OBSERVE =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE;
        private static final String VIEWPORT_READ = dev.turboism.sdk.permission.PermissionIds.TURBOISM_UI_VIEWPORT_READ;
        private static final String PROJECT_READ =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_PROJECT_READ;
        private static final String PROJECT_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_PROJECT_INTERCEPT;
        private static final String EDITOR_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_EDITOR_INTERCEPT;
        private static final String HISTORY_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_HISTORY_INTERCEPT;
        private static final String CLIPBOARD_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_CLIPBOARD_INTERCEPT;
        private static final String TEXTURE_ATLAS_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_TEXTURE_ATLAS_INTERCEPT;
        private static final String EDIT_SESSION_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_EDIT_SESSION_INTERCEPT;
        private static final String TEMPORARY_DEFORM_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_TEMPORARY_DEFORM_INTERCEPT;
        private static final String MODEL_OBJECT_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MODEL_OBJECT_INTERCEPT;
        private static final String ART_PATH_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_ART_PATH_INTERCEPT;
        private static final String ALIAS_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_ALIAS_INTERCEPT;
        private static final String GLUE_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_GLUE_INTERCEPT;
        private static final String AUTHORING_TRANSACTION_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_AUTHORING_TRANSACTION_INTERCEPT;
        private static final String PHYSICS_SETTINGS_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_PHYSICS_SETTINGS_INTERCEPT;
        private static final String PHYSICS_SIMULATOR_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_PHYSICS_SIMULATOR_INTERCEPT;
        private static final String PHYSICS_BAKE_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_PHYSICS_BAKE_INTERCEPT;
        private static final String MODEL_TEMPLATE_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MODEL_TEMPLATE_INTERCEPT;
        private static final String MESH_EDIT_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MESH_EDIT_INTERCEPT;
        private static final String PSD_REPLACE_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_PSD_REPLACE_INTERCEPT;
        private static final String MODEL_IMAGE_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MODEL_IMAGE_INTERCEPT;
        private static final String ANIMATION_RESOURCE_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_ANIMATION_RESOURCE_INTERCEPT;
        private static final String PARAMETER_CONTROLLER_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_PARAMETER_CONTROLLER_INTERCEPT;
        private static final String PARAMETER_STRUCTURE_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_PARAMETER_STRUCTURE_INTERCEPT;
        private static final String OW_VIEWER_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_OW_VIEWER_INTERCEPT;
        private static final String DEFORM_BRUSH_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_DEFORM_BRUSH_INTERCEPT;
        private static final String MODELING_GUIDE_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MODELING_GUIDE_INTERCEPT;
        private static final String ART_MESH_MIRROR_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_ART_MESH_MIRROR_INTERCEPT;
        private static final String TEMP_SNAPSHOT_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_TEMP_SNAPSHOT_INTERCEPT;
        private static final String MODELING_SOLO_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MODELING_SOLO_INTERCEPT;
        private static final String MODELING_COMMAND_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MODELING_COMMAND_INTERCEPT;
        private static final String BACKUP_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_BACKUP_INTERCEPT;
        private static final String ACTION_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_ACTION_INVOCATION_INTERCEPT;
        private static final String EXPORT_OBSERVE =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_EXPORT_OBSERVE;
        private static final String EXPORT_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_EXPORT_INTERCEPT;
        private static final String IMPORT_OBSERVE =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_IMPORT_OBSERVE;
        private static final String IMPORT_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_IMPORT_INTERCEPT;
        private static final String ARCHIVE_READ =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_ARCHIVE_READ;
        private static final String ARCHIVE_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_ARCHIVE_INTERCEPT;
        private static final String NETWORK = dev.turboism.sdk.permission.PermissionIds.TURBOISM_NETWORK;
        private static final String EXTERNAL_APP_LINK_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_EXTERNAL_APP_LINK_INTERCEPT;
        private static final String WORKSPACE_OBSERVE =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_UI_WORKSPACE_OBSERVE;
        private static final String WORKSPACE_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_UI_WORKSPACE_INTERCEPT;
    }

    /** Probes the runtime contract catalog without an escaping exception. */
    private static final class RuntimeEventContractCatalogAllows {
        private static boolean publish(
                final RuntimeEventBroker.Owner owner, final dev.turboism.sdk.event.TurboismEvent event) {
            try {
                new RuntimeEventContractCatalog().requirePluginPublicationAllowed(owner.key(), event);
                return true;
            } catch (IllegalArgumentException refused) {
                return false;
            }
        }
    }
}
