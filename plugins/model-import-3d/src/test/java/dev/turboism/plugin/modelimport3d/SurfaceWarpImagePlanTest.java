package dev.turboism.plugin.modelimport3d;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.modelimport3d.model.EmbeddedBaseColorTexture;
import dev.turboism.plugin.modelimport3d.model.SurfaceProjection;
import dev.turboism.plugin.modelimport3d.planner.SurfaceAutoCamera;
import dev.turboism.plugin.modelimport3d.planner.SurfaceBaseColorPlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceDerivedPlanePlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceDerivedTexturePlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceNativeSourceWindingPlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceVertexPlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceWarpChartPlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceWarpImagePlan;
import dev.turboism.plugin.modelimport3d.planner.SurfaceWarpLayerPlan;
import dev.turboism.plugin.modelimport3d.reader.GlbSurfaceReader;
import dev.turboism.sdk.cubism.model.Point2;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class SurfaceWarpImagePlanTest {
    @Test
    void sourceReflectionKeepsEveryTexelAndBarycentricMaterialSampleWithOriginalFacesAndWorldPositions()
            throws Exception {
        var source = source(0, true, List.of(1d, 1d, 1d, 1d));
        var plan = SurfaceWarpImagePlan.compile(geometry(List.of(source)));
        var reflected = SurfaceWarpImagePlan.reflectVertically(plan);
        var pixels = ImageIO.read(new ByteArrayInputStream(plan.png()));
        var flipped = ImageIO.read(new ByteArrayInputStream(reflected.png()));
        for (int y = 0; y < plan.height; y++)
            for (int x = 0; x < plan.width; x++)
                assertEquals(pixels.getRGB(x, y), flipped.getRGB(x, plan.height - 1 - y));
        assertEquals(plan.meshImages, reflected.meshImages);
        assertEquals(plan.sourceMaterialTiles, reflected.sourceMaterialTiles);
        for (int m = 0; m < plan.inputs.size(); m++) {
            var a = plan.inputs.get(m);
            var b = reflected.inputs.get(m);
            assertEquals(a.defaultLocal(), b.defaultLocal());
            assertEquals(a.imageGeometry().triangleIndices(), b.imageGeometry().triangleIndices());
            for (int t = 0; t < a.imageGeometry().triangleIndices().size(); t += 3)
                for (float u : new float[] {0, .125f, .25f, .5f, 1})
                    for (float v : new float[] {0, .125f, .25f, .5f, 1})
                        if (u + v <= 1) {
                            float y = 0, ry = 0;
                            float[] weights = {1 - u - v, u, v};
                            for (int c = 0; c < 3; c++) {
                                int slot = a.imageGeometry().triangleIndices().get(t + c);
                                y += weights[c]
                                        * a.imageGeometry().uvs().get(slot).y();
                                ry += weights[c]
                                        * b.imageGeometry().uvs().get(slot).y();
                            }
                            assertEquals(
                                    1f - y, ry, 1e-6, "entire triangle uses the same reflected material coordinate");
                        }
        }
        var twice = SurfaceWarpImagePlan.reflectVertically(reflected);
        assertEquals(plan.inputs, twice.inputs);
        var restored = ImageIO.read(new ByteArrayInputStream(twice.png()));
        for (int y = 0; y < plan.height; y++)
            for (int x = 0; x < plan.width; x++) assertEquals(pixels.getRGB(x, y), restored.getRGB(x, y));
    }

    @Test
    void derivedChartsReuseOnlyExactImagesAndKeepOriginalCornerTopology() throws Exception {
        var a = source(0, false, List.of(.5d, .25d, .1d, 1d));
        var b = source(1, false, List.of(.5d, .25d, .1d, 1d));
        var geometry = SurfaceWarpLayerPlan.splitCharts(geometry(List.of(a, b)));
        var plan = SurfaceWarpImagePlan.compileDerived(geometry);
        assertEquals(576, plan.width);
        assertEquals(576, plan.height);
        assertEquals(1, plan.imageCount());
        assertEquals(List.of(0, 0), plan.meshImages);
        for (int i = 0; i < geometry.meshes().size(); i++) {
            assertEquals(
                    geometry.meshes().get(i).indices(),
                    plan.inputs.get(i).imageGeometry().triangleIndices());
            assertEquals(
                    geometry.meshes().get(i).warpLocal(), plan.inputs.get(i).defaultLocal());
        }
        var decoded = ImageIO.read(new ByteArrayInputStream(plan.png()));
        assertEquals(0, decoded.getRGB(575, 575));
        assertEquals(SurfaceBaseColorPlan.argb(a.baseColor()), decoded.getRGB(4, 4));
        byte[] copy = plan.png(0);
        copy[0] = 0;
        assertEquals((byte) 0x89, plan.png(0)[0]);
        var c = source(1, false, List.of(.5d, .25d, .2d, 1d));
        var distinct = SurfaceWarpImagePlan.compileDerived(SurfaceWarpLayerPlan.splitCharts(geometry(List.of(a, c))));
        assertEquals(2, distinct.imageCount());
        assertEquals(List.of(0, 1), distinct.meshImages);
        assertThrows(IllegalStateException.class, distinct::newGrant);
        assertEquals(576, distinct.newGrant(1).width());
        var third = source(2, false, List.of(.5d, .25d, .3d, 1d));
        var padded =
                SurfaceWarpImagePlan.compileDerived(SurfaceWarpLayerPlan.splitCharts(geometry(List.of(a, c, third))));
        assertEquals(3, padded.imageCount());
        assertEquals(List.of(0, 1, 2), padded.meshImages);
    }

    static GlbSurfaceReader.Surface source(int id, boolean textured, List<Double> factor) {
        var pixels = new ArrayList<Integer>();
        for (int y = 0; y < 128; y++) for (int x = 0; x < 256; x++) pixels.add(0xff000000 | x << 16 | y << 8 | (x ^ y));
        var texture = textured ? new EmbeddedBaseColorTexture(id, id, 256, 128, pixels) : null;
        return new GlbSurfaceReader.Surface(
                id,
                id,
                0,
                id,
                List.of(
                        new SurfaceProjection.Vertex(0, 0, id),
                        new SurfaceProjection.Vertex(1, 0, id),
                        new SurfaceProjection.Vertex(1, 1, id),
                        new SurfaceProjection.Vertex(0, 1, id)),
                List.of(),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3),
                factor,
                false,
                false,
                texture);
    }

    static SurfaceWarpChartPlan.Plan geometry(List<GlbSurfaceReader.Surface> sources) {
        return geometry(sources, 65535);
    }

    static SurfaceWarpChartPlan.Plan geometry(List<GlbSurfaceReader.Surface> sources, int maxSlots) {
        var attributed = new ArrayList<SurfaceWarpChartPlan.ChartTriangle>();
        var p = List.of(
                new SurfaceWarpChartPlan.Parameter(0, 0),
                new SurfaceWarpChartPlan.Parameter(1, 0),
                new SurfaceWarpChartPlan.Parameter(1, 1),
                new SurfaceWarpChartPlan.Parameter(0, 1));
        for (int s = 0; s < sources.size(); s++) {
            attributed.add(new SurfaceWarpChartPlan.ChartTriangle(
                    new SurfaceWarpChartPlan.Triangle(s, 0), s, List.of(p.get(0), p.get(1), p.get(2))));
            attributed.add(new SurfaceWarpChartPlan.ChartTriangle(
                    new SurfaceWarpChartPlan.Triangle(s, 1), s, List.of(p.get(0), p.get(2), p.get(3))));
        }
        return SurfaceWarpChartPlan.compile(
                sources,
                attributed,
                attributed.stream()
                        .map(SurfaceWarpChartPlan.ChartTriangle::source)
                        .toList(),
                new SurfaceWarpChartPlan.Layout(sources.size(), 1, sources.size(), 3, 1000000, maxSlots));
    }

    @Test
    void identityFactorsPreserveEverySourceTexelAndSeparateShaderFromWarpDomains() throws Exception {
        var sources = List.of(source(0, true, List.of(1d, 1d, 1d, 1d)), source(1, true, List.of(1d, 1d, 1d, 1d)));
        var geometry = geometry(sources);
        var plan = SurfaceWarpImagePlan.compile(geometry);
        var image = ImageIO.read(new ByteArrayInputStream(plan.png()));
        assertEquals(1024, plan.width);
        assertEquals(256, plan.height);
        assertEquals(List.of(0, 1), plan.sourceMaterialTiles);
        for (int tile = 0; tile < 2; tile++)
            for (int y = 0; y < 256; y++)
                for (int x = 0; x < 512; x++)
                    assertEquals(
                            sources.get(tile)
                                    .texture()
                                    .pixels()
                                    .get(Math.max(0, Math.min(127, y - 1)) * 256 + Math.max(0, Math.min(255, x - 1))),
                            image.getRGB(tile * 512 + x, y));
        for (int m = 0; m < geometry.meshes().size(); m++) {
            var original = geometry.meshes().get(m);
            var input = plan.inputs.get(m);
            assertEquals(original.warpLocal(), input.defaultLocal());
            assertEquals(original.indices(), input.imageGeometry().triangleIndices());
            for (int i = 0; i < original.sourceUvs().size(); i++) {
                var uv = original.sourceUvs().get(i);
                int tile = original.slotIdentities().get(i).surface();
                float x = tile * 512 + 1 + 256 * uv.x(), y = 1 + 128 * uv.y();
                assertEquals(new Point2(x, y), input.imageGeometry().positions().get(i));
                assertEquals(
                        new Point2(x / 1024, y / 256),
                        input.imageGeometry().uvs().get(i));
            }
        }
        assertEquals(1024, plan.newGrant().width());
        var bytes = plan.png();
        bytes[0] = 0;
        assertEquals((byte) 0x89, plan.png()[0]);
    }

    @Test
    void sharedMaterialsReuseOneTileAndDifferentSourceFactorsStayDistinct() throws Exception {
        var a = source(0, false, List.of(.5d, .25d, .1d, 1d));
        var b = source(1, false, List.of(.5d, .25d, .1d, 1d));
        var plan = SurfaceWarpImagePlan.compile(geometry(List.of(a, b)));
        assertEquals(512, plan.width);
        assertEquals(List.of(0, 0), plan.sourceMaterialTiles);
        var image = ImageIO.read(new ByteArrayInputStream(plan.png()));
        assertEquals(SurfaceBaseColorPlan.argb(a.baseColor()), image.getRGB(100, 100));
        var c = source(1, false, List.of(.5d, .25d, .2d, 1d));
        assertEquals(1024, SurfaceWarpImagePlan.compile(geometry(List.of(a, c))).width);
    }

    @Test
    void alteredSourceUvIsRejectedBeforeImagePreparation() {
        var geometry = geometry(List.of(source(0, true, List.of(1d, 1d, 1d, 1d))));
        var original = geometry.meshes().get(0);
        var changed = new ArrayList<>(original.sourceUvs());
        changed.set(0, new Point2(.125f, .125f));
        var mesh = new SurfaceWarpChartPlan.Mesh(
                original.sourcePositions(),
                changed,
                original.warpLocal(),
                original.slotIdentities(),
                original.indices(),
                original.triangles());
        var corrupt = new SurfaceWarpChartPlan.Plan(
                geometry.sources(),
                List.of(mesh),
                geometry.columns(),
                geometry.rows(),
                geometry.sourceControls(),
                geometry.maximumSourceResidual(),
                geometry.controlSamples());
        assertThrows(IllegalArgumentException.class, () -> SurfaceWarpImagePlan.compile(corrupt));
    }

    @Test
    void sourceTextureFactorUsesEstablishedConversionAndBudgetStaysBounded() throws Exception {
        var s = source(0, true, List.of(.5d, .25d, .1d, 1d));
        var plan = SurfaceWarpImagePlan.compile(geometry(List.of(s)));
        var actual = ImageIO.read(new ByteArrayInputStream(plan.png()));
        var expected = ImageIO.read(new ByteArrayInputStream(
                SurfaceBaseColorPlan.sourceMaterial(s.texture(), s.baseColor()).png()));
        for (int y = 0; y < 256; y++)
            for (int x = 0; x < 512; x++) assertEquals(expected.getRGB(x, y), actual.getRGB(x, y));
        var sources = List.of(
                source(0, true, List.of(1d, 1d, 1d, 1d)),
                source(1, true, List.of(1d, 1d, 1d, 1d)),
                source(2, true, List.of(1d, 1d, 1d, 1d)));
        var expanded = SurfaceWarpImagePlan.compile(geometry(sources));
        assertEquals(2048, expanded.width);
        assertEquals(2048, expanded.newGrant().width());
        var tooMany = java.util.stream.IntStream.range(0, 9)
                .mapToObj(i -> source(i, true, List.of(1d, 1d, 1d, 1d)))
                .toList();
        assertThrows(IllegalArgumentException.class, () -> SurfaceWarpImagePlan.compile(geometry(tooMany)));
    }

    @Test
    void fullBudgetImageKeepsAllTexelsAndCorrectShaderCoordinatesWithoutPadding() throws Exception {
        var cat = GlbSurfaceReader.read(
                        ModelImportTestFixtures.readBytes("artifacts/cat-textured/source-r2/cat-textured.glb"))
                .get(0);
        // A mapping fixture exercises image packing, not cat projection/occlusion acceptance.
        var fixture = source(0, false, List.of(1d, 1d, 1d, 1d));
        var mapped = new GlbSurfaceReader.Surface(
                0,
                0,
                0,
                0,
                fixture.positions(),
                fixture.sourceNormals(),
                fixture.textureUvs(),
                fixture.indices(),
                fixture.baseColor(),
                false,
                false,
                cat.texture());
        var geometry = geometry(List.of(mapped));
        var plan = SurfaceWarpImagePlan.compile(geometry);
        assertEquals(1024, plan.width);
        assertEquals(1024, plan.height);
        var image = ImageIO.read(new ByteArrayInputStream(plan.png()));
        for (int y = 0; y < 1024; y++)
            for (int x = 0; x < 1024; x++) assertEquals(cat.texture().pixels().get(y * 1024 + x), image.getRGB(x, y));
        var mesh = geometry.meshes().get(0);
        var input = plan.inputs.get(0);
        for (int i = 0; i < mesh.sourceUvs().size(); i++) {
            var uv = mesh.sourceUvs().get(i);
            assertEquals(uv, input.imageGeometry().uvs().get(i));
            assertEquals(
                    new Point2(uv.x() * 1024, uv.y() * 1024),
                    input.imageGeometry().positions().get(i));
        }
        var grant = plan.newGrant();
        assertEquals(1024, grant.width());
        assertEquals(1024, grant.height());
        var other = source(1, false, List.of(1d, 1d, 1d, 1d));
        assertThrows(
                IllegalArgumentException.class, () -> SurfaceWarpImagePlan.compile(geometry(List.of(mapped, other))));
    }

    @Test
    void optimizedCompileDerivedReflectAndEditableVertexMatchReferencePixelForPixel() throws Exception {
        // Textured gradient surface + solid surface with non-identity factors
        var textured = source(0, true, List.of(.85d, .6d, .35d, 1d));
        var solid = source(1, false, List.of(.4d, .75d, .2d, 1d));
        var chartGeometry = SurfaceWarpLayerPlan.splitCharts(geometry(List.of(textured, solid)));

        // 1. Verify compileSources (compile) atlas pixels match reference material tile clamping
        var compiled = SurfaceWarpImagePlan.compile(chartGeometry);
        var actualAtlas = decodeArgb(compiled.png());
        var refTile0 = ImageIO.read(
                new ByteArrayInputStream(SurfaceBaseColorPlan.sourceMaterial(textured.texture(), textured.baseColor())
                        .png()));
        var refTile1 = ImageIO.read(
                new ByteArrayInputStream(SurfaceBaseColorPlan.sourceMaterial(solid.texture(), solid.baseColor())
                        .png()));
        int[] expectedAtlas = new int[compiled.width * compiled.height];
        var refTiles = List.of(refTile0, refTile1);
        for (int t = 0; t < refTiles.size(); t++) {
            var tile = refTiles.get(t);
            for (int y = 0; y < compiled.height; y++)
                for (int x = 0; x < 512; x++)
                    expectedAtlas[y * compiled.width + t * 512 + x] =
                            tile.getRGB(Math.min(x, tile.getWidth() - 1), Math.min(y, tile.getHeight() - 1));
            tile.flush();
        }
        assertArrayEquals(expectedAtlas, actualAtlas);

        // 2. Verify compileDerived matches baking from the decoded shared atlas BufferedImage
        var derived = SurfaceWarpImagePlan.compileDerived(chartGeometry);
        var atlasImage = ImageIO.read(new ByteArrayInputStream(compiled.png()));
        try {
            for (int i = 0; i < chartGeometry.meshes().size(); i++) {
                var plane =
                        SurfaceDerivedPlanePlan.compile(chartGeometry.meshes().get(i));
                var expectedDerived = SurfaceDerivedTexturePlan.bake(
                        plane, compiled.inputs.get(i).imageGeometry(), atlasImage);
                assertArrayEquals(
                        decodeArgb(expectedDerived.png()), decodeArgb(derived.png(derived.meshImages.get(i))));
            }
        } finally {
            atlasImage.flush();
        }

        // 3. Verify reflectVertically matches reference per-pixel vertical flip
        var reflected = SurfaceWarpImagePlan.reflectVertically(compiled);
        int[] expectedFlipped = new int[compiled.width * compiled.height];
        for (int y = 0; y < compiled.height; y++)
            for (int x = 0; x < compiled.width; x++)
                expectedFlipped[(compiled.height - 1 - y) * compiled.width + x] = expectedAtlas[y * compiled.width + x];
        assertArrayEquals(expectedFlipped, decodeArgb(reflected.png()));

        // 4. Verify compileEditableVertex (shared, reflected, and NEEDS_DERIVED_PLANE triangle)
        var editPositions = List.of(
                new SurfaceProjection.Vertex(0, 0, 0),
                new SurfaceProjection.Vertex(1, 0, 0),
                new SurfaceProjection.Vertex(0, 1, 0),
                new SurfaceProjection.Vertex(1, 0, 0),
                new SurfaceProjection.Vertex(1, 1, 0),
                new SurfaceProjection.Vertex(0, 1, 0),
                new SurfaceProjection.Vertex(2, 0, 0),
                new SurfaceProjection.Vertex(3, 0, 0),
                new SurfaceProjection.Vertex(2, 1, 0));
        var editUvs = List.of(
                new Point2(.125f, .125f),
                new Point2(.875f, .125f),
                new Point2(.125f, .875f),
                new Point2(.25f, .25f),
                new Point2(.25f, .75f),
                new Point2(.75f, .25f),
                // Collinear non-integer UVs -> zero-area UV triangle -> NEEDS_DERIVED_PLANE
                new Point2(.17f, .33f),
                new Point2(.83f, .33f),
                new Point2(.51f, .33f));
        var editSurface = new GlbSurfaceReader.Surface(
                0,
                0,
                0,
                0,
                editPositions,
                List.of(),
                editUvs,
                List.of(0, 1, 2, 3, 4, 5, 6, 7, 8),
                textured.baseColor(),
                false,
                false,
                textured.texture());
        var editSources = List.of(editSurface);
        var vertexPlan = SurfaceVertexPlan.compile(editSources, 512);
        var camera = SurfaceAutoCamera.fit(editSources, 512, 512, 400);
        var editable = SurfaceWarpImagePlan.compileEditableVertex(vertexPlan, camera, 1001);

        assertEquals(3, editable.images().imageCount());
        var sharedVertex = SurfaceWarpImagePlan.compileVertex(editable.geometry(), camera);
        var sharedImage = ImageIO.read(new ByteArrayInputStream(sharedVertex.png()));
        try {
            assertArrayEquals(
                    decodeArgb(sharedVertex.png()), decodeArgb(editable.images().png(0)));
            assertArrayEquals(
                    decodeArgb(
                            SurfaceWarpImagePlan.reflectVertically(sharedVertex).png()),
                    decodeArgb(editable.images().png(1)));
            int derivedGroup = -1;
            for (int i = 0; i < editable.provenance().groups().size(); i++) {
                if (editable.provenance().groups().get(i).plane()
                        == SurfaceNativeSourceWindingPlan.Plane.NEEDS_DERIVED_PLANE) {
                    derivedGroup = i;
                    break;
                }
            }
            assertTrue(derivedGroup >= 0, "expected a NEEDS_DERIVED_PLANE group");
            var corners = sharedVertex.inputs.get(derivedGroup).imageGeometry().positions();
            int[] expectedTriangle =
                    referenceBakeTriangle(sharedImage, corners, sharedVertex.width, sharedVertex.height, 4);
            int[] actualTriangle = decodeArgb(
                    editable.images().png(editable.images().meshImages.get(derivedGroup)));
            assertArrayEquals(expectedTriangle, actualTriangle);
        } finally {
            sharedImage.flush();
        }
    }

    private static int[] decodeArgb(byte[] png) throws Exception {
        var img = ImageIO.read(new ByteArrayInputStream(png));
        try {
            return img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
        } finally {
            img.flush();
        }
    }

    private static int[] referenceBakeTriangle(
            java.awt.image.BufferedImage source, List<Point2> corners, int width, int height, int border) {
        int[] out = new int[width * height];
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++) {
                double v = Math.max(0, Math.min(1, (x + .5 - border) / (width - 2d * border)));
                double w = Math.max(0, Math.min(1, (y + .5 - border) / (height - 2d * border)));
                if (v + w > 1) {
                    double sum = v + w;
                    v /= sum;
                    w /= sum;
                }
                double u = 1 - v - w;
                double sx = u * corners.get(0).x()
                        + v * corners.get(1).x()
                        + w * corners.get(2).x();
                double sy = u * corners.get(0).y()
                        + v * corners.get(1).y()
                        + w * corners.get(2).y();
                int argb = 0;
                for (int ch = 0; ch < 4; ch++) {
                    int shift = 24 - ch * 8;
                    double fx = sx - .5, fy = sy - .5;
                    int ix = (int) Math.floor(fx), iy = (int) Math.floor(fy);
                    double dx = fx - ix, dy = fy - iy;
                    double a = (source.getRGB(
                                            Math.max(0, Math.min(source.getWidth() - 1, ix)),
                                            Math.max(0, Math.min(source.getHeight() - 1, iy)))
                                    >>> shift)
                            & 255;
                    double b = (source.getRGB(
                                            Math.max(0, Math.min(source.getWidth() - 1, ix + 1)),
                                            Math.max(0, Math.min(source.getHeight() - 1, iy)))
                                    >>> shift)
                            & 255;
                    double c = (source.getRGB(
                                            Math.max(0, Math.min(source.getWidth() - 1, ix)),
                                            Math.max(0, Math.min(source.getHeight() - 1, iy + 1)))
                                    >>> shift)
                            & 255;
                    double d = (source.getRGB(
                                            Math.max(0, Math.min(source.getWidth() - 1, ix + 1)),
                                            Math.max(0, Math.min(source.getHeight() - 1, iy + 1)))
                                    >>> shift)
                            & 255;
                    double val = (a * (1 - dx) + b * dx) * (1 - dy) + (c * (1 - dx) + d * dx) * dy;
                    argb |= ((int) Math.rint(val)) << shift;
                }
                out[y * width + x] = argb;
            }
        return out;
    }
}
