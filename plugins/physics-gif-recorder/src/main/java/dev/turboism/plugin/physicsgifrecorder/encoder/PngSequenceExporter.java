package dev.turboism.plugin.physicsgifrecorder.encoder;

import dev.turboism.plugin.ioutils.PluginAtomicFiles;
import java.awt.Color;
import java.awt.image.BufferedImage;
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
                DEFAULT_PREFIX);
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
        final int digits =
                Math.max(MIN_DIGITS, Integer.toString(stagedFrames.size()).length());
        final String nameFormat = filePrefix + "%0" + digits + "d.png";
        final boolean directCopy = transparentBackground && sourceWidth == targetWidth && sourceHeight == targetHeight;

        int exported = 0;
        for (int index = 0; index < stagedFrames.size(); index++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }
            final Path source = stagedFrames.get(index);
            final Path destination = outputDirectory.resolve(String.format(Locale.ROOT, nameFormat, index + 1));
            Path temp = null;
            try {
                temp = Files.createTempFile(outputDirectory, ".turboism-physics-frame-", ".png");
                if (directCopy) {
                    Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
                } else {
                    final BufferedImage decoded = FrameImageProcessor.readPng(source);
                    final BufferedImage prepared = FrameImageProcessor.prepare(
                            decoded, targetWidth, targetHeight, transparentBackground, backgroundColor);
                    if (!ImageIO.write(prepared, "png", temp.toFile())) {
                        throw new IOException("PNG encoder unavailable");
                    }
                }
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException();
                }
                PluginAtomicFiles.moveReplacing(temp, destination, PluginAtomicFiles.Durability.NONE);
                temp = null;
                exported++;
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
}
