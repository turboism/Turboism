package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.Objects;
import java.util.Optional;

/** Typed creation requests for model objects. */
@CubismEditor
public sealed interface ModelObjectCreateRequest
        permits ModelObjectCreateRequest.Part,
                ModelObjectCreateRequest.ArtMesh,
                ModelObjectCreateRequest.ArtPath,
                ModelObjectCreateRequest.WarpDeformer,
                ModelObjectCreateRequest.RotationDeformer,
                ModelObjectCreateRequest.Glue {

    /**
     * Returns the kind of model object this request creates.
     *
     * @return the kind
     */
    ModelObjectKind kind();

    /**
     * Returns the new object's display name.
     *
     * @return the name
     */
    String name();

    /**
     * Returns the intended parent, or empty to attach at the model root.
     *
     * @return an optional parent
     */
    Optional<ModelObjectReference> parent();

    /**
     * Creates a Part; a {@code parent}, when present, must itself be a Part.
     *
     * @param name the name
     * @param parent the parent
     */
    record Part(String name, Optional<ModelObjectReference> parent) implements ModelObjectCreateRequest {
        /**
         * Creates a new {@code Part} instance.
         *
         * @param name the name
         * @param parent the parent
         */
        public Part {
            name = ModelObjectDescriptor.normalizeName(name);
            parent = checkedParent(parent, true);
        }

        @Override
        public ModelObjectKind kind() {
            return ModelObjectKind.PART;
        }
    }

    /**
     * Creates an ArtMesh with explicit geometry under a Part or Deformer parent.
     *
     * @param name the name
     * @param parent the parent
     * @param geometry the geometry
     */
    record ArtMesh(String name, Optional<ModelObjectReference> parent, ArtMeshGeometry geometry)
            implements ModelObjectCreateRequest {
        /**
         * Creates a new {@code ArtMesh} instance.
         *
         * @param name the name
         * @param parent the parent
         * @param geometry the geometry
         */
        public ArtMesh {
            name = ModelObjectDescriptor.normalizeName(name);
            parent = checkedParent(parent, false);
            geometry = Objects.requireNonNull(geometry, "geometry");
        }

        @Override
        public ModelObjectKind kind() {
            return ModelObjectKind.ART_MESH;
        }
    }

    /**
     * Creates an ArtPath with explicit geometry under a Part or Deformer parent.
     *
     * @param name display name of the new ArtPath
     * @param parent destination Part or Deformer parent, or empty for the model root
     * @param geometry initial ArtPath geometry
     */
    @CubismEditor(from = "5.1.00")
    record ArtPath(String name, Optional<ModelObjectReference> parent, ArtPathGeometry geometry)
            implements ModelObjectCreateRequest {
        /**
         * Validates the ArtPath display name, parent reference, and initial geometry.
         *
         * @param name display name of the new ArtPath
         * @param parent destination Part or Deformer parent, or empty for the model root
         * @param geometry initial ArtPath geometry
         */
        public ArtPath {
            name = ModelObjectDescriptor.normalizeName(name);
            parent = checkedParent(parent, false);
            geometry = Objects.requireNonNull(geometry, "geometry");
        }

        @Override
        public ModelObjectKind kind() {
            return ModelObjectKind.ART_PATH;
        }
    }

    /**
     * Creates a Warp Deformer with the given grid under a Part or Deformer parent.
     *
     * @param name the name
     * @param parent the parent
     * @param grid the grid
     */
    record WarpDeformer(String name, Optional<ModelObjectReference> parent, WarpGrid grid)
            implements ModelObjectCreateRequest {
        /**
         * Creates a new {@code WarpDeformer} instance.
         *
         * @param name the name
         * @param parent the parent
         * @param grid the grid
         */
        public WarpDeformer {
            name = ModelObjectDescriptor.normalizeName(name);
            parent = checkedParent(parent, false);
            grid = Objects.requireNonNull(grid, "grid");
        }

        @Override
        public ModelObjectKind kind() {
            return ModelObjectKind.WARP_DEFORMER;
        }
    }

    /**
     * Creates a Rotation Deformer with the given keyform under a Part or Deformer parent.
     *
     * @param name the name
     * @param parent the parent
     * @param form the form
     */
    record RotationDeformer(String name, Optional<ModelObjectReference> parent, RotationDeformerForm form)
            implements ModelObjectCreateRequest {
        /**
         * Creates a new {@code RotationDeformer} instance.
         *
         * @param name the name
         * @param parent the parent
         * @param form the form
         */
        public RotationDeformer {
            name = ModelObjectDescriptor.normalizeName(name);
            parent = checkedParent(parent, false);
            form = Objects.requireNonNull(form, "form");
        }

        @Override
        public ModelObjectKind kind() {
            return ModelObjectKind.ROTATION_DEFORMER;
        }
    }

    /**
     * Creates a Glue relation binding two distinct ArtMesh targets.
     *
     * @param name the name
     * @param drawableA the drawable a
     * @param drawableB the drawable b
     */
    record Glue(String name, ArtMeshId drawableA, ArtMeshId drawableB) implements ModelObjectCreateRequest {
        /**
         * Validates the Glue display name and ensures the two ArtMesh targets are non-null and distinct.
         *
         * @param name display name of the new Glue relation
         * @param drawableA first target ArtMesh identifier
         * @param drawableB second target ArtMesh identifier
         */
        public Glue {
            name = ModelObjectDescriptor.normalizeName(name);
            drawableA = Objects.requireNonNull(drawableA, "drawableA");
            drawableB = Objects.requireNonNull(drawableB, "drawableB");
            if (drawableA.equals(drawableB)) {
                throw new IllegalArgumentException("drawableA and drawableB must be distinct");
            }
        }

        @Override
        public ModelObjectKind kind() {
            return ModelObjectKind.GLUE;
        }

        @Override
        public Optional<ModelObjectReference> parent() {
            return Optional.empty();
        }
    }

    private static Optional<ModelObjectReference> checkedParent(
            final Optional<ModelObjectReference> value, final boolean partOnly) {
        final Optional<ModelObjectReference> parent = Objects.requireNonNull(value, "parent");
        if (parent.isEmpty()) {
            return parent;
        }
        final ModelObjectKind kind = parent.orElseThrow().kind();
        if (partOnly && kind != ModelObjectKind.PART) {
            throw new IllegalArgumentException("a Part parent must also be a Part");
        }
        if (!partOnly
                && (kind == ModelObjectKind.ART_MESH
                        || kind == ModelObjectKind.ART_PATH
                        || kind == ModelObjectKind.GLUE)) {
            throw new IllegalArgumentException(kind + " cannot be used as a parent");
        }
        return parent;
    }
}
