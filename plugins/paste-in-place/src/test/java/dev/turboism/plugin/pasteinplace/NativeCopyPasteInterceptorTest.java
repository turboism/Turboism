package dev.turboism.plugin.pasteinplace;

import dev.turboism.plugin.pasteinplace.model.InPlacePlacementPlanner;
import dev.turboism.plugin.pasteinplace.model.PaletteTree;
import dev.turboism.plugin.pasteinplace.model.PlacementPlan;
import dev.turboism.plugin.pasteinplace.model.TargetMatcher;
import dev.turboism.plugin.pasteinplace.service.InPlacePasteService;
import dev.turboism.plugin.pasteinplace.service.NativeCopyPasteInterceptor;
import dev.turboism.plugin.pasteinplace.ui.PasteToTargetsDialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.edit.EditObjectNode;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.plugin.NoopPluginLogger;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class NativeCopyPasteInterceptorTest {

    @Test
    void multiSelectionCopyPasteSequenceRepositionsOnAfterWithoutTimers() {
        final RecordingEventBus bus = new RecordingEventBus();
        final AtomicInteger finishCalls = new AtomicInteger();
        final InPlacePasteService.CopySnapshot multiSnapshot = new InPlacePasteService.CopySnapshot(
                "doc-1", List.of("a", "b"), Map.of("a", Optional.empty(), "b", Optional.of(new DeformerId("def-1"))));
        final PaletteTree beforeTree = PaletteTree.of(new EditObjectNode(
                "root", new dev.turboism.sdk.cubism.id.ModelObjectId("root"), EditObjectKind.PART, List.of()));

        final StubPasteService service =
                new StubPasteService(Optional.of(multiSnapshot), Optional.of(beforeTree), finishCalls);

        try (var interceptor = new NativeCopyPasteInterceptor(service, bus, NoopPluginLogger.INSTANCE)) {
            interceptor.attach();

            bus.publish(new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.COPY));
            bus.publish(new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.PASTE));
            assertEquals(0, finishCalls.get(), "reposition must wait until paste settles");

            bus.publish(new EditorClipboardLifecycleEvent.After(EditorClipboardLifecycleEvent.Operation.PASTE, true));
            assertEquals(1, finishCalls.get(), "After(PASTE, true) must trigger reposition immediately");
        }
        assertTrue(bus.subscribers.isEmpty(), "closing interceptor must release all event bus subscriptions");
    }

    @Test
    void singleObjectCopyCutFailedPasteAndInternalOperationsPassThroughUntouched() {
        final RecordingEventBus bus = new RecordingEventBus();
        final AtomicInteger finishCalls = new AtomicInteger();
        final InPlacePasteService.CopySnapshot multiSnapshot = new InPlacePasteService.CopySnapshot(
                "doc-1", List.of("a", "b"), Map.of("a", Optional.empty(), "b", Optional.empty()));
        final PaletteTree beforeTree = PaletteTree.of(new EditObjectNode(
                "root", new dev.turboism.sdk.cubism.id.ModelObjectId("root"), EditObjectKind.PART, List.of()));

        // 1. Single-object copy (captureNativeCopy returns empty) passes through.
        final StubPasteService singleService =
                new StubPasteService(Optional.empty(), Optional.of(beforeTree), finishCalls);
        try (var interceptor = new NativeCopyPasteInterceptor(singleService, bus, NoopPluginLogger.INSTANCE)) {
            interceptor.attach();
            bus.publish(new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.COPY));
            bus.publish(new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.PASTE));
            bus.publish(new EditorClipboardLifecycleEvent.After(EditorClipboardLifecycleEvent.Operation.PASTE, true));
            assertEquals(0, finishCalls.get(), "single-object paste must pass through untouched");
        }

        // 2. Cut clears previous copy snapshot.
        final StubPasteService cutService =
                new StubPasteService(Optional.of(multiSnapshot), Optional.of(beforeTree), finishCalls);
        try (var interceptor = new NativeCopyPasteInterceptor(cutService, bus, NoopPluginLogger.INSTANCE)) {
            interceptor.attach();
            bus.publish(new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.COPY));
            bus.publish(new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.CUT));
            bus.publish(new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.PASTE));
            bus.publish(new EditorClipboardLifecycleEvent.After(EditorClipboardLifecycleEvent.Operation.PASTE, true));
            assertEquals(0, finishCalls.get(), "cut must clear armed copy snapshot");

            // 3. Failed paste does not reposition.
            bus.publish(new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.COPY));
            bus.publish(new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.PASTE));
            bus.publish(new EditorClipboardLifecycleEvent.After(EditorClipboardLifecycleEvent.Operation.PASTE, false));
            assertEquals(0, finishCalls.get(), "failed paste must not reposition");

            // 4. Internal operation is ignored.
            cutService.internal.set(true);
            bus.publish(new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.COPY));
            bus.publish(new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.PASTE));
            bus.publish(new EditorClipboardLifecycleEvent.After(EditorClipboardLifecycleEvent.Operation.PASTE, true));
            assertEquals(0, finishCalls.get(), "internal paste-in-place operations must be ignored");
        }
    }

    private static final class StubPasteService extends InPlacePasteService {
        private final Optional<CopySnapshot> copySnapshot;
        private final Optional<PaletteTree> beforePaste;
        private final AtomicInteger finishCalls;
        private final AtomicBoolean internal = new AtomicBoolean(false);

        private StubPasteService(
                final Optional<CopySnapshot> copySnapshot,
                final Optional<PaletteTree> beforePaste,
                final AtomicInteger finishCalls) {
            super(dummyContext(), dummyLocalization(), NoopPluginLogger.INSTANCE, notification -> {});
            this.copySnapshot = copySnapshot;
            this.beforePaste = beforePaste;
            this.finishCalls = finishCalls;
        }

        private static dev.turboism.sdk.i18n.PluginLocalization dummyLocalization() {
            return (dev.turboism.sdk.i18n.PluginLocalization) Proxy.newProxyInstance(
                    dev.turboism.sdk.i18n.PluginLocalization.class.getClassLoader(),
                    new Class<?>[] {dev.turboism.sdk.i18n.PluginLocalization.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "locale" -> java.util.Locale.ROOT;
                        case "contains" -> true;
                        default -> a != null && a.length > 0 ? String.valueOf(a[0]) : "";
                    });
        }

        @Override
        public boolean isInternalOperation() {
            return internal.get();
        }

        @Override
        public Optional<CopySnapshot> captureNativeCopy() {
            return copySnapshot;
        }

        @Override
        public Optional<PaletteTree> captureBeforeNativePaste(final CopySnapshot snapshot) {
            return beforePaste;
        }

        @Override
        public boolean tryFinishNativePaste(
                final CopySnapshot snapshot, final PaletteTree beforePaste, final HistorySnapshot beforeHistory) {
            finishCalls.incrementAndGet();
            return true;
        }
    }

    private static PluginContext dummyContext() {
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> null);
    }

    private static final class RecordingEventBus implements EventBus {
        private final List<Entry<?>> subscribers = new CopyOnWriteArrayList<>();

        private record Entry<E extends TurboismEvent>(Class<E> type, Consumer<E> handler) {
            void dispatchIfMatch(final TurboismEvent event) {
                if (type.isInstance(event)) {
                    handler.accept(type.cast(event));
                }
            }
        }

        @Override
        public <E extends TurboismEvent> Registration subscribe(final Class<E> eventType, final Consumer<E> handler) {
            final Entry<E> entry = new Entry<>(eventType, handler);
            subscribers.add(entry);
            return () -> subscribers.remove(entry);
        }

        @Override
        public void publish(final TurboismEvent event) {
            for (final Entry<?> entry : new ArrayList<>(subscribers)) {
                entry.dispatchIfMatch(event);
            }
        }
    }
}
