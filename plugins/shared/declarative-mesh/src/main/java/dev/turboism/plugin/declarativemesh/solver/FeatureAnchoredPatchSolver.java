package dev.turboism.plugin.declarativemesh.solver;

import dev.turboism.plugin.declarativemesh.geometry.ContourTracer;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames.CroppedAlphaContext;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.ContourOffsetGridSpec;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.CropUvPoint;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.DensityRegion;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.FeatureAnchoredPatchSpec;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates locally densified feature-anchored topology ({@code feature_anchored_patch}) using
 * normalized Crop-UV ROI density multipliers and optional constrained interior crease polylines.
 */
public final class FeatureAnchoredPatchSolver {

    private static final double AUTO_BOUNDARY_RATIO = 0.085;
    private static final double AUTO_SPACING_MIN_PX = 6.0;
    private static final double AUTO_SPACING_MAX_PX = 44.0;
    private static final double AUTO_INTERIOR_FACTOR = 1.12;
    private static final double MIN_LOCAL_SPACING_PX = 3.0;
    private static final double HALF = 0.5;
    private static final double EPS = 1.0e-9;

    private FeatureAnchoredPatchSolver() {}

    /**
     * Solves {@code feature_anchored_patch} topology in crop-local pixel space.
     *
     * @param context cropped alpha mask and four-level coordinate frames
     * @param recipe validated declarative recipe
     * @return triangulated crop-local pixel mesh with localized ROI refinement
     */
    public static PolarRadialSolver.PixelMesh solve(
            final CroppedAlphaContext context, final DeclarativeMeshRecipe recipe) {
        final FeatureAnchoredPatchSpec spec = recipe.featureAnchoredPatch();
        final ContourOffsetGridSpec baseGrid = spec.baseGrid();
        final double span = Math.max(
                context.frames().tightAlphaRect().width(),
                context.frames().tightAlphaRect().height());
        final double baseBoundary = baseGrid.boundarySpacingPx() != null
                ? baseGrid.boundarySpacingPx()
                : Math.max(AUTO_SPACING_MIN_PX, Math.min(AUTO_SPACING_MAX_PX, span * AUTO_BOUNDARY_RATIO));
        final double baseInterior = baseGrid.interiorSpacingPx() != null
                ? baseGrid.interiorSpacingPx()
                : baseBoundary * AUTO_INTERIOR_FACTOR;

        final int cropW = context.width();
        final int cropH = context.height();
        final List<PixelRegion> regions = new ArrayList<>(spec.regions().size());
        for (final DensityRegion region : spec.regions()) {
            regions.add(new PixelRegion(
                    region.uMin() * cropW,
                    region.vMin() * cropH,
                    region.uMax() * cropW,
                    region.vMax() * cropH,
                    region.densityMultiplier(),
                    region.elliptical()));
        }

        final ContourTracer.SpacingFunction sizingField = (x, y) -> {
            double multiplier = 1.0;
            for (final PixelRegion region : regions) {
                final double dist = region.signedDistance(x, y);
                if (dist <= 0.0) {
                    multiplier = Math.max(multiplier, region.multiplier());
                } else if (dist < baseInterior) {
                    final double blend = 1.0 - dist / baseInterior;
                    final double localMult = 1.0 + (region.multiplier() - 1.0) * blend;
                    multiplier = Math.max(multiplier, localMult);
                }
            }
            return Math.max(MIN_LOCAL_SPACING_PX, baseInterior / multiplier);
        };

        final List<List<Point2>> pixelPolylines =
                new ArrayList<>(spec.anchorPolylines().size());
        for (final List<CropUvPoint> line : spec.anchorPolylines()) {
            final List<Point2> pts = new ArrayList<>(line.size());
            for (final CropUvPoint pt : line) {
                pts.add(context.frames().cropUvToCropLocal(pt.u(), pt.v()));
            }
            pixelPolylines.add(pts);
        }

        return ContourOffsetGridSolver.solveWithField(
                context, baseGrid, recipe.outerMarginPx(), recipe.maxVertices(), sizingField, pixelPolylines);
    }

    private record PixelRegion(
            double xMin, double yMin, double xMax, double yMax, double multiplier, boolean elliptical) {

        double signedDistance(final double x, final double y) {
            if (elliptical) {
                final double cx = (xMin + xMax) * HALF;
                final double cy = (yMin + yMax) * HALF;
                final double rx = Math.max(EPS, (xMax - xMin) * HALF);
                final double ry = Math.max(EPS, (yMax - yMin) * HALF);
                final double nx = (x - cx) / rx;
                final double ny = (y - cy) / ry;
                final double norm = Math.hypot(nx, ny);
                final double meanR = (rx + ry) * HALF;
                return (norm - 1.0) * meanR;
            }
            final double dx = Math.max(Math.max(xMin - x, 0.0), x - xMax);
            final double dy = Math.max(Math.max(yMin - y, 0.0), y - yMax);
            if (dx > 0.0 || dy > 0.0) {
                return Math.hypot(dx, dy);
            }
            final double inside = Math.min(Math.min(x - xMin, xMax - x), Math.min(y - yMin, yMax - y));
            return -inside;
        }
    }
}
