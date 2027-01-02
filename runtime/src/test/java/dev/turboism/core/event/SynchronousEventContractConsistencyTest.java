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
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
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
                13,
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
        expectedInterceptEvents.add(ExternalAppLinkLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(EditSessionLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(TemporaryDeformLifecycleEvent.BeforeVeto.class);
        expectedInterceptEvents.add(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.BeforeVeto.class);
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
                ExportLifecycleEvent.Before.class,
                ExternalAppLinkLifecycleEvent.Before.class,
                HistoryLifecycleEvent.Before.class,
                ImportLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent.Before.class,
                dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.Before.class,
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

        verifyEventCoverageDeliverySections(
                coverageText, expectedInterceptEvents, expectedLifecycleBarriers, expectedSyncObservations);
        verifyEventContractsDeliveryAndInventorySections(
                contractsText, expectedInterceptEvents, expectedLifecycleBarriers, expectedSyncObservations);
    }

    private static void verifyEventCoverageDeliverySections(
            final String coverageText,
            final Set<Class<?>> expectedInterceptEvents,
            final Set<Class<?>> expectedLifecycleBarriers,
            final Set<Class<?>> expectedSyncObservations)
            throws Exception {
        final String docPath = "sdk/event-coverage.md";
        final SdkConcreteEventCounts sdkCounts = discoverAllSdkConcreteEvents();
        assertEquals(
                expectedInterceptEvents,
                sdkCounts.interceptEvents(),
                "SDK reflection scan for SYNCHRONOUS_INTERCEPT must match runtime catalog");
        assertEquals(
                expectedLifecycleBarriers,
                sdkCounts.lifecycleBarrierEvents(),
                "SDK reflection scan for SYNCHRONOUS_LIFECYCLE_BARRIER must match runtime catalog");
        assertEquals(
                expectedSyncObservations,
                sdkCounts.observationEvents(),
                "SDK reflection scan for SYNCHRONOUS_OBSERVATION must match runtime catalog");

        final String deliverySectionHeading = "## Synchronous delivery contracts vs asynchronous observations";
        final int deliveryStart = coverageText.indexOf(deliverySectionHeading);
        assertTrue(deliveryStart >= 0, docPath + " must contain section '" + deliverySectionHeading + "'");
        final String deliverySection = sliceUntil(coverageText, deliveryStart, "\n## ");

        final Matcher summaryMatcher = Pattern.compile(
                        "(\\d+)\\s+synchronous types and\\s+(\\d+)\\s+asynchronous types")
                .matcher(deliverySection);
        assertTrue(
                summaryMatcher.find(),
                docPath
                        + " section '"
                        + deliverySectionHeading
                        + "' must declare '<N> synchronous types and <M> asynchronous types'");
        final int declaredSyncTotal = Integer.parseInt(summaryMatcher.group(1));
        final int declaredAsyncTotal = Integer.parseInt(summaryMatcher.group(2));
        assertEquals(
                sdkCounts.syncEvents().size(),
                declaredSyncTotal,
                () -> docPath
                        + " section '"
                        + deliverySectionHeading
                        + "' synchronous summary count mismatch: expected "
                        + sdkCounts.syncEvents().size()
                        + " but found "
                        + declaredSyncTotal);
        assertEquals(
                sdkCounts.asyncEvents().size(),
                declaredAsyncTotal,
                () -> docPath
                        + " section '"
                        + deliverySectionHeading
                        + "' asynchronous summary count mismatch: expected "
                        + sdkCounts.asyncEvents().size()
                        + " but found "
                        + declaredAsyncTotal);

        final Set<String> expectedTransformFamilyNames = new TreeSet<>();
        for (final Class<? extends EventBus.TurboismEvent> transformBefore : EXPECTED_TRANSFORM_BEFORE_TYPES) {
            expectedTransformFamilyNames.add(transformBefore.getEnclosingClass().getSimpleName());
        }
        final Set<String> expectedBeforeVetoNames = toEventDisplayNames(sdkCounts.beforeVetoEvents());
        final Set<String> expectedObservationNames = toEventDisplayNames(sdkCounts.observationEvents());

        // SYNCHRONOUS_INTERCEPT bullet
        final String interceptBullet = extractSectionBetween(
                docPath,
                deliverySection,
                "- **Synchronous intercept (`SYNCHRONOUS_INTERCEPT`,",
                "\n- **Synchronous lifecycle barriers");
        final int declaredInterceptCount = requireSingleInt(
                docPath,
                "SYNCHRONOUS_INTERCEPT",
                interceptBullet,
                Pattern.compile("\\(`SYNCHRONOUS_INTERCEPT`,\\s*(\\d+)\\s+types\\)"));
        assertEquals(
                sdkCounts.interceptEvents().size(),
                declaredInterceptCount,
                () -> docPath
                        + " section 'SYNCHRONOUS_INTERCEPT' count mismatch: expected "
                        + sdkCounts.interceptEvents().size()
                        + " but found "
                        + declaredInterceptCount);
        final int declaredPreVetoCount = requireSingleInt(
                docPath, "SYNCHRONOUS_INTERCEPT", interceptBullet, Pattern.compile("\\b(\\d+)\\s+pre-veto states\\b"));
        assertEquals(
                expectedBeforeVetoNames.size(),
                declaredPreVetoCount,
                () -> docPath
                        + " section 'SYNCHRONOUS_INTERCEPT' pre-veto count mismatch: expected "
                        + expectedBeforeVetoNames.size()
                        + " but found "
                        + declaredPreVetoCount);
        final Set<String> listedInterceptBeforeVeto =
                extractMatches(interceptBullet, Pattern.compile("`([A-Z][A-Za-z0-9_]*Event\\.BeforeVeto)`"));
        assertExactEventSet(
                docPath, "SYNCHRONOUS_INTERCEPT (BeforeVeto list)", expectedBeforeVetoNames, listedInterceptBeforeVeto);
        final Set<String> listedTransformFamilies =
                extractMatches(interceptBullet, Pattern.compile("`([A-Z][A-Za-z0-9_]*Event)`"));
        listedTransformFamilies.remove("CancellableEvent");
        assertExactEventSet(
                docPath,
                "SYNCHRONOUS_INTERCEPT (transform families)",
                expectedTransformFamilyNames,
                listedTransformFamilies);
        final Set<String> listedInterceptBefore =
                extractMatches(interceptBullet, Pattern.compile("`([A-Z][A-Za-z0-9_]*Event\\.Before)`"));
        assertExactEventSet(
                docPath,
                "SYNCHRONOUS_INTERCEPT (direct Before states)",
                Set.of("PluginConfigChangedEvent.Before"),
                listedInterceptBefore);

        // SYNCHRONOUS_LIFECYCLE_BARRIER bullet
        final String barrierBullet = extractSectionBetween(
                docPath,
                deliverySection,
                "- **Synchronous lifecycle barriers (`SYNCHRONOUS_LIFECYCLE_BARRIER`,",
                "\n- **Synchronous read-only observations");
        final int declaredBarrierCount = requireSingleInt(
                docPath,
                "SYNCHRONOUS_LIFECYCLE_BARRIER",
                barrierBullet,
                Pattern.compile("\\(`SYNCHRONOUS_LIFECYCLE_BARRIER`,\\s*(\\d+)\\s+types\\)"));
        assertEquals(
                sdkCounts.lifecycleBarrierEvents().size(),
                declaredBarrierCount,
                () -> docPath
                        + " section 'SYNCHRONOUS_LIFECYCLE_BARRIER' count mismatch: expected "
                        + sdkCounts.lifecycleBarrierEvents().size()
                        + " but found "
                        + declaredBarrierCount);

        // SYNCHRONOUS_OBSERVATION bullet
        final String observationBullet = extractSectionBetween(
                docPath,
                deliverySection,
                "- **Synchronous read-only observations (`SYNCHRONOUS_OBSERVATION`,",
                "\n- **Asynchronous observations");
        final int declaredObservationCount = requireSingleInt(
                docPath,
                "SYNCHRONOUS_OBSERVATION",
                observationBullet,
                Pattern.compile("\\(`SYNCHRONOUS_OBSERVATION`,\\s*(\\d+)\\s+types\\)"));
        assertEquals(
                expectedObservationNames.size(),
                declaredObservationCount,
                () -> docPath
                        + " section 'SYNCHRONOUS_OBSERVATION' count mismatch: expected "
                        + expectedObservationNames.size()
                        + " but found "
                        + declaredObservationCount);
        final Set<String> listedObservationEvents =
                extractMatches(observationBullet, Pattern.compile("`([A-Z][A-Za-z0-9_]*Event\\.Before)`"));
        assertExactEventSet(docPath, "SYNCHRONOUS_OBSERVATION", expectedObservationNames, listedObservationEvents);

        // ASYNC bullet
        final String asyncBullet = extractSectionBetween(
                docPath, deliverySection, "- **Asynchronous observations (`ASYNC`,", "\n- For the ");
        final int declaredAsyncBulletCount =
                requireSingleInt(docPath, "ASYNC", asyncBullet, Pattern.compile("\\(`ASYNC`,\\s*(\\d+)\\s+types\\)"));
        assertEquals(
                sdkCounts.asyncEvents().size(),
                declaredAsyncBulletCount,
                () -> docPath
                        + " section 'ASYNC' count mismatch: expected "
                        + sdkCounts.asyncEvents().size()
                        + " but found "
                        + declaredAsyncBulletCount);

        // BeforeVeto detail bullet
        final String beforeVetoDetail = extractSectionBetween(docPath, deliverySection, "\n- For the ", null);
        final int declaredBeforeVetoDetailCount = requireSingleInt(
                docPath,
                "BeforeVeto details",
                beforeVetoDetail,
                Pattern.compile("For the (\\d+) `BeforeVeto` states:"));
        assertEquals(
                expectedBeforeVetoNames.size(),
                declaredBeforeVetoDetailCount,
                () -> docPath
                        + " section 'BeforeVeto details' count mismatch: expected "
                        + expectedBeforeVetoNames.size()
                        + " but found "
                        + declaredBeforeVetoDetailCount);
        final Set<String> listedBeforeVetoDetails =
                extractMatches(beforeVetoDetail, Pattern.compile("`([A-Z][A-Za-z0-9_]*Event\\.BeforeVeto)`"));
        assertExactEventSet(docPath, "BeforeVeto details", expectedBeforeVetoNames, listedBeforeVetoDetails);
    }

    private static void verifyEventContractsDeliveryAndInventorySections(
            final String contractsText,
            final Set<Class<?>> expectedInterceptEvents,
            final Set<Class<?>> expectedLifecycleBarriers,
            final Set<Class<?>> expectedSyncObservations) {
        final String docPath = "docs/architecture/EVENT_CONTRACTS.md";
        final Set<String> expectedInterceptNames = toEventDisplayNames(expectedInterceptEvents);
        final Set<String> expectedBeforeVetoNames = new TreeSet<>();
        for (final Class<?> eventType : expectedInterceptEvents) {
            if ("BeforeVeto".equals(eventType.getSimpleName())) {
                expectedBeforeVetoNames.add(eventDisplayName(eventType));
            }
        }
        final Set<String> expectedObservationNames = toEventDisplayNames(expectedSyncObservations);

        // Line 14: SYNCHRONOUS_INTERCEPT bullet
        final String interceptBullet = extractSectionBetween(
                docPath,
                contractsText,
                "- **Cancellable / transformable `Before` (`DeliveryMode.SYNCHRONOUS_INTERCEPT`,",
                "\n  - **Synchronous lifecycle barrier");
        final int declaredInterceptCount = requireSingleInt(
                docPath,
                "Tier 1 Before (SYNCHRONOUS_INTERCEPT)",
                interceptBullet,
                Pattern.compile("\\(`DeliveryMode\\.SYNCHRONOUS_INTERCEPT`,\\s*(\\d+)\\s+types\\)"));
        assertEquals(
                expectedInterceptNames.size(),
                declaredInterceptCount,
                () -> docPath
                        + " section 'Tier 1 Before (SYNCHRONOUS_INTERCEPT)' count mismatch: expected "
                        + expectedInterceptNames.size()
                        + " but found "
                        + declaredInterceptCount);
        final int declaredPreVetoCount = requireSingleInt(
                docPath,
                "Tier 1 Before (SYNCHRONOUS_INTERCEPT)",
                interceptBullet,
                Pattern.compile("\\b(\\d+)\\s+pre-veto states\\b"));
        assertEquals(
                expectedBeforeVetoNames.size(),
                declaredPreVetoCount,
                () -> docPath
                        + " section 'Tier 1 Before (SYNCHRONOUS_INTERCEPT)' pre-veto count mismatch: expected "
                        + expectedBeforeVetoNames.size()
                        + " but found "
                        + declaredPreVetoCount);
        final Set<String> listedInterceptEvents =
                extractMatches(interceptBullet, Pattern.compile("`([A-Z][A-Za-z0-9_]*Event\\.(?:Before|BeforeVeto))`"));
        assertExactEventSet(
                docPath, "Tier 1 Before (SYNCHRONOUS_INTERCEPT)", expectedInterceptNames, listedInterceptEvents);

        // Line 15: SYNCHRONOUS_LIFECYCLE_BARRIER bullet
        final String barrierBullet = extractSectionBetween(
                docPath,
                contractsText,
                "- **Synchronous lifecycle barrier phases (`DeliveryMode.SYNCHRONOUS_LIFECYCLE_BARRIER`,",
                "\n  - **Observational `Before`");
        final int declaredBarrierCount = requireSingleInt(
                docPath,
                "Tier 1 Before (SYNCHRONOUS_LIFECYCLE_BARRIER)",
                barrierBullet,
                Pattern.compile("\\(`DeliveryMode\\.SYNCHRONOUS_LIFECYCLE_BARRIER`,\\s*(\\d+)\\s+types\\)"));
        assertEquals(
                expectedLifecycleBarriers.size(),
                declaredBarrierCount,
                () -> docPath
                        + " section 'Tier 1 Before (SYNCHRONOUS_LIFECYCLE_BARRIER)' count mismatch: expected "
                        + expectedLifecycleBarriers.size()
                        + " but found "
                        + declaredBarrierCount);

        // Line 16: SYNCHRONOUS_OBSERVATION bullet
        final String observationBullet = extractSectionBetween(
                docPath,
                contractsText,
                "- **Observational `Before` (`DeliveryMode.SYNCHRONOUS_OBSERVATION`,",
                "\n- **`On`**");
        final int declaredObservationCount = requireSingleInt(
                docPath,
                "Tier 1 Before (SYNCHRONOUS_OBSERVATION)",
                observationBullet,
                Pattern.compile("\\(`DeliveryMode\\.SYNCHRONOUS_OBSERVATION`,\\s*(\\d+)\\s+types\\)"));
        assertEquals(
                expectedObservationNames.size(),
                declaredObservationCount,
                () -> docPath
                        + " section 'Tier 1 Before (SYNCHRONOUS_OBSERVATION)' count mismatch: expected "
                        + expectedObservationNames.size()
                        + " but found "
                        + declaredObservationCount);
        final Set<String> listedObservationEvents =
                extractMatches(observationBullet, Pattern.compile("`([A-Z][A-Za-z0-9_]*Event\\.Before)`"));
        assertExactEventSet(
                docPath, "Tier 1 Before (SYNCHRONOUS_OBSERVATION)", expectedObservationNames, listedObservationEvents);

        // Line 31: Synchronous veto short-circuit section
        final String vetoSection =
                extractSectionBetween(docPath, contractsText, "#### Synchronous veto short-circuit", "\n#### ");
        final int declaredVetoTotal = requireSingleInt(
                docPath,
                "Synchronous veto short-circuit",
                vetoSection,
                Pattern.compile("\\ball (\\d+) synchronous veto/transform paths\\b"));
        assertEquals(
                expectedInterceptNames.size(),
                declaredVetoTotal,
                () -> docPath
                        + " section 'Synchronous veto short-circuit' total count mismatch: expected "
                        + expectedInterceptNames.size()
                        + " but found "
                        + declaredVetoTotal);
        final int declaredVetoPreVetoCount = requireSingleInt(
                docPath,
                "Synchronous veto short-circuit",
                vetoSection,
                Pattern.compile("\\bthe (\\d+) pre-veto states\\b"));
        assertEquals(
                expectedBeforeVetoNames.size(),
                declaredVetoPreVetoCount,
                () -> docPath
                        + " section 'Synchronous veto short-circuit' pre-veto count mismatch: expected "
                        + expectedBeforeVetoNames.size()
                        + " but found "
                        + declaredVetoPreVetoCount);
        final Set<String> listedVetoSectionBeforeVeto =
                extractMatches(vetoSection, Pattern.compile("`([A-Z][A-Za-z0-9_]*Event\\.BeforeVeto)`"));
        assertExactEventSet(
                docPath, "Synchronous veto short-circuit", expectedBeforeVetoNames, listedVetoSectionBeforeVeto);

        // Line 47: Complete Tier 1 Inventory heading count vs table row count
        final Matcher tier1HeadingMatcher = Pattern.compile(
                        "^#### Complete Tier 1 Inventory \\((\\d+) families\\)$", Pattern.MULTILINE)
                .matcher(contractsText);
        assertTrue(
                tier1HeadingMatcher.find(),
                docPath + " must contain heading '#### Complete Tier 1 Inventory (<N> families)'");
        final int declaredTier1Families = Integer.parseInt(tier1HeadingMatcher.group(1));
        final String tier1TableSection = sliceUntil(contractsText, tier1HeadingMatcher.end(), "\n### ");
        final long actualTier1TableRows =
                tier1TableSection.lines().filter(line -> line.startsWith("| `")).count();
        assertEquals(
                actualTier1TableRows,
                declaredTier1Families,
                () -> docPath
                        + " section 'Complete Tier 1 Inventory' heading count mismatch: table has "
                        + actualTier1TableRows
                        + " rows but heading declares "
                        + declaredTier1Families);
    }

    private record SdkConcreteEventCounts(
            Set<Class<?>> syncEvents,
            Set<Class<?>> asyncEvents,
            Set<Class<?>> interceptEvents,
            Set<Class<?>> beforeVetoEvents,
            Set<Class<?>> lifecycleBarrierEvents,
            Set<Class<?>> observationEvents) {}

    private static SdkConcreteEventCounts discoverAllSdkConcreteEvents() throws Exception {
        final Path sdkSourceRoot = locateDirectory("sdk/src/main/java");
        final Set<Class<?>> syncEvents = new LinkedHashSet<>();
        final Set<Class<?>> asyncEvents = new LinkedHashSet<>();
        final Set<Class<?>> interceptEvents = new LinkedHashSet<>();
        final Set<Class<?>> beforeVetoEvents = new LinkedHashSet<>();
        final Set<Class<?>> lifecycleBarrierEvents = new LinkedHashSet<>();
        final Set<Class<?>> observationEvents = new LinkedHashSet<>();

        try (Stream<Path> files = Files.walk(sdkSourceRoot)) {
            final Set<String> eventClasses = new TreeSet<>();
            files.filter(path -> Files.isRegularFile(path)
                            && path.getFileName().toString().endsWith("Event.java"))
                    .forEach(path -> {
                        final String relative =
                                sdkSourceRoot.relativize(path).toString().replace('\\', '/');
                        eventClasses.add(relative.substring(0, relative.length() - ".java".length())
                                .replace('/', '.'));
                    });
            for (final String className : eventClasses) {
                final Class<?> root =
                        Class.forName(className, false, SynchronousEventContractConsistencyTest.class.getClassLoader());
                for (final Class<?> candidate : collectConcreteEventTypes(root)) {
                    final var mode = dev.turboism.sdk.event.TurboismEvent.declaredDeliveryMode(candidate);
                    assertTrue(
                            mode.isPresent(),
                            () -> "Concrete SDK TurboismEvent must declare @TurboismEvent.Delivery: "
                                    + candidate.getName());
                    switch (mode.get()) {
                        case SYNCHRONOUS_INTERCEPT -> {
                            syncEvents.add(candidate);
                            interceptEvents.add(candidate);
                            if ("BeforeVeto".equals(candidate.getSimpleName())) {
                                beforeVetoEvents.add(candidate);
                            }
                        }
                        case SYNCHRONOUS_LIFECYCLE_BARRIER -> {
                            syncEvents.add(candidate);
                            lifecycleBarrierEvents.add(candidate);
                        }
                        case SYNCHRONOUS_OBSERVATION -> {
                            syncEvents.add(candidate);
                            observationEvents.add(candidate);
                        }
                        case ASYNC -> asyncEvents.add(candidate);
                    }
                }
            }
        }
        return new SdkConcreteEventCounts(
                syncEvents, asyncEvents, interceptEvents, beforeVetoEvents, lifecycleBarrierEvents, observationEvents);
    }

    private static Set<String> toEventDisplayNames(final Set<Class<?>> eventTypes) {
        final Set<String> names = new TreeSet<>();
        for (final Class<?> eventType : eventTypes) {
            names.add(eventDisplayName(eventType));
        }
        return names;
    }

    private static String eventDisplayName(final Class<?> eventType) {
        final Class<?> enclosing = eventType.getEnclosingClass();
        return enclosing != null
                ? enclosing.getSimpleName() + "." + eventType.getSimpleName()
                : eventType.getSimpleName();
    }

    private static String extractSectionBetween(
            final String docPath, final String text, final String startMarker, final String endMarker) {
        final int start = text.indexOf(startMarker);
        assertTrue(start >= 0, () -> docPath + " missing expected section marker: " + startMarker);
        if (endMarker == null) {
            return text.substring(start);
        }
        final int end = text.indexOf(endMarker, start + startMarker.length());
        assertTrue(
                end >= 0,
                () -> docPath
                        + " missing expected end boundary '"
                        + endMarker
                        + "' after section marker '"
                        + startMarker
                        + "'");
        return text.substring(start, end);
    }

    private static String sliceUntil(final String text, final int start, final String nextBoundary) {
        final int end = text.indexOf(nextBoundary, start);
        return end >= 0 ? text.substring(start, end) : text.substring(start);
    }

    private static int requireSingleInt(
            final String docPath, final String sectionName, final String sectionText, final Pattern pattern) {
        final Matcher matcher = pattern.matcher(sectionText);
        assertTrue(
                matcher.find(),
                () -> docPath + " section '" + sectionName + "' missing numeric count matching " + pattern.pattern());
        return Integer.parseInt(matcher.group(1));
    }

    private static Set<String> extractMatches(final String text, final Pattern pattern) {
        final Set<String> matches = new TreeSet<>();
        final Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            matches.add(matcher.group(1));
        }
        return matches;
    }

    private static void assertExactEventSet(
            final String docPath, final String sectionName, final Set<String> expected, final Set<String> actual) {
        final Set<String> missing = new TreeSet<>(expected);
        missing.removeAll(actual);
        final Set<String> extra = new TreeSet<>(actual);
        extra.removeAll(expected);
        assertTrue(
                missing.isEmpty() && extra.isEmpty(),
                () -> docPath
                        + " section '"
                        + sectionName
                        + "' event set mismatch (expected "
                        + expected.size()
                        + ", actual "
                        + actual.size()
                        + "): missing="
                        + missing
                        + ", extra="
                        + extra);
    }

    @Test
    void allRuntimeOwnedTier1LifecycleFamiliesMapToCriticalLaneOrExplicitNonCriticalExemption() {
        final Set<Class<? extends EventBus.TurboismEvent>> nonCriticalTier1Exemptions = Set.of(
                // High-frequency mutable object-state transform families (NORMAL lane by design)
                ParameterValueEvent.class,
                PartOpacityEvent.class,
                PartNameEvent.class,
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

    private static Path locateDirectory(final String relativePath) {
        final Path cwd = Path.of("").toAbsolutePath().normalize();
        for (Path dir = cwd; dir != null; dir = dir.getParent()) {
            final Path candidate = dir.resolve(relativePath);
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to locate directory " + relativePath + " from " + cwd);
    }
}
