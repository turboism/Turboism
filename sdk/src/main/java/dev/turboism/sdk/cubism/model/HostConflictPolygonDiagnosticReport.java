package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Immutable read-only diagnostic snapshot of native host {@code ConflictPolygon} counts and
 * optional bounded XY conflict triangle vertices across queried drawables.
 *
 * @param hasConflictPolygons {@code true} when at least one reported drawable has a positive conflict-polygon count
 * @param totalConflictPolygonCount sum of conflict-polygon counts across all reported drawables
 * @param verticesTruncated {@code true} when any reported drawable had its vertex payload truncated by budget limits
 * @param drawables immutable per-drawable conflict-polygon diagnostics
 */
@CubismEditor(from = "5.3.00")
public record HostConflictPolygonDiagnosticReport(
        boolean hasConflictPolygons,
        int totalConflictPolygonCount,
        boolean verticesTruncated,
        List<DrawableConflictPolygonDiagnostic> drawables) {

    /**
     * Creates an immutable host conflict-polygon diagnostic report.
     *
     * @param hasConflictPolygons {@code true} when at least one reported drawable has a positive conflict-polygon count
     * @param totalConflictPolygonCount sum of conflict-polygon counts across all reported drawables
     * @param verticesTruncated {@code true} when any reported drawable had its vertex payload truncated
     * @param drawables immutable per-drawable conflict-polygon diagnostics
     */
    public HostConflictPolygonDiagnosticReport {
        Objects.requireNonNull(drawables, "drawables");
        drawables = List.copyOf(drawables);
        if (totalConflictPolygonCount < 0) {
            throw new IllegalArgumentException(
                    "totalConflictPolygonCount must not be negative: " + totalConflictPolygonCount);
        }
        int computed = 0;
        boolean anyTruncated = false;
        for (DrawableConflictPolygonDiagnostic entry : drawables) {
            Objects.requireNonNull(entry, "drawables entry");
            computed = Math.addExact(computed, entry.conflictPolygonCount());
            if (entry.verticesTruncated()) {
                anyTruncated = true;
            }
        }
        if (computed != totalConflictPolygonCount) {
            throw new IllegalArgumentException("totalConflictPolygonCount (" + totalConflictPolygonCount
                    + ") does not match sum of drawable counts (" + computed + ")");
        }
        if (hasConflictPolygons != (totalConflictPolygonCount > 0)) {
            throw new IllegalArgumentException("hasConflictPolygons (" + hasConflictPolygons
                    + ") does not match totalConflictPolygonCount (" + totalConflictPolygonCount + ")");
        }
        if (anyTruncated && !verticesTruncated) {
            throw new IllegalArgumentException(
                    "verticesTruncated must be true when at least one drawable has truncated vertices");
        }
    }

    /**
     * Builds a {@link HostConflictPolygonDiagnosticReport} by aggregating per-drawable diagnostics.
     *
     * @param drawables per-drawable conflict-polygon diagnostics
     * @return immutable aggregated diagnostic report
     */
    public static HostConflictPolygonDiagnosticReport fromDrawables(
            final List<DrawableConflictPolygonDiagnostic> drawables) {
        Objects.requireNonNull(drawables, "drawables");
        final List<DrawableConflictPolygonDiagnostic> copy = List.copyOf(drawables);
        int total = 0;
        boolean anyTruncated = false;
        for (DrawableConflictPolygonDiagnostic entry : copy) {
            Objects.requireNonNull(entry, "drawables entry");
            total = Math.addExact(total, entry.conflictPolygonCount());
            if (entry.verticesTruncated()) {
                anyTruncated = true;
            }
        }
        return new HostConflictPolygonDiagnosticReport(total > 0, total, anyTruncated, copy);
    }
}
