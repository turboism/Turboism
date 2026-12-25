package dev.turboism.plugin.turbomesh.domain.regions;

/**
 * Open-addressing hash table mapping packed region-pair keys to accumulated border statistics.
 *
 * <p>Keys are non-zero packed {@code (low << 32) | high} pairs of positive region labels; {@code 0L}
 * marks an empty slot. Deletions use backward-shift compaction rather than tombstones so probe
 * chains stay short across heavy merge sequences.</p>
 */
final class PrimitiveBorderTable {

    private static final int MIN_CAPACITY = 16;
    private static final double MAX_LOAD_FACTOR = 0.65;

    private long[] keys;
    private double[] salienceSum;
    private double[] colourJumpSum;
    private long[] pixelCount;
    private int mask;
    private int size;
    private int resizeThreshold;

    /**
     * Creates a table sized for the given expected entry count.
     *
     * @param expectedEntries anticipated number of distinct region borders
     */
    PrimitiveBorderTable(final int expectedEntries) {
        final int capacity = tableCapacity(expectedEntries);
        this.keys = new long[capacity];
        this.salienceSum = new double[capacity];
        this.colourJumpSum = new double[capacity];
        this.pixelCount = new long[capacity];
        this.mask = capacity - 1;
        this.resizeThreshold = Math.max(1, (int) (capacity * MAX_LOAD_FACTOR));
    }

    /** Returns the number of stored border entries. */
    int size() {
        return size;
    }

    /**
     * Accumulates border statistics into the entry for {@code key}, inserting it if absent.
     *
     * @param key non-zero packed region pair key
     * @param salience crease salience contribution
     * @param colourJump CIELAB colour jump contribution
     * @param pixels pixel-pair count contribution
     */
    void add(final long key, final double salience, final double colourJump, final long pixels) {
        int slot = mix64(key) & mask;
        while (true) {
            final long existing = keys[slot];
            if (existing == key) {
                salienceSum[slot] += salience;
                colourJumpSum[slot] += colourJump;
                pixelCount[slot] += pixels;
                return;
            }
            if (existing == 0L) {
                keys[slot] = key;
                salienceSum[slot] = salience;
                colourJumpSum[slot] = colourJump;
                pixelCount[slot] = pixels;
                size++;
                if (size >= resizeThreshold) {
                    rehash(keys.length << 1);
                }
                return;
            }
            slot = (slot + 1) & mask;
        }
    }

    /**
     * Finds the internal slot index for {@code key}, or {@code -1} if absent.
     *
     * @param key non-zero packed region pair key
     * @return slot index for use with {@link #meanSalienceAt(int)} and {@link #meanColourJumpAt(int)}, or {@code -1}
     */
    int findSlot(final long key) {
        int slot = mix64(key) & mask;
        while (true) {
            final long existing = keys[slot];
            if (existing == key) {
                return slot;
            }
            if (existing == 0L) {
                return -1;
            }
            slot = (slot + 1) & mask;
        }
    }

    /** Returns the mean crease salience stored at {@code slot}. */
    double meanSalienceAt(final int slot) {
        final long pixels = pixelCount[slot];
        return pixels == 0L ? 0.0 : salienceSum[slot] / pixels;
    }

    /** Returns the mean CIELAB colour jump stored at {@code slot}. */
    double meanColourJumpAt(final int slot) {
        final long pixels = pixelCount[slot];
        return pixels == 0L ? 0.0 : colourJumpSum[slot] / pixels;
    }

    /**
     * Removes {@code key} from the table if present.
     *
     * @param key non-zero packed region pair key
     * @return {@code true} if an entry was removed
     */
    boolean remove(final long key) {
        final int slot = findSlot(key);
        if (slot < 0) {
            return false;
        }
        removeAt(slot);
        return true;
    }

    /**
     * Removes {@code sourceKey} (if present) and merges its accumulated totals into {@code targetKey}.
     *
     * @param sourceKey packed border key to remove
     * @param targetKey packed border key receiving the merged statistics
     */
    void mergeFromAndRemove(final long sourceKey, final long targetKey) {
        final int slot = findSlot(sourceKey);
        if (slot < 0) {
            return;
        }
        final double salience = salienceSum[slot];
        final double colourJump = colourJumpSum[slot];
        final long pixels = pixelCount[slot];
        removeAt(slot);
        add(targetKey, salience, colourJump, pixels);
    }

    private void removeAt(final int slot) {
        size--;
        int hole = slot;
        int next = (hole + 1) & mask;
        while (keys[next] != 0L) {
            final int ideal = mix64(keys[next]) & mask;
            if (((hole - ideal) & mask) < ((next - ideal) & mask)) {
                keys[hole] = keys[next];
                salienceSum[hole] = salienceSum[next];
                colourJumpSum[hole] = colourJumpSum[next];
                pixelCount[hole] = pixelCount[next];
                hole = next;
            }
            next = (next + 1) & mask;
        }
        keys[hole] = 0L;
        salienceSum[hole] = 0.0;
        colourJumpSum[hole] = 0.0;
        pixelCount[hole] = 0L;
    }

    private void rehash(final int newCapacity) {
        final long[] oldKeys = keys;
        final double[] oldSalience = salienceSum;
        final double[] oldColourJump = colourJumpSum;
        final long[] oldPixels = pixelCount;
        final long[] newKeys = new long[newCapacity];
        final double[] newSalience = new double[newCapacity];
        final double[] newColourJump = new double[newCapacity];
        final long[] newPixels = new long[newCapacity];
        final int newMask = newCapacity - 1;
        for (int i = 0; i < oldKeys.length; i++) {
            final long key = oldKeys[i];
            if (key == 0L) {
                continue;
            }
            int slot = mix64(key) & newMask;
            while (newKeys[slot] != 0L) {
                slot = (slot + 1) & newMask;
            }
            newKeys[slot] = key;
            newSalience[slot] = oldSalience[i];
            newColourJump[slot] = oldColourJump[i];
            newPixels[slot] = oldPixels[i];
        }
        this.keys = newKeys;
        this.salienceSum = newSalience;
        this.colourJumpSum = newColourJump;
        this.pixelCount = newPixels;
        this.mask = newMask;
        this.resizeThreshold = Math.max(1, (int) (newCapacity * MAX_LOAD_FACTOR));
    }

    private static int tableCapacity(final int expectedEntries) {
        final int needed = Math.max(MIN_CAPACITY, (int) Math.ceil(expectedEntries / MAX_LOAD_FACTOR) + 1);
        final int highest = Integer.highestOneBit(needed - 1);
        return Math.max(MIN_CAPACITY, highest << 1);
    }

    /** SplitMix64 finalizer for low-collision linear probing of packed region-pair keys. */
    private static int mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return (int) (z ^ (z >>> 31));
    }
}
