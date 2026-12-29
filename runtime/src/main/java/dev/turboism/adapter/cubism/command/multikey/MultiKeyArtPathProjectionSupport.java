package dev.turboism.adapter.cubism.command.multikey;

import dev.turboism.adapter.cubism.command.multikey.MultiKeyFormSupport.ArtPathTargetKeyform;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Package-private helper for ArtPath key creation, mesh sampling, and view updates in
 * {@link VerifiedModelingMultiKeyCommandExecutor}.
 */
final class MultiKeyArtPathProjectionSupport {

    private MultiKeyArtPathProjectionSupport() {}

    static void addMissingArtPathKeys(
            final VerifiedCallSiteBundle bundle,
            final Object model,
            final List<?> targetArtPaths,
            final Map<Object, List<Float>> normalFilterByGuid,
            final Map<Object, List<Float>> morphFilterByGuid,
            final Object groupUndo) {
        if (!normalFilterByGuid.isEmpty()) {
            final VerifiedMethodCallSite getGrid =
                    bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_KEYFORM_GRID);
            final VerifiedMethodCallSite addKey = bundle.bind(MultiKeyCommandAliases.MODELING_KEYFORM_GRID_ADD_KEY);
            final VerifiedMethodCallSite getKeyformsOnGrid =
                    bundle.bind(MultiKeyCommandAliases.MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID);
            final VerifiedMethodCallSite getAccessKey =
                    bundle.bind(MultiKeyCommandAliases.MODELING_KEYFORM_ON_GRID_ACCESS_KEY);
            final VerifiedMethodCallSite getKeys =
                    bundle.bind(MultiKeyCommandAliases.MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS);
            final VerifiedMethodCallSite getKeyGuid =
                    bundle.bind(MultiKeyCommandAliases.MODELING_KEY_ON_PARAMETER_GUID);
            final VerifiedMethodCallSite getKeyValue =
                    bundle.bind(MultiKeyCommandAliases.MODELING_KEY_ON_PARAMETER_VALUE);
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
                        if (val != null && !MultiKeyFormSupport.matchesAnyKeyValue(existing, val)) {
                            addKey.invoke(grid, val, req.getKey());
                        }
                    }
                }
            }
        }
        if (!morphFilterByGuid.isEmpty()) {
            final Object morphUtils = bundle.bindStaticField(
                            MultiKeyCommandAliases.MODELING_MORPH_TARGET_UTILS_INSTANCE)
                    .readStatic();
            final VerifiedMethodCallSite addMorphKey =
                    bundle.bind(MultiKeyCommandAliases.MODELING_MORPH_TARGET_UTILS_ADD_KEY);
            final VerifiedMethodCallSite getMorphSet =
                    bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_MORPH_TARGET_SET);
            final VerifiedMethodCallSite listForParam =
                    bundle.bind(MultiKeyCommandAliases.MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER);
            final VerifiedMethodCallSite getMtValue =
                    bundle.bind(MultiKeyCommandAliases.MODELING_MORPH_TARGET_KEY_VALUE);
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
                        if (val != null && !MultiKeyFormSupport.matchesAnyKeyValue(existing, val)) {
                            addMorphKey.invoke(morphUtils, model, artPath, val, req.getKey(), groupUndo);
                        }
                    }
                }
            }
        }
    }

    static List<ArtPathTargetKeyform> resolveArtPathTargetKeyforms(
            final VerifiedCallSiteBundle bundle,
            final Object artPath,
            final Map<Object, List<Float>> normalFilterByGuid,
            final Map<Object, List<Float>> morphFilterByGuid) {
        final List<ArtPathTargetKeyform> result = new ArrayList<>();
        final Set<Object> seenGuids = new LinkedHashSet<>();
        for (ArtPathTargetKeyform m :
                MultiKeyFormSupport.matchNormalGridKeyforms(bundle, artPath, normalFilterByGuid)) {
            if (seenGuids.add(m.formGuid())) {
                result.add(m);
            }
        }
        for (ArtPathTargetKeyform m :
                MultiKeyFormSupport.matchMorphTargetKeyforms(bundle, artPath, morphFilterByGuid)) {
            if (seenGuids.add(m.formGuid())) {
                result.add(m);
            }
        }
        return result;
    }

    static void invokeViewUpdater(
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedCallSiteBundle bundle,
            final Object model) {
        final Object updater = bundle.bindStaticField(MultiKeyCommandAliases.MODELING_VIEW_UPDATER_INSTANCE)
                .readStatic();
        final Object updateCtx = bundle.bindConstructor(MultiKeyCommandAliases.MODELING_MODEL_UPDATE_CONTEXT_CTOR)
                .construct((Object) null);
        final String desc = modelingCommandResolver
                .verifiedSelector(MultiKeyCommandAliases.MODELING_VIEW_UPDATER_UPDATE_MODEL)
                .descriptor();
        final VerifiedMethodCallSite updateModel =
                bundle.bind(MultiKeyCommandAliases.MODELING_VIEW_UPDATER_UPDATE_MODEL);
        if (desc.endsWith("Z)V")) {
            updateModel.invoke(updater, model, updateCtx, null, null, null, false);
        } else {
            updateModel.invoke(updater, model, updateCtx, null, null, null);
        }
    }

    record ParameterCoordinate(Object parameterGuid, float value) {}

    record ArtPathProjectionTask(int artPathIdx, ArtPathTargetKeyform targetKeyform) {}

    static final class ParameterCoordinateKey {

        private final Map<Object, Integer> canonicalBits;
        private final List<ParameterCoordinate> orderedCoordinates;
        private final int hashCode;

        private ParameterCoordinateKey(
                final Map<Object, Integer> canonicalBits, final List<ParameterCoordinate> orderedCoordinates) {
            this.canonicalBits = canonicalBits;
            this.orderedCoordinates = orderedCoordinates;
            this.hashCode = canonicalBits.hashCode();
        }

        static ParameterCoordinateKey from(final Map<Object, Float> parameterValues) {
            if (parameterValues == null || parameterValues.isEmpty()) {
                return new ParameterCoordinateKey(Map.of(), List.of());
            }
            final List<ParameterCoordinate> sorted = new ArrayList<>(parameterValues.size());
            for (Map.Entry<Object, Float> entry : parameterValues.entrySet()) {
                final Float rawValue = entry.getValue();
                if (rawValue == null) {
                    continue;
                }
                sorted.add(new ParameterCoordinate(entry.getKey(), normalizeFloat(rawValue)));
            }
            sorted.sort((left, right) -> compareParameterKeys(left.parameterGuid(), right.parameterGuid()));
            final Map<Object, Integer> bits = new LinkedHashMap<>(sorted.size());
            for (ParameterCoordinate coord : sorted) {
                bits.put(coord.parameterGuid(), Float.floatToIntBits(coord.value()));
            }
            return new ParameterCoordinateKey(bits, List.copyOf(sorted));
        }

        List<ParameterCoordinate> orderedCoordinates() {
            return orderedCoordinates;
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof ParameterCoordinateKey other)) {
                return false;
            }
            return canonicalBits.equals(other.canonicalBits);
        }

        @Override
        public int hashCode() {
            return hashCode;
        }
    }

    static float normalizeFloat(final float value) {
        return value == 0.0f ? 0.0f : value;
    }

    private static int compareParameterKeys(final Object left, final Object right) {
        if (Objects.equals(left, right)) {
            return 0;
        }
        if (left == null) {
            return -1;
        }
        if (right == null) {
            return 1;
        }
        final int byString = String.valueOf(left).compareTo(String.valueOf(right));
        if (byString != 0) {
            return byString;
        }
        final int byClass = left.getClass().getName().compareTo(right.getClass().getName());
        if (byClass != 0) {
            return byClass;
        }
        return Integer.compare(Objects.hashCode(left), Objects.hashCode(right));
    }

    static Map<ParameterCoordinateKey, List<ArtPathProjectionTask>> groupArtPathProjectionTasks(
            final VerifiedCallSiteBundle bundle,
            final List<?> targetArtPaths,
            final List<List<Object>> initialPointsPerArtPath,
            final Map<Object, List<Float>> normalFilterByGuid,
            final Map<Object, List<Float>> morphFilterByGuid) {
        final Map<ParameterCoordinateKey, List<ArtPathProjectionTask>> grouped = new LinkedHashMap<>();
        for (int artPathIdx = 0; artPathIdx < targetArtPaths.size(); artPathIdx++) {
            final List<Object> initialPoints = initialPointsPerArtPath.get(artPathIdx);
            if (initialPoints.isEmpty()) {
                continue;
            }
            final Object artPath = targetArtPaths.get(artPathIdx);
            final List<ArtPathTargetKeyform> targetKeyforms =
                    resolveArtPathTargetKeyforms(bundle, artPath, normalFilterByGuid, morphFilterByGuid);
            for (ArtPathTargetKeyform targetKeyform : targetKeyforms) {
                final ParameterCoordinateKey key = ParameterCoordinateKey.from(targetKeyform.parameterValues());
                grouped.computeIfAbsent(key, ignored -> new ArrayList<>())
                        .add(new ArtPathProjectionTask(artPathIdx, targetKeyform));
            }
        }
        return grouped;
    }

    static int[] buildCombinedMeshIndices(final VerifiedCallSiteBundle bundle, final List<Object> refMeshes) {
        final VerifiedMethodCallSite getIndices = bundle.bind(MultiKeyCommandAliases.MODELING_ART_MESH_SOURCE_INDICES);
        final List<int[]> meshIndexArrays = new ArrayList<>(refMeshes.size());
        int totalIndices = 0;
        for (Object meshSource : refMeshes) {
            final Object rawIndices = getIndices.invoke(meshSource);
            if (rawIndices instanceof int[] meshIndices && meshIndices.length > 0) {
                meshIndexArrays.add(meshIndices);
                totalIndices += meshIndices.length;
            }
        }
        if (totalIndices == 0) {
            return new int[0];
        }
        final int[] out = new int[totalIndices];
        int writePos = 0;
        int vertexOffset = 0;
        for (int[] meshIndices : meshIndexArrays) {
            int maxIdx = -1;
            for (int idx : meshIndices) {
                out[writePos++] = idx + vertexOffset;
                if (idx > maxIdx) {
                    maxIdx = idx;
                }
            }
            if (maxIdx >= 0) {
                vertexOffset += maxIdx + 1;
            }
        }
        return out;
    }

    static float[] collectReferenceMeshVertices(
            final VerifiedCallSiteBundle bundle, final Object model, final List<Object> refMeshes) {
        final VerifiedMethodCallSite getGuid = bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_GUID);
        final VerifiedMethodCallSite getArtMesh = bundle.bind(MultiKeyCommandAliases.MODELING_MODEL_GET_ART_MESH);
        final VerifiedMethodCallSite getAllPoints =
                bundle.bind(MultiKeyCommandAliases.MODELING_ART_MESH_ALL_POINT_REF_EX);
        final VerifiedMethodCallSite getPointPos = bundle.bind(MultiKeyCommandAliases.MODELING_MESH_POINT_REF_EX_POS);
        final VerifiedMethodCallSite getX = bundle.bind(MultiKeyCommandAliases.MODELING_GVECTOR2_GET_X);
        final VerifiedMethodCallSite getY = bundle.bind(MultiKeyCommandAliases.MODELING_GVECTOR2_GET_Y);
        final List<List<?>> pointRefLists = new ArrayList<>(refMeshes.size());
        int maxFloats = 0;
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
            if (rawPoints instanceof List<?> pointRefs && !pointRefs.isEmpty()) {
                pointRefLists.add(pointRefs);
                maxFloats += pointRefs.size() * 2;
            }
        }
        if (maxFloats == 0) {
            return new float[0];
        }
        final float[] out = new float[maxFloats];
        int writePos = 0;
        for (List<?> pointRefs : pointRefLists) {
            for (Object pointRef : pointRefs) {
                if (pointRef == null) {
                    continue;
                }
                final Object vec = getPointPos.invoke(pointRef);
                if (vec != null) {
                    out[writePos++] = (Float) getX.invoke(vec);
                    out[writePos++] = (Float) getY.invoke(vec);
                }
            }
        }
        return writePos == out.length ? out : Arrays.copyOf(out, writePos);
    }

    static int collectReferenceMeshVerticesInto(
            final VerifiedCallSiteBundle bundle,
            final Object model,
            final List<Object> refMeshes,
            final float[] destination) {
        final VerifiedMethodCallSite getGuid = bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_GUID);
        final VerifiedMethodCallSite getArtMesh = bundle.bind(MultiKeyCommandAliases.MODELING_MODEL_GET_ART_MESH);
        final VerifiedMethodCallSite getAllPoints =
                bundle.bind(MultiKeyCommandAliases.MODELING_ART_MESH_ALL_POINT_REF_EX);
        final VerifiedMethodCallSite getPointPos = bundle.bind(MultiKeyCommandAliases.MODELING_MESH_POINT_REF_EX_POS);
        final VerifiedMethodCallSite getX = bundle.bind(MultiKeyCommandAliases.MODELING_GVECTOR2_GET_X);
        final VerifiedMethodCallSite getY = bundle.bind(MultiKeyCommandAliases.MODELING_GVECTOR2_GET_Y);
        int writePos = 0;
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
                    final float x = (Float) getX.invoke(vec);
                    final float y = (Float) getY.invoke(vec);
                    if (writePos + 1 < destination.length) {
                        destination[writePos] = x;
                        destination[writePos + 1] = y;
                    }
                    writePos += 2;
                }
            }
        }
        return writePos;
    }

    static List<Object> collectArtPathInitialPoints(
            final VerifiedCallSiteBundle bundle, final Object model, final Object artPathSource) {
        final Object guid =
                bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_GUID).invoke(artPathSource);
        if (guid == null) {
            return List.of();
        }
        final Object artPath =
                bundle.bind(MultiKeyCommandAliases.MODELING_MODEL_GET_ART_PATH).invoke(model, guid);
        if (artPath == null) {
            return List.of();
        }
        final Object rawPoints = bundle.bind(MultiKeyCommandAliases.MODELING_ART_PATH_ALL_POINT_REF_EX)
                .invoke(artPath);
        if (!(rawPoints instanceof List<?> pointRefs) || pointRefs.isEmpty()) {
            return List.of();
        }
        final VerifiedMethodCallSite getPos = bundle.bind(MultiKeyCommandAliases.MODELING_ART_PATH_POINT_REF_EX_POS);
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

    static Set<Object> collectSelectedArtPathPoints(final VerifiedCallSiteBundle bundle, final Object artPathSource) {
        final Object selection = bundle.bind(MultiKeyCommandAliases.MODELING_ART_PATH_SOURCE_SELECTION)
                .invoke(artPathSource);
        if (selection == null) {
            return Set.of();
        }
        final Object pointSelector = bundle.bind(MultiKeyCommandAliases.MODELING_CONTROLLABLE_SELECTION_POINT_SELECTOR)
                .invoke(selection);
        if (pointSelector == null) {
            return Set.of();
        }
        final Object rawSelected = bundle.bind(MultiKeyCommandAliases.MODELING_POINT_SELECTOR_SELECTED_POINTS)
                .invoke(pointSelector);
        if (!(rawSelected instanceof List<?> selected) || selected.isEmpty()) {
            return Set.of();
        }
        return new LinkedHashSet<>(selected);
    }
}
