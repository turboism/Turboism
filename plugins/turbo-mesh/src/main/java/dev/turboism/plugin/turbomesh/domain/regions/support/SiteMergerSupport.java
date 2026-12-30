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

        public RejectedStore(final int siteCount) {
            this.watchers = new IntList[siteCount];
        }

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

        public IntList(final int initialCapacity) {
            this.data = new int[initialCapacity];
        }

        public int size() {
            return size;
        }

        public int get(final int index) {
            return data[index];
        }

        public void add(final int value) {
            if (size == data.length) {
                data = Arrays.copyOf(data, Math.max(4, data.length * 2));
            }
            data[size++] = value;
        }

        public void clear() {
            size = 0;
        }

        public boolean contains(final int value) {
            for (int i = 0; i < size; i++) {
                if (data[i] == value) {
                    return true;
                }
            }
            return false;
        }

        public void removeSwap(final int value) {
            for (int i = 0; i < size; i++) {
                if (data[i] == value) {
                    data[i] = data[--size];
                    return;
                }
            }
        }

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
