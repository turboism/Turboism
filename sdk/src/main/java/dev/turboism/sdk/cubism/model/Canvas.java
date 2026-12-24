package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Immutable canvas metrics for one Cubism model generation. */
@CubismEditor(from = "5.0.00")
public interface Canvas {

    /**
     * Returns the canvas width in pixels.
     *
     * @return the width pixels
     */
    float widthPixels();

    /**
     * Returns the canvas height in pixels.
     *
     * @return the height pixels
     */
    float heightPixels();

    /**
     * Returns the canvas origin X offset in pixels.
     *
     * @return the origin x pixels
     */
    float originXPixels();

    /**
     * Returns the canvas origin Y offset in pixels.
     *
     * @return the origin y pixels
     */
    float originYPixels();

    /**
     * Returns the canvas pixels-per-unit scale factor.
     *
     * @return the pixels per unit
     */
    float pixelsPerUnit();
}
