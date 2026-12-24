package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;

/**
 * A live reference to an existing, independently stored ordinary ArtPath keyform.
 * Obtained from {@link ArtPath#ordinaryKeyform(List)}, never from a detached snapshot.
 * Every operation checks the owning document/model generation and stored-form identity.
 * Replaced or deleted forms require a new lookup, even if their GUID is reused.
 */
@CubismEditor(from = "5.0.00")
public interface ArtPathKeyform {

    /**
     * Returns complete coordinates in parameter-GUID order; the returned list is detached.
     *
     * @return immutable list of parameter-GUID coordinates
     */
    List<ArtPathAuthoringSnapshot.Coordinate> coordinates();

    /**
     * Reads detached stored control points, draw order, and opacity, not the evaluated current form.
     *
     * @return detached stored form snapshot
     */
    ArtPathAuthoringSnapshot.Form snapshot();

    /**
     * Returns whether this tuple exactly matches every bound parameter's declared default.
     *
     * @return {@code true} when this keyform is the default keyform
     */
    boolean defaultKeyform();

    /**
     * Writes absolute stored control points (positions, widths, opacities, colors, and corner
     * flags) to this non-default ordinary form only. Draw order, opacity, and other forms remain
     * unchanged. Equal control points are a no-op.
     *
     * @param controlPoints non-empty ordered list of control points
     * @throws IllegalArgumentException when controlPoints is empty or invalid
     * @throws IllegalStateException when the reference or grid state prevents writing
     * @throws UnsupportedOperationException when targeting a default form or verified authoring is unavailable
     */
    void setControlPoints(List<ArtPathPoint> controlPoints);

    /**
     * Writes only this non-default ordinary form's draw order without clamping.
     *
     * @param drawOrder draw order from 0 through 1000, inclusive
     * @throws IllegalArgumentException when the requested order is outside that range
     * @throws IllegalStateException when the reference or grid state prevents writing
     * @throws UnsupportedOperationException when targeting a default form or verified authoring is unavailable
     */
    default void setDrawOrder(final int drawOrder) {
        throw new UnsupportedOperationException("stored ArtPath keyform draw order editing is unavailable");
    }

    /**
     * Writes only this non-default ordinary form's stored opacity without clamping.
     *
     * @param opacity finite opacity from 0 through 1, inclusive
     * @throws IllegalArgumentException when the requested opacity is non-finite or outside 0..1
     * @throws IllegalStateException when the reference or grid state prevents writing
     * @throws UnsupportedOperationException when targeting a default form or verified opacity authoring is unavailable
     */
    default void setOpacity(final float opacity) {
        throw new UnsupportedOperationException("stored ArtPath keyform opacity editing is unavailable");
    }

    /**
     * Writes only this non-default ordinary form's stored multiply color without clamping.
     *
     * @param color finite RGBA multiply color with channels from 0 through 1, inclusive
     * @throws IllegalArgumentException when any channel is outside 0..1
     * @throws IllegalStateException when the reference or grid state prevents writing
     * @throws UnsupportedOperationException when targeting a default form or verified color authoring is unavailable
     */
    default void setMultiplyColor(final Color color) {
        throw new UnsupportedOperationException("stored ArtPath keyform multiply color editing is unavailable");
    }

    /**
     * Writes only this non-default ordinary form's stored screen color without clamping.
     *
     * @param color finite RGBA screen color with channels from 0 through 1, inclusive
     * @throws IllegalArgumentException when any channel is outside 0..1
     * @throws IllegalStateException when the reference or grid state prevents writing
     * @throws UnsupportedOperationException when targeting a default form or verified color authoring is unavailable
     */
    default void setScreenColor(final Color color) {
        throw new UnsupportedOperationException("stored ArtPath keyform screen color editing is unavailable");
    }
}
