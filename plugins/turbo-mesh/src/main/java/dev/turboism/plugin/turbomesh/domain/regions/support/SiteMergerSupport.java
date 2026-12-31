package dev.turboism.plugin.turbomesh.domain.regions.support;

import java.util.Arrays;
import java.util.PriorityQueue;

/**
 * Internal primitive list, candidate pair, and watcher store used by {@code SiteMerger}.
 */
public final class SiteMergerSupport {

    private SiteMergerSupport() {}

    /** Deterministic priority-queue entry with cached squared distance and endpoint versions. */
    public record CandidatePair(int a, int b, double distSq, int versionA, int versionB)
            implements Comparable<CandidatePair> {

        @Override
        public int compareTo(final CandidatePair other) {
            int cmp = Double.compare(this.distSq, other.distSq);
            if (cmp != 0) {
                return cmp;
            }
            cmp = Integer.compare(this.a, other.a);
            if (cmp != 0) {
                return cmp;
            }
            return Integer.compare(this.b, other.b);
        }
    }

    /** Event-driven watcher store that re-enqueues rejected pairs only when watched vertices change. */
    public static final class RejectedStore {
        private int[] pairA = new int[64];
        private int[] pairB = new int[64];
        private int[] pairVerA = new int[64];
        private int[] pairVerB = new int[64];
        private boolean[] pairActive = new boolean[64];
        private int count;
        private final IntList[] watchers;

        /**
         * Creates a watcher store sized for {@code siteCount} sites.
         *
         * @param siteCount total number of sites
         */
        public RejectedStore(final int siteCount) {
            this.watchers = new IntList[siteCount];
        }

        /**
         * Registers a rejected merge candidate to be woken when any involved vertex changes.
         *
         * @param a first site index
         * @param b second site index
         * @param verA version of site {@code a}
         * @param verB version of site {@code b}
         * @param adj adjacency lists per site
         * @param blockerU optional first blocking vertex index, or negative if none
         * @param blockerV optional second blocking vertex index, or negative if none
         */
        public void register(
                final int a,
                final int b,
                final int verA,
                final int verB,
                final IntList[] adj,
                final int blockerU,
                final int blockerV) {
            if (count == pairA.length) {
                final int next = pairA.length * 2;
                pairA = Arrays.copyOf(pairA, next);
                pairB = Arrays.copyOf(pairB, next);
                pairVerA = Arrays.copyOf(pairVerA, next);
                pairVerB = Arrays.copyOf(pairVerB, next);
                pairActive = Arrays.copyOf(pairActive, next);
            }
            final int id = count++;
            pairA[id] = a;
            pairB[id] = b;
            pairVerA[id] = verA;
            pairVerB[id] = verB;
            pairActive[id] = true;

            watch(a, id);
            watch(b, id);
            for (int i = 0; i < adj[a].size(); i++) {
                watch(adj[a].get(i), id);
            }
            for (int i = 0; i < adj[b].size(); i++) {
                watch(adj[b].get(i), id);
            }
            if (blockerU >= 0) {
                watch(blockerU, id);
            }
            if (blockerV >= 0) {
                watch(blockerV, id);
            }
        }

        private void watch(final int vertex, final int id) {
            IntList list = watchers[vertex];
            if (list == null) {
                list = new IntList(4);
                watchers[vertex] = list;
            } else if (list.size() > 0 && list.get(list.size() - 1) == id) {
                return;
            }
            list.add(id);
        }

        /**
         * Re-enqueues rejected pairs watching {@code vertex} if they remain valid and within range.
         *
         * @param vertex modified vertex index
         * @param xs site X coordinates
         * @param ys site Y coordinates
         * @param active site active flags
         * @param version site version counters
         * @param radiusSq squared merge radius threshold
         * @param queue candidate priority queue
         */
        public void wake(
                final int vertex,
                final double[] xs,
                final double[] ys,
                final boolean[] active,
                final int[] version,
                final double radiusSq,
                final PriorityQueue<CandidatePair> queue) {
            final IntList list = watchers[vertex];
            if (list == null || list.size() == 0) {
                return;
            }
            for (int i = 0; i < list.size(); i++) {
                final int id = list.get(i);
                if (!pairActive[id]) {
                    continue;
                }
                pairActive[id] = false;
                final int a = pairA[id];
                final int b = pairB[id];
                if (!active[a] || !active[b] || version[a] != pairVerA[id] || version[b] != pairVerB[id]) {
                    continue;
                }
                final double dx = xs[a] - xs[b];
                final double dy = ys[a] - ys[b];
                final double distSq = dx * dx + dy * dy;
                if (distSq < radiusSq) {
                    queue.add(new CandidatePair(a, b, distSq, version[a], version[b]));
                }
            }
            list.clear();
        }
    }

    /** Lightweight primitive int list to avoid boxing overhead in spatial buckets and adjacency lists. */
    public static final class IntList {
        private int[] data;
        private int size;

        /**
         * Creates a primitive int list with the given initial capacity.
         *
         * @param initialCapacity initial backing array length
         */
        public IntList(final int initialCapacity) {
            this.data = new int[initialCapacity];
        }

        /**
         * Returns the number of elements in this list.
         *
         * @return current element count
         */
        public int size() {
            return size;
        }

        /**
         * Returns the element at {@code index}.
         *
         * @param index 0-based element index
         * @return stored integer value
         */
        public int get(final int index) {
            return data[index];
        }

        /**
         * Appends {@code value} to the end of this list.
         *
         * @param value integer to append
         */
        public void add(final int value) {
            if (size == data.length) {
                data = Arrays.copyOf(data, Math.max(4, data.length * 2));
            }
            data[size++] = value;
        }

        /** Removes all elements from this list. */
        public void clear() {
            size = 0;
        }

        /**
         * Returns whether this list contains {@code value}.
         *
         * @param value integer to search for
         * @return {@code true} if present
         */
        public boolean contains(final int value) {
            for (int i = 0; i < size; i++) {
                if (data[i] == value) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Removes the first occurrence of {@code value} in O(1) by swapping with the tail element.
         *
         * @param value integer to remove
         */
        public void removeSwap(final int value) {
            for (int i = 0; i < size; i++) {
                if (data[i] == value) {
                    data[i] = data[--size];
                    return;
                }
            }
        }

        /**
         * Replaces the first occurrence of {@code oldValue} with {@code newValue}.
         *
         * @param oldValue value to find
         * @param newValue replacement value
         */
        public void replaceFirst(final int oldValue, final int newValue) {
            for (int i = 0; i < size; i++) {
                if (data[i] == oldValue) {
                    data[i] = newValue;
                    return;
                }
            }
        }
    }
}
