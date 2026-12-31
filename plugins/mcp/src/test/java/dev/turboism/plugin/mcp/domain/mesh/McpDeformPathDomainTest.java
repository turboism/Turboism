package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.deformer.McpDeformPathDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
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
    void applyToolIsRegisteredAsTransactionEligibleUndoableWrite() {
        final CubismFacade facade = facadeWith(DeformPathService.unavailable());
        final McpToolCatalog tools = new McpDeformPathDomain(
                        facade, new McpExecutionBridge(new FakeDirectUiScheduler()), () -> {
                            throw new IllegalStateException("not needed");
                        })
                .tools();

        final McpRegisteredTool applyTool = tools.registration(McpDeformPathDomain.APPLY);
        assertNotNull(applyTool);
        assertEquals(McpOperationEffect.UNDOABLE_WRITE, applyTool.effect());
        assertTrue(applyTool.transactionEligible());
        assertEquals(
                McpOperationEffect.UNDOABLE_WRITE,
                applyTool.versionSupport().operations().get(0).effect());
        assertTrue(applyTool.versionSupport().operations().get(0).transactionEligible());
    }

    @Test
    void inspectCreateUpdateAndRemoveDelegateToTargetAwareDeformPathService() {
        final AtomicReference<DeformPathService.InspectRequest> lastInspect = new AtomicReference<>();
        final AtomicReference<DeformPathService.TargetCreateRequest> lastCreate = new AtomicReference<>();
        final AtomicReference<DeformPathService.TargetUpdatePointsRequest> lastUpdate = new AtomicReference<>();
        final AtomicReference<DeformPathService.Target> lastRemoveTarget = new AtomicReference<>();
        final AtomicReference<Optional<String>> lastRemovedCurve = new AtomicReference<>();
        final DeformPathService service = new DeformPathService() {
            @Override
            public Inspection inspect(final Optional<String> artMeshId) {
                throw new AssertionError("legacy inspect should not be called directly");
            }

            @Override
            public TargetInspection inspectTarget(final InspectRequest request) {
                lastInspect.set(request);
                final var curve = new Curve(
                        "curve-1",
                        List.of(new ControlPoint("p0", 0, 0, false), new ControlPoint("p1", 0, 100, false)),
                        true,
                        50.0f,
                        50.0f);
                final Target resolved = request.target().orElse(Target.artMesh("ArtMesh1"));
                return new TargetInspection(
                        true, List.of(new TargetPathSet(resolved, 0, 2, "LINE_AND_DIRECTION", List.of(curve))));
            }

            @Override
            public CreatedCurve create(final CreateRequest request) {
                throw new AssertionError("legacy create should not be called directly");
            }

            @Override
            public TargetCreatedCurve createTarget(final TargetCreateRequest request) {
                lastCreate.set(request);
                return new TargetCreatedCurve(
                        request.target(),
                        "curve-new",
                        List.of(new ControlPoint("p0", 0, 0, false), new ControlPoint("p1", 10, 50, false)));
            }

            @Override
            public UpdatedCurve updatePoints(final UpdatePointsRequest request) {
                throw new AssertionError("legacy updatePoints should not be called directly");
            }

            @Override
            public TargetUpdatedCurve updateTargetPoints(final TargetUpdatePointsRequest request) {
                lastUpdate.set(request);
                return new TargetUpdatedCurve(
                        request.target(),
                        request.curveId().orElse("curve-1"),
                        List.of(new ControlPoint("p0", 5, 10, false), new ControlPoint("p1", 25, 110, false)),
                        request.propagateDeformation() ? 4 : 0);
            }

            @Override
            public RemoveResult remove(final String artMeshId, final Optional<String> curveId) {
                throw new AssertionError("legacy remove should not be called directly");
            }

            @Override
            public TargetRemoveResult removeTarget(final Target target, final Optional<String> curveId) {
                lastRemoveTarget.set(target);
                lastRemovedCurve.set(curveId);
                return new TargetRemoveResult(target, 1, true);
            }
        };
        final McpToolCatalog tools = new McpDeformPathDomain(
                        facadeWith(service), new McpExecutionBridge(new FakeDirectUiScheduler()), () -> {
                            throw new IllegalStateException("not needed");
                        })
                .tools();

        // Legacy artMeshId compatibility on inspect + coordinates.
        final Map<?, ?> inspected = structured(tools.call(
                McpDeformPathDomain.INSPECT,
                Map.of("artMeshId", "ArtMesh1", "coordinates", Map.of("ParamAngleX", 1.0))));
        assertEquals(true, inspected.get("ok"));
        assertEquals("AVAILABLE", inspected.get("availability"));
        assertEquals(
                Optional.of(DeformPathService.Target.artMesh("ArtMesh1")),
                lastInspect.get().target());
        assertEquals(1, lastInspect.get().coordinates().size());

        // WarpDeformer targetType + targetId on create.
        final Map<?, ?> created = structured(tools.call(
                McpDeformPathDomain.APPLY,
                Map.of(
                        "action",
                        "create",
                        "targetType",
                        "WARP_DEFORMER",
                        "targetId",
                        "Warp1",
                        "points",
                        List.of(Map.of("x", 0, "y", 0), Map.of("x", 10, "y", 50)),
                        "lineWidth",
                        40)));
        assertEquals(true, created.get("ok"));
        assertEquals("WARP_DEFORMER", created.get("targetType"));
        assertEquals("Warp1", created.get("targetId"));
        assertEquals("curve-new", created.get("curveId"));
        assertEquals(
                DeformPathService.Target.warpDeformer("Warp1"), lastCreate.get().target());
        assertEquals(40.0f, lastCreate.get().lineWidth(), 1e-4f);

        // update_points with legacy artMeshId.
        final Map<?, ?> updated = structured(tools.call(
                McpDeformPathDomain.APPLY,
                Map.of(
                        "action",
                        "update_points",
                        "artMeshId",
                        "ArtMesh1",
                        "curveId",
                        "curve-1",
                        "points",
                        List.of(Map.of("x", 5, "y", 10), Map.of("x", 25, "y", 110)))));
        assertEquals(true, updated.get("ok"));
        assertEquals("update_points", updated.get("action"));
        assertEquals("ArtMesh1", updated.get("artMeshId"));
        assertEquals("curve-1", updated.get("curveId"));
        assertFalse(lastUpdate.get().propagateDeformation());

        // remove with WarpDeformer target.
        final Map<?, ?> removed = structured(tools.call(
                McpDeformPathDomain.APPLY,
                Map.of(
                        "action",
                        "remove",
                        "targetType",
                        "WARP_DEFORMER",
                        "targetId",
                        "Warp1",
                        "curveId",
                        "curve-new")));
        assertEquals(true, removed.get("ok"));
        assertEquals(DeformPathService.Target.warpDeformer("Warp1"), lastRemoveTarget.get());
        assertEquals(Optional.of("curve-new"), lastRemovedCurve.get());
    }

    @Test
    void deformActionRoutesThroughNativeDeformPathServiceWithCoordinatesAndStrength() {
        final AtomicReference<DeformPathService.TargetUpdatePointsRequest> lastUpdate = new AtomicReference<>();
        final DeformPathService service = new DeformPathService() {
            @Override
            public Inspection inspect(final Optional<String> artMeshId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public TargetInspection inspectTarget(final InspectRequest request) {
                final var curve = new Curve(
                        "curve-1",
                        List.of(new ControlPoint("p0", 10, 0, false), new ControlPoint("p1", 10, 100, false)),
                        true,
                        50.0f,
                        50.0f);
                return new TargetInspection(
                        true,
                        List.of(new TargetPathSet(
                                request.target().orElseThrow(), 0, 2, "LINE_AND_DIRECTION", List.of(curve))));
            }

            @Override
            public CreatedCurve create(final CreateRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public TargetUpdatedCurve updateTargetPoints(final TargetUpdatePointsRequest request) {
                lastUpdate.set(request);
                return new TargetUpdatedCurve(
                        request.target(),
                        request.curveId().orElse("curve-1"),
                        List.of(
                                new ControlPoint(
                                        "p0",
                                        request.points().get(0).x(),
                                        request.points().get(0).y(),
                                        false),
                                new ControlPoint(
                                        "p1",
                                        request.points().get(1).x(),
                                        request.points().get(1).y(),
                                        false)),
                        12);
            }

            @Override
            public RemoveResult remove(final String artMeshId, final Optional<String> curveId) {
                throw new UnsupportedOperationException();
            }
        };
        final McpToolCatalog tools = new McpDeformPathDomain(
                        facadeWith(service), new McpExecutionBridge(new FakeDirectUiScheduler()), () -> {
                            throw new IllegalStateException("not needed");
                        })
                .tools();

        final Map<?, ?> deformed = structured(tools.call(
                McpDeformPathDomain.APPLY,
                Map.of(
                        "action",
                        "deform",
                        "artMeshId",
                        "ArtMesh1",
                        "coordinates",
                        Map.of("ParamAngleX", 1.0),
                        "pointDeltas",
                        List.of(Map.of("index", 1, "dx", 20, "dy", -10)),
                        "strength",
                        0.5)));
        assertEquals(true, deformed.get("ok"));
        assertEquals("deform", deformed.get("action"));
        assertEquals(true, deformed.get("propagatedDeformation"));
        assertEquals(12, deformed.get("deformedPointCount"));
        assertEquals(12, deformed.get("vertexCount"));

        assertTrue(lastUpdate.get().propagateDeformation());
        assertEquals(
                List.of(new DeformPathService.KeyformCoordinate("ParamAngleX", 1.0f)),
                lastUpdate.get().coordinates());
        // strength = 0.5 halves delta (20, -10) -> (10, -5) applied to (10, 100) => (20, 95).
        assertEquals(new Point2(10.0f, 0.0f), lastUpdate.get().points().get(0));
        assertEquals(new Point2(20.0f, 95.0f), lastUpdate.get().points().get(1));
    }

    @Test
    void unsupportedTargetMapsToUnavailableError() {
        final DeformPathService service = new DeformPathService() {
            @Override
            public Inspection inspect(final Optional<String> artMeshId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CreatedCurve create(final CreateRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public TargetCreatedCurve createTarget(final TargetCreateRequest request) {
                throw new UnsupportedOperationException(
                        "Warp Deformer Deform Path binding is not supported on this Cubism host");
            }

            @Override
            public RemoveResult remove(final String artMeshId, final Optional<String> curveId) {
                throw new UnsupportedOperationException();
            }
        };
        final McpToolCatalog tools = new McpDeformPathDomain(
                        facadeWith(service), new McpExecutionBridge(new FakeDirectUiScheduler()), () -> {
                            throw new IllegalStateException("not needed");
                        })
                .tools();

        final Map<?, ?> response = structured(tools.call(
                McpDeformPathDomain.APPLY,
                Map.of(
                        "action",
                        "create",
                        "targetType",
                        "WARP_DEFORMER",
                        "targetId",
                        "Warp1",
                        "points",
                        List.of(Map.of("x", 0, "y", 0), Map.of("x", 10, "y", 50)))));
        assertEquals(false, response.get("ok"));
        final Map<?, ?> error = (Map<?, ?>) response.get("error");
        assertEquals("UNAVAILABLE", error.get("code"));
        assertTrue(String.valueOf(error.get("message")).contains("Warp Deformer"));
    }

    private static CubismFacade facadeWith(final DeformPathService service) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> "deformPaths".equals(method.getName()) ? service : null);
    }

    private static Map<?, ?> structured(final Map<String, Object> response) {
        return (Map<?, ?>) response.get("structuredContent");
    }
}
