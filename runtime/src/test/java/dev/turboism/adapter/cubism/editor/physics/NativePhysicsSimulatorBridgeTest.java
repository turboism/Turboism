package dev.turboism.adapter.cubism.editor.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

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
    void exportPhysicsJsonPassesInvertedIncludeFpsAsIgnoreFpsToCubism() {
        final StubHostModel model = StubHostModel.create(1, 1, 2, 60);

        final PhysicsSimulatorService.PhysicsJsonExportResult withFps =
                NativePhysicsSimulationEngine.exportPhysicsJson(model.context(), true);
        assertTrue(withFps.available());
        assertEquals(Boolean.FALSE, model.settingsSet.lastIgnoreFps.get());
        assertTrue(withFps.jsonContent().contains("\"Fps\":60"));

        final PhysicsSimulatorService.PhysicsJsonExportResult withoutFps =
                NativePhysicsSimulationEngine.exportPhysicsJson(model.context(), false);
        assertTrue(withoutFps.available());
        assertEquals(Boolean.TRUE, model.settingsSet.lastIgnoreFps.get());
        assertFalse(withoutFps.jsonContent().contains("\"Fps\""));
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

    @Test
    void transientAuditPassesForDampedResponseAndRestoresPoseAndPeaks() {
        final StubHostModel model = StubHostModel.create(1, 1, 2, 60);
        StubEvaluatorBase.outputMultiplier = 0.5F;
        StubEvaluatorBase.decayFactor = 0.80F;
        final float originalPeakMin = model.groups.get(0).outputs.get(0).valueBelowMinimum;
        final float originalPeakMax = model.groups.get(0).outputs.get(0).valueExceededMaximum;

        final PhysicsSimulatorService.TransientSimulationRequest request =
                new PhysicsSimulatorService.TransientSimulationRequest(
                        List.of("Group_0"),
                        PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                        List.of("sine_1_0hz", "nod"),
                        30,
                        120,
                        150,
                        1.0F,
                        false,
                        0.05F,
                        5.0F,
                        true,
                        10,
                        24000);
        final PhysicsSimulatorService.TransientSimulationResult result =
                NativePhysicsSimulationEngine.runTransientAudit(model.context(), request, null);

        assertTrue(result.available(), "transient audit is available");
        assertEquals(60, result.effectiveFps(), "transient audit steps at fixed 60Hz");
        assertTrue(result.totalSteps() > 0, "transient audit executes 60Hz frames");
        assertTrue(result.passed(), "damped response passes saturation and residual gates: " + result.violations());
        assertTrue(result.violations().isEmpty(), "no violations for damped response");
        assertEquals(2, result.channels().size(), "one channel metric per requested scenario");
        for (final PhysicsSimulatorService.TransientChannelMetric channel : result.channels()) {
            assertTrue(channel.saturationPassed(), "saturation gate passes");
            assertTrue(channel.residualPassed(), "residual gate passes");
            assertTrue(channel.saturationTimeRatio() < 0.05F, "saturation ratio below 5%");
            assertTrue(channel.residualAfter2sStop() < 5.0F, "residual after 2s stop below 5%");
            assertFalse(channel.sampledTrace().isEmpty(), "trace included when requested");
        }
        // Strict finally pose and peak restoration
        for (int i = 0; i < model.parameters.size(); i++) {
            assertEquals(
                    model.initialParameterValues[i],
                    model.parameters.get(i).value,
                    TOLERANCE,
                    "parameter " + i + " restored after read-only transient audit");
        }
        assertEquals(
                originalPeakMin,
                model.groups.get(0).outputs.get(0).valueBelowMinimum,
                TOLERANCE,
                "negative peak tracker restored when applyToLiveOutputs=false");
        assertEquals(
                originalPeakMax,
                model.groups.get(0).outputs.get(0).valueExceededMaximum,
                TOLERANCE,
                "positive peak tracker restored when applyToLiveOutputs=false");
    }

    @Test
    void transientAuditFlagsHighScaleSaturationAndUnderdampedResidual() {
        // High-scale clipping -> saturationTimeRatio >= 0.05
        final StubHostModel clippingModel = StubHostModel.create(1, 1, 2, 60);
        StubEvaluatorBase.outputMultiplier = 4.0F;
        StubEvaluatorBase.decayFactor = 0.70F;
        final PhysicsSimulatorService.TransientSimulationResult clipped =
                NativePhysicsSimulationEngine.runTransientAudit(
                        clippingModel.context(),
                        new PhysicsSimulatorService.TransientSimulationRequest(
                                List.of("Group_0"),
                                PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                                List.of("sine_1_0hz"),
                                20,
                                120,
                                140,
                                1.0F,
                                false,
                                0.05F,
                                5.0F,
                                false,
                                6,
                                24000),
                        null);
        assertFalse(clipped.passed(), "clipping model fails transient audit");
        assertFalse(clipped.channels().get(0).saturationPassed(), "saturation gate fails on clipping");
        assertTrue(clipped.channels().get(0).saturationTimeRatio() >= 0.05F, "saturation ratio >= 5%");

        // Underdamped ringing -> residualAfter2sStop >= 5%
        final StubHostModel ringingModel = StubHostModel.create(1, 1, 2, 60);
        StubEvaluatorBase.outputMultiplier = 0.5F;
        StubEvaluatorBase.decayFactor = 0.70F;
        StubEvaluatorBase.ringAmplitude = 6.0F;
        final PhysicsSimulatorService.TransientSimulationResult ringing =
                NativePhysicsSimulationEngine.runTransientAudit(
                        ringingModel.context(),
                        new PhysicsSimulatorService.TransientSimulationRequest(
                                List.of("Group_0"),
                                PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                                List.of("sine_1_0hz"),
                                20,
                                120,
                                160,
                                1.0F,
                                false,
                                0.05F,
                                5.0F,
                                false,
                                6,
                                24000),
                        null);
        assertFalse(ringing.passed(), "underdamped model fails transient audit");
        assertFalse(ringing.channels().get(0).residualPassed(), "residual gate fails on underdamped ringing");
        assertTrue(ringing.channels().get(0).residualAfter2sStop() >= 5.0F, "residual after 2s >= 5%");
    }

    @Test
    void releaseResponseAuditComputesRampStepAndMirrorMetrics() {
        final StubHostModel model = StubHostModel.create(1, 1, 2, 60);
        // Add a second moving vertex so root and tip are distinct
        model.groups
                .get(0)
                .vertices
                .add(new StubVertex(
                        new StubVector2Base(0.0F, 10.0F),
                        new StubVector2Base(0.0F, 10.0F),
                        new StubVector2Base(0.0F, 10.0F)));
        StubEvaluatorBase.outputMultiplier = 0.6F;
        StubEvaluatorBase.decayFactor = 0.85F;

        final PhysicsSimulatorService.TransientSimulationResult result =
                NativePhysicsSimulationEngine.runTransientAudit(
                        model.context(),
                        new PhysicsSimulatorService.TransientSimulationRequest(
                                List.of("Group_0"),
                                PhysicsSimulatorService.TransientSimulationRequest.MODE_RELEASE_RESPONSE,
                                List.of("release_1f", "release_15f", "release_30f"),
                                20,
                                60,
                                120,
                                1.0F,
                                false,
                                0.05F,
                                5.0F,
                                true,
                                10,
                                24000),
                        null);

        assertTrue(result.available(), "release response audit is available");
        assertEquals(60, result.effectiveFps(), "runs at 60Hz");
        assertEquals(3, result.releaseResponses().size(), "returns 1f, 15f, and 30f release metrics");
        for (final PhysicsSimulatorService.ReleaseResponseMetric metric : result.releaseResponses()) {
            assertTrue(metric.maxTipStep() > 0.0F, "tip moves during release");
            assertTrue(metric.mirroredTipSpan() > 0.0F, "mirrored tip span is positive");
            assertTrue(metric.halfMirrorError() >= 0.0F, "half mirror error is non-negative");
            assertFalse(metric.sampledPositiveTrace().isEmpty(), "positive trace captured");
            assertFalse(metric.sampledNegativeTrace().isEmpty(), "negative trace captured");
        }
        // Pose restored after release audit
        for (int i = 0; i < model.parameters.size(); i++) {
            assertEquals(model.initialParameterValues[i], model.parameters.get(i).value, TOLERANCE);
        }
    }

    @Test
    void transientAuditRestoresPoseOnInterruptCancellation() {
        final StubHostModel model = StubHostModel.create(1, 1, 2, 60);
        StubEvaluatorBase.outputMultiplier = 0.5F;
        StubEvaluatorBase.decayFactor = 0.85F;
        Thread.currentThread().interrupt();
        try {
            assertThrows(
                    java.util.concurrent.CancellationException.class,
                    () -> NativePhysicsSimulationEngine.runTransientAudit(
                            model.context(),
                            new PhysicsSimulatorService.TransientSimulationRequest(
                                    List.of("Group_0"),
                                    PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                                    List.of("sine_1_0hz"),
                                    30,
                                    120,
                                    120,
                                    1.0F,
                                    false,
                                    0.05F,
                                    5.0F,
                                    false,
                                    6,
                                    24000),
                            null));
        } finally {
            Thread.interrupted();
        }
        for (int i = 0; i < model.parameters.size(); i++) {
            assertEquals(
                    model.initialParameterValues[i],
                    model.parameters.get(i).value,
                    TOLERANCE,
                    "parameter restored even after cancellation");
        }
    }

    @Test
    void transientAndReleaseHotLoopsAvoidPerFrameMetadataAndIdStringReflection() {
        final StubHostModel transientModel = StubHostModel.create(1, 2, 8, 60);
        StubEvaluatorBase.reset();
        StubEvaluatorBase.outputMultiplier = 0.5F;
        StubEvaluatorBase.decayFactor = 0.80F;

        final PhysicsSimulatorService.TransientSimulationRequest transientReq =
                new PhysicsSimulatorService.TransientSimulationRequest(
                        List.of("Group_0"),
                        PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                        List.of("sweep_1.0hz", "nod"),
                        60,
                        480,
                        240,
                        1.0F,
                        false,
                        0.05F,
                        5.0F,
                        false,
                        6,
                        24000);
        final PhysicsSimulatorService.TransientSimulationResult transientResult =
                NativePhysicsSimulationEngine.runTransientAudit(transientModel.context(), transientReq, null);
        assertEquals(2 * (60 + 480 + 240), transientResult.totalSteps(), "all frames executed");
        int totalIdStringCalls = 0;
        int totalParamMetadataReads = 0;
        for (final StubParameter parameter : transientModel.parameters) {
            totalIdStringCalls += parameter.id.getIdStringCalls.get();
            totalParamMetadataReads += parameter.source.metadataReads.get();
        }
        assertTrue(
                totalIdStringCalls < 100,
                "ID_STRING must only be read during setup, never per frame (observed=" + totalIdStringCalls + ")");
        assertTrue(
                totalParamMetadataReads < 200,
                "parameter min/max/default must only be read during setup, never per frame (observed="
                        + totalParamMetadataReads
                        + ")");

        final StubHostModel releaseModel = StubHostModel.create(1, 1, 2, 60);
        releaseModel
                .groups
                .get(0)
                .vertices
                .add(new StubVertex(
                        new StubVector2Base(0.0F, 10.0F),
                        new StubVector2Base(0.0F, 10.0F),
                        new StubVector2Base(0.0F, 10.0F)));
        StubEvaluatorBase.reset();
        StubEvaluatorBase.outputMultiplier = 0.6F;
        StubEvaluatorBase.decayFactor = 0.85F;
        final PhysicsSimulatorService.TransientSimulationRequest releaseReq =
                new PhysicsSimulatorService.TransientSimulationRequest(
                        List.of("Group_0"),
                        PhysicsSimulatorService.TransientSimulationRequest.MODE_RELEASE_RESPONSE,
                        List.of("release_15f"),
                        40,
                        60,
                        180,
                        1.0F,
                        false,
                        0.05F,
                        5.0F,
                        false,
                        6,
                        24000);
        final PhysicsSimulatorService.TransientSimulationResult releaseResult =
                NativePhysicsSimulationEngine.runTransientAudit(releaseModel.context(), releaseReq, null);
        assertTrue(releaseResult.totalSteps() > 400, "release audit executed all warmup and active frames");
        final int vertexListReads = releaseModel.groups.get(0).getVerticesCalls.get();
        assertTrue(
                vertexListReads < 20,
                "release response must cache root/tip vertex references instead of reading getVertices per frame (observed="
                        + vertexListReads
                        + ")");
    }

    @Test
    void transientAuditAsyncSlicesAcrossEventQueueMatchesSyncAndRestoresPoseBetweenSlices() throws Exception {
        final StubHostModel syncModel = StubHostModel.create(1, 1, 4, 60);
        StubEvaluatorBase.reset();
        StubEvaluatorBase.outputMultiplier = 0.55F;
        StubEvaluatorBase.decayFactor = 0.80F;
        final PhysicsSimulatorService.TransientSimulationRequest request =
                new PhysicsSimulatorService.TransientSimulationRequest(
                        List.of("Group_0"),
                        PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                        List.of("sweep_1.0hz", "gaze"),
                        30,
                        120,
                        150,
                        1.0F,
                        false,
                        0.05F,
                        5.0F,
                        true,
                        10,
                        24000);
        final PhysicsSimulatorService.TransientSimulationResult expected =
                NativePhysicsSimulationEngine.runTransientAudit(syncModel.context(), request, null);

        final StubHostModel asyncModel = StubHostModel.create(1, 1, 4, 60);
        StubEvaluatorBase.reset();
        StubEvaluatorBase.outputMultiplier = 0.55F;
        StubEvaluatorBase.decayFactor = 0.80F;
        final Deque<Runnable> queue = new ArrayDeque<>();
        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> future =
                NativePhysicsSimulationEngine.runTransientAuditAsync(
                        asyncModel::context, request, queue::addLast, () -> false, 60);

        int slices = 0;
        int interleavedUiRuns = 0;
        while (!queue.isEmpty()) {
            final Runnable slice = queue.removeFirst();
            slice.run();
            slices++;
            // Between every slice, the live pose must already be restored to prevent mid-simulation flicker.
            for (int i = 0; i < asyncModel.parameters.size(); i++) {
                assertEquals(
                        asyncModel.initialParameterValues[i],
                        asyncModel.parameters.get(i).value,
                        TOLERANCE,
                        "live pose must be restored between EDT slices (after slice " + slices + ")");
            }
            if (!future.isDone()) {
                interleavedUiRuns++;
            }
        }
        assertTrue(future.isDone(), "async audit completes after draining event queue");
        assertTrue(slices >= 10, "600-frame audit with 60-frame budget must span >= 10 slices (got " + slices + ")");
        assertTrue(interleavedUiRuns >= 9, "interleaved UI work ran between slices");
        final PhysicsSimulatorService.TransientSimulationResult actual = future.get(5, TimeUnit.SECONDS);
        assertEquals(expected, actual, "sliced async audit must be bit-for-bit identical to sync audit");

        // Also verify release_response parity across slices.
        final StubHostModel syncRelease = StubHostModel.create(1, 1, 2, 60);
        syncRelease
                .groups
                .get(0)
                .vertices
                .add(new StubVertex(
                        new StubVector2Base(0.0F, 10.0F),
                        new StubVector2Base(0.0F, 10.0F),
                        new StubVector2Base(0.0F, 10.0F)));
        final StubHostModel asyncRelease = StubHostModel.create(1, 1, 2, 60);
        asyncRelease
                .groups
                .get(0)
                .vertices
                .add(new StubVertex(
                        new StubVector2Base(0.0F, 10.0F),
                        new StubVector2Base(0.0F, 10.0F),
                        new StubVector2Base(0.0F, 10.0F)));
        final PhysicsSimulatorService.TransientSimulationRequest releaseReq =
                new PhysicsSimulatorService.TransientSimulationRequest(
                        List.of("Group_0"),
                        PhysicsSimulatorService.TransientSimulationRequest.MODE_RELEASE_RESPONSE,
                        List.of("release_15f"),
                        20,
                        40,
                        120,
                        1.0F,
                        false,
                        0.05F,
                        5.0F,
                        true,
                        10,
                        24000);
        StubEvaluatorBase.reset();
        StubEvaluatorBase.outputMultiplier = 0.6F;
        StubEvaluatorBase.decayFactor = 0.85F;
        final PhysicsSimulatorService.TransientSimulationResult expectedRelease =
                NativePhysicsSimulationEngine.runTransientAudit(syncRelease.context(), releaseReq, null);
        StubEvaluatorBase.reset();
        StubEvaluatorBase.outputMultiplier = 0.6F;
        StubEvaluatorBase.decayFactor = 0.85F;
        final Deque<Runnable> releaseQueue = new ArrayDeque<>();
        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> releaseFuture =
                NativePhysicsSimulationEngine.runTransientAuditAsync(
                        asyncRelease::context, releaseReq, releaseQueue::addLast, () -> false, 50);
        int releaseSlices = 0;
        while (!releaseQueue.isEmpty()) {
            releaseQueue.removeFirst().run();
            releaseSlices++;
        }
        assertTrue(releaseSlices >= 6, "release audit spans multiple slices");
        assertEquals(
                expectedRelease,
                releaseFuture.get(5, TimeUnit.SECONDS),
                "sliced release-response audit matches sync result exactly");
    }

    @Test
    void transientAuditAsyncInterleavesUiTasksOnRealSwingEdt() throws Exception {
        final StubHostModel model = StubHostModel.create(1, 1, 2, 60);
        StubEvaluatorBase.reset();
        StubEvaluatorBase.outputMultiplier = 0.5F;
        StubEvaluatorBase.decayFactor = 0.80F;
        final PhysicsSimulatorService.TransientSimulationRequest request =
                new PhysicsSimulatorService.TransientSimulationRequest(
                        List.of("Group_0"),
                        PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                        List.of("sweep_1.0hz", "gaze", "nod"),
                        30,
                        120,
                        150,
                        1.0F,
                        false,
                        0.05F,
                        5.0F,
                        false,
                        6,
                        24000);

        final AtomicInteger uiProbeRuns = new AtomicInteger();
        final CountDownLatch firstProbeRan = new CountDownLatch(1);
        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> future =
                NativePhysicsSimulationEngine.runTransientAuditAsync(
                        model::context, request, SwingUtilities::invokeLater, () -> false, 60);
        SwingUtilities.invokeLater(() -> {
            assertTrue(SwingUtilities.isEventDispatchThread(), "probe executes on Swing EDT");
            uiProbeRuns.incrementAndGet();
            firstProbeRan.countDown();
        });

        assertTrue(firstProbeRan.await(5, TimeUnit.SECONDS), "UI probe on Swing EDT executed promptly");
        final PhysicsSimulatorService.TransientSimulationResult result = future.get(10, TimeUnit.SECONDS);
        assertTrue(result.available(), "real EDT sliced audit succeeds");
        assertEquals(1, uiProbeRuns.get(), "interleaved Swing EDT task ran");
    }

    @Test
    void transientAuditAsyncMidSliceCancellationAbortsAndRestoresPoseAndPeaks() {
        final StubHostModel model = StubHostModel.create(1, 1, 2, 60);
        StubEvaluatorBase.reset();
        StubEvaluatorBase.outputMultiplier = 1.5F;
        StubEvaluatorBase.decayFactor = 0.80F;
        final float originalPeakMin = model.groups.get(0).outputs.get(0).valueBelowMinimum;
        final float originalPeakMax = model.groups.get(0).outputs.get(0).valueExceededMaximum;
        final PhysicsSimulatorService.TransientSimulationRequest request =
                new PhysicsSimulatorService.TransientSimulationRequest(
                        List.of("Group_0"),
                        PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                        List.of("sweep_1.0hz", "gaze"),
                        30,
                        120,
                        150,
                        1.0F,
                        false,
                        0.05F,
                        5.0F,
                        false,
                        6,
                        24000);

        final Deque<Runnable> queue = new ArrayDeque<>();
        final AtomicBoolean cancelFlag = new AtomicBoolean(false);
        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> future =
                NativePhysicsSimulationEngine.runTransientAuditAsync(
                        model::context, request, queue::addLast, cancelFlag::get, 60);

        // Execute first slice, then cancel before slice 2.
        queue.removeFirst().run();
        assertFalse(future.isDone(), "audit is still in progress after first slice");
        final int stepsAfterSlice1 = StubEvaluatorBase.totalSteps.get();
        cancelFlag.set(true);
        while (!queue.isEmpty()) {
            queue.removeFirst().run();
        }

        assertTrue(future.isCompletedExceptionally(), "cancelled audit completes exceptionally");
        assertThrows(CancellationException.class, () -> future.get(5, TimeUnit.SECONDS));
        assertEquals(
                stepsAfterSlice1,
                StubEvaluatorBase.totalSteps.get(),
                "no further simulation frames run after cancellation");
        for (int i = 0; i < model.parameters.size(); i++) {
            assertEquals(
                    model.initialParameterValues[i],
                    model.parameters.get(i).value,
                    TOLERANCE,
                    "parameter " + i + " restored on mid-slice cancellation");
        }
        assertEquals(
                originalPeakMin,
                model.groups.get(0).outputs.get(0).valueBelowMinimum,
                TOLERANCE,
                "negative peak restored on mid-slice cancellation");
        assertEquals(
                originalPeakMax,
                model.groups.get(0).outputs.get(0).valueExceededMaximum,
                TOLERANCE,
                "positive peak restored on mid-slice cancellation");
    }

    @Test
    void transientAuditAsyncAbortsOnModelSwitchOrPhysicsMutationAndRestoresState() {
        // Case 1: Active model switches between slices
        final StubHostModel modelA = StubHostModel.create(1, 1, 2, 60);
        final StubHostModel modelB = StubHostModel.create(1, 1, 2, 60);
        StubEvaluatorBase.reset();
        StubEvaluatorBase.outputMultiplier = 1.5F;
        StubEvaluatorBase.decayFactor = 0.80F;
        final float peakMinA = modelA.groups.get(0).outputs.get(0).valueBelowMinimum;
        final float peakMaxA = modelA.groups.get(0).outputs.get(0).valueExceededMaximum;
        final AtomicReference<NativePhysicsSimulatorBridge.HostContext> activeContext =
                new AtomicReference<>(modelA.context());
        final PhysicsSimulatorService.TransientSimulationRequest request =
                new PhysicsSimulatorService.TransientSimulationRequest(
                        List.of("Group_0"),
                        PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                        List.of("sweep_1.0hz"),
                        30,
                        120,
                        150,
                        1.0F,
                        false,
                        0.05F,
                        5.0F,
                        false,
                        6,
                        24000);
        final Deque<Runnable> queueA = new ArrayDeque<>();
        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> futureA =
                NativePhysicsSimulationEngine.runTransientAuditAsync(
                        activeContext::get, request, queueA::addLast, () -> false, 60);
        queueA.removeFirst().run();
        final int stepsBeforeSwitch = StubEvaluatorBase.totalSteps.get();
        activeContext.set(modelB.context());
        while (!queueA.isEmpty()) {
            queueA.removeFirst().run();
        }
        final ExecutionException switchFailure =
                assertThrows(ExecutionException.class, () -> futureA.get(5, TimeUnit.SECONDS));
        assertTrue(
                switchFailure.getCause() instanceof IllegalStateException,
                "model switch fails with IllegalStateException");
        assertEquals(stepsBeforeSwitch, StubEvaluatorBase.totalSteps.get(), "no steps run after model switch");
        assertEquals(peakMinA, modelA.groups.get(0).outputs.get(0).valueBelowMinimum, TOLERANCE);
        assertEquals(peakMaxA, modelA.groups.get(0).outputs.get(0).valueExceededMaximum, TOLERANCE);

        // Case 2: Physics group outputs mutated between slices on the same model
        final StubHostModel modelC = StubHostModel.create(1, 1, 3, 60);
        StubEvaluatorBase.reset();
        final StubOutput originalOutputC = modelC.groups.get(0).outputs.get(0);
        final float peakMinC = originalOutputC.valueBelowMinimum;
        final float peakMaxC = originalOutputC.valueExceededMaximum;
        final Deque<Runnable> queueC = new ArrayDeque<>();
        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> futureC =
                NativePhysicsSimulationEngine.runTransientAuditAsync(
                        modelC::context, request, queueC::addLast, () -> false, 60);
        queueC.removeFirst().run();
        final int stepsBeforeMutation = StubEvaluatorBase.totalSteps.get();
        modelC.groups.get(0).outputs.remove(modelC.groups.get(0).outputs.size() - 1);
        while (!queueC.isEmpty()) {
            queueC.removeFirst().run();
        }
        final ExecutionException mutationFailure =
                assertThrows(ExecutionException.class, () -> futureC.get(5, TimeUnit.SECONDS));
        assertTrue(
                mutationFailure.getCause() instanceof IllegalStateException,
                "physics mutation fails with IllegalStateException");
        assertEquals(stepsBeforeMutation, StubEvaluatorBase.totalSteps.get(), "no steps run after physics mutation");
        assertEquals(peakMinC, originalOutputC.valueBelowMinimum, TOLERANCE);
        assertEquals(peakMaxC, originalOutputC.valueExceededMaximum, TOLERANCE);
    }

    @Test
    void invokeFloatUsesPrimitiveFastPathAndFallsBackToBoxedFloat() {
        final PrimitiveFloatReceiver primitive = new PrimitiveFloatReceiver();
        NativePhysicsSimulatorBridge.invokeFloat(primitive, "setValue", 3.5F);
        NativePhysicsSimulatorBridge.invokeFloat(primitive, "setValue", -1.25F);
        assertEquals(-1.25F, primitive.value, TOLERANCE, "primitive float setter receives latest value");
        assertEquals(2, primitive.calls, "primitive float setter is invoked directly");

        final BoxedFloatReceiver boxed = new BoxedFloatReceiver();
        NativePhysicsSimulatorBridge.invokeFloat(boxed, "setValue", 4.75F);
        assertEquals(4.75F, boxed.value.floatValue(), TOLERANCE, "boxed Float fallback setter receives value");
        assertEquals(1, boxed.calls, "boxed Float fallback setter is invoked via arity fallback");
    }

    @Test
    void runSweepsPreservesMetricsRestoresPoseAndCallsHostListsOnce() {
        final int groups = 20;
        final int inputsPerGroup = 3;
        final int parameters = 100;
        final int steps = 120;
        final PhysicsSimulatorService.SimulationRequest request =
                new PhysicsSimulatorService.SimulationRequest(List.of(), steps, 1.0F, false);

        // Warm up JIT on a small model before timing before-and-after on G=20, I=3, P=100, S=120.
        final StubHostModel warmupOpt = StubHostModel.create(2, 2, 10, 120);
        NativePhysicsSimulationEngine.runSweeps(
                warmupOpt.context(), new PhysicsSimulatorService.SimulationRequest(List.of(), 12, 1.0F, false), true);
        final StubHostModel warmupBase = StubHostModel.create(2, 2, 10, 120);
        runBaselineUnoptimizedSweeps(
                warmupBase.context(), new PhysicsSimulatorService.SimulationRequest(List.of(), 12, 1.0F, false));

        // Baseline (unoptimized O(G*I*S*P) scans, O(G^2) group scans, boxed invoke, per-tick HashMap).
        final StubHostModel baselineModel = StubHostModel.create(groups, inputsPerGroup, parameters, steps);
        final long baselineStart = System.nanoTime();
        final PhysicsSimulatorService.SimulationResult baselineResult =
                runBaselineUnoptimizedSweeps(baselineModel.context(), request);
        final long baselineNanos = System.nanoTime() - baselineStart;

        // Optimized NativePhysicsSimulationEngine.runSweeps().
        final StubHostModel model = StubHostModel.create(groups, inputsPerGroup, parameters, steps);
        final long optimizedStart = System.nanoTime();
        final PhysicsSimulatorService.SimulationResult result =
                NativePhysicsSimulationEngine.runSweeps(model.context(), request, true);
        final long optimizedNanos = System.nanoTime() - optimizedStart;

        System.out.printf(
                "Physics sweep benchmark (G=%d, I=%d, P=%d, S=%d): baseline=%.2f ms (getParameters=%d, getSources=%d), "
                        + "optimized=%.2f ms (getParameters=%d, getSources=%d), speedup=%.2fx%n",
                groups,
                inputsPerGroup,
                parameters,
                steps,
                baselineNanos / 1_000_000.0,
                baselineModel.parameterSet.getParametersCalls.get(),
                baselineModel.settingsSet.getSourcesCalls.get(),
                optimizedNanos / 1_000_000.0,
                model.parameterSet.getParametersCalls.get(),
                model.settingsSet.getSourcesCalls.get(),
                (double) baselineNanos / Math.max(1L, optimizedNanos));

        // Verify bit-for-bit identical SimulationResult between baseline and optimized engine.
        assertEquals(baselineResult, result, "optimized sweep produces exact same result as unoptimized baseline");
        assertTrue(result.available(), "sweep reports available");
        assertEquals(120, result.effectiveFps(), "calculation FPS matches host settings");
        // Each of G=20 groups runs I=3 single-input sweeps + 1 combined sweep = 4 * 120 = 480 steps -> 9600 total.
        assertEquals(
                groups * (inputsPerGroup + 1) * steps,
                result.totalSteps(),
                "total steps cover all single and combined sweeps");
        assertEquals(groups, result.outputs().size(), "one output metric per group");

        // Verify O(1) reflective list scans: getParameters() and getSources() are each called once per runSweeps().
        assertEquals(1, model.parameterSet.getParametersCalls.get(), "getParameters() is called once per sweep");
        assertEquals(1, model.settingsSet.getSourcesCalls.get(), "getSources() is called once per sweep");
        assertTrue(
                baselineModel.parameterSet.getParametersCalls.get() > groups * inputsPerGroup * steps,
                "baseline performs O(G*I*S) getParameters() scans");
        assertTrue(
                baselineModel.settingsSet.getSourcesCalls.get() > groups * 2,
                "baseline performs O(G) getSources() scans");

        // Verify evaluator reused one scratch HashMap per group and cleared it before every tick.
        assertEquals(
                groups * (inputsPerGroup + 1) * steps, StubEvaluatorBase.totalSteps.get(), "evaluator ran every tick");
        assertEquals(0, StubEvaluatorBase.nonEmptyScratchMapCount.get(), "scratch map is cleared before every tick");
        assertEquals(groups, StubEvaluatorBase.distinctMapsPerGroup.size(), "all 20 groups evaluated");
        for (final Map.Entry<StubGroup, Integer> entry : StubEvaluatorBase.distinctMapsPerGroup.entrySet()) {
            assertEquals(1, entry.getValue().intValue(), "each GroupSweep reuses a single scratch HashMap");
        }

        // Verify live peaks were restored (applyToLiveOutputs = false).
        for (int g = 0; g < groups; g++) {
            final StubOutput output = model.groups.get(g).outputs.get(0);
            assertEquals(-0.25F, output.valueBelowMinimum, TOLERANCE, "live negative peak restored");
            assertEquals(0.75F, output.valueExceededMaximum, TOLERANCE, "live positive peak restored");
        }

        // Verify full PoseSnapshot restoration for all parameters and vertices.
        for (int p = 0; p < parameters; p++) {
            final float expected = model.initialParameterValues[p];
            assertEquals(expected, model.parameters.get(p).value, TOLERANCE, "parameter " + p + " pose restored");
        }
        for (int g = 0; g < groups; g++) {
            final StubVertex vertex = model.groups.get(g).vertices.get(0);
            assertEquals(1.0F + g, vertex.position.getX(), TOLERANCE, "vertex position.x restored");
            assertEquals(2.0F + g, vertex.position.getY(), TOLERANCE, "vertex position.y restored");
            assertEquals(3.0F + g, vertex.oldPosition.getX(), TOLERANCE, "vertex oldPosition.x restored");
            assertEquals(4.0F + g, vertex.oldPosition.getY(), TOLERANCE, "vertex oldPosition.y restored");
            assertEquals(5.0F + g, vertex.localPosition.getX(), TOLERANCE, "vertex localPosition.x restored");
            assertEquals(6.0F + g, vertex.localPosition.getY(), TOLERANCE, "vertex localPosition.y restored");
        }
        assertEquals(1, model.modelSource.updateCalls.get(), "updateModelInstances called on pose restore");
        assertTrue(
                optimizedNanos < baselineNanos,
                "optimized sweep (" + optimizedNanos + " ns) should outperform baseline (" + baselineNanos + " ns)");

        // Verify applyToLiveOutputs = true keeps the measured peaks on live outputs.
        final PhysicsSimulatorService.SimulationRequest applyRequest =
                new PhysicsSimulatorService.SimulationRequest(List.of("Group_0"), 12, 1.0F, true);
        final PhysicsSimulatorService.SimulationResult applied =
                NativePhysicsSimulationEngine.runSweeps(model.context(), applyRequest, true);
        assertEquals(1, applied.outputs().size());
        assertEquals(
                applied.outputs().get(0).peakNegative(),
                model.groups.get(0).outputs.get(0).valueBelowMinimum,
                TOLERANCE);
        assertEquals(
                applied.outputs().get(0).peakPositive(),
                model.groups.get(0).outputs.get(0).valueExceededMaximum,
                TOLERANCE);
    }

    @Test
    void runSweepsPreservesFirstMatchSemanticsAndSkipsNullOrUnboundInputs() {
        final StubHostModel model = StubHostModel.create(1, 1, 2, 12);
        // Append a duplicate parameter GUID and duplicate group ID to verify putIfAbsent first-match semantics.
        final StubParameter primaryParam = model.parameters.get(0);
        final StubParameter duplicateParam =
                new StubParameter(primaryParam.guid.uuid, "ParamDup", -100.0F, 100.0F, 0.0F, 0.0F);
        model.parameters.add(duplicateParam);

        final StubGroup primaryGroup = model.groups.get(0);
        final StubGroup duplicateGroup = new StubGroup(
                primaryGroup.id.id,
                List.of(),
                List.of(new StubOutput(primaryParam.guid.uuid, 1, StubSourceType.SRC_TO_G_ANGLE, 100.0F, 2.0F)),
                List.of());
        model.groups.add(duplicateGroup);

        // Include null input, input with null GUID, and input with unbound GUID alongside the valid input.
        primaryGroup.inputs.add(null);
        primaryGroup.inputs.add(new StubInput(null));
        primaryGroup.inputs.add(new StubInput(new StubGuid("missing-guid")));

        final PhysicsSimulatorService.SimulationRequest request =
                new PhysicsSimulatorService.SimulationRequest(List.of(primaryGroup.id.id), 12, 1.0F, false);
        final PhysicsSimulatorService.SimulationResult result =
                NativePhysicsSimulationEngine.runSweeps(model.context(), request, true);

        assertEquals(1, result.outputs().size(), "only the requested group id produces metrics");
        assertEquals(
                1.5F, result.outputs().get(0).scale(), TOLERANCE, "first group with matching ID wins via putIfAbsent");
        assertEquals(
                1,
                duplicateParam.setValueCalls.get(),
                "duplicate parameter only receives the single pose-restore write, never excitation writes");
        assertEquals(
                12 * 2 + 1,
                primaryParam.setValueCalls.get(),
                "primary parameter receives all single + combined excitation writes plus pose restore");
    }

    /**
     * Mirrors the pre-optimization sweep path (linear findGroup/findParameter scans, per-group
     * parametersByGuid rebuilds, boxed Float invoke, and per-tick HashMap allocations) for
     * before-and-after metric equivalence and timing verification.
     */
    private static PhysicsSimulatorService.SimulationResult runBaselineUnoptimizedSweeps(
            final NativePhysicsSimulatorBridge.HostContext context,
            final PhysicsSimulatorService.SimulationRequest request) {
        final Object settingsSet = context.settingsSet();
        final int fps = NativePhysicsSimulationEngine.effectiveFps(settingsSet, 120);
        final float deltaSeconds = 1.0F / fps;
        final List<String> groupIds = new ArrayList<>();
        for (final Object rawSource : NativePhysicsSimulatorBridge.asList(
                NativePhysicsSimulatorBridge.invoke(settingsSet, NativePhysicsSimulatorBridge.GET_SOURCES))) {
            if (rawSource != null) {
                groupIds.add(NativePhysicsSimulatorBridge.groupIdOf(rawSource));
            }
        }
        final Object gravity =
                NativePhysicsSimulatorBridge.invoke(settingsSet, NativePhysicsSimulatorBridge.GET_GRAVITY);
        final Object wind = NativePhysicsSimulatorBridge.invoke(settingsSet, NativePhysicsSimulatorBridge.GET_WIND);
        final Object evaluator = NativePhysicsSimulatorBridge.newInstance(
                NativePhysicsSimulatorBridge.type(context.loader(), "com.live2d.cubism.doc.gameData.physics.b"),
                new Class<?>[0]);
        final int steps = Math.max(8, request.stepsPerSweep());
        int totalSteps = 0;
        for (final String groupId : groupIds) {
            final Object nativeGroup = baselineFindGroup(settingsSet, groupId);
            if (nativeGroup == null) {
                continue;
            }
            NativePhysicsSimulatorBridge.invoke(nativeGroup, "updatePhysicsSettings");
            for (final Object output : NativePhysicsSimulatorBridge.asList(
                    NativePhysicsSimulatorBridge.invoke(nativeGroup, NativePhysicsSimulatorBridge.GET_OUTPUTS))) {
                NativePhysicsSimulatorBridge.invoke(output, "setValueBelowMinimum", Float.valueOf(0.0F));
                NativePhysicsSimulatorBridge.invoke(output, "setValueExceededMaximum", Float.valueOf(0.0F));
            }
            final List<?> inputs = NativePhysicsSimulatorBridge.asList(
                    NativePhysicsSimulatorBridge.invoke(nativeGroup, NativePhysicsSimulatorBridge.GET_INPUTS));
            for (final Object input : inputs) {
                totalSteps += baselineExcite(
                        context,
                        nativeGroup,
                        List.of(input),
                        request.excitationAmplitude(),
                        steps,
                        evaluator,
                        gravity,
                        wind,
                        deltaSeconds);
            }
            totalSteps += baselineExcite(
                    context,
                    nativeGroup,
                    inputs,
                    request.excitationAmplitude(),
                    steps,
                    evaluator,
                    gravity,
                    wind,
                    deltaSeconds);
        }
        final List<PhysicsSimulatorService.SimulatedOutputMetric> metrics = new ArrayList<>();
        for (final String groupId : groupIds) {
            final Object nativeGroup = baselineFindGroup(settingsSet, groupId);
            if (nativeGroup == null) {
                continue;
            }
            final Map<String, Object> params = new HashMap<>();
            for (final Object param : NativePhysicsSimulatorBridge.asList(NativePhysicsSimulatorBridge.invoke(
                    context.parameterSet(), NativePhysicsSimulatorBridge.GET_PARAMETERS))) {
                params.putIfAbsent(
                        NativePhysicsSimulatorBridge.guidValue(
                                NativePhysicsSimulatorBridge.invoke(param, NativePhysicsSimulatorBridge.GET_GUID)),
                        param);
            }
            for (final Object output : NativePhysicsSimulatorBridge.asList(
                    NativePhysicsSimulatorBridge.invoke(nativeGroup, NativePhysicsSimulatorBridge.GET_OUTPUTS))) {
                final float peakNeg = NativePhysicsSimulatorBridge.readFloat(
                        NativePhysicsSimulatorBridge.invoke(output, "getValueBelowMinimum"), 0.0F);
                final float peakPos = NativePhysicsSimulatorBridge.readFloat(
                        NativePhysicsSimulatorBridge.invoke(output, "getValueExceededMaximum"), 0.0F);
                final float peak = Math.max(Math.abs(peakNeg), Math.abs(peakPos));
                final Object dest =
                        NativePhysicsSimulatorBridge.invoke(output, NativePhysicsSimulatorBridge.GET_DESTINATION);
                final Object param = params.get(NativePhysicsSimulatorBridge.guidValue(dest));
                final Object paramSrc =
                        NativePhysicsSimulatorBridge.invoke(param, NativePhysicsSimulatorBridge.GET_SOURCE);
                final float min = NativePhysicsSimulatorBridge.readFloat(
                        NativePhysicsSimulatorBridge.invoke(paramSrc, NativePhysicsSimulatorBridge.GET_MIN_VALUE),
                        0.0F);
                final float max = NativePhysicsSimulatorBridge.readFloat(
                        NativePhysicsSimulatorBridge.invoke(paramSrc, NativePhysicsSimulatorBridge.GET_MAX_VALUE),
                        0.0F);
                final float maxAbs = Math.max(Math.abs(min), Math.abs(max));
                final Object rawId = NativePhysicsSimulatorBridge.invoke(param, NativePhysicsSimulatorBridge.GET_ID);
                final String paramId =
                        (String) NativePhysicsSimulatorBridge.invoke(rawId, NativePhysicsSimulatorBridge.ID_STRING);
                metrics.add(new PhysicsSimulatorService.SimulatedOutputMetric(
                        groupId,
                        paramId,
                        NativePhysicsSimulatorBridge.readInt(
                                NativePhysicsSimulatorBridge.invoke(
                                        output, NativePhysicsSimulatorBridge.GET_VERTEX_INDEX),
                                0),
                        NativePhysicsSimulatorBridge.typeNameOf(
                                NativePhysicsSimulatorBridge.invoke(output, NativePhysicsSimulatorBridge.GET_TYPE)),
                        NativePhysicsSimulatorBridge.readFloat(
                                NativePhysicsSimulatorBridge.invoke(output, NativePhysicsSimulatorBridge.GET_WEIGHT),
                                0.0F),
                        NativePhysicsSimulatorBridge.effectiveScaleOf(output),
                        peakNeg,
                        peakPos,
                        maxAbs > 1.0E-6F ? (peak / maxAbs) * 100.0F : 0.0F));
            }
        }
        return new PhysicsSimulatorService.SimulationResult(true, fps, totalSteps, metrics);
    }

    private static int baselineExcite(
            final NativePhysicsSimulatorBridge.HostContext context,
            final Object nativeGroup,
            final List<?> inputs,
            final float amplitude,
            final int steps,
            final Object evaluator,
            final Object gravity,
            final Object wind,
            final float deltaSeconds) {
        final List<float[]> tracks = new ArrayList<>(inputs.size());
        for (final Object input : inputs) {
            final Object param = baselineFindParameter(
                    context, NativePhysicsSimulatorBridge.invoke(input, NativePhysicsSimulatorBridge.GET_SOURCE));
            tracks.add(NativePhysicsSimulationEngine.track(param, amplitude, steps));
        }
        for (int tick = 0; tick < steps; tick++) {
            for (int i = 0; i < inputs.size(); i++) {
                final Object param = baselineFindParameter(
                        context,
                        NativePhysicsSimulatorBridge.invoke(inputs.get(i), NativePhysicsSimulatorBridge.GET_SOURCE));
                if (param != null) {
                    NativePhysicsSimulatorBridge.invoke(param, "setValue", Float.valueOf(tracks.get(i)[tick]));
                }
            }
            NativePhysicsSimulatorBridge.invoke(
                    evaluator,
                    "a",
                    nativeGroup,
                    context.parameterSet(),
                    gravity,
                    wind,
                    Float.valueOf(deltaSeconds),
                    null,
                    Boolean.FALSE,
                    new HashMap<Object, Object>(),
                    null,
                    null);
        }
        return steps;
    }

    private static Object baselineFindGroup(final Object settingsSet, final String groupId) {
        for (final Object rawSource : NativePhysicsSimulatorBridge.asList(
                NativePhysicsSimulatorBridge.invoke(settingsSet, NativePhysicsSimulatorBridge.GET_SOURCES))) {
            if (rawSource != null && groupId.equals(NativePhysicsSimulatorBridge.groupIdOf(rawSource))) {
                return rawSource;
            }
        }
        return null;
    }

    private static Object baselineFindParameter(
            final NativePhysicsSimulatorBridge.HostContext context, final Object rawGuid) {
        final String guid = NativePhysicsSimulatorBridge.guidValue(rawGuid);
        for (final Object parameter : NativePhysicsSimulatorBridge.asList(NativePhysicsSimulatorBridge.invoke(
                context.parameterSet(), NativePhysicsSimulatorBridge.GET_PARAMETERS))) {
            if (parameter != null
                    && guid.equals(NativePhysicsSimulatorBridge.guidValue(
                            NativePhysicsSimulatorBridge.invoke(parameter, NativePhysicsSimulatorBridge.GET_GUID)))) {
                return parameter;
            }
        }
        return null;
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

    public static final class PrimitiveFloatReceiver {
        float value;
        int calls;

        public void setValue(final float next) {
            this.value = next;
            this.calls++;
        }
    }

    public static final class BoxedFloatReceiver {
        Float value;
        int calls;

        public void setValue(final Float next) {
            this.value = next;
            this.calls++;
        }
    }

    public enum StubSourceType {
        SRC_TO_X,
        SRC_TO_Y,
        SRC_TO_G_ANGLE
    }

    public static final class StubGuid {
        final String uuid;

        StubGuid(final String uuid) {
            this.uuid = uuid;
        }

        public String getUuidString() {
            return uuid;
        }
    }

    public static final class StubId {
        final String id;
        final AtomicInteger getIdStringCalls = new AtomicInteger();

        StubId(final String id) {
            this.id = id;
        }

        public String getIdString() {
            getIdStringCalls.incrementAndGet();
            return id;
        }
    }

    public static final class StubParameterSource {
        final float min;
        final float max;
        final float defaultValue;
        final AtomicInteger metadataReads = new AtomicInteger();

        StubParameterSource(final float min, final float max, final float defaultValue) {
            this.min = min;
            this.max = max;
            this.defaultValue = defaultValue;
        }

        public float getMinValue() {
            metadataReads.incrementAndGet();
            return min;
        }

        public float getMaxValue() {
            metadataReads.incrementAndGet();
            return max;
        }

        public float getDefaultValue() {
            metadataReads.incrementAndGet();
            return defaultValue;
        }
    }

    public static final class StubParameter {
        final StubGuid guid;
        final StubId id;
        final StubParameterSource source;
        final AtomicInteger setValueCalls = new AtomicInteger();
        float value;

        StubParameter(
                final String guid,
                final String id,
                final float min,
                final float max,
                final float defaultValue,
                final float initialValue) {
            this.guid = new StubGuid(guid);
            this.id = new StubId(id);
            this.source = new StubParameterSource(min, max, defaultValue);
            this.value = initialValue;
        }

        public StubGuid getGuid() {
            return guid;
        }

        public StubId getId() {
            return id;
        }

        public StubParameterSource getSource() {
            return source;
        }

        public float getValue() {
            return value;
        }

        public void setValue(final float next) {
            this.value = next;
            this.setValueCalls.incrementAndGet();
        }
    }

    public static final class StubInput {
        final StubGuid source;

        StubInput(final StubGuid source) {
            this.source = source;
        }

        public StubGuid getSource() {
            return source;
        }
    }

    public static final class StubOutput {
        final StubGuid destination;
        final int vertexIndex;
        final StubSourceType type;
        final float weight;
        final float angleScale;
        float valueBelowMinimum = -0.25F;
        float valueExceededMaximum = 0.75F;

        StubOutput(
                final String destinationGuid,
                final int vertexIndex,
                final StubSourceType type,
                final float weight,
                final float angleScale) {
            this.destination = new StubGuid(destinationGuid);
            this.vertexIndex = vertexIndex;
            this.type = type;
            this.weight = weight;
            this.angleScale = angleScale;
        }

        public StubGuid getDestination() {
            return destination;
        }

        public int getVertexIndex() {
            return vertexIndex;
        }

        public StubSourceType getType() {
            return type;
        }

        public float getWeight() {
            return weight;
        }

        public float getAngleScale() {
            return angleScale;
        }

        public float getValueBelowMinimum() {
            return valueBelowMinimum;
        }

        public float getValueExceededMaximum() {
            return valueExceededMaximum;
        }

        public void setValueBelowMinimum(final float value) {
            this.valueBelowMinimum = value;
        }

        public void setValueExceededMaximum(final float value) {
            this.valueExceededMaximum = value;
        }
    }

    public static class StubVector2Base {
        private final float x;
        private final float y;

        public StubVector2Base(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    public static final class StubVertex {
        StubVector2Base position;
        StubVector2Base oldPosition;
        StubVector2Base localPosition;

        StubVertex(
                final StubVector2Base position,
                final StubVector2Base oldPosition,
                final StubVector2Base localPosition) {
            this.position = position;
            this.oldPosition = oldPosition;
            this.localPosition = localPosition;
        }

        public StubVector2Base getPosition() {
            return position;
        }

        public StubVector2Base getOldPosition() {
            return oldPosition;
        }

        public StubVector2Base getLocalPosition() {
            return localPosition;
        }

        public void setPosition(final StubVector2Base next) {
            this.position = next;
        }

        public void setOldPosition(final StubVector2Base next) {
            this.oldPosition = next;
        }

        public void setLocalPosition(final StubVector2Base next) {
            this.localPosition = next;
        }
    }

    public static final class StubGroup {
        final StubId id;
        final List<StubInput> inputs;
        final List<StubOutput> outputs;
        final List<StubVertex> vertices;
        final AtomicInteger updatePhysicsSettingsCalls = new AtomicInteger();
        final AtomicInteger getVerticesCalls = new AtomicInteger();

        StubGroup(
                final String id,
                final List<StubInput> inputs,
                final List<StubOutput> outputs,
                final List<StubVertex> vertices) {
            this.id = new StubId(id);
            this.inputs = new ArrayList<>(inputs);
            this.outputs = new ArrayList<>(outputs);
            this.vertices = new ArrayList<>(vertices);
        }

        public StubId getId() {
            return id;
        }

        public List<StubInput> getInputs() {
            return inputs;
        }

        public List<StubOutput> getOutputs() {
            return outputs;
        }

        public List<StubVertex> getVertices() {
            getVerticesCalls.incrementAndGet();
            return vertices;
        }

        public void updatePhysicsSettings() {
            updatePhysicsSettingsCalls.incrementAndGet();
        }
    }

    public static final class StubSettingsSet {
        final int settingFps;
        final List<StubGroup> sources;
        final StubVector2Base gravity;
        final StubVector2Base wind;
        final AtomicInteger getSourcesCalls = new AtomicInteger();
        final AtomicReference<Boolean> lastIgnoreFps = new AtomicReference<>();

        StubSettingsSet(
                final int settingFps,
                final List<StubGroup> sources,
                final StubVector2Base gravity,
                final StubVector2Base wind) {
            this.settingFps = settingFps;
            this.sources = sources;
            this.gravity = gravity;
            this.wind = wind;
        }

        public int getSettingFPS() {
            return settingFps;
        }

        public List<StubGroup> getSources() {
            getSourcesCalls.incrementAndGet();
            return sources;
        }

        public StubVector2Base getGravity() {
            return gravity;
        }

        public StubVector2Base getWind() {
            return wind;
        }

        public StubVerifiedSettingSet createVerifiedSettingSet(final StubModelSource source, final boolean ignoreFps) {
            lastIgnoreFps.set(ignoreFps);
            return new StubVerifiedSettingSet(ignoreFps, settingFps);
        }
    }

    public static final class StubVerifiedSettingSet {
        final boolean ignoreFps;
        final int settingFps;

        StubVerifiedSettingSet(final boolean ignoreFps, final int settingFps) {
            this.ignoreFps = ignoreFps;
            this.settingFps = settingFps;
        }

        public List<Object> a() {
            return List.of();
        }
    }

    public static class StubPhysicsJsonExporterBase {
        public String a(final StubModelSource source, final StubVerifiedSettingSet verified) {
            return verified.ignoreFps
                    ? "{\"Version\":3,\"Meta\":{\"PhysicsSettingCount\":1}}"
                    : "{\"Version\":3,\"Meta\":{\"Fps\":" + verified.settingFps + ",\"PhysicsSettingCount\":1}}";
        }
    }

    public static final class StubParameterSet {
        final List<StubParameter> parameters;
        final Map<String, StubParameter> byGuid;
        final AtomicInteger getParametersCalls = new AtomicInteger();

        StubParameterSet(final List<StubParameter> parameters) {
            this.parameters = parameters;
            this.byGuid = new HashMap<>();
            for (final StubParameter parameter : parameters) {
                this.byGuid.putIfAbsent(parameter.guid.uuid, parameter);
            }
        }

        public List<StubParameter> getParameters() {
            getParametersCalls.incrementAndGet();
            return parameters;
        }
    }

    public static final class StubModelSource {
        final AtomicInteger updateCalls = new AtomicInteger();

        public void updateModelInstances() {
            updateCalls.incrementAndGet();
        }
    }

    public static class StubEvaluatorBase {
        static final AtomicInteger totalSteps = new AtomicInteger();
        static final AtomicInteger nonEmptyScratchMapCount = new AtomicInteger();
        static final Map<StubGroup, Integer> distinctMapsPerGroup = new IdentityHashMap<>();
        private static final Map<StubGroup, Object> lastMapByGroup = new IdentityHashMap<>();
        private static final Map<StubGroup, Float> stateByGroup = new IdentityHashMap<>();
        static float outputMultiplier = 1.0F;
        static float decayFactor = 0.0F;
        static float ringAmplitude = 0.0F;

        static void reset() {
            totalSteps.set(0);
            nonEmptyScratchMapCount.set(0);
            distinctMapsPerGroup.clear();
            lastMapByGroup.clear();
            stateByGroup.clear();
            outputMultiplier = 1.0F;
            decayFactor = 0.0F;
            ringAmplitude = 0.0F;
        }

        public void a(
                final StubGroup group,
                final StubParameterSet parameterSet,
                final StubVector2Base gravity,
                final StubVector2Base wind,
                final float deltaSeconds,
                final Object noop,
                final boolean applyToOutputs,
                final HashMap<Object, Object> outMap,
                final Object viewerMask,
                final Object extra) {
            totalSteps.incrementAndGet();
            assertNotNull(outMap, "scratch map is provided");
            if (!outMap.isEmpty()) {
                nonEmptyScratchMapCount.incrementAndGet();
            }
            outMap.put("marker", Float.valueOf(deltaSeconds));
            final Object previousMap = lastMapByGroup.putIfAbsent(group, outMap);
            if (previousMap == null) {
                distinctMapsPerGroup.put(group, Integer.valueOf(1));
            } else if (previousMap != outMap) {
                distinctMapsPerGroup.merge(group, Integer.valueOf(1), Integer::sum);
            }
            float sum = 0.0F;
            int boundInputs = 0;
            for (final StubInput input : group.inputs) {
                if (input == null || input.source == null) {
                    continue;
                }
                final StubParameter param = parameterSet.byGuid.get(input.source.uuid);
                if (param != null) {
                    sum += param.value;
                    boundInputs++;
                }
            }
            final float rawResponse = boundInputs == 0 ? 0.0F : (sum / boundInputs) * outputMultiplier;
            final float prevState = stateByGroup.getOrDefault(group, 0.0F);
            final float damped =
                    decayFactor > 0.0F ? prevState * decayFactor + rawResponse * (1.0F - decayFactor) : rawResponse;
            final float ring = ringAmplitude > 0.0F ? ringAmplitude * (float) Math.sin(totalSteps.get() * 0.45) : 0.0F;
            final float response = damped + ring;
            stateByGroup.put(group, damped);
            for (final StubOutput output : group.outputs) {
                final StubParameter outParam =
                        output.destination == null ? null : parameterSet.byGuid.get(output.destination.uuid);
                float clamped = response;
                if (outParam != null) {
                    clamped = Math.max(outParam.source.min, Math.min(outParam.source.max, response));
                    outMap.put(outParam.id, Float.valueOf(clamped));
                }
                if (response < output.valueBelowMinimum) {
                    output.valueBelowMinimum = response;
                }
                if (response > output.valueExceededMaximum) {
                    output.valueExceededMaximum = response;
                }
            }
            for (int v = 0; v < group.vertices.size(); v++) {
                final StubVertex vertex = group.vertices.get(v);
                final float scale = 1.0F + v * 0.5F;
                vertex.position = new StubVector2Base(response * scale, -response * scale);
                vertex.oldPosition = new StubVector2Base(response * 0.5F * scale, -response * 0.5F * scale);
                vertex.localPosition = new StubVector2Base(response * 0.25F * scale, -response * 0.25F * scale);
            }
        }
    }

    private static final class StubHostClassLoader extends ClassLoader {
        private static final String FUNCTION1 = "kotlin.jvm.functions.Function1";
        private static final String UNIT = "kotlin.Unit";
        private static final String VECTOR2 = "com.live2d.graphics3d.type.GVector2";
        private static final String EVALUATOR = "com.live2d.cubism.doc.gameData.physics.b";
        private static final String JSON_EXPORTER = "com.live2d.cubism.doc.gameData.a.a";

        StubHostClassLoader() {
            super(NativePhysicsSimulatorBridgeTest.class.getClassLoader());
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            return switch (name) {
                case FUNCTION1 -> define(name, generateFunction1());
                case UNIT -> define(name, generateUnit());
                case VECTOR2 -> define(name, generateVector2());
                case EVALUATOR -> define(name, generateEvaluator());
                case JSON_EXPORTER -> define(name, generateJsonExporter());
                default -> throw new ClassNotFoundException(name);
            };
        }

        private Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }

        private static byte[] generateFunction1() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                    "kotlin/jvm/functions/Function1",
                    null,
                    "java/lang/Object",
                    null);
            cw.visitMethod(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                            "invoke",
                            "(Ljava/lang/Object;)Ljava/lang/Object;",
                            null,
                            null)
                    .visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateUnit() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "kotlin/Unit", null, "java/lang/Object", null);
            cw.visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                            "INSTANCE",
                            "Lkotlin/Unit;",
                            null,
                            null)
                    .visitEnd();
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PRIVATE, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitTypeInsn(Opcodes.NEW, "kotlin/Unit");
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitMethodInsn(Opcodes.INVOKESPECIAL, "kotlin/Unit", "<init>", "()V", false);
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, "kotlin/Unit", "INSTANCE", "Lkotlin/Unit;");
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateVector2() {
            final String superInternal = StubVector2Base.class.getName().replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/graphics3d/type/GVector2", null, superInternal, null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.FLOAD, 1);
            init.visitVarInsn(Opcodes.FLOAD, 2);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, superInternal, "<init>", "(FF)V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateEvaluator() {
            final String superInternal = StubEvaluatorBase.class.getName().replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/live2d/cubism/doc/gameData/physics/b",
                    null,
                    superInternal,
                    null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, superInternal, "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateJsonExporter() {
            final String superInternal =
                    StubPhysicsJsonExporterBase.class.getName().replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/cubism/doc/gameData/a/a", null, superInternal, null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, superInternal, "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }
    }

    private static final class StubHostModel {
        final ClassLoader loader;
        final List<StubParameter> parameters;
        final float[] initialParameterValues;
        final List<StubGroup> groups;
        final StubSettingsSet settingsSet;
        final StubParameterSet parameterSet;
        final StubModelSource modelSource;

        private StubHostModel(
                final ClassLoader loader,
                final List<StubParameter> parameters,
                final float[] initialParameterValues,
                final List<StubGroup> groups,
                final StubSettingsSet settingsSet,
                final StubParameterSet parameterSet,
                final StubModelSource modelSource) {
            this.loader = loader;
            this.parameters = parameters;
            this.initialParameterValues = initialParameterValues;
            this.groups = groups;
            this.settingsSet = settingsSet;
            this.parameterSet = parameterSet;
            this.modelSource = modelSource;
        }

        static StubHostModel create(
                final int groupCount, final int inputsPerGroup, final int parameterCount, final int fps) {
            StubEvaluatorBase.reset();
            final ClassLoader loader = new StubHostClassLoader();
            final List<StubParameter> parameters = new ArrayList<>(parameterCount);
            final float[] initialValues = new float[parameterCount];
            for (int p = 0; p < parameterCount; p++) {
                final String id = p < groupCount ? "ParamOut_" + p : "Param_" + p;
                final float initial = (p % 7) - 3.0F;
                initialValues[p] = initial;
                parameters.add(new StubParameter("guid-" + p, id, -30.0F, 30.0F, 0.0F, initial));
            }
            final List<StubGroup> groups = new ArrayList<>(groupCount);
            for (int g = 0; g < groupCount; g++) {
                final List<StubInput> inputs = new ArrayList<>(inputsPerGroup);
                for (int i = 0; i < inputsPerGroup; i++) {
                    final int paramIndex = (g * inputsPerGroup + i) % parameterCount;
                    inputs.add(new StubInput(new StubGuid("guid-" + paramIndex)));
                }
                final List<StubOutput> outputs = List.of(
                        new StubOutput("guid-" + (g % parameterCount), 1, StubSourceType.SRC_TO_G_ANGLE, 100.0F, 1.5F));
                final List<StubVertex> vertices = List.of(new StubVertex(
                        new StubVector2Base(1.0F + g, 2.0F + g),
                        new StubVector2Base(3.0F + g, 4.0F + g),
                        new StubVector2Base(5.0F + g, 6.0F + g)));
                groups.add(new StubGroup("Group_" + g, inputs, outputs, vertices));
            }
            final StubSettingsSet settingsSet =
                    new StubSettingsSet(fps, groups, new StubVector2Base(0.0F, -1.0F), new StubVector2Base(0.0F, 0.0F));
            final StubParameterSet parameterSet = new StubParameterSet(parameters);
            final StubModelSource modelSource = new StubModelSource();
            return new StubHostModel(loader, parameters, initialValues, groups, settingsSet, parameterSet, modelSource);
        }

        NativePhysicsSimulatorBridge.HostContext context() {
            return new NativePhysicsSimulatorBridge.HostContext(
                    loader, null, null, null, null, modelSource, settingsSet, parameterSet);
        }
    }

    @Test
    void invokeCachesPrimitiveSetterHandlesForSetOpaqueSetSpacingAndSetFontSize() throws Exception {
        final PrimitiveSetterWidget widget = new PrimitiveSetterWidget();
        final var opaque1 =
                NativePhysicsSimulatorBridge.resolveInvokeMethod(widget.getClass(), "setOpaque", Boolean.FALSE);
        final var spacing1 =
                NativePhysicsSimulatorBridge.resolveInvokeMethod(widget.getClass(), "setSpacing", Integer.valueOf(3));
        final var fontSize1 =
                NativePhysicsSimulatorBridge.resolveInvokeMethod(widget.getClass(), "setFontSize", Integer.valueOf(12));

        assertNotNull(opaque1);
        assertNotNull(spacing1);
        assertNotNull(fontSize1);
        assertEquals(boolean.class, opaque1.getParameterTypes()[0]);
        assertEquals(int.class, spacing1.getParameterTypes()[0]);
        assertEquals(int.class, fontSize1.getParameterTypes()[0]);

        // Repeated resolutions hit the per-class cache and return the exact same Method instance.
        assertSame(
                opaque1,
                NativePhysicsSimulatorBridge.resolveInvokeMethod(widget.getClass(), "setOpaque", Boolean.TRUE));
        assertSame(
                spacing1,
                NativePhysicsSimulatorBridge.resolveInvokeMethod(widget.getClass(), "setSpacing", Integer.valueOf(8)));
        assertSame(
                fontSize1,
                NativePhysicsSimulatorBridge.resolveInvokeMethod(
                        widget.getClass(), "setFontSize", Integer.valueOf(14)));

        NativePhysicsSimulatorBridge.invoke(widget, "setOpaque", Boolean.TRUE);
        NativePhysicsSimulatorBridge.invoke(widget, "setSpacing", Integer.valueOf(5));
        NativePhysicsSimulatorBridge.invoke(widget, "setFontSize", Integer.valueOf(13));

        assertTrue(widget.opaque);
        assertEquals(5, widget.spacing);
        assertEquals(13, widget.fontSize);
    }

    @Test
    void rowSourceDuplicateAndFindSimulatorOwnerCacheReflectionMetadataPerClass() throws Exception {
        final ClassLoader loader = new CachedRowClassLoader();
        final Class<?> modelClass =
                loader.loadClass(NativePhysicsParameterSurfaceSupport.PARAM_ROW_PACKAGE_PREFIX + "FakeRowModel");
        final Class<?> paneClass =
                loader.loadClass(NativePhysicsParameterSurfaceSupport.PARAM_ROW_PACKAGE_PREFIX + "FakeRowPane");
        final Object rowModel = modelClass.getDeclaredConstructor().newInstance();
        final Object originalPane = paneClass.getDeclaredConstructor(modelClass).newInstance(rowModel);

        final NativePhysicsParameterSurfaceSupport.RowSource rowSource =
                new NativePhysicsParameterSurfaceSupport.RowSource(new Object(), originalPane);
        final Object dup1 = rowSource.duplicate();
        final Object dup2 = rowSource.duplicate();
        assertNotNull(dup1);
        assertNotNull(dup2);
        final NativePhysicsParameterSurfaceSupport.RowDuplicateBinding binding1 =
                NativePhysicsParameterSurfaceSupport.rowDuplicateBinding(paneClass);
        final NativePhysicsParameterSurfaceSupport.RowDuplicateBinding binding2 =
                NativePhysicsParameterSurfaceSupport.rowDuplicateBinding(paneClass);
        assertNotNull(binding1);
        assertSame(binding1, binding2, "RowSource.duplicate() must reuse cached constructor/field binding");
        assertSame(binding1.constructor(), binding2.constructor());
        assertSame(binding1.modelField(), binding2.modelField());

        final Class<?> ownerClass =
                loader.loadClass(NativePhysicsParameterSurfaceSupport.SIMULATOR_ATTRIBUTE_OWNER_CLASS);
        final Class<?> panelClass = loader.loadClass("dev.turboism.test.FakePanelWithOwner");
        final Object owner = ownerClass.getDeclaredConstructor().newInstance();
        final Object panel1 = panelClass.getDeclaredConstructor(Object.class).newInstance(owner);
        final Object panel2 = panelClass.getDeclaredConstructor(Object.class).newInstance(owner);

        assertSame(owner, NativePhysicsParameterSurfaceSupport.findSimulatorOwner(panel1));
        final Field matchedField = NativePhysicsParameterSurfaceSupport.simulatorOwnerFieldCache(panelClass)
                .matchedField();
        assertNotNull(matchedField, "findSimulatorOwner must cache the matched owner field on first hit");
        assertSame(owner, NativePhysicsParameterSurfaceSupport.findSimulatorOwner(panel2));
        assertSame(
                matchedField,
                NativePhysicsParameterSurfaceSupport.simulatorOwnerFieldCache(panelClass)
                        .matchedField());
    }

    @Test
    void defaultSliceFrameBudgetSplitsStepHoldAcrossMultipleEdtSlicesAndRestoresPoseOnCancel() throws Exception {
        assertTrue(
                NativePhysicsTransientAuditor.DEFAULT_SLICE_FRAME_BUDGET >= 30
                        && NativePhysicsTransientAuditor.DEFAULT_SLICE_FRAME_BUDGET <= 60,
                "DEFAULT_SLICE_FRAME_BUDGET should stay within 30..60 frames (got "
                        + NativePhysicsTransientAuditor.DEFAULT_SLICE_FRAME_BUDGET
                        + ")");

        final PhysicsSimulatorService.TransientSimulationRequest request =
                PhysicsSimulatorService.TransientSimulationRequest.stepHold(List.of("Group_0"), 1);

        final StubHostModel syncModel = StubHostModel.create(1, 1, 3, 60);
        StubEvaluatorBase.reset();
        StubEvaluatorBase.outputMultiplier = 0.6F;
        StubEvaluatorBase.decayFactor = 0.82F;
        final PhysicsSimulatorService.TransientSimulationResult expected =
                NativePhysicsTransientAuditor.runSync(syncModel.context(), request, null);

        final StubHostModel asyncModel = StubHostModel.create(1, 1, 3, 60);
        StubEvaluatorBase.reset();
        StubEvaluatorBase.outputMultiplier = 0.6F;
        StubEvaluatorBase.decayFactor = 0.82F;
        final Deque<Runnable> queue = new ArrayDeque<>();
        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> future =
                NativePhysicsTransientAuditor.runAsync(
                        asyncModel::context,
                        request,
                        queue::addLast,
                        () -> false,
                        NativePhysicsTransientAuditor.DEFAULT_SLICE_FRAME_BUDGET);

        int slices = 0;
        while (!queue.isEmpty()) {
            queue.removeFirst().run();
            slices++;
        }
        assertTrue(slices >= 4, "step_hold with tuned default budget must span multiple slices (got " + slices + ")");
        assertEquals(expected, future.get(5, TimeUnit.SECONDS));

        // Verify mid-flight cancellation with tuned default budget aborts early and restores original model pose.
        final StubHostModel cancelModel = StubHostModel.create(1, 1, 3, 60);
        StubEvaluatorBase.reset();
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final Deque<Runnable> cancelQueue = new ArrayDeque<>();
        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> cancelFuture =
                NativePhysicsTransientAuditor.runAsync(
                        cancelModel::context,
                        request,
                        cancelQueue::addLast,
                        cancelled::get,
                        NativePhysicsTransientAuditor.DEFAULT_SLICE_FRAME_BUDGET);

        // Run first slice, then cancel before second slice.
        assertFalse(cancelQueue.isEmpty());
        cancelQueue.removeFirst().run();
        assertFalse(cancelFuture.isDone(), "simulation should still be in progress after first tuned slice");
        cancelled.set(true);
        while (!cancelQueue.isEmpty()) {
            cancelQueue.removeFirst().run();
        }
        assertTrue(cancelFuture.isCompletedExceptionally(), "cancelled audit must fail exceptionally");
        assertThrows(CancellationException.class, () -> cancelFuture.get(5, TimeUnit.SECONDS));
        for (int i = 0; i < cancelModel.parameters.size(); i++) {
            assertEquals(
                    cancelModel.initialParameterValues[i],
                    cancelModel.parameters.get(i).value,
                    TOLERANCE,
                    "original pose must be restored after mid-flight cancellation");
        }
    }

    public static final class PrimitiveSetterWidget {
        boolean opaque;
        int spacing;
        int fontSize;

        public void setOpaque(final boolean opaque) {
            this.opaque = opaque;
        }

        public void setSpacing(final int spacing) {
            this.spacing = spacing;
        }

        public void setFontSize(final int fontSize) {
            this.fontSize = fontSize;
        }
    }

    private static final class CachedRowClassLoader extends ClassLoader {
        private final Map<String, byte[]> classes = new HashMap<>();

        private CachedRowClassLoader() {
            super(NativePhysicsSimulatorBridgeTest.class.getClassLoader());
            final String modelName = NativePhysicsParameterSurfaceSupport.PARAM_ROW_PACKAGE_PREFIX + "FakeRowModel";
            final String paneName = NativePhysicsParameterSurfaceSupport.PARAM_ROW_PACKAGE_PREFIX + "FakeRowPane";
            final String ownerName = NativePhysicsParameterSurfaceSupport.SIMULATOR_ATTRIBUTE_OWNER_CLASS;
            final String panelName = "dev.turboism.test.FakePanelWithOwner";

            classes.put(modelName, emptyPublicClass(modelName));
            classes.put(paneName, buildFakeRowPane(paneName, modelName));
            classes.put(ownerName, emptyPublicClass(ownerName));
            classes.put(panelName, buildFakePanelWithOwner(panelName));
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] bytes = classes.get(name);
            if (bytes != null) {
                return defineClass(name, bytes, 0, bytes.length);
            }
            return super.findClass(name);
        }

        private static byte[] emptyPublicClass(final String name) {
            final String internal = name.replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internal, null, "java/lang/Object", null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] buildFakeRowPane(final String paneName, final String modelName) {
            final String internal = paneName.replace('.', '/');
            final String modelDesc = "L" + modelName.replace('.', '/') + ";";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internal, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "model", modelDesc, null, null)
                    .visitEnd();
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + modelDesc + ")V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, internal, "model", modelDesc);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            final MethodVisitor setOpaque = cw.visitMethod(Opcodes.ACC_PUBLIC, "setOpaque", "(Z)V", null, null);
            setOpaque.visitCode();
            setOpaque.visitInsn(Opcodes.RETURN);
            setOpaque.visitMaxs(0, 0);
            setOpaque.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] buildFakePanelWithOwner(final String panelName) {
            final String internal = panelName.replace('.', '/');
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internal, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "owner", "Ljava/lang/Object;", null, null)
                    .visitEnd();
            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/Object;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, internal, "owner", "Ljava/lang/Object;");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }
    }

    @Test
    void cachedMethodHandleFieldAccessReadsWritesAndFailsClosedOnMissingFields() {
        final FieldAccessChild child = new FieldAccessChild();

        // Static field reads (public, private, superclass).
        assertEquals(
                "public-static", NativePhysicsSimulatorBridge.getStaticField(FieldAccessChild.class, "PUBLIC_STATIC"));
        assertEquals(
                "private-static",
                NativePhysicsSimulatorBridge.getStaticField(FieldAccessChild.class, "PRIVATE_STATIC"));
        assertEquals(
                "parent-static", NativePhysicsSimulatorBridge.getStaticField(FieldAccessChild.class, "PARENT_STATIC"));
        // Warm repeat reads hit cached MethodHandles.
        assertEquals(
                "public-static", NativePhysicsSimulatorBridge.getStaticField(FieldAccessChild.class, "PUBLIC_STATIC"));

        // Static field fail-closed cases: missing field, instance field, null owner, null name.
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativePhysicsSimulatorBridge.getStaticField(FieldAccessChild.class, "NO_SUCH_FIELD"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativePhysicsSimulatorBridge.getStaticField(FieldAccessChild.class, "childValue"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativePhysicsSimulatorBridge.getStaticField(null, "PUBLIC_STATIC"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativePhysicsSimulatorBridge.getStaticField(FieldAccessChild.class, null));

        // Instance field reads (declared private, superclass private, primitive, static via instance).
        assertEquals("initial-child", NativePhysicsSimulatorBridge.getField(child, "childValue"));
        assertEquals("initial-parent", NativePhysicsSimulatorBridge.getField(child, "parentValue"));
        assertEquals(7, NativePhysicsSimulatorBridge.getField(child, "previewMode"));
        assertEquals("private-static", NativePhysicsSimulatorBridge.getField(child, "PRIVATE_STATIC"));

        // Instance field read fail-closed cases.
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativePhysicsSimulatorBridge.getField(child, "missingField"));
        assertThrows(
                UnsupportedOperationException.class, () -> NativePhysicsSimulatorBridge.getField(null, "childValue"));
        assertThrows(UnsupportedOperationException.class, () -> NativePhysicsSimulatorBridge.getField(child, null));

        // Instance field writes (declared private, superclass private, primitive unboxing).
        assertTrue(NativePhysicsSimulatorBridge.setField(child, "childValue", "updated-child"));
        assertEquals("updated-child", NativePhysicsSimulatorBridge.getField(child, "childValue"));
        assertTrue(NativePhysicsSimulatorBridge.setField(child, "parentValue", "updated-parent"));
        assertEquals("updated-parent", NativePhysicsSimulatorBridge.getField(child, "parentValue"));
        assertTrue(NativePhysicsSimulatorBridge.setField(child, "previewMode", Integer.valueOf(3)));
        assertEquals(3, NativePhysicsSimulatorBridge.getField(child, "previewMode"));

        // Instance field write fail-closed cases: missing field or null returns false; incompatible type throws.
        assertFalse(NativePhysicsSimulatorBridge.setField(child, "missingField", "x"));
        assertFalse(NativePhysicsSimulatorBridge.setField(null, "childValue", "x"));
        assertFalse(NativePhysicsSimulatorBridge.setField(child, null, "x"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativePhysicsSimulatorBridge.setField(child, "previewMode", "not-an-int"));
    }

    private static class FieldAccessParent {
        private static final String PARENT_STATIC = "parent-static";
        private String parentValue = "initial-parent";
    }

    private static final class FieldAccessChild extends FieldAccessParent {
        public static final String PUBLIC_STATIC = "public-static";
        private static final String PRIVATE_STATIC = "private-static";
        private String childValue = "initial-child";
        private int previewMode = 7;
    }
}
