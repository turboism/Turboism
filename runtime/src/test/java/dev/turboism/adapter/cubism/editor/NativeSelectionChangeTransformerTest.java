package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Verifies fail-closed bytecode admission and fail-open normal-return callbacks on CEUpdateManager. */
final class NativeSelectionChangeTransformerTest {

    private static final String TEST_KEY = "dev.turboism.test.selection-change.callback";

    @AfterEach
    void cleanup() {
        System.getProperties().remove(TEST_KEY);
    }

    @Test
    void instrumentsBothMethodsAndNotifiesFailOpenOnNormalReturn() throws Exception {
        final byte[] original = generateUpdateManager(true, true, false);
        final ByteArrayClassLoader loader = new ByteArrayClassLoader(getClass().getClassLoader());
        final NativeSelectionChangeTransformer transformer = newTransformer(loader, TEST_KEY);

        final byte[] woven = transformer.transform(
                null, loader, NativeSelectionChangeTransformer.OWNER_INTERNAL_NAME, null, null, original);
        assertNotNull(woven);
        assertEquals(1L, transformer.successfulTransformationCount());

        // Already-instrumented bytecode must fail closed on a second pass.
        assertNull(transformer.transform(
                null, loader, NativeSelectionChangeTransformer.OWNER_INTERNAL_NAME, null, null, woven));

        final Class<?> clazz = loader.define("com.live2d.cubism.CEUpdateManager", woven);
        final Object instance = clazz.getDeclaredConstructor().newInstance();
        final Method setSelection =
                clazz.getMethod("setSelection", Object.class, List.class, boolean.class, boolean.class);
        final Method refreshSelection = clazz.getMethod(
                "updateSelectionBySelectorSelected", Object.class, boolean.class, boolean.class, boolean.class);

        // No callback registered yet: host methods return normally.
        setSelection.invoke(instance, new Object(), List.of(), false, true);
        refreshSelection.invoke(instance, new Object(), true, false, false);

        // Register callback and verify both methods signal on normal return.
        final AtomicInteger calls = new AtomicInteger();
        System.getProperties().put(TEST_KEY, (Runnable) calls::incrementAndGet);
        setSelection.invoke(instance, new Object(), List.of(), false, true);
        refreshSelection.invoke(instance, new Object(), true, false, false);
        assertEquals(2, calls.get());

        // Callback throwing must not propagate into Cubism (fail-open).
        System.getProperties().put(TEST_KEY, (Runnable) () -> {
            throw new IllegalStateException("listener boom");
        });
        setSelection.invoke(instance, new Object(), List.of(), false, true);
        refreshSelection.invoke(instance, new Object(), true, false, false);
    }

    @Test
    void hostExceptionDoesNotTriggerSelectionCallback() throws Exception {
        final byte[] original = generateUpdateManager(true, true, true);
        final ByteArrayClassLoader loader = new ByteArrayClassLoader(getClass().getClassLoader());
        final NativeSelectionChangeTransformer transformer = newTransformer(loader, TEST_KEY);

        final byte[] woven = transformer.transform(
                null, loader, NativeSelectionChangeTransformer.OWNER_INTERNAL_NAME, null, null, original);
        assertNotNull(woven);

        final Class<?> clazz = loader.define("com.live2d.cubism.CEUpdateManager", woven);
        final Object instance = clazz.getDeclaredConstructor().newInstance();
        final Method setSelection =
                clazz.getMethod("setSelection", Object.class, List.class, boolean.class, boolean.class);

        final AtomicInteger calls = new AtomicInteger();
        System.getProperties().put(TEST_KEY, (Runnable) calls::incrementAndGet);
        assertThrows(
                java.lang.reflect.InvocationTargetException.class,
                () -> setSelection.invoke(instance, new Object(), List.of(), false, true));
        assertEquals(0, calls.get(), "throwing host method must not trigger selection callback");
    }

    @Test
    void failsClosedWhenSecondMethodOrLoaderDoesNotMatch() {
        final ByteArrayClassLoader loader = new ByteArrayClassLoader(getClass().getClassLoader());
        final ByteArrayClassLoader otherLoader =
                new ByteArrayClassLoader(getClass().getClassLoader());
        final NativeSelectionChangeTransformer transformer = newTransformer(loader, TEST_KEY);

        final byte[] missingRefresh = generateUpdateManager(true, false, false);
        assertNull(transformer.transform(
                null, loader, NativeSelectionChangeTransformer.OWNER_INTERNAL_NAME, null, null, missingRefresh));

        final byte[] valid = generateUpdateManager(true, true, false);
        assertNull(transformer.transform(
                null, otherLoader, NativeSelectionChangeTransformer.OWNER_INTERNAL_NAME, null, null, valid));
        assertEquals(0L, transformer.successfulTransformationCount());
    }

    private static NativeSelectionChangeTransformer newTransformer(final ClassLoader loader, final String callbackKey) {
        return new NativeSelectionChangeTransformer(
                NativeSelectionChangeTransformer.OWNER_INTERNAL_NAME,
                NativeSelectionChangeTransformer.SET_SELECTION_NAME,
                NativeSelectionChangeTransformer.SET_SELECTION_DESCRIPTOR,
                NativeSelectionChangeTransformer.REFRESH_SELECTION_NAME,
                NativeSelectionChangeTransformer.REFRESH_SELECTION_DESCRIPTOR,
                loader,
                callbackKey);
    }

    private static byte[] generateUpdateManager(
            final boolean includeSet, final boolean includeRefresh, final boolean setThrows) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                NativeSelectionChangeTransformer.OWNER_INTERNAL_NAME,
                null,
                "java/lang/Object",
                null);
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(1, 1);
        ctor.visitEnd();

        if (includeSet) {
            final MethodVisitor mv = cw.visitMethod(
                    Opcodes.ACC_PUBLIC,
                    NativeSelectionChangeTransformer.SET_SELECTION_NAME,
                    NativeSelectionChangeTransformer.SET_SELECTION_DESCRIPTOR,
                    null,
                    null);
            mv.visitCode();
            if (setThrows) {
                mv.visitTypeInsn(Opcodes.NEW, "java/lang/RuntimeException");
                mv.visitInsn(Opcodes.DUP);
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/RuntimeException", "<init>", "()V", false);
                mv.visitInsn(Opcodes.ATHROW);
            } else {
                mv.visitInsn(Opcodes.RETURN);
            }
            mv.visitMaxs(2, 5);
            mv.visitEnd();
        }
        if (includeRefresh) {
            final MethodVisitor mv = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                    NativeSelectionChangeTransformer.REFRESH_SELECTION_NAME,
                    NativeSelectionChangeTransformer.REFRESH_SELECTION_DESCRIPTOR,
                    null,
                    null);
            mv.visitCode();
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(1, 5);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class ByteArrayClassLoader extends ClassLoader {
        ByteArrayClassLoader(final ClassLoader parent) {
            super(parent);
        }

        Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
