package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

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
        assertEquals(2, tools.definitions().size());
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
    }

    @Test
    void inspectProjectsCandidatesAndApplyPreservesOrderedChain() {
        final SkinningService service = new SkinningService() {
            @Override
            public Inspection inspect() {
                return new Inspection(true, List.of("mesh"), List.of(List.of("root", "tip")), List.of("existing"));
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
        final Map<?, ?> apply = result(tools.call(
                McpSkinningDomain.APPLY, Map.of("artMeshId", "mesh", "rotationDeformerIds", List.of("root", "tip"))));
        assertEquals(true, apply.get("ok"));
        assertEquals(List.of("created"), apply.get("createdGlueIds"));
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
