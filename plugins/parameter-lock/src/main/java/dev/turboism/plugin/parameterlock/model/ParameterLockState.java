package dev.turboism.plugin.parameterlock.model;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Thread-safe in-memory state tracking locked parameters per model GUID.
 *
 * <p>Protects against race conditions where user modifications happen while an asynchronous
 * load from disk is still in flight: user deltas applied during loading are merged rather than
 * overwritten.</p>
 */
public final class ParameterLockState {

    private final Map<String, ModelLockEntry> models = new ConcurrentHashMap<>();
    private final AtomicInteger totalLockCount = new AtomicInteger(0);
    private volatile String activeModelGuid;

    /**
     * Sets the active model GUID.
     *
     * @param modelGuid active model GUID, or {@code null}
     */
    public void setActiveModel(final String modelGuid) {
        this.activeModelGuid = modelGuid == null ? null : modelGuid.strip();
    }

    /**
     * Returns the currently active model GUID.
     *
     * @return active model GUID, or {@code null}
     */
    public String activeModel() {
        return activeModelGuid;
    }

    /**
     * Returns whether persisted lock state has finished loading for the model.
     *
     * @param modelGuid model GUID
     * @return {@code true} if lock state has been loaded
     */
    public boolean hasLoaded(final String modelGuid) {
        if (modelGuid == null) {
            return false;
        }
        final ModelLockEntry entry = models.get(modelGuid.strip());
        return entry != null && entry.isLoaded();
    }

    /**
     * Returns whether any model currently has at least one locked parameter.
     *
     * @return {@code true} when at least one lock exists
     */
    public boolean hasAnyLocks() {
        return totalLockCount.get() > 0;
    }

    /**
     * Returns whether the given scope has at least one locked parameter.
     *
     * @param scopeKey model storage scope key
     * @return {@code true} when the scope has locks
     */
    public boolean hasLocks(final String scopeKey) {
        if (scopeKey == null) {
            return false;
        }
        final ModelLockEntry entry = models.get(scopeKey.strip());
        return entry != null && entry.hasLocks();
    }

    /**
     * Returns whether the specified parameter is locked in the given model.
     *
     * @param modelGuid model GUID
     * @param parameterId parameter ID
     * @return {@code true} if locked
     */
    public boolean isLocked(final String modelGuid, final String parameterId) {
        if (modelGuid == null || parameterId == null) {
            return false;
        }
        final ModelLockEntry entry = models.get(modelGuid.strip());
        return entry != null && entry.isLocked(parameterId.strip());
    }

    /**
     * Returns a snapshot of locked parameter IDs for the given model.
     *
     * @param modelGuid model GUID
     * @return immutable set of locked parameter IDs
     */
    public Set<String> getLockedParameters(final String modelGuid) {
        if (modelGuid == null) {
            return Set.of();
        }
        final ModelLockEntry entry = models.get(modelGuid.strip());
        return entry == null ? Set.of() : entry.getLockedParameters();
    }

    /**
     * Merges loaded lock IDs from disk into the model state, preserving any user modifications
     * that occurred while the asynchronous read was in flight.
     *
     * @param modelGuid model GUID
     * @param loadedIds parameter IDs loaded from disk
     */
    public void mergeLoadedLocks(final String modelGuid, final Collection<String> loadedIds) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        final ModelLockEntry entry =
                models.computeIfAbsent(modelGuid.strip(), ignored -> new ModelLockEntry(totalLockCount));
        entry.mergeLoaded(loadedIds);
    }

    /**
     * Sets the lock state of a single parameter.
     *
     * @param modelGuid model GUID
     * @param parameterId parameter ID
     * @param locked {@code true} to lock, {@code false} to unlock
     */
    public void setLocked(final String modelGuid, final String parameterId, final boolean locked) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        Objects.requireNonNull(parameterId, "parameterId");
        final ModelLockEntry entry =
                models.computeIfAbsent(modelGuid.strip(), ignored -> new ModelLockEntry(totalLockCount));
        entry.setLocked(parameterId.strip(), locked);
    }

    /**
     * Toggles the lock state of a single parameter.
     *
     * @param modelGuid model GUID
     * @param parameterId parameter ID
     * @return new lock state ({@code true} if now locked)
     */
    public boolean toggleLock(final String modelGuid, final String parameterId) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        Objects.requireNonNull(parameterId, "parameterId");
        final ModelLockEntry entry =
                models.computeIfAbsent(modelGuid.strip(), ignored -> new ModelLockEntry(totalLockCount));
        return entry.toggle(parameterId.strip());
    }

    /**
     * Locks all supplied parameter IDs in the given model.
     *
     * @param modelGuid model GUID
     * @param parameterIds parameter IDs to lock
     */
    public void lockAll(final String modelGuid, final Collection<String> parameterIds) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        if (parameterIds == null || parameterIds.isEmpty()) {
            return;
        }
        final ModelLockEntry entry =
                models.computeIfAbsent(modelGuid.strip(), ignored -> new ModelLockEntry(totalLockCount));
        entry.lockAll(parameterIds);
    }

    /**
     * Unlocks all supplied parameter IDs in the given model.
     *
     * @param modelGuid model GUID
     * @param parameterIds parameter IDs to unlock
     */
    public void unlockAll(final String modelGuid, final Collection<String> parameterIds) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        if (parameterIds == null || parameterIds.isEmpty()) {
            return;
        }
        final ModelLockEntry entry =
                models.computeIfAbsent(modelGuid.strip(), ignored -> new ModelLockEntry(totalLockCount));
        entry.unlockAll(parameterIds);
    }

    /** Clears all tracked models and resets the active model GUID. */
    public void clearAll() {
        models.clear();
        totalLockCount.set(0);
        activeModelGuid = null;
    }

    private static final class ModelLockEntry {
        private final AtomicInteger totalLockCount;
        private final Set<String> locks = ConcurrentHashMap.newKeySet();
        private final Set<String> userAdded = ConcurrentHashMap.newKeySet();
        private final Set<String> userRemoved = ConcurrentHashMap.newKeySet();
        private volatile int lockCount = 0;
        private volatile boolean loaded = false;

        ModelLockEntry(final AtomicInteger totalLockCount) {
            this.totalLockCount = totalLockCount;
        }

        boolean isLoaded() {
            return loaded;
        }

        boolean hasLocks() {
            return lockCount > 0;
        }

        boolean isLocked(final String parameterId) {
            return locks.contains(parameterId);
        }

        Set<String> getLockedParameters() {
            return Collections.unmodifiableSet(Set.copyOf(locks));
        }

        synchronized void mergeLoaded(final Collection<String> loadedIds) {
            int added = 0;
            if (loadedIds != null) {
                for (final String id : loadedIds) {
                    if (id != null && !id.isBlank()) {
                        final String stripped = id.strip();
                        if (!userRemoved.contains(stripped) && locks.add(stripped)) {
                            added++;
                        }
                    }
                }
            }
            for (final String id : userAdded) {
                if (locks.add(id)) {
                    added++;
                }
            }
            if (added > 0) {
                lockCount += added;
                totalLockCount.addAndGet(added);
            }
            loaded = true;
        }

        synchronized void setLocked(final String parameterId, final boolean locked) {
            if (locked) {
                if (locks.add(parameterId)) {
                    lockCount++;
                    totalLockCount.incrementAndGet();
                }
                userAdded.add(parameterId);
                userRemoved.remove(parameterId);
            } else {
                if (locks.remove(parameterId)) {
                    lockCount--;
                    totalLockCount.decrementAndGet();
                }
                userRemoved.add(parameterId);
                userAdded.remove(parameterId);
            }
        }

        synchronized boolean toggle(final String parameterId) {
            final boolean willLock = !locks.contains(parameterId);
            setLocked(parameterId, willLock);
            return willLock;
        }

        synchronized void lockAll(final Collection<String> ids) {
            for (final String id : ids) {
                if (id != null && !id.isBlank()) {
                    setLocked(id.strip(), true);
                }
            }
        }

        synchronized void unlockAll(final Collection<String> ids) {
            for (final String id : ids) {
                if (id != null && !id.isBlank()) {
                    setLocked(id.strip(), false);
                }
            }
        }
    }
}
