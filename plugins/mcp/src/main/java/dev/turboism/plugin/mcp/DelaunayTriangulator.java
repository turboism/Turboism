package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Computes a 2D Bowyer-Watson Delaunay triangulation from a point cloud.
 */
final class DelaunayTriangulator {

    private static final int MIN_POINTS = 3;
    private static final double SUPER_TRIANGLE_SCALE = 20.0;
    private static final double MIN_AREA_EPSILON = 1e-12;
    private static final double CIRCUMCIRCLE_EPSILON = 1e-9;

    private DelaunayTriangulator() {}

    /**
     * Triangulates {@code positions} into counter-clockwise triangle vertex indices.
     *
     * @param positions at least 3 finite 2D points
     * @return immutable list of triangle indices ({@code size % 3 == 0})
     * @throws IllegalArgumentException when fewer than 3 points are supplied or all points are collinear
     */
    static List<Integer> triangulate(final List<Point2> positions) {
        Objects.requireNonNull(positions, "positions");
        final int n = positions.size();
        if (n < MIN_POINTS) {
            throw new IllegalArgumentException("Delaunay triangulation requires at least 3 points");
        }
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        final double[] xs = new double[n + MIN_POINTS];
        final double[] ys = new double[n + MIN_POINTS];
        for (int i = 0; i < n; i++) {
            final Point2 p = positions.get(i);
            xs[i] = p.x();
            ys[i] = p.y();
            if (xs[i] < minX) minX = xs[i];
            if (xs[i] > maxX) maxX = xs[i];
            if (ys[i] < minY) minY = ys[i];
            if (ys[i] > maxY) maxY = ys[i];
        }
        final double span = Math.max(maxX - minX, maxY - minY);
        if (span < MIN_AREA_EPSILON) {
            throw new IllegalArgumentException("Points are coincident and cannot be triangulated");
        }
        final double midX = (minX + maxX) * 0.5;
        final double midY = (minY + maxY) * 0.5;
        final double delta = span * SUPER_TRIANGLE_SCALE;
        final int s0 = n;
        final int s1 = n + 1;
        final int s2 = n + 2;
        xs[s0] = midX - delta;
        ys[s0] = midY - delta;
        xs[s1] = midX + delta;
        ys[s1] = midY - delta;
        xs[s2] = midX;
        ys[s2] = midY + delta;

        final List<int[]> triangles = new ArrayList<>();
        triangles.add(new int[] {s0, s1, s2});

        for (int p = 0; p < n; p++) {
            final double px = xs[p];
            final double py = ys[p];
            final List<int[]> bad = new ArrayList<>();
            for (final int[] tri : triangles) {
                if (inCircumcircle(px, py, xs[tri[0]], ys[tri[0]], xs[tri[1]], ys[tri[1]], xs[tri[2]], ys[tri[2]])) {
                    bad.add(tri);
                }
            }
            if (bad.isEmpty()) {
                continue;
            }
            final List<int[]> polygon = new ArrayList<>();
            for (final int[] tri : bad) {
                for (int e = 0; e < MIN_POINTS; e++) {
                    final int a = tri[e];
                    final int b = tri[(e + 1) % MIN_POINTS];
                    if (!isSharedEdge(bad, tri, a, b)) {
                        polygon.add(new int[] {a, b});
                    }
                }
            }
            triangles.removeAll(bad);
            for (final int[] edge : polygon) {
                final int a = edge[0];
                final int b = edge[1];
                final double area = orient2d(xs[a], ys[a], xs[b], ys[b], px, py);
                if (Math.abs(area) <= MIN_AREA_EPSILON) {
                    continue;
                }
                if (area > 0.0) {
                    triangles.add(new int[] {a, b, p});
                } else {
                    triangles.add(new int[] {b, a, p});
                }
            }
        }

        final List<Integer> indices = new ArrayList<>(triangles.size() * MIN_POINTS);
        for (final int[] tri : triangles) {
            if (tri[0] >= n || tri[1] >= n || tri[2] >= n) {
                continue;
            }
            final double area = orient2d(xs[tri[0]], ys[tri[0]], xs[tri[1]], ys[tri[1]], xs[tri[2]], ys[tri[2]]);
            if (Math.abs(area) <= MIN_AREA_EPSILON) {
                continue;
            }
            if (area > 0.0) {
                indices.add(tri[0]);
                indices.add(tri[1]);
                indices.add(tri[2]);
            } else {
                indices.add(tri[0]);
                indices.add(tri[2]);
                indices.add(tri[1]);
            }
        }
        if (indices.isEmpty()) {
            throw new IllegalArgumentException("Points are collinear and produced no triangles");
        }
        return Collections.unmodifiableList(indices);
    }

    private static boolean isSharedEdge(final List<int[]> bad, final int[] owner, final int a, final int b) {
        for (final int[] other : bad) {
            if (other == owner) {
                continue;
            }
            for (int e = 0; e < MIN_POINTS; e++) {
                final int oa = other[e];
                final int ob = other[(e + 1) % MIN_POINTS];
                if ((oa == a && ob == b) || (oa == b && ob == a)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double orient2d(
            final double ax, final double ay, final double bx, final double by, final double cx, final double cy) {
        return (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
    }

    private static boolean inCircumcircle(
            final double px,
            final double py,
            final double ax,
            final double ay,
            final double bx,
            final double by,
            final double cx,
            final double cy) {
        final double adx = ax - px;
        final double ady = ay - py;
        final double bdx = bx - px;
        final double bdy = by - py;
        final double cdx = cx - px;
        final double cdy = cy - py;
        final double alift = adx * adx + ady * ady;
        final double blift = bdx * bdx + bdy * bdy;
        final double clift = cdx * cdx + cdy * cdy;
        final double det =
                alift * (bdx * cdy - bdy * cdx) - blift * (adx * cdy - ady * cdx) + clift * (adx * bdy - ady * bdx);
        final double orient = orient2d(ax, ay, bx, by, cx, cy);
        return orient >= 0.0 ? det > CIRCUMCIRCLE_EPSILON : det < -CIRCUMCIRCLE_EPSILON;
    }
}
