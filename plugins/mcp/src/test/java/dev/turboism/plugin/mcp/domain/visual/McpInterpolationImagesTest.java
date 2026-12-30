package dev.turboism.plugin.mcp.domain.visual;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.DataBufferInt;
import java.awt.image.Raster;
import java.awt.image.SinglePixelPackedSampleModel;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class McpInterpolationImagesTest {

    @Test
    void directArgbPixelsOnlyAcceptsContiguousZeroOffsetArgbImages() {
        var argb = new BufferedImage(8, 6, BufferedImage.TYPE_INT_ARGB);
        assertSame(
                ((DataBufferInt) argb.getRaster().getDataBuffer()).getData(),
                McpInterpolationImages.directArgbPixels(argb));

        assertNull(McpInterpolationImages.directArgbPixels(new BufferedImage(8, 6, BufferedImage.TYPE_4BYTE_ABGR)));
        assertNull(McpInterpolationImages.directArgbPixels(new BufferedImage(8, 6, BufferedImage.TYPE_INT_RGB)));
        assertNull(McpInterpolationImages.directArgbPixels(argb.getSubimage(1, 2, 4, 3)));
        assertNull(McpInterpolationImages.directArgbPixels(argb.getSubimage(0, 2, 8, 3)));
        assertNull(McpInterpolationImages.directArgbPixels(argb.getSubimage(0, 0, 4, 6)));

        int[] backing = new int[8 * 6 + 5];
        var offsetBuffer = new DataBufferInt(backing, 8 * 6, 5);
        var sampleModel = new SinglePixelPackedSampleModel(
                offsetBuffer.getDataType(), 8, 6, 8, new int[] {0x00FF0000, 0x0000FF00, 0x000000FF, 0xFF000000});
        WritableRaster offsetRaster = Raster.createWritableRaster(sampleModel, offsetBuffer, new Point(0, 0));
        var offsetImage = new BufferedImage(ColorModel.getRGBdefault(), offsetRaster, false, null);
        assertNull(McpInterpolationImages.directArgbPixels(offsetImage));
    }

    @Test
    void differenceMatchesPerPixelReferenceAcrossArgbFallbackFormatsAndSubimages() {
        int width = 6, height = 5;
        int[] basePixels = new int[width * height];
        int[] nextPixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int idx = y * width + x;
                int rgb = 0xFF000000 | ((x * 37) << 16) | ((y * 41) << 8) | ((x + y) * 19);
                basePixels[idx] = rgb;
                nextPixels[idx] = rgb;
            }
        }
        // Hidden transparent RGB differences must not count as visible differences.
        basePixels[0] = 0x00FF0000;
        nextPixels[0] = 0x000000FF;
        // Distinct visible changes at (1, 1), (4, 2), and (2, 4).
        nextPixels[1 * width + 1] = 0xFFFF0000;
        nextPixels[2 * width + 4] = 0x80204060;
        nextPixels[4 * width + 2] = 0xFF00FF00;

        var argbA = imageOf(width, height, BufferedImage.TYPE_INT_ARGB, basePixels);
        var argbB = imageOf(width, height, BufferedImage.TYPE_INT_ARGB, nextPixels);
        var abgrA = imageOf(width, height, BufferedImage.TYPE_4BYTE_ABGR, basePixels);
        var abgrB = imageOf(width, height, BufferedImage.TYPE_4BYTE_ABGR, nextPixels);

        var crop = new McpRenderGeometry.Crop(1, 1, 4, 3);
        assertDifferenceMatchesReference(argbA, argbB, null);
        assertDifferenceMatchesReference(argbA, argbB, crop);
        assertDifferenceMatchesReference(abgrA, abgrB, null);
        assertDifferenceMatchesReference(abgrA, abgrB, crop);

        // TYPE_INT_RGB strips alpha to 0xFF, so test with opaque pixels.
        int[] opaqueA = basePixels.clone();
        int[] opaqueB = nextPixels.clone();
        for (int i = 0; i < opaqueA.length; i++) {
            opaqueA[i] |= 0xFF000000;
            opaqueB[i] |= 0xFF000000;
        }
        var rgbA = imageOf(width, height, BufferedImage.TYPE_INT_RGB, opaqueA);
        var rgbB = imageOf(width, height, BufferedImage.TYPE_INT_RGB, opaqueB);
        assertDifferenceMatchesReference(rgbA, rgbB, null);
        assertDifferenceMatchesReference(rgbA, rgbB, crop);

        // Subimages with non-zero (x, y) offset and narrower width.
        var parentA = new BufferedImage(10, 9, BufferedImage.TYPE_INT_ARGB);
        var parentB = new BufferedImage(10, 9, BufferedImage.TYPE_INT_ARGB);
        fillConstant(parentA, 0xFF112233);
        fillConstant(parentB, 0xFF445566);
        parentA.setRGB(2, 3, width, height, basePixels, 0, width);
        parentB.setRGB(2, 3, width, height, nextPixels, 0, width);
        var subA = parentA.getSubimage(2, 3, width, height);
        var subB = parentB.getSubimage(2, 3, width, height);
        assertDifferenceMatchesReference(subA, subB, null);
        assertDifferenceMatchesReference(subA, subB, crop);
    }

    @Test
    void clearStaticPixelsMutatesDirectAndFallbackImagesAndWritesBackSubimages() {
        int width = 5, height = 4;
        int[] frame0 = new int[width * height];
        int[] frame1 = new int[width * height];
        int[] frame2 = new int[width * height];
        for (int i = 0; i < frame0.length; i++) {
            int color = 0xFF102030 + i;
            frame0[i] = color;
            frame1[i] = color;
            frame2[i] = color;
        }
        // Only pixel (2, 1) changes in frame1, and (3, 2) changes in frame2.
        frame1[1 * width + 2] = 0xFFFFFFFF;
        frame2[2 * width + 3] = 0xFFAA5500;
        var window = new McpRenderGeometry.Crop(1, 1, 3, 2);

        // Direct TYPE_INT_ARGB path
        var directImages = List.of(
                imageOf(width, height, BufferedImage.TYPE_INT_ARGB, frame0),
                imageOf(width, height, BufferedImage.TYPE_INT_ARGB, frame1),
                imageOf(width, height, BufferedImage.TYPE_INT_ARGB, frame2));
        McpInterpolationImages.clearStaticPixels(directImages, window);
        assertClearedPixels(directImages, window, frame0, frame1, frame2, width, true);

        // Fallback TYPE_4BYTE_ABGR path
        var abgrImages = List.of(
                imageOf(width, height, BufferedImage.TYPE_4BYTE_ABGR, frame0),
                imageOf(width, height, BufferedImage.TYPE_4BYTE_ABGR, frame1),
                imageOf(width, height, BufferedImage.TYPE_4BYTE_ABGR, frame2));
        McpInterpolationImages.clearStaticPixels(abgrImages, window);
        assertClearedPixels(abgrImages, window, frame0, frame1, frame2, width, true);

        // Fallback TYPE_INT_RGB path (cleared pixels become 0xFF000000 in opaque RGB)
        var rgbImages = List.of(
                imageOf(width, height, BufferedImage.TYPE_INT_RGB, frame0),
                imageOf(width, height, BufferedImage.TYPE_INT_RGB, frame1),
                imageOf(width, height, BufferedImage.TYPE_INT_RGB, frame2));
        McpInterpolationImages.clearStaticPixels(rgbImages, window);
        assertClearedPixels(rgbImages, window, frame0, frame1, frame2, width, false);

        // Fallback getSubimage() path with non-zero offset and parent boundary preservation
        var parent0 = new BufferedImage(9, 8, BufferedImage.TYPE_INT_ARGB);
        var parent1 = new BufferedImage(9, 8, BufferedImage.TYPE_INT_ARGB);
        var parent2 = new BufferedImage(9, 8, BufferedImage.TYPE_INT_ARGB);
        fillConstant(parent0, 0xFFABCDEF);
        fillConstant(parent1, 0xFFABCDEF);
        fillConstant(parent2, 0xFFABCDEF);
        parent0.setRGB(2, 2, width, height, frame0, 0, width);
        parent1.setRGB(2, 2, width, height, frame1, 0, width);
        parent2.setRGB(2, 2, width, height, frame2, 0, width);
        var subImages = List.of(
                parent0.getSubimage(2, 2, width, height),
                parent1.getSubimage(2, 2, width, height),
                parent2.getSubimage(2, 2, width, height));
        McpInterpolationImages.clearStaticPixels(subImages, window);
        assertClearedPixels(subImages, window, frame0, frame1, frame2, width, true);
        // Pixels outside the subimage in the parent must remain untouched.
        assertEquals(0xFFABCDEF, parent0.getRGB(0, 0));
        assertEquals(0xFFABCDEF, parent1.getRGB(8, 7));
        assertEquals(0xFFABCDEF, parent2.getRGB(1, 3));
    }

    @Test
    void buildChangesOnlyProducesIdenticalResultsForArgbAndAbgrFallbackFrames() throws Exception {
        int width = 6, height = 5;
        int[] f0 = new int[width * height];
        int[] f1 = new int[width * height];
        int[] f2 = new int[width * height];
        int[] f3 = new int[width * height];
        for (int i = 0; i < f0.length; i++) {
            f0[i] = 0xFF223344;
            f1[i] = 0xFF223344;
            f2[i] = 0xFF223344;
            f3[i] = 0xFF223344;
        }
        // Change (2, 1) in f1 and (3, 2) in f3.
        f1[1 * width + 2] = 0xFFFF0000;
        f3[2 * width + 3] = 0xFF00FF00;

        var scanArgb = matrixScan();
        var outArgb = new LinkedHashMap<String, Object>();
        var blocksArgb = McpInterpolationImages.build(
                scanArgb,
                List.of(
                        imageOf(width, height, BufferedImage.TYPE_INT_ARGB, f0),
                        imageOf(width, height, BufferedImage.TYPE_INT_ARGB, f1),
                        imageOf(width, height, BufferedImage.TYPE_INT_ARGB, f2),
                        imageOf(width, height, BufferedImage.TYPE_INT_ARGB, f3)),
                List.of("0", "1", "2", "3"),
                outArgb);

        var scanAbgr = matrixScan();
        var outAbgr = new LinkedHashMap<String, Object>();
        var blocksAbgr = McpInterpolationImages.build(
                scanAbgr,
                List.of(
                        imageOf(width, height, BufferedImage.TYPE_4BYTE_ABGR, f0),
                        imageOf(width, height, BufferedImage.TYPE_4BYTE_ABGR, f1),
                        imageOf(width, height, BufferedImage.TYPE_4BYTE_ABGR, f2),
                        imageOf(width, height, BufferedImage.TYPE_4BYTE_ABGR, f3)),
                List.of("0", "1", "2", "3"),
                outAbgr);

        assertEquals(outArgb.get(McpInterpolationSchemas.DELTAS), outAbgr.get(McpInterpolationSchemas.DELTAS));
        assertEquals(outArgb.get(McpInterpolationSchemas.CROP), outAbgr.get(McpInterpolationSchemas.CROP));
        assertEquals(McpInterpolationSchemas.CHANGES_ONLY, outArgb.get(McpInterpolationSchemas.REGION_SOURCE));
        assertEquals(McpInterpolationSchemas.CHANGES_ONLY, outAbgr.get(McpInterpolationSchemas.REGION_SOURCE));
        assertEquals(4, blocksArgb.size());
        assertEquals(4, blocksAbgr.size());

        for (int i = 0; i < 4; i++) {
            var pngArgb = decodePng(blocksArgb.get(i));
            var pngAbgr = decodePng(blocksAbgr.get(i));
            assertEquals(pngArgb.getWidth(), pngAbgr.getWidth());
            assertEquals(pngArgb.getHeight(), pngAbgr.getHeight());
            for (int y = 0; y < pngArgb.getHeight(); y++) {
                for (int x = 0; x < pngArgb.getWidth(); x++) {
                    assertEquals(pngArgb.getRGB(x, y), pngAbgr.getRGB(x, y));
                }
            }
        }
        // In the cropped 2x2 window (x=2..3, y=1..2), (3,1) and (2,2) were static and must be cleared to 0.
        var frame1Png = decodePng(blocksArgb.get(1));
        assertEquals(0xFFFF0000, frame1Png.getRGB(0, 0));
        assertEquals(0, frame1Png.getRGB(1, 0));
        assertEquals(0, frame1Png.getRGB(0, 1));
        assertEquals(0xFF223344, frame1Png.getRGB(1, 1));
    }

    private static McpInterpolation matrixScan() {
        var scan = new McpInterpolation();
        scan.mode = McpInterpolationSchemas.MATRIX;
        scan.region = McpInterpolationSchemas.CHANGES_ONLY;
        scan.columns = 2;
        scan.padding = 0.0;
        scan.formats.add(McpInterpolationSchemas.FRAMES);
        return scan;
    }

    private static BufferedImage decodePng(Map<String, Object> block) throws Exception {
        byte[] bytes = Base64.getDecoder().decode((String) block.get("data"));
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }

    private static void assertClearedPixels(
            List<BufferedImage> images,
            McpRenderGeometry.Crop window,
            int[] frame0,
            int[] frame1,
            int[] frame2,
            int width,
            boolean hasAlpha) {
        int[][] originals = {frame0, frame1, frame2};
        int cleared = hasAlpha ? 0 : 0xFF000000;
        int height = frame0.length / width;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean inside = x >= window.x()
                        && x < window.x() + window.width()
                        && y >= window.y()
                        && y < window.y() + window.height();
                boolean changed = (x == 2 && y == 1) || (x == 3 && y == 2);
                for (int i = 0; i < images.size(); i++) {
                    int expected = inside && !changed ? cleared : originals[i][y * width + x];
                    assertEquals(expected, images.get(i).getRGB(x, y), "frame=" + i + " (" + x + "," + y + ")");
                }
            }
        }
    }

    private static void assertDifferenceMatchesReference(
            BufferedImage a, BufferedImage b, McpRenderGeometry.Crop crop) {
        var actualBounds = new Rectangle(0, 0, -1, -1);
        int actualCount = McpInterpolationImages.difference(a, b, crop, actualBounds);

        var expectedBounds = new Rectangle(0, 0, -1, -1);
        int expectedCount = referenceDifference(a, b, crop, expectedBounds);

        assertEquals(expectedCount, actualCount);
        assertEquals(expectedBounds, actualBounds);
    }

    private static int referenceDifference(
            BufferedImage a, BufferedImage b, McpRenderGeometry.Crop crop, Rectangle bounds) {
        int count = 0;
        int left = crop == null ? 0 : crop.x();
        int top = crop == null ? 0 : crop.y();
        int right = crop == null ? a.getWidth() : left + crop.width();
        int bottom = crop == null ? a.getHeight() : top + crop.height();
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                int first = a.getRGB(x, y);
                int second = b.getRGB(x, y);
                if (first == second || !McpRasterValidation.differs(first, second, 0)) continue;
                count++;
                if (bounds != null) bounds.add(x, y);
            }
        }
        return count;
    }

    private static BufferedImage imageOf(int width, int height, int type, int[] argb) {
        var image = new BufferedImage(width, height, type);
        image.setRGB(0, 0, width, height, argb, 0, width);
        return image;
    }

    private static void fillConstant(BufferedImage image, int argb) {
        int[] fill = new int[image.getWidth() * image.getHeight()];
        java.util.Arrays.fill(fill, argb);
        image.setRGB(0, 0, image.getWidth(), image.getHeight(), fill, 0, image.getWidth());
    }
}
