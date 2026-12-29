package dev.turboism.plugin.declarativemesh.geometry;

import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames.CropRect;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames.CroppedAlphaContext;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.ConcentricRadialSpec;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.ContourOffsetGridSpec;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.CropUvPoint;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.MedialAxisStripSpec;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.TopologyPrimitive;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Extracts rotation-invariant intrinsic geometry statistics from an ArtMesh alpha silhouette.
 *
 * <p>Guides both VLM topology selection (via MCP silhouette inspection) and automatic mode in the
 * native Auto Mesh custom algorithm.
 */
public final class SilhouetteAnalyzer {

    private static final int POLAR_ANALYSIS_RAYS = 360;
    private static final double RAY_STEP_PX = 0.5;
    private static final double MIN_PEAK_PROMINENCE_RATIO = 0.06;
    private static final double MIN_PEAK_PROMINENCE_PX = 2.0;
    private static final int MIN_PEAK_SEPARATION_RAYS = 5;
    private static final double RADIAL_PEAK_THRESHOLD = 5;
    private static final double RADIAL_MODULATION_THRESHOLD = 0.12;
    private static final double RADIAL_MAX_ELONGATION = 2.2;
    private static final double ROUND_MAX_ELONGATION = 1.35;
    private static final double ROUND_MIN_SOLIDITY = 0.84;
    private static final double ROUND_MAX_MODULATION = 0.16;
    private static final double STRIP_MIN_ELONGATION = 2.2;
    private static final double STRIP_MIN_ASPECT = 2.6;
    private static final double EIGEN_EPS = 1.0e-6;
    private static final double TWO_PI = Math.PI * 2.0;
    private static final double HALF = 0.5;
    private static final double CENTER_INTERIOR_FLOOR_PX = 1.5;
    private static final double STRIP_SEGMENT_SCALE = 0.08;
    private static final int STRIP_MIN_SEGMENTS = 8;
    private static final int STRIP_MAX_SEGMENTS = 48;
    private static final double GRID_SPACING_RATIO = 0.09;
    private static final double GRID_SPACING_MIN_PX = 6.0;
    private static final double GRID_SPACING_MAX_PX = 48.0;
    private static final double INTERIOR_SPACING_FACTOR = 1.15;

    private SilhouetteAnalyzer() {}

    /**
     * Intrinsic geometry statistics computed from one cropped ArtMesh alpha silhouette.
     *
     * @param rasterWidth full source texture width in pixels
     * @param rasterHeight full source texture height in pixels
     * @param cropRect padded crop rectangle in source raster pixel coordinates
     * @param tightAlphaRect tight bounding rectangle of opaque pixels in source raster coordinates
     * @param opaquePixelCount total count of pixels meeting the alpha threshold
     * @param opaqueAreaRatioInTightBox fraction of pixels inside {@code tightAlphaRect} that are opaque
     * @param opaqueAreaRatioInCrop fraction of pixels inside {@code cropRect} that are opaque
     * @param centroidCropUv opaque area centroid in normalized Crop UV coordinates
     * @param poleOfInaccessibilityCropUv deepest interior point in normalized Crop UV coordinates
     * @param solidity ratio of opaque area to its convex hull area
     * @param elongationRatio ratio of major to minor principal axis spread
     * @param principalAngleDeg orientation of the major principal axis in degrees
     * @param estimatedPeakCount count of prominent radial contour peaks around the interior center
     * @param estimatedValleyCount count of radial contour valleys between peaks
     * @param radialModulationRatio relative amplitude of radial distance variation around the contour
     * @param skeletonLengthPx estimated medial-axis length in crop-local pixels
     * @param meanHalfWidthPx mean half-width along the medial axis in pixels
     * @param maxHalfWidthPx maximum half-width (inscribed radius) in pixels
     * @param lengthToWidthRatio ratio of skeleton length to full mean width
     * @param shapeHint human-readable silhouette classification label
     * @param suggestedTopology recommended declarative topology primitive
     * @param recommendedRecipe starter declarative recipe tuned to the analyzed silhouette
     */
    public record SilhouetteSummary(
            int rasterWidth,
            int rasterHeight,
            CropRect cropRect,
            CropRect tightAlphaRect,
            int opaquePixelCount,
            double opaqueAreaRatioInTightBox,
            double opaqueAreaRatioInCrop,
            CropUvPoint centroidCropUv,
            CropUvPoint poleOfInaccessibilityCropUv,
            double solidity,
            double elongationRatio,
            double principalAngleDeg,
            int estimatedPeakCount,
            int estimatedValleyCount,
            double radialModulationRatio,
            double skeletonLengthPx,
            double meanHalfWidthPx,
            double maxHalfWidthPx,
            double lengthToWidthRatio,
            String shapeHint,
            TopologyPrimitive suggestedTopology,
            DeclarativeMeshRecipe recommendedRecipe) {

        /**
         * Serializes these intrinsic statistics into a JSON-encodable map.
         *
         * @return unmodifiable map representation of this silhouette summary
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> map = new LinkedHashMap<>();
            map.put("rasterWidth", rasterWidth);
            map.put("rasterHeight", rasterHeight);
            map.put("cropRect", cropRectToMap(cropRect));
            map.put("tightAlphaRect", cropRectToMap(tightAlphaRect));
            map.put("cropAspectRatio", cropRect.aspectRatio());
            map.put("opaquePixelCount", opaquePixelCount);
            map.put("opaqueAreaRatio", opaqueAreaRatioInTightBox);
            map.put("opaqueAreaRatioInCrop", opaqueAreaRatioInCrop);
            map.put("centroidCropUv", centroidCropUv.toMap());
            map.put("poleOfInaccessibilityCropUv", poleOfInaccessibilityCropUv.toMap());
            map.put("solidity", solidity);
            map.put("elongationRatio", elongationRatio);
            map.put("principalAngleDeg", principalAngleDeg);
            map.put("estimatedPeakCount", estimatedPeakCount);
            map.put("estimatedValleyCount", estimatedValleyCount);
            map.put("radialModulationRatio", radialModulationRatio);
            map.put("skeletonLengthPx", skeletonLengthPx);
            map.put("meanHalfWidthPx", meanHalfWidthPx);
            map.put("maxHalfWidthPx", maxHalfWidthPx);
            map.put("lengthToWidthRatio", lengthToWidthRatio);
            map.put("shapeHint", shapeHint);
            map.put("suggestedTopology", suggestedTopology.wireName());
            map.put("recommendedRecipe", recommendedRecipe.toMap());
            return Collections.unmodifiableMap(map);
        }

        private static Map<String, Object> cropRectToMap(final CropRect rect) {
            final Map<String, Object> map = new LinkedHashMap<>();
            map.put("x", rect.x());
            map.put("y", rect.y());
            map.put("width", rect.width());
            map.put("height", rect.height());
            return Collections.unmodifiableMap(map);
        }
    }

    /**
     * Analyzes an isolated cropped alpha context and recommends a starter declarative recipe.
     *
     * @param context isolated cropped alpha mask and four-level coordinate chain
     * @return intrinsic geometric summary and recommended recipe
     */
    public static SilhouetteSummary analyze(final CroppedAlphaContext context) {
        Objects.requireNonNull(context, "context");
        final CoordinateFrames frames = context.frames();
        final int w = context.width();
        final int h = context.height();
        final boolean[] mask = context.alphaMask();
        final boolean[] primary = ContourTracer.largestComponent(mask, w, h);

        int opaqueCount = 0;
        double sumX = 0.0;
        double sumY = 0.0;
        for (int y = 0; y < h; y++) {
            final int row = y * w;
            for (int x = 0; x < w; x++) {
                if (mask[row + x]) {
                    opaqueCount++;
                    sumX += x + HALF;
                    sumY += y + HALF;
                }
            }
        }
        final double cx = opaqueCount > 0 ? sumX / opaqueCount : w * HALF;
        final double cy = opaqueCount > 0 ? sumY / opaqueCount : h * HALF;

        double covXX = 0.0;
        double covXY = 0.0;
        double covYY = 0.0;
        for (int y = 0; y < h; y++) {
            final int row = y * w;
            for (int x = 0; x < w; x++) {
                if (mask[row + x]) {
                    final double dx = (x + HALF) - cx;
                    final double dy = (y + HALF) - cy;
                    covXX += dx * dx;
                    covXY += dx * dy;
                    covYY += dy * dy;
                }
            }
        }
        final double invN = opaqueCount > 0 ? 1.0 / opaqueCount : 1.0;
        covXX *= invN;
        covXY *= invN;
        covYY *= invN;
        final double trace = covXX + covYY;
        final double diff = covXX - covYY;
        final double disc = Math.sqrt(Math.max(0.0, diff * diff + 4.0 * covXY * covXY));
        final double lambda1 = Math.max(EIGEN_EPS, (trace + disc) * HALF);
        final double lambda2 = Math.max(EIGEN_EPS, (trace - disc) * HALF);
        final double elongation = Math.sqrt(lambda1 / lambda2);
        final double principalAngleDeg = Math.toDegrees(HALF * Math.atan2(2.0 * covXY, diff));

        final double[] interiorEdt = DistanceField.distanceToFalse(primary, w, h);
        double maxHalfWidth = 0.0;
        double poleX = cx;
        double poleY = cy;
        double interiorSum = 0.0;
        int primaryCount = 0;
        for (int y = 0; y < h; y++) {
            final int row = y * w;
            for (int x = 0; x < w; x++) {
                final double d = interiorEdt[row + x];
                if (primary[row + x]) {
                    primaryCount++;
                    interiorSum += d;
                    if (d > maxHalfWidth) {
                        maxHalfWidth = d;
                        poleX = x + HALF;
                        poleY = y + HALF;
                    }
                }
            }
        }
        final double meanHalfWidth = primaryCount > 0 ? interiorSum / primaryCount : 1.0;
        final double effectiveHalfWidth = Math.max(1.0, meanHalfWidth * 1.45);
        final double estimatedSkeletonLength =
                Math.max(2.0 * Math.sqrt(lambda1) * 1.732, primaryCount / Math.max(2.0 * effectiveHalfWidth, 1.0));
        final double lengthToWidth = estimatedSkeletonLength / Math.max(2.0 * effectiveHalfWidth, 1.0);

        final double hullArea = Math.max(1.0, ContourTracer.convexHullArea(mask, w, h));
        final double solidity = Math.min(1.0, opaqueCount / hullArea);

        final double originX = isDeepInside(interiorEdt, w, h, cx, cy) ? cx : poleX;
        final double originY = isDeepInside(interiorEdt, w, h, cx, cy) ? cy : poleY;
        final double[] sdf = DistanceField.signedDistance(primary, w, h);
        final double[] radii = samplePolarRadii(sdf, w, h, originX, originY, POLAR_ANALYSIS_RAYS);
        final PolarFeatures polar = extractPolarFeatures(radii);

        final double tightArea = Math.max(
                1.0,
                (double) frames.tightAlphaRect().width()
                        * frames.tightAlphaRect().height());
        final double cropArea = Math.max(1.0, (double) w * h);
        final CropUvPoint centroidUv = clampCropUv(cx / w, cy / h);
        final CropUvPoint poleUv = clampCropUv(poleX / w, poleY / h);

        final String shapeHint;
        final TopologyPrimitive suggested;
        if (polar.peakCount() >= RADIAL_PEAK_THRESHOLD
                && polar.modulationRatio() >= RADIAL_MODULATION_THRESHOLD
                && elongation < RADIAL_MAX_ELONGATION) {
            shapeHint = "radial_star_or_flower";
            suggested = TopologyPrimitive.CONCENTRIC_RADIAL;
        } else if (elongation < ROUND_MAX_ELONGATION
                && solidity >= ROUND_MIN_SOLIDITY
                && polar.modulationRatio() <= ROUND_MAX_MODULATION) {
            shapeHint = "compact_radial_or_iris";
            suggested = TopologyPrimitive.CONCENTRIC_RADIAL;
        } else if (elongation >= STRIP_MIN_ELONGATION || lengthToWidth >= STRIP_MIN_ASPECT) {
            shapeHint = "elongated_ribbon_or_strand";
            suggested = TopologyPrimitive.MEDIAL_AXIS_STRIP;
        } else {
            shapeHint = solidity < 0.85 ? "concave_garment_or_sheet" : "general_patch";
            suggested = TopologyPrimitive.CONTOUR_OFFSET_GRID;
        }

        final DeclarativeMeshRecipe recommended =
                buildRecommendedRecipe(suggested, frames.tightAlphaRect(), estimatedSkeletonLength, polar);
        return new SilhouetteSummary(
                frames.rasterWidth(),
                frames.rasterHeight(),
                frames.cropRect(),
                frames.tightAlphaRect(),
                opaqueCount,
                opaqueCount / tightArea,
                opaqueCount / cropArea,
                centroidUv,
                poleUv,
                solidity,
                elongation,
                principalAngleDeg,
                polar.peakCount(),
                polar.valleyCount(),
                polar.modulationRatio(),
                estimatedSkeletonLength,
                meanHalfWidth,
                maxHalfWidth,
                lengthToWidth,
                shapeHint,
                suggested,
                recommended);
    }

    private static DeclarativeMeshRecipe buildRecommendedRecipe(
            final TopologyPrimitive primitive,
            final CropRect tightRect,
            final double skeletonLengthPx,
            final PolarFeatures polar) {
        final double span = Math.max(tightRect.width(), tightRect.height());
        return switch (primitive) {
            case CONCENTRIC_RADIAL -> {
                final double minSep =
                        polar.peakCount() >= 20 ? 4.0 : ConcentricRadialSpec.DEFAULT_MIN_PEAK_SEPARATION_DEG;
                final ConcentricRadialSpec spec = new ConcentricRadialSpec(
                        null,
                        ConcentricRadialSpec.DEFAULT_RING_RATIOS,
                        ConcentricRadialSpec.DEFAULT_RAY_SAMPLES,
                        ConcentricRadialSpec.DEFAULT_PEAK_PROMINENCE,
                        minSep,
                        ConcentricRadialSpec.DEFAULT_ANGULAR_SEGMENTS,
                        ConcentricRadialSpec.DEFAULT_FLANK_TOLERANCE_PX,
                        true);
                yield new DeclarativeMeshRecipe(
                        DeclarativeMeshRecipe.SCHEMA_VERSION_V1,
                        TopologyPrimitive.CONCENTRIC_RADIAL,
                        DeclarativeMeshRecipe.DEFAULT_OUTER_MARGIN_PX,
                        DeclarativeMeshRecipe.DEFAULT_ALPHA_THRESHOLD,
                        DeclarativeMeshRecipe.DEFAULT_MAX_VERTICES,
                        spec,
                        null,
                        null,
                        null);
            }
            case MEDIAL_AXIS_STRIP -> {
                final int segments = Math.max(STRIP_MIN_SEGMENTS, Math.min(STRIP_MAX_SEGMENTS, (int)
                        Math.round(skeletonLengthPx * STRIP_SEGMENT_SCALE)));
                final MedialAxisStripSpec spec = new MedialAxisStripSpec(
                        segments,
                        MedialAxisStripSpec.DEFAULT_CROSS_RATIOS,
                        MedialAxisStripSpec.DEFAULT_SMOOTHING_PASSES,
                        MedialAxisStripSpec.DEFAULT_END_CAP_MARGIN_PX);
                yield new DeclarativeMeshRecipe(
                        DeclarativeMeshRecipe.SCHEMA_VERSION_V1,
                        TopologyPrimitive.MEDIAL_AXIS_STRIP,
                        DeclarativeMeshRecipe.DEFAULT_OUTER_MARGIN_PX,
                        DeclarativeMeshRecipe.DEFAULT_ALPHA_THRESHOLD,
                        DeclarativeMeshRecipe.DEFAULT_MAX_VERTICES,
                        null,
                        spec,
                        null,
                        null);
            }
            case CONTOUR_OFFSET_GRID, FEATURE_ANCHORED_PATCH -> {
                final double boundary =
                        Math.max(GRID_SPACING_MIN_PX, Math.min(GRID_SPACING_MAX_PX, span * GRID_SPACING_RATIO));
                final ContourOffsetGridSpec spec = new ContourOffsetGridSpec(
                        boundary,
                        boundary * INTERIOR_SPACING_FACTOR,
                        ContourOffsetGridSpec.DEFAULT_INSET_RINGS,
                        ContourOffsetGridSpec.DEFAULT_RELAXATION_ITERATIONS,
                        ContourOffsetGridSpec.DEFAULT_SIMPLIFY_TOLERANCE_PX);
                yield new DeclarativeMeshRecipe(
                        DeclarativeMeshRecipe.SCHEMA_VERSION_V1,
                        TopologyPrimitive.CONTOUR_OFFSET_GRID,
                        DeclarativeMeshRecipe.DEFAULT_OUTER_MARGIN_PX,
                        DeclarativeMeshRecipe.DEFAULT_ALPHA_THRESHOLD,
                        DeclarativeMeshRecipe.DEFAULT_MAX_VERTICES,
                        null,
                        null,
                        spec,
                        null);
            }
        };
    }

    private static boolean isDeepInside(
            final double[] edt, final int width, final int height, final double x, final double y) {
        final int ix = Math.max(0, Math.min(width - 1, (int) Math.floor(x)));
        final int iy = Math.max(0, Math.min(height - 1, (int) Math.floor(y)));
        return edt[iy * width + ix] >= CENTER_INTERIOR_FLOOR_PX;
    }

    private static double[] samplePolarRadii(
            final double[] sdf,
            final int width,
            final int height,
            final double cx,
            final double cy,
            final int rayCount) {
        final double maxReach = Math.hypot(width, height);
        final double[] radii = new double[rayCount];
        for (int k = 0; k < rayCount; k++) {
            final double theta = TWO_PI * k / rayCount;
            final double dx = Math.cos(theta);
            final double dy = Math.sin(theta);
            double prevDist = 0.0;
            double prevVal = DistanceField.sampleBilinear(sdf, width, height, cx, cy);
            double exitR = 0.0;
            boolean insideSeen = prevVal <= 0.0;
            for (double r = RAY_STEP_PX; r <= maxReach; r += RAY_STEP_PX) {
                final double x = cx + r * dx;
                final double y = cy + r * dy;
                final double val = DistanceField.sampleBilinear(sdf, width, height, x, y);
                if (val <= 0.0) {
                    insideSeen = true;
                    exitR = r;
                } else if (insideSeen) {
                    final double denom = val - prevVal;
                    final double frac = denom > 1.0e-9 ? (-prevVal) / denom : 0.0;
                    exitR = prevDist + Math.max(0.0, Math.min(1.0, frac)) * (r - prevDist);
                    break;
                }
                prevDist = r;
                prevVal = val;
            }
            radii[k] = exitR;
        }
        return radii;
    }

    private static PolarFeatures extractPolarFeatures(final double[] rawRadii) {
        final int n = rawRadii.length;
        final double[] smooth = new double[n];
        double minR = Double.POSITIVE_INFINITY;
        double maxR = 0.0;
        double sumR = 0.0;
        for (int i = 0; i < n; i++) {
            smooth[i] = (rawRadii[(i - 1 + n) % n] + 2.0 * rawRadii[i] + rawRadii[(i + 1) % n]) * 0.25;
            minR = Math.min(minR, smooth[i]);
            maxR = Math.max(maxR, smooth[i]);
            sumR += smooth[i];
        }
        final double meanR = sumR / n;
        final double modulation = maxR > 1.0e-6 ? (maxR - minR) / maxR : 0.0;
        final double minProminence = Math.max(MIN_PEAK_PROMINENCE_PX, meanR * MIN_PEAK_PROMINENCE_RATIO);

        final List<Integer> peaks = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            final double prev = smooth[(i - 1 + n) % n];
            final double cur = smooth[i];
            final double next = smooth[(i + 1) % n];
            if (cur >= prev && cur > next) {
                final double leftMin = localMinRadius(smooth, i, -1, n / 4);
                final double rightMin = localMinRadius(smooth, i, 1, n / 4);
                final double prominence = cur - Math.max(leftMin, rightMin);
                if (prominence >= minProminence) {
                    peaks.add(i);
                }
            }
        }
        final List<Integer> mergedPeaks = suppressClosePeaks(peaks, smooth, n, MIN_PEAK_SEPARATION_RAYS);
        final int peakCount = mergedPeaks.size();
        final int valleyCount = peakCount >= 2 ? peakCount : 0;
        return new PolarFeatures(peakCount, valleyCount, modulation);
    }

    private static double localMinRadius(final double[] smooth, final int start, final int dir, final int maxSteps) {
        final int n = smooth.length;
        final double peakVal = smooth[start];
        double minVal = peakVal;
        for (int step = 1; step <= maxSteps; step++) {
            final int idx = (start + dir * step + n) % n;
            final double val = smooth[idx];
            if (val < minVal) {
                minVal = val;
            }
            if (val > peakVal) {
                break;
            }
        }
        return minVal;
    }

    private static List<Integer> suppressClosePeaks(
            final List<Integer> candidates, final double[] values, final int n, final int minSep) {
        if (candidates.size() <= 1) {
            return candidates;
        }
        final List<Integer> sortedByHeight = new ArrayList<>(candidates);
        sortedByHeight.sort((a, b) -> Double.compare(values[b], values[a]));
        final List<Integer> kept = new ArrayList<>();
        for (final int idx : sortedByHeight) {
            boolean tooClose = false;
            for (final int other : kept) {
                final int diff = Math.abs(idx - other);
                final int circDist = Math.min(diff, n - diff);
                if (circDist < minSep) {
                    tooClose = true;
                    break;
                }
            }
            if (!tooClose) {
                kept.add(idx);
            }
        }
        Collections.sort(kept);
        return kept;
    }

    private static CropUvPoint clampCropUv(final double u, final double v) {
        return new CropUvPoint(Math.max(0.0, Math.min(1.0, u)), Math.max(0.0, Math.min(1.0, v)));
    }

    private record PolarFeatures(int peakCount, int valleyCount, double modulationRatio) {}
}
