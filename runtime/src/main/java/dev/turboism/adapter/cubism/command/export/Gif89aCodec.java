package dev.turboism.adapter.cubism.command.export;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Pure-Java GIF89a frame preprocessor and stream encoder for off-EDT animated GIF export.
 *
 * <p>Supports 2x premultiplied-alpha-aware supersampling downsampling, exact or Median-Cut palette
 * quantization ({@code [2, 256]} colors), optional Floyd-Steinberg error-diffusion dithering,
 * transparent background alpha thresholding, inter-frame bounding-box optimization, NETSCAPE2.0
 * looping, and variable-width GIF LZW compression.</p>
 */
public final class Gif89aCodec {

    private static final int MAX_GIF_DIMENSION = 65535;
    private static final int ALPHA_OPAQUE_THRESHOLD = 128;
    private static final int HIST_BITS = 5;
    private static final int HIST_SHIFT = 8 - HIST_BITS;
    private static final int HIST_SIZE = 1 << (HIST_BITS * 3);
    private static final int MAX_LZW_BITS = 12;
    private static final int MAX_LZW_TABLE_SIZE = 1 << MAX_LZW_BITS;
    private static final int LZW_HASH_SIZE = 5003;
    private static final int DISPOSAL_KEEP = 1;
    private static final int DISPOSAL_RESTORE_BACKGROUND = 2;

    private Gif89aCodec() {}

    /**
     * Immutable quantized frame ready for ordered GIF89a stream writing.
     *
     * @param width target GIF canvas width in pixels
     * @param height target GIF canvas height in pixels
     * @param paletteRgb packed 24-bit {@code 0x00RRGGBB} local color table entries
     * @param transparentIndex palette index used for transparent pixels, or {@code -1} if opaque
     * @param indexedPixels row-major palette indices ({@code width * height})
     * @param resolvedArgb row-major quantized ARGB pixels used for inter-frame diffing
     *     ({@code 0x00000000} for transparent pixels, {@code 0xFFRRGGBB} for opaque pixels)
     */
    public record PreparedFrame(
            int width, int height, int[] paletteRgb, int transparentIndex, byte[] indexedPixels, int[] resolvedArgb) {}

    /**
     * Computes the GIF Graphic Control Extension delay in centiseconds (1/100s) for frame
     * {@code outputIndex} using cumulative rounding to eliminate FPS drift.
     *
     * @param outputIndex zero-based output frame index
     * @param outputFps positive output frames per second
     * @return frame delay in centiseconds ({@code [1, 65535]})
     */
    public static int computeDelayCentiseconds(final int outputIndex, final double outputFps) {
        final double safeFps = Double.isFinite(outputFps) && outputFps > 0.0 ? outputFps : 30.0;
        final long startCs = Math.round(outputIndex * 100.0 / safeFps);
        final long endCs = Math.round((outputIndex + 1) * 100.0 / safeFps);
        final long delta = Math.max(1L, endCs - startCs);
        return (int) Math.min(65535L, delta);
    }

    /**
     * Preprocesses one captured {@link MediaFrameExportPipeline.FrameSnapshot} off the EDT:
     * extracts ARGB pixels, applies 2x downsampling when supersampled, quantizes to
     * {@code colorCount}, applies optional Floyd-Steinberg dithering, and produces an immutable
     * {@link PreparedFrame}.
     *
     * @param snapshot immutable captured frame pixels
     * @param targetWidth target GIF canvas width in pixels
     * @param targetHeight target GIF canvas height in pixels
     * @param colorCount requested palette size in {@code [2, 256]}
     * @param dither whether to apply Floyd-Steinberg dithering
     * @param transparentBackground whether pixels with {@code alpha < 128} are transparent
     * @return quantized immutable frame ready for ordered GIF stream writing
     */
    public static PreparedFrame prepareFrame(
            final MediaFrameExportPipeline.FrameSnapshot snapshot,
            final int targetWidth,
            final int targetHeight,
            final int colorCount,
            final boolean dither,
            final boolean transparentBackground) {
        Objects.requireNonNull(snapshot, "snapshot");
        validateDimensions(targetWidth, targetHeight);
        final int clampedColors = Math.max(2, Math.min(256, colorCount));
        final int[] sourceArgb = extractArgb(snapshot);
        final int[] argb =
                downsampleIfNeeded(sourceArgb, snapshot.width(), snapshot.height(), targetWidth, targetHeight);
        return quantizeFrame(argb, targetWidth, targetHeight, clampedColors, dither, transparentBackground);
    }

    /**
     * Stateful sequential GIF89a stream writer (invoked strictly in frame order on a background
     * thread).
     */
    public static final class StreamWriter implements AutoCloseable {

        private final OutputStream out;
        private final int width;
        private final int height;
        private final boolean transparentBackground;
        private final boolean frameOptimization;
        private int[] previousCanvas;
        private boolean trailerWritten;

        /**
         * Opens a GIF89a stream and writes the header, Logical Screen Descriptor, and optional
         * NETSCAPE2.0 infinite-loop Application Extension.
         *
         * @param out destination output stream (closed by {@link #close()})
         * @param width logical screen width in pixels ({@code [1, 65535]})
         * @param height logical screen height in pixels ({@code [1, 65535]})
         * @param loop {@code true} for infinite looping (NETSCAPE2.0 loop count {@code 0}),
         *     {@code false} to play once without looping
         * @param transparentBackground whether frames use transparent background semantics
         * @param frameOptimization whether to crop frames to changed/non-empty bounding boxes
         * @throws IOException if writing the header fails
         */
        public StreamWriter(
                final OutputStream out,
                final int width,
                final int height,
                final boolean loop,
                final boolean transparentBackground,
                final boolean frameOptimization)
                throws IOException {
            this.out = Objects.requireNonNull(out, "out");
            validateDimensions(width, height);
            this.width = width;
            this.height = height;
            this.transparentBackground = transparentBackground;
            this.frameOptimization = frameOptimization;
            writeHeader(loop);
        }

        private void writeHeader(final boolean loop) throws IOException {
            out.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
            writeShortLe(out, width);
            writeShortLe(out, height);
            // Global Color Table Flag = 0, Color Resolution = 7 (8 bits/primary), Sort = 0, Size = 0
            out.write(0x70);
            out.write(0x00); // Background Color Index
            out.write(0x00); // Pixel Aspect Ratio
            if (loop) {
                // NETSCAPE2.0 Application Extension with loop count 0 (infinite loop).
                out.write(0x21);
                out.write(0xFF);
                out.write(0x0B);
                out.write("NETSCAPE2.0".getBytes(StandardCharsets.US_ASCII));
                out.write(0x03);
                out.write(0x01);
                writeShortLe(out, 0);
                out.write(0x00);
            }
        }

        /**
         * Writes one quantized frame to the GIF89a stream in strict sequence order.
         *
         * @param frame quantized frame matching the logical screen dimensions
         * @param delayCentiseconds frame delay in centiseconds ({@code [1, 65535]})
         * @throws IOException if writing fails
         */
        public void writeFrame(final PreparedFrame frame, final int delayCentiseconds) throws IOException {
            Objects.requireNonNull(frame, "frame");
            if (frame.width() != width || frame.height() != height) {
                throw new IllegalArgumentException("Frame dimensions " + frame.width() + "x" + frame.height()
                        + " do not match GIF canvas " + width + "x" + height);
            }
            int left = 0;
            int top = 0;
            int subW = width;
            int subH = height;
            final int disposalMethod = transparentBackground ? DISPOSAL_RESTORE_BACKGROUND : DISPOSAL_KEEP;
            final int[] currentCanvas = frame.resolvedArgb();

            if (frameOptimization && previousCanvas != null) {
                if (transparentBackground) {
                    final int[] bounds = computeOpaqueBounds(currentCanvas, width, height);
                    if (bounds == null) {
                        left = 0;
                        top = 0;
                        subW = 1;
                        subH = 1;
                    } else {
                        left = bounds[0];
                        top = bounds[1];
                        subW = bounds[2];
                        subH = bounds[3];
                    }
                } else {
                    final int[] bounds = computeDiffBounds(previousCanvas, currentCanvas, width, height);
                    if (bounds == null) {
                        left = 0;
                        top = 0;
                        subW = 1;
                        subH = 1;
                    } else {
                        left = bounds[0];
                        top = bounds[1];
                        subW = bounds[2];
                        subH = bounds[3];
                    }
                }
            }
            previousCanvas = currentCanvas;

            final int transparentIndex = frame.transparentIndex();
            final boolean hasTransparency = transparentIndex >= 0;
            final int delay = Math.max(1, Math.min(65535, delayCentiseconds));

            // Graphic Control Extension
            out.write(0x21);
            out.write(0xF9);
            out.write(0x04);
            final int packedGce = ((disposalMethod & 0x07) << 2) | (hasTransparency ? 0x01 : 0x00);
            out.write(packedGce);
            writeShortLe(out, delay);
            out.write(hasTransparency ? (transparentIndex & 0xFF) : 0x00);
            out.write(0x00);

            // Local Color Table sizing (power of 2 in [2, 256])
            final int[] palette = frame.paletteRgb();
            final int colorTableBits = colorTableBitsFor(palette.length);
            final int colorTableSize = 1 << colorTableBits;

            // Image Descriptor
            out.write(0x2C);
            writeShortLe(out, left);
            writeShortLe(out, top);
            writeShortLe(out, subW);
            writeShortLe(out, subH);
            // Local Color Table Flag = 1, Interlace = 0, Sort = 0, Size = colorTableBits - 1
            out.write(0x80 | ((colorTableBits - 1) & 0x07));

            // Local Color Table
            final byte[] lct = new byte[colorTableSize * 3];
            final int copyEntries = Math.min(palette.length, colorTableSize);
            for (int i = 0; i < copyEntries; i++) {
                final int rgb = palette[i];
                final int offset = i * 3;
                lct[offset] = (byte) ((rgb >>> 16) & 0xFF);
                lct[offset + 1] = (byte) ((rgb >>> 8) & 0xFF);
                lct[offset + 2] = (byte) (rgb & 0xFF);
            }
            out.write(lct);

            // Extract cropped pixel region if needed
            final byte[] regionPixels;
            if (left == 0 && top == 0 && subW == width && subH == height) {
                regionPixels = frame.indexedPixels();
            } else {
                regionPixels = new byte[subW * subH];
                final byte[] full = frame.indexedPixels();
                for (int row = 0; row < subH; row++) {
                    System.arraycopy(full, (top + row) * width + left, regionPixels, row * subW, subW);
                }
            }

            final int minCodeSize = Math.max(2, colorTableBits);
            writeLzwData(out, regionPixels, minCodeSize);
        }

        /**
         * Writes the GIF89a trailer byte ({@code 0x3B}) and flushes the stream.
         *
         * @throws IOException if writing or flushing fails
         */
        public void finish() throws IOException {
            if (!trailerWritten) {
                out.write(0x3B);
                out.flush();
                trailerWritten = true;
            }
        }

        @Override
        public void close() throws IOException {
            out.close();
        }
    }

    private static void validateDimensions(final int width, final int height) {
        if (width <= 0 || height <= 0 || width > MAX_GIF_DIMENSION || height > MAX_GIF_DIMENSION) {
            throw new IllegalArgumentException("GIF dimensions must be within [1, 65535], got " + width + "x" + height);
        }
    }

    private static int[] extractArgb(final MediaFrameExportPipeline.FrameSnapshot snapshot) {
        if (snapshot instanceof MediaFrameExportPipeline.IntArgbSnapshot argb) {
            return argb.pixels();
        }
        if (snapshot instanceof MediaFrameExportPipeline.BufferedImageSnapshot buffered) {
            final BufferedImage img = buffered.image();
            final int w = img.getWidth();
            final int h = img.getHeight();
            return img.getRGB(0, 0, w, h, null, 0, w);
        }
        throw new IllegalArgumentException(
                "Unsupported FrameSnapshot type: " + snapshot.getClass().getName());
    }

    static int[] downsampleIfNeeded(final int[] src, final int srcW, final int srcH, final int dstW, final int dstH) {
        if (srcW == dstW && srcH == dstH) {
            return src;
        }
        final int[] dst = new int[dstW * dstH];
        if (srcW == dstW * 2 && srcH == dstH * 2) {
            // Fast premultiplied-alpha-aware 2x2 box filter for 2x supersampling.
            for (int y = 0; y < dstH; y++) {
                final int row0 = (y * 2) * srcW;
                final int row1 = row0 + srcW;
                final int dstRow = y * dstW;
                for (int x = 0; x < dstW; x++) {
                    final int sx = x * 2;
                    final int p00 = src[row0 + sx];
                    final int p10 = src[row0 + sx + 1];
                    final int p01 = src[row1 + sx];
                    final int p11 = src[row1 + sx + 1];

                    final int a00 = (p00 >>> 24) & 0xFF;
                    final int a10 = (p10 >>> 24) & 0xFF;
                    final int a01 = (p01 >>> 24) & 0xFF;
                    final int a11 = (p11 >>> 24) & 0xFF;
                    final int aSum = a00 + a10 + a01 + a11;
                    if (aSum == 0) {
                        dst[dstRow + x] = 0;
                        continue;
                    }
                    final int outA = (aSum + 2) >>> 2;
                    final int rSum = ((p00 >>> 16) & 0xFF) * a00
                            + ((p10 >>> 16) & 0xFF) * a10
                            + ((p01 >>> 16) & 0xFF) * a01
                            + ((p11 >>> 16) & 0xFF) * a11;
                    final int gSum = ((p00 >>> 8) & 0xFF) * a00
                            + ((p10 >>> 8) & 0xFF) * a10
                            + ((p01 >>> 8) & 0xFF) * a01
                            + ((p11 >>> 8) & 0xFF) * a11;
                    final int bSum = (p00 & 0xFF) * a00 + (p10 & 0xFF) * a10 + (p01 & 0xFF) * a01 + (p11 & 0xFF) * a11;
                    final int halfA = aSum >>> 1;
                    final int outR = Math.min(255, (rSum + halfA) / aSum);
                    final int outG = Math.min(255, (gSum + halfA) / aSum);
                    final int outB = Math.min(255, (bSum + halfA) / aSum);
                    dst[dstRow + x] = (outA << 24) | (outR << 16) | (outG << 8) | outB;
                }
            }
            return dst;
        }
        // General area-average fallback if source dimensions differ from 2x.
        for (int y = 0; y < dstH; y++) {
            final int sy0 = (int) ((long) y * srcH / dstH);
            final int sy1 = Math.max(sy0 + 1, (int) ((long) (y + 1) * srcH / dstH));
            final int dstRow = y * dstW;
            for (int x = 0; x < dstW; x++) {
                final int sx0 = (int) ((long) x * srcW / dstW);
                final int sx1 = Math.max(sx0 + 1, (int) ((long) (x + 1) * srcW / dstW));
                long aSum = 0;
                long rSum = 0;
                long gSum = 0;
                long bSum = 0;
                int count = 0;
                for (int sy = sy0; sy < sy1 && sy < srcH; sy++) {
                    final int sRow = sy * srcW;
                    for (int sx = sx0; sx < sx1 && sx < srcW; sx++) {
                        final int p = src[sRow + sx];
                        final int a = (p >>> 24) & 0xFF;
                        aSum += a;
                        rSum += (long) ((p >>> 16) & 0xFF) * a;
                        gSum += (long) ((p >>> 8) & 0xFF) * a;
                        bSum += (long) (p & 0xFF) * a;
                        count++;
                    }
                }
                if (count == 0 || aSum == 0) {
                    dst[dstRow + x] = 0;
                } else {
                    final int outA = (int) Math.min(255L, (aSum + (count >>> 1)) / count);
                    final long halfA = aSum >>> 1;
                    final int outR = (int) Math.min(255L, (rSum + halfA) / aSum);
                    final int outG = (int) Math.min(255L, (gSum + halfA) / aSum);
                    final int outB = (int) Math.min(255L, (bSum + halfA) / aSum);
                    dst[dstRow + x] = (outA << 24) | (outR << 16) | (outG << 8) | outB;
                }
            }
        }
        return dst;
    }

    private static PreparedFrame quantizeFrame(
            final int[] argb,
            final int width,
            final int height,
            final int colorCount,
            final boolean dither,
            final boolean transparentBackground) {
        final int pixelCount = width * height;
        boolean hasTransparent = false;
        if (transparentBackground) {
            for (int i = 0; i < pixelCount; i++) {
                if (((argb[i] >>> 24) & 0xFF) < ALPHA_OPAQUE_THRESHOLD) {
                    hasTransparent = true;
                    break;
                }
            }
        }
        final int maxOpaqueColors = hasTransparent ? Math.max(1, colorCount - 1) : colorCount;

        // Fast exact palette check (handles flat colors & low-color art without any quantization error).
        final int[] exactPalette = tryCollectExactPalette(argb, transparentBackground, maxOpaqueColors);
        final int[] opaquePalette;
        if (exactPalette != null) {
            opaquePalette = exactPalette;
        } else {
            opaquePalette = medianCutQuantize(argb, transparentBackground, maxOpaqueColors);
        }

        final int opaqueCount = opaquePalette.length;
        final int transparentIndex;
        final int[] fullPalette;
        if (hasTransparent) {
            if (opaqueCount == 0) {
                fullPalette = new int[] {0x000000, 0x000000};
                transparentIndex = 1;
            } else {
                fullPalette = Arrays.copyOf(opaquePalette, opaqueCount + 1);
                transparentIndex = opaqueCount;
            }
        } else {
            fullPalette = opaqueCount == 0 ? new int[] {0x000000} : opaquePalette;
            transparentIndex = -1;
        }

        final byte[] indexed = new byte[pixelCount];
        final int[] resolvedArgb = new int[pixelCount];
        final int paletteLimit = Math.max(1, opaqueCount);

        if (dither && exactPalette == null && opaqueCount > 1) {
            mapWithFloydSteinberg(
                    argb,
                    width,
                    height,
                    fullPalette,
                    paletteLimit,
                    transparentBackground,
                    transparentIndex,
                    indexed,
                    resolvedArgb);
        } else {
            mapNearest(
                    argb,
                    pixelCount,
                    fullPalette,
                    paletteLimit,
                    transparentBackground,
                    transparentIndex,
                    indexed,
                    resolvedArgb);
        }

        return new PreparedFrame(width, height, fullPalette, transparentIndex, indexed, resolvedArgb);
    }

    private static int[] tryCollectExactPalette(
            final int[] argb, final boolean transparentBackground, final int maxOpaqueColors) {
        final int[] colors = new int[maxOpaqueColors];
        int count = 0;
        for (final int pixel : argb) {
            if (transparentBackground && ((pixel >>> 24) & 0xFF) < ALPHA_OPAQUE_THRESHOLD) {
                continue;
            }
            final int rgb = pixel & 0x00FFFFFF;
            boolean found = false;
            for (int i = 0; i < count; i++) {
                if (colors[i] == rgb) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                if (count >= maxOpaqueColors) {
                    return null;
                }
                colors[count++] = rgb;
            }
        }
        return Arrays.copyOf(colors, count);
    }

    private static int[] medianCutQuantize(final int[] argb, final boolean transparentBackground, final int maxColors) {
        final int[] counts = new int[HIST_SIZE];
        final long[] sumR = new long[HIST_SIZE];
        final long[] sumG = new long[HIST_SIZE];
        final long[] sumB = new long[HIST_SIZE];

        for (final int pixel : argb) {
            if (transparentBackground && ((pixel >>> 24) & 0xFF) < ALPHA_OPAQUE_THRESHOLD) {
                continue;
            }
            final int r = (pixel >>> 16) & 0xFF;
            final int g = (pixel >>> 8) & 0xFF;
            final int b = pixel & 0xFF;
            final int key = ((r >>> HIST_SHIFT) << 10) | ((g >>> HIST_SHIFT) << 5) | (b >>> HIST_SHIFT);
            counts[key]++;
            sumR[key] += r;
            sumG[key] += g;
            sumB[key] += b;
        }

        int occupied = 0;
        for (int i = 0; i < HIST_SIZE; i++) {
            if (counts[i] > 0) {
                occupied++;
            }
        }
        if (occupied == 0) {
            return new int[0];
        }
        final int[] buckets = new int[occupied];
        int pos = 0;
        for (int i = 0; i < HIST_SIZE; i++) {
            if (counts[i] > 0) {
                buckets[pos++] = i;
            }
        }

        final List<ColorBox> boxes = new ArrayList<>(maxColors);
        boxes.add(new ColorBox(buckets, 0, occupied, counts));

        while (boxes.size() < maxColors) {
            int bestIndex = -1;
            int bestScore = -1;
            for (int i = 0; i < boxes.size(); i++) {
                final ColorBox box = boxes.get(i);
                if (box.canSplit()) {
                    final int score = box.splitPriority();
                    if (score > bestScore) {
                        bestScore = score;
                        bestIndex = i;
                    }
                }
            }
            if (bestIndex < 0) {
                break;
            }
            final ColorBox target = boxes.get(bestIndex);
            final ColorBox right = target.split(counts);
            if (right != null) {
                boxes.add(right);
            } else {
                break;
            }
        }

        final int[] palette = new int[boxes.size()];
        for (int i = 0; i < boxes.size(); i++) {
            palette[i] = boxes.get(i).averageRgb(counts, sumR, sumG, sumB);
        }
        return palette;
    }

    private static final class ColorBox {
        private final int[] buckets;
        private final int start;
        private int end;
        private int minR;
        private int maxR;
        private int minG;
        private int maxG;
        private int minB;
        private int maxB;
        private long population;

        ColorBox(final int[] buckets, final int start, final int end, final int[] counts) {
            this.buckets = buckets;
            this.start = start;
            this.end = end;
            fit(counts);
        }

        private void fit(final int[] counts) {
            minR = 31;
            maxR = 0;
            minG = 31;
            maxG = 0;
            minB = 31;
            maxB = 0;
            population = 0;
            for (int i = start; i < end; i++) {
                final int key = buckets[i];
                final int r = (key >>> 10) & 31;
                final int g = (key >>> 5) & 31;
                final int b = key & 31;
                if (r < minR) minR = r;
                if (r > maxR) maxR = r;
                if (g < minG) minG = g;
                if (g > maxG) maxG = g;
                if (b < minB) minB = b;
                if (b > maxB) maxB = b;
                population += counts[key];
            }
        }

        boolean canSplit() {
            return end - start > 1;
        }

        int splitPriority() {
            final int dr = maxR - minR;
            final int dg = maxG - minG;
            final int db = maxB - minB;
            final int maxSpan = Math.max(dr, Math.max(dg, db));
            return (maxSpan << 16) + (int) Math.min(65535L, population);
        }

        ColorBox split(final int[] counts) {
            if (!canSplit()) {
                return null;
            }
            final int dr = maxR - minR;
            final int dg = maxG - minG;
            final int db = maxB - minB;
            final int axisShift;
            if (dg >= dr && dg >= db) {
                axisShift = 5;
            } else if (dr >= db) {
                axisShift = 10;
            } else {
                axisShift = 0;
            }
            // Sort this slice along the widest axis.
            final Integer[] slice = new Integer[end - start];
            for (int i = 0; i < slice.length; i++) {
                slice[i] = buckets[start + i];
            }
            Arrays.sort(slice, Comparator.comparingInt(k -> (k >>> axisShift) & 31));
            for (int i = 0; i < slice.length; i++) {
                buckets[start + i] = slice[i];
            }
            final long halfPop = population >>> 1;
            long accum = 0;
            int splitPos = start + 1;
            for (int i = start; i < end - 1; i++) {
                accum += counts[buckets[i]];
                if (accum >= halfPop) {
                    splitPos = i + 1;
                    break;
                }
            }
            final int oldEnd = this.end;
            this.end = splitPos;
            fit(counts);
            return new ColorBox(buckets, splitPos, oldEnd, counts);
        }

        int averageRgb(final int[] counts, final long[] sumR, final long[] sumG, final long[] sumB) {
            long total = 0;
            long r = 0;
            long g = 0;
            long b = 0;
            for (int i = start; i < end; i++) {
                final int key = buckets[i];
                total += counts[key];
                r += sumR[key];
                g += sumG[key];
                b += sumB[key];
            }
            if (total == 0) {
                return 0;
            }
            final int avgR = (int) Math.min(255L, (r + (total >>> 1)) / total);
            final int avgG = (int) Math.min(255L, (g + (total >>> 1)) / total);
            final int avgB = (int) Math.min(255L, (b + (total >>> 1)) / total);
            return (avgR << 16) | (avgG << 8) | avgB;
        }
    }

    private static void mapNearest(
            final int[] argb,
            final int pixelCount,
            final int[] palette,
            final int opaqueLimit,
            final boolean transparentBackground,
            final int transparentIndex,
            final byte[] indexed,
            final int[] resolvedArgb) {
        final int[] lut = new int[HIST_SIZE];
        Arrays.fill(lut, -1);
        final int[] palR = new int[opaqueLimit];
        final int[] palG = new int[opaqueLimit];
        final int[] palB = new int[opaqueLimit];
        for (int i = 0; i < opaqueLimit; i++) {
            palR[i] = (palette[i] >>> 16) & 0xFF;
            palG[i] = (palette[i] >>> 8) & 0xFF;
            palB[i] = palette[i] & 0xFF;
        }
        final boolean exactDirect = opaqueLimit <= 32;
        for (int i = 0; i < pixelCount; i++) {
            final int p = argb[i];
            if (transparentBackground && ((p >>> 24) & 0xFF) < ALPHA_OPAQUE_THRESHOLD) {
                indexed[i] = (byte) transparentIndex;
                resolvedArgb[i] = 0;
                continue;
            }
            final int r = (p >>> 16) & 0xFF;
            final int g = (p >>> 8) & 0xFF;
            final int b = p & 0xFF;
            final int idx;
            if (exactDirect) {
                idx = findNearestColor(r, g, b, palR, palG, palB, opaqueLimit);
            } else {
                final int key = ((r >>> HIST_SHIFT) << 10) | ((g >>> HIST_SHIFT) << 5) | (b >>> HIST_SHIFT);
                int cached = lut[key];
                if (cached < 0) {
                    cached = findNearestColor(r, g, b, palR, palG, palB, opaqueLimit);
                    lut[key] = cached;
                }
                idx = cached;
            }
            indexed[i] = (byte) idx;
            resolvedArgb[i] = 0xFF000000 | palette[idx];
        }
    }

    private static void mapWithFloydSteinberg(
            final int[] argb,
            final int width,
            final int height,
            final int[] palette,
            final int opaqueLimit,
            final boolean transparentBackground,
            final int transparentIndex,
            final byte[] indexed,
            final int[] resolvedArgb) {
        final int[] palR = new int[opaqueLimit];
        final int[] palG = new int[opaqueLimit];
        final int[] palB = new int[opaqueLimit];
        for (int i = 0; i < opaqueLimit; i++) {
            palR[i] = (palette[i] >>> 16) & 0xFF;
            palG[i] = (palette[i] >>> 8) & 0xFF;
            palB[i] = palette[i] & 0xFF;
        }
        // Two-row error buffers (fixed-point scaled by 16 for exact Floyd-Steinberg weights).
        int[] errRCurr = new int[width + 2];
        int[] errGCurr = new int[width + 2];
        int[] errBCurr = new int[width + 2];
        int[] errRNext = new int[width + 2];
        int[] errGNext = new int[width + 2];
        int[] errBNext = new int[width + 2];

        for (int y = 0; y < height; y++) {
            final int rowOffset = y * width;
            Arrays.fill(errRNext, 0);
            Arrays.fill(errGNext, 0);
            Arrays.fill(errBNext, 0);
            for (int x = 0; x < width; x++) {
                final int pos = rowOffset + x;
                final int p = argb[pos];
                if (transparentBackground && ((p >>> 24) & 0xFF) < ALPHA_OPAQUE_THRESHOLD) {
                    indexed[pos] = (byte) transparentIndex;
                    resolvedArgb[pos] = 0;
                    continue;
                }
                final int ex = x + 1;
                final int r = clampByte(((p >>> 16) & 0xFF) + (errRCurr[ex] >> 4));
                final int g = clampByte(((p >>> 8) & 0xFF) + (errGCurr[ex] >> 4));
                final int b = clampByte((p & 0xFF) + (errBCurr[ex] >> 4));

                final int idx = findNearestColor(r, g, b, palR, palG, palB, opaqueLimit);
                indexed[pos] = (byte) idx;
                resolvedArgb[pos] = 0xFF000000 | palette[idx];

                final int dr = r - palR[idx];
                final int dg = g - palG[idx];
                final int db = b - palB[idx];

                errRCurr[ex + 1] += dr * 7;
                errGCurr[ex + 1] += dg * 7;
                errBCurr[ex + 1] += db * 7;

                errRNext[ex - 1] += dr * 3;
                errGNext[ex - 1] += dg * 3;
                errBNext[ex - 1] += db * 3;

                errRNext[ex] += dr * 5;
                errGNext[ex] += dg * 5;
                errBNext[ex] += db * 5;

                errRNext[ex + 1] += dr;
                errGNext[ex + 1] += dg;
                errBNext[ex + 1] += db;
            }
            final int[] tmpR = errRCurr;
            errRCurr = errRNext;
            errRNext = tmpR;
            final int[] tmpG = errGCurr;
            errGCurr = errGNext;
            errGNext = tmpG;
            final int[] tmpB = errBCurr;
            errBCurr = errBNext;
            errBNext = tmpB;
        }
    }

    private static int findNearestColor(
            final int r,
            final int g,
            final int b,
            final int[] palR,
            final int[] palG,
            final int[] palB,
            final int count) {
        int bestIdx = 0;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            final int dr = r - palR[i];
            final int dg = g - palG[i];
            final int db = b - palB[i];
            final int dist = dr * dr + dg * dg + db * db;
            if (dist < bestDist) {
                bestDist = dist;
                bestIdx = i;
                if (dist == 0) {
                    break;
                }
            }
        }
        return bestIdx;
    }

    private static int clampByte(final int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static int[] computeDiffBounds(final int[] prev, final int[] curr, final int width, final int height) {
        int minX = width;
        int minY = height;
        int maxX = -1;
        int maxY = -1;
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                if (prev[row + x] != curr[row + x]) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX) {
            return null;
        }
        return new int[] {minX, minY, maxX - minX + 1, maxY - minY + 1};
    }

    private static int[] computeOpaqueBounds(final int[] curr, final int width, final int height) {
        int minX = width;
        int minY = height;
        int maxX = -1;
        int maxY = -1;
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                if ((curr[row + x] >>> 24) != 0) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX) {
            return null;
        }
        return new int[] {minX, minY, maxX - minX + 1, maxY - minY + 1};
    }

    private static int colorTableBitsFor(final int entryCount) {
        int bits = 1;
        while ((1 << bits) < entryCount && bits < 8) {
            bits++;
        }
        return bits;
    }

    private static void writeShortLe(final OutputStream out, final int value) throws IOException {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
    }

    private static void writeLzwData(final OutputStream out, final byte[] pixels, final int minCodeSize)
            throws IOException {
        out.write(minCodeSize & 0xFF);
        final int clearCode = 1 << minCodeSize;
        final int eoiCode = clearCode + 1;
        int nextCode = eoiCode + 1;
        int codeSize = minCodeSize + 1;
        int maxCodeForSize = (1 << codeSize) - 1;

        final int[] hashKeys = new int[LZW_HASH_SIZE];
        final int[] hashCodes = new int[LZW_HASH_SIZE];
        Arrays.fill(hashKeys, -1);

        final BitSubBlockWriter bitWriter = new BitSubBlockWriter(out);
        bitWriter.writeCode(clearCode, codeSize);

        if (pixels.length == 0) {
            bitWriter.writeCode(eoiCode, codeSize);
            bitWriter.finish();
            return;
        }

        int prefix = pixels[0] & 0xFF;
        for (int i = 1; i < pixels.length; i++) {
            final int suffix = pixels[i] & 0xFF;
            final int key = (prefix << 8) | suffix;
            int slot = (key * 31) % LZW_HASH_SIZE;
            if (slot < 0) {
                slot += LZW_HASH_SIZE;
            }
            int foundCode = -1;
            while (hashKeys[slot] != -1) {
                if (hashKeys[slot] == key) {
                    foundCode = hashCodes[slot];
                    break;
                }
                slot++;
                if (slot == LZW_HASH_SIZE) {
                    slot = 0;
                }
            }
            if (foundCode >= 0) {
                prefix = foundCode;
            } else {
                bitWriter.writeCode(prefix, codeSize);
                if (nextCode < MAX_LZW_TABLE_SIZE) {
                    hashKeys[slot] = key;
                    hashCodes[slot] = nextCode;
                    if (nextCode > maxCodeForSize && codeSize < MAX_LZW_BITS) {
                        codeSize++;
                        maxCodeForSize = (1 << codeSize) - 1;
                    }
                    nextCode++;
                } else {
                    bitWriter.writeCode(clearCode, codeSize);
                    Arrays.fill(hashKeys, -1);
                    nextCode = eoiCode + 1;
                    codeSize = minCodeSize + 1;
                    maxCodeForSize = (1 << codeSize) - 1;
                }
                prefix = suffix;
            }
        }
        bitWriter.writeCode(prefix, codeSize);
        bitWriter.writeCode(eoiCode, codeSize);
        bitWriter.finish();
    }

    private static final class BitSubBlockWriter {
        private final OutputStream out;
        private final byte[] block = new byte[255];
        private int blockPos;
        private int bitBuffer;
        private int bitCount;

        BitSubBlockWriter(final OutputStream out) {
            this.out = out;
        }

        void writeCode(final int code, final int codeSize) throws IOException {
            bitBuffer |= (code << bitCount);
            bitCount += codeSize;
            while (bitCount >= 8) {
                block[blockPos++] = (byte) (bitBuffer & 0xFF);
                bitBuffer >>>= 8;
                bitCount -= 8;
                if (blockPos == 255) {
                    flushBlock();
                }
            }
        }

        void finish() throws IOException {
            if (bitCount > 0) {
                block[blockPos++] = (byte) (bitBuffer & 0xFF);
                bitBuffer = 0;
                bitCount = 0;
            }
            if (blockPos > 0) {
                flushBlock();
            }
            out.write(0x00); // Block terminator
        }

        private void flushBlock() throws IOException {
            out.write(blockPos);
            out.write(block, 0, blockPos);
            blockPos = 0;
        }
    }
}
