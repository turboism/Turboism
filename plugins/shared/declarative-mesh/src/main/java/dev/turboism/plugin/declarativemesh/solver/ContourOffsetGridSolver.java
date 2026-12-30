package dev.turboism.plugin.declarativemesh.solver;

import dev.turboism.plugin.declarativemesh.geometry.ContourTracer;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames.CroppedAlphaContext;
import dev.turboism.plugin.declarativemesh.geometry.DistanceField;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.ContourOffsetGridSpec;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates contour-aligned buffer rings and relaxed Poisson interior topology
 * ({@code contour_offset_grid}) for skirts, sleeves, and irregular concave garment sheets.
 */
public final class ContourOffsetGridSolver {

    private static final double AUTO_BOUNDARY_RATIO = 0.085;
    private static final double AUTO_SPACING_MIN_PX = 6.0;
    private static final double AUTO_SPACING_MAX_PX = 44.0;
    private static final double AUTO_INTERIOR_FACTOR = 1.12;
    private static final double MIN_ISLAND_AREA_PX = 16.0;
    private static final double SIMPLIFY_MARGIN_CAP_FACTOR = 0.65;
    private static final double MIN_SIMPLIFY_FLOOR_PX = 0.5;
    private static final double MIN_BOUNDARY_EDGE_RATIO = 0.35;
    private static final double INSET_STEP_FACTOR = 0.85;
    private static final double INTERIOR_CLEARANCE_FACTOR = 0.58;
    private static final double POISSON_MIN_DIST_FACTOR = 0.85;
    private static final double HEX_ROW_FACTOR = Math.sqrt(3.0) * 0.5;
    private static final double RELAXATION_DAMPING = 0.45;
    private static final double HALF = 0.5;
    private static final double THIRD = 1.0 / 3.0;
    private static final int TRIANGLE_STRIDE = 3;
    private static final long HASH_MULT_X = 73856093L;
    private static final long HASH_MULT_Y = 19349663L;
    private static final long HASH_MIX = 0x9E3779B97F4A7C15L;
    private static final double HASH_NORM = 1.0 / 65536.0;
    private static final int HASH_MASK = 0xFFFF;
    private static final double JITTER_AMPLITUDE = 0.16;

    private ContourOffsetGridSolver() {}

    /**
     * Solves {@code contour_offset_grid} topology in crop-local pixel space.
     *
     * @param context cropped alpha mask and four-level coordinate frames
     * @param recipe validated declarative recipe
     * @return triangulated crop-local pixel mesh
     */
    public static PolarRadialSolver.PixelMesh solve(
            final CroppedAlphaContext context, final DeclarativeMeshRecipe recipe) {
        return solveWithField(
                context, recipe.contourOffsetGrid(), recipe.outerMarginPx(), recipe.maxVertices(), null, List.of());
    }

    /**
     * Shared contour-offset + inset-ring + relaxed-Poisson pipeline supporting optional spatial
     * sizing fields and constrained interior anchor polylines for {@link FeatureAnchoredPatchSolver}.
     */
    static PolarRadialSolver.PixelMesh solveWithField(
            final CroppedAlphaContext context,
            final ContourOffsetGridSpec spec,
            final double outerMarginPx,
            final int maxVertices,
            final ContourTracer.SpacingFunction sizingField,
            final List<List<Point2>> anchorPolylines) {
        final int w = context.width();
        final int h = context.height();
        final boolean[] rawMask = context.alphaMask();
        final boolean[] dilated = DistanceField.dilate(rawMask, w, h, outerMarginPx);
        final double span = Math.max(
                context.frames().tightAlphaRect().width(),
                context.frames().tightAlphaRect().height());
        final double baseBoundarySpacing = spec.boundarySpacingPx() != null
                ? spec.boundarySpacingPx()
                : clamp(span * AUTO_BOUNDARY_RATIO, AUTO_SPACING_MIN_PX, AUTO_SPACING_MAX_PX);
        final double baseInteriorSpacing = spec.interiorSpacingPx() != null
                ? spec.interiorSpacingPx()
                : baseBoundarySpacing * AUTO_INTERIOR_FACTOR;

        // Keep Douglas-Peucker simplification strictly within the anti-clipping margin so raw pixels stay covered.
        final double safeSimplify = outerMarginPx > 0.0
                ? Math.min(
                        spec.simplifyTolerancePx(),
                        Math.max(MIN_SIMPLIFY_FLOOR_PX, outerMarginPx * SIMPLIFY_MARGIN_CAP_FACTOR))
                : spec.simplifyTolerancePx();
        final List<ContourTracer.TracedRing> traced =
                ContourTracer.traceMaskRings(dilated, w, h, safeSimplify, MIN_ISLAND_AREA_PX);
        if (traced.isEmpty()) {
            throw new IllegalStateException("Alpha mask produced no valid contour rings");
        }

        final List<Point2> vertices = new ArrayList<>();
        final List<int[]> constraints = new ArrayList<>();
        final List<int[]> domainRings = new ArrayList<>();
        final List<List<Point2>> outerPolygons = new ArrayList<>();
        final List<List<Point2>> holePolygons = new ArrayList<>();
        int boundaryEdgeCount = 0;
        final double minBoundaryEdge = Math.max(2.0, baseBoundarySpacing * MIN_BOUNDARY_EDGE_RATIO);

        for (final ContourTracer.TracedRing ring : traced) {
            final List<Point2> resampled = sizingField != null
                    ? ContourTracer.resampleClosedRingAdaptive(
                            ring.points(), sizingField, Math.max(2.0, minBoundaryEdge * HALF))
                    : ContourTracer.resampleClosedRing(ring.points(), baseBoundarySpacing, minBoundaryEdge);
            if (resampled.size() < 3 || vertices.size() + resampled.size() > maxVertices) {
                if (outerPolygons.isEmpty() && !ring.hole()) {
                    throw new IllegalStateException("Outer boundary exceeds max_vertices budget");
                }
                continue;
            }
            final int start = vertices.size();
            final int[] ringIdx = new int[resampled.size()];
            for (int i = 0; i < resampled.size(); i++) {
                vertices.add(resampled.get(i));
                ringIdx[i] = start + i;
            }
            for (int i = 0; i < ringIdx.length; i++) {
                constraints.add(new int[] {ringIdx[i], ringIdx[(i + 1) % ringIdx.length]});
            }
            boundaryEdgeCount += ringIdx.length;
            domainRings.add(ringIdx);
            if (ring.hole()) {
                holePolygons.add(resampled);
            } else {
                outerPolygons.add(resampled);
            }
        }
        if (outerPolygons.isEmpty()) {
            throw new IllegalStateException("No outer contour ring remained after filtering");
        }

        // Add optional constrained interior anchor polylines (used by feature_anchored_patch).
        for (final List<Point2> polyline : anchorPolylines) {
            addInteriorAnchorPolyline(
                    polyline,
                    outerPolygons,
                    holePolygons,
                    vertices,
                    constraints,
                    sizingField != null ? sizingField : (x, y) -> baseInteriorSpacing,
                    Math.max(2.0, baseInteriorSpacing * 0.25),
                    maxVertices);
        }
        final int pinnedCount = vertices.size();

        // Generate inward buffer rings via EDT iso-contours.
        final double[] interiorEdt = DistanceField.distanceToFalse(dilated, w, h);
        final double insetStep = Math.max(3.0, baseInteriorSpacing * INSET_STEP_FACTOR);
        for (int ringIndex = 1; ringIndex <= spec.insetRings() && vertices.size() < maxVertices; ringIndex++) {
            final double depthThreshold = ringIndex * insetStep;
            final boolean[] eroded = new boolean[w * h];
            boolean any = false;
            for (int i = 0; i < eroded.length; i++) {
                if (interiorEdt[i] >= depthThreshold) {
                    eroded[i] = true;
                    any = true;
                }
            }
            if (!any) {
                break;
            }
            final List<ContourTracer.TracedRing> insetRings =
                    ContourTracer.traceMaskRings(eroded, w, h, Math.max(1.0, safeSimplify), MIN_ISLAND_AREA_PX);
            for (final ContourTracer.TracedRing inset : insetRings) {
                final List<Point2> sampled = sizingField != null
                        ? ContourTracer.resampleClosedRingAdaptive(
                                inset.points(), sizingField, Math.max(2.0, baseInteriorSpacing * 0.25))
                        : ContourTracer.resampleClosedRing(
                                inset.points(), baseInteriorSpacing, baseInteriorSpacing * 0.45);
                for (final Point2 p : sampled) {
                    if (vertices.size() >= maxVertices) {
                        break;
                    }
                    final double localH =
                            sizingField != null ? sizingField.targetSpacing(p.x(), p.y()) : baseInteriorSpacing;
                    if (insideDomain(p.x(), p.y(), outerPolygons, holePolygons)
                            && distanceToRings(p.x(), p.y(), outerPolygons, holePolygons)
                                    >= localH * INTERIOR_CLEARANCE_FACTOR * 0.8
                            && !tooCloseToExisting(p, vertices, localH * INTERIOR_CLEARANCE_FACTOR)) {
                        vertices.add(p);
                    }
                }
            }
        }

        // Fill remaining interior with deterministic stratified Poisson-disk sites.
        populatePoissonInterior(
                w, h, outerPolygons, holePolygons, vertices, baseInteriorSpacing, sizingField, maxVertices);

        final List<int[]> safeConstraints = ContourTracer.sanitizeNonCrossingConstraints(vertices, constraints);

        // Relax unpinned interior vertices toward incident triangle centroids to maximize minimum angles.
        List<Point2> relaxed = relaxInteriorVertices(
                vertices,
                pinnedCount,
                safeConstraints,
                domainRings,
                outerPolygons,
                holePolygons,
                spec.poissonRelaxationIterations());

        final ConstrainedDelaunay.Result triangulated = ConstrainedDelaunay.triangulate(
                relaxed, safeConstraints, (x, y) -> insideDomain(x, y, outerPolygons, holePolygons), domainRings);
        final List<Integer> filtered = filterTrianglesInsideDomain(
                triangulated.points(), triangulated.triangleIndices(), outerPolygons, holePolygons);
        if (filtered.isEmpty()) {
            throw new IllegalStateException("Contour offset grid triangulation produced no valid triangles");
        }
        return new PolarRadialSolver.PixelMesh(triangulated.points(), filtered, boundaryEdgeCount);
    }

    private static void addInteriorAnchorPolyline(
            final List<Point2> polyline,
            final List<List<Point2>> outerPolygons,
            final List<List<Point2>> holePolygons,
            final List<Point2> vertices,
            final List<int[]> constraints,
            final ContourTracer.SpacingFunction spacingFn,
            final double minSpacing,
            final int maxVertices) {
        if (polyline.size() < 2) {
            return;
        }
        final List<Point2> dense = new ArrayList<>();
        for (int i = 0; i < polyline.size() - 1; i++) {
            final Point2 a = polyline.get(i);
            final Point2 b = polyline.get(i + 1);
            if (i == 0) {
                dense.add(a);
            }
            final double len = ContourTracer.distance(a, b);
            final double localH =
                    Math.max(minSpacing, spacingFn.targetSpacing((a.x() + b.x()) * HALF, (a.y() + b.y()) * HALF));
            final int steps = Math.max(1, (int) Math.ceil(len / localH));
            for (int s = 1; s <= steps; s++) {
                final double t = (double) s / steps;
                dense.add(new Point2((float) (a.x() + (b.x() - a.x()) * t), (float) (a.y() + (b.y() - a.y()) * t)));
            }
        }
        int prevIdx = -1;
        for (final Point2 p : dense) {
            if (vertices.size() >= maxVertices) {
                break;
            }
            if (!insideDomain(p.x(), p.y(), outerPolygons, holePolygons)
                    || distanceToRings(p.x(), p.y(), outerPolygons, holePolygons) < minSpacing) {
                prevIdx = -1;
                continue;
            }
            final int existingNear = findNearestWithin(p, vertices, minSpacing * 0.75);
            final int curIdx;
            if (existingNear >= 0) {
                curIdx = existingNear;
            } else {
                curIdx = vertices.size();
                vertices.add(p);
            }
            if (prevIdx >= 0
                    && prevIdx != curIdx
                    && !crossesAnyRing(vertices.get(prevIdx), vertices.get(curIdx), outerPolygons, holePolygons)) {
                constraints.add(new int[] {prevIdx, curIdx});
            }
            prevIdx = curIdx;
        }
    }

    private static void populatePoissonInterior(
            final int width,
            final int height,
            final List<List<Point2>> outerPolygons,
            final List<List<Point2>> holePolygons,
            final List<Point2> vertices,
            final double baseSpacing,
            final ContourTracer.SpacingFunction sizingField,
            final int maxVertices) {
        double minStep = baseSpacing;
        if (sizingField != null) {
            for (int y = 0; y < height; y += Math.max(1, (int) Math.floor(baseSpacing * HALF))) {
                for (int x = 0; x < width; x += Math.max(1, (int) Math.floor(baseSpacing * HALF))) {
                    minStep = Math.min(minStep, sizingField.targetSpacing(x + HALF, y + HALF));
                }
            }
        }
        final double stepX = Math.max(3.0, minStep * POISSON_MIN_DIST_FACTOR);
        final double stepY = Math.max(3.0, stepX * HEX_ROW_FACTOR);
        int rowIndex = 0;
        for (double y = stepY * HALF; y < height && vertices.size() < maxVertices; y += stepY) {
            final double xShift = (rowIndex & 1) == 0 ? 0.0 : stepX * HALF;
            int colIndex = 0;
            for (double x = xShift + stepX * HALF; x < width && vertices.size() < maxVertices; x += stepX) {
                final double jx = (deterministicNoise(colIndex, rowIndex, 1) - HALF) * stepX * JITTER_AMPLITUDE;
                final double jy = (deterministicNoise(colIndex, rowIndex, 2) - HALF) * stepY * JITTER_AMPLITUDE;
                final double px = clamp(x + jx, 0.0, width);
                final double py = clamp(y + jy, 0.0, height);
                colIndex++;
                if (!insideDomain(px, py, outerPolygons, holePolygons)) {
                    continue;
                }
                final double localH = sizingField != null ? sizingField.targetSpacing(px, py) : baseSpacing;
                if (distanceToRings(px, py, outerPolygons, holePolygons) < localH * INTERIOR_CLEARANCE_FACTOR) {
                    continue;
                }
                final Point2 candidate = new Point2((float) px, (float) py);
                if (!tooCloseToExisting(candidate, vertices, localH * POISSON_MIN_DIST_FACTOR)) {
                    vertices.add(candidate);
                }
            }
            rowIndex++;
        }
    }

    private static List<Point2> relaxInteriorVertices(
            final List<Point2> initial,
            final int pinnedCount,
            final List<int[]> constraints,
            final List<int[]> domainRings,
            final List<List<Point2>> outerPolygons,
            final List<List<Point2>> holePolygons,
            final int iterations) {
        if (iterations <= 0 || initial.size() <= pinnedCount) {
            return initial;
        }
        final List<Point2> current = new ArrayList<>(initial);
        final int n = current.size();
        for (int iter = 0; iter < iterations; iter++) {
            final ConstrainedDelaunay.Result mesh = ConstrainedDelaunay.triangulate(
                    current, constraints, (x, y) -> insideDomain(x, y, outerPolygons, holePolygons), domainRings);
            final List<Integer> tris = mesh.triangleIndices();
            if (tris.isEmpty()) {
                break;
            }
            final double[] sumX = new double[n];
            final double[] sumY = new double[n];
            final double[] weightSum = new double[n];
            for (int i = 0; i + 2 < tris.size(); i += TRIANGLE_STRIDE) {
                final int a = tris.get(i);
                final int b = tris.get(i + 1);
                final int c = tris.get(i + 2);
                final Point2 pa = current.get(a);
                final Point2 pb = current.get(b);
                final Point2 pc = current.get(c);
                final double area = Math.abs(ContourTracer.cross(pa, pb, pc)) * HALF;
                if (area <= 1.0e-8) {
                    continue;
                }
                final double cx = (pa.x() + pb.x() + pc.x()) * THIRD;
                final double cy = (pa.y() + pb.y() + pc.y()) * THIRD;
                sumX[a] += cx * area;
                sumY[a] += cy * area;
                weightSum[a] += area;
                sumX[b] += cx * area;
                sumY[b] += cy * area;
                weightSum[b] += area;
                sumX[c] += cx * area;
                sumY[c] += cy * area;
                weightSum[c] += area;
            }
            for (int v = pinnedCount; v < n; v++) {
                if (weightSum[v] <= 1.0e-8) {
                    continue;
                }
                final Point2 orig = current.get(v);
                final double targetX = sumX[v] / weightSum[v];
                final double targetY = sumY[v] / weightSum[v];
                final double nextX = orig.x() + RELAXATION_DAMPING * (targetX - orig.x());
                final double nextY = orig.y() + RELAXATION_DAMPING * (targetY - orig.y());
                if (insideDomain(nextX, nextY, outerPolygons, holePolygons)
                        && distanceToRings(nextX, nextY, outerPolygons, holePolygons) >= 1.5) {
                    current.set(v, new Point2((float) nextX, (float) nextY));
                }
            }
        }
        return current;
    }

    private static List<Integer> filterTrianglesInsideDomain(
            final List<Point2> points,
            final List<Integer> indices,
            final List<List<Point2>> outerPolygons,
            final List<List<Point2>> holePolygons) {
        final List<Integer> out = new ArrayList<>(indices.size());
        for (int i = 0; i + 2 < indices.size(); i += TRIANGLE_STRIDE) {
            final int a = indices.get(i);
            final int b = indices.get(i + 1);
            final int c = indices.get(i + 2);
            final Point2 pa = points.get(a);
            final Point2 pb = points.get(b);
            final Point2 pc = points.get(c);
            final double cx = (pa.x() + pb.x() + pc.x()) * THIRD;
            final double cy = (pa.y() + pb.y() + pc.y()) * THIRD;
            if (!insideDomain(cx, cy, outerPolygons, holePolygons)) {
                continue;
            }
            out.add(a);
            out.add(b);
            out.add(c);
        }
        return out;
    }

    private static boolean insideDomain(
            final double x,
            final double y,
            final List<List<Point2>> outerPolygons,
            final List<List<Point2>> holePolygons) {
        boolean inOuter = false;
        for (final List<Point2> outer : outerPolygons) {
            if (ContourTracer.pointInOrOnPolygon(outer, x, y)) {
                inOuter = true;
                break;
            }
        }
        if (!inOuter) {
            return false;
        }
        for (final List<Point2> hole : holePolygons) {
            if (ContourTracer.pointInPolygon(hole, x, y)) {
                return false;
            }
        }
        return true;
    }

    private static double distanceToRings(
            final double x,
            final double y,
            final List<List<Point2>> outerPolygons,
            final List<List<Point2>> holePolygons) {
        double best = Double.POSITIVE_INFINITY;
        for (final List<Point2> outer : outerPolygons) {
            best = Math.min(best, ContourTracer.distanceToPolygon(outer, x, y));
        }
        for (final List<Point2> hole : holePolygons) {
            best = Math.min(best, ContourTracer.distanceToPolygon(hole, x, y));
        }
        return best;
    }

    private static boolean crossesAnyRing(
            final Point2 a,
            final Point2 b,
            final List<List<Point2>> outerPolygons,
            final List<List<Point2>> holePolygons) {
        for (final List<Point2> ring : outerPolygons) {
            if (crossesRing(a, b, ring)) {
                return true;
            }
        }
        for (final List<Point2> ring : holePolygons) {
            if (crossesRing(a, b, ring)) {
                return true;
            }
        }
        return false;
    }

    private static boolean crossesRing(final Point2 a, final Point2 b, final List<Point2> ring) {
        final int n = ring.size();
        for (int i = 0; i < n; i++) {
            if (ContourTracer.segmentsProperlyIntersect(a, b, ring.get(i), ring.get((i + 1) % n))) {
                return true;
            }
        }
        return false;
    }

    private static boolean tooCloseToExisting(
            final Point2 candidate, final List<Point2> existing, final double minDist) {
        final double minSq = minDist * minDist;
        for (final Point2 p : existing) {
            final double dx = p.x() - candidate.x();
            final double dy = p.y() - candidate.y();
            if (dx * dx + dy * dy < minSq) {
                return true;
            }
        }
        return false;
    }

    private static int findNearestWithin(final Point2 candidate, final List<Point2> existing, final double radius) {
        double bestSq = radius * radius;
        int best = -1;
        for (int i = 0; i < existing.size(); i++) {
            final Point2 p = existing.get(i);
            final double dx = p.x() - candidate.x();
            final double dy = p.y() - candidate.y();
            final double dSq = dx * dx + dy * dy;
            if (dSq < bestSq) {
                bestSq = dSq;
                best = i;
            }
        }
        return best;
    }

    private static double deterministicNoise(final int col, final int row, final int salt) {
        long h = col * HASH_MULT_X ^ row * HASH_MULT_Y ^ salt * HASH_MIX;
        h ^= (h >>> 33);
        h *= 0xFF51AFD7ED558CCDL;
        h ^= (h >>> 33);
        return (h & HASH_MASK) * HASH_NORM;
    }

    private static double clamp(final double value, final double min, final double max) {
        return Math.max(min, Math.min(max, value));
    }
}
