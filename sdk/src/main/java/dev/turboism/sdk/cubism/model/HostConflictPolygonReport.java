package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Immutable read-only diagnostic snapshot of native host {@code ConflictPolygon} counts across
 * all drawables of the active model.
 *
 * @param hasConflictPolygons {@code true} when at least one drawable reports a positive conflict-polygon count
 * @param totalConflictPolygonCount sum of conflict-polygon counts across all reported drawables
 * @param drawables immutable per-drawable conflict-polygon counts
 */
@CubismEditor(from = "5.3.00")
public record HostConflictPolygonReport(
        boolean hasConflictPolygons, int totalConflictPolygonCount, List<DrawableConflictPolygonCount> drawables) {

    /**
     * Creates an immutable host conflict-polygon diagnostic report.
     *
     * @param hasConflictPolygons {@code true} when at least one drawable reports a positive conflict-polygon count
     * @param totalConflictPolygonCount sum of conflict-polygon counts across all reported drawables
     * @param drawables immutable per-drawable conflict-polygon counts
     */
    public HostConflictPolygonReport {
        Objects.requireNonNull(drawables, "drawables");
        drawables = List.copyOf(drawables);
        if (totalConflictPolygonCount < 0) {
            throw new IllegalArgumentException(
                    "totalConflictPolygonCount must not be negative: " + totalConflictPolygonCount);
        }
        int computed = 0;
        for (DrawableConflictPolygonCount entry : drawables) {
            Objects.requireNonNull(entry, "drawables entry");
            computed = Math.addExact(computed, entry.conflictPolygonCount());
        }
        if (computed != totalConflictPolygonCount) {
            throw new IllegalArgumentException("totalConflictPolygonCount (" + totalConflictPolygonCount
                    + ") does not match sum of drawable counts (" + computed + ")");
        }
        if (hasConflictPolygons != (totalConflictPolygonCount > 0)) {
            throw new IllegalArgumentException("hasConflictPolygons (" + hasConflictPolygons
                    + ") does not match totalConflictPolygonCount (" + totalConflictPolygonCount + ")");
        }
    }

    /**
     * Builds a {@link HostConflictPolygonReport} by aggregating per-drawable counts.
     *
     * @param drawables per-drawable conflict-polygon counts
     * @return immutable aggregated diagnostic report
     */
    public static HostConflictPolygonReport fromDrawables(final List<DrawableConflictPolygonCount> drawables) {
        Objects.requireNonNull(drawables, "drawables");
        final List<DrawableConflictPolygonCount> copy = List.copyOf(drawables);
        int total = 0;
        for (DrawableConflictPolygonCount entry : copy) {
            Objects.requireNonNull(entry, "drawables entry");
            total = Math.addExact(total, entry.conflictPolygonCount());
        }
        return new HostConflictPolygonReport(total > 0, total, copy);
    }
}
