package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of one {@link ArtPath} control point's surface binding to an {@code ArtMesh}
 * triangle.
 *
 * @param pointIndex zero-based control-point index on the owning ArtPath
 * @param pointId optional native control-point GUID text
 * @param targetArtMeshId target ArtMesh identifier within the owning model
 * @param surfacePoint triangle vertex indices and barycentric weights on the target ArtMesh
 */
@CubismEditor(from = "5.0.00")
public record ArtPathPointBinding(
        int pointIndex, Optional<String> pointId, ArtMeshId targetArtMeshId, TriangleSurfacePoint surfacePoint) {

    /**
     * Validates and normalizes the ArtPath point binding record.
     *
     * @param pointIndex zero-based control-point index on the owning ArtPath
     * @param pointId optional native control-point GUID text
     * @param targetArtMeshId target ArtMesh identifier within the owning model
     * @param surfacePoint triangle vertex indices and barycentric weights on the target ArtMesh
     */
    public ArtPathPointBinding {
        if (pointIndex < 0) {
            throw new IllegalArgumentException("pointIndex must be non-negative: " + pointIndex);
        }
        pointId = normalizeOptionalId(pointId);
        targetArtMeshId = Objects.requireNonNull(targetArtMeshId, "targetArtMeshId");
        surfacePoint = Objects.requireNonNull(surfacePoint, "surfacePoint");
    }

    private static Optional<String> normalizeOptionalId(final Optional<String> value) {
        final Optional<String> nonNull = Objects.requireNonNull(value, "pointId");
        if (nonNull.isEmpty()) {
            return Optional.empty();
        }
        final String trimmed = nonNull.orElseThrow().trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }
}
