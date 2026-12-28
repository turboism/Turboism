package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Configures extended interpolation on a parameter for the currently selected modeling objects
 * without opening a dialog.
 *
 * @param parameterId non-blank target parameter identifier
 * @param interpolationType extended interpolation mode to apply
 * @param divisionCount number of interpolation divisions in {@code 0..64}
 * @param radius finite positive elliptical/circular radius factor
 */
@CubismEditor
public record EditorEditExtensionInterpolationRequest(
        String parameterId, InterpolationType interpolationType, int divisionCount, float radius)
        implements EditorParameterizedRequest {

    private static final int MAX_DIVISION_COUNT = 64;

    /** Supported extended interpolation modes observed in Cubism Editor. */
    @CubismEditor
    public enum InterpolationType {
        /** Standard linear interpolation (disables extended interpolation). */
        LINEAR,
        /** Elliptical interpolation along the parameter keyforms. */
        ELLIPTICAL,
        /** Sns-curve interpolation along the parameter keyforms. */
        SNS_CURVE
    }

    /**
     * Validates parameter identifier, interpolation mode, division count, and radius.
     *
     * @param parameterId non-blank target parameter identifier
     * @param interpolationType extended interpolation mode to apply
     * @param divisionCount number of interpolation divisions in {@code 0..64}
     * @param radius finite positive elliptical/circular radius factor
     */
    public EditorEditExtensionInterpolationRequest {
        Objects.requireNonNull(parameterId, "parameterId");
        parameterId = parameterId.trim();
        if (parameterId.isEmpty()) {
            throw new IllegalArgumentException("parameterId must not be blank");
        }
        interpolationType = Objects.requireNonNull(interpolationType, "interpolationType");
        if (divisionCount < 0 || divisionCount > MAX_DIVISION_COUNT) {
            throw new IllegalArgumentException("divisionCount must be in 0.." + MAX_DIVISION_COUNT);
        }
        if (!Float.isFinite(radius) || radius <= 0.0f) {
            throw new IllegalArgumentException("radius must be finite and > 0");
        }
    }

    /**
     * @return the parameterized command this request drives: edit extended interpolation
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.EDIT_EXTENSION_INTERPOLATION;
    }
}
