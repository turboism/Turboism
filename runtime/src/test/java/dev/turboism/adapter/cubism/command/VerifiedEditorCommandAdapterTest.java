package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.command.export.AnimationDeserializeContextSupport;
import dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCollectedAnimationExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorEmbeddedModelExportOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorMotionExportOptions;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.export.EditorSceneExportScope;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocExportType;
import dev.turboism.test.ui.SwingUiTest;
import dev.turboism.ui.host.EdtDispatch;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@SwingUiTest
class VerifiedEditorCommandAdapterTest {

    @TempDir
    Path tempDir;

    @AfterEach
    void clearHost() {
        Host.frame = null;
    }

    @Test
    void reportsAndExecutesOnlyEnabledCommandsPresentInTheCurrentMenu() {
        AtomicInteger calls = new AtomicInteger();
        AtomicBoolean invokedOnEdt = new AtomicBoolean();
        JMenuItem next = item("CMD_NEXT_FRAME", true, calls, invokedOnEdt);
        JMenuItem disabled = item("CMD_DELETE", false, calls, invokedOnEdt);
        Host.install(menu(next, disabled));
        VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(resolver("5.3.02"));

        assertEquals(Set.of(EditorCommand.NEXT_FRAME), adapter.available());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                adapter.execute(EditorCommand.NEXT_FRAME).status());
        assertEquals(1, calls.get());
        assertTrue(invokedOnEdt.get());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                adapter.execute(EditorCommand.DELETE).status());
    }

    @Test
    void failsClosedForMissingHostStateAndUnsupportedVersions() {
        VerifiedEditorCommandAdapter noHost = new VerifiedEditorCommandAdapter(resolver("5.3.02"));
        assertEquals(Set.of(), noHost.available());
        assertEquals(
                EditorCommandResult.Status.UNAVAILABLE,
                noHost.execute(EditorCommand.NEXT_FRAME).status());

        Host.install(menu(item("CMD_EXPAND_WARPDEFORMER", true, new AtomicInteger(), new AtomicBoolean())));
        VerifiedEditorCommandAdapter oldVersion = new VerifiedEditorCommandAdapter(resolver("5.2.03"));
        assertFalse(oldVersion.available().contains(EditorCommand.EXPAND_WARPDEFORMER));
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                oldVersion.execute(EditorCommand.EXPAND_WARPDEFORMER).status());
    }

    @Test
    void loadsAllNativeEditorCommandIdsFromJsonAndEnforces5303And5304Boundaries() {
        for (EditorCommand command : EditorCommand.values()) {
            String nativeId = NativeEditorCommandIds.id(command);
            assertTrue(nativeId != null && nativeId.startsWith("CMD_"), "missing JSON native id for " + command.name());
            assertEquals(Optional.of(command), NativeEditorCommandIds.commandForNativeId(nativeId));
            assertEquals(command.id(), NativeEditorCommandIds.commandIdForNativeId(nativeId));
        }

        AtomicInteger calls = new AtomicInteger();
        AtomicBoolean invokedOnEdt = new AtomicBoolean();
        Host.install(menu(
                item("CMD_SET_CURRENT_PARAMETER_AS_DEFAULT", true, calls, invokedOnEdt),
                item("CMD_PASTE_AS_COPIED_SHAPE", true, calls, invokedOnEdt),
                item("CMD_PLAY_OR_STOP_RANDOM_POSE", true, calls, invokedOnEdt),
                item("CMD_PALETTE_SET_MOVE_TARGET", true, calls, invokedOnEdt),
                item("CMD_PALETTE_MOVE_HERE", true, calls, invokedOnEdt)));

        VerifiedEditorCommandAdapter v5302 = new VerifiedEditorCommandAdapter(resolver("5.3.02"));
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                v5302.execute(EditorCommand.SET_CURRENT_PARAMETER_AS_DEFAULT).status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                v5302.execute(EditorCommand.PASTE_AS_COPIED_SHAPE).status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                v5302.execute(EditorCommand.PLAY_OR_STOP_RANDOM_POSE).status());

        VerifiedEditorCommandAdapter v5303 = new VerifiedEditorCommandAdapter(resolver("5.3.03"));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                v5303.execute(EditorCommand.SET_CURRENT_PARAMETER_AS_DEFAULT).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                v5303.execute(EditorCommand.PASTE_AS_COPIED_SHAPE).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                v5303.execute(EditorCommand.PLAY_OR_STOP_RANDOM_POSE).status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                v5303.execute(EditorCommand.PALETTE_SET_MOVE_TARGET).status());
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                v5303.execute(EditorCommand.PALETTE_MOVE_HERE).status());
        assertEquals(3, calls.get());
        assertTrue(invokedOnEdt.get());

        VerifiedEditorCommandAdapter v5304 = new VerifiedEditorCommandAdapter(resolver("5.3.04"));
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                v5304.execute(EditorCommand.PALETTE_SET_MOVE_TARGET).status());
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                v5304.execute(EditorCommand.PALETTE_MOVE_HERE).status());
        assertEquals(5, calls.get());
    }

    @Test
    void sanitizesHostCallbackFailures() {
        JMenuItem failing = new JMenuItem("failing");
        failing.setActionCommand("CMD_NEXT_FRAME");
        failing.addActionListener(ignored -> {
            throw new IllegalStateException("private host detail");
        });
        Host.install(menu(failing));

        EditorCommandResult result =
                new VerifiedEditorCommandAdapter(resolver("5.3.02")).execute(EditorCommand.NEXT_FRAME);

        assertEquals(EditorCommandResult.Status.FAILED, result.status());
        assertEquals(EditorCommand.NEXT_FRAME.id(), result.commandId());
    }

    @Test
    void importMotionKeepsFileCommandWorkOffTheEdtAndTheNativeImportOnIt() throws Exception {
        VerifiedEditorFileCommandOperationsTest.FakeHost fileHost =
                new VerifiedEditorFileCommandOperationsTest.FakeHost();
        fileHost.app.viewContext = fileHost.sceneView;
        VerifiedEditorCommandAdapter adapter =
                new VerifiedEditorCommandAdapter(null, null, fileHost.fileResolver("5.3.05"));

        Path mtnFile = tempDir.resolve("adapter.mtn");
        Files.writeString(mtnFile, "$fps=30\nPARAM_ANGLE_X=0,10,20\n", StandardCharsets.UTF_8);
        VerifiedEditorFileCommandOperationsTest.FakeHost.FakeV5304MotionImporter.INSTANCE.lastImportOnEdt = null;
        Map<String, long[]> baseline = EdtDispatch.labelSnapshot();

        EditorCommandResult result = adapter.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.IMPORT_MOTION, mtnFile, EditorOverwritePolicy.REPLACE_EXISTING));

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertEquals(
                Boolean.TRUE,
                VerifiedEditorFileCommandOperationsTest.FakeHost.FakeV5304MotionImporter.INSTANCE.lastImportOnEdt,
                "the native import must still run on the EDT");
        assertFalse(
                VerifiedEditorFileCommandOperationsTest.FakeHost.FakeV5304MotionImporter.INSTANCE.lastFile.exists(),
                "the prepared temporary motion file must be removed after the native import");
        // Both motion-import phases were dispatched from the caller: had the adapter wrapped the whole
        // file command in one EDT hop, EdtDispatch would have run them inline and counted neither.
        assertEquals(
                1L,
                dispatchedSince(baseline, VerifiedEditorFileCommandOperations.MOTION_IMPORT_SCENE_CHECK_LABEL),
                "the scene pre-check must be a round trip from the calling thread, not an EDT wrapper");
        assertEquals(
                1L,
                dispatchedSince(baseline, VerifiedEditorFileCommandOperations.MOTION_IMPORT_HOST_LABEL),
                "the native import phase must be a round trip from the calling thread");
    }

    @Test
    void exportMotionSingleAndMultiSceneRunHostAccessOnEdtAndDiskIoOffEdt() throws Exception {
        MultiSceneBatchExportTest.FakeHost batchHost = new MultiSceneBatchExportTest.FakeHost();
        MultiSceneBatchExportTest.FakeSceneDoc s1 = batchHost.addScene("guid-1", "Intro", true, "track-intro");
        batchHost.addScene("guid-2", "Idle", false, "track-idle");
        batchHost.addScene("guid-3", "Outro", true, "track-outro");
        batchHost.setActiveScene(s1);

        VerifiedEditorCommandAdapter adapter =
                new VerifiedEditorCommandAdapter(null, null, batchHost.openResolver("5.3.05"));
        assertFalse(SwingUtilities.isEventDispatchThread(), "test must invoke adapter from a non-EDT thread");

        // 1. Single-scene EXPORT_MOTION: 0 global EDT wrapper hops, 1 short host-serialize hop on EDT.
        Path singleOut = tempDir.resolve("adapter-single.motion3.json");
        List<Boolean> singleOnEdt = new ArrayList<>();
        Map<String, long[]> singleBaseline = EdtDispatch.labelSnapshot();
        MultiSceneBatchExportTest.FakeMotionExporter.HOOK = (doc, track) -> {
            singleOnEdt.add(SwingUtilities.isEventDispatchThread());
            return "{\"scene\":\"" + doc.source.sceneName + "\",\"track\":\"" + track.name + "\"}";
        };
        try {
            EditorCommandResult singleResult = adapter.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_MOTION,
                    singleOut,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    false,
                    Optional.of(EditorMotionExportOptions.defaults())));
            assertEquals(EditorCommandResult.Status.EXECUTED, singleResult.status());
        } finally {
            MultiSceneBatchExportTest.FakeMotionExporter.HOOK = null;
        }
        assertEquals(List.of(Boolean.TRUE), singleOnEdt, "single-scene host serialization must run on EDT");
        assertEquals(
                0L,
                dispatchedSince(singleBaseline, "editor command EDT operation"),
                "adapter must not wrap EXPORT_MOTION in the global onEdt wrapper");
        assertEquals(
                1L,
                dispatchedSince(singleBaseline, VerifiedMotionCommandExecutor.MOTION_EXPORT_HOST_LABEL),
                "single-scene EXPORT_MOTION must perform exactly one short EDT round trip");
        assertTrue(Files.readString(singleOut, StandardCharsets.UTF_8).contains("track-intro"));

        // 2. Multi-scene EXPORT_MOTION (2 flagged scenes): 0 global EDT wrapper hops, 1 plan + 2 scene hops.
        Path batchDir = Files.createDirectories(tempDir.resolve("adapter-batch-motion"));
        EditorMotionExportOptions batchOpts = new EditorMotionExportOptions(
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
                EditorSceneExportScope.exportFlaggedScenes());
        List<Boolean> batchOnEdt = new ArrayList<>();
        Map<String, long[]> batchBaseline = EdtDispatch.labelSnapshot();
        MultiSceneBatchExportTest.FakeMotionExporter.HOOK = (doc, track) -> {
            batchOnEdt.add(SwingUtilities.isEventDispatchThread());
            return "{\"scene\":\"" + doc.source.sceneName + "\",\"track\":\"" + track.name + "\"}";
        };
        try {
            EditorCommandResult batchResult = adapter.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_MOTION,
                    batchDir.resolve("bundle.motion3.json"),
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    true,
                    Optional.of(batchOpts)));
            assertEquals(EditorCommandResult.Status.EXECUTED, batchResult.status());
        } finally {
            MultiSceneBatchExportTest.FakeMotionExporter.HOOK = null;
        }
        assertEquals(List.of(Boolean.TRUE, Boolean.TRUE), batchOnEdt, "each scene serialization must run on EDT");
        assertEquals(
                0L,
                dispatchedSince(batchBaseline, "editor command EDT operation"),
                "adapter must not wrap multi-scene EXPORT_MOTION in the global onEdt wrapper");
        assertEquals(
                1L,
                dispatchedSince(batchBaseline, VerifiedMotionCommandExecutor.MOTION_BATCH_PLAN_LABEL),
                "multi-scene EXPORT_MOTION must perform 1 short planning EDT round trip");
        assertEquals(
                2L,
                dispatchedSince(batchBaseline, VerifiedMotionCommandExecutor.MOTION_BATCH_SCENE_LABEL),
                "multi-scene EXPORT_MOTION must perform N independent per-scene EDT round trips");
        assertTrue(Files.isRegularFile(batchDir.resolve("Intro.motion3.json")));
        assertTrue(Files.isRegularFile(batchDir.resolve("Outro.motion3.json")));
        assertFalse(Files.exists(batchDir.resolve("Idle.motion3.json")));
    }

    @Test
    void exportCollectedAnimationSnapshotsOnEdtAndRunsIoAndPackagingOffEdt() throws Exception {
        Path workDir = tempDir.resolve("collected-adapter-src");
        Files.createDirectories(workDir);
        Path cmo3 = workDir.resolve("hero.cmo3");
        Files.writeString(cmo3, "CMO3-ADAPTER-BYTES", StandardCharsets.UTF_8);

        CollectedProbeHost.reset(
                "AdapterProbe", workDir.resolve("AdapterProbe.can3").toFile(), cmo3.toFile(), true);
        VerifiedMemberResolver fileResolver = CollectedProbeHost.fileResolver("5.3.05");
        VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(null, null, fileResolver);

        Thread callerThread = Thread.currentThread();
        assertFalse(SwingUtilities.isEventDispatchThread(), "test must invoke adapter from a non-EDT thread");

        Path zipOut = tempDir.resolve("adapter-collected.zip");
        ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                zipOut,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true)));

        EditorCommandResult result = adapter.execute(command);

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertTrue(Files.isRegularFile(zipOut));
        assertTrue(CollectedProbeHost.activeLookupOnEdt.get(), "active animation lookup must run on the EDT");
        assertTrue(CollectedProbeHost.writeXmlOnEdt.get(), "UUSerialize.writeXml must run on the EDT");
        assertTrue(
                CollectedProbeHost.animationNameOnEdt.get(), "deriveCan3FileName must read live animation on the EDT");

        assertFalse(CollectedProbeHost.readXmlOnEdt.get(), "UUSerialize.readXml must run off the EDT");
        assertFalse(CollectedProbeHost.resourceManagerOnEdt.get(), "getResourceManager must run off the EDT");
        assertFalse(CollectedProbeHost.refListOnEdt.get(), "resource enumeration must run off the EDT");
        assertFalse(CollectedProbeHost.setSrcFileOnEdt.get(), "clone resource path rewrite must run off the EDT");
        assertFalse(CollectedProbeHost.saveAnimationOnEdt.get(), "CAnimation.saveAnimation must run off the EDT");
        assertEquals(callerThread, CollectedProbeHost.saveAnimationThread.get(), "off-EDT work runs on caller thread");
        assertTrue(
                CollectedProbeHost.edtResponsiveDuringSave.get(),
                "Swing EDT must remain responsive while off-EDT save/packaging executes");

        Path stagedDir = CollectedProbeHost.stagedDirObserved.get();
        assertTrue(stagedDir != null && !Files.exists(stagedDir), "temporary staging directory must be cleaned up");
        assertEquals(cmo3.toFile(), CollectedProbeHost.liveResource.getSrcFile(), "live resource must not be mutated");
    }

    @Test
    void exportCollectedAnimationCalledDirectlyOnEdtCompletesWithoutDeadlock() throws Exception {
        Path workDir = tempDir.resolve("collected-edt-direct");
        Files.createDirectories(workDir);
        Path cmo3 = workDir.resolve("direct.cmo3");
        Files.writeString(cmo3, "DIRECT-EDT-BYTES", StandardCharsets.UTF_8);

        CollectedProbeHost.reset("DirectEdt", workDir.resolve("DirectEdt.can3").toFile(), cmo3.toFile(), false);
        VerifiedMemberResolver fileResolver = CollectedProbeHost.fileResolver("5.3.05");
        VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(null, null, fileResolver);

        Path zipOut = tempDir.resolve("direct-edt.zip");
        ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                zipOut,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true)));
        AtomicReference<EditorCommandResult> resultRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> resultRef.set(adapter.execute(command)));

        assertEquals(EditorCommandResult.Status.EXECUTED, resultRef.get().status());
        assertTrue(Files.isRegularFile(zipOut));
    }

    @Test
    void exportModelAsPngAndPsdThroughAdapterRenderOnEdtAndWriteOffEdt() throws Exception {
        VerifiedExportCommandExecutorTest.FakeExportHost host = new VerifiedExportCommandExecutorTest.FakeExportHost();
        host.verifyEdtResponsiveDuringWrite = true;
        VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(
                host.supportResolver("5.3.05"),
                null,
                null,
                null,
                null,
                null,
                host.exportResolver("5.3.05"),
                null,
                null);

        Thread callerThread = Thread.currentThread();
        assertFalse(SwingUtilities.isEventDispatchThread(), "test must invoke adapter from a non-EDT thread");

        Map<String, long[]> baseline = EdtDispatch.labelSnapshot();
        Path pngTarget = tempDir.resolve("adapter-export.png");
        EditorCommandResult pngResult = adapter.execute(
                new dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest(
                        VerifiedExportCommandExecutorTest.writeHandle("adapter-export.png"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        512,
                        512),
                pngTarget);

        assertEquals(EditorCommandResult.Status.EXECUTED, pngResult.status());
        assertEquals(Boolean.TRUE, host.lastPngRenderOnEdt.get(), "PNG render must run on EDT");
        assertEquals(Boolean.FALSE, host.lastPngWriteOnEdt.get(), "PNG write must run off EDT");
        assertEquals(callerThread, host.lastPngWriteThread.get(), "PNG write must run on caller thread");
        assertTrue(host.edtResponsiveDuringPngWrite.get(), "EDT must stay responsive during PNG write");
        assertEquals(
                1L,
                dispatchedSince(baseline, VerifiedExportCommandExecutor.EXPORT_PNG_RENDER_LABEL),
                "PNG render must hop to EDT from caller thread without outer adapter EDT wrapper");

        Path psdTarget = tempDir.resolve("adapter-export.psd");
        EditorCommandResult psdResult = adapter.execute(
                new dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest(
                        VerifiedExportCommandExecutorTest.writeHandle("adapter-export.psd"),
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        512,
                        512),
                psdTarget);

        assertEquals(EditorCommandResult.Status.EXECUTED, psdResult.status());
        assertEquals(Boolean.TRUE, host.lastPsdRenderOnEdt.get(), "PSD render must run on EDT");
        assertEquals(Boolean.FALSE, host.lastPsdWriteOnEdt.get(), "PSD write must run off EDT");
        assertEquals(callerThread, host.lastPsdWriteThread.get(), "PSD write must run on caller thread");
        assertTrue(host.edtResponsiveDuringPsdWrite.get(), "EDT must stay responsive during PSD write");
        assertEquals(
                1L,
                dispatchedSince(baseline, VerifiedExportCommandExecutor.EXPORT_PSD_RENDER_LABEL),
                "PSD render must hop to EDT from caller thread without outer adapter EDT wrapper");
    }

    @Test
    void exportCollectedAnimationFailsClosedOnUnreviewedCubismVersion() throws Exception {
        Path workDir = tempDir.resolve("collected-unreviewed");
        Files.createDirectories(workDir);
        Path cmo3 = workDir.resolve("unreviewed.cmo3");
        Files.writeString(cmo3, "UNREVIEWED-BYTES", StandardCharsets.UTF_8);

        CollectedProbeHost.reset(
                "Unreviewed", workDir.resolve("Unreviewed.can3").toFile(), cmo3.toFile(), false);
        VerifiedMemberResolver fileResolver = CollectedProbeHost.fileResolver("5.9.99");
        VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(null, null, fileResolver);

        Path zipOut = tempDir.resolve("unreviewed.zip");
        ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                zipOut,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true)));

        EditorCommandResult result = adapter.execute(command);

        assertEquals(EditorCommandResult.Status.UNSUPPORTED_VERSION, result.status());
        assertEquals(EditorFileCommand.EXPORT_COLLECTED_ANIMATION.id(), result.commandId());
        assertFalse(Files.exists(zipOut), "unsupported version must fail before creating output");
        assertFalse(CollectedProbeHost.activeLookupOnEdt.get(), "unsupported version must fail before host lookup");
    }

    @Test
    void exportEmbeddedModelSdkSnapshotsAndExportsMocOnEdtAndWritesBundleOffEdt() throws Exception {
        VerifiedEditorFileCommandOperationsTest.FakeHost fileHost =
                new VerifiedEditorFileCommandOperationsTest.FakeHost();
        VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(
                null, fileHost.fileModelResolver("5.3.05"), fileHost.fileResolver("5.3.05"));

        Thread callerThread = Thread.currentThread();
        assertFalse(SwingUtilities.isEventDispatchThread(), "test must invoke adapter from a non-EDT thread");

        Path sdkDir = Files.createDirectory(tempDir.resolve("embedded-sdk-off-edt"));
        Path mocOut = sdkDir.resolve("hero.moc3");
        AtomicReference<Boolean> resolvePathOnEdt = new AtomicReference<>();
        AtomicReference<Boolean> writeBundleOnEdt = new AtomicReference<>();
        AtomicReference<Thread> writeBundleThread = new AtomicReference<>();
        AtomicBoolean edtResponsiveDuringWrite = new AtomicBoolean();

        RuntimeModelExportHooks.Hook previousHook = RuntimeModelExportHooks.active();
        RuntimeModelExportHooks.Hook probeHook = new RuntimeModelExportHooks.Hook() {
            @Override
            public Path resolveTargetSavePath(final Path requestedPath) {
                resolvePathOnEdt.set(SwingUtilities.isEventDispatchThread());
                return requestedPath;
            }

            @Override
            public Path exportRuntimeModel(
                    final String documentId, final Path requestedMoc3Path, final byte[] moc3Payload)
                    throws IOException {
                writeBundleOnEdt.set(SwingUtilities.isEventDispatchThread());
                writeBundleThread.set(Thread.currentThread());
                try {
                    SwingUtilities.invokeAndWait(() -> edtResponsiveDuringWrite.set(true));
                } catch (Exception e) {
                    throw new IOException("EDT was blocked during SDK bundle write", e);
                }
                Files.write(requestedMoc3Path, moc3Payload);
                return requestedMoc3Path;
            }
        };
        RuntimeModelExportHooks.set(probeHook);
        try {
            Map<String, long[]> baseline = EdtDispatch.labelSnapshot();
            EditorCommandResult result = adapter.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_EMBEDDED_MODEL, mocOut, EditorOverwritePolicy.REPLACE_EXISTING, true));

            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertTrue(Files.isRegularFile(mocOut));
            assertTrue(Files.isRegularFile(sdkDir.resolve("hero.model3.json")));
            assertEquals(
                    0L,
                    dispatchedSince(baseline, "editor command EDT operation"),
                    "adapter must not wrap EXPORT_EMBEDDED_MODEL in the global onEdt wrapper");
            assertEquals(
                    1L,
                    dispatchedSince(
                            baseline, VerifiedSnapshotCommandExecutor.EMBEDDED_MODEL_EXPORT_HOST_SNAPSHOT_LABEL),
                    "host snapshot must be a dedicated EDT round trip from the calling thread");
            assertEquals(
                    1L,
                    dispatchedSince(baseline, "Cubism official MOC export"),
                    "official MOC export must be a dedicated EDT round trip from the calling thread");
            assertEquals(Boolean.FALSE, resolvePathOnEdt.get(), "path resolution must run off the EDT");
            assertEquals(Boolean.FALSE, writeBundleOnEdt.get(), "SDK bundle disk write must run off the EDT");
            assertEquals(callerThread, writeBundleThread.get(), "off-EDT SDK bundle write runs on caller thread");
            assertTrue(
                    edtResponsiveDuringWrite.get(), "Swing EDT must remain responsive while SDK bundle write executes");
        } finally {
            RuntimeModelExportHooks.clear(probeHook);
            RuntimeModelExportHooks.set(previousHook);
        }
    }

    @Test
    void templateExportAndApplyExecuteOffEdtWithoutGlobalOnEdtWrapper() throws Exception {
        VerifiedEditorFileCommandOperationsTest.FakeHost fileHost =
                new VerifiedEditorFileCommandOperationsTest.FakeHost();
        Thread callerThread = Thread.currentThread();
        assertFalse(SwingUtilities.isEventDispatchThread(), "test must invoke adapter from a non-EDT thread");

        AtomicReference<Boolean> exporterOnEdt = new AtomicReference<>();
        AtomicReference<Thread> exporterThread = new AtomicReference<>();
        AtomicReference<Boolean> applierOnEdt = new AtomicReference<>();
        AtomicReference<Thread> applierThread = new AtomicReference<>();

        Path exportOut = tempDir.resolve("off-edt-export.cmo3");
        Path applyIn = tempDir.resolve("off-edt-apply.cmo3");
        Files.writeString(applyIn, "TEMPLATE-CMO3", StandardCharsets.UTF_8);

        VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(
                null,
                fileHost.fileModelResolver("5.3.05"),
                fileHost.fileResolver("5.3.05"),
                null,
                null,
                null,
                null,
                null,
                null,
                file -> {
                    applierOnEdt.set(SwingUtilities.isEventDispatchThread());
                    applierThread.set(Thread.currentThread());
                },
                target -> {
                    exporterOnEdt.set(SwingUtilities.isEventDispatchThread());
                    exporterThread.set(Thread.currentThread());
                    try {
                        Files.writeString(target.modelFile(), "EXPORTED-CMO3", StandardCharsets.UTF_8);
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                },
                null,
                null,
                null);

        Map<String, long[]> baseline = EdtDispatch.labelSnapshot();
        EditorCommandResult exportResult = adapter.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_AS_TEMPLATE, exportOut, EditorOverwritePolicy.REPLACE_EXISTING, false));
        EditorCommandResult applyResult = adapter.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.MODELING_TEMPLATE, applyIn, EditorOverwritePolicy.REJECT_EXISTING, false));

        assertEquals(EditorCommandResult.Status.EXECUTED, exportResult.status());
        assertEquals(EditorCommandResult.Status.EXECUTED, applyResult.status());
        assertEquals(
                0L,
                dispatchedSince(baseline, "editor command EDT operation"),
                "EXPORT_AS_TEMPLATE and MODELING_TEMPLATE must bypass global onEdt wrapper");
        assertEquals(Boolean.FALSE, exporterOnEdt.get(), "EXPORT_AS_TEMPLATE must invoke exporter off-EDT");
        assertEquals(callerThread, exporterThread.get());
        assertEquals(Boolean.FALSE, applierOnEdt.get(), "MODELING_TEMPLATE must invoke applier off-EDT");
        assertEquals(callerThread, applierThread.get());
    }

    @Test
    void exportEmbeddedModelNizimaSnapshotsAndExportsMocOnEdtAndPackagesZipsOffEdt() throws Exception {
        VerifiedEditorFileCommandOperationsTest.FakeHost fileHost =
                new VerifiedEditorFileCommandOperationsTest.FakeHost();
        Path sourceCmo3 = tempDir.resolve("nizima_adapter_source.cmo3");
        Files.write(sourceCmo3, "NIZIMA-CMO3-OFF-EDT-PAYLOAD".getBytes(StandardCharsets.UTF_8));
        fileHost.modelingDoc.sourceFile = sourceCmo3.toFile();
        fileHost.modelSource.exportImages = List.of(
                new VerifiedEditorFileCommandOperationsTest.FakeHost.FakeImage(16, 8),
                new VerifiedEditorFileCommandOperationsTest.FakeHost.FakeImage(8, 4));
        VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(
                null, fileHost.fileModelResolver("5.3.05"), fileHost.fileResolver("5.3.05"));

        assertFalse(SwingUtilities.isEventDispatchThread(), "test must invoke adapter from a non-EDT thread");

        Path nizimaDir = Files.createDirectory(tempDir.resolve("embedded-nizima-off-edt"));
        Path requestedMoc = nizimaDir.resolve("ignored.moc3");
        CubismMocExportSettings nizimaSettings = new CubismMocExportSettings(
                0f,
                0f,
                100f,
                false,
                false,
                false,
                false,
                true,
                true,
                Optional.empty(),
                true,
                true,
                true,
                true,
                false,
                1,
                false,
                true,
                true,
                Optional.of(CubismMocExportType.NIZIMA),
                "Adapter Hero",
                2);

        Map<String, long[]> baseline = EdtDispatch.labelSnapshot();
        EditorCommandResult result = adapter.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_EMBEDDED_MODEL,
                requestedMoc,
                EditorOverwritePolicy.REPLACE_EXISTING,
                true,
                Optional.of(new EditorEmbeddedModelExportOptions(nizimaSettings))));

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertTrue(Files.isRegularFile(nizimaDir.resolve("export.zip")));
        assertTrue(Files.isRegularFile(nizimaDir.resolve("preview.zip")));
        assertTrue(Files.isRegularFile(nizimaDir.resolve("original.zip")));
        assertEquals(
                0L,
                dispatchedSince(baseline, "editor command EDT operation"),
                "adapter must not wrap EXPORT_EMBEDDED_MODEL in the global onEdt wrapper");
        assertEquals(
                1L,
                dispatchedSince(baseline, VerifiedSnapshotCommandExecutor.EMBEDDED_MODEL_EXPORT_HOST_SNAPSHOT_LABEL),
                "host snapshot must be a dedicated EDT round trip from the calling thread");
        assertEquals(
                1L,
                dispatchedSince(baseline, "Cubism official MOC export"),
                "official MOC export must be a dedicated EDT round trip from the calling thread");
    }

    @Test
    void exportEmbeddedModelCalledDirectlyOnEdtCompletesWithoutDeadlock() throws Exception {
        VerifiedEditorFileCommandOperationsTest.FakeHost fileHost =
                new VerifiedEditorFileCommandOperationsTest.FakeHost();
        VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(
                null, fileHost.fileModelResolver("5.3.05"), fileHost.fileResolver("5.3.05"));

        Path sdkDir = Files.createDirectory(tempDir.resolve("embedded-sdk-edt-direct"));
        Path mocOut = sdkDir.resolve("direct.moc3");
        ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_EMBEDDED_MODEL, mocOut, EditorOverwritePolicy.REPLACE_EXISTING, true);

        AtomicReference<EditorCommandResult> resultRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> resultRef.set(adapter.execute(command)));

        assertEquals(EditorCommandResult.Status.EXECUTED, resultRef.get().status());
        assertTrue(Files.isRegularFile(mocOut));
        assertTrue(Files.isRegularFile(sdkDir.resolve("direct.model3.json")));
    }

    @Test
    void replaceModelAndResourceBypassGlobalEdtWrapperAndPrevalidateOffEdt() throws Exception {
        VerifiedEditorFileCommandOperationsTest.FakeHost fileHost =
                new VerifiedEditorFileCommandOperationsTest.FakeHost();
        fileHost.app.viewContext = fileHost.sceneView;
        VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(
                null, fileHost.fileModelResolver("5.3.05"), fileHost.fileResolver("5.3.05"));

        assertFalse(SwingUtilities.isEventDispatchThread(), "test must invoke adapter from a non-EDT thread");

        Path validCmo3 = tempDir.resolve("adapter-valid.cmo3");
        byte[] caff = new byte[64];
        caff[0] = 'C';
        caff[1] = 'A';
        caff[2] = 'F';
        caff[3] = 'F';
        Files.write(validCmo3, caff);

        Path corruptCmo3 = tempDir.resolve("adapter-corrupt.cmo3");
        Files.writeString(corruptCmo3, "NOT_A_CAFF_FILE", StandardCharsets.UTF_8);

        // 1. Corrupt .cmo3 is rejected off-EDT before any host lookup EDT dispatch
        Map<String, long[]> corruptBaseline = EdtDispatch.labelSnapshot();
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.REPLACE_MODEL,
                                corruptCmo3,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false))
                        .status());
        assertEquals(
                EditorCommandResult.Status.FAILED,
                adapter.execute(new ResolvedEditorFileCommand(
                                EditorFileCommand.REPLACE_MODEL_RESOURCE,
                                corruptCmo3,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                false))
                        .status());
        assertEquals(
                0L,
                dispatchedSince(corruptBaseline, "editor command EDT operation"),
                "adapter must not wrap REPLACE_MODEL/REPLACE_MODEL_RESOURCE in global onEdt");
        assertEquals(
                0L,
                dispatchedSince(corruptBaseline, VerifiedSnapshotCommandExecutor.REPLACE_MODEL_HOST_RESOLVE_LABEL),
                "invalid .cmo3 must fail off-EDT before host lookup dispatch");
        assertEquals(
                0L,
                dispatchedSince(
                        corruptBaseline, VerifiedSnapshotCommandExecutor.REPLACE_MODEL_RESOURCE_HOST_RESOLVE_LABEL),
                "invalid .cmo3 must fail off-EDT before host resource lookup dispatch");

        // 2. Valid REPLACE_MODEL bypasses global onEdt wrapper and uses dedicated short EDT dispatches
        Map<String, long[]> replaceBaseline = EdtDispatch.labelSnapshot();
        EditorCommandResult replaceResult = adapter.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.REPLACE_MODEL, validCmo3, EditorOverwritePolicy.REJECT_EXISTING, false));
        assertEquals(EditorCommandResult.Status.EXECUTED, replaceResult.status());
        assertEquals(
                0L,
                dispatchedSince(replaceBaseline, "editor command EDT operation"),
                "REPLACE_MODEL must bypass global onEdt wrapper");
        assertEquals(
                1L,
                dispatchedSince(replaceBaseline, VerifiedSnapshotCommandExecutor.REPLACE_MODEL_HOST_RESOLVE_LABEL),
                "REPLACE_MODEL must resolve host target in one short EDT dispatch");
        assertEquals(
                1L,
                dispatchedSince(replaceBaseline, "Cubism animation track model replace"),
                "REPLACE_MODEL must commit in one atomic EDT dispatch");
        assertEquals(1, fileHost.sceneDoc.animation.resourceManager.updateMapCount);

        // 3. Valid REPLACE_MODEL_RESOURCE bypasses global onEdt wrapper and uses dedicated short EDT dispatches
        Map<String, long[]> relinkBaseline = EdtDispatch.labelSnapshot();
        EditorCommandResult relinkResult = adapter.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.REPLACE_MODEL_RESOURCE, validCmo3, EditorOverwritePolicy.REJECT_EXISTING, false));
        assertEquals(EditorCommandResult.Status.EXECUTED, relinkResult.status());
        assertEquals(
                0L,
                dispatchedSince(relinkBaseline, "editor command EDT operation"),
                "REPLACE_MODEL_RESOURCE must bypass global onEdt wrapper");
        assertEquals(
                1L,
                dispatchedSince(
                        relinkBaseline, VerifiedSnapshotCommandExecutor.REPLACE_MODEL_RESOURCE_HOST_RESOLVE_LABEL),
                "REPLACE_MODEL_RESOURCE must resolve host resource in one short EDT dispatch");
        assertEquals(
                1L,
                dispatchedSince(relinkBaseline, "Cubism animation resource relink"),
                "REPLACE_MODEL_RESOURCE must commit in one atomic EDT dispatch");

        // 4. Calling directly on EDT still completes without deadlock
        Path directEdtCmo3 = tempDir.resolve("adapter-direct-edt.cmo3");
        Files.write(directEdtCmo3, caff);
        AtomicReference<EditorCommandResult> directResult = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> directResult.set(adapter.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.REPLACE_MODEL, directEdtCmo3, EditorOverwritePolicy.REJECT_EXISTING, false))));
        assertEquals(EditorCommandResult.Status.EXECUTED, directResult.get().status());
    }

    private static long dispatchedSince(final Map<String, long[]> baseline, final String label) {
        long[] before = baseline.get(label);
        long[] after = EdtDispatch.labelSnapshot().get(label);
        return (after == null ? 0L : after[0]) - (before == null ? 0L : before[0]);
    }

    private static JMenuItem item(
            final String command, final boolean enabled, final AtomicInteger calls, final AtomicBoolean invokedOnEdt) {
        JMenuItem item = new JMenuItem(command);
        item.setActionCommand(command);
        item.setEnabled(enabled);
        item.addActionListener(ignored -> {
            calls.incrementAndGet();
            invokedOnEdt.set(SwingUtilities.isEventDispatchThread());
        });
        return item;
    }

    private static JMenuBar menu(final JMenuItem... items) {
        JMenuBar bar = new JMenuBar();
        JMenu menu = new JMenu("test");
        for (JMenuItem item : items) menu.add(item);
        bar.add(menu);
        return bar;
    }

    private static VerifiedMemberResolver resolver(final String version) {
        String host = internal(Host.class);
        String frame = internal(Frame.class);
        String window = internal(Window.class);
        String wrapper = internal(MenuBarWrapper.class);
        return TestVerifiedResolvers.create(
                version,
                "adapter.ui.top-menu",
                Set.of("cubism.ui.top-menu"),
                List.of(
                        StaticSelector.staticMethod(
                                "cubism.ui-top-menu.app-controller.instance",
                                host,
                                "instance",
                                "()L" + host + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.ui-top-menu.app-controller.main-frame",
                                host,
                                "mainFrame",
                                "()L" + frame + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.ui-top-menu.main-frame.window",
                                frame,
                                "window",
                                "()L" + window + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.ui-top-menu.window.menu-bar",
                                window,
                                "menuBar",
                                "()L" + wrapper + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.ui-top-menu.menu-bar.swing",
                                wrapper,
                                "swing",
                                "()Ljavax/swing/JMenuBar;",
                                StaticSelector.ACCESS_PUBLIC)),
                Host.class.getClassLoader());
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    public static final class Host {
        private static final Host INSTANCE = new Host();
        static Frame frame;

        public static Host instance() {
            return INSTANCE;
        }

        public Frame mainFrame() {
            return frame;
        }

        static void install(final JMenuBar bar) {
            frame = new Frame(new Window(new MenuBarWrapper(bar)));
        }
    }

    public record Frame(Window window) {}

    public record Window(MenuBarWrapper menuBar) {}

    public record MenuBarWrapper(JMenuBar swing) {}

    public static final class CollectedProbeHost {
        static CollectedProbeApp currentApp;
        static CollectedProbeResourceFile liveResource;
        static boolean verifyEdtResponsiveInSave;
        static final AtomicBoolean activeLookupOnEdt = new AtomicBoolean();
        static final AtomicBoolean writeXmlOnEdt = new AtomicBoolean();
        static final AtomicBoolean readXmlOnEdt = new AtomicBoolean(true);
        static final AtomicBoolean resourceManagerOnEdt = new AtomicBoolean(true);
        static final AtomicBoolean animationNameOnEdt = new AtomicBoolean();
        static final AtomicBoolean refListOnEdt = new AtomicBoolean(true);
        static final AtomicBoolean setSrcFileOnEdt = new AtomicBoolean(true);
        static final AtomicBoolean saveAnimationOnEdt = new AtomicBoolean(true);
        static final AtomicBoolean edtResponsiveDuringSave = new AtomicBoolean();
        static final AtomicReference<Thread> saveAnimationThread = new AtomicReference<>();
        static final AtomicReference<Path> stagedDirObserved = new AtomicReference<>();

        static void reset(
                final String name, final File can3File, final File srcFile, final boolean probeEdtResponsiveness) {
            verifyEdtResponsiveInSave = probeEdtResponsiveness;
            activeLookupOnEdt.set(false);
            writeXmlOnEdt.set(false);
            readXmlOnEdt.set(true);
            resourceManagerOnEdt.set(true);
            animationNameOnEdt.set(false);
            refListOnEdt.set(true);
            setSrcFileOnEdt.set(true);
            saveAnimationOnEdt.set(true);
            edtResponsiveDuringSave.set(false);
            saveAnimationThread.set(null);
            stagedDirObserved.set(null);
            liveResource = new CollectedProbeResourceFile(srcFile);
            CollectedProbeAnimation animation =
                    new CollectedProbeAnimation(name, can3File, List.of(new CollectedProbeResourceData(liveResource)));
            currentApp = new CollectedProbeApp(
                    new CollectedProbeSceneViewContext(new CollectedProbeSceneDocument(animation)));
        }

        static VerifiedMemberResolver fileResolver(final String version) {
            return TestVerifiedResolvers.create(
                    version,
                    "cubism.editor-file-commands",
                    Set.of("cubism.editor-file-commands.export-collected-animation"),
                    List.of(
                            StaticSelector.staticMethod(
                                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                                    internal(CollectedProbeApp.class),
                                    "getInstance",
                                    "()L" + internal(CollectedProbeApp.class) + ";",
                                    StaticSelector.ACCESS_PUBLIC),
                            StaticSelector.method(
                                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                                    internal(CollectedProbeApp.class),
                                    "getCurrentViewContext",
                                    "()Ljava/lang/Object;"),
                            StaticSelector.classSelector(
                                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_SCENE_VIEW,
                                    internal(CollectedProbeSceneViewContext.class)),
                            StaticSelector.method(
                                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_SCENE_DOC,
                                    internal(CollectedProbeSceneViewContext.class),
                                    "getDoc",
                                    "()L" + internal(CollectedProbeSceneDocument.class) + ";"),
                            StaticSelector.classSelector(
                                    VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                                    internal(CollectedProbeSceneDocument.class)),
                            StaticSelector.method(
                                    VerifiedEditorFileCommandOperations.SCENE_ANIMATION,
                                    internal(CollectedProbeSceneDocument.class),
                                    "getAnimation",
                                    "()L" + internal(CollectedProbeAnimation.class) + ";"),
                            StaticSelector.method(
                                    CollectedAnimationExporter.ANIMATION_RESOURCE_MANAGER,
                                    internal(CollectedProbeAnimation.class),
                                    "getResourceManager",
                                    "()L" + internal(CollectedProbeResourceManager.class) + ";"),
                            StaticSelector.method(
                                    CollectedAnimationExporter.ANIMATION_SAVE_ANIMATION,
                                    internal(CollectedProbeAnimation.class),
                                    "saveAnimation",
                                    "(Ljava/io/File;Z)Z"),
                            StaticSelector.method(
                                    CollectedAnimationExporter.ANIMATION_NAME,
                                    internal(CollectedProbeAnimation.class),
                                    "getName",
                                    "()Ljava/lang/String;"),
                            StaticSelector.method(
                                    CollectedAnimationExporter.ANIMATION_FILE,
                                    internal(CollectedProbeAnimation.class),
                                    "getFile",
                                    "()Ljava/io/File;"),
                            StaticSelector.method(
                                    CollectedAnimationExporter.RESOURCE_MANAGER_REF_LIST,
                                    internal(CollectedProbeResourceManager.class),
                                    "getRefList",
                                    "()Ljava/util/List;"),
                            StaticSelector.method(
                                    CollectedAnimationExporter.RESOURCE_DATA_REF,
                                    internal(CollectedProbeResourceData.class),
                                    "getResourceRef",
                                    "()L" + internal(CollectedProbeResourceFile.class) + ";"),
                            StaticSelector.classSelector(
                                    VerifiedEditorFileCommandOperations.RESOURCE_FILE_BASE,
                                    internal(CollectedProbeResourceFile.class)),
                            StaticSelector.method(
                                    CollectedAnimationExporter.RESOURCE_GET_SRC_FILE,
                                    internal(CollectedProbeResourceFile.class),
                                    "getSrcFile",
                                    "()Ljava/io/File;"),
                            StaticSelector.method(
                                    VerifiedEditorFileCommandOperations.RESOURCE_SET_SRC_FILE,
                                    internal(CollectedProbeResourceFile.class),
                                    "setSrcFile",
                                    "(Ljava/io/File;)V"),
                            StaticSelector.classSelector(
                                    CollectedAnimationExporter.RESOURCE_LINKED_GUIDE_IMAGES,
                                    internal(CollectedProbeGuideImages.class)),
                            StaticSelector.classSelector(
                                    CollectedAnimationExporter.RESOURCE_LINKED_MOC3,
                                    internal(CollectedProbeMoc3.class)),
                            StaticSelector.field(
                                    CollectedAnimationExporter.SERIALIZE_INSTANCE,
                                    internal(CollectedProbeSerializer.class),
                                    "INSTANCE",
                                    "L" + internal(CollectedProbeSerializer.class) + ";",
                                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                            StaticSelector.method(
                                    CollectedAnimationExporter.SERIALIZE_WRITE_XML,
                                    internal(CollectedProbeSerializer.class),
                                    "writeXml",
                                    "(Ljava/lang/Object;Ljava/util/Map;)Ljava/lang/Object;"),
                            StaticSelector.method(
                                    CollectedAnimationExporter.SERIALIZE_READ_XML,
                                    internal(CollectedProbeSerializer.class),
                                    "readXml",
                                    "(Ljava/lang/Object;Ljava/util/Map;)Ljava/lang/Object;"),
                            StaticSelector.constructor(
                                    AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_CREATE,
                                    internal(CollectedProbeFileResolver.class),
                                    "()V",
                                    StaticSelector.ACCESS_PUBLIC),
                            StaticSelector.field(
                                    AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_COMPANION,
                                    internal(CollectedProbeFileResolver.class),
                                    "COMPANION",
                                    "L" + internal(CollectedProbeFileResolverCompanion.class) + ";",
                                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                            StaticSelector.method(
                                    AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_KEY,
                                    internal(CollectedProbeFileResolverCompanion.class),
                                    "getKey",
                                    "()Ljava/lang/String;"),
                            StaticSelector.method(
                                    AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_SET_SAVED_FILE,
                                    internal(CollectedProbeFileResolver.class),
                                    "setSavedFile",
                                    "(Ljava/io/File;)V"),
                            StaticSelector.method(
                                    AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_SET_CURRENT_FILE,
                                    internal(CollectedProbeFileResolver.class),
                                    "setCurrentFile",
                                    "(Ljava/io/File;)V"),
                            StaticSelector.method(
                                    AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_SET_SKIP_ALL,
                                    internal(CollectedProbeFileResolver.class),
                                    "setSkipAll",
                                    "(Z)V"),
                            StaticSelector.method(
                                    AnimationDeserializeContextSupport.ANIMATION_FILE_RESOLVER_SET_INTERACTIVE,
                                    internal(CollectedProbeFileResolver.class),
                                    "setInteractive",
                                    "(Z)V"),
                            StaticSelector.method(
                                    AnimationDeserializeContextSupport.ANIMATION_SETUP,
                                    internal(CollectedProbeAnimation.class),
                                    "setup",
                                    "()V")),
                    CollectedProbeHost.class.getClassLoader());
        }
    }

    public static final class CollectedProbeApp {
        private final Object viewContext;

        CollectedProbeApp(final Object viewContext) {
            this.viewContext = viewContext;
        }

        public static CollectedProbeApp getInstance() {
            CollectedProbeHost.activeLookupOnEdt.set(SwingUtilities.isEventDispatchThread());
            return CollectedProbeHost.currentApp;
        }

        public Object getCurrentViewContext() {
            return viewContext;
        }
    }

    public static final class CollectedProbeSceneViewContext {
        private final CollectedProbeSceneDocument doc;

        CollectedProbeSceneViewContext(final CollectedProbeSceneDocument doc) {
            this.doc = doc;
        }

        public CollectedProbeSceneDocument getDoc() {
            return doc;
        }
    }

    public static final class CollectedProbeSceneDocument {
        private final CollectedProbeAnimation animation;

        CollectedProbeSceneDocument(final CollectedProbeAnimation animation) {
            this.animation = animation;
        }

        public CollectedProbeAnimation getAnimation() {
            return animation;
        }
    }

    public static final class CollectedProbeAnimation {
        private final String name;
        private final File file;
        private final CollectedProbeResourceManager resourceManager;

        CollectedProbeAnimation(final String name, final File file, final List<CollectedProbeResourceData> refs) {
            this.name = name;
            this.file = file;
            this.resourceManager = new CollectedProbeResourceManager(refs);
        }

        public String getName() {
            CollectedProbeHost.animationNameOnEdt.set(SwingUtilities.isEventDispatchThread());
            return name;
        }

        public File getFile() {
            return file;
        }

        public CollectedProbeResourceManager getResourceManager() {
            CollectedProbeHost.resourceManagerOnEdt.set(SwingUtilities.isEventDispatchThread());
            return resourceManager;
        }

        public void setup() {
            // No-op in probe fixture.
        }

        public boolean saveAnimation(final File target, final boolean updateHistory) {
            CollectedProbeHost.saveAnimationOnEdt.set(SwingUtilities.isEventDispatchThread());
            CollectedProbeHost.saveAnimationThread.set(Thread.currentThread());
            CollectedProbeHost.stagedDirObserved.set(target.toPath().getParent());
            if (CollectedProbeHost.verifyEdtResponsiveInSave) {
                try {
                    SwingUtilities.invokeAndWait(() -> CollectedProbeHost.edtResponsiveDuringSave.set(true));
                } catch (Exception e) {
                    throw new IllegalStateException("EDT was blocked during saveAnimation", e);
                }
            }
            try {
                Files.writeString(target.toPath(), "CAN3:" + name, StandardCharsets.UTF_8);
                return true;
            } catch (IOException e) {
                return false;
            }
        }

        CollectedProbeAnimation deepCopy() {
            List<CollectedProbeResourceData> copies = new ArrayList<>();
            for (CollectedProbeResourceData data : resourceManager.refs) {
                copies.add(new CollectedProbeResourceData(
                        new CollectedProbeResourceFile(data.getResourceRef().getSrcFile())));
            }
            return new CollectedProbeAnimation(name, file, copies);
        }
    }

    public static final class CollectedProbeResourceManager {
        private final List<CollectedProbeResourceData> refs;

        CollectedProbeResourceManager(final List<CollectedProbeResourceData> refs) {
            this.refs = refs;
        }

        public List<CollectedProbeResourceData> getRefList() {
            CollectedProbeHost.refListOnEdt.set(SwingUtilities.isEventDispatchThread());
            return refs;
        }
    }

    public static final class CollectedProbeResourceData {
        private final CollectedProbeResourceFile ref;

        CollectedProbeResourceData(final CollectedProbeResourceFile ref) {
            this.ref = ref;
        }

        public CollectedProbeResourceFile getResourceRef() {
            return ref;
        }
    }

    public static class CollectedProbeResourceFile {
        private File srcFile;

        CollectedProbeResourceFile(final File srcFile) {
            this.srcFile = srcFile;
        }

        public File getSrcFile() {
            return srcFile;
        }

        public void setSrcFile(final File srcFile) {
            CollectedProbeHost.setSrcFileOnEdt.set(SwingUtilities.isEventDispatchThread());
            this.srcFile = srcFile;
        }
    }

    public static final class CollectedProbeGuideImages extends CollectedProbeResourceFile {
        CollectedProbeGuideImages(final File srcFile) {
            super(srcFile);
        }
    }

    public static final class CollectedProbeMoc3 extends CollectedProbeResourceFile {
        CollectedProbeMoc3(final File srcFile) {
            super(srcFile);
        }
    }

    public static final class CollectedProbeSerializer {
        public static final CollectedProbeSerializer INSTANCE = new CollectedProbeSerializer();

        public Object writeXml(final Object target, final Map<Object, Object> options) {
            CollectedProbeHost.writeXmlOnEdt.set(SwingUtilities.isEventDispatchThread());
            return ((CollectedProbeAnimation) target).deepCopy();
        }

        public Object readXml(final Object xmlDoc, final Map<Object, Object> options) {
            CollectedProbeHost.readXmlOnEdt.set(SwingUtilities.isEventDispatchThread());
            if (options == null
                    || !(options.get(CollectedProbeFileResolverCompanion.KEY) instanceof CollectedProbeFileResolver)) {
                throw new RuntimeException("Illegal state :_");
            }
            return xmlDoc;
        }
    }

    public static final class CollectedProbeFileResolverCompanion {
        static final String KEY = "KEY_FILE_RESOLVER";

        public String getKey() {
            return KEY;
        }
    }

    public static final class CollectedProbeFileResolver {
        public static final CollectedProbeFileResolverCompanion COMPANION = new CollectedProbeFileResolverCompanion();
        boolean skipAll;
        boolean interactive = true;
        File savedFile;
        File currentFile;

        public CollectedProbeFileResolver() {}

        public void setSkipAll(final boolean skipAll) {
            this.skipAll = skipAll;
        }

        public void setInteractive(final boolean interactive) {
            this.interactive = interactive;
        }

        public void setSavedFile(final File savedFile) {
            this.savedFile = savedFile;
        }

        public void setCurrentFile(final File currentFile) {
            this.currentFile = currentFile;
        }
    }
}
