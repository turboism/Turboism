package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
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

class PartHookRegistryTest {

    @Test
    void discoversOrderedCubismEntrypointsAndRemovesThemOnPluginClose() {
        final List<String> events = new ArrayList<>();
        final PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator();
        final PartHookRegistry registry = new PartHookRegistry(coordinator);
        final PluginDescriptor descriptor = descriptor("plugin-a");
        final List<CubismPlugin> entrypoints =
                List.of(new NamedPlugin("first", events), new NamedPlugin("second", events));

        registry.register(descriptor, entrypoints, logger(), new DisposableScope());
        final MutablePart part = new MutablePart();
        coordinator.setOpacity(part, 0.5F, value -> part.opacity = value);
        coordinator.awaitIdle();
        assertEquals(List.of("first:on", "first:after", "second:on", "second:after"), events);

        events.clear();
        registry.unregister(descriptor.id());
        coordinator.setOpacity(part, 0.25F, value -> part.opacity = value);
        coordinator.awaitIdle();
        assertEquals(List.of(), events);
    }

    @Test
    void derivesHookPermissionsFromThePluginDescriptor() {
        final List<String> events = new ArrayList<>();
        final PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator();
        final PartHookRegistry registry = new PartHookRegistry(coordinator);
        registry.register(
                descriptor("observe-only", List.of(Stubs.permissionRef(PartHookRegistry.OBSERVE_PERMISSION))),
                List.of(new CubismPlugin() {
                    @Override
                    public float beforeSetPartOpacity(final Part part, final float opacity) {
                        return opacity * 0.5F;
                    }

                    @Override
                    public void afterSetPartOpacity(final Part part, final float opacity) {
                        events.add("after:" + opacity);
                    }
                }),
                logger(),
                new DisposableScope());
        final MutablePart part = new MutablePart();

        coordinator.setOpacity(part, 0.5F, value -> part.opacity = value);
        coordinator.awaitIdle();

        assertEquals(0.5F, part.opacity);
        assertEquals(List.of("after:0.5"), events);
    }

    @Test
    void brokerRegistrationRejectsDuplicateOwnerWithoutDisturbingOriginal() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator();
                DisposableScope scope = new DisposableScope()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final PartHookRegistry registry = new PartHookRegistry(coordinator);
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
            assertEquals("Part hook adapters already registered for " + owner.key(), failure.getMessage());

            owner.activate();
            final MutablePart part = new MutablePart();
            coordinator.setOpacity(part, 0.5F, value -> part.opacity = value);
            assertTrue(delivered.await(1, TimeUnit.SECONDS));
            assertEquals(List.of("first:on", "first:after"), events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void closedScopeRollsBackCompatibilityAndBrokerRegistrations() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (PartLifecycleCoordinator compatCoordinator = new PartLifecycleCoordinator();
                PartLifecycleCoordinator brokerCoordinator = new PartLifecycleCoordinator();
                DisposableScope openScope = new DisposableScope()) {
            final PartHookRegistry compatRegistry = new PartHookRegistry(compatCoordinator);
            final DisposableScope closedScope = new DisposableScope();
            closedScope.close();
            final List<String> compatEvents = new ArrayList<>();
            final PluginDescriptor descriptor = descriptor("plugin-closed");

            assertThrows(
                    IllegalStateException.class,
                    () -> compatRegistry.register(
                            descriptor, List.of(new NamedPlugin("closed", compatEvents)), logger(), closedScope));
            final MutablePart compatPart = new MutablePart();
            compatCoordinator.setOpacity(compatPart, 0.5F, value -> compatPart.opacity = value);
            compatCoordinator.awaitIdle();
            assertEquals(List.of(), compatEvents);

            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            brokerCoordinator.attachEventBroker(broker);
            final PartHookRegistry brokerRegistry = new PartHookRegistry(brokerCoordinator);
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
            final MutablePart brokerPart = new MutablePart();
            brokerCoordinator.setOpacity(brokerPart, 0.5F, value -> brokerPart.opacity = value);
            assertTrue(delivered.await(1, TimeUnit.SECONDS));
            assertEquals(List.of("recovered:on", "recovered:after"), brokerEvents);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void brokerAdaptersDeliverOpacityAndNameEventsLogFailuresWithPartLabelAndUnregisterCleanly() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator();
                DisposableScope firstScope = new DisposableScope();
                DisposableScope secondScope = new DisposableScope()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final PartHookRegistry registry = new PartHookRegistry(coordinator);
            final PluginDescriptor descriptor = descriptor("plugin-broker");

            final List<String> errors = new CopyOnWriteArrayList<>();
            final RuntimeEventBroker.Owner firstOwner = broker.admit("plugin-broker");
            final List<String> firstEvents = new CopyOnWriteArrayList<>();
            final CountDownLatch firstDelivered = new CountDownLatch(8);
            registry.register(
                    descriptor,
                    List.of(new CubismPlugin() {
                        @Override
                        public float beforeSetPartOpacity(final Part part, final float opacity) {
                            throw new IllegalArgumentException("boom");
                        }

                        @Override
                        public void onPartOpacityChanged(
                                final Part part, final float oldOpacity, final float newOpacity) {
                            firstEvents.add("opacity:on:" + newOpacity);
                            firstDelivered.countDown();
                        }

                        @Override
                        public void afterSetPartOpacity(final Part part, final float opacity) {
                            firstEvents.add("opacity:after:" + opacity);
                            firstDelivered.countDown();
                        }

                        @Override
                        public String beforeSetPartName(final Part part, final String name) {
                            return name + "-renamed";
                        }

                        @Override
                        public void onPartNameChanged(final Part part, final String oldName, final String newName) {
                            firstEvents.add("name:on:" + newName);
                            firstDelivered.countDown();
                        }

                        @Override
                        public void afterSetPartName(final Part part, final String name) {
                            firstEvents.add("name:after:" + name);
                            firstDelivered.countDown();
                        }

                        @Override
                        public boolean beforeSetPartVisible(final Part part, final boolean visible) {
                            return !visible;
                        }

                        @Override
                        public void onPartVisibilityChanged(
                                final Part part, final boolean oldVisible, final boolean newVisible) {
                            firstEvents.add("visible:on:" + oldVisible + "->" + newVisible);
                            firstDelivered.countDown();
                        }

                        @Override
                        public void afterSetPartVisible(final Part part, final boolean visible) {
                            firstEvents.add("visible:after:" + visible);
                            firstDelivered.countDown();
                        }

                        @Override
                        public boolean beforeSetPartLocked(final Part part, final boolean locked) {
                            return !locked;
                        }

                        @Override
                        public void onPartLockChanged(
                                final Part part, final boolean oldLocked, final boolean newLocked) {
                            firstEvents.add("locked:on:" + oldLocked + "->" + newLocked);
                            firstDelivered.countDown();
                        }

                        @Override
                        public void afterSetPartLocked(final Part part, final boolean locked) {
                            firstEvents.add("locked:after:" + locked);
                            firstDelivered.countDown();
                        }
                    }),
                    recordingLogger(errors),
                    firstScope,
                    broker,
                    firstOwner.key());
            firstOwner.activate();

            final MutablePart part = new MutablePart();
            coordinator.setOpacity(part, 0.5F, value -> part.opacity = value);
            coordinator.setName(part, "Layer", value -> part.name = value);
            coordinator.setVisible(part, true, value -> part.visible = value);
            coordinator.setLocked(part, false, value -> part.locked = value);
            assertTrue(firstDelivered.await(1, TimeUnit.SECONDS));
            assertEquals(List.of("Cubism Part lifecycle hook failed safely: beforeSetPartOpacity"), errors);
            assertEquals("Layer-renamed", part.name);
            assertEquals(false, part.visible);
            assertEquals(true, part.locked);
            assertEquals(
                    List.of(
                            "opacity:on:0.5",
                            "opacity:after:0.5",
                            "name:on:Layer-renamed",
                            "name:after:Layer-renamed",
                            "visible:on:true->false",
                            "visible:after:false",
                            "locked:on:false->true",
                            "locked:after:true"),
                    firstEvents);

            firstEvents.clear();
            errors.clear();
            registry.unregister(firstOwner.key());
            coordinator.setOpacity(part, 0.25F, value -> part.opacity = value);
            coordinator.setName(part, "Other", value -> part.name = value);
            coordinator.awaitIdle();
            assertEquals(List.of(), errors);
            assertEquals("Other", part.name);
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

            coordinator.setOpacity(part, 0.8F, value -> part.opacity = value);
            assertTrue(secondDelivered.await(1, TimeUnit.SECONDS));
            assertEquals(List.of("second:on", "second:after"), secondEvents);

            secondEvents.clear();
            registry.unregister("plugin-broker");
            coordinator.setOpacity(part, 0.9F, value -> part.opacity = value);
            coordinator.awaitIdle();
            assertEquals(List.of(), secondEvents);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void brokerRegistrationPreservesEntrypointOrdinalAcrossMixedNonTargetPlugins() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator();
                DisposableScope scope = new DisposableScope()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final PartHookRegistry registry = new PartHookRegistry(coordinator);
            final RuntimeEventBroker.Owner owner = broker.admit("plugin-mixed");
            final List<String> order = new CopyOnWriteArrayList<>();

            final TurboismPlugin nonTargetFirst = new TurboismPlugin() {};
            final CubismPlugin firstHook = new CubismPlugin() {
                @Override
                public String beforeSetPartName(final Part part, final String name) {
                    order.add("first");
                    return name + "-1";
                }
            };
            final TurboismPlugin nonTargetMiddle = new TurboismPlugin() {};
            final CubismPlugin secondHook = new CubismPlugin() {
                @Override
                public String beforeSetPartName(final Part part, final String name) {
                    order.add("second");
                    return name + "-3";
                }
            };

            registry.register(
                    descriptor("plugin-mixed"),
                    List.of(nonTargetFirst, firstHook, nonTargetMiddle, secondHook),
                    logger(),
                    scope,
                    broker,
                    owner.key());
            broker.subscribeAdapter(owner.key(), PartNameEvent.Before.class, 2, 0, event -> {
                order.add("middle-probe");
                event.setName(event.name() + "-2");
            });
            owner.activate();

            final MutablePart part = new MutablePart();
            coordinator.setName(part, "Base", value -> part.name = value);
            coordinator.awaitIdle();

            assertEquals(List.of("first", "middle-probe", "second"), order);
            assertEquals("Base-1-2-3", part.name);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void brokerRegistrationEnforcesObserveOnlyAndInterceptOnlyPermissions() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator();
                DisposableScope observeScope = new DisposableScope();
                DisposableScope interceptScope = new DisposableScope()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final PartHookRegistry registry = new PartHookRegistry(coordinator);

            final RuntimeEventBroker.Owner observeOwner = broker.admit("plugin-observe-only");
            final List<String> observeEvents = new CopyOnWriteArrayList<>();
            final CountDownLatch observeDelivered = new CountDownLatch(2);
            registry.register(
                    descriptor(
                            "plugin-observe-only", List.of(Stubs.permissionRef(PartHookRegistry.OBSERVE_PERMISSION))),
                    List.of(new CubismPlugin() {
                        @Override
                        public float beforeSetPartOpacity(final Part part, final float opacity) {
                            observeEvents.add("before");
                            return opacity * 0.5F;
                        }

                        @Override
                        public void onPartOpacityChanged(
                                final Part part, final float oldOpacity, final float newOpacity) {
                            observeEvents.add("on:" + newOpacity);
                            observeDelivered.countDown();
                        }

                        @Override
                        public void afterSetPartOpacity(final Part part, final float opacity) {
                            observeEvents.add("after:" + opacity);
                            observeDelivered.countDown();
                        }
                    }),
                    logger(),
                    observeScope,
                    broker,
                    observeOwner.key());
            observeOwner.activate();

            final MutablePart observePart = new MutablePart();
            coordinator.setOpacity(observePart, 0.5F, value -> observePart.opacity = value);
            assertTrue(observeDelivered.await(1, TimeUnit.SECONDS));
            assertEquals(0.5F, observePart.opacity);
            assertEquals(List.of("on:0.5", "after:0.5"), observeEvents);
            registry.unregister(observeOwner.key());

            final RuntimeEventBroker.Owner interceptOwner = broker.admit("plugin-intercept-only");
            final List<String> interceptEvents = new CopyOnWriteArrayList<>();
            registry.register(
                    descriptor(
                            "plugin-intercept-only",
                            List.of(Stubs.permissionRef(PartHookRegistry.INTERCEPT_PERMISSION))),
                    List.of(new CubismPlugin() {
                        @Override
                        public float beforeSetPartOpacity(final Part part, final float opacity) {
                            interceptEvents.add("before:" + opacity);
                            return opacity * 0.5F;
                        }

                        @Override
                        public void onPartOpacityChanged(
                                final Part part, final float oldOpacity, final float newOpacity) {
                            interceptEvents.add("on:" + newOpacity);
                        }

                        @Override
                        public void afterSetPartOpacity(final Part part, final float opacity) {
                            interceptEvents.add("after:" + opacity);
                        }
                    }),
                    logger(),
                    interceptScope,
                    broker,
                    interceptOwner.key());
            interceptOwner.activate();

            final MutablePart interceptPart = new MutablePart();
            coordinator.setOpacity(interceptPart, 0.5F, value -> interceptPart.opacity = value);
            coordinator.awaitIdle();
            assertEquals(0.25F, interceptPart.opacity);
            assertEquals(List.of("before:0.5"), interceptEvents);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void brokerRegistrationSkipsLegacyHooksWhenEntrypointSubscribesToSameEvent() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);
            final PartHookRegistry registry = new PartHookRegistry(coordinator);
            final RuntimeEventBroker.Owner owner = broker.admit("plugin-dedupe");
            final List<String> events = new CopyOnWriteArrayList<>();
            final CountDownLatch delivered = new CountDownLatch(1);

            registry.register(
                    descriptor("plugin-dedupe"),
                    List.of(new CubismPlugin() {
                        @SubscribeEvent
                        public void onBeforeOpacity(final PartOpacityEvent.Before event) {}

                        @SubscribeEvent
                        public void onOpacityChanged(final PartOpacityEvent.On event) {}

                        @Override
                        public float beforeSetPartOpacity(final Part part, final float opacity) {
                            events.add("legacy-before");
                            return opacity * 0.25F;
                        }

                        @Override
                        public void onPartOpacityChanged(
                                final Part part, final float oldOpacity, final float newOpacity) {
                            events.add("legacy-on");
                        }

                        @Override
                        public void afterSetPartOpacity(final Part part, final float opacity) {
                            events.add("legacy-after:" + opacity);
                            delivered.countDown();
                        }
                    }),
                    logger(),
                    null,
                    broker,
                    owner.key());
            owner.activate();

            final MutablePart part = new MutablePart();
            coordinator.setOpacity(part, 0.5F, value -> part.opacity = value);
            assertTrue(delivered.await(1, TimeUnit.SECONDS));
            coordinator.awaitIdle();
            assertEquals(0.5F, part.opacity);
            assertEquals(List.of("legacy-after:0.5"), events);
            registry.unregister(owner.key());
        } finally {
            scheduler.shutdown();
        }
    }

    private record LatchPlugin(String name, List<String> events, CountDownLatch latch) implements CubismPlugin {
        @Override
        public void onPartOpacityChanged(final Part part, final float oldOpacity, final float newOpacity) {
            events.add(name + ":on");
            latch.countDown();
        }

        @Override
        public void afterSetPartOpacity(final Part part, final float opacity) {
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
        public void onPartOpacityChanged(final Part part, final float oldOpacity, final float newOpacity) {
            events.add(name + ":on");
        }

        @Override
        public void afterSetPartOpacity(final Part part, final float opacity) {
            events.add(name + ":after");
        }
    }

    private static final class MutablePart implements Part {
        private float opacity = 1.0F;
        private String name = "PartA";
        private boolean visible = true;
        private boolean locked;

        @Override
        public boolean visible() {
            return visible;
        }

        @Override
        public void setVisible(final boolean visible) {
            this.visible = visible;
        }

        @Override
        public boolean locked() {
            return locked;
        }

        @Override
        public void setLocked(final boolean locked) {
            this.locked = locked;
        }

        @Override
        public PartId id() {
            return new PartId("PartA");
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void setName(final String name) {
            this.name = name;
        }

        @Override
        public float getOpacity() {
            return opacity;
        }

        @Override
        public int parentIndex() {
            return -1;
        }

        @Override
        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }
    }

    private static PluginDescriptor descriptor(final String id) {
        return descriptor(
                id,
                List.of(
                        Stubs.permissionRef(PartHookRegistry.INTERCEPT_PERMISSION),
                        Stubs.permissionRef(PartHookRegistry.OBSERVE_PERMISSION)));
    }

    private static PluginDescriptor descriptor(
            final String id, final List<PluginDescriptor.PermissionRef> permissions) {
        return Stubs.pluginDescriptor(id, permissions);
    }

    private static PluginLogger logger() {
        return Stubs.noopLogger();
    }
}
