package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.sdk.cubism.textureatlas.TextureAtlasItemLayoutPolicy;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode;
import java.awt.BasicStroke;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Independent plan validator for polygon layouts, evaluated against freshly read
 * session state before any host write.
 *
 * <p>Checks, in order: plan/page dimension match, the issued scale contract
 * (automatic scale never exceeds 1; a fixed {@code requestedScale} must be met
 * exactly), every participating and every fixed-position item covered exactly
 * once, no placements for excluded items, rotation-mode compliance (quarter
 * steps unless {@code FREE}; a plan may declare the mode it was produced under
 * via the {@code rotationMode} diagnostic, bounded by the issued session mode),
 * issued-angle/scale locks, margin bounds, and
 * pairwise non-overlap of the transformed union of each item's rings
 * (built with {@link Area} so multi-region items and stitched rings validate
 * exactly). Fixed-position items must keep their issued transform.</p>
 */
final class TextureAtlasPolygonPlanValidator {

    private static final double TOLERANCE = 1e-4;
    private static final double BROAD_PHASE_EPSILON = 1e-6;

    private TextureAtlasPolygonPlanValidator() {}

    /** Violation reported in plan order; {@code message} is operator-facing. */
    record Violation(String code, String message) {}

    private static final class PlacedItem {
        final int planIndex;
        final int violationInsertIndex;
        final String id;
        final TextureAtlasPolygonPlacement placement;
        final List<double[][]> rings;
        final double broadMinX;
        final double broadMinY;
        final double broadMaxX;
        final double broadMaxY;
        int earliestConflictPlanIndex = Integer.MAX_VALUE;
        String earliestConflictId;
        private Area bufferedArea;
        private Rectangle2D bufferedBounds;

        PlacedItem(
                final int planIndex,
                final int violationInsertIndex,
                final String id,
                final TextureAtlasPolygonPlacement placement,
                final List<double[][]> rings,
                final double broadMinX,
                final double broadMinY,
                final double broadMaxX,
                final double broadMaxY) {
            this.planIndex = planIndex;
            this.violationInsertIndex = violationInsertIndex;
            this.id = id;
            this.placement = placement;
            this.rings = rings;
            this.broadMinX = broadMinX;
            this.broadMinY = broadMinY;
            this.broadMaxX = broadMaxX;
            this.broadMaxY = broadMaxY;
        }

        Area bufferedArea(final int padding, final BasicStroke[] sharedStroke) {
            if (bufferedArea == null) {
                final Area area = transformedArea(rings, placement);
                if (padding > 0) {
                    if (sharedStroke[0] == null) {
                        sharedStroke[0] = new BasicStroke(padding, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
                    }
                    area.add(new Area(sharedStroke[0].createStrokedShape(area)));
                }
                bufferedArea = area;
                bufferedBounds = area.getBounds2D();
            }
            return bufferedArea;
        }

        Rectangle2D bufferedBounds(final int padding, final BasicStroke[] sharedStroke) {
            bufferedArea(padding, sharedStroke);
            return bufferedBounds;
        }
    }

    static List<Violation> validate(
            final List<TextureAtlasPolygonItem> items,
            final TextureAtlasPolygonConstraints constraints,
            final TextureAtlasPolygonPlan plan) {
        return validate(items, constraints, plan, 0);
    }

    static List<Violation> validate(
            final List<TextureAtlasPolygonItem> items,
            final TextureAtlasPolygonConstraints constraints,
            final TextureAtlasPolygonPlan plan,
            final int padding) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(constraints, "constraints");
        Objects.requireNonNull(plan, "plan");
        final List<Violation> violations = new ArrayList<>();
        if (plan.pageWidth() != constraints.pageWidth() || plan.pageHeight() != constraints.pageHeight()) {
            violations.add(new Violation(
                    "page-mismatch",
                    "plan page " + plan.pageWidth() + "x" + plan.pageHeight()
                            + " does not match the issued page "
                            + constraints.pageWidth() + "x" + constraints.pageHeight()));
        }
        final double requested = constraints.requestedScale();
        if (requested > 0 && Math.abs(plan.scale() - requested) > 1e-12 * requested) {
            violations.add(new Violation(
                    "scale", "plan scale " + plan.scale() + " does not respect the requested scale " + requested));
        } else if (requested == 0 && plan.scale() > 1 + TOLERANCE) {
            violations.add(new Violation("scale", "automatic scale must not exceed 1, got " + plan.scale()));
        }
        final int margin = constraints.margin();
        // The issued session mode is the writable bound; a plan may declare the
        // caller-requested mode it was produced under, never wider than issued.
        final TextureAtlasRotationMode sessionMode = constraints.rotationMode();
        TextureAtlasRotationMode effectiveMode = sessionMode;
        final String declaredValue = plan.diagnostics().get("rotationMode");
        if (declaredValue != null) {
            final TextureAtlasRotationMode declared = parseRotationMode(declaredValue);
            if (declared == null) {
                violations.add(
                        new Violation("rotation-mode", "plan declares unknown rotationMode '" + declaredValue + "'"));
            } else if (declared.ordinal() > sessionMode.ordinal()) {
                violations.add(new Violation(
                        "rotation-mode", "plan rotationMode " + declared + " exceeds the issued mode " + sessionMode));
            } else {
                effectiveMode = declared;
            }
        }
        final Map<String, TextureAtlasPolygonItem> byId = new HashMap<>();
        for (final TextureAtlasPolygonItem item : items) {
            byId.put(item.textureId(), item);
        }
        final Set<String> placedIds = new HashSet<>();
        final List<PlacedItem> placedItems = new ArrayList<>(plan.placements().size());
        final double expand = padding > 0 ? padding * 0.5 + BROAD_PHASE_EPSILON : 0.0;
        for (final TextureAtlasPolygonPlacement placement : plan.placements()) {
            final TextureAtlasPolygonItem item = byId.get(placement.textureId());
            if (item == null) {
                violations.add(
                        new Violation("unknown-item", "placement for unknown textureId " + placement.textureId()));
                continue;
            }
            if (!placedIds.add(placement.textureId())) {
                violations.add(new Violation("duplicate-item", "duplicate placement for " + placement.textureId()));
                continue;
            }
            final TextureAtlasItemLayoutPolicy policy = item.policy();
            if (policy != null && !policy.participate() && !item.currentlyPlaced()) {
                violations.add(new Violation(
                        "excluded-item", "placement for excluded off-page item " + placement.textureId()));
                continue;
            }
            if (!Double.isFinite(placement.x())
                    || !Double.isFinite(placement.y())
                    || !Double.isFinite(placement.angleDeg())
                    || !(placement.scale() > 0)
                    || !Double.isFinite(placement.scale())) {
                violations.add(new Violation(
                        "invalid-placement",
                        "non-finite transform or non-positive scale for " + placement.textureId()));
                continue;
            }
            final double normalized = normalizeAngle(placement.angleDeg());
            final double issuedAngle = item.currentMatrix() == null ? 0 : item.currentAngleDeg();
            if (lockedAngle(item)) {
                if (Math.abs(normalizeAngle(normalized - issuedAngle)) > TOLERANCE) {
                    violations.add(new Violation(
                            "locked-angle",
                            "angle-locked item " + placement.textureId() + " rotated from " + issuedAngle + " to "
                                    + normalized));
                }
            } else if (effectiveMode == TextureAtlasRotationMode.NONE) {
                if (Math.abs(normalizeAngle(normalized - issuedAngle)) > TOLERANCE) {
                    violations.add(new Violation(
                            "rotation-mode",
                            "rotation NONE but " + placement.textureId() + " rotated to " + normalized));
                }
            } else if (effectiveMode == TextureAtlasRotationMode.QUARTER) {
                final double delta = normalizeAngle(normalized - issuedAngle);
                if (Math.abs(Math.IEEEremainder(delta, 90)) > TOLERANCE) {
                    violations.add(new Violation(
                            "rotation-mode",
                            "rotation QUARTER but " + placement.textureId() + " rotated to " + normalized));
                }
            }
            if (lockedScale(item) && Math.abs(placement.scale() - item.currentScale()) > TOLERANCE) {
                violations.add(new Violation(
                        "locked-scale",
                        "scale-locked item " + placement.textureId() + " rescaled from " + item.currentScale() + " to "
                                + placement.scale()));
            }
            if (lockedPosition(item)) {
                final double[] matrix = item.currentMatrix();
                if (matrix == null
                        || Math.abs(placement.x() - matrix[4]) > TOLERANCE
                        || Math.abs(placement.y() - matrix[5]) > TOLERANCE
                        || Math.abs(normalizeAngle(normalized - issuedAngle)) > TOLERANCE) {
                    violations.add(
                            new Violation("fixed-position", "fixed-position item " + placement.textureId() + " moved"));
                }
            }
            final List<double[][]> rings = item.outline().rings();
            final double rad = Math.toRadians(placement.angleDeg());
            final double scale = placement.scale();
            final double m00 = Math.cos(rad) * scale;
            final double m10 = Math.sin(rad) * scale;
            final double m01 = -m10;
            final double m11 = m00;
            final double tx = placement.x();
            final double ty = placement.y();
            double minX = Double.POSITIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            for (final double[][] ring : rings) {
                for (final double[] vertex : ring) {
                    final double px = m00 * vertex[0] + m01 * vertex[1] + tx;
                    final double py = m10 * vertex[0] + m11 * vertex[1] + ty;
                    if (px < minX) minX = px;
                    if (py < minY) minY = py;
                    if (px > maxX) maxX = px;
                    if (py > maxY) maxY = py;
                }
            }
            if (minX < margin - TOLERANCE
                    || minY < margin - TOLERANCE
                    || maxX > plan.pageWidth() - margin + TOLERANCE
                    || maxY > plan.pageHeight() - margin + TOLERANCE) {
                violations.add(new Violation("margin", "item " + placement.textureId() + " violates page margin"));
                continue;
            }
            placedItems.add(new PlacedItem(
                    placedItems.size(),
                    violations.size(),
                    placement.textureId(),
                    placement,
                    rings,
                    minX - expand,
                    minY - expand,
                    maxX + expand,
                    maxY + expand));
        }
        if (placedItems.size() > 1) {
            final List<PlacedItem> sweepOrder = new ArrayList<>(placedItems);
            sweepOrder.sort(
                    Comparator.comparingDouble((PlacedItem p) -> p.broadMinX).thenComparingInt(p -> p.planIndex));
            final List<PlacedItem> active = new ArrayList<>();
            final BasicStroke[] sharedStroke = new BasicStroke[1];
            boolean anyOverlap = false;
            for (final PlacedItem current : sweepOrder) {
                int write = 0;
                for (int i = 0; i < active.size(); i++) {
                    final PlacedItem candidate = active.get(i);
                    if (candidate.broadMaxX > current.broadMinX) {
                        active.set(write++, candidate);
                    }
                }
                while (active.size() > write) {
                    active.remove(active.size() - 1);
                }
                for (int i = 0; i < active.size(); i++) {
                    final PlacedItem other = active.get(i);
                    if (current.broadMaxY <= other.broadMinY || other.broadMaxY <= current.broadMinY) {
                        continue;
                    }
                    final PlacedItem earlier = current.planIndex < other.planIndex ? current : other;
                    final PlacedItem later = current.planIndex < other.planIndex ? other : current;
                    if (later.earliestConflictPlanIndex <= earlier.planIndex) {
                        continue;
                    }
                    final Rectangle2D earlierBounds = earlier.bufferedBounds(padding, sharedStroke);
                    final Rectangle2D laterBounds = later.bufferedBounds(padding, sharedStroke);
                    if (!laterBounds.intersects(earlierBounds)) {
                        continue;
                    }
                    final Area test = new Area(later.bufferedArea(padding, sharedStroke));
                    test.intersect(earlier.bufferedArea(padding, sharedStroke));
                    if (!test.isEmpty()
                            && test.getBounds2D().getWidth()
                                            * test.getBounds2D().getHeight()
                                    > TOLERANCE) {
                        later.earliestConflictPlanIndex = earlier.planIndex;
                        later.earliestConflictId = earlier.id;
                        anyOverlap = true;
                    }
                }
                active.add(current);
            }
            if (anyOverlap) {
                spliceOverlapViolations(violations, placedItems);
            }
        }
        final Set<String> overflowIds = new HashSet<>();
        for (final String overflowId : plan.overflowTextureIds()) {
            if (!byId.containsKey(overflowId)) {
                violations.add(new Violation("unknown-item", "overflow for unknown textureId " + overflowId));
            }
            if (!overflowIds.add(overflowId)) {
                violations.add(new Violation("duplicate-item", "duplicate overflow entry for " + overflowId));
            }
            if (placedIds.contains(overflowId)) {
                violations.add(new Violation("duplicate-item", overflowId + " is both placed and overflowed"));
            }
        }
        for (final TextureAtlasPolygonItem item : items) {
            final TextureAtlasItemLayoutPolicy policy = item.policy();
            final boolean mustPlace = policy == null || policy.participate() || item.currentlyPlaced();
            if (!mustPlace || placedIds.contains(item.textureId())) {
                continue;
            }
            if (policy != null && !policy.participate() && item.currentlyPlaced()) {
                // a placed non-participant keeps its issued transform and must
                // stay on the page - overflow would silently remove it
                violations.add(new Violation(
                        "excluded-item", "excluded on-page item " + item.textureId() + " was removed from the page"));
            } else if (!overflowIds.contains(item.textureId())) {
                violations.add(new Violation(
                        "missing-item",
                        "participating item " + item.textureId() + " has neither placement nor overflow"));
            }
        }
        return violations;
    }

    private static void spliceOverlapViolations(final List<Violation> violations, final List<PlacedItem> placedItems) {
        final int baseCount = violations.size();
        if (baseCount == 0) {
            for (final PlacedItem item : placedItems) {
                if (item.earliestConflictId != null) {
                    violations.add(
                            new Violation("overlap", "item " + item.id + " overlaps " + item.earliestConflictId));
                }
            }
            return;
        }
        final List<Violation> merged = new ArrayList<>(baseCount + placedItems.size());
        int baseIdx = 0;
        for (final PlacedItem item : placedItems) {
            if (item.earliestConflictId == null) {
                continue;
            }
            while (baseIdx < item.violationInsertIndex) {
                merged.add(violations.get(baseIdx++));
            }
            merged.add(new Violation("overlap", "item " + item.id + " overlaps " + item.earliestConflictId));
        }
        while (baseIdx < baseCount) {
            merged.add(violations.get(baseIdx++));
        }
        violations.clear();
        violations.addAll(merged);
    }

    private static TextureAtlasRotationMode parseRotationMode(final String value) {
        try {
            return TextureAtlasRotationMode.valueOf(value);
        } catch (IllegalArgumentException failure) {
            return null;
        }
    }

    private static boolean lockedAngle(final TextureAtlasPolygonItem item) {
        final TextureAtlasItemLayoutPolicy policy = item.policy();
        return policy != null && (policy.preserveAngle() || policy.preservePosition());
    }

    private static boolean lockedScale(final TextureAtlasPolygonItem item) {
        final TextureAtlasItemLayoutPolicy policy = item.policy();
        return policy != null && (policy.preserveScale() || (!policy.participate() && item.currentlyPlaced()));
    }

    private static boolean lockedPosition(final TextureAtlasPolygonItem item) {
        final TextureAtlasItemLayoutPolicy policy = item.policy();
        return policy != null && (policy.preservePosition() || !policy.participate()) && item.currentlyPlaced();
    }

    private static Area transformedArea(final List<double[][]> rings, final TextureAtlasPolygonPlacement placement) {
        final AffineTransform at = new AffineTransform();
        at.translate(placement.x(), placement.y());
        at.rotate(Math.toRadians(placement.angleDeg()));
        at.scale(placement.scale(), placement.scale());
        final Area union = new Area();
        for (final double[][] ring : rings) {
            final Path2D.Double path = new Path2D.Double();
            path.moveTo(ring[0][0], ring[0][1]);
            for (int i = 1; i < ring.length; i++) {
                path.lineTo(ring[i][0], ring[i][1]);
            }
            path.closePath();
            union.add(new Area(path));
        }
        return union.createTransformedArea(at);
    }

    private static double normalizeAngle(final double deg) {
        double a = deg % 360;
        if (a > 180) {
            a -= 360;
        } else if (a < -180) {
            a += 360;
        }
        return a;
    }
}
