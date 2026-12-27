package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure read-only evaluator that checks whether direct child ArtMeshes and child Deformers stay
 * within a parent Warp Deformer's evaluated canvas-space frame at the current pose.
 *
 * <p>Uses {@link WarpDeformer#evaluationSnapshot()}, {@link Drawable#evaluationSnapshot()}, and
 * {@link RotationDeformer#evaluationSnapshot()} without invoking any UI dialog or mutating model
 * or selection state.</p>
 */
@CubismEditor(from = "5.0.00")
public final class DeformerContainmentValidator {

    /** Default maximum number of retained violation details per parent Warp Deformer. */
    public static final int DEFAULT_MAX_VIOLATIONS = 200;

    /** Default maximum recommended deformer parent nesting depth before flagging an issue. */
    public static final int DEFAULT_MAX_HIERARCHY_DEPTH = 16;

    private static final double BOUNDARY_EPSILON = 1e-4;

    private DeformerContainmentValidator() {}

    /**
     * Runs full headless deformer validation across {@code model}, combining Warp Deformer
     * parent-child containment checks with deformer hierarchy and warp-grid integrity checks.
     *
     * @param model the active Cubism model
     * @return immutable deformer validation report
     */
    public static DeformerValidationReport validateDeformers(final CubismModel model) {
        return validateDeformers(model, DEFAULT_MAX_VIOLATIONS);
    }

    /**
     * Runs full headless deformer validation across {@code model} with a per-deformer containment
     * violation cap.
     *
     * @param model the active Cubism model
     * @param maxViolationsPerDeformer maximum retained containment violation entries per parent Warp Deformer
     * @return immutable deformer validation report
     */
    public static DeformerValidationReport validateDeformers(
            final CubismModel model, final int maxViolationsPerDeformer) {
        Objects.requireNonNull(model, "model");
        requirePositiveMaxViolations(maxViolationsPerDeformer);

        final List<Deformer> allDeformers = model.deformers().all();
        final java.util.Map<DeformerId, Deformer> byId = new java.util.LinkedHashMap<>(allDeformers.size());
        for (final Deformer deformer : allDeformers) {
            byId.put(deformer.id(), deformer);
        }

        final List<DeformerHierarchyIssue> hierarchyIssues = new ArrayList<>();
        for (final Deformer deformer : allDeformers) {
            final DeformerId id = deformer.id();
            checkHierarchy(id, byId, hierarchyIssues);
            if (deformer instanceof WarpDeformer warp) {
                checkWarpGrid(warp, hierarchyIssues);
            }
        }

        final List<WarpDeformer> warps = model.warpDeformers().all();
        final List<DeformerContainmentReport> containmentReports = new ArrayList<>(warps.size());
        for (final WarpDeformer warp : warps) {
            final WarpEvaluationSnapshot snap = readWarpSnapshot(warp);
            if (snap == null || !hasValidWarpGrid(snap)) {
                continue;
            }
            containmentReports.add(validateWarp(model, warp, maxViolationsPerDeformer));
        }

        return new DeformerValidationReport(
                allDeformers.size(), List.copyOf(containmentReports), List.copyOf(hierarchyIssues));
    }

    private static void checkHierarchy(
            final DeformerId startId,
            final java.util.Map<DeformerId, Deformer> byId,
            final List<DeformerHierarchyIssue> issues) {
        final java.util.Set<DeformerId> visited = new java.util.HashSet<>();
        visited.add(startId);
        Deformer current = byId.get(startId);
        int depth = 0;
        while (current != null) {
            final Optional<DeformerId> parentOpt = readParentDeformerId(current);
            if (parentOpt.isEmpty()) {
                return;
            }
            final DeformerId parentId = parentOpt.get();
            if (!visited.add(parentId)) {
                issues.add(new DeformerHierarchyIssue(
                        DeformerHierarchyIssue.IssueKind.PARENT_CYCLE,
                        startId,
                        Optional.of(parentId),
                        "Deformer parent chain contains a cycle involving " + parentId.value()));
                return;
            }
            final Deformer parent = byId.get(parentId);
            if (parent == null) {
                issues.add(new DeformerHierarchyIssue(
                        DeformerHierarchyIssue.IssueKind.MISSING_PARENT,
                        startId,
                        Optional.of(parentId),
                        "Deformer references missing parent deformer " + parentId.value()));
                return;
            }
            depth++;
            if (depth > DEFAULT_MAX_HIERARCHY_DEPTH) {
                issues.add(new DeformerHierarchyIssue(
                        DeformerHierarchyIssue.IssueKind.EXCESSIVE_DEPTH,
                        startId,
                        Optional.of(parentId),
                        "Deformer hierarchy depth exceeds " + DEFAULT_MAX_HIERARCHY_DEPTH));
                return;
            }
            current = parent;
        }
    }

    private static void checkWarpGrid(final WarpDeformer warp, final List<DeformerHierarchyIssue> issues) {
        final WarpEvaluationSnapshot snap = readWarpSnapshot(warp);
        if (snap == null) {
            return;
        }
        if (!hasValidWarpGrid(snap)) {
            issues.add(new DeformerHierarchyIssue(
                    DeformerHierarchyIssue.IssueKind.INVALID_WARP_GRID,
                    warp.id(),
                    Optional.empty(),
                    "Warp Deformer has invalid grid dimensions or non-finite control points"));
        }
    }

    private static boolean hasValidWarpGrid(final WarpEvaluationSnapshot snap) {
        if (snap.rows() < 1 || snap.columns() < 1) {
            return false;
        }
        final int expected = (snap.rows() + 1) * (snap.columns() + 1);
        final List<Point2> points = snap.canvasControlPoints();
        if (points.size() < expected) {
            return false;
        }
        for (final Point2 p : points) {
            if (!Double.isFinite(p.x()) || !Double.isFinite(p.y())) {
                return false;
            }
        }
        return true;
    }

    private static WarpEvaluationSnapshot readWarpSnapshot(final WarpDeformer warp) {
        try {
            return warp.evaluationSnapshot();
        } catch (final UnsupportedOperationException unsupported) {
            return null;
        }
    }

    private static Optional<DeformerId> readParentDeformerId(final Deformer deformer) {
        try {
            final Optional<DeformerId> parent = deformer.parentDeformerId();
            return parent == null ? Optional.empty() : parent;
        } catch (final UnsupportedOperationException unsupported) {
            return Optional.empty();
        }
    }

    /**
     * Evaluates containment for every Warp Deformer in {@code model}.
     *
     * @param model the active Cubism model
     * @return one containment report per Warp Deformer in host order
     */
    public static List<DeformerContainmentReport> validateAll(final CubismModel model) {
        return validateAll(model, DEFAULT_MAX_VIOLATIONS);
    }

    /**
     * Evaluates containment for every Warp Deformer in {@code model} with a per-deformer violation cap.
     *
     * @param model the active Cubism model
     * @param maxViolationsPerDeformer maximum retained violation entries per parent Warp Deformer
     * @return one containment report per Warp Deformer in host order
     */
    public static List<DeformerContainmentReport> validateAll(
            final CubismModel model, final int maxViolationsPerDeformer) {
        Objects.requireNonNull(model, "model");
        requirePositiveMaxViolations(maxViolationsPerDeformer);
        final List<WarpDeformer> warps = model.warpDeformers().all();
        final List<DeformerContainmentReport> reports = new ArrayList<>(warps.size());
        for (final WarpDeformer warp : warps) {
            reports.add(validateWarp(model, warp, maxViolationsPerDeformer));
        }
        return List.copyOf(reports);
    }

    /**
     * Evaluates containment for direct children of {@code parentWarp} in {@code model}.
     *
     * @param model the active Cubism model
     * @param parentWarp the parent Warp Deformer to check
     * @return the containment report for {@code parentWarp}
     */
    public static DeformerContainmentReport validateWarp(final CubismModel model, final WarpDeformer parentWarp) {
        return validateWarp(model, parentWarp, DEFAULT_MAX_VIOLATIONS);
    }

    /**
     * Evaluates containment for direct children of {@code parentWarp} in {@code model}.
     *
     * @param model the active Cubism model
     * @param parentWarp the parent Warp Deformer to check
     * @param maxViolations maximum retained violation entries in the report
     * @return the containment report for {@code parentWarp}
     */
    public static DeformerContainmentReport validateWarp(
            final CubismModel model, final WarpDeformer parentWarp, final int maxViolations) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(parentWarp, "parentWarp");
        requirePositiveMaxViolations(maxViolations);

        final WarpEvaluationSnapshot parentSnap = parentWarp.evaluationSnapshot();
        final DeformerId parentId = parentSnap.deformerId();
        final WarpFrame frame = WarpFrame.from(parentSnap);

        int checkedChildren = 0;
        int checkedVertices = 0;
        int outOfBoundsCount = 0;
        final List<DeformerContainmentViolation> violations = new ArrayList<>();

        for (final Drawable drawable : model.drawables().all()) {
            if (!isDirectChild(drawable.parentDeformerId(), parentId)) {
                continue;
            }
            final ArtMeshEvaluationSnapshot eval = drawable.evaluationSnapshot();
            if (eval.calculatedForm().isEmpty()) {
                continue;
            }
            checkedChildren++;
            final List<Point2> positions = eval.calculatedForm().get().positions();
            checkedVertices += positions.size();
            outOfBoundsCount += checkPoints(
                    frame, parentId, "art_mesh", drawable.id().value(), positions, violations, maxViolations);
        }

        for (final Deformer child : model.deformers().all()) {
            if (child.id().equals(parentId) || !isDirectChild(child.parentDeformerId(), parentId)) {
                continue;
            }
            if (child instanceof WarpDeformer childWarp) {
                final WarpEvaluationSnapshot childEval = childWarp.evaluationSnapshot();
                checkedChildren++;
                final List<Point2> points = childEval.canvasControlPoints();
                checkedVertices += points.size();
                outOfBoundsCount += checkPoints(
                        frame, parentId, "warp_deformer", childWarp.id().value(), points, violations, maxViolations);
            } else if (child instanceof RotationDeformer childRotation) {
                final RotationEvaluationSnapshot childEval = childRotation.evaluationSnapshot();
                checkedChildren++;
                final Point2 origin = childEval.calculatedForm().origin();
                checkedVertices++;
                outOfBoundsCount += checkPoints(
                        frame,
                        parentId,
                        "rotation_deformer",
                        childRotation.id().value(),
                        List.of(origin),
                        violations,
                        maxViolations);
            }
        }

        return new DeformerContainmentReport(
                parentId, checkedChildren, checkedVertices, outOfBoundsCount, List.copyOf(violations));
    }

    /**
     * Evaluates containment of a single child point list against an already-captured parent
     * {@link WarpEvaluationSnapshot}.
     *
     * @param parentSnapshot the evaluated parent Warp Deformer snapshot
     * @param childKind the child object kind ({@code "art_mesh"}, {@code "warp_deformer"}, or {@code "rotation_deformer"})
     * @param childId the child object ID text
     * @param evaluatedPoints the evaluated canvas-space points of the child
     * @param maxViolations maximum retained violation entries
     * @return the containment report for that single child
     */
    public static DeformerContainmentReport validateChildPoints(
            final WarpEvaluationSnapshot parentSnapshot,
            final String childKind,
            final String childId,
            final List<Point2> evaluatedPoints,
            final int maxViolations) {
        Objects.requireNonNull(parentSnapshot, "parentSnapshot");
        ModelContracts.requireText(childKind, "childKind");
        ModelContracts.requireText(childId, "childId");
        Objects.requireNonNull(evaluatedPoints, "evaluatedPoints");
        requirePositiveMaxViolations(maxViolations);

        final WarpFrame frame = WarpFrame.from(parentSnapshot);
        final List<DeformerContainmentViolation> violations = new ArrayList<>();
        final int outOfBounds = checkPoints(
                frame, parentSnapshot.deformerId(), childKind, childId, evaluatedPoints, violations, maxViolations);
        return new DeformerContainmentReport(
                parentSnapshot.deformerId(), 1, evaluatedPoints.size(), outOfBounds, List.copyOf(violations));
    }

    private static int checkPoints(
            final WarpFrame frame,
            final DeformerId parentId,
            final String childKind,
            final String childId,
            final List<Point2> points,
            final List<DeformerContainmentViolation> violations,
            final int maxViolations) {
        int out = 0;
        for (int i = 0; i < points.size(); i++) {
            final Point2 p = points.get(i);
            if (!frame.contains(p.x(), p.y())) {
                out++;
                if (violations.size() < maxViolations) {
                    final double dist = frame.distanceToBoundary(p.x(), p.y());
                    violations.add(new DeformerContainmentViolation(parentId, childKind, childId, i, p, dist));
                }
            }
        }
        return out;
    }

    private static boolean isDirectChild(final Optional<DeformerId> parentDeformerId, final DeformerId targetParent) {
        return parentDeformerId.isPresent() && parentDeformerId.get().equals(targetParent);
    }

    private static void requirePositiveMaxViolations(final int maxViolations) {
        if (maxViolations < 1) {
            throw new IllegalArgumentException("maxViolations must be positive");
        }
    }

    private static final class WarpFrame {
        private final int rows;
        private final int cols;
        private final List<Point2> pts;
        private final List<Point2> perimeter;
        private final double minX;
        private final double minY;
        private final double maxX;
        private final double maxY;

        private WarpFrame(
                final int rows,
                final int cols,
                final List<Point2> pts,
                final List<Point2> perimeter,
                final double minX,
                final double minY,
                final double maxX,
                final double maxY) {
            this.rows = rows;
            this.cols = cols;
            this.pts = pts;
            this.perimeter = perimeter;
            this.minX = minX;
            this.minY = minY;
            this.maxX = maxX;
            this.maxY = maxY;
        }

        static WarpFrame from(final WarpEvaluationSnapshot snap) {
            final int rows = snap.rows();
            final int cols = snap.columns();
            final List<Point2> pts = snap.canvasControlPoints();
            double minX = Double.POSITIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            for (final Point2 p : pts) {
                minX = Math.min(minX, p.x());
                minY = Math.min(minY, p.y());
                maxX = Math.max(maxX, p.x());
                maxY = Math.max(maxY, p.y());
            }
            final int stride = cols + 1;
            final List<Point2> perimeter = new ArrayList<>(2 * (rows + cols));
            // Top edge: row 0, col 0..cols
            for (int c = 0; c <= cols; c++) {
                perimeter.add(pts.get(c));
            }
            // Right edge: row 1..rows, col cols
            for (int r = 1; r <= rows; r++) {
                perimeter.add(pts.get(r * stride + cols));
            }
            // Bottom edge: row rows, col cols-1..0
            for (int c = cols - 1; c >= 0; c--) {
                perimeter.add(pts.get(rows * stride + c));
            }
            // Left edge: row rows-1..1, col 0
            for (int r = rows - 1; r >= 1; r--) {
                perimeter.add(pts.get(r * stride));
            }
            return new WarpFrame(rows, cols, pts, perimeter, minX, minY, maxX, maxY);
        }

        boolean contains(final double px, final double py) {
            if (px < minX - BOUNDARY_EPSILON
                    || px > maxX + BOUNDARY_EPSILON
                    || py < minY - BOUNDARY_EPSILON
                    || py > maxY + BOUNDARY_EPSILON) {
                return false;
            }
            final int stride = cols + 1;
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    final Point2 p00 = pts.get(r * stride + c);
                    final Point2 p10 = pts.get(r * stride + c + 1);
                    final Point2 p01 = pts.get((r + 1) * stride + c);
                    final Point2 p11 = pts.get((r + 1) * stride + c + 1);
                    if (pointInTriangle(px, py, p00, p10, p11) || pointInTriangle(px, py, p00, p11, p01)) {
                        return true;
                    }
                }
            }
            return pointInPolygon(px, py, perimeter) || distanceToBoundary(px, py) <= BOUNDARY_EPSILON;
        }

        double distanceToBoundary(final double px, final double py) {
            double best = Double.POSITIVE_INFINITY;
            final int n = perimeter.size();
            for (int i = 0; i < n; i++) {
                final Point2 a = perimeter.get(i);
                final Point2 b = perimeter.get((i + 1) % n);
                best = Math.min(best, distanceToSegment(px, py, a.x(), a.y(), b.x(), b.y()));
            }
            return Double.isFinite(best) ? best : 0.0;
        }

        private static boolean pointInTriangle(
                final double px, final double py, final Point2 a, final Point2 b, final Point2 c) {
            final double d1 = cross(px, py, a.x(), a.y(), b.x(), b.y());
            final double d2 = cross(px, py, b.x(), b.y(), c.x(), c.y());
            final double d3 = cross(px, py, c.x(), c.y(), a.x(), a.y());
            final double area = Math.abs(cross(a.x(), a.y(), b.x(), b.y(), c.x(), c.y()));
            final double tol = BOUNDARY_EPSILON * Math.max(1.0, area);
            final boolean hasNeg = (d1 < -tol) || (d2 < -tol) || (d3 < -tol);
            final boolean hasPos = (d1 > tol) || (d2 > tol) || (d3 > tol);
            return !(hasNeg && hasPos);
        }

        private static double cross(
                final double x1, final double y1, final double x2, final double y2, final double x3, final double y3) {
            return (x1 - x3) * (y2 - y3) - (x2 - x3) * (y1 - y3);
        }

        private static boolean pointInPolygon(final double px, final double py, final List<Point2> poly) {
            boolean inside = false;
            final int n = poly.size();
            for (int i = 0, j = n - 1; i < n; j = i++) {
                final double xi = poly.get(i).x();
                final double yi = poly.get(i).y();
                final double xj = poly.get(j).x();
                final double yj = poly.get(j).y();
                final boolean intersect = ((yi > py) != (yj > py)) && (px < (xj - xi) * (py - yi) / (yj - yi) + xi);
                if (intersect) {
                    inside = !inside;
                }
            }
            return inside;
        }

        private static double distanceToSegment(
                final double px, final double py, final double ax, final double ay, final double bx, final double by) {
            final double dx = bx - ax;
            final double dy = by - ay;
            final double lenSq = dx * dx + dy * dy;
            if (lenSq <= 0.0) {
                return Math.hypot(px - ax, py - ay);
            }
            final double t = Math.max(0.0, Math.min(1.0, ((px - ax) * dx + (py - ay) * dy) / lenSq));
            final double projX = ax + t * dx;
            final double projY = ay + t * dy;
            return Math.hypot(px - projX, py - projY);
        }
    }
}
