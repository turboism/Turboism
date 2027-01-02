package dev.turboism.adapter.cubism.optimization.warpdeform.engine;

import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditSubtreeWorkspace.FrameWorkspace;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditSubtreeWorkspace.MorphScratch;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeHandles;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.HostOps;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.SubtreeParallelExecutor;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.ref.WeakReference;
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
public final class EditSubtreeCoordinator {

    private static final int INITIAL_MORPH_ENTRIES_CAP = 16;

    /** Field {@code h}. */
    public final EditSubtreeHandles h;

    private final EditSubtreeDirtyVerifier dirtyVerifier;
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
    /** Field {@code deformerMutationRegistry}. */
    public final EditSubtreeMorphAndDagSupport.MutatedDeformerRegistry deformerMutationRegistry;
    /** Field {@code modelCaches}. */
    public final WeakIdentityMap<Object, EditModelTopologyCache> modelCaches = new WeakIdentityMap<>();

    private final ThreadLocal<Boolean> inFastPath = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private final ThreadLocal<Boolean> fastMeshTransformThread;
    private final ThreadLocal<IdentityHashMap<Object, Boolean>> activeEditSourcesScratch =
            ThreadLocal.withInitial(IdentityHashMap::new);
    private final ThreadLocal<IdentityHashMap<Object, Boolean>> mutatedDeformerSourcesScratch =
            ThreadLocal.withInitial(IdentityHashMap::new);
    final ThreadLocal<MorphScratch> morphScratch = ThreadLocal.withInitial(MorphScratch::new);
    private final ThreadLocal<FrameWorkspace> frameWorkspace = ThreadLocal.withInitial(FrameWorkspace::new);

    /** Field {@code fastModelUpdates}. */
    public final LongAdder fastModelUpdates = new LongAdder();
    /** Field {@code fallbackModelUpdates}. */
    public final LongAdder fallbackModelUpdates = new LongAdder();
    /** Field {@code dirtyDeformersProcessed}. */
    public final LongAdder dirtyDeformersProcessed = new LongAdder();
    /** Field {@code skippedDeformers}. */
    public final LongAdder skippedDeformers = new LongAdder();
    /** Field {@code dirtyMeshesProcessed}. */
    public final LongAdder dirtyMeshesProcessed = new LongAdder();
    /** Field {@code skippedMeshes}. */
    public final LongAdder skippedMeshes = new LongAdder();
    /** Field {@code appearanceSkipped}. */
    public final LongAdder appearanceSkipped = new LongAdder();
    /** Field {@code fullArrayHashes}. */
    public final LongAdder fullArrayHashes = new LongAdder();
    /** Field {@code parallelDeformerLevels}. */
    public final LongAdder parallelDeformerLevels = new LongAdder();
    /** Field {@code parallelMeshBatches}. */
    public final LongAdder parallelMeshBatches = new LongAdder();
    /** Field {@code topologyEpochHits}. */
    public final LongAdder topologyEpochHits = new LongAdder();
    /** Field {@code topologyFullValidationFallbacks}. */
    public final LongAdder topologyFullValidationFallbacks = new LongAdder();
    /** Field {@code deformerEpochFastPathHits}. */
    public final LongAdder deformerEpochFastPathHits = new LongAdder();
    /** Field {@code deformerFullScanFallbacks}. */
    public final LongAdder deformerFullScanFallbacks = new LongAdder();
    /** Field {@code glueEpochFastPathHits}. */
    public final LongAdder glueEpochFastPathHits = new LongAdder();
    /** Field {@code glueFullScanFallbacks}. */
    public final LongAdder glueFullScanFallbacks = new LongAdder();

    /**
     * Creates a {@code EditSubtreeCoordinator} instance.
     * @param handles handles
     * @param parallelExecutor parallelExecutor
     */
    public EditSubtreeCoordinator(final EditSubtreeHandles handles, final SubtreeParallelExecutor parallelExecutor) {
        this(
                handles,
                parallelExecutor,
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new ThreadLocal<>());
    }

    /**
     * Creates a {@code EditSubtreeCoordinator} instance.
     * @param handles handles
     * @param parallelExecutor parallelExecutor
     * @param meshKeyformEpoch meshKeyformEpoch
     * @param gridMutationEpoch gridMutationEpoch
     */
    public EditSubtreeCoordinator(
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

    /**
     * Creates a {@code EditSubtreeCoordinator} instance.
     * @param handles handles
     * @param parallelExecutor parallelExecutor
     * @param meshKeyformEpoch meshKeyformEpoch
     * @param gridMutationEpoch gridMutationEpoch
     * @param localMeshEpoch localMeshEpoch
     * @param directLocalMeshEpoch directLocalMeshEpoch
     * @param fastMeshTransformThread fastMeshTransformThread
     */
    public EditSubtreeCoordinator(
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

    /**
     * Creates a {@code EditSubtreeCoordinator} instance.
     * @param handles handles
     * @param parallelExecutor parallelExecutor
     * @param meshKeyformEpoch meshKeyformEpoch
     * @param gridMutationEpoch gridMutationEpoch
     * @param localMeshEpoch localMeshEpoch
     * @param directLocalMeshEpoch directLocalMeshEpoch
     * @param topologyMutationEpoch topologyMutationEpoch
     * @param fastMeshTransformThread fastMeshTransformThread
     * @param topologyEpochGatingReady topologyEpochGatingReady
     */
    public EditSubtreeCoordinator(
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

    /**
     * Creates a {@code EditSubtreeCoordinator} instance.
     * @param handles handles
     * @param parallelExecutor parallelExecutor
     * @param meshKeyformEpoch meshKeyformEpoch
     * @param gridMutationEpoch gridMutationEpoch
     * @param localMeshEpoch localMeshEpoch
     * @param directLocalMeshEpoch directLocalMeshEpoch
     * @param topologyMutationEpoch topologyMutationEpoch
     * @param localDeformerEpoch localDeformerEpoch
     * @param fastMeshTransformThread fastMeshTransformThread
     * @param topologyEpochGatingReady topologyEpochGatingReady
     * @param deformerEpochGatingReady deformerEpochGatingReady
     */
    public EditSubtreeCoordinator(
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

    /**
     * Creates a {@code EditSubtreeCoordinator} instance.
     * @param handles handles
     * @param parallelExecutor parallelExecutor
     * @param meshKeyformEpoch meshKeyformEpoch
     * @param gridMutationEpoch gridMutationEpoch
     * @param localMeshEpoch localMeshEpoch
     * @param directLocalMeshEpoch directLocalMeshEpoch
     * @param topologyMutationEpoch topologyMutationEpoch
     * @param localDeformerEpoch localDeformerEpoch
     * @param localGlueEpoch localGlueEpoch
     * @param fastMeshTransformThread fastMeshTransformThread
     * @param topologyEpochGatingReady topologyEpochGatingReady
     * @param deformerEpochGatingReady deformerEpochGatingReady
     * @param glueEpochGatingReady glueEpochGatingReady
     */
    public EditSubtreeCoordinator(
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
        this.dirtyVerifier = new EditSubtreeDirtyVerifier(
                this.h,
                this.fullArrayHashes,
                this.deformerEpochFastPathHits,
                this.deformerFullScanFallbacks,
                this.glueEpochFastPathHits,
                this.glueFullScanFallbacks,
                this::isDeformerEpochGatingReady,
                this::isGlueEpochGatingReady,
                this.morphScratch);
        if (parallelExecutor != null) {
            parallelExecutor.setMeshThreadMarker(fastMeshTransformThread);
        }
    }

    /**
     * Executes {@code isTopologyEpochGatingReady}.
     * @return result
     */
    public boolean isTopologyEpochGatingReady() {
        try {
            return topologyEpochGatingReady.getAsBoolean();
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return false;
        }
    }

    /**
     * Executes {@code isDeformerEpochGatingReady}.
     * @return result
     */
    public boolean isDeformerEpochGatingReady() {
        try {
            return deformerEpochGatingReady.getAsBoolean();
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return false;
        }
    }

    /**
     * Executes {@code isGlueEpochGatingReady}.
     * @return result
     */
    public boolean isGlueEpochGatingReady() {
        try {
            return glueEpochGatingReady.getAsBoolean();
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            return false;
        }
    }

    /**
     * Executes {@code currentThreadWorkspace}.
     * @return result
     */
    public FrameWorkspace currentThreadWorkspace() {
        return frameWorkspace.get();
    }

    /**
     * Tier-2 topology validation gate: skips {@link EditModelTopologyCache#matchesFullTopology}
     * in O(1) when topology hooks are active and neither {@code topologyMutationEpoch} nor
     * {@code localMeshEpoch} changed since the baseline.
     * @param cache cache
     * @param model model
     * @param visibleMeshesList visibleMeshesList
     * @param startTopologyEpoch startTopologyEpoch
     * @param startLocalMeshEpoch startLocalMeshEpoch
     * @return result
     * @throws Throwable on host invocation error
     */
    public boolean validateTopologyGate(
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

    /** Executes {@code clearCaches}. */
    public void clearCaches() {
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

    /**
     * Records that one deformer keyform or source was mutated outside incremental evaluation.
     * @param source source
     */
    public void recordDeformerSourceMutated(final Object source) {
        deformerMutationRegistry.record(source);
    }

    /**
     * Returns the most recently updated model topology cache, or {@code null} when none exists.
     * @return result
     */
    public EditModelTopologyCache latestCacheSnapshot() {
        final WeakReference<EditModelTopologyCache> ref = latestCacheRef;
        return ref == null ? null : ref.get();
    }

    /**
     * Executes {@code setLatestCache}.
     * @param cache cache
     */
    public void setLatestCache(final EditModelTopologyCache cache) {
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
     * @param updater updater
     * @param model model
     * @param visibleMeshesObj visibleMeshesObj
     * @param updCtx updCtx
     * @param viewCtx viewCtx
     * @param ctx5 ctx5
     * @return result
     */
    public boolean tryFastCoreUpdate(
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
            if (cache.hasAnyConflictPolygon
                    || (h.updCtxGetSubParam != null && (Object) h.updCtxGetSubParam.invokeExact(updCtx) != null)) {
                return invalidateAndFallback(cache);
            }
            final Object paramSet = (Object) h.modelGetParameterSet.invokeExact(model);
            final Object modelSource = (Object) h.modelGetSource.invokeExact(model);
            if (paramSet == null
                    || modelSource == null
                    || (viewCtx != null
                            && (boolean) h.formAnimIsActive.invokeExact(h.formAnimTInstance(), viewCtx, model))) {
                return invalidateAndFallback(cache);
            }

            final Object doc = viewCtx == null ? null : (Object) h.viewGetDoc.invokeExact(viewCtx);
            final Object editMode = viewCtx == null ? null : (Object) h.viewGetEditMode.invokeExact(viewCtx);
            if (editMode != null && !h.editModeMainClass.isInstance(editMode)) {
                return invalidateAndFallback(cache);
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
                            model, modelSource, doc, viewCtx, updCtx, ctx5, visibleMeshesList, h)
                    || !validateTopologyGate(
                            cache, model, visibleMeshesList, startTopologyEpoch, startLocalMeshEpoch)) {
                return invalidateAndFallback(cache);
            }
            cache.lastEditing = EditSubtreeMorphAndDagSupport.isCurrentlyEditing(h, modelSource, editMode);

            final IdentityHashMap<Object, Boolean> activeEditSources = activeEditSourcesScratch.get();
            EditSubtreeMorphAndDagSupport.collectActiveEditSources(h, model, editMode, activeEditSources);
            if (!executeIncrementalCoreUpdate(cache, updater, model, updCtx, paramSet, activeEditSources)) {
                cache.disarmAppearanceSkip();
                return invalidateAndFallback(cache);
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

    /**
     * Normal {@code RETURN} tail hook recording clean post-native state for subsequent drag ticks.
     * @param updater updater
     * @param model model
     * @param visibleMeshesObj visibleMeshesObj
     * @param updCtx updCtx
     * @param viewCtx viewCtx
     * @param ctx5 ctx5
     */
    public void afterNativeCoreUpdate(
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
            final boolean curEditing = EditSubtreeMorphAndDagSupport.isCurrentlyEditing(h, modelSource, editMode);
            final IdentityHashMap<Object, Boolean> activeEditSources = activeEditSourcesScratch.get();
            EditSubtreeMorphAndDagSupport.collectActiveEditSources(h, model, editMode, activeEditSources);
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
     * @param artMesh artMesh
     * @param model model
     * @return result
     */
    public boolean shouldSkipCleanArtMeshAppearance(final Object artMesh, final Object model) {
        final boolean skip =
                EditSubtreeMorphAndDagSupport.shouldSkipCleanArtMeshAppearance(latestCacheSnapshot(), artMesh, model);
        if (skip) {
            appearanceSkipped.increment();
        }
        return skip;
    }

    private boolean invalidateAndFallback(final EditModelTopologyCache cache) {
        cache.validBaseline = false;
        fallbackModelUpdates.increment();
        return false;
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
            if (!dirtyVerifier.verifyLocalMeshesUnchanged(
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
            if (EditSubtreeMorphAndDagSupport.hasDirtyArtPath(c, ws, stamp)) {
                return false;
            }

            // Collect dirty ArtMeshes strictly from dirty deformers via pre-built deformerChildMeshes adjacency.
            EditSubtreeMorphAndDagSupport.collectDirtyMeshesFromDeformers(c, ws, stamp);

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

            final HostOps acc = h.acc;
            if (!EditSubtreeMorphAndDagSupport.validateMorphTargetsForReinterp(c, h, acc, ws)) {
                return false;
            }

            // Execute all dirty deformer subtrees via single-dispatch DAG continuation stealing plus ArtMeshes.
            final int dirtyDefCount = ws.dirtyDefCount;
            final int dagCount = EditSubtreeMorphAndDagSupport.collectDirtyIndicesInDagOrder(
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
            if (!EditSubtreeMorphAndDagSupport.materializeDirtyNodes(c, ws, dagCount, initialDirtyMeshCount)) {
                return false;
            }

            // Update model timestamp without clearing clean siblings' parameter-outside flags.
            acc.modelSetLastUpdatedTime(model, System.currentTimeMillis());

            final Object canvasCoordType = h.canvasCoordType.get();
            fastMeshTransformThread.set(Boolean.TRUE);
            try {
                // Canvas translations can preserve both keyform versions and position hashes.
                for (int k = 0; k < ws.needsReinterpCount; k++) {
                    final int i = ws.needsReinterpList[k];
                    dirtyVerifier.reinterpolateDeformer(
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
                if (anyGlueDirty
                        && !EditSubtreeMorphAndDagSupport.recomputeDirtyGlues(
                                c, h, updater, model, paramSet, updCtx, ws, stamp)) {
                    return false;
                }
            } finally {
                fastMeshTransformThread.remove();
            }

            // Refresh snapshots strictly for dirty meshes/deformers/glues and arm appearance-skip for clean siblings.
            if (!EditSubtreeMorphAndDagSupport.refreshDirtyBaselines(
                    c,
                    h,
                    activeEditSources,
                    mutatedDefSources,
                    checkAllDefKf,
                    meshKfMutated,
                    anyGlueDirty,
                    dirtyDefCount,
                    dagCount,
                    ws,
                    stamp,
                    fullArrayHashes)) {
                return false;
            }
            final int finalDirtyMeshes = ws.dirtyMeshCount;
            dirtyMeshesProcessed.add(finalDirtyMeshes);
            skippedMeshes.add(nMesh - finalDirtyMeshes);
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

    /**
     * Detects dirty root deformers into the reusable frame workspace.
     * @param c topology cache
     * @param activeEditSources currently edited sources
     * @param checkAllDefKeyforms whether to verify all deformer keyforms
     * @param mutatedDefSources mutated deformer sources since last frame
     * @param startLocalDeformerEpoch starting local deformer epoch
     * @param acc host accessor
     * @param ws reusable frame workspace
     * @param stamp current frame stamp
     * @return {@code true} if fast-path dirty detection succeeded
     * @throws Throwable on host invocation error
     */
    public boolean detectDirtyRootDeformers(
            final EditModelTopologyCache c,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final boolean checkAllDefKeyforms,
            final IdentityHashMap<Object, Boolean> mutatedDefSources,
            final long startLocalDeformerEpoch,
            final HostOps acc,
            final FrameWorkspace ws,
            final int stamp)
            throws Throwable {
        return dirtyVerifier.detectDirtyRootDeformers(
                c, activeEditSources, checkAllDefKeyforms, mutatedDefSources, startLocalDeformerEpoch, acc, ws, stamp);
    }

    /**
     * Detects dirty root deformers into explicit boolean arrays.
     * @param c topology cache
     * @param activeEditSources currently edited sources
     * @param checkAllDefKeyforms whether to verify all deformer keyforms
     * @param mutatedDefSources mutated deformer sources since last frame
     * @param startLocalDeformerEpoch starting local deformer epoch
     * @param acc host accessor
     * @param rootDirty output root dirty flags
     * @param needsReinterp output re-interpolation flags
     * @param dirtyDef output dirty deformer flags
     * @return {@code true} if fast-path dirty detection succeeded
     * @throws Throwable on host invocation error
     */
    public boolean detectDirtyRootDeformers(
            final EditModelTopologyCache c,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final boolean checkAllDefKeyforms,
            final IdentityHashMap<Object, Boolean> mutatedDefSources,
            final long startLocalDeformerEpoch,
            final HostOps acc,
            final boolean[] rootDirty,
            final boolean[] needsReinterp,
            final boolean[] dirtyDef)
            throws Throwable {
        return dirtyVerifier.detectDirtyRootDeformers(
                c,
                activeEditSources,
                checkAllDefKeyforms,
                mutatedDefSources,
                startLocalDeformerEpoch,
                acc,
                rootDirty,
                needsReinterp,
                dirtyDef);
    }

    /**
     * Computes the dirty glue connected closure using the coordinator's host accessor.
     * @param c topology cache
     * @param activeEditSources currently edited sources
     * @param startGlueMutationEpoch starting glue mutation epoch
     * @param startGridEpoch starting grid mutation epoch
     * @param ws reusable frame workspace
     * @param stamp current frame stamp
     * @return {@code true} if any glue is dirty
     * @throws Throwable on host invocation error
     */
    public boolean computeDirtyGlueClosure(
            final EditModelTopologyCache c,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final long startGlueMutationEpoch,
            final long startGridEpoch,
            final FrameWorkspace ws,
            final int stamp)
            throws Throwable {
        return dirtyVerifier.computeDirtyGlueClosure(
                c, activeEditSources, startGlueMutationEpoch, startGridEpoch, ws, stamp);
    }

    /**
     * Computes the dirty glue connected closure using an explicit host accessor.
     * @param c topology cache
     * @param activeEditSources currently edited sources
     * @param startGlueMutationEpoch starting glue mutation epoch
     * @param startGridEpoch starting grid mutation epoch
     * @param acc host accessor
     * @param ws reusable frame workspace
     * @param stamp current frame stamp
     * @return {@code true} if any glue is dirty
     * @throws Throwable on host invocation error
     */
    public boolean computeDirtyGlueClosure(
            final EditModelTopologyCache c,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final long startGlueMutationEpoch,
            final long startGridEpoch,
            final HostOps acc,
            final FrameWorkspace ws,
            final int stamp)
            throws Throwable {
        return dirtyVerifier.computeDirtyGlueClosure(
                c, activeEditSources, startGlueMutationEpoch, startGridEpoch, acc, ws, stamp);
    }

    /**
     * Executes {@code collectDirtyIndicesInDagOrder}.
     * @param deformerChildren deformerChildren
     * @param deformerParentIdx deformerParentIdx
     * @param rootDirty rootDirty
     * @param dirtyDef dirtyDef
     * @return result
     */
    public static int[] collectDirtyIndicesInDagOrder(
            final int[][] deformerChildren,
            final int[] deformerParentIdx,
            final boolean[] rootDirty,
            final boolean[] dirtyDef) {
        return EditSubtreeMorphAndDagSupport.collectDirtyIndicesInDagOrder(
                deformerChildren, deformerParentIdx, rootDirty, dirtyDef);
    }

    /**
     * Executes {@code collectDirtyIndicesInDagOrder}.
     * @param deformerChildren deformerChildren
     * @param deformerParentIdx deformerParentIdx
     * @param rootDirtyList rootDirtyList
     * @param rootDirtyCount rootDirtyCount
     * @param dirtyDefStamp dirtyDefStamp
     * @param stamp stamp
     * @param expectedDirtyCount expectedDirtyCount
     * @param out out
     * @return result
     */
    public static int collectDirtyIndicesInDagOrder(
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
}
