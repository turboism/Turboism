package dev.turboism.sdk.cubism.deformbrush;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable summary of native deformation brush capabilities available on the active Cubism host.
 *
 * @param available whether the native deform brush slice is verified and bound
 * @param deformBrushSupported whether {@link DeformBrushKind#DEFORM} is available ({@code 5.0.00+})
 * @param reshapeWarpDeformerBrushSupported whether {@link DeformBrushKind#RESHAPE_WARP_DEFORMER} is available ({@code 5.0.00+})
 * @param expansionBrushSupported whether {@link DeformBrushKind#EXPANSION} is available ({@code 5.3.00+})
 * @param shapeAndRotationSupported whether {@link DeformBrushShape} and rotation angle settings are available ({@code 5.3.00+})
 * @param meshEditorDeformBrushSupported whether {@link DeformBrushKind#MESH_EDITOR_DEFORM} is available ({@code 5.3.04+})
 * @param cubismVersion verified Cubism Editor version string, or empty string when unavailable
 */
@CubismEditor(from = "5.0.00")
public record DeformBrushCapabilities(
        boolean available,
        boolean deformBrushSupported,
        boolean reshapeWarpDeformerBrushSupported,
        boolean expansionBrushSupported,
        boolean shapeAndRotationSupported,
        boolean meshEditorDeformBrushSupported,
        String cubismVersion) {

    private static final DeformBrushCapabilities UNAVAILABLE =
            new DeformBrushCapabilities(false, false, false, false, false, false, "");

    /**
     * Normalizes the version string.
     *
     * @param available whether the service is available
     * @param deformBrushSupported whether modeling deform brush is supported
     * @param reshapeWarpDeformerBrushSupported whether reshape warp deformer brush is supported
     * @param expansionBrushSupported whether expansion/shrink brush is supported
     * @param shapeAndRotationSupported whether brush shape and rotation are supported
     * @param meshEditorDeformBrushSupported whether mesh editor deform brush is supported
     * @param cubismVersion verified Cubism Editor version string
     */
    public DeformBrushCapabilities {
        cubismVersion = cubismVersion == null ? "" : cubismVersion;
    }

    /**
     * Returns an unavailable capabilities snapshot reporting all capabilities as unsupported.
     *
     * @return unavailable capabilities instance
     */
    public static DeformBrushCapabilities unavailable() {
        return UNAVAILABLE;
    }

    /**
     * Returns whether the given brush kind is supported on the active host.
     *
     * @param kind brush kind to query
     * @return {@code true} if supported, {@code false} otherwise
     */
    public boolean supports(final DeformBrushKind kind) {
        Objects.requireNonNull(kind, "kind");
        if (!available) {
            return false;
        }
        return switch (kind) {
            case DEFORM -> deformBrushSupported;
            case RESHAPE_WARP_DEFORMER -> reshapeWarpDeformerBrushSupported;
            case EXPANSION -> expansionBrushSupported;
            case MESH_EDITOR_DEFORM -> meshEditorDeformBrushSupported;
        };
    }
}
