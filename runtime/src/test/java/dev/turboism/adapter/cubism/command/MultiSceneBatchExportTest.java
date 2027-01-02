package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;
import static dev.turboism.adapter.cubism.command.batch.BatchSceneExportPlanner.SCENE_DOC_SCENE_SOURCE;
import static dev.turboism.adapter.cubism.command.batch.BatchSceneExportPlanner.SCENE_SOURCE_IS_EXPORT_MOTION_FILE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VideoAudioTrackSnapshot;
import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VideoRenderStaging;
import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.batch.BatchSceneExportPlanner;
import dev.turboism.adapter.cubism.command.batch.GeneratedBatchSceneExportCallSites;
import dev.turboism.adapter.cubism.command.batch.StagedVideoScene;
import dev.turboism.adapter.cubism.command.export.MediaFrameExportPipeline;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorMotionExportOptions;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import dev.turboism.sdk.cubism.command.export.EditorSceneExportScope;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class MultiSceneBatchExportTest {

    @TempDir
    Path tempDir;

    @Test
    void generatedBatchSceneExportCallSitesBindsAllSixAliasesAndFailsClosedOnMissingOrUnresolvable() {
        final FakeHost host = new FakeHost();
        host.addScene("guid-1", "Intro", true, "track-intro");
        host.addScene("guid-2", "Idle", false, "track-idle");

        final String contentOwner = FakeAnimationContent.class.getName().replace('.', '/');
        final String docOwner = FakeSceneDoc.class.getName().replace('.', '/');
        final String srcOwner = FakeSceneSource.class.getName().replace('.', '/');
        final String guidOwner = FakeGuid.class.getName().replace('.', '/');

        final List<StaticSelector> batchSelectors = List.of(
                StaticSelector.method(
                        ANIMATION_CONTENT_SCENE_DOCS,
                        contentOwner,
                        "getSceneDocs",
                        "()Ljava/util/List;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        SCENE_DOC_SCENE_SOURCE,
                        docOwner,
                        "getSceneSource",
                        "()L" + srcOwner + ";",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        SCENE_SOURCE_IS_EXPORT_MOTION_FILE,
                        srcOwner,
                        "isExportMotionFile",
                        "()Z",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        SCENE_SOURCE_SCENE_NAME,
                        srcOwner,
                        "getSceneName",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        SCENE_SOURCE_GUID, srcOwner, "getGuid", "()L" + guidOwner + ";", StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        FILE_GUID_VALUE, guidOwner, "getValue", "()Ljava/lang/String;", StaticSelector.ACCESS_PUBLIC));

        final VerifiedMemberResolver fullResolver = TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-ui.file-commands",
                Set.of("cubism.editor-ui.file-commands"),
                batchSelectors,
                MultiSceneBatchExportTest.class.getClassLoader());
        final GeneratedBatchSceneExportCallSites callSites = GeneratedBatchSceneExportCallSites.bind(fullResolver);
        try {
            assertNotNull(callSites.animationContentSceneDocs());
            assertNotNull(callSites.sceneDocSceneSource());
            assertNotNull(callSites.sceneSourceIsExportMotionFile());
            assertNotNull(callSites.sceneSourceSceneName());
            assertNotNull(callSites.sceneSourceGuid());
            assertNotNull(callSites.guidValue());
            assertFalse(callSites.isClosed());

            final List<BatchSceneExportPlanner.SceneEntry> scenes =
                    BatchSceneExportPlanner.enumerateScenes(callSites, host.content);
            assertEquals(2, scenes.size());
            assertEquals("Intro", scenes.get(0).sceneName());
            assertEquals("guid-1", scenes.get(0).guid());
            assertTrue(scenes.get(0).exportFlagged());
            assertEquals("Idle", scenes.get(1).sceneName());
            assertEquals("guid-2", scenes.get(1).guid());
            assertFalse(scenes.get(1).exportFlagged());
        } finally {
            callSites.close();
        }
        assertTrue(callSites.isClosed());

        // Omitting any single required alias must fail closed during bind().
        for (int omitIndex = 0; omitIndex < batchSelectors.size(); omitIndex++) {
            final List<StaticSelector> partial = new ArrayList<>(batchSelectors.size() - 1);
            for (int i = 0; i < batchSelectors.size(); i++) {
                if (i != omitIndex) {
                    partial.add(batchSelectors.get(i));
                }
            }
            final VerifiedMemberResolver missingResolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    "adapter.editor-ui.file-commands",
                    Set.of("cubism.editor-ui.file-commands"),
                    partial,
                    MultiSceneBatchExportTest.class.getClassLoader());
            assertThrows(
                    VerifiedAccessException.class,
                    () -> GeneratedBatchSceneExportCallSites.bind(missingResolver),
                    "Expected fail-closed bind when omitting "
                            + batchSelectors.get(omitIndex).alias());
        }

        // An unresolvable selector target must also fail closed during bind().
        final List<StaticSelector> brokenSelectors = new ArrayList<>(batchSelectors);
        brokenSelectors.set(
                0,
                StaticSelector.method(
                        ANIMATION_CONTENT_SCENE_DOCS,
                        contentOwner,
                        "nonExistentMethod",
                        "()Ljava/util/List;",
                        StaticSelector.ACCESS_PUBLIC));
        final VerifiedMemberResolver brokenResolver = TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-ui.file-commands",
                Set.of("cubism.editor-ui.file-commands"),
                brokenSelectors,
                MultiSceneBatchExportTest.class.getClassLoader());
        assertThrows(
                VerifiedAccessException.class,
                () -> GeneratedBatchSceneExportCallSites.bind(brokenResolver),
                "Expected fail-closed bind when a required selector fails resolution");
    }

    @Test
    void batchMotionExportFlaggedAndExplicitScenesPreservesActiveSceneAndUsesPerSceneTracks() throws Exception {
        final FakeHost host = new FakeHost();
        final FakeSceneDoc s1 = host.addScene("guid-1", "Intro", true, "track-intro");
        final FakeSceneDoc s2 = host.addScene("guid-2", "Idle", false, "track-idle");
        final FakeSceneDoc s3 = host.addScene("guid-3", "Wave", true, "track-wave");
        host.setActiveScene(s2);

        try (VerifiedEditorFileCommandOperations ops = host.openOperations("5.3.05")) {
            // 1. EXPORT_FLAGGED_SCENES exports s1 and s3, leaving active scene s2 untouched.
            final Path flaggedDir = Files.createDirectories(tempDir.resolve("motion-flagged"));
            final Path sentinel = flaggedDir.resolve("bundle.motion3.json");
            final EditorMotionExportOptions flaggedOpts = motionOptions(EditorSceneExportScope.exportFlaggedScenes());
            final EditorCommandResult flaggedResult = ops.exportMotion(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_MOTION,
                    sentinel,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    true,
                    Optional.of(flaggedOpts)));
            assertEquals(EditorCommandResult.Status.EXECUTED, flaggedResult.status());
            assertEquals(s2, host.activeScene);
            assertTrue(Files.isRegularFile(flaggedDir.resolve("Intro.motion3.json")));
            assertTrue(Files.isRegularFile(flaggedDir.resolve("Wave.motion3.json")));
            assertFalse(Files.exists(flaggedDir.resolve("Idle.motion3.json")));
            assertTrue(
                    Files.readString(flaggedDir.resolve("Intro.motion3.json")).contains("track-intro"));
            assertTrue(Files.readString(flaggedDir.resolve("Wave.motion3.json")).contains("track-wave"));

            // 2. EXPLICIT_SCENES matches by GUID and by scene name.
            final Path explicitDir = Files.createDirectories(tempDir.resolve("motion-explicit"));
            final EditorMotionExportOptions explicitOpts =
                    motionOptions(EditorSceneExportScope.explicitScenes(List.of("guid-2", "Intro")));
            final EditorCommandResult explicitResult = ops.exportMotion(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_MOTION,
                    explicitDir.resolve("bundle.motion3.json"),
                    EditorOverwritePolicy.REJECT_EXISTING,
                    true,
                    Optional.of(explicitOpts)));
            assertEquals(EditorCommandResult.Status.EXECUTED, explicitResult.status());
            assertTrue(Files.isRegularFile(explicitDir.resolve("Idle.motion3.json")));
            assertTrue(Files.isRegularFile(explicitDir.resolve("Intro.motion3.json")));
            assertFalse(Files.exists(explicitDir.resolve("Wave.motion3.json")));

            // 3. Single-scene ACTIVE_SCENE remains unchanged.
            final Path singleFile = tempDir.resolve("single.motion3.json");
            final EditorCommandResult singleResult = ops.exportMotion(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_MOTION,
                    singleFile,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    false,
                    Optional.of(EditorMotionExportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.EXECUTED, singleResult.status());
            assertTrue(Files.readString(singleFile).contains("track-idle"));
            assertEquals(s2, host.activeScene);
        }
    }

    @Test
    void batchExportFailsFastBeforeAnyDiskWriteOnEmptyUnknownCollisionNonBundleAndRejectExisting() throws Exception {
        final FakeHost host = new FakeHost();
        final FakeSceneDoc s1 = host.addScene("guid-1", "Scene/A", false, "track-1");
        final FakeSceneDoc s2 = host.addScene("guid-2", "Scene_A", false, "track-2");
        host.setActiveScene(s1);

        try (VerifiedEditorFileCommandOperations ops = host.openOperations("5.3.05")) {
            // 1. Empty EXPORT_FLAGGED_SCENES -> INVALID_STATE, 0 files written.
            final Path emptyDir = Files.createDirectories(tempDir.resolve("empty-flagged"));
            final EditorCommandResult emptyResult = ops.exportMotion(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_MOTION,
                    emptyDir.resolve("out.motion3.json"),
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    true,
                    Optional.of(motionOptions(EditorSceneExportScope.exportFlaggedScenes()))));
            assertEquals(EditorCommandResult.Status.INVALID_STATE, emptyResult.status());
            assertEquals(0, Files.list(emptyDir).count());

            // 2. Unknown explicit scene -> REJECTED, 0 files written.
            final Path unknownDir = Files.createDirectories(tempDir.resolve("unknown-explicit"));
            final EditorCommandResult unknownResult = ops.exportMotion(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_MOTION,
                    unknownDir.resolve("out.motion3.json"),
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    true,
                    Optional.of(motionOptions(EditorSceneExportScope.explicitScenes(List.of("guid-1", "missing"))))));
            assertEquals(EditorCommandResult.Status.REJECTED, unknownResult.status());
            assertEquals(0, Files.list(unknownDir).count());

            // 3. Filename collision after sanitization ("Scene/A" vs "Scene_A") -> REJECTED, 0 files written.
            final Path collideDir = Files.createDirectories(tempDir.resolve("collide"));
            final EditorCommandResult collideResult = ops.exportMotion(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_MOTION,
                    collideDir.resolve("out.motion3.json"),
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    true,
                    Optional.of(motionOptions(EditorSceneExportScope.explicitScenes(List.of("guid-1", "guid-2"))))));
            assertEquals(EditorCommandResult.Status.REJECTED, collideResult.status());
            assertEquals(0, Files.list(collideDir).count());

            // 4. Non-bundle grant for multi-scene export -> REJECTED, 0 files written.
            final Path nonBundleFile = tempDir.resolve("non-bundle.motion3.json");
            final EditorCommandResult nonBundleResult = ops.exportMotion(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_MOTION,
                    nonBundleFile,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    false,
                    Optional.of(motionOptions(EditorSceneExportScope.explicitScenes(List.of("guid-1"))))));
            assertEquals(EditorCommandResult.Status.REJECTED, nonBundleResult.status());
            assertFalse(Files.exists(nonBundleFile));

            // 5. Existing target with REJECT_EXISTING -> REJECTED, existing file untouched.
            final Path existingDir = Files.createDirectories(tempDir.resolve("reject-existing"));
            final Path existingFile = existingDir.resolve("Scene_A.motion3.json");
            Files.writeString(existingFile, "ORIGINAL");
            final EditorCommandResult rejectExisting = ops.exportMotion(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_MOTION,
                    existingDir.resolve("out.motion3.json"),
                    EditorOverwritePolicy.REJECT_EXISTING,
                    true,
                    Optional.of(motionOptions(EditorSceneExportScope.explicitScenes(List.of("guid-1"))))));
            assertEquals(EditorCommandResult.Status.REJECTED, rejectExisting.status());
            assertEquals("ORIGINAL", Files.readString(existingFile));
        }
    }

    @Test
    void batchPngGifAndVideoStagingExportAcrossMultipleScenes() throws Exception {
        final FakeHost host = new FakeHost();
        final FakeSceneDoc s1 = host.addScene("guid-a", "Alpha", true, "track-a");
        final FakeSceneDoc s2 = host.addScene("guid-b", "Beta", true, "track-b");
        host.setActiveScene(s1);

        try (VerifiedEditorFileCommandOperations ops = host.openOperations("5.3.05")) {
            // 1. Batch PNG sequence -> <bundle>/<sceneName>/<sceneName>_0000.png
            final Path pngDir = Files.createDirectories(tempDir.resolve("png-batch"));
            final EditorPngSequenceExportOptions pngOpts = new EditorPngSequenceExportOptions(
                    16, 16, 30.0, 0, 1, true, 90, 4, EditorSceneExportScope.exportFlaggedScenes());
            final EditorCommandResult pngResult = ops.exportSceneAsPngSequence(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_PNG_SEQUENCE,
                    pngDir.resolve("frame.png"),
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    true,
                    Optional.of(pngOpts)));
            assertEquals(EditorCommandResult.Status.EXECUTED, pngResult.status());
            assertTrue(Files.isRegularFile(pngDir.resolve("Alpha").resolve("Alpha_0000.png")));
            assertTrue(Files.isRegularFile(pngDir.resolve("Alpha").resolve("Alpha_0001.png")));
            assertTrue(Files.isRegularFile(pngDir.resolve("Beta").resolve("Beta_0000.png")));
            assertTrue(Files.isRegularFile(pngDir.resolve("Beta").resolve("Beta_0001.png")));

            // 2. Batch animated GIF -> <bundle>/<sceneName>.gif
            final Path gifDir = Files.createDirectories(tempDir.resolve("gif-batch"));
            final EditorAnimatedGifExportOptions gifOpts = new EditorAnimatedGifExportOptions(
                    16,
                    16,
                    15.0,
                    0,
                    1,
                    false,
                    true,
                    80,
                    EditorSceneExportScope.explicitScenes(List.of("guid-b", "Alpha")));
            final EditorCommandResult gifResult = ops.exportSceneAsAnimatedGif(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_ANIMATED_GIF,
                    gifDir.resolve("out.gif"),
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    true,
                    Optional.of(gifOpts)));
            assertEquals(EditorCommandResult.Status.EXECUTED, gifResult.status());
            assertTrue(Files.isRegularFile(gifDir.resolve("Beta.gif")));
            assertTrue(Files.isRegularFile(gifDir.resolve("Alpha.gif")));
            assertEquals(2, host.gifExportCalls.get());

            // 3. Batch video staging on EDT -> 2 staged scenes with independent temp dirs + target paths
            final Path videoDir = Files.createDirectories(tempDir.resolve("video-batch"));
            final EditorVideoExportOptions videoOpts = new EditorVideoExportOptions(
                    16,
                    16,
                    30.0,
                    0,
                    1,
                    false,
                    90,
                    false,
                    EditorVideoExportOptions.VideoFormat.MP4,
                    EditorSceneExportScope.exportFlaggedScenes());
            final ResolvedEditorFileCommand videoCmd = new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_VIDEO,
                    videoDir.resolve("out.mp4"),
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    true,
                    Optional.of(videoOpts));
            final VideoRenderStaging staging = ops.renderVideoFramesOnEdt(videoCmd);
            assertEquals(null, staging.immediateResult());
            assertEquals(2, staging.batchScenes().size());
            final StagedVideoScene<VideoAudioTrackSnapshot> first =
                    staging.batchScenes().get(0);
            final StagedVideoScene<VideoAudioTrackSnapshot> second =
                    staging.batchScenes().get(1);
            assertEquals(videoDir.resolve("Alpha.mp4").toAbsolutePath().normalize(), first.outputFile());
            assertEquals(videoDir.resolve("Beta.mp4").toAbsolutePath().normalize(), second.outputFile());
            assertNotNull(first.tempDir());
            assertNotNull(second.tempDir());
            assertTrue(Files.isRegularFile(first.tempDir().resolve("frame_000000.png")));
            assertTrue(Files.isRegularFile(second.tempDir().resolve("frame_000000.png")));

            // Off-EDT encode (whether ffmpeg is installed or not) must always clean up staged temp dirs.
            ops.encodeRenderedVideoOffEdt(videoCmd, staging);
            assertFalse(Files.exists(first.tempDir()));
            assertFalse(Files.exists(second.tempDir()));
        }
    }

    @Test
    void batchPngAndVideoExportEnforceRenderContextPolarityPhysicsAndFailClosedOnCubism51() throws Exception {
        final FakeHost host = new FakeHost();
        final FakeSceneDoc s1 = host.addScene("guid-a", "Alpha", true, "track-a");
        host.addScene("guid-b", "Beta", true, "track-b");
        host.setActiveScene(s1);

        // 1. Cubism 5.3.05 (6-arg): physics=true & transparentBackground=false -> (true, true, false)
        FakeRenderContext.RECORDED.clear();
        try (VerifiedEditorFileCommandOperations ops53 = host.openOperations("5.3.05")) {
            final Path pngDir = Files.createDirectories(tempDir.resolve("png-batch-53"));
            final EditorPngSequenceExportOptions pngOpts = new EditorPngSequenceExportOptions(
                    16, 16, 30.0, 0, 1, false, 90, 4, EditorSceneExportScope.exportFlaggedScenes(), true);
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    ops53.exportSceneAsPngSequence(new ResolvedEditorFileCommand(
                                    EditorFileCommand.EXPORT_PNG_SEQUENCE,
                                    pngDir.resolve("frame.png"),
                                    EditorOverwritePolicy.REPLACE_EXISTING,
                                    true,
                                    Optional.of(pngOpts)))
                            .status());
            assertEquals(2, FakeRenderContext.RECORDED.size());
            for (final FakeRenderContext ctx : FakeRenderContext.RECORDED) {
                assertTrue(ctx.usedSixArgConstructor);
                assertTrue(ctx.applyPhysicsAndMotionSync);
                assertTrue(ctx.showCanvasBackground);
                assertFalse(ctx.showWatermark);
            }

            FakeRenderContext.RECORDED.clear();
            final Path videoDir = Files.createDirectories(tempDir.resolve("video-batch-53"));
            final EditorVideoExportOptions videoOpts = new EditorVideoExportOptions(
                    16,
                    16,
                    30.0,
                    0,
                    1,
                    true,
                    90,
                    false,
                    EditorVideoExportOptions.VideoFormat.MOV,
                    EditorSceneExportScope.exportFlaggedScenes(),
                    true);
            final ResolvedEditorFileCommand videoCmd = new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_VIDEO,
                    videoDir.resolve("out.mov"),
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    true,
                    Optional.of(videoOpts));
            final VideoRenderStaging staging = ops53.renderVideoFramesOnEdt(videoCmd);
            assertEquals(null, staging.immediateResult());
            assertEquals(2, FakeRenderContext.RECORDED.size());
            for (final FakeRenderContext ctx : FakeRenderContext.RECORDED) {
                assertTrue(ctx.usedSixArgConstructor);
                assertTrue(ctx.applyPhysicsAndMotionSync);
                assertFalse(ctx.showCanvasBackground);
                assertFalse(ctx.showWatermark);
            }
            ops53.encodeRenderedVideoOffEdt(videoCmd, staging);
        }

        // 2. Cubism 5.1.03 (5-arg): transparentBackground=false -> showCanvasBackground=true;
        // applyPhysicsAndMotionSync=true -> UNAVAILABLE for both batch PNG and batch video
        FakeRenderContext.RECORDED.clear();
        try (VerifiedEditorFileCommandOperations ops51 = host.openOperations("5.1.03")) {
            final Path pngDir = Files.createDirectories(tempDir.resolve("png-batch-51"));
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    ops51.exportSceneAsPngSequence(new ResolvedEditorFileCommand(
                                    EditorFileCommand.EXPORT_PNG_SEQUENCE,
                                    pngDir.resolve("frame.png"),
                                    EditorOverwritePolicy.REPLACE_EXISTING,
                                    true,
                                    Optional.of(new EditorPngSequenceExportOptions(
                                            16,
                                            16,
                                            30.0,
                                            0,
                                            1,
                                            false,
                                            90,
                                            4,
                                            EditorSceneExportScope.exportFlaggedScenes()))))
                            .status());
            assertEquals(2, FakeRenderContext.RECORDED.size());
            for (final FakeRenderContext ctx : FakeRenderContext.RECORDED) {
                assertFalse(ctx.usedSixArgConstructor);
                assertTrue(ctx.showCanvasBackground);
                assertFalse(ctx.showWatermark);
            }

            FakeRenderContext.RECORDED.clear();
            assertEquals(
                    EditorCommandResult.Status.UNAVAILABLE,
                    ops51.exportSceneAsPngSequence(new ResolvedEditorFileCommand(
                                    EditorFileCommand.EXPORT_PNG_SEQUENCE,
                                    pngDir.resolve("physics.png"),
                                    EditorOverwritePolicy.REPLACE_EXISTING,
                                    true,
                                    Optional.of(new EditorPngSequenceExportOptions(
                                            16,
                                            16,
                                            30.0,
                                            0,
                                            1,
                                            true,
                                            90,
                                            4,
                                            EditorSceneExportScope.exportFlaggedScenes(),
                                            true))))
                            .status());
            assertTrue(FakeRenderContext.RECORDED.isEmpty());

            final Path video51Dir = Files.createDirectories(tempDir.resolve("video-batch-51-physics"));
            final VideoRenderStaging video51Unavailable = ops51.renderVideoFramesOnEdt(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_VIDEO,
                    video51Dir.resolve("out.mp4"),
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    true,
                    Optional.of(new EditorVideoExportOptions(
                            16,
                            16,
                            30.0,
                            0,
                            1,
                            false,
                            90,
                            false,
                            EditorVideoExportOptions.VideoFormat.MP4,
                            EditorSceneExportScope.exportFlaggedScenes(),
                            true))));
            assertNotNull(video51Unavailable.immediateResult());
            assertEquals(
                    EditorCommandResult.Status.UNAVAILABLE,
                    video51Unavailable.immediateResult().status());
            assertTrue(FakeRenderContext.RECORDED.isEmpty());
        }
    }

    @Test
    void batchPngSequenceUsesPerFrameEdtDispatchOffEdtFastPngNonDefaultQualityAndDuplicateCopy() throws Exception {
        final FakeHost host = new FakeHost();
        final FakeSceneDoc s1 = host.addScene("guid-a", "Alpha", true, "track-a");
        host.addScene("guid-b", "Beta", true, "track-b");
        host.setActiveScene(s1);

        final ExecutorService encodeExecutor =
                RuntimeThreads.fixedLane(2, 32, RuntimeThreads.daemonThreads("turboism-test-batch-png"));
        FakeRenderContext.resetInstrumentation();
        FakeWritableImage.WRITE_IMAGE_CALLS.set(0);
        try (VerifiedEditorFileCommandOperations ops = host.openOperations("5.3.05")) {
            final VerifiedMediaExportCommandExecutor executor = new VerifiedMediaExportCommandExecutor(ops);
            final List<Boolean> recordedUseFastDefault = new CopyOnWriteArrayList<>();
            final List<Boolean> recordedEncodeOnEdt = new CopyOnWriteArrayList<>();
            final MediaFrameExportPipeline.Factory spyFactory = (w, h, count) -> MediaFrameExportPipeline.create(
                    encodeExecutor,
                    (snapshot, targetFile, quality, useFastDefault, singleFrame) -> {
                        recordedUseFastDefault.add(useFastDefault);
                        recordedEncodeOnEdt.add(SwingUtilities.isEventDispatchThread());
                        MediaFrameExportPipeline.DEFAULT_ENCODER.encode(
                                snapshot, targetFile, quality, useFastDefault, singleFrame);
                    },
                    4,
                    count <= 1);

            // 1. Default quality (100) + 60fps from 30fps scene -> 4 output frames per scene, only 2 unique renders per
            // scene.
            final Path defaultDir = Files.createDirectories(tempDir.resolve("png-fast-default"));
            final EditorCommandResult defaultRes = executor.exportSceneAsPngSequence(
                    new ResolvedEditorFileCommand(
                            EditorFileCommand.EXPORT_PNG_SEQUENCE,
                            defaultDir.resolve("frame.png"),
                            EditorOverwritePolicy.REPLACE_EXISTING,
                            true,
                            Optional.of(new EditorPngSequenceExportOptions(
                                    16, 16, 60.0, 0, 1, true, 100, 4, EditorSceneExportScope.exportFlaggedScenes()))),
                    spyFactory);
            assertEquals(EditorCommandResult.Status.EXECUTED, defaultRes.status());
            assertEquals(
                    4,
                    FakeRenderContext.RENDER_CALLS.get(),
                    "Duplicate frames must be copied off-EDT, not re-rendered");
            assertEquals(4, recordedUseFastDefault.size(), "Only unique frames should invoke PNG encoder");
            assertTrue(
                    recordedUseFastDefault.stream().allMatch(Boolean::booleanValue),
                    "quality=100 must use FastPngEncoder");
            assertTrue(recordedEncodeOnEdt.stream().noneMatch(Boolean::booleanValue), "PNG encoding must run off-EDT");
            assertTrue(FakeRenderContext.ALL_RENDERS_ON_EDT.get(), "Host renderFrame must execute on EDT");
            assertTrue(FakeRenderContext.ALL_DISPOSES_ON_EDT.get(), "Host dispose must execute on EDT");
            assertEquals(2, FakeRenderContext.DISPOSE_CALLS.get());
            assertEquals(0, FakeWritableImage.WRITE_IMAGE_CALLS.get(), "BufferedImage frames must bypass writeImage");
            for (final String sceneName : List.of("Alpha", "Beta")) {
                for (int i = 0; i < 4; i++) {
                    assertTrue(Files.isRegularFile(
                            defaultDir.resolve(sceneName).resolve(sceneName + "_000" + i + ".png")));
                }
            }

            // 2. Non-default quality (25) -> routes off-EDT ImageWriter (useFastDefault=false) with pixel parity.
            recordedUseFastDefault.clear();
            recordedEncodeOnEdt.clear();
            final Path customDir = Files.createDirectories(tempDir.resolve("png-custom-quality"));
            final EditorCommandResult customRes = executor.exportSceneAsPngSequence(
                    new ResolvedEditorFileCommand(
                            EditorFileCommand.EXPORT_PNG_SEQUENCE,
                            customDir.resolve("frame.png"),
                            EditorOverwritePolicy.REPLACE_EXISTING,
                            true,
                            Optional.of(new EditorPngSequenceExportOptions(
                                    16, 16, 30.0, 0, 1, true, 25, 4, EditorSceneExportScope.exportFlaggedScenes()))),
                    spyFactory);
            assertEquals(EditorCommandResult.Status.EXECUTED, customRes.status());
            assertFalse(recordedUseFastDefault.isEmpty());
            assertTrue(
                    recordedUseFastDefault.stream().noneMatch(Boolean::booleanValue),
                    "quality=25 must set useFastDefault=false");
            assertTrue(
                    recordedEncodeOnEdt.stream().noneMatch(Boolean::booleanValue),
                    "Non-default quality must encode off-EDT");

            final BufferedImage fastDecoded = ImageIO.read(
                    defaultDir.resolve("Alpha").resolve("Alpha_0000.png").toFile());
            final BufferedImage customDecoded = ImageIO.read(
                    customDir.resolve("Alpha").resolve("Alpha_0000.png").toFile());
            assertNotNull(fastDecoded);
            assertNotNull(customDecoded);
            assertEquals(fastDecoded.getWidth(), customDecoded.getWidth());
            assertEquals(fastDecoded.getHeight(), customDecoded.getHeight());
            assertEquals(fastDecoded.getRGB(0, 0), customDecoded.getRGB(0, 0));
        } finally {
            FakeRenderContext.resetInstrumentation();
            encodeExecutor.shutdownNow();
        }
    }

    @Test
    void batchVideoPipelinedExportThroughExecutorOverlapsAndCleansUpOnFault() throws Exception {
        final FakeHost host = new FakeHost();
        final FakeSceneDoc s1 = host.addScene("guid-a", "Alpha", true, "track-a");
        host.addScene("guid-b", "Beta", true, "track-b");
        host.addScene("guid-c", "Gamma", true, "track-c");
        host.setActiveScene(s1);

        final ExecutorService encodeLane =
                RuntimeThreads.fixedLane(1, 16, RuntimeThreads.daemonThreads("turboism-test-exec-vid-encode"));
        final ExecutorService pngLane =
                RuntimeThreads.fixedLane(2, 32, RuntimeThreads.daemonThreads("turboism-test-exec-vid-png"));
        FakeRenderContext.resetInstrumentation();
        try (VerifiedEditorFileCommandOperations ops = host.openOperations("5.3.05")) {
            final VerifiedMediaExportCommandExecutor executor = new VerifiedMediaExportCommandExecutor(ops);
            final Path videoDir = Files.createDirectories(tempDir.resolve("exec-pipelined-video"));
            final EditorVideoExportOptions opts = new EditorVideoExportOptions(
                    16,
                    16,
                    30.0,
                    0,
                    1,
                    false,
                    90,
                    false,
                    EditorVideoExportOptions.VideoFormat.MP4,
                    EditorSceneExportScope.exportFlaggedScenes());
            final ResolvedEditorFileCommand cmd = new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_VIDEO,
                    videoDir.resolve("out.mp4"),
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    true,
                    Optional.of(opts));

            final List<Path> stagedDirs = new CopyOnWriteArrayList<>();
            final CountDownLatch firstEncodeStarted = new CountDownLatch(1);
            final EditorCommandResult result = executor.exportSceneAsVideoBatch(
                    cmd,
                    opts,
                    (w, h, count) -> MediaFrameExportPipeline.create(
                            pngLane, MediaFrameExportPipeline.DEFAULT_ENCODER, 2, count <= 1),
                    (scene, encodeOpts) -> {
                        assertFalse(SwingUtilities.isEventDispatchThread());
                        stagedDirs.add(scene.tempDir());
                        assertTrue(Files.isRegularFile(scene.tempDir().resolve("frame_000000.png")));
                        firstEncodeStarted.countDown();
                        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, "file.export_video");
                    },
                    encodeLane,
                    2);
            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertTrue(firstEncodeStarted.await(5, TimeUnit.SECONDS));
            assertEquals(3, stagedDirs.size());
            assertEquals(3, FakeRenderContext.DISPOSE_CALLS.get());
            assertTrue(FakeRenderContext.ALL_RENDERS_ON_EDT.get());
            assertTrue(FakeRenderContext.ALL_DISPOSES_ON_EDT.get());
            for (final Path dir : stagedDirs) {
                assertFalse(Files.exists(dir), "Temp dir must be removed immediately after encode: " + dir);
            }

            // Fault injection: throw on the 3rd renderFrame (during scene 1) -> returns FAILED, disposes all contexts,
            // cleans up all temp dirs.
            FakeRenderContext.resetInstrumentation();
            FakeRenderContext.FAIL_ON_RENDER_CALL.set(3);
            final List<Path> faultDirs = new CopyOnWriteArrayList<>();
            final EditorCommandResult faultResult = executor.exportSceneAsVideoBatch(
                    cmd,
                    opts,
                    (w, h, count) -> MediaFrameExportPipeline.create(
                            pngLane, MediaFrameExportPipeline.DEFAULT_ENCODER, 2, count <= 1),
                    (scene, encodeOpts) -> {
                        faultDirs.add(scene.tempDir());
                        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, "file.export_video");
                    },
                    encodeLane,
                    2);
            assertEquals(EditorCommandResult.Status.FAILED, faultResult.status());
            assertEquals(
                    FakeRenderContext.RECORDED.size(),
                    FakeRenderContext.DISPOSE_CALLS.get(),
                    "Every created render context must be disposed on EDT after fault");
            for (final Path dir : faultDirs) {
                assertFalse(Files.exists(dir), "Temp dir must be cleaned up on fault: " + dir);
            }
        } finally {
            FakeRenderContext.resetInstrumentation();
            encodeLane.shutdownNow();
            pngLane.shutdownNow();
        }
    }

    @Test
    void batchMotionExportStreamsPerSceneAcrossIndependentEdtDispatchesAndCleansUpOnFailure() throws Exception {
        final FakeHost host = new FakeHost();
        final FakeSceneDoc s1 = host.addScene("guid-1", "Intro", true, "track-intro");
        final FakeSceneDoc s2 = host.addScene("guid-2", "Middle", true, "track-middle");
        final FakeSceneDoc s3 = host.addScene("guid-3", "Outro", true, "track-outro");
        host.setActiveScene(s1);

        assertFalse(SwingUtilities.isEventDispatchThread(), "test must invoke batch export from a non-EDT thread");

        try (VerifiedEditorFileCommandOperations ops = host.openOperations("5.3.05")) {
            // 1. Happy path: 1 plan EDT hop + 3 per-scene EDT hops, streaming staging files written off-EDT.
            final Path streamDir = Files.createDirectories(tempDir.resolve("motion-streaming"));
            final List<Boolean> exportOnEdt = new ArrayList<>();
            final List<Long> stagedCountsDuringExport = new ArrayList<>();
            final var baseline = dev.turboism.ui.host.EdtDispatch.labelSnapshot();
            FakeMotionExporter.HOOK = (doc, track) -> {
                exportOnEdt.add(SwingUtilities.isEventDispatchThread());
                try (var files = Files.list(streamDir)) {
                    stagedCountsDuringExport.add(
                            files.filter(p -> p.getFileName().toString().endsWith(".tmp"))
                                    .count());
                } catch (IOException ex) {
                    throw new IllegalStateException(ex);
                }
                return "{\"scene\":\"" + doc.source.sceneName + "\",\"track\":\"" + track.name + "\"}";
            };
            try {
                final EditorCommandResult result = ops.exportMotion(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_MOTION,
                        streamDir.resolve("bundle.motion3.json"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        true,
                        Optional.of(motionOptions(EditorSceneExportScope.exportFlaggedScenes()))));
                assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            } finally {
                FakeMotionExporter.HOOK = null;
            }
            assertEquals(List.of(Boolean.TRUE, Boolean.TRUE, Boolean.TRUE), exportOnEdt);
            // Scene 1 sees 0 staged temp files, Scene 2 sees 1, Scene 3 sees 2 (proving streaming write between hops).
            assertEquals(List.of(0L, 1L, 2L), stagedCountsDuringExport);
            assertEquals(1L, dispatchedSince(baseline, VerifiedMotionCommandExecutor.MOTION_BATCH_PLAN_LABEL));
            assertEquals(3L, dispatchedSince(baseline, VerifiedMotionCommandExecutor.MOTION_BATCH_SCENE_LABEL));
            assertTrue(Files.isRegularFile(streamDir.resolve("Intro.motion3.json")));
            assertTrue(Files.isRegularFile(streamDir.resolve("Middle.motion3.json")));
            assertTrue(Files.isRegularFile(streamDir.resolve("Outro.motion3.json")));
            try (var files = Files.list(streamDir)) {
                assertEquals(
                        0L,
                        files.filter(p -> p.getFileName().toString().endsWith(".tmp"))
                                .count(),
                        "all temporary staging files must be cleaned up after commit");
            }

            // 2. Serialization returning blank on 2nd scene -> FAILED, zero .motion3.json and zero .tmp left behind.
            final Path blankFailDir = Files.createDirectories(tempDir.resolve("motion-blank-fail"));
            FakeMotionExporter.HOOK =
                    (doc, track) -> doc == s2 ? "   " : "{\"scene\":\"" + doc.source.sceneName + "\"}";
            try {
                final EditorCommandResult blankResult = ops.exportMotion(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_MOTION,
                        blankFailDir.resolve("bundle.motion3.json"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        true,
                        Optional.of(motionOptions(EditorSceneExportScope.exportFlaggedScenes()))));
                assertEquals(EditorCommandResult.Status.FAILED, blankResult.status());
            } finally {
                FakeMotionExporter.HOOK = null;
            }
            try (var files = Files.list(blankFailDir)) {
                assertEquals(0L, files.count(), "blank serialization failure must leave no outputs or temp files");
            }

            // 3. Document closed between scene 1 and scene 2 -> INVALID_STATE, scene 2 never invoked, zero files left.
            final Path closedDir = Files.createDirectories(tempDir.resolve("motion-closed-mid-batch"));
            final List<String> exportedNames = new ArrayList<>();
            FakeMotionExporter.HOOK = (doc, track) -> {
                exportedNames.add(doc.source.sceneName);
                if (doc == s1) {
                    host.view.doc = null;
                }
                return "{\"scene\":\"" + doc.source.sceneName + "\"}";
            };
            try {
                final EditorCommandResult closedResult = ops.exportMotion(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_MOTION,
                        closedDir.resolve("bundle.motion3.json"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        true,
                        Optional.of(motionOptions(EditorSceneExportScope.exportFlaggedScenes()))));
                assertEquals(EditorCommandResult.Status.INVALID_STATE, closedResult.status());
            } finally {
                FakeMotionExporter.HOOK = null;
                host.setActiveScene(s1);
            }
            assertEquals(List.of("Intro"), exportedNames, "closed document must abort before invoking scene 2 export");
            try (var files = Files.list(closedDir)) {
                assertEquals(0L, files.count(), "mid-batch document close must clean up staged temp files");
            }

            // 4. Late REJECT_EXISTING conflict appearing during export -> REJECTED, no partial commit, zero temp files.
            final Path lateConflictDir = Files.createDirectories(tempDir.resolve("motion-late-conflict"));
            final Path conflictingTarget = lateConflictDir.resolve("Outro.motion3.json");
            FakeMotionExporter.HOOK = (doc, track) -> {
                if (doc == s2) {
                    try {
                        Files.writeString(conflictingTarget, "CONFLICT", StandardCharsets.UTF_8);
                    } catch (IOException ex) {
                        throw new IllegalStateException(ex);
                    }
                }
                return "{\"scene\":\"" + doc.source.sceneName + "\"}";
            };
            try {
                final EditorCommandResult conflictResult = ops.exportMotion(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_MOTION,
                        lateConflictDir.resolve("bundle.motion3.json"),
                        EditorOverwritePolicy.REJECT_EXISTING,
                        true,
                        Optional.of(motionOptions(EditorSceneExportScope.exportFlaggedScenes()))));
                assertEquals(EditorCommandResult.Status.REJECTED, conflictResult.status());
            } finally {
                FakeMotionExporter.HOOK = null;
            }
            assertFalse(Files.exists(lateConflictDir.resolve("Intro.motion3.json")));
            assertFalse(Files.exists(lateConflictDir.resolve("Middle.motion3.json")));
            assertEquals("CONFLICT", Files.readString(conflictingTarget, StandardCharsets.UTF_8));
            try (var files = Files.list(lateConflictDir)) {
                assertEquals(
                        0L,
                        files.filter(p -> p.getFileName().toString().endsWith(".tmp"))
                                .count(),
                        "late REJECT_EXISTING conflict must clean up all temp files");
            }

            // 5. Worker thread interrupted before batch export -> FAILED, zero files left.
            final Path interruptDir = Files.createDirectories(tempDir.resolve("motion-interrupted"));
            Thread.currentThread().interrupt();
            try {
                final EditorCommandResult interruptedResult = ops.exportMotion(new ResolvedEditorFileCommand(
                        EditorFileCommand.EXPORT_MOTION,
                        interruptDir.resolve("bundle.motion3.json"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        true,
                        Optional.of(motionOptions(EditorSceneExportScope.exportFlaggedScenes()))));
                assertEquals(EditorCommandResult.Status.FAILED, interruptedResult.status());
            } finally {
                Thread.interrupted();
            }
            try (var files = Files.list(interruptDir)) {
                assertEquals(0L, files.count(), "interrupted batch export must leave no outputs or temp files");
            }
        }
    }

    private static long dispatchedSince(final java.util.Map<String, long[]> baseline, final String label) {
        final long[] before = baseline.get(label);
        final long[] after = dev.turboism.ui.host.EdtDispatch.labelSnapshot().get(label);
        return (after == null ? 0L : after[0]) - (before == null ? 0L : before[0]);
    }

    private static EditorMotionExportOptions motionOptions(final EditorSceneExportScope scope) {
        return new EditorMotionExportOptions(
                EditorModelTrackTarget.first(),
                false,
                EditorMotionExportOptions.ParameterExportMode.ALL_PARAMETERS,
                EditorMotionExportOptions.PartOpacityExportMode.ALL_PARTS,
                EditorMotionExportOptions.CurveExportMode.EXPORT,
                EditorMotionExportOptions.CurveExportMode.EXPORT,
                EditorMotionExportOptions.CurveExportMode.EXPORT,
                true,
                false,
                false,
                scope);
    }

    // ---- Fake Cubism host classes bound via VerifiedMemberResolver ----

    public static final class FakeApp {
        static FakeApp CURRENT;
        FakeSceneView view;

        public static FakeApp instance() {
            return CURRENT;
        }

        public FakeSceneView getCurrentViewContext() {
            return view;
        }
    }

    public static final class FakeSceneView {
        FakeSceneDoc doc;

        public FakeSceneDoc getSceneDoc() {
            return doc;
        }
    }

    public static final class FakeAnimationContent {
        final List<FakeSceneDoc> sceneDocs = new ArrayList<>();

        public List<FakeSceneDoc> getSceneDocs() {
            return sceneDocs;
        }
    }

    public static final class FakeAnimation {
        FakeSceneSource currentScene;

        public FakeSceneSource getCurrentScene() {
            return currentScene;
        }
    }

    public static final class FakeSceneDoc {
        final FakeAnimationContent content;
        final FakeAnimation animation;
        final FakeSceneSource source;
        final FakeMovieInfo movieInfo = new FakeMovieInfo();

        FakeSceneDoc(final FakeAnimationContent content, final FakeAnimation animation, final FakeSceneSource source) {
            this.content = content;
            this.animation = animation;
            this.source = source;
        }

        public FakeAnimationContent getContent() {
            return content;
        }

        public FakeAnimation getAnimation() {
            return animation;
        }

        public FakeSceneSource getSceneSource() {
            return source;
        }

        public FakeMovieInfo getMovieInfo() {
            return movieInfo;
        }

        public int getSceneWidth() {
            return 16;
        }

        public int getSceneHeight() {
            return 16;
        }
    }

    public static final class FakeSceneSource {
        final FakeGuid guid;
        final String sceneName;
        final boolean exportMotionFile;
        final List<FakeModelTrack> tracks;

        FakeSceneSource(final String guid, final String sceneName, final boolean exportMotionFile, final String track) {
            this.guid = new FakeGuid(guid);
            this.sceneName = sceneName;
            this.exportMotionFile = exportMotionFile;
            this.tracks = List.of(new FakeModelTrack(track));
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public String getSceneName() {
            return sceneName;
        }

        public boolean isExportMotionFile() {
            return exportMotionFile;
        }

        public List<FakeModelTrack> getAllTracks() {
            return tracks;
        }
    }

    public static final class FakeGuid {
        final String value;

        FakeGuid(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class FakeModelTrack {
        final String name;

        FakeModelTrack(final String name) {
            this.name = name;
        }
    }

    public static final class FakeMovieInfo {
        public double getFps() {
            return 30.0;
        }

        public int getDuration() {
            return 2;
        }
    }

    public static final class FakeMotionExporter {
        static BiFunction<FakeSceneDoc, FakeModelTrack, String> HOOK;

        public FakeMotionExporter() {}

        public String exportJson(
                final FakeSceneDoc doc,
                final FakeModelTrack track,
                final boolean outputWorkArea,
                final int p1,
                final int p2,
                final int p3,
                final int p4,
                final int p5,
                final boolean b1,
                final boolean b2,
                final boolean b3) {
            final BiFunction<FakeSceneDoc, FakeModelTrack, String> hook = HOOK;
            if (hook != null) {
                return hook.apply(doc, track);
            }
            return "{\"scene\":\"" + doc.source.sceneName + "\",\"track\":\"" + track.name + "\"}";
        }
    }

    public static final class FakeFrameTime {
        int frame;

        public FakeFrameTime(final int frame) {
            this.frame = frame;
        }

        public void setFrame(final int frame) {
            this.frame = frame;
        }
    }

    public static final class FakeWritableImage {
        final BufferedImage image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);

        static final AtomicInteger WRITE_IMAGE_CALLS = new AtomicInteger();

        public BufferedImage getBufferedImage() {
            return image;
        }

        public boolean writeImage(final File out) throws IOException {
            WRITE_IMAGE_CALLS.incrementAndGet();
            Files.write(out.toPath(), new byte[] {(byte) 0x89, 'P', 'N', 'G'});
            return true;
        }
    }

    public static final class FakeImageUnpremultiply {
        public static final FakeImageUnpremultiply INSTANCE = new FakeImageUnpremultiply();

        public void apply(final BufferedImage image) {}
    }

    public static final class FakeRenderContext {
        static final List<FakeRenderContext> RECORDED = new ArrayList<>();
        static final AtomicInteger RENDER_CALLS = new AtomicInteger();
        static final AtomicInteger DISPOSE_CALLS = new AtomicInteger();
        static final AtomicBoolean ALL_RENDERS_ON_EDT = new AtomicBoolean(true);
        static final AtomicBoolean ALL_DISPOSES_ON_EDT = new AtomicBoolean(true);
        static final AtomicInteger FAIL_ON_RENDER_CALL = new AtomicInteger(-1);
        final boolean applyPhysicsAndMotionSync;
        final boolean showCanvasBackground;
        final boolean showWatermark;
        final boolean usedSixArgConstructor;

        static void resetInstrumentation() {
            RECORDED.clear();
            RENDER_CALLS.set(0);
            DISPOSE_CALLS.set(0);
            ALL_RENDERS_ON_EDT.set(true);
            ALL_DISPOSES_ON_EDT.set(true);
            FAIL_ON_RENDER_CALL.set(-1);
        }

        public FakeRenderContext(
                final FakeSceneDoc doc,
                final int w,
                final int h,
                final boolean showCanvasBackground,
                final boolean showWatermark) {
            this.applyPhysicsAndMotionSync = false;
            this.showCanvasBackground = showCanvasBackground;
            this.showWatermark = showWatermark;
            this.usedSixArgConstructor = false;
            RECORDED.add(this);
        }

        public FakeRenderContext(
                final FakeSceneDoc doc,
                final int w,
                final int h,
                final boolean applyPhysicsAndMotionSync,
                final boolean showCanvasBackground,
                final boolean showWatermark) {
            this.applyPhysicsAndMotionSync = applyPhysicsAndMotionSync;
            this.showCanvasBackground = showCanvasBackground;
            this.showWatermark = showWatermark;
            this.usedSixArgConstructor = true;
            RECORDED.add(this);
        }

        public FakeWritableImage renderFrame(final FakeFrameTime time) {
            if (!SwingUtilities.isEventDispatchThread()) {
                ALL_RENDERS_ON_EDT.set(false);
            }
            final int call = RENDER_CALLS.incrementAndGet();
            if (FAIL_ON_RENDER_CALL.get() == call) {
                throw new IllegalStateException("Injected renderFrame failure on call " + call);
            }
            return new FakeWritableImage();
        }

        public void dispose() {
            if (!SwingUtilities.isEventDispatchThread()) {
                ALL_DISPOSES_ON_EDT.set(false);
            }
            DISPOSE_CALLS.incrementAndGet();
        }
    }

    public static final class FakeCanvas {
        public FakeCanvas(final int w, final int h) {}
    }

    public static final class FakeProgressMonitor {
        public static FakeProgressMonitor defaultMonitor() {
            return new FakeProgressMonitor();
        }
    }

    public static final class FakeArrayList {
        public FakeArrayList() {}
    }

    public static final class FakeMediaAppCtrl {
        public static final FakeMediaAppCtrl INSTANCE = new FakeMediaAppCtrl();
        static AtomicInteger GIF_CALLS = new AtomicInteger();

        public static boolean exportGif20(
                final FakeMediaAppCtrl ctrl,
                final FakeSceneDoc doc,
                final int startFrame,
                final int endFrame,
                final FakeCanvas canvas,
                final int w,
                final int h,
                final int roundedFps,
                final File outFile,
                final int loopCount,
                final boolean f1,
                final int quality,
                final boolean f2,
                final boolean f3,
                final boolean f4,
                final boolean transparent,
                final double fps,
                final FakeProgressMonitor monitor,
                final FakeArrayList l1,
                final FakeArrayList l2) {
            GIF_CALLS.incrementAndGet();
            try {
                Files.writeString(outFile.toPath(), "GIF89a:" + doc.source.sceneName, StandardCharsets.UTF_8);
                return true;
            } catch (IOException ex) {
                return false;
            }
        }
    }

    static final class FakeHost {
        final FakeApp app = new FakeApp();
        final FakeSceneView view = new FakeSceneView();
        final FakeAnimationContent content = new FakeAnimationContent();
        final FakeAnimation animation = new FakeAnimation();
        final AtomicInteger gifExportCalls = new AtomicInteger();
        FakeSceneDoc activeScene;

        FakeHost() {
            app.view = view;
            FakeApp.CURRENT = app;
            FakeMediaAppCtrl.GIF_CALLS = gifExportCalls;
        }

        FakeSceneDoc addScene(
                final String guid, final String name, final boolean exportMotionFile, final String trackName) {
            final FakeSceneSource source = new FakeSceneSource(guid, name, exportMotionFile, trackName);
            final FakeSceneDoc doc = new FakeSceneDoc(content, animation, source);
            content.sceneDocs.add(doc);
            return doc;
        }

        void setActiveScene(final FakeSceneDoc doc) {
            this.activeScene = doc;
            this.view.doc = doc;
            this.animation.currentScene = doc.source;
        }

        VerifiedMemberResolver openResolver(final String cubismVersion) {
            final String appOwner = FakeApp.class.getName().replace('.', '/');
            final String viewOwner = FakeSceneView.class.getName().replace('.', '/');
            final String contentOwner = FakeAnimationContent.class.getName().replace('.', '/');
            final String animOwner = FakeAnimation.class.getName().replace('.', '/');
            final String docOwner = FakeSceneDoc.class.getName().replace('.', '/');
            final String srcOwner = FakeSceneSource.class.getName().replace('.', '/');
            final String guidOwner = FakeGuid.class.getName().replace('.', '/');
            final String trackOwner = FakeModelTrack.class.getName().replace('.', '/');
            final String movieOwner = FakeMovieInfo.class.getName().replace('.', '/');
            final String exporterOwner = FakeMotionExporter.class.getName().replace('.', '/');
            final String frameTimeOwner = FakeFrameTime.class.getName().replace('.', '/');
            final String writableOwner = FakeWritableImage.class.getName().replace('.', '/');
            final String unpreOwner = FakeImageUnpremultiply.class.getName().replace('.', '/');
            final String renderOwner = FakeRenderContext.class.getName().replace('.', '/');
            final String canvasOwner = FakeCanvas.class.getName().replace('.', '/');
            final String progressOwner = FakeProgressMonitor.class.getName().replace('.', '/');
            final String mediaCtrlOwner = FakeMediaAppCtrl.class.getName().replace('.', '/');
            final String arrayListOwner = FakeArrayList.class.getName().replace('.', '/');

            final boolean sixArgRenderContext = cubismVersion.compareTo("5.2.00") >= 0;
            final List<StaticSelector> selectors = List.of(
                    StaticSelector.staticMethod(
                            "cubism.editor-command.file.app-controller.instance",
                            appOwner,
                            "instance",
                            "()L" + appOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                            appOwner,
                            "getCurrentViewContext",
                            "()L" + viewOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.classSelector(Aliases.CANVAS_SCENE_VIEW, viewOwner),
                    StaticSelector.method(
                            Aliases.CANVAS_SCENE_DOC,
                            viewOwner,
                            "getSceneDoc",
                            "()L" + docOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.classSelector(Aliases.FILE_SCENE_DOCUMENT, docOwner),
                    StaticSelector.method(
                            Aliases.FILE_SCENE_CONTENT,
                            docOwner,
                            "getContent",
                            "()L" + contentOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            SCENE_ANIMATION,
                            docOwner,
                            "getAnimation",
                            "()L" + animOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            ANIMATION_CURRENT_SCENE,
                            animOwner,
                            "getCurrentScene",
                            "()L" + srcOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            ANIMATION_CONTENT_SCENE_DOCS,
                            contentOwner,
                            "getSceneDocs",
                            "()Ljava/util/List;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            SCENE_DOC_SCENE_SOURCE,
                            docOwner,
                            "getSceneSource",
                            "()L" + srcOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            SCENE_SOURCE_IS_EXPORT_MOTION_FILE,
                            srcOwner,
                            "isExportMotionFile",
                            "()Z",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            SCENE_SOURCE_SCENE_NAME,
                            srcOwner,
                            "getSceneName",
                            "()Ljava/lang/String;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            SCENE_SOURCE_GUID,
                            srcOwner,
                            "getGuid",
                            "()L" + guidOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            FILE_GUID_VALUE,
                            guidOwner,
                            "getValue",
                            "()Ljava/lang/String;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            SCENE_ALL_TRACKS,
                            srcOwner,
                            "getAllTracks",
                            "()Ljava/util/List;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.classSelector(TRACK_MOTION_EXPORTABLE, trackOwner),
                    StaticSelector.constructor(
                            MOTION_EXPORTER_CREATE, exporterOwner, "()V", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            MOTION_EXPORT_JSON,
                            exporterOwner,
                            "exportJson",
                            "(L" + docOwner + ";L" + trackOwner + ";ZIIIIIZZZ)Ljava/lang/String;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            SCENE_MOVIE_INFO,
                            docOwner,
                            "getMovieInfo",
                            "()L" + movieOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(MOVIE_INFO_FPS, movieOwner, "getFps", "()D", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            MOVIE_INFO_DURATION, movieOwner, "getDuration", "()I", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            MEDIA_SCENE_WIDTH, docOwner, "getSceneWidth", "()I", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            MEDIA_SCENE_HEIGHT, docOwner, "getSceneHeight", "()I", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.constructor(
                            MEDIA_FRAME_TIME_CREATE, frameTimeOwner, "(I)V", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            MEDIA_FRAME_TIME_SET, frameTimeOwner, "setFrame", "(I)V", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.constructor(
                            MEDIA_RENDER_CTX_CREATE,
                            renderOwner,
                            sixArgRenderContext ? "(L" + docOwner + ";IIZZZ)V" : "(L" + docOwner + ";IIZZ)V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            MEDIA_RENDER_CTX_DISPOSE, renderOwner, "dispose", "()V", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            MEDIA_RENDER_CTX_RENDER_FRAME,
                            renderOwner,
                            "renderFrame",
                            "(L" + frameTimeOwner + ";)L" + writableOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            MEDIA_WRITABLE_IMAGE_BUFFERED_IMAGE,
                            writableOwner,
                            "getBufferedImage",
                            "()Ljava/awt/image/BufferedImage;",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.field(
                            MEDIA_IMAGE_UNPREMULTIPLY_INSTANCE,
                            unpreOwner,
                            "INSTANCE",
                            "L" + unpreOwner + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.method(
                            MEDIA_IMAGE_UNPREMULTIPLY_APPLY,
                            unpreOwner,
                            "apply",
                            "(Ljava/awt/image/BufferedImage;)V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.method(
                            MEDIA_WRITABLE_IMAGE_WRITE_IMAGE,
                            writableOwner,
                            "writeImage",
                            "(Ljava/io/File;)Z",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.field(
                            MEDIA_APP_CTRL_INSTANCE,
                            mediaCtrlOwner,
                            "INSTANCE",
                            "L" + mediaCtrlOwner + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.constructor(MEDIA_CANVAS_CREATE, canvasOwner, "(II)V", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.constructor(
                            MEDIA_ARRAY_LIST_CREATE, arrayListOwner, "()V", StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.staticMethod(
                            MEDIA_PROGRESS_MONITOR_DEFAULT,
                            progressOwner,
                            "defaultMonitor",
                            "()L" + progressOwner + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.staticMethod(
                            MEDIA_EXPORT_GIF,
                            mediaCtrlOwner,
                            "exportGif20",
                            "(L" + mediaCtrlOwner + ";L" + docOwner + ";IIL" + canvasOwner
                                    + ";IIILjava/io/File;IZIZZZZDL" + progressOwner + ";L" + arrayListOwner + ";L"
                                    + arrayListOwner + ";)Z",
                            StaticSelector.ACCESS_PUBLIC));

            return TestVerifiedResolvers.create(
                    cubismVersion,
                    "adapter.editor-ui.file-commands",
                    Set.of("cubism.editor-ui.file-commands"),
                    selectors,
                    MultiSceneBatchExportTest.class.getClassLoader());
        }

        VerifiedEditorFileCommandOperations openOperations(final String cubismVersion) {
            return new VerifiedEditorFileCommandOperations(
                    openResolver(cubismVersion), null, "cubism.editor-command.file.app-controller.instance");
        }
    }
}
