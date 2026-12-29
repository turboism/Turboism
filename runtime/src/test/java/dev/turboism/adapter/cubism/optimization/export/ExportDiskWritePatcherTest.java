package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import kotlin.Pair;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Verifies the batched export artifact writer and its host loop rewrite.
 */
final class ExportDiskWritePatcherTest {

    private static final int EXPECTED_TOTAL_JARS = 21;
    private static final long VERIFY_TIMEOUT_SECONDS = 120L;
    private static final String JAR_NAME = "Live2D_Cubism.jar";
    private static final String CLASS_SUFFIX = ".class";
    private static final String JAR_SUFFIX = ".jar";
    private static final String VERSION_5305 = "5.3.05";
    private static final String REF_PROPERTY = "turboism.test.cubismRefDir";
    private static final String REF_ENV = "TURBOISM_CUBISM_REF";
    private static final String ARTIFACTS_DIR_NAME = "cubism-host-artifacts";
    private static final String REFERENCE_5305_SUBPATH =
            "proton/pfx/drive_c/Program Files/Live2D Cubism 5.3/app/lib/" + JAR_NAME;
    private static final Set<String> STUB_PREFIXES =
            Set.of("org.jdom.", "org.apache.logging.", "org.apache.commons.", "com.jogamp.");
    private static final String EXPORT_LOOP_CLASS = "com/live2d/cubism/doc/model/exporter/d";
    private static final String HELPER_INTERNAL =
            "dev/turboism/adapter/cubism/optimization/export/ExportDiskWriterSupport";
    private static final String BYTE_SINK_DESC = "(Ljava/io/File;[B)V";
    private static final String MOC_FILE_NAME = "model.moc3";
    private static final String TEXTURE_DIRECTORY = "textures";
    private static final int WIDE_BATCH_FILES = 24;
    private static final int WIDE_PAYLOAD_BYTES = 64 * 1024;
    private static final int NARROW_BATCH_FILES = 3;
    private static final int NARROW_PAYLOAD_BYTES = 32;

    @Test
    void writeFilesKeepsOrderAndContentForWideAndNarrowBatches(@TempDir final Path root) throws IOException {
        final List<Pair<String, byte[]>> wide = artifacts(WIDE_BATCH_FILES, WIDE_PAYLOAD_BYTES);
        final List<String> widePaths = new ArrayList<>();
        ExportDiskWriterSupport.writeFiles(new File(root.toFile(), MOC_FILE_NAME), wide, widePaths);

        assertEquals(wide.size(), widePaths.size(), "Every artifact must report one path");
        for (int index = 0; index < wide.size(); index++) {
            final File expected = new File(root.toFile(), wide.get(index).getFirst());
            assertEquals(expected.getAbsolutePath(), widePaths.get(index), "Path order must follow the pair order");
            assertArrayEquals(
                    wide.get(index).getSecond(),
                    Files.readAllBytes(expected.toPath()),
                    "Artifact content must survive the lane");
        }

        final Path narrowRoot = root.resolve("narrow");
        Files.createDirectories(narrowRoot);
        final List<Pair<String, byte[]>> narrow = artifacts(NARROW_BATCH_FILES, NARROW_PAYLOAD_BYTES);
        final List<String> narrowPaths = new ArrayList<>();
        ExportDiskWriterSupport.writeFiles(new File(narrowRoot.toFile(), MOC_FILE_NAME), narrow, narrowPaths);

        assertEquals(narrow.size(), narrowPaths.size());
        for (int index = 0; index < narrow.size(); index++) {
            assertArrayEquals(
                    narrow.get(index).getSecond(),
                    Files.readAllBytes(Path.of(narrowPaths.get(index))),
                    "Narrow batch content must match");
        }
    }

    @Test
    void repeatedArtifactNamesKeepTheLastPayloadAndReportEveryPath(@TempDir final Path root) throws IOException {
        final List<Pair<String, byte[]>> artifacts = new ArrayList<>();
        artifacts.add(new Pair<>(MOC_FILE_NAME, "stale".getBytes(StandardCharsets.UTF_8)));
        artifacts.add(new Pair<>(MOC_FILE_NAME, "fresh".getBytes(StandardCharsets.UTF_8)));
        final List<String> written = new ArrayList<>();

        ExportDiskWriterSupport.writeFiles(new File(root.toFile(), MOC_FILE_NAME), artifacts, written);

        assertEquals(2, written.size(), "Every pair reports its path");
        assertEquals(
                "fresh",
                Files.readString(Path.of(written.get(1))),
                "The last payload must win so one target is never written twice");
    }

    @Test
    void recordedArtifactsFlushOnceAndPropagateFailures(@TempDir final Path root) throws IOException {
        final File first = new File(root.toFile(), "first.bin");
        final File second = new File(root.toFile(), TEXTURE_DIRECTORY + "/second.bin");
        ExportDiskWriterSupport.enqueue(new Object(), first, new byte[] {1, 2, 3});
        ExportDiskWriterSupport.enqueue(new Object(), second, new byte[] {4, 5, 6});
        ExportDiskWriterSupport.flush();

        assertTrue(first.isFile(), "Flush must write the first artifact");
        assertTrue(second.isFile(), "Flush must create the artifact directory and write");
        ExportDiskWriterSupport.flush();

        final File blockingParent = new File(root.toFile(), "blocked.bin");
        assertTrue(blockingParent.createNewFile(), "Write the file the directory must collide with");
        final File blocked = new File(blockingParent, "artifact.bin");
        ExportDiskWriterSupport.enqueue(new Object(), blocked, new byte[] {7});
        assertThrows(UncheckedIOException.class, ExportDiskWriterSupport::flush, "A blocked write must surface");
        ExportDiskWriterSupport.flush();
    }

    @Test
    void discardDropsPendingArtifactsWithoutWriting(@TempDir final Path root) {
        final File discarded = new File(root.toFile(), "discarded.bin");
        ExportDiskWriterSupport.enqueue(new Object(), discarded, new byte[] {9, 8, 7});
        ExportDiskWriterSupport.discard();
        ExportDiskWriterSupport.flush();

        assertFalse(discarded.exists(), "Discarded artifact must not be written by a subsequent flush");
        ExportDiskWriterSupport.discard();
    }

    @Test
    void parallelEligibilityFollowsTheThresholdContract() {
        assertFalse(
                ExportDiskWriterSupport.isParallelEligible(1, 64L * 1024L * 1024L), "One artifact is never batched");
        assertFalse(ExportDiskWriterSupport.isParallelEligible(2, 8L), "A tiny payload stays sequential");
        assertTrue(ExportDiskWriterSupport.isParallelEligible(2, 1024L * 1024L), "A large payload is batched");
        assertTrue(ExportDiskWriterSupport.isParallelEligible(WIDE_BATCH_FILES, 1024L * 1024L));
    }

    @Test
    void repeatedParallelExportsReuseSharedDaemonWorkers(@TempDir final Path root)
            throws IOException, InterruptedException {
        final ThreadPoolExecutor lane = ExportDiskWriterSupport.sharedWriterLane();
        final long completedBeforeFirst = lane.getCompletedTaskCount();

        final Path firstDir = root.resolve("run-0");
        Files.createDirectories(firstDir);
        ExportDiskWriterSupport.writeFiles(
                new File(firstDir.toFile(), MOC_FILE_NAME),
                artifacts(WIDE_BATCH_FILES, WIDE_PAYLOAD_BYTES),
                new ArrayList<>());

        assertFalse(lane.isShutdown(), "Shared writer lane must stay open across exports");
        assertFalse(lane.isTerminated(), "Shared writer lane must stay alive across exports");
        final long expectedAfterFirst = completedBeforeFirst + WIDE_BATCH_FILES;
        final long completedAfterFirst = awaitCompletedTaskCount(lane, expectedAfterFirst);
        assertTrue(
                completedAfterFirst >= expectedAfterFirst,
                "First parallel export must execute through the shared writer lane");

        final Set<Thread> firstWorkers = liveExportWriterThreads();
        assertFalse(firstWorkers.isEmpty(), "Shared writer lane must have live daemon workers");
        assertTrue(
                firstWorkers.size() <= lane.getMaximumPoolSize(),
                "Worker count must stay bounded by the shared pool maximum");
        for (final Thread worker : firstWorkers) {
            assertTrue(worker.isDaemon(), "Shared writer worker must be a daemon thread: " + worker.getName());
        }

        final int repeatCount = 3;
        for (int run = 1; run <= repeatCount; run++) {
            final Path runDir = root.resolve("run-" + run);
            Files.createDirectories(runDir);
            final List<Pair<String, byte[]>> batch = artifacts(WIDE_BATCH_FILES, WIDE_PAYLOAD_BYTES);
            final List<String> paths = new ArrayList<>();
            ExportDiskWriterSupport.writeFiles(new File(runDir.toFile(), MOC_FILE_NAME), batch, paths);
            assertEquals(batch.size(), paths.size(), "Every artifact must report one path on run " + run);
        }

        assertSame(lane, ExportDiskWriterSupport.sharedWriterLane(), "Repeated exports must reuse one shared lane");
        assertFalse(lane.isShutdown(), "Repeated exports must never shut down the shared lane");
        final long expectedAfterRepeats = completedAfterFirst + ((long) repeatCount * WIDE_BATCH_FILES);
        assertTrue(
                awaitCompletedTaskCount(lane, expectedAfterRepeats) >= expectedAfterRepeats,
                "Subsequent parallel exports must dispatch tasks onto the shared lane");

        final Set<Thread> afterWorkers = liveExportWriterThreads();
        assertTrue(
                afterWorkers.size() <= lane.getMaximumPoolSize(),
                "Repeated exports must not leak extra worker threads");
        assertTrue(
                afterWorkers.containsAll(firstWorkers),
                "Repeated parallel exports must reuse existing daemon worker threads");
        for (final Thread worker : afterWorkers) {
            assertTrue(worker.isDaemon(), "Shared writer worker must remain a daemon thread: " + worker.getName());
        }
    }

    private static long awaitCompletedTaskCount(final ThreadPoolExecutor lane, final long expectedMinimum)
            throws InterruptedException {
        final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5L);
        long completed = lane.getCompletedTaskCount();
        while (completed < expectedMinimum && System.nanoTime() < deadlineNanos) {
            Thread.sleep(5L);
            completed = lane.getCompletedTaskCount();
        }
        return completed;
    }

    @Test
    void interruptedCallerPreservesInterruptStatusAndCancelsPendingTasks(@TempDir final Path root) throws Exception {
        final ThreadPoolExecutor controlledLane = RuntimeThreads.fixedLane(
                1, WIDE_BATCH_FILES + 4, RuntimeThreads.daemonThreads("export-interrupt-test"));
        final CountDownLatch workerBlocked = new CountDownLatch(1);
        final CountDownLatch releaseWorker = new CountDownLatch(1);
        try {
            controlledLane.execute(() -> {
                workerBlocked.countDown();
                try {
                    releaseWorker.await(10L, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(workerBlocked.await(10L, TimeUnit.SECONDS), "Blocker task must occupy the worker");

            final List<Pair<String, byte[]>> batch = artifacts(WIDE_BATCH_FILES, WIDE_PAYLOAD_BYTES);
            final CountDownLatch allSubmitted = new CountDownLatch(batch.size());
            final List<Future<?>> recordedFutures = new CopyOnWriteArrayList<>();
            final RecordingExecutorService recordingLane =
                    new RecordingExecutorService(controlledLane, recordedFutures, allSubmitted);

            final Path interruptedDir = root.resolve("interrupted");
            Files.createDirectories(interruptedDir);
            final AtomicReference<Throwable> thrown = new AtomicReference<>();
            final AtomicBoolean interruptedAfterCall = new AtomicBoolean(false);
            final Thread caller = new Thread(
                    () -> {
                        try {
                            ExportDiskWriterSupport.writeFiles(
                                    new File(interruptedDir.toFile(), MOC_FILE_NAME),
                                    batch,
                                    new ArrayList<>(),
                                    recordingLane);
                        } catch (Throwable failure) {
                            thrown.set(failure);
                        } finally {
                            interruptedAfterCall.set(Thread.currentThread().isInterrupted());
                        }
                    },
                    "export-interrupt-caller");
            caller.setDaemon(true);
            caller.start();

            assertTrue(allSubmitted.await(10L, TimeUnit.SECONDS), "All batch tasks must be submitted");
            caller.interrupt();
            caller.join(10_000L);
            assertFalse(caller.isAlive(), "Interrupted caller must exit promptly");

            final Throwable failure = assertInstanceOf(
                    IllegalStateException.class, thrown.get(), "Interrupted export must propagate failure");
            assertInstanceOf(
                    InterruptedException.class, failure.getCause(), "Failure cause must be InterruptedException");
            assertTrue(
                    interruptedAfterCall.get(),
                    "Interrupted caller must retain Thread.currentThread().isInterrupted()");
            assertEquals(batch.size(), recordedFutures.size(), "Every batch artifact must have been submitted");
            for (final Future<?> future : recordedFutures) {
                assertTrue(future.isCancelled(), "Pending task from interrupted batch must be cancelled");
            }
            assertFalse(controlledLane.isShutdown(), "Interrupting one batch must not shut down the lane");

            releaseWorker.countDown();
            controlledLane.submit(() -> {}).get(10L, TimeUnit.SECONDS);
            for (final Pair<String, byte[]> artifact : batch) {
                assertFalse(
                        Files.exists(interruptedDir.resolve(artifact.getFirst())),
                        "Cancelled batch artifact must not be written after interruption: " + artifact.getFirst());
            }
        } finally {
            releaseWorker.countDown();
            controlledLane.shutdownNow();
        }

        // Verify the shared lane stays usable after an interrupted caller hits it directly.
        final Path sharedInterruptedDir = root.resolve("shared-interrupted");
        Files.createDirectories(sharedInterruptedDir);
        final AtomicReference<Throwable> sharedThrown = new AtomicReference<>();
        final AtomicBoolean sharedInterrupted = new AtomicBoolean(false);
        final Thread preInterruptedCaller = new Thread(
                () -> {
                    Thread.currentThread().interrupt();
                    try {
                        ExportDiskWriterSupport.writeFiles(
                                new File(sharedInterruptedDir.toFile(), MOC_FILE_NAME),
                                artifacts(WIDE_BATCH_FILES, WIDE_PAYLOAD_BYTES),
                                new ArrayList<>());
                    } catch (Throwable failure) {
                        sharedThrown.set(failure);
                    } finally {
                        sharedInterrupted.set(Thread.currentThread().isInterrupted());
                    }
                },
                "export-shared-interrupt-caller");
        preInterruptedCaller.setDaemon(true);
        preInterruptedCaller.start();
        preInterruptedCaller.join(10_000L);
        assertFalse(preInterruptedCaller.isAlive(), "Pre-interrupted caller must exit promptly");
        assertTrue(sharedInterrupted.get(), "Pre-interrupted caller must keep interrupt status set");
        assertNotNull(sharedThrown.get(), "Pre-interrupted caller must fail");
        assertFalse(
                ExportDiskWriterSupport.sharedWriterLane().isShutdown(),
                "Shared writer lane must remain open after an interrupted export");

        final Path recoveryDir = root.resolve("recovery");
        Files.createDirectories(recoveryDir);
        final List<Pair<String, byte[]>> recoveryBatch = artifacts(WIDE_BATCH_FILES, WIDE_PAYLOAD_BYTES);
        final List<String> recoveryPaths = new ArrayList<>();
        ExportDiskWriterSupport.writeFiles(new File(recoveryDir.toFile(), MOC_FILE_NAME), recoveryBatch, recoveryPaths);
        assertBatchMatches(recoveryDir, recoveryBatch, recoveryPaths);
    }

    @Test
    void saturatedConcurrentExportsPreserveContentsAndPathOrder(@TempDir final Path root) throws Exception {
        final ThreadPoolExecutor saturatedLane =
                RuntimeThreads.fixedLane(1, 1, RuntimeThreads.daemonThreads("export-saturated-test"));
        try {
            runConcurrentExports(root.resolve("saturated"), 6, saturatedLane);
        } finally {
            saturatedLane.shutdownNow();
        }

        runConcurrentExports(root.resolve("shared-concurrent"), 4, null);
    }

    private static void runConcurrentExports(final Path baseDir, final int threadCount, final ThreadPoolExecutor lane)
            throws Exception {
        final CountDownLatch startGate = new CountDownLatch(1);
        final List<Thread> threads = new ArrayList<>(threadCount);
        final List<AtomicReference<Throwable>> failures = new ArrayList<>(threadCount);
        final List<Path> exportDirs = new ArrayList<>(threadCount);
        final List<List<Pair<String, byte[]>>> batches = new ArrayList<>(threadCount);
        final List<List<String>> reportedPaths = new ArrayList<>(threadCount);

        for (int index = 0; index < threadCount; index++) {
            final Path exportDir = baseDir.resolve("export-" + index);
            Files.createDirectories(exportDir);
            final List<Pair<String, byte[]>> batch = artifacts(WIDE_BATCH_FILES, WIDE_PAYLOAD_BYTES, index);
            final List<String> paths = new ArrayList<>();
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            exportDirs.add(exportDir);
            batches.add(batch);
            reportedPaths.add(paths);
            failures.add(failure);

            final Thread worker = new Thread(
                    () -> {
                        try {
                            assertTrue(startGate.await(10L, TimeUnit.SECONDS));
                            if (lane != null) {
                                ExportDiskWriterSupport.writeFiles(
                                        new File(exportDir.toFile(), MOC_FILE_NAME), batch, paths, lane);
                            } else {
                                ExportDiskWriterSupport.writeFiles(
                                        new File(exportDir.toFile(), MOC_FILE_NAME), batch, paths);
                            }
                        } catch (Throwable error) {
                            failure.set(error);
                        }
                    },
                    "export-concurrent-caller-" + index);
            worker.setDaemon(true);
            worker.start();
            threads.add(worker);
        }

        startGate.countDown();
        for (final Thread worker : threads) {
            worker.join(30_000L);
            assertFalse(worker.isAlive(), "Concurrent export thread timed out: " + worker.getName());
        }

        for (int index = 0; index < threadCount; index++) {
            assertNull(failures.get(index).get(), "Concurrent export " + index + " must succeed without rejection");
            assertBatchMatches(exportDirs.get(index), batches.get(index), reportedPaths.get(index));
        }
    }

    private static void assertBatchMatches(
            final Path exportDir, final List<Pair<String, byte[]>> batch, final List<String> writtenPaths)
            throws IOException {
        assertEquals(batch.size(), writtenPaths.size(), "Every artifact must report one path");
        for (int index = 0; index < batch.size(); index++) {
            final File expected = new File(exportDir.toFile(), batch.get(index).getFirst());
            assertEquals(expected.getAbsolutePath(), writtenPaths.get(index), "Path order must follow the pair order");
            assertArrayEquals(
                    batch.get(index).getSecond(),
                    Files.readAllBytes(expected.toPath()),
                    "Artifact content must match exactly");
        }
    }

    private static Set<Thread> liveExportWriterThreads() {
        final Set<Thread> workers = new HashSet<>();
        for (final Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && thread.getName().startsWith("export-disk-writer-")) {
                workers.add(thread);
            }
        }
        return workers;
    }

    private static final class RecordingExecutorService extends AbstractExecutorService {
        private final ThreadPoolExecutor delegate;
        private final List<Future<?>> recorded;
        private final CountDownLatch submissions;

        RecordingExecutorService(
                final ThreadPoolExecutor delegate, final List<Future<?>> recorded, final CountDownLatch submissions) {
            this.delegate = delegate;
            this.recorded = recorded;
            this.submissions = submissions;
        }

        @Override
        public Future<?> submit(final Runnable task) {
            final Future<?> future = delegate.submit(task);
            recorded.add(future);
            submissions.countDown();
            return future;
        }

        @Override
        public void shutdown() {
            delegate.shutdown();
        }

        @Override
        public List<Runnable> shutdownNow() {
            return delegate.shutdownNow();
        }

        @Override
        public boolean isShutdown() {
            return delegate.isShutdown();
        }

        @Override
        public boolean isTerminated() {
            return delegate.isTerminated();
        }

        @Override
        public boolean awaitTermination(final long timeout, final TimeUnit unit) throws InterruptedException {
            return delegate.awaitTermination(timeout, unit);
        }

        @Override
        public void execute(final Runnable command) {
            delegate.execute(command);
        }
    }

    @Test
    @ReviewedCubismArtifactTest
    void patchesAll21HostReleasesWithStrictVerifyAllAndIdempotency(@TempDir final Path tempDir) throws Exception {
        final Map<String, Path> releaseJars = discoverAll21ReleaseJars();
        Assumptions.assumeTrue(
                releaseJars.size() == EXPECTED_TOTAL_JARS,
                "Expected 21 local Cubism host JARs, found " + releaseJars.size());

        final List<String> manifestLines = new ArrayList<>();
        for (final Map.Entry<String, Path> release : releaseJars.entrySet()) {
            final String version = release.getKey();
            final Path jarPath = release.getValue();
            final byte[] raw = readEntry(jarPath, EXPORT_LOOP_CLASS);
            assertNotNull(raw, version + " missing " + EXPORT_LOOP_CLASS);
            assertEquals(1, countByteSinkCalls(raw), version + " host loop must carry exactly one byte sink");

            final byte[] patched = ExportDiskWritePatcher.patch(EXPORT_LOOP_CLASS, raw);
            assertNotNull(patched, version + " failed to patch " + EXPORT_LOOP_CLASS);
            assertFalse(java.util.Arrays.equals(raw, patched), version + " returned identical bytes");
            assertEquals(0, countByteSinkCalls(patched), version + " byte sink call survived the patch");
            assertEquals(1, countHelperCalls(patched, "enqueue"), version + " expected one batched enqueue");
            assertEquals(1, countHelperCalls(patched, "flush"), version + " expected one batch flush");
            assertTrue(
                    countHelperCalls(patched, "discard") >= 2,
                    version + " expected discard on both return and exception cleanup paths");
            assertNull(ExportDiskWritePatcher.patch(EXPORT_LOOP_CLASS, patched), version + " patch was not idempotent");

            final Path outFile = tempDir.resolve(version).resolve(EXPORT_LOOP_CLASS + CLASS_SUFFIX);
            Files.createDirectories(outFile.getParent());
            Files.write(outFile, patched);
            manifestLines.add(String.join(
                    "\t", version, jarPath.toString(), outFile.getParent().toString(), EXPORT_LOOP_CLASS));
        }

        final Path manifest = tempDir.resolve("manifest.tsv");
        Files.write(manifest, manifestLines);
        runStrictVerifySubprocess(manifest, manifestLines.size());
    }

    @Test
    void patchIgnoresClassesItCannotMatch() {
        assertNull(ExportDiskWritePatcher.patch(EXPORT_LOOP_CLASS, null));
        assertNull(ExportDiskWritePatcher.patch("com/live2d/util/w", buildExporterLoopStub()), "Foreign owner");
        assertNull(
                ExportDiskWritePatcher.patch(EXPORT_LOOP_CLASS, buildExporterLoopStub()),
                "A loop without a byte sink and its exit label must stay untouched");
    }

    @Test
    void patchedSyntheticExporterClearsPendingArtifactsOnExceptionAndEarlyReturn(@TempDir final Path tempDir)
            throws Exception {
        final byte[] raw = buildSyntheticExporterClass();
        assertEquals(1, countByteSinkCalls(raw), "Synthetic host loop must carry one byte sink");

        final byte[] patched = ExportDiskWritePatcher.patch(EXPORT_LOOP_CLASS, raw);
        assertNotNull(patched, "Synthetic exporter class must match ExportDiskWritePatcher");
        assertEquals(0, countByteSinkCalls(patched), "Byte sink call must be replaced");
        assertEquals(1, countHelperCalls(patched, "enqueue"), "Expected one enqueue call");
        assertEquals(1, countHelperCalls(patched, "flush"), "Expected one flush call");
        assertEquals(
                3,
                countHelperCalls(patched, "discard"),
                "Expected discard before normal return, early host-catch return, and catch-all rethrow");
        assertNull(ExportDiskWritePatcher.patch(EXPORT_LOOP_CLASS, patched), "Patch must be idempotent");

        verifySyntheticClassUnderStrictVerifyAll(tempDir, patched);

        final SyntheticExporterLoader loader =
                new SyntheticExporterLoader(patched, ExportDiskWritePatcherTest.class.getClassLoader());
        final Class<?> argClass = loader.loadClass("com.live2d.util.a.a");
        final Class<?> exporterClass = loader.loadClass(EXPORT_LOOP_CLASS.replace('/', '.'));
        final Object exporter = exporterClass.getDeclaredConstructor().newInstance();
        final Method exportMethod = exporterClass.getDeclaredMethod("a", argClass);

        try {
            // 1. Mid-loop uncaught exception after enqueue must discard pending entries.
            final File staleOnThrow = tempDir.resolve("stale-on-throw.bin").toFile();
            SyntheticExportHooks.configure(List.of(
                    new SyntheticStep(staleOnThrow, new byte[] {1, 2, 3}, SyntheticFailureMode.UNCAUGHT_EXCEPTION)));
            final InvocationTargetException thrown =
                    assertThrows(InvocationTargetException.class, () -> exportMethod.invoke(exporter, (Object) null));
            assertTrue(
                    thrown.getCause() instanceof IllegalStateException,
                    "Uncaught mid-loop exception must propagate unchanged");
            assertFalse(staleOnThrow.exists(), "Stale artifact from throwing export must not be written");

            // A subsequent normal export on the same thread must write only its own artifact.
            final File freshAfterThrow =
                    tempDir.resolve("fresh-after-throw.bin").toFile();
            SyntheticExportHooks.configure(
                    List.of(new SyntheticStep(freshAfterThrow, new byte[] {4, 5}, SyntheticFailureMode.NONE)));
            exportMethod.invoke(exporter, (Object) null);
            assertArrayEquals(new byte[] {4, 5}, Files.readAllBytes(freshAfterThrow.toPath()));
            assertFalse(
                    staleOnThrow.exists(),
                    "Subsequent export on the same thread must not flush stale artifacts from a throwing export");

            // 2. Host catch block with early return must not be shadowed and must also discard pending entries.
            final File staleOnEarlyReturn =
                    tempDir.resolve("stale-on-early-return.bin").toFile();
            SyntheticExportHooks.configure(List.of(new SyntheticStep(
                    staleOnEarlyReturn, new byte[] {6, 7, 8}, SyntheticFailureMode.HOST_CAUGHT_EARLY_RETURN)));
            exportMethod.invoke(exporter, (Object) null);
            assertEquals(1, SyntheticExportHooks.hostCatchCount(), "Host catch block must not be shadowed");
            assertFalse(staleOnEarlyReturn.exists(), "Stale artifact from early-returning export must not be written");

            final File freshAfterEarlyReturn =
                    tempDir.resolve("fresh-after-early-return.bin").toFile();
            SyntheticExportHooks.configure(
                    List.of(new SyntheticStep(freshAfterEarlyReturn, new byte[] {9}, SyntheticFailureMode.NONE)));
            exportMethod.invoke(exporter, (Object) null);
            assertArrayEquals(new byte[] {9}, Files.readAllBytes(freshAfterEarlyReturn.toPath()));
            assertFalse(
                    staleOnEarlyReturn.exists(),
                    "Subsequent export on the same thread must not flush stale artifacts from an early-returning export");
            assertEquals(0, SyntheticExportHooks.rawSinkCalls(), "Patched exporter must never call the host byte sink");
        } finally {
            SyntheticExportHooks.clear();
            ExportDiskWriterSupport.discard();
        }
    }

    private static byte[] buildSyntheticExporterClass() {
        final String hooksInternal = Type.getInternalName(SyntheticExportHooks.class);
        final String sinkInternal = Type.getInternalName(SyntheticByteSink.class);
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, EXPORT_LOOP_CLASS, null, "java/lang/Object", null);

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", "(Lcom/live2d/util/a/a;)V", null, null);
        mv.visitCode();
        final Label tryStart = new Label();
        final Label tryEnd = new Label();
        final Label hostCatch = new Label();
        final Label loopHead = new Label();
        final Label loopExit = new Label();
        mv.visitTryCatchBlock(tryStart, tryEnd, hostCatch, "java/lang/IllegalArgumentException");

        mv.visitLabel(tryStart);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "produceItems", "()Ljava/util/List;", false);
        mv.visitVarInsn(Opcodes.ASTORE, 2);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "byteSink", "()L" + sinkInternal + ";", false);
        mv.visitVarInsn(Opcodes.ASTORE, 3);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, 4);

        mv.visitLabel(loopHead);
        mv.visitVarInsn(Opcodes.ILOAD, 4);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "size", "()I", true);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, loopExit);

        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitVarInsn(Opcodes.ILOAD, 4);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "get", "(I)Ljava/lang/Object;", true);
        mv.visitVarInsn(Opcodes.ASTORE, 5);

        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC, hooksInternal, "targetOf", "(Ljava/lang/Object;)Ljava/io/File;", false);
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "bytesOf", "(Ljava/lang/Object;)[B", false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, sinkInternal, "a", BYTE_SINK_DESC, false);

        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "afterStep", "(Ljava/lang/Object;)V", false);

        mv.visitIincInsn(4, 1);
        mv.visitJumpInsn(Opcodes.GOTO, loopHead);

        mv.visitLabel(loopExit);
        mv.visitLabel(tryEnd);
        mv.visitInsn(Opcodes.RETURN);

        mv.visitLabel(hostCatch);
        mv.visitVarInsn(Opcodes.ASTORE, 2);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "recordHostCatch", "()V", false);
        mv.visitInsn(Opcodes.RETURN);

        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void verifySyntheticClassUnderStrictVerifyAll(final Path tempDir, final byte[] patched)
            throws Exception {
        final Path classFile = tempDir.resolve("synthetic-verify").resolve(EXPORT_LOOP_CLASS + CLASS_SUFFIX);
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, patched);

        final String javaExe =
                Path.of(System.getProperty("java.home"), "bin", "java").toString();
        final String classpath = System.getProperty("java.class.path");
        final Process process = new ProcessBuilder(
                        javaExe,
                        "-Xverify:all",
                        "-cp",
                        classpath,
                        SyntheticChildVerifier.class.getName(),
                        classFile.toString())
                .redirectErrorStream(true)
                .start();

        final String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes());
        }
        assertTrue(process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS), "Synthetic verifier timed out");
        assertEquals(0, process.exitValue(), "Synthetic bytecode verification failed:\n" + output);
    }

    private static byte[] buildExporterLoopStub() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, EXPORT_LOOP_CLASS, null, "java/lang/Object", null);
        final MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC, "a", "(Lcom/live2d/util/a/a;)V", null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static List<Pair<String, byte[]>> artifacts(final int count, final int payloadBytes) {
        return artifacts(count, payloadBytes, 0);
    }

    private static List<Pair<String, byte[]>> artifacts(final int count, final int payloadBytes, final int seed) {
        final List<Pair<String, byte[]>> artifacts = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final byte[] payload = new byte[payloadBytes];
            for (int offset = 0; offset < payloadBytes; offset++) {
                payload[offset] = (byte) (seed * 17 + index * 31 + offset);
            }
            artifacts.add(new Pair<>(artifactName(index), payload));
        }
        return artifacts;
    }

    private static String artifactName(final int index) {
        return index % 2 == 0 ? "artifact-" + index + ".moc3" : TEXTURE_DIRECTORY + "/artifact-" + index + ".png";
    }

    private static int countByteSinkCalls(final byte[] classBytes) {
        final int[] found = new int[1];
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (opcode == Opcodes.INVOKEVIRTUAL
                                                && "a".equals(mName)
                                                && BYTE_SINK_DESC.equals(mDesc)) {
                                            found[0]++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0];
    }

    private static int countHelperCalls(final byte[] classBytes, final String helperMethod) {
        final int[] found = new int[1];
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (opcode == Opcodes.INVOKESTATIC
                                                && HELPER_INTERNAL.equals(owner)
                                                && helperMethod.equals(mName)) {
                                            found[0]++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0];
    }

    private static byte[] readEntry(final Path jarPath, final String internalName) throws IOException {
        try (JarFile jarFile = new JarFile(jarPath.toFile(), false)) {
            final JarEntry entry = jarFile.getJarEntry(internalName + CLASS_SUFFIX);
            if (entry == null) {
                return null;
            }
            try (InputStream in = jarFile.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }

    private static Map<String, Path> discoverAll21ReleaseJars() throws IOException {
        final Map<String, Path> result = new LinkedHashMap<>();
        final Path root = resolveArtifactsRoot();
        if (Files.isDirectory(root)) {
            try (var dirs = Files.list(root)) {
                dirs.filter(Files::isDirectory)
                        .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                        .forEach(dir -> {
                            final Path jar = dir.resolve(JAR_NAME);
                            if (Files.isRegularFile(jar)) {
                                result.put(dir.getFileName().toString(), jar);
                            }
                        });
            }
        }
        if (!result.containsKey(VERSION_5305)) {
            final Path ref5305 = resolve5305Jar();
            if (Files.isRegularFile(ref5305)) {
                result.put(VERSION_5305, ref5305);
            }
        }
        return result;
    }

    private static Path resolveArtifactsRoot() {
        final String prop = System.getProperty(REF_PROPERTY);
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop);
        }
        final String env = System.getenv(REF_ENV);
        if (env != null && !env.isBlank()) {
            return Path.of(env);
        }
        return Path.of(System.getProperty("user.home"), ARTIFACTS_DIR_NAME);
    }

    private static Path resolve5305Jar() {
        return Path.of(
                System.getProperty("user.home"),
                ".local",
                "share",
                "cubism-reference",
                VERSION_5305,
                REFERENCE_5305_SUBPATH);
    }

    private static void runStrictVerifySubprocess(final Path manifestList, final int expectedVerifiedCount)
            throws Exception {
        final String javaExe =
                Path.of(System.getProperty("java.home"), "bin", "java").toString();
        final String classpath = System.getProperty("java.class.path");
        final Process process = new ProcessBuilder(
                        javaExe,
                        "-Xverify:all",
                        "-cp",
                        classpath,
                        ChildVerifier.class.getName(),
                        manifestList.toString(),
                        Integer.toString(expectedVerifiedCount))
                .redirectErrorStream(true)
                .start();

        final String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes());
        }
        assertTrue(process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS), "Verifier subprocess timed out");
        assertEquals(0, process.exitValue(), "Bytecode verification failed:\n" + output);
    }

    /** Loads every patched exporter loop under {@code -Xverify:all} inside an isolated loader. */
    public static final class ChildVerifier {
        private ChildVerifier() {}

        /**
         * Verifies all manifest entries using strict JVM bytecode verification.
         *
         * @param args manifest path and expected verified class count
         * @throws Exception if any patched class fails verification or count mismatches
         */
        public static void main(final String[] args) throws Exception {
            final List<String> lines = Files.readAllLines(Path.of(args[0]));
            final int expectedCount = Integer.parseInt(args[1]);
            String currentVersion = null;
            PatchedHostLoader currentLoader = null;
            int verifiedCount = 0;
            try {
                for (final String line : lines) {
                    if (line.isBlank()) {
                        continue;
                    }
                    final String[] parts = line.split("\t");
                    final String version = parts[0];
                    final Path jarPath = Path.of(parts[1]);
                    final Path patchRoot = Path.of(parts[2]);
                    final String internalName = parts[3];
                    if (!version.equals(currentVersion)) {
                        if (currentLoader != null) {
                            currentLoader.close();
                        }
                        currentVersion = version;
                        currentLoader = new PatchedHostLoader(jarPath, patchRoot, ChildVerifier.class.getClassLoader());
                    }
                    final Class<?> defined = Class.forName(internalName.replace('/', '.'), false, currentLoader);
                    defined.getDeclaredMethods();
                    verifiedCount++;
                }
            } finally {
                if (currentLoader != null) {
                    currentLoader.close();
                }
            }
            if (verifiedCount != expectedCount) {
                throw new IllegalStateException(
                        "Expected " + expectedCount + " verified classes, got " + verifiedCount);
            }
        }
    }

    private static final class PatchedHostLoader extends URLClassLoader {
        private final JarFile hostJar;
        private final Path patchRoot;
        private final ClassLoader hostParent;

        PatchedHostLoader(final Path jarPath, final Path patchRoot, final ClassLoader hostParent) throws IOException {
            super(siblingUrls(jarPath), ClassLoader.getPlatformClassLoader());
            this.hostJar = new JarFile(jarPath.toFile(), false);
            this.patchRoot = patchRoot;
            this.hostParent = hostParent;
        }

        private static URL[] siblingUrls(final Path jarPath) throws IOException {
            final List<URL> urls = new ArrayList<>();
            try (var files = Files.walk(jarPath.getParent(), 2)) {
                for (final Path file : files.toList()) {
                    if (Files.isRegularFile(file) && file.toString().endsWith(JAR_SUFFIX) && !file.equals(jarPath)) {
                        urls.add(file.toUri().toURL());
                    }
                }
            }
            return urls.toArray(URL[]::new);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            final Path patchedFile = patchRoot.resolve(internal + CLASS_SUFFIX);
            if (Files.isRegularFile(patchedFile)) {
                try {
                    final byte[] bytes = Files.readAllBytes(patchedFile);
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (IOException failure) {
                    throw new ClassNotFoundException(name, failure);
                }
            }
            final JarEntry hostEntry = hostJar.getJarEntry(internal + CLASS_SUFFIX);
            if (hostEntry != null) {
                try (InputStream in = hostJar.getInputStream(hostEntry)) {
                    final byte[] bytes = in.readAllBytes();
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (IOException failure) {
                    throw new ClassNotFoundException(name, failure);
                }
            }
            try {
                return super.findClass(name);
            } catch (ClassNotFoundException ignored) {
                try {
                    return hostParent.loadClass(name);
                } catch (ClassNotFoundException absent) {
                    for (final String prefix : STUB_PREFIXES) {
                        if (name.startsWith(prefix)) {
                            final ClassWriter cw = new ClassWriter(0);
                            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
                            cw.visitEnd();
                            final byte[] stub = cw.toByteArray();
                            return defineClass(name, stub, 0, stub.length);
                        }
                    }
                    throw absent;
                }
            }
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("dev.turboism.") || name.startsWith("kotlin.")) {
                return hostParent.loadClass(name);
            }
            return super.loadClass(name, resolve);
        }

        @Override
        public void close() throws IOException {
            try {
                super.close();
            } finally {
                hostJar.close();
            }
        }
    }

    /** Loads a patched synthetic exporter under {@code -Xverify:all}. */
    public static final class SyntheticChildVerifier {
        private SyntheticChildVerifier() {}

        /**
         * Loads and links the patched synthetic exporter class under strict JVM verification.
         *
         * @param args path to the patched class file
         * @throws Exception if verification fails
         */
        public static void main(final String[] args) throws Exception {
            final byte[] patched = Files.readAllBytes(Path.of(args[0]));
            final SyntheticExporterLoader loader =
                    new SyntheticExporterLoader(patched, SyntheticChildVerifier.class.getClassLoader());
            final Class<?> defined = Class.forName(EXPORT_LOOP_CLASS.replace('/', '.'), true, loader);
            defined.getDeclaredMethods();
        }
    }

    private static final class SyntheticExporterLoader extends ClassLoader {
        private final byte[] exporterBytes;

        SyntheticExporterLoader(final byte[] exporterBytes, final ClassLoader parent) {
            super(parent);
            this.exporterBytes = exporterBytes;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            if (EXPORT_LOOP_CLASS.replace('/', '.').equals(name)) {
                return defineClass(name, exporterBytes, 0, exporterBytes.length);
            }
            if ("com.live2d.util.a.a".equals(name)) {
                final ClassWriter cw = new ClassWriter(0);
                cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/util/a/a", null, "java/lang/Object", null);
                cw.visitEnd();
                final byte[] stub = cw.toByteArray();
                return defineClass(name, stub, 0, stub.length);
            }
            return super.findClass(name);
        }
    }

    private enum SyntheticFailureMode {
        NONE,
        UNCAUGHT_EXCEPTION,
        HOST_CAUGHT_EARLY_RETURN
    }

    private record SyntheticStep(File target, byte[] bytes, SyntheticFailureMode failureMode) {}

    /** Synthetic byte sink whose {@code a(File, byte[])} call is rewritten by {@link ExportDiskWritePatcher}. */
    public static final class SyntheticByteSink {
        private int calls;

        /**
         * Records an unexpected unpatched byte-sink invocation.
         *
         * @param target destination file
         * @param bytes payload bytes
         */
        public void a(final File target, final byte[] bytes) {
            calls++;
        }

        int calls() {
            return calls;
        }
    }

    /** Thread-local hooks invoked by the synthetic exporter class during tests. */
    public static final class SyntheticExportHooks {
        private static final ThreadLocal<List<SyntheticStep>> STEPS = new ThreadLocal<>();
        private static final ThreadLocal<SyntheticByteSink> SINK = new ThreadLocal<>();
        private static final ThreadLocal<Integer> HOST_CATCHES = ThreadLocal.withInitial(() -> 0);

        private SyntheticExportHooks() {}

        static void configure(final List<SyntheticStep> steps) {
            STEPS.set(steps);
            SINK.set(new SyntheticByteSink());
            HOST_CATCHES.set(0);
        }

        static void clear() {
            STEPS.remove();
            SINK.remove();
            HOST_CATCHES.remove();
        }

        static int hostCatchCount() {
            return HOST_CATCHES.get();
        }

        static int rawSinkCalls() {
            final SyntheticByteSink sink = SINK.get();
            return sink == null ? 0 : sink.calls();
        }

        /**
         * Returns the configured synthetic export steps.
         *
         * @return list of steps for the synthetic export loop
         */
        public static List<SyntheticStep> produceItems() {
            return STEPS.get();
        }

        /**
         * Returns the synthetic byte sink for the current export run.
         *
         * @return synthetic byte sink instance
         */
        public static SyntheticByteSink byteSink() {
            return SINK.get();
        }

        /**
         * Extracts the target file from a synthetic step.
         *
         * @param item synthetic step
         * @return target file
         */
        public static File targetOf(final Object item) {
            return ((SyntheticStep) item).target();
        }

        /**
         * Extracts the payload bytes from a synthetic step.
         *
         * @param item synthetic step
         * @return payload bytes
         */
        public static byte[] bytesOf(final Object item) {
            return ((SyntheticStep) item).bytes();
        }

        /**
         * Runs the configured post-enqueue failure mode for a synthetic step.
         *
         * @param item synthetic step
         */
        public static void afterStep(final Object item) {
            final SyntheticStep step = (SyntheticStep) item;
            if (step.failureMode() == SyntheticFailureMode.UNCAUGHT_EXCEPTION) {
                throw new IllegalStateException("Simulated mid-loop failure");
            }
            if (step.failureMode() == SyntheticFailureMode.HOST_CAUGHT_EARLY_RETURN) {
                throw new IllegalArgumentException("Simulated host-caught failure");
            }
        }

        /** Records that the synthetic host catch block executed. */
        public static void recordHostCatch() {
            HOST_CATCHES.set(HOST_CATCHES.get() + 1);
        }
    }
}
