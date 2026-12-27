package dev.turboism.adapter.cubism.optimization.clipmask;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Identity-keyed weak map where each entry also tracks a replaceable secondary weak reference.
 *
 * <p>Lookups use {@link System#identityHashCode(Object)} and {@code ==} so host
 * {@code equals}/{@code hashCode} are never invoked. Entries whose primary key or active secondary
 * target has been garbage-collected are expunged synchronously on render-thread event boundaries
 * and {@link #clear()} without timers, polling, or background threads; {@link #size()} is backed by
 * a {@code volatile} counter so off-thread diagnostic snapshots can read it safely.</p>
 *
 * <p>When {@code initialCapacity == maxCapacity} the bucket array stays fixed; when
 * {@code maxCapacity > initialCapacity} the table doubles up to {@code maxCapacity} as live entries
 * grow.</p>
 *
 * @param <V> mapped value type
 */
final class DualWeakIdentityMap<V> {

    private static final int MAX_POWER_OF_TWO = 1 << 30;

    private final Class<V> valueType;
    private final int maxCapacity;
    private final Consumer<V> onEvict;
    private final ReferenceQueue<Object> keyQueue = new ReferenceQueue<>();
    private final ReferenceQueue<Object> secondaryQueue = new ReferenceQueue<>();
    private Entry[] table;
    private volatile int size;

    /**
     * Creates a dual-weak identity map.
     *
     * @param valueType       runtime value type used for checked casts without unchecked warnings
     * @param initialCapacity initial bucket count (must be a positive power of two)
     * @param maxCapacity     maximum bucket count (must be a power of two {@code >= initialCapacity})
     * @param onEvict         optional callback invoked when an entry value is evicted, replaced, or cleared
     */
    DualWeakIdentityMap(
            final Class<V> valueType, final int initialCapacity, final int maxCapacity, final Consumer<V> onEvict) {
        this.valueType = Objects.requireNonNull(valueType, "valueType");
        if (initialCapacity <= 0 || initialCapacity > MAX_POWER_OF_TWO || !isPowerOfTwo(initialCapacity)) {
            throw new IllegalArgumentException("initialCapacity must be a positive power of two: " + initialCapacity);
        }
        if (maxCapacity < initialCapacity || maxCapacity > MAX_POWER_OF_TWO || !isPowerOfTwo(maxCapacity)) {
            throw new IllegalArgumentException("maxCapacity must be a power of two >= initialCapacity: " + maxCapacity);
        }
        this.maxCapacity = maxCapacity;
        this.onEvict = onEvict;
        this.table = new Entry[initialCapacity];
    }

    /** {@return the current entry count, safe for off-thread diagnostic snapshots} */
    int size() {
        return size;
    }

    /** {@return the current bucket table length (for diagnostics and unit tests)} */
    int tableCapacity() {
        return table.length;
    }

    /**
     * Looks up the live value associated with {@code key}, unlinking any dead entries encountered
     * in the bucket.
     *
     * @param key primary identity key
     * @return live mapped value, or {@code null} if absent or cleared
     */
    V get(final Object key) {
        if (key == null) return null;
        final int hash = System.identityHashCode(key);
        final int index = bucketIndex(hash, table.length);
        Entry prev = null;
        Entry cur = table[index];
        while (cur != null) {
            final Entry next = cur.next;
            final Object entryKey = cur.get();
            if (entryKey == null || cur.value == null || cur.isSecondaryCleared()) {
                unlinkNode(index, prev, cur, next);
            } else if (cur.hash == hash && entryKey == key) {
                return valueType.cast(cur.value);
            } else {
                prev = cur;
            }
            cur = next;
        }
        return null;
    }

    /**
     * Looks up the live value associated with {@code key} only if its active secondary reference
     * matches {@code expectedSecondary} by identity ({@code ==}).
     *
     * @param key               primary identity key
     * @param expectedSecondary expected secondary object
     * @return live mapped value if both key and secondary match, or {@code null}
     */
    V getIfSecondaryMatches(final Object key, final Object expectedSecondary) {
        if (key == null || expectedSecondary == null) return null;
        final int hash = System.identityHashCode(key);
        final int index = bucketIndex(hash, table.length);
        Entry prev = null;
        Entry cur = table[index];
        while (cur != null) {
            final Entry next = cur.next;
            final Object entryKey = cur.get();
            if (entryKey == null || cur.value == null || cur.isSecondaryCleared()) {
                unlinkNode(index, prev, cur, next);
            } else if (cur.hash == hash && entryKey == key) {
                return cur.secondaryRef.get() == expectedSecondary ? valueType.cast(cur.value) : null;
            } else {
                prev = cur;
            }
            cur = next;
        }
        return null;
    }

    /**
     * Associates {@code key} with {@code value} and secondary weak target {@code secondary}.
     *
     * <p>If an entry already exists for {@code key}, its secondary weak reference and value are
     * replaced in place (invoking {@code onEvict} if a different value instance was replaced).</p>
     *
     * @param key       primary identity key (non-null)
     * @param secondary secondary weak target (non-null)
     * @param value     mapped value (non-null)
     * @return the active {@link SecondaryRef} tracking {@code secondary} for the entry
     */
    SecondaryRef put(final Object key, final Object secondary, final V value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(secondary, "secondary");
        Objects.requireNonNull(value, "value");
        if (table.length < maxCapacity && (size + 1) * 2 > table.length) {
            grow();
        }
        final int hash = System.identityHashCode(key);
        final int index = bucketIndex(hash, table.length);
        Entry prev = null;
        Entry cur = table[index];
        while (cur != null) {
            final Entry next = cur.next;
            final Object entryKey = cur.get();
            if (entryKey == null || cur.value == null || cur.isSecondaryCleared()) {
                unlinkNode(index, prev, cur, next);
            } else if (cur.hash == hash && entryKey == key) {
                final Object previousValue = cur.value;
                cur.replaceSecondary(secondary, secondaryQueue);
                cur.value = value;
                if (previousValue != value && onEvict != null) {
                    onEvict.accept(valueType.cast(previousValue));
                }
                return cur.secondaryRef;
            } else {
                prev = cur;
            }
            cur = next;
        }
        final Entry entry = new Entry(key, hash, keyQueue, table[index]);
        entry.value = value;
        entry.replaceSecondary(secondary, secondaryQueue);
        table[index] = entry;
        size = size + 1;
        return entry.secondaryRef;
    }

    /**
     * Updates the secondary weak target in place for an existing {@code (key, expectedValue)} entry.
     *
     * <p>When the entry's active secondary reference already points to {@code newSecondary} by
     * identity ({@code ==}), this method returns the existing {@link SecondaryRef} without
     * allocating.</p>
     *
     * @param key           primary identity key
     * @param expectedValue expected mapped value instance
     * @param newSecondary  new secondary weak target
     * @return active {@link SecondaryRef} if the entry was found, or {@code null} otherwise
     */
    SecondaryRef updateSecondary(final Object key, final V expectedValue, final Object newSecondary) {
        if (key == null || expectedValue == null || newSecondary == null) return null;
        final int hash = System.identityHashCode(key);
        final int index = bucketIndex(hash, table.length);
        Entry cur = table[index];
        while (cur != null) {
            if (cur.value == expectedValue && cur.hash == hash && cur.get() == key) {
                final SecondaryRef existing = cur.secondaryRef;
                if (existing != null && existing.get() == newSecondary) {
                    return existing;
                }
                cur.replaceSecondary(newSecondary, secondaryQueue);
                return cur.secondaryRef;
            }
            cur = cur.next;
        }
        return null;
    }

    /**
     * Removes the entry for {@code key} if present, unlinking any dead entries encountered in the
     * bucket.
     *
     * @param key primary identity key
     */
    void remove(final Object key) {
        if (key == null) return;
        final int hash = System.identityHashCode(key);
        final int index = bucketIndex(hash, table.length);
        Entry prev = null;
        Entry cur = table[index];
        while (cur != null) {
            final Entry next = cur.next;
            final Object entryKey = cur.get();
            if (entryKey == null || cur.value == null || cur.isSecondaryCleared()) {
                unlinkNode(index, prev, cur, next);
            } else if (cur.hash == hash && entryKey == key) {
                unlinkNode(index, prev, cur, next);
                return;
            } else {
                prev = cur;
            }
            cur = next;
        }
    }

    /** Synchronously drains both reference queues and unlinks owned entries. */
    void expunge() {
        Reference<?> ref;
        while ((ref = keyQueue.poll()) != null) {
            if (ref instanceof Entry entry) {
                unlinkEntry(entry);
            }
        }
        while ((ref = secondaryQueue.poll()) != null) {
            if (ref instanceof SecondaryRef secondaryRef
                    && secondaryRef.entry.value != null
                    && secondaryRef.entry.secondaryRef == secondaryRef) {
                unlinkEntry(secondaryRef.entry);
            }
        }
    }

    /** Drains both queues and sweeps all buckets to remove any cleared entries. */
    void expungeAll() {
        expunge();
        if (size == 0) return;
        for (int index = 0; index < table.length; index++) {
            Entry prev = null;
            Entry cur = table[index];
            while (cur != null) {
                final Entry next = cur.next;
                if (cur.get() == null || cur.value == null || cur.isSecondaryCleared()) {
                    unlinkNode(index, prev, cur, next);
                } else {
                    prev = cur;
                }
                cur = next;
            }
        }
    }

    /** Evicts every entry, resets {@link #size()} to zero, and drains both reference queues. */
    void clear() {
        for (int index = 0; index < table.length; index++) {
            Entry cur = table[index];
            table[index] = null;
            while (cur != null) {
                final Entry next = cur.next;
                evictEntry(cur);
                cur = next;
            }
        }
        size = 0;
        while (keyQueue.poll() != null) {
            // Drain stale key references after clearing the table.
        }
        while (secondaryQueue.poll() != null) {
            // Drain stale secondary references after clearing the table.
        }
    }

    private void grow() {
        final Entry[] previous = table;
        final Entry[] nextTable = new Entry[previous.length * 2];
        int liveCount = 0;
        for (int index = 0; index < previous.length; index++) {
            Entry cur = previous[index];
            previous[index] = null;
            while (cur != null) {
                final Entry next = cur.next;
                if (cur.get() == null || cur.value == null || cur.isSecondaryCleared()) {
                    evictEntry(cur);
                } else {
                    final int bucket = bucketIndex(cur.hash, nextTable.length);
                    cur.next = nextTable[bucket];
                    nextTable[bucket] = cur;
                    liveCount++;
                }
                cur = next;
            }
        }
        table = nextTable;
        size = liveCount;
    }

    private void unlinkEntry(final Entry target) {
        final int index = bucketIndex(target.hash, table.length);
        Entry prev = null;
        Entry cur = table[index];
        while (cur != null) {
            final Entry next = cur.next;
            if (cur == target) {
                unlinkNode(index, prev, cur, next);
                return;
            }
            prev = cur;
            cur = next;
        }
    }

    private void unlinkNode(final int index, final Entry prev, final Entry cur, final Entry next) {
        if (prev == null) {
            table[index] = next;
        } else {
            prev.next = next;
        }
        evictEntry(cur);
        size = size - 1;
    }

    private void evictEntry(final Entry entry) {
        final Object value = entry.value;
        entry.clearSecondary();
        entry.value = null;
        entry.next = null;
        entry.clear();
        if (value != null && onEvict != null) {
            onEvict.accept(valueType.cast(value));
        }
    }

    private static int bucketIndex(final int identityHash, final int tableLength) {
        return (identityHash ^ (identityHash >>> 16)) & (tableLength - 1);
    }

    private static boolean isPowerOfTwo(final int value) {
        return (value & (value - 1)) == 0;
    }

    private static final class Entry extends WeakReference<Object> {
        final int hash;
        Object value;
        SecondaryRef secondaryRef;
        Entry next;

        Entry(final Object key, final int hash, final ReferenceQueue<Object> queue, final Entry next) {
            super(key, queue);
            this.hash = hash;
            this.next = next;
        }

        boolean isSecondaryCleared() {
            final SecondaryRef ref = secondaryRef;
            return ref == null || ref.get() == null;
        }

        void replaceSecondary(final Object newSecondary, final ReferenceQueue<Object> queue) {
            clearSecondary();
            this.secondaryRef = new SecondaryRef(newSecondary, queue, this);
        }

        void clearSecondary() {
            final SecondaryRef ref = secondaryRef;
            if (ref != null) {
                ref.clear();
                secondaryRef = null;
            }
        }
    }

    /** Weak reference to an entry's secondary target, bound to its owning {@link Entry}. */
    static final class SecondaryRef extends WeakReference<Object> {
        final Entry entry;

        SecondaryRef(final Object secondary, final ReferenceQueue<Object> queue, final Entry entry) {
            super(secondary, queue);
            this.entry = entry;
        }
    }
}
