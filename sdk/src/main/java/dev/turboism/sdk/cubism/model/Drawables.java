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
     * Canvas-space axis-aligned rectangle for a Hit-Test ArtMesh.
     *
     * @param x the left X coordinate in canvas space
     * @param y the top Y coordinate in canvas space
     * @param width the positive width in canvas space
     * @param height the positive height in canvas space
     */
    @CubismEditor(from = "5.0.00")
    record HitTestBounds(float x, float y, float width, float height) {
        /**
         * Creates a validated {@code HitTestBounds} rectangle.
         *
         * @param x the left X coordinate in canvas space
         * @param y the top Y coordinate in canvas space
         * @param width the positive width in canvas space
         * @param height the positive height in canvas space
         */
        public HitTestBounds {
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(width) || !Float.isFinite(height)) {
                throw new IllegalArgumentException("Hit-test bounds coordinates and dimensions must be finite.");
            }
            if (width <= 0.0f || height <= 0.0f) {
                throw new IllegalArgumentException("Hit-test bounds width and height must be positive.");
            }
        }
    }

    /**
     * Immutable request for headless programmatic Hit-Test ArtMesh creation.
     *
     * <p>The created ArtMesh is backed by {@code CModelImageGuid.EMPTY_MODEL_IMAGE} (lazily
     * initialized in the {@code "System"} model-image group when absent) and attached inside a
     * single native {@code GroupUndo} transaction without invoking UI selection or dialogs.</p>
     *
     * @param name the required display name of the Hit-Test ArtMesh
     * @param id optional custom {@link ArtMeshId}; when empty a unique ID is generated
     * @param parentPartId optional target {@link PartId}; when empty the model root Part is used
     * @param index insertion index within the parent Part ({@code -1} appends)
     * @param bounds optional canvas-space rectangle; when empty defaults to the center 50% of the canvas
     * @param drawOrder optional initial draw order in {@code [0, 1000]}; when empty defaults to {@code 1000}
     * @param opacity optional initial opacity in {@code [0.0, 1.0]}; when empty defaults to {@code 1.0}
     */
    @CubismEditor(from = "5.0.00")
    record HitTestArtMeshRequest(
            String name,
            java.util.Optional<ArtMeshId> id,
            java.util.Optional<PartId> parentPartId,
            int index,
            java.util.Optional<HitTestBounds> bounds,
            java.util.OptionalInt drawOrder,
            java.util.Optional<Float> opacity) {
        /** Default insertion index (append to parent Part). */
        public static final int APPEND_INDEX = -1;

        /** Minimum allowed draw order. */
        public static final int MIN_DRAW_ORDER = 0;

        /** Maximum allowed draw order. */
        public static final int MAX_DRAW_ORDER = 1000;

        /** Default draw order for a newly created Hit-Test ArtMesh. */
        public static final int DEFAULT_DRAW_ORDER = 1000;

        /** Default initial opacity for a newly created Hit-Test ArtMesh. */
        public static final float DEFAULT_OPACITY = 1.0f;

        /**
         * Creates a validated {@code HitTestArtMeshRequest}.
         *
         * @param name the required display name
         * @param id optional custom {@link ArtMeshId}
         * @param parentPartId optional target {@link PartId}
         * @param index insertion index ({@code -1} to append, or non-negative)
         * @param bounds optional canvas-space bounds
         * @param drawOrder optional draw order in {@code [0, 1000]}
         * @param opacity optional opacity in {@code [0.0, 1.0]}
         */
        public HitTestArtMeshRequest {
            name = ModelObjectDescriptor.normalizeName(name);
            id = java.util.Objects.requireNonNull(id, "id");
            parentPartId = java.util.Objects.requireNonNull(parentPartId, "parentPartId");
            if (index < APPEND_INDEX) {
                throw new IllegalArgumentException("Hit-test ArtMesh insertion index must be >= -1, got: " + index);
            }
            bounds = java.util.Objects.requireNonNull(bounds, "bounds");
            drawOrder = java.util.Objects.requireNonNull(drawOrder, "drawOrder");
            if (drawOrder.isPresent()) {
                final int order = drawOrder.getAsInt();
                if (order < MIN_DRAW_ORDER || order > MAX_DRAW_ORDER) {
                    throw new IllegalArgumentException(
                            "Hit-test ArtMesh drawOrder must be in [0, 1000], got: " + order);
                }
            }
            opacity = java.util.Objects.requireNonNull(opacity, "opacity");
            if (opacity.isPresent()) {
                final float alpha = opacity.get();
                if (!Float.isFinite(alpha) || alpha < 0.0f || alpha > 1.0f) {
                    throw new IllegalArgumentException(
                            "Hit-test ArtMesh opacity must be finite and in [0.0, 1.0], got: " + alpha);
                }
            }
        }

        /**
         * Creates a request with only a display name and all defaults.
         *
         * @param name the required display name
         * @return a request using default ID, root Part, append index, center 50% bounds, drawOrder 1000, opacity 1.0
         */
        public static HitTestArtMeshRequest of(final String name) {
            return new HitTestArtMeshRequest(
                    name,
                    java.util.Optional.empty(),
                    java.util.Optional.empty(),
                    APPEND_INDEX,
                    java.util.Optional.empty(),
                    java.util.OptionalInt.empty(),
                    java.util.Optional.empty());
        }

        /**
         * Returns the effective draw order ({@link #DEFAULT_DRAW_ORDER} when unspecified).
         *
         * @return the effective draw order
         */
        public int effectiveDrawOrder() {
            return drawOrder.orElse(DEFAULT_DRAW_ORDER);
        }

        /**
         * Returns the effective initial opacity ({@link #DEFAULT_OPACITY} when unspecified).
         *
         * @return the effective opacity
         */
        public float effectiveOpacity() {
            return opacity.orElse(DEFAULT_OPACITY);
        }
    }

    /**
     * Creates a Hit-Test ArtMesh programmatically without invoking UI commands, selection,
     * or modal dialogs.
     *
     * <p>The operation pre-validates all inputs, target Part existence, custom ID uniqueness,
     * and host capabilities before opening a single native {@code GroupUndo} transaction. Any
     * lazy initialization of {@code CModelImageGuid.EMPTY_MODEL_IMAGE} and its {@code "System"}
     * group participates in the same native Undo step as the ArtMesh creation.</p>
     *
     * @param request the validated Hit-Test ArtMesh creation request
     * @return the newly created {@link Drawable} handle
     * @throws IllegalArgumentException when request fields or custom ID conflict with model state
     * @throws NoSuchElementException when the requested parent Part does not exist
     * @throws UnsupportedOperationException when Hit-Test ArtMesh creation is unavailable on this host
     */
    @CubismEditor(from = "5.0.00")
    default Drawable createHitTest(HitTestArtMeshRequest request) {
        throw unavailable("Hit-Test ArtMesh creation");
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
