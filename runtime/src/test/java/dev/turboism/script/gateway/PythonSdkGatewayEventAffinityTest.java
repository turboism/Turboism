package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.test.plugin.FakePluginContext;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link PythonSdkGatewaySession#handleOverload} dispatches all {@link EventBus#subscribe}
 * and {@link EventBus#subscribeCustom} overloads by inspecting the {@code $e} wire enum tag, and
 * rejects {@link EventThreadAffinity#UI} fail-fast with {@link UnsupportedOperationException}.
 */
final class PythonSdkGatewayEventAffinityTest {

    private static final String OWNER_ID = "exec:event-affinity";
    private static final String PLUGIN_ID = "dev.test.event-affinity";

    private record SampleEvent(String label) implements EventBus.TurboismEvent {}

    @Test
    void subscribeOverloadsDistinguishPriorityVsAffinityAndRejectUiFailFast() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final List<Integer> invokedCallbacks = new CopyOnWriteArrayList<>();
        try (Harness harness = new Harness(broker, (cbId, ctxH, wireArgs) -> invokedCallbacks.add(cbId))) {
            final long busHandle = harness.handleFor(harness.bus);
            final Map<String, Object> clsRef = Map.of("$cls", SampleEvent.class.getName());

            // 2-arg: subscribe(Class, Consumer) -> ASYNC
            harness.session.handleOverload(EventBus.class.getName(), "subscribe", busHandle, List.of(clsRef, cb(1)));

            // 3-arg: subscribe(Class, EventPriority, Consumer) -> ASYNC with priority
            harness.session.handleOverload(
                    EventBus.class.getName(),
                    "subscribe",
                    busHandle,
                    List.of(clsRef, enumWire(EventPriority.class, "HIGH"), cb(2)));

            // 3-arg: subscribe(Class, EventThreadAffinity.ASYNC, Consumer) -> ASYNC
            harness.session.handleOverload(
                    EventBus.class.getName(),
                    "subscribe",
                    busHandle,
                    List.of(clsRef, enumWire(EventThreadAffinity.class, "ASYNC"), cb(3)));

            // 4-arg: subscribe(Class, EventPriority, EventThreadAffinity.ASYNC, Consumer) -> ASYNC with priority
            harness.session.handleOverload(
                    EventBus.class.getName(),
                    "subscribe",
                    busHandle,
                    List.of(
                            clsRef,
                            enumWire(EventPriority.class, "HIGHEST"),
                            enumWire(EventThreadAffinity.class, "ASYNC"),
                            cb(4)));

            // 3-arg: subscribe(Class, EventThreadAffinity.UI, Consumer) -> UnsupportedOperationException
            final UnsupportedOperationException uiThreeArg = assertThrows(
                    UnsupportedOperationException.class,
                    () -> harness.session.handleOverload(
                            EventBus.class.getName(),
                            "subscribe",
                            busHandle,
                            List.of(clsRef, enumWire(EventThreadAffinity.class, "UI"), cb(5))));
            assertTrue(uiThreeArg.getMessage().contains("UI thread affinity"));

            // 4-arg: subscribe(Class, EventPriority, EventThreadAffinity.UI, Consumer) -> UnsupportedOperationException
            final UnsupportedOperationException uiFourArg = assertThrows(
                    UnsupportedOperationException.class,
                    () -> harness.session.handleOverload(
                            EventBus.class.getName(),
                            "subscribe",
                            busHandle,
                            List.of(
                                    clsRef,
                                    enumWire(EventPriority.class, "LOW"),
                                    enumWire(EventThreadAffinity.class, "UI"),
                                    cb(6))));
            assertTrue(uiFourArg.getMessage().contains("UI thread affinity"));

            assertEquals(4, harness.session.liveRegistrationCount(), "rejected UI calls must not leak registrations");

            harness.owner.activate();
            broker.publishRuntime(new SampleEvent("hello"));

            // Expected priority order: HIGHEST (4), HIGH (2), NORMAL (1), NORMAL (3)
            assertEquals(List.of(4, 2, 1, 3), new ArrayList<>(invokedCallbacks));
        }
    }

    @Test
    void subscribeCustomOverloadsDistinguishPriorityVsAffinityAndRejectUiFailFast() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final String provider = "dev.example.provider";
        final String eventId = "topic.ping";
        final dev.turboism.sdk.plugin.PluginDescriptor providerDesc =
                new dev.turboism.core.descriptor.CorePluginDescriptor(
                        provider,
                        provider,
                        "1.0.0",
                        "",
                        List.of("dev.example.Provider"),
                        "[0.67.0,1.0.0)",
                        List.of(new dev.turboism.core.descriptor.CorePluginDescriptor.CoreAuthor(
                                "Test", java.util.Optional.empty())),
                        "",
                        java.util.Optional.empty(),
                        List.of(),
                        new dev.turboism.core.descriptor.CorePluginDescriptor.CoreI18n("test.messages", List.of()),
                        List.of(),
                        List.of(),
                        List.of(),
                        new dev.turboism.core.descriptor.CorePluginDescriptor.CoreEnvironment(false, "none"),
                        java.util.Optional.empty(),
                        List.of(),
                        List.of(new dev.turboism.core.descriptor.CorePluginDescriptor.CoreEventExport(
                                eventId, "1.0.0", PluginCustomEvent.class.getName())),
                        List.of(),
                        List.of(),
                        false);
        final dev.turboism.sdk.plugin.PluginDescriptor consumerDesc =
                new dev.turboism.core.descriptor.CorePluginDescriptor(
                        PLUGIN_ID,
                        PLUGIN_ID,
                        "1.0.0",
                        "",
                        List.of("dev.example.Consumer"),
                        "[0.67.0,1.0.0)",
                        List.of(new dev.turboism.core.descriptor.CorePluginDescriptor.CoreAuthor(
                                "Test", java.util.Optional.empty())),
                        "",
                        java.util.Optional.empty(),
                        List.of(),
                        new dev.turboism.core.descriptor.CorePluginDescriptor.CoreI18n("test.messages", List.of()),
                        List.of(new dev.turboism.core.descriptor.CorePluginDescriptor.CoreDependencyRef(
                                provider, "required", "[1.0.0,2.0.0)", "after", java.util.Optional.empty())),
                        List.of(),
                        List.of(),
                        new dev.turboism.core.descriptor.CorePluginDescriptor.CoreEnvironment(false, "none"),
                        java.util.Optional.empty(),
                        List.of(),
                        List.of(),
                        List.of(new dev.turboism.core.descriptor.CorePluginDescriptor.CoreEventImport(
                                provider, eventId, "[1.0.0,2.0.0)", PluginCustomEvent.class.getName(), true)),
                        List.of(),
                        false);
        broker.preflight(providerDesc);
        broker.preflight(consumerDesc);
        final RuntimeEventBroker.Owner providerOwner = broker.admit(providerDesc);
        providerOwner.activate();
        final EventBus providerBus = new PluginEventBus(broker, providerOwner.key(), PermissionChecker.allowAll());

        final List<Integer> invokedCallbacks = new CopyOnWriteArrayList<>();
        try (Harness harness =
                new Harness(broker, consumerDesc, (cbId, ctxH, wireArgs) -> invokedCallbacks.add(cbId))) {
            final long busHandle = harness.handleFor(harness.bus);

            // 3-arg: subscribeCustom(provider, eventId, Consumer)
            harness.session.handleOverload(
                    EventBus.class.getName(), "subscribeCustom", busHandle, List.of(provider, eventId, cb(10)));

            // 4-arg: subscribeCustom(provider, eventId, EventPriority.HIGH, Consumer)
            harness.session.handleOverload(
                    EventBus.class.getName(),
                    "subscribeCustom",
                    busHandle,
                    List.of(provider, eventId, enumWire(EventPriority.class, "HIGH"), cb(11)));

            // 4-arg: subscribeCustom(provider, eventId, EventThreadAffinity.ASYNC, Consumer)
            harness.session.handleOverload(
                    EventBus.class.getName(),
                    "subscribeCustom",
                    busHandle,
                    List.of(provider, eventId, enumWire(EventThreadAffinity.class, "ASYNC"), cb(12)));

            // 5-arg: subscribeCustom(provider, eventId, EventPriority.HIGHEST, EventThreadAffinity.ASYNC, Consumer)
            harness.session.handleOverload(
                    EventBus.class.getName(),
                    "subscribeCustom",
                    busHandle,
                    List.of(
                            provider,
                            eventId,
                            enumWire(EventPriority.class, "HIGHEST"),
                            enumWire(EventThreadAffinity.class, "ASYNC"),
                            cb(13)));

            // 4-arg: subscribeCustom(provider, eventId, EventThreadAffinity.UI, Consumer) -> fail-fast
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> harness.session.handleOverload(
                            EventBus.class.getName(),
                            "subscribeCustom",
                            busHandle,
                            List.of(provider, eventId, enumWire(EventThreadAffinity.class, "UI"), cb(14))));

            // 5-arg: subscribeCustom(provider, eventId, EventPriority.LOW, EventThreadAffinity.UI, Consumer) ->
            // fail-fast
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> harness.session.handleOverload(
                            EventBus.class.getName(),
                            "subscribeCustom",
                            busHandle,
                            List.of(
                                    provider,
                                    eventId,
                                    enumWire(EventPriority.class, "LOW"),
                                    enumWire(EventThreadAffinity.class, "UI"),
                                    cb(15))));

            assertEquals(4, harness.session.liveRegistrationCount());

            harness.owner.activate();
            providerBus.publishCustom(eventId, Map.of("k", "v"));

            assertEquals(List.of(13, 11, 10, 12), new ArrayList<>(invokedCallbacks));

            harness.session.close();
            assertEquals(0, harness.session.liveRegistrationCount());
            assertFalse(broker.hasObserversFor(PluginCustomEvent.class));
        }
    }

    private static Map<String, Object> cb(final int id) {
        return Map.of("$cb", id);
    }

    private static Map<String, Object> enumWire(final Class<? extends Enum<?>> enumClass, final String name) {
        return Map.of("$e", enumClass.getName(), "v", name);
    }

    private static final class Harness implements AutoCloseable {
        private final DisposableScope scope;
        private final ObjectHandleRegistry handles;
        private final RuntimeEventBroker.Owner owner;
        private final EventBus bus;
        private final PythonSdkGatewaySession session;

        private Harness(final RuntimeEventBroker broker, final PythonSdkGatewaySession.CallbackSender callbackSender) {
            this(broker, broker.admit(PLUGIN_ID), callbackSender);
        }

        private Harness(
                final RuntimeEventBroker broker,
                final dev.turboism.sdk.plugin.PluginDescriptor descriptor,
                final PythonSdkGatewaySession.CallbackSender callbackSender) {
            this(broker, broker.admit(descriptor), callbackSender);
        }

        private Harness(
                final RuntimeEventBroker broker,
                final RuntimeEventBroker.Owner owner,
                final PythonSdkGatewaySession.CallbackSender callbackSender) {
            this.scope = new DisposableScope();
            this.handles = new ObjectHandleRegistry();
            this.handles.openBucket(OWNER_ID, scope);
            this.owner = owner;
            this.bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            this.session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    FakePluginContext.builder()
                            .eventBus(bus)
                            .permissions(List.of(
                                    permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                                    permission(PermissionIds.TURBOISM_EVENT_PUBLISH)))
                            .build(),
                    null,
                    handles,
                    new SdkDispatchTable() {
                        @Override
                        public String tableHash() {
                            return "test";
                        }

                        @Override
                        public Object invoke(
                                final int methodId,
                                final Object receiver,
                                final Object[] args,
                                final SdkValueBridge bridge) {
                            throw new UnsupportedOperationException("No resolved method for " + methodId);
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
                            return "";
                        }

                        @Override
                        public int resolveMethodId(
                                final String ownerBinaryName,
                                final String memberName,
                                final Object[] args,
                                final SdkValueBridge bridge) {
                            return -1;
                        }

                        @Override
                        public Object tryEncodeRecord(final Object value, final SdkValueBridge bridge) {
                            return null;
                        }

                        @Override
                        @SuppressWarnings({"unchecked", "rawtypes"})
                        public Object decodeValueType(
                                final String binaryTypeName, final Object wirePayload, final SdkValueBridge bridge) {
                            final Class<?> cls = resolveSdkClass(binaryTypeName);
                            if (cls.isEnum() && wirePayload instanceof String name) {
                                return Enum.valueOf((Class<Enum>) cls, name);
                            }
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
                    },
                    null,
                    callbackSender,
                    Duration.ofSeconds(5));
        }

        private long handleFor(final Object target) throws Exception {
            final Object wire = session.toWire(target);
            assertTrue(wire instanceof Map<?, ?>);
            return ((Number) ((Map<?, ?>) wire).get("$h")).longValue();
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
                return "global";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }
}
