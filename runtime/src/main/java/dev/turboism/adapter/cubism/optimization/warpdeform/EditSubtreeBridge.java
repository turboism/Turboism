package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditModelTopologyCache;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditSubtreeCoordinator;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditSubtreeKeyformLookup;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeCompiledAccessors;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeFallbackKeyformOps;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeHandles;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.KeyformOps;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.SubtreeParallelExecutor;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformBridgeLifecycle;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformBridgePreference;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BooleanSupplier;

/**
 * Loader-neutral bridge owning edit-mode subtree deformation, mutation epochs, and keyform lookup slots.
 *
 * <p>Publishes 15 exact-typed {@link MethodHandle} and epoch slots into {@link System#getProperties()}
 * behind its own {@link #ENABLE_PROPERTY} kill switch.</p>
 */
public final class EditSubtreeBridge implements AutoCloseable {

    /** Explicit system-property kill switch gating subtree deformation and keyform fast paths. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.warpDeformEditSubtree";

    /** {@code MethodHandle} slot: {@code (updater, model, visibleMeshes, updCtx, viewCtx, ctx5) -> boolean}. */
    public static final String EDIT_SUBTREE_UPDATE_MODEL_PROPERTY = "turboism.warp-deform-edit.subtree-update-model";

    /** {@code MethodHandle} slot: {@code (updater, model, visibleMeshes, updCtx, viewCtx, ctx5) -> void}. */
    public static final String EDIT_SUBTREE_END_MODEL_PROPERTY = "turboism.warp-deform-edit.subtree-end-model";

    /** {@code MethodHandle} slot: {@code (artMesh, model) -> boolean}. */
    public static final String EDIT_SUBTREE_SKIP_MESH_APPEARANCE_PROPERTY =
            "turboism.warp-deform-edit.subtree-skip-mesh-appearance";

    /** {@code MethodHandle} slot: {@code (defaultPositions, warpDeformer, len) -> float[]} (reused or null). */
    public static final String WARP_REINIT_POS_PROPERTY = "turboism.warp-deform-edit.warp-reinit-pos";

    /** {@code MethodHandle} slot: {@code (slotIndex) -> float[2]} scratch buffer (or null on fallback). */
    public static final String ROT_SCRATCH_PROPERTY = "turboism.warp-deform-edit.rot-scratch";

    /** {@code AtomicLong} epoch slot incremented on {@code CArtMeshForm} keyform updates. */
    public static final String MESH_KEYFORM_EPOCH_PROPERTY = "turboism.warp-deform-edit.mesh-keyform-epoch";

    /** {@code AtomicLong} epoch slot incremented on {@code KeyformGridSource} and binding mutations. */
    public static final String GRID_MUTATION_EPOCH_PROPERTY = "turboism.warp-deform-edit.grid-mutation-epoch";

    /** {@code AtomicLong} epoch slot incremented on local ArtMesh, visibility, or GPU-mesh mutations. */
    public static final String LOCAL_MESH_EPOCH_PROPERTY = "turboism.warp-deform-edit.local-mesh-epoch";

    /** {@code AtomicLong} epoch slot incremented on direct unversioned ArtMesh position or draw-order writes. */
    public static final String DIRECT_LOCAL_MESH_EPOCH_PROPERTY = "turboism.warp-deform-edit.direct-local-mesh-epoch";

    /** {@code AtomicLong} epoch slot incremented on host model topology, hierarchy, or visibility mutations. */
    public static final String TOPOLOGY_MUTATION_EPOCH_PROPERTY = "turboism.warp-deform-edit.topology-mutation-epoch";

    /** {@code AtomicLong} epoch slot incremented on runtime deformer state mutations. */
    public static final String LOCAL_DEFORMER_EPOCH_PROPERTY = "turboism.warp-deform-edit.local-deformer-epoch";

    /** {@code AtomicLong} epoch slot incremented on Glue source, instance, or form mutations. */
    public static final String LOCAL_GLUE_EPOCH_PROPERTY = "turboism.warp-deform-edit.local-glue-epoch";

    /** {@code ThreadLocal<Boolean>} flag suppressing {@code localMeshEpoch} during incremental fast transforms. */
    public static final String FAST_MESH_TRANSFORM_THREAD_PROPERTY =
            "turboism.warp-deform-edit.fast-mesh-transform-thread";

    /** {@code MethodHandle} slot: {@code (Object source) -> void} recording mutated deformer sources. */
    public static final String DEFORMER_MUTATION_PROPERTY = "turboism.warp-deform-edit.deformer-mutation";

    /** {@code MethodHandle} slot: {@code (binding) -> List<Integer>} fast range key indices. */
    public static final String KEYFORM_INDICES_IN_RANGE_PROPERTY = "turboism.warp-deform-edit.key-indices-in-range";

    /** {@code MethodHandle} slot: {@code (gridSource, paramSet, searchTypeOrdinal) -> KeyformOnGrid}. */
    public static final String KEYFORM_FIND_PROPERTY = "turboism.warp-deform-edit.find-keyform";

    /** Sentinel object returned by {@link #KEYFORM_FIND_PROPERTY} to fall through to host code. */
    public static final String KEYFORM_UNHANDLED_PROPERTY = "turboism.warp-deform-edit.keyform-unhandled";

    private static final String SLOT_PREFIX = "edit subtree";
    private static final String ALREADY_INSTALLED_MESSAGE = "edit subtree bridge already installed";
    private static final String FALLBACK_FAILURE_MESSAGE = "keyform fallback invocation failed";
    private static final String STAT_ACTIVE = "active";
    private static final String STAT_FAST_MODEL_UPDATES = "fastModelUpdates";
    private static final String STAT_FALLBACK_MODEL_UPDATES = "fallbackModelUpdates";
    private static final String STAT_DIRTY_DEFORMERS = "dirtyDeformersProcessed";
    private static final String STAT_SKIPPED_DEFORMERS = "skippedDeformers";
    private static final String STAT_DIRTY_MESHES = "dirtyMeshesProcessed";
    private static final String STAT_SKIPPED_MESHES = "skippedMeshes";
    private static final String STAT_APPEARANCE_SKIPPED = "appearanceSkipped";
    private static final String STAT_FULL_ARRAY_HASHES = "fullArrayHashes";
    private static final String STAT_PARALLEL_DEFORMER_LEVELS = "parallelDeformerLevels";
    private static final String STAT_PARALLEL_MESH_BATCHES = "parallelMeshBatches";
    private static final String STAT_WARP_REINIT_REUSED = "warpReinitPosReused";
    private static final String STAT_ROT_SCRATCH_USED = "rotScratchReused";
    private static final String STAT_KEY_INDICES_FAST_CALLS = "keyIndicesInRangeFastCalls";
    private static final String STAT_FIND_KEYFORM_FAST_CALLS = "findKeyformFastCalls";
    private static final String STAT_TOPOLOGY_EPOCH_HITS = "topologyEpochHits";
    private static final String STAT_TOPOLOGY_FULL_VALIDATION_FALLBACKS = "topologyFullValidationFallbacks";
    private static final String STAT_DEFORMER_EPOCH_FAST_PATH_HITS = "deformerEpochFastPathHits";
    private static final String STAT_DEFORMER_FULL_SCAN_FALLBACKS = "deformerFullScanFallbacks";
    private static final String STAT_GLUE_EPOCH_FAST_PATH_HITS = "glueEpochFastPathHits";
    private static final String STAT_GLUE_FULL_SCAN_FALLBACKS = "glueFullScanFallbacks";
    private static final String STAT_FAILURES = "failures";
    private static final float ZERO_F = 0.0f;
    private static final float ONE_F = 1.0f;
    private static final int ROT_SCRATCH_SLOTS = 8;
    private static final int ROT_SCRATCH_COMPONENTS = 2;
    private static final int SEARCH_EXACT_ORDINAL = -1;
    private static final int SEARCH_EQUAL_ORDINAL = 0;
    private static final int SEARCH_LESS_OR_EQUAL_ORDINAL = 1;
    private static final int SEARCH_NEAREST_ORDINAL = 2;
    private static final int KEY_INDEX_MISS = -1;
    private static final int KEY_INDEX_FALLBACK = -2;
    private static final int MAX_REPEAT_WALK_FACTOR = 4;
    private static final int MAX_REPEAT_WALK_SLACK = 16;

    private static final String TABLE = "edit-subtree-keyform";
    private static final Object KEYFORM_UNHANDLED = new Object();
    private static final ThreadLocal<float[][]> ROT_SCRATCH =
            ThreadLocal.withInitial(() -> new float[ROT_SCRATCH_SLOTS][ROT_SCRATCH_COMPONENTS]);

    private static final WarpDeformBridgePreference PREFERENCE =
            new WarpDeformBridgePreference(ENABLE_PROPERTY, WarpDeformEditTarget.ENABLE_PROPERTY);

    private final Class<?> warpDeformerClass;
    private final EditSubtreeHandles subtreeHandles;
    private final KeyformOps keyformOps;
    private final EditSubtreeKeyformLookup keyformLookup;
    private final AtomicLong meshKeyformEpoch = new AtomicLong();
    private final AtomicLong gridMutationEpoch = new AtomicLong();
    private final AtomicLong localMeshEpoch = new AtomicLong();
    private final AtomicLong directLocalMeshEpoch = new AtomicLong();
    private final AtomicLong topologyMutationEpoch = new AtomicLong();
    private final AtomicLong localDeformerEpoch = new AtomicLong();
    private final AtomicLong localGlueEpoch = new AtomicLong();
    private final ThreadLocal<Boolean> fastMeshTransformThread = new ThreadLocal<>();
    private final SubtreeParallelExecutor parallelExecutor;
    private final EditSubtreeCoordinator editSubtreeCoordinator;
    private volatile BooleanSupplier topologyEpochGatingReady = () -> false;
    private volatile BooleanSupplier deformerEpochGatingReady = () -> false;
    private volatile BooleanSupplier glueEpochGatingReady = () -> false;

    private final WarpDeformBridgeLifecycle lifecycle;
    private boolean mutationVersionAcquired;

    private final LongAdder warpReinitPosReused = new LongAdder();
    private final LongAdder rotScratchReused = new LongAdder();
    private final LongAdder keyIndicesInRangeFastCalls = new LongAdder();
    private final LongAdder findKeyformFastCalls = new LongAdder();
    private final LongAdder failures = new LongAdder();

    /**
     * Updates the default enable state used when explicit system properties are unset.
     *
     * @param enabled whether enabled is enabled
     */
    public static void setConfiguredDefault(final boolean enabled) {
        PREFERENCE.setConfiguredDefault(enabled);
    }

    /**
     * Returns whether subtree acceleration is enabled by explicit property or configured default.
     *
     * @return {@code true} if enabled by preference succeeds
     */
    public static boolean enabledByPreference() {
        return PREFERENCE.isEnabled();
    }

    /**
     * Resolves reviewed host members on {@code loader} for standalone subtree bridge installation.
     *
     * @param loader admitted Cubism host class loader
     * @throws ReflectiveOperationException when any required host class or member is missing
     */
    public EditSubtreeBridge(final ClassLoader loader) throws ReflectiveOperationException {
        this(Objects.requireNonNull(loader, "loader"), EditSubtreeCompiledAccessors.resolveHandles(loader));
    }

    EditSubtreeBridge(final ClassLoader loader, final EditSubtreeHandles sharedHandles)
            throws ReflectiveOperationException {
        this(loader, sharedHandles, () -> false);
    }

    static EditSubtreeBridge create(
            final ClassLoader loader,
            final EditSubtreeHandles sharedHandles,
            final BooleanSupplier topologyEpochGatingReady,
            final BooleanSupplier deformerEpochGatingReady)
            throws ReflectiveOperationException {
        return create(loader, sharedHandles, topologyEpochGatingReady, deformerEpochGatingReady, () -> false);
    }

    static EditSubtreeBridge create(
            final ClassLoader loader,
            final EditSubtreeHandles sharedHandles,
            final BooleanSupplier topologyEpochGatingReady,
            final BooleanSupplier deformerEpochGatingReady,
            final BooleanSupplier glueEpochGatingReady)
            throws ReflectiveOperationException {
        final EditSubtreeBridge bridge = new EditSubtreeBridge(loader, sharedHandles, topologyEpochGatingReady);
        bridge.setDeformerEpochGatingReady(deformerEpochGatingReady);
        bridge.setGlueEpochGatingReady(glueEpochGatingReady);
        return bridge;
    }

    EditSubtreeBridge(
            final ClassLoader loader,
            final EditSubtreeHandles sharedHandles,
            final BooleanSupplier topologyEpochGatingReady)
            throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(sharedHandles, "sharedHandles");
        this.topologyEpochGatingReady = topologyEpochGatingReady == null ? () -> false : topologyEpochGatingReady;
        this.warpDeformerClass = HostTableHandleBinder.forLoader(TABLE, loader).loadClass("warpDeformer");
        final SubtreeParallelExecutor executor = new SubtreeParallelExecutor();
        try {
            this.subtreeHandles = sharedHandles;
            final KeyformOps compiledKeyform = EditSubtreeCompiledAccessors.tryCompileKeyform(loader);
            this.keyformOps =
                    compiledKeyform != null ? compiledKeyform : EditSubtreeFallbackKeyformOps.tryCreate(loader);
            this.keyformLookup = new EditSubtreeKeyformLookup(
                    this.keyformOps,
                    KEYFORM_UNHANDLED,
                    this::isOperational,
                    this.keyIndicesInRangeFastCalls,
                    this.findKeyformFastCalls,
                    this.failures);
            this.parallelExecutor = executor;
            this.editSubtreeCoordinator = new EditSubtreeCoordinator(
                    sharedHandles,
                    executor,
                    meshKeyformEpoch,
                    gridMutationEpoch,
                    localMeshEpoch,
                    directLocalMeshEpoch,
                    topologyMutationEpoch,
                    localDeformerEpoch,
                    localGlueEpoch,
                    fastMeshTransformThread,
                    this::isTopologyEpochGatingReady,
                    this::isDeformerEpochGatingReady,
                    this::isGlueEpochGatingReady);
            this.lifecycle = createLifecycle();
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            executor.close();
            if (failure instanceof ReflectiveOperationException reflective) {
                throw reflective;
            }
            throw new ReflectiveOperationException("Failed resolving edit subtree bridge", failure);
        }
    }

    EditSubtreeBridge(
            final Class<?> warpDeformerClass,
            final EditSubtreeHandles handles,
            final KeyformOps keyformOps,
            final SubtreeParallelExecutor parallelExecutor)
            throws ReflectiveOperationException {
        this.warpDeformerClass = warpDeformerClass;
        this.subtreeHandles = handles;
        this.keyformOps = keyformOps;
        this.keyformLookup = new EditSubtreeKeyformLookup(
                this.keyformOps,
                KEYFORM_UNHANDLED,
                this::isOperational,
                this.keyIndicesInRangeFastCalls,
                this.findKeyformFastCalls,
                this.failures);
        this.parallelExecutor = parallelExecutor;
        this.editSubtreeCoordinator = handles == null
                ? null
                : new EditSubtreeCoordinator(
                        handles,
                        parallelExecutor,
                        meshKeyformEpoch,
                        gridMutationEpoch,
                        localMeshEpoch,
                        directLocalMeshEpoch,
                        topologyMutationEpoch,
                        localDeformerEpoch,
                        localGlueEpoch,
                        fastMeshTransformThread,
                        this::isTopologyEpochGatingReady,
                        this::isDeformerEpochGatingReady,
                        this::isGlueEpochGatingReady);
        this.lifecycle = createLifecycle();
    }

    EditSubtreeBridge(final EditSubtreeCoordinator coordinator) throws ReflectiveOperationException {
        this.warpDeformerClass = null;
        this.subtreeHandles = null;
        this.keyformOps = null;
        this.keyformLookup = new EditSubtreeKeyformLookup(
                null,
                KEYFORM_UNHANDLED,
                this::isOperational,
                this.keyIndicesInRangeFastCalls,
                this.findKeyformFastCalls,
                this.failures);
        this.parallelExecutor = null;
        this.editSubtreeCoordinator = coordinator;
        this.lifecycle = createLifecycle();
    }

    /** Atomically publishes subtree callback slots into {@link System#getProperties()}. */
    public synchronized void install() {
        lifecycle.install();
    }

    @Override
    public synchronized void close() {
        lifecycle.close(this::clearCaches);
        if (parallelExecutor != null) {
            parallelExecutor.close();
        }
    }

    /**
     * Returns immutable telemetry counters for subtree deformation and keyform fast paths.
     *
     * @return the snapshot
     */
    public Map<String, Long> snapshot() {
        final Map<String, Long> counters = new LinkedHashMap<>();
        counters.put(STAT_ACTIVE, isOperational() ? 1L : 0L);
        appendSnapshot(counters);
        counters.put(STAT_FAILURES, failures.sum());
        return Map.copyOf(counters);
    }

    void appendSnapshot(final Map<String, Long> counters) {
        counters.put(
                STAT_FAST_MODEL_UPDATES,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.fastModelUpdates.sum());
        counters.put(
                STAT_FALLBACK_MODEL_UPDATES,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.fallbackModelUpdates.sum());
        counters.put(
                STAT_DIRTY_DEFORMERS,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.dirtyDeformersProcessed.sum());
        counters.put(
                STAT_SKIPPED_DEFORMERS,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.skippedDeformers.sum());
        counters.put(
                STAT_DIRTY_MESHES,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.dirtyMeshesProcessed.sum());
        counters.put(
                STAT_SKIPPED_MESHES, editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.skippedMeshes.sum());
        counters.put(
                STAT_APPEARANCE_SKIPPED,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.appearanceSkipped.sum());
        counters.put(
                STAT_FULL_ARRAY_HASHES,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.fullArrayHashes.sum());
        counters.put(
                STAT_PARALLEL_DEFORMER_LEVELS,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.parallelDeformerLevels.sum());
        counters.put(
                STAT_PARALLEL_MESH_BATCHES,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.parallelMeshBatches.sum());
        counters.put(STAT_WARP_REINIT_REUSED, warpReinitPosReused.sum());
        counters.put(STAT_ROT_SCRATCH_USED, rotScratchReused.sum());
        counters.put(STAT_KEY_INDICES_FAST_CALLS, keyIndicesInRangeFastCalls.sum());
        counters.put(STAT_FIND_KEYFORM_FAST_CALLS, findKeyformFastCalls.sum());
        counters.put(
                STAT_TOPOLOGY_EPOCH_HITS,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.topologyEpochHits.sum());
        counters.put(
                STAT_TOPOLOGY_FULL_VALIDATION_FALLBACKS,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.topologyFullValidationFallbacks.sum());
        counters.put(
                STAT_DEFORMER_EPOCH_FAST_PATH_HITS,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.deformerEpochFastPathHits.sum());
        counters.put(
                STAT_DEFORMER_FULL_SCAN_FALLBACKS,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.deformerFullScanFallbacks.sum());
        counters.put(
                STAT_GLUE_EPOCH_FAST_PATH_HITS,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.glueEpochFastPathHits.sum());
        counters.put(
                STAT_GLUE_FULL_SCAN_FALLBACKS,
                editSubtreeCoordinator == null ? 0L : editSubtreeCoordinator.glueFullScanFallbacks.sum());
    }

    void setTopologyEpochGatingReady(final boolean ready) {
        this.topologyEpochGatingReady = () -> ready;
    }

    void setTopologyEpochGatingReady(final BooleanSupplier ready) {
        this.topologyEpochGatingReady = ready == null ? () -> false : ready;
    }

    boolean isTopologyEpochGatingReady() {
        final BooleanSupplier supplier = this.topologyEpochGatingReady;
        return supplier != null && supplier.getAsBoolean();
    }

    AtomicLong topologyMutationEpoch() {
        return topologyMutationEpoch;
    }

    void setDeformerEpochGatingReady(final boolean ready) {
        this.deformerEpochGatingReady = () -> ready;
    }

    void setDeformerEpochGatingReady(final BooleanSupplier ready) {
        this.deformerEpochGatingReady = ready == null ? () -> false : ready;
    }

    boolean isDeformerEpochGatingReady() {
        final BooleanSupplier supplier = this.deformerEpochGatingReady;
        return supplier != null && supplier.getAsBoolean();
    }

    AtomicLong localDeformerEpoch() {
        return localDeformerEpoch;
    }

    void setGlueEpochGatingReady(final boolean ready) {
        this.glueEpochGatingReady = () -> ready;
    }

    void setGlueEpochGatingReady(final BooleanSupplier ready) {
        this.glueEpochGatingReady = ready == null ? () -> false : ready;
    }

    boolean isGlueEpochGatingReady() {
        final BooleanSupplier supplier = this.glueEpochGatingReady;
        return supplier != null && supplier.getAsBoolean();
    }

    AtomicLong localGlueEpoch() {
        return localGlueEpoch;
    }

    long failureCount() {
        return failures.sum();
    }

    Map<String, Object> slots() {
        return lifecycle.slots();
    }

    synchronized void activate() {
        lifecycle.activate();
    }

    synchronized void deactivate() {
        lifecycle.deactivate();
    }

    private WarpDeformBridgeLifecycle createLifecycle() throws ReflectiveOperationException {
        return new WarpDeformBridgeLifecycle(
                PREFERENCE,
                SLOT_PREFIX,
                ALREADY_INSTALLED_MESSAGE,
                buildSlotMap(),
                this::acquireMutationVersion,
                this::releaseMutationVersion);
    }

    private void acquireMutationVersion() {
        if (!mutationVersionAcquired) {
            ExternalMutationVersion.acquire();
            mutationVersionAcquired = true;
        }
    }

    private void releaseMutationVersion() {
        if (mutationVersionAcquired) {
            mutationVersionAcquired = false;
            ExternalMutationVersion.release();
        }
    }

    void clearCaches() {
        ROT_SCRATCH.remove();
        EditSubtreeKeyformLookup.clearThreadLocalScratch();
        if (editSubtreeCoordinator != null) {
            editSubtreeCoordinator.clearCaches();
        } else if (parallelExecutor != null) {
            parallelExecutor.clearCaches();
        }
    }

    EditModelTopologyCache latestCacheSnapshot() {
        return editSubtreeCoordinator == null ? null : editSubtreeCoordinator.latestCacheSnapshot();
    }

    void recordFullArrayHash() {
        if (editSubtreeCoordinator != null) {
            editSubtreeCoordinator.fullArrayHashes.increment();
        }
    }

    boolean hasKeyformOps() {
        return keyformOps != null;
    }

    boolean isOperational() {
        return lifecycle.isOperational();
    }

    private Map<String, Object> buildSlotMap() throws ReflectiveOperationException {
        final Map<String, Object> slots = new LinkedHashMap<>();
        slots.put(
                EDIT_SUBTREE_UPDATE_MODEL_PROPERTY,
                HostSlotRegistry.bindBridgeMethod(
                        this,
                        "tryFastCoreUpdate",
                        MethodType.methodType(
                                boolean.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class)));
        slots.put(
                EDIT_SUBTREE_END_MODEL_PROPERTY,
                HostSlotRegistry.bindBridgeMethod(
                        this,
                        "afterCoreUpdate",
                        MethodType.methodType(
                                void.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class)));
        slots.put(
                EDIT_SUBTREE_SKIP_MESH_APPEARANCE_PROPERTY,
                bindSelf("shouldSkipCleanArtMeshAppearance", boolean.class, Object.class, Object.class));
        slots.put(
                WARP_REINIT_POS_PROPERTY,
                bindSelf("reinitWarpPositions", float[].class, Object.class, Object.class, int.class));
        slots.put(ROT_SCRATCH_PROPERTY, bindSelf("rotationScratch", float[].class, int.class));
        slots.put(MESH_KEYFORM_EPOCH_PROPERTY, meshKeyformEpoch);
        slots.put(GRID_MUTATION_EPOCH_PROPERTY, gridMutationEpoch);
        slots.put(LOCAL_MESH_EPOCH_PROPERTY, localMeshEpoch);
        slots.put(DIRECT_LOCAL_MESH_EPOCH_PROPERTY, directLocalMeshEpoch);
        slots.put(TOPOLOGY_MUTATION_EPOCH_PROPERTY, topologyMutationEpoch);
        slots.put(LOCAL_DEFORMER_EPOCH_PROPERTY, localDeformerEpoch);
        slots.put(LOCAL_GLUE_EPOCH_PROPERTY, localGlueEpoch);
        slots.put(FAST_MESH_TRANSFORM_THREAD_PROPERTY, fastMeshTransformThread);
        slots.put(DEFORMER_MUTATION_PROPERTY, bindSelf("recordDeformerMutated", void.class, Object.class));
        slots.put(KEYFORM_UNHANDLED_PROPERTY, KEYFORM_UNHANDLED);
        slots.put(KEYFORM_INDICES_IN_RANGE_PROPERTY, bindSelf("fastKeyIndicesInRange", List.class, Object.class));
        slots.put(
                KEYFORM_FIND_PROPERTY,
                bindSelf("findKeyformFast", Object.class, Object.class, Object.class, int.class));
        return Map.copyOf(slots);
    }

    private MethodHandle bindSelf(final String name, final Class<?> ret, final Class<?>... params)
            throws ReflectiveOperationException {
        return HostSlotRegistry.bindBridgeMethod(this, name, MethodType.methodType(ret, params));
    }

    private boolean tryFastCoreUpdate(
            final Object updater,
            final Object model,
            final Object visibleMeshes,
            final Object updCtx,
            final Object viewCtx,
            final Object ctx5) {
        lifecycle.refreshPreferenceEnabled();
        if (!isOperational() || editSubtreeCoordinator == null) {
            return false;
        }
        return editSubtreeCoordinator.tryFastCoreUpdate(updater, model, visibleMeshes, updCtx, viewCtx, ctx5);
    }

    private void afterCoreUpdate(
            final Object updater,
            final Object model,
            final Object visibleMeshes,
            final Object updCtx,
            final Object viewCtx,
            final Object ctx5) {
        if (!isOperational() || editSubtreeCoordinator == null) {
            return;
        }
        editSubtreeCoordinator.afterNativeCoreUpdate(updater, model, visibleMeshes, updCtx, viewCtx, ctx5);
    }

    private boolean shouldSkipCleanArtMeshAppearance(final Object artMesh, final Object model) {
        if (!isOperational() || editSubtreeCoordinator == null) {
            return false;
        }
        return editSubtreeCoordinator.shouldSkipCleanArtMeshAppearance(artMesh, model);
    }

    private float[] reinitWarpPositions(final Object defaultPositionsObj, final Object deformerObj, final int length) {
        if (!isOperational()
                || subtreeHandles == null
                || warpDeformerClass == null
                || !(defaultPositionsObj instanceof float[] srcPos)
                || length != srcPos.length
                || !warpDeformerClass.isInstance(deformerObj)) {
            return null;
        }
        try {
            final Object interpForm = subtreeHandles.acc.deformerGetInterpolatedForm(deformerObj);
            if (interpForm == null) {
                return null;
            }
            final float[] existing = subtreeHandles.acc.warpFormGetPositions(interpForm);
            if (existing != null && existing != srcPos && existing.length == length) {
                System.arraycopy(srcPos, 0, existing, 0, length);
                warpReinitPosReused.increment();
                return existing;
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
        }
        return null;
    }

    private float[] rotationScratch(final int slotIndex) {
        if (!isOperational() || slotIndex < 0 || slotIndex >= ROT_SCRATCH_SLOTS) {
            return null;
        }
        rotScratchReused.increment();
        return ROT_SCRATCH.get()[slotIndex];
    }

    private void recordDeformerMutated(final Object source) {
        if (editSubtreeCoordinator != null) {
            editSubtreeCoordinator.recordDeformerSourceMutated(source);
        }
    }

    private List<Integer> fastKeyIndicesInRange(final Object binding) {
        return keyformLookup.fastKeyIndicesInRange(binding);
    }

    private Object findKeyformFast(final Object gridSource, final Object paramSet, final int searchTypeOrdinal) {
        return keyformLookup.findKeyformFast(gridSource, paramSet, searchTypeOrdinal);
    }
}
