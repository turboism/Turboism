package dev.turboism.plugin.declarativemesh.solver;

import dev.turboism.plugin.declarativemesh.geometry.ContourTracer;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames.CroppedAlphaContext;
import dev.turboism.plugin.declarativemesh.geometry.DistanceField;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.ContourOffsetGridSpec;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.MedialAxisStripSpec;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Generates rotation-invariant strip manifold topology ({@code medial_axis_strip}) along an
 * extracted medial-axis skeleton {@code P(s)}.
 *
 * <p>Uses Zhang-Suen morphological thinning, longest geodesic spine extraction, tangent tip
 * extension, local normal ray casting for true half-width measurement, curvature fold relaxation,
 * and structured quad-strip triangulation with constrained Delaunay fallback.
 */
public final class MedialAxisStripSolver {

    private static final int MAX_THINNING_DIM = 220;
    private static final int MAX_THINNING_ITERATIONS = 400;
    private static final double RAY_STEP_PX = 0.25;
    private static final double END_CAP_EXTRA_PX = 0.75;
    private static final double MIN_HALF_WIDTH_PX = 1.5;
    private static final double MIN_END_WIDTH_RATIO = 0.18;
    private static final double END_SLICE_PROBE_RATIO = 0.35;
    private static final double MAX_END_PROBE_PX = 4.0;
    private static final double MAX_WIDTH_EXPANSION_MULTIPLIER = 2.4;
    private static final double MAX_WIDTH_EXPANSION_SLACK_PX = 8.0;
    private static final double RAW_MASK_COVERAGE_SLACK_PX = 0.35;
    private static final double SMOOTH_ALPHA = 0.35;
    private static final double MIN_CROSS_ADVANCE_PX = 0.25;
    private static final int NORMAL_RELAXATION_PASSES = 8;
    private static final double NORMAL_BLEND = 0.45;
    private static final double MIN_TRIANGLE_AREA = 1.0e-5;
    private static final double FALLBACK_MIN_SPACING_PX = 4.0;
    private static final double FALLBACK_MAX_SPACING_PX = 24.0;
    private static final double FALLBACK_WIDTH_RATIO = 0.9;
    private static final double FALLBACK_INTERIOR_RATIO = 1.15;
    private static final int FALLBACK_INSET_RINGS = 1;
    private static final int FALLBACK_RELAX_PASSES = 2;
    private static final double HALF = 0.5;
    private static final double EPS = 1.0e-9;
    private static final int EIGHT_NEIGHBORS = 8;
    private static final int[] DX8 = {0, 1, 1, 1, 0, -1, -1, -1};
    private static final int[] DY8 = {-1, -1, 0, 1, 1, 1, 0, -1};
    private static final double DIAGONAL_STEP = Math.sqrt(2.0);
    private static final int QUAD_INDEX_STRIDE = 6;

    private MedialAxisStripSolver() {}

    /**
     * Solves {@code medial_axis_strip} topology in crop-local pixel space.
     *
     * @param context cropped alpha mask and four-level coordinate frames
     * @param recipe validated declarative recipe
     * @return triangulated strip mesh in crop-local pixel coordinates
     */
    public static PolarRadialSolver.PixelMesh solve(
            final CroppedAlphaContext context, final DeclarativeMeshRecipe recipe) {
        final MedialAxisStripSpec spec = recipe.medialAxisStrip();
        final int w = context.width();
        final int h = context.height();
        final boolean[] primaryRaw = ContourTracer.largestComponent(context.alphaMask(), w, h);
        final double margin = recipe.outerMarginPx();
        final boolean[] dilated = DistanceField.dilate(primaryRaw, w, h, margin);
        final boolean[] primaryDilated = ContourTracer.largestComponent(dilated, w, h);
        final double[] sdf = DistanceField.signedDistance(primaryRaw, w, h);

        final List<Point2> rawSpine = extractGeodesicSpine(primaryDilated, w, h);
        final List<Point2> smoothed = smoothPolyline(rawSpine, spec.smoothingPasses());
        final List<Point2> extended = extendEndsToBoundary(smoothed, sdf, w, h, margin + spec.endCapMarginPx());
        final int stations = Math.min(
                spec.lengthSegments() + 1,
                Math.max(
                        3, recipe.maxVertices() / Math.max(2, spec.crossRatios().size())));
        final List<Point2> sampled = resampleByArcLength(extended, stations);

        final double[] sx = new double[stations];
        final double[] sy = new double[stations];
        final double[] tx = new double[stations];
        final double[] ty = new double[stations];
        final double[] nx = new double[stations];
        final double[] ny = new double[stations];
        for (int i = 0; i < stations; i++) {
            sx[i] = sampled.get(i).x();
            sy[i] = sampled.get(i).y();
        }
        computeFrames(sx, sy, tx, ty, nx, ny);

        final double[] halfWidth = new double[stations];
        final double totalLength = polylineLength(sampled);
        final double avgStep = totalLength / Math.max(1, stations - 1);
        final double maxReach = Math.hypot(w, h);
        for (int i = 0; i < stations; i++) {
            double probeX = sx[i];
            double probeY = sy[i];
            if (i == 0 && stations > 1) {
                probeX += tx[i] * Math.min(avgStep * END_SLICE_PROBE_RATIO, MAX_END_PROBE_PX);
                probeY += ty[i] * Math.min(avgStep * END_SLICE_PROBE_RATIO, MAX_END_PROBE_PX);
            } else if (i == stations - 1 && stations > 1) {
                probeX -= tx[i] * Math.min(avgStep * END_SLICE_PROBE_RATIO, MAX_END_PROBE_PX);
                probeY -= ty[i] * Math.min(avgStep * END_SLICE_PROBE_RATIO, MAX_END_PROBE_PX);
            }
            final double wPos = measureLateralWidth(sdf, w, h, probeX, probeY, nx[i], ny[i], margin, maxReach);
            final double wNeg = measureLateralWidth(sdf, w, h, probeX, probeY, -nx[i], -ny[i], margin, maxReach);
            final double recenter = (wPos - wNeg) * HALF;
            sx[i] = clamp(sx[i] + recenter * nx[i], 0.0, w);
            sy[i] = clamp(sy[i] + recenter * ny[i], 0.0, h);
            halfWidth[i] = Math.max(MIN_HALF_WIDTH_PX, (wPos + wNeg) * HALF);
        }

        // Smooth recentered spine and re-evaluate consistent tangent/normal frames.
        smoothCoordinatesInPlace(sx, sy, 1);
        computeFrames(sx, sy, tx, ty, nx, ny);

        // Ensure tip half-widths do not collapse to zero-area slivers while tightly wrapping raw mask pixels.
        final double medianW = median(halfWidth);
        final double minTipW = Math.max(MIN_HALF_WIDTH_PX, medianW * MIN_END_WIDTH_RATIO);
        halfWidth[0] = Math.max(halfWidth[0], minTipW);
        halfWidth[stations - 1] = Math.max(halfWidth[stations - 1], minTipW);
        expandWidthsToCoverRawMask(primaryRaw, w, h, sx, sy, nx, ny, halfWidth, margin, medianW);
        relaxNormalsToPreventFolds(sx, sy, nx, ny, halfWidth);

        final List<Double> crossRatios = spec.crossRatios();
        final int cols = crossRatios.size();
        final List<Point2> gridVertices = new ArrayList<>(stations * cols);
        for (int i = 0; i < stations; i++) {
            for (int j = 0; j < cols; j++) {
                final double offset = crossRatios.get(j) * halfWidth[i];
                final double vx = clamp(sx[i] + offset * nx[i], 0.0, w);
                final double vy = clamp(sy[i] + offset * ny[i], 0.0, h);
                gridVertices.add(new Point2((float) vx, (float) vy));
            }
        }

        final List<Integer> structured = tryStructuredQuadTriangulation(gridVertices, stations, cols);
        if (structured != null) {
            final int boundaryEdges = 2 * (stations - 1) + 2 * (cols - 1);
            return new PolarRadialSolver.PixelMesh(gridVertices, structured, boundaryEdges);
        }

        // Hairpin-curvature or irregular-silhouette fallback: mesh the guaranteed simple dilated contour cleanly.
        final double fallbackBoundary = clamp(
                Math.max(avgStep, medianW * FALLBACK_WIDTH_RATIO), FALLBACK_MIN_SPACING_PX, FALLBACK_MAX_SPACING_PX);
        final ContourOffsetGridSpec fallbackSpec = new ContourOffsetGridSpec(
                fallbackBoundary,
                fallbackBoundary * FALLBACK_INTERIOR_RATIO,
                FALLBACK_INSET_RINGS,
                FALLBACK_RELAX_PASSES,
                ContourOffsetGridSpec.DEFAULT_SIMPLIFY_TOLERANCE_PX);
        return ContourOffsetGridSolver.solveWithField(
                context, fallbackSpec, margin, recipe.maxVertices(), null, List.of());
    }

    private static List<Integer> tryStructuredQuadTriangulation(
            final List<Point2> vertices, final int rows, final int cols) {
        final List<Integer> indices = new ArrayList<>((rows - 1) * (cols - 1) * QUAD_INDEX_STRIDE);
        double expectedSign = 0.0;
        for (int i = 0; i < rows - 1; i++) {
            for (int j = 0; j < cols - 1; j++) {
                final int v00 = i * cols + j;
                final int v10 = (i + 1) * cols + j;
                final int v11 = (i + 1) * cols + (j + 1);
                final int v01 = i * cols + (j + 1);
                final Point2 p00 = vertices.get(v00);
                final Point2 p10 = vertices.get(v10);
                final Point2 p11 = vertices.get(v11);
                final Point2 p01 = vertices.get(v01);

                final double d01 = ContourTracer.distance(p00, p11);
                final double d10 = ContourTracer.distance(p10, p01);
                final int a1;
                final int b1;
                final int c1;
                final int a2;
                final int b2;
                final int c2;
                if (d01 <= d10) {
                    a1 = v00;
                    b1 = v10;
                    c1 = v11;
                    a2 = v00;
                    b2 = v11;
                    c2 = v01;
                } else {
                    a1 = v00;
                    b1 = v10;
                    c1 = v01;
                    a2 = v10;
                    b2 = v11;
                    c2 = v01;
                }
                final double area1 = ContourTracer.cross(vertices.get(a1), vertices.get(b1), vertices.get(c1));
                final double area2 = ContourTracer.cross(vertices.get(a2), vertices.get(b2), vertices.get(c2));
                if (Math.abs(area1) < MIN_TRIANGLE_AREA || Math.abs(area2) < MIN_TRIANGLE_AREA) {
                    return null;
                }
                final double sign1 = Math.signum(area1);
                final double sign2 = Math.signum(area2);
                if (sign1 != sign2) {
                    return null;
                }
                if (expectedSign == 0.0) {
                    expectedSign = sign1;
                } else if (sign1 != expectedSign) {
                    return null;
                }
                addOriented(vertices, indices, a1, b1, c1);
                addOriented(vertices, indices, a2, b2, c2);
            }
        }
        if (hasBoundarySelfIntersection(vertices, rows, cols)) {
            return null;
        }
        return indices;
    }

    private static boolean hasBoundarySelfIntersection(final List<Point2> vertices, final int rows, final int cols) {
        return !ContourTracer.isSimplePolygon(extractOuterBoundaryPoints(vertices, rows, cols));
    }

    private static List<Point2> extractOuterBoundaryPoints(
            final List<Point2> vertices, final int rows, final int cols) {
        final List<Point2> pts = new ArrayList<>(2 * rows + 2 * cols);
        for (int i = 0; i < rows; i++) {
            pts.add(vertices.get(i * cols));
        }
        for (int j = 1; j < cols; j++) {
            pts.add(vertices.get((rows - 1) * cols + j));
        }
        for (int i = rows - 2; i >= 0; i--) {
            pts.add(vertices.get(i * cols + (cols - 1)));
        }
        for (int j = cols - 2; j >= 1; j--) {
            pts.add(vertices.get(j));
        }
        return pts;
    }

    private static void addOriented(
            final List<Point2> vertices, final List<Integer> indices, final int a, final int b, final int c) {
        if (ContourTracer.cross(vertices.get(a), vertices.get(b), vertices.get(c)) < 0.0) {
            indices.add(a);
            indices.add(c);
            indices.add(b);
        } else {
            indices.add(a);
            indices.add(b);
            indices.add(c);
        }
    }

    private static List<Point2> extractGeodesicSpine(final boolean[] mask, final int width, final int height) {
        final int maxDim = Math.max(width, height);
        final int scale = maxDim > MAX_THINNING_DIM ? (int) Math.ceil((double) maxDim / MAX_THINNING_DIM) : 1;
        final int sw = Math.max(3, (width + scale - 1) / scale);
        final int sh = Math.max(3, (height + scale - 1) / scale);
        final boolean[] work = new boolean[sw * sh];
        if (scale == 1) {
            System.arraycopy(mask, 0, work, 0, mask.length);
        } else {
            for (int y = 0; y < height; y++) {
                final int sy = Math.min(sh - 1, y / scale);
                final int row = y * width;
                final int sRow = sy * sw;
                for (int x = 0; x < width; x++) {
                    if (mask[row + x]) {
                        work[sRow + Math.min(sw - 1, x / scale)] = true;
                    }
                }
            }
        }

        final boolean[] skeleton = zhangSuenThin(work, sw, sh);
        final List<Integer> skelPixels = new ArrayList<>();
        for (int i = 0; i < skeleton.length; i++) {
            if (skeleton[i]) {
                skelPixels.add(i);
            }
        }
        if (skelPixels.size() < 3) {
            return pcaSpineFallback(mask, width, height);
        }
        final GeodesicResult first = geodesicFarthest(skeleton, sw, sh, skelPixels.get(0));
        final GeodesicResult second = geodesicFarthest(skeleton, sw, sh, first.farthestNode);
        if (second.path.size() < 3) {
            return pcaSpineFallback(mask, width, height);
        }
        final List<Point2> spine = new ArrayList<>(second.path.size());
        for (final int idx : second.path) {
            final int px = idx % sw;
            final int py = idx / sw;
            final double gx = Math.min(width - HALF, (px + HALF) * scale);
            final double gy = Math.min(height - HALF, (py + HALF) * scale);
            spine.add(new Point2((float) gx, (float) gy));
        }
        return spine;
    }

    /** Executes classic two-subiteration Zhang-Suen morphological thinning. */
    private static boolean[] zhangSuenThin(final boolean[] input, final int width, final int height) {
        final boolean[] img = input.clone();
        final boolean[] toClear = new boolean[img.length];
        for (int iter = 0; iter < MAX_THINNING_ITERATIONS; iter++) {
            boolean changed = false;
            for (int phase = 0; phase < 2; phase++) {
                Arrays.fill(toClear, false);
                for (int y = 1; y < height - 1; y++) {
                    final int row = y * width;
                    for (int x = 1; x < width - 1; x++) {
                        final int idx = row + x;
                        if (!img[idx]) {
                            continue;
                        }
                        final boolean p2 = img[idx - width];
                        final boolean p3 = img[idx - width + 1];
                        final boolean p4 = img[idx + 1];
                        final boolean p5 = img[idx + width + 1];
                        final boolean p6 = img[idx + width];
                        final boolean p7 = img[idx + width - 1];
                        final boolean p8 = img[idx - 1];
                        final boolean p9 = img[idx - width - 1];
                        final int b = (p2 ? 1 : 0)
                                + (p3 ? 1 : 0)
                                + (p4 ? 1 : 0)
                                + (p5 ? 1 : 0)
                                + (p6 ? 1 : 0)
                                + (p7 ? 1 : 0)
                                + (p8 ? 1 : 0)
                                + (p9 ? 1 : 0);
                        if (b < 2 || b > 6) {
                            continue;
                        }
                        final int transitions = (!p2 && p3 ? 1 : 0)
                                + (!p3 && p4 ? 1 : 0)
                                + (!p4 && p5 ? 1 : 0)
                                + (!p5 && p6 ? 1 : 0)
                                + (!p6 && p7 ? 1 : 0)
                                + (!p7 && p8 ? 1 : 0)
                                + (!p8 && p9 ? 1 : 0)
                                + (!p9 && p2 ? 1 : 0);
                        if (transitions != 1) {
                            continue;
                        }
                        final boolean pass = phase == 0
                                ? (!(p2 && p4 && p6) && !(p4 && p6 && p8))
                                : (!(p2 && p4 && p8) && !(p2 && p6 && p8));
                        if (pass) {
                            toClear[idx] = true;
                            changed = true;
                        }
                    }
                }
                for (int i = 0; i < img.length; i++) {
                    if (toClear[i]) {
                        img[i] = false;
                    }
                }
            }
            if (!changed) {
                break;
            }
        }
        return img;
    }

    private static GeodesicResult geodesicFarthest(
            final boolean[] skeleton, final int width, final int height, final int startIdx) {
        final int total = width * height;
        final double[] dist = new double[total];
        final int[] prev = new int[total];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        Arrays.fill(prev, -1);
        dist[startIdx] = 0.0;
        final PriorityQueue<QueueNode> pq = new PriorityQueue<>(Comparator.comparingDouble(QueueNode::distance));
        pq.add(new QueueNode(startIdx, 0.0));
        int farthest = startIdx;
        double maxDist = 0.0;
        while (!pq.isEmpty()) {
            final QueueNode node = pq.poll();
            final int u = node.index();
            final double du = node.distance();
            if (du > dist[u] + EPS) {
                continue;
            }
            if (du > maxDist) {
                maxDist = du;
                farthest = u;
            }
            final int ux = u % width;
            final int uy = u / width;
            for (int d = 0; d < EIGHT_NEIGHBORS; d++) {
                final int nx = ux + DX8[d];
                final int ny = uy + DY8[d];
                if (nx < 0 || ny < 0 || nx >= width || ny >= height) {
                    continue;
                }
                final int v = ny * width + nx;
                if (!skeleton[v]) {
                    continue;
                }
                final double step = (DX8[d] == 0 || DY8[d] == 0) ? 1.0 : DIAGONAL_STEP;
                final double cand = du + step;
                if (cand + EPS < dist[v]) {
                    dist[v] = cand;
                    prev[v] = u;
                    pq.add(new QueueNode(v, cand));
                }
            }
        }
        final List<Integer> path = new ArrayList<>();
        for (int cur = farthest; cur >= 0; cur = prev[cur]) {
            path.add(cur);
        }
        Collections.reverse(path);
        return new GeodesicResult(farthest, path);
    }

    private record QueueNode(int index, double distance) {}

    private static List<Point2> pcaSpineFallback(final boolean[] mask, final int width, final int height) {
        double sumX = 0.0;
        double sumY = 0.0;
        int count = 0;
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                if (mask[row + x]) {
                    count++;
                    sumX += x + HALF;
                    sumY += y + HALF;
                }
            }
        }
        final double cx = count > 0 ? sumX / count : width * HALF;
        final double cy = count > 0 ? sumY / count : height * HALF;
        double covXX = 0.0;
        double covXY = 0.0;
        double covYY = 0.0;
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                if (mask[row + x]) {
                    final double dx = (x + HALF) - cx;
                    final double dy = (y + HALF) - cy;
                    covXX += dx * dx;
                    covXY += dx * dy;
                    covYY += dy * dy;
                }
            }
        }
        final double angle = HALF * Math.atan2(2.0 * covXY, covXX - covYY);
        final double ux = Math.cos(angle);
        final double uy = Math.sin(angle);
        double minProj = Double.POSITIVE_INFINITY;
        double maxProj = Double.NEGATIVE_INFINITY;
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                if (mask[row + x]) {
                    final double proj = ((x + HALF) - cx) * ux + ((y + HALF) - cy) * uy;
                    minProj = Math.min(minProj, proj);
                    maxProj = Math.max(maxProj, proj);
                }
            }
        }
        final Point2 a =
                new Point2((float) clamp(cx + minProj * ux, 0.0, width), (float) clamp(cy + minProj * uy, 0.0, height));
        final Point2 m = new Point2((float) cx, (float) cy);
        final Point2 b =
                new Point2((float) clamp(cx + maxProj * ux, 0.0, width), (float) clamp(cy + maxProj * uy, 0.0, height));
        return List.of(a, m, b);
    }

    private static List<Point2> smoothPolyline(final List<Point2> pts, final int passes) {
        final int n = pts.size();
        if (n <= 2 || passes <= 0) {
            return pts;
        }
        final double[] x = new double[n];
        final double[] y = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = pts.get(i).x();
            y[i] = pts.get(i).y();
        }
        smoothCoordinatesInPlace(x, y, passes);
        final List<Point2> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(new Point2((float) x[i], (float) y[i]));
        }
        return out;
    }

    private static void smoothCoordinatesInPlace(final double[] x, final double[] y, final int passes) {
        final int n = x.length;
        if (n <= 2 || passes <= 0) {
            return;
        }
        final double[] nextX = new double[n];
        final double[] nextY = new double[n];
        for (int pass = 0; pass < passes; pass++) {
            nextX[0] = x[0];
            nextY[0] = y[0];
            nextX[n - 1] = x[n - 1];
            nextY[n - 1] = y[n - 1];
            for (int i = 1; i < n - 1; i++) {
                final double avgX = (x[i - 1] + x[i + 1]) * HALF;
                final double avgY = (y[i - 1] + y[i + 1]) * HALF;
                nextX[i] = x[i] + SMOOTH_ALPHA * (avgX - x[i]);
                nextY[i] = y[i] + SMOOTH_ALPHA * (avgY - y[i]);
            }
            System.arraycopy(nextX, 0, x, 0, n);
            System.arraycopy(nextY, 0, y, 0, n);
        }
    }

    private static List<Point2> extendEndsToBoundary(
            final List<Point2> spine, final double[] sdf, final int width, final int height, final double margin) {
        final int n = spine.size();
        if (n < 2) {
            return spine;
        }
        final int span = Math.max(1, Math.min(8, n / 4));
        final Point2 startAnchor = spine.get(0);
        final Point2 startRef = spine.get(span);
        final double[] startDir = normalize(startAnchor.x() - startRef.x(), startAnchor.y() - startRef.y());
        final Point2 extendedStart = marchToExit(startAnchor, startDir[0], startDir[1], sdf, width, height, margin);

        final Point2 endAnchor = spine.get(n - 1);
        final Point2 endRef = spine.get(n - 1 - span);
        final double[] endDir = normalize(endAnchor.x() - endRef.x(), endAnchor.y() - endRef.y());
        final Point2 extendedEnd = marchToExit(endAnchor, endDir[0], endDir[1], sdf, width, height, margin);

        final List<Point2> out = new ArrayList<>(n + 2);
        if (ContourTracer.distance(extendedStart, startAnchor) > 0.25) {
            out.add(extendedStart);
        }
        out.addAll(spine);
        if (ContourTracer.distance(extendedEnd, endAnchor) > 0.25) {
            out.add(extendedEnd);
        }
        return out;
    }

    private static Point2 marchToExit(
            final Point2 origin,
            final double dx,
            final double dy,
            final double[] sdf,
            final int width,
            final int height,
            final double margin) {
        final double maxDist = Math.hypot(width, height) * HALF;
        double exitDist = 0.0;
        for (double d = RAY_STEP_PX; d <= maxDist; d += RAY_STEP_PX) {
            final double px = origin.x() + d * dx;
            final double py = origin.y() + d * dy;
            if (px < 0.0 || py < 0.0 || px > width || py > height) {
                break;
            }
            if (DistanceField.sampleBilinear(sdf, width, height, px, py) <= margin) {
                exitDist = d;
            } else {
                break;
            }
        }
        final double total = exitDist + END_CAP_EXTRA_PX;
        return new Point2((float) clamp(origin.x() + total * dx, 0.0, width), (float)
                clamp(origin.y() + total * dy, 0.0, height));
    }

    private static List<Point2> resampleByArcLength(final List<Point2> polyline, final int count) {
        final int n = polyline.size();
        final double[] cumulative = new double[n];
        for (int i = 1; i < n; i++) {
            cumulative[i] = cumulative[i - 1] + ContourTracer.distance(polyline.get(i - 1), polyline.get(i));
        }
        final double total = cumulative[n - 1];
        if (total <= EPS) {
            return polyline;
        }
        final List<Point2> out = new ArrayList<>(count);
        int seg = 0;
        for (int k = 0; k < count; k++) {
            final double target = total * k / (count - 1);
            while (seg + 1 < n - 1 && cumulative[seg + 1] < target) {
                seg++;
            }
            final double segLen = cumulative[seg + 1] - cumulative[seg];
            final double t = segLen > EPS ? clamp((target - cumulative[seg]) / segLen, 0.0, 1.0) : 0.0;
            final Point2 a = polyline.get(seg);
            final Point2 b = polyline.get(seg + 1);
            out.add(new Point2((float) (a.x() + (b.x() - a.x()) * t), (float) (a.y() + (b.y() - a.y()) * t)));
        }
        return out;
    }

    private static void computeFrames(
            final double[] sx,
            final double[] sy,
            final double[] tx,
            final double[] ty,
            final double[] nx,
            final double[] ny) {
        final int n = sx.length;
        for (int i = 0; i < n; i++) {
            final double dx;
            final double dy;
            if (i == 0) {
                dx = sx[1] - sx[0];
                dy = sy[1] - sy[0];
            } else if (i == n - 1) {
                dx = sx[n - 1] - sx[n - 2];
                dy = sy[n - 1] - sy[n - 2];
            } else {
                dx = sx[i + 1] - sx[i - 1];
                dy = sy[i + 1] - sy[i - 1];
            }
            final double[] unit = normalize(dx, dy);
            tx[i] = unit[0];
            ty[i] = unit[1];
            nx[i] = -unit[1];
            ny[i] = unit[0];
        }
    }

    private static double measureLateralWidth(
            final double[] sdf,
            final int width,
            final int height,
            final double ox,
            final double oy,
            final double dirX,
            final double dirY,
            final double margin,
            final double maxReach) {
        double prevR = 0.0;
        double prevVal = DistanceField.sampleBilinear(sdf, width, height, ox, oy) - margin;
        double exitR = 0.0;
        boolean insideSeen = prevVal <= 0.0;
        for (double r = RAY_STEP_PX; r <= maxReach; r += RAY_STEP_PX) {
            final double px = ox + r * dirX;
            final double py = oy + r * dirY;
            final double val = DistanceField.sampleBilinear(sdf, width, height, px, py) - margin;
            if (val <= 0.0) {
                insideSeen = true;
                exitR = r;
            } else if (insideSeen) {
                final double denom = val - prevVal;
                final double frac = denom > EPS ? (-prevVal) / denom : 0.0;
                exitR = prevR + clamp(frac, 0.0, 1.0) * (r - prevR);
                break;
            } else if (r > 6.0) {
                break;
            }
            prevR = r;
            prevVal = val;
        }
        return exitR;
    }

    private static void expandWidthsToCoverRawMask(
            final boolean[] rawMask,
            final int width,
            final int height,
            final double[] sx,
            final double[] sy,
            final double[] nx,
            final double[] ny,
            final double[] halfWidth,
            final double margin,
            final double medianW) {
        final int stations = sx.length;
        final double maxAllowed =
                Math.max(medianW * MAX_WIDTH_EXPANSION_MULTIPLIER, margin + MAX_WIDTH_EXPANSION_SLACK_PX);
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                if (!rawMask[row + x]) {
                    continue;
                }
                final double px = x + HALF;
                final double py = y + HALF;
                int bestSeg = 0;
                double bestT = 0.0;
                double bestDistSq = Double.POSITIVE_INFINITY;
                for (int i = 0; i < stations - 1; i++) {
                    final double dx = sx[i + 1] - sx[i];
                    final double dy = sy[i + 1] - sy[i];
                    final double lenSq = dx * dx + dy * dy;
                    final double t =
                            lenSq > EPS ? clamp(((px - sx[i]) * dx + (py - sy[i]) * dy) / lenSq, 0.0, 1.0) : 0.0;
                    final double projX = sx[i] + t * dx;
                    final double projY = sy[i] + t * dy;
                    final double dSq = (px - projX) * (px - projX) + (py - projY) * (py - projY);
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        bestSeg = i;
                        bestT = t;
                    }
                }
                final int nearest = bestT >= HALF ? bestSeg + 1 : bestSeg;
                final double lateral = Math.abs((px - sx[nearest]) * nx[nearest] + (py - sy[nearest]) * ny[nearest]);
                final double required = Math.min(maxAllowed, lateral + margin + RAW_MASK_COVERAGE_SLACK_PX);
                if (required > halfWidth[nearest]) {
                    halfWidth[nearest] = required;
                }
            }
        }
    }

    private static void relaxNormalsToPreventFolds(
            final double[] sx, final double[] sy, final double[] nx, final double[] ny, final double[] halfWidth) {
        final int n = sx.length;
        for (int pass = 0; pass < NORMAL_RELAXATION_PASSES; pass++) {
            boolean adjusted = false;
            for (int i = 0; i < n - 1; i++) {
                final double[] chordT = normalize(sx[i + 1] - sx[i], sy[i + 1] - sy[i]);
                final double chordNx = -chordT[1];
                final double chordNy = chordT[0];
                for (final double side : new double[] {-1.0, 1.0}) {
                    final double ax = sx[i] + side * halfWidth[i] * nx[i];
                    final double ay = sy[i] + side * halfWidth[i] * ny[i];
                    final double bx = sx[i + 1] + side * halfWidth[i + 1] * nx[i + 1];
                    final double by = sy[i + 1] + side * halfWidth[i + 1] * ny[i + 1];
                    final double advance = (bx - ax) * chordT[0] + (by - ay) * chordT[1];
                    if (advance < MIN_CROSS_ADVANCE_PX) {
                        final double[] nA = normalize(
                                nx[i] + NORMAL_BLEND * (chordNx - nx[i]), ny[i] + NORMAL_BLEND * (chordNy - ny[i]));
                        final double[] nB = normalize(
                                nx[i + 1] + NORMAL_BLEND * (chordNx - nx[i + 1]),
                                ny[i + 1] + NORMAL_BLEND * (chordNy - ny[i + 1]));
                        nx[i] = nA[0];
                        ny[i] = nA[1];
                        nx[i + 1] = nB[0];
                        ny[i + 1] = nB[1];
                        adjusted = true;
                    }
                }
            }
            if (!adjusted) {
                break;
            }
        }
    }

    private static double polylineLength(final List<Point2> pts) {
        double sum = 0.0;
        for (int i = 1; i < pts.size(); i++) {
            sum += ContourTracer.distance(pts.get(i - 1), pts.get(i));
        }
        return sum;
    }

    private static double median(final double[] values) {
        final double[] sorted = values.clone();
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }

    private static double[] normalize(final double dx, final double dy) {
        final double len = Math.hypot(dx, dy);
        if (len <= EPS) {
            return new double[] {1.0, 0.0};
        }
        return new double[] {dx / len, dy / len};
    }

    private static double clamp(final double value, final double min, final double max) {
        return Math.max(min, Math.min(max, value));
    }

    private record GeodesicResult(int farthestNode, List<Integer> path) {}
}
