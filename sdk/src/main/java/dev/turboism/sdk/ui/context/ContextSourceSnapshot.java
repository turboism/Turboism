package dev.turboism.sdk.ui.context;

import java.util.Optional;

/**
 * Typed source context for a host context-menu or UI invocation.
 *
 * <p>It intentionally exposes only Turboism-owned IDs and semantic context
 * kinds, never native menu/source objects.</p>
 *
 * @param sourceId the source ID
 * @param contextKind the context kind
 * @param modelObjectId the model object ID
 * @param parameterId the parameter ID
 * @param artMeshId the art mesh ID
 * @param deformerId the deformer ID
 */
public record ContextSourceSnapshot(
        String sourceId,
        String contextKind,
        Optional<String> modelObjectId,
        Optional<String> parameterId,
        Optional<String> artMeshId,
        Optional<String> deformerId) {
    /**
     * Creates a new {@code ContextSourceSnapshot} instance.
     *
     * @param sourceId the source ID
     * @param contextKind the context kind
     * @param modelObjectId the model object ID
     * @param parameterId the parameter ID
     * @param artMeshId the art mesh ID
     * @param deformerId the deformer ID
     */
    public ContextSourceSnapshot {
        if (sourceId == null || sourceId.isBlank()) {
            throw new IllegalArgumentException("sourceId must not be null or blank");
        }
        if (contextKind == null || contextKind.isBlank()) {
            throw new IllegalArgumentException("contextKind must not be null or blank");
        }
        modelObjectId = java.util.Objects.requireNonNull(modelObjectId, "modelObjectId");
        parameterId = java.util.Objects.requireNonNull(parameterId, "parameterId");
        artMeshId = java.util.Objects.requireNonNull(artMeshId, "artMeshId");
        deformerId = java.util.Objects.requireNonNull(deformerId, "deformerId");
    }
}
