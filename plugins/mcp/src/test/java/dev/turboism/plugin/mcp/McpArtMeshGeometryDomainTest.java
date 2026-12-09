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
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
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
        private ArtMeshGeometry replacedGeometry;
        private final List<String> autoMeshPresets = new ArrayList<>();

        private FakeDrawable(
                final String id, final ArtMeshGeometry initialGeometry, final boolean nativeAutoMeshSucceeds) {
            this.id = new ArtMeshId(id);
            this.geometry = initialGeometry;
            this.nativeAutoMeshSucceeds = nativeAutoMeshSucceeds;
        }

        private Drawable proxy() {
            return (Drawable) Proxy.newProxyInstance(
                    Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (proxy, method, args) -> {
                        return switch (method.getName()) {
                            case "id" -> id;
                            case "geometry" -> geometry;
                            case "parentPartId" -> Optional.empty();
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
