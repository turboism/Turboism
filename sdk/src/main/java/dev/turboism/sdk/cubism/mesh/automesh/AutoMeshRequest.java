package dev.turboism.sdk.cubism.mesh.automesh;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Everything one auto-mesh run may read: the target snapshot, its texture input, the authored
 * keyform count and the resolved parameter values.
 *
 * <p>The runtime builds the request on the Editor UI thread and hands it to an {@link
 * AutoMeshCompute} running off that thread, so the snapshot is immutable and the compute never
 * touches the live model.</p>
 *
 * <p>{@link #geometry()} carries positions in the ArtMesh source base position space, not the
 * current keyform, so the request and the returned layout share one space. Its uvs and triangle
 * indices also come from the ArtMesh source. The runtime refuses a target whose host cannot
 * expose the source base geometry, so no request and no result use another position space.</p>
 *
 * <p>{@link #keyformCount()} is the number of keyforms the target ArtMesh carries. The runtime
 * derives every stored form from the one returned layout and writes them in one batch. A compute
 * function receives no per-keyform geometry and returns no per-keyform layout.</p>
 *
 * <p>{@link #parameterValues()} holds canonical text for every parameter the run resolved; nested
 * object, array and map values use strict canonical JSON text, and a parameter absent from the map
 * keeps the default declared by its descriptor.</p>
 *
 * @param targetId the target ID
 * @param geometry the geometry
 * @param texture the texture
 * @param keyformCount the keyform count
 * @param parameterValues the parameter values
 */
@CubismEditor
public record AutoMeshRequest(
        String targetId,
        ArtMeshGeometry geometry,
        Optional<TexturePixels> texture,
        int keyformCount,
        Map<String, String> parameterValues) {

    /**
     * Creates a new {@code AutoMeshRequest} instance.
     *
     * @param targetId the target ID
     * @param geometry the geometry
     * @param texture the texture
     * @param keyformCount the keyform count
     * @param parameterValues the parameter values
     */
    public AutoMeshRequest {
        targetId = AutoMeshContracts.requireHostId(targetId, "targetId");
        geometry = Objects.requireNonNull(geometry, "geometry");
        texture = Objects.requireNonNull(texture, "texture");
        if (keyformCount < 1) {
            throw new IllegalArgumentException("keyformCount must be at least 1");
        }
        Objects.requireNonNull(parameterValues, "parameterValues");
        final LinkedHashMap<String, String> copied = new LinkedHashMap<>();
        parameterValues.forEach((parameterId, value) -> copied.put(
                AutoMeshContracts.requireId(parameterId, "parameterValues key"),
                AutoMeshContracts.requireValue(value, "parameterValues[" + parameterId + "]")));
        parameterValues = Collections.unmodifiableMap(copied);
    }
}
