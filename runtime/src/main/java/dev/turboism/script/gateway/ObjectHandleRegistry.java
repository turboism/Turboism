package dev.turboism.script.gateway;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.plugin.DisposableScope;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Plugin-scoped registry of remote Java SDK object handles exposed to the companion Python worker.
 *
 * <p>Handles are bucketed by owner scope ({@code ownerId}) and tied to a {@link DisposableScope}.
 * When a script execution or Python plugin unloads, closing its bucket deterministically releases
 * every live SDK and Cubism adapter reference so Python worker GC latency can never leak host
 * Editor models. During an active session, weak-reference finalization IDs piggybacked on incoming
 * RPC frames reclaim unused handles eagerly.</p>
 */
public final class ObjectHandleRegistry {

    /** Maximum live handles a single owner scope may hold concurrently. */
    public static final int MAX_HANDLES_PER_OWNER = 65_536;

    private final AtomicLong nextId = new AtomicLong(1L);
    private final Map<Long, Entry> entries = new ConcurrentHashMap<>();
    private final Map<String, OwnerBucket> owners = new ConcurrentHashMap<>();
    private final Runnable lookupObserver;

    /** Creates an empty handle registry. */
    public ObjectHandleRegistry() {
        this(null);
    }

    /**
     * Creates an empty handle registry with an optional package-private lookup observer for tests.
     *
     * @param lookupObserver optional callback invoked once per owned-handle lookup
     */
    ObjectHandleRegistry(final Runnable lookupObserver) {
        this.lookupObserver = lookupObserver;
    }

    /**
     * Opens a handle bucket for {@code ownerId} and binds deterministic cleanup to {@code scope}.
     *
     * @param ownerId unique plugin or script-execution owner identifier
     * @param scope lifecycle scope whose closure releases every handle in this bucket
     * @return opened owner bucket
     */
    public OwnerBucket openBucket(final String ownerId, final DisposableScope scope) {
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(scope, "scope");
        final OwnerBucket bucket = new OwnerBucket(ownerId);
        final OwnerBucket previous = owners.putIfAbsent(ownerId, bucket);
        if (previous != null) {
            throw new IllegalStateException("Duplicate handle owner bucket: " + ownerId);
        }
        scope.register(() -> releaseOwner(ownerId));
        return bucket;
    }

    /**
     * Registers {@code target} inside {@code ownerId}'s bucket and returns its positive handle ID.
     *
     * @param ownerId owner bucket identifier
     * @param target non-null SDK object
     * @param sdkTypeName canonical public SDK binary name exposed on the wire
     * @return allocated positive handle ID
     */
    public long register(final String ownerId, final Object target, final String sdkTypeName) {
        return register(ownerId, target, sdkTypeName, null);
    }

    /**
     * Registers {@code target} inside {@code ownerId}'s bucket with optional capability provenance
     * metadata and returns its positive handle ID.
     *
     * @param ownerId owner bucket identifier
     * @param target non-null SDK object
     * @param sdkTypeName canonical public SDK binary name exposed on the wire
     * @param capabilityScope optional capability scope propagated from an authorized parent call
     * @return allocated positive handle ID
     */
    long register(
            final String ownerId,
            final Object target,
            final String sdkTypeName,
            final HandleCapabilityScope capabilityScope) {
        return register(ownerId, target, sdkTypeName, capabilityScope, null);
    }

    /**
     * Registers {@code target} inside {@code ownerId}'s bucket with optional capability provenance
     * metadata and an optional deterministic release callback invoked at most once when the handle
     * is released or its owner bucket closes.
     *
     * @param ownerId owner bucket identifier
     * @param target non-null SDK object
     * @param sdkTypeName canonical public SDK binary name exposed on the wire
     * @param capabilityScope optional capability scope propagated from an authorized parent call
     * @param onRelease optional cleanup callback invoked once when the handle is removed
     * @return allocated positive handle ID
     */
    long register(
            final String ownerId,
            final Object target,
            final String sdkTypeName,
            final HandleCapabilityScope capabilityScope,
            final Runnable onRelease) {
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(sdkTypeName, "sdkTypeName");
        final OwnerBucket bucket = owners.get(ownerId);
        if (bucket == null || bucket.closed.get()) {
            throw new IllegalStateException("Handle owner bucket is closed or unknown: " + ownerId);
        }
        reserveHandleSlot(bucket, ownerId);
        final long id = nextId.getAndIncrement();
        final Entry entry = new Entry(id, ownerId, target, sdkTypeName, capabilityScope, onRelease);
        entries.put(id, entry);
        bucket.handleIds.add(id);
        if (bucket.closed.get()) {
            if (entries.remove(id, entry)) {
                if (bucket.handleIds.remove(id)) {
                    bucket.liveCount.decrementAndGet();
                }
                runOnReleaseQuietly(entry);
            }
            throw new IllegalStateException("Handle owner bucket closed concurrently: " + ownerId);
        }
        return id;
    }

    private static void reserveHandleSlot(final OwnerBucket bucket, final String ownerId) {
        while (true) {
            final int current = bucket.liveCount.get();
            if (current >= MAX_HANDLES_PER_OWNER) {
                throw new IllegalStateException(
                        "Handle limit exceeded (" + MAX_HANDLES_PER_OWNER + ") for owner: " + ownerId);
            }
            if (bucket.liveCount.compareAndSet(current, current + 1)) {
                return;
            }
        }
    }

    /**
     * Returns the owner identifier for a live handle, or {@code null} when unknown.
     *
     * @param handleId remote handle ID
     * @return owner identifier or {@code null}
     */
    public String ownerOf(final long handleId) {
        final Entry entry = entries.get(handleId);
        return entry != null ? entry.ownerId : null;
    }

    /**
     * Resolves {@code handleId} on behalf of {@code ownerId}, rejecting cross-owner handle access.
     *
     * @param ownerId caller owner identifier
     * @param handleId remote handle ID
     * @return bound Java SDK target object
     */
    public Object resolve(final String ownerId, final long handleId) {
        return lookupOwnedEntry(ownerId, handleId).target;
    }

    /**
     * Returns the optional capability provenance scope associated with {@code handleId}, rejecting
     * cross-owner or unknown handle access.
     *
     * @param ownerId caller owner identifier
     * @param handleId remote handle ID
     * @return propagated capability scope, or {@code null} when none was captured
     */
    HandleCapabilityScope capabilityScopeOf(final String ownerId, final long handleId) {
        return lookupOwnedEntry(ownerId, handleId).capabilityScope;
    }

    /**
     * Resolves both the bound Java SDK target object and its optional capability provenance scope
     * in a single concurrent map lookup and owner check.
     *
     * @param ownerId caller owner identifier
     * @param handleId remote handle ID
     * @return resolved target object paired with its optional capability scope
     */
    ResolvedHandle resolveWithScope(final String ownerId, final long handleId) {
        final Entry entry = lookupOwnedEntry(ownerId, handleId);
        return new ResolvedHandle(entry.target, entry.capabilityScope);
    }

    private Entry lookupOwnedEntry(final String ownerId, final long handleId) {
        Objects.requireNonNull(ownerId, "ownerId");
        if (lookupObserver != null) {
            lookupObserver.run();
        }
        final Entry entry = entries.get(handleId);
        if (entry == null || !entry.ownerId.equals(ownerId)) {
            throw new IllegalArgumentException("Unknown or released SDK object handle: " + handleId);
        }
        return entry;
    }

    /**
     * Releases a single handle belonging to {@code ownerId} and runs its release callback if present.
     *
     * @param ownerId caller owner identifier
     * @param handleId remote handle ID
     * @return {@code true} if the handle was owned by {@code ownerId} and removed
     */
    boolean release(final String ownerId, final long handleId) {
        Objects.requireNonNull(ownerId, "ownerId");
        final Entry existing = entries.get(handleId);
        if (existing == null || !existing.ownerId.equals(ownerId)) {
            return false;
        }
        if (!entries.remove(handleId, existing)) {
            return false;
        }
        final OwnerBucket bucket = owners.get(ownerId);
        if (bucket != null && bucket.handleIds.remove(handleId)) {
            bucket.liveCount.decrementAndGet();
        }
        runOnReleaseQuietly(existing);
        return true;
    }

    /**
     * Releases a batch of piggybacked finalized handle IDs belonging to {@code ownerId}.
     *
     * @param ownerId caller owner identifier
     * @param handleIds finalized handle IDs reported by Python {@code weakref.finalize}
     */
    public void releaseMany(final String ownerId, final Collection<Long> handleIds) {
        Objects.requireNonNull(ownerId, "ownerId");
        if (handleIds == null || handleIds.isEmpty()) {
            return;
        }
        final OwnerBucket bucket = owners.get(ownerId);
        for (Long id : handleIds) {
            if (id == null) {
                continue;
            }
            final Entry existing = entries.get(id);
            if (existing != null && existing.ownerId.equals(ownerId) && entries.remove(id, existing)) {
                if (bucket != null && bucket.handleIds.remove(id)) {
                    bucket.liveCount.decrementAndGet();
                }
                runOnReleaseQuietly(existing);
            }
        }
    }

    /**
     * Deterministically releases every handle owned by {@code ownerId} and closes its bucket.
     *
     * @param ownerId owner identifier
     * @return number of live handles released
     */
    public int releaseOwner(final String ownerId) {
        Objects.requireNonNull(ownerId, "ownerId");
        final OwnerBucket bucket = owners.remove(ownerId);
        if (bucket == null) {
            return 0;
        }
        bucket.closed.set(true);
        int count = 0;
        for (Long id : bucket.handleIds) {
            final Entry removed = entries.remove(id);
            if (removed != null) {
                count++;
                runOnReleaseQuietly(removed);
            }
        }
        bucket.handleIds.clear();
        bucket.liveCount.set(0);
        final List<Runnable> hooks = new ArrayList<>(bucket.releaseHooks);
        bucket.releaseHooks.clear();
        for (Runnable hook : hooks) {
            try {
                hook.run();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        return count;
    }

    private static void runOnReleaseQuietly(final Entry entry) {
        if (entry.onRelease == null) {
            return;
        }
        try {
            entry.onRelease.run();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Best-effort deterministic cleanup on handle release
        }
    }

    /**
     * Registers a cleanup callback invoked when {@code ownerId}'s bucket is released.
     *
     * <p>If the bucket is already closed or unknown, {@code hook} is invoked immediately.</p>
     *
     * @param ownerId owner bucket identifier
     * @param hook cleanup action to run on owner release
     */
    void registerReleaseHook(final String ownerId, final Runnable hook) {
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(hook, "hook");
        final OwnerBucket bucket = owners.get(ownerId);
        if (bucket == null || bucket.closed.get()) {
            hook.run();
            return;
        }
        bucket.releaseHooks.add(hook);
        if (bucket.closed.get() && bucket.releaseHooks.remove(hook)) {
            hook.run();
        }
    }

    /**
     * Returns the total number of live handles currently tracked across all owners.
     *
     * @return live handle count
     */
    public int liveHandleCount() {
        return entries.size();
    }

    /**
     * Resolved target object and optional capability provenance scope returned by a single handle
     * lookup.
     *
     * @param target bound Java SDK target object
     * @param capabilityScope optional capability provenance scope, or {@code null}
     */
    record ResolvedHandle(Object target, HandleCapabilityScope capabilityScope) {}

    private record Entry(
            long id,
            String ownerId,
            Object target,
            String sdkTypeName,
            HandleCapabilityScope capabilityScope,
            Runnable onRelease) {}

    /** Scoped handle bucket tied to a single plugin or script-execution lifecycle. */
    public static final class OwnerBucket {
        private final String ownerId;
        private final Set<Long> handleIds = ConcurrentHashMap.newKeySet();
        private final CopyOnWriteArrayList<Runnable> releaseHooks = new CopyOnWriteArrayList<>();
        private final AtomicInteger liveCount = new AtomicInteger(0);
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private OwnerBucket(final String ownerId) {
            this.ownerId = ownerId;
        }

        /**
         * Returns the owner identifier for this bucket.
         *
         * @return owner identifier
         */
        public String ownerId() {
            return ownerId;
        }

        /**
         * Returns the live handle count inside this bucket.
         *
         * @return bucket live handle count
         */
        public int size() {
            return handleIds.size();
        }
    }
}
