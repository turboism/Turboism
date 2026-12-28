package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Optional precision and description metadata applied alongside a {@link ParameterDefinition}
 * during parameter creation or atomic definition updates.
 *
 * <p>Decimal precision is bounded to {@code [MIN_DECIMAL_PLACES, MAX_DECIMAL_PLACES]} and, when
 * combined with a parameter range, must also yield a derived {@code snapEpsilon}
 * ({@code (float) Math.pow(0.1, decimalPlaces)}) strictly smaller than {@code maxValue - minValue}.
 * A present empty description ({@code Optional.of("")}) explicitly clears the description.</p>
 *
 * @param decimalPlaces optional decimal precision in {@code [0, 6]}
 * @param description optional parameter description text (empty string clears, never {@code null})
 */
@CubismEditor
public record ParameterMetadata(OptionalInt decimalPlaces, Optional<String> description) {

    /** Minimum supported parameter decimal precision. */
    public static final int MIN_DECIMAL_PLACES = 0;

    /** Maximum supported parameter decimal precision. */
    public static final int MAX_DECIMAL_PLACES = 6;

    private static final ParameterMetadata EMPTY = new ParameterMetadata(OptionalInt.empty(), Optional.empty());

    /**
     * Creates a validated {@code ParameterMetadata} instance.
     *
     * @param decimalPlaces optional decimal precision in {@code [0, 6]}
     * @param description optional parameter description text
     */
    public ParameterMetadata {
        decimalPlaces = Objects.requireNonNull(decimalPlaces, "decimalPlaces");
        description = Objects.requireNonNull(description, "description");
        if (decimalPlaces.isPresent()) {
            validateDecimalPlaces(decimalPlaces.getAsInt());
        }
    }

    /**
     * Returns an empty metadata payload that leaves precision and description unchanged.
     *
     * @return an empty metadata instance
     */
    public static ParameterMetadata empty() {
        return EMPTY;
    }

    /**
     * Returns metadata specifying only decimal precision.
     *
     * @param decimalPlaces decimal precision in {@code [0, 6]}
     * @return metadata with the requested decimal precision
     */
    public static ParameterMetadata ofDecimalPlaces(final int decimalPlaces) {
        return new ParameterMetadata(OptionalInt.of(validateDecimalPlaces(decimalPlaces)), Optional.empty());
    }

    /**
     * Returns metadata specifying only a description.
     *
     * @param description non-null description text (may be empty)
     * @return metadata with the requested description
     */
    public static ParameterMetadata ofDescription(final String description) {
        return new ParameterMetadata(
                OptionalInt.empty(), Optional.of(Objects.requireNonNull(description, "description")));
    }

    /**
     * Returns metadata specifying both decimal precision and description.
     *
     * @param decimalPlaces decimal precision in {@code [0, 6]}
     * @param description non-null description text (may be empty)
     * @return metadata with both fields populated
     */
    public static ParameterMetadata of(final int decimalPlaces, final String description) {
        return new ParameterMetadata(
                OptionalInt.of(validateDecimalPlaces(decimalPlaces)),
                Optional.of(Objects.requireNonNull(description, "description")));
    }

    /**
     * Returns whether neither decimal precision nor description is specified.
     *
     * @return {@code true} when both optional fields are empty
     */
    public boolean isEmpty() {
        return decimalPlaces.isEmpty() && description.isEmpty();
    }

    /**
     * Validates that {@code decimalPlaces} lies within the supported bounded range {@code [0, 6]}.
     *
     * @param decimalPlaces decimal precision to validate
     * @return the validated decimal precision
     * @throws IllegalArgumentException when {@code decimalPlaces} is outside {@code [0, 6]}
     */
    public static int validateDecimalPlaces(final int decimalPlaces) {
        if (decimalPlaces < MIN_DECIMAL_PLACES || decimalPlaces > MAX_DECIMAL_PLACES) {
            throw new IllegalArgumentException("decimalPlaces ("
                    + decimalPlaces
                    + ") must be within ["
                    + MIN_DECIMAL_PLACES
                    + ", "
                    + MAX_DECIMAL_PLACES
                    + "]");
        }
        return decimalPlaces;
    }

    /**
     * Validates that {@code decimalPlaces} lies within {@code [0, 6]} and that its derived
     * {@code snapEpsilon} is strictly smaller than {@code maxValue - minValue}.
     *
     * @param decimalPlaces decimal precision to validate
     * @param minValue finite minimum parameter value
     * @param maxValue finite maximum parameter value
     * @return the validated decimal precision
     * @throws IllegalArgumentException when {@code decimalPlaces} or range bounds are invalid
     */
    public static int validateDecimalPlacesForRange(
            final int decimalPlaces, final float minValue, final float maxValue) {
        validateDecimalPlaces(decimalPlaces);
        if (!Float.isFinite(minValue) || !Float.isFinite(maxValue) || !(minValue < maxValue)) {
            throw new IllegalArgumentException(
                    "Parameter bounds must be finite with minValue (" + minValue + ") < maxValue (" + maxValue + ")");
        }
        final float span = maxValue - minValue;
        final float snapEpsilon = (float) Math.pow(0.1, decimalPlaces);
        if (!Float.isFinite(span) || !Float.isFinite(snapEpsilon) || snapEpsilon <= 0.0f || !(snapEpsilon < span)) {
            throw new IllegalArgumentException("decimalPlaces ("
                    + decimalPlaces
                    + ") derives snapEpsilon ("
                    + snapEpsilon
                    + ") which must be strictly less than maxValue - minValue ("
                    + span
                    + ")");
        }
        return decimalPlaces;
    }
}
