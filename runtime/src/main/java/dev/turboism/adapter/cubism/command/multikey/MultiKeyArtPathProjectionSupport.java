package dev.turboism.adapter.cubism.command.multikey;

import dev.turboism.adapter.cubism.command.multikey.MultiKeyFormSupport.ArtPathTargetKeyform;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Package-private helper for ArtPath key creation, mesh sampling, and view updates in
 * {@link VerifiedModelingMultiKeyCommandExecutor}.
 */
final class MultiKeyArtPathProjectionSupport {

    private MultiKeyArtPathProjectionSupport() {}

    static void addMissingArtPathKeys(
            final GeneratedCommandMultiKeyCallSites bundle,
            final Object model,
            final List<?> targetArtPaths,
            final Map<Object, List<Float>> normalFilterByGuid,
            final Map<Object, List<Float>> morphFilterByGuid,
            final Object groupUndo) {
        if (!normalFilterByGuid.isEmpty()) {
            final VerifiedMethodCallSite getGrid = bundle.modelingControllableKeyformGrid();
            final VerifiedMethodCallSite addKey = bundle.modelingKeyformGridAddKey();
            final VerifiedMethodCallSite getKeyformsOnGrid = bundle.modelingKeyformGridKeyformsOnGrid();
            final VerifiedMethodCallSite getAccessKey = bundle.modelingKeyformOnGridAccessKey();
            final VerifiedMethodCallSite getKeys = bundle.modelingKeyformGridAccessKeyKeys();
            final VerifiedMethodCallSite getKeyGuid = bundle.modelingKeyOnParameterGuid();
            final VerifiedMethodCallSite getKeyValue = bundle.modelingKeyOnParameterValue();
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
            final Object morphUtils = bundle.modelingMorphTargetUtilsInstance().readStatic();
            final VerifiedMethodCallSite addMorphKey = bundle.modelingMorphTargetUtilsAddKey();
            final VerifiedMethodCallSite getMorphSet = bundle.modelingControllableMorphTargetSet();
            final VerifiedMethodCallSite listForParam = bundle.modelingMorphTargetSetListForParameter();
            final VerifiedMethodCallSite getMtValue = bundle.modelingMorphTargetKeyValue();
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
            final GeneratedCommandMultiKeyCallSites bundle,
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
            final GeneratedCommandMultiKeyCallSites bundle,
            final Object model) {
        final Object updater = bundle.modelingViewUpdaterInstance().readStatic();
        final Object updateCtx = bundle.modelingModelUpdateContextCtor().construct((Object) null);
        final String desc = modelingCommandResolver
                .verifiedSelector(MultiKeyCommandAliases.MODELING_VIEW_UPDATER_UPDATE_MODEL)
                .descriptor();
        final VerifiedMethodCallSite updateModel = bundle.modelingViewUpdaterUpdateModel();
        if (desc.endsWith("Z)V")) {
            updateModel.invoke(updater, model, updateCtx, null, null, null, false);
        } else {
            updateModel.invoke(updater, model, updateCtx, null, null, null);
        }
    }

    static int[] buildCombinedMeshIndices(
            final GeneratedCommandMultiKeyCallSites bundle, final List<Object> refMeshes) {
        final VerifiedMethodCallSite getIndices = bundle.modelingArtMeshSourceIndices();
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

    static float[] collectReferenceMeshVertices(
            final GeneratedCommandMultiKeyCallSites bundle, final Object model, final List<Object> refMeshes) {
        final VerifiedMethodCallSite getGuid = bundle.modelingControllableGuid();
        final VerifiedMethodCallSite getArtMesh = bundle.modelingModelGetArtMesh();
        final VerifiedMethodCallSite getAllPoints = bundle.modelingArtMeshAllPointRefEx();
        final VerifiedMethodCallSite getPointPos = bundle.modelingMeshPointRefExPos();
        final VerifiedMethodCallSite getX = bundle.modelingGvector2GetX();
        final VerifiedMethodCallSite getY = bundle.modelingGvector2GetY();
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

    static List<Object> collectArtPathInitialPoints(
            final GeneratedCommandMultiKeyCallSites bundle, final Object model, final Object artPathSource) {
        final Object guid = bundle.modelingControllableGuid().invoke(artPathSource);
        if (guid == null) {
            return List.of();
        }
        final Object artPath = bundle.modelingModelGetArtPath().invoke(model, guid);
        if (artPath == null) {
            return List.of();
        }
        final Object rawPoints = bundle.modelingArtPathAllPointRefEx().invoke(artPath);
        if (!(rawPoints instanceof List<?> pointRefs) || pointRefs.isEmpty()) {
            return List.of();
        }
        final VerifiedMethodCallSite getPos = bundle.modelingArtPathPointRefExPos();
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

    static Set<Object> collectSelectedArtPathPoints(
            final GeneratedCommandMultiKeyCallSites bundle, final Object artPathSource) {
        final Object selection = bundle.modelingArtPathSourceSelection().invoke(artPathSource);
        if (selection == null) {
            return Set.of();
        }
        final Object pointSelector =
                bundle.modelingControllableSelectionPointSelector().invoke(selection);
        if (pointSelector == null) {
            return Set.of();
        }
        final Object rawSelected = bundle.modelingPointSelectorSelectedPoints().invoke(pointSelector);
        if (!(rawSelected instanceof List<?> selected) || selected.isEmpty()) {
            return Set.of();
        }
        return new LinkedHashSet<>(selected);
    }
}
