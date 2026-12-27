package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Converts host {@code drawDataShapes} (material-local {@link Shape}s) into
 * {@link TextureAtlasOutline} rings.
 *
 * <p>Shapes are unioned with {@link Area} so overlapping regions merge exactly;
 * winding separates outer rings from hole rings. Disjoint outer rings stay
 * separate in the outline (the v2 contract models multi-region items natively).
 * Holes are not representable: when the union contains hole rings the extractor
 * returns the outer rings and flags {@link Extraction#holesFilled()} so callers
 * can record the conservative fill instead of silently dropping topology.</p>
 */
final class TextureAtlasOutlineExtractor {

    private static final double FLATNESS = 0.5;
    private static final double MIN_AREA = 1e-6;
    private static final int FAST_TRIANGLE_THRESHOLD = 4;
    private static final AtomicLong UNION_CALL_COUNT = new AtomicLong();

    private TextureAtlasOutlineExtractor() {}

    static long unionCallCount() {
        return UNION_CALL_COUNT.get();
    }

    static void recordOutlineComputation() {
        UNION_CALL_COUNT.incrementAndGet();
    }

    /** Outcome of converting one item's host shapes. */
    record Extraction(TextureAtlasOutline outline, boolean holesFilled, int ringCount) {}

    private static final class RingInfo {
        final double[][] vertices;
        final double absArea;
        final double minX;
        final double minY;
        final double maxX;
        final double maxY;
        private Area area;

        RingInfo(final double[][] vertices, final double absArea) {
            this.vertices = vertices;
            this.absArea = absArea;
            double loX = Double.POSITIVE_INFINITY;
            double loY = Double.POSITIVE_INFINITY;
            double hiX = Double.NEGATIVE_INFINITY;
            double hiY = Double.NEGATIVE_INFINITY;
            for (final double[] vertex : vertices) {
                final double x = vertex[0];
                final double y = vertex[1];
                if (x < loX) loX = x;
                if (y < loY) loY = y;
                if (x > hiX) hiX = x;
                if (y > hiY) hiY = y;
            }
            this.minX = loX;
            this.minY = loY;
            this.maxX = hiX;
            this.maxY = hiY;
        }

        Area getArea() {
            if (area == null) {
                area = toArea(vertices);
            }
            return area;
        }
    }

    /**
     * Extracts outer rings from the given shapes; {@code null}/empty input yields
     * {@code null} so the caller can fall back to the item bounds.
     */
    static Extraction extract(final List<? extends Shape> shapes) {
        if (shapes == null || shapes.isEmpty()) {
            return null;
        }
        final TriangleMeshBoundaryExtractor.MeshBoundary boundary = tryExtractTriangleMeshBoundary(shapes);
        if (boundary != null) {
            return boundary.outerRings().isEmpty() ? null : extractFromRings(boundary.allRings());
        }
        return extractFromArea(unionAreas(shapes));
    }

    /**
     * Combines all non-empty shapes via linear-time boundary extraction when the
     * input is a planar triangle mesh, falling back to balanced pairwise
     * {@link Area} union for general shapes or non-manifold/overlapping meshes.
     */
    static Area union(final List<? extends Shape> shapes) {
        if (shapes == null || shapes.isEmpty()) {
            return null;
        }
        UNION_CALL_COUNT.incrementAndGet();
        final TriangleMeshBoundaryExtractor.MeshBoundary boundary = tryExtractTriangleMeshBoundary(shapes);
        if (boundary != null) {
            if (boundary.outerRings().isEmpty()) {
                return null;
            }
            final Area area = boundary.toArea();
            return area.isEmpty() ? null : area;
        }
        return unionAreas(shapes);
    }

    /**
     * Combines all non-empty shapes directly via balanced pairwise {@link Area}
     * union without attempting the triangle-mesh fast path.
     */
    static Area unionAreas(final List<? extends Shape> shapes) {
        if (shapes == null || shapes.isEmpty()) {
            return null;
        }
        final List<Area> current = new ArrayList<>(shapes.size());
        for (final Shape shape : shapes) {
            if (shape == null) {
                continue;
            }
            final Area part = shape instanceof Area existing ? existing : new Area(shape);
            if (!part.isEmpty()) {
                current.add(part);
            }
        }
        if (current.isEmpty()) {
            return null;
        }
        int count = current.size();
        while (count > 1) {
            int nextCount = 0;
            for (int i = 0; i < count; i += 2) {
                if (i + 1 < count) {
                    final Area left = current.get(i);
                    left.add(current.get(i + 1));
                    current.set(nextCount++, left);
                } else {
                    current.set(nextCount++, current.get(i));
                }
            }
            count = nextCount;
        }
        return current.get(0);
    }

    /** Extracts outer rings from a pre-unioned {@link Area}. */
    static Extraction extractFromArea(final Area union) {
        if (union == null || union.isEmpty()) {
            return null;
        }
        return extractFromRings(flatten(union));
    }

    /** Filters rings by {@code MIN_AREA} and classifies outer rings vs holes. */
    static Extraction extractFromRings(final List<double[][]> rings) {
        if (rings == null || rings.isEmpty()) {
            return null;
        }
        final List<RingInfo> ringInfos = new ArrayList<>(rings.size());
        for (final double[][] ring : rings) {
            if (ring != null && ring.length >= 3) {
                final double absArea = Math.abs(signedArea(ring));
                if (absArea >= MIN_AREA) {
                    ringInfos.add(new RingInfo(ring, absArea));
                }
            }
        }
        if (ringInfos.isEmpty()) {
            return null;
        }
        if (ringInfos.size() == 1) {
            return new Extraction(new TextureAtlasOutline(List.<double[][]>of(ringInfos.get(0).vertices)), false, 1);
        }
        return classifyRings(ringInfos);
    }

    private static TriangleMeshBoundaryExtractor.MeshBoundary tryExtractTriangleMeshBoundary(
            final List<? extends Shape> shapes) {
        if (shapes.size() < FAST_TRIANGLE_THRESHOLD) {
            return null;
        }
        final double[] coords = new double[shapes.size() * 6];
        final double[] seg = new double[6];
        int triangleCount = 0;
        for (final Shape shape : shapes) {
            if (shape == null) {
                continue;
            }
            if (shape instanceof Area) {
                return null;
            }
            final PathIterator it = shape.getPathIterator(null);
            int vertexCount = 0;
            boolean closed = false;
            final int base = triangleCount * 6;
            while (!it.isDone()) {
                final int type = it.currentSegment(seg);
                switch (type) {
                    case PathIterator.SEG_MOVETO -> {
                        if (vertexCount != 0 || closed) {
                            return null;
                        }
                        if (!Double.isFinite(seg[0]) || !Double.isFinite(seg[1])) {
                            return null;
                        }
                        coords[base] = seg[0];
                        coords[base + 1] = seg[1];
                        vertexCount = 1;
                    }
                    case PathIterator.SEG_LINETO -> {
                        if (closed || vertexCount == 0 || !Double.isFinite(seg[0]) || !Double.isFinite(seg[1])) {
                            return null;
                        }
                        if (vertexCount < 3) {
                            coords[base + vertexCount * 2] = seg[0];
                            coords[base + vertexCount * 2 + 1] = seg[1];
                            vertexCount++;
                        } else if (vertexCount == 3 && seg[0] == coords[base] && seg[1] == coords[base + 1]) {
                            closed = true;
                        } else {
                            return null;
                        }
                    }
                    case PathIterator.SEG_CLOSE -> {
                        if (vertexCount != 3) {
                            return null;
                        }
                        closed = true;
                    }
                    default -> {
                        return null;
                    }
                }
                it.next();
            }
            if (vertexCount != 3) {
                return null;
            }
            triangleCount++;
        }
        if (triangleCount < FAST_TRIANGLE_THRESHOLD) {
            return null;
        }
        return TriangleMeshBoundaryExtractor.extractFlatTriangles(coords, triangleCount);
    }

    /** Removes any ring strictly contained inside a larger ring (e.g. an island inside a filled hole). */
    static List<double[][]> removeContainedRings(final List<double[][]> rings) {
        if (rings.size() <= 1) {
            return rings;
        }
        final List<RingInfo> ringInfos = new ArrayList<>(rings.size());
        for (final double[][] ring : rings) {
            ringInfos.add(new RingInfo(ring, Math.abs(signedArea(ring))));
        }
        final Extraction classified = classifyRings(ringInfos);
        return classified == null ? List.of() : classified.outline().rings();
    }

    private static Extraction classifyRings(final List<RingInfo> ringInfos) {
        // classify by containment rather than winding convention: a ring whose
        // interior lies inside another ring is a hole (conservative, does not
        // rely on Area's orientation output). Pre-filter by AABB containment and
        // area before lazily constructing candidate outer Areas.
        final RingInfo[] byMinX = ringInfos.toArray(new RingInfo[0]);
        Arrays.sort(byMinX, Comparator.comparingDouble((RingInfo r) -> r.minX));
        final List<double[][]> outer = new ArrayList<>(ringInfos.size());
        boolean holes = false;
        for (final RingInfo inner : ringInfos) {
            boolean contained = false;
            for (final RingInfo candidate : byMinX) {
                if (candidate.minX > inner.minX) {
                    break;
                }
                if (candidate == inner
                        || candidate.absArea <= inner.absArea
                        || candidate.maxX < inner.maxX
                        || candidate.minY > inner.minY
                        || candidate.maxY < inner.maxY) {
                    continue;
                }
                if (contains(candidate.getArea(), inner.vertices)) {
                    contained = true;
                    break;
                }
            }
            if (contained) {
                holes = true;
            } else {
                outer.add(inner.vertices);
            }
        }
        if (outer.isEmpty()) {
            return null;
        }
        return new Extraction(new TextureAtlasOutline(List.copyOf(outer)), holes, outer.size());
    }

    private static List<double[][]> flatten(final Shape shape) {
        final List<double[][]> rings = new ArrayList<>();
        final PathIterator it = shape.getPathIterator(null, FLATNESS);
        final double[] seg = new double[6];
        List<double[]> current = null;
        while (!it.isDone()) {
            switch (it.currentSegment(seg)) {
                case PathIterator.SEG_MOVETO -> {
                    current = new ArrayList<>();
                    current.add(new double[] {seg[0], seg[1]});
                }
                case PathIterator.SEG_LINETO -> {
                    if (current != null) {
                        current.add(new double[] {seg[0], seg[1]});
                    }
                }
                case PathIterator.SEG_CLOSE -> {
                    if (current != null && current.size() >= 3) {
                        rings.add(current.toArray(new double[0][]));
                    }
                    current = null;
                }
                default -> {
                    /* flatness eliminates curve segments */
                }
            }
            it.next();
        }
        if (current != null && current.size() >= 3) {
            rings.add(current.toArray(new double[0][]));
        }
        return rings;
    }

    private static Area toArea(final double[][] ring) {
        final java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
        path.moveTo(ring[0][0], ring[0][1]);
        for (int i = 1; i < ring.length; i++) {
            path.lineTo(ring[i][0], ring[i][1]);
        }
        path.closePath();
        return new Area(path);
    }

    private static boolean contains(final Area outer, final double[][] ring) {
        for (final double[] vertex : ring) {
            if (!outer.contains(vertex[0], vertex[1])) {
                return false;
            }
        }
        return true;
    }

    private static double signedArea(final double[][] ring) {
        double sum = 0;
        for (int i = 0; i < ring.length; i++) {
            final double[] a = ring[i];
            final double[] b = ring[(i + 1) % ring.length];
            sum += a[0] * b[1] - b[0] * a[1];
        }
        return sum * 0.5;
    }
}
