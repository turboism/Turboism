package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class TextureAtlasAutoLayoutTransformerTest {

    @Test
    void validationObserversDistinguishNativeBodyEntryFromHandledReturn() throws Exception {
        final String callbackKey = "test.texture-atlas.auto-layout.callback";
        final String handledReturnKey = "test.texture-atlas.auto-layout.handled-return";
        final String nativeBodyEntryKey = "test.texture-atlas.auto-layout.native-body-entry";
        final String completionKey = "test.texture-atlas.auto-layout.native-completion";
        final TextureAtlasAutoLayoutTransformer transformer = new TextureAtlasAutoLayoutTransformer(
                "fixture/AutoLayout",
                "a",
                "(Ljava/lang/Object;)Z",
                null,
                callbackKey,
                handledReturnKey,
                nativeBodyEntryKey,
                completionKey);
        final byte[] transformed = transformer.transform(null, null, "fixture/AutoLayout", null, null, fixtureClass());
        final FixtureLoader loader = new FixtureLoader(null);
        final Class<?> type = loader.define("fixture.AutoLayout", transformed);
        final Object instance = type.getConstructor().newInstance();
        final AtomicInteger handledReturns = new AtomicInteger();
        final AtomicInteger entries = new AtomicInteger();
        final AtomicInteger completions = new AtomicInteger();
        final AtomicReference<Predicate<Object>> callback = new AtomicReference<>();
        System.getProperties().put(callbackKey, (Predicate<Object>) target -> {
            final Predicate<Object> delegate = callback.get();
            return delegate != null && delegate.test(target);
        });
        System.getProperties().put(handledReturnKey, (Consumer<Object>) target -> handledReturns.incrementAndGet());
        System.getProperties().put(nativeBodyEntryKey, (Consumer<Object>) target -> entries.incrementAndGet());
        System.getProperties().put(completionKey, (Consumer<Object>) target -> completions.incrementAndGet());
        try {
            assertFalse((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
            assertEquals(0, handledReturns.get());
            assertEquals(1, entries.get());
            assertEquals(1, completions.get());
            callback.set(target -> true);
            assertTrue((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
            assertEquals(1, handledReturns.get());
            assertEquals(1, entries.get());
            assertEquals(1, completions.get());
            callback.set(target -> false);
            assertFalse((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
            assertEquals(1, handledReturns.get());
            assertEquals(2, entries.get());
            assertEquals(2, completions.get());
            callback.set(target -> {
                throw new AssertionError("validation ingress failure");
            });
            assertFalse((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
            assertEquals(1, handledReturns.get());
            assertEquals(3, entries.get());
            assertEquals(3, completions.get());
        } finally {
            System.getProperties().remove(callbackKey);
            System.getProperties().remove(handledReturnKey);
            System.getProperties().remove(nativeBodyEntryKey);
            System.getProperties().remove(completionKey);
        }
    }

    @Test
    void validationCompletionIngressObservesOnlyOriginalNativeReturns() throws Exception {
        final String callbackKey = "test.texture-atlas.auto-layout.callback";
        final String completionKey = "test.texture-atlas.auto-layout.native-completion";
        final TextureAtlasAutoLayoutTransformer transformer = new TextureAtlasAutoLayoutTransformer(
                "fixture/AutoLayout", "a", "(Ljava/lang/Object;)Z", null, callbackKey, completionKey);
        final byte[] transformed = transformer.transform(null, null, "fixture/AutoLayout", null, null, fixtureClass());
        final FixtureLoader loader = new FixtureLoader(null);
        final Class<?> type = loader.define("fixture.AutoLayout", transformed);
        final Object instance = type.getConstructor().newInstance();
        final AtomicInteger completions = new AtomicInteger();
        final AtomicReference<Object> receiver = new AtomicReference<>();
        final AtomicReference<Predicate<Object>> callback = new AtomicReference<>();
        System.getProperties().put(callbackKey, (Predicate<Object>) target -> {
            final Predicate<Object> delegate = callback.get();
            return delegate != null && delegate.test(target);
        });
        System.getProperties().put(completionKey, (Consumer<Object>) target -> {
            completions.incrementAndGet();
            receiver.set(target);
        });
        try {
            assertFalse((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
            assertEquals(1, completions.get());
            assertSame(instance, receiver.get());
            callback.set(target -> true);
            assertTrue((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
            assertEquals(1, completions.get());
            callback.set(target -> false);
            assertFalse((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
            assertEquals(2, completions.get());
        } finally {
            System.getProperties().remove(callbackKey);
            System.getProperties().remove(completionKey);
        }
    }

    @Test
    void passesTheReceiverToTheLoaderNeutralRuntimeIngressAndHandlesOnlyItsSuccess() throws Exception {
        final String key = "test.texture-atlas.auto-layout.callback";
        final TextureAtlasAutoLayoutTransformer transformer =
                new TextureAtlasAutoLayoutTransformer("fixture/AutoLayout", "a", "(Ljava/lang/Object;)Z", null, key);
        final byte[] transformed = transformer.transform(null, null, "fixture/AutoLayout", null, null, fixtureClass());

        final Class<?> missingType = new FixtureLoader(null).define("fixture.AutoLayout", transformed);
        final Object missingInstance = missingType.getConstructor().newInstance();
        assertFalse((Boolean) missingType.getMethod("a", Object.class).invoke(missingInstance, new Object()));
        assertTrue(missingType.getField("nativeCalls").getInt(null) == 1);

        final FixtureLoader loader = new FixtureLoader(null);
        final Class<?> type = loader.define("fixture.AutoLayout", transformed);
        final Object instance = type.getConstructor().newInstance();

        final AtomicReference<Object> receiver = new AtomicReference<>();
        final AtomicReference<Predicate<Object>> callback = new AtomicReference<>();
        System.getProperties().put(key, (Predicate<Object>) target -> {
            final Predicate<Object> delegate = callback.get();
            return delegate != null && delegate.test(target);
        });
        try {
            callback.set(target -> {
                receiver.set(target);
                return false;
            });
            assertFalse((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
            assertTrue(type.getField("nativeCalls").getInt(null) == 1);
            assertTrue(receiver.get() == instance);
            callback.set(target -> {
                receiver.set(target);
                return true;
            });
            assertTrue((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
            assertTrue(type.getField("nativeCalls").getInt(null) == 1);
            assertTrue(receiver.get() == instance);
            callback.set(target -> {
                throw new AssertionError("runtime ingress failure");
            });
            assertFalse((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
            assertTrue(type.getField("nativeCalls").getInt(null) == 2);
            assertFalse(java.util.Arrays.toString(transformed).contains("dev/turboism"));
        } finally {
            System.getProperties().remove(key);
        }
    }

    @Test
    void aLifecycleVetoStopsTheEntryBeforeAnyLayoutRunsAndFailsOpenOnFailure() throws Exception {
        final String ingress = "test.texture-atlas.lifecycle-veto";
        final String vetoKey = TextureAtlasAutoLayoutTransformer.LIFECYCLE_VETO_KEY;
        final var transformer = new TextureAtlasAutoLayoutTransformer(
                "fixture/AutoLayout", "a", "(Ljava/lang/Object;)Z", null, ingress);
        final byte[] transformed = transformer.transform(null, null, "fixture/AutoLayout", null, null, fixtureClass());
        final var type = new FixtureLoader(null).define("fixture.AutoLayout", transformed);
        final Object receiver = type.getConstructor().newInstance();
        final var pack = type.getMethod("a", Object.class);
        final java.util.concurrent.atomic.AtomicInteger consulted = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicBoolean vetoed = new java.util.concurrent.atomic.AtomicBoolean(true);
        final java.util.concurrent.atomic.AtomicBoolean failing = new java.util.concurrent.atomic.AtomicBoolean(false);
        try {
            // The runtime ingress would claim the layout, so a veto winning proves it ran first. The
            // injected constant-dynamic slot resolves its callback once, so the published predicate
            // delegates to mutable state instead of being replaced.
            System.getProperties().put(ingress, (Predicate<Object>) target -> true);
            System.getProperties().put(vetoKey, (Predicate<Object>) target -> {
                consulted.incrementAndGet();
                if (failing.get()) {
                    throw new IllegalStateException("subscriber failed");
                }
                return vetoed.get();
            });

            assertFalse((Boolean) pack.invoke(receiver, new Object()), "a vetoed entry reports not applied");
            assertEquals(1, consulted.get());
            assertEquals(0, type.getField("nativeCalls").getInt(null), "a vetoed entry never packs natively");

            vetoed.set(false);
            assertTrue((Boolean) pack.invoke(receiver, new Object()), "an allowed entry still runs the ingress");

            // A failing subscriber must never break the host layout.
            failing.set(true);
            assertTrue((Boolean) pack.invoke(receiver, new Object()));
            assertFalse(java.util.Arrays.toString(transformed).contains("dev/turboism"));
        } finally {
            System.getProperties().remove(vetoKey);
            System.getProperties().remove(ingress);
        }
    }

    @Test
    void aScaleLockVetoStopsNativePackingAfterDispatchDeclines() throws Exception {
        final String ingress = "test.texture-atlas.scale-lock-dispatch";
        final String veto = TextureAtlasAutoLayoutTransformer.SCALE_LOCK_VETO_KEY;
        final var transformer = new TextureAtlasAutoLayoutTransformer(
                "fixture/AutoLayout", "a", "(Ljava/lang/Object;)Z", null, ingress);
        final var type = new FixtureLoader(null)
                .define(
                        "fixture.AutoLayout",
                        transformer.transform(null, null, "fixture/AutoLayout", null, null, fixtureClass()));
        final Object receiver = type.getConstructor().newInstance();
        final var pack = type.getMethod("a", Object.class);
        final AtomicReference<Predicate<Object>> callback = new AtomicReference<>();
        try {
            System.getProperties().put(veto, (Predicate<Object>) target -> target == receiver);
            System.getProperties().put(ingress, (Predicate<Object>) target -> {
                final Predicate<Object> delegate = callback.get();
                return delegate != null && delegate.test(target);
            });
            callback.set(target -> false);
            assertFalse((Boolean) pack.invoke(receiver, new Object()));
            assertEquals(0, type.getField("nativeCalls").getInt(null));

            callback.set(target -> true);
            assertTrue((Boolean) pack.invoke(receiver, new Object()));
            assertEquals(0, type.getField("nativeCalls").getInt(null));
        } finally {
            System.getProperties().remove(veto);
            System.getProperties().remove(ingress);
        }
    }

    @Test
    void anyExplicitPluginAlgorithmNeverFallsBackWhenIngressIsMissingDeclinesOrThrows() throws Exception {
        final String key = "test.texture-atlas.no-native-fallback";
        final String selectionKey = TextureAtlasAutoLayoutDialogContributor.ALGORITHM_KEY;
        final String previous = System.getProperty(selectionKey);
        final var transformer =
                new TextureAtlasAutoLayoutTransformer("fixture/AutoLayout", "a", "(Ljava/lang/Object;)Z", null, key);
        final byte[] transformed = transformer.transform(null, null, "fixture/AutoLayout", null, null, fixtureClass());
        final var missingType = new FixtureLoader(null).define("fixture.AutoLayout", transformed);
        final var missingInstance = missingType.getConstructor().newInstance();
        final var type = new FixtureLoader(null).define("fixture.AutoLayout", transformed);
        final var instance = type.getConstructor().newInstance();
        final AtomicReference<Predicate<Object>> callback = new AtomicReference<>();
        try {
            for (final String algorithm : java.util.List.of("dalsoo", "bitmask-nesting", "maxrects")) {
                System.setProperty(selectionKey, algorithm);
                assertFalse((Boolean) missingType.getMethod("a", Object.class).invoke(missingInstance, new Object()));
                assertEquals(0, missingType.getField("nativeCalls").getInt(null));
                System.getProperties().put(key, (Predicate<Object>) receiver -> {
                    final Predicate<Object> delegate = callback.get();
                    return delegate != null && delegate.test(receiver);
                });
                callback.set(receiver -> false);
                assertFalse((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
                callback.set(receiver -> {
                    throw new IllegalStateException("failed");
                });
                assertFalse((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
                assertEquals(0, type.getField("nativeCalls").getInt(null));
                callback.set(receiver -> true);
                assertTrue((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
                assertEquals(0, type.getField("nativeCalls").getInt(null));
            }
            System.setProperty(selectionKey, "native");
            callback.set(null);
            assertFalse((Boolean) type.getMethod("a", Object.class).invoke(instance, new Object()));
            assertEquals(1, type.getField("nativeCalls").getInt(null));
        } finally {
            System.getProperties().remove(key);
            if (previous == null) System.clearProperty(selectionKey);
            else System.setProperty(selectionKey, previous);
        }
    }

    private static byte[] fixtureClass() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "fixture/AutoLayout", null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "nativeCalls", "I", null, null)
                .visitEnd();
        final MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(0, 0);
        constructor.visitEnd();

        final MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "a", "(Ljava/lang/Object;)Z", null, null);
        method.visitCode();
        method.visitFieldInsn(Opcodes.GETSTATIC, "fixture/AutoLayout", "nativeCalls", "I");
        method.visitInsn(Opcodes.ICONST_1);
        method.visitInsn(Opcodes.IADD);
        method.visitFieldInsn(Opcodes.PUTSTATIC, "fixture/AutoLayout", "nativeCalls", "I");
        method.visitInsn(Opcodes.ICONST_0);
        method.visitInsn(Opcodes.IRETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static final class FixtureLoader extends ClassLoader {
        private FixtureLoader(final ClassLoader parent) {
            super(parent);
        }

        private Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
