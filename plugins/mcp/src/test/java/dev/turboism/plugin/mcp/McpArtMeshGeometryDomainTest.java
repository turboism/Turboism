package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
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

    private static McpArtMeshGeometryDomain domainFor(final List<FakeDrawable> fakeDrawables) {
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
        final CubismModel modelProxy = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "drawables" -> drawablesProxy;
                        case "parts" -> partsProxy;
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
        final AuthoringTransactionService transactions = (AuthoringTransactionService) Proxy.newProxyInstance(
                AuthoringTransactionService.class.getClassLoader(),
                new Class<?>[] {AuthoringTransactionService.class},
                (proxy, method, args) -> {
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
                facade, execution, () -> new McpStoredAuthoringDomain.Context(modelProxy, Map.of()));
    }

    private static final class FakeDrawable {
        private final ArtMeshId id;
        private ArtMeshGeometry geometry;
        private final boolean nativeAutoMeshSucceeds;
        private final TexturePixels texturePixels;
        private ArtMeshGeometry replacedGeometry;
        private final List<String> autoMeshPresets = new ArrayList<>();

        private FakeDrawable(
                final String id, final ArtMeshGeometry initialGeometry, final boolean nativeAutoMeshSucceeds) {
            this(id, initialGeometry, nativeAutoMeshSucceeds, null);
        }

        private FakeDrawable(
                final String id,
                final ArtMeshGeometry initialGeometry,
                final boolean nativeAutoMeshSucceeds,
                final TexturePixels texturePixels) {
            this.id = new ArtMeshId(id);
            this.geometry = initialGeometry;
            this.nativeAutoMeshSucceeds = nativeAutoMeshSucceeds;
            this.texturePixels = texturePixels;
        }

        private Drawable proxy() {
            return (Drawable) Proxy.newProxyInstance(
                    Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (proxy, method, args) -> {
                        return switch (method.getName()) {
                            case "id" -> id;
                            case "geometry" -> geometry;
                            case "parentPartId" -> Optional.empty();
                            case "texturePixels" -> Optional.ofNullable(texturePixels);
                            case "replaceGeometry" -> {
                                replacedGeometry = (ArtMeshGeometry) args[0];
                                geometry = replacedGeometry;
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
