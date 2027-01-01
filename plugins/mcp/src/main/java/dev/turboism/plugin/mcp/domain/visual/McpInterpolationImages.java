package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.domain.visual.McpInterpolationSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpDomainConstants;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import java.awt.Color;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.SinglePixelPackedSampleModel;
import java.awt.image.WritableRaster;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;
import javax.imageio.*;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/** All samples share one pixel window. Derived previews never change the host pose. */
public final class McpInterpolationImages {
    /** Constant or field for gif mime. */
    public static final String GIF_MIME = McpDomainConstants.GIF_MIME;

    private static final String PNG = "image/png",
            SOFTWARE = McpSoftwarePoseEvaluator.RENDERER_ID,
            PIXELS = "visible_change_union",
            UNCHANGED = "no_visible_change",
            EXPLICIT = "explicit_crop",
            CONTROL = "GraphicControlExtension",
            DELAY = "delayTime",
            DELAY_TICKS = "12",
            EXTENSIONS = "ApplicationExtensions",
            EXTENSION = "ApplicationExtension",
            APP = "applicationID",
            NETSCAPE = "NETSCAPE",
            AUTH = "authenticationCode",
            VERSION = "2.0";
    private static final byte[] LOOP = {1, 0, 0};
    private static final int LABEL = 24,
            FONT = 13,
            GAP = 3,
            INSET = 6,
            BASELINE_Y = 17,
            MIN_WIDTH = 140,
            NO_TOLERANCE = 0;
    private static final Color BACKGROUND = new Color(0x242932);
    private final List<Map<String, Object>> images = new ArrayList<>(), attachments = new ArrayList<>();
    private int bytes;

    /** BudgetExceeded definition for budget exceeded. */
    public static final class BudgetExceeded extends IllegalStateException {}

    private McpInterpolationImages() {}

    private record PixelView(int[] pixels, int stride, int originX, int originY, boolean direct) {}

    /**
     * Handles difference.
     *
     * @param a a
     * @param b b
     * @param crop crop
     * @param bounds bounds
     * @return result of difference
     */
    public static int difference(BufferedImage a, BufferedImage b, McpRenderGeometry.Crop crop, Rectangle bounds) {
        int left = crop == null ? 0 : crop.x(), top = crop == null ? 0 : crop.y();
        int width = crop == null ? a.getWidth() : crop.width(), height = crop == null ? a.getHeight() : crop.height();
        if (width <= 0 || height <= 0) return 0;
        return difference(
                pixelView(a, left, top, width, height),
                pixelView(b, left, top, width, height),
                left,
                top,
                width,
                height,
                bounds);
    }

    private static int difference(
            PixelView aView, PixelView bView, int left, int top, int width, int height, Rectangle bounds) {
        if (width <= 0 || height <= 0) return 0;
        int count = 0;
        int[] aPixels = aView.pixels(), bPixels = bView.pixels();
        int aStride = aView.stride(), bStride = bView.stride();
        int aRow = (top - aView.originY()) * aStride + (left - aView.originX());
        int bRow = (top - bView.originY()) * bStride + (left - bView.originX());
        for (int dy = 0; dy < height; dy++) {
            for (int dx = 0; dx < width; dx++) {
                int first = aPixels[aRow + dx], second = bPixels[bRow + dx];
                if (first == second || !McpRasterValidation.differs(first, second, NO_TOLERANCE)) continue;
                count++;
                if (bounds != null) bounds.add(left + dx, top + dy);
            }
            aRow += aStride;
            bRow += bStride;
        }
        return count;
    }

    /**
     * Handles build.
     *
     * @param scan scan
     * @param images images
     * @param labels labels
     * @param out out
     * @return result of build
     * @throws IOException if image encoding fails
     */
    public static List<Map<String, Object>> build(
            McpInterpolation scan, List<BufferedImage> images, List<String> labels, Map<String, Object> out)
            throws IOException {
        var result = new McpInterpolationImages();
        var first = images.get(0);
        int w = first.getWidth(), h = first.getHeight();
        out.put(WIDTH, w);
        out.put(HEIGHT, h);
        out.put(RENDERER, SOFTWARE);
        int viewLeft = scan.crop == null ? 0 : scan.crop.x();
        int viewTop = scan.crop == null ? 0 : scan.crop.y();
        int viewWidth = scan.crop == null ? w : scan.crop.width();
        int viewHeight = scan.crop == null ? h : scan.crop.height();
        var views = new PixelView[images.size()];
        for (int i = 0; i < images.size(); i++) {
            views[i] = pixelView(images.get(i), viewLeft, viewTop, viewWidth, viewHeight);
        }
        var bounds = new Rectangle(0, 0, -1, -1);
        var changes = new ArrayList<Map<String, Object>>();
        boolean matrix = MATRIX.equals(scan.mode);
        for (int i = 1; i < images.size(); i++) {
            if (!matrix || i % scan.columns != 0)
                changes.add(delta(views, i - 1, i, viewLeft, viewTop, viewWidth, viewHeight, bounds));
            if (matrix && i >= scan.columns)
                changes.add(delta(views, i - scan.columns, i, viewLeft, viewTop, viewWidth, viewHeight, bounds));
        }
        out.put(DELTAS, changes);
        var largest = Collections.max(changes, Comparator.comparingInt(d -> (int) d.get(CHANGED)));
        if ((int) largest.get(CHANGED) > 0) out.put(MAX_DELTA, largest);
        var window = scan.crop;
        String source = EXPLICIT;
        if (window == null) {
            window = new McpRenderGeometry.Crop(0, 0, w, h);
            source = scan.region;
            if (!FULL.equals(scan.region)) {
                if (bounds.width < 0) source = UNCHANGED;
                else {
                    source = PIXELS;
                    bounds.width++;
                    bounds.height++;
                    bounds.grow((int) Math.ceil(bounds.width * scan.padding), (int)
                            Math.ceil(bounds.height * scan.padding));
                    bounds = bounds.intersection(new Rectangle(w, h));
                    window = new McpRenderGeometry.Crop(bounds.x, bounds.y, bounds.width, bounds.height);
                }
            }
        }
        if (CHANGES_ONLY.equals(scan.region)) {
            clearStaticPixels(images, views, window);
            source = bounds.width < 0 ? UNCHANGED : CHANGES_ONLY;
        }
        out.put(REGION_SOURCE, source);
        out.put(CROP, window.metadata());
        out.put(ROW_SIZE, scan.columns);
        var cells = new ArrayList<BufferedImage>();
        for (var image : images) cells.add(image.getSubimage(window.x(), window.y(), window.width(), window.height()));
        if (scan.formats.contains(SHEET)) result.attach(SHEET, null, png(sheet(cells, labels, scan.columns)));
        if (scan.formats.contains(FRAMES))
            for (int i = 0; i < cells.size(); i++) result.attach(FRAMES, i, png(cells.get(i)));
        if (scan.formats.contains(GIF)) result.attach(GIF, null, gif(cells));
        out.put(ATTACHMENTS, result.attachments);
        return result.images;
    }

    /** A common mask preserves the original pixel values before and after a transient defect. */
    static void clearStaticPixels(List<BufferedImage> images, McpRenderGeometry.Crop window) {
        if (images.isEmpty() || window.width() <= 0 || window.height() <= 0) return;
        var views = new PixelView[images.size()];
        for (int i = 0; i < images.size(); i++) {
            views[i] = pixelView(images.get(i), window.x(), window.y(), window.width(), window.height());
        }
        clearStaticPixels(images, views, window);
    }

    private static void clearStaticPixels(
            List<BufferedImage> images, PixelView[] views, McpRenderGeometry.Crop window) {
        int count = images.size();
        int width = window.width(), height = window.height();
        if (count == 0 || width <= 0 || height <= 0) return;
        int[][] buffers = new int[count][];
        int[] strides = new int[count];
        int[] rowOffsets = new int[count];
        for (int i = 0; i < count; i++) {
            PixelView view = views[i];
            buffers[i] = view.pixels();
            strides[i] = view.stride();
            rowOffsets[i] = (window.y() - view.originY()) * view.stride() + (window.x() - view.originX());
        }
        int[] firstPixels = buffers[0];
        boolean anyCleared = false;
        for (int dy = 0; dy < height; dy++) {
            int firstRow = rowOffsets[0];
            columns:
            for (int dx = 0; dx < width; dx++) {
                int first = firstPixels[firstRow + dx];
                for (int i = 1; i < count; i++) {
                    int value = buffers[i][rowOffsets[i] + dx];
                    if (first != value && McpRasterValidation.differs(first, value, NO_TOLERANCE)) continue columns;
                }
                anyCleared = true;
                for (int i = 0; i < count; i++) buffers[i][rowOffsets[i] + dx] = 0;
            }
            for (int i = 0; i < count; i++) rowOffsets[i] += strides[i];
        }
        if (anyCleared) {
            for (int i = 0; i < count; i++) {
                PixelView view = views[i];
                if (!view.direct()) {
                    int offset = (window.y() - view.originY()) * view.stride() + (window.x() - view.originX());
                    images.get(i).setRGB(window.x(), window.y(), width, height, view.pixels(), offset, view.stride());
                }
            }
        }
    }

    static int[] directArgbPixels(BufferedImage image) {
        if (image.getType() != BufferedImage.TYPE_INT_ARGB) return null;
        WritableRaster raster = image.getRaster();
        if (raster.getMinX() != 0
                || raster.getMinY() != 0
                || raster.getSampleModelTranslateX() != 0
                || raster.getSampleModelTranslateY() != 0) return null;
        if (!(raster.getDataBuffer() instanceof DataBufferInt dataBuffer)) return null;
        if (dataBuffer.getNumBanks() != 1 || dataBuffer.getOffset() != 0) return null;
        if (!(raster.getSampleModel() instanceof SinglePixelPackedSampleModel sampleModel)) return null;
        if (sampleModel.getScanlineStride() != image.getWidth()) return null;
        int[] data = dataBuffer.getData();
        if (data.length < (long) image.getWidth() * image.getHeight()) return null;
        return data;
    }

    static int[] argbPixels(BufferedImage image) {
        int[] direct = directArgbPixels(image);
        if (direct != null) return direct;
        int width = image.getWidth(), height = image.getHeight();
        int[] pixels = new int[width * height];
        image.getRGB(0, 0, width, height, pixels, 0, width);
        return pixels;
    }

    private static PixelView pixelView(BufferedImage image, int left, int top, int width, int height) {
        int[] direct = directArgbPixels(image);
        if (direct != null) return new PixelView(direct, image.getWidth(), 0, 0, true);
        int[] pixels = new int[width * height];
        image.getRGB(left, top, width, height, pixels, 0, width);
        return new PixelView(pixels, width, left, top, false);
    }

    private static Map<String, Object> delta(
            PixelView[] views, int a, int b, int left, int top, int width, int height, Rectangle bounds) {
        return Map.of(START, a, END, b, CHANGED, difference(views[a], views[b], left, top, width, height, bounds));
    }

    private static byte[] png(BufferedImage image) throws IOException {
        try {
            return McpMeshRasterizer.encodePng(image, McpRenderDomain.MAX_PNG_BYTES);
        } catch (IllegalStateException failure) {
            throw new BudgetExceeded();
        }
    }

    private void attach(String format, Integer sample, byte[] data) {
        bytes += data.length;
        if (bytes > McpRenderDomain.MAX_PNG_BYTES) throw new BudgetExceeded();
        images.add(Map.of(
                "type",
                "image",
                "mimeType",
                GIF.equals(format) ? GIF_MIME : PNG,
                "data",
                Base64.getEncoder().encodeToString(data)));
        attachments.add(
                sample == null
                        ? Map.of(FORMAT, format, CONTENT, images.size())
                        : Map.of(FORMAT, format, CONTENT, images.size(), INDEX, sample));
    }

    private static BufferedImage sheet(List<BufferedImage> cells, List<String> labels, int columns) {
        int w = cells.get(0).getWidth(), h = cells.get(0).getHeight();
        int stride = Math.max(w, MIN_WIDTH) + GAP, row = h + LABEL + GAP;
        var sheet = new BufferedImage(
                columns * stride, ((cells.size() + columns - 1) / columns) * row, BufferedImage.TYPE_INT_RGB);
        var g = sheet.createGraphics();
        try {
            g.setColor(BACKGROUND);
            g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, FONT));
            for (int i = 0; i < cells.size(); i++) {
                int x = (i % columns) * stride, y = (i / columns) * row;
                g.drawImage(cells.get(i), x + (stride - w) / 2, y + LABEL, null);
                g.setColor(Color.WHITE);
                var text = labels.get(i);
                if (g.getFontMetrics().stringWidth(text) > stride - INSET) text = Integer.toString(i);
                g.drawString(text, x + INSET, y + BASELINE_Y);
            }
        } finally {
            g.dispose();
        }
        return sheet;
    }

    private static byte[] gif(List<BufferedImage> cells) throws IOException {
        var writer = ImageIO.getImageWritersByFormatName(GIF).next();
        var encoded = new ByteArrayOutputStream();
        try (var stream = new MemoryCacheImageOutputStream(encoded)) {
            writer.setOutput(stream);
            writer.prepareWriteSequence(null);
            boolean initial = true;
            for (var cell : cells) {
                var rgb = new BufferedImage(cell.getWidth(), cell.getHeight(), BufferedImage.TYPE_INT_RGB);
                var g = rgb.createGraphics();
                try {
                    g.drawImage(cell, 0, 0, BACKGROUND, null);
                } finally {
                    g.dispose();
                }
                var params = writer.getDefaultWriteParam();
                var meta = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(rgb), params);
                var format = meta.getNativeMetadataFormatName();
                var root = (IIOMetadataNode) meta.getAsTree(format);
                var control =
                        (IIOMetadataNode) root.getElementsByTagName(CONTROL).item(0);
                control.setAttribute(DELAY, DELAY_TICKS);
                if (initial) {
                    var extensions = new IIOMetadataNode(EXTENSIONS);
                    var extension = new IIOMetadataNode(EXTENSION);
                    extension.setAttribute(APP, NETSCAPE);
                    extension.setAttribute(AUTH, VERSION);
                    extension.setUserObject(LOOP.clone());
                    extensions.appendChild(extension);
                    root.appendChild(extensions);
                    initial = false;
                }
                meta.setFromTree(format, root);
                writer.writeToSequence(new IIOImage(rgb, null, meta), params);
            }
            writer.endWriteSequence();
        } finally {
            writer.dispose();
        }
        return encoded.toByteArray();
    }
}
