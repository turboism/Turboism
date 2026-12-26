package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** Reserves every visible model pixel, including pixels outside the mesh. */
final class TextureAtlasModelImageOutline {
    static final String EDIT_LAYER_IMAGE = "cubism.texture-atlas.scale-lock.edit-layer-image";
    private static final String FILTERED_IMAGE = "getFilteredImage";
    private static final String IMAGE = "getImage";
    private static final String BUFFERED_IMAGE = "getJBufferedImage";
    private static final int MAX_CELLS_PER_AXIS = 64;
    private static final int ALPHA_SHIFT = 24;

    private TextureAtlasModelImageOutline() {}

    static TextureAtlasOutlineExtractor.Extraction read(
            VerifiedMemberResolver resolver, Object layer, int width, int height) {
        try {
            Object model = resolver.invoke(EDIT_LAYER_IMAGE, layer);
            Object resource =
                    ReflectAccess.publicMethod(model.getClass(), FILTERED_IMAGE).invoke(model);
            Object image =
                    ReflectAccess.publicMethod(resource.getClass(), IMAGE).invoke(resource);
            Object raw =
                    ReflectAccess.publicMethod(image.getClass(), BUFFERED_IMAGE).invoke(image);
            if (!(raw instanceof BufferedImage pixels)
                    || pixels.getWidth() != width
                    || pixels.getHeight() != height
                    || !pixels.getColorModel().hasAlpha()) return null;
            return extract(pixels);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return null;
        }
    }

    /** Converts extracted outline rings into closed AWT shapes for geometric union. */
    static List<Shape> toShapes(TextureAtlasOutline outline) {
        var shapes = new ArrayList<Shape>(outline.rings().size());
        for (double[][] ring : outline.rings()) {
            var path = new Path2D.Double();
            path.moveTo(ring[0][0], ring[0][1]);
            for (int i = 1; i < ring.length; i++) path.lineTo(ring[i][0], ring[i][1]);
            path.closePath();
            shapes.add(path);
        }
        return shapes;
    }

    /** Computes the tight axis-aligned bounding box of all outline rings. */
    static Rectangle2D boundsOf(TextureAtlasOutline outline) {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (double[][] ring : outline.rings()) {
            for (double[] point : ring) {
                minX = Math.min(minX, point[0]);
                minY = Math.min(minY, point[1]);
                maxX = Math.max(maxX, point[0]);
                maxY = Math.max(maxY, point[1]);
            }
        }
        if (!Double.isFinite(minX) || maxX <= minX || maxY <= minY) return null;
        return new Rectangle2D.Double(minX, minY, maxX - minX, maxY - minY);
    }

    /** Whole occupied cells bound contour complexity without discarding faint edges or isolated pixels. */
    private static TextureAtlasOutlineExtractor.Extraction extract(BufferedImage pixels) {
        int width = pixels.getWidth();
        int height = pixels.getHeight();
        int dx = (width - 1) / MAX_CELLS_PER_AXIS + 1;
        int dy = (height - 1) / MAX_CELLS_PER_AXIS + 1;
        var occupied = new BitSet(MAX_CELLS_PER_AXIS);
        var spans = new Path2D.Double();
        int[] row = new int[width];
        var alpha = pixels.getAlphaRaster();
        int columns = (width - 1) / dx + 1;
        for (int top = 0; top < height; top += dy) {
            int bottom = Math.min(height, top + dy);
            occupied.clear();
            for (int y = top; y < bottom && occupied.cardinality() < columns; y++) {
                if (alpha != null) alpha.getSamples(0, y, width, 1, 0, row);
                else pixels.getRGB(0, y, width, 1, row, 0, width);
                for (int cell = occupied.nextClearBit(0); cell < columns; cell = occupied.nextClearBit(cell + 1)) {
                    int limit = Math.min(width, (cell + 1) * dx);
                    for (int x = cell * dx; x < limit; x++) {
                        if ((alpha == null ? row[x] >>> ALPHA_SHIFT : row[x]) != 0) {
                            occupied.set(cell);
                            break;
                        }
                    }
                }
            }
            for (int start = occupied.nextSetBit(0); start >= 0; ) {
                int end = occupied.nextClearBit(start);
                int left = start * dx;
                int right = Math.min(width, end * dx);
                spans.append(new Rectangle2D.Double(left, top, right - left, bottom - top), false);
                start = occupied.nextSetBit(end);
            }
        }
        var result = TextureAtlasOutlineExtractor.extract(List.of(spans));
        if (result == null) return null;
        var rings = result.outline().rings().stream()
                .map(TextureAtlasModelImageOutline::corners)
                .toList();
        return new TextureAtlasOutlineExtractor.Extraction(
                new TextureAtlasOutline(rings), result.holesFilled(), result.ringCount());
    }

    /** Scanline boundaries add redundant vertices along straight edges of the orthogonal union. */
    private static double[][] corners(double[][] ring) {
        var corners = new ArrayList<double[]>();
        for (int i = 0; i < ring.length; i++) {
            double[] previous = ring[(i + ring.length - 1) % ring.length];
            double[] next = ring[(i + 1) % ring.length];
            if (previous[0] != next[0] && previous[1] != next[1]) corners.add(ring[i]);
        }
        return corners.toArray(double[][]::new);
    }
}
