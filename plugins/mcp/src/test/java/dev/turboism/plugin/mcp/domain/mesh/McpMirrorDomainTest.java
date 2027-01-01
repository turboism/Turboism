package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpMirrorDomain;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredRequest;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredResult;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationListener;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncResult;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import dev.turboism.sdk.cubism.mirror.WarpMirrorBlocker;
import dev.turboism.sdk.cubism.mirror.WarpMirrorBlockerCode;
import dev.turboism.sdk.cubism.mirror.WarpMirrorDirection;
import dev.turboism.sdk.cubism.mirror.WarpMirrorRequest;
import dev.turboism.sdk.cubism.mirror.WarpMirrorResult;
import dev.turboism.sdk.cubism.mirror.WarpMirrorService;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpMirrorDomainTest {

    @Test
    void warpMirrorAppliesAndReturnsCleanUnavailableEnvelope() {
        final AtomicReference<WarpMirrorRequest> captured = new AtomicReference<>();
        final WarpMirrorService service = request -> {
            captured.set(request);
            return WarpMirrorResult.applied(12, 2);
        };
        final var tools =
                catalog(service, ObjectMirrorRelationService.unavailable(), ArtMeshMirrorService.unavailable());
        final var out = call(
                tools,
                McpMirrorDomain.WARP,
                Map.of("deformerId", "D_Face", "direction", "LEFT_TO_RIGHT", "preserveDescendants", true));
        assertEquals(true, out.get("ok"), out.toString());
        assertEquals("APPLIED", out.get("outcome"));
        assertEquals(12, out.get("changedPointCount"));
        assertEquals(2, out.get("compensatedDescendantCount"));
        assertEquals(
                new WarpMirrorRequest(new DeformerId("D_Face"), WarpMirrorDirection.LEFT_TO_RIGHT, true),
                captured.get());

        final var unavailableTools = catalog(
                WarpMirrorService.unavailable(),
                ObjectMirrorRelationService.unavailable(),
                ArtMeshMirrorService.unavailable());
        final var blocked = call(
                unavailableTools, McpMirrorDomain.WARP, Map.of("deformerId", "D_Face", "direction", "TOP_TO_BOTTOM"));
        assertEquals(false, blocked.get("ok"));
        assertEquals("BLOCKED", blocked.get("outcome"));
        assertEquals("UNAVAILABLE", blocked.get("error"));

        final var customBlockedTools = catalog(
                req -> WarpMirrorResult.blocked(List.of(
                        new WarpMirrorBlocker(WarpMirrorBlockerCode.TARGET_LOCKED, "Target deformer is locked"))),
                ObjectMirrorRelationService.unavailable(),
                ArtMeshMirrorService.unavailable());
        final var locked = call(
                customBlockedTools, McpMirrorDomain.WARP, Map.of("deformerId", "D_Face", "direction", "RIGHT_TO_LEFT"));
        assertEquals(false, locked.get("ok"));
        assertEquals("TARGET_LOCKED", locked.get("error"));
    }

    @Test
    void objectMirrorInspectAndApplyCoverStatelessOperationsAndUnavailableSentinels() {
        final var unavailableTools = catalog(
                WarpMirrorService.unavailable(),
                ObjectMirrorRelationService.unavailable(),
                ArtMeshMirrorService.unavailable());
        assertEquals(
                "UNAVAILABLE",
                call(unavailableTools, McpMirrorDomain.INSPECT, Map.of("operation", "list_model_parameters"))
                        .get("error"));
        assertEquals(
                "UNAVAILABLE",
                call(
                                unavailableTools,
                                McpMirrorDomain.APPLY,
                                Map.of(
                                        "operation",
                                        "duplicate_mirrored",
                                        "kind",
                                        "ART_MESH",
                                        "sourceGuid",
                                        "g-left",
                                        "mirroredName",
                                        "EyeR"))
                        .get("error"));

        final ObjectMirrorRelationService service = new StubObjectMirrorRelationService();
        final var tools = catalog(WarpMirrorService.unavailable(), service, ArtMeshMirrorService.unavailable());

        final var resolved = call(
                tools,
                McpMirrorDomain.INSPECT,
                Map.of("operation", "resolve_target", "kind", "ART_MESH", "objectIdOrGuid", "EyeL"));
        assertEquals(true, resolved.get("ok"), resolved.toString());
        assertEquals(true, resolved.get("found"));
        assertEquals("guid-EyeL", ((Map<?, ?>) resolved.get("target")).get("objectGuid"));

        final var modelParams = call(tools, McpMirrorDomain.INSPECT, Map.of("operation", "list_model_parameters"));
        assertEquals(true, modelParams.get("ok"));
        assertEquals(1, ((List<?>) modelParams.get("parameters")).size());

        final var boundParams = call(
                tools,
                McpMirrorDomain.INSPECT,
                Map.of("operation", "inspect_bound_parameters", "kind", "ART_MESH", "objectGuid", "guid-EyeL"));
        assertEquals(true, boundParams.get("ok"));
        assertEquals(1, ((List<?>) boundParams.get("parameters")).size());

        final var topology = call(
                tools,
                McpMirrorDomain.INSPECT,
                Map.of(
                        "operation",
                        "validate_topology",
                        "left",
                        Map.of("kind", "ART_MESH", "objectGuid", "guid-EyeL", "objectId", "EyeL"),
                        "right",
                        Map.of("kind", "ART_MESH", "objectGuid", "guid-EyeR", "objectId", "EyeR"),
                        "axis",
                        Map.of("mode", "CANVAS_X_ZERO")));
        assertEquals(true, topology.get("ok"), topology.toString());
        assertEquals(true, topology.get("compatible"));
        assertEquals(List.of(0, 1, 2), topology.get("vertexMapAtoB"));

        final var duplicated = call(
                tools,
                McpMirrorDomain.APPLY,
                Map.of(
                        "operation",
                        "duplicate_mirrored",
                        "kind",
                        "ART_MESH",
                        "sourceGuid",
                        "guid-EyeL",
                        "mirroredName",
                        "EyeR",
                        "parameterRules",
                        List.of(Map.of(
                                "sourceParameterId",
                                "ParamEyeLOpen",
                                "targetParameterId",
                                "ParamEyeROpen",
                                "mode",
                                "EXISTING_COUNTERPART"))));
        assertEquals(true, duplicated.get("ok"), duplicated.toString());
        assertEquals("guid-EyeR", duplicated.get("createdGuid"));
        assertEquals("EyeR", duplicated.get("createdName"));

        final var synced = call(
                tools,
                McpMirrorDomain.APPLY,
                Map.of(
                        "operation",
                        "sync_now",
                        "direction",
                        "LEFT_TO_RIGHT",
                        "relation",
                        Map.of(
                                "relationId",
                                "rel-1",
                                "displayName",
                                "Eye Mirror",
                                "kind",
                                "ART_MESH",
                                "leftGuid",
                                "guid-EyeL",
                                "rightGuid",
                                "guid-EyeR")));
        assertEquals(true, synced.get("ok"), synced.toString());
        assertEquals(3, synced.get("syncedKeyforms"));
    }

    @Test
    void artMeshMirrorReadAndControlWorkAndFailClosedWhenUnavailable() {
        final var unavailableTools = catalog(
                WarpMirrorService.unavailable(),
                ObjectMirrorRelationService.unavailable(),
                ArtMeshMirrorService.unavailable());
        assertEquals(
                "UNAVAILABLE",
                call(unavailableTools, McpMirrorDomain.ART_MESH_READ, Map.of()).get("error"));
        assertEquals(
                "UNAVAILABLE",
                call(unavailableTools, McpMirrorDomain.ART_MESH_CONTROL, Map.of("operation", "reset_axis"))
                        .get("error"));

        final AtomicBoolean enabled = new AtomicBoolean(false);
        final AtomicInteger resets = new AtomicInteger();
        final ArtMeshMirrorService service = new ArtMeshMirrorService() {
            @Override
            public Registration participate() {
                throw new AssertionError("participate must never be called by stateless MCP");
            }

            @Override
            public void setEnabled(final boolean value) {
                enabled.set(value);
            }

            @Override
            public boolean isEnabled() {
                return enabled.get();
            }

            @Override
            public void resetAxis() {
                resets.incrementAndGet();
            }

            @Override
            public boolean nativeMirrorActive() {
                return true;
            }
        };
        final var tools = catalog(WarpMirrorService.unavailable(), ObjectMirrorRelationService.unavailable(), service);

        final var before = call(tools, McpMirrorDomain.ART_MESH_READ, Map.of());
        assertEquals(true, before.get("ok"));
        assertEquals(false, before.get("enabled"));
        assertEquals(true, before.get("nativeMirrorActive"));

        final var toggled =
                call(tools, McpMirrorDomain.ART_MESH_CONTROL, Map.of("operation", "set_enabled", "enabled", true));
        assertEquals(true, toggled.get("ok"));
        assertEquals(true, toggled.get("enabled"));
        assertTrue(enabled.get());

        final var reset = call(tools, McpMirrorDomain.ART_MESH_CONTROL, Map.of("operation", "reset_axis"));
        assertEquals(true, reset.get("ok"));
        assertEquals(1, resets.get());
    }

    private static McpToolCatalog catalog(
            final WarpMirrorService warpMirror,
            final ObjectMirrorRelationService objectMirror,
            final ArtMeshMirrorService artMeshMirror) {
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (p, m, a) -> {
                    if ("warpMirror".equals(m.getName())) return warpMirror;
                    throw new AssertionError("Unexpected CubismFacade call: " + m.getName());
                });
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (p, m, a) -> {
                    throw new AssertionError("Unexpected CubismModel call: " + m.getName());
                });
        final Map<String, Object> binding = Map.of(
                "documentId",
                "doc-1",
                "modelId",
                "model-1",
                "historyGeneration",
                1L,
                "historyRevision",
                1L,
                "historyDocumentBinding",
                "hd",
                "historyManagerBinding",
                "hm");
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
        return new McpMirrorDomain(
                        facade,
                        objectMirror,
                        artMeshMirror,
                        execution,
                        () -> new McpStoredAuthoringDomain.Context(model, binding))
                .tools();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> call(
            final McpToolCatalog catalog, final String name, final Map<String, Object> args) {
        return (Map<String, Object>) catalog.call(name, args).get("structuredContent");
    }

    private static final class StubObjectMirrorRelationService implements ObjectMirrorRelationService {
        @Override
        public TopologyCheckResult validateTopology(
                final String modelGuid,
                final MirrorRelationTarget left,
                final MirrorRelationTarget right,
                final MirrorAxisSpec axis) {
            return new TopologyCheckResult(true, "Compatible", "", 3, 3, 3, 3, 1, 1, 0, 0, List.of(0, 1, 2));
        }

        @Override
        public DuplicateMirroredResult duplicateMirrored(final DuplicateMirroredRequest request) {
            return new DuplicateMirroredResult(
                    true,
                    "Duplicated",
                    "guid-" + request.mirroredName(),
                    request.mirroredName(),
                    request.mirroredName(),
                    request.parameterRules(),
                    List.of(0, 1, 2));
        }

        @Override
        public MirrorSyncResult syncNow(final MirrorRelationDefinition relation, final MirrorDirection direction) {
            return new MirrorSyncResult(
                    true,
                    "Synced",
                    3,
                    List.of(new MirrorParameterRule(
                            "ParamEyeLOpen",
                            "ParamEyeROpen",
                            MirrorParameterMode.EXISTING_COUNTERPART,
                            false,
                            "",
                            0f,
                            0f,
                            1f,
                            false)));
        }

        @Override
        public Registration activateRelation(
                final MirrorRelationDefinition relation, final MirrorRelationListener listener) {
            throw new AssertionError("activateRelation must never be called by stateless MCP");
        }

        @Override
        public void updateRelation(final MirrorRelationDefinition relation) {
            throw new AssertionError("updateRelation must never be called by stateless MCP");
        }

        @Override
        public List<MirrorBoundParameterInfo> inspectBoundParameters(
                final String modelGuid, final MirrorObjectKind kind, final String objectGuid) {
            return List.of(new MirrorBoundParameterInfo(
                    "ParamEyeLOpen", "p-1", "Eye L Open", 0f, 1f, 1f, false, List.of(0f, 1f)));
        }

        @Override
        public List<MirrorBoundParameterInfo> listModelParameters(final String modelGuid) {
            return List.of(
                    new MirrorBoundParameterInfo("ParamEyeLOpen", "p-1", "Eye L Open", 0f, 1f, 1f, false, List.of()));
        }

        @Override
        public MirrorRelationTarget resolveTarget(
                final String modelGuid, final MirrorObjectKind kind, final String objectIdOrGuid) {
            return new MirrorRelationTarget(kind, "guid-" + objectIdOrGuid, objectIdOrGuid, objectIdOrGuid);
        }

        @Override
        public void selectTargets(final String modelGuid, final List<String> objectGuids) {}
    }
}
