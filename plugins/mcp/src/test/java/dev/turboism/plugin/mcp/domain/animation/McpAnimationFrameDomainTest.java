package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.visual.McpRenderDomain;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class McpAnimationFrameDomainTest {

    @Test
    void evaluateAndTraceAreZeroSideEffectAndSupportTrackFilteringAndPartOpacityRendering() throws Exception {
        final var ui = new RecordingUiScheduler();
        try {
            final var fixture = new Fixture(ui);
            final var catalog = fixture.domain.tools();

            // Verify both tools are advertised as readOnlyHint = true.
            final Map<String, Map<String, Object>> defsByName = new LinkedHashMap<>();
            for (final Map<String, Object> def : catalog.definitions()) {
                defsByName.put((String) def.get("name"), def);
            }
            assertTrue(defsByName.containsKey(McpAnimationFrameDomain.EVALUATE));
            assertTrue(defsByName.containsKey(McpAnimationFrameDomain.TRACE));
            assertEquals(
                    true,
                    ((Map<?, ?>) defsByName
                                    .get(McpAnimationFrameDomain.EVALUATE)
                                    .get("annotations"))
                            .get("readOnlyHint"));
            assertEquals(
                    true,
                    ((Map<?, ?>) defsByName.get(McpAnimationFrameDomain.TRACE).get("annotations")).get("readOnlyHint"));

            // 1. Evaluate two frames with full rendering on default tracks.
            ui.dispatchCount.set(0);
            final Map<String, Object> evalFullEnv = catalog.call(
                    McpAnimationFrameDomain.EVALUATE,
                    Map.of("sceneGuid", "scene-main", "frames", List.of(0, 30), "width", 64, "height", 64));
            final Map<String, Object> evalFull = structured(evalFullEnv);
            assertEquals(true, evalFull.get("ok"), evalFull::toString);
            assertEquals(1, ui.dispatchCount.get(), "Should capture immutable snapshot in exactly 1 UI dispatch");
            assertEquals(12, evalFull.get("playheadFrame"));

            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> frames = (List<Map<String, Object>>) evalFull.get("frames");
            assertEquals(2, frames.size());
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> f30Params =
                    (List<Map<String, Object>>) frames.get(1).get("parameters");
            assertEquals(20.0, findValue(f30Params, "parameterId", "ParamAngleX", "value"), 1.0e-4);
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> f30Parts =
                    (List<Map<String, Object>>) frames.get(1).get("partOpacities");
            assertEquals(0.25, findValue(f30Parts, "partId", "PartBody", "opacity"), 1.0e-4);
            assertEquals("image/png", frames.get(1).get("mimeType"));
            assertTrue(((Number) frames.get(1).get("byteLength")).intValue() > 0);

            // Verify raw PNG bytes decode cleanly.
            final Map<String, Object> rawFull = catalog.call(
                    McpAnimationFrameDomain.EVALUATE,
                    Map.of("sceneGuid", "scene-main", "frames", List.of(30), "width", 64, "height", 64));
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> content = (List<Map<String, Object>>) rawFull.get("content");
            assertEquals(2, content.size());
            assertEquals("image", content.get(1).get("type"));
            final byte[] pngFull =
                    Base64.getDecoder().decode((String) content.get(1).get("data"));
            final BufferedImage imgFull = ImageIO.read(new ByteArrayInputStream(pngFull));
            assertNotNull(imgFull);
            assertEquals(64, imgFull.getWidth());
            assertEquals(64, imgFull.getHeight());

            // 2. Evaluate with onlyTrackGuids = ["track-base"] (isolating base track without touching soloSwitch).
            final Map<String, Object> rawOnlyBase = catalog.call(
                    McpAnimationFrameDomain.EVALUATE,
                    Map.of(
                            "sceneGuid",
                            "scene-main",
                            "frames",
                            List.of(30),
                            "width",
                            64,
                            "height",
                            64,
                            "onlyTrackGuids",
                            List.of("track-base")));
            final Map<String, Object> onlyBaseStructured = structured(rawOnlyBase);
            assertEquals(true, onlyBaseStructured.get("ok"), onlyBaseStructured::toString);
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> onlyBaseFrames =
                    (List<Map<String, Object>>) onlyBaseStructured.get("frames");
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> onlyBaseParams =
                    (List<Map<String, Object>>) onlyBaseFrames.get(0).get("parameters");
            assertEquals(10.0, findValue(onlyBaseParams, "parameterId", "ParamAngleX", "value"), 1.0e-4);

            // Part opacity differs between full (0.25) and only-base (1.0), so rendered PNG hashes must differ!
            assertNotEquals(
                    frames.get(1).get("sha256"),
                    onlyBaseFrames.get(0).get("sha256"),
                    "Part opacity override should change rendered PNG output");

            // Optionally emit a side-by-side verification PNG if requested.
            final String screenshotOut = Optional.ofNullable(
                            System.getProperty("turboism.test.animationFrameScreenshot"))
                    .filter(s -> !s.isBlank())
                    .orElseGet(() -> System.getenv("TURBOISM_TEST_ANIMATION_FRAME_SCREENSHOT"));
            if (screenshotOut != null && !screenshotOut.isBlank()) {
                @SuppressWarnings("unchecked")
                final List<Map<String, Object>> onlyContent = (List<Map<String, Object>>) rawOnlyBase.get("content");
                final byte[] pngOnly =
                        Base64.getDecoder().decode((String) onlyContent.get(1).get("data"));
                final BufferedImage imgOnly = ImageIO.read(new ByteArrayInputStream(pngOnly));
                final BufferedImage combined = new BufferedImage(136, 84, BufferedImage.TYPE_INT_ARGB);
                final var g = combined.createGraphics();
                g.setColor(new java.awt.Color(24, 24, 30));
                g.fillRect(0, 0, 136, 84);
                g.drawImage(imgFull, 4, 16, null);
                g.drawImage(imgOnly, 68, 16, null);
                g.setColor(java.awt.Color.WHITE);
                g.drawString("All(0.25)", 6, 12);
                g.drawString("OnlyBase", 70, 12);
                g.dispose();
                ImageIO.write(combined, "png", Path.of(screenshotOut).toFile());
                assertTrue(Files.exists(Path.of(screenshotOut)));
            }

            // 3. Trace ParamAngleX at frame 30 -> track-base overridden by track-override, muted track tagged muted.
            final Map<String, Object> trace = structured(catalog.call(
                    McpAnimationFrameDomain.TRACE,
                    Map.of("sceneGuid", "scene-main", "frame", 30, "parameterId", "ParamAngleX")));
            assertEquals(true, trace.get("ok"), trace::toString);
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> contributions = (List<Map<String, Object>>) trace.get("contributions");
            assertEquals(3, contributions.size());
            assertEquals("overridden", contributions.get(0).get("reason"));
            assertEquals("track-base", contributions.get(0).get("trackGuid"));
            assertEquals("applied", contributions.get(1).get("reason"));
            assertEquals("track-override", contributions.get(1).get("trackGuid"));
            assertEquals("muted", contributions.get(2).get("reason"));
            assertEquals("track-muted", contributions.get(2).get("trackGuid"));

            // 4. Verify ZERO mutations occurred to live playhead, soloSwitch, parameters, or history!
            assertEquals(12, fixture.playheadFrame.get());
            assertEquals(0, fixture.seekCount.get());
            assertEquals(0, fixture.soloWriteCount.get());
            assertEquals(0, fixture.paramWriteCount.get());
            assertFalse(fixture.baseSolo.get());
            assertFalse(fixture.overrideSolo.get());
            assertEquals(0.0F, fixture.liveParamValue.get(), 1.0e-6F);
            assertEquals(7L, fixture.historySnapshot.revision());
        } finally {
            ui.close();
        }
    }

    @Test
    void enforcesExpectedStateValidationAndPixelBudget() {
        final var ui = new RecordingUiScheduler();
        try {
            final var fixture = new Fixture(ui);
            final var catalog = fixture.domain.tools();

            // Stale expectedState is rejected with STALE_STATE.
            final Map<String, Object> stale = structured(catalog.call(
                    McpAnimationFrameDomain.EVALUATE,
                    Map.of(
                            "frames",
                            List.of(0),
                            "render",
                            false,
                            "expectedState",
                            Map.of(
                                    "documentId",
                                    "doc-wrong",
                                    "modelId",
                                    "model-1",
                                    "historyGeneration",
                                    1,
                                    "historyRevision",
                                    7,
                                    "poseHash",
                                    "0".repeat(64)))));
            assertEquals(false, stale.get("ok"));
            assertEquals("STALE_STATE", stale.get("error"));

            // Pixel budget exceeded (1024 * 1024 * 5 > 4_194_304) rejected off-EDT before snapshot.
            ui.dispatchCount.set(0);
            final Map<String, Object> budget = structured(catalog.call(
                    McpAnimationFrameDomain.EVALUATE,
                    Map.of("frames", List.of(0, 1, 2, 3, 4), "width", 1024, "height", 1024)));
            assertEquals(false, budget.get("ok"));
            assertEquals("BUDGET_EXCEEDED", budget.get("error"));
            assertEquals(0, ui.dispatchCount.get(), "Budget failure should reject in prepare phase off UI thread");
        } finally {
            ui.close();
        }
    }

    @Test
    void enforcesMetadataByteBudgetForEvaluateAndTrace() {
        final var ui = new RecordingUiScheduler();
        try {
            // 600 wide-ID parameters stay under MAX_PARAMETER_BYTES (128 KiB) for a single state snapshot,
            // but exceed McpPoseGridDomain.MAX_METADATA_BYTES (240 KiB) across 16 frames in evaluate
            // and across 600 contributions + finalParameters in unfiltered trace.
            final var fixture = new Fixture(ui, 600, null);
            final var catalog = fixture.domain.tools();

            final List<Integer> sixteenFrames = List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15);
            final Map<String, Object> evalBudget = structured(
                    catalog.call(McpAnimationFrameDomain.EVALUATE, Map.of("frames", sixteenFrames, "render", false)));
            assertEquals(false, evalBudget.get("ok"), evalBudget::toString);
            assertEquals("BUDGET_EXCEEDED", evalBudget.get("error"));
            assertTrue(
                    String.valueOf(evalBudget.get("message")).contains("metadata budget exceeded"),
                    evalBudget::toString);

            final Map<String, Object> traceBudget =
                    structured(catalog.call(McpAnimationFrameDomain.TRACE, Map.of("frame", 0)));
            assertEquals(false, traceBudget.get("ok"), traceBudget::toString);
            assertEquals("BUDGET_EXCEEDED", traceBudget.get("error"));
            assertTrue(
                    String.valueOf(traceBudget.get("message")).contains("metadata budget exceeded"),
                    traceBudget::toString);

            // Narrowing trace to a single parameterId stays well under budget and succeeds.
            final Map<String, Object> filteredTrace = structured(catalog.call(
                    McpAnimationFrameDomain.TRACE, Map.of("frame", 0, "parameterId", Fixture.wideParamId(0))));
            assertEquals(true, filteredTrace.get("ok"), filteredTrace::toString);
        } finally {
            ui.close();
        }
    }

    @Test
    void observesCancellationInParallelMultiFrameAndSingleFrameEvaluation() {
        final var ui = new RecordingUiScheduler();
        final ExecutorService backing = Executors.newFixedThreadPool(2);
        try {
            final McpRequestRegistry registry = new McpRequestRegistry();
            final AtomicInteger submittedTasks = new AtomicInteger();
            final ExecutorService cancellingExecutor = new AbstractExecutorService() {
                @Override
                public void shutdown() {
                    backing.shutdown();
                }

                @Override
                public List<Runnable> shutdownNow() {
                    return backing.shutdownNow();
                }

                @Override
                public boolean isShutdown() {
                    return backing.isShutdown();
                }

                @Override
                public boolean isTerminated() {
                    return backing.isTerminated();
                }

                @Override
                public boolean awaitTermination(final long timeout, final TimeUnit unit) throws InterruptedException {
                    return backing.awaitTermination(timeout, unit);
                }

                @Override
                public void execute(final Runnable command) {
                    if (submittedTasks.incrementAndGet() == 1) {
                        registry.cancel("sess-cancel", "req-parallel");
                    }
                    backing.execute(command);
                }
            };

            final var fixture = new Fixture(ui, 1, cancellingExecutor);
            final var catalog = fixture.domain.tools();

            // Parallel multi-frame path: cancellation triggered after UI snapshot while dispatching workers
            // must propagate CancellationException rather than returning a failure envelope.
            try (var ignored = registry.enter("sess-cancel", "req-parallel")) {
                assertThrows(
                        CancellationException.class,
                        () -> catalog.call(
                                McpAnimationFrameDomain.EVALUATE,
                                Map.of("frames", List.of(0, 10, 20, 30), "width", 64, "height", 64)));
            }
            assertTrue(submittedTasks.get() >= 1);

            // Single-frame evaluate and trace paths also propagate CancellationException when cancelled.
            try (var ignored = registry.enter("sess-cancel", "req-single")) {
                registry.cancel("sess-cancel", "req-single");
                assertThrows(
                        CancellationException.class,
                        () -> catalog.callRaw(
                                McpAnimationFrameDomain.EVALUATE, Map.of("frames", List.of(0), "render", false)));
                assertThrows(
                        CancellationException.class,
                        () -> catalog.callRaw(McpAnimationFrameDomain.TRACE, Map.of("frame", 0)));
            }
        } finally {
            backing.shutdownNow();
            ui.close();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> structured(final Map<String, Object> envelope) {
        return (Map<String, Object>) envelope.get("structuredContent");
    }

    private static double findValue(
            final List<Map<String, Object>> entries, final String idKey, final String idValue, final String valueKey) {
        return entries.stream()
                .filter(e -> idValue.equals(e.get(idKey)))
                .findFirst()
                .map(e -> ((Number) e.get(valueKey)).doubleValue())
                .orElseThrow(() -> new AssertionError("Missing " + idKey + "=" + idValue));
    }

    private static final class RecordingUiScheduler implements UiScheduler {
        private final ExecutorService edt = Executors.newSingleThreadExecutor(r -> {
            final Thread t = new Thread(r, "test-edt");
            t.setDaemon(true);
            return t;
        });
        private final AtomicInteger dispatchCount = new AtomicInteger();

        @Override
        public Registration runOnUiThread(final Runnable task) {
            dispatchCount.incrementAndGet();
            final var future = CompletableFuture.runAsync(task, edt);
            return () -> future.cancel(false);
        }

        @Override
        public Registration runOnUiThreadLater(final Runnable task, final Duration delay) {
            throw new UnsupportedOperationException("Timers/delayed execution must not be used");
        }

        void close() {
            edt.shutdownNow();
        }
    }

    private static final class Fixture {
        final AtomicInteger playheadFrame = new AtomicInteger(12);
        final AtomicInteger seekCount = new AtomicInteger();
        final AtomicInteger soloWriteCount = new AtomicInteger();
        final AtomicInteger paramWriteCount = new AtomicInteger();
        final AtomicBoolean baseSolo = new AtomicBoolean(false);
        final AtomicBoolean overrideSolo = new AtomicBoolean(false);
        final java.util.concurrent.atomic.AtomicReference<Float> liveParamValue =
                new java.util.concurrent.atomic.AtomicReference<>(0.0F);
        final HistorySnapshot historySnapshot = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE, 1L, 7L, 0, List.of(), false, false, "doc-anim-1", "mgr-1");
        final McpAnimationFrameDomain domain;

        Fixture(final UiScheduler ui) {
            this(ui, 1, null);
        }

        Fixture(final UiScheduler ui, final int parameterCount, final ExecutorService customExecutor) {
            final List<AnimationAttribute> baseAttrs = new ArrayList<>();
            if (parameterCount <= 1) {
                baseAttrs.add(fakeAttr("attr-base", "ParamAngleX", null, 0, 10.0, 30, 10.0));
            } else {
                for (int i = 0; i < parameterCount; i++) {
                    baseAttrs.add(fakeAttr("attr-base-" + i, wideParamId(i), null, 0, i * 0.1, 30, i * 0.2));
                }
            }
            final AnimationAttribute overrideParamAttr =
                    fakeAttr("attr-override", "ParamAngleX", null, 0, 20.0, 30, 20.0);
            final AnimationAttribute overridePartAttr = fakeAttr("attr-part", null, "PartBody", 0, 0.25, 30, 0.25);
            final AnimationAttribute mutedParamAttr = fakeAttr("attr-muted", "ParamAngleX", null, 0, -30.0, 30, -30.0);

            final AnimationTrack baseTrack = fakeTrack("track-base", "Base", false, baseSolo, baseAttrs);
            final AnimationTrack overrideTrack = fakeTrack(
                    "track-override", "Override", false, overrideSolo, List.of(overrideParamAttr, overridePartAttr));
            final AnimationTrack mutedTrack =
                    fakeTrack("track-muted", "Muted", true, new AtomicBoolean(false), List.of(mutedParamAttr));

            final AnimationScene scene = fakeScene(List.of(baseTrack, overrideTrack, mutedTrack));
            final AnimationDocument animDoc = fakeAnimationDocument(List.of(scene));
            final CubismModel model = fakeModel(animDoc, parameterCount);
            final CubismFacade cubism = fakeCubism(model);
            final McpExecutionBridge execution = new McpExecutionBridge(ui);
            final McpRenderDomain render = new McpRenderDomain(cubism, execution);
            this.domain = customExecutor == null
                    ? new McpAnimationFrameDomain(cubism, execution, render)
                    : new McpAnimationFrameDomain(cubism, execution, render, customExecutor);
        }

        static String wideParamId(final int index) {
            return String.format("ParamHighDensityChannel_%04d_abcdefghijklmnopqrstuvwxyz_payload", index);
        }

        private AnimationAttribute fakeAttr(
                final String guid,
                final String paramId,
                final String partId,
                final int f0,
                final double v0,
                final int f1,
                final double v1) {
            final List<AnimationKeyframe> keys = List.of(
                    AnimationKeyframe.scalar(f0, v0, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()),
                    AnimationKeyframe.scalar(f1, v1, AnimationCurveType.LINEAR, Optional.empty(), Optional.empty()));
            return (AnimationAttribute) Proxy.newProxyInstance(
                    AnimationAttribute.class.getClassLoader(),
                    new Class<?>[] {AnimationAttribute.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "guid" -> guid;
                        case "id" -> paramId != null ? "live2dParam_" + paramId : "live2DPartsOpacity_" + partId;
                        case "name" -> paramId != null ? paramId : partId;
                        case "effectId" -> paramId != null ? "Live2DParameter" : "Live2DPartOpacity";
                        case "parameterId" ->
                            paramId == null ? Optional.empty() : Optional.of(new ParameterId(paramId));
                        case "partId" -> partId == null ? Optional.empty() : Optional.of(new PartId(partId));
                        case "kind" -> AnimationAttributeKind.FLOAT;
                        case "active", "editable" -> true;
                        case "fadeInMillis", "fadeOutMillis" -> OptionalInt.empty();
                        case "keyframes" -> keys;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        private AnimationTrack fakeTrack(
                final String guid,
                final String name,
                final boolean muted,
                final AtomicBoolean soloState,
                final List<AnimationAttribute> attrs) {
            return (AnimationTrack) Proxy.newProxyInstance(
                    AnimationTrack.class.getClassLoader(),
                    new Class<?>[] {AnimationTrack.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "guid" -> guid;
                        case "name" -> name;
                        case "kind" -> AnimationTrackKind.LIVE2D_MODEL;
                        case "startFrame", "internalOffset" -> 0;
                        case "durationFrames" -> 60;
                        case "keyframeFrames" -> List.of(0, 30);
                        case "visible", "editable", "soloOrVisible" -> true;
                        case "muted" -> muted;
                        case "repeat" -> false;
                        case "soloSwitch" -> soloState.get();
                        case "setSoloSwitch" -> {
                            soloWriteCount.incrementAndGet();
                            soloState.set((Boolean) args[0]);
                            yield null;
                        }
                        case "linkedModelGuid" -> Optional.of("model-1");
                        case "linkedSceneGuid",
                                "sceneTrackSettings",
                                "formAnimation",
                                "eyeBlinkEffect",
                                "lipSyncEffect",
                                "paramCtrlGroupsEffect",
                                "motionSyncState" -> Optional.empty();
                        case "attributes" -> attrs;
                        case "children" -> List.of();
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        private AnimationScene fakeScene(final List<AnimationTrack> tracks) {
            return (AnimationScene) Proxy.newProxyInstance(
                    AnimationScene.class.getClassLoader(),
                    new Class<?>[] {AnimationScene.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "guid" -> "scene-main";
                        case "name" -> "MainScene";
                        case "startFrame", "workspaceStartFrame" -> 0;
                        case "durationFrames", "workspaceEndFrame" -> 60;
                        case "framesPerSecond" -> 30.0;
                        case "width", "height" -> 64;
                        case "loopMotion" -> false;
                        case "current" -> true;
                        case "playheadFrame" -> playheadFrame.get();
                        case "seekTo" -> {
                            seekCount.incrementAndGet();
                            playheadFrame.set((Integer) args[0]);
                            yield null;
                        }
                        case "tracks" -> tracks;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        private AnimationDocument fakeAnimationDocument(final List<AnimationScene> scenes) {
            return (AnimationDocument) Proxy.newProxyInstance(
                    AnimationDocument.class.getClassLoader(),
                    new Class<?>[] {AnimationDocument.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "animationName" -> "DemoAnimation";
                        case "sceneCount" -> scenes.size();
                        case "currentSceneName" -> Optional.of("MainScene");
                        case "sceneNames" -> List.of("MainScene");
                        case "scenes" -> scenes;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        private static FloatSequence floats(final float... values) {
            return new FloatSequence() {
                @Override
                public int size() {
                    return values.length;
                }

                @Override
                public float get(final int index) {
                    return values[index];
                }
            };
        }

        private static IntSequence ints(final int... values) {
            return new IntSequence() {
                @Override
                public int size() {
                    return values.length;
                }

                @Override
                public int get(final int index) {
                    return values[index];
                }
            };
        }

        private CubismModel fakeModel(final AnimationDocument animDoc, final int parameterCount) {
            final List<Parameter> paramList = new ArrayList<>(Math.max(1, parameterCount));
            if (parameterCount <= 1) {
                paramList.add(fakeParameter("ParamAngleX", "param-guid-x", true));
            } else {
                for (int i = 0; i < parameterCount; i++) {
                    paramList.add(fakeParameter(wideParamId(i), "param-guid-" + i, false));
                }
            }

            final Part part = (Part) Proxy.newProxyInstance(
                    Part.class.getClassLoader(),
                    new Class<?>[] {Part.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> new PartId("PartBody");
                        case "name" -> "Body";
                        case "parentId" -> Optional.empty();
                        case "visible", "visibleInHierarchy" -> true;
                        case "getOpacity" -> 1.0F;
                        case "multiplyColor", "screenColor", "authoringSnapshot" -> null;
                        case "maskIds" -> List.of();
                        case "invertClippingMask" -> false;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            final int[] texArgb = new int[16];
            Arrays.fill(texArgb, 0xFF3399FF);
            final TexturePixels tex = new TexturePixels(4, 4, texArgb);

            final Drawable drawable = (Drawable) Proxy.newProxyInstance(
                    Drawable.class.getClassLoader(),
                    new Class<?>[] {Drawable.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> new ArtMeshId("ArtMeshBody");
                        case "guid" -> "drawable-guid-body";
                        case "name" -> "BodyMesh";
                        case "parentDeformerId" -> Optional.empty();
                        case "parentPartId" -> Optional.of(new PartId("PartBody"));
                        case "visible", "visibleInHierarchy" -> true;
                        case "drawOrder", "getDrawOrder" -> 500;
                        case "getOpacity" -> 1.0F;
                        case "blendMode" -> BlendMode.NORMAL;
                        case "multiplyColor", "screenColor", "authoringSnapshot" -> null;
                        case "maskIds" -> List.of();
                        case "invertedMask" -> false;
                        case "texturePixels" -> Optional.of(tex);
                        case "vertexPositions" -> floats(10.0F, 10.0F, 54.0F, 10.0F, 54.0F, 54.0F, 10.0F, 54.0F);
                        case "vertexUvs" -> floats(0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F);
                        case "indices" -> ints(0, 1, 2, 0, 2, 3);
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            final Canvas canvas = (Canvas) Proxy.newProxyInstance(
                    Canvas.class.getClassLoader(),
                    new Class<?>[] {Canvas.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "widthPixels", "heightPixels" -> 64.0F;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            final Parameters params = (Parameters) Proxy.newProxyInstance(
                    Parameters.class.getClassLoader(),
                    new Class<?>[] {Parameters.class},
                    (proxy, method, args) -> "all".equals(method.getName()) ? paramList : List.of());

            final Parts parts = (Parts) Proxy.newProxyInstance(
                    Parts.class.getClassLoader(),
                    new Class<?>[] {Parts.class},
                    (proxy, method, args) -> "all".equals(method.getName()) ? List.of(part) : List.of());

            final Drawables drawables = (Drawables) Proxy.newProxyInstance(
                    Drawables.class.getClassLoader(),
                    new Class<?>[] {Drawables.class},
                    (proxy, method, args) -> "all".equals(method.getName()) ? List.of(drawable) : List.of());

            final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                    Deformers.class.getClassLoader(),
                    new Class<?>[] {Deformers.class},
                    (proxy, method, args) -> List.of());

            return (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> new ModelId("model-1");
                        case "animationDocuments" -> List.of(animDoc);
                        case "parameters" -> params;
                        case "parts" -> parts;
                        case "drawables" -> drawables;
                        case "deformers" -> deformers;
                        case "canvas" -> canvas;
                        case "openReadScope" -> (CubismModel.ReadScope) () -> {};
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        private Parameter fakeParameter(final String id, final String guid, final boolean trackWrites) {
            return (Parameter) Proxy.newProxyInstance(
                    Parameter.class.getClassLoader(),
                    new Class<?>[] {Parameter.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> new ParameterId(id);
                        case "guid" -> guid;
                        case "getMinimumValue" -> -30.0F;
                        case "getMaximumValue" -> 30.0F;
                        case "getDefaultValue" -> 0.0F;
                        case "getValue" -> trackWrites ? liveParamValue.get() : 0.0F;
                        case "setValue" -> {
                            if (trackWrites) {
                                paramWriteCount.incrementAndGet();
                                liveParamValue.set((Float) args[0]);
                            }
                            yield null;
                        }
                        case "repeat" -> Optional.of(false);
                        case "getParameterBindings" -> List.of();
                        case "keyValues" -> floats(-30.0F, 0.0F, 30.0F);
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        private CubismFacade fakeCubism(final CubismModel model) {
            final CubismModelAccess modelAccess = (CubismModelAccess) Proxy.newProxyInstance(
                    CubismModelAccess.class.getClassLoader(),
                    new Class<?>[] {CubismModelAccess.class},
                    (proxy, method, args) -> "active".equals(method.getName()) ? model : null);

            final CubismHistory history = (CubismHistory) Proxy.newProxyInstance(
                    CubismHistory.class.getClassLoader(),
                    new Class<?>[] {CubismHistory.class},
                    (proxy, method, args) -> "snapshot".equals(method.getName()) ? historySnapshot : null);

            final DocumentSnapshot animDocSnap = new DocumentSnapshot(
                    "doc-anim-1",
                    "DemoAnimation",
                    "demo.can3",
                    Optional.empty(),
                    Optional.empty(),
                    DocumentKind.ANIMATION_SCENE,
                    Optional.empty(),
                    Optional.empty());

            return (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "model" -> modelAccess;
                        case "history" -> history;
                        case "activeDocument" -> Optional.of(animDocSnap);
                        case "activeModelDocument", "activeModel" -> Optional.empty();
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }
    }
}
