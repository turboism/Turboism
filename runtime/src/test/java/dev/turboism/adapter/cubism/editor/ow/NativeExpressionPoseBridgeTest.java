package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.BlendMode;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionParameterUpdate;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionUpdateRequest;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseRowUpdate;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseUpdateRequest;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ViewerWindowState;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeExpressionPoseBridgeTest {

    @Test
    void hostProfileCoversAllTwentyOneReviewedCubismVersions() {
        final Set<String> reviewed = ReviewedHostArtifacts.reviewedCubismVersions();
        assertTrue(!reviewed.isEmpty());
        assertEquals(reviewed, OwExpressionPoseHostProfile.reviewedVersions());

        int v1Count = 0;
        int v2WidgetCount = 0;
        int v2ControllerCount = 0;
        for (final String version : reviewed) {
            final OwExpressionPoseHostProfile profile = OwExpressionPoseHostProfile.requireVersion(version);
            assertEquals(version, profile.version());
            assertNotNull(profile.dropFrameClass());
            assertNotNull(profile.viewerClass());
            assertNotNull(profile.uiModelClass());
            assertNotNull(profile.exprClass());
            assertNotNull(profile.poseClass());
            if (profile.isV1()) {
                v1Count++;
                assertEquals(OwExpressionPoseHostProfile.PREVIEW_WIDGET_V1, profile.previewExpressionMode());
            } else {
                assertTrue(profile.isV2());
                if (OwExpressionPoseHostProfile.PREVIEW_CONTROLLER_V2.equals(profile.previewExpressionMode())) {
                    v2ControllerCount++;
                    assertNotNull(profile.uiModelPreviewControllerGetter());
                    assertNotNull(profile.previewControllerSetExpr());
                } else {
                    v2WidgetCount++;
                    assertEquals(OwExpressionPoseHostProfile.PREVIEW_WIDGET_V2, profile.previewExpressionMode());
                }
            }
        }
        assertEquals(11, v1Count);
        assertEquals(3, v2WidgetCount);
        assertEquals(7, v2ControllerCount);
    }

    @Test
    void failsClosedWhenViewerClosedOrProjectMissing() {
        final OwExpressionPoseHostProfile profile = OwExpressionPoseHostProfile.requireVersion("5.3.05");

        final NativeExpressionPoseService closedService =
                NativeExpressionPoseBridge.forTesting(profile, () -> null).asService();
        final ViewerWindowState closedState = closedService.windowState();
        assertFalse(closedState.open());
        assertFalse(closedState.projectLoaded());
        assertThrows(IllegalStateException.class, closedService::listExpressions);
        assertThrows(IllegalStateException.class, () -> closedService.expression("Smile"));
        assertThrows(IllegalStateException.class, closedService::pose);
        assertThrows(IllegalStateException.class, () -> closedService.previewExpression("Smile"));
        assertThrows(IllegalStateException.class, closedService::syncPosePreview);

        final NativeOwWindowController.LiveOwSession noProjectSession =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), null, new Object(), null, null);
        final NativeExpressionPoseService noProjectService = NativeExpressionPoseBridge.forTesting(
                        profile, () -> noProjectSession)
                .asService();
        final ViewerWindowState noProjectState = noProjectService.windowState();
        assertTrue(noProjectState.open());
        assertFalse(noProjectState.projectLoaded());
        assertThrows(IllegalStateException.class, noProjectService::listExpressions);
        assertThrows(IllegalStateException.class, noProjectService::pose);
    }

    @Test
    void v1GenerationSupportsExpressionPoseReadWriteSaveAndPreview() {
        for (final String version : List.of("5.0.00", "5.1.03")) {
            final OwExpressionPoseHostProfile profile = OwExpressionPoseHostProfile.requireVersion(version);
            assertTrue(profile.isV1());

            final FakeV1BlendEnum add = FakeV1BlendEnum.TYPE_ADD;
            final FakeV1BlendEnum mult = FakeV1BlendEnum.TYPE_MULT;
            final FakeV1ExprParam p1 = new FakeV1ExprParam("ParamMouthForm", add, 1.0f);
            final FakeV1ExprParam p2 = new FakeV1ExprParam("ParamEyeLOpen", mult, 0.5f);
            final FakeV1Expression expr = new FakeV1Expression("Smile", new File("/tmp/Smile.exp3.json"), 500, 300);
            expr.active.add(p1);
            expr.inactive.add(p2);

            final FakeV1PoseRow rowA = new FakeV1PoseRow("PartArmA", 0, "PartSleeveA");
            final FakeV1PoseRow rowB = new FakeV1PoseRow("PartArmB", 0, "");
            final FakeV1Pose pose = new FakeV1Pose(new File("/tmp/model.pose3.json"), 400, List.of(rowA, rowB));

            final FakeV1Project project = new FakeV1Project("/tmp/model.model3.json", List.of(expr), pose);
            final FakeV1PreviewWidget previewWidget = new FakeV1PreviewWidget();
            final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                    new Object(), new Object(), project, previewWidget, null, null);

            final NativeExpressionPoseService service = NativeExpressionPoseBridge.forTesting(profile, () -> session)
                    .asService();

            final ViewerWindowState state = service.windowState();
            assertTrue(state.open());
            assertTrue(state.projectLoaded());
            assertEquals("/tmp/model.model3.json", state.projectPath());
            assertEquals(1, state.expressionCount());
            assertTrue(state.poseLoaded());

            final ExpressionSnapshot initial = service.expression("Smile");
            assertEquals(500, initial.fadeInMs());
            assertEquals(300, initial.fadeOutMs());
            assertEquals(2, initial.parameters().size());
            assertTrue(initial.parameters().get(0).enabled());
            assertFalse(initial.parameters().get(1).enabled());

            final ExpressionSnapshot updated = service.updateExpression(new ExpressionUpdateRequest(
                    "Smile",
                    750,
                    false,
                    200,
                    false,
                    List.of(
                            new ExpressionParameterUpdate("ParamMouthForm", false, null, null),
                            new ExpressionParameterUpdate("ParamEyeLOpen", true, BlendMode.OVERWRITE, 0.9f))));
            assertEquals(750, updated.fadeInMs());
            assertEquals(200, updated.fadeOutMs());
            assertTrue(updated.dirty());
            assertFalse(updated.parameters().stream()
                    .filter(p -> p.parameterId().equals("ParamMouthForm"))
                    .findFirst()
                    .orElseThrow()
                    .enabled());
            final var eyeParam = updated.parameters().stream()
                    .filter(p -> p.parameterId().equals("ParamEyeLOpen"))
                    .findFirst()
                    .orElseThrow();
            assertTrue(eyeParam.enabled());
            assertEquals(BlendMode.OVERWRITE, eyeParam.blendMode());
            assertEquals(0.9f, eyeParam.value(), 1e-5f);

            final ExpressionSnapshot saved = service.saveExpression("Smile");
            assertFalse(saved.dirty());
            assertEquals(1, expr.saveCount);

            final Path altExprFile = Path.of("/tmp/Smile_copy.exp3.json");
            service.saveExpressionTo("Smile", altExprFile);
            assertEquals(altExprFile.toFile(), expr.lastSavedFile);

            final ViewerWindowState previewed = service.previewExpression("Smile");
            assertSame(expr, previewWidget.lastExpression);
            assertEquals("Smile", previewed.activeExpressionName());

            final PoseSnapshot poseBefore = service.pose();
            assertEquals(400, poseBefore.fadeInMs());
            assertEquals(1, poseBefore.groups().size());

            final PoseSnapshot poseAfter = service.updatePose(
                    new PoseUpdateRequest(null, 650, List.of(new PoseRowUpdate("PartArmB", 1, "PartSleeveB"))));
            assertEquals(650, poseAfter.fadeInMs());
            assertEquals(2, poseAfter.groups().size());
            assertEquals(1, pose.syncCount);

            service.savePose();
            assertEquals(1, pose.saveCount);
            service.savePoseTo(Path.of("/tmp/pose_copy.pose3.json"));
            assertEquals(new File("/tmp/pose_copy.pose3.json"), pose.lastSavedFile);

            service.syncPosePreview();
            assertEquals(2, pose.syncCount);
        }
    }

    @Test
    void v2WidgetPreviewAndControllerPreviewSupportFullWorkflow(@TempDir final Path tempDir) throws Exception {
        for (final String version : List.of("5.2.00", "5.3.05")) {
            final OwExpressionPoseHostProfile profile = OwExpressionPoseHostProfile.requireVersion(version);
            assertTrue(profile.isV2());
            final boolean isControllerMode =
                    OwExpressionPoseHostProfile.PREVIEW_CONTROLLER_V2.equals(profile.previewExpressionMode());

            final FakeV2SdkWrapper sdkWrapper = new FakeV2SdkWrapper(List.of(
                    new FakeV2SdkParam("ParamMouthForm", FakeV2BlendEnum.ADD, 0.8f),
                    new FakeV2SdkParam("ParamCheek", FakeV2BlendEnum.MULTIPLY, 0.25f)));
            final Path expressionFile = Files.writeString(tempDir.resolve("Happy.exp3.json"), "{}");
            final FakeV2ExpressionEntry exprEntry =
                    new FakeV2ExpressionEntry("Happy", expressionFile.toFile(), 500, 400, sdkWrapper);
            exprEntry.included.put("ParamMouthForm", true);
            exprEntry.included.put("ParamCheek", false);

            final FakeV2PoseRow rowA = new FakeV2PoseRow("PartArmA", 0, "PartHandA");
            final FakeV2PoseRow rowB = new FakeV2PoseRow("PartArmB", 0, "");
            final Path poseFile = Files.writeString(tempDir.resolve("v2.pose3.json"), "{}");
            final FakeV2PoseEntry poseEntry = new FakeV2PoseEntry(poseFile.toFile(), true, 500, List.of(rowA, rowB));

            final FakeV2Project project = new FakeV2Project(
                    tempDir.resolve("v2.model3.json").toString(),
                    new FakeV2AppProject(List.of(new FakeV2ExprHolder(exprEntry)), new FakeV2PoseHolder(poseEntry)));

            final FakeV2PreviewWidget previewWidget = new FakeV2PreviewWidget();
            final FakeV2PreviewController previewController = new FakeV2PreviewController();
            final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                    new Object(),
                    new Object(),
                    project,
                    previewWidget,
                    isControllerMode ? previewController : null,
                    null);

            final NativeExpressionPoseService service = NativeExpressionPoseBridge.forTesting(profile, () -> session)
                    .asService();

            final ExpressionSnapshot initial = service.expression("Happy");
            assertEquals(500, initial.fadeInMs());
            assertEquals(400, initial.fadeOutMs());
            assertEquals(2, initial.parameters().size());

            final ExpressionSnapshot updated = service.updateExpression(new ExpressionUpdateRequest(
                    "Happy",
                    900,
                    false,
                    350,
                    false,
                    List.of(new ExpressionParameterUpdate("ParamCheek", true, BlendMode.OVERWRITE, 1.0f))));
            assertEquals(900, updated.fadeInMs());
            assertEquals(350, updated.fadeOutMs());
            final var cheek = updated.parameters().stream()
                    .filter(p -> p.parameterId().equals("ParamCheek"))
                    .findFirst()
                    .orElseThrow();
            assertTrue(cheek.enabled());
            assertEquals(BlendMode.OVERWRITE, cheek.blendMode());
            assertEquals(1.0f, cheek.value(), 1e-5f);

            service.saveExpression("Happy");
            assertEquals(1, exprEntry.saveCount);
            assertEquals(1, exprEntry.writeCount);
            final Path expressionCopy = tempDir.resolve("Happy_v2.exp3.json");
            service.saveExpressionTo("Happy", expressionCopy);
            assertEquals(expressionCopy.toFile(), exprEntry.lastSavedTo);
            assertEquals(2, exprEntry.writeCount);

            service.previewExpression("Happy");
            if (isControllerMode) {
                assertSame(sdkWrapper, previewController.lastSdkWrapper);
            } else {
                assertSame(exprEntry, previewWidget.lastExpressionEntry);
            }

            final PoseSnapshot poseUpdated = service.updatePose(
                    new PoseUpdateRequest(false, 250, List.of(new PoseRowUpdate("PartArmB", null, ""))));
            assertFalse(poseUpdated.enabled());
            assertEquals(250, poseUpdated.fadeInMs());
            assertEquals(1, poseEntry.reflectCount);

            service.savePose();
            assertEquals(1, poseEntry.saveCount);
            final Path poseCopy = tempDir.resolve("v2_copy.pose3.json");
            service.savePoseTo(poseCopy);
            assertEquals(poseCopy.toFile(), poseEntry.lastSavedTo);
            assertEquals(2, poseEntry.writeCount);
        }
    }

    @Test
    void eventDrivenWaiterCompletesWithoutPollingAndCleansUpOnCancel() throws Exception {
        final AtomicReference<NativeOwWindowController.LiveOwSession> ref = new AtomicReference<>();
        final CompletableFuture<NativeOwWindowController.LiveOwSession> future =
                CompletableFuture.supplyAsync(() -> NativeOwWindowController.awaitSessionEventDriven(ref::get, 5_000L));

        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (NativeOwWindowController.lifecycleWaiterCountForTest() == 0 && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertTrue(NativeOwWindowController.lifecycleWaiterCountForTest() >= 1);

        final NativeOwWindowController.LiveOwSession live =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), null, null, null, null);
        ref.set(live);
        NativeOwWindowController.notifyLifecycleWaiters();
        assertSame(live, future.get(2, TimeUnit.SECONDS));
        assertEquals(0, NativeOwWindowController.lifecycleWaiterCountForTest());
    }

    @Test
    void windowAndProjectLifecycleAreEventDrivenAndLeakFree() {
        final OwExpressionPoseHostProfile profile = OwExpressionPoseHostProfile.requireVersion("5.3.05");
        final AtomicReference<NativeOwWindowController.LiveOwSession> ref = new AtomicReference<>();
        final FakeV2AppProject appProject = new FakeV2AppProject(new ArrayList<>(), null);
        final FakeV2Project project = new FakeV2Project("/tmp/initial.model3.json", appProject);
        final NativeOwWindowController.LiveOwSession openNoProject =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), null, null, null, null);
        final NativeOwWindowController.LiveOwSession loadedSession =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), project, null, null, null);

        final NativeExpressionPoseBridge.LifecycleDriver driver = new NativeExpressionPoseBridge.LifecycleDriver() {
            @Override
            public void openWindow(final NativeOwWindowController.LiveOwSession existingSession) {
                CompletableFuture.runAsync(() -> {
                    ref.set(openNoProject);
                    NativeOwWindowController.notifyLifecycleWaiters();
                });
            }

            @Override
            public void closeWindow(final NativeOwWindowController.LiveOwSession existingSession) {
                CompletableFuture.runAsync(() -> {
                    ref.set(null);
                    NativeOwWindowController.notifyLifecycleWaiters();
                });
            }

            @Override
            public void openProject(final File model3JsonFile) {
                CompletableFuture.runAsync(() -> {
                    project.setModel3JsonFilePath(model3JsonFile.getPath());
                    ref.set(loadedSession);
                    NativeOwWindowController.notifyLifecycleWaiters();
                });
            }
        };

        final NativeExpressionPoseService service = NativeExpressionPoseBridge.forTesting(
                        profile, ref::get, driver, 2_000L)
                .asService();

        assertFalse(service.windowState().open());
        final ViewerWindowState opened = service.openWindow();
        assertTrue(opened.open());
        assertFalse(opened.projectLoaded());
        assertEquals(0, NativeOwWindowController.lifecycleWaiterCountForTest());

        final ViewerWindowState loaded = service.openProject(Path.of("/tmp/demo.model3.json"));
        assertTrue(loaded.open());
        assertTrue(loaded.projectLoaded());
        assertEquals("/tmp/demo.model3.json", loaded.projectPath());
        assertEquals(0, NativeOwWindowController.lifecycleWaiterCountForTest());

        service.saveProject();
        assertEquals(new File("/tmp/demo.model3.json"), project.lastSavedFile);

        final ViewerWindowState savedAs = service.saveProjectAs(Path.of("/tmp/demo_copy.model3.json"));
        assertEquals("/tmp/demo_copy.model3.json", savedAs.projectPath());
        assertEquals(new File("/tmp/demo_copy.model3.json"), project.lastSavedFile);

        final ViewerWindowState closed = service.closeWindow();
        assertFalse(closed.open());
        assertFalse(closed.projectLoaded());
        assertEquals(0, NativeOwWindowController.lifecycleWaiterCountForTest());
    }

    @Test
    void v1AssetLifecycleSupportsCreateImportAndDeleteForExpressionsAndPose() {
        for (final String version : List.of("5.0.00", "5.1.03")) {
            final OwExpressionPoseHostProfile profile = OwExpressionPoseHostProfile.requireVersion(version);
            final FakeV1Project project = new FakeV1Project("/tmp/v1.model3.json", new ArrayList<>(), null);
            final FakeV1UiModel uiModel = new FakeV1UiModel(project);
            final NativeOwWindowController.LiveOwSession session =
                    new NativeOwWindowController.LiveOwSession(uiModel, new Object(), project, null, null, null);
            final NativeExpressionPoseBridge.LifecycleDriver driver = new NativeExpressionPoseBridge.LifecycleDriver() {
                @Override
                public void openWindow(final NativeOwWindowController.LiveOwSession existingSession) {}

                @Override
                public void closeWindow(final NativeOwWindowController.LiveOwSession existingSession) {}

                @Override
                public void openProject(final File model3JsonFile) {}

                @Override
                public Object newHostInstance(final String className, final ClassLoader fallbackLoader) {
                    if (className.equals(profile.exprClass())) {
                        return new FakeV1Expression("", null, 500, 500);
                    }
                    if (className.equals(profile.poseClass())) {
                        return new FakeV1Pose(null, 500, new ArrayList<>());
                    }
                    throw new AssertionError("Unexpected host class: " + className);
                }
            };
            final NativeExpressionPoseService service = NativeExpressionPoseBridge.forTesting(
                            profile, () -> session, driver, 1_000L)
                    .asService();

            final ExpressionSnapshot created = service.createExpression("Blush", "Blush.exp3.json");
            assertEquals("Blush", created.name());
            assertTrue(project.dirty);
            assertThrows(IllegalArgumentException.class, () -> service.createExpression("Blush", null));

            final ExpressionSnapshot imported = service.importExpression("Wink", Path.of("/tmp/Wink.exp3.json"));
            assertEquals("Wink", imported.name());
            assertEquals(2, service.listExpressions().size());

            final ViewerWindowState afterDeleteExpr = service.deleteExpression("Blush");
            assertEquals(1, afterDeleteExpr.expressionCount());

            final PoseSnapshot createdPose = service.createPose("model.pose3.json");
            assertTrue(createdPose.available());
            assertTrue(service.windowState().poseLoaded());

            final PoseSnapshot importedPose = service.importPose(Path.of("/tmp/imported.pose3.json"));
            assertTrue(importedPose.available());
            assertTrue(importedPose.filePath().endsWith("imported.pose3.json"));

            final ViewerWindowState afterDeletePose = service.deletePose();
            assertFalse(afterDeletePose.poseLoaded());
        }
    }

    @Test
    void v2AssetLifecycleSupportsCreateImportAndDeleteAcrossPre5304And5304Plus() {
        for (final String version : List.of("5.2.00", "5.3.03", "5.3.05")) {
            final OwExpressionPoseHostProfile profile = OwExpressionPoseHostProfile.requireVersion(version);
            final FakeV2AppProject appProject = new FakeV2AppProject(new ArrayList<>(), null);
            final FakeV2Project project = new FakeV2Project("/tmp/v2.model3.json", appProject);
            final NativeOwWindowController.LiveOwSession session =
                    new NativeOwWindowController.LiveOwSession(new Object(), new Object(), project, null, null, null);
            final Object fakeReader = new Object();
            final NativeExpressionPoseBridge.LifecycleDriver driver = new NativeExpressionPoseBridge.LifecycleDriver() {
                @Override
                public void openWindow(final NativeOwWindowController.LiveOwSession existingSession) {}

                @Override
                public void closeWindow(final NativeOwWindowController.LiveOwSession existingSession) {}

                @Override
                public void openProject(final File model3JsonFile) {}

                @Override
                public Object resolveAssetIoReader(
                        final OwExpressionPoseHostProfile p, final ClassLoader fallbackLoader) {
                    return fakeReader;
                }
            };
            final NativeExpressionPoseService service = NativeExpressionPoseBridge.forTesting(
                            profile, () -> session, driver, 1_000L)
                    .asService();

            final ExpressionSnapshot created = service.createExpression("Smile", "Smile.exp3.json");
            assertEquals("Smile", created.name());

            final ExpressionSnapshot imported = service.importExpression("Wink", Path.of("/tmp/Wink.exp3.json"));
            assertEquals("Wink", imported.name());
            assertEquals(2, service.listExpressions().size());

            final ViewerWindowState afterDeleteExpr = service.deleteExpression("Smile");
            assertEquals(1, afterDeleteExpr.expressionCount());

            final PoseSnapshot createdPose = service.createPose("model.pose3.json");
            assertTrue(createdPose.available());

            final PoseSnapshot importedPose = service.importPose(Path.of("/tmp/imported.pose3.json"));
            assertTrue(importedPose.available());

            final ViewerWindowState afterDeletePose = service.deletePose();
            assertFalse(afterDeletePose.poseLoaded());
            if ("5.3.05".equals(version)) {
                assertSame(fakeReader, appProject.lastReaderUsed);
            }
        }
    }

    @Test
    void v2SaveToRejectsRelativeTargetBeforeCallingHost(@TempDir final Path tempDir) throws Exception {
        final Path expressionFile = Files.writeString(tempDir.resolve("Smile.exp3.json"), "{}");
        final FakeV2ExpressionEntry entry =
                new FakeV2ExpressionEntry("Smile", expressionFile.toFile(), 500, 500, new FakeV2SdkWrapper(List.of()));
        final FakeV2Project project = new FakeV2Project(
                tempDir.resolve("model.model3.json").toString(),
                new FakeV2AppProject(List.of(new FakeV2ExprHolder(entry)), null));
        final NativeOwWindowController.LiveOwSession session =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), project, null, null, null);
        final NativeExpressionPoseService service = NativeExpressionPoseBridge.forTesting(
                        OwExpressionPoseHostProfile.requireVersion("5.3.05"), () -> session)
                .asService();

        final IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> service.saveExpressionTo("Smile", Path.of("Smile_copy.exp3.json")));

        assertTrue(failure.getMessage().contains("absolute target path"), failure.getMessage());
        assertNull(entry.lastSavedTo);
        assertEquals(0, entry.writeCount);
    }

    @Test
    void v2SavePreflightRejectsTargetOnDifferentRootThanProject(@TempDir final Path tempDir) throws Exception {
        final FakeV2Project project = new FakeV2Project(
                tempDir.resolve("model.model3.json").toString(), new FakeV2AppProject(new ArrayList<>(), null));
        final Path target = tempDir.resolve("out.exp3.json");
        final Path otherRoot = tempDir.resolve("other-root");

        final IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> OwProjectPersistenceSupport.preflightV2SaveTarget(
                        project,
                        "getModel3JsonFilePath",
                        target,
                        "Save native OW expression to 'Smile'",
                        path -> path.equals(tempDir) ? tempDir.getRoot() : otherRoot));

        assertTrue(failure.getMessage().contains("different root"), failure.getMessage());
        assertTrue(failure.getMessage().contains(target.toString()), failure.getMessage());
        assertTrue(
                failure.getMessage()
                        .contains(tempDir.resolve("model.model3.json").toString()),
                failure.getMessage());
    }

    @Test
    void v2SaveDetectsSilentHostWriteFailure(@TempDir final Path tempDir) throws Exception {
        final Path expressionFile = Files.writeString(tempDir.resolve("Smile.exp3.json"), "{}");
        final Path poseFile = Files.writeString(tempDir.resolve("model.pose3.json"), "{}");
        final FileTime stale = FileTime.from(Instant.now().minusSeconds(3600));
        Files.setLastModifiedTime(expressionFile, stale);
        Files.setLastModifiedTime(poseFile, stale);
        final FakeV2ExpressionEntry expression =
                new FakeV2ExpressionEntry("Smile", expressionFile.toFile(), 500, 500, new FakeV2SdkWrapper(List.of()));
        final FakeV2PoseEntry pose = new FakeV2PoseEntry(poseFile.toFile(), true, 500, List.of());
        final FakeV2Project project = new FakeV2Project(
                tempDir.resolve("model.model3.json").toString(),
                new FakeV2AppProject(List.of(new FakeV2ExprHolder(expression)), new FakeV2PoseHolder(pose)));
        final NativeOwWindowController.LiveOwSession session =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), project, null, null, null);
        final NativeExpressionPoseService service = NativeExpressionPoseBridge.forTesting(
                        OwExpressionPoseHostProfile.requireVersion("5.3.05"), () -> session)
                .asService();

        expression.skipSaveWrites = true;
        assertEquals(0, expression.writeCount);
        final IllegalStateException unchanged =
                assertThrows(IllegalStateException.class, () -> service.saveExpression("Smile"));
        assertTrue(unchanged.getMessage().contains("left the existing file unchanged"), unchanged.getMessage());

        final IllegalStateException missing = assertThrows(
                IllegalStateException.class,
                () -> service.saveExpressionTo("Smile", tempDir.resolve("Smile_copy.exp3.json")));
        assertTrue(missing.getMessage().contains("wrote no file"), missing.getMessage());

        pose.skipSaveWrites = true;
        final IllegalStateException poseUnchanged = assertThrows(IllegalStateException.class, service::savePose);
        assertTrue(poseUnchanged.getMessage().contains("left the existing file unchanged"), poseUnchanged.getMessage());

        final IllegalStateException poseMissing = assertThrows(
                IllegalStateException.class, () -> service.savePoseTo(tempDir.resolve("pose_copy.pose3.json")));
        assertTrue(poseMissing.getMessage().contains("wrote no file"), poseMissing.getMessage());

        expression.skipSaveWrites = false;
        service.saveExpression("Smile");
        assertEquals(1, expression.writeCount);
        service.saveExpressionTo("Smile", tempDir.resolve("Smile_ok.exp3.json"));
        assertEquals(2, expression.writeCount);
    }

    @Test
    void v2SaveAcceptsIdenticalContentResave(@TempDir final Path tempDir) throws Exception {
        final Path expressionFile = Files.writeString(tempDir.resolve("Smile.exp3.json"), "{}");
        Files.setLastModifiedTime(expressionFile, FileTime.from(Instant.now().minusSeconds(1)));
        final FakeV2ExpressionEntry expression =
                new FakeV2ExpressionEntry("Smile", expressionFile.toFile(), 500, 500, new FakeV2SdkWrapper(List.of()));
        expression.fixedContent = "{}";
        final FakeV2Project project = new FakeV2Project(
                tempDir.resolve("model.model3.json").toString(),
                new FakeV2AppProject(List.of(new FakeV2ExprHolder(expression)), null));
        final NativeOwWindowController.LiveOwSession session =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), project, null, null, null);
        final NativeExpressionPoseService service = NativeExpressionPoseBridge.forTesting(
                        OwExpressionPoseHostProfile.requireVersion("5.3.05"), () -> session)
                .asService();

        final ExpressionSnapshot snapshot = service.saveExpression("Smile");

        assertEquals("Smile", snapshot.name());
        assertEquals(1, expression.writeCount);
        assertEquals(2L, Files.size(expressionFile));
    }

    @Test
    void v2SaveAcceptsUnchangedSizeAndTimestampWithinMtimeTolerance(@TempDir final Path tempDir) throws Exception {
        final Path target = Files.writeString(tempDir.resolve("Smile.exp3.json"), "{}");
        final Instant callStartedAt = Instant.now();
        final FileTime coarseTick = FileTime.from(callStartedAt.minusSeconds(1));
        Files.setLastModifiedTime(target, coarseTick);
        final OwProjectPersistenceSupport.AssetSaveStamp before =
                new OwProjectPersistenceSupport.AssetSaveStamp(true, 2L, coarseTick, callStartedAt);

        OwProjectPersistenceSupport.requireV2AssetSaved(target, before, "Save native OW expression 'Smile'");
    }

    @Test
    void v2SaveRejectsUntouchedFileOlderThanMtimeTolerance(@TempDir final Path tempDir) throws Exception {
        final Path target = Files.writeString(tempDir.resolve("Smile.exp3.json"), "{}");
        final Instant callStartedAt = Instant.now();
        final FileTime untouched = FileTime.from(callStartedAt.minusSeconds(3600));
        Files.setLastModifiedTime(target, untouched);
        final OwProjectPersistenceSupport.AssetSaveStamp before =
                new OwProjectPersistenceSupport.AssetSaveStamp(true, 2L, untouched, callStartedAt);

        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> OwProjectPersistenceSupport.requireV2AssetSaved(
                        target, before, "Save native OW expression 'Smile'"));

        assertTrue(failure.getMessage().contains("left the existing file unchanged"), failure.getMessage());
        assertTrue(failure.getMessage().contains(target.toString()), failure.getMessage());
    }

    @Test
    void v2AssetCreateAndImportFailuresPropagateHostStatusInsteadOfStaleSnapshots() {
        for (final String version : List.of("5.2.00", "5.3.05")) {
            final OwExpressionPoseHostProfile profile = OwExpressionPoseHostProfile.requireVersion(version);
            final FakeV2AppProject appProject = new FakeV2AppProject(new ArrayList<>(), null);
            final FakeV2Project project = new FakeV2Project("/tmp/v2.model3.json", appProject);
            final NativeOwWindowController.LiveOwSession session =
                    new NativeOwWindowController.LiveOwSession(new Object(), new Object(), project, null, null, null);
            final NativeExpressionPoseBridge.LifecycleDriver driver = new NativeExpressionPoseBridge.LifecycleDriver() {
                @Override
                public void openWindow(final NativeOwWindowController.LiveOwSession existingSession) {}

                @Override
                public void closeWindow(final NativeOwWindowController.LiveOwSession existingSession) {}

                @Override
                public void openProject(final File model3JsonFile) {}

                @Override
                public Object resolveAssetIoReader(
                        final OwExpressionPoseHostProfile p, final ClassLoader fallbackLoader) {
                    return new Object();
                }
            };
            final NativeExpressionPoseService service = NativeExpressionPoseBridge.forTesting(
                            profile, () -> session, driver, 1_000L)
                    .asService();

            appProject.assetStatus = FakeV2AssetStatus.USER_CANCELLED_ON_JSON_VERSION_DIALOG;
            assertHostStatusFailure(
                    () -> service.createExpression("Smile", "Smile.exp3.json"),
                    "USER_CANCELLED_ON_JSON_VERSION_DIALOG",
                    "Smile");
            assertTrue(service.listExpressions().isEmpty());

            appProject.assetStatus = FakeV2AssetStatus.FAILED_INVALID_FILE;
            assertHostStatusFailure(
                    () -> service.importExpression("Wink", Path.of("/tmp/Wink.exp3.json")),
                    "FAILED_INVALID_FILE",
                    "Wink");
            assertHostStatusFailure(() -> service.createPose("model.pose3.json"), "FAILED_INVALID_FILE", "model.pose3");
            assertHostStatusFailure(
                    () -> service.importPose(Path.of("/tmp/imported.pose3.json")),
                    "FAILED_INVALID_FILE",
                    "imported.pose3");
            assertFalse(service.windowState().poseLoaded());

            appProject.assetStatus = FakeV2AssetStatus.SUCCEED;
            assertEquals(
                    "Smile",
                    service.createExpression("Smile", "Smile.exp3.json").name());
            assertTrue(service.createPose("model.pose3.json").available());
        }
    }

    private static void assertHostStatusFailure(
            final org.junit.jupiter.api.function.Executable action,
            final String expectedStatus,
            final String expectedTargetFragment) {
        final IllegalStateException failure = assertThrows(IllegalStateException.class, action);
        assertTrue(failure instanceof OwViewerSessionKernel.HostStatusFailure, failure.toString());
        final OwViewerSessionKernel.HostStatusFailure statusFailure = (OwViewerSessionKernel.HostStatusFailure) failure;
        assertEquals(expectedStatus, statusFailure.hostStatus());
        assertTrue(statusFailure.getMessage().contains(expectedStatus), statusFailure.getMessage());
        assertTrue(statusFailure.getMessage().contains(expectedTargetFragment), statusFailure.getMessage());
    }

    // ---- Fake Gen v1 host objects ----

    enum FakeV1BlendEnum {
        TYPE_ADD,
        TYPE_MULT,
        TYPE_OVERWRITE
    }

    static final class FakeV1ExprParam {
        private final String paramId;
        private FakeV1BlendEnum blend;
        private float value;

        FakeV1ExprParam(final String paramId, final FakeV1BlendEnum blend, final float value) {
            this.paramId = paramId;
            this.blend = blend;
            this.value = value;
        }

        public String a() {
            return paramId;
        }

        public FakeV1BlendEnum b() {
            return blend;
        }

        public void a(final FakeV1BlendEnum blend) {
            this.blend = blend;
        }

        public float c() {
            return value;
        }

        public void a(final float value) {
            this.value = value;
        }
    }

    static final class FakeV1Expression {
        private String name;
        private File file;
        private Integer fadeIn;
        private Integer fadeOut;
        private boolean dirty;
        final List<FakeV1ExprParam> active = new ArrayList<>();
        final List<FakeV1ExprParam> inactive = new ArrayList<>();
        int saveCount;
        File lastSavedFile;
        boolean deleted;
        boolean initialized;
        boolean setupDone;

        public void setExprName(final String name) {
            this.name = name;
        }

        public void init(final FakeV1Project project) {
            this.initialized = project != null;
        }

        public void setup() {
            this.setupDone = true;
        }

        public void delete() {
            this.deleted = true;
        }

        FakeV1Expression(final String name, final File file, final int fadeIn, final int fadeOut) {
            this.name = name;
            this.file = file;
            this.fadeIn = fadeIn;
            this.fadeOut = fadeOut;
        }

        public String getExprName() {
            return name;
        }

        public File getFile() {
            return file;
        }

        public Integer getFadeInMsec_original() {
            return fadeIn;
        }

        public void setFadeInMsec_original(final Integer fadeIn) {
            this.fadeIn = fadeIn;
            this.dirty = true;
        }

        public Integer getFadeOutMsec_original() {
            return fadeOut;
        }

        public void setFadeOutMsec_original(final Integer fadeOut) {
            this.fadeOut = fadeOut;
            this.dirty = true;
        }

        public boolean isDirty() {
            return dirty;
        }

        public void setDirty(final boolean dirty) {
            this.dirty = dirty;
        }

        public List<FakeV1ExprParam> getActiveExprParams() {
            return active;
        }

        public List<FakeV1ExprParam> getInActiveExprParams() {
            return inactive;
        }

        public void activeExprParams(final FakeV1ExprParam param) {
            inactive.remove(param);
            if (!active.contains(param)) {
                active.add(param);
            }
            dirty = true;
        }

        public void inactiveExprParams(final FakeV1ExprParam param) {
            active.remove(param);
            if (!inactive.contains(param)) {
                inactive.add(param);
            }
            dirty = true;
        }

        public boolean save() {
            saveCount++;
            dirty = false;
            return true;
        }

        public boolean save(final File target) {
            lastSavedFile = target;
            file = target;
            dirty = false;
            return true;
        }
    }

    static final class FakeV1PoseRow {
        private final String partId;
        private Integer groupIndex;
        private String linkPartId;

        FakeV1PoseRow(final String partId, final Integer groupIndex, final String linkPartId) {
            this.partId = partId;
            this.groupIndex = groupIndex;
            this.linkPartId = linkPartId;
        }

        public String a() {
            return partId;
        }

        public Integer b() {
            return groupIndex;
        }

        public void a(final Integer groupIndex) {
            this.groupIndex = groupIndex;
        }

        public String c() {
            return linkPartId;
        }

        public void a(final String linkPartId) {
            this.linkPartId = linkPartId;
        }
    }

    static final class FakeV1Pose {
        private File file;
        private Integer fadeIn;
        private boolean dirty;
        private final List<FakeV1PoseRow> rows;
        int syncCount;
        int saveCount;
        File lastSavedFile;

        FakeV1Pose(final File file, final int fadeIn, final List<FakeV1PoseRow> rows) {
            this.file = file;
            this.fadeIn = fadeIn;
            this.rows = rows;
        }

        public File getFile() {
            return file;
        }

        public Integer getFadeInMsec() {
            return fadeIn;
        }

        public void setFadeInMsec(final Integer fadeIn) {
            this.fadeIn = fadeIn;
            this.dirty = true;
        }

        public boolean isDirty() {
            return dirty;
        }

        public List<FakeV1PoseRow> getPartRows() {
            return rows;
        }

        public void thisDataToPoseImpl() {
            syncCount++;
        }

        public boolean save() {
            saveCount++;
            dirty = false;
            return true;
        }

        public boolean save(final File target) {
            lastSavedFile = target;
            file = target;
            dirty = false;
            return true;
        }

        public void init(final FakeV1Project project) {}

        public void setup() {}

        public void delete() {}
    }

    static final class FakeV1Project {
        private String modelPath;
        private final List<FakeV1Expression> expressions;
        private FakeV1Pose pose;
        boolean dirty;
        File lastSavedFile;

        FakeV1Project(final String modelPath, final List<FakeV1Expression> expressions, final FakeV1Pose pose) {
            this.modelPath = modelPath;
            this.expressions = new ArrayList<>(expressions);
            this.pose = pose;
        }

        public String getModel3JsonFilePath() {
            return modelPath;
        }

        public void setModel3JsonFilePath(final String path) {
            this.modelPath = path;
        }

        public boolean isDirty() {
            return dirty;
        }

        public void setDirty(final boolean dirty) {
            this.dirty = dirty;
        }

        @SuppressWarnings("unused")
        private boolean saveModel3Json_exe(final File target) {
            this.lastSavedFile = target;
            this.dirty = false;
            return true;
        }

        public List<FakeV1Expression> getExpressions() {
            return expressions;
        }

        public FakeV1Pose getPose() {
            return pose;
        }

        public void setPose(final FakeV1Pose pose) {
            this.pose = pose;
        }
    }

    static final class FakeV1UiModel {
        private final FakeV1Project project;

        FakeV1UiModel(final FakeV1Project project) {
            this.project = project;
        }

        @SuppressWarnings("unused")
        private void c(final File baseDir, final String relativePath) {
            final FakeV1Expression imported =
                    new FakeV1Expression(relativePath, new File(baseDir, relativePath), 500, 500);
            project.getExpressions().add(imported);
        }

        @SuppressWarnings("unused")
        private void d(final File baseDir, final String relativePath) {
            project.setPose(new FakeV1Pose(new File(baseDir, relativePath), 500, new ArrayList<>()));
        }
    }

    static final class FakeV1PreviewWidget {
        Object lastExpression;

        public void setExpression(final FakeV1Expression expr) {
            this.lastExpression = expr;
        }
    }

    // ---- Fake Gen v2 host objects ----

    enum FakeV2BlendEnum {
        ADD,
        MULTIPLY,
        OVERWRITE
    }

    static final class FakeV2SdkParam {
        private final String id;
        private FakeV2BlendEnum blend;
        private float value;

        FakeV2SdkParam(final String id, final FakeV2BlendEnum blend, final float value) {
            this.id = id;
            this.blend = blend;
            this.value = value;
        }

        public String a() {
            return id;
        }

        public FakeV2BlendEnum b() {
            return blend;
        }

        public void a(final FakeV2BlendEnum blend) {
            this.blend = blend;
        }

        public float c() {
            return value;
        }

        public void a(final float value) {
            this.value = value;
        }
    }

    static final class FakeV2SdkWrapper {
        private final List<FakeV2SdkParam> params;

        FakeV2SdkWrapper(final List<FakeV2SdkParam> params) {
            this.params = params;
        }

        public List<FakeV2SdkParam> d() {
            return params;
        }
    }

    static final class FakeV2ExpressionEntry {
        private final String name;
        private File file;
        private Integer fadeIn;
        private Integer fadeOut;
        private boolean dirty;
        private final FakeV2SdkWrapper sdkWrapper;
        final Map<String, Boolean> included = new LinkedHashMap<>();
        int saveCount;
        int writeCount;
        File lastSavedTo;
        boolean skipSaveWrites;
        String fixedContent;

        FakeV2ExpressionEntry(
                final String name,
                final File file,
                final int fadeIn,
                final int fadeOut,
                final FakeV2SdkWrapper sdkWrapper) {
            this.name = name;
            this.file = file;
            this.fadeIn = fadeIn;
            this.fadeOut = fadeOut;
            this.sdkWrapper = sdkWrapper;
        }

        public String getName() {
            return name;
        }

        public File getFile() {
            return file;
        }

        public Integer getFadeInMSec() {
            return fadeIn;
        }

        public void updateFadeInMSec(final Integer fadeIn) {
            this.fadeIn = fadeIn;
            this.dirty = true;
        }

        public Integer getFadeOutMSec() {
            return fadeOut;
        }

        public void updateFadeOutMSec(final Integer fadeOut) {
            this.fadeOut = fadeOut;
            this.dirty = true;
        }

        public boolean isDirty() {
            return dirty;
        }

        public FakeV2SdkWrapper getSdkWrapper() {
            return sdkWrapper;
        }

        public boolean isIncludedParameter(final String paramId) {
            return Boolean.TRUE.equals(included.get(paramId));
        }

        public void includeParameter(final String paramId) {
            included.put(paramId, true);
            dirty = true;
        }

        public void excludeParameter(final String paramId) {
            included.put(paramId, false);
            dirty = true;
        }

        public FakeV2BlendEnum getBlendType(final String paramId) {
            return findParam(paramId).b();
        }

        public void changeBlendType(final String paramId, final FakeV2BlendEnum blend) {
            findParam(paramId).a(blend);
            dirty = true;
        }

        public float getTargetValue(final String paramId) {
            return findParam(paramId).c();
        }

        public void changeTargetValue(final String paramId, final float value) {
            findParam(paramId).a(value);
            dirty = true;
        }

        public float getAbsoluteValue(final String paramId) {
            return getTargetValue(paramId);
        }

        public void changeAbsoluteValue(final String paramId, final float value) {
            changeTargetValue(paramId, value);
        }

        public void save() {
            saveCount++;
            write(file);
            dirty = false;
        }

        public void saveTo(final File target) {
            lastSavedTo = target;
            file = target;
            write(target);
            dirty = false;
        }

        private void write(final File target) {
            if (skipSaveWrites || target == null) {
                return;
            }
            writeCount++;
            try {
                Files.writeString(
                        target.toPath(), fixedContent != null ? fixedContent : "{\"written\":" + writeCount + "}");
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }

        private FakeV2SdkParam findParam(final String paramId) {
            return sdkWrapper.d().stream()
                    .filter(p -> p.a().equals(paramId))
                    .findFirst()
                    .orElseThrow();
        }
    }

    static final class FakeV2ExprHolder {
        private final FakeV2ExpressionEntry entry;

        FakeV2ExprHolder(final FakeV2ExpressionEntry entry) {
            this.entry = entry;
        }

        public FakeV2ExpressionEntry b() {
            return entry;
        }
    }

    static final class FakeV2PoseRow {
        private final String partId;
        private Integer groupIndex;
        private String linkPartId;

        FakeV2PoseRow(final String partId, final Integer groupIndex, final String linkPartId) {
            this.partId = partId;
            this.groupIndex = groupIndex;
            this.linkPartId = linkPartId;
        }

        public String a() {
            return partId;
        }

        public Integer b() {
            return groupIndex;
        }

        public void a(final Integer groupIndex) {
            this.groupIndex = groupIndex;
        }

        public String c() {
            return linkPartId;
        }

        public void a(final String linkPartId) {
            this.linkPartId = linkPartId;
        }
    }

    static final class FakeV2PoseEntry {
        private File file;
        private boolean enabled;
        private Integer fadeIn;
        private boolean dirty;
        private final List<FakeV2PoseRow> rows;
        int reflectCount;
        int saveCount;
        int writeCount;
        File lastSavedTo;
        boolean skipSaveWrites;

        FakeV2PoseEntry(final File file, final boolean enabled, final int fadeIn, final List<FakeV2PoseRow> rows) {
            this.file = file;
            this.enabled = enabled;
            this.fadeIn = fadeIn;
            this.rows = rows;
        }

        public File getFile() {
            return file;
        }

        public boolean isEnablePose() {
            return enabled;
        }

        public void setEnablePose(final boolean enabled) {
            this.enabled = enabled;
            this.dirty = true;
        }

        public Integer getFadeInMSec() {
            return fadeIn;
        }

        public void updateFadeInMSec(final Integer fadeIn) {
            this.fadeIn = fadeIn;
            this.dirty = true;
        }

        public boolean isDirty() {
            return dirty;
        }

        public List<FakeV2PoseRow> getPartRows() {
            return rows;
        }

        public void reflectDataToSdkAndInitialize() {
            reflectCount++;
        }

        public void save() {
            saveCount++;
            write(file);
            dirty = false;
        }

        public void saveTo(final File target) {
            lastSavedTo = target;
            file = target;
            write(target);
            dirty = false;
        }

        private void write(final File target) {
            if (skipSaveWrites || target == null) {
                return;
            }
            try {
                Files.writeString(target.toPath(), "{\"written\":" + (++writeCount) + "}");
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
    }

    static final class FakeV2PoseHolder {
        private final FakeV2PoseEntry entry;

        FakeV2PoseHolder(final FakeV2PoseEntry entry) {
            this.entry = entry;
        }

        public FakeV2PoseEntry b() {
            return entry;
        }
    }

    /** Mirrors the reviewed v2 {@code OWAppProject} expression and pose create/import status enums. */
    enum FakeV2AssetStatus {
        SUCCEED,
        FAILED_INVALID_FILE,
        USER_CANCELLED_ON_JSON_VERSION_DIALOG
    }

    static final class FakeV2AppProject {
        private final List<FakeV2ExprHolder> exprs;
        private FakeV2PoseHolder poseHolder;
        FakeV2AssetStatus assetStatus = FakeV2AssetStatus.SUCCEED;
        Object lastReaderUsed;

        FakeV2AppProject(final List<FakeV2ExprHolder> exprs, final FakeV2PoseHolder poseHolder) {
            this.exprs = new ArrayList<>(exprs);
            this.poseHolder = poseHolder;
        }

        // 5.2.00..5.3.03 getters
        public List<FakeV2ExprHolder> a() {
            return exprs;
        }

        public FakeV2PoseHolder c() {
            return poseHolder;
        }

        // 5.3.04..5.3.05 getters
        public List<FakeV2ExprHolder> b() {
            return exprs;
        }

        public FakeV2PoseHolder d() {
            return poseHolder;
        }

        // Create expression (all v2)
        public FakeV2AssetStatus a(final String name, final String fileName) {
            if (isRejected()) {
                return assetStatus;
            }
            exprs.add(new FakeV2ExprHolder(
                    new FakeV2ExpressionEntry(name, new File(fileName), 500, 500, new FakeV2SdkWrapper(List.of()))));
            return assetStatus;
        }

        // Import expression (5.2.00..5.3.03)
        public FakeV2AssetStatus a(final String name, final File file) {
            if (isRejected()) {
                return assetStatus;
            }
            exprs.add(new FakeV2ExprHolder(
                    new FakeV2ExpressionEntry(name, file, 500, 500, new FakeV2SdkWrapper(List.of()))));
            return assetStatus;
        }

        // Import expression (5.3.04..5.3.05)
        public FakeV2AssetStatus a(final String name, final File file, final Object reader) {
            this.lastReaderUsed = reader;
            return a(name, file);
        }

        // Delete expression (all v2)
        public void e(final String name) {
            exprs.removeIf(h -> name.equals(h.b().getName()));
        }

        // Create pose (all v2)
        public FakeV2AssetStatus f(final String fileName) {
            if (isRejected()) {
                return assetStatus;
            }
            this.poseHolder = new FakeV2PoseHolder(new FakeV2PoseEntry(new File(fileName), true, 500, List.of()));
            return assetStatus;
        }

        // Import pose (5.2.00..5.3.03)
        public FakeV2AssetStatus b(final File file) {
            if (isRejected()) {
                return assetStatus;
            }
            this.poseHolder = new FakeV2PoseHolder(new FakeV2PoseEntry(file, true, 500, List.of()));
            return assetStatus;
        }

        // Import pose (5.3.04..5.3.05)
        public FakeV2AssetStatus a(final File file, final Object reader) {
            this.lastReaderUsed = reader;
            return b(file);
        }

        private boolean isRejected() {
            return assetStatus != FakeV2AssetStatus.SUCCEED;
        }

        // Delete pose (5.2.00..5.3.03)
        public void n() {
            this.poseHolder = null;
        }

        // Delete pose (5.3.04..5.3.05)
        public void o() {
            this.poseHolder = null;
        }
    }

    static final class FakeV2Project {
        private String modelPath;
        private final FakeV2AppProject appProject;
        boolean dirty;
        File lastSavedFile;

        FakeV2Project(final String modelPath, final FakeV2AppProject appProject) {
            this.modelPath = modelPath;
            this.appProject = appProject;
        }

        public String getModel3JsonFilePath() {
            return modelPath;
        }

        public void setModel3JsonFilePath(final String path) {
            this.modelPath = path;
        }

        public boolean isDirty() {
            return dirty;
        }

        public void setDirty(final boolean dirty) {
            this.dirty = dirty;
        }

        @SuppressWarnings("unused")
        private boolean saveModel3Json_exe(final File target) {
            this.lastSavedFile = target;
            this.dirty = false;
            return true;
        }

        public FakeV2AppProject getOwProject() {
            return appProject;
        }
    }

    static final class FakeV2PreviewWidget {
        Object lastExpressionEntry;

        public void setExpression(final FakeV2ExpressionEntry entry) {
            this.lastExpressionEntry = entry;
        }
    }

    static final class FakeV2PreviewController {
        Object lastSdkWrapper;

        public void a(final FakeV2SdkWrapper sdkWrapper) {
            this.lastSdkWrapper = sdkWrapper;
        }
    }
}
