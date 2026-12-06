package dev.turboism.plugin.turbomesh.domain.regions;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;

/**
 * Pixel coverage of the triangles that the plan actually returns.
 *
 * <p>An earlier version scored the outline polygon. That number stayed healthy while the returned
 * triangles covered well under half of the material, so it could not fail on the defect it was
 * meant to catch. The score therefore belongs to the triangle mesh, compared with the alpha mask
 * of the source texture.</p>
 */
final class PixelCoverage {

    /** Samples per pixel axis; a pixel counts as covered at half of the full sample count. */
    static final int SAMPLES_PER_AXIS = 4;

    private static final int SAMPLE_COUNT = SAMPLES_PER_AXIS * SAMPLES_PER_AXIS;

    private static final int COVERED_SAMPLE_COUNT = SAMPLE_COUNT / 2;

    private PixelCoverage() {}

    /** Combined overlap ratio and mask IoU from one rasterization pass. */
    record Metrics(double overlapRatio, double triangleIou) {}

    /** Computes both overlap ratio and mask IoU in a single triangle rasterization pass. */
    static Metrics evaluate(
            final List<Point2> vertices,
            final int[] triangleIndices,
            final boolean[] mask,
            final int width,
            final int height) {
        final int cellCount = width * height;
        final int[] coverage = new int[cellCount];
        final int[] claims = new int[cellCount];
        final double[] xs = new double[3];
        final double[] ys = new double[3];
        for (int t = 0; t + 2 < triangleIndices.length; t += 3) {
            for (int k = 0; k < 3; k++) {
                final Point2 vertex = vertices.get(triangleIndices[t + k]);
                xs[k] = vertex.x();
                ys[k] = vertex.y();
            }
            final double signedArea = PixelGeometry.cross(xs[0], ys[0], xs[1], ys[1], xs[2], ys[2]);
            if (signedArea == 0.0) {
                continue;
            }
            if (signedArea < 0.0) {
                final double tx = xs[1];
                xs[1] = xs[2];
                xs[2] = tx;
                final double ty = ys[1];
                ys[1] = ys[2];
                ys[2] = ty;
            }
            final int minColumn = Math.max(0, (int) Math.floor(Math.min(xs[0], Math.min(xs[1], xs[2]))));
            final int maxColumn = Math.min(width - 1, (int) Math.ceil(Math.max(xs[0], Math.max(xs[1], xs[2]))));
            final int minRow = Math.max(0, (int) Math.floor(Math.min(ys[0], Math.min(ys[1], ys[2]))));
            final int maxRow = Math.min(height - 1, (int) Math.ceil(Math.max(ys[0], Math.max(ys[1], ys[2]))));
            for (int row = minRow; row <= maxRow; row++) {
                final int rowBase = row * width;
                for (int column = minColumn; column <= maxColumn; column++) {
                    final int classification = classifyCell(xs, ys, column, row);
                    if (classification < 0) {
                        continue;
                    }
                    final int cell = rowBase + column;
                    if (classification > 0) {
                        coverage[cell] += SAMPLE_COUNT;
                        claims[cell]++;
                    } else {
                        final int packed = sampleCellCcw(xs, ys, column, row);
                        final int inclusive = packed >>> 16;
                        final int strict = packed & 0xFFFF;
                        coverage[cell] += inclusive;
                        if (strict > COVERED_SAMPLE_COUNT) {
                            claims[cell]++;
                        }
                    }
                }
            }
        }
        long claimedCovered = 0L;
        long overlapping = 0L;
        long intersection = 0L;
        long union = 0L;
        for (int i = 0; i < cellCount; i++) {
            final int claim = claims[i];
            if (claim > 0) {
                claimedCovered++;
            }
            if (claim > 1) {
                overlapping += claim - 1L;
            }
            final boolean covered = coverage[i] >= COVERED_SAMPLE_COUNT;
            if (covered && mask[i]) {
                intersection++;
            }
            if (covered || mask[i]) {
                union++;
            }
        }
        final double overlapRatio = claimedCovered == 0L ? 0.0 : (double) overlapping / claimedCovered;
        final double iou = union == 0L ? 0.0 : (double) intersection / union;
        return new Metrics(overlapRatio, iou);
    }

    /**
     * Classifies a unit pixel cell against a CCW triangle: {@code 1} when all four corners are
     * strictly inside, {@code -1} when all four corners lie strictly outside one edge, and
     * {@code 0} when the cell straddles the triangle boundary.
     */
    private static int classifyCell(final double[] xs, final double[] ys, final int column, final int row) {
        final double x0 = column;
        final double x1 = column + 1.0;
        final double y0 = row;
        final double y1 = row + 1.0;
        boolean allStrictlyInside = true;
        for (int edge = 0; edge < 3; edge++) {
            final int next = (edge + 1) % 3;
            final double ax = xs[edge];
            final double ay = ys[edge];
            final double bx = xs[next];
            final double by = ys[next];
            final double c00 = PixelGeometry.cross(ax, ay, bx, by, x0, y0);
            final double c10 = PixelGeometry.cross(ax, ay, bx, by, x1, y0);
            final double c01 = PixelGeometry.cross(ax, ay, bx, by, x0, y1);
            final double c11 = PixelGeometry.cross(ax, ay, bx, by, x1, y1);
            if (c00 < 0.0 && c10 < 0.0 && c01 < 0.0 && c11 < 0.0) {
                return -1;
            }
            if (c00 <= 0.0 || c10 <= 0.0 || c01 <= 0.0 || c11 <= 0.0) {
                allStrictlyInside = false;
            }
        }
        return allStrictlyInside ? 1 : 0;
    }

    /** Packs inclusive sample count in high 16 bits and strict sample count in low 16 bits for a CCW triangle. */
    private static int sampleCellCcw(final double[] xs, final double[] ys, final int column, final int row) {
        int inclusive = 0;
        int strict = 0;
        for (int sampleY = 0; sampleY < SAMPLES_PER_AXIS; sampleY++) {
            final double y = row + (sampleY + 0.5) / SAMPLES_PER_AXIS;
            for (int sampleX = 0; sampleX < SAMPLES_PER_AXIS; sampleX++) {
                final double x = column + (sampleX + 0.5) / SAMPLES_PER_AXIS;
                final double first = PixelGeometry.cross(xs[0], ys[0], xs[1], ys[1], x, y);
                final double second = PixelGeometry.cross(xs[1], ys[1], xs[2], ys[2], x, y);
                final double third = PixelGeometry.cross(xs[2], ys[2], xs[0], ys[0], x, y);
                if (first > 0.0 && second > 0.0 && third > 0.0) {
                    inclusive++;
                    strict++;
                } else if (first >= 0.0 && second >= 0.0 && third >= 0.0) {
                    inclusive++;
                }
            }
        }
        return (inclusive << 16) | strict;
    }

    /**
     * Intersection over union of the solid alpha area and the area the triangles cover.
     *
     * @param vertices plan vertices in cropped raster pixel space
     * @param triangleIndices flat index triples into {@code vertices}
     * @return IoU in {@code [0, 1]}, or {@code 0} when the mask is empty
     */
    static double triangleIou(
            final List<Point2> vertices,
            final int[] triangleIndices,
            final boolean[] mask,
            final int width,
            final int height) {
        final boolean[] covered = coveredPixels(vertices, triangleIndices, width, height);
        long intersection = 0L;
        long union = 0L;
        for (int i = 0; i < covered.length; i++) {
            if (covered[i] && mask[i]) {
                intersection++;
            }
            if (covered[i] || mask[i]) {
                union++;
            }
        }
        return union == 0L ? 0.0 : (double) intersection / union;
    }

    /** Per-pixel membership of the triangle mesh, in cropped raster pixel space. */
    static boolean[] coveredPixels(
            final List<Point2> vertices, final int[] triangleIndices, final int width, final int height) {
        final int[] coverage = rasterise(vertices, triangleIndices, width, height);
        final boolean[] covered = new boolean[coverage.length];
        for (int i = 0; i < coverage.length; i++) {
            covered[i] = coverage[i] >= COVERED_SAMPLE_COUNT;
        }
        return covered;
    }

    /**
     * Share of the covered pixels that more than one triangle claims.
     *
     * <p>A triangle claims a pixel only when it covers the strict majority of that pixel. A planar
     * triangulation therefore claims every pixel at most once, because two triangles can split a
     * pixel but only one of them holds more than half of it. Any positive value is real overlap
     * rather than a shared edge.</p>
     *
     * @param vertices plan vertices in cropped raster pixel space
     * @param triangleIndices flat index triples into {@code vertices}
     * @return summed overlap count divided by the covered pixel count, or {@code 0} when empty
     */
    static double overlapRatio(
            final List<Point2> vertices, final int[] triangleIndices, final int width, final int height) {
        final int[] claims = claimedPixels(vertices, triangleIndices, width, height);
        long covered = 0L;
        long overlapping = 0L;
        for (final int claim : claims) {
            if (claim > 0) {
                covered++;
            }
            if (claim > 1) {
                overlapping += claim - 1L;
            }
        }
        return covered == 0L ? 0.0 : (double) overlapping / covered;
    }

    /** Per-pixel triangle multiplicity, in cropped raster pixel space. */
    private static int[] claimedPixels(
            final List<Point2> vertices, final int[] triangleIndices, final int width, final int height) {
        final int[] claims = new int[width * height];
        final double[] xs = new double[3];
        final double[] ys = new double[3];
        for (int t = 0; t + 2 < triangleIndices.length; t += 3) {
            for (int k = 0; k < 3; k++) {
                final Point2 vertex = vertices.get(triangleIndices[t + k]);
                xs[k] = vertex.x();
                ys[k] = vertex.y();
            }
            final int minColumn = Math.max(0, (int) Math.floor(Math.min(xs[0], Math.min(xs[1], xs[2]))));
            final int maxColumn = Math.min(width - 1, (int) Math.ceil(Math.max(xs[0], Math.max(xs[1], xs[2]))));
            final int minRow = Math.max(0, (int) Math.floor(Math.min(ys[0], Math.min(ys[1], ys[2]))));
            final int maxRow = Math.min(height - 1, (int) Math.ceil(Math.max(ys[0], Math.max(ys[1], ys[2]))));
            for (int row = minRow; row <= maxRow; row++) {
                for (int column = minColumn; column <= maxColumn; column++) {
                    final int cell = row * width + column;
                    if (strictlyCoveredSamples(xs, ys, column, row) > COVERED_SAMPLE_COUNT) {
                        claims[cell]++;
                    }
                }
            }
        }
        return claims;
    }

    /** Per-pixel supersample count of the triangle mesh, in cropped raster pixel space. */
    private static int[] rasterise(
            final List<Point2> vertices, final int[] triangleIndices, final int width, final int height) {
        final int[] coverage = new int[width * height];
        final double[] xs = new double[3];
        final double[] ys = new double[3];
        for (int t = 0; t + 2 < triangleIndices.length; t += 3) {
            for (int k = 0; k < 3; k++) {
                final Point2 vertex = vertices.get(triangleIndices[t + k]);
                xs[k] = vertex.x();
                ys[k] = vertex.y();
            }
            final int minColumn = Math.max(0, (int) Math.floor(Math.min(xs[0], Math.min(xs[1], xs[2]))));
            final int maxColumn = Math.min(width - 1, (int) Math.ceil(Math.max(xs[0], Math.max(xs[1], xs[2]))));
            final int minRow = Math.max(0, (int) Math.floor(Math.min(ys[0], Math.min(ys[1], ys[2]))));
            final int maxRow = Math.min(height - 1, (int) Math.ceil(Math.max(ys[0], Math.max(ys[1], ys[2]))));
            for (int row = minRow; row <= maxRow; row++) {
                for (int column = minColumn; column <= maxColumn; column++) {
                    coverage[row * width + column] += coveredSamples(xs, ys, column, row);
                }
            }
        }
        return coverage;
    }

    private static int coveredSamples(final double[] xs, final double[] ys, final int column, final int row) {
        int hits = 0;
        for (int sampleY = 0; sampleY < SAMPLES_PER_AXIS; sampleY++) {
            for (int sampleX = 0; sampleX < SAMPLES_PER_AXIS; sampleX++) {
                final double x = column + (sampleX + 0.5) / SAMPLES_PER_AXIS;
                final double y = row + (sampleY + 0.5) / SAMPLES_PER_AXIS;
                if (contains(xs, ys, x, y)) {
                    hits++;
                }
            }
        }
        return hits;
    }

    /** Barycentric sign test; it accepts either winding and counts the boundary as inside. */
    private static boolean contains(final double[] xs, final double[] ys, final double x, final double y) {
        final double first = PixelGeometry.cross(xs[0], ys[0], xs[1], ys[1], x, y);
        final double second = PixelGeometry.cross(xs[1], ys[1], xs[2], ys[2], x, y);
        final double third = PixelGeometry.cross(xs[2], ys[2], xs[0], ys[0], x, y);
        final boolean negative = first < 0.0 || second < 0.0 || third < 0.0;
        final boolean positive = first > 0.0 || second > 0.0 || third > 0.0;
        return !(negative && positive);
    }

    /**
     * Supersamples strictly inside one triangle, in cropped raster pixel space.
     *
     * <p>Overlap counting must not credit a sample on a shared edge to both neighbours: the
     * boundary belongs to neither triangle, so a clean tiling can never claim one sample twice.
     * Only a strict majority of a pixel can claim it, and two triangles cannot both hold a strict
     * majority unless they genuinely overlap.</p>
     */
    private static int strictlyCoveredSamples(final double[] xs, final double[] ys, final int column, final int row) {
        int hits = 0;
        for (int sampleY = 0; sampleY < SAMPLES_PER_AXIS; sampleY++) {
            for (int sampleX = 0; sampleX < SAMPLES_PER_AXIS; sampleX++) {
                final double x = column + (sampleX + 0.5) / SAMPLES_PER_AXIS;
                final double y = row + (sampleY + 0.5) / SAMPLES_PER_AXIS;
                final double first = PixelGeometry.cross(xs[0], ys[0], xs[1], ys[1], x, y);
                final double second = PixelGeometry.cross(xs[1], ys[1], xs[2], ys[2], x, y);
                final double third = PixelGeometry.cross(xs[2], ys[2], xs[0], ys[0], x, y);
                final boolean inside =
                        (first > 0.0 && second > 0.0 && third > 0.0) || (first < 0.0 && second < 0.0 && third < 0.0);
                if (inside) {
                    hits++;
                }
            }
        }
        return hits;
    }
}
