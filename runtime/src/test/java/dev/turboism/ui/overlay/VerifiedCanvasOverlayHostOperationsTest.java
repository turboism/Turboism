package dev.turboism.ui.overlay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasPointerButton;
import dev.turboism.sdk.ui.CanvasPointerDisposition;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.awt.Component;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

public final class VerifiedCanvasOverlayHostOperationsTest {

    private static final UiColor RED = new UiColor(1.0F, 0.0F, 0.0F, 1.0F);
    private static final UiColor GREEN = new UiColor(0.0F, 1.0F, 0.0F, 1.0F);
    private static final UiColor BLUE = new UiColor(0.0F, 0.0F, 1.0F, 1.0F);

    @AfterEach
    void cleanup() {
        System.getProperties().remove(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.KEY_PRESSED_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.FAILURE_PROPERTY);
    }

    @Test
    void renderSceneShortCircuitsUnchangedRevisionWithZeroRepeatUploads() throws Throwable {
        final FakeHost host = new FakeHost();
        final VerifiedCanvasOverlayHostOperations ops =
                new VerifiedCanvasOverlayHostOperations(host.buildBindings(true, true));
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("test", "canvas", 100));
        entry.updateScene(new CanvasOverlayScene(
                List.of(new CanvasOverlayScene.LineLayer(
                        List.of(List.of(new Point2(0, 0), new Point2(10, 20))), RED, 2.0F)),
                List.of(new CanvasOverlayScene.PointLayer(List.of(new Point2(5, 6), new Point2(7, 8)), 6, GREEN, BLUE)),
                List.of()));

        final FakeModelingView view = new FakeModelingView();
        try (Registration ignored = ops.install(List.of(entry))) {
            final NativeCanvasOverlayBridge.Handler handler = ops.newBridgeHandler();
            handler.onUpdateScene(view, null);

            assertEquals(1L, ops.dispatcher().mergeCount());
            assertEquals(1, host.lineSetupCalls.get());
            assertEquals(1, host.pointSetPositionsCalls.get());
            assertEquals(1, host.lineShaderCalls.get());
            assertEquals(1, host.pointShaderCalls.get());
            assertEquals(1, host.vec4CtorCalls.get());
            final int vec2AfterFirst = host.vec2CtorCalls.get();
            final int colorAfterFirst = host.colorCtorCalls.get();
            assertTrue(vec2AfterFirst > 0);
            assertTrue(colorAfterFirst > 0);

            // Capture buffers allocated on frame 1
            assertEquals(1, host.createdPointEntities.size());
            final FakePointRenderer pointRenderer = host.createdPointEntities.get(0).renderer;
            final float[] initialPositions = pointRenderer.lastPositions;
            final int[] initialIndices = pointRenderer.lastIndices;
            assertNotNull(initialPositions);
            assertNotNull(initialIndices);

            // 100 consecutive frames with identical scene revision -> O(1) short-circuit, zero allocations/uploads
            for (int i = 0; i < 100; i++) {
                handler.onUpdateScene(view, null);
            }
            assertEquals(1L, ops.dispatcher().mergeCount());
            assertEquals(1, host.lineSetupCalls.get());
            assertEquals(1, host.pointSetPositionsCalls.get());
            assertEquals(vec2AfterFirst, host.vec2CtorCalls.get());
            assertEquals(colorAfterFirst, host.colorCtorCalls.get());
            assertEquals(1, host.lineShaderCalls.get());
            assertEquals(1, host.pointShaderCalls.get());
            assertEquals(1, host.vec4CtorCalls.get());

            // Update scene with same point count -> re-uploads, reuses float[]/int[] buffers and cached shaders/vec4
            entry.updateScene(new CanvasOverlayScene(
                    List.of(new CanvasOverlayScene.LineLayer(
                            List.of(List.of(new Point2(1, 2), new Point2(3, 4))), BLUE, 3.0F)),
                    List.of(new CanvasOverlayScene.PointLayer(
                            List.of(new Point2(9, 10), new Point2(11, 12)), 8, RED, GREEN)),
                    List.of()));
            handler.onUpdateScene(view, null);

            assertEquals(2L, ops.dispatcher().mergeCount());
            assertEquals(2, host.lineSetupCalls.get());
            assertEquals(2, host.pointSetPositionsCalls.get());
            assertEquals(1, host.lineShaderCalls.get());
            assertEquals(1, host.pointShaderCalls.get());
            assertEquals(1, host.vec4CtorCalls.get());
            assertSame(initialPositions, pointRenderer.lastPositions);
            assertSame(initialIndices, pointRenderer.lastIndices);
        }
    }

    @Test
    void uploadFailureDoesNotAdvanceSceneVersionAndRetriesNextFrame() throws Throwable {
        final FakeHost host = new FakeHost();
        final VerifiedCanvasOverlayHostOperations ops =
                new VerifiedCanvasOverlayHostOperations(host.buildBindings(true, true));
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("retry", "canvas", 100));
        entry.updateScene(new CanvasOverlayScene(
                List.of(new CanvasOverlayScene.LineLayer(
                        List.of(List.of(new Point2(0, 0), new Point2(10, 5))), RED, 2.0F)),
                List.of(new CanvasOverlayScene.PointLayer(List.of(new Point2(1, 2)), 6, GREEN, BLUE)),
                List.of()));

        final FakeModelingView view = new FakeModelingView();
        try (Registration ignored = ops.install(List.of(entry))) {
            final NativeCanvasOverlayBridge.Handler handler = ops.newBridgeHandler();

            host.failNextLineUpload.set(true);
            handler.onUpdateScene(view, null);
            assertEquals(0, host.lineSetupCalls.get());
            assertEquals(0, host.pointSetPositionsCalls.get());

            // Next frame on the same scene retries safely and succeeds without double-attaching entities.
            handler.onUpdateScene(view, null);
            assertEquals(1, host.lineSetupCalls.get());
            assertEquals(1, host.pointSetPositionsCalls.get());
            assertEquals(2, view.model.children.items.size());

            // Subsequent frame is cached (zero uploads).
            handler.onUpdateScene(view, null);
            assertEquals(1, host.lineSetupCalls.get());
            assertEquals(1, host.pointSetPositionsCalls.get());
        }
    }

    @Test
    void mouseActionShortCircuitsWithZeroHostCallsWhenNoPointerListenersRegistered() throws Throwable {
        final FakeHost host = new FakeHost();
        final VerifiedCanvasOverlayHostOperations ops =
                new VerifiedCanvasOverlayHostOperations(host.buildBindings(true, true));
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("passive", "canvas", 100));
        entry.updateScene(new CanvasOverlayScene(
                List.of(new CanvasOverlayScene.LineLayer(
                        List.of(List.of(new Point2(0, 0), new Point2(5, 5))), RED, 1.0F)),
                List.of(),
                List.of()));

        final FakeModelingView view = new FakeModelingView();
        final FakeActionManager actionManager = new FakeActionManager(view);
        final FakeActionPack movePack =
                new FakeActionPack(false, true, false, false, new FakeVec2(12.0F, 34.0F), null, null);

        try (Registration ignored = ops.install(List.of(entry))) {
            final NativeCanvasOverlayBridge.Handler handler = ops.newBridgeHandler();
            for (int i = 0; i < 50; i++) {
                assertFalse(handler.onMouseAction(actionManager, movePack));
            }
            assertEquals(0, host.actionManagerGetViewContextCalls.get());
            assertEquals(0, movePack.handleAccessCalls.get());

            // Attaching then detaching a listener re-enables zero-host-call short-circuit.
            entry.setPointerListener(new CanvasOverlayPointerListener() {});
            assertFalse(handler.onMouseAction(actionManager, movePack));
            assertTrue(host.actionManagerGetViewContextCalls.get() > 0);
            assertTrue(movePack.handleAccessCalls.get() > 0);

            entry.setPointerListener(null);
            host.actionManagerGetViewContextCalls.set(0);
            movePack.handleAccessCalls.set(0);
            assertFalse(handler.onMouseAction(actionManager, movePack));
            assertEquals(0, host.actionManagerGetViewContextCalls.get());
            assertEquals(0, movePack.handleAccessCalls.get());
        }
    }

    @Test
    void renderSceneRebindsAndReuploadsWhenModelingViewSwitches() throws Throwable {
        final FakeHost host = new FakeHost();
        final VerifiedCanvasOverlayHostOperations ops =
                new VerifiedCanvasOverlayHostOperations(host.buildBindings(true, true));
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("test", "canvas", 100));
        entry.updateScene(new CanvasOverlayScene(
                List.of(new CanvasOverlayScene.LineLayer(
                        List.of(List.of(new Point2(0, 0), new Point2(5, 5))), RED, 1.5F)),
                List.of(),
                List.of()));

        final FakeModelingView view1 = new FakeModelingView();
        final FakeModelingView view2 = new FakeModelingView();
        try (Registration ignored = ops.install(List.of(entry))) {
            final NativeCanvasOverlayBridge.Handler handler = ops.newBridgeHandler();
            handler.onUpdateScene(view1, null);
            assertEquals(1, view1.model.children.items.size());
            assertEquals(0, view2.model.children.items.size());
            assertEquals(1, host.lineSetupCalls.get());

            // Switching to view2 with the same scene revision must detach from view1, attach to view2, and re-upload
            handler.onUpdateScene(view2, null);
            assertEquals(0, view1.model.children.items.size());
            assertEquals(1, view2.model.children.items.size());
            assertEquals(2, host.lineSetupCalls.get());

            // Next frame on view2 with unchanged revision short-circuits
            handler.onUpdateScene(view2, null);
            assertEquals(2, host.lineSetupCalls.get());
        }
    }

    @Test
    void renderSceneClearsUnusedLineAndPointEntitiesWhenLayersShrinkOrClear() throws Throwable {
        final FakeHost host = new FakeHost();
        final VerifiedCanvasOverlayHostOperations ops =
                new VerifiedCanvasOverlayHostOperations(host.buildBindings(true, true));
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("test", "canvas", 100));
        entry.updateScene(new CanvasOverlayScene(
                List.of(
                        new CanvasOverlayScene.LineLayer(
                                List.of(List.of(new Point2(0, 0), new Point2(1, 1))), RED, 1.0F),
                        new CanvasOverlayScene.LineLayer(
                                List.of(List.of(new Point2(2, 2), new Point2(3, 3))), GREEN, 1.0F)),
                List.of(
                        new CanvasOverlayScene.PointLayer(List.of(new Point2(1, 1)), 4, RED, BLUE),
                        new CanvasOverlayScene.PointLayer(List.of(new Point2(2, 2)), 4, GREEN, BLUE)),
                List.of()));

        final FakeModelingView view = new FakeModelingView();
        try (Registration ignored = ops.install(List.of(entry))) {
            final NativeCanvasOverlayBridge.Handler handler = ops.newBridgeHandler();
            handler.onUpdateScene(view, null);
            assertEquals(2, host.createdLineEntities.size());
            assertEquals(2, host.createdPointEntities.size());
            assertEquals(1, host.createdPointEntities.get(0).renderer.lastPointCount);
            assertEquals(1, host.createdPointEntities.get(1).renderer.lastPointCount);

            // Shrink to 1 line layer and 0 point layers
            entry.updateScene(new CanvasOverlayScene(
                    List.of(new CanvasOverlayScene.LineLayer(
                            List.of(List.of(new Point2(0, 0), new Point2(1, 1))), RED, 1.0F)),
                    List.of(),
                    List.of()));
            handler.onUpdateScene(view, null);

            assertFalse(host.createdLineEntities.get(0).lastPoints.isEmpty());
            assertTrue(host.createdLineEntities.get(1).lastPoints.isEmpty());
            assertEquals(0, host.createdPointEntities.get(0).renderer.lastPointCount);
            assertEquals(0, host.createdPointEntities.get(1).renderer.lastPointCount);
        }
    }

    @Test
    void renderSceneSupportsTwoArgMaterialOverloadsAndOptionalUpdateMeshDataFallback() throws Throwable {
        final FakeHost host = new FakeHost();
        // Cubism 5.0-5.2 profile: 2-arg setColor/setVector4 and actionInvokeDefault mesh update fallback
        final VerifiedCanvasOverlayHostOperations ops =
                new VerifiedCanvasOverlayHostOperations(host.buildBindings(false, false));
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("test", "canvas", 100));
        entry.updateScene(new CanvasOverlayScene(
                List.of(),
                List.of(new CanvasOverlayScene.PointLayer(List.of(new Point2(3, 4)), 6, RED, BLUE)),
                List.of()));

        final FakeModelingView view = new FakeModelingView();
        try (Registration ignored = ops.install(List.of(entry))) {
            final NativeCanvasOverlayBridge.Handler handler = ops.newBridgeHandler();
            handler.onUpdateScene(view, null);

            assertEquals(2, host.materialSetColor2Calls.get());
            assertEquals(0, host.materialSetColor3Calls.get());
            assertEquals(1, host.materialSetVector42Calls.get());
            assertEquals(0, host.materialSetVector43Calls.get());
            assertEquals(0, host.updateMeshDataCalls.get());
            assertEquals(1, host.actionInvokeDefaultCalls.get());
        }
    }

    @Test
    void mouseAndKeyEventsDispatchThroughPreboundHandles() throws Throwable {
        final FakeHost host = new FakeHost();
        final VerifiedCanvasOverlayHostOperations ops =
                new VerifiedCanvasOverlayHostOperations(host.buildBindings(true, true));
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("drag", "canvas", 100));
        final AtomicReference<CanvasPointerEvent> pressedEvent = new AtomicReference<>();
        final AtomicBoolean cancelled = new AtomicBoolean();
        entry.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                pressedEvent.set(event);
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public boolean onDragCancel() {
                cancelled.set(true);
                return true;
            }
        });

        final FakeModelingView view = new FakeModelingView();
        final FakeActionManager actionManager = new FakeActionManager(view);
        final Component source = new JPanel();
        final MouseEvent awtPress =
                new MouseEvent(source, MouseEvent.MOUSE_PRESSED, 0L, 0, 0, 0, 1, false, MouseEvent.BUTTON1);
        final FakeActionPack pressPack =
                new FakeActionPack(true, false, false, false, new FakeVec2(12.5F, 34.5F), awtPress, null);

        final KeyEvent awtEscape = new KeyEvent(source, KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_ESCAPE, (char) 27);
        final FakeActionPack escapePack = new FakeActionPack(false, false, false, false, null, null, awtEscape);

        try (Registration ignored = ops.install(List.of(entry))) {
            final NativeCanvasOverlayBridge.Handler handler = ops.newBridgeHandler();
            assertTrue(handler.onMouseAction(actionManager, pressPack));
            assertNotNull(pressedEvent.get());
            assertEquals(12.5, pressedEvent.get().canvasPosition().x(), 1e-4);
            assertEquals(34.5, pressedEvent.get().canvasPosition().y(), 1e-4);

            assertTrue(handler.onKeyPressed(actionManager, escapePack));
            assertTrue(cancelled.get());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void switchingModelingViewInOnUpdateSceneCancelsActiveDrag() throws Throwable {
        final FakeHost host = new FakeHost();
        final VerifiedCanvasOverlayHostOperations ops =
                new VerifiedCanvasOverlayHostOperations(host.buildBindings(true, true));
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
                Registration reg = ops.install(List.of(entry))) {
            final BiConsumer<Object, Object> updateScene = (BiConsumer<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
            final BiPredicate<Object, Object> mouseAction = (BiPredicate<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
            assertNotNull(updateScene);
            assertNotNull(mouseAction);

            final FakeModelingView view1 = new FakeModelingView();
            final FakeModelingView view2 = new FakeModelingView();
            final FakeActionManager actionManager = new FakeActionManager(view1);
            final FakeActionPack pressPack =
                    new FakeActionPack(true, false, false, false, new FakeVec2(12.0F, 34.0F), null, null);

            // First bind on view1 with no active drag has no cancel side effects.
            updateScene.accept(view1, "gl");
            assertEquals(0, cancels.get());

            // Start drag on view1.
            assertTrue(mouseAction.test(actionManager, pressPack));
            assertTrue(ops.dispatcher().hasActiveDragCapture());

            // Updating the same view keeps active drag intact.
            updateScene.accept(view1, "gl");
            assertTrue(ops.dispatcher().hasActiveDragCapture());
            assertEquals(0, cancels.get());

            // Switching to view2 cancels active drag once and clears capture.
            updateScene.accept(view2, "gl");
            assertFalse(ops.dispatcher().hasActiveDragCapture());
            assertEquals(1, cancels.get());

            // Subsequent updates on view2 do not emit duplicate cancels.
            updateScene.accept(view2, "gl");
            assertEquals(1, cancels.get());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void mouseActionOnDifferentModelingViewCancelsStaleDragBeforeDispatching() throws Throwable {
        final FakeHost host = new FakeHost();
        final VerifiedCanvasOverlayHostOperations ops =
                new VerifiedCanvasOverlayHostOperations(host.buildBindings(true, true));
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
                Registration reg = ops.install(List.of(entry))) {
            final BiConsumer<Object, Object> updateScene = (BiConsumer<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
            final BiPredicate<Object, Object> mouseAction = (BiPredicate<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
            assertNotNull(updateScene);
            assertNotNull(mouseAction);

            final FakeModelingView view1 = new FakeModelingView();
            final FakeModelingView view2 = new FakeModelingView();
            final FakeActionPack pressPack =
                    new FakeActionPack(true, false, false, false, new FakeVec2(12.0F, 34.0F), null, null);
            final FakeActionPack movePack =
                    new FakeActionPack(false, true, false, false, new FakeVec2(12.0F, 34.0F), null, null);

            updateScene.accept(view1, "gl");
            assertTrue(mouseAction.test(new FakeActionManager(view1), pressPack));
            assertTrue(ops.dispatcher().hasActiveDragCapture());

            // Pointer move arrives on view2 before onUpdateScene(view2) fires.
            final boolean consumed = mouseAction.test(new FakeActionManager(view2), movePack);
            SwingUtilities.invokeAndWait(() -> {});
            assertFalse(consumed, "new view pointer move must not be swallowed by stale drag capture");
            assertFalse(ops.dispatcher().hasActiveDragCapture());
            assertEquals(1, cancels.get());
            assertEquals(1, moves.get());
            assertTrue(view1.repaints.get() > 0);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void setPointerListenerReplaceAndDetachThroughHostCancelPreviousListenerOnly() throws Throwable {
        final FakeHost host = new FakeHost();
        final VerifiedCanvasOverlayHostOperations ops =
                new VerifiedCanvasOverlayHostOperations(host.buildBindings(true, true));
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
                Registration reg = ops.install(List.of(entry))) {
            final BiPredicate<Object, Object> mouseAction = (BiPredicate<Object, Object>)
                    System.getProperties().get(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
            assertNotNull(mouseAction);

            final FakeActionManager manager = new FakeActionManager(new FakeModelingView());
            final FakeActionPack pressPack =
                    new FakeActionPack(true, false, false, false, new FakeVec2(12.0F, 34.0F), null, null);
            assertTrue(mouseAction.test(manager, pressPack));
            assertTrue(ops.dispatcher().hasActiveDragCapture());

            // Replace A -> B cancels A once and does not notify B.
            entry.setPointerListener(listenerB);
            assertFalse(ops.dispatcher().hasActiveDragCapture());
            assertEquals(1, cancelsA.get());
            assertEquals(0, cancelsB.get());

            // Start drag on B, then detach to null cancels B once.
            assertTrue(mouseAction.test(manager, pressPack));
            assertTrue(ops.dispatcher().hasActiveDragCapture());
            entry.setPointerListener(null);
            assertFalse(ops.dispatcher().hasActiveDragCapture());
            assertEquals(1, cancelsB.get());
        }
    }

    @Test
    void onMouseActionShortCircuitsWithZeroHostHandleCallsWhenNoPointerListenersAndNoDragCapture() throws Throwable {
        final FakeHost host = new FakeHost();
        final VerifiedCanvasOverlayHostOperations ops =
                new VerifiedCanvasOverlayHostOperations(host.buildBindings(true, true));
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("static", "canvas", 100));
        entry.updateScene(new CanvasOverlayScene(
                List.of(new CanvasOverlayScene.LineLayer(
                        List.of(List.of(new Point2(0, 0), new Point2(10, 10))), RED, 2.0F)),
                List.of(),
                List.of()));

        final FakeModelingView view = new FakeModelingView();
        final FakeActionManager actionManager = new FakeActionManager(view);
        final FakeVec2 pos = new FakeVec2(12.5F, 34.5F);
        final FakeActionPack movePack = new FakeActionPack(false, true, false, false, pos, null, null);
        final FakeActionPack pressPack = new FakeActionPack(true, false, false, false, pos, null, null);
        final FakeActionPack dragPack = new FakeActionPack(false, false, true, false, pos, null, null);
        final FakeActionPack releasePack = new FakeActionPack(false, false, false, true, pos, null, null);

        try (Registration ignored = ops.install(List.of(entry))) {
            assertFalse(ops.dispatcher().hasPointerListeners());
            assertFalse(ops.dispatcher().hasActiveDragCapture());
            final NativeCanvasOverlayBridge.Handler handler = ops.newBridgeHandler();

            for (int i = 0; i < 20; i++) {
                assertFalse(handler.onMouseAction(actionManager, movePack));
            }
            assertFalse(handler.onMouseAction(actionManager, pressPack));
            assertFalse(handler.onMouseAction(actionManager, dragPack));
            assertFalse(handler.onMouseAction(actionManager, releasePack));

            assertEquals(0, host.actionManagerGetViewContextCalls.get());
            assertEquals(0, movePack.handleAccessCalls.get());
            assertEquals(0, pressPack.handleAccessCalls.get());
            assertEquals(0, dragPack.handleAccessCalls.get());
            assertEquals(0, releasePack.handleAccessCalls.get());
            assertEquals(0, pos.readCalls.get());
            assertEquals(0, view.repaints.get());
        }
    }

    @Test
    void onMouseActionActivatesOnListenerAttachDispatchesLifecycleAndReturnsToShortCircuitOnDetach() throws Throwable {
        final FakeHost host = new FakeHost();
        final VerifiedCanvasOverlayHostOperations ops =
                new VerifiedCanvasOverlayHostOperations(host.buildBindings(true, true));
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("interactive", "canvas", 100));

        final List<String> events = new ArrayList<>();
        final AtomicReference<CanvasPointerEvent> capturedPress = new AtomicReference<>();
        final AtomicInteger cancels = new AtomicInteger();
        final CanvasOverlayPointerListener listener = new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                capturedPress.set(event);
                events.add("press:" + event.button());
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public CanvasPointerDisposition onPointerMove(final CanvasPointerEvent event) {
                events.add("move:" + event.canvasPosition().x() + ","
                        + event.canvasPosition().y());
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public CanvasPointerDisposition onPointerRelease(final CanvasPointerEvent event) {
                events.add("release:" + event.canvasPosition().x() + ","
                        + event.canvasPosition().y());
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public boolean onDragCancel() {
                cancels.incrementAndGet();
                events.add("cancel");
                return true;
            }
        };

        final FakeModelingView view = new FakeModelingView();
        final FakeActionManager actionManager = new FakeActionManager(view);
        final Component source = new JPanel();
        final MouseEvent primaryMouse =
                new MouseEvent(source, MouseEvent.MOUSE_PRESSED, 0L, 0, 0, 0, 1, false, MouseEvent.BUTTON1);
        final MouseEvent secondaryMouse =
                new MouseEvent(source, MouseEvent.MOUSE_PRESSED, 0L, 0, 0, 0, 1, false, MouseEvent.BUTTON3);

        final FakeVec2 idlePos = new FakeVec2(1.0F, 2.0F);
        final FakeActionPack idleMovePack = new FakeActionPack(false, true, false, false, idlePos, null, null);
        final FakeActionPack pressPack = new FakeActionPack(
                true, false, false, false, true, false, true, new FakeVec2(15.5F, 25.5F), primaryMouse, null);
        final FakeActionPack dragPack =
                new FakeActionPack(false, false, true, false, new FakeVec2(20.0F, 30.0F), primaryMouse, null);
        final FakeActionPack releasePack =
                new FakeActionPack(false, false, false, true, new FakeVec2(22.0F, 32.0F), primaryMouse, null);
        final FakeActionPack secondaryPressPack =
                new FakeActionPack(true, false, false, false, new FakeVec2(22.0F, 32.0F), secondaryMouse, null);

        try (Registration ignored = ops.install(List.of(entry))) {
            final NativeCanvasOverlayBridge.Handler handler = ops.newBridgeHandler();

            // Initially no listener -> short-circuit with zero host handle calls.
            assertFalse(handler.onMouseAction(actionManager, idleMovePack));
            assertEquals(0, host.actionManagerGetViewContextCalls.get());
            assertEquals(0, idleMovePack.handleAccessCalls.get());
            assertEquals(0, idlePos.readCalls.get());

            // Attach listener -> press / drag / release / secondary-cancel dispatch with full context.
            entry.setPointerListener(listener);
            assertTrue(ops.dispatcher().hasPointerListeners());

            assertTrue(handler.onMouseAction(actionManager, idleMovePack));
            assertTrue(handler.onMouseAction(actionManager, pressPack));
            assertTrue(ops.dispatcher().hasActiveDragCapture());
            assertNotNull(capturedPress.get());
            assertEquals(15.5, capturedPress.get().canvasPosition().x(), 1e-4);
            assertEquals(25.5, capturedPress.get().canvasPosition().y(), 1e-4);
            assertEquals(CanvasPointerButton.PRIMARY, capturedPress.get().button());
            assertTrue(capturedPress.get().shiftDown());
            assertFalse(capturedPress.get().controlDown());
            assertTrue(capturedPress.get().altDown());

            assertTrue(handler.onMouseAction(actionManager, dragPack));
            assertTrue(handler.onMouseAction(actionManager, releasePack));
            assertFalse(ops.dispatcher().hasActiveDragCapture());

            // Start drag again and cancel via secondary click.
            assertTrue(handler.onMouseAction(actionManager, pressPack));
            assertTrue(ops.dispatcher().hasActiveDragCapture());
            assertTrue(handler.onMouseAction(actionManager, secondaryPressPack));
            assertFalse(ops.dispatcher().hasActiveDragCapture());
            assertEquals(1, cancels.get());
            assertEquals(
                    List.of(
                            "move:1.0,2.0",
                            "press:PRIMARY",
                            "move:20.0,30.0",
                            "release:22.0,32.0",
                            "press:PRIMARY",
                            "cancel"),
                    events);

            // Detach listener -> returns to zero-handle-call short-circuit immediately.
            entry.setPointerListener(null);
            assertFalse(ops.dispatcher().hasPointerListeners());
            assertFalse(ops.dispatcher().hasActiveDragCapture());

            final int viewContextCallsBeforeDetach = host.actionManagerGetViewContextCalls.get();
            final int packCallsBeforeDetach = idleMovePack.handleAccessCalls.get();
            final int posReadsBeforeDetach = idlePos.readCalls.get();

            for (int i = 0; i < 10; i++) {
                assertFalse(handler.onMouseAction(actionManager, idleMovePack));
            }
            assertEquals(viewContextCallsBeforeDetach, host.actionManagerGetViewContextCalls.get());
            assertEquals(packCallsBeforeDetach, idleMovePack.handleAccessCalls.get());
            assertEquals(posReadsBeforeDetach, idlePos.readCalls.get());

            // Re-attach then clear() -> also returns to short-circuit.
            entry.setPointerListener(listener);
            assertTrue(ops.dispatcher().hasPointerListeners());
            entry.clear();
            assertFalse(ops.dispatcher().hasPointerListeners());
            assertFalse(handler.onMouseAction(actionManager, idleMovePack));
            assertEquals(viewContextCallsBeforeDetach, host.actionManagerGetViewContextCalls.get());
            assertEquals(packCallsBeforeDetach, idleMovePack.handleAccessCalls.get());
            assertEquals(posReadsBeforeDetach, idlePos.readCalls.get());
        }
    }

    // -------------------------------------------------------------------------
    // Fake host model & MethodHandle binder for deterministic unit tests
    // -------------------------------------------------------------------------

    static final class FakeHost {
        final AtomicInteger vec2CtorCalls = new AtomicInteger();
        final AtomicInteger vec4CtorCalls = new AtomicInteger();
        final AtomicInteger colorCtorCalls = new AtomicInteger();
        final AtomicInteger lineSetupCalls = new AtomicInteger();
        final AtomicInteger pointSetPositionsCalls = new AtomicInteger();
        final AtomicInteger lineShaderCalls = new AtomicInteger();
        final AtomicInteger pointShaderCalls = new AtomicInteger();
        final AtomicInteger materialSetColor3Calls = new AtomicInteger();
        final AtomicInteger materialSetColor2Calls = new AtomicInteger();
        final AtomicInteger materialSetVector43Calls = new AtomicInteger();
        final AtomicInteger materialSetVector42Calls = new AtomicInteger();
        final AtomicInteger updateMeshDataCalls = new AtomicInteger();
        final AtomicInteger actionInvokeDefaultCalls = new AtomicInteger();
        final AtomicInteger actionManagerGetViewContextCalls = new AtomicInteger();
        final AtomicBoolean failNextLineUpload = new AtomicBoolean();

        final List<FakeSimpleLinesEntity> createdLineEntities = new ArrayList<>();
        final List<FakeSimplePointsEntity> createdPointEntities = new ArrayList<>();

        private final FakeShader lineShader = new FakeShader("line");
        private final FakeShader pointShader = new FakeShader("point");
        private final Object uiSortingLayer = new Object();

        CanvasOverlayHostBindings buildBindings(final boolean useThreeArgMaterial, final boolean useUpdateMeshData)
                throws Throwable {
            return buildBindings(
                    useThreeArgMaterial,
                    useUpdateMeshData,
                    FakeModelingView.class,
                    view -> ((FakeModelingView) view).repaints.incrementAndGet());
        }

        CanvasOverlayHostBindings buildBindings(
                final boolean useThreeArgMaterial,
                final boolean useUpdateMeshData,
                final Class<?> modelingViewClass,
                final Consumer<Object> repaintAction)
                throws Throwable {
            final MethodHandles.Lookup lookup = MethodHandles.lookup();
            final MethodType objToObj = MethodType.methodType(Object.class, Object.class);
            final MethodType objToBool = MethodType.methodType(boolean.class, Object.class);
            final MethodType objToFloat = MethodType.methodType(float.class, Object.class);

            final MethodHandle vec2Ctor = lookup.findVirtual(
                            FakeHost.class, "newVec2", MethodType.methodType(Object.class, float.class, float.class))
                    .bindTo(this);
            final MethodHandle vec4Ctor = lookup.findVirtual(
                            FakeHost.class, "newVec4", MethodType.methodType(Object.class))
                    .bindTo(this);
            final MethodHandle colorCtor = lookup.findVirtual(
                            FakeHost.class,
                            "newColor",
                            MethodType.methodType(Object.class, float.class, float.class, float.class, float.class))
                    .bindTo(this);
            final MethodHandle simpleLinesCtor = lookup.findVirtual(
                            FakeHost.class,
                            "newSimpleLines",
                            MethodType.methodType(Object.class, String.class, Object.class))
                    .bindTo(this);
            final MethodHandle simplePointsCtor = lookup.findVirtual(
                            FakeHost.class,
                            "newSimplePoints",
                            MethodType.methodType(Object.class, String.class, Object.class))
                    .bindTo(this);
            final MethodHandle lineShaderGetter = lookup.findVirtual(
                            FakeHost.class, "getShaderHolder", MethodType.methodType(Object.class))
                    .bindTo(this);
            final MethodHandle lineShaderMethod = lookup.findVirtual(
                            FakeHost.class, "getLineShader", MethodType.methodType(Object.class, Object.class))
                    .bindTo(this);
            final MethodHandle pointShaderMethod = lookup.findVirtual(
                            FakeHost.class, "getPointShader", MethodType.methodType(Object.class, Object.class))
                    .bindTo(this);
            final MethodHandle sortingLayerUiGetter = lookup.findVirtual(
                            FakeHost.class, "getUiSortingLayer", MethodType.methodType(Object.class))
                    .bindTo(this);
            final MethodHandle actionInvokeDefault = lookup.findVirtual(
                            FakeHost.class,
                            "invokeActionDefault",
                            MethodType.methodType(void.class, Object.class, Object.class, int.class, Object.class))
                    .bindTo(this);

            return new CanvasOverlayHostBindings(
                    modelingViewClass,
                    view -> view instanceof FakeModelingView fmv ? fmv.model : null,
                    repaintAction,
                    view -> view instanceof FakeModelingView fmv ? fmv.sceneGraph : null,
                    am -> {
                        actionManagerGetViewContextCalls.incrementAndGet();
                        return am instanceof FakeActionManager fam ? fam.view : null;
                    },
                    lookup.findVirtual(FakeActionPack.class, "mouse", MethodType.methodType(Object.class))
                            .asType(objToObj),
                    lookup.findVirtual(FakeActionPack.class, "key", MethodType.methodType(Object.class))
                            .asType(objToObj),
                    lookup.findVirtual(FakeActionPack.class, "isMouseMoved", MethodType.methodType(boolean.class))
                            .asType(objToBool),
                    lookup.findVirtual(FakeActionPack.class, "isMousePressed", MethodType.methodType(boolean.class))
                            .asType(objToBool),
                    lookup.findVirtual(FakeActionPack.class, "isMouseDragged", MethodType.methodType(boolean.class))
                            .asType(objToBool),
                    lookup.findVirtual(FakeActionPack.class, "isMouseReleased", MethodType.methodType(boolean.class))
                            .asType(objToBool),
                    lookup.findVirtual(FakeActionPack.class, "ctrl", MethodType.methodType(boolean.class))
                            .asType(objToBool),
                    lookup.findVirtual(FakeActionPack.class, "alt", MethodType.methodType(boolean.class))
                            .asType(objToBool),
                    lookup.findVirtual(FakeActionPack.class, "shift", MethodType.methodType(boolean.class))
                            .asType(objToBool),
                    lookup.findVirtual(FakeActionPack.class, "posOnCanvas", MethodType.methodType(Object.class))
                            .asType(objToObj),
                    lookup.findVirtual(FakeKeyEvent.class, "awt", MethodType.methodType(Object.class))
                            .asType(objToObj),
                    lookup.findVirtual(FakeMouseEvent.class, "awt", MethodType.methodType(Object.class))
                            .asType(objToObj),
                    vec2Ctor,
                    lookup.findVirtual(FakeVec2.class, "getX", MethodType.methodType(float.class))
                            .asType(objToFloat),
                    lookup.findVirtual(FakeVec2.class, "getY", MethodType.methodType(float.class))
                            .asType(objToFloat),
                    vec4Ctor,
                    lookup.findVirtual(FakeVec4.class, "set", MethodType.methodType(void.class, int.class, float.class))
                            .asType(MethodType.methodType(void.class, Object.class, int.class, float.class)),
                    colorCtor,
                    lookup.findStatic(
                            FakeColor.class,
                            "toPremultipliedDefault",
                            MethodType.methodType(
                                    Object.class,
                                    Object.class,
                                    float.class,
                                    float.class,
                                    float.class,
                                    float.class,
                                    int.class,
                                    Object.class)),
                    lookup.findVirtual(FakeModel.class, "getChildren", MethodType.methodType(Object.class))
                            .asType(objToObj),
                    lookup.findVirtual(FakeEntity.class, "getRenderer", MethodType.methodType(Object.class))
                            .asType(objToObj),
                    lookup.findStatic(
                            FakeChildren.class,
                            "addDefault",
                            MethodType.methodType(
                                    void.class, Object.class, Object.class, int.class, int.class, Object.class)),
                    lookup.findVirtual(FakeChildren.class, "remove", MethodType.methodType(void.class, Object.class))
                            .asType(MethodType.methodType(void.class, Object.class, Object.class)),
                    lookup.findVirtual(
                                    FakeSceneGraph.class,
                                    "setVolatile",
                                    MethodType.methodType(void.class, Object.class))
                            .asType(MethodType.methodType(void.class, Object.class, Object.class)),
                    simpleLinesCtor,
                    lookup.findVirtual(
                                    FakeSimpleLinesEntity.class,
                                    "setup",
                                    MethodType.methodType(
                                            void.class,
                                            ArrayList.class,
                                            Object.class,
                                            float.class,
                                            Object.class,
                                            int.class))
                            .asType(MethodType.methodType(
                                    void.class,
                                    Object.class,
                                    ArrayList.class,
                                    Object.class,
                                    float.class,
                                    Object.class,
                                    int.class)),
                    simplePointsCtor,
                    lookup.findVirtual(
                                    FakeSimplePointsEntity.class,
                                    "getPointRenderer",
                                    MethodType.methodType(Object.class))
                            .asType(objToObj),
                    lookup.findVirtual(
                                    FakeRenderer.class, "setOrderInLayer", MethodType.methodType(void.class, int.class))
                            .asType(MethodType.methodType(void.class, Object.class, int.class)),
                    lookup.findVirtual(
                                    FakeRenderer.class,
                                    "setSortingLayer",
                                    MethodType.methodType(void.class, Object.class))
                            .asType(MethodType.methodType(void.class, Object.class, Object.class)),
                    lookup.findVirtual(FakeRenderer.class, "getMaterial", MethodType.methodType(Object.class))
                            .asType(objToObj),
                    lookup.findVirtual(FakePointRenderer.class, "setStep", MethodType.methodType(void.class, int.class))
                            .asType(MethodType.methodType(void.class, Object.class, int.class)),
                    lookup.findVirtual(
                                    FakePointRenderer.class,
                                    "setPointCount",
                                    MethodType.methodType(void.class, int.class))
                            .asType(MethodType.methodType(void.class, Object.class, int.class)),
                    lookup.findVirtual(
                                    FakePointRenderer.class,
                                    "setPointSize",
                                    MethodType.methodType(void.class, float.class))
                            .asType(MethodType.methodType(void.class, Object.class, float.class)),
                    lookup.findVirtual(
                                    FakePointRenderer.class,
                                    "setPositions",
                                    MethodType.methodType(void.class, float[].class))
                            .asType(MethodType.methodType(void.class, Object.class, float[].class)),
                    lookup.findVirtual(
                                    FakePointRenderer.class,
                                    "setIndices",
                                    MethodType.methodType(void.class, int[].class))
                            .asType(MethodType.methodType(void.class, Object.class, int[].class)),
                    useUpdateMeshData
                            ? lookup.findVirtual(
                                            FakePointRenderer.class,
                                            "updateMeshData",
                                            MethodType.methodType(void.class))
                                    .asType(MethodType.methodType(void.class, Object.class))
                            : null,
                    lookup.findVirtual(FakePointRenderer.class, "getMeshUpdated", MethodType.methodType(Object.class))
                            .asType(objToObj),
                    actionInvokeDefault,
                    null,
                    null,
                    useThreeArgMaterial
                            ? lookup.findVirtual(
                                            FakeMaterial.class,
                                            "setColor3",
                                            MethodType.methodType(
                                                    void.class, String.class, Object.class, Integer.class))
                                    .asType(MethodType.methodType(
                                            void.class, Object.class, String.class, Object.class, Integer.class))
                            : null,
                    lookup.findVirtual(
                                    FakeMaterial.class,
                                    "setColor2",
                                    MethodType.methodType(void.class, String.class, Object.class))
                            .asType(MethodType.methodType(void.class, Object.class, String.class, Object.class)),
                    useThreeArgMaterial
                            ? lookup.findVirtual(
                                            FakeMaterial.class,
                                            "setVector43",
                                            MethodType.methodType(
                                                    void.class, String.class, Object.class, Integer.class))
                                    .asType(MethodType.methodType(
                                            void.class, Object.class, String.class, Object.class, Integer.class))
                            : null,
                    lookup.findVirtual(
                                    FakeMaterial.class,
                                    "setVector42",
                                    MethodType.methodType(void.class, String.class, Object.class))
                            .asType(MethodType.methodType(void.class, Object.class, String.class, Object.class)),
                    lineShaderGetter,
                    lineShaderMethod,
                    lineShaderGetter,
                    pointShaderMethod,
                    sortingLayerUiGetter);
        }

        public Object newVec2(final float x, final float y) {
            vec2CtorCalls.incrementAndGet();
            return new FakeVec2(x, y);
        }

        public Object newVec4() {
            vec4CtorCalls.incrementAndGet();
            return new FakeVec4();
        }

        public Object newColor(final float r, final float g, final float b, final float a) {
            colorCtorCalls.incrementAndGet();
            return new FakeColor(r, g, b, a);
        }

        public Object newSimpleLines(final String name, final Object shader) {
            final FakeSimpleLinesEntity entity = new FakeSimpleLinesEntity(name, shader, this);
            createdLineEntities.add(entity);
            return entity;
        }

        public Object newSimplePoints(final String name, final Object shader) {
            final FakeSimplePointsEntity entity = new FakeSimplePointsEntity(name, shader, this);
            createdPointEntities.add(entity);
            return entity;
        }

        public Object getShaderHolder() {
            return this;
        }

        public Object getLineShader(final Object holder) {
            lineShaderCalls.incrementAndGet();
            return lineShader;
        }

        public Object getPointShader(final Object holder) {
            pointShaderCalls.incrementAndGet();
            return pointShader;
        }

        public Object getUiSortingLayer() {
            return uiSortingLayer;
        }

        public void invokeActionDefault(final Object action, final Object arg, final int mask, final Object marker) {
            actionInvokeDefaultCalls.incrementAndGet();
        }
    }

    public static final class FakeModelingView {
        final FakeModel model = new FakeModel();
        final FakeSceneGraph sceneGraph = new FakeSceneGraph();
        final AtomicInteger repaints = new AtomicInteger();
    }

    public static final class FakeActionManager {
        final FakeModelingView view;

        FakeActionManager(final FakeModelingView view) {
            this.view = view;
        }
    }

    public static final class FakeModel {
        final FakeChildren children = new FakeChildren();

        public Object getChildren() {
            return children;
        }
    }

    public static final class FakeChildren {
        final List<Object> items = new ArrayList<>();

        public static void addDefault(
                final Object self, final Object entity, final int index, final int mask, final Object marker) {
            ((FakeChildren) self).items.add(entity);
        }

        public void remove(final Object entity) {
            items.remove(entity);
        }
    }

    public static final class FakeSceneGraph {
        final List<Object> volatiles = new ArrayList<>();

        public void setVolatile(final Object entity) {
            volatiles.add(entity);
        }
    }

    public static final class FakeShader {
        final String name;

        FakeShader(final String name) {
            this.name = name;
        }
    }

    public static final class FakeVec2 {
        final float x;
        final float y;
        final AtomicInteger readCalls = new AtomicInteger();

        FakeVec2(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            readCalls.incrementAndGet();
            return x;
        }

        public float getY() {
            readCalls.incrementAndGet();
            return y;
        }
    }

    public static final class FakeVec4 {
        final float[] values = new float[4];

        public void set(final int index, final float value) {
            values[index] = value;
        }
    }

    public static final class FakeColor {
        final float r;
        final float g;
        final float b;
        final float a;

        FakeColor(final float r, final float g, final float b, final float a) {
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        public static Object toPremultipliedDefault(
                final Object self,
                final float r,
                final float g,
                final float b,
                final float a,
                final int mask,
                final Object marker) {
            return self;
        }
    }

    public abstract static class FakeEntity {
        public abstract Object getRenderer();
    }

    public static final class FakeSimpleLinesEntity extends FakeEntity {
        final String name;
        final Object shader;
        final FakeHost host;
        final FakeRenderer renderer;
        List<?> lastPoints = List.of();

        FakeSimpleLinesEntity(final String name, final Object shader, final FakeHost host) {
            this.name = name;
            this.shader = shader;
            this.host = host;
            this.renderer = new FakeRenderer(host);
        }

        @Override
        public Object getRenderer() {
            return renderer;
        }

        public void setup(
                final ArrayList<?> points,
                final Object color,
                final float width,
                final Object shader,
                final int drawMode) {
            if (host.failNextLineUpload.compareAndSet(true, false)) {
                throw new IllegalStateException("line upload fail");
            }
            host.lineSetupCalls.incrementAndGet();
            this.lastPoints = List.copyOf(points);
        }
    }

    public static final class FakeSimplePointsEntity extends FakeEntity {
        final String name;
        final Object shader;
        final FakePointRenderer renderer;

        FakeSimplePointsEntity(final String name, final Object shader, final FakeHost host) {
            this.name = name;
            this.shader = shader;
            this.renderer = new FakePointRenderer(host);
        }

        @Override
        public Object getRenderer() {
            return renderer;
        }

        public Object getPointRenderer() {
            return renderer;
        }
    }

    public static class FakeRenderer {
        final FakeMaterial material;
        int orderInLayer;
        Object sortingLayer;

        FakeRenderer(final FakeHost host) {
            this.material = new FakeMaterial(host);
        }

        public void setOrderInLayer(final int order) {
            this.orderInLayer = order;
        }

        public void setSortingLayer(final Object layer) {
            this.sortingLayer = layer;
        }

        public Object getMaterial() {
            return material;
        }
    }

    public static final class FakePointRenderer extends FakeRenderer {
        final FakeHost host;
        final Object meshUpdatedAction = new Object();
        int lastStep;
        int lastPointCount;
        float lastPointSize;
        float[] lastPositions;
        int[] lastIndices;

        FakePointRenderer(final FakeHost host) {
            super(host);
            this.host = host;
        }

        public void setStep(final int step) {
            this.lastStep = step;
        }

        public void setPointCount(final int count) {
            this.lastPointCount = count;
        }

        public void setPointSize(final float size) {
            this.lastPointSize = size;
        }

        public void setPositions(final float[] positions) {
            host.pointSetPositionsCalls.incrementAndGet();
            this.lastPositions = positions;
        }

        public void setIndices(final int[] indices) {
            this.lastIndices = indices;
        }

        public void updateMeshData() {
            host.updateMeshDataCalls.incrementAndGet();
        }

        public Object getMeshUpdated() {
            return meshUpdatedAction;
        }
    }

    public static final class FakeMaterial {
        final FakeHost host;

        FakeMaterial(final FakeHost host) {
            this.host = host;
        }

        public void setColor3(final String key, final Object color, final Integer index) {
            host.materialSetColor3Calls.incrementAndGet();
        }

        public void setColor2(final String key, final Object color) {
            host.materialSetColor2Calls.incrementAndGet();
        }

        public void setVector43(final String key, final Object vec4, final Integer index) {
            host.materialSetVector43Calls.incrementAndGet();
        }

        public void setVector42(final String key, final Object vec4) {
            host.materialSetVector42Calls.incrementAndGet();
        }
    }

    public static final class FakeKeyEvent {
        final KeyEvent awt;

        FakeKeyEvent(final KeyEvent awt) {
            this.awt = awt;
        }

        public Object awt() {
            return awt;
        }
    }

    public static final class FakeMouseEvent {
        final MouseEvent awt;

        FakeMouseEvent(final MouseEvent awt) {
            this.awt = awt;
        }

        public Object awt() {
            return awt;
        }
    }

    public static final class FakeActionPack {
        final boolean pressed;
        final boolean moved;
        final boolean dragged;
        final boolean released;
        final boolean shift;
        final boolean ctrl;
        final boolean alt;
        final FakeVec2 posOnCanvas;
        final FakeMouseEvent mouse;
        final FakeKeyEvent key;
        final AtomicInteger handleAccessCalls = new AtomicInteger();

        FakeActionPack(
                final boolean pressed,
                final boolean moved,
                final boolean dragged,
                final boolean released,
                final FakeVec2 posOnCanvas,
                final MouseEvent mouse,
                final KeyEvent key) {
            this(pressed, moved, dragged, released, false, false, false, posOnCanvas, mouse, key);
        }

        FakeActionPack(
                final boolean pressed,
                final boolean moved,
                final boolean dragged,
                final boolean released,
                final boolean shift,
                final boolean ctrl,
                final boolean alt,
                final FakeVec2 posOnCanvas,
                final MouseEvent mouse,
                final KeyEvent key) {
            this.pressed = pressed;
            this.moved = moved;
            this.dragged = dragged;
            this.released = released;
            this.shift = shift;
            this.ctrl = ctrl;
            this.alt = alt;
            this.posOnCanvas = posOnCanvas;
            this.mouse = mouse == null ? null : new FakeMouseEvent(mouse);
            this.key = key == null ? null : new FakeKeyEvent(key);
        }

        public Object mouse() {
            handleAccessCalls.incrementAndGet();
            return mouse;
        }

        public Object key() {
            handleAccessCalls.incrementAndGet();
            return key;
        }

        public boolean isMouseMoved() {
            handleAccessCalls.incrementAndGet();
            return moved;
        }

        public boolean isMousePressed() {
            handleAccessCalls.incrementAndGet();
            return pressed;
        }

        public boolean isMouseDragged() {
            handleAccessCalls.incrementAndGet();
            return dragged;
        }

        public boolean isMouseReleased() {
            handleAccessCalls.incrementAndGet();
            return released;
        }

        public boolean ctrl() {
            handleAccessCalls.incrementAndGet();
            return ctrl;
        }

        public boolean alt() {
            handleAccessCalls.incrementAndGet();
            return alt;
        }

        public boolean shift() {
            handleAccessCalls.incrementAndGet();
            return shift;
        }

        public Object posOnCanvas() {
            handleAccessCalls.incrementAndGet();
            return posOnCanvas;
        }
    }
}
