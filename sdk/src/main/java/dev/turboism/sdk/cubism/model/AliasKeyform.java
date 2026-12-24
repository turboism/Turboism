package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;

/**
 * A live reference to an existing, independently stored ordinary Model Alias keyform
 * ({@code CAliasForm}). Obtained from {@link Alias#ordinaryKeyform(List)}, never from a detached
 * snapshot. Every operation checks the owning document/model generation and stored-form identity.
 */
@CubismEditor(from = "5.3.00")
public interface AliasKeyform {

    /**
     * Returns complete coordinates in parameter-GUID order; the returned list is detached.
     *
     * @return immutable list of parameter-GUID coordinates
     */
    List<AliasAuthoringSnapshot.Coordinate> coordinates();

    /**
     * Reads detached stored opacity, draw order, multiply color, and screen color, not the
     * evaluated current form.
     *
     * @return detached stored form snapshot
     */
    AliasAuthoringSnapshot.Form snapshot();

    /**
     * Returns whether this tuple exactly matches every bound parameter's declared default.
     *
     * @return {@code true} when this keyform is the default keyform
     */
    boolean defaultKeyform();

    /**
     * Writes only this non-default ordinary form's stored opacity without clamping.
     *
     * @param opacity finite opacity from 0 through 1, inclusive
     * @throws IllegalArgumentException when the requested opacity is non-finite or outside 0..1
     * @throws IllegalStateException when the reference or grid state prevents writing
     * @throws UnsupportedOperationException when targeting a default form or verified authoring is unavailable
     */
    default void setOpacity(final float opacity) {
        throw new UnsupportedOperationException("stored Alias keyform opacity editing is unavailable");
    }

    /**
     * Writes only this non-default ordinary form's draw order without clamping.
     *
     * @param drawOrder draw order from 0 through 1000, inclusive
     * @throws IllegalArgumentException when the requested order is outside that range
     * @throws IllegalStateException when the reference or grid state prevents writing
     * @throws UnsupportedOperationException when targeting a default form or verified authoring is unavailable
     */
    default void setDrawOrder(final int drawOrder) {
        throw new UnsupportedOperationException("stored Alias keyform draw order editing is unavailable");
    }

    /**
     * Writes only this non-default ordinary form's multiply color.
     *
     * @param color multiply color with finite channels in {@code [0, 1]}
     * @throws IllegalArgumentException when {@code color} is invalid
     * @throws IllegalStateException when the reference or grid state prevents writing
     * @throws UnsupportedOperationException when targeting a default form or verified authoring is unavailable
     */
    default void setMultiplyColor(final Color color) {
        throw new UnsupportedOperationException("stored Alias keyform multiply color editing is unavailable");
    }

    /**
     * Writes only this non-default ordinary form's screen color.
     *
     * @param color screen color with finite channels in {@code [0, 1]}
     * @throws IllegalArgumentException when {@code color} is invalid
     * @throws IllegalStateException when the reference or grid state prevents writing
     * @throws UnsupportedOperationException when targeting a default form or verified authoring is unavailable
     */
    default void setScreenColor(final Color color) {
        throw new UnsupportedOperationException("stored Alias keyform screen color editing is unavailable");
    }
}
