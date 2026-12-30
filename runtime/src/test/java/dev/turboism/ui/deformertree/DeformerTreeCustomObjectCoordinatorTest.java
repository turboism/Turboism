package dev.turboism.ui.deformertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.customtree.TreeNodeSelectors;
import dev.turboism.adapter.cubism.deformertree.DeformerTreeCustomObjectBridge;
import dev.turboism.adapter.cubism.deformertree.DeformerTreeCustomObjectHostProfile;
import dev.turboism.adapter.cubism.deformertree.DeformerTreeCustomObjectTransformer;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectAction;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectHandler;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectStatus;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectType;
import dev.turboism.sdk.ui.deformertree.DeformerTreeParentTarget;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTree;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.TreeCellRenderer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class DeformerTreeCustomObjectCoordinatorTest {

    @Test
    void pausedRowPreservesSharedRendererFont() throws Exception {
        final String typeId = "virtual-bone";
        final DeformerTreeCustomObjectType type = new DeformerTreeCustomObjectType(
                typeId, "Bone Deformer", Optional.empty(), List.of(), new DeformerTreeCustomObjectHandler() {});
        final DeformerTreeCustomObject object = DeformerTreeCustomObject.builder("model-1", "bone-1", typeId, "Spine")
                .status(DeformerTreeCustomObjectStatus.PAUSED)
                .build();
        final DeformerTreeSyntheticEntry entry =
                new DeformerTreeSyntheticEntry("dev.turboism.test.plugin", object, type);
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final JLabel renderer = new JLabel();
            final java.awt.Font hostFont = renderer.getFont().deriveFont(java.awt.Font.BOLD);
            renderer.setFont(hostFont);
            assertTrue(NativeDeformerTreeCustomObjectBridge.styleSyntheticRow(renderer, entry));
            assertEquals(hostFont, renderer.getFont());
        });
    }

    @Test
    void registersUpsertsRevisesAndCleansUpOnScopeClose() throws Exception {
        final DeformerTreeCustomObjectCoordinator coordinator = new DeformerTreeCustomObjectCoordinator();
        final AtomicInteger refreshes = new AtomicInteger();
        coordinator.addRefreshListener(refreshes::incrementAndGet);

        final DisposableScope scope = new DisposableScope();
        final RuntimeDeformerTreeCustomObjectRegistry registry = new RuntimeDeformerTreeCustomObjectRegistry(
                "dev.turboism.test.plugin", PermissionChecker.allowAll(), coordinator, scope);

        final DeformerTreeCustomObjectType type = new DeformerTreeCustomObjectType(
                "virtual-bone",
                "Bone Deformer",
                Optional.empty(),
                List.of(DeformerTreeCustomObjectAction.item("edit", "Edit")),
                new DeformerTreeCustomObjectHandler() {});

        final long initialRev = coordinator.revision();
        assertFalse(coordinator.hasAnyObjects());
        final Registration typeReg = registry.registerType(type);
        assertTrue(coordinator.revision() > initialRev);
        assertFalse(coordinator.hasAnyObjects());

        try (AutoCloseable ignored = NativeDeformerTreeCustomObjectBridge.install(coordinator)) {
            assertFalse(NativeDeformerTreeCustomObjectBridge.hasAnyObjects());

            final DeformerTreeCustomObject obj = DeformerTreeCustomObject.builder(
                            "model-1", "bone-1", "virtual-bone", "Spine")
                    .parentNativeDeformerGuid(Optional.of("guid-native-warp"))
                    .childNativeObjectGuids(List.of("guid-artmesh-1"))
                    .status(DeformerTreeCustomObjectStatus.ACTIVE)
                    .statusBadge("IK")
                    .build();
            final Registration objReg = registry.upsertObject(obj);
            assertTrue(coordinator.hasAnyObjects());
            assertTrue(NativeDeformerTreeCustomObjectBridge.hasAnyObjects());
            assertEquals(1, coordinator.entriesForModel("model-1").size());
            assertEquals(
                    "Spine [IK]", coordinator.entriesForModel("model-1").get(0).formattedLabel());
            assertEquals(
                    Optional.of("guid-native-warp"),
                    coordinator.entriesForModel("model-1").get(0).object().parentNativeDeformerGuid());
            assertEquals(
                    List.of("guid-artmesh-1"),
                    coordinator.entriesForModel("model-1").get(0).object().childNativeObjectGuids());
            assertEquals(2, refreshes.get());

            objReg.close();
            assertFalse(coordinator.hasAnyObjects());
            assertFalse(NativeDeformerTreeCustomObjectBridge.hasAnyObjects());
            assertTrue(coordinator.entriesForModel("model-1").isEmpty());
            assertFalse(registry.removeObject("model-1", "bone-1"));

            registry.upsertObject(obj);
            assertTrue(coordinator.hasAnyObjects());
            assertEquals(1, coordinator.entriesForModel("model-1").size());

            scope.close();
            assertFalse(coordinator.hasAnyObjects());
            assertFalse(NativeDeformerTreeCustomObjectBridge.hasAnyObjects());
            assertTrue(coordinator.entriesForModel("model-1").isEmpty());
            assertThrows(IllegalStateException.class, () -> registry.upsertObject(obj));
            typeReg.close();
        }
        assertFalse(NativeDeformerTreeCustomObjectBridge.hasAnyObjects());
    }

    @Test
    void rendersInspectorViewAndDispatchesReparentAndNativeChildAttach() throws Exception {
        final DeformerTreeCustomObjectCoordinator coordinator = new DeformerTreeCustomObjectCoordinator();
        final AtomicReference<String> receivedAction = new AtomicReference<>();
        final AtomicReference<DeformerTreeParentTarget> receivedParentTarget = new AtomicReference<>();
        final AtomicReference<String> receivedNativeChildGuid = new AtomicReference<>();
        final DisposableScope scope = new DisposableScope();
        final RuntimeDeformerTreeCustomObjectRegistry registry = new RuntimeDeformerTreeCustomObjectRegistry(
                "dev.turboism.test.plugin", PermissionChecker.allowAll(), coordinator, scope);
        final DeformerTreeCustomObjectType type = new DeformerTreeCustomObjectType(
                "virtual-bone", "Bone Deformer", Optional.empty(), List.of(), new DeformerTreeCustomObjectHandler() {
                    @Override
                    public Optional<PanelView> buildInspectorView(final DeformerTreeCustomObject object) {
                        return Optional.of(PanelView.column(
                                PanelView.text(object.displayName()),
                                PanelView.button("btn-reset", "Reset", "action.reset")));
                    }

                    @Override
                    public void onInspectorAction(
                            final DeformerTreeCustomObject object,
                            final String actionId,
                            final Optional<UiActionEvent> event) {
                        receivedAction.set(object.objectId() + ":" + actionId);
                    }

                    @Override
                    public void onReparentRequested(
                            final DeformerTreeCustomObject object, final DeformerTreeParentTarget target) {
                        receivedParentTarget.set(target);
                    }

                    @Override
                    public void onNativeChildAttachRequested(
                            final DeformerTreeCustomObject parentObject, final String nativeObjectGuid) {
                        receivedNativeChildGuid.set(parentObject.objectId() + "<-" + nativeObjectGuid);
                    }
                });
        registry.registerType(type);
        registry.upsertObject(DeformerTreeCustomObject.builder("m1", "bone-9", "virtual-bone", "Arm Bone")
                .build());

        try (AutoCloseable ignored = NativeDeformerTreeCustomObjectBridge.install(coordinator)) {
            final DeformerTreeSyntheticEntry entry = NativeDeformerTreeCustomObjectBridge.findEntry(
                            "dev.turboism.test.plugin", "m1", "bone-9")
                    .orElseThrow();
            final JComponent rendered = NativeDeformerTreeCustomObjectBridge.buildInspectorComponent(entry, () -> {});
            assertNotNull(rendered);
            final JButton resetBtn = findButtonByName(rendered, "btn-reset");
            assertNotNull(resetBtn);
            resetBtn.doClick();
            assertEquals("bone-9:action.reset", receivedAction.get());

            final DeformerTreeParentTarget target = new DeformerTreeParentTarget.NativeObject("guid-warp-root");
            NativeDeformerTreeCustomObjectBridge.dispatchReparentRequested(entry, target);
            assertEquals(target, receivedParentTarget.get());

            NativeDeformerTreeCustomObjectBridge.dispatchNativeChildAttachRequested(entry, "guid-mesh-hand");
            assertEquals("bone-9<-guid-mesh-hand", receivedNativeChildGuid.get());
        } finally {
            scope.close();
        }
    }

    @Test
    void reviewedProfilesSelectObfuscatedDeformerTreeMembersByVersion() throws Exception {
        final DeformerTreeCustomObjectHostProfile v500 = profileOf("5.0.00");
        assertEquals("w", v500.buildTreeMethod());
        assertEquals("h", v500.nodeSelectors().getUserObjectMethod());
        assertEquals("com/live2d/cubism/view/palette/deformer/CDeformerTreeTable/b", v500.treeCellRendererClass());

        final DeformerTreeCustomObjectHostProfile v510 = profileOf("5.1.00");
        assertEquals("i", v510.nodeSelectors().getUserObjectMethod());
        assertEquals("l", v510.nodeSelectors().getChildrenMethod());

        for (final String version : List.of("5.1.02", "5.1.03")) {
            assertEquals("j", profileOf(version).nodeSelectors().getUserObjectMethod(), version);
            assertEquals("m", profileOf(version).nodeSelectors().getChildrenMethod(), version);
        }

        final DeformerTreeCustomObjectHostProfile v5302 = profileOf("5.3.02");
        assertEquals("y", v5302.buildTreeMethod());
        assertEquals("i", v5302.nodeSelectors().getUserObjectMethod());
        assertEquals("com/live2d/cubism/view/palette/deformer/CDeformerTreeTable/b", v5302.treeCellRendererClass());

        final String refDir = System.getProperty("turboism.test.cubismRefDir", "");
        if (!refDir.isBlank()) {
            verifyRealHostJars(Path.of(refDir));
        }
    }

    private static DeformerTreeCustomObjectHostProfile profileOf(final String version) {
        return DeformerTreeCustomObjectHostProfile.forReviewedVersion(version).orElseThrow();
    }

    @Test
    void transformerEnforcesReviewedBuildTreeSelector() {
        final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {};
        final DeformerTreeCustomObjectHostProfile profile =
                DeformerTreeCustomObjectHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final String owner = profile.deformerPanelOwner();

        final DeformerTreeCustomObjectTransformer mismatched = new DeformerTreeCustomObjectTransformer(loader, profile);
        assertNull(mismatched.transform(null, loader, owner, null, null, deformerPanelBytes(profile, "WRONG")));
        assertEquals(0, mismatched.panelSites());
        assertTrue(mismatched.wovenOwners().isEmpty());

        final DeformerTreeCustomObjectTransformer matched = new DeformerTreeCustomObjectTransformer(loader, profile);
        assertNotNull(matched.transform(
                null, loader, owner, null, null, deformerPanelBytes(profile, profile.buildTreeMethod())));
        assertEquals(2, matched.panelSites());
        assertTrue(matched.wovenOwners().contains(owner));
    }

    @Test
    void transformerWeavesNativeTreeCellRendererWithoutReplacingInstance() throws Exception {
        final String owner =
                DeformerTreeCustomObjectHostProfile.defaultProfile().treeCellRendererClass();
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
        render.visitLdcInsn("native-deformer-row");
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
        final DeformerTreeCustomObjectTransformer transformer = new DeformerTreeCustomObjectTransformer(loader);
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
        final Object previous = System.getProperties().put(DeformerTreeCustomObjectBridge.AFTER_RENDER_CELL_SLOT, slot);
        try {
            final Object fakeNode = new Object();
            final java.awt.Component rendered =
                    renderer.getTreeCellRendererComponent(new JTree(), fakeNode, false, false, true, 0, false);
            assertInstanceOf(JLabel.class, rendered);
            assertSame(rendered, seenComponent.get());
            assertSame(fakeNode, seenValue.get());
        } finally {
            if (previous == null) {
                System.getProperties().remove(DeformerTreeCustomObjectBridge.AFTER_RENDER_CELL_SLOT, slot);
            } else {
                System.getProperties().put(DeformerTreeCustomObjectBridge.AFTER_RENDER_CELL_SLOT, previous);
            }
        }
    }

    private static void verifyRealHostJars(final Path root) throws IOException {
        final Map<String, Path> jars = new TreeMap<>();
        try (Stream<Path> versions = Files.list(root)) {
            versions.filter(Files::isDirectory).forEach(dir -> {
                final Path jar = dir.resolve("Live2D_Cubism.jar");
                if (Files.isRegularFile(jar)) {
                    jars.put(dir.getFileName().toString(), jar);
                }
            });
        }
        assertFalse(jars.isEmpty(), "No reviewed host JARs under " + root);
        for (final Map.Entry<String, Path> entry : jars.entrySet()) {
            final String version = entry.getKey();
            final DeformerTreeCustomObjectHostProfile profile = profileOf(version);
            try (JarFile jar = new JarFile(entry.getValue().toFile())) {
                final Map<String, Set<String>> panel = methods(jar, profile.deformerPanelOwner());
                assertTrue(
                        panel.getOrDefault(profile.buildTreeMethod(), Set.of()).contains(profile.buildTreeDesc()),
                        version + " build-tree method");
                final TreeNodeSelectors selectors = profile.nodeSelectors();
                final Map<String, Set<String>> node = methods(jar, profile.treeNodeBaseClass());
                assertTrue(
                        node.getOrDefault(selectors.getChildrenMethod(), Set.of())
                                .contains("()Ljava/util/List;"),
                        version + " node children getter");
                assertEquals(
                        selectors.getUserObjectMethod(),
                        firstNodeObjectGetter(
                                readClass(jar, profile.treeCellRendererClass()), profile.treeNodeBaseClass()),
                        version + " node user-object getter");
            }
        }
    }

    private static Map<String, Set<String>> methods(final JarFile jar, final String owner) throws IOException {
        final Map<String, Set<String>> methods = new HashMap<>();
        new ClassReader(readClass(jar, owner))
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                methods.computeIfAbsent(name, ignored -> new HashSet<>())
                                        .add(descriptor);
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return methods;
    }

    private static byte[] readClass(final JarFile jar, final String internalName) throws IOException {
        final JarEntry entry = jar.getJarEntry(internalName + ".class");
        assertNotNull(entry, "Missing class " + internalName + " in " + jar.getName());
        try (InputStream input = jar.getInputStream(entry)) {
            return input.readAllBytes();
        }
    }

    private static String firstNodeObjectGetter(final byte[] rendererBytes, final String treeNodeBaseClass) {
        final String[] found = {null};
        new ClassReader(rendererBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!"getTreeCellRendererComponent".equals(name)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String calledName,
                                            final String calledDescriptor,
                                            final boolean isInterface) {
                                        if (found[0] == null
                                                && opcode == Opcodes.INVOKEVIRTUAL
                                                && treeNodeBaseClass.equals(owner)
                                                && "()Ljava/lang/Object;".equals(calledDescriptor)) {
                                            found[0] = calledName;
                                        }
                                    }
                                };
                            }
                        },
                        0);
        assertNotNull(found[0], "Renderer does not read a tree-node object");
        return found[0];
    }

    private static byte[] deformerPanelBytes(
            final DeformerTreeCustomObjectHostProfile profile, final String buildTreeMethod) {
        final String owner = profile.deformerPanelOwner();
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        final MethodVisitor ctor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor build =
                writer.visitMethod(Opcodes.ACC_PRIVATE, buildTreeMethod, profile.buildTreeDesc(), null, null);
        build.visitCode();
        build.visitInsn(Opcodes.ACONST_NULL);
        build.visitInsn(Opcodes.ARETURN);
        build.visitMaxs(0, 0);
        build.visitEnd();

        final MethodVisitor attach = writer.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                profile.attachTableMethod(),
                profile.attachTableDesc(),
                null,
                null);
        attach.visitCode();
        attach.visitInsn(Opcodes.RETURN);
        attach.visitMaxs(0, 0);
        attach.visitEnd();

        writer.visitEnd();
        return writer.toByteArray();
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
