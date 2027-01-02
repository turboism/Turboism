package dev.turboism.adapter.cubism.optimization.warpdeform.engine;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeHandles;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.TopologyAndElisionSupport;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the depth-partitioned deformer DAG topology from a live Cubism {@code CModel}.
 */
final class EditModelTopologyDagBuilder {

    private static final int INITIAL_LIST_CAPACITY = 4;

    private EditModelTopologyDagBuilder() {}

    record BuiltDeformerDag(
            WeakReference<Object>[] deformers,
            WeakReference<Object>[] deformerSources,
            boolean[] isWarp,
            boolean[] isRotation,
            int[] deformerParentIdx,
            int[][] deformerChildren,
            int[][] levelDeformers,
            int maxDepth,
            int unsupportedDeformerCount) {}

    static BuiltDeformerDag buildDeformerDag(
            final Object model,
            final EditSubtreeHandles h,
            final WeakIdentityMap<Object, Integer> deformerIndexByRef,
            final WeakIdentityMap<Object, int[]> deformerIndicesBySource)
            throws Throwable {
        final Object defObj = (Object) h.modelGetAllDeformers.invokeExact(model);
        final List<?> defList = defObj instanceof List<?> list ? list : List.of();
        final int n = defList.size();
        final WeakReference<Object>[] deformers = TopologyAndElisionSupport.newWeakArray(n);
        final WeakReference<Object>[] deformerSources = TopologyAndElisionSupport.newWeakArray(n);
        final boolean[] isWarp = new boolean[n];
        final boolean[] isRotation = new boolean[n];
        final int[] deformerParentIdx = new int[n];
        deformerIndexByRef.clear();
        deformerIndicesBySource.clear();
        int unsupportedDeformerCount = 0;
        final IdentityHashMap<Object, List<Integer>> bySourceLists = new IdentityHashMap<>(n);

        for (int i = 0; i < n; i++) {
            final Object d = defList.get(i);
            final Object src = (Object) h.deformerGetSource.invokeExact(d);
            deformers[i] = TopologyAndElisionSupport.toWeakRef(d);
            deformerSources[i] = TopologyAndElisionSupport.toWeakRef(src);
            isWarp[i] = h.warpDeformerClass.isInstance(d);
            isRotation[i] = h.rotDeformerClass.isInstance(d);
            if (!isWarp[i] && !isRotation[i]) {
                unsupportedDeformerCount++;
            }
            if (d != null) {
                deformerIndexByRef.put(d, i);
            }
            if (src != null) {
                bySourceLists.computeIfAbsent(src, unused -> new ArrayList<>(1)).add(i);
            }
        }
        for (final Map.Entry<Object, List<Integer>> entry : bySourceLists.entrySet()) {
            final List<Integer> list = entry.getValue();
            final int[] arr = new int[list.size()];
            for (int k = 0; k < list.size(); k++) {
                arr[k] = list.get(k);
            }
            deformerIndicesBySource.put(entry.getKey(), arr);
        }

        @SuppressWarnings({"unchecked", "rawtypes"}) // Generic array creation requires raw List[]
        final List<Integer>[] childLists = new List[n];
        for (int i = 0; i < n; i++) {
            childLists[i] = new ArrayList<>(INITIAL_LIST_CAPACITY);
        }
        for (int i = 0; i < n; i++) {
            final Object pGuid = (Object) h.deformerGetTargetGuid.invokeExact(defList.get(i));
            final Object parent = pGuid == null || pGuid.equals(h.emptyDeformerGuid.get())
                    ? null
                    : (Object) h.modelGetDeformer.invokeExact(model, pGuid);
            final Integer found = parent == null ? null : deformerIndexByRef.get(parent);
            final int pIdx = found == null ? -1 : found;
            deformerParentIdx[i] = pIdx;
            if (pIdx >= 0) {
                childLists[pIdx].add(i);
            }
        }
        final int[][] deformerChildren = new int[n][];
        for (int i = 0; i < n; i++) {
            final List<Integer> kids = childLists[i];
            final int[] arr = new int[kids.size()];
            for (int k = 0; k < kids.size(); k++) {
                arr[k] = kids.get(k);
            }
            deformerChildren[i] = arr;
        }

        final int[] depth = new int[n];
        Arrays.fill(depth, -1);
        int highest = -1;
        for (int i = 0; i < n; i++) {
            final int d = computeDepth(i, depth, deformerParentIdx);
            if (d > highest) {
                highest = d;
            }
        }
        final int maxDepth = Math.max(0, highest);
        final int levelCount = n == 0 ? 0 : maxDepth + 1;
        @SuppressWarnings({"unchecked", "rawtypes"}) // Generic array creation requires raw List[]
        final List<Integer>[] byLevel = new List[levelCount];
        for (int l = 0; l < levelCount; l++) {
            byLevel[l] = new ArrayList<>();
        }
        for (int i = 0; i < n; i++) {
            byLevel[depth[i]].add(i);
        }
        final int[][] levelDeformers = new int[levelCount][];
        for (int l = 0; l < levelCount; l++) {
            final List<Integer> group = byLevel[l];
            final int[] arr = new int[group.size()];
            for (int j = 0; j < group.size(); j++) {
                arr[j] = group.get(j);
            }
            levelDeformers[l] = arr;
        }
        return new BuiltDeformerDag(
                deformers,
                deformerSources,
                isWarp,
                isRotation,
                deformerParentIdx,
                deformerChildren,
                levelDeformers,
                maxDepth,
                unsupportedDeformerCount);
    }

    record BuiltMeshAndGlueTopology(
            WeakReference<Object>[] allArtMeshes,
            WeakReference<Object>[] visibleMeshes,
            WeakReference<Object>[] visibleMeshSources,
            int[] meshParentDeformerIdx,
            int[][] deformerChildMeshes,
            WeakReference<Object>[] affecters,
            boolean allAffectersGlue,
            int[] glueMeshAVisibleIdx,
            int[] glueMeshBVisibleIdx,
            int[][] meshGlueAdjacency) {}

    static BuiltMeshAndGlueTopology buildMeshAndGlueTopology(
            final Object model,
            final EditSubtreeHandles h,
            final boolean lastOptimizeArtMesh,
            final int nDef,
            final WeakIdentityMap<Object, Integer> deformerIndexByRef,
            final WeakIdentityMap<Object, Integer> visibleMeshIndexByRef,
            final WeakIdentityMap<Object, int[]> visibleMeshIndicesBySource,
            final WeakIdentityMap<Object, int[]> glueIndicesBySource)
            throws Throwable {
        final Object allObj = (Object) h.modelGetAllArtMeshes.invokeExact(model);
        final List<?> allList = allObj instanceof List<?> list ? list : List.of();
        final WeakReference<Object>[] allArtMeshes = TopologyAndElisionSupport.newWeakArray(allList.size());
        final List<Object> visible = new ArrayList<>(allList.size());
        final List<Object> visibleSources = new ArrayList<>(allList.size());
        final List<Integer> parentIndices = new ArrayList<>(allList.size());
        visibleMeshIndexByRef.clear();
        visibleMeshIndicesBySource.clear();
        final Map<Object, Integer> visibleIndexByGuid = new java.util.HashMap<>(allList.size());
        final IdentityHashMap<Object, List<Integer>> bySourceLists = new IdentityHashMap<>(allList.size());

        for (int i = 0; i < allList.size(); i++) {
            final Object m = allList.get(i);
            allArtMeshes[i] = TopologyAndElisionSupport.toWeakRef(m);
            final Object src = (Object) h.meshGetSource.invokeExact(m);
            final boolean isVis = !lastOptimizeArtMesh || (boolean) h.meshSourceIsVisibleHierarchy.invokeExact(src);
            if (!isVis) {
                continue;
            }
            final Object pGuid = (Object) h.meshGetTargetGuid.invokeExact(m);
            final Object parent = pGuid == null || pGuid.equals(h.emptyDeformerGuid.get())
                    ? null
                    : (Object) h.modelGetDeformer.invokeExact(model, pGuid);
            final Integer foundParent = parent == null ? null : deformerIndexByRef.get(parent);
            final int pIdx = foundParent == null ? -1 : foundParent;
            final int visIdx = visible.size();
            visible.add(m);
            visibleSources.add(src);
            parentIndices.add(pIdx);
            if (m != null) {
                visibleMeshIndexByRef.put(m, visIdx);
            }
            if (src != null) {
                bySourceLists.computeIfAbsent(src, unused -> new ArrayList<>(1)).add(visIdx);
            }
            visibleIndexByGuid.put((Object) h.meshGetGuid.invokeExact(m), visIdx);
        }
        for (final Map.Entry<Object, List<Integer>> entry : bySourceLists.entrySet()) {
            final List<Integer> list = entry.getValue();
            final int[] arr = new int[list.size()];
            for (int k = 0; k < list.size(); k++) {
                arr[k] = list.get(k);
            }
            visibleMeshIndicesBySource.put(entry.getKey(), arr);
        }
        final WeakReference<Object>[] visibleMeshes = TopologyAndElisionSupport.newWeakArray(visible.size());
        final WeakReference<Object>[] visibleMeshSources =
                TopologyAndElisionSupport.newWeakArray(visibleSources.size());
        for (int i = 0; i < visible.size(); i++) {
            visibleMeshes[i] = TopologyAndElisionSupport.toWeakRef(visible.get(i));
            visibleMeshSources[i] = TopologyAndElisionSupport.toWeakRef(visibleSources.get(i));
        }
        final int[] meshParentDeformerIdx = new int[parentIndices.size()];
        final int[] childMeshCounts = new int[nDef];
        for (int i = 0; i < parentIndices.size(); i++) {
            final int pIdx = parentIndices.get(i);
            meshParentDeformerIdx[i] = pIdx;
            if (pIdx >= 0 && pIdx < nDef) {
                childMeshCounts[pIdx]++;
            }
        }
        final int[][] deformerChildMeshes = new int[nDef][];
        final int[] childMeshOffsets = new int[nDef];
        for (int d = 0; d < nDef; d++) {
            final int count = childMeshCounts[d];
            if (count > 0) {
                deformerChildMeshes[d] = new int[count];
            }
        }
        for (int i = 0; i < meshParentDeformerIdx.length; i++) {
            final int pIdx = meshParentDeformerIdx[i];
            if (pIdx >= 0 && pIdx < nDef) {
                deformerChildMeshes[pIdx][childMeshOffsets[pIdx]++] = i;
            }
        }

        final Object affObj = (Object) h.modelGetAllAffecters.invokeExact(model);
        final List<?> affList = affObj instanceof List<?> list ? list : List.of();
        final WeakReference<Object>[] affecters = TopologyAndElisionSupport.newWeakArray(affList.size());
        boolean allAffectersGlue = true;
        final int[] glueMeshAVisibleIdx = new int[affecters.length];
        final int[] glueMeshBVisibleIdx = new int[affecters.length];
        glueIndicesBySource.clear();
        final IdentityHashMap<Object, List<Integer>> glueBySourceLists = new IdentityHashMap<>(affList.size());
        @SuppressWarnings({"unchecked", "rawtypes"}) // Generic array creation requires raw List[]
        final List<Integer>[] adj = new List[visibleMeshes.length];
        for (int i = 0; i < affList.size(); i++) {
            final Object aff = affList.get(i);
            affecters[i] = TopologyAndElisionSupport.toWeakRef(aff);
            if (!h.glueClass.isInstance(aff)) {
                allAffectersGlue = false;
                glueMeshAVisibleIdx[i] = -1;
                glueMeshBVisibleIdx[i] = -1;
                continue;
            }
            final Object src = (Object) h.glueGetSource.invokeExact(aff);
            if (src != null) {
                glueBySourceLists
                        .computeIfAbsent(src, unused -> new ArrayList<>(1))
                        .add(i);
            }
            final Object guidA = (Object) h.glueSourceGetMeshAGuid.invokeExact(src);
            final Object guidB = (Object) h.glueSourceGetMeshBGuid.invokeExact(src);
            final Integer idxA = visibleIndexByGuid.get(guidA);
            final Integer idxB = visibleIndexByGuid.get(guidB);
            glueMeshAVisibleIdx[i] = idxA != null ? idxA : -1;
            glueMeshBVisibleIdx[i] = idxB != null ? idxB : -1;
            if (glueMeshAVisibleIdx[i] >= 0) {
                if (adj[glueMeshAVisibleIdx[i]] == null) {
                    adj[glueMeshAVisibleIdx[i]] = new ArrayList<>(INITIAL_LIST_CAPACITY);
                }
                adj[glueMeshAVisibleIdx[i]].add(i);
            }
            if (glueMeshBVisibleIdx[i] >= 0) {
                if (adj[glueMeshBVisibleIdx[i]] == null) {
                    adj[glueMeshBVisibleIdx[i]] = new ArrayList<>(INITIAL_LIST_CAPACITY);
                }
                adj[glueMeshBVisibleIdx[i]].add(i);
            }
        }
        for (final Map.Entry<Object, List<Integer>> entry : glueBySourceLists.entrySet()) {
            final List<Integer> list = entry.getValue();
            final int[] arr = new int[list.size()];
            for (int k = 0; k < list.size(); k++) {
                arr[k] = list.get(k);
            }
            glueIndicesBySource.put(entry.getKey(), arr);
        }
        final int[][] meshGlueAdjacency = new int[visibleMeshes.length][];
        for (int i = 0; i < visibleMeshes.length; i++) {
            final List<Integer> list = adj[i];
            if (list == null) {
                meshGlueAdjacency[i] = null;
            } else {
                final int[] arr = new int[list.size()];
                for (int k = 0; k < list.size(); k++) {
                    arr[k] = list.get(k);
                }
                meshGlueAdjacency[i] = arr;
            }
        }
        return new BuiltMeshAndGlueTopology(
                allArtMeshes,
                visibleMeshes,
                visibleMeshSources,
                meshParentDeformerIdx,
                deformerChildMeshes,
                affecters,
                allAffectersGlue,
                glueMeshAVisibleIdx,
                glueMeshBVisibleIdx,
                meshGlueAdjacency);
    }

    static int[] buildArtPathDeformerMapping(
            final Object model, final EditSubtreeHandles h, final WeakIdentityMap<Object, Integer> deformerIndexByRef)
            throws Throwable {
        final Object pathObj = (Object) h.modelGetAllArtPaths.invokeExact(model);
        final List<?> pathList = pathObj instanceof List<?> list ? list : List.of();
        final int[] artPathDeformerIdx = new int[pathList.size()];
        for (int i = 0; i < pathList.size(); i++) {
            final Object pGuid = (Object) h.artPathGetTargetGuid.invokeExact(pathList.get(i));
            final Object parent = pGuid == null || pGuid.equals(h.emptyDeformerGuid.get())
                    ? null
                    : (Object) h.modelGetDeformer.invokeExact(model, pGuid);
            final Integer found = parent == null ? null : deformerIndexByRef.get(parent);
            artPathDeformerIdx[i] = found == null ? -1 : found;
        }
        return artPathDeformerIdx;
    }

    private static int computeDepth(final int index, final int[] depth, final int[] deformerParentIdx) {
        if (depth[index] >= 0) {
            return depth[index];
        }
        final int parent = deformerParentIdx[index];
        if (parent < 0) {
            depth[index] = 0;
            return 0;
        }
        // Guard malformed cycles against unbounded recursion by capping at node count.
        int cursor = parent;
        int d = 1;
        while (cursor >= 0 && d <= depth.length) {
            if (depth[cursor] >= 0) {
                depth[index] = depth[cursor] + d;
                return depth[index];
            }
            cursor = deformerParentIdx[cursor];
            d++;
        }
        depth[index] = d;
        return d;
    }
}
