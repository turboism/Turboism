package dev.turboism.sdk.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class CanvasOverlayContractTest {

    @Test
    void sceneValidatesAndCopiesLayersDefensively() {
        final List<Point2> line = new ArrayList<>(List.of(new Point2(0f, 0f), new Point2(10f, 20f)));
        final List<List<Point2>> polylines = new ArrayList<>();
        polylines.add(line);
        final CanvasOverlayScene.LineLayer lineLayer =
                new CanvasOverlayScene.LineLayer(polylines, new UiColor(1f, 0f, 0f, 1f), 2.0f);
        line.add(new Point2(99f, 99f));
        assertEquals(2, lineLayer.polylines().get(0).size());

        final CanvasOverlayScene.PointLayer pointLayer = new CanvasOverlayScene.PointLayer(
                List.of(new Point2(5f, 6f)), 8, new UiColor(1f, 1f, 1f, 1f), new UiColor(0f, 0f, 0f, 1f));
        final CanvasOverlayScene.CircleLayer circleLayer =
                new CanvasOverlayScene.CircleLayer(new Point2(1f, 2f), 50f, new UiColor(0f, 1f, 0f, 0.5f), 1.5f);

        final List<Point2> closed = circleLayer.toClosedPolyline();
        assertEquals(CanvasOverlayScene.CircleLayer.DEFAULT_SEGMENTS + 1, closed.size());
        assertEquals(closed.get(0), closed.get(closed.size() - 1));

        final CanvasOverlayScene scene =
                new CanvasOverlayScene(List.of(lineLayer), List.of(pointLayer), List.of(circleLayer));
        assertFalse(scene.isEmpty());
        assertTrue(CanvasOverlayScene.EMPTY.isEmpty());
    }

    @Test
    void invalidLayerArgumentsAreRejected() {
        final UiColor color = new UiColor(1f, 1f, 1f, 1f);
        assertThrows(IllegalArgumentException.class, () -> new CanvasOverlayScene.LineLayer(List.of(), color, 0f));
        assertThrows(
                IllegalArgumentException.class, () -> new CanvasOverlayScene.LineLayer(List.of(), color, Float.NaN));
        assertThrows(
                IllegalArgumentException.class, () -> new CanvasOverlayScene.PointLayer(List.of(), 0, color, color));
        assertThrows(
                IllegalArgumentException.class,
                () -> new CanvasOverlayScene.CircleLayer(new Point2(0f, 0f), -1f, color, 1f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new CanvasOverlayScene.CircleLayer(new Point2(0f, 0f), 10f, color, 1f, 4));
    }

    @Test
    void pointerListenerDefaultsIgnoreEventsAndReturnFalseOnCancel() {
        final CanvasOverlayPointerListener listener = new CanvasOverlayPointerListener() {};
        final CanvasPointerEvent event =
                new CanvasPointerEvent(new Point2(12f, 34f), CanvasPointerButton.PRIMARY, false, false, false);
        assertEquals(CanvasPointerDisposition.IGNORED, listener.onPointerPress(event));
        assertEquals(CanvasPointerDisposition.IGNORED, listener.onPointerMove(event));
        assertEquals(CanvasPointerDisposition.IGNORED, listener.onPointerRelease(event));
        assertFalse(listener.onDragCancel());
    }

    @Test
    void unavailableUiHostFailsClosedForCanvasOverlaySurface() {
        final UiHostCapabilityService unavailable = UiHostCapabilityService.unavailable();
        assertEquals(CanvasOverlayCapabilityStatus.UNAVAILABLE, unavailable.canvasOverlayCapabilities());
        assertFalse(unavailable.canvasOverlayCapabilities().isReady());
        assertThrows(
                UnsupportedOperationException.class,
                () -> unavailable.openCanvasOverlay(new OverlayContribution("test.overlay", "canvas", 100)));
    }
}
