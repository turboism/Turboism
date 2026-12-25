package dev.turboism.adapter.cubism.optimization;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Thread-safe weak-keyed map keyed strictly by object reference identity.
 *
 * <p>Avoids invoking host {@code equals} or {@code hashCode} implementations and drains collected
 * keys lazily so cached metadata never pins host graphs or classloaders.</p>
 *
 * @param <K> key type compared by reference identity
 * @param <V> non-null cached value type
 */
public final class WeakIdentityMap<K, V> {

    private final ConcurrentHashMap<Key, V> entries = new ConcurrentHashMap<>();
    private final ReferenceQueue<K> queue = new ReferenceQueue<>();
    private final ThreadLocal<LookupKey> probe = ThreadLocal.withInitial(LookupKey::new);

    /**
     * Returns the value associated with exact instance {@code key}, or {@code null} when absent.
     *
     * @param key lookup key
     * @return associated value or {@code null}
     */
    public V get(final K key) {
        if (key == null) {
            return null;
        }
        expungeStale();
        final LookupKey lookup = probe.get();
        lookup.set(key);
        try {
            return entries.get(lookup);
        } finally {
            lookup.clear();
            Reference.reachabilityFence(key);
        }
    }

    /**
     * Associates {@code value} with exact instance {@code key} and returns any previous value.
     *
     * @param key non-null key
     * @param value value to store; {@code null} removes the mapping
     * @return prior value or {@code null}
     */
    public V put(final K key, final V value) {
        Objects.requireNonNull(key, "key");
        if (value == null) {
            return remove(key);
        }
        expungeStale();
        try {
            return entries.put(new WeakKey<>(key, queue), value);
        } finally {
            Reference.reachabilityFence(key);
        }
    }

    /**
     * Returns the existing mapping for {@code key}, or computes and stores a new value.
     *
     * @param key non-null key
     * @param factory value factory invoked only on cache miss
     * @return existing or newly created value, or {@code null} if {@code factory} returns {@code null}
     */
    public V computeIfAbsent(final K key, final Function<? super K, ? extends V> factory) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(factory, "factory");
        final V existing = get(key);
        if (existing != null) {
            return existing;
        }
        final V created = factory.apply(key);
        if (created == null) {
            return null;
        }
        try {
            final V raced = entries.putIfAbsent(new WeakKey<>(key, queue), created);
            return raced != null ? raced : created;
        } finally {
            Reference.reachabilityFence(key);
        }
    }

    /**
     * Returns the existing mapping for {@code key}, or computes and stores a new value from a supplier.
     *
     * @param key non-null key
     * @param factory value supplier invoked only on cache miss
     * @return existing or newly created value, or {@code null} if {@code factory} returns {@code null}
     */
    public V getOrCompute(final K key, final Supplier<? extends V> factory) {
        Objects.requireNonNull(factory, "factory");
        return computeIfAbsent(key, ignored -> factory.get());
    }

    /**
     * Removes the mapping for exact instance {@code key} and returns its prior value.
     *
     * @param key key to remove
     * @return prior value or {@code null}
     */
    public V remove(final K key) {
        if (key == null) {
            return null;
        }
        expungeStale();
        final LookupKey lookup = probe.get();
        lookup.set(key);
        try {
            return entries.remove(lookup);
        } finally {
            lookup.clear();
            Reference.reachabilityFence(key);
        }
    }

    /**
     * Removes {@code key} only when its mapped value matches {@code expectedValue} by identity.
     *
     * @param key key to inspect
     * @param expectedValue expected value instance
     * @return {@code true} when the matching mapping was removed
     */
    public boolean removeIfSame(final K key, final V expectedValue) {
        if (key == null) {
            return false;
        }
        expungeStale();
        final LookupKey lookup = probe.get();
        lookup.set(key);
        final boolean[] removed = {false};
        try {
            entries.computeIfPresent(lookup, (ignoredKey, currentValue) -> {
                if (currentValue == expectedValue) {
                    removed[0] = true;
                    return null;
                }
                return currentValue;
            });
            return removed[0];
        } finally {
            lookup.clear();
            Reference.reachabilityFence(key);
        }
    }

    /** Removes all entries and drains queued weak references. */
    public void clear() {
        entries.clear();
        while (queue.poll() != null) {
            // Drain cleared references so subsequent calls avoid redundant removals.
        }
    }

    /**
     * Returns {@code true} when no live entries are present after expunging collected keys.
     *
     * @return {@code true} when the map has no remaining entries
     */
    public boolean isEmpty() {
        expungeStale();
        return entries.isEmpty();
    }

    /**
     * Returns the number of live entries after expunging collected keys.
     *
     * <p>Cleaning stays lazy: this drains the reference queue instead of scheduling any background
     * poll, so a caller that never asks pays nothing.</p>
     *
     * @return live entry count
     */
    public int size() {
        expungeStale();
        return entries.size();
    }

    /**
     * Removes every entry whose key was collected or whose value satisfies {@code predicate}.
     *
     * @param predicate predicate evaluated against each live entry's value
     * @return {@code true} when at least one entry was removed
     */
    public boolean removeIfValue(final Predicate<? super V> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        expungeStale();
        return entries.entrySet()
                .removeIf(entry -> entry.getKey().referent() == null || predicate.test(entry.getValue()));
    }

    /**
     * Removes every entry whose key was collected or whose live key satisfies {@code predicate}.
     *
     * @param predicate predicate evaluated against each live entry's key
     * @return {@code true} when at least one entry was removed
     */
    public boolean removeIfKey(final Predicate<? super K> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        expungeStale();
        return entries.entrySet().removeIf(entry -> {
            final Object referent = entry.getKey().referent();
            return referent == null || predicate.test(castKey(referent));
        });
    }

    /**
     * Appends all live key-value pairs to caller-owned output lists.
     *
     * @param keysOut destination list for live keys
     * @param valuesOut destination list for live values
     */
    public void collectEntries(final List<K> keysOut, final List<V> valuesOut) {
        expungeStale();
        for (final Map.Entry<Key, V> entry : entries.entrySet()) {
            final Object referent = entry.getKey().referent();
            if (referent != null) {
                keysOut.add(castKey(referent));
                valuesOut.add(entry.getValue());
            }
        }
    }

    // Stored map keys only originate from put(K, V); LookupKey never enters entries.
    @SuppressWarnings("unchecked")
    private static <K> K castKey(final Object referent) {
        return (K) referent;
    }

    private void expungeStale() {
        Reference<? extends K> stale;
        while ((stale = queue.poll()) != null) {
            entries.remove(stale);
        }
    }

    private interface Key {
        Object referent();
    }

    private static final class LookupKey implements Key {
        private Object target;
        private int hash;

        private void set(final Object referent) {
            this.target = referent;
            this.hash = System.identityHashCode(referent);
        }

        private void clear() {
            this.target = null;
            this.hash = 0;
        }

        @Override
        public Object referent() {
            return target;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof Key key && target == key.referent();
        }
    }

    private static final class WeakKey<K> extends WeakReference<K> implements Key {
        private final int hash;

        private WeakKey(final K referent, final ReferenceQueue<K> queue) {
            super(referent, queue);
            this.hash = System.identityHashCode(referent);
        }

        @Override
        public Object referent() {
            return get();
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            final Object self = get();
            return self != null && other instanceof Key key && self == key.referent();
        }
    }
}
