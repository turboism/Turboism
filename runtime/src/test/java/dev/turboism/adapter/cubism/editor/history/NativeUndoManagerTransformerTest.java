package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryIngressSelectorContract;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiPredicate;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class NativeUndoManagerTransformerTest {

    private static final String TEST_CALLBACK_KEY = "dev.turboism.test.native-undo-manager.callback";
    private static final String VERIFICATION_DIR_PROP = "turboism.test.verificationDir";
    private static final String AC_UNDOABLE_INTERNAL = "com/live2d/undo/ACUndoable";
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
    void cleanup() {
        System.getProperties().remove(TEST_CALLBACK_KEY);
        System.getProperties().remove(VerifiedNativeUndoManagerHookInstaller.CALLBACK_KEY);
        NativeUndoManagerBridge.reset();
    }

    @Test
    void transformerHooksAllSixMethodsAndIsolatesCallbackFailures() throws Exception {
        final String ownerInternal = "dev/turboism/test/SyntheticCUndoManager";
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final Class<?> undoableClass =
                loader.define(AC_UNDOABLE_INTERNAL.replace('/', '.'), generateEmptyClass(AC_UNDOABLE_INTERNAL));
        final byte[] originalBytes = generateCUndoManagerClass(ownerInternal);

        final List<NativeUndoManagerTransformer.MethodTarget> targets = List.of(
                new NativeUndoManagerTransformer.MethodTarget(
                        "addEdit", "(Lcom/live2d/undo/ACUndoable;)Z", NativeUndoManagerBridge.OP_ADD_EDIT, true),
                new NativeUndoManagerTransformer.MethodTarget("undo", "()V", NativeUndoManagerBridge.OP_UNDO, false),
                new NativeUndoManagerTransformer.MethodTarget("redo", "()V", NativeUndoManagerBridge.OP_REDO, false),
                new NativeUndoManagerTransformer.MethodTarget("clear", "()V", NativeUndoManagerBridge.OP_CLEAR, false),
                new NativeUndoManagerTransformer.MethodTarget(
                        "revert", "()V", NativeUndoManagerBridge.OP_REVERT, false),
                new NativeUndoManagerTransformer.MethodTarget(
                        "undoRedoTo", "(I)V", NativeUndoManagerBridge.OP_UNDO_REDO_TO, false));

        final NativeUndoManagerTransformer transformer =
                new NativeUndoManagerTransformer(ownerInternal, targets, loader, TEST_CALLBACK_KEY);

        final byte[] patchedBytes = transformer.transform(null, loader, ownerInternal, null, null, originalBytes);
        assertNotNull(patchedBytes, "transformer must patch uninstrumented CUndoManager");
        assertEquals(1L, transformer.successfulTransformationCount());
        assertNull(
                transformer.transform(null, loader, ownerInternal, null, null, patchedBytes),
                "re-applying transformer to already-instrumented bytecode must be a no-op");

        final Class<?> patchedClass = loader.define(ownerInternal.replace('/', '.'), patchedBytes);
        final Object manager = patchedClass.getDeclaredConstructor().newInstance();
        final Object edit = undoableClass.getDeclaredConstructor().newInstance();

        final List<Object[]> calls = new ArrayList<>();
        final AtomicReference<BiPredicate<Object, Object>> decision = new AtomicReference<>((mgr, payload) -> false);
        // The injected constant-dynamic slot resolves its callback once, so the deployed decision
        // must delegate to mutable state instead of being replaced.
        System.getProperties().put(TEST_CALLBACK_KEY, (BiPredicate<Object, Object>)
                (mgr, payload) -> decision.get().test(mgr, payload));
        decision.set((mgr, payload) -> {
            calls.add(new Object[] {mgr, payload});
            return false;
        });

        final Method addEdit = patchedClass.getMethod("addEdit", undoableClass);
        final Method undo = patchedClass.getMethod("undo");
        final Method redo = patchedClass.getMethod("redo");
        final Method clear = patchedClass.getMethod("clear");
        final Method revert = patchedClass.getMethod("revert");
        final Method undoRedoTo = patchedClass.getMethod("undoRedoTo", int.class);

        assertEquals(Boolean.TRUE, addEdit.invoke(manager, edit));
        undo.invoke(manager);
        redo.invoke(manager);
        clear.invoke(manager);
        revert.invoke(manager);
        undoRedoTo.invoke(manager, 2);

        assertEquals(6, calls.size(), "all 6 hooked methods must fire callback");
        assertSame(manager, calls.get(0)[0]);
        assertSame(edit, calls.get(0)[1]);
        assertSame(manager, calls.get(1)[0]);
        assertEquals(NativeUndoManagerBridge.OP_UNDO, calls.get(1)[1]);
        assertSame(manager, calls.get(2)[0]);
        assertEquals(NativeUndoManagerBridge.OP_REDO, calls.get(2)[1]);
        assertSame(manager, calls.get(3)[0]);
        assertEquals(NativeUndoManagerBridge.OP_CLEAR, calls.get(3)[1]);
        assertSame(manager, calls.get(4)[0]);
        assertEquals(NativeUndoManagerBridge.OP_REVERT, calls.get(4)[1]);
        assertSame(manager, calls.get(5)[0]);
        assertEquals(NativeUndoManagerBridge.OP_UNDO_REDO_TO, calls.get(5)[1]);

        // Exception isolation: a throwing decision must never break host CUndoManager methods
        decision.set((mgr, payload) -> {
            throw new IllegalStateException("simulated observer failure");
        });

        assertEquals(Boolean.TRUE, addEdit.invoke(manager, edit));
        undo.invoke(manager);
        redo.invoke(manager);
        clear.invoke(manager);
        revert.invoke(manager);
        undoRedoTo.invoke(manager, 0);
    }

    @Test
    void vetoDecisionShortCircuitsEveryEntryBeforeTheHostBodyRuns() throws Exception {
        final String ownerInternal = "dev/turboism/test/SyntheticVetoProbeUndoManager";
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final Class<?> undoableClass =
                loader.define(AC_UNDOABLE_INTERNAL.replace('/', '.'), generateEmptyClass(AC_UNDOABLE_INTERNAL));
        final byte[] originalBytes = generateVetoProbeClass(ownerInternal);

        final NativeUndoManagerTransformer transformer =
                new NativeUndoManagerTransformer(ownerInternal, vetoProbeTargets(), loader, TEST_CALLBACK_KEY);
        final byte[] patchedBytes = transformer.transform(null, loader, ownerInternal, null, null, originalBytes);
        assertNotNull(patchedBytes, "transformer must patch the veto probe manager");
        final Class<?> patchedClass = loader.define(ownerInternal.replace('/', '.'), patchedBytes);
        final Object manager = patchedClass.getDeclaredConstructor().newInstance();
        final Object edit = undoableClass.getDeclaredConstructor().newInstance();
        final java.lang.reflect.Field ran = patchedClass.getField("ran");

        final AtomicBoolean vetoed = new AtomicBoolean(false);
        final List<Object> consulted = new ArrayList<>();
        System.getProperties().put(TEST_CALLBACK_KEY, (BiPredicate<Object, Object>) (mgr, payload) -> {
            consulted.add(payload);
            return vetoed.get();
        });

        // Allowed entries: the decision answers false and every host body runs.
        assertEquals(
                Boolean.TRUE, patchedClass.getMethod("addEdit", undoableClass).invoke(manager, edit));
        patchedClass.getMethod("undo").invoke(manager);
        patchedClass.getMethod("redo").invoke(manager);
        patchedClass.getMethod("clear").invoke(manager);
        patchedClass.getMethod("revert").invoke(manager);
        patchedClass.getMethod("undoRedoTo", int.class).invoke(manager, 3);
        assertEquals(6, ran.getInt(manager), "an allowed entry must run the original host body");

        // Vetoed entries: the boolean entry answers false without running its body, and every void
        // entry returns before the body executes.
        vetoed.set(true);
        consulted.clear();
        patchedClass.getField("ran").setInt(manager, 0);
        assertEquals(
                Boolean.FALSE, patchedClass.getMethod("addEdit", undoableClass).invoke(manager, edit));
        patchedClass.getMethod("undo").invoke(manager);
        patchedClass.getMethod("redo").invoke(manager);
        patchedClass.getMethod("clear").invoke(manager);
        patchedClass.getMethod("revert").invoke(manager);
        patchedClass.getMethod("undoRedoTo", int.class).invoke(manager, 1);
        assertEquals(0, ran.getInt(manager), "a vetoed entry must never run the original host body");
        assertSame(edit, consulted.get(0), "addEdit must consult the decision with the edit instance");
        assertEquals(
                List.of(
                        NativeUndoManagerBridge.OP_UNDO,
                        NativeUndoManagerBridge.OP_REDO,
                        NativeUndoManagerBridge.OP_CLEAR,
                        NativeUndoManagerBridge.OP_REVERT,
                        NativeUndoManagerBridge.OP_UNDO_REDO_TO),
                consulted.subList(1, 6));
    }

    @Test
    void bridgeDecisionPublishesTheHistoryKindForEveryNativeEntry() {
        final List<String> kinds = new ArrayList<>();
        NativeUndoManagerBridge.bindVeto((kind, targetPosition) -> {
            kinds.add(kind + (targetPosition.isPresent() ? ":" + targetPosition.orElseThrow() : ""));
            return true;
        });
        final Object manager = new Object();

        assertTrue(NativeUndoManagerBridge.ingress().test(manager, new Object()));
        assertTrue(NativeUndoManagerBridge.ingress().test(manager, NativeUndoManagerBridge.OP_UNDO));
        assertTrue(NativeUndoManagerBridge.ingress().test(manager, NativeUndoManagerBridge.OP_REDO));
        assertTrue(NativeUndoManagerBridge.ingress().test(manager, NativeUndoManagerBridge.OP_CLEAR));
        assertTrue(NativeUndoManagerBridge.ingress().test(manager, NativeUndoManagerBridge.OP_REVERT));
        assertTrue(NativeUndoManagerBridge.ingress().test(manager, NativeUndoManagerBridge.OP_UNDO_REDO_TO));

        assertEquals(List.of("RECORD", "UNDO", "REDO", "MOVE_TO:0", "MOVE_TO", "MOVE_TO"), List.copyOf(kinds));
        // A vetoed entry is never queued for the observation drain.
        assertEquals(0, NativeUndoManagerBridge.pendingCount());
        assertEquals(6L, NativeUndoManagerBridge.vetoedCount());
    }

    @Test
    void bridgeDecisionConsultsThePrimaryManagerButKeepsItsObservationLight() {
        final List<String> kinds = new ArrayList<>();
        NativeUndoManagerBridge.bindVeto((kind, targetPosition) -> {
            kinds.add(kind.name());
            return false;
        });
        final AtomicInteger drainRequests = new AtomicInteger();
        NativeUndoManagerBridge.bind(drainRequests::incrementAndGet);
        final Object primary = new Object();
        NativeUndoManagerBridge.setPrimaryManager(primary);

        assertFalse(NativeUndoManagerBridge.ingress().test(primary, NativeUndoManagerBridge.OP_UNDO));

        assertEquals(List.of("UNDO"), List.copyOf(kinds), "the primary manager must still be consulted");
        assertEquals(0, NativeUndoManagerBridge.pendingCount(), "primary observations stay skipped");
        assertEquals(0, drainRequests.get(), "primary observations never schedule a drain");
        NativeUndoManagerBridge.clearVeto();
        assertFalse(NativeUndoManagerBridge.ingress().test(primary, NativeUndoManagerBridge.OP_UNDO));
        assertEquals(1, kinds.size(), "a cleared veto channel is not consulted");
    }

    private static List<NativeUndoManagerTransformer.MethodTarget> vetoProbeTargets() {
        return List.of(
                new NativeUndoManagerTransformer.MethodTarget(
                        "addEdit", "(Lcom/live2d/undo/ACUndoable;)Z", NativeUndoManagerBridge.OP_ADD_EDIT, true),
                new NativeUndoManagerTransformer.MethodTarget("undo", "()V", NativeUndoManagerBridge.OP_UNDO, false),
                new NativeUndoManagerTransformer.MethodTarget("redo", "()V", NativeUndoManagerBridge.OP_REDO, false),
                new NativeUndoManagerTransformer.MethodTarget("clear", "()V", NativeUndoManagerBridge.OP_CLEAR, false),
                new NativeUndoManagerTransformer.MethodTarget(
                        "revert", "()V", NativeUndoManagerBridge.OP_REVERT, false),
                new NativeUndoManagerTransformer.MethodTarget(
                        "undoRedoTo", "(I)V", NativeUndoManagerBridge.OP_UNDO_REDO_TO, false));
    }

    private static byte[] generateVetoProbeClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "ran", "I", null, null).visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor addEdit =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "addEdit", "(Lcom/live2d/undo/ACUndoable;)Z", null, null);
        addEdit.visitCode();
        emitRanIncrement(addEdit);
        addEdit.visitInsn(Opcodes.ICONST_1);
        addEdit.visitInsn(Opcodes.IRETURN);
        addEdit.visitMaxs(0, 0);
        addEdit.visitEnd();

        for (final String name : List.of("undo", "redo", "clear", "revert")) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, "()V", null, null);
            mv.visitCode();
            emitRanIncrement(mv);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        final MethodVisitor undoRedoTo = cw.visitMethod(Opcodes.ACC_PUBLIC, "undoRedoTo", "(I)V", null, null);
        undoRedoTo.visitCode();
        emitRanIncrement(undoRedoTo);
        undoRedoTo.visitInsn(Opcodes.RETURN);
        undoRedoTo.visitMaxs(0, 0);
        undoRedoTo.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitRanIncrement(final MethodVisitor mv) {
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.DUP);
        mv.visitFieldInsn(Opcodes.GETFIELD, "dev/turboism/test/SyntheticVetoProbeUndoManager", "ran", "I");
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitFieldInsn(Opcodes.PUTFIELD, "dev/turboism/test/SyntheticVetoProbeUndoManager", "ran", "I");
    }

    @Test
    void verifiedInstallerRetransformsAndRestoresOriginalBytecodeOnClose() throws Exception {
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        loader.define(AC_UNDOABLE_INTERNAL.replace('/', '.'), generateEmptyClass(AC_UNDOABLE_INTERNAL));
        final String ownerInternal = "com/live2d/undo/CUndoManager";
        final byte[] originalBytes = generateCUndoManagerClass(ownerInternal);
        final Class<?> hostClass = loader.define(ownerInternal.replace('/', '.'), originalBytes);

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                EditorHistoryIngressSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorHistoryIngressSelectorContract.CAPABILITY_ID),
                List.of(
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_ADD_EDIT_ALIAS,
                                ownerInternal,
                                "addEdit",
                                "(Lcom/live2d/undo/ACUndoable;)Z",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_UNDO_ALIAS,
                                ownerInternal,
                                "undo",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_REDO_ALIAS,
                                ownerInternal,
                                "redo",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_CLEAR_ALIAS,
                                ownerInternal,
                                "clear",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_REVERT_ALIAS,
                                ownerInternal,
                                "revert",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_UNDO_REDO_TO_ALIAS,
                                ownerInternal,
                                "undoRedoTo",
                                "(I)V",
                                StaticSelector.ACCESS_PUBLIC)),
                loader);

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
                    case "removeTransformer" -> activeTransformer.compareAndSet((ClassFileTransformer) args[0], null);
                    case "retransformClasses" -> {
                        retransformCalls.incrementAndGet();
                        final ClassFileTransformer transformer = activeTransformer.get();
                        if (transformer != null) {
                            final byte[] transformed =
                                    transformer.transform(null, loader, ownerInternal, hostClass, null, originalBytes);
                            currentBytes.set(transformed != null ? transformed : originalBytes);
                        } else {
                            currentBytes.set(originalBytes);
                        }
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final VerifiedNativeUndoManagerHookInstaller installer =
                VerifiedNativeUndoManagerHookInstaller.fromVerifiedResolver(fakeInstrumentation, resolver, loader);
        assertFalse(installer.isInstalled());

        installer.install(NativeUndoManagerBridge.ingress());
        assertTrue(installer.isInstalled());
        assertEquals(List.of(hostClass.getName()), installer.retransformedClassNames());
        assertEquals(1, retransformCalls.get());
        assertNotNull(System.getProperties().get(VerifiedNativeUndoManagerHookInstaller.CALLBACK_KEY));
        assertTrue(currentBytes.get() != originalBytes, "install must transform bytecode");

        installer.close();
        assertFalse(installer.isInstalled());
        assertTrue(installer.retransformedClassNames().isEmpty());
        assertNull(System.getProperties().get(VerifiedNativeUndoManagerHookInstaller.CALLBACK_KEY));
        assertSame(originalBytes, currentBytes.get(), "close must restore original bytecode");
        assertEquals(2, retransformCalls.get());

        // Idempotent second close does not retransform again
        installer.close();
        assertEquals(2, retransformCalls.get());
    }

    @Test
    void verifiedInstallerCloseDefersToActiveRestoreBatchAndSkipsNonModifiableClass() throws Exception {
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        loader.define(AC_UNDOABLE_INTERNAL.replace('/', '.'), generateEmptyClass(AC_UNDOABLE_INTERNAL));
        final String ownerInternal = "com/live2d/undo/CUndoManager";
        final byte[] originalBytes = generateCUndoManagerClass(ownerInternal);
        final Class<?> hostClass = loader.define(ownerInternal.replace('/', '.'), originalBytes);

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                EditorHistoryIngressSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorHistoryIngressSelectorContract.CAPABILITY_ID),
                List.of(
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_ADD_EDIT_ALIAS,
                                ownerInternal,
                                "addEdit",
                                "(Lcom/live2d/undo/ACUndoable;)Z",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_UNDO_ALIAS,
                                ownerInternal,
                                "undo",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_REDO_ALIAS,
                                ownerInternal,
                                "redo",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_CLEAR_ALIAS,
                                ownerInternal,
                                "clear",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_REVERT_ALIAS,
                                ownerInternal,
                                "revert",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_UNDO_REDO_TO_ALIAS,
                                ownerInternal,
                                "undoRedoTo",
                                "(I)V",
                                StaticSelector.ACCESS_PUBLIC)),
                loader);

        final AtomicReference<ClassFileTransformer> activeTransformer = new AtomicReference<>();
        final AtomicBoolean modifiable = new AtomicBoolean(true);
        final AtomicInteger retransformCalls = new AtomicInteger();

        final Instrumentation fakeInstrumentation = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> Boolean.TRUE;
                    case "isModifiableClass" -> modifiable.get();
                    case "addTransformer" -> {
                        activeTransformer.set((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> activeTransformer.compareAndSet((ClassFileTransformer) args[0], null);
                    case "retransformClasses" -> {
                        retransformCalls.incrementAndGet();
                        final ClassFileTransformer transformer = activeTransformer.get();
                        if (transformer != null) {
                            transformer.transform(null, loader, ownerInternal, hostClass, null, originalBytes);
                        }
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final VerifiedNativeUndoManagerHookInstaller installer =
                VerifiedNativeUndoManagerHookInstaller.fromVerifiedResolver(fakeInstrumentation, resolver, loader);
        installer.install(NativeUndoManagerBridge.ingress());
        assertEquals(1, retransformCalls.get());

        // When target becomes non-modifiable, close skips restoreOrDefer and retransformClasses
        modifiable.set(false);
        try (BatchRetransform.RestoreBatch batch = BatchRetransform.beginRestoreBatch(inst -> inst)) {
            batch.beginOwner("native-undo");
            installer.close();
            assertFalse(batch.endOwner(), "non-modifiable class must not enqueue restoration");
        }
        assertEquals(1, retransformCalls.get());
        assertFalse(installer.isInstalled());
        assertThrows(
                IllegalStateException.class,
                () -> {
                    modifiable.set(true);
                    System.getProperties().put(VerifiedNativeUndoManagerHookInstaller.CALLBACK_KEY, new Object());
                    installer.install(NativeUndoManagerBridge.ingress());
                },
                "slot conflict must throw");
    }

    @Test
    void bridgeQueuesWeakReferencesDrainsInOrderAndEnforcesBounds() {
        final AtomicInteger drainRequests = new AtomicInteger();
        NativeUndoManagerBridge.bind(drainRequests::incrementAndGet);

        final Object manager = new Object();
        final Object edit = new Object();
        NativeUndoManagerBridge.ingress().test(manager, edit);
        NativeUndoManagerBridge.ingress().test(manager, NativeUndoManagerBridge.OP_UNDO);
        NativeUndoManagerBridge.ingress().test(manager, NativeUndoManagerBridge.OP_REDO);
        NativeUndoManagerBridge.ingress().test(manager, NativeUndoManagerBridge.OP_CLEAR);
        NativeUndoManagerBridge.ingress().test(manager, NativeUndoManagerBridge.OP_REVERT);
        NativeUndoManagerBridge.ingress().test(manager, NativeUndoManagerBridge.OP_UNDO_REDO_TO);

        assertEquals(6, drainRequests.get());
        assertEquals(6, NativeUndoManagerBridge.pendingCount());

        final List<NativeUndoManagerBridge.DrainedEvent> drained = new ArrayList<>();
        final int count = NativeUndoManagerBridge.drain(drained::add);
        assertEquals(6, count);
        assertEquals(0, NativeUndoManagerBridge.pendingCount());
        assertEquals(NativeUndoManagerBridge.Operation.ADD_EDIT, drained.get(0).operation());
        assertSame(edit, drained.get(0).edit().orElseThrow());
        assertEquals(NativeUndoManagerBridge.Operation.UNDO, drained.get(1).operation());
        assertEquals(NativeUndoManagerBridge.Operation.REDO, drained.get(2).operation());
        assertEquals(NativeUndoManagerBridge.Operation.CLEAR, drained.get(3).operation());
        assertEquals(NativeUndoManagerBridge.Operation.REVERT, drained.get(4).operation());
        assertEquals(
                NativeUndoManagerBridge.Operation.UNDO_REDO_TO, drained.get(5).operation());

        // Bounded queue enforcement
        for (int i = 0; i < NativeUndoManagerBridge.MAX_PENDING + 10; i++) {
            NativeUndoManagerBridge.ingress().test(manager, NativeUndoManagerBridge.OP_UNDO);
        }
        assertEquals(NativeUndoManagerBridge.MAX_PENDING, NativeUndoManagerBridge.pendingCount());
        assertEquals(10L, NativeUndoManagerBridge.overflowCount());

        NativeUndoManagerBridge.unbind();
        assertEquals(0, NativeUndoManagerBridge.pendingCount());
    }

    @Test
    void primaryManagerFilteringSkipsPrimaryEventsAndPreservesStandaloneEvents() {
        final AtomicInteger drainRequests = new AtomicInteger();
        NativeUndoManagerBridge.bind(drainRequests::incrementAndGet);

        final Object primary = new Object();
        final Object standalone = new Object();
        final Object edit = new Object();

        NativeUndoManagerBridge.setPrimaryManager(primary);
        assertTrue(NativeUndoManagerBridge.isPrimaryManager(primary));
        assertFalse(NativeUndoManagerBridge.isPrimaryManager(standalone));

        NativeUndoManagerBridge.ingress().test(primary, edit);
        NativeUndoManagerBridge.ingress().test(primary, NativeUndoManagerBridge.OP_UNDO);
        NativeUndoManagerBridge.ingress().test(primary, NativeUndoManagerBridge.OP_REDO);
        NativeUndoManagerBridge.ingress().test(primary, NativeUndoManagerBridge.OP_CLEAR);
        NativeUndoManagerBridge.ingress().test(primary, NativeUndoManagerBridge.OP_REVERT);
        NativeUndoManagerBridge.ingress().test(primary, NativeUndoManagerBridge.OP_UNDO_REDO_TO);

        assertEquals(0, drainRequests.get(), "primary manager events must not trigger EDT drain requests");
        assertEquals(0, NativeUndoManagerBridge.pendingCount(), "primary manager events must not enqueue");
        assertEquals(6L, NativeUndoManagerBridge.primarySkippedCount());

        NativeUndoManagerBridge.ingress().test(standalone, edit);
        NativeUndoManagerBridge.ingress().test(standalone, NativeUndoManagerBridge.OP_UNDO);

        assertEquals(2, drainRequests.get(), "standalone manager events must still trigger drain requests");
        assertEquals(2, NativeUndoManagerBridge.pendingCount());

        final List<NativeUndoManagerBridge.DrainedEvent> drained = new ArrayList<>();
        assertEquals(2, NativeUndoManagerBridge.drain(drained::add));
        assertSame(standalone, drained.get(0).manager());
        assertEquals(NativeUndoManagerBridge.Operation.ADD_EDIT, drained.get(0).operation());
        assertSame(standalone, drained.get(1).manager());
        assertEquals(NativeUndoManagerBridge.Operation.UNDO, drained.get(1).operation());

        NativeUndoManagerBridge.clearPrimaryManager();
        assertFalse(NativeUndoManagerBridge.isPrimaryManager(primary));

        NativeUndoManagerBridge.ingress().test(primary, NativeUndoManagerBridge.OP_UNDO);
        assertEquals(3, drainRequests.get());
        assertEquals(1, NativeUndoManagerBridge.pendingCount());

        NativeUndoManagerBridge.setPrimaryManager(primary);
        NativeUndoManagerBridge.unbind();
        assertFalse(NativeUndoManagerBridge.isPrimaryManager(primary));
        assertEquals(0, NativeUndoManagerBridge.pendingCount());
    }

    @Test
    void realHostJarsWeaveCUndoManagerAndSwingMultiTargetsAcrossAllVersions() throws Exception {
        final String cubismRef = System.getenv("TURBOISM_CUBISM_REF");
        Assumptions.assumeTrue(
                cubismRef != null && !cubismRef.isBlank() && Files.isDirectory(Path.of(cubismRef)),
                "TURBOISM_CUBISM_REF not set; skipping 21-version real JAR bytecode weaving test");

        final Path refRoot = Path.of(cubismRef);
        int verifiedVersions = 0;
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
            if (!Files.isRegularFile(jarPath)) {
                continue;
            }
            verifiedVersions++;
            final ClassLoader loader = new ByteArrayClassLoader();

            // 1. Native CUndoManager weaving (un-obfuscated public Cubism API)
            final String nativeOwner = "com/live2d/undo/CUndoManager";
            final NativeUndoManagerTransformer nativeTransformer = new NativeUndoManagerTransformer(
                    nativeOwner,
                    List.of(
                            new NativeUndoManagerTransformer.MethodTarget(
                                    "addEdit",
                                    "(Lcom/live2d/undo/ACUndoable;)Z",
                                    NativeUndoManagerBridge.OP_ADD_EDIT,
                                    true),
                            new NativeUndoManagerTransformer.MethodTarget(
                                    "undo", "()V", NativeUndoManagerBridge.OP_UNDO, false),
                            new NativeUndoManagerTransformer.MethodTarget(
                                    "redo", "()V", NativeUndoManagerBridge.OP_REDO, false),
                            new NativeUndoManagerTransformer.MethodTarget(
                                    "clear", "()V", NativeUndoManagerBridge.OP_CLEAR, false),
                            new NativeUndoManagerTransformer.MethodTarget(
                                    "revert", "()V", NativeUndoManagerBridge.OP_REVERT, false),
                            new NativeUndoManagerTransformer.MethodTarget(
                                    "undoRedoTo", "(I)V", NativeUndoManagerBridge.OP_UNDO_REDO_TO, false)),
                    loader,
                    TEST_CALLBACK_KEY);

            // 2. Multi-target Swing / Alt-manager / Table / TableCellEditor weaving
            final VerifiedMemberResolver swingResolver = EditorSwingHistorySliceLoader.loadForVersion(version, loader)
                    .orElseThrow();

            final StaticSelector swingAdd =
                    swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_ADD_EDIT_ALIAS);
            final StaticSelector swingUndo =
                    swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_UNDO_ALIAS);
            final StaticSelector swingRedo =
                    swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_REDO_ALIAS);
            final StaticSelector swingUndoOrRedo =
                    swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_UNDO_OR_REDO_ALIAS);
            final StaticSelector swingDiscard =
                    swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_DISCARD_ALL_EDITS_ALIAS);
            final StaticSelector swingRecordingEnabled =
                    swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_RECORDING_ENABLED_ALIAS);
            assertEquals(
                    swingAdd.ownerInternalName(),
                    swingRecordingEnabled.ownerInternalName(),
                    "recording-enabled field must belong to primary Swing UndoManager on Cubism " + version);

            final StaticSelector altAdd =
                    swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.ALT_MANAGER_ADD_EDIT_ALIAS);
            final StaticSelector altUndo =
                    swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.ALT_MANAGER_UNDO_ALIAS);
            final StaticSelector altRedo =
                    swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.ALT_MANAGER_REDO_ALIAS);
            final StaticSelector altDiscard =
                    swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.ALT_MANAGER_DISCARD_ALL_EDITS_ALIAS);

            final StaticSelector tableProcessKey =
                    swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.TABLE_PROCESS_KEY_EVENT_ALIAS);
            final StaticSelector cellStopEditing = swingResolver.verifiedSelector(
                    EditorSwingHistorySliceLoader.TABLE_CELL_EDITOR_STOP_CELL_EDITING_ALIAS);
            final StaticSelector checkboxCommitEdit = swingResolver.verifiedSelector(
                    EditorSwingHistorySliceLoader.TABLE_CHECKBOX_EDITOR_COMMIT_EDIT_ALIAS);

            final List<SwingUndoTransformer.ClassTarget> swingTargets = new ArrayList<>(List.of(
                    new SwingUndoTransformer.ClassTarget(
                            swingAdd.ownerInternalName(),
                            List.of(
                                    new SwingUndoTransformer.MethodTarget(
                                            swingAdd.memberName(), swingAdd.descriptor(), SwingUndoBridge.OP_ADD_EDIT),
                                    new SwingUndoTransformer.MethodTarget(
                                            swingUndo.memberName(), swingUndo.descriptor(), SwingUndoBridge.OP_UNDO),
                                    new SwingUndoTransformer.MethodTarget(
                                            swingRedo.memberName(), swingRedo.descriptor(), SwingUndoBridge.OP_REDO),
                                    new SwingUndoTransformer.MethodTarget(
                                            swingUndoOrRedo.memberName(),
                                            swingUndoOrRedo.descriptor(),
                                            SwingUndoBridge.OP_UNDO_OR_REDO),
                                    new SwingUndoTransformer.MethodTarget(
                                            swingDiscard.memberName(),
                                            swingDiscard.descriptor(),
                                            SwingUndoBridge.OP_DISCARD_ALL_EDITS)),
                            List.of(),
                            new SwingUndoTransformer.RecordingFieldGuard(
                                    swingRecordingEnabled.ownerInternalName(),
                                    swingRecordingEnabled.memberName(),
                                    swingRecordingEnabled.descriptor())),
                    new SwingUndoTransformer.ClassTarget(
                            altAdd.ownerInternalName(),
                            List.of(
                                    new SwingUndoTransformer.MethodTarget(
                                            altAdd.memberName(), altAdd.descriptor(), SwingUndoBridge.OP_ADD_EDIT),
                                    new SwingUndoTransformer.MethodTarget(
                                            altUndo.memberName(), altUndo.descriptor(), SwingUndoBridge.OP_UNDO),
                                    new SwingUndoTransformer.MethodTarget(
                                            altRedo.memberName(), altRedo.descriptor(), SwingUndoBridge.OP_REDO),
                                    new SwingUndoTransformer.MethodTarget(
                                            altDiscard.memberName(),
                                            altDiscard.descriptor(),
                                            SwingUndoBridge.OP_DISCARD_ALL_EDITS)),
                            List.of()),
                    new SwingUndoTransformer.ClassTarget(
                            tableProcessKey.ownerInternalName(),
                            List.of(),
                            List.of(
                                    new SwingUndoTransformer.CallSiteTarget(
                                            tableProcessKey.memberName(),
                                            tableProcessKey.descriptor(),
                                            "javax/swing/undo/UndoManager",
                                            "undo",
                                            "()V",
                                            SwingUndoBridge.OP_UNDO,
                                            false),
                                    new SwingUndoTransformer.CallSiteTarget(
                                            tableProcessKey.memberName(),
                                            tableProcessKey.descriptor(),
                                            "javax/swing/undo/UndoManager",
                                            "redo",
                                            "()V",
                                            SwingUndoBridge.OP_REDO,
                                            false))),
                    new SwingUndoTransformer.ClassTarget(
                            cellStopEditing.ownerInternalName(),
                            List.of(),
                            List.of(new SwingUndoTransformer.CallSiteTarget(
                                    cellStopEditing.memberName(),
                                    cellStopEditing.descriptor(),
                                    "javax/swing/undo/UndoManager",
                                    "addEdit",
                                    "(Ljavax/swing/undo/UndoableEdit;)Z",
                                    SwingUndoBridge.OP_ADD_EDIT,
                                    true))),
                    new SwingUndoTransformer.ClassTarget(
                            checkboxCommitEdit.ownerInternalName(),
                            List.of(),
                            List.of(new SwingUndoTransformer.CallSiteTarget(
                                    checkboxCommitEdit.memberName(),
                                    checkboxCommitEdit.descriptor(),
                                    "javax/swing/undo/UndoManager",
                                    "addEdit",
                                    "(Ljavax/swing/undo/UndoableEdit;)Z",
                                    SwingUndoBridge.OP_ADD_EDIT,
                                    true)))));

            final boolean hasBatchDialogHooks = swingResolver.authorizesFeature(
                    EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                    EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                    EditorSwingHistorySliceLoader.TABLE_PARAM_DIALOG_BATCH_HOOK_ALIASES);
            final boolean expectedBatchDialogHooks = version.compareTo("5.3.00") >= 0;
            assertEquals(expectedBatchDialogHooks, hasBatchDialogHooks, "Cubism " + version);
            if (hasBatchDialogHooks) {
                final StaticSelector batchCheck = swingResolver.verifiedSelector(
                        EditorSwingHistorySliceLoader.TABLE_PARAM_DIALOG_BATCH_CHECK_INVOKE_ALIAS);
                final StaticSelector batchUncheck = swingResolver.verifiedSelector(
                        EditorSwingHistorySliceLoader.TABLE_PARAM_DIALOG_BATCH_UNCHECK_INVOKE_ALIAS);
                swingTargets.add(new SwingUndoTransformer.ClassTarget(
                        batchCheck.ownerInternalName(),
                        List.of(),
                        List.of(new SwingUndoTransformer.CallSiteTarget(
                                batchCheck.memberName(),
                                batchCheck.descriptor(),
                                "javax/swing/undo/UndoManager",
                                "addEdit",
                                "(Ljavax/swing/undo/UndoableEdit;)Z",
                                SwingUndoBridge.OP_ADD_EDIT,
                                true))));
                swingTargets.add(new SwingUndoTransformer.ClassTarget(
                        batchUncheck.ownerInternalName(),
                        List.of(),
                        List.of(new SwingUndoTransformer.CallSiteTarget(
                                batchUncheck.memberName(),
                                batchUncheck.descriptor(),
                                "javax/swing/undo/UndoManager",
                                "addEdit",
                                "(Ljavax/swing/undo/UndoableEdit;)Z",
                                SwingUndoBridge.OP_ADD_EDIT,
                                true))));
            }

            final SwingUndoTransformer swingTransformer =
                    new SwingUndoTransformer(swingTargets, loader, TEST_CALLBACK_KEY);

            try (JarFile jar = new JarFile(jarPath.toFile())) {
                final byte[] nativeBytes = readJarClass(jar, nativeOwner);
                final byte[] nativePatched =
                        nativeTransformer.transform(null, loader, nativeOwner, null, null, nativeBytes);
                assertNotNull(nativePatched, "CUndoManager must transform on Cubism " + version);
                assertNull(
                        nativeTransformer.transform(null, loader, nativeOwner, null, null, nativePatched),
                        "CUndoManager transform must be idempotent on Cubism " + version);
                assertValidClassBytes(nativePatched, nativeOwner);

                for (final SwingUndoTransformer.ClassTarget target : swingTargets) {
                    final String owner = target.ownerInternalName();
                    final byte[] original = readJarClass(jar, owner);
                    final byte[] patched = swingTransformer.transform(null, loader, owner, null, null, original);
                    assertNotNull(patched, owner + " must transform on Cubism " + version);
                    assertNull(
                            swingTransformer.transform(null, loader, owner, null, null, patched),
                            owner + " transform must be idempotent on Cubism " + version);
                    assertValidClassBytes(patched, owner);
                }
            }
            assertEquals(1L, nativeTransformer.successfulTransformationCount(), "Cubism " + version);
            assertEquals(
                    expectedBatchDialogHooks ? 7L : 5L,
                    swingTransformer.successfulTransformationCount(),
                    "Cubism " + version);
        }
        assertEquals(21, verifiedVersions, "all 21 reviewed Cubism JARs should be verified");
    }

    private static byte[] readJarClass(final JarFile jar, final String internalName) throws IOException {
        final JarEntry entry = jar.getJarEntry(internalName + ".class");
        assertNotNull(entry, "missing class entry in JAR: " + internalName);
        try (InputStream in = jar.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static void assertValidClassBytes(final byte[] bytes, final String expectedInternalName) {
        final ClassReader reader = new ClassReader(bytes);
        assertEquals(expectedInternalName, reader.getClassName());
    }

    private static byte[] generateEmptyClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateCUndoManagerClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor addEdit =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "addEdit", "(Lcom/live2d/undo/ACUndoable;)Z", null, null);
        addEdit.visitCode();
        addEdit.visitInsn(Opcodes.ICONST_1);
        addEdit.visitInsn(Opcodes.IRETURN);
        addEdit.visitMaxs(0, 0);
        addEdit.visitEnd();

        for (final String name : List.of("undo", "redo", "clear", "revert")) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, "()V", null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        final MethodVisitor undoRedoTo = cw.visitMethod(Opcodes.ACC_PUBLIC, "undoRedoTo", "(I)V", null, null);
        undoRedoTo.visitCode();
        undoRedoTo.visitInsn(Opcodes.RETURN);
        undoRedoTo.visitMaxs(0, 0);
        undoRedoTo.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class ByteArrayClassLoader extends ClassLoader {
        ByteArrayClassLoader() {
            super(NativeUndoManagerTransformerTest.class.getClassLoader());
        }

        Class<?> define(final String binaryName, final byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
