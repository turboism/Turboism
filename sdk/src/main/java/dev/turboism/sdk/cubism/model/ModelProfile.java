package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Immutable Editor model profile metrics for one Cubism model generation. */
@CubismEditor
public interface ModelProfile {

    /**
     * Returns the Editor pixels-per-unit for the model canvas.
     *
     * @return the pixels per unit
     */
    float pixelsPerUnit();

    /**
     * Returns the canvas origin X in pixels (Editor origin-in-pixels).
     *
     * @return the origin x pixels
     */
    float originXPixels();

    /**
     * Returns the canvas origin Y in pixels (Editor origin-in-pixels).
     *
     * @return the origin y pixels
     */
    float originYPixels();
}
