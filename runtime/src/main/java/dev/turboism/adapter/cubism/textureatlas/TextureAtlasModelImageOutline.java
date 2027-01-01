package dev.turboism.adapter.cubism.textureatlas;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Reserves every visible model pixel, including pixels outside the mesh. */
final class TextureAtlasModelImageOutline {
    static final String EDIT_LAYER_IMAGE = "cubism.texture-atlas.scale-lock.edit-layer-image";
    private static final String FILTERED_IMAGE = hostSymbol("modelImage.getFilteredImage");
    private static final String IMAGE = "getImage";
    private static final String BUFFERED_IMAGE = hostSymbol("writableImage.getJBufferedImage");
    private static final int MAX_CELLS_PER_AXIS = 64;
    private static final int ALPHA_SHIFT = 24;
    private static final int EAST = 0;
    private static final int SOUTH = 1;
    private static final int WEST = 2;
    private static final int NORTH = 3;
    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DY = {0, 1, 0, -1};

    private TextureAtlasModelImageOutline() {}

    /** Compact <= 64x64 cell occupancy grid detached from the source {@link BufferedImage}. */
    static final class OccupancyGrid {
        final long[] rowBits;
        final int width;
        final int height;
        final int dx;
        final int dy;
        final int columns;
        final int rows;

        OccupancyGrid(long[] rowBits, int width, int height, int dx, int dy, int columns, int rows) {
            this.rowBits = rowBits;
            this.width = width;
            this.height = height;
            this.dx = dx;
            this.dy = dy;
            this.columns = columns;
            this.rows = rows;
        }

        /** Tight axis-aligned bounding box covering all occupied cells, or {@code null} when empty. */
        Rectangle2D bounds() {
            int minRow = -1;
            int maxRow = -1;
            long anyCol = 0L;
            for (int r = 0; r < rows; r++) {
                long bits = rowBits[r];
                if (bits != 0L) {
                    if (minRow < 0) minRow = r;
                    maxRow = r;
                    anyCol |= bits;
                }
            }
            if (anyCol == 0L) return null;
            int minCol = Long.numberOfTrailingZeros(anyCol);
            int maxCol = Long.SIZE - 1 - Long.numberOfLeadingZeros(anyCol);
            double minX = (double) minCol * dx;
            double minY = (double) minRow * dy;
            double maxX = Math.min(width, (double) (maxCol + 1) * dx);
            double maxY = Math.min(height, (double) (maxRow + 1) * dy);
            if (maxX <= minX || maxY <= minY) return null;
            return new Rectangle2D.Double(minX, minY, maxX - minX, maxY - minY);
        }
    }

    static TextureAtlasOutlineExtractor.Extraction read(
            VerifiedMemberResolver resolver, Object layer, int width, int height) {
        try (GeneratedTextureAtlasCallSites handles = GeneratedTextureAtlasCallSites.bind(resolver)) {
            return read(handles, layer, width, height);
        }
    }

    static TextureAtlasOutlineExtractor.Extraction read(
            GeneratedTextureAtlasCallSites handles, Object layer, int width, int height) {
        OccupancyGrid grid = scan(handles, layer, width, height);
        return grid == null ? null : trace(grid);
    }

    static OccupancyGrid scan(VerifiedMemberResolver resolver, Object layer, int width, int height) {
        try (GeneratedTextureAtlasCallSites handles = GeneratedTextureAtlasCallSites.bind(resolver)) {
            return scan(handles, layer, width, height);
        }
    }

    static OccupancyGrid scan(GeneratedTextureAtlasCallSites handles, Object layer, int width, int height) {
        try {
            Object model = handles.scaleLockEditLayerImage().invoke(layer);
            Object resource = invokeCached(FILTERED_IMAGE, model);
            Object image = invokeCached(IMAGE, resource);
            Object raw = invokeCached(BUFFERED_IMAGE, image);
            if (!(raw instanceof BufferedImage pixels)
                    || pixels.getWidth() != width
                    || pixels.getHeight() != height
                    || !pixels.getColorModel().hasAlpha()) return null;
            return scan(pixels);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return null;
        }
    }

    static TextureAtlasOutlineExtractor.Extraction extract(BufferedImage pixels) {
        OccupancyGrid grid = scan(pixels);
        return grid == null ? null : trace(grid);
    }

    /** Whole occupied cells bound contour complexity without discarding faint edges or isolated pixels. */
    static OccupancyGrid scan(BufferedImage pixels) {
        int width = pixels.getWidth();
        int height = pixels.getHeight();
        if (width <= 0 || height <= 0) return null;
        int dx = (width - 1) / MAX_CELLS_PER_AXIS + 1;
        int dy = (height - 1) / MAX_CELLS_PER_AXIS + 1;
        int columns = (width - 1) / dx + 1;
        int rows = (height - 1) / dy + 1;
        long fullRowMask = columns == Long.SIZE ? -1L : (1L << columns) - 1L;
        long[] rowBits = new long[rows];
        int[] row = new int[width];
        var alpha = pixels.getAlphaRaster();
        boolean anyOccupied = false;
        for (int r = 0, top = 0; r < rows; r++, top += dy) {
            int bottom = Math.min(height, top + dy);
            long occupied = 0L;
            for (int y = top; y < bottom && occupied != fullRowMask; y++) {
                if (alpha != null) alpha.getSamples(0, y, width, 1, 0, row);
                else pixels.getRGB(0, y, width, 1, row, 0, width);
                long remaining = (~occupied) & fullRowMask;
                while (remaining != 0L) {
                    int cell = Long.numberOfTrailingZeros(remaining);
                    remaining &= remaining - 1L;
                    int limit = Math.min(width, (cell + 1) * dx);
                    for (int x = cell * dx; x < limit; x++) {
                        if ((alpha == null ? row[x] >>> ALPHA_SHIFT : row[x]) != 0) {
                            occupied |= 1L << cell;
                            break;
                        }
                    }
                }
            }
            if (occupied != 0L) {
                rowBits[r] = occupied;
                anyOccupied = true;
            }
        }
        return anyOccupied ? new OccupancyGrid(rowBits, width, height, dx, dy, columns, rows) : null;
    }

    /**
     * Traces minimal orthogonal corner rings directly from the <= 64x64 occupancy grid in linear time.
     * Edges are oriented clockwise (occupied interior on the right) and saddle vertices always prefer
     * turning right so diagonally touching cells split into simple, non-self-intersecting rings.
     */
    static TextureAtlasOutlineExtractor.Extraction trace(OccupancyGrid grid) {
        int columns = grid.columns;
        int rows = grid.rows;
        int stride = columns + 1;
        byte[] outgoing = new byte[(rows + 1) * stride];
        long[] rowBits = grid.rowBits;

        for (int r = 0; r < rows; r++) {
            long bits = rowBits[r];
            if (bits == 0L) continue;
            long prevRow = r > 0 ? rowBits[r - 1] : 0L;
            long nextRow = r + 1 < rows ? rowBits[r + 1] : 0L;
            int topBase = r * stride;
            int bottomBase = (r + 1) * stride;
            while (bits != 0L) {
                int c = Long.numberOfTrailingZeros(bits);
                bits &= bits - 1L;
                long bit = 1L << c;
                if ((prevRow & bit) == 0L) outgoing[topBase + c] |= (byte) (1 << EAST);
                if (c + 1 == columns || (rowBits[r] & (bit << 1)) == 0L)
                    outgoing[topBase + c + 1] |= (byte) (1 << SOUTH);
                if ((nextRow & bit) == 0L) outgoing[bottomBase + c + 1] |= (byte) (1 << WEST);
                if (c == 0 || (rowBits[r] & (bit >>> 1)) == 0L) outgoing[bottomBase + c] |= (byte) (1 << NORTH);
            }
        }

        double[] xCoords = new double[columns + 1];
        for (int gx = 0; gx <= columns; gx++) xCoords[gx] = Math.min(grid.width, (double) gx * grid.dx);
        double[] yCoords = new double[rows + 1];
        for (int gy = 0; gy <= rows; gy++) yCoords[gy] = Math.min(grid.height, (double) gy * grid.dy);

        List<double[][]> outerRings = new ArrayList<>();
        boolean holesFilled = false;
        List<double[]> ringPoints = new ArrayList<>();

        for (int startV = 0; startV < outgoing.length; startV++) {
            while (outgoing[startV] != 0) {
                int startDir = Integer.numberOfTrailingZeros(outgoing[startV] & 0xF);
                outgoing[startV] &= (byte) ~(1 << startDir);
                ringPoints.clear();

                int vx = startV % stride;
                int vy = startV / stride;
                int dir = startDir;

                while (true) {
                    vx += DX[dir];
                    vy += DY[dir];
                    int v = vy * stride + vx;
                    int nextDir = chooseNextDir(outgoing, v, startV, startDir, dir);
                    if (nextDir < 0) {
                        if (dir != startDir) {
                            ringPoints.add(new double[] {xCoords[vx], yCoords[vy]});
                        }
                        break;
                    }
                    outgoing[v] &= (byte) ~(1 << nextDir);
                    if (nextDir != dir) {
                        ringPoints.add(new double[] {xCoords[vx], yCoords[vy]});
                    }
                    dir = nextDir;
                }

                if (ringPoints.size() >= 3) {
                    double[][] ring = ringPoints.toArray(double[][]::new);
                    double area = signedArea(ring);
                    if (area > 0.0) {
                        outerRings.add(ring);
                    } else if (area < 0.0) {
                        holesFilled = true;
                    }
                }
            }
        }

        if (outerRings.isEmpty()) return null;
        if (holesFilled && outerRings.size() > 1) {
            outerRings = TextureAtlasOutlineExtractor.removeContainedRings(outerRings);
            if (outerRings.isEmpty()) return null;
        }
        List<double[][]> immutable = List.copyOf(outerRings);
        return new TextureAtlasOutlineExtractor.Extraction(
                new TextureAtlasOutline(immutable), holesFilled, immutable.size());
    }

    /** Prefers right turn, then straight, then left turn; returns -1 when closing the loop at startV. */
    private static int chooseNextDir(byte[] outgoing, int v, int startV, int startDir, int dir) {
        int right = (dir + 1) & 3;
        if (v == startV && right == startDir) return -1;
        if ((outgoing[v] & (1 << right)) != 0) return right;

        if (v == startV && dir == startDir) return -1;
        if ((outgoing[v] & (1 << dir)) != 0) return dir;

        int left = (dir + 3) & 3;
        if (v == startV && left == startDir) return -1;
        if ((outgoing[v] & (1 << left)) != 0) return left;

        return -1;
    }

    private static double signedArea(double[][] ring) {
        double sum = 0.0;
        for (int i = 0; i < ring.length; i++) {
            double[] a = ring[i];
            double[] b = ring[(i + 1) % ring.length];
            sum += a[0] * b[1] - b[0] * a[1];
        }
        return sum * 0.5;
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

    static Optional<Method> cachedFilteredImageMethod(Class<?> type) {
        return Optional.ofNullable(HostHandleBinder.optionalPublicMethod(type, FILTERED_IMAGE));
    }

    static Optional<Method> cachedImageMethod(Class<?> type) {
        return Optional.ofNullable(HostHandleBinder.optionalPublicMethod(type, IMAGE));
    }

    static Optional<Method> cachedBufferedImageMethod(Class<?> type) {
        return Optional.ofNullable(HostHandleBinder.optionalPublicMethod(type, BUFFERED_IMAGE));
    }

    private static Object invokeCached(String methodName, Object target) throws ReflectiveOperationException {
        if (target == null) return null;
        Method method = HostHandleBinder.optionalPublicMethod(target.getClass(), methodName);
        if (method == null) return null;
        return HostHandleBinder.invokeMethod(method, target);
    }
}
