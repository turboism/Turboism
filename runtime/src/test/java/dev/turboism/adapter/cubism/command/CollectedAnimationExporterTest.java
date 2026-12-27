package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCollectedAnimationExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CollectedAnimationExporterTest {

    private static final String APP_INSTANCE_ALIAS = "test.app.instance";

    @TempDir
    Path tempDir;

    @Test
    void exportsDirectoryBundleWithGuideImagesAndMoc3SidecarsWithoutMutatingLiveAnimation() throws Exception {
        final Path workDir = tempDir.resolve("workspace");
        Files.createDirectories(workDir);

        final Path cmo3 = workDir.resolve("hero.cmo3");
        Files.writeString(cmo3, "CMO3-DATA", StandardCharsets.UTF_8);

        final Path audio = workDir.resolve("voice.wav");
        Files.writeString(audio, "WAV-DATA", StandardCharsets.UTF_8);

        final Path guideDir = workDir.resolve("guides");
        Files.createDirectories(guideDir.resolve("sub"));
        Files.writeString(guideDir.resolve("frame01.png"), "PNG-1", StandardCharsets.UTF_8);
        Files.writeString(guideDir.resolve("sub/frame02.png"), "PNG-2", StandardCharsets.UTF_8);

        final Path mocDir = workDir.resolve("character");
        Files.createDirectories(mocDir.resolve("textures"));
        Files.createDirectories(mocDir.resolve("expressions"));
        Files.createDirectories(mocDir.resolve("motions"));
        final Path moc3 = mocDir.resolve("char.moc3");
        Files.writeString(moc3, "MOC3-BYTES", StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("textures/tex_00.png"), "TEX-00", StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("char.physics3.json"), "{\"Version\":3}", StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("char.pose3.json"), "{\"Type\":\"Live2D Pose\"}", StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("char.cdi3.json"), "{\"Version\":3}", StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("char.userdata3.json"), "{\"Version\":3}", StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("char.motionsync3.json"), "{\"MotionSync\":true}", StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("char.ctc3.json"), "{\"TrackCursor\":true}", StandardCharsets.UTF_8);
        Files.writeString(
                mocDir.resolve("expressions/smile.exp3.json"),
                "{\"Type\":\"Live2D Expression\"}",
                StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("motions/idle.motion3.json"), "{\"Version\":3}", StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("char.model3.json"), """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "char.moc3",
                    "Textures": ["textures/tex_00.png"],
                    "Physics": "char.physics3.json",
                    "Pose": "char.pose3.json",
                    "DisplayInfo": "char.cdi3.json",
                    "UserData": "char.userdata3.json",
                    "MotionSync": "char.motionsync3.json",
                    "TrackCursorInfo": "char.ctc3.json",
                    "Expressions": [{"Name": "Smile", "File": "expressions/smile.exp3.json"}],
                    "Motions": {
                      "Idle": [{"File": "motions/idle.motion3.json"}]
                    }
                  }
                }
                """, StandardCharsets.UTF_8);

        final FakeResourceFile resModel = new FakeResourceFile(cmo3.toFile());
        final FakeResourceFile resAudio = new FakeResourceFile(audio.toFile());
        final FakeGuideImagesResource resGuide = new FakeGuideImagesResource(guideDir.toFile());
        final FakeMoc3Resource resMoc3 = new FakeMoc3Resource(moc3.toFile());

        final FakeAnimation liveAnimation = new FakeAnimation(
                "Intro",
                workDir.resolve("Intro.can3").toFile(),
                List.of(
                        new FakeResourceData(resModel),
                        new FakeResourceData(resAudio),
                        new FakeResourceData(resGuide),
                        new FakeResourceData(resMoc3)));
        FakeApp.current = new FakeApp(new FakeSceneViewContext(new FakeSceneDocument(liveAnimation)));

        final CollectedAnimationExporter exporter = new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);
        final Path outDir = tempDir.resolve("bundle-out");
        Files.createDirectories(outDir);
        final Path targetCan3 = outDir.resolve("IntroCollected.can3");

        final EditorCommandResult result = exporter.export(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                targetCan3,
                EditorOverwritePolicy.REPLACE_EXISTING,
                true,
                Optional.of(new EditorCollectedAnimationExportOptions(false, true, true))));

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertTrue(Files.exists(targetCan3));
        assertTrue(Files.exists(outDir.resolve("src/hero.cmo3")));
        assertTrue(Files.exists(outDir.resolve("src/voice.wav")));
        assertTrue(Files.exists(outDir.resolve("src/guides/frame01.png")));
        assertTrue(Files.exists(outDir.resolve("src/guides/sub/frame02.png")));
        assertTrue(Files.exists(outDir.resolve("src/char/char.moc3")));
        assertTrue(Files.exists(outDir.resolve("src/char/char.model3.json")));
        assertTrue(Files.exists(outDir.resolve("src/char/textures/tex_00.png")));
        assertTrue(Files.exists(outDir.resolve("src/char/char.physics3.json")));
        assertTrue(Files.exists(outDir.resolve("src/char/char.pose3.json")));
        assertTrue(Files.exists(outDir.resolve("src/char/char.cdi3.json")));
        assertTrue(Files.exists(outDir.resolve("src/char/char.userdata3.json")));
        assertEquals(
                "{\"MotionSync\":true}",
                Files.readString(outDir.resolve("src/char/char.motionsync3.json"), StandardCharsets.UTF_8));
        assertEquals(
                "{\"TrackCursor\":true}",
                Files.readString(outDir.resolve("src/char/char.ctc3.json"), StandardCharsets.UTF_8));
        assertTrue(Files.exists(outDir.resolve("src/char/expressions/smile.exp3.json")));
        assertTrue(Files.exists(outDir.resolve("src/char/motions/idle.motion3.json")));

        // Verify live animation resource paths were NEVER mutated!
        assertEquals(cmo3.toFile(), resModel.getSrcFile());
        assertEquals(audio.toFile(), resAudio.getSrcFile());
        assertEquals(guideDir.toFile(), resGuide.getSrcFile());
        assertEquals(moc3.toFile(), resMoc3.getSrcFile());
    }

    @Test
    void exportsDeterministicByteIdenticalZipArchivesAndEnforcesOverwritePolicy() throws Exception {
        final Path workDir = tempDir.resolve("zip-src");
        Files.createDirectories(workDir);
        final Path cmo3 = workDir.resolve("model.cmo3");
        Files.writeString(cmo3, "MODEL-BYTES", StandardCharsets.UTF_8);

        final FakeAnimation liveAnimation = new FakeAnimation(
                "Deterministic",
                workDir.resolve("Deterministic.can3").toFile(),
                List.of(new FakeResourceData(new FakeResourceFile(cmo3.toFile()))));
        FakeApp.current = new FakeApp(new FakeSceneViewContext(new FakeSceneDocument(liveAnimation)));

        final CollectedAnimationExporter exporter = new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);
        final Path zip1 = tempDir.resolve("out1.zip");
        final Path zip2 = tempDir.resolve("out2.zip");

        final EditorCommandResult r1 = exporter.export(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                zip1,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));
        assertEquals(EditorCommandResult.Status.EXECUTED, r1.status());

        // REJECT_EXISTING must reject overwriting zip1
        final EditorCommandResult rReject = exporter.export(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                zip1,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));
        assertEquals(EditorCommandResult.Status.REJECTED, rReject.status());

        final EditorCommandResult r2 = exporter.export(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                zip2,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));
        assertEquals(EditorCommandResult.Status.EXECUTED, r2.status());

        final byte[] bytes1 = Files.readAllBytes(zip1);
        final byte[] bytes2 = Files.readAllBytes(zip2);
        assertArrayEquals(bytes1, bytes2, "Deterministic ZIP archives must be byte-for-byte identical");

        final Map<String, byte[]> entries = unzip(bytes1);
        assertTrue(entries.containsKey("Deterministic.can3"));
        assertTrue(entries.containsKey("src/model.cmo3"));
    }

    @Test
    void rejectsPathTraversalInModel3JsonSidecar() throws Exception {
        final Path workDir = tempDir.resolve("traversal");
        Files.createDirectories(workDir);
        final Path secret = tempDir.resolve("secret.png");
        Files.writeString(secret, "SECRET", StandardCharsets.UTF_8);

        final Path moc3 = workDir.resolve("bad.moc3");
        Files.writeString(moc3, "MOC3", StandardCharsets.UTF_8);
        Files.writeString(workDir.resolve("bad.model3.json"), """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "bad.moc3",
                    "Textures": ["../secret.png"]
                  }
                }
                """, StandardCharsets.UTF_8);

        final FakeAnimation liveAnimation = new FakeAnimation(
                "Bad",
                workDir.resolve("Bad.can3").toFile(),
                List.of(new FakeResourceData(new FakeMoc3Resource(moc3.toFile()))));
        FakeApp.current = new FakeApp(new FakeSceneViewContext(new FakeSceneDocument(liveAnimation)));

        final CollectedAnimationExporter exporter = new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);
        final Path zipOut = tempDir.resolve("bad.zip");
        final EditorCommandResult result = exporter.export(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                zipOut,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));

        assertEquals(EditorCommandResult.Status.REJECTED, result.status());
        assertFalse(Files.exists(zipOut));
    }

    @Test
    void exportsZipArchiveWithSubdirectoryMotionSyncAndTrackCursorInfoSidecars() throws Exception {
        final Path workDir = tempDir.resolve("zip-sidecars");
        final Path mocDir = workDir.resolve("character");
        Files.createDirectories(mocDir.resolve("sync"));
        Files.createDirectories(mocDir.resolve("cursor"));

        final Path moc3 = mocDir.resolve("char.moc3");
        Files.writeString(moc3, "MOC3-BYTES", StandardCharsets.UTF_8);
        Files.writeString(
                mocDir.resolve("sync/char.motionsync3.json"), "{\"MotionSync\":true}", StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("cursor/char.ctc3.json"), "{\"TrackCursor\":true}", StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("char.model3.json"), """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "char.moc3",
                    "MotionSync": "sync/char.motionsync3.json",
                    "TrackCursorInfo": "cursor/char.ctc3.json"
                  }
                }
                """, StandardCharsets.UTF_8);

        final FakeAnimation liveAnimation = new FakeAnimation(
                "ZipSidecars",
                workDir.resolve("ZipSidecars.can3").toFile(),
                List.of(new FakeResourceData(new FakeMoc3Resource(moc3.toFile()))));
        FakeApp.current = new FakeApp(new FakeSceneViewContext(new FakeSceneDocument(liveAnimation)));

        final CollectedAnimationExporter exporter = new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);
        final Path zipOut = tempDir.resolve("sidecars.zip");
        final EditorCommandResult result = exporter.export(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                zipOut,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        final Map<String, byte[]> entries = unzip(Files.readAllBytes(zipOut));
        assertTrue(entries.containsKey("src/char/char.moc3"));
        assertTrue(entries.containsKey("src/char/char.model3.json"));
        assertEquals(
                "{\"MotionSync\":true}",
                new String(entries.get("src/char/sync/char.motionsync3.json"), StandardCharsets.UTF_8));
        assertEquals(
                "{\"TrackCursor\":true}",
                new String(entries.get("src/char/cursor/char.ctc3.json"), StandardCharsets.UTF_8));
    }

    @Test
    void silentlySkipsMissingMotionSyncAndTrackCursorInfoSidecarFiles() throws Exception {
        final Path workDir = tempDir.resolve("missing-sidecars");
        final Path mocDir = workDir.resolve("character");
        Files.createDirectories(mocDir);

        final Path moc3 = mocDir.resolve("char.moc3");
        Files.writeString(moc3, "MOC3-BYTES", StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("char.model3.json"), """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "char.moc3",
                    "MotionSync": "missing.motionsync3.json",
                    "TrackCursorInfo": "missing.ctc3.json"
                  }
                }
                """, StandardCharsets.UTF_8);

        final FakeAnimation liveAnimation = new FakeAnimation(
                "MissingSidecars",
                workDir.resolve("MissingSidecars.can3").toFile(),
                List.of(new FakeResourceData(new FakeMoc3Resource(moc3.toFile()))));
        FakeApp.current = new FakeApp(new FakeSceneViewContext(new FakeSceneDocument(liveAnimation)));

        final CollectedAnimationExporter exporter = new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);
        final Path zipOut = tempDir.resolve("missing-sidecars.zip");
        final EditorCommandResult result = exporter.export(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                zipOut,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        final Map<String, byte[]> entries = unzip(Files.readAllBytes(zipOut));
        assertTrue(entries.containsKey("src/char/char.moc3"));
        assertTrue(entries.containsKey("src/char/char.model3.json"));
        assertFalse(entries.containsKey("src/char/missing.motionsync3.json"));
        assertFalse(entries.containsKey("src/char/missing.ctc3.json"));
    }

    @Test
    void rejectsPathTraversalInMotionSyncAndTrackCursorInfoSidecars() throws Exception {
        for (String field : List.of("MotionSync", "TrackCursorInfo")) {
            final Path workDir = tempDir.resolve("traversal-" + field);
            Files.createDirectories(workDir);
            final Path secret = tempDir.resolve("secret-" + field + ".json");
            Files.writeString(secret, "SECRET", StandardCharsets.UTF_8);

            final Path moc3 = workDir.resolve("bad.moc3");
            Files.writeString(moc3, "MOC3", StandardCharsets.UTF_8);
            Files.writeString(workDir.resolve("bad.model3.json"), """
                    {
                      "Version": 3,
                      "FileReferences": {
                        "Moc": "bad.moc3",
                        "%s": "../secret-%s.json"
                      }
                    }
                    """.formatted(field, field), StandardCharsets.UTF_8);

            final FakeAnimation liveAnimation = new FakeAnimation(
                    "Bad-" + field,
                    workDir.resolve("Bad.can3").toFile(),
                    List.of(new FakeResourceData(new FakeMoc3Resource(moc3.toFile()))));
            FakeApp.current = new FakeApp(new FakeSceneViewContext(new FakeSceneDocument(liveAnimation)));

            final CollectedAnimationExporter exporter =
                    new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);
            final Path zipOut = tempDir.resolve("bad-" + field + ".zip");
            final EditorCommandResult result = exporter.export(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                    zipOut,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    false,
                    Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));

            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    result.status(),
                    "Expected REJECTED for path traversal in " + field);
            assertFalse(Files.exists(zipOut));
        }
    }

    @Test
    void rejectsSymlinkedMotionSyncAndTrackCursorInfoSidecarFiles() throws Exception {
        for (String field : List.of("MotionSync", "TrackCursorInfo")) {
            final Path workDir = tempDir.resolve("symlink-file-" + field);
            Files.createDirectories(workDir);
            final Path secret = tempDir.resolve("outside-secret-" + field + ".json");
            Files.writeString(secret, "SECRET", StandardCharsets.UTF_8);

            final Path moc3 = workDir.resolve("bad.moc3");
            Files.writeString(moc3, "MOC3", StandardCharsets.UTF_8);
            final String linkedName = "linked-" + field + ".json";
            createSymbolicLinkOrSkip(workDir.resolve(linkedName), secret);
            Files.writeString(
                    workDir.resolve("bad.model3.json"), """
                    {
                      "Version": 3,
                      "FileReferences": {
                        "Moc": "bad.moc3",
                        "%s": "%s"
                      }
                    }
                    """.formatted(field, linkedName), StandardCharsets.UTF_8);

            final FakeAnimation liveAnimation = new FakeAnimation(
                    "SymlinkFile-" + field,
                    workDir.resolve("Bad.can3").toFile(),
                    List.of(new FakeResourceData(new FakeMoc3Resource(moc3.toFile()))));
            FakeApp.current = new FakeApp(new FakeSceneViewContext(new FakeSceneDocument(liveAnimation)));

            final CollectedAnimationExporter exporter =
                    new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);
            final Path zipOut = tempDir.resolve("symlink-file-" + field + ".zip");
            final EditorCommandResult result = exporter.export(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                    zipOut,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    false,
                    Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));

            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    result.status(),
                    "Expected REJECTED for symlinked sidecar file in " + field);
            assertFalse(Files.exists(zipOut));
        }
    }

    @Test
    void rejectsSymlinkedSubdirectoryInMotionSyncAndTrackCursorInfoSidecars() throws Exception {
        for (String field : List.of("MotionSync", "TrackCursorInfo")) {
            final Path workDir = tempDir.resolve("symlink-dir-" + field);
            Files.createDirectories(workDir);
            final Path outsideDir = tempDir.resolve("outside-dir-" + field);
            Files.createDirectories(outsideDir);
            Files.writeString(outsideDir.resolve("secret.json"), "SECRET", StandardCharsets.UTF_8);

            final Path moc3 = workDir.resolve("bad.moc3");
            Files.writeString(moc3, "MOC3", StandardCharsets.UTF_8);
            createSymbolicLinkOrSkip(workDir.resolve("linked-sub"), outsideDir);
            Files.writeString(workDir.resolve("bad.model3.json"), """
                    {
                      "Version": 3,
                      "FileReferences": {
                        "Moc": "bad.moc3",
                        "%s": "linked-sub/secret.json"
                      }
                    }
                    """.formatted(field), StandardCharsets.UTF_8);

            final FakeAnimation liveAnimation = new FakeAnimation(
                    "SymlinkDir-" + field,
                    workDir.resolve("Bad.can3").toFile(),
                    List.of(new FakeResourceData(new FakeMoc3Resource(moc3.toFile()))));
            FakeApp.current = new FakeApp(new FakeSceneViewContext(new FakeSceneDocument(liveAnimation)));

            final CollectedAnimationExporter exporter =
                    new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);
            final Path bundleOut = tempDir.resolve("symlink-dir-bundle-" + field);
            Files.createDirectories(bundleOut);
            final Path targetCan3 = bundleOut.resolve("Bad.can3");
            final EditorCommandResult result = exporter.export(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                    targetCan3,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    true,
                    Optional.of(new EditorCollectedAnimationExportOptions(false, true, true))));

            assertEquals(
                    EditorCommandResult.Status.REJECTED,
                    result.status(),
                    "Expected REJECTED for symlinked subdirectory in " + field);
            assertFalse(Files.exists(targetCan3));
            assertFalse(Files.exists(bundleOut.resolve("src")));
        }
    }

    @Test
    void handlesMissingResourceAccordingToFailOnMissingResourcesOption() throws Exception {
        final Path missingFile = tempDir.resolve("does-not-exist.wav");
        final FakeAnimation liveAnimation = new FakeAnimation(
                "Missing",
                tempDir.resolve("Missing.can3").toFile(),
                List.of(new FakeResourceData(new FakeResourceFile(missingFile.toFile()))));
        FakeApp.current = new FakeApp(new FakeSceneViewContext(new FakeSceneDocument(liveAnimation)));

        final CollectedAnimationExporter exporter = new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);
        final Path failZip = tempDir.resolve("fail.zip");
        final EditorCommandResult failed = exporter.export(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                failZip,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));
        assertEquals(EditorCommandResult.Status.FAILED, failed.status());
        assertFalse(Files.exists(failZip));

        final Path skipZip = tempDir.resolve("skip.zip");
        final EditorCommandResult skipped = exporter.export(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                skipZip,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, false))));
        assertEquals(EditorCommandResult.Status.EXECUTED, skipped.status());
        assertTrue(Files.exists(skipZip));
    }

    @Test
    void twoPhasePrepareOnEdtAndExecuteOffEdtMatchSingleStepZipAndDirectoryBundle() throws Exception {
        final Path workDir = tempDir.resolve("two-phase-src");
        Files.createDirectories(workDir);
        final Path cmo3 = workDir.resolve("hero.cmo3");
        Files.writeString(cmo3, "CMO3-TWO-PHASE", StandardCharsets.UTF_8);
        final Path wav = workDir.resolve("bgm.wav");
        Files.writeString(wav, "WAV-TWO-PHASE", StandardCharsets.UTF_8);

        final FakeResourceFile resModel = new FakeResourceFile(cmo3.toFile());
        final FakeResourceFile resAudio = new FakeResourceFile(wav.toFile());
        final FakeAnimation liveAnimation = new FakeAnimation(
                "TwoPhase",
                workDir.resolve("TwoPhase.can3").toFile(),
                List.of(new FakeResourceData(resModel), new FakeResourceData(resAudio)));
        FakeApp.current = new FakeApp(new FakeSceneViewContext(new FakeSceneDocument(liveAnimation)));

        final CollectedAnimationExporter exporter = new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);

        // 1. ZIP archive: compare two-phase vs single-step byte-for-byte
        final Path singleZip = tempDir.resolve("single.zip");
        final Path twoPhaseZip = tempDir.resolve("two-phase.zip");
        final EditorCommandResult singleZipResult = exporter.export(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                singleZip,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));
        assertEquals(EditorCommandResult.Status.EXECUTED, singleZipResult.status());

        final ResolvedEditorFileCommand twoPhaseZipCmd = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                twoPhaseZip,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true)));
        final CollectedAnimationExporter.CollectedAnimationStaging zipStaging = exporter.prepareOnEdt(twoPhaseZipCmd);
        assertNull(zipStaging.immediateResult());
        assertNotNull(zipStaging.clonedAnimation());
        assertNotSame(liveAnimation, zipStaging.clonedAnimation());
        assertFalse(Files.exists(twoPhaseZip), "prepareOnEdt must not write output files");

        final EditorCommandResult twoPhaseZipResult = exporter.executeOffEdt(twoPhaseZipCmd, zipStaging);
        assertEquals(EditorCommandResult.Status.EXECUTED, twoPhaseZipResult.status());
        assertArrayEquals(
                Files.readAllBytes(singleZip),
                Files.readAllBytes(twoPhaseZip),
                "Two-phase ZIP output must be byte-for-byte identical to single-step export");

        // 2. Directory bundle: compare two-phase vs single-step
        final Path singleBundleDir = tempDir.resolve("single-bundle");
        final Path twoPhaseBundleDir = tempDir.resolve("two-phase-bundle");
        Files.createDirectories(singleBundleDir);
        Files.createDirectories(twoPhaseBundleDir);

        final EditorCommandResult singleBundleResult = exporter.export(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                singleBundleDir.resolve("TwoPhase.can3"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                true,
                Optional.of(new EditorCollectedAnimationExportOptions(false, true, true))));
        assertEquals(EditorCommandResult.Status.EXECUTED, singleBundleResult.status());

        final ResolvedEditorFileCommand twoPhaseBundleCmd = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                twoPhaseBundleDir.resolve("TwoPhase.can3"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                true,
                Optional.of(new EditorCollectedAnimationExportOptions(false, true, true)));
        final CollectedAnimationExporter.CollectedAnimationStaging bundleStaging =
                exporter.prepareOnEdt(twoPhaseBundleCmd);
        assertNull(bundleStaging.immediateResult());
        assertFalse(
                Files.exists(twoPhaseBundleDir.resolve("TwoPhase.can3")),
                "prepareOnEdt must not write .can3 into bundle directory");
        assertFalse(
                Files.exists(twoPhaseBundleDir.resolve("src")),
                "prepareOnEdt must not create src/ directory in bundle directory");

        final EditorCommandResult twoPhaseBundleResult = exporter.executeOffEdt(twoPhaseBundleCmd, bundleStaging);
        assertEquals(EditorCommandResult.Status.EXECUTED, twoPhaseBundleResult.status());
        assertArrayEquals(
                Files.readAllBytes(singleBundleDir.resolve("TwoPhase.can3")),
                Files.readAllBytes(twoPhaseBundleDir.resolve("TwoPhase.can3")));
        assertArrayEquals(
                Files.readAllBytes(singleBundleDir.resolve("src/hero.cmo3")),
                Files.readAllBytes(twoPhaseBundleDir.resolve("src/hero.cmo3")));
        assertArrayEquals(
                Files.readAllBytes(singleBundleDir.resolve("src/bgm.wav")),
                Files.readAllBytes(twoPhaseBundleDir.resolve("src/bgm.wav")));
        assertEquals(cmo3.toFile(), resModel.getSrcFile());
        assertEquals(wav.toFile(), resAudio.getSrcFile());
    }

    @Test
    void executeOffEdtRejectsTargetCreatedAfterPrepareOnEdtWhenRejectExisting() throws Exception {
        final Path workDir = tempDir.resolve("reject-race-src");
        Files.createDirectories(workDir);
        final Path cmo3 = workDir.resolve("model.cmo3");
        Files.writeString(cmo3, "MODEL", StandardCharsets.UTF_8);

        final FakeAnimation liveAnimation = new FakeAnimation(
                "RaceCheck",
                workDir.resolve("RaceCheck.can3").toFile(),
                List.of(new FakeResourceData(new FakeResourceFile(cmo3.toFile()))));
        FakeApp.current = new FakeApp(new FakeSceneViewContext(new FakeSceneDocument(liveAnimation)));

        final CollectedAnimationExporter exporter = new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);
        final Path targetZip = tempDir.resolve("race.zip");
        final ResolvedEditorFileCommand cmd = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                targetZip,
                EditorOverwritePolicy.REJECT_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true)));

        final CollectedAnimationExporter.CollectedAnimationStaging staging = exporter.prepareOnEdt(cmd);
        assertNull(staging.immediateResult());

        // Target appears between the EDT snapshot phase and the off-EDT packaging phase.
        Files.writeString(targetZip, "EXISTING-SENTINEL", StandardCharsets.UTF_8);

        final EditorCommandResult result = exporter.executeOffEdt(cmd, staging);
        assertEquals(EditorCommandResult.Status.REJECTED, result.status());
        assertEquals("EXISTING-SENTINEL", Files.readString(targetZip, StandardCharsets.UTF_8));
    }

    @Test
    void returnsInvalidStateWhenViewContextIsNonSceneOrRawSceneDocument() {
        final FakeAnimation liveAnimation =
                new FakeAnimation("DirectDoc", tempDir.resolve("direct.can3").toFile(), List.of());
        final CollectedAnimationExporter exporter = new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);
        final ResolvedEditorFileCommand command = new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                tempDir.resolve("out.zip"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true)));

        FakeApp.current = new FakeApp(new Object());
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                exporter.export(command).status());

        FakeApp.current = new FakeApp(new FakeSceneDocument(liveAnimation));
        assertEquals(
                EditorCommandResult.Status.INVALID_STATE,
                exporter.export(command).status());
    }

    private static void createSymbolicLinkOrSkip(final Path link, final Path target) {
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
            Assumptions.assumeTrue(false, "symbolic links are not creatable on this platform");
        }
    }

    private static Map<String, byte[]> unzip(final byte[] zipBytes) throws IOException {
        final Map<String, byte[]> out = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new java.io.ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                out.put(entry.getName(), in.readAllBytes());
            }
        }
        return out;
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static String desc(final Class<?> type) {
        return "L" + internal(type) + ";";
    }

    private static VerifiedMemberResolver buildResolver() {
        final List<StaticSelector> selectors = List.of(
                StaticSelector.staticMethod(
                        APP_INSTANCE_ALIAS,
                        internal(FakeApp.class),
                        "getInstance",
                        "()" + desc(FakeApp.class),
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                        internal(FakeApp.class),
                        "getCurrentViewContext",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_SCENE_VIEW,
                        internal(FakeSceneViewContext.class)),
                StaticSelector.method(
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_SCENE_DOC,
                        internal(FakeSceneViewContext.class),
                        "getDoc",
                        "()" + desc(FakeSceneDocument.class)),
                StaticSelector.classSelector(
                        VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                        internal(FakeSceneDocument.class)),
                StaticSelector.method(
                        VerifiedEditorFileCommandOperations.SCENE_ANIMATION,
                        internal(FakeSceneDocument.class),
                        "getAnimation",
                        "()" + desc(FakeAnimation.class)),
                StaticSelector.method(
                        CollectedAnimationExporter.ANIMATION_RESOURCE_MANAGER,
                        internal(FakeAnimation.class),
                        "getResourceManager",
                        "()" + desc(FakeResourceManager.class)),
                StaticSelector.method(
                        CollectedAnimationExporter.ANIMATION_SAVE_ANIMATION,
                        internal(FakeAnimation.class),
                        "saveAnimation",
                        "(Ljava/io/File;Z)Z"),
                StaticSelector.method(
                        CollectedAnimationExporter.ANIMATION_NAME,
                        internal(FakeAnimation.class),
                        "getName",
                        "()Ljava/lang/String;"),
                StaticSelector.method(
                        CollectedAnimationExporter.ANIMATION_FILE,
                        internal(FakeAnimation.class),
                        "getFile",
                        "()Ljava/io/File;"),
                StaticSelector.method(
                        CollectedAnimationExporter.RESOURCE_MANAGER_REF_LIST,
                        internal(FakeResourceManager.class),
                        "getRefList",
                        "()Ljava/util/List;"),
                StaticSelector.method(
                        CollectedAnimationExporter.RESOURCE_DATA_REF,
                        internal(FakeResourceData.class),
                        "getResourceRef",
                        "()" + desc(FakeResourceFile.class)),
                StaticSelector.classSelector(
                        VerifiedEditorFileCommandOperations.RESOURCE_FILE_BASE, internal(FakeResourceFile.class)),
                StaticSelector.method(
                        CollectedAnimationExporter.RESOURCE_GET_SRC_FILE,
                        internal(FakeResourceFile.class),
                        "getSrcFile",
                        "()Ljava/io/File;"),
                StaticSelector.method(
                        VerifiedEditorFileCommandOperations.RESOURCE_SET_SRC_FILE,
                        internal(FakeResourceFile.class),
                        "setSrcFile",
                        "(Ljava/io/File;)V"),
                StaticSelector.classSelector(
                        CollectedAnimationExporter.RESOURCE_LINKED_GUIDE_IMAGES,
                        internal(FakeGuideImagesResource.class)),
                StaticSelector.classSelector(
                        CollectedAnimationExporter.RESOURCE_LINKED_MOC3, internal(FakeMoc3Resource.class)),
                StaticSelector.field(
                        CollectedAnimationExporter.SERIALIZE_INSTANCE,
                        internal(FakeSerializer.class),
                        "INSTANCE",
                        desc(FakeSerializer.class),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                StaticSelector.method(
                        CollectedAnimationExporter.SERIALIZE_WRITE_XML,
                        internal(FakeSerializer.class),
                        "writeXml",
                        "(Ljava/lang/Object;Ljava/util/Map;)Ljava/lang/Object;"),
                StaticSelector.method(
                        CollectedAnimationExporter.SERIALIZE_READ_XML,
                        internal(FakeSerializer.class),
                        "readXml",
                        "(Ljava/lang/Object;Ljava/util/Map;)Ljava/lang/Object;"));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "cubism.editor-file-commands",
                java.util.Set.of("cubism.editor-file-commands.export-collected-animation"),
                selectors,
                CollectedAnimationExporterTest.class.getClassLoader());
    }

    public static final class FakeApp {
        static FakeApp current;
        private final Object viewContext;

        FakeApp(final Object viewContext) {
            this.viewContext = viewContext;
        }

        public static FakeApp getInstance() {
            return current;
        }

        public Object getCurrentViewContext() {
            return viewContext;
        }
    }

    public static final class FakeSceneViewContext {
        private final FakeSceneDocument doc;

        FakeSceneViewContext(final FakeSceneDocument doc) {
            this.doc = doc;
        }

        public FakeSceneDocument getDoc() {
            return doc;
        }
    }

    public static final class FakeSceneDocument {
        private final FakeAnimation animation;

        FakeSceneDocument(final FakeAnimation animation) {
            this.animation = animation;
        }

        public FakeAnimation getAnimation() {
            return animation;
        }
    }

    public static final class FakeAnimation {
        private final String name;
        private final File file;
        private final FakeResourceManager resourceManager;

        FakeAnimation(final String name, final File file, final List<FakeResourceData> refs) {
            this.name = name;
            this.file = file;
            this.resourceManager = new FakeResourceManager(refs);
        }

        public String getName() {
            return name;
        }

        public File getFile() {
            return file;
        }

        public FakeResourceManager getResourceManager() {
            return resourceManager;
        }

        public boolean saveAnimation(final File target, final boolean updateHistory) {
            try {
                final StringBuilder sb = new StringBuilder("CAN3:").append(name).append('\n');
                for (FakeResourceData data : resourceManager.getRefList()) {
                    sb.append(data.getResourceRef().getSrcFile().getName()).append('\n');
                }
                Files.writeString(target.toPath(), sb.toString(), StandardCharsets.UTF_8);
                return true;
            } catch (IOException e) {
                return false;
            }
        }

        FakeAnimation deepCopy() {
            final List<FakeResourceData> copies = new ArrayList<>();
            for (FakeResourceData data : resourceManager.getRefList()) {
                copies.add(new FakeResourceData(data.getResourceRef().copy()));
            }
            return new FakeAnimation(name, file, copies);
        }
    }

    public static final class FakeResourceManager {
        private final List<FakeResourceData> refs;

        FakeResourceManager(final List<FakeResourceData> refs) {
            this.refs = refs;
        }

        public List<FakeResourceData> getRefList() {
            return refs;
        }
    }

    public static final class FakeResourceData {
        private final FakeResourceFile ref;

        FakeResourceData(final FakeResourceFile ref) {
            this.ref = ref;
        }

        public FakeResourceFile getResourceRef() {
            return ref;
        }
    }

    public static class FakeResourceFile {
        private File srcFile;

        FakeResourceFile(final File srcFile) {
            this.srcFile = srcFile;
        }

        public File getSrcFile() {
            return srcFile;
        }

        public void setSrcFile(final File srcFile) {
            this.srcFile = srcFile;
        }

        FakeResourceFile copy() {
            return new FakeResourceFile(srcFile);
        }
    }

    public static final class FakeGuideImagesResource extends FakeResourceFile {
        FakeGuideImagesResource(final File srcFile) {
            super(srcFile);
        }

        @Override
        FakeResourceFile copy() {
            return new FakeGuideImagesResource(getSrcFile());
        }
    }

    public static final class FakeMoc3Resource extends FakeResourceFile {
        FakeMoc3Resource(final File srcFile) {
            super(srcFile);
        }

        @Override
        FakeResourceFile copy() {
            return new FakeMoc3Resource(getSrcFile());
        }
    }

    public static final class FakeSerializer {
        public static final FakeSerializer INSTANCE = new FakeSerializer();

        public Object writeXml(final Object target, final Map<Object, Object> options) {
            return ((FakeAnimation) target).deepCopy();
        }

        public Object readXml(final Object xmlDoc, final Map<Object, Object> options) {
            return xmlDoc;
        }
    }
}
