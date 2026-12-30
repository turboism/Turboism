package dev.turboism.plugin.mcp.geometry.eval;

import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Evaluates precompiled N-D keyform grids ({@link GridView}) for weighted scalar/form
 * interpolation, SNS-curve spline weights, and elliptical 2D point contraction.
 */
public final class McpCompiledGridEvaluator {

    /** Key matching tolerance in parameter units. */
    public static final float KEY_EPSILON = 1.0e-6F;
    /** Weight normalization tolerance. */
    public static final double WEIGHT_EPSILON = 1.0e-9;
    /** Minimum elliptical sweep angle in radians. */
    public static final double MIN_ELLIPSE_ANGLE_RAD = 1.0e-4;
    /** Maximum elliptical sweep angle in radians. */
    public static final double MAX_ELLIPSE_ANGLE_RAD = Math.PI - 1.0e-3;

    private McpCompiledGridEvaluator() {}

    /**
     * Read-only view of a weighted form entry.
     *
     * @param <F> keyform type
     */
    public interface WeightedEntry<F> {
        /** @return keyform instance */
        F form();

        /** @return normalized blend weight */
        double weight();
    }

    /**
     * Read-only view of an additive BlendShape morph contribution.
     *
     * @param <F> keyform type
     */
    public interface MorphDelta<F> {
        /** @return target morph keyform */
        F form();

        /** @return base reference keyform, or {@code null} if zero-based */
        F baseForm();

        /** @return additive morph weight */
        double weight();
    }

    /**
     * Single key sample and its weight along one 1D axis.
     *
     * @param key axis key value
     * @param weight sample weight
     */
    public record AxisWeight(float key, double weight) {}

    /**
     * Evaluated 1D axis sampling result (either weighted linear/SNS samples or an elliptical pair).
     *
     * @param weights weighted axis key samples
     * @param ellipseActive {@code true} if elliptical arc interpolation is active
     * @param lowKey lower bracket key value
     * @param highKey upper bracket key value
     * @param t normalized interpolation factor in {@code [0, 1]}
     * @param deltaThetaRad elliptical sweep angle in radians
     * @param insertPointCount number of intermediate chord quantization points
     */
    public record AxisSample(
            List<AxisWeight> weights,
            boolean ellipseActive,
            float lowKey,
            float highKey,
            double t,
            double deltaThetaRad,
            int insertPointCount) {

        /**
         * Creates a weighted axis sample.
         *
         * @param weights axis key weights
         * @return weighted axis sample
         */
        public static AxisSample weighted(final List<AxisWeight> weights) {
            return new AxisSample(weights, false, 0.0F, 0.0F, 0.0, 0.0, 0);
        }

        /**
         * Creates an elliptical axis sample.
         *
         * @param lowKey lower bracket key value
         * @param highKey upper bracket key value
         * @param t normalized interpolation factor in {@code [0, 1]}
         * @param deltaThetaRad elliptical sweep angle in radians
         * @param insertPointCount number of intermediate chord quantization points
         * @return elliptical axis sample
         */
        public static AxisSample ellipse(
                final float lowKey,
                final float highKey,
                final double t,
                final double deltaThetaRad,
                final int insertPointCount) {
            final List<AxisWeight> linear = List.of(new AxisWeight(lowKey, 1.0 - t), new AxisWeight(highKey, t));
            return new AxisSample(linear, true, lowKey, highKey, t, deltaThetaRad, insertPointCount);
        }
    }

    /** Tuple key for sparse keyform grid lookups. */
    public static final class FloatTupleKey {
        private final float[] values;

        /**
         * Creates a tuple key backed by the given coordinate array.
         *
         * @param values coordinate array
         */
        public FloatTupleKey(final float[] values) {
            this.values = values;
        }

        @Override
        public boolean equals(final Object obj) {
            return obj instanceof FloatTupleKey other && Arrays.equals(values, other.values);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(values);
        }
    }

    /** Read-only view of a precompiled grid axis. */
    public interface GridAxisView {
        /** @return resolved parameter ID */
        String resolvedParameterId();

        /** @return parameter minimum value */
        float minimum();

        /** @return parameter default value */
        float defaultValue();

        /** @return parameter maximum value */
        float maximum();

        /** @return {@code true} if the parameter wraps cyclically */
        boolean repeat();

        /** @return sorted key values along this axis */
        float[] sortedKeys();

        /** @return parameter interpolation configuration, or {@code null} for linear */
        ParameterInterpolation interpolation();
    }

    /**
     * Read-only view of a precompiled N-D keyform grid.
     *
     * @param <F> keyform type
     */
    public interface GridView<F> {
        /** @return ordered grid axes */
        GridAxisView[] axes();

        /** @return row-major strides for dense cell indexing */
        int[] strides();

        /** @return flat dense cell array, or {@code null} when sparse */
        Object[] denseCells();

        /** @return sparse cell lookup map, or {@code null} when dense */
        Map<FloatTupleKey, F> sparseCells();

        /** @return {@code true} if any axis uses {@code SNS_CURVE} interpolation */
        boolean hasSnsCurve();
    }

    /**
     * Evaluates Cubism {@code SNS_CURVE} cubic Hermite / Catmull-Rom weights for segment
     * {@code [seg, seg + 1]} at normalized parameter {@code t in [0, 1]}, optionally quantized
     * across {@code insertPointCount + 1} uniform linear sub-segments.
     *
     * @param orderedKeys sorted axis key values
     * @param seg segment index
     * @param t normalized parameter in {@code [0, 1]}
     * @param insertPointCount number of intermediate quantization points
     * @return non-zero axis weights
     */
    public static List<AxisWeight> snsCurveWeights(
            final List<Float> orderedKeys, final int seg, final double t, final int insertPointCount) {
        if (insertPointCount > 0) {
            final int subSegments = insertPointCount + 1;
            final double scaled = t * subSegments;
            final int idx = Math.min(subSegments - 1, (int) Math.floor(scaled));
            final double localT = scaled - idx;
            final double t0 = (double) idx / subSegments;
            final double t1 = (double) (idx + 1) / subSegments;
            final List<AxisWeight> w0 = snsCurveWeightsExact(orderedKeys, seg, t0);
            final List<AxisWeight> w1 = snsCurveWeightsExact(orderedKeys, seg, t1);
            return mergeWeightedKeys(w0, 1.0 - localT, w1, localT);
        }
        return snsCurveWeightsExact(orderedKeys, seg, t);
    }

    private static List<AxisWeight> snsCurveWeightsExact(final List<Float> orderedKeys, final int seg, final double t) {
        final int n = orderedKeys.size();
        if (n <= 2) {
            final double smooth = t * t * (3.0 - 2.0 * t);
            return List.of(
                    new AxisWeight(orderedKeys.get(seg), 1.0 - smooth),
                    new AxisWeight(orderedKeys.get(seg + 1), smooth));
        }
        final double t2 = t * t;
        final double t3 = t2 * t;
        final double h00 = 2.0 * t3 - 3.0 * t2 + 1.0;
        final double h10 = t3 - 2.0 * t2 + t;
        final double h01 = -2.0 * t3 + 3.0 * t2;
        final double h11 = t3 - t2;

        final Map<Float, Double> acc = new LinkedHashMap<>();
        addWeight(acc, orderedKeys.get(seg), h00);
        addWeight(acc, orderedKeys.get(seg + 1), h01);

        if (seg > 0) {
            addWeight(acc, orderedKeys.get(seg + 1), 0.5 * h10);
            addWeight(acc, orderedKeys.get(seg - 1), -0.5 * h10);
        } else {
            addWeight(acc, orderedKeys.get(seg + 1), h10);
            addWeight(acc, orderedKeys.get(seg), -h10);
        }

        if (seg + 2 < n) {
            addWeight(acc, orderedKeys.get(seg + 2), 0.5 * h11);
            addWeight(acc, orderedKeys.get(seg), -0.5 * h11);
        } else {
            addWeight(acc, orderedKeys.get(seg + 1), h11);
            addWeight(acc, orderedKeys.get(seg), -h11);
        }

        final List<AxisWeight> out = new ArrayList<>(acc.size());
        for (Map.Entry<Float, Double> entry : acc.entrySet()) {
            if (Math.abs(entry.getValue()) > WEIGHT_EPSILON) {
                out.add(new AxisWeight(entry.getKey(), entry.getValue()));
            }
        }
        return out;
    }

    private static List<AxisWeight> mergeWeightedKeys(
            final List<AxisWeight> a, final double wa, final List<AxisWeight> b, final double wb) {
        final Map<Float, Double> acc = new LinkedHashMap<>();
        for (AxisWeight item : a) {
            addWeight(acc, item.key(), item.weight() * wa);
        }
        for (AxisWeight item : b) {
            addWeight(acc, item.key(), item.weight() * wb);
        }
        final List<AxisWeight> out = new ArrayList<>(acc.size());
        for (Map.Entry<Float, Double> entry : acc.entrySet()) {
            if (Math.abs(entry.getValue()) > WEIGHT_EPSILON) {
                out.add(new AxisWeight(entry.getKey(), entry.getValue()));
            }
        }
        return out;
    }

    private static void addWeight(final Map<Float, Double> acc, final float key, final double delta) {
        acc.merge(key == 0.0F ? 0.0F : key, delta, Double::sum);
    }

    /**
     * Interpolates a 2D point pair along a circular/elliptical arc subtending {@code deltaThetaRad}
     * at normalized {@code t in [0, 1]}, optionally quantized across {@code insertPointCount + 1}
     * uniform chord sub-segments.
     *
     * @param x0 start point X coordinate
     * @param y0 start point Y coordinate
     * @param x1 end point X coordinate
     * @param y1 end point Y coordinate
     * @param deltaThetaRad arc sweep angle in radians
     * @param t normalized parameter in {@code [0, 1]}
     * @param insertPointCount number of intermediate chord quantization points
     * @param outXY 2-element output array receiving {@code [x, y]}
     */
    public static void interpolateEllipsePoint(
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final double deltaThetaRad,
            final double t,
            final int insertPointCount,
            final double[] outXY) {
        if (t <= KEY_EPSILON) {
            outXY[0] = x0;
            outXY[1] = y0;
            return;
        }
        if (t >= 1.0 - KEY_EPSILON) {
            outXY[0] = x1;
            outXY[1] = y1;
            return;
        }
        if (insertPointCount > 0) {
            final int subSegments = insertPointCount + 1;
            final double scaled = t * subSegments;
            final int idx = Math.min(subSegments - 1, (int) Math.floor(scaled));
            final double localT = scaled - idx;
            final double[] pA = new double[2];
            final double[] pB = new double[2];
            ellipsePointExact(x0, y0, x1, y1, deltaThetaRad, (double) idx / subSegments, pA);
            ellipsePointExact(x0, y0, x1, y1, deltaThetaRad, (double) (idx + 1) / subSegments, pB);
            outXY[0] = pA[0] + (pB[0] - pA[0]) * localT;
            outXY[1] = pA[1] + (pB[1] - pA[1]) * localT;
            return;
        }
        ellipsePointExact(x0, y0, x1, y1, deltaThetaRad, t, outXY);
    }

    private static void ellipsePointExact(
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final double deltaThetaRad,
            final double t,
            final double[] outXY) {
        final double halfAngle = deltaThetaRad * 0.5;
        final double tanHalf = Math.tan(halfAngle);
        if (!Double.isFinite(tanHalf) || Math.abs(tanHalf) < 1.0e-6) {
            outXY[0] = x0 + (x1 - x0) * t;
            outXY[1] = y0 + (y1 - y0) * t;
            return;
        }
        final double mx = (x0 + x1) * 0.5;
        final double my = (y0 + y1) * 0.5;
        final double dx = (x1 - x0) * 0.5;
        final double dy = (y1 - y0) * 0.5;
        final double invTan = 1.0 / tanHalf;
        final double cx = mx - dy * invTan;
        final double cy = my + dx * invTan;
        final double rx = x0 - cx;
        final double ry = y0 - cy;
        final double theta = deltaThetaRad * t;
        final double cos = Math.cos(theta);
        final double sin = Math.sin(theta);
        outXY[0] = cx + rx * cos - ry * sin;
        outXY[1] = cy + rx * sin + ry * cos;
    }

    /**
     * Evaluates weighted forms on a precompiled grid without per-pose axis sorting or map allocation.
     *
     * @param grid precompiled keyform grid
     * @param params parameter values keyed by parameter ID
     * @param factory constructs the weighted-form result value
     * @param <F> keyform type
     * @param <W> weighted-form wrapper type
     * @return normalized weighted forms
     */
    public static <F, W extends WeightedEntry<F>> List<W> interpolateCompiledGridWeights(
            final GridView<F> grid, final Map<String, Float> params, final BiFunction<F, Double, W> factory) {
        final GridAxisView[] axes = grid.axes();
        final int dim = axes.length;
        if (!grid.hasSnsCurve()) {
            final AxisBracket[] brackets = new AxisBracket[dim];
            for (int d = 0; d < dim; d++) {
                final GridAxisView axis = axes[d];
                final float value = resolveCompiledParameterValue(axis, params);
                brackets[d] = bracketSortedKeys(axis.sortedKeys(), value);
            }
            final List<W> raw = new ArrayList<>();
            if (grid.denseCells() != null) {
                accumulateCornersDense(0, 1.0, 0, brackets, grid.strides(), grid.denseCells(), factory, raw);
            } else {
                final float[] tuple = new float[dim];
                final FloatTupleKey probe = new FloatTupleKey(tuple);
                accumulateCornersSparse(0, 1.0, brackets, tuple, probe, grid.sparseCells(), factory, raw);
            }
            return normalizeWeights(raw, factory);
        }

        final AxisSample[] samples = new AxisSample[dim];
        for (int d = 0; d < dim; d++) {
            final GridAxisView axis = axes[d];
            final float value = resolveCompiledParameterValue(axis, params);
            samples[d] = sampleCompiledAxis(axis, value);
        }
        final List<W> raw = new ArrayList<>();
        if (grid.denseCells() != null) {
            accumulateSamplesDense(0, 1.0, 0, samples, axes, grid.strides(), grid.denseCells(), factory, raw);
        } else {
            final float[] tuple = new float[dim];
            final FloatTupleKey probe = new FloatTupleKey(tuple);
            accumulateSamplesSparse(0, 1.0, samples, tuple, probe, grid.sparseCells(), factory, raw);
        }
        return normalizeWeights(raw, factory);
    }

    /**
     * Evaluates 2D point positions on a precompiled grid when at least one axis uses {@code ELLIPSE}.
     *
     * @param grid precompiled keyform grid
     * @param pointsExtractor extracts 2D points from a keyform
     * @param params parameter values keyed by parameter ID
     * @param <F> keyform type
     * @return interleaved {@code [x0, y0, x1, y1, ...]} coordinates, or {@code null} if empty
     */
    public static <F> float[] interpolateCompiledPointGrid(
            final GridView<F> grid, final Function<F, List<Point2>> pointsExtractor, final Map<String, Float> params) {
        final GridAxisView[] axes = grid.axes();
        final int dim = axes.length;
        final AxisSample[] samples = new AxisSample[dim];
        boolean ellipseActive = false;
        for (int d = 0; d < dim; d++) {
            final GridAxisView axis = axes[d];
            final float value = resolveCompiledParameterValue(axis, params);
            samples[d] = sampleCompiledAxis(axis, value);
            if (samples[d].ellipseActive()) {
                ellipseActive = true;
            }
        }
        if (!ellipseActive) {
            final List<SimpleWeighted<F>> weighted = interpolateCompiledGridWeights(grid, params, SimpleWeighted::new);
            if (weighted.isEmpty()) {
                return null;
            }
            final int count = pointsExtractor.apply(weighted.get(0).form()).size();
            final double[] acc = new double[count * 2];
            for (SimpleWeighted<F> wf : weighted) {
                final double w = wf.weight();
                final List<Point2> pts = pointsExtractor.apply(wf.form());
                for (int i = 0; i < count; i++) {
                    final Point2 p = pts.get(i);
                    acc[i * 2] += w * p.x();
                    acc[i * 2 + 1] += w * p.y();
                }
            }
            final float[] out = new float[acc.length];
            for (int i = 0; i < acc.length; i++) {
                out[i] = (float) acc[i];
            }
            return out;
        }
        final float[] tuple = new float[dim];
        final FloatTupleKey probe = new FloatTupleKey(tuple);
        return contractCompiledPointGrid(0, 0, samples, grid, tuple, probe, pointsExtractor);
    }

    /**
     * Finds the exact index of {@code target} in {@code sortedKeys}, or {@code -1} if absent.
     *
     * @param sortedKeys sorted key array
     * @param target target key value
     * @return exact index or {@code -1}
     */
    public static int findExactKeyIndex(final float[] sortedKeys, final float target) {
        final int idx = Arrays.binarySearch(sortedKeys, target);
        return idx >= 0 && Float.compare(sortedKeys[idx], target) == 0 ? idx : -1;
    }

    private record SimpleWeighted<F>(F form, double weight) implements WeightedEntry<F> {}

    private static float resolveCompiledParameterValue(final GridAxisView axis, final Map<String, Float> params) {
        final String resolvedId = axis.resolvedParameterId();
        final Float rawObj = resolvedId == null ? null : params.get(resolvedId);
        float value = rawObj != null ? rawObj : axis.defaultValue();
        final float min = axis.minimum();
        final float max = axis.maximum();
        if (axis.repeat() && max > min && (value < min || value > max)) {
            final double span = (double) max - (double) min;
            double shifted = ((double) value - (double) min) % span;
            if (shifted < 0.0) {
                shifted += span;
            }
            value = (float) (min + shifted);
        }
        return Math.max(min, Math.min(max, value));
    }

    private record AxisBracket(int lowIndex, int highIndex, float lowKey, float highKey, double t) {}

    private static AxisBracket bracketSortedKeys(final float[] sortedKeys, final float value) {
        final int n = sortedKeys.length;
        if (n == 0) {
            return new AxisBracket(-1, -1, 0.0F, 0.0F, 0.0);
        }
        final float first = sortedKeys[0];
        final float last = sortedKeys[n - 1];
        if (n == 1 || value <= first + KEY_EPSILON) {
            return new AxisBracket(0, 0, first, first, 0.0);
        }
        if (value >= last - KEY_EPSILON) {
            return new AxisBracket(n - 1, n - 1, last, last, 0.0);
        }
        for (int i = 0; i < n - 1; i++) {
            final float lo = sortedKeys[i];
            final float hi = sortedKeys[i + 1];
            if (value >= lo && value <= hi) {
                final double span = (double) hi - (double) lo;
                if (span <= KEY_EPSILON) {
                    return new AxisBracket(i, i, lo, lo, 0.0);
                }
                final double t = Math.max(0.0, Math.min(1.0, ((double) value - (double) lo) / span));
                return new AxisBracket(i, i + 1, lo, hi, t);
            }
        }
        return new AxisBracket(n - 1, n - 1, last, last, 0.0);
    }

    private static AxisSample sampleCompiledAxis(final GridAxisView axis, final float value) {
        final float[] sortedKeys = axis.sortedKeys();
        final int n = sortedKeys.length;
        if (n == 0) {
            return AxisSample.weighted(List.of(new AxisWeight(0.0F, 1.0)));
        }
        final float first = sortedKeys[0];
        final float last = sortedKeys[n - 1];
        if (n == 1 || value <= first + KEY_EPSILON) {
            return AxisSample.weighted(List.of(new AxisWeight(first, 1.0)));
        }
        if (value >= last - KEY_EPSILON) {
            return AxisSample.weighted(List.of(new AxisWeight(last, 1.0)));
        }
        int seg = n - 2;
        for (int i = 0; i < n - 1; i++) {
            if (value >= sortedKeys[i] && value <= sortedKeys[i + 1]) {
                seg = i;
                break;
            }
        }
        final float lo = sortedKeys[seg];
        final float hi = sortedKeys[seg + 1];
        final double span = (double) hi - (double) lo;
        if (span <= KEY_EPSILON) {
            return AxisSample.weighted(List.of(new AxisWeight(lo, 1.0)));
        }
        final double t = Math.max(0.0, Math.min(1.0, ((double) value - (double) lo) / span));
        if (t <= KEY_EPSILON) {
            return AxisSample.weighted(List.of(new AxisWeight(lo, 1.0)));
        }
        if (t >= 1.0 - KEY_EPSILON) {
            return AxisSample.weighted(List.of(new AxisWeight(hi, 1.0)));
        }
        final ParameterInterpolation interpolation = axis.interpolation();
        if (interpolation != null) {
            final ParameterInterpolation.Method method = interpolation.method();
            if (method == ParameterInterpolation.Method.SNS_CURVE) {
                final List<Float> ordered = new ArrayList<>(n);
                for (float k : sortedKeys) {
                    ordered.add(k);
                }
                return AxisSample.weighted(snsCurveWeights(ordered, seg, t, interpolation.insertPointCount()));
            }
            if (method == ParameterInterpolation.Method.ELLIPSE) {
                final double rawAngle = Math.toRadians(span * interpolation.angleScale());
                final double absAngle = Math.abs(rawAngle);
                if (absAngle >= MIN_ELLIPSE_ANGLE_RAD) {
                    final double clamped = Math.copySign(Math.min(absAngle, MAX_ELLIPSE_ANGLE_RAD), rawAngle);
                    return AxisSample.ellipse(lo, hi, t, clamped, interpolation.insertPointCount());
                }
            }
        }
        return AxisSample.weighted(List.of(new AxisWeight(lo, 1.0 - t), new AxisWeight(hi, t)));
    }

    private static <F, W extends WeightedEntry<F>> List<W> normalizeWeights(
            final List<W> raw, final BiFunction<F, Double, W> factory) {
        if (raw.isEmpty()) {
            return List.of();
        }
        double totalWeight = 0.0;
        for (W wf : raw) {
            totalWeight += wf.weight();
        }
        if (Math.abs(totalWeight) <= WEIGHT_EPSILON) {
            return List.of();
        }
        if (Math.abs(totalWeight - 1.0) <= WEIGHT_EPSILON) {
            return raw;
        }
        final List<W> normalized = new ArrayList<>(raw.size());
        for (W wf : raw) {
            normalized.add(factory.apply(wf.form(), wf.weight() / totalWeight));
        }
        return normalized;
    }

    private static <F, W extends WeightedEntry<F>> void accumulateCornersDense(
            final int axisIndex,
            final double weight,
            final int flatIndex,
            final AxisBracket[] brackets,
            final int[] strides,
            final Object[] denseCells,
            final BiFunction<F, Double, W> factory,
            final List<W> out) {
        if (axisIndex == brackets.length) {
            // denseCells stores only F instances inserted by this interpolation grid.
            @SuppressWarnings("unchecked")
            final F form = (F) denseCells[flatIndex];
            if (form != null) {
                out.add(factory.apply(form, weight));
            }
            return;
        }
        final AxisBracket b = brackets[axisIndex];
        final int stride = strides[axisIndex];
        if (b.t() <= 0.0 || b.lowIndex() == b.highIndex()) {
            accumulateCornersDense(
                    axisIndex + 1,
                    weight,
                    flatIndex + b.lowIndex() * stride,
                    brackets,
                    strides,
                    denseCells,
                    factory,
                    out);
        } else if (b.t() >= 1.0) {
            accumulateCornersDense(
                    axisIndex + 1,
                    weight,
                    flatIndex + b.highIndex() * stride,
                    brackets,
                    strides,
                    denseCells,
                    factory,
                    out);
        } else {
            accumulateCornersDense(
                    axisIndex + 1,
                    weight * (1.0 - b.t()),
                    flatIndex + b.lowIndex() * stride,
                    brackets,
                    strides,
                    denseCells,
                    factory,
                    out);
            accumulateCornersDense(
                    axisIndex + 1,
                    weight * b.t(),
                    flatIndex + b.highIndex() * stride,
                    brackets,
                    strides,
                    denseCells,
                    factory,
                    out);
        }
    }

    private static <F, W extends WeightedEntry<F>> void accumulateCornersSparse(
            final int axisIndex,
            final double weight,
            final AxisBracket[] brackets,
            final float[] tuple,
            final FloatTupleKey probe,
            final Map<FloatTupleKey, F> sparseCells,
            final BiFunction<F, Double, W> factory,
            final List<W> out) {
        if (axisIndex == brackets.length) {
            final F form = sparseCells.get(probe);
            if (form != null) {
                out.add(factory.apply(form, weight));
            }
            return;
        }
        final AxisBracket b = brackets[axisIndex];
        if (b.t() <= 0.0 || Float.compare(b.lowKey(), b.highKey()) == 0) {
            tuple[axisIndex] = b.lowKey();
            accumulateCornersSparse(axisIndex + 1, weight, brackets, tuple, probe, sparseCells, factory, out);
        } else if (b.t() >= 1.0) {
            tuple[axisIndex] = b.highKey();
            accumulateCornersSparse(axisIndex + 1, weight, brackets, tuple, probe, sparseCells, factory, out);
        } else {
            tuple[axisIndex] = b.lowKey();
            accumulateCornersSparse(
                    axisIndex + 1, weight * (1.0 - b.t()), brackets, tuple, probe, sparseCells, factory, out);
            tuple[axisIndex] = b.highKey();
            accumulateCornersSparse(axisIndex + 1, weight * b.t(), brackets, tuple, probe, sparseCells, factory, out);
        }
    }

    private static <F, W extends WeightedEntry<F>> void accumulateSamplesDense(
            final int axisIndex,
            final double weight,
            final int flatIndex,
            final AxisSample[] samples,
            final GridAxisView[] axes,
            final int[] strides,
            final Object[] denseCells,
            final BiFunction<F, Double, W> factory,
            final List<W> out) {
        if (axisIndex == samples.length) {
            // denseCells stores only F instances inserted by this interpolation grid.
            @SuppressWarnings("unchecked")
            final F form = (F) denseCells[flatIndex];
            if (form != null) {
                out.add(factory.apply(form, weight));
            }
            return;
        }
        final float[] sortedKeys = axes[axisIndex].sortedKeys();
        final int stride = strides[axisIndex];
        for (AxisWeight aw : samples[axisIndex].weights()) {
            final int keyIdx = findExactKeyIndex(sortedKeys, aw.key());
            if (keyIdx < 0) {
                continue;
            }
            accumulateSamplesDense(
                    axisIndex + 1,
                    weight * aw.weight(),
                    flatIndex + keyIdx * stride,
                    samples,
                    axes,
                    strides,
                    denseCells,
                    factory,
                    out);
        }
    }

    private static <F, W extends WeightedEntry<F>> void accumulateSamplesSparse(
            final int axisIndex,
            final double weight,
            final AxisSample[] samples,
            final float[] tuple,
            final FloatTupleKey probe,
            final Map<FloatTupleKey, F> sparseCells,
            final BiFunction<F, Double, W> factory,
            final List<W> out) {
        if (axisIndex == samples.length) {
            final F form = sparseCells.get(probe);
            if (form != null) {
                out.add(factory.apply(form, weight));
            }
            return;
        }
        for (AxisWeight aw : samples[axisIndex].weights()) {
            tuple[axisIndex] = aw.key();
            accumulateSamplesSparse(
                    axisIndex + 1, weight * aw.weight(), samples, tuple, probe, sparseCells, factory, out);
        }
    }

    private static <F> float[] contractCompiledPointGrid(
            final int axisIndex,
            final int flatIndex,
            final AxisSample[] samples,
            final GridView<F> grid,
            final float[] tuple,
            final FloatTupleKey probe,
            final Function<F, List<Point2>> pointsExtractor) {
        if (axisIndex == samples.length) {
            final F form;
            if (grid.denseCells() != null) {
                // denseCells stores only F instances inserted by this interpolation grid.
                @SuppressWarnings("unchecked")
                final F denseForm = (F) grid.denseCells()[flatIndex];
                form = denseForm;
            } else {
                form = grid.sparseCells().get(probe);
            }
            if (form == null) {
                return null;
            }
            final List<Point2> pts = pointsExtractor.apply(form);
            final float[] arr = new float[pts.size() * 2];
            for (int i = 0; i < pts.size(); i++) {
                final Point2 p = pts.get(i);
                arr[i * 2] = p.x();
                arr[i * 2 + 1] = p.y();
            }
            return arr;
        }
        final AxisSample sample = samples[axisIndex];
        final boolean isDense = grid.denseCells() != null;
        final float[] sortedKeys = grid.axes()[axisIndex].sortedKeys();
        final int stride = isDense ? grid.strides()[axisIndex] : 0;
        if (sample.ellipseActive()) {
            float[] lowPts = null;
            if (isDense) {
                final int loIdx = findExactKeyIndex(sortedKeys, sample.lowKey());
                if (loIdx >= 0) {
                    lowPts = contractCompiledPointGrid(
                            axisIndex + 1, flatIndex + loIdx * stride, samples, grid, tuple, probe, pointsExtractor);
                }
            } else {
                tuple[axisIndex] = sample.lowKey();
                lowPts = contractCompiledPointGrid(axisIndex + 1, 0, samples, grid, tuple, probe, pointsExtractor);
            }
            float[] highPts = null;
            if (isDense) {
                final int hiIdx = findExactKeyIndex(sortedKeys, sample.highKey());
                if (hiIdx >= 0) {
                    highPts = contractCompiledPointGrid(
                            axisIndex + 1, flatIndex + hiIdx * stride, samples, grid, tuple, probe, pointsExtractor);
                }
            } else {
                tuple[axisIndex] = sample.highKey();
                highPts = contractCompiledPointGrid(axisIndex + 1, 0, samples, grid, tuple, probe, pointsExtractor);
            }
            if (lowPts == null) {
                return highPts;
            }
            if (highPts == null) {
                return lowPts;
            }
            final int len = Math.min(lowPts.length, highPts.length);
            final float[] out = new float[len];
            final double[] xy = new double[2];
            for (int i = 0; i + 1 < len; i += 2) {
                interpolateEllipsePoint(
                        lowPts[i],
                        lowPts[i + 1],
                        highPts[i],
                        highPts[i + 1],
                        sample.deltaThetaRad(),
                        sample.t(),
                        sample.insertPointCount(),
                        xy);
                out[i] = (float) xy[0];
                out[i + 1] = (float) xy[1];
            }
            return out;
        }
        double[] acc = null;
        double totalWeight = 0.0;
        for (AxisWeight aw : sample.weights()) {
            final float[] sub;
            if (isDense) {
                final int keyIdx = findExactKeyIndex(sortedKeys, aw.key());
                if (keyIdx < 0) {
                    continue;
                }
                sub = contractCompiledPointGrid(
                        axisIndex + 1, flatIndex + keyIdx * stride, samples, grid, tuple, probe, pointsExtractor);
            } else {
                tuple[axisIndex] = aw.key();
                sub = contractCompiledPointGrid(axisIndex + 1, 0, samples, grid, tuple, probe, pointsExtractor);
            }
            if (sub == null) {
                continue;
            }
            if (acc == null) {
                acc = new double[sub.length];
            }
            final double w = aw.weight();
            for (int i = 0; i < acc.length && i < sub.length; i++) {
                acc[i] += w * sub[i];
            }
            totalWeight += w;
        }
        if (acc == null || Math.abs(totalWeight) <= WEIGHT_EPSILON) {
            return null;
        }
        final float[] out = new float[acc.length];
        final double inv = Math.abs(totalWeight - 1.0) <= WEIGHT_EPSILON ? 1.0 : (1.0 / totalWeight);
        for (int i = 0; i < acc.length; i++) {
            out[i] = (float) (acc[i] * inv);
        }
        return out;
    }
}
