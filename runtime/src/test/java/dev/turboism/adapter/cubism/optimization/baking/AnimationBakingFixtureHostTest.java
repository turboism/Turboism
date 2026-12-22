package dev.turboism.adapter.cubism.optimization.baking;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics2D;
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
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end bytecode weaving, IEEE-754 parity, repaint suppression, cancellation safety,
 * fail-closed contract, and before-and-after benchmark verification for animation baking
 * acceleration.
 */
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

        // Bake-scoped lookup cache eliminated repeated linear scans.
        assertEquals(180 * 48, stockOut.trackLinearScans);
        assertEquals(180 * 48, stockOut.curveLinearScans);
        assertEquals(
                48,
                wovenOut.trackLinearScans,
                "Track lookup scan should run once per parameter per bake; snapshot="
                        + AnimationBakingBridge.snapshot());
        assertEquals(48, wovenOut.curveLinearScans, "Curve builder lookup scan should run once per parameter per bake");
        assertFalse(AnimationBakingBridge.isBakingActive());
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
    void sceneBakePropagatesDirtyParametersAndForcesFullEvaluationOnFormAnimationOrStructureChange() throws Exception {
        final HostHarness stock = HostHarness.unwoven(compiledHostClasses);
        final HostHarness woven = HostHarness.woven(compiledHostClasses, fakeHostJar);

        final BakeOutput stockOut = stock.runSceneBake(120, 40, 40, 80);
        final BakeOutput wovenOut = woven.runSceneBake(120, 40, 40, 80);

        // Exact IEEE-754 parity across the entire scene bake including form-animation and structural change frames.
        assertEquals(stockOut.keyframes.length, wovenOut.keyframes.length);
        for (int i = 0; i < stockOut.keyframes.length; i++) {
            assertEquals(
                    Double.doubleToRawLongBits(stockOut.keyframes[i]),
                    Double.doubleToRawLongBits(wovenOut.keyframes[i]),
                    "Scene bake mismatch at index " + i);
        }

        // Stock evaluates all parameters on every frame; accelerated path evaluates only dirty parameters
        // except on frame 0, form-animation frame (40), and structural-change frame (80).
        assertEquals(120, stockOut.fullEvaluations);
        assertEquals(
                3, wovenOut.fullEvaluations, "Only frame 0, form-animation frame, and structural frame need full eval");
        assertTrue(wovenOut.dirtyParameterEvaluations < stockOut.dirtyParameterEvaluations / 3);
        assertEquals(0, wovenOut.headerPaints);
        assertEquals(1, wovenOut.headerFlushes);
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
        assertNull(transformer.transform(expectedLoader, owner, null, validDomain, patched));
        assertEquals(AnimationBakingTransformer.Outcome.SHAPE_REJECTED, transformer.outcome());

        // Empty reference map -> rejected, returns null (no unverified bypass).
        final AnimationBakingTransformer emptyRefTransformer =
                new AnimationBakingTransformer(expectedLoader, fakeHostJar, Map.of(), target);
        assertNull(emptyRefTransformer.transform(expectedLoader, owner, null, validDomain, original));
        assertEquals(AnimationBakingTransformer.Outcome.SHAPE_REJECTED, emptyRefTransformer.outcome());

        // Corrupted/mismatched bytes -> rejected, returns null.
        final byte[] truncated = Arrays.copyOf(original, 16);
        assertNull(transformer.transform(expectedLoader, owner, null, validDomain, truncated));
        assertEquals(AnimationBakingTransformer.Outcome.SHAPE_REJECTED, transformer.outcome());
    }

    @Test
    void onlyVersionResolvedBakeCommandsEnterSessionAndSuppressRepaintsAcrossReviewedVersions() throws Exception {
        assertOnlySelectedCommandsBake("5.0.00", List.of("e", "f"), List.of("g", "h"));
        assertOnlySelectedCommandsBake("5.1.00", List.of("f", "g"), List.of("e", "h"));
        assertOnlySelectedCommandsBake("5.3.03", List.of("g", "h"), List.of("e", "f"));
    }

    private void assertOnlySelectedCommandsBake(
            final String version, final List<String> bakeCommands, final List<String> unrelatedCommands)
            throws Exception {
        final HostHarness woven = HostHarness.wovenForVersion(compiledHostClasses, fakeHostJar, version);

        for (final String command : bakeCommands) {
            final CommandProbeResult result = woven.runCommandProbe(command);
            assertTrue(
                    result.observedBakingActive(),
                    "Cubism " + version + " bake command '" + command + "' must enter a bake session");
            assertEquals(
                    0,
                    result.headerPaints(),
                    "Cubism " + version + " bake command '" + command + "' must suppress header repaints");
            assertEquals(
                    0,
                    result.graphPaints(),
                    "Cubism " + version + " bake command '" + command + "' must suppress graph repaints");
            assertEquals(
                    0,
                    result.viewportDisplays(),
                    "Cubism " + version + " bake command '" + command + "' must suppress viewport displays");
            assertEquals(1, result.headerFlushes());
            assertEquals(1, result.graphFlushes());
            assertEquals(1, result.viewportFlushes());
            assertFalse(AnimationBakingBridge.isBakingActive());
        }

        for (final String command : unrelatedCommands) {
            final CommandProbeResult result = woven.runCommandProbe(command);
            assertFalse(
                    result.observedBakingActive(),
                    "Cubism " + version + " unrelated command '" + command + "' must never enter a bake session");
            assertEquals(
                    1,
                    result.headerPaints(),
                    "Cubism " + version + " unrelated command '" + command + "' must not suppress header repaints");
            assertEquals(
                    1,
                    result.graphPaints(),
                    "Cubism " + version + " unrelated command '" + command + "' must not suppress graph repaints");
            assertEquals(
                    1,
                    result.viewportDisplays(),
                    "Cubism " + version + " unrelated command '" + command + "' must not suppress viewport displays");
            assertEquals(0, result.headerFlushes());
            assertEquals(0, result.graphFlushes());
            assertEquals(0, result.viewportFlushes());
            assertFalse(AnimationBakingBridge.isBakingActive());
        }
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

        final AnimationBakingBridge.SessionToken token =
                AnimationBakingBridge.enterBakeSession("null-canvas", AnimationBakingBridge.BakeKind.SCENE_BAKE);
        try {
            listenerClass.getDeclaredMethod("display").invoke(listenerWithNullCanvas);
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
        assertEquals(BENCHMARK_FRAMES * BENCHMARK_PARAMS, stockOut.trackLinearScans);
        assertEquals(BENCHMARK_FRAMES * BENCHMARK_PARAMS, stockOut.curveLinearScans);
        assertEquals(BENCHMARK_PARAMS, wovenOut.trackLinearScans);
        assertEquals(BENCHMARK_PARAMS, wovenOut.curveLinearScans);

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

        // Verify disabling the runtime toggle reverts intermediate repaints and lookup scans to stock behavior.
        AnimationBakingBridge.setEnabled(false);
        final BakeOutput disabledOut = woven.runPhysicsBake(
                DISABLED_CHECK_FRAMES, DISABLED_CHECK_PARAMS, DISABLED_CHECK_SUBSTEPS, NO_CANCELLATION);
        assertEquals(
                DISABLED_CHECK_FRAMES,
                disabledOut.headerPaints,
                "Disabling runtime toggle must restore stock repaint behavior");
        assertEquals(
                DISABLED_CHECK_FRAMES * DISABLED_CHECK_PARAMS,
                disabledOut.trackLinearScans,
                "Disabling runtime toggle must bypass lookup cache");
    }

    private record CommandProbeResult(
            boolean observedBakingActive,
            int headerPaints,
            int graphPaints,
            int viewportDisplays,
            int headerFlushes,
            int graphFlushes,
            int viewportFlushes) {}

    private record BakeOutput(
            double[] keyframes,
            int headerPaints,
            int graphPaints,
            int viewportDisplays,
            int headerFlushes,
            int graphFlushes,
            int viewportFlushes,
            int trackLinearScans,
            int curveLinearScans,
            int fullEvaluations,
            int dirtyParameterEvaluations) {}

    private static final class HostHarness {
        private final ClassLoader loader;
        private final Object appCtrl;
        private final Object headerPanel;
        private final Object graphEditor;
        private final Object viewportWrapper;
        private final Object viewportPanel;
        private final Object groupTrack;
        private final Object modelTrack;
        private final Object sceneInstance;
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
            final Class<?> modelClass =
                    loader.loadClass("com.live2d.cubism.doc.animation.movie.track.CMvTrack_Live2DModel_Instance");
            final Class<?> sceneClass = loader.loadClass("com.live2d.cubism.doc.animation.CSceneInstance");
            this.commandsClass = loader.loadClass("com.live2d.cubism.appCtrlImpl.a");

            this.headerPanel = headerClass.getDeclaredConstructor().newInstance();
            this.graphEditor = graphClass.getDeclaredConstructor().newInstance();
            this.viewportWrapper = viewportWrapperClass.getDeclaredConstructor().newInstance();
            this.viewportPanel =
                    viewportClass.getDeclaredConstructor(viewportWrapperClass).newInstance(viewportWrapper);
            this.groupTrack = groupClass.getDeclaredConstructor().newInstance();
            this.modelTrack = modelClass.getDeclaredConstructor().newInstance();
            final Constructor<?> sceneCtor =
                    sceneClass.getDeclaredConstructor(groupClass, modelClass, headerClass, graphClass, viewportClass);
            this.sceneInstance = sceneCtor.newInstance(groupTrack, modelTrack, headerPanel, graphEditor, viewportPanel);
            this.appCtrl = appCtrlClass.getDeclaredConstructor(sceneClass).newInstance(sceneInstance);
        }

        static HostHarness unwoven(final Map<String, byte[]> classes) throws Exception {
            return new HostHarness(new MemoryClassLoader(classes, null, null));
        }

        static HostHarness woven(final Map<String, byte[]> classes, final Path artifact) throws Exception {
            return wovenForVersion(classes, artifact, "5.3.03");
        }

        static HostHarness wovenForVersion(final Map<String, byte[]> classes, final Path artifact, final String version)
                throws Exception {
            final AnimationBakingTarget target =
                    AnimationBakingTarget.forReviewedVersion(version).orElseThrow();
            final ProtectionDomain domain =
                    new ProtectionDomain(new CodeSource(artifact.toUri().toURL(), (Certificate[]) null), null);
            final MemoryClassLoader loader = new MemoryClassLoader(classes, null, domain);
            final AnimationBakingTransformer transformer =
                    new AnimationBakingTransformer(loader, artifact, classes, target);
            loader.setTransformer(transformer);
            return new HostHarness(loader);
        }

        CommandProbeResult runCommandProbe(final String methodName) throws Exception {
            sceneInstance.getClass().getDeclaredMethod("configureCommandProbe").invoke(sceneInstance);
            final Method command = commandsClass.getDeclaredMethod(methodName, appCtrl.getClass());
            command.invoke(null, appCtrl);
            final Field observedField = sceneInstance.getClass().getDeclaredField("observedBakingActive");
            final boolean observed = observedField.getBoolean(sceneInstance);
            return new CommandProbeResult(
                    observed,
                    readIntField(headerPanel, "paintCount"),
                    readIntField(graphEditor, "paintCount"),
                    readIntField(viewportPanel, "displayCount"),
                    readIntField(headerPanel, "repaintCount"),
                    readIntField(graphEditor, "repaintCount"),
                    readIntField(viewportWrapper, "repaintCount"));
        }

        BakeOutput runPhysicsBake(
                final int frames, final int paramCount, final int physicsSubsteps, final int cancelAtFrame)
                throws Exception {
            final Method configure = sceneInstance
                    .getClass()
                    .getDeclaredMethod("configurePhysicsBake", int.class, int.class, int.class, int.class);
            configure.invoke(sceneInstance, frames, paramCount, physicsSubsteps, cancelAtFrame);

            final Method bakePhysics = commandsClass.getDeclaredMethod("h", appCtrl.getClass());
            bakePhysics.invoke(null, appCtrl);
            return collectOutput();
        }

        BakeOutput runSceneBake(
                final int frames, final int paramCount, final int formAnimFrame, final int structuralFrame)
                throws Exception {
            final Method configure = sceneInstance
                    .getClass()
                    .getDeclaredMethod("configureSceneBake", int.class, int.class, int.class, int.class);
            configure.invoke(sceneInstance, frames, paramCount, formAnimFrame, structuralFrame);

            final Method updateScene = sceneInstance.getClass().getDeclaredMethod("updateSceneForBake");
            updateScene.invoke(sceneInstance);
            return collectOutput();
        }

        void triggerUiRepaintsOnce() throws Exception {
            headerPanel
                    .getClass()
                    .getDeclaredMethod("paint_exe", Graphics2D.class)
                    .invoke(headerPanel, new Object[] {null});
            graphEditor
                    .getClass()
                    .getDeclaredMethod("paint_exe", Graphics2D.class)
                    .invoke(graphEditor, new Object[] {null});
            viewportPanel.getClass().getDeclaredMethod("display").invoke(viewportPanel);
        }

        int readIntField(final Object target, final String fieldName) throws Exception {
            final Field f = target.getClass().getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.getInt(target);
        }

        private BakeOutput collectOutput() throws Exception {
            final Field kfField = sceneInstance.getClass().getDeclaredField("bakedKeyframes");
            final double[] keyframes = (double[]) kfField.get(sceneInstance);
            return new BakeOutput(
                    keyframes.clone(),
                    readIntField(headerPanel, "paintCount"),
                    readIntField(graphEditor, "paintCount"),
                    readIntField(viewportPanel, "displayCount"),
                    readIntField(headerPanel, "repaintCount"),
                    readIntField(graphEditor, "repaintCount"),
                    readIntField(viewportWrapper, "repaintCount"),
                    readIntField(modelTrack, "trackLinearScans"),
                    readIntField(modelTrack, "curveLinearScans"),
                    readIntField(modelTrack, "fullEvaluations"),
                    readIntField(modelTrack, "dirtyParameterEvaluations"));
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
                import com.live2d.cubism.doc.animation.CSceneInstance;
                public final class CEAppCtrl {
                    public final CSceneInstance scene;
                    public CEAppCtrl(CSceneInstance scene) { this.scene = scene; }
                }
                """);
        sources.put("com/live2d/cubism/appCtrlImpl/a.java", """
                package com.live2d.cubism.appCtrlImpl;
                import com.live2d.cubism.CEAppCtrl;
                public final class a {
                    public static void e(CEAppCtrl ctrl) {
                        ctrl.scene.executeCommandOrBake();
                    }
                    public static void f(CEAppCtrl ctrl) {
                        ctrl.scene.executeCommandOrBake();
                    }
                    public static void g(CEAppCtrl ctrl) {
                        ctrl.scene.executeCommandOrBake();
                    }
                    public static void h(CEAppCtrl ctrl) {
                        ctrl.scene.executeCommandOrBake();
                    }
                }
                """);
        sources.put("com/live2d/cubism/view/palette/timeline/insidePanel/headerPanel/HeaderRowEditPanel.java", """
                package com.live2d.cubism.view.palette.timeline.insidePanel.headerPanel;
                import java.awt.Graphics2D;
                public final class HeaderRowEditPanel {
                    public int paintCount;
                    public int repaintCount;
                    public double paintSink;
                    public void paint_exe(Graphics2D g) {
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
                import java.awt.Graphics2D;
                public final class GraphEditor {
                    public int paintCount;
                    public int repaintCount;
                    public double paintSink;
                    public void paint_exe(Graphics2D g) {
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
                        public void display() {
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
                    public void updateTrackInstance_testImpl_forFA() {
                        formAnimCount++;
                    }
                }
                """);
        sources.put("com/live2d/cubism/doc/animation/movie/track/CMvTrack_Live2DModel_Instance.java", """
                package com.live2d.cubism.doc.animation.movie.track;
                import java.util.ArrayList;
                import java.util.List;
                import java.util.function.Function;
                public final class CMvTrack_Live2DModel_Instance {
                    public final List<String> paramIds = new ArrayList<>();
                    public final List<Object> paramTracks = new ArrayList<>();
                    public final List<Object> curveBuilders = new ArrayList<>();
                    public int trackLinearScans;
                    public int curveLinearScans;
                    public int fullEvaluations;
                    public int dirtyParameterEvaluations;
                    public double[] cachedEvaluated = new double[0];

                    public void initTracks(int paramCount) {
                        paramIds.clear();
                        paramTracks.clear();
                        curveBuilders.clear();
                        trackLinearScans = 0;
                        curveLinearScans = 0;
                        fullEvaluations = 0;
                        dirtyParameterEvaluations = 0;
                        cachedEvaluated = new double[paramCount];
                        for (int i = 0; i < paramCount; i++) {
                            String id = "Param_" + i;
                            paramIds.add(id);
                            paramTracks.add("Track_" + i);
                            curveBuilders.add("Curve_" + i);
                        }
                    }

                    public Object findParameterTrack(String paramId) {
                        trackLinearScans++;
                        for (int i = 0; i < paramIds.size(); i++) {
                            if (paramIds.get(i).equals(paramId)) {
                                return paramTracks.get(i);
                            }
                        }
                        return null;
                    }

                    public Object findCurveBuilder(Object track) {
                        curveLinearScans++;
                        for (int i = 0; i < paramTracks.size(); i++) {
                            if (paramTracks.get(i) == track) {
                                return curveBuilders.get(i);
                            }
                        }
                        return null;
                    }

                    @SuppressWarnings("unchecked")
                    public double[] evaluateFrame(double[] params, long structuralVersion, boolean formAnim) {
                        int[] dirty = null;
                        Object slot = System.getProperties().get("turboism.animationBaking.slot.dirtyParams");
                        if (slot instanceof Function<?, ?> fn) {
                            Object res = ((Function<Object, Object>) fn).apply(
                                    new Object[] {this, params, structuralVersion, formAnim});
                            if (res instanceof int[] arr) {
                                dirty = arr;
                            }
                        }
                        if (dirty == null) {
                            fullEvaluations++;
                            for (int i = 0; i < params.length; i++) {
                                cachedEvaluated[i] = evaluateOne(i, params[i]);
                                dirtyParameterEvaluations++;
                            }
                        } else {
                            for (int idx : dirty) {
                                cachedEvaluated[idx] = evaluateOne(idx, params[idx]);
                                dirtyParameterEvaluations++;
                            }
                        }
                        return cachedEvaluated;
                    }

                    private static double evaluateOne(int index, double v) {
                        double acc = v;
                        for (int k = 0; k < 24; k++) {
                            acc = acc * 0.999999d + (index * 1e-6d);
                        }
                        return acc;
                    }
                }
                """);
        sources.put("com/live2d/cubism/doc/animation/CSceneInstance.java", """
                package com.live2d.cubism.doc.animation;
                import com.live2d.cubism.doc.animation.movie.track.CMvTrack_Group_Instance;
                import com.live2d.cubism.doc.animation.movie.track.CMvTrack_Live2DModel_Instance;
                import com.live2d.cubism.view.palette.timeline.insidePanel.graphEditor.GraphEditor;
                import com.live2d.cubism.view.palette.timeline.insidePanel.headerPanel.HeaderRowEditPanel;
                import com.live2d.graphics3d.view.glWrapper.GLJPanelWrapper;
                import java.util.concurrent.CancellationException;
                public final class CSceneInstance {
                    private final CMvTrack_Group_Instance groupTrack;
                    private final CMvTrack_Live2DModel_Instance modelTrack;
                    private final HeaderRowEditPanel headerPanel;
                    private final GraphEditor graphEditor;
                    private final GLJPanelWrapper.c viewportPanel;

                    private int frames;
                    private int paramCount;
                    private int physicsSubsteps;
                    private int cancelAtFrame = -1;
                    private int formAnimFrame = -1;
                    private int structuralFrame = -1;
                    private boolean commandProbeMode;
                    public boolean observedBakingActive;
                    public double[] bakedKeyframes = new double[0];

                    public CSceneInstance(
                            CMvTrack_Group_Instance groupTrack,
                            CMvTrack_Live2DModel_Instance modelTrack,
                            HeaderRowEditPanel headerPanel,
                            GraphEditor graphEditor,
                            GLJPanelWrapper.c viewportPanel) {
                        this.groupTrack = groupTrack;
                        this.modelTrack = modelTrack;
                        this.headerPanel = headerPanel;
                        this.graphEditor = graphEditor;
                        this.viewportPanel = viewportPanel;
                    }

                    public void configurePhysicsBake(int frames, int paramCount, int physicsSubsteps, int cancelAtFrame) {
                        this.commandProbeMode = false;
                        this.observedBakingActive = false;
                        this.frames = frames;
                        this.paramCount = paramCount;
                        this.physicsSubsteps = physicsSubsteps;
                        this.cancelAtFrame = cancelAtFrame;
                        this.formAnimFrame = -1;
                        this.structuralFrame = -1;
                        this.headerPanel.paintCount = 0;
                        this.headerPanel.repaintCount = 0;
                        this.graphEditor.paintCount = 0;
                        this.graphEditor.repaintCount = 0;
                        this.viewportPanel.displayCount = 0;
                        if (this.viewportPanel.a != null) {
                            this.viewportPanel.a.repaintCount = 0;
                        }
                        this.modelTrack.initTracks(paramCount);
                    }

                    public void configureCommandProbe() {
                        this.commandProbeMode = true;
                        this.observedBakingActive = false;
                        this.headerPanel.paintCount = 0;
                        this.headerPanel.repaintCount = 0;
                        this.graphEditor.paintCount = 0;
                        this.graphEditor.repaintCount = 0;
                        this.viewportPanel.displayCount = 0;
                        if (this.viewportPanel.a != null) {
                            this.viewportPanel.a.repaintCount = 0;
                        }
                    }

                    public void executeCommandOrBake() {
                        if (commandProbeMode) {
                            this.observedBakingActive = dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge
                                    .isBakingActive();
                            headerPanel.paint_exe(null);
                            graphEditor.paint_exe(null);
                            viewportPanel.display();
                            return;
                        }
                        executePhysicsBakeLoop();
                    }

                    public void configureSceneBake(int frames, int paramCount, int formAnimFrame, int structuralFrame) {
                        this.frames = frames;
                        this.paramCount = paramCount;
                        this.physicsSubsteps = 1;
                        this.cancelAtFrame = -1;
                        this.formAnimFrame = formAnimFrame;
                        this.structuralFrame = structuralFrame;
                        this.headerPanel.paintCount = 0;
                        this.headerPanel.repaintCount = 0;
                        this.graphEditor.paintCount = 0;
                        this.graphEditor.repaintCount = 0;
                        this.viewportPanel.displayCount = 0;
                        if (this.viewportPanel.a != null) {
                            this.viewportPanel.a.repaintCount = 0;
                        }
                        this.modelTrack.initTracks(paramCount);
                    }

                    public void executePhysicsBakeLoop() {
                        bakedKeyframes = new double[frames * paramCount];
                        float[] velocity = new float[paramCount];
                        float[] position = new float[paramCount];
                        float dt = 1.0f / (60.0f * physicsSubsteps);

                        for (int frame = 0; frame < frames; frame++) {
                            if (cancelAtFrame >= 0 && frame == cancelAtFrame) {
                                throw new CancellationException("User cancelled baking at frame " + frame);
                            }
                            for (int p = 0; p < paramCount; p++) {
                                // Exact IEEE-754 float substep order matching PhysicsAccelerationTarget contract.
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

                                String paramId = modelTrack.paramIds.get(p);
                                Object track = modelTrack.findParameterTrack(paramId);
                                Object curve = modelTrack.findCurveBuilder(track);
                                if (curve == null) {
                                    throw new IllegalStateException("Missing curve builder for " + paramId);
                                }
                                bakedKeyframes[frame * paramCount + p] = (double) pos;
                            }
                            headerPanel.paint_exe(null);
                            graphEditor.paint_exe(null);
                            viewportPanel.display();
                        }
                    }

                    public void updateSceneForBake() {
                        bakedKeyframes = new double[frames * paramCount];
                        double[] params = new double[paramCount];
                        long structuralVersion = 1L;

                        for (int frame = 0; frame < frames; frame++) {
                            if (frame == structuralFrame) {
                                structuralVersion++;
                            }
                            boolean formAnim = (frame == formAnimFrame);
                            if (formAnim) {
                                groupTrack.updateTrackInstance_testImpl_forFA();
                            }
                            // Only 4 animated parameters change per frame; the rest stay constant.
                            for (int p = 0; p < Math.min(4, paramCount); p++) {
                                params[p] = Math.sin((frame + 1) * 0.1d + p);
                            }
                            double[] evaluated = modelTrack.evaluateFrame(params, structuralVersion, formAnim);
                            for (int p = 0; p < paramCount; p++) {
                                String paramId = modelTrack.paramIds.get(p);
                                Object track = modelTrack.findParameterTrack(paramId);
                                Object curve = modelTrack.findCurveBuilder(track);
                                if (curve == null) {
                                    throw new IllegalStateException("Missing curve builder for " + paramId);
                                }
                                bakedKeyframes[frame * paramCount + p] = evaluated[p];
                            }
                            headerPanel.paint_exe(null);
                            graphEditor.paint_exe(null);
                            viewportPanel.display();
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
}
