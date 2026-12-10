package dev.turboism.plugin.turbomesh.domain.regions;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Nested texture regions over the alpha silhouette.
 *
 * <p>Stage one runs Felzenszwalb graph segmentation, which groups pixels that a cheap minimum
 * spanning cut keeps together. Stage two merges neighbouring regions by CIELAB mean colour with an
 * increasing threshold, which yields three strictly nested levels: every fine label belongs to
 * exactly one coarser label.</p>
 *
 * <p>Both stages weigh a crease salience field next to the colour difference. Line art of one to
 * three pixels of width therefore survives as a region border, while smooth airbrush shading still
 * merges into one region.</p>
 */
final class TextureRegionSegmenter {

    /** Felzenszwalb observation scale; the reference implementation divides it by the 8-bit range. */
    static final double GRAPH_SCALE = 50.0;

    /** Smoothing width applied before edge weights are taken. */
    static final double SMOOTHING_SIGMA = 0.6;

    /** Kernel truncation width in standard deviations. */
    static final double GAUSSIAN_TRUNCATE = 4.0;

    /** Minimum component size floor of the initial graph cut, in pixels. */
    static final int MIN_COMPONENT_FLOOR = 24;

    /** Minimum component size ceiling of the initial graph cut, in pixels. */
    static final int MIN_COMPONENT_CEILING = 80;

    /** Solid pixel divisor that scales initial component size to the artwork. */
    static final int COMPONENT_AREA_DIVISOR = 500;

    /** Floor of the small-region area threshold, in pixels. */
    static final int MIN_AREA_FLOOR_PIXELS = 24;

    /** Pixel area below which a fragment counts as raster noise and merges aggressively. */
    static final int MIN_NOISE_PIXELS = 24;

    /** Colour-distance multiplier of the finest merge level. */
    static final double FINE_THRESHOLD_SCALE = 0.60;

    /** Colour-distance multiplier of the coarsest merge level. */
    static final double COARSE_THRESHOLD_SCALE = 1.45;

    /** Divisor that makes below-noise fragments merge before their larger neighbours. */
    static final double SMALL_AREA_WEIGHT_DIVISOR = 1000.0;

    /** Gentle weight divisor for regions above noise floor yet below {@code minArea}. */
    static final double SUB_THRESHOLD_WEIGHT_DIVISOR = 4.0;

    /** Highest colour distance an 8-bit sRGB pair can reach after smoothing. */
    static final double COST_SPAN = Math.sqrt(3.0);

    /** Bucket count of the counting sort that orders graph edges by cost. */
    static final int COST_BUCKETS = 1 << 16;

    /** Queue weight drift above which a stale entry is re-queued instead of merged. */
    static final double WEIGHT_DRIFT_EPS = 1.0e-8;

    /** CIELAB gradient magnitude that counts as a fully salient colour edge. */
    static final double GRADIENT_SALIENCE_SCALE = 24.0;

    /** CIELAB crease response that counts as a fully salient line-art stroke. */
    static final double RIDGE_SALIENCE_SCALE = 18.0;

    /** Weight of the crease salience inside the pixel-pair cost of the graph cut. */
    static final double RIDGE_COST_WEIGHT = 0.65;

    /** CIELAB distance that a fully salient border adds to the merge dissimilarity. */
    static final double RIDGE_MERGE_WEIGHT = 16.0;

    /** Weight of direct border pixel colour jump relative to region mean difference. */
    static final double LOCAL_BORDER_COLOUR_WEIGHT = 0.85;

    /** Minimum border discontinuity (CIELAB jump or ridge barrier) for full region-mean separation. */
    static final double SMOOTH_BORDER_GATE = 2.5;

    /** Maximum 4-connected interior depth of a thin transition or outline sliver, in pixels. */
    static final int SLIVER_MAX_DEPTH = 1;

    /** Maximum 4-connected interior depth of a colour-blended transition ribbon, in pixels. */
    static final int TRANSITION_RIBBON_MAX_DEPTH = 2;

    /** Minimum interior depth margin by which a host region must exceed an absorbed sliver. */
    static final int SLIVER_HOST_DEPTH_MARGIN = 2;

    /** Maximum triangle-inequality ratio for a ribbon colour to count as a blend between two hosts. */
    static final double TRANSITION_COLINEARITY = 1.25;

    /** Minimum CIELAB separation between two hosts for an intermediate band to count as a transition. */
    static final double MIN_TRANSITION_SPAN_LAB = 8.0;

    /** CIELAB distance weight per pixel step when splitting a sliver between neighbouring regions. */
    static final double SLIVER_COLOUR_AFFINITY = 0.08;

    /** Maximum peeling passes to collapse stacked multi-strip colour-transition bands. */
    static final int MAX_SLIVER_PASSES = 4;

    /** Divisors of the Scharr kernel, which keeps the gradient on the 8-bit colour scale. */
    private static final double SCHARR_KERNEL_SUM = 32.0;

    /** Scharr weight of the taps next to the centre row or column. */
    private static final double SCHARR_NEAR_WEIGHT = 10.0;

    /** Scharr weight of the corner taps. */
    private static final double SCHARR_FAR_WEIGHT = 3.0;

    /** Stroke half widths of the crease detector; one to three pixels covers line-art strokes. */
    private static final int[] RIDGE_HALF_WIDTHS = {1, 2, 3};

    /** Normal directions of the crease detector, in degrees; four axes span every pixel row. */
    private static final double[] RIDGE_AXES_DEGREES = {0.0, 45.0, 90.0, 135.0};

    private static final double DEGREES_TO_RADIANS = Math.PI / 180.0;

    private static final int CHANNELS = 3;

    private static final int RIDGE_AXIS_COUNT = RIDGE_AXES_DEGREES.length;

    private TextureRegionSegmenter() {}

    /**
     * @param coarse coarsest level, {@code level == 1}
     * @param medium middle level
     * @param fine finest level, {@code level == 3}
     */
    record Levels(int[] coarse, int[] medium, int[] fine) {

        int[] level(final int level) {
            return switch (level) {
                case 1 -> coarse;
                case 2 -> medium;
                case 3 -> fine;
                default -> throw new IllegalArgumentException("level must be within 1..3 but was " + level);
            };
        }
    }

    /**
     * Segments the solid area into nested levels.
     *
     * @param minRegionRatio fraction of the solid area below which a region merges first
     * @param contrast base CIELAB distance of the middle merge level
     */
    static Levels segment(final RegionRaster raster, final double minRegionRatio, final double contrast) {
        final int width = raster.width();
        final int height = raster.height();
        final int solidCount = raster.solidCount();
        final float[] lab = raster.lab();
        final float[] salience = salience(lab, width, height);
        final int[] fine = absorbThinSlivers(
                segmentFine(raster, lab, salience, solidCount, minRegionRatio, contrast), lab, width, height);
        final int[] medium =
                absorbThinSlivers(merge(fine, lab, salience, width, height, contrast, 0), lab, width, height);
        final int[] coarse = absorbThinSlivers(
                merge(medium, lab, salience, width, height, contrast * COARSE_THRESHOLD_SCALE, 0), lab, width, height);
        return new Levels(coarse, medium, fine);
    }

    /** Segments only up to the requested hierarchy level to avoid redundant coarse merges. */
    static int[] segmentLevel(
            final RegionRaster raster, final double minRegionRatio, final double contrast, final int targetLevel) {
        if (targetLevel < 1 || targetLevel > RegionPlacementParams.LEVEL_COUNT) {
            throw new IllegalArgumentException("level must be within 1..3 but was " + targetLevel);
        }
        final int width = raster.width();
        final int height = raster.height();
        final int solidCount = raster.solidCount();
        final float[] lab = raster.lab();
        final float[] salience = salience(lab, width, height);
        final int[] fine = absorbThinSlivers(
                segmentFine(raster, lab, salience, solidCount, minRegionRatio, contrast), lab, width, height);
        if (targetLevel == 3) {
            return fine;
        }
        final int[] medium =
                absorbThinSlivers(merge(fine, lab, salience, width, height, contrast, 0), lab, width, height);
        if (targetLevel == 2) {
            return medium;
        }
        return absorbThinSlivers(
                merge(medium, lab, salience, width, height, contrast * COARSE_THRESHOLD_SCALE, 0), lab, width, height);
    }

    private static int[] segmentFine(
            final RegionRaster raster,
            final float[] lab,
            final float[] salience,
            final int solidCount,
            final double minRegionRatio,
            final double contrast) {
        final int width = raster.width();
        final int height = raster.height();
        final int minComponentSize =
                Math.max(MIN_COMPONENT_FLOOR, Math.min(MIN_COMPONENT_CEILING, solidCount / COMPONENT_AREA_DIVISOR));
        final int[] graph = felzenszwalb(raster.rgb(), salience, width, height, minComponentSize);
        final boolean[] mask = raster.mask();
        for (int i = 0; i < graph.length; i++) {
            // Region labels start at one so zero keeps one meaning: outside the silhouette.
            graph[i] = mask[i] ? graph[i] + 1 : 0;
        }
        final int[] autonomous = splitDisconnected(graph, width, height);
        final int minArea = Math.max(MIN_AREA_FLOOR_PIXELS, (int) (solidCount * minRegionRatio));
        return merge(autonomous, lab, salience, width, height, contrast * FINE_THRESHOLD_SCALE, minArea);
    }

    /**
     * Per-pixel crease salience in {@code [0, 1]}: the larger of the CIELAB Scharr gradient and the
     * dark or bright ridge response of a one to three pixel stroke.
     *
     * <p>Line art that a plain colour difference already separates gains a second, shape-based
     * barrier. Airbrush shading stays near zero, so its smooth ramp keeps merging.</p>
     */
    static float[] salience(final float[] lab, final int width, final int height) {
        final double[] axisX = new double[RIDGE_AXIS_COUNT];
        final double[] axisY = new double[RIDGE_AXIS_COUNT];
        for (int axis = 0; axis < RIDGE_AXIS_COUNT; axis++) {
            axisX[axis] = Math.cos(RIDGE_AXES_DEGREES[axis] * DEGREES_TO_RADIANS);
            axisY[axis] = Math.sin(RIDGE_AXES_DEGREES[axis] * DEGREES_TO_RADIANS);
        }
        final float[] out = new float[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int cell = y * width + x;
                final double gradient = gradientMagnitude(lab, width, height, x, y) / GRADIENT_SALIENCE_SCALE;
                final double ridge = ridgeResponse(lab, width, height, x, y, axisX, axisY) / RIDGE_SALIENCE_SCALE;
                out[cell] = (float) Math.min(1.0, Math.max(0.0, Math.max(gradient, ridge)));
            }
        }
        return out;
    }

    /** Scharr magnitude over the three CIELAB channels, in CIELAB units per pixel. */
    private static double gradientMagnitude(
            final float[] lab, final int width, final int height, final int x, final int y) {
        double sum = 0.0;
        for (int channel = 0; channel < CHANNELS; channel++) {
            double alongX = 0.0;
            double alongY = 0.0;
            for (int offsetY = -1; offsetY <= 1; offsetY++) {
                for (int offsetX = -1; offsetX <= 1; offsetX++) {
                    if (offsetX == 0 && offsetY == 0) {
                        continue;
                    }
                    final int column = Math.max(0, Math.min(width - 1, x + offsetX));
                    final int row = Math.max(0, Math.min(height - 1, y + offsetY));
                    final double weight = (offsetX == 0 || offsetY == 0) ? SCHARR_NEAR_WEIGHT : SCHARR_FAR_WEIGHT;
                    final double tapped = value(lab, column, row, width, channel) * weight;
                    alongX += tapped * offsetX;
                    alongY += tapped * offsetY;
                }
            }
            sum += (alongX * alongX + alongY * alongY) / (SCHARR_KERNEL_SUM * SCHARR_KERNEL_SUM);
        }
        return Math.sqrt(sum);
    }

    private static double value(final float[] lab, final int x, final int y, final int width, final int channel) {
        return lab[3 * (y * width + x) + channel];
    }

    /**
     * Larger of the dark and bright line response at one pixel, in CIELAB units.
     *
     * <p>The response needs a local extremum along the stroke normal at the tested half width, so
     * a plain step edge between two flat colours scores zero and cannot fake a stroke.</p>
     */
    private static double ridgeResponse(
            final float[] lab,
            final int width,
            final int height,
            final int x,
            final int y,
            final double[] axisX,
            final double[] axisY) {
        final double centre = value(lab, x, y, width, 0);
        double best = 0.0;
        for (int axis = 0; axis < RIDGE_AXIS_COUNT; axis++) {
            for (final int halfWidth : RIDGE_HALF_WIDTHS) {
                final double stepX = halfWidth * axisX[axis];
                final double stepY = halfWidth * axisY[axis];
                final double forward = sample(lab, width, height, x + stepX, y + stepY);
                final double backward = sample(lab, width, height, x - stepX, y - stepY);
                final double dark = Math.min(forward - centre, backward - centre);
                final double bright = Math.min(centre - forward, centre - backward);
                best = Math.max(best, Math.max(dark, bright));
            }
        }
        return best;
    }

    /** Bilinear luminance sample at a fractional pixel position; edges clamp to the border pixel. */
    private static double sample(final float[] lab, final int width, final int height, final double x, final double y) {
        final double clampedX = Math.max(0.0, Math.min(width - 1.0, x));
        final double clampedY = Math.max(0.0, Math.min(height - 1.0, y));
        final int left = (int) Math.floor(clampedX);
        final int top = (int) Math.floor(clampedY);
        final int right = Math.min(width - 1, left + 1);
        final int bottom = Math.min(height - 1, top + 1);
        final double fractionX = clampedX - left;
        final double fractionY = clampedY - top;
        final double upper =
                value(lab, left, top, width, 0) * (1.0 - fractionX) + value(lab, right, top, width, 0) * fractionX;
        final double lower = value(lab, left, bottom, width, 0) * (1.0 - fractionX)
                + value(lab, right, bottom, width, 0) * fractionX;
        return upper * (1.0 - fractionY) + lower * fractionY;
    }

    /**
     * Felzenszwalb minimum-spanning-cut segmentation over an 8-connected pixel graph.
     *
     * @return labels {@code 0..k-1} in root order, one per pixel
     */
    private static int[] felzenszwalb(
            final float[] rgb, final float[] salience, final int width, final int height, final int minComponentSize) {
        final float[][] planes = smoothedPlanes(rgb, width, height);
        final EdgeGrid grid = new EdgeGrid(planes, salience, width, height);
        final int pixels = width * height;
        final int[] parent = new int[pixels];
        final int[] size = new int[pixels];
        final double[] innerCost = new double[pixels];
        for (int i = 0; i < pixels; i++) {
            parent[i] = i;
            size[i] = 1;
        }
        final double scale = GRAPH_SCALE / 255.0;
        final int[] order = orderByCost(grid);
        for (final int edge : order) {
            final int rootA = DisjointSets.find(parent, grid.source(edge));
            final int rootB = DisjointSets.find(parent, grid.target(edge));
            if (rootA == rootB) {
                continue;
            }
            final double cost = grid.cost(edge);
            final double limitA = innerCost[rootA] + scale / size[rootA];
            final double limitB = innerCost[rootB] + scale / size[rootB];
            if (cost < Math.min(limitA, limitB)) {
                final int merged = join(parent, rootA, rootB);
                size[merged] = size[rootA] + size[rootB];
                innerCost[merged] = cost;
            }
        }
        for (final int edge : order) {
            final int rootA = DisjointSets.find(parent, grid.source(edge));
            final int rootB = DisjointSets.find(parent, grid.target(edge));
            if (rootA == rootB) {
                continue;
            }
            if (size[rootA] < minComponentSize || size[rootB] < minComponentSize) {
                final int merged = join(parent, rootA, rootB);
                size[merged] = size[rootA] + size[rootB];
            }
        }
        return compact(parent, pixels);
    }

    /** Splits pixels that share a label but touch only at a corner, keeping regions autonomous. */
    private static int[] splitDisconnected(final int[] labels, final int width, final int height) {
        final int[] out = new int[labels.length];
        final ArrayDeque<Integer> queue = new ArrayDeque<>();
        int next = 0;
        for (int start = 0; start < labels.length; start++) {
            if (out[start] != 0 || labels[start] == 0) {
                continue;
            }
            final int label = labels[start];
            next++;
            out[start] = next;
            queue.add(start);
            while (!queue.isEmpty()) {
                final int cell = queue.poll();
                final int x = cell % width;
                final int y = cell / width;
                if (x > 0) {
                    visit(labels, out, queue, cell - 1, label, next);
                }
                if (x + 1 < width) {
                    visit(labels, out, queue, cell + 1, label, next);
                }
                if (y > 0) {
                    visit(labels, out, queue, cell - width, label, next);
                }
                if (y + 1 < height) {
                    visit(labels, out, queue, cell + width, label, next);
                }
            }
        }
        return out;
    }

    private static void visit(
            final int[] labels,
            final int[] out,
            final ArrayDeque<Integer> queue,
            final int cell,
            final int label,
            final int assigned) {
        if (out[cell] == 0 && labels[cell] == label) {
            out[cell] = assigned;
            queue.add(cell);
        }
    }

    /**
     * Agglomerates neighbouring labels whose CIELAB mean distance stays under the threshold.
     *
     * <p>The dissimilarity of two labels adds the mean crease salience of the pixels they share, so
     * a drawn line survives the coarsest level while a smooth shading ramp still merges.</p>
     *
     * @param minArea regions below this pixel count merge first, at a reduced weight
     */
    private static int[] merge(
            final int[] labels,
            final float[] lab,
            final float[] salience,
            final int width,
            final int height,
            final double threshold,
            final int minArea) {
        final int labelCount = RegionArrays.maxLabel(labels) + 1;
        final long[] counts = new long[labelCount];
        final double[] sumL = new double[labelCount];
        final double[] sumA = new double[labelCount];
        final double[] sumB = new double[labelCount];
        for (int i = 0; i < labels.length; i++) {
            final int label = labels[i];
            counts[label]++;
            sumL[label] += lab[3 * i];
            sumA[label] += lab[3 * i + 1];
            sumB[label] += lab[3 * i + 2];
        }
        final List<Set<Integer>> adjacency = new ArrayList<>(labelCount);
        for (int i = 0; i < labelCount; i++) {
            adjacency.add(new HashSet<>());
        }
        final Map<Long, Border> borders = new HashMap<>();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int cell = y * width + x;
                if (x + 1 < width) {
                    collect(adjacency, borders, labels, lab, salience, cell, cell + 1);
                }
                if (y + 1 < height) {
                    collect(adjacency, borders, labels, lab, salience, cell, cell + width);
                }
            }
        }
        final int[] parent = new int[labelCount];
        for (int i = 0; i < labelCount; i++) {
            parent[i] = i;
        }
        final PriorityQueue<Merge> queue = new PriorityQueue<>();
        for (int a = 1; a < labelCount; a++) {
            for (final int b : adjacency.get(a)) {
                if (a < b) {
                    queue.add(new Merge(weight(a, b, counts, sumL, sumA, sumB, borders, minArea), a, b));
                }
            }
        }
        while (!queue.isEmpty()) {
            final Merge candidate = queue.poll();
            final int a = candidate.a();
            final int b = candidate.b();
            if (parent[a] != a || parent[b] != b || !adjacency.get(a).contains(b)) {
                continue;
            }
            final double current = weight(a, b, counts, sumL, sumA, sumB, borders, minArea);
            if (Math.abs(candidate.weight() - current) > WEIGHT_DRIFT_EPS) {
                queue.add(new Merge(current, a, b));
                continue;
            }
            if (current > threshold) {
                queue.clear();
                break;
            }
            parent[b] = a;
            counts[a] += counts[b];
            sumL[a] += sumL[b];
            sumA[a] += sumA[b];
            sumB[a] += sumB[b];
            final Set<Integer> neighbours = new HashSet<>(adjacency.get(a));
            neighbours.addAll(adjacency.get(b));
            neighbours.remove(a);
            neighbours.remove(b);
            adjacency.set(a, neighbours);
            for (final int neighbour : neighbours) {
                adjacency.get(neighbour).remove(b);
                adjacency.get(neighbour).remove(a);
                adjacency.get(neighbour).add(a);
                borders.put(
                        pairKey(a, neighbour),
                        Border.merge(borders.remove(pairKey(b, neighbour)), borders.get(pairKey(a, neighbour))));
                queue.add(new Merge(
                        weight(a, neighbour, counts, sumL, sumA, sumB, borders, minArea),
                        Math.min(a, neighbour),
                        Math.max(a, neighbour)));
            }
        }
        return relabel(labels, parent);
    }

    /**
     * Records one adjacent pixel pair for the merge graph.
     *
     * <p>The pair contributes peak crease salience and direct CIELAB jump so drawn lines and sharp
     * local boundaries stay visible even across shaded regions.</p>
     */
    private static void collect(
            final List<Set<Integer>> adjacency,
            final Map<Long, Border> borders,
            final int[] labels,
            final float[] lab,
            final float[] salience,
            final int first,
            final int second) {
        final int low = Math.min(labels[first], labels[second]);
        final int high = Math.max(labels[first], labels[second]);
        if (low == high) {
            return;
        }
        link(adjacency, low, high);
        if (low == 0) {
            return;
        }
        final double pairSalience = Math.max(salience[first], salience[second]);
        final double pairColour = labDistance(lab, first, second);
        borders.merge(pairKey(low, high), new Border(pairSalience, pairColour, 1L), Border::merge);
    }

    private static double labDistance(final float[] lab, final int first, final int second) {
        final double dl = lab[3 * first] - lab[3 * second];
        final double da = lab[3 * first + 1] - lab[3 * second + 1];
        final double db = lab[3 * first + 2] - lab[3 * second + 2];
        return Math.sqrt(dl * dl + da * da + db * db);
    }

    private static long pairKey(final int a, final int b) {
        final int low = Math.min(a, b);
        final int high = Math.max(a, b);
        return ((long) low << 32) | (high & 0xFFFF_FFFFL);
    }

    /** Accumulated crease salience and local colour jump over shared border pixel pairs. */
    private record Border(double salience, double colourJump, long pixels) {

        static Border merge(final Border first, final Border second) {
            if (first == null) {
                return second == null ? new Border(0.0, 0.0, 0L) : second;
            }
            return second == null
                    ? first
                    : new Border(
                            first.salience + second.salience,
                            first.colourJump + second.colourJump,
                            first.pixels + second.pixels);
        }

        double meanSalience() {
            return pixels == 0L ? 0.0 : salience / pixels;
        }

        double meanColourJump() {
            return pixels == 0L ? 0.0 : colourJump / pixels;
        }
    }

    private static void link(final List<Set<Integer>> adjacency, final int a, final int b) {
        if (a == b || a == 0 || b == 0) {
            return;
        }
        adjacency.get(a).add(b);
        adjacency.get(b).add(a);
    }

    private static double weight(
            final int a,
            final int b,
            final long[] counts,
            final double[] sumL,
            final double[] sumA,
            final double[] sumB,
            final Map<Long, Border> borders,
            final int minArea) {
        final double dl = sumL[a] / counts[a] - sumL[b] / counts[b];
        final double da = sumA[a] / counts[a] - sumA[b] / counts[b];
        final double db = sumB[a] / counts[a] - sumB[b] / counts[b];
        final double meanColour = Math.sqrt(dl * dl + da * da + db * db);
        final Border border = borders.get(pairKey(a, b));
        final double borderColour = border == null ? 0.0 : border.meanColourJump();
        final double ridgeBarrier = RIDGE_MERGE_WEIGHT * (border == null ? 0.0 : border.meanSalience());
        final double borderSignal = Math.max(borderColour, ridgeBarrier);
        final double smoothGate = Math.min(1.0, borderSignal / SMOOTH_BORDER_GATE);
        final double effectiveColour = Math.max(meanColour * smoothGate, LOCAL_BORDER_COLOUR_WEIGHT * borderColour);
        final double distance = effectiveColour + ridgeBarrier;
        final long smaller = Math.min(counts[a], counts[b]);
        if (smaller < MIN_NOISE_PIXELS) {
            return distance / SMALL_AREA_WEIGHT_DIVISOR;
        }
        return smaller < minArea ? distance / SUB_THRESHOLD_WEIGHT_DIVISOR : distance;
    }

    /**
     * Absorbs thin transition ribbons and outline slivers into neighbouring thicker regions along
     * the colour-weighted midline so each colour transition or stroke emits one clean seam.
     */
    private static int[] absorbThinSlivers(final int[] labels, final float[] lab, final int width, final int height) {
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

    private static int[] absorbThinSliversOnce(
            final int[] labels, final float[] lab, final int width, final int height) {
        final int maxLabel = RegionArrays.maxLabel(labels);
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
            // 1-based depth: depth <= SLIVER_MAX_DEPTH + 1 means at most 2 * (SLIVER_MAX_DEPTH + 1) px thick.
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

    /**
     * Checks whether a thin region's mean CIELAB colour lies between two thicker neighbouring
     * regions, identifying it as a soft colour-transition band rather than a distinct trim stripe.
     */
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

    private static int[] relabel(final int[] labels, final int[] parent) {
        final boolean[] present = new boolean[parent.length];
        final int[] resolved = new int[labels.length];
        // Zero must stay the outside marker even when the crop holds no empty pixel.
        present[DisjointSets.find(parent, 0)] = true;
        for (int i = 0; i < labels.length; i++) {
            resolved[i] = DisjointSets.find(parent, labels[i]);
            present[resolved[i]] = true;
        }
        final int[] rank = new int[parent.length];
        int next = 0;
        for (int root = 0; root < parent.length; root++) {
            if (present[root]) {
                rank[root] = next++;
            }
        }
        final int[] out = new int[labels.length];
        for (int i = 0; i < labels.length; i++) {
            out[i] = rank[resolved[i]];
        }
        return out;
    }

    private static int[] compact(final int[] parent, final int pixels) {
        final int[] root = new int[pixels];
        final boolean[] present = new boolean[pixels];
        for (int i = 0; i < pixels; i++) {
            root[i] = DisjointSets.find(parent, i);
            present[root[i]] = true;
        }
        final int[] rank = new int[pixels];
        int next = 0;
        for (int i = 0; i < pixels; i++) {
            if (present[i]) {
                rank[i] = next++;
            }
        }
        final int[] out = new int[pixels];
        for (int i = 0; i < pixels; i++) {
            out[i] = rank[root[i]];
        }
        return out;
    }

    private static int join(final int[] parent, final int a, final int b) {
        if (a < b) {
            parent[b] = a;
            return a;
        }
        parent[a] = b;
        return b;
    }

    private static float[][] smoothedPlanes(final float[] rgb, final int width, final int height) {
        final int radius = (int) (GAUSSIAN_TRUNCATE * SMOOTHING_SIGMA + 0.5);
        final double[] kernel = new double[2 * radius + 1];
        double total = 0.0;
        for (int i = -radius; i <= radius; i++) {
            final double value = Math.exp(-(i * i) / (2.0 * SMOOTHING_SIGMA * SMOOTHING_SIGMA));
            kernel[i + radius] = value;
            total += value;
        }
        for (int i = 0; i < kernel.length; i++) {
            kernel[i] /= total;
        }
        final float[][] planes = new float[CHANNELS][width * height];
        final float[] line = new float[Math.max(width, height)];
        for (int channel = 0; channel < CHANNELS; channel++) {
            final float[] source = new float[width * height];
            for (int i = 0; i < source.length; i++) {
                source[i] = rgb[3 * i + channel];
            }
            final float[] horizontal = new float[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    double sum = 0.0;
                    for (int k = -radius; k <= radius; k++) {
                        sum += kernel[k + radius] * source[y * width + mirror(x + k, width)];
                    }
                    horizontal[y * width + x] = (float) sum;
                }
            }
            final float[] target = planes[channel];
            for (int x = 0; x < width; x++) {
                for (int y = 0; y < height; y++) {
                    line[y] = horizontal[y * width + x];
                }
                for (int y = 0; y < height; y++) {
                    double sum = 0.0;
                    for (int k = -radius; k <= radius; k++) {
                        sum += kernel[k + radius] * line[mirror(y + k, height)];
                    }
                    target[y * width + x] = (float) sum;
                }
            }
        }
        return planes;
    }

    /** Half-sample symmetric index mirroring, which keeps the silhouette edge unbiased. */
    private static int mirror(final int index, final int size) {
        if (index < 0) {
            return -index - 1;
        }
        if (index >= size) {
            return 2 * size - index - 1;
        }
        return index;
    }

    private static int[] orderByCost(final EdgeGrid grid) {
        final int[] counts = new int[COST_BUCKETS + 1];
        for (int edge = 0; edge < grid.count(); edge++) {
            counts[bucket(grid.cost(edge))]++;
        }
        final int[] offsets = new int[COST_BUCKETS + 1];
        int running = 0;
        for (int i = 0; i < COST_BUCKETS; i++) {
            offsets[i] = running;
            running += counts[i];
        }
        final int[] order = new int[grid.count()];
        for (int edge = 0; edge < grid.count(); edge++) {
            order[offsets[bucket(grid.cost(edge))]++] = edge;
        }
        return order;
    }

    private static int bucket(final double cost) {
        final int index = (int) (cost / COST_SPAN * COST_BUCKETS);
        return Math.max(0, Math.min(COST_BUCKETS - 1, index));
    }

    /** Merge candidate; ordering by weight then indices keeps the loop deterministic. */
    private record Merge(double weight, int a, int b) implements Comparable<Merge> {

        @Override
        public int compareTo(final Merge other) {
            int result = Double.compare(weight, other.weight);
            if (result != 0) {
                return result;
            }
            result = Integer.compare(a, other.a);
            return result != 0 ? result : Integer.compare(b, other.b);
        }
    }

    /** Arithmetic mapping from a linear 8-connected edge index to its pixel pair and cost. */
    private static final class EdgeGrid {

        private final float[] red;
        private final float[] green;
        private final float[] blue;
        private final float[] salience;
        private final int width;
        private final int height;
        private final int rightCount;
        private final int downCount;
        private final int diagonalCount;

        EdgeGrid(final float[][] planes, final float[] salience, final int width, final int height) {
            this.red = planes[0];
            this.green = planes[1];
            this.blue = planes[2];
            this.salience = salience;
            this.width = width;
            this.height = height;
            this.rightCount = height * Math.max(0, width - 1);
            this.downCount = Math.max(0, height - 1) * width;
            this.diagonalCount = Math.max(0, height - 1) * Math.max(0, width - 1);
        }

        int count() {
            return rightCount + downCount + 2 * diagonalCount;
        }

        int source(final int edge) {
            if (edge < rightCount) {
                final int y = edge / (width - 1);
                return y * width + edge % (width - 1);
            }
            final int offset = edge - rightCount;
            if (offset < downCount) {
                final int y = offset / width;
                return y * width + offset % width;
            }
            final int diagonalOffset = offset - downCount;
            if (diagonalOffset < diagonalCount) {
                final int y = diagonalOffset / (width - 1);
                return (y + 1) * width + diagonalOffset % (width - 1) + 1;
            }
            final int other = diagonalOffset - diagonalCount;
            final int y = other / (width - 1);
            return y * width + other % (width - 1) + 1;
        }

        int target(final int edge) {
            if (edge < rightCount) {
                return source(edge) + 1;
            }
            final int offset = edge - rightCount;
            if (offset < downCount) {
                return source(edge) + width;
            }
            final int diagonalOffset = offset - downCount;
            if (diagonalOffset < diagonalCount) {
                final int y = diagonalOffset / (width - 1);
                return y * width + diagonalOffset % (width - 1);
            }
            final int other = diagonalOffset - diagonalCount;
            final int y = other / (width - 1);
            return (y + 1) * width + other % (width - 1);
        }

        double cost(final int edge) {
            final int a = source(edge);
            final int b = target(edge);
            final double dr = red[a] - red[b];
            final double dg = green[a] - green[b];
            final double db = blue[a] - blue[b];
            final double crease = RIDGE_COST_WEIGHT * 0.5 * (salience[a] + salience[b]);
            return Math.sqrt(dr * dr + dg * dg + db * db + crease * crease);
        }
    }
}
