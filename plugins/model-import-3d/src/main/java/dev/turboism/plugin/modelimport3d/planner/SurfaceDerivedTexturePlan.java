package dev.turboism.plugin.modelimport3d.planner;

import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Objects;
import javax.imageio.ImageIO;

/** Pure per-chart material remapping from original image coordinates. Original
 * face/corner UVs are sampled before derived-slot welding can erase a UV seam. */
public final class SurfaceDerivedTexturePlan {
    private SurfaceDerivedTexturePlan() {}

    /** Texture for 3D model import. */
    public record Texture(byte[] png, int coveredPixels) {
        /**
         * Creates a new {@code Texture} instance.
         *
         * @param png the png
         * @param coveredPixels the covered pixels
         */
        public Texture {
            png = png.clone();
        }

        /**
         * Returns a defensive copy of the encoded PNG bytes.
         *
         * @return the PNG image bytes
         */
        @Override
        public byte[] png() {
            return png.clone();
        }

        /**
         * Returns or handles new grant.
         *
         * @param name the name
         * @return the new grant result
         */
        public AuthorizedImageContent newGrant(String name) {
            return AuthorizedImageContent.ofDimensions(
                    png, name, SurfaceDerivedPlanePlan.IMAGE_SIZE, SurfaceDerivedPlanePlan.IMAGE_SIZE);
        }
    }

    /**
     * Returns or handles bake.
     *
     * @param plane the plane
     * @param originalImage the original image
     * @param source the source
     * @return the bake result
     * @throws IOException if encoding the baked PNG fails
     */
    public static Texture bake(SurfaceDerivedPlanePlan.Plan plane, ArtMeshGeometry originalImage, BufferedImage source)
            throws IOException {
        Objects.requireNonNull(plane);
        Objects.requireNonNull(originalImage);
        Objects.requireNonNull(source);
        int width = source.getWidth(), height = source.getHeight();
        if ((long) width * height > AuthorizedImageContent.MAX_RGBA_BYTES / 4L)
            throw new IllegalArgumentException("original source image exceeds the decoded material budget");
        int[] sourceArgb = source.getRGB(0, 0, width, height, null, 0, width);
        return bake(plane, originalImage, sourceArgb, width, height);
    }

    /**
     * Returns or handles bake.
     *
     * @param plane the plane
     * @param originalImage the original image
     * @param sourceArgb the source argb
     * @param sourceWidth the source width
     * @param sourceHeight the source height
     * @return the bake result
     * @throws IOException if encoding the baked PNG fails
     */
    public static Texture bake(
            SurfaceDerivedPlanePlan.Plan plane,
            ArtMeshGeometry originalImage,
            int[] sourceArgb,
            int sourceWidth,
            int sourceHeight)
            throws IOException {
        Objects.requireNonNull(plane);
        Objects.requireNonNull(originalImage);
        Objects.requireNonNull(sourceArgb);
        if (sourceWidth <= 0
                || sourceHeight <= 0
                || (long) sourceWidth * sourceHeight > AuthorizedImageContent.MAX_RGBA_BYTES / 4L
                || sourceArgb.length < (long) sourceWidth * sourceHeight)
            throw new IllegalArgumentException("original source image exceeds the decoded material budget");
        var original = plane.original();
        if (!original.indices().equals(originalImage.triangleIndices())
                || originalImage.positions().size()
                        != original.sourcePositions().size())
            throw new IllegalArgumentException("complete original image corner provenance required");
        int size = SurfaceDerivedPlanePlan.IMAGE_SIZE;
        double[] pixels = new double[size * size * 4];
        boolean[] covered = new boolean[size * size];
        var geometry = plane.geometry();
        int coveredCount = 0;
        int maxSrcX = sourceWidth - 1, maxSrcY = sourceHeight - 1;
        for (int corner = 0; corner < original.indices().size(); corner += 3) {
            var a = geometry.positions().get(geometry.triangleIndices().get(corner));
            var b = geometry.positions().get(geometry.triangleIndices().get(corner + 1));
            var c = geometry.positions().get(geometry.triangleIndices().get(corner + 2));
            var ua = originalImage.positions().get(original.indices().get(corner));
            var ub = originalImage.positions().get(original.indices().get(corner + 1));
            var uc = originalImage.positions().get(original.indices().get(corner + 2));
            double dx = b.x() - a.x(), dy = b.y() - a.y(), ex = c.x() - a.x(), ey = c.y() - a.y();
            double determinant = dx * ey - ex * dy;
            if (determinant == 0)
                throw new IllegalArgumentException("derived texture plane has a zero-area original face");
            int minX = (int) Math.floor(Math.min(a.x(), Math.min(b.x(), c.x())));
            int minY = (int) Math.floor(Math.min(a.y(), Math.min(b.y(), c.y())));
            int maxX = (int) Math.ceil(Math.max(a.x(), Math.max(b.x(), c.x())));
            int maxY = (int) Math.ceil(Math.max(a.y(), Math.max(b.y(), c.y())));
            for (int y = minY; y < maxY; y++)
                for (int x = minX; x < maxX; x++) {
                    double px = x + .5 - a.x(), py = y + .5 - a.y();
                    double v = (px * ey - ex * py) / determinant, w = (dx * py - px * dy) / determinant, u = 1 - v - w;
                    if (u < -1e-12 || v < -1e-12 || w < -1e-12) continue;
                    // Coordinates address source texel centers, matching the native bilinear
                    // image sampler; clamping preserves the original material tile boundary.
                    double sx = u * ua.x() + v * ub.x() + w * uc.x(), sy = u * ua.y() + v * ub.y() + w * uc.y();
                    double fx = sx - .5, fy = sy - .5;
                    int ix = (int) Math.floor(fx), iy = (int) Math.floor(fy);
                    double fracX = fx - ix, fracY = fy - iy;
                    double oneMinusX = 1 - fracX, oneMinusY = 1 - fracY;
                    int x0 = Math.max(0, Math.min(maxSrcX, ix));
                    int x1 = Math.max(0, Math.min(maxSrcX, ix + 1));
                    int y0 = Math.max(0, Math.min(maxSrcY, iy));
                    int y1 = Math.max(0, Math.min(maxSrcY, iy + 1));
                    int row0 = y0 * sourceWidth, row1 = y1 * sourceWidth;
                    int c00 = sourceArgb[row0 + x0];
                    int c10 = sourceArgb[row0 + x1];
                    int c01 = sourceArgb[row1 + x0];
                    int c11 = sourceArgb[row1 + x1];
                    int pixel = y * size + x, offset = pixel * 4;
                    boolean alreadyCovered = covered[pixel];
                    for (int channel = 0; channel < 4; channel++) {
                        int shift = 24 - channel * 8;
                        double v00 = (c00 >>> shift) & 255;
                        double v10 = (c10 >>> shift) & 255;
                        double v01 = (c01 >>> shift) & 255;
                        double v11 = (c11 >>> shift) & 255;
                        double value =
                                (v00 * oneMinusX + v10 * fracX) * oneMinusY + (v01 * oneMinusX + v11 * fracX) * fracY;
                        // Unused source-atlas padding may be transparent. Only the
                        // original material sampled by a face must be opaque.
                        if (channel == 0 && value < 255 - 1e-6)
                            throw new IllegalArgumentException("derived opaque chart material required");
                        if (alreadyCovered && Math.abs(pixels[offset + channel] - value) > 1e-6)
                            throw new IllegalArgumentException(
                                    "overlapping derived faces disagree on original material mapping");
                        pixels[offset + channel] = value;
                    }
                    if (!alreadyCovered) coveredCount++;
                    covered[pixel] = true;
                }
        }
        int contentSize = SurfaceDerivedPlanePlan.CONTENT_SIZE;
        int border = SurfaceDerivedPlanePlan.GUTTER, end = contentSize - border;
        // Quad-chart admission requires complete rectangular coverage. Every
        // uncovered interior pixel is an error, never a hidden acceptance mask.
        for (int y = border; y < end; y++)
            for (int x = border; x < end; x++)
                if (!covered[y * size + x])
                    throw new IllegalArgumentException("derived chart rectangle has missing material coverage");
        int[] outArgb = new int[contentSize * contentSize];
        for (int y = 0; y < contentSize; y++) {
            int cy = Math.max(border, Math.min(end - 1, y));
            int dstRow = y * contentSize;
            int cyRow = cy * size;
            for (int x = 0; x < contentSize; x++) {
                int cx = Math.max(border, Math.min(end - 1, x));
                int offset = (cyRow + cx) * 4, argb = 0;
                for (int channel = 0; channel < 4; channel++)
                    argb |= ((int) Math.rint(pixels[offset + channel])) << (24 - channel * 8);
                outArgb[dstRow + x] = argb;
            }
        }
        var output = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        try {
            output.setRGB(0, 0, contentSize, contentSize, outArgb, 0, contentSize);
            var encoded = new ByteArrayOutputStream();
            if (!ImageIO.write(output, "PNG", encoded)) throw new IOException("derived PNG encoder unavailable");
            return new Texture(encoded.toByteArray(), coveredCount);
        } finally {
            output.flush();
        }
    }
}
