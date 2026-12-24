package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.Objects;

/**
 * Typed identity of an Editor object that owns a parameter binding.
 *
 * @param type the type
 * @param id the ID
 */
@CubismEditor
public record ParameterBindingTarget(ParameterBindingTargetType type, String id) {
    /**
     * Creates a new {@code ParameterBindingTarget} instance.
     *
     * @param type the type
     * @param id the ID
     */
    public ParameterBindingTarget {
        type = Objects.requireNonNull(type, "type");
        id = Objects.requireNonNull(id, "id").trim();
        if (id.isEmpty()) {
            throw new IllegalArgumentException("id must not be blank");
        }
    }

    /**
     * @param id ArtMesh that owns the binding
     * @return a target naming that ArtMesh
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public static ParameterBindingTarget artMesh(final ArtMeshId id) {
        return new ParameterBindingTarget(
                ParameterBindingTargetType.ART_MESH,
                Objects.requireNonNull(id, "id").value());
    }

    /**
     * @param id ArtPath that owns the binding
     * @return a target naming that ArtPath
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public static ParameterBindingTarget artPath(final ArtPathId id) {
        return new ParameterBindingTarget(
                ParameterBindingTargetType.ART_PATH,
                Objects.requireNonNull(id, "id").value());
    }

    /**
     * @param id deformer that owns the binding; the caller is responsible for
     *     it actually being a warp deformer, which is not checked here
     * @return a target naming that warp deformer
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public static ParameterBindingTarget warpDeformer(final DeformerId id) {
        return new ParameterBindingTarget(
                ParameterBindingTargetType.WARP_DEFORMER,
                Objects.requireNonNull(id, "id").value());
    }

    /**
     * @param id deformer that owns the binding; the caller is responsible for
     *     it actually being a rotation deformer, which is not checked here
     * @return a target naming that rotation deformer
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public static ParameterBindingTarget rotationDeformer(final DeformerId id) {
        return new ParameterBindingTarget(
                ParameterBindingTargetType.ROTATION_DEFORMER,
                Objects.requireNonNull(id, "id").value());
    }

    /**
     * @param id Glue relation that owns the binding
     * @return a target naming that Glue relation
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public static ParameterBindingTarget glue(final GlueId id) {
        return new ParameterBindingTarget(
                ParameterBindingTargetType.GLUE,
                Objects.requireNonNull(id, "id").value());
    }

    /**
     * @param id Part that owns the binding (Cubism 5.3+)
     * @return a target naming that Part
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public static ParameterBindingTarget part(final PartId id) {
        return new ParameterBindingTarget(
                ParameterBindingTargetType.PART,
                Objects.requireNonNull(id, "id").value());
    }

    /**
     * @param id Model Alias that owns the binding (Cubism 5.3+)
     * @return a target naming that Alias
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public static ParameterBindingTarget alias(final AliasId id) {
        return new ParameterBindingTarget(
                ParameterBindingTargetType.ALIAS,
                Objects.requireNonNull(id, "id").value());
    }
}
