package dev.turboism.plugin.declarativemesh.geometry;

import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Implements the four-level coordinate transformation chain for semantic ArtMesh generation.
 *
 * <p>Decouples agent-visible Crop UV coordinates ({@code [0, 1]^2}), intrinsic alpha-mask frames,
 * source raster pixel coordinates, and Cubism model/UV binding coordinates so VLM resizing, rotated
 * parts, atlas sub-tiles, and Y-axis flips introduce zero geometric drift.
 */
public final class CoordinateFrames {

    private static final int UV_TO_PIXEL_LENGTH = 6;
    private static final double SINGULAR_DETERMINANT = 1.0e-12;
    private static final double ATLAS_SUBREGION_AREA_THRESHOLD = 0.92;
    private static final double ATLAS_TRIANGLE_PAD_PX = 2.0;
    private static final double BARYCENTRIC_BOUND_EPS = 1.0e-6;
    private static final double BARYCENTRIC_DET_EPS = 1.0e-12;
    private static final double BARYCENTRIC_INSIDE_EPS = -1.0e-4;
    private static final double AFFINE_EXACT_TOLERANCE = 1.0e-3;
    private static final double MIN_EXTRAPOLATION_AREA_RATIO = 0.01;
    private static final double MAX_EXTRAPOLATION_WEIGHT = 16.0;
    private static final double AFFINE_PIVOT_EPS = 1.0e-14;
    private static final double BOUNDS_SPAN_EPS = 1.0e-9;
    private static final int TRIANGLE_STRIDE = 3;
    private static final int ALPHA_SHIFT = 24;
    private static final int BYTE_MASK = 0xFF;
    private static final int MIN_AFFINE_POINTS = 3;
    private static final int MATRIX_DIM = 3;
    private static final int AUGMENTED_COLS = 4;
    private static final double HALF_PIXEL = 0.5;
    private static final double UV_MIN = 0.0;
    private static final double UV_MAX = 1.0;

    private final int rasterWidth;
    private final int rasterHeight;
    private final CropRect cropRect;
    private final CropRect tightAlphaRect;
    private final Affine2x3 uvToRasterPixel;
    private final Affine2x3 rasterPixelToUv;
    private final UvToModelMapper uvToModel;
    private final double pixelToModelDeterminant;

    private CoordinateFrames(
            final int rasterWidth,
            final int rasterHeight,
            final CropRect cropRect,
            final CropRect tightAlphaRect,
            final Affine2x3 uvToRasterPixel,
            final Affine2x3 rasterPixelToUv,
            final UvToModelMapper uvToModel,
            final double pixelToModelDeterminant) {
        this.rasterWidth = rasterWidth;
        this.rasterHeight = rasterHeight;
        this.cropRect = cropRect;
        this.tightAlphaRect = tightAlphaRect;
        this.uvToRasterPixel = uvToRasterPixel;
        this.rasterPixelToUv = rasterPixelToUv;
        this.uvToModel = uvToModel;
        this.pixelToModelDeterminant = pixelToModelDeterminant;
    }

    /**
     * Builds the four-level coordinate chain and isolated cropped alpha mask for one ArtMesh.
     *
     * <p>Restricts alpha scanning to the ArtMesh's own UV polygon when the texture is a multi-part
     * atlas page so neighbouring atlas tiles cannot contaminate the silhouette.
     *
     * @param existing current ArtMesh geometry providing UV-to-model correspondence
     * @param texture source texture raster and host UV-to-pixel affine
     * @param alphaThreshold minimum alpha value in {@code [1, 255]} counted as non-transparent
     * @param paddingPixels safety crop padding in pixels around the tight alpha bounding box
     * @return isolated cropped alpha context and exact coordinate transforms
     */
    public static CroppedAlphaContext extract(
            final ArtMeshGeometry existing,
            final TexturePixels texture,
            final int alphaThreshold,
            final int paddingPixels) {
        Objects.requireNonNull(existing, "existing");
        Objects.requireNonNull(texture, "texture");
        if (alphaThreshold < 1 || alphaThreshold > BYTE_MASK) {
            throw new IllegalArgumentException("alphaThreshold must be in [1, 255]");
        }
        if (paddingPixels < 0) {
            throw new IllegalArgumentException("paddingPixels must not be negative");
        }
        final int texW = texture.width();
        final int texH = texture.height();
        final Affine2x3 uvToPixel = fromUvToPixel(texW, texH, texture.uvToPixel());
        final Affine2x3 pixelToUv = uvToPixel.invertOrFallback(texW, texH);

        final CropRect searchRect = computeMeshUvBounds(existing, uvToPixel, texW, texH);
        final boolean atlasSubRegion =
                (double) searchRect.width() * searchRect.height() < ATLAS_SUBREGION_AREA_THRESHOLD * texW * texH;
        final boolean[] uvCoverage =
                atlasSubRegion && existing.triangleIndices().size() >= TRIANGLE_STRIDE
                        ? rasterizeMeshUvCoverage(existing, uvToPixel, searchRect)
                        : null;

        final int[] argb = texture.argb();
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int ly = 0; ly < searchRect.height(); ly++) {
            final int gy = searchRect.y() + ly;
            final int globalRow = gy * texW;
            final int localRow = ly * searchRect.width();
            for (int lx = 0; lx < searchRect.width(); lx++) {
                if (uvCoverage != null && !uvCoverage[localRow + lx]) {
                    continue;
                }
                final int gx = searchRect.x() + lx;
                final int alpha = (argb[globalRow + gx] >>> ALPHA_SHIFT) & BYTE_MASK;
                if (alpha >= alphaThreshold) {
                    if (gx < minX) minX = gx;
                    if (gx > maxX) maxX = gx;
                    if (gy < minY) minY = gy;
                    if (gy > maxY) maxY = gy;
                }
            }
        }
        if (minX > maxX) {
            throw new IllegalStateException("ArtMesh contains no pixels with alpha >= " + alphaThreshold);
        }

        final CropRect tightRect = new CropRect(minX, minY, maxX - minX + 1, maxY - minY + 1);
        final int cropX0 = clampInt(tightRect.x() - paddingPixels, 0, texW - 1);
        final int cropY0 = clampInt(tightRect.y() - paddingPixels, 0, texH - 1);
        final int cropX1 = clampInt(tightRect.right() + paddingPixels, cropX0 + 1, texW);
        final int cropY1 = clampInt(tightRect.bottom() + paddingPixels, cropY0 + 1, texH);
        final CropRect cropRect = new CropRect(cropX0, cropY0, cropX1 - cropX0, cropY1 - cropY0);

        final boolean[] alphaMask = new boolean[cropRect.width() * cropRect.height()];
        final int[] cropArgb = new int[cropRect.width() * cropRect.height()];
        for (int cy = 0; cy < cropRect.height(); cy++) {
            final int gy = cropRect.y() + cy;
            final int globalRow = gy * texW;
            final int cropRow = cy * cropRect.width();
            for (int cx = 0; cx < cropRect.width(); cx++) {
                final int gx = cropRect.x() + cx;
                final boolean allowed = isAllowedByUvCoverage(gx, gy, searchRect, uvCoverage);
                final int pixel = allowed ? argb[globalRow + gx] : 0;
                cropArgb[cropRow + cx] = pixel;
                final int alpha = (pixel >>> ALPHA_SHIFT) & BYTE_MASK;
                alphaMask[cropRow + cx] = alpha >= alphaThreshold;
            }
        }

        final UvToModelMapper uvToModel = UvToModelMapper.of(existing);
        final Affine2x3 pixelToModelAffine = Affine2x3.compose(uvToModel.affine(), pixelToUv);
        final CoordinateFrames frames = new CoordinateFrames(
                texW, texH, cropRect, tightRect, uvToPixel, pixelToUv, uvToModel, pixelToModelAffine.determinant());
        return new CroppedAlphaContext(frames, cropArgb, alphaMask);
    }

    /**
     * Returns the full source texture raster width in pixels.
     *
     * @return texture raster width in pixels
     */
    public int rasterWidth() {
        return rasterWidth;
    }

    /**
     * Returns the full source texture raster height in pixels.
     *
     * @return texture raster height in pixels
     */
    public int rasterHeight() {
        return rasterHeight;
    }

    /**
     * Returns the Level 1 padded crop rectangle in source raster pixel coordinates.
     *
     * @return padded crop rectangle
     */
    public CropRect cropRect() {
        return cropRect;
    }

    /**
     * Returns the tight non-zero alpha bounding rectangle in source raster pixel coordinates.
     *
     * @return tight opaque bounding rectangle
     */
    public CropRect tightAlphaRect() {
        return tightAlphaRect;
    }

    /**
     * Returns the determinant of the linear pixel-to-model mapping for winding parity detection.
     *
     * @return signed 2x2 determinant of the pixel-to-model linear transform
     */
    public double pixelToModelDeterminant() {
        return pixelToModelDeterminant;
    }

    /**
     * Projects a Level 1 Crop UV coordinate {@code (u, v) in [0, 1]^2} to Level 3 raster pixel space.
     *
     * @param u horizontal normalized crop coordinate
     * @param v vertical normalized crop coordinate
     * @return corresponding point in source raster pixel coordinates
     */
    public Point2 cropUvToRasterPixel(final double u, final double v) {
        final double px = cropRect.x() + u * cropRect.width();
        final double py = cropRect.y() + v * cropRect.height();
        return new Point2((float) px, (float) py);
    }

    /**
     * Projects a Level 1 Crop UV coordinate to crop-local pixel coordinates {@code [0, cropW] x [0, cropH]}.
     *
     * @param u horizontal normalized crop coordinate
     * @param v vertical normalized crop coordinate
     * @return corresponding point in crop-local pixel coordinates
     */
    public Point2 cropUvToCropLocal(final double u, final double v) {
        return new Point2((float) (u * cropRect.width()), (float) (v * cropRect.height()));
    }

    /**
     * Projects a crop-local pixel coordinate to Level 1 Crop UV space {@code [0, 1]^2}.
     *
     * @param localX horizontal crop-local pixel coordinate
     * @param localY vertical crop-local pixel coordinate
     * @return corresponding point in normalized Crop UV coordinates
     */
    public Point2 cropLocalToCropUv(final double localX, final double localY) {
        return new Point2((float) (localX / cropRect.width()), (float) (localY / cropRect.height()));
    }

    /**
     * Projects a crop-local pixel coordinate to Level 3 source raster pixel space.
     *
     * @param localX horizontal crop-local pixel coordinate
     * @param localY vertical crop-local pixel coordinate
     * @return corresponding point in source raster pixel coordinates
     */
    public Point2 cropLocalToRasterPixel(final double localX, final double localY) {
        return new Point2((float) (cropRect.x() + localX), (float) (cropRect.y() + localY));
    }

    /**
     * Projects a Level 3 source raster pixel coordinate to Level 4 normalized texture UV, clamped
     * safely to the valid raster boundary.
     *
     * @param rasterX horizontal source raster pixel coordinate
     * @param rasterY vertical source raster pixel coordinate
     * @return clamped normalized texture UV coordinate in {@code [0, 1]^2}
     */
    public Point2 rasterPixelToUv(final double rasterX, final double rasterY) {
        final double clampedX = Math.max(0.0, Math.min(rasterWidth, rasterX));
        final double clampedY = Math.max(0.0, Math.min(rasterHeight, rasterY));
        final Point2 raw = rasterPixelToUv.map(clampedX, clampedY);
        return new Point2((float) Math.max(UV_MIN, Math.min(UV_MAX, raw.x())), (float)
                Math.max(UV_MIN, Math.min(UV_MAX, raw.y())));
    }

    /**
     * Projects a Level 4 texture UV coordinate to Cubism model/canvas position space.
     *
     * @param u horizontal normalized texture UV coordinate
     * @param v vertical normalized texture UV coordinate
     * @return corresponding position in Cubism model space
     */
    public Point2 uvToModelPosition(final double u, final double v) {
        return uvToModel.map(u, v);
    }

    /**
     * Converts crop-local pixel vertices and CCW pixel-space triangles into Level 4 Cubism
     * {@link ArtMeshGeometry} with consistent CCW winding in model position space.
     *
     * @param cropLocalVertices vertices in crop-local pixel coordinates
     * @param triangleIndices flat vertex index triples
     * @return immutable Cubism ArtMesh geometry ready for validation and commit
     */
    public ArtMeshGeometry toArtMeshGeometry(
            final List<Point2> cropLocalVertices, final List<Integer> triangleIndices) {
        Objects.requireNonNull(cropLocalVertices, "cropLocalVertices");
        Objects.requireNonNull(triangleIndices, "triangleIndices");
        final List<Point2> uvs = new ArrayList<>(cropLocalVertices.size());
        final List<Point2> positions = new ArrayList<>(cropLocalVertices.size());
        for (final Point2 local : cropLocalVertices) {
            final double rasterX = cropRect.x() + local.x();
            final double rasterY = cropRect.y() + local.y();
            final Point2 uv = rasterPixelToUv(rasterX, rasterY);
            uvs.add(uv);
            positions.add(uvToModelPosition(uv.x(), uv.y()));
        }
        final List<Integer> oriented = orientTrianglesCcw(positions, triangleIndices);
        return new ArtMeshGeometry(positions, uvs, oriented);
    }

    /**
     * Maps a Level 4 texture UV to source raster pixel coordinates.
     *
     * @param u horizontal normalized texture UV coordinate
     * @param v vertical normalized texture UV coordinate
     * @return corresponding point in source raster pixel coordinates
     */
    public Point2 uvToRasterPixel(final double u, final double v) {
        return uvToRasterPixel.map(u, v);
    }

    /**
     * Orients the mesh counter-clockwise in model position space while preserving half-edge
     * manifold consistency. Flips all triangles uniformly when the net signed area is negative.
     */
    private static List<Integer> orientTrianglesCcw(final List<Point2> positions, final List<Integer> indices) {
        double signedAreaSum = 0.0;
        for (int i = 0; i + 2 < indices.size(); i += TRIANGLE_STRIDE) {
            final Point2 pa = positions.get(indices.get(i));
            final Point2 pb = positions.get(indices.get(i + 1));
            final Point2 pc = positions.get(indices.get(i + 2));
            signedAreaSum +=
                    (double) (pb.x() - pa.x()) * (pc.y() - pa.y()) - (double) (pb.y() - pa.y()) * (pc.x() - pa.x());
        }
        if (signedAreaSum >= 0.0) {
            return List.copyOf(indices);
        }
        final List<Integer> out = new ArrayList<>(indices.size());
        for (int i = 0; i + 2 < indices.size(); i += TRIANGLE_STRIDE) {
            out.add(indices.get(i));
            out.add(indices.get(i + 2));
            out.add(indices.get(i + 1));
        }
        return List.copyOf(out);
    }

    private static boolean isAllowedByUvCoverage(
            final int gx, final int gy, final CropRect searchRect, final boolean[] uvCoverage) {
        if (uvCoverage == null) {
            return true;
        }
        final int lx = gx - searchRect.x();
        final int ly = gy - searchRect.y();
        if (lx < 0 || ly < 0 || lx >= searchRect.width() || ly >= searchRect.height()) {
            return false;
        }
        return uvCoverage[ly * searchRect.width() + lx];
    }

    private static CropRect computeMeshUvBounds(
            final ArtMeshGeometry existing, final Affine2x3 uvToPixel, final int texW, final int texH) {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (final Point2 uv : existing.uvs()) {
            final Point2 p = uvToPixel.map(uv.x(), uv.y());
            if (Double.isFinite(p.x()) && Double.isFinite(p.y())) {
                minX = Math.min(minX, p.x());
                minY = Math.min(minY, p.y());
                maxX = Math.max(maxX, p.x());
                maxY = Math.max(maxY, p.y());
            }
        }
        if (!Double.isFinite(minX) || !Double.isFinite(minY)) {
            return new CropRect(0, 0, texW, texH);
        }
        final int x0 = clampInt((int) Math.floor(minX) - 1, 0, texW - 1);
        final int y0 = clampInt((int) Math.floor(minY) - 1, 0, texH - 1);
        final int x1 = clampInt((int) Math.ceil(maxX) + 1, x0 + 1, texW);
        final int y1 = clampInt((int) Math.ceil(maxY) + 1, y0 + 1, texH);
        return new CropRect(x0, y0, x1 - x0, y1 - y0);
    }

    private static boolean[] rasterizeMeshUvCoverage(
            final ArtMeshGeometry existing, final Affine2x3 uvToPixel, final CropRect searchRect) {
        final int w = searchRect.width();
        final int h = searchRect.height();
        final boolean[] raw = new boolean[w * h];
        final List<Point2> uvs = existing.uvs();
        final List<Integer> indices = existing.triangleIndices();
        final double[] px = new double[uvs.size()];
        final double[] py = new double[uvs.size()];
        for (int i = 0; i < uvs.size(); i++) {
            final Point2 p = uvToPixel.map(uvs.get(i).x(), uvs.get(i).y());
            px[i] = p.x() - searchRect.x();
            py[i] = p.y() - searchRect.y();
        }
        for (int i = 0; i + 2 < indices.size(); i += TRIANGLE_STRIDE) {
            final int a = indices.get(i);
            final int b = indices.get(i + 1);
            final int c = indices.get(i + 2);
            final int x0 = clampInt((int) Math.floor(Math.min(px[a], Math.min(px[b], px[c]))), 0, w - 1);
            final int x1 = clampInt((int) Math.ceil(Math.max(px[a], Math.max(px[b], px[c]))), 0, w - 1);
            final int y0 = clampInt((int) Math.floor(Math.min(py[a], Math.min(py[b], py[c]))), 0, h - 1);
            final int y1 = clampInt((int) Math.ceil(Math.max(py[a], Math.max(py[b], py[c]))), 0, h - 1);
            final double area = edgeCross(px[a], py[a], px[b], py[b], px[c], py[c]);
            if (Math.abs(area) < BARYCENTRIC_DET_EPS) {
                continue;
            }
            for (int y = y0; y <= y1; y++) {
                final double sy = y + HALF_PIXEL;
                final int row = y * w;
                for (int x = x0; x <= x1; x++) {
                    final double sx = x + HALF_PIXEL;
                    final double e0 = edgeCross(px[a], py[a], px[b], py[b], sx, sy);
                    final double e1 = edgeCross(px[b], py[b], px[c], py[c], sx, sy);
                    final double e2 = edgeCross(px[c], py[c], px[a], py[a], sx, sy);
                    if (area > 0.0) {
                        if (e0 >= -BARYCENTRIC_BOUND_EPS
                                && e1 >= -BARYCENTRIC_BOUND_EPS
                                && e2 >= -BARYCENTRIC_BOUND_EPS) {
                            raw[row + x] = true;
                        }
                    } else if (e0 <= BARYCENTRIC_BOUND_EPS
                            && e1 <= BARYCENTRIC_BOUND_EPS
                            && e2 <= BARYCENTRIC_BOUND_EPS) {
                        raw[row + x] = true;
                    }
                }
            }
        }
        return DistanceField.dilate(raw, w, h, ATLAS_TRIANGLE_PAD_PX);
    }

    private static double edgeCross(
            final double ax, final double ay, final double bx, final double by, final double px, final double py) {
        return (bx - ax) * (py - ay) - (by - ay) * (px - ax);
    }

    private static Affine2x3 fromUvToPixel(final int width, final int height, final double[] m) {
        if (m == null || m.length != UV_TO_PIXEL_LENGTH) {
            return new Affine2x3(width, 0.0, 0.0, 0.0, height, 0.0);
        }
        return new Affine2x3(m[0], m[1], m[2], m[3], m[4], m[5]);
    }

    private static int clampInt(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Integer pixel crop rectangle in source raster coordinates.
     *
     * @param x inclusive left x coordinate in source raster pixels
     * @param y inclusive top y coordinate in source raster pixels
     * @param width rectangle width in pixels
     * @param height rectangle height in pixels
     */
    public record CropRect(int x, int y, int width, int height) {
        /**
         * Returns the exclusive right x coordinate.
         *
         * @return {@code x + width}
         */
        public int right() {
            return x + width;
        }

        /**
         * Returns the exclusive bottom y coordinate.
         *
         * @return {@code y + height}
         */
        public int bottom() {
            return y + height;
        }

        /**
         * Returns the width-to-height aspect ratio.
         *
         * @return {@code (double) width / height}
         */
        public double aspectRatio() {
            return (double) width / height;
        }
    }

    /**
     * Isolated cropped ARGB raster, alpha mask, and four-level coordinate chain for one ArtMesh.
     *
     * @param frames four-level coordinate transform chain for the cropped region
     * @param cropArgb row-major ARGB pixels within {@code frames.cropRect()}
     * @param alphaMask row-major boolean opacity mask within {@code frames.cropRect()}
     */
    public record CroppedAlphaContext(CoordinateFrames frames, int[] cropArgb, boolean[] alphaMask) {
        /**
         * Returns the crop width in pixels.
         *
         * @return crop width in pixels
         */
        public int width() {
            return frames.cropRect().width();
        }

        /**
         * Returns the crop height in pixels.
         *
         * @return crop height in pixels
         */
        public int height() {
            return frames.cropRect().height();
        }
    }

    /**
     * Immutable 2D affine matrix in row-major order.
     *
     * @param m00 scale-x matrix element
     * @param m01 shear-x matrix element
     * @param m02 translation-x matrix element
     * @param m10 shear-y matrix element
     * @param m11 scale-y matrix element
     * @param m12 translation-y matrix element
     */
    public record Affine2x3(double m00, double m01, double m02, double m10, double m11, double m12) {

        /**
         * Applies this affine transform to {@code (x, y)}.
         *
         * @param x input x coordinate
         * @param y input y coordinate
         * @return transformed 2D point
         */
        public Point2 map(final double x, final double y) {
            return new Point2((float) (m00 * x + m01 * y + m02), (float) (m10 * x + m11 * y + m12));
        }

        /**
         * Returns the linear 2x2 determinant.
         *
         * @return {@code m00 * m11 - m01 * m10}
         */
        public double determinant() {
            return m00 * m11 - m01 * m10;
        }

        /**
         * Inverts this affine transform, falling back to normalized raster scaling if singular.
         *
         * @param fallbackWidth raster width used to build a fallback reciprocal scale when singular
         * @param fallbackHeight raster height used to build a fallback reciprocal scale when singular
         * @return inverse affine transform, or fallback scaling transform if singular
         */
        public Affine2x3 invertOrFallback(final int fallbackWidth, final int fallbackHeight) {
            final double det = determinant();
            if (!(Math.abs(det) > SINGULAR_DETERMINANT)) {
                return new Affine2x3(1.0 / fallbackWidth, 0.0, 0.0, 0.0, 1.0 / fallbackHeight, 0.0);
            }
            final double i00 = m11 / det;
            final double i01 = -m01 / det;
            final double i10 = -m10 / det;
            final double i11 = m00 / det;
            final double i02 = -(i00 * m02 + i01 * m12);
            final double i12 = -(i10 * m02 + i11 * m12);
            return new Affine2x3(i00, i01, i02, i10, i11, i12);
        }

        /**
         * Composes {@code outer(inner(p))}.
         *
         * @param outer transform applied second
         * @param inner transform applied first
         * @return composed 2D affine transform
         */
        public static Affine2x3 compose(final Affine2x3 outer, final Affine2x3 inner) {
            return new Affine2x3(
                    outer.m00 * inner.m00 + outer.m01 * inner.m10,
                    outer.m00 * inner.m01 + outer.m01 * inner.m11,
                    outer.m00 * inner.m02 + outer.m01 * inner.m12 + outer.m02,
                    outer.m10 * inner.m00 + outer.m11 * inner.m10,
                    outer.m10 * inner.m01 + outer.m11 * inner.m11,
                    outer.m10 * inner.m02 + outer.m11 * inner.m12 + outer.m12);
        }
    }

    /**
     * Maps normalized texture UV to Cubism model coordinates via global affine when exact, or
     * barycentric lookup with continuous nearest-triangle local extrapolation for deformed or
     * multi-island meshes.
     */
    private static final class UvToModelMapper {
        private final List<Point2> uvs;
        private final List<Point2> positions;
        private final List<Integer> indices;
        private final Affine2x3 affine;
        private final boolean globalAffineExact;
        private final int dominantOrientationSign;
        private final double minExtrapolationUvDet;

        private UvToModelMapper(
                final List<Point2> uvs,
                final List<Point2> positions,
                final List<Integer> indices,
                final Affine2x3 affine,
                final boolean globalAffineExact,
                final int dominantOrientationSign,
                final double minExtrapolationUvDet) {
            this.uvs = uvs;
            this.positions = positions;
            this.indices = indices;
            this.affine = affine;
            this.globalAffineExact = globalAffineExact;
            this.dominantOrientationSign = dominantOrientationSign;
            this.minExtrapolationUvDet = minExtrapolationUvDet;
        }

        static UvToModelMapper of(final ArtMeshGeometry existing) {
            final List<Point2> uvs = existing.uvs();
            final List<Point2> positions = existing.positions();
            final List<Integer> indices = existing.triangleIndices();
            final Affine2x3 affine = fitLeastSquares(uvs, positions);
            final boolean exact = isGlobalAffineExact(uvs, positions, affine);

            double weightedSign = 0.0;
            final List<Double> uvAreas = new ArrayList<>(indices.size() / TRIANGLE_STRIDE);
            for (int t = 0; t + 2 < indices.size(); t += TRIANGLE_STRIDE) {
                final Point2 ua = uvs.get(indices.get(t));
                final Point2 ub = uvs.get(indices.get(t + 1));
                final Point2 uc = uvs.get(indices.get(t + 2));
                final double uvDet = (ub.y() - uc.y()) * (ua.x() - uc.x()) + (uc.x() - ub.x()) * (ua.y() - uc.y());
                final double absUv = Math.abs(uvDet);
                if (absUv < BARYCENTRIC_DET_EPS) {
                    continue;
                }
                uvAreas.add(absUv);
                final Point2 pa = positions.get(indices.get(t));
                final Point2 pb = positions.get(indices.get(t + 1));
                final Point2 pc = positions.get(indices.get(t + 2));
                final double posDet = (pb.y() - pc.y()) * (pa.x() - pc.x()) + (pc.x() - pb.x()) * (pa.y() - pc.y());
                if (Math.abs(posDet) >= BARYCENTRIC_DET_EPS) {
                    weightedSign += (uvDet * posDet >= 0.0 ? 1.0 : -1.0) * absUv;
                }
            }
            final int dominantSign = weightedSign == 0.0 ? 0 : (weightedSign > 0.0 ? 1 : -1);
            double minExtrapDet = BARYCENTRIC_DET_EPS;
            if (!uvAreas.isEmpty()) {
                uvAreas.sort(Double::compareTo);
                final double medianArea = uvAreas.get(uvAreas.size() / 2);
                minExtrapDet = Math.max(BARYCENTRIC_DET_EPS, medianArea * MIN_EXTRAPOLATION_AREA_RATIO);
            }
            return new UvToModelMapper(uvs, positions, indices, affine, exact, dominantSign, minExtrapDet);
        }

        Affine2x3 affine() {
            return affine;
        }

        Point2 map(final double u, final double v) {
            if (globalAffineExact) {
                return affine.map(u, v);
            }
            final Point2 insidePreferred = mapInsideTriangle(u, v, true);
            if (insidePreferred != null) {
                return insidePreferred;
            }
            final Point2 insideAny = mapInsideTriangle(u, v, false);
            if (insideAny != null) {
                return insideAny;
            }
            final Point2 extrapolated = extrapolateFromNearestTriangle(u, v, true);
            if (extrapolated != null) {
                return extrapolated;
            }
            final Point2 fallbackExtrap = extrapolateFromNearestTriangle(u, v, false);
            if (fallbackExtrap != null) {
                return fallbackExtrap;
            }
            return affine.map(u, v);
        }

        private Point2 mapInsideTriangle(final double u, final double v, final boolean requireDominantSign) {
            for (int t = 0; t + 2 < indices.size(); t += TRIANGLE_STRIDE) {
                final Point2 a = uvs.get(indices.get(t));
                final Point2 b = uvs.get(indices.get(t + 1));
                final Point2 c = uvs.get(indices.get(t + 2));
                if (u < Math.min(a.x(), Math.min(b.x(), c.x())) - BARYCENTRIC_BOUND_EPS
                        || u > Math.max(a.x(), Math.max(b.x(), c.x())) + BARYCENTRIC_BOUND_EPS
                        || v < Math.min(a.y(), Math.min(b.y(), c.y())) - BARYCENTRIC_BOUND_EPS
                        || v > Math.max(a.y(), Math.max(b.y(), c.y())) + BARYCENTRIC_BOUND_EPS) {
                    continue;
                }
                final double det = (b.y() - c.y()) * (a.x() - c.x()) + (c.x() - b.x()) * (a.y() - c.y());
                if (Math.abs(det) < BARYCENTRIC_DET_EPS) {
                    continue;
                }
                final Point2 pa = positions.get(indices.get(t));
                final Point2 pb = positions.get(indices.get(t + 1));
                final Point2 pc = positions.get(indices.get(t + 2));
                if (requireDominantSign && dominantOrientationSign != 0 && !matchesOrientation(det, pa, pb, pc)) {
                    continue;
                }
                final double w0 = ((b.y() - c.y()) * (u - c.x()) + (c.x() - b.x()) * (v - c.y())) / det;
                final double w1 = ((c.y() - a.y()) * (u - c.x()) + (a.x() - c.x()) * (v - c.y())) / det;
                final double w2 = 1.0 - w0 - w1;
                if (w0 >= BARYCENTRIC_INSIDE_EPS && w1 >= BARYCENTRIC_INSIDE_EPS && w2 >= BARYCENTRIC_INSIDE_EPS) {
                    return new Point2((float) (w0 * pa.x() + w1 * pb.x() + w2 * pc.x()), (float)
                            (w0 * pa.y() + w1 * pb.y() + w2 * pc.y()));
                }
            }
            return null;
        }

        private Point2 extrapolateFromNearestTriangle(
                final double u, final double v, final boolean requireWellConditioned) {
            double bestDistSq = Double.POSITIVE_INFINITY;
            int bestTri = -1;
            double bestDet = 0.0;
            final double minDet = requireWellConditioned ? minExtrapolationUvDet : BARYCENTRIC_DET_EPS;
            for (int t = 0; t + 2 < indices.size(); t += TRIANGLE_STRIDE) {
                final Point2 a = uvs.get(indices.get(t));
                final Point2 b = uvs.get(indices.get(t + 1));
                final Point2 c = uvs.get(indices.get(t + 2));
                final double det = (b.y() - c.y()) * (a.x() - c.x()) + (c.x() - b.x()) * (a.y() - c.y());
                if (Math.abs(det) < minDet) {
                    continue;
                }
                if (requireWellConditioned && dominantOrientationSign != 0) {
                    final Point2 pa = positions.get(indices.get(t));
                    final Point2 pb = positions.get(indices.get(t + 1));
                    final Point2 pc = positions.get(indices.get(t + 2));
                    if (!matchesOrientation(det, pa, pb, pc)) {
                        continue;
                    }
                }
                final double distSq = pointToTrianglePerimeterDistSq(u, v, a, b, c);
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    bestTri = t;
                    bestDet = det;
                }
            }
            if (bestTri < 0) {
                return null;
            }
            final Point2 a = uvs.get(indices.get(bestTri));
            final Point2 b = uvs.get(indices.get(bestTri + 1));
            final Point2 c = uvs.get(indices.get(bestTri + 2));
            final double w0 = ((b.y() - c.y()) * (u - c.x()) + (c.x() - b.x()) * (v - c.y())) / bestDet;
            final double w1 = ((c.y() - a.y()) * (u - c.x()) + (a.x() - c.x()) * (v - c.y())) / bestDet;
            final double w2 = 1.0 - w0 - w1;
            final double maxWeight = Math.max(Math.abs(w0), Math.max(Math.abs(w1), Math.abs(w2)));
            if (!Double.isFinite(maxWeight) || maxWeight > MAX_EXTRAPOLATION_WEIGHT) {
                return null;
            }
            final Point2 pa = positions.get(indices.get(bestTri));
            final Point2 pb = positions.get(indices.get(bestTri + 1));
            final Point2 pc = positions.get(indices.get(bestTri + 2));
            return new Point2((float) (w0 * pa.x() + w1 * pb.x() + w2 * pc.x()), (float)
                    (w0 * pa.y() + w1 * pb.y() + w2 * pc.y()));
        }

        private boolean matchesOrientation(final double uvDet, final Point2 pa, final Point2 pb, final Point2 pc) {
            final double posDet = (pb.y() - pc.y()) * (pa.x() - pc.x()) + (pc.x() - pb.x()) * (pa.y() - pc.y());
            final int sign = uvDet * posDet >= 0.0 ? 1 : -1;
            return sign == dominantOrientationSign;
        }

        private static double pointToTrianglePerimeterDistSq(
                final double px, final double py, final Point2 a, final Point2 b, final Point2 c) {
            final double d0 = pointToSegmentDistSq(px, py, a.x(), a.y(), b.x(), b.y());
            final double d1 = pointToSegmentDistSq(px, py, b.x(), b.y(), c.x(), c.y());
            final double d2 = pointToSegmentDistSq(px, py, c.x(), c.y(), a.x(), a.y());
            return Math.min(d0, Math.min(d1, d2));
        }

        private static double pointToSegmentDistSq(
                final double px, final double py, final double ax, final double ay, final double bx, final double by) {
            final double dx = bx - ax;
            final double dy = by - ay;
            final double lenSq = dx * dx + dy * dy;
            final double t = lenSq > BARYCENTRIC_DET_EPS
                    ? Math.max(0.0, Math.min(1.0, ((px - ax) * dx + (py - ay) * dy) / lenSq))
                    : 0.0;
            final double cx = ax + t * dx;
            final double cy = ay + t * dy;
            final double ex = px - cx;
            final double ey = py - cy;
            return ex * ex + ey * ey;
        }

        private static boolean isGlobalAffineExact(
                final List<Point2> uvs, final List<Point2> positions, final Affine2x3 affine) {
            if (uvs.size() < MIN_AFFINE_POINTS
                    || uvs.size() != positions.size()
                    || Math.abs(affine.determinant()) <= SINGULAR_DETERMINANT) {
                return false;
            }
            double minX = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            double maxResidual = 0.0;
            for (int i = 0; i < uvs.size(); i++) {
                final Point2 p = positions.get(i);
                minX = Math.min(minX, p.x());
                maxX = Math.max(maxX, p.x());
                minY = Math.min(minY, p.y());
                maxY = Math.max(maxY, p.y());
                final Point2 predicted = affine.map(uvs.get(i).x(), uvs.get(i).y());
                final double err = Math.hypot(predicted.x() - p.x(), predicted.y() - p.y());
                if (!Double.isFinite(err)) {
                    return false;
                }
                maxResidual = Math.max(maxResidual, err);
            }
            final double diag = Math.hypot(maxX - minX, maxY - minY);
            return diag > BOUNDS_SPAN_EPS && maxResidual <= diag * AFFINE_EXACT_TOLERANCE;
        }

        private static Affine2x3 fitLeastSquares(final List<Point2> uv, final List<Point2> pos) {
            if (uv.size() < MIN_AFFINE_POINTS || uv.size() != pos.size()) {
                return boundsFallback(uv, pos);
            }
            double su = 0.0;
            double sv = 0.0;
            double suu = 0.0;
            double suv = 0.0;
            double svv = 0.0;
            double sx = 0.0;
            double sy = 0.0;
            double sux = 0.0;
            double svx = 0.0;
            double suy = 0.0;
            double svy = 0.0;
            for (int i = 0; i < uv.size(); i++) {
                final double u = uv.get(i).x();
                final double v = uv.get(i).y();
                final double x = pos.get(i).x();
                final double y = pos.get(i).y();
                su += u;
                sv += v;
                suu += u * u;
                suv += u * v;
                svv += v * v;
                sx += x;
                sy += y;
                sux += u * x;
                svx += v * x;
                suy += u * y;
                svy += v * y;
            }
            final double n = uv.size();
            final double[] xRow = solve3x3(new double[][] {
                {suu, suv, su, sux},
                {suv, svv, sv, svx},
                {su, sv, n, sx}
            });
            final double[] yRow = solve3x3(new double[][] {
                {suu, suv, su, suy},
                {suv, svv, sv, svy},
                {su, sv, n, sy}
            });
            if (xRow == null || yRow == null) {
                return boundsFallback(uv, pos);
            }
            return new Affine2x3(xRow[0], xRow[1], xRow[2], yRow[0], yRow[1], yRow[2]);
        }

        private static Affine2x3 boundsFallback(final List<Point2> uv, final List<Point2> pos) {
            if (uv.isEmpty()) {
                return new Affine2x3(1.0, 0.0, 0.0, 0.0, 1.0, 0.0);
            }
            double minU = Double.POSITIVE_INFINITY;
            double maxU = Double.NEGATIVE_INFINITY;
            double minV = Double.POSITIVE_INFINITY;
            double maxV = Double.NEGATIVE_INFINITY;
            double minX = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < uv.size(); i++) {
                minU = Math.min(minU, uv.get(i).x());
                maxU = Math.max(maxU, uv.get(i).x());
                minV = Math.min(minV, uv.get(i).y());
                maxV = Math.max(maxV, uv.get(i).y());
                minX = Math.min(minX, pos.get(i).x());
                maxX = Math.max(maxX, pos.get(i).x());
                minY = Math.min(minY, pos.get(i).y());
                maxY = Math.max(maxY, pos.get(i).y());
            }
            final double spanU = maxU - minU;
            final double spanV = maxV - minV;
            final double a = spanU > BOUNDS_SPAN_EPS ? (maxX - minX) / spanU : 0.0;
            final double d = spanV > BOUNDS_SPAN_EPS ? (maxY - minY) / spanV : 0.0;
            return new Affine2x3(a, 0.0, minX - a * minU, 0.0, d, minY - d * minV);
        }

        private static double[] solve3x3(final double[][] m) {
            for (int col = 0; col < MATRIX_DIM; col++) {
                int pivot = col;
                for (int row = col + 1; row < MATRIX_DIM; row++) {
                    if (Math.abs(m[row][col]) > Math.abs(m[pivot][col])) {
                        pivot = row;
                    }
                }
                if (Math.abs(m[pivot][col]) < AFFINE_PIVOT_EPS) {
                    return null;
                }
                final double[] swapped = m[pivot];
                m[pivot] = m[col];
                m[col] = swapped;
                for (int row = col + 1; row < MATRIX_DIM; row++) {
                    final double factor = m[row][col] / m[col][col];
                    for (int k = col; k < AUGMENTED_COLS; k++) {
                        m[row][k] -= factor * m[col][k];
                    }
                }
            }
            final double[] solution = new double[MATRIX_DIM];
            for (int row = MATRIX_DIM - 1; row >= 0; row--) {
                double sum = m[row][MATRIX_DIM];
                for (int k = row + 1; k < MATRIX_DIM; k++) {
                    sum -= m[row][k] * solution[k];
                }
                solution[row] = sum / m[row][row];
            }
            return solution;
        }
    }
}
