package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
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

    @Test
    void addEditGuardSkipsCallbackWhenRecordingDisabledOrReturningFalseAndHooksEndGroup() throws Exception {
        final String ownerInternal = "dev/turboism/test/GuardedSwingUndoManager";
        final byte[] originalBytes = generateSwingUndoManagerClass(ownerInternal);

        final List<SwingUndoTransformer.MethodTarget> targets = List.of(
                new SwingUndoTransformer.MethodTarget(
                        "addEdit", "(Ljavax/swing/undo/UndoableEdit;)Z", SwingUndoBridge.OP_ADD_EDIT),
                new SwingUndoTransformer.MethodTarget("undo", "()V", SwingUndoBridge.OP_UNDO),
                new SwingUndoTransformer.MethodTarget("redo", "()V", SwingUndoBridge.OP_REDO),
                new SwingUndoTransformer.MethodTarget("undoOrRedo", "()V", SwingUndoBridge.OP_UNDO_OR_REDO),
                new SwingUndoTransformer.MethodTarget("discardAllEdits", "()V", SwingUndoBridge.OP_DISCARD_ALL_EDITS),
                new SwingUndoTransformer.MethodTarget("c", "()V", SwingUndoBridge.OP_END_GROUP));

        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final SwingUndoTransformer transformer =
                new SwingUndoTransformer(ownerInternal, targets, loader, TEST_CALLBACK_KEY, "c", "Z");
        final byte[] patchedBytes = transformer.transform(null, loader, ownerInternal, null, null, originalBytes);
        assertNotNull(patchedBytes);

        final Class<?> patchedClass = loader.define(ownerInternal.replace('/', '.'), patchedBytes);
        final UndoManager manager =
                (UndoManager) patchedClass.getDeclaredConstructor().newInstance();
        final Field recordingField = patchedClass.getDeclaredField("c");
        recordingField.setAccessible(true);
        final Method endGroupMethod = patchedClass.getDeclaredMethod("c");

        final List<Object[]> calls = new ArrayList<>();
        final AtomicReference<BiConsumer<Object, Object>> activeCallback =
                new AtomicReference<>((mgr, payload) -> calls.add(new Object[] {mgr, payload}));
        System.getProperties().put(TEST_CALLBACK_KEY, (BiConsumer<Object, Object>)
                (mgr, payload) -> activeCallback.get().accept(mgr, payload));

        // Recording disabled (c == false): host addEdit returns true without pushing, callback must NOT fire
        recordingField.setBoolean(manager, false);
        final UndoableEdit pausedEdit = new AbstractUndoableEdit() {};
        assertTrue(manager.addEdit(pausedEdit));
        assertTrue(calls.isEmpty(), "addEdit must not fire callback when recording is disabled");

        // Recording enabled (c == true) and addEdit returns true -> callback MUST fire
        recordingField.setBoolean(manager, true);
        final UndoableEdit recordedEdit = new AbstractUndoableEdit() {};
        assertTrue(manager.addEdit(recordedEdit));
        assertEquals(1, calls.size());
        assertSame(manager, calls.get(0)[0]);
        assertSame(recordedEdit, calls.get(0)[1]);

        // Throwing callback on addEdit must preserve the true return value
        activeCallback.set((mgr, payload) -> {
            throw new IllegalStateException("observer failure on addEdit");
        });
        assertTrue(manager.addEdit(new AbstractUndoableEdit() {}));

        // Re-attach recorder and verify endGroup fires OP_END_GROUP
        activeCallback.set((mgr, payload) -> calls.add(new Object[] {mgr, payload}));
        endGroupMethod.invoke(manager);
        assertEquals(2, calls.size());
        assertSame(manager, calls.get(1)[0]);
        assertEquals(SwingUndoBridge.OP_END_GROUP, calls.get(1)[1]);

        // When host addEdit returns false (after CompoundEdit.end()), callback must NOT fire
        final UndoManager endedManager =
                (UndoManager) patchedClass.getDeclaredConstructor().newInstance();
        endedManager.end();
        assertFalse(endedManager.addEdit(new AbstractUndoableEdit() {}));
        assertEquals(2, calls.size(), "addEdit returning false must not fire callback");
    }

    @Test
    void normalReturnHooksSkipCallbacksWhenUndoRedoThrowExceptions() throws Exception {
        final String ownerInternal = "dev/turboism/test/ExceptionSwingUndoManager";
        final byte[] originalBytes = generateSwingUndoManagerClass(ownerInternal);

        final List<SwingUndoTransformer.MethodTarget> targets = List.of(
                new SwingUndoTransformer.MethodTarget(
                        "addEdit", "(Ljavax/swing/undo/UndoableEdit;)Z", SwingUndoBridge.OP_ADD_EDIT),
                new SwingUndoTransformer.MethodTarget("undo", "()V", SwingUndoBridge.OP_UNDO),
                new SwingUndoTransformer.MethodTarget("redo", "()V", SwingUndoBridge.OP_REDO),
                new SwingUndoTransformer.MethodTarget("undoOrRedo", "()V", SwingUndoBridge.OP_UNDO_OR_REDO),
                new SwingUndoTransformer.MethodTarget("discardAllEdits", "()V", SwingUndoBridge.OP_DISCARD_ALL_EDITS),
                new SwingUndoTransformer.MethodTarget("c", "()V", SwingUndoBridge.OP_END_GROUP));

        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final SwingUndoTransformer transformer =
                new SwingUndoTransformer(ownerInternal, targets, loader, TEST_CALLBACK_KEY, "c", "Z");
        final byte[] patchedBytes = transformer.transform(null, loader, ownerInternal, null, null, originalBytes);
        assertNotNull(patchedBytes);

        final Class<?> patchedClass = loader.define(ownerInternal.replace('/', '.'), patchedBytes);
        final UndoManager manager =
                (UndoManager) patchedClass.getDeclaredConstructor().newInstance();
        final Field groupActiveField = patchedClass.getDeclaredField("a");
        groupActiveField.setAccessible(true);
        final Method endGroupMethod = patchedClass.getDeclaredMethod("c");

        final List<Object[]> calls = new ArrayList<>();
        System.getProperties().put(TEST_CALLBACK_KEY, (BiConsumer<Object, Object>)
                (mgr, payload) -> calls.add(new Object[] {mgr, payload}));

        // Empty manager: undo/redo/undoOrRedo throw and must NOT fire callbacks
        assertThrows(CannotUndoException.class, manager::undo);
        assertThrows(CannotRedoException.class, manager::redo);
        assertThrows(CannotUndoException.class, manager::undoOrRedo);
        assertTrue(calls.isEmpty(), "throwing undo/redo/undoOrRedo must not trigger callbacks");

        // Add one edit, then enter active group (a == true): undo/redo/undoOrRedo throw CannotRedoException
        assertTrue(manager.addEdit(new AbstractUndoableEdit() {}));
        assertEquals(1, calls.size());
        groupActiveField.setBoolean(manager, true);
        assertThrows(CannotRedoException.class, manager::undo);
        assertThrows(CannotRedoException.class, manager::redo);
        assertThrows(CannotRedoException.class, manager::undoOrRedo);
        assertEquals(1, calls.size(), "group-blocked undo/redo/undoOrRedo must not trigger callbacks");

        // Commit group -> fires OP_END_GROUP, then undo succeeds and second undo throws without callback
        endGroupMethod.invoke(manager);
        assertEquals(2, calls.size());
        assertEquals(SwingUndoBridge.OP_END_GROUP, calls.get(1)[1]);

        manager.undo();
        assertEquals(3, calls.size());
        assertEquals(SwingUndoBridge.OP_UNDO, calls.get(2)[1]);
        assertThrows(CannotUndoException.class, manager::undo);
        assertEquals(3, calls.size());

        manager.redo();
        assertEquals(4, calls.size());
        assertEquals(SwingUndoBridge.OP_REDO, calls.get(3)[1]);
        assertThrows(CannotRedoException.class, manager::redo);
        assertEquals(4, calls.size());
    }

    static byte[] generateSwingUndoManagerClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "javax/swing/undo/UndoManager", null);

        // Package-private fields matching host jp/noids/ui/l/n: a (groupActive), c (recordingEnabled)
        cw.visitField(0, "a", "Z", null, null).visitEnd();
        cw.visitField(0, "c", "Z", null, null).visitEnd();

        // Default constructor: super(); this.a = false; this.c = true;
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/UndoManager", "<init>", "()V", false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitFieldInsn(Opcodes.PUTFIELD, internalName, "a", "Z");
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitFieldInsn(Opcodes.PUTFIELD, internalName, "c", "Z");
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(2, 1);
        mv.visitEnd();

        // addEdit(UndoableEdit)Z -> if (!this.c) return true; return super.addEdit(edit);
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "addEdit", "(Ljavax/swing/undo/UndoableEdit;)Z", null, null);
        mv.visitCode();
        final Label recordingEnabled = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "c", "Z");
        mv.visitJumpInsn(Opcodes.IFNE, recordingEnabled);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(recordingEnabled);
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

        // undo()V, redo()V, undoOrRedo()V -> if (this.a) throw new CannotRedoException(); super.*();
        for (final String methodName : List.of("undo", "redo", "undoOrRedo")) {
            mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()V", null, null);
            mv.visitCode();
            final Label proceed = new Label();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "a", "Z");
            mv.visitJumpInsn(Opcodes.IFEQ, proceed);
            mv.visitTypeInsn(Opcodes.NEW, "javax/swing/undo/CannotRedoException");
            mv.visitInsn(Opcodes.DUP);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/CannotRedoException", "<init>", "()V", false);
            mv.visitInsn(Opcodes.ATHROW);
            mv.visitLabel(proceed);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/UndoManager", methodName, "()V", false);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(2, 1);
            mv.visitEnd();
        }

        // discardAllEdits()V -> this.a = false; super.discardAllEdits();
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "discardAllEdits", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitFieldInsn(Opcodes.PUTFIELD, internalName, "a", "Z");
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/UndoManager", "discardAllEdits", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(2, 1);
        mv.visitEnd();

        // c()V (end-group commit) -> this.a = false;
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "c", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitFieldInsn(Opcodes.PUTFIELD, internalName, "a", "Z");
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(2, 1);
        mv.visitEnd();

        // canUndo()Z, canRedo()Z -> if (this.a) return false; return super.*();
        for (final String methodName : List.of("canUndo", "canRedo")) {
            mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()Z", null, null);
            mv.visitCode();
            final Label allow = new Label();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "a", "Z");
            mv.visitJumpInsn(Opcodes.IFEQ, allow);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(allow);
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
