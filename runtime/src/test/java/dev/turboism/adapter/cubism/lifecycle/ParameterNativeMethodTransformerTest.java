package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.test.Stubs;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class ParameterNativeMethodTransformerTest {

    private static final String SOURCE_OWNER = "com/live2d/cubism/doc/model/param/CParameterSource";
    private static final String ID_OWNER = "com/live2d/core/id/Id";
    private static final String PARAM_ID_OWNER = "com/live2d/cubism/doc/model/id/CParameterId";

    @Test
    void instrumentsOnlyTheExactVerifiedPaletteMethodAndPreservesNormalAndFailureExit() throws Exception {
        final byte[] original = fixtureClass();
        final ParameterNativeMethodTransformer transformer =
                new ParameterNativeMethodTransformer("fixture/PaletteOperation", "set", "(L" + SOURCE_OWNER + ";F)V");

        final byte[] transformed = transformer.transform(null, null, "fixture/PaletteOperation", null, null, original);

        assertNotNull(transformed);
        final FixtureLoader loader = new FixtureLoader();
        loader.define(ID_OWNER.replace('/', '.'), idClass());
        loader.define(PARAM_ID_OWNER.replace('/', '.'), paramIdClass());
        final Class<?> sourceType = loader.define(SOURCE_OWNER.replace('/', '.'), sourceClass());
        final Class<?> operationType = loader.define("fixture.PaletteOperation", transformed);
        final Object source = sourceType.getConstructor(String.class).newInstance("ParamA");
        final Object operation = operationType.getConstructor().newInstance();
        final Method set = operationType.getMethod("set", sourceType, float.class);

        final RecordingBridgeLifecycle lifecycle = new RecordingBridgeLifecycle(operationType, operation);
        NativeParameterLifecycleBridge.install(lifecycle.bridge());
        try {
            set.invoke(operation, source, 3.0F);
            lifecycle.coordinator().awaitIdle();
            assertEquals(6.0F, operationType.getField("value").getFloat(operation));
            assertEquals(java.util.List.of("on:0.0->6.0", "after:6.0"), lifecycle.events());

            lifecycle.events().clear();
            operationType.getField("fail").setBoolean(operation, true);
            assertThrows(java.lang.reflect.InvocationTargetException.class, () -> set.invoke(operation, source, 4.0F));
            lifecycle.coordinator().awaitIdle();
            assertEquals(java.util.List.of(), lifecycle.events());

            operationType.getField("fail").setBoolean(operation, false);
            set.invoke(operation, source, 5.0F);
            lifecycle.coordinator().awaitIdle();
            assertEquals(10.0F, operationType.getField("value").getFloat(operation));
            assertEquals(java.util.List.of("on:6.0->10.0", "after:10.0"), lifecycle.events());
        } finally {
            NativeParameterLifecycleBridge.uninstall(lifecycle.bridge());
            lifecycle.coordinator().close();
        }
    }

    @Test
    void vetoedBeforeEventShortCircuitsTransformedNativeMethodWithoutMutatingHost() throws Exception {
        final byte[] original = fixtureClass();
        final ParameterNativeMethodTransformer transformer =
                new ParameterNativeMethodTransformer("fixture/PaletteOperation", "set", "(L" + SOURCE_OWNER + ";F)V");

        final byte[] transformed = transformer.transform(null, null, "fixture/PaletteOperation", null, null, original);
        assertNotNull(transformed);
        final FixtureLoader loader = new FixtureLoader();
        loader.define(ID_OWNER.replace('/', '.'), idClass());
        loader.define(PARAM_ID_OWNER.replace('/', '.'), paramIdClass());
        final Class<?> sourceType = loader.define(SOURCE_OWNER.replace('/', '.'), sourceClass());
        final Class<?> operationType = loader.define("fixture.PaletteOperation", transformed);
        final Object source = sourceType.getConstructor(String.class).newInstance("ParamA");
        final Object operation = operationType.getConstructor().newInstance();
        final Method set = operationType.getMethod("set", sourceType, float.class);

        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final dev.turboism.core.event.RuntimeEventBroker broker =
                new dev.turboism.core.event.RuntimeEventBroker(scheduler);
        final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("dev.example.param.veto");
        final java.util.concurrent.atomic.AtomicBoolean shouldVeto =
                new java.util.concurrent.atomic.AtomicBoolean(true);
        broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.ParameterValueEvent.Before.class, event -> {
            if (shouldVeto.get()) {
                event.cancel("locked by policy");
            }
        });
        owner.activate();

        final RecordingBridgeLifecycle lifecycle = new RecordingBridgeLifecycle(operationType, operation, broker);
        NativeParameterLifecycleBridge.install(lifecycle.bridge());
        try {
            operationType.getField("value").setFloat(operation, 1.5F);
            set.invoke(operation, source, 9.0F);
            lifecycle.coordinator().awaitIdle();
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));
            assertEquals(1.5F, operationType.getField("value").getFloat(operation));
            assertEquals(java.util.List.of(), lifecycle.events());

            // Non-vetoed subsequent call proceeds normally.
            shouldVeto.set(false);
            set.invoke(operation, source, 4.0F);
            lifecycle.coordinator().awaitIdle();
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));
            assertEquals(8.0F, operationType.getField("value").getFloat(operation));
            assertEquals(java.util.List.of("on:1.5->8.0", "after:8.0"), lifecycle.events());
        } finally {
            NativeParameterLifecycleBridge.uninstall(lifecycle.bridge());
            lifecycle.coordinator().close();
            scheduler.shutdown();
        }
    }

    @Test
    void rejectsMismatchedVerifiedSelectorArgumentsFailClosed() {
        final byte[] original = fixtureClass();
        final ParameterNativeMethodTransformer mismatched = new ParameterNativeMethodTransformer(
                "fixture/PaletteOperation",
                "set",
                "(L" + SOURCE_OWNER + ";F)V",
                null,
                "fixture/WrongSource",
                "getId",
                "()Lcom/live2d/cubism/doc/model/id/CParameterId;",
                ID_OWNER,
                "getIdString",
                "()Ljava/lang/String;");
        org.junit.jupiter.api.Assertions.assertNull(
                mismatched.transform(null, null, "fixture/PaletteOperation", null, null, original));
    }

    private static byte[] fixtureClass() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "fixture/PaletteOperation", null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PUBLIC, "value", "F", null, null).visitEnd();
        writer.visitField(Opcodes.ACC_PUBLIC, "fail", "Z", null, null).visitEnd();
        constructor(writer, "fixture/PaletteOperation");
        final MethodVisitor method =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "set", "(L" + SOURCE_OWNER + ";F)V", null, null);
        method.visitCode();
        final org.objectweb.asm.Label continueLabel = new org.objectweb.asm.Label();
        method.visitVarInsn(Opcodes.ALOAD, 0);
        method.visitFieldInsn(Opcodes.GETFIELD, "fixture/PaletteOperation", "fail", "Z");
        method.visitJumpInsn(Opcodes.IFEQ, continueLabel);
        method.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalStateException");
        method.visitInsn(Opcodes.DUP);
        method.visitLdcInsn("native failure");
        method.visitMethodInsn(
                Opcodes.INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
        method.visitInsn(Opcodes.ATHROW);
        method.visitLabel(continueLabel);
        method.visitVarInsn(Opcodes.ALOAD, 0);
        method.visitVarInsn(Opcodes.FLOAD, 2);
        method.visitFieldInsn(Opcodes.PUTFIELD, "fixture/PaletteOperation", "value", "F");
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] idClass() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, ID_OWNER, null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "id", "Ljava/lang/String;", null, null)
                .visitEnd();
        final MethodVisitor constructor =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitVarInsn(Opcodes.ALOAD, 1);
        constructor.visitFieldInsn(Opcodes.PUTFIELD, ID_OWNER, "id", "Ljava/lang/String;");
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(0, 0);
        constructor.visitEnd();
        final MethodVisitor getter =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "getIdString", "()Ljava/lang/String;", null, null);
        getter.visitCode();
        getter.visitVarInsn(Opcodes.ALOAD, 0);
        getter.visitFieldInsn(Opcodes.GETFIELD, ID_OWNER, "id", "Ljava/lang/String;");
        getter.visitInsn(Opcodes.ARETURN);
        getter.visitMaxs(0, 0);
        getter.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] paramIdClass() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, PARAM_ID_OWNER, null, ID_OWNER, null);
        final MethodVisitor constructor =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitVarInsn(Opcodes.ALOAD, 1);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, ID_OWNER, "<init>", "(Ljava/lang/String;)V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(0, 0);
        constructor.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] sourceClass() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, SOURCE_OWNER, null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "id", "L" + PARAM_ID_OWNER + ";", null, null)
                .visitEnd();
        final MethodVisitor constructor =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitTypeInsn(Opcodes.NEW, PARAM_ID_OWNER);
        constructor.visitInsn(Opcodes.DUP);
        constructor.visitVarInsn(Opcodes.ALOAD, 1);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, PARAM_ID_OWNER, "<init>", "(Ljava/lang/String;)V", false);
        constructor.visitFieldInsn(Opcodes.PUTFIELD, SOURCE_OWNER, "id", "L" + PARAM_ID_OWNER + ";");
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(0, 0);
        constructor.visitEnd();
        final MethodVisitor getter =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "getId", "()L" + PARAM_ID_OWNER + ";", null, null);
        getter.visitCode();
        getter.visitVarInsn(Opcodes.ALOAD, 0);
        getter.visitFieldInsn(Opcodes.GETFIELD, SOURCE_OWNER, "id", "L" + PARAM_ID_OWNER + ";");
        getter.visitInsn(Opcodes.ARETURN);
        getter.visitMaxs(0, 0);
        getter.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void constructor(final ClassWriter writer, final String owner) {
        final MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(0, 0);
        constructor.visitEnd();
    }

    private static final class RecordingBridgeLifecycle {
        private final java.util.List<String> events = new java.util.concurrent.CopyOnWriteArrayList<>();
        private final ParameterLifecycleCoordinator coordinator = new ParameterLifecycleCoordinator();
        private final dev.turboism.sdk.cubism.model.Parameter parameter =
                new dev.turboism.sdk.cubism.model.Parameter() {
                    @Override
                    public dev.turboism.sdk.cubism.id.ParameterId id() {
                        return new dev.turboism.sdk.cubism.id.ParameterId("ParamA");
                    }

                    @Override
                    public float getValue() {
                        try {
                            return operationType.getField("value").getFloat(operation);
                        } catch (ReflectiveOperationException failure) {
                            throw new IllegalStateException(failure);
                        }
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
                        try {
                            operationType.getField("value").setFloat(operation, value);
                        } catch (ReflectiveOperationException failure) {
                            throw new IllegalStateException(failure);
                        }
                    }
                };
        private final Class<?> operationType;
        private final Object operation;
        private final NativeParameterLifecycleBridge bridge;

        private RecordingBridgeLifecycle(final Class<?> operationType, final Object operation) {
            this(operationType, operation, null);
        }

        private RecordingBridgeLifecycle(
                final Class<?> operationType,
                final Object operation,
                final dev.turboism.core.event.RuntimeEventBroker broker) {
            this.operationType = operationType;
            this.operation = operation;
            if (broker != null) {
                coordinator.attachEventBroker(broker);
                final dev.turboism.core.event.RuntimeEventBroker.Owner recorderOwner = broker.admit("plugin-a");
                broker.subscribe(
                        recorderOwner.key(),
                        dev.turboism.sdk.cubism.event.ParameterValueEvent.Before.class,
                        event -> event.setValue(event.value() * 2.0F));
                broker.subscribe(
                        recorderOwner.key(),
                        dev.turboism.sdk.cubism.event.ParameterValueEvent.On.class,
                        event -> events.add("on:" + event.oldValue() + "->" + event.newValue()));
                broker.subscribe(
                        recorderOwner.key(),
                        dev.turboism.sdk.cubism.event.ParameterValueEvent.After.class,
                        event -> events.add("after:" + event.finalValue()));
                recorderOwner.activate();
            } else {
                coordinator.register(new ParameterLifecycleCoordinator.PluginHooks(
                        descriptor(),
                        java.util.List.of(new dev.turboism.sdk.cubism.CubismPlugin() {
                            @Override
                            public float beforeSetParameterValue(
                                    final dev.turboism.sdk.cubism.model.Parameter parameter, final float value) {
                                return value * 2.0F;
                            }

                            @Override
                            public void onParameterValueChanged(
                                    final dev.turboism.sdk.cubism.model.Parameter parameter,
                                    final float oldValue,
                                    final float newValue) {
                                events.add("on:" + oldValue + "->" + newValue);
                            }

                            @Override
                            public void afterSetParameterValue(
                                    final dev.turboism.sdk.cubism.model.Parameter parameter, final float value) {
                                events.add("after:" + value);
                            }
                        }),
                        logger()));
            }
            bridge = new NativeParameterLifecycleBridge(coordinator, () -> model(parameter));
        }

        private ParameterLifecycleCoordinator coordinator() {
            return coordinator;
        }

        private NativeParameterLifecycleBridge bridge() {
            return bridge;
        }

        private java.util.List<String> events() {
            return events;
        }

        private dev.turboism.sdk.cubism.model.CubismModel model(
                final dev.turboism.sdk.cubism.model.Parameter parameter) {
            return new dev.turboism.sdk.cubism.model.CubismModel() {
                @Override
                public dev.turboism.sdk.cubism.id.ModelId id() {
                    return new dev.turboism.sdk.cubism.id.ModelId("model-a");
                }

                @Override
                public dev.turboism.sdk.cubism.model.Parameters parameters() {
                    return new dev.turboism.sdk.cubism.model.Parameters() {
                        @Override
                        public java.util.List<dev.turboism.sdk.cubism.model.Parameter> all() {
                            return java.util.List.of(parameter);
                        }

                        @Override
                        public dev.turboism.sdk.cubism.model.Parameter find(
                                final dev.turboism.sdk.cubism.id.ParameterId id) {
                            return parameter;
                        }
                    };
                }

                @Override
                public dev.turboism.sdk.cubism.model.Parts parts() {
                    throw unavailable();
                }

                @Override
                public dev.turboism.sdk.cubism.model.Drawables drawables() {
                    throw unavailable();
                }

                @Override
                public dev.turboism.sdk.cubism.model.Deformers deformers() {
                    throw unavailable();
                }

                @Override
                public dev.turboism.sdk.cubism.model.Glues glues() {
                    throw unavailable();
                }

                @Override
                public void update() {
                    throw unavailable();
                }

                private UnsupportedOperationException unavailable() {
                    return new UnsupportedOperationException();
                }
            };
        }

        private static dev.turboism.sdk.plugin.PluginDescriptor descriptor() {
            return Stubs.descriptorBuilder("plugin-a").license("Test").build();
        }

        private static dev.turboism.sdk.plugin.PluginLogger logger() {
            return Stubs.noopLogger();
        }
    }

    private static final class FixtureLoader extends ClassLoader {
        private Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
