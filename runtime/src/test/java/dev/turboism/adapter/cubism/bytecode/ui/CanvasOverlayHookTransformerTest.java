package dev.turboism.adapter.cubism.bytecode.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.ui.overlay.NativeCanvasOverlayBridge;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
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
