package dev.turboism.plugin.mcp.geometry.eval;

import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator.AxisSample;
import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator.AxisWeight;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Shared 1D sorted-axis sampling and N-D point-grid contraction helpers used by both
 * non-compiled and precompiled offline pose evaluation paths.
 */
public final class McpGridAxisSamplingAndContraction {

    private McpGridAxisSamplingAndContraction() {}

    /**
     * Lightweight traversal cursor over an N-D keyform grid.
     *
     * @param <F> keyform type
     */
    public interface PointGridNavigator<F> {
        /**
         * Advances the traversal state along {@code axisIndex} to the given {@code key}.
         *
         * @param axisIndex zero-based axis dimension index
         * @param state current traversal state from the parent axis
         * @param key target axis key value
         * @return next non-negative traversal state, or a negative value to skip this branch
         */
        int step(int axisIndex, int state, float key);

        /**
         * Resolves the leaf keyform at {@code state}.
         *
         * @param state leaf traversal state
         * @return keyform at the leaf cell, or {@code null} if absent
         */
        F leaf(int state);
    }

    /**
     * Computes 1D axis interpolation weights or elliptical arc parameters for {@code value}
     * against a pre-sorted, deduplicated array of finite key values.
     *
     * @param sortedKeys sorted unique axis key values
     * @param value resolved parameter value
     * @param interpolation parameter interpolation configuration, or {@code null} for linear
     * @return evaluated 1D axis sample
     */
    public static AxisSample sampleSortedAxis(
            final float[] sortedKeys, final float value, final ParameterInterpolation interpolation) {
        if (sortedKeys == null || sortedKeys.length == 0) {
            return AxisSample.weighted(List.of(new AxisWeight(0.0F, 1.0)));
        }
        final int n = sortedKeys.length;
        final float first = sortedKeys[0];
        final float last = sortedKeys[n - 1];
        if (n == 1 || value <= first + McpCompiledGridEvaluator.KEY_EPSILON) {
            return AxisSample.weighted(List.of(new AxisWeight(first, 1.0)));
        }
        if (value >= last - McpCompiledGridEvaluator.KEY_EPSILON) {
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
        if (span <= McpCompiledGridEvaluator.KEY_EPSILON) {
            return AxisSample.weighted(List.of(new AxisWeight(lo, 1.0)));
        }
        final double t = Math.max(0.0, Math.min(1.0, ((double) value - (double) lo) / span));
        if (t <= McpCompiledGridEvaluator.KEY_EPSILON) {
            return AxisSample.weighted(List.of(new AxisWeight(lo, 1.0)));
        }
        if (t >= 1.0 - McpCompiledGridEvaluator.KEY_EPSILON) {
            return AxisSample.weighted(List.of(new AxisWeight(hi, 1.0)));
        }
        if (interpolation != null) {
            final ParameterInterpolation.Method method = interpolation.method();
            if (method == ParameterInterpolation.Method.SNS_CURVE) {
                final List<Float> ordered = new ArrayList<>(n);
                for (float k : sortedKeys) {
                    ordered.add(k);
                }
                return AxisSample.weighted(
                        McpCompiledGridEvaluator.snsCurveWeights(ordered, seg, t, interpolation.insertPointCount()));
            }
            if (method == ParameterInterpolation.Method.ELLIPSE) {
                final double rawAngle = Math.toRadians(span * interpolation.angleScale());
                final double absAngle = Math.abs(rawAngle);
                if (absAngle >= McpCompiledGridEvaluator.MIN_ELLIPSE_ANGLE_RAD) {
                    final double clamped =
                            Math.copySign(Math.min(absAngle, McpCompiledGridEvaluator.MAX_ELLIPSE_ANGLE_RAD), rawAngle);
                    return AxisSample.ellipse(lo, hi, t, clamped, interpolation.insertPointCount());
                }
            }
        }
        return AxisSample.weighted(List.of(new AxisWeight(lo, 1.0 - t), new AxisWeight(hi, t)));
    }

    /**
     * Flattens a list of 2D points into an interleaved {@code [x0, y0, x1, y1, ...]} array.
     *
     * @param pts 2D point list
     * @return interleaved {@code float[]} coordinates
     */
    public static float[] toFlatPoints(final List<Point2> pts) {
        final float[] arr = new float[pts.size() * 2];
        for (int i = 0; i < pts.size(); i++) {
            final Point2 p = pts.get(i);
            arr[i * 2] = p.x();
            arr[i * 2 + 1] = p.y();
        }
        return arr;
    }

    /**
     * Recursively contracts an N-D point grid using per-axis {@link AxisSample} weights and
     * elliptical arc interpolation.
     *
     * @param samples evaluated axis samples, one per grid dimension
     * @param navigator traversal cursor over the backing grid representation
     * @param pointsExtractor extracts 2D points from a leaf keyform
     * @param <F> keyform type
     * @return interleaved {@code [x0, y0, x1, y1, ...]} coordinates, or {@code null} if empty
     */
    public static <F> float[] contractPointGrid(
            final AxisSample[] samples,
            final PointGridNavigator<F> navigator,
            final Function<F, List<Point2>> pointsExtractor) {
        return contractPointGrid(0, 0, samples, navigator, pointsExtractor);
    }

    private static <F> float[] contractPointGrid(
            final int axisIndex,
            final int state,
            final AxisSample[] samples,
            final PointGridNavigator<F> navigator,
            final Function<F, List<Point2>> pointsExtractor) {
        if (axisIndex == samples.length) {
            final F form = navigator.leaf(state);
            if (form == null) {
                return null;
            }
            return toFlatPoints(pointsExtractor.apply(form));
        }
        final AxisSample sample = samples[axisIndex];
        if (sample.ellipseActive()) {
            float[] lowPts = null;
            final int loState = navigator.step(axisIndex, state, sample.lowKey());
            if (loState >= 0) {
                lowPts = contractPointGrid(axisIndex + 1, loState, samples, navigator, pointsExtractor);
            }
            float[] highPts = null;
            final int hiState = navigator.step(axisIndex, state, sample.highKey());
            if (hiState >= 0) {
                highPts = contractPointGrid(axisIndex + 1, hiState, samples, navigator, pointsExtractor);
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
                McpCompiledGridEvaluator.interpolateEllipsePoint(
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
            final int nextState = navigator.step(axisIndex, state, aw.key());
            if (nextState < 0) {
                continue;
            }
            final float[] sub = contractPointGrid(axisIndex + 1, nextState, samples, navigator, pointsExtractor);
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
        if (acc == null || Math.abs(totalWeight) <= McpCompiledGridEvaluator.WEIGHT_EPSILON) {
            return null;
        }
        final float[] out = new float[acc.length];
        final double inv =
                Math.abs(totalWeight - 1.0) <= McpCompiledGridEvaluator.WEIGHT_EPSILON ? 1.0 : (1.0 / totalWeight);
        for (int i = 0; i < acc.length; i++) {
            out[i] = (float) (acc[i] * inv);
        }
        return out;
    }
}
