package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceBridge;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Parameter mapping, grid/vertex index resolution, pose evaluation, and per-relation sync caches
 * for {@link NativeMirrorOperations}.
 */
final class MirrorPoseAndParamSupport {

    private static final float KEY_MATCH_EPSILON = MirrorGridIndex.KEY_MATCH_EPSILON;

    private final CubismMirrorHostHandles handles;
    private final NativeMirrorOperations ops;

    MirrorPoseAndParamSupport(final CubismMirrorHostHandles handles, final NativeMirrorOperations ops) {
        this.handles = handles;
        this.ops = ops;
    }

    Map<String, DirectedParamMapping> buildDirectedParamMap(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final MirrorDirection direction,
            final Object groupUndo,
            final List<MirrorParameterRule> autoAddedOut,
            final NativeMirrorOperations.ParameterIndex paramIndex)
            throws Throwable {
        final Map<String, DirectedParamMapping> map =
                buildExistingDirectedParamMap(modelSource, definition, direction, paramIndex);
        final List<MirrorBoundParameterInfo> srcBound = readBoundParameters(modelSource, srcObj, paramIndex);
        List<MirrorBoundParameterInfo> allParams = null;
        boolean createdAny = false;

        for (final MirrorBoundParameterInfo bound : srcBound) {
            if (map.containsKey(bound.parameterGuid())) {
                continue;
            }
            if (allParams == null) {
                allParams = paramIndex != null ? paramIndex.allParameters(ops) : readAllParameters(modelSource);
            }
            final MirrorParameterRule autoRule = MirrorParameterMapper.buildDefaultRule(
                    bound,
                    allParams,
                    definition.defaultParamPolicy(),
                    definition.axis(),
                    definition.defaultInvertNewParams());
            final MirrorParameterRule materialized;
            if (autoRule.mode() == MirrorParameterMode.CREATE_COUNTERPART) {
                final Object srcParam = findParameterById(modelSource, bound.parameterId(), paramIndex);
                if (srcParam != null) {
                    final String uniqueId = paramIndex != null
                            ? MirrorDuplicateHelper.makeUnique(autoRule.targetParameterId(), paramIndex.byId.keySet())
                            : ops.duplicateHelper().uniqueParameterId(modelSource, autoRule.targetParameterId());
                    final String name = autoRule.newParameterName().isBlank() ? uniqueId : autoRule.newParameterName();
                    final Object createdParam = ops.duplicateHelper()
                            .createCounterpartParameter(modelSource, srcParam, uniqueId, name, groupUndo);
                    if (paramIndex != null && createdParam != null) {
                        paramIndex.register(
                                uniqueId,
                                handles.uuidString(handles.paramSourceGetGuid.invokeExact(createdParam)),
                                createdParam);
                        allParams = null;
                    }
                    createdAny = true;
                    materialized = new MirrorParameterRule(
                            bound.parameterId(),
                            uniqueId,
                            MirrorParameterMode.CREATE_COUNTERPART,
                            autoRule.invertValues(),
                            name,
                            bound.minValue(),
                            bound.defaultValue(),
                            bound.maxValue(),
                            bound.blendShape());
                } else {
                    materialized = autoRule;
                }
            } else {
                materialized = autoRule;
            }

            autoAddedOut.add(normalizeRuleToLeftToRight(materialized, direction));

            final DirectedParamMapping entry = resolveSingleDirectedMapping(
                    modelSource,
                    bound.parameterId(),
                    materialized.mode() == MirrorParameterMode.SAME_PARAMETER
                            ? bound.parameterId()
                            : materialized.targetParameterId(),
                    materialized.mode() == MirrorParameterMode.UNMAPPED,
                    materialized.invertValues(),
                    paramIndex);
            if (entry != null) {
                map.put(entry.srcParamGuidStr, entry);
            }
        }
        if (createdAny) {
            handles.modelSourceUpdateParamInstanceKeepValue.invokeExact(modelSource);
        }
        return map;
    }

    static MirrorParameterRule normalizeRuleToLeftToRight(
            final MirrorParameterRule directedRule, final MirrorDirection direction) {
        if (direction == MirrorDirection.LEFT_TO_RIGHT
                || directedRule.mode() == MirrorParameterMode.SAME_PARAMETER
                || directedRule.mode() == MirrorParameterMode.UNMAPPED) {
            return directedRule;
        }
        return new MirrorParameterRule(
                directedRule.targetParameterId(),
                directedRule.sourceParameterId(),
                MirrorParameterMode.EXISTING_COUNTERPART,
                directedRule.invertValues(),
                directedRule.newParameterName(),
                directedRule.newMinValue(),
                directedRule.newDefaultValue(),
                directedRule.newMaxValue(),
                directedRule.blendShape());
    }

    static List<MirrorParameterRule> mergeRules(
            final List<MirrorParameterRule> base, final List<MirrorParameterRule> added) {
        if (added.isEmpty()) {
            return base;
        }
        final Map<String, MirrorParameterRule> merged = new LinkedHashMap<>();
        for (final MirrorParameterRule r : base) {
            merged.put(r.sourceParameterId(), r);
        }
        for (final MirrorParameterRule r : added) {
            merged.putIfAbsent(r.sourceParameterId(), r);
        }
        return List.copyOf(merged.values());
    }

    Map<String, DirectedParamMapping> resolveFastDirectedParamMap(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final MirrorDirection direction,
            final NativeMirrorOperations.SessionSyncCache sessionCache)
            throws Throwable {
        if (sessionCache != null) {
            final RelationSyncCache relationCache = sessionCache.relationCache(definition.relationId());
            final Map<String, DirectedParamMapping> cached = relationCache.paramMap(direction);
            if (cached != null) {
                return cached;
            }
            final NativeMirrorOperations.ParameterIndex paramIndex = sessionCache.parameterIndex(ops, modelSource);
            final Map<String, DirectedParamMapping> built =
                    buildFastDirectedParamMap(modelSource, definition, srcObj, direction, paramIndex);
            relationCache.setParamMap(direction, built);
            return built;
        }
        final NativeMirrorOperations.ParameterIndex paramIndex = indexParameters(modelSource);
        return buildFastDirectedParamMap(modelSource, definition, srcObj, direction, paramIndex);
    }

    Map<String, DirectedParamMapping> buildFastDirectedParamMap(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final MirrorDirection direction,
            final NativeMirrorOperations.ParameterIndex paramIndex)
            throws Throwable {
        final Map<String, DirectedParamMapping> map =
                buildExistingDirectedParamMap(modelSource, definition, direction, paramIndex);
        final List<MirrorBoundParameterInfo> srcBound = readBoundParameters(modelSource, srcObj, paramIndex);
        boolean needsAllParams = false;
        for (final MirrorBoundParameterInfo bound : srcBound) {
            if (!map.containsKey(bound.parameterGuid())) {
                needsAllParams = true;
                break;
            }
        }
        if (!needsAllParams) {
            return map;
        }
        final List<MirrorBoundParameterInfo> allParams =
                paramIndex != null ? paramIndex.allParameters(ops) : readAllParameters(modelSource);
        for (final MirrorBoundParameterInfo bound : srcBound) {
            if (map.containsKey(bound.parameterGuid())) {
                continue;
            }
            final MirrorParameterRule inferred = MirrorParameterMapper.buildDefaultRule(
                    bound,
                    allParams,
                    definition.defaultParamPolicy(),
                    definition.axis(),
                    definition.defaultInvertNewParams());
            if (inferred.mode() == MirrorParameterMode.CREATE_COUNTERPART) {
                continue;
            }
            final String dstId = inferred.mode() == MirrorParameterMode.SAME_PARAMETER
                    ? bound.parameterId()
                    : inferred.targetParameterId();
            final DirectedParamMapping entry = resolveSingleDirectedMapping(
                    modelSource,
                    bound.parameterId(),
                    dstId,
                    inferred.mode() == MirrorParameterMode.UNMAPPED,
                    inferred.invertValues(),
                    paramIndex);
            if (entry != null) {
                map.put(entry.srcParamGuidStr, entry);
            }
        }
        return map;
    }

    Map<String, DirectedParamMapping> buildExistingDirectedParamMap(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final MirrorDirection direction,
            final NativeMirrorOperations.ParameterIndex paramIndex)
            throws Throwable {
        final Map<String, DirectedParamMapping> map = new HashMap<>();
        for (final MirrorParameterRule rule : definition.parameterRules()) {
            final String srcId;
            final String dstId;
            final boolean ignored = rule.mode() == MirrorParameterMode.UNMAPPED;
            if (direction == MirrorDirection.LEFT_TO_RIGHT) {
                srcId = rule.sourceParameterId();
                dstId = rule.mode() == MirrorParameterMode.SAME_PARAMETER ? srcId : rule.targetParameterId();
            } else {
                srcId = rule.mode() == MirrorParameterMode.SAME_PARAMETER
                        ? rule.sourceParameterId()
                        : rule.targetParameterId();
                dstId = rule.sourceParameterId();
            }
            if (srcId == null || srcId.isBlank()) {
                continue;
            }
            final DirectedParamMapping entry =
                    resolveSingleDirectedMapping(modelSource, srcId, dstId, ignored, rule.invertValues(), paramIndex);
            if (entry != null) {
                map.put(entry.srcParamGuidStr, entry);
            }
        }
        return map;
    }

    DirectedParamMapping resolveSingleDirectedMapping(
            final Object modelSource,
            final String srcParamId,
            final String dstParamId,
            final boolean ignored,
            final boolean invert,
            final NativeMirrorOperations.ParameterIndex paramIndex)
            throws Throwable {
        final Object srcParam = findParameterById(modelSource, srcParamId, paramIndex);
        if (srcParam == null) {
            return null;
        }
        final Object srcGuidObj = handles.paramSourceGetGuid.invokeExact(srcParam);
        final String srcGuidStr = handles.uuidString(srcGuidObj);
        if (ignored) {
            return new DirectedParamMapping(srcGuidStr, null, "", 0f, 1f, 0f, 1f, false, true);
        }
        final Object dstParam = findParameterById(modelSource, dstParamId, paramIndex);
        if (dstParam == null) {
            return null;
        }
        final Object dstGuidObj = handles.paramSourceGetGuid.invokeExact(dstParam);
        final String dstGuidStr = handles.uuidString(dstGuidObj);
        return new DirectedParamMapping(
                srcGuidStr,
                dstGuidObj,
                dstGuidStr,
                (float) handles.paramSourceGetMin.invokeExact(srcParam),
                (float) handles.paramSourceGetMax.invokeExact(srcParam),
                (float) handles.paramSourceGetMin.invokeExact(dstParam),
                (float) handles.paramSourceGetMax.invokeExact(dstParam),
                invert,
                false);
    }

    Object findParameterById(
            final Object modelSource, final String paramId, final NativeMirrorOperations.ParameterIndex paramIndex) {
        if (paramId == null || paramId.isBlank()) {
            return null;
        }
        return paramIndex != null ? paramIndex.findById(paramId) : handles.findParameterById(modelSource, paramId);
    }

    Object findParameterByGuid(
            final Object modelSource, final String paramGuid, final NativeMirrorOperations.ParameterIndex paramIndex) {
        if (paramGuid == null || paramGuid.isBlank()) {
            return null;
        }
        return paramIndex != null
                ? paramIndex.findByGuid(paramGuid)
                : handles.findParameterByGuidString(modelSource, paramGuid);
    }

    static float mapKey(final float value, final DirectedParamMapping mapping) {
        return MirrorParameterMapper.mapKeyValue(
                value, mapping.srcMin, mapping.srcMax, mapping.dstMin, mapping.dstMax, mapping.invert);
    }

    static List<Float> mapSortedKeyList(final List<Float> srcKeys, final DirectedParamMapping mapping) {
        if (srcKeys == null || srcKeys.isEmpty()) {
            return List.of();
        }
        final List<Float> mapped = new ArrayList<>(srcKeys.size());
        for (final Float k : srcKeys) {
            if (k != null) {
                mapped.add(mapKey(k, mapping));
            }
        }
        mapped.sort(Comparator.naturalOrder());
        final List<Float> unique = new ArrayList<>(mapped.size());
        for (final float val : mapped) {
            if (unique.isEmpty() || Math.abs(unique.get(unique.size() - 1) - val) > KEY_MATCH_EPSILON) {
                unique.add(val);
            }
        }
        return unique;
    }

    boolean syncBindingKeys(final Object dstGrid, final Object dstParamGuidObj, final List<Float> expectedKeys)
            throws Throwable {
        final Object existingBinding = handles.gridFindBinding.invokeExact(dstGrid, dstParamGuidObj);
        final List<Float> existingKeys = new ArrayList<>();
        if (existingBinding != null) {
            // Verified host handle returns List<Float> of existing binding key values.
            @SuppressWarnings("unchecked")
            final List<Float> raw = (List<Float>) handles.bindingGetKeys.invokeExact(existingBinding);
            if (raw != null) {
                existingKeys.addAll(raw);
            }
        }
        boolean mutated = false;
        for (final float targetKey : expectedKeys) {
            if (!containsNear(existingKeys, targetKey)) {
                handles.gridAddKey.invokeExact(dstGrid, targetKey, dstParamGuidObj);
                mutated = true;
            }
        }
        for (final float currentKey : existingKeys) {
            if (!containsNear(expectedKeys, currentKey)) {
                handles.gridRemoveKey.invokeExact(dstGrid, currentKey, dstParamGuidObj);
                mutated = true;
            }
        }
        return mutated;
    }

    static boolean containsNear(final List<Float> values, final float target) {
        for (final float v : values) {
            if (Math.abs(v - target) <= KEY_MATCH_EPSILON) {
                return true;
            }
        }
        return false;
    }

    static boolean isManagedDestinationParam(
            final Map<String, DirectedParamMapping> mappings, final String dstGuidStr) {
        for (final DirectedParamMapping mapping : mappings.values()) {
            if (!mapping.ignored && dstGuidStr.equals(mapping.dstParamGuidStr)) {
                return true;
            }
        }
        return false;
    }

    MirrorGridIndex resolveGridIndex(
            final Object ownerObj,
            final Object gridSource,
            final String relationId,
            final MirrorDirection direction,
            final boolean isSource,
            final NativeMirrorOperations.SessionSyncCache sessionCache)
            throws Throwable {
        if (sessionCache != null) {
            final RelationSyncCache relationCache = sessionCache.relationCache(relationId);
            final MirrorGridIndex cached =
                    isSource ? relationCache.srcGridIndex(direction) : relationCache.dstGridIndex(direction);
            if (cached != null) {
                return cached;
            }
            final MirrorGridIndex built = MirrorGridIndex.build(readGridEntries(ownerObj, gridSource));
            if (isSource) {
                relationCache.setSrcGridIndex(direction, built);
            } else {
                relationCache.setDstGridIndex(direction, built);
            }
            return built;
        }
        return MirrorGridIndex.build(readGridEntries(ownerObj, gridSource));
    }

    private List<MirrorGridIndex.GridFormEntry> readGridEntries(final Object ownerObj, final Object gridSource)
            throws Throwable {
        // Verified host handle returns List<Object> of grid keyforms.
        @SuppressWarnings("unchecked")
        final List<Object> onGrid = (List<Object>) handles.gridGetKeyformsOnGrid.invokeExact(gridSource);
        if (onGrid == null || onGrid.isEmpty()) {
            return List.of();
        }
        final List<MirrorGridIndex.GridFormEntry> entries = new ArrayList<>(onGrid.size());
        for (final Object item : onGrid) {
            final Object accessKey = handles.keyformOnGridGetAccessKey.invokeExact(item);
            final Object formGuidObj = handles.keyformOnGridGetFormGuid.invokeExact(item);
            final Object form = handles.controllableGetKeyFormByGuid.invokeExact(ownerObj, formGuidObj);
            if (form == null) {
                continue;
            }
            final Map<String, Float> coords = new LinkedHashMap<>();
            if (accessKey != null) {
                // Verified host handle returns List<Object> of parameter-key coordinates.
                @SuppressWarnings("unchecked")
                final List<Object> keyList = (List<Object>) handles.accessKeyGetList.invokeExact(accessKey);
                if (keyList != null) {
                    for (final Object kop : keyList) {
                        final String pGuid = handles.uuidString(handles.keyOnParamGetParamGuid.invokeExact(kop));
                        final float val = (float) handles.keyOnParamGetValue.invokeExact(kop);
                        coords.put(pGuid, val);
                    }
                }
            }
            entries.add(new MirrorGridIndex.GridFormEntry(handles.uuidString(formGuidObj), form, coords));
        }
        return entries;
    }

    static Map<String, Float> mapGridCoordinates(
            final Map<String, Float> srcCoords, final Map<String, DirectedParamMapping> mapping) {
        final Map<String, Float> out = new LinkedHashMap<>();
        for (final Map.Entry<String, Float> entry : srcCoords.entrySet()) {
            final DirectedParamMapping pm = mapping.get(entry.getKey());
            if (pm != null && !pm.ignored) {
                out.put(pm.dstParamGuidStr, mapKey(entry.getValue(), pm));
            }
        }
        return out;
    }

    int[] resolveWarpVertexMap(
            final MirrorRelationDefinition definition,
            final MirrorDirection direction,
            final int rows,
            final int cols,
            final int pointCount) {
        final List<Integer> stored = definition.vertexMapAtoB();
        if (stored.size() != pointCount) {
            return definition.axis().mirrorPosition()
                    ? MirrorGeometryMath.warpGridMirrorMap(
                            rows, cols, definition.axis().isPrimarilyVertical())
                    : MirrorGeometryMath.identityMap(pointCount);
        }
        return resolveVertexMap(definition, direction, pointCount);
    }

    int[] resolveVertexMap(
            final MirrorRelationDefinition definition, final MirrorDirection direction, final int vertexCount) {
        final List<Integer> stored = definition.vertexMapAtoB();
        if (stored.size() != vertexCount) {
            final int[] identity = new int[vertexCount];
            for (int i = 0; i < vertexCount; i++) {
                identity[i] = i;
            }
            return identity;
        }
        final int[] map = new int[vertexCount];
        for (int i = 0; i < vertexCount; i++) {
            map[i] = stored.get(i);
        }
        return direction == MirrorDirection.LEFT_TO_RIGHT ? map : MirrorGeometryMath.invertBijection(map);
    }

    Object resolveParentTransform(final Object model, final Object controllableSource) throws Throwable {
        if (model == null || controllableSource == null) {
            return null;
        }
        final Object parentDeformerGuid = handles.controllableGetTargetDeformerGuid.invokeExact(controllableSource);
        if (parentDeformerGuid == null) {
            return null;
        }
        return handles.modelGetDeformerTransform.invokeExact(model, parentDeformerGuid);
    }

    /** Computes ancestor-bound parameter overrides whose target pose value differs from the live model. */
    static Map<String, Float> computePoseOverrides(
            final Map<String, Float> desiredPose,
            final Set<String> ancestorParamGuids,
            final Map<String, Float> liveValues) {
        if (desiredPose == null
                || desiredPose.isEmpty()
                || ancestorParamGuids == null
                || ancestorParamGuids.isEmpty()) {
            return Map.of();
        }
        final Map<String, Float> overrides = new LinkedHashMap<>();
        for (final Map.Entry<String, Float> entry : desiredPose.entrySet()) {
            final String paramGuid = entry.getKey();
            final Float desired = entry.getValue();
            if (desired == null || !ancestorParamGuids.contains(paramGuid)) {
                continue;
            }
            final Float live = liveValues.get(paramGuid);
            if (live == null || Math.abs(live - desired) > KEY_MATCH_EPSILON) {
                overrides.put(paramGuid, desired);
            }
        }
        return overrides.isEmpty() ? Map.of() : overrides;
    }

    Set<String> collectAncestorBoundParamGuids(final Object modelSource, final Object controllableSource)
            throws Throwable {
        return collectAncestorBoundParamGuids(modelSource, controllableSource, null);
    }

    Set<String> collectAncestorBoundParamGuids(
            final Object modelSource, final Object controllableSource, final Map<String, Object> objects)
            throws Throwable {
        if (modelSource == null || controllableSource == null) {
            return Set.of();
        }
        Object parentGuidObj = handles.controllableGetTargetDeformerGuid.invokeExact(controllableSource);
        if (parentGuidObj == null) {
            return Set.of();
        }
        final Set<String> paramGuids = new HashSet<>();
        final Set<String> visitedDeformers = new HashSet<>();
        while (parentGuidObj != null) {
            final String parentGuidStr = handles.uuidString(parentGuidObj);
            if (parentGuidStr.isBlank() || !visitedDeformers.add(parentGuidStr)) {
                break;
            }
            final Object parentObj =
                    objects == null ? handles.findObjectByGuid(modelSource, parentGuidStr) : objects.get(parentGuidStr);
            if (parentObj == null) {
                break;
            }
            final Object grid = handles.controllableGetKeyformGridSource.invokeExact(parentObj);
            if (grid != null) {
                // Verified host handle returns List<Object> of grid parameter bindings.
                @SuppressWarnings("unchecked")
                final List<Object> bindings = (List<Object>) handles.gridGetBindings.invokeExact(grid);
                if (bindings != null) {
                    for (final Object binding : bindings) {
                        final String guid = handles.uuidString(handles.bindingGetParamGuid.invokeExact(binding));
                        if (!guid.isBlank()) {
                            paramGuids.add(guid);
                        }
                    }
                }
            }
            final Object morphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(parentObj);
            if (morphSet != null) {
                // Verified host handle returns List<Object> of morph targets.
                @SuppressWarnings("unchecked")
                final List<Object> targets = (List<Object>) handles.morphSetGetTargets.invokeExact(morphSet);
                if (targets != null) {
                    for (final Object target : targets) {
                        final String guid = handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target));
                        if (!guid.isBlank()) {
                            paramGuids.add(guid);
                        }
                    }
                }
            }
            parentGuidObj = handles.controllableGetTargetDeformerGuid.invokeExact(parentObj);
        }
        return paramGuids;
    }

    PoseEvaluator preparePoseEvaluator(
            final Object modelSource,
            final Object srcObj,
            final Object dstObj,
            final Map<String, Float> srcPose,
            final Map<String, Float> dstPose)
            throws Throwable {
        return preparePoseEvaluator(modelSource, srcObj, dstObj, srcPose, dstPose, (Map<String, Object>) null);
    }

    PoseEvaluator preparePoseEvaluator(
            final Object modelSource,
            final Object srcObj,
            final Object dstObj,
            final Map<String, Float> srcPose,
            final Map<String, Float> dstPose,
            final Map<String, Object> objectsByGuid)
            throws Throwable {
        final Set<String> srcAncestorParams = (srcPose == null || srcPose.isEmpty())
                ? Set.of()
                : collectAncestorBoundParamGuids(modelSource, srcObj, objectsByGuid);
        final Set<String> dstAncestorParams = (dstPose == null || dstPose.isEmpty())
                ? Set.of()
                : collectAncestorBoundParamGuids(modelSource, dstObj, objectsByGuid);
        return preparePoseEvaluator(
                modelSource, srcObj, dstObj, srcPose, dstPose, srcAncestorParams, dstAncestorParams);
    }

    PoseEvaluator preparePoseEvaluator(
            final Object modelSource,
            final Object srcObj,
            final Object dstObj,
            final Map<String, Float> srcPose,
            final Map<String, Float> dstPose,
            final Set<String> srcAncestorParams,
            final Set<String> dstAncestorParams)
            throws Throwable {
        final Set<String> candidateGuids = new HashSet<>();
        if (srcPose != null) {
            for (final String guid : srcPose.keySet()) {
                if (srcAncestorParams.contains(guid)) {
                    candidateGuids.add(guid);
                }
            }
        }
        if (dstPose != null) {
            for (final String guid : dstPose.keySet()) {
                if (dstAncestorParams.contains(guid)) {
                    candidateGuids.add(guid);
                }
            }
        }
        if (candidateGuids.isEmpty()) {
            return new PoseEvaluator(modelSource, srcObj, dstObj, null, 0, Map.of(), Map.of(), Map.of(), Map.of());
        }

        final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
        final Object paramSet = model == null ? null : handles.modelGetParameterSet.invokeExact(model);
        if (paramSet == null) {
            return new PoseEvaluator(modelSource, srcObj, dstObj, null, 0, Map.of(), Map.of(), Map.of(), Map.of());
        }
        final int savedUpdateVersion = (int) handles.runtimeParamSetGetUpdateVersion.invokeExact(paramSet);

        final Map<String, Object> runtimeParams = new LinkedHashMap<>();
        final Map<String, Float> savedValues = new LinkedHashMap<>();
        for (final String guidStr : candidateGuids) {
            final Object paramSource = handles.findParameterByGuidString(modelSource, guidStr);
            if (paramSource == null) {
                continue;
            }
            final Object paramGuidObj = handles.paramSourceGetGuid.invokeExact(paramSource);
            final Object runtimeParam = handles.runtimeParamSetGetByGuid.invokeExact(paramSet, paramGuidObj);
            if (runtimeParam != null) {
                runtimeParams.put(guidStr, runtimeParam);
                savedValues.put(guidStr, (float) handles.runtimeParamGetValue.invokeExact(runtimeParam));
            }
        }

        final Map<String, Float> srcOverrides = computePoseOverrides(srcPose, srcAncestorParams, savedValues);
        final Map<String, Float> dstOverrides = computePoseOverrides(dstPose, dstAncestorParams, savedValues);
        return new PoseEvaluator(
                modelSource,
                srcObj,
                dstObj,
                paramSet,
                savedUpdateVersion,
                runtimeParams,
                savedValues,
                srcOverrides,
                dstOverrides);
    }

    Map<String, Float> defaultPoseForParams(final Object modelSource, final Set<String> paramGuids) throws Throwable {
        return defaultPoseForParams(modelSource, paramGuids, null);
    }

    Map<String, Float> defaultPoseForParams(
            final Object modelSource,
            final Set<String> paramGuids,
            final NativeMirrorOperations.ParameterIndex paramIndex)
            throws Throwable {
        if (paramGuids.isEmpty()) {
            return Map.of();
        }
        final Map<String, Float> defaults = new LinkedHashMap<>(paramGuids.size());
        for (final String guidStr : paramGuids) {
            final Object paramSource = findParameterByGuid(modelSource, guidStr, paramIndex);
            if (paramSource != null) {
                defaults.put(guidStr, (float) handles.paramSourceGetDefault.invokeExact(paramSource));
            }
        }
        return defaults;
    }

    float[] localBasePositions(final Object controllableSource) throws Throwable {
        final MirrorObjectKind kind = ops.kindOf(controllableSource);
        return switch (kind) {
            case ART_MESH, WARP_DEFORMER -> formPositions(resolveBaseKeyform(controllableSource), kind);
            case ROTATION_DEFORMER -> {
                final Object form = resolveBaseKeyform(controllableSource);
                yield form == null
                        ? new float[0]
                        : new float[] {
                            (float) handles.rotationFormGetOriginX.invokeExact(form),
                            (float) handles.rotationFormGetOriginY.invokeExact(form)
                        };
            }
        };
    }

    float[] canvasBasePositions(final Object modelSource, final Object controllableSource) {
        try {
            final float[] local = localBasePositions(controllableSource);
            final Set<String> ancestorParams = collectAncestorBoundParamGuids(modelSource, controllableSource);
            final Map<String, Float> restPose = defaultPoseForParams(modelSource, ancestorParams);
            final PoseEvaluator poseEval =
                    preparePoseEvaluator(modelSource, controllableSource, null, restPose, Map.of());
            try {
                return poseEval.toSrcCanvas(local);
            } finally {
                poseEval.restore();
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to read canvas base positions.", failure);
        }
    }

    final class PoseEvaluator {
        private final Object modelSource;
        private final Object srcObj;
        private final Object dstObj;
        private final Object paramSet;
        private final int savedUpdateVersion;
        private final Map<String, Object> runtimeParams;
        private final Map<String, Float> savedValues;
        private final Map<String, Float> srcOverrides;
        private final Map<String, Float> dstOverrides;
        private boolean poseMutated;

        PoseEvaluator(
                final Object modelSource,
                final Object srcObj,
                final Object dstObj,
                final Object paramSet,
                final int savedUpdateVersion,
                final Map<String, Object> runtimeParams,
                final Map<String, Float> savedValues,
                final Map<String, Float> srcOverrides,
                final Map<String, Float> dstOverrides) {
            this.modelSource = modelSource;
            this.srcObj = srcObj;
            this.dstObj = dstObj;
            this.paramSet = paramSet;
            this.savedUpdateVersion = savedUpdateVersion;
            this.runtimeParams = runtimeParams;
            this.savedValues = savedValues;
            this.srcOverrides = srcOverrides;
            this.dstOverrides = dstOverrides;
        }

        float[] toSrcCanvas(final float[] localPoints) throws Throwable {
            if (!srcOverrides.isEmpty()) {
                applyOverrides(srcOverrides);
            }
            final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
            final Object transform = resolveParentTransform(model, srcObj);
            return handles.toCanvasPoints(transform, localPoints);
        }

        float[] toDstLocal(final float[] canvasPoints) throws Throwable {
            if (poseMutated || !dstOverrides.isEmpty()) {
                applyOverrides(dstOverrides);
            }
            final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
            final Object transform = resolveParentTransform(model, dstObj);
            return handles.toLocalPoints(transform, canvasPoints);
        }

        void restore() throws Throwable {
            if (!poseMutated) {
                return;
            }
            poseMutated = false;
            NativeMirrorOperations.restoreParameterValuesAndRefresh(
                    paramSet,
                    savedUpdateVersion,
                    runtimeParams,
                    savedValues,
                    handles.runtimeParamSetValue,
                    handles.runtimeParamSetSetUpdateVersion,
                    () -> {
                        ModelInstanceCoalesceBridge.invalidateCurrentThread();
                        handles.modelSourceUpdateModelInstances.invokeExact(modelSource);
                    });
        }

        void applySrcOverridesIfPresent() throws Throwable {
            if (!srcOverrides.isEmpty()) {
                applyOverrides(srcOverrides);
            }
        }

        private void applyOverrides(final Map<String, Float> overrides) throws Throwable {
            poseMutated = true;
            for (final Map.Entry<String, Float> entry : savedValues.entrySet()) {
                final Object param = runtimeParams.get(entry.getKey());
                if (param != null) {
                    final float target = overrides.getOrDefault(entry.getKey(), entry.getValue());
                    handles.runtimeParamSetValue.invokeExact(param, target);
                }
            }
            ModelInstanceCoalesceBridge.invalidateCurrentThread();
            handles.modelSourceUpdateModelInstances.invokeExact(modelSource);
        }
    }

    Object resolveBaseKeyform(final Object controllableSource) throws Throwable {
        return resolveBaseKeyform(controllableSource, null);
    }

    Object resolveBaseKeyform(final Object controllableSource, final MirrorGridIndex cachedGridIndex) throws Throwable {
        if (controllableSource == null) {
            return null;
        }
        final List<MirrorGridIndex.GridFormEntry> entries;
        if (cachedGridIndex != null) {
            entries = cachedGridIndex.entries();
        } else {
            final Object grid = handles.controllableGetKeyformGridSource.invokeExact(controllableSource);
            entries = grid != null ? readGridEntries(controllableSource, grid) : List.of();
        }
        if (!entries.isEmpty()) {
            for (final MirrorGridIndex.GridFormEntry entry : entries) {
                if (entry.coords().isEmpty()) {
                    return entry.form();
                }
            }
            return entries.get(entries.size() / 2).form();
        }
        return handles.controllableGetDefaultKeyForm.invokeExact(controllableSource);
    }

    float[] formPositions(final Object form, final MirrorObjectKind kind) throws Throwable {
        if (form == null) {
            return new float[0];
        }
        final float[] raw = kind == MirrorObjectKind.ART_MESH
                ? (float[]) handles.artMeshFormGetPositions.invokeExact(form)
                : (float[]) handles.warpFormGetPositions.invokeExact(form);
        return raw == null ? new float[0] : raw;
    }

    List<MirrorBoundParameterInfo> readAllParameters(final Object modelSource) throws Throwable {
        final Object paramSet = handles.modelSourceGetParameterSourceSet.invokeExact(modelSource);
        if (paramSet == null) {
            return List.of();
        }
        // Verified host handle returns List<Object> of parameter sources.
        @SuppressWarnings("unchecked")
        final List<Object> sources = (List<Object>) handles.paramSetGetSources.invokeExact(paramSet);
        if (sources == null) {
            return List.of();
        }
        final List<MirrorBoundParameterInfo> result = new ArrayList<>(sources.size());
        for (final Object p : sources) {
            if (p != null) {
                result.add(toParamInfo(p, List.of()));
            }
        }
        return List.copyOf(result);
    }

    List<MirrorBoundParameterInfo> readBoundParameters(final Object modelSource, final Object obj) throws Throwable {
        return readBoundParameters(modelSource, obj, null);
    }

    List<MirrorBoundParameterInfo> readBoundParameters(
            final Object modelSource, final Object obj, final NativeMirrorOperations.ParameterIndex paramIndex)
            throws Throwable {
        final Map<String, List<Float>> keysByParamGuid = new LinkedHashMap<>();
        final Object grid = handles.controllableGetKeyformGridSource.invokeExact(obj);
        if (grid != null) {
            // Verified host handle returns List<Object> of grid parameter bindings.
            @SuppressWarnings("unchecked")
            final List<Object> bindings = (List<Object>) handles.gridGetBindings.invokeExact(grid);
            if (bindings != null) {
                for (final Object binding : bindings) {
                    final String guid = handles.uuidString(handles.bindingGetParamGuid.invokeExact(binding));
                    // Verified host handle returns List<Float> of binding key values.
                    @SuppressWarnings("unchecked")
                    final List<Float> keys = (List<Float>) handles.bindingGetKeys.invokeExact(binding);
                    keysByParamGuid.put(guid, keys == null ? List.of() : List.copyOf(keys));
                }
            }
        }
        final Object morphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(obj);
        if (morphSet != null) {
            // Verified host handle returns List<Object> of morph targets.
            @SuppressWarnings("unchecked")
            final List<Object> targets = (List<Object>) handles.morphSetGetTargets.invokeExact(morphSet);
            if (targets != null) {
                for (final Object target : targets) {
                    final String guid = handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target));
                    final Float key = (Float) handles.morphTargetGetKeyValue.invokeExact(target);
                    final List<Float> list = new ArrayList<>(keysByParamGuid.getOrDefault(guid, List.of()));
                    if (key != null && !containsNear(list, key)) {
                        list.add(key);
                        list.sort(Comparator.naturalOrder());
                    }
                    keysByParamGuid.put(guid, List.copyOf(list));
                }
            }
        }

        final List<MirrorBoundParameterInfo> out = new ArrayList<>(keysByParamGuid.size());
        for (final Map.Entry<String, List<Float>> entry : keysByParamGuid.entrySet()) {
            final Object p = findParameterByGuid(modelSource, entry.getKey(), paramIndex);
            if (p != null) {
                out.add(toParamInfo(p, entry.getValue()));
            }
        }
        return List.copyOf(out);
    }

    NativeMirrorOperations.ParameterIndex resolveParameterIndex(
            final Object modelSource, final NativeMirrorOperations.SessionSyncCache sessionCache) throws Throwable {
        return sessionCache != null ? sessionCache.parameterIndex(ops, modelSource) : indexParameters(modelSource);
    }

    /** Indexes all model parameters by ID and GUID in a single pass for session reuse. */
    NativeMirrorOperations.ParameterIndex indexParameters(final Object modelSource) throws Throwable {
        final Object paramSet = handles.modelSourceGetParameterSourceSet.invokeExact(modelSource);
        if (paramSet == null) {
            return new NativeMirrorOperations.ParameterIndex(Map.of(), Map.of(), List.of());
        }
        // Verified host handle returns List<Object> of parameter sources.
        @SuppressWarnings("unchecked")
        final List<Object> sources = (List<Object>) handles.paramSetGetSources.invokeExact(paramSet);
        if (sources == null || sources.isEmpty()) {
            return new NativeMirrorOperations.ParameterIndex(Map.of(), Map.of(), List.of());
        }
        final Map<String, Object> byId = new HashMap<>(sources.size() * 2);
        final Map<String, Object> byGuid = new HashMap<>(sources.size() * 2);
        final List<Object> ordered = new ArrayList<>(sources.size());
        for (final Object param : sources) {
            if (param == null) {
                continue;
            }
            ordered.add(param);
            final String id = handles.idString(handles.paramSourceGetId.invokeExact(param));
            if (!id.isEmpty()) {
                byId.putIfAbsent(id, param);
            }
            final String guid = handles.uuidString(handles.paramSourceGetGuid.invokeExact(param));
            if (!guid.isEmpty()) {
                byGuid.putIfAbsent(guid, param);
            }
        }
        return new NativeMirrorOperations.ParameterIndex(byId, byGuid, ordered);
    }

    MirrorBoundParameterInfo toParamInfo(final Object paramSource, final List<Float> keys) throws Throwable {
        return new MirrorBoundParameterInfo(
                handles.idString(handles.paramSourceGetId.invokeExact(paramSource)),
                handles.uuidString(handles.paramSourceGetGuid.invokeExact(paramSource)),
                (String) handles.paramSourceGetName.invokeExact(paramSource),
                (float) handles.paramSourceGetMin.invokeExact(paramSource),
                (float) handles.paramSourceGetDefault.invokeExact(paramSource),
                (float) handles.paramSourceGetMax.invokeExact(paramSource),
                (boolean) handles.paramSourceIsMorphTarget.invokeExact(paramSource),
                keys);
    }

    static final class RelationSyncCache {
        private Map<String, DirectedParamMapping> leftToRightParamMap;
        private Map<String, DirectedParamMapping> rightToLeftParamMap;
        private MirrorGridIndex leftGridIndex;
        private MirrorGridIndex rightGridIndex;

        Map<String, DirectedParamMapping> paramMap(final MirrorDirection direction) {
            return direction == MirrorDirection.LEFT_TO_RIGHT ? leftToRightParamMap : rightToLeftParamMap;
        }

        void setParamMap(final MirrorDirection direction, final Map<String, DirectedParamMapping> map) {
            if (direction == MirrorDirection.LEFT_TO_RIGHT) {
                leftToRightParamMap = map;
            } else {
                rightToLeftParamMap = map;
            }
        }

        MirrorGridIndex srcGridIndex(final MirrorDirection direction) {
            return direction == MirrorDirection.LEFT_TO_RIGHT ? leftGridIndex : rightGridIndex;
        }

        void setSrcGridIndex(final MirrorDirection direction, final MirrorGridIndex index) {
            if (direction == MirrorDirection.LEFT_TO_RIGHT) {
                leftGridIndex = index;
            } else {
                rightGridIndex = index;
            }
        }

        MirrorGridIndex dstGridIndex(final MirrorDirection direction) {
            return direction == MirrorDirection.LEFT_TO_RIGHT ? rightGridIndex : leftGridIndex;
        }

        void setDstGridIndex(final MirrorDirection direction, final MirrorGridIndex index) {
            if (direction == MirrorDirection.LEFT_TO_RIGHT) {
                rightGridIndex = index;
            } else {
                leftGridIndex = index;
            }
        }
    }

    record DirectedParamMapping(
            String srcParamGuidStr,
            Object dstParamGuidObj,
            String dstParamGuidStr,
            float srcMin,
            float srcMax,
            float dstMin,
            float dstMax,
            boolean invert,
            boolean ignored) {}
}
