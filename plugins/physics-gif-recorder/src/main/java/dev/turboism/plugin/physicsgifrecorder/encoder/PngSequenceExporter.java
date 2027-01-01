package dev.turboism.plugin.physicsgifrecorder.encoder;

import dev.turboism.plugin.ioutils.PluginAtomicFiles;
import dev.turboism.sdk.io.LosslessPngEncoder;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.awt.image.SinglePixelPackedSampleModel;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.imageio.ImageIO;

/**
 * Exports staged lossless PNG frames into a target directory as a fixed-width numbered sequence.
 *
 * <p>When keeping the original captured dimensions with a transparent background, staged PNG bytes
 * are atomically copied without re-encoding so every pixel stays bit-identical. When scaling or
 * flattening onto a solid background color, frames are resampled in {@link
 * BufferedImage#TYPE_INT_ARGB} or {@link BufferedImage#TYPE_INT_RGB} and written atomically.</p>
 */
public final class PngSequenceExporter {

    /** Default filename prefix for exported PNG sequence frames. */
    public static final String DEFAULT_PREFIX = "physics_";

    private static final int MIN_DIGITS = 4;

    private PngSequenceExporter() {}

    /**
     * Exports staged PNG frames into {@code outputDirectory} using {@link #DEFAULT_PREFIX}.
     *
     * @param stagedFrames ordered staged PNG frame files
     * @param outputDirectory target output directory
     * @param sourceWidth captured frame width in pixels
     * @param sourceHeight captured frame height in pixels
     * @param targetWidth requested output width in pixels
     * @param targetHeight requested output height in pixels
     * @param transparentBackground {@code true} to preserve alpha, {@code false} to flatten onto {@code backgroundColor}
     * @param backgroundColor matte color when flattening alpha
     * @return number of exported PNG frames
     * @throws IOException when reading or writing fails
     * @throws InterruptedException when interrupted between frames
     */
    public static int export(
            final List<Path> stagedFrames,
            final Path outputDirectory,
            final int sourceWidth,
            final int sourceHeight,
            final int targetWidth,
            final int targetHeight,
            final boolean transparentBackground,
            final Color backgroundColor)
            throws IOException, InterruptedException {
        return export(
                stagedFrames,
                outputDirectory,
                sourceWidth,
                sourceHeight,
                targetWidth,
                targetHeight,
                transparentBackground,
                backgroundColor,
                DEFAULT_PREFIX,
                null);
    }

    /**
     * Exports staged PNG frames into {@code outputDirectory} using {@link #DEFAULT_PREFIX},
     * reporting frame progress synchronously to {@code progress} when provided.
     *
     * @param stagedFrames ordered staged PNG frame files
     * @param outputDirectory target output directory
     * @param sourceWidth captured frame width in pixels
     * @param sourceHeight captured frame height in pixels
     * @param targetWidth requested output width in pixels
     * @param targetHeight requested output height in pixels
     * @param transparentBackground {@code true} to preserve alpha, {@code false} to flatten onto {@code backgroundColor}
     * @param backgroundColor matte color when flattening alpha
     * @param progress optional progress listener invoked synchronously after each frame
     * @return number of exported PNG frames
     * @throws IOException when reading or writing fails
     * @throws InterruptedException when interrupted between frames
     */
    public static int export(
            final List<Path> stagedFrames,
            final Path outputDirectory,
            final int sourceWidth,
            final int sourceHeight,
            final int targetWidth,
            final int targetHeight,
            final boolean transparentBackground,
            final Color backgroundColor,
            final ExportProgressListener progress)
            throws IOException, InterruptedException {
        return export(
                stagedFrames,
                outputDirectory,
                sourceWidth,
                sourceHeight,
                targetWidth,
                targetHeight,
                transparentBackground,
                backgroundColor,
                DEFAULT_PREFIX,
                progress);
    }

    /**
     * Exports staged PNG frames into {@code outputDirectory} with a custom filename prefix.
     *
     * @param stagedFrames ordered staged PNG frame files
     * @param outputDirectory target output directory
     * @param sourceWidth captured frame width in pixels
     * @param sourceHeight captured frame height in pixels
     * @param targetWidth requested output width in pixels
     * @param targetHeight requested output height in pixels
     * @param transparentBackground {@code true} to preserve alpha, {@code false} to flatten onto {@code backgroundColor}
     * @param backgroundColor matte color when flattening alpha
     * @param prefix filename prefix for exported frames
     * @return number of exported PNG frames
     * @throws IOException when reading or writing fails
     * @throws InterruptedException when interrupted between frames
     */
    public static int export(
            final List<Path> stagedFrames,
            final Path outputDirectory,
            final int sourceWidth,
            final int sourceHeight,
            final int targetWidth,
            final int targetHeight,
            final boolean transparentBackground,
            final Color backgroundColor,
            final String prefix)
            throws IOException, InterruptedException {
        return export(
                stagedFrames,
                outputDirectory,
                sourceWidth,
                sourceHeight,
                targetWidth,
                targetHeight,
                transparentBackground,
                backgroundColor,
                prefix,
                null);
    }

    /**
     * Exports staged PNG frames into {@code outputDirectory} with a custom filename prefix and
     * optional progress listener.
     *
     * @param stagedFrames ordered staged PNG frame files
     * @param outputDirectory target output directory
     * @param sourceWidth captured frame width in pixels
     * @param sourceHeight captured frame height in pixels
     * @param targetWidth requested output width in pixels
     * @param targetHeight requested output height in pixels
     * @param transparentBackground {@code true} to preserve alpha, {@code false} to flatten onto {@code backgroundColor}
     * @param backgroundColor matte color when flattening alpha
     * @param prefix filename prefix for exported frames
     * @param progress optional progress listener invoked synchronously after each frame
     * @return number of exported PNG frames
     * @throws IOException when reading or writing fails
     * @throws InterruptedException when interrupted between frames
     */
    public static int export(
            final List<Path> stagedFrames,
            final Path outputDirectory,
            final int sourceWidth,
            final int sourceHeight,
            final int targetWidth,
            final int targetHeight,
            final boolean transparentBackground,
            final Color backgroundColor,
            final String prefix,
            final ExportProgressListener progress)
            throws IOException, InterruptedException {
        Objects.requireNonNull(stagedFrames, "stagedFrames");
        Objects.requireNonNull(outputDirectory, "outputDirectory");
        if (stagedFrames.isEmpty()) {
            throw new IOException("recorded animation has no frames");
        }
        if (targetWidth <= 0 || targetHeight <= 0) {
            throw new IllegalArgumentException("target dimensions must be positive");
        }
        final String filePrefix = (prefix == null || prefix.isBlank()) ? DEFAULT_PREFIX : prefix;
        Files.createDirectories(outputDirectory);
        final int total = stagedFrames.size();
        final int digits = Math.max(MIN_DIGITS, Integer.toString(total).length());
        final String nameFormat = filePrefix + "%0" + digits + "d.png";
        final boolean directCopy = transparentBackground && sourceWidth == targetWidth && sourceHeight == targetHeight;

        if (directCopy) {
            int exported = 0;
            for (int index = 0; index < total; index++) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException();
                }
                final Path source = stagedFrames.get(index);
                final Path destination = outputDirectory.resolve(String.format(Locale.ROOT, nameFormat, index + 1));
                Path temp = null;
                try {
                    temp = Files.createTempFile(outputDirectory, ".turboism-physics-frame-", ".png");
                    Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedException();
                    }
                    PluginAtomicFiles.moveReplacing(temp, destination, PluginAtomicFiles.Durability.NONE);
                    temp = null;
                    exported++;
                    if (progress != null) {
                        progress.onProgress(ExportProgressListener.Phase.ENCODING, exported, total);
                    }
                } finally {
                    if (temp != null) {
                        try {
                            Files.deleteIfExists(temp);
                        } catch (IOException ignored) {
                            // Best-effort cleanup of partial frame file.
                        }
                    }
                }
            }
            return exported;
        }

        final int[] exported = new int[1];
        OrderedParallelFramePipeline.processInOrder(
                stagedFrames,
                (index, source) -> {
                    final BufferedImage decoded = FrameImageProcessor.readPng(source);
                    final BufferedImage prepared = FrameImageProcessor.prepare(
                            decoded, targetWidth, targetHeight, transparentBackground, backgroundColor);
                    return encodePreparedPngBytes(prepared);
                },
                (index, pngBytes) -> {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedException();
                    }
                    final Path destination = outputDirectory.resolve(String.format(Locale.ROOT, nameFormat, index + 1));
                    Path temp = null;
                    try {
                        temp = Files.createTempFile(outputDirectory, ".turboism-physics-frame-", ".png");
                        Files.write(temp, pngBytes);
                        if (Thread.currentThread().isInterrupted()) {
                            throw new InterruptedException();
                        }
                        PluginAtomicFiles.moveReplacing(temp, destination, PluginAtomicFiles.Durability.NONE);
                        temp = null;
                        exported[0]++;
                        if (progress != null) {
                            progress.onProgress(ExportProgressListener.Phase.ENCODING, exported[0], total);
                        }
                    } finally {
                        if (temp != null) {
                            try {
                                Files.deleteIfExists(temp);
                            } catch (IOException ignored) {
                                // Best-effort cleanup of partial frame file.
                            }
                        }
                    }
                });
        return exported[0];
    }

    private static byte[] encodePreparedPngBytes(final BufferedImage prepared) throws IOException {
        final int width = prepared.getWidth();
        final int height = prepared.getHeight();
        final int type = prepared.getType();
        if (type == BufferedImage.TYPE_INT_ARGB || type == BufferedImage.TYPE_INT_RGB) {
            final int[] pixels = extractPackedIntData(prepared, width, height);
            if (pixels != null) {
                if (type == BufferedImage.TYPE_INT_ARGB) {
                    return LosslessPngEncoder.encodeArgb(pixels, width, height);
                }
                final ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(4096, width * height / 2));
                LosslessPngEncoder.writeRgb(pixels, width, height, out);
                return out.toByteArray();
            }
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(4096, width * height / 2));
        if (!ImageIO.write(prepared, "png", out)) {
            throw new IOException("PNG writer is unavailable");
        }
        return out.toByteArray();
    }

    private static int[] extractPackedIntData(final BufferedImage image, final int width, final int height) {
        final var raster = image.getRaster();
        if (raster.getMinX() != 0 || raster.getMinY() != 0) {
            return null;
        }
        if (!(raster.getSampleModel() instanceof SinglePixelPackedSampleModel sampleModel)
                || sampleModel.getScanlineStride() != width) {
            return null;
        }
        final DataBuffer buffer = raster.getDataBuffer();
        if (!(buffer instanceof DataBufferInt intBuffer) || intBuffer.getOffset() != 0) {
            return null;
        }
        final int[] data = intBuffer.getData();
        return (long) data.length >= (long) width * height ? data : null;
    }
}
