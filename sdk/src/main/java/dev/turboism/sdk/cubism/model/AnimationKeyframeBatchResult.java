package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Summary returned by {@link AnimationScene#applyKeyframeBatch(java.util.List)}.
 *
 * @param appliedOperations number of input batch operations executed
 * @param affectedAttributes number of distinct attributes mutated in the transaction
 * @param materializedKeyframes total number of keyframe writes/updates/removals materialized
 */
@CubismEditor
public record AnimationKeyframeBatchResult(int appliedOperations, int affectedAttributes, int materializedKeyframes) {

    /**
     * Validates that all counts are non-negative.
     *
     * @param appliedOperations number of input batch operations executed
     * @param affectedAttributes number of distinct attributes mutated
     * @param materializedKeyframes total number of materialized keyframe mutations
     */
    public AnimationKeyframeBatchResult {
        if (appliedOperations < 0) {
            throw new IllegalArgumentException("appliedOperations must be >= 0");
        }
        if (affectedAttributes < 0) {
            throw new IllegalArgumentException("affectedAttributes must be >= 0");
        }
        if (materializedKeyframes < 0) {
            throw new IllegalArgumentException("materializedKeyframes must be >= 0");
        }
    }
}
