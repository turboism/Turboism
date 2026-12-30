package dev.turboism.plugin.declarativemesh.solver;

import dev.turboism.plugin.declarativemesh.geometry.ContourTracer;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames.CroppedAlphaContext;
import dev.turboism.plugin.declarativemesh.geometry.DistanceField;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.ConcentricRadialSpec;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Generates star-shaped radial topology ({@code concentric_radial}) using polar ray envelopes.
 *
 * <p>Detects exterior peaks and concave valleys on the continuous signed distance level set
 * {@code sd <= outerMarginPx}, constructs a strictly alternating outer boundary polygon, places
 * homothetic inner rings and petal mid-ridge sites that never cross concave valley chords, and
 * triangulates via constrained Delaunay with strict domain-ring clipping.
 */
public final class PolarRadialSolver {

    private static final double TWO_PI = Math.PI * 2.0;
    private static final double FULL_CIRCLE_DEG = 360.0;
    private static final double RAY_STEP_PX = 0.25;
    private static final double SUB_RAY_SAMPLES = 5.0;
    private static final double MIN_CENTER_DEPTH_PX = 1.5;
    private static final double MIN_PROMINENCE_PX = 2.0;
    private static final double RAW_PIXEL_SAFETY_MARGIN_PX = 0.35;
    private static final double MIN_VERTEX_SPACING_PX = 1.75;
    private static final double HUB_VALLEY_SAFETY_FACTOR = 0.86;
    private static final double MAX_RING_TO_OUTER_CLEARANCE_PX = 1.25;
    private static final double MIN_CENTER_RING_RADIUS_PX = 2.0;
    private static final double MIN_HUB_RING_SPACING_PX = 2.2;
    private static final int MIN_HUB_SAMPLES = 8;
    private static final int MAX_FLANK_SUBDIV_DEPTH = 4;
    private static final double MAX_FLANK_EDGE_RATIO = 0.35;
    private static final double HALF = 0.5;
    private static final double EPS = 1.0e-9;
    private static final int TRIANGLE_STRIDE = 3;

    private PolarRadialSolver() {}

    /** Raw pixel-space mesh output before pruning and Level 4 Cubism coordinate projection. */
    public record PixelMesh(
            List<Point2> cropLocalVertices, List<Integer> triangleIndices, int outerBoundaryEdgeCount) {}

    /**
     * Solves {@code concentric_radial} topology in crop-local pixel space.
     *
     * @param context cropped alpha mask and four-level coordinate frames
     * @param recipe validated declarative recipe
     * @return triangulated crop-local pixel mesh
     */
    public static PixelMesh solve(final CroppedAlphaContext context, final DeclarativeMeshRecipe recipe) {
        final ConcentricRadialSpec spec = recipe.concentricRadial();
        final int w = context.width();
        final int h = context.height();
        final boolean[] primary = ContourTracer.largestComponent(context.alphaMask(), w, h);
        final double[] interiorEdt = DistanceField.distanceToFalse(primary, w, h);
        final double[] sdf = DistanceField.signedDistance(primary, w, h);

        final Point2 pivot = resolvePivot(context, primary, interiorEdt, spec);
        final double cx = pivot.x();
        final double cy = pivot.y();

        final int rayCount = spec.raySamples();
        final double margin = recipe.outerMarginPx();
        final double[] outerRadii = new double[rayCount];
        final double[] rawRadii = new double[rayCount];
        for (int k = 0; k < rayCount; k++) {
            final double theta = TWO_PI * k / rayCount;
            outerRadii[k] = tracePolarRadius(sdf, w, h, cx, cy, theta, margin);
            rawRadii[k] = tracePolarRadius(sdf, w, h, cx, cy, theta, 0.0);
        }

        final List<Integer> peaks = detectPeaks(outerRadii, spec.peakProminence(), spec.minPeakSeparationDeg());
        final List<OuterSample> outerSamples =
                buildOuterBoundary(sdf, w, h, cx, cy, margin, outerRadii, rawRadii, peaks, spec);

        final List<Point2> vertices = new ArrayList<>();
        final int outerStart = 0;
        final int outerCount = outerSamples.size();
        final int[] outerRingIndices = new int[outerCount];
        final List<Point2> outerPolygon = new ArrayList<>(outerCount);
        for (int i = 0; i < outerCount; i++) {
            final OuterSample sample = outerSamples.get(i);
            final Point2 pt = clampedPoint(
                    cx + sample.radius * Math.cos(sample.theta), cy + sample.radius * Math.sin(sample.theta), w, h);
            vertices.add(pt);
            outerPolygon.add(pt);
            outerRingIndices[i] = outerStart + i;
        }

        final List<int[]> constraints = new ArrayList<>(outerCount * 2);
        for (int i = 0; i < outerCount; i++) {
            constraints.add(new int[] {outerRingIndices[i], outerRingIndices[(i + 1) % outerCount]});
        }

        final int centerIdx;
        if (spec.includeCenterVertex() && ContourTracer.pointInPolygon(outerPolygon, cx, cy)) {
            centerIdx = vertices.size();
            vertices.add(clampedPoint(cx, cy, w, h));
        } else {
            centerIdx = -1;
        }

        double minValleyRadius = Double.POSITIVE_INFINITY;
        for (final OuterSample sample : outerSamples) {
            minValleyRadius = Math.min(minValleyRadius, sample.radius);
        }
        final double safeHubCap = Math.max(MIN_CENTER_RING_RADIUS_PX, minValleyRadius * HUB_VALLEY_SAFETY_FACTOR);

        // Place homothetic concentric inner rings without exceeding budget or crossing concave valley chords.
        final List<Integer> prevPeakRingIndices = new ArrayList<>();
        final boolean hasPeaks = peaks.size() >= 3;
        final List<Integer> peakSamplePositions = new ArrayList<>();
        for (int i = 0; i < outerCount; i++) {
            if (outerSamples.get(i).kind == SampleKind.PEAK) {
                peakSamplePositions.add(i);
                prevPeakRingIndices.add(centerIdx);
            }
        }

        for (final double rho : spec.ringRatios()) {
            if (vertices.size() >= recipe.maxVertices()) {
                break;
            }
            final double estimatedRingRadius = rho * minValleyRadius;
            final double estimatedChord = TWO_PI * estimatedRingRadius / Math.max(1, outerCount);
            if (hasPeaks && estimatedChord < MIN_HUB_RING_SPACING_PX && estimatedRingRadius < safeHubCap) {
                // Near the center of a high-petal flower, sample a clean uniform hub ring inside the inscribed valley
                // disk.
                final double hubR = Math.min(rho * minValleyRadius, safeHubCap);
                if (hubR >= MIN_CENTER_RING_RADIUS_PX) {
                    final int hubCount = Math.max(MIN_HUB_SAMPLES, Math.min(outerCount, (int)
                            Math.floor(TWO_PI * hubR / Math.max(MIN_HUB_RING_SPACING_PX, 3.0))));
                    for (int hIdx = 0; hIdx < hubCount && vertices.size() < recipe.maxVertices(); hIdx++) {
                        final double theta = TWO_PI * hIdx / hubCount;
                        final Point2 candidate =
                                clampedPoint(cx + hubR * Math.cos(theta), cy + hubR * Math.sin(theta), w, h);
                        if (isValidInteriorSite(candidate, outerPolygon, vertices, MIN_VERTEX_SPACING_PX)) {
                            vertices.add(candidate);
                        }
                    }
                }
                continue;
            }

            // Place homothetic ring sites along outer sample rays (peaks, valleys, and flanks) to keep every edge
            // inside the star polygon.
            for (int i = 0; i < outerCount && vertices.size() < recipe.maxVertices(); i++) {
                final OuterSample sample = outerSamples.get(i);
                // On high-petal shapes, prioritize peaks and valleys on inner rings to prevent crowding on flanks.
                if (hasPeaks && sample.kind == SampleKind.FLANK && rho < 0.72) {
                    continue;
                }
                final double targetR = Math.min(sample.radius * rho, sample.radius - MAX_RING_TO_OUTER_CLEARANCE_PX);
                if (targetR < MIN_CENTER_RING_RADIUS_PX) {
                    continue;
                }
                final Point2 candidate = clampedPoint(
                        cx + targetR * Math.cos(sample.theta), cy + targetR * Math.sin(sample.theta), w, h);
                if (isValidInteriorSite(candidate, outerPolygon, vertices, MIN_VERTEX_SPACING_PX)) {
                    final int newIdx = vertices.size();
                    vertices.add(candidate);
                    if (hasPeaks && sample.kind == SampleKind.PEAK) {
                        final int peakPos = peakSamplePositions.indexOf(i);
                        if (peakPos >= 0) {
                            final int prevIdx = prevPeakRingIndices.get(peakPos);
                            if (prevIdx >= 0 && segmentStrictlyInside(vertices.get(prevIdx), candidate, outerPolygon)) {
                                constraints.add(new int[] {prevIdx, newIdx});
                            }
                            prevPeakRingIndices.set(peakPos, newIdx);
                        }
                    }
                }
            }
        }

        // Connect the outermost petal mid-ridge site to each outer peak tip so petal spines stay aligned.
        if (hasPeaks) {
            for (int p = 0; p < peakSamplePositions.size(); p++) {
                final int outerPeakIdx = outerRingIndices[peakSamplePositions.get(p)];
                final int innerRidgeIdx = prevPeakRingIndices.get(p);
                if (innerRidgeIdx >= 0
                        && innerRidgeIdx != centerIdx
                        && segmentStrictlyInside(
                                vertices.get(innerRidgeIdx), vertices.get(outerPeakIdx), outerPolygon)) {
                    constraints.add(new int[] {innerRidgeIdx, outerPeakIdx});
                }
            }
        }

        final List<int[]> safeConstraints = ContourTracer.sanitizeNonCrossingConstraints(vertices, constraints);
        final ConstrainedDelaunay.Result triangulated = ConstrainedDelaunay.triangulate(
                vertices,
                safeConstraints,
                (x, y) -> ContourTracer.pointInOrOnPolygon(outerPolygon, x, y),
                List.of(outerRingIndices));

        final List<Integer> clippedTriangles =
                filterStrictlyInsidePolygon(triangulated.points(), triangulated.triangleIndices(), outerPolygon);
        if (clippedTriangles.isEmpty()) {
            throw new IllegalStateException("Concentric radial triangulation produced no valid triangles");
        }
        return new PixelMesh(triangulated.points(), clippedTriangles, outerCount);
    }

    private static List<Integer> filterStrictlyInsidePolygon(
            final List<Point2> points, final List<Integer> triangleIndices, final List<Point2> outerPolygon) {
        final List<Integer> kept = new ArrayList<>(triangleIndices.size());
        for (int i = 0; i + 2 < triangleIndices.size(); i += TRIANGLE_STRIDE) {
            final int a = triangleIndices.get(i);
            final int b = triangleIndices.get(i + 1);
            final int c = triangleIndices.get(i + 2);
            final Point2 pa = points.get(a);
            final Point2 pb = points.get(b);
            final Point2 pc = points.get(c);
            final double gx = (pa.x() + pb.x() + pc.x()) / 3.0;
            final double gy = (pa.y() + pb.y() + pc.y()) / 3.0;
            if (!ContourTracer.pointInOrOnPolygon(outerPolygon, gx, gy)) {
                continue;
            }
            // Reject any triangle whose interior crosses outside a concave valley notch.
            if (!midpointInsideOrOn(pa, pb, outerPolygon)
                    || !midpointInsideOrOn(pb, pc, outerPolygon)
                    || !midpointInsideOrOn(pc, pa, outerPolygon)) {
                continue;
            }
            kept.add(a);
            kept.add(b);
            kept.add(c);
        }
        return kept;
    }

    private static boolean midpointInsideOrOn(final Point2 a, final Point2 b, final List<Point2> polygon) {
        return ContourTracer.pointInOrOnPolygon(polygon, (a.x() + b.x()) * HALF, (a.y() + b.y()) * HALF);
    }

    private static boolean segmentStrictlyInside(final Point2 a, final Point2 b, final List<Point2> outerPolygon) {
        final double mx = (a.x() + b.x()) * HALF;
        final double my = (a.y() + b.y()) * HALF;
        if (!ContourTracer.pointInPolygon(outerPolygon, mx, my)) {
            return false;
        }
        final int n = outerPolygon.size();
        for (int i = 0; i < n; i++) {
            final Point2 p = outerPolygon.get(i);
            final Point2 q = outerPolygon.get((i + 1) % n);
            if (ContourTracer.segmentsProperlyIntersect(a, b, p, q)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isValidInteriorSite(
            final Point2 candidate,
            final List<Point2> outerPolygon,
            final List<Point2> existing,
            final double minDist) {
        if (!ContourTracer.pointInPolygon(outerPolygon, candidate.x(), candidate.y())) {
            return false;
        }
        if (ContourTracer.distanceToPolygon(outerPolygon, candidate.x(), candidate.y())
                < MAX_RING_TO_OUTER_CLEARANCE_PX * 0.75) {
            return false;
        }
        final double minDistSq = minDist * minDist;
        for (final Point2 other : existing) {
            final double dx = other.x() - candidate.x();
            final double dy = other.y() - candidate.y();
            if (dx * dx + dy * dy < minDistSq) {
                return false;
            }
        }
        return true;
    }

    private static Point2 resolvePivot(
            final CroppedAlphaContext context,
            final boolean[] primary,
            final double[] interiorEdt,
            final ConcentricRadialSpec spec) {
        final int w = context.width();
        final int h = context.height();
        if (spec.pivot() != null) {
            final Point2 requested = context.frames()
                    .cropUvToCropLocal(spec.pivot().u(), spec.pivot().v());
            final int ix = Math.max(0, Math.min(w - 1, (int) Math.floor(requested.x())));
            final int iy = Math.max(0, Math.min(h - 1, (int) Math.floor(requested.y())));
            if (interiorEdt[iy * w + ix] >= MIN_CENTER_DEPTH_PX) {
                return requested;
            }
        }
        double sumX = 0.0;
        double sumY = 0.0;
        int count = 0;
        double bestDepth = -1.0;
        double poleX = w * HALF;
        double poleY = h * HALF;
        for (int y = 0; y < h; y++) {
            final int row = y * w;
            for (int x = 0; x < w; x++) {
                if (primary[row + x]) {
                    count++;
                    sumX += x + HALF;
                    sumY += y + HALF;
                    if (interiorEdt[row + x] > bestDepth) {
                        bestDepth = interiorEdt[row + x];
                        poleX = x + HALF;
                        poleY = y + HALF;
                    }
                }
            }
        }
        final double cx = count > 0 ? sumX / count : w * HALF;
        final double cy = count > 0 ? sumY / count : h * HALF;
        final int icx = Math.max(0, Math.min(w - 1, (int) Math.floor(cx)));
        final int icy = Math.max(0, Math.min(h - 1, (int) Math.floor(cy)));
        if (interiorEdt[icy * w + icx] >= MIN_CENTER_DEPTH_PX) {
            return new Point2((float) cx, (float) cy);
        }
        return new Point2((float) poleX, (float) poleY);
    }

    private static double tracePolarRadius(
            final double[] sdf,
            final int width,
            final int height,
            final double cx,
            final double cy,
            final double theta,
            final double levelOffset) {
        final double dx = Math.cos(theta);
        final double dy = Math.sin(theta);
        final double maxR = Math.hypot(width, height);
        double prevR = 0.0;
        double prevVal = DistanceField.sampleBilinear(sdf, width, height, cx, cy) - levelOffset;
        double exitR = 0.0;
        boolean insideSeen = prevVal <= 0.0;
        for (double r = RAY_STEP_PX; r <= maxR; r += RAY_STEP_PX) {
            final double x = cx + r * dx;
            final double y = cy + r * dy;
            final double val = DistanceField.sampleBilinear(sdf, width, height, x, y) - levelOffset;
            if (val <= 0.0) {
                insideSeen = true;
                exitR = r;
            } else if (insideSeen) {
                final double denom = val - prevVal;
                final double frac = denom > EPS ? (-prevVal) / denom : 0.0;
                exitR = prevR + Math.max(0.0, Math.min(1.0, frac)) * (r - prevR);
                break;
            }
            prevR = r;
            prevVal = val;
        }
        return Math.max(1.0, exitR);
    }

    private static List<Integer> detectPeaks(
            final double[] radii, final double prominenceRatio, final double minSeparationDeg) {
        final int n = radii.length;
        final double[] smooth = new double[n];
        double sum = 0.0;
        for (int i = 0; i < n; i++) {
            smooth[i] = (radii[(i - 1 + n) % n] + 2.0 * radii[i] + radii[(i + 1) % n]) * 0.25;
            sum += smooth[i];
        }
        final double meanR = sum / n;
        final double minProm = Math.max(MIN_PROMINENCE_PX, meanR * prominenceRatio);
        final int minSepRays = Math.max(2, (int) Math.round(minSeparationDeg * n / FULL_CIRCLE_DEG));

        final List<Integer> rawPeaks = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            final double prev = smooth[(i - 1 + n) % n];
            final double cur = smooth[i];
            final double next = smooth[(i + 1) % n];
            if (cur >= prev && cur > next) {
                final double leftMin = walkLocalMin(smooth, i, -1, n / 4);
                final double rightMin = walkLocalMin(smooth, i, 1, n / 4);
                final double prominence = cur - Math.max(leftMin, rightMin);
                if (prominence >= minProm) {
                    rawPeaks.add(i);
                }
            }
        }
        if (rawPeaks.size() <= 1) {
            return rawPeaks;
        }
        rawPeaks.sort((a, b) -> Double.compare(radii[b], radii[a]));
        final List<Integer> selected = new ArrayList<>();
        for (final int idx : rawPeaks) {
            boolean clash = false;
            for (final int existing : selected) {
                final int d = Math.abs(idx - existing);
                if (Math.min(d, n - d) < minSepRays) {
                    clash = true;
                    break;
                }
            }
            if (!clash) {
                selected.add(idx);
            }
        }
        Collections.sort(selected);
        return selected;
    }

    private static double walkLocalMin(final double[] values, final int start, final int dir, final int maxSteps) {
        final int n = values.length;
        final double peak = values[start];
        double minVal = peak;
        for (int step = 1; step <= maxSteps; step++) {
            final int idx = (start + dir * step + n) % n;
            final double v = values[idx];
            if (v < minVal) {
                minVal = v;
            }
            if (v > peak) {
                break;
            }
        }
        return minVal;
    }

    private static List<OuterSample> buildOuterBoundary(
            final double[] sdf,
            final int width,
            final int height,
            final double cx,
            final double cy,
            final double margin,
            final double[] outerRadii,
            final double[] rawRadii,
            final List<Integer> peaks,
            final ConcentricRadialSpec spec) {
        final int n = outerRadii.length;
        if (peaks.size() < 3) {
            // Smooth circular / elliptical silhouette (iris, pupil, gem): sample uniformly with outward coverage check.
            final int count = spec.angularSegments();
            final List<OuterSample> samples = new ArrayList<>(count);
            final double step = TWO_PI / count;
            for (int i = 0; i < count; i++) {
                final double theta = i * step;
                final double r =
                        tracePolarRadius(sdf, width, height, cx, cy, theta, margin) + RAW_PIXEL_SAFETY_MARGIN_PX;
                samples.add(new OuterSample(theta, r, SampleKind.FLANK));
            }
            return samples;
        }

        // Strict alternating Peak -> Valley -> Peak outer closure for multi-petal / serrated silhouettes.
        final List<Integer> anchorRays = new ArrayList<>(peaks.size() * 2);
        final List<SampleKind> anchorKinds = new ArrayList<>(peaks.size() * 2);
        for (int p = 0; p < peaks.size(); p++) {
            final int peakRay = peaks.get(p);
            final int nextPeakRay = peaks.get((p + 1) % peaks.size());
            final int span = (nextPeakRay - peakRay + n) % n;
            int valleyRay = (peakRay + Math.max(1, span / 2)) % n;
            double bestValleyR = Double.POSITIVE_INFINITY;
            for (int step = 1; step < span; step++) {
                final int idx = (peakRay + step) % n;
                if (outerRadii[idx] < bestValleyR) {
                    bestValleyR = outerRadii[idx];
                    valleyRay = idx;
                }
            }
            anchorRays.add(peakRay);
            anchorKinds.add(SampleKind.PEAK);
            anchorRays.add(valleyRay);
            anchorKinds.add(SampleKind.VALLEY);
        }

        final List<OuterSample> refinedAnchors = new ArrayList<>(anchorRays.size());
        final double dTheta = TWO_PI / n;
        for (int i = 0; i < anchorRays.size(); i++) {
            final int ray = anchorRays.get(i);
            final SampleKind kind = anchorKinds.get(i);
            final double baseTheta = TWO_PI * ray / n;
            double bestTheta = baseTheta;
            double bestR = outerRadii[ray];
            if (kind == SampleKind.PEAK) {
                for (int s = -(int) SUB_RAY_SAMPLES; s <= (int) SUB_RAY_SAMPLES; s++) {
                    final double candidateTheta = baseTheta + (s / SUB_RAY_SAMPLES) * dTheta;
                    final double candidateR = tracePolarRadius(sdf, width, height, cx, cy, candidateTheta, margin);
                    if (candidateR > bestR) {
                        bestR = candidateR;
                        bestTheta = candidateTheta;
                    }
                }
                bestR += RAW_PIXEL_SAFETY_MARGIN_PX;
            } else {
                for (int s = -(int) SUB_RAY_SAMPLES; s <= (int) SUB_RAY_SAMPLES; s++) {
                    final double candidateTheta = baseTheta + (s / SUB_RAY_SAMPLES) * dTheta;
                    final double candidateR = tracePolarRadius(sdf, width, height, cx, cy, candidateTheta, margin);
                    if (candidateR < bestR) {
                        bestR = candidateR;
                        bestTheta = candidateTheta;
                    }
                }
            }
            refinedAnchors.add(new OuterSample(normalizeAngle(bestTheta), bestR, kind));
        }

        final List<OuterSample> result = new ArrayList<>(refinedAnchors.size() * 2);
        final int anchorCount = refinedAnchors.size();
        for (int i = 0; i < anchorCount; i++) {
            final int rayA = anchorRays.get(i);
            final int rayB = anchorRays.get((i + 1) % anchorCount);
            final OuterSample sampleA = refinedAnchors.get(i);
            final OuterSample sampleB = refinedAnchors.get((i + 1) % anchorCount);
            result.add(sampleA);
            subdivideFlankIfNeeded(
                    outerRadii, rawRadii, rayA, rayB, sampleA, sampleB, spec.flankTolerancePx(), 0, result);
        }
        return result;
    }

    /**
     * Subdivides a peak-to-valley flank whenever the straight chord dips into raw artwork or
     * exceeds {@code flankTolerancePx} deviation from the measured radial contour.
     */
    private static void subdivideFlankIfNeeded(
            final double[] outerRadii,
            final double[] rawRadii,
            final int rayA,
            final int rayB,
            final OuterSample a,
            final OuterSample b,
            final double flankTolerancePx,
            final int depth,
            final List<OuterSample> out) {
        if (depth >= MAX_FLANK_SUBDIV_DEPTH) {
            return;
        }
        final int n = outerRadii.length;
        final int span = (rayB - rayA + n) % n;
        if (span <= 2) {
            return;
        }
        final double ax = a.radius * Math.cos(a.theta);
        final double ay = a.radius * Math.sin(a.theta);
        final double bx = b.radius * Math.cos(b.theta);
        final double by = b.radius * Math.sin(b.theta);
        final double chordLen = Math.hypot(bx - ax, by - ay);
        if (chordLen < MIN_VERTEX_SPACING_PX * 2.0) {
            return;
        }

        int bestRay = -1;
        double worstViolation = 0.0;
        boolean rawClipped = false;
        for (int step = 1; step < span; step++) {
            final int ray = (rayA + step) % n;
            final double theta = TWO_PI * ray / n;
            final double chordR = rayChordIntersectionRadius(ax, ay, bx, by, theta);
            if (!(chordR > 0.0)) {
                continue;
            }
            final double rawExcursion = (rawRadii[ray] + RAW_PIXEL_SAFETY_MARGIN_PX) - chordR;
            final double outerDeviation = Math.abs(outerRadii[ray] - chordR);
            final double score = rawExcursion > 0.0 ? rawExcursion + flankTolerancePx : outerDeviation;
            if (rawExcursion > 0.0) {
                rawClipped = true;
            }
            if (score > worstViolation) {
                worstViolation = score;
                bestRay = ray;
            }
        }
        final double maxSpanEdge = Math.max(a.radius, b.radius) * MAX_FLANK_EDGE_RATIO;
        final boolean shouldSplit =
                bestRay >= 0 && (rawClipped || worstViolation > flankTolerancePx || chordLen > maxSpanEdge);
        if (!shouldSplit) {
            return;
        }
        final double midTheta = TWO_PI * bestRay / n;
        final double midRadius = Math.max(outerRadii[bestRay], rawRadii[bestRay] + RAW_PIXEL_SAFETY_MARGIN_PX);
        final OuterSample mid = new OuterSample(midTheta, midRadius, SampleKind.FLANK);
        subdivideFlankIfNeeded(outerRadii, rawRadii, rayA, bestRay, a, mid, flankTolerancePx, depth + 1, out);
        out.add(mid);
        subdivideFlankIfNeeded(outerRadii, rawRadii, bestRay, rayB, mid, b, flankTolerancePx, depth + 1, out);
    }

    private static double rayChordIntersectionRadius(
            final double ax, final double ay, final double bx, final double by, final double theta) {
        final double rx = Math.cos(theta);
        final double ry = Math.sin(theta);
        final double sx = bx - ax;
        final double sy = by - ay;
        final double denom = rx * sy - ry * sx;
        if (Math.abs(denom) < EPS) {
            return -1.0;
        }
        final double t = (ax * sy - ay * sx) / denom;
        final double u = (ax * ry - ay * rx) / denom;
        return (t > 0.0 && u >= -EPS && u <= 1.0 + EPS) ? t : -1.0;
    }

    private static double normalizeAngle(final double theta) {
        double a = theta % TWO_PI;
        if (a < 0.0) {
            a += TWO_PI;
        }
        return a;
    }

    private static Point2 clampedPoint(final double x, final double y, final int width, final int height) {
        return new Point2((float) Math.max(0.0, Math.min(width, x)), (float) Math.max(0.0, Math.min(height, y)));
    }

    private enum SampleKind {
        PEAK,
        VALLEY,
        FLANK
    }

    private record OuterSample(double theta, double radius, SampleKind kind) {}
}
