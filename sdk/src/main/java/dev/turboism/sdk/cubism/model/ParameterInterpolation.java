package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Native extended interpolation settings for one existing parameter binding.
 * angleScale converts parameter units to degrees for ellipse interpolation.
 * Reading a method does not imply the current backend authorizes writing it.
 *
 * @param method the method
 * @param insertPointCount the insert point count
 * @param angleScale the angle scale
 */
@CubismEditor(from = "5.0.00")
public record ParameterInterpolation(Method method, int insertPointCount, float angleScale) {
    /** Interpolation curve family recorded by the host for a parameter binding. */
    public enum Method {
        /** Linear option. */
        LINEAR,
        /** Ellipse option. */
        ELLIPSE,
        /** Sns curve option. */
        SNS_CURVE
    }

    /**
     * Creates a new {@code ParameterInterpolation} instance.
     *
     * @param method the method
     * @param insertPointCount the insert point count
     * @param angleScale the angle scale
     */
    public ParameterInterpolation {
        Objects.requireNonNull(method, "method");
        if (insertPointCount < 0 || insertPointCount > ModelContracts.MAX_INSERT_POINT_COUNT) {
            throw new IllegalArgumentException(
                    "insertPointCount must be in 0.." + ModelContracts.MAX_INSERT_POINT_COUNT);
        }
        if (!Float.isFinite(angleScale) || angleScale <= 0) {
            throw new IllegalArgumentException("angleScale must be finite and positive");
        }
    }
}
