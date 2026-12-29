package dev.turboism.plugin.modelimport3d.model;

import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.Objects;

public record SurfaceImportRequest(
        String name,
        ParameterId yaw,
        ParameterId pitch,
        SurfaceProjection.Camera camera,
        double yawLimit,
        double pitchLimit,
        long maxProjectedVertices,
        java.util.Optional<ParameterId> roll,
        java.util.Map<String, String> labels) {
    public static final long MAX_PROJECTED_VERTICES = 20_000_000;

    public SurfaceImportRequest(
            String name,
            ParameterId yaw,
            ParameterId pitch,
            SurfaceProjection.Camera camera,
            double yawLimit,
            double pitchLimit,
            long maxProjectedVertices,
            java.util.Optional<ParameterId> roll) {
        this(name, yaw, pitch, camera, yawLimit, pitchLimit, maxProjectedVertices, roll, java.util.Map.of());
    }

    public SurfaceImportRequest(
            String name,
            ParameterId yaw,
            ParameterId pitch,
            SurfaceProjection.Camera camera,
            double yawLimit,
            double pitchLimit,
            long maxProjectedVertices) {
        this(name, yaw, pitch, camera, yawLimit, pitchLimit, maxProjectedVertices, java.util.Optional.empty());
    }

    public String label(String key, String fallback) {
        return labels.getOrDefault(key, fallback);
    }

    public String rotationName(String axis) {
        return ModelObjectNames.rotationName(name, labels, axis);
    }

    public String localActionName(int partition) {
        return ModelObjectNames.localActionName(labels, partition);
    }

    public String placementName() {
        return ModelObjectNames.placementName(name, labels);
    }

    public String warpName() {
        return ModelObjectNames.warpName(name, labels);
    }

    public String partitionName(int partition) {
        return ModelObjectNames.partitionName(name, labels, partition);
    }

    public String surfaceName(int surface) {
        return ModelObjectNames.surfaceName(name, labels, surface);
    }

    public String meshName(int index) {
        return ModelObjectNames.meshName(name, labels, index);
    }

    public String partitionMeshName(String sourceMeshName, int partition) {
        return ModelObjectNames.partitionMeshName(name, labels, sourceMeshName, partition);
    }

    public String appearanceGroupName(String rawGroup, boolean singleSourceMesh) {
        return ModelObjectNames.appearanceGroupName(name, labels, rawGroup, singleSourceMesh);
    }

    public String bodyPartName(String rawBodyPart) {
        return ModelObjectNames.bodyPartName(labels, rawBodyPart);
    }

    public String simpleMeshName(int oneBasedIndex) {
        return labels.containsKey(ModelObjectNames.KEY_MESH) ? meshName(oneBasedIndex) : name + "_" + oneBasedIndex;
    }

    public String vertexMeshName(int index) {
        return labels.containsKey(ModelObjectNames.KEY_MESH) ? meshName(index) : surfaceName(index);
    }

    public String layeredMeshName(int index) {
        return labels.containsKey(ModelObjectNames.KEY_MESH) ? meshName(index) : name + " " + index;
    }

    public SurfaceImportRequest {
        labels = java.util.Map.copyOf(labels);
        name = Objects.requireNonNull(name, "name").strip();
        Objects.requireNonNull(yaw, "yaw");
        Objects.requireNonNull(pitch, "pitch");
        Objects.requireNonNull(camera, "camera");
        roll = Objects.requireNonNull(roll, "roll");
        if (roll.filter(id -> id.equals(yaw) || id.equals(pitch)).isPresent())
            throw new IllegalArgumentException("rotation axes must be distinct");
        if (name.isEmpty()
                || name.length() > 80
                || yaw.equals(pitch)
                || !Double.isFinite(yawLimit)
                || !Double.isFinite(pitchLimit)
                || yawLimit <= 0
                || yawLimit > 180
                || pitchLimit <= 0
                || pitchLimit > 180
                || maxProjectedVertices < 1
                || maxProjectedVertices > MAX_PROJECTED_VERTICES) {
            throw new IllegalArgumentException("invalid import name, axes, rotation domain or allocation budget");
        }
    }
}
