package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.OptionalInt;

/**
 * Immutable statistics for one active Cubism model generation.
 *
 * @param parameterCount the parameter count
 * @param partCount the part count
 * @param drawableCount the drawable count
 * @param artMeshCount the art mesh count
 * @param deformerCount the deformer count
 * @param vertexCount the vertex count
 * @param triangleCount the triangle count
 * @param textureCount the texture count
 * @param maskedDrawableCount the masked drawable count
 * @param maskGroupCount the mask group count
 * @param offscreenRenderingCount the offscreen rendering count
 * @param maxOffscreenDepth the max offscreen depth
 */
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
    /**
     * Creates a new {@code ModelStatistics} instance.
     *
     * @param parameterCount the parameter count
     * @param partCount the part count
     * @param drawableCount the drawable count
     * @param artMeshCount the art mesh count
     * @param deformerCount the deformer count
     * @param vertexCount the vertex count
     * @param triangleCount the triangle count
     * @param textureCount the texture count
     * @param maskedDrawableCount the masked drawable count
     * @param maskGroupCount the mask group count
     * @param offscreenRenderingCount the offscreen rendering count
     * @param maxOffscreenDepth the max offscreen depth
     */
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
