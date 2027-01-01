package dev.turboism.adapter.cubism.model;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

final class WarpDivisionResamplerTest {

    @Test
    void resamplePositionsIncreasesAndDecreasesGridWithBilinearInterpolation() {
        // 1x1 unit square: (0,0), (10,0), (0,20), (10,20)
        final float[] unitSquare = new float[] {0f, 0f, 10f, 0f, 0f, 20f, 10f, 20f};

        final float[] upsampled = WarpDivisionResampler.resampleWarpPositions(unitSquare, 1, 1, 2, 2);
        assertEquals(2 * 3 * 3, upsampled.length);
        assertArrayEquals(
                new float[] {
                    0f, 0f, 5f, 0f, 10f, 0f,
                    0f, 10f, 5f, 10f, 10f, 10f,
                    0f, 20f, 5f, 20f, 10f, 20f
                },
                upsampled,
                1.0e-5f);

        final float[] downsampled = WarpDivisionResampler.resampleWarpPositions(upsampled, 2, 2, 1, 1);
        assertArrayEquals(unitSquare, downsampled, 1.0e-5f);
    }

    @Test
    void resamplePositionsRejectsInvalidDimensionsAndMalformedLengths() {
        final float[] valid1x1 = new float[] {0f, 0f, 10f, 0f, 0f, 20f, 10f, 20f};
        assertThrows(
                IllegalArgumentException.class,
                () -> WarpDivisionResampler.resampleWarpPositions(valid1x1, 1, 1, 0, 2));
        assertThrows(
                IllegalArgumentException.class,
                () -> WarpDivisionResampler.resampleWarpPositions(valid1x1, 1, 1, 2, -1));
        assertThrows(
                IllegalStateException.class,
                () -> WarpDivisionResampler.resampleWarpPositions(new float[6], 1, 1, 2, 2));
        assertThrows(
                NullPointerException.class,
                () -> WarpDivisionResampler.resampleWarpPositions(null, 1, 1, 2, 2));
    }

    @Test
    void planApplyAndRestoreCoverOrdinaryExtendedMorphAndDeduplication() {
        final FakeForm ordinary = new FakeForm(rectGrid(1, 1, 0f, 0f, 10f, 20f));
        final FakeForm blendMorph = new FakeForm(rectGrid(1, 1, 1f, 2f, 11f, 22f));
        final FakeForm extNormal = new FakeForm(rectGrid(1, 1, 2f, 4f, 12f, 24f));
        final FakeForm extMorph = new FakeForm(rectGrid(1, 1, 3f, 6f, 13f, 26f));

        final FakeExt ext = new FakeExt(true, List.of(extNormal, ordinary), List.of(extMorph));
        final FakeWarpSource source = new FakeWarpSource(List.of(ordinary, blendMorph), List.of(ext));
        final FakeBridge bridge = new FakeBridge();

        final WarpDivisionResampler.Plan plan =
                WarpDivisionResampler.planDivisionResample(bridge, source, null, 1, 1, 2, 2, null, null);
        assertEquals(4, plan.formResizes().size(), "Duplicate ordinary form in extended list must be deduplicated");
        assertEquals(List.of(ext), plan.extendedExtensions());
        assertTrue(plan.formResizes().stream().anyMatch(WarpDivisionResampler.FormResize::extended));

        WarpDivisionResampler.applyResizes(bridge, source, plan.formResizes(), true, true);
        assertEquals(2 * 3 * 3, ordinary.positions.length);
        assertEquals(2 * 3 * 3, blendMorph.positions.length);
        assertEquals(2 * 3 * 3, extNormal.positions.length);
        assertEquals(2 * 3 * 3, extMorph.positions.length);
        assertEquals(1, bridge.sourceUpdatedCalls);
        assertEquals(4, bridge.formUpdatedCalls);
        assertEquals(1, bridge.clearSubSelectionCalls);

        // Verify restore rolls back both ordinary and extended keyforms
        WarpDivisionResampler.applyResizes(bridge, source, plan.formResizes(), false, true);
        assertArrayEquals(rectGrid(1, 1, 0f, 0f, 10f, 20f), ordinary.positions, 1.0e-5f);
        assertArrayEquals(rectGrid(1, 1, 1f, 2f, 11f, 22f), blendMorph.positions, 1.0e-5f);
        assertArrayEquals(rectGrid(1, 1, 2f, 4f, 12f, 24f), extNormal.positions, 1.0e-5f);
        assertArrayEquals(rectGrid(1, 1, 3f, 6f, 13f, 26f), extMorph.positions, 1.0e-5f);
        assertEquals(2, bridge.clearSubSelectionCalls);
    }

    @Test
    void planHandlesDisabledExtensionWithPersistedFormsAndEmptyEnabledExtension() {
        final FakeForm ordinary = new FakeForm(rectGrid(1, 1, 0f, 0f, 10f, 20f));
        final FakeForm persistedExt = new FakeForm(rectGrid(1, 1, 5f, 5f, 15f, 25f));
        final FakeExt disabledWithForms = new FakeExt(false, List.of(persistedExt), List.of());
        final FakeExt enabledEmpty = new FakeExt(true, List.of(), List.of());

        final FakeWarpSource source =
                new FakeWarpSource(List.of(ordinary), List.of(disabledWithForms, enabledEmpty));
        final FakeBridge bridge = new FakeBridge();

        final WarpDivisionResampler.Plan plan =
                WarpDivisionResampler.planDivisionResample(bridge, source, null, 1, 1, 2, 3, null, null);
        assertEquals(2, plan.formResizes().size());
        assertEquals(List.of(disabledWithForms), plan.extendedExtensions());
        assertTrue(plan.formResizes().stream().anyMatch(WarpDivisionResampler.FormResize::extended));

        final FakeWarpSource emptyExtSource = new FakeWarpSource(List.of(ordinary), List.of(enabledEmpty));
        final WarpDivisionResampler.Plan emptyPlan =
                WarpDivisionResampler.planDivisionResample(bridge, emptyExtSource, null, 1, 1, 2, 3, null, null);
        assertEquals(1, emptyPlan.formResizes().size());
        assertFalse(emptyPlan.formResizes().stream().anyMatch(WarpDivisionResampler.FormResize::extended));
        assertTrue(emptyPlan.extendedExtensions().isEmpty());
    }

    @Test
    void planUsesCallerNextForSingleOrdinaryKeyformWhileResamplingExtendedKeyforms() {
        final FakeForm ordinary = new FakeForm(rectGrid(1, 1, 0f, 0f, 10f, 20f));
        final FakeForm extNormal = new FakeForm(rectGrid(1, 1, 0f, 0f, 10f, 20f));
        final FakeExt ext = new FakeExt(true, List.of(extNormal), List.of());
        final FakeWarpSource source = new FakeWarpSource(List.of(ordinary), List.of(ext));
        final FakeBridge bridge = new FakeBridge();

        final float[] callerNext = rectGrid(2, 2, 100f, 200f, 300f, 400f);
        // Pass a different activeForm instance (simulating interpolated form) so single-ordinary-keyform path triggers
        final FakeForm interpolatedActive = new FakeForm(ordinary.positions.clone());
        final WarpDivisionResampler.Plan plan = WarpDivisionResampler.planDivisionResample(
                bridge, source, interpolatedActive, 1, 1, 2, 2, ordinary.positions.clone(), callerNext);
        WarpDivisionResampler.applyResizes(bridge, source, plan.formResizes(), true, true);

        assertArrayEquals(callerNext, ordinary.positions, 1.0e-5f);
        assertArrayEquals(callerNext, interpolatedActive.positions, 1.0e-5f);
        assertArrayEquals(rectGrid(2, 2, 0f, 0f, 10f, 20f), extNormal.positions, 1.0e-5f);
    }

    @Test
    void planFailsFastBeforeAnyWriteWhenExtendedFormPositionsAreMalformed() {
        final FakeForm ordinary = new FakeForm(rectGrid(1, 1, 0f, 0f, 10f, 20f));
        final FakeForm malformedExt = new FakeForm(new float[] {1f, 2f});
        final FakeExt ext = new FakeExt(true, List.of(malformedExt), List.of());
        final FakeWarpSource source = new FakeWarpSource(List.of(ordinary), List.of(ext));
        final FakeBridge bridge = new FakeBridge();

        assertThrows(
                IllegalStateException.class,
                () -> WarpDivisionResampler.planDivisionResample(bridge, source, null, 1, 1, 2, 2, null, null));
        assertEquals(0, bridge.writeCalls);
        assertEquals(0, bridge.clearSubSelectionCalls);
    }

    private static float[] rectGrid(
            final int col, final int row, final float x0, final float y0, final float x1, final float y1) {
        final float[] out = new float[2 * (col + 1) * (row + 1)];
        int idx = 0;
        for (int r = 0; r <= row; r++) {
            final float v = (float) r / row;
            final float y = y0 + (y1 - y0) * v;
            for (int c = 0; c <= col; c++) {
                final float u = (float) c / col;
                out[idx++] = x0 + (x1 - x0) * u;
                out[idx++] = y;
            }
        }
        return out;
    }

    private static final class FakeForm {
        float[] positions;

        FakeForm(final float[] positions) {
            this.positions = positions;
        }
    }

    private static final class FakeExt {
        final boolean enabled;
        final List<Object> normalForms;
        final List<Object> morphForms;

        FakeExt(final boolean enabled, final List<Object> normalForms, final List<Object> morphForms) {
            this.enabled = enabled;
            this.normalForms = new ArrayList<>(normalForms);
            this.morphForms = new ArrayList<>(morphForms);
        }
    }

    private static final class FakeWarpSource {
        final List<Object> keyforms;
        final List<Object> extensions;

        FakeWarpSource(final List<Object> keyforms, final List<Object> extensions) {
            this.keyforms = new ArrayList<>(keyforms);
            this.extensions = new ArrayList<>(extensions);
        }
    }

    private static final class FakeBridge implements WarpDivisionResampler.HostBridge {
        int writeCalls;
        int formUpdatedCalls;
        int sourceUpdatedCalls;
        int clearSubSelectionCalls;

        @Override
        public List<?> warpSourceKeyforms(final Object source) {
            return ((FakeWarpSource) source).keyforms;
        }

        @Override
        public List<?> sourceExtensions(final Object source) {
            return ((FakeWarpSource) source).extensions;
        }

        @Override
        public boolean isExtendedInterpolationExtension(final Object extension) {
            return extension instanceof FakeExt;
        }

        @Override
        public boolean isExtendedInterpolationEnabled(final Object extension) {
            return ((FakeExt) extension).enabled;
        }

        @Override
        public List<?> extendedNormalKeyforms(final Object extension) {
            return ((FakeExt) extension).normalForms;
        }

        @Override
        public List<?> extendedMorphKeyforms(final Object extension) {
            return ((FakeExt) extension).morphForms;
        }

        @Override
        public float[] warpFormPositions(final Object form) {
            return ((FakeForm) form).positions;
        }

        @Override
        public void setWarpFormPositions(final Object form, final float[] positions) {
            writeCalls++;
            ((FakeForm) form).positions = Arrays.copyOf(positions, positions.length);
        }

        @Override
        public void markFormUpdated(final Object form) {
            formUpdatedCalls++;
        }

        @Override
        public void markDeformerSourceUpdated(final Object source) {
            sourceUpdatedCalls++;
        }

        @Override
        public void clearSubSelection() {
            clearSubSelectionCalls++;
        }
    }
}
