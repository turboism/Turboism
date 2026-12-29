package dev.turboism.adapter.cubism.optimization.renderpass;

import dev.turboism.adapter.cubism.optimization.OptimizationRenderHostNames;
import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Pure event-driven runtime cache for render-pass flat active renderer snapshots, reentrant
 * traversal stacks (Cubism 5.0–5.2), and versioned sort-prep reuse.
 *
 * <p>All invalidations are driven exclusively by bytecode mutation hooks incrementing either a
 * per-root topology epoch ({@link #invalidateEntity(Object)}, {@link #invalidateRoot(Object)}),
 * the global fallback {@link #topologyEpoch()} for detached entities, or {@link #drawOrderEpoch()};
 * no timers or polling loops are used. Both flat-cache reuse and sort-key reuse remain fail-closed
 * unless {@code invalidationHooksActive} is enabled and the corresponding runtime degrade switches
 * allow them.</p>
 */
public final class RenderPassRuntimeCache {

    /** Runtime degrade switch for the flat active renderer cache (enabled unless {@code false}). */
    public static final String FLAT_CACHE_ENABLE_PROPERTY = "turboism.optimization.renderPassFlatCache";

    /**
     * Opt-in runtime switch for sort-prep reuse (disabled by default — fail-closed unless
     * explicitly set to {@code true} because sorting Z depends on per-frame mesh positions and
     * {@code GTransform} matrices).
     */
    public static final String SORT_KEY_REUSE_ENABLE_PROPERTY = "turboism.optimization.renderPassSortKeyReuse";

    private static final int FLAG_SLOTS = 4;
    private static final int FLAG_MASK = FLAG_SLOTS - 1;
    private static final int STACK_POOL_DEPTH = 4;
    private static final int STACK_INITIAL_CAPACITY = 64;
    private static final int STACK_OVERFLOW_CAPACITY = 32;
    private static final int MATRIX_FLOATS = 16;
    private static final int CAMERA_MATRIX_INTS = MATRIX_FLOATS * 2;
    private static final int MAX_PARENT_DEPTH = 512;

    private static final long GLOBAL_EPOCH_MASK = 0x7FFF_FFFFL;
    private static final long ROOT_EPOCH_MASK = 0xFFFF_FFFFL;

    @SuppressWarnings("unchecked")
    private static final WeakReference<Object>[] EMPTY_RENDERER_REFS =
            (WeakReference<Object>[]) new WeakReference<?>[0];

    private static final String ENTITY_CLASS = "com.live2d.graphics3d.entity.GEntity";
    private static final String GET_PARENT_ENTITY_METHOD = "getParentEntity";
    private static final String CAMERA_CLASS = "com.live2d.graphics3d.GCamera";
    private static final String MATRIX_CLASS = "com.live2d.graphics3d.type.GMatrix44";
    private static final String GET_PROJECTION_MATRIX_METHOD = "getProjectionMatrix";
    private static final String GET_WORLD_TO_CAMERA_MATRIX_METHOD = "getWorldToCameraMatrix";

    private static final List<String> KNOWN_RENDERER_CLASS_NAMES = List.of(
            "com.live2d.graphics3d.component.GMeshRenderer",
            "com.live2d.graphics3d.component.GLineRenderer",
            "com.live2d.graphics3d.component.GPointRenderer",
            "com.live2d.graphics3d.component.GGroupRenderer",
            OptimizationRenderHostNames.aliasRendererClassDefault());

    private final AtomicLong topologyEpoch = new AtomicLong(1L);
    private final AtomicLong drawOrderEpoch = new AtomicLong(1L);
    private final AtomicLong snapshotVersionSequence = new AtomicLong(0L);

    private final AtomicLong cacheHits = new AtomicLong();
    private final AtomicLong cacheMisses = new AtomicLong();
    private final AtomicLong sortPrepSkips = new AtomicLong();
    private final AtomicLong sortPrepRuns = new AtomicLong();
    private final AtomicLong stackPoolReuses = new AtomicLong();

    private final WeakIdentityMap<Object, RootCacheEntry> flatCache = new WeakIdentityMap<>();
    private final ThreadLocal<StackPool> stackPools = ThreadLocal.withInitial(StackPool::new);
    private final ThreadLocal<Object> suppressedRendererEntity = new ThreadLocal<>();

    private final Set<Class<?>> knownRendererClasses;
    private final boolean hasHostLoader;
    private final MethodHandle getParentEntityHandle;
    private final MethodHandle getProjectionMatrixHandle;
    private final MethodHandle getWorldToCameraMatrixHandle;
    private final MethodHandle getMatrixValuesHandle;

    private final Object sortLock = new Object();
    private boolean lastSortValid;
    private long lastSortSnapshotVersion;
    private long lastSortDrawOrderEpoch;
    private boolean lastSortCameraWasNull;
    private final int[] lastSortCameraBits = new int[CAMERA_MATRIX_INTS];
    private final int[] scratchCameraBits = new int[CAMERA_MATRIX_INTS];

    private boolean pendingSortEligible;
    private long pendingSortSnapshotVersion;
    private long pendingSortDrawOrderEpoch;
    private boolean pendingSortCameraWasNull;
    private final int[] pendingSortCameraBits = new int[CAMERA_MATRIX_INTS];

    private volatile boolean invalidationHooksActive;
    private volatile boolean flatCacheEnabled;
    private volatile boolean sortKeyReuseEnabled;
    private final AtomicBoolean sortKeyReuseActive = new AtomicBoolean(false);

    /**
     * Creates a runtime cache bound to an optional host class loader.
     *
     * @param hostLoader admitted host class loader, or {@code null} when camera/renderer handles are unavailable
     * @param matrixValuesMethod externalized {@code GMatrix44} float-array getter name
     * @param invalidationHooksActive whether all scene-graph and draw-order invalidation hooks are verified mounted
     */
    public RenderPassRuntimeCache(
            final ClassLoader hostLoader, final String matrixValuesMethod, final boolean invalidationHooksActive) {
        this.invalidationHooksActive = invalidationHooksActive;
        this.hasHostLoader = hostLoader != null;
        this.knownRendererClasses = resolveKnownRendererClasses(hostLoader);
        this.getParentEntityHandle = bindParentEntityHandle(hostLoader);
        final CameraHandles handles = bindCameraHandles(hostLoader, matrixValuesMethod);
        this.getProjectionMatrixHandle = handles.projectionMatrix();
        this.getWorldToCameraMatrixHandle = handles.worldToCameraMatrix();
        this.getMatrixValuesHandle = handles.matrixValues();
        refreshConfig();
    }

    /**
     * Refreshes cached runtime switch flags from system properties so hot paths avoid per-pass
     * {@link System#getProperty(String)} lookups.
     */
    public void refreshConfig() {
        final boolean flatEnabled = !"false".equalsIgnoreCase(System.getProperty(FLAT_CACHE_ENABLE_PROPERTY, "true"));
        final boolean sortEnabled =
                "true".equalsIgnoreCase(System.getProperty(SORT_KEY_REUSE_ENABLE_PROPERTY, "false"));
        this.flatCacheEnabled = flatEnabled;
        this.sortKeyReuseEnabled = sortEnabled;
        this.sortKeyReuseActive.set(invalidationHooksActive && sortEnabled);
        if (!flatEnabled) {
            flatCache.clear();
        }
        if (!sortEnabled) {
            synchronized (sortLock) {
                lastSortValid = false;
                pendingSortEligible = false;
            }
        }
    }

    /**
     * Returns the atomic global fallback topology/enabled-state epoch counter used for detached
     * entities whose root cannot be resolved.
     *
     * @return monotonic global fallback scene topology epoch counter
     */
    public AtomicLong topologyEpoch() {
        return topologyEpoch;
    }

    /**
     * Returns the current per-root topology epoch for {@code rootEntity}, or {@code 0L} if no entry
     * is currently tracked in the flat cache.
     *
     * @param rootEntity scene root {@code GEntity}
     * @return current per-root topology epoch, or {@code 0L} when untracked
     */
    public long rootTopologyEpoch(final Object rootEntity) {
        if (rootEntity == null) {
            return 0L;
        }
        final RootCacheEntry entry = flatCache.get(rootEntity);
        return entry != null ? entry.rootTopologyEpoch.get() : 0L;
    }

    /**
     * Returns the atomic flag reflecting whether sort-key reuse is currently active, allowing
     * woven render-pass bytecode to skip sort-prep handle consults and locking in a single volatile
     * read when disabled.
     *
     * @return live sort-key reuse active flag
     */
    public AtomicBoolean sortKeyReuseActiveFlag() {
        return sortKeyReuseActive;
    }

    /**
     * Returns the atomic draw-order/sorting-layer epoch counter incremented by draw-order mutation hooks.
     *
     * @return monotonic draw-order epoch counter
     */
    public AtomicLong drawOrderEpoch() {
        return drawOrderEpoch;
    }

    /**
     * Marks whether all required scene-graph invalidation hooks are mounted and active.
     *
     * @param active {@code true} when all invalidation hooks are proven and active
     */
    public void setInvalidationHooksActive(final boolean active) {
        this.invalidationHooksActive = active;
        this.sortKeyReuseActive.set(active && sortKeyReuseEnabled);
        if (!active) {
            clearCaches();
        }
    }

    /**
     * Returns whether scene-graph invalidation hooks are active.
     *
     * @return {@code true} when invalidation hooks are active
     */
    public boolean invalidationHooksActive() {
        return invalidationHooksActive;
    }

    /** Clears all cached flat snapshots and sort state (used on close or degradation). */
    public void clearCaches() {
        flatCache.clear();
        synchronized (sortLock) {
            lastSortValid = false;
            pendingSortEligible = false;
        }
    }

    /**
     * Evicts any cached flat renderer snapshots for {@code rootEntity} (for example when a model
     * root or {@code GEntity} is disposed or unloaded).
     *
     * @param rootEntity disposed or unloaded root {@code GEntity}
     */
    public void evict(final Object rootEntity) {
        if (rootEntity != null) {
            final RootCacheEntry removed = flatCache.remove(rootEntity);
            if (removed != null) {
                removed.rootTopologyEpoch.incrementAndGet();
            }
        }
    }

    /**
     * Invalidates only the cached snapshots belonging to {@code rootEntity}. When {@code rootEntity}
     * is {@code null} (detached/unresolvable), falls back to bumping the global {@link #topologyEpoch()}.
     *
     * @param rootEntity resolved top-level root {@code GEntity}, or {@code null} for global fallback
     */
    public void invalidateRoot(final Object rootEntity) {
        if (rootEntity == null) {
            topologyEpoch.incrementAndGet();
            return;
        }
        final RootCacheEntry entry = flatCache.get(rootEntity);
        if (entry != null) {
            entry.rootTopologyEpoch.incrementAndGet();
        }
    }

    /**
     * Walks the host parent chain from {@code entity} to its top-level root {@code GEntity} and
     * invalidates only that root's topology epoch (falling back to global {@link #topologyEpoch()}
     * if {@code entity} is {@code null} or parent traversal fails).
     *
     * @param entity mutated {@code GEntity}
     */
    public void invalidateEntity(final Object entity) {
        if (entity == null) {
            topologyEpoch.incrementAndGet();
            return;
        }
        invalidateRoot(resolveRoot(entity));
    }

    /**
     * Handles {@code Entities.internal_setParent$core} reparenting by invalidating both the
     * previous parent's root and the new parent's root (as well as {@code ownerEntity} if it was
     * previously cached as a standalone root).
     *
     * @param oldParent previous parent {@code GEntity}, or {@code null}
     * @param newParent new parent {@code GEntity}, or {@code null}
     * @param ownerEntity the {@code GEntity} whose parent changed
     */
    public void invalidateParentChange(final Object oldParent, final Object newParent, final Object ownerEntity) {
        final Object oldRoot = oldParent != null ? resolveRoot(oldParent) : null;
        final Object newRoot = newParent != null ? resolveRoot(newParent) : null;
        if (oldParent != null) {
            invalidateRoot(oldRoot);
        }
        if (newParent != null && (oldParent == null || newRoot != oldRoot)) {
            invalidateRoot(newRoot);
        }
        if (ownerEntity != null && ownerEntity != oldRoot && ownerEntity != newRoot) {
            final RootCacheEntry ownEntry = flatCache.get(ownerEntity);
            if (ownEntry != null) {
                ownEntry.rootTopologyEpoch.incrementAndGet();
            }
        }
    }

    /**
     * Handles {@code GEntity.dispose()} by evicting {@code entity}, invalidating its pre-dispose
     * parent root when attached, and skipping repeat invalidation when already disposed/untracked.
     *
     * @param entity disposed {@code GEntity}
     * @param wasEnabled whether {@code entity.getEnabled()} was {@code true} before disposal
     * @param oldParent {@code entity.getParentEntity()} captured before disposal, or {@code null}
     */
    public void invalidateDispose(final Object entity, final boolean wasEnabled, final Object oldParent) {
        final RootCacheEntry evicted = entity != null ? flatCache.remove(entity) : null;
        if (evicted != null) {
            evicted.rootTopologyEpoch.incrementAndGet();
        }
        if (oldParent != null) {
            invalidateEntity(oldParent);
        } else if (evicted == null && !wasEnabled) {
            // Repeat dispose() on an already-disabled, detached, untracked entity is a no-op.
            return;
        }
    }

    /**
     * Begins suppressing nested {@code GEntity.internal_setRendererChanged()} invalidations on the
     * current thread during a no-op {@code GEntity.setRenderer(sameRenderer)} call.
     *
     * @param entity target {@code GEntity}
     * @return previous suppressed entity on this thread (to pass to {@link #endNoOpRendererGuard})
     */
    public Object beginNoOpRendererGuard(final Object entity) {
        final Object previous = suppressedRendererEntity.get();
        suppressedRendererEntity.set(entity);
        return previous;
    }

    /**
     * Restores the prior thread-local renderer-guard state after a no-op {@code setRenderer} call.
     *
     * @param previous value returned by {@link #beginNoOpRendererGuard(Object)}
     */
    public void endNoOpRendererGuard(final Object previous) {
        if (previous == null) {
            suppressedRendererEntity.remove();
        } else {
            suppressedRendererEntity.set(previous);
        }
    }

    /**
     * Handles {@code GEntity.internal_setRendererChanged()}, skipping invalidation when suppressed
     * by an active no-op {@code GEntity.setRenderer(sameRenderer)} guard on the current thread.
     *
     * @param entity mutated {@code GEntity}
     */
    public void invalidateRendererChanged(final Object entity) {
        if (entity != null && suppressedRendererEntity.get() == entity) {
            return;
        }
        invalidateEntity(entity);
    }

    /** Returns the number of live root entries currently tracked in the flat cache (for tests). */
    int flatCacheSize() {
        return flatCache.size();
    }

    /** Returns whether the given root and flags slot currently holds a non-null snapshot (for tests). */
    boolean hasSnapshotInSlot(final Object rootEntity, final int flags) {
        if (rootEntity == null) {
            return false;
        }
        final RootCacheEntry entry = flatCache.get(rootEntity);
        return entry != null && entry.slots.get(flags & FLAG_MASK) != null;
    }

    /**
     * Attempts to populate {@code outList} from the flat active renderer cache.
     *
     * @param rootEntity root {@code GEntity} for the render pass
     * @param flags traversal flags bitmask (bit 0 = singleEntity, bit 1 = export53)
     * @param outList destination renderer list (expected empty {@code ArrayList}/{@code CArrayList})
     * @return positive {@code snapshotVersion} on cache hit, negative packed epoch token on miss,
     *         or {@code 0L} when flat caching is inactive/unavailable
     */
    public long tryFillFromCache(final Object rootEntity, final int flags, final ArrayList<Object> outList) {
        if (!isFlatCacheEnabled() || rootEntity == null || outList == null) {
            return 0L;
        }
        final long currentGlobal = topologyEpoch.get();
        final RootCacheEntry entry = flatCache.getOrCompute(rootEntity, RootCacheEntry::new);
        final long currentRoot = entry.rootTopologyEpoch.get();
        final int slot = flags & FLAG_MASK;
        final Snapshot snap = entry.slots.get(slot);
        if (snap != null) {
            if (snap.globalTopologyEpoch() == currentGlobal && snap.rootTopologyEpoch() == currentRoot) {
                final WeakReference<Object>[] rendererRefs = snap.rendererRefs();
                final int len = rendererRefs.length;
                if (len == 0) {
                    cacheHits.incrementAndGet();
                    return snap.snapshotVersion();
                }
                final int initialSize = outList.size();
                outList.ensureCapacity(initialSize + len);
                boolean allAlive = true;
                for (int i = 0; i < len; i++) {
                    final Object renderer = rendererRefs[i].get();
                    if (renderer == null) {
                        allAlive = false;
                        break;
                    }
                    outList.add(renderer);
                }
                if (allAlive) {
                    cacheHits.incrementAndGet();
                    return snap.snapshotVersion();
                }
                for (int j = outList.size() - 1; j >= initialSize; j--) {
                    outList.remove(j);
                }
                entry.slots.compareAndSet(slot, snap, null);
            } else {
                entry.slots.compareAndSet(slot, snap, null);
            }
        }
        cacheMisses.incrementAndGet();
        return -packEpochs(currentGlobal, currentRoot);
    }

    /**
     * Stores a freshly traversed flat active renderer list into the cache if neither the global
     * fallback epoch nor the target root's topology epoch changed since traversal started.
     *
     * @param rootEntity root {@code GEntity} for the render pass
     * @param flags traversal flags bitmask
     * @param capturedEpoch packed epoch token captured before traversal
     * @param outList populated renderer list from traversal
     * @return positive {@code snapshotVersion} when stored, or {@code 0L} when skipped/raced
     */
    public long storeSnapshot(
            final Object rootEntity, final int flags, final long capturedEpoch, final Object outList) {
        if (!isFlatCacheEnabled() || rootEntity == null || capturedEpoch <= 0L || !(outList instanceof List<?> list)) {
            return 0L;
        }
        final RootCacheEntry entry = flatCache.get(rootEntity);
        if (entry == null) {
            return 0L;
        }
        final long currentGlobal = topologyEpoch.get();
        final long currentRoot = entry.rootTopologyEpoch.get();
        if (packEpochs(currentGlobal, currentRoot) != capturedEpoch) {
            return 0L;
        }
        final int len = list.size();
        final WeakReference<Object>[] rendererRefs;
        if (len == 0) {
            rendererRefs = EMPTY_RENDERER_REFS;
        } else {
            @SuppressWarnings("unchecked")
            final WeakReference<Object>[] refs = (WeakReference<Object>[]) new WeakReference<?>[len];
            for (int i = 0; i < len; i++) {
                final Object renderer = list.get(i);
                if (renderer == null) {
                    return 0L;
                }
                refs[i] = new WeakReference<>(renderer);
            }
            rendererRefs = refs;
        }
        if (packEpochs(topologyEpoch.get(), entry.rootTopologyEpoch.get()) != capturedEpoch
                || flatCache.get(rootEntity) != entry) {
            return 0L;
        }
        final long version = snapshotVersionSequence.incrementAndGet();
        entry.slots.set(flags & FLAG_MASK, new Snapshot(currentGlobal, currentRoot, version, rendererRefs));
        return version;
    }

    /**
     * Acquires a thread-local reusable traversal stack for Cubism 5.0–5.2 iterative traversal.
     * Supports nested/reentrant render passes without sharing a live stack instance.
     *
     * @return an empty {@code ArrayList} ready for DFS traversal
     */
    public ArrayList<Object> acquireTraversalStack() {
        final StackPool pool = stackPools.get();
        if (pool.depth < STACK_POOL_DEPTH) {
            final ArrayList<Object> stack;
            if (pool.depth == pool.stacks.size()) {
                stack = new ArrayList<>(STACK_INITIAL_CAPACITY);
                pool.stacks.add(stack);
            } else {
                stack = pool.stacks.get(pool.depth);
                stack.clear();
                stackPoolReuses.incrementAndGet();
            }
            pool.depth++;
            return stack;
        }
        return new ArrayList<>(STACK_OVERFLOW_CAPACITY);
    }

    /**
     * Clears and returns a previously acquired traversal stack, releasing all {@code GEntity}
     * references immediately to prevent memory retention.
     *
     * @param stack stack acquired from {@link #acquireTraversalStack()}
     */
    public void releaseTraversalStack(final ArrayList<Object> stack) {
        if (stack == null) {
            return;
        }
        stack.clear();
        final StackPool pool = stackPools.get();
        if (pool.depth > 0 && ((Object) pool.stacks.get(pool.depth - 1)) == stack) {
            pool.depth--;
        }
    }

    /**
     * Evaluates whether {@code emitSortPrepReplacement} can safely skip per-renderer
     * {@code getSortingInfo(camera)} recomputation for this pass.
     *
     * @param snapshotVersion active renderer snapshot version from traversal (must be {@code > 0})
     * @param sortCamera camera passed to {@code getSortingInfo(camera)} (may be {@code null})
     * @param renderersList current active renderers list ({@code FIELD_RENDERERS_H})
     * @return {@code true} when existing {@code sortingInfoCache} values are guaranteed valid and
     *         the loop can be skipped; {@code false} when full recomputation must run
     */
    public boolean beginSortPrepCheck(final long snapshotVersion, final Object sortCamera, final Object renderersList) {
        if (!isSortKeyReuseEnabled()) {
            sortPrepRuns.incrementAndGet();
            return false;
        }
        synchronized (sortLock) {
            if (!isSortKeyReuseEnabled() || snapshotVersion <= 0L || !(renderersList instanceof List<?> list)) {
                lastSortValid = false;
                pendingSortEligible = false;
                sortPrepRuns.incrementAndGet();
                return false;
            }
            final long currentDrawOrder = drawOrderEpoch.get();
            final boolean cameraIsNull = sortCamera == null;
            if (!cameraIsNull && !captureCameraMatrixBits(sortCamera, scratchCameraBits)) {
                lastSortValid = false;
                pendingSortEligible = false;
                sortPrepRuns.incrementAndGet();
                return false;
            }
            if (lastSortValid
                    && lastSortSnapshotVersion == snapshotVersion
                    && lastSortDrawOrderEpoch == currentDrawOrder
                    && lastSortCameraWasNull == cameraIsNull
                    && (cameraIsNull || Arrays.equals(lastSortCameraBits, scratchCameraBits))) {
                sortPrepSkips.incrementAndGet();
                return true;
            }
            lastSortValid = false;
            pendingSortEligible = areAllKnownRenderers(list);
            if (pendingSortEligible) {
                pendingSortSnapshotVersion = snapshotVersion;
                pendingSortDrawOrderEpoch = currentDrawOrder;
                pendingSortCameraWasNull = cameraIsNull;
                if (!cameraIsNull) {
                    System.arraycopy(scratchCameraBits, 0, pendingSortCameraBits, 0, CAMERA_MATRIX_INTS);
                }
            }
            sortPrepRuns.incrementAndGet();
            return false;
        }
    }

    /** Commits the pending sort-prep state after full {@code getSortingInfo(camera)} completes normally. */
    public void finishSortPrep() {
        if (!isSortKeyReuseEnabled()) {
            return;
        }
        synchronized (sortLock) {
            if (pendingSortEligible && drawOrderEpoch.get() == pendingSortDrawOrderEpoch) {
                lastSortSnapshotVersion = pendingSortSnapshotVersion;
                lastSortDrawOrderEpoch = pendingSortDrawOrderEpoch;
                lastSortCameraWasNull = pendingSortCameraWasNull;
                if (!pendingSortCameraWasNull) {
                    System.arraycopy(pendingSortCameraBits, 0, lastSortCameraBits, 0, CAMERA_MATRIX_INTS);
                }
                lastSortValid = true;
            } else {
                lastSortValid = false;
            }
            pendingSortEligible = false;
        }
    }

    /**
     * Returns a point-in-time snapshot of diagnostic counters.
     *
     * @return immutable map of cache diagnostic counter names to values
     */
    public Map<String, Long> statsSnapshot() {
        final Map<String, Long> stats = new LinkedHashMap<>();
        stats.put("cacheHits", cacheHits.get());
        stats.put("cacheMisses", cacheMisses.get());
        stats.put("sortPrepSkips", sortPrepSkips.get());
        stats.put("sortPrepRuns", sortPrepRuns.get());
        stats.put("stackPoolReuses", stackPoolReuses.get());
        stats.put("topologyEpoch", topologyEpoch.get());
        stats.put("drawOrderEpoch", drawOrderEpoch.get());
        return Map.copyOf(stats);
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #tryFillFromCache}. */
    MethodHandle tryFillFromCacheHandle() {
        return bindOwn("tryFillFromCache", MethodType.methodType(long.class, Object.class, int.class, ArrayList.class))
                .asType(MethodType.methodType(long.class, Object.class, int.class, Object.class));
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #storeSnapshot}. */
    MethodHandle storeSnapshotHandle() {
        return bindOwn(
                "storeSnapshot", MethodType.methodType(long.class, Object.class, int.class, long.class, Object.class));
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #evict}. */
    MethodHandle evictHandle() {
        return bindOwn("evict", MethodType.methodType(void.class, Object.class));
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #invalidateEntity}. */
    MethodHandle invalidateEntityHandle() {
        return bindOwn("invalidateEntity", MethodType.methodType(void.class, Object.class));
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #invalidateParentChange}. */
    MethodHandle invalidateParentChangeHandle() {
        return bindOwn(
                "invalidateParentChange", MethodType.methodType(void.class, Object.class, Object.class, Object.class));
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #invalidateDispose}. */
    MethodHandle invalidateDisposeHandle() {
        return bindOwn(
                "invalidateDispose", MethodType.methodType(void.class, Object.class, boolean.class, Object.class));
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #invalidateRendererChanged}. */
    MethodHandle invalidateRendererChangedHandle() {
        return bindOwn("invalidateRendererChanged", MethodType.methodType(void.class, Object.class));
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #beginNoOpRendererGuard}. */
    MethodHandle beginNoOpRendererGuardHandle() {
        return bindOwn("beginNoOpRendererGuard", MethodType.methodType(Object.class, Object.class));
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #endNoOpRendererGuard}. */
    MethodHandle endNoOpRendererGuardHandle() {
        return bindOwn("endNoOpRendererGuard", MethodType.methodType(void.class, Object.class));
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #acquireTraversalStack}. */
    MethodHandle acquireTraversalStackHandle() {
        return bindOwn("acquireTraversalStack", MethodType.methodType(ArrayList.class));
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #releaseTraversalStack}. */
    MethodHandle releaseTraversalStackHandle() {
        return bindOwn("releaseTraversalStack", MethodType.methodType(void.class, ArrayList.class));
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #beginSortPrepCheck}. */
    MethodHandle beginSortPrepCheckHandle() {
        return bindOwn(
                "beginSortPrepCheck", MethodType.methodType(boolean.class, long.class, Object.class, Object.class));
    }

    /** Binds a zero-boxing {@link MethodHandle} for {@link #finishSortPrep}. */
    MethodHandle finishSortPrepHandle() {
        return bindOwn("finishSortPrep", MethodType.methodType(void.class));
    }

    private MethodHandle bindOwn(final String name, final MethodType type) {
        try {
            return MethodHandles.publicLookup().bind(this, name, type);
        } catch (final ReflectiveOperationException impossible) {
            throw new IllegalStateException("failed to bind RenderPassRuntimeCache." + name, impossible);
        }
    }

    private boolean isFlatCacheEnabled() {
        return invalidationHooksActive && flatCacheEnabled;
    }

    private boolean isSortKeyReuseEnabled() {
        return invalidationHooksActive && sortKeyReuseEnabled;
    }

    private static long packEpochs(final long globalEpoch, final long rootEpoch) {
        final long packed = ((globalEpoch & GLOBAL_EPOCH_MASK) << 32) | (rootEpoch & ROOT_EPOCH_MASK);
        return packed > 0L ? packed : 1L;
    }

    private Object resolveRoot(final Object entity) {
        if (entity == null) {
            return null;
        }
        if (getParentEntityHandle == null) {
            // Standalone unit tests without a host loader treat entities as their own root;
            // if a host loader was supplied and binding failed, fail closed to global invalidation.
            return hasHostLoader ? null : entity;
        }
        Object current = entity;
        try {
            for (int depth = 0; depth < MAX_PARENT_DEPTH; depth++) {
                final Object parent = getParentEntityHandle.invoke(current);
                if (parent == null || parent == current) {
                    return current;
                }
                current = parent;
            }
            return null;
        } catch (final Throwable unsupported) {
            FatalErrors.rethrowIfFatal(unsupported);
            return null;
        }
    }

    private static MethodHandle bindParentEntityHandle(final ClassLoader hostLoader) {
        if (hostLoader == null) {
            return null;
        }
        try {
            final Class<?> entityClass = HostClassCache.load(hostLoader, ENTITY_CLASS, false);
            return MethodHandles.publicLookup()
                    .findVirtual(entityClass, GET_PARENT_ENTITY_METHOD, MethodType.methodType(entityClass))
                    .asType(MethodType.methodType(Object.class, Object.class));
        } catch (final Throwable unsupported) {
            FatalErrors.rethrowIfFatal(unsupported);
            return null;
        }
    }

    private boolean areAllKnownRenderers(final List<?> renderers) {
        if (knownRendererClasses.isEmpty()) {
            return false;
        }
        final int size = renderers.size();
        for (int i = 0; i < size; i++) {
            final Object renderer = renderers.get(i);
            if (renderer == null || !knownRendererClasses.contains(renderer.getClass())) {
                return false;
            }
        }
        return true;
    }

    private boolean captureCameraMatrixBits(final Object camera, final int[] outBits) {
        if (getProjectionMatrixHandle == null
                || getWorldToCameraMatrixHandle == null
                || getMatrixValuesHandle == null) {
            return false;
        }
        try {
            final Object projMatrix = getProjectionMatrixHandle.invoke(camera);
            final Object viewMatrix = getWorldToCameraMatrixHandle.invoke(camera);
            if (projMatrix == null || viewMatrix == null) {
                return false;
            }
            final float[] projFloats = (float[]) getMatrixValuesHandle.invoke(projMatrix);
            final float[] viewFloats = (float[]) getMatrixValuesHandle.invoke(viewMatrix);
            if (projFloats == null
                    || viewFloats == null
                    || projFloats.length < MATRIX_FLOATS
                    || viewFloats.length < MATRIX_FLOATS) {
                return false;
            }
            for (int i = 0; i < MATRIX_FLOATS; i++) {
                outBits[i] = Float.floatToRawIntBits(projFloats[i]);
                outBits[MATRIX_FLOATS + i] = Float.floatToRawIntBits(viewFloats[i]);
            }
            return true;
        } catch (final Throwable unsupported) {
            FatalErrors.rethrowIfFatal(unsupported);
            return false;
        }
    }

    private static Set<Class<?>> resolveKnownRendererClasses(final ClassLoader hostLoader) {
        if (hostLoader == null) {
            return Set.of();
        }
        final Set<Class<?>> classes = new HashSet<>();
        for (final String className : KNOWN_RENDERER_CLASS_NAMES) {
            try {
                classes.add(HostClassCache.load(hostLoader, className, false));
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        return Set.copyOf(classes);
    }

    private static CameraHandles bindCameraHandles(final ClassLoader hostLoader, final String matrixValuesMethod) {
        if (hostLoader == null || matrixValuesMethod == null || matrixValuesMethod.isEmpty()) {
            return CameraHandles.EMPTY;
        }
        try {
            final Class<?> cameraClass = HostClassCache.load(hostLoader, CAMERA_CLASS, false);
            final Class<?> matrixClass = HostClassCache.load(hostLoader, MATRIX_CLASS, false);
            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            final MethodHandle proj = lookup.findVirtual(
                            cameraClass, GET_PROJECTION_MATRIX_METHOD, MethodType.methodType(matrixClass))
                    .asType(MethodType.methodType(Object.class, Object.class));
            final MethodHandle view = lookup.findVirtual(
                            cameraClass, GET_WORLD_TO_CAMERA_MATRIX_METHOD, MethodType.methodType(matrixClass))
                    .asType(MethodType.methodType(Object.class, Object.class));
            final MethodHandle values = lookup.findVirtual(
                            matrixClass, matrixValuesMethod, MethodType.methodType(float[].class))
                    .asType(MethodType.methodType(float[].class, Object.class));
            return new CameraHandles(proj, view, values);
        } catch (final Throwable unsupported) {
            FatalErrors.rethrowIfFatal(unsupported);
            return CameraHandles.EMPTY;
        }
    }

    private record CameraHandles(
            MethodHandle projectionMatrix, MethodHandle worldToCameraMatrix, MethodHandle matrixValues) {
        static final CameraHandles EMPTY = new CameraHandles(null, null, null);
    }

    private record Snapshot(
            long globalTopologyEpoch,
            long rootTopologyEpoch,
            long snapshotVersion,
            WeakReference<Object>[] rendererRefs) {}

    private static final class RootCacheEntry {
        final AtomicLong rootTopologyEpoch = new AtomicLong(1L);
        final AtomicReferenceArray<Snapshot> slots = new AtomicReferenceArray<>(FLAG_SLOTS);
    }

    private static final class StackPool {
        final List<ArrayList<Object>> stacks = new ArrayList<>(STACK_POOL_DEPTH);

        int depth;
    }
}
