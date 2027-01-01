package dev.turboism.plugin.physicsgifrecorder.encoder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
        final Path sequentialTransparent = directory.resolve("sequential-transparent.png");
        ApngEncoder.writeFrames(staged, parallelTransparent, DELAY_MILLIS, 32, 24, true, java.awt.Color.WHITE);
        try (var encoder = new ApngEncoder(sequentialTransparent, 32, 24)) {
            for (Path path : staged) {
                encoder.append(
                        FrameImageProcessor.prepare(
                                FrameImageProcessor.readPng(path), 32, 24, true, java.awt.Color.WHITE),
                        DELAY_MILLIS);
            }
        }
        assertArrayEquals(
                Files.readAllBytes(sequentialTransparent),
                Files.readAllBytes(parallelTransparent),
                "parallel transparent APNG must match sequential baseline byte-for-byte");
        assertFramesMatch(parallelTransparent, originals);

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
            assertArrayEquals(
                    expectedScanlines(expectedFrames.get(frameIndex)),
                    inflate(compressed),
                    "decompressed RGBA scanlines for frame " + frameIndex);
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
