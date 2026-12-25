package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.List;
import java.util.Objects;

/**
 * Immutable read-only query options for native host {@code ConflictPolygon} diagnostics.
 *
 * <p>When {@code includeVertices} is {@code true}, the host's flat XY vertex float array is read
 * per matching drawable and bounded by both {@code maxVerticesPerDrawable} and
 * {@code maxTotalVertices}. Each vertex consists of 2 floats {@code (x, y)}, and every 3
 * consecutive vertices form 1 conflict triangle (matching Cubism Editor's
 * {@code ConflictPolygonHighlightEntity.update(CModel)}).</p>
 *
 * @param includeVertices whether to read bounded XY conflict-polygon vertex coordinates
 * @param includeZeroCounts whether drawables with zero conflict polygons are included in the report
 * @param drawableIds optional drawable filter; an empty list queries all ArtMesh drawables
 * @param maxVerticesPerDrawable maximum number of XY vertices retained per drawable (must be positive when {@code includeVertices} is {@code true})
 * @param maxTotalVertices maximum total number of XY vertices retained across the entire report (must be positive when {@code includeVertices} is {@code true})
 */
@CubismEditor(from = "5.3.00")
public record HostConflictPolygonQuery(
        boolean includeVertices,
        boolean includeZeroCounts,
        List<ArtMeshId> drawableIds,
        int maxVerticesPerDrawable,
        int maxTotalVertices) {

    /** Default per-drawable vertex budget (3,000 XY vertices = 1,000 conflict triangles). */
    public static final int DEFAULT_MAX_VERTICES_PER_DRAWABLE = 3000;

    /** Default total report vertex budget (12,000 XY vertices = 4,000 conflict triangles). */
    public static final int DEFAULT_MAX_TOTAL_VERTICES = 12000;

    /**
     * Creates an immutable host conflict-polygon diagnostic query.
     *
     * @param includeVertices whether to read bounded XY conflict-polygon vertex coordinates
     * @param includeZeroCounts whether drawables with zero conflict polygons are included in the report
     * @param drawableIds optional drawable filter; an empty list queries all ArtMesh drawables
     * @param maxVerticesPerDrawable maximum number of XY vertices retained per drawable
     * @param maxTotalVertices maximum total number of XY vertices retained across the entire report
     */
    public HostConflictPolygonQuery {
        Objects.requireNonNull(drawableIds, "drawableIds");
        drawableIds = List.copyOf(drawableIds);
        if (maxVerticesPerDrawable < 0) {
            throw new IllegalArgumentException(
                    "maxVerticesPerDrawable must not be negative: " + maxVerticesPerDrawable);
        }
        if (maxTotalVertices < 0) {
            throw new IllegalArgumentException("maxTotalVertices must not be negative: " + maxTotalVertices);
        }
        if (includeVertices && (maxVerticesPerDrawable == 0 || maxTotalVertices == 0)) {
            throw new IllegalArgumentException(
                    "maxVerticesPerDrawable and maxTotalVertices must be positive when includeVertices is true.");
        }
    }

    /**
     * Returns a counts-only query covering all drawables without reading vertex payloads.
     *
     * @return immutable counts-only query
     */
    public static HostConflictPolygonQuery countsOnly() {
        return new HostConflictPolygonQuery(false, true, List.of(), 0, 0);
    }

    /**
     * Returns a query that reads bounded XY conflict-polygon vertices for all drawables with
     * non-zero conflicts using the default vertex budgets.
     *
     * @return immutable vertex diagnostic query
     */
    public static HostConflictPolygonQuery withVertices() {
        return new HostConflictPolygonQuery(
                true, false, List.of(), DEFAULT_MAX_VERTICES_PER_DRAWABLE, DEFAULT_MAX_TOTAL_VERTICES);
    }

    /**
     * Returns a query scoped to specific drawables.
     *
     * @param drawableIds target drawable identifiers (empty list selects all drawables)
     * @param includeVertices whether to include bounded XY vertex coordinates
     * @return immutable scoped query
     */
    public static HostConflictPolygonQuery forDrawables(
            final List<ArtMeshId> drawableIds, final boolean includeVertices) {
        return new HostConflictPolygonQuery(
                includeVertices,
                true,
                drawableIds,
                includeVertices ? DEFAULT_MAX_VERTICES_PER_DRAWABLE : 0,
                includeVertices ? DEFAULT_MAX_TOTAL_VERTICES : 0);
    }
}
