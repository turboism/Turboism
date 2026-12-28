package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable per-ArtMesh texel density measurement and heatmap classification.
 *
 * @param artMeshId stable ArtMesh identifier
 * @param artMeshName display name of the ArtMesh
 * @param modelImageId bound model image identifier, or empty string when unknown
 * @param textureWidth source texture width in pixels
 * @param textureHeight source texture height in pixels
 * @param atlasScale uniform scale factor applied in the texture atlas ({@code 1.0} for native unscaled)
 * @param nativeTexelsPerCanvasUnit area-weighted native density {@code sqrt(sum(uvPixelArea) / sum(canvasArea))}
 * @param effectiveTexelsPerCanvasUnit effective atlas density {@code nativeTexelsPerCanvasUnit * atlasScale}
 * @param heat clamped logarithmic heat value in {@code [-1.0, 1.0]} ({@code -1.0} at {@code <=0.25x},
 *     {@code 0.0} at {@code 1.0x}, {@code +1.0} at {@code >=4.0x})
 * @param status balance classification relative to the summary reference density
 * @param evaluatedTriangleCount count of non-degenerate triangles included in the measurement
 * @param canvasArea total evaluated triangle area in model canvas units squared
 * @param uvPixelArea total evaluated triangle area in unscaled source texture pixels squared
 */
@CubismEditor(from = "5.0.00")
public record ArtMeshTexelDensity(
        String artMeshId,
        String artMeshName,
        String modelImageId,
        int textureWidth,
        int textureHeight,
        double atlasScale,
        double nativeTexelsPerCanvasUnit,
        double effectiveTexelsPerCanvasUnit,
        double heat,
        TexelDensityStatus status,
        int evaluatedTriangleCount,
        double canvasArea,
        double uvPixelArea) {

    /**
     * Validates and constructs an {@code ArtMeshTexelDensity} record.
     *
     * @param artMeshId stable ArtMesh identifier
     * @param artMeshName display name of the ArtMesh
     * @param modelImageId bound model image identifier, or empty string when unknown
     * @param textureWidth source texture width in pixels
     * @param textureHeight source texture height in pixels
     * @param atlasScale uniform atlas scale factor
     * @param nativeTexelsPerCanvasUnit native texels per canvas unit
     * @param effectiveTexelsPerCanvasUnit effective texels per canvas unit after atlas scaling
     * @param heat logarithmic heat value in {@code [-1.0, 1.0]}
     * @param status density balance status
     * @param evaluatedTriangleCount number of valid triangles evaluated
     * @param canvasArea total triangle area in canvas units squared
     * @param uvPixelArea total triangle area in source texture pixels squared
     */
    public ArtMeshTexelDensity {
        artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
        artMeshName = artMeshName == null || artMeshName.isEmpty() ? artMeshId : artMeshName;
        modelImageId = modelImageId == null ? "" : modelImageId;
        if (textureWidth < 0 || textureHeight < 0) {
            throw new IllegalArgumentException("texture dimensions must not be negative");
        }
        if (!Double.isFinite(atlasScale) || atlasScale <= 0.0) {
            throw new IllegalArgumentException("atlasScale must be finite and positive");
        }
        if (!Double.isFinite(nativeTexelsPerCanvasUnit) || nativeTexelsPerCanvasUnit <= 0.0) {
            throw new IllegalArgumentException("nativeTexelsPerCanvasUnit must be finite and positive");
        }
        if (!Double.isFinite(effectiveTexelsPerCanvasUnit) || effectiveTexelsPerCanvasUnit <= 0.0) {
            throw new IllegalArgumentException("effectiveTexelsPerCanvasUnit must be finite and positive");
        }
        if (!Double.isFinite(heat) || heat < -1.0 || heat > 1.0) {
            throw new IllegalArgumentException("heat must be finite and in [-1.0, 1.0]");
        }
        status = Objects.requireNonNull(status, "status");
        if (evaluatedTriangleCount < 0) {
            throw new IllegalArgumentException("evaluatedTriangleCount must not be negative");
        }
        if (!Double.isFinite(canvasArea) || canvasArea < 0.0) {
            throw new IllegalArgumentException("canvasArea must be finite and non-negative");
        }
        if (!Double.isFinite(uvPixelArea) || uvPixelArea < 0.0) {
            throw new IllegalArgumentException("uvPixelArea must be finite and non-negative");
        }
    }
}
