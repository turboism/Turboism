package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.plugin.FakePluginContext;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Verifies that every {@link Registration} a gateway session exports to the Python worker is
 * released by the session lifecycle instead of leaking a live subscription, action registration, or
 * panel mount into the host after the guest that created it is gone.
 *
 * <p>The suite covers each release path the host drives: one-shot script completion (success,
 * exception, and cancellation all funnel through the execution scope close), plugin disable
 * (enable-phase drain), plugin shutdown, and Python worker crash teardown (owner bucket release).
 * It also pins the two invariants that make the drain safe: CPython's {@code weakref.finalize}
 * handle release must never unregister a live subscription, and a registration exported while the
 * session is closing is released in place rather than left behind.
 */
final class PythonSdkGatewaySessionRegistrationLifecycleTest {

    private static final String OWNER_ID = "exec:registration-lifecycle";
    private static final String PLUGIN_ID = "dev.test.registration-lifecycle";

    @Test
    void scriptExitReleasesEveryTypedSubscriptionDespiteDiscardedHandles() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final Harness harness = new Harness(broker, new RecordingDispatcher());
        try {
            final long busHandle = harness.handleFor(harness.bus);
            final long firstHandle = harness.handleOf(
                    harness.session.handleOverload(EventBus.class.getName(), "subscribe", busHandle, subscribeArgs(1)));
            final long secondHandle = harness.handleOf(
                    harness.session.handleOverload(EventBus.class.getName(), "subscribe", busHandle, subscribeArgs(2)));

            assertEquals(2, harness.session.liveRegistrationCount());
            assertTrue(broker.hasObserversFor(ScriptEvent.class), "both subscriptions must be live");

            // The guest discarded both returned handles, so CPython finalizes them while the script
            // keeps running: releasing the cross-language handle must not unregister anything.
            harness.handles.releaseMany(OWNER_ID, List.of(firstHandle, secondHandle));
            assertEquals(
                    2,
                    harness.session.liveRegistrationCount(),
                    "handle-table release must stay decoupled from Registration.close()");
            assertTrue(broker.hasObserversFor(ScriptEvent.class), "a discarded handle stays subscribed");

            // Script success, script exception, and script cancellation all close the execution scope.
            harness.session.close();

            assertEquals(0, harness.session.liveRegistrationCount(), "no tracked registration may survive");
            assertFalse(broker.hasObserversFor(ScriptEvent.class), "no live subscription may survive");
        } finally {
            harness.close();
        }
    }

    @Test
    void workerCrashTeardownReleasesRegistrationsThroughTheOwnerBucket() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final Harness harness = new Harness(broker, new RecordingDispatcher());
        try {
            final long busHandle = harness.handleFor(harness.bus);
            harness.session.handleOverload(EventBus.class.getName(), "subscribe", busHandle, subscribeArgs(1));
            assertTrue(broker.hasObserversFor(ScriptEvent.class));

            // A crashed or shutting-down Python worker releases the owner bucket; the session is
            // registered on that bucket, so its remaining registrations must be released with it.
            harness.handles.releaseOwner(OWNER_ID);

            assertEquals(0, harness.session.liveRegistrationCount());
            assertFalse(broker.hasObserversFor(ScriptEvent.class), "crash teardown must not leak a listener");
        } finally {
            harness.close();
        }
    }

    @Test
    void pluginDisableReleasesOnlyEnablePhaseRegistrations() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            final List<String> order = harness.closeOrder;
            final JournalledRegistration initPhase = harness.track(new JournalledRegistration("init", order));
            harness.session.beginEnablePhase();
            final JournalledRegistration firstEnable = harness.track(new JournalledRegistration("enable-1", order));
            final JournalledRegistration secondEnable = harness.track(new JournalledRegistration("enable-2", order));
            assertEquals(3, harness.session.liveRegistrationCount());

            harness.session.closeEnablePhaseRegistrations();

            assertEquals(1, secondEnable.closeCount());
            assertEquals(1, firstEnable.closeCount());
            assertEquals(List.of("enable-2", "enable-1"), order, "enable-phase drain must reverse creation order");
            assertEquals(0, initPhase.closeCount(), "init-phase registrations outlive a disable");
            assertEquals(1, harness.session.liveRegistrationCount());

            // Re-enabling must be able to register again without duplicating the earlier handles.
            order.clear();
            harness.session.beginEnablePhase();
            final JournalledRegistration reEnabled = harness.track(new JournalledRegistration("enable-3", order));
            harness.session.closeEnablePhaseRegistrations();
            assertEquals(1, reEnabled.closeCount());
            assertEquals(0, initPhase.closeCount());
            assertEquals(1, harness.session.liveRegistrationCount());

            // Plugin shutdown, worker crash, and one-shot script exit release the remainder.
            harness.session.close();
            assertEquals(1, initPhase.closeCount());
            assertEquals(0, harness.session.liveRegistrationCount());
            harness.session.close();
            assertEquals(1, initPhase.closeCount(), "closing a closed session must stay a no-op");
        } finally {
            harness.close();
        }
    }

    @Test
    void explicitCloseThroughResolvedMethodUntracksRegistration() throws Exception {
        final RecordingDispatcher dispatcher = new RecordingDispatcher();
        final Harness harness = new Harness(new RecordingGatewayEventBus(), dispatcher);
        try {
            final JournalledRegistration registration =
                    harness.track(new JournalledRegistration("resolved", harness.closeOrder));
            final long handle = harness.handleFor(registration);

            // Production path: the generated table resolves Registration#close to a method id.
            final int closeMethodId = dispatcher.registerMethod(Registration.class.getName(), "close");
            harness.session.handleInvoke(closeMethodId, handle, List.of());

            assertEquals(1, registration.closeCount());
            assertEquals(0, harness.session.liveRegistrationCount(), "an explicitly closed handle is untracked");

            harness.session.close();
            assertEquals(1, registration.closeCount(), "draining a closed handle must not close it twice");
        } finally {
            harness.close();
        }
    }

    @Test
    void explicitCloseThroughAutoCloseableFallbackUntracksRegistration() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            final JournalledRegistration registration =
                    harness.track(new JournalledRegistration("fallback", harness.closeOrder));
            final long handle = harness.handleFor(registration);

            // Version-skew path: an unresolved member falls back to the AutoCloseable branch.
            harness.session.handleOverload(Registration.class.getName(), "close", handle, List.of());

            assertEquals(1, registration.closeCount());
            assertEquals(0, harness.session.liveRegistrationCount());

            harness.session.close();
            assertEquals(1, registration.closeCount());
            assertEquals(List.of("fallback"), harness.closeOrder);
        } finally {
            harness.close();
        }
    }

    @Test
    void registrationExportedWhileClosingIsReleasedInPlace() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            harness.session.close();

            final JournalledRegistration late = new JournalledRegistration("late", harness.closeOrder);
            assertNotNull(harness.session.toWire(late), "the handle envelope is still returned to the guest");
            assertEquals(1, late.closeCount(), "a registration exported after close must be closed at once");
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            harness.close();
        }
    }

    @Test
    void closeReversesCreationOrderAndContainsFailingHandles() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            final List<String> order = harness.closeOrder;
            harness.track(new JournalledRegistration("first", order));
            harness.track(new JournalledRegistration("second", order, true));
            harness.track(new JournalledRegistration("third", order));

            harness.session.close();

            assertEquals(
                    List.of("third", "second", "first"),
                    order,
                    "a failing registration never blocks the remaining handles");
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            harness.close();
        }
    }

    @Test
    void subscribeCustomRegistrationIsTrackedAndReleased() throws Exception {
        final RecordingGatewayEventBus bus = new RecordingGatewayEventBus();
        final Harness harness = new Harness(bus, new RecordingDispatcher());
        try {
            final List<Object> wireArgs =
                    List.of("dev.test.provider", "demo.topic", Map.of("v", "NORMAL"), Map.of("$cb", 7));
            harness.session.handleOverload(
                    EventBus.class.getName(), "subscribeCustom", harness.handleFor(bus), wireArgs);

            assertEquals(1, bus.liveSubscriptions());
            assertEquals(1, harness.session.liveRegistrationCount());

            harness.session.close();

            assertEquals(0, bus.liveSubscriptions(), "a custom-event subscription must not survive the session");
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            harness.close();
        }
    }

    @Test
    void registrationExportedAfterOwnerBucketReleaseIsClosedBeforeThrowing() {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            harness.handles.releaseOwner(OWNER_ID);

            final JournalledRegistration late = new JournalledRegistration("bucket-closed", harness.closeOrder);
            assertThrows(
                    IllegalStateException.class,
                    () -> harness.session.toWire(late),
                    "registering against a released owner bucket must still fail");
            assertEquals(
                    1,
                    late.closeCount(),
                    "a registration exported after owner bucket release must be closed exactly once");
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            harness.close();
        }
    }

    @Test
    void concurrentExportDuringCloseNeverLeavesALiveRegistration() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        final int threadCount = 8;
        final int exportsPerThread = 16;
        final List<JournalledRegistration> exported = new CopyOnWriteArrayList<>();
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch firstExportStarted = new CountDownLatch(1);
        final CountDownLatch exportedAll = new CountDownLatch(threadCount);
        final List<Thread> threads = new CopyOnWriteArrayList<>();
        try {
            for (int thread = 0; thread < threadCount; thread++) {
                final Thread worker = new Thread(
                        () -> {
                            try {
                                start.await();
                                for (int index = 0; index < exportsPerThread; index++) {
                                    final JournalledRegistration registration =
                                            new JournalledRegistration("concurrent", harness.closeOrder);
                                    exported.add(registration);
                                    firstExportStarted.countDown();
                                    harness.session.toWire(registration);
                                }
                            } catch (Exception failure) {
                                throw new IllegalStateException(failure);
                            } finally {
                                exportedAll.countDown();
                            }
                        },
                        "registration-export-" + thread);
                worker.setDaemon(true);
                threads.add(worker);
                worker.start();
            }
            start.countDown();
            firstExportStarted.await();
            harness.session.close();
            exportedAll.await();

            assertEquals(threadCount * exportsPerThread, exported.size());
            for (JournalledRegistration registration : exported) {
                assertEquals(1, registration.closeCount(), "every exported registration must be released exactly once");
            }
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            for (Thread thread : threads) {
                thread.join();
            }
            harness.close();
        }
    }

    private static List<Object> subscribeArgs(final int callbackId) {
        return List.of(Map.of("$cls", ScriptEvent.class.getName()), Map.of("v", "NORMAL"), Map.of("$cb", callbackId));
    }

    /** Event type used to observe broker subscription demand. */
    record ScriptEvent(String name) implements EventBus.TurboismEvent {}

    /** Recording {@link Registration} that journals its close order and can fail on purpose. */
    private static final class JournalledRegistration implements Registration {
        private final String name;
        private final List<String> journal;
        private final boolean failing;
        private final AtomicInteger closes = new AtomicInteger();

        private JournalledRegistration(final String name, final List<String> journal) {
            this(name, journal, false);
        }

        private JournalledRegistration(final String name, final List<String> journal, final boolean failing) {
            this.name = name;
            this.journal = journal;
            this.failing = failing;
        }

        @Override
        public void close() {
            closes.incrementAndGet();
            journal.add(name);
            if (failing) {
                throw new IllegalStateException("close failed: " + name);
            }
        }

        private int closeCount() {
            return closes.get();
        }
    }

    /** {@link RecordingEventBus} that also records programmatic custom-event subscriptions. */
    private static final class RecordingGatewayEventBus extends RecordingEventBus {
        private final List<Object> customSubscriptions = new CopyOnWriteArrayList<>();

        @Override
        public Registration subscribeCustom(
                final String providerId,
                final String eventId,
                final EventPriority priority,
                final Consumer<PluginCustomEvent> listener) {
            final Object token = new Object();
            customSubscriptions.add(token);
            return () -> customSubscriptions.remove(token);
        }

        private int liveSubscriptions() {
            return customSubscriptions.size();
        }
    }

    /** One gateway session bound to a fresh handle bucket, with the lifecycle scope that owns it. */
    private static final class Harness implements AutoCloseable {
        private final DisposableScope scope;
        private final ObjectHandleRegistry handles;
        private final EventBus bus;
        private final PythonSdkGatewaySession session;
        private final List<String> closeOrder = new CopyOnWriteArrayList<>();

        private Harness(final RuntimeEventBroker broker, final RecordingDispatcher dispatcher) {
            this(new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), PermissionChecker.allowAll()), dispatcher);
        }

        private Harness(final EventBus bus, final RecordingDispatcher dispatcher) {
            this.scope = new DisposableScope();
            this.handles = new ObjectHandleRegistry();
            this.handles.openBucket(OWNER_ID, scope);
            this.bus = bus;
            this.session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    FakePluginContext.builder()
                            .eventBus(bus)
                            .permissions(List.of(
                                    permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                                    permission(PermissionIds.TURBOISM_EVENT_PUBLISH),
                                    permission(PermissionIds.TURBOISM_ACTION_REGISTER)))
                            .build(),
                    null,
                    handles,
                    dispatcher,
                    null,
                    (callbackId, rootContextHandleId, wireArgs) -> {},
                    Duration.ofSeconds(5));
        }

        private <T extends Registration> T track(final T registration) throws Exception {
            session.toWire(registration);
            return registration;
        }

        private long handleFor(final Object target) throws Exception {
            return handleOf(session.toWire(target));
        }

        private long handleOf(final Object wireValue) {
            assertTrue(wireValue instanceof Map<?, ?>, "expected a wire handle envelope");
            final Object handleId = ((Map<?, ?>) wireValue).get("$h");
            assertNotNull(handleId, "expected a handle id in the wire envelope");
            return ((Number) handleId).longValue();
        }

        @Override
        public void close() {
            try {
                scope.close();
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
        }
    }

    private static PluginPermission permission(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "test";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }

    /** Minimal dispatch table that resolves only explicitly registered members. */
    private static final class RecordingDispatcher implements SdkDispatchTable {
        private final Map<String, Integer> idsByKey = new LinkedHashMap<>();
        private final Map<Integer, String> memberById = new LinkedHashMap<>();
        private int nextId = 1;

        private int registerMethod(final String owner, final String member) {
            final String key = owner + "#" + member;
            final Integer existing = idsByKey.get(key);
            if (existing != null) {
                return existing;
            }
            final int assigned = nextId++;
            idsByKey.put(key, assigned);
            memberById.put(assigned, member);
            return assigned;
        }

        @Override
        public Object invoke(
                final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
            if ("close".equals(memberName(methodId)) && receiver instanceof Registration registration) {
                registration.close();
            }
            return null;
        }

        @Override
        public boolean requiresUiThread(final int methodId) {
            return false;
        }

        @Override
        public boolean isReadOnly(final int methodId) {
            return true;
        }

        @Override
        public String memberName(final int methodId) {
            return memberById.getOrDefault(methodId, "");
        }

        @Override
        public int resolveMethodId(
                final String ownerBinaryName,
                final String memberName,
                final Object[] args,
                final SdkValueBridge bridge) {
            final Integer existing = idsByKey.get(ownerBinaryName + "#" + memberName);
            return existing != null ? existing : -1;
        }

        @Override
        public Object tryEncodeRecord(final Object value, final SdkValueBridge bridge) {
            return null;
        }

        @Override
        public Object decodeValueType(
                final String binaryTypeName, final Object wirePayload, final SdkValueBridge bridge) {
            return wirePayload;
        }

        @Override
        public Class<?> resolveSdkClass(final String binaryName) {
            try {
                return Class.forName(binaryName);
            } catch (ClassNotFoundException missing) {
                throw new IllegalArgumentException("Unknown SDK class: " + binaryName, missing);
            }
        }
    }
}
