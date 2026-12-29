package dev.turboism.ui.overlay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ReviewedResourceTable;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.UiCanvasOverlayAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasPointerDisposition;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import dev.turboism.sdk.ui.OverlayContribution;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class VerifiedCanvasOverlayHostOperationsTest {

    private static final String CUBISM_VERSION = "5.3.05";

    @AfterEach
    void cleanBridgeProperties() {
        System.getProperties().remove(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.KEY_PRESSED_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.FAILURE_PROPERTY);
    }

    @Test
    @SuppressWarnings("unchecked")
    void switchingModelingViewInOnUpdateSceneCancelsActiveDrag() throws Exception {
        final SyntheticHostFixture fixture = SyntheticHostFixture.create();
        final VerifiedCanvasOverlayHostOperations host = new VerifiedCanvasOverlayHostOperations(fixture.resolver);
        final AtomicInteger cancels = new AtomicInteger();

        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("overlay", "canvas", 100));
        entry.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public boolean onDragCancel() {
                cancels.incrementAndGet();
                entry.requestRepaint();
                return true;
            }
        });

        try (Registration slots = NativeCanvasOverlayBridge.installStableSlots();
                Registration reg = host.install(List.of(entry))) {
            final BiConsumer<Object, Object> updateScene = (BiConsumer<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
            final BiPredicate<Object, Object> mouseAction = (BiPredicate<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
            assertNotNull(updateScene);
            assertNotNull(mouseAction);

            final FakeModelingViewBase view1 = fixture.newModelingView();
            final FakeModelingViewBase view2 = fixture.newModelingView();
            final FakeActionManagerBase actionManager = fixture.newActionManager(view1);

            // First bind on view1 with no active drag has no cancel side effects.
            updateScene.accept(view1, "gl");
            assertEquals(0, cancels.get());

            // Start drag on view1.
            assertTrue(mouseAction.test(actionManager, fixture.newActionPack(true, false, false, false)));
            assertTrue(host.dispatcher().hasActiveDragCapture());

            // Updating the same view keeps active drag intact.
            updateScene.accept(view1, "gl");
            assertTrue(host.dispatcher().hasActiveDragCapture());
            assertEquals(0, cancels.get());

            // Switching to view2 cancels active drag once and clears capture.
            updateScene.accept(view2, "gl");
            assertFalse(host.dispatcher().hasActiveDragCapture());
            assertEquals(1, cancels.get());

            // Subsequent updates on view2 do not emit duplicate cancels.
            updateScene.accept(view2, "gl");
            assertEquals(1, cancels.get());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void mouseActionOnDifferentModelingViewCancelsStaleDragBeforeDispatching() throws Exception {
        final SyntheticHostFixture fixture = SyntheticHostFixture.create();
        final VerifiedCanvasOverlayHostOperations host = new VerifiedCanvasOverlayHostOperations(fixture.resolver);
        final AtomicInteger cancels = new AtomicInteger();
        final AtomicInteger moves = new AtomicInteger();

        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("overlay", "canvas", 100));
        entry.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public CanvasPointerDisposition onPointerMove(final CanvasPointerEvent event) {
                moves.incrementAndGet();
                return CanvasPointerDisposition.IGNORED;
            }

            @Override
            public boolean onDragCancel() {
                cancels.incrementAndGet();
                return true;
            }
        });

        try (Registration slots = NativeCanvasOverlayBridge.installStableSlots();
                Registration reg = host.install(List.of(entry))) {
            final BiConsumer<Object, Object> updateScene = (BiConsumer<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
            final BiPredicate<Object, Object> mouseAction = (BiPredicate<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
            assertNotNull(updateScene);
            assertNotNull(mouseAction);

            final FakeModelingViewBase view1 = fixture.newModelingView();
            final FakeModelingViewBase view2 = fixture.newModelingView();

            updateScene.accept(view1, "gl");
            assertTrue(mouseAction.test(
                    fixture.newActionManager(view1), fixture.newActionPack(true, false, false, false)));
            assertTrue(host.dispatcher().hasActiveDragCapture());

            // Pointer move arrives on view2 before onUpdateScene(view2) fires.
            final boolean consumed =
                    mouseAction.test(fixture.newActionManager(view2), fixture.newActionPack(false, false, true, false));
            assertFalse(consumed, "new view pointer move must not be swallowed by stale drag capture");
            assertFalse(host.dispatcher().hasActiveDragCapture());
            assertEquals(1, cancels.get());
            assertEquals(1, moves.get());
            SwingUtilities.invokeAndWait(() -> {});
            assertTrue(view1.repaintCount.get() > 0);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void setPointerListenerReplaceAndDetachThroughHostCancelPreviousListenerOnly() throws Exception {
        final SyntheticHostFixture fixture = SyntheticHostFixture.create();
        final VerifiedCanvasOverlayHostOperations host = new VerifiedCanvasOverlayHostOperations(fixture.resolver);
        final AtomicInteger cancelsA = new AtomicInteger();
        final AtomicInteger cancelsB = new AtomicInteger();

        final CanvasOverlayPointerListener listenerA = new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public boolean onDragCancel() {
                cancelsA.incrementAndGet();
                return true;
            }
        };
        final CanvasOverlayPointerListener listenerB = new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public boolean onDragCancel() {
                cancelsB.incrementAndGet();
                return true;
            }
        };

        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("overlay", "canvas", 100));
        entry.setPointerListener(listenerA);

        try (Registration slots = NativeCanvasOverlayBridge.installStableSlots();
                Registration reg = host.install(List.of(entry))) {
            final BiPredicate<Object, Object> mouseAction = (BiPredicate<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
            assertNotNull(mouseAction);

            final FakeActionManagerBase manager = fixture.newActionManager(fixture.newModelingView());
            assertTrue(mouseAction.test(manager, fixture.newActionPack(true, false, false, false)));
            assertTrue(host.dispatcher().hasActiveDragCapture());

            // Replace A -> B cancels A once and does not notify B.
            entry.setPointerListener(listenerB);
            assertFalse(host.dispatcher().hasActiveDragCapture());
            assertEquals(1, cancelsA.get());
            assertEquals(0, cancelsB.get());

            // Start drag on B, then detach to null cancels B once.
            assertTrue(mouseAction.test(manager, fixture.newActionPack(true, false, false, false)));
            assertTrue(host.dispatcher().hasActiveDragCapture());
            entry.setPointerListener(null);
            assertFalse(host.dispatcher().hasActiveDragCapture());
            assertEquals(1, cancelsB.get());
        }
    }

    public static class FakeModelingViewBase {
        final AtomicInteger repaintCount = new AtomicInteger();

        public Object getModel() {
            return null;
        }

        public void repaintCanvas() {
            repaintCount.incrementAndGet();
        }

        public Object getSceneGraph() {
            return null;
        }
    }

    public static class FakeActionManagerBase {
        public Object viewContext;

        public Object getViewContext() {
            return viewContext;
        }
    }

    public static final class FakePos {
        private final float x;
        private final float y;

        FakePos(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    public static class FakeActionPackBase {
        public final FakePos pos = new FakePos(12.0F, 34.0F);
        public boolean pressed;
        public boolean dragged;
        public boolean moved;
        public boolean released;
        public boolean shift;
        public boolean ctrl;
        public boolean alt;
    }

    private static final class SyntheticHostFixture {
        private final Class<?> modelingViewClass;
        private final Class<?> actionManagerClass;
        private final Class<?> actionPackClass;
        private final VerifiedMemberResolver resolver;

        private SyntheticHostFixture(
                final Class<?> modelingViewClass,
                final Class<?> actionManagerClass,
                final Class<?> actionPackClass,
                final VerifiedMemberResolver resolver) {
            this.modelingViewClass = modelingViewClass;
            this.actionManagerClass = actionManagerClass;
            this.actionPackClass = actionPackClass;
            this.resolver = resolver;
        }

        static SyntheticHostFixture create() throws Exception {
            final Map<String, String> table = ReviewedResourceTable.values("canvas-overlay", CUBISM_VERSION);
            final String modelingViewInternal = table.get("modelingViewInternalName");
            final String actionManagerInternal = table.get("actionManagerInternalName");
            final String actionPackInternal = "dev/turboism/ui/overlay/SyntheticActionPack";

            final byte[] modelingViewBytes = generateModelingViewSubclass(modelingViewInternal);
            final byte[] actionManagerBytes = generateActionManagerSubclass(actionManagerInternal);
            final byte[] actionPackBytes = generateActionPackSubclass(actionPackInternal, table);

            final SyntheticClassLoader loader = new SyntheticClassLoader(
                    VerifiedCanvasOverlayHostOperationsTest.class.getClassLoader(),
                    Map.of(
                            modelingViewInternal.replace('/', '.'), modelingViewBytes,
                            actionManagerInternal.replace('/', '.'), actionManagerBytes,
                            actionPackInternal.replace('/', '.'), actionPackBytes));

            final Class<?> modelingViewClass = loader.loadClass(modelingViewInternal.replace('/', '.'));
            final Class<?> actionManagerClass = loader.loadClass(actionManagerInternal.replace('/', '.'));
            final Class<?> actionPackClass = loader.loadClass(actionPackInternal.replace('/', '.'));

            final List<StaticSelector> selectors = List.of(
                    StaticSelector.method(
                            UiCanvasOverlayAliases.MODELING_VIEW_GET_MODEL,
                            modelingViewInternal,
                            "getModel",
                            "()Ljava/lang/Object;",
                            Opcodes.ACC_PUBLIC),
                    StaticSelector.method(
                            UiCanvasOverlayAliases.VIEW_CONTEXT_REPAINT_CANVAS,
                            modelingViewInternal,
                            "repaintCanvas",
                            "()V",
                            Opcodes.ACC_PUBLIC),
                    StaticSelector.method(
                            UiCanvasOverlayAliases.VIEW_CONTEXT_GET_SCENE_GRAPH,
                            modelingViewInternal,
                            "getSceneGraph",
                            "()Ljava/lang/Object;",
                            Opcodes.ACC_PUBLIC),
                    StaticSelector.method(
                            UiCanvasOverlayAliases.ACTION_MANAGER_GET_VIEW_CONTEXT,
                            actionManagerInternal,
                            "getViewContext",
                            "()Ljava/lang/Object;",
                            Opcodes.ACC_PUBLIC));

            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    CUBISM_VERSION, "ui-canvas-overlay", Set.of("ui-canvas-overlay"), selectors, loader);
            return new SyntheticHostFixture(modelingViewClass, actionManagerClass, actionPackClass, resolver);
        }

        FakeModelingViewBase newModelingView() throws Exception {
            return (FakeModelingViewBase)
                    modelingViewClass.getDeclaredConstructor().newInstance();
        }

        FakeActionManagerBase newActionManager(final Object viewContext) throws Exception {
            final FakeActionManagerBase manager = (FakeActionManagerBase)
                    actionManagerClass.getDeclaredConstructor().newInstance();
            manager.viewContext = viewContext;
            return manager;
        }

        FakeActionPackBase newActionPack(
                final boolean pressed, final boolean dragged, final boolean moved, final boolean released)
                throws Exception {
            final FakeActionPackBase pack = (FakeActionPackBase)
                    actionPackClass.getDeclaredConstructor().newInstance();
            pack.pressed = pressed;
            pack.dragged = dragged;
            pack.moved = moved;
            pack.released = released;
            return pack;
        }

        private static String internalName(final Class<?> type) {
            return type.getName().replace('.', '/');
        }

        private static byte[] generateModelingViewSubclass(final String internalName) {
            final String superInternal = internalName(FakeModelingViewBase.class);
            final ClassWriter cw = new ClassWriter(0);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superInternal, null);
            addDefaultConstructor(cw, superInternal);
            addSuperForwarder(cw, superInternal, "getModel", "()Ljava/lang/Object;", Opcodes.ARETURN);
            addSuperForwarder(cw, superInternal, "repaintCanvas", "()V", Opcodes.RETURN);
            addSuperForwarder(cw, superInternal, "getSceneGraph", "()Ljava/lang/Object;", Opcodes.ARETURN);
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateActionManagerSubclass(final String internalName) {
            final String superInternal = internalName(FakeActionManagerBase.class);
            final ClassWriter cw = new ClassWriter(0);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superInternal, null);
            addDefaultConstructor(cw, superInternal);
            addSuperForwarder(cw, superInternal, "getViewContext", "()Ljava/lang/Object;", Opcodes.ARETURN);
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static void addDefaultConstructor(final ClassWriter cw, final String superInternal) {
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, superInternal, "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(1, 1);
            init.visitEnd();
        }

        private static void addSuperForwarder(
                final ClassWriter cw,
                final String superInternal,
                final String methodName,
                final String descriptor,
                final int returnOpcode) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, descriptor, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, superInternal, methodName, descriptor, false);
            mv.visitInsn(returnOpcode);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }

        private static byte[] generateActionPackSubclass(final String internalName, final Map<String, String> table) {
            final String superInternal = internalName(FakeActionPackBase.class);
            final ClassWriter cw = new ClassWriter(0);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superInternal, null);

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, superInternal, "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(1, 1);
            init.visitEnd();

            addObjectFieldGetter(
                    cw,
                    superInternal,
                    table.get("actionPackPosOnCanvasMethod"),
                    "pos",
                    "L" + internalName(FakePos.class) + ";");
            addNullGetter(cw, table.get("actionPackMouseMethod"));
            addBooleanFieldGetter(cw, superInternal, table.get("actionPackIsMousePressedMethod"), "pressed");
            addBooleanFieldGetter(cw, superInternal, table.get("actionPackIsMouseDraggedMethod"), "dragged");
            addBooleanFieldGetter(cw, superInternal, table.get("actionPackIsMouseMovedMethod"), "moved");
            addBooleanFieldGetter(cw, superInternal, table.get("actionPackIsMouseReleasedMethod"), "released");
            addBooleanFieldGetter(cw, superInternal, table.get("actionPackShiftMethod"), "shift");
            addBooleanFieldGetter(cw, superInternal, table.get("actionPackCtrlMethod"), "ctrl");
            addBooleanFieldGetter(cw, superInternal, table.get("actionPackAltMethod"), "alt");

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static void addObjectFieldGetter(
                final ClassWriter cw,
                final String owner,
                final String methodName,
                final String fieldName,
                final String fieldDescriptor) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()Ljava/lang/Object;", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, owner, fieldName, fieldDescriptor);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }

        private static void addNullGetter(final ClassWriter cw, final String methodName) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()Ljava/lang/Object;", null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }

        private static void addBooleanFieldGetter(
                final ClassWriter cw, final String owner, final String methodName, final String fieldName) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()Z", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, owner, fieldName, "Z");
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }
    }

    private static final class SyntheticClassLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        SyntheticClassLoader(final ClassLoader parent, final Map<String, byte[]> classes) {
            super(parent);
            this.classes = classes;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] bytes = classes.get(name);
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
