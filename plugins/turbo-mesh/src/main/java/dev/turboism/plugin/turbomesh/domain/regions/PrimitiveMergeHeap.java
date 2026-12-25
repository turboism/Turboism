package dev.turboism.plugin.turbomesh.domain.regions;

import java.util.Arrays;

/**
 * Primitive-array binary min-heap for deterministic merge candidates ordered by {@code (weight, a, b)}.
 *
 * <p>Avoids per-candidate object allocation in the region merge loop while preserving the exact
 * tie-breaking order of {@code Double.compare(weight)} followed by ascending region indices.</p>
 */
final class PrimitiveMergeHeap {

    private static final int MIN_CAPACITY = 16;

    private double[] weights;
    private int[] firsts;
    private int[] seconds;
    private int size;

    /**
     * Creates a min-heap with the requested initial capacity.
     *
     * @param initialCapacity anticipated number of queued merge entries
     */
    PrimitiveMergeHeap(final int initialCapacity) {
        final int capacity = Math.max(MIN_CAPACITY, initialCapacity);
        this.weights = new double[capacity];
        this.firsts = new int[capacity];
        this.seconds = new int[capacity];
    }

    /** Returns {@code true} when the heap holds no entries. */
    boolean isEmpty() {
        return size == 0;
    }

    /** Returns the current number of entries in the heap. */
    int size() {
        return size;
    }

    /**
     * Inserts a merge candidate into the heap.
     *
     * @param weight dissimilarity weight of the pair
     * @param a smaller region index
     * @param b larger region index
     */
    void push(final double weight, final int a, final int b) {
        if (size == weights.length) {
            grow();
        }
        int index = size++;
        weights[index] = weight;
        firsts[index] = a;
        seconds[index] = b;
        siftUp(index);
    }

    /** Returns the weight of the minimum entry without removing it. */
    double peekWeight() {
        return weights[0];
    }

    /** Returns the first region index of the minimum entry without removing it. */
    int peekA() {
        return firsts[0];
    }

    /** Returns the second region index of the minimum entry without removing it. */
    int peekB() {
        return seconds[0];
    }

    /** Removes the minimum entry from the heap. */
    void pop() {
        size--;
        if (size > 0) {
            weights[0] = weights[size];
            firsts[0] = firsts[size];
            seconds[0] = seconds[size];
            siftDown(0);
        }
    }

    /** Empties the heap. */
    void clear() {
        size = 0;
    }

    private void siftUp(int index) {
        final double w = weights[index];
        final int a = firsts[index];
        final int b = seconds[index];
        while (index > 0) {
            final int parent = (index - 1) >>> 1;
            if (!isLess(w, a, b, weights[parent], firsts[parent], seconds[parent])) {
                break;
            }
            weights[index] = weights[parent];
            firsts[index] = firsts[parent];
            seconds[index] = seconds[parent];
            index = parent;
        }
        weights[index] = w;
        firsts[index] = a;
        seconds[index] = b;
    }

    private void siftDown(int index) {
        final double w = weights[index];
        final int a = firsts[index];
        final int b = seconds[index];
        final int half = size >>> 1;
        while (index < half) {
            int child = (index << 1) + 1;
            final int right = child + 1;
            if (right < size
                    && isLess(
                            weights[right],
                            firsts[right],
                            seconds[right],
                            weights[child],
                            firsts[child],
                            seconds[child])) {
                child = right;
            }
            if (!isLess(weights[child], firsts[child], seconds[child], w, a, b)) {
                break;
            }
            weights[index] = weights[child];
            firsts[index] = firsts[child];
            seconds[index] = seconds[child];
            index = child;
        }
        weights[index] = w;
        firsts[index] = a;
        seconds[index] = b;
    }

    private static boolean isLess(
            final double w1, final int a1, final int b1, final double w2, final int a2, final int b2) {
        final int byWeight = Double.compare(w1, w2);
        if (byWeight != 0) {
            return byWeight < 0;
        }
        if (a1 != a2) {
            return a1 < a2;
        }
        return b1 < b2;
    }

    private void grow() {
        final int newCapacity = weights.length << 1;
        weights = Arrays.copyOf(weights, newCapacity);
        firsts = Arrays.copyOf(firsts, newCapacity);
        seconds = Arrays.copyOf(seconds, newCapacity);
    }
}
