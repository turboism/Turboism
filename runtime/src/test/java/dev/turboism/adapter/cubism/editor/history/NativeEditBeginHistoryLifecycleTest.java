package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.ProjectDocumentLifecycleEvents;
import dev.turboism.core.event.EntrypointSubscriberCatalog;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link HistoryLifecycleEvent.Before} for native {@code RECORD} edits is emitted
 * from the {@code beginEdit} entry hook rather than post-commit, and that {@code CHANGE_SELECTION}
 * is published via {@link ProjectDocumentLifecycleEvents}.
 */
class NativeEditBeginHistoryLifecycleTest {

    @AfterEach
    void resetBridge() {
        NativeEditBeginBridge.reset();
    }

    @Test
    void nativeEditBeginEmitsHistoryBeforeRecord() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final CountDownLatch latch = new CountDownLatch(1);
            final List<HistoryLifecycleEvent> historyEvents = new CopyOnWriteArrayList<>();
            final RuntimeEventBroker.Owner owner = broker.admit("history-before-test");
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new HistorySubscriber(historyEvents, latch))));
            owner.activate();

            final HistoryLifecycleEvents publisher = new HistoryLifecycleEvents();
            publisher.attachEventBroker(broker);

            final List<Runnable> posted = Collections.synchronizedList(new ArrayList<>());
            final List<String> begins = new ArrayList<>();
            final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
            final VerifiedMemberResolver resolver = NativeEditIngressSessionTest.resolverForTest(manager);
            try (NativeEditIngressSession session = new NativeEditIngressSession(
                    (operation, origin, subjectId, label) -> {},
                    label -> begins.add(label.orElse("")),
                    posted::add,
                    publisher)) {
                assertTrue(session.bind(1L, resolver));
                NativeEditBeginBridge.accept("Move Mesh");
                assertEquals(1, posted.size());
                posted.remove(0).run();

                assertEquals(1, begins.size());
                assertTrue(latch.await(2, TimeUnit.SECONDS));
                assertTrue(
                        historyEvents.stream()
                                .anyMatch(e -> e instanceof HistoryLifecycleEvent.Before b
                                        && b.kind() == HistoryLifecycleEvent.Kind.RECORD),
                        "beginEdit must emit HistoryLifecycleEvent.Before for RECORD");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void observeRecordedEntryDoesNotEmitPostCommitHistoryBeforeForRecord() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final CountDownLatch latch = new CountDownLatch(2);
            final List<HistoryLifecycleEvent> historyEvents = new CopyOnWriteArrayList<>();
            final RuntimeEventBroker.Owner owner = broker.admit("history-record-test");
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new HistorySubscriber(historyEvents, latch))));
            owner.activate();

            final HistoryLifecycleEvents publisher = new HistoryLifecycleEvents();
            publisher.attachEventBroker(broker);

            final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    "adapter.editor-model.readwrite",
                    Set.of("cubism.editor-history.read"),
                    List.of(
                            method(
                                    "cubism.editor-history.manager.entries",
                                    NativeUndoIngressObserverTest.Manager.class,
                                    "entries",
                                    "()Ljava/util/List;"),
                            method(
                                    "cubism.editor-history.manager.position",
                                    NativeUndoIngressObserverTest.Manager.class,
                                    "position",
                                    "()I"),
                            method(
                                    "cubism.editor-history.entry.presentation-name",
                                    NativeUndoIngressObserverTest.Entry.class,
                                    "presentationName",
                                    "()Ljava/lang/String;"),
                            StaticSelector.classSelector(
                                    NativeUndoIngressObserver.LISTENER_CLASS_ALIAS,
                                    internal(NativeUndoIngressObserverTest.Listener.class)),
                            method(
                                    NativeUndoIngressObserver.LISTENER_ADD_ALIAS,
                                    NativeUndoIngressObserverTest.Manager.class,
                                    "addUndoStateChangeListener",
                                    "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"),
                            method(
                                    NativeUndoIngressObserver.LISTENER_REMOVE_ALIAS,
                                    NativeUndoIngressObserverTest.Manager.class,
                                    "removeUndoStateChangeListener",
                                    "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V")),
                    NativeEditBeginHistoryLifecycleTest.class.getClassLoader());
            try (NativeEditIngress ingress = new NativeEditIngress(
                    resolver, manager, (operation, origin, subjectId, label) -> {}, () -> {}, publisher)) {
                ingress.attach();
                manager.commit(new NativeUndoIngressObserverTest.Entry("Edit"));
                assertEquals(1, ingress.drain());

                assertTrue(latch.await(2, TimeUnit.SECONDS));
                assertEquals(
                        0,
                        historyEvents.stream()
                                .filter(HistoryLifecycleEvent.Before.class::isInstance)
                                .count(),
                        "post-commit RECORD observation must not emit HistoryLifecycleEvent.Before");
                assertEquals(
                        1,
                        historyEvents.stream()
                                .filter(HistoryLifecycleEvent.On.class::isInstance)
                                .count());
                assertEquals(
                        1,
                        historyEvents.stream()
                                .filter(HistoryLifecycleEvent.After.class::isInstance)
                                .count());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void selectionChangedPublishesChangeSelectionSemanticOperation() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final CountDownLatch latch = new CountDownLatch(1);
            final List<CubismOperationLifecycleEvent.On> observed = new CopyOnWriteArrayList<>();
            final RuntimeEventBroker.Owner owner = broker.admit("selection-op-test");
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new OperationSubscriber(observed, latch))));
            owner.activate();

            final ProjectDocumentLifecycleEvents docEvents = new ProjectDocumentLifecycleEvents();
            docEvents.attachEventBroker(broker);
            docEvents.selectionChanged();

            assertTrue(latch.await(2, TimeUnit.SECONDS));
            assertEquals(1, observed.size());
            assertEquals(
                    CubismOperation.CHANGE_SELECTION,
                    observed.get(0).operation().operation());
            assertEquals(
                    CubismOperationOrigin.HOST_UI, observed.get(0).operation().origin());
        } finally {
            scheduler.shutdown();
        }
    }

    public static final class HistorySubscriber {
        private final List<HistoryLifecycleEvent> events;
        private final CountDownLatch latch;

        HistorySubscriber(final List<HistoryLifecycleEvent> events, final CountDownLatch latch) {
            this.events = events;
            this.latch = latch;
        }

        @SubscribeEvent
        public void onHistory(final HistoryLifecycleEvent event) {
            events.add(event);
            latch.countDown();
        }
    }

    public static final class OperationSubscriber {
        private final List<CubismOperationLifecycleEvent.On> events;
        private final CountDownLatch latch;

        OperationSubscriber(final List<CubismOperationLifecycleEvent.On> events, final CountDownLatch latch) {
            this.events = events;
            this.latch = latch;
        }

        @SubscribeEvent
        public void onOperation(final CubismOperationLifecycleEvent.On event) {
            events.add(event);
            latch.countDown();
        }
    }
}
