package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.cubism.model.Canvas;

/**
 * Immutable adapter-owned canvas metrics of one owned Core model.
 *
 * <p>Values are copied from the Core {@code CubismCanvasInfo} surface at read time;
 * the projection never holds a Core object.</p>
 *
 * @param widthPixels the width pixels
 * @param heightPixels the height pixels
 * @param originXPixels the origin x pixels
 * @param originYPixels the origin y pixels
 * @param pixelsPerUnit the pixels per unit
 */
public record OwnedCanvasInfo(
        float widthPixels, float heightPixels, float originXPixels, float originYPixels, float pixelsPerUnit)
        implements Canvas {

    /**
     * Creates a new {@code OwnedCanvasInfo} instance.
     *
     * @param widthPixels the width pixels
     * @param heightPixels the height pixels
     * @param originXPixels the origin x pixels
     * @param originYPixels the origin y pixels
     * @param pixelsPerUnit the pixels per unit
     */
    public OwnedCanvasInfo {
        CoreModelContracts.requireFinite(widthPixels, "widthPixels");
        CoreModelContracts.requireFinite(heightPixels, "heightPixels");
        CoreModelContracts.requireFinite(originXPixels, "originXPixels");
        CoreModelContracts.requireFinite(originYPixels, "originYPixels");
        CoreModelContracts.requireFinite(pixelsPerUnit, "pixelsPerUnit");
    }
}
