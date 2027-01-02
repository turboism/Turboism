package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.action.ActionInvocationEvent;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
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
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerBaseAngleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerFormEvent;
import dev.turboism.sdk.cubism.event.TemporaryDeformLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.event.WarpDeformerGridEvent;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.PartLockEvent;
import dev.turboism.sdk.cubism.modeling.PartVisibilityEvent;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.table.HostTableEvent;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link RuntimeEventContractCatalog} classifies synchronous vs asynchronous
 * {@code Before} events in exact agreement with {@code sdk/event-coverage.md}.
 */
final class SynchronousEventContractConsistencyTest {

    private static final Set<Class<? extends EventBus.TurboismEvent>> EXPECTED_TRANSFORM_BEFORE_TYPES = Set.of(
            ParameterValueEvent.Before.class,
            PartOpacityEvent.Before.class,
            PartNameEvent.Before.class,
            PartVisibilityEvent.Before.class,
            PartLockEvent.Before.class,
            DrawableOpacityEvent.Before.class,
            DrawableVisibilityEvent.Before.class,
            DrawableLockEvent.Before.class,
            DrawableGeometryEvent.Before.class,
            DeformerOpacityEvent.Before.class,
            DeformerVisibilityEvent.Before.class,
            DeformerLockEvent.Before.class,
            WarpDeformerGridEvent.Before.class,
            RotationDeformerBaseAngleEvent.Before.class,
            RotationDeformerFormEvent.Before.class);

    @Test
    void synchronousContractMatchesRuntimeEventCatalogAndEventCoverageSpec() throws Exception {
        assertEquals(EXPECTED_TRANSFORM_BEFORE_TYPES, RuntimeEventContractCatalog.synchronousTransformBeforeTypes());
        assertEquals(
                15,
                RuntimeEventContractCatalog.synchronousTransformBeforeTypes().size());

        final Set<Class<?>> discoveredSyncEvents = new LinkedHashSet<>();
        final Set<Class<?>> discoveredPythonSyncEvents = new LinkedHashSet<>();
        final Set<Class<?>> discoveredSyncObservationEvents = new LinkedHashSet<>();
        final Set<Class<?>> discoveredLifecycleBarrierEvents = new LinkedHashSet<>();

        for (final Class<? extends EventBus.TurboismEvent> family :
                RuntimeEventContractCatalog.runtimeOwnedFamilies()) {
            assertFalse(
                    RuntimeEventContractCatalog.isSynchronousEventType(family),
                    () -> "Event family root must not be classified as synchronous: " + family.getName());
            for (final Class<?> candidate : collectConcreteEventTypes(family)) {
                final var mode = dev.turboism.sdk.event.TurboismEvent.declaredDeliveryMode(candidate);
                assertTrue(
                        mode.isPresent(),
                        () -> "Concrete runtime-owned event must declare @TurboismEvent.Delivery: "
                                + candidate.getName());
                if (RuntimeEventContractCatalog.isSynchronousEventType(candidate)) {
                    discoveredSyncEvents.add(candidate);
                }
                if (RuntimeEventContractCatalog.isPythonSynchronousEventType(candidate)) {
                    discoveredPythonSyncEvents.add(candidate);
                }
                if (mode.get() == dev.turboism.sdk.event.TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION) {
                    discoveredSyncObservationEvents.add(candidate);
                } else if (mode.get()
                        == dev.turboism.sdk.event.TurboismEvent.DeliveryMode.SYNCHRONOUS_LIFECYCLE_BARRIER) {
                    discoveredLifecycleBarrierEvents.add(candidate);
                }
            }
        }

        final Set<Class<?>> expectedInterceptEvents = new LinkedHashSet<>(EXPECTED_TRANSFORM_BEFORE_TYPES);
        expectedInterceptEvents.add(PluginConfigChangedEvent.Before.class);
        expectedInterceptEvents.add(ProjectFileLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(EditorExitEvent.BeforeVeto.class);
        expectedInterceptEvents.add(ActionInvocationEvent.BeforeVeto.class);
        expectedInterceptEvents.add(BackupLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(ExportLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(ImportLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(HistoryLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(EditorClipboardLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(TextureAtlasLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(ModelImageLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(ExternalAppLinkLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(EditSessionLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(TemporaryDeformLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(
                dev.turboism.sdk.cubism.modeling.EntityRenderingPropertyLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.modeling.ModelSettingsLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(
                dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(
                dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(
                dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.BeforeVeto.class);

        final Set<Class<?>> expectedLifecycleBarriers = Set.of(
                EditorExitEvent.Before.class,
                EditorExitEvent.On.class,
                EditorExitEvent.After.class,
                ProjectFileLifecycleEvent.Before.class,
                ProjectFileLifecycleEvent.On.class,
                ProjectFileLifecycleEvent.After.class);

        final Set<Class<?>> expectedSyncObservations = Set.of(
                ActionInvocationEvent.Before.class,
                dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent.Before.class,
                dev.turboism.sdk.appearance.AppearanceChangedEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent.Before.class,
                BackupLifecycleEvent.Before.class,
                CubismOperationLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent.Before.class,
                EditSessionLifecycleEvent.Before.class,
                EditorClipboardLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.EditorStartupEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.EntityRenderingPropertyLifecycleEvent.Before.class,
                ExportLifecycleEvent.Before.class,
                ExternalAppLinkLifecycleEvent.Before.class,
                HistoryLifecycleEvent.Before.class,
                ImportLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.ModelSettingsLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent.Before.class,
                ModelUpdateEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent.Before.class,
                PluginLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent.Before.class,
                TemporaryDeformLifecycleEvent.Before.class,
                TextureAtlasLifecycleEvent.Before.class,
                ModelImageLifecycleEvent.Before.class,
                dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.Before.class);

        final Set<Class<?>> expectedAllSyncEvents = new LinkedHashSet<>(expectedInterceptEvents);
        expectedAllSyncEvents.addAll(expectedLifecycleBarriers);
        expectedAllSyncEvents.addAll(expectedSyncObservations);

        final Set<Class<?>> expectedPythonSyncEvents = new LinkedHashSet<>(expectedInterceptEvents);
        expectedPythonSyncEvents.addAll(expectedLifecycleBarriers);

        // Closed lifecycle-barrier contract: only the 6 EditorExit/ProjectFile lifecycle events are barriers.
        assertEquals(expectedLifecycleBarriers, discoveredLifecycleBarrierEvents);
        assertEquals(expectedSyncObservations, discoveredSyncObservationEvents);
        assertEquals(expectedAllSyncEvents, discoveredSyncEvents);
        assertEquals(expectedPythonSyncEvents, discoveredPythonSyncEvents);

        assertTrue(RuntimeEventContractCatalog.isSynchronousEventType(CancellableEvent.class));
        assertTrue(RuntimeEventContractCatalog.includesSynchronousSubtypes(dev.turboism.sdk.event.TurboismEvent.class));
        assertTrue(RuntimeEventContractCatalog.includesSynchronousSubtypes(ParameterValueEvent.class));
        assertTrue(RuntimeEventContractCatalog.includesSynchronousSubtypes(EditorExitEvent.class));
        assertTrue(RuntimeEventContractCatalog.includesSynchronousSubtypes(ProjectFileLifecycleEvent.class));
        assertFalse(RuntimeEventContractCatalog.isSynchronousEventType(null));
        assertFalse(RuntimeEventContractCatalog.isSynchronousEventType(String.class));
        assertFalse(
                RuntimeEventContractCatalog.isPythonSynchronousEventType(CubismOperationLifecycleEvent.Before.class));
        assertFalse(RuntimeEventContractCatalog.isPythonSynchronousEventType(ModelUpdateEvent.Before.class));
        assertFalse(RuntimeEventContractCatalog.isPythonSynchronousEventType(PluginLifecycleEvent.Before.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(ExternalAppLinkLifecycleEvent.On.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(ExternalAppLinkLifecycleEvent.After.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(BackupLifecycleEvent.Failed.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent.On.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent.After.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent.On.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent.After.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent.On.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent.After.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent.On.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent.After.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent.On.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent.After.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent.On.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent.After.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(HistoryLifecycleEvent.On.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(HistoryLifecycleEvent.After.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(EditorClipboardLifecycleEvent.On.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(EditorClipboardLifecycleEvent.After.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(TextureAtlasLifecycleEvent.On.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(TextureAtlasLifecycleEvent.After.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(ModelImageLifecycleEvent.On.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(ModelImageLifecycleEvent.After.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.On.class));
        assertEquals(
                RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                RuntimeEventContractCatalog.deliveryLane(
                        dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.After.class));

        final Path coverageDoc = locateDoc("sdk/event-coverage.md");
        final String coverageText = Files.readString(coverageDoc);
        for (final Class<? extends EventBus.TurboismEvent> transformBefore : EXPECTED_TRANSFORM_BEFORE_TYPES) {
            final String familySimpleName = transformBefore.getEnclosingClass().getSimpleName();
            assertTrue(
                    coverageText.contains("`" + familySimpleName + "`"),
                    () -> "sdk/event-coverage.md must list synchronous transform family " + familySimpleName);
        }
        assertTrue(
                coverageText.contains("`PluginConfigChangedEvent.Before`"),
                "sdk/event-coverage.md must document PluginConfigChangedEvent.Before as cancellable");
        assertTrue(
                coverageText.contains("`ExportLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document ExportLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`EditSessionLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document EditSessionLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`TemporaryDeformLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document TemporaryDeformLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`ModelObjectLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document ModelObjectLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`EntityRenderingPropertyLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document EntityRenderingPropertyLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`ModelSettingsLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document ModelSettingsLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`AuthoringTransactionLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document AuthoringTransactionLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`WorkspaceLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document WorkspaceLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`PhysicsSettingsLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document PhysicsSettingsLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`PhysicsSimulatorLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document PhysicsSimulatorLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`PhysicsBakeLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document PhysicsBakeLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`ModelTemplateLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document ModelTemplateLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`MeshEditLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document MeshEditLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`PsdTextureReplaceLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document PsdTextureReplaceLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`ModelImageLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document ModelImageLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`AnimationResourceLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document AnimationResourceLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`ParameterStructureLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document ParameterStructureLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`ShapeCopyPasteLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document ShapeCopyPasteLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`AnimationParameterBookmarkLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document AnimationParameterBookmarkLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`AnimationParameterGroupLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document AnimationParameterGroupLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`OwViewerLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document OwViewerLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`MirrorRelationLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document MirrorRelationLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`DeformBrushLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document DeformBrushLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`ModelingGuideLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document ModelingGuideLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`ArtMeshMirrorLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document ArtMeshMirrorLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`ModelingTempSnapshotLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document ModelingTempSnapshotLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`ModelingSoloLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document ModelingSoloLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`ModelingCommandLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document ModelingCommandLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("`DocumentArchiveLifecycleEvent.BeforeVeto`"),
                "sdk/event-coverage.md must document DocumentArchiveLifecycleEvent.BeforeVeto as cancellable");
        assertTrue(
                coverageText.contains("SYNCHRONOUS_LIFECYCLE_BARRIER"),
                "sdk/event-coverage.md must document SYNCHRONOUS_LIFECYCLE_BARRIER");
        assertTrue(
                coverageText.contains("SYNCHRONOUS_OBSERVATION"),
                "sdk/event-coverage.md must document SYNCHRONOUS_OBSERVATION");
        assertTrue(
                coverageText.contains("`MANAGE_PARAMETER_CONTROLLERS`"),
                "sdk/event-coverage.md must document MANAGE_PARAMETER_CONTROLLERS wrapper coverage");
        assertTrue(
                coverageText.contains("`BAKE_PARAMETER_CONTROLLERS`"),
                "sdk/event-coverage.md must document BAKE_PARAMETER_CONTROLLERS wrapper coverage");
        final Map<String, String> expectedPackagesBySimpleName = new LinkedHashMap<>();
        for (final Class<? extends EventBus.TurboismEvent> family :
                RuntimeEventContractCatalog.runtimeOwnedFamilies()) {
            if (family.getEnclosingClass() != null) {
                continue;
            }
            final String familySimpleName = family.getSimpleName();
            final String previousPackage =
                    expectedPackagesBySimpleName.putIfAbsent(familySimpleName, family.getPackageName());
            assertTrue(
                    previousPackage == null || previousPackage.equals(family.getPackageName()),
                    () -> "Duplicate runtime-owned event family simple name with conflicting packages: "
                            + familySimpleName);
            assertTrue(
                    coverageText.contains(familySimpleName),
                    () -> "sdk/event-coverage.md must document runtime-owned event family " + familySimpleName);
        }

        final Pattern coveragePackagePattern =
                Pattern.compile("`(sdk(?:\\.[a-z0-9_]+)+)\\.([A-Z][A-Za-z0-9_]*Event)(?:\\.[A-Za-z0-9_]+)?`");
        final Matcher coveragePackageMatcher = coveragePackagePattern.matcher(coverageText);
        int checkedCoveragePackageRefs = 0;
        while (coveragePackageMatcher.find()) {
            final String documentedPackage = "dev.turboism." + coveragePackageMatcher.group(1);
            final String eventSimpleName = coveragePackageMatcher.group(2);
            final String expectedPackage = expectedPackagesBySimpleName.get(eventSimpleName);
            if (expectedPackage != null) {
                checkedCoveragePackageRefs++;
                assertEquals(
                        expectedPackage,
                        documentedPackage,
                        () -> "sdk/event-coverage.md documents wrong package for "
                                + eventSimpleName
                                + ": expected "
                                + expectedPackage
                                + " but found "
                                + documentedPackage);
            }
        }
        assertTrue(
                checkedCoveragePackageRefs > 0,
                "sdk/event-coverage.md package validation must match explicit sdk.<pkg>.<Event> references");

        final Path contractsDoc = locateDoc("docs/architecture/EVENT_CONTRACTS.md");
        final String contractsText = Files.readString(contractsDoc);
        assertTrue(
                contractsText.contains("SYNCHRONOUS_LIFECYCLE_BARRIER"),
                "docs/architecture/EVENT_CONTRACTS.md must document SYNCHRONOUS_LIFECYCLE_BARRIER");
        assertTrue(
                contractsText.contains("SYNCHRONOUS_OBSERVATION"),
                "docs/architecture/EVENT_CONTRACTS.md must document SYNCHRONOUS_OBSERVATION");
        assertTrue(
                contractsText.contains("EventThreadAffinity.UI"),
                "docs/architecture/EVENT_CONTRACTS.md must document EventThreadAffinity.UI rules");

        final int retainedSectionStart = contractsText.indexOf("5. **Retained Late-Subscriber Replay");
        assertTrue(
                retainedSectionStart >= 0,
                "docs/architecture/EVENT_CONTRACTS.md must contain a Retained Late-Subscriber Replay section");
        final int retainedSectionEnd = contractsText.indexOf("\n6. **", retainedSectionStart);
        final String retainedSection = retainedSectionEnd >= 0
                ? contractsText.substring(retainedSectionStart, retainedSectionEnd)
                : contractsText.substring(retainedSectionStart);
        for (final String expectedRetainedEvent : Set.of(
                "EditorStartupEvent.Before",
                "EditorStartupEvent.On",
                "EditorStartupEvent.After",
                "SceneTableSnapshotEvent",
                "PreviewFocusEvent",
                "HostTableEvent",
                "HostPanelSurfaceEvent")) {
            assertTrue(
                    retainedSection.contains("`" + expectedRetainedEvent + "`"),
                    () -> "docs/architecture/EVENT_CONTRACTS.md retained section must list " + expectedRetainedEvent);
        }

        for (final Class<?> interceptEvent : expectedInterceptEvents) {
            if (!"BeforeVeto".equals(interceptEvent.getSimpleName())) {
                continue;
            }
            final String familySimpleName = interceptEvent.getEnclosingClass().getSimpleName();
            final String rowPrefix = "| `" + familySimpleName + "` |";
            final String tableRow = contractsText
                    .lines()
                    .filter(line -> line.startsWith(rowPrefix))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError(
                            "docs/architecture/EVENT_CONTRACTS.md Tier 1 table missing row for " + familySimpleName));
            assertTrue(
                    tableRow.contains("BeforeVeto") && tableRow.contains("SYNCHRONOUS_INTERCEPT"),
                    () -> "docs/architecture/EVENT_CONTRACTS.md Tier 1 table row for "
                            + familySimpleName
                            + " must document BeforeVeto as SYNCHRONOUS_INTERCEPT: "
                            + tableRow);
        }

        final Pattern tier1RowPattern = Pattern.compile(
                "^\\|\\s*`([A-Z][A-Za-z0-9_]*Event)`\\s*\\|\\s*`([a-z0-9_.]+)`\\s*\\|", Pattern.MULTILINE);
        final Matcher tier1RowMatcher = tier1RowPattern.matcher(contractsText);
        int checkedTier1PackageRows = 0;
        while (tier1RowMatcher.find()) {
            final String eventSimpleName = tier1RowMatcher.group(1);
            final String documentedPackage = tier1RowMatcher.group(2);
            final String expectedPackage = expectedPackagesBySimpleName.get(eventSimpleName);
            if (expectedPackage != null) {
                checkedTier1PackageRows++;
                assertEquals(
                        expectedPackage,
                        documentedPackage,
                        () -> "docs/architecture/EVENT_CONTRACTS.md Tier 1 table documents wrong package for "
                                + eventSimpleName
                                + ": expected "
                                + expectedPackage
                                + " but found "
                                + documentedPackage);
            }
        }
        assertTrue(
                checkedTier1PackageRows > 0,
                "docs/architecture/EVENT_CONTRACTS.md Tier 1 package validation must match table rows");

        final Pattern tier2EntryPattern =
                Pattern.compile("^[ ]*-\\s*`([A-Z][A-Za-z0-9_]*Event)`\\s*\\(`([a-z0-9_.]+)`\\)", Pattern.MULTILINE);
        final Matcher tier2EntryMatcher = tier2EntryPattern.matcher(contractsText);
        int checkedTier2PackageEntries = 0;
        while (tier2EntryMatcher.find()) {
            final String eventSimpleName = tier2EntryMatcher.group(1);
            final String documentedPackage = tier2EntryMatcher.group(2);
            final String expectedPackage = expectedPackagesBySimpleName.get(eventSimpleName);
            if (expectedPackage != null) {
                checkedTier2PackageEntries++;
                assertEquals(
                        expectedPackage,
                        documentedPackage,
                        () -> "docs/architecture/EVENT_CONTRACTS.md Tier 2 list documents wrong package for "
                                + eventSimpleName
                                + ": expected "
                                + expectedPackage
                                + " but found "
                                + documentedPackage);
            } else {
                final String fqcn = documentedPackage + "." + eventSimpleName;
                try {
                    Class.forName(fqcn, false, SynchronousEventContractConsistencyTest.class.getClassLoader());
                } catch (final ClassNotFoundException e) {
                    throw new AssertionError(
                            "docs/architecture/EVENT_CONTRACTS.md Tier 2 list documents unresolvable class " + fqcn, e);
                }
            }
        }
        assertTrue(
                checkedTier2PackageEntries > 0,
                "docs/architecture/EVENT_CONTRACTS.md Tier 2 package validation must match list entries");

        final Pattern tier2HeadingPattern = Pattern.compile(
                "^#### EventBus-Deliverable Single-Point Events \\(`implements TurboismEvent`, (\\d+) types\\)$",
                Pattern.MULTILINE);
        final Matcher tier2Matcher = tier2HeadingPattern.matcher(contractsText);
        assertTrue(
                tier2Matcher.find(),
                "docs/architecture/EVENT_CONTRACTS.md must declare Tier 2 EventBus-deliverable event count");
        final int declaredTier2Count = Integer.parseInt(tier2Matcher.group(1));
        final int sectionStart = tier2Matcher.end();
        final int nextSection = contractsText.indexOf("\n#### ", sectionStart);
        final String tier2Section = nextSection >= 0
                ? contractsText.substring(sectionStart, nextSection)
                : contractsText.substring(sectionStart);
        final long listedTier2Count =
                tier2Section.lines().filter(line -> line.startsWith("  - `")).count();
        assertEquals(
                declaredTier2Count,
                listedTier2Count,
                "docs/architecture/EVENT_CONTRACTS.md Tier 2 heading count must match listed event count");

        final Set<Class<? extends EventBus.TurboismEvent>> bridgedDomainEvents = Set.of(
                MirrorConflictEvent.class,
                MirrorParametersAutoMappedEvent.class,
                MirrorRelationHealthEvent.class,
                PreviewFocusEvent.class,
                HostPanelSurfaceEvent.class,
                HostTableEvent.class);
        for (final Class<? extends EventBus.TurboismEvent> bridgedEvent : bridgedDomainEvents) {
            assertTrue(
                    RuntimeEventContractCatalog.runtimeOwnedFamilies().contains(bridgedEvent),
                    () -> "RuntimeEventContractCatalog must register bridged domain event "
                            + bridgedEvent.getSimpleName());
        }
        final int permissionSectionStart = contractsText.indexOf("6. **Permission Alignment**");
        assertTrue(
                permissionSectionStart >= 0,
                "docs/architecture/EVENT_CONTRACTS.md must contain a Permission Alignment section");
        final int permissionSectionEnd = contractsText.indexOf("\n## ", permissionSectionStart);
        final String permissionSection = permissionSectionEnd >= 0
                ? contractsText.substring(permissionSectionStart, permissionSectionEnd)
                : contractsText.substring(permissionSectionStart);
        final Matcher bridgedCountMatcher =
                Pattern.compile("\\b(\\d+) bridged domain events\\b").matcher(permissionSection);
        assertTrue(
                bridgedCountMatcher.find(),
                "docs/architecture/EVENT_CONTRACTS.md Permission Alignment section must declare bridged domain event count");
        assertEquals(
                bridgedDomainEvents.size(),
                Integer.parseInt(bridgedCountMatcher.group(1)),
                "docs/architecture/EVENT_CONTRACTS.md Permission Alignment bridged domain event count must match catalog");
    }

    @Test
    void allRuntimeOwnedTier1LifecycleFamiliesMapToCriticalLaneOrExplicitNonCriticalExemption() {
        final Set<Class<? extends EventBus.TurboismEvent>> nonCriticalTier1Exemptions = Set.of(
                // High-frequency mutable object-state transform families (NORMAL lane by design)
                ParameterValueEvent.class,
                PartOpacityEvent.class,
                PartNameEvent.class,
                PartVisibilityEvent.class,
                PartLockEvent.class,
                DrawableOpacityEvent.class,
                DrawableVisibilityEvent.class,
                DrawableLockEvent.class,
                DrawableGeometryEvent.class,
                DeformerOpacityEvent.class,
                DeformerVisibilityEvent.class,
                DeformerLockEvent.class,
                WarpDeformerGridEvent.class,
                RotationDeformerBaseAngleEvent.class,
                RotationDeformerFormEvent.class,
                // High-frequency model/operation observation and UI/config families (NORMAL lane by design)
                ModelUpdateEvent.class,
                CubismOperationLifecycleEvent.class,
                ActionInvocationEvent.class,
                ActionInvocationEvent.Family.class,
                dev.turboism.sdk.appearance.AppearanceChangedEvent.class,
                dev.turboism.sdk.appearance.AppearanceChangedEvent.Family.class,
                PluginConfigChangedEvent.class);

        final Set<Class<? extends EventBus.TurboismEvent>> seenExemptions = new LinkedHashSet<>();

        for (final Class<? extends EventBus.TurboismEvent> family :
                RuntimeEventContractCatalog.runtimeOwnedFamilies()) {
            final Set<Class<?>> concreteSubtypes = collectConcreteEventTypes(family);
            final Set<String> simpleNames = new LinkedHashSet<>();
            for (final Class<?> subtype : concreteSubtypes) {
                simpleNames.add(subtype.getSimpleName());
            }
            final boolean isTier1Lifecycle =
                    simpleNames.contains("Before") && simpleNames.contains("On") && simpleNames.contains("After");
            if (!isTier1Lifecycle) {
                continue;
            }
            if (nonCriticalTier1Exemptions.contains(family)) {
                seenExemptions.add(family);
                assertFalse(
                        RuntimeEventContractCatalog.isCritical(family),
                        () -> "Exempt non-critical Tier 1 family must not also be in CRITICAL_LIFECYCLE_FAMILIES: "
                                + family.getName());
                continue;
            }
            assertEquals(
                    RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                    RuntimeEventContractCatalog.deliveryLane(family),
                    () -> "Tier 1 lifecycle family must be registered in CRITICAL_LIFECYCLE_FAMILIES or "
                            + "explicitly exempted: "
                            + family.getName());
            for (final Class<?> subtype : concreteSubtypes) {
                final var mode = dev.turboism.sdk.event.TurboismEvent.declaredDeliveryMode(subtype);
                if (mode.isPresent() && mode.get() == dev.turboism.sdk.event.TurboismEvent.DeliveryMode.ASYNC) {
                    assertEquals(
                            RuntimeEventContractCatalog.DeliveryLane.CRITICAL,
                            RuntimeEventContractCatalog.deliveryLane(subtype),
                            () -> "Async phase of critical Tier 1 family must route to DeliveryLane.CRITICAL: "
                                    + subtype.getName());
                }
            }
        }

        assertEquals(
                nonCriticalTier1Exemptions,
                seenExemptions,
                "Every non-critical Tier 1 exemption must correspond to a Tier 1 family in RUNTIME_OWNED_FAMILIES");
    }

    private static Set<Class<?>> collectConcreteEventTypes(final Class<?> root) {
        final Set<Class<?>> result = new LinkedHashSet<>();
        collectRecursive(root, result);
        return result;
    }

    private static void collectRecursive(final Class<?> type, final Set<Class<?>> out) {
        if (type == null || !EventBus.TurboismEvent.class.isAssignableFrom(type)) {
            return;
        }
        if (!type.isInterface() && !Modifier.isAbstract(type.getModifiers())) {
            out.add(type);
        }
        final Class<?>[] permitted = type.getPermittedSubclasses();
        if (permitted != null) {
            for (final Class<?> sub : permitted) {
                collectRecursive(sub, out);
            }
        }
        for (final Class<?> nested : type.getDeclaredClasses()) {
            if (EventBus.TurboismEvent.class.isAssignableFrom(nested)) {
                collectRecursive(nested, out);
            }
        }
    }

    private static Path locateDoc(final String relativePath) {
        final Path cwd = Path.of("").toAbsolutePath().normalize();
        for (Path dir = cwd; dir != null; dir = dir.getParent()) {
            final Path candidate = dir.resolve(relativePath);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to locate " + relativePath + " from " + cwd);
    }
}
