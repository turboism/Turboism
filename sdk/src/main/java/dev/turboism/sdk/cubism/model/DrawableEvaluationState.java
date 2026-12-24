package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * One immutable Cubism Core drawable-evaluation snapshot.
 *
 * @param evaluatedVisible the evaluated visible
 * @param visibilityChanged the visibility changed
 * @param opacityChanged the opacity changed
 * @param drawOrderChanged the draw order changed
 * @param renderOrderChanged the render order changed
 * @param vertexPositionsChanged the vertex positions changed
 * @param blendColorChanged the blend color changed
 */
@CubismEditor
public record DrawableEvaluationState(
        boolean evaluatedVisible,
        boolean visibilityChanged,
        boolean opacityChanged,
        boolean drawOrderChanged,
        boolean renderOrderChanged,
        boolean vertexPositionsChanged,
        boolean blendColorChanged) {}
