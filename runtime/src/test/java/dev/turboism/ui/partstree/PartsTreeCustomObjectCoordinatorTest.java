package dev.turboism.ui.partstree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.customtree.TreeNodeSelectors;
import dev.turboism.adapter.cubism.partstree.PartsTreeCustomObjectBridge;
import dev.turboism.adapter.cubism.partstree.PartsTreeCustomObjectHostProfile;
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

final class PartsTreeCustomObjectCoordinatorTest {

    @Test
    void pausedRowPreservesSharedRendererFont() throws Exception {
        final String typeId = "mirror-relation";
        final PartsTreeCustomObjectType type = new PartsTreeCustomObjectType(
                typeId, "Mirror Relation", Optional.empty(), List.of(), new PartsTreeCustomObjectHandler() {});
        final PartsTreeCustomObject object = PartsTreeCustomObject.builder("model-1", "rel-1", typeId, "Left <-> Right")
                .status(PartsTreeCustomObjectStatus.PAUSED)
                .build();
        final PartsTreeSyntheticEntry entry = new PartsTreeSyntheticEntry("dev.turboism.test.plugin", object, type);
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final JLabel renderer = new JLabel();
            final java.awt.Font hostFont = renderer.getFont().deriveFont(java.awt.Font.BOLD);
            renderer.setFont(hostFont);
            assertTrue(NativePartsTreeCustomObjectBridge.styleSyntheticRow(renderer, entry));
            assertEquals(hostFont, renderer.getFont());
        });
    }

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
        assertFalse(coordinator.hasAnyObjects());
        final Registration typeReg = registry.registerType(type);
        assertTrue(coordinator.revision() > initialRev);
        assertFalse(coordinator.hasAnyObjects());

        try (AutoCloseable ignored = NativePartsTreeCustomObjectBridge.install(coordinator)) {
            assertFalse(NativePartsTreeCustomObjectBridge.hasAnyObjects());

            final PartsTreeCustomObject obj = PartsTreeCustomObject.builder(
                            "model-1", "rel-1", "mirror-relation", "Left <-> Right")
                    .parentPartId(Optional.of(new PartId("PartEye")))
                    .status(PartsTreeCustomObjectStatus.ACTIVE)
                    .statusBadge("SYNC")
                    .build();
            final Registration objReg = registry.upsertObject(obj);
            assertTrue(coordinator.hasAnyObjects());
            assertTrue(NativePartsTreeCustomObjectBridge.hasAnyObjects());
            assertEquals(1, coordinator.entriesForModel("model-1").size());
            assertEquals(
                    "Left <-> Right [SYNC]",
                    coordinator.entriesForModel("model-1").get(0).formattedLabel());
            assertEquals(2, refreshes.get());

            objReg.close();
            assertFalse(coordinator.hasAnyObjects());
            assertFalse(NativePartsTreeCustomObjectBridge.hasAnyObjects());
            assertTrue(coordinator.entriesForModel("model-1").isEmpty());
            assertFalse(registry.removeObject("model-1", "rel-1"));

            registry.upsertObject(obj);
            assertTrue(coordinator.hasAnyObjects());
            assertEquals(1, coordinator.entriesForModel("model-1").size());

            scope.close();
            assertFalse(coordinator.hasAnyObjects());
            assertFalse(NativePartsTreeCustomObjectBridge.hasAnyObjects());
            assertTrue(coordinator.entriesForModel("model-1").isEmpty());
            assertThrows(IllegalStateException.class, () -> registry.upsertObject(obj));
            typeReg.close();
        }
        assertFalse(NativePartsTreeCustomObjectBridge.hasAnyObjects());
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
    void reviewedProfilesSelectObfuscatedPartsTreeMembersByVersion() throws Exception {
        final PartsTreeCustomObjectHostProfile v500 = profileOf("5.0.00");
        assertEquals("F", v500.buildTreeMethod());
        assertEquals("h", v500.nodeSelectors().getUserObjectMethod());
        assertEquals("com/live2d/cubism/view/palette/parts/CPartsTreeTable/c", v500.treeCellRendererClass());
        final PartsTreeCustomObjectHostProfile v510 = profileOf("5.1.00");
        assertEquals("i", v510.nodeSelectors().getUserObjectMethod());
        assertEquals("l", v510.nodeSelectors().getChildrenMethod());
        for (final String version : List.of("5.1.02", "5.1.03")) {
            assertEquals("j", profileOf(version).nodeSelectors().getUserObjectMethod(), version);
            assertEquals("m", profileOf(version).nodeSelectors().getChildrenMethod(), version);
        }
        for (final String version : List.of("5.2.00", "5.2.01", "5.2.02")) {
            assertEquals("G", profileOf(version).buildTreeMethod(), version);
        }
        final PartsTreeCustomObjectHostProfile v5203 = profileOf("5.2.03");
        assertEquals("H", v5203.buildTreeMethod());
        assertEquals("h", v5203.nodeSelectors().getUserObjectMethod());
        assertEquals("com/live2d/cubism/view/palette/parts/CPartsTreeTable/c", v5203.treeCellRendererClass());
        final PartsTreeCustomObjectHostProfile v5302 = profileOf("5.3.02");
        assertEquals("I", v5302.buildTreeMethod());
        assertEquals("i", v5302.nodeSelectors().getUserObjectMethod());
        assertEquals("com/live2d/cubism/view/palette/parts/CPartsTreeTable/f", v5302.treeCellRendererClass());
        assertEquals("H", profileOf("5.3.03").buildTreeMethod());
        assertEquals("H", profileOf("5.3.04").buildTreeMethod());
        final String refDir = System.getProperty("turboism.test.cubismRefDir", "");
        if (!refDir.isBlank()) {
            verifyRealHostJars(Path.of(refDir));
        }
    }

    private static PartsTreeCustomObjectHostProfile profileOf(final String version) {
        return PartsTreeCustomObjectHostProfile.forReviewedVersion(version).orElseThrow();
    }

    @Test
    void transformerEnforcesReviewedBuildTreeSelector() {
        final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {};
        final PartsTreeCustomObjectHostProfile profile =
                PartsTreeCustomObjectHostProfile.forReviewedVersion("5.3.02").orElseThrow();
        final String owner = profile.partsPanelOwner();

        final PartsTreeCustomObjectTransformer mismatched = new PartsTreeCustomObjectTransformer(loader, profile);
        assertNull(mismatched.transform(null, loader, owner, null, null, partsPanelBytes(profile, "H")));
        assertEquals(0, mismatched.panelSites());
        assertTrue(mismatched.wovenOwners().isEmpty());

        final PartsTreeCustomObjectTransformer matched = new PartsTreeCustomObjectTransformer(loader, profile);
        assertNotNull(matched.transform(null, loader, owner, null, null, partsPanelBytes(profile, "I")));
        assertEquals(2, matched.panelSites());
        assertTrue(matched.wovenOwners().contains(owner));
    }

    @Test
    void transformerWeavesNativeTreeCellRendererWithoutReplacingInstance() throws Exception {
        final String owner = PartsTreeCustomObjectHostProfile.defaultProfile().treeCellRendererClass();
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
            final PartsTreeCustomObjectHostProfile profile = profileOf(version);
            try (JarFile jar = new JarFile(entry.getValue().toFile())) {
                final Map<String, Set<String>> panel = methods(jar, profile.partsPanelOwner());
                assertTrue(
                        panel.getOrDefault(profile.buildTreeMethod(), Set.of()).stream()
                                .anyMatch(descriptor -> descriptor.startsWith(profile.buildTreeDescPrefix())),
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

    private static byte[] partsPanelBytes(
            final PartsTreeCustomObjectHostProfile profile, final String buildTreeMethod) {
        final String owner = profile.partsPanelOwner();
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        final MethodVisitor ctor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor build = writer.visitMethod(
                Opcodes.ACC_PRIVATE, buildTreeMethod, "()L" + profile.partsTreeTablePrefix() + "b;", null, null);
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
