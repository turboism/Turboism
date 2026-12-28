package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.mesh.MeshMirrorGeometry;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredRequest;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Form synchronization, grid reconciliation, and morph/binding remapping for {@link NativeMirrorOperations}.
 */
final class MirrorFormSyncHelper {

    private final CubismMirrorHostHandles handles;
    private final NativeMirrorOperations ops;
    private final MirrorPoseAndParamSupport poseParam;

    MirrorFormSyncHelper(
            final CubismMirrorHostHandles handles,
            final NativeMirrorOperations ops,
            final MirrorPoseAndParamSupport poseParam) {
        this.handles = handles;
        this.ops = ops;
        this.poseParam = poseParam;
    }

    NativeMirrorOperations.SyncCounts reconcileGridAndForms(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final MirrorDirection direction,
            final NativeMirrorOperations.RelationBasis basis,
            final Object groupUndo,
            final List<MirrorParameterRule> autoAddedRulesOut) {
        return reconcileGridAndForms(
                modelSource, definition, srcObj, dstObj, direction, basis, groupUndo, autoAddedRulesOut, null);
    }

    /**
     * Reconciles bound parameters, grid keys, BlendShapes, and every keyform from {@code srcObj}
     * to {@code dstObj}, reusing optional session indexes and quantized grid lookups.
     */
    NativeMirrorOperations.SyncCounts reconcileGridAndForms(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final MirrorDirection direction,
            final NativeMirrorOperations.RelationBasis basis,
            final Object groupUndo,
            final List<MirrorParameterRule> autoAddedRulesOut,
            final NativeMirrorOperations.SessionSyncCache sessionCache) {
        try {
            final Object srcGrid = handles.controllableGetKeyformGridSource.invokeExact(srcObj);
            final Object dstGrid = handles.controllableGetKeyformGridSource.invokeExact(dstObj);
            final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
            final Object paramSet = model == null ? null : handles.modelGetParameterSet.invokeExact(model);
            final NativeMirrorOperations.ParameterIndex paramIndex =
                    poseParam.resolveParameterIndex(modelSource, sessionCache);
            final Map<String, Object> objectsByGuid = sessionCache == null ? null : sessionCache.objectsByGuid();

            final Map<String, MirrorPoseAndParamSupport.DirectedParamMapping> mappingBySrcGuid =
                    poseParam.buildDirectedParamMap(
                            modelSource, definition, srcObj, direction, groupUndo, autoAddedRulesOut, paramIndex);

            int createdParams = 0;
            for (final MirrorParameterRule added : autoAddedRulesOut) {
                if (added.mode() == MirrorParameterMode.CREATE_COUNTERPART) {
                    createdParams++;
                }
            }
            if (!autoAddedRulesOut.isEmpty() && sessionCache != null) {
                sessionCache.invalidateRelation(definition.relationId());
            }

            boolean dstGridMutated = false;
            if (srcGrid != null && dstGrid != null) {
                final Set<String> expectedDstParamGuids = new HashSet<>();
                // Verified host handle returns List<Object> of grid parameter bindings.
                @SuppressWarnings("unchecked")
                final List<Object> srcBindings = (List<Object>) handles.gridGetBindings.invokeExact(srcGrid);
                if (srcBindings != null) {
                    for (final Object binding : srcBindings) {
                        final Object srcParamGuidObj = handles.bindingGetParamGuid.invokeExact(binding);
                        final String srcParamGuid = handles.uuidString(srcParamGuidObj);
                        final MirrorPoseAndParamSupport.DirectedParamMapping mapping =
                                mappingBySrcGuid.get(srcParamGuid);
                        if (mapping == null || mapping.ignored()) {
                            continue;
                        }
                        expectedDstParamGuids.add(mapping.dstParamGuidStr());
                        // Verified host handle returns List<Float> of binding key values.
                        @SuppressWarnings("unchecked")
                        final List<Float> srcKeys = (List<Float>) handles.bindingGetKeys.invokeExact(binding);
                        final List<Float> targetKeys = poseParam.mapSortedKeyList(srcKeys, mapping);
                        if (poseParam.syncBindingKeys(dstGrid, mapping.dstParamGuidObj(), targetKeys)) {
                            dstGridMutated = true;
                        }
                    }
                }
                // Verified host handle returns List<Object> of destination grid bindings.
                @SuppressWarnings("unchecked")
                final List<Object> dstBindings =
                        new ArrayList<>((List<Object>) handles.gridGetBindings.invokeExact(dstGrid));
                for (final Object dstBinding : dstBindings) {
                    final Object dstParamGuidObj = handles.bindingGetParamGuid.invokeExact(dstBinding);
                    final String dstParamGuidStr = handles.uuidString(dstParamGuidObj);
                    if (!expectedDstParamGuids.contains(dstParamGuidStr)
                            && poseParam.isManagedDestinationParam(mappingBySrcGuid, dstParamGuidStr)
                            && paramSet != null) {
                        handles.gridRemoveAllKey.invokeExact(dstGrid, paramSet, dstParamGuidObj);
                        dstGridMutated = true;
                    }
                }
                handles.gridSetDirtyFlag.invokeExact(dstGrid, true);
            }
            if (dstGridMutated && sessionCache != null) {
                sessionCache.invalidateRelation(definition.relationId());
            }

            int updatedForms = 0;
            if (srcGrid != null && dstGrid != null) {
                final MirrorGridIndex srcGridIndex = poseParam.resolveGridIndex(
                        srcObj, srcGrid, definition.relationId(), direction, true, sessionCache);
                final MirrorGridIndex dstGridIndex = poseParam.resolveGridIndex(
                        dstObj, dstGrid, definition.relationId(), direction, false, sessionCache);
                if (srcGridIndex.isEmpty() && dstGridIndex.isEmpty()) {
                    final Object srcDefault = handles.controllableGetDefaultKeyForm.invokeExact(srcObj);
                    final Object dstDefault = handles.controllableGetDefaultKeyForm.invokeExact(dstObj);
                    if (srcDefault != null && dstDefault != null) {
                        mirrorSingleForm(
                                modelSource,
                                definition,
                                srcObj,
                                dstObj,
                                srcDefault,
                                dstDefault,
                                direction,
                                basis,
                                Map.of(),
                                Map.of(),
                                objectsByGuid);
                        updatedForms++;
                    }
                } else {
                    for (final MirrorGridIndex.GridFormEntry srcEntry : srcGridIndex.entries()) {
                        final Map<String, Float> mappedCoords =
                                poseParam.mapGridCoordinates(srcEntry.coords(), mappingBySrcGuid);
                        final Object dstForm = dstGridIndex.findMatchingForm(mappedCoords);
                        if (dstForm != null) {
                            mirrorSingleForm(
                                    modelSource,
                                    definition,
                                    srcObj,
                                    dstObj,
                                    srcEntry.form(),
                                    dstForm,
                                    direction,
                                    basis,
                                    srcEntry.coords(),
                                    mappedCoords,
                                    objectsByGuid);
                            updatedForms++;
                        }
                    }
                }
            }

            if (definition.channels().blendShapes()) {
                updatedForms += reconcileMorphTargets(
                        modelSource, definition, srcObj, dstObj, direction, basis, mappingBySrcGuid, objectsByGuid);
            }

            return new NativeMirrorOperations.SyncCounts(updatedForms, createdParams);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to reconcile mirrored keyforms.", failure);
        }
    }

    /**
     * Mirrors a single edited keyform (grid form or BlendShape form) from {@code srcObj} onto its
     * counterpart form on {@code dstObj} for ~60 FPS interactive drags.
     */
    boolean syncEditedFormFast(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final MirrorDirection direction,
            final NativeMirrorOperations.RelationBasis basis) {
        return syncEditedFormFast(modelSource, definition, srcObj, dstObj, srcForm, direction, basis, null);
    }

    /**
     * Mirrors a single edited keyform (grid form or BlendShape form) from {@code srcObj} onto its
     * counterpart form on {@code dstObj} using optional session parameter and quantized grid caches.
     */
    boolean syncEditedFormFast(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final MirrorDirection direction,
            final NativeMirrorOperations.RelationBasis basis,
            final NativeMirrorOperations.SessionSyncCache sessionCache) {
        return syncEditedFormFastReturningTarget(
                        modelSource, definition, srcObj, dstObj, srcForm, direction, basis, sessionCache)
                != null;
    }

    /**
     * Mirrors a single edited keyform (grid form or BlendShape form) from {@code srcObj} onto its
     * counterpart form on {@code dstObj} and returns the mutated destination {@code ACForm}, or
     * {@code null} when no counterpart form could be resolved.
     */
    Object syncEditedFormFastReturningTarget(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final MirrorDirection direction,
            final NativeMirrorOperations.RelationBasis basis,
            final NativeMirrorOperations.SessionSyncCache sessionCache) {
        try {
            final Map<String, MirrorPoseAndParamSupport.DirectedParamMapping> mapping =
                    poseParam.resolveFastDirectedParamMap(modelSource, definition, srcObj, direction, sessionCache);
            final Map<String, Object> objectsByGuid = sessionCache == null ? null : sessionCache.objectsByGuid();
            final String srcFormGuid = handles.uuidString(handles.formGetGuid.invokeExact(srcForm));

            if (definition.channels().blendShapes()) {
                final Object srcMorphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(srcObj);
                final Object dstMorphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(dstObj);
                if (srcMorphSet != null && dstMorphSet != null) {
                    // Verified host handle returns List<Object> of morph targets.
                    @SuppressWarnings("unchecked")
                    final List<Object> srcTargets = (List<Object>) handles.morphSetGetTargets.invokeExact(srcMorphSet);
                    if (srcTargets != null) {
                        for (final Object target : srcTargets) {
                            final Object form = handles.morphTargetGetKeyform.invokeExact(target);
                            if (form != null
                                    && srcFormGuid.equals(handles.uuidString(handles.formGetGuid.invokeExact(form)))) {
                                final String srcParamGuid =
                                        handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target));
                                final Float srcKey = (Float) handles.morphTargetGetKeyValue.invokeExact(target);
                                final MirrorPoseAndParamSupport.DirectedParamMapping pm = mapping.get(srcParamGuid);
                                if (pm == null || pm.ignored() || srcKey == null) {
                                    return null;
                                }
                                final float dstKey = poseParam.mapKey(srcKey, pm);
                                final Object dstForm = handles.morphSetFindKeyform.invokeExact(
                                        dstMorphSet, pm.dstParamGuidObj(), dstKey);
                                if (dstForm != null) {
                                    mirrorSingleForm(
                                            modelSource,
                                            definition,
                                            srcObj,
                                            dstObj,
                                            srcForm,
                                            dstForm,
                                            direction,
                                            basis,
                                            Map.of(srcParamGuid, srcKey),
                                            Map.of(pm.dstParamGuidStr(), dstKey),
                                            objectsByGuid);
                                    return dstForm;
                                }
                                return null;
                            }
                        }
                    }
                }
            }

            final Object srcGrid = handles.controllableGetKeyformGridSource.invokeExact(srcObj);
            final Object dstGrid = handles.controllableGetKeyformGridSource.invokeExact(dstObj);
            MirrorGridIndex srcGridIndex = null;
            MirrorGridIndex dstGridIndex = null;
            if (srcGrid != null && dstGrid != null) {
                srcGridIndex = poseParam.resolveGridIndex(
                        srcObj, srcGrid, definition.relationId(), direction, true, sessionCache);
                dstGridIndex = poseParam.resolveGridIndex(
                        dstObj, dstGrid, definition.relationId(), direction, false, sessionCache);
                final MirrorGridIndex.GridFormEntry entry = srcGridIndex.findByFormGuid(srcFormGuid);
                if (entry != null) {
                    final Map<String, Float> mapped = poseParam.mapGridCoordinates(entry.coords(), mapping);
                    final Object dstForm = dstGridIndex.findMatchingForm(mapped);
                    if (dstForm != null) {
                        mirrorSingleForm(
                                modelSource,
                                definition,
                                srcObj,
                                dstObj,
                                srcForm,
                                dstForm,
                                direction,
                                basis,
                                entry.coords(),
                                mapped,
                                objectsByGuid);
                        return dstForm;
                    }
                    return null;
                }
            }

            final Object srcDefault = poseParam.resolveBaseKeyform(srcObj, srcGridIndex);
            final Object dstDefault = poseParam.resolveBaseKeyform(dstObj, dstGridIndex);
            if (srcDefault != null
                    && dstDefault != null
                    && srcFormGuid.equals(handles.uuidString(handles.formGetGuid.invokeExact(srcDefault)))) {
                mirrorSingleForm(
                        modelSource,
                        definition,
                        srcObj,
                        dstObj,
                        srcForm,
                        dstDefault,
                        direction,
                        basis,
                        Map.of(),
                        Map.of(),
                        objectsByGuid);
                return dstDefault;
            }
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed fast form mirror sync.", failure);
        }
    }

    /**
     * Mirrors or translates geometry, opacity, and draw order from {@code srcForm} onto {@code dstForm},
     * evaluating parent deformer transforms at {@code srcPose} and {@code dstPose} when ancestor
     * deformers share parameters with the mirrored objects.
     */
    void mirrorSingleForm(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final Object dstForm,
            final MirrorDirection direction,
            final NativeMirrorOperations.RelationBasis basis,
            final Map<String, Float> srcPose,
            final Map<String, Float> dstPose) {
        mirrorSingleForm(
                modelSource, definition, srcObj, dstObj, srcForm, dstForm, direction, basis, srcPose, dstPose, null);
    }

    private void mirrorSingleForm(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final Object dstForm,
            final MirrorDirection direction,
            final NativeMirrorOperations.RelationBasis basis,
            final Map<String, Float> srcPose,
            final Map<String, Float> dstPose,
            final Map<String, Object> objectsByGuid) {
        try {
            final MirrorSyncChannels channels = definition.channels();
            final boolean mirrorPosition = definition.axis().mirrorPosition();
            final float[] srcBaseCanvas =
                    direction == MirrorDirection.LEFT_TO_RIGHT ? basis.baseCanvasA() : basis.baseCanvasB();
            final float[] dstBaseCanvas =
                    direction == MirrorDirection.LEFT_TO_RIGHT ? basis.baseCanvasB() : basis.baseCanvasA();

            final MirrorPoseAndParamSupport.PoseEvaluator poseEval =
                    poseParam.preparePoseEvaluator(modelSource, srcObj, dstObj, srcPose, dstPose, objectsByGuid);
            try {
                switch (definition.kind()) {
                    case ART_MESH -> {
                        if (channels.geometry()) {
                            final float[] srcLocal = (float[]) handles.artMeshFormGetPositions.invokeExact(srcForm);
                            final float[] dstExisting = (float[]) handles.artMeshFormGetPositions.invokeExact(dstForm);
                            if (srcLocal != null && dstExisting != null && srcLocal.length == dstExisting.length) {
                                final int vertexCount = srcLocal.length / 2;
                                final int[] map = poseParam.resolveVertexMap(definition, direction, vertexCount);
                                final float[] srcCanvas = poseEval.toSrcCanvas(srcLocal);
                                final float[] dstCanvas = mirrorPosition
                                        ? MirrorGeometryMath.reflectMappedPositions(basis.axisLine(), srcCanvas, map)
                                        : MirrorGeometryMath.translateMappedPositions(
                                                srcCanvas, srcBaseCanvas, dstBaseCanvas, map);
                                final float[] dstLocal = poseEval.toDstLocal(dstCanvas);
                                handles.artMeshFormSetPositions.invokeExact(dstForm, dstLocal);
                            }
                        }
                        if (channels.opacity()) {
                            final float opacity = (float) handles.drawableFormGetOpacity.invokeExact(srcForm);
                            handles.drawableFormSetOpacity.invokeExact(dstForm, opacity);
                        }
                        if (channels.drawOrder()) {
                            final int drawOrder = (int) handles.drawableFormGetDrawOrder.invokeExact(srcForm);
                            handles.drawableFormSetDrawOrder.invokeExact(dstForm, drawOrder);
                        }
                        handles.formSetUpdated.invokeExact(dstForm);
                    }
                    case WARP_DEFORMER -> {
                        if (channels.geometry()) {
                            final int rows = (int) handles.warpGetRow.invokeExact(srcObj);
                            final int cols = (int) handles.warpGetCol.invokeExact(srcObj);
                            final float[] srcLocal = (float[]) handles.warpFormGetPositions.invokeExact(srcForm);
                            final float[] dstExisting = (float[]) handles.warpFormGetPositions.invokeExact(dstForm);
                            if (srcLocal != null && dstExisting != null && srcLocal.length == dstExisting.length) {
                                final int pointCount = srcLocal.length / 2;
                                final int[] map =
                                        poseParam.resolveWarpVertexMap(definition, direction, rows, cols, pointCount);
                                final float[] srcCanvas = poseEval.toSrcCanvas(srcLocal);
                                final float[] dstCanvas = mirrorPosition
                                        ? MirrorGeometryMath.reflectMappedPositions(basis.axisLine(), srcCanvas, map)
                                        : MirrorGeometryMath.translateMappedPositions(
                                                srcCanvas, srcBaseCanvas, dstBaseCanvas, map);
                                final float[] dstLocal = poseEval.toDstLocal(dstCanvas);
                                handles.warpFormSetPositions.invokeExact(dstForm, dstLocal);
                            }
                        }
                        if (channels.opacity()) {
                            final float opacity = (float) handles.deformerFormGetOpacity.invokeExact(srcForm);
                            handles.deformerFormSetOpacity.invokeExact(dstForm, opacity);
                        }
                        handles.formSetUpdated.invokeExact(dstForm);
                        handles.deformerSetUpdatedFlag.invokeExact(dstObj);
                        handles.controllableSetChildrensDirtyFlags.invokeExact(dstObj);
                    }
                    case ROTATION_DEFORMER -> {
                        if (channels.geometry()) {
                            final float ox = (float) handles.rotationFormGetOriginX.invokeExact(srcForm);
                            final float oy = (float) handles.rotationFormGetOriginY.invokeExact(srcForm);
                            final float angle = (float) handles.rotationFormGetAngle.invokeExact(srcForm);
                            final float scale = (float) handles.rotationFormGetScale.invokeExact(srcForm);
                            final boolean rx = (boolean) handles.rotationFormIsReflectX.invokeExact(srcForm);
                            final boolean ry = (boolean) handles.rotationFormIsReflectY.invokeExact(srcForm);
                            final float srcBase = (float) handles.rotationGetBaseAngle.invokeExact(srcObj);
                            final float dstBase = (float) handles.rotationGetBaseAngle.invokeExact(dstObj);

                            final float[] originCanvas = poseEval.toSrcCanvas(new float[] {ox, oy});
                            final MirrorGeometryMath.MirroredRotation synced;
                            if (mirrorPosition) {
                                synced = MirrorGeometryMath.reflectRotation(
                                        basis.axisLine(),
                                        originCanvas[0],
                                        originCanvas[1],
                                        angle,
                                        srcBase,
                                        dstBase,
                                        scale,
                                        rx,
                                        ry);
                            } else {
                                final float srcBaseOX = srcBaseCanvas.length >= 2 ? srcBaseCanvas[0] : originCanvas[0];
                                final float srcBaseOY = srcBaseCanvas.length >= 2 ? srcBaseCanvas[1] : originCanvas[1];
                                final float dstBaseOX = dstBaseCanvas.length >= 2 ? dstBaseCanvas[0] : originCanvas[0];
                                final float dstBaseOY = dstBaseCanvas.length >= 2 ? dstBaseCanvas[1] : originCanvas[1];
                                final float srcFormBaseAngle = direction == MirrorDirection.LEFT_TO_RIGHT
                                        ? basis.baseAngleA()
                                        : basis.baseAngleB();
                                final float dstFormBaseAngle = direction == MirrorDirection.LEFT_TO_RIGHT
                                        ? basis.baseAngleB()
                                        : basis.baseAngleA();
                                synced = MirrorGeometryMath.translateRotation(
                                        originCanvas[0],
                                        originCanvas[1],
                                        srcBaseOX,
                                        srcBaseOY,
                                        dstBaseOX,
                                        dstBaseOY,
                                        angle,
                                        srcFormBaseAngle,
                                        dstFormBaseAngle,
                                        scale,
                                        rx,
                                        ry);
                            }
                            final float[] dstOriginLocal =
                                    poseEval.toDstLocal(new float[] {synced.originX(), synced.originY()});
                            handles.rotationFormSetOriginX.invokeExact(dstForm, dstOriginLocal[0]);
                            handles.rotationFormSetOriginY.invokeExact(dstForm, dstOriginLocal[1]);
                            handles.rotationFormSetAngle.invokeExact(dstForm, synced.angle());
                            handles.rotationFormSetScale.invokeExact(dstForm, synced.scale());
                            handles.rotationFormSetReflectX.invokeExact(dstForm, synced.reflectX());
                            handles.rotationFormSetReflectY.invokeExact(dstForm, synced.reflectY());
                        }
                        if (channels.opacity()) {
                            final float opacity = (float) handles.deformerFormGetOpacity.invokeExact(srcForm);
                            handles.deformerFormSetOpacity.invokeExact(dstForm, opacity);
                        }
                        handles.formSetUpdated.invokeExact(dstForm);
                        handles.deformerSetUpdatedFlag.invokeExact(dstObj);
                        handles.controllableSetChildrensDirtyFlags.invokeExact(dstObj);
                    }
                }
            } finally {
                poseEval.restore();
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to mirror single form.", failure);
        }
    }

    int reconcileMorphTargets(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final MirrorDirection direction,
            final NativeMirrorOperations.RelationBasis basis,
            final Map<String, MirrorPoseAndParamSupport.DirectedParamMapping> mappingBySrcGuid,
            final Map<String, Object> objectsByGuid)
            throws Throwable {
        final Object srcMorphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(srcObj);
        final Object dstMorphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(dstObj);
        if (srcMorphSet == null || dstMorphSet == null) {
            return 0;
        }
        // Verified host handle returns List<Object> of source morph targets.
        @SuppressWarnings("unchecked")
        final List<Object> srcTargets = (List<Object>) handles.morphSetGetTargets.invokeExact(srcMorphSet);
        if (srcTargets == null) {
            return 0;
        }
        // Verified host handle returns List<Object> of destination morph targets.
        @SuppressWarnings("unchecked")
        final List<Object> existing = (List<Object>) handles.morphSetGetTargets.invokeExact(dstMorphSet);
        final List<Object> previous = List.copyOf(existing);
        final Set<Object> retained = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<String> incomplete = new HashSet<>();
        int updated = 0;
        for (final Object target : srcTargets) {
            final String srcParamGuid = handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target));
            final MirrorPoseAndParamSupport.DirectedParamMapping mapping = mappingBySrcGuid.get(srcParamGuid);
            if (mapping == null || mapping.ignored()) {
                continue;
            }
            final Float srcKey = (Float) handles.morphTargetGetKeyValue.invokeExact(target);
            final Object srcForm = handles.morphTargetGetKeyform.invokeExact(target);
            if (srcKey == null || srcForm == null) {
                incomplete.add(mapping.dstParamGuidStr());
                continue;
            }
            final float dstKey = poseParam.mapKey(srcKey, mapping);
            final Object match =
                    handles.morphSetFindKeyform.invokeExact(dstMorphSet, mapping.dstParamGuidObj(), dstKey);
            final Object dstForm = match != null ? match : handles.duplicateForm(poseParam.resolveBaseKeyform(dstObj));
            mirrorSingleForm(
                    modelSource,
                    definition,
                    srcObj,
                    dstObj,
                    srcForm,
                    dstForm,
                    direction,
                    basis,
                    Map.of(srcParamGuid, srcKey),
                    Map.of(mapping.dstParamGuidStr(), dstKey),
                    objectsByGuid);
            if (match == null) {
                final Object created = HostHandleBinder.newInstance(
                        handles.morphTargetCtor, dstForm, mapping.dstParamGuidObj(), dstKey);
                handles.morphTargetSetup.invokeExact(created, dstObj);
                keyforms(dstObj).add(dstForm);
                handles.morphSetAdd.invokeExact(dstMorphSet, created);
            }
            retained.add(dstForm);
            updated++;
        }
        for (final Object target : previous) {
            final String guid = handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target));
            final Object form = handles.morphTargetGetKeyform.invokeExact(target);
            if (form != null
                    && !retained.contains(form)
                    && !incomplete.contains(guid)
                    && poseParam.isManagedDestinationParam(mappingBySrcGuid, guid)) {
                removeMorphTarget(dstObj, dstMorphSet, target, form);
                updated++;
            }
        }
        return updated;
    }

    /** Keeps the editable mesh in image coordinates so texture updates retain the original sampling points. */
    void mirrorSourceBaseGeometry(
            final Object sourceA,
            final Object copyB,
            final MirrorObjectKind kind,
            final MeshMirrorGeometry.Line axisLine,
            final DuplicateMirroredRequest request)
            throws Throwable {
        if (!request.axis().mirrorPosition()) {
            return;
        }
        if (kind == MirrorObjectKind.ART_MESH && request.channels().geometry()) {
            final int[] indices = (int[]) handles.artMeshGetIndices.invokeExact(sourceA);
            if (indices != null) {
                handles.artMeshSetIndices.invokeExact(copyB, flipTriangleWinding(indices));
            }
        } else if (kind == MirrorObjectKind.ROTATION_DEFORMER) {
            final float baseAngle = (float) handles.rotationGetBaseAngle.invokeExact(sourceA);
            final float reflectedBase = MirrorGeometryMath.reflectBaseAngle(axisLine, baseAngle);
            handles.rotationSetBaseAngle.invokeExact(copyB, reflectedBase);
        }
    }

    /** Reverses triangle winding so mirrored ArtMeshes retain front-facing orientation under culling. */
    static int[] flipTriangleWinding(final int[] indices) {
        final int[] flipped = indices.clone();
        for (int i = 0; i + 2 < flipped.length; i += 3) {
            final int tmp = flipped[i + 1];
            flipped[i + 1] = flipped[i + 2];
            flipped[i + 2] = tmp;
        }
        return flipped;
    }

    /** Remaps or strips cloned parameter bindings on a freshly duplicated object before form mirroring. */
    void remapClonedBindings(final Object modelSource, final Object copyB, final List<MirrorParameterRule> rules)
            throws Throwable {
        final Object grid = handles.controllableGetKeyformGridSource.invokeExact(copyB);
        final Object morphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(copyB);
        final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
        final Object paramSet = model == null ? null : handles.modelGetParameterSet.invokeExact(model);

        for (final MirrorParameterRule rule : rules) {
            final Object srcParam = handles.findParameterById(modelSource, rule.sourceParameterId());
            if (srcParam == null) {
                continue;
            }
            final Object srcGuidObj = handles.paramSourceGetGuid.invokeExact(srcParam);
            if (rule.mode() == MirrorParameterMode.UNMAPPED) {
                if (grid != null && paramSet != null) {
                    handles.gridRemoveAllKey.invokeExact(grid, paramSet, srcGuidObj);
                }
                removeMorphTargetsForParam(copyB, morphSet, handles.uuidString(srcGuidObj));
                continue;
            }
            final String dstId = rule.mode() == MirrorParameterMode.SAME_PARAMETER
                    ? rule.sourceParameterId()
                    : rule.targetParameterId();
            final Object dstParam = handles.findParameterById(modelSource, dstId);
            if (dstParam == null) {
                continue;
            }
            final Object dstGuidObj = handles.paramSourceGetGuid.invokeExact(dstParam);
            final boolean changedParam = !handles.uuidString(srcGuidObj).equals(handles.uuidString(dstGuidObj));
            if (changedParam) {
                if (grid != null && handles.gridFindBinding.invokeExact(grid, srcGuidObj) != null) {
                    handles.gridChangeParameter.invokeExact(grid, srcGuidObj, dstGuidObj);
                }
                if (morphSet != null) {
                    handles.morphSetReplaceParameter.invokeExact(morphSet, srcGuidObj, dstGuidObj);
                }
            }
            if (rule.invertValues() && morphSet != null) {
                invertMorphTargetsForParam(morphSet, dstGuidObj, srcParam, dstParam);
            }
        }
    }

    // Verified host handle returns List<Object> of controllable keyforms.
    @SuppressWarnings("unchecked")
    List<Object> keyforms(final Object owner) throws Throwable {
        return (List<Object>) handles.controllableGetKeyforms.invokeExact(owner);
    }

    /** Cubism stores the form on its owner and only the form GUID on the morph target. */
    void removeMorphTarget(final Object owner, final Object morphSet, final Object target, final Object form)
            throws Throwable {
        handles.morphSetRemove.invokeExact(morphSet, target);
        if (form != null) {
            keyforms(owner).remove(form);
        }
    }

    void removeMorphTargetsForParam(final Object owner, final Object morphSet, final String paramGuidStr)
            throws Throwable {
        if (morphSet == null) {
            return;
        }
        // Verified host handle returns List<Object> of morph targets.
        @SuppressWarnings("unchecked")
        final List<Object> existing = new ArrayList<>((List<Object>) handles.morphSetGetTargets.invokeExact(morphSet));
        for (final Object target : existing) {
            if (paramGuidStr.equals(handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target)))) {
                removeMorphTarget(owner, morphSet, target, handles.morphTargetGetKeyform.invokeExact(target));
            }
        }
    }

    void invertMorphTargetsForParam(
            final Object morphSet, final Object dstGuidObj, final Object srcParam, final Object dstParam)
            throws Throwable {
        final String dstGuidStr = handles.uuidString(dstGuidObj);
        final float srcMin = (float) handles.paramSourceGetMin.invokeExact(srcParam);
        final float srcMax = (float) handles.paramSourceGetMax.invokeExact(srcParam);
        final float dstMin = (float) handles.paramSourceGetMin.invokeExact(dstParam);
        final float dstMax = (float) handles.paramSourceGetMax.invokeExact(dstParam);
        // Verified host handle returns List<Object> of morph targets.
        @SuppressWarnings("unchecked")
        final List<Object> targets = (List<Object>) handles.morphSetGetTargets.invokeExact(morphSet);
        if (targets == null) {
            return;
        }
        for (final Object target : targets) {
            if (dstGuidStr.equals(handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target)))) {
                final Float current = (Float) handles.morphTargetGetKeyValue.invokeExact(target);
                if (current != null) {
                    final float mapped =
                            MirrorParameterMapper.mapKeyValue(current, srcMin, srcMax, dstMin, dstMax, true);
                    if (handles.morphTargetSetParamAndKey != null) {
                        handles.morphTargetSetParamAndKey.invokeExact(target, dstGuidObj, Float.valueOf(mapped));
                    } else if (handles.morphTargetBind5000 != null) {
                        final Object keyform = handles.morphTargetGetKeyform.invokeExact(target);
                        handles.morphTargetBind5000.invokeExact(target, dstGuidObj, Float.valueOf(mapped), keyform);
                    } else {
                        throw new IllegalStateException(
                                "Neither morphTargetSetParamAndKey nor morphTargetBind5000 is bound");
                    }
                }
            }
        }
    }
}
