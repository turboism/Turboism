package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;

/**
 * The typed {@code Data} payload of an object read ({@code GetObject} result).
 *
 * <p>Sealed to the six object types the editor can return, including {@link EditArtPathData} for
 * typed {@link EditSession} callers (official External API 1.1.0 routes continue to reject ArtPath
 * payloads at the wire boundary).
 */
@CubismEditor(from = "5.1.02", to = "5.3.99")
public sealed interface EditObjectData
        permits EditArtMeshData,
                EditArtPathData,
                EditPartData,
                EditWarpDeformerData,
                EditRotationDeformerData,
                EditGlueData {

    /**
     * Returns the object type this payload describes.
     *
     * @return the kind
     */
    EditObjectKind kind();
}
