package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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

final class SwingUndoIngressTest {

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
    void resetBridge() {
        SwingUndoBridge.reset();
    }

    @Test
    void bridgeWrapperDeduplicatesNativeObservedAndProvenanceClaimedEntries() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        // Define synthetic host Swing UndoManager (jp/noids/ui/l/n)
        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Class<?> managerClass = loader.define(
                managerInternal.replace('/', '.'),
                SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
        final UndoManager swingManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();

        // Define synthetic ACUndoable and com/live2d/undo/r bridge wrapper
        final StaticSelector bridgeClassSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS);
        final StaticSelector bridgeWrappedFieldSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS);
        final String wrappedDescriptor = bridgeWrappedFieldSel.descriptor();
        final String wrappedInternal = wrappedDescriptor.substring(1, wrappedDescriptor.length() - 1);

        final Class<?> acUndoableClass = defineEmptyClass(loader, wrappedInternal);
        final Class<?> bridgeWrapperClass = defineBridgeWrapperClass(
                loader, bridgeClassSel.ownerInternalName(), bridgeWrappedFieldSel.memberName(), wrappedDescriptor);

        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> scheduledDrains = new ArrayList<>();
        final EditorHistorySnapshotProvider snapshotProvider =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 1L);

        try (SwingUndoIngress ingress = new SwingUndoIngress(
                swingResolver,
                snapshotProvider,
                (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                scheduledDrains::add)) {
            ingress.attach();

            // Case 1: ACUndoable already observed by NativeUndoIngressObserver -> MUST BE SUPPRESSED
            final Object alreadyObservedNative =
                    acUndoableClass.getDeclaredConstructor().newInstance();
            EditorHistoryMetadataRegistry.markNativeIngressObserved(alreadyObservedNative);
            final UndoableEdit duplicateWrapper =
                    instantiateWrapper(bridgeWrapperClass, bridgeWrappedFieldSel.memberName(), alreadyObservedNative);

            SwingUndoBridge.ingress().accept(swingManager, duplicateWrapper);
            assertEquals(1, scheduledDrains.size(), "bridge must enqueue drain asynchronously");
            scheduledDrains.remove(0).run();

            assertEquals(1L, ingress.suppressedDuplicateCount());
            assertEquals(0L, ingress.publishedCount());
            assertTrue(published.isEmpty());

            // Case 2: ACUndoable carrying Turboism transaction provenance -> MUST BE SUPPRESSED
            final Object authoredNative =
                    acUndoableClass.getDeclaredConstructor().newInstance();
            EditorHistoryMetadataRegistry.registerTransaction(authoredNative, "tx-123");
            final UndoableEdit authoredWrapper =
                    instantiateWrapper(bridgeWrapperClass, bridgeWrappedFieldSel.memberName(), authoredNative);

            SwingUndoBridge.ingress().accept(swingManager, authoredWrapper);
            scheduledDrains.remove(0).run();

            assertEquals(2L, ingress.suppressedDuplicateCount());
            assertEquals(0L, ingress.publishedCount());

            // Case 3: Unobserved ACUndoable inside bridge wrapper -> MUST BE PUBLISHED
            final Object freshNative = acUndoableClass.getDeclaredConstructor().newInstance();
            final UndoableEdit freshWrapper =
                    instantiateWrapper(bridgeWrapperClass, bridgeWrappedFieldSel.memberName(), freshNative);
            swingManager.addEdit(freshWrapper);

            SwingUndoBridge.ingress().accept(swingManager, freshWrapper);
            scheduledDrains.remove(0).run();

            assertEquals(2L, ingress.suppressedDuplicateCount());
            assertEquals(1L, ingress.publishedCount());
            assertEquals(1, published.size());
            assertEquals(
                    CubismOperation.EXECUTE_EDITOR_COMMAND, published.get(0).operation());
            assertEquals(CubismOperationOrigin.HOST_UI, published.get(0).origin());
            assertEquals(Optional.of("SWING.BRIDGE"), published.get(0).subjectId());
        }
    }

    @Test
    void subEditorSnapshotsHaveIsolatedBindingIdentitiesAndTrackUndoRedo() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Class<?> managerClass = loader.define(
                managerInternal.replace('/', '.'),
                SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
        final UndoManager physicsManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();
        final UndoManager atlasManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();

        final EditorHistorySnapshotProvider provider = new EditorHistorySnapshotProvider(Optional::empty, () -> 42L);
        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> drains = new ArrayList<>();

        try (SwingUndoIngress ingress = new SwingUndoIngress(
                swingResolver,
                provider,
                (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                drains::add)) {
            ingress.attach();

            final UndoableEdit edit1 = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "Adjust Pendulum";
                }
            };
            physicsManager.addEdit(edit1);
            SwingUndoBridge.ingress().accept(physicsManager, edit1);
            drains.remove(0).run();

            final UndoableEdit edit2 = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "Move Atlas Mesh";
                }
            };
            atlasManager.addEdit(edit2);
            SwingUndoBridge.ingress().accept(atlasManager, edit2);
            drains.remove(0).run();

            final List<HistorySnapshot> snapshots = provider.swingSnapshots(swingResolver);
            assertEquals(2, snapshots.size());
            assertEquals(2, provider.trackedSwingManagerCount());

            final HistorySnapshot physicsSnap = provider.swingSnapshot(physicsManager, swingResolver);
            final HistorySnapshot atlasSnap = provider.swingSnapshot(atlasManager, swingResolver);

            assertEquals(HistorySnapshot.Availability.AVAILABLE, physicsSnap.availability());
            assertEquals(42L, physicsSnap.generation());
            assertTrue(physicsSnap.managerBindingId().startsWith("swing-history-manager-"));
            assertTrue(physicsSnap.documentBindingId().startsWith("swing-history-scope-"));
            assertNotEquals(physicsSnap.managerBindingId(), atlasSnap.managerBindingId());
            assertEquals(1, physicsSnap.entries().size());
            assertEquals(1, physicsSnap.position());
            assertTrue(physicsSnap.canUndo());
            assertFalse(physicsSnap.canRedo());
            assertEquals("Adjust Pendulum", physicsSnap.entries().get(0).label());

            // Perform undo on physicsManager and verify snapshot updates
            physicsManager.undo();
            SwingUndoBridge.ingress().accept(physicsManager, SwingUndoBridge.OP_UNDO);
            drains.remove(0).run();

            final HistorySnapshot afterUndo = provider.swingSnapshot(physicsManager, swingResolver);
            assertEquals(0, afterUndo.position());
            assertFalse(afterUndo.canUndo());
            assertTrue(afterUndo.canRedo());
            assertEquals(
                    CubismOperation.UNDO, published.get(published.size() - 1).operation());

            // Perform redo on physicsManager
            physicsManager.redo();
            SwingUndoBridge.ingress().accept(physicsManager, SwingUndoBridge.OP_REDO);
            drains.remove(0).run();

            final HistorySnapshot afterRedo = provider.swingSnapshot(physicsManager, swingResolver);
            assertEquals(1, afterRedo.position());
            assertTrue(afterRedo.canUndo());
            assertFalse(afterRedo.canRedo());
            assertEquals(
                    CubismOperation.REDO, published.get(published.size() - 1).operation());
        }
    }

    @Test
    void drainCoalescesMultipleAddEditsForSameManagerIntoSingleObservationAndSkipsRedecoding() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Class<?> managerClass = loader.define(
                managerInternal.replace('/', '.'),
                SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
        final UndoManager physicsManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();
        final UndoManager atlasManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();

        final EditorHistorySnapshotProvider provider = new EditorHistorySnapshotProvider(Optional::empty, () -> 55L);
        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> drains = new ArrayList<>();

        try (SwingUndoIngress ingress = new SwingUndoIngress(
                swingResolver,
                provider,
                (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                drains::add)) {
            ingress.attach();

            for (int i = 1; i <= 5; i++) {
                final String name = "Physics Step " + i;
                final UndoableEdit edit = new AbstractUndoableEdit() {
                    @Override
                    public String getPresentationName() {
                        return name;
                    }
                };
                physicsManager.addEdit(edit);
                SwingUndoBridge.ingress().accept(physicsManager, edit);
            }
            assertEquals(1, drains.size(), "queued events should coalesce into one scheduled drain");
            drains.remove(0).run();

            assertEquals(5L, ingress.drainedCount());
            assertEquals(5L, ingress.publishedCount());
            assertEquals(5, published.size());
            assertEquals(
                    1L,
                    provider.swingObservationCount(),
                    "five ADD_EDIT events for the same UndoManager must coalesce into one recordSwingObservation call");
            assertEquals(
                    0L,
                    provider.swingDecodeCount(),
                    "projectSwingManager must reuse cached SwingDecodeResult registered by acceptAddEdit");

            final HistorySnapshot physicsSnap = provider.swingSnapshot(physicsManager, swingResolver);
            assertEquals(5, physicsSnap.entries().size());
            assertEquals("Physics Step 1", physicsSnap.entries().get(0).label());
            assertEquals("Physics Step 5", physicsSnap.entries().get(4).label());
            assertEquals(0L, provider.swingDecodeCount());

            // Multi-manager batch: 2 events for physicsManager + 2 events for atlasManager -> 2 observations
            for (int i = 1; i <= 2; i++) {
                final String pName = "Physics Batch2 " + i;
                final UndoableEdit pEdit = new AbstractUndoableEdit() {
                    @Override
                    public String getPresentationName() {
                        return pName;
                    }
                };
                physicsManager.addEdit(pEdit);
                SwingUndoBridge.ingress().accept(physicsManager, pEdit);

                final String aName = "Atlas Batch2 " + i;
                final UndoableEdit aEdit = new AbstractUndoableEdit() {
                    @Override
                    public String getPresentationName() {
                        return aName;
                    }
                };
                atlasManager.addEdit(aEdit);
                SwingUndoBridge.ingress().accept(atlasManager, aEdit);
            }
            drains.remove(0).run();

            assertEquals(9L, ingress.drainedCount());
            assertEquals(9L, ingress.publishedCount());
            assertEquals(
                    3L,
                    provider.swingObservationCount(),
                    "batch touching two managers should add exactly two recordSwingObservation calls");
            assertEquals(0L, provider.swingDecodeCount());
        }
    }

    @Test
    void swingUndoBridgeEnforcesMaxPendingCapWithConstantTimeCounter() {
        final Object manager = new Object();
        SwingUndoBridge.bind(() -> {});

        for (int i = 0; i < SwingUndoBridge.MAX_PENDING + 10; i++) {
            SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO);
        }

        assertEquals(SwingUndoBridge.MAX_PENDING, SwingUndoBridge.pendingCount());
        assertEquals(10L, SwingUndoBridge.overflowCount());
        assertTrue(SwingUndoBridge.hasPending());

        final List<SwingUndoBridge.DrainedEvent> drained = new ArrayList<>();
        final int count = SwingUndoBridge.drain(drained::add);
        assertEquals(SwingUndoBridge.MAX_PENDING, count);
        assertEquals(SwingUndoBridge.MAX_PENDING, drained.size());
        assertEquals(0, SwingUndoBridge.pendingCount());
        assertFalse(SwingUndoBridge.hasPending());

        // Verify unbind clears pending queue and resets counter to zero
        for (int i = 0; i < 5; i++) {
            SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_REDO);
        }
        assertEquals(5, SwingUndoBridge.pendingCount());
        SwingUndoBridge.unbind();
        assertEquals(0, SwingUndoBridge.pendingCount());
        assertFalse(SwingUndoBridge.hasPending());
    }

    private static Class<?> defineEmptyClass(final DynamicLoader loader, final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineBridgeWrapperClass(
            final DynamicLoader loader,
            final String internalName,
            final String fieldName,
            final String fieldDescriptor) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "javax/swing/undo/AbstractUndoableEdit", null);
        cw.visitField(Opcodes.ACC_PUBLIC, fieldName, fieldDescriptor, null, null)
                .visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/AbstractUndoableEdit", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "getPresentationName", "()Ljava/lang/String;", null, null);
        mv.visitCode();
        mv.visitLdcInsn("Bridged Native Edit");
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static UndoableEdit instantiateWrapper(
            final Class<?> wrapperClass, final String fieldName, final Object wrapped) throws Exception {
        final UndoableEdit wrapper =
                (UndoableEdit) wrapperClass.getDeclaredConstructor().newInstance();
        final Field field = wrapperClass.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(wrapper, wrapped);
        return wrapper;
    }

    private record PublishedCall(
            CubismOperation operation,
            CubismOperationOrigin origin,
            Optional<String> subjectId,
            Optional<String> label) {}

    private static final class DynamicLoader extends ClassLoader {
        DynamicLoader() {
            super(SwingUndoIngressTest.class.getClassLoader());
        }

        Class<?> define(final String binaryName, final byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
