package dev.turboism.plugin.virtualbonedeformer.ui;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDeformerIdentity;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.overlay.BoneOverlayInteractionController;
import dev.turboism.plugin.virtualbonedeformer.overlay.BoneOverlayScene;
import dev.turboism.plugin.virtualbonedeformer.overlay.LazyOverlayCache;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.plugin.virtualbonedeformer.solver.SkeletalPhysicsState;
import dev.turboism.plugin.virtualbonedeformer.storage.BoneDeformerProjectRecognizer;
import dev.turboism.plugin.virtualbonedeformer.storage.VirtualBoneRigStore;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.StorageReadResult;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Holds in-memory rig state, sidecar persistence, live parameter values, physics state, and
 * lazily evaluated canvas overlay scenes for open Cubism models.
 */
public final class VirtualBoneSessionState {

    private static final long STORAGE_TIMEOUT_SECONDS = 5L;
    private static final String NODE_ID_SEPARATOR = "::";

    private final Map<String, Map<String, VirtualBoneRig>> rigsByModel = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> recognizedBoneDeformerIdsByModel = new ConcurrentHashMap<>();
    private final Map<String, Map<String, Double>> liveParamValuesByModel = new ConcurrentHashMap<>();
    private final Map<String, SkeletalPhysicsState> physicsStateByModel = new ConcurrentHashMap<>();
    private final LazyOverlayCache overlayCache = new LazyOverlayCache();
    private final Map<String, SelectionSummary> lastSelectionByModel = new ConcurrentHashMap<>();
    private final Map<String, String> documentIdToModelGuid = new ConcurrentHashMap<>();
    private volatile String selectedBoneNodeId;

    /**
     * Pair of a rig and one of its bones resolved from a tree node id.
     *
     * @param rig owning virtual bone rig
     * @param bone resolved bone definition
     */
    public record RigBonePair(VirtualBoneRig rig, BoneDefinition bone) {}

    /** Creates an empty session state store. */
    public VirtualBoneSessionState() {}

    /**
     * Returns all model GUIDs currently tracked in memory.
     *
     * @return immutable list of model GUIDs
     */
    public List<String> loadedModelGuids() {
        return List.copyOf(rigsByModel.keySet());
    }

    /**
     * Returns whether rigs are currently loaded for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @return {@code true} if the model is tracked
     */
    public boolean hasModel(final String modelGuid) {
        return rigsByModel.containsKey(modelGuid);
    }

    /**
     * Returns the rigs currently loaded for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @return immutable list of virtual bone rigs
     */
    public List<VirtualBoneRig> rigsForModel(final String modelGuid) {
        final Map<String, VirtualBoneRig> map = rigsByModel.get(modelGuid);
        return map == null ? List.of() : List.copyOf(map.values());
    }

    /**
     * Returns the mutable rig map for {@code modelGuid} or an empty map when absent.
     *
     * @param modelGuid owning model GUID
     * @return map of rig id to rig
     */
    public Map<String, VirtualBoneRig> rigMapForModel(final String modelGuid) {
        return rigsByModel.getOrDefault(modelGuid, Map.of());
    }

    /**
     * Returns the live mutable rig map for {@code modelGuid}, or {@code null} when unloaded.
     *
     * @param modelGuid owning model GUID
     * @return mutable rig map keyed by rig id, or {@code null}
     */
    public Map<String, VirtualBoneRig> mutableRigMapForModel(final String modelGuid) {
        return rigsByModel.get(modelGuid);
    }

    /**
     * Marks {@code rig} dirty in the lazy overlay cache without mutating tree or sidecar state.
     *
     * @param rig rig to re-index and mark dirty
     */
    public void markRigDirty(final VirtualBoneRig rig) {
        overlayCache.indexAndMarkRigDirty(rig);
    }

    /**
     * Returns the latest evaluated overlay scene for {@code modelGuid}, lazily rebuilding only
     * dirty rig slices on demand.
     *
     * @param modelGuid owning model GUID
     * @return overlay scene when rigs are loaded for {@code modelGuid}
     */
    public Optional<BoneOverlayScene> overlaySceneForModel(final String modelGuid) {
        return Optional.ofNullable(overlayCache.ensureUpToDate(
                modelGuid, rigsByModel.get(modelGuid), liveParamValuesByModel, selectedBoneNodeId));
    }

    /**
     * Returns the cumulative count of lazy overlay rig evaluations performed.
     *
     * @return overlay evaluation count
     */
    public long overlayEvaluationCount() {
        return overlayCache.evaluationCount();
    }

    /**
     * Returns the set of rig IDs currently marked dirty for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @return immutable set of dirty rig IDs
     */
    public Set<String> dirtyRigIdsForModel(final String modelGuid) {
        return overlayCache.dirtyRigIdsForModel(modelGuid);
    }

    /**
     * Returns the recognized project bone deformer IDs for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @return immutable set of deformer IDs
     */
    public Set<String> recognizedProjectBoneDeformerIds(final String modelGuid) {
        final Set<String> ids = recognizedBoneDeformerIdsByModel.get(modelGuid);
        return ids == null ? Set.of() : Set.copyOf(ids);
    }

    /**
     * Returns the live parameter values recorded for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @return parameter value map
     */
    public Map<String, Double> liveParamValues(final String modelGuid) {
        return liveParamValuesByModel.getOrDefault(modelGuid, Map.of());
    }

    /**
     * Records a live parameter value update for {@code modelGuid} and marks only dependent enabled
     * rigs dirty for lazy overlay evaluation.
     *
     * @param modelGuid owning model GUID
     * @param paramId parameter identifier
     * @param value updated parameter value
     */
    public void onParameterValueChanged(final String modelGuid, final String paramId, final double value) {
        overlayCache.onParameterValueChanged(
                modelGuid, paramId, value, liveParamValuesByModel, rigsByModel.get(modelGuid));
    }

    /**
     * Resets the skeletal physics state for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     */
    public void resetPhysics(final String modelGuid) {
        physicsStateByModel
                .computeIfAbsent(modelGuid, ignored -> new SkeletalPhysicsState())
                .resetAll();
    }

    /**
     * Returns the currently selected bone tree node id, if any.
     *
     * @return encoded node id, or {@code null}
     */
    public String selectedBoneNodeId() {
        return selectedBoneNodeId;
    }

    /**
     * Records the latest selection summary for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @param selection current selection summary
     */
    public void recordSelection(final String modelGuid, final SelectionSummary selection) {
        if (modelGuid != null && selection != null) {
            lastSelectionByModel.put(modelGuid, selection);
        }
    }

    /**
     * Returns the latest cached selection summary for {@code modelGuid}, or {@code null} when none
     * has been observed yet.
     *
     * @param modelGuid owning model GUID
     * @return last selection summary, or {@code null}
     */
    public SelectionSummary lastSelection(final String modelGuid) {
        return modelGuid == null ? null : lastSelectionByModel.get(modelGuid);
    }

    /**
     * Updates the selected bone tree node id and marks only affected rig overlay slices dirty.
     *
     * @param modelGuid owning model GUID
     * @param nextSelectedNodeId newly selected encoded node id, or {@code null}
     */
    public void updateSelectedBoneNode(final String modelGuid, final String nextSelectedNodeId) {
        final String previousSelected = selectedBoneNodeId;
        selectedBoneNodeId = nextSelectedNodeId;
        if (Objects.equals(previousSelected, nextSelectedNodeId)) {
            return;
        }
        overlayCache.markSelectionChanged(modelGuid, previousSelected, nextSelectedNodeId, rigsByModel.get(modelGuid));
    }

    /**
     * Associates a Cubism document id with its model GUID.
     *
     * @param docId document identifier
     * @param modelGuid model GUID
     */
    public void mapDocumentToModel(final String docId, final String modelGuid) {
        if (docId != null && !docId.isBlank() && modelGuid != null && !modelGuid.isBlank()) {
            documentIdToModelGuid.put(docId, modelGuid);
        }
    }

    /**
     * Removes a document id mapping.
     *
     * @param docId document identifier
     */
    public void removeDocumentMapping(final String docId) {
        if (docId != null) {
            documentIdToModelGuid.remove(docId);
        }
    }

    /**
     * Resolves a document id to its known model GUID, if mapped.
     *
     * @param docId document identifier
     * @return mapped model GUID, if present
     */
    public Optional<String> mappedModelGuid(final String docId) {
        if (docId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(documentIdToModelGuid.get(docId));
    }

    /**
     * Loads and reconciles virtual bone rigs for {@code modelGuid} from external sidecar storage.
     *
     * @param context plugin context
     * @param logger plugin logger
     * @param modelGuid owning model GUID
     * @return {@code true} if at least one rig was loaded
     */
    public boolean loadModelRigs(final PluginContext context, final PluginLogger logger, final String modelGuid) {
        List<VirtualBoneRig> sidecarRigs = List.of();
        try {
            final StorageReadResult<String> readResult = context.storage()
                    .readUtf8(VirtualBoneRigStore.storagePathForModel(modelGuid), VirtualBoneRigStore.MAX_STORE_BYTES)
                    .toCompletableFuture()
                    .get(STORAGE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (readResult != null && readResult.value().isPresent()) {
                sidecarRigs = VirtualBoneRigStore.parse(readResult.value().get());
            }
        } catch (final Exception failure) {
            logger.warn("Failed to load virtual bone sidecar for model " + modelGuid + ": " + failure.getMessage());
        }

        final List<BoneDeformerProjectRecognizer.RecognizedProjectDeformer> projectDeformers =
                scanActiveModelIfMatching(context, modelGuid);
        final BoneDeformerProjectRecognizer.ReconciliationResult reconciled =
                BoneDeformerProjectRecognizer.reconcile(modelGuid, sidecarRigs, projectDeformers);
        recognizedBoneDeformerIdsByModel.put(modelGuid, reconciled.recognizedDeformerIds());

        if (reconciled.rigs().isEmpty()) {
            return false;
        }
        final Map<String, VirtualBoneRig> modelMap = new ConcurrentHashMap<>();
        for (final VirtualBoneRig rig : reconciled.rigs()) {
            modelMap.put(rig.rigId(), rig);
        }
        rigsByModel.put(modelGuid, modelMap);
        resetPhysics(modelGuid);
        overlayCache.rebuildModelIndexAndMarkAllDirty(modelGuid, modelMap);
        return true;
    }

    /**
     * Persists all rigs for {@code modelGuid} to external sidecar storage.
     *
     * @param context plugin context
     * @param logger plugin logger
     * @param modelGuid owning model GUID
     */
    public void persistModelRigs(final PluginContext context, final PluginLogger logger, final String modelGuid) {
        if (modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        final List<VirtualBoneRig> rigs = rigsForModel(modelGuid);
        final String json = VirtualBoneRigStore.serialize(rigs);
        try {
            context.storage()
                    .writeUtf8Atomic(VirtualBoneRigStore.storagePathForModel(modelGuid), json)
                    .toCompletableFuture()
                    .get(STORAGE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (final Exception failure) {
            logger.warn("Failed to persist virtual bone sidecar for model " + modelGuid + ": " + failure.getMessage());
        }
    }

    /**
     * Removes all in-memory state for {@code modelGuid} and returns the removed rigs.
     *
     * @param modelGuid owning model GUID
     * @return removed rigs, or empty list if none were loaded
     */
    public List<VirtualBoneRig> removeModel(final String modelGuid) {
        final Map<String, VirtualBoneRig> removed = rigsByModel.remove(modelGuid);
        recognizedBoneDeformerIdsByModel.remove(modelGuid);
        liveParamValuesByModel.remove(modelGuid);
        physicsStateByModel.remove(modelGuid);
        overlayCache.removeModel(modelGuid);
        lastSelectionByModel.remove(modelGuid);
        return removed == null ? List.of() : List.copyOf(removed.values());
    }

    /**
     * Stores or replaces a rig in memory and marks it dirty in the lazy overlay cache.
     *
     * @param rig rig to store
     */
    public void putRig(final VirtualBoneRig rig) {
        rigsByModel
                .computeIfAbsent(rig.modelGuid(), ignored -> new ConcurrentHashMap<>())
                .put(rig.rigId(), rig);
        overlayCache.indexAndMarkRigDirty(rig);
    }

    /**
     * Removes a single rig from memory and the lazy overlay cache for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @param rigId rig identifier
     */
    public void removeRig(final String modelGuid, final String rigId) {
        final Map<String, VirtualBoneRig> modelMap = rigsByModel.get(modelGuid);
        if (modelMap != null) {
            modelMap.remove(rigId);
        }
        overlayCache.removeRig(modelGuid, rigId);
    }

    /** Clears all in-memory state on plugin disable. */
    public void clearAll() {
        rigsByModel.clear();
        recognizedBoneDeformerIdsByModel.clear();
        liveParamValuesByModel.clear();
        physicsStateByModel.clear();
        overlayCache.clear();
        lastSelectionByModel.clear();
        documentIdToModelGuid.clear();
        selectedBoneNodeId = null;
    }

    /**
     * Evaluates a canvas pointer drag against the lazily refreshed overlay scene and returns the
     * updated rig if a manipulation handle was hit.
     *
     * @param modelGuid owning model GUID
     * @param canvasX pointer X
     * @param canvasY pointer Y
     * @param deltaX drag delta X
     * @param deltaY drag delta Y
     * @return updated rig if a handle was hit
     */
    public Optional<VirtualBoneRig> applyCanvasDrag(
            final String modelGuid,
            final double canvasX,
            final double canvasY,
            final double deltaX,
            final double deltaY) {
        final BoneOverlayScene scene = overlayCache.ensureUpToDate(
                modelGuid, rigsByModel.get(modelGuid), liveParamValuesByModel, selectedBoneNodeId);
        if (scene == null) {
            return Optional.empty();
        }
        final Optional<BoneOverlayScene.ManipulationHandle> hit =
                BoneOverlayInteractionController.hitTest(scene, canvasX, canvasY);
        if (hit.isEmpty()) {
            return Optional.empty();
        }
        final BoneOverlayScene.ManipulationHandle handle = hit.get();
        final Map<String, VirtualBoneRig> modelMap = rigsByModel.get(modelGuid);
        if (modelMap == null) {
            return Optional.empty();
        }
        final VirtualBoneRig rig = modelMap.get(handle.rigId());
        if (rig == null) {
            return Optional.empty();
        }
        final Map<String, Double> paramValues = liveParamValuesByModel.getOrDefault(modelGuid, Map.of());
        final RigPoseState pose = RigEvaluator.evaluateKinematic(rig, paramValues);
        return Optional.of(BoneOverlayInteractionController.applyHandleDrag(
                rig, pose, handle, canvasX + deltaX, canvasY + deltaY));
    }

    /**
     * Finds the encoded node id associated with a backing deformer id in {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @param deformerId backing deformer id
     * @return encoded node id if found
     */
    public Optional<String> findNodeIdByBackingDeformerId(final String modelGuid, final String deformerId) {
        final Map<String, VirtualBoneRig> modelRigs = rigsByModel.get(modelGuid);
        if (modelRigs == null || !BoneDeformerIdentity.isBoneDeformerId(deformerId)) {
            return Optional.empty();
        }
        for (final VirtualBoneRig rig : modelRigs.values()) {
            for (final BoneDefinition bone : rig.bones()) {
                if (bone.backingDeformerId().filter(deformerId::equals).isPresent()
                        || bone.linkedTargetGuids().contains(deformerId)) {
                    return Optional.of(encodeNodeId(rig.rigId(), bone.boneId()));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves an encoded tree node id to its owning rig and bone.
     *
     * @param modelGuid owning model GUID
     * @param objectId encoded tree node id
     * @return resolved rig/bone pair if present
     */
    public Optional<RigBonePair> lookupRigAndBone(final String modelGuid, final String objectId) {
        final Optional<String> rigId = decodeRigId(objectId);
        final Optional<String> boneId = decodeBoneId(objectId);
        if (rigId.isEmpty() || boneId.isEmpty()) {
            return Optional.empty();
        }
        final Map<String, VirtualBoneRig> modelMap = rigsByModel.get(modelGuid);
        if (modelMap == null) {
            return Optional.empty();
        }
        final VirtualBoneRig rig = modelMap.get(rigId.get());
        if (rig == null) {
            return Optional.empty();
        }
        return rig.findBone(boneId.get()).map(bone -> new RigBonePair(rig, bone));
    }

    /**
     * Encodes a rig id and bone id into a synthetic tree node id.
     *
     * @param rigId rig identifier
     * @param boneId bone identifier
     * @return encoded node id
     */
    public static String encodeNodeId(final String rigId, final String boneId) {
        return rigId + NODE_ID_SEPARATOR + boneId;
    }

    /**
     * Decodes the rig id portion from a synthetic tree node id.
     *
     * @param nodeId encoded node id
     * @return rig id if well-formed
     */
    public static Optional<String> decodeRigId(final String nodeId) {
        if (nodeId == null) {
            return Optional.empty();
        }
        final int sep = nodeId.indexOf(NODE_ID_SEPARATOR);
        return sep <= 0 ? Optional.empty() : Optional.of(nodeId.substring(0, sep));
    }

    /**
     * Decodes the bone id portion from a synthetic tree node id.
     *
     * @param nodeId encoded node id
     * @return bone id if well-formed
     */
    public static Optional<String> decodeBoneId(final String nodeId) {
        if (nodeId == null) {
            return Optional.empty();
        }
        final int sep = nodeId.indexOf(NODE_ID_SEPARATOR);
        return sep < 0 || sep + NODE_ID_SEPARATOR.length() >= nodeId.length()
                ? Optional.empty()
                : Optional.of(nodeId.substring(sep + NODE_ID_SEPARATOR.length()));
    }

    /**
     * Decodes the bone id portion if {@code nodeId} belongs to {@code rigId}.
     *
     * @param nodeId encoded node id
     * @param rigId expected rig id
     * @return bone id if matching
     */
    public static Optional<String> decodeBoneIdForRig(final String nodeId, final String rigId) {
        if (decodeRigId(nodeId).filter(rigId::equals).isEmpty()) {
            return Optional.empty();
        }
        return decodeBoneId(nodeId);
    }

    private static List<BoneDeformerProjectRecognizer.RecognizedProjectDeformer> scanActiveModelIfMatching(
            final PluginContext context, final String modelGuid) {
        try {
            final CubismModel model = context.cubism().model().active();
            if (model == null
                    || model.id() == null
                    || !modelGuid.equals(model.id().value())) {
                return List.of();
            }
            return BoneDeformerProjectRecognizer.scanModel(model);
        } catch (final RuntimeException unavailable) {
            return List.of();
        }
    }
}
