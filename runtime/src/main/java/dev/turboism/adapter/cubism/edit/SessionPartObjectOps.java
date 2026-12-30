package dev.turboism.adapter.cubism.edit;

import dev.turboism.mapping.verification.selector.EditorEditPartObjectSelectorContract;
import dev.turboism.sdk.cubism.edit.EditAlphaBlend;
import dev.turboism.sdk.cubism.edit.EditArtMeshData;
import dev.turboism.sdk.cubism.edit.EditArtPathData;
import dev.turboism.sdk.cubism.edit.EditColorBlend;
import dev.turboism.sdk.cubism.edit.EditGlueData;
import dev.turboism.sdk.cubism.edit.EditLabelColor;
import dev.turboism.sdk.cubism.edit.EditObjectData;
import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.edit.EditObjectNode;
import dev.turboism.sdk.cubism.edit.EditObjectSnapshot;
import dev.turboism.sdk.cubism.edit.EditPartData;
import dev.turboism.sdk.cubism.edit.EditRectangle;
import dev.turboism.sdk.cubism.edit.EditRotationDeformerData;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditUnavailableException;
import dev.turboism.sdk.cubism.edit.EditWarpDeformerData;
import dev.turboism.sdk.cubism.edit.PartObjectOps;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Parts/object family routed through the session's verified member surface:
 * {@code GetPartStructure}, {@code GetObject}, {@code DeleteObject},
 * {@code MoveObjectOnPartsPalette}, {@code AddPart}, {@code EditPart}, {@code EditArtMesh}, and
 * {@code EditGlue}.
 *
 * <p>{@code GetObject} reads the official external API 1.1.0 data blocks plus the Turboism
 * {@link EditArtPathData} inspection block on verified Cubism 5.1+ hosts. Warp deformer,
 * rotation deformer, and glue payloads are readable on every supported host; parts and art
 * meshes stay closed on 5.2.03 where the extended readers ({@code useOffscreen}, part clip
 * list, part color/alpha composition, part-form visual members, art-mesh alpha composition)
 * are absent from the host. {@code DeleteObject} and {@code MoveObjectOnPartsPalette} support
 * {@code ART_PATH} objects through the verified {@code CArtPathSource} classification and Undo
 * envelope.</p>
 */
final class SessionPartObjectOps implements PartObjectOps {

    private final EditSessionOps ops;

    SessionPartObjectOps(final EditSessionOps ops) {
        this.ops = Objects.requireNonNull(ops, "ops");
    }

    @Override
    public EditObjectNode partStructure() throws EditSessionException {
        ops.requireAdmitting();
        return ops.dispatch("GetPartStructure", access -> {
            ops.require(
                    access,
                    EditorEditPartObjectSelectorContract.GET_PART_STRUCTURE_CAPABILITY_ID,
                    EditorEditPartObjectSelectorContract.GET_PART_STRUCTURE_REQUIRED_ALIASES,
                    "GetPartStructure");
            final Object root = access.invoke("cubism.editor-model.model-source.root-part", access.modelSource());
            if (!access.isInstance("cubism.editor-model.part-source.class", root)) {
                throw ops.unavailable("Editor root part is unavailable.");
            }
            return partNode(access, root, new HashSet<>());
        });
    }

    @Override
    public EditObjectSnapshot object(final GetObject request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("GetObject", access -> {
            ops.require(
                    access,
                    EditorEditPartObjectSelectorContract.GET_OBJECT_CAPABILITY_ID,
                    EditorEditPartObjectSelectorContract.GET_OBJECT_REQUIRED_ALIASES,
                    "GetObject");
            final Object source = ops.requireGetObjectSource(access, request.object());
            return ops.withKeyformConditions(
                    access,
                    EditorEditPartObjectSelectorContract.GET_OBJECT_CAPABILITY_ID,
                    source,
                    request.parameters(),
                    false,
                    "GetObject",
                    () -> {
                        final EditObjectKind kind = ops.kindOf(access, source);
                        final EditObjectData data =
                                switch (kind) {
                                    case PART -> partData(access, source);
                                    case ART_MESH -> artMeshData(access, source);
                                    case WARP_DEFORMER -> warpDeformerData(access, source);
                                    case ROTATION_DEFORMER -> rotationDeformerData(access, source);
                                    case GLUE -> glueData(access, source);
                                    case ART_PATH -> artPathData(access, source);
                                };
                        return new EditObjectSnapshot(new ModelObjectId(ops.objectId(access, source)), data);
                    });
        });
    }

    @Override
    public boolean deleteObject(final DeleteObject request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("DeleteObject", access -> {
            ops.require(
                    access,
                    EditorEditPartObjectSelectorContract.DELETE_OBJECT_CAPABILITY_ID,
                    EditorEditPartObjectSelectorContract.DELETE_OBJECT_REQUIRED_ALIASES,
                    "DeleteObject");
            final Object source = ops.requireObjectSource(access, request.object());
            ops.writeSelection(access, List.of());
            final Object undo = access.invoke(
                    "cubism.editor-model.model-handler.remove-objects",
                    ops.modelHandler(access),
                    List.of(source),
                    access.model(),
                    Boolean.TRUE);
            ops.addUndo(access, undo, "Turboism: Delete Object");
            ops.finishWrite(access);
            ops.recordMutation(
                    deleteOperationFor(request.object().kind()),
                    request.object().id(),
                    "DeleteObject");
            return true;
        });
    }

    @Override
    public boolean moveObjectOnPartsPalette(final MoveObjectOnPartsPalette request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("MoveObjectOnPartsPalette", access -> {
            ops.require(
                    access,
                    EditorEditPartObjectSelectorContract.MOVE_OBJECT_ON_PARTS_PALETTE_CAPABILITY_ID,
                    EditorEditPartObjectSelectorContract.MOVE_OBJECT_ON_PARTS_PALETTE_REQUIRED_ALIASES,
                    "MoveObjectOnPartsPalette");
            final Object source = ops.requireObjectSource(access, request.object());
            if (request.parent().isEmpty()) {
                final int index = paletteIndex(access, request, null);
                final Object undo = access.invoke(
                        "cubism.editor-model.model-handler.add-source-undo",
                        ops.modelHandler(access),
                        source,
                        Integer.valueOf(index));
                ops.addUndo(access, undo, "Turboism: Move Object On Parts Palette");
            } else {
                final Object targetPart =
                        ops.requirePartSource(access, request.parent().get());
                final int index = paletteIndex(access, request, targetPart);
                ops.reparentUnderPartSource(
                        access, source, targetPart, Integer.valueOf(index), "Turboism: Move Object On Parts Palette");
            }
            ops.finishWrite(access);
            ops.recordMutation(
                    CubismOperation.SET_HIERARCHY_PARENT, request.object().id(), "MoveObjectOnPartsPalette");
            return true;
        });
    }

    @Override
    public boolean addPart(final AddPart request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("AddPart", access -> {
            ops.require(
                    access,
                    EditorEditPartObjectSelectorContract.ADD_PART_CAPABILITY_ID,
                    EditorEditPartObjectSelectorContract.ADD_PART_REQUIRED_ALIASES,
                    "AddPart");
            final Object root = access.invoke("cubism.editor-model.model-source.root-part", access.modelSource());
            if (!access.isInstance("cubism.editor-model.part-source.class", root)) {
                throw ops.unavailable("Editor root part is unavailable.");
            }
            final List<Object> childrenToMove = new ArrayList<>(request.ids().size());
            for (final ModelObjectId childId : request.ids()) {
                childrenToMove.add(ops.requireObjectSourceById(access, childId));
            }
            Object attachParent = root;
            if (request.nested() && !childrenToMove.isEmpty()) {
                final Object firstParent =
                        access.invoke("cubism.editor-model.part-source.parent", childrenToMove.get(0));
                if (firstParent != null && access.isInstance("cubism.editor-model.part-source.class", firstParent)) {
                    attachParent = firstParent;
                }
            }
            final Object created = access.construct("cubism.editor-model.part-source.create", access.modelSource());
            if (!access.isInstance("cubism.editor-model.part-source.class", created)) {
                throw ops.unavailable("Editor part source construction is invalid.");
            }
            final String name = request.name().orElse("Part");
            final String id = request.id().map(PartId::value).orElseGet(() -> nextObjectId(access, "Part", name));
            access.invoke(
                    "cubism.editor-model.part-source.set-id",
                    created,
                    access.construct("cubism.editor-model.part-id.create", id));
            access.invoke(
                    "cubism.editor-model.part-source.set-guid",
                    created,
                    access.construct("cubism.editor-model.part-guid.create"));
            access.invoke("cubism.editor-model.part-source.set-local-name", created, name);
            access.invoke(
                    "cubism.editor-model.part-source.set-default-order",
                    created,
                    Integer.valueOf(request.drawOrder().orElse(0)));
            initializePartKeyform(access, created);
            final Object parentHandler = partHandler(access, attachParent);
            final int index = ops.list(
                            access.invoke("cubism.editor-model.part-source.children", attachParent),
                            "Editor part children")
                    .size();
            final Object undo = access.invoke(
                    "cubism.editor-model.part-handler.add-part-child", parentHandler, created, Integer.valueOf(index));
            ops.addUndo(access, undo, "Turboism: Add Part");
            for (final Object child : childrenToMove) {
                ops.reparentUnderPartSource(access, child, created, null, "Turboism: Add Part");
            }
            ops.finishWrite(access);
            ops.recordMutation(CubismOperation.MANAGE_PARTS, id, "AddPart");
            return true;
        });
    }

    @Override
    public boolean editPart(final EditPart request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("EditPart", access -> {
            ops.require(
                    access,
                    EditorEditPartObjectSelectorContract.EDIT_PART_CAPABILITY_ID,
                    EditorEditPartObjectSelectorContract.EDIT_PART_REQUIRED_ALIASES,
                    "EditPart");
            final boolean extended = request.opacity().isPresent()
                    || request.alphaBlend().isPresent()
                    || request.offscreen().isPresent()
                    || request.clippingIds().isPresent()
                    || request.reverseMask().isPresent()
                    || request.multiplyColor().isPresent()
                    || request.screenColor().isPresent()
                    || request.colorBlend().isPresent();
            if (extended) {
                ops.require(
                        access,
                        EditorEditPartObjectSelectorContract.EDIT_PART_CAPABILITY_ID,
                        EditorEditPartObjectSelectorContract.EDIT_PART_EXTENDED_ALIASES,
                        "EditPart(extended)");
            }
            final Object source = ops.requirePartSource(access, request.id());
            return ops.withKeyformConditions(
                    access,
                    EditorEditPartObjectSelectorContract.EDIT_PART_CAPABILITY_ID,
                    source,
                    request.parameters(),
                    request.exactMatch(),
                    "EditPart",
                    () -> {
                        ops.captureUndoForAllEdit(access, source, "Turboism: Edit Part");
                        if (request.newId().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.part-source.set-id",
                                    source,
                                    access.construct(
                                            "cubism.editor-model.part-id.create",
                                            request.newId().get().value()));
                            verifyModel(access);
                        }
                        if (request.name().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.part-source.set-local-name",
                                    source,
                                    request.name().get());
                        }
                        if (request.parentId().isPresent()) {
                            ops.reparentUnderPart(
                                    access, source, request.parentId().get(), null, "Turboism: Edit Part");
                        }
                        if (request.grouped().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.part-source.set-enable-draw-order-group",
                                    source,
                                    Boolean.valueOf(request.grouped().get()));
                        }
                        if (request.guidImage().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.part-source.set-sketch",
                                    source,
                                    Boolean.valueOf(request.guidImage().get()));
                        }
                        if (request.offscreen().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.part-source.set-use-offscreen",
                                    source,
                                    Boolean.valueOf(request.offscreen().get()));
                        }
                        if (request.clippingIds().isPresent()) {
                            final ArrayList<Object> guids = new ArrayList<>();
                            for (final ModelObjectId id : request.clippingIds().get()) {
                                final Object target = ops.requireObjectSourceById(access, id);
                                guids.add(access.invoke(
                                        "cubism.editor-model.parameter-controllable-source.guid", target));
                            }
                            final Object clipList =
                                    access.invoke("cubism.editor-model.part-source.clip-guid-list", source);
                            access.invoke("cubism.editor-model.id-list.clear", clipList);
                            access.invoke("cubism.editor-model.id-list.add-all", clipList, guids);
                        }
                        if (request.reverseMask().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.part-source.set-invert-clipping-mask",
                                    source,
                                    Boolean.valueOf(request.reverseMask().get()));
                        }
                        if (request.drawOrder().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.part-source.set-default-order",
                                    source,
                                    Integer.valueOf(request.drawOrder().get()));
                        }
                        if (request.opacity().isPresent()
                                || request.multiplyColor().isPresent()
                                || request.screenColor().isPresent()) {
                            final Object form = partForm(access, source);
                            if (request.opacity().isPresent()) {
                                access.invoke(
                                        "cubism.editor-model.part-form.set-opacity",
                                        form,
                                        Float.valueOf(request.opacity().get().floatValue()));
                            }
                            if (request.multiplyColor().isPresent()) {
                                writeFloatColor(
                                        access,
                                        access.invoke("cubism.editor-model.part-form.multiply-color", form),
                                        request.multiplyColor().get());
                            }
                            if (request.screenColor().isPresent()) {
                                writeFloatColor(
                                        access,
                                        access.invoke("cubism.editor-model.part-form.screen-color", form),
                                        request.screenColor().get());
                            }
                        }
                        if (request.colorBlend().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.part-source.set-color-composition",
                                    source,
                                    colorComposition(
                                            access, request.colorBlend().get()));
                        }
                        if (request.alphaBlend().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.part-source.set-alpha-composition",
                                    source,
                                    alphaComposition(
                                            access, request.alphaBlend().get()));
                        }
                        if (request.labelColor().isPresent()) {
                            ops.writeLabelColor(
                                    access,
                                    access.invoke(
                                            "cubism.editor-model.parameter-controllable-source.label-color", source),
                                    request.labelColor().get());
                        }
                        ops.finishWrite(access);
                        ops.recordMutation(
                                CubismOperation.UPDATE_PART_PROPERTIES,
                                request.id().value(),
                                "EditPart");
                        return true;
                    });
        });
    }

    @Override
    public boolean editArtMesh(final EditArtMesh request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("EditArtMesh", access -> {
            ops.require(
                    access,
                    EditorEditPartObjectSelectorContract.EDIT_ART_MESH_CAPABILITY_ID,
                    EditorEditPartObjectSelectorContract.EDIT_ART_MESH_REQUIRED_ALIASES,
                    "EditArtMesh");
            if (request.alphaBlend().isPresent()) {
                ops.require(
                        access,
                        EditorEditPartObjectSelectorContract.EDIT_ART_MESH_CAPABILITY_ID,
                        EditorEditPartObjectSelectorContract.EDIT_ART_MESH_ALPHA_BLEND_ALIASES,
                        "EditArtMesh(alphaBlend)");
            }
            final Object source = ops.requireArtMeshSource(access, request.id());
            return ops.withKeyformConditions(
                    access,
                    EditorEditPartObjectSelectorContract.EDIT_ART_MESH_CAPABILITY_ID,
                    source,
                    request.parameters(),
                    request.exactMatch(),
                    "EditArtMesh",
                    () -> {
                        ops.captureUndoForAllEdit(access, source, "Turboism: Edit ArtMesh");
                        if (request.newId().isPresent()) {
                            final String next = request.newId().get().value();
                            final Object idMap =
                                    access.invoke("cubism.editor-model.model-handler.id-map", ops.modelHandler(access));
                            if (ops.flag(
                                    access.invoke("cubism.editor-model.id-map.contains", idMap, next),
                                    "Editor id map is unavailable.")) {
                                throw new IllegalArgumentException("Cubism object id is already in use: " + next);
                            }
                            access.invoke(
                                    "cubism.editor-model.drawable-source.set-id",
                                    source,
                                    access.construct("cubism.editor-model.drawable-id.create", next));
                            verifyModel(access);
                        }
                        if (request.name().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.parameter-controllable-source.set-local-name",
                                    source,
                                    request.name().get());
                        }
                        if (request.parentId().isPresent()) {
                            ops.reparentUnderPart(
                                    access, source, request.parentId().get(), null, "Turboism: Edit ArtMesh");
                        }
                        if (request.parentDeformerId().isPresent()) {
                            final Object parent = ops.requireDeformerSource(
                                    access, request.parentDeformerId().get());
                            final Object parentGuid = access.invoke("cubism.editor-model.deformer-source.guid", parent);
                            final Object undo = access.invoke(
                                    "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid",
                                    ops.controllableHandler(access, source),
                                    access.model(),
                                    parentGuid,
                                    Boolean.FALSE);
                            ops.addUndo(access, undo, "Turboism: Edit ArtMesh");
                        }
                        if (request.clippingIds().isPresent()) {
                            final ArrayList<Object> guids = new ArrayList<>();
                            for (final ModelObjectId id : request.clippingIds().get()) {
                                final Object target = ops.requireObjectSourceById(access, id);
                                if (!access.isInstance("cubism.editor-model.art-mesh-source.class", target)) {
                                    throw new IllegalArgumentException(
                                            "Cubism clipping target " + id.value() + " is not an art mesh");
                                }
                                guids.add(access.invoke("cubism.editor-model.art-mesh-source.guid", target));
                            }
                            final Object clipList =
                                    access.invoke("cubism.editor-model.art-mesh-source.clip-guid-list", source);
                            access.invoke("cubism.editor-model.id-list.clear", clipList);
                            access.invoke("cubism.editor-model.id-list.add-all", clipList, guids);
                        }
                        if (request.reverseMask().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.art-mesh-source.set-invert-clipping-mask",
                                    source,
                                    Boolean.valueOf(request.reverseMask().get()));
                        }
                        if (request.drawOrder().isPresent()
                                || request.opacity().isPresent()
                                || request.multiplyColor().isPresent()
                                || request.screenColor().isPresent()) {
                            final Object form = artMeshForm(access, source);
                            if (request.drawOrder().isPresent()) {
                                access.invoke(
                                        "cubism.editor-model.drawable-form.set-draw-order",
                                        form,
                                        Integer.valueOf(request.drawOrder().get()));
                            }
                            if (request.opacity().isPresent()) {
                                access.invoke(
                                        "cubism.editor-model.drawable-form.set-opacity",
                                        form,
                                        Float.valueOf(request.opacity().get().floatValue()));
                            }
                            if (request.multiplyColor().isPresent()) {
                                writeFloatColor(
                                        access,
                                        access.invoke("cubism.editor-model.drawable-form.multiply-color", form),
                                        request.multiplyColor().get());
                            }
                            if (request.screenColor().isPresent()) {
                                writeFloatColor(
                                        access,
                                        access.invoke("cubism.editor-model.drawable-form.screen-color", form),
                                        request.screenColor().get());
                            }
                        }
                        if (request.colorBlend().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.art-mesh-source.set-color-composition",
                                    source,
                                    colorComposition(
                                            access, request.colorBlend().get()));
                        }
                        if (request.alphaBlend().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.art-mesh-source.set-alpha-composition",
                                    source,
                                    alphaComposition(
                                            access, request.alphaBlend().get()));
                        }
                        if (request.culling().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.art-mesh-source.set-culling",
                                    source,
                                    Boolean.valueOf(request.culling().get()));
                        }
                        if (request.labelColor().isPresent()) {
                            ops.writeLabelColor(
                                    access,
                                    access.invoke(
                                            "cubism.editor-model.parameter-controllable-source.label-color", source),
                                    request.labelColor().get());
                        }
                        ops.finishWrite(access);
                        ops.recordMutation(
                                CubismOperation.UPDATE_DRAWABLE_PROPERTIES,
                                request.id().value(),
                                "EditArtMesh");
                        return true;
                    });
        });
    }

    @Override
    public boolean editGlue(final EditGlue request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("EditGlue", access -> {
            ops.require(
                    access,
                    EditorEditPartObjectSelectorContract.EDIT_GLUE_CAPABILITY_ID,
                    EditorEditPartObjectSelectorContract.EDIT_GLUE_REQUIRED_ALIASES,
                    "EditGlue");
            final Object source = ops.requireGlueSource(access, request.id());
            return ops.withKeyformConditions(
                    access,
                    EditorEditPartObjectSelectorContract.EDIT_GLUE_CAPABILITY_ID,
                    source,
                    request.parameters(),
                    request.exactMatch(),
                    "EditGlue",
                    () -> {
                        ops.captureUndoForAllEdit(access, source, "Turboism: Edit Glue");
                        if (request.intensity().isPresent()) {
                            final Object form = glueForm(access, source);
                            access.invoke(
                                    "cubism.editor-model.glue-form.set-intensity",
                                    form,
                                    Float.valueOf(request.intensity().get().floatValue()));
                        }
                        if (request.newId().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.glue-source.set-id",
                                    source,
                                    access.construct(
                                            "cubism.editor-model.glue-id.create",
                                            request.newId().get().value()));
                            verifyModel(access);
                        }
                        if (request.name().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.glue-source.set-local-name",
                                    source,
                                    request.name().get());
                        }
                        if (request.parentId().isPresent()) {
                            ops.reparentUnderPart(
                                    access, source, request.parentId().get(), null, "Turboism: Edit Glue");
                        }
                        if (request.labelColor().isPresent()) {
                            ops.writeLabelColor(
                                    access,
                                    access.invoke(
                                            "cubism.editor-model.parameter-controllable-source.label-color", source),
                                    request.labelColor().get());
                        }
                        ops.finishWrite(access);
                        ops.recordMutation(
                                CubismOperation.UPDATE_GLUE_PROPERTIES,
                                request.id().value(),
                                "EditGlue");
                        return true;
                    });
        });
    }

    private static CubismOperation deleteOperationFor(final dev.turboism.sdk.cubism.model.ModelObjectKind kind) {
        return switch (kind) {
            case PART -> CubismOperation.MANAGE_PARTS;
            case ART_MESH -> CubismOperation.MANAGE_DRAWABLES;
            case ROTATION_DEFORMER, WARP_DEFORMER -> CubismOperation.MANAGE_DEFORMERS;
            case GLUE -> CubismOperation.MANAGE_GLUES;
            case ART_PATH -> CubismOperation.DELETE_ART_PATH;
            case ALIAS -> CubismOperation.MANAGE_ALIASES;
        };
    }

    // ------------------------------------------------------------------
    // GetObject per-kind readers — field order follows the official 1.1.0 data blocks
    // ------------------------------------------------------------------

    private EditPartData partData(final EditSessionOpsAccess access, final Object source) throws EditSessionException {
        ops.require(
                access,
                EditorEditPartObjectSelectorContract.GET_OBJECT_CAPABILITY_ID,
                EditorEditPartObjectSelectorContract.GET_OBJECT_PART_EXTENDED_ALIASES,
                "GetObject(PART)");
        final Object form = interpolatedForm(
                access,
                source,
                "cubism.editor-model.model.parts",
                "cubism.editor-model.part.source",
                "cubism.editor-model.part.class");
        return new EditPartData(
                nameOrId(access, source),
                parentPartId(access, source),
                ops.flag(
                        access.invoke("cubism.editor-model.part-source.enable-draw-order-group", source),
                        "Editor part grouped flag"),
                ops.flag(
                        access.invoke("cubism.editor-model.part-source.sketch", source),
                        "Editor part guide-image flag"),
                ops.flag(
                        access.invoke("cubism.editor-model.part-source.use-offscreen", source),
                        "Editor part offscreen flag"),
                clippingIds(access, access.invoke("cubism.editor-model.part-source.clip-guid-list", source)),
                ops.flag(
                        access.invoke("cubism.editor-model.part-source.invert-clipping-mask", source),
                        "Editor part reverse-mask flag"),
                ops.integer(access.invoke("cubism.editor-model.part-form.draw-order", form), "Editor part draw order"),
                ops.number(access.invoke("cubism.editor-model.part-form.opacity", form), "Editor part opacity") * 100.0,
                hexColor(access, access.invoke("cubism.editor-model.part-form.multiply-color", form)),
                hexColor(access, access.invoke("cubism.editor-model.part-form.screen-color", form)),
                colorBlendOf(access, access.invoke("cubism.editor-model.part-source.color-composition", source)),
                alphaBlendOf(access, access.invoke("cubism.editor-model.part-source.alpha-composition", source)),
                labelColor(access, source));
    }

    private EditArtMeshData artMeshData(final EditSessionOpsAccess access, final Object source)
            throws EditSessionException {
        ops.require(
                access,
                EditorEditPartObjectSelectorContract.GET_OBJECT_CAPABILITY_ID,
                EditorEditPartObjectSelectorContract.GET_OBJECT_ART_MESH_EXTENDED_ALIASES,
                "GetObject(ART_MESH)");
        final Object form = interpolatedForm(
                access,
                source,
                "cubism.editor-model.model.all-art-meshes",
                "cubism.editor-model.art-mesh.source",
                "cubism.editor-model.art-mesh.class");
        return new EditArtMeshData(
                ops.localName(access, source),
                parentPartId(access, source),
                parentDeformerId(access, source),
                clippingIds(access, access.invoke("cubism.editor-model.art-mesh-source.clip-guid-list", source)),
                ops.flag(
                        access.invoke("cubism.editor-model.art-mesh-source.inverted-mask", source),
                        "Editor art mesh reverse-mask flag"),
                ops.integer(
                        access.invoke("cubism.editor-model.drawable-form.draw-order", form),
                        "Editor art mesh draw order"),
                ops.number(access.invoke("cubism.editor-model.drawable-form.opacity", form), "Editor art mesh opacity")
                        * 100.0,
                hexColor(access, access.invoke("cubism.editor-model.drawable-form.multiply-color", form)),
                hexColor(access, access.invoke("cubism.editor-model.drawable-form.screen-color", form)),
                colorBlendOf(access, access.invoke("cubism.editor-model.art-mesh-source.color-composition", source)),
                alphaBlendOf(access, access.invoke("cubism.editor-model.art-mesh-source.alpha-composition", source)),
                ops.flag(
                        access.invoke("cubism.editor-model.art-mesh-source.culling", source),
                        "Editor art mesh culling flag"),
                labelColor(access, source),
                ops.floatArray(
                                        access.invoke("cubism.editor-model.art-mesh-source.positions", source),
                                        "Editor art mesh positions")
                                .length
                        / 2);
    }

    private EditWarpDeformerData warpDeformerData(final EditSessionOpsAccess access, final Object source)
            throws EditSessionException {
        ops.require(
                access,
                EditorEditPartObjectSelectorContract.GET_OBJECT_CAPABILITY_ID,
                EditorEditPartObjectSelectorContract.GET_OBJECT_WARP_ALIASES,
                "GetObject(WARP_DEFORMER)");
        final Object form = interpolatedForm(
                access,
                source,
                "cubism.editor-model.model.all-deformers",
                "cubism.editor-model.deformer.source",
                "cubism.editor-model.warp.class");
        final int col =
                ops.integer(access.invoke("cubism.editor-model.warp-source.col", source), "Editor warp column count");
        final int row =
                ops.integer(access.invoke("cubism.editor-model.warp-source.row", source), "Editor warp row count");
        final Object bezier = bezierExtension(access, source);
        return new EditWarpDeformerData(
                nameOrId(access, source),
                parentPartId(access, source),
                parentDeformerId(access, source),
                ops.number(access.invoke("cubism.editor-model.deformer-form.opacity", form), "Editor warp opacity")
                        * 100.0,
                hexColor(access, access.invoke("cubism.editor-model.deformer-form.multiply-color", form)),
                hexColor(access, access.invoke("cubism.editor-model.deformer-form.screen-color", form)),
                col,
                row,
                bezier == null
                        ? Optional.empty()
                        : Optional.of(ops.integer(
                                access.invoke("cubism.editor-model.warp-bezier-extension.bezier-col", bezier),
                                "Editor warp bezier divisions")),
                bezier == null
                        ? Optional.empty()
                        : Optional.of(ops.integer(
                                access.invoke("cubism.editor-model.warp-bezier-extension.bezier-row", bezier),
                                "Editor warp bezier divisions")),
                labelColor(access, source),
                warpRectangle(access, form, col, row));
    }

    private EditRotationDeformerData rotationDeformerData(final EditSessionOpsAccess access, final Object source)
            throws EditSessionException {
        ops.require(
                access,
                EditorEditPartObjectSelectorContract.GET_OBJECT_CAPABILITY_ID,
                EditorEditPartObjectSelectorContract.GET_OBJECT_REQUIRED_ALIASES,
                "GetObject(ROTATION_DEFORMER)");
        final Object form = interpolatedForm(
                access,
                source,
                "cubism.editor-model.model.all-deformers",
                "cubism.editor-model.deformer.source",
                "cubism.editor-model.rotation.class");
        return new EditRotationDeformerData(
                nameOrId(access, source),
                parentPartId(access, source),
                parentDeformerId(access, source),
                ops.number(access.invoke("cubism.editor-model.rotation-form.angle", form), "Editor rotation angle"),
                ops.number(
                        access.invoke("cubism.editor-model.rotation-source.base-angle", source),
                        "Editor rotation base angle"),
                ops.number(access.invoke("cubism.editor-model.rotation-form.scale", form), "Editor rotation scale")
                        * 100.0,
                ops.number(access.invoke("cubism.editor-model.deformer-form.opacity", form), "Editor rotation opacity")
                        * 100.0,
                hexColor(access, access.invoke("cubism.editor-model.deformer-form.multiply-color", form)),
                hexColor(access, access.invoke("cubism.editor-model.deformer-form.screen-color", form)),
                labelColor(access, source),
                new Point2(
                        (float) ops.number(
                                access.invoke("cubism.editor-model.rotation-form.origin-x", form),
                                "Editor rotation origin"),
                        (float) ops.number(
                                access.invoke("cubism.editor-model.rotation-form.origin-y", form),
                                "Editor rotation origin")));
    }

    /**
     * The official {@code Glue} block: the glue-local name, the {@code %Root}-normalized
     * parent part, the live instance's keyform intensity, and the label color.
     */
    private EditGlueData glueData(final EditSessionOpsAccess access, final Object source) throws EditSessionException {
        ops.require(
                access,
                EditorEditPartObjectSelectorContract.GET_OBJECT_CAPABILITY_ID,
                EditorEditPartObjectSelectorContract.GET_OBJECT_GLUE_ALIASES,
                "GetObject(GLUE)");
        return new EditGlueData(
                ops.optionalText(
                        access.invoke("cubism.editor-model.glue-source.local-name", source), "Editor glue name"),
                parentPartId(access, source),
                ops.number(
                        access.invoke("cubism.editor-model.glue-form.intensity", glueForm(access, source)),
                        "Editor glue intensity"),
                labelColor(access, source));
    }

    /**
     * The glue form of {@code source}'s live instance through the verified inspector chain:
     * {@code CModel.getObject} resolves the source id to the {@code CGlue} instance and
     * {@code glue.current-keyform} yields its {@code CGlueForm}.
     */
    private Object glueForm(final EditSessionOpsAccess access, final Object source) {
        final Object instance = access.invoke(
                "cubism.editor-model.model.get-object",
                access.model(),
                access.invoke("cubism.editor-model.parameter-controllable-source.id", source));
        if (instance == null) {
            throw ops.unavailable("Editor glue instance is unavailable.");
        }
        final Object form = access.invoke("cubism.editor-model.glue.current-keyform", instance);
        if (form == null) {
            throw ops.unavailable("Editor glue form is unavailable.");
        }
        return form;
    }

    /**
     * Reads the Cubism 5.1+ {@link EditArtPathData} inspection payload from a verified
     * {@code CArtPathSource} and its live {@code CArtPath} / {@code CArtPathForm}.
     */
    private EditArtPathData artPathData(final EditSessionOpsAccess access, final Object source)
            throws EditSessionException {
        ops.require(
                access,
                EditorEditPartObjectSelectorContract.GET_OBJECT_CAPABILITY_ID,
                EditorEditPartObjectSelectorContract.GET_OBJECT_ART_PATH_ALIASES,
                "GetObject(ART_PATH)");
        final Object form = artPathForm(access, source);
        final Object brushGuidObject = access.invoke("cubism.editor-model.art-path-source.brush-guid", source);
        final Optional<String> brushGuid =
                brushGuidObject == null ? Optional.empty() : Optional.of(ops.guidValue(access, brushGuidObject));
        final Object algorithm = access.invoke("cubism.editor-model.art-path-source.line-algorithm", source);
        final Optional<String> curveType = algorithm == null
                ? Optional.empty()
                : Optional.of(algorithm instanceof Enum<?> e ? e.name() : algorithm.toString())
                        .filter(s -> !s.isBlank());
        final List<Object> points = ops.list(
                access.invoke("cubism.editor-model.art-path-form.positions", form), "Editor ArtPath control points");
        for (final Object point : points) {
            if (!access.isInstance("cubism.editor-model.art-path-point.class", point)) {
                throw ops.unavailable("Editor ArtPath control point type is invalid.");
            }
        }
        final Object rawComposition = access.invoke("cubism.editor-model.art-path-source.color-composition", source);
        final Optional<dev.turboism.sdk.cubism.model.BlendMode> blendMode = rawComposition instanceof Enum<?> mode
                ? Optional.of(
                        switch (mode.name()) {
                            case "NORMAL" -> dev.turboism.sdk.cubism.model.BlendMode.NORMAL;
                            case "ADD" -> dev.turboism.sdk.cubism.model.BlendMode.ADDITIVE;
                            case "MULTIPLY" -> dev.turboism.sdk.cubism.model.BlendMode.MULTIPLICATIVE;
                            default -> dev.turboism.sdk.cubism.model.BlendMode.ADVANCED;
                        })
                : Optional.empty();
        final Optional<dev.turboism.sdk.cubism.model.Color> multiplyColor =
                optionalFloatColor(access, access.invoke("cubism.editor-model.drawable-form.multiply-color", form));
        final Optional<dev.turboism.sdk.cubism.model.Color> screenColor =
                optionalFloatColor(access, access.invoke("cubism.editor-model.drawable-form.screen-color", form));
        final Object rawLineAlignment = access.invoke("cubism.editor-model.art-path-source.line-alignment", source);
        final Optional<dev.turboism.sdk.cubism.model.ArtPathLineAlignment> lineAlignment =
                rawLineAlignment instanceof Enum<?> align
                        ? Optional.of(dev.turboism.sdk.cubism.model.ArtPathLineAlignment.valueOf(align.name()))
                        : Optional.empty();
        final Object rawDivNum = access.invoke("cubism.editor-model.art-path-source.div-num", source);
        final Optional<Integer> divNum =
                rawDivNum instanceof Number value ? Optional.of(value.intValue()) : Optional.empty();
        final Object rawUserData = access.invoke("cubism.editor-model.art-path-source.user-data", source);
        final Optional<String> userData = rawUserData instanceof String text ? Optional.of(text) : Optional.of("");
        return new EditArtPathData(
                nameOrId(access, source),
                parentPartId(access, source),
                parentDeformerId(access, source),
                ops.integer(
                        access.invoke("cubism.editor-model.drawable-form.draw-order", form),
                        "Editor ArtPath draw order"),
                ops.number(access.invoke("cubism.editor-model.drawable-form.opacity", form), "Editor ArtPath opacity"),
                brushGuid,
                curveType,
                points.size(),
                labelColor(access, source),
                blendMode,
                multiplyColor,
                screenColor,
                userData,
                lineAlignment,
                divNum);
    }

    private Optional<dev.turboism.sdk.cubism.model.Color> optionalFloatColor(
            final EditSessionOpsAccess access, final Object nativeColor) {
        if (nativeColor == null) {
            return Optional.empty();
        }
        return Optional.of(new dev.turboism.sdk.cubism.model.Color(
                (float) ops.number(access.invoke("cubism.editor-model.float-color.red", nativeColor), "color.red"),
                (float) ops.number(access.invoke("cubism.editor-model.float-color.green", nativeColor), "color.green"),
                (float) ops.number(access.invoke("cubism.editor-model.float-color.blue", nativeColor), "color.blue"),
                (float) ops.number(
                        access.invoke("cubism.editor-model.float-color.alpha", nativeColor), "color.alpha")));
    }

    private Object artPathForm(final EditSessionOpsAccess access, final Object source) {
        final Object instance = access.invoke(
                "cubism.editor-model.model.get-object",
                access.model(),
                access.invoke("cubism.editor-model.parameter-controllable-source.id", source));
        Object form = null;
        if (instance != null) {
            if (!access.isInstance("cubism.editor-model.art-path.class", instance)) {
                throw ops.unavailable("Editor ArtPath instance type is invalid.");
            }
            form = access.invoke("cubism.editor-model.art-path.current-keyform", instance);
        }
        if (form == null) {
            form = access.invoke("cubism.editor-model.art-path-source.default-key-form", source);
        }
        if (form == null || !access.isInstance("cubism.editor-model.art-path-form.class", form)) {
            throw ops.unavailable("Editor ArtPath form is unavailable.");
        }
        return form;
    }

    /**
     * The interpolated form of {@code source}'s live instance, matching the official {@code
     * GetObject} read of {@code getInterpolatedForm()}: form-state fields report the
     * interpolated state, not the selected keyform cell.
     */
    private Object interpolatedForm(
            final EditSessionOpsAccess access,
            final Object source,
            final String instancesAlias,
            final String sourceAlias,
            final String instanceClassAlias) {
        for (final Object instance :
                ops.list(access.invoke(instancesAlias, access.model()), "Editor object instances")) {
            if (access.invoke(sourceAlias, instance) == source) {
                if (!access.isInstance(instanceClassAlias, instance)) {
                    throw ops.unavailable("Editor object instance kind is invalid.");
                }
                final Object form =
                        access.invoke("cubism.editor-model.parameter-controllable.interpolated-form", instance);
                if (form == null) {
                    throw ops.unavailable("Editor interpolated form is unavailable.");
                }
                return form;
            }
        }
        throw ops.unavailable("Editor object instance is unavailable.");
    }

    /**
     * The official {@code ParentId} normalization: a missing parent or the synthetic root part
     * both serialize as {@code %Root}; the typed surface reports {@link Optional#empty()}.
     */
    private Optional<PartId> parentPartId(final EditSessionOpsAccess access, final Object source) {
        final Object parent = access.invoke("cubism.editor-model.part-source.parent", source);
        if (parent == null) {
            return Optional.empty();
        }
        final String value = ops.partIdValue(access, access.invoke("cubism.editor-model.part-source.id", parent));
        final Object root = access.invoke("cubism.editor-model.model-source.root-part", access.modelSource());
        final String rootId = ops.partIdValue(access, access.invoke("cubism.editor-model.part-source.id", root));
        return value.equals(rootId) ? Optional.empty() : Optional.of(new PartId(value));
    }

    /**
     * The official {@code ParentDeformerId} normalization: a missing target deformer serializes
     * as {@code %Root}; the typed surface reports {@link Optional#empty()}.
     */
    private Optional<DeformerId> parentDeformerId(final EditSessionOpsAccess access, final Object source) {
        final Object target =
                access.invoke("cubism.editor-model.parameter-controllable-source.target-deformer-id", source);
        return target == null ? Optional.empty() : Optional.of(new DeformerId(ops.idValue(access, target)));
    }

    /**
     * Translates a host clip-guid list to object ids. Guids that no longer resolve are skipped —
     * the host can retain stale entries.
     */
    private List<ModelObjectId> clippingIds(final EditSessionOpsAccess access, final Object guidList) {
        final ArrayList<ModelObjectId> ids = new ArrayList<>();
        for (final Object guid : ops.list(guidList, "Editor clipping guid list")) {
            final String value = ops.guidValue(access, guid);
            for (final Object candidate : ops.allObjectSources(access)) {
                if (ops.sourceGuid(access, candidate).equals(value)) {
                    ids.add(new ModelObjectId(ops.objectId(access, candidate)));
                    break;
                }
            }
        }
        return List.copyOf(ids);
    }

    private String nameOrId(final EditSessionOpsAccess access, final Object source) {
        return ops.text(
                access.invoke("cubism.editor-model.parameter-controllable-source.name-or-id-string", source),
                "Editor object name");
    }

    private Optional<String> hexColor(final EditSessionOpsAccess access, final Object color) {
        return color == null
                ? Optional.empty()
                : Optional.of(
                        ops.text(access.invoke("cubism.editor-model.float-color.hex-rgb", color), "Editor form color"));
    }

    /** Maps a host {@code ColorComposition} constant to {@link EditColorBlend} across Cubism 5.2 and 5.3 enums. */
    private EditColorBlend colorBlendOf(final EditSessionOpsAccess access, final Object composition) {
        final Object[] values = enumValues(access, "cubism.editor-model.color-composition.values", "color blend");
        if (composition instanceof Enum<?> constant) {
            final boolean hasModern53 = hasEnumConstant(values, "ADD_R2_TSL") || hasEnumConstant(values, "MULTIPLY_R2");
            final EditColorBlend mapped = mapHostColorCompositionName(constant.name(), hasModern53);
            if (mapped != null) {
                return mapped;
            }
            throw ops.unavailable("Editor color blend is unsupported: " + constant.name());
        }
        final EditColorBlend[] blends = EditColorBlend.values();
        if (values.length == blends.length) {
            for (int i = 0; i < values.length; i++) {
                if (values[i] == composition) {
                    return blends[i];
                }
            }
        }
        throw ops.unavailable("Editor color blend is unsupported.");
    }

    /**
     * Maps a host {@code AlphaComposition} constant to the SDK enum by declaration order —
     * the host enum and {@link EditAlphaBlend} share the same constant sequence.
     */
    private EditAlphaBlend alphaBlendOf(final EditSessionOpsAccess access, final Object composition) {
        final Object[] values = enumValues(access, "cubism.editor-model.alpha-composition.values", "alpha blend");
        final EditAlphaBlend[] blends = EditAlphaBlend.values();
        for (int i = 0; i < values.length && i < blends.length; i++) {
            if (values[i] == composition) {
                return blends[i];
            }
        }
        throw ops.unavailable("Editor alpha blend is unsupported.");
    }

    private Object[] enumValues(final EditSessionOpsAccess access, final String valuesAlias, final String label) {
        final Object values = access.invokeStatic(valuesAlias);
        if (!(values instanceof Object[] array)) {
            throw ops.unavailable("Editor " + label + " values are unavailable.");
        }
        return array;
    }

    /**
     * The edit-level-2 bezier subdivision extension the official {@code GetObject} reports
     * ({@code BezierDivH}/{@code BezierDivV}); {@code null} when the warp has none.
     */
    private Object bezierExtension(final EditSessionOpsAccess access, final Object source) {
        for (final Object extension : ops.list(
                access.invoke("cubism.editor-model.parameter-controllable-source.extensions", source),
                "Editor warp extensions")) {
            if (access.isInstance("cubism.editor-model.warp-bezier-extension.class", extension)
                    && ops.integer(
                                    access.invoke("cubism.editor-model.warp-bezier-extension.edit-level", extension),
                                    "Editor warp bezier edit level")
                            == 2) {
                return extension;
            }
        }
        return null;
    }

    /**
     * The official {@code Rectangle} read: corner positions of the interpolated lattice,
     * {@code positions[2*(i + j*(col+1))]}, reported in the official constructor order
     * (top-left, bottom-left, top-right, bottom-right).
     */
    private EditRectangle warpRectangle(
            final EditSessionOpsAccess access, final Object form, final int col, final int row) {
        final float[] positions =
                ops.floatArray(access.invoke("cubism.editor-model.warp-form.positions", form), "Editor warp positions");
        if (col < 0 || row < 0 || positions.length < 2 * (col + 1) * (row + 1)) {
            throw ops.unavailable("Editor warp positions are malformed.");
        }
        return new EditRectangle(
                warpCorner(positions, 0),
                warpCorner(positions, 2 * row * (col + 1)),
                warpCorner(positions, 2 * col),
                warpCorner(positions, 2 * (col + row * (col + 1))));
    }

    private Point2 warpCorner(final float[] positions, final int offset) {
        return new Point2(positions[offset], positions[offset + 1]);
    }

    private EditLabelColor labelColor(final EditSessionOpsAccess access, final Object source) {
        return ops.readLabelColor(
                access, access.invoke("cubism.editor-model.parameter-controllable-source.label-color", source));
    }

    // ------------------------------------------------------------------
    // orchestration helpers
    // ------------------------------------------------------------------

    private EditObjectNode partNode(
            final EditSessionOpsAccess access, final Object source, final Set<String> visiting) {
        final String key = ops.objectId(access, source);
        if (!visiting.add(key)) {
            throw ops.unavailable("Editor part tree contains a cycle.");
        }
        final ArrayList<EditObjectNode> children = new ArrayList<>();
        if (access.isInstance("cubism.editor-model.part-source.class", source)) {
            for (final Object child : ops.list(
                    access.invoke("cubism.editor-model.part-source.children", source), "Editor part children")) {
                children.add(partNode(access, child, visiting));
            }
        }
        visiting.remove(key);
        return new EditObjectNode(
                ops.localName(access, source), new ModelObjectId(key), ops.kindOf(access, source), children);
    }

    private int paletteIndex(
            final EditSessionOpsAccess access, final MoveObjectOnPartsPalette request, final Object parent) {
        if (request.insertIndex().isPresent()) {
            return request.insertIndex().get();
        }
        if (request.insertBefore().isPresent()) {
            final String before = request.insertBefore().get().value();
            final List<Object> siblings = parent == null
                    ? ops.allObjectSources(access)
                    : ops.list(
                            access.invoke("cubism.editor-model.part-source.children", parent), "Editor part children");
            for (int i = 0; i < siblings.size(); i++) {
                if (ops.objectId(access, siblings.get(i)).equals(before)) {
                    return i;
                }
            }
            throw new java.util.NoSuchElementException("Cubism insert-before object is absent: " + before);
        }
        return parent == null
                ? ops.allObjectSources(access).size()
                : ops.list(access.invoke("cubism.editor-model.part-source.children", parent), "Editor part children")
                        .size();
    }

    private Object partHandler(final EditSessionOpsAccess access, final Object partSource) {
        final Object handler = access.invoke("cubism.editor-model.part-source.handler", partSource);
        if (!access.isInstance("cubism.editor-model.part-handler.class", handler)) {
            throw ops.unavailable("Editor part handler is unavailable.");
        }
        return handler;
    }

    /**
     * Seeds the created part's keyform state the way the official {@code AddPart} route and the
     * host's own source setup do: a fresh {@code CPartForm} with a new {@code CFormGuid}
     * registered on the source's keyform list, then a {@code KeyformGridSource} primed by
     * {@code setInitialKeyform} so the grid holds one initial keyform bound to that form.
     * Without it the first {@code updateModelInstances} reaches part-form interpolation with an
     * empty binding table and dereferences a null keyform.
     */
    private void initializePartKeyform(final EditSessionOpsAccess access, final Object partSource) {
        final Object form = access.construct("cubism.editor-model.part-form.create", partSource, null);
        final Object formGuid = access.construct("cubism.editor-model.form-guid.create");
        access.invoke("cubism.editor-model.form.set-guid", form, formGuid);
        final Object keyforms = access.invoke("cubism.editor-model.part-source.keyforms", partSource);
        access.invoke("cubism.editor-model.c-array-list.add", keyforms, form);
        final Object grid = access.construct("cubism.editor-model.keyform-grid-source.create", partSource);
        access.invoke("cubism.editor-model.keyform-grid-source.set-initial-keyform", grid, formGuid);
        access.invoke("cubism.editor-model.parameter-controllable-source.set-keyform-grid-source", partSource, grid);
    }

    private Object partForm(final EditSessionOpsAccess access, final Object partSource) {
        for (final Object instance :
                ops.list(access.invoke("cubism.editor-model.model.parts", access.model()), "Editor part instances")) {
            if (access.invoke("cubism.editor-model.part.source", instance) == partSource) {
                final Object form = access.invoke("cubism.editor-model.part.current-keyform", instance);
                if (form == null) {
                    throw ops.unavailable("Editor part keyform is unavailable.");
                }
                return form;
            }
        }
        throw ops.unavailable("Editor part instance is unavailable.");
    }

    private Object artMeshForm(final EditSessionOpsAccess access, final Object source) {
        for (final Object instance : ops.list(
                access.invoke("cubism.editor-model.model.all-art-meshes", access.model()),
                "Editor art mesh instances")) {
            if (access.invoke("cubism.editor-model.art-mesh.source", instance) == source) {
                final Object form = access.invoke("cubism.editor-model.art-mesh.current-keyform", instance);
                if (form == null) {
                    throw ops.unavailable("Editor art mesh keyform is unavailable.");
                }
                return form;
            }
        }
        throw ops.unavailable("Editor art mesh instance is unavailable.");
    }

    private Object colorComposition(final EditSessionOpsAccess access, final EditColorBlend blend)
            throws EditUnavailableException {
        final Object[] values = enumValues(access, "cubism.editor-model.color-composition.values", "color blend");
        if (values.length > 0 && values[0] instanceof Enum<?>) {
            final boolean hasModern53 = hasEnumConstant(values, "ADD_R2_TSL") || hasEnumConstant(values, "MULTIPLY_R2");
            final String targetName = hostColorCompositionName(blend, hasModern53);
            for (final Object candidate : values) {
                if (candidate instanceof Enum<?> constant && constant.name().equals(targetName)) {
                    return candidate;
                }
            }
            throw new EditUnavailableException(
                    "cubism.edit.op-unverified",
                    "Editor color blend " + blend + " is unavailable on this Cubism host.");
        }
        if (values.length == EditColorBlend.values().length) {
            return values[blend.ordinal()];
        }
        throw new EditUnavailableException(
                "cubism.edit.op-unverified", "Editor color-composition enum is unavailable on this Cubism host.");
    }

    private static boolean hasEnumConstant(final Object[] values, final String name) {
        for (final Object candidate : values) {
            if (candidate instanceof Enum<?> constant && constant.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static String hostColorCompositionName(final EditColorBlend blend, final boolean hasModern53) {
        return switch (blend) {
            case NORMAL -> "NORMAL";
            case ADD -> hasModern53 ? "ADD_R2_TSL" : "ADD";
            case ADD_GLOW -> "ADD_R2";
            case DARKEN -> "DARKEN";
            case MULTIPLY -> hasModern53 ? "MULTIPLY_R2" : "MULTIPLY";
            case COLOR_BURN -> "COLORBURN_TSL";
            case LINEAR_BURN -> "LINEARBURN_TSL";
            case LIGHTEN -> "LIGHTEN";
            case SCREEN -> "SCREEN";
            case COLOR_DODGE -> "COLORDODGE_TSL";
            case OVERLAY -> "OVERLAY";
            case SOFT_LIGHT -> "SOFTLIGHT";
            case HARD_LIGHT -> "HARDLIGHT";
            case LINEAR_LIGHT -> "LINEARLIGHT_TSL";
            case HUE -> "HSL_HUE";
            case COLOR -> "HSL_COLOR";
            case ADD_5_2 -> "ADD";
            case MULTIPLY_5_2 -> "MULTIPLY";
        };
    }

    private static EditColorBlend mapHostColorCompositionName(final String name, final boolean hasModern53) {
        return switch (name) {
            case "NORMAL" -> EditColorBlend.NORMAL;
            case "ADD_R2_TSL" -> EditColorBlend.ADD;
            case "ADD_R2" -> EditColorBlend.ADD_GLOW;
            case "DARKEN" -> EditColorBlend.DARKEN;
            case "MULTIPLY_R2" -> EditColorBlend.MULTIPLY;
            case "COLORBURN_TSL" -> EditColorBlend.COLOR_BURN;
            case "LINEARBURN_TSL" -> EditColorBlend.LINEAR_BURN;
            case "LIGHTEN" -> EditColorBlend.LIGHTEN;
            case "SCREEN" -> EditColorBlend.SCREEN;
            case "COLORDODGE_TSL" -> EditColorBlend.COLOR_DODGE;
            case "OVERLAY" -> EditColorBlend.OVERLAY;
            case "SOFTLIGHT" -> EditColorBlend.SOFT_LIGHT;
            case "HARDLIGHT" -> EditColorBlend.HARD_LIGHT;
            case "LINEARLIGHT_TSL" -> EditColorBlend.LINEAR_LIGHT;
            case "HSL_HUE" -> EditColorBlend.HUE;
            case "HSL_COLOR" -> EditColorBlend.COLOR;
            case "ADD" -> hasModern53 ? EditColorBlend.ADD_5_2 : EditColorBlend.ADD;
            case "MULTIPLY" -> hasModern53 ? EditColorBlend.MULTIPLY_5_2 : EditColorBlend.MULTIPLY;
            default -> null;
        };
    }

    private Object alphaComposition(final EditSessionOpsAccess access, final EditAlphaBlend blend) {
        return access.readStaticField(
                switch (blend) {
                    case OVER -> "cubism.editor-model.alpha-composition.over";
                    case ATOP -> "cubism.editor-model.alpha-composition.atop";
                    case OUT -> "cubism.editor-model.alpha-composition.out";
                    case CONJOINT -> "cubism.editor-model.alpha-composition.conjoint";
                    case DISJOINT -> "cubism.editor-model.alpha-composition.disjoint";
                });
    }

    private void writeFloatColor(final EditSessionOpsAccess access, final Object color, final String hex) {
        final String digits = hex.startsWith("#") ? hex.substring(1) : hex;
        if (!digits.matches("[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?")) {
            throw new IllegalArgumentException("color must be #RRGGBB or #RRGGBBAA");
        }
        access.invoke(
                "cubism.editor-model.float-color.set-red",
                color,
                Float.valueOf(Integer.parseInt(digits.substring(0, 2), 16) / 255.0f));
        access.invoke(
                "cubism.editor-model.float-color.set-green",
                color,
                Float.valueOf(Integer.parseInt(digits.substring(2, 4), 16) / 255.0f));
        access.invoke(
                "cubism.editor-model.float-color.set-blue",
                color,
                Float.valueOf(Integer.parseInt(digits.substring(4, 6), 16) / 255.0f));
        access.invoke(
                "cubism.editor-model.float-color.set-alpha",
                color,
                Float.valueOf(digits.length() == 8 ? Integer.parseInt(digits.substring(6, 8), 16) / 255.0f : 1.0f));
    }

    private String nextObjectId(final EditSessionOpsAccess access, final String prefix, final String name) {
        final Set<String> existing = new HashSet<>();
        for (final Object source : ops.allObjectSources(access)) {
            existing.add(ops.objectId(access, source));
        }
        final String base = prefix + name.replaceAll("[^A-Za-z0-9_]+", "_");
        if (!existing.contains(base)) {
            return base;
        }
        for (int suffix = 2; suffix < 1_000_000; suffix++) {
            final String candidate = base + "_" + suffix;
            if (!existing.contains(candidate)) {
                return candidate;
            }
        }
        throw ops.unavailable("Could not allocate a unique Cubism Part ID.");
    }

    private void verifyModel(final EditSessionOpsAccess access) {
        access.invokeStatic(
                "cubism.editor-model.model-source.verify",
                access.modelSource(),
                Boolean.TRUE,
                null,
                Integer.valueOf(2),
                null);
    }
}
