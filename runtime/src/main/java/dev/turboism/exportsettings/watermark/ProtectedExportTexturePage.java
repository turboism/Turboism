package dev.turboism.exportsettings.watermark;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import javax.imageio.ImageIO;

/**
 * Package-private mutable ARGB pixel buffer for one staged texture-atlas page.
 *
 * <p>Allows post-export hardening stages (atlas scrambling, visible watermarking, and invisible
 * watermarking) to share a single in-memory {@code int[]} ARGB array without intermediate PNG
 * decode/encode round-trips, deferring encoding to a single parallel write pass.</p>
 */
public final class ProtectedExportTexturePage {

    private final Path path;
    private int width;
    private int height;
    private int[] argb;
    private boolean dirty;

    private ProtectedExportTexturePage(
            final Path path, final int width, final int height, final int[] argb, final boolean dirty) {
        this.path = Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
        this.width = width;
        this.height = height;
        this.argb = argb;
        this.dirty = dirty;
    }

    /**
     * Creates a page backed by pre-extracted in-memory ARGB pixels that have not yet been written
     * to disk.
     *
     * @param path destination texture file path
     * @param width texture width in pixels
     * @param height texture height in pixels
     * @param argb packed ARGB pixel buffer of length {@code width * height}
     * @return dirty in-memory texture page
     */
    public static ProtectedExportTexturePage fromMemory(
            final Path path, final int width, final int height, final int[] argb) {
        Objects.requireNonNull(argb, "argb");
        if (width <= 0 || height <= 0 || (long) width * height != argb.length) {
            throw new IllegalArgumentException(
                    "invalid texture dimensions " + width + "x" + height + " for length " + argb.length);
        }
        return new ProtectedExportTexturePage(path, width, height, argb, true);
    }

    /**
     * Creates a lazy disk-backed page whose pixels are decoded on demand at most once if a
     * hardening stage needs to inspect or modify them.
     *
     * @param path backing texture file path on disk
     * @return unloaded disk-backed texture page
     */
    public static ProtectedExportTexturePage fromDisk(final Path path) {
        return new ProtectedExportTexturePage(path, 0, 0, null, false);
    }

    /**
     * Returns the backing texture file path.
     *
     * @return texture file path
     */
    public Path path() {
        return path;
    }

    /**
     * Returns the texture width in pixels, or {@code 0} when not yet loaded.
     *
     * @return texture width in pixels
     */
    public int width() {
        return width;
    }

    /**
     * Returns the texture height in pixels, or {@code 0} when not yet loaded.
     *
     * @return texture height in pixels
     */
    public int height() {
        return height;
    }

    /**
     * Returns the loaded packed ARGB pixel array, or {@code null} if unloaded.
     *
     * @return packed ARGB pixel array or {@code null}
     */
    public int[] argb() {
        return argb;
    }

    /**
     * Reports whether pixel data is currently loaded in memory.
     *
     * @return {@code true} when pixels and positive dimensions are loaded
     */
    public boolean isLoaded() {
        return argb != null && width > 0 && height > 0;
    }

    /**
     * Reports whether this page has in-memory modifications pending encoding to disk.
     *
     * @return {@code true} when the page is dirty
     */
    public boolean isDirty() {
        return dirty;
    }

    /**
     * Ensures this page's ARGB pixels are loaded into memory, decoding from {@link #path()} at
     * most once if not already present.
     *
     * @return {@code true} if valid pixels are available in memory; {@code false} if the backing
     *     file is absent or unreadable as an image
     * @throws IOException if reading or decoding the backing file fails
     */
    public boolean ensureLoaded() throws IOException {
        if (isLoaded()) {
            return true;
        }
        if (!Files.isRegularFile(path)) {
            return false;
        }
        final byte[] rawBytes = Files.readAllBytes(path);
        final BufferedImage fastDecoded = ProtectedExportFastPngDecoder.tryDecodeToIntArgb(rawBytes);
        if (fastDecoded != null
                && fastDecoded.getWidth() > 0
                && fastDecoded.getHeight() > 0
                && fastDecoded.getRaster().getDataBuffer() instanceof DataBufferInt dataBuffer) {
            this.width = fastDecoded.getWidth();
            this.height = fastDecoded.getHeight();
            this.argb = dataBuffer.getData();
            return true;
        }
        final BufferedImage source = ImageIO.read(new ByteArrayInputStream(rawBytes));
        if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
            return false;
        }
        final int w = source.getWidth();
        final int h = source.getHeight();
        this.width = w;
        this.height = h;
        this.argb = source.getRGB(0, 0, w, h, null, 0, w);
        return true;
    }

    /** Replaces the in-memory pixel buffer and dimensions, marking the page dirty for encoding. */
    void replacePixels(final int newWidth, final int newHeight, final int[] newArgb) {
        Objects.requireNonNull(newArgb, "newArgb");
        if (newWidth <= 0 || newHeight <= 0 || (long) newWidth * newHeight != newArgb.length) {
            throw new IllegalArgumentException(
                    "invalid texture dimensions " + newWidth + "x" + newHeight + " for length " + newArgb.length);
        }
        this.width = newWidth;
        this.height = newHeight;
        this.argb = newArgb;
        this.dirty = true;
    }

    /** Marks the current in-memory pixels as modified so they will be encoded to disk. */
    void markDirty() {
        this.dirty = true;
    }

    /** Marks the page clean after its current in-memory pixels have been encoded to disk. */
    void markClean() {
        this.dirty = false;
    }
}
