package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCollectedAnimationExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.ui.host.EdtDispatch;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CollectedAnimationExporterTest {

    private static final String APP_INSTANCE_ALIAS = "test.app.instance";

    @TempDir
    Path tempDir;

    @AfterEach
    void resetFakes() {
        FakeApp.reset();
        FakeSerializer.reset();
        FakeAnimation.reset();
        FakeResourceManager.reset();
        FakeResourceFile.reset();
    }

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
        FakeApp.current = new FakeApp(new FakeSceneDocument(new FakeSceneContent(liveAnimation)));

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
        FakeApp.current = new FakeApp(new FakeSceneDocument(new FakeSceneContent(liveAnimation)));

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
        FakeApp.current = new FakeApp(new FakeSceneDocument(new FakeSceneContent(liveAnimation)));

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
    void handlesMissingResourceAccordingToFailOnMissingResourcesOption() throws Exception {
        final Path missingFile = tempDir.resolve("does-not-exist.wav");
        final FakeAnimation liveAnimation = new FakeAnimation(
                "Missing",
                tempDir.resolve("Missing.can3").toFile(),
                List.of(new FakeResourceData(new FakeResourceFile(missingFile.toFile()))));
        FakeApp.current = new FakeApp(new FakeSceneDocument(new FakeSceneContent(liveAnimation)));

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
    void verifiedEditorCommandAdapterBracketsSnapshotAndSaveOnEdtAndRunsIoOffEdt() throws Exception {
        final Path workDir = tempDir.resolve("thread-boundary");
        Files.createDirectories(workDir);
        final Path cmo3 = workDir.resolve("model.cmo3");
        Files.writeString(cmo3, "MODEL-DATA", StandardCharsets.UTF_8);

        final AtomicBoolean edtResponsiveDuringCopy = new AtomicBoolean(false);
        FakeResourceFile.onGetSrcFile = () -> {
            final CountDownLatch probe = new CountDownLatch(1);
            SwingUtilities.invokeLater(probe::countDown);
            try {
                edtResponsiveDuringCopy.set(probe.await(2, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        };

        final FakeAnimation liveAnimation = new FakeAnimation(
                "Threaded",
                workDir.resolve("Threaded.can3").toFile(),
                List.of(new FakeResourceData(new FakeResourceFile(cmo3.toFile()))));
        FakeApp.current = new FakeApp(new FakeSceneDocument(new FakeSceneContent(liveAnimation)));

        final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(
                null, null, buildResolver(VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE));

        final Map<String, long[]> baseline = EdtDispatch.labelSnapshot();
        final Path zipOut = tempDir.resolve("threaded.zip");
        final EditorCommandResult zipResult = adapter.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                zipOut,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));

        assertEquals(EditorCommandResult.Status.EXECUTED, zipResult.status());
        assertTrue(Files.isRegularFile(zipOut));
        assertEquals(Boolean.TRUE, FakeApp.lastGetInstanceOnEdt.get(), "activeAnimation must run on EDT");
        assertEquals(Boolean.TRUE, FakeSerializer.lastWriteXmlOnEdt.get(), "clone writeXml must run on EDT");
        assertEquals(Boolean.TRUE, FakeSerializer.lastReadXmlOnEdt.get(), "clone readXml must run on EDT");
        assertEquals(
                Boolean.TRUE, FakeAnimation.lastGetResourceManagerOnEdt.get(), "getResourceManager must run on EDT");
        assertEquals(Boolean.TRUE, FakeAnimation.lastSaveAnimationOnEdt.get(), "saveAnimation must run on EDT");
        assertEquals(Boolean.FALSE, FakeResourceManager.lastGetRefListOnEdt.get(), "getRefList must run off EDT");
        assertEquals(Boolean.FALSE, FakeResourceFile.lastGetSrcFileOnEdt.get(), "getSrcFile must run off EDT");
        assertEquals(Boolean.FALSE, FakeResourceFile.lastSetSrcFileOnEdt.get(), "setSrcFile must run off EDT");
        assertTrue(edtResponsiveDuringCopy.get(), "Swing EDT must remain responsive during off-EDT resource copy");
        assertEquals(
                1L,
                dispatchedCallsSince(baseline, CollectedAnimationExporter.SNAPSHOT_EDT_LABEL),
                "snapshot phase must be a dedicated EDT round-trip");
        assertEquals(
                1L,
                dispatchedCallsSince(baseline, CollectedAnimationExporter.SAVE_EDT_LABEL),
                "save phase must be a dedicated EDT round-trip");

        // Also verify directory bundle mode through the adapter.
        edtResponsiveDuringCopy.set(false);
        final Map<String, long[]> dirBaseline = EdtDispatch.labelSnapshot();
        final Path dirOut = tempDir.resolve("threaded-dir");
        Files.createDirectories(dirOut);
        final EditorCommandResult dirResult = adapter.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                dirOut.resolve("ThreadedDir.can3"),
                EditorOverwritePolicy.REPLACE_EXISTING,
                true,
                Optional.of(new EditorCollectedAnimationExportOptions(false, true, true))));

        assertEquals(EditorCommandResult.Status.EXECUTED, dirResult.status());
        assertTrue(Files.isRegularFile(dirOut.resolve("ThreadedDir.can3")));
        assertTrue(Files.isRegularFile(dirOut.resolve("src/model.cmo3")));
        assertTrue(edtResponsiveDuringCopy.get(), "Swing EDT must remain responsive during directory bundle export");
        assertEquals(1L, dispatchedCallsSince(dirBaseline, CollectedAnimationExporter.SNAPSHOT_EDT_LABEL));
        assertEquals(1L, dispatchedCallsSince(dirBaseline, CollectedAnimationExporter.SAVE_EDT_LABEL));
    }

    @Test
    void executesSafelyWhenInvokedAlreadyOnEdtWithoutDeadlock() throws Exception {
        final Path workDir = tempDir.resolve("on-edt");
        Files.createDirectories(workDir);
        final Path cmo3 = workDir.resolve("inline.cmo3");
        Files.writeString(cmo3, "INLINE-DATA", StandardCharsets.UTF_8);

        final FakeAnimation liveAnimation = new FakeAnimation(
                "InlineEdt",
                workDir.resolve("InlineEdt.can3").toFile(),
                List.of(new FakeResourceData(new FakeResourceFile(cmo3.toFile()))));
        FakeApp.current = new FakeApp(new FakeSceneDocument(new FakeSceneContent(liveAnimation)));

        final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(
                null, null, buildResolver(VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE));
        final Path zipOut = tempDir.resolve("inline-edt.zip");
        final AtomicReference<EditorCommandResult> resultRef = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> resultRef.set(adapter.execute(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                zipOut,
                EditorOverwritePolicy.REPLACE_EXISTING,
                false,
                Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))))));

        assertEquals(EditorCommandResult.Status.EXECUTED, resultRef.get().status());
        assertTrue(Files.isRegularFile(zipOut));
    }

    @Test
    void directoryBundleRejectExistingDetectsNestedConflictBeforeWritingAnyOutput() throws Exception {
        final Path workDir = tempDir.resolve("conflict-src");
        Files.createDirectories(workDir);
        final Path first = workDir.resolve("a_first.cmo3");
        final Path second = workDir.resolve("z_second.wav");
        Files.writeString(first, "FIRST-DATA", StandardCharsets.UTF_8);
        Files.writeString(second, "SECOND-DATA", StandardCharsets.UTF_8);

        final FakeAnimation liveAnimation = new FakeAnimation(
                "Conflict",
                workDir.resolve("Conflict.can3").toFile(),
                List.of(
                        new FakeResourceData(new FakeResourceFile(first.toFile())),
                        new FakeResourceData(new FakeResourceFile(second.toFile()))));
        FakeApp.current = new FakeApp(new FakeSceneDocument(new FakeSceneContent(liveAnimation)));

        final Path outDir = tempDir.resolve("conflict-out");
        Files.createDirectories(outDir.resolve("src"));
        final Path existingConflict = outDir.resolve("src/z_second.wav");
        Files.writeString(existingConflict, "EXISTING-SENTINEL", StandardCharsets.UTF_8);

        final CollectedAnimationExporter exporter = new CollectedAnimationExporter(buildResolver(), APP_INSTANCE_ALIAS);
        final Path targetCan3 = outDir.resolve("Conflict.can3");
        final EditorCommandResult result = exporter.export(new ResolvedEditorFileCommand(
                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                targetCan3,
                EditorOverwritePolicy.REJECT_EXISTING,
                true,
                Optional.of(new EditorCollectedAnimationExportOptions(false, true, true))));

        assertEquals(EditorCommandResult.Status.REJECTED, result.status());
        assertFalse(Files.exists(targetCan3), "target .can3 must not be written when a nested file conflicts");
        assertFalse(
                Files.exists(outDir.resolve("src/a_first.cmo3")),
                "earlier staged files must not be written when a later nested file conflicts");
        assertEquals("EXISTING-SENTINEL", Files.readString(existingConflict, StandardCharsets.UTF_8));
    }

    @Test
    void largeAssetExportKeepsEdtDispatchWaitBoundedAndResponsive() throws Exception {
        final Path workDir = tempDir.resolve("large-fixture");
        final Path guideDir = workDir.resolve("guides");
        final Path mocDir = workDir.resolve("model");
        Files.createDirectories(guideDir);
        Files.createDirectories(mocDir.resolve("textures"));

        // 48 MiB of incompressible-ish pseudo-random bytes across audio, textures, and guide images
        // so disk copy + DEFLATE ZIP packaging take measurable wall time off the EDT.
        final byte[] chunk = new byte[1024 * 1024];
        for (int i = 0; i < chunk.length; i++) {
            chunk[i] = (byte) ((i * 31 + (i >>> 8) * 17) ^ (i >>> 16));
        }
        final Path audio = workDir.resolve("bgm.wav");
        writeRepeatedBytes(audio, chunk, 16);
        final Path texture = mocDir.resolve("textures/tex_00.png");
        writeRepeatedBytes(texture, chunk, 16);
        final Path guide = guideDir.resolve("frame01.png");
        writeRepeatedBytes(guide, chunk, 16);

        final Path moc3 = mocDir.resolve("hero.moc3");
        Files.writeString(moc3, "MOC3", StandardCharsets.UTF_8);
        Files.writeString(mocDir.resolve("hero.model3.json"), """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "hero.moc3",
                    "Textures": ["textures/tex_00.png"]
                  }
                }
                """, StandardCharsets.UTF_8);

        final FakeAnimation liveAnimation = new FakeAnimation(
                "LargeProject",
                workDir.resolve("LargeProject.can3").toFile(),
                List.of(
                        new FakeResourceData(new FakeResourceFile(audio.toFile())),
                        new FakeResourceData(new FakeGuideImagesResource(guideDir.toFile())),
                        new FakeResourceData(new FakeMoc3Resource(moc3.toFile()))));
        FakeApp.current = new FakeApp(new FakeSceneDocument(new FakeSceneContent(liveAnimation)));

        final VerifiedEditorCommandAdapter adapter = new VerifiedEditorCommandAdapter(
                null, null, buildResolver(VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE));

        final AtomicBoolean running = new AtomicBoolean(true);
        final AtomicLong maxProbeLatencyMs = new AtomicLong(0L);
        final AtomicLong probeCount = new AtomicLong(0L);
        final Thread probeThread = new Thread(() -> {
            while (running.get()) {
                final long startNanos = System.nanoTime();
                final CountDownLatch latch = new CountDownLatch(1);
                SwingUtilities.invokeLater(latch::countDown);
                try {
                    if (latch.await(5, TimeUnit.SECONDS)) {
                        final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
                        maxProbeLatencyMs.accumulateAndGet(elapsedMs, Math::max);
                        probeCount.incrementAndGet();
                    }
                    Thread.sleep(5L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });
        probeThread.setDaemon(true);
        probeThread.start();

        final Map<String, long[]> baseline = EdtDispatch.labelSnapshot();
        final Path zipOut = tempDir.resolve("large-project.zip");
        final long startNanos = System.nanoTime();
        final EditorCommandResult result;
        try {
            result = adapter.execute(new ResolvedEditorFileCommand(
                    EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                    zipOut,
                    EditorOverwritePolicy.REPLACE_EXISTING,
                    false,
                    Optional.of(new EditorCollectedAnimationExportOptions(true, true, true))));
        } finally {
            running.set(false);
            probeThread.join(2000L);
        }
        final long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        final long edtWaitMs = dispatchedWaitMillisSince(baseline, CollectedAnimationExporter.SNAPSHOT_EDT_LABEL)
                + dispatchedWaitMillisSince(baseline, CollectedAnimationExporter.SAVE_EDT_LABEL);

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertTrue(Files.isRegularFile(zipOut));
        assertTrue(probeCount.get() > 0L, "EDT probes should complete while large export runs");
        assertTrue(
                maxProbeLatencyMs.get() < 2000L,
                "Max EDT probe latency (" + maxProbeLatencyMs.get() + "ms) must remain bounded; total=" + totalMs
                        + "ms, edtWait=" + edtWaitMs + "ms");
        assertTrue(
                edtWaitMs < Math.max(250L, totalMs / 2),
                "Cumulative EDT wait (" + edtWaitMs + "ms) should be a small fraction of total export time (" + totalMs
                        + "ms)");
    }

    private static void writeRepeatedBytes(final Path file, final byte[] chunk, final int count) throws IOException {
        try (var out = Files.newOutputStream(file)) {
            final byte[] copy = Arrays.copyOf(chunk, chunk.length);
            for (int i = 0; i < count; i++) {
                copy[0] = (byte) i;
                out.write(copy);
            }
        }
    }

    private static long dispatchedCallsSince(final Map<String, long[]> baseline, final String label) {
        final long[] before = baseline.get(label);
        final long[] after = EdtDispatch.labelSnapshot().get(label);
        return (after == null ? 0L : after[0]) - (before == null ? 0L : before[0]);
    }

    private static long dispatchedWaitMillisSince(final Map<String, long[]> baseline, final String label) {
        final long[] before = baseline.get(label);
        final long[] after = EdtDispatch.labelSnapshot().get(label);
        final long nanos = (after == null ? 0L : after[1]) - (before == null ? 0L : before[1]);
        return TimeUnit.NANOSECONDS.toMillis(nanos);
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
        return buildResolver(APP_INSTANCE_ALIAS);
    }

    static VerifiedMemberResolver buildResolver(final String appInstanceAlias) {
        final List<StaticSelector> selectors = List.of(
                StaticSelector.staticMethod(
                        appInstanceAlias,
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
                        VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                        internal(FakeSceneDocument.class)),
                StaticSelector.method(
                        VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_CONTENT,
                        internal(FakeSceneDocument.class),
                        "getContent",
                        "()" + desc(FakeSceneContent.class)),
                StaticSelector.method(
                        VerifiedEditorFileCommandOperations.SCENE_ANIMATION,
                        internal(FakeSceneContent.class),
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
        static final AtomicReference<Boolean> lastGetInstanceOnEdt = new AtomicReference<>();
        private final Object viewContext;

        FakeApp(final Object viewContext) {
            this.viewContext = viewContext;
        }

        public static FakeApp getInstance() {
            lastGetInstanceOnEdt.set(SwingUtilities.isEventDispatchThread());
            return current;
        }

        public Object getCurrentViewContext() {
            return viewContext;
        }

        static void reset() {
            current = null;
            lastGetInstanceOnEdt.set(null);
        }
    }

    public static final class FakeSceneDocument {
        private final FakeSceneContent content;

        FakeSceneDocument(final FakeSceneContent content) {
            this.content = content;
        }

        public FakeSceneContent getContent() {
            return content;
        }
    }

    public static final class FakeSceneContent {
        private final FakeAnimation animation;

        FakeSceneContent(final FakeAnimation animation) {
            this.animation = animation;
        }

        public FakeAnimation getAnimation() {
            return animation;
        }
    }

    public static final class FakeAnimation {
        static final AtomicReference<Boolean> lastGetResourceManagerOnEdt = new AtomicReference<>();
        static final AtomicReference<Boolean> lastSaveAnimationOnEdt = new AtomicReference<>();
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
            lastGetResourceManagerOnEdt.set(SwingUtilities.isEventDispatchThread());
            return resourceManager;
        }

        public boolean saveAnimation(final File target, final boolean updateHistory) {
            lastSaveAnimationOnEdt.set(SwingUtilities.isEventDispatchThread());
            try {
                final StringBuilder sb = new StringBuilder("CAN3:").append(name).append('\n');
                for (FakeResourceData data : resourceManager.refs) {
                    sb.append(data.ref.srcFile.getName()).append('\n');
                }
                Files.writeString(target.toPath(), sb.toString(), StandardCharsets.UTF_8);
                return true;
            } catch (IOException e) {
                return false;
            }
        }

        FakeAnimation deepCopy() {
            final List<FakeResourceData> copies = new ArrayList<>();
            for (FakeResourceData data : resourceManager.refs) {
                copies.add(new FakeResourceData(data.ref.copy()));
            }
            return new FakeAnimation(name, file, copies);
        }

        static void reset() {
            lastGetResourceManagerOnEdt.set(null);
            lastSaveAnimationOnEdt.set(null);
        }
    }

    public static final class FakeResourceManager {
        static final AtomicReference<Boolean> lastGetRefListOnEdt = new AtomicReference<>();
        private final List<FakeResourceData> refs;

        FakeResourceManager(final List<FakeResourceData> refs) {
            this.refs = refs;
        }

        public List<FakeResourceData> getRefList() {
            lastGetRefListOnEdt.set(SwingUtilities.isEventDispatchThread());
            return refs;
        }

        static void reset() {
            lastGetRefListOnEdt.set(null);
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
        static final AtomicReference<Boolean> lastGetSrcFileOnEdt = new AtomicReference<>();
        static final AtomicReference<Boolean> lastSetSrcFileOnEdt = new AtomicReference<>();
        static volatile Runnable onGetSrcFile;
        File srcFile;

        FakeResourceFile(final File srcFile) {
            this.srcFile = srcFile;
        }

        public File getSrcFile() {
            lastGetSrcFileOnEdt.set(SwingUtilities.isEventDispatchThread());
            final Runnable hook = onGetSrcFile;
            if (hook != null) {
                hook.run();
            }
            return srcFile;
        }

        public void setSrcFile(final File srcFile) {
            lastSetSrcFileOnEdt.set(SwingUtilities.isEventDispatchThread());
            this.srcFile = srcFile;
        }

        FakeResourceFile copy() {
            return new FakeResourceFile(srcFile);
        }

        static void reset() {
            lastGetSrcFileOnEdt.set(null);
            lastSetSrcFileOnEdt.set(null);
            onGetSrcFile = null;
        }
    }

    public static final class FakeGuideImagesResource extends FakeResourceFile {
        FakeGuideImagesResource(final File srcFile) {
            super(srcFile);
        }

        @Override
        FakeResourceFile copy() {
            return new FakeGuideImagesResource(srcFile);
        }
    }

    public static final class FakeMoc3Resource extends FakeResourceFile {
        FakeMoc3Resource(final File srcFile) {
            super(srcFile);
        }

        @Override
        FakeResourceFile copy() {
            return new FakeMoc3Resource(srcFile);
        }
    }

    public static final class FakeSerializer {
        public static final FakeSerializer INSTANCE = new FakeSerializer();
        static final AtomicReference<Boolean> lastWriteXmlOnEdt = new AtomicReference<>();
        static final AtomicReference<Boolean> lastReadXmlOnEdt = new AtomicReference<>();

        public Object writeXml(final Object target, final Map<Object, Object> options) {
            lastWriteXmlOnEdt.set(SwingUtilities.isEventDispatchThread());
            return ((FakeAnimation) target).deepCopy();
        }

        public Object readXml(final Object xmlDoc, final Map<Object, Object> options) {
            lastReadXmlOnEdt.set(SwingUtilities.isEventDispatchThread());
            return xmlDoc;
        }

        static void reset() {
            lastWriteXmlOnEdt.set(null);
            lastReadXmlOnEdt.set(null);
        }
    }
}
