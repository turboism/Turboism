package dev.turboism.adapter.cubism.optimization;

import dev.turboism.core.reflect.HostSlotRegistry;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reference-counted coordinator for the shared {@link #PROPERTY}
 * {@link AtomicLong} slot in {@link System#getProperties()}.
 *
 * <p>Any producer or consumer bridge ({@code ModelUpdateSkipBridge},
 * {@code InspectorPropertyBypassBridge}, {@code IncrementalUpdateBridge}, or
 * {@code EditSubtreeBridge}) acquires the slot on install and releases it on close so external
 * mutation signals remain active even when {@code ModelUpdateSkipBridge} is disabled. Pre-existing
 * {@link AtomicLong} instances (for example, injected by unit tests) are adopted without taking
 * ownership and are left intact when the reference count drops to zero.</p>
 */
public final class ExternalMutationVersion {

    /**
     * System property key for the shared {@link AtomicLong} incremented by external mutation hooks
     * (such as {@code CColorChooser} live previews and inspector shader swaps).
     */
    public static final String PROPERTY = "turboism.model-update-skip.mutation-version";

    private static final long ABSENT_VERSION = 0L;
    private static final Map<Properties, SlotState> SLOTS = new IdentityHashMap<>();
    private static volatile AtomicLong cachedSystemCounter;

    private ExternalMutationVersion() {}

    /**
     * Acquires the shared mutation-version slot in {@link System#getProperties()}, creating and
     * publishing an owned {@link AtomicLong} if the slot is currently absent.
     *
     * @return the shared {@link AtomicLong} counter
     * @throws IllegalStateException if the slot is occupied by a non-{@link AtomicLong} value
     */
    public static AtomicLong acquire() {
        return acquire(HostSlotRegistry.backingProperties());
    }

    /**
     * Acquires the shared mutation-version slot in {@code properties}; callers may already hold the
     * {@code properties} monitor.
     *
     * @param properties target system properties table
     * @return the shared {@link AtomicLong} counter
     * @throws IllegalStateException if the slot is occupied by a non-{@link AtomicLong} value
     */
    public static AtomicLong acquire(final Properties properties) {
        Objects.requireNonNull(properties, "properties");
        synchronized (properties) {
            return acquireLocked(properties);
        }
    }

    /**
     * Releases one reference to the shared mutation-version slot in {@link System#getProperties()},
     * removing the slot when the reference count reaches zero and the slot was created by this helper.
     */
    public static void release() {
        release(HostSlotRegistry.backingProperties());
    }

    /**
     * Releases one reference to the shared mutation-version slot in {@code properties}; callers may
     * already hold the {@code properties} monitor.
     *
     * @param properties target system properties table
     */
    public static void release(final Properties properties) {
        Objects.requireNonNull(properties, "properties");
        synchronized (properties) {
            releaseLocked(properties);
        }
    }

    /**
     * Returns the current external mutation version, or {@code 0L} when no counter is published.
     *
     * @return the read
     */
    public static long read() {
        final AtomicLong cached = cachedSystemCounter;
        if (cached != null) {
            return cached.get();
        }
        final Object slot = HostSlotRegistry.get(PROPERTY);
        return slot instanceof AtomicLong counter ? counter.get() : ABSENT_VERSION;
    }

    /** Increments the published external mutation version counter if one is present. */
    public static void bump() {
        final AtomicLong cached = cachedSystemCounter;
        if (cached != null) {
            cached.incrementAndGet();
            return;
        }
        final Object slot = HostSlotRegistry.get(PROPERTY);
        if (slot instanceof AtomicLong counter) {
            counter.incrementAndGet();
        }
    }

    // AtomicLong slot ownership intentionally compares instance identity.
    @SuppressWarnings("ReferenceEquality")
    private static AtomicLong acquireLocked(final Properties properties) {
        synchronized (SLOTS) {
            final Object existing = properties.get(PROPERTY);
            final SlotState current = SLOTS.get(properties);
            if (existing == null) {
                final AtomicLong created = new AtomicLong();
                HostSlotRegistry.put(properties, PROPERTY, created);
                SLOTS.put(properties, new SlotState(created, true, 1));
                if (properties == HostSlotRegistry.backingProperties()) {
                    cachedSystemCounter = created;
                }
                return created;
            }
            if (!(existing instanceof AtomicLong counter)) {
                throw new IllegalStateException("external mutation version slot occupied by "
                        + existing.getClass().getName());
            }
            if (current != null && current.counter == counter) {
                current.refCount++;
            } else {
                SLOTS.put(properties, new SlotState(counter, false, 1));
            }
            if (properties == HostSlotRegistry.backingProperties()) {
                cachedSystemCounter = counter;
            }
            return counter;
        }
    }

    // AtomicLong slot release intentionally compares instance identity.
    @SuppressWarnings("ReferenceEquality")
    private static void releaseLocked(final Properties properties) {
        synchronized (SLOTS) {
            final SlotState current = SLOTS.get(properties);
            if (current == null || current.refCount <= 0) {
                return;
            }
            current.refCount--;
            if (current.refCount == 0) {
                SLOTS.remove(properties);
                if (current.owned) {
                    HostSlotRegistry.remove(properties, PROPERTY, current.counter);
                }
                if (properties == HostSlotRegistry.backingProperties()) {
                    cachedSystemCounter = null;
                }
            }
        }
    }

    private static final class SlotState {
        final AtomicLong counter;
        final boolean owned;
        int refCount;

        SlotState(final AtomicLong counter, final boolean owned, final int refCount) {
            this.counter = counter;
            this.owned = owned;
            this.refCount = refCount;
        }
    }
}
