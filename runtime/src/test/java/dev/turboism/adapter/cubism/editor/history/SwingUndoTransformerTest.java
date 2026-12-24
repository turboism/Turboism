package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class SwingUndoTransformerTest {

    private static final String TEST_CALLBACK_KEY = "dev.turboism.test.swing-undo.callback";
    private static final String VERIFICATION_DIR_PROP = "turboism.test.verificationDir";
    private static String previousVerificationDir;

    @BeforeAll
    static void configureVerificationDir() {
        previousVerificationDir = System.getProperty(VERIFICATION_DIR_PROP);
        if (previousVerificationDir == null || previousVerificationDir.isBlank()) {
            Path dir = Path.of("build/generated/verification").toAbsolutePath().normalize();
            if (!Files.isDirectory(dir)) {
                dir = Path.of("../build/generated/verification")
                        .toAbsolutePath()
                        .normalize();
            }
            System.setProperty(VERIFICATION_DIR_PROP, dir.toString());
        }
    }

    @AfterAll
    static void restoreVerificationDir() {
        if (previousVerificationDir == null) {
            System.clearProperty(VERIFICATION_DIR_PROP);
        } else {
            System.setProperty(VERIFICATION_DIR_PROP, previousVerificationDir);
        }
    }

    @AfterEach
    void cleanupProperties() {
        System.getProperties().remove(TEST_CALLBACK_KEY);
        System.getProperties().remove(VerifiedSwingUndoHookInstaller.CALLBACK_KEY);
    }

    @Test
    void transformerHooksAllFiveMethodsAndIsolatesCallbackFailures() throws Exception {
        final String ownerInternal = "dev/turboism/test/SyntheticSwingUndoManager";
        final byte[] originalBytes = generateSwingUndoManagerClass(ownerInternal);

        final List<SwingUndoTransformer.MethodTarget> targets = List.of(
                new SwingUndoTransformer.MethodTarget(
                        "addEdit", "(Ljavax/swing/undo/UndoableEdit;)Z", SwingUndoBridge.OP_ADD_EDIT),
                new SwingUndoTransformer.MethodTarget("undo", "()V", SwingUndoBridge.OP_UNDO),
                new SwingUndoTransformer.MethodTarget("redo", "()V", SwingUndoBridge.OP_REDO),
                new SwingUndoTransformer.MethodTarget("undoOrRedo", "()V", SwingUndoBridge.OP_UNDO_OR_REDO),
                new SwingUndoTransformer.MethodTarget("discardAllEdits", "()V", SwingUndoBridge.OP_DISCARD_ALL_EDITS));

        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final SwingUndoTransformer transformer =
                new SwingUndoTransformer(ownerInternal, targets, loader, TEST_CALLBACK_KEY);

        final byte[] patchedBytes = transformer.transform(null, loader, ownerInternal, null, null, originalBytes);
        assertNotNull(patchedBytes, "transformer must patch uninstrumented class");
        assertEquals(1L, transformer.successfulTransformationCount());
        assertNull(
                transformer.transform(null, loader, ownerInternal, null, null, patchedBytes),
                "re-applying transformer to already-instrumented bytecode must be a no-op");

        final Class<?> patchedClass = loader.define(ownerInternal.replace('/', '.'), patchedBytes);
        final UndoManager manager =
                (UndoManager) patchedClass.getDeclaredConstructor().newInstance();

        final List<Object[]> calls = new ArrayList<>();
        final BiConsumer<Object, Object> recorder = (mgr, payload) -> calls.add(new Object[] {mgr, payload});
        System.getProperties().put(TEST_CALLBACK_KEY, recorder);

        final UndoableEdit edit = new AbstractUndoableEdit() {
            @Override
            public String getPresentationName() {
                return "Edit Physics";
            }
        };

        assertTrue(manager.addEdit(edit));
        manager.undo();
        manager.redo();
        manager.undoOrRedo();
        manager.discardAllEdits();

        assertEquals(5, calls.size(), "all 5 hooked methods must fire callback");
        assertSame(manager, calls.get(0)[0]);
        assertSame(edit, calls.get(0)[1]);
        assertSame(manager, calls.get(1)[0]);
        assertEquals(SwingUndoBridge.OP_UNDO, calls.get(1)[1]);
        assertSame(manager, calls.get(2)[0]);
        assertEquals(SwingUndoBridge.OP_REDO, calls.get(2)[1]);
        assertSame(manager, calls.get(3)[0]);
        assertEquals(SwingUndoBridge.OP_UNDO_OR_REDO, calls.get(3)[1]);
        assertSame(manager, calls.get(4)[0]);
        assertEquals(SwingUndoBridge.OP_DISCARD_ALL_EDITS, calls.get(4)[1]);

        // Exception isolation: throwing callback must never break host UndoManager methods
        final BiConsumer<Object, Object> throwingCallback = (mgr, payload) -> {
            throw new IllegalStateException("simulated observer failure");
        };
        System.getProperties().put(TEST_CALLBACK_KEY, throwingCallback);

        final UndoableEdit freshEdit = new AbstractUndoableEdit() {
            @Override
            public String getPresentationName() {
                return "Second Synthetic Edit";
            }
        };
        assertTrue(manager.addEdit(freshEdit));
        manager.undo();
        manager.redo();
        manager.undoOrRedo();
        manager.discardAllEdits();
    }

    @Test
    void verifiedInstallerRetransformsAndRestoresOriginalBytecodeOnClose() throws Exception {
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final String ownerInternal = resolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final byte[] originalBytes = generateSwingUndoManagerClass(ownerInternal);
        final Class<?> hostClass = loader.define(ownerInternal.replace('/', '.'), originalBytes);

        final AtomicReference<ClassFileTransformer> activeTransformer = new AtomicReference<>();
        final AtomicReference<byte[]> currentBytes = new AtomicReference<>(originalBytes);
        final AtomicInteger retransformCalls = new AtomicInteger();

        final Instrumentation fakeInstrumentation = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported", "isModifiableClass" -> Boolean.TRUE;
                    case "addTransformer" -> {
                        activeTransformer.set((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> {
                        final boolean removed = activeTransformer.compareAndSet((ClassFileTransformer) args[0], null);
                        yield removed;
                    }
                    case "retransformClasses" -> {
                        retransformCalls.incrementAndGet();
                        final ClassFileTransformer transformer = activeTransformer.get();
                        if (transformer != null) {
                            final byte[] transformed =
                                    transformer.transform(null, loader, ownerInternal, hostClass, null, originalBytes);
                            currentBytes.set(transformed != null ? transformed : originalBytes);
                        } else {
                            // Simulates JVM retransformation restoring original bytecode once transformer is removed
                            currentBytes.set(originalBytes);
                        }
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final VerifiedSwingUndoHookInstaller installer =
                VerifiedSwingUndoHookInstaller.fromVerifiedResolver(fakeInstrumentation, resolver, loader);
        assertFalse(installer.isInstalled());

        installer.install(SwingUndoBridge.ingress());
        assertTrue(installer.isInstalled());
        assertEquals(List.of(hostClass.getName()), installer.retransformedClassNames());
        assertEquals(1, retransformCalls.get());
        assertNotNull(System.getProperties().get(VerifiedSwingUndoHookInstaller.CALLBACK_KEY));
        assertTrue(currentBytes.get() != originalBytes, "install must transform bytecode");

        installer.close();
        assertFalse(installer.isInstalled());
        assertTrue(installer.retransformedClassNames().isEmpty());
        assertNull(activeTransformer.get(), "close must remove transformer");
        assertNull(System.getProperties().get(VerifiedSwingUndoHookInstaller.CALLBACK_KEY), "close must clear slot");
        assertEquals(2, retransformCalls.get(), "close must retransform target class to restore bytecode");
        assertSame(originalBytes, currentBytes.get(), "original bytecode must be restored on close");
    }

    static byte[] generateSwingUndoManagerClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "javax/swing/undo/UndoManager", null);

        // Default constructor
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/UndoManager", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        // addEdit(UndoableEdit)Z -> super.addEdit(edit)
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "addEdit", "(Ljavax/swing/undo/UndoableEdit;)Z", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(
                Opcodes.INVOKESPECIAL,
                "javax/swing/undo/UndoManager",
                "addEdit",
                "(Ljavax/swing/undo/UndoableEdit;)Z",
                false);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(2, 2);
        mv.visitEnd();

        // undo()V, redo()V, undoOrRedo()V, discardAllEdits()V -> super.*()
        for (final String methodName : List.of("undo", "redo", "undoOrRedo", "discardAllEdits")) {
            mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()V", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/UndoManager", methodName, "()V", false);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }

        // canUndo()Z, canRedo()Z -> super.*()
        for (final String methodName : List.of("canUndo", "canRedo")) {
            mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()Z", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/UndoManager", methodName, "()Z", false);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }

        // a()Ljava/util/List; returning this.edits (protected Vector<UndoableEdit> on CompoundEdit)
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", "()Ljava/util/List;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, "javax/swing/undo/CompoundEdit", "edits", "Ljava/util/Vector;");
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    static final class ByteArrayClassLoader extends ClassLoader {
        ByteArrayClassLoader() {
            super(SwingUndoTransformerTest.class.getClassLoader());
        }

        Class<?> define(final String binaryName, final byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
