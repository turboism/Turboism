package dev.turboism.plugin.virtualbonedeformer.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Per-control-point skinning weights binding one WarpDeformer control point to one or more bones.
 *
 * @param controlPointIndex zero-based control point index in the WarpDeformer grid
 * @param weights influencing bone weights (normalized during evaluation if not already unit sum)
 */
public record ControlPointWeights(int controlPointIndex, List<BoneWeight> weights) {

    /**
     * Validates non-negative index and defensive copies of weight list.
     *
     * @param controlPointIndex control point index
     * @param weights bone weights
     */
    public ControlPointWeights {
        if (controlPointIndex < 0) {
            throw new IllegalArgumentException("controlPointIndex must be non-negative, got " + controlPointIndex);
        }
        weights = List.copyOf(Objects.requireNonNull(weights, "weights"));
    }

    /**
     * Returns a copy whose weights sum to {@code 1.0} (when total weight is positive).
     *
     * @return normalized weights
     */
    public ControlPointWeights normalized() {
        double sum = 0.0;
        for (final BoneWeight w : weights) {
            sum += w.weight();
        }
        if (sum <= 1e-12) {
            return this;
        }
        final List<BoneWeight> scaled = new ArrayList<>(weights.size());
        for (final BoneWeight w : weights) {
            scaled.add(new BoneWeight(w.boneId(), w.weight() / sum));
        }
        return new ControlPointWeights(controlPointIndex, scaled);
    }
}
