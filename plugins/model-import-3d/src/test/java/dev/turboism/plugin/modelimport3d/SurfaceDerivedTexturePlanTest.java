package dev.turboism.plugin.modelimport3d;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.modelimport3d.model.SurfaceProjection;
import dev.turboism.plugin.modelimport3d.planner.SurfaceDerivedPlanePlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceDerivedTexturePlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceWarpChartPlan;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Point2;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class SurfaceDerivedTexturePlanTest {
    @Test
    void unusedTransparentSourcePaddingDoesNotRejectAnOpaqueChart() throws Exception {
        var mesh = mesh(false);
        var image = source();
        image.setRGB(0, 0, 0);
        var coordinates = java.util.Collections.nCopies(4, new Point2(1.5f, 1.5f));
        var texture = SurfaceDerivedTexturePlan.bake(
                SurfaceDerivedPlanePlan.compile(mesh), coordinates(mesh, coordinates), image);
        var decoded = ImageIO.read(new ByteArrayInputStream(texture.png()));
        assertEquals(0xff0000ff, decoded.getRGB(4, 4));
        assertEquals(0, decoded.getRGB(575, 575));
    }

    private static SurfaceWarpChartPlan.Mesh mesh(boolean duplicate) {
        var local = new ArrayList<>(List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)));
        if (duplicate) local.addAll(List.copyOf(local));
        var xyz = local.stream()
                .map(p -> new SurfaceProjection.Vertex(p.x(), p.y(), 0))
                .toList();
        var slots = java.util.stream.IntStream.range(0, local.size())
                .mapToObj(i -> new SurfaceWarpChartPlan.Slot(0, i, 0))
                .toList();
        var faces = duplicate ? List.of(0, 1, 2, 0, 2, 3, 4, 5, 6, 4, 6, 7) : List.of(0, 1, 2, 0, 2, 3);
        var triangles = java.util.stream.IntStream.range(0, faces.size() / 3)
                .mapToObj(i -> new SurfaceWarpChartPlan.Triangle(0, i))
                .toList();
        return new SurfaceWarpChartPlan.Mesh(xyz, local, local, slots, faces, triangles);
    }

    private static BufferedImage source() {
        var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 2; y++) {
            image.setRGB(0, y, 0xffff0000);
            image.setRGB(1, y, 0xff0000ff);
        }
        return image;
    }

    private static ArtMeshGeometry coordinates(SurfaceWarpChartPlan.Mesh mesh, List<Point2> positions) {
        return new ArtMeshGeometry(
                positions,
                positions.stream().map(p -> new Point2(p.x() / 2, p.y() / 2)).toList(),
                mesh.indices());
    }

    @Test
    void originalZeroAreaUvFacesAreSampledAndAllGutterTexelsRetained() throws Exception {
        var mesh = mesh(false);
        var plane = SurfaceDerivedPlanePlan.compile(mesh);
        var positions = java.util.Collections.nCopies(4, new Point2(.5f, .5f));
        var result = SurfaceDerivedTexturePlan.bake(plane, coordinates(mesh, positions), source());
        assertEquals(512 * 512, result.coveredPixels());
        var image = ImageIO.read(new ByteArrayInputStream(result.png()));
        assertEquals(576, image.getWidth());
        assertEquals(576, image.getHeight());
        for (int y = 0; y < 576; y++)
            for (int x = 0; x < 576; x++) if (x >= 520 || y >= 520) assertEquals(0, image.getRGB(x, y));
        for (int y = 0; y < 520; y++) for (int x = 0; x < 520; x++) assertEquals(0xffff0000, image.getRGB(x, y));
        var bytes = result.png();
        bytes[0] = 0;
        assertNotEquals(0, result.png()[0]);
        assertEquals(576, result.newGrant("source UV mapping").width());
        assertEquals(6, plane.geometry().triangleIndices().size());
    }

    @Test
    void overlappingFacesWithDistinctOriginalMaterialUvsAreRejected() {
        var mesh = mesh(true);
        var plane = SurfaceDerivedPlanePlan.compile(mesh);
        var positions = new ArrayList<>(java.util.Collections.nCopies(4, new Point2(.5f, .5f)));
        positions.addAll(java.util.Collections.nCopies(4, new Point2(1.5f, .5f)));
        assertThrows(
                IllegalArgumentException.class,
                () -> SurfaceDerivedTexturePlan.bake(plane, coordinates(mesh, positions), source()));
        assertEquals(12, plane.geometry().triangleIndices().size());
    }

    @Test
    void rejectsMissingOriginalFacesAndTransparentUnsupportedMaterial() {
        var mesh = mesh(false);
        var plane = SurfaceDerivedPlanePlan.compile(mesh);
        var image = source();
        image.setRGB(0, 0, 0);
        assertThrows(
                IllegalArgumentException.class,
                () -> SurfaceDerivedTexturePlan.bake(plane, coordinates(mesh, mesh.warpLocal()), image));
        var truncated = new ArtMeshGeometry(mesh.warpLocal(), mesh.sourceUvs(), List.of(0, 1, 2));
        assertThrows(IllegalArgumentException.class, () -> SurfaceDerivedTexturePlan.bake(plane, truncated, source()));
    }

    @Test
    void packedArgbBakeMatchesReferencePerChannelBilinearSamplingPixelForPixel() throws Exception {
        var mesh = mesh(false);
        var plane = SurfaceDerivedPlanePlan.compile(mesh);
        int w = 64, h = 48;
        var srcImage = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        int[] srcArgb = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int r = (x * 255) / (w - 1);
                int g = (y * 255) / (h - 1);
                int b = ((x * 7 + y * 13) ^ (x * y)) & 255;
                int argb = 0xff000000 | (r << 16) | (g << 8) | b;
                srcArgb[y * w + x] = argb;
                srcImage.setRGB(x, y, argb);
            }
        }
        // Non-integer fractional UVs exercising bilinear interpolation and edge clamping
        var positions = List.of(
                new Point2(0.125f, 0.375f),
                new Point2(63.625f, 1.25f),
                new Point2(62.875f, 47.75f),
                new Point2(0.75f, 46.625f));
        var originalImage = new ArtMeshGeometry(
                positions,
                positions.stream().map(p -> new Point2(p.x() / w, p.y() / h)).toList(),
                mesh.indices());

        int[] expected = referenceBake(plane, originalImage, srcImage);
        var fromBufferedImage = SurfaceDerivedTexturePlan.bake(plane, originalImage, srcImage);
        var fromPackedArray = SurfaceDerivedTexturePlan.bake(plane, originalImage, srcArgb, w, h);
        srcImage.flush();

        assertEquals(fromBufferedImage.coveredPixels(), fromPackedArray.coveredPixels());
        assertArrayEquals(expected, decodeArgb(fromBufferedImage.png()));
        assertArrayEquals(expected, decodeArgb(fromPackedArray.png()));
    }

    private static int[] decodeArgb(byte[] png) throws Exception {
        var img = ImageIO.read(new ByteArrayInputStream(png));
        try {
            return img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
        } finally {
            img.flush();
        }
    }

    private static int[] referenceBake(
            SurfaceDerivedPlanePlan.Plan plane, ArtMeshGeometry originalImage, BufferedImage source) {
        int size = SurfaceDerivedPlanePlan.IMAGE_SIZE;
        double[] pixels = new double[size * size * 4];
        var original = plane.original();
        var geometry = plane.geometry();
        for (int corner = 0; corner < original.indices().size(); corner += 3) {
            var a = geometry.positions().get(geometry.triangleIndices().get(corner));
            var b = geometry.positions().get(geometry.triangleIndices().get(corner + 1));
            var c = geometry.positions().get(geometry.triangleIndices().get(corner + 2));
            var ua = originalImage.positions().get(original.indices().get(corner));
            var ub = originalImage.positions().get(original.indices().get(corner + 1));
            var uc = originalImage.positions().get(original.indices().get(corner + 2));
            double dx = b.x() - a.x(), dy = b.y() - a.y(), ex = c.x() - a.x(), ey = c.y() - a.y();
            double det = dx * ey - ex * dy;
            int minX = (int) Math.floor(Math.min(a.x(), Math.min(b.x(), c.x())));
            int minY = (int) Math.floor(Math.min(a.y(), Math.min(b.y(), c.y())));
            int maxX = (int) Math.ceil(Math.max(a.x(), Math.max(b.x(), c.x())));
            int maxY = (int) Math.ceil(Math.max(a.y(), Math.max(b.y(), c.y())));
            for (int y = minY; y < maxY; y++)
                for (int x = minX; x < maxX; x++) {
                    double px = x + .5 - a.x(), py = y + .5 - a.y();
                    double v = (px * ey - ex * py) / det, w = (dx * py - px * dy) / det, u = 1 - v - w;
                    if (u < -1e-12 || v < -1e-12 || w < -1e-12) continue;
                    double sx = u * ua.x() + v * ub.x() + w * uc.x(), sy = u * ua.y() + v * ub.y() + w * uc.y();
                    int offset = (y * size + x) * 4;
                    for (int ch = 0; ch < 4; ch++) pixels[offset + ch] = referenceSample(source, sx, sy, ch);
                }
        }
        int[] out = new int[size * size];
        int border = SurfaceDerivedPlanePlan.GUTTER, end = SurfaceDerivedPlanePlan.CONTENT_SIZE - border;
        for (int y = 0; y < SurfaceDerivedPlanePlan.CONTENT_SIZE; y++)
            for (int x = 0; x < SurfaceDerivedPlanePlan.CONTENT_SIZE; x++) {
                int cx = Math.max(border, Math.min(end - 1, x)), cy = Math.max(border, Math.min(end - 1, y));
                int offset = (cy * size + cx) * 4, argb = 0;
                for (int ch = 0; ch < 4; ch++) argb |= ((int) Math.rint(pixels[offset + ch])) << (24 - ch * 8);
                out[y * size + x] = argb;
            }
        return out;
    }

    private static double referenceSample(BufferedImage image, double x, double y, int channel) {
        x -= .5;
        y -= .5;
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        double dx = x - ix, dy = y - iy;
        int shift = 24 - channel * 8;
        double c00 = (image.getRGB(clamp(ix, image.getWidth()), clamp(iy, image.getHeight())) >>> shift) & 255;
        double c10 = (image.getRGB(clamp(ix + 1, image.getWidth()), clamp(iy, image.getHeight())) >>> shift) & 255;
        double c01 = (image.getRGB(clamp(ix, image.getWidth()), clamp(iy + 1, image.getHeight())) >>> shift) & 255;
        double c11 = (image.getRGB(clamp(ix + 1, image.getWidth()), clamp(iy + 1, image.getHeight())) >>> shift) & 255;
        return (c00 * (1 - dx) + c10 * dx) * (1 - dy) + (c01 * (1 - dx) + c11 * dx) * dy;
    }

    private static int clamp(int value, int bound) {
        return Math.max(0, Math.min(bound - 1, value));
    }
}
