package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.List;
import java.util.NoSuchElementException;

/** Drawables in one Cubism model. */
@CubismEditor
public interface Drawables {

    /**
     * Returns every drawable in the model, in host order.
     *
     * @return the all
     */
    List<Drawable> all();

    /** Runs the native source-plane triangulator on detached input. Does not create
     * a drawable, bind parameters, change selection or add history. The result may
     * merge points or change faces; callers must compare it with their source before
     *
     * @param geometry the geometry
     * @return the preview source triangulation
     */
    default ArtMeshSourceTriangulation previewSourceTriangulation(ArtMeshGeometry geometry) {
        throw unavailable("Source mesh triangulation preview");
    }

    /**
     * Replaces the Editor's transient ArtMesh selection. Does not edit model data or history.
     *
     * @param ids the IDs
     */
    default void select(List<ArtMeshId> ids) {
        throw unavailable("ArtMesh selection");
    }

    /**
     * @throws NoSuchElementException when the ID is absent
     *
     * @param id the ID
     * @return the find
     */
    Drawable find(ArtMeshId id);

    /**
     * Creates an ArtMesh with explicit geometry under {@code parent} at {@code index}
     * (negative = append; {@code null} parent = model root).
     *
     * @param name the name
     * @param parent the parent
     * @param index the index
     * @param geometry the geometry
     * @return the resulting {@code Drawable}
     */
    default Drawable create(String name, Part parent, int index, ArtMeshGeometry geometry) {
        throw unavailable("ArtMesh creation");
    }

    /**
     * Creates an ArtMesh with separate texture-source and default-form coordinates.
     * Source positions are used by the Editor to reconstruct UVs; default positions
     * are the initial visible shape. Both lists use the same vertex order and count.
     * The caller must supply source geometry consistent with the intended image mapping.
     * This operation does not register an image or change an existing mesh.
     * Creation, including both coordinate domains, is one native Undo operation.
     *
     * @throws UnsupportedOperationException when separate source coordinates are unavailable
     * @param name the name
     * @param parent the parent
     * @param index the index
     * @param sourceGeometry the source geometry
     * @param defaultPositions the default positions
     * @return the resulting {@code Drawable}
     */
    default Drawable createWithSourceGeometry(
            String name, Part parent, int index, ArtMeshGeometry sourceGeometry, List<Point2> defaultPositions) {
        throw unavailable("ArtMesh creation with separate source geometry");
    }

    /**
     * Immutable input for appending an unparented ArtMesh to an existing Part (empty means root).
     *
     * @param name the name
     * @param parentPartId the parent part ID
     * @param sourceGeometry the source geometry
     * @param defaultPositions the default positions
     */
    @CubismEditor
    record SourceGeometryRequest(
            String name,
            java.util.Optional<PartId> parentPartId,
            ArtMeshGeometry sourceGeometry,
            List<Point2> defaultPositions) {
        /**
         * Creates a new {@code SourceGeometryRequest} instance.
         *
         * @param name the name
         * @param parentPartId the parent part ID
         * @param sourceGeometry the source geometry
         * @param defaultPositions the default positions
         */
        public SourceGeometryRequest {
            name = ModelObjectDescriptor.normalizeName(name);
            parentPartId = java.util.Objects.requireNonNull(parentPartId, "parentPartId");
            sourceGeometry = java.util.Objects.requireNonNull(sourceGeometry, "sourceGeometry");
            defaultPositions = List.copyOf(defaultPositions);
            if (defaultPositions.size() != sourceGeometry.positions().size())
                throw new IllegalArgumentException("Default and source positions must have the same vertex count.");
        }
    }

    /**
     * Appends ArtMeshes in input order, preserving separate source/default coordinates.
     * Creates one authoring edit and publishes model instances once for the complete batch.
     * Parent Parts must already exist. No target deformer or image is assigned, so callers
     * can bind images before performing native parent-coordinate conversion.
     * Returns handles in request order; unsupported backends fail without falling back to
     * repeated single-object publication. An empty batch creates no edit.
     *
     * @param requests the requests
     * @return the create many with source geometry
     */
    default List<Drawable> createManyWithSourceGeometry(List<SourceGeometryRequest> requests) {
        throw unavailable("Batch ArtMesh creation with separate source geometry");
    }

    /**
     * Deletes {@code drawable} through the native selection + native DELETE command path.
     *
     * @param drawable the drawable
     */
    default void remove(Drawable drawable) {
        throw unavailable("Drawable deletion");
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }
}
