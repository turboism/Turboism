package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TextureAtlasModelImageOutlineTest {

    private static final int FAINT_ALPHA = 0x01000000;
    private static final int OPAQUE = 0xFF336699;
    private static final double AREA_EPS = 1e-4;

    @Test
    void emptyTransparentImageReturnsNull() {
        final BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        assertNull(TextureAtlasModelImageOutline.scan(img));
        assertNull(TextureAtlasModelImageOutline.extract(img));
    }

    @Test
    void singleFaintPixelMatchesReference() {
        final BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        img.setRGB(17, 9, FAINT_ALPHA);
        assertMatchesReference(img, false, 1);
    }

    @Test
    void donutHoleIsDroppedAndFlagged() {
        final BufferedImage img = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
        fillRect(img, 2, 2, 16, 16, OPAQUE);
        fillRect(img, 6, 6, 8, 8, 0);
        assertMatchesReference(img, true, 1);
    }

    @Test
    void islandInsideHoleIsConservativelyAbsorbedLikeReference() {
        final BufferedImage img = new BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB);
        fillRect(img, 2, 2, 20, 20, OPAQUE);
        fillRect(img, 6, 6, 12, 12, 0);
        fillRect(img, 10, 10, 4, 4, OPAQUE);
        assertMatchesReference(img, true, 1);
    }

    @Test
    void multipleDisjointIslandsStaySeparate() {
        final BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        fillRect(img, 1, 1, 5, 5, OPAQUE);
        fillRect(img, 12, 2, 6, 4, OPAQUE);
        fillRect(img, 20, 18, 8, 9, OPAQUE);
        img.setRGB(3, 25, FAINT_ALPHA);
        assertMatchesReference(img, false, 4);
    }

    @Test
    void concaveNotchWithIslandAndSeparateTrueHole() {
        final BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        // C-shape spanning [2..29, 2..29] with notch at [14..29, 10..21]
        fillRect(img, 2, 2, 28, 8, OPAQUE);
        fillRect(img, 2, 2, 12, 28, OPAQUE);
        fillRect(img, 2, 22, 28, 8, OPAQUE);
        // Disjoint island sitting inside the concave notch
        fillRect(img, 18, 13, 6, 6, OPAQUE);
        assertMatchesReference(img, false, 2);

        // Now punch a true hole in the left bar of the C-shape
        fillRect(img, 5, 12, 4, 8, 0);
        assertMatchesReference(img, true, 2);
    }

    @Test
    void checkerboardDiagonalTouchingCellsProduceSimpleNonSelfIntersectingRings() {
        // Two isolated diagonally touching cells
        final BufferedImage pair = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);
        pair.setRGB(3, 3, OPAQUE);
        pair.setRGB(4, 4, OPAQUE);
        assertMatchesReference(pair, false, 2);

        // 8x8 checkerboard pattern (32 diagonally touching cells)
        final BufferedImage board = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 2; y < 10; y++) {
            for (int x = 2; x < 10; x++) {
                if (((x + y) & 1) == 0) {
                    board.setRGB(x, y, OPAQUE);
                }
            }
        }
        assertMatchesReference(board, false, 32);

        // Two diagonally touching holes inside a solid frame
        final BufferedImage diagonalHoles = new BufferedImage(12, 12, BufferedImage.TYPE_INT_ARGB);
        fillRect(diagonalHoles, 1, 1, 10, 10, OPAQUE);
        fillRect(diagonalHoles, 3, 3, 2, 2, 0);
        fillRect(diagonalHoles, 5, 5, 2, 2, 0);
        assertMatchesReference(diagonalHoles, true, 1);
    }

    @Test
    void nonSquareAndLargeDownsampledImagesMatchReference() {
        final BufferedImage img = new BufferedImage(200, 137, BufferedImage.TYPE_INT_ARGB);
        fillRect(img, 0, 0, 50, 40, OPAQUE);
        fillRect(img, 12, 12, 20, 16, 0);
        fillRect(img, 150, 90, 50, 47, OPAQUE);
        img.setRGB(199, 0, FAINT_ALPHA);
        img.setRGB(0, 136, FAINT_ALPHA);
        assertMatchesReference(img, true, 4);
    }

    @Test
    void reflectionMethodHandlesAreCachedPerRuntimeClass() {
        final BufferedImage pixels = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        fillRect(pixels, 2, 2, 6, 6, OPAQUE);
        final FakeLayer layer = new FakeLayer(pixels);
        final VerifiedMemberResolver resolver = resolverFor(FakeLayer.class);

        final var first = TextureAtlasModelImageOutline.read(resolver, layer, 16, 16);
        final var second = TextureAtlasModelImageOutline.read(resolver, layer, 16, 16);
        assertNotNull(first);
        assertNotNull(second);
        assertEquals(first.ringCount(), second.ringCount());

        final Method filtered1 = TextureAtlasModelImageOutline.cachedFilteredImageMethod(FakeModel.class)
                .orElseThrow();
        final Method filtered2 = TextureAtlasModelImageOutline.cachedFilteredImageMethod(FakeModel.class)
                .orElseThrow();
        assertSame(filtered1, filtered2);

        final Method image1 = TextureAtlasModelImageOutline.cachedImageMethod(FakeResource.class)
                .orElseThrow();
        final Method image2 = TextureAtlasModelImageOutline.cachedImageMethod(FakeResource.class)
                .orElseThrow();
        assertSame(image1, image2);

        final Method buffered1 = TextureAtlasModelImageOutline.cachedBufferedImageMethod(FakeImage.class)
                .orElseThrow();
        final Method buffered2 = TextureAtlasModelImageOutline.cachedBufferedImageMethod(FakeImage.class)
                .orElseThrow();
        assertSame(buffered1, buffered2);
    }

    private static void assertMatchesReference(BufferedImage img, boolean expectedHoles, int expectedRings) {
        final TextureAtlasModelImageOutline.OccupancyGrid grid = TextureAtlasModelImageOutline.scan(img);
        assertNotNull(grid);
        final var actual = TextureAtlasModelImageOutline.trace(grid);
        final var reference = referenceExtract(img);
        assertNotNull(actual);
        assertNotNull(reference);

        assertEquals(expectedHoles, actual.holesFilled(), "holesFilled");
        assertEquals(reference.holesFilled(), actual.holesFilled(), "holesFilled parity with reference");
        assertEquals(expectedRings, actual.ringCount(), "ringCount");
        assertEquals(reference.ringCount(), actual.ringCount(), "ringCount parity with reference");

        final Rectangle2D actualBounds = TextureAtlasModelImageOutline.boundsOf(actual.outline());
        final Rectangle2D referenceBounds = TextureAtlasModelImageOutline.boundsOf(reference.outline());
        final Rectangle2D gridBounds = grid.bounds();
        assertEquals(referenceBounds, actualBounds, "outline bounds parity");
        assertEquals(referenceBounds, gridBounds, "grid bounds parity");

        // Verify exact area equivalence (symmetric difference must be empty)
        final Area actualArea = toArea(actual.outline().rings());
        final Area referenceArea = toArea(reference.outline().rings());
        final Area diff = new Area(actualArea);
        diff.exclusiveOr(referenceArea);
        assertTrue(diff.isEmpty() || areaOf(diff) < AREA_EPS, "traced area must match reference Area union");

        // Verify no redundant collinear vertices
        for (double[][] ring : actual.outline().rings()) {
            assertTrue(ring.length >= 4, "orthogonal ring must have at least 4 corners");
            for (int i = 0; i < ring.length; i++) {
                double[] prev = ring[(i + ring.length - 1) % ring.length];
                double[] next = ring[(i + 1) % ring.length];
                assertFalse(prev[0] == next[0] || prev[1] == next[1], "ring must not contain collinear vertices");
            }
        }
    }

    /** Reference implementation matching the original BitSet + Path2D + Area union approach. */
    private static TextureAtlasOutlineExtractor.Extraction referenceExtract(BufferedImage pixels) {
        int width = pixels.getWidth();
        int height = pixels.getHeight();
        int dx = (width - 1) / 64 + 1;
        int dy = (height - 1) / 64 + 1;
        var occupied = new BitSet(64);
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
                        if ((alpha == null ? row[x] >>> 24 : row[x]) != 0) {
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
        return TextureAtlasOutlineExtractor.extract(List.of(spans));
    }

    private static void fillRect(BufferedImage img, int x, int y, int w, int h, int argb) {
        for (int py = y; py < y + h; py++) {
            for (int px = x; px < x + w; px++) {
                img.setRGB(px, py, argb);
            }
        }
    }

    private static Area toArea(List<double[][]> rings) {
        final List<Shape> shapes = new ArrayList<>(rings.size());
        for (double[][] ring : rings) {
            final Path2D.Double path = new Path2D.Double();
            path.moveTo(ring[0][0], ring[0][1]);
            for (int i = 1; i < ring.length; i++) {
                path.lineTo(ring[i][0], ring[i][1]);
            }
            path.closePath();
            shapes.add(path);
        }
        final Area area = TextureAtlasOutlineExtractor.union(shapes);
        return area == null ? new Area() : area;
    }

    private static double areaOf(Area area) {
        final var extraction = TextureAtlasOutlineExtractor.extractFromArea(area);
        if (extraction == null) return 0.0;
        double total = 0.0;
        for (double[][] ring : extraction.outline().rings()) {
            double sum = 0.0;
            for (int i = 0; i < ring.length; i++) {
                double[] a = ring[i];
                double[] b = ring[(i + 1) % ring.length];
                sum += a[0] * b[1] - b[0] * a[1];
            }
            total += Math.abs(sum) * 0.5;
        }
        return total;
    }

    private static VerifiedMemberResolver resolverFor(Class<?> layerClass) {
        final String owner = layerClass.getName().replace('.', '/');
        final String modelDesc = "()L" + FakeModel.class.getName().replace('.', '/') + ";";
        return TestVerifiedResolvers.create(
                "5.3.02",
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                Set.of(VerifiedTextureAtlasNativeInvocationAdapter.CAPABILITY_ID),
                List.of(StaticSelector.method(
                        TextureAtlasModelImageOutline.EDIT_LAYER_IMAGE,
                        owner,
                        "model",
                        modelDesc,
                        StaticSelector.ACCESS_PUBLIC)),
                layerClass.getClassLoader());
    }

    public static final class FakeLayer {
        private final FakeModel model;

        FakeLayer(BufferedImage pixels) {
            this.model = new FakeModel(new FakeResource(new FakeImage(pixels)));
        }

        public FakeModel model() {
            return model;
        }
    }

    public static final class FakeModel {
        private final FakeResource resource;

        FakeModel(FakeResource resource) {
            this.resource = resource;
        }

        public FakeResource getFilteredImage() {
            return resource;
        }
    }

    public static final class FakeResource {
        private final FakeImage image;

        FakeResource(FakeImage image) {
            this.image = image;
        }

        public FakeImage getImage() {
            return image;
        }
    }

    public static final class FakeImage {
        private final BufferedImage pixels;

        FakeImage(BufferedImage pixels) {
            this.pixels = pixels;
        }

        public BufferedImage getJBufferedImage() {
            return pixels;
        }
    }
}
