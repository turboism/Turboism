package dev.turboism.adapter.cubism.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class BrushHitTestTest {
    @Test
    void circleIncludesItsBoundaryAndReturnsAscendingIndices() {
        List<Point2> points = List.of(new Point2(5, 0), new Point2(0, 0), new Point2(5.01f, 0));
        assertEquals(List.of(0, 1), BrushHitTest.indicesInCircle(points, 0, 0, 5));
        assertTrue(BrushHitTest.contains(3, 4, 0, 0, 5));
        assertFalse(BrushHitTest.contains(3.1f, 4, 0, 0, 5));
    }

    @Test
    void capsuleCoversLongDragWithoutSamplingGapsAndDegeneratesToCircle() {
        List<Point2> points = List.of(new Point2(0, 3), new Point2(50, 3), new Point2(100, 3), new Point2(50, 3.01f));
        assertEquals(List.of(0, 1, 2), BrushHitTest.indicesWithinStroke(points, 0, 0, 100, 0, 3));
        assertTrue(BrushHitTest.withinStroke(3, 4, 0, 0, 0, 0, 5));
    }

    @Test
    void flatCircleAndCapsuleHitTestsMatchPoint2ResultsAcrossAabbAndExactBoundaries() {
        List<Point2> points = List.of(
                new Point2(-100, -100), // outside AABB
                new Point2(4, 4), // inside AABB of (0,0,r=5) but outside circle (32 > 25)
                new Point2(3, 4), // exact circle boundary (25 == 25)
                new Point2(0, 0), // center
                new Point2(50, 5), // exact capsule side boundary
                new Point2(103, 4), // exact end-cap boundary
                new Point2(104, 4), // inside capsule AABB, outside end-cap
                new Point2(200, 200)); // outside AABB
        float[] flat = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            flat[i * 2] = points.get(i).x();
            flat[i * 2 + 1] = points.get(i).y();
        }

        List<Integer> expectedCircle = BrushHitTest.indicesInCircle(points, 0, 0, 5);
        BitSet circleBits = new BitSet();
        BrushHitTest.collectIndicesInCircle(flat, 0, 0, 5, circleBits);
        assertEquals(expectedCircle, toList(circleBits));

        List<Integer> circleConsumed = new ArrayList<>();
        BrushHitTest.collectIndicesInCircle(flat, 0, 0, 5, circleConsumed::add);
        assertEquals(expectedCircle, circleConsumed);

        List<Integer> expectedStroke = BrushHitTest.indicesWithinStroke(points, 0, 0, 100, 0, 5);
        BitSet strokeBits = new BitSet();
        BrushHitTest.collectIndicesWithinStroke(flat, 0, 0, 100, 0, 5, strokeBits);
        assertEquals(expectedStroke, toList(strokeBits));

        List<Integer> strokeConsumed = new ArrayList<>();
        BrushHitTest.collectIndicesWithinStroke(flat, 0, 0, 100, 0, 5, strokeConsumed::add);
        assertEquals(expectedStroke, strokeConsumed);
    }

    @Test
    void flatHitTestsRejectOddLengthAndNonFiniteCoordinates() {
        BitSet bits = new BitSet();
        assertThrows(
                IllegalArgumentException.class,
                () -> BrushHitTest.collectIndicesInCircle(new float[] {1, 2, 3}, 0, 0, 5, bits));
        assertThrows(
                IllegalArgumentException.class,
                () -> BrushHitTest.collectIndicesWithinStroke(new float[] {1, 2, 3}, 0, 0, 10, 0, 5, bits));
        assertThrows(
                IllegalArgumentException.class,
                () -> BrushHitTest.collectIndicesInCircle(new float[] {Float.NaN, 0}, 0, 0, 5, bits));
        assertThrows(
                IllegalArgumentException.class,
                () -> BrushHitTest.collectIndicesWithinStroke(
                        new float[] {1000, Float.POSITIVE_INFINITY}, 0, 0, 10, 0, 5, bits));
    }

    private static List<Integer> toList(final BitSet bits) {
        List<Integer> out = new ArrayList<>(bits.cardinality());
        for (int index = bits.nextSetBit(0); index >= 0; index = bits.nextSetBit(index + 1)) {
            out.add(index);
        }
        return out;
    }
}
