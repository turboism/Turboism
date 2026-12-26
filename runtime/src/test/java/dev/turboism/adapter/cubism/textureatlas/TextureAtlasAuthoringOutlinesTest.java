package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TextureAtlasAuthoringOutlinesTest {

    @Test
    void overhangingAndOutOfBoundsTrianglesMatchPerTriangleIntersectReference() throws Exception {
        final int width = 100;
        final int height = 80;
        // Local-to-canvas transform: translate + scale + slight rotation
        final AffineTransform localToCanvas = AffineTransform.getTranslateInstance(200.0, 150.0);
        localToCanvas.rotate(Math.toRadians(15.0));
        localToCanvas.scale(2.0, 2.0);

        // Build a 16x16 quad mesh in image-local coordinates spanning [-30..130, -25..110]
        // so it includes interior triangles, edge-overhanging triangles, and completely outside triangles.
        final int cols = 16;
        final int rows = 16;
        final float[] localXy = new float[(cols + 1) * (rows + 1) * 2];
        for (int r = 0; r <= rows; r++) {
            for (int c = 0; c <= cols; c++) {
                final int idx = (r * (cols + 1) + c) * 2;
                final double x = -30.0 + c * (160.0 / cols) + 2.5 * Math.sin(r * 0.5);
                final double y = -25.0 + r * (135.0 / rows) + 2.5 * Math.cos(c * 0.5);
                localXy[idx] = (float) x;
                localXy[idx + 1] = (float) y;
            }
        }
        // Transform vertices into canvas space as Cubism ArtMesh positions are stored
        final float[] canvasXy = new float[localXy.length];
        localToCanvas.transform(localXy, 0, canvasXy, 0, localXy.length / 2);

        final List<Integer> indexList = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                // Skip a few center quads to create a concave / hole feature inside the image
                if (r >= 6 && r <= 9 && c >= 6 && c <= 9) continue;
                int v00 = r * (cols + 1) + c;
                int v10 = v00 + 1;
                int v01 = v00 + (cols + 1);
                int v11 = v01 + 1;
                indexList.add(v00);
                indexList.add(v10);
                indexList.add(v11);
                indexList.add(v00);
                indexList.add(v11);
                indexList.add(v01);
            }
        }
        final int[] indices = indexList.stream().mapToInt(Integer::intValue).toArray();

        final FakeArtMeshSource source = new FakeArtMeshSource(canvasXy, indices);
        final FakeImage image = new FakeImage("img-1", localToCanvas, width, height);
        final FakeManager manager = new FakeManager(new FakeHandler(Map.of("img-1", List.of(source))));
        final VerifiedMemberResolver resolver = resolver();

        final TextureAtlasOutline actual = TextureAtlasAuthoringOutlines.read(resolver, manager, image);
        final TextureAtlasOutline reference = referenceRead(localToCanvas, width, height, canvasXy, indices);

        assertNotNull(actual);
        assertNotNull(reference);
        assertEquals(reference.rings().size(), actual.rings().size());

        final Rectangle2D actualBounds = TextureAtlasModelImageOutline.boundsOf(actual);
        final Rectangle2D referenceBounds = TextureAtlasModelImageOutline.boundsOf(reference);
        assertNotNull(actualBounds);
        assertNotNull(referenceBounds);
        assertEquals(referenceBounds.getX(), actualBounds.getX(), 1e-4);
        assertEquals(referenceBounds.getY(), actualBounds.getY(), 1e-4);
        assertEquals(referenceBounds.getWidth(), actualBounds.getWidth(), 1e-4);
        assertEquals(referenceBounds.getHeight(), actualBounds.getHeight(), 1e-4);

        final Area actualArea = TextureAtlasOutlineExtractor.union(TextureAtlasModelImageOutline.toShapes(actual));
        final Area refArea = TextureAtlasOutlineExtractor.union(TextureAtlasModelImageOutline.toShapes(reference));
        assertNotNull(actualArea);
        assertNotNull(refArea);
        final Area diff = new Area(actualArea);
        diff.exclusiveOr(refArea);
        final var diffExtraction = TextureAtlasOutlineExtractor.extractFromArea(diff);
        assertTrue(diff.isEmpty() || diffExtraction == null || totalArea(diffExtraction.outline()) < 1e-3);
    }

    @Test
    void allTrianglesOutsideImageBoundsReturnsNull() {
        final float[] xy = {-50f, -50f, -10f, -50f, -10f, -10f};
        final int[] indices = {0, 1, 2};
        final FakeArtMeshSource source = new FakeArtMeshSource(xy, indices);
        final FakeImage image = new FakeImage("img-out", new AffineTransform(), 100, 100);
        final FakeManager manager = new FakeManager(new FakeHandler(Map.of("img-out", List.of(source))));

        assertNull(TextureAtlasAuthoringOutlines.read(resolver(), manager, image));
    }

    @Test
    void invalidVertexIndexReturnsNullEvenAfterSkippedTriangle() {
        // First triangle is completely outside image bounds; second has out-of-range vertex index
        final float[] xy = {-50f, -50f, -10f, -50f, -10f, -10f};
        final int[] indices = {0, 1, 2, 0, 1, 99};
        final FakeArtMeshSource source = new FakeArtMeshSource(xy, indices);
        final FakeImage image = new FakeImage("img-bad", new AffineTransform(), 100, 100);
        final FakeManager manager = new FakeManager(new FakeHandler(Map.of("img-bad", List.of(source))));

        assertNull(TextureAtlasAuthoringOutlines.read(resolver(), manager, image));
    }

    private static TextureAtlasOutline referenceRead(
            AffineTransform localToCanvas, int width, int height, float[] xy, int[] triangles) throws Exception {
        final AffineTransform inverse = localToCanvas.createInverse();
        final Area imageBounds = new Area(new Rectangle2D.Double(0, 0, width, height));
        final List<Shape> shapes = new ArrayList<>();
        for (int i = 0; i < triangles.length; i += 3) {
            final Path2D.Double triangle = new Path2D.Double();
            for (int j = 0; j < 3; j++) {
                final int at = triangles[i + j] * 2;
                if (j == 0) triangle.moveTo(xy[at], xy[at + 1]);
                else triangle.lineTo(xy[at], xy[at + 1]);
            }
            triangle.closePath();
            final Area sampled = new Area(inverse.createTransformedShape(triangle));
            sampled.intersect(imageBounds);
            shapes.add(sampled);
        }
        final var extraction = TextureAtlasOutlineExtractor.extract(shapes);
        return extraction == null ? null : extraction.outline();
    }

    private static double totalArea(TextureAtlasOutline outline) {
        double total = 0.0;
        for (double[][] ring : outline.rings()) {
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

    private static VerifiedMemberResolver resolver() {
        final String manager = internal(FakeManager.class);
        final String handler = internal(FakeHandler.class);
        final String image = internal(FakeImage.class);
        final String source = internal(FakeArtMeshSource.class);
        return TestVerifiedResolvers.create(
                "5.3.02",
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                Set.of(VerifiedTextureAtlasNativeInvocationAdapter.CAPABILITY_ID),
                List.of(
                        StaticSelector.method(
                                "cubism.editor-model.texture-manager.handler",
                                manager,
                                "handler",
                                "()L" + handler + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.texture-atlas.texture-manager-handler.drawable-uses",
                                handler,
                                "uses",
                                "()Ljava/util/Map;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.texture-atlas.image.guid",
                                image,
                                "guid",
                                "()Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.texture-atlas.image.local-to-canvas",
                                image,
                                "localToCanvas",
                                "()Ljava/awt/geom/AffineTransform;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.texture-atlas.image.width",
                                image,
                                "width",
                                "()I",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.texture-atlas.image.height",
                                image,
                                "height",
                                "()I",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.classSelector("cubism.editor-model.art-mesh-source.class", source),
                        StaticSelector.method(
                                "cubism.editor-model.art-mesh-source.positions",
                                source,
                                "positions",
                                "()[F",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "cubism.editor-model.art-mesh-source.indices",
                                source,
                                "indices",
                                "()[I",
                                StaticSelector.ACCESS_PUBLIC)),
                FakeManager.class.getClassLoader());
    }

    private static String internal(Class<?> type) {
        return type.getName().replace('.', '/');
    }

    public static final class FakeManager {
        private final FakeHandler handler;

        FakeManager(FakeHandler handler) {
            this.handler = handler;
        }

        public FakeHandler handler() {
            return handler;
        }
    }

    public static final class FakeHandler {
        private final Map<String, List<FakeArtMeshSource>> uses;

        FakeHandler(Map<String, List<FakeArtMeshSource>> uses) {
            this.uses = uses;
        }

        public Map<String, List<FakeArtMeshSource>> uses() {
            return uses;
        }
    }

    public static final class FakeImage {
        private final String guid;
        private final AffineTransform localToCanvas;
        private final int width;
        private final int height;

        FakeImage(String guid, AffineTransform localToCanvas, int width, int height) {
            this.guid = guid;
            this.localToCanvas = localToCanvas;
            this.width = width;
            this.height = height;
        }

        public String guid() {
            return guid;
        }

        public AffineTransform localToCanvas() {
            return localToCanvas;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }
    }

    public static final class FakeArtMeshSource {
        private final float[] positions;
        private final int[] indices;

        FakeArtMeshSource(float[] positions, int[] indices) {
            this.positions = positions;
            this.indices = indices;
        }

        public float[] positions() {
            return positions;
        }

        public int[] indices() {
            return indices;
        }
    }
}
