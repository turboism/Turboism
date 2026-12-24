package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;

/**
 * A live reference to an existing, independently stored ordinary ArtMesh keyform.
 * Obtained from {@link Drawable#ordinaryKeyform(List)}, never from a detached snapshot.
 * Every operation checks the owning document/model generation and stored-form identity.
 * Replaced or deleted forms require a new lookup, even if their GUID is reused.
 */
@CubismEditor(from = "5.0.00")
public interface ArtMeshKeyform {
    /**
     * Complete coordinates in parameter-GUID order; the returned list is detached.
     *
     * @return the coordinates
     */
    List<ArtMeshAuthoringSnapshot.Coordinate> coordinates();

    /**
     * Reads detached stored positions and draw order, not the evaluated current form.
     *
     * @return the snapshot
     */
    ArtMeshAuthoringSnapshot.Form snapshot();

    /**
     * Whether this tuple exactly matches every bound parameter's declared default.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean defaultKeyform();

    /**
     * Writes absolute stored positions to this ordinary form only.
     * Source positions, UVs, indices, vertex count, draw order, opacity and other forms are unchanged.
     * Equal positions are a no-op. This operation participates in the Editor authoring transaction.
     *
     * @param positions finite positions in the existing vertex order
     * @throws IllegalArgumentException when the vertex count does not match
     * @throws IllegalStateException when the reference, grid, source geometry or default-keyform lock prevents writing
     * @throws UnsupportedOperationException when verified authoring is unavailable
     */
    void setPositions(List<Point2> positions);

    /**
     * Writes only this ordinary form's draw order without clamping.
     * Positions, source geometry, opacity and other forms are unchanged; equal values are a no-op.
     * Participates in the Editor authoring transaction and its native Undo/Redo history.
     *
     * @param drawOrder draw order from 0 through 1000, inclusive
     * @throws IllegalArgumentException when the requested order is outside that range
     * @throws IllegalStateException when the reference, grid, source geometry or default-keyform lock prevents writing
     * @throws UnsupportedOperationException when verified authoring is unavailable
     */
    default void setDrawOrder(final int drawOrder) {
        throw new UnsupportedOperationException("stored keyform draw order editing is unavailable");
    }

    /**
     * Writes only this ordinary form's stored opacity without clamping.
     * Positions, draw order, source geometry and other forms are unchanged; equal values are a no-op.
     * Participates in the Editor authoring transaction and its native Undo/Redo history.
     *
     * @param opacity finite opacity from 0 through 1, inclusive
     * @throws IllegalArgumentException when the requested opacity is non-finite or outside 0..1
     * @throws IllegalStateException when the reference, grid, source geometry or default-keyform lock prevents writing
     * @throws UnsupportedOperationException when verified opacity authoring is unavailable
     */
    default void setOpacity(final float opacity) {
        throw new UnsupportedOperationException("stored keyform opacity editing is unavailable");
    }

    /**
     * Writes only this ordinary form's stored multiply color without clamping.
     * Positions, draw order, opacity, screen color, source geometry and other forms are unchanged;
     * equal values are a no-op. Participates in the Editor authoring transaction and its native
     * Undo/Redo history.
     *
     * @param color finite RGBA multiply color with channels from 0 through 1, inclusive
     * @throws IllegalArgumentException when any channel is outside 0..1
     * @throws IllegalStateException when the reference, grid, source geometry or default-keyform lock prevents writing
     * @throws UnsupportedOperationException when verified color authoring is unavailable
     */
    default void setMultiplyColor(final Color color) {
        throw new UnsupportedOperationException("stored keyform multiply color editing is unavailable");
    }

    /**
     * Writes only this ordinary form's stored screen color without clamping.
     * Positions, draw order, opacity, multiply color, source geometry and other forms are unchanged;
     * equal values are a no-op. Participates in the Editor authoring transaction and its native
     * Undo/Redo history.
     *
     * @param color finite RGBA screen color with channels from 0 through 1, inclusive
     * @throws IllegalArgumentException when any channel is outside 0..1
     * @throws IllegalStateException when the reference, grid, source geometry or default-keyform lock prevents writing
     * @throws UnsupportedOperationException when verified color authoring is unavailable
     */
    default void setScreenColor(final Color color) {
        throw new UnsupportedOperationException("stored keyform screen color editing is unavailable");
    }
}
