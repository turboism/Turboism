package dev.turboism.plugin.mcp.geometry;

import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator;
import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator.AxisSample;
import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator.AxisWeight;
import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator.FloatTupleKey;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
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
public final class McpSoftwareInterpolation {

    /** Key matching tolerance in parameter units. */
    public static final float KEY_EPSILON = McpCompiledGridEvaluator.KEY_EPSILON;

    private static final int MAX_DENSE_GRID_CELLS = 65_536;
    /** Weight normalization tolerance. */
    public static final double WEIGHT_EPSILON = McpCompiledGridEvaluator.WEIGHT_EPSILON;
    /** Minimum elliptical sweep angle in radians. */
    public static final double MIN_ELLIPSE_ANGLE_RAD = McpCompiledGridEvaluator.MIN_ELLIPSE_ANGLE_RAD;
    /** Maximum elliptical sweep angle in radians. */
    public static final double MAX_ELLIPSE_ANGLE_RAD = McpCompiledGridEvaluator.MAX_ELLIPSE_ANGLE_RAD;

    private McpSoftwareInterpolation() {}

    /** Normalized axis metadata for an ordinary keyform grid dimension. */
    public record AxisSpec(
            String guid,
            String parameterId,
            float minimum,
            float defaultValue,
            float maximum,
            List<Float> keys,
            ParameterInterpolation interpolation) {
        /**
         * Creates a new {@code AxisSpec} instance.
         *
         * @param guid the guid
         * @param parameterId the parameter id
         * @param minimum the minimum
         * @param defaultValue the default value
         * @param maximum the maximum
         * @param keys the keys
         */
        public AxisSpec(
                final String guid,
                final String parameterId,
                final float minimum,
                final float defaultValue,
                final float maximum,
                final List<Float> keys) {
            this(guid, parameterId, minimum, defaultValue, maximum, keys, null);
        }
    }

    /** One grid corner form paired with its normalized scalar weight. */
    public record WeightedForm<F>(F form, double weight) implements McpCompiledGridEvaluator.WeightedEntry<F> {}

    /** Generic BlendShape morph key entry for any authoring snapshot type. */
    public record MorphEntry<F>(String parameterGuid, Optional<Float> keyValue, F form) {}

    /** One resolved BlendShape key contribution after subtracting any base form. */
    public record MorphContribution<F>(F form, F baseForm, double weight)
            implements McpCompiledGridEvaluator.MorphDelta<F> {}

    /**
     * Resolves a parameter value with repeat wrapping and range clamping.
     *
     * @param guid the guid
     * @param fallbackParamId the fallback param id
     * @param minimum the minimum
     * @param defaultValue the default value
     * @param maximum the maximum
     * @param parametersById the parameters by id
     * @param guidToId the guid to id
     * @param params the params
     * @return the result
     */
    public static float resolveParameterValue(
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
    public static List<AxisWeight> snsCurveWeights(
            final List<Float> orderedKeys, final int seg, final double t, final int insertPointCount) {
        return McpCompiledGridEvaluator.snsCurveWeights(orderedKeys, seg, t, insertPointCount);
    }

    /**
     * Interpolates a 2D point pair along a circular/elliptical arc subtending {@code deltaThetaRad}
     * at normalized {@code t in [0, 1]}, optionally quantized across {@code insertPointCount + 1}
     * uniform chord sub-segments.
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
        McpCompiledGridEvaluator.interpolateEllipsePoint(x0, y0, x1, y1, deltaThetaRad, t, insertPointCount, outXY);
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
     * @param <F> the keyform record type
     * @param axes the axes
     * @param cellToForm the cell to form
     * @param formByGuid the form by guid
     * @param pointsExtractor the points extractor
     * @param parametersById the parameters by id
     * @param guidToId the guid to id
     * @param params the params
     * @return the result
     */
    public static <F> float[] interpolatePointGrid(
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

    // ---- Precompiled keyform grid support ----

    /** Precompiled axis metadata with sorted unique keys and resolved parameter bounds. */
    public record CompiledAxis(
            String guid,
            String resolvedParameterId,
            float minimum,
            float defaultValue,
            float maximum,
            boolean repeat,
            float[] sortedKeys,
            ParameterInterpolation interpolation)
            implements McpCompiledGridEvaluator.GridAxisView {}

    /** Raw cell coordinates before compilation into dense/sparse lookup structures. */
    record RawCell(String formGuid, String[] guids, float[] values) {}

    /** Immutable precompiled N-D keyform grid supporting dense O(1) indexing and sparse fallback. */
    public static final class CompiledKeyformGrid<F> implements McpCompiledGridEvaluator.GridView<F> {
        private final CompiledAxis[] axes;
        private final int[] strides;
        private final Object[] denseCells;
        private final Map<FloatTupleKey, F> sparseCells;
        private final boolean hasSnsCurve;
        private final boolean hasEllipse;

        private CompiledKeyformGrid(
                final CompiledAxis[] axes,
                final int[] strides,
                final Object[] denseCells,
                final Map<FloatTupleKey, F> sparseCells,
                final boolean hasSnsCurve,
                final boolean hasEllipse) {
            this.axes = axes;
            this.strides = strides;
            this.denseCells = denseCells;
            this.sparseCells = sparseCells;
            this.hasSnsCurve = hasSnsCurve;
            this.hasEllipse = hasEllipse;
        }

        /** Returns the compiled axes. */
        @Override
        public CompiledAxis[] axes() {
            return axes;
        }

        /** Returns dense array strides, or {@code null} for sparse grids. */
        @Override
        public int[] strides() {
            return strides;
        }

        /** Returns dense backing storage, or {@code null} for sparse grids. */
        @Override
        public Object[] denseCells() {
            return denseCells;
        }

        /** Returns sparse backing map, or {@code null} for dense grids. */
        @Override
        public Map<FloatTupleKey, F> sparseCells() {
            return sparseCells;
        }

        /** Returns whether any axis uses SNS curve interpolation. */
        @Override
        public boolean hasSnsCurve() {
            return hasSnsCurve;
        }

        /** Returns whether any axis uses elliptical interpolation. */
        public boolean hasEllipse() {
            return hasEllipse;
        }

        static <F> CompiledKeyformGrid<F> build(
                final CompiledAxis[] axes, final List<RawCell> rawCells, final Map<String, F> formByGuid) {
            final int dim = axes.length;
            boolean hasSnsCurve = false;
            boolean hasEllipse = false;
            boolean canUseDense = dim > 0;
            long denseProduct = 1L;
            for (int d = 0; d < dim; d++) {
                final ParameterInterpolation interp = axes[d].interpolation();
                if (interp != null) {
                    if (interp.method() == ParameterInterpolation.Method.SNS_CURVE) {
                        hasSnsCurve = true;
                    } else if (interp.method() == ParameterInterpolation.Method.ELLIPSE) {
                        hasEllipse = true;
                    }
                }
                if (canUseDense) {
                    final int keyCount = axes[d].sortedKeys().length;
                    if (keyCount == 0 || denseProduct > MAX_DENSE_GRID_CELLS / keyCount) {
                        canUseDense = false;
                    } else {
                        denseProduct *= keyCount;
                    }
                }
            }

            final float[] coords = new float[dim];
            final boolean[] present = new boolean[dim];
            if (canUseDense) {
                final int[] strides = new int[dim];
                int stride = 1;
                for (int d = dim - 1; d >= 0; d--) {
                    strides[d] = stride;
                    stride *= axes[d].sortedKeys().length;
                }
                final Object[] denseCells = new Object[(int) denseProduct];
                for (RawCell cell : rawCells) {
                    if (!extractCellCoordinates(axes, cell.guids(), cell.values(), coords, present)) {
                        continue;
                    }
                    int flatIndex = 0;
                    boolean allKeysMatched = true;
                    for (int d = 0; d < dim; d++) {
                        final int keyIdx = findExactKeyIndex(axes[d].sortedKeys(), coords[d]);
                        if (keyIdx < 0) {
                            allKeysMatched = false;
                            break;
                        }
                        flatIndex += keyIdx * strides[d];
                    }
                    if (allKeysMatched) {
                        denseCells[flatIndex] = formByGuid.get(cell.formGuid());
                    }
                }
                return new CompiledKeyformGrid<>(axes, strides, denseCells, null, hasSnsCurve, hasEllipse);
            }

            final Map<FloatTupleKey, F> sparseCells = new HashMap<>(rawCells.size());
            for (RawCell cell : rawCells) {
                if (!extractCellCoordinates(axes, cell.guids(), cell.values(), coords, present)) {
                    continue;
                }
                final FloatTupleKey key = new FloatTupleKey(coords.clone());
                final F form = formByGuid.get(cell.formGuid());
                if (form != null) {
                    sparseCells.put(key, form);
                } else {
                    sparseCells.remove(key);
                }
            }
            return new CompiledKeyformGrid<>(
                    axes, null, null, Collections.unmodifiableMap(sparseCells), hasSnsCurve, hasEllipse);
        }
    }

    static CompiledAxis compileAxis(
            final String guid,
            final String fallbackParamId,
            final float minimum,
            final float defaultValue,
            final float maximum,
            final List<Float> keys,
            final ParameterInterpolation interpolation,
            final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> parametersById,
            final Map<String, String> guidToId) {
        final String resolvedId = guidToId.getOrDefault(guid, fallbackParamId);
        final McpSoftwarePoseEvaluator.ParameterSpec spec = resolvedId == null ? null : parametersById.get(resolvedId);
        final float min = spec != null ? spec.minimum() : minimum;
        final float def = spec != null ? spec.defaultValue() : defaultValue;
        final float max = spec != null ? spec.maximum() : maximum;
        final boolean repeat = spec != null && spec.repeat();
        return new CompiledAxis(guid, resolvedId, min, def, max, repeat, sortAndDeduplicateKeys(keys), interpolation);
    }

    private static float[] sortAndDeduplicateKeys(final List<Float> keys) {
        if (keys == null || keys.isEmpty()) {
            return new float[0];
        }
        final float[] raw = new float[keys.size()];
        int validCount = 0;
        for (int i = 0; i < keys.size(); i++) {
            final Float k = keys.get(i);
            if (k != null && Float.isFinite(k)) {
                raw[validCount++] = normalizeZero(k);
            }
        }
        if (validCount == 0) {
            return new float[0];
        }
        Arrays.sort(raw, 0, validCount);
        int uniqueCount = 1;
        for (int i = 1; i < validCount; i++) {
            if (Float.compare(raw[i], raw[uniqueCount - 1]) != 0) {
                raw[uniqueCount++] = raw[i];
            }
        }
        return uniqueCount == raw.length ? raw : Arrays.copyOf(raw, uniqueCount);
    }

    private static boolean extractCellCoordinates(
            final CompiledAxis[] axes,
            final String[] coordGuids,
            final float[] coordValues,
            final float[] outCoords,
            final boolean[] outPresent) {
        final int dim = axes.length;
        Arrays.fill(outPresent, false);
        for (int i = 0; i < coordGuids.length; i++) {
            final String cGuid = coordGuids[i];
            final float cVal = normalizeZero(coordValues[i]);
            for (int d = 0; d < dim; d++) {
                if (axes[d].guid().equals(cGuid)) {
                    outCoords[d] = cVal;
                    outPresent[d] = true;
                }
            }
        }
        for (int d = 0; d < dim; d++) {
            if (!outPresent[d]) {
                return false;
            }
        }
        return true;
    }

    private static int findExactKeyIndex(final float[] sortedKeys, final float target) {
        return McpCompiledGridEvaluator.findExactKeyIndex(sortedKeys, target);
    }

    /** Evaluates weighted forms on a precompiled grid without per-pose axis sorting or map allocation. */
    static <F> List<WeightedForm<F>> interpolateCompiledGridWeights(
            final CompiledKeyformGrid<F> grid, final Map<String, Float> params) {
        return McpCompiledGridEvaluator.interpolateCompiledGridWeights(grid, params, WeightedForm::new);
    }

    /** Evaluates 2D point positions on a precompiled grid when at least one axis uses {@code ELLIPSE}. */
    static <F> float[] interpolateCompiledPointGrid(
            final CompiledKeyformGrid<F> grid,
            final java.util.function.Function<F, List<Point2>> pointsExtractor,
            final Map<String, Float> params) {
        return McpCompiledGridEvaluator.interpolateCompiledPointGrid(grid, pointsExtractor, params);
    }
}
