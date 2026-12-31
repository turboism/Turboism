package dev.turboism.plugin.mcp.geometry.raster;

import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Stateless off-EDT renderer for Cubism skinning and Glue vertex weight heatmaps and per-vertex
 * multi-sector weight pie charts.
 *
 * <p>Operates strictly on immutable snapshots captured on the EDT and projected vertex pixel
 * coordinates from {@link McpMeshRasterizer}, never touching host state or Undo history.</p>
 */
public final class McpWeightOverlayRenderer {

    /** Single-target barycentric gradient heatmap mode. */
    public static final String MODE_SINGLE_GRADIENT = "single_gradient";
    /** Multi-source palette-blended heatmap mode. */
    public static final String MODE_MULTI_PALETTE = "multi_palette";
    /** Source kind for a Glue seam. */
    public static final String KIND_GLUE = "glue";
    /** Source kind for a RotationDeformer skinning influence. */
    public static final String KIND_ROTATION_DEFORMER = "rotation_deformer";

    /** Default heatmap alpha opacity. */
    public static final double DEFAULT_OPACITY = 0.65;
    /** Default vertex pie radius in pixels. */
    public static final double DEFAULT_PIE_RADIUS_PX = 6.0;
    /** Minimum allowed vertex pie radius in pixels. */
    public static final double MIN_PIE_RADIUS_PX = 2.0;
    /** Maximum allowed vertex pie radius in pixels. */
    public static final double MAX_PIE_RADIUS_PX = 24.0;
    /** Default minimum weight threshold. */
    public static final double DEFAULT_MIN_WEIGHT = 0.01;
    /** Default pie vertex sampling stride. */
    public static final int DEFAULT_PIE_STRIDE = 1;
    /** Maximum allowed pie vertex sampling stride. */
    public static final int MAX_PIE_STRIDE = 64;
    /** Default maximum number of vertex pies drawn per frame. */
    public static final int DEFAULT_MAX_PIE_VERTICES = 500;
    /** Hard upper cap for vertex pies drawn per frame. */
    public static final int MAX_PIE_VERTICES_LIMIT = 2000;
    /** Maximum number of Glue IDs allowed in a weight overlay filter. */
    public static final int MAX_FILTER_GLUES = 64;

    static final double MIN_AREA_EPSILON = 1.0e-7;
    static final int MAX_HEATMAP_SHADED_PIXELS = 4_000_000;
    static final float PIE_OUTLINE_STROKE = 1.25F;
    static final Color PIE_OUTLINE_COLOR = new Color(18, 22, 28, 230);
    static final int[] SOURCE_PALETTE = {
        0xE53935, // Red
        0x1E88E5, // Blue
        0x43A047, // Green
        0xFB8C00, // Orange
        0x8E24AA, // Purple
        0x00ACC1, // Cyan
        0xD81B60, // Pink
        0xFDD835, // Yellow
        0x3949AB, // Indigo
        0x00897B, // Teal
        0xF4511E, // Deep Orange
        0x7CB342 // Light Green
    };

    private McpWeightOverlayRenderer() {}

    static void checkCancelled(final Runnable cancellationCheck) {
        if (cancellationCheck != null) {
            cancellationCheck.run();
        }
    }

    /**
     * Configuration for weight heatmap and vertex pie overlays.
     *
     * @param mode optional explicit mode ({@code single_gradient} or {@code multi_palette}), or {@code null} for auto
     * @param glueIds optional Glue ID filter list
     * @param deformerIds optional Deformer ID filter list
     * @param opacity heatmap fill opacity in {@code [0, 1]}
     * @param pieRadiusPx vertex pie radius in pixels
     * @param minWeight minimum weight threshold in {@code [0, 1]}
     * @param pieStride vertex sampling stride ({@code >= 1})
     * @param maxPieVertices deterministic vertex pie budget cap
     * @param applyIntensity whether to scale binding weights by {@code Glue.intensity()}
     */
    public record WeightOverlayConfig(
            String mode,
            List<String> glueIds,
            List<String> deformerIds,
            double opacity,
            double pieRadiusPx,
            double minWeight,
            int pieStride,
            int maxPieVertices,
            boolean applyIntensity) {

        /**
         * Creates a validated {@code WeightOverlayConfig}.
         *
         * @param mode optional explicit mode
         * @param glueIds optional Glue ID filter list
         * @param deformerIds optional Deformer ID filter list
         * @param opacity heatmap fill opacity
         * @param pieRadiusPx vertex pie radius in pixels
         * @param minWeight minimum weight threshold
         * @param pieStride vertex sampling stride
         * @param maxPieVertices vertex pie budget cap
         * @param applyIntensity whether to scale weights by Glue intensity
         */
        public WeightOverlayConfig {
            if (!Double.isFinite(opacity) || opacity < 0.0 || opacity > 1.0) {
                throw new IllegalArgumentException("opacity must be finite and in [0.0, 1.0], got " + opacity);
            }
            if (!Double.isFinite(pieRadiusPx) || pieRadiusPx <= 0.0) {
                throw new IllegalArgumentException("pieRadiusPx must be finite and > 0, got " + pieRadiusPx);
            }
            if (!Double.isFinite(minWeight) || minWeight < 0.0 || minWeight > 1.0) {
                throw new IllegalArgumentException("minWeight must be finite and in [0.0, 1.0], got " + minWeight);
            }
            if (pieStride < 1) {
                throw new IllegalArgumentException("pieStride must be >= 1, got " + pieStride);
            }
            if (maxPieVertices < 0) {
                throw new IllegalArgumentException("maxPieVertices must be >= 0, got " + maxPieVertices);
            }
            glueIds = glueIds == null ? List.of() : List.copyOf(glueIds);
            deformerIds = deformerIds == null ? List.of() : List.copyOf(deformerIds);
        }

        /**
         * Returns the default weight overlay configuration.
         *
         * @return default configuration
         */
        public static WeightOverlayConfig defaults() {
            return new WeightOverlayConfig(
                    null,
                    List.of(),
                    List.of(),
                    DEFAULT_OPACITY,
                    DEFAULT_PIE_RADIUS_PX,
                    DEFAULT_MIN_WEIGHT,
                    DEFAULT_PIE_STRIDE,
                    DEFAULT_MAX_PIE_VERTICES,
                    true);
        }

        /**
         * Returns a copy with resolved deformer filter IDs.
         *
         * @param resolvedDeformerIds resolved deformer IDs
         * @return updated configuration
         */
        public WeightOverlayConfig withDeformerIds(final List<String> resolvedDeformerIds) {
            return new WeightOverlayConfig(
                    mode,
                    glueIds,
                    resolvedDeformerIds,
                    opacity,
                    pieRadiusPx,
                    minWeight,
                    pieStride,
                    maxPieVertices,
                    applyIntensity);
        }

        /**
         * Resolves the effective visualization mode.
         *
         * @return {@link #MODE_SINGLE_GRADIENT} or {@link #MODE_MULTI_PALETTE}
         */
        public String effectiveMode() {
            if (MODE_SINGLE_GRADIENT.equals(mode) || MODE_MULTI_PALETTE.equals(mode)) {
                return mode;
            }
            if (glueIds.size() == 1 || deformerIds.size() == 1) {
                return MODE_SINGLE_GRADIENT;
            }
            return MODE_MULTI_PALETTE;
        }

        /**
         * Serializes this configuration to a JSON-encodable map.
         *
         * @return map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("mode", effectiveMode());
            out.put("glueIds", glueIds);
            out.put("deformerIds", deformerIds);
            out.put("opacity", opacity);
            out.put("pieRadiusPx", pieRadiusPx);
            out.put("minWeight", minWeight);
            out.put("pieStride", pieStride);
            out.put("maxPieVertices", maxPieVertices);
            out.put("applyIntensity", applyIntensity);
            return Map.copyOf(out);
        }
    }

    /**
     * Immutable EDT snapshot of one Cubism Glue relation and its associated RotationDeformer endpoints.
     *
     * @param id Glue ID
     * @param name Glue display name
     * @param intensity Glue intensity in {@code [0, 1]}
     * @param drawableAId source ArtMesh ID
     * @param drawableBId destination ArtMesh ID
     * @param deformerAId nearest ancestor RotationDeformer ID for {@code drawableA}, or {@code null}
     * @param deformerAName nearest ancestor RotationDeformer name for {@code drawableA}, or {@code null}
     * @param deformerBId nearest ancestor RotationDeformer ID for {@code drawableB}, or {@code null}
     * @param deformerBName nearest ancestor RotationDeformer name for {@code drawableB}, or {@code null}
     * @param bindings immutable list of per-vertex A/B weight bindings
     */
    public record GlueWeightRecord(
            String id,
            String name,
            float intensity,
            String drawableAId,
            String drawableBId,
            String deformerAId,
            String deformerAName,
            String deformerBId,
            String deformerBName,
            List<GlueVertexBinding> bindings) {

        /**
         * Creates an immutable {@code GlueWeightRecord}.
         *
         * @param id Glue ID
         * @param name Glue display name
         * @param intensity Glue intensity
         * @param drawableAId source ArtMesh ID
         * @param drawableBId destination ArtMesh ID
         * @param deformerAId nearest ancestor RotationDeformer ID for drawable A
         * @param deformerAName nearest ancestor RotationDeformer name for drawable A
         * @param deformerBId nearest ancestor RotationDeformer ID for drawable B
         * @param deformerBName nearest ancestor RotationDeformer name for drawable B
         * @param bindings vertex bindings
         */
        public GlueWeightRecord {
            bindings = bindings == null ? List.of() : List.copyOf(bindings);
        }
    }

    /**
     * Immutable EDT snapshot of all relevant Glue weight bindings for off-EDT rendering.
     *
     * @param providerVersion exact Cubism Editor version of the Glue provider
     * @param glues immutable list of captured Glue weight records
     */
    public record WeightSnapshot(String providerVersion, List<GlueWeightRecord> glues) {

        /**
         * Creates an immutable {@code WeightSnapshot}.
         *
         * @param providerVersion exact Editor version
         * @param glues captured Glue weight records
         */
        public WeightSnapshot {
            glues = glues == null ? List.of() : List.copyOf(glues);
        }
    }

    /**
     * One deterministic palette entry mapping a Glue or RotationDeformer source to an RGB color.
     *
     * @param sourceId Glue or RotationDeformer ID
     * @param name display name
     * @param kind {@link #KIND_GLUE} or {@link #KIND_ROTATION_DEFORMER}
     * @param r red channel {@code [0, 255]}
     * @param g green channel {@code [0, 255]}
     * @param b blue channel {@code [0, 255]}
     */
    public record PaletteEntry(String sourceId, String name, String kind, int r, int g, int b) {

        /**
         * Returns the hex color string {@code #RRGGBB}.
         *
         * @return hex color
         */
        public String hex() {
            return String.format(Locale.ROOT, "#%02X%02X%02X", r, g, b);
        }

        /**
         * Serializes this palette entry to a JSON-encodable map.
         *
         * @return map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("sourceId", sourceId);
            out.put("name", name);
            out.put("kind", kind);
            out.put("rgb", List.of(r, g, b));
            out.put("hex", hex());
            return Map.copyOf(out);
        }
    }

    /**
     * Structured diagnostic summary of rendered skinning/Glue weights, aligned with {@code SkinWeightReport}.
     *
     * @param mode effective mode ({@code single_gradient} or {@code multi_palette})
     * @param palette deterministic influence-source palette legend
     * @param evaluatedVertexCount total vertices inspected across candidate meshes
     * @param positiveVertexCount vertices with weight above {@code minWeight}
     * @param multiSourceVertexCount vertices influenced by 2 or more distinct sources above {@code minWeight}
     * @param renderedPieCount number of vertex weight pies drawn
     * @param sampledPieStride effective deterministic sampling stride used for pies
     * @param minWeight minimum positive vertex weight observed (or {@code 0.0} when none)
     * @param maxWeight maximum vertex weight observed (or {@code 0.0} when none)
     * @param matchedGlueIds unique matched Glue IDs in deterministic order
     * @param seamBindingCount number of vertex-pair bindings matched on rendered meshes
     * @param providerVersion exact Cubism Editor version of the Glue provider
     */
    public record WeightSummary(
            String mode,
            List<PaletteEntry> palette,
            int evaluatedVertexCount,
            int positiveVertexCount,
            int multiSourceVertexCount,
            int renderedPieCount,
            int sampledPieStride,
            double minWeight,
            double maxWeight,
            List<String> matchedGlueIds,
            int seamBindingCount,
            String providerVersion) {

        /**
         * Creates an immutable {@code WeightSummary}.
         *
         * @param mode effective mode
         * @param palette palette entries
         * @param evaluatedVertexCount total vertices inspected
         * @param positiveVertexCount vertices with positive weight
         * @param multiSourceVertexCount vertices with 2+ influence sources
         * @param renderedPieCount number of pies drawn
         * @param sampledPieStride effective pie stride
         * @param minWeight minimum positive weight
         * @param maxWeight maximum weight
         * @param matchedGlueIds matched Glue IDs
         * @param seamBindingCount matched seam binding count
         * @param providerVersion Glue provider version
         */
        public WeightSummary {
            palette = palette == null ? List.of() : List.copyOf(palette);
            matchedGlueIds = matchedGlueIds == null ? List.of() : List.copyOf(matchedGlueIds);
        }

        /**
         * Serializes this summary to a JSON-encodable map.
         *
         * @return map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("mode", mode);
            out.put("palette", palette.stream().map(PaletteEntry::toMap).toList());
            out.put("evaluatedVertexCount", evaluatedVertexCount);
            out.put("positiveVertexCount", positiveVertexCount);
            out.put("multiSourceVertexCount", multiSourceVertexCount);
            out.put("renderedPieCount", renderedPieCount);
            out.put("sampledPieStride", sampledPieStride);
            out.put("minWeight", minWeight);
            out.put("maxWeight", maxWeight);
            out.put("matchedGlueIds", matchedGlueIds);
            out.put("seamBindingCount", seamBindingCount);
            out.put("providerVersion", providerVersion);
            return Collections.unmodifiableMap(out);
        }
    }

    /** Prepared per-mesh vertex weights ready for heatmap and pie passes. */
    static final class PreparedWeights {
        final String mode;
        final WeightOverlayConfig config;
        final List<PaletteEntry> palette;
        final Map<String, MeshVertexWeights> weightsByMeshId;
        final int evaluatedVertexCount;
        final int positiveVertexCount;
        final int multiSourceVertexCount;
        final double minWeight;
        final double maxWeight;
        final List<String> matchedGlueIds;
        final int seamBindingCount;
        final String providerVersion;
        int renderedPieCount;
        int sampledPieStride;

        PreparedWeights(
                final String mode,
                final WeightOverlayConfig config,
                final List<PaletteEntry> palette,
                final Map<String, MeshVertexWeights> weightsByMeshId,
                final int evaluatedVertexCount,
                final int positiveVertexCount,
                final int multiSourceVertexCount,
                final double minWeight,
                final double maxWeight,
                final List<String> matchedGlueIds,
                final int seamBindingCount,
                final String providerVersion) {
            this.mode = mode;
            this.config = config;
            this.palette = List.copyOf(palette);
            this.weightsByMeshId = weightsByMeshId;
            this.evaluatedVertexCount = evaluatedVertexCount;
            this.positiveVertexCount = positiveVertexCount;
            this.multiSourceVertexCount = multiSourceVertexCount;
            this.minWeight = minWeight;
            this.maxWeight = maxWeight;
            this.matchedGlueIds = List.copyOf(matchedGlueIds);
            this.seamBindingCount = seamBindingCount;
            this.providerVersion = providerVersion;
            this.renderedPieCount = 0;
            this.sampledPieStride = config.pieStride();
        }

        WeightSummary toSummary() {
            return new WeightSummary(
                    mode,
                    palette,
                    evaluatedVertexCount,
                    positiveVertexCount,
                    multiSourceVertexCount,
                    renderedPieCount,
                    sampledPieStride,
                    minWeight,
                    maxWeight,
                    matchedGlueIds,
                    seamBindingCount,
                    providerVersion);
        }
    }

    /** Per-vertex sparse source-weight accumulation for one projected mesh. */
    static final class MeshVertexWeights {
        final int vertexCount;
        // Indexed by vertexIndex -> map of sourceIndex -> accumulated weight in [0, 1]
        final List<Map<Integer, Double>> perVertex;

        MeshVertexWeights(final int vertexCount) {
            this.vertexCount = vertexCount;
            this.perVertex = new ArrayList<>(vertexCount);
            for (int i = 0; i < vertexCount; i++) {
                this.perVertex.add(null);
            }
        }

        void addWeight(final int vertexIndex, final int sourceIndex, final double weight) {
            if (vertexIndex < 0 || vertexIndex >= vertexCount || !(weight > 0.0)) {
                return;
            }
            Map<Integer, Double> map = perVertex.get(vertexIndex);
            if (map == null) {
                map = new LinkedHashMap<>();
                perVertex.set(vertexIndex, map);
            }
            final double merged = McpWeightOverlayDrawingSupport.clamp01(map.getOrDefault(sourceIndex, 0.0) + weight);
            map.put(sourceIndex, merged);
        }

        Map<Integer, Double> weightsAt(final int vertexIndex) {
            if (vertexIndex < 0 || vertexIndex >= vertexCount) {
                return null;
            }
            return perVertex.get(vertexIndex);
        }
    }

    /**
     * Resolves influence sources, deterministic palette colors, and per-vertex weight tables for
     * the projected inspect meshes.
     */
    static PreparedWeights prepare(
            final List<McpMeshRasterizer.ProjectedInspectMesh> projectedMeshes,
            final WeightSnapshot snapshot,
            final WeightOverlayConfig rawConfig,
            final boolean targetOnly,
            final Runnable cancellationCheck) {
        final WeightOverlayConfig config = rawConfig == null ? WeightOverlayConfig.defaults() : rawConfig;
        final String effectiveMode = config.effectiveMode();
        final String providerVersion = snapshot == null ? null : snapshot.providerVersion();

        final Map<String, Integer> vertexCountByMesh = new LinkedHashMap<>();
        int evaluatedVertexCount = 0;
        for (McpMeshRasterizer.ProjectedInspectMesh pm : projectedMeshes) {
            if (targetOnly && !pm.mesh().isTarget()) {
                continue;
            }
            final String meshId = pm.mesh().renderMesh().id();
            vertexCountByMesh.putIfAbsent(meshId, pm.vertexCount());
            evaluatedVertexCount += pm.vertexCount();
        }

        if (snapshot == null || snapshot.glues().isEmpty() || vertexCountByMesh.isEmpty()) {
            return new PreparedWeights(
                    effectiveMode,
                    config,
                    List.of(),
                    Map.of(),
                    evaluatedVertexCount,
                    0,
                    0,
                    0.0,
                    0.0,
                    List.of(),
                    0,
                    providerVersion);
        }

        final Set<String> glueFilter = config.glueIds().isEmpty() ? Set.of() : Set.copyOf(config.glueIds());
        final Set<String> deformerFilter = config.deformerIds().isEmpty() ? Set.of() : Set.copyOf(config.deformerIds());
        final boolean explicitGlueOnly = !glueFilter.isEmpty() && deformerFilter.isEmpty();

        final List<PaletteEntry> palette = new ArrayList<>();
        final Map<String, Integer> sourceIndexByKey = new LinkedHashMap<>();
        final Map<String, MeshVertexWeights> weightsByMesh = new LinkedHashMap<>();
        final Set<String> matchedGlueIds = new LinkedHashSet<>();
        int seamBindingCount = 0;

        for (GlueWeightRecord glue : snapshot.glues()) {
            checkCancelled(cancellationCheck);
            if (!glueFilter.isEmpty() && !glueFilter.contains(glue.id())) {
                continue;
            }
            final boolean meshAIncluded = vertexCountByMesh.containsKey(glue.drawableAId());
            final boolean meshBIncluded = vertexCountByMesh.containsKey(glue.drawableBId());
            if (!meshAIncluded && !meshBIncluded) {
                continue;
            }

            final boolean hasDistinctRotDeformers = glue.deformerAId() != null
                    && glue.deformerBId() != null
                    && !glue.deformerAId().equals(glue.deformerBId());
            final boolean useDeformerSources =
                    !explicitGlueOnly && (!deformerFilter.isEmpty() || hasDistinctRotDeformers);

            if (!deformerFilter.isEmpty()) {
                final boolean matchesA = glue.deformerAId() != null && deformerFilter.contains(glue.deformerAId());
                final boolean matchesB = glue.deformerBId() != null && deformerFilter.contains(glue.deformerBId());
                if (!matchesA && !matchesB) {
                    continue;
                }
            }

            final double intensityScale =
                    config.applyIntensity() ? McpWeightOverlayDrawingSupport.clamp01(glue.intensity()) : 1.0;
            boolean glueContributed = false;

            if (useDeformerSources) {
                final boolean allowA = glue.deformerAId() != null
                        && (deformerFilter.isEmpty() || deformerFilter.contains(glue.deformerAId()));
                final boolean allowB = glue.deformerBId() != null
                        && (deformerFilter.isEmpty() || deformerFilter.contains(glue.deformerBId()));
                int srcA = -1;
                int srcB = -1;

                final MeshVertexWeights weightsA = meshAIncluded
                        ? weightsByMesh.computeIfAbsent(
                                glue.drawableAId(), id -> new MeshVertexWeights(vertexCountByMesh.get(id)))
                        : null;
                final MeshVertexWeights weightsB = meshBIncluded
                        ? weightsByMesh.computeIfAbsent(
                                glue.drawableBId(), id -> new MeshVertexWeights(vertexCountByMesh.get(id)))
                        : null;

                int bindingIdx = 0;
                for (GlueVertexBinding b : glue.bindings()) {
                    if ((bindingIdx++ & 255) == 0) {
                        checkCancelled(cancellationCheck);
                    }
                    final double wA = McpWeightOverlayDrawingSupport.clamp01(b.weightA() * intensityScale);
                    final double wB = McpWeightOverlayDrawingSupport.clamp01(b.weightB() * intensityScale);
                    boolean bindingMatched = false;
                    if (weightsA != null && b.vertexIndexA() >= 0 && b.vertexIndexA() < weightsA.vertexCount) {
                        if (allowA && wA > 0.0) {
                            if (srcA < 0) {
                                srcA = McpWeightOverlayDrawingSupport.registerSource(
                                        palette,
                                        sourceIndexByKey,
                                        glue.deformerAId(),
                                        glue.deformerAName() != null ? glue.deformerAName() : glue.deformerAId(),
                                        KIND_ROTATION_DEFORMER);
                            }
                            weightsA.addWeight(b.vertexIndexA(), srcA, wA);
                            bindingMatched = true;
                        }
                        if (allowB && wB > 0.0) {
                            if (srcB < 0) {
                                srcB = McpWeightOverlayDrawingSupport.registerSource(
                                        palette,
                                        sourceIndexByKey,
                                        glue.deformerBId(),
                                        glue.deformerBName() != null ? glue.deformerBName() : glue.deformerBId(),
                                        KIND_ROTATION_DEFORMER);
                            }
                            weightsA.addWeight(b.vertexIndexA(), srcB, wB);
                            bindingMatched = true;
                        }
                    }
                    if (weightsB != null && b.vertexIndexB() >= 0 && b.vertexIndexB() < weightsB.vertexCount) {
                        if (allowA && wA > 0.0) {
                            if (srcA < 0) {
                                srcA = McpWeightOverlayDrawingSupport.registerSource(
                                        palette,
                                        sourceIndexByKey,
                                        glue.deformerAId(),
                                        glue.deformerAName() != null ? glue.deformerAName() : glue.deformerAId(),
                                        KIND_ROTATION_DEFORMER);
                            }
                            weightsB.addWeight(b.vertexIndexB(), srcA, wA);
                            bindingMatched = true;
                        }
                        if (allowB && wB > 0.0) {
                            if (srcB < 0) {
                                srcB = McpWeightOverlayDrawingSupport.registerSource(
                                        palette,
                                        sourceIndexByKey,
                                        glue.deformerBId(),
                                        glue.deformerBName() != null ? glue.deformerBName() : glue.deformerBId(),
                                        KIND_ROTATION_DEFORMER);
                            }
                            weightsB.addWeight(b.vertexIndexB(), srcB, wB);
                            bindingMatched = true;
                        }
                    }
                    if (bindingMatched) {
                        seamBindingCount++;
                        glueContributed = true;
                    }
                }
            } else {
                int srcGlue = -1;
                final MeshVertexWeights weightsA = meshAIncluded
                        ? weightsByMesh.computeIfAbsent(
                                glue.drawableAId(), id -> new MeshVertexWeights(vertexCountByMesh.get(id)))
                        : null;
                final MeshVertexWeights weightsB = meshBIncluded
                        ? weightsByMesh.computeIfAbsent(
                                glue.drawableBId(), id -> new MeshVertexWeights(vertexCountByMesh.get(id)))
                        : null;
                int bindingIdx = 0;
                for (GlueVertexBinding b : glue.bindings()) {
                    if ((bindingIdx++ & 255) == 0) {
                        checkCancelled(cancellationCheck);
                    }
                    final double wA = McpWeightOverlayDrawingSupport.clamp01(b.weightA() * intensityScale);
                    final double wB = McpWeightOverlayDrawingSupport.clamp01(b.weightB() * intensityScale);
                    boolean bindingMatched = false;
                    if (weightsA != null
                            && b.vertexIndexA() >= 0
                            && b.vertexIndexA() < weightsA.vertexCount
                            && wA > 0.0) {
                        if (srcGlue < 0) {
                            srcGlue = McpWeightOverlayDrawingSupport.registerSource(
                                    palette,
                                    sourceIndexByKey,
                                    glue.id(),
                                    glue.name() != null ? glue.name() : glue.id(),
                                    KIND_GLUE);
                        }
                        weightsA.addWeight(b.vertexIndexA(), srcGlue, wA);
                        bindingMatched = true;
                    }
                    if (weightsB != null
                            && b.vertexIndexB() >= 0
                            && b.vertexIndexB() < weightsB.vertexCount
                            && wB > 0.0) {
                        if (srcGlue < 0) {
                            srcGlue = McpWeightOverlayDrawingSupport.registerSource(
                                    palette,
                                    sourceIndexByKey,
                                    glue.id(),
                                    glue.name() != null ? glue.name() : glue.id(),
                                    KIND_GLUE);
                        }
                        weightsB.addWeight(b.vertexIndexB(), srcGlue, wB);
                        bindingMatched = true;
                    }
                    if (bindingMatched) {
                        seamBindingCount++;
                        glueContributed = true;
                    }
                }
            }

            if (glueContributed) {
                matchedGlueIds.add(glue.id());
            }
        }

        // In single_gradient mode with multiple sources, focus on the primary (index 0) source.
        final boolean singleSourceOnly = MODE_SINGLE_GRADIENT.equals(effectiveMode) && palette.size() > 1;
        final List<PaletteEntry> effectivePalette = singleSourceOnly ? List.of(palette.get(0)) : List.copyOf(palette);

        int positiveVertexCount = 0;
        int multiSourceVertexCount = 0;
        double minWeight = Double.POSITIVE_INFINITY;
        double maxWeight = 0.0;
        final double minThreshold = config.minWeight();

        for (MeshVertexWeights mw : weightsByMesh.values()) {
            checkCancelled(cancellationCheck);
            for (int v = 0; v < mw.vertexCount; v++) {
                if ((v & 1023) == 0) {
                    checkCancelled(cancellationCheck);
                }
                final Map<Integer, Double> vw = mw.weightsAt(v);
                if (vw == null || vw.isEmpty()) {
                    continue;
                }
                if (singleSourceOnly) {
                    final Double primary = vw.get(0);
                    if (primary != null && primary > 0.0 && primary >= minThreshold) {
                        positiveVertexCount++;
                        minWeight = Math.min(minWeight, primary);
                        maxWeight = Math.max(maxWeight, primary);
                    }
                } else {
                    int activeSources = 0;
                    double vertexMax = 0.0;
                    double vertexMin = Double.POSITIVE_INFINITY;
                    for (double w : vw.values()) {
                        if (w > 0.0 && w >= minThreshold) {
                            activeSources++;
                            vertexMin = Math.min(vertexMin, w);
                            vertexMax = Math.max(vertexMax, w);
                        }
                    }
                    if (activeSources > 0) {
                        positiveVertexCount++;
                        if (activeSources >= 2) {
                            multiSourceVertexCount++;
                        }
                        minWeight = Math.min(minWeight, vertexMin);
                        maxWeight = Math.max(maxWeight, vertexMax);
                    }
                }
            }
        }

        return new PreparedWeights(
                effectiveMode,
                config,
                effectivePalette,
                weightsByMesh,
                evaluatedVertexCount,
                positiveVertexCount,
                multiSourceVertexCount,
                Double.isFinite(minWeight) ? minWeight : 0.0,
                maxWeight,
                List.copyOf(matchedGlueIds),
                seamBindingCount,
                providerVersion);
    }
}
