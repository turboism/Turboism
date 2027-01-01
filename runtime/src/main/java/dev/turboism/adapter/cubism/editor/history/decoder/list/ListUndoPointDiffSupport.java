package dev.turboism.adapter.cubism.editor.history.decoder.list;

import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.List;
import java.util.Optional;

/**
 * Pure array-diff, point-translation, and bounded-value helpers for {@code ListUndoDecoder}.
 *
 * <p>Kept in a leaf sub-package with zero runtime imports so point and channel comparisons stay
 * decoupled from host reflection handles.</p>
 */
public final class ListUndoPointDiffSupport {

    /** Coordinate stride for flattened 2D point arrays. */
    public static final int POINT_DIMENSIONS = 2;

    /** Half-ULP rounding radius used to detect uniform float translations. */
    public static final double FLOAT_ROUNDING_RADIUS = 0.5;

    private ListUndoPointDiffSupport() {}

    /**
     * Captured per-point ArtPath channels for before/after comparison.
     *
     * @param positions flattened x/y coordinates, or {@code null} when unavailable
     * @param widths control point widths, or {@code null} when unavailable
     * @param opacities control point opacities, or {@code null} when unavailable
     * @param colors formatted RGB/RGBA hex strings, or {@code null} when unavailable
     * @param corners corner flags, or {@code null} when unavailable
     */
    public record ArtPathPointsSnapshot(
            float[] positions, float[] widths, float[] opacities, String[] colors, boolean[] corners) {}

    /**
     * Resolved history edit context paired with an optional degradation diagnostic code.
     *
     * @param context resolved edit context
     * @param degradationCode empty when exact, otherwise a diagnostic code
     */
    public record ContextProjection(HistoryEditContext context, String degradationCode) {

        /**
         * Creates a degraded {@link ContextProjection} with an unknown edit context.
         *
         * @param code degradation diagnostic code
         * @return degraded projection
         */
        public static ContextProjection degraded(final String code) {
            return new ContextProjection(
                    new HistoryEditContext(HistoryEditContext.Kind.UNKNOWN, Optional.empty(), List.of()), code);
        }
    }

    /**
     * Compares all five ArtPath control-point channels between two snapshots.
     *
     * @param left before snapshot
     * @param right after snapshot
     * @param context edit context for emitted changes
     * @param changes mutable list receiving emitted changes
     * @param maxNodes maximum allowed change entries
     * @param translationProperty property name used for uniform translation moves
     * @return first degradation code encountered, or empty string when exact
     */
    public static String compareArtPathSnapshots(
            final ArtPathPointsSnapshot left,
            final ArtPathPointsSnapshot right,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final int maxNodes,
            final String translationProperty) {
        String degradation = "";
        if (left.positions() == null || right.positions() == null) {
            degradation = first(degradation, "history.value-codec-unavailable");
        } else {
            degradation = first(
                    degradation,
                    comparePointArrays(
                            left.positions(),
                            right.positions(),
                            context,
                            changes,
                            "controlPointPositions",
                            maxNodes,
                            translationProperty));
        }
        if (left.widths() == null || right.widths() == null) {
            degradation = first(degradation, "history.value-codec-unavailable");
        } else {
            degradation = first(
                    degradation,
                    compareBoundedFloatChannel(
                            left.widths(), right.widths(), context, changes, "controlPointWidths", maxNodes));
        }
        if (left.opacities() == null || right.opacities() == null) {
            degradation = first(degradation, "history.value-codec-unavailable");
        } else {
            degradation = first(
                    degradation,
                    compareBoundedFloatChannel(
                            left.opacities(), right.opacities(), context, changes, "controlPointOpacities", maxNodes));
        }
        if (left.colors() == null || right.colors() == null) {
            degradation = first(degradation, "history.value-codec-unavailable");
        } else {
            degradation = first(
                    degradation,
                    compareBoundedStringChannel(
                            left.colors(), right.colors(), context, changes, "controlPointColors", maxNodes));
        }
        if (left.corners() == null || right.corners() == null) {
            degradation = first(degradation, "history.value-codec-unavailable");
        } else {
            degradation = first(
                    degradation,
                    compareBoundedBooleanChannel(
                            left.corners(), right.corners(), context, changes, "controlPointCorners", maxNodes));
        }
        return degradation;
    }

    /**
     * Compares two bounded float channels and records a summary change when they differ.
     *
     * @param before channel before edit
     * @param after channel after edit
     * @param context edit context
     * @param changes mutable list of changes
     * @param property property name
     * @param maxNodes maximum allowed change entries
     * @return degradation code, or empty string
     */
    public static String compareBoundedFloatChannel(
            final float[] before,
            final float[] after,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property,
            final int maxNodes) {
        final int shared = Math.min(before.length, after.length);
        int changed = Math.abs(before.length - after.length);
        for (int index = 0; index < shared; index++) {
            if (Float.compare(before[index], after[index]) != 0) {
                changed++;
            }
        }
        return addBoundedPointsChange(before.length, after.length, changed, context, changes, property, maxNodes);
    }

    /**
     * Compares two bounded string channels and records a summary change when they differ.
     *
     * @param before channel before edit
     * @param after channel after edit
     * @param context edit context
     * @param changes mutable list of changes
     * @param property property name
     * @param maxNodes maximum allowed change entries
     * @return degradation code, or empty string
     */
    public static String compareBoundedStringChannel(
            final String[] before,
            final String[] after,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property,
            final int maxNodes) {
        final int shared = Math.min(before.length, after.length);
        int changed = Math.abs(before.length - after.length);
        for (int index = 0; index < shared; index++) {
            if (!before[index].equals(after[index])) {
                changed++;
            }
        }
        return addBoundedPointsChange(before.length, after.length, changed, context, changes, property, maxNodes);
    }

    /**
     * Compares two bounded boolean channels and records a summary change when they differ.
     *
     * @param before channel before edit
     * @param after channel after edit
     * @param context edit context
     * @param changes mutable list of changes
     * @param property property name
     * @param maxNodes maximum allowed change entries
     * @return degradation code, or empty string
     */
    public static String compareBoundedBooleanChannel(
            final boolean[] before,
            final boolean[] after,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property,
            final int maxNodes) {
        final int shared = Math.min(before.length, after.length);
        int changed = Math.abs(before.length - after.length);
        for (int index = 0; index < shared; index++) {
            if (before[index] != after[index]) {
                changed++;
            }
        }
        return addBoundedPointsChange(before.length, after.length, changed, context, changes, property, maxNodes);
    }

    /**
     * Compares flattened 2D point arrays, emitting a uniform translation {@code MOVE} or a
     * bounded changed-points summary.
     *
     * @param left before coordinates
     * @param right after coordinates
     * @param context edit context
     * @param changes mutable list of changes
     * @param property property name
     * @param maxNodes maximum allowed change entries
     * @param translationProperty property name used for uniform translation moves
     * @return degradation code, or empty string
     */
    public static String comparePointArrays(
            final float[] left,
            final float[] right,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property,
            final int maxNodes,
            final String translationProperty) {
        if (!finiteCoordinates(left) || !finiteCoordinates(right) || !finiteDifferences(left, right)) {
            return "history.value-codec-unavailable";
        }
        final int changed = changedPoints(left, right);
        if (changed == 0) return "";
        if (changes.size() >= maxNodes) {
            return "history.detail.node-or-depth-limit";
        }
        final float[] delta = left.length == right.length && changed == left.length / POINT_DIMENSIONS
                ? uniformDelta(left, right)
                : null;
        if (delta != null) {
            changes.add(new HistoryChange(
                    HistoryChange.Operation.MOVE,
                    Optional.of(0),
                    Optional.of(translationProperty),
                    Optional.empty(),
                    Optional.of(point(delta[0], delta[1])),
                    context));
            return "";
        }
        changes.add(boundedPointsChange(
                property, left.length / POINT_DIMENSIONS, right.length / POINT_DIMENSIONS, changed, context));
        return "";
    }

    /**
     * Checks whether a normalized color channel is finite and in {@code [0, 1]}.
     *
     * @param value channel value
     * @return {@code true} when valid
     */
    public static boolean validChannel(final float value) {
        return Float.isFinite(value) && value >= 0.0F && value <= 1.0F;
    }

    /**
     * Constructs a {@link HistoryChange.Operation#SET} history change.
     *
     * @param property property name
     * @param before before token
     * @param after after token
     * @param context edit context
     * @return history change record
     */
    public static HistoryChange change(
            final String property, final String before, final String after, final HistoryEditContext context) {
        return new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(before),
                Optional.of(after),
                context);
    }

    /**
     * Validates and truncates a semantic string value to {@code maxStringLength} code points.
     *
     * @param value raw candidate value
     * @param maxStringLength maximum code-point length
     * @return sanitized string, or empty string when invalid
     */
    public static String semanticString(final Object value, final int maxStringLength) {
        if (!(value instanceof String text)) return "";
        final String normalized = text.strip();
        if (normalized.isEmpty()
                || normalized
                        .codePoints()
                        .anyMatch(codePoint -> Character.isISOControl(codePoint) && codePoint != '\t')) {
            return "";
        }
        return normalized
                .codePoints()
                .limit(maxStringLength)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
    }

    /**
     * Returns {@code existing} when non-empty, otherwise {@code candidate}.
     *
     * @param existing first degradation code
     * @param candidate fallback degradation code
     * @return first non-empty code
     */
    public static String first(final String existing, final String candidate) {
        return existing.isEmpty() ? candidate : existing;
    }

    private static String addBoundedPointsChange(
            final int beforeCount,
            final int afterCount,
            final int changed,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property,
            final int maxNodes) {
        if (changed == 0) return "";
        if (changes.size() >= maxNodes) {
            return "history.detail.node-or-depth-limit";
        }
        changes.add(boundedPointsChange(property, beforeCount, afterCount, changed, context));
        return "";
    }

    private static HistoryChange boundedPointsChange(
            final String property,
            final int beforeCount,
            final int afterCount,
            final int changed,
            final HistoryEditContext context) {
        return change(
                property,
                HistoryVocabulary.encodeValueToken("POINTS_COUNT", Integer.toString(beforeCount)),
                HistoryVocabulary.encodeValueToken(
                        "POINTS_CHANGED", Integer.toString(afterCount), Integer.toString(changed)),
                context);
    }

    private static float[] uniformDelta(final float[] before, final float[] after) {
        final float dx = sharedAxisDelta(before, after, 0);
        final float dy = sharedAxisDelta(before, after, 1);
        if (Float.isNaN(dx) || Float.isNaN(dy) || (dx == 0.0F && dy == 0.0F)) {
            return null;
        }
        return new float[] {dx, dy};
    }

    /** Requires one translation that can round to every stored coordinate on the axis. */
    private static float sharedAxisDelta(final float[] before, final float[] after, final int axis) {
        double lower = Double.NEGATIVE_INFINITY;
        double upper = Double.POSITIVE_INFINITY;
        for (int index = axis; index < before.length; index += POINT_DIMENSIONS) {
            final double delta = (double) after[index] - before[index];
            final double radius = Math.ulp(after[index]) * FLOAT_ROUNDING_RADIUS;
            lower = Math.max(lower, delta - radius);
            upper = Math.min(upper, delta + radius);
            if (lower > upper) {
                return Float.NaN;
            }
        }
        final double first = (double) after[axis] - before[axis];
        return (float) Math.min(Math.max(first, lower), upper);
    }

    private static boolean finiteCoordinates(final float[] values) {
        for (final float value : values) {
            if (!Float.isFinite(value)) return false;
        }
        return true;
    }

    private static boolean finiteDifferences(final float[] before, final float[] after) {
        final int shared = Math.min(before.length, after.length);
        for (int index = 0; index < shared; index++) {
            if (!Float.isFinite(after[index] - before[index])) return false;
        }
        return true;
    }

    /**
     * Formats a 2D point as {@code (x,y)}.
     *
     * @param x x coordinate
     * @param y y coordinate
     * @return formatted point string
     */
    public static String point(final float x, final float y) {
        return "(" + Float.toString(x) + "," + Float.toString(y) + ")";
    }

    /**
     * Counts how many 2D points differ between two flattened coordinate arrays.
     *
     * @param before coordinates before edit
     * @param after coordinates after edit
     * @return number of changed points
     */
    public static int changedPoints(final float[] before, final float[] after) {
        final int shared = Math.min(before.length, after.length);
        int changed = Math.abs(before.length - after.length) / 2;
        for (int index = 0; index + 1 < shared; index += 2) {
            if (Float.compare(before[index], after[index]) != 0
                    || Float.compare(before[index + 1], after[index + 1]) != 0) {
                changed++;
            }
        }
        return changed;
    }
}
