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
