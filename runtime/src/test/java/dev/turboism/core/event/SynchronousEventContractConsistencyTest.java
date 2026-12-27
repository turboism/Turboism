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
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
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
        final Set<Class<?>> discoveredAsyncBeforeEvents = new LinkedHashSet<>();

        for (final Class<? extends EventBus.TurboismEvent> family :
                RuntimeEventContractCatalog.runtimeOwnedFamilies()) {
            assertFalse(
                    RuntimeEventContractCatalog.isSynchronousEventType(family),
                    () -> "Event family root must not be classified as synchronous: " + family.getName());
            for (final Class<?> candidate : collectConcreteEventTypes(family)) {
                if (RuntimeEventContractCatalog.isSynchronousEventType(candidate)) {
                    discoveredSyncEvents.add(candidate);
                    assertFalse(
                            candidate.isRecord(),
                            () -> "Immutable record event must not be classified as synchronous: "
                                    + candidate.getName());
                } else if ("Before".equals(candidate.getSimpleName())
                        || candidate.getSimpleName().endsWith("Before")) {
                    discoveredAsyncBeforeEvents.add(candidate);
                    assertTrue(
                            candidate.isRecord(),
                            () -> "Non-record Before event is missing from synchronous contract: "
                                    + candidate.getName());
                }
            }
        }

        final Set<Class<?>> expectedAllSyncEvents = new LinkedHashSet<>(EXPECTED_TRANSFORM_BEFORE_TYPES);
        expectedAllSyncEvents.add(PluginConfigChangedEvent.Before.class);
        expectedAllSyncEvents.add(ProjectFileLifecycleEvent.BeforeVeto.class);
        expectedAllSyncEvents.add(EditorExitEvent.BeforeVeto.class);
        expectedAllSyncEvents.add(ActionInvocationEvent.BeforeVeto.class);
        expectedAllSyncEvents.add(BackupLifecycleEvent.BeforeVeto.class);
        expectedAllSyncEvents.add(ExportLifecycleEvent.BeforeVeto.class);
        expectedAllSyncEvents.add(HistoryLifecycleEvent.BeforeVeto.class);
        expectedAllSyncEvents.add(EditorClipboardLifecycleEvent.BeforeVeto.class);
        expectedAllSyncEvents.add(TextureAtlasLifecycleEvent.BeforeVeto.class);
        expectedAllSyncEvents.add(EditSessionLifecycleEvent.BeforeVeto.class);
        expectedAllSyncEvents.add(TemporaryDeformLifecycleEvent.BeforeVeto.class);
        assertEquals(expectedAllSyncEvents, discoveredSyncEvents);

        assertTrue(RuntimeEventContractCatalog.isSynchronousEventType(CancellableEvent.class));
        assertTrue(discoveredAsyncBeforeEvents.contains(CubismOperationLifecycleEvent.Before.class));
        assertTrue(discoveredAsyncBeforeEvents.contains(ModelUpdateEvent.Before.class));
        assertTrue(discoveredAsyncBeforeEvents.contains(PluginLifecycleEvent.Before.class));
        assertFalse(RuntimeEventContractCatalog.isSynchronousEventType(null));
        assertFalse(RuntimeEventContractCatalog.isSynchronousEventType(String.class));

        final Path coverageDoc = locateEventCoverageDoc();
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

    private static Path locateEventCoverageDoc() {
        final Path cwd = Path.of("").toAbsolutePath().normalize();
        for (Path dir = cwd; dir != null; dir = dir.getParent()) {
            final Path candidate = dir.resolve("sdk/event-coverage.md");
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to locate sdk/event-coverage.md from " + cwd);
    }
}
