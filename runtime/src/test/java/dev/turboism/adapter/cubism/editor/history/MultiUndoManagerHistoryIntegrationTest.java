package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import java.awt.Button;
import java.awt.event.KeyEvent;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.Vector;
import java.util.function.BiConsumer;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Integration tests covering Requirements 1-5 of host-class-boundary multi-UndoManager
 * instrumentation and native history ingestion.
 */
final class MultiUndoManagerHistoryIntegrationTest {

    private static final String CALLBACK_KEY = "dev.turboism.test.multi-undo.callback";

    @AfterEach
    void cleanup() {
        System.getProperties().remove(CALLBACK_KEY);
        NativeUndoManagerBridge.reset();
        SwingUndoBridge.reset();
        Host.document = null;
    }

    // --- Requirement 1: IDocument relaxation for non-modeling document types ---

    @Test
    void bindsNonModelingIDocumentSubclassesAndProjectsSnapshots() {
        final VerifiedMemberResolver resolver = nativeResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 1L);

        for (final IDocument doc : List.of(
                new CSceneDocument(new Manager("Edit Scene Keyframe")),
                new CGameDataDocument(new Manager("Edit Game Data")),
                new CPhysicsSettingsDocument(new Manager("Edit Physics Group")),
                new CLayeredImageDoc(new Manager("Edit Layered Image")))) {
            Host.document = doc;
            assertTrue(
                    EditorHistoryNativeBindings.isAdmittedDocument(resolver, doc),
                    doc.getClass().getSimpleName() + " must be admitted via IDocument");
            final HistorySnapshot snapshot = provider.snapshot();
            assertEquals(HistorySnapshot.Availability.AVAILABLE, snapshot.availability());
            assertEquals(1, snapshot.entries().size());
            assertEquals(1, snapshot.position());
            assertTrue(snapshot.canUndo());
            assertFalse(snapshot.canRedo());
        }
    }

    // --- Requirement 2: Standalone CUndoManager deduplication & sub-editor projection ---

    @Test
    void deduplicatesPrimaryCUndoManagerAndProjectsStandaloneManagersInSubEditorSnapshots() {
        final Manager primaryManager = new Manager("Primary Model Edit");
        final Manager motionSyncManager = new Manager("MotionSync Edit");
        final Manager physicsGroupManager = new Manager("Physics Group Edit");
        Host.document = new CSceneDocument(primaryManager);

        final VerifiedMemberResolver resolver = nativeResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 2L);

        final List<HistoryLifecycleEvent.Kind> observedKinds = new ArrayList<>();
        final NativeEditIngressSession session =
                new NativeEditIngressSession((operation, origin, subject, label) -> {}, label -> {}, Runnable::run);
        session.setStandaloneManagerObserver((manager, r, kind) -> {
            observedKinds.add(kind);
            provider.recordStandaloneNativeObservation(manager, r, kind);
        });
        session.bind(2L, resolver);

        // Primary manager mutation must be deduplicated by object identity
        NativeUndoManagerBridge.observeIngress().accept(primaryManager, new Entry("Primary 2", true));
        assertTrue(observedKinds.isEmpty(), "primary document CUndoManager must not be reported as standalone");

        // Standalone managers must flow through NativeUndoManagerBridge -> observer -> subEditorSnapshots
        NativeUndoManagerBridge.observeIngress().accept(motionSyncManager, new Entry("MS Edit", true));
        NativeUndoManagerBridge.observeIngress().accept(physicsGroupManager, NativeUndoManagerBridge.OP_UNDO);

        assertEquals(List.of(HistoryLifecycleEvent.Kind.RECORD, HistoryLifecycleEvent.Kind.UNDO), observedKinds);

        final List<HistorySnapshot> subSnapshots = provider.subEditorSnapshots();
        assertEquals(
                2, subSnapshots.size(), "both standalone CUndoManager instances must appear in subEditorSnapshots");
        assertTrue(subSnapshots.stream()
                .anyMatch(s -> s.entries().size() == 1
                        && "MotionSync Edit".equals(s.entries().get(0).label())));
        assertTrue(subSnapshots.stream()
                .anyMatch(s -> s.entries().size() == 1
                        && "Physics Group Edit".equals(s.entries().get(0).label())));

        // Verify primary manager is never duplicated even if explicitly recorded
        provider.recordStandaloneNativeObservation(primaryManager, resolver, HistoryLifecycleEvent.Kind.RECORD);
        assertEquals(2, provider.subEditorSnapshots().size());

        session.close();
    }

    @Test
    void drainCoalescesStandaloneNativeObservationsPerManagerWhilePreservingOperationOrder() {
        final Manager primaryManager = new Manager("Primary Model Edit");
        final Manager motionSyncManager = new Manager("MotionSync Initial");
        final Manager physicsGroupManager = new Manager("Physics Initial");
        Host.document = new CSceneDocument(primaryManager);

        final VerifiedMemberResolver resolver = nativeResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 2L);

        final List<dev.turboism.sdk.cubism.event.CubismOperation> publishedOps = new ArrayList<>();
        final List<Optional<String>> publishedLabels = new ArrayList<>();
        final List<Runnable> postedDrains = new ArrayList<>();
        final List<Object> observedManagers = new ArrayList<>();
        final List<HistoryLifecycleEvent.Kind> observedKinds = new ArrayList<>();

        final NativeEditIngressSession session = new NativeEditIngressSession(
                (operation, origin, subject, label) -> {
                    publishedOps.add(operation);
                    publishedLabels.add(label);
                },
                label -> {},
                postedDrains::add);
        session.setStandaloneManagerObserver((manager, r, kind) -> {
            observedManagers.add(manager);
            observedKinds.add(kind);
            provider.observeStandaloneNative(manager, r, kind);
        });
        session.bind(2L, resolver);

        // Enqueue 6 events across 2 standalone managers before running a single EDT drain batch
        NativeUndoManagerBridge.observeIngress().accept(motionSyncManager, new Entry("MS Edit 1", true));
        NativeUndoManagerBridge.observeIngress().accept(motionSyncManager, new Entry("MS Edit 2", true));
        NativeUndoManagerBridge.observeIngress().accept(motionSyncManager, NativeUndoManagerBridge.OP_UNDO);
        NativeUndoManagerBridge.observeIngress().accept(physicsGroupManager, new Entry("Physics Edit 1", true));
        NativeUndoManagerBridge.observeIngress().accept(physicsGroupManager, NativeUndoManagerBridge.OP_REDO);
        NativeUndoManagerBridge.observeIngress().accept(motionSyncManager, NativeUndoManagerBridge.OP_REDO);

        assertEquals(1, postedDrains.size(), "multiple standalone events must coalesce into one scheduled drain");
        postedDrains.remove(0).run();

        // Semantic operations must preserve exact per-event order and count
        assertEquals(
                List.of(
                        dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_EDITOR_UI_STATE,
                        dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_EDITOR_UI_STATE,
                        dev.turboism.sdk.cubism.event.CubismOperation.UNDO,
                        dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_EDITOR_UI_STATE,
                        dev.turboism.sdk.cubism.event.CubismOperation.REDO,
                        dev.turboism.sdk.cubism.event.CubismOperation.REDO),
                publishedOps);
        assertEquals(Optional.of("MS Edit 1"), publishedLabels.get(0));
        assertEquals(Optional.of("MS Edit 2"), publishedLabels.get(1));
        assertEquals(Optional.of("Physics Edit 1"), publishedLabels.get(3));

        // Standalone observations must coalesce to 1 per manager in first-seen order with latest kind
        assertEquals(2, observedManagers.size());
        assertTrue(observedManagers.get(0) == motionSyncManager);
        assertTrue(observedManagers.get(1) == physicsGroupManager);
        assertEquals(List.of(HistoryLifecycleEvent.Kind.REDO, HistoryLifecycleEvent.Kind.REDO), observedKinds);
        assertEquals(2L, provider.standaloneNativeObservationCount());
        assertEquals(
                0L,
                provider.standaloneNativeProjectCount(),
                "lightweight standalone observation must not eagerly project full snapshots");

        // Explicit snapshot pull projects on demand and caches clean state
        final List<HistorySnapshot> subSnapshots = provider.subEditorSnapshots();
        assertEquals(2, subSnapshots.size());
        assertEquals(2L, provider.standaloneNativeProjectCount());

        // Second explicit pull without changes reuses cached snapshots without re-projecting
        assertEquals(2, provider.subEditorSnapshots().size());
        assertEquals(2L, provider.standaloneNativeProjectCount());

        session.close();
    }

    // --- Requirement 3: Uniform projection of jp/noids/ui/l/n and jp/noids/ui/l/g via jp/noids/ui/l/c ---

    @Test
    void projectsSwingAndNonSwingParallelManagersUniformlyThroughSharedInterface() {
        final VerifiedMemberResolver swingResolver = swingMultiManagerResolver();
        final EditorHistorySnapshotProvider provider = new EditorHistorySnapshotProvider(Optional::empty, () -> 3L);

        final SwingManagerImpl swingMgr = new SwingManagerImpl();
        swingMgr.addEdit(namedEdit("Graph Curve Edit"));

        final AltNonSwingManagerImpl altMgr = new AltNonSwingManagerImpl();
        altMgr.addEdit(namedEdit("DopeSheet Keyframe"));

        final HistorySnapshot swingSnap = provider.swingSnapshot(swingMgr, swingResolver);
        final HistorySnapshot altSnap = provider.swingSnapshot(altMgr, swingResolver);

        assertEquals(HistorySnapshot.Availability.AVAILABLE, swingSnap.availability());
        assertEquals(1, swingSnap.entries().size());
        assertFalse(swingSnap.entries().get(0).label().isBlank());
        assertTrue(swingSnap.canUndo());
        assertFalse(swingSnap.canRedo());

        assertEquals(HistorySnapshot.Availability.AVAILABLE, altSnap.availability());
        assertEquals(1, altSnap.entries().size());
        assertFalse(altSnap.entries().get(0).label().isBlank());
        assertTrue(altSnap.canUndo());
        assertFalse(altSnap.canRedo());
        assertNotEquals(swingSnap.managerBindingId(), altSnap.managerBindingId());
    }

    // --- Requirements 4 & 5: Table call-site hooks + standard Swing UndoManager shadow stack ---

    @Test
    void callSiteHooksDriveShadowStackProjectionForStandardSwingUndoManagerWithoutJdkReflection() throws Exception {
        final ByteArrayClassLoader loader = new ByteArrayClassLoader();
        final String tableInternal = "dev/turboism/test/SyntheticTable";
        final String cellEditorInternal = "dev/turboism/test/SyntheticTableCellEditor";

        final byte[] tableBytes = generateTableClass(tableInternal);
        final byte[] cellEditorBytes = generateTableCellEditorClass(cellEditorInternal);

        final SwingUndoTransformer transformer = new SwingUndoTransformer(
                List.of(
                        new SwingUndoTransformer.ClassTarget(
                                tableInternal,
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
                                cellEditorInternal,
                                List.of(),
                                List.of(new SwingUndoTransformer.CallSiteTarget(
                                        "stopCellEditing",
                                        "()Z",
                                        "javax/swing/undo/UndoManager",
                                        "addEdit",
                                        "(Ljavax/swing/undo/UndoableEdit;)Z",
                                        SwingUndoBridge.OP_ADD_EDIT,
                                        true)))),
                loader,
                CALLBACK_KEY);

        final byte[] patchedTableBytes = transformer.transform(null, loader, tableInternal, null, null, tableBytes);
        final byte[] patchedCellBytes =
                transformer.transform(null, loader, cellEditorInternal, null, null, cellEditorBytes);
        assertNotNull(patchedTableBytes);
        assertNotNull(patchedCellBytes);
        assertEquals(2L, transformer.successfulTransformationCount());

        final Class<?> tableClass = loader.define(tableInternal.replace('/', '.'), patchedTableBytes);
        final Class<?> cellEditorClass = loader.define(cellEditorInternal.replace('/', '.'), patchedCellBytes);

        // Wire SwingUndoBridge -> SwingUndoIngress -> EditorHistorySnapshotProvider
        final VerifiedMemberResolver swingResolver = swingMultiManagerResolver();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 4L, () -> Optional.of(swingResolver));

        try (SwingUndoIngress ingress =
                new SwingUndoIngress(swingResolver, provider, (op, origin, subject, label) -> {}, Runnable::run)) {
            ingress.attach();

            final BiConsumer<Object, Object> bridge = SwingUndoBridge.ingress();
            System.getProperties().put(CALLBACK_KEY, bridge);

            // Standard javax.swing.undo.UndoManager (not jp/noids/ui/l/c!)
            final UndoManager standardManager = new UndoManager();
            final UndoableEdit edit1 = namedEdit("Cell Value A -> B");
            final UndoableEdit edit2 = namedEdit("Cell Value B -> C");

            final Object table =
                    tableClass.getDeclaredConstructor(UndoManager.class).newInstance(standardManager);
            final Object cellEditor = cellEditorClass
                    .getDeclaredConstructor(UndoManager.class, UndoableEdit.class)
                    .newInstance(standardManager, edit1);
            final Method stopCellEditing = cellEditorClass.getMethod("stopCellEditing");
            final Method setNextEdit = cellEditorClass.getMethod("setNextEdit", UndoableEdit.class);
            final Method processKeyEvent = tableClass.getMethod("processKeyEvent", KeyEvent.class);

            // 1. Add edit1 via E$d.stopCellEditing() call-site hook
            assertEquals(Boolean.TRUE, stopCellEditing.invoke(cellEditor));

            // 2. Add edit2 via E$d.stopCellEditing() call-site hook
            setNextEdit.invoke(cellEditor, edit2);
            assertEquals(Boolean.TRUE, stopCellEditing.invoke(cellEditor));

            HistorySnapshot snap = provider.swingSnapshot(standardManager, swingResolver);
            assertEquals(HistorySnapshot.Availability.AVAILABLE, snap.availability());
            assertEquals(2, snap.entries().size());
            assertEquals(2, snap.position());
            assertFalse(snap.entries().get(0).label().isBlank());
            assertFalse(snap.entries().get(1).label().isBlank());
            assertNotEquals(
                    snap.entries().get(0).entryId(), snap.entries().get(1).entryId());
            assertTrue(snap.canUndo());
            assertFalse(snap.canRedo());

            // 3. Undo via E.processKeyEvent(KeyEvent) call-site hook (null KeyEvent triggers undo in synthetic class)
            processKeyEvent.invoke(table, new Object[] {null});
            snap = provider.swingSnapshot(standardManager, swingResolver);
            assertEquals(2, snap.entries().size());
            assertEquals(1, snap.position());
            assertTrue(snap.canUndo());
            assertTrue(snap.canRedo());

            // 4. Redo via E.processKeyEvent(KeyEvent) call-site hook (non-null KeyEvent triggers redo)
            final KeyEvent fakeEvent = new KeyEvent(new Button(), KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_Y, 'y');
            processKeyEvent.invoke(table, fakeEvent);
            snap = provider.swingSnapshot(standardManager, swingResolver);
            assertEquals(2, snap.entries().size());
            assertEquals(2, snap.position());
            assertTrue(snap.canUndo());
            assertFalse(snap.canRedo());

            // 5. Verify manager appears in subEditorSnapshots()
            final List<HistorySnapshot> subSnapshots = provider.subEditorSnapshots();
            assertEquals(1, subSnapshots.size());
            assertEquals(snap.managerBindingId(), subSnapshots.get(0).managerBindingId());

            // 6. Discard clears shadow stack
            standardManager.discardAllEdits();
            SwingUndoBridge.ingress().accept(standardManager, SwingUndoBridge.OP_DISCARD_ALL_EDITS);
            snap = provider.swingSnapshot(standardManager, swingResolver);
            assertEquals(0, snap.entries().size());
            assertEquals(0, snap.position());
            assertFalse(snap.canUndo());
            assertFalse(snap.canRedo());
        }
    }

    // --- Synthetic host types & resolvers ---

    public interface IDocument {
        Manager getUndoManager();
    }

    public static class CSceneDocument implements IDocument {
        private final Manager manager;

        CSceneDocument(final Manager manager) {
            this.manager = manager;
        }

        @Override
        public Manager getUndoManager() {
            return manager;
        }
    }

    public static class CGameDataDocument implements IDocument {
        private final Manager manager;

        CGameDataDocument(final Manager manager) {
            this.manager = manager;
        }

        @Override
        public Manager getUndoManager() {
            return manager;
        }
    }

    public static class CPhysicsSettingsDocument implements IDocument {
        private final Manager manager;

        CPhysicsSettingsDocument(final Manager manager) {
            this.manager = manager;
        }

        @Override
        public Manager getUndoManager() {
            return manager;
        }
    }

    public static class CLayeredImageDoc implements IDocument {
        private final Manager manager;

        CLayeredImageDoc(final Manager manager) {
            this.manager = manager;
        }

        @Override
        public Manager getUndoManager() {
            return manager;
        }
    }

    public static final class Host {
        static IDocument document;

        public static Host instance() {
            return new Host();
        }

        public IDocument currentDocument() {
            return document;
        }
    }

    public interface UndoStateListener {
        void onUndoStateChanged();
    }

    public static final class Manager {
        final List<Entry> entries = new ArrayList<>();
        final List<UndoStateListener> listeners = new ArrayList<>();
        int position;

        Manager(final String initialLabel) {
            entries.add(new Entry(initialLabel, true));
            position = 1;
        }

        public List<Entry> entries() {
            return entries;
        }

        public int position() {
            return position;
        }

        public boolean canUndo() {
            return position > 0;
        }

        public boolean canRedo() {
            return position < entries.size();
        }

        public void addListener(final UndoStateListener listener) {
            listeners.add(listener);
        }

        public void removeListener(final UndoStateListener listener) {
            listeners.remove(listener);
        }
    }

    public static final class Entry {
        private final String label;
        private final boolean significant;

        Entry(final String label, final boolean significant) {
            this.label = label;
            this.significant = significant;
        }

        public String presentationName() {
            return label;
        }

        public boolean isSignificant() {
            return significant;
        }
    }

    public interface SharedManagerInterface {
        Vector<UndoableEdit> a();

        boolean canUndo();

        boolean canRedo();
    }

    public static final class SwingManagerImpl extends UndoManager implements SharedManagerInterface {
        @Override
        public Vector<UndoableEdit> a() {
            return edits;
        }
    }

    public static final class AltNonSwingManagerImpl implements SharedManagerInterface {
        private final Vector<UndoableEdit> backing = new Vector<>();
        private int cursor;

        public boolean addEdit(final UndoableEdit edit) {
            backing.add(edit);
            cursor = backing.size();
            return true;
        }

        @Override
        public Vector<UndoableEdit> a() {
            return backing;
        }

        @Override
        public boolean canUndo() {
            return cursor > 0;
        }

        @Override
        public boolean canRedo() {
            return cursor < backing.size();
        }
    }

    private static UndoableEdit namedEdit(final String name) {
        return new AbstractUndoableEdit() {
            @Override
            public String getPresentationName() {
                return name;
            }
        };
    }

    private static VerifiedMemberResolver nativeResolver() {
        return TestVerifiedResolvers.create(
                EditorHistoryReadSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        "cubism.editor-model.read",
                        EditorHistoryReadSelectorContract.CAPABILITY_ID,
                        "cubism.editor-history.ingress"),
                List.of(
                        StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(Host.class)),
                        StaticSelector.staticMethod(
                                "cubism.editor-model.app-controller.instance",
                                internal(Host.class),
                                "instance",
                                desc(Host.class),
                                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                        method(
                                "cubism.editor-model.app-controller.current-document",
                                Host.class,
                                "currentDocument",
                                desc(IDocument.class)),
                        StaticSelector.classSelector(
                                EditorHistoryReadSelectorContract.DOCUMENT_CLASS_ALIAS, internal(IDocument.class)),
                        method(
                                "cubism.editor-history.document.undo-manager",
                                IDocument.class,
                                "getUndoManager",
                                desc(Manager.class)),
                        StaticSelector.classSelector("cubism.editor-history.manager.class", internal(Manager.class)),
                        method("cubism.editor-history.manager.entries", Manager.class, "entries", "()Ljava/util/List;"),
                        method("cubism.editor-history.manager.position", Manager.class, "position", "()I"),
                        method("cubism.editor-history.manager.can-undo", Manager.class, "canUndo", "()Z"),
                        method("cubism.editor-history.manager.can-redo", Manager.class, "canRedo", "()Z"),
                        StaticSelector.classSelector(
                                "cubism.editor-history.undo-state-listener.class", internal(UndoStateListener.class)),
                        method(
                                "cubism.editor-history.manager.undo-state-listener",
                                Manager.class,
                                "addListener",
                                "(L" + internal(UndoStateListener.class) + ";)V"),
                        method(
                                "cubism.editor-history.manager.undo-state-listener-remove",
                                Manager.class,
                                "removeListener",
                                "(L" + internal(UndoStateListener.class) + ";)V"),
                        StaticSelector.classSelector("cubism.editor-history.entry.class", internal(Entry.class)),
                        method(
                                "cubism.editor-history.entry.presentation-name",
                                Entry.class,
                                "presentationName",
                                "()Ljava/lang/String;"),
                        method("cubism.editor-history.entry.significant", Entry.class, "isSignificant", "()Z")),
                MultiUndoManagerHistoryIntegrationTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver swingMultiManagerResolver() {
        return TestVerifiedResolvers.create(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(
                        EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                        EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                List.of(
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS, internal(SwingManagerImpl.class)),
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CLASS_ALIAS,
                                internal(SharedManagerInterface.class)),
                        method(
                                EditorSwingHistorySliceLoader.MANAGER_INTERFACE_EDITS_ALIAS,
                                SharedManagerInterface.class,
                                "a",
                                "()Ljava/util/Vector;"),
                        method(
                                EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CAN_UNDO_ALIAS,
                                SharedManagerInterface.class,
                                "canUndo",
                                "()Z"),
                        method(
                                EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CAN_REDO_ALIAS,
                                SharedManagerInterface.class,
                                "canRedo",
                                "()Z")),
                MultiUndoManagerHistoryIntegrationTest.class.getClassLoader());
    }

    /**
     * Generates a synthetic table class whose {@code processKeyEvent(KeyEvent)} invokes
     * {@code manager.undo()} when event is null and {@code manager.redo()} otherwise.
     */
    private static byte[] generateTableClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "mgr", "Ljavax/swing/undo/UndoManager;", null, null)
                .visitEnd();

        final MethodVisitor init =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljavax/swing/undo/UndoManager;)V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, internalName, "mgr", "Ljavax/swing/undo/UndoManager;");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor pke =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "processKeyEvent", "(Ljava/awt/event/KeyEvent;)V", null, null);
        pke.visitCode();
        final Label redoBranch = new Label();
        pke.visitVarInsn(Opcodes.ALOAD, 1);
        pke.visitJumpInsn(Opcodes.IFNONNULL, redoBranch);
        pke.visitVarInsn(Opcodes.ALOAD, 0);
        pke.visitFieldInsn(Opcodes.GETFIELD, internalName, "mgr", "Ljavax/swing/undo/UndoManager;");
        pke.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "javax/swing/undo/UndoManager", "undo", "()V", false);
        pke.visitInsn(Opcodes.RETURN);
        pke.visitLabel(redoBranch);
        pke.visitVarInsn(Opcodes.ALOAD, 0);
        pke.visitFieldInsn(Opcodes.GETFIELD, internalName, "mgr", "Ljavax/swing/undo/UndoManager;");
        pke.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "javax/swing/undo/UndoManager", "redo", "()V", false);
        pke.visitInsn(Opcodes.RETURN);
        pke.visitMaxs(0, 0);
        pke.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    /**
     * Generates a synthetic cell-editor class whose {@code stopCellEditing()} invokes
     * {@code manager.addEdit(nextEdit)}.
     */
    private static byte[] generateTableCellEditorClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "mgr", "Ljavax/swing/undo/UndoManager;", null, null)
                .visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE, "nextEdit", "Ljavax/swing/undo/UndoableEdit;", null, null)
                .visitEnd();

        final MethodVisitor init = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "<init>",
                "(Ljavax/swing/undo/UndoManager;Ljavax/swing/undo/UndoableEdit;)V",
                null,
                null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, internalName, "mgr", "Ljavax/swing/undo/UndoManager;");
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 2);
        init.visitFieldInsn(Opcodes.PUTFIELD, internalName, "nextEdit", "Ljavax/swing/undo/UndoableEdit;");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor setter =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "setNextEdit", "(Ljavax/swing/undo/UndoableEdit;)V", null, null);
        setter.visitCode();
        setter.visitVarInsn(Opcodes.ALOAD, 0);
        setter.visitVarInsn(Opcodes.ALOAD, 1);
        setter.visitFieldInsn(Opcodes.PUTFIELD, internalName, "nextEdit", "Ljavax/swing/undo/UndoableEdit;");
        setter.visitInsn(Opcodes.RETURN);
        setter.visitMaxs(0, 0);
        setter.visitEnd();

        final MethodVisitor stop = cw.visitMethod(Opcodes.ACC_PUBLIC, "stopCellEditing", "()Z", null, null);
        stop.visitCode();
        stop.visitVarInsn(Opcodes.ALOAD, 0);
        stop.visitFieldInsn(Opcodes.GETFIELD, internalName, "mgr", "Ljavax/swing/undo/UndoManager;");
        stop.visitVarInsn(Opcodes.ALOAD, 0);
        stop.visitFieldInsn(Opcodes.GETFIELD, internalName, "nextEdit", "Ljavax/swing/undo/UndoableEdit;");
        stop.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "javax/swing/undo/UndoManager",
                "addEdit",
                "(Ljavax/swing/undo/UndoableEdit;)Z",
                false);
        stop.visitInsn(Opcodes.IRETURN);
        stop.visitMaxs(0, 0);
        stop.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class ByteArrayClassLoader extends ClassLoader {
        ByteArrayClassLoader() {
            super(MultiUndoManagerHistoryIntegrationTest.class.getClassLoader());
        }

        Class<?> define(final String binaryName, final byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
