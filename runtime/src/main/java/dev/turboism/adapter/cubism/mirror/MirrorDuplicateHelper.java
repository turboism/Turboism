package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.mesh.MeshMirrorGeometry;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceBridge;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredRequest;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredResult;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Mirrored duplication and counterpart parameter/object materialization for {@link NativeMirrorOperations}.
 */
final class MirrorDuplicateHelper {

    private static final int APPEND_INDEX = -1;

    private final CubismMirrorHostHandles handles;
    private final NativeMirrorOperations ops;
    private final MirrorPoseAndParamSupport poseParam;
    private final MirrorFormSyncHelper formSync;

    MirrorDuplicateHelper(
            final CubismMirrorHostHandles handles,
            final NativeMirrorOperations ops,
            final MirrorPoseAndParamSupport poseParam,
            final MirrorFormSyncHelper formSync) {
        this.handles = handles;
        this.ops = ops;
        this.poseParam = poseParam;
        this.formSync = formSync;
    }

    DuplicateMirroredResult executeDuplicateMirrored(
            final DuplicateMirroredRequest request,
            final Object modelSource,
            final Object sourceA,
            final MirrorObjectKind kind,
            final Object groupUndo)
            throws Throwable {
        return executeDuplicateMirrored(request, modelSource, sourceA, kind, groupUndo, new ArrayList<>());
    }

    DuplicateMirroredResult executeDuplicateMirrored(
            final DuplicateMirroredRequest request,
            final Object modelSource,
            final Object sourceA,
            final MirrorObjectKind kind,
            final Object groupUndo,
            final List<String> createdParams)
            throws Throwable {
        final List<MirrorParameterRule> resolvedRules =
                materializeCounterpartParameters(modelSource, request.parameterRules(), groupUndo, createdParams);

        final Object copyB = handles.deepDuplicate(sourceA);
        assignUniqueIdAndName(modelSource, copyB, kind, request.mirroredName());

        final Object targetPart = resolveTargetPart(modelSource, sourceA, request.targetPartId());
        if (targetPart != null) {
            // PartHandler.addPartChild registers and undoes both Part membership and CModelSource ownership.
            final Object partHandler = handles.partGetHandler.invokeExact(targetPart);
            final Object addPartUndo = handles.partHandlerAddChild.invokeExact(partHandler, copyB, APPEND_INDEX);
            ops.appendUndo(groupUndo, addPartUndo);
        } else {
            final Object modelHandler = handles.modelSourceGetHandler.invokeExact(modelSource);
            final Object addObjUndo =
                    handles.modelHandlerAddControllable.invokeExact(modelHandler, copyB, APPEND_INDEX);
            ops.appendUndo(groupUndo, addObjUndo);
        }

        final float[] sourceCanvasBase = poseParam.canvasBasePositions(modelSource, sourceA);
        final float[] canvasCenter = handles.canvasCenter(modelSource);
        final MeshMirrorGeometry.Line axisLine = MirrorGeometryMath.resolveAxisLine(
                request.axis(), canvasCenter[0], canvasCenter[1], sourceCanvasBase, null);

        formSync.mirrorSourceBaseGeometry(sourceA, copyB, kind, axisLine, request);
        formSync.remapClonedBindings(modelSource, copyB, resolvedRules);

        final TopologyCheckResult topology = buildDuplicateTopology(sourceA, kind, request.axis());
        final MirrorRelationTarget targetA = ops.toTarget(sourceA);
        final MirrorRelationTarget targetB = ops.toTarget(copyB);
        final MirrorRelationDefinition tempDefinition = new MirrorRelationDefinition(
                "dup-init",
                request.modelGuid(),
                request.mirroredName(),
                kind,
                targetA.objectGuid(),
                targetB.objectGuid(),
                targetA.objectId(),
                targetB.objectId(),
                request.targetPartId(),
                request.axis(),
                topology.vertexMapAtoB(),
                resolvedRules,
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                false,
                request.channels(),
                true);

        final NativeMirrorOperations.RelationBasis dupBasis = buildDuplicateBasis(
                modelSource,
                sourceA,
                copyB,
                kind,
                axisLine,
                sourceCanvasBase,
                request.axis().mirrorPosition());
        formSync.reconcileGridAndForms(
                modelSource,
                tempDefinition,
                sourceA,
                copyB,
                MirrorDirection.LEFT_TO_RIGHT,
                dupBasis,
                groupUndo,
                new ArrayList<>());

        ModelInstanceCoalesceBridge.invalidateCurrentThread();
        return new DuplicateMirroredResult(
                true,
                "Created mirrored partner " + targetB.displayName() + ".",
                targetB.objectGuid(),
                targetB.objectId(),
                targetB.displayName(),
                resolvedRules,
                topology.vertexMapAtoB());
    }

    NativeMirrorOperations.RelationBasis buildDuplicateBasis(
            final Object modelSource,
            final Object sourceA,
            final Object copyB,
            final MirrorObjectKind kind,
            final MeshMirrorGeometry.Line axisLine,
            final float[] sourceCanvasBase,
            final boolean mirrorPosition) {
        final float baseAngleA = ops.readBaseRotationFormAngle(sourceA, kind);
        if (mirrorPosition) {
            return new NativeMirrorOperations.RelationBasis(
                    axisLine,
                    sourceCanvasBase,
                    poseParam.canvasBasePositions(modelSource, copyB),
                    baseAngleA,
                    baseAngleA);
        }
        final float[] shift = MirrorGeometryMath.reflectedCentroidShift(axisLine, sourceCanvasBase);
        final float[] shiftedBaseB = MirrorGeometryMath.translatePoints(sourceCanvasBase, shift[0], shift[1]);
        return new NativeMirrorOperations.RelationBasis(
                axisLine, sourceCanvasBase, shiftedBaseB, baseAngleA, baseAngleA);
    }

    private TopologyCheckResult buildDuplicateTopology(
            final Object sourceA, final MirrorObjectKind kind, final MirrorAxisSpec axis) throws Throwable {
        return switch (kind) {
            case ART_MESH -> {
                final float[] pos = (float[]) handles.artMeshGetPositions.invokeExact(sourceA);
                final int[] idx = (int[]) handles.artMeshGetIndices.invokeExact(sourceA);
                final int vertices = pos == null ? 0 : pos.length / 2;
                final int triangles = idx == null ? 0 : idx.length / 3;
                final List<Integer> identity = new ArrayList<>(vertices);
                for (int i = 0; i < vertices; i++) {
                    identity.add(i);
                }
                yield new TopologyCheckResult(
                        true,
                        "Mirrored ArtMesh duplicate verified (" + vertices + " vertices, " + triangles + " triangles).",
                        "",
                        vertices,
                        vertices,
                        0,
                        0,
                        triangles,
                        triangles,
                        0,
                        0,
                        List.copyOf(identity));
            }
            case WARP_DEFORMER -> {
                final int rows = (int) handles.warpGetRow.invokeExact(sourceA);
                final int cols = (int) handles.warpGetCol.invokeExact(sourceA);
                final boolean quad = (boolean) handles.warpIsQuadTransform.invokeExact(sourceA);
                final int points = (rows + 1) * (cols + 1);
                yield MirrorTopologyValidator.validateWarpDeformer(
                        rows, cols, quad, points, rows, cols, quad, points, axis);
            }
            case ROTATION_DEFORMER -> MirrorTopologyValidator.validateRotationDeformer(true, true);
        };
    }

    private List<MirrorParameterRule> materializeCounterpartParameters(
            final Object modelSource,
            final List<MirrorParameterRule> requestedRules,
            final Object groupUndo,
            final List<String> createdParamsOut)
            throws Throwable {
        final List<MirrorParameterRule> resolved = new ArrayList<>(requestedRules.size());
        boolean createdAny = false;
        for (final MirrorParameterRule rule : requestedRules) {
            if (rule.mode() != MirrorParameterMode.CREATE_COUNTERPART) {
                resolved.add(rule);
                continue;
            }
            final Object srcParam = handles.findParameterById(modelSource, rule.sourceParameterId());
            if (srcParam == null) {
                resolved.add(MirrorParameterRule.sameParameter(
                        rule.sourceParameterId(), rule.invertValues(), rule.blendShape()));
                continue;
            }
            final String desiredId = rule.targetParameterId().isBlank()
                    ? MirrorParameterMapper.suggestCounterpart(rule.sourceParameterId())
                            .orElse(rule.sourceParameterId() + "_Mirror")
                    : rule.targetParameterId();
            final Object existingTarget = handles.findParameterById(modelSource, desiredId);
            if (existingTarget != null) {
                resolved.add(MirrorParameterRule.existingCounterpart(
                        rule.sourceParameterId(), desiredId, rule.invertValues(), rule.blendShape()));
                continue;
            }
            final String uniqueId = uniqueParameterId(modelSource, desiredId);
            final String newName = rule.newParameterName().isBlank()
                    ? MirrorParameterMapper.suggestCounterpart(
                                    (String) handles.paramSourceGetName.invokeExact(srcParam))
                            .orElse(uniqueId)
                    : rule.newParameterName();
            createCounterpartParameter(modelSource, srcParam, uniqueId, newName, groupUndo);
            createdParamsOut.add(uniqueId);
            createdAny = true;
            resolved.add(new MirrorParameterRule(
                    rule.sourceParameterId(),
                    uniqueId,
                    MirrorParameterMode.EXISTING_COUNTERPART,
                    rule.invertValues(),
                    newName,
                    rule.newMinValue(),
                    rule.newDefaultValue(),
                    rule.newMaxValue(),
                    rule.blendShape()));
        }
        if (createdAny) {
            handles.modelSourceUpdateParamInstanceKeepValue.invokeExact(modelSource);
        }
        return List.copyOf(resolved);
    }

    Object createCounterpartParameter(
            final Object modelSource,
            final Object templateParam,
            final String newId,
            final String newName,
            final Object groupUndo)
            throws Throwable {
        final Object newParam = HostHandleBinder.newInstance(handles.paramSourceCtor);
        handles.paramSourceSetId.invokeExact(newParam, HostHandleBinder.newInstance(handles.paramIdCtor, newId));
        handles.paramSourceSetGuid.invokeExact(
                newParam, HostHandleBinder.newInstance(handles.paramGuidCtor, UUID.randomUUID()));
        handles.paramSourceSetName.invokeExact(newParam, newName);
        handles.paramSourceSetMin.invokeExact(newParam, (float) handles.paramSourceGetMin.invokeExact(templateParam));
        handles.paramSourceSetMax.invokeExact(newParam, (float) handles.paramSourceGetMax.invokeExact(templateParam));
        handles.paramSourceSetDefault.invokeExact(
                newParam, (float) handles.paramSourceGetDefault.invokeExact(templateParam));
        handles.paramSourceSetRepeat.invokeExact(
                newParam, (boolean) handles.paramSourceIsRepeat.invokeExact(templateParam));
        handles.paramSourceSetParamType.invokeExact(
                newParam, handles.paramSourceGetParamType.invokeExact(templateParam));

        Object group = handles.paramSourceGetParentGroup.invokeExact(templateParam);
        if (group == null) {
            group = handles.modelSourceGetRootParameterGroup.invokeExact(modelSource);
        }
        final Object modelHandler = handles.modelSourceGetHandler.invokeExact(modelSource);
        final Object undoable =
                handles.modelHandlerAddParameter.invokeExact(modelHandler, group, newParam, APPEND_INDEX);
        ops.appendUndo(groupUndo, undoable);
        return newParam;
    }

    private void assignUniqueIdAndName(
            final Object modelSource, final Object copyB, final MirrorObjectKind kind, final String mirroredName)
            throws Throwable {
        final String baseId = handles.idString(handles.controllableGetId.invokeExact(copyB));
        final String suggested =
                MirrorParameterMapper.suggestCounterpart(baseId).orElse(baseId + "_Mirror");
        final String uniqueId = uniqueObjectId(modelSource, suggested);
        if (kind == MirrorObjectKind.ART_MESH) {
            handles.drawableSetId.invokeExact(copyB, HostHandleBinder.newInstance(handles.drawableIdCtor, uniqueId));
        } else {
            handles.deformerSetId.invokeExact(copyB, HostHandleBinder.newInstance(handles.deformerIdCtor, uniqueId));
        }
        handles.controllableSetLocalName.invokeExact(copyB, mirroredName);
    }

    private String uniqueObjectId(final Object modelSource, final String baseId) throws Throwable {
        final Set<String> used = new HashSet<>();
        // Verified host handle returns List<Object> of controllable model objects.
        @SuppressWarnings("unchecked")
        final List<Object> objects = (List<Object>) handles.modelSourceGetAllObjects.invokeExact(modelSource);
        if (objects != null) {
            for (final Object obj : objects) {
                used.add(handles.idString(handles.controllableGetId.invokeExact(obj)));
            }
        }
        return makeUnique(baseId, used);
    }

    String uniqueParameterId(final Object modelSource, final String baseId) throws Throwable {
        final Set<String> used = new HashSet<>();
        final Object paramSet = handles.modelSourceGetParameterSourceSet.invokeExact(modelSource);
        if (paramSet != null) {
            // Verified host handle returns List<Object> of parameter sources.
            @SuppressWarnings("unchecked")
            final List<Object> sources = (List<Object>) handles.paramSetGetSources.invokeExact(paramSet);
            if (sources != null) {
                for (final Object param : sources) {
                    used.add(handles.idString(handles.paramSourceGetId.invokeExact(param)));
                }
            }
        }
        return makeUnique(baseId, used);
    }

    static String makeUnique(final String candidate, final Set<String> used) {
        final String sanitized = candidate.replaceAll("[^A-Za-z0-9_]", "_");
        final String base = sanitized.isEmpty() ? "MirrorObj" : sanitized;
        if (!used.contains(base)) {
            return base;
        }
        int suffix = 2;
        while (used.contains(base + "_" + suffix)) {
            suffix++;
        }
        return base + "_" + suffix;
    }

    private Object resolveTargetPart(
            final Object modelSource, final Object sourceA, final Optional<PartId> targetPartId) throws Throwable {
        if (targetPartId != null && targetPartId.isPresent()) {
            final Object found =
                    handles.findPartById(modelSource, targetPartId.get().value());
            if (found != null) {
                return found;
            }
        }
        final Object sourceParent = handles.controllableGetParent.invokeExact(sourceA);
        if (sourceParent != null) {
            return sourceParent;
        }
        return handles.modelSourceGetRootPart.invokeExact(modelSource);
    }
}
