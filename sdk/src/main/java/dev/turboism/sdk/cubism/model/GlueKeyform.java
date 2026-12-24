package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;

/**
 * A live reference to an existing, independently stored ordinary Glue keyform.
 * Obtained from {@link Glue#ordinaryKeyform(List)}, never from a detached snapshot.
 * Every operation checks the owning document/model generation and stored-form identity.
 * Replaced or deleted forms require a new lookup, even if their GUID is reused.
 */
@CubismEditor(from = "5.0.00")
public interface GlueKeyform {

    /**
     * Returns complete coordinates in parameter-GUID order; the returned list is detached.
     *
     * @return immutable list of parameter-GUID coordinates
     */
    List<GlueAuthoringSnapshot.Coordinate> coordinates();

    /**
     * Reads detached stored intensity, not the evaluated current form.
     *
     * @return detached stored form snapshot
     */
    GlueAuthoringSnapshot.Form snapshot();

    /**
     * Returns whether this tuple exactly matches every bound parameter's declared default.
     *
     * @return {@code true} when this keyform is the default keyform
     */
    boolean defaultKeyform();

    /**
     * Writes only this non-default ordinary form's stored intensity without clamping.
     * Other forms and vertex bindings remain unchanged; equal values are a no-op.
     * Participates in the Editor authoring transaction and its native Undo/Redo history.
     *
     * @param intensity finite intensity from 0 through 1, inclusive
     * @throws IllegalArgumentException when the requested intensity is non-finite or outside 0..1
     * @throws IllegalStateException when the reference or grid state prevents writing
     * @throws UnsupportedOperationException when targeting a default form or verified authoring is unavailable
     */
    void setIntensity(float intensity);
}
