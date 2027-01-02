package dev.turboism.sdk.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Enforces explicit two-tier stratification across every {@code *Event.java} type in the SDK.
 *
 * <p>Every SDK event must be explicitly classified in either:
 * <ul>
 *   <li>Tier 1: Three-Phase Lifecycle/Operation Events ({@code Before}/{@code On}/{@code After},
 *       implementing {@link TurboismEvent}), or</li>
 *   <li>Tier 2: Single-Point Fact/Telemetry/Carrier Events (EventBus-deliverable facts or value
 *       carriers that intentionally do not declare artificial three-phase wrappers).</li>
 * </ul>
 *
 * <p>Adding a new {@code *Event.java} type without classifying it here fails the build, keeping
 * {@code docs/architecture/EVENT_CONTRACTS.md} and the SDK API in lockstep.</p>
 */
class SdkEventStratificationContractTest {

    private static final Set<String> CORE_MARKERS = Set.of(
            "dev.turboism.sdk.event.TurboismEvent",
            "dev.turboism.sdk.event.CancellableEvent",
            "dev.turboism.sdk.event.SubscribeEvent");

    private static final Set<String> TIER_1_THREE_PHASE_EVENTS = Set.of(
            "dev.turboism.sdk.action.ActionInvocationEvent",
            "dev.turboism.sdk.appearance.AppearanceChangedEvent",
            "dev.turboism.sdk.config.PluginConfigChangedEvent",
            "dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent",
            "dev.turboism.sdk.cubism.backup.BackupLifecycleEvent",
            "dev.turboism.sdk.cubism.export.ExportLifecycleEvent",
            "dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent",
            "dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent",
            "dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent",
            "dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent",
            "dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent",
            "dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent",
            "dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent",
            "dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent",
            "dev.turboism.sdk.cubism.event.DeformerLockEvent",
            "dev.turboism.sdk.cubism.event.DeformerOpacityEvent",
            "dev.turboism.sdk.cubism.event.DeformerVisibilityEvent",
            "dev.turboism.sdk.cubism.event.DrawableGeometryEvent",
            "dev.turboism.sdk.cubism.event.DrawableLockEvent",
            "dev.turboism.sdk.cubism.event.DrawableOpacityEvent",
            "dev.turboism.sdk.cubism.event.DrawableVisibilityEvent",
            "dev.turboism.sdk.cubism.event.EditSessionLifecycleEvent",
            "dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent",
            "dev.turboism.sdk.cubism.event.EditorExitEvent",
            "dev.turboism.sdk.cubism.event.EditorStartupEvent",
            "dev.turboism.sdk.cubism.modeling.EntityRenderingPropertyLifecycleEvent",
            "dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent",
            "dev.turboism.sdk.cubism.event.HistoryLifecycleEvent",
            "dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent",
            "dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent",
            "dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent",
            "dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent",
            "dev.turboism.sdk.cubism.modeling.ModelSettingsLifecycleEvent",
            "dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent",
            "dev.turboism.sdk.cubism.event.ModelUpdateEvent",
            "dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent",
            "dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent",
            "dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent",
            "dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent",
            "dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent",
            "dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent",
            "dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent",
            "dev.turboism.sdk.cubism.event.ParameterValueEvent",
            "dev.turboism.sdk.cubism.modeling.PartLockEvent",
            "dev.turboism.sdk.cubism.event.PartNameEvent",
            "dev.turboism.sdk.cubism.event.PartOpacityEvent",
            "dev.turboism.sdk.cubism.modeling.PartVisibilityEvent",
            "dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent",
            "dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent",
            "dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent",
            "dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent",
            "dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent",
            "dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent",
            "dev.turboism.sdk.cubism.event.RotationDeformerBaseAngleEvent",
            "dev.turboism.sdk.cubism.event.RotationDeformerFormEvent",
            "dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent",
            "dev.turboism.sdk.cubism.event.TemporaryDeformLifecycleEvent",
            "dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent",
            "dev.turboism.sdk.cubism.event.WarpDeformerGridEvent",
            "dev.turboism.sdk.runtime.PluginLifecycleEvent",
            "dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent");

    private static final Set<String> TIER_2_SINGLE_POINT_BUS_EVENTS = Set.of(
            "dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent",
            "dev.turboism.sdk.cubism.backup.BackupCompletedEvent",
            "dev.turboism.sdk.cubism.event.CubismActivityChangedEvent",
            "dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent",
            "dev.turboism.sdk.ui.surface.HostInputActivityEvent",
            "dev.turboism.sdk.cubism.event.SelectionChangedEvent",
            "dev.turboism.sdk.cubism.mirror.MirrorConflictEvent",
            "dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent",
            "dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent",
            "dev.turboism.sdk.cubism.modeling.ModelingSoloStateChangedEvent",
            "dev.turboism.sdk.cubism.preview.PreviewFocusEvent",
            "dev.turboism.sdk.cubism.recentpreview.RecentPreviewCapturedEvent",
            "dev.turboism.sdk.cubism.recentpreview.RecentPreviewDeletedEvent",
            "dev.turboism.sdk.cubism.worktime.ProjectWorkTimeChangedEvent",
            "dev.turboism.sdk.event.PluginCustomEvent",
            "dev.turboism.sdk.performance.PerformanceSampleEvent",
            "dev.turboism.sdk.runtime.CubismLogBatchEvent",
            "dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent",
            "dev.turboism.sdk.ui.table.HostTableEvent",
            "dev.turboism.sdk.ui.table.SceneTableHeaderClickEvent",
            "dev.turboism.sdk.ui.table.SceneTableItemOrderEvent",
            "dev.turboism.sdk.ui.table.SceneTableSnapshotEvent");

    private static final Set<String> TIER_2_VALUE_CARRIER_EVENTS = Set.of(
            "dev.turboism.sdk.action.UiActionEvent",
            "dev.turboism.sdk.cubism.event.CubismOperationEvent",
            "dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformPointerEvent",
            "dev.turboism.sdk.ui.CanvasPointerEvent");

    @Test
    void everySdkEventSourceFileIsExplicitlyStratified() throws IOException {
        final Path sourceRoot = Path.of("src/main/java");
        final Set<String> discovered = new TreeSet<>();
        try (Stream<Path> files = Files.walk(sourceRoot)) {
            files.filter(path -> Files.isRegularFile(path)
                            && path.getFileName().toString().endsWith("Event.java"))
                    .forEach(path -> {
                        final String relative =
                                sourceRoot.relativize(path).toString().replace('\\', '/');
                        final String className = relative.substring(0, relative.length() - ".java".length())
                                .replace('/', '.');
                        discovered.add(className);
                    });
        }

        final Set<String> classified = new TreeSet<>();
        classified.addAll(CORE_MARKERS);
        classified.addAll(TIER_1_THREE_PHASE_EVENTS);
        classified.addAll(TIER_2_SINGLE_POINT_BUS_EVENTS);
        classified.addAll(TIER_2_VALUE_CARRIER_EVENTS);

        assertEquals(
                classified,
                discovered,
                "Every SDK *Event.java type must be classified in SdkEventStratificationContractTest "
                        + "and docs/architecture/EVENT_CONTRACTS.md");
    }

    @Test
    void tier1EventsImplementTurboismEventAndExposeBeforeOnAfterPhases() throws ClassNotFoundException {
        for (final String className : TIER_1_THREE_PHASE_EVENTS) {
            final Class<?> type = Class.forName(className);
            assertTrue(TurboismEvent.class.isAssignableFrom(type), className + " must implement TurboismEvent");
            final Set<String> nestedNames = new TreeSet<>();
            Arrays.stream(type.getDeclaredClasses()).map(Class::getSimpleName).forEach(nestedNames::add);
            assertTrue(nestedNames.contains("Before"), className + " must declare Before phase");
            assertTrue(nestedNames.contains("On"), className + " must declare On phase");
            assertTrue(nestedNames.contains("After"), className + " must declare After phase");
        }
    }

    @Test
    void tier2SinglePointBusEventsImplementTurboismEventWithoutThreePhaseWrappers() throws ClassNotFoundException {
        for (final String className : TIER_2_SINGLE_POINT_BUS_EVENTS) {
            final Class<?> type = Class.forName(className);
            assertTrue(TurboismEvent.class.isAssignableFrom(type), className + " must implement TurboismEvent");
            final Set<String> nestedNames = new TreeSet<>();
            Arrays.stream(type.getDeclaredClasses()).map(Class::getSimpleName).forEach(nestedNames::add);
            assertFalse(
                    nestedNames.contains("Before") && nestedNames.contains("On") && nestedNames.contains("After"),
                    className + " is classified as Tier 2 single-point and must not declare Before/On/After");
        }
    }

    @Test
    void tier2ValueCarriersDoNotImplementTurboismEvent() throws ClassNotFoundException {
        for (final String className : TIER_2_VALUE_CARRIER_EVENTS) {
            final Class<?> type = Class.forName(className);
            assertFalse(TurboismEvent.class.isAssignableFrom(type), className + " is a non-EventBus value carrier");
        }
    }

    @Test
    void everyConcreteSdkTurboismEventDeclaresExplicitDeliveryMode() throws ClassNotFoundException {
        final Map<TurboismEvent.DeliveryMode, Set<String>> byMode = new EnumMap<>(TurboismEvent.DeliveryMode.class);
        for (final TurboismEvent.DeliveryMode mode : TurboismEvent.DeliveryMode.values()) {
            byMode.put(mode, new TreeSet<>());
        }

        final Set<String> roots = new TreeSet<>();
        roots.addAll(TIER_1_THREE_PHASE_EVENTS);
        roots.addAll(TIER_2_SINGLE_POINT_BUS_EVENTS);

        for (final String rootName : roots) {
            final Deque<Class<?>> stack = new ArrayDeque<>();
            stack.push(Class.forName(rootName));
            while (!stack.isEmpty()) {
                final Class<?> candidate = stack.pop();
                for (final Class<?> nested : candidate.getDeclaredClasses()) {
                    stack.push(nested);
                }
                if (!TurboismEvent.class.isAssignableFrom(candidate)
                        || candidate.isInterface()
                        || Modifier.isAbstract(candidate.getModifiers())) {
                    continue;
                }
                final TurboismEvent.Delivery declared = candidate.getDeclaredAnnotation(TurboismEvent.Delivery.class);
                assertNotNull(
                        declared, candidate.getName() + " must declare an explicit @TurboismEvent.Delivery annotation");
                final TurboismEvent.DeliveryMode mode = declared.value();
                byMode.get(mode).add(candidate.getName());
                if (CancellableEvent.class.isAssignableFrom(candidate)) {
                    assertEquals(
                            TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT,
                            mode,
                            candidate.getName() + " implements CancellableEvent and must use SYNCHRONOUS_INTERCEPT");
                } else {
                    assertFalse(
                            mode == TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT,
                            candidate.getName()
                                    + " declares SYNCHRONOUS_INTERCEPT without implementing CancellableEvent");
                }
            }
        }

        assertFalse(
                byMode.get(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT).isEmpty(),
                "Expected at least one SYNCHRONOUS_INTERCEPT event");
        // Closed lifecycle-barrier contract: only these 6 critical exit/project-file lifecycle events
        // may block callers synchronously without being cancellable intercepts.
        assertEquals(
                Set.of(
                        "dev.turboism.sdk.cubism.event.EditorExitEvent$Before",
                        "dev.turboism.sdk.cubism.event.EditorExitEvent$On",
                        "dev.turboism.sdk.cubism.event.EditorExitEvent$After",
                        "dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent$Before",
                        "dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent$On",
                        "dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent$After"),
                byMode.get(TurboismEvent.DeliveryMode.SYNCHRONOUS_LIFECYCLE_BARRIER));
        assertFalse(
                byMode.get(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION).isEmpty(),
                "Expected at least one SYNCHRONOUS_OBSERVATION event");
        assertFalse(byMode.get(TurboismEvent.DeliveryMode.ASYNC).isEmpty(), "Expected at least one ASYNC event");
    }

    @Test
    void threadAffinityRejectsUiForSynchronousEventsAndFamilyRoots() throws ClassNotFoundException {
        assertTrue(TurboismEvent.includesSynchronousSubtypes(TurboismEvent.class));
        assertTrue(TurboismEvent.includesSynchronousSubtypes(EventBus.TurboismEvent.class));
        assertTrue(TurboismEvent.includesSynchronousSubtypes(CancellableEvent.class));
        assertFalse(TurboismEvent.allowsThreadAffinity(TurboismEvent.class, EventThreadAffinity.UI));
        assertFalse(TurboismEvent.allowsThreadAffinity(EventBus.TurboismEvent.class, EventThreadAffinity.UI));
        assertFalse(TurboismEvent.allowsThreadAffinity(CancellableEvent.class, EventThreadAffinity.UI));
        assertTrue(TurboismEvent.allowsThreadAffinity(TurboismEvent.class, EventThreadAffinity.ASYNC));

        final Class<?> parameterRoot = Class.forName("dev.turboism.sdk.cubism.event.ParameterValueEvent");
        final Class<?> parameterBefore = Class.forName("dev.turboism.sdk.cubism.event.ParameterValueEvent$Before");
        final Class<?> parameterAfter = Class.forName("dev.turboism.sdk.cubism.event.ParameterValueEvent$After");
        final Class<?> editorExitRoot = Class.forName("dev.turboism.sdk.cubism.event.EditorExitEvent");
        final Class<?> editorExitAfter = Class.forName("dev.turboism.sdk.cubism.event.EditorExitEvent$After");
        final Class<?> selectionChanged = Class.forName("dev.turboism.sdk.cubism.event.SelectionChangedEvent");

        assertTrue(TurboismEvent.includesSynchronousSubtypes(parameterRoot));
        assertFalse(TurboismEvent.allowsThreadAffinity(parameterRoot, EventThreadAffinity.UI));
        assertTrue(TurboismEvent.isSynchronous(parameterBefore));
        assertFalse(TurboismEvent.allowsThreadAffinity(parameterBefore, EventThreadAffinity.UI));
        assertFalse(TurboismEvent.isSynchronous(parameterAfter));
        assertTrue(TurboismEvent.allowsThreadAffinity(parameterAfter, EventThreadAffinity.UI));

        assertTrue(TurboismEvent.includesSynchronousSubtypes(editorExitRoot));
        assertFalse(TurboismEvent.allowsThreadAffinity(editorExitRoot, EventThreadAffinity.UI));
        assertTrue(TurboismEvent.isSynchronous(editorExitAfter));
        assertFalse(TurboismEvent.allowsThreadAffinity(editorExitAfter, EventThreadAffinity.UI));

        assertFalse(TurboismEvent.includesSynchronousSubtypes(selectionChanged));
        assertTrue(TurboismEvent.allowsThreadAffinity(selectionChanged, EventThreadAffinity.UI));
    }
}
