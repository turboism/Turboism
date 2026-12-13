package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.OptionalInt;

/** Immutable statistics for one active Cubism model generation. */
@CubismEditor
public record ModelStatistics(
        int parameterCount,
        int partCount,
        int drawableCount,
        int artMeshCount,
        int deformerCount,
        int vertexCount,
        int triangleCount,
        int textureCount,
        int maskedDrawableCount,
        int maskGroupCount,
        OptionalInt offscreenRenderingCount,
        OptionalInt maxOffscreenDepth) {
    public ModelStatistics {
        ModelContracts.requireNonNegative(parameterCount, "parameterCount");
        ModelContracts.requireNonNegative(partCount, "partCount");
        ModelContracts.requireNonNegative(drawableCount, "drawableCount");
        ModelContracts.requireNonNegative(artMeshCount, "artMeshCount");
        ModelContracts.requireNonNegative(deformerCount, "deformerCount");
        ModelContracts.requireNonNegative(vertexCount, "vertexCount");
        ModelContracts.requireNonNegative(triangleCount, "triangleCount");
        ModelContracts.requireNonNegative(textureCount, "textureCount");
        ModelContracts.requireNonNegative(maskedDrawableCount, "maskedDrawableCount");
        ModelContracts.requireNonNegative(maskGroupCount, "maskGroupCount");
        offscreenRenderingCount = ModelContracts.requireNonNegative(offscreenRenderingCount, "offscreenRenderingCount");
        maxOffscreenDepth = ModelContracts.requireNonNegative(maxOffscreenDepth, "maxOffscreenDepth");
    }
}
