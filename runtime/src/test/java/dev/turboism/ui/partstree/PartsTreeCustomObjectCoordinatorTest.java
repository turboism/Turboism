package dev.turboism.ui.partstree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.partstree.PartsTreeCustomObjectBridge;
import dev.turboism.adapter.cubism.partstree.PartsTreeCustomObjectTransformer;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectAction;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectHandler;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTree;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.TreeCellRenderer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class PartsTreeCustomObjectCoordinatorTest {

    @Test
    void registersUpsertsRevisesAndCleansUpOnScopeClose() throws Exception {
        final PartsTreeCustomObjectCoordinator coordinator = new PartsTreeCustomObjectCoordinator();
        final AtomicInteger refreshes = new AtomicInteger();
        coordinator.addRefreshListener(refreshes::incrementAndGet);

        final DisposableScope scope = new DisposableScope();
        final RuntimePartsTreeCustomObjectRegistry registry = new RuntimePartsTreeCustomObjectRegistry(
                "dev.turboism.test.plugin", PermissionChecker.allowAll(), coordinator, scope);

        final PartsTreeCustomObjectType type = new PartsTreeCustomObjectType(
                "mirror-relation",
                "Mirror Relation",
                Optional.empty(),
                List.of(PartsTreeCustomObjectAction.item("edit", "Edit")),
                new PartsTreeCustomObjectHandler() {});

        final long initialRev = coordinator.revision();
        final Registration typeReg = registry.registerType(type);
        assertTrue(coordinator.revision() > initialRev);

        final PartsTreeCustomObject obj = PartsTreeCustomObject.builder(
                        "model-1", "rel-1", "mirror-relation", "Left <-> Right")
                .parentPartId(Optional.of(new PartId("PartEye")))
                .status(PartsTreeCustomObjectStatus.ACTIVE)
                .statusBadge("SYNC")
                .build();
        final Registration objReg = registry.upsertObject(obj);
        assertEquals(1, coordinator.entriesForModel("model-1").size());
        assertEquals(
                "Left <-> Right [SYNC]",
                coordinator.entriesForModel("model-1").get(0).formattedLabel());
        assertEquals(2, refreshes.get());

        objReg.close();
        assertTrue(coordinator.entriesForModel("model-1").isEmpty());
        assertFalse(registry.removeObject("model-1", "rel-1"));

        registry.upsertObject(obj);
        assertEquals(1, coordinator.entriesForModel("model-1").size());

        scope.close();
        assertTrue(coordinator.entriesForModel("model-1").isEmpty());
        assertThrows(IllegalStateException.class, () -> registry.upsertObject(obj));
        typeReg.close();
    }

    @Test
    void rendersCustomObjectInspectorViewAndDispatchesInspectorAction() throws Exception {
        final PartsTreeCustomObjectCoordinator coordinator = new PartsTreeCustomObjectCoordinator();
        final AtomicReference<String> receivedAction = new AtomicReference<>();
        final DisposableScope scope = new DisposableScope();
        final RuntimePartsTreeCustomObjectRegistry registry = new RuntimePartsTreeCustomObjectRegistry(
                "dev.turboism.test.plugin", PermissionChecker.allowAll(), coordinator, scope);
        final PartsTreeCustomObjectType type = new PartsTreeCustomObjectType(
                "mirror-relation", "Mirror Relation", Optional.empty(), List.of(), new PartsTreeCustomObjectHandler() {
                    @Override
                    public Optional<PanelView> buildInspectorView(final PartsTreeCustomObject object) {
                        return Optional.of(PanelView.column(
                                PanelView.text(object.displayName()),
                                PanelView.button("btn-sync", "Sync", "action.sync")));
                    }

                    @Override
                    public void onInspectorAction(
                            final PartsTreeCustomObject object,
                            final String actionId,
                            final Optional<UiActionEvent> event) {
                        receivedAction.set(object.objectId() + ":" + actionId);
                    }
                });
        registry.registerType(type);
        registry.upsertObject(PartsTreeCustomObject.builder("m1", "rel-9", "mirror-relation", "Arm Pair")
                .build());

        try (AutoCloseable ignored = NativePartsTreeCustomObjectBridge.install(coordinator)) {
            final PartsTreeSyntheticEntry entry = NativePartsTreeCustomObjectBridge.findEntry(
                            "dev.turboism.test.plugin", "m1", "rel-9")
                    .orElseThrow();
            final JComponent rendered = NativePartsTreeCustomObjectBridge.buildInspectorComponent(entry, () -> {});
            assertNotNull(rendered);
            final JButton syncBtn = findButtonByName(rendered, "btn-sync");
            assertNotNull(syncBtn);
            syncBtn.doClick();
            assertEquals("rel-9:action.sync", receivedAction.get());
        } finally {
            scope.close();
        }
    }

    @Test
    void transformerWeavesNativeTreeCellRendererWithoutReplacingInstance() throws Exception {
        final String owner = PartsTreeCustomObjectTransformer.PARTS_TREE_TABLE_PREFIX + "f";
        final String binaryName = owner.replace('/', '.');
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "javax/swing/tree/DefaultTreeCellRenderer", null);
        final MethodVisitor ctor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/tree/DefaultTreeCellRenderer", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor render = writer.visitMethod(
                Opcodes.ACC_PUBLIC,
                "getTreeCellRendererComponent",
                "(Ljavax/swing/JTree;Ljava/lang/Object;ZZZIZ)Ljava/awt/Component;",
                null,
                null);
        render.visitCode();
        render.visitTypeInsn(Opcodes.NEW, "javax/swing/JLabel");
        render.visitInsn(Opcodes.DUP);
        render.visitLdcInsn("native-row");
        render.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/JLabel", "<init>", "(Ljava/lang/String;)V", false);
        render.visitInsn(Opcodes.ARETURN);
        render.visitMaxs(0, 0);
        render.visitEnd();
        writer.visitEnd();
        final byte[] rawBytes = writer.toByteArray();

        final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {
            Class<?> define(final String name, final byte[] bytes) {
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
        final PartsTreeCustomObjectTransformer transformer = new PartsTreeCustomObjectTransformer(loader);
        final byte[] woven = transformer.transform(null, loader, owner, null, null, rawBytes);
        assertNotNull(woven);
        assertTrue(transformer.wovenOwners().contains(owner));

        final Class<?> rendererClass = (Class<?>) loader.getClass()
                .getDeclaredMethod("define", String.class, byte[].class)
                .invoke(loader, binaryName, woven);
        final TreeCellRenderer renderer =
                (TreeCellRenderer) rendererClass.getDeclaredConstructor().newInstance();
        assertTrue(DefaultTreeCellRenderer.class.isInstance(renderer));

        final AtomicReference<Object> seenComponent = new AtomicReference<>();
        final AtomicReference<Object> seenValue = new AtomicReference<>();
        final java.util.function.BiConsumer<Object, Object> slot = (component, value) -> {
            seenComponent.set(component);
            seenValue.set(value);
        };
        final Object previous = System.getProperties().put(PartsTreeCustomObjectBridge.AFTER_RENDER_CELL_SLOT, slot);
        try {
            final Object fakeNode = new Object();
            final java.awt.Component rendered =
                    renderer.getTreeCellRendererComponent(new JTree(), fakeNode, false, false, true, 0, false);
            assertInstanceOf(JLabel.class, rendered);
            assertSame(rendered, seenComponent.get());
            assertSame(fakeNode, seenValue.get());
        } finally {
            if (previous == null) {
                System.getProperties().remove(PartsTreeCustomObjectBridge.AFTER_RENDER_CELL_SLOT, slot);
            } else {
                System.getProperties().put(PartsTreeCustomObjectBridge.AFTER_RENDER_CELL_SLOT, previous);
            }
        }
    }

    private static JButton findButtonByName(final java.awt.Component root, final String name) {
        if (root instanceof JButton btn && name.equals(btn.getName())) {
            return btn;
        }
        if (root instanceof java.awt.Container container) {
            for (final java.awt.Component child : container.getComponents()) {
                final JButton found = findButtonByName(child, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
