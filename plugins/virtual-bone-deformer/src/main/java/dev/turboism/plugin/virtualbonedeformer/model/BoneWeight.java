package dev.turboism.plugin.virtualbonedeformer.model;

/**
 * Single bone influence weight assigned to a WarpDeformer control point or ArtMesh vertex.
 *
 * @param boneId influencing bone identifier
 * @param weight non-negative influence weight
 */
public record BoneWeight(String boneId, double weight) {

    /**
     * Validates non-blank bone ID and finite non-negative weight.
     *
     * @param boneId influencing bone ID
     * @param weight non-negative weight
     */
    public BoneWeight {
        if (boneId == null || boneId.isBlank()) {
            throw new IllegalArgumentException("boneId must not be null or blank");
        }
        if (!Double.isFinite(weight) || weight < 0.0) {
            throw new IllegalArgumentException("weight must be finite and non-negative, got " + weight);
        }
    }
}
