package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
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

    @Test
    void differentialSuiteMatchesAreaCsgBaselineAcrossTopologies() throws Exception {
        final VerifiedMemberResolver resolver = resolver();
        final int width = 200;
        final int height = 200;

        // 1. Single planar mesh completely inside image bounds
        assertFastMatchesBaseline(
                "single-inside",
                resolver,
                new AffineTransform(),
                width,
                height,
                List.of(buildGridMesh(20, 20, 140, 140, 8, 8, false, false, false)));

        // 2. Multiple disjoint ArtMeshes sharing the same image
        assertFastMatchesBaseline(
                "multi-disjoint",
                resolver,
                new AffineTransform(),
                width,
                height,
                List.of(
                        buildGridMesh(10, 10, 50, 50, 4, 4, false, false, false),
                        buildGridMesh(120, 110, 60, 60, 4, 4, false, false, false)));

        // 3. Multiple overlapping ArtMeshes sharing the same image
        assertFastMatchesBaseline(
                "multi-overlapping",
                resolver,
                new AffineTransform(),
                width,
                height,
                List.of(
                        buildGridMesh(20, 20, 100, 100, 5, 5, false, false, false),
                        buildGridMesh(70, 60, 100, 100, 5, 5, false, false, false)));

        // 4. Mesh with internal hole (conservatively filled)
        assertFastMatchesBaseline(
                "internal-hole",
                resolver,
                new AffineTransform(),
                width,
                height,
                List.of(buildGridMesh(20, 20, 160, 160, 8, 8, true, false, false)));

        // 5. Mesh with overhanging hole that opens into a notch at y=0
        final FakeArtMeshSource openNotch = buildOpenNotchOverhangMesh();
        assertFastMatchesBaseline(
                "overhanging-hole-open-notch", resolver, new AffineTransform(), width, height, List.of(openNotch));

        // 6. Concave overhanging ring that splits into two disjoint components along x=0
        final FakeArtMeshSource splitConcave = buildConcaveSplitOverhangMesh();
        assertFastMatchesBaseline(
                "concave-split-overhang", resolver, new AffineTransform(), width, height, List.of(splitConcave));

        // 7. Reversed-winding (all CW) and mixed CW/CCW winding triangles + zero-area degenerate triangles
        assertFastMatchesBaseline(
                "mixed-winding-and-degenerate",
                resolver,
                new AffineTransform(),
                width,
                height,
                List.of(buildGridMesh(15, 15, 150, 150, 6, 6, false, true, true)));

        // 8. Non-manifold pinch vertex (two quads touching at a single shared corner vertex)
        final float[] pinchXy = {
            20f,
            20f,
            60f,
            20f,
            60f,
            60f,
            20f,
            60f, // quad 1
            100f,
            60f,
            100f,
            100f,
            60f,
            100f // quad 2 sharing vertex 2 (60, 60)
        };
        final int[] pinchIdx = {0, 1, 2, 0, 2, 3, 2, 4, 5, 2, 5, 6};
        assertFastMatchesBaseline(
                "non-manifold-pinch-vertex",
                resolver,
                new AffineTransform(),
                width,
                height,
                List.of(new FakeArtMeshSource(pinchXy, pinchIdx)));

        // 9. Folded / duplicate same-orientation overlapping triangles
        final float[] foldedXy = {20f, 20f, 120f, 20f, 120f, 120f, 20f, 120f, 70f, 70f};
        final int[] foldedIdx = {
            0,
            1,
            2,
            0,
            2,
            3, // base quad
            0,
            1,
            4 // overlapping triangle sharing edge 0->1 in same orientation
        };
        assertFastMatchesBaseline(
                "folded-same-orientation",
                resolver,
                new AffineTransform(),
                width,
                height,
                List.of(new FakeArtMeshSource(foldedXy, foldedIdx)));

        // 10. Self-intersecting ribbon (two crossing disconnected triangles in one ArtMesh)
        final float[] crossXy = {
            20f, 40f, 160f, 40f, 160f, 80f, 20f, 80f, // horizontal bar
            70f, 10f, 110f, 10f, 110f, 150f, 70f, 150f // vertical bar crossing horizontal bar
        };
        final int[] crossIdx = {0, 1, 2, 0, 2, 3, 4, 5, 6, 4, 6, 7};
        assertFastMatchesBaseline(
                "self-intersecting-crossing-bars",
                resolver,
                new AffineTransform(),
                width,
                height,
                List.of(new FakeArtMeshSource(crossXy, crossIdx)));
    }

    @Test
    void largeMeshColdBenchmarkOutperformsAreaCsgBaselineAndRegressionCatchesFallback() {
        final VerifiedMemberResolver resolver = resolver();
        final int width = 1024;
        final int height = 1024;
        // 100x100 quads with internal hole (>15,000 triangles)
        final FakeArtMeshSource largeMesh = buildGridMesh(40, 40, 920, 920, 100, 100, true, false, false);
        assertTrue(largeMesh.indices().length / 3 > 15_000);
        final FakeImage image = new FakeImage("img-large", new AffineTransform(), width, height);
        final Map<String, List<FakeArtMeshSource>> uses = Map.of("img-large", List.of(largeMesh));

        // Warm up JIT (C2) on the large mesh so JaCoCo-instrumented fast-path loops are compiled
        // before measurement, avoiding C1/interpreter variance on busy CI runners.
        for (int i = 0; i < 5; i++) {
            TextureAtlasAuthoringOutlines.read(resolver, uses, image, width, height, true);
        }
        TextureAtlasAuthoringOutlines.read(resolver, uses, image, width, height, false);

        // Take median of 5 trials using thread CPU time (when supported) so OS scheduling
        // preemption from parallel Gradle test forks cannot flake the speedup assertion.
        final int trials = 5;
        final long[] fastTimes = new long[trials];
        final long[] fastAllocs = new long[trials];
        final long[] baseTimes = new long[trials];
        final long[] baseAllocs = new long[trials];
        TextureAtlasOutline fastOutline = null;
        TextureAtlasOutline baseOutline = null;
        for (int t = 0; t < trials; t++) {
            final long fastAllocBefore = currentThreadAllocatedBytes();
            final long fastStart = currentThreadTimeNanos();
            fastOutline = TextureAtlasAuthoringOutlines.read(resolver, uses, image, width, height, true);
            fastTimes[t] = currentThreadTimeNanos() - fastStart;
            fastAllocs[t] = currentThreadAllocatedBytes() - fastAllocBefore;

            final long baseAllocBefore = currentThreadAllocatedBytes();
            final long baseStart = currentThreadTimeNanos();
            baseOutline = TextureAtlasAuthoringOutlines.read(resolver, uses, image, width, height, false);
            baseTimes[t] = currentThreadTimeNanos() - baseStart;
            baseAllocs[t] = currentThreadAllocatedBytes() - baseAllocBefore;
        }
        java.util.Arrays.sort(fastTimes);
        java.util.Arrays.sort(fastAllocs);
        java.util.Arrays.sort(baseTimes);
        java.util.Arrays.sort(baseAllocs);
        final long fastElapsedNs = fastTimes[trials / 2];
        final long fastAllocBytes = fastAllocs[trials / 2];
        final long baseElapsedNs = baseTimes[trials / 2];
        final long baseAllocBytes = baseAllocs[trials / 2];

        assertNotNull(fastOutline);
        assertNotNull(baseOutline);
        assertOutlinesEquivalent("large-mesh", fastOutline, baseOutline);

        // Fast half-edge path must be dramatically faster and allocate far less than Area CSG.
        assertTrue(
                fastElapsedNs * 4 < baseElapsedNs,
                () -> String.format(
                        "Expected fast path (%.2f ms) to be >4x faster than Area CSG baseline (%.2f ms)",
                        fastElapsedNs / 1e6, baseElapsedNs / 1e6));
        if (fastAllocBytes >= 0 && baseAllocBytes > 0) {
            assertTrue(
                    fastAllocBytes * 4 < baseAllocBytes,
                    () -> String.format(
                            "Expected fast path allocation (%d bytes) to be >4x lower than Area CSG (%d bytes)",
                            fastAllocBytes, baseAllocBytes));
        }

        // Regression check: disabling the fast path (useFastPath = false) must fail a strict budget
        // that the fast path comfortably satisfies.
        final long fastBudgetNs = Math.max(fastElapsedNs * 2, 1L);
        assertTrue(
                baseElapsedNs > fastBudgetNs,
                () -> String.format(
                        "Regression check failed: Area CSG baseline (%.2f ms) did not exceed fast budget (%.2f ms)",
                        baseElapsedNs / 1e6, fastBudgetNs / 1e6));
    }

    private static void assertFastMatchesBaseline(
            final String label,
            final VerifiedMemberResolver resolver,
            final AffineTransform localToCanvas,
            final int width,
            final int height,
            final List<FakeArtMeshSource> sources) {
        final FakeImage image = new FakeImage("img-" + label, localToCanvas, width, height);
        final Map<String, List<FakeArtMeshSource>> uses = Map.of(image.guid(), sources);
        final TextureAtlasOutline fast = TextureAtlasAuthoringOutlines.read(resolver, uses, image, width, height, true);
        final TextureAtlasOutline baseline =
                TextureAtlasAuthoringOutlines.read(resolver, uses, image, width, height, false);
        assertNotNull(fast, label + ": fast outline should not be null");
        assertNotNull(baseline, label + ": baseline outline should not be null");
        assertOutlinesEquivalent(label, fast, baseline);
    }

    private static void assertOutlinesEquivalent(
            final String label, final TextureAtlasOutline actual, final TextureAtlasOutline expected) {
        assertEquals(expected.rings().size(), actual.rings().size(), label + ": ring count");
        final Rectangle2D actualBounds = TextureAtlasModelImageOutline.boundsOf(actual);
        final Rectangle2D expectedBounds = TextureAtlasModelImageOutline.boundsOf(expected);
        assertNotNull(actualBounds, label + ": actual bounds");
        assertNotNull(expectedBounds, label + ": expected bounds");
        assertEquals(expectedBounds.getX(), actualBounds.getX(), 1e-4, label + ": minX");
        assertEquals(expectedBounds.getY(), actualBounds.getY(), 1e-4, label + ": minY");
        assertEquals(expectedBounds.getWidth(), actualBounds.getWidth(), 1e-4, label + ": width");
        assertEquals(expectedBounds.getHeight(), actualBounds.getHeight(), 1e-4, label + ": height");

        final Area actualArea = TextureAtlasOutlineExtractor.unionAreas(TextureAtlasModelImageOutline.toShapes(actual));
        final Area expectedArea =
                TextureAtlasOutlineExtractor.unionAreas(TextureAtlasModelImageOutline.toShapes(expected));
        assertNotNull(actualArea, label + ": actualArea");
        assertNotNull(expectedArea, label + ": expectedArea");
        final Area diff = new Area(actualArea);
        diff.exclusiveOr(expectedArea);
        final var diffExtraction = TextureAtlasOutlineExtractor.extractFromArea(diff);
        assertTrue(
                diff.isEmpty() || diffExtraction == null || totalArea(diffExtraction.outline()) < 1e-3,
                () -> label + ": symmetric difference area too large: " + totalArea(diffExtraction.outline()));
    }

    private static FakeArtMeshSource buildGridMesh(
            final double originX,
            final double originY,
            final double spanW,
            final double spanH,
            final int cols,
            final int rows,
            final boolean withHole,
            final boolean mixedWinding,
            final boolean includeDegenerates) {
        final float[] xy = new float[(cols + 1) * (rows + 1) * 2];
        for (int r = 0; r <= rows; r++) {
            for (int c = 0; c <= cols; c++) {
                final int idx = (r * (cols + 1) + c) * 2;
                xy[idx] = (float) (originX + c * (spanW / cols));
                xy[idx + 1] = (float) (originY + r * (spanH / rows));
            }
        }
        final List<Integer> indices = new ArrayList<>(rows * cols * 6);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (withHole && r >= rows / 3 && r < (2 * rows) / 3 && c >= cols / 3 && c < (2 * cols) / 3) {
                    continue;
                }
                final int v00 = r * (cols + 1) + c;
                final int v10 = v00 + 1;
                final int v01 = v00 + (cols + 1);
                final int v11 = v01 + 1;
                if (mixedWinding && ((r + c) & 1) == 1) {
                    indices.add(v00);
                    indices.add(v11);
                    indices.add(v10);
                    indices.add(v00);
                    indices.add(v01);
                    indices.add(v11);
                } else {
                    indices.add(v00);
                    indices.add(v10);
                    indices.add(v11);
                    indices.add(v00);
                    indices.add(v11);
                    indices.add(v01);
                }
            }
        }
        if (includeDegenerates) {
            indices.add(0);
            indices.add(0);
            indices.add(1);
            indices.add(0);
            indices.add(1);
            indices.add(2);
        }
        return new FakeArtMeshSource(
                xy, indices.stream().mapToInt(Integer::intValue).toArray());
    }

    private static FakeArtMeshSource buildOpenNotchOverhangMesh() {
        // 3x4 grid spanning y=[-60..140]; omitting cell (r=1, c=1) creates a closed hole straddling y=0
        // which opens into a notch once clipped to [0, width] x [0, height].
        final int cols = 3;
        final int rows = 4;
        final float[] xy = new float[(cols + 1) * (rows + 1) * 2];
        for (int r = 0; r <= rows; r++) {
            for (int c = 0; c <= cols; c++) {
                final int idx = (r * (cols + 1) + c) * 2;
                xy[idx] = (float) (20.0 + c * 50.0);
                xy[idx + 1] = (float) (-60.0 + r * 50.0);
            }
        }
        final List<Integer> indices = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (r == 1 && c == 1) continue;
                final int v00 = r * (cols + 1) + c;
                final int v10 = v00 + 1;
                final int v01 = v00 + (cols + 1);
                final int v11 = v01 + 1;
                indices.add(v00);
                indices.add(v10);
                indices.add(v11);
                indices.add(v00);
                indices.add(v11);
                indices.add(v01);
            }
        }
        return new FakeArtMeshSource(
                xy, indices.stream().mapToInt(Integer::intValue).toArray());
    }

    private static FakeArtMeshSource buildConcaveSplitOverhangMesh() {
        final float[] cleanXy = {
            -40f, 20f, -10f, 20f, 80f, 20f,
            -40f, 50f, -10f, 50f, 80f, 50f,
            -40f, 110f, -10f, 110f, 80f, 110f,
            -40f, 140f, -10f, 140f, 80f, 140f
        };
        final int[] cleanIdx = {
            0, 1, 4, 0, 4, 3,
            1, 2, 5, 1, 5, 4,
            3, 4, 7, 3, 7, 6,
            6, 7, 10, 6, 10, 9,
            7, 8, 11, 7, 11, 10
        };
        return new FakeArtMeshSource(cleanXy, cleanIdx);
    }

    private static long currentThreadTimeNanos() {
        final var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        if (bean.isCurrentThreadCpuTimeSupported() && bean.isThreadCpuTimeEnabled()) {
            final long cpu = bean.getCurrentThreadCpuTime();
            if (cpu >= 0L) {
                return cpu;
            }
        }
        return System.nanoTime();
    }

    private static long currentThreadAllocatedBytes() {
        final var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        if (bean instanceof com.sun.management.ThreadMXBean sunBean && sunBean.isThreadAllocatedMemorySupported()) {
            return sunBean.getCurrentThreadAllocatedBytes();
        }
        return -1L;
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
