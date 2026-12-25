package dev.turboism.plugin.turbomesh.domain.regions;

import java.util.Arrays;

/**
 * Compact open-addressing set of positive region labels without boxing.
 *
 * <p>{@code 0} is reserved as the empty-slot sentinel because region labels are strictly positive.
 * Removals compact probe chains via backward-shift deletion so repeated merges never leave
 * tombstones.</p>
 */
final class PrimitiveIntSet {

    private static final int INITIAL_CAPACITY = 8;
    private static final double MAX_LOAD_FACTOR = 0.65;

    private int[] table;
    private int mask;
    private int size;
    private int resizeThreshold;

    /** Creates an empty set with a small initial table suitable for planar region degrees. */
    PrimitiveIntSet() {
        this.table = new int[INITIAL_CAPACITY];
        this.mask = INITIAL_CAPACITY - 1;
        this.resizeThreshold = (int) (INITIAL_CAPACITY * MAX_LOAD_FACTOR);
    }

    /** Returns the number of stored elements. */
    int size() {
        return size;
    }

    /** Returns the backing table length for zero-allocation slot iteration. */
    int capacity() {
        return table.length;
    }

    /**
     * Returns the element stored at {@code slot}, or {@code 0} when the slot is empty.
     *
     * @param slot backing slot index in {@code [0, capacity())}
     * @return positive label at {@code slot}, or {@code 0} if unoccupied
     */
    int entryAt(final int slot) {
        return table[slot];
    }

    /**
     * Inserts {@code value} if not already present.
     *
     * @param value positive region label
     * @return {@code true} if the set changed
     */
    boolean add(final int value) {
        int slot = mix32(value) & mask;
        while (true) {
            final int existing = table[slot];
            if (existing == value) {
                return false;
            }
            if (existing == 0) {
                table[slot] = value;
                size++;
                if (size >= resizeThreshold) {
                    rehash(table.length << 1);
                }
                return true;
            }
            slot = (slot + 1) & mask;
        }
    }

    /**
     * Tests membership of {@code value}.
     *
     * @param value positive region label
     * @return {@code true} if {@code value} is stored in this set
     */
    boolean contains(final int value) {
        if (size == 0 || value == 0) {
            return false;
        }
        int slot = mix32(value) & mask;
        while (true) {
            final int existing = table[slot];
            if (existing == value) {
                return true;
            }
            if (existing == 0) {
                return false;
            }
            slot = (slot + 1) & mask;
        }
    }

    /**
     * Removes {@code value} if present, compacting the probe chain via backward-shift deletion.
     *
     * @param value positive region label
     * @return {@code true} if {@code value} was removed
     */
    boolean remove(final int value) {
        if (size == 0 || value == 0) {
            return false;
        }
        int slot = mix32(value) & mask;
        while (true) {
            final int existing = table[slot];
            if (existing == 0) {
                return false;
            }
            if (existing == value) {
                size--;
                int hole = slot;
                int next = (hole + 1) & mask;
                while (table[next] != 0) {
                    final int ideal = mix32(table[next]) & mask;
                    if (((hole - ideal) & mask) < ((next - ideal) & mask)) {
                        table[hole] = table[next];
                        hole = next;
                    }
                    next = (next + 1) & mask;
                }
                table[hole] = 0;
                return true;
            }
            slot = (slot + 1) & mask;
        }
    }

    /** Removes all elements from this set. */
    void clear() {
        if (size > 0) {
            Arrays.fill(table, 0);
            size = 0;
        }
    }

    private void rehash(final int newCapacity) {
        final int[] oldTable = table;
        final int[] newTable = new int[newCapacity];
        final int newMask = newCapacity - 1;
        for (final int value : oldTable) {
            if (value == 0) {
                continue;
            }
            int slot = mix32(value) & newMask;
            while (newTable[slot] != 0) {
                slot = (slot + 1) & newMask;
            }
            newTable[slot] = value;
        }
        this.table = newTable;
        this.mask = newMask;
        this.resizeThreshold = Math.max(1, (int) (newCapacity * MAX_LOAD_FACTOR));
    }

    private static int mix32(int x) {
        x ^= x >>> 16;
        x *= 0x7feb352d;
        x ^= x >>> 15;
        x *= 0x846ca68b;
        return x ^ (x >>> 16);
    }
}
