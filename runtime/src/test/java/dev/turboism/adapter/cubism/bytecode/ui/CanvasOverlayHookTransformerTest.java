package dev.turboism.adapter.cubism.bytecode.ui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.turboism.mapping.verification.CanvasOverlayVerificationManifest;
import dev.turboism.mapping.verification.ReviewedCubismArtifactRoots;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.ui.overlay.NativeCanvasOverlayBridge;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class CanvasOverlayHookTransformerTest {

    private static final String MODELING_VIEW_INTERNAL = "com/live2d/cubism/view/context/CEViewContext_ModelingView";
    private static final String ACTION_MANAGER_INTERNAL =
            "com/live2d/cubism/view/context/actionManager/CEActionManager";
    private static final String GL_DESC = "Lcom/live2d/graphics3d/gl/a;";
    private static final String ACTION_PACK_DESC = "Lcom/live2d/cubism/view/context/actionManager/N;";

    @AfterEach
    void clearSlots() {
        System.getProperties().remove(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.KEY_PRESSED_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.FAILURE_PROPERTY);
    }

    @Test
    void weavesLoaderNeutralHooksWithoutDevTurboismBytecodeReferences() throws Exception {
        final IsolatedLoader loader = new IsolatedLoader();
        final StaticSelector updateSceneSelector = StaticSelector.method(
                "cubism.ui-canvas-overlay.modeling-view.update-scene",
                MODELING_VIEW_INTERNAL,
                "updateScene",
                "(" + GL_DESC + ")V",
                Opcodes.ACC_PUBLIC);
        final StaticSelector keyPressedSelector = StaticSelector.method(
                "cubism.ui-canvas-overlay.modeling-view.key-pressed",
                MODELING_VIEW_INTERNAL,
                "keyPressed",
                "(" + ACTION_PACK_DESC + ")V",
                Opcodes.ACC_PUBLIC);
        final StaticSelector mouseActionSelector = StaticSelector.method(
                "cubism.ui-canvas-overlay.action-manager.mouse-action",
                ACTION_MANAGER_INTERNAL,
                "a",
                "(" + ACTION_PACK_DESC + ")V",
                Opcodes.ACC_PUBLIC);

        final CanvasOverlayHookTransformer transformer =
                new CanvasOverlayHookTransformer(loader, updateSceneSelector, keyPressedSelector, mouseActionSelector);

        final byte[] rawModelingView = synthesizeModelingView();
        final byte[] wovenModelingView =
                transformer.transform(null, loader, MODELING_VIEW_INTERNAL, null, null, rawModelingView);
        assertNotNull(wovenModelingView);
        assertNoTurboismReference(wovenModelingView);

        final byte[] rawActionManager = synthesizeActionManager();
        final byte[] wovenActionManager =
                transformer.transform(null, loader, ACTION_MANAGER_INTERNAL, null, null, rawActionManager);
        assertNotNull(wovenActionManager);
        assertNoTurboismReference(wovenActionManager);

        final Class<?> glClass =
                loader.define("com.live2d.graphics3d.gl.a", synthesizeStubClass("com/live2d/graphics3d/gl/a"));
        final Class<?> actionPackClass = loader.define(
                "com.live2d.cubism.view.context.actionManager.N",
                synthesizeStubClass("com/live2d/cubism/view/context/actionManager/N"));
        final Class<?> modelingViewClass =
                loader.define("com.live2d.cubism.view.context.CEViewContext_ModelingView", wovenModelingView);
        final Class<?> actionManagerClass =
                loader.define("com.live2d.cubism.view.context.actionManager.CEActionManager", wovenActionManager);

        final Object modelingView = modelingViewClass.getDeclaredConstructor().newInstance();
        final Object actionManager = actionManagerClass.getDeclaredConstructor().newInstance();
        final Object gl = glClass.getDeclaredConstructor().newInstance();
        final Object actionPack = actionPackClass.getDeclaredConstructor().newInstance();

        final Method updateScene = modelingViewClass.getMethod("updateScene", glClass);
        final Method keyPressed = modelingViewClass.getMethod("keyPressed", actionPackClass);
        final Method onMouse = actionManagerClass.getMethod("a", actionPackClass);
        final Method getCountView = modelingViewClass.getMethod("originalBodyCalls");
        final Method getCountMgr = actionManagerClass.getMethod("originalBodyCalls");

        final AtomicInteger sceneCallbacks = new AtomicInteger();
        final AtomicBoolean consumeNext = new AtomicBoolean(true);

        final BiConsumer<Object, Object> updateSlot = (view, ctx) -> sceneCallbacks.incrementAndGet();
        final BiPredicate<Object, Object> mouseSlot = (mgr, pack) -> consumeNext.get();
        final BiPredicate<Object, Object> keySlot = (view, pack) -> consumeNext.get();

        System.getProperties().put(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY, updateSlot);
        System.getProperties().put(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY, mouseSlot);
        System.getProperties().put(NativeCanvasOverlayBridge.KEY_PRESSED_PROPERTY, keySlot);

        updateScene.invoke(modelingView, gl);
        assertEquals(1, sceneCallbacks.get());
        assertEquals(1, getCountView.invoke(modelingView));

        // Consumed mouse action skips original native body.
        consumeNext.set(true);
        onMouse.invoke(actionManager, actionPack);
        assertEquals(0, getCountMgr.invoke(actionManager));

        // Ignored mouse action falls through to original native body.
        consumeNext.set(false);
        onMouse.invoke(actionManager, actionPack);
        assertEquals(1, getCountMgr.invoke(actionManager));

        // Consumed key event skips original native body.
        consumeNext.set(true);
        keyPressed.invoke(modelingView, actionPack);
        assertEquals(1, getCountView.invoke(modelingView));

        // Ignored key event falls through to original native body.
        consumeNext.set(false);
        keyPressed.invoke(modelingView, actionPack);
        assertEquals(2, getCountView.invoke(modelingView));
    }

    @Test
    @ReviewedCubismArtifactTest
    void transformsAllReviewedCubismArtifactsCleanlyWithZeroTurboismReferences() throws Exception {
        final Path refRoot = ReviewedCubismArtifactRoots.resolveOrDefault(Path.of("/tmp/cubism-host-artifacts"));
        Assumptions.assumeTrue(Files.isDirectory(refRoot), () -> "Cubism reference root not present: " + refRoot);

        final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.load("canvas-overlay");
        int verifiedReleases = 0;

        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final CanvasOverlayVerificationManifest.AdmissionEvidence admission =
                    CanvasOverlayVerificationManifest.admissionForArtifact(artifact);
            final String version = admission.cubismVersion();
            final Path jarPath = resolveJar(refRoot, version);
            Assumptions.assumeTrue(jarPath != null, () -> "Missing jar for " + version + " under " + refRoot);
            assertEquals(artifact, HostArtifactDigest.from(jarPath), "Artifact digest mismatch for " + version);

            final BytecodeContractTable.MethodContract updateScene = contract.method("updateScene", version);
            final BytecodeContractTable.MethodContract keyPressed = contract.method("keyPressed", version);
            final BytecodeContractTable.MethodContract mouseAction = contract.method("mouseAction", version);
            assertEquals(updateScene.owner(), keyPressed.owner(), version);

            final StaticSelector updateSceneSelector = StaticSelector.method(
                    "cubism.ui-canvas-overlay.modeling-view.update-scene",
                    updateScene.owner(),
                    updateScene.method(),
                    updateScene.descriptor(),
                    Opcodes.ACC_PUBLIC);
            final StaticSelector keyPressedSelector = StaticSelector.method(
                    "cubism.ui-canvas-overlay.modeling-view.key-pressed",
                    keyPressed.owner(),
                    keyPressed.method(),
                    keyPressed.descriptor(),
                    Opcodes.ACC_PUBLIC);
            final StaticSelector mouseActionSelector = StaticSelector.method(
                    "cubism.ui-canvas-overlay.action-manager.mouse-action",
                    mouseAction.owner(),
                    mouseAction.method(),
                    mouseAction.descriptor(),
                    Opcodes.ACC_PUBLIC);

            try (URLClassLoader hostLoader = new URLClassLoader(
                            new URL[] {jarPath.toUri().toURL()},
                            CanvasOverlayHookTransformerTest.class.getClassLoader());
                    JarFile jarFile = new JarFile(jarPath.toFile())) {
                final CanvasOverlayHookTransformer transformer = new CanvasOverlayHookTransformer(
                        hostLoader, updateSceneSelector, keyPressedSelector, mouseActionSelector);
                final ClassLoader wrongLoader = new IsolatedLoader();

                final byte[] rawModelingView = readClassEntry(jarFile, updateScene.owner(), version);
                final byte[] rawActionManager = readClassEntry(jarFile, mouseAction.owner(), version);

                // Wrong class loader fails closed and returns null.
                assertNull(
                        transformer.transform(null, wrongLoader, updateScene.owner(), null, null, rawModelingView),
                        "Wrong loader must return null in " + version);
                assertNull(
                        transformer.transform(null, wrongLoader, mouseAction.owner(), null, null, rawActionManager),
                        "Wrong loader must return null in " + version);
                // Unrelated class name fails closed and returns null.
                assertNull(
                        transformer.transform(
                                null, hostLoader, "com/live2d/cubism/Unrelated", null, null, rawModelingView),
                        "Unrelated class must return null in " + version);

                final byte[] wovenModelingView =
                        transformer.transform(null, hostLoader, updateScene.owner(), null, null, rawModelingView);
                assertNotNull(wovenModelingView, "ModelingView must be woven in " + version);
                assertFalse(Arrays.equals(rawModelingView, wovenModelingView), version);
                assertNoTurboismReference(wovenModelingView);
                assertReadableAsmBytecode(wovenModelingView, updateScene.owner(), version);

                // Deterministic repeatability on the original bytes.
                final byte[] wovenModelingViewAgain =
                        transformer.transform(null, hostLoader, updateScene.owner(), null, null, rawModelingView);
                assertArrayEquals(wovenModelingView, wovenModelingViewAgain, "Non-deterministic weave in " + version);

                final byte[] wovenActionManager =
                        transformer.transform(null, hostLoader, mouseAction.owner(), null, null, rawActionManager);
                assertNotNull(wovenActionManager, "ActionManager must be woven in " + version);
                assertFalse(Arrays.equals(rawActionManager, wovenActionManager), version);
                assertNoTurboismReference(wovenActionManager);
                assertReadableAsmBytecode(wovenActionManager, mouseAction.owner(), version);

                final byte[] wovenActionManagerAgain =
                        transformer.transform(null, hostLoader, mouseAction.owner(), null, null, rawActionManager);
                assertArrayEquals(wovenActionManager, wovenActionManagerAgain, "Non-deterministic weave in " + version);
            }
            verifiedReleases++;
        }

        assertEquals(ReviewedHostArtifacts.all().size(), verifiedReleases);
    }

    private static Path resolveJar(final Path refRoot, final String version) {
        final Path versioned = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
        if (Files.isRegularFile(versioned)) {
            return versioned;
        }
        final Path flat = refRoot.resolve("Live2D_Cubism-" + version + ".jar");
        return Files.isRegularFile(flat) ? flat : null;
    }

    private static byte[] readClassEntry(final JarFile jarFile, final String internalName, final String version)
            throws Exception {
        final JarEntry entry = jarFile.getJarEntry(internalName + ".class");
        assertNotNull(entry, "Missing " + internalName + ".class in Cubism " + version);
        try (InputStream in = jarFile.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static void assertReadableAsmBytecode(
            final byte[] bytecode, final String expectedOwner, final String version) {
        final ClassReader reader = new ClassReader(bytecode);
        assertEquals(expectedOwner, reader.getClassName(), "Unexpected class name in " + version);
        reader.accept(new ClassVisitor(Opcodes.ASM9) {}, ClassReader.EXPAND_FRAMES);
    }

    private static void assertNoTurboismReference(final byte[] bytecode) {
        final String raw = new String(bytecode, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertFalse(
                raw.contains("dev/turboism") || raw.contains("dev.turboism"),
                "Woven host bytecode must not reference dev.turboism classes");
    }

    private static byte[] synthesizeStubClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        emitDefaultInit(cw, internalName);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] synthesizeModelingView() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MODELING_VIEW_INTERNAL, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "calls", "I", null, null).visitEnd();

        emitDefaultInit(cw, MODELING_VIEW_INTERNAL);
        emitIncrementMethod(cw, MODELING_VIEW_INTERNAL, "updateScene", "(" + GL_DESC + ")V");
        emitIncrementMethod(cw, MODELING_VIEW_INTERNAL, "keyPressed", "(" + ACTION_PACK_DESC + ")V");
        emitGetCalls(cw, MODELING_VIEW_INTERNAL);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] synthesizeActionManager() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, ACTION_MANAGER_INTERNAL, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "calls", "I", null, null).visitEnd();

        emitDefaultInit(cw, ACTION_MANAGER_INTERNAL);
        emitIncrementMethod(cw, ACTION_MANAGER_INTERNAL, "a", "(" + ACTION_PACK_DESC + ")V");
        emitGetCalls(cw, ACTION_MANAGER_INTERNAL);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitDefaultInit(final ClassWriter cw, final String owner) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitIncrementMethod(
            final ClassWriter cw, final String owner, final String name, final String desc) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.DUP);
        mv.visitFieldInsn(Opcodes.GETFIELD, owner, "calls", "I");
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitFieldInsn(Opcodes.PUTFIELD, owner, "calls", "I");
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitGetCalls(final ClassWriter cw, final String owner) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "originalBodyCalls", "()I", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, owner, "calls", "I");
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static final class IsolatedLoader extends ClassLoader {
        IsolatedLoader() {
            super(null);
        }

        Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
