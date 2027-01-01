package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.testkit.RuntimeTestKit;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Integration and regression tests verifying that SDK-initiated history moves suppress duplicate
 * native entry veto checks on the calling thread while preserving host entry veto protection.
 */
final class SdkMoveNativeVetoIntegrationTest {

    private static final String VETO_SLOT_KEY = "dev.turboism.test.sdk-move-native-veto.veto";
    private static final String OBSERVE_SLOT_KEY = "dev.turboism.test.sdk-move-native-veto.observe";

    @AfterEach
    void cleanup() {
        System.getProperties().remove(VETO_SLOT_KEY);
        System.getProperties().remove(OBSERVE_SLOT_KEY);
        NativeUndoManagerBridge.reset();
        NativeEditBeginBridge.reset();
        Host.document = null;
    }

    @Test
    void sdkUndoRedoAndMoveToEmitSingleAccurateBeforeVetoInStrictLifecycleOrder() throws Exception {
        try (TestHarness harness = new TestHarness()) {
            final List<String> events = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>();

            harness.subscribeLifecycle(
                    event -> events.add("beforeVeto:" + event.kind() + ":"
                            + event.targetPosition().map(Object::toString).orElse("empty")),
                    event -> events.add("before:" + event.kind() + ":"
                            + event.targetPosition().map(Object::toString).orElse("empty")),
                    event -> events.add("on:" + event.kind() + ":" + event.position() + "/" + event.entryCount()),
                    event -> {
                        events.add("after:" + event.kind() + ":" + event.succeeded() + ":" + event.position());
                        final CountDownLatch latch = afterLatch.get();
                        if (latch != null) {
                            latch.countDown();
                        }
                    });

            // 1. SDK undo(1): position 3 -> 2
            afterLatch.set(new CountDownLatch(1));
            final HistoryMoveResult undoResult = harness.provider.undo(1);
            assertEquals(HistoryMoveResult.Outcome.MOVED, undoResult.outcome());
            assertEquals(2, harness.managerPosition());
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "undo After event must arrive");
            assertEquals(List.of("beforeVeto:UNDO:2", "before:UNDO:2", "on:UNDO:2/3", "after:UNDO:true:2"), events);
            events.clear();

            // 2. SDK redo(1): position 2 -> 3
            afterLatch.set(new CountDownLatch(1));
            final HistoryMoveResult redoResult = harness.provider.redo(1);
            assertEquals(HistoryMoveResult.Outcome.MOVED, redoResult.outcome());
            assertEquals(3, harness.managerPosition());
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "redo After event must arrive");
            assertEquals(List.of("beforeVeto:REDO:3", "before:REDO:3", "on:REDO:3/3", "after:REDO:true:3"), events);
            events.clear();

            // 3. SDK moveTo(snapshot, 1): position 3 -> 1
            final HistorySnapshot snapshot = harness.provider.snapshot();
            afterLatch.set(new CountDownLatch(1));
            final HistoryMoveResult moveResult = harness.provider.moveTo(snapshot, 1);
            assertEquals(HistoryMoveResult.Outcome.MOVED, moveResult.outcome());
            assertEquals(1, harness.managerPosition());
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "moveTo After event must arrive");
            assertEquals(
                    List.of("beforeVeto:MOVE_TO:1", "before:MOVE_TO:1", "on:MOVE_TO:1/3", "after:MOVE_TO:true:1"),
                    events);
        }
    }

    @Test
    void selectiveVetoBlockingUntargetedMoveToAllowsSdkUndoRedoAndMoveTo() throws Exception {
        try (TestHarness harness = new TestHarness()) {
            final List<String> seenVetoes = new CopyOnWriteArrayList<>();
            harness.subscribeBeforeVeto(event -> {
                seenVetoes.add(event.kind() + ":"
                        + event.targetPosition().map(Object::toString).orElse("empty"));
                if (event.kind() == HistoryLifecycleEvent.Kind.MOVE_TO
                        && event.targetPosition().isEmpty()) {
                    event.cancel("block untargeted native moveTo");
                }
            });

            // SDK undo, redo, and targeted moveTo all succeed with MOVED (never PARTIAL_MOVE).
            final HistoryMoveResult undoResult = harness.provider.undo(1);
            assertEquals(HistoryMoveResult.Outcome.MOVED, undoResult.outcome());
            assertEquals(2, harness.managerPosition());

            final HistoryMoveResult redoResult = harness.provider.redo(1);
            assertEquals(HistoryMoveResult.Outcome.MOVED, redoResult.outcome());
            assertEquals(3, harness.managerPosition());

            final HistorySnapshot beforeMove = harness.provider.snapshot();
            final HistoryMoveResult moveResult = harness.provider.moveTo(beforeMove, 1);
            assertEquals(HistoryMoveResult.Outcome.MOVED, moveResult.outcome());
            assertEquals(1, harness.managerPosition());

            assertEquals(List.of("UNDO:2", "REDO:3", "MOVE_TO:1"), seenVetoes);
            assertEquals(0L, NativeUndoManagerBridge.vetoedCount());

            // Direct host undoRedoTo(0) has empty targetPosition and IS blocked by the selective veto.
            harness.invokeUndoRedoTo(0);
            assertEquals(1, harness.managerPosition(), "direct host undoRedoTo must still be vetoed");
            assertEquals(List.of("UNDO:2", "REDO:3", "MOVE_TO:1", "MOVE_TO:empty"), seenVetoes);
            assertEquals(1L, NativeUndoManagerBridge.vetoedCount());
        }
    }

    @Test
    void vetoingSdkBeforeVetoReturnsNoChangeWithVetoedDiagnosticAndPublishesNoLaterPhases() throws Exception {
        try (TestHarness harness = new TestHarness()) {
            final List<String> phases = new CopyOnWriteArrayList<>();
            final List<String> vetoes = new CopyOnWriteArrayList<>();
            harness.subscribeLifecycle(
                    event -> {
                        vetoes.add(event.kind() + ":"
                                + event.targetPosition().map(Object::toString).orElse("empty"));
                        event.cancel("history locked");
                    },
                    event -> phases.add("before:" + event.kind()),
                    event -> phases.add("on:" + event.kind()),
                    event -> phases.add("after:" + event.kind()));

            // Position starts at 2 (between 0 and 3) so undo, redo, and moveTo all target a new position.
            harness.setManagerPositionDirectly(2);
            final HistorySnapshot snapshot = harness.provider.snapshot();

            final HistoryMoveResult undoResult = harness.provider.undo(1);
            assertEquals(HistoryMoveResult.Outcome.NO_CHANGE, undoResult.outcome());
            assertEquals(Optional.of("history.move.vetoed"), undoResult.diagnosticId());
            assertEquals(2, harness.managerPosition());

            final HistoryMoveResult redoResult = harness.provider.redo(1);
            assertEquals(HistoryMoveResult.Outcome.NO_CHANGE, redoResult.outcome());
            assertEquals(Optional.of("history.move.vetoed"), redoResult.diagnosticId());
            assertEquals(2, harness.managerPosition());

            final HistoryMoveResult moveResult = harness.provider.moveTo(snapshot, 0);
            assertEquals(HistoryMoveResult.Outcome.NO_CHANGE, moveResult.outcome());
            assertEquals(Optional.of("history.move.vetoed"), moveResult.diagnosticId());
            assertEquals(2, harness.managerPosition());

            assertEquals(List.of("UNDO:1", "REDO:3", "MOVE_TO:0"), vetoes);
            assertEquals(List.of(), phases, "vetoed SDK moves must not publish Before, On, or After");
        }
    }

    @Test
    void exceptionDuringExecuteMoveCleansUpThreadLocalSoSubsequentHostCallsAreVetoed() throws Exception {
        try (TestHarness harness = new TestHarness()) {
            final AtomicBoolean vetoAll = new AtomicBoolean(false);
            final List<String> vetoes = new CopyOnWriteArrayList<>();
            harness.subscribeBeforeVeto(event -> {
                vetoes.add(event.kind() + ":"
                        + event.targetPosition().map(Object::toString).orElse("empty"));
                if (vetoAll.get()) {
                    event.cancel("locked");
                }
            });

            // Trigger a runtime failure inside instrumented undoRedoTo(int) during executeMove.
            harness.setThrowOnUndoRedoTo(true);
            final HistorySnapshot before = harness.provider.snapshot();
            final HistoryMoveResult failedMove = harness.provider.moveTo(before, 1);
            assertEquals(HistoryMoveResult.Outcome.PARTIAL_MOVE, failedMove.outcome());
            assertEquals(Optional.of("history.move.partial"), failedMove.diagnosticId());
            assertFalse(
                    NativeEditIngress.isSdkMoveActiveOnCurrentThread(harness.manager),
                    "finally block must clear thread-local SDK move state after runtime exception");

            // Re-enable normal execution and turn on vetoAll; all direct host entries must be vetoed.
            harness.setThrowOnUndoRedoTo(false);
            vetoAll.set(true);
            vetoes.clear();

            final int posBefore = harness.managerPosition();
            final int countBefore = harness.managerEntryCount();

            harness.invokeUndo();
            harness.invokeRedo();
            harness.invokeUndoRedoTo(0);
            assertFalse(harness.invokeAddEdit("Blocked", true), "vetoed addEdit must return false");
            harness.invokeClear();
            harness.invokeRevert();

            assertEquals(posBefore, harness.managerPosition(), "vetoed host operations must not move cursor");
            assertEquals(countBefore, harness.managerEntryCount(), "vetoed host operations must not mutate entries");
            assertEquals(
                    List.of("UNDO:empty", "REDO:empty", "MOVE_TO:empty", "RECORD:empty", "MOVE_TO:0", "MOVE_TO:empty"),
                    vetoes);
        }
    }

    @Test
    void suppressionIsScopedToMoveOperationsManagerIdentityCurrentThreadAndNestingDepth()
            throws ExecutionException, InterruptedException {
        NativeUndoManagerBridge.bindVeto((kind, targetPosition) -> true);

        final Object managerA = new Object();
        final Object managerB = new Object();
        final Object edit = new Object();

        assertFalse(NativeEditIngress.isSdkMoveActiveOnCurrentThread(managerA));
        assertFalse(NativeEditIngress.isSdkMoveActiveOnCurrentThread(null));

        NativeEditIngress.beginSdkMove(managerA);
        NativeEditIngress.beginSdkMove(managerA);
        try {
            assertTrue(NativeEditIngress.isSdkMoveActiveOnCurrentThread(managerA));
            assertFalse(NativeEditIngress.isSdkMoveActiveOnCurrentThread(managerB));

            // Move operations on managerA on current thread are suppressed.
            assertFalse(NativeUndoManagerBridge.vetoIngress().test(managerA, NativeUndoManagerBridge.OP_UNDO_REDO_TO));
            assertFalse(NativeUndoManagerBridge.vetoIngress().test(managerA, NativeUndoManagerBridge.OP_UNDO));
            assertFalse(NativeUndoManagerBridge.vetoIngress().test(managerA, NativeUndoManagerBridge.OP_REDO));

            // Non-move operations on managerA are NOT suppressed.
            assertTrue(NativeUndoManagerBridge.vetoIngress().test(managerA, edit));
            assertTrue(NativeUndoManagerBridge.vetoIngress().test(managerA, NativeUndoManagerBridge.OP_CLEAR));
            assertTrue(NativeUndoManagerBridge.vetoIngress().test(managerA, NativeUndoManagerBridge.OP_REVERT));
            assertTrue(NativeUndoManagerBridge.vetoIngress().test(managerA, NativeUndoManagerBridge.OP_GROUP_CLEAR));

            // Move operations on a different manager instance are NOT suppressed.
            assertTrue(NativeUndoManagerBridge.vetoIngress().test(managerB, NativeUndoManagerBridge.OP_UNDO_REDO_TO));
            assertTrue(NativeUndoManagerBridge.vetoIngress().test(managerB, NativeUndoManagerBridge.OP_UNDO));
            assertTrue(NativeUndoManagerBridge.vetoIngress().test(managerB, NativeUndoManagerBridge.OP_REDO));

            // Move operations on managerA from another thread are NOT suppressed.
            final ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                final Future<Boolean> otherThreadVetoed =
                        executor.submit(() -> !NativeEditIngress.isSdkMoveActiveOnCurrentThread(managerA)
                                && NativeUndoManagerBridge.vetoIngress()
                                        .test(managerA, NativeUndoManagerBridge.OP_UNDO_REDO_TO)
                                && NativeUndoManagerBridge.vetoIngress().test(managerA, NativeUndoManagerBridge.OP_UNDO)
                                && NativeUndoManagerBridge.vetoIngress()
                                        .test(managerA, NativeUndoManagerBridge.OP_REDO));
                assertTrue(otherThreadVetoed.get(), "other thread must not see current thread's SDK move suppression");
            } finally {
                executor.shutdownNow();
            }

            // First endSdkMove decrements depth from 2 to 1; suppression stays active.
            NativeEditIngress.endSdkMove(managerA, -1, -1);
            assertTrue(NativeEditIngress.isSdkMoveActiveOnCurrentThread(managerA));
            assertFalse(NativeUndoManagerBridge.vetoIngress().test(managerA, NativeUndoManagerBridge.OP_UNDO_REDO_TO));
        } finally {
            // Second endSdkMove decrements depth from 1 to 0 and clears ThreadLocal.
            NativeEditIngress.endSdkMove(managerA, -1, -1);
        }

        assertFalse(NativeEditIngress.isSdkMoveActiveOnCurrentThread(managerA));
        assertTrue(NativeUndoManagerBridge.vetoIngress().test(managerA, NativeUndoManagerBridge.OP_UNDO_REDO_TO));
    }

    private static final class TestHarness implements AutoCloseable {
        private final RuntimeScheduler scheduler;
        private final RuntimeEventBroker broker;
        private final RuntimeEventBroker.Owner owner;
        private final NativeEditIngressSession session;
        private final EditorHistorySnapshotProvider provider;
        private final Class<?> hostClass;
        private final Class<?> documentClass;
        private final Class<?> entryClass;
        private final Class<?> managerClass;
        private final Object manager;

        private TestHarness() throws Exception {
            this.scheduler = RuntimeTestKit.scheduler();
            this.broker = new RuntimeEventBroker(scheduler);
            this.owner = broker.admit("sdk-move-native-veto-test");

            System.getProperties().put(VETO_SLOT_KEY, NativeUndoManagerBridge.vetoIngress());
            System.getProperties().put(OBSERVE_SLOT_KEY, NativeUndoManagerBridge.observeIngress());

            final IsolatedHostClassLoader hostLoader = createIsolatedHostLoader();
            this.hostClass = hostLoader.loadClass(Host.class.getName());
            this.documentClass = hostLoader.loadClass(Document.class.getName());
            this.entryClass = hostLoader.loadClass(Entry.class.getName());
            this.managerClass = hostLoader.loadClass(InstrumentedManagerTemplate.class.getName());
            this.manager = managerClass.getDeclaredConstructor().newInstance();

            // Seed 3 entries directly before binding veto subscribers.
            final Method seedEntry = managerClass.getMethod("seedEntry", entryClass);
            seedEntry.invoke(manager, newEntry("First", true));
            seedEntry.invoke(manager, newEntry("Second", true));
            seedEntry.invoke(manager, newEntry("Third", true));

            final Object document =
                    documentClass.getDeclaredConstructor(Object.class).newInstance(manager);
            hostClass.getMethod("setDocument", documentClass).invoke(null, document);

            final VerifiedMemberResolver resolver = createResolver(hostLoader);
            assertNotNull(EditorHistoryNativeBindings.undoManager(resolver), "undoManager must resolve");

            final HistoryLifecycleEvents sessionHistoryEvents = new HistoryLifecycleEvents();
            sessionHistoryEvents.attachEventBroker(broker);
            this.session = new NativeEditIngressSession(
                    (operation, origin, subject, label) -> {}, label -> {}, Runnable::run, sessionHistoryEvents);
            this.session.attachEventBroker(broker);
            assertTrue(this.session.bind(1L, resolver), "session must bind to instrumented manager");

            this.provider = new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 1L);
            this.provider.attachEventBroker(broker);
        }

        private Object newEntry(final String name, final boolean significant) throws Exception {
            return entryClass
                    .getDeclaredConstructor(String.class, boolean.class)
                    .newInstance(name, significant);
        }

        private void subscribeBeforeVeto(final java.util.function.Consumer<HistoryLifecycleEvent.BeforeVeto> listener) {
            broker.subscribe(owner.key(), HistoryLifecycleEvent.BeforeVeto.class, listener);
            owner.activate();
        }

        private void subscribeLifecycle(
                final java.util.function.Consumer<HistoryLifecycleEvent.BeforeVeto> beforeVeto,
                final java.util.function.Consumer<HistoryLifecycleEvent.Before> before,
                final java.util.function.Consumer<HistoryLifecycleEvent.On> on,
                final java.util.function.Consumer<HistoryLifecycleEvent.After> after) {
            broker.subscribe(owner.key(), HistoryLifecycleEvent.BeforeVeto.class, beforeVeto);
            broker.subscribe(owner.key(), HistoryLifecycleEvent.Before.class, before);
            broker.subscribe(owner.key(), HistoryLifecycleEvent.On.class, on);
            broker.subscribe(owner.key(), HistoryLifecycleEvent.After.class, after);
            owner.activate();
        }

        private int managerPosition() throws Exception {
            return (int) managerClass.getMethod("position").invoke(manager);
        }

        private int managerEntryCount() throws Exception {
            return ((List<?>) managerClass.getMethod("entries").invoke(manager)).size();
        }

        private void setManagerPositionDirectly(final int pos) throws Exception {
            managerClass.getMethod("setPositionDirectly", int.class).invoke(manager, pos);
        }

        private void setThrowOnUndoRedoTo(final boolean enabled) throws Exception {
            managerClass.getMethod("setThrowOnUndoRedoTo", boolean.class).invoke(manager, enabled);
        }

        private boolean invokeAddEdit(final String name, final boolean significant) throws Exception {
            return (boolean) managerClass.getMethod("addEdit", entryClass).invoke(manager, newEntry(name, significant));
        }

        private void invokeUndo() throws Exception {
            managerClass.getMethod("undo").invoke(manager);
        }

        private void invokeRedo() throws Exception {
            managerClass.getMethod("redo").invoke(manager);
        }

        private void invokeUndoRedoTo(final int target) throws Exception {
            managerClass.getMethod("undoRedoTo", int.class).invoke(manager, target);
        }

        private void invokeClear() throws Exception {
            managerClass.getMethod("clear").invoke(manager);
        }

        private void invokeRevert() throws Exception {
            managerClass.getMethod("revert").invoke(manager);
        }

        @Override
        public void close() {
            session.close();
            scheduler.shutdown();
        }
    }

    private static IsolatedHostClassLoader createIsolatedHostLoader() throws IOException {
        final String managerInternal = internal(InstrumentedManagerTemplate.class);
        final List<NativeUndoManagerTransformer.MethodTarget> targets = List.of(
                new NativeUndoManagerTransformer.MethodTarget(
                        "addEdit",
                        "(L" + internal(Entry.class) + ";)Z",
                        NativeUndoManagerBridge.OP_ADD_EDIT,
                        true,
                        true,
                        NativeUndoManagerTransformer.ReturnMode.BOOLEAN_ADD_EDIT),
                new NativeUndoManagerTransformer.MethodTarget(
                        "undo",
                        "()V",
                        NativeUndoManagerBridge.OP_UNDO,
                        false,
                        true,
                        NativeUndoManagerTransformer.ReturnMode.VOID_RETURN),
                new NativeUndoManagerTransformer.MethodTarget(
                        "redo",
                        "()V",
                        NativeUndoManagerBridge.OP_REDO,
                        false,
                        true,
                        NativeUndoManagerTransformer.ReturnMode.VOID_RETURN),
                new NativeUndoManagerTransformer.MethodTarget(
                        "clear",
                        "()V",
                        NativeUndoManagerBridge.OP_CLEAR,
                        false,
                        true,
                        NativeUndoManagerTransformer.ReturnMode.VOID_RETURN),
                new NativeUndoManagerTransformer.MethodTarget(
                        "revert",
                        "()V",
                        NativeUndoManagerBridge.OP_REVERT,
                        false,
                        true,
                        NativeUndoManagerTransformer.ReturnMode.VOID_RETURN),
                new NativeUndoManagerTransformer.MethodTarget(
                        "undoRedoTo",
                        "(I)V",
                        NativeUndoManagerBridge.OP_UNDO_REDO_TO,
                        false,
                        true,
                        NativeUndoManagerTransformer.ReturnMode.VOID_RETURN));

        final Set<String> isolatedNames = Set.of(
                Host.class.getName(),
                Document.class.getName(),
                Entry.class.getName(),
                Listener.class.getName(),
                InstrumentedManagerTemplate.class.getName());
        final IsolatedHostClassLoader loader =
                new IsolatedHostClassLoader(SdkMoveNativeVetoIntegrationTest.class.getClassLoader(), isolatedNames);
        final NativeUndoManagerTransformer transformer = new NativeUndoManagerTransformer(
                managerInternal, targets, null, null, loader, VETO_SLOT_KEY, OBSERVE_SLOT_KEY);
        loader.setManagerTransformer(InstrumentedManagerTemplate.class.getName(), managerInternal, transformer);
        return loader;
    }

    private static VerifiedMemberResolver createResolver(final ClassLoader hostLoader) {
        final String managerInternal = internal(InstrumentedManagerTemplate.class);
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of(
                        "cubism.editor-model.read",
                        "cubism.editor-history.read",
                        "cubism.editor-history.move",
                        "cubism.editor-history.ingress"),
                List.of(
                        StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(Host.class)),
                        StaticSelector.staticMethod(
                                "cubism.editor-model.app-controller.instance",
                                internal(Host.class),
                                "instance",
                                desc(Host.class),
                                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                        method(
                                "cubism.editor-model.app-controller.current-document",
                                Host.class,
                                "currentDocument",
                                desc(Document.class)),
                        StaticSelector.classSelector(
                                "cubism.editor-model.modeling-document.class", internal(Document.class)),
                        method(
                                "cubism.editor-history.document.undo-manager",
                                Document.class,
                                "undoManager",
                                "()Ljava/lang/Object;"),
                        StaticSelector.classSelector("cubism.editor-history.manager.class", managerInternal),
                        StaticSelector.method(
                                "cubism.editor-history.manager.entries",
                                managerInternal,
                                "entries",
                                "()Ljava/util/List;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-history.manager.position",
                                managerInternal,
                                "position",
                                "()I",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-history.manager.can-undo",
                                managerInternal,
                                "canUndo",
                                "()Z",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-history.manager.can-redo",
                                managerInternal,
                                "canRedo",
                                "()Z",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-history.manager.move-to",
                                managerInternal,
                                "undoRedoTo",
                                "(I)V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.classSelector("cubism.editor-history.entry.class", internal(Entry.class)),
                        method(
                                "cubism.editor-history.entry.presentation-name",
                                Entry.class,
                                "presentationName",
                                "()Ljava/lang/String;"),
                        method("cubism.editor-history.entry.significant", Entry.class, "significant", "()Z"),
                        StaticSelector.classSelector(
                                "cubism.editor-history.undo-state-listener.class", internal(Listener.class)),
                        StaticSelector.method(
                                "cubism.editor-history.manager.undo-state-listener",
                                managerInternal,
                                "addListener",
                                "(L" + internal(Listener.class) + ";)V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-history.manager.undo-state-listener-remove",
                                managerInternal,
                                "removeListener",
                                "(L" + internal(Listener.class) + ";)V",
                                StaticSelector.ACCESS_PUBLIC)),
                hostLoader);
    }

    private static final class IsolatedHostClassLoader extends ClassLoader {
        private final Set<String> isolatedNames;
        private String managerClassName;
        private String managerInternalName;
        private NativeUndoManagerTransformer managerTransformer;

        private IsolatedHostClassLoader(final ClassLoader parent, final Set<String> isolatedNames) {
            super(parent);
            this.isolatedNames = isolatedNames;
        }

        private void setManagerTransformer(
                final String className, final String internalName, final NativeUndoManagerTransformer transformer) {
            this.managerClassName = className;
            this.managerInternalName = internalName;
            this.managerTransformer = transformer;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (!isolatedNames.contains(name)) {
                return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    final String resourcePath = name.replace('.', '/') + ".class";
                    final byte[] raw;
                    try (InputStream in = getParent().getResourceAsStream(resourcePath)) {
                        if (in == null) {
                            throw new ClassNotFoundException(name);
                        }
                        raw = in.readAllBytes();
                    } catch (IOException failure) {
                        throw new ClassNotFoundException(name, failure);
                    }
                    final byte[] bytes;
                    if (name.equals(managerClassName)) {
                        bytes = managerTransformer.transform(null, this, managerInternalName, null, null, raw);
                        assertNotNull(bytes, "transformer must instrument template CUndoManager");
                    } else {
                        bytes = raw;
                    }
                    loaded = defineClass(name, bytes, 0, bytes.length);
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }
    }

    public static final class Host {
        static Document document;
        private static final Host INSTANCE = new Host();

        public static Host instance() {
            return INSTANCE;
        }

        public static void setDocument(final Document doc) {
            document = doc;
        }

        public Document currentDocument() {
            return document;
        }
    }

    public static final class Document {
        private final Object manager;

        public Document(final Object manager) {
            this.manager = manager;
        }

        public Object undoManager() {
            return manager;
        }
    }

    public static final class Entry {
        private final String name;
        private final boolean significant;

        public Entry(final String name, final boolean significant) {
            this.name = name;
            this.significant = significant;
        }

        public String presentationName() {
            return name;
        }

        public boolean significant() {
            return significant;
        }
    }

    public interface Listener {
        void onStateChanged();
    }

    public static final class InstrumentedManagerTemplate {
        private final List<Entry> entries = new ArrayList<>();
        private final List<Listener> listeners = new ArrayList<>();
        private boolean enabled = true;
        private int currentPos;
        private boolean throwOnUndoRedoTo;

        public void seedEntry(final Entry entry) {
            entries.add(entry);
            currentPos = entries.size();
        }

        public void setPositionDirectly(final int pos) {
            this.currentPos = pos;
        }

        public void setThrowOnUndoRedoTo(final boolean enabled) {
            this.throwOnUndoRedoTo = enabled;
        }

        public List<Entry> entries() {
            return entries;
        }

        public int position() {
            return currentPos;
        }

        public boolean canUndo() {
            return currentPos > 0;
        }

        public boolean canRedo() {
            return currentPos < entries.size();
        }

        public void addListener(final Listener listener) {
            listeners.add(listener);
        }

        public void removeListener(final Listener listener) {
            listeners.remove(listener);
        }

        public boolean addEdit(final Entry entry) {
            if (!enabled) {
                return false;
            }
            while (entries.size() > currentPos) {
                entries.remove(entries.size() - 1);
            }
            entries.add(entry);
            currentPos = entries.size();
            notifyListeners();
            return true;
        }

        public void undo() {
            if (currentPos > 0) {
                currentPos--;
                notifyListeners();
            }
        }

        public void redo() {
            if (currentPos < entries.size()) {
                currentPos++;
                notifyListeners();
            }
        }

        public void undoRedoTo(final int target) {
            if (throwOnUndoRedoTo) {
                throw new IllegalStateException("simulated host undoRedoTo failure");
            }
            if (target >= 0 && target <= entries.size() && target != currentPos) {
                currentPos = target;
                notifyListeners();
            }
        }

        public void clear() {
            entries.clear();
            currentPos = 0;
            notifyListeners();
        }

        public void revert() {
            if (currentPos != 0) {
                currentPos = 0;
                notifyListeners();
            }
        }

        private void notifyListeners() {
            for (final Listener listener : List.copyOf(listeners)) {
                listener.onStateChanged();
            }
        }
    }
}
