package dev.turboism.plugin.mcp.geometry.pose;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator;
import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator.AxisSample;
import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator.AxisWeight;
import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator.FloatTupleKey;
import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator.GridAxisView;
import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator.GridView;
import dev.turboism.plugin.mcp.geometry.eval.McpGridAxisSamplingAndContraction;
import dev.turboism.plugin.mcp.geometry.eval.McpGridAxisSamplingAndContraction.PointGridNavigator;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class McpGridAxisSamplingAndContractionTest {

    private record SimpleAxisView(
            String resolvedParameterId,
            float minimum,
            float defaultValue,
            float maximum,
            boolean repeat,
            float[] sortedKeys,
            ParameterInterpolation interpolation)
            implements GridAxisView {}

    private record SimpleGridView<F>(
            GridAxisView[] axes,
            int[] strides,
            Object[] denseCells,
            Map<FloatTupleKey, F> sparseCells,
            boolean hasSnsCurve)
            implements GridView<F> {}

    private static final class GridFixture {
        final List<McpSoftwareInterpolation.AxisSpec> regularAxes;
        final Map<List<Float>, String> cellToForm;
        final Map<String, List<Point2>> formByGuid;
        final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> paramsById;
        final Map<String, String> guidToId;
        final GridView<List<Point2>> denseGrid;
        final GridView<List<Point2>> sparseGrid;

        GridFixture(
                final List<McpSoftwareInterpolation.AxisSpec> regularAxes,
                final Map<List<Float>, String> cellToForm,
                final Map<String, List<Point2>> formByGuid) {
            this.regularAxes = regularAxes;
            this.cellToForm = cellToForm;
            this.formByGuid = formByGuid;
            this.paramsById = new HashMap<>();
            this.guidToId = new HashMap<>();

            final int dim = regularAxes.size();
            final McpSoftwareInterpolation.CompiledAxis[] compiledAxes = new McpSoftwareInterpolation.CompiledAxis[dim];
            final GridAxisView[] gridAxes = new GridAxisView[dim];
            boolean hasSns = false;
            int totalCells = 1;
            for (int d = 0; d < dim; d++) {
                final McpSoftwareInterpolation.AxisSpec spec = regularAxes.get(d);
                this.guidToId.put(spec.guid(), spec.parameterId());
                this.paramsById.put(
                        spec.parameterId(),
                        new McpSoftwarePoseEvaluator.ParameterSpec(
                                d,
                                spec.parameterId(),
                                spec.guid(),
                                spec.minimum(),
                                spec.maximum(),
                                spec.defaultValue(),
                                spec.defaultValue(),
                                false,
                                List.of(),
                                false,
                                new float[0]));
                compiledAxes[d] = McpSoftwareInterpolation.compileAxis(
                        spec.guid(),
                        spec.parameterId(),
                        spec.minimum(),
                        spec.defaultValue(),
                        spec.maximum(),
                        spec.keys(),
                        spec.interpolation(),
                        this.paramsById,
                        this.guidToId);
                gridAxes[d] = new SimpleAxisView(
                        compiledAxes[d].resolvedParameterId(),
                        compiledAxes[d].minimum(),
                        compiledAxes[d].defaultValue(),
                        compiledAxes[d].maximum(),
                        compiledAxes[d].repeat(),
                        compiledAxes[d].sortedKeys(),
                        compiledAxes[d].interpolation());
                if (spec.interpolation() != null
                        && spec.interpolation().method() == ParameterInterpolation.Method.SNS_CURVE) {
                    hasSns = true;
                }
                totalCells *= Math.max(1, compiledAxes[d].sortedKeys().length);
            }

            final int[] strides = new int[dim];
            int stride = 1;
            for (int d = dim - 1; d >= 0; d--) {
                strides[d] = stride;
                stride *= Math.max(1, compiledAxes[d].sortedKeys().length);
            }
            final Object[] denseCells = new Object[totalCells];
            final Map<FloatTupleKey, List<Point2>> sparseCells = new HashMap<>();
            for (Map.Entry<List<Float>, String> entry : cellToForm.entrySet()) {
                final List<Float> coords = entry.getKey();
                final List<Point2> form = formByGuid.get(entry.getValue());
                if (form == null) {
                    continue;
                }
                final float[] raw = new float[dim];
                int flatIdx = 0;
                boolean matched = true;
                for (int d = 0; d < dim; d++) {
                    raw[d] = McpSoftwareInterpolation.normalizeZero(coords.get(d));
                    final int keyIdx = McpCompiledGridEvaluator.findExactKeyIndex(compiledAxes[d].sortedKeys(), raw[d]);
                    if (keyIdx < 0) {
                        matched = false;
                    } else {
                        flatIdx += keyIdx * strides[d];
                    }
                }
                if (matched) {
                    denseCells[flatIdx] = form;
                }
                sparseCells.put(new FloatTupleKey(raw), form);
            }
            this.denseGrid = new SimpleGridView<>(gridAxes, strides, denseCells, null, hasSns);
            this.sparseGrid = new SimpleGridView<>(gridAxes, null, null, sparseCells, hasSns);
        }

        float[] evaluateRegular(final Map<String, Float> params) {
            return McpSoftwareInterpolation.interpolatePointGrid(
                    regularAxes, cellToForm, formByGuid, p -> p, paramsById, guidToId, params);
        }

        float[] evaluateDense(final Map<String, Float> params) {
            return McpCompiledGridEvaluator.interpolateCompiledPointGrid(denseGrid, p -> p, params);
        }

        float[] evaluateSparse(final Map<String, Float> params) {
            return McpCompiledGridEvaluator.interpolateCompiledPointGrid(sparseGrid, p -> p, params);
        }

        float[] assertAllPathsIdentical(final Map<String, Float> params) {
            final float[] regular = evaluateRegular(params);
            final float[] dense = evaluateDense(params);
            final float[] sparse = evaluateSparse(params);
            assertArrayEquals(regular, dense, "Dense compiled path diverged from regular path for " + params);
            assertArrayEquals(regular, sparse, "Sparse compiled path diverged from regular path for " + params);
            return regular;
        }
    }

    @Test
    void sampleAxisHandlesBoundarySnappingNegativeZeroAndDegenerateSpan() {
        // Empty and non-finite inputs fall back to 0.0F with weight 1.0
        final AxisSample empty = McpGridAxisSamplingAndContraction.sampleSortedAxis(new float[0], 0.5F, null);
        assertEquals(List.of(new AxisWeight(0.0F, 1.0)), empty.weights());
        final AxisSample nonFinite = McpSoftwareInterpolation.sampleAxis(
                Arrays.asList(null, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY), 0.5F, null);
        assertEquals(empty, nonFinite);

        // Negative zero normalization & deduplication
        final AxisSample negZero = McpSoftwareInterpolation.sampleAxis(List.of(-0.0F, 0.0F, 1.0F), -0.0F, null);
        assertEquals(1, negZero.weights().size());
        assertEquals(0, Float.compare(0.0F, negZero.weights().get(0).key()));
        assertEquals(1.0, negZero.weights().get(0).weight());

        // KEY_EPSILON snapping at first, last, and segment boundaries
        final float[] keys = new float[] {0.0F, 1.0F, 2.0F};
        final float eps = McpCompiledGridEvaluator.KEY_EPSILON;
        assertEquals(
                List.of(new AxisWeight(0.0F, 1.0)),
                McpGridAxisSamplingAndContraction.sampleSortedAxis(keys, eps * 0.5F, null)
                        .weights());
        assertEquals(
                List.of(new AxisWeight(2.0F, 1.0)),
                McpGridAxisSamplingAndContraction.sampleSortedAxis(keys, 2.0F - eps * 0.5F, null)
                        .weights());
        assertEquals(
                List.of(new AxisWeight(1.0F, 1.0)),
                McpGridAxisSamplingAndContraction.sampleSortedAxis(keys, 1.0F - eps * 0.5F, null)
                        .weights());
        assertEquals(
                List.of(new AxisWeight(1.0F, 1.0)),
                McpGridAxisSamplingAndContraction.sampleSortedAxis(keys, 1.0F + eps * 0.5F, null)
                        .weights());

        // Degenerate span <= KEY_EPSILON snaps to lo
        final float[] tightKeys = new float[] {0.0F, 0.5F, 0.5F + eps * 0.5F, 1.0F};
        final AxisSample tightSample =
                McpGridAxisSamplingAndContraction.sampleSortedAxis(tightKeys, 0.5F + eps * 0.25F, null);
        assertEquals(List.of(new AxisWeight(0.5F, 1.0)), tightSample.weights());
    }

    @Test
    void sampleAxisHandlesEllipseAngleClampingAndMinThresholdFallback() {
        final float[] keys = new float[] {0.0F, 1.0F};

        // Below MIN_ELLIPSE_ANGLE_RAD falls back to linear weighted sample
        final ParameterInterpolation tinyAngle =
                new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 0, 1.0e-5F);
        final AxisSample tiny = McpGridAxisSamplingAndContraction.sampleSortedAxis(keys, 0.5F, tinyAngle);
        assertFalse(tiny.ellipseActive());
        assertEquals(List.of(new AxisWeight(0.0F, 0.5), new AxisWeight(1.0F, 0.5)), tiny.weights());

        // Above MAX_ELLIPSE_ANGLE_RAD clamps magnitude
        final ParameterInterpolation hugePos =
                new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 3, 500.0F);
        final AxisSample posSample = McpGridAxisSamplingAndContraction.sampleSortedAxis(keys, 0.4F, hugePos);
        assertTrue(posSample.ellipseActive());
        assertEquals(McpCompiledGridEvaluator.MAX_ELLIPSE_ANGLE_RAD, posSample.deltaThetaRad(), 1e-12);
        assertEquals(3, posSample.insertPointCount());
    }

    @Test
    void regularDenseAndSparsePathsMatchBitForBitAcrossEllipseSnsAndNegativeZero() {
        final var axisEllipse = new McpSoftwareInterpolation.AxisSpec(
                "g-ell",
                "ParamEll",
                0.0F,
                0.0F,
                1.0F,
                List.of(-0.0F, 1.0F),
                new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 4, 240.0F));
        final var axisSns = new McpSoftwareInterpolation.AxisSpec(
                "g-sns",
                "ParamSns",
                0.0F,
                0.0F,
                2.0F,
                List.of(-0.0F, 1.0F, 2.0F),
                new ParameterInterpolation(ParameterInterpolation.Method.SNS_CURVE, 3, 1.0F));

        final Map<String, List<Point2>> forms = Map.of(
                "f00", List.of(new Point2(0f, 0f), new Point2(10f, 0f)),
                "f01", List.of(new Point2(0f, 50f), new Point2(10f, 60f)),
                "f02", List.of(new Point2(0f, 100f), new Point2(10f, 90f)),
                "f10", List.of(new Point2(100f, 0f), new Point2(110f, 10f)),
                "f11", List.of(new Point2(100f, 80f), new Point2(110f, 70f)),
                "f12", List.of(new Point2(100f, 100f), new Point2(110f, 110f)));
        final Map<List<Float>, String> cells = Map.of(
                List.of(0.0F, 0.0F), "f00",
                List.of(0.0F, 1.0F), "f01",
                List.of(0.0F, 2.0F), "f02",
                List.of(1.0F, 0.0F), "f10",
                List.of(1.0F, 1.0F), "f11",
                List.of(1.0F, 2.0F), "f12");

        final var fixture = new GridFixture(List.of(axisEllipse, axisSns), cells, forms);

        final float[] mid = fixture.assertAllPathsIdentical(Map.of("ParamEll", 0.5F, "ParamSns", 0.65F));
        assertNotNull(mid);
        assertEquals(4, mid.length);

        // Boundary KEY_EPSILON snapping and -0.0F
        fixture.assertAllPathsIdentical(Map.of("ParamEll", -0.0F, "ParamSns", 1.0F));
        fixture.assertAllPathsIdentical(
                Map.of("ParamEll", McpCompiledGridEvaluator.KEY_EPSILON * 0.5F, "ParamSns", 1.5F));
        fixture.assertAllPathsIdentical(
                Map.of("ParamEll", 1.0F - McpCompiledGridEvaluator.KEY_EPSILON * 0.5F, "ParamSns", 0.25F));
    }

    @Test
    void regularDenseAndSparsePathsMatchForEllipseMissingLeafFallbackAndNonUnitWeights() {
        final var axisEllipse = new McpSoftwareInterpolation.AxisSpec(
                "g-ell",
                "ParamEll",
                0.0F,
                0.0F,
                1.0F,
                List.of(0.0F, 1.0F),
                new ParameterInterpolation(ParameterInterpolation.Method.ELLIPSE, 0, 90.0F));
        final var axisLinear = new McpSoftwareInterpolation.AxisSpec(
                "g-lin",
                "ParamLin",
                0.0F,
                0.0F,
                1.0F,
                List.of(0.0F, 1.0F),
                new ParameterInterpolation(ParameterInterpolation.Method.LINEAR, 0, 1.0F));

        final Map<String, List<Point2>> forms = Map.of(
                "lowOnly", List.of(new Point2(10f, 20f)),
                "highOnly", List.of(new Point2(80f, 40f)));

        // Case 1: ELLIPSE low leaf missing, high leaf present -> falls back to high leaf
        final var missingLow = new GridFixture(List.of(axisEllipse), Map.of(List.of(1.0F), "highOnly"), forms);
        final float[] fallbackHigh = missingLow.assertAllPathsIdentical(Map.of("ParamEll", 0.5F));
        assertArrayEquals(new float[] {80f, 40f}, fallbackHigh);

        // Case 2: ELLIPSE high leaf missing, low leaf present -> falls back to low leaf
        final var missingHigh = new GridFixture(List.of(axisEllipse), Map.of(List.of(0.0F), "lowOnly"), forms);
        final float[] fallbackLow = missingHigh.assertAllPathsIdentical(Map.of("ParamEll", 0.5F));
        assertArrayEquals(new float[] {10f, 20f}, fallbackLow);

        // Case 3: Both leaves missing -> returns null across all three paths
        final var missingBoth = new GridFixture(List.of(axisEllipse), Map.of(), forms);
        assertNull(missingBoth.assertAllPathsIdentical(Map.of("ParamEll", 0.5F)));

        // Case 4: 2D grid with active ELLIPSE axis + LINEAR axis missing one corner ->
        // triggers non-unit weight normalization (totalWeight = 0.25 != 1.0) in contraction
        final var partial2D = new GridFixture(
                List.of(axisLinear, axisEllipse),
                Map.of(
                        List.of(0.0F, 0.0F), "lowOnly",
                        List.of(0.0F, 1.0F), "highOnly"),
                forms);
        final float[] normalized = partial2D.assertAllPathsIdentical(Map.of("ParamLin", 0.75F, "ParamEll", 0.5F));
        assertNotNull(normalized);
        // Since only ParamLin=0.0 exists, normalization divides by 0.25 so result matches ParamLin=0.0 exactly
        final float[] atZero = partial2D.assertAllPathsIdentical(Map.of("ParamLin", 0.0F, "ParamEll", 0.5F));
        assertArrayEquals(atZero, normalized);
    }

    @Test
    void contractPointGridHandlesZeroTotalWeightNormalizationAndNegativeStepSkip() {
        final Map<Float, List<Point2>> leafByKey = Map.of(
                0.0F, List.of(new Point2(10f, 20f)),
                1.0F, List.of(new Point2(30f, 60f)));
        final PointGridNavigator<List<Point2>> navigator = new PointGridNavigator<>() {
            @Override
            public int step(final int axisIndex, final int state, final float key) {
                if (Float.compare(key, 0.0F) == 0) {
                    return 0;
                }
                if (Float.compare(key, 1.0F) == 0) {
                    return 1;
                }
                return -1;
            }

            @Override
            public List<Point2> leaf(final int state) {
                return leafByKey.get(state == 0 ? 0.0F : 1.0F);
            }
        };

        // Zero total weight (within WEIGHT_EPSILON) returns null
        final AxisSample zeroWeightSample =
                AxisSample.weighted(List.of(new AxisWeight(0.0F, 0.5), new AxisWeight(1.0F, -0.5)));
        assertNull(McpGridAxisSamplingAndContraction.contractPointGrid(
                new AxisSample[] {zeroWeightSample}, navigator, p -> p));

        // Non-unit total weight with skipped negative-step key normalizes properly
        final AxisSample nonUnitSample = AxisSample.weighted(
                List.of(new AxisWeight(0.0F, 0.2), new AxisWeight(99.0F, 0.5), new AxisWeight(1.0F, 0.6)));
        final float[] result = McpGridAxisSamplingAndContraction.contractPointGrid(
                new AxisSample[] {nonUnitSample}, navigator, p -> p);
        assertNotNull(result);
        // (0.2 * [10, 20] + 0.6 * [30, 60]) / 0.8 = [25, 50]
        assertEquals(25.0F, result[0], 1e-5F);
        assertEquals(50.0F, result[1], 1e-5F);

        // toFlatPoints flattens interleaved coordinates
        assertArrayEquals(
                new float[] {1.5F, -2.5F, 3.0F, 4.0F},
                McpGridAxisSamplingAndContraction.toFlatPoints(
                        List.of(new Point2(1.5F, -2.5F), new Point2(3.0F, 4.0F))));
    }
}
