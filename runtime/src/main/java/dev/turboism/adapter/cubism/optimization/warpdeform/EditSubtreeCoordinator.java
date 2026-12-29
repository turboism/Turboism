package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BooleanSupplier;

/**
 * Edit-mode dirty-subtree incremental evaluator and single-dispatch DAG parallel transform coordinator.
 *
 * <p>Detects which root deformers changed between {@code updateModel} frames when parameters,
 * topology, and non-deformer drawables stayed invariant, propagates dirt strictly down the DAG,
 * re-interpolates dirty roots on EDT with zero-allocation morph blending and buffer reuse,
 * dispatches all dirty deformers and dirty ArtMeshes under one DAG barrier, and elides clean
 * ArtMesh appearance uploads. Any unrecognized mutation falls back fail-closed to host code.</p>
 */
final class EditSubtreeCoordinator {

    private static final float ZERO_F = 0.0f;
    private static final float UNIT_SCALE = 1.0f;
    private static final float NEG_ONE = -1.0f;
    private static final int INITIAL_MORPH_ENTRIES_CAP = 16;

    private final EditSubtreeHandles h;
    private final SubtreeParallelExecutor parallelExecutor;
    private final AtomicLong meshKeyformEpoch;
    private final AtomicLong gridMutationEpoch;
    private final AtomicLong localMeshEpoch;
    private final AtomicLong directLocalMeshEpoch;
    private final AtomicLong topologyMutationEpoch;
    private final AtomicLong localDeformerEpoch;
    private final AtomicLong localGlueEpoch;
    private final BooleanSupplier topologyEpochGatingReady;
    private final BooleanSupplier deformerEpochGatingReady;
    private final BooleanSupplier glueEpochGatingReady;
    final EditSubtreeMorphAndDagSupport.MutatedDeformerRegistry deformerMutationRegistry;
    final WeakIdentityMap<Object, EditModelTopologyCache> modelCaches = new WeakIdentityMap<>();
    private final ThreadLocal<Boolean> inFastPath = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private final ThreadLocal<Boolean> fastMeshTransformThread;
    private final ThreadLocal<IdentityHashMap<Object, Boolean>> activeEditSourcesScratch =
            ThreadLocal.withInitial(IdentityHashMap::new);
    private final ThreadLocal<IdentityHashMap<Object, Boolean>> mutatedDeformerSourcesScratch =
            ThreadLocal.withInitial(IdentityHashMap::new);
    private final ThreadLocal<MorphScratch> morphScratch = ThreadLocal.withInitial(MorphScratch::new);
    private final ThreadLocal<FrameWorkspace> frameWorkspace = ThreadLocal.withInitial(FrameWorkspace::new);

    final LongAdder fastModelUpdates = new LongAdder();
    final LongAdder fallbackModelUpdates = new LongAdder();
    final LongAdder dirtyDeformersProcessed = new LongAdder();
    final LongAdder skippedDeformers = new LongAdder();
    final LongAdder dirtyMeshesProcessed = new LongAdder();
    final LongAdder skippedMeshes = new LongAdder();
    final LongAdder appearanceSkipped = new LongAdder();
    final LongAdder fullArrayHashes = new LongAdder();
    final LongAdder parallelDeformerLevels = new LongAdder();
    final LongAdder parallelMeshBatches = new LongAdder();
    final LongAdder topologyEpochHits = new LongAdder();
    final LongAdder topologyFullValidationFallbacks = new LongAdder();
    final LongAdder deformerEpochFastPathHits = new LongAdder();
    final LongAdder deformerFullScanFallbacks = new LongAdder();
    final LongAdder glueEpochFastPathHits = new LongAdder();
    final LongAdder glueFullScanFallbacks = new LongAdder();

    EditSubtreeCoordinator(final EditSubtreeHandles handles, final SubtreeParallelExecutor parallelExecutor) {
        this(
                handles,
                parallelExecutor,
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new ThreadLocal<>());
    }

    EditSubtreeCoordinator(
            final EditSubtreeHandles handles,
            final SubtreeParallelExecutor parallelExecutor,
            final AtomicLong meshKeyformEpoch,
            final AtomicLong gridMutationEpoch) {
        this(
                handles,
                parallelExecutor,
                meshKeyformEpoch,
                gridMutationEpoch,
                new AtomicLong(),
                new AtomicLong(),
                new ThreadLocal<>());
    }

    EditSubtreeCoordinator(
            final EditSubtreeHandles handles,
            final SubtreeParallelExecutor parallelExecutor,
            final AtomicLong meshKeyformEpoch,
            final AtomicLong gridMutationEpoch,
            final AtomicLong localMeshEpoch,
            final AtomicLong directLocalMeshEpoch,
            final ThreadLocal<Boolean> fastMeshTransformThread) {
        this(
                handles,
                parallelExecutor,
                meshKeyformEpoch,
                gridMutationEpoch,
                localMeshEpoch,
                directLocalMeshEpoch,
                new AtomicLong(),
                fastMeshTransformThread,
                () -> false);
    }

    EditSubtreeCoordinator(
            final EditSubtreeHandles handles,
            final SubtreeParallelExecutor parallelExecutor,
            final AtomicLong meshKeyformEpoch,
            final AtomicLong gridMutationEpoch,
            final AtomicLong localMeshEpoch,
            final AtomicLong directLocalMeshEpoch,
            final AtomicLong topologyMutationEpoch,
            final ThreadLocal<Boolean> fastMeshTransformThread,
            final BooleanSupplier topologyEpochGatingReady) {
        this(
                handles,
                parallelExecutor,
                meshKeyformEpoch,
                gridMutationEpoch,
                localMeshEpoch,
                directLocalMeshEpoch,
                topologyMutationEpoch,
                new AtomicLong(),
                fastMeshTransformThread,
                topologyEpochGatingReady,
                () -> false);
    }

    EditSubtreeCoordinator(
            final EditSubtreeHandles handles,
            final SubtreeParallelExecutor parallelExecutor,
            final AtomicLong meshKeyformEpoch,
            final AtomicLong gridMutationEpoch,
            final AtomicLong localMeshEpoch,
            final AtomicLong directLocalMeshEpoch,
            final AtomicLong topologyMutationEpoch,
            final AtomicLong localDeformerEpoch,
            final ThreadLocal<Boolean> fastMeshTransformThread,
            final BooleanSupplier topologyEpochGatingReady,
            final BooleanSupplier deformerEpochGatingReady) {
        this(
                handles,
                parallelExecutor,
                meshKeyformEpoch,
                gridMutationEpoch,
                localMeshEpoch,
                directLocalMeshEpoch,
                topologyMutationEpoch,
                localDeformerEpoch,
                new AtomicLong(),
                fastMeshTransformThread,
                topologyEpochGatingReady,
                deformerEpochGatingReady,
                () -> false);
    }

    EditSubtreeCoordinator(
            final EditSubtreeHandles handles,
            final SubtreeParallelExecutor parallelExecutor,
            final AtomicLong meshKeyformEpoch,
            final AtomicLong gridMutationEpoch,
            final AtomicLong localMeshEpoch,
            final AtomicLong directLocalMeshEpoch,
            final AtomicLong topologyMutationEpoch,
            final AtomicLong localDeformerEpoch,
            final AtomicLong localGlueEpoch,
            final ThreadLocal<Boolean> fastMeshTransformThread,
            final BooleanSupplier topologyEpochGatingReady,
            final BooleanSupplier deformerEpochGatingReady,
            final BooleanSupplier glueEpochGatingReady) {
        this.h = handles;
        this.parallelExecutor = parallelExecutor;
        this.meshKeyformEpoch = meshKeyformEpoch;
        this.gridMutationEpoch = gridMutationEpoch;
        this.localMeshEpoch = localMeshEpoch;
        this.directLocalMeshEpoch = directLocalMeshEpoch;
        this.topologyMutationEpoch = topologyMutationEpoch;
        this.localDeformerEpoch = localDeformerEpoch;
        this.localGlueEpoch = localGlueEpoch;
        this.fastMeshTransformThread = fastMeshTransformThread;
        this.topologyEpochGatingReady = topologyEpochGatingReady == null ? () -> false : topologyEpochGatingReady;
        this.deformerEpochGatingReady = deformerEpochGatingReady == null ? () -> false : deformerEpochGatingReady;
        this.glueEpochGatingReady = glueEpochGatingReady == null ? () -> false : glueEpochGatingReady;
        this.deformerMutationRegistry = new EditSubtreeMorphAndDagSupport.MutatedDeformerRegistry();
        if (parallelExecutor != null) {
            parallelExecutor.setMeshThreadMarker(fastMeshTransformThread);
        }
    }

    boolean isTopologyEpochGatingReady() {
        try {
            return topologyEpochGatingReady.getAsBoolean();
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return false;
        }
    }

    boolean isDeformerEpochGatingReady() {
        try {
            return deformerEpochGatingReady.getAsBoolean();
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return false;
        }
    }

    boolean isGlueEpochGatingReady() {
        try {
            return glueEpochGatingReady.getAsBoolean();
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return false;
        }
    }

    FrameWorkspace currentThreadWorkspace() {
        return frameWorkspace.get();
    }

    /**
     * Tier-2 topology validation gate: skips {@link EditModelTopologyCache#matchesFullTopology}
     * in O(1) when topology hooks are active and neither {@code topologyMutationEpoch} nor
     * {@code localMeshEpoch} changed since the baseline.
     */
    boolean validateTopologyGate(
            final EditModelTopologyCache cache,
            final Object model,
            final List<?> visibleMeshesList,
            final long startTopologyEpoch,
            final long startLocalMeshEpoch)
            throws Throwable {
        if (!isTopologyEpochGatingReady()) {
            topologyFullValidationFallbacks.increment();
            return cache.matchesFullTopology(model, visibleMeshesList, h);
        }
        if (startTopologyEpoch != cache.lastTopologyMutationEpoch) {
            topologyFullValidationFallbacks.increment();
            return false;
        }
        if (startLocalMeshEpoch != cache.lastLocalMeshEpoch) {
            topologyFullValidationFallbacks.increment();
            return cache.matchesFullTopology(model, visibleMeshesList, h);
        }
        topologyEpochHits.increment();
        return true;
    }

    private volatile WeakReference<EditModelTopologyCache> latestCacheRef;

    void clearCaches() {
        final EditModelTopologyCache recent = latestCacheSnapshot();
        if (recent != null) {
            recent.disarmAppearanceSkip();
        }
        modelCaches.clear();
        latestCacheRef = null;
        deformerMutationRegistry.clear();
        morphScratch.remove();
        frameWorkspace.remove();
        inFastPath.remove();
        fastMeshTransformThread.remove();
        activeEditSourcesScratch.remove();
        mutatedDeformerSourcesScratch.remove();
        if (parallelExecutor != null) {
            parallelExecutor.clearCaches();
        }
    }

    /** Records that one deformer keyform or source was mutated outside incremental evaluation. */
    void recordDeformerSourceMutated(final Object source) {
        deformerMutationRegistry.record(source);
    }

    /** Returns the most recently updated model topology cache, or {@code null} when none exists. */
    EditModelTopologyCache latestCacheSnapshot() {
        final WeakReference<EditModelTopologyCache> ref = latestCacheRef;
        return ref == null ? null : ref.get();
    }

    void setLatestCache(final EditModelTopologyCache cache) {
        if (cache == null) {
            latestCacheRef = null;
            return;
        }
        final WeakReference<EditModelTopologyCache> existing = latestCacheRef;
        if (existing != null && existing.get() == cache) {
            return;
        }
        latestCacheRef = new WeakReference<>(cache);
    }

    /**
     * Entry gate for {@code updater.updateCore(CModel, List, updCtx, CEViewContext, ctxParam)}.
     * Returns {@code true} when dirty-subtree evaluation handled the frame and the host method can
     * return immediately (with clean ArtMeshes disarmed from subsequent GL buffer uploads).
     */
    boolean tryFastCoreUpdate(
            final Object updater,
            final Object model,
            final Object visibleMeshesObj,
            final Object updCtx,
            final Object viewCtx,
            final Object ctx5) {
        final EditModelTopologyCache prior = latestCacheSnapshot();
        if (prior != null) {
            prior.disarmAppearanceSkip();
        }
        if (inFastPath.get()
                || model == null
                || updCtx == null
                || !(visibleMeshesObj instanceof List<?> visibleMeshesList)) {
            return false;
        }
        inFastPath.set(Boolean.TRUE);
        try {
            final EditModelTopologyCache cache = modelCaches.getOrCompute(model, EditModelTopologyCache::new);
            setLatestCache(cache);
            if (cache.hasAnyConflictPolygon) {
                cache.validBaseline = false;
                fallbackModelUpdates.increment();
                return false;
            }
            if (h.updCtxGetSubParam != null && (Object) h.updCtxGetSubParam.invokeExact(updCtx) != null) {
                cache.validBaseline = false;
                fallbackModelUpdates.increment();
                return false;
            }
            final Object paramSet = (Object) h.modelGetParameterSet.invokeExact(model);
            final Object modelSource = (Object) h.modelGetSource.invokeExact(model);
            if (paramSet == null || modelSource == null) {
                cache.validBaseline = false;
                fallbackModelUpdates.increment();
                return false;
            }
            if (viewCtx != null && (boolean) h.formAnimIsActive.invokeExact(h.formAnimTInstance(), viewCtx, model)) {
                cache.validBaseline = false;
                fallbackModelUpdates.increment();
                return false;
            }

            final Object doc = viewCtx == null ? null : (Object) h.viewGetDoc.invokeExact(viewCtx);
            final Object editMode = viewCtx == null ? null : (Object) h.viewGetEditMode.invokeExact(viewCtx);
            if (editMode != null && !h.editModeMainClass.isInstance(editMode)) {
                cache.validBaseline = false;
                fallbackModelUpdates.increment();
                return false;
            }
            if (!cache.validBaseline) {
                fallbackModelUpdates.increment();
                return false;
            }
            final long startTopologyEpoch = topologyMutationEpoch.get();
            final long startLocalMeshEpoch = localMeshEpoch.get();
            if (ExternalMutationVersion.read() != cache.lastExternalMutationVersion
                    || !cache.parametersUnchanged(paramSet, h)
                    || !cache.matchesGlobalsAndBoundary(
                            model, modelSource, doc, viewCtx, updCtx, ctx5, visibleMeshesList, h)) {
                cache.validBaseline = false;
                fallbackModelUpdates.increment();
                return false;
            }
            if (!validateTopologyGate(cache, model, visibleMeshesList, startTopologyEpoch, startLocalMeshEpoch)) {
                cache.validBaseline = false;
                fallbackModelUpdates.increment();
                return false;
            }
            cache.lastEditing = isCurrentlyEditing(modelSource, editMode);

            final IdentityHashMap<Object, Boolean> activeEditSources = activeEditSourcesScratch.get();
            collectActiveEditSources(model, editMode, activeEditSources);
            final boolean handled =
                    executeIncrementalCoreUpdate(cache, updater, model, updCtx, paramSet, activeEditSources);
            if (!handled) {
                cache.disarmAppearanceSkip();
                cache.validBaseline = false;
                fallbackModelUpdates.increment();
                return false;
            }
            fastModelUpdates.increment();
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            fallbackModelUpdates.increment();
            final EditModelTopologyCache cache = latestCacheSnapshot();
            if (cache != null) {
                cache.disarmAppearanceSkip();
                cache.validBaseline = false;
            }
            return false;
        } finally {
            activeEditSourcesScratch.get().clear();
            mutatedDeformerSourcesScratch.get().clear();
            inFastPath.set(Boolean.FALSE);
        }
    }

    /** Normal {@code RETURN} tail hook recording clean post-native state for subsequent drag ticks. */
    void afterNativeCoreUpdate(
            final Object updater,
            final Object model,
            final Object visibleMeshesObj,
            final Object updCtx,
            final Object viewCtx,
            final Object ctx5) {
        if (inFastPath.get() || model == null || updCtx == null) {
            return;
        }
        try {
            if (h.updCtxGetSubParam != null && (Object) h.updCtxGetSubParam.invokeExact(updCtx) != null) {
                return;
            }
            final Object paramSet = (Object) h.modelGetParameterSet.invokeExact(model);
            final Object modelSource = (Object) h.modelGetSource.invokeExact(model);
            if (paramSet == null || modelSource == null) {
                return;
            }
            if (viewCtx != null && (boolean) h.formAnimIsActive.invokeExact(h.formAnimTInstance(), viewCtx, model)) {
                return;
            }
            final EditModelTopologyCache cache = modelCaches.getOrCompute(model, EditModelTopologyCache::new);
            cache.disarmAppearanceSkip();
            setLatestCache(cache);
            final Object doc = viewCtx == null ? null : (Object) h.viewGetDoc.invokeExact(viewCtx);
            final Object editMode = viewCtx == null ? null : (Object) h.viewGetEditMode.invokeExact(viewCtx);
            final boolean curEditing = isCurrentlyEditing(modelSource, editMode);
            final IdentityHashMap<Object, Boolean> activeEditSources = activeEditSourcesScratch.get();
            collectActiveEditSources(model, editMode, activeEditSources);
            final long startDefKfEpoch = deformerMutationRegistry.epoch.get();
            final long startMeshKfEpoch = meshKeyformEpoch.get();
            final long startGridEpoch = gridMutationEpoch.get();
            final long startLocalMeshEpoch = localMeshEpoch.get();
            final long startDirectMeshEpoch = directLocalMeshEpoch.get();
            final long startTopologyEpoch = topologyMutationEpoch.get();
            final long startLocalDeformerEpoch = localDeformerEpoch.get();
            final long startGlueMutationEpoch = localGlueEpoch.get();
            final long startExternalMutationVersion = ExternalMutationVersion.read();
            cache.captureFullBaseline(
                    model,
                    modelSource,
                    doc,
                    viewCtx,
                    updCtx,
                    ctx5,
                    paramSet,
                    curEditing,
                    activeEditSources,
                    h,
                    fullArrayHashes);
            cache.lastDeformerKeyformEpoch = startDefKfEpoch;
            cache.lastMeshKeyformEpoch = startMeshKfEpoch;
            cache.lastGridMutationEpoch = startGridEpoch;
            cache.lastLocalMeshEpoch = startLocalMeshEpoch;
            cache.lastDirectLocalMeshEpoch = startDirectMeshEpoch;
            cache.lastTopologyMutationEpoch = startTopologyEpoch;
            cache.lastLocalDeformerEpoch = startLocalDeformerEpoch;
            cache.lastGlueMutationEpoch = startGlueMutationEpoch;
            cache.lastExternalMutationVersion = startExternalMutationVersion;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            final EditModelTopologyCache cache = latestCacheSnapshot();
            if (cache != null) {
                cache.disarmAppearanceSkip();
                cache.validBaseline = false;
            }
        } finally {
            activeEditSourcesScratch.get().clear();
        }
    }

    /**
     * Entry gate for {@code updater.updateArtMeshAppearance(CArtMesh, CModel, updCtx, doc)}.
     * Returns {@code true} to skip redundant {@code GMesh2} array copies and {@code .l()} VBO uploads
     * for clean ArtMeshes outside the active dirty subtree.
     */
    boolean shouldSkipCleanArtMeshAppearance(final Object artMesh, final Object model) {
        final EditModelTopologyCache recent = latestCacheSnapshot();
        if (recent == null
                || model == null
                || recent.skipThread != Thread.currentThread()
                || !recent.matchesModel(model)
                || (recent.activeDirtyMeshStampArray == null && recent.activeDirtyMeshes == null)
                || recent.visibleMeshes == null) {
            return false;
        }
        final Integer idx = recent.visibleMeshIndexByRef.get(artMesh);
        if (idx == null) {
            return false;
        }
        final int i = idx;
        final boolean skip;
        if (recent.activeDirtyMeshStampArray != null) {
            skip = i < recent.activeDirtyMeshStampArray.length
                    && recent.activeDirtyMeshStampArray[i] != recent.activeDirtyMeshStamp;
        } else {
            skip = i < recent.activeDirtyMeshes.length && !recent.activeDirtyMeshes[i];
        }
        if (--recent.remainingAppearanceChecks <= 0) {
            recent.disarmAppearanceSkip();
        }
        if (skip) {
            appearanceSkipped.increment();
        }
        return skip;
    }

    private boolean isCurrentlyEditing(final Object modelSource, final Object editMode) throws Throwable {
        if ((boolean) h.modelSourceIsEditing.invokeExact(modelSource)) {
            return true;
        }
        return editMode != null
                && h.editModeClass.isInstance(editMode)
                && (boolean) h.editModeIsEditing.invokeExact(editMode);
    }

    private void collectActiveEditSources(
            final Object model, final Object editMode, final IdentityHashMap<Object, Boolean> dst) throws Throwable {
        dst.clear();
        if (editMode == null || !h.editModeMainClass.isInstance(editMode)) {
            return;
        }
        final Object selector = (Object) h.editModeMainGetSelector.invokeExact(editMode);
        if (selector == null) {
            return;
        }
        final Object selectedRaw = (Object) h.selectorGetSelectedObjects.invokeExact(selector);
        if (selectedRaw instanceof List<?> selectedList) {
            for (final Object src : selectedList) {
                if (src != null) {
                    dst.put(src, Boolean.TRUE);
                }
            }
        }
        final Object hovering = (Object) h.selectorGetHoveringObject.invokeExact(selector);
        if (hovering == null) {
            return;
        }
        final Object guid = (Object) h.selectionGetGuid.invokeExact(hovering);
        if (guid == null) {
            return;
        }
        if (h.deformerGuidClass.isInstance(guid)) {
            final Object deformer = (Object) h.modelGetDeformer.invokeExact(model, guid);
            if (deformer != null) {
                final Object src = (Object) h.deformerGetSource.invokeExact(deformer);
                if (src != null) {
                    dst.put(src, Boolean.TRUE);
                }
            }
        } else if (h.drawableGuidClass.isInstance(guid)) {
            final Object drawable = (Object) h.modelGetDrawable.invokeExact(model, guid);
            if (drawable != null && h.artMeshClass.isInstance(drawable)) {
                final Object src = (Object) h.meshGetSource.invokeExact(drawable);
                if (src != null) {
                    dst.put(src, Boolean.TRUE);
                }
            }
        }
    }

    private boolean executeIncrementalCoreUpdate(
            final EditModelTopologyCache c,
            final Object updater,
            final Object model,
            final Object updCtx,
            final Object paramSet,
            final IdentityHashMap<Object, Boolean> activeEditSources)
            throws Throwable {
        final long startDefKfEpoch = deformerMutationRegistry.epoch.get();
        final long startMeshKfEpoch = meshKeyformEpoch.get();
        final long startGridEpoch = gridMutationEpoch.get();
        final long startLocalMeshEpoch = localMeshEpoch.get();
        final long startDirectMeshEpoch = directLocalMeshEpoch.get();
        final long startLocalDeformerEpoch = localDeformerEpoch.get();
        final long startGlueMutationEpoch = localGlueEpoch.get();
        final boolean gridMutated = startGridEpoch != c.lastGridMutationEpoch;
        final boolean meshKfMutated = gridMutated || startMeshKfEpoch != c.lastMeshKeyformEpoch;
        IdentityHashMap<Object, Boolean> mutatedDefSources = null;
        boolean checkAllDefKf = gridMutated;
        if (!checkAllDefKf && startDefKfEpoch != c.lastDeformerKeyformEpoch) {
            mutatedDefSources = mutatedDeformerSourcesScratch.get();
            mutatedDefSources.clear();
            if (deformerMutationRegistry.collectSince(c.lastDeformerKeyformEpoch, mutatedDefSources) < 0) {
                checkAllDefKf = true;
                mutatedDefSources = null;
            }
        }

        final int nDef = c.deformers.length;
        final int nMesh = c.visibleMeshes.length;
        final int nAff = c.affecters.length;
        final FrameWorkspace ws = currentThreadWorkspace();
        final int stamp = ws.beginFrame(nDef, nMesh, nAff);
        try {
            if (!detectDirtyRootDeformers(
                    c,
                    activeEditSources,
                    checkAllDefKf,
                    mutatedDefSources,
                    startLocalDeformerEpoch,
                    h.acc,
                    ws,
                    stamp)) {
                return false;
            }

            // Verify no local ArtMesh changes occurred (mesh-brush/vertex edits fall back to native).
            if (!verifyLocalMeshesUnchanged(
                    c,
                    nMesh,
                    activeEditSources,
                    startMeshKfEpoch,
                    startGridEpoch,
                    startLocalMeshEpoch,
                    startDirectMeshEpoch)) {
                return false;
            }

            // Propagate dirty strictly down the deformer child DAG.
            EditSubtreeMorphAndDagSupport.propagateDeformerDirt(c, ws, stamp);

            // If any ArtPath is attached inside the dirty subtree, fall back to full update safely.
            if (c.hasArtPaths) {
                for (final int depDefIdx : c.artPathDeformerIdx) {
                    if (depDefIdx >= 0 && ws.dirtyDefStamp[depDefIdx] == stamp) {
                        return false;
                    }
                }
            }

            // Collect dirty ArtMeshes strictly from dirty deformers via pre-built deformerChildMeshes adjacency.
            for (int k = 0; k < ws.dirtyDefCount; k++) {
                final int defIdx = ws.dirtyDefList[k];
                for (final int m : c.deformerChildMeshes[defIdx]) {
                    ws.markDirtyMesh(m, stamp);
                }
            }

            boolean anyGlueDirty = false;
            if (nAff > 0) {
                if (!c.allAffectersGlue) {
                    return false;
                }
                anyGlueDirty = computeDirtyGlueClosure(
                        c, activeEditSources, startGlueMutationEpoch, startGridEpoch, ws, stamp);
                if (anyGlueDirty) {
                    if (h.updaterUpdateAffectersSubset == null) {
                        return false;
                    }
                    for (int k = 0; k < ws.dirtyGlueCount; k++) {
                        final int g = ws.dirtyGlueList[k];
                        if (c.glueMeshAVisibleIdx[g] < 0 || c.glueMeshBVisibleIdx[g] < 0) {
                            // Fall back when a dirty glue references a mesh outside the visible subset.
                            return false;
                        }
                    }
                }
            }

            final EditSubtreeCompiledAccessors.HostOps acc = h.acc;

            for (int k = 0; k < ws.needsReinterpCount; k++) {
                final int i = ws.needsReinterpList[k];
                final Object deformer = EditModelTopologyCache.deref(c.deformers[i]);
                if (deformer == null) {
                    return false;
                }
                final Object src = acc.deformerGetSource(deformer);
                final List<?> targets = acc.sourceGetMorphTargets(src);
                if (targets != null && !targets.isEmpty() && h.morphTargetApply == null) {
                    return false;
                }
            }

            // Execute all dirty deformer subtrees via single-dispatch DAG continuation stealing plus ArtMeshes.
            final int dirtyDefCount = ws.dirtyDefCount;
            final int dagCount = collectDirtyIndicesInDagOrder(
                    c.deformerChildren,
                    c.deformerParentIdx,
                    ws.rootDirtyList,
                    ws.rootDirtyCount,
                    ws.dirtyDefStamp,
                    stamp,
                    dirtyDefCount,
                    ws.dirtyDefDagOrder);
            if (dagCount < 0) {
                // Cached DAG and dirty set disagree; run the native update rather than guess an order.
                return false;
            }
            ws.dirtyDefDagCount = dagCount;
            final int initialDirtyMeshCount = ws.dirtyMeshCount;

            // Materialize strong local snapshots for dirty nodes before mutating host state or dispatching workers.
            for (int k = 0; k < dagCount; k++) {
                final int defIdx = ws.dirtyDefDagOrder[k];
                final Object d = EditModelTopologyCache.deref(c.deformers[defIdx]);
                if (d == null) {
                    return false;
                }
                ws.setResolvedDeformer(defIdx, d);
                final int pIdx = c.deformerParentIdx[defIdx];
                if (pIdx >= 0 && ws.resolvedDeformers[pIdx] == null) {
                    final Object p = EditModelTopologyCache.deref(c.deformers[pIdx]);
                    if (p == null) {
                        return false;
                    }
                    ws.setResolvedDeformer(pIdx, p);
                }
            }
            for (int pos = 0; pos < initialDirtyMeshCount; pos++) {
                final int mIdx = ws.dirtyMeshList[pos];
                final Object mesh = EditModelTopologyCache.deref(c.visibleMeshes[mIdx]);
                if (mesh == null) {
                    return false;
                }
                ws.resolvedDirtyMeshes[pos] = mesh;
                ws.resolvedDirtyMeshParents[pos] = null;
                ws.resolvedDirtyMeshCount = pos + 1;
                final int pIdx = c.meshParentDeformerIdx[mIdx];
                if (pIdx >= 0) {
                    Object p = ws.resolvedDeformers[pIdx];
                    if (p == null) {
                        p = EditModelTopologyCache.deref(c.deformers[pIdx]);
                        if (p == null) {
                            return false;
                        }
                        ws.setResolvedDeformer(pIdx, p);
                    }
                    ws.resolvedDirtyMeshParents[pos] = p;
                }
            }

            // Update model timestamp without clearing clean siblings' parameter-outside flags.
            acc.modelSetLastUpdatedTime(model, System.currentTimeMillis());

            final Object canvasCoordType = h.canvasCoordType.get();
            fastMeshTransformThread.set(Boolean.TRUE);
            try {
                // Canvas translations can preserve both keyform versions and position hashes.
                for (int k = 0; k < ws.needsReinterpCount; k++) {
                    final int i = ws.needsReinterpList[k];
                    reinterpolateDeformer(
                            ws.resolvedDeformers[i],
                            c.deformerParentIdx[i] >= 0,
                            c.isWarp[i],
                            c.isRotation[i],
                            paramSet,
                            updCtx);
                }
                if (dagCount > 0 || initialDirtyMeshCount > 0) {
                    if (parallelExecutor.isParallelCapable()
                            && dagCount >= SubtreeParallelExecutor.MIN_PARALLEL_DEFORMERS) {
                        parallelDeformerLevels.increment();
                    }
                    if (parallelExecutor.isParallelCapable()
                            && initialDirtyMeshCount >= SubtreeParallelExecutor.MIN_PARALLEL_MESHES) {
                        parallelMeshBatches.increment();
                    }
                    parallelExecutor.executeDagAndMeshes(
                            ws.dirtyDefDagOrder,
                            dagCount,
                            ws.dirtyDefStamp,
                            stamp,
                            c.deformerChildren,
                            c.deformerParentIdx,
                            defIdx -> EditSubtreeMorphAndDagSupport.evaluateDirtyDeformerUnchecked(
                                    c, ws.resolvedDeformers, defIdx, acc),
                            initialDirtyMeshCount,
                            pos -> acc.prepareAndTransformArtMesh(
                                    ws.resolvedDirtyMeshes[pos], ws.resolvedDirtyMeshParents[pos], canvasCoordType));
                }
                dirtyDeformersProcessed.add(dirtyDefCount);
                skippedDeformers.add(nDef - dirtyDefCount);

                // Recompute only dirty CGlue connected components (affecter subset supported on 5.2+).
                if (anyGlueDirty) {
                    final ArrayList<Object> glueMeshes = ws.glueMeshesScratch;
                    final ArrayList<Object> dirtyGlues = ws.dirtyGluesScratch;
                    for (int k = 0; k < ws.dirtyGlueCount; k++) {
                        final int g = ws.dirtyGlueList[k];
                        final Object aff = EditModelTopologyCache.deref(c.affecters[g]);
                        if (aff == null) {
                            return false;
                        }
                        dirtyGlues.add(aff);
                        final int a = c.glueMeshAVisibleIdx[g];
                        final int b = c.glueMeshBVisibleIdx[g];
                        if (a >= 0 && ws.glueMeshAddedStamp[a] != stamp) {
                            ws.glueMeshAddedStamp[a] = stamp;
                            final Object meshA = EditModelTopologyCache.deref(c.visibleMeshes[a]);
                            if (meshA == null) {
                                return false;
                            }
                            h.meshSetAffectedForm.invokeExact(meshA, (Object) null);
                            glueMeshes.add(meshA);
                            ws.markDirtyMesh(a, stamp);
                        }
                        if (b >= 0 && ws.glueMeshAddedStamp[b] != stamp) {
                            ws.glueMeshAddedStamp[b] = stamp;
                            final Object meshB = EditModelTopologyCache.deref(c.visibleMeshes[b]);
                            if (meshB == null) {
                                return false;
                            }
                            h.meshSetAffectedForm.invokeExact(meshB, (Object) null);
                            glueMeshes.add(meshB);
                            ws.markDirtyMesh(b, stamp);
                        }
                    }
                    if (!dirtyGlues.isEmpty()) {
                        final float glueIntensity = (float) h.updCtxGetGlueIntensity.invokeExact(updCtx);
                        h.updaterUpdateAffectersSubset.invokeExact(
                                updater,
                                model,
                                paramSet,
                                (Object) glueMeshes,
                                (Object) dirtyGlues,
                                updCtx,
                                glueIntensity);
                    }
                }
            } finally {
                fastMeshTransformThread.remove();
            }

            // Refresh snapshots strictly for dirty meshes and arm appearance-skip for clean siblings.
            final int finalDirtyMeshes = ws.dirtyMeshCount;
            for (int k = 0; k < finalDirtyMeshes; k++) {
                final int m = ws.dirtyMeshList[k];
                final Object meshSrc = EditModelTopologyCache.deref(c.visibleMeshSources[m]);
                final boolean isSel = meshSrc != null && activeEditSources.containsKey(meshSrc);
                if (!c.recordMeshSnapshot(m, isSel, meshKfMutated || isSel, h, fullArrayHashes)) {
                    return false;
                }
            }
            c.armAppearanceSkip(Thread.currentThread(), ws.dirtyMeshStamp, stamp, nMesh);
            dirtyMeshesProcessed.add(finalDirtyMeshes);
            skippedMeshes.add(nMesh - finalDirtyMeshes);

            // Refresh baseline snapshots strictly for dirty deformers & dirty glues, bumping deformer overlay epochs.
            if (dirtyDefCount > 0 || anyGlueDirty) {
                c.nextEpoch++;
            }
            if (dirtyDefCount > 0) {
                final Long epochBoxed = Long.valueOf(c.nextEpoch);
                for (int k = 0; k < dagCount; k++) {
                    final int i = ws.dirtyDefDagOrder[k];
                    final Object src = EditModelTopologyCache.deref(c.deformerSources[i]);
                    if (src == null) {
                        return false;
                    }
                    final boolean isSel = activeEditSources.containsKey(src);
                    final boolean recomputeDefKf =
                            checkAllDefKf || isSel || (mutatedDefSources != null && mutatedDefSources.containsKey(src));
                    if (!c.recordDeformerSnapshot(i, isSel, recomputeDefKf, h, fullArrayHashes)) {
                        return false;
                    }
                    c.deformerEpochs.put(ws.resolvedDeformers[i], epochBoxed);
                    final int pIdx = c.deformerParentIdx[i];
                    if (c.isRotation[i] && pIdx >= 0 && c.isRotation[pIdx]) {
                        c.deformerEpochs.put(ws.resolvedDeformers[pIdx], epochBoxed);
                    }
                }
            }
            if (anyGlueDirty) {
                for (int k = 0; k < ws.dirtyGlueCount; k++) {
                    c.recordGlueSnapshot(ws.dirtyGlueList[k], h);
                }
            }
            c.lastDeformerKeyformEpoch = startDefKfEpoch;
            c.lastMeshKeyformEpoch = startMeshKfEpoch;
            c.lastGridMutationEpoch = startGridEpoch;
            c.lastLocalMeshEpoch = startLocalMeshEpoch;
            c.lastDirectLocalMeshEpoch = startDirectMeshEpoch;
            c.lastLocalDeformerEpoch = startLocalDeformerEpoch;
            c.lastGlueMutationEpoch = startGlueMutationEpoch;
            if (mutatedDefSources != null) {
                mutatedDefSources.clear();
            }
            return true;
        } finally {
            ws.clearResolvedRefs();
        }
    }

    boolean detectDirtyRootDeformers(
            final EditModelTopologyCache c,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final boolean checkAllDefKeyforms,
            final IdentityHashMap<Object, Boolean> mutatedDefSources,
            final long startLocalDeformerEpoch,
            final EditSubtreeCompiledAccessors.HostOps acc,
            final FrameWorkspace ws,
            final int stamp)
            throws Throwable {
        EditSubtreeMorphAndDagSupport.pruneUnselected(c.selectedDeformerBaselines, activeEditSources);
        final boolean canPrune = isDeformerEpochGatingReady()
                && c.unsupportedDeformerCount == 0
                && c.missingChildDeformedFormCount == 0
                && c.animatedDeformerCount == 0
                && !checkAllDefKeyforms
                && startLocalDeformerEpoch == c.lastLocalDeformerEpoch;
        if (canPrune) {
            deformerEpochFastPathHits.increment();
            if (!activeEditSources.isEmpty()) {
                for (final Object activeSrc : activeEditSources.keySet()) {
                    final int[] indices = c.deformerIndicesBySource.get(activeSrc);
                    if (indices == null) {
                        continue;
                    }
                    for (final int i : indices) {
                        if (!detectSingleDeformerDirty(
                                c, i, activeEditSources, false, mutatedDefSources, acc, ws, stamp)) {
                            return false;
                        }
                    }
                }
            }
            if (mutatedDefSources != null && !mutatedDefSources.isEmpty()) {
                for (final Object mutatedSrc : mutatedDefSources.keySet()) {
                    if (activeEditSources.containsKey(mutatedSrc)) {
                        continue;
                    }
                    final int[] indices = c.deformerIndicesBySource.get(mutatedSrc);
                    if (indices == null) {
                        continue;
                    }
                    for (final int i : indices) {
                        if (!detectSingleDeformerDirty(
                                c, i, activeEditSources, false, mutatedDefSources, acc, ws, stamp)) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }
        deformerFullScanFallbacks.increment();
        for (int i = 0; i < c.deformers.length; i++) {
            if (!detectSingleDeformerDirty(
                    c, i, activeEditSources, checkAllDefKeyforms, mutatedDefSources, acc, ws, stamp)) {
                return false;
            }
        }
        return true;
    }

    private boolean detectSingleDeformerDirty(
            final EditModelTopologyCache c,
            final int i,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final boolean checkAllDefKeyforms,
            final IdentityHashMap<Object, Boolean> mutatedDefSources,
            final EditSubtreeCompiledAccessors.HostOps acc,
            final FrameWorkspace ws,
            final int stamp)
            throws Throwable {
        final Object d = EditModelTopologyCache.deref(c.deformers[i]);
        final Object src = EditModelTopologyCache.deref(c.deformerSources[i]);
        if (d == null || src == null) {
            return false;
        }
        if (acc.deformerGetAnimatedForm(d) != null || acc.deformerGetLocalAnimatedForm(d) != null) {
            return false;
        }
        if (!c.isWarp[i] && !c.isRotation[i]) {
            return false;
        }
        if (c.deformerParentIdx[i] >= 0 && acc.deformerGetDeformedForm(d) == null) {
            return false;
        }
        final int srcVer = acc.sourceGetUpdateVersion(src);
        final int copiedVer = acc.deformerGetCopiedUpdateVersion(d);
        final boolean mutatedHook = mutatedDefSources != null && mutatedDefSources.containsKey(src);
        final boolean checkKf = checkAllDefKeyforms || activeEditSources.containsKey(src) || mutatedHook;
        final int kfStamp =
                checkKf ? EditModelTopologyCache.computeKeyformVersionStamp(src, acc) : c.lastDefKeyformVersionStamp[i];
        boolean versionOrKeyformChanged = mutatedHook
                || srcVer != c.lastDefSourceUpdateVer[i]
                || copiedVer != srcVer
                || kfStamp != c.lastDefKeyformVersionStamp[i];

        boolean formMutated = versionOrKeyformChanged || acc.deformerGetDirtyDeformedForm(d);
        final Object form = acc.deformerGetInterpolatedForm(d);
        if (!formMutated
                && (!EditModelTopologyCache.matchesWeakRef(c.lastDefInterpForm[i], form)
                        || (form != null && acc.formGetEditVersion(form) != c.lastDefInterpEditVer[i]))) {
            formMutated = true;
        }
        if (!versionOrKeyformChanged && activeEditSources.containsKey(src)) {
            final EditModelTopologyCache.SelectedDeformerBaseline sb = c.selectedDeformerBaselines.get(src);
            if (sb == null) {
                // First frame seeing this selected deformer evaluates its subtree once and records baseline.
                versionOrKeyformChanged = true;
                formMutated = true;
            } else {
                final int diff = sb.diff(src, form, c.isWarp[i], c.isRotation[i], h, fullArrayHashes);
                if (diff == EditModelTopologyCache.SelectedDeformerBaseline.DIFF_KEYFORM) {
                    versionOrKeyformChanged = true;
                    formMutated = true;
                } else if (diff == EditModelTopologyCache.SelectedDeformerBaseline.DIFF_LOCAL) {
                    formMutated = true;
                }
            }
        }
        // Canvas edits can change descendant geometry without changing local forms or keyform versions.
        final boolean refreshCanvas = c.lastEditing && c.isWarp[i] && activeEditSources.containsKey(src);
        if (formMutated || refreshCanvas) {
            final boolean reinterp = versionOrKeyformChanged
                    || (h != null && !(boolean) h.updaterOptimizeUpdateParam.invokeExact(h.updaterInstance.get()));
            ws.markRootDirty(i, stamp, reinterp);
        }
        return true;
    }

    boolean detectDirtyRootDeformers(
            final EditModelTopologyCache c,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final boolean checkAllDefKeyforms,
            final IdentityHashMap<Object, Boolean> mutatedDefSources,
            final long startLocalDeformerEpoch,
            final EditSubtreeCompiledAccessors.HostOps acc,
            final boolean[] rootDirty,
            final boolean[] needsReinterp,
            final boolean[] dirtyDef)
            throws Throwable {
        EditSubtreeMorphAndDagSupport.pruneUnselected(c.selectedDeformerBaselines, activeEditSources);
        final boolean canPrune = isDeformerEpochGatingReady()
                && c.unsupportedDeformerCount == 0
                && c.missingChildDeformedFormCount == 0
                && c.animatedDeformerCount == 0
                && !checkAllDefKeyforms
                && startLocalDeformerEpoch == c.lastLocalDeformerEpoch;
        if (canPrune) {
            deformerEpochFastPathHits.increment();
            if (!activeEditSources.isEmpty()) {
                for (final Object activeSrc : activeEditSources.keySet()) {
                    final int[] indices = c.deformerIndicesBySource.get(activeSrc);
                    if (indices == null) {
                        continue;
                    }
                    for (final int i : indices) {
                        if (!detectSingleDeformerDirty(
                                c,
                                i,
                                activeEditSources,
                                false,
                                mutatedDefSources,
                                acc,
                                rootDirty,
                                needsReinterp,
                                dirtyDef)) {
                            return false;
                        }
                    }
                }
            }
            if (mutatedDefSources != null && !mutatedDefSources.isEmpty()) {
                for (final Object mutatedSrc : mutatedDefSources.keySet()) {
                    if (activeEditSources.containsKey(mutatedSrc)) {
                        continue;
                    }
                    final int[] indices = c.deformerIndicesBySource.get(mutatedSrc);
                    if (indices == null) {
                        continue;
                    }
                    for (final int i : indices) {
                        if (!detectSingleDeformerDirty(
                                c,
                                i,
                                activeEditSources,
                                false,
                                mutatedDefSources,
                                acc,
                                rootDirty,
                                needsReinterp,
                                dirtyDef)) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }
        deformerFullScanFallbacks.increment();
        for (int i = 0; i < c.deformers.length; i++) {
            if (!detectSingleDeformerDirty(
                    c,
                    i,
                    activeEditSources,
                    checkAllDefKeyforms,
                    mutatedDefSources,
                    acc,
                    rootDirty,
                    needsReinterp,
                    dirtyDef)) {
                return false;
            }
        }
        return true;
    }

    private boolean detectSingleDeformerDirty(
            final EditModelTopologyCache c,
            final int i,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final boolean checkAllDefKeyforms,
            final IdentityHashMap<Object, Boolean> mutatedDefSources,
            final EditSubtreeCompiledAccessors.HostOps acc,
            final boolean[] rootDirty,
            final boolean[] needsReinterp,
            final boolean[] dirtyDef)
            throws Throwable {
        final Object d = EditModelTopologyCache.deref(c.deformers[i]);
        final Object src = EditModelTopologyCache.deref(c.deformerSources[i]);
        if (d == null || src == null) {
            return false;
        }
        if (acc.deformerGetAnimatedForm(d) != null || acc.deformerGetLocalAnimatedForm(d) != null) {
            return false;
        }
        if (!c.isWarp[i] && !c.isRotation[i]) {
            return false;
        }
        if (c.deformerParentIdx[i] >= 0 && acc.deformerGetDeformedForm(d) == null) {
            return false;
        }
        final int srcVer = acc.sourceGetUpdateVersion(src);
        final int copiedVer = acc.deformerGetCopiedUpdateVersion(d);
        final boolean mutatedHook = mutatedDefSources != null && mutatedDefSources.containsKey(src);
        final boolean checkKf = checkAllDefKeyforms || activeEditSources.containsKey(src) || mutatedHook;
        final int kfStamp =
                checkKf ? EditModelTopologyCache.computeKeyformVersionStamp(src, acc) : c.lastDefKeyformVersionStamp[i];
        boolean versionOrKeyformChanged = mutatedHook
                || srcVer != c.lastDefSourceUpdateVer[i]
                || copiedVer != srcVer
                || kfStamp != c.lastDefKeyformVersionStamp[i];

        boolean formMutated = versionOrKeyformChanged || acc.deformerGetDirtyDeformedForm(d);
        final Object form = acc.deformerGetInterpolatedForm(d);
        if (!formMutated
                && (!EditModelTopologyCache.matchesWeakRef(c.lastDefInterpForm[i], form)
                        || (form != null && acc.formGetEditVersion(form) != c.lastDefInterpEditVer[i]))) {
            formMutated = true;
        }
        if (!versionOrKeyformChanged && activeEditSources.containsKey(src)) {
            final EditModelTopologyCache.SelectedDeformerBaseline sb = c.selectedDeformerBaselines.get(src);
            if (sb == null) {
                // First frame seeing this selected deformer evaluates its subtree once and records baseline.
                versionOrKeyformChanged = true;
                formMutated = true;
            } else {
                final int diff = sb.diff(src, form, c.isWarp[i], c.isRotation[i], h, fullArrayHashes);
                if (diff == EditModelTopologyCache.SelectedDeformerBaseline.DIFF_KEYFORM) {
                    versionOrKeyformChanged = true;
                    formMutated = true;
                } else if (diff == EditModelTopologyCache.SelectedDeformerBaseline.DIFF_LOCAL) {
                    formMutated = true;
                }
            }
        }
        // Canvas edits can change descendant geometry without changing local forms or keyform versions.
        final boolean refreshCanvas = c.lastEditing && c.isWarp[i] && activeEditSources.containsKey(src);
        if (formMutated || refreshCanvas) {
            rootDirty[i] = true;
            dirtyDef[i] = true;
            needsReinterp[i] = versionOrKeyformChanged
                    || (h != null && !(boolean) h.updaterOptimizeUpdateParam.invokeExact(h.updaterInstance.get()));
        }
        return true;
    }

    private boolean verifyLocalMeshesUnchanged(
            final EditModelTopologyCache c,
            final int nMesh,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final long startMeshKfEpoch,
            final long startGridEpoch,
            final long startLocalMeshEpoch,
            final long startDirectMeshEpoch)
            throws Throwable {
        if (startDirectMeshEpoch != c.lastDirectLocalMeshEpoch) {
            return false;
        }
        final EditSubtreeCompiledAccessors.HostOps acc = h.acc;
        EditSubtreeMorphAndDagSupport.pruneUnselected(c.selectedMeshBaselines, activeEditSources);
        final boolean hasParentGuidHandle = h.controllableSourceGetParentGuid != null;
        final boolean noMeshEpochsChanged = c.emptyOrNullGMeshCount == 0
                && startLocalMeshEpoch == c.lastLocalMeshEpoch
                && startMeshKfEpoch == c.lastMeshKeyformEpoch
                && startGridEpoch == c.lastGridMutationEpoch;
        if (noMeshEpochsChanged) {
            if (!activeEditSources.isEmpty()) {
                for (final Object activeSrc : activeEditSources.keySet()) {
                    final int[] indices = c.visibleMeshIndicesBySource.get(activeSrc);
                    if (indices == null) {
                        continue;
                    }
                    for (final int m : indices) {
                        if (!verifySingleLocalMeshUnchanged(c, m, false, hasParentGuidHandle, activeEditSources, acc)) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }
        final WeakReference<Object>[] partSources = c.partSources;
        final boolean[] partVisHierarchy = c.partVisHierarchy;
        for (int p = 0; p < partSources.length; p++) {
            final WeakReference<Object> pSrcRef = partSources[p];
            if (pSrcRef != null) {
                final Object pSrc = pSrcRef.get();
                if (pSrc == null) {
                    return false;
                }
                partVisHierarchy[p] = acc.controllableSourceIsVisibleHierarchy(pSrc);
            } else {
                partVisHierarchy[p] = false;
            }
        }
        final boolean checkAllKeyforms =
                startMeshKfEpoch != c.lastMeshKeyformEpoch || startGridEpoch != c.lastGridMutationEpoch;
        for (int m = 0; m < nMesh; m++) {
            if (!verifySingleLocalMeshUnchanged(c, m, checkAllKeyforms, hasParentGuidHandle, activeEditSources, acc)) {
                return false;
            }
        }
        return true;
    }

    private boolean verifySingleLocalMeshUnchanged(
            final EditModelTopologyCache c,
            final int m,
            final boolean checkAllKeyforms,
            final boolean hasParentGuidHandle,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final EditSubtreeCompiledAccessors.HostOps acc)
            throws Throwable {
        final Object mesh = EditModelTopologyCache.deref(c.visibleMeshes[m]);
        final Object src = EditModelTopologyCache.deref(c.visibleMeshSources[m]);
        if (mesh == null || src == null) {
            return false;
        }
        if (acc.meshGetAnimatedForm(mesh) != null || acc.meshGetLocalAnimatedForm(mesh) != null) {
            return false;
        }
        if (acc.meshGetDeformedForm(mesh) == null && c.meshParentDeformerIdx[m] >= 0) {
            return false;
        }
        final int kfCount;
        final boolean isSelected = activeEditSources.containsKey(src);
        if (checkAllKeyforms || isSelected) {
            final List<?> keyforms = acc.sourceGetKeyforms(src);
            kfCount = keyforms == null ? 0 : keyforms.size();
            if (kfCount != c.lastMeshKeyformCount[m]
                    || EditModelTopologyCache.computeKeyformVersionStamp(src, h) != c.lastMeshKeyformVersionStamp[m]) {
                return false;
            }
        }
        if (acc.meshSourceGetMeshVersion(src) != c.lastMeshVer[m]
                || acc.meshGetCopiedMeshVersion(mesh) != c.lastMeshCopiedVer[m]
                || acc.meshGetDrawOrder(mesh) != c.lastMeshDrawOrder[m]) {
            return false;
        }
        final boolean srcVisible = acc.controllableSourceIsVisible(src);
        final int parentPartIdx = c.meshParentPartIdx[m];
        final boolean visHierarchy;
        if (hasParentGuidHandle) {
            final Object parentGuid = acc.controllableSourceGetParentGuid(src);
            if (parentPartIdx >= 0 && EditModelTopologyCache.matchesWeakRef(c.lastMeshParentGuid[m], parentGuid)) {
                visHierarchy = srcVisible && c.partVisHierarchy[parentPartIdx];
            } else if (parentPartIdx < 0 && parentGuid == null) {
                visHierarchy = acc.controllableSourceIsVisibleHierarchy(src);
            } else {
                return false;
            }
        } else {
            visHierarchy = acc.controllableSourceIsVisibleHierarchy(src);
        }
        if (srcVisible != c.lastMeshVisible[m] || visHierarchy != c.lastMeshVisHierarchy[m]) {
            return false;
        }
        final Object form = acc.meshGetInterpolatedForm(mesh);
        if (!EditModelTopologyCache.matchesWeakRef(c.lastMeshInterpForm[m], form)
                || (form != null && acc.formGetEditVersion(form) != c.lastMeshInterpEditVer[m])) {
            return false;
        }
        if (isSelected) {
            final EditModelTopologyCache.SelectedMeshBaseline mb = c.selectedMeshBaselines.get(src);
            if (mb == null || !mb.matches(src, form, h, fullArrayHashes)) {
                return false;
            }
        }
        final Object container = acc.meshGetContainer(mesh);
        final Object gmesh = container == null ? null : acc.meshContainerGetMesh(container);
        final float[] gPos = gmesh == null ? null : acc.meshBaseGetPositions(gmesh);
        if (gPos != c.lastMeshGMeshPosRefs[m]) {
            if (c.lastMeshGMeshPosRefs[m] != null
                    && c.lastMeshGMeshPosRefs[m].length == 0
                    && gPos != null
                    && gPos.length > 0) {
                // Adopt initial GMesh2 allocation made after first post-baseline updateModel loop.
                c.lastMeshGMeshPosRefs[m] = gPos;
                c.emptyOrNullGMeshCount--;
            } else {
                return false;
            }
        }
        return true;
    }

    boolean computeDirtyGlueClosure(
            final EditModelTopologyCache c,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final long startGlueMutationEpoch,
            final long startGridEpoch,
            final FrameWorkspace ws,
            final int stamp)
            throws Throwable {
        return computeDirtyGlueClosure(c, activeEditSources, startGlueMutationEpoch, startGridEpoch, h.acc, ws, stamp);
    }

    boolean computeDirtyGlueClosure(
            final EditModelTopologyCache c,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final long startGlueMutationEpoch,
            final long startGridEpoch,
            final EditSubtreeCompiledAccessors.HostOps acc,
            final FrameWorkspace ws,
            final int stamp)
            throws Throwable {
        final int[] meshQueue = ws.glueMeshQueue;
        int qHead = 0;
        int qTail = 0;
        final boolean canPrune = isGlueEpochGatingReady()
                && startGlueMutationEpoch == c.lastGlueMutationEpoch
                && startGridEpoch == c.lastGridMutationEpoch;
        if (canPrune) {
            glueEpochFastPathHits.increment();
            if (!activeEditSources.isEmpty()) {
                for (final Object activeSrc : activeEditSources.keySet()) {
                    final int[] indices = c.glueIndicesBySource.get(activeSrc);
                    if (indices == null) {
                        continue;
                    }
                    for (final int g : indices) {
                        if (c.isGlueDirty(g, acc)) {
                            ws.markDirtyGlue(g, stamp);
                            final int a = c.glueMeshAVisibleIdx[g];
                            final int b = c.glueMeshBVisibleIdx[g];
                            if (a >= 0 && ws.glueMeshQueuedStamp[a] != stamp) {
                                ws.glueMeshQueuedStamp[a] = stamp;
                                meshQueue[qTail++] = a;
                            }
                            if (b >= 0 && ws.glueMeshQueuedStamp[b] != stamp) {
                                ws.glueMeshQueuedStamp[b] = stamp;
                                meshQueue[qTail++] = b;
                            }
                        }
                    }
                }
            }
            for (int k = 0; k < ws.dirtyMeshCount; k++) {
                final int m = ws.dirtyMeshList[k];
                if (ws.glueMeshQueuedStamp[m] != stamp) {
                    ws.glueMeshQueuedStamp[m] = stamp;
                    meshQueue[qTail++] = m;
                }
            }
        } else {
            glueFullScanFallbacks.increment();
            for (int g = 0; g < c.affecters.length; g++) {
                final boolean ownDirty = c.isGlueDirty(g, acc);
                final int a = c.glueMeshAVisibleIdx[g];
                final int b = c.glueMeshBVisibleIdx[g];
                if (ownDirty
                        || (a >= 0 && ws.dirtyMeshStamp[a] == stamp)
                        || (b >= 0 && ws.dirtyMeshStamp[b] == stamp)) {
                    ws.markDirtyGlue(g, stamp);
                    if (a >= 0 && ws.glueMeshQueuedStamp[a] != stamp) {
                        ws.glueMeshQueuedStamp[a] = stamp;
                        meshQueue[qTail++] = a;
                    }
                    if (b >= 0 && ws.glueMeshQueuedStamp[b] != stamp) {
                        ws.glueMeshQueuedStamp[b] = stamp;
                        meshQueue[qTail++] = b;
                    }
                }
            }
        }
        while (qHead < qTail) {
            final int m = meshQueue[qHead++];
            final int[] glues = c.meshGlueAdjacency[m];
            if (glues == null) {
                continue;
            }
            for (final int g : glues) {
                if (ws.markDirtyGlue(g, stamp)) {
                    final int a = c.glueMeshAVisibleIdx[g];
                    final int b = c.glueMeshBVisibleIdx[g];
                    if (a >= 0 && ws.glueMeshQueuedStamp[a] != stamp) {
                        ws.glueMeshQueuedStamp[a] = stamp;
                        meshQueue[qTail++] = a;
                    }
                    if (b >= 0 && ws.glueMeshQueuedStamp[b] != stamp) {
                        ws.glueMeshQueuedStamp[b] = stamp;
                        meshQueue[qTail++] = b;
                    }
                }
            }
        }
        return ws.dirtyGlueCount > 0;
    }

    private void reinterpolateDeformer(
            final Object deformer,
            final boolean hasParent,
            final boolean isWarp,
            final boolean isRotation,
            final Object paramSet,
            final Object updCtx)
            throws Throwable {
        final EditSubtreeCompiledAccessors.HostOps acc = h.acc;
        final Object src = acc.deformerGetSource(deformer);
        final int srcVer = acc.sourceGetUpdateVersion(src);
        final int copiedVer = acc.deformerGetCopiedUpdateVersion(deformer);
        if (copiedVer != srcVer) {
            // Respect native deformedForm clearing so external Bezier drag baselines never alias mutated buffers.
            h.sourceReinitInstance.invokeExact(src, deformer);
        }
        final Object interpForm = acc.deformerGetInterpolatedForm(deformer);
        if (interpForm != null) {
            Object gridSrc = acc.sourceGetExtKeyformGrid(src);
            if (gridSrc == null) {
                gridSrc = acc.sourceGetKeyformGrid(src);
            }
            if (gridSrc != null) {
                h.deformerFormInterpolate.invokeExact(interpForm, gridSrc, paramSet, updCtx);
                acc.deformerFormSetCoordType(interpForm, acc.sourceGetCoordType(src));
            }
        }
        if (h.morphTargetApply != null) {
            final List<?> targets = acc.sourceGetMorphTargets(src);
            if (targets != null && !targets.isEmpty()) {
                final List<?> params = acc.paramSetGetParameters(paramSet);
                applyMorphTargetsFast(deformer, src, interpForm, targets, params, isWarp, isRotation, acc);
            }
        }
        acc.deformerSetDirtyDeformedForm(deformer, true);
    }

    private void applyMorphTargetsFast(
            final Object deformer,
            final Object src,
            final Object interpForm,
            final List<?> targets,
            final List<?> params,
            final boolean isWarp,
            final boolean isRotation,
            final EditSubtreeCompiledAccessors.HostOps acc)
            throws Throwable {
        final Object morphTargetInstance = h.morphTargetInstance.get();
        if (interpForm == null || params == null) {
            h.morphTargetApply.invokeExact(morphTargetInstance, deformer, (Object) params);
            return;
        }
        final Object morphTargetUtilsInstance = h.morphTargetUtilsInstance.get();
        final Object copyInfoDefault = h.copyInfoDefault.get();
        if (morphTargetUtilsInstance == null
                || h.morphTargetUseExtended == null
                || h.morphTargetResolveBaseForm == null
                || h.morphTargetSetGetList == null
                || h.morphTargetSetGetConstraintSet == null
                || h.morphTargetConstraintGetByParam == null
                || h.morphItemGetParameterGuid == null
                || h.morphItemGetKeyValue == null
                || h.morphItemGetKeyform == null
                || copyInfoDefault == null) {
            h.morphTargetApply.invokeExact(morphTargetInstance, deformer, (Object) params);
            return;
        }
        final boolean useExtended = (boolean) h.morphTargetUseExtended.invokeExact(morphTargetUtilsInstance, src);
        Object morphSet = useExtended ? acc.sourceGetExtMorphSet(src) : null;
        if (morphSet == null) {
            morphSet = acc.sourceGetMorphSet(src);
        }
        if (morphSet == null) {
            h.morphTargetApply.invokeExact(morphTargetInstance, deformer, (Object) params);
            return;
        }
        final Object constraintSet = h.morphTargetSetGetConstraintSet.invokeExact(morphSet);
        final Object keyFormMorphCompanion = h.keyFormMorphCompanion.get();
        final Object lower = h.morphTargetResolveBaseForm.invokeExact(keyFormMorphCompanion, src);
        final MorphScratch scratch = morphScratch.get();
        final int targetCount = targets.size();
        final int paramCount = params.size();

        for (int pIdx = 0; pIdx < paramCount; pIdx++) {
            final Object param = params.get(pIdx);
            final Object paramGuid = acc.paramGetGuid(param);
            if (!targetsContainGuid(targets, targetCount, paramGuid)) {
                continue;
            }
            // Verified host handle returns List<Object> of keyform morph targets.
            @SuppressWarnings("unchecked")
            final List<Object> kfMorphs =
                    (List<Object>) (Object) h.morphTargetSetGetList.invokeExact(morphSet, paramGuid);
            if (kfMorphs == null || kfMorphs.isEmpty() || lower == null) {
                continue;
            }
            final Object paramSrc = acc.paramGetSource(param);
            final Object paramSrcGuid = acc.paramSourceGetGuid(paramSrc);
            final float paramMaxVal = acc.paramSourceGetMaxValue(paramSrc);
            final float paramVal = acc.paramGetValue(param);
            final int entryCount = buildSortedMorphEntries(scratch, kfMorphs, paramSrcGuid, paramMaxVal, lower);
            final Object blendedMorph;
            try {
                if (entryCount < 2) {
                    blendedMorph = lower;
                } else {
                    blendedMorph = EditSubtreeMorphAndDagSupport.evaluateMorphInterval(
                            scratch, scratch.entries, entryCount, paramVal, lower, isWarp, acc, copyInfoDefault);
                }
            } finally {
                scratch.clearEntries(entryCount);
            }

            float weight = UNIT_SCALE;
            if (constraintSet != null) {
                // Verified host handle returns List<Object> of morph target constraints.
                @SuppressWarnings("unchecked")
                final List<Object> constraints =
                        (List<Object>) (Object) h.morphTargetConstraintGetByParam.invokeExact(constraintSet, paramGuid);
                if (constraints != null && !constraints.isEmpty()) {
                    final Object morphConstraintEvalInstance = h.morphConstraintEvalInstance.get();
                    if (h.morphConstraintEval == null || morphConstraintEvalInstance == null) {
                        // Fall back cleanly when constraint evaluator helper is unavailable.
                        h.morphTargetApply.invokeExact(morphTargetInstance, deformer, (Object) params);
                        return;
                    }
                    final Float evaluated = (Float) (Object) h.morphConstraintEval.invokeExact(
                            morphConstraintEvalInstance, (Object) constraints, (Object) params);
                    if (evaluated != null) {
                        weight = evaluated;
                    }
                }
            }

            final Object delta = scratch.obtainDeltaForm(blendedMorph, isWarp, acc, copyInfoDefault);
            acc.formBlend(delta, lower, NEG_ONE);
            acc.formPostBlend(delta);
            acc.formBlend(interpForm, delta, weight);
            acc.formPostBlend(interpForm);
        }

        final Object existingPreClamp = acc.deformerGetPreClampMorphedForm(deformer);
        if (EditSubtreeMorphAndDagSupport.canReuseDeformerFormInPlace(
                existingPreClamp, interpForm, lower, isWarp, acc)) {
            EditSubtreeMorphAndDagSupport.copyDeformerFormInPlace(
                    existingPreClamp, interpForm, isWarp, isRotation, acc);
        } else {
            acc.deformerSetPreClampMorphedForm(deformer, acc.formDeepCopy(interpForm, copyInfoDefault));
        }
        EditSubtreeMorphAndDagSupport.clampDeformerForm(interpForm, isRotation, acc);
    }

    private boolean targetsContainGuid(final List<?> targets, final int size, final Object paramGuid) throws Throwable {
        for (int i = 0; i < size; i++) {
            final Object itemGuid = h.morphItemGetParameterGuid.invokeExact(targets.get(i));
            if (paramGuid.equals(itemGuid)) {
                return true;
            }
        }
        return false;
    }

    private int buildSortedMorphEntries(
            final MorphScratch scratch,
            final List<Object> kfMorphs,
            final Object paramSrcGuid,
            final float paramMaxVal,
            final Object lower)
            throws Throwable {
        final int kfSize = kfMorphs.size();
        scratch.ensureCapacity(kfSize + 1);
        int count = 0;
        for (int i = 0; i < kfSize; i++) {
            final Object item = kfMorphs.get(i);
            final Object itemGuid = h.morphItemGetParameterGuid.invokeExact(item);
            if (!paramSrcGuid.equals(itemGuid)) {
                continue;
            }
            final Object kf = h.morphItemGetKeyform.invokeExact(item);
            if (kf == null) {
                continue;
            }
            final Float keyVal = (Float) (Object) h.morphItemGetKeyValue.invokeExact(item);
            final float v = keyVal != null ? keyVal : paramMaxVal;
            scratch.entries[count++].set(kf, v);
        }
        scratch.entries[count++].set(lower, ZERO_F);
        if (count > 1) {
            Arrays.sort(scratch.entries, 0, count, MorphKeyEntry::compareValue);
        }
        return count;
    }

    static int[] collectDirtyIndicesInDagOrder(
            final int[][] deformerChildren,
            final int[] deformerParentIdx,
            final boolean[] rootDirty,
            final boolean[] dirtyDef) {
        return EditSubtreeMorphAndDagSupport.collectDirtyIndicesInDagOrder(
                deformerChildren, deformerParentIdx, rootDirty, dirtyDef);
    }

    static int collectDirtyIndicesInDagOrder(
            final int[][] deformerChildren,
            final int[] deformerParentIdx,
            final int[] rootDirtyList,
            final int rootDirtyCount,
            final int[] dirtyDefStamp,
            final int stamp,
            final int expectedDirtyCount,
            final int[] out) {
        return EditSubtreeMorphAndDagSupport.collectDirtyIndicesInDagOrder(
                deformerChildren,
                deformerParentIdx,
                rootDirtyList,
                rootDirtyCount,
                dirtyDefStamp,
                stamp,
                expectedDirtyCount,
                out);
    }

    /** Per-thread lazily grown generational stamp and compact dirty-index workspace for zero-allocation steady frames. */
    static final class FrameWorkspace {
        int frameStamp;

        int[] rootDirtyStamp = new int[0];
        int[] needsReinterpStamp = new int[0];
        int[] dirtyDefStamp = new int[0];
        int[] dirtyMeshStamp = new int[0];
        int[] dirtyGlueStamp = new int[0];
        int[] glueMeshAddedStamp = new int[0];
        int[] glueMeshQueuedStamp = new int[0];

        int[] rootDirtyList = new int[0];
        int rootDirtyCount;
        int[] needsReinterpList = new int[0];
        int needsReinterpCount;
        int[] dirtyDefList = new int[0];
        int dirtyDefCount;
        int[] dirtyDefDagOrder = new int[0];
        int dirtyDefDagCount;
        int[] dirtyMeshList = new int[0];
        int dirtyMeshCount;
        int[] dirtyGlueList = new int[0];
        int dirtyGlueCount;
        int[] glueMeshQueue = new int[0];

        Object[] resolvedDeformers = new Object[0];
        int[] touchedResolvedDefSlots = new int[0];
        int touchedResolvedDefCount;
        Object[] resolvedDirtyMeshes = new Object[0];
        Object[] resolvedDirtyMeshParents = new Object[0];
        int resolvedDirtyMeshCount;

        final ArrayList<Object> glueMeshesScratch = new ArrayList<>();
        final ArrayList<Object> dirtyGluesScratch = new ArrayList<>();

        int beginFrame(final int nDef, final int nMesh, final int nAff) {
            ensureDeformerCapacity(nDef);
            ensureMeshCapacity(nMesh);
            ensureAffecterCapacity(nAff);
            if (frameStamp == Integer.MAX_VALUE) {
                Arrays.fill(rootDirtyStamp, 0);
                Arrays.fill(needsReinterpStamp, 0);
                Arrays.fill(dirtyDefStamp, 0);
                Arrays.fill(dirtyMeshStamp, 0);
                Arrays.fill(dirtyGlueStamp, 0);
                Arrays.fill(glueMeshAddedStamp, 0);
                Arrays.fill(glueMeshQueuedStamp, 0);
                frameStamp = 0;
            }
            frameStamp++;
            rootDirtyCount = 0;
            needsReinterpCount = 0;
            dirtyDefCount = 0;
            dirtyDefDagCount = 0;
            dirtyMeshCount = 0;
            dirtyGlueCount = 0;
            touchedResolvedDefCount = 0;
            resolvedDirtyMeshCount = 0;
            glueMeshesScratch.clear();
            dirtyGluesScratch.clear();
            return frameStamp;
        }

        void ensureDeformerCapacity(final int nDef) {
            if (rootDirtyStamp.length < nDef) {
                rootDirtyStamp = new int[nDef];
                needsReinterpStamp = new int[nDef];
                dirtyDefStamp = new int[nDef];
                rootDirtyList = new int[nDef];
                needsReinterpList = new int[nDef];
                dirtyDefList = new int[nDef];
                dirtyDefDagOrder = new int[nDef];
                resolvedDeformers = new Object[nDef];
                touchedResolvedDefSlots = new int[nDef];
            }
        }

        void ensureMeshCapacity(final int nMesh) {
            if (dirtyMeshStamp.length < nMesh) {
                dirtyMeshStamp = new int[nMesh];
                glueMeshAddedStamp = new int[nMesh];
                glueMeshQueuedStamp = new int[nMesh];
                dirtyMeshList = new int[nMesh];
                glueMeshQueue = new int[nMesh];
                resolvedDirtyMeshes = new Object[nMesh];
                resolvedDirtyMeshParents = new Object[nMesh];
            }
        }

        void ensureAffecterCapacity(final int nAff) {
            if (dirtyGlueStamp.length < nAff) {
                dirtyGlueStamp = new int[nAff];
                dirtyGlueList = new int[nAff];
            }
        }

        void markRootDirty(final int idx, final int stamp, final boolean reinterp) {
            if (rootDirtyStamp[idx] != stamp) {
                rootDirtyStamp[idx] = stamp;
                rootDirtyList[rootDirtyCount++] = idx;
            }
            if (dirtyDefStamp[idx] != stamp) {
                dirtyDefStamp[idx] = stamp;
                dirtyDefList[dirtyDefCount++] = idx;
            }
            if (reinterp && needsReinterpStamp[idx] != stamp) {
                needsReinterpStamp[idx] = stamp;
                needsReinterpList[needsReinterpCount++] = idx;
            }
        }

        boolean markDirtyDef(final int idx, final int stamp) {
            if (dirtyDefStamp[idx] != stamp) {
                dirtyDefStamp[idx] = stamp;
                dirtyDefList[dirtyDefCount++] = idx;
                return true;
            }
            return false;
        }

        boolean markDirtyMesh(final int idx, final int stamp) {
            if (dirtyMeshStamp[idx] != stamp) {
                dirtyMeshStamp[idx] = stamp;
                dirtyMeshList[dirtyMeshCount++] = idx;
                return true;
            }
            return false;
        }

        boolean markDirtyGlue(final int idx, final int stamp) {
            if (dirtyGlueStamp[idx] != stamp) {
                dirtyGlueStamp[idx] = stamp;
                dirtyGlueList[dirtyGlueCount++] = idx;
                return true;
            }
            return false;
        }

        void setResolvedDeformer(final int idx, final Object deformer) {
            if (resolvedDeformers[idx] == null) {
                touchedResolvedDefSlots[touchedResolvedDefCount++] = idx;
            }
            resolvedDeformers[idx] = deformer;
        }

        void clearResolvedRefs() {
            for (int k = 0; k < touchedResolvedDefCount; k++) {
                resolvedDeformers[touchedResolvedDefSlots[k]] = null;
            }
            touchedResolvedDefCount = 0;
            for (int k = 0; k < resolvedDirtyMeshCount; k++) {
                resolvedDirtyMeshes[k] = null;
                resolvedDirtyMeshParents[k] = null;
            }
            resolvedDirtyMeshCount = 0;
            glueMeshesScratch.clear();
            dirtyGluesScratch.clear();
        }
    }

    static final class MorphKeyEntry {
        Object form;
        float keyValue;

        void set(final Object form, final float keyValue) {
            this.form = form;
            this.keyValue = keyValue;
        }

        static int compareValue(final MorphKeyEntry a, final MorphKeyEntry b) {
            return Float.compare(a.keyValue, b.keyValue);
        }
    }

    static final class MorphScratch {
        private static final int WARP_SCRATCH_CAP = 16;

        MorphKeyEntry[] entries;
        final Object[] blendedWarpForms = new Object[WARP_SCRATCH_CAP];
        final int[] blendedWarpLens = new int[WARP_SCRATCH_CAP];
        int blendedWarpCount;
        int blendedWarpCursor;
        final Object[] deltaWarpForms = new Object[WARP_SCRATCH_CAP];
        final int[] deltaWarpLens = new int[WARP_SCRATCH_CAP];
        int deltaWarpCount;
        int deltaWarpCursor;
        Object blendedRotForm;
        Object deltaRotForm;

        MorphScratch() {
            entries = new MorphKeyEntry[INITIAL_MORPH_ENTRIES_CAP];
            for (int i = 0; i < entries.length; i++) {
                entries[i] = new MorphKeyEntry();
            }
        }

        void ensureCapacity(final int needed) {
            if (entries.length >= needed) {
                return;
            }
            final int oldLen = entries.length;
            entries = Arrays.copyOf(entries, Math.max(needed, oldLen * 2));
            for (int i = oldLen; i < entries.length; i++) {
                entries[i] = new MorphKeyEntry();
            }
        }

        void clearEntries(final int count) {
            for (int i = 0; i < count; i++) {
                entries[i].form = null;
            }
        }

        Object obtainBlendedForm(
                final Object template,
                final boolean isWarp,
                final EditSubtreeCompiledAccessors.HostOps acc,
                final Object defaultCopyInfo) {
            if (defaultCopyInfo == null) {
                throw new IllegalStateException("Missing default CopyInfo for morph blend copy.");
            }
            if (isWarp) {
                final float[] pos = acc.warpFormGetPositions(template);
                final int len = pos == null ? -1 : pos.length;
                for (int i = 0; i < blendedWarpCount; i++) {
                    if (blendedWarpLens[i] == len
                            && blendedWarpForms[i] != null
                            && blendedWarpForms[i].getClass() == template.getClass()) {
                        return blendedWarpForms[i];
                    }
                }
                final Object copy = acc.formDeepCopy(template, defaultCopyInfo);
                final int slot;
                if (blendedWarpCount < WARP_SCRATCH_CAP) {
                    slot = blendedWarpCount++;
                } else {
                    slot = blendedWarpCursor;
                    blendedWarpCursor = (blendedWarpCursor + 1) % WARP_SCRATCH_CAP;
                }
                blendedWarpForms[slot] = copy;
                blendedWarpLens[slot] = len;
                return copy;
            }
            if (blendedRotForm == null) {
                blendedRotForm = acc.formDeepCopy(template, defaultCopyInfo);
            }
            return blendedRotForm;
        }

        Object obtainDeltaForm(
                final Object src,
                final boolean isWarp,
                final EditSubtreeCompiledAccessors.HostOps acc,
                final Object defaultCopyInfo) {
            if (isWarp) {
                final float[] srcPos = acc.warpFormGetPositions(src);
                final int len = srcPos == null ? -1 : srcPos.length;
                for (int i = 0; i < deltaWarpCount; i++) {
                    if (deltaWarpLens[i] == len
                            && deltaWarpForms[i] != null
                            && deltaWarpForms[i].getClass() == src.getClass()) {
                        final Object cached = deltaWarpForms[i];
                        final float[] dstPos = acc.warpFormGetPositions(cached);
                        if (srcPos != null && dstPos != null) {
                            System.arraycopy(srcPos, 0, dstPos, 0, len);
                        }
                        copyDeformerScalarsAndCoordType(cached, src, acc);
                        return cached;
                    }
                }
                final Object copy = acc.formDeepCopy(src, defaultCopyInfo);
                final int slot;
                if (deltaWarpCount < WARP_SCRATCH_CAP) {
                    slot = deltaWarpCount++;
                } else {
                    slot = deltaWarpCursor;
                    deltaWarpCursor = (deltaWarpCursor + 1) % WARP_SCRATCH_CAP;
                }
                deltaWarpForms[slot] = copy;
                deltaWarpLens[slot] = len;
                return copy;
            }
            if (deltaRotForm == null) {
                deltaRotForm = acc.formDeepCopy(src, defaultCopyInfo);
            } else {
                acc.formReinit(deltaRotForm, src, defaultCopyInfo);
            }
            return deltaRotForm;
        }

        private static void copyDeformerScalarsAndCoordType(
                final Object dst, final Object src, final EditSubtreeCompiledAccessors.HostOps acc) {
            acc.deformerFormSetOpacity(dst, acc.deformerFormGetOpacity(src));
            copyColor(acc.deformerFormGetMultiplyColor(dst), acc.deformerFormGetMultiplyColor(src), acc);
            copyColor(acc.deformerFormGetScreenColor(dst), acc.deformerFormGetScreenColor(src), acc);
            final Object coordType = acc.deformerFormGetCoordType(src);
            if (coordType != null) {
                acc.deformerFormSetCoordType(dst, coordType);
            }
        }

        private static void copyColor(
                final Object dst, final Object src, final EditSubtreeCompiledAccessors.HostOps acc) {
            acc.colorSetA(dst, acc.colorGetA(src));
            acc.colorSetR(dst, acc.colorGetR(src));
            acc.colorSetG(dst, acc.colorGetG(src));
            acc.colorSetB(dst, acc.colorGetB(src));
        }
    }
}
