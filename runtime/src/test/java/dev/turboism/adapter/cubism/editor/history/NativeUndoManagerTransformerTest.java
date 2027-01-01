package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.weaving.BatchRetransform;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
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
import java.util.function.BiConsumer;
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
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class NativeUndoManagerTransformerTest {

    private static final String TEST_CALLBACK_KEY = "dev.turboism.test.native-undo-manager.callback";
    private static final String TEST_OBSERVE_CALLBACK_KEY = "dev.turboism.test.native-undo-manager.observe";
    private static final String VERIFICATION_DIR_PROP = "turboism.test.verificationDir";
    private static final String AC_UNDOABLE_INTERNAL = "com/live2d/undo/ACUndoable";
    private static final String GROUP_UNDO_INTERNAL = "com/live2d/undo/GroupUndo";
    private static final NativeUndoManagerTransformer.FieldTarget ENABLED_FIELD =
            new NativeUndoManagerTransformer.FieldTarget("enabled", "Z");
    private static final NativeUndoManagerTransformer.FieldTarget CURRENT_POS_FIELD =
            new NativeUndoManagerTransformer.FieldTarget("currentPos", "I");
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
        System.getProperties().remove(TEST_OBSERVE_CALLBACK_KEY);
        System.getProperties().remove(VerifiedNativeUndoManagerHookInstaller.CALLBACK_KEY);
        System.getProperties().remove(VerifiedNativeUndoManagerHookInstaller.OBSERVE_CALLBACK_KEY);
        NativeUndoManagerBridge.reset();
    }

    @Test
    void transformerHooksAllSevenMethodsAndIsolatesCallbackFailures() throws Exception {
        final String ownerInternal = "com/live2d/undo/CUndoManager";
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final Class<?> undoableClass =
                loader.define(AC_UNDOABLE_INTERNAL.replace('/', '.'), generateEmptyClass(AC_UNDOABLE_INTERNAL));
        loader.define(GROUP_UNDO_INTERNAL.replace('/', '.'), generateEmptyClass(GROUP_UNDO_INTERNAL));
        final byte[] originalBytes = generateCUndoManagerClass(ownerInternal);

        final List<NativeUndoManagerTransformer.MethodTarget> targets = fullMethodTargets();

        final NativeUndoManagerTransformer transformer = new NativeUndoManagerTransformer(
                ownerInternal,
                targets,
                ENABLED_FIELD,
                CURRENT_POS_FIELD,
                loader,
                TEST_CALLBACK_KEY,
                TEST_OBSERVE_CALLBACK_KEY);

        final byte[] patchedBytes = transformer.transform(null, loader, ownerInternal, null, null, originalBytes);
        assertNotNull(patchedBytes, "transformer must patch uninstrumented CUndoManager");
        assertEquals(1L, transformer.successfulTransformationCount());
        assertNull(
                transformer.transform(null, loader, ownerInternal, null, null, patchedBytes),
                "re-applying transformer to already-instrumented bytecode must be a no-op");

        final Class<?> patchedClass = loader.define(ownerInternal.replace('/', '.'), patchedBytes);
        final Object manager = patchedClass.getDeclaredConstructor().newInstance();
        final Object edit = undoableClass.getDeclaredConstructor().newInstance();

        final List<Object[]> vetoCalls = new ArrayList<>();
        final List<Object[]> observeCalls = new ArrayList<>();
        final AtomicReference<BiPredicate<Object, Object>> decision = new AtomicReference<>((mgr, payload) -> false);
        final AtomicReference<BiConsumer<Object, Object>> observer = new AtomicReference<>((mgr, payload) -> {});
        // The injected constant-dynamic slots resolve their callbacks once, so the deployed delegates
        // forward to mutable state instead of being replaced.
        System.getProperties().put(TEST_CALLBACK_KEY, (BiPredicate<Object, Object>)
                (mgr, payload) -> decision.get().test(mgr, payload));
        System.getProperties().put(TEST_OBSERVE_CALLBACK_KEY, (BiConsumer<Object, Object>)
                (mgr, payload) -> observer.get().accept(mgr, payload));
        decision.set((mgr, payload) -> {
            vetoCalls.add(new Object[] {mgr, payload});
            return false;
        });
        observer.set((mgr, payload) -> observeCalls.add(new Object[] {mgr, payload}));

        final Method addEdit = patchedClass.getMethod("addEdit", undoableClass);
        final Method undo = patchedClass.getMethod("undo");
        final Method redo = patchedClass.getMethod("redo");
        final Method clear = patchedClass.getMethod("clear");
        final Method revert = patchedClass.getMethod("revert");
        final Method undoRedoTo = patchedClass.getMethod("undoRedoTo", int.class);
        final Method createGroupUndo =
                patchedClass.getMethod("createGroupUndoForAllHistory", String.class, boolean.class);

        assertEquals(Boolean.TRUE, addEdit.invoke(manager, edit));
        undo.invoke(manager);
        redo.invoke(manager);
        clear.invoke(manager);
        revert.invoke(manager);
        undoRedoTo.invoke(manager, 2);
        final Object groupUndo = createGroupUndo.invoke(manager, "Mesh Exit", Boolean.TRUE);
        assertNotNull(groupUndo, "createGroupUndoForAllHistory must preserve its returned GroupUndo reference");

        assertEquals(6, vetoCalls.size(), "all 6 veto-enabled methods must consult entry veto");
        assertSame(manager, vetoCalls.get(0)[0]);
        assertSame(edit, vetoCalls.get(0)[1]);
        assertEquals(NativeUndoManagerBridge.OP_UNDO, vetoCalls.get(1)[1]);
        assertEquals(NativeUndoManagerBridge.OP_REDO, vetoCalls.get(2)[1]);
        assertEquals(NativeUndoManagerBridge.OP_CLEAR, vetoCalls.get(3)[1]);
        assertEquals(NativeUndoManagerBridge.OP_REVERT, vetoCalls.get(4)[1]);
        assertEquals(NativeUndoManagerBridge.OP_UNDO_REDO_TO, vetoCalls.get(5)[1]);

        assertEquals(7, observeCalls.size(), "all 7 hooked methods must fire post-return observer");
        assertSame(manager, observeCalls.get(0)[0]);
        assertSame(edit, observeCalls.get(0)[1]);
        assertSame(manager, observeCalls.get(1)[0]);
        assertEquals(NativeUndoManagerBridge.OP_UNDO, observeCalls.get(1)[1]);
        assertSame(manager, observeCalls.get(2)[0]);
        assertEquals(NativeUndoManagerBridge.OP_REDO, observeCalls.get(2)[1]);
        assertSame(manager, observeCalls.get(3)[0]);
        assertEquals(NativeUndoManagerBridge.OP_CLEAR, observeCalls.get(3)[1]);
        assertSame(manager, observeCalls.get(4)[0]);
        assertEquals(NativeUndoManagerBridge.OP_REVERT, observeCalls.get(4)[1]);
        assertSame(manager, observeCalls.get(5)[0]);
        assertEquals(NativeUndoManagerBridge.OP_UNDO_REDO_TO, observeCalls.get(5)[1]);
        assertSame(manager, observeCalls.get(6)[0]);
        assertEquals(NativeUndoManagerBridge.OP_GROUP_CLEAR, observeCalls.get(6)[1]);

        // Exception isolation: throwing veto or observer must never break host CUndoManager methods
        decision.set((mgr, payload) -> {
            throw new IllegalStateException("simulated veto failure");
        });
        observer.set((mgr, payload) -> {
            throw new IllegalStateException("simulated observer failure");
        });

        assertEquals(Boolean.TRUE, addEdit.invoke(manager, edit));
        undo.invoke(manager);
        redo.invoke(manager);
        clear.invoke(manager);
        revert.invoke(manager);
        undoRedoTo.invoke(manager, 0);
        assertNotNull(createGroupUndo.invoke(manager, "Mesh Exit 2", Boolean.FALSE));
    }

    @Test
    void returnPointObservationSuppressesNoOpAndExceptionalPathsAndPreservesGroupUndoReturnValue() throws Exception {
        final String ownerInternal = "com/live2d/undo/CUndoManager";
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final Class<?> undoableClass =
                loader.define(AC_UNDOABLE_INTERNAL.replace('/', '.'), generateEmptyClass(AC_UNDOABLE_INTERNAL));
        loader.define(GROUP_UNDO_INTERNAL.replace('/', '.'), generateEmptyClass(GROUP_UNDO_INTERNAL));
        final byte[] originalBytes = generateReturnGateProbeClass(ownerInternal);

        final NativeUndoManagerTransformer transformer = new NativeUndoManagerTransformer(
                ownerInternal,
                fullMethodTargets(),
                ENABLED_FIELD,
                CURRENT_POS_FIELD,
                loader,
                TEST_CALLBACK_KEY,
                TEST_OBSERVE_CALLBACK_KEY);
        final byte[] patchedBytes = transformer.transform(null, loader, ownerInternal, null, null, originalBytes);
        assertNotNull(patchedBytes);

        final Class<?> patchedClass = loader.define(ownerInternal.replace('/', '.'), patchedBytes);
        final Object manager = patchedClass.getDeclaredConstructor().newInstance();
        final Object edit = undoableClass.getDeclaredConstructor().newInstance();

        final List<Object> observed = new ArrayList<>();
        System.getProperties().put(TEST_CALLBACK_KEY, (BiPredicate<Object, Object>) (mgr, payload) -> false);
        System.getProperties()
                .put(TEST_OBSERVE_CALLBACK_KEY, (BiConsumer<Object, Object>) (mgr, payload) -> observed.add(payload));

        final java.lang.reflect.Field enabledField = patchedClass.getDeclaredField("enabled");
        enabledField.setAccessible(true);
        final java.lang.reflect.Field currentPosField = patchedClass.getDeclaredField("currentPos");
        currentPosField.setAccessible(true);
        final java.lang.reflect.Field nextAddEditResult = patchedClass.getField("nextAddEditResult");
        final java.lang.reflect.Field throwOnCall = patchedClass.getField("throwOnCall");

        final Method addEdit = patchedClass.getMethod("addEdit", undoableClass);
        final Method undo = patchedClass.getMethod("undo");
        final Method undoRedoTo = patchedClass.getMethod("undoRedoTo", int.class);
        final Method createGroupUndo =
                patchedClass.getMethod("createGroupUndoForAllHistory", String.class, boolean.class);

        // 1. addEdit: enabled == false -> no observation even if return is true
        enabledField.setBoolean(manager, false);
        nextAddEditResult.setBoolean(manager, true);
        assertEquals(Boolean.TRUE, addEdit.invoke(manager, edit));
        assertTrue(observed.isEmpty(), "addEdit must not observe when enabled == false");

        // 2. addEdit: enabled == true, return == false -> no observation
        enabledField.setBoolean(manager, true);
        nextAddEditResult.setBoolean(manager, false);
        assertEquals(Boolean.FALSE, addEdit.invoke(manager, edit));
        assertTrue(observed.isEmpty(), "addEdit must not observe when host returns false");

        // 3. addEdit: enabled == true, return == true -> observed
        nextAddEditResult.setBoolean(manager, true);
        assertEquals(Boolean.TRUE, addEdit.invoke(manager, edit));
        assertEquals(1, observed.size());
        assertSame(edit, observed.get(0));
        observed.clear();

        // 4. undo: exception path -> no observation, exception propagates
        throwOnCall.setBoolean(manager, true);
        assertThrows(java.lang.reflect.InvocationTargetException.class, () -> undo.invoke(manager));
        assertTrue(observed.isEmpty(), "throwing undo must not fire return-point observation");
        throwOnCall.setBoolean(manager, false);

        // 5. undoRedoTo: no-op when currentPos does not change -> no observation
        currentPosField.setInt(manager, 3);
        undoRedoTo.invoke(manager, 3);
        assertTrue(observed.isEmpty(), "no-op undoRedoTo with unchanged currentPos must not observe");

        // 6. undoRedoTo: currentPos changes -> observed
        undoRedoTo.invoke(manager, 1);
        assertEquals(List.of(NativeUndoManagerBridge.OP_UNDO_REDO_TO), observed);
        assertEquals(1, currentPosField.getInt(manager));
        observed.clear();

        // 7. createGroupUndoForAllHistory: returns exact instance and observes OP_GROUP_CLEAR
        final Object expectedGroup = patchedClass.getField("sentinelGroup").get(manager);
        final Object returned = createGroupUndo.invoke(manager, "Group", Boolean.TRUE);
        assertSame(expectedGroup, returned, "ARETURN value must be preserved identically");
        assertEquals(List.of(NativeUndoManagerBridge.OP_GROUP_CLEAR), observed);
        observed.clear();

        // 8. createGroupUndoForAllHistory: throwing path does not observe
        throwOnCall.setBoolean(manager, true);
        assertThrows(
                java.lang.reflect.InvocationTargetException.class,
                () -> createGroupUndo.invoke(manager, "Group", Boolean.TRUE));
        assertTrue(observed.isEmpty());
    }

    @Test
    void vetoDecisionShortCircuitsEveryEntryBeforeTheHostBodyRuns() throws Exception {
        final String ownerInternal = "com/live2d/undo/CUndoManager";
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final Class<?> undoableClass =
                loader.define(AC_UNDOABLE_INTERNAL.replace('/', '.'), generateEmptyClass(AC_UNDOABLE_INTERNAL));
        loader.define(GROUP_UNDO_INTERNAL.replace('/', '.'), generateEmptyClass(GROUP_UNDO_INTERNAL));
        final byte[] originalBytes = generateVetoProbeClass(ownerInternal);

        final NativeUndoManagerTransformer transformer = new NativeUndoManagerTransformer(
                ownerInternal,
                vetoProbeTargets(),
                ENABLED_FIELD,
                CURRENT_POS_FIELD,
                loader,
                TEST_CALLBACK_KEY,
                TEST_OBSERVE_CALLBACK_KEY);
        final byte[] patchedBytes = transformer.transform(null, loader, ownerInternal, null, null, originalBytes);
        assertNotNull(patchedBytes, "transformer must patch the veto probe manager");
        final Class<?> patchedClass = loader.define(ownerInternal.replace('/', '.'), patchedBytes);
        final Object manager = patchedClass.getDeclaredConstructor().newInstance();
        final Object edit = undoableClass.getDeclaredConstructor().newInstance();
        final java.lang.reflect.Field ran = patchedClass.getField("ran");

        final AtomicBoolean vetoed = new AtomicBoolean(false);
        final List<Object> consulted = new ArrayList<>();
        final List<Object> observed = new ArrayList<>();
        System.getProperties().put(TEST_CALLBACK_KEY, (BiPredicate<Object, Object>) (mgr, payload) -> {
            consulted.add(payload);
            return vetoed.get();
        });
        System.getProperties()
                .put(TEST_OBSERVE_CALLBACK_KEY, (BiConsumer<Object, Object>) (mgr, payload) -> observed.add(payload));

        // Allowed entries: the decision answers false and every host body runs.
        assertEquals(
                Boolean.TRUE, patchedClass.getMethod("addEdit", undoableClass).invoke(manager, edit));
        patchedClass.getMethod("undo").invoke(manager);
        patchedClass.getMethod("redo").invoke(manager);
        patchedClass.getMethod("clear").invoke(manager);
        patchedClass.getMethod("revert").invoke(manager);
        patchedClass.getMethod("undoRedoTo", int.class).invoke(manager, 3);
        assertEquals(6, ran.getInt(manager), "an allowed entry must run the original host body");
        assertEquals(6, observed.size(), "allowed entries must reach return-point observation");

        // Vetoed entries: the boolean entry answers false without running its body, and every void
        // entry returns before the body executes; return-point observation must NOT fire.
        vetoed.set(true);
        consulted.clear();
        observed.clear();
        patchedClass.getField("ran").setInt(manager, 0);
        assertEquals(
                Boolean.FALSE, patchedClass.getMethod("addEdit", undoableClass).invoke(manager, edit));
        patchedClass.getMethod("undo").invoke(manager);
        patchedClass.getMethod("redo").invoke(manager);
        patchedClass.getMethod("clear").invoke(manager);
        patchedClass.getMethod("revert").invoke(manager);
        patchedClass.getMethod("undoRedoTo", int.class).invoke(manager, 1);
        assertEquals(0, ran.getInt(manager), "a vetoed entry must never run the original host body");
        assertTrue(observed.isEmpty(), "a vetoed entry must never fire post-return observation");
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

        assertTrue(NativeUndoManagerBridge.vetoIngress().test(manager, new Object()));
        assertTrue(NativeUndoManagerBridge.vetoIngress().test(manager, NativeUndoManagerBridge.OP_UNDO));
        assertTrue(NativeUndoManagerBridge.vetoIngress().test(manager, NativeUndoManagerBridge.OP_REDO));
        assertTrue(NativeUndoManagerBridge.vetoIngress().test(manager, NativeUndoManagerBridge.OP_CLEAR));
        assertTrue(NativeUndoManagerBridge.vetoIngress().test(manager, NativeUndoManagerBridge.OP_REVERT));
        assertTrue(NativeUndoManagerBridge.vetoIngress().test(manager, NativeUndoManagerBridge.OP_UNDO_REDO_TO));

        assertEquals(List.of("RECORD", "UNDO", "REDO", "MOVE_TO:0", "MOVE_TO", "MOVE_TO"), List.copyOf(kinds));
        // Entry veto never queues observations.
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

        assertFalse(NativeUndoManagerBridge.vetoIngress().test(primary, NativeUndoManagerBridge.OP_UNDO));
        NativeUndoManagerBridge.observeIngress().accept(primary, NativeUndoManagerBridge.OP_UNDO);

        assertEquals(List.of("UNDO"), List.copyOf(kinds), "the primary manager must still be consulted");
        assertEquals(0, NativeUndoManagerBridge.pendingCount(), "primary observations stay skipped");
        assertEquals(0, drainRequests.get(), "primary observations never schedule a drain");
        NativeUndoManagerBridge.clearVeto();
        assertFalse(NativeUndoManagerBridge.vetoIngress().test(primary, NativeUndoManagerBridge.OP_UNDO));
        assertEquals(1, kinds.size(), "a cleared veto channel is not consulted");
    }

    private static List<NativeUndoManagerTransformer.MethodTarget> fullMethodTargets() {
        return List.of(
                new NativeUndoManagerTransformer.MethodTarget(
                        "addEdit",
                        "(Lcom/live2d/undo/ACUndoable;)Z",
                        NativeUndoManagerBridge.OP_ADD_EDIT,
                        true,
                        true,
                        NativeUndoManagerTransformer.ReturnMode.BOOLEAN_ADD_EDIT),
                new NativeUndoManagerTransformer.MethodTarget(
                        "undo",
                        "()V",
                        NativeUndoManagerBridge.OP_UNDO,
                        false,
                        true,
                        NativeUndoManagerTransformer.ReturnMode.VOID_RETURN),
                new NativeUndoManagerTransformer.MethodTarget(
                        "redo",
                        "()V",
                        NativeUndoManagerBridge.OP_REDO,
                        false,
                        true,
                        NativeUndoManagerTransformer.ReturnMode.VOID_RETURN),
                new NativeUndoManagerTransformer.MethodTarget(
                        "clear",
                        "()V",
                        NativeUndoManagerBridge.OP_CLEAR,
                        false,
                        true,
                        NativeUndoManagerTransformer.ReturnMode.VOID_RETURN),
                new NativeUndoManagerTransformer.MethodTarget(
                        "revert",
                        "()V",
                        NativeUndoManagerBridge.OP_REVERT,
                        false,
                        true,
                        NativeUndoManagerTransformer.ReturnMode.VOID_RETURN),
                new NativeUndoManagerTransformer.MethodTarget(
                        "undoRedoTo",
                        "(I)V",
                        NativeUndoManagerBridge.OP_UNDO_REDO_TO,
                        false,
                        true,
                        NativeUndoManagerTransformer.ReturnMode.VOID_POSITION_CHANGED),
                new NativeUndoManagerTransformer.MethodTarget(
                        "createGroupUndoForAllHistory",
                        "(Ljava/lang/String;Z)Lcom/live2d/undo/GroupUndo;",
                        NativeUndoManagerBridge.OP_GROUP_CLEAR,
                        false,
                        false,
                        NativeUndoManagerTransformer.ReturnMode.OBJECT_RETURN));
    }

    private static List<NativeUndoManagerTransformer.MethodTarget> vetoProbeTargets() {
        return fullMethodTargets().subList(0, 6);
    }

    private static byte[] generateVetoProbeClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "ran", "I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE, "enabled", "Z", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE, "currentPos", "I", null, null).visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitInsn(Opcodes.ICONST_1);
        init.visitFieldInsn(Opcodes.PUTFIELD, internalName, "enabled", "Z");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor addEdit =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "addEdit", "(Lcom/live2d/undo/ACUndoable;)Z", null, null);
        addEdit.visitCode();
        emitRanIncrement(addEdit, internalName);
        addEdit.visitInsn(Opcodes.ICONST_1);
        addEdit.visitInsn(Opcodes.IRETURN);
        addEdit.visitMaxs(0, 0);
        addEdit.visitEnd();

        for (final String name : List.of("undo", "redo", "clear", "revert")) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, "()V", null, null);
            mv.visitCode();
            emitRanIncrement(mv, internalName);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        final MethodVisitor undoRedoTo = cw.visitMethod(Opcodes.ACC_PUBLIC, "undoRedoTo", "(I)V", null, null);
        undoRedoTo.visitCode();
        emitRanIncrement(undoRedoTo, internalName);
        undoRedoTo.visitVarInsn(Opcodes.ALOAD, 0);
        undoRedoTo.visitVarInsn(Opcodes.ILOAD, 1);
        undoRedoTo.visitFieldInsn(Opcodes.PUTFIELD, internalName, "currentPos", "I");
        undoRedoTo.visitInsn(Opcodes.RETURN);
        undoRedoTo.visitMaxs(0, 0);
        undoRedoTo.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitRanIncrement(final MethodVisitor mv, final String internalName) {
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.DUP);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "ran", "I");
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitFieldInsn(Opcodes.PUTFIELD, internalName, "ran", "I");
    }

    private static byte[] generateReturnGateProbeClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE, "enabled", "Z", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE, "currentPos", "I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "nextAddEditResult", "Z", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "throwOnCall", "Z", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "sentinelGroup", "L" + GROUP_UNDO_INTERNAL + ";", null, null)
                .visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitInsn(Opcodes.ICONST_1);
        init.visitFieldInsn(Opcodes.PUTFIELD, internalName, "enabled", "Z");
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitInsn(Opcodes.ICONST_1);
        init.visitFieldInsn(Opcodes.PUTFIELD, internalName, "nextAddEditResult", "Z");
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitTypeInsn(Opcodes.NEW, GROUP_UNDO_INTERNAL);
        init.visitInsn(Opcodes.DUP);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, GROUP_UNDO_INTERNAL, "<init>", "()V", false);
        init.visitFieldInsn(Opcodes.PUTFIELD, internalName, "sentinelGroup", "L" + GROUP_UNDO_INTERNAL + ";");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor addEdit =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "addEdit", "(Lcom/live2d/undo/ACUndoable;)Z", null, null);
        addEdit.visitCode();
        addEdit.visitVarInsn(Opcodes.ALOAD, 0);
        addEdit.visitFieldInsn(Opcodes.GETFIELD, internalName, "nextAddEditResult", "Z");
        addEdit.visitInsn(Opcodes.IRETURN);
        addEdit.visitMaxs(0, 0);
        addEdit.visitEnd();

        for (final String name : List.of("undo", "redo", "clear", "revert")) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, "()V", null, null);
            mv.visitCode();
            final Label ok = new Label();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "throwOnCall", "Z");
            mv.visitJumpInsn(Opcodes.IFEQ, ok);
            mv.visitTypeInsn(Opcodes.NEW, "java/lang/RuntimeException");
            mv.visitInsn(Opcodes.DUP);
            mv.visitLdcInsn("host failure");
            mv.visitMethodInsn(
                    Opcodes.INVOKESPECIAL, "java/lang/RuntimeException", "<init>", "(Ljava/lang/String;)V", false);
            mv.visitInsn(Opcodes.ATHROW);
            mv.visitLabel(ok);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        final MethodVisitor undoRedoTo = cw.visitMethod(Opcodes.ACC_PUBLIC, "undoRedoTo", "(I)V", null, null);
        undoRedoTo.visitCode();
        undoRedoTo.visitVarInsn(Opcodes.ALOAD, 0);
        undoRedoTo.visitVarInsn(Opcodes.ILOAD, 1);
        undoRedoTo.visitFieldInsn(Opcodes.PUTFIELD, internalName, "currentPos", "I");
        undoRedoTo.visitInsn(Opcodes.RETURN);
        undoRedoTo.visitMaxs(0, 0);
        undoRedoTo.visitEnd();

        final MethodVisitor createGroup = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "createGroupUndoForAllHistory",
                "(Ljava/lang/String;Z)Lcom/live2d/undo/GroupUndo;",
                null,
                null);
        createGroup.visitCode();
        final Label groupOk = new Label();
        createGroup.visitVarInsn(Opcodes.ALOAD, 0);
        createGroup.visitFieldInsn(Opcodes.GETFIELD, internalName, "throwOnCall", "Z");
        createGroup.visitJumpInsn(Opcodes.IFEQ, groupOk);
        createGroup.visitTypeInsn(Opcodes.NEW, "java/lang/RuntimeException");
        createGroup.visitInsn(Opcodes.DUP);
        createGroup.visitLdcInsn("group failure");
        createGroup.visitMethodInsn(
                Opcodes.INVOKESPECIAL, "java/lang/RuntimeException", "<init>", "(Ljava/lang/String;)V", false);
        createGroup.visitInsn(Opcodes.ATHROW);
        createGroup.visitLabel(groupOk);
        createGroup.visitVarInsn(Opcodes.ALOAD, 0);
        createGroup.visitFieldInsn(Opcodes.GETFIELD, internalName, "sentinelGroup", "L" + GROUP_UNDO_INTERNAL + ";");
        createGroup.visitInsn(Opcodes.ARETURN);
        createGroup.visitMaxs(0, 0);
        createGroup.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    void verifiedInstallerRetransformsAndRestoresOriginalBytecodeOnClose() throws Exception {
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        loader.define(AC_UNDOABLE_INTERNAL.replace('/', '.'), generateEmptyClass(AC_UNDOABLE_INTERNAL));
        loader.define(GROUP_UNDO_INTERNAL.replace('/', '.'), generateEmptyClass(GROUP_UNDO_INTERNAL));
        final String ownerInternal = "com/live2d/undo/CUndoManager";
        final byte[] originalBytes = generateCUndoManagerClass(ownerInternal);
        final Class<?> hostClass = loader.define(ownerInternal.replace('/', '.'), originalBytes);

        final VerifiedMemberResolver resolver = verifiedManagerResolver(ownerInternal, loader);

        final AtomicReference<ClassFileTransformer> activeTransformer = new AtomicReference<>();
        final AtomicReference<byte[]> currentBytes = new AtomicReference<>(originalBytes);
        final AtomicInteger retransformCalls = new AtomicInteger();

        final Instrumentation fakeInstrumentation = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported", "isModifiableClass" -> Boolean.TRUE;
                    case "getAllLoadedClasses" -> new Class<?>[] {hostClass};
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

        installer.install(NativeUndoManagerBridge.vetoIngress(), NativeUndoManagerBridge.observeIngress());
        assertTrue(installer.isInstalled());
        assertEquals(List.of(hostClass.getName()), installer.retransformedClassNames());
        assertEquals(1, retransformCalls.get());
        assertNotNull(System.getProperties().get(VerifiedNativeUndoManagerHookInstaller.CALLBACK_KEY));
        assertNotNull(System.getProperties().get(VerifiedNativeUndoManagerHookInstaller.OBSERVE_CALLBACK_KEY));
        assertTrue(currentBytes.get() != originalBytes, "install must transform bytecode");

        installer.close();
        assertFalse(installer.isInstalled());
        assertTrue(installer.retransformedClassNames().isEmpty());
        assertNull(System.getProperties().get(VerifiedNativeUndoManagerHookInstaller.CALLBACK_KEY));
        assertNull(System.getProperties().get(VerifiedNativeUndoManagerHookInstaller.OBSERVE_CALLBACK_KEY));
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
        loader.define(GROUP_UNDO_INTERNAL.replace('/', '.'), generateEmptyClass(GROUP_UNDO_INTERNAL));
        final String ownerInternal = "com/live2d/undo/CUndoManager";
        final byte[] originalBytes = generateCUndoManagerClass(ownerInternal);
        final Class<?> hostClass = loader.define(ownerInternal.replace('/', '.'), originalBytes);

        final VerifiedMemberResolver resolver = verifiedManagerResolver(ownerInternal, loader);

        final AtomicReference<ClassFileTransformer> activeTransformer = new AtomicReference<>();
        final AtomicBoolean modifiable = new AtomicBoolean(true);
        final AtomicInteger retransformCalls = new AtomicInteger();

        final Instrumentation fakeInstrumentation = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> Boolean.TRUE;
                    case "isModifiableClass" -> modifiable.get();
                    case "getAllLoadedClasses" -> new Class<?>[] {hostClass};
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
        installer.install(NativeUndoManagerBridge.vetoIngress(), NativeUndoManagerBridge.observeIngress());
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
                    installer.install(NativeUndoManagerBridge.vetoIngress(), NativeUndoManagerBridge.observeIngress());
                },
                "slot conflict must throw");
    }

    private static VerifiedMemberResolver verifiedManagerResolver(
            final String ownerInternal, final ClassLoader loader) {
        return TestVerifiedResolvers.create(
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
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                EditorHistoryIngressSelectorContract.MANAGER_CREATE_GROUP_UNDO_FOR_ALL_HISTORY_ALIAS,
                                ownerInternal,
                                "createGroupUndoForAllHistory",
                                "(Ljava/lang/String;Z)Lcom/live2d/undo/GroupUndo;",
                                StaticSelector.ACCESS_PUBLIC),
                        new StaticSelector(
                                EditorHistoryIngressSelectorContract.MANAGER_ENABLED_FIELD_ALIAS,
                                EditorHistoryIngressSelectorContract.MANAGER_ENABLED_FIELD_ALIAS,
                                StaticSelector.Kind.FIELD,
                                ownerInternal,
                                "enabled",
                                "Z",
                                Opcodes.ACC_PRIVATE,
                                StaticSelector.ACCESS_STATIC),
                        new StaticSelector(
                                EditorHistoryIngressSelectorContract.MANAGER_CURRENT_POS_FIELD_ALIAS,
                                EditorHistoryIngressSelectorContract.MANAGER_CURRENT_POS_FIELD_ALIAS,
                                StaticSelector.Kind.FIELD,
                                ownerInternal,
                                "currentPos",
                                "I",
                                Opcodes.ACC_PRIVATE,
                                StaticSelector.ACCESS_STATIC)),
                loader);
    }

    @Test
    void bridgeQueuesWeakReferencesDrainsInOrderAndEnforcesBounds() {
        final AtomicInteger drainRequests = new AtomicInteger();
        NativeUndoManagerBridge.bind(drainRequests::incrementAndGet);

        final Object manager = new Object();
        final Object edit = new Object();
        NativeUndoManagerBridge.observeIngress().accept(manager, edit);
        NativeUndoManagerBridge.observeIngress().accept(manager, NativeUndoManagerBridge.OP_UNDO);
        NativeUndoManagerBridge.observeIngress().accept(manager, NativeUndoManagerBridge.OP_REDO);
        NativeUndoManagerBridge.observeIngress().accept(manager, NativeUndoManagerBridge.OP_CLEAR);
        NativeUndoManagerBridge.observeIngress().accept(manager, NativeUndoManagerBridge.OP_REVERT);
        NativeUndoManagerBridge.observeIngress().accept(manager, NativeUndoManagerBridge.OP_UNDO_REDO_TO);
        NativeUndoManagerBridge.observeIngress().accept(manager, NativeUndoManagerBridge.OP_GROUP_CLEAR);

        assertEquals(7, drainRequests.get());
        assertEquals(7, NativeUndoManagerBridge.pendingCount());

        final List<NativeUndoManagerBridge.DrainedEvent> drained = new ArrayList<>();
        final int count = NativeUndoManagerBridge.drain(drained::add);
        assertEquals(7, count);
        assertEquals(0, NativeUndoManagerBridge.pendingCount());
        assertEquals(NativeUndoManagerBridge.Operation.ADD_EDIT, drained.get(0).operation());
        assertSame(edit, drained.get(0).edit().orElseThrow());
        assertEquals(NativeUndoManagerBridge.Operation.UNDO, drained.get(1).operation());
        assertEquals(NativeUndoManagerBridge.Operation.REDO, drained.get(2).operation());
        assertEquals(NativeUndoManagerBridge.Operation.CLEAR, drained.get(3).operation());
        assertEquals(NativeUndoManagerBridge.Operation.REVERT, drained.get(4).operation());
        assertEquals(
                NativeUndoManagerBridge.Operation.UNDO_REDO_TO, drained.get(5).operation());
        assertEquals(
                NativeUndoManagerBridge.Operation.GROUP_CLEAR, drained.get(6).operation());

        // Bounded queue enforcement
        for (int i = 0; i < NativeUndoManagerBridge.MAX_PENDING + 10; i++) {
            NativeUndoManagerBridge.observeIngress().accept(manager, NativeUndoManagerBridge.OP_UNDO);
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

        NativeUndoManagerBridge.observeIngress().accept(primary, edit);
        NativeUndoManagerBridge.observeIngress().accept(primary, NativeUndoManagerBridge.OP_UNDO);
        NativeUndoManagerBridge.observeIngress().accept(primary, NativeUndoManagerBridge.OP_REDO);
        NativeUndoManagerBridge.observeIngress().accept(primary, NativeUndoManagerBridge.OP_CLEAR);
        NativeUndoManagerBridge.observeIngress().accept(primary, NativeUndoManagerBridge.OP_REVERT);
        NativeUndoManagerBridge.observeIngress().accept(primary, NativeUndoManagerBridge.OP_UNDO_REDO_TO);
        NativeUndoManagerBridge.observeIngress().accept(primary, NativeUndoManagerBridge.OP_GROUP_CLEAR);

        assertEquals(0, drainRequests.get(), "primary manager events must not trigger EDT drain requests");
        assertEquals(0, NativeUndoManagerBridge.pendingCount(), "primary manager events must not enqueue");
        assertEquals(7L, NativeUndoManagerBridge.primarySkippedCount());

        NativeUndoManagerBridge.observeIngress().accept(standalone, edit);
        NativeUndoManagerBridge.observeIngress().accept(standalone, NativeUndoManagerBridge.OP_UNDO);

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

        NativeUndoManagerBridge.observeIngress().accept(primary, NativeUndoManagerBridge.OP_UNDO);
        assertEquals(3, drainRequests.get());
        assertEquals(1, NativeUndoManagerBridge.pendingCount());

        NativeUndoManagerBridge.setPrimaryManager(primary);
        NativeUndoManagerBridge.unbind();
        assertFalse(NativeUndoManagerBridge.isPrimaryManager(primary));
        assertEquals(0, NativeUndoManagerBridge.pendingCount());
    }

    @Test
    @ReviewedCubismArtifactTest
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
                    fullMethodTargets(),
                    ENABLED_FIELD,
                    CURRENT_POS_FIELD,
                    loader,
                    TEST_CALLBACK_KEY,
                    TEST_OBSERVE_CALLBACK_KEY);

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
        assertEquals(
                ReviewedHostArtifacts.reviewedCubismVersions().size(),
                verifiedVersions,
                "all reviewed Cubism JARs should be verified");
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
        cw.visitField(Opcodes.ACC_PRIVATE, "enabled", "Z", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE, "currentPos", "I", null, null).visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitInsn(Opcodes.ICONST_1);
        init.visitFieldInsn(Opcodes.PUTFIELD, internalName, "enabled", "Z");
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
        undoRedoTo.visitVarInsn(Opcodes.ALOAD, 0);
        undoRedoTo.visitVarInsn(Opcodes.ILOAD, 1);
        undoRedoTo.visitFieldInsn(Opcodes.PUTFIELD, internalName, "currentPos", "I");
        undoRedoTo.visitInsn(Opcodes.RETURN);
        undoRedoTo.visitMaxs(0, 0);
        undoRedoTo.visitEnd();

        final MethodVisitor createGroup = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "createGroupUndoForAllHistory",
                "(Ljava/lang/String;Z)Lcom/live2d/undo/GroupUndo;",
                null,
                null);
        createGroup.visitCode();
        createGroup.visitTypeInsn(Opcodes.NEW, GROUP_UNDO_INTERNAL);
        createGroup.visitInsn(Opcodes.DUP);
        createGroup.visitMethodInsn(Opcodes.INVOKESPECIAL, GROUP_UNDO_INTERNAL, "<init>", "()V", false);
        createGroup.visitInsn(Opcodes.ARETURN);
        createGroup.visitMaxs(0, 0);
        createGroup.visitEnd();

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
