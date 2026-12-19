package dev.turboism.adapter.cubism.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.guide.ModelingGuideGeometry.Line;
import dev.turboism.adapter.cubism.guide.ModelingGuideGeometry.Point;
import dev.turboism.sdk.cubism.guide.GuideOrientation;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ModelingGuideGeometryTest {

    @Test
    void nativeOrientationsKeepHorizontalAndVerticalDirections() {
        final Line horizontal = ModelingGuideGeometry.line(GuideOrientation.HORIZONTAL, 40f, 0f, 200f, 100f);
        assertEquals(100f, horizontal.anchor().x(), 0.0001f);
        assertEquals(40f, horizontal.anchor().y(), 0.0001f);
        assertEquals(1f, horizontal.direction().x(), 0.0001f);
        assertEquals(0f, horizontal.direction().y(), 0.0001f);

        final Line vertical = ModelingGuideGeometry.line(GuideOrientation.VERTICAL, 30f, 90f, 200f, 100f);
        assertEquals(30f, vertical.anchor().x(), 0.0001f);
        assertEquals(50f, vertical.anchor().y(), 0.0001f);
        assertEquals(0f, vertical.direction().x(), 0.0001f);
        assertEquals(1f, vertical.direction().y(), 0.0001f);
    }

    @Test
    void rotatedGuideProjectsSnapsAndCoversTheViewport() {
        final Line line = ModelingGuideGeometry.line(GuideOrientation.HORIZONTAL, 0f, 45f, 100f, 100f);
        assertEquals(
                0f,
                ModelingGuideGeometry.distance(
                        line, line.anchor().x() + 10f, line.anchor().y() + 10f),
                0.0001f);
        final Point projected = ModelingGuideGeometry.project(line, 60f, 50f);
        assertEquals(
                line.anchor().y(), projected.y() - projected.x() + line.anchor().x(), 0.0001f);

        final ModelingGuideGeometry.Segment segment =
                ModelingGuideGeometry.covering(line, new Point(-500f, -500f), new Point(500f, 500f));
        final float halfLength = (float) Math.hypot(
                segment.end().x() - line.anchor().x(),
                segment.end().y() - line.anchor().y());
        assertTrue(halfLength >= (float) Math.hypot(500f, 500f));
    }

    @Test
    void constraintProjectsDeltaOntoNearestGuideDirection() {
        final List<Point> directions =
                List.of(ModelingGuideGeometry.direction(0f), ModelingGuideGeometry.direction(45f));
        final Point horizontal = ModelingGuideGeometry.constrainDelta(10f, 1f, directions);
        assertEquals(10f, horizontal.x(), 0.0001f);
        assertEquals(0f, horizontal.y(), 0.0001f);

        final Point diagonal = ModelingGuideGeometry.constrainDelta(8f, 8f, directions);
        assertEquals(8f, diagonal.x(), 0.001f);
        assertEquals(8f, diagonal.y(), 0.001f);

        final Point unconstrained = ModelingGuideGeometry.constrainDelta(3f, 4f, List.of());
        assertEquals(3f, unconstrained.x(), 0.0001f);
        assertEquals(4f, unconstrained.y(), 0.0001f);
    }
}
