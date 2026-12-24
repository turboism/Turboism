package dev.turboism.adapter.cubism.optimization.baking;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

final class AnimationBakingBridgeTest {

    @BeforeEach
    void setUp() {
        System.clearProperty(AnimationBakingBridge.ENABLE_PROPERTY);
        System.clearProperty(AnimationBakingBridge.VALIDATION_PROPERTY);
        AnimationBakingBridge.resetForTesting();
        AnimationBakingBridge.publish(true);
    }

    @AfterEach
    void tearDown() {
        System.clearProperty(AnimationBakingBridge.ENABLE_PROPERTY);
        System.clearProperty(AnimationBakingBridge.VALIDATION_PROPERTY);
        AnimationBakingBridge.unpublish();
        AnimationBakingBridge.resetForTesting();
    }

    @Test
    void runtimeEnableToggleAndValidationOverrideIsolatePackage() {
        assertTrue(AnimationBakingBridge.isEnabled());

        AnimationBakingBridge.setEnabled(false);
        assertFalse(AnimationBakingBridge.isEnabled());

        // Validation override takes precedence over runtime toggle and enable property.
        System.setProperty(AnimationBakingBridge.ENABLE_PROPERTY, "false");
        System.setProperty(AnimationBakingBridge.VALIDATION_PROPERTY, "true");
        assertTrue(AnimationBakingBridge.isEnabled());

        System.setProperty(AnimationBakingBridge.VALIDATION_PROPERTY, "false");
        System.setProperty(AnimationBakingBridge.ENABLE_PROPERTY, "true");
        assertFalse(AnimationBakingBridge.isEnabled());
    }

    @Test
    void reentrantSessionsSuppressRepaintsAndFlushOnceOnOutermostExit() {
        final List<Object> flushed = new ArrayList<>();
        AnimationBakingBridge.setPostBakeFlushHandler(flushed::add);

        final Object timeline = new Object();
        final Object graphEditor = new Object();
        final Object viewport = new Object();

        assertFalse(AnimationBakingBridge.shouldSuppressRepaint(timeline));

        final AnimationBakingBridge.SessionToken outer =
                AnimationBakingBridge.enterBakeSession("physics", AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        final AnimationBakingBridge.SessionToken inner =
                AnimationBakingBridge.enterBakeSession("scene", AnimationBakingBridge.BakeKind.SCENE_BAKE);

        assertEquals(2, AnimationBakingBridge.activeSessionDepth());
        assertTrue(AnimationBakingBridge.shouldSuppressRepaint(timeline));
        assertTrue(AnimationBakingBridge.shouldSuppressRepaint(timeline));
        assertTrue(AnimationBakingBridge.shouldSuppressRepaint(graphEditor));
        assertTrue(AnimationBakingBridge.shouldSuppressRepaint(viewport));
        assertTrue(flushed.isEmpty());

        AnimationBakingBridge.exitBakeSession(inner);
        assertEquals(1, AnimationBakingBridge.activeSessionDepth());
        assertTrue(flushed.isEmpty(), "Must not flush until outermost bake session exits");

        // Double-closing inner token must be idempotent.
        AnimationBakingBridge.exitBakeSession(inner);
        assertEquals(1, AnimationBakingBridge.activeSessionDepth());

        AnimationBakingBridge.exitBakeSession(outer);
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(3, flushed.size(), "Each suppressed component should be flushed exactly once");
        assertEquals(3L, AnimationBakingBridge.snapshot().get("repaintsFlushed"));
        assertEquals(0L, AnimationBakingBridge.snapshot().get("bridgeFailures"));
        assertFalse(AnimationBakingBridge.shouldSuppressRepaint(timeline));
    }

    @Test
    void unresolvedFlushTargetRecordsBridgeFailureWithoutIncrementingRepaintsFlushed() {
        final class ListenerWithoutRepaint {}

        final AnimationBakingBridge.SessionToken first =
                AnimationBakingBridge.enterBakeSession("first", AnimationBakingBridge.BakeKind.SCENE_BAKE);
        assertTrue(AnimationBakingBridge.shouldSuppressRepaint(new ListenerWithoutRepaint()));
        AnimationBakingBridge.exitBakeSession(first);

        assertEquals(0L, AnimationBakingBridge.snapshot().get("repaintsFlushed"));
        assertEquals(1L, AnimationBakingBridge.snapshot().get("bridgeFailures"));

        // Repeated flush for the same class hits the cached missing-method sentinel and still records a bridge failure.
        final AnimationBakingBridge.SessionToken second =
                AnimationBakingBridge.enterBakeSession("second", AnimationBakingBridge.BakeKind.SCENE_BAKE);
        assertTrue(AnimationBakingBridge.shouldSuppressRepaint(new ListenerWithoutRepaint()));
        AnimationBakingBridge.exitBakeSession(second);

        assertEquals(0L, AnimationBakingBridge.snapshot().get("repaintsFlushed"));
        assertEquals(2L, AnimationBakingBridge.snapshot().get("bridgeFailures"));
    }

    @Test
    void dirtyParameterPropagationUsesExactIeee754BitsAndFallsBackOnStructuralOrFormAnimationChange() {
        final Object model = new Object();
        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(model, AnimationBakingBridge.BakeKind.SCENE_BAKE);
        try {
            // Frame 0: first frame always requires full evaluation.
            final double[] frame0 = {0.0d, 1.5d, -0.0d, Double.NaN};
            assertNull(AnimationBakingBridge.computeDirtyParameters(model, frame0, 1L, false));

            // Frame 1: exact same bit patterns -> empty dirty array.
            final double[] frame1 = {0.0d, 1.5d, -0.0d, Double.NaN};
            assertArrayEquals(new int[0], AnimationBakingBridge.computeDirtyParameters(model, frame1, 1L, false));

            // Frame 2: +0.0 vs -0.0 bit change at index 2 and value change at index 1.
            final double[] frame2 = {0.0d, 1.75d, +0.0d, Double.NaN};
            assertArrayEquals(new int[] {1, 2}, AnimationBakingBridge.computeDirtyParameters(model, frame2, 1L, false));

            // Frame 3: form animation active -> forces full evaluation (null).
            assertNull(AnimationBakingBridge.computeDirtyParameters(model, frame2, 1L, true));

            // Frame 4: structural version bump -> forces full evaluation (null).
            assertNull(AnimationBakingBridge.computeDirtyParameters(model, frame2, 2L, false));

            // Frame 5: back to incremental dirty tracking after structural update recorded.
            assertArrayEquals(new int[0], AnimationBakingBridge.computeDirtyParameters(model, frame2, 2L, false));

            // Explicit structural invalidation forces full evaluation on next frame.
            AnimationBakingBridge.invalidateStructuralState(model);
            assertNull(AnimationBakingBridge.computeDirtyParameters(model, frame2, 2L, false));
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }
    }

    @Test
    void bakeScopedLookupCacheEliminatesRepeatedLinearScansAndClearsOnExit() {
        final Object scope = new Object();
        final Object trackObj = new Object();
        final Object curveObj = new Object();
        final AtomicInteger trackScans = new AtomicInteger(0);
        final AtomicInteger curveScans = new AtomicInteger(0);

        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(scope, AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        try {
            for (int frame = 0; frame < 50; frame++) {
                final Object resolvedTrack =
                        AnimationBakingBridge.resolveParameterTrack(scope, "ParamHairFront", () -> {
                            trackScans.incrementAndGet();
                            return trackObj;
                        });
                final Object resolvedCurve = AnimationBakingBridge.resolveCurveBuilder(scope, resolvedTrack, () -> {
                    curveScans.incrementAndGet();
                    return curveObj;
                });
                assertSame(trackObj, resolvedTrack);
                assertSame(curveObj, resolvedCurve);
            }
            assertEquals(1, trackScans.get(), "Parameter-to-track linear scan should execute only once per bake run");
            assertEquals(1, curveScans.get(), "Curve-builder lookup should execute only once per bake run");
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }

        // After session exit, cache is cleared and outside-bake lookups invoke the stock resolver directly.
        AnimationBakingBridge.resolveParameterTrack(scope, "ParamHairFront", () -> {
            trackScans.incrementAndGet();
            return trackObj;
        });
        assertEquals(2, trackScans.get());
    }

    @Test
    void disabledSessionTokenDoesNotAlterDepthCountersOrActiveState() {
        AnimationBakingBridge.setEnabled(false);

        final AnimationBakingBridge.SessionToken disabled =
                AnimationBakingBridge.enterBakeSession("disabled", AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0L, AnimationBakingBridge.snapshot().get("sessionsEntered"));
        assertEquals(0L, AnimationBakingBridge.snapshot().get("sessionsExited"));

        AnimationBakingBridge.exitBakeSession(disabled);
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        assertEquals(0L, AnimationBakingBridge.snapshot().get("sessionsEntered"));
        assertEquals(0L, AnimationBakingBridge.snapshot().get("sessionsExited"));
        assertEquals(0L, AnimationBakingBridge.snapshot().get("repaintsFlushed"));
    }

    @Test
    void disabledSessionTokenNestedInsideActiveSessionLeavesActiveDepthAndCachesIntact() {
        final List<Object> flushed = new ArrayList<>();
        AnimationBakingBridge.setPostBakeFlushHandler(flushed::add);
        final Object component = new Object();
        final Object scope = new Object();
        final Object trackObj = new Object();
        final AtomicInteger scans = new AtomicInteger(0);

        final AnimationBakingBridge.SessionToken active =
                AnimationBakingBridge.enterBakeSession("active", AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        try {
            assertEquals(1, AnimationBakingBridge.activeSessionDepth());
            assertTrue(AnimationBakingBridge.shouldSuppressRepaint(component));
            assertSame(trackObj, AnimationBakingBridge.resolveParameterTrack(scope, "ParamA", () -> {
                scans.incrementAndGet();
                return trackObj;
            }));

            // Disable while an active session is open, enter and exit a disabled session token.
            AnimationBakingBridge.setEnabled(false);
            final AnimationBakingBridge.SessionToken disabled = AnimationBakingBridge.enterBakeSession(
                    "disabled-inner", AnimationBakingBridge.BakeKind.MOTION_SYNC);
            AnimationBakingBridge.exitBakeSession(disabled);

            // Active session depth, exit counter, suppressed components, and lookup cache must be untouched.
            assertEquals(1, AnimationBakingBridge.activeSessionDepth());
            assertEquals(1L, AnimationBakingBridge.snapshot().get("sessionsEntered"));
            assertEquals(0L, AnimationBakingBridge.snapshot().get("sessionsExited"));
            assertTrue(flushed.isEmpty(), "Disabled token exit must not flush active session components");

            // Re-enable and verify active lookup cache was not cleared by the disabled token exit.
            AnimationBakingBridge.setEnabled(true);
            assertSame(trackObj, AnimationBakingBridge.resolveParameterTrack(scope, "ParamA", () -> {
                scans.incrementAndGet();
                return trackObj;
            }));
            assertEquals(1, scans.get(), "Disabled token exit must not clear active lookup cache");
        } finally {
            AnimationBakingBridge.exitBakeSession(active);
        }

        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        assertEquals(1L, AnimationBakingBridge.snapshot().get("sessionsEntered"));
        assertEquals(1L, AnimationBakingBridge.snapshot().get("sessionsExited"));
        assertEquals(1, flushed.size());
    }

    @Test
    void publishAndUnpublishManageAllDirtyParameterAndLookupCacheSlots() throws Throwable {
        final List<String> expectedSlots = List.of(
                AnimationBakingBridge.SLOT_ENTER_SESSION,
                AnimationBakingBridge.SLOT_EXIT_SESSION,
                AnimationBakingBridge.SLOT_SUPPRESS_REPAINT,
                AnimationBakingBridge.SLOT_INVALIDATE_STRUCTURE,
                AnimationBakingBridge.SLOT_IS_BAKING_ACTIVE,
                AnimationBakingBridge.SLOT_COMPUTE_DIRTY_PARAMETERS,
                AnimationBakingBridge.SLOT_COMPUTE_DIRTY_FLOAT_PARAMETERS,
                AnimationBakingBridge.SLOT_RESOLVE_PARAMETER_TRACK,
                AnimationBakingBridge.SLOT_RESOLVE_CURVE_BUILDER,
                AnimationBakingBridge.SLOT_LOOKUP_PARAMETER_TRACK,
                AnimationBakingBridge.SLOT_CACHE_PARAMETER_TRACK,
                AnimationBakingBridge.SLOT_LOOKUP_CURVE_BUILDER,
                AnimationBakingBridge.SLOT_CACHE_CURVE_BUILDER);
        for (final String slot : expectedSlots) {
            assertTrue(System.getProperties().containsKey(slot), "Expected published slot: " + slot);
        }

        final var isActive = (java.util.function.BooleanSupplier)
                System.getProperties().get(AnimationBakingBridge.SLOT_IS_BAKING_ACTIVE);
        final var dirtyDoubleMh = (java.lang.invoke.MethodHandle)
                System.getProperties().get(AnimationBakingBridge.SLOT_COMPUTE_DIRTY_PARAMETERS);
        final var dirtyFloatMh = (java.lang.invoke.MethodHandle)
                System.getProperties().get(AnimationBakingBridge.SLOT_COMPUTE_DIRTY_FLOAT_PARAMETERS);
        final var resolveTrackMh = (java.lang.invoke.MethodHandle)
                System.getProperties().get(AnimationBakingBridge.SLOT_RESOLVE_PARAMETER_TRACK);
        final var resolveCurveMh = (java.lang.invoke.MethodHandle)
                System.getProperties().get(AnimationBakingBridge.SLOT_RESOLVE_CURVE_BUILDER);
        final var lookupTrackMh = (java.lang.invoke.MethodHandle)
                System.getProperties().get(AnimationBakingBridge.SLOT_LOOKUP_PARAMETER_TRACK);
        final var cacheTrackMh = (java.lang.invoke.MethodHandle)
                System.getProperties().get(AnimationBakingBridge.SLOT_CACHE_PARAMETER_TRACK);
        final var lookupCurveMh = (java.lang.invoke.MethodHandle)
                System.getProperties().get(AnimationBakingBridge.SLOT_LOOKUP_CURVE_BUILDER);
        final var cacheCurveMh = (java.lang.invoke.MethodHandle)
                System.getProperties().get(AnimationBakingBridge.SLOT_CACHE_CURVE_BUILDER);

        assertFalse(isActive.getAsBoolean());
        final Object model = new Object();
        final Object sentinel = new Object();
        final Object trackObj = new Object();
        final Object curveObj = new Object();
        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(model, AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        try {
            assertTrue(isActive.getAsBoolean());
            assertNull((int[]) dirtyDoubleMh.invokeExact(model, new double[] {1.0d, -0.0d}, 1L, false));
            assertArrayEquals(
                    new int[] {1}, (int[]) dirtyDoubleMh.invokeExact(model, new double[] {1.0d, +0.0d}, 1L, false));

            final Object floatModel = new Object();
            assertNull((int[]) dirtyFloatMh.invokeExact(floatModel, new float[] {1.0f, -0.0f}, 1L, false));
            assertArrayEquals(
                    new int[] {1}, (int[]) dirtyFloatMh.invokeExact(floatModel, new float[] {1.0f, +0.0f}, 1L, false));

            // Supplier-based resolve slots
            final AtomicInteger scans = new AtomicInteger(0);
            final java.util.function.Supplier<Object> trackSupplier = () -> {
                scans.incrementAndGet();
                return trackObj;
            };
            assertSame(trackObj, (Object) resolveTrackMh.invokeExact(model, (Object) "ParamA", trackSupplier));
            assertSame(trackObj, (Object) resolveTrackMh.invokeExact(model, (Object) "ParamA", trackSupplier));
            assertEquals(1, scans.get());

            final java.util.function.Supplier<Object> curveSupplier = () -> {
                scans.incrementAndGet();
                return curveObj;
            };
            assertSame(curveObj, (Object) resolveCurveMh.invokeExact(model, trackObj, curveSupplier));
            assertSame(curveObj, (Object) resolveCurveMh.invokeExact(model, trackObj, curveSupplier));
            assertEquals(2, scans.get());

            // Zero-allocation lookup/cache slots (including caching null values accurately)
            assertSame(sentinel, (Object) lookupTrackMh.invokeExact(model, (Object) "Missing", sentinel));
            cacheTrackMh.invokeExact(model, (Object) "Missing", (Object) null);
            assertNull((Object) lookupTrackMh.invokeExact(model, (Object) "Missing", sentinel));

            assertSame(sentinel, (Object) lookupCurveMh.invokeExact(model, (Object) "CurveKey", sentinel));
            cacheCurveMh.invokeExact(model, (Object) "CurveKey", curveObj);
            assertSame(curveObj, (Object) lookupCurveMh.invokeExact(model, (Object) "CurveKey", sentinel));
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }

        AnimationBakingBridge.unpublish();
        for (final String slot : expectedSlots) {
            assertFalse(System.getProperties().containsKey(slot), "Expected unpublished slot removed: " + slot);
        }
    }
}
