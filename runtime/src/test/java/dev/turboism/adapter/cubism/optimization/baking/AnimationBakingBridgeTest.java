package dev.turboism.adapter.cubism.optimization.baking;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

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

    @Test
    void hotPathMethodsDoNotReadSystemPropertiesDuringActiveSession() {
        final Properties original = System.getProperties();
        final AtomicLong propertyReads = new AtomicLong(0L);
        final Properties counting = new Properties(original) {
            @Override
            public String getProperty(final String key) {
                if (AnimationBakingBridge.ENABLE_PROPERTY.equals(key)
                        || AnimationBakingBridge.VALIDATION_PROPERTY.equals(key)) {
                    propertyReads.incrementAndGet();
                }
                return original.getProperty(key);
            }

            @Override
            public String getProperty(final String key, final String defaultValue) {
                if (AnimationBakingBridge.ENABLE_PROPERTY.equals(key)
                        || AnimationBakingBridge.VALIDATION_PROPERTY.equals(key)) {
                    propertyReads.incrementAndGet();
                }
                return original.getProperty(key, defaultValue);
            }
        };
        for (final String name : original.stringPropertyNames()) {
            counting.setProperty(name, original.getProperty(name));
        }
        for (final Map.Entry<Object, Object> entry : original.entrySet()) {
            counting.put(entry.getKey(), entry.getValue());
        }

        final Object scope = new Object();
        final Object trackObj = new Object();
        final Object curveObj = new Object();
        final Object component = new Object();
        final Object doubleModel = new Object();
        final Object floatModel = new Object();
        final Object missSentinel = new Object();

        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(scope, AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        try {
            System.setProperties(counting);
            propertyReads.set(0L);

            assertTrue(AnimationBakingBridge.isBakingActive());

            assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scope, "ParamA", missSentinel));
            AnimationBakingBridge.cacheParameterTrack(scope, "ParamA", trackObj);
            assertSame(trackObj, AnimationBakingBridge.lookupParameterTrack(scope, "ParamA", missSentinel));
            AnimationBakingBridge.cacheParameterTrack(scope, "ParamNull", null);
            assertNull(AnimationBakingBridge.lookupParameterTrack(scope, "ParamNull", missSentinel));

            assertSame(missSentinel, AnimationBakingBridge.lookupCurveBuilder(scope, trackObj, missSentinel));
            AnimationBakingBridge.cacheCurveBuilder(scope, trackObj, curveObj);
            assertSame(curveObj, AnimationBakingBridge.lookupCurveBuilder(scope, trackObj, missSentinel));
            AnimationBakingBridge.cacheCurveBuilder(scope, "CurveNull", null);
            assertNull(AnimationBakingBridge.lookupCurveBuilder(scope, "CurveNull", missSentinel));

            assertSame(trackObj, AnimationBakingBridge.resolveParameterTrack(scope, "ParamA", () -> {
                throw new AssertionError("Expected cache hit");
            }));
            assertSame(curveObj, AnimationBakingBridge.resolveCurveBuilder(scope, trackObj, () -> {
                throw new AssertionError("Expected cache hit");
            }));

            assertTrue(AnimationBakingBridge.shouldSuppressRepaint(component));
            assertNull(AnimationBakingBridge.computeDirtyParameters(doubleModel, new double[] {1.0d, 2.0d}, 1L, false));
            assertArrayEquals(
                    new int[] {1},
                    AnimationBakingBridge.computeDirtyParameters(doubleModel, new double[] {1.0d, 3.0d}, 1L, false));
            assertNull(
                    AnimationBakingBridge.computeDirtyFloatParameters(floatModel, new float[] {1.0f, 2.0f}, 1L, false));
            assertArrayEquals(
                    new int[] {0},
                    AnimationBakingBridge.computeDirtyFloatParameters(floatModel, new float[] {4.0f, 2.0f}, 1L, false));

            assertEquals(
                    0L,
                    propertyReads.get(),
                    "Hot-path methods must not invoke System.getProperty during an active bake session");
        } finally {
            System.setProperties(original);
            AnimationBakingBridge.exitBakeSession(token);
        }
    }

    @Test
    void dynamicSetEnabledAndRefreshFlagsUpdateActiveSessionImmediately() {
        final Object scope = new Object();
        final Object trackObj = new Object();
        final Object missSentinel = new Object();
        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(scope, AnimationBakingBridge.BakeKind.SCENE_BAKE);
        try {
            AnimationBakingBridge.cacheParameterTrack(scope, "ParamX", trackObj);
            assertTrue(AnimationBakingBridge.isBakingActive());
            assertSame(trackObj, AnimationBakingBridge.lookupParameterTrack(scope, "ParamX", missSentinel));

            // Dynamic programmatic disable takes effect immediately on the hot path.
            AnimationBakingBridge.setEnabled(false);
            assertFalse(AnimationBakingBridge.isBakingActive());
            assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scope, "ParamX", missSentinel));
            assertFalse(AnimationBakingBridge.shouldSuppressRepaint(new Object()));

            // Dynamic programmatic re-enable restores active session and cached entries.
            AnimationBakingBridge.setEnabled(true);
            assertTrue(AnimationBakingBridge.isBakingActive());
            assertSame(trackObj, AnimationBakingBridge.lookupParameterTrack(scope, "ParamX", missSentinel));

            // Dynamic system property override takes effect via explicit refreshFlags() without hot-path polling.
            System.setProperty(AnimationBakingBridge.ENABLE_PROPERTY, "false");
            assertFalse(AnimationBakingBridge.isEnabled());
            assertTrue(AnimationBakingBridge.isBakingActive());
            AnimationBakingBridge.refreshFlags();
            assertFalse(AnimationBakingBridge.isBakingActive());

            // VALIDATION_PROPERTY overrides ENABLE_PROPERTY when refreshed.
            System.setProperty(AnimationBakingBridge.VALIDATION_PROPERTY, "true");
            assertTrue(AnimationBakingBridge.isEnabled());
            AnimationBakingBridge.refreshFlags();
            assertTrue(AnimationBakingBridge.isBakingActive());
            assertSame(trackObj, AnimationBakingBridge.lookupParameterTrack(scope, "ParamX", missSentinel));
        } finally {
            System.clearProperty(AnimationBakingBridge.ENABLE_PROPERTY);
            System.clearProperty(AnimationBakingBridge.VALIDATION_PROPERTY);
            AnimationBakingBridge.refreshFlags();
            AnimationBakingBridge.exitBakeSession(token);
        }
    }

    @Test
    void nullValuesAreCachedDistinctlyAndScopedInvalidationIsolatesModels() {
        final Object scopeA = new Object();
        final Object scopeB = new Object();
        final Object trackB = new Object();
        final Object missSentinel = new Object();
        final AtomicInteger nullTrackScans = new AtomicInteger(0);
        final AtomicInteger nullCurveScans = new AtomicInteger(0);

        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(scopeA, AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        try {
            // Null results in resolveParameterTrack and resolveCurveBuilder are cached via sentinel.
            assertNull(AnimationBakingBridge.resolveParameterTrack(scopeA, "MissingTrack", () -> {
                nullTrackScans.incrementAndGet();
                return null;
            }));
            assertNull(AnimationBakingBridge.resolveParameterTrack(scopeA, "MissingTrack", () -> {
                nullTrackScans.incrementAndGet();
                return "unexpected";
            }));
            assertEquals(1, nullTrackScans.get());
            assertNull(AnimationBakingBridge.lookupParameterTrack(scopeA, "MissingTrack", missSentinel));

            assertNull(AnimationBakingBridge.resolveCurveBuilder(scopeA, "MissingCurve", () -> {
                nullCurveScans.incrementAndGet();
                return null;
            }));
            assertNull(AnimationBakingBridge.resolveCurveBuilder(scopeA, "MissingCurve", () -> {
                nullCurveScans.incrementAndGet();
                return "unexpected";
            }));
            assertEquals(1, nullCurveScans.get());
            assertNull(AnimationBakingBridge.lookupCurveBuilder(scopeA, "MissingCurve", missSentinel));

            // Populate scopeB as well, then invalidate only scopeA.
            AnimationBakingBridge.cacheParameterTrack(scopeB, "ParamB", trackB);
            assertNull(AnimationBakingBridge.computeDirtyParameters(scopeA, new double[] {1.0d}, 1L, false));
            assertNull(AnimationBakingBridge.computeDirtyParameters(scopeB, new double[] {2.0d}, 1L, false));

            AnimationBakingBridge.invalidateStructuralState(scopeA);

            assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scopeA, "MissingTrack", missSentinel));
            assertSame(missSentinel, AnimationBakingBridge.lookupCurveBuilder(scopeA, "MissingCurve", missSentinel));
            assertNull(AnimationBakingBridge.computeDirtyParameters(scopeA, new double[] {1.0d}, 1L, false));

            // scopeB must remain intact.
            assertSame(trackB, AnimationBakingBridge.lookupParameterTrack(scopeB, "ParamB", missSentinel));
            assertArrayEquals(
                    new int[0], AnimationBakingBridge.computeDirtyParameters(scopeB, new double[] {2.0d}, 1L, false));

            // Form-animation mutation with null key invalidates all tracked scopes.
            AnimationBakingBridge.invalidateForFormAnimationMutation(null);
            assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scopeB, "ParamB", missSentinel));
            assertNull(AnimationBakingBridge.computeDirtyParameters(scopeB, new double[] {2.0d}, 1L, false));
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }
    }

    @Test
    void concurrentMultiThreadedBakeWorkloadMaintainsExactAccountingAndSingleFlush() throws Exception {
        final int threads = 8;
        final int iterations = 2_000;
        final int paramCount = 32;
        final List<Object> flushed = java.util.Collections.synchronizedList(new ArrayList<>());
        AnimationBakingBridge.setPostBakeFlushHandler(flushed::add);

        final Object sharedScope = new Object();
        final Object[] sharedComponents = {new Object(), new Object(), new Object()};
        final Object[] tracks = new Object[paramCount];
        final Object[] curves = new Object[paramCount];
        for (int i = 0; i < paramCount; i++) {
            tracks[i] = new Object();
            curves[i] = new Object();
        }

        final AnimationBakingBridge.SessionToken token = AnimationBakingBridge.enterBakeSession(
                sharedScope, AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            // Prime shared caches once so worker threads hammer concurrent lock-free reads alongside per-thread writes.
            for (int i = 0; i < paramCount; i++) {
                AnimationBakingBridge.cacheParameterTrack(sharedScope, "Param" + i, i % 5 == 0 ? null : tracks[i]);
                AnimationBakingBridge.cacheCurveBuilder(sharedScope, tracks[i], i % 7 == 0 ? null : curves[i]);
            }

            final CountDownLatch startGate = new CountDownLatch(1);
            final List<Future<?>> futures = new ArrayList<>(threads);
            for (int t = 0; t < threads; t++) {
                final int threadIdx = t;
                final Object perThreadModel = new Object();
                final Object perThreadComponent = new Object();
                futures.add(pool.submit(() -> {
                    startGate.await();
                    final Object missSentinel = new Object();
                    final double[] doubleParams = new double[8];
                    final float[] floatParams = new float[8];
                    final Object floatModel = new Object();
                    for (int iter = 0; iter < iterations; iter++) {
                        assertTrue(AnimationBakingBridge.isBakingActive());
                        final int p = iter % paramCount;
                        final Object lookedTrack =
                                AnimationBakingBridge.lookupParameterTrack(sharedScope, "Param" + p, missSentinel);
                        if (p % 5 == 0) {
                            assertNull(lookedTrack);
                        } else {
                            assertSame(tracks[p], lookedTrack);
                        }

                        final Object lookedCurve =
                                AnimationBakingBridge.lookupCurveBuilder(sharedScope, tracks[p], missSentinel);
                        if (p % 7 == 0) {
                            assertNull(lookedCurve);
                        } else {
                            assertSame(curves[p], lookedCurve);
                        }

                        assertTrue(AnimationBakingBridge.shouldSuppressRepaint(sharedComponents[iter % 3]));
                        assertTrue(AnimationBakingBridge.shouldSuppressRepaint(perThreadComponent));

                        doubleParams[iter % doubleParams.length] = iter + threadIdx;
                        final int[] dirtyD =
                                AnimationBakingBridge.computeDirtyParameters(perThreadModel, doubleParams, 1L, false);
                        if (iter == 0) {
                            assertNull(dirtyD);
                        } else {
                            assertArrayEquals(new int[] {iter % doubleParams.length}, dirtyD);
                        }

                        floatParams[iter % floatParams.length] = iter + threadIdx;
                        final int[] dirtyF =
                                AnimationBakingBridge.computeDirtyFloatParameters(floatModel, floatParams, 1L, false);
                        if (iter == 0) {
                            assertNull(dirtyF);
                        } else {
                            assertArrayEquals(new int[] {iter % floatParams.length}, dirtyF);
                        }
                    }
                    return null;
                }));
            }

            startGate.countDown();
            for (final Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            AnimationBakingBridge.exitBakeSession(token);
        }

        final Map<String, Long> snap = AnimationBakingBridge.snapshot();
        assertEquals(0L, snap.get("activeDepth"));
        assertEquals(0L, snap.get("bridgeFailures"));
        assertEquals((long) threads * iterations, snap.get("trackCacheHits"));
        assertEquals((long) threads * iterations, snap.get("curveCacheHits"));
        assertEquals((long) threads * iterations * 2L, snap.get("repaintsSuppressed"));
        assertEquals((long) sharedComponents.length + threads, flushed.size());
        assertEquals((long) sharedComponents.length + threads, snap.get("repaintsFlushed"));
        assertEquals((long) threads * iterations * 2L, snap.get("framesEvaluated"));
        assertEquals((long) threads * 2L, snap.get("fullFallbacks"));
        assertEquals((long) threads * (iterations - 1) * 2L, snap.get("dirtyFastPaths"));
    }

    @Test
    void exceptionExitAndUnpublishReleaseSessionStateCleanly() {
        final List<Object> flushed = new ArrayList<>();
        AnimationBakingBridge.setPostBakeFlushHandler(flushed::add);
        final Object scope = new Object();
        final Object component = new Object();
        final Object missSentinel = new Object();

        // Exception inside bake session still triggers finally exit, flush, and cache release.
        try {
            final AnimationBakingBridge.SessionToken token =
                    AnimationBakingBridge.enterBakeSession(scope, AnimationBakingBridge.BakeKind.SCENE_BAKE);
            try {
                AnimationBakingBridge.cacheParameterTrack(scope, "ParamA", new Object());
                assertTrue(AnimationBakingBridge.shouldSuppressRepaint(component));
                throw new IllegalStateException("simulated bake abort");
            } finally {
                AnimationBakingBridge.exitBakeSession(token);
            }
        } catch (final IllegalStateException expected) {
            assertEquals("simulated bake abort", expected.getMessage());
        }

        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        assertEquals(1, flushed.size());

        // New session must not see stale entries from the aborted session.
        final AnimationBakingBridge.SessionToken second =
                AnimationBakingBridge.enterBakeSession(scope, AnimationBakingBridge.BakeKind.SCENE_BAKE);
        assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scope, "ParamA", missSentinel));
        AnimationBakingBridge.cacheParameterTrack(scope, "ParamA", new Object());

        // unpublish() while active releases session state without flushing and resets active state.
        AnimationBakingBridge.unpublish();
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        assertEquals(1, flushed.size());

        // Re-publishing and opening a fresh session starts completely clean.
        AnimationBakingBridge.publish(true);
        final AnimationBakingBridge.SessionToken third =
                AnimationBakingBridge.enterBakeSession(scope, AnimationBakingBridge.BakeKind.SCENE_BAKE);
        try {
            assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scope, "ParamA", missSentinel));
        } finally {
            AnimationBakingBridge.exitBakeSession(third);
        }
        // Closing stale token from before unpublish must be a safe no-op.
        AnimationBakingBridge.exitBakeSession(second);
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
    }

    @Test
    void multiScopeOverflowSupportsScopedInvalidationAndClearBeyondFastPathLimit() {
        final int totalScopes = 16;
        final Object[] scopes = new Object[totalScopes];
        final Object[] tracks = new Object[totalScopes];
        final Object[] curves = new Object[totalScopes];
        for (int i = 0; i < totalScopes; i++) {
            scopes[i] = new Object();
            tracks[i] = new Object();
            curves[i] = new Object();
        }
        final Object missSentinel = new Object();

        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(scopes[0], AnimationBakingBridge.BakeKind.SCENE_BAKE);
        try {
            // Populate more than 8 scopes so entries span both the small fast-path array and the overflow map.
            for (int i = 0; i < totalScopes; i++) {
                AnimationBakingBridge.cacheParameterTrack(scopes[i], "Param", i % 4 == 0 ? null : tracks[i]);
                AnimationBakingBridge.cacheCurveBuilder(scopes[i], "Curve", i % 5 == 0 ? null : curves[i]);
            }

            for (int i = 0; i < totalScopes; i++) {
                final Object lookedTrack = AnimationBakingBridge.lookupParameterTrack(scopes[i], "Param", missSentinel);
                final Object lookedCurve = AnimationBakingBridge.lookupCurveBuilder(scopes[i], "Curve", missSentinel);
                if (i % 4 == 0) {
                    assertNull(lookedTrack);
                } else {
                    assertSame(tracks[i], lookedTrack);
                }
                if (i % 5 == 0) {
                    assertNull(lookedCurve);
                } else {
                    assertSame(curves[i], lookedCurve);
                }
            }

            // Invalidate one fast-path scope (index 3) and one overflow scope (index 12).
            AnimationBakingBridge.invalidateStructuralState(scopes[3]);
            AnimationBakingBridge.invalidateStructuralState(scopes[12]);

            assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scopes[3], "Param", missSentinel));
            assertSame(missSentinel, AnimationBakingBridge.lookupCurveBuilder(scopes[3], "Curve", missSentinel));
            assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scopes[12], "Param", missSentinel));
            assertSame(missSentinel, AnimationBakingBridge.lookupCurveBuilder(scopes[12], "Curve", missSentinel));

            // All other fast-path and overflow scopes must remain intact.
            for (int i = 0; i < totalScopes; i++) {
                if (i == 3 || i == 12) {
                    continue;
                }
                final Object lookedTrack = AnimationBakingBridge.lookupParameterTrack(scopes[i], "Param", missSentinel);
                final Object lookedCurve = AnimationBakingBridge.lookupCurveBuilder(scopes[i], "Curve", missSentinel);
                if (i % 4 == 0) {
                    assertNull(lookedTrack);
                } else {
                    assertSame(tracks[i], lookedTrack);
                }
                if (i % 5 == 0) {
                    assertNull(lookedCurve);
                } else {
                    assertSame(curves[i], lookedCurve);
                }
            }

            // Re-populating an overflow scope after a fast-path slot opened must update its existing entry cleanly.
            final Object updatedOverflowTrack = new Object();
            AnimationBakingBridge.cacheParameterTrack(scopes[10], "Param2", updatedOverflowTrack);
            assertSame(
                    updatedOverflowTrack,
                    AnimationBakingBridge.lookupParameterTrack(scopes[10], "Param2", missSentinel));
            AnimationBakingBridge.invalidateStructuralState(scopes[10]);
            assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scopes[10], "Param", missSentinel));
            assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scopes[10], "Param2", missSentinel));

            // Full invalidation clears both fast-path and overflow scopes.
            AnimationBakingBridge.invalidateStructuralState(null);
            for (int i = 0; i < totalScopes; i++) {
                assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scopes[i], "Param", missSentinel));
                assertSame(missSentinel, AnimationBakingBridge.lookupCurveBuilder(scopes[i], "Curve", missSentinel));
            }
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }
        assertEquals(0L, AnimationBakingBridge.snapshot().get("bridgeFailures"));
    }

    @Test
    void scopeCacheIsolatesDistinctReferencesWithEqualEqualsAndHashCode() {
        final class EqualScopeKey {
            private final String id;

            EqualScopeKey(final String id) {
                this.id = id;
            }

            @Override
            public int hashCode() {
                return id.hashCode();
            }

            @Override
            public boolean equals(final Object other) {
                return other instanceof EqualScopeKey key && id.equals(key.id);
            }
        }

        // Create 12 distinct instances with identical equals() and hashCode() to cover both fast-path and overflow.
        final int count = 12;
        final EqualScopeKey[] scopes = new EqualScopeKey[count];
        final Object[] tracks = new Object[count];
        final Object[] curves = new Object[count];
        for (int i = 0; i < count; i++) {
            scopes[i] = new EqualScopeKey("shared-value");
            tracks[i] = new Object();
            curves[i] = new Object();
        }
        final Object missSentinel = new Object();

        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(scopes[0], AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        try {
            for (int i = 0; i < count; i++) {
                AnimationBakingBridge.cacheParameterTrack(scopes[i], "Param", tracks[i]);
                AnimationBakingBridge.cacheCurveBuilder(scopes[i], "Curve", curves[i]);
            }

            for (int i = 0; i < count; i++) {
                assertSame(tracks[i], AnimationBakingBridge.lookupParameterTrack(scopes[i], "Param", missSentinel));
                assertSame(curves[i], AnimationBakingBridge.lookupCurveBuilder(scopes[i], "Curve", missSentinel));
            }

            // A fresh equal-valued instance must not hit any cached scope.
            final EqualScopeKey unseen = new EqualScopeKey("shared-value");
            assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(unseen, "Param", missSentinel));
            assertSame(missSentinel, AnimationBakingBridge.lookupCurveBuilder(unseen, "Curve", missSentinel));

            // Invalidating one fast-path and one overflow reference must leave equal-valued siblings untouched.
            AnimationBakingBridge.invalidateStructuralState(scopes[0]);
            AnimationBakingBridge.invalidateStructuralState(scopes[10]);

            assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scopes[0], "Param", missSentinel));
            assertSame(missSentinel, AnimationBakingBridge.lookupCurveBuilder(scopes[0], "Curve", missSentinel));
            assertSame(missSentinel, AnimationBakingBridge.lookupParameterTrack(scopes[10], "Param", missSentinel));
            assertSame(missSentinel, AnimationBakingBridge.lookupCurveBuilder(scopes[10], "Curve", missSentinel));

            for (int i = 0; i < count; i++) {
                if (i == 0 || i == 10) {
                    continue;
                }
                assertSame(tracks[i], AnimationBakingBridge.lookupParameterTrack(scopes[i], "Param", missSentinel));
                assertSame(curves[i], AnimationBakingBridge.lookupCurveBuilder(scopes[i], "Curve", missSentinel));
            }
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }
        assertEquals(0L, AnimationBakingBridge.snapshot().get("bridgeFailures"));
    }

    @Test
    void concurrentReadWriteAndScopedInvalidationKeepUnaffectedScopesIntact() throws Exception {
        final Object churnScope = new Object();
        final Object stableScope = new Object();
        final Object stableTrack = new Object();
        final Object stableCurve = new Object();
        final Object churnTrack = new Object();
        final Object churnCurve = new Object();
        final int readerThreads = 4;
        final int iterations = 2_000;

        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(stableScope, AnimationBakingBridge.BakeKind.SCENE_BAKE);
        final ExecutorService pool = Executors.newFixedThreadPool(readerThreads + 2);
        try {
            AnimationBakingBridge.cacheParameterTrack(stableScope, "StableParam", stableTrack);
            AnimationBakingBridge.cacheCurveBuilder(stableScope, "StableCurve", stableCurve);

            final CountDownLatch startGate = new CountDownLatch(1);
            final List<Future<?>> futures = new ArrayList<>();

            // Writer/invalidator thread repeatedly populates and invalidates churnScope and transient overflow scopes.
            futures.add(pool.submit(() -> {
                startGate.await();
                for (int i = 0; i < iterations; i++) {
                    AnimationBakingBridge.cacheParameterTrack(churnScope, "ChurnParam", churnTrack);
                    AnimationBakingBridge.cacheCurveBuilder(churnScope, "ChurnCurve", churnCurve);
                    if (i % 8 == 0) {
                        final Object transientScope = new Object();
                        AnimationBakingBridge.cacheParameterTrack(transientScope, "Temp", churnTrack);
                        AnimationBakingBridge.invalidateStructuralState(transientScope);
                    }
                    AnimationBakingBridge.invalidateStructuralState(churnScope);
                }
                return null;
            }));

            // Concurrent churn reader ensures lookups never fail or observe unexpected objects.
            futures.add(pool.submit(() -> {
                startGate.await();
                final Object missSentinel = new Object();
                for (int i = 0; i < iterations; i++) {
                    final Object t = AnimationBakingBridge.lookupParameterTrack(churnScope, "ChurnParam", missSentinel);
                    assertTrue(t == missSentinel || t == churnTrack);
                    final Object c = AnimationBakingBridge.lookupCurveBuilder(churnScope, "ChurnCurve", missSentinel);
                    assertTrue(c == missSentinel || c == churnCurve);
                }
                return null;
            }));

            // Stable reader threads assert stableScope always hits its exact cached entries.
            for (int r = 0; r < readerThreads; r++) {
                futures.add(pool.submit(() -> {
                    startGate.await();
                    final Object missSentinel = new Object();
                    for (int i = 0; i < iterations; i++) {
                        assertSame(
                                stableTrack,
                                AnimationBakingBridge.lookupParameterTrack(stableScope, "StableParam", missSentinel));
                        assertSame(
                                stableCurve,
                                AnimationBakingBridge.lookupCurveBuilder(stableScope, "StableCurve", missSentinel));
                    }
                    return null;
                }));
            }

            startGate.countDown();
            for (final Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }

            // Final invalidation of churnScope leaves it empty while stableScope remains cached.
            final Object missSentinel = new Object();
            AnimationBakingBridge.invalidateStructuralState(churnScope);
            assertSame(
                    missSentinel, AnimationBakingBridge.lookupParameterTrack(churnScope, "ChurnParam", missSentinel));
            assertSame(missSentinel, AnimationBakingBridge.lookupCurveBuilder(churnScope, "ChurnCurve", missSentinel));
            assertSame(
                    stableTrack, AnimationBakingBridge.lookupParameterTrack(stableScope, "StableParam", missSentinel));
            assertSame(stableCurve, AnimationBakingBridge.lookupCurveBuilder(stableScope, "StableCurve", missSentinel));
        } finally {
            pool.shutdownNow();
            AnimationBakingBridge.exitBakeSession(token);
        }

        assertEquals(0L, AnimationBakingBridge.snapshot().get("bridgeFailures"));
    }

    @Test
    void repaintMethodCacheAllowsDynamicComponentClassAndLoaderGarbageCollection(@TempDir final Path tempDir)
            throws Exception {
        final String className = "dev.turboism.test.TransientRepaintComponent";
        final String internalName = className.replace('.', '/');
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);

        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(1, 1);
        ctor.visitEnd();

        final MethodVisitor repaint = cw.visitMethod(Opcodes.ACC_PUBLIC, "repaint", "()V", null, null);
        repaint.visitCode();
        repaint.visitInsn(Opcodes.RETURN);
        repaint.visitMaxs(0, 1);
        repaint.visitEnd();

        cw.visitEnd();
        final Path classFile = tempDir.resolve(internalName + ".class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, cw.toByteArray());

        WeakReference<ClassLoader> loaderRef;
        WeakReference<Class<?>> classRef;
        {
            URLClassLoader transientLoader =
                    new URLClassLoader(new URL[] {tempDir.toUri().toURL()}, null);
            Class<?> componentClass = transientLoader.loadClass(className);
            Object component = componentClass.getDeclaredConstructor().newInstance();
            loaderRef = new WeakReference<>(transientLoader);
            classRef = new WeakReference<>(componentClass);

            final AnimationBakingBridge.SessionToken token =
                    AnimationBakingBridge.enterBakeSession("gc-check", AnimationBakingBridge.BakeKind.SCENE_BAKE);
            try {
                assertTrue(AnimationBakingBridge.shouldSuppressRepaint(component));
            } finally {
                AnimationBakingBridge.exitBakeSession(token);
            }
            assertEquals(1L, AnimationBakingBridge.snapshot().get("repaintsFlushed"));
            assertEquals(0L, AnimationBakingBridge.snapshot().get("bridgeFailures"));

            component = null;
            componentClass = null;
            transientLoader.close();
            transientLoader = null;
        }

        boolean collected = false;
        for (int attempt = 0; attempt < 40; attempt++) {
            System.gc();
            if (classRef.get() == null && loaderRef.get() == null) {
                collected = true;
                break;
            }
            Thread.sleep(25);
        }
        assertTrue(collected, "REPAINT_METHOD_CACHE must not strongly retain transient component classes or loaders");
    }
}
