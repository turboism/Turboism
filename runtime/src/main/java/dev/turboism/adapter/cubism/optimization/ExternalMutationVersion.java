package dev.turboism.adapter.cubism.optimization;

import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipBridge;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reference-counted coordinator for the shared {@link ModelUpdateSkipBridge#MUTATION_VERSION_PROPERTY}
 * {@link AtomicLong} slot in {@link System#getProperties()}.
 *
 * <p>Any producer or consumer bridge ({@link ModelUpdateSkipBridge},
 * {@code InspectorPropertyBypassBridge}, {@code IncrementalUpdateBridge}, or
 * {@code EditSubtreeBridge}) acquires the slot on install and releases it on close so external
 * mutation signals remain active even when {@link ModelUpdateSkipBridge} is disabled. Pre-existing
 * {@link AtomicLong} instances (for example, injected by unit tests) are adopted without taking
 * ownership and are left intact when the reference count drops to zero.</p>
 */
public final class ExternalMutationVersion {

    private static Properties activeProperties;
    private static AtomicLong activeCounter;
    private static boolean owned;
    private static int refCount;

    private ExternalMutationVersion() {}

    /**
     * Acquires the shared mutation-version slot in {@link System#getProperties()}, creating and
     * publishing an owned {@link AtomicLong} if the slot is currently absent.
     *
     * @return the shared {@link AtomicLong} counter
     * @throws IllegalStateException if the slot is occupied by a non-{@link AtomicLong} value
     */
    public static AtomicLong acquire() {
        final Properties properties = System.getProperties();
        synchronized (properties) {
            return acquire(properties);
        }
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
        final Properties properties = System.getProperties();
        synchronized (properties) {
            release(properties);
        }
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
            releaseLocked();
        }
    }

    /** Returns the current external mutation version, or {@code 0L} when no counter is published. */
    public static long read() {
        final Object slot = System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY);
        return slot instanceof AtomicLong counter ? counter.get() : 0L;
    }

    /** Increments the published external mutation version counter if one is present. */
    public static void bump() {
        final Object slot = System.getProperties().get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY);
        if (slot instanceof AtomicLong counter) {
            counter.incrementAndGet();
        }
    }

    @SuppressWarnings("ReferenceEquality")
    private static synchronized AtomicLong acquireLocked(final Properties properties) {
        final Object existing = properties.get(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY);
        if (existing == null) {
            final AtomicLong created = new AtomicLong();
            properties.put(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY, created);
            activeProperties = properties;
            activeCounter = created;
            owned = true;
            refCount = 1;
            return created;
        }
        if (!(existing instanceof AtomicLong counter)) {
            throw new IllegalStateException("external mutation version slot occupied by "
                    + existing.getClass().getName());
        }
        if (refCount > 0 && activeProperties == properties && activeCounter == counter) {
            refCount++;
            return counter;
        }
        activeProperties = properties;
        activeCounter = counter;
        owned = false;
        refCount++;
        return counter;
    }

    private static synchronized void releaseLocked() {
        if (refCount <= 0) {
            return;
        }
        refCount--;
        if (refCount == 0) {
            if (owned && activeProperties != null && activeCounter != null) {
                activeProperties.remove(ModelUpdateSkipBridge.MUTATION_VERSION_PROPERTY, activeCounter);
            }
            activeProperties = null;
            activeCounter = null;
            owned = false;
        }
    }
}
