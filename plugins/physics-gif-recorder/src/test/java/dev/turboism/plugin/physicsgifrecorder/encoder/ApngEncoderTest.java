package dev.turboism.plugin.physicsgifrecorder.encoder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ApngEncoderTest {

    private static final int WIDTH = 8;
    private static final int HEIGHT = 6;
    private static final int DELAY_MILLIS = 33;

    @Test
    void writesAValidAnimatedPngWithEveryFrameAndChunkChecksum(final @TempDir Path directory) throws Exception {
        final Path file = directory.resolve("recording.png");
        try (var encoder = new ApngEncoder(file, WIDTH, HEIGHT)) {
            encoder.append(frame(0x40), DELAY_MILLIS);
            encoder.append(frame(0x80), DELAY_MILLIS);
        }

        final List<Chunk> chunks = chunks(Files.readAllBytes(file));
        assertEquals(
                List.of("IHDR", "acTL", "fcTL", "IDAT", "fcTL", "fdAT", "IEND"),
                chunks.stream().map(Chunk::type).toList(),
                "chunk order defines the animation");
        for (Chunk chunk : chunks) {
            assertEquals(chunk.crc(), chunk.computedCrc(), "checksum of " + chunk.type());
        }
        final Chunk header = chunks.get(0);
        assertEquals(WIDTH, readInt(header.data(), 0), "declared width");
        assertEquals(HEIGHT, readInt(header.data(), 4), "declared height");
        assertEquals(2, readInt(chunks.get(1).data(), 0), "the frame count is patched when the file closes");
        assertEquals(0, readInt(chunks.get(1).data(), 4), "an infinite loop");
    }

    @Test
    void frameControlCarriesTheDelayInThousandths(final @TempDir Path directory) throws Exception {
        final Path file = directory.resolve("timing.png");
        try (var encoder = new ApngEncoder(file, WIDTH, HEIGHT)) {
            encoder.append(frame(0x20), DELAY_MILLIS);
        }
        final Chunk control = chunks(Files.readAllBytes(file)).get(2);
        assertEquals("fcTL", control.type());
        assertEquals(DELAY_MILLIS, ((control.data()[20] & 0xFF) << 8) | (control.data()[21] & 0xFF), "delay numerator");
        assertEquals(1000, ((control.data()[22] & 0xFF) << 8) | (control.data()[23] & 0xFF), "delay denominator");
    }

    @Test
    void rejectsAFrameWhoseSizeDiffersFromTheDeclaredCanvas(final @TempDir Path directory) throws Exception {
        final Path file = directory.resolve("mismatch.png");
        assertThrows(IOException.class, () -> {
            try (var encoder = new ApngEncoder(file, WIDTH, HEIGHT)) {
                encoder.append(new BufferedImage(WIDTH + 1, HEIGHT, BufferedImage.TYPE_INT_ARGB), DELAY_MILLIS);
            }
        });
    }

    @Test
    void encodesIndexedFramesWithTransparencyAndChangingLocalPalettesBitExact(final @TempDir Path directory)
            throws Exception {
        final IndexColorModel paletteA = indexedPalette(17, 2);
        final IndexColorModel paletteB = indexedPalette(91, 5);
        final BufferedImage frame0 = indexedFrame(WIDTH, HEIGHT, paletteA, 0);
        final BufferedImage frame1 = indexedFrame(WIDTH, HEIGHT, paletteB, 3);
        final BufferedImage frame2 = indexedFrame(WIDTH, HEIGHT, paletteB, 7);

        final Path file = directory.resolve("indexed.png");
        try (var encoder = new ApngEncoder(file, WIDTH, HEIGHT)) {
            encoder.append(frame0, DELAY_MILLIS);
            encoder.append(frame1, DELAY_MILLIS);
            encoder.append(frame2, DELAY_MILLIS);
        }

        assertFramesMatch(file, List.of(frame0, frame1, frame2));
    }

    @Test
    void encodesIntArgbAndIntRgbFramesWithExpectedAlphaBytes(final @TempDir Path directory) throws Exception {
        final BufferedImage argbFrame = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        final int[] argbPixels = ((DataBufferInt) argbFrame.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < argbPixels.length; i++) {
            final int alpha = (i % 3 == 0) ? 0x00 : ((i % 3 == 1) ? 0x7F : 0xFF);
            argbPixels[i] = (alpha << 24) | (((i * 19) & 0xFF) << 16) | (((i * 37) & 0xFF) << 8) | ((i * 53) & 0xFF);
        }

        final BufferedImage rgbFrame = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        final int[] rgbPixels = ((DataBufferInt) rgbFrame.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < rgbPixels.length; i++) {
            // Deliberately seed non-FF upper bits to verify TYPE_INT_RGB always writes alpha 0xFF.
            rgbPixels[i] =
                    ((i & 0x7F) << 24) | (((i * 13) & 0xFF) << 16) | (((i * 29) & 0xFF) << 8) | ((i * 41) & 0xFF);
        }

        final Path file = directory.resolve("int-formats.png");
        try (var encoder = new ApngEncoder(file, WIDTH, HEIGHT)) {
            encoder.append(argbFrame, DELAY_MILLIS);
            encoder.append(rgbFrame, DELAY_MILLIS);
        }

        assertFramesMatch(file, List.of(argbFrame, rgbFrame));
    }

    @Test
    void encodesSubimagesWithNonZeroOffsetsAcrossFastPaths(final @TempDir Path directory) throws Exception {
        final int canvasWidth = WIDTH + 5;
        final int canvasHeight = HEIGHT + 4;
        final BufferedImage indexedCanvas = indexedFrame(canvasWidth, canvasHeight, indexedPalette(33, 4), 1);
        final BufferedImage argbCanvas = new BufferedImage(canvasWidth, canvasHeight, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage rgbCanvas = new BufferedImage(canvasWidth, canvasHeight, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < canvasHeight; y++) {
            for (int x = 0; x < canvasWidth; x++) {
                final int alpha = ((x + y) % 4) * 0x55;
                final int rgb = ((x * 23) & 0xFF) << 16 | ((y * 31) & 0xFF) << 8 | (((x ^ y) * 17) & 0xFF);
                argbCanvas.setRGB(x, y, (alpha << 24) | rgb);
                rgbCanvas.setRGB(x, y, 0xFF000000 | rgb);
            }
        }

        final BufferedImage indexedSub = indexedCanvas.getSubimage(3, 2, WIDTH, HEIGHT);
        final BufferedImage argbSub = argbCanvas.getSubimage(2, 3, WIDTH, HEIGHT);
        final BufferedImage rgbSub = rgbCanvas.getSubimage(4, 1, WIDTH, HEIGHT);

        final Path file = directory.resolve("subimages.png");
        try (var encoder = new ApngEncoder(file, WIDTH, HEIGHT)) {
            encoder.append(indexedSub, DELAY_MILLIS);
            encoder.append(argbSub, DELAY_MILLIS);
            encoder.append(rgbSub, DELAY_MILLIS);
        }

        assertFramesMatch(file, List.of(indexedSub, argbSub, rgbSub));
    }

    @Test
    void encodesFallbackImageTypesBitExact(final @TempDir Path directory) throws Exception {
        final BufferedImage abgrFrame = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_4BYTE_ABGR);
        final BufferedImage bgrFrame = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_3BYTE_BGR);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                final int alpha = (x == y) ? 0x00 : ((x * 32) & 0xFF);
                final int rgb = (((x * 27) & 0xFF) << 16) | (((y * 43) & 0xFF) << 8) | (((x + y) * 19) & 0xFF);
                abgrFrame.setRGB(x, y, (alpha << 24) | rgb);
                bgrFrame.setRGB(x, y, 0xFF000000 | rgb);
            }
        }

        final Path file = directory.resolve("fallback.png");
        try (var encoder = new ApngEncoder(file, WIDTH, HEIGHT)) {
            encoder.append(abgrFrame, DELAY_MILLIS);
            encoder.append(bgrFrame, DELAY_MILLIS);
        }

        assertFramesMatch(file, List.of(abgrFrame, bgrFrame));
    }

    @Test
    void closeIsIdempotentAndRejectsSubsequentAppends(final @TempDir Path directory) throws Exception {
        final Path file = directory.resolve("lifecycle.png");
        final BufferedImage onlyFrame = frame(0x60);
        final var encoder = new ApngEncoder(file, WIDTH, HEIGHT);
        encoder.append(onlyFrame, DELAY_MILLIS);
        encoder.close();
        encoder.close();

        assertThrows(IllegalStateException.class, () -> encoder.append(onlyFrame, DELAY_MILLIS));
        assertFramesMatch(file, List.of(onlyFrame));
    }

    @Test
    void writeFramesPreservesTrueColorRgbaGradientsBitExactWithoutGifQuantization(final @TempDir Path directory)
            throws Exception {
        final BufferedImage frame0 = PngSequenceExporterTest.gradientRgbaFrame(32, 24, 0);
        final BufferedImage frame1 = PngSequenceExporterTest.gradientRgbaFrame(32, 24, 55);
        final Path png0 = directory.resolve("frame_000001.png");
        final Path png1 = directory.resolve("frame_000002.png");
        javax.imageio.ImageIO.write(frame0, "png", png0.toFile());
        javax.imageio.ImageIO.write(frame1, "png", png1.toFile());

        final Path output = directory.resolve("truecolor.png");
        ApngEncoder.writeFrames(List.of(png0, png1), output, DELAY_MILLIS, 32, 24, true, java.awt.Color.WHITE);

        assertFramesMatch(output, List.of(frame0, frame1));
    }

    @Test
    void writeFramesSupportsScalingAndSolidBackgroundCompositing(final @TempDir Path directory) throws Exception {
        final BufferedImage source = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                source.setRGB(x, y, x < 8 ? 0x00000000 : 0xFF00AAFF);
            }
        }
        final Path png0 = directory.resolve("frame_000001.png");
        javax.imageio.ImageIO.write(source, "png", png0.toFile());

        final Path output = directory.resolve("flattened.png");
        final java.awt.Color matte = new java.awt.Color(0x22, 0x33, 0x44);
        ApngEncoder.writeFrames(List.of(png0), output, DELAY_MILLIS, 8, 8, false, matte);

        final List<Chunk> chunks = chunks(Files.readAllBytes(output));
        assertEquals(8, readInt(chunks.get(0).data(), 0));
        assertEquals(8, readInt(chunks.get(0).data(), 4));
        assertEquals(1, readInt(chunks.get(1).data(), 0));
        final byte[] scanlines = inflate(chunks.get(3).data());
        // Pixel (0, 4): row 4 starts at 4 * (8 * 4 + 1), +1 filter byte.
        final int pixelOffset = 4 * (8 * 4 + 1) + 1;
        assertEquals((byte) 0x22, scanlines[pixelOffset]);
        assertEquals((byte) 0x33, scanlines[pixelOffset + 1]);
        assertEquals((byte) 0x44, scanlines[pixelOffset + 2]);
        assertEquals((byte) 0xFF, scanlines[pixelOffset + 3]);
    }

    @Test
    void writeFramesReportsFrameEncodingProgress(final @TempDir Path directory) throws Exception {
        final Path png0 = directory.resolve("frame_000001.png");
        final Path png1 = directory.resolve("frame_000002.png");
        final Path png2 = directory.resolve("frame_000003.png");
        javax.imageio.ImageIO.write(frame(0x20), "png", png0.toFile());
        javax.imageio.ImageIO.write(frame(0x40), "png", png1.toFile());
        javax.imageio.ImageIO.write(frame(0x60), "png", png2.toFile());

        final List<String> events = new ArrayList<>();
        ApngEncoder.writeFrames(
                List.of(png0, png1, png2),
                directory.resolve("progress.png"),
                DELAY_MILLIS,
                WIDTH,
                HEIGHT,
                true,
                java.awt.Color.WHITE,
                (phase, completed, total) -> events.add(phase + ":" + completed + "/" + total));

        assertEquals(List.of("ENCODING:1/3", "ENCODING:2/3", "ENCODING:3/3"), events);
    }

    @Test
    void writeFramesMatchesSequentialEncodingByteForByteAcrossMultiFrameParallelPipeline(final @TempDir Path directory)
            throws Exception {
        final int frameCount = 16;
        final List<Path> staged = new ArrayList<>(frameCount);
        final List<BufferedImage> originals = new ArrayList<>(frameCount);
        for (int index = 0; index < frameCount; index++) {
            final BufferedImage frame = PngSequenceExporterTest.gradientRgbaFrame(32, 24, index * 11);
            originals.add(frame);
            final Path png = directory.resolve(String.format("apng_%02d.png", index));
            javax.imageio.ImageIO.write(frame, "png", png.toFile());
            staged.add(png);
        }

        final Path parallelTransparent = directory.resolve("parallel-transparent.png");
        ApngEncoder.writeFrames(staged, parallelTransparent, DELAY_MILLIS, 32, 24, true, java.awt.Color.WHITE);
        assertFramesMatch(parallelTransparent, originals);
        final byte[] expectedFirstIdat = ApngEncoder.extractPassthroughIdat(Files.readAllBytes(staged.get(0)), 32, 24);
        assertNotNull(expectedFirstIdat, "same-size 8-bit RGBA staged PNG should qualify for IDAT passthrough");
        final List<Chunk> transparentChunks = chunks(Files.readAllBytes(parallelTransparent));
        assertArrayEquals(
                expectedFirstIdat,
                transparentChunks.get(3).data(),
                "first frame IDAT should pass through staged PNG IDAT bytes without re-encoding");

        final java.awt.Color matte = new java.awt.Color(0x12, 0x34, 0x56);
        final Path parallelScaled = directory.resolve("parallel-scaled.png");
        final Path sequentialScaled = directory.resolve("sequential-scaled.png");
        ApngEncoder.writeFrames(staged, parallelScaled, DELAY_MILLIS, 16, 12, false, matte);
        try (var encoder = new ApngEncoder(sequentialScaled, 16, 12)) {
            for (Path path : staged) {
                encoder.append(
                        FrameImageProcessor.prepare(FrameImageProcessor.readPng(path), 16, 12, false, matte),
                        DELAY_MILLIS);
            }
        }
        assertArrayEquals(
                Files.readAllBytes(sequentialScaled),
                Files.readAllBytes(parallelScaled),
                "parallel scaled/matte APNG must match sequential baseline byte-for-byte");
    }

    @Test
    void writeFramesFallsBackWhenStagedPngIsNotEightBitRgba(final @TempDir Path directory) throws Exception {
        final BufferedImage rgbFrame = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                final int r = (x * 31) & 0xFF;
                final int g = (y * 41) & 0xFF;
                final int b = ((x + y) * 19) & 0xFF;
                rgbFrame.setRGB(x, y, 0xFF000000 | (r << 16) | (g << 8) | b);
            }
        }
        final Path rgbPng = directory.resolve("rgb_color_type_2.png");
        javax.imageio.ImageIO.write(rgbFrame, "png", rgbPng.toFile());
        assertNull(
                ApngEncoder.extractPassthroughIdat(Files.readAllBytes(rgbPng), WIDTH, HEIGHT),
                "colorType=2 RGB PNG must not pass through into colorType=6 APNG");

        final Path output = directory.resolve("rgb-fallback.png");
        ApngEncoder.writeFrames(List.of(rgbPng), output, DELAY_MILLIS, WIDTH, HEIGHT, true, java.awt.Color.WHITE);

        assertFramesMatch(output, List.of(rgbFrame));
    }

    @Test
    void writeFramesPassesThroughMultiIdatPngBitExact(final @TempDir Path directory) throws Exception {
        final BufferedImage frame0 = PngSequenceExporterTest.gradientRgbaFrame(24, 16, 7);
        final BufferedImage frame1 = PngSequenceExporterTest.gradientRgbaFrame(24, 16, 61);
        final Path singleIdat0 = directory.resolve("single0.png");
        final Path singleIdat1 = directory.resolve("single1.png");
        javax.imageio.ImageIO.write(frame0, "png", singleIdat0.toFile());
        javax.imageio.ImageIO.write(frame1, "png", singleIdat1.toFile());

        final byte[] multiIdatBytes0 = splitIdatChunks(Files.readAllBytes(singleIdat0), 3);
        final byte[] multiIdatBytes1 = splitIdatChunks(Files.readAllBytes(singleIdat1), 4);
        final Path multiPng0 = directory.resolve("multi0.png");
        final Path multiPng1 = directory.resolve("multi1.png");
        Files.write(multiPng0, multiIdatBytes0);
        Files.write(multiPng1, multiIdatBytes1);

        final byte[] expectedConcat0 = ApngEncoder.extractPassthroughIdat(multiIdatBytes0, 24, 16);
        assertNotNull(expectedConcat0, "multi-IDAT 8-bit RGBA PNG should qualify for passthrough");

        final Path output = directory.resolve("multi-idat.png");
        ApngEncoder.writeFrames(
                List.of(multiPng0, multiPng1), output, DELAY_MILLIS, 24, 16, true, java.awt.Color.WHITE);

        final List<Chunk> outputChunks = chunks(Files.readAllBytes(output));
        assertArrayEquals(
                expectedConcat0,
                outputChunks.get(3).data(),
                "multi-IDAT frame should concatenate IDAT payloads on passthrough");
        assertFramesMatch(output, List.of(frame0, frame1));
    }

    @Test
    void writeFramesFallsBackWhenStagedPngContainsTrnsOrIncompatibleChunks(final @TempDir Path directory)
            throws Exception {
        final BufferedImage rgbFrame = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                rgbFrame.setRGB(x, y, (x == 0 && y == 0) ? 0xFF112233 : 0xFF445566);
            }
        }
        final Path baseRgb = directory.resolve("base-rgb.png");
        javax.imageio.ImageIO.write(rgbFrame, "png", baseRgb.toFile());
        // Insert a valid 6-byte tRNS chunk (RGB color key 0x0011, 0x0022, 0x0033) before IDAT.
        final byte[] trnsPayload = {0x00, 0x11, 0x00, 0x22, 0x00, 0x33};
        final byte[] rgbWithTrns = insertChunkBeforeIdat(Files.readAllBytes(baseRgb), "tRNS", trnsPayload);
        final Path trnsPng = directory.resolve("rgb-trns.png");
        Files.write(trnsPng, rgbWithTrns);

        final Path output = directory.resolve("trns-fallback.png");
        ApngEncoder.writeFrames(List.of(trnsPng), output, DELAY_MILLIS, WIDTH, HEIGHT, true, java.awt.Color.WHITE);
        final BufferedImage expectedDecoded = FrameImageProcessor.readPng(trnsPng);
        assertFramesMatch(output, List.of(expectedDecoded));

        // Verify extractPassthroughIdat rejects incompatible chunks even on 8-bit RGBA PNGs.
        final Path rgbaPath = directory.resolve("rgba.png");
        javax.imageio.ImageIO.write(frame(0x55), "png", rgbaPath.toFile());
        final byte[] validRgba = Files.readAllBytes(rgbaPath);
        assertNotNull(ApngEncoder.extractPassthroughIdat(validRgba, WIDTH, HEIGHT));
        assertNull(ApngEncoder.extractPassthroughIdat(validRgba, WIDTH + 1, HEIGHT));
        assertNull(ApngEncoder.extractPassthroughIdat(
                insertChunkBeforeIdat(validRgba, "tRNS", new byte[] {0}), WIDTH, HEIGHT));
        assertNull(ApngEncoder.extractPassthroughIdat(
                insertChunkBeforeIdat(validRgba, "PLTE", new byte[] {0, 0, 0}), WIDTH, HEIGHT));
        assertNull(ApngEncoder.extractPassthroughIdat(
                insertChunkBeforeIdat(validRgba, "acTL", new byte[8]), WIDTH, HEIGHT));
        assertNull(ApngEncoder.extractPassthroughIdat(
                insertChunkBeforeIdat(validRgba, "fcTL", new byte[26]), WIDTH, HEIGHT));
        assertNull(ApngEncoder.extractPassthroughIdat(
                insertChunkBeforeIdat(validRgba, "fdAT", new byte[8]), WIDTH, HEIGHT));
        assertNull(ApngEncoder.extractPassthroughIdat(Arrays.copyOf(validRgba, validRgba.length - 4), WIDTH, HEIGHT));
    }

    @Test
    void writeFramesRejectsCorruptedStagedPng(final @TempDir Path directory) throws Exception {
        final Path corrupt = directory.resolve("corrupt.png");
        Files.write(corrupt, new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 5});

        final Path output = directory.resolve("corrupt-out.png");
        assertThrows(
                IOException.class,
                () -> ApngEncoder.writeFrames(
                        List.of(corrupt), output, DELAY_MILLIS, WIDTH, HEIGHT, true, java.awt.Color.WHITE));
    }

    @Test
    void extractAbgrByteScanlinesSupportsFullImagesAndSubimages(final @TempDir Path directory) throws Exception {
        final int canvasWidth = WIDTH + 4;
        final int canvasHeight = HEIGHT + 3;
        final BufferedImage abgrCanvas = new BufferedImage(canvasWidth, canvasHeight, BufferedImage.TYPE_4BYTE_ABGR);
        for (int y = 0; y < canvasHeight; y++) {
            for (int x = 0; x < canvasWidth; x++) {
                final int alpha = ((x + y) % 5) * 0x3F;
                final int rgb = (((x * 29) & 0xFF) << 16) | (((y * 47) & 0xFF) << 8) | (((x ^ y) * 31) & 0xFF);
                abgrCanvas.setRGB(x, y, (alpha << 24) | rgb);
            }
        }
        final BufferedImage abgrSub = abgrCanvas.getSubimage(2, 1, WIDTH, HEIGHT);
        final byte[] fullScanlines = new byte[(canvasWidth * 4 + 1) * canvasHeight];
        final byte[] subScanlines = new byte[(WIDTH * 4 + 1) * HEIGHT];

        assertTrue(ApngEncoder.extractAbgrByteScanlinesInto(abgrCanvas, canvasWidth, canvasHeight, fullScanlines));
        assertArrayEquals(expectedScanlines(abgrCanvas), fullScanlines);

        assertTrue(ApngEncoder.extractAbgrByteScanlinesInto(abgrSub, WIDTH, HEIGHT, subScanlines));
        assertArrayEquals(expectedScanlines(abgrSub), subScanlines);

        final BufferedImage bgrFrame = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_3BYTE_BGR);
        assertFalse(ApngEncoder.extractAbgrByteScanlinesInto(bgrFrame, WIDTH, HEIGHT, subScanlines));

        final Path sequentialOut = directory.resolve("abgr-sub.png");
        try (var encoder = new ApngEncoder(sequentialOut, WIDTH, HEIGHT)) {
            encoder.append(abgrSub, DELAY_MILLIS);
        }
        assertFramesMatch(sequentialOut, List.of(abgrSub));
    }

    private static void assertFramesMatch(final Path file, final List<BufferedImage> expectedFrames) throws Exception {
        final List<Chunk> chunks = chunks(Files.readAllBytes(file));
        for (Chunk chunk : chunks) {
            assertEquals(chunk.crc(), chunk.computedCrc(), "checksum of " + chunk.type());
        }
        assertEquals("IHDR", chunks.get(0).type());
        assertEquals("acTL", chunks.get(1).type());
        assertEquals(expectedFrames.size(), readInt(chunks.get(1).data(), 0), "patched acTL frame count");
        assertEquals("IEND", chunks.get(chunks.size() - 1).type());

        int expectedSequence = 0;
        int chunkIndex = 2;
        for (int frameIndex = 0; frameIndex < expectedFrames.size(); frameIndex++) {
            final Chunk fctl = chunks.get(chunkIndex++);
            assertEquals("fcTL", fctl.type(), "frame control chunk for frame " + frameIndex);
            assertEquals(expectedSequence++, readInt(fctl.data(), 0), "fcTL sequence number");

            final Chunk dataChunk = chunks.get(chunkIndex++);
            final byte[] compressed;
            if (frameIndex == 0) {
                assertEquals("IDAT", dataChunk.type(), "first frame uses IDAT");
                compressed = dataChunk.data();
            } else {
                assertEquals("fdAT", dataChunk.type(), "subsequent frames use fdAT");
                assertEquals(expectedSequence++, readInt(dataChunk.data(), 0), "fdAT sequence number");
                compressed = Arrays.copyOfRange(dataChunk.data(), 4, dataChunk.data().length);
            }
            final BufferedImage expectedFrame = expectedFrames.get(frameIndex);
            assertArrayEquals(
                    expectedRgbaPixels(expectedFrame),
                    unfilterRgbaScanlines(inflate(compressed), expectedFrame.getWidth(), expectedFrame.getHeight()),
                    "decompressed RGBA pixels for frame " + frameIndex);
        }
        assertEquals(chunks.size() - 1, chunkIndex, "only IEND should remain after frame chunks");
    }

    private static IndexColorModel indexedPalette(final int seed, final int transparentIndex) {
        final byte[] red = new byte[256];
        final byte[] green = new byte[256];
        final byte[] blue = new byte[256];
        for (int i = 0; i < 256; i++) {
            red[i] = (byte) ((i * 5 + seed) & 0xFF);
            green[i] = (byte) ((i * 11 + seed * 3) & 0xFF);
            blue[i] = (byte) ((i * 17 + seed * 7) & 0xFF);
        }
        return new IndexColorModel(8, 256, red, green, blue, transparentIndex);
    }

    private static BufferedImage indexedFrame(
            final int width, final int height, final IndexColorModel palette, final int indexOffset) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_INDEXED, palette);
        final byte[] data = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                data[y * width + x] = (byte) ((y * width + x + indexOffset) & 0xFF);
            }
        }
        return image;
    }

    private static byte[] expectedRgbaPixels(final BufferedImage frame) {
        final int width = frame.getWidth();
        final int height = frame.getHeight();
        final byte[] pixels = new byte[width * height * 4];
        final int[] row = new int[width];
        int offset = 0;
        for (int y = 0; y < height; y++) {
            frame.getRGB(0, y, width, 1, row, 0, width);
            for (int x = 0; x < width; x++) {
                final int argb = row[x];
                pixels[offset++] = (byte) (argb >> 16);
                pixels[offset++] = (byte) (argb >> 8);
                pixels[offset++] = (byte) argb;
                pixels[offset++] = (byte) (argb >>> 24);
            }
        }
        return pixels;
    }

    private static byte[] unfilterRgbaScanlines(final byte[] raw, final int width, final int height) {
        final int bpp = 4;
        final int rowBytes = width * bpp;
        final int expectedLength = (rowBytes + 1) * height;
        assertEquals(expectedLength, raw.length, "inflated scanline byte length");
        final byte[] recon = new byte[rowBytes * height];
        for (int y = 0; y < height; y++) {
            final int srcRowStart = y * (rowBytes + 1);
            final int dstRowStart = y * rowBytes;
            final int filterType = raw[srcRowStart] & 0xFF;
            for (int i = 0; i < rowBytes; i++) {
                final int x = raw[srcRowStart + 1 + i] & 0xFF;
                final int a = i >= bpp ? (recon[dstRowStart + i - bpp] & 0xFF) : 0;
                final int b = y > 0 ? (recon[dstRowStart - rowBytes + i] & 0xFF) : 0;
                final int c = (y > 0 && i >= bpp) ? (recon[dstRowStart - rowBytes + i - bpp] & 0xFF) : 0;
                final int value =
                        switch (filterType) {
                            case 0 -> x;
                            case 1 -> (x + a) & 0xFF;
                            case 2 -> (x + b) & 0xFF;
                            case 3 -> (x + ((a + b) >>> 1)) & 0xFF;
                            case 4 -> (x + paethPredictor(a, b, c)) & 0xFF;
                            default -> throw new AssertionError("Unsupported PNG filter type: " + filterType);
                        };
                recon[dstRowStart + i] = (byte) value;
            }
        }
        return recon;
    }

    private static int paethPredictor(final int a, final int b, final int c) {
        final int p = a + b - c;
        final int pa = Math.abs(p - a);
        final int pb = Math.abs(p - b);
        final int pc = Math.abs(p - c);
        if (pa <= pb && pa <= pc) {
            return a;
        }
        return pb <= pc ? b : c;
    }

    private static byte[] splitIdatChunks(final byte[] png, final int parts) throws IOException {
        final List<Chunk> parsed = chunks(png);
        final ByteArrayOutputStream allIdat = new ByteArrayOutputStream();
        for (Chunk chunk : parsed) {
            if ("IDAT".equals(chunk.type())) {
                allIdat.write(chunk.data());
            }
        }
        final byte[] payload = allIdat.toByteArray();
        final ByteArrayOutputStream out = new ByteArrayOutputStream(png.length + parts * 12);
        out.write(png, 0, 8);
        boolean wroteIdats = false;
        for (Chunk chunk : parsed) {
            if ("IDAT".equals(chunk.type())) {
                if (!wroteIdats) {
                    final int chunkSize = Math.max(1, (payload.length + parts - 1) / parts);
                    for (int start = 0; start < payload.length; start += chunkSize) {
                        final int end = Math.min(payload.length, start + chunkSize);
                        writeChunk(out, "IDAT", Arrays.copyOfRange(payload, start, end));
                    }
                    wroteIdats = true;
                }
            } else {
                writeChunk(out, chunk.type(), chunk.data());
            }
        }
        return out.toByteArray();
    }

    private static byte[] insertChunkBeforeIdat(final byte[] png, final String chunkType, final byte[] chunkData)
            throws IOException {
        final List<Chunk> parsed = chunks(png);
        final ByteArrayOutputStream out = new ByteArrayOutputStream(png.length + chunkData.length + 12);
        out.write(png, 0, 8);
        boolean inserted = false;
        for (Chunk chunk : parsed) {
            if (!inserted && "IDAT".equals(chunk.type())) {
                writeChunk(out, chunkType, chunkData);
                inserted = true;
            }
            writeChunk(out, chunk.type(), chunk.data());
        }
        return out.toByteArray();
    }

    private static void writeChunk(final ByteArrayOutputStream out, final String type, final byte[] data)
            throws IOException {
        final byte[] typeBytes = type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        writeInt(out, data.length);
        out.write(typeBytes);
        out.write(data);
        final CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        writeInt(out, (int) crc.getValue());
    }

    private static void writeInt(final ByteArrayOutputStream out, final int value) {
        out.write((value >>> 24) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    private static byte[] expectedScanlines(final BufferedImage frame) {
        final int width = frame.getWidth();
        final int height = frame.getHeight();
        final byte[] raw = new byte[(width * 4 + 1) * height];
        final int[] row = new int[width];
        int offset = 0;
        for (int y = 0; y < height; y++) {
            frame.getRGB(0, y, width, 1, row, 0, width);
            raw[offset++] = 0;
            for (int x = 0; x < width; x++) {
                final int argb = row[x];
                raw[offset++] = (byte) (argb >> 16);
                raw[offset++] = (byte) (argb >> 8);
                raw[offset++] = (byte) argb;
                raw[offset++] = (byte) (argb >>> 24);
            }
        }
        return raw;
    }

    private static byte[] inflate(final byte[] compressed) throws DataFormatException {
        final Inflater inflater = new Inflater();
        try {
            inflater.setInput(compressed);
            final ByteArrayOutputStream output = new ByteArrayOutputStream();
            final byte[] buffer = new byte[4096];
            while (!inflater.finished()) {
                final int read = inflater.inflate(buffer);
                if (read == 0 && inflater.needsInput()) {
                    break;
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        } finally {
            inflater.end();
        }
    }

    private static BufferedImage frame(final int shade) {
        final BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                image.setRGB(x, y, 0xFF000000 | (shade << 16) | (shade << 8) | shade);
            }
        }
        return image;
    }

    private static List<Chunk> chunks(final byte[] png) {
        final List<Chunk> chunks = new ArrayList<>();
        int offset = 8;
        while (offset + 12 <= png.length) {
            final int length = readInt(png, offset);
            final String type = new String(png, offset + 4, 4, java.nio.charset.StandardCharsets.US_ASCII);
            final byte[] data = Arrays.copyOfRange(png, offset + 8, offset + 8 + length);
            final int crc = readInt(png, offset + 8 + length);
            chunks.add(new Chunk(type, data, crc));
            offset += 12 + length;
            if (type.equals("IEND")) break;
        }
        return chunks;
    }

    private static int readInt(final byte[] data, final int offset) {
        return ((data[offset] & 0xFF) << 24)
                | ((data[offset + 1] & 0xFF) << 16)
                | ((data[offset + 2] & 0xFF) << 8)
                | (data[offset + 3] & 0xFF);
    }

    private record Chunk(String type, byte[] data, int crc) {
        int computedCrc() {
            final CRC32 digest = new CRC32();
            digest.update(type.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            digest.update(data);
            return (int) digest.getValue();
        }
    }
}
