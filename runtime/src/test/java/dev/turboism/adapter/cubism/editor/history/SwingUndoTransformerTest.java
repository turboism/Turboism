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
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import java.awt.Button;
import java.awt.event.KeyEvent;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
        SwingUndoBridge.reset();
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
        final SwingUndoTransformer transformer = singleTargetTransformer(ownerInternal, targets, loader, null, null);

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
                    case "getAllLoadedClasses" -> new Class<?>[] {hostClass};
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

        // Re-install and verify close skips restoreOrDefer when no modifiable classes remain
        installer.install(SwingUndoBridge.ingress());
        assertTrue(installer.isInstalled());
        try (BatchRetransform.RestoreBatch batch = BatchRetransform.beginRestoreBatch(inst -> inst)) {
            batch.beginOwner("swing-undo");
            installer.close();
            assertTrue(batch.endOwner(), "modifiable class must enqueue restoration into active restore batch");
            batch.flush(null, null);
        }
        assertFalse(installer.isInstalled());
        assertEquals(4, retransformCalls.get());
    }

    @Test
    void addEditGuardSkipsCallbackWhenRecordingDisabledOrReturningFalseAndHooksEndGroup() throws Exception {
        final String ownerInternal = "jp/noids/ui/l/n";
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
        final SwingUndoTransformer transformer = singleTargetTransformer(ownerInternal, targets, loader, "c", "Z");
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
    void rejectsMismatchedRecordingEnabledFieldSelectorFailClosed() {
        final String ownerInternal = "jp/noids/ui/l/n";
        final byte[] originalBytes = generateSwingUndoManagerClass(ownerInternal);
        final List<SwingUndoTransformer.MethodTarget> targets = List.of(new SwingUndoTransformer.MethodTarget(
                "addEdit", "(Ljavax/swing/undo/UndoableEdit;)Z", SwingUndoBridge.OP_ADD_EDIT));
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final SwingUndoTransformer mismatchedField =
                singleTargetTransformer(ownerInternal, targets, loader, "wrongField", "Z");
        assertNull(mismatchedField.transform(null, loader, ownerInternal, null, null, originalBytes));
    }

    @Test
    void rejectsStaticRecordingEnabledFieldSelectorFailClosed() {
        final String ownerInternal = "jp/noids/ui/l/z";
        final byte[] originalBytes = generateSwingUndoManagerClass(ownerInternal, "r", Opcodes.ACC_STATIC);
        final List<SwingUndoTransformer.MethodTarget> targets = List.of(new SwingUndoTransformer.MethodTarget(
                "addEdit", "(Ljavax/swing/undo/UndoableEdit;)Z", SwingUndoBridge.OP_ADD_EDIT));
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final SwingUndoTransformer staticFieldTransformer =
                singleTargetTransformer(ownerInternal, targets, loader, "r", "Z");
        assertNull(staticFieldTransformer.transform(null, loader, ownerInternal, null, null, originalBytes));
    }

    @Test
    void addEditGuardSupportsReobfuscatedOwnerAndRecordingFieldSelector() throws Exception {
        final String ownerInternal = "jp/noids/ui/l/z";
        final String recordingFieldName = "r";
        final byte[] originalBytes = generateSwingUndoManagerClass(ownerInternal, recordingFieldName, 0);

        final List<SwingUndoTransformer.MethodTarget> targets = List.of(
                new SwingUndoTransformer.MethodTarget(
                        "addEdit", "(Ljavax/swing/undo/UndoableEdit;)Z", SwingUndoBridge.OP_ADD_EDIT),
                new SwingUndoTransformer.MethodTarget("undo", "()V", SwingUndoBridge.OP_UNDO));

        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final SwingUndoTransformer transformer =
                singleTargetTransformer(ownerInternal, targets, loader, recordingFieldName, "Z");
        final byte[] patchedBytes = transformer.transform(null, loader, ownerInternal, null, null, originalBytes);
        assertNotNull(patchedBytes, "non-baseline owner and recording field selector must transform");
        assertNull(
                transformer.transform(null, loader, ownerInternal, null, null, patchedBytes),
                "re-obfuscated target transform must be idempotent");

        final Class<?> patchedClass = loader.define(ownerInternal.replace('/', '.'), patchedBytes);
        final UndoManager manager =
                (UndoManager) patchedClass.getDeclaredConstructor().newInstance();
        final Field recordingField = patchedClass.getDeclaredField(recordingFieldName);
        recordingField.setAccessible(true);

        final List<Object[]> calls = new ArrayList<>();
        System.getProperties().put(TEST_CALLBACK_KEY, (BiConsumer<Object, Object>)
                (mgr, payload) -> calls.add(new Object[] {mgr, payload}));

        // Recording disabled (r == false): callback must be skipped
        recordingField.setBoolean(manager, false);
        assertTrue(manager.addEdit(new AbstractUndoableEdit() {}));
        assertTrue(calls.isEmpty(), "addEdit must skip callback when re-obfuscated recording field is false");

        // Recording enabled (r == true): callback must fire
        recordingField.setBoolean(manager, true);
        final UndoableEdit recordedEdit = new AbstractUndoableEdit() {};
        assertTrue(manager.addEdit(recordedEdit));
        assertEquals(1, calls.size());
        assertSame(manager, calls.get(0)[0]);
        assertSame(recordedEdit, calls.get(0)[1]);
    }

    @Test
    void normalReturnHooksSkipCallbacksWhenUndoRedoThrowExceptions() throws Exception {
        final String ownerInternal = "jp/noids/ui/l/n";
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
        final SwingUndoTransformer transformer = singleTargetTransformer(ownerInternal, targets, loader, "c", "Z");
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

    @Test
    void verifiedInstallerVersionGatingHooksCheckboxEditorOn5203AndBatchHandlersOn5305() throws Exception {
        // 1. Cubism 5.2.03: checkbox editor uses stopCellEditing()Z; param-dialog batch handlers are NOT authorized
        final ByteArrayClassLoader loader5203 = new ByteArrayClassLoader();
        final VerifiedMemberResolver resolver5203 = EditorSwingHistorySliceLoader.loadForVersion("5.2.03", loader5203)
                .orElseThrow();
        assertTrue(resolver5203.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                EditorSwingHistorySliceLoader.TABLE_HOOK_ALIASES));
        assertFalse(resolver5203.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                EditorSwingHistorySliceLoader.TABLE_PARAM_DIALOG_BATCH_HOOK_ALIASES));

        final StaticSelector checkbox5203 =
                resolver5203.verifiedSelector(EditorSwingHistorySliceLoader.TABLE_CHECKBOX_EDITOR_COMMIT_EDIT_ALIAS);
        assertEquals("stopCellEditing", checkbox5203.memberName());
        assertEquals("()Z", checkbox5203.descriptor());

        final String primary5203Owner = resolver5203
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Map<String, byte[]> originals5203 = new LinkedHashMap<>();
        originals5203.put(primary5203Owner, generateSwingUndoManagerClass(primary5203Owner));
        originals5203.put(
                checkbox5203.ownerInternalName(),
                generateAddEditCallerClass(
                        checkbox5203.ownerInternalName(), checkbox5203.memberName(), checkbox5203.descriptor()));
        for (final Map.Entry<String, byte[]> entry : originals5203.entrySet()) {
            loader5203.define(entry.getKey().replace('/', '.'), entry.getValue());
        }

        final Map<String, byte[]> transformed5203 = new LinkedHashMap<>();
        final Instrumentation inst5203 = createMultiClassInstrumentation(loader5203, originals5203, transformed5203);
        final VerifiedSwingUndoHookInstaller installer5203 =
                VerifiedSwingUndoHookInstaller.fromVerifiedResolver(inst5203, resolver5203, loader5203);

        final List<Object[]> calls5203 = new ArrayList<>();
        installer5203.install((mgr, payload) -> calls5203.add(new Object[] {mgr, payload}));
        try {
            assertEquals(2, installer5203.retransformedClassNames().size());
            assertTrue(transformed5203.containsKey(checkbox5203.ownerInternalName()));

            // Execute transformed checkbox editor bytecode in an isolated loader
            final ByteArrayClassLoader execLoader = new ByteArrayClassLoader();
            final Class<?> patchedCheckbox = execLoader.define(
                    checkbox5203.ownerInternalName().replace('/', '.'),
                    transformed5203.get(checkbox5203.ownerInternalName()));
            final UndoManager manager = new UndoManager();
            final UndoableEdit edit = new AbstractUndoableEdit() {};
            final Object editor = patchedCheckbox
                    .getDeclaredConstructor(UndoManager.class, UndoableEdit.class)
                    .newInstance(manager, edit);
            assertEquals(
                    Boolean.TRUE,
                    patchedCheckbox.getMethod(checkbox5203.memberName()).invoke(editor));
            assertEquals(1, calls5203.size());
            assertSame(manager, calls5203.get(0)[0]);
            assertSame(edit, calls5203.get(0)[1]);
        } finally {
            installer5203.close();
        }

        // 2. Cubism 5.3.05: checkbox editor uses a(Z)Z; param-dialog batch check/uncheck handlers ARE authorized
        final ByteArrayClassLoader loader5305 = new ByteArrayClassLoader();
        final VerifiedMemberResolver resolver5305 = EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader5305)
                .orElseThrow();
        assertTrue(resolver5305.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                EditorSwingHistorySliceLoader.TABLE_HOOK_ALIASES));
        assertTrue(resolver5305.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                EditorSwingHistorySliceLoader.TABLE_PARAM_DIALOG_BATCH_HOOK_ALIASES));

        final StaticSelector checkbox5305 =
                resolver5305.verifiedSelector(EditorSwingHistorySliceLoader.TABLE_CHECKBOX_EDITOR_COMMIT_EDIT_ALIAS);
        assertEquals("a", checkbox5305.memberName());
        assertEquals("(Z)Z", checkbox5305.descriptor());
        final StaticSelector batchCheck = resolver5305.verifiedSelector(
                EditorSwingHistorySliceLoader.TABLE_PARAM_DIALOG_BATCH_CHECK_INVOKE_ALIAS);
        final StaticSelector batchUncheck = resolver5305.verifiedSelector(
                EditorSwingHistorySliceLoader.TABLE_PARAM_DIALOG_BATCH_UNCHECK_INVOKE_ALIAS);

        final String eventInternal = extractSingleObjectArgInternalName(batchCheck.descriptor());
        assertEquals(eventInternal, extractSingleObjectArgInternalName(batchUncheck.descriptor()));
        final byte[] eventBytes = generateMarkerClass(eventInternal);
        loader5305.define(eventInternal.replace('/', '.'), eventBytes);

        final String primary5305Owner = resolver5305
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Map<String, byte[]> originals5305 = new LinkedHashMap<>();
        originals5305.put(primary5305Owner, generateSwingUndoManagerClass(primary5305Owner));
        originals5305.put(
                checkbox5305.ownerInternalName(),
                generateAddEditCallerClass(
                        checkbox5305.ownerInternalName(), checkbox5305.memberName(), checkbox5305.descriptor()));
        originals5305.put(
                batchCheck.ownerInternalName(),
                generateAddEditCallerClass(
                        batchCheck.ownerInternalName(), batchCheck.memberName(), batchCheck.descriptor()));
        originals5305.put(
                batchUncheck.ownerInternalName(),
                generateAddEditCallerClass(
                        batchUncheck.ownerInternalName(), batchUncheck.memberName(), batchUncheck.descriptor()));
        for (final Map.Entry<String, byte[]> entry : originals5305.entrySet()) {
            loader5305.define(entry.getKey().replace('/', '.'), entry.getValue());
        }

        final Map<String, byte[]> transformed5305 = new LinkedHashMap<>();
        final Instrumentation inst5305 = createMultiClassInstrumentation(loader5305, originals5305, transformed5305);
        final VerifiedSwingUndoHookInstaller installer5305 =
                VerifiedSwingUndoHookInstaller.fromVerifiedResolver(inst5305, resolver5305, loader5305);

        final List<Object[]> calls5305 = new ArrayList<>();
        installer5305.install((mgr, payload) -> calls5305.add(new Object[] {mgr, payload}));
        try {
            assertEquals(4, installer5305.retransformedClassNames().size());
            assertTrue(transformed5305.containsKey(checkbox5305.ownerInternalName()));
            assertTrue(transformed5305.containsKey(batchCheck.ownerInternalName()));
            assertTrue(transformed5305.containsKey(batchUncheck.ownerInternalName()));

            final ByteArrayClassLoader execLoader = new ByteArrayClassLoader();
            final Class<?> eventClass = execLoader.define(eventInternal.replace('/', '.'), eventBytes);
            final Object eventObj = eventClass.getDeclaredConstructor().newInstance();

            final Class<?> patchedCheckbox = execLoader.define(
                    checkbox5305.ownerInternalName().replace('/', '.'),
                    transformed5305.get(checkbox5305.ownerInternalName()));
            final Class<?> patchedBatchCheck = execLoader.define(
                    batchCheck.ownerInternalName().replace('/', '.'),
                    transformed5305.get(batchCheck.ownerInternalName()));
            final Class<?> patchedBatchUncheck = execLoader.define(
                    batchUncheck.ownerInternalName().replace('/', '.'),
                    transformed5305.get(batchUncheck.ownerInternalName()));

            final UndoManager manager = new UndoManager();
            final UndoableEdit checkboxEdit = new AbstractUndoableEdit() {};
            final UndoableEdit batchCheckEdit = new AbstractUndoableEdit() {};
            final UndoableEdit batchUncheckEdit = new AbstractUndoableEdit() {};

            final Object checkboxInst = patchedCheckbox
                    .getDeclaredConstructor(UndoManager.class, UndoableEdit.class)
                    .newInstance(manager, checkboxEdit);
            assertEquals(
                    Boolean.TRUE,
                    patchedCheckbox
                            .getMethod(checkbox5305.memberName(), boolean.class)
                            .invoke(checkboxInst, true));

            final Object batchCheckInst = patchedBatchCheck
                    .getDeclaredConstructor(UndoManager.class, UndoableEdit.class)
                    .newInstance(manager, batchCheckEdit);
            patchedBatchCheck.getMethod(batchCheck.memberName(), eventClass).invoke(batchCheckInst, eventObj);

            final Object batchUncheckInst = patchedBatchUncheck
                    .getDeclaredConstructor(UndoManager.class, UndoableEdit.class)
                    .newInstance(manager, batchUncheckEdit);
            patchedBatchUncheck.getMethod(batchUncheck.memberName(), eventClass).invoke(batchUncheckInst, eventObj);

            assertEquals(3, calls5305.size());
            assertSame(manager, calls5305.get(0)[0]);
            assertSame(checkboxEdit, calls5305.get(0)[1]);
            assertSame(manager, calls5305.get(1)[0]);
            assertSame(batchCheckEdit, calls5305.get(1)[1]);
            assertSame(manager, calls5305.get(2)[0]);
            assertSame(batchUncheckEdit, calls5305.get(2)[1]);
        } finally {
            installer5305.close();
        }
    }

    @Test
    void checkboxAndBatchAddEditHooksKeepShadowUndoStackCursorInSyncWithUndoRedo() throws Exception {
        final String tableOwner = "dev/turboism/test/SyntheticTableKeyHandler";
        final String checkboxOwner = "dev/turboism/test/SyntheticCheckboxEditor";
        final String batchCheckOwner = "dev/turboism/test/SyntheticParamBatchCheck";
        final String batchUncheckOwner = "dev/turboism/test/SyntheticParamBatchUncheck";
        final String eventOwner = "dev/turboism/test/SyntheticParamUiEvent";
        final String eventDesc = "(L" + eventOwner + ";)V";

        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final Class<?> eventClass = loader.define(eventOwner.replace('/', '.'), generateMarkerClass(eventOwner));
        final Object eventObj = eventClass.getDeclaredConstructor().newInstance();

        final SwingUndoTransformer transformer = new SwingUndoTransformer(
                List.of(
                        new SwingUndoTransformer.ClassTarget(
                                tableOwner,
                                List.of(),
                                List.of(
                                        new SwingUndoTransformer.CallSiteTarget(
                                                "processKeyEvent",
                                                "(Ljava/awt/event/KeyEvent;)V",
                                                "javax/swing/undo/UndoManager",
                                                "undo",
                                                "()V",
                                                SwingUndoBridge.OP_UNDO,
                                                false),
                                        new SwingUndoTransformer.CallSiteTarget(
                                                "processKeyEvent",
                                                "(Ljava/awt/event/KeyEvent;)V",
                                                "javax/swing/undo/UndoManager",
                                                "redo",
                                                "()V",
                                                SwingUndoBridge.OP_REDO,
                                                false))),
                        new SwingUndoTransformer.ClassTarget(
                                checkboxOwner,
                                List.of(),
                                List.of(new SwingUndoTransformer.CallSiteTarget(
                                        "a",
                                        "(Z)Z",
                                        "javax/swing/undo/UndoManager",
                                        "addEdit",
                                        "(Ljavax/swing/undo/UndoableEdit;)Z",
                                        SwingUndoBridge.OP_ADD_EDIT,
                                        true))),
                        new SwingUndoTransformer.ClassTarget(
                                batchCheckOwner,
                                List.of(),
                                List.of(new SwingUndoTransformer.CallSiteTarget(
                                        "a",
                                        eventDesc,
                                        "javax/swing/undo/UndoManager",
                                        "addEdit",
                                        "(Ljavax/swing/undo/UndoableEdit;)Z",
                                        SwingUndoBridge.OP_ADD_EDIT,
                                        true))),
                        new SwingUndoTransformer.ClassTarget(
                                batchUncheckOwner,
                                List.of(),
                                List.of(new SwingUndoTransformer.CallSiteTarget(
                                        "a",
                                        eventDesc,
                                        "javax/swing/undo/UndoManager",
                                        "addEdit",
                                        "(Ljavax/swing/undo/UndoableEdit;)Z",
                                        SwingUndoBridge.OP_ADD_EDIT,
                                        true)))),
                loader,
                TEST_CALLBACK_KEY);

        final byte[] patchedTable =
                transformer.transform(null, loader, tableOwner, null, null, generateTableKeyHandlerClass(tableOwner));
        final byte[] patchedCheckbox = transformer.transform(
                null, loader, checkboxOwner, null, null, generateAddEditCallerClass(checkboxOwner, "a", "(Z)Z"));
        final byte[] patchedBatchCheck = transformer.transform(
                null, loader, batchCheckOwner, null, null, generateAddEditCallerClass(batchCheckOwner, "a", eventDesc));
        final byte[] patchedBatchUncheck = transformer.transform(
                null,
                loader,
                batchUncheckOwner,
                null,
                null,
                generateAddEditCallerClass(batchUncheckOwner, "a", eventDesc));
        assertNotNull(patchedTable);
        assertNotNull(patchedCheckbox);
        assertNotNull(patchedBatchCheck);
        assertNotNull(patchedBatchUncheck);
        assertEquals(4L, transformer.successfulTransformationCount());

        final Class<?> tableClass = loader.define(tableOwner.replace('/', '.'), patchedTable);
        final Class<?> checkboxClass = loader.define(checkboxOwner.replace('/', '.'), patchedCheckbox);
        final Class<?> batchCheckClass = loader.define(batchCheckOwner.replace('/', '.'), patchedBatchCheck);
        final Class<?> batchUncheckClass = loader.define(batchUncheckOwner.replace('/', '.'), patchedBatchUncheck);

        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final String primaryOwner = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        loader.define(primaryOwner.replace('/', '.'), generateSwingUndoManagerClass(primaryOwner));
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 10L, () -> Optional.of(swingResolver));

        try (SwingUndoIngress ingress =
                new SwingUndoIngress(swingResolver, provider, (op, origin, subject, label) -> {}, Runnable::run)) {
            ingress.attach();
            System.getProperties().put(TEST_CALLBACK_KEY, SwingUndoBridge.ingress());

            final UndoManager standardManager = new UndoManager();
            final UndoableEdit checkboxEdit = new AbstractUndoableEdit() {};
            final UndoableEdit batchCheckEdit = new AbstractUndoableEdit() {};
            final UndoableEdit batchUncheckEdit = new AbstractUndoableEdit() {};

            final Object table =
                    tableClass.getDeclaredConstructor(UndoManager.class).newInstance(standardManager);
            final Object checkbox = checkboxClass
                    .getDeclaredConstructor(UndoManager.class, UndoableEdit.class)
                    .newInstance(standardManager, checkboxEdit);
            final Object batchCheck = batchCheckClass
                    .getDeclaredConstructor(UndoManager.class, UndoableEdit.class)
                    .newInstance(standardManager, batchCheckEdit);
            final Object batchUncheck = batchUncheckClass
                    .getDeclaredConstructor(UndoManager.class, UndoableEdit.class)
                    .newInstance(standardManager, batchUncheckEdit);

            final Method processKeyEvent = tableClass.getMethod("processKeyEvent", KeyEvent.class);

            // 1. Checkbox edit + batch check + batch uncheck -> 3 edits, cursor at 3
            assertEquals(
                    Boolean.TRUE, checkboxClass.getMethod("a", boolean.class).invoke(checkbox, true));
            batchCheckClass.getMethod("a", eventClass).invoke(batchCheck, eventObj);
            batchUncheckClass.getMethod("a", eventClass).invoke(batchUncheck, eventObj);

            HistorySnapshot snap = provider.swingSnapshot(standardManager, swingResolver);
            assertEquals(HistorySnapshot.Availability.AVAILABLE, snap.availability());
            assertEquals(3, snap.entries().size());
            assertEquals(3, snap.position());
            assertTrue(snap.canUndo());
            assertFalse(snap.canRedo());

            // 2. Undo twice via E.processKeyEvent (null event = undo) -> cursor at 1
            processKeyEvent.invoke(table, new Object[] {null});
            snap = provider.swingSnapshot(standardManager, swingResolver);
            assertEquals(3, snap.entries().size());
            assertEquals(2, snap.position());
            assertTrue(snap.canUndo());
            assertTrue(snap.canRedo());

            processKeyEvent.invoke(table, new Object[] {null});
            snap = provider.swingSnapshot(standardManager, swingResolver);
            assertEquals(3, snap.entries().size());
            assertEquals(1, snap.position());
            assertTrue(snap.canUndo());
            assertTrue(snap.canRedo());

            // 3. Redo once via E.processKeyEvent (non-null event = redo) -> cursor at 2
            final KeyEvent redoKey = new KeyEvent(new Button(), KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_Y, 'y');
            processKeyEvent.invoke(table, redoKey);
            snap = provider.swingSnapshot(standardManager, swingResolver);
            assertEquals(3, snap.entries().size());
            assertEquals(2, snap.position());
            assertTrue(snap.canUndo());
            assertTrue(snap.canRedo());
        }
    }

    @Test
    void verifiedInstallerHooksAllFourMovieLazyPrimitiveUndoMethodsAndSkipsOnException() throws Exception {
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        assertTrue(resolver.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                EditorSwingHistorySliceLoader.LAZY_PRIMITIVE_AFTER_UNDO_HOOK_ALIASES));

        final List<String> undoAliases = List.of(
                EditorSwingHistorySliceLoader.MOVIE_START_EDIT_UNDO_ALIAS,
                EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_UNDO_ALIAS,
                EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_UNDO_ALIAS,
                EditorSwingHistorySliceLoader.MOVIE_EDITOR_SCENE_BOUNDS_EDIT_UNDO_ALIAS);

        final String primaryOwner = resolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Map<String, byte[]> originals = new LinkedHashMap<>();
        originals.put(primaryOwner, generateSwingUndoManagerClass(primaryOwner));
        for (final String alias : undoAliases) {
            final StaticSelector sel = resolver.verifiedSelector(alias);
            assertEquals("undo", sel.memberName());
            assertEquals("()V", sel.descriptor());
            originals.put(sel.ownerInternalName(), generateLazyPrimitiveMovieEditClass(sel.ownerInternalName()));
        }
        for (final Map.Entry<String, byte[]> entry : originals.entrySet()) {
            loader.define(entry.getKey().replace('/', '.'), entry.getValue());
        }

        final Map<String, byte[]> transformed = new LinkedHashMap<>();
        final Instrumentation inst = createMultiClassInstrumentation(loader, originals, transformed);
        final VerifiedSwingUndoHookInstaller installer =
                VerifiedSwingUndoHookInstaller.fromVerifiedResolver(inst, resolver, loader);

        installer.install(SwingUndoBridge.ingress());
        try {
            assertEquals(5, installer.retransformedClassNames().size());
            final ByteArrayClassLoader execLoader = new ByteArrayClassLoader();
            for (final String alias : undoAliases) {
                final String ownerInternal = resolver.verifiedSelector(alias).ownerInternalName();
                final byte[] patchedBytes = transformed.get(ownerInternal);
                assertNotNull(patchedBytes, "movie edit class must be transformed: " + ownerInternal);
                final Class<?> editClass = execLoader.define(ownerInternal.replace('/', '.'), patchedBytes);

                // 1) Normal return marks the edit synchronously without enqueueing into SwingUndoBridge
                final UndoableEdit normalEdit =
                        (UndoableEdit) editClass.getDeclaredConstructor().newInstance();
                assertFalse(SwingUndoBridge.wasLazyPrimitiveAfterPopulated(normalEdit));
                normalEdit.undo();
                assertTrue(
                        SwingUndoBridge.wasLazyPrimitiveAfterPopulated(normalEdit),
                        "normal undo() return must mark " + ownerInternal);
                assertEquals(0, SwingUndoBridge.pendingCount(), "OP_LAZY_PRIMITIVE_POPULATED must not enqueue");
                assertEquals(0L, SwingUndoBridge.notificationCount(), "OP_LAZY_PRIMITIVE_POPULATED must not schedule");

                // 2) CannotUndoException (undo after die()) must NOT fire normal-return hook
                final UndoableEdit deadEdit =
                        (UndoableEdit) editClass.getDeclaredConstructor().newInstance();
                deadEdit.die();
                assertThrows(CannotUndoException.class, deadEdit::undo);
                assertFalse(
                        SwingUndoBridge.wasLazyPrimitiveAfterPopulated(deadEdit),
                        "CannotUndoException must not mark " + ownerInternal);

                // 3) Internal exception (calls die() and rethrows) must NOT fire normal-return hook
                final UndoableEdit failingEdit =
                        (UndoableEdit) editClass.getDeclaredConstructor().newInstance();
                final Field failField = editClass.getDeclaredField("failNextUndo");
                failField.setBoolean(failingEdit, true);
                assertThrows(IllegalStateException.class, failingEdit::undo);
                assertFalse(
                        SwingUndoBridge.wasLazyPrimitiveAfterPopulated(failingEdit),
                        "throwing undo() must not mark " + ownerInternal);
            }
        } finally {
            installer.close();
        }
    }

    @Test
    void verifiedInstallerDegradesGracefullyWhenLazyPrimitiveUndoHooksUnauthorized() throws Exception {
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final VerifiedMemberResolver fullResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final List<StaticSelector> requiredOnlySelectors = EditorSwingHistorySliceLoader.REQUIRED_HOOK_ALIASES.stream()
                .map(fullResolver::verifiedSelector)
                .toList();
        final VerifiedMemberResolver minimalResolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS),
                requiredOnlySelectors,
                loader);
        assertFalse(minimalResolver.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                EditorSwingHistorySliceLoader.LAZY_PRIMITIVE_AFTER_UNDO_HOOK_ALIASES));

        final String primaryOwner = fullResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final String movieEditOwner = fullResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_UNDO_ALIAS)
                .ownerInternalName();
        final Map<String, byte[]> originals = new LinkedHashMap<>();
        originals.put(primaryOwner, generateSwingUndoManagerClass(primaryOwner));
        originals.put(movieEditOwner, generateLazyPrimitiveMovieEditClass(movieEditOwner));
        for (final Map.Entry<String, byte[]> entry : originals.entrySet()) {
            loader.define(entry.getKey().replace('/', '.'), entry.getValue());
        }

        final Map<String, byte[]> transformed = new LinkedHashMap<>();
        final Instrumentation inst = createMultiClassInstrumentation(loader, originals, transformed);
        final VerifiedSwingUndoHookInstaller installer =
                VerifiedSwingUndoHookInstaller.fromVerifiedResolver(inst, minimalResolver, loader);
        installer.install(SwingUndoBridge.ingress());
        try {
            assertEquals(List.of(primaryOwner.replace('/', '.')), installer.retransformedClassNames());
            assertFalse(transformed.containsKey(movieEditOwner));
        } finally {
            installer.close();
        }
    }

    private static byte[] generateLazyPrimitiveMovieEditClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "javax/swing/undo/AbstractUndoableEdit", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "failNextUndo", "Z", null, null).visitEnd();

        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/AbstractUndoableEdit", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        // public void undo(): super.undo(); if (failNextUndo) { die(); throw new IllegalStateException("boom"); }
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "undo", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/AbstractUndoableEdit", "undo", "()V", false);
        final Label normalReturn = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "failNextUndo", "Z");
        mv.visitJumpInsn(Opcodes.IFEQ, normalReturn);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, internalName, "die", "()V", false);
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalStateException");
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("simulated movie edit undo failure");
        mv.visitMethodInsn(
                Opcodes.INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
        mv.visitInsn(Opcodes.ATHROW);
        mv.visitLabel(normalReturn);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(3, 1);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Instrumentation createMultiClassInstrumentation(
            final ClassLoader loader,
            final Map<String, byte[]> originalsByInternalName,
            final Map<String, byte[]> transformedByInternalName) {
        final AtomicReference<ClassFileTransformer> activeTransformer = new AtomicReference<>();
        return (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported", "isModifiableClass" -> Boolean.TRUE;
                    case "getAllLoadedClasses" ->
                        originalsByInternalName.keySet().stream()
                                .map(internal -> {
                                    try {
                                        return Class.forName(internal.replace('/', '.'), false, loader);
                                    } catch (final ClassNotFoundException e) {
                                        throw new AssertionError(e);
                                    }
                                })
                                .toArray(Class<?>[]::new);
                    case "addTransformer" -> {
                        activeTransformer.set((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> activeTransformer.compareAndSet((ClassFileTransformer) args[0], null);
                    case "retransformClasses" -> {
                        final ClassFileTransformer transformer = activeTransformer.get();
                        final Class<?>[] classes = (Class<?>[]) args[0];
                        for (final Class<?> clazz : classes) {
                            final String internal = clazz.getName().replace('.', '/');
                            final byte[] original = originalsByInternalName.get(internal);
                            if (transformer != null) {
                                final byte[] transformed =
                                        transformer.transform(null, loader, internal, clazz, null, original);
                                transformedByInternalName.put(internal, transformed != null ? transformed : original);
                            } else {
                                transformedByInternalName.put(internal, original);
                            }
                        }
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static String extractSingleObjectArgInternalName(final String descriptor) {
        assertTrue(descriptor.startsWith("(L") && descriptor.endsWith(";)V"), "unexpected descriptor: " + descriptor);
        return descriptor.substring(2, descriptor.length() - 3);
    }

    private static byte[] generateMarkerClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateTableKeyHandlerClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "mgr", "Ljavax/swing/undo/UndoManager;", null, null)
                .visitEnd();

        MethodVisitor mv =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljavax/swing/undo/UndoManager;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitFieldInsn(Opcodes.PUTFIELD, internalName, "mgr", "Ljavax/swing/undo/UndoManager;");
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(2, 2);
        mv.visitEnd();

        // processKeyEvent(KeyEvent e): if (e == null) mgr.undo(); else mgr.redo();
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "processKeyEvent", "(Ljava/awt/event/KeyEvent;)V", null, null);
        mv.visitCode();
        final Label doRedo = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitJumpInsn(Opcodes.IFNONNULL, doRedo);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "mgr", "Ljavax/swing/undo/UndoManager;");
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "javax/swing/undo/UndoManager", "undo", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitLabel(doRedo);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "mgr", "Ljavax/swing/undo/UndoManager;");
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "javax/swing/undo/UndoManager", "redo", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(2, 2);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateAddEditCallerClass(
            final String internalName, final String methodName, final String methodDescriptor) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "mgr", "Ljavax/swing/undo/UndoManager;", null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "edit", "Ljavax/swing/undo/UndoableEdit;", null, null)
                .visitEnd();

        MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "<init>",
                "(Ljavax/swing/undo/UndoManager;Ljavax/swing/undo/UndoableEdit;)V",
                null,
                null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitFieldInsn(Opcodes.PUTFIELD, internalName, "mgr", "Ljavax/swing/undo/UndoManager;");
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitFieldInsn(Opcodes.PUTFIELD, internalName, "edit", "Ljavax/swing/undo/UndoableEdit;");
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(2, 3);
        mv.visitEnd();

        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, methodDescriptor, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "mgr", "Ljavax/swing/undo/UndoManager;");
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, internalName, "edit", "Ljavax/swing/undo/UndoableEdit;");
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "javax/swing/undo/UndoManager",
                "addEdit",
                "(Ljavax/swing/undo/UndoableEdit;)Z",
                false);
        if (methodDescriptor.endsWith(")V")) {
            mv.visitInsn(Opcodes.POP);
            mv.visitInsn(Opcodes.RETURN);
        } else {
            mv.visitInsn(Opcodes.IRETURN);
        }
        mv.visitMaxs(2, 2);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    static byte[] generateSwingUndoManagerClass(final String internalName) {
        return generateSwingUndoManagerClass(internalName, "c", 0);
    }

    static byte[] generateSwingUndoManagerClass(
            final String internalName, final String recordingFieldName, final int recordingFieldAccess) {
        final boolean staticRecordingField = (recordingFieldAccess & Opcodes.ACC_STATIC) != 0;
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "javax/swing/undo/UndoManager", null);

        // Fields matching host jp/noids/ui/l/n: a (groupActive), recordingFieldName (recordingEnabled)
        cw.visitField(0, "a", "Z", null, null).visitEnd();
        cw.visitField(recordingFieldAccess, recordingFieldName, "Z", null, null).visitEnd();

        // Default constructor: super(); this.a = false; recordingField = true;
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/UndoManager", "<init>", "()V", false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitFieldInsn(Opcodes.PUTFIELD, internalName, "a", "Z");
        if (staticRecordingField) {
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitFieldInsn(Opcodes.PUTSTATIC, internalName, recordingFieldName, "Z");
        } else {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitFieldInsn(Opcodes.PUTFIELD, internalName, recordingFieldName, "Z");
        }
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(2, 1);
        mv.visitEnd();

        // addEdit(UndoableEdit)Z -> if (!recordingField) return true; return super.addEdit(edit);
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "addEdit", "(Ljavax/swing/undo/UndoableEdit;)Z", null, null);
        mv.visitCode();
        final Label recordingEnabled = new Label();
        if (staticRecordingField) {
            mv.visitFieldInsn(Opcodes.GETSTATIC, internalName, recordingFieldName, "Z");
        } else {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, recordingFieldName, "Z");
        }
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

    private static SwingUndoTransformer singleTargetTransformer(
            final String ownerInternal,
            final List<SwingUndoTransformer.MethodTarget> targets,
            final ClassLoader loader,
            final String recordingFieldName,
            final String recordingFieldDescriptor) {
        final SwingUndoTransformer.RecordingFieldGuard recordingFieldGuard =
                recordingFieldName != null && recordingFieldDescriptor != null
                        ? new SwingUndoTransformer.RecordingFieldGuard(
                                ownerInternal, recordingFieldName, recordingFieldDescriptor)
                        : null;
        return new SwingUndoTransformer(
                List.of(new SwingUndoTransformer.ClassTarget(ownerInternal, targets, List.of(), recordingFieldGuard)),
                loader,
                TEST_CALLBACK_KEY);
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
