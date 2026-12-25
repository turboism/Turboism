package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;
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
    private static final String PARAM_SOURCE_CLASS = "com.live2d.cubism.doc.model.param.CParameterSource";
    private static final String PARAM_SET_CLASS = "com.live2d.cubism.doc.model.param.CParameterSet";
    private static final String PARAM_CLASS = "com.live2d.cubism.doc.model.param.CParameter";
    private static final String PARAM_GUID_CLASS = "com.live2d.type.CParameterGuid";
    private static final String GET_LIST_DESCRIPTOR = "()Ljava/util/List;";
    private static final String BOOLEAN_DESCRIPTOR = "()Z";
    private static final String FLOAT_DESCRIPTOR = "()F";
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
    private static final int REPEAT_SCRATCH_INIT_CAP = 32;
    private static final int REPEAT_CANDIDATE_EXTRA = 2;
    private static final int MAX_REPEAT_WALK_FACTOR = 4;
    private static final int MAX_REPEAT_WALK_SLACK = 16;

    private static final Object KEYFORM_UNHANDLED = new Object();
    private static final ThreadLocal<KeyformScratch> KEYFORM_SCRATCH = ThreadLocal.withInitial(KeyformScratch::new);
    private static final ThreadLocal<float[][]> ROT_SCRATCH =
            ThreadLocal.withInitial(() -> new float[ROT_SCRATCH_SLOTS][ROT_SCRATCH_COMPONENTS]);

    private static final AtomicLong PREF_EPOCH = new AtomicLong();
    private static final CopyOnWriteArraySet<EditSubtreeBridge> LIVE_BRIDGES = new CopyOnWriteArraySet<>();
    private static volatile boolean configuredDefault = true;

    private final Class<?> warpDeformerClass;
    private final EditSubtreeHandles subtreeHandles;
    private final EditSubtreeCompiledAccessors.KeyformOps keyformOps;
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

    private volatile boolean preferenceEnabled;
    private volatile long lastObservedPrefEpoch = -1L;
    private final AtomicBoolean active = new AtomicBoolean();
    private final Map<String, Object> publishedSlots;
    private Properties installedProperties;
    private boolean mutationVersionAcquired;

    private final LongAdder warpReinitPosReused = new LongAdder();
    private final LongAdder rotScratchReused = new LongAdder();
    private final LongAdder keyIndicesInRangeFastCalls = new LongAdder();
    private final LongAdder findKeyformFastCalls = new LongAdder();
    private final LongAdder failures = new LongAdder();

    /** Updates the default enable state used when explicit system properties are unset. */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        PREF_EPOCH.incrementAndGet();
        for (final EditSubtreeBridge bridge : LIVE_BRIDGES) {
            bridge.isOperational();
        }
    }

    /** Returns whether subtree acceleration is enabled by explicit property or configured default. */
    public static boolean enabledByPreference() {
        final String own = System.getProperty(ENABLE_PROPERTY);
        if (own != null) {
            return Boolean.parseBoolean(own);
        }
        final String umbrella = System.getProperty(WarpDeformEditTarget.ENABLE_PROPERTY);
        if (umbrella != null) {
            return Boolean.parseBoolean(umbrella);
        }
        return configuredDefault;
    }

    /**
     * Resolves reviewed host members on {@code loader} for standalone subtree bridge installation.
     *
     * @param loader admitted Cubism host class loader
     * @throws ReflectiveOperationException when any required host class or member is missing
     */
    public EditSubtreeBridge(final ClassLoader loader) throws ReflectiveOperationException {
        this(Objects.requireNonNull(loader, "loader"), EditSubtreeHandles.resolve(loader));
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
        this.warpDeformerClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_DEFORMER_OWNER);
        final SubtreeParallelExecutor executor = new SubtreeParallelExecutor();
        try {
            this.subtreeHandles = sharedHandles;
            final EditSubtreeCompiledAccessors.KeyformOps compiledKeyform =
                    EditSubtreeCompiledAccessors.tryCompileKeyform(loader);
            this.keyformOps = compiledKeyform != null ? compiledKeyform : tryCreateFallbackKeyformOps(loader);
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
            refreshPreferenceEnabled();
            this.publishedSlots = buildSlotMap();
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
            final EditSubtreeCompiledAccessors.KeyformOps keyformOps,
            final SubtreeParallelExecutor parallelExecutor)
            throws ReflectiveOperationException {
        this.warpDeformerClass = warpDeformerClass;
        this.subtreeHandles = handles;
        this.keyformOps = keyformOps;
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
        refreshPreferenceEnabled();
        this.publishedSlots = buildSlotMap();
    }

    EditSubtreeBridge(final EditSubtreeCoordinator coordinator) throws ReflectiveOperationException {
        this.warpDeformerClass = null;
        this.subtreeHandles = null;
        this.keyformOps = null;
        this.parallelExecutor = null;
        this.editSubtreeCoordinator = coordinator;
        refreshPreferenceEnabled();
        this.publishedSlots = buildSlotMap();
    }

    /** Atomically publishes subtree callback slots into {@link System#getProperties()}. */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException(ALREADY_INSTALLED_MESSAGE);
        }
        installedProperties = WarpDeformSlotPublication.publish(publishedSlots, SLOT_PREFIX);
        boolean activated = false;
        try {
            activate();
            activated = true;
        } finally {
            if (!activated) {
                WarpDeformSlotPublication.withdraw(installedProperties, publishedSlots);
                installedProperties = null;
            }
        }
    }

    @Override
    public synchronized void close() {
        deactivate();
        WarpDeformSlotPublication.withdraw(installedProperties, publishedSlots);
        installedProperties = null;
        clearCaches();
        if (parallelExecutor != null) {
            parallelExecutor.close();
        }
    }

    /** Returns immutable telemetry counters for subtree deformation and keyform fast paths. */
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
        return publishedSlots;
    }

    synchronized void activate() {
        if (!mutationVersionAcquired) {
            ExternalMutationVersion.acquire();
            mutationVersionAcquired = true;
        }
        refreshPreferenceEnabled();
        active.set(true);
        LIVE_BRIDGES.add(this);
    }

    synchronized void deactivate() {
        LIVE_BRIDGES.remove(this);
        active.set(false);
        if (mutationVersionAcquired) {
            mutationVersionAcquired = false;
            ExternalMutationVersion.release();
        }
    }

    void clearCaches() {
        ROT_SCRATCH.remove();
        KEYFORM_SCRATCH.remove();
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
        if (lastObservedPrefEpoch != PREF_EPOCH.get()) {
            refreshPreferenceEnabled();
        }
        return active.get() && preferenceEnabled;
    }

    private void refreshPreferenceEnabled() {
        lastObservedPrefEpoch = PREF_EPOCH.get();
        preferenceEnabled = enabledByPreference();
    }

    private Map<String, Object> buildSlotMap() throws ReflectiveOperationException {
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        final Map<String, Object> slots = new LinkedHashMap<>();
        slots.put(
                EDIT_SUBTREE_UPDATE_MODEL_PROPERTY,
                lookup.bind(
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
                lookup.bind(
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
                lookup.bind(
                        this,
                        "shouldSkipCleanArtMeshAppearance",
                        MethodType.methodType(boolean.class, Object.class, Object.class)));
        slots.put(
                WARP_REINIT_POS_PROPERTY,
                lookup.bind(
                        this,
                        "reinitWarpPositions",
                        MethodType.methodType(float[].class, Object.class, Object.class, int.class)));
        slots.put(
                ROT_SCRATCH_PROPERTY,
                lookup.bind(this, "rotationScratch", MethodType.methodType(float[].class, int.class)));
        slots.put(MESH_KEYFORM_EPOCH_PROPERTY, meshKeyformEpoch);
        slots.put(GRID_MUTATION_EPOCH_PROPERTY, gridMutationEpoch);
        slots.put(LOCAL_MESH_EPOCH_PROPERTY, localMeshEpoch);
        slots.put(DIRECT_LOCAL_MESH_EPOCH_PROPERTY, directLocalMeshEpoch);
        slots.put(TOPOLOGY_MUTATION_EPOCH_PROPERTY, topologyMutationEpoch);
        slots.put(LOCAL_DEFORMER_EPOCH_PROPERTY, localDeformerEpoch);
        slots.put(LOCAL_GLUE_EPOCH_PROPERTY, localGlueEpoch);
        slots.put(FAST_MESH_TRANSFORM_THREAD_PROPERTY, fastMeshTransformThread);
        slots.put(
                DEFORMER_MUTATION_PROPERTY,
                lookup.bind(this, "recordDeformerMutated", MethodType.methodType(void.class, Object.class)));
        slots.put(KEYFORM_UNHANDLED_PROPERTY, KEYFORM_UNHANDLED);
        slots.put(
                KEYFORM_INDICES_IN_RANGE_PROPERTY,
                lookup.bind(this, "fastKeyIndicesInRange", MethodType.methodType(List.class, Object.class)));
        slots.put(
                KEYFORM_FIND_PROPERTY,
                lookup.bind(
                        this,
                        "findKeyformFast",
                        MethodType.methodType(Object.class, Object.class, Object.class, int.class)));
        return Map.copyOf(slots);
    }

    private boolean tryFastCoreUpdate(
            final Object updater,
            final Object model,
            final Object visibleMeshes,
            final Object updCtx,
            final Object viewCtx,
            final Object ctx5) {
        refreshPreferenceEnabled();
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
        if (!isOperational() || binding == null || keyformOps == null) {
            return null;
        }
        try {
            final List<?> keys = keyformOps.bindingGetKeys(binding);
            final Object paramSrc = keyformOps.bindingGetParameter(binding);
            if (keys == null || paramSrc == null) {
                return null;
            }
            keyIndicesInRangeFastCalls.increment();
            final int n = keys.size();
            final ArrayList<Integer> out = new ArrayList<>(n);
            final boolean repeat = keyformOps.paramSourceIsRepeat(paramSrc);
            if (!repeat) {
                for (int i = 0; i < n; i++) {
                    if (!(keys.get(i) instanceof Number)) {
                        return null;
                    }
                    out.add(Integer.valueOf(i));
                }
                return out;
            }
            final float min = keyformOps.paramSourceGetRangeMin(paramSrc);
            final float max = keyformOps.paramSourceGetRangeMax(paramSrc);
            for (int i = 0; i < n; i++) {
                if (!(keys.get(i) instanceof Number num)) {
                    return null;
                }
                final float v = num.floatValue();
                if (min <= v && v <= max) {
                    out.add(Integer.valueOf(i));
                }
            }
            return out;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return null;
        }
    }

    private Object findKeyformFast(final Object gridSource, final Object paramSet, final int searchTypeOrdinal) {
        if (!isOperational()
                || gridSource == null
                || paramSet == null
                || keyformOps == null
                || searchTypeOrdinal < SEARCH_EXACT_ORDINAL
                || searchTypeOrdinal > SEARCH_NEAREST_ORDINAL) {
            return KEYFORM_UNHANDLED;
        }
        try {
            final List<?> bindings = keyformOps.gridGetKeyformBindings(gridSource);
            final List<?> keyforms = keyformOps.gridGetKeyformsOnGrid(gridSource);
            if (bindings == null || keyforms == null) {
                return KEYFORM_UNHANDLED;
            }
            findKeyformFastCalls.increment();
            final int nBindings = bindings.size();
            int stride = 1;
            int flatIndex = 0;
            final KeyformScratch scratch = KEYFORM_SCRATCH.get();
            for (int j = 0; j < nBindings; j++) {
                final Object binding = bindings.get(j);
                if (binding == null) {
                    return KEYFORM_UNHANDLED;
                }
                final Object guid = keyformOps.bindingGetParameterGuid(binding);
                if (guid == null) {
                    return KEYFORM_UNHANDLED;
                }
                final Object param = keyformOps.paramSetGet(paramSet, guid);
                if (param == null) {
                    return null;
                }
                final List<?> keys = keyformOps.bindingGetKeys(binding);
                if (keys == null) {
                    return KEYFORM_UNHANDLED;
                }
                final float paramVal = keyformOps.paramGetValue(param);
                final int keyIdx = resolveKeyIndex(binding, keys, paramVal, searchTypeOrdinal, scratch);
                if (keyIdx == KEY_INDEX_FALLBACK) {
                    return KEYFORM_UNHANDLED;
                }
                if (keyIdx < 0) {
                    return null;
                }
                flatIndex += keyIdx * stride;
                stride *= keys.size();
            }
            if (flatIndex < 0 || flatIndex >= keyforms.size()) {
                return null;
            }
            return keyforms.get(flatIndex);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return KEYFORM_UNHANDLED;
        }
    }

    // Returns matched key index, KEY_INDEX_MISS for null result, or KEY_INDEX_FALLBACK to delegate to host code.
    private int resolveKeyIndex(
            final Object binding,
            final List<?> keys,
            final float paramVal,
            final int searchTypeOrdinal,
            final KeyformScratch scratch) {
        final int nKeys = keys.size();
        if (searchTypeOrdinal == SEARCH_EXACT_ORDINAL) {
            final int targetBits = Float.floatToIntBits(paramVal);
            for (int i = 0; i < nKeys; i++) {
                if (keys.get(i) instanceof Number num && Float.floatToIntBits(num.floatValue()) == targetBits) {
                    return i;
                }
            }
            return KEY_INDEX_MISS;
        }
        final Object paramSrc = keyformOps.bindingGetParameter(binding);
        if (paramSrc == null) {
            return KEY_INDEX_FALLBACK;
        }
        if (nKeys == 0) {
            // Host returns null on empty LESS_OR_EQUAL but throws IllegalStateException on EQUAL/NEAREST.
            return searchTypeOrdinal == SEARCH_LESS_OR_EQUAL_ORDINAL ? KEY_INDEX_MISS : KEY_INDEX_FALLBACK;
        }
        final float snapEps = keyformOps.paramSourceGetSnapEpsilon(paramSrc);
        if (Float.isNaN(paramVal) || Float.isNaN(snapEps)) {
            return KEY_INDEX_FALLBACK;
        }
        final boolean repeat = keyformOps.paramSourceIsRepeat(paramSrc);
        if (!repeat) {
            return resolveKeyIndexNonRepeat(keys, nKeys, paramVal, snapEps, searchTypeOrdinal);
        }
        final float rangeMin = keyformOps.paramSourceGetRangeMin(paramSrc);
        final float rangeMax = keyformOps.paramSourceGetRangeMax(paramSrc);
        final float rangeLen = rangeMax - rangeMin;
        if (Float.isNaN(rangeMin) || Float.isNaN(rangeMax) || !(rangeLen > ZERO_F)) {
            return KEY_INDEX_FALLBACK;
        }
        return resolveKeyIndexRepeat(
                keys, nKeys, paramVal, rangeMin, rangeMax, rangeLen, snapEps, searchTypeOrdinal, scratch);
    }

    private static int resolveKeyIndexNonRepeat(
            final List<?> keys,
            final int nKeys,
            final float paramVal,
            final float snapEps,
            final int searchTypeOrdinal) {
        if (searchTypeOrdinal == SEARCH_LESS_OR_EQUAL_ORDINAL) {
            final float limit = paramVal + snapEps;
            for (int i = nKeys - 1; i >= 0; i--) {
                if (!(keys.get(i) instanceof Number num)) {
                    return KEY_INDEX_FALLBACK;
                }
                final float kVal = num.floatValue();
                if (Float.isNaN(kVal)) {
                    return KEY_INDEX_FALLBACK;
                }
                if (kVal < limit) {
                    return i;
                }
            }
            return KEY_INDEX_MISS;
        }
        int bestIdx = KEY_INDEX_MISS;
        float bestDist = Float.POSITIVE_INFINITY;
        for (int i = 0; i < nKeys; i++) {
            if (!(keys.get(i) instanceof Number num)) {
                return KEY_INDEX_FALLBACK;
            }
            final float kVal = num.floatValue();
            if (Float.isNaN(kVal)) {
                return KEY_INDEX_FALLBACK;
            }
            final float dist = Math.abs(kVal - paramVal);
            if (bestIdx < 0 || Float.compare(bestDist, dist) > 0) {
                bestDist = dist;
                bestIdx = i;
            }
        }
        if (searchTypeOrdinal == SEARCH_EQUAL_ORDINAL && !(bestDist < snapEps)) {
            return KEY_INDEX_MISS;
        }
        return bestIdx;
    }

    private static int resolveKeyIndexRepeat(
            final List<?> keys,
            final int nKeys,
            final float paramVal,
            final float rangeMin,
            final float rangeMax,
            final float rangeLen,
            final float snapEps,
            final int searchTypeOrdinal,
            final KeyformScratch scratch) {
        scratch.ensureCapacity(nKeys);
        final float[] keyVals = scratch.keyVals;
        final int[] inRange = scratch.inRange;
        int rangeCount = 0;
        for (int i = 0; i < nKeys; i++) {
            if (!(keys.get(i) instanceof Number num)) {
                return KEY_INDEX_FALLBACK;
            }
            final float v = num.floatValue();
            if (Float.isNaN(v)) {
                return KEY_INDEX_FALLBACK;
            }
            keyVals[i] = v;
            if (rangeMin <= v && v <= rangeMax) {
                inRange[rangeCount++] = i;
            }
        }
        if (rangeCount == 0) {
            return KEY_INDEX_MISS;
        }
        final float ratio = (paramVal - rangeMin) / rangeLen;
        final int loopCount = ratio == ONE_F ? 0 : (int) (float) Math.floor((double) ratio);
        if (searchTypeOrdinal == SEARCH_LESS_OR_EQUAL_ORDINAL) {
            return findRepeatLessOrEqualIndex(keyVals, inRange, rangeCount, rangeLen, loopCount, paramVal, snapEps);
        }
        return findRepeatNearestIndex(
                scratch, keyVals, inRange, rangeCount, rangeLen, loopCount, paramVal, snapEps, searchTypeOrdinal);
    }

    private static int findRepeatLessOrEqualIndex(
            final float[] keyVals,
            final int[] inRange,
            final int rangeCount,
            final float rangeLen,
            final int loopCount,
            final float paramVal,
            final float snapEps) {
        final int vStart = inRange[rangeCount - 1] + loopCount * rangeCount;
        final float valStart = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, vStart);
        final float valStep = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, vStart + 1);
        int curV = valStep != valStart ? vStart + 1 : vStart;
        final float limit = paramVal + snapEps;
        final int maxSteps = rangeCount * MAX_REPEAT_WALK_FACTOR + MAX_REPEAT_WALK_SLACK;
        for (int step = 0; step < maxSteps; step++) {
            final float curVal = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, curV);
            if (curVal < limit) {
                return repeatActualIdx(inRange, rangeCount, curV);
            }
            curV--;
        }
        return KEY_INDEX_FALLBACK;
    }

    private static int findRepeatNearestIndex(
            final KeyformScratch scratch,
            final float[] keyVals,
            final int[] inRange,
            final int rangeCount,
            final float rangeLen,
            final int loopCount,
            final float paramVal,
            final float snapEps,
            final int searchTypeOrdinal) {
        final int[] candV = scratch.candV;
        final float[] candVals = scratch.candVals;
        for (int i = 0; i < rangeCount; i++) {
            final int v = inRange[i] + loopCount * rangeCount;
            candV[i] = v;
            candVals[i] = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, v);
        }
        int candCount = rangeCount;
        final int prevV = candV[0] - 1;
        final float prevVal = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, prevV);
        if (!containsFloat(candVals, candCount, prevVal)) {
            candV[candCount] = prevV;
            candVals[candCount++] = prevVal;
        }
        final int nextV = candV[rangeCount - 1] + 1;
        final float nextVal = repeatVirtualVal(keyVals, inRange, rangeCount, rangeLen, nextV);
        if (!containsFloat(candVals, candCount, nextVal)) {
            candV[candCount] = nextV;
            candVals[candCount++] = nextVal;
        }
        int bestV = candV[0];
        float bestDist = Math.abs(candVals[0] - paramVal);
        final boolean ascending = loopCount >= 0;
        for (int k = 1; k < candCount; k++) {
            final int cv = candV[k];
            final float dist = Math.abs(candVals[k] - paramVal);
            final int cmp = Float.compare(dist, bestDist);
            if (cmp < 0 || (cmp == 0 && (ascending ? cv < bestV : cv > bestV))) {
                bestDist = dist;
                bestV = cv;
            }
        }
        if (searchTypeOrdinal == SEARCH_EQUAL_ORDINAL && !(bestDist < snapEps)) {
            return KEY_INDEX_MISS;
        }
        return repeatActualIdx(inRange, rangeCount, bestV);
    }

    private static float repeatVirtualVal(
            final float[] keyVals, final int[] inRange, final int rangeCount, final float rangeLen, final int v) {
        final int actualIdx = repeatActualIdx(inRange, rangeCount, v);
        final int wrapLoop = (int) (float) Math.floor((double) ((float) v / (float) rangeCount));
        return keyVals[actualIdx] + (float) wrapLoop * rangeLen;
    }

    private static int repeatActualIdx(final int[] inRange, final int rangeCount, final int virtualIdx) {
        int mod = virtualIdx % rangeCount;
        if (mod < 0) {
            mod += rangeCount;
        }
        return inRange[mod];
    }

    private static boolean containsFloat(final float[] values, final int count, final float target) {
        for (int i = 0; i < count; i++) {
            if (values[i] == target) {
                return true;
            }
        }
        return false;
    }

    private static final class KeyformScratch {
        private float[] keyVals = new float[REPEAT_SCRATCH_INIT_CAP];
        private int[] inRange = new int[REPEAT_SCRATCH_INIT_CAP];
        private int[] candV = new int[REPEAT_SCRATCH_INIT_CAP + REPEAT_CANDIDATE_EXTRA];
        private float[] candVals = new float[REPEAT_SCRATCH_INIT_CAP + REPEAT_CANDIDATE_EXTRA];

        private void ensureCapacity(final int needed) {
            if (keyVals.length < needed) {
                keyVals = new float[needed];
                inRange = new int[needed];
                candV = new int[needed + REPEAT_CANDIDATE_EXTRA];
                candVals = new float[needed + REPEAT_CANDIDATE_EXTRA];
            }
        }
    }

    private static EditSubtreeCompiledAccessors.KeyformOps tryCreateFallbackKeyformOps(final ClassLoader loader) {
        try {
            final Class<?> gridClass =
                    Class.forName(WarpDeformEditTarget.KEYFORM_GRID_SOURCE_OWNER.replace('/', '.'), false, loader);
            final Class<?> bindingClass =
                    Class.forName(WarpDeformEditTarget.KEYFORM_BINDING_SOURCE_OWNER.replace('/', '.'), false, loader);
            final Class<?> paramSrcClass = Class.forName(PARAM_SOURCE_CLASS, false, loader);
            final Class<?> paramSetClass = Class.forName(PARAM_SET_CLASS, false, loader);
            final Class<?> paramClass = Class.forName(PARAM_CLASS, false, loader);
            final Class<?> paramGuidClass = Class.forName(PARAM_GUID_CLASS, false, loader);
            final MethodType objUnary = MethodType.methodType(Object.class, Object.class);
            final MethodType boolUnary = MethodType.methodType(boolean.class, Object.class);
            final MethodType floatUnary = MethodType.methodType(float.class, Object.class);
            final MethodType objBinary = MethodType.methodType(Object.class, Object.class, Object.class);
            final MethodHandle gridBindings =
                    HostHandles.virtual(gridClass, "getKeyformBindings", GET_LIST_DESCRIPTOR, objUnary);
            final MethodHandle gridKeyforms =
                    HostHandles.virtual(gridClass, "getKeyformsOnGrid", GET_LIST_DESCRIPTOR, objUnary);
            final MethodHandle bindGuid = HostHandles.virtual(
                    bindingClass,
                    "getParameterGuid",
                    "()L" + paramGuidClass.getName().replace('.', '/') + ";",
                    objUnary);
            final MethodHandle bindParam = HostHandles.virtual(
                    bindingClass,
                    "getParameter",
                    "()L" + paramSrcClass.getName().replace('.', '/') + ";",
                    objUnary);
            final MethodHandle bindKeys = HostHandles.virtual(bindingClass, "getKeys", GET_LIST_DESCRIPTOR, objUnary);
            final MethodHandle srcRepeat =
                    HostHandles.virtual(paramSrcClass, "isRepeat", BOOLEAN_DESCRIPTOR, boolUnary);
            final MethodHandle srcMin = HostHandles.virtual(paramSrcClass, "getRangeMin", FLOAT_DESCRIPTOR, floatUnary);
            final MethodHandle srcMax = HostHandles.virtual(paramSrcClass, "getRangeMax", FLOAT_DESCRIPTOR, floatUnary);
            final MethodHandle srcSnap =
                    HostHandles.virtual(paramSrcClass, "getSnapEpsilon", FLOAT_DESCRIPTOR, floatUnary);
            final MethodHandle setGet = HostHandles.virtual(
                    paramSetClass,
                    "get",
                    "(L" + paramGuidClass.getName().replace('.', '/') + ";)L"
                            + paramClass.getName().replace('.', '/') + ";",
                    objBinary);
            final MethodHandle paramVal = HostHandles.virtual(paramClass, "getValue", FLOAT_DESCRIPTOR, floatUnary);
            return new FallbackKeyformOps(
                    gridBindings,
                    gridKeyforms,
                    bindGuid,
                    bindParam,
                    bindKeys,
                    srcRepeat,
                    srcMin,
                    srcMax,
                    srcSnap,
                    setGet,
                    paramVal);
        } catch (final Throwable unavailable) {
            FatalErrors.rethrowIfFatal(unavailable);
            return null;
        }
    }

    private static final class FallbackKeyformOps implements EditSubtreeCompiledAccessors.KeyformOps {
        private final MethodHandle gridBindings;
        private final MethodHandle gridKeyforms;
        private final MethodHandle bindGuid;
        private final MethodHandle bindParam;
        private final MethodHandle bindKeys;
        private final MethodHandle srcRepeat;
        private final MethodHandle srcMin;
        private final MethodHandle srcMax;
        private final MethodHandle srcSnap;
        private final MethodHandle setGet;
        private final MethodHandle paramVal;

        private FallbackKeyformOps(
                final MethodHandle gridBindings,
                final MethodHandle gridKeyforms,
                final MethodHandle bindGuid,
                final MethodHandle bindParam,
                final MethodHandle bindKeys,
                final MethodHandle srcRepeat,
                final MethodHandle srcMin,
                final MethodHandle srcMax,
                final MethodHandle srcSnap,
                final MethodHandle setGet,
                final MethodHandle paramVal) {
            this.gridBindings = gridBindings;
            this.gridKeyforms = gridKeyforms;
            this.bindGuid = bindGuid;
            this.bindParam = bindParam;
            this.bindKeys = bindKeys;
            this.srcRepeat = srcRepeat;
            this.srcMin = srcMin;
            this.srcMax = srcMax;
            this.srcSnap = srcSnap;
            this.setGet = setGet;
            this.paramVal = paramVal;
        }

        @Override
        public List<?> gridGetKeyformBindings(final Object grid) {
            try {
                return (List<?>) (Object) gridBindings.invokeExact(grid);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public List<?> gridGetKeyformsOnGrid(final Object grid) {
            try {
                return (List<?>) (Object) gridKeyforms.invokeExact(grid);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public Object bindingGetParameterGuid(final Object binding) {
            try {
                return (Object) bindGuid.invokeExact(binding);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public Object bindingGetParameter(final Object binding) {
            try {
                return (Object) bindParam.invokeExact(binding);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public List<?> bindingGetKeys(final Object binding) {
            try {
                return (List<?>) (Object) bindKeys.invokeExact(binding);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public boolean paramSourceIsRepeat(final Object paramSource) {
            try {
                return (boolean) srcRepeat.invokeExact(paramSource);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public float paramSourceGetRangeMin(final Object paramSource) {
            try {
                return (float) srcMin.invokeExact(paramSource);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public float paramSourceGetRangeMax(final Object paramSource) {
            try {
                return (float) srcMax.invokeExact(paramSource);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public float paramSourceGetSnapEpsilon(final Object paramSource) {
            try {
                return (float) srcSnap.invokeExact(paramSource);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public Object paramSetGet(final Object paramSet, final Object paramGuid) {
            try {
                return (Object) setGet.invokeExact(paramSet, paramGuid);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        @Override
        public float paramGetValue(final Object param) {
            try {
                return (float) paramVal.invokeExact(param);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw fail(failure);
            }
        }

        private static RuntimeException fail(final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (failure instanceof RuntimeException runtime) {
                return runtime;
            }
            return new IllegalStateException(FALLBACK_FAILURE_MESSAGE, failure);
        }
    }
}
