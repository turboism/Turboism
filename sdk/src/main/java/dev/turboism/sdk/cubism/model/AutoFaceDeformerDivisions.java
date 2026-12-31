package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Per-part Bezier and conversion division counts for Stage 1 of Auto Generation of Facial Motion
 * (Generate Facial Deformer).
 *
 * <p>Valid ranges match Cubism Editor's native {@code CSlidableInt} controls: Bezier divisions
 * ({@code bezierX}, {@code bezierY}) must be in {@code [2, 100]} and conversion divisions
 * ({@code conversionX}, {@code conversionY}) must be in {@code [1, 100]}.</p>
 *
 * @param bezierX horizontal Bezier division count ({@code 2..100})
 * @param bezierY vertical Bezier division count ({@code 2..100})
 * @param conversionX horizontal conversion division count ({@code 1..100})
 * @param conversionY vertical conversion division count ({@code 1..100})
 */
@CubismEditor(from = "5.0.00")
public record AutoFaceDeformerDivisions(int bezierX, int bezierY, int conversionX, int conversionY) {

    /** Minimum allowed Bezier division count. */
    public static final int MIN_BEZIER = 2;

    /** Maximum allowed Bezier division count. */
    public static final int MAX_BEZIER = 100;

    /** Minimum allowed conversion division count. */
    public static final int MIN_CONVERSION = 1;

    /** Maximum allowed conversion division count. */
    public static final int MAX_CONVERSION = 100;

    /**
     * Validates that Bezier and conversion division counts are within Cubism's supported bounds.
     *
     * @param bezierX horizontal Bezier division count ({@code 2..100})
     * @param bezierY vertical Bezier division count ({@code 2..100})
     * @param conversionX horizontal conversion division count ({@code 1..100})
     * @param conversionY vertical conversion division count ({@code 1..100})
     */
    public AutoFaceDeformerDivisions {
        validateRange("bezierX", bezierX, MIN_BEZIER, MAX_BEZIER);
        validateRange("bezierY", bezierY, MIN_BEZIER, MAX_BEZIER);
        validateRange("conversionX", conversionX, MIN_CONVERSION, MAX_CONVERSION);
        validateRange("conversionY", conversionY, MIN_CONVERSION, MAX_CONVERSION);
    }

    private static void validateRange(final String field, final int value, final int min, final int max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(
                    field + " must be between " + min + " and " + max + ", got " + value);
        }
    }
}
