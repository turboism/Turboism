package dev.turboism.ui.overlay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasPointerButton;
import dev.turboism.sdk.ui.CanvasPointerDisposition;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class CanvasOverlayDispatcherTest {

    private static final UiColor COLOR_A = new UiColor(1.0F, 0.0F, 0.0F, 1.0F);
    private static final UiColor COLOR_B = new UiColor(0.0F, 1.0F, 0.0F, 1.0F);

    @Test
    void dispatchesPointerPressInDescendingPriorityAndFallsThroughOnYielded() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        final List<String> order = new ArrayList<>();

        final CanvasOverlayEntry lower = new CanvasOverlayEntry(new OverlayContribution("vbd", "canvas", 100));
        lower.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                order.add("vbd:press");
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public CanvasPointerDisposition onPointerMove(final CanvasPointerEvent event) {
                order.add("vbd:move");
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public CanvasPointerDisposition onPointerRelease(final CanvasPointerEvent event) {
                order.add("vbd:release");
                return CanvasPointerDisposition.CONSUMED;
            }
        });

        final CanvasOverlayEntry higher = new CanvasOverlayEntry(new OverlayContribution("ik", "canvas", 140));
        higher.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                order.add("ik:yield");
                return CanvasPointerDisposition.YIELDED;
            }
        });

        dispatcher.updateEntries(List.of(lower, higher));

        final CanvasPointerEvent press =
                new CanvasPointerEvent(new Point2(10, 20), CanvasPointerButton.PRIMARY, false, false, false);
        assertTrue(dispatcher.dispatchPointerPress(press));
        assertTrue(dispatcher.hasActiveDragCapture());
        assertTrue(dispatcher.dispatchPointerMove(press));
        assertTrue(dispatcher.dispatchPointerRelease(press));
        assertFalse(dispatcher.hasActiveDragCapture());

        assertEquals(List.of("ik:yield", "vbd:press", "vbd:move", "vbd:release"), order);
    }

    @Test
    void returnsFalseWhenAllOverlaysIgnoreSoNativeToolsReceiveEvent() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("a", "canvas", 100));
        entry.setPointerListener(new CanvasOverlayPointerListener() {});
        dispatcher.updateEntries(List.of(entry));

        final CanvasPointerEvent event =
                new CanvasPointerEvent(new Point2(0, 0), CanvasPointerButton.PRIMARY, false, false, false);
        assertFalse(dispatcher.dispatchPointerPress(event));
        assertFalse(dispatcher.hasActiveDragCapture());
        assertFalse(dispatcher.dispatchPointerMove(event));
        assertFalse(dispatcher.dispatchPointerRelease(event));
    }

    @Test
    void escapeAndSecondaryClickCancelActiveDragCapture() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        final AtomicInteger cancels = new AtomicInteger();

        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("drag", "canvas", 100));
        entry.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                return CanvasPointerDisposition.CONSUMED;
            }

            @Override
            public boolean onDragCancel() {
                cancels.incrementAndGet();
                return true;
            }
        });
        dispatcher.updateEntries(List.of(entry));

        final CanvasPointerEvent primary =
                new CanvasPointerEvent(new Point2(5, 5), CanvasPointerButton.PRIMARY, false, false, false);
        final CanvasPointerEvent secondary =
                new CanvasPointerEvent(new Point2(5, 5), CanvasPointerButton.SECONDARY, false, false, false);

        assertTrue(dispatcher.dispatchPointerPress(primary));
        assertTrue(dispatcher.dispatchCancel());
        assertFalse(dispatcher.hasActiveDragCapture());
        assertEquals(1, cancels.get());

        // Cancel with no active drag returns false so native Escape works normally.
        assertFalse(dispatcher.dispatchCancel());

        // Secondary click during active drag cancels and consumes.
        assertTrue(dispatcher.dispatchPointerPress(primary));
        assertTrue(dispatcher.dispatchPointerPress(secondary));
        assertFalse(dispatcher.hasActiveDragCapture());
        assertEquals(2, cancels.get());
    }

    @Test
    void containsExceptionsFromMisbehavingPluginListenersFailOpen() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();

        final CanvasOverlayEntry broken = new CanvasOverlayEntry(new OverlayContribution("broken", "canvas", 200));
        broken.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                throw new IllegalStateException("boom");
            }
        });

        final CanvasOverlayEntry healthy = new CanvasOverlayEntry(new OverlayContribution("healthy", "canvas", 100));
        healthy.setPointerListener(new CanvasOverlayPointerListener() {
            @Override
            public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
                return CanvasPointerDisposition.CONSUMED;
            }
        });

        dispatcher.updateEntries(List.of(broken, healthy));
        final CanvasPointerEvent event =
                new CanvasPointerEvent(new Point2(1, 2), CanvasPointerButton.PRIMARY, false, false, false);
        assertTrue(dispatcher.dispatchPointerPress(event));
    }

    @Test
    void mergedSceneOrdersAscendingByPriorityAndTessellatesCircles() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();

        final CanvasOverlayEntry low = new CanvasOverlayEntry(new OverlayContribution("low", "canvas", 100));
        low.updateScene(new CanvasOverlayScene(
                List.of(new CanvasOverlayScene.LineLayer(
                        List.of(List.of(new Point2(0, 0), new Point2(10, 0))), COLOR_A, 2.0F)),
                List.of(),
                List.of()));

        final CanvasOverlayEntry high = new CanvasOverlayEntry(new OverlayContribution("high", "canvas", 140));
        high.updateScene(new CanvasOverlayScene(
                List.of(),
                List.of(new CanvasOverlayScene.PointLayer(List.of(new Point2(5, 5)), 8, COLOR_B, COLOR_A)),
                List.of(new CanvasOverlayScene.CircleLayer(new Point2(0, 0), 25.0F, COLOR_B, 1.5F, 16))));

        dispatcher.updateEntries(List.of(high, low));
        final CanvasOverlayScene merged = dispatcher.mergedScene();
        assertEquals(2, merged.lineLayers().size());
        assertEquals(COLOR_A, merged.lineLayers().get(0).color());
        assertEquals(COLOR_B, merged.lineLayers().get(1).color());
        assertEquals(17, merged.lineLayers().get(1).polylines().get(0).size());
        assertEquals(1, merged.pointLayers().size());
        assertTrue(merged.circleLayers().isEmpty());
    }

    @Test
    void sceneRevisionIncrementsMonotonicallyAndMergedSceneCachesUntilChanged() {
        final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
        final CanvasOverlayEntry entry = new CanvasOverlayEntry(new OverlayContribution("rev", "canvas", 100));
        assertEquals(0L, entry.sceneRevision());

        final long initialRev = dispatcher.sceneRevision();
        final CanvasOverlayScene empty1 = dispatcher.mergedScene();
        final CanvasOverlayScene empty2 = dispatcher.mergedScene();
        assertSame(empty1, empty2);
        assertEquals(initialRev, dispatcher.sceneRevision());

        dispatcher.updateEntries(List.of(entry));
        final long afterBindRev = dispatcher.sceneRevision();
        assertTrue(afterBindRev > initialRev);

        entry.updateScene(new CanvasOverlayScene(
                List.of(new CanvasOverlayScene.LineLayer(
                        List.of(List.of(new Point2(0, 0), new Point2(10, 0))), COLOR_A, 2.0F)),
                List.of(),
                List.of()));
        assertEquals(1L, entry.sceneRevision());

        final CanvasOverlayScene firstMerged = dispatcher.mergedScene();
        final long afterFirstUpdateRev = dispatcher.sceneRevision();
        assertTrue(afterFirstUpdateRev > afterBindRev);
        assertEquals(1, firstMerged.lineLayers().size());

        // Repeated calls with no mutation return the exact cached instance
        assertSame(firstMerged, dispatcher.mergedScene());
        assertEquals(afterFirstUpdateRev, dispatcher.sceneRevision());

        // Explicit dirty mark advances revision and invalidates cache
        dispatcher.markSceneDirty();
        final long afterDirtyRev = dispatcher.sceneRevision();
        assertTrue(afterDirtyRev > afterFirstUpdateRev);
        final CanvasOverlayScene rebuilt = dispatcher.mergedScene();
        assertNotSame(firstMerged, rebuilt);
        assertSame(rebuilt, dispatcher.mergedScene());

        // Clearing entry advances revision and returns empty scene
        entry.clear();
        assertEquals(2L, entry.sceneRevision());
        final CanvasOverlayScene cleared = dispatcher.mergedScene();
        assertTrue(dispatcher.sceneRevision() > afterDirtyRev);
        assertTrue(cleared.isEmpty());
    }
}
