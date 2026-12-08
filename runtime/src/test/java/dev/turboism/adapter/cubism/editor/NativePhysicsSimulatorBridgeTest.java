package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies the Cubism Physics Simulator bridge contracts that hold without a live host: pendulum
 * vertex normalization, the output-scale calibration arithmetic, and fail-closed unavailability.
 */
class NativePhysicsSimulatorBridgeTest {

    private static final float TOLERANCE = 1.0E-6F;
    private static final float FULL_TARGET_PERCENT = 100.0F;
    private static final float HALF_TARGET_PERCENT = 50.0F;
    private static final float NEUTRAL_SCALE = 1.0F;
    private static final float DEFAULT_MAX_SCALE = 10.0F;
    private static final float MOBILITY = 0.9F;
    private static final float DELAY = 0.9F;
    private static final float ACCELERATION = 1.0F;

    @Test
    void normalizePendulumVerticesAnchorsRootAndPreservesPositiveLength() {
        final List<PhysicsSettings.PendulumVertex> normalized = NativePhysicsBridge.normalizePendulumVertices(
                List.of(vertex(0.0F, 0.0F, 10.0F), vertex(0.0F, 4.0F, 7.0F), vertex(0.0F, 9.0F, 5.0F)));

        assertEquals(3, normalized.size(), "no extra default vertex is appended");
        assertEquals(0.0F, normalized.get(0).x(), TOLERANCE, "the root anchors at the origin");
        assertEquals(0.0F, normalized.get(0).y(), TOLERANCE, "the root anchors at the origin");
        assertEquals(7.0F, normalized.get(1).y(), TOLERANCE, "a positive length is preserved");
        assertEquals(7.0F, normalized.get(1).length(), TOLERANCE, "the length stays in the radius slot");
        assertEquals(12.0F, normalized.get(2).y(), TOLERANCE, "the chains accumulate along the axis");
        assertEquals(MOBILITY, normalized.get(2).mobility(), TOLERANCE, "authored mobility survives");
        assertEquals(DELAY, normalized.get(2).delay(), TOLERANCE, "authored delay survives");
        assertEquals(ACCELERATION, normalized.get(2).acceleration(), TOLERANCE, "authored acceleration survives");
    }

    @Test
    void normalizePendulumVerticesDerivesZeroLengthFromPositionDelta() {
        final List<PhysicsSettings.PendulumVertex> normalized = NativePhysicsBridge.normalizePendulumVertices(
                List.of(vertex(0.0F, 0.0F, 10.0F), vertex(3.0F, 4.0F, 0.0F)));

        assertEquals(5.0F, normalized.get(1).length(), TOLERANCE, "a zero radius derives from the 3-4-5 delta");
        assertEquals(5.0F, normalized.get(1).y(), TOLERANCE, "the derived length drives the chained position");
    }

    @Test
    void normalizePendulumVerticesRejectsZeroLengthAndZeroDelta() {
        final IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> NativePhysicsBridge.normalizePendulumVertices(
                        List.of(vertex(0.0F, 0.0F, 10.0F), vertex(0.0F, 0.0F, 0.0F))));
        assertTrue(
                failure.getMessage().contains("positive length"),
                "the failure names the missing segment length contract");
    }

    @Test
    void normalizePendulumVerticesSuppliesDefaultChainForEmptyInput() {
        final List<PhysicsSettings.PendulumVertex> normalized =
                NativePhysicsBridge.normalizePendulumVertices(List.of());

        assertEquals(2, normalized.size(), "an empty group receives one root and one moving segment");
        assertEquals(0.0F, normalized.get(0).y(), TOLERANCE, "the root anchors at the origin");
        assertTrue(normalized.get(1).length() > 0.0F, "the default moving segment carries a positive length");
    }

    @Test
    void boostScalesOnlyWhenThePeakIsBelowTarget() {
        final NativePhysicsSimulationEngine.ScaleAdjustment boosted = decideScale(
                PhysicsSimulatorService.OutputAdjustmentAction.BOOST,
                5.0F,
                10.0F,
                FULL_TARGET_PERCENT,
                NEUTRAL_SCALE,
                DEFAULT_MAX_SCALE);

        assertTrue(boosted.adjusted(), "a below-target peak is boosted");
        assertEquals(2.0F, boosted.scale(), TOLERANCE, "the scale doubles a half-peak response");

        final NativePhysicsSimulationEngine.ScaleAdjustment untouched = decideScale(
                PhysicsSimulatorService.OutputAdjustmentAction.BOOST,
                10.0F,
                10.0F,
                FULL_TARGET_PERCENT,
                NEUTRAL_SCALE,
                DEFAULT_MAX_SCALE);
        assertFalse(untouched.adjusted(), "an on-target peak is left alone");
    }

    @Test
    void reduceScalesOnlyWhenThePeakExceedsTarget() {
        final NativePhysicsSimulationEngine.ScaleAdjustment reduced = decideScale(
                PhysicsSimulatorService.OutputAdjustmentAction.REDUCE,
                20.0F,
                10.0F,
                FULL_TARGET_PERCENT,
                NEUTRAL_SCALE,
                DEFAULT_MAX_SCALE);

        assertTrue(reduced.adjusted(), "an above-target peak is reduced");
        assertEquals(0.5F, reduced.scale(), TOLERANCE, "the scale halves a double-peak response");

        final NativePhysicsSimulationEngine.ScaleAdjustment untouched = decideScale(
                PhysicsSimulatorService.OutputAdjustmentAction.REDUCE,
                10.0F,
                10.0F,
                FULL_TARGET_PERCENT,
                NEUTRAL_SCALE,
                DEFAULT_MAX_SCALE);
        assertFalse(untouched.adjusted(), "an on-target peak is left alone");
    }

    @Test
    void fitScalesTowardTheRequestedTargetPercent() {
        final NativePhysicsSimulationEngine.ScaleAdjustment fitted = decideScale(
                PhysicsSimulatorService.OutputAdjustmentAction.FIT,
                5.0F,
                10.0F,
                HALF_TARGET_PERCENT,
                NEUTRAL_SCALE,
                DEFAULT_MAX_SCALE);

        assertFalse(fitted.adjusted(), "an already-fitting peak needs no change");

        final NativePhysicsSimulationEngine.ScaleAdjustment raised = decideScale(
                PhysicsSimulatorService.OutputAdjustmentAction.FIT,
                5.0F,
                10.0F,
                FULL_TARGET_PERCENT,
                NEUTRAL_SCALE,
                DEFAULT_MAX_SCALE);
        assertTrue(raised.adjusted(), "a half-peak response fits by doubling the scale");
        assertEquals(2.0F, raised.scale(), TOLERANCE, "the fitted scale reaches the full target percent");
    }

    @Test
    void fitRoundsUpToThreeDecimals() {
        final NativePhysicsSimulationEngine.ScaleAdjustment rounded = decideScale(
                PhysicsSimulatorService.OutputAdjustmentAction.REDUCE,
                30.0F,
                10.0F,
                FULL_TARGET_PERCENT,
                NEUTRAL_SCALE,
                DEFAULT_MAX_SCALE);

        assertTrue(rounded.adjusted(), "a third-of-target peak is reduced");
        assertEquals(0.334F, rounded.scale(), TOLERANCE, "RoundingMode.UP places the third decimal upward");
    }

    @Test
    void fitClampsToTheRequestedMaximumScale() {
        final NativePhysicsSimulationEngine.ScaleAdjustment clamped = decideScale(
                PhysicsSimulatorService.OutputAdjustmentAction.FIT,
                0.001F,
                10.0F,
                FULL_TARGET_PERCENT,
                NEUTRAL_SCALE,
                5.0F);

        assertTrue(clamped.adjusted(), "a near-zero peak is scaled");
        assertEquals(5.0F, clamped.scale(), TOLERANCE, "the scale never exceeds the caller cap");
    }

    @Test
    void resetScaleReturnsToNeutralAndReportsNoChangeWhenAlreadyNeutral() {
        final NativePhysicsSimulationEngine.ScaleAdjustment reset = decideScale(
                PhysicsSimulatorService.OutputAdjustmentAction.RESET_SCALE,
                0.0F,
                0.0F,
                FULL_TARGET_PERCENT,
                2.0F,
                DEFAULT_MAX_SCALE);

        assertTrue(reset.adjusted(), "a non-neutral scale is reset");
        assertEquals(1.0F, reset.scale(), TOLERANCE, "the reset scale is neutral");

        final NativePhysicsSimulationEngine.ScaleAdjustment neutral = decideScale(
                PhysicsSimulatorService.OutputAdjustmentAction.RESET_SCALE,
                0.0F,
                0.0F,
                FULL_TARGET_PERCENT,
                NEUTRAL_SCALE,
                DEFAULT_MAX_SCALE);
        assertFalse(neutral.adjusted(), "a neutral scale needs no change");
    }

    @Test
    void resetMaxOutputNeverTouchesTheScale() {
        final NativePhysicsSimulationEngine.ScaleAdjustment reset = decideScale(
                PhysicsSimulatorService.OutputAdjustmentAction.RESET_MAX_OUTPUT,
                4.0F,
                10.0F,
                FULL_TARGET_PERCENT,
                NEUTRAL_SCALE,
                DEFAULT_MAX_SCALE);

        assertFalse(reset.adjusted(), "peak reset leaves the scale untouched");
    }

    @Test
    void zeroPeakNeverChangesScale() {
        final NativePhysicsSimulationEngine.ScaleAdjustment unchanged = decideScale(
                PhysicsSimulatorService.OutputAdjustmentAction.FIT,
                0.0F,
                10.0F,
                FULL_TARGET_PERCENT,
                NEUTRAL_SCALE,
                DEFAULT_MAX_SCALE);

        assertFalse(unchanged.adjusted(), "a zero peak carries no calibration signal");
    }

    @Test
    void operationsFailClosedWhileNoHostLoaderIsConnected() throws Exception {
        final Object previous = hostLoaderField().get(null);
        hostLoaderField().set(null, new WeakReference<ClassLoader>(null));
        try {
            assertFalse(NativePhysicsSimulatorBridge.isConnected(), "the bridge reports the disconnected state");
            final UnsupportedOperationException failure =
                    assertThrows(UnsupportedOperationException.class, NativePhysicsSimulatorBridge::listPresets);
            assertEquals(
                    "Native Physics Simulator service is unavailable",
                    failure.getMessage(),
                    "the failure names the missing host contract");
            final PhysicsSimulatorService.PresetCatalog sentinel =
                    PhysicsSimulatorService.unavailable().listPresets();
            assertFalse(sentinel.available(), "the unavailable sentinel reports an empty catalog");
            assertTrue(sentinel.inputPresets().isEmpty(), "the unavailable sentinel lists no input presets");
            assertTrue(sentinel.pendulumPresets().isEmpty(), "the unavailable sentinel lists no pendulum presets");
        } finally {
            hostLoaderField().set(null, previous);
        }
    }

    private static Field hostLoaderField() throws NoSuchFieldException {
        final Field field = NativePhysicsSimulatorBridge.class.getDeclaredField("hostLoader");
        field.setAccessible(true);
        return field;
    }

    private static PhysicsSettings.PendulumVertex vertex(final float x, final float y, final float length) {
        return new PhysicsSettings.PendulumVertex(x, y, MOBILITY, DELAY, ACCELERATION, length);
    }

    private static NativePhysicsSimulationEngine.ScaleAdjustment decideScale(
            final PhysicsSimulatorService.OutputAdjustmentAction action,
            final float peak,
            final float parameterMaxAbs,
            final float targetPercent,
            final float previousScale,
            final float maxScale) {
        return NativePhysicsSimulationEngine.decideScale(
                action, peak, parameterMaxAbs, targetPercent, previousScale, maxScale);
    }
}
