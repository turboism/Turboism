package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.command.EditorCommandAdapter;
import dev.turboism.adapter.cubism.command.VerifiedEditorCommandAdapter;
import dev.turboism.adapter.cubism.editor.history.SwingUndoBridge;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.EntrypointSubscriberCatalog;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class HostConnectionBindingSwingUndoTest {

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

    @Test
    void hostSessionBindsSwingUndoIngressOnAttachExposesSubEditorSnapshotsAndDetachesOnClose() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final String editsMethodName = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS)
                .memberName();
        final Class<?> managerClass = loader.define(
                managerInternal.replace('/', '.'), generateSwingUndoManagerClass(managerInternal, editsMethodName));
        final UndoManager swingManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("swing-undo-test");
            final List<CubismOperation> observedOps = new CopyOnWriteArrayList<>();
            final CountDownLatch delivered = new CountDownLatch(1);
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new HostUiSubscriber(observedOps, delivered))));
            owner.activate();

            final HostSession session = new HostSession(
                    () -> Optional.of(HostSessionTest.descriptor("swing-session-1")),
                    ignored -> new HostAdapterConnection() {
                        @Override
                        public RuntimeHostAdapters adapters() {
                            return HostSessionTest.adapters("swing-session-1");
                        }

                        @Override
                        public VerifiedMemberResolver editorModelResolver() {
                            return swingResolver;
                        }

                        @Override
                        public void close() {}
                    });
            session.editorObjectLifecycle().semantic().attachEventBroker(broker);

            try {
                assertEquals(HostSession.State.ACTIVE, session.refresh());

                final UndoableEdit edit = new AbstractUndoableEdit() {
                    @Override
                    public String getPresentationName() {
                        return "Raw Unlocalized Host Edit";
                    }
                };
                swingManager.addEdit(edit);
                SwingUndoBridge.ingress().accept(swingManager, edit);

                // Wait for SwingUtilities.invokeLater drain scheduled by SwingUndoIngress
                SwingUtilities.invokeAndWait(() -> {});
                session.editorObjectLifecycle().semantic().awaitIdle();
                assertTrue(
                        delivered.await(5, TimeUnit.SECONDS),
                        "sub-editor edit must deliver a semantic operation event");

                assertFalse(observedOps.isEmpty(), "sub-editor edit must publish a semantic operation");
                assertTrue(
                        observedOps.stream().noneMatch(op -> op == CubismOperation.EXECUTE_EDITOR_COMMAND),
                        "sub-editor edit must never publish EXECUTE_EDITOR_COMMAND: " + observedOps);

                final List<HistorySnapshot> subSnapshots = session.history().subEditorSnapshots();
                assertEquals(1, subSnapshots.size(), "subEditorSnapshots() must expose tracked Swing manager");
                assertEquals(1, subSnapshots.get(0).entries().size());
                assertEquals(
                        "SWING.UNKNOWN", subSnapshots.get(0).entries().get(0).label());
            } finally {
                session.close();
            }

            // After close, subEditorSnapshots() fails closed to empty list
            assertTrue(session.history().subEditorSnapshots().isEmpty());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void dynamicEditorCommandAdapterDelegatesConditionalVetoGuardAndSessionAttachReflectsIt() {
        final DynamicEditorCommandAdapter dynamic = new DynamicEditorCommandAdapter();
        assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(dynamic));

        final VerifiedEditorCommandAdapter verified = new VerifiedEditorCommandAdapter(null, null, null);
        try {
            dynamic.connect(verified);
            assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(dynamic));
            dynamic.deactivate();
            assertFalse(DeferredSemanticLifecycleScope.isVetoGuarded(dynamic));

            final HostSession session = new HostSession(
                    () -> Optional.of(HostSessionTest.descriptor("param-group-binding-session")),
                    ignored -> new HostAdapterConnection() {
                        @Override
                        public RuntimeHostAdapters adapters() {
                            return HostSessionTest.adapters("param-group-binding-session");
                        }

                        @Override
                        public EditorCommandAdapter editorCommands() {
                            return verified;
                        }

                        @Override
                        public void close() {}
                    });
            try {
                assertEquals(HostSession.State.ACTIVE, session.refresh());
                assertTrue(
                        DeferredSemanticLifecycleScope.isVetoGuarded(session.editorCommands()),
                        "HostSession attached with VerifiedEditorCommandAdapter must expose veto-guarded command adapter");
            } finally {
                session.close();
            }
            assertFalse(
                    DeferredSemanticLifecycleScope.isVetoGuarded(session.editorCommands()),
                    "Detached HostSession must fall back to non-veto-guarded unavailable adapter");
        } finally {
            verified.close();
        }
    }

    public static final class HostUiSubscriber {
        private final List<CubismOperation> observed;
        private final CountDownLatch delivered;

        HostUiSubscriber(final List<CubismOperation> observed, final CountDownLatch delivered) {
            this.observed = observed;
            this.delivered = delivered;
        }

        @SubscribeEvent
        public void onAfter(final CubismOperationLifecycleEvent.After event) {
            if (event.operation().origin() == CubismOperationOrigin.HOST_UI) {
                observed.add(event.operation().operation());
                delivered.countDown();
            }
        }
    }

    private static byte[] generateSwingUndoManagerClass(final String internalName, final String editsMethodName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "javax/swing/undo/UndoManager", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/UndoManager", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        for (final String methodName : List.of("canUndo", "canRedo")) {
            mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()Z", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/UndoManager", methodName, "()Z", false);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }

        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, editsMethodName, "()Ljava/util/List;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, "javax/swing/undo/CompoundEdit", "edits", "Ljava/util/Vector;");
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class DynamicLoader extends ClassLoader {
        DynamicLoader() {
            super(HostConnectionBindingSwingUndoTest.class.getClassLoader());
        }

        Class<?> define(final String binaryName, final byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
