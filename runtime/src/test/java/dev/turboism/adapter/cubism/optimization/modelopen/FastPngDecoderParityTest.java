package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class FastPngDecoderParityTest {

    @Test
    void decodesAllFivePngFiltersBitIdenticallyAcrossSupportedColorTypes() throws Exception {
        final int width = 37;
        final int height = 29;
        final Random rng = new Random(0x5EED_CAFE);
        final int[] colorTypes = {2, 6};

        for (final int colorType : colorTypes) {
            final int bpp = colorType == 2 ? 3 : 4;
            final byte[][] rawRows = new byte[height][width * bpp];
            for (int y = 0; y < height; y++) {
                rng.nextBytes(rawRows[y]);
            }
            // Exercise every PNG filter mode (0..4) across consecutive rows and split IDAT into multiple chunks.
            final byte[] pngBytes = buildSyntheticPng(width, height, colorType, rawRows, 257);

            final BufferedImage refRaw = ImageIO.read(new ByteArrayInputStream(pngBytes));
            assertNotNull(refRaw);
            final int[] expected = refRaw.getRGB(0, 0, width, height, null, 0, width);

            final BufferedImage fast = FastPngDecoder.tryDecodeToIntArgb(pngBytes);
            assertNotNull(fast, "Expected fast decode for colorType=" + colorType);
            assertEquals(BufferedImage.TYPE_INT_ARGB, fast.getType());
            final int[] actual = ((DataBufferInt) fast.getRaster().getDataBuffer()).getData();
            assertArrayEquals(expected, actual, "Pixel mismatch for colorType=" + colorType);
        }

        // Grayscale color types delegate to ImageIO so JDK CS_GRAY conversion remains identical.
        assertNull(FastPngDecoder.tryDecodeToIntArgb(buildSyntheticPng(8, 8, 0, new byte[8][8], 64)));
        assertNull(FastPngDecoder.tryDecodeToIntArgb(buildSyntheticPng(8, 8, 4, new byte[8][16], 64)));
    }

    @Test
    void decodesImageIoWrittenPngsAndFallsBackSafelyOnUnsupportedInputs() throws Exception {
        final BufferedImage src = new BufferedImage(63, 47, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 47; y++) {
            for (int x = 0; x < 63; x++) {
                src.setRGB(x, y, ((x * 9 + y * 3) & 0xFF) << 24 | (x * 4) << 16 | (y * 5) << 8 | ((x ^ y) & 0xFF));
            }
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(src, "png", out));
        final byte[] bytes = out.toByteArray();

        final BufferedImage decoded = FastPngDecoder.tryDecodeToIntArgb(bytes);
        assertNotNull(decoded);
        assertArrayEquals(
                src.getRGB(0, 0, 63, 47, null, 0, 63),
                ((DataBufferInt) decoded.getRaster().getDataBuffer()).getData());

        // Non-PNG and indexed PNG must safely return null for ImageIO fallback.
        assertNull(FastPngDecoder.tryDecodeToIntArgb(new byte[] {1, 2, 3, 4, 5, 6, 7, 8}));
        final BufferedImage indexed = new BufferedImage(16, 16, BufferedImage.TYPE_BYTE_INDEXED);
        final ByteArrayOutputStream idxOut = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(indexed, "png", idxOut));
        assertNull(FastPngDecoder.tryDecodeToIntArgb(idxOut.toByteArray()));
    }

    @Test
    void releasesInputArrayAfterDecodingValidPng() throws Exception {
        final int width = 32;
        final int height = 24;
        final BufferedImage src = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                src.setRGB(x, y, ((x * 7 + y * 5) & 0xFF) << 24 | (x * 8) << 16 | (y * 10) << 8 | ((x ^ y) & 0xFF));
            }
        }
        final int[] expected = src.getRGB(0, 0, width, height, null, 0, width);

        final WeakReference<byte[]> inputRef = decodeValidPngAndReturnWeakRef(src, expected);
        assertWeakReferenceCleared(inputRef, "Valid PNG input byte[] remained pinned in ThreadLocal Inflater");
    }

    @Test
    void releasesInputArrayAfterTruncatedIdatPayload() throws Exception {
        final WeakReference<byte[]> inputRef = decodeTruncatedIdatAndReturnWeakRef();
        assertWeakReferenceCleared(inputRef, "Truncated IDAT input byte[] remained pinned in ThreadLocal Inflater");
    }

    @Test
    void releasesInputArrayAfterCorruptZlibStream() throws Exception {
        final WeakReference<byte[]> inputRef = decodeCorruptZlibAndReturnWeakRef();
        assertWeakReferenceCleared(inputRef, "Corrupt zlib input byte[] remained pinned in ThreadLocal Inflater");
    }

    @Test
    void decodesMultiIdatWithZeroLengthChunksAcrossAllFiltersAndColorTypes() throws Exception {
        final int width = 97;
        final int height = 41;
        final Random rng = new Random(0x2E80_1DA7L);
        final int[] colorTypes = {2, 6};

        for (final int colorType : colorTypes) {
            final int bpp = colorType == 2 ? 3 : 4;
            final byte[][] rawRows = new byte[height][width * bpp];
            for (int y = 0; y < height; y++) {
                rng.nextBytes(rawRows[y]);
            }
            final byte[] pngBytes = buildSyntheticPngWithZeroIdats(width, height, colorType, rawRows, 64);

            final BufferedImage refRaw = ImageIO.read(new ByteArrayInputStream(pngBytes));
            assertNotNull(refRaw);
            final int[] expected = refRaw.getRGB(0, 0, width, height, null, 0, width);

            final BufferedImage fast = FastPngDecoder.tryDecodeToIntArgb(pngBytes);
            assertNotNull(fast, "Expected fast decode with interspersed zero-length IDATs for colorType=" + colorType);
            assertEquals(BufferedImage.TYPE_INT_ARGB, fast.getType());
            final int[] actual = ((DataBufferInt) fast.getRaster().getDataBuffer()).getData();
            assertArrayEquals(expected, actual, "Pixel mismatch with zero-length IDATs for colorType=" + colorType);
        }

        // A PNG containing only zero-length IDAT chunks must return null without spinning.
        assertNull(FastPngDecoder.tryDecodeToIntArgb(wrapPngWithSingleIdat(16, 16, 6, new byte[0])));
    }

    @Test
    void decodesFourKTextureBitIdenticallyToImageIo() throws Exception {
        final int width = 4096;
        final int height = 4096;
        final BufferedImage src = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] srcPixels = ((DataBufferInt) src.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < height; y++) {
            final int rowOff = y * width;
            final int g = (y * 3) & 0xFF;
            final int a = ((y * 7) ^ 0xA5) & 0xFF;
            for (int x = 0; x < width; x++) {
                final int r = (x * 5 + y) & 0xFF;
                final int b = ((x ^ y) * 11) & 0xFF;
                srcPixels[rowOff + x] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(src, "png", out));
        final byte[] pngBytes = out.toByteArray();

        final BufferedImage decoded = FastPngDecoder.tryDecodeToIntArgb(pngBytes);
        assertNotNull(decoded, "Expected fast decode for 4K RGBA texture");
        assertEquals(BufferedImage.TYPE_INT_ARGB, decoded.getType());
        assertArrayEquals(
                srcPixels,
                ((DataBufferInt) decoded.getRaster().getDataBuffer()).getData(),
                "4K RGBA decoded pixels must match source bit-identically");

        // Also verify 4K-wide RGB with all 5 filters split across multiple IDATs.
        final int rgbHeight = 15;
        final Random rng = new Random(0x4B_86B1L);
        final byte[][] rgbRows = new byte[rgbHeight][width * 3];
        for (int y = 0; y < rgbHeight; y++) {
            rng.nextBytes(rgbRows[y]);
        }
        final byte[] rgbPng = buildSyntheticPng(width, rgbHeight, 2, rgbRows, 8192);
        final BufferedImage rgbRef = ImageIO.read(new ByteArrayInputStream(rgbPng));
        assertNotNull(rgbRef);
        final BufferedImage rgbFast = FastPngDecoder.tryDecodeToIntArgb(rgbPng);
        assertNotNull(rgbFast);
        assertArrayEquals(
                rgbRef.getRGB(0, 0, width, rgbHeight, null, 0, width),
                ((DataBufferInt) rgbFast.getRaster().getDataBuffer()).getData(),
                "4K-wide RGB decoded pixels must match ImageIO bit-identically");
    }

    @Test
    void decodesWideRowsAndTrimsOversizedRowBuffersAfterSuccessAndFailure() throws Exception {
        final Random rng = new Random(0xB16_80B5L);

        // 20,000x5 RGBA: rawRowLen = 80,001 (> 64 KiB retention cap, <= 128 KiB inflate chunk).
        final int mediumWide = 20_000;
        final int rows = 5;
        final byte[][] mediumRaw = new byte[rows][mediumWide * 4];
        for (int y = 0; y < rows; y++) {
            rng.nextBytes(mediumRaw[y]);
        }
        final byte[] mediumPng = buildSyntheticPng(mediumWide, rows, 6, mediumRaw, 4096);
        final BufferedImage mediumRef = ImageIO.read(new ByteArrayInputStream(mediumPng));
        assertNotNull(mediumRef);
        final BufferedImage mediumFast = FastPngDecoder.tryDecodeToIntArgb(mediumPng);
        assertNotNull(mediumFast);
        assertArrayEquals(
                mediumRef.getRGB(0, 0, mediumWide, rows, null, 0, mediumWide),
                ((DataBufferInt) mediumFast.getRaster().getDataBuffer()).getData(),
                "20,000px-wide RGBA must decode bit-identically");
        assertEquals(
                0,
                FastPngDecoder.retainedPrevRowBufferLengthOnCurrentThread(),
                "Oversized prevRow buffer (>64 KiB) must be trimmed after decode");
        assertEquals(
                0,
                FastPngDecoder.retainedCurRowBufferLengthOnCurrentThread(),
                "Oversized curRow buffer (>64 KiB) must be trimmed after decode");

        // 40,000x5 RGBA: rawRowLen = 160,001 (> 128 KiB inflate chunk, exercises wide-row path).
        final int ultraWide = 40_000;
        final byte[][] ultraRaw = new byte[rows][ultraWide * 4];
        for (int y = 0; y < rows; y++) {
            rng.nextBytes(ultraRaw[y]);
        }
        final byte[] ultraPng = buildSyntheticPng(ultraWide, rows, 6, ultraRaw, 8192);
        final BufferedImage ultraRef = ImageIO.read(new ByteArrayInputStream(ultraPng));
        assertNotNull(ultraRef);
        final BufferedImage ultraFast = FastPngDecoder.tryDecodeToIntArgb(ultraPng);
        assertNotNull(ultraFast);
        assertArrayEquals(
                ultraRef.getRGB(0, 0, ultraWide, rows, null, 0, ultraWide),
                ((DataBufferInt) ultraFast.getRaster().getDataBuffer()).getData(),
                "40,000px-wide RGBA (> chunk buffer) must decode bit-identically");
        assertEquals(
                0,
                FastPngDecoder.retainedPrevRowBufferLengthOnCurrentThread(),
                "Ultra-wide prevRow buffer must be trimmed after decode");
        assertEquals(
                0,
                FastPngDecoder.retainedCurRowBufferLengthOnCurrentThread(),
                "Ultra-wide curRow buffer must be trimmed after decode");

        // Truncated ultra-wide PNG must return null and still trim oversized row buffers in finally.
        final byte[] fullZlib = compressPngRows(ultraWide, rows, ultraRaw);
        final byte[] halfZlib = new byte[Math.max(1, fullZlib.length / 2)];
        System.arraycopy(fullZlib, 0, halfZlib, 0, halfZlib.length);
        final byte[] truncatedUltraPng = wrapPngWithSingleIdat(ultraWide, rows, 6, halfZlib);
        assertNull(FastPngDecoder.tryDecodeToIntArgb(truncatedUltraPng));
        assertEquals(
                0,
                FastPngDecoder.retainedPrevRowBufferLengthOnCurrentThread(),
                "Ultra-wide prevRow buffer must be trimmed after failed decode");
        assertEquals(
                0,
                FastPngDecoder.retainedCurRowBufferLengthOnCurrentThread(),
                "Ultra-wide curRow buffer must be trimmed after failed decode");
    }

    @Test
    void scratchHolderDoesNotRetainInflaterInstance() {
        for (final Class<?> nested : FastPngDecoder.class.getDeclaredClasses()) {
            if ("DecoderScratch".equals(nested.getSimpleName())) {
                for (final Field field : nested.getDeclaredFields()) {
                    assertFalse(
                            Inflater.class.isAssignableFrom(field.getType()),
                            "DecoderScratch must not retain an Inflater field: " + field.getName());
                }
            }
        }
    }

    @Test
    void concurrentDecodesReuseBoundedInflaterPoolAndStayBitIdentical() throws Exception {
        final int width = 128;
        final int height = 64;
        final Random rng = new Random(0x1AF1_A7E5L);
        final byte[][] rawRows = new byte[height][width * 4];
        for (int y = 0; y < height; y++) {
            rng.nextBytes(rawRows[y]);
        }
        final byte[] pngBytes = buildSyntheticPng(width, height, 6, rawRows, 1024);
        final BufferedImage ref = ImageIO.read(new ByteArrayInputStream(pngBytes));
        assertNotNull(ref);
        final int[] expected = ref.getRGB(0, 0, width, height, null, 0, width);

        final int callers = Math.max(16, FastPngDecoder.INFLATER_POOL_CAPACITY * 2);
        final ExecutorService executor = Executors.newFixedThreadPool(callers);
        final CyclicBarrier startGate = new CyclicBarrier(callers);
        try {
            final List<Future<int[]>> futures = new ArrayList<>(callers);
            for (int i = 0; i < callers; i++) {
                futures.add(executor.submit(() -> {
                    startGate.await();
                    final BufferedImage decoded = FastPngDecoder.tryDecodeToIntArgb(pngBytes);
                    assertNotNull(decoded);
                    return ((DataBufferInt) decoded.getRaster().getDataBuffer()).getData();
                }));
            }
            for (final Future<int[]> future : futures) {
                assertArrayEquals(expected, future.get(), "Concurrent fast PNG decodes must stay bit-identical");
            }
        } finally {
            executor.shutdownNow();
        }

        final int pooled = FastPngDecoder.pooledInflaterCount();
        assertTrue(pooled >= 1, "Inflater pool must retain reusable instances after concurrent burst");
        assertTrue(
                pooled <= FastPngDecoder.INFLATER_POOL_CAPACITY,
                "Inflater pool must stay capped at INFLATER_POOL_CAPACITY");
    }

    @Test
    void releaseInflaterEndsExcessAndFailedResetInstances() {
        for (int i = 0; i < FastPngDecoder.INFLATER_POOL_CAPACITY; i++) {
            FastPngDecoder.releaseInflater(new Inflater());
        }
        assertEquals(FastPngDecoder.INFLATER_POOL_CAPACITY, FastPngDecoder.pooledInflaterCount());

        final AtomicInteger excessResets = new AtomicInteger();
        final AtomicInteger excessEnds = new AtomicInteger();
        final Inflater excess = new Inflater() {
            @Override
            public void reset() {
                excessResets.incrementAndGet();
                super.reset();
            }

            @Override
            public void end() {
                excessEnds.incrementAndGet();
                super.end();
            }
        };
        FastPngDecoder.releaseInflater(excess);
        assertEquals(1, excessResets.get(), "Excess inflater must be reset before pool offer");
        assertEquals(1, excessEnds.get(), "Excess inflater must be ended when pool is full");
        assertEquals(FastPngDecoder.INFLATER_POOL_CAPACITY, FastPngDecoder.pooledInflaterCount());

        final AtomicInteger failedEnds = new AtomicInteger();
        final Inflater failingReset = new Inflater() {
            @Override
            public void reset() {
                throw new IllegalStateException("simulated reset failure");
            }

            @Override
            public void end() {
                failedEnds.incrementAndGet();
                super.end();
            }
        };
        assertThrows(IllegalStateException.class, () -> FastPngDecoder.releaseInflater(failingReset));
        assertEquals(1, failedEnds.get(), "Inflater must be ended when reset() throws");
        assertEquals(FastPngDecoder.INFLATER_POOL_CAPACITY, FastPngDecoder.pooledInflaterCount());
    }

    private static WeakReference<byte[]> decodeValidPngAndReturnWeakRef(
            final BufferedImage src, final int[] expectedPixels) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(src, "png", out));
        final byte[] pngBytes = out.toByteArray();
        final BufferedImage decoded = FastPngDecoder.tryDecodeToIntArgb(pngBytes);
        assertNotNull(decoded);
        assertEquals(BufferedImage.TYPE_INT_ARGB, decoded.getType());
        assertArrayEquals(expectedPixels, ((DataBufferInt) decoded.getRaster().getDataBuffer()).getData());
        return new WeakReference<>(pngBytes);
    }

    private static WeakReference<byte[]> decodeTruncatedIdatAndReturnWeakRef() throws IOException {
        final int width = 16;
        final int height = 16;
        final byte[][] rawRows = new byte[height][width * 4];
        new Random(0x1234_5678).nextBytes(rawRows[0]);
        for (int y = 1; y < height; y++) {
            System.arraycopy(rawRows[0], 0, rawRows[y], 0, rawRows[y].length);
        }
        final byte[] zbytes = compressPngRows(width, height, rawRows);
        final byte[] truncatedZlib = new byte[Math.max(1, zbytes.length / 2)];
        System.arraycopy(zbytes, 0, truncatedZlib, 0, truncatedZlib.length);

        final byte[] pngBytes = wrapPngWithSingleIdat(width, height, 6, truncatedZlib);
        assertNull(FastPngDecoder.tryDecodeToIntArgb(pngBytes));
        return new WeakReference<>(pngBytes);
    }

    private static WeakReference<byte[]> decodeCorruptZlibAndReturnWeakRef() throws IOException {
        final byte[] corruptZlib = new byte[] {0x78, (byte) 0x9C, (byte) 0xFF, (byte) 0xFF, 0x00, 0x01, 0x02, 0x03};
        final byte[] pngBytes = wrapPngWithSingleIdat(16, 16, 6, corruptZlib);
        assertNull(FastPngDecoder.tryDecodeToIntArgb(pngBytes));
        return new WeakReference<>(pngBytes);
    }

    private static byte[] wrapPngWithSingleIdat(
            final int width, final int height, final int colorType, final byte[] idatPayload) throws IOException {
        final ByteArrayOutputStream png = new ByteArrayOutputStream();
        png.write(new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
        final ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        writeIntBe(ihdr, width);
        writeIntBe(ihdr, height);
        ihdr.write(8);
        ihdr.write(colorType);
        ihdr.write(0);
        ihdr.write(0);
        ihdr.write(0);
        writeChunk(png, "IHDR", ihdr.toByteArray());
        writeChunk(png, "IDAT", idatPayload);
        writeChunk(png, "IEND", new byte[0]);
        return png.toByteArray();
    }

    private static void assertWeakReferenceCleared(final WeakReference<byte[]> ref, final String message)
            throws InterruptedException {
        for (int attempt = 0; attempt < 50 && ref.get() != null; attempt++) {
            System.gc();
            Thread.sleep(10L);
        }
        assertNull(ref.get(), message);
    }

    private static byte[] compressPngRows(final int width, final int height, final byte[][] rawRows) {
        final int bpp = rawRows[0].length / width;
        final ByteArrayOutputStream unfiltered = new ByteArrayOutputStream();
        final byte[] zeroPrev = new byte[rawRows[0].length];
        for (int y = 0; y < height; y++) {
            final int filter = y % 5;
            final byte[] cur = rawRows[y];
            final byte[] prev = y == 0 ? zeroPrev : rawRows[y - 1];
            unfiltered.write(filter);
            for (int i = 0; i < cur.length; i++) {
                final int x = cur[i] & 0xFF;
                final int a = i >= bpp ? (cur[i - bpp] & 0xFF) : 0;
                final int b = prev[i] & 0xFF;
                final int c = i >= bpp ? (prev[i - bpp] & 0xFF) : 0;
                final int outByte =
                        switch (filter) {
                            case 0 -> x;
                            case 1 -> x - a;
                            case 2 -> x - b;
                            case 3 -> x - ((a + b) >>> 1);
                            case 4 -> x - paeth(a, b, c);
                            default -> throw new AssertionError();
                        };
                unfiltered.write(outByte & 0xFF);
            }
        }
        final byte[] rawStream = unfiltered.toByteArray();
        final Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION);
        deflater.setInput(rawStream);
        deflater.finish();
        final ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        final byte[] tmp = new byte[4096];
        while (!deflater.finished()) {
            final int n = deflater.deflate(tmp);
            if (n > 0) {
                compressed.write(tmp, 0, n);
            }
        }
        deflater.end();
        return compressed.toByteArray();
    }

    private static byte[] buildSyntheticPng(
            final int width, final int height, final int colorType, final byte[][] rawRows, final int maxIdatChunk)
            throws IOException {
        final byte[] zbytes = compressPngRows(width, height, rawRows);

        final ByteArrayOutputStream png = new ByteArrayOutputStream();
        png.write(new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
        final ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        writeIntBe(ihdr, width);
        writeIntBe(ihdr, height);
        ihdr.write(8);
        ihdr.write(colorType);
        ihdr.write(0);
        ihdr.write(0);
        ihdr.write(0);
        writeChunk(png, "IHDR", ihdr.toByteArray());
        for (int off = 0; off < zbytes.length; off += maxIdatChunk) {
            final int chunkLen = Math.min(maxIdatChunk, zbytes.length - off);
            final byte[] slice = new byte[chunkLen];
            System.arraycopy(zbytes, off, slice, 0, chunkLen);
            writeChunk(png, "IDAT", slice);
        }
        writeChunk(png, "IEND", new byte[0]);
        return png.toByteArray();
    }

    private static byte[] buildSyntheticPngWithZeroIdats(
            final int width, final int height, final int colorType, final byte[][] rawRows, final int maxIdatChunk)
            throws IOException {
        final byte[] zbytes = compressPngRows(width, height, rawRows);

        final ByteArrayOutputStream png = new ByteArrayOutputStream();
        png.write(new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
        final ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        writeIntBe(ihdr, width);
        writeIntBe(ihdr, height);
        ihdr.write(8);
        ihdr.write(colorType);
        ihdr.write(0);
        ihdr.write(0);
        ihdr.write(0);
        writeChunk(png, "IHDR", ihdr.toByteArray());
        writeChunk(png, "IDAT", new byte[0]);
        for (int off = 0; off < zbytes.length; off += maxIdatChunk) {
            final int chunkLen = Math.min(maxIdatChunk, zbytes.length - off);
            final byte[] slice = new byte[chunkLen];
            System.arraycopy(zbytes, off, slice, 0, chunkLen);
            writeChunk(png, "IDAT", slice);
            writeChunk(png, "IDAT", new byte[0]);
        }
        writeChunk(png, "IEND", new byte[0]);
        return png.toByteArray();
    }

    private static int paeth(final int a, final int b, final int c) {
        final int p = a + b - c;
        final int pa = Math.abs(p - a);
        final int pb = Math.abs(p - b);
        final int pc = Math.abs(p - c);
        return (pa <= pb && pa <= pc) ? a : (pb <= pc ? b : c);
    }

    private static void writeChunk(final ByteArrayOutputStream out, final String type, final byte[] payload)
            throws IOException {
        writeIntBe(out, payload.length);
        final byte[] typeBytes = type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        out.write(typeBytes);
        out.write(payload);
        final CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(payload);
        writeIntBe(out, (int) crc.getValue());
    }

    private static void writeIntBe(final ByteArrayOutputStream out, final int v) {
        out.write((v >>> 24) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write(v & 0xFF);
    }
}
