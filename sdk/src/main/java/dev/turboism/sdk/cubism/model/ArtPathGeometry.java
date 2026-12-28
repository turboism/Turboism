package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable ArtPath authoring geometry committed as one Editor operation.
 *
 * @param controlPoints non-empty ordered list of control points
 * @param closed whether the curve is closed
 * @param brushGuid optional brush GUID to assign
 * @param curveType optional curve algorithm name
 * @param lineAlignment optional stroke alignment relative to the curve
 * @param divNum optional curve subdivision density in {@code [1, 200]}
 */
@CubismEditor(from = "5.0.00")
public record ArtPathGeometry(
        List<ArtPathPoint> controlPoints,
        boolean closed,
        Optional<String> brushGuid,
        Optional<String> curveType,
        Optional<ArtPathLineAlignment> lineAlignment,
        Optional<Integer> divNum) {

    /**
     * Validates and defensively copies the ArtPath geometry fields.
     *
     * @param controlPoints non-empty ordered list of control points
     * @param closed whether the curve is closed
     * @param brushGuid optional brush GUID to assign
     * @param curveType optional curve algorithm name
     * @param lineAlignment optional stroke alignment relative to the curve
     * @param divNum optional curve subdivision density in {@code [1, 200]}
     */
    public ArtPathGeometry {
        controlPoints = copyPoints(controlPoints);
        if (controlPoints.isEmpty()) {
            throw new IllegalArgumentException("controlPoints must not be empty");
        }
        brushGuid = normalizeOptional(brushGuid, "brushGuid");
        curveType = normalizeOptional(curveType, "curveType");
        Objects.requireNonNull(lineAlignment, "lineAlignment");
        Objects.requireNonNull(divNum, "divNum");
        if (divNum.isPresent()) {
            final int value = divNum.orElseThrow();
            if (value < 1 || value > 200) {
                throw new IllegalArgumentException("divNum must be in [1, 200], got: " + value);
            }
        }
    }

    /**
     * Compatibility constructor without an explicit subdivision density.
     *
     * @param controlPoints non-empty ordered list of control points
     * @param closed whether the curve is closed
     * @param brushGuid optional brush GUID to assign
     * @param curveType optional curve algorithm name
     * @param lineAlignment optional stroke alignment relative to the curve
     */
    public ArtPathGeometry(
            final List<ArtPathPoint> controlPoints,
            final boolean closed,
            final Optional<String> brushGuid,
            final Optional<String> curveType,
            final Optional<ArtPathLineAlignment> lineAlignment) {
        this(controlPoints, closed, brushGuid, curveType, lineAlignment, Optional.empty());
    }

    /**
     * Compatibility constructor without an explicit line alignment or subdivision density.
     *
     * @param controlPoints non-empty ordered list of control points
     * @param closed whether the curve is closed
     * @param brushGuid optional brush GUID to assign
     * @param curveType optional curve algorithm name
     */
    public ArtPathGeometry(
            final List<ArtPathPoint> controlPoints,
            final boolean closed,
            final Optional<String> brushGuid,
            final Optional<String> curveType) {
        this(controlPoints, closed, brushGuid, curveType, Optional.empty(), Optional.empty());
    }

    /**
     * Creates an open ArtPath geometry with default brush and curve type.
     *
     * @param controlPoints non-empty ordered list of control points
     */
    public ArtPathGeometry(final List<ArtPathPoint> controlPoints) {
        this(controlPoints, false, Optional.empty(), Optional.empty());
    }

    /**
     * Creates an ArtPath geometry with explicit closed flag and default brush/curve type.
     *
     * @param controlPoints non-empty ordered list of control points
     * @param closed whether the curve is closed
     */
    public ArtPathGeometry(final List<ArtPathPoint> controlPoints, final boolean closed) {
        this(controlPoints, closed, Optional.empty(), Optional.empty());
    }

    private static List<ArtPathPoint> copyPoints(final List<ArtPathPoint> values) {
        final List<ArtPathPoint> copy = List.copyOf(Objects.requireNonNull(values, "controlPoints"));
        copy.forEach(value -> Objects.requireNonNull(value, "controlPoints element"));
        return copy;
    }

    private static Optional<String> normalizeOptional(final Optional<String> value, final String name) {
        final Optional<String> nonNull = Objects.requireNonNull(value, name);
        if (nonNull.isEmpty()) {
            return Optional.empty();
        }
        final String trimmed = nonNull.orElseThrow().trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }
}
