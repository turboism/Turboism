package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed operations of the parts/object family of the editing surface: reading the parts palette
 * and individual objects, deleting objects, reordering palette entries, and creating or editing
 * parts, art meshes, and glue.
 *
 * <p>{@link #object(GetObject)} follows the official {@code GetObject} contract: the payload
 * records mirror the official 1.1.0 data blocks. Reads are admitted per kind where the bound
 * host record carries every member the block needs — WarpDeformer, RotationDeformer, and Glue
 * read on all supported hosts; Part and ArtMesh read on 5.3.x hosts whose models expose the
 * extended part/art-mesh readers, and fail closed on 5.2.03 where those members do not exist.
 * A glue target cannot be named by {@link ModelObjectReference#kind()}: it resolves through
 * the host's glue enumeration by id alone, so the declared kind is not consulted on that
 * route. {@link EditObjectKind#ART_PATH} has no official data payload and fails closed.
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public interface PartObjectOps {

    /**
     * Reads the parts-palette structure tree ({@code GetPartStructure}).
     *
     * @return the palette root; its children are the parts in palette order
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    EditObjectNode partStructure() throws EditSessionException;

    /**
     * Reads one object with its typed property payload ({@code GetObject}).
     *
     * @return the object snapshot; glue reads resolve by id through the glue enumeration
     *     regardless of the declared reference kind, ArtPath reads fail closed, and
     *     Part/ArtMesh reads fail closed on hosts lacking the extended readers (5.2.03)
     * @param request the request
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    EditObjectSnapshot object(GetObject request) throws EditSessionException;

    /**
     * Deletes one object ({@code DeleteObject}).
     *
     * <p>By default ({@link DeleteObject#reflectMotionOnChildren()} {@code == false}), deleting a
     * deformer performs a standard Cubism Editor deletion that leaves child objects' existing
     * opacity and color keyframes untouched. Passing {@code true} bakes the deformer's opacity,
     * multiply color, and screen color into child objects and their {@code KeyFormMorphTarget}
     * keyframes before removal.
     *
     * <p><strong>Behavior note:</strong> Prior versions implicitly passed {@code true} to the host
     * removal method; callers that relied on implicit child-property baking must now construct
     * {@link DeleteObject#DeleteObject(ModelObjectReference, boolean)} with {@code true}.
     *
     * @return {@code true} when the object was deleted
     * @param request the request
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean deleteObject(DeleteObject request) throws EditSessionException;

    /**
     * Moves an object to a new palette position or parent ({@code MoveObjectOnPartsPalette}).
     *
     * @return {@code true} when the object was moved
     * @param request the request
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean moveObjectOnPartsPalette(MoveObjectOnPartsPalette request) throws EditSessionException;

    /**
     * Adds a part ({@code AddPart}); returns {@code true} on success.
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean addPart(AddPart request) throws EditSessionException;

    /**
     * Edits one part ({@code EditPart}); returns {@code true} on success.
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean editPart(EditPart request) throws EditSessionException;

    /**
     * Edits one art mesh ({@code EditArtMesh}); returns {@code true} on success.
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean editArtMesh(EditArtMesh request) throws EditSessionException;

    /**
     * Edits one glue object ({@code EditGlue}); returns {@code true} on success.
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     * @throws EditSessionException if the operation fails with {@code EditSessionException}
     */
    boolean editGlue(EditGlue request) throws EditSessionException;

    /**
     * Returns a fail-closed implementation in which every operation is unavailable.
     *
     * @return the unavailable
     */
    static PartObjectOps unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Singleton fail-closed implementation returned by {@link #unavailable()}. */
    enum Unavailable implements PartObjectOps {
        /** Instance option. */
        INSTANCE;

        @Override
        public EditObjectNode partStructure() throws EditSessionException {
            throw new EditUnavailableException("PartObjectOps.partStructure");
        }

        @Override
        public EditObjectSnapshot object(final GetObject request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("PartObjectOps.object");
        }

        @Override
        public boolean deleteObject(final DeleteObject request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("PartObjectOps.deleteObject");
        }

        @Override
        public boolean moveObjectOnPartsPalette(final MoveObjectOnPartsPalette request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("PartObjectOps.moveObjectOnPartsPalette");
        }

        @Override
        public boolean addPart(final AddPart request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("PartObjectOps.addPart");
        }

        @Override
        public boolean editPart(final EditPart request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("PartObjectOps.editPart");
        }

        @Override
        public boolean editArtMesh(final EditArtMesh request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("PartObjectOps.editArtMesh");
        }

        @Override
        public boolean editGlue(final EditGlue request) throws EditSessionException {
            Objects.requireNonNull(request, "request");
            throw new EditUnavailableException("PartObjectOps.editGlue");
        }
    }

    /**
     * {@code GetObject} request: reads {@code object} at the keyform state selected by
     * {@code parameters} (empty = default keyform). The official API does not support ArtPath
     * data reads.
     *
     * @param object the object
     * @param parameters the parameters
     */
    record GetObject(ModelObjectReference object, List<EditParameterKeyCondition> parameters) {
        /**
         * Creates a new {@code GetObject} instance.
         *
         * @param object the object
         * @param parameters the parameters
         */
        public GetObject {
            Objects.requireNonNull(object, "object");
            parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        }
    }

    /**
     * {@code DeleteObject} request.
     *
     * <p>{@code reflectMotionOnChildren} controls whether deleting a deformer bakes its opacity,
     * multiply color, and screen color into child objects and {@code KeyFormMorphTarget} keyframes:
     * {@code false} (default) performs standard deletion without rewriting child keyframes;
     * {@code true} enables Cubism Editor's child-property baking.
     *
     * @param object the object
     * @param reflectMotionOnChildren {@code false} for standard deletion (default); {@code true} to
     *     bake deformer opacity and color properties into child object keyframes
     */
    record DeleteObject(ModelObjectReference object, boolean reflectMotionOnChildren) {
        /**
         * Creates a new {@code DeleteObject} instance.
         *
         * @param object the object
         * @param reflectMotionOnChildren {@code false} for standard deletion (default); {@code true}
         *     to bake deformer opacity and color properties into child object keyframes
         */
        public DeleteObject {
            Objects.requireNonNull(object, "object");
        }

        /**
         * Creates a standard {@code DeleteObject} request with {@code reflectMotionOnChildren} set
         * to {@code false}.
         *
         * @param object the object
         */
        public DeleteObject(final ModelObjectReference object) {
            this(object, false);
        }
    }

    /**
     * {@code MoveObjectOnPartsPalette} request: moves {@code object} under {@code parent} (absent
     * = keep/root) at a position given by {@code insertBefore} or {@code insertIndex}.
     *
     * @param object the object
     * @param parent the parent
     * @param insertBefore the insert before
     * @param insertIndex the insert index
     */
    record MoveObjectOnPartsPalette(
            ModelObjectReference object,
            Optional<PartId> parent,
            Optional<ModelObjectId> insertBefore,
            Optional<Integer> insertIndex) {

        /**
         * Creates a new {@code MoveObjectOnPartsPalette} instance.
         *
         * @param object the object
         * @param parent the parent
         * @param insertBefore the insert before
         * @param insertIndex the insert index
         */
        public MoveObjectOnPartsPalette {
            Objects.requireNonNull(object, "object");
            Objects.requireNonNull(parent, "parent");
            Objects.requireNonNull(insertBefore, "insertBefore");
            Objects.requireNonNull(insertIndex, "insertIndex");
            insertIndex.ifPresent(i -> {
                if (i < 0) {
                    throw new IllegalArgumentException("insertIndex must be non-negative");
                }
            });
        }
    }

    /**
     * {@code AddPart} request: creates a part optionally containing {@code ids} as children.
     * {@code nested} requests a nested part layout when the editor supports it.
     *
     * @param name the name
     * @param id the ID
     * @param drawOrder the draw order
     * @param ids the IDs
     * @param nested the nested
     */
    record AddPart(
            Optional<String> name,
            Optional<PartId> id,
            Optional<Integer> drawOrder,
            List<ModelObjectId> ids,
            boolean nested) {

        /**
         * Creates a new {@code AddPart} instance.
         *
         * @param name the name
         * @param id the ID
         * @param drawOrder the draw order
         * @param ids the IDs
         * @param nested the nested
         */
        public AddPart {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(drawOrder, "drawOrder");
            ids = List.copyOf(Objects.requireNonNull(ids, "ids"));
        }

        /**
         * Returns a request creating an empty part with editor defaults.
         *
         * @param name the name
         * @param id the ID
         */
        public AddPart(final Optional<String> name, final Optional<PartId> id) {
            this(name, id, Optional.empty(), List.of(), false);
        }
    }

    /**
     * {@code EditPart} request: {@code id} selects the part; {@code parameters} selects the
     * keyform state the edit applies to (empty = default keyform); every remaining field is
     * applied only when present. {@code newId} renames the identifier.
     *
     * @param id the ID
     * @param parameters the parameters
     * @param exactMatch the exact match
     * @param newId the new ID
     * @param name the name
     * @param parentId the parent ID
     * @param grouped the grouped
     * @param guidImage the guid image
     * @param offscreen the offscreen
     * @param clippingIds the clipping IDs
     * @param reverseMask the reverse mask
     * @param drawOrder the draw order in {@code [0, 1000]}
     * @param opacity the opacity percentage in {@code [0.0, 100.0]} ({@code 100.0} = fully opaque)
     * @param multiplyColor the multiply color
     * @param screenColor the screen color
     * @param colorBlend the color blend
     * @param alphaBlend the alpha blend
     * @param labelColor the label color
     */
    record EditPart(
            PartId id,
            List<EditParameterKeyCondition> parameters,
            boolean exactMatch,
            Optional<PartId> newId,
            Optional<String> name,
            Optional<PartId> parentId,
            Optional<Boolean> grouped,
            Optional<Boolean> guidImage,
            Optional<Boolean> offscreen,
            Optional<List<ModelObjectId>> clippingIds,
            Optional<Boolean> reverseMask,
            Optional<Integer> drawOrder,
            Optional<Double> opacity,
            Optional<String> multiplyColor,
            Optional<String> screenColor,
            Optional<EditColorBlend> colorBlend,
            Optional<EditAlphaBlend> alphaBlend,
            Optional<EditLabelColor> labelColor) {

        /**
         * Creates a new {@code EditPart} instance.
         *
         * @param id the ID
         * @param parameters the parameters
         * @param exactMatch the exact match
         * @param newId the new ID
         * @param name the name
         * @param parentId the parent ID
         * @param grouped the grouped
         * @param guidImage the guid image
         * @param offscreen the offscreen
         * @param clippingIds the clipping IDs
         * @param reverseMask the reverse mask
         * @param drawOrder the draw order in {@code [0, 1000]}
         * @param opacity the opacity percentage in {@code [0.0, 100.0]} ({@code 100.0} = fully opaque)
         * @param multiplyColor the multiply color
         * @param screenColor the screen color
         * @param colorBlend the color blend
         * @param alphaBlend the alpha blend
         * @param labelColor the label color
         */
        public EditPart {
            Objects.requireNonNull(id, "id");
            parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
            Objects.requireNonNull(newId, "newId");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(parentId, "parentId");
            Objects.requireNonNull(grouped, "grouped");
            Objects.requireNonNull(guidImage, "guidImage");
            Objects.requireNonNull(offscreen, "offscreen");
            clippingIds = clippingIds.map(List::copyOf);
            Objects.requireNonNull(clippingIds, "clippingIds");
            Objects.requireNonNull(reverseMask, "reverseMask");
            Objects.requireNonNull(drawOrder, "drawOrder");
            drawOrder.ifPresent(v -> {
                if (v < 0 || v > 1000) {
                    throw new IllegalArgumentException("drawOrder must be in [0, 1000], got: " + v);
                }
            });
            Objects.requireNonNull(opacity, "opacity");
            opacity.ifPresent(v -> {
                if (!Double.isFinite(v) || v < 0.0 || v > 100.0) {
                    throw new IllegalArgumentException("opacity must be in [0.0, 100.0] percent, got: " + v);
                }
            });
            Objects.requireNonNull(multiplyColor, "multiplyColor");
            Objects.requireNonNull(screenColor, "screenColor");
            Objects.requireNonNull(colorBlend, "colorBlend");
            Objects.requireNonNull(alphaBlend, "alphaBlend");
            Objects.requireNonNull(labelColor, "labelColor");
        }
    }

    /**
     * {@code EditArtMesh} request: {@code id} selects the art mesh; field semantics match
     * {@link EditPart}. {@code parentDeformerId} reparents under a deformer.
     *
     * @param id the ID
     * @param parameters the parameters
     * @param exactMatch the exact match
     * @param newId the new ID
     * @param name the name
     * @param parentId the parent ID
     * @param parentDeformerId the parent deformer ID
     * @param clippingIds the clipping IDs
     * @param reverseMask the reverse mask
     * @param drawOrder the draw order in {@code [0, 1000]}
     * @param opacity the opacity percentage in {@code [0.0, 100.0]} ({@code 100.0} = fully opaque)
     * @param multiplyColor the multiply color
     * @param screenColor the screen color
     * @param colorBlend the color blend
     * @param alphaBlend the alpha blend
     * @param culling the culling
     * @param labelColor the label color
     */
    record EditArtMesh(
            ArtMeshId id,
            List<EditParameterKeyCondition> parameters,
            boolean exactMatch,
            Optional<ArtMeshId> newId,
            Optional<String> name,
            Optional<PartId> parentId,
            Optional<DeformerId> parentDeformerId,
            Optional<List<ModelObjectId>> clippingIds,
            Optional<Boolean> reverseMask,
            Optional<Integer> drawOrder,
            Optional<Double> opacity,
            Optional<String> multiplyColor,
            Optional<String> screenColor,
            Optional<EditColorBlend> colorBlend,
            Optional<EditAlphaBlend> alphaBlend,
            Optional<Boolean> culling,
            Optional<EditLabelColor> labelColor) {

        /**
         * Creates a new {@code EditArtMesh} instance.
         *
         * @param id the ID
         * @param parameters the parameters
         * @param exactMatch the exact match
         * @param newId the new ID
         * @param name the name
         * @param parentId the parent ID
         * @param parentDeformerId the parent deformer ID
         * @param clippingIds the clipping IDs
         * @param reverseMask the reverse mask
         * @param drawOrder the draw order in {@code [0, 1000]}
         * @param opacity the opacity percentage in {@code [0.0, 100.0]} ({@code 100.0} = fully opaque)
         * @param multiplyColor the multiply color
         * @param screenColor the screen color
         * @param colorBlend the color blend
         * @param alphaBlend the alpha blend
         * @param culling the culling
         * @param labelColor the label color
         */
        public EditArtMesh {
            Objects.requireNonNull(id, "id");
            parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
            Objects.requireNonNull(newId, "newId");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(parentId, "parentId");
            Objects.requireNonNull(parentDeformerId, "parentDeformerId");
            clippingIds = clippingIds.map(List::copyOf);
            Objects.requireNonNull(clippingIds, "clippingIds");
            Objects.requireNonNull(reverseMask, "reverseMask");
            Objects.requireNonNull(drawOrder, "drawOrder");
            drawOrder.ifPresent(v -> {
                if (v < 0 || v > 1000) {
                    throw new IllegalArgumentException("drawOrder must be in [0, 1000], got: " + v);
                }
            });
            Objects.requireNonNull(opacity, "opacity");
            opacity.ifPresent(v -> {
                if (!Double.isFinite(v) || v < 0.0 || v > 100.0) {
                    throw new IllegalArgumentException("opacity must be in [0.0, 100.0] percent, got: " + v);
                }
            });
            Objects.requireNonNull(multiplyColor, "multiplyColor");
            Objects.requireNonNull(screenColor, "screenColor");
            Objects.requireNonNull(colorBlend, "colorBlend");
            Objects.requireNonNull(alphaBlend, "alphaBlend");
            Objects.requireNonNull(culling, "culling");
            Objects.requireNonNull(labelColor, "labelColor");
        }
    }

    /**
     * {@code EditGlue} request: {@code id} selects the glue object; field semantics match
     * {@link EditPart}. {@code intensity} adjusts the glue weight.
     *
     * @param id the ID
     * @param parameters the parameters
     * @param exactMatch the exact match
     * @param newId the new ID
     * @param name the name
     * @param parentId the parent ID
     * @param intensity the intensity
     * @param labelColor the label color
     */
    record EditGlue(
            GlueId id,
            List<EditParameterKeyCondition> parameters,
            boolean exactMatch,
            Optional<GlueId> newId,
            Optional<String> name,
            Optional<PartId> parentId,
            Optional<Double> intensity,
            Optional<EditLabelColor> labelColor) {

        /**
         * Creates a new {@code EditGlue} instance.
         *
         * @param id the ID
         * @param parameters the parameters
         * @param exactMatch the exact match
         * @param newId the new ID
         * @param name the name
         * @param parentId the parent ID
         * @param intensity the intensity
         * @param labelColor the label color
         */
        public EditGlue {
            Objects.requireNonNull(id, "id");
            parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
            Objects.requireNonNull(newId, "newId");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(parentId, "parentId");
            Objects.requireNonNull(intensity, "intensity");
            intensity.ifPresent(v -> {
                if (!Double.isFinite(v)) {
                    throw new IllegalArgumentException("intensity must be finite");
                }
            });
            Objects.requireNonNull(labelColor, "labelColor");
        }
    }
}
