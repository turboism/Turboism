package dev.turboism.adapter.cubism.edit;

import dev.turboism.adapter.cubism.edit.codec.EditSessionPercentCodec;
import dev.turboism.adapter.cubism.model.WarpDeformerPrimitives;
import dev.turboism.adapter.cubism.model.WarpDivisionResampler;
import dev.turboism.mapping.verification.selector.EditorEditDeformerSelectorContract;
import dev.turboism.sdk.cubism.edit.DeformerOps;
import dev.turboism.sdk.cubism.edit.EditDeformerAttachMode;
import dev.turboism.sdk.cubism.edit.EditLabelColor;
import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.edit.EditObjectNode;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditUnavailableException;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Deformer family routed through the session's verified member surface:
 * {@code GetDeformerStructure}, {@code AddRotationDeformer}, {@code AddWarpDeformer},
 * {@code EditRotationDeformer}, and {@code EditWarpDeformer}.
 *
 * <p>Creation mirrors the verified {@code EditorObjectHierarchyEditAccess} path: construct the
 * source, assign id/name, build the default form and keyform grid, then register the creation
 * through {@code model-handler.add-source-undo}. Attachment uses the verified reparent members —
 * {@code change-target-deformer-guid} for deformer parents and {@code part-handler.add-part-child}
 * for part parents.</p>
 *
 * <p>Fail-closed fields: {@code AddWarpDeformer}'s {@code considerChildKeyforms} and
 * {@code snapCenter} carry no verified member on any supported record and are rejected before
 * admission. {@code AddWarpDeformer} attaches Cubism's default Level-2 and Level-3
 * {@code CWarpDeformerBezierExtension} instances through the shared {@link WarpDeformerPrimitives}
 * initializer and applies optional {@code bezierDivH}/{@code bezierDivV} overrides to the Level-2
 * extension; {@code EditWarpDeformer} captures a {@code SimpleUndo} snapshot on the Level-2 Bezier
 * extension before mutating {@code bezierDivH}/{@code bezierDivV}.</p>
 */
final class SessionDeformerOps implements DeformerOps {

    private final EditSessionOps ops;

    SessionDeformerOps(final EditSessionOps ops) {
        this.ops = Objects.requireNonNull(ops, "ops");
    }

    @Override
    public EditObjectNode deformerStructure() throws EditSessionException {
        ops.requireAdmitting();
        return ops.dispatch("GetDeformerStructure", access -> {
            ops.require(
                    access,
                    EditorEditDeformerSelectorContract.GET_DEFORMER_STRUCTURE_CAPABILITY_ID,
                    EditorEditDeformerSelectorContract.GET_DEFORMER_STRUCTURE_REQUIRED_ALIASES,
                    "GetDeformerStructure");
            final List<Object> deformers = ops.allDeformerSources(access);
            final Map<String, List<Object>> childrenByParent = new HashMap<>();
            for (final Object source : deformers) {
                final Object parent = access.invoke(
                        "cubism.editor-model.parameter-controllable-source.target-deformer-source", source);
                final String parentKey = parent == null
                        ? ""
                        : ops.guidValue(access, access.invoke("cubism.editor-model.deformer-source.guid", parent));
                childrenByParent
                        .computeIfAbsent(parentKey, k -> new ArrayList<>())
                        .add(source);
            }
            final Set<String> visiting = new HashSet<>();
            return new EditObjectNode(
                    "",
                    new ModelObjectId(""),
                    EditObjectKind.PART,
                    deformerChildren(access, childrenByParent, "", visiting));
        });
    }

    @Override
    public boolean addRotationDeformer(final AddRotationDeformer request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("AddRotationDeformer", access -> {
            ops.require(
                    access,
                    EditorEditDeformerSelectorContract.ADD_ROTATION_DEFORMER_CAPABILITY_ID,
                    EditorEditDeformerSelectorContract.ADD_ROTATION_DEFORMER_REQUIRED_ALIASES,
                    "AddRotationDeformer");
            final Object modelSource = access.modelSource();
            final Object created = access.construct("cubism.editor-model.rotation-source.create", modelSource);
            if (!access.isInstance("cubism.editor-model.rotation-source.class", created)) {
                throw ops.unavailable("Editor Rotation Deformer source construction is invalid.");
            }
            assignDeformerIdentity(
                    access,
                    created,
                    request.id().map(DeformerId::value).orElse(null),
                    request.name().orElse(null),
                    "RotationDeformer");
            final Object form = access.construct(
                    "cubism.editor-model.rotation-form.create",
                    created,
                    null,
                    access.invokeStatic("cubism.editor-model.coord-type.canvas"));
            access.invoke("cubism.editor-model.rotation-form.set-angle", form, Float.valueOf(0f));
            access.invoke("cubism.editor-model.rotation-form.set-origin-x", form, Float.valueOf(0f));
            access.invoke("cubism.editor-model.rotation-form.set-origin-y", form, Float.valueOf(0f));
            access.invoke("cubism.editor-model.rotation-form.set-scale", form, Float.valueOf(1f));
            access.invoke("cubism.editor-model.rotation-form.set-reflect-x", form, Boolean.FALSE);
            access.invoke("cubism.editor-model.rotation-form.set-reflect-y", form, Boolean.FALSE);
            initializeKeyformSource(access, created, form, "cubism.editor-model.rotation-source.keyforms");
            registerCreatedSource(access, created, "Turboism: Add Rotation Deformer");
            attach(
                    access,
                    created,
                    request.parentId().orElse(null),
                    request.targetObjectIds(),
                    request.mode(),
                    "Turboism: Add Rotation Deformer");
            ops.finishWrite(access);
            ops.recordMutation(CubismOperation.MANAGE_DEFORMERS, ops.objectId(access, created), "AddRotationDeformer");
            return true;
        });
    }

    @Override
    public boolean addWarpDeformer(final AddWarpDeformer request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        if (request.considerChildKeyforms().isPresent() || request.snapCenter().isPresent()) {
            throw new EditUnavailableException(
                    "cubism.edit.op-unverified",
                    "AddWarpDeformer considerChildKeyforms/snapCenter are not verified on this Cubism host");
        }
        return ops.dispatch("AddWarpDeformer", access -> {
            ops.require(
                    access,
                    EditorEditDeformerSelectorContract.ADD_WARP_DEFORMER_CAPABILITY_ID,
                    EditorEditDeformerSelectorContract.ADD_WARP_DEFORMER_REQUIRED_ALIASES,
                    "AddWarpDeformer");
            final Object modelSource = access.modelSource();
            final Object created = access.construct("cubism.editor-model.warp-source.create", modelSource);
            if (!access.isInstance("cubism.editor-model.warp-source.class", created)) {
                throw ops.unavailable("Editor Warp Deformer source construction is invalid.");
            }
            assignDeformerIdentity(
                    access,
                    created,
                    request.id().map(DeformerId::value).orElse(null),
                    request.name().orElse(null),
                    "WarpDeformer");
            final int cols = request.warpDivH().orElse(2);
            final int rows = request.warpDivV().orElse(2);
            if (cols <= 0 || rows <= 0) {
                throw new IllegalArgumentException(
                        "Warp deformer divisions must be positive integers (col=" + cols + ", row=" + rows + ").");
            }
            if ((request.bezierDivH().isPresent() && request.bezierDivH().get() <= 0)
                    || (request.bezierDivV().isPresent() && request.bezierDivV().get() <= 0)) {
                throw new IllegalArgumentException("Warp deformer Bezier divisions must be positive integers.");
            }
            final List<Object> resolvedTargets = resolveTargetSources(access, request.targetObjectIds());
            final Optional<WarpDeformerPrimitives.Bounds2D> initialBounds =
                    request.mode() == EditDeformerAttachMode.AS_PARENT && !resolvedTargets.isEmpty()
                            ? computeTargetBounds(access, resolvedTargets)
                            : Optional.empty();
            access.invoke("cubism.editor-model.warp-source.set-row", created, Integer.valueOf(rows));
            access.invoke("cubism.editor-model.warp-source.set-col", created, Integer.valueOf(cols));
            access.invoke("cubism.editor-model.warp-source.set-quad-transform", created, Boolean.FALSE);
            WarpDeformerPrimitives.attachDefaultBezierExtensions(bezierExtensionBridge(access), created, cols, rows);
            if (request.bezierDivH().isPresent() || request.bezierDivV().isPresent()) {
                applyBezierDivisions(
                        access,
                        created,
                        request.bezierDivH().orElse(null),
                        request.bezierDivV().orElse(null),
                        true);
            }
            final Object form = access.construct(
                    "cubism.editor-model.warp-form.create",
                    created,
                    null,
                    access.invokeStatic("cubism.editor-model.coord-type.canvas"));
            access.invoke(
                    "cubism.editor-model.warp-form.set-positions",
                    form,
                    WarpDeformerPrimitives.buildInitialWarpPositions(cols, rows, initialBounds));
            initializeKeyformSource(access, created, form, "cubism.editor-model.warp-source.keyforms");
            registerCreatedSource(access, created, "Turboism: Add Warp Deformer");
            attach(
                    access,
                    created,
                    request.parentId().orElse(null),
                    request.targetObjectIds(),
                    request.mode(),
                    "Turboism: Add Warp Deformer");
            ops.finishWrite(access);
            ops.recordMutation(CubismOperation.MANAGE_DEFORMERS, ops.objectId(access, created), "AddWarpDeformer");
            return true;
        });
    }

    @Override
    public boolean editRotationDeformer(final EditRotationDeformer request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("EditRotationDeformer", access -> {
            ops.require(
                    access,
                    EditorEditDeformerSelectorContract.EDIT_ROTATION_DEFORMER_CAPABILITY_ID,
                    EditorEditDeformerSelectorContract.EDIT_ROTATION_DEFORMER_REQUIRED_ALIASES,
                    "EditRotationDeformer");
            final Object source = ops.requireDeformerSource(access, request.id());
            if (!access.isInstance("cubism.editor-model.rotation-source.class", source)) {
                throw new IllegalArgumentException(
                        "Cubism object " + request.id().value() + " is not a rotation deformer");
            }
            return ops.withKeyformConditions(
                    access,
                    EditorEditDeformerSelectorContract.EDIT_ROTATION_DEFORMER_CAPABILITY_ID,
                    source,
                    request.parameters(),
                    request.exactMatch(),
                    "EditRotationDeformer",
                    () -> {
                        ops.captureUndoForAllEdit(access, source, "Turboism: Edit Rotation Deformer");
                        editDeformerBase(
                                access,
                                source,
                                request.newId().map(DeformerId::value).orElse(null),
                                request.name().orElse(null),
                                request.parentId().orElse(null),
                                request.parentDeformerId().orElse(null),
                                request.opacity().orElse(null),
                                request.multiplyColor().orElse(null),
                                request.screenColor().orElse(null),
                                request.labelColor().orElse(null),
                                "Turboism: Edit Rotation Deformer");
                        if (request.baseAngle().isPresent()) {
                            access.invoke(
                                    "cubism.editor-model.rotation-source.set-base-angle",
                                    source,
                                    Float.valueOf(request.baseAngle().get().floatValue()));
                        }
                        if (request.angle().isPresent() || request.scale().isPresent()) {
                            final Object form = currentDeformerForm(access, source);
                            if (request.angle().isPresent()) {
                                access.invoke(
                                        "cubism.editor-model.rotation-form.set-angle",
                                        form,
                                        Float.valueOf(request.angle().get().floatValue()));
                            }
                            if (request.scale().isPresent()) {
                                access.invoke(
                                        "cubism.editor-model.rotation-form.set-scale",
                                        form,
                                        Float.valueOf(EditSessionPercentCodec.scaleToNative(
                                                request.scale().get())));
                            }
                        }
                        ops.finishWrite(access);
                        ops.recordMutation(
                                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                                request.id().value(),
                                "EditRotationDeformer");
                        return true;
                    });
        });
    }

    @Override
    public boolean editWarpDeformer(final EditWarpDeformer request) throws EditSessionException {
        ops.requireAdmitting();
        Objects.requireNonNull(request, "request");
        return ops.dispatch("EditWarpDeformer", access -> {
            ops.require(
                    access,
                    EditorEditDeformerSelectorContract.EDIT_WARP_DEFORMER_CAPABILITY_ID,
                    EditorEditDeformerSelectorContract.EDIT_WARP_DEFORMER_REQUIRED_ALIASES,
                    "EditWarpDeformer");
            final Object source = ops.requireDeformerSource(access, request.id());
            if (!access.isInstance("cubism.editor-model.warp-source.class", source)) {
                throw new IllegalArgumentException(
                        "Cubism object " + request.id().value() + " is not a warp deformer");
            }
            return ops.withKeyformConditions(
                    access,
                    EditorEditDeformerSelectorContract.EDIT_WARP_DEFORMER_CAPABILITY_ID,
                    source,
                    request.parameters(),
                    request.exactMatch(),
                    "EditWarpDeformer",
                    () -> {
                        final int oldCols = ops.integer(
                                access.invoke("cubism.editor-model.warp-source.col", source),
                                "Editor warp deformer horizontal divisions");
                        final int oldRows = ops.integer(
                                access.invoke("cubism.editor-model.warp-source.row", source),
                                "Editor warp deformer vertical divisions");
                        final int newCols = request.warpDivH().orElse(oldCols);
                        final int newRows = request.warpDivV().orElse(oldRows);
                        if ((request.warpDivH().isPresent() && newCols <= 0)
                                || (request.warpDivV().isPresent() && newRows <= 0)) {
                            throw new IllegalArgumentException("Warp deformer divisions must be positive integers (col="
                                    + newCols
                                    + ", row="
                                    + newRows
                                    + ").");
                        }
                        final boolean divisionsChanged = newCols != oldCols || newRows != oldRows;
                        final WarpDivisionResampler.HostBridge warpBridge =
                                divisionsChanged ? warpHostBridge(access) : null;
                        final WarpDivisionResampler.Plan divisionPlan = divisionsChanged
                                ? WarpDivisionResampler.planDivisionResample(
                                        warpBridge,
                                        source,
                                        currentDeformerFormOrNull(access, source),
                                        oldRows,
                                        oldCols,
                                        newRows,
                                        newCols,
                                        null,
                                        null)
                                : null;
                        final boolean bezierRequested = request.bezierDivH().isPresent()
                                || request.bezierDivV().isPresent();
                        if ((request.bezierDivH().isPresent()
                                        && request.bezierDivH().get() <= 0)
                                || (request.bezierDivV().isPresent()
                                        && request.bezierDivV().get() <= 0)) {
                            throw new IllegalArgumentException(
                                    "Warp deformer Bezier divisions must be positive integers.");
                        }
                        final Object levelTwoBezier =
                                bezierRequested ? requireLevelTwoBezierExtension(access, source) : null;
                        ops.captureUndoForAllEdit(access, source, "Turboism: Edit Warp Deformer");
                        if (levelTwoBezier != null) {
                            WarpDeformerPrimitives.captureBezierExtensionUndo(
                                    levelTwoBezier,
                                    "Turboism: Edit Warp Deformer",
                                    (undoLabel, target) -> access.construct(
                                            "cubism.editor-model.simple-undo.create", undoLabel, target, null),
                                    undo -> ops.addUndo(access, undo, "Turboism: Edit Warp Deformer"));
                        }
                        if (divisionPlan != null) {
                            for (final Object ext : divisionPlan.extendedExtensions()) {
                                final Object extUndo = access.construct(
                                        "cubism.editor-model.simple-undo.create",
                                        "Turboism: Edit Warp Deformer",
                                        ext,
                                        null);
                                ops.addUndo(access, extUndo, "Turboism: Edit Warp Deformer");
                            }
                        }
                        editDeformerBase(
                                access,
                                source,
                                request.newId().map(DeformerId::value).orElse(null),
                                request.name().orElse(null),
                                request.parentId().orElse(null),
                                request.parentDeformerId().orElse(null),
                                request.opacity().orElse(null),
                                request.multiplyColor().orElse(null),
                                request.screenColor().orElse(null),
                                request.labelColor().orElse(null),
                                "Turboism: Edit Warp Deformer");
                        if (divisionsChanged) {
                            if (newCols != oldCols) {
                                access.invoke(
                                        "cubism.editor-model.warp-source.set-col", source, Integer.valueOf(newCols));
                            }
                            if (newRows != oldRows) {
                                access.invoke(
                                        "cubism.editor-model.warp-source.set-row", source, Integer.valueOf(newRows));
                            }
                            WarpDivisionResampler.applyResizes(
                                    warpBridge, source, divisionPlan.formResizes(), true, true);
                        }
                        if (levelTwoBezier != null) {
                            writeBezierDivisions(
                                    access,
                                    levelTwoBezier,
                                    request.bezierDivH().orElse(null),
                                    request.bezierDivV().orElse(null));
                        }
                        ops.finishWrite(access);
                        ops.recordMutation(
                                CubismOperation.UPDATE_DEFORMER_PROPERTIES,
                                request.id().value(),
                                "EditWarpDeformer");
                        return true;
                    });
        });
    }

    // ------------------------------------------------------------------
    // shared deformer orchestration
    // ------------------------------------------------------------------

    private List<EditObjectNode> deformerChildren(
            final EditSessionOpsAccess access,
            final Map<String, List<Object>> childrenByParent,
            final String parentKey,
            final Set<String> visiting) {
        final ArrayList<EditObjectNode> nodes = new ArrayList<>();
        for (final Object source : childrenByParent.getOrDefault(parentKey, List.of())) {
            final String guid =
                    ops.guidValue(access, access.invoke("cubism.editor-model.deformer-source.guid", source));
            if (!visiting.add(guid)) {
                continue;
            }
            nodes.add(new EditObjectNode(
                    ops.localName(access, source),
                    new ModelObjectId(ops.objectId(access, source)),
                    ops.kindOf(access, source),
                    deformerChildren(access, childrenByParent, guid, visiting)));
            visiting.remove(guid);
        }
        return nodes;
    }

    private void assignDeformerIdentity(
            final EditSessionOpsAccess access,
            final Object created,
            final String requestedId,
            final String requestedName,
            final String prefix) {
        final String name = requestedName == null || requestedName.isBlank() ? prefix : requestedName;
        final String id =
                requestedId == null || requestedId.isBlank() ? nextObjectId(access, prefix, name) : requestedId;
        access.invoke(
                "cubism.editor-model.deformer-source.set-id",
                created,
                access.construct("cubism.editor-model.deformer-id.create", id));
        access.invoke("cubism.editor-model.parameter-controllable-source.set-local-name", created, name);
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
        throw ops.unavailable("Could not allocate a unique Cubism deformer ID.");
    }

    private void initializeKeyformSource(
            final EditSessionOpsAccess access, final Object source, final Object form, final String keyformsAlias) {
        final Object formGuid = access.construct("cubism.editor-model.form-guid.create");
        access.invoke("cubism.editor-model.form.set-guid", form, formGuid);
        final Object keyforms = access.invoke(keyformsAlias, source);
        access.invoke("cubism.editor-model.c-array-list.add", keyforms, form);
        final Object grid = access.construct("cubism.editor-model.keyform-grid-source.create", source);
        access.invoke(
                "cubism.editor-model.keyform-grid-source.import-cubism21",
                grid,
                access.modelSource(),
                List.of(),
                List.of(formGuid),
                null);
        access.invoke("cubism.editor-model.parameter-controllable-source.set-keyform-grid-source", source, grid);
    }

    private void registerCreatedSource(final EditSessionOpsAccess access, final Object created, final String label) {
        final Object undo = access.invoke(
                "cubism.editor-model.model-handler.add-source-undo",
                ops.modelHandler(access),
                created,
                Integer.valueOf(ops.allObjectSources(access).size()));
        ops.addUndo(access, undo, label);
    }

    /**
     * Attaches a created deformer into both the Part hierarchy and the Deformer hierarchy:
     * always resolves a valid owning {@code CPartSource} through
     * {@link WarpDeformerPrimitives#resolveAttachmentPart} (explicit {@code parentId}, else first
     * target's owning Part, else {@code model-source.root-part}) and mounts via
     * {@code part-handler.add-part-child}. When {@code parentId == null} and targets are present,
     * {@code AS_PARENT} reparents every target under the new deformer through
     * {@link EditSessionOps#changeTargetDeformer}, and {@code AS_CHILD} sets the new deformer's
     * target deformer to the first target's own parent deformer when one exists.
     */
    private void attach(
            final EditSessionOpsAccess access,
            final Object created,
            final PartId parentId,
            final List<ModelObjectId> targetObjectIds,
            final EditDeformerAttachMode mode,
            final String label) {
        final Object explicitPart = parentId != null ? ops.requirePartSource(access, parentId) : null;
        final List<Object> targets = parentId == null ? resolveTargetSources(access, targetObjectIds) : List.of();
        final Object firstTarget = targets.isEmpty() ? null : targets.get(0);
        final Object attachmentPart = WarpDeformerPrimitives.resolveAttachmentPart(
                explicitPart,
                firstTarget != null ? () -> access.invoke("cubism.editor-model.part-source.parent", firstTarget) : null,
                () -> access.invoke("cubism.editor-model.model-source.root-part", access.modelSource()),
                candidate -> access.isInstance("cubism.editor-model.part-source.class", candidate),
                () -> ops.unavailable("Editor root Part is unavailable."));
        attachToPart(access, created, attachmentPart, label);
        if (parentId != null || targets.isEmpty()) {
            return;
        }
        final Object createdGuid = access.invoke("cubism.editor-model.deformer-source.guid", created);
        if (mode == EditDeformerAttachMode.AS_PARENT) {
            for (final Object target : targets) {
                ops.changeTargetDeformer(access, target, createdGuid, label);
            }
            return;
        }
        // AS_CHILD: the new deformer inherits the first target's own parent deformer when present.
        final Object targetParent =
                access.invoke("cubism.editor-model.parameter-controllable-source.target-deformer-source", firstTarget);
        if (targetParent != null && access.isInstance("cubism.editor-model.deformer-source.class", targetParent)) {
            final Object parentGuid = access.invoke("cubism.editor-model.deformer-source.guid", targetParent);
            access.invoke(
                    "cubism.editor-model.parameter-controllable-source.set-target-deformer-guid", created, parentGuid);
        }
    }

    private void attachToPart(
            final EditSessionOpsAccess access, final Object child, final Object partSource, final String label) {
        final Object partHandler = access.invoke("cubism.editor-model.part-source.handler", partSource);
        if (!access.isInstance("cubism.editor-model.part-handler.class", partHandler)) {
            throw ops.unavailable("Editor part handler is unavailable.");
        }
        final int index = ops.list(
                        access.invoke("cubism.editor-model.part-source.children", partSource), "Editor part children")
                .size();
        final Object undo = access.invoke(
                "cubism.editor-model.part-handler.add-part-child", partHandler, child, Integer.valueOf(index));
        ops.addUndo(access, undo, label);
    }

    /**
     * The shared edit surface of both deformer kinds: identity, name, reparenting, opacity,
     * multiply/screen colors, and label color.
     */
    private void editDeformerBase(
            final EditSessionOpsAccess access,
            final Object source,
            final String newId,
            final String name,
            final PartId parentId,
            final DeformerId parentDeformerId,
            final Double opacity,
            final String multiplyColor,
            final String screenColor,
            final EditLabelColor labelColor,
            final String label) {
        if (newId != null) {
            access.invoke(
                    "cubism.editor-model.deformer-source.set-id",
                    source,
                    access.construct("cubism.editor-model.deformer-id.create", newId));
            verifyModel(access);
        }
        if (name != null) {
            access.invoke("cubism.editor-model.parameter-controllable-source.set-local-name", source, name);
        }
        if (parentId != null) {
            ops.reparentUnderPart(access, source, parentId, null, label);
        }
        if (parentDeformerId != null) {
            final Object parent = ops.requireDeformerSource(access, parentDeformerId);
            final Object parentGuid = access.invoke("cubism.editor-model.deformer-source.guid", parent);
            ops.changeTargetDeformer(access, source, parentGuid, label);
        }
        if (opacity != null || multiplyColor != null || screenColor != null) {
            final Object form = currentDeformerForm(access, source);
            if (opacity != null) {
                access.invoke(
                        "cubism.editor-model.deformer-form.set-opacity",
                        form,
                        Float.valueOf(EditSessionPercentCodec.opacityToNative(opacity)));
            }
            if (multiplyColor != null) {
                writeFloatColor(
                        access, access.invoke("cubism.editor-model.deformer-form.multiply-color", form), multiplyColor);
            }
            if (screenColor != null) {
                writeFloatColor(
                        access, access.invoke("cubism.editor-model.deformer-form.screen-color", form), screenColor);
            }
        }
        if (labelColor != null) {
            ops.writeLabelColor(
                    access,
                    access.invoke("cubism.editor-model.parameter-controllable-source.label-color", source),
                    labelColor);
        }
    }

    private Object currentDeformerForm(final EditSessionOpsAccess access, final Object source) {
        for (final Object instance : ops.list(
                access.invoke("cubism.editor-model.model.all-deformers", access.model()),
                "Editor deformer instances")) {
            if (access.invoke("cubism.editor-model.deformer.source", instance) == source) {
                final Object form = access.invoke("cubism.editor-model.deformer.current-keyform", instance);
                if (form == null) {
                    throw ops.unavailable("Editor deformer keyform is unavailable.");
                }
                return form;
            }
        }
        throw ops.unavailable("Editor deformer instance is unavailable.");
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

    private void verifyModel(final EditSessionOpsAccess access) {
        access.invokeStatic(
                "cubism.editor-model.model-source.verify",
                access.modelSource(),
                Boolean.TRUE,
                null,
                Integer.valueOf(2),
                null);
    }

    private WarpDeformerPrimitives.BezierExtensionBridge bezierExtensionBridge(final EditSessionOpsAccess access) {
        return new WarpDeformerPrimitives.BezierExtensionBridge() {
            @Override
            public Object createBezierExtension(
                    final Object warpSource, final int bezierCol, final int bezierRow, final int editLevel) {
                return access.construct(
                        "cubism.editor-model.warp-bezier-extension.create",
                        warpSource,
                        Integer.valueOf(bezierCol),
                        Integer.valueOf(bezierRow),
                        Integer.valueOf(editLevel));
            }

            @Override
            public void addExtension(final Object warpSource, final Object extension, final int index) {
                access.invoke(
                        "cubism.editor-model.parameter-controllable-source.add-extension",
                        warpSource,
                        extension,
                        Integer.valueOf(index));
            }
        };
    }

    private Optional<Object> findLevelTwoBezierExtension(final EditSessionOpsAccess access, final Object warpSource) {
        final Object rawExtensions =
                access.invoke("cubism.editor-model.parameter-controllable-source.extensions", warpSource);
        final List<?> extensions = rawExtensions instanceof List<?> list ? list : List.of();
        return WarpDeformerPrimitives.findBezierExtension(
                extensions,
                ext -> access.isInstance("cubism.editor-model.warp-bezier-extension.class", ext),
                ext -> ops.integer(
                        access.invoke("cubism.editor-model.warp-bezier-extension.edit-level", ext),
                        "Editor warp bezier edit level"),
                WarpDeformerPrimitives.EDIT_LEVEL_TWO);
    }

    private Object requireLevelTwoBezierExtension(final EditSessionOpsAccess access, final Object warpSource) {
        return findLevelTwoBezierExtension(access, warpSource)
                .orElseThrow(() -> ops.unavailable("Editor warp deformer level-2 bezier extension is unavailable."));
    }

    private void applyBezierDivisions(
            final EditSessionOpsAccess access,
            final Object warpSource,
            final Integer bezierDivH,
            final Integer bezierDivV,
            final boolean requireExtension) {
        final Optional<Object> levelTwo = findLevelTwoBezierExtension(access, warpSource);
        if (levelTwo.isEmpty()) {
            if (requireExtension) {
                throw ops.unavailable("Editor warp deformer level-2 bezier extension is unavailable.");
            }
            return;
        }
        writeBezierDivisions(access, levelTwo.get(), bezierDivH, bezierDivV);
    }

    private void writeBezierDivisions(
            final EditSessionOpsAccess access,
            final Object levelTwo,
            final Integer bezierDivH,
            final Integer bezierDivV) {
        if (bezierDivH != null) {
            access.invoke("cubism.editor-model.warp-bezier-extension.set-bezier-col", levelTwo, bezierDivH);
        }
        if (bezierDivV != null) {
            access.invoke("cubism.editor-model.warp-bezier-extension.set-bezier-row", levelTwo, bezierDivV);
        }
    }

    private List<Object> resolveTargetSources(
            final EditSessionOpsAccess access, final List<ModelObjectId> targetObjectIds) {
        if (targetObjectIds.isEmpty()) {
            return List.of();
        }
        final ArrayList<Object> targets = new ArrayList<>(targetObjectIds.size());
        for (final ModelObjectId id : targetObjectIds) {
            targets.add(ops.requireObjectSourceById(access, id));
        }
        return targets;
    }

    private Optional<WarpDeformerPrimitives.Bounds2D> computeTargetBounds(
            final EditSessionOpsAccess access, final List<Object> targets) {
        final ArrayList<float[]> pointArrays = new ArrayList<>(targets.size());
        final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        final Deque<Object> queue = new ArrayDeque<>(targets);
        Map<String, List<Object>> childrenByDeformerGuid = null;
        while (!queue.isEmpty()) {
            final Object current = queue.poll();
            if (current == null || !visited.add(current)) {
                continue;
            }
            final float[] coords = readTargetCanvasPoints(access, current);
            if (coords != null && coords.length >= 2) {
                pointArrays.add(coords);
            }
            if (access.isInstance("cubism.editor-model.rotation-source.class", current)) {
                if (childrenByDeformerGuid == null) {
                    childrenByDeformerGuid = indexChildrenByDeformerGuid(access);
                }
                final String guid =
                        ops.guidValue(access, access.invoke("cubism.editor-model.deformer-source.guid", current));
                for (final Object child : childrenByDeformerGuid.getOrDefault(guid, List.of())) {
                    if (!visited.contains(child)) {
                        queue.add(child);
                    }
                }
            }
        }
        return WarpDeformerPrimitives.computeBounds(pointArrays);
    }

    private Map<String, List<Object>> indexChildrenByDeformerGuid(final EditSessionOpsAccess access) {
        final Map<String, List<Object>> childrenByParent = new HashMap<>();
        for (final Object candidate : ops.allObjectSources(access)) {
            if (candidate == null || !isGeometryTargetSource(access, candidate)) {
                continue;
            }
            final Object parent = access.invoke(
                    "cubism.editor-model.parameter-controllable-source.target-deformer-source", candidate);
            if (parent == null || !access.isInstance("cubism.editor-model.deformer-source.class", parent)) {
                continue;
            }
            final String parentGuid =
                    ops.guidValue(access, access.invoke("cubism.editor-model.deformer-source.guid", parent));
            childrenByParent.computeIfAbsent(parentGuid, k -> new ArrayList<>()).add(candidate);
        }
        return childrenByParent;
    }

    private boolean isGeometryTargetSource(final EditSessionOpsAccess access, final Object candidate) {
        return access.isInstance("cubism.editor-model.art-mesh-source.class", candidate)
                || access.isInstance("cubism.editor-model.warp-source.class", candidate)
                || access.isInstance("cubism.editor-model.rotation-source.class", candidate);
    }

    private float[] readTargetCanvasPoints(final EditSessionOpsAccess access, final Object target) {
        if (access.isInstance("cubism.editor-model.art-mesh-source.class", target)) {
            final Object liveForm = currentArtMeshFormOrNull(access, target);
            if (liveForm != null) {
                final Object rawFormPositions = access.invoke("cubism.editor-model.art-mesh-form.positions", liveForm);
                if (rawFormPositions != null) {
                    final float[] formPositions = ops.floatArray(rawFormPositions, "Editor art mesh form positions");
                    if (formPositions.length >= 2) {
                        return formPositions;
                    }
                }
            }
            final Object rawSourcePositions = access.invoke("cubism.editor-model.art-mesh-source.positions", target);
            return rawSourcePositions == null
                    ? null
                    : ops.floatArray(rawSourcePositions, "Editor art mesh source positions");
        }
        if (access.isInstance("cubism.editor-model.warp-source.class", target)) {
            Object warpForm = currentDeformerFormOrNull(access, target);
            if (warpForm == null) {
                final Object rawKeyforms = access.invoke("cubism.editor-model.warp-source.keyforms", target);
                if (rawKeyforms instanceof List<?> keyforms && !keyforms.isEmpty()) {
                    warpForm = keyforms.get(0);
                }
            }
            if (warpForm != null) {
                final Object rawPositions = access.invoke("cubism.editor-model.warp-form.positions", warpForm);
                return rawPositions == null ? null : ops.floatArray(rawPositions, "Editor warp positions");
            }
            return null;
        }
        if (access.isInstance("cubism.editor-model.rotation-source.class", target)) {
            final Object rotForm = currentDeformerFormOrNull(access, target);
            if (rotForm != null) {
                final float ox = (float) ops.number(
                        access.invoke("cubism.editor-model.rotation-form.origin-x", rotForm),
                        "Editor rotation origin X");
                final float oy = (float) ops.number(
                        access.invoke("cubism.editor-model.rotation-form.origin-y", rotForm),
                        "Editor rotation origin Y");
                return new float[] {ox, oy};
            }
        }
        return null;
    }

    private Object currentArtMeshFormOrNull(final EditSessionOpsAccess access, final Object source) {
        final Object raw = access.invoke("cubism.editor-model.model.all-art-meshes", access.model());
        if (!(raw instanceof List<?> instances)) {
            return null;
        }
        for (final Object instance : instances) {
            if (access.invoke("cubism.editor-model.art-mesh.source", instance) == source) {
                return access.invoke("cubism.editor-model.art-mesh.current-keyform", instance);
            }
        }
        return null;
    }

    private Object currentDeformerFormOrNull(final EditSessionOpsAccess access, final Object source) {
        final Object raw = access.invoke("cubism.editor-model.model.all-deformers", access.model());
        if (!(raw instanceof List<?> instances)) {
            return null;
        }
        for (final Object instance : instances) {
            if (access.invoke("cubism.editor-model.deformer.source", instance) == source) {
                return access.invoke("cubism.editor-model.deformer.current-keyform", instance);
            }
        }
        return null;
    }

    private WarpDivisionResampler.HostBridge warpHostBridge(final EditSessionOpsAccess access) {
        return new WarpDivisionResampler.HostBridge() {
            @Override
            public List<?> warpSourceKeyforms(final Object source) {
                final Object raw = access.invoke("cubism.editor-model.warp-source.keyforms", source);
                return raw instanceof List<?> list ? list : List.of();
            }

            @Override
            public List<?> sourceExtensions(final Object source) {
                final Object raw =
                        access.invoke("cubism.editor-model.parameter-controllable-source.extensions", source);
                return raw instanceof List<?> list ? list : List.of();
            }

            @Override
            public boolean isExtendedInterpolationExtension(final Object extension) {
                return access.isInstance("cubism.editor-model.extended-interpolation.class", extension);
            }

            @Override
            public boolean isExtendedInterpolationEnabled(final Object extension) {
                return ops.flag(
                        access.invoke("cubism.editor-model.extended-interpolation.enabled", extension),
                        "Editor extended interpolation enabled flag");
            }

            @Override
            public List<?> extendedNormalKeyforms(final Object extension) {
                final Object raw = access.invoke("cubism.editor-model.extended-interpolation.forms", extension);
                return raw instanceof List<?> list ? list : List.of();
            }

            @Override
            public List<?> extendedMorphKeyforms(final Object extension) {
                final Object raw = access.invoke("cubism.editor-model.extended-interpolation.morph-forms", extension);
                return raw instanceof List<?> list ? list : List.of();
            }

            @Override
            public float[] warpFormPositions(final Object form) {
                return ops.floatArray(
                        access.invoke("cubism.editor-model.warp-form.positions", form), "Editor warp positions");
            }

            @Override
            public void setWarpFormPositions(final Object form, final float[] positions) {
                access.invoke("cubism.editor-model.warp-form.set-positions", form, positions);
            }

            @Override
            public void markFormUpdated(final Object form) {
                access.invoke("cubism.editor-model.form.set-updated", form);
            }

            @Override
            public void markDeformerSourceUpdated(final Object source) {
                access.invoke("cubism.editor-model.deformer-source.set-updated-flag", source);
            }

            @Override
            public void clearSubSelection() {
                final Object selector =
                        access.invoke("cubism.editor-model.modeling-document.selector", access.document());
                if (selector != null) {
                    access.invoke("cubism.editor-model.selector.clear-sub-selection", selector);
                }
            }
        };
    }
}
