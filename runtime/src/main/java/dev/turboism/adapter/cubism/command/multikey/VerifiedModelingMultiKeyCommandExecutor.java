package dev.turboism.adapter.cubism.command.multikey;

import dev.turboism.adapter.cubism.command.multikey.MultiKeyFormSupport.MultiKeyFormKind;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyForArtPathRequest;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Verified command executor handling {@code EDIT_MULTIKEY} and {@code EDIT_MULTIKEY_FOR_ARTPATH}.
 */
public final class VerifiedModelingMultiKeyCommandExecutor {

    private final MultiKeyCommandHost host;
    private final VerifiedMemberResolver modelingCommandResolver;

    /**
     * Creates a new multi-key command executor backed by the given host bridge and selector resolver.
     *
     * @param host host bridge for modeling context and transactional Undo execution
     * @param modelingCommandResolver verified modeling command selector resolver
     */
    public VerifiedModelingMultiKeyCommandExecutor(
            final MultiKeyCommandHost host, final VerifiedMemberResolver modelingCommandResolver) {
        this.host = Objects.requireNonNull(host, "host");
        this.modelingCommandResolver = modelingCommandResolver;
    }

    /**
     * Executes {@code EDIT_MULTIKEY} across all selected supported targets within a single Undo
     * transaction.
     *
     * @param request typed multi-key edit request
     * @return command execution result
     */
    public EditorCommandResult editMultiKey(final EditorEditMultiKeyRequest request) {
        final String commandId = request.commandId();
        final String undoLabel = "Edit MultiKey";
        host.requireCommonModelingSelectors(
                modelingCommandResolver,
                MultiKeyCommandAliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                MultiKeyCommandAliases.MODELING_EDIT_MODE_END_EDIT,
                MultiKeyCommandAliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                MultiKeyCommandAliases.MODELING_PARAMETER_ID,
                MultiKeyCommandAliases.MODELING_PARAMETER_GUID,
                MultiKeyCommandAliases.MODELING_PARAMETER_IS_NORMAL,
                MultiKeyCommandAliases.MODELING_PARAMETER_IS_MORPH_TARGET,
                MultiKeyCommandAliases.MODELING_ID_STRING,
                MultiKeyCommandAliases.MODELING_ART_MESH_SOURCE_CLASS,
                MultiKeyCommandAliases.MODELING_ART_PATH_SOURCE_CLASS,
                MultiKeyCommandAliases.MODELING_WARP_DEFORMER_SOURCE_CLASS,
                MultiKeyCommandAliases.MODELING_ROTATION_DEFORMER_SOURCE_CLASS,
                MultiKeyCommandAliases.MODELING_PART_SOURCE_CLASS,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_KEYFORMS,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_KEYFORM,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_KEYFORM_GRID,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_MORPH_TARGET_SET,
                MultiKeyCommandAliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID,
                MultiKeyCommandAliases.MODELING_KEYFORM_GRID_FIND_KEYFORM,
                MultiKeyCommandAliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY,
                MultiKeyCommandAliases.MODELING_KEYFORM_ON_GRID_FORM_GUID,
                MultiKeyCommandAliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS,
                MultiKeyCommandAliases.MODELING_KEY_ON_PARAMETER_GUID,
                MultiKeyCommandAliases.MODELING_KEY_ON_PARAMETER_VALUE,
                MultiKeyCommandAliases.MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER,
                MultiKeyCommandAliases.MODELING_MORPH_TARGET_KEY_VALUE,
                MultiKeyCommandAliases.MODELING_MORPH_TARGET_KEYFORM_GUID,
                MultiKeyCommandAliases.MODELING_MORPH_TARGET_UTILS_INSTANCE,
                MultiKeyCommandAliases.MODELING_MORPH_TARGET_UTILS_ACTIVE_LIST,
                MultiKeyCommandAliases.MODELING_MODEL_PARAMETER_SET,
                MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_CLASS,
                MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_GET_OPACITY,
                MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_SET_OPACITY,
                MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER,
                MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER,
                MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_GET_MULTIPLY_COLOR,
                MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_GET_SCREEN_COLOR,
                MultiKeyCommandAliases.MODELING_DEFORMER_FORM_CLASS,
                MultiKeyCommandAliases.MODELING_DEFORMER_FORM_GET_OPACITY,
                MultiKeyCommandAliases.MODELING_DEFORMER_FORM_SET_OPACITY,
                MultiKeyCommandAliases.MODELING_DEFORMER_FORM_GET_MULTIPLY_COLOR,
                MultiKeyCommandAliases.MODELING_DEFORMER_FORM_GET_SCREEN_COLOR,
                MultiKeyCommandAliases.MODELING_PART_FORM_CLASS,
                MultiKeyCommandAliases.MODELING_FLOAT_COLOR_GET_R,
                MultiKeyCommandAliases.MODELING_FLOAT_COLOR_GET_G,
                MultiKeyCommandAliases.MODELING_FLOAT_COLOR_GET_B,
                MultiKeyCommandAliases.MODELING_FLOAT_COLOR_SET_R,
                MultiKeyCommandAliases.MODELING_FLOAT_COLOR_SET_G,
                MultiKeyCommandAliases.MODELING_FLOAT_COLOR_SET_B,
                MultiKeyCommandAliases.MODELING_FLOAT_COLOR_SET_A,
                MultiKeyCommandAliases.MODELING_FLOAT_COLOR_CLAMP);
        host.requireSimpleUndoSelectors();
        final MultiKeyCommandHost.ModelingContext context = host.openModelingContext();
        if (host.isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final boolean offscreenPartSupported = modelingCommandResolver.hasAlias(
                        MultiKeyCommandAliases.MODELING_PART_SOURCE_USE_OFFSCREEN)
                && modelingCommandResolver.hasAlias(MultiKeyCommandAliases.MODELING_PART_FORM_GET_OPACITY)
                && modelingCommandResolver.hasAlias(MultiKeyCommandAliases.MODELING_PART_FORM_SET_OPACITY)
                && modelingCommandResolver.hasAlias(MultiKeyCommandAliases.MODELING_PART_FORM_GET_DRAW_ORDER)
                && modelingCommandResolver.hasAlias(MultiKeyCommandAliases.MODELING_PART_FORM_SET_DRAW_ORDER)
                && modelingCommandResolver.hasAlias(MultiKeyCommandAliases.MODELING_PART_FORM_GET_MULTIPLY_COLOR)
                && modelingCommandResolver.hasAlias(MultiKeyCommandAliases.MODELING_PART_FORM_GET_SCREEN_COLOR);

        final List<?> selected = host.selectedObjects(modelingCommandResolver, context.editMode());
        final List<Object> targets = new ArrayList<>(selected.size());
        final Map<Object, List<Float>> normalFilterByGuid;
        final Map<Object, List<Float>> morphFilterByGuid;
        try (VerifiedCallSiteBundle preBundle = new VerifiedCallSiteBundle(modelingCommandResolver)) {
            for (Object obj : selected) {
                if (MultiKeyFormSupport.isSupportedMultiKeyTarget(preBundle, obj, offscreenPartSupported)) {
                    targets.add(obj);
                }
            }
            if (targets.isEmpty()) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }

            normalFilterByGuid = MultiKeyFormSupport.resolveParameterFilters(
                    preBundle, context.modelSource(), request.normalParameterKeys(), true);
            if (normalFilterByGuid == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
            morphFilterByGuid = MultiKeyFormSupport.resolveParameterFilters(
                    preBundle, context.modelSource(), request.blendShapeParameterKeys(), false);
            if (morphFilterByGuid == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
        }

        return host.executeModelingEditTransaction(
                modelingCommandResolver, context, targets, commandId, undoLabel, (ctx, filteredTargets, groupUndo) -> {
                    try (VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(modelingCommandResolver)) {
                        final VerifiedClassCheck drawableFormClass =
                                bundle.bindClass(MultiKeyCommandAliases.MODELING_DRAWABLE_FORM_CLASS);
                        final VerifiedClassCheck deformerFormClass =
                                bundle.bindClass(MultiKeyCommandAliases.MODELING_DEFORMER_FORM_CLASS);
                        final VerifiedClassCheck partFormClass =
                                bundle.bindClass(MultiKeyCommandAliases.MODELING_PART_FORM_CLASS);
                        final boolean hasFilter = !normalFilterByGuid.isEmpty() || !morphFilterByGuid.isEmpty();
                        final Object currentParamSet = (!hasFilter
                                        && request.unfilteredKeyScope()
                                                == EditorEditMultiKeyRequest.UnfilteredKeyScope.CURRENT_KEYFORM
                                        && ctx.model() != null)
                                ? bundle.bind(MultiKeyCommandAliases.MODELING_MODEL_PARAMETER_SET)
                                        .invoke(ctx.model())
                                : null;

                        int updatedForms = 0;
                        for (Object obj : filteredTargets) {
                            final List<Object> targetForms = MultiKeyFormSupport.resolveMultiKeyTargetForms(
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
                                host.admitSimpleUndo(groupUndo, undoLabel, form);
                                if (request.opacity().isPresent()) {
                                    MultiKeyFormSupport.applyMultiKeyOpacity(
                                            bundle,
                                            form,
                                            formKind,
                                            request.opacity().get(),
                                            request.opacityMode());
                                }
                                if (request.drawOrder().isPresent() && canEditDrawOrder) {
                                    MultiKeyFormSupport.applyMultiKeyDrawOrder(
                                            bundle,
                                            form,
                                            formKind,
                                            request.drawOrder().get(),
                                            request.drawOrderMode());
                                }
                                if (request.multiplyColor().isPresent()) {
                                    MultiKeyFormSupport.applyMultiKeyColor(
                                            bundle,
                                            form,
                                            formKind,
                                            true,
                                            request.multiplyColor().get(),
                                            request.multiplyColorMode());
                                }
                                if (request.screenColor().isPresent()) {
                                    MultiKeyFormSupport.applyMultiKeyColor(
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

    /**
     * Executes {@code EDIT_MULTIKEY_FOR_ARTPATH} deformation projection across selected ArtPaths
     * driven by selected reference ArtMeshes within a single Undo transaction.
     *
     * @param request typed ArtPath projection request
     * @return command execution result
     */
    public EditorCommandResult editMultiKeyForArtPath(final EditorEditMultiKeyForArtPathRequest request) {
        final String commandId = request.commandId();
        final String undoLabel = "Edit MultiKey For ArtPath";
        host.requireCommonModelingSelectors(
                modelingCommandResolver,
                MultiKeyCommandAliases.MODELING_EDIT_MODE_BEGIN_EDIT,
                MultiKeyCommandAliases.MODELING_EDIT_MODE_END_EDIT,
                MultiKeyCommandAliases.MODELING_MODEL_SOURCE_ALL_PARAMETERS,
                MultiKeyCommandAliases.MODELING_PARAMETER_ID,
                MultiKeyCommandAliases.MODELING_PARAMETER_GUID,
                MultiKeyCommandAliases.MODELING_PARAMETER_IS_NORMAL,
                MultiKeyCommandAliases.MODELING_PARAMETER_IS_MORPH_TARGET,
                MultiKeyCommandAliases.MODELING_ID_STRING,
                MultiKeyCommandAliases.MODELING_ART_PATH_SOURCE_CLASS,
                MultiKeyCommandAliases.MODELING_ART_MESH_SOURCE_CLASS,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_GUID,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_GET_HANDLER,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_KEYFORM_GRID,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_KEYFORM,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_MORPH_TARGET_SET,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_GRID_EDIT,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_MORPH_EDIT,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_HANDLER_CHANGE_TARGET_DEFORMER,
                MultiKeyCommandAliases.MODELING_DEFORMER_GUID_COMPANION,
                MultiKeyCommandAliases.MODELING_DEFORMER_GUID_ROOT,
                MultiKeyCommandAliases.MODELING_DRAWABLE_SOURCE_TARGET_DEFORMER_GUID,
                MultiKeyCommandAliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID,
                MultiKeyCommandAliases.MODELING_KEYFORM_GRID_ADD_KEY,
                MultiKeyCommandAliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY,
                MultiKeyCommandAliases.MODELING_KEYFORM_ON_GRID_FORM_GUID,
                MultiKeyCommandAliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS,
                MultiKeyCommandAliases.MODELING_KEY_ON_PARAMETER_GUID,
                MultiKeyCommandAliases.MODELING_KEY_ON_PARAMETER_VALUE,
                MultiKeyCommandAliases.MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER,
                MultiKeyCommandAliases.MODELING_MORPH_TARGET_KEY_VALUE,
                MultiKeyCommandAliases.MODELING_MORPH_TARGET_KEYFORM_GUID,
                MultiKeyCommandAliases.MODELING_MORPH_TARGET_UTILS_INSTANCE,
                MultiKeyCommandAliases.MODELING_MORPH_TARGET_UTILS_ADD_KEY,
                MultiKeyCommandAliases.MODELING_ART_MESH_SOURCE_INDICES,
                MultiKeyCommandAliases.MODELING_MODEL_GET_ART_MESH,
                MultiKeyCommandAliases.MODELING_MODEL_GET_ART_PATH,
                MultiKeyCommandAliases.MODELING_MODEL_PARAMETER_SET,
                MultiKeyCommandAliases.MODELING_PARAMETER_SET_DEEP_COPY,
                MultiKeyCommandAliases.MODELING_PARAMETER_SET_SET_DEFAULT_VALUES,
                MultiKeyCommandAliases.MODELING_PARAMETER_SET_SET_VALUE,
                MultiKeyCommandAliases.MODELING_PARAMETER_SET_SET_VALUES_BY_ID,
                MultiKeyCommandAliases.MODELING_ART_MESH_ALL_POINT_REF_EX,
                MultiKeyCommandAliases.MODELING_MESH_POINT_REF_EX_POS,
                MultiKeyCommandAliases.MODELING_ART_PATH_ALL_POINT_REF_EX,
                MultiKeyCommandAliases.MODELING_ART_PATH_POINT_REF_EX_POS,
                MultiKeyCommandAliases.MODELING_ART_PATH_SOURCE_SELECTION,
                MultiKeyCommandAliases.MODELING_CONTROLLABLE_SELECTION_POINT_SELECTOR,
                MultiKeyCommandAliases.MODELING_POINT_SELECTOR_SELECTED_POINTS,
                MultiKeyCommandAliases.MODELING_ART_PATH_FORM_ALL_POINT_REF,
                MultiKeyCommandAliases.MODELING_ART_PATH_POINT_REF_SOURCE_POINT,
                MultiKeyCommandAliases.MODELING_ART_PATH_POINT_CURVE_POSITION,
                MultiKeyCommandAliases.MODELING_SPLINE_CURVE_POINT_SET_POINT,
                MultiKeyCommandAliases.MODELING_GVECTOR2_GET_X,
                MultiKeyCommandAliases.MODELING_GVECTOR2_GET_Y,
                MultiKeyCommandAliases.MODELING_MESH_PROJECTOR_CTOR,
                MultiKeyCommandAliases.MODELING_MESH_PROJECTOR_TRANSFORM_POINTS,
                MultiKeyCommandAliases.MODELING_VIEW_UPDATER_INSTANCE,
                MultiKeyCommandAliases.MODELING_VIEW_UPDATER_UPDATE_MODEL,
                MultiKeyCommandAliases.MODELING_MODEL_UPDATE_CONTEXT_CTOR);
        host.requireResolvable(MultiKeyCommandAliases.CANVAS_GROUP_ADD);
        final MultiKeyCommandHost.ModelingContext context = host.openModelingContext();
        if (context.model() == null || host.isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }

        final List<?> selected = host.selectedObjects(modelingCommandResolver, context.editMode());
        final List<Object> artPaths = new ArrayList<>();
        final List<Object> refMeshes = new ArrayList<>();
        final Map<Object, List<Float>> normalFilterByGuid;
        final Map<Object, List<Float>> morphFilterByGuid;
        try (VerifiedCallSiteBundle preBundle = new VerifiedCallSiteBundle(modelingCommandResolver)) {
            final VerifiedClassCheck artPathClass =
                    preBundle.bindClass(MultiKeyCommandAliases.MODELING_ART_PATH_SOURCE_CLASS);
            final VerifiedClassCheck artMeshClass =
                    preBundle.bindClass(MultiKeyCommandAliases.MODELING_ART_MESH_SOURCE_CLASS);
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

            normalFilterByGuid = MultiKeyFormSupport.resolveParameterFilters(
                    preBundle, context.modelSource(), request.normalParameterKeys(), true);
            if (normalFilterByGuid == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
            morphFilterByGuid = MultiKeyFormSupport.resolveParameterFilters(
                    preBundle, context.modelSource(), request.blendShapeParameterKeys(), false);
            if (morphFilterByGuid == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
            }
        }

        return host.executeModelingEditTransaction(
                modelingCommandResolver, context, artPaths, commandId, undoLabel, (ctx, targetArtPaths, groupUndo) -> {
                    if (groupUndo == null) {
                        throw new IllegalStateException("Active GroupUndo is required before ArtPath multi-key edit");
                    }
                    try (VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(modelingCommandResolver);
                            VerifiedCallSiteBundle supportBundle = new VerifiedCallSiteBundle(host.supportResolver())) {
                        final VerifiedMethodCallSite canvasGroupAdd =
                                supportBundle.bind(MultiKeyCommandAliases.CANVAS_GROUP_ADD);
                        final VerifiedMethodCallSite getHandler =
                                bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_GET_HANDLER);
                        final VerifiedMethodCallSite createGridUndo =
                                bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_GRID_EDIT);
                        final VerifiedMethodCallSite createMorphUndo = bundle.bind(
                                MultiKeyCommandAliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_MORPH_EDIT);
                        final VerifiedMethodCallSite changeTargetDeformer = bundle.bind(
                                MultiKeyCommandAliases.MODELING_CONTROLLABLE_HANDLER_CHANGE_TARGET_DEFORMER);
                        final VerifiedMethodCallSite getTargetDeformerGuid =
                                bundle.bind(MultiKeyCommandAliases.MODELING_DRAWABLE_SOURCE_TARGET_DEFORMER_GUID);
                        final Object deformerCompanion = bundle.bindStaticField(
                                        MultiKeyCommandAliases.MODELING_DEFORMER_GUID_COMPANION)
                                .readStatic();
                        final Object rootDeformerGuid = bundle.bind(MultiKeyCommandAliases.MODELING_DEFORMER_GUID_ROOT)
                                .invoke(deformerCompanion);

                        final Object paramSet = bundle.bind(MultiKeyCommandAliases.MODELING_MODEL_PARAMETER_SET)
                                .invoke(ctx.model());
                        final Object savedParamSet = bundle.bind(
                                        MultiKeyCommandAliases.MODELING_PARAMETER_SET_DEEP_COPY)
                                .invoke(paramSet, (Object) null);
                        final VerifiedMethodCallSite setDefaultValues =
                                bundle.bind(MultiKeyCommandAliases.MODELING_PARAMETER_SET_SET_DEFAULT_VALUES);
                        final VerifiedMethodCallSite setParamValue =
                                bundle.bind(MultiKeyCommandAliases.MODELING_PARAMETER_SET_SET_VALUE);
                        final VerifiedMethodCallSite setValuesById =
                                bundle.bind(MultiKeyCommandAliases.MODELING_PARAMETER_SET_SET_VALUES_BY_ID);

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
                                MultiKeyArtPathProjectionSupport.addMissingArtPathKeys(
                                        bundle,
                                        ctx.model(),
                                        targetArtPaths,
                                        normalFilterByGuid,
                                        morphFilterByGuid,
                                        groupUndo);
                            }

                            setValuesById.invoke(paramSet, savedParamSet);
                            MultiKeyArtPathProjectionSupport.invokeViewUpdater(
                                    modelingCommandResolver, bundle, ctx.model());

                            final int[] combinedIndices =
                                    MultiKeyArtPathProjectionSupport.buildCombinedMeshIndices(bundle, refMeshes);
                            if (combinedIndices.length == 0) {
                                return false;
                            }
                            final float[] baseVerts = MultiKeyArtPathProjectionSupport.collectReferenceMeshVertices(
                                    bundle, ctx.model(), refMeshes);
                            if (baseVerts.length == 0) {
                                return false;
                            }

                            final List<List<Object>> initialPointsPerArtPath = new ArrayList<>(targetArtPaths.size());
                            final List<Set<Object>> selectedPointsPerArtPath = new ArrayList<>(targetArtPaths.size());
                            for (Object artPath : targetArtPaths) {
                                initialPointsPerArtPath.add(
                                        MultiKeyArtPathProjectionSupport.collectArtPathInitialPoints(
                                                bundle, ctx.model(), artPath));
                                selectedPointsPerArtPath.add(
                                        request.projectSelectedControlPointsOnly()
                                                ? MultiKeyArtPathProjectionSupport.collectSelectedArtPathPoints(
                                                        bundle, artPath)
                                                : Set.of());
                            }

                            final VerifiedMethodCallSite getKeyform =
                                    bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_KEYFORM);
                            final VerifiedMethodCallSite getAllPointRef =
                                    bundle.bind(MultiKeyCommandAliases.MODELING_ART_PATH_FORM_ALL_POINT_REF);
                            final VerifiedMethodCallSite getSourcePoint =
                                    bundle.bind(MultiKeyCommandAliases.MODELING_ART_PATH_POINT_REF_SOURCE_POINT);
                            final VerifiedMethodCallSite getCurvePosition =
                                    bundle.bind(MultiKeyCommandAliases.MODELING_ART_PATH_POINT_CURVE_POSITION);
                            final VerifiedMethodCallSite setCurvePoint =
                                    bundle.bind(MultiKeyCommandAliases.MODELING_SPLINE_CURVE_POINT_SET_POINT);
                            final VerifiedMethodCallSite transformPoints =
                                    bundle.bindStatic(MultiKeyCommandAliases.MODELING_MESH_PROJECTOR_TRANSFORM_POINTS);

                            final VerifiedConstructorCallSite meshProjectorCtor =
                                    bundle.bindConstructor(MultiKeyCommandAliases.MODELING_MESH_PROJECTOR_CTOR);
                            final Map<
                                            MultiKeyArtPathProjectionSupport.ParameterCoordinateKey,
                                            List<MultiKeyArtPathProjectionSupport.ArtPathProjectionTask>>
                                    groupedTasks = MultiKeyArtPathProjectionSupport.groupArtPathProjectionTasks(
                                            bundle,
                                            targetArtPaths,
                                            initialPointsPerArtPath,
                                            normalFilterByGuid,
                                            morphFilterByGuid);

                            final float[] deformedVerts = new float[baseVerts.length];
                            int projectedKeyforms = 0;
                            for (Map.Entry<
                                            MultiKeyArtPathProjectionSupport.ParameterCoordinateKey,
                                            List<MultiKeyArtPathProjectionSupport.ArtPathProjectionTask>>
                                    group : groupedTasks.entrySet()) {
                                setDefaultValues.invoke(paramSet);
                                for (MultiKeyArtPathProjectionSupport.ParameterCoordinate coord :
                                        group.getKey().orderedCoordinates()) {
                                    setParamValue.invoke(paramSet, coord.parameterGuid(), coord.value());
                                }
                                MultiKeyArtPathProjectionSupport.invokeViewUpdater(
                                        modelingCommandResolver, bundle, ctx.model());

                                final int deformedCount =
                                        MultiKeyArtPathProjectionSupport.collectReferenceMeshVerticesInto(
                                                bundle, ctx.model(), refMeshes, deformedVerts);
                                if (deformedCount != baseVerts.length) {
                                    throw new IllegalStateException("Reference mesh vertex count mismatch during"
                                            + " ArtPath projection: base="
                                            + baseVerts.length
                                            + " deformed="
                                            + deformedCount);
                                }
                                final Object projector =
                                        meshProjectorCtor.construct(baseVerts, deformedVerts, combinedIndices, 2);

                                for (MultiKeyArtPathProjectionSupport.ArtPathProjectionTask task : group.getValue()) {
                                    final int artPathIdx = task.artPathIdx();
                                    final Object artPath = targetArtPaths.get(artPathIdx);
                                    final List<Object> initialPoints = initialPointsPerArtPath.get(artPathIdx);
                                    final Set<Object> selectedPoints = selectedPointsPerArtPath.get(artPathIdx);
                                    final Object rawProjected =
                                            transformPoints.invokeStatic(projector, initialPoints, null, 2, null);
                                    if (!(rawProjected instanceof List<?> projectedPoints)) {
                                        throw new IllegalStateException(
                                                "ArtPath mesh projector returned non-list result");
                                    }
                                    final Object artPathForm = getKeyform.invoke(
                                            artPath, task.targetKeyform().formGuid());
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
                            MultiKeyArtPathProjectionSupport.invokeViewUpdater(
                                    modelingCommandResolver, bundle, ctx.model());
                        }
                    }
                });
    }
}
