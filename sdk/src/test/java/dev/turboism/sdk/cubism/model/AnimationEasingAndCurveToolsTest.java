package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

final class AnimationEasingAndCurveToolsTest {

    @Test
    void all25EasingPresetsCover8FamiliesAndStayTimeMonotonic() {
        final AnimationEasingPreset[] presets = AnimationEasingPreset.values();
        assertEquals(25, presets.length, "Expected exactly 25 easing presets");

        final Set<String> families = java.util.Arrays.stream(presets)
                .map(AnimationEasingPreset::family)
                .collect(Collectors.toSet());
        assertEquals(Set.of("Basic", "Cubic", "Sine", "Quad", "Quart", "Quint", "Expo", "Circ"), families);

        final double[][] valueSpans = {
            {0.0, 1.0}, // positive increase
            {1.0, -2.5}, // reversed decrease
            {0.5, 0.5}, // zero amplitude
            {-30.0, 30.0} // symmetric wide range
        };

        for (final AnimationEasingPreset preset : presets) {
            assertTrue(preset.x1() >= 0.0 && preset.x1() <= 1.0, preset + " x1 out of [0,1]");
            assertTrue(preset.x2() >= 0.0 && preset.x2() <= 1.0, preset + " x2 out of [0,1]");

            for (final double[] span : valueSpans) {
                final int startFrame = 10;
                final int endFrame = 40;
                final double startVal = span[0];
                final double endVal = span[1];
                final AnimationBezierHandlePair pair = preset.mapHandles(startFrame, startVal, endFrame, endVal);

                assertTrue(
                        pair.outHandle().frame() >= startFrame
                                && pair.outHandle().frame() <= endFrame,
                        preset + " outHandle frame out of bounds");
                assertTrue(
                        pair.inHandle().frame() >= startFrame && pair.inHandle().frame() <= endFrame,
                        preset + " inHandle frame out of bounds");
                assertFalse(pair.outHandle().corner());
                assertFalse(pair.inHandle().corner());

                if (startVal == endVal) {
                    assertEquals(startVal, pair.outHandle().value(), 1e-9);
                    assertEquals(endVal, pair.inHandle().value(), 1e-9);
                }

                // Verify cubic Bezier x(t) is monotonically non-decreasing for t in [0, 1]
                double prevX = startFrame;
                for (int step = 1; step <= 100; step++) {
                    final double t = step / 100.0;
                    final double u = 1.0 - t;
                    final double x = (u * u * u * startFrame)
                            + (3.0 * u * u * t * pair.outHandle().frame())
                            + (3.0 * u * t * t * pair.inHandle().frame())
                            + (t * t * t * endFrame);
                    assertTrue(x >= prevX - 1e-6, preset + " time reversal at t=" + t);
                    prevX = x;
                }
            }

            // Invalid zero-length and inverted time intervals must be rejected
            assertThrows(IllegalArgumentException.class, () -> preset.mapHandles(10, 0.0, 10, 1.0));
            assertThrows(IllegalArgumentException.class, () -> preset.mapHandles(20, 0.0, 10, 1.0));
            assertThrows(IllegalArgumentException.class, () -> preset.mapHandles(0, Double.NaN, 10, 1.0));
            assertThrows(IllegalArgumentException.class, () -> preset.mapHandles(0, 0.0, 10, Double.POSITIVE_INFINITY));
        }
    }

    @Test
    void tidyHandlesClampsOutOfRangeFramesAndFillsDefaults() {
        final AnimationBezierHandle out = new AnimationBezierHandle(2.0f, 0.25, true);
        final AnimationBezierHandle in = new AnimationBezierHandle(55.0f, 0.75, false);
        final AnimationBezierHandlePair tidied = AnimationCurveTools.tidyHandles(10, 0.0, 30, 1.0, out, in);

        assertEquals(10.0f, tidied.outHandle().frame());
        assertEquals(0.25, tidied.outHandle().value(), 1e-9);
        assertTrue(tidied.outHandle().corner());

        assertEquals(30.0f, tidied.inHandle().frame());
        assertEquals(0.75, tidied.inHandle().value(), 1e-9);
        assertFalse(tidied.inHandle().corner());

        final AnimationBezierHandlePair defaults = AnimationCurveTools.tidyHandles(0, 0.0, 30, 3.0, null, null);
        assertEquals(10.0f, defaults.outHandle().frame(), 1e-4f);
        assertEquals(1.0, defaults.outHandle().value(), 1e-9);
        assertEquals(20.0f, defaults.inHandle().frame(), 1e-4f);
        assertEquals(2.0, defaults.inHandle().value(), 1e-9);

        assertThrows(
                IllegalArgumentException.class, () -> AnimationCurveTools.tidyHandles(15, 0.0, 15, 1.0, null, null));
    }

    @Test
    void sampleFrameStepMaterializesStepKeyframesAcrossCurveTypes() {
        final AnimationKeyframe linearStart =
                AnimationKeyframe.scalar(0, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty());
        final AnimationKeyframe linearEnd =
                AnimationKeyframe.scalar(10, 10.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty());

        final List<AnimationKeyframe> step3 = AnimationCurveTools.sampleFrameStep(linearStart, linearEnd, 3);
        assertEquals(4, step3.size());
        assertEquals(
                List.of(0, 3, 6, 9),
                step3.stream().map(AnimationKeyframe::frame).toList());
        for (final AnimationKeyframe kf : step3) {
            assertEquals(Optional.of(AnimationCurveType.STEP), kf.curveType());
            assertEquals((double) kf.frame(), kf.value().orElseThrow(), 1e-9);
        }

        // Bezier easing preset sampling
        final AnimationBezierHandlePair easeIn = AnimationEasingPreset.QUAD_IN.mapHandles(0, 0.0, 10, 10.0);
        final AnimationKeyframe bezierStart = AnimationKeyframe.scalar(
                0, 0.0, AnimationCurveType.BEZIER, Optional.empty(), Optional.of(easeIn.outHandle()));
        final AnimationKeyframe bezierEnd = AnimationKeyframe.scalar(
                10, 10.0, AnimationCurveType.BEZIER, Optional.of(easeIn.inHandle()), Optional.empty());
        final List<AnimationKeyframe> step2 = AnimationCurveTools.sampleFrameStep(bezierStart, bezierEnd, 2);
        assertEquals(
                List.of(0, 2, 4, 6, 8),
                step2.stream().map(AnimationKeyframe::frame).toList());
        assertEquals(0.0, step2.get(0).value().orElseThrow(), 1e-9);
        // QUAD_IN stays below linear diagonal at midpoint
        assertTrue(step2.get(2).value().orElseThrow() < 4.0);

        // STEP and INVERSE_STEP
        final List<AnimationKeyframe> held =
                AnimationCurveTools.sampleFrameStep(0, 2.0, 6, 8.0, AnimationCurveType.STEP, null, null, 2);
        assertTrue(held.stream().allMatch(k -> Math.abs(k.value().orElseThrow() - 2.0) < 1e-9));

        final List<AnimationKeyframe> invHeld =
                AnimationCurveTools.sampleFrameStep(0, 2.0, 6, 8.0, AnimationCurveType.INVERSE_STEP, null, null, 2);
        assertEquals(2.0, invHeld.get(0).value().orElseThrow(), 1e-9);
        assertEquals(8.0, invHeld.get(1).value().orElseThrow(), 1e-9);

        // Validation guards
        assertThrows(
                IllegalArgumentException.class, () -> AnimationCurveTools.sampleFrameStep(linearStart, linearEnd, 1));
        assertThrows(
                IllegalArgumentException.class, () -> AnimationCurveTools.sampleFrameStep(linearStart, linearEnd, 0));
        assertThrows(
                IllegalArgumentException.class, () -> AnimationCurveTools.sampleFrameStep(linearEnd, linearStart, 2));
    }

    @Test
    void intervalCapabilitiesMatchAttributeKindAndFlags() {
        final AnimationIntervalCapabilities floatOk =
                AnimationIntervalCapabilities.evaluate(AnimationAttributeKind.FLOAT, true, true, true);
        assertTrue(floatOk.supportsInterpolation());
        assertTrue(floatOk.supportsEasingPreset());
        assertTrue(floatOk.supportsFrameStep());
        assertTrue(floatOk.supportsHandleTools());
        assertTrue(floatOk.readOnlyReason().isEmpty());

        final AnimationIntervalCapabilities floatReadOnly =
                AnimationIntervalCapabilities.evaluate(AnimationAttributeKind.FLOAT, true, false, true);
        assertFalse(floatReadOnly.supportsInterpolation());
        assertFalse(floatReadOnly.supportsEasingPreset());
        assertFalse(floatReadOnly.supportsFrameStep());
        assertFalse(floatReadOnly.supportsHandleTools());
        assertTrue(floatReadOnly.readOnlyReason().isPresent());

        final AnimationIntervalCapabilities floatInactive =
                AnimationIntervalCapabilities.evaluate(AnimationAttributeKind.FLOAT, false, true, true);
        assertFalse(floatInactive.supportsInterpolation());
        assertTrue(floatInactive.readOnlyReason().isPresent());

        final AnimationIntervalCapabilities floatImmutable =
                AnimationIntervalCapabilities.evaluate(AnimationAttributeKind.FLOAT, true, true, false);
        assertFalse(floatImmutable.supportsInterpolation());
        assertTrue(floatImmutable.readOnlyReason().isPresent());

        for (final AnimationAttributeKind nonFloat :
                List.of(AnimationAttributeKind.INTEGER, AnimationAttributeKind.POINT, AnimationAttributeKind.OTHER)) {
            final AnimationIntervalCapabilities caps =
                    AnimationIntervalCapabilities.evaluate(nonFloat, true, true, true);
            assertFalse(caps.supportsInterpolation(), nonFloat.name());
            assertFalse(caps.supportsEasingPreset(), nonFloat.name());
            assertFalse(caps.supportsFrameStep(), nonFloat.name());
            assertFalse(caps.supportsHandleTools(), nonFloat.name());
            assertTrue(caps.readOnlyReason().isPresent(), nonFloat.name());
        }

        final AnimationIntervalCapabilities invalidRange =
                AnimationIntervalCapabilities.evaluateInterval(AnimationAttributeKind.FLOAT, true, true, true, 10, 10);
        assertFalse(invalidRange.supportsEasingPreset());
        assertTrue(invalidRange.readOnlyReason().isPresent());
    }

    @Test
    void sceneApplyKeyframeBatchValidatesContractBoundsBeforeUnsupported() {
        final AnimationScene scene = stubScene();
        assertThrows(NullPointerException.class, () -> scene.applyKeyframeBatch(null));

        final List<AnimationKeyframeBatchOperation> withNull = new ArrayList<>();
        withNull.add(null);
        assertThrows(NullPointerException.class, () -> scene.applyKeyframeBatch(withNull));

        final List<AnimationKeyframeBatchOperation> tooMany = new ArrayList<>();
        for (int i = 0; i < AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS + 1; i++) {
            tooMany.add(new AnimationKeyframeBatchOperation.RemoveKeyframe("attr-1", i));
        }
        assertThrows(IllegalArgumentException.class, () -> scene.applyKeyframeBatch(tooMany));

        assertThrows(
                UnsupportedOperationException.class,
                () -> scene.applyKeyframeBatch(List.of(new AnimationKeyframeBatchOperation.SetScalar(
                        "attr-1", 0, 1.0, Optional.of(AnimationCurveType.LINEAR)))));
    }

    @Test
    void closeLoopValuesAndPointsSupportAllAnchors() {
        assertEquals(
                10.0, AnimationCurveTools.closeScalarValue(10.0, 20.0, AnimationCurveTools.LoopAnchor.MATCH_START));
        assertEquals(20.0, AnimationCurveTools.closeScalarValue(10.0, 20.0, AnimationCurveTools.LoopAnchor.MATCH_END));
        assertEquals(15.0, AnimationCurveTools.closeScalarValue(10.0, 20.0, AnimationCurveTools.LoopAnchor.AVERAGE));

        final Point2 a = new Point2(2.0f, -4.0f);
        final Point2 b = new Point2(8.0f, 6.0f);
        assertEquals(a, AnimationCurveTools.closePointLoop(a, b, AnimationCurveTools.LoopAnchor.MATCH_START));
        assertEquals(b, AnimationCurveTools.closePointLoop(a, b, AnimationCurveTools.LoopAnchor.MATCH_END));
        assertEquals(
                new Point2(5.0f, 1.0f),
                AnimationCurveTools.closePointLoop(a, b, AnimationCurveTools.LoopAnchor.AVERAGE));
    }

    @Test
    void closeScalarLoopAlignsBezierTangentsAndClearsSeamContinuityDiagnostics() {
        final List<AnimationKeyframe> unclosed = List.of(
                AnimationKeyframe.scalar(
                        0,
                        0.0,
                        AnimationCurveType.BEZIER,
                        Optional.empty(),
                        Optional.of(new AnimationBezierHandle(10.0f, 12.0f, false))),
                AnimationKeyframe.scalar(
                        30,
                        15.0,
                        AnimationCurveType.BEZIER,
                        Optional.of(new AnimationBezierHandle(20.0f, 15.0f, false)),
                        Optional.of(new AnimationBezierHandle(40.0f, 15.0f, false))),
                AnimationKeyframe.scalar(
                        60,
                        4.0,
                        AnimationCurveType.BEZIER,
                        Optional.of(new AnimationBezierHandle(50.0f, -2.0f, false)),
                        Optional.empty()));

        final AnimationCurveTools.LoopSeamContinuity before =
                AnimationCurveTools.assessLoopSeamContinuity(unclosed, 0, 60);
        assertFalse(before.valueContinuous());
        assertEquals(4.0, before.valueDiscontinuity(), 1e-6);
        assertFalse(before.tangentContinuous());
        assertTrue(before.tangentDiscontinuity().isPresent());

        final AnimationCurveTools.ScalarLoopClosure closure =
                AnimationCurveTools.closeScalarLoop(unclosed, 0, 60, AnimationCurveTools.LoopAnchor.AVERAGE, true);
        assertEquals(2.0, closure.closedValue(), 1e-6);
        assertTrue(closure.startOutHandle().isPresent());
        assertTrue(closure.endInHandle().isPresent());
        final AnimationBezierHandle startOut = closure.startOutHandle().orElseThrow();
        final AnimationBezierHandle endIn = closure.endInHandle().orElseThrow();
        assertTrue(startOut.frame() >= 0.0f && startOut.frame() <= 30.0f);
        assertTrue(endIn.frame() >= 30.0f && endIn.frame() <= 60.0f);

        final List<AnimationKeyframe> closed = List.of(
                AnimationKeyframe.scalar(
                        0, closure.closedValue(), AnimationCurveType.BEZIER, Optional.empty(), Optional.of(startOut)),
                unclosed.get(1),
                AnimationKeyframe.scalar(
                        60, closure.closedValue(), AnimationCurveType.BEZIER, Optional.of(endIn), Optional.empty()));
        final AnimationCurveTools.LoopSeamContinuity after =
                AnimationCurveTools.assessLoopSeamContinuity(closed, 0, 60);
        assertTrue(after.valueContinuous(), "Expected value continuity after closeScalarLoop");
        assertTrue(after.tangentContinuous(), "Expected C1 tangent continuity after closeScalarLoop");
        assertEquals(0.0, after.valueDiscontinuity(), 1e-6);
        assertTrue(after.tangentDiscontinuity().orElse(1.0) <= 1e-6);
    }

    @Test
    void closeScalarLoopWithAlignTangentsFalseClosesValueOnly() {
        final List<AnimationKeyframe> keys =
                List.of(AnimationKeyframe.scalar(0, 0.0), AnimationKeyframe.scalar(30, 10.0));
        final AnimationCurveTools.ScalarLoopClosure closure =
                AnimationCurveTools.closeScalarLoop(keys, 0, 30, AnimationCurveTools.LoopAnchor.MATCH_START, false);
        assertEquals(0.0, closure.closedValue(), 1e-6);
        assertTrue(closure.startOutHandle().isEmpty());
        assertTrue(closure.endInHandle().isEmpty());
    }

    @Test
    void closeScalarLoopHandlesStepLinearSmoothAndOvershootingHandles() {
        // STEP curve: closes value without synthesizing Bezier handles
        final List<AnimationKeyframe> stepKeys = List.of(
                AnimationKeyframe.scalar(0, 1.0, AnimationCurveType.STEP, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(30, 5.0, AnimationCurveType.STEP, Optional.empty(), Optional.empty()));
        final AnimationCurveTools.ScalarLoopClosure stepClosure =
                AnimationCurveTools.closeScalarLoop(stepKeys, 0, 30, AnimationCurveTools.LoopAnchor.MATCH_END, true);
        assertEquals(5.0, stepClosure.closedValue(), 1e-6);
        assertFalse(stepClosure.tangentAligned());
        assertTrue(stepClosure.startOutHandle().isEmpty());
        assertTrue(stepClosure.endInHandle().isEmpty());

        // LINEAR curve: closes value without synthesizing Bezier handles
        final List<AnimationKeyframe> linearKeys = List.of(
                AnimationKeyframe.scalar(0, 0.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(15, 10.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(30, 2.0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()));
        final AnimationCurveTools.ScalarLoopClosure linearClosure =
                AnimationCurveTools.closeScalarLoop(linearKeys, 0, 30, AnimationCurveTools.LoopAnchor.AVERAGE, true);
        assertEquals(1.0, linearClosure.closedValue(), 1e-6);
        assertFalse(linearClosure.tangentAligned());

        // SMOOTH curve: wraps C1 tangents across the seam using default 1/3 span handles
        final List<AnimationKeyframe> smoothKeys = List.of(
                AnimationKeyframe.scalar(0, 0.0, AnimationCurveType.SMOOTH, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(20, 12.0, AnimationCurveType.SMOOTH, Optional.empty(), Optional.empty()),
                AnimationKeyframe.scalar(40, 4.0, AnimationCurveType.SMOOTH, Optional.empty(), Optional.empty()));
        final AnimationCurveTools.ScalarLoopClosure smoothClosure =
                AnimationCurveTools.closeScalarLoop(smoothKeys, 0, 40, AnimationCurveTools.LoopAnchor.AVERAGE, true);
        assertEquals(2.0, smoothClosure.closedValue(), 1e-6);
        assertTrue(smoothClosure.tangentAligned());
        assertTrue(smoothClosure.startOutHandle().isPresent());
        assertTrue(smoothClosure.endInHandle().isPresent());

        // Overshooting Bezier handles are clamped monotonically within their adjacent spans via tidyHandles
        final List<AnimationKeyframe> overshootKeys = List.of(
                AnimationKeyframe.scalar(
                        0,
                        0.0,
                        AnimationCurveType.BEZIER,
                        Optional.empty(),
                        Optional.of(new AnimationBezierHandle(25.0f, 30.0f, false))),
                AnimationKeyframe.scalar(
                        10,
                        10.0,
                        AnimationCurveType.BEZIER,
                        Optional.of(new AnimationBezierHandle(5.0f, 10.0f, false)),
                        Optional.of(new AnimationBezierHandle(15.0f, 10.0f, false))),
                AnimationKeyframe.scalar(
                        20,
                        2.0,
                        AnimationCurveType.BEZIER,
                        Optional.of(new AnimationBezierHandle(-5.0f, -15.0f, false)),
                        Optional.empty()));
        final AnimationCurveTools.ScalarLoopClosure clamped =
                AnimationCurveTools.closeScalarLoop(overshootKeys, 0, 20, AnimationCurveTools.LoopAnchor.AVERAGE, true);
        assertTrue(clamped.tangentAligned());
        final AnimationBezierHandle startOut = clamped.startOutHandle().orElseThrow();
        final AnimationBezierHandle endIn = clamped.endInHandle().orElseThrow();
        assertTrue(startOut.frame() >= 0.0f && startOut.frame() <= 10.0f, "startOut must stay in [0, 10]");
        assertTrue(endIn.frame() >= 10.0f && endIn.frame() <= 20.0f, "endIn must stay in [10, 20]");
    }

    private static AnimationScene stubScene() {
        return new AnimationScene() {
            @Override
            public String name() {
                return "Scene1";
            }

            @Override
            public String guid() {
                return "scene-1";
            }

            @Override
            public Optional<String> tag() {
                return Optional.empty();
            }

            @Override
            public Map<Integer, String> markers() {
                return Map.of();
            }

            @Override
            public int startFrame() {
                return 0;
            }

            @Override
            public int durationFrames() {
                return 60;
            }

            @Override
            public double framesPerSecond() {
                return 30.0;
            }

            @Override
            public int width() {
                return 1920;
            }

            @Override
            public int height() {
                return 1080;
            }

            @Override
            public boolean loopMotion() {
                return false;
            }

            @Override
            public int workspaceStartFrame() {
                return 0;
            }

            @Override
            public int workspaceEndFrame() {
                return 60;
            }

            @Override
            public List<AnimationTrack> tracks() {
                return List.of();
            }
        };
    }
}
