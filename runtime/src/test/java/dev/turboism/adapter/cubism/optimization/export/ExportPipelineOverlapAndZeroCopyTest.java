package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.FastPngEncoder;
import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.jar.JarFile;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Verifies the zero-copy PNG handoff and the speculative clean-atlas pre-start of runtime export.
 *
 * <p>Covers the two bytecode rewrites on every reviewed Cubism release plus the page handoff and the
 * speculative-page acceptance rules that decide whether prepared work may replace a page render.</p>
 */
final class ExportPipelineOverlapAndZeroCopyTest {

    private static final int EXPECTED_TOTAL_JARS = 21;
    private static final long VERIFY_TIMEOUT_SECONDS = 120L;
    private static final String JAR_NAME = "Live2D_Cubism.jar";
    private static final String CLASS_SUFFIX = ".class";
    private static final String VERSION_5305 = "5.3.05";
    private static final String REF_PROPERTY = "turboism.test.cubismRefDir";
    private static final String REF_ENV = "TURBOISM_CUBISM_REF";
    private static final String ARTIFACTS_DIR_NAME = "cubism-host-artifacts";
    private static final String REFERENCE_5305_SUBPATH =
            "proton/pfx/drive_c/Program Files/Live2D Cubism 5.3/app/lib/" + JAR_NAME;
    private static final String PAGE_LOOP_CLASS = "com/live2d/cubism/doc/model/exporter/b$a";
    private static final String MODEL_EXPORTER_CLASS = "com/live2d/cubism/doc/model/exporter/b";
    private static final String HELPER_INTERNAL = Type.getInternalName(FastPngExporter.class);
    private static final String PAGE_PNG_METHOD = "writeExportPagePng";
    private static final String FINISH_BYTES_METHOD = "finishPngByteArray";
    private static final String ENTER_METHOD = "enterAndPrepare";
    private static final String PRESTART_METHOD = "prestartFromSourceModel";
    private static final String CANCEL_SPECULATIVE_METHOD = "cancelSpeculative";
    private static final String WRITE_PNG_METHOD = "writeImageAsPng";
    private static final String TO_BYTE_ARRAY_METHOD = "toByteArray";
    private static final String TO_MOC_SETTING_METHOD = "toMocSetting";
    private static final String MODEL_SOURCE_INTERNAL = "com/live2d/cubism/doc/model/CModelSource";
    private static final String PROGRESS_INTERNAL = "com/live2d/util/a/a";
    private static final String MOC_SETTING_INTERNAL = "com/live2d/cubism/doc/model/exporter/CMocExportSetting";
    private static final String WRITABLE_IMAGE_INTERNAL = "com/live2d/graphics/CWritableImage";
    private static final String IMAGE_RESOURCE_INTERNAL = "com/live2d/graphics/CImageResource";
    private static final String CIMAGE_INTERNAL = "com/live2d/graphics/CImage";
    private static final String DIALOG_SETTING_INTERNAL =
            "com/live2d/cubism/doc/model/exporter/CModelExportSettingDialogData";
    private static final String CONTROLLABLE_SOURCE_INTERNAL =
            "com/live2d/cubism/doc/model/ACParameterControllableSource";
    private static final String GUID_INTERNAL = "com/live2d/type/Guid";
    private static final String BYTE_ARRAY_STREAM_INTERNAL = "java/io/ByteArrayOutputStream";
    private static final long TEST_LATCH_TIMEOUT_SECONDS = 10L;
    private static final String CHILD_VERIFIER_CLASS =
            "dev.turboism.adapter.cubism.optimization.export.RuntimeExportRealHostPatchVerificationTest"
                    + "$ChildVerifier";
    private static final int PAGE_IMAGE_SIDE = 4;
    private static final int OPAQUE_WHITE = 0xFFFFFFFF;
    private static final int OPAQUE_GREEN = 0xFF00FF00;

    @Test
    @ReviewedCubismArtifactTest
    void pageLoopPatchReplacesBothHandoffCallSitesOnAll21Releases(@TempDir final Path tempDir) throws Exception {
        final Map<String, Path> releaseJars = discoverAll21ReleaseJars();
        Assumptions.assumeTrue(
                releaseJars.size() == EXPECTED_TOTAL_JARS,
                "Expected 21 local Cubism host JARs, found " + releaseJars.size());

        final List<String> manifestLines = new ArrayList<>();
        for (final Map.Entry<String, Path> release : releaseJars.entrySet()) {
            final String version = release.getKey();
            final byte[] raw = readClass(release.getValue(), PAGE_LOOP_CLASS);
            final byte[] patched = PngExportPatcher.patch(raw);

            assertNotNull(patched, version + " did not patch exporter/b$a");
            assertNull(PngExportPatcher.patch(patched), version + " exporter/b$a patch is not idempotent");

            final PageLoopCalls calls = scanPageLoop(patched);
            assertEquals(0, calls.rawPageWrites, version + " kept the stream page write: " + calls);
            assertEquals(0, calls.rawPageHandoffs, version + " kept the stream byte copy: " + calls);
            assertTrue(calls.pageWrites > 0, version + " lost the prepared page handoff: " + calls);
            assertEquals(calls.pageWrites, calls.pageHandoffs, version + " mismatched page handoff sites: " + calls);
            assertEquals(1, calls.enterCalls, version + " unexpected enterAndPrepare count: " + calls);
            assertEquals(2, calls.exitCalls, version + " exit must cover the return and throw paths: " + calls);

            writePatchedClass(tempDir, version, PAGE_LOOP_CLASS, patched);
            manifestLines.add(manifestLine(version, release.getValue(), tempDir, PAGE_LOOP_CLASS));
        }

        assertStrictlyVerifiable(tempDir.resolve("page-loop-manifest.tsv"), manifestLines);
    }

    @Test
    @ReviewedCubismArtifactTest
    void modelExporterPatchStartsSpeculativePageWorkOnAll21Releases(@TempDir final Path tempDir) throws Exception {
        final Map<String, Path> releaseJars = discoverAll21ReleaseJars();
        Assumptions.assumeTrue(
                releaseJars.size() == EXPECTED_TOTAL_JARS,
                "Expected 21 local Cubism host JARs, found " + releaseJars.size());

        final List<String> manifestLines = new ArrayList<>();
        for (final Map.Entry<String, Path> release : releaseJars.entrySet()) {
            final String version = release.getKey();
            final byte[] raw = readClass(release.getValue(), MODEL_EXPORTER_CLASS);
            final byte[] patched = PngExportPatcher.patchModelExporter(raw);

            assertNotNull(patched, version + " did not patch exporter/b");
            assertNull(PngExportPatcher.patchModelExporter(patched), version + " exporter/b patch is not idempotent");

            final ModelEntryCalls calls = scanModelExporter(patched);
            assertEquals(1, calls.prestartCalls, version + " unexpected prestart count: " + calls);
            assertTrue(calls.prestartBeforeMoc, version + " prestart runs after the MOC3 build started: " + calls);
            assertTrue(calls.returnCount > 0, version + " missing ARETURN in exporter/b: " + calls);
            assertEquals(
                    calls.returnCount,
                    calls.cancelBeforeReturn,
                    version + " cancelSpeculative must run before every ARETURN: " + calls);
            assertEquals(1, calls.cancelBeforeThrow, version + " cancelSpeculative must run before ATHROW: " + calls);
            assertEquals(
                    calls.returnCount + 1,
                    calls.cancelCalls,
                    version + " unexpected cancelSpeculative call count: " + calls);
            assertTrue(
                    calls.catchAllHandlers > 0, version + " missing catch-all cleanup handler in exporter/b: " + calls);

            writePatchedClass(tempDir, version, MODEL_EXPORTER_CLASS, patched);
            manifestLines.add(manifestLine(version, release.getValue(), tempDir, MODEL_EXPORTER_CLASS));
        }

        assertStrictlyVerifiable(tempDir.resolve("model-exporter-manifest.tsv"), manifestLines);
    }

    @Test
    void preparedPageReachesExportAsPageArrayWithoutStreamCopy() throws Exception {
        final byte[] firstPage = pageBytes("first-page");
        final byte[] secondPage = pageBytes("second-page");
        installPreparedPages(firstPage, secondPage);
        try {
            assertTrue(FastPngExporter.isCurrentPagePrepared());

            final ByteArrayOutputStream firstStream = new ByteArrayOutputStream();
            FastPngExporter.writeExportPagePng(null, firstStream);
            assertArrayEquals(firstPage, FastPngExporter.finishPngByteArray(firstStream));
            assertEquals(0, firstStream.size(), "prepared page entered the export stream");

            final ByteArrayOutputStream secondStream = new ByteArrayOutputStream();
            FastPngExporter.writeExportPagePng(null, secondStream);
            assertArrayEquals(secondPage, FastPngExporter.finishPngByteArray(secondStream));
            assertEquals(0, secondStream.size(), "prepared page entered the export stream");
            assertFalse(FastPngExporter.isCurrentPagePrepared());

            final ByteArrayOutputStream fallbackStream = new ByteArrayOutputStream();
            fallbackStream.write(pageBytes("host-encoded"));
            assertArrayEquals(pageBytes("host-encoded"), FastPngExporter.finishPngByteArray(fallbackStream));
        } finally {
            FastPngExporter.exit();
        }
        assertFalse(FastPngExporter.isCurrentPagePrepared(), "exit retained prepared page state");
    }

    @Test
    void speculativePagesAreAcceptedOnlyForIdenticalImagesAndSettings() {
        final BufferedImage first = solidPage(OPAQUE_WHITE);
        final BufferedImage second = solidPage(OPAQUE_GREEN);
        final byte[][] rendered = {pageBytes("speculative-first"), pageBytes("speculative-second")};
        final FastPngExporter.SpeculativeBatch batch = new FastPngExporter.SpeculativeBatch(
                new BufferedImage[] {first, second}, 2, true, completedPages(rendered));

        assertTrue(batch.matches(new BufferedImage[] {first, second}, 2, true));
        assertFalse(batch.matches(new BufferedImage[] {first, second}, 1, true), "scale change was accepted");
        assertFalse(batch.matches(new BufferedImage[] {first, second}, 2, false), "edge change was accepted");
        assertFalse(
                batch.matches(new BufferedImage[] {first, solidPage(OPAQUE_WHITE)}, 2, true),
                "equal pixels with a different image instance were accepted");
        assertFalse(batch.matches(new BufferedImage[] {first}, 2, true), "page count change was accepted");

        assertArrayEquals(rendered[1], batch.tryJoin()[1]);

        final CompletableFuture<byte[]> failedPage = new CompletableFuture<>();
        failedPage.completeExceptionally(new IllegalStateException("speculative page failed"));
        final FastPngExporter.SpeculativeBatch failing = new FastPngExporter.SpeculativeBatch(
                new BufferedImage[] {first, second},
                2,
                true,
                List.of(CompletableFuture.completedFuture(rendered[0]), failedPage));
        assertNull(failing.tryJoin(), "failed speculative page must fall back to an inline render");
    }

    @Test
    void speculativeStartStaysInertForUnresolvableHostShapes() {
        assertDoesNotThrow(() -> FastPngExporter.prestartFromSourceModel(null, null));
        assertDoesNotThrow(() -> FastPngExporter.prestartFromSourceModel(new Object(), new Object()));
        assertDoesNotThrow(() -> FastPngExporter.enterAndPrepare(null, 2, true));
        assertDoesNotThrow(FastPngExporter::exit);
        assertFalse(FastPngExporter.isCurrentPagePrepared());
    }

    @Test
    void patchedModelExporterCancelsSpeculativeBatchOnEarlyReturn() throws Exception {
        final SyntheticModelExporter exporter = loadPatchedSyntheticModelExporter();
        final CompletableFuture<byte[]> pendingPage = new CompletableFuture<>();
        try {
            final Object result = exporter.invoke(() -> {
                installSpeculativeBatch(pendingPage);
                return null;
            });
            assertNull(result);
            assertNull(speculativeBatch().get(), "early return must clear SPECULATIVE_BATCH");
            assertTrue(pendingPage.isCancelled(), "early return must cancel pending speculative futures");
        } finally {
            FastPngExporter.exit();
        }
    }

    @Test
    void patchedModelExporterCancelsSpeculativeBatchOnThrownException() throws Exception {
        final SyntheticModelExporter exporter = loadPatchedSyntheticModelExporter();
        final CompletableFuture<byte[]> pendingPage = new CompletableFuture<>();
        final IllegalStateException failure = new IllegalStateException("moc3 build failed");
        try {
            final IllegalStateException thrown = assertThrows(
                    IllegalStateException.class,
                    () -> exporter.invoke(() -> {
                        installSpeculativeBatch(pendingPage);
                        throw failure;
                    }));
            assertSame(failure, thrown);
            assertNull(speculativeBatch().get(), "exception path must clear SPECULATIVE_BATCH");
            assertTrue(pendingPage.isCancelled(), "exception path must cancel pending speculative futures");
        } finally {
            FastPngExporter.exit();
        }
    }

    @Test
    void patchedModelExporterPreservesNormalSpeculativeHandoff() throws Exception {
        final SyntheticModelExporter exporter = loadPatchedSyntheticModelExporter();
        final byte[] encoded = pageBytes("speculative-handoff");
        final CompletableFuture<byte[]> completedPage = CompletableFuture.completedFuture(encoded);
        try {
            final Object result = exporter.invoke(() -> {
                installSpeculativeBatch(completedPage);
                final FastPngExporter.SpeculativeBatch batch =
                        speculativeBatch().get();
                speculativeBatch().remove();
                return batch == null ? null : batch.tryJoin();
            });
            final byte[][] joined = (byte[][]) result;
            assertNotNull(joined);
            assertArrayEquals(encoded, joined[0]);
            assertFalse(completedPage.isCancelled(), "consumed speculative future must not be cancelled");
            assertNull(speculativeBatch().get());
        } finally {
            FastPngExporter.exit();
        }
    }

    @Test
    void patchedModelExporterCleanupPreservesOuterActiveBatch() throws Exception {
        final SyntheticModelExporter exporter = loadPatchedSyntheticModelExporter();
        final byte[] outerPage = pageBytes("outer-active-page");
        installPreparedPages(outerPage);
        final FastPngExporter.PreparedBatch outerBatch = activeBatch().get();
        try {
            final CompletableFuture<byte[]> earlyReturnPage = new CompletableFuture<>();
            assertNull(exporter.invoke(() -> {
                installSpeculativeBatch(earlyReturnPage);
                return null;
            }));
            assertNull(speculativeBatch().get());
            assertTrue(earlyReturnPage.isCancelled());
            assertSame(outerBatch, activeBatch().get(), "early return must not clear outer ACTIVE_BATCH");
            assertTrue(FastPngExporter.isCurrentPagePrepared());

            final CompletableFuture<byte[]> thrownPage = new CompletableFuture<>();
            assertThrows(
                    IllegalStateException.class,
                    () -> exporter.invoke(() -> {
                        installSpeculativeBatch(thrownPage);
                        throw new IllegalStateException("nested export failed");
                    }));
            assertNull(speculativeBatch().get());
            assertTrue(thrownPage.isCancelled());
            assertSame(outerBatch, activeBatch().get(), "exception cleanup must not clear outer ACTIVE_BATCH");
            assertTrue(FastPngExporter.isCurrentPagePrepared());
        } finally {
            FastPngExporter.exit();
        }
        assertNull(activeBatch().get());
    }

    @Test
    @ReviewedCubismArtifactTest
    void imageResourceGetImageUsesInstanceSynchronizationOnAll21Releases() throws Exception {
        final Map<String, Path> releaseJars = discoverAll21ReleaseJars();
        Assumptions.assumeTrue(
                releaseJars.size() == EXPECTED_TOTAL_JARS,
                "Expected 21 local Cubism host JARs, found " + releaseJars.size());

        for (final Map.Entry<String, Path> release : releaseJars.entrySet()) {
            final String version = release.getKey();
            final byte[] raw = readClass(release.getValue(), IMAGE_RESOURCE_INTERNAL);
            final AtomicBoolean getImageDelegatesToExe = new AtomicBoolean();
            final AtomicBoolean getImageExeFound = new AtomicBoolean();
            final AtomicBoolean getImageExeInstanceSynchronized = new AtomicBoolean();

            new ClassReader(raw)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(
                                        final int access,
                                        final String name,
                                        final String desc,
                                        final String sig,
                                        final String[] ex) {
                                    if ("getImage".equals(name)
                                            && ("()L" + WRITABLE_IMAGE_INTERNAL + ";").equals(desc)) {
                                        assertEquals(
                                                0,
                                                access & Opcodes.ACC_STATIC,
                                                version + " CImageResource.getImage must be an instance method");
                                        return new MethodVisitor(Opcodes.ASM9) {
                                            @Override
                                            public void visitMethodInsn(
                                                    final int opcode,
                                                    final String owner,
                                                    final String mName,
                                                    final String mDesc,
                                                    final boolean itf) {
                                                if (IMAGE_RESOURCE_INTERNAL.equals(owner)
                                                        && "getImage_exe".equals(mName)
                                                        && ("()L" + WRITABLE_IMAGE_INTERNAL + ";").equals(mDesc)) {
                                                    getImageDelegatesToExe.set(true);
                                                }
                                            }
                                        };
                                    }
                                    if ("getImage_exe".equals(name)
                                            && ("()L" + WRITABLE_IMAGE_INTERNAL + ";").equals(desc)) {
                                        getImageExeFound.set(true);
                                        final boolean isSynchronized = (access & Opcodes.ACC_SYNCHRONIZED) != 0;
                                        final boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
                                        getImageExeInstanceSynchronized.set(isSynchronized && !isStatic);
                                    }
                                    return null;
                                }
                            },
                            ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);

            assertTrue(
                    getImageDelegatesToExe.get(),
                    version + " CImageResource.getImage() must delegate to getImage_exe()");
            assertTrue(getImageExeFound.get(), version + " CImageResource.getImage_exe() missing");
            assertTrue(
                    getImageExeInstanceSynchronized.get(),
                    version + " CImageResource.getImage_exe() must be instance-synchronized (not static)");
        }
    }

    @Test
    void endToEndPipelineOverlapsDecodeAndEncodeAcrossWorkersOnSpeculativeMiss() throws Exception {
        final SyntheticHostFixture host = SyntheticHostFixture.create();
        final ThreadPoolExecutor pool =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-png-overlap"));
        final CountDownLatch page0EnteredEncode = new CountDownLatch(1);
        final CountDownLatch page1EnteredDecode = new CountDownLatch(1);
        final Set<String> workerThreads = ConcurrentHashMap.newKeySet();

        final BufferedImage page0Image =
                new BufferedImage(PAGE_IMAGE_SIDE, PAGE_IMAGE_SIDE, BufferedImage.TYPE_INT_ARGB) {
                    @Override
                    public int getWidth() {
                        page0EnteredEncode.countDown();
                        return super.getWidth();
                    }
                };
        fillSolid(page0Image, OPAQUE_WHITE);
        final BufferedImage page1Image = solidPage(OPAQUE_GREEN);

        final Object res0 = host.newImageResource(() -> {
            workerThreads.add(Thread.currentThread().getName());
            return host.newWritableImage(page0Image);
        });
        final Object res1 = host.newImageResource(() -> {
            workerThreads.add(Thread.currentThread().getName());
            page1EnteredDecode.countDown();
            try {
                assertTrue(
                        page0EnteredEncode.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                        "Page 0 must enter PNG encoding while Page 1 is still decoding (no global decode barrier)");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            return host.newWritableImage(page1Image);
        });

        final Object exportPack = host.newExportPack(List.of(res0, res1), false);
        try {
            FastPngExporter.enterAndPrepare(exportPack, 1, true, pool);
            assertTrue(
                    page1EnteredDecode.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "Page 1 decode never started");
            assertEquals(2, workerThreads.size(), "Both pages must decode on distinct worker threads");
            assertFalse(
                    workerThreads.contains(Thread.currentThread().getName()),
                    "Speculative-miss multi-page decode must not run on the export calling thread");

            assertTrue(FastPngExporter.isCurrentPagePrepared());
            assertArrayEquals(
                    FastPngExporter.renderAndEncodePage(page0Image, 1, false),
                    FastPngExporter.tryTakePreparedPngBytes());
            assertTrue(FastPngExporter.isCurrentPagePrepared());
            assertArrayEquals(
                    FastPngExporter.renderAndEncodePage(page1Image, 1, false),
                    FastPngExporter.tryTakePreparedPngBytes());
            assertFalse(FastPngExporter.isCurrentPagePrepared());
        } finally {
            FastPngExporter.exit();
            pool.shutdownNow();
        }
    }

    @Test
    void duplicateImageResourcesAreDeduplicatedWithinBatch() throws Exception {
        final SyntheticHostFixture host = SyntheticHostFixture.create();
        final ThreadPoolExecutor pool =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-png-dedupe"));
        final AtomicInteger sharedDecodeCalls = new AtomicInteger();
        final AtomicInteger uniqueDecodeCalls = new AtomicInteger();
        final BufferedImage sharedImage = solidPage(OPAQUE_WHITE);
        final BufferedImage uniqueImage = solidPage(OPAQUE_GREEN);

        final Object sharedResource = host.newImageResource(() -> {
            sharedDecodeCalls.incrementAndGet();
            return host.newWritableImage(sharedImage);
        });
        final Object uniqueResource = host.newImageResource(() -> {
            uniqueDecodeCalls.incrementAndGet();
            return host.newWritableImage(uniqueImage);
        });

        final Object exportPack = host.newExportPack(List.of(sharedResource, sharedResource, uniqueResource), true);
        try {
            FastPngExporter.enterAndPrepare(exportPack, 2, true, pool);
            assertEquals(1, sharedDecodeCalls.get(), "Duplicate CImageResource must only be decoded once");
            assertEquals(1, uniqueDecodeCalls.get(), "Distinct CImageResource must be decoded once");

            final byte[] expectedShared = FastPngExporter.renderAndEncodePage(sharedImage, 2, true);
            final byte[] expectedUnique = FastPngExporter.renderAndEncodePage(uniqueImage, 2, true);
            assertArrayEquals(expectedShared, FastPngExporter.tryTakePreparedPngBytes());
            assertArrayEquals(expectedShared, FastPngExporter.tryTakePreparedPngBytes());
            assertArrayEquals(expectedUnique, FastPngExporter.tryTakePreparedPngBytes());
            assertFalse(FastPngExporter.isCurrentPagePrepared());
        } finally {
            FastPngExporter.exit();
            pool.shutdownNow();
        }
    }

    @Test
    void singlePageExportRunsInlineWithoutSubmittingToExecutor() throws Exception {
        final SyntheticHostFixture host = SyntheticHostFixture.create();
        final AtomicInteger submissions = new AtomicInteger();
        final ExecutorService rejectingExecutor = new AbstractExecutorService() {
            @Override
            public void shutdown() {}

            @Override
            public List<Runnable> shutdownNow() {
                return List.of();
            }

            @Override
            public boolean isShutdown() {
                return false;
            }

            @Override
            public boolean isTerminated() {
                return false;
            }

            @Override
            public boolean awaitTermination(final long timeout, final TimeUnit unit) {
                return true;
            }

            @Override
            public void execute(final Runnable command) {
                submissions.incrementAndGet();
                throw new RejectedExecutionException("Single-page fast path must not submit to executor");
            }
        };

        final BufferedImage singleImage = solidPage(OPAQUE_WHITE);
        final Object res = host.newImageResource(() -> host.newWritableImage(singleImage));
        final Object exportPack = host.newExportPack(List.of(res), false);
        try {
            FastPngExporter.enterAndPrepare(exportPack, 1, true, rejectingExecutor);
            assertEquals(0, submissions.get(), "Single-page export must stay inline");
            assertTrue(FastPngExporter.isCurrentPagePrepared());

            final ByteArrayOutputStream stream = new ByteArrayOutputStream();
            FastPngExporter.writeExportPagePng(null, stream);
            assertArrayEquals(
                    FastPngExporter.renderAndEncodePage(singleImage, 1, false),
                    FastPngExporter.finishPngByteArray(stream));
            assertEquals(0, stream.size(), "Prepared single page must use zero-copy handoff");
        } finally {
            FastPngExporter.exit();
        }
    }

    @Test
    void decodeExceptionCancelsSiblingFuturesAndFallsBackCleanly() throws Exception {
        final SyntheticHostFixture host = SyntheticHostFixture.create();
        final ThreadPoolExecutor backing =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-png-decode-fail"));
        final RecordingExecutor executor = new RecordingExecutor(backing, Integer.MAX_VALUE);
        final CountDownLatch siblingStarted = new CountDownLatch(1);
        final CountDownLatch siblingInterrupted = new CountDownLatch(1);
        final CountDownLatch releaseSibling = new CountDownLatch(1);

        final Object failingResource = host.newImageResource(() -> {
            try {
                siblingStarted.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("simulated decode failure");
        });
        final Object blockingResource = host.newImageResource(() -> {
            siblingStarted.countDown();
            try {
                releaseSibling.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                siblingInterrupted.countDown();
                Thread.currentThread().interrupt();
            }
            return host.newWritableImage(solidPage(OPAQUE_GREEN));
        });

        final Object exportPack = host.newExportPack(List.of(failingResource, blockingResource), false);
        try {
            FastPngExporter.enterAndPrepare(exportPack, 1, true, executor);
            assertFalse(FastPngExporter.isCurrentPagePrepared(), "Decode failure must fall back to host path");
            assertEquals(2, executor.submittedFutures.size());
            assertTrue(
                    executor.submittedFutures.get(1).isCancelled(),
                    "Sibling future must be cancelled when a page decode fails");
            assertTrue(
                    siblingInterrupted.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "Cancelled sibling worker must receive interruption");
        } finally {
            releaseSibling.countDown();
            FastPngExporter.exit();
            backing.shutdownNow();
        }
    }

    @Test
    void encodeExceptionCancelsSiblingFuturesAndFallsBackCleanly() throws Exception {
        final SyntheticHostFixture host = SyntheticHostFixture.create();
        final ThreadPoolExecutor backing =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-png-encode-fail"));
        final RecordingExecutor executor = new RecordingExecutor(backing, Integer.MAX_VALUE);
        final CountDownLatch siblingStarted = new CountDownLatch(1);
        final CountDownLatch siblingInterrupted = new CountDownLatch(1);
        final CountDownLatch releaseSibling = new CountDownLatch(1);

        final BufferedImage failingEncodeImage =
                new BufferedImage(PAGE_IMAGE_SIDE, PAGE_IMAGE_SIDE, BufferedImage.TYPE_INT_ARGB) {
                    @Override
                    public int getWidth() {
                        try {
                            siblingStarted.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        throw new IllegalStateException("simulated encode failure");
                    }
                };

        final Object failingResource = host.newImageResource(() -> host.newWritableImage(failingEncodeImage));
        final Object blockingResource = host.newImageResource(() -> {
            siblingStarted.countDown();
            try {
                releaseSibling.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                siblingInterrupted.countDown();
                Thread.currentThread().interrupt();
            }
            return host.newWritableImage(solidPage(OPAQUE_GREEN));
        });

        final Object exportPack = host.newExportPack(List.of(failingResource, blockingResource), false);
        try {
            FastPngExporter.enterAndPrepare(exportPack, 1, true, executor);
            assertFalse(FastPngExporter.isCurrentPagePrepared(), "Encode failure must fall back to host path");
            assertEquals(2, executor.submittedFutures.size());
            assertTrue(
                    executor.submittedFutures.get(1).isCancelled(),
                    "Sibling future must be cancelled when a page encode fails");
            assertTrue(
                    siblingInterrupted.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "Cancelled sibling worker must receive interruption");
        } finally {
            releaseSibling.countDown();
            FastPngExporter.exit();
            backing.shutdownNow();
        }
    }

    @Test
    void rejectedExecutionMidSubmissionCancelsPreviousFuturesAndFallsBackCleanly() throws Exception {
        final SyntheticHostFixture host = SyntheticHostFixture.create();
        final ThreadPoolExecutor backing =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-png-reject"));
        final RecordingExecutor executor = new RecordingExecutor(backing, 1);
        final CountDownLatch firstStarted = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);

        final Object firstResource = host.newImageResource(() -> {
            firstStarted.countDown();
            try {
                releaseFirst.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return host.newWritableImage(solidPage(OPAQUE_WHITE));
        });
        final Object secondResource = host.newImageResource(() -> host.newWritableImage(solidPage(OPAQUE_GREEN)));

        final Object exportPack = host.newExportPack(List.of(firstResource, secondResource), false);
        try {
            FastPngExporter.enterAndPrepare(exportPack, 1, true, executor);
            assertFalse(FastPngExporter.isCurrentPagePrepared(), "RejectedExecutionException must fall back cleanly");
            assertEquals(1, executor.submittedFutures.size());
            assertTrue(
                    executor.submittedFutures.get(0).isCancelled(),
                    "Previously submitted future must be cancelled when a later submission is rejected");
        } finally {
            releaseFirst.countDown();
            FastPngExporter.exit();
            backing.shutdownNow();
        }
    }

    @Test
    void interruptedExportThreadCancelsAllFuturesRestoresInterruptFlagAndFallsBack() throws Exception {
        final SyntheticHostFixture host = SyntheticHostFixture.create();
        final ThreadPoolExecutor backing =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-png-interrupt"));
        final RecordingExecutor executor = new RecordingExecutor(backing, Integer.MAX_VALUE);
        final CountDownLatch workersStarted = new CountDownLatch(2);
        final CountDownLatch releaseWorkers = new CountDownLatch(1);

        final Supplier<Object> blockingDecode = () -> {
            workersStarted.countDown();
            try {
                releaseWorkers.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return host.newWritableImage(solidPage(OPAQUE_WHITE));
        };
        final Object res0 = host.newImageResource(blockingDecode);
        final Object res1 = host.newImageResource(blockingDecode);
        final Object exportPack = host.newExportPack(List.of(res0, res1), false);

        final Thread exportThread = Thread.currentThread();
        final Thread interrupter = new Thread(() -> {
            try {
                if (workersStarted.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    exportThread.interrupt();
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        interrupter.setDaemon(true);
        interrupter.start();

        try {
            FastPngExporter.enterAndPrepare(exportPack, 1, true, executor);
            assertTrue(
                    Thread.currentThread().isInterrupted(),
                    "Export thread interrupt flag must be restored after InterruptedException");
            assertFalse(FastPngExporter.isCurrentPagePrepared(), "Interrupted export must fall back cleanly");
            assertEquals(2, executor.submittedFutures.size());
            for (final Future<?> future : executor.submittedFutures) {
                assertTrue(future.isCancelled(), "All incomplete futures must be cancelled on interruption");
            }
        } finally {
            Thread.interrupted();
            releaseWorkers.countDown();
            interrupter.join(TimeUnit.SECONDS.toMillis(TEST_LATCH_TIMEOUT_SECONDS));
            FastPngExporter.exit();
            backing.shutdownNow();
        }
    }

    @Test
    void prestartFromSourceModelCancelsSubmittedFuturesAndClearsSpeculativeBatchOnRejection() throws Exception {
        final SyntheticHostFixture host = SyntheticHostFixture.create();
        final ThreadPoolExecutor backing =
                RuntimeThreads.fixedLane(1, 16, RuntimeThreads.daemonThreads("test-png-prestart-reject"));
        final CountDownLatch blockerStarted = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);
        backing.execute(() -> {
            blockerStarted.countDown();
            try {
                releaseBlocker.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(blockerStarted.await(TEST_LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS));

        final RecordingExecutor executor = new RecordingExecutor(backing, 1);
        final BufferedImage page0 = solidPage(OPAQUE_WHITE);
        final BufferedImage page1 = solidPage(OPAQUE_GREEN);
        final Object sourceModel = host.newCleanSourceModel(List.of(page0, page1));
        final Object exportManager = host.newExportManager(1, false);

        try {
            FastPngExporter.prestartFromSourceModel(sourceModel, exportManager, executor);
            assertNull(speculativeBatch().get(), "SPECULATIVE_BATCH must stay empty when submission is rejected");
            assertEquals(1, executor.submittedFutures.size());
            assertTrue(
                    executor.submittedFutures.get(0).isCancelled(),
                    "Earlier speculative future must be cancelled when a subsequent submission is rejected");
        } finally {
            releaseBlocker.countDown();
            FastPngExporter.exit();
            backing.shutdownNow();
        }
    }

    @Test
    void speculativeHitAndMissPreserveExactByteParityAcrossScaleAndEdgeCombinations() throws Exception {
        final SyntheticHostFixture host = SyntheticHostFixture.create();
        final ThreadPoolExecutor pool =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-png-parity"));
        final BufferedImage page0 = gradientPage(0x10);
        final BufferedImage page1 = gradientPage(0x70);

        try {
            for (final int scale : new int[] {1, 2}) {
                for (final boolean extendEdge : new boolean[] {false, true}) {
                    final byte[] expected0 = FastPngExporter.renderAndEncodePage(page0, scale, extendEdge);
                    final byte[] expected1 = FastPngExporter.renderAndEncodePage(page1, scale, extendEdge);

                    // 1. Speculative hit path
                    final Object sourceModel = host.newCleanSourceModel(List.of(page0, page1));
                    final Object exportManager = host.newExportManager(scale, extendEdge);
                    FastPngExporter.prestartFromSourceModel(sourceModel, exportManager, pool);
                    assertNotNull(speculativeBatch().get(), "Speculative batch should be armed");

                    final Object hitPack = host.newExportPack(
                            List.of(
                                    host.newImageResource(() -> host.newWritableImage(page0)),
                                    host.newImageResource(() -> host.newWritableImage(page1))),
                            extendEdge);
                    FastPngExporter.enterAndPrepare(hitPack, scale, true, pool);
                    final ByteArrayOutputStream hitStream0 = new ByteArrayOutputStream();
                    FastPngExporter.writeExportPagePng(null, hitStream0);
                    assertArrayEquals(expected0, FastPngExporter.finishPngByteArray(hitStream0));
                    assertEquals(0, hitStream0.size());
                    final ByteArrayOutputStream hitStream1 = new ByteArrayOutputStream();
                    FastPngExporter.writeExportPagePng(null, hitStream1);
                    assertArrayEquals(expected1, FastPngExporter.finishPngByteArray(hitStream1));
                    assertEquals(0, hitStream1.size());
                    FastPngExporter.exit();

                    // 2. Speculative miss path (mismatched setting cancels speculative and renders end-to-end)
                    final CompletableFuture<byte[]> staleFuture = new CompletableFuture<>();
                    speculativeBatch()
                            .set(new FastPngExporter.SpeculativeBatch(
                                    new BufferedImage[] {page0, page1},
                                    scale,
                                    !extendEdge,
                                    List.of(staleFuture, staleFuture)));
                    final Object missPack = host.newExportPack(
                            List.of(
                                    host.newImageResource(() -> host.newWritableImage(page0)),
                                    host.newImageResource(() -> host.newWritableImage(page1))),
                            extendEdge);
                    FastPngExporter.enterAndPrepare(missPack, scale, true, pool);
                    assertTrue(staleFuture.isCancelled(), "Mismatched speculative batch must be cancelled");
                    final ByteArrayOutputStream missStream0 = new ByteArrayOutputStream();
                    FastPngExporter.writeExportPagePng(null, missStream0);
                    assertArrayEquals(expected0, FastPngExporter.finishPngByteArray(missStream0));
                    assertEquals(0, missStream0.size());
                    final ByteArrayOutputStream missStream1 = new ByteArrayOutputStream();
                    FastPngExporter.writeExportPagePng(null, missStream1);
                    assertArrayEquals(expected1, FastPngExporter.finishPngByteArray(missStream1));
                    assertEquals(0, missStream1.size());
                    FastPngExporter.exit();
                }
            }
        } finally {
            FastPngExporter.exit();
            pool.shutdownNow();
        }
    }

    @Test
    void multiPageExportSkipsStripLaneWhileSinglePageKeepsInnerParallelism() throws Exception {
        final SyntheticHostFixture host = SyntheticHostFixture.create();
        final ThreadPoolExecutor pool =
                RuntimeThreads.fixedLane(2, 16, RuntimeThreads.daemonThreads("test-png-adaptive"));
        final int largeSide = 1024;
        final BufferedImage page0 = largeGradientPage(largeSide, 0x20);
        final BufferedImage page1 = largeGradientPage(largeSide, 0x80);

        try {
            // 1. Multi-page enterAndPrepare (2 distinct 1024x1024 pages): STRIP_LANE delta must stay 0.
            final long stripBeforeMultiEnter = stripLaneTaskCount();
            final Object multiPack = host.newExportPack(
                    List.of(
                            host.newImageResource(() -> host.newWritableImage(page0)),
                            host.newImageResource(() -> host.newWritableImage(page1))),
                    true);
            FastPngExporter.enterAndPrepare(multiPack, 1, true, pool);
            final byte[] multiPng0 = FastPngExporter.tryTakePreparedPngBytes();
            final byte[] multiPng1 = FastPngExporter.tryTakePreparedPngBytes();
            assertNotNull(multiPng0);
            assertNotNull(multiPng1);
            assertEquals(
                    stripBeforeMultiEnter,
                    stripLaneTaskCount(),
                    "Multi-page enterAndPrepare must not submit nested strip tasks to STRIP_LANE");
            FastPngExporter.exit();

            // 2. Multi-page prestartFromSourceModel + speculative hit: STRIP_LANE delta must stay 0.
            final long stripBeforeMultiPrestart = stripLaneTaskCount();
            final Object multiSourceModel = host.newCleanSourceModel(List.of(page0, page1));
            final Object multiManager = host.newExportManager(1, true);
            FastPngExporter.prestartFromSourceModel(multiSourceModel, multiManager, pool);
            final Object multiHitPack = host.newExportPack(
                    List.of(
                            host.newImageResource(() -> host.newWritableImage(page0)),
                            host.newImageResource(() -> host.newWritableImage(page1))),
                    true);
            FastPngExporter.enterAndPrepare(multiHitPack, 1, true, pool);
            final byte[] specMultiPng0 = FastPngExporter.tryTakePreparedPngBytes();
            final byte[] specMultiPng1 = FastPngExporter.tryTakePreparedPngBytes();
            assertArrayEquals(multiPng0, specMultiPng0);
            assertArrayEquals(multiPng1, specMultiPng1);
            assertEquals(
                    stripBeforeMultiPrestart,
                    stripLaneTaskCount(),
                    "Multi-page prestartFromSourceModel must not submit nested strip tasks to STRIP_LANE");
            FastPngExporter.exit();

            // 3. Single-page large enterAndPrepare: keeps inner STRIP_LANE parallelism and exact pixel parity.
            final long stripBeforeSingleEnter = stripLaneTaskCount();
            final Object singlePack =
                    host.newExportPack(List.of(host.newImageResource(() -> host.newWritableImage(page0))), true);
            FastPngExporter.enterAndPrepare(singlePack, 1, true, pool);
            final byte[] singlePng = FastPngExporter.tryTakePreparedPngBytes();
            assertNotNull(singlePng);
            if (Runtime.getRuntime().availableProcessors() > 1) {
                assertTrue(
                        stripLaneTaskCount() > stripBeforeSingleEnter,
                        "Single-page large enterAndPrepare must retain STRIP_LANE parallelism");
            }
            assertDecodedPixelsEqual(multiPng0, singlePng, largeSide, largeSide);
            FastPngExporter.exit();

            // 4. Single-page large prestartFromSourceModel: keeps inner STRIP_LANE parallelism.
            final long stripBeforeSinglePrestart = stripLaneTaskCount();
            final Object singleSourceModel = host.newCleanSourceModel(List.of(page0));
            final Object singleManager = host.newExportManager(1, true);
            FastPngExporter.prestartFromSourceModel(singleSourceModel, singleManager, pool);
            final Object singleHitPack =
                    host.newExportPack(List.of(host.newImageResource(() -> host.newWritableImage(page0))), true);
            FastPngExporter.enterAndPrepare(singleHitPack, 1, true, pool);
            final byte[] specSinglePng = FastPngExporter.tryTakePreparedPngBytes();
            assertNotNull(specSinglePng);
            if (Runtime.getRuntime().availableProcessors() > 1) {
                assertTrue(
                        stripLaneTaskCount() > stripBeforeSinglePrestart,
                        "Single-page large prestartFromSourceModel must retain STRIP_LANE parallelism");
            }
            assertDecodedPixelsEqual(multiPng0, specSinglePng, largeSide, largeSide);
            FastPngExporter.exit();

            // 5. Duplicate references to a single resource (distinct page count == 1) stay inline with inner parallel.
            final long stripBeforeDupSingle = stripLaneTaskCount();
            final Object sharedRes = host.newImageResource(() -> host.newWritableImage(page0));
            final Object dupSinglePack = host.newExportPack(List.of(sharedRes, sharedRes), true);
            FastPngExporter.enterAndPrepare(dupSinglePack, 1, true, pool);
            final byte[] dupPng0 = FastPngExporter.tryTakePreparedPngBytes();
            final byte[] dupPng1 = FastPngExporter.tryTakePreparedPngBytes();
            assertSame(dupPng0, dupPng1, "Duplicate references to one page must reuse the same encoded array");
            if (Runtime.getRuntime().availableProcessors() > 1) {
                assertTrue(
                        stripLaneTaskCount() > stripBeforeDupSingle,
                        "Deduplicated single-page export must keep inner STRIP_LANE parallelism");
            }
            FastPngExporter.exit();
        } finally {
            FastPngExporter.exit();
            pool.shutdownNow();
        }
    }

    private static long stripLaneTaskCount() throws Exception {
        final Method method = FastPngEncoder.class.getDeclaredMethod("stripLaneTaskCount");
        method.setAccessible(true);
        return (long) method.invoke(null);
    }

    private static void assertDecodedPixelsEqual(
            final byte[] expectedPng, final byte[] actualPng, final int width, final int height) throws IOException {
        final BufferedImage expected = ImageIO.read(new ByteArrayInputStream(expectedPng));
        final BufferedImage actual = ImageIO.read(new ByteArrayInputStream(actualPng));
        assertNotNull(expected);
        assertNotNull(actual);
        assertArrayEquals(
                expected.getRGB(0, 0, width, height, null, 0, width),
                actual.getRGB(0, 0, width, height, null, 0, width));
    }

    private static BufferedImage largeGradientPage(final int side, final int seed) {
        final BufferedImage page = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        final int[] pixels = ((DataBufferInt) page.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < side; y++) {
            final int rowBase = y * side;
            for (int x = 0; x < side; x++) {
                final int alpha = (x < 4 || y < 4) ? 0x00 : 0xFF;
                final int r = (seed + x) & 0xFF;
                final int g = (seed + y) & 0xFF;
                final int b = (seed + x + y) & 0xFF;
                pixels[rowBase + x] = (alpha << 24) | (r << 16) | (g << 8) | b;
            }
        }
        return page;
    }

    private static void fillSolid(final BufferedImage page, final int argb) {
        for (int y = 0; y < page.getHeight(); y++) {
            for (int x = 0; x < page.getWidth(); x++) {
                page.setRGB(x, y, argb);
            }
        }
    }

    private static BufferedImage gradientPage(final int seed) {
        final BufferedImage page = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < page.getHeight(); y++) {
            for (int x = 0; x < page.getWidth(); x++) {
                final int alpha = (x == 0 || y == 0) ? 0x00 : 0xFF;
                final int r = (seed + x * 17) & 0xFF;
                final int g = (seed + y * 23) & 0xFF;
                final int b = (seed + (x + y) * 11) & 0xFF;
                page.setRGB(x, y, (alpha << 24) | (r << 16) | (g << 8) | b);
            }
        }
        return page;
    }

    private static final class RecordingExecutor extends AbstractExecutorService {
        private final ExecutorService delegate;
        private final int maxSubmissions;
        private final AtomicInteger count = new AtomicInteger();
        private final List<Future<?>> submittedFutures = new CopyOnWriteArrayList<>();

        RecordingExecutor(final ExecutorService delegate, final int maxSubmissions) {
            this.delegate = delegate;
            this.maxSubmissions = maxSubmissions;
        }

        @Override
        public <T> Future<T> submit(final Callable<T> task) {
            if (count.incrementAndGet() > maxSubmissions) {
                throw new RejectedExecutionException("Simulated pool saturation");
            }
            final Future<T> future = delegate.submit(task);
            submittedFutures.add(future);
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
            if (count.incrementAndGet() > maxSubmissions) {
                throw new RejectedExecutionException("Simulated pool saturation");
            }
            delegate.execute(command);
        }
    }

    private static final class SyntheticHostFixture {
        private static final String EXPORT_PACK_INTERNAL = "test/SyntheticExportPack";
        private static final String EXPORT_MANAGER_INTERNAL = MODEL_EXPORTER_CLASS;
        private static final String TEXTURE_MANAGER_INTERNAL = "com/live2d/cubism/doc/model/texture/CTextureManager";
        private static final String TEXTURE_ATLAS_INTERNAL =
                "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas";
        private static final String TEXTURE_ATLAS_GUID_INTERNAL = "com/live2d/type/CTextureAtlasGuid";
        private static final String IMAGE_TYPE_INTERNAL = "com/live2d/graphics/n";

        private final Constructor<?> writableCtor;
        private final Constructor<?> resourceCtor;
        private final Field resourceImageField;
        private final Field resourceWidthField;
        private final Field resourceHeightField;
        private final Constructor<?> mocSettingCtor;
        private final Constructor<?> dialogSettingCtor;
        private final Constructor<?> exportPackCtor;
        private final Constructor<?> exportManagerCtor;
        private final Constructor<?> guidCtor;
        private final Constructor<?> atlasCtor;
        private final Constructor<?> texMgrCtor;
        private final Constructor<?> modelSourceCtor;

        private SyntheticHostFixture(final ClassLoader loader) throws Exception {
            final Class<?> writableClass = Class.forName(WRITABLE_IMAGE_INTERNAL.replace('/', '.'), true, loader);
            final Class<?> resourceClass = Class.forName(IMAGE_RESOURCE_INTERNAL.replace('/', '.'), true, loader);
            final Class<?> mocSettingClass = Class.forName(MOC_SETTING_INTERNAL.replace('/', '.'), true, loader);
            final Class<?> dialogSettingClass = Class.forName(DIALOG_SETTING_INTERNAL.replace('/', '.'), true, loader);
            final Class<?> exportPackClass = Class.forName(EXPORT_PACK_INTERNAL.replace('/', '.'), true, loader);
            final Class<?> exportManagerClass = Class.forName(EXPORT_MANAGER_INTERNAL.replace('/', '.'), true, loader);
            final Class<?> guidClass = Class.forName(TEXTURE_ATLAS_GUID_INTERNAL.replace('/', '.'), true, loader);
            final Class<?> atlasClass = Class.forName(TEXTURE_ATLAS_INTERNAL.replace('/', '.'), true, loader);
            final Class<?> texMgrClass = Class.forName(TEXTURE_MANAGER_INTERNAL.replace('/', '.'), true, loader);
            final Class<?> modelSourceClass = Class.forName(MODEL_SOURCE_INTERNAL.replace('/', '.'), true, loader);

            this.writableCtor = writableClass.getConstructor(BufferedImage.class);
            this.resourceCtor = resourceClass.getConstructor(Supplier.class);
            this.resourceImageField = resourceClass.getField("image");
            this.resourceWidthField = resourceClass.getField("width");
            this.resourceHeightField = resourceClass.getField("height");
            this.mocSettingCtor = mocSettingClass.getConstructor(boolean.class);
            this.dialogSettingCtor = dialogSettingClass.getConstructor(int.class, mocSettingClass);
            this.exportPackCtor = exportPackClass.getConstructor(List.class, mocSettingClass);
            this.exportManagerCtor = exportManagerClass.getConstructor(dialogSettingClass);
            this.guidCtor = guidClass.getConstructor(String.class);
            this.atlasCtor = atlasClass.getConstructor(int.class, int.class, resourceClass, guidClass);
            this.texMgrCtor = texMgrClass.getConstructor(List.class);
            this.modelSourceCtor = modelSourceClass.getConstructor(texMgrClass);
        }

        static SyntheticHostFixture create() throws Exception {
            final Map<String, byte[]> classes = new LinkedHashMap<>();
            classes.put(IMAGE_TYPE_INTERNAL.replace('/', '.'), generateEmptyClassBytes(IMAGE_TYPE_INTERNAL));
            classes.put(CIMAGE_INTERNAL.replace('/', '.'), generateCImageBytes());
            classes.put(WRITABLE_IMAGE_INTERNAL.replace('/', '.'), generateWritableImageBytes());
            classes.put(IMAGE_RESOURCE_INTERNAL.replace('/', '.'), generateImageResourceBytes());
            classes.put(MOC_SETTING_INTERNAL.replace('/', '.'), generateMocSettingBytes());
            classes.put(DIALOG_SETTING_INTERNAL.replace('/', '.'), generateDialogSettingBytes());
            classes.put(EXPORT_PACK_INTERNAL.replace('/', '.'), generateExportPackBytes());
            classes.put(EXPORT_MANAGER_INTERNAL.replace('/', '.'), generateExportManagerBytes());
            classes.put(GUID_INTERNAL.replace('/', '.'), generateGuidBytes());
            classes.put(TEXTURE_ATLAS_GUID_INTERNAL.replace('/', '.'), generateTextureAtlasGuidBytes());
            classes.put(TEXTURE_ATLAS_INTERNAL.replace('/', '.'), generateTextureAtlasBytes());
            classes.put(TEXTURE_MANAGER_INTERNAL.replace('/', '.'), generateTextureManagerBytes());
            classes.put(CONTROLLABLE_SOURCE_INTERNAL.replace('/', '.'), generateControllableSourceBytes());
            classes.put(MODEL_SOURCE_INTERNAL.replace('/', '.'), generateModelSourceBytes());

            final ClassLoader loader = new ClassLoader(ExportPipelineOverlapAndZeroCopyTest.class.getClassLoader()) {
                @Override
                protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null && classes.containsKey(name)) {
                            final byte[] bytes = classes.get(name);
                            loaded = defineClass(name, bytes, 0, bytes.length);
                        }
                        if (loaded == null) {
                            return super.loadClass(name, resolve);
                        }
                        if (resolve) {
                            resolveClass(loaded);
                        }
                        return loaded;
                    }
                }
            };
            return new SyntheticHostFixture(loader);
        }

        Object newWritableImage(final BufferedImage image) {
            try {
                return writableCtor.newInstance(image);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        Object newImageResource(final Supplier<Object> decoder) {
            try {
                return resourceCtor.newInstance(decoder);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        Object newExportPack(final List<?> resources, final boolean extendEdgeColor) throws Exception {
            final Object setting = mocSettingCtor.newInstance(extendEdgeColor);
            return exportPackCtor.newInstance(resources, setting);
        }

        Object newExportManager(final int scale, final boolean extendEdgeColor) throws Exception {
            final Object mocSetting = mocSettingCtor.newInstance(extendEdgeColor);
            final Object dialogSetting = dialogSettingCtor.newInstance(scale, mocSetting);
            return exportManagerCtor.newInstance(dialogSetting);
        }

        Object newCleanSourceModel(final List<BufferedImage> pages) throws Exception {
            final List<Object> atlases = new ArrayList<>(pages.size());
            for (int i = 0; i < pages.size(); i++) {
                final BufferedImage page = pages.get(i);
                final Object writable = newWritableImage(page);
                final Object res = newImageResource(() -> writable);
                resourceImageField.set(res, writable);
                resourceWidthField.setInt(res, page.getWidth());
                resourceHeightField.setInt(res, page.getHeight());
                final Object guid = guidCtor.newInstance("atlas-" + i);
                atlases.add(atlasCtor.newInstance(page.getWidth(), page.getHeight(), res, guid));
            }
            final Object texMgr = texMgrCtor.newInstance(atlases);
            return modelSourceCtor.newInstance(texMgr);
        }

        private static byte[] generateCImageBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, CIMAGE_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PUBLIC, "jImage", "Ljava/awt/Image;", null, null)
                    .visitEnd();
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateWritableImageBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, WRITABLE_IMAGE_INTERNAL, null, CIMAGE_INTERNAL, null);
            cw.visitField(Opcodes.ACC_PUBLIC, "buffered", "Ljava/awt/image/BufferedImage;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "preloadedBytes", "[B", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "preloadedType", "L" + IMAGE_TYPE_INTERNAL + ";", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "preloadedWidth", "Ljava/lang/Integer;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "preloadedHeight", "Ljava/lang/Integer;", null, null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/awt/image/BufferedImage;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, CIMAGE_INTERNAL, "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(
                    Opcodes.PUTFIELD, WRITABLE_IMAGE_INTERNAL, "buffered", "Ljava/awt/image/BufferedImage;");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getBuf = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "getJBufferedImage", "()Ljava/awt/image/BufferedImage;", null, null);
            getBuf.visitCode();
            getBuf.visitVarInsn(Opcodes.ALOAD, 0);
            getBuf.visitFieldInsn(
                    Opcodes.GETFIELD, WRITABLE_IMAGE_INTERNAL, "buffered", "Ljava/awt/image/BufferedImage;");
            getBuf.visitInsn(Opcodes.ARETURN);
            getBuf.visitMaxs(0, 0);
            getBuf.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateImageResourceBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, IMAGE_RESOURCE_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(
                            Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
                            "decoder",
                            "Ljava/util/function/Supplier;",
                            null,
                            null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "width", "I", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "height", "I", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "type", "L" + IMAGE_TYPE_INTERNAL + ";", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "image", "L" + WRITABLE_IMAGE_INTERNAL + ";", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "imageFileBuf", "[B", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "previewImage", "L" + WRITABLE_IMAGE_INTERNAL + ";", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "previewImageFileBuf", "[B", null, null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/util/function/Supplier;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, IMAGE_RESOURCE_INTERNAL, "decoder", "Ljava/util/function/Supplier;");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getImage =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getImage", "()L" + WRITABLE_IMAGE_INTERNAL + ";", null, null);
            getImage.visitCode();
            getImage.visitVarInsn(Opcodes.ALOAD, 0);
            getImage.visitFieldInsn(
                    Opcodes.GETFIELD, IMAGE_RESOURCE_INTERNAL, "decoder", "Ljava/util/function/Supplier;");
            getImage.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, "java/util/function/Supplier", "get", "()Ljava/lang/Object;", true);
            getImage.visitTypeInsn(Opcodes.CHECKCAST, WRITABLE_IMAGE_INTERNAL);
            getImage.visitInsn(Opcodes.ARETURN);
            getImage.visitMaxs(0, 0);
            getImage.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateMocSettingBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOC_SETTING_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "extendEdge", "Z", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Z)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, MOC_SETTING_INTERNAL, "extendEdge", "Z");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getExtend =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getEnableExtendEdgeColor", "()Z", null, null);
            getExtend.visitCode();
            getExtend.visitVarInsn(Opcodes.ALOAD, 0);
            getExtend.visitFieldInsn(Opcodes.GETFIELD, MOC_SETTING_INTERNAL, "extendEdge", "Z");
            getExtend.visitInsn(Opcodes.IRETURN);
            getExtend.visitMaxs(0, 0);
            getExtend.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateDialogSettingBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, DIALOG_SETTING_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "scale", "I", null, null)
                    .visitEnd();
            cw.visitField(
                            Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
                            "mocSetting",
                            "L" + MOC_SETTING_INTERNAL + ";",
                            null,
                            null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(IL" + MOC_SETTING_INTERNAL + ";)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, DIALOG_SETTING_INTERNAL, "scale", "I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 2);
            init.visitFieldInsn(
                    Opcodes.PUTFIELD, DIALOG_SETTING_INTERNAL, "mocSetting", "L" + MOC_SETTING_INTERNAL + ";");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getScale =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getExportTextureScale", "()I", null, null);
            getScale.visitCode();
            getScale.visitVarInsn(Opcodes.ALOAD, 0);
            getScale.visitFieldInsn(Opcodes.GETFIELD, DIALOG_SETTING_INTERNAL, "scale", "I");
            getScale.visitInsn(Opcodes.IRETURN);
            getScale.visitMaxs(0, 0);
            getScale.visitEnd();

            final MethodVisitor toMoc = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, TO_MOC_SETTING_METHOD, "()L" + MOC_SETTING_INTERNAL + ";", null, null);
            toMoc.visitCode();
            toMoc.visitVarInsn(Opcodes.ALOAD, 0);
            toMoc.visitFieldInsn(
                    Opcodes.GETFIELD, DIALOG_SETTING_INTERNAL, "mocSetting", "L" + MOC_SETTING_INTERNAL + ";");
            toMoc.visitInsn(Opcodes.ARETURN);
            toMoc.visitMaxs(0, 0);
            toMoc.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateExportPackBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, EXPORT_PACK_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "resources", "Ljava/util/List;", null, null)
                    .visitEnd();
            cw.visitField(
                            Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
                            "setting",
                            "L" + MOC_SETTING_INTERNAL + ";",
                            null,
                            null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "<init>", "(Ljava/util/List;L" + MOC_SETTING_INTERNAL + ";)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, EXPORT_PACK_INTERNAL, "resources", "Ljava/util/List;");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, EXPORT_PACK_INTERNAL, "setting", "L" + MOC_SETTING_INTERNAL + ";");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getRes = cw.visitMethod(
                    Opcodes.ACC_PUBLIC,
                    OptimizationPersistenceHostNames.GET_TEXTURE_RESOURCES,
                    "()Ljava/util/List;",
                    null,
                    null);
            getRes.visitCode();
            getRes.visitVarInsn(Opcodes.ALOAD, 0);
            getRes.visitFieldInsn(Opcodes.GETFIELD, EXPORT_PACK_INTERNAL, "resources", "Ljava/util/List;");
            getRes.visitInsn(Opcodes.ARETURN);
            getRes.visitMaxs(0, 0);
            getRes.visitEnd();

            final MethodVisitor getSetting = cw.visitMethod(
                    Opcodes.ACC_PUBLIC,
                    OptimizationPersistenceHostNames.GET_SETTING,
                    "()L" + MOC_SETTING_INTERNAL + ";",
                    null,
                    null);
            getSetting.visitCode();
            getSetting.visitVarInsn(Opcodes.ALOAD, 0);
            getSetting.visitFieldInsn(
                    Opcodes.GETFIELD, EXPORT_PACK_INTERNAL, "setting", "L" + MOC_SETTING_INTERNAL + ";");
            getSetting.visitInsn(Opcodes.ARETURN);
            getSetting.visitMaxs(0, 0);
            getSetting.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateExportManagerBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, EXPORT_MANAGER_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(
                            Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
                            "dialog",
                            "L" + DIALOG_SETTING_INTERNAL + ";",
                            null,
                            null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(L" + DIALOG_SETTING_INTERNAL + ";)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(
                    Opcodes.PUTFIELD, EXPORT_MANAGER_INTERNAL, "dialog", "L" + DIALOG_SETTING_INTERNAL + ";");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getDialog =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "a", "()L" + DIALOG_SETTING_INTERNAL + ";", null, null);
            getDialog.visitCode();
            getDialog.visitVarInsn(Opcodes.ALOAD, 0);
            getDialog.visitFieldInsn(
                    Opcodes.GETFIELD, EXPORT_MANAGER_INTERNAL, "dialog", "L" + DIALOG_SETTING_INTERNAL + ";");
            getDialog.visitInsn(Opcodes.ARETURN);
            getDialog.visitMaxs(0, 0);
            getDialog.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateGuidBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, GUID_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "value", "Ljava/lang/String;", null, null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, GUID_INTERNAL, "value", "Ljava/lang/String;");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getUuid =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getUuidString", "()Ljava/lang/String;", null, null);
            getUuid.visitCode();
            getUuid.visitVarInsn(Opcodes.ALOAD, 0);
            getUuid.visitFieldInsn(Opcodes.GETFIELD, GUID_INTERNAL, "value", "Ljava/lang/String;");
            getUuid.visitInsn(Opcodes.ARETURN);
            getUuid.visitMaxs(0, 0);
            getUuid.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateEmptyClassBytes(final String internalName) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateTextureAtlasGuidBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, TEXTURE_ATLAS_GUID_INTERNAL, null, GUID_INTERNAL, null);
            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, GUID_INTERNAL, "<init>", "(Ljava/lang/String;)V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateTextureAtlasBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, TEXTURE_ATLAS_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PUBLIC, "width", "I", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "height", "I", null, null).visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "cachedAtlasImage", "L" + IMAGE_RESOURCE_INTERNAL + ";", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "lockCachedAtlasImage", "Z", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "isDirty_cachedAtlasImage", "Z", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PUBLIC, "guid", "L" + TEXTURE_ATLAS_GUID_INTERNAL + ";", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(
                    Opcodes.ACC_PUBLIC,
                    "<init>",
                    "(IIL" + IMAGE_RESOURCE_INTERNAL + ";L" + TEXTURE_ATLAS_GUID_INTERNAL + ";)V",
                    null,
                    null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, TEXTURE_ATLAS_INTERNAL, "width", "I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ILOAD, 2);
            init.visitFieldInsn(Opcodes.PUTFIELD, TEXTURE_ATLAS_INTERNAL, "height", "I");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 3);
            init.visitFieldInsn(
                    Opcodes.PUTFIELD, TEXTURE_ATLAS_INTERNAL, "cachedAtlasImage", "L" + IMAGE_RESOURCE_INTERNAL + ";");
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 4);
            init.visitFieldInsn(
                    Opcodes.PUTFIELD, TEXTURE_ATLAS_INTERNAL, "guid", "L" + TEXTURE_ATLAS_GUID_INTERNAL + ";");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateTextureManagerBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, TEXTURE_MANAGER_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "atlases", "Ljava/util/List;", null, null)
                    .visitEnd();

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/util/List;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, TEXTURE_MANAGER_INTERNAL, "atlases", "Ljava/util/List;");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getAtlases =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getTextureAtlases", "()Ljava/util/List;", null, null);
            getAtlases.visitCode();
            getAtlases.visitVarInsn(Opcodes.ALOAD, 0);
            getAtlases.visitFieldInsn(Opcodes.GETFIELD, TEXTURE_MANAGER_INTERNAL, "atlases", "Ljava/util/List;");
            getAtlases.visitInsn(Opcodes.ARETURN);
            getAtlases.visitMaxs(0, 0);
            getAtlases.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateModelSourceBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MODEL_SOURCE_INTERNAL, null, "java/lang/Object", null);
            cw.visitField(
                            Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
                            "texMgr",
                            "L" + TEXTURE_MANAGER_INTERNAL + ";",
                            null,
                            null)
                    .visitEnd();

            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(L" + TEXTURE_MANAGER_INTERNAL + ";)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(
                    Opcodes.PUTFIELD, MODEL_SOURCE_INTERNAL, "texMgr", "L" + TEXTURE_MANAGER_INTERNAL + ";");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getTexMgr = cw.visitMethod(
                    Opcodes.ACC_PUBLIC, "getTextureManager", "()L" + TEXTURE_MANAGER_INTERNAL + ";", null, null);
            getTexMgr.visitCode();
            getTexMgr.visitVarInsn(Opcodes.ALOAD, 0);
            getTexMgr.visitFieldInsn(
                    Opcodes.GETFIELD, MODEL_SOURCE_INTERNAL, "texMgr", "L" + TEXTURE_MANAGER_INTERNAL + ";");
            getTexMgr.visitInsn(Opcodes.ARETURN);
            getTexMgr.visitMaxs(0, 0);
            getTexMgr.visitEnd();

            final MethodVisitor getAllObjects =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getAllObjects", "()Ljava/util/List;", null, null);
            getAllObjects.visitCode();
            getAllObjects.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/List", "of", "()Ljava/util/List;", true);
            getAllObjects.visitInsn(Opcodes.ARETURN);
            getAllObjects.visitMaxs(0, 0);
            getAllObjects.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] generateControllableSourceBytes() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, CONTROLLABLE_SOURCE_INTERNAL, null, "java/lang/Object", null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getExtensions =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getExtensions", "()Ljava/util/List;", null, null);
            getExtensions.visitCode();
            getExtensions.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/List", "of", "()Ljava/util/List;", true);
            getExtensions.visitInsn(Opcodes.ARETURN);
            getExtensions.visitMaxs(0, 0);
            getExtensions.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }
    }

    private static void installSpeculativeBatch(final Future<byte[]> future) {
        speculativeBatch()
                .set(new FastPngExporter.SpeculativeBatch(
                        new BufferedImage[] {solidPage(OPAQUE_WHITE)}, 1, false, List.of(future)));
    }

    @SuppressWarnings("unchecked")
    private static ThreadLocal<FastPngExporter.SpeculativeBatch> speculativeBatch() {
        try {
            final Field field = FastPngExporter.class.getDeclaredField("SPECULATIVE_BATCH");
            field.setAccessible(true);
            return (ThreadLocal<FastPngExporter.SpeculativeBatch>) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to access SPECULATIVE_BATCH", e);
        }
    }

    private static SyntheticModelExporter loadPatchedSyntheticModelExporter() throws Exception {
        final byte[] raw = generateSyntheticModelExporterBytes();
        final byte[] patched = PngExportPatcher.patchModelExporter(raw);
        assertNotNull(patched, "synthetic exporter/b should be patched");
        assertNull(PngExportPatcher.patchModelExporter(patched), "synthetic exporter/b patch must be idempotent");

        final Map<String, byte[]> classes = new LinkedHashMap<>();
        classes.put(MODEL_SOURCE_INTERNAL.replace('/', '.'), generateEmptyPublicClassBytes(MODEL_SOURCE_INTERNAL));
        classes.put(PROGRESS_INTERNAL.replace('/', '.'), generateEmptyPublicClassBytes(PROGRESS_INTERNAL));
        classes.put(MOC_SETTING_INTERNAL.replace('/', '.'), generateEmptyPublicClassBytes(MOC_SETTING_INTERNAL));
        classes.put(MODEL_EXPORTER_CLASS.replace('/', '.'), patched);

        final ClassLoader loader = new ClassLoader(ExportPipelineOverlapAndZeroCopyTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(final String name) throws ClassNotFoundException {
                final byte[] bytes = classes.get(name);
                if (bytes != null) {
                    return defineClass(name, bytes, 0, bytes.length);
                }
                return super.findClass(name);
            }
        };

        final Class<?> modelSourceClass = Class.forName(MODEL_SOURCE_INTERNAL.replace('/', '.'), true, loader);
        final Class<?> progressClass = Class.forName(PROGRESS_INTERNAL.replace('/', '.'), true, loader);
        final Class<?> exporterClass = Class.forName(MODEL_EXPORTER_CLASS.replace('/', '.'), true, loader);
        final Object instance = exporterClass.getDeclaredConstructor().newInstance();
        final Field actionField = exporterClass.getDeclaredField("action");
        final Method exportMethod = exporterClass.getDeclaredMethod("a", modelSourceClass, progressClass);
        return new SyntheticModelExporter(instance, actionField, exportMethod);
    }

    private static byte[] generateEmptyPublicClassBytes(final String internalName) {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateSyntheticModelExporterBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                MODEL_EXPORTER_CLASS,
                null,
                "java/lang/Object",
                null);
        cw.visitField(Opcodes.ACC_PUBLIC, "action", "Ljava/util/function/Supplier;", null, null)
                .visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor toMocSetting = cw.visitMethod(
                Opcodes.ACC_PUBLIC, TO_MOC_SETTING_METHOD, "()L" + MOC_SETTING_INTERNAL + ";", null, null);
        toMocSetting.visitCode();
        toMocSetting.visitInsn(Opcodes.ACONST_NULL);
        toMocSetting.visitInsn(Opcodes.ARETURN);
        toMocSetting.visitMaxs(0, 0);
        toMocSetting.visitEnd();

        final String exportDesc = "(L" + MODEL_SOURCE_INTERNAL + ";L" + PROGRESS_INTERNAL + ";)Ljava/lang/Object;";
        final MethodVisitor export = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", exportDesc, null, null);
        export.visitCode();
        export.visitVarInsn(Opcodes.ALOAD, 0);
        export.visitFieldInsn(Opcodes.GETFIELD, MODEL_EXPORTER_CLASS, "action", "Ljava/util/function/Supplier;");
        export.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, "java/util/function/Supplier", "get", "()Ljava/lang/Object;", true);
        export.visitVarInsn(Opcodes.ASTORE, 3);
        export.visitVarInsn(Opcodes.ALOAD, 3);
        final Label normalReturn = new Label();
        export.visitJumpInsn(Opcodes.IFNONNULL, normalReturn);
        export.visitInsn(Opcodes.ACONST_NULL);
        export.visitInsn(Opcodes.ARETURN);
        export.visitLabel(normalReturn);
        export.visitVarInsn(Opcodes.ALOAD, 0);
        export.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                MODEL_EXPORTER_CLASS,
                TO_MOC_SETTING_METHOD,
                "()L" + MOC_SETTING_INTERNAL + ";",
                false);
        export.visitInsn(Opcodes.POP);
        export.visitVarInsn(Opcodes.ALOAD, 3);
        export.visitInsn(Opcodes.ARETURN);
        export.visitMaxs(0, 0);
        export.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class SyntheticModelExporter {
        private final Object instance;
        private final Field actionField;
        private final Method exportMethod;

        SyntheticModelExporter(final Object instance, final Field actionField, final Method exportMethod) {
            this.instance = instance;
            this.actionField = actionField;
            this.exportMethod = exportMethod;
        }

        Object invoke(final Supplier<Object> action) throws Exception {
            actionField.set(instance, action);
            try {
                return exportMethod.invoke(instance, null, null);
            } catch (InvocationTargetException e) {
                final Throwable cause = e.getCause();
                if (cause instanceof RuntimeException runtime) {
                    throw runtime;
                }
                if (cause instanceof Error error) {
                    throw error;
                }
                throw e;
            }
        }
    }

    private static void installPreparedPages(final byte[]... pages) throws Exception {
        final Constructor<FastPngExporter.PreparedBatch> constructor =
                FastPngExporter.PreparedBatch.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        final FastPngExporter.PreparedBatch batch = constructor.newInstance();
        batch.pages = pages;
        activeBatch().set(batch);
    }

    @SuppressWarnings("unchecked")
    private static ThreadLocal<FastPngExporter.PreparedBatch> activeBatch() throws Exception {
        final Field field = FastPngExporter.class.getDeclaredField("ACTIVE_BATCH");
        field.setAccessible(true);
        return (ThreadLocal<FastPngExporter.PreparedBatch>) field.get(null);
    }

    private static List<Future<byte[]>> completedPages(final byte[][] pages) {
        final List<Future<byte[]>> futures = new ArrayList<>(pages.length);
        for (final byte[] page : pages) {
            futures.add(CompletableFuture.completedFuture(page));
        }
        return futures;
    }

    private static BufferedImage solidPage(final int argb) {
        final BufferedImage page = new BufferedImage(PAGE_IMAGE_SIDE, PAGE_IMAGE_SIDE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < PAGE_IMAGE_SIDE; y++) {
            for (int x = 0; x < PAGE_IMAGE_SIDE; x++) {
                page.setRGB(x, y, argb);
            }
        }
        return page;
    }

    private static byte[] pageBytes(final String label) {
        return ("png-payload-" + label).getBytes(StandardCharsets.UTF_8);
    }

    private static PageLoopCalls scanPageLoop(final byte[] classBytes) {
        final PageLoopCalls calls = new PageLoopCalls();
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
                                if (!desc.endsWith(")Ljava/util/List;") || !desc.contains("CModelSource;")) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (HELPER_INTERNAL.equals(owner)) {
                                            if (ENTER_METHOD.equals(mName)) {
                                                calls.enterCalls++;
                                            } else if ("exit".equals(mName)) {
                                                calls.exitCalls++;
                                            } else if (PAGE_PNG_METHOD.equals(mName)) {
                                                calls.pageWrites++;
                                            } else if (FINISH_BYTES_METHOD.equals(mName)) {
                                                calls.pageHandoffs++;
                                            }
                                            return;
                                        }
                                        if (WRITABLE_IMAGE_INTERNAL.equals(owner) && WRITE_PNG_METHOD.equals(mName)) {
                                            calls.rawPageWrites++;
                                        }
                                        if (BYTE_ARRAY_STREAM_INTERNAL.equals(owner)
                                                && TO_BYTE_ARRAY_METHOD.equals(mName)) {
                                            calls.rawPageHandoffs++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_FRAMES);
        return calls;
    }

    private static ModelEntryCalls scanModelExporter(final byte[] classBytes) {
        final ModelEntryCalls calls = new ModelEntryCalls();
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
                                if (!desc.startsWith("(Lcom/live2d/cubism/doc/model/CModelSource;")) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    private int index;
                                    private boolean prevWasCancel;

                                    @Override
                                    public void visitTryCatchBlock(
                                            final Label start,
                                            final Label end,
                                            final Label handler,
                                            final String type) {
                                        if (type == null) {
                                            calls.catchAllHandlers++;
                                        }
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        index++;
                                        if (HELPER_INTERNAL.equals(owner) && PRESTART_METHOD.equals(mName)) {
                                            calls.prestartCalls++;
                                            calls.prestartIndex = index;
                                        }
                                        if (TO_MOC_SETTING_METHOD.equals(mName)) {
                                            calls.mocSettingIndex = index;
                                        }
                                        if (HELPER_INTERNAL.equals(owner) && CANCEL_SPECULATIVE_METHOD.equals(mName)) {
                                            calls.cancelCalls++;
                                            prevWasCancel = true;
                                            return;
                                        }
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitInsn(final int opcode) {
                                        if (opcode == Opcodes.ARETURN) {
                                            calls.returnCount++;
                                            if (prevWasCancel) {
                                                calls.cancelBeforeReturn++;
                                            }
                                        } else if (opcode == Opcodes.ATHROW && prevWasCancel) {
                                            calls.cancelBeforeThrow++;
                                        }
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitIntInsn(final int opcode, final int operand) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitVarInsn(final int opcode, final int varIndex) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitTypeInsn(final int opcode, final String type) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitFieldInsn(
                                            final int opcode,
                                            final String owner,
                                            final String fName,
                                            final String fDesc) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitInvokeDynamicInsn(
                                            final String dName,
                                            final String dDesc,
                                            final Handle bsm,
                                            final Object... bsmArgs) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitJumpInsn(final int opcode, final Label label) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitLdcInsn(final Object value) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitIincInsn(final int varIndex, final int increment) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitTableSwitchInsn(
                                            final int min, final int max, final Label dflt, final Label... labels) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitLookupSwitchInsn(
                                            final Label dflt, final int[] keys, final Label[] labels) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitMultiANewArrayInsn(final String aDesc, final int numDimensions) {
                                        prevWasCancel = false;
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_FRAMES);
        calls.prestartBeforeMoc = calls.prestartIndex >= 0 && calls.mocSettingIndex > calls.prestartIndex;
        return calls;
    }

    private static String manifestLine(
            final String version, final Path jarPath, final Path patchRoot, final String internalName) {
        return String.join("\t", version, jarPath.toString(), patchRoot.toString(), internalName);
    }

    private static void writePatchedClass(
            final Path patchRoot, final String version, final String internalName, final byte[] classBytes)
            throws IOException {
        final Path outFile = patchRoot.resolve(version).resolve(internalName + CLASS_SUFFIX);
        Files.createDirectories(outFile.getParent());
        Files.write(outFile, classBytes);
    }

    private static void assertStrictlyVerifiable(final Path manifest, final List<String> manifestLines)
            throws Exception {
        Files.write(manifest, manifestLines);
        final String javaExe =
                Path.of(System.getProperty("java.home"), "bin", "java").toString();
        final Process process = new ProcessBuilder(
                        javaExe,
                        "-Xverify:all",
                        "-cp",
                        System.getProperty("java.class.path"),
                        CHILD_VERIFIER_CLASS,
                        manifest.toString(),
                        Integer.toString(manifestLines.size()))
                .redirectErrorStream(true)
                .start();

        final String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS), "Verifier subprocess timed out");
        assertEquals(0, process.exitValue(), "Bytecode verification failed:\n" + output);
    }

    private static byte[] readClass(final Path jarPath, final String internalName) throws IOException {
        try (JarFile jarFile = new JarFile(jarPath.toFile(), false)) {
            final var entry = jarFile.getJarEntry(internalName + CLASS_SUFFIX);
            assertNotNull(entry, jarPath + " is missing " + internalName);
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
            final Path reference = resolve5305Jar();
            if (Files.isRegularFile(reference)) {
                result.put(VERSION_5305, reference);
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

    private static final class PageLoopCalls {
        private int pageWrites;
        private int pageHandoffs;
        private int enterCalls;
        private int exitCalls;
        private int rawPageWrites;
        private int rawPageHandoffs;

        @Override
        public String toString() {
            return "pageWrites=" + pageWrites
                    + ", pageHandoffs=" + pageHandoffs
                    + ", enter=" + enterCalls
                    + ", exit=" + exitCalls
                    + ", rawWrites=" + rawPageWrites
                    + ", rawHandoffs=" + rawPageHandoffs;
        }
    }

    private static final class ModelEntryCalls {
        private int prestartCalls;
        private int prestartIndex = -1;
        private int mocSettingIndex = -1;
        private boolean prestartBeforeMoc;
        private int returnCount;
        private int cancelCalls;
        private int cancelBeforeReturn;
        private int cancelBeforeThrow;
        private int catchAllHandlers;

        @Override
        public String toString() {
            return "prestart=" + prestartCalls
                    + ", prestartIndex=" + prestartIndex
                    + ", mocSettingIndex=" + mocSettingIndex
                    + ", prestartBeforeMoc=" + prestartBeforeMoc
                    + ", returns=" + returnCount
                    + ", cancel=" + cancelCalls
                    + ", cancelBeforeReturn=" + cancelBeforeReturn
                    + ", cancelBeforeThrow=" + cancelBeforeThrow
                    + ", catchAllHandlers=" + catchAllHandlers;
        }
    }
}
