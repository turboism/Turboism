package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TextureAtlasOutlineExtractorTest {

    @Test
    void nullAndEmptyInputYieldNull() {
        assertNull(TextureAtlasOutlineExtractor.extract(null));
        assertNull(TextureAtlasOutlineExtractor.extract(List.of()));
    }

    @Test
    void concaveContourIsPreserved() {
        final Path2D.Double l = new Path2D.Double();
        l.moveTo(0, 0);
        l.lineTo(40, 0);
        l.lineTo(40, 20);
        l.lineTo(20, 20);
        l.lineTo(20, 40);
        l.lineTo(0, 40);
        l.closePath();
        final TextureAtlasOutlineExtractor.Extraction e = TextureAtlasOutlineExtractor.extract(List.of(l));
        assertNotNull(e);
        assertFalse(e.holesFilled());
        assertEquals(1, e.outline().rings().size());
        // convex hull would have 4 vertices; the notch must survive
        assertEquals(6, e.outline().rings().get(0).length);
    }

    @Test
    void multipleShapesStaySeparateRings() {
        final Path2D.Double a = rect(0, 0, 10, 10);
        final Path2D.Double b = rect(50, 50, 10, 10);
        final TextureAtlasOutlineExtractor.Extraction e = TextureAtlasOutlineExtractor.extract(List.of(a, b));
        assertNotNull(e);
        assertEquals(2, e.outline().rings().size());
        assertFalse(e.holesFilled());
    }

    @Test
    void holeRingIsDroppedAndFlagged() {
        final Path2D.Double donut = new Path2D.Double(Path2D.WIND_EVEN_ODD);
        append(donut, new double[][] {{0, 0}, {40, 0}, {40, 40}, {0, 40}});
        append(donut, new double[][] {{10, 10}, {30, 10}, {30, 30}, {10, 30}});
        final TextureAtlasOutlineExtractor.Extraction e = TextureAtlasOutlineExtractor.extract(List.of(donut));
        assertNotNull(e);
        assertTrue(e.holesFilled(), "hole must be flagged as conservatively filled");
        assertEquals(1, e.outline().rings().size());
        // only the outer ring survives; no silent extra rings
        assertEquals(4, e.outline().rings().get(0).length);
    }

    @Test
    void ringInsideConcaveNotchAabbIsKeptWhileTrueHoleIsDropped() {
        final Path2D.Double combined = new Path2D.Double(Path2D.WIND_EVEN_ODD);
        // Large C-shaped concave outer ring spanning [0..100, 0..100] with a notch at [30..100, 30..70]
        append(
                combined,
                new double[][] {{0, 0}, {100, 0}, {100, 30}, {30, 30}, {30, 70}, {100, 70}, {100, 100}, {0, 100}});
        // Small disjoint island sitting inside the notch (its AABB is strictly inside the C-shape AABB)
        append(combined, new double[][] {{50, 40}, {70, 40}, {70, 60}, {50, 60}});
        // True hole inside the left vertical bar of the C-shape
        append(combined, new double[][] {{5, 40}, {20, 40}, {20, 60}, {5, 60}});

        final TextureAtlasOutlineExtractor.Extraction e = TextureAtlasOutlineExtractor.extract(List.of(combined));
        assertNotNull(e);
        assertTrue(e.holesFilled(), "true hole inside concave ring must be flagged");
        assertEquals(2, e.ringCount(), "both the C-shape and the disjoint island in its notch must survive");
        assertEquals(2, e.outline().rings().size());
    }

    @Test
    void manyDisjointRingsAndDonutsExtractedCorrectly() {
        final Path2D.Double combined = new Path2D.Double(Path2D.WIND_EVEN_ODD);
        int idx = 0;
        for (int i = 0; i < 100; i++, idx++) {
            final double x = (idx % 20) * 60.0;
            final double y = (idx / 20) * 60.0;
            append(combined, new double[][] {{x, y}, {x + 30, y}, {x + 30, y + 30}, {x, y + 30}});
        }
        for (int i = 0; i < 50; i++, idx++) {
            final double x = (idx % 20) * 60.0;
            final double y = (idx / 20) * 60.0;
            append(combined, new double[][] {{x, y}, {x + 40, y}, {x + 40, y + 40}, {x, y + 40}});
            append(combined, new double[][] {{x + 10, y + 10}, {x + 30, y + 10}, {x + 30, y + 30}, {x + 10, y + 30}});
        }

        final TextureAtlasOutlineExtractor.Extraction e = TextureAtlasOutlineExtractor.extract(List.of(combined));
        assertNotNull(e);
        assertTrue(e.holesFilled());
        assertEquals(150, e.ringCount());
        assertEquals(150, e.outline().rings().size());
    }

    @Test
    void largeDeformedTriangleMeshMatchesSequentialUnionAndMeetsPerformanceTarget() {
        final List<Shape> triangles = buildDeformedMesh(32, 32, true);
        assertEquals(2048, triangles.size());

        // Reference sequential union
        Area sequentialUnion = null;
        for (final Shape s : triangles) {
            final Area part = new Area(s);
            if (sequentialUnion == null) {
                sequentialUnion = part;
            } else {
                sequentialUnion.add(part);
            }
        }
        final TextureAtlasOutlineExtractor.Extraction reference =
                TextureAtlasOutlineExtractor.extractFromArea(sequentialUnion);
        assertNotNull(reference);

        // Warm up JIT on smaller mesh before timing
        TextureAtlasOutlineExtractor.extract(buildDeformedMesh(16, 16, false));

        final long startNanos = System.nanoTime();
        final TextureAtlasOutlineExtractor.Extraction actual = TextureAtlasOutlineExtractor.extract(triangles);
        final long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;

        assertNotNull(actual);
        assertEquals(reference.holesFilled(), actual.holesFilled(), "holesFilled parity");
        assertEquals(reference.ringCount(), actual.ringCount(), "ringCount parity");
        assertEquals(
                reference.outline().rings().size(), actual.outline().rings().size());

        final Rectangle2D refBounds = TextureAtlasModelImageOutline.boundsOf(reference.outline());
        final Rectangle2D actBounds = TextureAtlasModelImageOutline.boundsOf(actual.outline());
        assertNotNull(refBounds);
        assertNotNull(actBounds);
        assertEquals(refBounds.getX(), actBounds.getX(), 1e-4);
        assertEquals(refBounds.getY(), actBounds.getY(), 1e-4);
        assertEquals(refBounds.getWidth(), actBounds.getWidth(), 1e-4);
        assertEquals(refBounds.getHeight(), actBounds.getHeight(), 1e-4);

        final double refArea = totalArea(reference.outline().rings());
        final double actArea = totalArea(actual.outline().rings());
        assertEquals(refArea, actArea, Math.max(1e-2, refArea * 1e-5), "total area parity");

        // Divide-and-conquer should complete far below the old ~912 ms sequential baseline.
        assertTrue(elapsedMs < 250, () -> "2048-triangle divide-and-conquer union took " + elapsedMs + " ms");
    }

    @Test
    void existingAreaInstancesAreReusedWithoutWrapping() {
        final Area single = new Area(new Rectangle2D.Double(5, 10, 20, 30));
        final TextureAtlasOutlineExtractor.Extraction e = TextureAtlasOutlineExtractor.extract(List.of(single));
        assertNotNull(e);
        assertFalse(e.holesFilled());
        assertEquals(1, e.ringCount());
        assertEquals(new Rectangle2D.Double(5, 10, 20, 30), TextureAtlasModelImageOutline.boundsOf(e.outline()));
    }

    private static List<Shape> buildDeformedMesh(final int cols, final int rows, final boolean withHole) {
        final double[][] x = new double[rows + 1][cols + 1];
        final double[][] y = new double[rows + 1][cols + 1];
        for (int r = 0; r <= rows; r++) {
            for (int c = 0; c <= cols; c++) {
                x[r][c] = Math.round((c * 10.0 + 2.2 * Math.sin(r * 0.45 + c * 0.2)) * 4.0) / 4.0;
                y[r][c] = Math.round((r * 10.0 + 2.2 * Math.cos(c * 0.45 - r * 0.2)) * 4.0) / 4.0;
            }
        }
        final List<Shape> triangles = new ArrayList<>(rows * cols * 2);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (withHole && r >= rows / 2 - 2 && r < rows / 2 + 2 && c >= cols / 2 - 2 && c < cols / 2 + 2) {
                    // Add zero-area degenerate triangles to keep exact 2048 count while preserving the hole
                    triangles.add(triangle(x[0][0], y[0][0], x[0][0], y[0][0], x[0][0], y[0][0]));
                    triangles.add(triangle(x[0][0], y[0][0], x[0][0], y[0][0], x[0][0], y[0][0]));
                    continue;
                }
                triangles.add(triangle(x[r][c], y[r][c], x[r][c + 1], y[r][c + 1], x[r + 1][c + 1], y[r + 1][c + 1]));
                triangles.add(triangle(x[r][c], y[r][c], x[r + 1][c + 1], y[r + 1][c + 1], x[r + 1][c], y[r + 1][c]));
            }
        }
        return triangles;
    }

    private static Path2D.Double triangle(double x0, double y0, double x1, double y1, double x2, double y2) {
        final Path2D.Double p = new Path2D.Double(Path2D.WIND_NON_ZERO, 4);
        p.moveTo(x0, y0);
        p.lineTo(x1, y1);
        p.lineTo(x2, y2);
        p.closePath();
        return p;
    }

    private static double totalArea(List<double[][]> rings) {
        double total = 0.0;
        for (double[][] ring : rings) {
            double sum = 0.0;
            for (int i = 0; i < ring.length; i++) {
                double[] a = ring[i];
                double[] b = ring[(i + 1) % ring.length];
                sum += a[0] * b[1] - b[0] * a[1];
            }
            total += Math.abs(sum) * 0.5;
        }
        return total;
    }

    private static Path2D.Double rect(final double x, final double y, final double w, final double h) {
        final Path2D.Double p = new Path2D.Double();
        append(p, new double[][] {{x, y}, {x + w, y}, {x + w, y + h}, {x, y + h}});
        return p;
    }

    private static void append(final Path2D.Double path, final double[][] ring) {
        path.moveTo(ring[0][0], ring[0][1]);
        for (int i = 1; i < ring.length; i++) {
            path.lineTo(ring[i][0], ring[i][1]);
        }
        path.closePath();
    }
}
