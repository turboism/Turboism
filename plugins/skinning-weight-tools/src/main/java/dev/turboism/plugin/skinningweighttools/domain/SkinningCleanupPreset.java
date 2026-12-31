package dev.turboism.plugin.skinningweighttools.domain;

import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexPolicy;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupOptions;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupRequest;
import java.util.List;
import java.util.Objects;

/**
 * Standard weight cleanup presets aligned with Blender Weight Paint and zipzi-2d workflows.
 */
public enum SkinningCleanupPreset {
    /** Re-normalizes all vertex weights without pruning any influences. */
    NORMALIZE_ONLY(256, 0.0F, EmptyVertexPolicy.KEEP_DOMINANT, "preset.normalizeOnly"),
    /** Prunes weights strictly below {@code 0.01} and re-normalizes. */
    PRUNE_001(256, 0.01F, EmptyVertexPolicy.KEEP_DOMINANT, "preset.prune001"),
    /** Limits each vertex to at most 4 Glue influences and re-normalizes. */
    LIMIT_4(4, 0.0F, EmptyVertexPolicy.KEEP_DOMINANT, "preset.limit4"),
    /** Limits each vertex to at most 3 Glue influences and re-normalizes. */
    LIMIT_3(3, 0.0F, EmptyVertexPolicy.KEEP_DOMINANT, "preset.limit3"),
    /** Limits each vertex to at most 2 Glue influences and re-normalizes. */
    LIMIT_2(2, 0.0F, EmptyVertexPolicy.KEEP_DOMINANT, "preset.limit2");

    private final int maxInfluences;
    private final float cutoff;
    private final EmptyVertexPolicy emptyVertexPolicy;
    private final String labelKey;

    SkinningCleanupPreset(
            final int maxInfluences,
            final float cutoff,
            final EmptyVertexPolicy emptyVertexPolicy,
            final String labelKey) {
        this.maxInfluences = maxInfluences;
        this.cutoff = cutoff;
        this.emptyVertexPolicy = emptyVertexPolicy;
        this.labelKey = labelKey;
    }

    /**
     * Returns the preset maximum Glue influences per vertex.
     *
     * @return max influences
     */
    public int maxInfluences() {
        return maxInfluences;
    }

    /**
     * Returns the preset minimum weight cutoff threshold.
     *
     * @return cutoff in {@code [0, 1]}
     */
    public float cutoff() {
        return cutoff;
    }

    /**
     * Returns the preset empty-vertex fallback policy.
     *
     * @return empty vertex policy
     */
    public EmptyVertexPolicy emptyVertexPolicy() {
        return emptyVertexPolicy;
    }

    /**
     * Returns the i18n message key for this preset's display label.
     *
     * @return localization key
     */
    public String labelKey() {
        return labelKey;
    }

    /**
     * Converts this preset to {@link WeightCleanupOptions}.
     *
     * @return cleanup options with no Glue whitelist restriction
     */
    public WeightCleanupOptions toOptions() {
        return new WeightCleanupOptions(maxInfluences, cutoff, List.of(), emptyVertexPolicy);
    }

    /**
     * Builds a {@link WeightCleanupRequest} for one ArtMesh using this preset.
     *
     * @param artMeshId target ArtMesh ID
     * @param dryRun whether to execute a read-only dry run
     * @return immutable cleanup request
     */
    public WeightCleanupRequest toRequest(final String artMeshId, final boolean dryRun) {
        Objects.requireNonNull(artMeshId, "artMeshId");
        return new WeightCleanupRequest(
                artMeshId, maxInfluences, cutoff, List.of(), List.of(), emptyVertexPolicy, dryRun);
    }
}
