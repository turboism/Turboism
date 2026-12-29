package dev.turboism.plugin.modelimport3d.model;

import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.Objects;

/** SurfaceImportRequest for 3D model import. */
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
    /** Max projected vertices value. */
    public static final long MAX_PROJECTED_VERTICES = 20_000_000;

    /**
     * Creates a new {@code SurfaceImportRequest} instance.
     *
     * @param name the name
     * @param yaw the yaw
     * @param pitch the pitch
     * @param camera the camera
     * @param yawLimit the yaw limit
     * @param pitchLimit the pitch limit
     * @param maxProjectedVertices the max projected vertices
     * @param roll the roll
     */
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

    /**
     * Creates a new {@code SurfaceImportRequest} instance.
     *
     * @param name the name
     * @param yaw the yaw
     * @param pitch the pitch
     * @param camera the camera
     * @param yawLimit the yaw limit
     * @param pitchLimit the pitch limit
     * @param maxProjectedVertices the max projected vertices
     */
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

    /**
     * Returns or handles label.
     *
     * @param key the key
     * @param fallback the fallback
     * @return the label result
     */
    public String label(String key, String fallback) {
        return labels.getOrDefault(key, fallback);
    }

    /**
     * Returns or handles rotation name.
     *
     * @param axis the axis
     * @return the rotation name result
     */
    public String rotationName(String axis) {
        return ModelObjectNames.rotationName(name, labels, axis);
    }

    /**
     * Returns or handles local action name.
     *
     * @param partition the partition
     * @return the local action name result
     */
    public String localActionName(int partition) {
        return ModelObjectNames.localActionName(labels, partition);
    }

    /**
     * Returns or handles placement name.
     *
     * @return the placement name result
     */
    public String placementName() {
        return ModelObjectNames.placementName(name, labels);
    }

    /**
     * Returns or handles warp name.
     *
     * @return the warp name result
     */
    public String warpName() {
        return ModelObjectNames.warpName(name, labels);
    }

    /**
     * Returns or handles partition name.
     *
     * @param partition the partition
     * @return the partition name result
     */
    public String partitionName(int partition) {
        return ModelObjectNames.partitionName(name, labels, partition);
    }

    /**
     * Returns or handles surface name.
     *
     * @param surface the surface
     * @return the surface name result
     */
    public String surfaceName(int surface) {
        return ModelObjectNames.surfaceName(name, labels, surface);
    }

    /**
     * Returns or handles mesh name.
     *
     * @param index the index
     * @return the mesh name result
     */
    public String meshName(int index) {
        return ModelObjectNames.meshName(name, labels, index);
    }

    /**
     * Returns or handles partition mesh name.
     *
     * @param sourceMeshName the source mesh name
     * @param partition the partition
     * @return the partition mesh name result
     */
    public String partitionMeshName(String sourceMeshName, int partition) {
        return ModelObjectNames.partitionMeshName(name, labels, sourceMeshName, partition);
    }

    /**
     * Returns or handles appearance group name.
     *
     * @param rawGroup the raw group
     * @param singleSourceMesh the single source mesh
     * @return the appearance group name result
     */
    public String appearanceGroupName(String rawGroup, boolean singleSourceMesh) {
        return ModelObjectNames.appearanceGroupName(name, labels, rawGroup, singleSourceMesh);
    }

    /**
     * Returns or handles body part name.
     *
     * @param rawBodyPart the raw body part
     * @return the body part name result
     */
    public String bodyPartName(String rawBodyPart) {
        return ModelObjectNames.bodyPartName(labels, rawBodyPart);
    }

    /**
     * Returns or handles simple mesh name.
     *
     * @param oneBasedIndex the one based index
     * @return the simple mesh name result
     */
    public String simpleMeshName(int oneBasedIndex) {
        return labels.containsKey(ModelObjectNames.KEY_MESH) ? meshName(oneBasedIndex) : name + "_" + oneBasedIndex;
    }

    /**
     * Returns or handles vertex mesh name.
     *
     * @param index the index
     * @return the vertex mesh name result
     */
    public String vertexMeshName(int index) {
        return labels.containsKey(ModelObjectNames.KEY_MESH) ? meshName(index) : surfaceName(index);
    }

    /**
     * Returns or handles layered mesh name.
     *
     * @param index the index
     * @return the layered mesh name result
     */
    public String layeredMeshName(int index) {
        return labels.containsKey(ModelObjectNames.KEY_MESH) ? meshName(index) : name + " " + index;
    }

    /**
     * Creates a new {@code SurfaceImportRequest} instance.
     *
     * @param name the name
     * @param yaw the yaw
     * @param pitch the pitch
     * @param camera the camera
     * @param yawLimit the yaw limit
     * @param pitchLimit the pitch limit
     * @param maxProjectedVertices the max projected vertices
     * @param roll the roll
     * @param labels the labels
     */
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
