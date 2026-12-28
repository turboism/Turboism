package dev.turboism.plugin.modelimport3d.viewer;

import java.util.List;

/**
 * Plugin-owned default-pose scene. Arrays belong to this scene and are read-only to consumers.
 *
 * @param meshes the meshes
 * @param materials the materials
 * @param textures the textures
 * @param bounds the bounds
 * @param stats the stats
 * @param controls the controls
 */
public record ViewerScene(
        List<Mesh> meshes,
        List<Material> materials,
        List<Texture> textures,
        Bounds bounds,
        Stats stats,
        List<Control> controls) {
    /**
     * Takes immutable snapshots of the scene lists; arrays remain scene-owned.
     *
     * @param meshes the meshes
     * @param materials the materials
     * @param textures the textures
     * @param bounds the bounds
     * @param stats the stats
     * @param controls the controls
     */
    public ViewerScene {
        controls = List.copyOf(controls);
        meshes = List.copyOf(meshes);
        materials = List.copyOf(materials);
        textures = List.copyOf(textures);
    }

    /**
     * Creates a new {@code ViewerScene} instance.
     *
     * @param meshes the meshes
     * @param materials the materials
     * @param textures the textures
     * @param bounds the bounds
     * @param stats the stats
     */
    public ViewerScene(
            List<Mesh> meshes, List<Material> materials, List<Texture> textures, Bounds bounds, Stats stats) {
        this(meshes, materials, textures, bounds, stats, List.of());
    }

    /**
     * Explicit source control. Zero preserves the saved source state.
     *
     * @param id the id
     * @param name the name
     * @param minimum the minimum
     * @param maximum the maximum
     */
    public record Control(String id, String name, float minimum, float maximum) {
        /**
         * Creates a new {@code Control} instance.
         *
         * @param id the id
         * @param name the name
         * @param minimum the minimum
         * @param maximum the maximum
         */
        public Control {
            if (id == null
                    || id.isBlank()
                    || name == null
                    || name.isBlank()
                    || !Float.isFinite(minimum)
                    || !Float.isFinite(maximum)
                    || minimum > 0
                    || maximum < 0
                    || minimum == maximum) throw new IllegalArgumentException("invalid source control");
        }
    }

    /**
     * Source-space delta at one non-basic control key. Arrays are scene-owned.
     *
     * @param controlId the control id
     * @param key the key
     * @param deltas the deltas
     */
    public record ControlSample(String controlId, float key, float[] deltas) {
        /**
         * Creates a new {@code ControlSample} instance.
         *
         * @param controlId the control id
         * @param key the key
         * @param deltas the deltas
         */
        public ControlSample {
            if (controlId == null || controlId.isBlank() || !Float.isFinite(key) || key == 0 || deltas == null)
                throw new IllegalArgumentException("invalid control sample");
        }
    }

    /**
     * One multiplicative opacity parent. Independent factors compose by hierarchy.
     *
     * @param controlId the control id
     * @param base the base
     * @param target the target
     */
    public record OpacityControl(String controlId, float base, float target) {
        /**
         * Creates a new {@code OpacityControl} instance.
         *
         * @param controlId the control id
         * @param base the base
         * @param target the target
         */
        public OpacityControl {
            if (controlId == null
                    || controlId.isBlank()
                    || !Float.isFinite(base)
                    || !Float.isFinite(target)
                    || base < 0
                    || base > 1
                    || target < 0
                    || target > 1) throw new IllegalArgumentException("invalid source opacity factor");
        }
    }

    /**
     * Stores world-space geometry and the selected material UV channels.
     *
     * @param name the name
     * @param positions the positions
     * @param normals the normals
     * @param uvs the uvs
     * @param emissiveUvs the emissive uvs
     * @param colors the colors
     * @param indices the indices
     * @param materialIndex the material index
     * @param visible whether visible is enabled
     * @param appearanceGroup the appearance group
     * @param bodyPart the body part
     * @param controlSamples the control samples
     * @param opacityControls the opacity controls
     */
    public record Mesh(
            String name,
            float[] positions,
            float[] normals,
            float[] uvs,
            float[] emissiveUvs,
            float[] colors,
            int[] indices,
            int materialIndex,
            boolean visible,
            String appearanceGroup,
            String bodyPart,
            List<ControlSample> controlSamples,
            List<OpacityControl> opacityControls) {
        /**
         * Creates a new {@code Mesh} instance.
         *
         * @param name the name
         * @param positions the positions
         * @param normals the normals
         * @param uvs the uvs
         * @param emissiveUvs the emissive uvs
         * @param colors the colors
         * @param indices the indices
         * @param materialIndex the material index
         * @param visible whether visible is enabled
         * @param appearanceGroup the appearance group
         * @param bodyPart the body part
         * @param controlSamples the control samples
         * @param opacityControls the opacity controls
         */
        public Mesh {
            controlSamples = List.copyOf(controlSamples);
            opacityControls = List.copyOf(opacityControls);
        }

        /**
         * Saved-state opacity, including independent multiplicative parent controls.
         *
         * @return the default opacity
         */
        public float defaultOpacity() {
            float value = visible ? 1f : 0f;
            for (var factor : opacityControls) value *= factor.base();
            return value;
        }

        /**
         * Creates a new {@code Mesh} instance.
         *
         * @param name the name
         * @param positions the positions
         * @param normals the normals
         * @param uvs the uvs
         * @param emissiveUvs the emissive uvs
         * @param colors the colors
         * @param indices the indices
         * @param materialIndex the material index
         * @param visible whether visible is enabled
         * @param appearanceGroup the appearance group
         * @param bodyPart the body part
         */
        public Mesh(
                String name,
                float[] positions,
                float[] normals,
                float[] uvs,
                float[] emissiveUvs,
                float[] colors,
                int[] indices,
                int materialIndex,
                boolean visible,
                String appearanceGroup,
                String bodyPart) {
            this(
                    name,
                    positions,
                    normals,
                    uvs,
                    emissiveUvs,
                    colors,
                    indices,
                    materialIndex,
                    visible,
                    appearanceGroup,
                    bodyPart,
                    List.of(),
                    List.of());
        }

        /**
         * Creates a new {@code Mesh} instance.
         *
         * @param name the name
         * @param positions the positions
         * @param normals the normals
         * @param uvs the uvs
         * @param emissiveUvs the emissive uvs
         * @param colors the colors
         * @param indices the indices
         * @param materialIndex the material index
         * @param visible whether visible is enabled
         * @param appearanceGroup the appearance group
         */
        public Mesh(
                String name,
                float[] positions,
                float[] normals,
                float[] uvs,
                float[] emissiveUvs,
                float[] colors,
                int[] indices,
                int materialIndex,
                boolean visible,
                String appearanceGroup) {
            this(
                    name,
                    positions,
                    normals,
                    uvs,
                    emissiveUvs,
                    colors,
                    indices,
                    materialIndex,
                    visible,
                    appearanceGroup,
                    "");
        }

        /**
         * Creates a new {@code Mesh} instance.
         *
         * @param name the name
         * @param positions the positions
         * @param normals the normals
         * @param uvs the uvs
         * @param emissiveUvs the emissive uvs
         * @param colors the colors
         * @param indices the indices
         * @param materialIndex the material index
         * @param visible whether visible is enabled
         */
        public Mesh(
                String name,
                float[] positions,
                float[] normals,
                float[] uvs,
                float[] emissiveUvs,
                float[] colors,
                int[] indices,
                int materialIndex,
                boolean visible) {
            this(name, positions, normals, uvs, emissiveUvs, colors, indices, materialIndex, visible, name);
        }

        /**
         * Creates a new {@code Mesh} instance.
         *
         * @param name the name
         * @param positions the positions
         * @param normals the normals
         * @param uvs the uvs
         * @param emissiveUvs the emissive uvs
         * @param colors the colors
         * @param indices the indices
         * @param materialIndex the material index
         */
        public Mesh(
                String name,
                float[] positions,
                float[] normals,
                float[] uvs,
                float[] emissiveUvs,
                float[] colors,
                int[] indices,
                int materialIndex) {
            this(name, positions, normals, uvs, emissiveUvs, colors, indices, materialIndex, true);
        }
    }

    /**
     * Stores source material color, transparency and texture assignments.
     *
     * @param name the name
     * @param baseColorFactor the base color factor
     * @param baseColorTexture the base color texture
     * @param emissiveTexture the emissive texture
     * @param emissiveFactor the emissive factor
     * @param alphaMode the alpha mode
     * @param alphaCutoff the alpha cutoff
     * @param doubleSided whether double sided is enabled
     * @param unlit whether unlit is enabled
     */
    public record Material(
            String name,
            float[] baseColorFactor,
            int baseColorTexture,
            int emissiveTexture,
            float[] emissiveFactor,
            String alphaMode,
            float alphaCutoff,
            boolean doubleSided,
            boolean unlit) {}

    /**
     * Stores decoded pixels in top-left-origin ARGB order.
     *
     * @param width the width
     * @param height the height
     * @param argb the argb
     */
    public record Texture(int width, int height, int[] argb) {}

    /**
     * Stores the world-space axis-aligned scene bounds.
     *
     * @param minX the min x
     * @param minY the min y
     * @param minZ the min z
     * @param maxX the max x
     * @param maxY the max y
     * @param maxZ the max z
     */
    public record Bounds(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {}

    /**
     * Reports input size and decoded scene counts.
     *
     * @param sourceBytes the source bytes
     * @param meshCount the mesh count
     * @param triangleCount the triangle count
     * @param materialCount the material count
     * @param textureCount the texture count
     * @param skinCount the skin count
     * @param morphTargetCount the morph target count
     */
    public record Stats(
            long sourceBytes,
            int meshCount,
            int triangleCount,
            int materialCount,
            int textureCount,
            int skinCount,
            int morphTargetCount) {}
}
