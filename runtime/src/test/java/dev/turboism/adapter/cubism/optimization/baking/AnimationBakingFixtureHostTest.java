package dev.turboism.adapter.cubism.optimization.baking;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.SyntheticReferenceShapeExtension;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * End-to-end bytecode weaving, IEEE-754 parity, repaint suppression, cancellation safety,
 * fail-closed contract, and before-and-after benchmark verification for animation baking
 * acceleration.
 */
@ExtendWith(SyntheticReferenceShapeExtension.class)
final class AnimationBakingFixtureHostTest {

    private static final int BENCHMARK_WARMUP_ROUNDS = 3;
    private static final int BENCHMARK_WARMUP_FRAMES = 60;
    private static final int BENCHMARK_WARMUP_PARAMS = 32;
    private static final int BENCHMARK_WARMUP_SUBSTEPS = 2;
    private static final int BENCHMARK_SAMPLES = 5;
    private static final int BENCHMARK_FRAMES = 240;
    private static final int BENCHMARK_PARAMS = 64;
    private static final int BENCHMARK_SUBSTEPS = 4;
    private static final long BENCHMARK_MIN_SPEEDUP_FACTOR = 2L;
    private static final int DISABLED_CHECK_FRAMES = 60;
    private static final int DISABLED_CHECK_PARAMS = 32;
    private static final int DISABLED_CHECK_SUBSTEPS = 2;
    private static final int NO_CANCELLATION = -1;
    private static final double NANOS_PER_MILLIS = 1_000_000.0d;

    private static Map<String, byte[]> compiledHostClasses;
    private static Path fakeHostJar;

    @TempDir
    static Path sharedTempDir;

    @BeforeAll
    static void compileFixtureHost() throws Exception {
        fakeHostJar = sharedTempDir.resolve("cubism-fixture-host.jar");
        Files.write(fakeHostJar, new byte[] {0x50, 0x4B, 0x05, 0x06});
        compiledHostClasses = compileSyntheticCubismClasses(sharedTempDir.resolve("src"), sharedTempDir.resolve("out"));
    }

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
    void physicsToAnimationBakeMatchesStockIeee754BitsAndSuppressesIntermediateRepaints() throws Exception {
        final HostHarness stock = HostHarness.unwoven(compiledHostClasses);
        final HostHarness woven = HostHarness.woven(compiledHostClasses, fakeHostJar);

        // Run identical 180-frame (3s @ 60fps), 48-parameter physics-to-animation bake.
        final BakeOutput stockOut = stock.runPhysicsBake(180, 48, 4, -1);
        final BakeOutput wovenOut = woven.runPhysicsBake(180, 48, 4, -1);

        // Exact IEEE-754 bit-for-bit parity on every baked keyframe.
        assertEquals(stockOut.keyframes.length, wovenOut.keyframes.length);
        for (int i = 0; i < stockOut.keyframes.length; i++) {
            assertEquals(
                    Double.doubleToRawLongBits(stockOut.keyframes[i]),
                    Double.doubleToRawLongBits(wovenOut.keyframes[i]),
                    "Bitwise IEEE-754 mismatch at keyframe index " + i);
        }

        // UI repaint suppression: 0 intermediate paint_exe/display calls during bake, 1 flush per component on exit.
        assertEquals(180, stockOut.headerPaints);
        assertEquals(180, stockOut.graphPaints);
        assertEquals(180, stockOut.viewportDisplays);

        assertEquals(0, wovenOut.headerPaints, "Timeline header repaints must be suppressed during bake");
        assertEquals(0, wovenOut.graphPaints, "Graph Editor repaints must be suppressed during bake");
        assertEquals(0, wovenOut.viewportDisplays, "Viewport displays must be suppressed during bake");
        assertEquals(1, wovenOut.headerFlushes, "Timeline header must receive one post-bake refresh");
        assertEquals(1, wovenOut.graphFlushes, "Graph Editor must receive one post-bake refresh");
        assertEquals(1, wovenOut.viewportFlushes, "Viewport must receive one post-bake refresh");
        assertEquals(1, woven.readIntField(woven.viewportWrapper, "repaintCount"));
        assertEquals(3L, AnimationBakingBridge.snapshot().get("repaintsFlushed"));
        assertEquals(0L, AnimationBakingBridge.snapshot().get("bridgeFailures"));

        // Post-bake UI repaints are immediately restored.
        woven.triggerUiRepaintsOnce();
        assertEquals(1, woven.readIntField(woven.headerPanel, "paintCount"));
        assertEquals(1, woven.readIntField(woven.graphEditor, "paintCount"));
        assertEquals(1, woven.readIntField(woven.viewportPanel, "displayCount"));
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(1L, AnimationBakingBridge.snapshot().get("sessionsEntered"));
        assertEquals(1L, AnimationBakingBridge.snapshot().get("sessionsExited"));
    }

    @Test
    void motionSyncBakeSuppressesRepaintsAndFormAnimationInvalidatesStructuralState() throws Exception {
        final HostHarness woven = HostHarness.woven(compiledHostClasses, fakeHostJar);

        final BakeOutput wovenOut = woven.runMotionSyncBake(90, 24, 2, 45);

        assertEquals(0, wovenOut.headerPaints, "Timeline header repaints must be suppressed during Motion Sync bake");
        assertEquals(0, wovenOut.graphPaints, "Graph Editor repaints must be suppressed during Motion Sync bake");
        assertEquals(0, wovenOut.viewportDisplays, "Viewport displays must be suppressed during Motion Sync bake");
        assertEquals(1, wovenOut.headerFlushes, "Timeline header must receive one post-bake refresh");
        assertEquals(1, wovenOut.graphFlushes, "Graph Editor must receive one post-bake refresh");
        assertEquals(1, wovenOut.viewportFlushes, "Viewport must receive one post-bake refresh");
        assertEquals(1, woven.readIntField(woven.groupTrack, "formAnimCount"));
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        assertEquals(1L, AnimationBakingBridge.snapshot().get("sessionsEntered"));
        assertEquals(1L, AnimationBakingBridge.snapshot().get("sessionsExited"));
        assertEquals(3L, AnimationBakingBridge.snapshot().get("repaintsFlushed"));
        assertEquals(0L, AnimationBakingBridge.snapshot().get("bridgeFailures"));
    }

    @Test
    void midRunCancellationRestoresUiRepaintsAndClearsSessionCleanly() throws Exception {
        final HostHarness woven = HostHarness.woven(compiledHostClasses, fakeHostJar);

        final InvocationTargetException thrown =
                assertThrows(InvocationTargetException.class, () -> woven.runPhysicsBake(120, 24, 2, 35));
        assertTrue(thrown.getCause() instanceof CancellationException);

        // Session must be completely exited and UI repaints restored immediately.
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        assertEquals(0, woven.readIntField(woven.headerPanel, "paintCount"));
        assertEquals(1, woven.readIntField(woven.headerPanel, "repaintCount"));
        assertEquals(1, woven.readIntField(woven.graphEditor, "repaintCount"));
        assertEquals(1, woven.readIntField(woven.viewportWrapper, "repaintCount"));
        assertEquals(3L, AnimationBakingBridge.snapshot().get("repaintsFlushed"));
        assertEquals(0L, AnimationBakingBridge.snapshot().get("bridgeFailures"));

        // Subsequent normal UI repaints work immediately.
        woven.triggerUiRepaintsOnce();
        assertEquals(1, woven.readIntField(woven.headerPanel, "paintCount"));
        assertEquals(1, woven.readIntField(woven.graphEditor, "paintCount"));
        assertEquals(1, woven.readIntField(woven.viewportPanel, "displayCount"));
    }

    @Test
    void formAnimationMethodInvalidatesActiveBridgeState() throws Exception {
        final HostHarness woven = HostHarness.woven(compiledHostClasses, fakeHostJar);
        final AnimationBakingBridge.SessionToken token = AnimationBakingBridge.enterBakeSession(
                woven.groupTrack, AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        try {
            final double[] frame = {1.0d, 2.0d};
            assertNull(AnimationBakingBridge.computeDirtyParameters(woven.groupTrack, frame, 1L, false));
            assertArrayEquals(
                    new int[0], AnimationBakingBridge.computeDirtyParameters(woven.groupTrack, frame, 1L, false));

            // Calling woven updateTrackInstance_testImpl_forFA invalidates structural state via
            // SLOT_INVALIDATE_STRUCTURE.
            invokeTrackGroupUpdateForFa(woven.groupTrack);
            assertNull(
                    AnimationBakingBridge.computeDirtyParameters(woven.groupTrack, frame, 1L, false),
                    "Form-animation hook must invalidate structural state for the track group");
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }
    }

    @Test
    void failClosedOnMismatchedShapeWrongLoaderWrongCodeSourceAndAlreadyWovenBytes() throws Exception {
        final AnimationBakingTarget target =
                AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();
        final ClassLoader expectedLoader = new ClassLoader(getClass().getClassLoader()) {};
        final ClassLoader wrongLoader = new ClassLoader(getClass().getClassLoader()) {};
        final ProtectionDomain validDomain =
                new ProtectionDomain(new CodeSource(fakeHostJar.toUri().toURL(), (Certificate[]) null), null);
        final ProtectionDomain wrongDomain = new ProtectionDomain(
                new CodeSource(sharedTempDir.resolve("other.jar").toUri().toURL(), (Certificate[]) null), null);

        final AnimationBakingTransformer transformer =
                new AnimationBakingTransformer(expectedLoader, fakeHostJar, compiledHostClasses, target);

        final String owner = AnimationBakingTarget.APP_CTRL_COMMANDS_OWNER;
        final byte[] original = compiledHostClasses.get(owner);

        // Wrong class loader -> rejected, returns null.
        assertNull(transformer.transform(wrongLoader, owner, null, validDomain, original));
        assertEquals(AnimationBakingTransformer.Outcome.SOURCE_REJECTED, transformer.outcome());

        // Wrong code source -> rejected, returns null.
        assertNull(transformer.transform(expectedLoader, owner, null, wrongDomain, original));
        assertEquals(AnimationBakingTransformer.Outcome.SOURCE_REJECTED, transformer.outcome());

        // Valid bytes -> patched cleanly.
        final byte[] patched = transformer.transform(expectedLoader, owner, null, validDomain, original);
        assertNotNull(patched);
        assertEquals(AnimationBakingTransformer.Outcome.PATCHED, transformer.outcome());

        // Already-woven bytes -> rejected, returns null (no double-weaving).
        final AnimationBakingTransformer alreadyWovenCheck =
                new AnimationBakingTransformer(expectedLoader, fakeHostJar, Map.of(owner, patched), target);
        assertNull(alreadyWovenCheck.transform(expectedLoader, owner, null, validDomain, patched));
        assertEquals(AnimationBakingTransformer.Outcome.SHAPE_REJECTED, alreadyWovenCheck.outcome());

        // Corrupted/mismatched bytes -> rejected, returns null.
        final byte[] truncated = Arrays.copyOf(original, 16);
        assertNull(transformer.transform(expectedLoader, owner, null, validDomain, truncated));
        assertEquals(AnimationBakingTransformer.Outcome.SHAPE_REJECTED, transformer.outcome());
    }

    @Test
    void failClosedWhenViewportDisplayLacksCanvasField() throws Exception {
        final Map<String, byte[]> brokenViewportClasses = compileSyntheticViewportWithoutCanvasField(
                sharedTempDir.resolve("src-broken-viewport"), sharedTempDir.resolve("out-broken-viewport"));
        final String owner = AnimationBakingTarget.VIEWPORT_DISPLAY_OWNER;
        final byte[] brokenBytes = brokenViewportClasses.get(owner);
        assertNotNull(brokenBytes);

        final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {};
        final ProtectionDomain validDomain =
                new ProtectionDomain(new CodeSource(fakeHostJar.toUri().toURL(), (Certificate[]) null), null);

        // Reference-validated mode must fail closed when DISPLAY_CANVAS_FIELD is missing.
        final AnimationBakingTarget target =
                AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();
        final AnimationBakingTransformer validatedTransformer =
                new AnimationBakingTransformer(loader, fakeHostJar, brokenViewportClasses, target);
        assertNull(validatedTransformer.transform(loader, owner, null, validDomain, brokenBytes));
        assertEquals(AnimationBakingTransformer.Outcome.SHAPE_REJECTED, validatedTransformer.outcome());
    }

    @Test
    void nullViewportCanvasFieldSuppressesDisplayWithoutEnqueueingNullOrThrowing() throws Exception {
        final AnimationBakingTarget target =
                AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();
        final ProtectionDomain domain =
                new ProtectionDomain(new CodeSource(fakeHostJar.toUri().toURL(), (Certificate[]) null), null);
        final MemoryClassLoader loader = new MemoryClassLoader(compiledHostClasses, null, domain);
        final AnimationBakingTransformer transformer =
                new AnimationBakingTransformer(loader, fakeHostJar, compiledHostClasses, target);
        loader.setTransformer(transformer);

        final Class<?> wrapperClass = loader.loadClass("com.live2d.graphics3d.view.glWrapper.GLJPanelWrapper");
        final Class<?> listenerClass = loader.loadClass("com.live2d.graphics3d.view.glWrapper.GLJPanelWrapper$c");
        final Object listenerWithNullCanvas =
                listenerClass.getDeclaredConstructor(wrapperClass).newInstance(new Object[] {null});

        final Class<?> glAutoDrawableClass = loader.loadClass("com.jogamp.opengl.GLAutoDrawable");
        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession("null-canvas", AnimationBakingBridge.BakeKind.SCENE_BAKE);
        try {
            listenerClass
                    .getDeclaredMethod("display", glAutoDrawableClass)
                    .invoke(listenerWithNullCanvas, new Object[] {null});
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }

        final Field displayCountField = listenerClass.getDeclaredField("displayCount");
        assertEquals(0, displayCountField.getInt(listenerWithNullCanvas));
        assertEquals(1L, AnimationBakingBridge.snapshot().get("repaintsSuppressed"));
        assertEquals(0L, AnimationBakingBridge.snapshot().get("repaintsFlushed"));
        assertEquals(0L, AnimationBakingBridge.snapshot().get("bridgeFailures"));
    }

    @Test
    void benchmarkRecordsMeasurableSpeedupAndFailsIfOptimizationIsDisabled() throws Exception {
        final HostHarness stock = HostHarness.unwoven(compiledHostClasses);
        final HostHarness woven = HostHarness.woven(compiledHostClasses, fakeHostJar);

        // Warm both harnesses symmetrically so JIT compilation does not skew measured samples.
        for (int i = 0; i < BENCHMARK_WARMUP_ROUNDS; i++) {
            stock.runPhysicsBake(
                    BENCHMARK_WARMUP_FRAMES, BENCHMARK_WARMUP_PARAMS, BENCHMARK_WARMUP_SUBSTEPS, NO_CANCELLATION);
            woven.runPhysicsBake(
                    BENCHMARK_WARMUP_FRAMES, BENCHMARK_WARMUP_PARAMS, BENCHMARK_WARMUP_SUBSTEPS, NO_CANCELLATION);
        }

        // Measure alternating samples and compare medians to tolerate transient CI host jitter.
        final long[] stockSamples = new long[BENCHMARK_SAMPLES];
        final long[] wovenSamples = new long[BENCHMARK_SAMPLES];
        BakeOutput stockOut = null;
        BakeOutput wovenOut = null;
        for (int i = 0; i < BENCHMARK_SAMPLES; i++) {
            final long stockStart = System.nanoTime();
            stockOut = stock.runPhysicsBake(BENCHMARK_FRAMES, BENCHMARK_PARAMS, BENCHMARK_SUBSTEPS, NO_CANCELLATION);
            stockSamples[i] = System.nanoTime() - stockStart;

            final long wovenStart = System.nanoTime();
            wovenOut = woven.runPhysicsBake(BENCHMARK_FRAMES, BENCHMARK_PARAMS, BENCHMARK_SUBSTEPS, NO_CANCELLATION);
            wovenSamples[i] = System.nanoTime() - wovenStart;
        }

        assertNotNull(stockOut);
        assertNotNull(wovenOut);
        assertArrayEquals(stockOut.keyframes, wovenOut.keyframes);
        assertEquals(BENCHMARK_FRAMES, stockOut.headerPaints);
        assertEquals(BENCHMARK_FRAMES, stockOut.graphPaints);
        assertEquals(BENCHMARK_FRAMES, stockOut.viewportDisplays);
        assertEquals(0, wovenOut.headerPaints);
        assertEquals(0, wovenOut.graphPaints);
        assertEquals(0, wovenOut.viewportDisplays);

        Arrays.sort(stockSamples);
        Arrays.sort(wovenSamples);
        final long stockMedianNanos = stockSamples[BENCHMARK_SAMPLES / 2];
        final long wovenMedianNanos = wovenSamples[BENCHMARK_SAMPLES / 2];
        assertTrue(
                wovenMedianNanos * BENCHMARK_MIN_SPEEDUP_FACTOR < stockMedianNanos,
                "Expected at least 2x median wall-clock speedup from animation baking acceleration (stockMedian="
                        + (stockMedianNanos / NANOS_PER_MILLIS)
                        + "ms, acceleratedMedian="
                        + (wovenMedianNanos / NANOS_PER_MILLIS)
                        + "ms)");

        // Verify disabling the runtime toggle reverts intermediate repaints to stock behavior
        // without altering session counters or active depth.
        final long enteredBefore = AnimationBakingBridge.snapshot().get("sessionsEntered");
        final long exitedBefore = AnimationBakingBridge.snapshot().get("sessionsExited");
        AnimationBakingBridge.setEnabled(false);
        final BakeOutput disabledOut = woven.runPhysicsBake(
                DISABLED_CHECK_FRAMES, DISABLED_CHECK_PARAMS, DISABLED_CHECK_SUBSTEPS, NO_CANCELLATION);
        assertEquals(
                DISABLED_CHECK_FRAMES,
                disabledOut.headerPaints,
                "Disabling runtime toggle must restore stock repaint behavior");
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        assertEquals(enteredBefore, AnimationBakingBridge.snapshot().get("sessionsEntered"));
        assertEquals(exitedBefore, AnimationBakingBridge.snapshot().get("sessionsExited"));
    }

    @Test
    void wovenLookupCachesAndDirtyParameterSetPreserveIeee754BitsAndInvalidateOnFormAnimation() throws Exception {
        final AnimationBakingTarget target =
                AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();
        final ProtectionDomain domain =
                new ProtectionDomain(new CodeSource(fakeHostJar.toUri().toURL(), (Certificate[]) null), null);
        final MemoryClassLoader loader = new MemoryClassLoader(compiledHostClasses, null, domain);
        final AnimationBakingTransformer transformer =
                new AnimationBakingTransformer(loader, fakeHostJar, compiledHostClasses, target);
        loader.setTransformer(transformer);

        final Class<?> guidClass = loader.loadClass("com.live2d.type.CParameterGuid");
        final Class<?> idClass = loader.loadClass("com.live2d.cubism.doc.model.id.CParameterId");
        final Class<?> attrIdClass = loader.loadClass("com.live2d.cubism.doc.model.id.CAttrId");
        final Class<?> paramSourceClass = loader.loadClass("com.live2d.cubism.doc.model.param.CParameterSource");
        final Class<?> paramClass = loader.loadClass("com.live2d.cubism.doc.model.param.CParameter");
        final Class<?> paramSetClass = loader.loadClass("com.live2d.cubism.doc.model.param.CParameterSet");
        final Class<?> noidsParamClass = loader.loadClass("jp.noids.framework.ID$Param");
        final Class<?> attrFClass = loader.loadClass("com.live2d.cubism.doc.animation.movie.effect.attr.CMvAttrF");
        final Class<?> effectClass =
                loader.loadClass("com.live2d.cubism.doc.animation.movie.effect.CMvEffect_Live2DParameter");
        final Class<?> managerClass = loader.loadClass("com.live2d.cubism.doc.animation.movie.track.CMvEffectManager");
        final Class<?> groupClass =
                loader.loadClass("com.live2d.cubism.doc.animation.movie.track.CMvTrack_Group_Instance");

        final Object groupTrack = groupClass.getDeclaredConstructor().newInstance();

        // Build lookup targets.
        final Object srcKey =
                paramSourceClass.getDeclaredConstructor(String.class).newInstance("ParamHair");
        final Object idKey =
                noidsParamClass.getDeclaredConstructor(String.class).newInstance("ParamHair");
        final Object missingIdKey =
                noidsParamClass.getDeclaredConstructor(String.class).newInstance("Missing");
        final Object attrIdKey =
                attrIdClass.getDeclaredConstructor(String.class).newInstance("AttrHair");
        final Object expectedAttr =
                attrFClass.getDeclaredConstructor(String.class).newInstance("AttrHair");

        final Object effect = effectClass.getDeclaredConstructor().newInstance();
        effectClass
                .getDeclaredMethod("register", paramSourceClass, noidsParamClass, attrFClass)
                .invoke(effect, srcKey, idKey, expectedAttr);
        final Object manager = managerClass.getDeclaredConstructor().newInstance();
        managerClass.getDeclaredMethod("register", attrIdClass, attrFClass).invoke(manager, attrIdKey, expectedAttr);

        final Method getAttrByParamId = effectClass.getDeclaredMethod("getAttrByParamId", paramSourceClass);
        final Method getForId = effectClass.getDeclaredMethod("getForID", noidsParamClass);
        final Method managerGetAttr = managerClass.getDeclaredMethod("getAttr", attrIdClass);

        // Outside baking: lookups always execute stock scan and do not populate cache.
        assertEquals(expectedAttr, getAttrByParamId.invoke(effect, srcKey));
        assertEquals(expectedAttr, getAttrByParamId.invoke(effect, srcKey));
        assertEquals(2, effectClass.getField("sourceScanCount").getInt(effect));
        assertEquals(0L, AnimationBakingBridge.snapshot().get("trackCacheHits"));

        // Build source & destination CParameterSet instances.
        final Object dstSet = paramSetClass.getDeclaredConstructor().newInstance();
        final Object srcSet = paramSetClass.getDeclaredConstructor().newInstance();
        final Object g0 = guidClass.getDeclaredConstructor(String.class).newInstance("G0");
        final Object g1 = guidClass.getDeclaredConstructor(String.class).newInstance("G1");
        final Object g2 = guidClass.getDeclaredConstructor(String.class).newInstance("G2");
        final Object i0 = idClass.getDeclaredConstructor(String.class).newInstance("P0");
        final Object i1 = idClass.getDeclaredConstructor(String.class).newInstance("P1");
        final Object i2 = idClass.getDeclaredConstructor(String.class).newInstance("P2");

        final Constructor<?> paramCtor = paramClass.getDeclaredConstructor(guidClass, idClass, float.class);
        final Object dst0 = paramCtor.newInstance(g0, i0, 0.0f);
        final Object dst1 = paramCtor.newInstance(g1, i1, 0.0f);
        final Object dst2 = paramCtor.newInstance(g2, i2, 0.0f);
        final Object src0 = paramCtor.newInstance(g0, i0, 1.0f);
        final Object src1 = paramCtor.newInstance(g1, i1, -0.0f);
        final Object src2 = paramCtor.newInstance(g2, i2, Float.NaN);

        final Method addParam = paramSetClass.getDeclaredMethod("add", paramClass);
        addParam.invoke(dstSet, dst0);
        addParam.invoke(dstSet, dst1);
        addParam.invoke(dstSet, dst2);
        addParam.invoke(srcSet, src0);
        addParam.invoke(srcSet, src1);
        addParam.invoke(srcSet, src2);

        final Method setValueByGuid = paramSetClass.getDeclaredMethod("setValue", paramSetClass);
        final Method setValuesById = paramSetClass.getDeclaredMethod("setValuesById", paramSetClass);
        final Method paramSetValue = paramClass.getDeclaredMethod("setValue", float.class);
        final Method paramGetValue = paramClass.getDeclaredMethod("getValue");
        final Field setCallsField = paramClass.getField("setValueCalls");

        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession(groupTrack, AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        try {
            // 1. Lookup caches: 1 miss + 5 hits each (including caching null return for missingIdKey).
            for (int i = 0; i < 6; i++) {
                assertEquals(expectedAttr, getAttrByParamId.invoke(effect, srcKey));
                assertEquals(expectedAttr, getForId.invoke(effect, idKey));
                assertNull(getForId.invoke(effect, missingIdKey));
                assertEquals(expectedAttr, managerGetAttr.invoke(manager, attrIdKey));
            }
            assertEquals(3, effectClass.getField("sourceScanCount").getInt(effect)); // 2 before + 1 miss
            assertEquals(2, effectClass.getField("idScanCount").getInt(effect)); // 1 hit key miss + 1 null key miss
            assertEquals(1, managerClass.getField("attrScanCount").getInt(manager));
            assertEquals(15L, AnimationBakingBridge.snapshot().get("trackCacheHits"));
            assertEquals(5L, AnimationBakingBridge.snapshot().get("curveCacheHits"));

            // 2. In-place raw-bit comparison on CParameterSet.setValue (by GUID) and setValuesById:
            // Frame 0: destination values (0.0f) differ from source (1.0f, -0.0f, NaN) -> all 3 written.
            setValueByGuid.invoke(dstSet, srcSet);
            assertEquals(1, setCallsField.getInt(dst0));
            assertEquals(1, setCallsField.getInt(dst1));
            assertEquals(1, setCallsField.getInt(dst2));
            assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits((float) paramGetValue.invoke(dst1)));
            assertTrue(Float.isNaN((float) paramGetValue.invoke(dst2)));

            // Frame 1: identical raw bits -> 0 setValue calls, zero bridge dirtyFastPaths lock/allocations!
            setValueByGuid.invoke(dstSet, srcSet);
            assertEquals(1, setCallsField.getInt(dst0));
            assertEquals(1, setCallsField.getInt(dst1));
            assertEquals(1, setCallsField.getInt(dst2));
            assertEquals(0L, AnimationBakingBridge.snapshot().get("dirtyFastPaths"));

            // Frame 2: only dst1 changes from -0.0f to +0.0f (IEEE-754 sign-bit change).
            paramSetValue.invoke(src1, +0.0f);
            setValuesById.invoke(dstSet, srcSet);
            assertEquals(1, setCallsField.getInt(dst0));
            assertEquals(2, setCallsField.getInt(dst1));
            assertEquals(1, setCallsField.getInt(dst2));
            assertEquals(Float.floatToRawIntBits(+0.0f), Float.floatToRawIntBits((float) paramGetValue.invoke(dst1)));
            assertEquals(0L, AnimationBakingBridge.snapshot().get("dirtyFastPaths"));

            // 3. Form-animation hook invalidates lookup caches while in-place comparison stays exact.
            invokeTrackGroupUpdateForFa(groupTrack);
            setValueByGuid.invoke(dstSet, srcSet);
            assertEquals(1, setCallsField.getInt(dst0));
            assertEquals(2, setCallsField.getInt(dst1));
            assertEquals(1, setCallsField.getInt(dst2));

            // Lookup cache was invalidated by form animation -> re-scans once.
            assertEquals(expectedAttr, managerGetAttr.invoke(manager, attrIdKey));
            assertEquals(2, managerClass.getField("attrScanCount").getInt(manager));
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }

        assertEquals(0L, AnimationBakingBridge.snapshot().get("bridgeFailures"));
    }

    @Test
    void externalTargetMutationBetweenIdenticalSourceFramesMatchesStockValuesAndTailVersion() throws Exception {
        final ProtectionDomain domain =
                new ProtectionDomain(new CodeSource(fakeHostJar.toUri().toURL(), (Certificate[]) null), null);
        final AnimationBakingTarget target =
                AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();
        final MemoryClassLoader stockLoader = new MemoryClassLoader(compiledHostClasses, null, domain);
        final MemoryClassLoader wovenLoader = new MemoryClassLoader(compiledHostClasses, null, domain);
        wovenLoader.setTransformer(
                new AnimationBakingTransformer(wovenLoader, fakeHostJar, compiledHostClasses, target));

        final Object[] stockState = createParameterSetPair(stockLoader);
        final Object[] wovenState = createParameterSetPair(wovenLoader);

        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession("external-mutation", AnimationBakingBridge.BakeKind.SCENE_BAKE);
        try {
            // Frame 0: copy by GUID from identical source sets.
            invokeCopy(stockLoader, stockState[0], stockState[1], true);
            invokeCopy(wovenLoader, wovenState[0], wovenState[1], true);
            assertParameterSetsBitIdentical(stockLoader, stockState[0], wovenLoader, wovenState[0], 1);

            // External physics/plugin write mutates dst1 directly between two identical source frames.
            setParamValue(stockLoader, stockState[3], 42.5f);
            setParamValue(wovenLoader, wovenState[3], 42.5f);

            // Frame 1 (by GUID): source values are unchanged from Frame 0, but dst1 was mutated externally.
            // Woven path must restore dst1 to source value and execute tail version bump identically to stock.
            invokeCopy(stockLoader, stockState[0], stockState[1], true);
            invokeCopy(wovenLoader, wovenState[0], wovenState[1], true);
            assertParameterSetsBitIdentical(stockLoader, stockState[0], wovenLoader, wovenState[0], 2);

            // External write mutates dst2 before a setValuesById copy with identical source frame.
            setParamValue(stockLoader, stockState[4], -99.25f);
            setParamValue(wovenLoader, wovenState[4], -99.25f);

            // Frame 2 (by ID): woven must restore dst2 and increment tailVersion identically to stock.
            invokeCopy(stockLoader, stockState[0], stockState[1], false);
            invokeCopy(wovenLoader, wovenState[0], wovenState[1], false);
            assertParameterSetsBitIdentical(stockLoader, stockState[0], wovenLoader, wovenState[0], 3);
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }

        assertEquals(0L, AnimationBakingBridge.snapshot().get("bridgeFailures"));
    }

    @Test
    void inPlaceBitComparisonHandlesSignedZeroNanPayloadChangesAndInactiveBypass() throws Exception {
        final ProtectionDomain domain =
                new ProtectionDomain(new CodeSource(fakeHostJar.toUri().toURL(), (Certificate[]) null), null);
        final AnimationBakingTarget target =
                AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();
        final MemoryClassLoader loader = new MemoryClassLoader(compiledHostClasses, null, domain);
        loader.setTransformer(new AnimationBakingTransformer(loader, fakeHostJar, compiledHostClasses, target));

        final Class<?> paramClass = loader.loadClass("com.live2d.cubism.doc.model.param.CParameter");
        final Class<?> paramSetClass = loader.loadClass("com.live2d.cubism.doc.model.param.CParameterSet");
        final Method setValueByGuid = paramSetClass.getDeclaredMethod("setValue", paramSetClass);
        final Method setValuesById = paramSetClass.getDeclaredMethod("setValuesById", paramSetClass);
        final Method paramSetValue = paramClass.getDeclaredMethod("setValue", float.class);
        final Method paramGetValue = paramClass.getDeclaredMethod("getValue");
        final Field setCallsField = paramClass.getField("setValueCalls");
        final Field tailVersionField = paramSetClass.getField("tailVersion");

        final Object[] state = createParameterSetPair(loader);
        final Object dstSet = state[0];
        final Object srcSet = state[1];
        final Object dst0 = state[2];
        final Object dst1 = state[3];
        final Object dst2 = state[4];
        final Object src1 = state[6];
        final Object src2 = state[7];

        final float nanPayloadA = Float.intBitsToFloat(0x7fc00001);
        final float nanPayloadB = Float.intBitsToFloat(0x7fc00002);
        paramSetValue.invoke(src1, -0.0f);
        paramSetValue.invoke(src2, nanPayloadA);

        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession("ieee754-bits", AnimationBakingBridge.BakeKind.SCENE_BAKE);
        try {
            // Initial copy writes all 3 parameters.
            setValueByGuid.invoke(dstSet, srcSet);
            assertEquals(1, setCallsField.getInt(dst0));
            assertEquals(1, setCallsField.getInt(dst1));
            assertEquals(1, setCallsField.getInt(dst2));
            assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits((float) paramGetValue.invoke(dst1)));
            assertEquals(
                    Float.floatToRawIntBits(nanPayloadA), Float.floatToRawIntBits((float) paramGetValue.invoke(dst2)));
            assertEquals(1, tailVersionField.getInt(dstSet));

            // Identical raw bits (including -0.0f and nanPayloadA) skip all redundant writes while bumping tailVersion.
            setValueByGuid.invoke(dstSet, srcSet);
            assertEquals(1, setCallsField.getInt(dst0));
            assertEquals(1, setCallsField.getInt(dst1));
            assertEquals(1, setCallsField.getInt(dst2));
            assertEquals(2, tailVersionField.getInt(dstSet));

            // Switching -0.0f -> +0.0f and nanPayloadA -> nanPayloadB must trigger writes on dst1 and dst2 only.
            paramSetValue.invoke(src1, +0.0f);
            paramSetValue.invoke(src2, nanPayloadB);
            setValuesById.invoke(dstSet, srcSet);
            assertEquals(1, setCallsField.getInt(dst0));
            assertEquals(2, setCallsField.getInt(dst1));
            assertEquals(2, setCallsField.getInt(dst2));
            assertEquals(Float.floatToRawIntBits(+0.0f), Float.floatToRawIntBits((float) paramGetValue.invoke(dst1)));
            assertEquals(
                    Float.floatToRawIntBits(nanPayloadB), Float.floatToRawIntBits((float) paramGetValue.invoke(dst2)));
            assertEquals(3, tailVersionField.getInt(dstSet));

            // Identical raw bits again -> 0 writes, tailVersion still increments.
            setValuesById.invoke(dstSet, srcSet);
            assertEquals(1, setCallsField.getInt(dst0));
            assertEquals(2, setCallsField.getInt(dst1));
            assertEquals(2, setCallsField.getInt(dst2));
            assertEquals(4, tailVersionField.getInt(dstSet));
        } finally {
            AnimationBakingBridge.exitBakeSession(token);
        }

        // Outside baking: native path always invokes dst.setValue(float) even for identical bits.
        setValueByGuid.invoke(dstSet, srcSet);
        assertEquals(2, setCallsField.getInt(dst0));
        assertEquals(3, setCallsField.getInt(dst1));
        assertEquals(3, setCallsField.getInt(dst2));
        assertEquals(5, tailVersionField.getInt(dstSet));
    }

    @Test
    void wovenParameterSetContainsNoFloatArrayAllocationNoDirtyBridgeCallAndNoEarlyReturn() throws Exception {
        final AnimationBakingTarget target =
                AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();
        final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {};
        final ProtectionDomain domain =
                new ProtectionDomain(new CodeSource(fakeHostJar.toUri().toURL(), (Certificate[]) null), null);
        final AnimationBakingTransformer transformer =
                new AnimationBakingTransformer(loader, fakeHostJar, compiledHostClasses, target);

        final String owner = AnimationBakingTarget.PARAMETER_SET_OWNER;
        final byte[] original = compiledHostClasses.get(owner);
        final byte[] patched = transformer.transform(loader, owner, null, domain, original);
        assertNotNull(patched);
        assertEquals(AnimationBakingTransformer.Outcome.PATCHED, transformer.outcome());

        final Map<String, Integer> returnCounts = new LinkedHashMap<>();
        final Map<String, Integer> rawBitsCalls = new LinkedHashMap<>();
        final boolean[] sawFloatNewArray = {false};
        final boolean[] sawDirtyBridgeSlot = {false};

        new ClassReader(patched)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!AnimationBakingTarget.PARAM_SET_COPY_DESCRIPTOR.equals(descriptor)
                                        || (!AnimationBakingTarget.PARAM_SET_COPY_BY_GUID_METHOD.equals(name)
                                                && !AnimationBakingTarget.PARAM_SET_COPY_BY_ID_METHOD.equals(name))) {
                                    return null;
                                }
                                returnCounts.put(name, 0);
                                rawBitsCalls.put(name, 0);
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitIntInsn(final int opcode, final int operand) {
                                        if (opcode == Opcodes.NEWARRAY && operand == Opcodes.T_FLOAT) {
                                            sawFloatNewArray[0] = true;
                                        }
                                    }

                                    @Override
                                    public void visitLdcInsn(final Object value) {
                                        if (AnimationBakingBridge.SLOT_COMPUTE_DIRTY_FLOAT_PARAMETERS.equals(value)
                                                || (value instanceof org.objectweb.asm.ConstantDynamic condy
                                                        && condy.getName().contains("computeDirtyFloatParameters"))) {
                                            sawDirtyBridgeSlot[0] = true;
                                        }
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String callOwner,
                                            final String callName,
                                            final String callDesc,
                                            final boolean isInterface) {
                                        if (opcode == Opcodes.INVOKESTATIC
                                                && "java/lang/Float".equals(callOwner)
                                                && "floatToRawIntBits".equals(callName)
                                                && "(F)I".equals(callDesc)) {
                                            rawBitsCalls.merge(name, 1, Integer::sum);
                                        }
                                    }

                                    @Override
                                    public void visitInsn(final int opcode) {
                                        if (opcode == Opcodes.RETURN) {
                                            returnCounts.merge(name, 1, Integer::sum);
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

        assertFalse(sawFloatNewArray[0], "Woven CParameterSet must not emit NEWARRAY T_FLOAT");
        assertFalse(
                sawDirtyBridgeSlot[0], "Woven CParameterSet must not reference SLOT_COMPUTE_DIRTY_FLOAT_PARAMETERS");
        assertEquals(
                1,
                returnCounts.get(AnimationBakingTarget.PARAM_SET_COPY_BY_GUID_METHOD),
                "setValue must retain a single native tail RETURN with no early head RETURN");
        assertEquals(
                1,
                returnCounts.get(AnimationBakingTarget.PARAM_SET_COPY_BY_ID_METHOD),
                "setValuesById must retain a single native tail RETURN with no early head RETURN");
        assertEquals(2, rawBitsCalls.get(AnimationBakingTarget.PARAM_SET_COPY_BY_GUID_METHOD));
        assertEquals(2, rawBitsCalls.get(AnimationBakingTarget.PARAM_SET_COPY_BY_ID_METHOD));
    }

    @Test
    void failClosedWhenParameterSetLacksParameterSetValueCallSite() throws Exception {
        final Map<String, byte[]> brokenParamSetClasses = compileSyntheticParameterSetWithoutWriteCallSite(
                sharedTempDir.resolve("src-broken-paramset"), sharedTempDir.resolve("out-broken-paramset"));
        final String owner = AnimationBakingTarget.PARAMETER_SET_OWNER;
        final byte[] brokenBytes = brokenParamSetClasses.get(owner);
        assertNotNull(brokenBytes);

        final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {};
        final ProtectionDomain validDomain =
                new ProtectionDomain(new CodeSource(fakeHostJar.toUri().toURL(), (Certificate[]) null), null);
        final AnimationBakingTarget target =
                AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();
        final AnimationBakingTransformer transformer =
                new AnimationBakingTransformer(loader, fakeHostJar, brokenParamSetClasses, target);

        assertNull(transformer.transform(loader, owner, null, validDomain, brokenBytes));
        assertEquals(AnimationBakingTransformer.Outcome.SHAPE_REJECTED, transformer.outcome());
    }

    private static Object[] createParameterSetPair(final ClassLoader loader) throws Exception {
        final Class<?> guidClass = loader.loadClass("com.live2d.type.CParameterGuid");
        final Class<?> idClass = loader.loadClass("com.live2d.cubism.doc.model.id.CParameterId");
        final Class<?> paramClass = loader.loadClass("com.live2d.cubism.doc.model.param.CParameter");
        final Class<?> paramSetClass = loader.loadClass("com.live2d.cubism.doc.model.param.CParameterSet");

        final Object dstSet = paramSetClass.getDeclaredConstructor().newInstance();
        final Object srcSet = paramSetClass.getDeclaredConstructor().newInstance();
        final Object g0 = guidClass.getDeclaredConstructor(String.class).newInstance("G0");
        final Object g1 = guidClass.getDeclaredConstructor(String.class).newInstance("G1");
        final Object g2 = guidClass.getDeclaredConstructor(String.class).newInstance("G2");
        final Object i0 = idClass.getDeclaredConstructor(String.class).newInstance("P0");
        final Object i1 = idClass.getDeclaredConstructor(String.class).newInstance("P1");
        final Object i2 = idClass.getDeclaredConstructor(String.class).newInstance("P2");

        final Constructor<?> paramCtor = paramClass.getDeclaredConstructor(guidClass, idClass, float.class);
        final Object dst0 = paramCtor.newInstance(g0, i0, 0.0f);
        final Object dst1 = paramCtor.newInstance(g1, i1, 0.0f);
        final Object dst2 = paramCtor.newInstance(g2, i2, 0.0f);
        final Object src0 = paramCtor.newInstance(g0, i0, 1.25f);
        final Object src1 = paramCtor.newInstance(g1, i1, -3.5f);
        final Object src2 = paramCtor.newInstance(g2, i2, 7.75f);

        final Method addParam = paramSetClass.getDeclaredMethod("add", paramClass);
        addParam.invoke(dstSet, dst0);
        addParam.invoke(dstSet, dst1);
        addParam.invoke(dstSet, dst2);
        addParam.invoke(srcSet, src0);
        addParam.invoke(srcSet, src1);
        addParam.invoke(srcSet, src2);
        return new Object[] {dstSet, srcSet, dst0, dst1, dst2, src0, src1, src2};
    }

    private static void invokeCopy(
            final ClassLoader loader, final Object dstSet, final Object srcSet, final boolean byGuid) throws Exception {
        final Class<?> paramSetClass = loader.loadClass("com.live2d.cubism.doc.model.param.CParameterSet");
        final Method copyMethod = paramSetClass.getDeclaredMethod(byGuid ? "setValue" : "setValuesById", paramSetClass);
        copyMethod.invoke(dstSet, srcSet);
    }

    private static void setParamValue(final ClassLoader loader, final Object param, final float value)
            throws Exception {
        final Class<?> paramClass = loader.loadClass("com.live2d.cubism.doc.model.param.CParameter");
        paramClass.getDeclaredMethod("setValue", float.class).invoke(param, value);
    }

    private static void assertParameterSetsBitIdentical(
            final ClassLoader stockLoader,
            final Object stockDstSet,
            final ClassLoader wovenLoader,
            final Object wovenDstSet,
            final int expectedTailVersion)
            throws Exception {
        final Class<?> stockSetClass = stockLoader.loadClass("com.live2d.cubism.doc.model.param.CParameterSet");
        final Class<?> wovenSetClass = wovenLoader.loadClass("com.live2d.cubism.doc.model.param.CParameterSet");
        final Class<?> stockParamClass = stockLoader.loadClass("com.live2d.cubism.doc.model.param.CParameter");
        final Class<?> wovenParamClass = wovenLoader.loadClass("com.live2d.cubism.doc.model.param.CParameter");

        final int stockTail = stockSetClass.getField("tailVersion").getInt(stockDstSet);
        final int wovenTail = wovenSetClass.getField("tailVersion").getInt(wovenDstSet);
        assertEquals(expectedTailVersion, stockTail);
        assertEquals(stockTail, wovenTail, "Woven CParameterSet must preserve native tail version increments");

        final List<?> stockParams =
                (List<?>) stockSetClass.getDeclaredMethod("getParameters").invoke(stockDstSet);
        final List<?> wovenParams =
                (List<?>) wovenSetClass.getDeclaredMethod("getParameters").invoke(wovenDstSet);
        assertEquals(stockParams.size(), wovenParams.size());
        final Method stockGet = stockParamClass.getDeclaredMethod("getValue");
        final Method wovenGet = wovenParamClass.getDeclaredMethod("getValue");
        for (int i = 0; i < stockParams.size(); i++) {
            final float stockVal = (float) stockGet.invoke(stockParams.get(i));
            final float wovenVal = (float) wovenGet.invoke(wovenParams.get(i));
            assertEquals(
                    Float.floatToRawIntBits(stockVal),
                    Float.floatToRawIntBits(wovenVal),
                    "Bitwise float mismatch at parameter index " + i);
        }
    }

    private record BakeOutput(
            double[] keyframes,
            int headerPaints,
            int graphPaints,
            int viewportDisplays,
            int headerFlushes,
            int graphFlushes,
            int viewportFlushes) {}

    private static final class HostHarness {
        private final ClassLoader loader;
        private final Object appCtrl;
        private final Object headerPanel;
        private final Object graphEditor;
        private final Object viewportWrapper;
        private final Object viewportPanel;
        private final Object groupTrack;
        private final Object bakeRunner;
        private final Class<?> commandsClass;

        private HostHarness(final ClassLoader loader) throws Exception {
            this.loader = loader;
            final Class<?> appCtrlClass = loader.loadClass("com.live2d.cubism.CEAppCtrl");
            final Class<?> headerClass = loader.loadClass(
                    "com.live2d.cubism.view.palette.timeline.insidePanel.headerPanel.HeaderRowEditPanel");
            final Class<?> graphClass =
                    loader.loadClass("com.live2d.cubism.view.palette.timeline.insidePanel.graphEditor.GraphEditor");
            final Class<?> viewportWrapperClass =
                    loader.loadClass("com.live2d.graphics3d.view.glWrapper.GLJPanelWrapper");
            final Class<?> viewportClass = loader.loadClass("com.live2d.graphics3d.view.glWrapper.GLJPanelWrapper$c");
            final Class<?> groupClass =
                    loader.loadClass("com.live2d.cubism.doc.animation.movie.track.CMvTrack_Group_Instance");
            final Class<?> runnerClass = loader.loadClass("com.live2d.cubism.testfixture.BakeRunner");
            this.commandsClass = loader.loadClass("com.live2d.cubism.appCtrlImpl.a");

            this.headerPanel = headerClass.getDeclaredConstructor().newInstance();
            this.graphEditor = graphClass.getDeclaredConstructor().newInstance();
            this.viewportWrapper = viewportWrapperClass.getDeclaredConstructor().newInstance();
            this.viewportPanel =
                    viewportClass.getDeclaredConstructor(viewportWrapperClass).newInstance(viewportWrapper);
            this.groupTrack = groupClass.getDeclaredConstructor().newInstance();
            final Constructor<?> runnerCtor =
                    runnerClass.getDeclaredConstructor(groupClass, headerClass, graphClass, viewportClass);
            this.bakeRunner = runnerCtor.newInstance(groupTrack, headerPanel, graphEditor, viewportPanel);
            this.appCtrl = appCtrlClass.getDeclaredConstructor(runnerClass).newInstance(bakeRunner);
        }

        static HostHarness unwoven(final Map<String, byte[]> classes) throws Exception {
            return new HostHarness(new MemoryClassLoader(classes, null, null));
        }

        static HostHarness woven(final Map<String, byte[]> classes, final Path artifact) throws Exception {
            final AnimationBakingTarget target =
                    AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();
            final ProtectionDomain domain =
                    new ProtectionDomain(new CodeSource(artifact.toUri().toURL(), (Certificate[]) null), null);
            final MemoryClassLoader loader = new MemoryClassLoader(classes, null, domain);
            final AnimationBakingTransformer transformer =
                    new AnimationBakingTransformer(loader, artifact, classes, target);
            loader.setTransformer(transformer);
            return new HostHarness(loader);
        }

        BakeOutput runPhysicsBake(
                final int frames, final int paramCount, final int physicsSubsteps, final int cancelAtFrame)
                throws Exception {
            final Method configure = bakeRunner
                    .getClass()
                    .getDeclaredMethod("configureBake", int.class, int.class, int.class, int.class, int.class);
            configure.invoke(bakeRunner, frames, paramCount, physicsSubsteps, cancelAtFrame, -1);

            final Method bakePhysics = commandsClass.getDeclaredMethod("h", appCtrl.getClass());
            bakePhysics.invoke(null, appCtrl);
            return collectOutput();
        }

        BakeOutput runMotionSyncBake(
                final int frames, final int paramCount, final int physicsSubsteps, final int formAnimFrame)
                throws Exception {
            final Method configure = bakeRunner
                    .getClass()
                    .getDeclaredMethod("configureBake", int.class, int.class, int.class, int.class, int.class);
            configure.invoke(bakeRunner, frames, paramCount, physicsSubsteps, NO_CANCELLATION, formAnimFrame);

            final Method bakeMotionSync = commandsClass.getDeclaredMethod("g", appCtrl.getClass());
            bakeMotionSync.invoke(null, appCtrl);
            return collectOutput();
        }

        void triggerUiRepaintsOnce() throws Exception {
            final Class<?> uiGraphicsClass =
                    headerPanel.getClass().getClassLoader().loadClass("com.live2d.ui.g");
            final Class<?> glAutoDrawableClass =
                    viewportPanel.getClass().getClassLoader().loadClass("com.jogamp.opengl.GLAutoDrawable");
            headerPanel
                    .getClass()
                    .getDeclaredMethod("paint_exe", uiGraphicsClass)
                    .invoke(headerPanel, new Object[] {null});
            graphEditor
                    .getClass()
                    .getDeclaredMethod("paint_exe", uiGraphicsClass)
                    .invoke(graphEditor, new Object[] {null});
            viewportPanel
                    .getClass()
                    .getDeclaredMethod("display", glAutoDrawableClass)
                    .invoke(viewportPanel, new Object[] {null});
        }

        int readIntField(final Object target, final String fieldName) throws Exception {
            final Field f = target.getClass().getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.getInt(target);
        }

        private BakeOutput collectOutput() throws Exception {
            final Field kfField = bakeRunner.getClass().getDeclaredField("bakedKeyframes");
            final double[] keyframes = (double[]) kfField.get(bakeRunner);
            return new BakeOutput(
                    keyframes.clone(),
                    readIntField(headerPanel, "paintCount"),
                    readIntField(graphEditor, "paintCount"),
                    readIntField(viewportPanel, "displayCount"),
                    readIntField(headerPanel, "repaintCount"),
                    readIntField(graphEditor, "repaintCount"),
                    readIntField(viewportWrapper, "repaintCount"));
        }
    }

    private static final class MemoryClassLoader extends ClassLoader {
        private final Map<String, byte[]> rawClasses;
        private final ProtectionDomain domain;
        private AnimationBakingTransformer transformer;

        MemoryClassLoader(
                final Map<String, byte[]> rawClasses,
                final AnimationBakingTransformer transformer,
                final ProtectionDomain domain) {
            super(AnimationBakingFixtureHostTest.class.getClassLoader());
            this.rawClasses = rawClasses;
            this.transformer = transformer;
            this.domain = domain;
        }

        void setTransformer(final AnimationBakingTransformer transformer) {
            this.transformer = transformer;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    final String internal = name.replace('.', '/');
                    if (rawClasses.containsKey(internal)) {
                        loaded = findClass(name);
                    } else {
                        loaded = super.loadClass(name, false);
                    }
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            byte[] bytes = rawClasses.get(internal);
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            if (transformer != null) {
                final byte[] transformed = transformer.transform(this, internal, null, domain, bytes);
                if (transformed != null) {
                    bytes = transformed;
                }
            }
            return defineClass(name, bytes, 0, bytes.length, domain);
        }

        @Override
        public URL getResource(final String name) {
            return super.getResource(name);
        }
    }

    private static Map<String, byte[]> compileSyntheticCubismClasses(final Path srcDir, final Path outDir)
            throws IOException {
        Files.createDirectories(srcDir);
        Files.createDirectories(outDir);

        final Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com/live2d/cubism/CEAppCtrl.java", """
                package com.live2d.cubism;
                import com.live2d.cubism.testfixture.BakeRunner;
                public final class CEAppCtrl {
                    public final BakeRunner runner;
                    public CEAppCtrl(BakeRunner runner) { this.runner = runner; }
                }
                """);
        sources.put("com/live2d/cubism/appCtrlImpl/a.java", """
                package com.live2d.cubism.appCtrlImpl;
                import com.live2d.cubism.CEAppCtrl;
                public final class a {
                    public static void h(CEAppCtrl ctrl) {
                        ctrl.runner.executeBakeLoop();
                    }
                    public static void g(CEAppCtrl ctrl) {
                        ctrl.runner.executeBakeLoop();
                    }
                }
                """);
        sources.put("com/live2d/ui/g.java", """
                package com.live2d.ui;
                public final class g {}
                """);
        sources.put("com/jogamp/opengl/GLAutoDrawable.java", """
                package com.jogamp.opengl;
                public interface GLAutoDrawable {}
                """);
        sources.put("com/live2d/cubism/view/context/CEViewContext.java", """
                package com.live2d.cubism.view.context;
                public final class CEViewContext {}
                """);
        sources.put("com/live2d/cubism/doc/animation/movie/core/a.java", """
                package com.live2d.cubism.doc.animation.movie.core;
                public final class a {}
                """);
        sources.put("com/live2d/cubism/doc/animation/movie/track/F.java", """
                package com.live2d.cubism.doc.animation.movie.track;
                public final class F {}
                """);
        sources.put("kotlin/jvm/functions/Function1.java", """
                package kotlin.jvm.functions;
                public interface Function1<P1, R> {}
                """);
        sources.put("com/live2d/cubism/view/palette/timeline/insidePanel/headerPanel/HeaderRowEditPanel.java", """
                package com.live2d.cubism.view.palette.timeline.insidePanel.headerPanel;
                public final class HeaderRowEditPanel {
                    public int paintCount;
                    public int repaintCount;
                    public double paintSink;
                    public void paint_exe(com.live2d.ui.g g) {
                        paintCount++;
                        double acc = paintSink;
                        for (int i = 0; i < 2000; i++) {
                            acc = acc * 0.999 + Math.sin(i * 0.01);
                        }
                        paintSink = acc;
                    }
                    public void repaint() {
                        repaintCount++;
                    }
                }
                """);
        sources.put("com/live2d/cubism/view/palette/timeline/insidePanel/graphEditor/GraphEditor.java", """
                package com.live2d.cubism.view.palette.timeline.insidePanel.graphEditor;
                public final class GraphEditor {
                    public int paintCount;
                    public int repaintCount;
                    public double paintSink;
                    public void paint_exe(com.live2d.ui.g g) {
                        paintCount++;
                        double acc = paintSink;
                        for (int i = 0; i < 2000; i++) {
                            acc = acc * 0.999 + Math.cos(i * 0.01);
                        }
                        paintSink = acc;
                    }
                    public void repaint() {
                        repaintCount++;
                    }
                }
                """);
        sources.put("com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper.java", """
                package com.live2d.graphics3d.view.glWrapper;
                public final class GLJPanelWrapper {
                    public int repaintCount;
                    public void repaint() {
                        repaintCount++;
                    }
                    public static final class c {
                        public final GLJPanelWrapper a;
                        public int displayCount;
                        public double renderSink;
                        public c(GLJPanelWrapper wrapper) {
                            this.a = wrapper;
                        }
                        public void display(com.jogamp.opengl.GLAutoDrawable drawable) {
                            displayCount++;
                            double acc = renderSink;
                            for (int i = 0; i < 2000; i++) {
                                acc = acc * 0.999 + Math.sin(i * 0.02);
                            }
                            renderSink = acc;
                        }
                    }
                }
                """);
        sources.put("com/live2d/cubism/doc/animation/movie/track/CMvTrack_Group_Instance.java", """
                package com.live2d.cubism.doc.animation.movie.track;
                public final class CMvTrack_Group_Instance {
                    public int formAnimCount;
                    public void updateTrackInstance_testImpl_forFA(
                            com.live2d.cubism.view.context.CEViewContext viewContext,
                            com.live2d.cubism.doc.animation.movie.core.a core,
                            com.live2d.cubism.doc.animation.movie.track.F trackState,
                            kotlin.jvm.functions.Function1<?, ?> f1,
                            kotlin.jvm.functions.Function1<?, ?> f2) {
                        formAnimCount++;
                    }
                }
                """);
        sources.put("com/live2d/type/CParameterGuid.java", """
                package com.live2d.type;
                public final class CParameterGuid {
                    public final String value;
                    public CParameterGuid(String value) { this.value = value; }
                }
                """);
        sources.put("com/live2d/cubism/doc/model/id/CParameterId.java", """
                package com.live2d.cubism.doc.model.id;
                public final class CParameterId {
                    public final String value;
                    public CParameterId(String value) { this.value = value; }
                }
                """);
        sources.put("com/live2d/cubism/doc/model/id/CAttrId.java", """
                package com.live2d.cubism.doc.model.id;
                public final class CAttrId {
                    public final String value;
                    public CAttrId(String value) { this.value = value; }
                }
                """);
        sources.put("com/live2d/cubism/doc/model/param/CParameterSource.java", """
                package com.live2d.cubism.doc.model.param;
                public final class CParameterSource {
                    public final String id;
                    public CParameterSource(String id) { this.id = id; }
                }
                """);
        sources.put("com/live2d/cubism/doc/model/param/CParameter.java", """
                package com.live2d.cubism.doc.model.param;
                import com.live2d.cubism.doc.model.id.CParameterId;
                import com.live2d.type.CParameterGuid;
                public final class CParameter {
                    private final CParameterGuid guid;
                    private final CParameterId id;
                    private float value;
                    public int setValueCalls;
                    public CParameter(CParameterGuid guid, CParameterId id, float value) {
                        this.guid = guid;
                        this.id = id;
                        this.value = value;
                    }
                    public CParameterGuid getGuid() { return guid; }
                    public CParameterId getId() { return id; }
                    public float getValue() { return value; }
                    public void setValue(float v) {
                        this.value = v;
                        this.setValueCalls++;
                    }
                }
                """);
        sources.put("com/live2d/cubism/doc/model/param/CParameterSet.java", """
                package com.live2d.cubism.doc.model.param;
                import com.live2d.cubism.doc.model.id.CParameterId;
                import com.live2d.type.CParameterGuid;
                import java.util.ArrayList;
                import java.util.HashMap;
                import java.util.List;
                import java.util.Map;
                public final class CParameterSet {
                    private final List<CParameter> params = new ArrayList<>();
                    private final Map<CParameterGuid, CParameter> byGuid = new HashMap<>();
                    private final Map<CParameterId, CParameter> byId = new HashMap<>();
                    public int tailVersion;
                    public void add(CParameter p) {
                        params.add(p);
                        byGuid.put(p.getGuid(), p);
                        byId.put(p.getId(), p);
                    }
                    public List<CParameter> getParameters() { return params; }
                    public CParameter get(CParameterGuid guid) { return byGuid.get(guid); }
                    public CParameter get(CParameterId id) { return byId.get(id); }
                    public void setValue(CParameterSet source) {
                        for (CParameter dst : getParameters()) {
                            CParameter src = source.get(dst.getGuid());
                            if (src != null) {
                                dst.setValue(src.getValue());
                            }
                        }
                        tailVersion++;
                    }
                    public void setValuesById(CParameterSet source) {
                        for (CParameter dst : getParameters()) {
                            CParameter src = source.get(dst.getId());
                            if (src != null) {
                                dst.setValue(src.getValue());
                            }
                        }
                        tailVersion++;
                    }
                }
                """);
        sources.put("jp/noids/framework/ID.java", """
                package jp.noids.framework;
                public final class ID {
                    public static final class Param {
                        public final String value;
                        public Param(String value) { this.value = value; }
                    }
                }
                """);
        sources.put("com/live2d/cubism/doc/animation/movie/effect/attr/ICMvAttr.java", """
                package com.live2d.cubism.doc.animation.movie.effect.attr;
                public interface ICMvAttr {}
                """);
        sources.put("com/live2d/cubism/doc/animation/movie/effect/attr/CMvAttrF.java", """
                package com.live2d.cubism.doc.animation.movie.effect.attr;
                public final class CMvAttrF implements ICMvAttr {
                    public final String name;
                    public CMvAttrF(String name) { this.name = name; }
                }
                """);
        sources.put("com/live2d/cubism/doc/animation/movie/effect/CMvEffect_Live2DParameter.java", """
                package com.live2d.cubism.doc.animation.movie.effect;
                import com.live2d.cubism.doc.animation.movie.effect.attr.CMvAttrF;
                import com.live2d.cubism.doc.model.param.CParameterSource;
                import java.util.HashMap;
                import java.util.Map;
                import jp.noids.framework.ID;
                public final class CMvEffect_Live2DParameter {
                    private final Map<CParameterSource, CMvAttrF> bySource = new HashMap<>();
                    private final Map<ID.Param, CMvAttrF> byId = new HashMap<>();
                    public int sourceScanCount;
                    public int idScanCount;
                    public void register(CParameterSource src, ID.Param id, CMvAttrF attr) {
                        bySource.put(src, attr);
                        byId.put(id, attr);
                    }
                    public CMvAttrF getAttrByParamId(CParameterSource src) {
                        sourceScanCount++;
                        return bySource.get(src);
                    }
                    public CMvAttrF getForID(ID.Param id) {
                        idScanCount++;
                        return byId.get(id);
                    }
                }
                """);
        sources.put("com/live2d/cubism/doc/animation/movie/track/CMvEffectManager.java", """
                package com.live2d.cubism.doc.animation.movie.track;
                import com.live2d.cubism.doc.animation.movie.effect.attr.CMvAttrF;
                import com.live2d.cubism.doc.animation.movie.effect.attr.ICMvAttr;
                import com.live2d.cubism.doc.model.id.CAttrId;
                import java.util.HashMap;
                import java.util.Map;
                public final class CMvEffectManager {
                    private final Map<CAttrId, ICMvAttr> attrs = new HashMap<>();
                    public int attrScanCount;
                    public void register(CAttrId id, CMvAttrF attr) {
                        attrs.put(id, attr);
                    }
                    public ICMvAttr getAttr(CAttrId id) {
                        attrScanCount++;
                        return attrs.get(id);
                    }
                }
                """);
        sources.put("com/live2d/cubism/testfixture/BakeRunner.java", """
                package com.live2d.cubism.testfixture;
                import com.live2d.cubism.doc.animation.movie.track.CMvTrack_Group_Instance;
                import com.live2d.cubism.view.palette.timeline.insidePanel.graphEditor.GraphEditor;
                import com.live2d.cubism.view.palette.timeline.insidePanel.headerPanel.HeaderRowEditPanel;
                import com.live2d.graphics3d.view.glWrapper.GLJPanelWrapper;
                import java.util.concurrent.CancellationException;
                public final class BakeRunner {
                    private final CMvTrack_Group_Instance groupTrack;
                    private final HeaderRowEditPanel headerPanel;
                    private final GraphEditor graphEditor;
                    private final GLJPanelWrapper.c viewportPanel;

                    private int frames;
                    private int paramCount;
                    private int physicsSubsteps;
                    private int cancelAtFrame = -1;
                    private int formAnimFrame = -1;
                    public double[] bakedKeyframes = new double[0];

                    public BakeRunner(
                            CMvTrack_Group_Instance groupTrack,
                            HeaderRowEditPanel headerPanel,
                            GraphEditor graphEditor,
                            GLJPanelWrapper.c viewportPanel) {
                        this.groupTrack = groupTrack;
                        this.headerPanel = headerPanel;
                        this.graphEditor = graphEditor;
                        this.viewportPanel = viewportPanel;
                    }

                    public void configureBake(
                            int frames, int paramCount, int physicsSubsteps, int cancelAtFrame, int formAnimFrame) {
                        this.frames = frames;
                        this.paramCount = paramCount;
                        this.physicsSubsteps = physicsSubsteps;
                        this.cancelAtFrame = cancelAtFrame;
                        this.formAnimFrame = formAnimFrame;
                        this.groupTrack.formAnimCount = 0;
                        this.headerPanel.paintCount = 0;
                        this.headerPanel.repaintCount = 0;
                        this.graphEditor.paintCount = 0;
                        this.graphEditor.repaintCount = 0;
                        this.viewportPanel.displayCount = 0;
                        if (this.viewportPanel.a != null) {
                            this.viewportPanel.a.repaintCount = 0;
                        }
                    }

                    public void executeBakeLoop() {
                        bakedKeyframes = new double[frames * paramCount];
                        float[] velocity = new float[paramCount];
                        float[] position = new float[paramCount];
                        float dt = 1.0f / (60.0f * physicsSubsteps);

                        for (int frame = 0; frame < frames; frame++) {
                            if (cancelAtFrame >= 0 && frame == cancelAtFrame) {
                                throw new CancellationException("User cancelled baking at frame " + frame);
                            }
                            if (formAnimFrame >= 0 && frame == formAnimFrame) {
                                groupTrack.updateTrackInstance_testImpl_forFA(null, null, null, null, null);
                            }
                            for (int p = 0; p < paramCount; p++) {
                                float pos = position[p];
                                float vel = velocity[p];
                                float targetInput = (float) Math.sin((frame + p) * 0.05d);
                                for (int s = 0; s < physicsSubsteps; s++) {
                                    float force = (targetInput - pos) * 12.5f - vel * 1.75f;
                                    vel = vel + force * dt;
                                    pos = pos + vel * dt;
                                }
                                position[p] = pos;
                                velocity[p] = vel;
                                bakedKeyframes[frame * paramCount + p] = (double) pos;
                            }
                            headerPanel.paint_exe(null);
                            graphEditor.paint_exe(null);
                            viewportPanel.display(null);
                        }
                    }
                }
                """);

        final List<Path> javaFiles = new ArrayList<>();
        for (final Map.Entry<String, String> entry : sources.entrySet()) {
            final Path file = srcDir.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.getValue(), StandardCharsets.UTF_8);
            javaFiles.add(file);
        }

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK compiler must be available for fixture-host tests");
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            final List<String> options = List.of("-d", outDir.toString(), "--release", "17");
            final Boolean compiled = compiler.getTask(
                            null, fileManager, null, options, null, fileManager.getJavaFileObjectsFromPaths(javaFiles))
                    .call();
            assertTrue(Boolean.TRUE.equals(compiled), "Synthetic Cubism fixture classes must compile cleanly");
        }

        final Map<String, byte[]> classes = new HashMap<>();
        try (var stream = Files.walk(outDir)) {
            for (final Path path :
                    stream.filter(p -> p.toString().endsWith(".class")).toList()) {
                final String rel = outDir.relativize(path).toString().replace('\\', '/');
                final String internal = rel.substring(0, rel.length() - ".class".length());
                classes.put(internal, Files.readAllBytes(path));
            }
        }
        return Map.copyOf(classes);
    }

    private static Map<String, byte[]> compileSyntheticViewportWithoutCanvasField(final Path srcDir, final Path outDir)
            throws IOException {
        Files.createDirectories(srcDir);
        Files.createDirectories(outDir);

        final Path file = srcDir.resolve("com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                package com.live2d.graphics3d.view.glWrapper;
                public final class GLJPanelWrapper {
                    public static final class c {
                        public void display() {}
                    }
                }
                """, StandardCharsets.UTF_8);

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK compiler must be available for fixture-host tests");
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            final List<String> options = List.of("-d", outDir.toString(), "--release", "17");
            final Boolean compiled = compiler.getTask(
                            null,
                            fileManager,
                            null,
                            options,
                            null,
                            fileManager.getJavaFileObjectsFromPaths(List.of(file)))
                    .call();
            assertTrue(Boolean.TRUE.equals(compiled), "Synthetic broken viewport class must compile cleanly");
        }

        final Map<String, byte[]> classes = new HashMap<>();
        try (var stream = Files.walk(outDir)) {
            for (final Path path :
                    stream.filter(p -> p.toString().endsWith(".class")).toList()) {
                final String rel = outDir.relativize(path).toString().replace('\\', '/');
                final String internal = rel.substring(0, rel.length() - ".class".length());
                classes.put(internal, Files.readAllBytes(path));
            }
        }
        return Map.copyOf(classes);
    }

    private static Map<String, byte[]> compileSyntheticParameterSetWithoutWriteCallSite(
            final Path srcDir, final Path outDir) throws IOException {
        Files.createDirectories(srcDir);
        Files.createDirectories(outDir);

        final Path file = srcDir.resolve("com/live2d/cubism/doc/model/param/CParameterSet.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                package com.live2d.cubism.doc.model.param;
                public final class CParameterSet {
                    public void setValue(CParameterSet source) {}
                    public void setValuesById(CParameterSet source) {}
                }
                """, StandardCharsets.UTF_8);

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK compiler must be available for fixture-host tests");
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            final List<String> options = List.of("-d", outDir.toString(), "--release", "17");
            final Boolean compiled = compiler.getTask(
                            null,
                            fileManager,
                            null,
                            options,
                            null,
                            fileManager.getJavaFileObjectsFromPaths(List.of(file)))
                    .call();
            assertTrue(Boolean.TRUE.equals(compiled), "Synthetic broken CParameterSet must compile cleanly");
        }

        final Map<String, byte[]> classes = new HashMap<>();
        try (var stream = Files.walk(outDir)) {
            for (final Path path :
                    stream.filter(p -> p.toString().endsWith(".class")).toList()) {
                final String rel = outDir.relativize(path).toString().replace('\\', '/');
                final String internal = rel.substring(0, rel.length() - ".class".length());
                classes.put(internal, Files.readAllBytes(path));
            }
        }
        return Map.copyOf(classes);
    }

    private static void invokeTrackGroupUpdateForFa(final Object groupTrack) throws Exception {
        final ClassLoader loader = groupTrack.getClass().getClassLoader();
        final Method method = groupTrack
                .getClass()
                .getDeclaredMethod(
                        "updateTrackInstance_testImpl_forFA",
                        loader.loadClass("com.live2d.cubism.view.context.CEViewContext"),
                        loader.loadClass("com.live2d.cubism.doc.animation.movie.core.a"),
                        loader.loadClass("com.live2d.cubism.doc.animation.movie.track.F"),
                        loader.loadClass("kotlin.jvm.functions.Function1"),
                        loader.loadClass("kotlin.jvm.functions.Function1"));
        method.invoke(groupTrack, null, null, null, null, null);
    }
}
