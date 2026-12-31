package dev.turboism.plugin.physicsgifrecorder;

import dev.turboism.sdk.cubism.preview.PreviewFrame;
import dev.turboism.sdk.plugin.PluginLogger;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Session-scoped temporary directory that stores lossless captured PNG frames directly on disk.
 *
 * <p>Each captured {@link PreviewFrame} is written verbatim as raw PNG bytes without decoding or
 * color quantization on the hot recording path. Dimensions are checked against {@link
 * PreviewFrame#width()} and {@link PreviewFrame#height()}, and total staged bytes are bounded by a
 * configurable disk-space ceiling so long high-resolution captures cannot exhaust temporary storage.</p>
 */
final class FrameStagingDirectory implements AutoCloseable {

    static final String MAX_STAGING_BYTES_PROPERTY = "turboism.physics.recorder.maxStagingBytes";
    static final long DEFAULT_MAX_STAGING_BYTES = 512L * 1024L * 1024L;

    private final Path directory;
    private final long maxTotalBytes;
    private final PluginLogger logger;
    private final List<Path> frames = new ArrayList<>();
    private int width;
    private int height;
    private long totalBytes;
    private volatile boolean closed;

    FrameStagingDirectory(final PluginLogger logger) throws IOException {
        this(logger, configuredMaxStagingBytes());
    }

    FrameStagingDirectory(final PluginLogger logger, final long maxTotalBytes) throws IOException {
        if (maxTotalBytes <= 0L) {
            throw new IllegalArgumentException("maxTotalBytes must be positive");
        }
        this.logger = Objects.requireNonNull(logger, "logger");
        this.maxTotalBytes = maxTotalBytes;
        this.directory = Files.createTempDirectory("turboism-physics-frames-");
    }

    static long configuredMaxStagingBytes() {
        final String property = System.getProperty(MAX_STAGING_BYTES_PROPERTY);
        if (property == null || property.isBlank()) {
            return DEFAULT_MAX_STAGING_BYTES;
        }
        try {
            final long parsed = Long.parseLong(property.trim());
            return parsed > 0L ? parsed : DEFAULT_MAX_STAGING_BYTES;
        } catch (NumberFormatException ignored) {
            return DEFAULT_MAX_STAGING_BYTES;
        }
    }

    Path directory() {
        return directory;
    }

    int width() {
        return width;
    }

    int height() {
        return height;
    }

    int frameCount() {
        return frames.size();
    }

    long totalBytes() {
        return totalBytes;
    }

    long maxTotalBytes() {
        return maxTotalBytes;
    }

    List<Path> frames() {
        return Collections.unmodifiableList(new ArrayList<>(frames));
    }

    /**
     * Appends one captured frame verbatim as a numbered PNG file in the staging directory.
     *
     * @param frame captured preview frame, never {@code null}
     * @throws IOException when writing fails or the disk-space ceiling would be exceeded
     * @throws FrameSizeChangedException when frame dimensions differ from the first frame
     */
    void append(final PreviewFrame frame) throws IOException {
        Objects.requireNonNull(frame, "frame");
        if (closed) {
            throw new IllegalStateException("Frame staging directory is already closed");
        }
        if (frames.isEmpty()) {
            width = frame.width();
            height = frame.height();
        } else if (width != frame.width() || height != frame.height()) {
            throw new FrameSizeChangedException(width, height, frame.width(), frame.height());
        }
        final byte[] png = frame.png();
        final long nextTotal = totalBytes + png.length;
        if (nextTotal > maxTotalBytes) {
            throw new StagingLimitExceededException(maxTotalBytes);
        }
        final Path framePath = directory.resolve(String.format(Locale.ROOT, "frame_%06d.png", frames.size() + 1));
        Files.write(framePath, png);
        frames.add(framePath);
        totalBytes = nextTotal;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        deleteRecursively(directory, logger);
    }

    static void deleteRecursively(final Path root, final PluginLogger logger) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            final List<Path> paths =
                    walk.sorted(java.util.Comparator.reverseOrder()).toList();
            for (Path path : paths) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException failure) {
                    if (logger != null) {
                        logger.error("Temporary frame cleanup failed for " + path, failure);
                    }
                }
            }
        } catch (IOException failure) {
            if (logger != null) {
                logger.error("Temporary frame directory cleanup failed: " + root, failure);
            }
        }
    }

    static final class FrameSizeChangedException extends IllegalStateException {
        FrameSizeChangedException(
                final int expectedWidth, final int expectedHeight, final int actualWidth, final int actualHeight) {
            super("Preview size changed from " + expectedWidth + "x" + expectedHeight + " to " + actualWidth + "x"
                    + actualHeight);
        }
    }

    static final class StagingLimitExceededException extends IOException {
        private final long maxBytes;

        StagingLimitExceededException(final long maxBytes) {
            super("Temporary PNG frame storage limit exceeded (" + maxBytes + " bytes)");
            this.maxBytes = maxBytes;
        }

        long maxBytes() {
            return maxBytes;
        }
    }
}
