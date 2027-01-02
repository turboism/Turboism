package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ParameterHookRegistryTest {

    @Test
    void discoversOrderedCubismEntrypointsAndRemovesThemOnPluginClose() {
        final List<String> events = new ArrayList<>();
        final ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
        final ParameterHookRegistry registry = new ParameterHookRegistry(coordinator);
        final PluginDescriptor descriptor = descriptor("plugin-a");
        final List<CubismPlugin> entrypoints =
                List.of(new NamedPlugin("first", events), new NamedPlugin("second", events));

        registry.register(descriptor, entrypoints, logger(), new DisposableScope());
        final MutableParameter parameter = new MutableParameter();
        coordinator.setValue(parameter, 1.0F, value -> parameter.value = value);
        coordinator.awaitIdle();
        assertEquals(List.of("first:on", "first:after", "second:on", "second:after"), events);

        events.clear();
        registry.unregister(descriptor.id());
        coordinator.setValue(parameter, 2.0F, value -> parameter.value = value);
        coordinator.awaitIdle();
        assertEquals(List.of(), events);
    }

    @Test
    void scopedRegistryCleanupCannotRemoveReplacementGeneration() throws Exception {
        final List<String> events = new ArrayList<>();
        final ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
        final ParameterHookRegistry registry = new ParameterHookRegistry(coordinator);
        final PluginDescriptor descriptor = descriptor("plugin-a");
        final DisposableScope firstScope = new DisposableScope();
        final DisposableScope replacementScope = new DisposableScope();
        try {
            registry.register(descriptor, List.of(new NamedPlugin("old", events)), logger(), firstScope);
            registry.register(descriptor, List.of(new NamedPlugin("new", events)), logger(), replacementScope);
            firstScope.close();

            final MutableParameter parameter = new MutableParameter();
            coordinator.setValue(parameter, 1.0F, value -> parameter.value = value);
            coordinator.awaitIdle();
            assertEquals(List.of("new:on", "new:after"), events);

            events.clear();
            replacementScope.close();
            coordinator.setValue(parameter, 2.0F, value -> parameter.value = value);
            coordinator.awaitIdle();
            assertEquals(List.of(), events);
        } finally {
            firstScope.close();
            replacementScope.close();
            coordinator.close();
        }
    }

    @Test
    void derivesHookPermissionsFromThePluginDescriptor() {
        final List<String> events = new ArrayList<>();
        final ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
        final ParameterHookRegistry registry = new ParameterHookRegistry(coordinator);
        registry.register(
                descriptor("observe-only", List.of(Stubs.permissionRef(ParameterHookRegistry.OBSERVE_PERMISSION))),
                List.of(new CubismPlugin() {
                    @Override
                    public float beforeSetParameterValue(final Parameter parameter, final float value) {
                        return value * 0.5F;
                    }

                    @Override
                    public void afterSetParameterValue(final Parameter parameter, final float value) {
                        events.add("after:" + value);
                    }
                }),
                logger(),
                new DisposableScope());
        final MutableParameter parameter = new MutableParameter();

        coordinator.setValue(parameter, 4.0F, value -> parameter.value = value);
        coordinator.awaitIdle();

        assertEquals(4.0F, parameter.value);
        assertEquals(List.of("after:4.0"), events);
    }

    @Test
    void brokerRegistrationRejectsDuplicateOwnerWithoutDisturbingOriginal() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
                DisposableScope scope = new DisposableScope()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final ParameterHookRegistry registry = new ParameterHookRegistry(coordinator);
            final RuntimeEventBroker.Owner owner = broker.admit("plugin-dup");
            final List<String> events = new CopyOnWriteArrayList<>();
            final CountDownLatch delivered = new CountDownLatch(2);
            final PluginDescriptor descriptor = descriptor("plugin-dup");

            registry.register(
                    descriptor,
                    List.of(new LatchPlugin("first", events, delivered)),
                    logger(),
                    scope,
                    broker,
                    owner.key());
            final IllegalStateException failure = assertThrows(
                    IllegalStateException.class,
                    () -> registry.register(
                            descriptor,
                            List.of(new LatchPlugin("duplicate", events, new CountDownLatch(2))),
                            logger(),
                            scope,
                            broker,
                            owner.key()));
            assertEquals("Parameter hook adapters already registered for " + owner.key(), failure.getMessage());

            owner.activate();
            final MutableParameter parameter = new MutableParameter();
            coordinator.setValue(parameter, 0.5F, value -> parameter.value = value);
            assertTrue(delivered.await(1, TimeUnit.SECONDS));
            assertEquals(List.of("first:on", "first:after"), events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void closedScopeRollsBackCompatibilityAndBrokerRegistrations() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (ParameterLifecycleCoordinator compatCoordinator = new ParameterLifecycleCoordinator();
                ParameterLifecycleCoordinator brokerCoordinator = new ParameterLifecycleCoordinator();
                DisposableScope openScope = new DisposableScope()) {
            final ParameterHookRegistry compatRegistry = new ParameterHookRegistry(compatCoordinator);
            final DisposableScope closedScope = new DisposableScope();
            closedScope.close();
            final List<String> compatEvents = new ArrayList<>();
            final PluginDescriptor descriptor = descriptor("plugin-closed");

            assertThrows(
                    IllegalStateException.class,
                    () -> compatRegistry.register(
                            descriptor, List.of(new NamedPlugin("closed", compatEvents)), logger(), closedScope));
            final MutableParameter compatParameter = new MutableParameter();
            compatCoordinator.setValue(compatParameter, 0.75F, value -> compatParameter.value = value);
            compatCoordinator.awaitIdle();
            assertEquals(List.of(), compatEvents);

            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            brokerCoordinator.attachEventBroker(broker);
            final ParameterHookRegistry brokerRegistry = new ParameterHookRegistry(brokerCoordinator);
            final RuntimeEventBroker.Owner owner = broker.admit("plugin-closed");
            final List<String> brokerEvents = new CopyOnWriteArrayList<>();

            assertThrows(
                    IllegalStateException.class,
                    () -> brokerRegistry.register(
                            descriptor,
                            List.of(new NamedPlugin("closed", brokerEvents)),
                            logger(),
                            closedScope,
                            broker,
                            owner.key()));

            final CountDownLatch delivered = new CountDownLatch(2);
            brokerRegistry.register(
                    descriptor,
                    List.of(new LatchPlugin("recovered", brokerEvents, delivered)),
                    logger(),
                    openScope,
                    broker,
                    owner.key());
            owner.activate();
            final MutableParameter brokerParameter = new MutableParameter();
            brokerCoordinator.setValue(brokerParameter, 0.5F, value -> brokerParameter.value = value);
            assertTrue(delivered.await(1, TimeUnit.SECONDS));
            assertEquals(List.of("recovered:on", "recovered:after"), brokerEvents);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void brokerAdaptersLogFailuresWithParameterLabelAndUnregisterCleanly() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
                DisposableScope firstScope = new DisposableScope();
                DisposableScope secondScope = new DisposableScope()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final ParameterHookRegistry registry = new ParameterHookRegistry(coordinator);
            final PluginDescriptor descriptor = descriptor("plugin-broker");

            final List<String> errors = new CopyOnWriteArrayList<>();
            final RuntimeEventBroker.Owner firstOwner = broker.admit("plugin-broker");
            final List<String> firstEvents = new CopyOnWriteArrayList<>();
            final CountDownLatch firstDelivered = new CountDownLatch(2);
            registry.register(
                    descriptor,
                    List.of(new CubismPlugin() {
                        @Override
                        public float beforeSetParameterValue(final Parameter parameter, final float value) {
                            throw new IllegalArgumentException("boom");
                        }

                        @Override
                        public void onParameterValueChanged(
                                final Parameter parameter, final float oldValue, final float newValue) {
                            firstEvents.add("on:" + newValue);
                            firstDelivered.countDown();
                        }

                        @Override
                        public void afterSetParameterValue(final Parameter parameter, final float value) {
                            firstEvents.add("after:" + value);
                            firstDelivered.countDown();
                        }
                    }),
                    recordingLogger(errors),
                    firstScope,
                    broker,
                    firstOwner.key());
            firstOwner.activate();

            final MutableParameter parameter = new MutableParameter();
            coordinator.setValue(parameter, 0.5F, value -> parameter.value = value);
            assertTrue(firstDelivered.await(1, TimeUnit.SECONDS));
            assertEquals(List.of("Cubism parameter lifecycle hook failed safely: beforeSetParameterValue"), errors);
            assertEquals(List.of("on:0.5", "after:0.5"), firstEvents);

            firstEvents.clear();
            errors.clear();
            registry.unregister(firstOwner.key());
            coordinator.setValue(parameter, 0.25F, value -> parameter.value = value);
            coordinator.awaitIdle();
            assertEquals(List.of(), errors);
            assertEquals(List.of(), firstEvents);

            final RuntimeEventBroker.Owner secondOwner = broker.admit("plugin-broker");
            final List<String> secondEvents = new CopyOnWriteArrayList<>();
            final CountDownLatch secondDelivered = new CountDownLatch(2);
            registry.register(
                    descriptor,
                    List.of(new LatchPlugin("second", secondEvents, secondDelivered)),
                    logger(),
                    secondScope,
                    broker,
                    secondOwner.key());
            secondOwner.activate();

            coordinator.setValue(parameter, 0.8F, value -> parameter.value = value);
            assertTrue(secondDelivered.await(1, TimeUnit.SECONDS));
            assertEquals(List.of("second:on", "second:after"), secondEvents);

            secondEvents.clear();
            registry.unregister("plugin-broker");
            coordinator.setValue(parameter, 0.9F, value -> parameter.value = value);
            coordinator.awaitIdle();
            assertEquals(List.of(), secondEvents);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void brokerRegistrationPreservesEntrypointOrdinalAcrossMixedNonTargetPlugins() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
                DisposableScope scope = new DisposableScope()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final ParameterHookRegistry registry = new ParameterHookRegistry(coordinator);
            final RuntimeEventBroker.Owner owner = broker.admit("plugin-mixed");
            final List<String> order = new CopyOnWriteArrayList<>();

            final TurboismPlugin nonTargetFirst = new TurboismPlugin() {};
            final CubismPlugin firstHook = new CubismPlugin() {
                @Override
                public float beforeSetParameterValue(final Parameter parameter, final float value) {
                    order.add("first");
                    return value + 1.0F;
                }
            };
            final TurboismPlugin nonTargetMiddle = new TurboismPlugin() {};
            final CubismPlugin secondHook = new CubismPlugin() {
                @Override
                public float beforeSetParameterValue(final Parameter parameter, final float value) {
                    order.add("second");
                    return value * 2.0F;
                }
            };

            registry.register(
                    descriptor("plugin-mixed"),
                    List.of(nonTargetFirst, firstHook, nonTargetMiddle, secondHook),
                    logger(),
                    scope,
                    broker,
                    owner.key());
            broker.subscribeAdapter(owner.key(), ParameterValueEvent.Before.class, 2, 0, event -> {
                order.add("middle-probe");
                event.setValue(event.value() + 10.0F);
            });
            owner.activate();

            final MutableParameter parameter = new MutableParameter();
            coordinator.setValue(parameter, 1.0F, value -> parameter.value = value);
            coordinator.awaitIdle();

            assertEquals(List.of("first", "middle-probe", "second"), order);
            assertEquals(24.0F, parameter.value);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void brokerRegistrationEnforcesObserveOnlyAndInterceptOnlyPermissions() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
                DisposableScope observeScope = new DisposableScope();
                DisposableScope interceptScope = new DisposableScope()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final ParameterHookRegistry registry = new ParameterHookRegistry(coordinator);

            final RuntimeEventBroker.Owner observeOwner = broker.admit("plugin-observe-only");
            final List<String> observeEvents = new CopyOnWriteArrayList<>();
            final CountDownLatch observeDelivered = new CountDownLatch(2);
            registry.register(
                    descriptor(
                            "plugin-observe-only",
                            List.of(Stubs.permissionRef(ParameterHookRegistry.OBSERVE_PERMISSION))),
                    List.of(new CubismPlugin() {
                        @Override
                        public float beforeSetParameterValue(final Parameter parameter, final float value) {
                            observeEvents.add("before");
                            return value * 0.5F;
                        }

                        @Override
                        public void onParameterValueChanged(
                                final Parameter parameter, final float oldValue, final float newValue) {
                            observeEvents.add("on:" + newValue);
                            observeDelivered.countDown();
                        }

                        @Override
                        public void afterSetParameterValue(final Parameter parameter, final float value) {
                            observeEvents.add("after:" + value);
                            observeDelivered.countDown();
                        }
                    }),
                    logger(),
                    observeScope,
                    broker,
                    observeOwner.key());
            observeOwner.activate();

            final MutableParameter observeParameter = new MutableParameter();
            coordinator.setValue(observeParameter, 4.0F, value -> observeParameter.value = value);
            assertTrue(observeDelivered.await(1, TimeUnit.SECONDS));
            assertEquals(4.0F, observeParameter.value);
            assertEquals(List.of("on:4.0", "after:4.0"), observeEvents);
            registry.unregister(observeOwner.key());

            final RuntimeEventBroker.Owner interceptOwner = broker.admit("plugin-intercept-only");
            final List<String> interceptEvents = new CopyOnWriteArrayList<>();
            registry.register(
                    descriptor(
                            "plugin-intercept-only",
                            List.of(Stubs.permissionRef(ParameterHookRegistry.INTERCEPT_PERMISSION))),
                    List.of(new CubismPlugin() {
                        @Override
                        public float beforeSetParameterValue(final Parameter parameter, final float value) {
                            interceptEvents.add("before:" + value);
                            return value * 0.5F;
                        }

                        @Override
                        public void onParameterValueChanged(
                                final Parameter parameter, final float oldValue, final float newValue) {
                            interceptEvents.add("on:" + newValue);
                        }

                        @Override
                        public void afterSetParameterValue(final Parameter parameter, final float value) {
                            interceptEvents.add("after:" + value);
                        }
                    }),
                    logger(),
                    interceptScope,
                    broker,
                    interceptOwner.key());
            interceptOwner.activate();

            final MutableParameter interceptParameter = new MutableParameter();
            coordinator.setValue(interceptParameter, 4.0F, value -> interceptParameter.value = value);
            coordinator.awaitIdle();
            assertEquals(2.0F, interceptParameter.value);
            assertEquals(List.of("before:4.0"), interceptEvents);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void brokerRegistrationSkipsLegacyHooksWhenEntrypointSubscribesToSameEvent() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final ParameterHookRegistry registry = new ParameterHookRegistry(coordinator);
            final RuntimeEventBroker.Owner owner = broker.admit("plugin-dedupe");
            final List<String> events = new CopyOnWriteArrayList<>();
            final CountDownLatch delivered = new CountDownLatch(1);

            registry.register(
                    descriptor("plugin-dedupe"),
                    List.of(new CubismPlugin() {
                        @SubscribeEvent
                        public void onBeforeEvent(final ParameterValueEvent.Before event) {}

                        @SubscribeEvent
                        public void onChangedEvent(final ParameterValueEvent.On event) {}

                        @Override
                        public float beforeSetParameterValue(final Parameter parameter, final float value) {
                            events.add("legacy-before");
                            return value * 0.25F;
                        }

                        @Override
                        public void onParameterValueChanged(
                                final Parameter parameter, final float oldValue, final float newValue) {
                            events.add("legacy-on");
                        }

                        @Override
                        public void afterSetParameterValue(final Parameter parameter, final float value) {
                            events.add("legacy-after:" + value);
                            delivered.countDown();
                        }
                    }),
                    logger(),
                    null,
                    broker,
                    owner.key());
            owner.activate();

            final MutableParameter parameter = new MutableParameter();
            coordinator.setValue(parameter, 4.0F, value -> parameter.value = value);
            assertTrue(delivered.await(1, TimeUnit.SECONDS));
            coordinator.awaitIdle();
            assertEquals(4.0F, parameter.value);
            assertEquals(List.of("legacy-after:4.0"), events);
            registry.unregister(owner.key());
        } finally {
            scheduler.shutdown();
        }
    }

    private record LatchPlugin(String name, List<String> events, CountDownLatch latch) implements CubismPlugin {
        @Override
        public void onParameterValueChanged(final Parameter parameter, final float oldValue, final float newValue) {
            events.add(name + ":on");
            latch.countDown();
        }

        @Override
        public void afterSetParameterValue(final Parameter parameter, final float value) {
            events.add(name + ":after");
            latch.countDown();
        }
    }

    private static PluginLogger recordingLogger(final List<String> errors) {
        return new PluginLogger() {
            @Override
            public void debug(final String message) {}

            @Override
            public void info(final String message) {}

            @Override
            public void warn(final String message) {}

            @Override
            public void error(final String message) {
                errors.add(message);
            }

            @Override
            public void error(final String message, final Throwable throwable) {
                errors.add(message);
            }
        };
    }

    private record NamedPlugin(String name, List<String> events) implements CubismPlugin {
        @Override
        public void onParameterValueChanged(final Parameter parameter, final float oldValue, final float newValue) {
            events.add(name + ":on");
        }

        @Override
        public void afterSetParameterValue(final Parameter parameter, final float value) {
            events.add(name + ":after");
        }
    }

    private static final class MutableParameter implements Parameter {
        private float value;

        @Override
        public dev.turboism.sdk.cubism.id.ParameterId id() {
            return new dev.turboism.sdk.cubism.id.ParameterId("ParamA");
        }

        @Override
        public float getValue() {
            return value;
        }

        @Override
        public float getMinimumValue() {
            return -1.0F;
        }

        @Override
        public float getMaximumValue() {
            return 1.0F;
        }

        @Override
        public float getDefaultValue() {
            return 0.0F;
        }

        @Override
        public void setValue(final float value) {
            this.value = value;
        }
    }

    private static PluginDescriptor descriptor(final String id) {
        return descriptor(
                id,
                List.of(
                        Stubs.permissionRef(ParameterHookRegistry.INTERCEPT_PERMISSION),
                        Stubs.permissionRef(ParameterHookRegistry.OBSERVE_PERMISSION)));
    }

    private static PluginDescriptor descriptor(
            final String id, final List<PluginDescriptor.PermissionRef> permissions) {
        return Stubs.pluginDescriptor(id, permissions);
    }

    private static PluginLogger logger() {
        return Stubs.noopLogger();
    }
}
