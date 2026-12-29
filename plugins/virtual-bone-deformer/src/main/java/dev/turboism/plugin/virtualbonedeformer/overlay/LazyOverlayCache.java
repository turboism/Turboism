package dev.turboism.plugin.virtualbonedeformer.overlay;

import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneMapping;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe, per-model lazy overlay evaluation cache and reverse parameter dependency index.
 *
 * <p>Decouples high-frequency parameter write events from kinematic evaluation and overlay geometry
 * construction: write events only mark dependent enabled rigs dirty, and overlay read paths rebuild
 * only dirty rig slices on demand while reusing cached slices for unaffected rigs.
 */
public final class LazyOverlayCache {

    private static final String NODE_ID_SEPARATOR = "::";

    private final Map<String, ModelOverlayState> stateByModel = new ConcurrentHashMap<>();
    private final AtomicLong evaluationCount = new AtomicLong();

    /** Creates an empty lazy overlay cache. */
    public LazyOverlayCache() {}

    /** Clears all cached overlay state across all models. */
    public void clear() {
        stateByModel.clear();
    }

    /**
     * Removes all cached overlay state for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     */
    public void removeModel(final String modelGuid) {
        stateByModel.remove(modelGuid);
    }

    /**
     * Returns the cumulative count of rig kinematic evaluations performed by this cache.
     *
     * @return total evaluation count
     */
    public long evaluationCount() {
        return evaluationCount.get();
    }

    /**
     * Returns the set of rig IDs currently marked dirty for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @return immutable set of dirty rig IDs
     */
    public Set<String> dirtyRigIdsForModel(final String modelGuid) {
        if (modelGuid == null) {
            return Set.of();
        }
        final ModelOverlayState state = stateByModel.get(modelGuid);
        if (state == null) {
            return Set.of();
        }
        synchronized (state) {
            return Set.copyOf(state.dirtyRigIds);
        }
    }

    /**
     * Rebuilds the parameter dependency index for {@code modelGuid} and marks all enabled rigs dirty.
     *
     * @param modelGuid owning model GUID
     * @param modelRigs rigs loaded for the model
     */
    public void rebuildModelIndexAndMarkAllDirty(final String modelGuid, final Map<String, VirtualBoneRig> modelRigs) {
        final ModelOverlayState state = stateByModel.computeIfAbsent(modelGuid, ignored -> new ModelOverlayState());
        synchronized (state) {
            state.paramToRigIds.clear();
            state.rigToParamIds.clear();
            state.slicesByRigId.clear();
            state.dirtyRigIds.clear();
            state.cachedScene = null;
            state.needsMerge = true;
            for (final VirtualBoneRig rig : modelRigs.values()) {
                indexRigLocked(state, rig);
                if (rig.enabled()) {
                    state.dirtyRigIds.add(rig.rigId());
                }
            }
        }
    }

    /**
     * Updates the parameter dependency index for {@code rig} and marks it dirty when enabled.
     *
     * @param rig updated virtual bone rig
     */
    public void indexAndMarkRigDirty(final VirtualBoneRig rig) {
        final ModelOverlayState state =
                stateByModel.computeIfAbsent(rig.modelGuid(), ignored -> new ModelOverlayState());
        synchronized (state) {
            removeRigIndexLocked(state, rig.rigId());
            indexRigLocked(state, rig);
            if (rig.enabled()) {
                state.dirtyRigIds.add(rig.rigId());
            } else {
                state.dirtyRigIds.remove(rig.rigId());
                state.slicesByRigId.remove(rig.rigId());
            }
            state.needsMerge = true;
        }
    }

    /**
     * Removes {@code rigId} from the dependency index and cached slices for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @param rigId rig identifier
     */
    public void removeRig(final String modelGuid, final String rigId) {
        final ModelOverlayState state = stateByModel.get(modelGuid);
        if (state == null) {
            return;
        }
        synchronized (state) {
            removeRigIndexLocked(state, rigId);
            state.dirtyRigIds.remove(rigId);
            state.slicesByRigId.remove(rigId);
            state.needsMerge = true;
            state.cachedScene = null;
        }
    }

    /**
     * Records a live parameter value update and marks only dependent enabled rigs dirty.
     *
     * @param modelGuid owning model GUID
     * @param paramId parameter identifier
     * @param value updated parameter value
     * @param liveParamValuesByModel live parameter value store by model
     * @param modelRigs rigs loaded for the model
     */
    public void onParameterValueChanged(
            final String modelGuid,
            final String paramId,
            final double value,
            final Map<String, Map<String, Double>> liveParamValuesByModel,
            final Map<String, VirtualBoneRig> modelRigs) {
        final ModelOverlayState state = stateByModel.computeIfAbsent(modelGuid, ignored -> new ModelOverlayState());
        synchronized (state) {
            liveParamValuesByModel
                    .computeIfAbsent(modelGuid, ignored -> new ConcurrentHashMap<>())
                    .put(paramId, value);
            final Set<String> affectedRigIds = state.paramToRigIds.get(paramId);
            if (affectedRigIds == null || affectedRigIds.isEmpty() || modelRigs == null || modelRigs.isEmpty()) {
                return;
            }
            for (final String rigId : affectedRigIds) {
                final VirtualBoneRig rig = modelRigs.get(rigId);
                if (rig != null && rig.enabled()) {
                    state.dirtyRigIds.add(rigId);
                }
            }
        }
    }

    /**
     * Marks only the rig(s) affected by a bone selection change as dirty.
     *
     * @param modelGuid owning model GUID
     * @param previousSelectedNodeId previously selected encoded node ID
     * @param nextSelectedNodeId newly selected encoded node ID
     * @param modelRigs rigs loaded for the model
     */
    public void markSelectionChanged(
            final String modelGuid,
            final String previousSelectedNodeId,
            final String nextSelectedNodeId,
            final Map<String, VirtualBoneRig> modelRigs) {
        final ModelOverlayState state = stateByModel.get(modelGuid);
        if (state == null || modelRigs == null || modelRigs.isEmpty()) {
            return;
        }
        synchronized (state) {
            decodeRigId(previousSelectedNodeId).ifPresent(rigId -> {
                final VirtualBoneRig rig = modelRigs.get(rigId);
                if (rig != null && rig.enabled()) {
                    state.dirtyRigIds.add(rigId);
                }
            });
            decodeRigId(nextSelectedNodeId).ifPresent(rigId -> {
                final VirtualBoneRig rig = modelRigs.get(rigId);
                if (rig != null && rig.enabled()) {
                    state.dirtyRigIds.add(rigId);
                }
            });
        }
    }

    /**
     * Lazily rebuilds any dirty rig slices for {@code modelGuid} and returns the merged overlay scene.
     *
     * @param modelGuid owning model GUID
     * @param modelRigs rigs loaded for the model
     * @param liveParamValuesByModel live parameter value store by model
     * @param currentSelectedNodeId currently selected encoded node ID
     * @return merged overlay scene, or {@code null} when no rigs are loaded
     */
    public BoneOverlayScene ensureUpToDate(
            final String modelGuid,
            final Map<String, VirtualBoneRig> modelRigs,
            final Map<String, Map<String, Double>> liveParamValuesByModel,
            final String currentSelectedNodeId) {
        if (modelGuid == null) {
            return null;
        }
        if (modelRigs == null || modelRigs.isEmpty()) {
            stateByModel.remove(modelGuid);
            return null;
        }
        final ModelOverlayState state = stateByModel.computeIfAbsent(modelGuid, ignored -> new ModelOverlayState());
        synchronized (state) {
            if (state.dirtyRigIds.isEmpty() && !state.needsMerge && state.cachedScene != null) {
                return state.cachedScene;
            }
            final Map<String, Double> paramValues = liveParamValuesByModel.getOrDefault(modelGuid, Map.of());
            if (!state.dirtyRigIds.isEmpty()) {
                for (final String rigId : List.copyOf(state.dirtyRigIds)) {
                    final VirtualBoneRig rig = modelRigs.get(rigId);
                    if (rig == null || !rig.enabled()) {
                        state.slicesByRigId.remove(rigId);
                        continue;
                    }
                    state.slicesByRigId.put(rigId, buildSlice(rig, paramValues, currentSelectedNodeId));
                }
                state.dirtyRigIds.clear();
                state.needsMerge = true;
            }

            if (state.needsMerge || state.cachedScene == null) {
                final List<BoneOverlayScene.BoneShape> allShapes = new ArrayList<>();
                final List<BoneOverlayScene.IkTargetMarker> allIk = new ArrayList<>();
                final List<BoneOverlayScene.ConstraintLink> allLinks = new ArrayList<>();
                final List<BoneOverlayScene.ManipulationHandle> allHandles = new ArrayList<>();
                for (final VirtualBoneRig rig : modelRigs.values()) {
                    if (!rig.enabled()) {
                        state.slicesByRigId.remove(rig.rigId());
                        continue;
                    }
                    BoneOverlayScene slice = state.slicesByRigId.get(rig.rigId());
                    if (slice == null) {
                        slice = buildSlice(rig, paramValues, currentSelectedNodeId);
                        state.slicesByRigId.put(rig.rigId(), slice);
                    }
                    allShapes.addAll(slice.bones());
                    allIk.addAll(slice.ikTargets());
                    allLinks.addAll(slice.constraintLinks());
                    allHandles.addAll(slice.handles());
                }
                state.cachedScene = new BoneOverlayScene(allShapes, allIk, allLinks, allHandles);
                state.needsMerge = false;
            }
            return state.cachedScene;
        }
    }

    private BoneOverlayScene buildSlice(
            final VirtualBoneRig rig, final Map<String, Double> paramValues, final String currentSelectedNodeId) {
        final RigPoseState pose = RigEvaluator.evaluateKinematic(rig, paramValues);
        evaluationCount.incrementAndGet();
        final Set<String> selectedIds = decodeBoneIdForRig(currentSelectedNodeId, rig.rigId())
                .map(Set::of)
                .orElseGet(Set::of);
        return BoneOverlayBuilder.build(rig, pose, selectedIds);
    }

    private static Optional<String> decodeRigId(final String nodeId) {
        if (nodeId == null) {
            return Optional.empty();
        }
        final int sep = nodeId.indexOf(NODE_ID_SEPARATOR);
        return sep <= 0 ? Optional.empty() : Optional.of(nodeId.substring(0, sep));
    }

    private static Optional<String> decodeBoneIdForRig(final String nodeId, final String rigId) {
        if (decodeRigId(nodeId).filter(rigId::equals).isEmpty()) {
            return Optional.empty();
        }
        final int sep = nodeId.indexOf(NODE_ID_SEPARATOR);
        return sep < 0 || sep + NODE_ID_SEPARATOR.length() >= nodeId.length()
                ? Optional.empty()
                : Optional.of(nodeId.substring(sep + NODE_ID_SEPARATOR.length()));
    }

    private static void indexRigLocked(final ModelOverlayState state, final VirtualBoneRig rig) {
        if (!rig.enabled() || rig.parameterMappings().isEmpty()) {
            return;
        }
        final Set<String> paramIds = new HashSet<>();
        for (final ParameterBoneMapping mapping : rig.parameterMappings()) {
            final String paramId = mapping.parameterId();
            paramIds.add(paramId);
            state.paramToRigIds
                    .computeIfAbsent(paramId, ignored -> new LinkedHashSet<>())
                    .add(rig.rigId());
        }
        state.rigToParamIds.put(rig.rigId(), paramIds);
    }

    private static void removeRigIndexLocked(final ModelOverlayState state, final String rigId) {
        final Set<String> oldParams = state.rigToParamIds.remove(rigId);
        if (oldParams == null) {
            return;
        }
        for (final String paramId : oldParams) {
            final Set<String> rigIds = state.paramToRigIds.get(paramId);
            if (rigIds != null) {
                rigIds.remove(rigId);
                if (rigIds.isEmpty()) {
                    state.paramToRigIds.remove(paramId);
                }
            }
        }
    }

    private static final class ModelOverlayState {
        final Map<String, Set<String>> paramToRigIds = new HashMap<>();
        final Map<String, Set<String>> rigToParamIds = new HashMap<>();
        final Set<String> dirtyRigIds = new LinkedHashSet<>();
        final Map<String, BoneOverlayScene> slicesByRigId = new HashMap<>();
        BoneOverlayScene cachedScene;
        boolean needsMerge = true;
    }
}
