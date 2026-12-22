package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpDeformPathDomainTest {

    @Test
    void deformPathMathBendsRibbonAlongCurveAndRespectsWidthFalloff() {
        final List<Point2> rest = List.of(new Point2(0, 0), new Point2(0, 50), new Point2(0, 100));
        final List<Point2> bent = List.of(new Point2(0, 0), new Point2(15, 50), new Point2(40, 100));
        final List<Point2> vertices =
                List.of(new Point2(0, 0), new Point2(5, 50), new Point2(0, 100), new Point2(200, 50));

        final List<Point2> moved = McpDeformPathMath.deform(vertices, rest, bent, true, 50.0f, 50.0f, true, 1.0);
        assertEquals(0.0f, moved.get(0).x(), 1e-2f);
        assertTrue(moved.get(1).x() > 16.0f, "mid vertex should follow curve bend: " + moved.get(1));
        assertEquals(40.0f, moved.get(2).x(), 1e-1f);
        assertEquals(200.0f, moved.get(3).x(), 1e-4f);
        assertEquals(50.0f, moved.get(3).y(), 1e-4f);
    }

    @Test
    void inspectCreateAndRemoveDelegateToDeformPathService() {
        final AtomicReference<DeformPathService.CreateRequest> lastCreate = new AtomicReference<>();
        final AtomicReference<Optional<String>> lastRemovedCurve = new AtomicReference<>();
        final DeformPathService service = new DeformPathService() {
            @Override
            public Inspection inspect(final Optional<String> artMeshId) {
                final var curve = new Curve(
                        "curve-1",
                        List.of(new ControlPoint("p0", 0, 0, false), new ControlPoint("p1", 0, 100, false)),
                        true,
                        50.0f,
                        50.0f);
                return new Inspection(
                        true, List.of(new PathSet("ArtMesh1", 0, 2, "LINE_AND_DIRECTION", List.of(curve))));
            }

            @Override
            public CreatedCurve create(final CreateRequest request) {
                lastCreate.set(request);
                return new CreatedCurve(
                        request.artMeshId(),
                        "curve-new",
                        List.of(new ControlPoint("p0", 0, 0, false), new ControlPoint("p1", 10, 50, false)));
            }

            @Override
            public RemoveResult remove(final String artMeshId, final Optional<String> curveId) {
                lastRemovedCurve.set(curveId);
                return new RemoveResult(artMeshId, 1, true);
            }
        };
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> "deformPaths".equals(method.getName()) ? service : null);
        final McpToolCatalog tools = new McpDeformPathDomain(
                        facade, new McpExecutionBridge(new FakeDirectUiScheduler()), () -> {
                            throw new IllegalStateException("not needed");
                        })
                .tools();

        final Map<?, ?> inspected =
                structured(tools.call(McpDeformPathDomain.INSPECT, Map.of("artMeshId", "ArtMesh1")));
        assertEquals(true, inspected.get("ok"));
        assertEquals("AVAILABLE", inspected.get("availability"));

        final Map<?, ?> created = structured(tools.call(
                McpDeformPathDomain.APPLY,
                Map.of(
                        "action",
                        "create",
                        "artMeshId",
                        "ArtMesh1",
                        "points",
                        List.of(Map.of("x", 0, "y", 0), Map.of("x", 10, "y", 50)),
                        "lineWidth",
                        40)));
        assertEquals(true, created.get("ok"));
        assertEquals("curve-new", created.get("curveId"));
        assertEquals(40.0f, lastCreate.get().lineWidth(), 1e-4f);

        final Map<?, ?> removed = structured(tools.call(
                McpDeformPathDomain.APPLY,
                Map.of("action", "remove", "artMeshId", "ArtMesh1", "curveId", "curve-new")));
        assertEquals(true, removed.get("ok"));
        assertEquals(Optional.of("curve-new"), lastRemovedCurve.get());
    }

    @Test
    void inspectWithFormGuidAndUpdatePointsDelegateToDeformPathService() {
        final AtomicReference<Optional<String>> lastInspectForm = new AtomicReference<>();
        final AtomicReference<DeformPathService.UpdatePointsRequest> lastUpdate = new AtomicReference<>();
        final DeformPathService service = new DeformPathService() {
            @Override
            public Inspection inspect(final Optional<String> artMeshId) {
                return inspect(artMeshId, Optional.empty());
            }

            @Override
            public Inspection inspect(final Optional<String> artMeshId, final Optional<String> formGuid) {
                lastInspectForm.set(formGuid);
                final var curve = new Curve(
                        "curve-warp",
                        List.of(new ControlPoint("p0", 5, 10, false), new ControlPoint("p1", 25, 110, false)),
                        true,
                        50.0f,
                        50.0f);
                return new Inspection(
                        true,
                        List.of(new PathSet(artMeshId.orElse("Warp1"), 0, 2, "LINE_AND_DIRECTION", List.of(curve))));
            }

            @Override
            public CreatedCurve create(final CreateRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public UpdatedCurve updatePoints(final UpdatePointsRequest request) {
                lastUpdate.set(request);
                return new UpdatedCurve(
                        request.targetId(),
                        request.curveId().orElse("curve-warp"),
                        request.formGuid(),
                        List.of(new ControlPoint("p0", 5, 10, false), new ControlPoint("p1", 25, 110, false)));
            }

            @Override
            public RemoveResult remove(final String artMeshId, final Optional<String> curveId) {
                throw new UnsupportedOperationException();
            }
        };
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> "deformPaths".equals(method.getName()) ? service : null);
        final McpToolCatalog tools = new McpDeformPathDomain(
                        facade, new McpExecutionBridge(new FakeDirectUiScheduler()), () -> {
                            throw new IllegalStateException("not needed");
                        })
                .tools();

        final Map<?, ?> inspected = structured(
                tools.call(McpDeformPathDomain.INSPECT, Map.of("artMeshId", "Warp1", "formGuid", "warp-pose")));
        assertEquals(true, inspected.get("ok"));
        assertEquals(Optional.of("warp-pose"), lastInspectForm.get());

        final Map<?, ?> updated = structured(tools.call(
                McpDeformPathDomain.APPLY,
                Map.of(
                        "action",
                        "update_points",
                        "artMeshId",
                        "Warp1",
                        "curveId",
                        "curve-warp",
                        "formGuid",
                        "warp-pose",
                        "points",
                        List.of(Map.of("x", 5, "y", 10), Map.of("x", 25, "y", 110)))));
        assertEquals(true, updated.get("ok"));
        assertEquals("update_points", updated.get("action"));
        assertEquals("Warp1", updated.get("artMeshId"));
        assertEquals("curve-warp", updated.get("curveId"));
        assertEquals("warp-pose", updated.get("formGuid"));
        assertEquals(Optional.of("warp-pose"), lastUpdate.get().formGuid());
        assertEquals(2, lastUpdate.get().points().size());
    }

    private static Map<?, ?> structured(final Map<String, Object> response) {
        return (Map<?, ?>) response.get("structuredContent");
    }
}
