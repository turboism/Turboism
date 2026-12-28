package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelImageRelation;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-Java texel density calculator and logarithmic heatmap mapper backed exclusively by
 * existing {@code @CubismEditor(from = "5.0.00")} SDK data.
 *
 * <p>For each non-hit-test ArtMesh, triangle areas are summed in both model canvas space and
 * unscaled source texture pixel space (skipping degenerate or non-finite triangles):
 * {@code nativeTexelsPerCanvasUnit = sqrt(sum(uvPixelArea) / sum(canvasArea))} and
 * {@code effectiveTexelsPerCanvasUnit = nativeTexelsPerCanvasUnit * atlasScale}.</p>
 *
 * <p>Heatmap values follow the logarithmic scale
 * {@code heat = clamp(log2(texelsPerCanvasUnit / referenceDensity) / 2.0, -1.0, 1.0)}, where
 * {@code -1.0} ({@code <= 0.25x}) maps to blue ({@code #3D7BE0}), {@code 0.0} ({@code 1.0x}) maps
 * to green ({@code #4CB86A}), and {@code +1.0} ({@code >= 4.0x}) maps to orange
 * ({@code #E5683B}).</p>
 */
@CubismEditor(from = "5.0.00")
public final class TexelDensityAnalyzer {

    /** Default reference density: 1.0 texel per canvas unit. */
    public static final double DEFAULT_REFERENCE_DENSITY = 1.0;

    /** Ratio threshold below which a mesh is classified as {@link TexelDensityStatus#UNDER_SAMPLED}. */
    public static final double UNDER_SAMPLED_RATIO_THRESHOLD = 0.5;

    /** Ratio threshold above which a mesh is classified as {@link TexelDensityStatus#OVER_SAMPLED}. */
    public static final double OVER_SAMPLED_RATIO_THRESHOLD = 2.0;

    /** Default maximum number of imbalanced outliers retained in a summary. */
    public static final int DEFAULT_MAX_OUTLIERS = 20;

    /** Hex color for severely under-sampled meshes ({@code heat = -1.0}, {@code <= 0.25x}). */
    public static final String COLOR_UNDER_SAMPLED_HEX = "#3D7BE0";

    /** Hex color for balanced meshes ({@code heat = 0.0}, {@code 1.0x}). */
    public static final String COLOR_BALANCED_HEX = "#4CB86A";

    /** Hex color for severely over-sampled meshes ({@code heat = +1.0}, {@code >= 4.0x}). */
    public static final String COLOR_OVER_SAMPLED_HEX = "#E5683B";

    private static final double HEAT_LOG2_DIVISOR = 2.0;
    private static final double LN_2 = Math.log(2.0);
    private static final double MIN_AREA_EPSILON = 1.0e-12;

    private static final int UNDER_R = 0x3D;
    private static final int UNDER_G = 0x7B;
    private static final int UNDER_B = 0xE0;

    private static final int BALANCED_R = 0x4C;
    private static final int BALANCED_G = 0xB8;
    private static final int BALANCED_B = 0x6A;

    private static final int OVER_R = 0xE5;
    private static final int OVER_G = 0x68;
    private static final int OVER_B = 0x3B;

    private TexelDensityAnalyzer() {}

    /**
     * Pure geometry measurement result for one mesh prior to reference-density classification.
     *
     * @param evaluatedTriangleCount count of valid non-degenerate triangles
     * @param canvasArea summed triangle area in canvas units squared
     * @param uvPixelArea summed triangle area in unscaled source texture pixels squared
     * @param nativeTexelsPerCanvasUnit area-weighted density {@code sqrt(uvPixelArea / canvasArea)}
     */
    @CubismEditor(from = "5.0.00")
    public record MeshMeasurement(
            int evaluatedTriangleCount, double canvasArea, double uvPixelArea, double nativeTexelsPerCanvasUnit) {
        /**
         * Returns whether at least one non-degenerate triangle produced a positive finite density.
         *
         * @return {@code true} if valid, otherwise {@code false}
         */
        public boolean isValid() {
            return evaluatedTriangleCount > 0
                    && Double.isFinite(nativeTexelsPerCanvasUnit)
                    && nativeTexelsPerCanvasUnit > 0.0;
        }
    }

    /**
     * Detached geometry sample for callers (such as off-EDT rasterizers) that already hold mesh
     * vertex/UV/index arrays and texture pixel dimensions.
     *
     * @param artMeshId stable ArtMesh identifier
     * @param artMeshName display name of the ArtMesh
     * @param modelImageId bound model image identifier, or empty string when unknown
     * @param textureWidth source texture width in pixels
     * @param textureHeight source texture height in pixels
     * @param atlasScale uniform atlas scale factor ({@code 1.0} if already baked or unscaled)
     * @param positions flat x/y vertex positions
     * @param uvs flat u/v vertex coordinates
     * @param indices triangle vertex index triples
     */
    @CubismEditor(from = "5.0.00")
    public record MeshSample(
            String artMeshId,
            String artMeshName,
            String modelImageId,
            int textureWidth,
            int textureHeight,
            double atlasScale,
            float[] positions,
            float[] uvs,
            int[] indices) {
        /**
         * Validates non-null identifiers and positive scale on construction.
         *
         * @param artMeshId stable ArtMesh identifier
         * @param artMeshName display name of the ArtMesh
         * @param modelImageId bound model image identifier
         * @param textureWidth source texture width in pixels
         * @param textureHeight source texture height in pixels
         * @param atlasScale uniform atlas scale factor
         * @param positions flat x/y vertex positions
         * @param uvs flat u/v vertex coordinates
         * @param indices triangle vertex index triples
         */
        public MeshSample {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            artMeshName = artMeshName == null || artMeshName.isEmpty() ? artMeshId : artMeshName;
            modelImageId = modelImageId == null ? "" : modelImageId;
            if (!Double.isFinite(atlasScale) || atlasScale <= 0.0) {
                throw new IllegalArgumentException("atlasScale must be finite and positive");
            }
        }
    }

    /**
     * Computes the clamped logarithmic heat value in {@code [-1.0, 1.0]} for a density relative to a
     * reference density.
     *
     * @param texelsPerCanvasUnit positive effective texels per canvas unit
     * @param referenceDensity positive reference density
     * @return clamped heat value in {@code [-1.0, 1.0]}
     */
    public static double computeHeat(final double texelsPerCanvasUnit, final double referenceDensity) {
        requirePositiveFinite(texelsPerCanvasUnit, "texelsPerCanvasUnit");
        requirePositiveFinite(referenceDensity, "referenceDensity");
        final double log2Ratio = Math.log(texelsPerCanvasUnit / referenceDensity) / LN_2;
        final double rawHeat = log2Ratio / HEAT_LOG2_DIVISOR;
        return Math.max(-1.0, Math.min(1.0, rawHeat));
    }

    /**
     * Classifies an effective texel density against a reference density using the default
     * {@code 0.5x} / {@code 2.0x} thresholds.
     *
     * @param texelsPerCanvasUnit positive effective texels per canvas unit
     * @param referenceDensity positive reference density
     * @return the density balance classification
     */
    public static TexelDensityStatus classify(final double texelsPerCanvasUnit, final double referenceDensity) {
        requirePositiveFinite(texelsPerCanvasUnit, "texelsPerCanvasUnit");
        requirePositiveFinite(referenceDensity, "referenceDensity");
        final double ratio = texelsPerCanvasUnit / referenceDensity;
        if (ratio < UNDER_SAMPLED_RATIO_THRESHOLD) {
            return TexelDensityStatus.UNDER_SAMPLED;
        }
        if (ratio > OVER_SAMPLED_RATIO_THRESHOLD) {
            return TexelDensityStatus.OVER_SAMPLED;
        }
        return TexelDensityStatus.BALANCED;
    }

    /**
     * Maps a heat value in {@code [-1.0, 1.0]} to a 24-bit RGB color ({@code 0xRRGGBB}) by
     * piecewise linear interpolation across {@code #3D7BE0} (blue, {@code -1.0}),
     * {@code #4CB86A} (green, {@code 0.0}), and {@code #E5683B} (orange, {@code +1.0}).
     *
     * @param heat heat value (clamped to {@code [-1.0, 1.0]})
     * @return 24-bit RGB color {@code 0xRRGGBB}
     */
    public static int heatToRgb(final double heat) {
        final double clamped = Double.isFinite(heat) ? Math.max(-1.0, Math.min(1.0, heat)) : 0.0;
        final int r;
        final int g;
        final int b;
        if (clamped < 0.0) {
            final double t = clamped + 1.0; // 0 at -1.0 (blue), 1 at 0.0 (green)
            r = lerpChannel(UNDER_R, BALANCED_R, t);
            g = lerpChannel(UNDER_G, BALANCED_G, t);
            b = lerpChannel(UNDER_B, BALANCED_B, t);
        } else {
            final double t = clamped; // 0 at 0.0 (green), 1 at +1.0 (orange)
            r = lerpChannel(BALANCED_R, OVER_R, t);
            g = lerpChannel(BALANCED_G, OVER_G, t);
            b = lerpChannel(BALANCED_B, OVER_B, t);
        }
        return (r << 16) | (g << 8) | b;
    }

    /**
     * Measures area-weighted native texel density from flat vertex, UV, and triangle index arrays.
     *
     * @param positions flat x/y model-space vertex coordinates
     * @param uvs flat u/v normalized texture coordinates
     * @param indices triangle vertex index triples
     * @param textureWidth source texture width in pixels
     * @param textureHeight source texture height in pixels
     * @return triangle-area-weighted density measurement
     */
    public static MeshMeasurement measureMesh(
            final float[] positions,
            final float[] uvs,
            final int[] indices,
            final int textureWidth,
            final int textureHeight) {
        if (positions == null
                || uvs == null
                || indices == null
                || textureWidth <= 0
                || textureHeight <= 0
                || indices.length < 3) {
            return new MeshMeasurement(0, 0.0, 0.0, 0.0);
        }
        final int vertexCount = Math.min(positions.length / 2, uvs.length / 2);
        if (vertexCount < 3) {
            return new MeshMeasurement(0, 0.0, 0.0, 0.0);
        }
        final double texScale = (double) textureWidth * (double) textureHeight;
        double totalCanvasArea = 0.0;
        double totalUvPixelArea = 0.0;
        int validTriangles = 0;
        for (int t = 0; t + 2 < indices.length; t += 3) {
            final int i0 = indices[t];
            final int i1 = indices[t + 1];
            final int i2 = indices[t + 2];
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                continue;
            }
            final double x0 = positions[i0 * 2];
            final double y0 = positions[i0 * 2 + 1];
            final double x1 = positions[i1 * 2];
            final double y1 = positions[i1 * 2 + 1];
            final double x2 = positions[i2 * 2];
            final double y2 = positions[i2 * 2 + 1];

            final double u0 = uvs[i0 * 2];
            final double v0 = uvs[i0 * 2 + 1];
            final double u1 = uvs[i1 * 2];
            final double v1 = uvs[i1 * 2 + 1];
            final double u2 = uvs[i2 * 2];
            final double v2 = uvs[i2 * 2 + 1];

            final double canvasArea = triangleArea(x0, y0, x1, y1, x2, y2);
            final double uvArea = triangleArea(u0, v0, u1, v1, u2, v2);
            if (!Double.isFinite(canvasArea)
                    || !Double.isFinite(uvArea)
                    || canvasArea <= MIN_AREA_EPSILON
                    || uvArea <= MIN_AREA_EPSILON) {
                continue;
            }
            final double uvPixelArea = uvArea * texScale;
            if (!Double.isFinite(uvPixelArea) || uvPixelArea <= MIN_AREA_EPSILON) {
                continue;
            }
            totalCanvasArea += canvasArea;
            totalUvPixelArea += uvPixelArea;
            validTriangles++;
        }
        if (validTriangles == 0 || totalCanvasArea <= MIN_AREA_EPSILON || totalUvPixelArea <= MIN_AREA_EPSILON) {
            return new MeshMeasurement(0, 0.0, 0.0, 0.0);
        }
        final double density = Math.sqrt(totalUvPixelArea / totalCanvasArea);
        return new MeshMeasurement(validTriangles, totalCanvasArea, totalUvPixelArea, density);
    }

    /**
     * Measures area-weighted native texel density from SDK sequence views.
     *
     * @param positions flat x/y model-space vertex coordinates
     * @param uvs flat u/v normalized texture coordinates
     * @param indices triangle vertex index triples
     * @param textureWidth source texture width in pixels
     * @param textureHeight source texture height in pixels
     * @return triangle-area-weighted density measurement
     */
    public static MeshMeasurement measureMesh(
            final FloatSequence positions,
            final FloatSequence uvs,
            final IntSequence indices,
            final int textureWidth,
            final int textureHeight) {
        if (positions == null
                || uvs == null
                || indices == null
                || textureWidth <= 0
                || textureHeight <= 0
                || indices.size() < 3) {
            return new MeshMeasurement(0, 0.0, 0.0, 0.0);
        }
        final int vertexCount = Math.min(positions.size() / 2, uvs.size() / 2);
        if (vertexCount < 3) {
            return new MeshMeasurement(0, 0.0, 0.0, 0.0);
        }
        final double texScale = (double) textureWidth * (double) textureHeight;
        double totalCanvasArea = 0.0;
        double totalUvPixelArea = 0.0;
        int validTriangles = 0;
        final int indexCount = indices.size();
        for (int t = 0; t + 2 < indexCount; t += 3) {
            final int i0 = indices.get(t);
            final int i1 = indices.get(t + 1);
            final int i2 = indices.get(t + 2);
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                continue;
            }
            final double x0 = positions.get(i0 * 2);
            final double y0 = positions.get(i0 * 2 + 1);
            final double x1 = positions.get(i1 * 2);
            final double y1 = positions.get(i1 * 2 + 1);
            final double x2 = positions.get(i2 * 2);
            final double y2 = positions.get(i2 * 2 + 1);

            final double u0 = uvs.get(i0 * 2);
            final double v0 = uvs.get(i0 * 2 + 1);
            final double u1 = uvs.get(i1 * 2);
            final double v1 = uvs.get(i1 * 2 + 1);
            final double u2 = uvs.get(i2 * 2);
            final double v2 = uvs.get(i2 * 2 + 1);

            final double canvasArea = triangleArea(x0, y0, x1, y1, x2, y2);
            final double uvArea = triangleArea(u0, v0, u1, v1, u2, v2);
            if (!Double.isFinite(canvasArea)
                    || !Double.isFinite(uvArea)
                    || canvasArea <= MIN_AREA_EPSILON
                    || uvArea <= MIN_AREA_EPSILON) {
                continue;
            }
            final double uvPixelArea = uvArea * texScale;
            if (!Double.isFinite(uvPixelArea) || uvPixelArea <= MIN_AREA_EPSILON) {
                continue;
            }
            totalCanvasArea += canvasArea;
            totalUvPixelArea += uvPixelArea;
            validTriangles++;
        }
        if (validTriangles == 0 || totalCanvasArea <= MIN_AREA_EPSILON || totalUvPixelArea <= MIN_AREA_EPSILON) {
            return new MeshMeasurement(0, 0.0, 0.0, 0.0);
        }
        final double density = Math.sqrt(totalUvPixelArea / totalCanvasArea);
        return new MeshMeasurement(validTriangles, totalCanvasArea, totalUvPixelArea, density);
    }

    /**
     * Analyzes texel density for every eligible ArtMesh on {@code model} using default settings
     * ({@code referenceDensity = 1.0}, {@code maxOutliers = 20}).
     *
     * @param model active Cubism model
     * @param atlasPages optional Texture Atlas editor pages supplying per-image atlas scales
     * @return immutable texel density summary
     */
    public static TexelDensitySummary analyze(final CubismModel model, final List<TextureAtlasEditorPage> atlasPages) {
        return analyze(model, atlasPages, null, false, DEFAULT_MAX_OUTLIERS);
    }

    /**
     * Analyzes texel density for every eligible ArtMesh on {@code model}, combining drawable
     * geometry/UVs, {@link ModelTextures#relations()} model-image dimensions, and optional
     * {@link TextureAtlasEditorItem#scale()} factors.
     *
     * @param model active Cubism model
     * @param atlasPages optional Texture Atlas editor pages supplying per-image atlas scales
     * @param customReferenceDensity optional positive reference density override (takes precedence over median)
     * @param useMedianReference when {@code true} and {@code customReferenceDensity} is {@code null},
     *     uses the median evaluated density as the reference density
     * @param maxOutliers maximum number of imbalanced outlier entries retained ({@code >= 0})
     * @return immutable texel density summary
     */
    public static TexelDensitySummary analyze(
            final CubismModel model,
            final List<TextureAtlasEditorPage> atlasPages,
            final Double customReferenceDensity,
            final boolean useMedianReference,
            final int maxOutliers) {
        Objects.requireNonNull(model, "model");
        final Map<String, Double> atlasScalesByTextureId = indexAtlasScales(atlasPages);
        return analyzeWithScaleMap(
                model, atlasScalesByTextureId, customReferenceDensity, useMedianReference, maxOutliers);
    }

    /**
     * Analyzes texel density for every eligible ArtMesh on {@code model} using an explicit map of
     * {@code modelImageId -> atlasScale}.
     *
     * @param model active Cubism model
     * @param atlasScalesByTextureId map from model image ID to positive atlas scale factor
     * @param customReferenceDensity optional positive reference density override
     * @param useMedianReference when {@code true} and {@code customReferenceDensity} is {@code null},
     *     uses the median evaluated density as the reference density
     * @param maxOutliers maximum number of imbalanced outlier entries retained ({@code >= 0})
     * @return immutable texel density summary
     */
    public static TexelDensitySummary analyzeWithScaleMap(
            final CubismModel model,
            final Map<String, Double> atlasScalesByTextureId,
            final Double customReferenceDensity,
            final boolean useMedianReference,
            final int maxOutliers) {
        Objects.requireNonNull(model, "model");
        validateReferenceAndLimit(customReferenceDensity, maxOutliers);
        final double fallbackRef = customReferenceDensity != null ? customReferenceDensity : DEFAULT_REFERENCE_DENSITY;
        final ModelTextures textures;
        try {
            textures = model.textures();
        } catch (UnsupportedOperationException unavailable) {
            return TexelDensitySummary.empty(fallbackRef);
        }
        final TextureRelationsSnapshot relations = textures.relations();
        if (relations == null || !relations.isAvailable()) {
            return TexelDensitySummary.empty(fallbackRef);
        }
        final Map<String, ModelImageEntry> modelImagesById = indexModelImages(textures, relations);
        final Map<String, ModelImageEntry> modelImageByArtMeshId = indexModelImageByArtMesh(relations, modelImagesById);
        if (modelImageByArtMeshId.isEmpty()) {
            return TexelDensitySummary.empty(fallbackRef);
        }
        final List<Drawable> drawables = model.drawables().all();
        final List<RawMeasurement> raw = new ArrayList<>(drawables.size());
        for (final Drawable drawable : drawables) {
            if (isHitTestSafe(drawable)) {
                continue;
            }
            final String artMeshId = drawable.id().value();
            final ModelImageEntry image = modelImageByArtMeshId.get(artMeshId);
            if (image == null || image.width() <= 0 || image.height() <= 0) {
                continue;
            }
            final MeshMeasurement measurement = measureMesh(
                    drawable.vertexPositions(),
                    drawable.vertexUvs(),
                    drawable.indices(),
                    image.width(),
                    image.height());
            if (!measurement.isValid()) {
                continue;
            }
            final String modelImageId = image.id().value();
            final double scale = resolveScale(atlasScalesByTextureId, modelImageId);
            raw.add(new RawMeasurement(
                    artMeshId,
                    safeDrawableName(drawable, artMeshId),
                    modelImageId,
                    image.width(),
                    image.height(),
                    scale,
                    measurement));
        }
        return buildSummary(raw, customReferenceDensity, useMedianReference, maxOutliers);
    }

    /**
     * Summarizes texel density from detached {@link MeshSample} geometry inputs (used by off-EDT
     * rasterizers and pure unit tests).
     *
     * @param samples detached mesh geometry samples
     * @param customReferenceDensity optional positive reference density override
     * @param useMedianReference when {@code true} and {@code customReferenceDensity} is {@code null},
     *     uses the median evaluated density as the reference density
     * @param maxOutliers maximum number of imbalanced outlier entries retained ({@code >= 0})
     * @return immutable texel density summary
     */
    public static TexelDensitySummary summarize(
            final List<MeshSample> samples,
            final Double customReferenceDensity,
            final boolean useMedianReference,
            final int maxOutliers) {
        Objects.requireNonNull(samples, "samples");
        validateReferenceAndLimit(customReferenceDensity, maxOutliers);
        final List<RawMeasurement> raw = new ArrayList<>(samples.size());
        for (final MeshSample sample : samples) {
            if (sample == null || sample.textureWidth() <= 0 || sample.textureHeight() <= 0) {
                continue;
            }
            final MeshMeasurement measurement = measureMesh(
                    sample.positions(), sample.uvs(), sample.indices(), sample.textureWidth(), sample.textureHeight());
            if (!measurement.isValid()) {
                continue;
            }
            raw.add(new RawMeasurement(
                    sample.artMeshId(),
                    sample.artMeshName(),
                    sample.modelImageId(),
                    sample.textureWidth(),
                    sample.textureHeight(),
                    sample.atlasScale(),
                    measurement));
        }
        return buildSummary(raw, customReferenceDensity, useMedianReference, maxOutliers);
    }

    private static TexelDensitySummary buildSummary(
            final List<RawMeasurement> raw,
            final Double customReferenceDensity,
            final boolean useMedianReference,
            final int maxOutliers) {
        if (raw.isEmpty()) {
            final double ref = customReferenceDensity != null ? customReferenceDensity : DEFAULT_REFERENCE_DENSITY;
            return TexelDensitySummary.empty(ref);
        }
        final double[] sortedDensities = new double[raw.size()];
        for (int i = 0; i < raw.size(); i++) {
            sortedDensities[i] = raw.get(i).effectiveDensity();
        }
        Arrays.sort(sortedDensities);
        final double min = sortedDensities[0];
        final double max = sortedDensities[sortedDensities.length - 1];
        final double median = computeMedian(sortedDensities);
        final double referenceDensity;
        if (customReferenceDensity != null) {
            referenceDensity = customReferenceDensity;
        } else if (useMedianReference) {
            referenceDensity = median > 0.0 ? median : DEFAULT_REFERENCE_DENSITY;
        } else {
            referenceDensity = DEFAULT_REFERENCE_DENSITY;
        }

        final List<ArtMeshTexelDensity> entries = new ArrayList<>(raw.size());
        final List<ArtMeshTexelDensity> imbalanced = new ArrayList<>();
        int underCount = 0;
        int balancedCount = 0;
        int overCount = 0;
        for (final RawMeasurement item : raw) {
            final double effective = item.effectiveDensity();
            final double heat = computeHeat(effective, referenceDensity);
            final TexelDensityStatus status = classify(effective, referenceDensity);
            final ArtMeshTexelDensity entry = new ArtMeshTexelDensity(
                    item.artMeshId,
                    item.artMeshName,
                    item.modelImageId,
                    item.textureWidth,
                    item.textureHeight,
                    item.atlasScale,
                    item.measurement.nativeTexelsPerCanvasUnit(),
                    effective,
                    heat,
                    status,
                    item.measurement.evaluatedTriangleCount(),
                    item.measurement.canvasArea(),
                    item.measurement.uvPixelArea());
            entries.add(entry);
            switch (status) {
                case UNDER_SAMPLED -> {
                    underCount++;
                    imbalanced.add(entry);
                }
                case BALANCED -> balancedCount++;
                case OVER_SAMPLED -> {
                    overCount++;
                    imbalanced.add(entry);
                }
            }
        }
        imbalanced.sort(Comparator.comparingDouble((ArtMeshTexelDensity e) ->
                        Math.abs(Math.log(e.effectiveTexelsPerCanvasUnit() / referenceDensity)))
                .reversed()
                .thenComparing(ArtMeshTexelDensity::artMeshId));
        final List<ArtMeshTexelDensity> cappedOutliers =
                imbalanced.size() <= maxOutliers ? imbalanced : imbalanced.subList(0, maxOutliers);
        return new TexelDensitySummary(
                referenceDensity,
                entries.size(),
                min,
                median,
                max,
                underCount,
                balancedCount,
                overCount,
                cappedOutliers,
                entries);
    }

    private static Map<String, Double> indexAtlasScales(final List<TextureAtlasEditorPage> atlasPages) {
        if (atlasPages == null || atlasPages.isEmpty()) {
            return Map.of();
        }
        final Map<String, Double> scales = new HashMap<>();
        for (final TextureAtlasEditorPage page : atlasPages) {
            if (page == null) {
                continue;
            }
            for (final TextureAtlasEditorItem item : page.items()) {
                if (item != null && Double.isFinite(item.scale()) && item.scale() > 0.0) {
                    scales.put(item.textureId(), item.scale());
                }
            }
        }
        return scales;
    }

    private static Map<String, ModelImageEntry> indexModelImages(
            final ModelTextures textures, final TextureRelationsSnapshot relations) {
        final Map<String, ModelImageEntry> byId = new HashMap<>();
        for (final ModelImageRelation rel : relations.modelImages()) {
            byId.put(rel.id().value(), rel.modelImage());
        }
        try {
            for (final ModelImageGroup group : textures.modelImageGroups()) {
                for (final ModelImageEntry entry : group.modelImages()) {
                    byId.putIfAbsent(entry.id().value(), entry);
                }
            }
        } catch (UnsupportedOperationException ignored) {
            // Relation snapshot already carries ModelImageEntry metadata.
        }
        return byId;
    }

    private static Map<String, ModelImageEntry> indexModelImageByArtMesh(
            final TextureRelationsSnapshot relations, final Map<String, ModelImageEntry> modelImagesById) {
        final Map<String, ModelImageEntry> byArtMesh = new HashMap<>();
        for (final ArtMeshTextureInputs meshInputs : relations.artMeshInputs()) {
            final String meshId = meshInputs.id().value();
            final List<TextureInputBinding> bindings = meshInputs.inputs();
            if (bindings.isEmpty()) {
                continue;
            }
            ModelImageId resolved = null;
            if (meshInputs.currentInputIndex().isPresent()) {
                final TextureInputBinding current =
                        bindings.get(meshInputs.currentInputIndex().getAsInt());
                if (current.kind() == TextureInputBinding.Kind.MODEL_IMAGE
                        && current.modelImageId().isPresent()) {
                    resolved = current.modelImageId().orElseThrow();
                }
            }
            if (resolved == null) {
                for (final TextureInputBinding binding : bindings) {
                    if (binding.kind() == TextureInputBinding.Kind.MODEL_IMAGE
                            && binding.modelImageId().isPresent()) {
                        resolved = binding.modelImageId().orElseThrow();
                        break;
                    }
                }
            }
            if (resolved != null) {
                final ModelImageEntry entry = modelImagesById.get(resolved.value());
                if (entry != null) {
                    byArtMesh.put(meshId, entry);
                }
            }
        }
        for (final ModelImageRelation rel : relations.modelImages()) {
            final ModelImageEntry entry = rel.modelImage();
            for (final ArtMeshId meshId : rel.usingArtMeshIds()) {
                byArtMesh.putIfAbsent(meshId.value(), entry);
            }
        }
        return byArtMesh;
    }

    private static double resolveScale(final Map<String, Double> atlasScalesByTextureId, final String modelImageId) {
        if (atlasScalesByTextureId == null || atlasScalesByTextureId.isEmpty()) {
            return 1.0;
        }
        final Double value = atlasScalesByTextureId.get(modelImageId);
        return value != null && Double.isFinite(value) && value > 0.0 ? value : 1.0;
    }

    private static boolean isHitTestSafe(final Drawable drawable) {
        try {
            return drawable.isHitTest();
        } catch (UnsupportedOperationException unavailable) {
            return false;
        }
    }

    private static String safeDrawableName(final Drawable drawable, final String fallbackId) {
        try {
            final String name = drawable.name();
            return name == null || name.isEmpty() ? fallbackId : name;
        } catch (UnsupportedOperationException unavailable) {
            return fallbackId;
        }
    }

    private static double triangleArea(
            final double x0, final double y0, final double x1, final double y1, final double x2, final double y2) {
        return 0.5 * Math.abs((x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0));
    }

    private static double computeMedian(final double[] sorted) {
        final int n = sorted.length;
        if (n == 0) {
            return 0.0;
        }
        final int mid = n / 2;
        return (n & 1) == 1 ? sorted[mid] : 0.5 * (sorted[mid - 1] + sorted[mid]);
    }

    private static int lerpChannel(final int a, final int b, final double t) {
        return Math.max(0, Math.min(255, (int) Math.round(a + (b - a) * t)));
    }

    private static void validateReferenceAndLimit(final Double customReferenceDensity, final int maxOutliers) {
        if (customReferenceDensity != null) {
            requirePositiveFinite(customReferenceDensity, "customReferenceDensity");
        }
        if (maxOutliers < 0) {
            throw new IllegalArgumentException("maxOutliers must not be negative");
        }
    }

    private static void requirePositiveFinite(final double value, final String name) {
        if (!Double.isFinite(value) || value <= 0.0) {
            throw new IllegalArgumentException(name + " must be finite and positive");
        }
    }

    private record RawMeasurement(
            String artMeshId,
            String artMeshName,
            String modelImageId,
            int textureWidth,
            int textureHeight,
            double atlasScale,
            MeshMeasurement measurement) {
        double effectiveDensity() {
            return measurement.nativeTexelsPerCanvasUnit() * atlasScale;
        }
    }
}
