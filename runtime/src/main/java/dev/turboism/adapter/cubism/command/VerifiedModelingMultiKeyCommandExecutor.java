package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyForArtPathRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Package-private collaborator for {@link VerifiedModelingKeyformCommandExecutor} handling
 * {@code EDIT_MULTIKEY} and {@code EDIT_MULTIKEY_FOR_ARTPATH}.
 */
final class VerifiedModelingMultiKeyCommandExecutor {

    private static final float KEY_VALUE_EPSILON = 1e-4f;
    private static final int DRAW_ORDER_MIN = 0;
    private static final int DRAW_ORDER_MAX = 1000;

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver modelingCommandResolver;

    VerifiedModelingMultiKeyCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver modelingCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.modelingCommandResolver = modelingCommandResolver;
    }

    EditorCommandResult editMultiKey(final EditorEditMultiKeyRequest request) {
        final String commandId = request.commandId();
        final String undoLabel = "Edit MultiKey";
        support.requireCommonModelingSelectors(
                modelingCommandResolver,
                Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                Aliases.MODELING_EDIT_MODE_END_EDIT,
                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                Aliases.MODELING_PARAMETER_ID,
                Aliases.MODELING_PARAMETER_GUID,
                Aliases.MODELING_PARAMETER_IS_NORMAL,
                Aliases.MODELING_PARAMETER_IS_MORPH_TARGET,
                Aliases.MODELING_ID_STRING,
                Aliases.MODELING_ART_MESH_SOURCE_CLASS,
                Aliases.MODELING_ART_PATH_SOURCE_CLASS,
                Aliases.MODELING_WARP_DEFORMER_SOURCE_CLASS,
                Aliases.MODELING_ROTATION_DEFORMER_SOURCE_CLASS,
                Aliases.MODELING_PART_SOURCE_CLASS,
                Aliases.MODELING_CONTROLLABLE_KEYFORMS,
                Aliases.MODELING_CONTROLLABLE_KEYFORM,
                Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID,
                Aliases.MODELING_CONTROLLABLE_MORPH_TARGET_SET,
                Aliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID,
                Aliases.MODELING_KEYFORM_GRID_FIND_KEYFORM,
                Aliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY,
                Aliases.MODELING_KEYFORM_ON_GRID_FORM_GUID,
                Aliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS,
                Aliases.MODELING_KEY_ON_PARAMETER_GUID,
                Aliases.MODELING_KEY_ON_PARAMETER_VALUE,
                Aliases.MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER,
                Aliases.MODELING_MORPH_TARGET_KEY_VALUE,
                Aliases.MODELING_MORPH_TARGET_KEYFORM_GUID,
                Aliases.MODELING_MORPH_TARGET_UTILS_INSTANCE,
                Aliases.MODELING_MORPH_TARGET_UTILS_ACTIVE_LIST,
                Aliases.MODELING_MODEL_PARAMETER_SET,
                Aliases.MODELING_DRAWABLE_FORM_CLASS,
                Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY,
                Aliases.MODELING_DRAWABLE_FORM_SET_OPACITY,
                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER,
                Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER,
                Aliases.MODELING_DRAWABLE_FORM_GET_MULTIPLY_COLOR,
                Aliases.MODELING_DRAWABLE_FORM_GET_SCREEN_COLOR,
                Aliases.MODELING_DEFORMER_FORM_CLASS,
                Aliases.MODELING_DEFORMER_FORM_GET_OPACITY,
                Aliases.MODELING_DEFORMER_FORM_SET_OPACITY,
                Aliases.MODELING_DEFORMER_FORM_GET_MULTIPLY_COLOR,
                Aliases.MODELING_DEFORMER_FORM_GET_SCREEN_COLOR,
                Aliases.MODELING_PART_FORM_CLASS,
                Aliases.MODELING_FLOAT_COLOR_GET_R,
                Aliases.MODELING_FLOAT_COLOR_GET_G,
                Aliases.MODELING_FLOAT_COLOR_GET_B,
                Aliases.MODELING_FLOAT_COLOR_SET_R,
                Aliases.MODELING_FLOAT_COLOR_SET_G,
                Aliases.MODELING_FLOAT_COLOR_SET_B,
                Aliases.MODELING_FLOAT_COLOR_SET_A,
                Aliases.MODELING_FLOAT_COLOR_CLAMP);
        support.requireSimpleUndoSelectors();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final boolean offscreenPartSupported =
                modelingCommandResolver.hasAlias(Aliases.MODELING_PART_SOURCE_USE_OFFSCREEN)
                        && modelingCommandResolver.hasAlias(Aliases.MODELING_PART_FORM_GET_OPACITY)
                        && modelingCommandResolver.hasAlias(Aliases.MODELING_PART_FORM_SET_OPACITY)
                        && modelingCommandResolver.hasAlias(Aliases.MODELING_PART_FORM_GET_DRAW_ORDER)
                        && modelingCommandResolver.hasAlias(Aliases.MODELING_PART_FORM_SET_DRAW_ORDER)
                        && modelingCommandResolver.hasAlias(Aliases.MODELING_PART_FORM_GET_MULTIPLY_COLOR)
                        && modelingCommandResolver.hasAlias(Aliases.MODELING_PART_FORM_GET_SCREEN_COLOR);

        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        final List<Object> targets = new ArrayList<>(selected.size());
        final Map<Object, List<Float>> normalFilterByGuid;
        final Map<Object, List<Float>> morphFilterByGuid;
        try (VerifiedCallSiteBundle preBundle = new VerifiedCallSiteBundle(modelingCommandResolver)) {
            for (Object obj : selected) {
                if (isSupportedMultiKeyTarget(preBundle, obj, offscreenPartSupported)) {
                    targets.add(obj);
                }
            }
            if (targets.isEmpty()) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }

            normalFilterByGuid =
                    resolveParameterFilters(preBundle, context.modelSource(), request.normalParameterKeys(), true);
            if (normalFilterByGuid == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
            morphFilterByGuid =
                    resolveParameterFilters(preBundle, context.modelSource(), request.blendShapeParameterKeys(), false);
            if (morphFilterByGuid == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
        }

        return support.executeModelingEditTransaction(
                modelingCommandResolver, context, targets, commandId, undoLabel, (ctx, filteredTargets, groupUndo) -> {
                    try (VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(modelingCommandResolver)) {
                        final VerifiedClassCheck drawableFormClass =
                                bundle.bindClass(Aliases.MODELING_DRAWABLE_FORM_CLASS);
                        final VerifiedClassCheck deformerFormClass =
                                bundle.bindClass(Aliases.MODELING_DEFORMER_FORM_CLASS);
                        final VerifiedClassCheck partFormClass = bundle.bindClass(Aliases.MODELING_PART_FORM_CLASS);
                        final boolean hasFilter = !normalFilterByGuid.isEmpty() || !morphFilterByGuid.isEmpty();
                        final Object currentParamSet = (!hasFilter
                                        && request.unfilteredKeyScope()
                                                == EditorEditMultiKeyRequest.UnfilteredKeyScope.CURRENT_KEYFORM
                                        && ctx.model() != null)
                                ? bundle.bind(Aliases.MODELING_MODEL_PARAMETER_SET)
                                        .invoke(ctx.model())
                                : null;

                        int updatedForms = 0;
                        for (Object obj : filteredTargets) {
                            final List<Object> targetForms = resolveMultiKeyTargetForms(
                                    bundle,
                                    obj,
                                    normalFilterByGuid,
                                    morphFilterByGuid,
                                    request.unfilteredKeyScope(),
                                    currentParamSet);
                            for (Object form : targetForms) {
                                if (form == null) {
                                    continue;
                                }
                                final MultiKeyFormKind formKind;
                                if (drawableFormClass.isInstance(form)) {
                                    formKind = MultiKeyFormKind.DRAWABLE;
                                } else if (deformerFormClass.isInstance(form)) {
                                    formKind = MultiKeyFormKind.DEFORMER;
                                } else if (offscreenPartSupported && partFormClass.isInstance(form)) {
                                    formKind = MultiKeyFormKind.OFFSCREEN_PART;
                                } else {
                                    continue;
                                }
                                final boolean canEditDrawOrder = formKind != MultiKeyFormKind.DEFORMER;
                                final boolean willMutate = request.opacity().isPresent()
                                        || (request.drawOrder().isPresent() && canEditDrawOrder)
                                        || request.multiplyColor().isPresent()
                                        || request.screenColor().isPresent();
                                if (!willMutate) {
                                    continue;
                                }
                                support.admitSimpleUndo(groupUndo, undoLabel, form);
                                if (request.opacity().isPresent()) {
                                    applyMultiKeyOpacity(
                                            bundle,
                                            form,
                                            formKind,
                                            request.opacity().get(),
                                            request.opacityMode());
                                }
                                if (request.drawOrder().isPresent() && canEditDrawOrder) {
                                    applyMultiKeyDrawOrder(
                                            bundle,
                                            form,
                                            formKind,
                                            request.drawOrder().get(),
                                            request.drawOrderMode());
                                }
                                if (request.multiplyColor().isPresent()) {
                                    applyMultiKeyColor(
                                            bundle,
                                            form,
                                            formKind,
                                            true,
                                            request.multiplyColor().get(),
                                            request.multiplyColorMode());
                                }
                                if (request.screenColor().isPresent()) {
                                    applyMultiKeyColor(
                                            bundle,
                                            form,
                                            formKind,
                                            false,
                                            request.screenColor().get(),
                                            request.screenColorMode());
                                }
                                updatedForms++;
                            }
                        }
                        return updatedForms > 0;
                    }
                });
    }

    EditorCommandResult editMultiKeyForArtPath(final EditorEditMultiKeyForArtPathRequest request) {
        final String commandId = request.commandId();
        final String undoLabel = "Edit MultiKey For ArtPath";
        support.requireCommonModelingSelectors(
                modelingCommandResolver,
                Aliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                Aliases.MODELING_EDIT_MODE_END_EDIT,
                Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                Aliases.MODELING_PARAMETER_ID,
                Aliases.MODELING_PARAMETER_GUID,
                Aliases.MODELING_PARAMETER_IS_NORMAL,
                Aliases.MODELING_PARAMETER_IS_MORPH_TARGET,
                Aliases.MODELING_ID_STRING,
                Aliases.MODELING_ART_PATH_SOURCE_CLASS,
                Aliases.MODELING_ART_MESH_SOURCE_CLASS,
                Aliases.MODELING_CONTROLLABLE_GUID,
                Aliases.MODELING_CONTROLLABLE_GET_HANDLER,
                Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID,
                Aliases.MODELING_CONTROLLABLE_KEYFORM,
                Aliases.MODELING_CONTROLLABLE_MORPH_TARGET_SET,
                Aliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_GRID_EDIT,
                Aliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_MORPH_EDIT,
                Aliases.MODELING_CONTROLLABLE_HANDLER_CHANGE_TARGET_DEFORMER,
                Aliases.MODELING_DEFORMER_GUID_COMPANION,
                Aliases.MODELING_DEFORMER_GUID_ROOT,
                Aliases.MODELING_DRAWABLE_SOURCE_TARGET_DEFORMER_GUID,
                Aliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID,
                Aliases.MODELING_KEYFORM_GRID_ADD_KEY,
                Aliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY,
                Aliases.MODELING_KEYFORM_ON_GRID_FORM_GUID,
                Aliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS,
                Aliases.MODELING_KEY_ON_PARAMETER_GUID,
                Aliases.MODELING_KEY_ON_PARAMETER_VALUE,
                Aliases.MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER,
                Aliases.MODELING_MORPH_TARGET_KEY_VALUE,
                Aliases.MODELING_MORPH_TARGET_KEYFORM_GUID,
                Aliases.MODELING_MORPH_TARGET_UTILS_INSTANCE,
                Aliases.MODELING_MORPH_TARGET_UTILS_ADD_KEY,
                Aliases.MODELING_ART_MESH_SOURCE_INDICES,
                Aliases.MODELING_MODEL_GET_ART_MESH,
                Aliases.MODELING_MODEL_GET_ART_PATH,
                Aliases.MODELING_MODEL_PARAMETER_SET,
                Aliases.MODELING_PARAMETER_SET_DEEP_COPY,
                Aliases.MODELING_PARAMETER_SET_SET_DEFAULT_VALUES,
                Aliases.MODELING_PARAMETER_SET_SET_VALUE,
                Aliases.MODELING_PARAMETER_SET_SET_VALUES_BY_ID,
                Aliases.MODELING_ART_MESH_ALL_POINT_REF_EX,
                Aliases.MODELING_MESH_POINT_REF_EX_POS,
                Aliases.MODELING_ART_PATH_ALL_POINT_REF_EX,
                Aliases.MODELING_ART_PATH_POINT_REF_EX_POS,
                Aliases.MODELING_ART_PATH_SOURCE_SELECTION,
                Aliases.MODELING_CONTROLLABLE_SELECTION_POINT_SELECTOR,
                Aliases.MODELING_POINT_SELECTOR_SELECTED_POINTS,
                Aliases.MODELING_ART_PATH_FORM_ALL_POINT_REF,
                Aliases.MODELING_ART_PATH_POINT_REF_SOURCE_POINT,
                Aliases.MODELING_ART_PATH_POINT_CURVE_POSITION,
                Aliases.MODELING_SPLINE_CURVE_POINT_SET_POINT,
                Aliases.MODELING_GVECTOR2_GET_X,
                Aliases.MODELING_GVECTOR2_GET_Y,
                Aliases.MODELING_MESH_PROJECTOR_CTOR,
                Aliases.MODELING_MESH_PROJECTOR_TRANSFORM_POINTS,
                Aliases.MODELING_VIEW_UPDATER_INSTANCE,
                Aliases.MODELING_VIEW_UPDATER_UPDATE_MODEL,
                Aliases.MODELING_MODEL_UPDATE_CONTEXT_CTOR);
        support.requireResolvable(Aliases.CANVAS_GROUP_ADD);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (context.model() == null || support.isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }

        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        final List<Object> artPaths = new ArrayList<>();
        final List<Object> refMeshes = new ArrayList<>();
        final Map<Object, List<Float>> normalFilterByGuid;
        final Map<Object, List<Float>> morphFilterByGuid;
        try (VerifiedCallSiteBundle preBundle = new VerifiedCallSiteBundle(modelingCommandResolver)) {
            final VerifiedClassCheck artPathClass = preBundle.bindClass(Aliases.MODELING_ART_PATH_SOURCE_CLASS);
            final VerifiedClassCheck artMeshClass = preBundle.bindClass(Aliases.MODELING_ART_MESH_SOURCE_CLASS);
            for (Object obj : selected) {
                if (obj == null) {
                    continue;
                }
                if (artPathClass.isInstance(obj)) {
                    artPaths.add(obj);
                } else if (artMeshClass.isInstance(obj)) {
                    refMeshes.add(obj);
                }
            }
            if (artPaths.isEmpty() || refMeshes.isEmpty()) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }

            normalFilterByGuid =
                    resolveParameterFilters(preBundle, context.modelSource(), request.normalParameterKeys(), true);
            if (normalFilterByGuid == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
            morphFilterByGuid =
                    resolveParameterFilters(preBundle, context.modelSource(), request.blendShapeParameterKeys(), false);
            if (morphFilterByGuid == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
        }

        return support.executeModelingEditTransaction(
                modelingCommandResolver, context, artPaths, commandId, undoLabel, (ctx, targetArtPaths, groupUndo) -> {
                    if (groupUndo == null) {
                        throw new IllegalStateException("Active GroupUndo is required before ArtPath multi-key edit");
                    }
                    try (VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(modelingCommandResolver);
                            VerifiedCallSiteBundle supportBundle = new VerifiedCallSiteBundle(support.resolver())) {
                        final VerifiedMethodCallSite canvasGroupAdd = supportBundle.bind(Aliases.CANVAS_GROUP_ADD);
                        final VerifiedMethodCallSite getHandler =
                                bundle.bind(Aliases.MODELING_CONTROLLABLE_GET_HANDLER);
                        final VerifiedMethodCallSite createGridUndo =
                                bundle.bind(Aliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_GRID_EDIT);
                        final VerifiedMethodCallSite createMorphUndo =
                                bundle.bind(Aliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_MORPH_EDIT);
                        final VerifiedMethodCallSite changeTargetDeformer =
                                bundle.bind(Aliases.MODELING_CONTROLLABLE_HANDLER_CHANGE_TARGET_DEFORMER);
                        final VerifiedMethodCallSite getTargetDeformerGuid =
                                bundle.bind(Aliases.MODELING_DRAWABLE_SOURCE_TARGET_DEFORMER_GUID);
                        final Object deformerCompanion = bundle.bindStaticField(
                                        Aliases.MODELING_DEFORMER_GUID_COMPANION)
                                .readStatic();
                        final Object rootDeformerGuid =
                                bundle.bind(Aliases.MODELING_DEFORMER_GUID_ROOT).invoke(deformerCompanion);

                        final Object paramSet = bundle.bind(Aliases.MODELING_MODEL_PARAMETER_SET)
                                .invoke(ctx.model());
                        final Object savedParamSet = bundle.bind(Aliases.MODELING_PARAMETER_SET_DEEP_COPY)
                                .invoke(paramSet, (Object) null);
                        final VerifiedMethodCallSite setDefaultValues =
                                bundle.bind(Aliases.MODELING_PARAMETER_SET_SET_DEFAULT_VALUES);
                        final VerifiedMethodCallSite setParamValue =
                                bundle.bind(Aliases.MODELING_PARAMETER_SET_SET_VALUE);
                        final VerifiedMethodCallSite setValuesById =
                                bundle.bind(Aliases.MODELING_PARAMETER_SET_SET_VALUES_BY_ID);

                        final List<Object> originalDeformerGuids = new ArrayList<>(targetArtPaths.size());
                        for (Object artPath : targetArtPaths) {
                            final Object handler = getHandler.invoke(artPath);
                            if (handler == null) {
                                throw new IllegalStateException(
                                        "Controllable handler is required for ArtPath multi-key projection");
                            }
                            final Object gridUndo = createGridUndo.invoke(handler, undoLabel);
                            if (gridUndo != null) {
                                canvasGroupAdd.invoke(groupUndo, gridUndo);
                            }
                            final Object morphUndo = createMorphUndo.invoke(handler, undoLabel);
                            if (morphUndo != null) {
                                canvasGroupAdd.invoke(groupUndo, morphUndo);
                            }
                            final Object origDeformerGuid = getTargetDeformerGuid.invoke(artPath);
                            originalDeformerGuids.add(origDeformerGuid);
                            final Object detachUndo =
                                    changeTargetDeformer.invoke(handler, ctx.model(), rootDeformerGuid, false);
                            if (detachUndo != null) {
                                canvasGroupAdd.invoke(groupUndo, detachUndo);
                            }
                        }

                        try {
                            if (request.addMissingKeys()) {
                                addMissingArtPathKeys(
                                        bundle,
                                        ctx.model(),
                                        targetArtPaths,
                                        normalFilterByGuid,
                                        morphFilterByGuid,
                                        groupUndo);
                            }

                            setValuesById.invoke(paramSet, savedParamSet);
                            invokeViewUpdater(bundle, ctx.model());

                            final int[] combinedIndices = buildCombinedMeshIndices(bundle, refMeshes);
                            if (combinedIndices.length == 0) {
                                return false;
                            }
                            final float[] baseVerts = collectReferenceMeshVertices(bundle, ctx.model(), refMeshes);
                            if (baseVerts.length == 0) {
                                return false;
                            }

                            final List<List<Object>> initialPointsPerArtPath = new ArrayList<>(targetArtPaths.size());
                            final List<Set<Object>> selectedPointsPerArtPath = new ArrayList<>(targetArtPaths.size());
                            for (Object artPath : targetArtPaths) {
                                initialPointsPerArtPath.add(collectArtPathInitialPoints(bundle, ctx.model(), artPath));
                                selectedPointsPerArtPath.add(
                                        request.projectSelectedControlPointsOnly()
                                                ? collectSelectedArtPathPoints(bundle, artPath)
                                                : Set.of());
                            }

                            final VerifiedMethodCallSite getKeyform =
                                    bundle.bind(Aliases.MODELING_CONTROLLABLE_KEYFORM);
                            final VerifiedMethodCallSite getAllPointRef =
                                    bundle.bind(Aliases.MODELING_ART_PATH_FORM_ALL_POINT_REF);
                            final VerifiedMethodCallSite getSourcePoint =
                                    bundle.bind(Aliases.MODELING_ART_PATH_POINT_REF_SOURCE_POINT);
                            final VerifiedMethodCallSite getCurvePosition =
                                    bundle.bind(Aliases.MODELING_ART_PATH_POINT_CURVE_POSITION);
                            final VerifiedMethodCallSite setCurvePoint =
                                    bundle.bind(Aliases.MODELING_SPLINE_CURVE_POINT_SET_POINT);
                            final VerifiedMethodCallSite transformPoints =
                                    bundle.bindStatic(Aliases.MODELING_MESH_PROJECTOR_TRANSFORM_POINTS);

                            int projectedKeyforms = 0;
                            for (int artPathIdx = 0; artPathIdx < targetArtPaths.size(); artPathIdx++) {
                                final Object artPath = targetArtPaths.get(artPathIdx);
                                final List<Object> initialPoints = initialPointsPerArtPath.get(artPathIdx);
                                if (initialPoints.isEmpty()) {
                                    continue;
                                }
                                final Set<Object> selectedPoints = selectedPointsPerArtPath.get(artPathIdx);
                                final List<ArtPathTargetKeyform> targetKeyforms = resolveArtPathTargetKeyforms(
                                        bundle, artPath, normalFilterByGuid, morphFilterByGuid);
                                for (ArtPathTargetKeyform targetKeyform : targetKeyforms) {
                                    setDefaultValues.invoke(paramSet);
                                    for (Map.Entry<Object, Float> coord :
                                            targetKeyform.parameterValues().entrySet()) {
                                        setParamValue.invoke(paramSet, coord.getKey(), coord.getValue());
                                    }
                                    invokeViewUpdater(bundle, ctx.model());

                                    final float[] deformedVerts =
                                            collectReferenceMeshVertices(bundle, ctx.model(), refMeshes);
                                    if (deformedVerts.length != baseVerts.length) {
                                        throw new IllegalStateException("Reference mesh vertex count mismatch during"
                                                + " ArtPath projection: base="
                                                + baseVerts.length
                                                + " deformed="
                                                + deformedVerts.length);
                                    }
                                    final Object projector = bundle.bindConstructor(
                                                    Aliases.MODELING_MESH_PROJECTOR_CTOR)
                                            .construct(baseVerts, deformedVerts, combinedIndices, 2);
                                    final Object rawProjected =
                                            transformPoints.invokeStatic(projector, initialPoints, null, 2, null);
                                    if (!(rawProjected instanceof List<?> projectedPoints)) {
                                        throw new IllegalStateException(
                                                "ArtPath mesh projector returned non-list result");
                                    }
                                    final Object artPathForm = getKeyform.invoke(artPath, targetKeyform.formGuid());
                                    if (artPathForm == null) {
                                        continue;
                                    }
                                    final Object rawPointRefs = getAllPointRef.invoke(artPathForm);
                                    if (!(rawPointRefs instanceof List<?> pointRefs)) {
                                        continue;
                                    }
                                    final int count = Math.min(pointRefs.size(), projectedPoints.size());
                                    for (int i = 0; i < count; i++) {
                                        final Object pointRef = pointRefs.get(i);
                                        final Object projectedPoint = projectedPoints.get(i);
                                        if (pointRef == null || projectedPoint == null) {
                                            continue;
                                        }
                                        final Object sourcePoint = getSourcePoint.invoke(pointRef);
                                        if (sourcePoint == null) {
                                            continue;
                                        }
                                        if (!selectedPoints.isEmpty()
                                                && !selectedPoints.contains(pointRef)
                                                && !selectedPoints.contains(sourcePoint)) {
                                            continue;
                                        }
                                        final Object curvePos = getCurvePosition.invoke(sourcePoint);
                                        if (curvePos != null) {
                                            setCurvePoint.invoke(curvePos, projectedPoint);
                                        }
                                    }
                                    projectedKeyforms++;
                                }
                            }

                            for (int i = 0; i < targetArtPaths.size(); i++) {
                                final Object origDeformerGuid = originalDeformerGuids.get(i);
                                if (origDeformerGuid != null) {
                                    final Object handler = getHandler.invoke(targetArtPaths.get(i));
                                    final Object restoreUndo =
                                            changeTargetDeformer.invoke(handler, ctx.model(), origDeformerGuid, false);
                                    if (restoreUndo != null) {
                                        canvasGroupAdd.invoke(groupUndo, restoreUndo);
                                    }
                                }
                            }
                            return projectedKeyforms > 0;
                        } finally {
                            setValuesById.invoke(paramSet, savedParamSet);
                            invokeViewUpdater(bundle, ctx.model());
                        }
                    }
                });
    }

    private enum MultiKeyFormKind {
        DRAWABLE,
        DEFORMER,
        OFFSCREEN_PART
    }

    private record ArtPathTargetKeyform(Object formGuid, Map<Object, Float> parameterValues) {}

    private boolean isSupportedMultiKeyTarget(
            final VerifiedCallSiteBundle bundle, final Object obj, final boolean offscreenPartSupported) {
        if (obj == null) {
            return false;
        }
        if (bundle.bindClass(Aliases.MODELING_ART_MESH_SOURCE_CLASS).isInstance(obj)
                || bundle.bindClass(Aliases.MODELING_ART_PATH_SOURCE_CLASS).isInstance(obj)
                || bundle.bindClass(Aliases.MODELING_WARP_DEFORMER_SOURCE_CLASS).isInstance(obj)
                || bundle.bindClass(Aliases.MODELING_ROTATION_DEFORMER_SOURCE_CLASS)
                        .isInstance(obj)) {
            return true;
        }
        if (offscreenPartSupported
                && bundle.bindClass(Aliases.MODELING_PART_SOURCE_CLASS).isInstance(obj)) {
            return Boolean.TRUE.equals(
                    bundle.bind(Aliases.MODELING_PART_SOURCE_USE_OFFSCREEN).invoke(obj));
        }
        return false;
    }

    private Map<Object, List<Float>> resolveParameterFilters(
            final VerifiedCallSiteBundle bundle,
            final Object modelSource,
            final List<EditorEditMultiKeyRequest.ParameterKeySelection> selections,
            final boolean expectNormal) {
        if (selections.isEmpty()) {
            return Map.of();
        }
        final Object rawParams =
                bundle.bind(Aliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS).invoke(modelSource);
        if (!(rawParams instanceof List<?> availableParams)) {
            return null;
        }
        final VerifiedMethodCallSite parameterId = bundle.bind(Aliases.MODELING_PARAMETER_ID);
        final VerifiedMethodCallSite idString = bundle.bind(Aliases.MODELING_ID_STRING);
        final VerifiedMethodCallSite kindCheck = bundle.bind(
                expectNormal ? Aliases.MODELING_PARAMETER_IS_NORMAL : Aliases.MODELING_PARAMETER_IS_MORPH_TARGET);
        final VerifiedMethodCallSite parameterGuid = bundle.bind(Aliases.MODELING_PARAMETER_GUID);
        final Map<Object, List<Float>> resolved = new LinkedHashMap<>();
        for (EditorEditMultiKeyRequest.ParameterKeySelection selection : selections) {
            Object found = null;
            for (Object param : availableParams) {
                if (param == null) {
                    continue;
                }
                final Object idObj = parameterId.invoke(param);
                if (idObj != null && selection.parameterId().equals(idString.invoke(idObj))) {
                    found = param;
                    break;
                }
            }
            if (found == null) {
                return null;
            }
            if (!Boolean.TRUE.equals(kindCheck.invoke(found))) {
                return null;
            }
            final Object guid = parameterGuid.invoke(found);
            if (guid == null) {
                return null;
            }
            resolved.put(guid, selection.keyValues());
        }
        return resolved;
    }

    private List<Object> resolveMultiKeyTargetForms(
            final VerifiedCallSiteBundle bundle,
            final Object obj,
            final Map<Object, List<Float>> normalFilterByGuid,
            final Map<Object, List<Float>> morphFilterByGuid,
            final EditorEditMultiKeyRequest.UnfilteredKeyScope unfilteredKeyScope,
            final Object currentParamSet) {
        final boolean hasNormal = !normalFilterByGuid.isEmpty();
        final boolean hasMorph = !morphFilterByGuid.isEmpty();
        if (!hasNormal && !hasMorph) {
            if (unfilteredKeyScope == EditorEditMultiKeyRequest.UnfilteredKeyScope.ALL_KEYFORMS) {
                final Object rawForms =
                        bundle.bind(Aliases.MODELING_CONTROLLABLE_KEYFORMS).invoke(obj);
                if (!(rawForms instanceof List<?> forms)) {
                    return List.of();
                }
                final List<Object> result = new ArrayList<>(forms.size());
                for (Object form : forms) {
                    if (form != null) {
                        result.add(form);
                    }
                }
                return result;
            }
            final List<Object> guids = new ArrayList<>();
            if (currentParamSet != null) {
                final Object grid =
                        bundle.bind(Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID).invoke(obj);
                if (grid != null) {
                    final Object onGrid = bundle.bind(Aliases.MODELING_KEYFORM_GRID_FIND_KEYFORM)
                            .invoke(grid, currentParamSet);
                    if (onGrid != null) {
                        final Object formGuid = bundle.bind(Aliases.MODELING_KEYFORM_ON_GRID_FORM_GUID)
                                .invoke(onGrid);
                        if (formGuid != null) {
                            guids.add(formGuid);
                        }
                    }
                }
                final Object morphUtils = bundle.bindStaticField(Aliases.MODELING_MORPH_TARGET_UTILS_INSTANCE)
                        .readStatic();
                final Object rawActiveMorphs = bundle.bind(Aliases.MODELING_MORPH_TARGET_UTILS_ACTIVE_LIST)
                        .invoke(morphUtils, obj, currentParamSet);
                if (rawActiveMorphs instanceof List<?> activeMorphs) {
                    final VerifiedMethodCallSite getMtGuid = bundle.bind(Aliases.MODELING_MORPH_TARGET_KEYFORM_GUID);
                    for (Object mt : activeMorphs) {
                        if (mt != null) {
                            final Object formGuid = getMtGuid.invoke(mt);
                            if (formGuid != null && !guids.contains(formGuid)) {
                                guids.add(formGuid);
                            }
                        }
                    }
                }
            }
            return resolveFormsByGuids(bundle, obj, guids);
        }

        final List<Object> matchedGuids = new ArrayList<>();
        if (hasNormal) {
            final List<ArtPathTargetKeyform> normalMatches = matchNormalGridKeyforms(bundle, obj, normalFilterByGuid);
            for (ArtPathTargetKeyform match : normalMatches) {
                if (!matchedGuids.contains(match.formGuid())) {
                    matchedGuids.add(match.formGuid());
                }
            }
        }
        if (hasMorph) {
            final List<ArtPathTargetKeyform> morphMatches = matchMorphTargetKeyforms(bundle, obj, morphFilterByGuid);
            for (ArtPathTargetKeyform match : morphMatches) {
                if (!matchedGuids.contains(match.formGuid())) {
                    matchedGuids.add(match.formGuid());
                }
            }
        }
        return resolveFormsByGuids(bundle, obj, matchedGuids);
    }

    private static List<Object> resolveFormsByGuids(
            final VerifiedCallSiteBundle bundle, final Object obj, final List<Object> guids) {
        if (guids.isEmpty()) {
            return List.of();
        }
        final VerifiedMethodCallSite getKeyform = bundle.bind(Aliases.MODELING_CONTROLLABLE_KEYFORM);
        final List<Object> forms = new ArrayList<>(guids.size());
        for (Object guid : guids) {
            final Object form = getKeyform.invoke(obj, guid);
            if (form != null) {
                forms.add(form);
            }
        }
        return forms;
    }

    private static List<ArtPathTargetKeyform> matchNormalGridKeyforms(
            final VerifiedCallSiteBundle bundle, final Object obj, final Map<Object, List<Float>> normalFilterByGuid) {
        if (normalFilterByGuid.isEmpty()) {
            return List.of();
        }
        final Object grid =
                bundle.bind(Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID).invoke(obj);
        if (grid == null) {
            return List.of();
        }
        final Object rawEntries =
                bundle.bind(Aliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID).invoke(grid);
        if (!(rawEntries instanceof List<?> entries) || entries.isEmpty()) {
            return List.of();
        }
        final VerifiedMethodCallSite getAccessKey = bundle.bind(Aliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY);
        final VerifiedMethodCallSite getFormGuid = bundle.bind(Aliases.MODELING_KEYFORM_ON_GRID_FORM_GUID);
        final VerifiedMethodCallSite getKeys = bundle.bind(Aliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS);
        final VerifiedMethodCallSite getKeyGuid = bundle.bind(Aliases.MODELING_KEY_ON_PARAMETER_GUID);
        final VerifiedMethodCallSite getKeyValue = bundle.bind(Aliases.MODELING_KEY_ON_PARAMETER_VALUE);

        final List<ArtPathTargetKeyform> matches = new ArrayList<>();
        for (Object entry : entries) {
            if (entry == null) {
                continue;
            }
            final Object accessKey = getAccessKey.invoke(entry);
            final Object formGuid = getFormGuid.invoke(entry);
            if (accessKey == null || formGuid == null) {
                continue;
            }
            final Object rawKeys = getKeys.invoke(accessKey);
            if (!(rawKeys instanceof List<?> keys) || keys.isEmpty()) {
                continue;
            }
            boolean allMatched = true;
            final Map<Object, Float> coords = new LinkedHashMap<>();
            for (Object key : keys) {
                if (key == null) {
                    continue;
                }
                final Object kGuid = getKeyGuid.invoke(key);
                final float kVal = (Float) getKeyValue.invoke(key);
                final List<Float> allowed = normalFilterByGuid.get(kGuid);
                if (allowed == null || !matchesAnyKeyValue(allowed, kVal)) {
                    allMatched = false;
                    break;
                }
                coords.put(kGuid, kVal);
            }
            if (allMatched && !coords.isEmpty()) {
                matches.add(new ArtPathTargetKeyform(formGuid, coords));
            }
        }
        return matches;
    }

    private static List<ArtPathTargetKeyform> matchMorphTargetKeyforms(
            final VerifiedCallSiteBundle bundle, final Object obj, final Map<Object, List<Float>> morphFilterByGuid) {
        if (morphFilterByGuid.isEmpty()) {
            return List.of();
        }
        final Object morphSet =
                bundle.bind(Aliases.MODELING_CONTROLLABLE_MORPH_TARGET_SET).invoke(obj);
        if (morphSet == null) {
            return List.of();
        }
        final VerifiedMethodCallSite listForParam = bundle.bind(Aliases.MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER);
        final VerifiedMethodCallSite getKeyValue = bundle.bind(Aliases.MODELING_MORPH_TARGET_KEY_VALUE);
        final VerifiedMethodCallSite getFormGuid = bundle.bind(Aliases.MODELING_MORPH_TARGET_KEYFORM_GUID);

        final List<ArtPathTargetKeyform> matches = new ArrayList<>();
        for (Map.Entry<Object, List<Float>> entry : morphFilterByGuid.entrySet()) {
            final Object paramGuid = entry.getKey();
            final List<Float> allowedValues = entry.getValue();
            final Object rawMorphs = listForParam.invoke(morphSet, paramGuid);
            if (!(rawMorphs instanceof List<?> morphs)) {
                continue;
            }
            for (Object mt : morphs) {
                if (mt == null) {
                    continue;
                }
                final Float boxedKeyVal = (Float) getKeyValue.invoke(mt);
                if (boxedKeyVal == null) {
                    continue;
                }
                final float keyVal = boxedKeyVal;
                if (matchesAnyKeyValue(allowedValues, keyVal)) {
                    final Object formGuid = getFormGuid.invoke(mt);
                    if (formGuid != null) {
                        matches.add(new ArtPathTargetKeyform(formGuid, Map.of(paramGuid, keyVal)));
                    }
                }
            }
        }
        return matches;
    }

    private static boolean matchesAnyKeyValue(final List<Float> allowedValues, final float candidate) {
        for (Float allowed : allowedValues) {
            if (allowed != null && Math.abs(allowed - candidate) <= KEY_VALUE_EPSILON) {
                return true;
            }
        }
        return false;
    }

    private static void applyMultiKeyOpacity(
            final VerifiedCallSiteBundle bundle,
            final Object form,
            final MultiKeyFormKind kind,
            final float value,
            final EditorEditMultiKeyRequest.MultiKeyValueMode mode) {
        final String getterAlias =
                switch (kind) {
                    case DRAWABLE -> Aliases.MODELING_DRAWABLE_FORM_GET_OPACITY;
                    case DEFORMER -> Aliases.MODELING_DEFORMER_FORM_GET_OPACITY;
                    case OFFSCREEN_PART -> Aliases.MODELING_PART_FORM_GET_OPACITY;
                };
        final String setterAlias =
                switch (kind) {
                    case DRAWABLE -> Aliases.MODELING_DRAWABLE_FORM_SET_OPACITY;
                    case DEFORMER -> Aliases.MODELING_DEFORMER_FORM_SET_OPACITY;
                    case OFFSCREEN_PART -> Aliases.MODELING_PART_FORM_SET_OPACITY;
                };
        final VerifiedMethodCallSite getter = bundle.bind(getterAlias);
        final VerifiedMethodCallSite setter = bundle.bind(setterAlias);
        final float targetOpacity = mode == EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE
                ? clampFloat(((Float) getter.invoke(form)) + value, 0.0f, 1.0f)
                : clampFloat(value, 0.0f, 1.0f);
        setter.invoke(form, targetOpacity);
        final float actualOpacity = (Float) getter.invoke(form);
        if (Math.abs(actualOpacity - targetOpacity) > KEY_VALUE_EPSILON) {
            throw new IllegalStateException(
                    "Opacity readback mismatch: expected=" + targetOpacity + " actual=" + actualOpacity);
        }
    }

    private static void applyMultiKeyDrawOrder(
            final VerifiedCallSiteBundle bundle,
            final Object form,
            final MultiKeyFormKind kind,
            final int value,
            final EditorEditMultiKeyRequest.MultiKeyValueMode mode) {
        final String getterAlias = kind == MultiKeyFormKind.OFFSCREEN_PART
                ? Aliases.MODELING_PART_FORM_GET_DRAW_ORDER
                : Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER;
        final String setterAlias = kind == MultiKeyFormKind.OFFSCREEN_PART
                ? Aliases.MODELING_PART_FORM_SET_DRAW_ORDER
                : Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER;
        final VerifiedMethodCallSite getter = bundle.bind(getterAlias);
        final VerifiedMethodCallSite setter = bundle.bind(setterAlias);
        final int targetOrder = mode == EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE
                ? Math.max(DRAW_ORDER_MIN, Math.min(DRAW_ORDER_MAX, ((Integer) getter.invoke(form)) + value))
                : Math.max(DRAW_ORDER_MIN, Math.min(DRAW_ORDER_MAX, value));
        setter.invoke(form, targetOrder);
        final int actualOrder = (Integer) getter.invoke(form);
        if (actualOrder != targetOrder) {
            throw new IllegalStateException(
                    "DrawOrder readback mismatch: expected=" + targetOrder + " actual=" + actualOrder);
        }
    }

    private static void applyMultiKeyColor(
            final VerifiedCallSiteBundle bundle,
            final Object form,
            final MultiKeyFormKind kind,
            final boolean isMultiply,
            final EditorEditMultiKeyRequest.MultiKeyColor target,
            final EditorEditMultiKeyRequest.MultiKeyColorBlendMode mode) {
        final String colorGetterAlias =
                switch (kind) {
                    case DRAWABLE ->
                        isMultiply
                                ? Aliases.MODELING_DRAWABLE_FORM_GET_MULTIPLY_COLOR
                                : Aliases.MODELING_DRAWABLE_FORM_GET_SCREEN_COLOR;
                    case DEFORMER ->
                        isMultiply
                                ? Aliases.MODELING_DEFORMER_FORM_GET_MULTIPLY_COLOR
                                : Aliases.MODELING_DEFORMER_FORM_GET_SCREEN_COLOR;
                    case OFFSCREEN_PART ->
                        isMultiply
                                ? Aliases.MODELING_PART_FORM_GET_MULTIPLY_COLOR
                                : Aliases.MODELING_PART_FORM_GET_SCREEN_COLOR;
                };
        final Object floatColor = bundle.bind(colorGetterAlias).invoke(form);
        if (floatColor == null) {
            throw new IllegalStateException("Keyform color object must not be null");
        }
        final VerifiedMethodCallSite getR = bundle.bind(Aliases.MODELING_FLOAT_COLOR_GET_R);
        final VerifiedMethodCallSite getG = bundle.bind(Aliases.MODELING_FLOAT_COLOR_GET_G);
        final VerifiedMethodCallSite getB = bundle.bind(Aliases.MODELING_FLOAT_COLOR_GET_B);
        final float curR = (Float) getR.invoke(floatColor);
        final float curG = (Float) getG.invoke(floatColor);
        final float curB = (Float) getB.invoke(floatColor);
        final float nextR = blendChannel(curR, target.red(), mode);
        final float nextG = blendChannel(curG, target.green(), mode);
        final float nextB = blendChannel(curB, target.blue(), mode);
        bundle.bind(Aliases.MODELING_FLOAT_COLOR_SET_R).invoke(floatColor, nextR);
        bundle.bind(Aliases.MODELING_FLOAT_COLOR_SET_G).invoke(floatColor, nextG);
        bundle.bind(Aliases.MODELING_FLOAT_COLOR_SET_B).invoke(floatColor, nextB);
        if (mode == EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE) {
            bundle.bind(Aliases.MODELING_FLOAT_COLOR_SET_A).invoke(floatColor, 1.0f);
        }
        bundle.bind(Aliases.MODELING_FLOAT_COLOR_CLAMP).invoke(floatColor);
        final float actualR = (Float) getR.invoke(floatColor);
        final float actualG = (Float) getG.invoke(floatColor);
        final float actualB = (Float) getB.invoke(floatColor);
        if (Math.abs(actualR - nextR) > KEY_VALUE_EPSILON
                || Math.abs(actualG - nextG) > KEY_VALUE_EPSILON
                || Math.abs(actualB - nextB) > KEY_VALUE_EPSILON) {
            throw new IllegalStateException("Color readback mismatch: expected=("
                    + nextR
                    + ","
                    + nextG
                    + ","
                    + nextB
                    + ") actual=("
                    + actualR
                    + ","
                    + actualG
                    + ","
                    + actualB
                    + ")");
        }
    }

    private static float blendChannel(
            final float cur, final float target, final EditorEditMultiKeyRequest.MultiKeyColorBlendMode mode) {
        return switch (mode) {
            case REPLACE -> clampFloat(target, 0.0f, 1.0f);
            case MULTIPLY -> clampFloat(cur * target, 0.0f, 1.0f);
            case SCREEN -> clampFloat(cur + target - cur * target, 0.0f, 1.0f);
        };
    }

    private static float clampFloat(final float value, final float min, final float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static void addMissingArtPathKeys(
            final VerifiedCallSiteBundle bundle,
            final Object model,
            final List<?> targetArtPaths,
            final Map<Object, List<Float>> normalFilterByGuid,
            final Map<Object, List<Float>> morphFilterByGuid,
            final Object groupUndo) {
        if (!normalFilterByGuid.isEmpty()) {
            final VerifiedMethodCallSite getGrid = bundle.bind(Aliases.MODELING_CONTROLLABLE_KEYFORM_GRID);
            final VerifiedMethodCallSite addKey = bundle.bind(Aliases.MODELING_KEYFORM_GRID_ADD_KEY);
            final VerifiedMethodCallSite getKeyformsOnGrid =
                    bundle.bind(Aliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID);
            final VerifiedMethodCallSite getAccessKey = bundle.bind(Aliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY);
            final VerifiedMethodCallSite getKeys = bundle.bind(Aliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS);
            final VerifiedMethodCallSite getKeyGuid = bundle.bind(Aliases.MODELING_KEY_ON_PARAMETER_GUID);
            final VerifiedMethodCallSite getKeyValue = bundle.bind(Aliases.MODELING_KEY_ON_PARAMETER_VALUE);
            for (Object artPath : targetArtPaths) {
                final Object grid = getGrid.invoke(artPath);
                if (grid == null) {
                    continue;
                }
                final Map<Object, List<Float>> existingByParam = new LinkedHashMap<>();
                final Object rawEntries = getKeyformsOnGrid.invoke(grid);
                if (rawEntries instanceof List<?> entries) {
                    for (Object entry : entries) {
                        if (entry == null) {
                            continue;
                        }
                        final Object accessKey = getAccessKey.invoke(entry);
                        if (accessKey == null) {
                            continue;
                        }
                        final Object rawKeys = getKeys.invoke(accessKey);
                        if (rawKeys instanceof List<?> keys) {
                            for (Object key : keys) {
                                if (key != null) {
                                    final Object kGuid = getKeyGuid.invoke(key);
                                    final float kVal = (Float) getKeyValue.invoke(key);
                                    existingByParam
                                            .computeIfAbsent(kGuid, ignored -> new ArrayList<>())
                                            .add(kVal);
                                }
                            }
                        }
                    }
                }
                for (Map.Entry<Object, List<Float>> req : normalFilterByGuid.entrySet()) {
                    final List<Float> existing = existingByParam.getOrDefault(req.getKey(), List.of());
                    for (Float val : req.getValue()) {
                        if (val != null && !matchesAnyKeyValue(existing, val)) {
                            addKey.invoke(grid, val, req.getKey());
                        }
                    }
                }
            }
        }
        if (!morphFilterByGuid.isEmpty()) {
            final Object morphUtils = bundle.bindStaticField(Aliases.MODELING_MORPH_TARGET_UTILS_INSTANCE)
                    .readStatic();
            final VerifiedMethodCallSite addMorphKey = bundle.bind(Aliases.MODELING_MORPH_TARGET_UTILS_ADD_KEY);
            final VerifiedMethodCallSite getMorphSet = bundle.bind(Aliases.MODELING_CONTROLLABLE_MORPH_TARGET_SET);
            final VerifiedMethodCallSite listForParam =
                    bundle.bind(Aliases.MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER);
            final VerifiedMethodCallSite getMtValue = bundle.bind(Aliases.MODELING_MORPH_TARGET_KEY_VALUE);
            for (Object artPath : targetArtPaths) {
                final Object morphSet = getMorphSet.invoke(artPath);
                for (Map.Entry<Object, List<Float>> req : morphFilterByGuid.entrySet()) {
                    final List<Float> existing = new ArrayList<>();
                    if (morphSet != null) {
                        final Object rawMorphs = listForParam.invoke(morphSet, req.getKey());
                        if (rawMorphs instanceof List<?> morphs) {
                            for (Object mt : morphs) {
                                if (mt != null) {
                                    final Float existingVal = (Float) getMtValue.invoke(mt);
                                    if (existingVal != null) {
                                        existing.add(existingVal);
                                    }
                                }
                            }
                        }
                    }
                    for (Float val : req.getValue()) {
                        if (val != null && !matchesAnyKeyValue(existing, val)) {
                            addMorphKey.invoke(morphUtils, model, artPath, val, req.getKey(), groupUndo);
                        }
                    }
                }
            }
        }
    }

    private static List<ArtPathTargetKeyform> resolveArtPathTargetKeyforms(
            final VerifiedCallSiteBundle bundle,
            final Object artPath,
            final Map<Object, List<Float>> normalFilterByGuid,
            final Map<Object, List<Float>> morphFilterByGuid) {
        final List<ArtPathTargetKeyform> result = new ArrayList<>();
        final Set<Object> seenGuids = new java.util.LinkedHashSet<>();
        for (ArtPathTargetKeyform m : matchNormalGridKeyforms(bundle, artPath, normalFilterByGuid)) {
            if (seenGuids.add(m.formGuid())) {
                result.add(m);
            }
        }
        for (ArtPathTargetKeyform m : matchMorphTargetKeyforms(bundle, artPath, morphFilterByGuid)) {
            if (seenGuids.add(m.formGuid())) {
                result.add(m);
            }
        }
        return result;
    }

    private void invokeViewUpdater(final VerifiedCallSiteBundle bundle, final Object model) {
        final Object updater =
                bundle.bindStaticField(Aliases.MODELING_VIEW_UPDATER_INSTANCE).readStatic();
        final Object updateCtx = bundle.bindConstructor(Aliases.MODELING_MODEL_UPDATE_CONTEXT_CTOR)
                .construct((Object) null);
        final String desc = modelingCommandResolver
                .verifiedSelector(Aliases.MODELING_VIEW_UPDATER_UPDATE_MODEL)
                .descriptor();
        final VerifiedMethodCallSite updateModel = bundle.bind(Aliases.MODELING_VIEW_UPDATER_UPDATE_MODEL);
        if (desc.endsWith("Z)V")) {
            updateModel.invoke(updater, model, updateCtx, null, null, null, false);
        } else {
            updateModel.invoke(updater, model, updateCtx, null, null, null);
        }
    }

    private static int[] buildCombinedMeshIndices(final VerifiedCallSiteBundle bundle, final List<Object> refMeshes) {
        final VerifiedMethodCallSite getIndices = bundle.bind(Aliases.MODELING_ART_MESH_SOURCE_INDICES);
        final List<Integer> combined = new ArrayList<>();
        int vertexOffset = 0;
        for (Object meshSource : refMeshes) {
            final Object rawIndices = getIndices.invoke(meshSource);
            if (!(rawIndices instanceof int[] meshIndices) || meshIndices.length == 0) {
                continue;
            }
            int maxIdx = -1;
            for (int idx : meshIndices) {
                combined.add(idx + vertexOffset);
                if (idx > maxIdx) {
                    maxIdx = idx;
                }
            }
            if (maxIdx >= 0) {
                vertexOffset += maxIdx + 1;
            }
        }
        final int[] out = new int[combined.size()];
        for (int i = 0; i < combined.size(); i++) {
            out[i] = combined.get(i);
        }
        return out;
    }

    private static float[] collectReferenceMeshVertices(
            final VerifiedCallSiteBundle bundle, final Object model, final List<Object> refMeshes) {
        final VerifiedMethodCallSite getGuid = bundle.bind(Aliases.MODELING_CONTROLLABLE_GUID);
        final VerifiedMethodCallSite getArtMesh = bundle.bind(Aliases.MODELING_MODEL_GET_ART_MESH);
        final VerifiedMethodCallSite getAllPoints = bundle.bind(Aliases.MODELING_ART_MESH_ALL_POINT_REF_EX);
        final VerifiedMethodCallSite getPointPos = bundle.bind(Aliases.MODELING_MESH_POINT_REF_EX_POS);
        final VerifiedMethodCallSite getX = bundle.bind(Aliases.MODELING_GVECTOR2_GET_X);
        final VerifiedMethodCallSite getY = bundle.bind(Aliases.MODELING_GVECTOR2_GET_Y);
        final List<Float> coords = new ArrayList<>();
        for (Object meshSource : refMeshes) {
            final Object guid = getGuid.invoke(meshSource);
            if (guid == null) {
                continue;
            }
            final Object artMesh = getArtMesh.invoke(model, guid);
            if (artMesh == null) {
                continue;
            }
            final Object rawPoints = getAllPoints.invoke(artMesh);
            if (!(rawPoints instanceof List<?> pointRefs)) {
                continue;
            }
            for (Object pointRef : pointRefs) {
                if (pointRef == null) {
                    continue;
                }
                final Object vec = getPointPos.invoke(pointRef);
                if (vec != null) {
                    coords.add((Float) getX.invoke(vec));
                    coords.add((Float) getY.invoke(vec));
                }
            }
        }
        final float[] out = new float[coords.size()];
        for (int i = 0; i < coords.size(); i++) {
            out[i] = coords.get(i);
        }
        return out;
    }

    private static List<Object> collectArtPathInitialPoints(
            final VerifiedCallSiteBundle bundle, final Object model, final Object artPathSource) {
        final Object guid = bundle.bind(Aliases.MODELING_CONTROLLABLE_GUID).invoke(artPathSource);
        if (guid == null) {
            return List.of();
        }
        final Object artPath = bundle.bind(Aliases.MODELING_MODEL_GET_ART_PATH).invoke(model, guid);
        if (artPath == null) {
            return List.of();
        }
        final Object rawPoints =
                bundle.bind(Aliases.MODELING_ART_PATH_ALL_POINT_REF_EX).invoke(artPath);
        if (!(rawPoints instanceof List<?> pointRefs) || pointRefs.isEmpty()) {
            return List.of();
        }
        final VerifiedMethodCallSite getPos = bundle.bind(Aliases.MODELING_ART_PATH_POINT_REF_EX_POS);
        final List<Object> positions = new ArrayList<>(pointRefs.size());
        for (Object pointRef : pointRefs) {
            if (pointRef != null) {
                final Object vec = getPos.invoke(pointRef);
                if (vec != null) {
                    positions.add(vec);
                }
            }
        }
        return positions;
    }

    private static Set<Object> collectSelectedArtPathPoints(
            final VerifiedCallSiteBundle bundle, final Object artPathSource) {
        final Object selection =
                bundle.bind(Aliases.MODELING_ART_PATH_SOURCE_SELECTION).invoke(artPathSource);
        if (selection == null) {
            return Set.of();
        }
        final Object pointSelector = bundle.bind(Aliases.MODELING_CONTROLLABLE_SELECTION_POINT_SELECTOR)
                .invoke(selection);
        if (pointSelector == null) {
            return Set.of();
        }
        final Object rawSelected =
                bundle.bind(Aliases.MODELING_POINT_SELECTOR_SELECTED_POINTS).invoke(pointSelector);
        if (!(rawSelected instanceof List<?> selected) || selected.isEmpty()) {
            return Set.of();
        }
        return new java.util.LinkedHashSet<>(selected);
    }
}
