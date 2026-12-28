package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.domain.visual.McpInterpolationSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpDomainConstants;
import dev.turboism.plugin.mcp.geometry.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator;
import java.awt.Color;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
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
        int count = 0;
        int left = crop == null ? 0 : crop.x(), top = crop == null ? 0 : crop.y();
        int right = crop == null ? a.getWidth() : left + crop.width(),
                bottom = crop == null ? a.getHeight() : top + crop.height();
        for (int y = top; y < bottom; y++)
            for (int x = left; x < right; x++) {
                int first = a.getRGB(x, y), second = b.getRGB(x, y);
                if (first == second || !McpRasterValidation.differs(first, second, NO_TOLERANCE)) continue;
                count++;
                if (bounds != null) bounds.add(x, y);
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
        var bounds = new Rectangle(0, 0, -1, -1);
        var changes = new ArrayList<Map<String, Object>>();
        boolean matrix = MATRIX.equals(scan.mode);
        for (int i = 1; i < images.size(); i++) {
            if (!matrix || i % scan.columns != 0) changes.add(delta(images, i - 1, i, scan.crop, bounds));
            if (matrix && i >= scan.columns) changes.add(delta(images, i - scan.columns, i, scan.crop, bounds));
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
            clearStaticPixels(images, window);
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
    private static void clearStaticPixels(List<BufferedImage> images, McpRenderGeometry.Crop window) {
        for (int y = window.y(); y < window.y() + window.height(); y++)
            columns:
            for (int x = window.x(); x < window.x() + window.width(); x++) {
                int first = images.get(0).getRGB(x, y);
                for (int i = 1; i < images.size(); i++)
                    if (McpRasterValidation.differs(first, images.get(i).getRGB(x, y), NO_TOLERANCE)) continue columns;
                for (var image : images) image.setRGB(x, y, 0);
            }
    }

    private static Map<String, Object> delta(
            List<BufferedImage> images, int a, int b, McpRenderGeometry.Crop crop, Rectangle bounds) {
        return Map.of(START, a, END, b, CHANGED, difference(images.get(a), images.get(b), crop, bounds));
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
