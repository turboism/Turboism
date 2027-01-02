package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomainTest;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpMocPackageTest;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.export.RuntimeAnimationAssetKind;
import dev.turboism.sdk.cubism.export.RuntimeAnimationExporter;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.ui.*;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

class McpAnimationExportDomainTest {

    @Test
    void plansExportsValidatesAndWritesBoundedZipWithWriteGrant() throws Exception {
        final var f = new Fixture();
        final var executeReq = f.plan("anim-op-1");
        assertEquals(0, f.writes);
        assertEquals(0, f.handle.closes);

        final var started = f.execute(executeReq);
        assertEquals("QUEUED", started.get("phase"));
        f.worker.runNext();

        assertEquals("WRITING", f.result("anim-op-1").get("phase"));
        assertEquals(1, f.writes);
        final Map<String, byte[]> zip = McpMocPackageTest.unzip(f.written);
        assertTrue(zip.containsKey("Idle.motion3.json"));
        assertTrue(zip.containsKey("Idle.exp3.json"));
        assertTrue(zip.containsKey("Idle.pose3.json"));
        assertTrue(zip.containsKey("Idle.fade.json"));
        assertTrue(zip.containsKey("Idle.userdata3.json"));
        assertTrue(zip.containsKey("export-manifest.json"));

        RuntimeAnimationExporter.validate(
                RuntimeAnimationAssetKind.MOTION3, new String(zip.get("Idle.motion3.json"), StandardCharsets.UTF_8));
        RuntimeAnimationExporter.validate(
                RuntimeAnimationAssetKind.EXP3, new String(zip.get("Idle.exp3.json"), StandardCharsets.UTF_8));
        RuntimeAnimationExporter.validate(
                RuntimeAnimationAssetKind.POSE3, new String(zip.get("Idle.pose3.json"), StandardCharsets.UTF_8));
        RuntimeAnimationExporter.validate(
                RuntimeAnimationAssetKind.FADE, new String(zip.get("Idle.fade.json"), StandardCharsets.UTF_8));
        RuntimeAnimationExporter.validate(
                RuntimeAnimationAssetKind.USERDATA3,
                new String(zip.get("Idle.userdata3.json"), StandardCharsets.UTF_8));

        // Verify 5.0.00+ version admission on animation export plan/execute tools
        for (String toolName : List.of(McpAnimationExportDomain.PLAN, McpAnimationExportDomain.EXECUTE)) {
            final var support = f.catalog.registration(toolName).versionSupport();
            assertTrue(support.supportedVersions().contains("5.0.00"), toolName + " must admit 5.0.00");
            assertTrue(support.supportedVersions().contains("5.1.03"), toolName + " must admit 5.1.03");
            assertTrue(support.supportedVersions().contains("5.2.00"), toolName + " must admit 5.2.00");
            assertTrue(support.supportedVersions().contains("5.3.05"), toolName + " must admit 5.3.05");
        }

        f.complete(true);
        final var done = f.result("anim-op-1");
        assertEquals("WRITTEN", done.get("outcome"));
        assertEquals(true, done.get("fileWriteConfirmed"));
        assertEquals(f.written.length, done.get("archiveBytes"));
        assertEquals(1, f.handle.closes);

        // Idempotent replay returns cached result without rewriting
        assertEquals(done, f.execute(executeReq));
        assertEquals(1, f.writes);
    }

    @Test
    void staleSceneAndCancellationFailClosedWithoutWrite() {
        final var f = new Fixture();
        final var req = f.plan("stale-op");
        f.durationFrames = 120; // scene mutated after plan
        f.execute(req);
        f.worker.runNext();
        assertEquals("NOT_WRITTEN", f.result("stale-op").get("outcome"));
        assertEquals("STALE_STATE", f.result("stale-op").get("code"));
        assertEquals(0, f.writes);

        final var cancelReq = f.plan("cancel-op");
        f.execute(cancelReq);
        f.cancel("cancel-op");
        f.worker.runNext();
        assertEquals("CANCELLED", f.result("cancel-op").get("outcome"));
        assertEquals(0, f.writes);
    }

    @Test
    void planWithIncludePreflightAndPerformProduceEquivalentArchiveManifestAndSummary() throws Exception {
        final var f = new Fixture();
        final var planOut = f.planFull("preflight-op-1", true);
        assertEquals(true, planOut.get("ok"), planOut.toString());
        @SuppressWarnings("unchecked")
        final Map<String, Object> preflight = (Map<String, Object>) planOut.get("preflight");
        assertNotNull(preflight, "includePreflight=true must return compact preflight summary");
        assertEquals("ready", preflight.get("decision"), preflight.toString());
        assertEquals(0, ((Number) preflight.get("errorCount")).intValue());

        @SuppressWarnings("unchecked")
        final Map<String, Object> executeReq = (Map<String, Object>) planOut.get("executeRequest");
        f.execute(executeReq);
        f.worker.runNext();
        assertEquals(1, f.writes);

        final Map<String, byte[]> zip = McpMocPackageTest.unzip(f.written);
        assertEquals(
                Set.of(
                        "Idle.motion3.json",
                        "Idle.exp3.json",
                        "Idle.pose3.json",
                        "Idle.fade.json",
                        "Idle.userdata3.json",
                        "export-manifest.json"),
                zip.keySet());
        final Map<String, ?> manifest = dev.turboism.sdk.json.Json.parseObject(
                new String(zip.get("export-manifest.json"), StandardCharsets.UTF_8));
        assertEquals("cubism-runtime-animation-package", manifest.get("format"));
        assertEquals("Idle", manifest.get("baseName"));
        assertEquals(5, ((List<?>) manifest.get("entries")).size());
        for (RuntimeAnimationAssetKind kind : RuntimeAnimationAssetKind.values()) {
            final String content = new String(zip.get("Idle" + kind.suffix()), StandardCharsets.UTF_8);
            assertDoesNotThrow(() -> RuntimeAnimationExporter.validate(kind, content));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void exactLoopMediaPlanTrimsEndFrameAndRejectsInexactLoopFps() {
        final var f = new Fixture();

        // 1. VIDEO exactLoop: scene [0, 60) at 30fps -> native export range [0, 59], 60 frames
        final String videoGrant = f.grantFor(List.of("mp4"));
        final Map<String, Object> videoPlan = f.call(
                McpAnimationExportDomain.MEDIA_PLAN,
                Map.of(
                        "operationId",
                        "media-video-loop",
                        "grantId",
                        videoGrant,
                        "overwritePolicy",
                        "REPLACE_EXISTING",
                        "mediaKind",
                        "VIDEO",
                        "options",
                        Map.of("exactLoop", true, "fps", 30.0, "applyPhysicsAndMotionSync", true)));
        assertEquals(true, videoPlan.get("ok"), videoPlan.toString());
        final Map<String, Object> videoExact = (Map<String, Object>) videoPlan.get("exactLoop");
        assertNotNull(videoExact);
        assertEquals(0, ((Number) videoExact.get("exportStartFrame")).intValue());
        assertEquals(59, ((Number) videoExact.get("exportEndFrame")).intValue());
        assertEquals(60, ((Number) videoExact.get("exportFrameCount")).intValue());

        // Execute VIDEO plan and verify native EditorVideoExportOptions has endFrame == 59 and
        // applyPhysicsAndMotionSync == true
        f.call(McpAnimationExportDomain.MEDIA_EXECUTE, (Map<String, Object>) videoPlan.get("executeRequest"));
        f.worker.runNext();
        assertNotNull(f.lastCommandRequest);
        final var videoOpts = (dev.turboism.sdk.cubism.command.EditorVideoExportOptions)
                f.lastCommandRequest.options().orElseThrow();
        assertEquals(0, videoOpts.startFrame());
        assertEquals(59, videoOpts.endFrame());
        assertTrue(videoOpts.applyPhysicsAndMotionSync());

        // 2. ANIMATED_GIF exactLoop with custom [10, 40) at 15fps -> native [10, 39], 15 frames
        // Also verify extended GIF options (colorCount, dither, supersampling, frameOptimization,
        // applyPhysicsAndMotionSync).
        final String gifGrant = f.grantFor(List.of("gif"));
        final Map<String, Object> gifPlan = f.call(
                McpAnimationExportDomain.MEDIA_PLAN,
                Map.of(
                        "operationId",
                        "media-gif-loop",
                        "grantId",
                        gifGrant,
                        "overwritePolicy",
                        "REPLACE_EXISTING",
                        "mediaKind",
                        "ANIMATED_GIF",
                        "options",
                        Map.of(
                                "exactLoop",
                                true,
                                "loopStartFrame",
                                10,
                                "loopEndFrame",
                                40,
                                "fps",
                                15.0,
                                "colorCount",
                                128,
                                "dither",
                                true,
                                "supersampling",
                                true,
                                "frameOptimization",
                                true,
                                "applyPhysicsAndMotionSync",
                                true)));
        assertEquals(true, gifPlan.get("ok"), gifPlan.toString());
        final Map<String, Object> gifExact = (Map<String, Object>) gifPlan.get("exactLoop");
        assertEquals(10, ((Number) gifExact.get("exportStartFrame")).intValue());
        assertEquals(39, ((Number) gifExact.get("exportEndFrame")).intValue());
        assertEquals(15, ((Number) gifExact.get("exportFrameCount")).intValue());

        final Map<String, Object> gifExec = f.call(
                McpAnimationExportDomain.MEDIA_EXECUTE,
                Map.of(
                        "operationId",
                        "media-gif-loop",
                        "snapshotId",
                        gifPlan.get("snapshotId"),
                        "grantId",
                        gifGrant,
                        "overwritePolicy",
                        "REPLACE_EXISTING"));
        assertEquals(true, gifExec.get("ok"), gifExec.toString());
        f.worker.runNext();
        assertNotNull(f.lastCommandRequest);
        final var gifOpts = (dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions)
                f.lastCommandRequest.options().orElseThrow();
        assertEquals(10, gifOpts.startFrame());
        assertEquals(39, gifOpts.endFrame());
        assertEquals(128, gifOpts.colorCount());
        assertTrue(gifOpts.dither());
        assertTrue(gifOpts.supersampling());
        assertTrue(gifOpts.frameOptimization());
        assertTrue(gifOpts.applyPhysicsAndMotionSync());

        // 3. PNG_SEQUENCE exactLoop: [0, 60) -> native [0, 59], with applyPhysicsAndMotionSync
        final String pngGrant = f.grantBundleFor(List.of("png"));
        final Map<String, Object> pngPlan = f.call(
                McpAnimationExportDomain.MEDIA_PLAN,
                Map.of(
                        "operationId",
                        "media-png-loop",
                        "grantId",
                        pngGrant,
                        "overwritePolicy",
                        "REPLACE_EXISTING",
                        "mediaKind",
                        "PNG_SEQUENCE",
                        "options",
                        Map.of("exactLoop", true, "applyPhysicsAndMotionSync", true)));
        assertEquals(true, pngPlan.get("ok"), pngPlan.toString());
        final Map<String, Object> pngExact = (Map<String, Object>) pngPlan.get("exactLoop");
        assertEquals(59, ((Number) pngExact.get("exportEndFrame")).intValue());

        final Map<String, Object> pngExec = f.call(
                McpAnimationExportDomain.MEDIA_EXECUTE,
                Map.of(
                        "operationId",
                        "media-png-loop",
                        "snapshotId",
                        pngPlan.get("snapshotId"),
                        "grantId",
                        pngGrant,
                        "overwritePolicy",
                        "REPLACE_EXISTING"));
        assertEquals(true, pngExec.get("ok"), pngExec.toString());
        f.worker.runNext();
        assertNotNull(f.lastCommandRequest);
        final var pngOpts = (dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions)
                f.lastCommandRequest.options().orElseThrow();
        assertEquals(0, pngOpts.startFrame());
        assertEquals(59, pngOpts.endFrame());
        assertTrue(pngOpts.applyPhysicsAndMotionSync());

        // 4. INEXACT_LOOP when export FPS does not divide loop period into integer frames
        // [0, 10) at 30fps exported at 25fps => 10 * 25 / 30 = 8.333...
        final Map<String, Object> inexact = f.call(
                McpAnimationExportDomain.MEDIA_PLAN,
                Map.of(
                        "operationId",
                        "media-inexact-loop",
                        "grantId",
                        videoGrant,
                        "overwritePolicy",
                        "REPLACE_EXISTING",
                        "mediaKind",
                        "VIDEO",
                        "options",
                        Map.of("exactLoop", true, "loopStartFrame", 0, "loopEndFrame", 10, "fps", 25.0)));
        assertEquals(false, inexact.get("ok"), inexact.toString());
        assertEquals("INEXACT_LOOP", inexact.get("error"));
        final Map<String, Object> details = (Map<String, Object>) inexact.get("details");
        assertNotNull(details);
        final List<Number> recommended = (List<Number>) details.get("recommendedFps");
        assertNotNull(recommended);
        assertFalse(recommended.isEmpty());
        assertTrue(recommended.stream().anyMatch(n -> Math.abs(n.doubleValue() - 30.0) < 1e-6));
    }

    @Test
    @SuppressWarnings("unchecked")
    void asyncAnimatedGifMediaExportExecutesCommandOffSwingEdtWithoutBlockingEdt() throws Exception {
        final var f = new Fixture();
        final CountDownLatch commandEntered = new CountDownLatch(1);
        final CountDownLatch releaseCommand = new CountDownLatch(1);
        f.onExecute = () -> {
            commandEntered.countDown();
            try {
                assertTrue(releaseCommand.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(ex);
            }
        };

        final String gifGrant = f.grantFor(List.of("gif"));
        final Map<String, Object> plan = f.call(
                McpAnimationExportDomain.MEDIA_PLAN,
                Map.of(
                        "operationId",
                        "media-gif-off-edt",
                        "grantId",
                        gifGrant,
                        "overwritePolicy",
                        "REPLACE_EXISTING",
                        "mediaKind",
                        "ANIMATED_GIF",
                        "options",
                        Map.of("fps", 15.0, "colorCount", 64, "supersampling", true)));
        assertEquals(true, plan.get("ok"), plan.toString());

        final Map<String, Object> started =
                f.call(McpAnimationExportDomain.MEDIA_EXECUTE, (Map<String, Object>) plan.get("executeRequest"));
        assertEquals(true, started.get("ok"), started.toString());
        assertEquals("QUEUED", started.get("phase"));

        final CompletableFuture<Void> workerRun = CompletableFuture.runAsync(f.worker::runNext);
        try {
            assertTrue(commandEntered.await(5, TimeUnit.SECONDS), "GIF command must start on worker thread");
            // Prove Swing EDT remains completely responsive while GIF export executes off-EDT.
            final java.util.concurrent.atomic.AtomicBoolean edtResponsive =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            javax.swing.SwingUtilities.invokeAndWait(() -> edtResponsive.set(true));
            assertTrue(edtResponsive.get(), "Swing EDT must remain responsive during async GIF export");
        } finally {
            releaseCommand.countDown();
        }
        workerRun.get(5, TimeUnit.SECONDS);

        assertFalse(f.lastCommandExecutedOnEdt, "EXPORT_ANIMATED_GIF must execute off the Swing EDT");
        assertNotNull(f.lastCommandRequest);
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorFileCommand.EXPORT_ANIMATED_GIF, f.lastCommandRequest.command());
        final Map<String, Object> done =
                f.call(McpAnimationExportDomain.MEDIA_RESULT, Map.of("operationId", "media-gif-off-edt"));
        assertEquals(true, done.get("ok"), done.toString());
        assertEquals("TERMINAL", done.get("phase"));
        assertEquals("WRITTEN", done.get("outcome"));
    }

    private static final class Fixture {
        int durationFrames = 60;
        int writes = 0;
        int grantCount = 0;
        byte[] written;
        dev.turboism.sdk.cubism.command.EditorFileCommandRequest lastCommandRequest;
        volatile boolean lastCommandExecutedOnEdt = true;
        Runnable onExecute = () -> {};
        CompletableFuture<UserFileWriteResult> pendingWrite;
        McpFileGrantDomainTest.Handle handle;
        final McpFileGrantDomainTest.Fixture grants = new McpFileGrantDomainTest.Fixture();
        final ManualExecutor worker = new ManualExecutor();
        final McpAnimationExportDomain domain;
        final McpToolCatalog catalog;
        long now = 0L;

        Fixture() {
            final UserFileAccessService files = (UserFileAccessService) Proxy.newProxyInstance(
                    UserFileAccessService.class.getClassLoader(),
                    new Class<?>[] {UserFileAccessService.class},
                    (proxy, method, args) -> {
                        if ("writeBytesAtomicBounded".equals(method.getName())) {
                            writes++;
                            written = (byte[]) args[1];
                            pendingWrite = new CompletableFuture<>();
                            return pendingWrite;
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final var execution = new McpExecutionBridge(new UiScheduler() {
                @Override
                public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable work) {
                    work.run();
                    return () -> {};
                }

                @Override
                public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(
                        final Runnable work, final java.time.Duration delay) {
                    work.run();
                    return () -> {};
                }
            });
            final AnimationAttribute attr = new AnimationAttribute() {
                @Override
                public String id() {
                    return "ParamAngleX";
                }

                @Override
                public String name() {
                    return "Angle X";
                }

                @Override
                public String guid() {
                    return "attr-1";
                }

                @Override
                public String effectId() {
                    return "Parameter";
                }

                @Override
                public Optional<ParameterId> parameterId() {
                    return Optional.of(new ParameterId("ParamAngleX"));
                }

                @Override
                public AnimationAttributeKind kind() {
                    return AnimationAttributeKind.FLOAT;
                }

                @Override
                public boolean active() {
                    return true;
                }

                @Override
                public boolean editable() {
                    return true;
                }

                @Override
                public List<AnimationKeyframe> keyframes() {
                    return List.of(keyframe(0, 0.0), keyframe(30, 15.0));
                }
            };
            final AnimationTrack track = new AnimationTrack() {
                @Override
                public String guid() {
                    return "track-1";
                }

                @Override
                public String name() {
                    return "Model";
                }

                @Override
                public AnimationTrackKind kind() {
                    return AnimationTrackKind.LIVE2D_MODEL;
                }

                @Override
                public int startFrame() {
                    return 0;
                }

                @Override
                public int durationFrames() {
                    return durationFrames;
                }

                @Override
                public List<Integer> keyframeFrames() {
                    return List.of(0, 30);
                }

                @Override
                public boolean visible() {
                    return true;
                }

                @Override
                public boolean editable() {
                    return true;
                }

                @Override
                public boolean muted() {
                    return false;
                }

                @Override
                public boolean repeat() {
                    return false;
                }

                @Override
                public List<AnimationTrack> children() {
                    return List.of();
                }

                @Override
                public List<AnimationAttribute> attributes() {
                    return List.of(attr);
                }

                @Override
                public Optional<String> linkedModelGuid() {
                    return Optional.empty();
                }

                @Override
                public Optional<String> linkedSceneGuid() {
                    return Optional.empty();
                }
            };
            final AnimationScene scene = new AnimationScene() {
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
                    return Map.of(15, "Half");
                }

                @Override
                public int startFrame() {
                    return 0;
                }

                @Override
                public int durationFrames() {
                    return durationFrames;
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
                    return true;
                }

                @Override
                public int workspaceStartFrame() {
                    return 0;
                }

                @Override
                public int workspaceEndFrame() {
                    return durationFrames;
                }

                @Override
                public List<AnimationTrack> tracks() {
                    return List.of(track);
                }

                @Override
                public int playheadFrame() {
                    return 0;
                }

                @Override
                public boolean current() {
                    return true;
                }

                @Override
                public AnimationCurveType defaultCurveType() {
                    return AnimationCurveType.LINEAR;
                }
            };
            final AnimationDocument doc = new AnimationDocument() {
                @Override
                public String animationName() {
                    return "MainAnim";
                }

                @Override
                public int sceneCount() {
                    return 1;
                }

                @Override
                public Optional<String> currentSceneName() {
                    return Optional.of("Scene1");
                }

                @Override
                public List<String> sceneNames() {
                    return List.of("Scene1");
                }

                @Override
                public List<AnimationScene> scenes() {
                    return List.of(scene);
                }
            };
            final Parameter angleX = (Parameter) Proxy.newProxyInstance(
                    Parameter.class.getClassLoader(),
                    new Class<?>[] {Parameter.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> new ParameterId("ParamAngleX");
                        case "name" -> Optional.of("Angle X");
                        case "getValue" -> 0.0f;
                        case "getMinimumValue" -> -30.0f;
                        case "getMaximumValue" -> 30.0f;
                        case "getDefaultValue" -> 0.0f;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final Parameters parameters = (Parameters) Proxy.newProxyInstance(
                    Parameters.class.getClassLoader(), new Class<?>[] {Parameters.class}, (proxy, method, args) -> {
                        if ("all".equals(method.getName())) {
                            return List.of(angleX);
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final Parts parts = (Parts) Proxy.newProxyInstance(
                    Parts.class.getClassLoader(), new Class<?>[] {Parts.class}, (proxy, method, args) -> {
                        if ("all".equals(method.getName())) {
                            return List.of();
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final Drawables drawables = (Drawables) Proxy.newProxyInstance(
                    Drawables.class.getClassLoader(), new Class<?>[] {Drawables.class}, (proxy, method, args) -> {
                        if ("all".equals(method.getName())) {
                            return List.of();
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                    Deformers.class.getClassLoader(), new Class<?>[] {Deformers.class}, (proxy, method, args) -> {
                        if ("all".equals(method.getName())) {
                            return List.of();
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final Glues glues = (Glues) Proxy.newProxyInstance(
                    Glues.class.getClassLoader(), new Class<?>[] {Glues.class}, (proxy, method, args) -> {
                        if ("all".equals(method.getName())) {
                            return List.of();
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                        if ("id".equals(method.getName())) {
                            return new dev.turboism.sdk.cubism.id.ModelId("model-1");
                        }
                        if ("name".equals(method.getName())) {
                            return "TestModel";
                        }
                        if ("animationDocuments".equals(method.getName())) {
                            return List.of(doc);
                        }
                        if ("parameters".equals(method.getName())) {
                            return parameters;
                        }
                        if ("parts".equals(method.getName())) {
                            return parts;
                        }
                        if ("drawables".equals(method.getName())) {
                            return drawables;
                        }
                        if ("deformers".equals(method.getName())) {
                            return deformers;
                        }
                        if ("glues".equals(method.getName())) {
                            return glues;
                        }
                        if ("openReadScope".equals(method.getName())) {
                            return (CubismModel.ReadScope) () -> {};
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final CubismModelAccess modelAccess = (CubismModelAccess) Proxy.newProxyInstance(
                    CubismModelAccess.class.getClassLoader(),
                    new Class<?>[] {CubismModelAccess.class},
                    (proxy, method, args) -> {
                        if ("active".equals(method.getName())) {
                            return model;
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "model" -> modelAccess;
                        case "activeDocument" -> Optional.empty();
                        case "coreRuntime" -> dev.turboism.sdk.cubism.core.CoreRuntimeInfo.unavailable();
                        case "physicsSimulator" ->
                            dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.unavailable();
                        case "expressionPose" ->
                            dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.unavailable();
                        case "owHitAreas" -> dev.turboism.sdk.cubism.owhitarea.OwHitAreaService.unavailable();
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final dev.turboism.sdk.cubism.command.EditorCommandService commands =
                    (dev.turboism.sdk.cubism.command.EditorCommandService) Proxy.newProxyInstance(
                            dev.turboism.sdk.cubism.command.EditorCommandService.class.getClassLoader(),
                            new Class<?>[] {dev.turboism.sdk.cubism.command.EditorCommandService.class},
                            (proxy, method, args) -> switch (method.getName()) {
                                case "isAvailable" -> true;
                                case "execute" -> {
                                    final var req = (dev.turboism.sdk.cubism.command.EditorFileCommandRequest) args[0];
                                    lastCommandExecutedOnEdt = javax.swing.SwingUtilities.isEventDispatchThread();
                                    onExecute.run();
                                    lastCommandRequest = req;
                                    yield new dev.turboism.sdk.cubism.command.EditorCommandResult(
                                            dev.turboism.sdk.cubism.command.EditorCommandResult.Status.EXECUTED,
                                            req.command().id());
                                }
                                default -> throw new UnsupportedOperationException(method.getName());
                            });
            this.domain =
                    new McpAnimationExportDomain(cubism, files, grants.domain, execution, commands, () -> now, worker);
            this.catalog = domain.tools();
        }

        public String grant() {
            final String id = "grant" + grantCount++;
            final var args = new LinkedHashMap<>(grants.args(id));
            args.put("mode", "WRITE");
            args.put("allowedExtensions", List.of("zip"));
            grants.call(McpFileGrantDomain.REQUEST, args);
            handle = new McpFileGrantDomainTest.Handle();
            handle.mode = UserFileMode.WRITE;
            grants.grant(handle);
            return (String) grants.status(id).get("grantId");
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> plan(final String operationId) {
            final var out = planFull(operationId, false);
            assertEquals(true, out.get("ok"), out.toString());
            return (Map<String, Object>) out.get("executeRequest");
        }

        Map<String, Object> planFull(final String operationId, final boolean includePreflight) {
            final Map<String, Object> args = new LinkedHashMap<>();
            args.put("operationId", operationId);
            args.put("grantId", grant());
            args.put("writePolicy", "REPLACE_AUTHORIZED_FILE");
            args.put("includePreflight", includePreflight);
            args.put(
                    "settings",
                    Map.of(
                            "baseName",
                            "Idle",
                            "kinds",
                            List.of("MOTION3", "EXP3", "POSE3", "FADE", "USERDATA3"),
                            "fadeInTime",
                            0.5,
                            "fadeOutTime",
                            0.5));
            args.put("budgets", Map.of("maxArchiveBytes", 1024 * 1024));
            return call(McpAnimationExportDomain.PLAN, args);
        }

        Map<String, Object> execute(final Map<String, Object> req) {
            return call(McpAnimationExportDomain.EXECUTE, req);
        }

        Map<String, Object> result(final String operationId) {
            return call(McpAnimationExportDomain.RESULT, Map.of("operationId", operationId));
        }

        Map<String, Object> cancel(final String operationId) {
            return call(McpAnimationExportDomain.CANCEL, Map.of("operationId", operationId));
        }

        public String grantFor(final List<String> extensions) {
            return grantFor(extensions, false);
        }

        public String grantBundleFor(final List<String> extensions) {
            return grantFor(extensions, true);
        }

        private String grantFor(final List<String> extensions, final boolean bundleScoped) {
            final String id = "grant" + grantCount++;
            final var args = new LinkedHashMap<>(grants.args(id));
            args.put("mode", "WRITE");
            args.put("allowedExtensions", extensions);
            if (bundleScoped) {
                args.put("bundleScoped", true);
            }
            grants.call(McpFileGrantDomain.REQUEST, args);
            handle = new McpFileGrantDomainTest.Handle();
            handle.mode = UserFileMode.WRITE;
            handle.bundleGrant = bundleScoped;
            grants.grant(handle);
            return (String) grants.status(id).get("grantId");
        }

        void complete(final boolean writtenOk) {
            pendingWrite.complete(new UserFileWriteResult(
                    writtenOk,
                    writtenOk
                            ? Optional.empty()
                            : Optional.of(new UserFileError(UserFileErrorCode.IO_FAILURE, "disk full"))));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final String tool, final Map<String, Object> args) {
            return McpRequestRegistry.inSession(grants.session, () -> {
                final var res = catalog.call(tool, new LinkedHashMap<>(args));
                return (Map<String, Object>) res.get("structuredContent");
            });
        }

        private static AnimationKeyframe keyframe(final int frame, final double value) {
            return new AnimationKeyframe() {
                @Override
                public int frame() {
                    return frame;
                }

                @Override
                public OptionalDouble value() {
                    return OptionalDouble.of(value);
                }

                @Override
                public Optional<Point2> pointValue() {
                    return Optional.empty();
                }

                @Override
                public Optional<AnimationCurveType> curveType() {
                    return Optional.of(AnimationCurveType.LINEAR);
                }

                @Override
                public Optional<AnimationBezierHandle> inHandle() {
                    return Optional.empty();
                }

                @Override
                public Optional<AnimationBezierHandle> outHandle() {
                    return Optional.empty();
                }
            };
        }
    }

    private static final class ManualExecutor extends AbstractExecutorService {
        final Queue<Runnable> tasks = new ArrayDeque<>();
        boolean shutdown;

        void runNext() {
            final Runnable next = tasks.poll();
            if (next != null) {
                next.run();
            }
        }

        @Override
        public void execute(final Runnable command) {
            if (shutdown) {
                throw new RejectedExecutionException();
            }
            tasks.add(command);
        }

        @Override
        public void shutdown() {
            shutdown = true;
        }

        @Override
        public List<Runnable> shutdownNow() {
            shutdown = true;
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return shutdown;
        }

        @Override
        public boolean isTerminated() {
            return shutdown && tasks.isEmpty();
        }

        @Override
        public boolean awaitTermination(final long timeout, final TimeUnit unit) {
            return true;
        }
    }
}
