package dev.turboism.plugin.mcp.geometry;

import static dev.turboism.plugin.mcp.support.McpSchemas.array;
import static dev.turboism.plugin.mcp.support.McpSchemas.enumSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.integer;
import static dev.turboism.plugin.mcp.support.McpSchemas.nullable;
import static dev.turboism.plugin.mcp.support.McpSchemas.numberSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.object;
import static dev.turboism.plugin.mcp.support.McpSchemas.stringSchema;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.textureatlas.ArtMeshTexelDensity;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityAnalyzer;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityStatus;
import dev.turboism.sdk.cubism.textureatlas.TexelDensitySummary;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared MCP JSON-schema and wire-projection helpers for {@link TexelDensitySummary} across
 * atlas, texture, and visual-inspection tools.
 */
public final class McpTexelDensityProjection {

    /** Allowed string enum values for {@link TexelDensityStatus}. */
    public static final List<String> STATUS_VALUES = List.of(
            TexelDensityStatus.UNDER_SAMPLED.name(),
            TexelDensityStatus.BALANCED.name(),
            TexelDensityStatus.OVER_SAMPLED.name());

    private static final String MEDIAN_TOKEN = "median";

    private McpTexelDensityProjection() {}

    /** Parsed {@code texelDensityReference} option. */
    public record ReferenceOption(Double customReference, boolean useMedian, Object wireValue) {
        /** Default fixed {@code 1.0} reference density option. */
        public static final ReferenceOption DEFAULT = new ReferenceOption(null, false, null);
    }

    /** Per-model-image aggregated texel density values for atlas/texture item rows. */
    public record ModelImageDensity(double texelsPerCanvasUnit, double heat, TexelDensityStatus densityStatus) {}

    /**
     * Parses the optional {@code texelDensityReference} input argument.
     *
     * @param raw {@code null}, {@code "median"}, or a finite positive number
     * @return parsed reference option
     */
    public static ReferenceOption parseReference(final Object raw) {
        if (raw == null) {
            return ReferenceOption.DEFAULT;
        }
        if (raw instanceof String s) {
            if (MEDIAN_TOKEN.equals(s)) {
                return new ReferenceOption(null, true, MEDIAN_TOKEN);
            }
            throw new IllegalArgumentException("texelDensityReference must be \"median\" or a positive number");
        }
        if (raw instanceof Number n) {
            final double value = n.doubleValue();
            if (!Double.isFinite(value) || value <= 0.0) {
                throw new IllegalArgumentException("texelDensityReference must be finite and positive");
            }
            return new ReferenceOption(value, false, value);
        }
        throw new IllegalArgumentException("texelDensityReference must be \"median\" or a positive number");
    }

    /**
     * JSON Schema for the {@code texelDensityReference} input property.
     *
     * @return input schema map
     */
    public static Map<String, Object> referenceInputSchema() {
        return Map.of(
                "oneOf",
                List.of(
                        Map.of("type", "string", "enum", List.of(MEDIAN_TOKEN)),
                        Map.of("type", "number", "exclusiveMinimum", 0)));
    }

    /**
     * JSON Schema for the nullable {@code texelDensityReference} output property.
     *
     * @return nullable output schema map
     */
    public static Map<String, Object> referenceOutputSchema() {
        return nullable(referenceInputSchema());
    }

    /**
     * JSON Schema for {@code densityStatus}.
     *
     * @return enum schema map
     */
    public static Map<String, Object> statusSchema() {
        return enumSchema(STATUS_VALUES);
    }

    /**
     * JSON Schema for one imbalanced outlier row inside {@code texelDensitySummary.outliers}.
     *
     * @return closed object schema
     */
    public static Map<String, Object> outlierSchema() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("artMeshId", stringSchema());
        props.put("artMeshName", stringSchema());
        props.put("modelImageId", stringSchema());
        props.put("textureWidth", integer(0, Integer.MAX_VALUE));
        props.put("textureHeight", integer(0, Integer.MAX_VALUE));
        props.put("atlasScale", numberSchema());
        props.put("nativeTexelsPerCanvasUnit", numberSchema());
        props.put("texelsPerCanvasUnit", numberSchema());
        props.put("heat", numberSchema());
        props.put("densityStatus", statusSchema());
        return object(props);
    }

    /**
     * JSON Schema for {@code texelDensitySummary}.
     *
     * @return closed object schema
     */
    public static Map<String, Object> summarySchema() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("referenceDensity", numberSchema());
        props.put("evaluatedCount", integer(0, Integer.MAX_VALUE));
        props.put("min", numberSchema());
        props.put("median", numberSchema());
        props.put("max", numberSchema());
        props.put("underSampledCount", integer(0, Integer.MAX_VALUE));
        props.put("balancedCount", integer(0, Integer.MAX_VALUE));
        props.put("overSampledCount", integer(0, Integer.MAX_VALUE));
        props.put("outliers", array(outlierSchema(), 0, TexelDensityAnalyzer.DEFAULT_MAX_OUTLIERS));
        return object(props);
    }

    /**
     * Projects a {@link TexelDensitySummary} into its closed MCP wire representation.
     *
     * @param summary summary to project (may be {@code null})
     * @return immutable map or {@code null}
     */
    public static Map<String, Object> summaryToMap(final TexelDensitySummary summary) {
        if (summary == null) {
            return null;
        }
        final List<Map<String, Object>> outliers =
                new ArrayList<>(summary.outliers().size());
        for (final ArtMeshTexelDensity item : summary.outliers()) {
            outliers.add(outlierToMap(item));
        }
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("referenceDensity", summary.referenceDensity());
        out.put("evaluatedCount", summary.evaluatedCount());
        out.put("min", summary.min());
        out.put("median", summary.median());
        out.put("max", summary.max());
        out.put("underSampledCount", summary.underSampledCount());
        out.put("balancedCount", summary.balancedCount());
        out.put("overSampledCount", summary.overSampledCount());
        out.put("outliers", List.copyOf(outliers));
        return Collections.unmodifiableMap(out);
    }

    /**
     * Projects one {@link ArtMeshTexelDensity} outlier row.
     *
     * @param item density entry
     * @return immutable wire map
     */
    public static Map<String, Object> outlierToMap(final ArtMeshTexelDensity item) {
        final Map<String, Object> row = new LinkedHashMap<>();
        row.put("artMeshId", item.artMeshId());
        row.put("artMeshName", item.artMeshName());
        row.put("modelImageId", item.modelImageId());
        row.put("textureWidth", item.textureWidth());
        row.put("textureHeight", item.textureHeight());
        row.put("atlasScale", item.atlasScale());
        row.put("nativeTexelsPerCanvasUnit", item.nativeTexelsPerCanvasUnit());
        row.put("texelsPerCanvasUnit", item.effectiveTexelsPerCanvasUnit());
        row.put("heat", item.heat());
        row.put("densityStatus", item.status().name());
        return Collections.unmodifiableMap(row);
    }

    /**
     * JSON Schema for one per-mesh row inside {@code texelDensityByMesh}.
     *
     * @return closed object schema
     */
    public static Map<String, Object> meshDensityEntrySchema() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("artMeshId", stringSchema());
        props.put("artMeshName", stringSchema());
        props.put("texelsPerCanvasUnit", numberSchema());
        props.put("heat", numberSchema());
        props.put("densityStatus", statusSchema());
        return object(props);
    }

    /**
     * Builds an immutable list of per-mesh density rows for exact-schema MCP responses.
     *
     * @param summary density summary
     * @return list of per-mesh density objects, or {@code null} if {@code summary} is {@code null}
     */
    public static List<Map<String, Object>> meshDensityList(final TexelDensitySummary summary) {
        if (summary == null) {
            return null;
        }
        final List<Map<String, Object>> rows = new ArrayList<>(summary.entries().size());
        for (final ArtMeshTexelDensity entry : summary.entries()) {
            final Map<String, Object> row = new LinkedHashMap<>();
            row.put("artMeshId", entry.artMeshId());
            row.put("artMeshName", entry.artMeshName());
            row.put("texelsPerCanvasUnit", entry.effectiveTexelsPerCanvasUnit());
            row.put("heat", entry.heat());
            row.put("densityStatus", entry.status().name());
            rows.add(Collections.unmodifiableMap(row));
        }
        return List.copyOf(rows);
    }

    /**
     * Aggregates per-ArtMesh entries into per-model-image effective density values (area-weighted
     * when multiple ArtMeshes share one model image).
     *
     * @param summary density summary (may be {@code null})
     * @return immutable map keyed by {@code modelImageId}
     */
    public static Map<String, ModelImageDensity> byModelImage(final TexelDensitySummary summary) {
        if (summary == null || summary.entries().isEmpty()) {
            return Map.of();
        }
        final Map<String, List<ArtMeshTexelDensity>> grouped = new LinkedHashMap<>();
        for (final ArtMeshTexelDensity entry : summary.entries()) {
            if (!entry.modelImageId().isEmpty()) {
                grouped.computeIfAbsent(entry.modelImageId(), ignored -> new ArrayList<>())
                        .add(entry);
            }
        }
        final Map<String, ModelImageDensity> result = new LinkedHashMap<>(grouped.size());
        for (final Map.Entry<String, List<ArtMeshTexelDensity>> pair : grouped.entrySet()) {
            final List<ArtMeshTexelDensity> meshes = pair.getValue();
            if (meshes.size() == 1) {
                final ArtMeshTexelDensity single = meshes.get(0);
                result.put(
                        pair.getKey(),
                        new ModelImageDensity(single.effectiveTexelsPerCanvasUnit(), single.heat(), single.status()));
            } else {
                double totalCanvas = 0.0;
                double totalUvPixels = 0.0;
                final double atlasScale = meshes.get(0).atlasScale();
                for (final ArtMeshTexelDensity m : meshes) {
                    totalCanvas += m.canvasArea();
                    totalUvPixels += m.uvPixelArea();
                }
                final double effective = totalCanvas > 0.0 && totalUvPixels > 0.0
                        ? Math.sqrt(totalUvPixels / totalCanvas) * atlasScale
                        : meshes.get(0).effectiveTexelsPerCanvasUnit();
                final double heat = TexelDensityAnalyzer.computeHeat(effective, summary.referenceDensity());
                final TexelDensityStatus status = TexelDensityAnalyzer.classify(effective, summary.referenceDensity());
                result.put(pair.getKey(), new ModelImageDensity(effective, heat, status));
            }
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Safely analyzes texel density for the active model on {@code cubism} using optional editor
     * pages for atlas scale lookup; returns {@code null} when unavailable or empty.
     *
     * @param cubism Cubism facade
     * @param pages optional open editor pages
     * @param ref parsed reference option
     * @return summary or {@code null}
     */
    public static TexelDensitySummary analyzeActiveModelSafe(
            final CubismFacade cubism, final List<TextureAtlasEditorPage> pages, final ReferenceOption ref) {
        if (cubism == null) {
            return null;
        }
        try {
            final CubismModel model = cubism.model().active();
            return analyzeModelSafe(model, pages, ref);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /**
     * Safely analyzes texel density for an already-resolved {@link CubismModel}; returns
     * {@code null} when texture relations are unavailable or no valid meshes exist.
     *
     * @param model active model
     * @param pages optional open editor pages
     * @param ref parsed reference option
     * @return summary or {@code null}
     */
    public static TexelDensitySummary analyzeModelSafe(
            final CubismModel model, final List<TextureAtlasEditorPage> pages, final ReferenceOption ref) {
        if (model == null) {
            return null;
        }
        final ReferenceOption effectiveRef = ref == null ? ReferenceOption.DEFAULT : ref;
        try {
            final TexelDensitySummary summary = TexelDensityAnalyzer.analyze(
                    model,
                    pages,
                    effectiveRef.customReference(),
                    effectiveRef.useMedian(),
                    TexelDensityAnalyzer.DEFAULT_MAX_OUTLIERS);
            return summary.evaluatedCount() > 0 ? summary : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /**
     * Safely analyzes texel density for {@code turboism.atlas.read} using per-item scales from the
     * snapshot's {@link TextureAtlasLayoutPlan}.
     *
     * @param cubism Cubism facade
     * @param plan current atlas layout plan
     * @param ref parsed reference option
     * @return summary or {@code null}
     */
    public static TexelDensitySummary analyzeActiveModelForPlanSafe(
            final CubismFacade cubism, final TextureAtlasLayoutPlan plan, final ReferenceOption ref) {
        if (cubism == null) {
            return null;
        }
        final ReferenceOption effectiveRef = ref == null ? ReferenceOption.DEFAULT : ref;
        final Map<String, Double> scales = new HashMap<>();
        if (plan != null && !plan.polygonPages().isEmpty()) {
            for (final var page : plan.polygonPages()) {
                for (final var placement : page.placements()) {
                    if (Double.isFinite(placement.scale()) && placement.scale() > 0.0) {
                        scales.put(placement.textureId(), placement.scale());
                    }
                }
            }
        }
        try {
            final CubismModel model = cubism.model().active();
            final TexelDensitySummary summary = TexelDensityAnalyzer.analyzeWithScaleMap(
                    model,
                    scales,
                    effectiveRef.customReference(),
                    effectiveRef.useMedian(),
                    TexelDensityAnalyzer.DEFAULT_MAX_OUTLIERS);
            return summary.evaluatedCount() > 0 ? summary : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }
}
