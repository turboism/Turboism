package dev.turboism.plugin.turbomesh.domain.regions.support;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Absorbs thin transition ribbons and outline slivers into neighbouring thicker regions along
 * the colour-weighted midline so each colour transition or stroke emits one clean seam.
 */
public final class ThinSliverAbsorber {

    private static final double WEIGHT_DRIFT_EPS = 1.0e-8;
    private static final int SLIVER_MAX_DEPTH = 1;
    private static final int TRANSITION_RIBBON_MAX_DEPTH = 2;
    private static final int SLIVER_HOST_DEPTH_MARGIN = 2;
    private static final double TRANSITION_COLINEARITY = 1.25;
    private static final double MIN_TRANSITION_SPAN_LAB = 8.0;
    private static final double SLIVER_COLOUR_AFFINITY = 0.08;
    private static final int MAX_SLIVER_PASSES = 4;

    private ThinSliverAbsorber() {}

    /**
     * Repeatedly absorbs thin slivers into thicker neighbouring regions.
     *
     * @param labels region labels
     * @param lab interleaved CIELAB buffer
     * @param width image width
     * @param height image height
     * @return compacted region labels after sliver absorption
     */
    public static int[] absorbThinSlivers(final int[] labels, final float[] lab, final int width, final int height) {
        int[] current = labels;
        for (int pass = 0; pass < MAX_SLIVER_PASSES; pass++) {
            final int[] next = absorbThinSliversOnce(current, lab, width, height);
            if (next == current) {
                break;
            }
            current = next;
        }
        return current;
    }

    private static int maxLabel(final int[] labels) {
        int max = 0;
        for (final int label : labels) {
            if (label > max) {
                max = label;
            }
        }
        return max;
    }

    private static int[] absorbThinSliversOnce(
            final int[] labels, final float[] lab, final int width, final int height) {
        final int maxLabel = maxLabel(labels);
        if (maxLabel <= 1) {
            return labels;
        }
        final int cells = labels.length;
        final int[] depth = new int[cells];
        final ArrayDeque<Integer> bfs = new ArrayDeque<>();
        final long[] area = new long[maxLabel + 1];
        final double[] meanL = new double[maxLabel + 1];
        final double[] meanA = new double[maxLabel + 1];
        final double[] meanB = new double[maxLabel + 1];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int cell = y * width + x;
                final int label = labels[cell];
                if (label == 0) {
                    continue;
                }
                area[label]++;
                meanL[label] += lab[3 * cell];
                meanA[label] += lab[3 * cell + 1];
                meanB[label] += lab[3 * cell + 2];
                if (isRegionBorder(labels, width, height, x, y, label)) {
                    depth[cell] = 1;
                    bfs.add(cell);
                }
            }
        }
        final int[] maxDepth = new int[maxLabel + 1];
        while (!bfs.isEmpty()) {
            final int cell = bfs.poll();
            final int label = labels[cell];
            final int d = depth[cell];
            if (d > maxDepth[label]) {
                maxDepth[label] = d;
            }
            final int x = cell % width;
            final int y = cell / width;
            if (x > 0) relaxDepth(labels, depth, bfs, cell - 1, label, d + 1);
            if (x + 1 < width) relaxDepth(labels, depth, bfs, cell + 1, label, d + 1);
            if (y > 0) relaxDepth(labels, depth, bfs, cell - width, label, d + 1);
            if (y + 1 < height) relaxDepth(labels, depth, bfs, cell + width, label, d + 1);
        }
        for (int label = 1; label <= maxLabel; label++) {
            if (area[label] > 0) {
                meanL[label] /= area[label];
                meanA[label] /= area[label];
                meanB[label] /= area[label];
            }
        }
        final List<Set<Integer>> thickerHosts = new ArrayList<>(maxLabel + 1);
        for (int i = 0; i <= maxLabel; i++) {
            thickerHosts.add(new HashSet<>());
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int cell = y * width + x;
                final int a = labels[cell];
                if (a == 0) {
                    continue;
                }
                if (x + 1 < width) {
                    recordThickerHost(a, labels[cell + 1], maxDepth, area, thickerHosts);
                }
                if (y + 1 < height) {
                    recordThickerHost(a, labels[cell + width], maxDepth, area, thickerHosts);
                }
            }
        }
        final boolean[] sliver = new boolean[maxLabel + 1];
        boolean anySliver = false;
        for (int label = 1; label <= maxLabel; label++) {
            if (area[label] == 0 || thickerHosts.get(label).isEmpty()) {
                continue;
            }
            final boolean ultraThin = maxDepth[label] <= SLIVER_MAX_DEPTH + 1;
            final boolean transitionRibbon = maxDepth[label] <= TRANSITION_RIBBON_MAX_DEPTH + 1
                    && isColourTransitionRibbon(label, thickerHosts.get(label), meanL, meanA, meanB);
            if (ultraThin || transitionRibbon) {
                sliver[label] = true;
                anySliver = true;
            }
        }
        if (!anySliver) {
            return labels;
        }
        final int[] out = labels.clone();
        final double[] bestCost = new double[cells];
        final PriorityQueue<SliverStep> queue = new PriorityQueue<>();
        for (int i = 0; i < cells; i++) {
            if (sliver[labels[i]]) {
                out[i] = 0;
                bestCost[i] = Double.POSITIVE_INFINITY;
            }
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int cell = y * width + x;
                final int host = labels[cell];
                if (host == 0 || sliver[host]) {
                    continue;
                }
                if (x > 0)
                    seedSliverNeighbour(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell - 1, host);
                if (x + 1 < width)
                    seedSliverNeighbour(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell + 1, host);
                if (y > 0)
                    seedSliverNeighbour(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell - width, host);
                if (y + 1 < height)
                    seedSliverNeighbour(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell + width, host);
            }
        }
        while (!queue.isEmpty()) {
            final SliverStep step = queue.poll();
            final int cell = step.cell();
            if (step.cost() > bestCost[cell] + WEIGHT_DRIFT_EPS) {
                continue;
            }
            final int host = step.label();
            out[cell] = host;
            final int x = cell % width;
            final int y = cell / width;
            if (x > 0)
                relaxSliver(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell - 1, host, step.cost());
            if (x + 1 < width)
                relaxSliver(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell + 1, host, step.cost());
            if (y > 0)
                relaxSliver(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell - width, host, step.cost());
            if (y + 1 < height)
                relaxSliver(labels, sliver, bestCost, queue, lab, meanL, meanA, meanB, cell + width, host, step.cost());
        }
        for (int i = 0; i < cells; i++) {
            if (sliver[labels[i]] && out[i] == 0) {
                out[i] = labels[i];
            }
        }
        return compactPositiveLabels(out, maxLabel);
    }

    private static boolean isRegionBorder(
            final int[] labels, final int width, final int height, final int x, final int y, final int label) {
        if (x == 0 || y == 0 || x + 1 == width || y + 1 == height) {
            return true;
        }
        final int cell = y * width + x;
        return labels[cell - 1] != label
                || labels[cell + 1] != label
                || labels[cell - width] != label
                || labels[cell + width] != label;
    }

    private static void relaxDepth(
            final int[] labels,
            final int[] depth,
            final ArrayDeque<Integer> bfs,
            final int neighbour,
            final int label,
            final int nextDepth) {
        if (labels[neighbour] == label && depth[neighbour] == 0) {
            depth[neighbour] = nextDepth;
            bfs.add(neighbour);
        }
    }

    private static void recordThickerHost(
            final int a, final int b, final int[] maxDepth, final long[] area, final List<Set<Integer>> thickerHosts) {
        if (a == b || b == 0) {
            return;
        }
        if (maxDepth[b] >= maxDepth[a] + SLIVER_HOST_DEPTH_MARGIN && area[b] > area[a]) {
            thickerHosts.get(a).add(b);
        }
        if (maxDepth[a] >= maxDepth[b] + SLIVER_HOST_DEPTH_MARGIN && area[a] > area[b]) {
            thickerHosts.get(b).add(a);
        }
    }

    private static boolean isColourTransitionRibbon(
            final int label,
            final Set<Integer> hosts,
            final double[] meanL,
            final double[] meanA,
            final double[] meanB) {
        if (hosts.size() < 2) {
            return false;
        }
        final int[] hostList = new int[hosts.size()];
        int count = 0;
        for (final int host : hosts) {
            hostList[count++] = host;
        }
        for (int i = 0; i < count; i++) {
            final int first = hostList[i];
            for (int j = i + 1; j < count; j++) {
                final int second = hostList[j];
                final double hostSpan = meanDistance(first, second, meanL, meanA, meanB);
                if (hostSpan < MIN_TRANSITION_SPAN_LAB) {
                    continue;
                }
                final double distFirst = meanDistance(label, first, meanL, meanA, meanB);
                final double distSecond = meanDistance(label, second, meanL, meanA, meanB);
                if (distFirst + distSecond <= TRANSITION_COLINEARITY * hostSpan) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double meanDistance(
            final int first, final int second, final double[] meanL, final double[] meanA, final double[] meanB) {
        final double dl = meanL[first] - meanL[second];
        final double da = meanA[first] - meanA[second];
        final double db = meanB[first] - meanB[second];
        return Math.sqrt(dl * dl + da * da + db * db);
    }

    private static void seedSliverNeighbour(
            final int[] labels,
            final boolean[] sliver,
            final double[] bestCost,
            final PriorityQueue<SliverStep> queue,
            final float[] lab,
            final double[] meanL,
            final double[] meanA,
            final double[] meanB,
            final int neighbour,
            final int host) {
        if (!sliver[labels[neighbour]]) {
            return;
        }
        final double cost =
                1.0 + SLIVER_COLOUR_AFFINITY * labToMean(lab, neighbour, meanL[host], meanA[host], meanB[host]);
        if (cost < bestCost[neighbour]) {
            bestCost[neighbour] = cost;
            queue.add(new SliverStep(cost, neighbour, host));
        }
    }

    private static void relaxSliver(
            final int[] labels,
            final boolean[] sliver,
            final double[] bestCost,
            final PriorityQueue<SliverStep> queue,
            final float[] lab,
            final double[] meanL,
            final double[] meanA,
            final double[] meanB,
            final int neighbour,
            final int host,
            final double baseCost) {
        if (!sliver[labels[neighbour]]) {
            return;
        }
        final double cost = baseCost
                + 1.0
                + SLIVER_COLOUR_AFFINITY * labToMean(lab, neighbour, meanL[host], meanA[host], meanB[host]);
        if (cost < bestCost[neighbour]) {
            bestCost[neighbour] = cost;
            queue.add(new SliverStep(cost, neighbour, host));
        }
    }

    private static double labToMean(final float[] lab, final int cell, final double l, final double a, final double b) {
        final double dl = lab[3 * cell] - l;
        final double da = lab[3 * cell + 1] - a;
        final double db = lab[3 * cell + 2] - b;
        return Math.sqrt(dl * dl + da * da + db * db);
    }

    private static int[] compactPositiveLabels(final int[] labels, final int maxLabel) {
        final int[] rank = new int[maxLabel + 1];
        int next = 1;
        for (final int label : labels) {
            if (label > 0 && rank[label] == 0) {
                rank[label] = next++;
            }
        }
        final int[] out = new int[labels.length];
        for (int i = 0; i < labels.length; i++) {
            out[i] = rank[labels[i]];
        }
        return out;
    }

    private record SliverStep(double cost, int cell, int label) implements Comparable<SliverStep> {

        @Override
        public int compareTo(final SliverStep other) {
            final int byCost = Double.compare(cost, other.cost);
            if (byCost != 0) {
                return byCost;
            }
            final int byCell = Integer.compare(cell, other.cell);
            return byCell != 0 ? byCell : Integer.compare(label, other.label);
        }
    }
}
