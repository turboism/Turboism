package dev.turboism.plugin.mcp.domain.mesh.artmesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshResult;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class McpArtMeshGeometryDomainTest {

    @Test
    void delaunayTriangulatorBuildsValidCcwTrianglesAndRejectsCollinearInput() {
        final List<Point2> points = List.of(
                new Point2(0.0F, 0.0F),
                new Point2(10.0F, 0.0F),
                new Point2(10.0F, 10.0F),
                new Point2(0.0F, 10.0F),
                new Point2(5.0F, 5.0F));

        final List<Integer> indices = ConstrainedDelaunay.triangulate(points).triangleIndices();

        assertEquals(12, indices.size());
        for (int i = 0; i < indices.size(); i += 3) {
            final Point2 a = points.get(indices.get(i));
            final Point2 b = points.get(indices.get(i + 1));
            final Point2 c = points.get(indices.get(i + 2));
            final double cross = (b.x() - a.x()) * (c.y() - a.y()) - (b.y() - a.y()) * (c.x() - a.x());
            assertTrue(cross > 0.0, "Every Delaunay triangle must have positive CCW area");
        }
        assertTrue(ConstrainedDelaunay.triangulate(List.of(new Point2(0, 0), new Point2(1, 1), new Point2(2, 2)))
                .triangleIndices()
                .isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    void replaceGeometryAutoTriangulatesAndProjectsUvsWhenOmitted() {
        final ArtMeshGeometry initial = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(10, 0), new Point2(10, 10), new Point2(0, 10)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final FakeDrawable drawable = new FakeDrawable("ArtMeshSleeve", initial, true);
        final McpToolCatalog catalog = domainFor(List.of(drawable)).tools();

        final Map<String, Object> result = catalog.call(
                McpArtMeshGeometryDomain.REPLACE_GEOMETRY,
                Map.of(
                        "artMeshId",
                        "ArtMeshSleeve",
                        "positions",
                        List.of(
                                Map.of("x", 0, "y", 0),
                                Map.of("x", 10, "y", 0),
                                Map.of("x", 10, "y", 10),
                                Map.of("x", 0, "y", 10),
                                Map.of("x", 5, "y", 5))));

        final Map<String, Object> data = (Map<String, Object>) result.get("structuredContent");
        assertEquals(Boolean.TRUE, data.get("ok"));
        assertEquals(5, data.get("vertexCount"));
        assertEquals(4, data.get("triangleCount"));
        assertEquals(Boolean.TRUE, data.get("uvProjected"));
        assertEquals(Boolean.TRUE, data.get("autoTriangulated"));
        assertNotNull(drawable.replacedGeometry);
        assertEquals(12, drawable.replacedGeometry.triangleIndices().size());
        assertEquals(new Point2(0.5F, 0.5F), drawable.replacedGeometry.uvs().get(4));
    }

    @Test
    @SuppressWarnings("unchecked")
    void autoMeshInvokesNativeAutoGenerateMeshAndCountsSkippedTargets() {
        final ArtMeshGeometry quad = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(10, 0), new Point2(10, 10), new Point2(0, 10)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final FakeDrawable sleeve = new FakeDrawable("ArtMeshSleeve", quad, true);
        final FakeDrawable unbound = new FakeDrawable("ArtMeshUnbound", quad, false);
        final McpToolCatalog catalog = domainFor(List.of(sleeve, unbound)).tools();

        final Map<String, Object> result =
                catalog.call(McpArtMeshGeometryDomain.AUTO_MESH, Map.of("preset", "heavy", "applyToAll", true));
        final Map<String, Object> data = (Map<String, Object>) result.get("structuredContent");

        assertEquals(Boolean.TRUE, data.get("ok"));
        assertEquals("heavy", data.get("preset"));
        assertEquals(1, data.get("processedCount"));
        assertEquals(1, data.get("skippedCount"));
        assertEquals(List.of("heavy"), sleeve.autoMeshPresets);
        assertEquals(List.of("heavy"), unbound.autoMeshPresets);
        assertEquals(null, sleeve.replacedGeometry, "auto_mesh must use native autoGenerateMesh, not replaceGeometry");

        assertThrows(
                IllegalArgumentException.class,
                () -> catalog.call(
                        McpArtMeshGeometryDomain.AUTO_MESH, Map.of("columns", 6, "rows", 6, "applyToAll", true)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void replaceGeometryEnforcesConstrainedEdgesPolylinesAndConcaveDomainRings() {
        final ArtMeshGeometry initial = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(10, 0), new Point2(10, 10), new Point2(0, 10)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final FakeDrawable drawable = new FakeDrawable("ArtMeshHair", initial, true);
        final McpToolCatalog catalog = domainFor(List.of(drawable)).tools();

        // Concave U-shape polygon (indices 0..7) plus an interior crease vertex (index 8).
        final List<Map<String, Object>> positions = List.of(
                Map.of("x", 0, "y", 0),
                Map.of("x", 10, "y", 0),
                Map.of("x", 10, "y", 10),
                Map.of("x", 7, "y", 10),
                Map.of("x", 7, "y", 4),
                Map.of("x", 3, "y", 4),
                Map.of("x", 3, "y", 10),
                Map.of("x", 0, "y", 10),
                Map.of("x", 5, "y", 2));
        final Map<String, Object> result = catalog.call(
                McpArtMeshGeometryDomain.REPLACE_GEOMETRY,
                Map.of(
                        "artMeshId",
                        "ArtMeshHair",
                        "positions",
                        positions,
                        "constrainedEdges",
                        List.of(List.of(0, 8)),
                        "polylines",
                        List.of(List.of(8, 4, 2)),
                        "domainRings",
                        List.of(List.of(0, 1, 2, 3, 4, 5, 6, 7))));

        final Map<String, Object> data = (Map<String, Object>) result.get("structuredContent");
        assertEquals(Boolean.TRUE, data.get("ok"));
        assertEquals(Boolean.TRUE, data.get("autoTriangulated"));
        assertEquals(1, data.get("domainRingCount"));
        assertEquals(11, data.get("constrainedEdgeCount"));

        final List<Integer> tris = drawable.replacedGeometry.triangleIndices();
        final Set<String> edges = new HashSet<>();
        for (int i = 0; i < tris.size(); i += 3) {
            final int a = tris.get(i);
            final int b = tris.get(i + 1);
            final int c = tris.get(i + 2);
            edges.add(Math.min(a, b) + ":" + Math.max(a, b));
            edges.add(Math.min(b, c) + ":" + Math.max(b, c));
            edges.add(Math.min(c, a) + ":" + Math.max(c, a));
        }
        assertTrue(edges.contains("0:8"), "Explicit constrained edge must be present");
        assertTrue(edges.contains("4:8"), "First polyline segment must be present");
        assertTrue(edges.contains("2:4"), "Second polyline segment must be present");
        assertTrue(!edges.contains("3:6"), "Concave notch bridging edge must be clipped by domainRings");

        final Map<String, Object> conflict = catalog.call(
                McpArtMeshGeometryDomain.REPLACE_GEOMETRY,
                Map.of(
                        "artMeshId",
                        "ArtMeshHair",
                        "positions",
                        List.of(Map.of("x", 0, "y", 0), Map.of("x", 10, "y", 0), Map.of("x", 0, "y", 10)),
                        "triangleIndices",
                        List.of(0, 1, 2),
                        "constrainedEdges",
                        List.of(List.of(0, 1))));
        final Map<String, Object> conflictData = (Map<String, Object>) conflict.get("structuredContent");
        assertEquals(Boolean.FALSE, conflictData.get("ok"));
        assertEquals("INVALID_ARGUMENT", conflictData.get("error"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void inspectTextureReturnsPngAffinesAndAlphaContoursAndHandlesMissingTexture() throws Exception {
        final ArtMeshGeometry quad = new ArtMeshGeometry(
                List.of(new Point2(100, 200), new Point2(164, 200), new Point2(164, 264), new Point2(100, 264)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final int size = 64;
        final int[] argb = new int[size * size];
        for (int y = 8; y < 56; y++) {
            for (int x = 8; x < 56; x++) {
                final boolean insideHole = x >= 24 && x < 40 && y >= 24 && y < 40;
                argb[y * size + x] = insideHole ? 0x00000000 : 0xFFFF3366;
            }
        }
        final TexturePixels pixels = new TexturePixels(size, size, argb);
        final FakeDrawable textured = new FakeDrawable("ArtMeshRing", quad, true, pixels);
        final FakeDrawable untextured = new FakeDrawable("ArtMeshEmpty", quad, false, null);
        final McpToolCatalog catalog = domainFor(List.of(textured, untextured)).tools();

        final Map<String, Object> result = catalog.call(
                McpArtMeshGeometryDomain.INSPECT_TEXTURE,
                Map.of("artMeshId", "ArtMeshRing", "overlayMesh", true, "includeContours", true));
        final Map<String, Object> data = (Map<String, Object>) result.get("structuredContent");
        assertEquals(Boolean.TRUE, data.get("ok"));
        assertEquals(size, data.get("textureWidth"));
        assertEquals(size, data.get("textureHeight"));
        assertEquals(Boolean.TRUE, data.get("overlayMesh"));

        final List<Map<String, Object>> content = (List<Map<String, Object>>) result.get("content");
        assertEquals(2, content.size());
        assertEquals("image", content.get(1).get("type"));
        assertEquals("image/png", content.get(1).get("mimeType"));
        final byte[] pngBytes =
                Base64.getDecoder().decode((String) content.get(1).get("data"));
        assertNotNull(ImageIO.read(new ByteArrayInputStream(pngBytes)));

        final Map<String, Object> opaqueCanvas = (Map<String, Object>) data.get("opaqueBoundsCanvas");
        assertEquals(108.0, ((Number) opaqueCanvas.get("minX")).doubleValue(), 0.5);
        assertEquals(208.0, ((Number) opaqueCanvas.get("minY")).doubleValue(), 0.5);
        assertEquals(156.0, ((Number) opaqueCanvas.get("maxX")).doubleValue(), 0.5);
        assertEquals(256.0, ((Number) opaqueCanvas.get("maxY")).doubleValue(), 0.5);

        final List<Map<String, Object>> contours = (List<Map<String, Object>>) data.get("contours");
        assertEquals(2, contours.size());
        assertEquals("outer", contours.get(0).get("kind"));
        assertEquals("hole", contours.get(1).get("kind"));

        final Map<String, Object> missing =
                catalog.call(McpArtMeshGeometryDomain.INSPECT_TEXTURE, Map.of("artMeshId", "ArtMeshEmpty"));
        final Map<String, Object> missingData = (Map<String, Object>) missing.get("structuredContent");
        assertEquals(Boolean.FALSE, missingData.get("ok"));
        assertEquals("TEXTURE_UNAVAILABLE", missingData.get("error"));

        // Regression: small atlas tile on large canvas coordinates (|det(canvasToUv)| ~ 1e-7) must remain invertible.
        final ArtMeshGeometry largeCanvasTile = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(200, 0), new Point2(200, 300), new Point2(0, 300)),
                List.of(
                        new Point2(0.1F, 0.1F),
                        new Point2(0.23F, 0.1F),
                        new Point2(0.23F, 0.35F),
                        new Point2(0.1F, 0.35F)),
                List.of(0, 1, 2, 0, 2, 3));
        final FakeDrawable atlasTile = new FakeDrawable("ArtMeshAtlasTile", largeCanvasTile, true, pixels);
        final Map<String, Object> tileResult = domainFor(List.of(atlasTile))
                .tools()
                .call(McpArtMeshGeometryDomain.INSPECT_TEXTURE, Map.of("artMeshId", "ArtMeshAtlasTile"));
        final Map<String, Object> tileData = (Map<String, Object>) tileResult.get("structuredContent");
        assertEquals(Boolean.TRUE, tileData.get("ok"));
    }

    @Test
    void inspectTextureFallsBackToCleanSimpleRingWhenSimplificationSelfIntersects() {
        final int size = 64;
        final ArtMeshGeometry quad = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(size, 0), new Point2(size, size), new Point2(0, size)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final int[] argb = new int[size * size];
        // Tight rectangular spiral: aggressive Douglas-Peucker simplification cuts across adjacent arms
        // and self-intersects, triggering ContourTracer's fallback to the clean unsimplified ring.
        fillRect(argb, size, 4, 4, 60, 7);
        fillRect(argb, size, 57, 4, 60, 60);
        fillRect(argb, size, 4, 57, 60, 60);
        fillRect(argb, size, 4, 12, 7, 60);
        fillRect(argb, size, 4, 12, 52, 15);
        fillRect(argb, size, 49, 12, 52, 52);
        fillRect(argb, size, 12, 49, 52, 52);
        fillRect(argb, size, 12, 20, 15, 52);
        fillRect(argb, size, 12, 20, 44, 23);

        final TexturePixels pixels = new TexturePixels(size, size, argb);
        final McpArtMeshTextureInspector.Options options = new McpArtMeshTextureInspector.Options(
                McpArtMeshTextureInspector.DEFAULT_IMAGE_DIMENSION,
                0,
                true,
                false,
                true,
                McpArtMeshTextureInspector.DEFAULT_ALPHA_THRESHOLD,
                12.0);

        final McpArtMeshTextureInspector.InspectionResult result =
                McpArtMeshTextureInspector.inspect(quad, pixels, options);

        assertEquals(1, result.contours().size());
        final McpArtMeshTextureInspector.Contour contour = result.contours().get(0);
        assertEquals("outer", contour.kind());
        final List<Point2> imagePoints = contour.imagePoints();
        assertTrue(imagePoints.size() >= 16, "Expected fallback to unsimplified cleaned spiral ring");
        assertEquals(imagePoints.size(), contour.canvasPoints().size());
        assertSimplePolygon(imagePoints);
        assertThrows(UnsupportedOperationException.class, () -> imagePoints.add(new Point2(0.0F, 0.0F)));
    }

    private static void fillRect(
            final int[] argb, final int stride, final int x0, final int y0, final int x1, final int y1) {
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                argb[y * stride + x] = 0xFFFF3366;
            }
        }
    }

    private static void assertSimplePolygon(final List<Point2> ring) {
        final int n = ring.size();
        assertTrue(n >= 3, "Polygon must have at least 3 vertices");
        for (int i = 0; i < n; i++) {
            final Point2 a = ring.get(i);
            final Point2 b = ring.get((i + 1) % n);
            for (int j = i + 2; j < n; j++) {
                if (i == 0 && j == n - 1) {
                    continue;
                }
                final Point2 c = ring.get(j);
                final Point2 d = ring.get((j + 1) % n);
                assertTrue(
                        !segmentsProperlyIntersect(a, b, c, d),
                        "Contour ring must not self-intersect between edges " + i + " and " + j);
            }
        }
    }

    private static boolean segmentsProperlyIntersect(final Point2 a, final Point2 b, final Point2 c, final Point2 d) {
        final double eps = 1.0e-6;
        final double o1 = cross2d(a, b, c);
        final double o2 = cross2d(a, b, d);
        final double o3 = cross2d(c, d, a);
        final double o4 = cross2d(c, d, b);
        return ((o1 > eps && o2 < -eps) || (o1 < -eps && o2 > eps))
                && ((o3 > eps && o4 < -eps) || (o3 < -eps && o4 > eps));
    }

    private static double cross2d(final Point2 a, final Point2 b, final Point2 c) {
        return (double) (b.x() - a.x()) * (c.y() - a.y()) - (double) (b.y() - a.y()) * (c.x() - a.x());
    }

    @Test
    @SuppressWarnings("unchecked")
    void inspectSilhouetteResolvesSelectionReturnsBodyOverviewAndValidatesOutputSchema() throws Exception {
        final TexturePixels flowerTex = syntheticFlowerTexture(160);
        final ArtMeshGeometry quad = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(160, 0), new Point2(160, 160), new Point2(0, 160)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final FakeDrawable flower = new FakeDrawable("ArtMeshFlower", quad, true, flowerTex);
        final SelectionQueryService selection = selectionOf("ArtMeshFlower");
        final McpToolCatalog catalog =
                domainFor(List.of(flower), selection, null).tools();

        // Omit artMeshId -> resolves from current Editor selection and includes full-body overview.
        final Map<String, Object> response = catalog.call(
                McpArtMeshGeometryDomain.INSPECT_SILHOUETTE,
                Map.of("includeBodyOverview", true, "overlayCurrentMesh", true));
        final Map<String, Object> data = (Map<String, Object>) response.get("structuredContent");
        assertEquals(Boolean.TRUE, data.get("ok"));
        assertEquals("ArtMeshFlower", data.get("artMeshId"));
        assertEquals(Boolean.TRUE, data.get("selectionResolved"));
        assertEquals(List.of("ArtMeshFlower"), data.get("selectedArtMeshIds"));
        assertEquals(Boolean.TRUE, data.get("bodyOverviewIncluded"));
        assertNotNull(data.get("bodyLocationNormalized"));

        final List<Map<String, Object>> content = (List<Map<String, Object>>) response.get("content");
        assertEquals(3, content.size(), "Expected JSON text + cropped silhouette PNG + body overview PNG");
        assertEquals("image", content.get(1).get("type"));
        assertEquals("image", content.get(2).get("type"));
        assertNotNull(ImageIO.read(new ByteArrayInputStream(
                Base64.getDecoder().decode((String) content.get(1).get("data")))));
        assertNotNull(ImageIO.read(new ByteArrayInputStream(
                Base64.getDecoder().decode((String) content.get(2).get("data")))));

        final Map<String, Object> outputSchema = outputSchemaFor(catalog, McpArtMeshGeometryDomain.INSPECT_SILHOUETTE);
        assertTrue(
                McpJsonSchema.validates(data, outputSchema),
                "inspect_silhouette output must satisfy outputSchema: " + McpJsonSchema.explain(data, outputSchema));

        // Empty selection fails cleanly with NO_SELECTION.
        final McpToolCatalog emptySelCatalog =
                domainFor(List.of(flower), selectionOf(), null).tools();
        final Map<String, Object> noSel = (Map<String, Object>) emptySelCatalog
                .call(McpArtMeshGeometryDomain.INSPECT_SILHOUETTE, Map.of())
                .get("structuredContent");
        assertEquals(Boolean.FALSE, noSel.get("ok"));
        assertEquals("NO_SELECTION", noSel.get("error"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void applyDeclarativeSupportsDryRunRejectsInvalidRecipeAndCommitsUndoably() {
        final TexturePixels flowerTex = syntheticFlowerTexture(160);
        final ArtMeshGeometry initial = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(160, 0), new Point2(160, 160), new Point2(0, 160)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final FakeDrawable flower = new FakeDrawable("ArtMeshFlower", initial, true, flowerTex);
        final UndoableTransactionHarness harness = new UndoableTransactionHarness(flower);
        final McpToolCatalog catalog = domainFor(List.of(flower), SelectionQueryService.unavailable(), harness)
                .tools();
        final Map<String, Object> outputSchema = outputSchemaFor(catalog, McpArtMeshGeometryDomain.APPLY_DECLARATIVE);

        final Map<String, Object> recipe = Map.of(
                "schema_version",
                1,
                "topology",
                "concentric_radial",
                "outer_margin_px",
                2.0,
                "concentric_radial",
                Map.of("ring_ratios", List.of(0.32, 0.65, 0.85)));

        // Dry run validates and reports metrics without mutating drawable or opening a transaction.
        final Map<String, Object> dryRes = catalog.call(
                McpArtMeshGeometryDomain.APPLY_DECLARATIVE,
                Map.of("artMeshId", "ArtMeshFlower", "recipe", recipe, "dry_run", true));
        final Map<String, Object> dryData = (Map<String, Object>) dryRes.get("structuredContent");
        assertEquals(Boolean.TRUE, dryData.get("ok"));
        assertEquals(Boolean.TRUE, dryData.get("dry_run"));
        assertEquals(Boolean.FALSE, dryData.get("applied"));
        assertEquals("DRY_RUN", dryData.get("transactionStatus"));
        assertEquals(0, harness.commitCount.get());
        assertEquals(null, flower.replacedGeometry);
        assertTrue(
                McpJsonSchema.validates(dryData, outputSchema),
                "dry_run output must satisfy outputSchema: " + McpJsonSchema.explain(dryData, outputSchema));

        // Invalid recipe (unknown field / non-ascending ring ratios) is rejected without mutation.
        final Map<String, Object> badRes = catalog.call(
                McpArtMeshGeometryDomain.APPLY_DECLARATIVE,
                Map.of(
                        "artMeshId",
                        "ArtMeshFlower",
                        "recipe",
                        Map.of(
                                "schema_version",
                                1,
                                "topology",
                                "concentric_radial",
                                "concentric_radial",
                                Map.of("ring_ratios", List.of(0.8, 0.3)))));
        final Map<String, Object> badData = (Map<String, Object>) badRes.get("structuredContent");
        assertEquals(Boolean.FALSE, badData.get("ok"));
        assertEquals("INVALID_ARGUMENT", badData.get("error"));
        assertEquals(0, harness.commitCount.get());
        assertTrue(
                McpJsonSchema.validates(badData, outputSchema),
                "error output must satisfy outputSchema: " + McpJsonSchema.explain(badData, outputSchema));

        // Commit runs inside one transaction and supports exact Undo / Redo restoration.
        final Map<String, Object> applyRes = catalog.call(
                McpArtMeshGeometryDomain.APPLY_DECLARATIVE,
                Map.of("artMeshId", "ArtMeshFlower", "recipe", recipe, "dry_run", false));
        final Map<String, Object> applyData = (Map<String, Object>) applyRes.get("structuredContent");
        assertEquals(Boolean.TRUE, applyData.get("ok"));
        assertEquals(Boolean.FALSE, applyData.get("dry_run"));
        assertEquals(Boolean.TRUE, applyData.get("applied"));
        assertEquals("COMMITTED", applyData.get("transactionStatus"));
        assertNotNull(applyData.get("historyEntryId"));
        assertEquals(1, harness.commitCount.get());
        assertNotNull(flower.replacedGeometry);
        assertTrue(
                McpJsonSchema.validates(applyData, outputSchema),
                "commit output must satisfy outputSchema: " + McpJsonSchema.explain(applyData, outputSchema));

        final ArtMeshGeometry committedGeometry = flower.geometry;
        harness.undo();
        assertEquals(initial, flower.geometry, "Undo must restore pre-edit ArtMesh geometry verbatim");
        harness.redo();
        assertEquals(committedGeometry, flower.geometry, "Redo must restore post-edit declarative geometry verbatim");
    }

    @Test
    @SuppressWarnings("unchecked")
    void applyDeclarativeFailsClosedOnUnsupportedHostOrUnavailableTransactions() {
        final TexturePixels flowerTex = syntheticFlowerTexture(160);
        final ArtMeshGeometry initial = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(160, 0), new Point2(160, 160), new Point2(0, 160)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final Map<String, Object> recipe = Map.of("schema_version", 1, "topology", "contour_offset_grid");

        // Case 1: AuthoringTransactionService unavailable (e.g. unverified / legacy Cubism 5.0.00-5.0.06).
        final FakeDrawable drawable1 = new FakeDrawable("ArtMeshLegacy", initial, true, flowerTex);
        final McpToolCatalog unavailableTxCatalog = domainFor(
                        List.of(drawable1),
                        SelectionQueryService.unavailable(),
                        AuthoringTransactionService.unavailable())
                .tools();
        final Map<String, Object> res1 = (Map<String, Object>) unavailableTxCatalog
                .call(
                        McpArtMeshGeometryDomain.APPLY_DECLARATIVE,
                        Map.of("artMeshId", "ArtMeshLegacy", "recipe", recipe))
                .get("structuredContent");
        assertEquals(Boolean.FALSE, res1.get("ok"));
        assertEquals("UNAVAILABLE", res1.get("error"));
        assertEquals(Boolean.FALSE, res1.get("applied"));
        assertEquals(null, drawable1.replacedGeometry, "Fail-closed host must never mutate drawable");

        // Case 2: Drawable.replaceGeometry throws UnsupportedOperationException on unsupported host.
        final FakeDrawable drawable2 = new FakeDrawable("ArtMeshReadOnly", initial, true, flowerTex, true);
        final McpToolCatalog readOnlyCatalog = domainFor(List.of(drawable2)).tools();
        final Map<String, Object> res2 = (Map<String, Object>) readOnlyCatalog
                .call(
                        McpArtMeshGeometryDomain.APPLY_DECLARATIVE,
                        Map.of("artMeshId", "ArtMeshReadOnly", "recipe", recipe))
                .get("structuredContent");
        assertEquals(Boolean.FALSE, res2.get("ok"));
        assertEquals("UNAVAILABLE", res2.get("error"));
        assertEquals(Boolean.FALSE, res2.get("applied"));
        assertEquals(initial, drawable2.geometry);
    }

    @Test
    @SuppressWarnings("unchecked")
    void applyDeclarativeSolvesInSourceBasePositionSpaceInsteadOfCurrentKeyform() {
        final TexturePixels flowerTex = syntheticFlowerTexture(160);
        final List<Point2> uvs = List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1));
        final List<Integer> indices = List.of(0, 1, 2, 0, 2, 3);
        final ArtMeshGeometry current = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(160, 0), new Point2(160, 160), new Point2(0, 160)), uvs, indices);
        final ArtMeshGeometry source = new ArtMeshGeometry(
                List.of(new Point2(1000, 500), new Point2(1160, 500), new Point2(1160, 660), new Point2(1000, 660)),
                uvs,
                indices);
        final FakeDrawable flower = new FakeDrawable("ArtMeshFlower", current, source, true, flowerTex, false);
        final McpToolCatalog catalog = domainFor(List.of(flower)).tools();

        final Map<String, Object> result = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.APPLY_DECLARATIVE,
                        Map.of(
                                "artMeshId",
                                "ArtMeshFlower",
                                "recipe",
                                Map.of("schema_version", 1, "topology", "concentric_radial"),
                                "dry_run",
                                false))
                .get("structuredContent");

        assertEquals(Boolean.TRUE, result.get("ok"));
        assertEquals(Boolean.TRUE, result.get("applied"));
        assertNotNull(flower.replacedGeometry);
        final List<Point2> positions = flower.replacedGeometry.positions();
        final double minX = positions.stream().mapToDouble(Point2::x).min().orElseThrow();
        final double maxX = positions.stream().mapToDouble(Point2::x).max().orElseThrow();
        final double minY = positions.stream().mapToDouble(Point2::y).min().orElseThrow();
        final double maxY = positions.stream().mapToDouble(Point2::y).max().orElseThrow();
        assertTrue(
                minX > 900.0 && maxX < 1260.0 && minY > 400.0 && maxY < 760.0,
                "solved positions must stay in source base space, got [" + minX + "," + minY + ".." + maxX + "," + maxY
                        + "]");
    }

    @Test
    @SuppressWarnings("unchecked")
    void inspectAndApplyDeclarativeSupportMultiSelectionBatchItemsAndApplyToAll() {
        final ArtMeshGeometry quad = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(160, 0), new Point2(160, 160), new Point2(0, 160)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final FakeDrawable flower = new FakeDrawable("ArtMeshFlower", quad, true, syntheticFlowerTexture(160));
        final FakeDrawable ribbon = new FakeDrawable("ArtMeshRibbon", quad, true, syntheticRibbonTexture(160));
        final FakeDrawable unbound = new FakeDrawable("ArtMeshNoTex", quad, false, null);
        final FakeDrawable blankAlpha = new FakeDrawable(
                "ArtMeshBlankAlpha", quad, true, new TexturePixels(64, 64, new int[64 * 64], new double[] {
                    64, 0, 0, 0, 64, 0
                }));

        // Multi-selection inspect_silhouette({}) returns BOTH selected ArtMeshes + 2 PNGs + valid outputSchema.
        final SelectionQueryService multiSel = selectionOf("ArtMeshFlower", "ArtMeshRibbon");
        final McpToolCatalog catalog = domainFor(List.of(flower, ribbon, unbound, blankAlpha), multiSel, null)
                .tools();
        final Map<String, Object> inspectSchema = outputSchemaFor(catalog, McpArtMeshGeometryDomain.INSPECT_SILHOUETTE);
        final Map<String, Object> applySchema = outputSchemaFor(catalog, McpArtMeshGeometryDomain.APPLY_DECLARATIVE);

        final Map<String, Object> selInspect =
                catalog.call(McpArtMeshGeometryDomain.INSPECT_SILHOUETTE, Map.of("includeBodyOverview", true));
        final Map<String, Object> selData = (Map<String, Object>) selInspect.get("structuredContent");
        assertEquals(Boolean.TRUE, selData.get("ok"));
        assertEquals(Boolean.TRUE, selData.get("selectionResolved"));
        assertEquals(2, selData.get("inspectedCount"));
        assertEquals(0, selData.get("skippedCount"));
        assertEquals(List.of("ArtMeshFlower", "ArtMeshRibbon"), selData.get("selectedArtMeshIds"));
        assertEquals(Boolean.TRUE, selData.get("bodyOverviewIncluded"));
        final List<Map<String, Object>> selContent = (List<Map<String, Object>>) selInspect.get("content");
        assertEquals(4, selContent.size(), "Expected JSON + 2 silhouette PNGs + 1 body overview PNG");
        assertTrue(
                McpJsonSchema.validates(selData, inspectSchema),
                "multi-selection inspect must satisfy outputSchema: " + McpJsonSchema.explain(selData, inspectSchema));

        // apply_declarative with useSelection=true (omitting recipe) auto-derives semantic primitives for each selected
        // mesh.
        final Map<String, Object> selApply = (Map<String, Object>)
                catalog.call(McpArtMeshGeometryDomain.APPLY_DECLARATIVE, Map.of("useSelection", true, "dry_run", false))
                        .get("structuredContent");
        assertEquals(Boolean.TRUE, selApply.get("ok"));
        assertEquals(Boolean.TRUE, selApply.get("applied"));
        assertEquals(2, selApply.get("processedCount"));
        assertEquals(0, selApply.get("skippedCount"));
        assertNotNull(flower.replacedGeometry);
        assertNotNull(ribbon.replacedGeometry);
        assertEquals(null, unbound.replacedGeometry, "Unselected mesh must remain untouched");
        assertTrue(
                McpJsonSchema.validates(selApply, applySchema),
                "useSelection apply must satisfy outputSchema: " + McpJsonSchema.explain(selApply, applySchema));

        // apply_declarative with explicit items[] applies heterogeneous recipes in one single transaction.
        final FakeDrawable flower2 = new FakeDrawable("ArtMeshFlower", quad, true, syntheticFlowerTexture(160));
        final FakeDrawable ribbon2 = new FakeDrawable("ArtMeshRibbon", quad, true, syntheticRibbonTexture(160));
        final UndoableTransactionHarness batchHarness = new UndoableTransactionHarness(flower2);
        final McpToolCatalog batchCatalog = domainFor(
                        List.of(flower2, ribbon2, unbound, blankAlpha), multiSel, batchHarness)
                .tools();
        final Map<String, Object> itemsApply = (Map<String, Object>) batchCatalog
                .call(
                        McpArtMeshGeometryDomain.APPLY_DECLARATIVE,
                        Map.of(
                                "items",
                                List.of(
                                        Map.of(
                                                "artMeshId",
                                                "ArtMeshFlower",
                                                "recipe",
                                                Map.of("schema_version", 1, "topology", "concentric_radial")),
                                        Map.of(
                                                "artMeshId",
                                                "ArtMeshRibbon",
                                                "recipe",
                                                Map.of("schema_version", 1, "topology", "medial_axis_strip"))),
                                "dry_run",
                                false))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, itemsApply.get("ok"));
        assertEquals(2, itemsApply.get("processedCount"));
        assertEquals(1, batchHarness.commitCount.get(), "Batch items <= 32 must commit in ONE single Undo transaction");
        assertTrue(
                McpJsonSchema.validates(itemsApply, applySchema),
                "items apply must satisfy outputSchema: " + McpJsonSchema.explain(itemsApply, applySchema));

        // applyToAll=true inspects and meshes all textured ArtMeshes while cleanly skipping textureless and blank ones.
        final Map<String, Object> allInspect = (Map<String, Object>)
                catalog.call(McpArtMeshGeometryDomain.INSPECT_SILHOUETTE, Map.of("applyToAll", true, "maxImages", 0))
                        .get("structuredContent");
        assertEquals(Boolean.TRUE, allInspect.get("ok"));
        assertEquals(4, allInspect.get("totalTargetCount"));
        assertEquals(2, allInspect.get("inspectedCount"));
        assertEquals(2, allInspect.get("skippedCount"));
        assertTrue(
                McpJsonSchema.validates(allInspect, inspectSchema),
                "applyToAll inspect must satisfy outputSchema: " + McpJsonSchema.explain(allInspect, inspectSchema));

        final Map<String, Object> allApplyDry = (Map<String, Object>) batchCatalog
                .call(McpArtMeshGeometryDomain.APPLY_DECLARATIVE, Map.of("applyToAll", true, "dry_run", true))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, allApplyDry.get("ok"));
        assertEquals(Boolean.FALSE, allApplyDry.get("applied"));
        assertEquals(2, allApplyDry.get("processedCount"));
        assertEquals(2, allApplyDry.get("skippedCount"));
        assertEquals(0, allApplyDry.get("failedCount"));
        assertTrue(
                McpJsonSchema.validates(allApplyDry, applySchema),
                "applyToAll dry_run must satisfy outputSchema: " + McpJsonSchema.explain(allApplyDry, applySchema));
    }

    @Test
    @SuppressWarnings("unchecked")
    void inspectAndApplyDeclarativeResolveUntypedModelObjectSelectionFromHost() {
        final ArtMeshGeometry quad = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(160, 0), new Point2(160, 160), new Point2(0, 160)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final FakeDrawable flower = new FakeDrawable("ArtMeshFlower", quad, true, syntheticFlowerTexture(160));
        final FakeDrawable ribbon = new FakeDrawable("ArtMeshRibbon", quad, true, syntheticRibbonTexture(160));

        // Simulate Cubism 5.3.04 host selection: IDs appear only in selectedModelObjectIds, while typed lists stay
        // empty.
        final SelectionQueryService hostShapedSelection = new SelectionQueryService() {
            @Override
            public SelectionSummary currentSelection() {
                return new SelectionSummary(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(new ModelObjectId("ArtMeshFlower")));
            }

            @Override
            public List<ModelObjectId> selectedIds(final HierarchyNode.Kind kind) {
                return kind == HierarchyNode.Kind.PART ? List.of(new ModelObjectId("ArtMeshFlower")) : List.of();
            }
        };
        final McpToolCatalog catalog =
                domainFor(List.of(flower, ribbon), hostShapedSelection, null).tools();
        final Map<String, Object> inspected =
                (Map<String, Object>) catalog.call(McpArtMeshGeometryDomain.INSPECT_SILHOUETTE, Map.of())
                        .get("structuredContent");
        assertEquals(Boolean.TRUE, inspected.get("ok"));
        assertEquals(Boolean.TRUE, inspected.get("selectionResolved"));
        assertEquals("ArtMeshFlower", inspected.get("artMeshId"));
        assertEquals(List.of("ArtMeshFlower"), inspected.get("selectedArtMeshIds"));

        final Map<String, Object> applied = (Map<String, Object>)
                catalog.call(McpArtMeshGeometryDomain.APPLY_DECLARATIVE, Map.of("useSelection", true, "dry_run", false))
                        .get("structuredContent");
        assertEquals(Boolean.TRUE, applied.get("ok"));
        assertEquals(Boolean.TRUE, applied.get("applied"));
        assertEquals(1, applied.get("processedCount"));
        assertNotNull(flower.replacedGeometry);
        assertEquals(null, ribbon.replacedGeometry);
    }

    private static TexturePixels syntheticRibbonTexture(final int size) {
        final int[] argb = new int[size * size];
        final double cx = size * 0.5;
        final double cy = size * 0.5;
        final double rad = Math.toRadians(52.0);
        final double cos = Math.cos(rad);
        final double sin = Math.sin(rad);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                final double dx = (x + 0.5) - cx;
                final double dy = (y + 0.5) - cy;
                final double u = dx * cos + dy * sin;
                final double v = -dx * sin + dy * cos;
                if (Math.abs(u) <= size * 0.38 && Math.abs(v - 12.0 * Math.sin(u * 0.05)) <= 10.0) {
                    argb[y * size + x] = 0xFF64B5F6;
                }
            }
        }
        return new TexturePixels(size, size, argb, new double[] {size, 0.0, 0.0, 0.0, size, 0.0});
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> outputSchemaFor(final McpToolCatalog catalog, final String toolName) {
        for (final Map<String, Object> def : catalog.definitions()) {
            if (toolName.equals(def.get("name"))) {
                return (Map<String, Object>) def.get("outputSchema");
            }
        }
        throw new AssertionError("Missing tool definition: " + toolName);
    }

    private static TexturePixels syntheticFlowerTexture(final int size) {
        final int[] argb = new int[size * size];
        final double cx = size * 0.5;
        final double cy = size * 0.5;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                final double dx = (x + 0.5) - cx;
                final double dy = (y + 0.5) - cy;
                final double r = Math.hypot(dx, dy);
                final double theta = Math.atan2(dy, dx);
                final double boundary = size * (0.20 + 0.20 * Math.pow(0.5 + 0.5 * Math.cos(10 * theta), 1.5));
                if (r <= boundary) {
                    argb[y * size + x] = 0xFFFF80AB;
                }
            }
        }
        return new TexturePixels(size, size, argb, new double[] {size, 0.0, 0.0, 0.0, size, 0.0});
    }

    private static SelectionQueryService selectionOf(final String... artMeshIds) {
        final List<ModelObjectId> ids = new ArrayList<>();
        for (final String id : artMeshIds) {
            ids.add(new ModelObjectId(id));
        }
        return new SelectionQueryService() {
            @Override
            public SelectionSummary currentSelection() {
                return SelectionSummary.empty();
            }

            @Override
            public List<ModelObjectId> selectedIds(final HierarchyNode.Kind kind) {
                return kind == HierarchyNode.Kind.ART_MESH ? List.copyOf(ids) : List.of();
            }
        };
    }

    @Test
    @SuppressWarnings("unchecked")
    void inspectSilhouetteSharesSingleTextureBatchWithBodyOverviewAndMatchesFallbackPixels() {
        final ArtMeshGeometry quadA = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(10, 0), new Point2(10, 10), new Point2(0, 10)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final ArtMeshGeometry quadB = new ArtMeshGeometry(
                List.of(new Point2(12, 0), new Point2(22, 0), new Point2(22, 10), new Point2(12, 10)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final ArtMeshGeometry quadC = new ArtMeshGeometry(
                List.of(new Point2(24, 0), new Point2(34, 0), new Point2(34, 10), new Point2(24, 10)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final TexturePixels atlas0 = syntheticFlowerTexture(64);
        final TexturePixels atlas1 = syntheticFlowerTexture(64);

        final FakeDrawable dedupTarget = new FakeDrawable("ArtMeshTarget", quadA, true, atlas0);
        final FakeDrawable dedupBodyShared = new FakeDrawable("ArtMeshBodyShared", quadB, true, atlas0);
        final FakeDrawable dedupBodyOther = new FakeDrawable("ArtMeshBodyOther", quadC, true, atlas1);
        final Map<String, String> atlasByMesh = Map.of(
                "ArtMeshTarget", "atlas-0",
                "ArtMeshBodyShared", "atlas-0",
                "ArtMeshBodyOther", "atlas-1");
        final McpToolCatalog dedupCatalog = domainFor(
                        List.of(dedupTarget, dedupBodyShared, dedupBodyOther),
                        SelectionQueryService.unavailable(),
                        null,
                        atlasByMesh)
                .tools();

        final FakeDrawable fallbackTarget = new FakeDrawable("ArtMeshTarget", quadA, true, atlas0);
        final FakeDrawable fallbackBodyShared = new FakeDrawable("ArtMeshBodyShared", quadB, true, atlas0);
        final FakeDrawable fallbackBodyOther = new FakeDrawable("ArtMeshBodyOther", quadC, true, atlas1);
        final McpToolCatalog fallbackCatalog = domainFor(
                        List.of(fallbackTarget, fallbackBodyShared, fallbackBodyOther),
                        SelectionQueryService.unavailable(),
                        null,
                        null)
                .tools();

        final Map<String, Object> args = Map.of("artMeshId", "ArtMeshTarget", "includeBodyOverview", true);
        final Map<String, Object> dedupResult = dedupCatalog.call(McpArtMeshGeometryDomain.INSPECT_SILHOUETTE, args);
        final Map<String, Object> fallbackResult =
                fallbackCatalog.call(McpArtMeshGeometryDomain.INSPECT_SILHOUETTE, args);

        final Map<String, Object> dedupData = (Map<String, Object>) dedupResult.get("structuredContent");
        assertEquals(Boolean.TRUE, dedupData.get("ok"), dedupResult::toString);
        assertEquals(
                1,
                dedupTarget.textureReads.get() + dedupBodyShared.textureReads.get(),
                "shared atlas-0 must be read once across both target silhouette and body overview");
        assertEquals(1, dedupBodyOther.textureReads.get(), "distinct atlas-1 must be read once");

        final List<Map<String, Object>> dedupContent = (List<Map<String, Object>>) dedupResult.get("content");
        final List<Map<String, Object>> fallbackContent = (List<Map<String, Object>>) fallbackResult.get("content");
        assertEquals(fallbackContent.size(), dedupContent.size());
        for (int i = 0; i < dedupContent.size(); i++) {
            if ("image".equals(dedupContent.get(i).get("type"))) {
                assertEquals(
                        fallbackContent.get(i).get("data"),
                        dedupContent.get(i).get("data"),
                        "silhouette and body overview PNGs must be byte-identical");
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void applyDeclarativeDeduplicatesSharedAtlasReadsWithinRequestAndFallsBackWhenTexturesUnavailable() {
        final ArtMeshGeometry quad = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(160, 0), new Point2(160, 160), new Point2(0, 160)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final TexturePixels atlas0 = syntheticFlowerTexture(160);
        final TexturePixels atlas1 = syntheticRibbonTexture(160);

        final FakeDrawable dedupA = new FakeDrawable("ArtMeshFlowerA", quad, true, atlas0);
        final FakeDrawable dedupB = new FakeDrawable("ArtMeshFlowerB", quad, true, atlas0);
        final FakeDrawable dedupC = new FakeDrawable("ArtMeshRibbonC", quad, true, atlas1);
        final Map<String, String> atlasByMesh = Map.of(
                "ArtMeshFlowerA", "atlas-0",
                "ArtMeshFlowerB", "atlas-0",
                "ArtMeshRibbonC", "atlas-1");
        final McpToolCatalog dedupCatalog = domainFor(
                        List.of(dedupA, dedupB, dedupC),
                        SelectionQueryService.unavailable(),
                        null,
                        atlasByMesh,
                        AutoMeshAlgorithmRegistry.unavailable())
                .tools();

        final FakeDrawable fallbackA = new FakeDrawable("ArtMeshFlowerA", quad, true, atlas0);
        final FakeDrawable fallbackB = new FakeDrawable("ArtMeshFlowerB", quad, true, atlas0);
        final FakeDrawable fallbackC = new FakeDrawable("ArtMeshRibbonC", quad, true, atlas1);
        final McpToolCatalog fallbackCatalog = domainFor(
                        List.of(fallbackA, fallbackB, fallbackC),
                        SelectionQueryService.unavailable(),
                        null,
                        null,
                        AutoMeshAlgorithmRegistry.unavailable())
                .tools();

        final Map<String, Object> args = Map.of("applyToAll", true, "dry_run", false);
        final Map<String, Object> dedupData = (Map<String, Object>) dedupCatalog
                .call(McpArtMeshGeometryDomain.APPLY_DECLARATIVE, args)
                .get("structuredContent");
        final Map<String, Object> fallbackData = (Map<String, Object>) fallbackCatalog
                .call(McpArtMeshGeometryDomain.APPLY_DECLARATIVE, args)
                .get("structuredContent");

        assertEquals(Boolean.TRUE, dedupData.get("ok"), dedupData::toString);
        assertEquals(Boolean.TRUE, dedupData.get("applied"));
        assertEquals(3, dedupData.get("processedCount"));
        assertEquals(Boolean.TRUE, fallbackData.get("ok"), fallbackData::toString);
        assertEquals(3, fallbackData.get("processedCount"));

        assertEquals(
                1,
                dedupA.textureReads.get() + dedupB.textureReads.get(),
                "shared atlas-0 must be read once across both ArtMeshes in one apply_declarative_artmesh call");
        assertEquals(1, dedupC.textureReads.get(), "distinct atlas-1 must be read once");

        assertEquals(1, fallbackA.textureReads.get(), "fallback must read each mesh independently");
        assertEquals(1, fallbackB.textureReads.get(), "fallback must read each mesh independently");
        assertEquals(1, fallbackC.textureReads.get(), "fallback must read each mesh independently");

        assertNotNull(dedupA.replacedGeometry);
        assertEquals(fallbackA.replacedGeometry, dedupA.replacedGeometry);
        assertEquals(fallbackB.replacedGeometry, dedupB.replacedGeometry);
        assertEquals(fallbackC.replacedGeometry, dedupC.replacedGeometry);

        // A second independent request must not retain cached rasters from the previous call.
        final Map<String, Object> secondCall = (Map<String, Object>) dedupCatalog
                .call(McpArtMeshGeometryDomain.APPLY_DECLARATIVE, args)
                .get("structuredContent");
        assertEquals(Boolean.TRUE, secondCall.get("ok"), secondCall::toString);
        assertEquals(
                2,
                dedupA.textureReads.get() + dedupB.textureReads.get(),
                "second independent apply_declarative_artmesh call must re-read atlas-0 once");
        assertEquals(2, dedupC.textureReads.get(), "second independent call must re-read atlas-1 once");
    }

    @Test
    @SuppressWarnings("unchecked")
    void autoMeshBatchDeduplicatesSharedAtlasReadsAcrossTransactionChunksAndFallsBackWhenTexturesUnavailable() {
        final ArtMeshGeometry quad = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(10, 0), new Point2(10, 10), new Point2(0, 10)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
        final TexturePixels atlas0 = syntheticFlowerTexture(64);
        final TexturePixels atlas1 = syntheticRibbonTexture(64);

        final AutoMeshAlgorithm testAlgorithm = new AutoMeshAlgorithm(
                "test-dedup-algo",
                "Test Dedup Algo",
                "Deterministic test algorithm reading texture pixels",
                List.of(),
                List.of(),
                (request, cancel) -> {
                    final TexturePixels pixels = request.texture().orElseThrow();
                    final float offset = (pixels.width() + (pixels.argb()[0] & 0xFF)) * 0.01F;
                    final List<Point2> shifted = request.geometry().positions().stream()
                            .map(p -> new Point2(p.x() + offset, p.y() + offset))
                            .toList();
                    return new AutoMeshResult.Success(
                            new ArtMeshGeometry(
                                    shifted,
                                    request.geometry().uvs(),
                                    request.geometry().triangleIndices()),
                            "ok");
                });
        final AutoMeshAlgorithmRegistry registry = registryOf(testAlgorithm);

        // Use 35 targets (> AUTO_MESH_BATCH_SIZE = 32) so shared atlases span multiple transaction chunks.
        final int totalMeshes = 35;
        final List<FakeDrawable> dedupDrawables = new ArrayList<>(totalMeshes);
        final List<FakeDrawable> fallbackDrawables = new ArrayList<>(totalMeshes);
        final Map<String, String> atlasByMesh = new LinkedHashMap<>(totalMeshes);
        for (int i = 0; i < totalMeshes; i++) {
            final String id = "ArtMeshBatch_" + i;
            final boolean isAtlas0 = i % 5 != 4;
            final TexturePixels tex = isAtlas0 ? atlas0 : atlas1;
            dedupDrawables.add(new FakeDrawable(id, quad, true, tex));
            fallbackDrawables.add(new FakeDrawable(id, quad, true, tex));
            atlasByMesh.put(id, isAtlas0 ? "atlas-0" : "atlas-1");
        }

        final McpToolCatalog dedupCatalog = domainFor(
                        dedupDrawables, SelectionQueryService.unavailable(), null, atlasByMesh, registry)
                .tools();
        final McpToolCatalog fallbackCatalog = domainFor(
                        fallbackDrawables, SelectionQueryService.unavailable(), null, null, registry)
                .tools();

        final Map<String, Object> args = Map.of("applyToAll", true, "algorithmId", "test-dedup-algo");
        final Map<String, Object> dedupData = (Map<String, Object>)
                dedupCatalog.call(McpArtMeshGeometryDomain.AUTO_MESH, args).get("structuredContent");
        final Map<String, Object> fallbackData = (Map<String, Object>)
                fallbackCatalog.call(McpArtMeshGeometryDomain.AUTO_MESH, args).get("structuredContent");

        assertEquals(Boolean.TRUE, dedupData.get("ok"), dedupData::toString);
        assertEquals(totalMeshes, dedupData.get("processedCount"));
        assertEquals(0, dedupData.get("skippedCount"));
        assertEquals(Boolean.TRUE, fallbackData.get("ok"), fallbackData::toString);
        assertEquals(totalMeshes, fallbackData.get("processedCount"));

        final int atlas0Reads = dedupDrawables.stream()
                .filter(d -> "atlas-0".equals(atlasByMesh.get(d.id.value())))
                .mapToInt(d -> d.textureReads.get())
                .sum();
        final int atlas1Reads = dedupDrawables.stream()
                .filter(d -> "atlas-1".equals(atlasByMesh.get(d.id.value())))
                .mapToInt(d -> d.textureReads.get())
                .sum();
        assertEquals(1, atlas0Reads, "shared atlas-0 must be read once across all transaction chunks");
        assertEquals(1, atlas1Reads, "shared atlas-1 must be read once across all transaction chunks");

        final int fallbackTotalReads =
                fallbackDrawables.stream().mapToInt(d -> d.textureReads.get()).sum();
        assertEquals(totalMeshes, fallbackTotalReads, "fallback must read every mesh independently");

        for (int i = 0; i < totalMeshes; i++) {
            assertNotNull(dedupDrawables.get(i).replacedGeometry);
            assertEquals(fallbackDrawables.get(i).replacedGeometry, dedupDrawables.get(i).replacedGeometry);
        }

        // A second independent request must re-read each atlas once.
        final Map<String, Object> secondCall = (Map<String, Object>)
                dedupCatalog.call(McpArtMeshGeometryDomain.AUTO_MESH, args).get("structuredContent");
        assertEquals(Boolean.TRUE, secondCall.get("ok"), secondCall::toString);
        final int atlas0ReadsAfterSecond = dedupDrawables.stream()
                .filter(d -> "atlas-0".equals(atlasByMesh.get(d.id.value())))
                .mapToInt(d -> d.textureReads.get())
                .sum();
        final int atlas1ReadsAfterSecond = dedupDrawables.stream()
                .filter(d -> "atlas-1".equals(atlasByMesh.get(d.id.value())))
                .mapToInt(d -> d.textureReads.get())
                .sum();
        assertEquals(2, atlas0ReadsAfterSecond, "second independent auto_mesh_batch call must re-read atlas-0 once");
        assertEquals(2, atlas1ReadsAfterSecond, "second independent auto_mesh_batch call must re-read atlas-1 once");
    }

    private static AutoMeshAlgorithmRegistry registryOf(final AutoMeshAlgorithm algorithm) {
        return (AutoMeshAlgorithmRegistry) Proxy.newProxyInstance(
                AutoMeshAlgorithmRegistry.class.getClassLoader(),
                new Class<?>[] {AutoMeshAlgorithmRegistry.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isAvailable" -> true;
                    case "find" -> algorithm.id().equals(args[0]) ? Optional.of(algorithm) : Optional.empty();
                    case "parameterValues" -> Map.<String, String>of();
                    case "algorithms" -> List.of(algorithm);
                    case "close" -> null;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static McpArtMeshGeometryDomain domainFor(final List<FakeDrawable> fakeDrawables) {
        return domainFor(
                fakeDrawables,
                SelectionQueryService.unavailable(),
                null,
                null,
                AutoMeshAlgorithmRegistry.unavailable());
    }

    private static McpArtMeshGeometryDomain domainFor(
            final List<FakeDrawable> fakeDrawables,
            final SelectionQueryService selectionQuery,
            final AuthoringTransactionService customTransactions) {
        return domainFor(
                fakeDrawables, selectionQuery, customTransactions, null, AutoMeshAlgorithmRegistry.unavailable());
    }

    private static McpArtMeshGeometryDomain domainFor(
            final List<FakeDrawable> fakeDrawables,
            final SelectionQueryService selectionQuery,
            final AuthoringTransactionService customTransactions,
            final Map<String, String> atlasByMesh) {
        return domainFor(
                fakeDrawables,
                selectionQuery,
                customTransactions,
                atlasByMesh,
                AutoMeshAlgorithmRegistry.unavailable());
    }

    private static McpArtMeshGeometryDomain domainFor(
            final List<FakeDrawable> fakeDrawables,
            final SelectionQueryService selectionQuery,
            final AuthoringTransactionService customTransactions,
            final Map<String, String> atlasByMesh,
            final AutoMeshAlgorithmRegistry autoMeshAlgorithms) {
        final List<Drawable> drawables =
                fakeDrawables.stream().map(FakeDrawable::proxy).toList();
        final Drawables drawablesProxy = (Drawables) Proxy.newProxyInstance(
                Drawables.class.getClassLoader(), new Class<?>[] {Drawables.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "all" -> drawables;
                        case "find" -> {
                            final ArtMeshId id = (ArtMeshId) args[0];
                            yield drawables.stream()
                                    .filter(d -> d.id().equals(id))
                                    .findFirst()
                                    .orElseThrow(() -> new NoSuchElementException(id.value()));
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
        final Parts partsProxy = (Parts) Proxy.newProxyInstance(
                Parts.class.getClassLoader(), new Class<?>[] {Parts.class}, (proxy, method, args) -> {
                    if ("all".equals(method.getName())) return List.<Part>of();
                    throw new UnsupportedOperationException(method.getName());
                });
        final ModelTextures texturesProxy = atlasByMesh == null
                ? null
                : (ModelTextures) Proxy.newProxyInstance(
                        ModelTextures.class.getClassLoader(),
                        new Class<?>[] {ModelTextures.class},
                        (proxy, method, args) -> {
                            if ("textureInput".equals(method.getName())) {
                                final ArtMeshId id = (ArtMeshId) args[0];
                                final String atlas = atlasByMesh.get(id.value());
                                return atlas == null
                                        ? Optional.empty()
                                        : Optional.of(new ArtMeshTextureInput(
                                                id,
                                                new ModelId("model-silhouette-test"),
                                                1L,
                                                ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                                                Optional.empty(),
                                                Optional.of(new TextureAtlasId(atlas))));
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
        final CubismModel modelProxy = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "drawables" -> drawablesProxy;
                        case "parts" -> partsProxy;
                        case "textures" -> {
                            if (texturesProxy == null) {
                                throw new UnsupportedOperationException(method.getName());
                            }
                            yield texturesProxy;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
        final AuthoringTransactionService transactions = customTransactions != null
                ? customTransactions
                : (AuthoringTransactionService) Proxy.newProxyInstance(
                        AuthoringTransactionService.class.getClassLoader(),
                        new Class<?>[] {AuthoringTransactionService.class},
                        (proxy, method, args) -> {
                            if ("isAvailable".equals(method.getName())) {
                                return true;
                            }
                            if ("execute".equals(method.getName())
                                    && args.length == 2
                                    && args[1] instanceof AuthoringTransactionWork<?> work) {
                                work.run();
                                return null;
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("authoringTransactions".equals(method.getName())) return transactions;
                    throw new UnsupportedOperationException(method.getName());
                });
        final UiScheduler ui = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable action) {
                action.run();
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable action, final Duration delay) {
                action.run();
                return () -> {};
            }
        };
        final McpExecutionBridge execution = new McpExecutionBridge(ui);
        return new McpArtMeshGeometryDomain(
                facade,
                selectionQuery,
                autoMeshAlgorithms,
                execution,
                () -> new McpStoredAuthoringDomain.Context(modelProxy, Map.of()));
    }

    private static final class UndoableTransactionHarness implements AuthoringTransactionService {
        private final FakeDrawable target;
        private final Deque<ArtMeshGeometry> undoStack = new ArrayDeque<>();
        private final Deque<ArtMeshGeometry> redoStack = new ArrayDeque<>();
        private final AtomicInteger commitCount = new AtomicInteger();

        private UndoableTransactionHarness(final FakeDrawable target) {
            this.target = target;
        }

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            final ArtMeshGeometry before = target.geometry;
            final HistorySnapshot snapBefore = new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1L,
                    commitCount.get(),
                    commitCount.get(),
                    historyEntries(commitCount.get()),
                    commitCount.get() > 0,
                    false);
            final T value;
            try {
                value = work.run();
            } catch (RuntimeException failure) {
                target.geometry = before;
                throw failure;
            } catch (Exception failure) {
                target.geometry = before;
                throw new IllegalStateException(failure);
            }
            final int nextRev = commitCount.incrementAndGet();
            undoStack.push(before);
            redoStack.clear();
            final HistorySnapshot snapAfter = new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1L, nextRev, nextRev, historyEntries(nextRev), true, false);
            final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                    "tx-" + nextRev, options.label(), snapBefore, snapAfter, Optional.of("entry-" + nextRev));
            return AuthoringTransactionResult.committed(value, receipt);
        }

        private void undo() {
            final ArtMeshGeometry previous = undoStack.pop();
            redoStack.push(target.geometry);
            target.geometry = previous;
        }

        private void redo() {
            final ArtMeshGeometry next = redoStack.pop();
            undoStack.push(target.geometry);
            target.geometry = next;
        }

        private static List<HistoryEntry> historyEntries(final int count) {
            final List<HistoryEntry> list = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                list.add(new HistoryEntry(i, "MCP Declarative ArtMesh", true));
            }
            return list;
        }
    }

    private static final class FakeDrawable {
        private final ArtMeshId id;
        private ArtMeshGeometry geometry;
        private ArtMeshGeometry sourceGeometry;
        private final boolean nativeAutoMeshSucceeds;
        private final TexturePixels texturePixels;
        private final boolean rejectReplace;
        private ArtMeshGeometry replacedGeometry;
        private final List<String> autoMeshPresets = new ArrayList<>();
        private final AtomicInteger textureReads = new AtomicInteger();

        private FakeDrawable(
                final String id, final ArtMeshGeometry initialGeometry, final boolean nativeAutoMeshSucceeds) {
            this(id, initialGeometry, nativeAutoMeshSucceeds, null, false);
        }

        private FakeDrawable(
                final String id,
                final ArtMeshGeometry initialGeometry,
                final boolean nativeAutoMeshSucceeds,
                final TexturePixels texturePixels) {
            this(id, initialGeometry, nativeAutoMeshSucceeds, texturePixels, false);
        }

        private FakeDrawable(
                final String id,
                final ArtMeshGeometry initialGeometry,
                final boolean nativeAutoMeshSucceeds,
                final TexturePixels texturePixels,
                final boolean rejectReplace) {
            this(id, initialGeometry, initialGeometry, nativeAutoMeshSucceeds, texturePixels, rejectReplace);
        }

        private FakeDrawable(
                final String id,
                final ArtMeshGeometry currentGeometry,
                final ArtMeshGeometry sourceGeometry,
                final boolean nativeAutoMeshSucceeds,
                final TexturePixels texturePixels,
                final boolean rejectReplace) {
            this.id = new ArtMeshId(id);
            this.geometry = currentGeometry;
            this.sourceGeometry = sourceGeometry;
            this.nativeAutoMeshSucceeds = nativeAutoMeshSucceeds;
            this.texturePixels = texturePixels;
            this.rejectReplace = rejectReplace;
        }

        private Drawable proxy() {
            return (Drawable) Proxy.newProxyInstance(
                    Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (proxy, method, args) -> {
                        return switch (method.getName()) {
                            case "id" -> id;
                            case "name" -> id.value();
                            case "geometry" -> geometry;
                            case "authoringSnapshot" ->
                                new ArtMeshAuthoringSnapshot(
                                        id,
                                        "source-guid",
                                        sourceGeometry,
                                        List.of(),
                                        List.of(),
                                        List.of(new ArtMeshAuthoringSnapshot.Form("form-0", geometry.positions(), 0)),
                                        List.of());
                            case "parentPartId" -> Optional.empty();
                            case "parentDeformerId" -> Optional.empty();
                            case "drawOrder" -> 500;
                            case "getOpacity" -> 1.0F;
                            case "visible", "visibleInHierarchy" -> true;
                            case "texturePixels" -> {
                                textureReads.incrementAndGet();
                                yield Optional.ofNullable(texturePixels);
                            }
                            case "replaceGeometry" -> {
                                if (rejectReplace) {
                                    throw new UnsupportedOperationException("ArtMesh write unsupported on legacy host");
                                }
                                replacedGeometry = (ArtMeshGeometry) args[0];
                                geometry = replacedGeometry;
                                sourceGeometry = replacedGeometry;
                                yield null;
                            }
                            case "autoGenerateMesh" -> {
                                autoMeshPresets.add((String) args[0]);
                                yield nativeAutoMeshSucceeds;
                            }
                            default -> throw new UnsupportedOperationException(method.getName());
                        };
                    });
        }
    }
}
