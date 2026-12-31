package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Snapshot of one texture page inside the Texture Atlas editor window.
 *
 * @param pageIndex zero-based page index
 * @param name texture page display name
 * @param width texture width in pixels
 * @param height texture height in pixels
 * @param selected whether this page is the active tab in the editor window
 * @param items model images currently placed on this texture page
 */
@CubismEditor(from = "5.0.00")
public record TextureAtlasEditorPage(
        int pageIndex, String name, int width, int height, boolean selected, List<TextureAtlasEditorItem> items) {

    /**
     * Creates a new {@code TextureAtlasEditorPage} instance.
     *
     * @param pageIndex the page index
     * @param name the name
     * @param width the width
     * @param height the height
     * @param selected the selected
     * @param items the items
     */
    public TextureAtlasEditorPage {
        if (pageIndex < 0) {
            throw new IllegalArgumentException("pageIndex must not be negative");
        }
        name = name == null ? "" : name;
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("page dimensions must not be negative");
        }
        items = List.copyOf(Objects.requireNonNull(items, "items"));
    }

    private static final long RGBA_BYTES_PER_PIXEL = 4L;
    private static final double BYTES_PER_MEGABYTE = 1024.0 * 1024.0;

    /**
     * Returns the texture page area in square pixels.
     *
     * @return the area
     */
    public long area() {
        return (long) width * (long) height;
    }

    /**
     * Returns the estimated uncompressed RGBA8888 texture memory footprint in bytes
     * ({@code area() * 4L}).
     *
     * @return estimated RGBA VRAM footprint in bytes
     */
    @CubismEditor(from = "5.0.00")
    public long estimatedRgbaVramBytes() {
        return area() * RGBA_BYTES_PER_PIXEL;
    }

    /**
     * Returns the estimated uncompressed RGBA8888 texture memory footprint in mebibytes
     * ({@code estimatedRgbaVramBytes() / (1024.0 * 1024.0)}).
     *
     * @return estimated RGBA VRAM footprint in MB
     */
    @CubismEditor(from = "5.0.00")
    public double estimatedRgbaVramMegabytes() {
        return estimatedRgbaVramBytes() / BYTES_PER_MEGABYTE;
    }

    /**
     * Returns the sum of unscaled model image areas on this texture page.
     *
     * @return the unscaled model image area sum
     */
    public long unscaledModelImageAreaSum() {
        long sum = 0L;
        for (TextureAtlasEditorItem item : items) {
            sum += item.sourceArea();
        }
        return sum;
    }

    /**
     * Returns the sum of scaled model image areas on this texture page.
     *
     * @return the scaled model image area sum
     */
    public double scaledModelImageAreaSum() {
        double sum = 0.0;
        for (TextureAtlasEditorItem item : items) {
            sum += item.scaledArea();
        }
        return sum;
    }

    /**
     * Returns the ratio of scaled model image area sum to texture page area.
     *
     * @return the occupancy ratio
     */
    public double occupancyRatio() {
        final long pageArea = area();
        return pageArea > 0L ? scaledModelImageAreaSum() / (double) pageArea : 0.0;
    }

    /**
     * Returns the ratio of unscaled model image area sum to texture page area.
     *
     * @return the unscaled occupancy ratio
     */
    public double unscaledOccupancyRatio() {
        final long pageArea = area();
        return pageArea > 0L ? (double) unscaledModelImageAreaSum() / (double) pageArea : 0.0;
    }
}
