package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpParameterControllerDomainTest {

    private static final McpExecutionBridge DIRECT =
            new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());

    @Test
    void versionSupportCoversExact52Through53Only() {
        final McpParameterControllerDomain domain = new McpParameterControllerDomain(DIRECT, () -> {
            throw new AssertionError("not invoked");
        });
        final McpToolCatalog catalog = domain.tools();
        final McpRegisteredTool readTool = catalog.registration(McpParameterControllerDomain.READ);
        final McpRegisteredTool applyTool = catalog.registration(McpParameterControllerDomain.APPLY);

        assertEquals(McpOperationEffect.READ, readTool.effect());
        assertEquals(McpOperationEffect.UNDOABLE_WRITE, applyTool.effect());
        assertFalse(readTool.versionSupport().supportedVersions().contains("5.1.03"));
        assertTrue(readTool.versionSupport().supportedVersions().contains("5.2.00"));
        assertTrue(readTool.versionSupport().supportedVersions().contains("5.3.05"));
        assertFalse(applyTool.versionSupport().supportedVersions().contains("5.1.03"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.2.00"));
        assertTrue(applyTool.versionSupport().supportedVersions().contains("5.3.05"));
    }

    @Test
    void readUpsertRemoveAndJsonRoundTripWithStatePreconditionAndStandaloneUndo() {
        final Map<String, ParameterControllerMarker> store = new LinkedHashMap<>();
        final AtomicLong revision = new AtomicLong(1L);
        final AtomicInteger idSeq = new AtomicInteger(1);
        final AtomicReference<String> exportedJson = new AtomicReference<>("{\"Version\":3,\"Controllers\":[]}");

        final ParameterControllers handle = new ParameterControllers() {
            @Override
            public List<ParameterControllerMarker> controllers() {
                return List.copyOf(store.values());
            }

            @Override
            public void upsertController(final ControllerSpec spec) {
                final String guid =
                        spec.controllerGuid() != null ? spec.controllerGuid() : "guid-" + idSeq.getAndIncrement();
                final List<String> pts = spec.kind() == ParameterControllerKind.DIRECTION
                        ? List.of(guid + "-p0", guid + "-p1")
                        : List.of(guid + "-p0");
                store.put(guid, new ParameterControllerMarker() {
                    @Override
                    public String guid() {
                        return guid;
                    }

                    @Override
                    public String name() {
                        return spec.name();
                    }

                    @Override
                    public ParameterControllerKind kind() {
                        return spec.kind();
                    }

                    @Override
                    public boolean standAlone() {
                        return spec.standAlone();
                    }

                    @Override
                    public List<ParameterId> controlParameterIds() {
                        return spec.controlParameterIds();
                    }

                    @Override
                    public List<String> pointGuids() {
                        return pts;
                    }

                    @Override
                    public Optional<ParameterControllerTargetTracking> targetTracking() {
                        return Optional.ofNullable(spec.targetTracking());
                    }
                });
                revision.incrementAndGet();
            }

            @Override
            public void removeController(final String controllerGuid) {
                store.remove(controllerGuid);
                revision.incrementAndGet();
            }

            @Override
            public String exportJson() {
                return exportedJson.get();
            }

            @Override
            public void importJson(final String json) {
                exportedJson.set(json);
                revision.incrementAndGet();
            }
        };

        final CubismModel model = modelWithControllers(handle);
        final McpParameterControllerDomain domain =
                new McpParameterControllerDomain(DIRECT, () -> context(model, revision.get()));
        final McpToolCatalog catalog = domain.tools();

        final Map<String, Object> read1 =
                unwrap(catalog.call(McpParameterControllerDomain.READ, Map.of("includeJson", true)));
        assertEquals(Boolean.TRUE, read1.get("ok"));
        assertEquals(0, ((Number) read1.get("controllerCount")).intValue());
        assertEquals("{\"Version\":3,\"Controllers\":[]}", read1.get("json"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> state1 = (Map<String, Object>) read1.get("state");
        assertNotNull(state1);

        final Map<String, Object> upsertResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpParameterControllerDomain.OP_UPSERT_CONTROLLER,
                        "name",
                        "HeadAim",
                        "kind",
                        "DIRECTION",
                        "standAlone",
                        true,
                        "controlParameterIds",
                        List.of("ParamAngleX", "ParamAngleY"))));
        assertEquals(Boolean.TRUE, upsertResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", upsertResp.get("undoEnvelope"));
        assertEquals(1, ((Number) upsertResp.get("controllerCount")).intValue());

        // Stale state rejected
        final Map<String, Object> staleResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        state1,
                        "operation",
                        McpParameterControllerDomain.OP_REMOVE_CONTROLLER,
                        "controllerGuid",
                        "guid-1")));
        assertEquals("STALE_STATE", errorCode(staleResp));
        assertEquals(1, store.size());

        @SuppressWarnings("unchecked")
        final Map<String, Object> state2 = (Map<String, Object>) upsertResp.get("state");
        final Map<String, Object> importResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        state2,
                        "operation",
                        McpParameterControllerDomain.OP_IMPORT_JSON,
                        "json",
                        "{\"Version\":3,\"Controllers\":[{\"Name\":\"Imported\"}]}")));
        assertEquals(Boolean.TRUE, importResp.get("ok"));
        assertEquals("STANDALONE_NATIVE_UNDO", importResp.get("undoEnvelope"));

        @SuppressWarnings("unchecked")
        final Map<String, Object> state3 = (Map<String, Object>) importResp.get("state");
        final Map<String, Object> removeResp = unwrap(catalog.call(
                McpParameterControllerDomain.APPLY,
                Map.of(
                        "expectedState",
                        state3,
                        "operation",
                        McpParameterControllerDomain.OP_REMOVE_CONTROLLER,
                        "controllerGuid",
                        "guid-1")));
        assertEquals(Boolean.TRUE, removeResp.get("ok"));
        assertEquals(0, ((Number) removeResp.get("controllerCount")).intValue());
    }

    @Test
    void rejectsOutOfRangeWeightUnsupportedVersionAndPermissionDenied() {
        final ParameterControllers unsupported = () -> {
            throw new UnsupportedOperationException("5.1.x unsupported");
        };
        final McpParameterControllerDomain domain =
                new McpParameterControllerDomain(DIRECT, () -> context(modelWithControllers(unsupported), 1L));
        final McpToolCatalog catalog = domain.tools();

        assertEquals("UNAVAILABLE", errorCode(unwrap(catalog.call(McpParameterControllerDomain.READ, Map.of()))));

        // Weight > 100 rejected by schema
        assertThrows(
                IllegalArgumentException.class,
                () -> catalog.call(
                        McpParameterControllerDomain.APPLY,
                        Map.of(
                                "expectedState",
                                stateMap(1L),
                                "operation",
                                McpParameterControllerDomain.OP_UPSERT_CONTROLLER,
                                "name",
                                "Eye",
                                "kind",
                                "SINGLE_POINT",
                                "targetTracking",
                                Map.of("targetControllerGuid", "g-0", "weight", 150.0))));

        final ParameterControllers denied = () -> {
            throw new CubismPermissionException("denied");
        };
        final McpParameterControllerDomain deniedDomain =
                new McpParameterControllerDomain(DIRECT, () -> context(modelWithControllers(denied), 1L));
        assertEquals(
                "PERMISSION_DENIED",
                errorCode(unwrap(deniedDomain.tools().call(McpParameterControllerDomain.READ, Map.of()))));
    }

    private static CubismModel modelWithControllers(final ParameterControllers controllers) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("parameterControllers".equals(method.getName())) {
                        return controllers;
                    }
                    throw new UnsupportedOperationException("Unexpected call: " + method.getName());
                });
    }

    private static McpStoredAuthoringDomain.Context context(final CubismModel model, final long revision) {
        return new McpStoredAuthoringDomain.Context(model, stateMap(revision));
    }

    private static Map<String, Object> stateMap(final long revision) {
        final Map<String, Object> state = new LinkedHashMap<>();
        state.put("documentId", "doc-1");
        state.put("modelId", "model-1");
        state.put("historyGeneration", 1L);
        state.put("historyRevision", revision);
        state.put("historyDocumentBinding", "doc-binding-1");
        state.put("historyManagerBinding", "mgr-binding-1");
        return state;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> unwrap(final Map<String, Object> toolResult) {
        final Object structured = toolResult.get("structuredContent");
        if (structured instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        final List<Map<String, Object>> content = (List<Map<String, Object>>) toolResult.get("content");
        return (Map<String, Object>) Json.parseObject(((String) content.get(0).get("text")).getBytes());
    }

    private static String errorCode(final Map<String, Object> payload) {
        return String.valueOf(payload.get("error"));
    }
}
