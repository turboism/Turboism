package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.test.Stubs;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class NativeParameterLifecycleBridgeTest {

    @Test
    void nativeUiInvocationUsesTheSameLifecycleAndFacadeCorrelationPreventsDuplicates() {
        final List<String> events = new ArrayList<>();
        final ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
        coordinator.register(new ParameterLifecycleCoordinator.PluginHooks(
                descriptor(),
                List.of(new CubismPlugin() {
                    @Override
                    public float beforeSetParameterValue(final Parameter parameter, final float value) {
                        return value * 0.5F;
                    }

                    @Override
                    public void onParameterValueChanged(
                            final Parameter parameter, final float oldValue, final float newValue) {
                        events.add("on:" + oldValue + "->" + newValue);
                    }

                    @Override
                    public void afterSetParameterValue(final Parameter parameter, final float value) {
                        events.add("after:" + value);
                    }
                }),
                logger()));
        final MutableParameter parameter = new MutableParameter();
        final NativeParameterLifecycleBridge bridge = new NativeParameterLifecycleBridge(coordinator);
        NativeParameterLifecycleBridge.install(bridge);

        final long nativeToken = NativeParameterLifecycleBridge.before(parameter, 8.0F);
        parameter.value = NativeParameterLifecycleBridge.effectiveValue(nativeToken);
        NativeParameterLifecycleBridge.after(nativeToken);
        coordinator.awaitIdle();
        assertEquals(4.0F, parameter.value);
        assertEquals(List.of("on:0.0->4.0", "after:4.0"), events);

        events.clear();
        coordinator.setValue(parameter, 10.0F, value -> {
            final long token = NativeParameterLifecycleBridge.before(parameter, value);
            parameter.value = NativeParameterLifecycleBridge.effectiveValue(token);
            NativeParameterLifecycleBridge.after(token);
        });
        coordinator.awaitIdle();
        assertEquals(5.0F, parameter.value);
        assertEquals(List.of("on:4.0->5.0", "after:5.0"), events);
    }

    @Test
    void instrumentedStaticBridgeResolvesParameterByIdAndFailsOpenWhenUnavailable() {
        final List<String> events = new ArrayList<>();
        final ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
        coordinator.register(new ParameterLifecycleCoordinator.PluginHooks(
                descriptor(),
                List.of(new CubismPlugin() {
                    @Override
                    public float beforeSetParameterValue(final Parameter parameter, final float value) {
                        return value + 1.0F;
                    }

                    @Override
                    public void afterSetParameterValue(final Parameter parameter, final float value) {
                        events.add("after:" + value);
                    }
                }),
                logger()));
        final MutableParameter parameter = new MutableParameter();
        final NativeParameterLifecycleBridge bridge =
                new NativeParameterLifecycleBridge(coordinator, () -> model(parameter));
        NativeParameterLifecycleBridge.install(bridge);

        parameter.value = NativeParameterLifecycleBridge.beforeNative("ParamA", 2.0F);
        NativeParameterLifecycleBridge.afterNative();
        coordinator.awaitIdle();
        assertEquals(3.0F, parameter.value);
        assertEquals(List.of("after:3.0"), events);

        NativeParameterLifecycleBridge.uninstall(bridge);
        assertEquals(7.0F, NativeParameterLifecycleBridge.beforeNative("ParamA", 7.0F));
        NativeParameterLifecycleBridge.afterNative();
    }

    @Test
    void instrumentedStaticBridgeSkipsTheModelLookupWhileNoObserverIsRegistered() {
        final java.util.concurrent.atomic.AtomicInteger lookups = new java.util.concurrent.atomic.AtomicInteger();
        final ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
        final MutableParameter parameter = new MutableParameter();
        final NativeParameterLifecycleBridge bridge = new NativeParameterLifecycleBridge(coordinator, () -> {
            lookups.incrementAndGet();
            return model(parameter);
        });
        NativeParameterLifecycleBridge.install(bridge);
        try {
            assertEquals(2.0F, NativeParameterLifecycleBridge.beforeNative("ParamA", 2.0F));
            NativeParameterLifecycleBridge.afterNative();
            assertEquals(0, lookups.get(), "an unobserved native write must not resolve the parameter");

            coordinator.register(new ParameterLifecycleCoordinator.PluginHooks(
                    descriptor(),
                    List.of(new CubismPlugin() {
                        @Override
                        public float beforeSetParameterValue(final Parameter parameter, final float value) {
                            return value + 1.0F;
                        }
                    }),
                    logger()));
            assertEquals(3.0F, NativeParameterLifecycleBridge.beforeNative("ParamA", 2.0F));
            NativeParameterLifecycleBridge.afterNative();
            assertEquals(1, lookups.get(), "a registered interceptor must resolve the parameter");
        } finally {
            NativeParameterLifecycleBridge.uninstall(bridge);
            coordinator.close();
        }
    }

    @Test
    void transientPreviewBypassSkipsInterceptorsAndEventsAndRestoresOnException() {
        final List<String> events = new ArrayList<>();
        final ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
        coordinator.register(new ParameterLifecycleCoordinator.PluginHooks(
                descriptor(),
                List.of(new CubismPlugin() {
                    @Override
                    public float beforeSetParameterValue(final Parameter parameter, final float value) {
                        // Simulate a lock plugin vetoing all user edits back to the current value.
                        return parameter.getValue();
                    }

                    @Override
                    public void onParameterValueChanged(
                            final Parameter parameter, final float oldValue, final float newValue) {
                        events.add("on:" + oldValue + "->" + newValue);
                    }

                    @Override
                    public void afterSetParameterValue(final Parameter parameter, final float value) {
                        events.add("after:" + value);
                    }
                }),
                logger()));
        final MutableParameter parameter = new MutableParameter();
        parameter.value = 15.0F;
        final NativeParameterLifecycleBridge bridge =
                new NativeParameterLifecycleBridge(coordinator, () -> model(parameter));
        NativeParameterLifecycleBridge.install(bridge);
        try {
            // Normal user edit is vetoed by the lock plugin.
            parameter.value = NativeParameterLifecycleBridge.beforeNative("ParamA", 0.0F);
            NativeParameterLifecycleBridge.afterNative();
            coordinator.awaitIdle();
            assertEquals(15.0F, parameter.value);

            // Transient preview bypasses the veto and suppresses On/After events, including nested blocks.
            events.clear();
            NativeParameterLifecycleBridge.runWithTransientPreviewBypass(() -> {
                assertEquals(true, NativeParameterLifecycleBridge.isTransientPreviewActive());
                NativeParameterLifecycleBridge.runWithTransientPreviewBypass(() -> {
                    parameter.value = NativeParameterLifecycleBridge.beforeNative("ParamA", 0.0F);
                    NativeParameterLifecycleBridge.afterNative();
                });
                assertEquals(true, NativeParameterLifecycleBridge.isTransientPreviewActive());
            });
            coordinator.awaitIdle();
            assertEquals(false, NativeParameterLifecycleBridge.isTransientPreviewActive());
            assertEquals(0.0F, parameter.value);
            assertEquals(List.of(), events);

            // Exception inside bypass still decrements depth cleanly.
            try {
                NativeParameterLifecycleBridge.runWithTransientPreviewBypass(() -> {
                    throw new IllegalStateException("boom");
                });
            } catch (IllegalStateException expected) {
                assertEquals("boom", expected.getMessage());
            }
            assertEquals(false, NativeParameterLifecycleBridge.isTransientPreviewActive());

            // Normal interception is active again afterwards.
            parameter.value = NativeParameterLifecycleBridge.beforeNative("ParamA", 20.0F);
            NativeParameterLifecycleBridge.afterNative();
            coordinator.awaitIdle();
            assertEquals(0.0F, parameter.value);
        } finally {
            NativeParameterLifecycleBridge.uninstall(bridge);
            coordinator.close();
        }
    }

    private static dev.turboism.sdk.cubism.model.CubismModel model(final Parameter parameter) {
        return new dev.turboism.sdk.cubism.model.CubismModel() {
            @Override
            public dev.turboism.sdk.cubism.id.ModelId id() {
                return new dev.turboism.sdk.cubism.id.ModelId("model-a");
            }

            @Override
            public dev.turboism.sdk.cubism.model.Parameters parameters() {
                return new dev.turboism.sdk.cubism.model.Parameters() {
                    @Override
                    public List<Parameter> all() {
                        return List.of(parameter);
                    }

                    @Override
                    public Parameter find(final ParameterId id) {
                        return parameter;
                    }
                };
            }

            @Override
            public dev.turboism.sdk.cubism.model.Parts parts() {
                throw unsupported();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Drawables drawables() {
                throw unsupported();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Deformers deformers() {
                throw unsupported();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Glues glues() {
                throw unsupported();
            }

            @Override
            public void update() {
                throw unsupported();
            }

            private UnsupportedOperationException unsupported() {
                return new UnsupportedOperationException();
            }
        };
    }

    private static final class MutableParameter implements Parameter {
        private float value;

        @Override
        public ParameterId id() {
            return new ParameterId("ParamA");
        }

        @Override
        public float getValue() {
            return value;
        }

        @Override
        public float getMinimumValue() {
            return -30.0F;
        }

        @Override
        public float getMaximumValue() {
            return 30.0F;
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

    private static PluginDescriptor descriptor() {
        return Stubs.descriptorBuilder("plugin-a").license("Test").build();
    }

    private static PluginLogger logger() {
        return Stubs.noopLogger();
    }
}
