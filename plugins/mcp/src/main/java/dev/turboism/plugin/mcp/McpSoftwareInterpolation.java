package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Modular keyform interpolation, extended interpolation ({@code LINEAR}, {@code ELLIPSE},
 * {@code SNS_CURVE}), repeat parameter wrapping, and BlendShape additive weight evaluation
 * for the offline software pose evaluator.
 */
final class McpSoftwareInterpolation {

    static final float KEY_EPSILON = 1.0e-6F;
    private static final double WEIGHT_EPSILON = 1.0e-9;
    private static final double MIN_ELLIPSE_ANGLE_RAD = 1.0e-4;
    private static final double MAX_ELLIPSE_ANGLE_RAD = Math.PI - 1.0e-3;

    private McpSoftwareInterpolation() {}

    /** Normalized axis metadata for an ordinary keyform grid dimension. */
    record AxisSpec(
            String guid,
            String parameterId,
            float minimum,
            float defaultValue,
            float maximum,
            List<Float> keys,
            ParameterInterpolation interpolation) {
        AxisSpec(
                final String guid,
                final String parameterId,
                final float minimum,
                final float defaultValue,
                final float maximum,
                final List<Float> keys) {
            this(guid, parameterId, minimum, defaultValue, maximum, keys, null);
        }
    }

    /** Single key sample and its weight along one 1D axis. */
    record AxisWeight(float key, double weight) {}

    /** Evaluated 1D axis sampling result (either weighted linear/SNS samples or an elliptical pair). */
    record AxisSample(
            List<AxisWeight> weights,
            boolean ellipseActive,
            float lowKey,
            float highKey,
            double t,
            double deltaThetaRad,
            int insertPointCount) {

        static AxisSample weighted(final List<AxisWeight> weights) {
            return new AxisSample(weights, false, 0.0F, 0.0F, 0.0, 0.0, 0);
        }

        static AxisSample ellipse(
                final float lowKey,
                final float highKey,
                final double t,
                final double deltaThetaRad,
                final int insertPointCount) {
            final List<AxisWeight> linear = List.of(new AxisWeight(lowKey, 1.0 - t), new AxisWeight(highKey, t));
            return new AxisSample(linear, true, lowKey, highKey, t, deltaThetaRad, insertPointCount);
        }
    }

    /** One grid corner form paired with its normalized scalar weight. */
    record WeightedForm<F>(F form, double weight) {}

    /** Generic BlendShape morph key entry for any authoring snapshot type. */
    record MorphEntry<F>(String parameterGuid, Optional<Float> keyValue, F form) {}

    /** One resolved BlendShape key contribution after subtracting any base form. */
    record MorphContribution<F>(F form, F baseForm, double weight) {}

    /** Resolves a parameter value with repeat wrapping and range clamping. */
    static float resolveParameterValue(
            final String guid,
            final String fallbackParamId,
            final float minimum,
            final float defaultValue,
            final float maximum,
            final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> parametersById,
            final Map<String, String> guidToId,
            final Map<String, Float> params) {
        final String resolvedId = guidToId.getOrDefault(guid, fallbackParamId);
        final McpSoftwarePoseEvaluator.ParameterSpec spec = resolvedId == null ? null : parametersById.get(resolvedId);
        final Float rawObj = resolvedId == null ? null : params.get(resolvedId);
        float value = rawObj != null ? rawObj : (spec != null ? spec.defaultValue() : defaultValue);
        final float min = spec != null ? spec.minimum() : minimum;
        final float max = spec != null ? spec.maximum() : maximum;
        final boolean repeat = spec != null && spec.repeat();
        if (repeat && max > min) {
            final double span = (double) max - (double) min;
            if (value < min || value > max) {
                double shifted = ((double) value - (double) min) % span;
                if (shifted < 0.0) {
                    shifted += span;
                }
                value = (float) (min + shifted);
            }
        }
        return Math.max(min, Math.min(max, value));
    }

    /** Computes 1D axis interpolation weights / elliptical parameters for {@code value}. */
    static AxisSample sampleAxis(
            final List<Float> keys, final float value, final ParameterInterpolation interpolation) {
        if (keys == null || keys.isEmpty()) {
            return AxisSample.weighted(List.of(new AxisWeight(0.0F, 1.0)));
        }
        final TreeSet<Float> sorted = new TreeSet<>();
        for (Float k : keys) {
            if (k != null && Float.isFinite(k)) {
                sorted.add(normalizeZero(k));
            }
        }
        if (sorted.isEmpty()) {
            return AxisSample.weighted(List.of(new AxisWeight(0.0F, 1.0)));
        }
        final List<Float> ordered = new ArrayList<>(sorted);
        final float first = ordered.get(0);
        final float last = ordered.get(ordered.size() - 1);
        if (ordered.size() == 1 || value <= first + KEY_EPSILON) {
            return AxisSample.weighted(List.of(new AxisWeight(first, 1.0)));
        }
        if (value >= last - KEY_EPSILON) {
            return AxisSample.weighted(List.of(new AxisWeight(last, 1.0)));
        }

        int seg = ordered.size() - 2;
        for (int i = 0; i < ordered.size() - 1; i++) {
            if (value >= ordered.get(i) && value <= ordered.get(i + 1)) {
                seg = i;
                break;
            }
        }
        final float lo = ordered.get(seg);
        final float hi = ordered.get(seg + 1);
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

        if (interpolation != null) {
            final ParameterInterpolation.Method method = interpolation.method();
            if (method == ParameterInterpolation.Method.SNS_CURVE) {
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

    /**
     * Evaluates Cubism {@code SNS_CURVE} cubic Hermite / Catmull-Rom weights for segment
     * {@code [seg, seg + 1]} at normalized parameter {@code t in [0, 1]}, optionally quantized
     * across {@code insertPointCount + 1} uniform linear sub-segments.
     */
    static List<AxisWeight> snsCurveWeights(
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

        // Tangent m_i = 0.5*(P_{i+1} - P_{i-1}) for interior knots, one-sided at boundaries.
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
        acc.merge(normalizeZero(key), delta, Double::sum);
    }

    /**
     * Interpolates a 2D point pair along a circular/elliptical arc subtending {@code deltaThetaRad}
     * at normalized {@code t in [0, 1]}, optionally quantized across {@code insertPointCount + 1}
     * uniform chord sub-segments.
     */
    static void interpolateEllipsePoint(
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
     * Evaluates N-D grid weights for scalar attributes (or linear/SNS-curve geometry).
     * When {@code samples} contains {@code SNS_CURVE} axes, weights may include negative cubic
     * spline coefficients whose sum is 1.0.
     */
    static <F> List<WeightedForm<F>> interpolateGridWeights(
            final List<AxisSpec> axes,
            final Map<List<Float>, String> cellToForm,
            final Map<String, F> formByGuid,
            final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> parametersById,
            final Map<String, String> guidToId,
            final Map<String, Float> params) {
        final int dim = axes.size();
        final AxisSample[] samples = new AxisSample[dim];
        for (int d = 0; d < dim; d++) {
            final AxisSpec axis = axes.get(d);
            final float value = resolveParameterValue(
                    axis.guid(),
                    axis.parameterId(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    parametersById,
                    guidToId,
                    params);
            samples[d] = sampleAxis(axis.keys(), value, axis.interpolation());
        }
        return collectWeightedForms(samples, cellToForm, formByGuid);
    }

    /**
     * Evaluates 2D point positions across an N-D keyform grid, honoring {@code ELLIPSE} circular-arc
     * interpolation on any axis configured with {@link ParameterInterpolation.Method#ELLIPSE} and
     * {@code SNS_CURVE} / {@code LINEAR} on all other axes.
     */
    static <F> float[] interpolatePointGrid(
            final List<AxisSpec> axes,
            final Map<List<Float>, String> cellToForm,
            final Map<String, F> formByGuid,
            final java.util.function.Function<F, List<Point2>> pointsExtractor,
            final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> parametersById,
            final Map<String, String> guidToId,
            final Map<String, Float> params) {
        final int dim = axes.size();
        final AxisSample[] samples = new AxisSample[dim];
        boolean hasEllipse = false;
        for (int d = 0; d < dim; d++) {
            final AxisSpec axis = axes.get(d);
            final float value = resolveParameterValue(
                    axis.guid(),
                    axis.parameterId(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    parametersById,
                    guidToId,
                    params);
            samples[d] = sampleAxis(axis.keys(), value, axis.interpolation());
            if (samples[d].ellipseActive()) {
                hasEllipse = true;
            }
        }
        if (!hasEllipse) {
            final List<WeightedForm<F>> weighted = collectWeightedForms(samples, cellToForm, formByGuid);
            if (weighted.isEmpty()) {
                return null;
            }
            final int count = pointsExtractor.apply(weighted.get(0).form()).size();
            final double[] acc = new double[count * 2];
            for (WeightedForm<F> wf : weighted) {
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
        return contractPointGrid(0, samples, new Float[dim], cellToForm, formByGuid, pointsExtractor);
    }

    private static <F> float[] contractPointGrid(
            final int axisIndex,
            final AxisSample[] samples,
            final Float[] tuple,
            final Map<List<Float>, String> cellToForm,
            final Map<String, F> formByGuid,
            final java.util.function.Function<F, List<Point2>> pointsExtractor) {
        if (axisIndex == samples.length) {
            final String formGuid = cellToForm.get(List.of(tuple));
            if (formGuid == null) {
                return null;
            }
            final F form = formByGuid.get(formGuid);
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
        if (sample.ellipseActive()) {
            tuple[axisIndex] = sample.lowKey();
            final float[] lowPts =
                    contractPointGrid(axisIndex + 1, samples, tuple, cellToForm, formByGuid, pointsExtractor);
            tuple[axisIndex] = sample.highKey();
            final float[] highPts =
                    contractPointGrid(axisIndex + 1, samples, tuple, cellToForm, formByGuid, pointsExtractor);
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
            tuple[axisIndex] = aw.key();
            final float[] sub =
                    contractPointGrid(axisIndex + 1, samples, tuple, cellToForm, formByGuid, pointsExtractor);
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
        final double inv = Math.abs(totalWeight - 1.0) <= WEIGHT_EPSILON ? 1.0 : 1.0 / totalWeight;
        final float[] out = new float[acc.length];
        for (int i = 0; i < acc.length; i++) {
            out[i] = (float) (acc[i] * inv);
        }
        return out;
    }

    private static <F> List<WeightedForm<F>> collectWeightedForms(
            final AxisSample[] samples, final Map<List<Float>, String> cellToForm, final Map<String, F> formByGuid) {
        final List<WeightedForm<F>> raw = new ArrayList<>();
        final Float[] tuple = new Float[samples.length];
        accumulateCorners(0, 1.0, samples, tuple, cellToForm, formByGuid, raw);
        if (raw.isEmpty()) {
            return List.of();
        }
        double totalWeight = 0.0;
        for (WeightedForm<F> wf : raw) {
            totalWeight += wf.weight();
        }
        if (Math.abs(totalWeight) <= WEIGHT_EPSILON) {
            return List.of();
        }
        if (Math.abs(totalWeight - 1.0) <= WEIGHT_EPSILON) {
            return raw;
        }
        final List<WeightedForm<F>> normalized = new ArrayList<>(raw.size());
        for (WeightedForm<F> wf : raw) {
            normalized.add(new WeightedForm<>(wf.form(), wf.weight() / totalWeight));
        }
        return normalized;
    }

    private static <F> void accumulateCorners(
            final int axisIndex,
            final double weight,
            final AxisSample[] samples,
            final Float[] tuple,
            final Map<List<Float>, String> cellToForm,
            final Map<String, F> formByGuid,
            final List<WeightedForm<F>> out) {
        if (axisIndex == samples.length) {
            final String formGuid = cellToForm.get(List.of(tuple));
            if (formGuid != null) {
                final F form = formByGuid.get(formGuid);
                if (form != null) {
                    out.add(new WeightedForm<>(form, weight));
                }
            }
            return;
        }
        for (AxisWeight aw : samples[axisIndex].weights()) {
            final double nextWeight = weight * aw.weight();
            if (Math.abs(nextWeight) <= WEIGHT_EPSILON) {
                continue;
            }
            tuple[axisIndex] = aw.key();
            accumulateCorners(axisIndex + 1, nextWeight, samples, tuple, cellToForm, formByGuid, out);
        }
    }

    /**
     * Evaluates all BlendShape morph key groups and returns additive weighted contributions
     * {@code (form, baseForm, weight)} where {@code baseForm} is subtracted from {@code form}
     * when present (otherwise {@code form} is already a zero-based delta).
     */
    static <F> List<MorphContribution<F>> evaluateMorphContributions(
            final List<MorphEntry<F>> entries,
            final F explicitBaseForm,
            final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> parametersById,
            final Map<String, String> guidToId,
            final Map<String, Float> params) {
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        final Map<String, List<MorphEntry<F>>> byParam = new LinkedHashMap<>();
        for (MorphEntry<F> entry : entries) {
            byParam.computeIfAbsent(entry.parameterGuid(), ignored -> new ArrayList<>())
                    .add(entry);
        }

        final List<MorphContribution<F>> contributions = new ArrayList<>();
        for (Map.Entry<String, List<MorphEntry<F>>> group : byParam.entrySet()) {
            final String paramGuid = group.getKey();
            final String paramId = guidToId.get(paramGuid);
            final McpSoftwarePoseEvaluator.ParameterSpec spec = paramId == null ? null : parametersById.get(paramId);
            final float defaultVal = spec != null ? spec.defaultValue() : 0.0F;
            final float minVal = spec != null ? spec.minimum() : Float.NEGATIVE_INFINITY;
            final float maxVal = spec != null ? spec.maximum() : Float.POSITIVE_INFINITY;
            final float currentVal = spec != null
                    ? resolveParameterValue(
                            paramGuid, paramId, minVal, defaultVal, maxVal, parametersById, guidToId, params)
                    : defaultVal;

            F groupBase = explicitBaseForm;
            final List<KeyedForm<F>> keyed = new ArrayList<>();
            for (MorphEntry<F> e : group.getValue()) {
                if (e.keyValue().isEmpty()) {
                    if (groupBase == null) {
                        groupBase = e.form();
                    }
                } else {
                    keyed.add(new KeyedForm<>(normalizeZero(e.keyValue().get()), e.form(), false));
                }
            }
            if (keyed.isEmpty()) {
                continue;
            }
            keyed.sort(Comparator.comparingDouble(KeyedForm::key));

            // Insert neutral zero-delta anchor at parameter defaultValue if no key sits there.
            boolean hasDefaultAnchor = false;
            for (KeyedForm<F> kf : keyed) {
                if (Math.abs(kf.key() - defaultVal) <= KEY_EPSILON) {
                    hasDefaultAnchor = true;
                    if (groupBase == null) {
                        groupBase = kf.form();
                    }
                    break;
                }
            }
            if (!hasDefaultAnchor) {
                keyed.add(new KeyedForm<>(normalizeZero(defaultVal), groupBase, true));
                keyed.sort(Comparator.comparingDouble(KeyedForm::key));
            }

            // Bracket currentVal across sorted morph keys.
            final KeyedForm<F> first = keyed.get(0);
            final KeyedForm<F> last = keyed.get(keyed.size() - 1);
            if (keyed.size() == 1 || currentVal <= first.key() + KEY_EPSILON) {
                if (!first.isNeutralAnchor() && first.form() != null && first.form() != groupBase) {
                    contributions.add(new MorphContribution<>(first.form(), groupBase, 1.0));
                }
            } else if (currentVal >= last.key() - KEY_EPSILON) {
                if (!last.isNeutralAnchor() && last.form() != null && last.form() != groupBase) {
                    contributions.add(new MorphContribution<>(last.form(), groupBase, 1.0));
                }
            } else {
                for (int i = 0; i < keyed.size() - 1; i++) {
                    final KeyedForm<F> lo = keyed.get(i);
                    final KeyedForm<F> hi = keyed.get(i + 1);
                    if (currentVal >= lo.key() && currentVal <= hi.key()) {
                        final double span = (double) hi.key() - (double) lo.key();
                        final double t = span <= KEY_EPSILON
                                ? 0.0
                                : Math.max(0.0, Math.min(1.0, ((double) currentVal - (double) lo.key()) / span));
                        final double wLo = 1.0 - t;
                        final double wHi = t;
                        if (wLo > WEIGHT_EPSILON
                                && !lo.isNeutralAnchor()
                                && lo.form() != null
                                && lo.form() != groupBase) {
                            contributions.add(new MorphContribution<>(lo.form(), groupBase, wLo));
                        }
                        if (wHi > WEIGHT_EPSILON
                                && !hi.isNeutralAnchor()
                                && hi.form() != null
                                && hi.form() != groupBase) {
                            contributions.add(new MorphContribution<>(hi.form(), groupBase, wHi));
                        }
                        break;
                    }
                }
            }
        }
        return contributions;
    }

    private record KeyedForm<F>(float key, F form, boolean isNeutralAnchor) {}

    /** Adds a weighted color delta {@code (color - baseColor) * weight} onto an RGB accumulator. */
    static void accumulateColorDelta(
            final Optional<Color> formColor,
            final Optional<Color> baseColor,
            final double weight,
            final double[] rgbDelta) {
        if (formColor.isEmpty()) {
            return;
        }
        final Color c = formColor.get();
        final float br = baseColor.map(Color::red).orElse(0.0F);
        final float bg = baseColor.map(Color::green).orElse(0.0F);
        final float bb = baseColor.map(Color::blue).orElse(0.0F);
        rgbDelta[0] += weight * (c.red() - br);
        rgbDelta[1] += weight * (c.green() - bg);
        rgbDelta[2] += weight * (c.blue() - bb);
    }

    static float normalizeZero(final float value) {
        return value == 0.0F ? 0.0F : value;
    }
}
