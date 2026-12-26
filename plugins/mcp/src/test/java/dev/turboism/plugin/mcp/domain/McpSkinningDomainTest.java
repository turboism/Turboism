package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class McpSkinningDomainTest {
    @Test
    void schemasAndUnavailableServiceRemainDiscoverableWithoutHostClasses() {
        final McpToolCatalog tools = tools(SkinningService.unavailable());
        assertEquals(4, tools.definitions().size());
        assertTrue(tools.definitions().stream()
                .allMatch(d -> d.containsKey("inputSchema") && d.containsKey("outputSchema")));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpSkinningDomain.INSPECT, Map.of())).get("availability"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(
                                McpSkinningDomain.APPLY,
                                Map.of("artMeshId", "mesh", "rotationDeformerIds", List.of("root", "tip"))))
                        .get("code"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpSkinningDomain.APPLY_FROM_DEFORM_PATH, Map.of("artMeshId", "mesh")))
                        .get("code"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(
                                McpSkinningDomain.APPLY_MULTI,
                                Map.of(
                                        "artMeshIds",
                                        List.of("mesh1", "mesh2"),
                                        "rotationDeformerIds",
                                        List.of("root", "tip"))))
                        .get("code"));
    }

    @Test
    void inspectProjectsCandidatesAndCurveExtensionsAndApplyPreservesOrderedChain() {
        final SkinningService.RotationCurveExtension curveExt = new SkinningService.RotationCurveExtension(
                "root",
                List.of(
                        new SkinningService.CurveExtensionElement("root", 0.0f, true),
                        new SkinningService.CurveExtensionElement("tip", 1.0f, true)));
        final SkinningService service = new SkinningService() {
            @Override
            public Inspection inspect() {
                return new Inspection(
                        true, List.of("mesh"), List.of(List.of("root", "tip")), List.of("existing"), List.of(curveExt));
            }

            @Override
            public List<String> apply(final String artMeshId, final List<String> chain) {
                assertEquals("mesh", artMeshId);
                assertEquals(List.of("root", "tip"), chain);
                return List.of("created");
            }
        };
        final McpToolCatalog tools = tools(service);
        final Map<?, ?> inspect = result(tools.call(McpSkinningDomain.INSPECT, Map.of()));
        assertEquals(List.of(List.of("root", "tip")), inspect.get("rotationChains"));
        assertEquals(List.of("existing"), inspect.get("glueIds"));
        final List<?> projectedExtensions = assertInstanceOf(List.class, inspect.get("rotationCurveExtensions"));
        assertEquals(1, projectedExtensions.size());
        final Map<?, ?> extMap = assertInstanceOf(Map.class, projectedExtensions.get(0));
        assertEquals("root", extMap.get("rootRotationDeformerId"));
        final List<?> elements = assertInstanceOf(List.class, extMap.get("elements"));
        assertEquals(2, elements.size());
        final Map<?, ?> apply = result(tools.call(
                McpSkinningDomain.APPLY, Map.of("artMeshId", "mesh", "rotationDeformerIds", List.of("root", "tip"))));
        assertEquals(true, apply.get("ok"));
        assertEquals(List.of("created"), apply.get("createdGlueIds"));
    }

    @Test
    void applyFromDeformPathForwardsAllParametersAndProjectsCurveExtension() {
        final java.util.concurrent.atomic.AtomicReference<SkinningService.DeformPathSkinningRequest> captured =
                new java.util.concurrent.atomic.AtomicReference<>();
        final SkinningService.RotationCurveExtension ext = new SkinningService.RotationCurveExtension(
                "RotA",
                List.of(
                        new SkinningService.CurveExtensionElement("RotA", 0.0f, true),
                        new SkinningService.CurveExtensionElement("RotB", 1.0f, true)));
        final SkinningService service = new SkinningService() {
            @Override
            public Inspection inspect() {
                throw new AssertionError();
            }

            @Override
            public List<String> apply(final String artMeshId, final List<String> chain) {
                throw new AssertionError();
            }

            @Override
            public DeformPathSkinningResult applyFromDeformPath(final DeformPathSkinningRequest request) {
                captured.set(request);
                return new DeformPathSkinningResult(
                        request.artMeshId(),
                        List.of("RotA", "RotB"),
                        List.of("Glue1", "Glue2"),
                        java.util.Optional.of(ext));
            }
        };
        final McpToolCatalog tools = tools(service);
        final Map<?, ?> response = result(tools.call(
                McpSkinningDomain.APPLY_FROM_DEFORM_PATH,
                Map.of(
                        "artMeshId",
                        "Mesh1",
                        "curveId",
                        "Curve1",
                        "editLevel",
                        2,
                        "additionalArtMeshIds",
                        List.of("Mesh2"),
                        "weightAlgorithm",
                        "DISTANCE",
                        "power",
                        2.0)));
        assertEquals(true, response.get("ok"));
        assertEquals(List.of("Mesh1", "Mesh2"), response.get("artMeshIds"));
        assertEquals(List.of("RotA", "RotB"), response.get("createdRotationDeformerIds"));
        assertEquals(List.of("Glue1", "Glue2"), response.get("createdGlueIds"));
        final List<?> projectedExts = assertInstanceOf(List.class, response.get("rotationCurveExtensions"));
        assertEquals(1, projectedExts.size());
        final Map<?, ?> projectedExt = assertInstanceOf(Map.class, projectedExts.get(0));
        assertEquals("RotA", projectedExt.get("rootRotationDeformerId"));
        assertNotNull(captured.get());
        assertEquals("Mesh1", captured.get().artMeshId());
        assertEquals(java.util.Optional.of("Curve1"), captured.get().curveId());
        assertEquals(java.util.Optional.of(2), captured.get().editLevel());
        assertEquals(List.of("Mesh2"), captured.get().additionalArtMeshIds());
        assertEquals(
                SkinningService.WeightAlgorithm.DISTANCE,
                captured.get().options().weightAlgorithm());
        assertEquals(2.0f, captured.get().options().power());
    }

    @Test
    void applyMultiForwardsArtMeshesChainAndOptionsAndReturnsPerMeshGlues() {
        final java.util.concurrent.atomic.AtomicReference<SkinningService.MultiApplyRequest> captured =
                new java.util.concurrent.atomic.AtomicReference<>();
        final SkinningService service = new SkinningService() {
            @Override
            public Inspection inspect() {
                throw new AssertionError();
            }

            @Override
            public List<String> apply(final String artMeshId, final List<String> chain) {
                throw new AssertionError();
            }

            @Override
            public MultiApplyResult applyMulti(final MultiApplyRequest request) {
                captured.set(request);
                return new MultiApplyResult(
                        Map.of("Mesh1", List.of("Glue1"), "Mesh2", List.of("Glue2")), List.of("Glue1", "Glue2"));
            }
        };
        final McpToolCatalog tools = tools(service);
        final Map<?, ?> response = result(tools.call(
                McpSkinningDomain.APPLY_MULTI,
                Map.of(
                        "artMeshIds",
                        List.of("Mesh1", "Mesh2"),
                        "rotationDeformerIds",
                        List.of("root", "tip"),
                        "weightAlgorithm",
                        "SIMPLE_CURVE",
                        "power",
                        1.75)));
        assertEquals(true, response.get("ok"));
        assertEquals(List.of("Glue1", "Glue2"), response.get("createdGlueIds"));
        final Map<?, ?> byMesh = assertInstanceOf(Map.class, response.get("createdGlueIdsByArtMesh"));
        assertEquals(List.of("Glue1"), byMesh.get("Mesh1"));
        assertEquals(List.of("Glue2"), byMesh.get("Mesh2"));
        assertNotNull(captured.get());
        assertEquals(List.of("Mesh1", "Mesh2"), captured.get().artMeshIds());
        assertEquals(List.of("root", "tip"), captured.get().rotationDeformerIds());
        assertEquals(
                SkinningService.WeightAlgorithm.SIMPLE_CURVE,
                captured.get().options().weightAlgorithm());
        assertEquals(1.75f, captured.get().options().power());
    }

    @Test
    void applyForwardsSkinningOptionsWhenSpecified() {
        final java.util.concurrent.atomic.AtomicReference<SkinningService.ApplyRequest> captured =
                new java.util.concurrent.atomic.AtomicReference<>();
        final SkinningService service = new SkinningService() {
            @Override
            public Inspection inspect() {
                throw new AssertionError();
            }

            @Override
            public List<String> apply(final String artMeshId, final List<String> chain) {
                throw new AssertionError("Expected ApplyRequest overload");
            }

            @Override
            public List<String> apply(final ApplyRequest request) {
                captured.set(request);
                return List.of("glue-opt");
            }
        };
        final McpToolCatalog tools = tools(service);
        final Map<?, ?> apply = result(tools.call(
                McpSkinningDomain.APPLY,
                Map.of(
                        "artMeshId",
                        "mesh",
                        "rotationDeformerIds",
                        List.of("root", "tip"),
                        "weightAlgorithm",
                        "DISTANCE",
                        "power",
                        2.5)));
        assertEquals(true, apply.get("ok"));
        assertEquals(List.of("glue-opt"), apply.get("createdGlueIds"));
        assertNotNull(captured.get());
        assertEquals(
                SkinningService.WeightAlgorithm.DISTANCE,
                captured.get().options().weightAlgorithm());
        assertEquals(2.5f, captured.get().options().power());
    }

    @Test
    void invalidAndUnsupportedInputsNeverReachNativeProvider() {
        final SkinningService service = new SkinningService() {
            @Override
            public Inspection inspect() {
                throw new AssertionError();
            }

            @Override
            public List<String> apply(final String mesh, final List<String> chain) {
                throw new AssertionError();
            }
        };
        final McpToolCatalog tools = tools(service);
        assertEquals(
                "INVALID_ARGUMENT",
                result(tools.call(
                                McpSkinningDomain.APPLY,
                                Map.of("artMeshId", "mesh", "rotationDeformerIds", List.of("same", "same"))))
                        .get("code"));
        assertThrows(
                IllegalArgumentException.class,
                () -> tools.call(
                        McpSkinningDomain.APPLY, Map.of("artMeshId", "mesh", "rotationDeformerIds", List.of("root"))));
        assertThrows(
                IllegalArgumentException.class,
                () -> tools.call(
                        McpSkinningDomain.APPLY,
                        Map.of(
                                "artMeshId",
                                "mesh",
                                "rotationDeformerIds",
                                List.of("root", "tip"),
                                "autoGenerateMesh",
                                true)));
    }

    private static McpToolCatalog tools(final SkinningService service) {
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("skinning")) return service;
                    throw new AssertionError(method.getName());
                });
        return new McpSkinningDomain(facade, new McpExecutionBridge(new FakeDirectUiScheduler())).tools();
    }

    private static Map<?, ?> result(final Map<String, Object> envelope) {
        return assertInstanceOf(Map.class, envelope.get("structuredContent"));
    }
}
