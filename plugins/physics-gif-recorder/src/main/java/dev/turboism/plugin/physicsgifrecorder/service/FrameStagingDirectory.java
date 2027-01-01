package dev.turboism.plugin.physicsgifrecorder.service;

import dev.turboism.plugin.ioutils.PluginRecursiveDeletes;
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
import java.util.concurrent.atomic.AtomicLong;

/**
 * Session-scoped temporary directory that stores lossless captured PNG frames directly on disk.
 *
 * <p>Frames are stored as numbered lossless PNG files ({@code frame_000001.png}, ...). Dimensions
 * are validated against the first frame, and total staged bytes are strictly bounded by a
 * configurable disk-space ceiling enforced via an atomic counter so concurrent background staging
 * workers cannot exhaust temporary storage.</p>
 */
public final class FrameStagingDirectory implements AutoCloseable {

    /** System property overriding the default temporary staging disk ceiling in bytes. */
    public static final String MAX_STAGING_BYTES_PROPERTY = "turboism.physics.recorder.maxStagingBytes";

    /** Default maximum temporary staging size (512 MiB). */
    public static final long DEFAULT_MAX_STAGING_BYTES = 512L * 1024L * 1024L;

    private final Path directory;
    private final long maxTotalBytes;
    private final List<Path> frames = new ArrayList<>();
    private final AtomicLong totalBytes = new AtomicLong();
    private int width;
    private int height;
    private volatile boolean closed;

    /**
     * Creates a staging directory using the configured maximum byte limit.
     *
     * @param logger plugin logger
     * @throws IOException when the temporary directory cannot be created
     */
    public FrameStagingDirectory(final PluginLogger logger) throws IOException {
        this(logger, configuredMaxStagingBytes());
    }

    /**
     * Creates a staging directory with an explicit maximum byte limit.
     *
     * @param logger plugin logger
     * @param maxTotalBytes maximum total staged bytes, must be positive
     * @throws IOException when the temporary directory cannot be created
     */
    public FrameStagingDirectory(final PluginLogger logger, final long maxTotalBytes) throws IOException {
        if (maxTotalBytes <= 0L) {
            throw new IllegalArgumentException("maxTotalBytes must be positive");
        }
        Objects.requireNonNull(logger, "logger");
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
        return totalBytes.get();
    }

    long maxTotalBytes() {
        return maxTotalBytes;
    }

    /**
     * Returns an unmodifiable snapshot of the staged PNG frame paths.
     *
     * @return ordered list of staged frame paths
     */
    public List<Path> frames() {
        return Collections.unmodifiableList(new ArrayList<>(frames));
    }

    /**
     * Validates frame dimensions and reserves the next ordered PNG frame path on the recording thread.
     *
     * @param frameWidth captured frame width in pixels
     * @param frameHeight captured frame height in pixels
     * @return reserved target PNG path in the staging directory
     * @throws FrameSizeChangedException when frame dimensions differ from the first frame
     */
    Path reserveFrameSlot(final int frameWidth, final int frameHeight) {
        if (closed) {
            throw new IllegalStateException("Frame staging directory is already closed");
        }
        if (frameWidth <= 0 || frameHeight <= 0) {
            throw new IllegalArgumentException("frame dimensions must be positive");
        }
        if (frames.isEmpty()) {
            width = frameWidth;
            height = frameHeight;
        } else if (width != frameWidth || height != frameHeight) {
            throw new FrameSizeChangedException(width, height, frameWidth, frameHeight);
        }
        final Path framePath = directory.resolve(String.format(Locale.ROOT, "frame_%06d.png", frames.size() + 1));
        frames.add(framePath);
        return framePath;
    }

    /**
     * Atomically reserves {@code byteCount} bytes against {@link #maxTotalBytes()}.
     *
     * @param byteCount number of encoded PNG bytes to stage
     * @throws StagingLimitExceededException when adding {@code byteCount} would exceed {@code maxTotalBytes}
     */
    void reserveBytes(final long byteCount) throws StagingLimitExceededException {
        if (closed) {
            throw new IllegalStateException("Frame staging directory is already closed");
        }
        if (byteCount < 0L) {
            throw new IllegalArgumentException("byteCount must not be negative");
        }
        while (true) {
            final long current = totalBytes.get();
            final long next = current + byteCount;
            if (next < current || next > maxTotalBytes) {
                throw new StagingLimitExceededException(maxTotalBytes);
            }
            if (totalBytes.compareAndSet(current, next)) {
                return;
            }
        }
    }

    boolean isClosed() {
        return closed;
    }

    /**
     * Appends one captured frame verbatim as a numbered PNG file in the staging directory.
     *
     * @param frame captured preview frame, never {@code null}
     * @throws IOException when writing fails or the disk-space ceiling would be exceeded
     * @throws FrameSizeChangedException when frame dimensions differ from the first frame
     */
    public void append(final PreviewFrame frame) throws IOException {
        Objects.requireNonNull(frame, "frame");
        if (closed) {
            throw new IllegalStateException("Frame staging directory is already closed");
        }
        final boolean firstFrame = frames.isEmpty();
        if (!firstFrame && (width != frame.width() || height != frame.height())) {
            throw new FrameSizeChangedException(width, height, frame.width(), frame.height());
        }
        final byte[] png = frame.png();
        reserveBytes(png.length);
        final Path framePath = directory.resolve(String.format(Locale.ROOT, "frame_%06d.png", frames.size() + 1));
        try {
            Files.write(framePath, png);
        } catch (IOException failure) {
            totalBytes.addAndGet(-png.length);
            throw failure;
        }
        if (firstFrame) {
            width = frame.width();
            height = frame.height();
        }
        frames.add(framePath);
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        PluginRecursiveDeletes.deleteQuietly(directory);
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
