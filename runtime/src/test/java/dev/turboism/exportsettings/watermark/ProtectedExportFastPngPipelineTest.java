package dev.turboism.exportsettings.watermark;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.modelopen.FastPngDecoder;
import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end verification of fast PNG encoding/decoding, shared bounded daemon worker pool reuse,
 * fail-fast cancellation, and {@link ImageIO} fallback behavior across the protected export
 * pipeline.
 */
final class ProtectedExportFastPngPipelineTest {

    @BeforeAll
    static void installFastPngDecoder() {
        ProtectedExportFastPngDecoder.install(FastPngDecoder::tryDecodeToIntArgb);
    }

    private static final int FOUR_K = 4096;
    private static final int EIGHT_K = 8192;
    private static final String WATERMARK_PAYLOAD = "order:fast-png-parity";
    private static final String WATERMARK_SECRET = "parity-secret";

    @TempDir
    Path tempDir;

    @Test
    void singlePageAndMultiPageFourKDefaultFastWriteAreBitIdenticalToImageIoAndPreserveWatermark() throws Exception {
        final byte[] frame = ProtectedExportWatermark.buildFrame(
                WATERMARK_PAYLOAD, WATERMARK_SECRET, ProtectedExportWatermark.FLAG_RECIPIENT);

        // Single-page 4K (exercises FastPngEncoder.encodeArgbToStream + STRIP_LANE).
        final int[] page0Pixels = createPatternPixels(FOUR_K, FOUR_K, 0x1357);
        final ProtectedExportWatermark.TextureEmbedStats stats0 =
                ProtectedExportWatermark.embedInPixels(page0Pixels, FOUR_K, FOUR_K, frame);
        assertEquals(ProtectedExportWatermark.FRAME_BITS, stats0.coveredBits());

        final Path fastSingle = tempDir.resolve("single-4k-fast.png");
        final Path refSingle = tempDir.resolve("single-4k-ref.png");
        final ProtectedExportTexturePage singlePage =
                ProtectedExportTexturePage.fromMemory(fastSingle, FOUR_K, FOUR_K, page0Pixels);
        ProtectedExportTextureEncoder.writeDirtyPages(List.of(singlePage));
        assertFalse(singlePage.isDirty());

        ProtectedExportTextureEncoder.IMAGE_IO_WRITER.write(refSingle, FOUR_K, FOUR_K, page0Pixels);
        assertPngPixelsBitIdenticalViaImageIo(refSingle, fastSingle);

        final ProtectedExportWatermark.ExtractionResult singleExtracted =
                ProtectedExportWatermark.extractFromPng(fastSingle);
        assertTrue(
                singleExtracted.matches(WATERMARK_PAYLOAD, WATERMARK_SECRET, ProtectedExportWatermark.FLAG_RECIPIENT));

        // Multi-page 4K (exercises shared worker pool + non-nested fast PNG path).
        final int[] page1Pixels = createPatternPixels(FOUR_K, FOUR_K, 0x2468);
        final ProtectedExportWatermark.TextureEmbedStats stats1 =
                ProtectedExportWatermark.embedInPixels(page1Pixels, FOUR_K, FOUR_K, frame);
        assertEquals(ProtectedExportWatermark.FRAME_BITS, stats1.coveredBits());

        final Path fastMulti0 = tempDir.resolve("multi-4k-0.png");
        final Path fastMulti1 = tempDir.resolve("multi-4k-1.png");
        final Path refMulti1 = tempDir.resolve("multi-4k-1-ref.png");
        final ProtectedExportTexturePage multi0 =
                ProtectedExportTexturePage.fromMemory(fastMulti0, FOUR_K, FOUR_K, page0Pixels);
        final ProtectedExportTexturePage multi1 =
                ProtectedExportTexturePage.fromMemory(fastMulti1, FOUR_K, FOUR_K, page1Pixels);
        ProtectedExportTextureEncoder.writeDirtyPages(List.of(multi0, multi1));
        assertFalse(multi0.isDirty());
        assertFalse(multi1.isDirty());

        ProtectedExportTextureEncoder.IMAGE_IO_WRITER.write(refMulti1, FOUR_K, FOUR_K, page1Pixels);
        assertPngPixelsBitIdenticalViaImageIo(refSingle, fastMulti0);
        assertPngPixelsBitIdenticalViaImageIo(refMulti1, fastMulti1);
        assertTrue(ProtectedExportWatermark.extractFromPng(fastMulti0)
                .matches(WATERMARK_PAYLOAD, WATERMARK_SECRET, ProtectedExportWatermark.FLAG_RECIPIENT));
        assertTrue(ProtectedExportWatermark.extractFromPng(fastMulti1)
                .matches(WATERMARK_PAYLOAD, WATERMARK_SECRET, ProtectedExportWatermark.FLAG_RECIPIENT));
    }

    @Test
    void singlePageEightKDefaultFastWritePreservesExactPixelsAndWatermark() throws Exception {
        final byte[] frame = ProtectedExportWatermark.buildFrame(
                WATERMARK_PAYLOAD, WATERMARK_SECRET, ProtectedExportWatermark.FLAG_AUTHORSHIP);
        final int[] pixels = createPatternPixels(EIGHT_K, EIGHT_K, 0x9ABC);
        final ProtectedExportWatermark.TextureEmbedStats stats =
                ProtectedExportWatermark.embedInPixels(pixels, EIGHT_K, EIGHT_K, frame);
        assertEquals(ProtectedExportWatermark.FRAME_BITS, stats.coveredBits());

        final Path fast8k = tempDir.resolve("single-8k-fast.png");
        final ProtectedExportTexturePage page = ProtectedExportTexturePage.fromMemory(fast8k, EIGHT_K, EIGHT_K, pixels);
        ProtectedExportTextureEncoder.writeDirtyPages(List.of(page));
        assertFalse(page.isDirty());
        assertTrue(Files.isRegularFile(fast8k));

        // Verify watermark extraction via FastPngDecoder path on 8K texture.
        final ProtectedExportWatermark.ExtractionResult extracted = ProtectedExportWatermark.extractFromPng(fast8k);
        assertTrue(extracted.matches(WATERMARK_PAYLOAD, WATERMARK_SECRET, ProtectedExportWatermark.FLAG_AUTHORSHIP));

        // Verify ImageIO decodes exact bit-identical pixels row by row without duplicating a second 8K int[].
        final BufferedImage decoded = ImageIO.read(fast8k.toFile());
        assertNotNull(decoded);
        assertEquals(EIGHT_K, decoded.getWidth());
        assertEquals(EIGHT_K, decoded.getHeight());
        final int[] rowBuf = new int[EIGHT_K];
        for (int y = 0; y < EIGHT_K; y++) {
            decoded.getRGB(0, y, EIGHT_K, 1, rowBuf, 0, EIGHT_K);
            final int rowOffset = y * EIGHT_K;
            for (int x = 0; x < EIGHT_K; x++) {
                if (rowBuf[x] != pixels[rowOffset + x]) {
                    assertEquals(pixels[rowOffset + x], rowBuf[x], "8K pixel mismatch at (" + x + "," + y + ")");
                }
            }
        }
    }

    @Test
    void sharedWorkerPoolReusesDaemonThreadsAcrossConsecutiveExports() throws Exception {
        final Set<Long> seenThreadIds = ConcurrentHashMap.newKeySet();
        final Set<String> seenThreadNames = ConcurrentHashMap.newKeySet();
        final AtomicBoolean allDaemon = new AtomicBoolean(true);

        final int maxExpectedWorkers =
                Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors()));
        final int pagesPerBatch = Math.max(2, maxExpectedWorkers);

        for (int run = 0; run < 4; run++) {
            final List<ProtectedExportTexturePage> batch = new ArrayList<>(pagesPerBatch);
            for (int i = 0; i < pagesPerBatch; i++) {
                batch.add(ProtectedExportTexturePage.fromMemory(
                        tempDir.resolve("reuse-" + run + "-" + i + ".png"), 8, 8, new int[64]));
            }
            ProtectedExportTextureEncoder.writeDirtyPages(batch, (path, width, height, argb) -> {
                final Thread current = Thread.currentThread();
                if (maxExpectedWorkers > 1) {
                    seenThreadIds.add(current.getId());
                    seenThreadNames.add(current.getName());
                    if (!current.isDaemon()) {
                        allDaemon.set(false);
                    }
                }
                ProtectedExportTextureEncoder.FAST_PNG_WRITER.write(path, width, height, argb);
            });
        }

        if (maxExpectedWorkers > 1) {
            assertTrue(allDaemon.get(), "all shared pool worker threads must be daemon threads");
            assertFalse(seenThreadIds.isEmpty());
            assertTrue(
                    seenThreadIds.size() <= maxExpectedWorkers,
                    "expected shared pool to reuse at most " + maxExpectedWorkers + " threads, saw "
                            + seenThreadIds.size() + " (" + seenThreadNames + ")");
            for (String name : seenThreadNames) {
                assertTrue(name.startsWith("turboism-protected-export-png-"), "unexpected worker thread name: " + name);
            }
        }
    }

    @Test
    void singlePageFailureCancelsRemainingTasksAndKeepsSharedPoolHealthy() throws Exception {
        final Path slowPath =
                tempDir.resolve("cancel-slow.png").toAbsolutePath().normalize();
        final Path failPath =
                tempDir.resolve("cancel-fail.png").toAbsolutePath().normalize();
        final CountDownLatch slowStarted = new CountDownLatch(1);
        final CountDownLatch slowCancelled = new CountDownLatch(1);

        final List<ProtectedExportTexturePage> failingBatch = List.of(
                ProtectedExportTexturePage.fromMemory(slowPath, 8, 8, new int[64]),
                ProtectedExportTexturePage.fromMemory(failPath, 8, 8, new int[64]));

        final IOException thrown = assertThrows(
                IOException.class,
                () -> ProtectedExportTextureEncoder.writeDirtyPages(failingBatch, (path, width, height, argb) -> {
                    if (path.equals(failPath)) {
                        try {
                            slowStarted.await(2, TimeUnit.SECONDS);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                        throw new IOException("injected-page-failure");
                    }
                    slowStarted.countDown();
                    try {
                        new CountDownLatch(1).await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        slowCancelled.countDown();
                        Thread.currentThread().interrupt();
                        throw new InterruptedIOException("cancelled");
                    }
                }));
        assertEquals("injected-page-failure", thrown.getMessage());
        if (Runtime.getRuntime().availableProcessors() > 1) {
            assertTrue(
                    slowCancelled.await(2, TimeUnit.SECONDS),
                    "remaining in-flight page task must be cancelled on single-page failure");
        }

        // Subsequent export on the shared pool must succeed cleanly with no lingering shutdown or interrupt state.
        final Path after0 = tempDir.resolve("after-0.png");
        final Path after1 = tempDir.resolve("after-1.png");
        final AtomicBoolean sawInterruptFlag = new AtomicBoolean(false);
        final List<ProtectedExportTexturePage> nextBatch = List.of(
                ProtectedExportTexturePage.fromMemory(after0, 16, 16, createPatternPixels(16, 16, 1)),
                ProtectedExportTexturePage.fromMemory(after1, 16, 16, createPatternPixels(16, 16, 2)));
        ProtectedExportTextureEncoder.writeDirtyPages(nextBatch, (path, width, height, argb) -> {
            if (Thread.currentThread().isInterrupted()) {
                sawInterruptFlag.set(true);
            }
            ProtectedExportTextureEncoder.FAST_PNG_WRITER.write(path, width, height, argb);
        });
        assertFalse(sawInterruptFlag.get(), "reused worker thread must not carry a stale interrupt flag");
        assertTrue(Files.isRegularFile(after0));
        assertTrue(Files.isRegularFile(after1));
    }

    @Test
    void fastWriterFallsBackToImageIoOnUnexpectedFailureButNotOnInterruption() throws Exception {
        final Path fallbackOut = tempDir.resolve("nested/dir/fallback.png");
        final int[] pixels = createPatternPixels(32, 32, 77);
        final AtomicInteger fallbackCalls = new AtomicInteger();

        ProtectedExportTextureEncoder.writeFastPngWithFallback(
                fallbackOut,
                32,
                32,
                pixels,
                (path, w, h, argb) -> {
                    throw new IllegalStateException("simulated fast encoder failure");
                },
                (path, w, h, argb) -> {
                    fallbackCalls.incrementAndGet();
                    ProtectedExportTextureEncoder.IMAGE_IO_WRITER.write(path, w, h, argb);
                });

        assertEquals(1, fallbackCalls.get());
        final BufferedImage decoded = ImageIO.read(fallbackOut.toFile());
        assertNotNull(decoded);
        assertArrayEquals(pixels, decoded.getRGB(0, 0, 32, 32, null, 0, 32));

        // Interrupted fast encoding must not fall back to ImageIO.
        final Path interruptedOut = tempDir.resolve("interrupted.png");
        final AtomicInteger interruptedFallbackCalls = new AtomicInteger();
        assertThrows(
                InterruptedIOException.class,
                () -> ProtectedExportTextureEncoder.writeFastPngWithFallback(
                        interruptedOut,
                        32,
                        32,
                        pixels,
                        (path, w, h, argb) -> {
                            throw new InterruptedIOException("cancelled");
                        },
                        (path, w, h, argb) -> interruptedFallbackCalls.incrementAndGet()));
        assertEquals(0, interruptedFallbackCalls.get());
    }

    @Test
    void texturePageAndWatermarkHitFastPngDecoderOnStandardRgbAndRgbaAndFallbackOnIccpTrnsInterlaced()
            throws Exception {
        final int width = 64;
        final int height = 64;
        final byte[] frame = ProtectedExportWatermark.buildFrame(
                WATERMARK_PAYLOAD, WATERMARK_SECRET, ProtectedExportWatermark.FLAG_RECIPIENT);

        // 1. Standard 8-bit non-interlaced RGBA PNG -> FastPngDecoder hit.
        final int[] rgbaPixels = createOpaquePatternPixels(width, height, 11);
        ProtectedExportWatermark.embedInPixels(rgbaPixels, width, height, frame);
        final Path standardRgba = tempDir.resolve("standard-rgba.png");
        ProtectedExportTextureEncoder.FAST_PNG_WRITER.write(standardRgba, width, height, rgbaPixels);
        assertNotNull(FastPngDecoder.tryDecodeToIntArgb(Files.readAllBytes(standardRgba)));
        assertEnsureLoadedAndWatermarkMatchImageIo(standardRgba, frame);

        // 2. Standard 8-bit non-interlaced RGB PNG -> FastPngDecoder hit.
        final BufferedImage rgbImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        rgbImage.setRGB(0, 0, width, height, rgbaPixels, 0, width);
        final Path standardRgb = tempDir.resolve("standard-rgb.png");
        assertTrue(ImageIO.write(rgbImage, "PNG", standardRgb.toFile()));
        assertNotNull(FastPngDecoder.tryDecodeToIntArgb(Files.readAllBytes(standardRgb)));
        assertEnsureLoadedAndWatermarkMatchImageIo(standardRgb, frame);

        // 3. PNG with iCCP chunk -> FastPngDecoder returns null -> ImageIO fallback.
        final Path iccpPng = tempDir.resolve("with-iccp.png");
        Files.write(iccpPng, insertPngChunkBeforeIdat(Files.readAllBytes(standardRgba), "iCCP", buildSrgbIccpData()));
        assertNull(FastPngDecoder.tryDecodeToIntArgb(Files.readAllBytes(iccpPng)));
        assertEnsureLoadedAndWatermarkMatchImageIo(iccpPng, frame);

        // 4. RGB PNG with tRNS chunk -> FastPngDecoder returns null -> ImageIO fallback.
        final Path trnsPng = tempDir.resolve("with-trns.png");
        // Choose a transparent key color (0, 0, 0) that does not appear in createOpaquePatternPixels (channels >= 16).
        Files.write(trnsPng, insertPngChunkBeforeIdat(Files.readAllBytes(standardRgb), "tRNS", new byte[6]));
        assertNull(FastPngDecoder.tryDecodeToIntArgb(Files.readAllBytes(trnsPng)));
        assertEnsureLoadedAndWatermarkMatchImageIo(trnsPng, frame);

        // 5. Adam7 interlaced PNG -> FastPngDecoder returns null -> ImageIO fallback.
        final Path interlacedPng = tempDir.resolve("interlaced.png");
        writeInterlacedPng(interlacedPng, width, height, rgbaPixels);
        assertNull(FastPngDecoder.tryDecodeToIntArgb(Files.readAllBytes(interlacedPng)));
        assertEnsureLoadedAndWatermarkMatchImageIo(interlacedPng, frame);

        // 6. embedInPng works end-to-end on both standard and fallback (interlaced) PNGs.
        final Path embedTarget = tempDir.resolve("embed-interlaced.png");
        final int[] cleanPixels = createOpaquePatternPixels(width, height, 99);
        writeInterlacedPng(embedTarget, width, height, cleanPixels);
        assertNull(FastPngDecoder.tryDecodeToIntArgb(Files.readAllBytes(embedTarget)));
        final ProtectedExportWatermark.TextureEmbedStats embedded =
                ProtectedExportWatermark.embedInPng(embedTarget, frame);
        assertEquals(ProtectedExportWatermark.FRAME_BITS, embedded.coveredBits());
        assertTrue(embedded.modifiedPixels() > 0);
        // After embedInPng rewrites via FAST_PNG_WRITER, the result is a standard fast-decodable RGBA PNG.
        assertNotNull(FastPngDecoder.tryDecodeToIntArgb(Files.readAllBytes(embedTarget)));
        assertTrue(ProtectedExportWatermark.extractFromPng(embedTarget)
                .matches(WATERMARK_PAYLOAD, WATERMARK_SECRET, ProtectedExportWatermark.FLAG_RECIPIENT));
    }

    @Test
    void writeAndReleaseDirtyPagesRespectsEncodeBudgetAndDropsCallerListReferences() throws Exception {
        final int side = 128;
        final List<Path> outputs = new ArrayList<>();
        final List<int[]> expectedPixels = new ArrayList<>();
        final List<ProtectedExportTexturePage> mutablePages = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            final Path path = tempDir.resolve("release-" + i + ".png");
            final int[] pixels = createPatternPixels(side, side, 0x400 + i);
            outputs.add(path);
            expectedPixels.add(pixels);
            mutablePages.add(ProtectedExportTexturePage.fromMemory(path, side, side, pixels));
        }

        final long singlePageBytes = ProtectedExportTextureEncoder.EncodeByteBudget.estimatePageBytes(side, side);
        final ProtectedExportTextureEncoder.EncodeByteBudget budget =
                new ProtectedExportTextureEncoder.EncodeByteBudget(singlePageBytes);
        ProtectedExportTextureEncoder.writeDirtyPages(
                mutablePages, ProtectedExportTextureEncoder.FAST_PNG_WRITER, true, budget);

        assertTrue(mutablePages.isEmpty(), "Opt-in release must clear caller page list references");
        assertEquals(0L, budget.inFlightBytes(), "EncodeByteBudget must release all permits");
        assertTrue(budget.peakInFlightBytes() <= singlePageBytes, "Peak in-flight bytes must stay within budget");
        for (int i = 0; i < outputs.size(); i++) {
            final BufferedImage decoded = ImageIO.read(outputs.get(i).toFile());
            assertNotNull(decoded);
            assertArrayEquals(expectedPixels.get(i), decoded.getRGB(0, 0, side, side, null, 0, side));
        }
    }

    @Test
    void encodeByteBudgetPreservesExclusiveFlagOversizedAdmissionAndIdempotentRelease() throws Exception {
        final long limit = 100L;
        final ProtectedExportTextureEncoder.EncodeByteBudget budget =
                new ProtectedExportTextureEncoder.EncodeByteBudget(limit);

        // Zero-byte acquisition returns non-exclusive NOOP permit.
        final ProtectedExportTextureEncoder.EncodeByteBudget.Permit noop = budget.acquireInterruptibly(0L);
        assertFalse(noop.isExclusive());
        noop.release();
        assertEquals(0L, budget.inFlightBytes());

        // Bytes > limit / 2 gets exclusive admission when no other exclusive permit is in flight.
        final ProtectedExportTextureEncoder.EncodeByteBudget.Permit large = budget.acquireInterruptibly(60L);
        assertTrue(large.isExclusive(), "bytes > limit / 2 should receive exclusive admission");
        assertEquals(60L, budget.inFlightBytes());

        // Remaining budget admits a smaller permit as non-exclusive.
        final ProtectedExportTextureEncoder.EncodeByteBudget.Permit small = budget.acquireInterruptibly(40L);
        assertFalse(small.isExclusive(), "bytes <= limit / 2 should be non-exclusive");
        assertEquals(100L, budget.inFlightBytes());
        assertEquals(100L, budget.peakInFlightBytes());

        // Idempotent release does not underflow or double-release.
        small.release();
        small.release();
        assertEquals(60L, budget.inFlightBytes());
        large.release();
        large.release();
        assertEquals(0L, budget.inFlightBytes());

        // Oversized single page (> limit) is admitted exclusively when idle and updates peak.
        final ProtectedExportTextureEncoder.EncodeByteBudget.Permit oversized = budget.acquireInterruptibly(150L);
        assertTrue(oversized.isExclusive(), "oversized page should receive exclusive admission");
        assertEquals(150L, budget.inFlightBytes());
        assertEquals(150L, budget.peakInFlightBytes());
        oversized.release();
        assertEquals(0L, budget.inFlightBytes());
    }

    private static void assertEnsureLoadedAndWatermarkMatchImageIo(final Path pngPath, final byte[] frame)
            throws IOException {
        final BufferedImage ref = ImageIO.read(pngPath.toFile());
        assertNotNull(ref);
        final int w = ref.getWidth();
        final int h = ref.getHeight();
        final int[] expectedPixels = ref.getRGB(0, 0, w, h, null, 0, w);

        final ProtectedExportTexturePage page = ProtectedExportTexturePage.fromDisk(pngPath);
        assertTrue(page.ensureLoaded());
        assertEquals(w, page.width());
        assertEquals(h, page.height());
        assertArrayEquals(expectedPixels, page.argb());

        final ProtectedExportWatermark.ExtractionResult extracted = ProtectedExportWatermark.extractFromPng(pngPath);
        assertTrue(
                extracted.matches(WATERMARK_PAYLOAD, WATERMARK_SECRET, ProtectedExportWatermark.FLAG_RECIPIENT),
                "watermark extraction failed for " + pngPath.getFileName() + ": " + extracted);
    }

    private static void assertPngPixelsBitIdenticalViaImageIo(final Path expectedPng, final Path actualPng)
            throws IOException {
        final BufferedImage expected = ImageIO.read(expectedPng.toFile());
        final BufferedImage actual = ImageIO.read(actualPng.toFile());
        assertNotNull(expected);
        assertNotNull(actual);
        assertEquals(expected.getWidth(), actual.getWidth());
        assertEquals(expected.getHeight(), actual.getHeight());
        final int w = expected.getWidth();
        final int h = expected.getHeight();
        assertArrayEquals(expected.getRGB(0, 0, w, h, null, 0, w), actual.getRGB(0, 0, w, h, null, 0, w));
    }

    private static int[] createPatternPixels(final int width, final int height, final int seed) {
        final int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            final int g = (y * 3 + seed) & 0xFF;
            final int a = (y & 3) == 0 ? ((y * 7 + seed) & 0xFF) : 0xFF;
            for (int x = 0; x < width; x++) {
                final int r = (x * 5 + seed) & 0xFF;
                final int b = ((x ^ y) + seed) & 0xFF;
                pixels[row + x] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }
        return pixels;
    }

    private static int[] createOpaquePatternPixels(final int width, final int height, final int seed) {
        final int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            final int g = 16 + ((y * 3 + seed) % 220);
            for (int x = 0; x < width; x++) {
                final int r = 16 + ((x * 5 + seed) % 220);
                final int b = 16 + (((x ^ y) + seed) % 220);
                pixels[row + x] = 0xFF00_0000 | (r << 16) | (g << 8) | b;
            }
        }
        return pixels;
    }

    private static byte[] buildSrgbIccpData() throws IOException {
        final byte[] iccBytes = ICC_Profile.getInstance(ColorSpace.CS_sRGB).getData();
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write("sRGB".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        out.write(0); // null separator
        out.write(0); // zlib compression method
        final Deflater deflater = new Deflater();
        try {
            deflater.setInput(iccBytes);
            deflater.finish();
            final byte[] buf = new byte[1024];
            while (!deflater.finished()) {
                final int n = deflater.deflate(buf);
                if (n > 0) {
                    out.write(buf, 0, n);
                }
            }
        } finally {
            deflater.end();
        }
        return out.toByteArray();
    }

    private static byte[] insertPngChunkBeforeIdat(final byte[] pngBytes, final String type, final byte[] chunkData)
            throws IOException {
        int pos = 8;
        while (pos + 12 <= pngBytes.length) {
            final int len = ByteBuffer.wrap(pngBytes, pos, 4).getInt();
            final String chunkType = new String(pngBytes, pos + 4, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
            if ("IDAT".equals(chunkType)) {
                final ByteArrayOutputStream out = new ByteArrayOutputStream(pngBytes.length + chunkData.length + 12);
                out.write(pngBytes, 0, pos);
                final byte[] typeBytes = type.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
                out.write(ByteBuffer.allocate(4).putInt(chunkData.length).array());
                out.write(typeBytes);
                out.write(chunkData);
                final CRC32 crc = new CRC32();
                crc.update(typeBytes);
                crc.update(chunkData);
                out.write(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
                out.write(pngBytes, pos, pngBytes.length - pos);
                return out.toByteArray();
            }
            pos += 12 + len;
        }
        throw new IllegalArgumentException("IDAT chunk not found");
    }

    private static void writeInterlacedPng(final Path path, final int width, final int height, final int[] argb)
            throws IOException {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, argb, 0, width);
        final ImageWriter writer = ImageIO.getImageWritersByFormatName("png").next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(path.toFile())) {
            writer.setOutput(ios);
            final ImageWriteParam param = writer.getDefaultWriteParam();
            final IIOMetadata metadata =
                    writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(image), param);
            final IIOMetadataNode root = new IIOMetadataNode("javax_imageio_png_1.0");
            final IIOMetadataNode ihdr = new IIOMetadataNode("IHDR");
            ihdr.setAttribute("width", Integer.toString(width));
            ihdr.setAttribute("height", Integer.toString(height));
            ihdr.setAttribute("bitDepth", "8");
            ihdr.setAttribute("colorType", "RGBAlpha");
            ihdr.setAttribute("compressionMethod", "deflate");
            ihdr.setAttribute("filterMethod", "adaptive");
            ihdr.setAttribute("interlaceMethod", "adam7");
            root.appendChild(ihdr);
            metadata.mergeTree("javax_imageio_png_1.0", root);
            writer.write(metadata, new IIOImage(image, null, metadata), param);
        } finally {
            writer.dispose();
        }
    }
}
