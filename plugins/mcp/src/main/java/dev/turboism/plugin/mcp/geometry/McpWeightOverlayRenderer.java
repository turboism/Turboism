package dev.turboism.plugin.mcp.geometry;

import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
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

    private static final double MIN_AREA_EPSILON = 1.0e-7;
    private static final int MAX_HEATMAP_SHADED_PIXELS = 4_000_000;
    private static final float PIE_OUTLINE_STROKE = 1.25F;
    private static final Color PIE_OUTLINE_COLOR = new Color(18, 22, 28, 230);
    private static final int[] SOURCE_PALETTE = {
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

    private static void checkCancelled(final Runnable cancellationCheck) {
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
            final double merged = clamp01(map.getOrDefault(sourceIndex, 0.0) + weight);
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

            final double intensityScale = config.applyIntensity() ? clamp01(glue.intensity()) : 1.0;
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
                    final double wA = clamp01(b.weightA() * intensityScale);
                    final double wB = clamp01(b.weightB() * intensityScale);
                    boolean bindingMatched = false;
                    if (weightsA != null && b.vertexIndexA() >= 0 && b.vertexIndexA() < weightsA.vertexCount) {
                        if (allowA && wA > 0.0) {
                            if (srcA < 0) {
                                srcA = registerSource(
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
                                srcB = registerSource(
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
                                srcA = registerSource(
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
                                srcB = registerSource(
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
                    final double wA = clamp01(b.weightA() * intensityScale);
                    final double wB = clamp01(b.weightB() * intensityScale);
                    boolean bindingMatched = false;
                    if (weightsA != null
                            && b.vertexIndexA() >= 0
                            && b.vertexIndexA() < weightsA.vertexCount
                            && wA > 0.0) {
                        if (srcGlue < 0) {
                            srcGlue = registerSource(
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
                            srcGlue = registerSource(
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

    /**
     * Renders barycentric-interpolated single-target gradient or multi-source palette-blended
     * weight heatmaps directly onto {@code image} in the projected pixel coordinate space.
     */
    static void drawWeightHeatmap(
            final BufferedImage image,
            final List<McpMeshRasterizer.ProjectedInspectMesh> meshes,
            final PreparedWeights prepared,
            final boolean targetOnly,
            final Runnable cancellationCheck) {
        if (prepared.palette.isEmpty() || prepared.positiveVertexCount == 0) {
            return;
        }
        final double overlayOpacity = clamp01(prepared.config.opacity());
        if (overlayOpacity <= 0.0) {
            return;
        }

        final int width = image.getWidth();
        final int height = image.getHeight();
        final int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
        final int pixelBudget =
                (int) Math.min(MAX_HEATMAP_SHADED_PIXELS, Math.max((long) width * (long) height * 4L, 65_536L));
        int shadedPixels = 0;

        final boolean singleGradient = MODE_SINGLE_GRADIENT.equals(prepared.mode);
        final double minThreshold = prepared.config.minWeight();

        // Pre-unpack palette RGB channels in [0, 1].
        final int paletteSize = prepared.palette.size();
        final double[] palR = new double[paletteSize];
        final double[] palG = new double[paletteSize];
        final double[] palB = new double[paletteSize];
        for (int i = 0; i < paletteSize; i++) {
            final PaletteEntry entry = prepared.palette.get(i);
            palR[i] = entry.r() / 255.0;
            palG[i] = entry.g() / 255.0;
            palB[i] = entry.b() / 255.0;
        }

        for (McpMeshRasterizer.ProjectedInspectMesh pm : meshes) {
            checkCancelled(cancellationCheck);
            if (shadedPixels >= pixelBudget) {
                break;
            }
            if (targetOnly && !pm.mesh().isTarget()) {
                continue;
            }
            final MeshVertexWeights mw =
                    prepared.weightsByMeshId.get(pm.mesh().renderMesh().id());
            if (mw == null) {
                continue;
            }
            final int[] indices = pm.mesh().renderMesh().indices();
            if (indices.length < 3) {
                continue;
            }
            final int vCount = pm.vertexCount();
            final double[] vWeight = new double[vCount];
            final double[] vPremulR = singleGradient ? null : new double[vCount];
            final double[] vPremulG = singleGradient ? null : new double[vCount];
            final double[] vPremulB = singleGradient ? null : new double[vCount];

            for (int v = 0; v < vCount; v++) {
                if ((v & 1023) == 0) {
                    checkCancelled(cancellationCheck);
                }
                final Map<Integer, Double> vw = mw.weightsAt(v);
                if (vw == null || vw.isEmpty()) {
                    continue;
                }
                if (singleGradient) {
                    vWeight[v] = clamp01(vw.getOrDefault(0, 0.0));
                } else {
                    double wSum = 0.0;
                    double rSum = 0.0;
                    double gSum = 0.0;
                    double bSum = 0.0;
                    for (Map.Entry<Integer, Double> e : vw.entrySet()) {
                        final int srcIdx = e.getKey();
                        final double w = e.getValue();
                        if (srcIdx >= 0 && srcIdx < paletteSize && w > 0.0 && w >= minThreshold) {
                            wSum += w;
                            rSum += w * palR[srcIdx];
                            gSum += w * palG[srcIdx];
                            bSum += w * palB[srcIdx];
                        }
                    }
                    vWeight[v] = wSum;
                    vPremulR[v] = rSum;
                    vPremulG[v] = gSum;
                    vPremulB[v] = bSum;
                }
            }

            final double[] sx = pm.sx();
            final double[] sy = pm.sy();
            int triCount = 0;
            for (int t = 0; t + 2 < indices.length && shadedPixels < pixelBudget; t += 3) {
                if ((triCount++ & 63) == 0) {
                    checkCancelled(cancellationCheck);
                }
                final int i0 = indices[t];
                final int i1 = indices[t + 1];
                final int i2 = indices[t + 2];
                if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vCount || i1 >= vCount || i2 >= vCount) {
                    continue;
                }
                final double wt0 = vWeight[i0];
                final double wt1 = vWeight[i1];
                final double wt2 = vWeight[i2];
                if ((!(wt0 > 0.0) && !(wt1 > 0.0) && !(wt2 > 0.0))
                        || (wt0 < minThreshold && wt1 < minThreshold && wt2 < minThreshold)) {
                    continue;
                }

                final double x0 = sx[i0];
                final double y0 = sy[i0];
                final double x1 = sx[i1];
                final double y1 = sy[i1];
                final double x2 = sx[i2];
                final double y2 = sy[i2];
                final double area = edgeFunction(x0, y0, x1, y1, x2, y2);
                if (!Double.isFinite(area) || Math.abs(area) < MIN_AREA_EPSILON) {
                    continue;
                }
                final double triMinX = Math.min(x0, Math.min(x1, x2));
                final double triMaxX = Math.max(x0, Math.max(x1, x2));
                final double triMinY = Math.min(y0, Math.min(y1, y2));
                final double triMaxY = Math.max(y0, Math.max(y1, y2));
                if (triMaxX < 0 || triMinX > width - 1 || triMaxY < 0 || triMinY > height - 1) {
                    continue;
                }

                final int minPx = clampInt((int) Math.floor(triMinX), 0, width - 1);
                final int maxPx = clampInt((int) Math.ceil(triMaxX), 0, width - 1);
                final int minPy = clampInt((int) Math.floor(triMinY), 0, height - 1);
                final int maxPy = clampInt((int) Math.ceil(triMaxY), 0, height - 1);
                final double invArea = 1.0 / area;

                for (int py = minPy; py <= maxPy && shadedPixels < pixelBudget; py++) {
                    if ((py & 15) == 0) {
                        checkCancelled(cancellationCheck);
                    }
                    final double sampleY = py + 0.5;
                    final int rowOffset = py * width;
                    for (int px = minPx; px <= maxPx && shadedPixels < pixelBudget; px++) {
                        final double sampleX = px + 0.5;
                        final double b0 = edgeFunction(x1, y1, x2, y2, sampleX, sampleY) * invArea;
                        if (b0 < -MIN_AREA_EPSILON) {
                            continue;
                        }
                        final double b1 = edgeFunction(x2, y2, x0, y0, sampleX, sampleY) * invArea;
                        if (b1 < -MIN_AREA_EPSILON) {
                            continue;
                        }
                        final double b2 = 1.0 - b0 - b1;
                        if (b2 < -MIN_AREA_EPSILON) {
                            continue;
                        }

                        final double interpWeight = b0 * wt0 + b1 * wt1 + b2 * wt2;
                        if (!(interpWeight > 0.0) || interpWeight < minThreshold) {
                            continue;
                        }

                        final double srcR;
                        final double srcG;
                        final double srcB;
                        final double srcA;
                        if (singleGradient) {
                            final double clamped = clamp01(interpWeight);
                            final double[] rgb = singleGradientRgb(clamped);
                            srcR = rgb[0];
                            srcG = rgb[1];
                            srcB = rgb[2];
                            srcA = overlayOpacity * (0.35 + 0.65 * clamped);
                        } else {
                            final double invW = 1.0 / interpWeight;
                            srcR = clamp01((b0 * vPremulR[i0] + b1 * vPremulR[i1] + b2 * vPremulR[i2]) * invW);
                            srcG = clamp01((b0 * vPremulG[i0] + b1 * vPremulG[i1] + b2 * vPremulG[i2]) * invW);
                            srcB = clamp01((b0 * vPremulB[i0] + b1 * vPremulB[i1] + b2 * vPremulB[i2]) * invW);
                            srcA = overlayOpacity * clamp01(interpWeight);
                        }

                        final int idx = rowOffset + px;
                        pixels[idx] = blendSourceOver(pixels[idx], srcR, srcG, srcB, srcA);
                        shadedPixels++;
                    }
                }
            }
        }

        image.setRGB(0, 0, width, height, pixels, 0, width);
    }

    /**
     * Draws multi-sector per-vertex weight pie charts with dark circular outlines at exact
     * projected vertex pixel coordinates {@code (sx[i], sy[i])}.
     */
    static void drawWeightPies(
            final BufferedImage image,
            final List<McpMeshRasterizer.ProjectedInspectMesh> meshes,
            final PreparedWeights prepared,
            final boolean targetOnly,
            final Runnable cancellationCheck) {
        if (prepared.palette.isEmpty() || prepared.positiveVertexCount == 0) {
            prepared.renderedPieCount = 0;
            return;
        }

        final int width = image.getWidth();
        final int height = image.getHeight();
        final double radius = prepared.config.pieRadiusPx();
        final double minThreshold = prepared.config.minWeight();
        final boolean singleGradient = MODE_SINGLE_GRADIENT.equals(prepared.mode);

        // Collect all in-viewport candidate vertices deterministically before applying stride/budget.
        final List<PieCandidate> candidates = new ArrayList<>();
        for (McpMeshRasterizer.ProjectedInspectMesh pm : meshes) {
            checkCancelled(cancellationCheck);
            if (targetOnly && !pm.mesh().isTarget()) {
                continue;
            }
            final MeshVertexWeights mw =
                    prepared.weightsByMeshId.get(pm.mesh().renderMesh().id());
            if (mw == null) {
                continue;
            }
            final double[] sx = pm.sx();
            final double[] sy = pm.sy();
            for (int v = 0; v < pm.vertexCount(); v++) {
                if ((v & 1023) == 0) {
                    checkCancelled(cancellationCheck);
                }
                final double vx = sx[v];
                final double vy = sy[v];
                if (!Double.isFinite(vx)
                        || !Double.isFinite(vy)
                        || vx < -radius
                        || vx > width + radius
                        || vy < -radius
                        || vy > height + radius) {
                    continue;
                }
                final Map<Integer, Double> vw = mw.weightsAt(v);
                if (vw == null || vw.isEmpty()) {
                    continue;
                }
                final List<PieSlice> slices = collectSlices(vw, prepared.palette.size(), minThreshold, singleGradient);
                if (!slices.isEmpty()) {
                    candidates.add(new PieCandidate(vx, vy, slices));
                }
            }
        }

        if (candidates.isEmpty()) {
            prepared.renderedPieCount = 0;
            return;
        }

        final int requestedStride = Math.max(1, prepared.config.pieStride());
        final int maxPies = Math.min(MAX_PIE_VERTICES_LIMIT, prepared.config.maxPieVertices());
        if (maxPies <= 0) {
            prepared.renderedPieCount = 0;
            return;
        }
        final int effectiveStride =
                Math.max(requestedStride, (int) Math.ceil((double) candidates.size() / (double) maxPies));
        prepared.sampledPieStride = effectiveStride;

        final Color[] paletteColors = new Color[prepared.palette.size()];
        for (int i = 0; i < prepared.palette.size(); i++) {
            final PaletteEntry e = prepared.palette.get(i);
            paletteColors[i] = new Color(e.r(), e.g(), e.b(), 235);
        }

        int drawn = 0;
        final Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            final double diameter = radius * 2.0;
            final BasicStroke outlineStroke = new BasicStroke(PIE_OUTLINE_STROKE);
            for (int idx = 0; idx < candidates.size() && drawn < maxPies; idx += effectiveStride) {
                if ((drawn & 63) == 0) {
                    checkCancelled(cancellationCheck);
                }
                final PieCandidate c = candidates.get(idx);
                final double x = c.vx - radius;
                final double y = c.vy - radius;
                double total = 0.0;
                for (PieSlice s : c.slices) {
                    total += s.weight;
                }
                if (total <= 0.0) {
                    continue;
                }
                if (c.slices.size() == 1) {
                    g.setColor(paletteColors[c.slices.get(0).sourceIndex]);
                    g.fill(new Ellipse2D.Double(x, y, diameter, diameter));
                } else {
                    double startAngle = 90.0;
                    for (int sIdx = 0; sIdx < c.slices.size(); sIdx++) {
                        final PieSlice slice = c.slices.get(sIdx);
                        final double sweep = (sIdx == c.slices.size() - 1)
                                ? (90.0 - 360.0 - startAngle)
                                : -(slice.weight / total) * 360.0;
                        g.setColor(paletteColors[slice.sourceIndex]);
                        g.fill(new Arc2D.Double(x, y, diameter, diameter, startAngle, sweep, Arc2D.PIE));
                        startAngle += sweep;
                    }
                }
                g.setStroke(outlineStroke);
                g.setColor(PIE_OUTLINE_COLOR);
                g.draw(new Ellipse2D.Double(x, y, diameter, diameter));
                drawn++;
            }
        } finally {
            g.dispose();
        }
        prepared.renderedPieCount = drawn;
    }

    /**
     * Maps a normalized scalar weight in {@code [0, 1]} to a smooth blue-cyan-green-yellow-red RGB
     * tuple in {@code [0, 1]}.
     *
     * @param weight scalar weight in {@code [0, 1]}
     * @return 3-element {@code {r, g, b}} array
     */
    static double[] singleGradientRgb(final double weight) {
        final double w = clamp01(weight);
        final double r;
        final double g;
        final double b;
        if (w < 0.25) {
            final double t = w / 0.25;
            r = 0.12 * (1.0 - t) + 0.05 * t;
            g = 0.35 * (1.0 - t) + 0.75 * t;
            b = 0.92 * (1.0 - t) + 0.92 * t;
        } else if (w < 0.5) {
            final double t = (w - 0.25) / 0.25;
            r = 0.05 * (1.0 - t) + 0.20 * t;
            g = 0.75 * (1.0 - t) + 0.85 * t;
            b = 0.92 * (1.0 - t) + 0.32 * t;
        } else if (w < 0.75) {
            final double t = (w - 0.5) / 0.25;
            r = 0.20 * (1.0 - t) + 0.98 * t;
            g = 0.85 * (1.0 - t) + 0.78 * t;
            b = 0.32 * (1.0 - t) + 0.08 * t;
        } else {
            final double t = (w - 0.75) / 0.25;
            r = 0.98 * (1.0 - t) + 0.92 * t;
            g = 0.78 * (1.0 - t) + 0.16 * t;
            b = 0.08 * (1.0 - t) + 0.14 * t;
        }
        return new double[] {r, g, b};
    }

    private static List<PieSlice> collectSlices(
            final Map<Integer, Double> vw,
            final int paletteSize,
            final double minThreshold,
            final boolean singleGradient) {
        final List<PieSlice> slices = new ArrayList<>();
        if (singleGradient) {
            final Double w = vw.get(0);
            if (w != null && w > 0.0 && w >= minThreshold) {
                slices.add(new PieSlice(0, w));
            }
            return slices;
        }
        for (Map.Entry<Integer, Double> e : vw.entrySet()) {
            final int srcIdx = e.getKey();
            final double w = e.getValue();
            if (srcIdx >= 0 && srcIdx < paletteSize && w > 0.0 && w >= minThreshold) {
                slices.add(new PieSlice(srcIdx, w));
            }
        }
        return slices;
    }

    private static int registerSource(
            final List<PaletteEntry> palette,
            final Map<String, Integer> sourceIndexByKey,
            final String sourceId,
            final String name,
            final String kind) {
        final String key = kind + ":" + sourceId;
        final Integer existing = sourceIndexByKey.get(key);
        if (existing != null) {
            return existing;
        }
        final int idx = palette.size();
        final int rgb = SOURCE_PALETTE[idx % SOURCE_PALETTE.length];
        palette.add(new PaletteEntry(sourceId, name, kind, (rgb >>> 16) & 0xFF, (rgb >>> 8) & 0xFF, rgb & 0xFF));
        sourceIndexByKey.put(key, idx);
        return idx;
    }

    private static int blendSourceOver(
            final int dstArgb, final double srcR, final double srcG, final double srcB, final double srcA) {
        final double dstA = ((dstArgb >>> 24) & 0xFF) / 255.0;
        if (dstA <= 0.0) {
            return (clampByte(srcA * 255.0) << 24)
                    | (clampByte(srcR * 255.0) << 16)
                    | (clampByte(srcG * 255.0) << 8)
                    | clampByte(srcB * 255.0);
        }
        final double dstR = ((dstArgb >>> 16) & 0xFF) / 255.0;
        final double dstG = ((dstArgb >>> 8) & 0xFF) / 255.0;
        final double dstB = (dstArgb & 0xFF) / 255.0;
        final double outA = srcA + dstA * (1.0 - srcA);
        if (outA <= 1.0e-5) {
            return 0;
        }
        final double outR = (srcR * srcA + dstR * dstA * (1.0 - srcA)) / outA;
        final double outG = (srcG * srcA + dstG * dstA * (1.0 - srcA)) / outA;
        final double outB = (srcB * srcA + dstB * dstA * (1.0 - srcA)) / outA;
        return (clampByte(outA * 255.0) << 24)
                | (clampByte(outR * 255.0) << 16)
                | (clampByte(outG * 255.0) << 8)
                | clampByte(outB * 255.0);
    }

    private static double edgeFunction(
            final double ax, final double ay, final double bx, final double by, final double px, final double py) {
        return (px - ax) * (by - ay) - (py - ay) * (bx - ax);
    }

    private static double clamp01(final double value) {
        if (Double.isNaN(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static int clampByte(final double value) {
        return clampInt((int) Math.round(value), 0, 255);
    }

    private static int clampInt(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }

    private record PieSlice(int sourceIndex, double weight) {}

    private record PieCandidate(double vx, double vy, List<PieSlice> slices) {}
}
